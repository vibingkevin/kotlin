/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include "TcpServer.h"

#include <algorithm>
#include <arpa/inet.h>
#include <cerrno>
#include <cstring>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/socket.h>
#include <unistd.h>

namespace kmp {
namespace debug_agent {
namespace {
// Pending-connection queue length: the agent accepts one connection at a time, so a short
// backlog is enough and keeps a misbehaving peer from occupying kernel queue slots.
constexpr int LISTEN_BACKLOG = 8;

bool BindListener(int fd, int port) noexcept
{
    int reuse = 1;
    if (::setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse)) != 0) {
        return false;
    }
    sockaddr_in address{};
    address.sin_family = AF_INET;
    address.sin_port = htons(static_cast<uint16_t>(port));
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (::bind(fd, reinterpret_cast<sockaddr*>(&address), sizeof(address)) != 0 ||
        ::listen(fd, LISTEN_BACKLOG) != 0) {
        return false;
    }
    const int flags = ::fcntl(fd, F_GETFL, 0);
    if (flags < 0 || ::fcntl(fd, F_SETFL, flags | O_NONBLOCK) != 0) {
        return false;
    }
    return SuppressSigPipe(fd);
}

} // namespace

TcpServer::~TcpServer()
{
    Close();
}

int TcpServer::Listen(int preferredPort) noexcept
{
    Close();

    if (preferredPort <= 0) {
        preferredPort = DEFAULT_PORT;
    }
    if (preferredPort > MAX_PORT_NUMBER) {
        return -1;
    }

    // The attempt window must stay inside the IPv4 port range. A port above 65535 truncates in
    // htons(), and 65536 in particular truncates to 0: bind() would then pick a random ephemeral
    // port while the caller published the truncated number, so the Host could never connect.
    const int maxPort = preferredPort + std::min(MAX_PORT_ATTEMPTS - 1, MAX_PORT_NUMBER - preferredPort);

    for (int port = preferredPort; port <= maxPort; ++port) {
        int fd = ::socket(AF_INET, SOCK_STREAM, 0);
        if (fd < 0) {
            continue;
        }

        if (!BindListener(fd, port)) {
            ::close(fd);
            continue;
        }

        // Read the port back instead of trusting the loop variable: bind() turns a 0 port into a
        // free one, and any difference here would advertise a port nobody is listening on.
        sockaddr_in boundAddr{};
        socklen_t boundAddrLength = sizeof(boundAddr);
        if (::getsockname(fd, reinterpret_cast<sockaddr*>(&boundAddr), &boundAddrLength) != 0) {
            ::close(fd);
            continue;
        }

        // Publish the listener before its port: a reader that observes the port must also see the
        // fd it belongs to.
        listenFd_.store(fd, std::memory_order_release);
        const int boundPort = static_cast<int>(ntohs(boundAddr.sin_port));
        boundPort_.store(boundPort, std::memory_order_release);
        // Report the port that is really bound, so the caller never publishes a different one.
        return boundPort;
    }

    return -1;
}

void TcpServer::Close() noexcept
{
    // AgentBootstrap joins its IO thread before closing the listener. The exchange prevents
    // duplicate ownership of the descriptor; it does not protect a concurrent accept().
    const int fd = listenFd_.exchange(-1, std::memory_order_acq_rel);
    if (fd >= 0) {
        ::close(fd);
    }
    boundPort_.store(-1, std::memory_order_release);
}

int TcpServer::AcceptConnection() noexcept
{
    const int listenFd = listenFd_.load(std::memory_order_acquire);
    if (listenFd < 0) {
        return -1;
    }

    sockaddr_in clientAddr{};
    socklen_t len = sizeof(clientAddr);
    int clientFd = ::accept(listenFd, reinterpret_cast<sockaddr*>(&clientAddr), &len);
    if (clientFd < 0) {
        return -1;
    }

    int flags = ::fcntl(clientFd, F_GETFL, 0);
    if (flags < 0 || ::fcntl(clientFd, F_SETFL, flags | O_NONBLOCK) != 0) {
        ::close(clientFd);
        return -1;
    }

    // CDP log dispatch writes many small packets (each log event frame is a few hundred
    // bytes). Nagle holds such packets until the previous one is ACKed, adding up to tens of
    // milliseconds per flush and eating straight into the latency budget, so it is
    // explicitly disabled here.
    const int noDelay = 1;
    if (::setsockopt(clientFd, IPPROTO_TCP, TCP_NODELAY, &noDelay, sizeof(noDelay)) != 0) {
        ::close(clientFd);
        return -1;
    }
    if (!SuppressSigPipe(clientFd)) {
        ::close(clientFd);
        return -1;
    }
    return clientFd;
}

bool SuppressSigPipe(int fd) noexcept
{
#if defined(SO_NOSIGPIPE)
    const int enabled = 1;
    return ::setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &enabled, sizeof(enabled)) == 0;
#else
    static_cast<void>(fd);
    return true;
#endif
}

} // namespace debug_agent
} // namespace kmp
