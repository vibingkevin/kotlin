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

#ifndef DFX_DEBUG_AGENT_TCP_SERVER_H
#define DFX_DEBUG_AGENT_TCP_SERVER_H

#include <atomic>
#include <cstdint>
#include <string>

namespace kmp {
namespace debug_agent {
// L1 Transport - 127.0.0.1 TCP listener; only accept/close, it does not understand CDP.
class TcpServer {
public:
    static constexpr int DEFAULT_PORT = 9222;
    static constexpr int MAX_PORT_ATTEMPTS = 20; // 9222..9241
    /** Highest legal IPv4 port; the attempt window is clamped to it. */
    static constexpr int MAX_PORT_NUMBER = 65535;

    TcpServer() = default;
    ~TcpServer();

    TcpServer(const TcpServer&) = delete;
    TcpServer& operator=(const TcpServer&) = delete;

    /** Binds to loopback; returns the actual port on success, -1 on failure. */
    int Listen(int preferredPort) noexcept;

    /** The owner must stop and join the accepting thread before closing the listener. */
    void Close() noexcept;

    [[nodiscard]] int Fd() const noexcept
    {
        return listenFd_.load(std::memory_order_acquire);
    }
    [[nodiscard]] int Port() const noexcept
    {
        return boundPort_.load(std::memory_order_acquire);
    }
    [[nodiscard]] bool IsOpen() const noexcept
    {
        return listenFd_.load(std::memory_order_acquire) >= 0;
    }

    /** Accepts a new connection; returns -1 when the server is closed, none is pending, or on EAGAIN. */
    int AcceptConnection() noexcept;

private:
    // Listen/Close run on the owning thread while the IO thread polls and accepts, so the
    // listener identity is published atomically instead of being read from an unlocked int.
    std::atomic<int> listenFd_{-1};
    std::atomic<int> boundPort_{-1};
};

/**
 * Keeps a later write on fd from raising SIGPIPE when the peer is gone. Linux and OHOS mask the
 * signal per call instead (MSG_NOSIGNAL in WebSocket::WriteSome); this covers platforms whose only
 * option is a per-socket flag (SO_NOSIGPIPE) and is a no-op elsewhere.
 */
bool SuppressSigPipe(int fd) noexcept;

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_TCP_SERVER_H
