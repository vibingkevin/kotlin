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

#include "AgentBootstrap.h"

#include <algorithm>
#include <cerrno>
#include <cstring>
#include <chrono>
#include <thread>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <fcntl.h>
#include <poll.h>
#include <sstream>
#include <string_view>
#include <sys/socket.h>
#include <sys/stat.h>
#include <unistd.h>

#include "HttpDiscovery.h"
#include "ProfilingSession.h"
#include "ProfilingTypes.h"
#include "RuntimeDfxApi.h"
#include "WebSocket.h"
#include "export/kotlin_debug_agent.h"

namespace kmp {
namespace debug_agent {

namespace {
/** SO_SNDBUF for profiler-raw (binary sample stream); avoids SO_SNDBUF left at OS default. */
constexpr int kProfilerRawSocketSendBufBytes = 512 * 1024;
} // namespace

std::atomic<uint64_t> AgentBootstrap::diagSendOkBatches_{0};
std::atomic<uint64_t> AgentBootstrap::diagSendWouldBlock_{0};
std::atomic<uint64_t> AgentBootstrap::diagSendPartial_{0};
std::atomic<uint64_t> AgentBootstrap::diagSendError_{0};
std::atomic<uint64_t> AgentBootstrap::diagPendingOutStalls_{0};
std::atomic<uint64_t> AgentBootstrap::diagRawFdClosed_{0};

namespace {

bool IsKmpProfilerStopPayload(const std::string& payload) noexcept {
    if (payload.find("KMPProfiler.stop") == std::string::npos) {
        return false;
    }
    return payload.find("\"method\"") != std::string::npos;
}

// --- Named limits: every numeric literal of this translation unit lives here (G.CNS.02) ---
/** 128-bit token: the token is a credential, so it comes from the kernel CSPRNG. */
constexpr size_t TOKEN_RANDOM_BYTES = 16;
/** One random byte is rendered as two hex characters. */
constexpr size_t HEX_CHARS_PER_BYTE = 2;
/** Shift that extracts the high hex digit of a byte. */
constexpr unsigned HEX_DIGIT_BITS = 4;
/** Mask that extracts the low hex digit of a byte. */
constexpr unsigned char HEX_DIGIT_MASK = 0x0F;
/** One line of /proc/self/maps (longest realistic mapping line). */
constexpr size_t MAPS_LINE_BYTES = 1024;
/** Longest HAP module name accepted from a mapping path. */
constexpr size_t MAX_MODULE_NAME_LENGTH = 64;
/** Longest accepted KMP_CDP_TOKEN_DIR value (absolute path, excluding the terminator). */
constexpr size_t MAX_ENV_PATH_LENGTH = 200;
/** Buffer for /proc/self/cmdline. */
constexpr size_t HOST_NAME_BYTES = 256;
/** Longest bundle / process name accepted from /proc/self/cmdline. */
constexpr size_t MAX_HOST_NAME_LENGTH = 128;
/** Bundle names under /data/app/el2 are bucketed by uid / 200000. */
constexpr unsigned USER_ID_BUCKET_SIZE = 200000;
/** Credential directory (0700: only the app itself may list it). */
constexpr mode_t CREDENTIAL_DIR_MODE = 0700;
/** Credential file (0600: only the app itself may read the token). */
constexpr mode_t CREDENTIAL_FILE_MODE = 0600;
/** Base of the port parsed from KMP_CDP_PORT. */
constexpr int DECIMAL_RADIX = 10;
/** Largest valid TCP port. */
constexpr long MAX_TCP_PORT = 65535;
/** The self-wakeup channel has a read end and a write end. */
constexpr size_t NOTIFY_FDS = 2;
/** Send window slack: frames stay admissible while queued bytes are below half the cap. */
constexpr size_t OUT_BUFFER_SLACK_FACTOR = 2;
/** Scratch buffer for a notify-channel drain (one read per round is enough). */
constexpr size_t SMALL_BUFFER_BYTES = 64;

int64_t NowMs() noexcept
{
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}

/** Writes a one-shot HTTP response and closes the socket (discovery connections are short-lived). */
void WriteAndClose(int fd, const std::string& response) noexcept
{
    // The Host may close the moment it has its answer, so the write goes through the SIGPIPE-safe
    // helper: a dying discovery socket must not take the debugged application down with it.
    static_cast<void>(WebSocket::WriteAll(fd, response.data(), response.size()));
    ::close(fd);
}

/** True when fd appears in the poll set with POLLIN set (fds[0] is the listening socket). */
bool IsFdReadable(const std::vector<pollfd>& fds, int fd) noexcept
{
    for (size_t fi = 1; fi < fds.size(); ++fi) {
        if (fds[fi].fd == fd && (fds[fi].revents & POLLIN) != 0) {
            return true;
        }
    }
    return false;
}

} // namespace

std::string AgentBootstrap::GenerateToken() noexcept
{
    // 128-bit token from the kernel CSPRNG. The token is the only barrier between the device and
    // a page that can reach the forwarded port, so a predictable value is worse than no value:
    // when the CSPRNG is unavailable Start() refuses to run instead of degrading the credential.
    unsigned char raw[TOKEN_RANDOM_BYTES];
    const int fd = ::open("/dev/urandom", O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        return {};
    }
    size_t got = 0;
    while (got < sizeof(raw)) {
        const ssize_t chunk = ::read(fd, raw + got, sizeof(raw) - got);
        if (chunk < 0 && errno == EINTR) {
            continue;
        }
        if (chunk <= 0) {
            ::close(fd);
            return {};
        }
        got += static_cast<size_t>(chunk);
    }
    ::close(fd);

    constexpr char HEX[] = "0123456789abcdef";
    std::string out;
    out.reserve(sizeof(raw) * HEX_CHARS_PER_BYTE);
    for (unsigned char byte : raw) {
        out.push_back(HEX[byte >> HEX_DIGIT_BITS]);
        out.push_back(HEX[byte & HEX_DIGIT_MASK]);
    }
    return out;
}

std::string AgentBootstrap::ModuleNameFromMaps() noexcept
{
    // Our own shared library is mapped from <...>/haps/<module>/libs/...; any storage prefix
    // works (sandbox view or real path), only the module segment matters.
    std::FILE* maps = std::fopen("/proc/self/maps", "r");
    if (maps == nullptr) {
        return {};
    }
    static constexpr std::string_view MARKER = "/haps/";
    char line[MAPS_LINE_BYTES];
    std::string module;
    while (std::fgets(line, sizeof(line), maps) != nullptr) {
        const std::string_view text(line);
        const auto pos = text.find(MARKER);
        if (pos == std::string_view::npos) {
            continue;
        }
        const auto startPos = pos + MARKER.size();
        const auto slash = text.find('/', startPos);
        if (slash == std::string_view::npos || slash == startPos) {
            continue;
        }
        const std::string_view candidate = text.substr(startPos, slash - startPos);
        const auto after = text.find('/', slash + 1);
        if (after == std::string_view::npos) {
            continue;
        }
        const std::string_view section = text.substr(slash + 1, after - slash - 1);
        if (section != "libs" && section != "files" && section != "temp" && section != "cache") {
            continue;
        }
        if (candidate.empty() || candidate.size() > MAX_MODULE_NAME_LENGTH ||
            candidate.find('.') != std::string_view::npos) {
            continue;
        }
        module = std::string(candidate);
        break;
    }
    std::fclose(maps);
    return module;
}

std::string AgentBootstrap::DeriveCredentialPath() noexcept
{
    const char* env = std::getenv("KMP_CDP_TOKEN_DIR");
    if (env != nullptr) {
        return env[0] == '/' && std::strlen(env) < MAX_ENV_PATH_LENGTH ? std::string(env) + "/cdp.txt" : "";
    }
    std::string module = ModuleNameFromMaps();
    if (module.empty()) {
        module = "entry";
    }
    return "/data/storage/el2/base/haps/" + module + "/files/dfx/cdp.txt";
}

std::string AgentBootstrap::BundleNameFromProc() noexcept
{
    std::FILE* f = std::fopen("/proc/self/cmdline", "rb");
    if (f == nullptr) {
        return {};
    }
    char buf[HOST_NAME_BYTES] = {0};
    const size_t n = std::fread(buf, 1, sizeof(buf) - 1, f);
    std::fclose(f);
    if (n == 0) {
        return {};
    }
    std::string_view name(buf, ::strnlen(buf, n));
    if (name.empty() || name.front() == '/') {
        return {};
    }
    const auto colon = name.find(':');
    if (colon != std::string_view::npos) {
        name = name.substr(0, colon);
    }
    if (name.size() > MAX_HOST_NAME_LENGTH || name.find('/') != std::string_view::npos) {
        return {};
    }
    return std::string(name);
}

std::string AgentBootstrap::ToHostVisiblePath(const std::string& sandboxPath) noexcept
{
    static constexpr std::string_view SANDBOX_PREFIX = "/data/storage/el2/base/";
    if (sandboxPath.rfind(std::string(SANDBOX_PREFIX), 0) != 0) {
        return sandboxPath;
    }
    const std::string bundle = BundleNameFromProc();
    if (bundle.empty()) {
        return sandboxPath;
    }
    const long userId = static_cast<long>(::getuid() / USER_ID_BUCKET_SIZE);
    return "/data/app/el2/" + std::to_string(userId) + "/base/" + bundle + "/" +
           sandboxPath.substr(SANDBOX_PREFIX.size());
}

AgentBootstrap& AgentBootstrap::Instance() noexcept
{
    static AgentBootstrap inst;
    return inst;
}

void AgentBootstrap::SetCredentialDir(const std::string& dir) noexcept
{
    std::lock_guard lock(mutex_);
    if (ioThread_.has_value()) {
        return;
    }
    credentialDirConfigured_ = true;
    // A new directory holds no file of ours yet, so the published state resets with the path.
    credentialFileWritten_ = false;
    if (dir.empty() || dir.front() != '/' || dir.size() >= MAX_ENV_PATH_LENGTH) {
        credentialPath_.clear();
        return;
    }
    std::string base = dir;
    while (base.size() > 1 && base.back() == '/') {
        base.pop_back();
    }
    credentialPath_ = base + "/cdp.txt";
}

std::string AgentBootstrap::CredentialPath() const
{
    std::lock_guard lock(mutex_);
    // Only advertise a path once the file behind it exists: on a host without the app sandbox the
    // write fails, and a Host that received a path to nothing could never authenticate.
    return credentialFileWritten_ ? credentialPath_ : std::string();
}

void AgentBootstrap::WriteCredentialFileLocked() noexcept
{
    // The file is being replaced: until the rename below succeeds it no longer holds token_, and
    // every failure leaves the flag false rather than advertising a stale credential.
    credentialFileWritten_ = false;
    if (credentialPath_.empty() || token_.empty()) {
        return;
    }
    const auto slash = credentialPath_.find_last_of('/');
    if (slash != std::string::npos && slash > 0) {
        const std::string dir = credentialPath_.substr(0, slash);
        ::mkdir(dir.c_str(), CREDENTIAL_DIR_MODE);
    }
    // Write to a temp file, then rename: a reader either sees the old token or the new one,
    // never a half-written file.
    std::string tmpPath = credentialPath_ + ".XXXXXX";
    const int fd = ::mkstemp(tmpPath.data());
    if (fd < 0) {
        return;
    }
    if (::fcntl(fd, F_SETFD, FD_CLOEXEC) != 0 || ::fchmod(fd, CREDENTIAL_FILE_MODE) != 0) {
        ::close(fd);
        ::unlink(tmpPath.c_str());
        return;
    }
    const ssize_t written = ::write(fd, token_.data(), token_.size());
    ::close(fd);
    if (written != static_cast<ssize_t>(token_.size())) {
        ::unlink(tmpPath.c_str());
        return;
    }
    if (::rename(tmpPath.c_str(), credentialPath_.c_str()) != 0) {
        ::unlink(tmpPath.c_str());
        return;
    }
    credentialFileWritten_ = true;
}

void AgentBootstrap::RemoveCredentialFileLocked() noexcept
{
    credentialFileWritten_ = false;
    if (credentialPath_.empty()) {
        return;
    }
    ::unlink(credentialPath_.c_str());
}

bool AgentBootstrap::PrepareCredentialLocked() noexcept
{
    token_ = GenerateToken();
    WriteCredentialFileLocked();
    if (!credentialFileWritten_) {
        token_.clear();
        RemoveCredentialFileLocked();
        return false;
    }
    return true;
}

void AgentBootstrap::TakeOverSessionsLocked(uint16_t closeCode) noexcept
{
    for (auto& client : clients_) {
        if (client.isWebSocket && !client.isProfilerStream && client.fd >= 0) {
            // Tell the old Host why it lost the session, then drop it: the single slot is taken
            // over by the connection that just authenticated.
            CloseClientWith(client, closeCode);
            client.queuedFrames.clear();
            client.queuedBytes = 0;
        }
    }
    clients_.erase(std::remove_if(clients_.begin(), clients_.end(),
        [](const ClientConnection& c) { return c.fd < 0; }),
        clients_.end());
}

bool AgentBootstrap::IsDisabledByEnv() noexcept
{
    const char* env = std::getenv("KMP_CDP");
    if (env == nullptr) {
        return false;
    }
    return env[0] == '0' && env[1] == '\0';
}

int AgentBootstrap::PreferredPortFromEnv(int fallback) noexcept
{
    const char* env = std::getenv("KMP_CDP_PORT");
    if (env == nullptr || env[0] == '\0') {
        return fallback;
    }
    char* end = nullptr;
    const long port = std::strtol(env, &end, DECIMAL_RADIX);
    if (end == env || *end != '\0' || port <= 0 || port > MAX_TCP_PORT) {
        return fallback;
    }
    return static_cast<int>(port);
}

Kotlin_DebugAgentStatus AgentBootstrap::Start(int preferredPort) noexcept
{
    if (IsDisabledByEnv()) {
        return KMP_DEBUG_AGENT_ERR_DISABLED;
    }

    std::lock_guard lifecycleLock(stopMutex_);
    std::lock_guard lock(mutex_);
    if (ioThread_.has_value() && ioThread_->joinable()) {
        return KMP_DEBUG_AGENT_ERR_ALREADY;
    }
    if (!credentialDirConfigured_) {
        credentialPath_ = DeriveCredentialPath();
    }
    if (credentialPath_.empty()) {
        return KMP_DEBUG_AGENT_ERR_DISABLED;
    }

    stopRequested_.store(false, std::memory_order_release);
    CloseAllClients();
    server_.Close();

    const int portToTry = PreferredPortFromEnv(preferredPort);
    const int bound = server_.Listen(portToTry);
    if (bound < 0) {
        return KMP_DEBUG_AGENT_ERR_BIND;
    }

    runningPort_.store(bound, std::memory_order_release);
    if (!PrepareCredentialLocked()) {
        CleanupFailedStart();
        return KMP_DEBUG_AGENT_ERR_INTERNAL;
    }

    InitializeNotifyChannel();

    int profilerWakePipe[2] = {-1, -1};
    if (::pipe(profilerWakePipe) == 0) {
        profilerRawWakeReadFd_ = profilerWakePipe[0];
        profilerRawWakeWriteFd_ = profilerWakePipe[1];
        ::fcntl(profilerRawWakeReadFd_, F_SETFL, O_NONBLOCK);
        ::fcntl(profilerRawWakeWriteFd_, F_SETFL, O_NONBLOCK);
    }

    try {
        ioThread_.emplace(std::string_view("KmpDebugAgent"), [this]() { IoLoop(); });
        profilerRawThread_.emplace(std::string_view("KmpProfilerRaw"), [this]() { ProfilerRawLoop(); });
    } catch (...) {
        CleanupFailedStart();
        return KMP_DEBUG_AGENT_ERR_INTERNAL;
    }
    return KMP_DEBUG_AGENT_OK;
}

void AgentBootstrap::InitializeNotifyChannel() noexcept
{
    // Self-wakeup channel: written by the dfx_api callback once a log enters the ring, so the IO
    // thread returns from poll at once and pulls the logs, cutting the "runtime produced ->
    // read" wait from a full poll period down to microseconds. A socket pair is used rather than
    // a pipe because the producer runs on arbitrary application threads and a pipe write whose
    // read end is already gone raises SIGPIPE, which would terminate the debugged application.
    int notifyFds[NOTIFY_FDS] = {-1, -1};
    if (::socketpair(AF_UNIX, SOCK_STREAM, 0, notifyFds) == 0) {
        notifyReadFd_ = notifyFds[0];
        notifyWriteFd_ = notifyFds[1];
        ::fcntl(notifyReadFd_, F_SETFL, O_NONBLOCK);
        ::fcntl(notifyWriteFd_, F_SETFL, O_NONBLOCK);
        SuppressSigPipe(notifyReadFd_);
        SuppressSigPipe(notifyWriteFd_);
        dfx::RuntimeDfxSetLogNotifyHook(&AgentBootstrap::OnLogNotify, this);
    }
}

void AgentBootstrap::CleanupFailedStart() noexcept
{
    dfx::RuntimeDfxSetLogNotifyHook(nullptr, nullptr);
    if (notifyReadFd_ >= 0) {
        ::close(notifyReadFd_);
        notifyReadFd_ = -1;
    }
    if (notifyWriteFd_ >= 0) {
        ::close(notifyWriteFd_);
        notifyWriteFd_ = -1;
    }
    if (profilerRawWakeReadFd_ >= 0) {
        ::close(profilerRawWakeReadFd_);
        profilerRawWakeReadFd_ = -1;
    }
    if (profilerRawWakeWriteFd_ >= 0) {
        ::close(profilerRawWakeWriteFd_);
        profilerRawWakeWriteFd_ = -1;
    }
    server_.Close();
    runningPort_.store(-1, std::memory_order_release);
    token_.clear();
    // Thread creation failed after the credential was written; remove that stale credential.
    RemoveCredentialFileLocked();
}

void AgentBootstrap::Stop() noexcept
{
    std::lock_guard stopLock(stopMutex_);
    // Keep the listener alive until the IO thread exits: an atomic fd does not prevent reuse
    // between its load and accept(). Wake poll without closing that descriptor underneath it.
    stopRequested_.store(true, std::memory_order_release);
    OnLogNotify(this);
    WakeProfilerRawThread();

    {
        std::lock_guard lock(mutex_);
        CloseAllClients();
        RemoveCredentialFileLocked();
        token_.clear();
    }

    if (profilerRawThread_.has_value() && profilerRawThread_->joinable()) {
        profilerRawThread_->join();
    }
    if (ioThread_.has_value() && ioThread_->joinable()) {
        ioThread_->join();
    }

    // The unhook waits until no producer is inside the hook any more, so the descriptors closed
    // below cannot be written to (or reused under us) by a late log notification.
    dfx::RuntimeDfxSetLogNotifyHook(nullptr, nullptr);

    std::lock_guard lock(mutex_);
    server_.Close();
    // A connection whose handshake was still running during the first CloseAllClients() can
    // register after it, so close whatever the IO thread left behind before it exited, and take
    // the credential file back in case a rotation slipped past the first removal.
    CloseAllClients();
    RemoveCredentialFileLocked();
    ioThread_.reset();
    profilerRawThread_.reset();
    if (notifyReadFd_ >= 0) {
        ::close(notifyReadFd_);
        notifyReadFd_ = -1;
    }
    if (notifyWriteFd_ >= 0) {
        ::close(notifyWriteFd_);
        notifyWriteFd_ = -1;
    }
    if (profilerRawWakeReadFd_ >= 0) {
        ::close(profilerRawWakeReadFd_);
        profilerRawWakeReadFd_ = -1;
    }
    if (profilerRawWakeWriteFd_ >= 0) {
        ::close(profilerRawWakeWriteFd_);
        profilerRawWakeWriteFd_ = -1;
    }
    runningPort_.store(-1, std::memory_order_release);
}

void AgentBootstrap::NudgeProfilerRawDrain() noexcept
{
    Instance().WakeProfilerRawThread();
}

void AgentBootstrap::ResetProfilerRawDrainDiag() noexcept
{
    diagSendOkBatches_.store(0, std::memory_order_relaxed);
    diagSendWouldBlock_.store(0, std::memory_order_relaxed);
    diagSendPartial_.store(0, std::memory_order_relaxed);
    diagSendError_.store(0, std::memory_order_relaxed);
    diagPendingOutStalls_.store(0, std::memory_order_relaxed);
    diagRawFdClosed_.store(0, std::memory_order_relaxed);
}

AgentBootstrap::ProfilerRawDrainDiag AgentBootstrap::GetProfilerRawDrainDiag() noexcept
{
    ProfilerRawDrainDiag d{};
    d.sendOkBatches = diagSendOkBatches_.load(std::memory_order_relaxed);
    d.sendWouldBlock = diagSendWouldBlock_.load(std::memory_order_relaxed);
    d.sendPartial = diagSendPartial_.load(std::memory_order_relaxed);
    d.sendError = diagSendError_.load(std::memory_order_relaxed);
    d.pendingOutStalls = diagPendingOutStalls_.load(std::memory_order_relaxed);
    d.rawFdClosed = diagRawFdClosed_.load(std::memory_order_relaxed);
    return d;
}

void AgentBootstrap::WakeProfilerRawThread() noexcept
{
    if (profilerRawWakeWriteFd_ < 0) {
        return;
    }
    const char byte = 1;
    const ssize_t ignored = ::write(profilerRawWakeWriteFd_, &byte, 1);
    static_cast<void>(ignored);
}

void AgentBootstrap::DrainProfilerRawWakePipe() noexcept
{
    if (profilerRawWakeReadFd_ < 0) {
        return;
    }
    char buffer[64];
    ssize_t n = 0;
    while ((n = ::read(profilerRawWakeReadFd_, buffer, sizeof(buffer))) > 0) {
    }
}

Kotlin_DebugAgentStatus AgentBootstrap::IsRunning(int* outPort) const noexcept
{
    const int port = runningPort_.load(std::memory_order_acquire);
    if (outPort != nullptr) {
        *outPort = port;
    }
    return port >= 0 ? KMP_DEBUG_AGENT_OK : KMP_DEBUG_AGENT_ERR_INTERNAL;
}

int AgentBootstrap::GetPort() const noexcept
{
    return runningPort_.load(std::memory_order_acquire);
}

std::string AgentBootstrap::CurrentToken() const
{
    std::lock_guard lock(mutex_);
    return token_;
}

void AgentBootstrap::RotateToken() noexcept
{
    std::lock_guard lock(mutex_);
    // Stop() sets the flag before it takes the lock and removes the credential file under it, so a
    // rotation that loses that race would publish the file again after the removal and leave it
    // behind: the flag check under the same lock is what makes the removal final.
    if (stopRequested_.load(std::memory_order_acquire)) {
        return;
    }
    // A failed rotation leaves the token empty, which refuses every later upgrade: an agent that
    // cannot obtain a credential must stop accepting sessions instead of reusing the old token.
    static_cast<void>(PrepareCredentialLocked());
}

void AgentBootstrap::IoLoop() noexcept
{
    while (!stopRequested_.load(std::memory_order_acquire)) {
        if (!server_.IsOpen()) {
            break;
        }

        std::vector<pollfd> fds;
        bool hasPendingEvents = false;
        BuildPollSet(fds, &hasPendingEvents);
        if (stopRequested_.load(std::memory_order_acquire)) {
            break;
        }

        // When events are still pending, run the next round immediately (timeout=0) instead of
        // sending one batch per poll period and accumulating latency.
        const int timeoutMs = hasPendingEvents ? 0 : POLL_TIMEOUT_MS;
        const int ready = ::poll(fds.data(), static_cast<nfds_t>(fds.size()), timeoutMs);
        if (stopRequested_.load(std::memory_order_acquire)) {
            break;
        }
        if (ready < 0) {
            continue;
        }

        DrainNotifyIfReadable(fds, ready);
        if (stopRequested_.load(std::memory_order_acquire)) {
            break;
        }

        bool controlSessionEnded = false;
        DispatchClientEvents(fds, ready, &controlSessionEnded);
        if (controlSessionEnded) {
            RotateToken();
        }

        // Accepting reads the HTTP header in place, so it runs last: the round's log drain and
        // WebSocket traffic are already done, and one slow local connection only delays the next
        // poll instead of the session that is currently being served. Accepted cost: the read still
        // blocks this thread for up to HttpDiscovery::DEFAULT_READ_TIMEOUT_MS, so a slow handshake
        // defers log dispatch as well and a long burst in that window can overflow the ring. This is
        // a known limitation, not a solved one.
        if (ready > 0 && (fds[0].revents & POLLIN) != 0) {
            AcceptNewConnection();
        }
    }
}

void AgentBootstrap::BuildPollSet(std::vector<pollfd>& fds, bool* hasPendingEvents) noexcept
{
    fds.push_back({server_.Fd(), POLLIN, 0});

    std::lock_guard lock(mutex_);
    if (notifyReadFd_ >= 0) {
        fds.push_back({notifyReadFd_, POLLIN, 0});
    }
    for (const auto& c : clients_) {
        if (c.fd < 0 || c.isProfilerStream) {
            continue;
        }
        short events = POLLIN;
        if (c.HasPendingOut()) {
            events = static_cast<short>(events | POLLOUT);
        }
        fds.push_back({c.fd, events, 0});
        if (c.session != nullptr && c.session->HasPendingEvents()) {
            *hasPendingEvents = true;
        }
    }
}

void AgentBootstrap::AcceptNewConnection() noexcept
{
    const int clientFd = server_.AcceptConnection();
    if (clientFd >= 0) {
        HandleNewConnection(clientFd);
    }
}

void AgentBootstrap::DrainNotifyIfReadable(const std::vector<pollfd>& fds, int ready) noexcept
{
    if (ready <= 0 || notifyReadFd_ < 0) {
        return;
    }
    for (const auto& entry : fds) {
        if (entry.fd == notifyReadFd_ && (entry.revents & POLLIN) != 0) {
            DrainNotifyChannel();
            return;
        }
    }
}

size_t AgentBootstrap::FindClientIndexByFdLocked(int fd) const noexcept
{
    if (fd < 0) {
        return clients_.size();
    }
    for (size_t j = 0; j < clients_.size(); ++j) {
        if (clients_[j].fd == fd) {
            return j;
        }
    }
    return clients_.size();
}

size_t AgentBootstrap::FindControlClientIndexByFdLocked(int fd) const noexcept
{
    const size_t idx = FindClientIndexByFdLocked(fd);
    if (idx >= clients_.size() || clients_[idx].isProfilerStream) {
        return clients_.size();
    }
    return idx;
}

void AgentBootstrap::DispatchClientEvents(const std::vector<pollfd>& fds, int ready, bool* controlSessionEnded) noexcept
{
    std::unique_lock lock(mutex_);
    std::vector<size_t> toRemove;
    for (size_t i = 0; i < clients_.size(); ++i) {
        if (clients_[i].isProfilerStream) {
            continue;
        }
        const int controlFd = clients_[i].fd;
        HandleClientReadable(i, fds, ready, lock);
        const size_t idx = FindControlClientIndexByFdLocked(controlFd);
        if (idx >= clients_.size()) {
            continue;
        }
        if (!HandleClientWritable(idx)) {
            continue;
        }
        if (clients_[idx].isWebSocket) {
            *controlSessionEnded = true;
        }
        toRemove.push_back(idx);
    }
    for (auto it = toRemove.rbegin(); it != toRemove.rend(); ++it) {
        const size_t index = *it;
        if (index >= clients_.size()) {
            continue;
        }
        if (clients_[index].fd >= 0) {
            ::close(clients_[index].fd);
        }
        clients_.erase(clients_.begin() + static_cast<std::ptrdiff_t>(index));
    }
}

void AgentBootstrap::HandleClientReadable(
    size_t index, const std::vector<pollfd>& fds, int ready, std::unique_lock<std::mutex>& lock) noexcept
{
    if (ready <= 0 || !IsFdReadable(fds, clients_[index].fd)) {
        return;
    }
    HandleClientIO(clients_[index], lock);
}

bool AgentBootstrap::HandleClientWritable(size_t index) noexcept
{
    if (clients_[index].fd < 0) {
        return true;
    }
    FlushPendingEvents(clients_[index]);
    return clients_[index].fd < 0;
}

void AgentBootstrap::CollectProfilerRawPollFds(
    std::vector<pollfd>& fds,
    bool& hasPendingOut,
    bool& hasProfilerClient,
    bool profilingActive,
    bool hasRingData) noexcept
{
    hasPendingOut = false;
    hasProfilerClient = false;
    fds.clear();
    std::lock_guard lock(mutex_);
    if (profilerRawWakeReadFd_ >= 0) {
        fds.push_back({profilerRawWakeReadFd_, POLLIN, 0});
    }
    for (const auto& c : clients_) {
        if (!c.isProfilerStream || c.fd < 0) {
            continue;
        }
        hasProfilerClient = true;
        short events = POLLIN;
        if (c.HasPendingOut() || hasRingData) {
            events = static_cast<short>(events | POLLOUT);
        }
        (void)profilingActive;
        fds.push_back({c.fd, events, 0});
        if (c.HasPendingOut()) {
            hasPendingOut = true;
        }
    }
}

void AgentBootstrap::EraseDeadProfilerRawClientsLocked() noexcept
{
    clients_.erase(
        std::remove_if(clients_.begin(), clients_.end(),
            [](const ClientConnection& c) { return c.isProfilerStream && c.fd < 0; }),
        clients_.end());
}

void AgentBootstrap::ProfilerRawDrainBurstRound(bool profilingActive) noexcept
{
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    for (int pass = 0; pass < profilerDrainBurstPasses; ++pass) {
        const bool ringData = session.HasHostStreamData();
        if (!ringData && !profilingActive && pass > 0) {
            break;
        }
        bool progressed = false;
        {
            std::lock_guard lock(mutex_);
            for (auto& client : clients_) {
                if (!client.isProfilerStream || client.fd < 0) {
                    continue;
                }
                const bool hadOut = client.HasPendingOut();
                if (!hadOut && !ringData) {
                    continue;
                }
                FlushProfilerStream(client);
                if (client.fd >= 0 && (hadOut || session.HasHostStreamData())) {
                    progressed = true;
                }
            }
            EraseDeadProfilerRawClientsLocked();
        }
        if (!progressed || (!ringData && !profilingActive)) {
            break;
        }
    }
}

void AgentBootstrap::HandleProfilerRawInboundIo(int fd) noexcept
{
    if (fd < 0) {
        return;
    }
    const auto outcome = WebSocket::ReadTextFrame(fd, &stopRequested_);
    if (outcome.result != WebSocket::ReadResult::K_CLOSE && outcome.result != WebSocket::ReadResult::K_ERROR) {
        return;
    }
    std::lock_guard lock(mutex_);
    for (auto& client : clients_) {
        if (client.isProfilerStream && client.fd == fd) {
            CloseProfilerRawSocket(client);
            EraseDeadProfilerRawClientsLocked();
            break;
        }
    }
}

void AgentBootstrap::PollProfilerRawClientsReady(int ready, const std::vector<pollfd>& fds) noexcept
{
    if (ready <= 0) {
        return;
    }
    std::vector<int> readableFds;
    {
        std::lock_guard lock(mutex_);
        for (auto& client : clients_) {
            if (!client.isProfilerStream || client.fd < 0) {
                continue;
            }
            for (const auto& entry : fds) {
                if (entry.fd != client.fd || entry.revents == 0) {
                    continue;
                }
                const short hangup = static_cast<short>(POLLERR | POLLHUP | POLLNVAL);
#ifdef POLLRDHUP
                if (entry.revents & (hangup | POLLRDHUP)) {
#else
                if (entry.revents & hangup) {
#endif
                    CloseProfilerRawSocket(client);
                    break;
                }
                if (entry.revents & POLLIN) {
                    readableFds.push_back(client.fd);
                }
                break;
            }
        }
        EraseDeadProfilerRawClientsLocked();
    }
    for (const int fd : readableFds) {
        HandleProfilerRawInboundIo(fd);
    }
}

void AgentBootstrap::ProfilerRawLoop() noexcept
{
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    bool sendBackpressured = false;
    while (!stopRequested_.load(std::memory_order_acquire)) {
        std::vector<pollfd> fds;
        bool hasPendingOut = false;
        bool hasProfilerClient = false;
        const bool profilingActive = session.IsRunning();
        const bool hasRingData = session.HasHostStreamData();
        CollectProfilerRawPollFds(fds, hasPendingOut, hasProfilerClient, profilingActive, hasRingData);
        const bool sendWorkPending = hasRingData || hasPendingOut;

        if (stopRequested_.load(std::memory_order_acquire)) {
            break;
        }

        if (!hasProfilerClient) {
            const int timeoutMs = POLL_TIMEOUT_MS;
            if (fds.empty()) {
                std::this_thread::sleep_for(std::chrono::milliseconds(timeoutMs));
                continue;
            }
            (void)::poll(fds.data(), static_cast<nfds_t>(fds.size()), timeoutMs);
            DrainProfilerRawWakePipe();
            continue;
        }

        // Writable profiler fds return immediately. On send backpressure (pending out or ring
        // waiting with no POLLOUT), use POLL_TIMEOUT_MS and never drain until POLLOUT is set.
        const int timeoutMs =
            sendWorkPending && !sendBackpressured ? 0 : POLL_TIMEOUT_MS;
        const int ready = ::poll(fds.data(), static_cast<nfds_t>(fds.size()), timeoutMs);
        if (stopRequested_.load(std::memory_order_acquire)) {
            break;
        }
        if (ready < 0) {
            continue;
        }

        if (ready > 0 && profilerRawWakeReadFd_ >= 0) {
            for (const auto& entry : fds) {
                if (entry.fd == profilerRawWakeReadFd_ && (entry.revents & POLLIN)) {
                    DrainProfilerRawWakePipe();
                    break;
                }
            }
        }

        PollProfilerRawClientsReady(ready, fds);

        bool profilerOutReady = false;
        if (ready > 0) {
            for (const auto& entry : fds) {
                if (entry.fd == profilerRawWakeReadFd_) {
                    continue;
                }
                if ((entry.revents & POLLOUT) != 0) {
                    profilerOutReady = true;
                    break;
                }
            }
        }
        if (profilerOutReady) {
            ProfilerRawDrainBurstRound(profilingActive);
            sendBackpressured = false;
        } else if (sendWorkPending) {
            sendBackpressured = true;
        } else {
            sendBackpressured = false;
        }
    }
}

void AgentBootstrap::HandleNewConnection(int clientFd) noexcept
{
    HttpRequest request;
    if (!HttpDiscovery::ReadRequest(clientFd, request)) {
        ::close(clientFd);
        return;
    }

    const int port = runningPort_.load(std::memory_order_acquire);
    const std::string wsPath = HttpDiscovery::BuildPagePath();

    if (request.method == "GET" && request.path == "/json/version") {
        WriteAndClose(clientFd, HttpDiscovery::BuildJsonVersionResponse());
        return;
    }
    if (request.method == "GET" && request.path == "/json/list") {
        ServeJsonList(clientFd, port);
        return;
    }
    if (HttpDiscovery::IsWebSocketUpgrade(request, wsPath)) {
        // Reaping can rotate the credential; authenticate against the resulting token only.
        if (ReapDeadSession()) {
            RotateToken();
        }
        ServeWebSocketUpgrade(clientFd, request, CurrentToken());
        return;
    }
    if (HttpDiscovery::IsWebSocketUpgrade(request, HttpDiscovery::profilerRawPath)) {
        ServeProfilerRawUpgrade(clientFd, request, CurrentToken());
        return;
    }
    WriteAndClose(clientFd, HttpDiscovery::BuildNotFoundResponse());
}

void AgentBootstrap::ServeJsonList(int clientFd, int port) noexcept
{
    const std::string deviceCredentialPath = CredentialPath();
    const std::string hostCredentialPath = ToHostVisiblePath(deviceCredentialPath);
    const std::string shownPath = hostCredentialPath.empty() ? deviceCredentialPath : hostCredentialPath;
    WriteAndClose(clientFd,
        HttpDiscovery::BuildJsonListResponse(port, shownPath, deviceCredentialPath));
}

void AgentBootstrap::ServeWebSocketUpgrade(int clientFd, const HttpRequest& request,
    const std::string& token) noexcept
{
    if (!HttpDiscovery::IsAuthenticatedUpgrade(request, token)) {
        WriteAndClose(clientFd, HttpDiscovery::BuildUnauthorizedResponse());
        return;
    }

    const auto key = HttpDiscovery::ExtractHeader(request, "Sec-WebSocket-Key");
    // Handshake before take-over. A request that carries the token but dies mid-handshake used
    // to close the live session and rotate its token, which let any token holder interrupt a
    // working Host without ever completing an attach. Only a socket that finished the upgrade
    // counts as an attach.
    if (!WebSocket::PerformHandshake(clientFd, key)) {
        ::close(clientFd);
        return;
    }

    const bool tookOver = AttachSession(clientFd);
    if (tookOver) {
        RotateToken();
    }
}

void AgentBootstrap::ServeProfilerRawUpgrade(int clientFd, const HttpRequest& request,
    const std::string& token) noexcept
{
    if (!HttpDiscovery::IsAuthenticatedUpgrade(request, token)) {
        WriteAndClose(clientFd, HttpDiscovery::BuildUnauthorizedResponse());
        return;
    }
    const auto key = HttpDiscovery::ExtractHeader(request, "Sec-WebSocket-Key");
    if (!WebSocket::PerformHandshake(clientFd, key)) {
        ::close(clientFd);
        return;
    }
    {
        int sndbuf = kProfilerRawSocketSendBufBytes;
        static_cast<void>(::setsockopt(clientFd, SOL_SOCKET, SO_SNDBUF, &sndbuf, sizeof(sndbuf)));
    }
    std::lock_guard lock(mutex_);
    for (auto& client : clients_) {
        if (client.isProfilerStream && client.fd >= 0) {
            WebSocket::SendCloseFrame(client.fd);
            ::close(client.fd);
            client.fd = -1;
        }
    }
    ClientConnection conn;
    conn.fd = clientFd;
    conn.isWebSocket = true;
    conn.isProfilerStream = true;
    clients_.push_back(std::move(conn));
    WakeProfilerRawThread();
}

bool AgentBootstrap::AttachSession(int clientFd) noexcept
{
    bool tookOver = false;
    std::lock_guard lock(mutex_);
    for (const auto& client : clients_) {
        if (client.isWebSocket && !client.isProfilerStream && client.fd >= 0) {
            tookOver = true;
            break;
        }
    }
    if (tookOver) {
        // One control session; a new authenticated connection takes it over. CLOSE_TAKE_OVER is
        // only ever sent to the *old* Host so its UI can say "taken over".
        TakeOverSessionsLocked(CLOSE_TAKE_OVER);
    }
    ClientConnection conn;
    conn.fd = clientFd;
    conn.isWebSocket = true;
    conn.session = std::make_unique<CdpSession>();
    conn.lastPingMs = NowMs();
    conn.lastPongMs = NowMs();
    clients_.push_back(std::move(conn));
    return tookOver;
}

void AgentBootstrap::OnLogNotify(void* ctx) noexcept
{
    auto* self = static_cast<AgentBootstrap*>(ctx);
    if (self == nullptr || self->notifyWriteFd_ < 0) {
        return;
    }
    const char byte = 1;
    // Non-blocking write: a full channel means the IO thread is already awake, so EAGAIN is
    // ignored. WriteSome keeps a channel whose reader just went away from raising SIGPIPE.
    static_cast<void>(WebSocket::WriteSome(self->notifyWriteFd_, &byte, 1));
}

void AgentBootstrap::DrainNotifyChannel() noexcept
{
    if (notifyReadFd_ < 0) {
        return;
    }
    char buffer[SMALL_BUFFER_BYTES];
    // Disarm and drain in a loop: a log arriving between "disarm" and "read" sets the flag again
    // and its byte is consumed here; without looping, the next log would find the flag already
    // armed and skip the write, leaving no byte in the pipe — the IO thread then waits a full poll
    // period (20 ms) while the log sits in the ring. That lost wakeup showed up as logs arriving
    // in 20 ms bursts instead of immediately.
    // The iteration count is bounded so a saturated producer cannot keep this thread spinning; a
    // byte left in the pipe simply makes the next poll return at once.
    for (int round = 0; round < NOTIFY_DRAIN_ROUNDS; ++round) {
        dfx::RuntimeDfxResetLogNotify();
        bool drained = false;
        while (::read(notifyReadFd_, buffer, sizeof(buffer)) > 0) {
            drained = true;
        }
        if (!drained) {
            return;
        }
    }
}

void AgentBootstrap::FlushPendingEvents(ClientConnection& client) noexcept
{
        try {
        if (client.isProfilerStream) {
            FlushProfilerStream(client);
            return;
        }
        if (!client.isWebSocket || client.session == nullptr) {
            return;
        }

        // Liveness first: reaping a dead session must happen before any work is queued on it.
        KeepAlive(client);
        if (client.fd < 0) {
            return;
        }
        // Bound the batch by the outbound pipeline so a slow Host cannot overflow the event queue
        // in one round: once the frame queue is half full this round takes nothing, and the ring
        // remains the backlog whose evictions 30005 reports.
        const size_t eventRoom = client.session->EventRoom();
        const bool outboundBusy = client.queuedBytes * OUT_BUFFER_SLACK_FACTOR >= MAX_OUT_BUFFER_BYTES;
        const size_t maxTake = outboundBusy ? 0 : std::min(eventRoom, MAX_DRAIN_PER_LOOP);
        client.session->PublishPendingLogEvents(maxTake);
        // Asynchronous domains (KMPLeak) poll their producer queue here, on the IO thread: their
        // producers may be arbitrary app threads and must never touch the session directly.
        if (eventRoom > 0) {
            client.session->PublishPendingDomainEvents();
        }
        ReportResourceExhaustion(client);
        FlushNotices(client);
        if (client.fd < 0) {
            return;
        }
        const auto events = client.session->DrainEvents(MAX_DRAIN_PER_LOOP);
        if (events.empty()) {
            FlushClientOut(client);
            return;
        }

        // Target load: 5000 entries per 500 ms (~10k per second). Writing frame by frame makes each
        // 210 B frame its own TCP packet, which the small-packet rate of the hdc forwarding path caps
        // at ~7.9k frames per second on a real device, so the logs cannot be sent out and get dropped.
        // Frames are still enqueued one CDP event per frame (protocol unchanged), but flushing merges
        // several frames into one write; the rest waits for the next POLLOUT round, never blocking IO.
        for (const auto& event : events) {
            std::string frame;
            if (!WebSocket::AppendFrame(frame, event)) {
                // An event above the frame cap cannot be framed at all; it is skipped rather than
                // enqueued as an empty frame the Host would have to discard.
                continue;
            }
            EnqueueOutFrame(client, std::move(frame));
        }
        FlushClientOut(client);
    } catch (...) {
        // Same contract as HandleClientIO: never let an allocation failure escape.
        client.queuedFrames.clear();
        client.queuedBytes = 0;
    }
}

void AgentBootstrap::EnqueueOutFrame(ClientConnection& client, std::string frame) noexcept
{
    if (frame.empty()) {
        return;
    }
    if (frame.size() > MAX_SINGLE_FRAME_BYTES) {
        // Count the drop so the periodic 30004 notice can report it: a silently missing frame
        // looks like "the log line never existed" to the Host.
        ++client.droppedFrames;
        return;
    }
    client.queuedBytes += frame.size();
    client.queuedFrames.push_back(std::move(frame));
    DropOldestOutFrames(client);
}

void AgentBootstrap::DropOldestOutFrames(ClientConnection& client) noexcept
{
    // Drop only the oldest whole frames that have not entered the send window yet:
    //  - a half-written frame (pendingOut) must never be dropped, or WS framing breaks;
    //  - dropping on whole-frame boundaries lets the peer keep parsing the following frames,
    //    so the control session and the command channel stay usable.
    while (client.queuedBytes > MAX_OUT_BUFFER_BYTES && client.queuedFrames.size() > 1) {
        client.queuedBytes -= client.queuedFrames.front().size();
        client.queuedFrames.pop_front();
        ++client.droppedFrames;
    }
}

void AgentBootstrap::ReportDroppedFrames(ClientConnection& client) noexcept
{
    const uint64_t delta = client.droppedFrames - client.reportedDropped;
    if (delta == 0) {
        return;
    }
    client.reportedDropped = client.droppedFrames;
    // Send the notice once the buffer is drained or has fallen to the low-water mark: the notice
    // itself is then not dropped by an immediate overflow, so the host always sees the count.
    std::string notice = BuildBackpressureNotice(delta);
    client.queuedBytes += notice.size();
    client.queuedFrames.push_back(std::move(notice));
}

std::string AgentBootstrap::BuildBackpressureNotice(uint64_t dropped)
{
    // 30004: the business code goes to params.code, the detail carries source / dropped /
    // capacity, and the entry text is kept so clients that are not adapted still log a line.
    const std::string detail =
            "{\"source\":\"ws-out-queue\",\"dropped\":" + std::to_string(dropped) +
            ",\"capacity\":" + std::to_string(MAX_OUT_BUFFER_BYTES) + "}";
    const std::string params = DfxNoticeParams(DfxErrorCode::SESSION_DROPPED, detail,
        "Backpressure: the consumer reads too slowly, dropped " +
        std::to_string(dropped) + " oldest log entries (session stays usable)");
    const std::string payload = "{\"method\":\"Log.entryAdded\",\"params\":" + params + "}";
    std::string frame;
    if (!WebSocket::AppendFrame(frame, payload)) {
        return {};
    }
    return frame;
}

void AgentBootstrap::ReportResourceExhaustion(ClientConnection& client) noexcept
{
    if (!client.isWebSocket || client.session == nullptr) {
        return;
    }
    try {
        ReportCdpDrops(client);
        ReportCoroutineEvictions(client);
    } catch (...) {
        // Counters advance only after admission, so a later round can retry the notice.
    }
}

void AgentBootstrap::ReportCdpDrops(ClientConnection& client)
{
    client.pendingCdpDropped += client.session->TakeDroppedEvents();
    if (client.pendingCdpDropped == 0) {
        return;
    }
    const std::string detail = "{\"source\":\"cdp-event-queue\",\"dropped\":" +
        std::to_string(client.pendingCdpDropped) + ",\"droppedUnit\":\"events\",\"capacityUnit\":\"events\"," +
        "\"capacity\":" + std::to_string(CdpSession::MAX_PENDING_EVENTS) + "}";
    if (client.session->SendDfxNotice(DfxErrorCode::SESSION_DROPPED, detail,
        "Event queue full: dropped " + std::to_string(client.pendingCdpDropped) + " oldest events")) {
        client.pendingCdpDropped = 0;
    }
}

void AgentBootstrap::ReportCoroutineEvictions(ClientConnection& client)
{
    const auto state = dfx::RuntimeDfxGetCoroutineCollectionState();
    if (!state.enabled) {
        return;
    }
    if (state.sessionEpoch != client.reportedCoroutineEpoch) {
        client.reportedCoroutineEpoch = state.sessionEpoch;
        client.reportedEvicted = 0;
    }
    if (state.evicted <= client.reportedEvicted) {
        return;
    }
    const uint64_t delta = state.evicted - client.reportedEvicted;
    const std::string detail = "{\"source\":\"coroutine-table\",\"dropped\":" + std::to_string(delta) +
        ",\"droppedUnit\":\"jobs\",\"capacityUnit\":\"jobs\",\"sessionEpoch\":" +
        std::to_string(state.sessionEpoch) + ",\"capacity\":" +
        std::to_string(dfx::RuntimeDfxGetCoroutineTableCapacity()) + "}";
    if (client.session->SendDfxNotice(DfxErrorCode::SESSION_DROPPED, detail,
        "Coroutine registry full: evicted " + std::to_string(delta) + " oldest registrations", state.sessionEpoch)) {
        client.reportedEvicted = state.evicted;
    }
}

void AgentBootstrap::FlushNotices(ClientConnection& client)
{
    while (client.fd >= 0) {
        const auto* notice = client.session->PeekNotice();
        if (notice == nullptr) {
            return;
        }
        const auto epoch = client.session->PeekNoticeEpoch();
        if (epoch != 0) {
            const auto state = dfx::RuntimeDfxGetCoroutineCollectionState();
            if (!state.enabled || epoch != state.sessionEpoch) {
                client.session->PopNotice();
                continue;
            }
        }
        std::string frame;
        if (!WebSocket::AppendFrame(frame, *notice) ||
            client.OutPendingBytes() + frame.size() > MAX_OUT_BUFFER_BYTES) {
            return;
        }
        client.pendingOut += frame;
        client.session->PopNotice();
        FlushClientOut(client);
    }
}

namespace {
// A peer that closed (or reset) its side leaves the socket readable with no data: peeking tells
// the difference between "idle but alive" (EAGAIN) and "gone" (0 / error) without blocking.
bool PeerGone(int fd) noexcept
{
    char byte = 0;
    const ssize_t n = ::recv(fd, &byte, 1, MSG_PEEK | MSG_DONTWAIT);
    if (n > 0) {
        return false;
    }
    if (n == 0) {
        return true;
    }
    // Only a definite disconnect frees the slot: EAGAIN/EINTR (idle peer) and any unsupported
    // flag must keep the session, otherwise a single reattach would kick a live Host.
    switch (errno) {
        case ECONNRESET:
        case EPIPE:
        case ENOTCONN:
        case EBADF:
            return true;
        default:
            return false;
    }
}

} // namespace

bool AgentBootstrap::ReapDeadSession() noexcept
{
    std::lock_guard lock(mutex_);
    bool freed = false;
    for (auto& client : clients_) {
        if (client.isProfilerStream) {
            continue;
        }
        if (client.isWebSocket && client.fd >= 0 && PeerGone(client.fd)) {
            ::close(client.fd);
            client.fd = -1;
            client.queuedFrames.clear();
            client.queuedBytes = 0;
            freed = true;
        }
    }
    if (freed) {
        // These slots are already accounted for by the caller's rotation; do not rotate again
        // when the next IO round removes closed sessions after a new Host has authenticated.
        clients_.erase(std::remove_if(clients_.begin(), clients_.end(),
            [](const ClientConnection& client) { return client.fd < 0; }), clients_.end());
    }
    return freed;
}

void AgentBootstrap::KeepAlive(ClientConnection& client) noexcept
{
    const int64_t now = NowMs();
    if (client.lastPongMs != 0 && now - client.lastPongMs > KEEP_ALIVE_TIMEOUT_MS) {
        // A half-open link (forward torn down, app frozen, Host killed) keeps the single session
        // occupied forever and makes every later attach look like "another tool attached", so the
        // silent peer is reaped and the slot freed for a real reconnect.
        CloseClientWith(client, WebSocket::CLOSE_NORMAL);
        return;
    }
    if (now - client.lastPingMs < KEEP_ALIVE_INTERVAL_MS) {
        return;
    }
    client.lastPingMs = now;
    std::string ping;
    WebSocket::AppendPingFrame(ping);
    QueuePendingFrame(client, std::move(ping));
}

void AgentBootstrap::MaybeCloseProfilerStreamAfterDrain(ClientConnection& client) noexcept
{
    if (!client.isProfilerStream || client.fd < 0) {
        return;
    }
    if (client.HasPendingOut()) {
        return;
    }
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    if (session.IsRunning() || !session.HostProfilerRawCloseAfterDrain() || session.HasHostStreamData()) {
        return;
    }
    WebSocket::SendCloseFrame(client.fd);
    ::close(client.fd);
    client.fd = -1;
    session.ClearHostProfilerRawCloseAfterDrain();
    for (auto& c : clients_) {
        if (!c.isProfilerStream && c.session != nullptr) {
            c.session->NotifyProfilerHostStreamDrained();
        }
    }
}

void AgentBootstrap::CloseProfilerRawSocket(ClientConnection& client) noexcept
{
    if (client.fd < 0) {
        return;
    }
    diagRawFdClosed_.fetch_add(1, std::memory_order_relaxed);
    ::close(client.fd);
    client.fd = -1;
    client.pendingOut.clear();
    client.pendingOffset = 0;
}

bool AgentBootstrap::FlushProfilerSampleChunk(ClientConnection& client) noexcept
{
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    kotlin::dfx::profiling::RawStreamSpan a{};
    kotlin::dfx::profiling::RawStreamSpan b{};
    size_t count = 0;
    if (!session.PeekHostStream(&a, &b, &count) || count == 0) {
        return true;
    }
    size_t sentSamples = 0;
    std::string leftover;
    const int rc = WebSocket::SendBinaryFromRawSpans(
        client.fd, a, b, count, &leftover, &sentSamples);
    if (rc == WebSocket::kGatherWriteComplete || rc == WebSocket::kGatherWritePartial) {
        session.ConsumeHostStream(sentSamples);
    }
    if (rc == WebSocket::kGatherWritePartial && !leftover.empty()) {
        diagSendPartial_.fetch_add(1, std::memory_order_relaxed);
        client.pendingOut.append(leftover);
        client.pendingOffset = 0;
        return false;
    }
    if (rc == 0) {
        diagSendWouldBlock_.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    if (rc < 0) {
        diagSendError_.fetch_add(1, std::memory_order_relaxed);
        CloseProfilerRawSocket(client);
        return false;
    }
    diagSendOkBatches_.fetch_add(1, std::memory_order_relaxed);
    return true;
}

bool AgentBootstrap::FlushProfilerPauseChunk(
    ClientConnection& client,
    const kotlin::dfx::profiling::PauseMarker* pauses,
    size_t pauseN) noexcept
{
    if (pauseN == 0) {
        return true;
    }
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    uint8_t pauseChunk[kotlin::dfx::profiling::K_MAX_PAUSE_CHUNK_BYTES];
    const size_t pauseBytes = kotlin::dfx::profiling::PackWirePauseChunk(
        pauseChunk, sizeof(pauseChunk), pauses, pauseN);
    std::string leftover;
    const int rc = WebSocket::SendBinaryGather(
        client.fd, pauseChunk, pauseBytes, nullptr, 0, 0, &leftover);
    if (rc == WebSocket::kGatherWriteComplete || rc == WebSocket::kGatherWritePartial) {
        session.ConsumePauseStream(kotlin::dfx::profiling::PauseMarkerCountFromChunkBytes(pauseBytes));
    }
    if (rc == WebSocket::kGatherWritePartial && !leftover.empty()) {
        client.pendingOut.append(leftover);
        client.pendingOffset = 0;
        return false;
    }
    if (rc < 0) {
        CloseProfilerRawSocket(client);
        return false;
    }
    return rc == WebSocket::kGatherWriteComplete;
}

void AgentBootstrap::FlushProfilerStream(ClientConnection& client) noexcept
{
    if (client.HasPendingOut()) {
        FlushClientOut(client);
        if (client.HasPendingOut()) {
            diagPendingOutStalls_.fetch_add(1, std::memory_order_relaxed);
            return;
        }
        MaybeCloseProfilerStreamAfterDrain(client);
        if (client.fd < 0) {
            return;
        }
    }
    auto& session = kotlin::dfx::profiling::ProfilingSession::Instance();
    for (int n = 0; n < profilerDrainBatchesPerTurn; ++n) {
        kotlin::dfx::profiling::PauseMarker pauses[kotlin::dfx::profiling::K_MAX_PAUSE_MARKERS_PER_PEEK];
        const size_t pauseN = session.PeekPauseStream(
            pauses, kotlin::dfx::profiling::K_MAX_PAUSE_MARKERS_PER_PEEK);
        const bool hasSamples = session.HasHostStreamData();
        if (!hasSamples && pauseN == 0) {
            MaybeCloseProfilerStreamAfterDrain(client);
            return;
        }
        if (hasSamples && !FlushProfilerSampleChunk(client)) {
            return;
        }
        if (pauseN > 0 && !FlushProfilerPauseChunk(client, pauses, pauseN)) {
            return;
        }
    }
    MaybeCloseProfilerStreamAfterDrain(client);
}

void AgentBootstrap::FlushClientOut(ClientConnection& client) noexcept
{
    if (client.fd < 0) {
        return;
    }

    // Once drained (or at the low-water mark), send the deferred drop notice: this keeps the
    // oldest-first dropping visible to the host and the notice is not dropped again.
    const size_t slackBytes = client.queuedBytes * OUT_BUFFER_SLACK_FACTOR;
    if (client.droppedFrames > client.reportedDropped &&
        (!client.HasPendingOut() || slackBytes < MAX_OUT_BUFFER_BYTES)) {
        ReportDroppedFrames(client);
    }

    while (true) {
        // When the send window is empty, move whole frames from the pending queue (coalesced into
        // one batch to relieve the small-packet rate pressure).
        if (client.pendingOffset >= client.pendingOut.size()) {
            client.pendingOut.clear();
            client.pendingOffset = 0;
            while (!client.queuedFrames.empty() && client.pendingOut.size() < WRITE_BATCH_BYTES) {
                client.pendingOut += client.queuedFrames.front();
                client.queuedBytes -= client.queuedFrames.front().size();
                client.queuedFrames.pop_front();
            }
            if (client.pendingOut.empty()) {
                return;
            }
        }

        const char* data = client.pendingOut.data() + client.pendingOffset;
        const size_t len = client.pendingOut.size() - client.pendingOffset;
        const ssize_t written = WebSocket::WriteSome(client.fd, data, len);
        if (written < 0) {
            if (client.isProfilerStream) {
                diagRawFdClosed_.fetch_add(1, std::memory_order_relaxed);
            }
            ::close(client.fd);
            client.fd = -1;
            return;
        }
        if (written == 0) {
            // Kernel send buffer is full (backpressure): keep the data for the next POLLOUT round
            // and never block the event loop. The written prefix is compacted once it exceeds one
            // batch, so pendingOut cannot grow without bound.
            if (client.pendingOffset >= WRITE_BATCH_BYTES) {
                client.pendingOut.erase(0, client.pendingOffset);
                client.pendingOffset = 0;
            }
            return;
        }
        client.pendingOffset += static_cast<size_t>(written);
    }
}

bool AgentBootstrap::QueuePendingFrame(ClientConnection& client, std::string frame) noexcept
{
    if (client.fd < 0) {
        return false;
    }
    // Whole frames only: pendingOut always ends on a frame boundary, so appending here keeps the
    // Host's parser in step even while the frame ahead of it is still partly unwritten.
    //
    // Event frames are dropped when the queue overflows, because a missing log line is survivable
    // and reportable. These frames cannot be: the Host waits for the answer to the command it just
    // sent, and nothing gates the read side on this queue, so a peer that stops reading would grow
    // the buffer until the application dies. A peer that far behind is past saving, so the session
    // ends here instead of starving the process.
    const size_t backlog = client.pendingOut.size() - client.pendingOffset + client.queuedBytes;
    if (backlog + frame.size() > MAX_OUT_BUFFER_BYTES) {
        ::close(client.fd);
        client.fd = -1;
        return false;
    }
    client.pendingOut += std::move(frame);
    FlushClientOut(client);
    return client.fd >= 0;
}

void AgentBootstrap::CloseClientWith(ClientConnection& client, uint16_t code) noexcept
{
    std::string frame;
    WebSocket::AppendCloseFrame(frame, code);
    QueuePendingFrame(client, std::move(frame));
    if (client.fd >= 0) {
        ::close(client.fd);
        client.fd = -1;
    }
}

void AgentBootstrap::HandleClientIO(ClientConnection& client, std::unique_lock<std::mutex>& lock) noexcept
{
    const int clientFdSnapshot = client.fd;
    try {
        if (client.isProfilerStream) {
            const auto outcome = WebSocket::ReadTextFrame(client.fd, &stopRequested_);
            if (outcome.result == WebSocket::ReadResult::K_CLOSE ||
                outcome.result == WebSocket::ReadResult::K_ERROR) {
                CloseClientWith(client, WebSocket::CLOSE_NORMAL);
            }
            return;
        }
        if (!client.isWebSocket || client.session == nullptr) {
            ::close(client.fd);
            client.fd = -1;
            return;
        }

        // A ping that lands between fragments is answered from inside the read: the Host may wait
        // for that pong before sending the rest of the message, and the reply would otherwise leave
        // only after the last fragment - past the read timeout, which closes the session.
        const WebSocket::ControlReplySink controlReply = [this, &client](std::string&& reply) {
            return QueuePendingFrame(client, std::move(reply)) && !client.HasPendingOut();
        };
        // The caller holds mutex_, so the frame read must not outlive a Stop(): the abort flag
        // cuts a half-sent frame loose instead of waiting for the payload timeout.
        auto outcome = WebSocket::ReadTextFrame(client.fd, &stopRequested_, &controlReply,
            &client.partialText, &client.fragmentedText);
        if (outcome.sawPong) {
            client.lastPongMs = NowMs();
        }
        if (!outcome.reply.empty()) {
            if (!QueuePendingFrame(client, std::move(outcome.reply))) {
                return;
            }
        }
        if (!HandleReadResult(client, outcome.result)) {
            return;
        }

        if (IsKmpProfilerStopPayload(outcome.payload)) {
            // CpuSampler::Stop() joins worker threads; do not hold mutex_ or the whole agent stalls.
            // Do not use client& after unlock: profilerRawThread_ may erase clients_ entries.
            CdpSession* session = client.session.get();
            const int clientFd = client.fd;
            const std::string stopPayload = outcome.payload;
            if (session == nullptr || clientFd < 0) {
                return;
            }
            lock.unlock();
            const std::string reply = session->HandleMessage(stopPayload);
            lock.lock();
            const size_t idx = FindControlClientIndexByFdLocked(clientFd);
            if (idx >= clients_.size()) {
                return;
            }
            ClientConnection& live = clients_[idx];
            if (!reply.empty()) {
                std::string frame;
                if (!WebSocket::AppendFrame(frame, reply)) {
                    CloseClientWith(live, WebSocket::CLOSE_PROTOCOL_ERROR);
                    return;
                }
                QueuePendingFrame(live, std::move(frame));
            }
            return;
        }

        DispatchClientMessage(client, outcome.payload);
    } catch (...) {
        // Drop this Host if allocation fails instead of crossing the noexcept boundary.
        if (!lock.owns_lock()) {
            lock.lock();
        }
        const size_t idx = FindClientIndexByFdLocked(clientFdSnapshot);
        if (idx >= clients_.size()) {
            return;
        }
        ClientConnection& live = clients_[idx];
        if (live.fd >= 0) {
            ::close(live.fd);
            live.fd = -1;
        }
        live.pendingOut.clear();
        live.pendingOffset = 0;
        live.queuedFrames.clear();
        live.queuedBytes = 0;
    }
}

bool AgentBootstrap::HandleReadResult(ClientConnection& client, WebSocket::ReadResult result) noexcept
{
    switch (result) {
        case WebSocket::ReadResult::K_CONTROL_ONLY:
            return false;
        case WebSocket::ReadResult::K_ERROR:
            // Stop interrupts reads deliberately; only peer errors need a protocol close.
            if (!stopRequested_.load(std::memory_order_acquire)) {
                CloseClientWith(client, WebSocket::CLOSE_PROTOCOL_ERROR);
            } else {
                ::close(client.fd);
                client.fd = -1;
            }
            return false;
        case WebSocket::ReadResult::K_CLOSE:
            CloseClientWith(client, WebSocket::CLOSE_NORMAL);
            return false;
        case WebSocket::ReadResult::K_FRAME:
            return true;
    }
    return false;
}

void AgentBootstrap::DispatchClientMessage(ClientConnection& client, const std::string& payload)
{
    const std::string reply = client.session->HandleMessage(payload);
    if (reply.empty()) {
        return;
    }
    std::string frame;
    if (!WebSocket::AppendFrame(frame, reply)) {
        // Close an oversized response with a reason instead of leaving the Host waiting.
        CloseClientWith(client, WebSocket::CLOSE_PROTOCOL_ERROR);
        return;
    }
    QueuePendingFrame(client, std::move(frame));
}

void AgentBootstrap::RemoveClient(size_t index) noexcept
{
    std::lock_guard lock(mutex_);
    if (index < clients_.size()) {
        if (clients_[index].fd >= 0) {
            ::close(clients_[index].fd);
        }
        clients_.erase(clients_.begin() + static_cast<std::ptrdiff_t>(index));
    }
}

void AgentBootstrap::CloseAllClients() noexcept
{
    for (auto& c : clients_) {
        if (c.fd >= 0) {
            // Deliberate shutdown: send a meaningful close code (4002) first, so the client can
            // tell a device-side close from a killed process or a dropped link without waiting
            // for a timeout.
            if (c.isWebSocket && c.session != nullptr) {
                CloseClientWith(c, CLOSE_SHUTDOWN);
            } else {
                ::close(c.fd);
                c.fd = -1;
            }
        }
    }
    clients_.clear();
}

} // namespace debug_agent
} // namespace kmp
