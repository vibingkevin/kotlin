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

#pragma once

#include <atomic>
#include <cstdint>
#include <deque>
#include <memory>
#include <mutex>
#include <optional>
#include <poll.h>
#include <string>
#include <vector>

#include "CdpSession.h"
#include "WebSocket.h"
#include "HttpDiscovery.h"
#include "TcpServer.h"
#include "concurrent/UtilityThread.hpp"
#include "export/kotlin_debug_agent.h"

namespace kotlin {
namespace dfx {
namespace profiling {
struct PauseMarker;
} // namespace profiling
} // namespace dfx
} // namespace kotlin

namespace kmp {
namespace debug_agent {
// Agent lifecycle and IO event loop (UtilityThread "KmpDebugAgent").
class AgentBootstrap {
public:
    static AgentBootstrap& Instance() noexcept;

    /** Sets the directory that holds cdp.txt (the app sandbox files dir). Must be called
     *  before Start(); an empty or relative directory disables startup. Ignored while running. */
    void SetCredentialDir(const std::string& dir) noexcept;

    Kotlin_DebugAgentStatus Start(int preferredPort) noexcept;
    void Stop() noexcept;
    Kotlin_DebugAgentStatus IsRunning(int* outPort) const noexcept;
    int GetPort() const noexcept;

    /** Host sampling started or profiler-raw attached — wake the dedicated raw drain thread. */
    static void NudgeProfilerRawDrain() noexcept;

    struct ProfilerRawDrainDiag {
        uint64_t sendOkBatches = 0;
        uint64_t sendWouldBlock = 0;
        uint64_t sendPartial = 0;
        uint64_t sendError = 0;
        uint64_t pendingOutStalls = 0;
        uint64_t rawFdClosed = 0;
    };
    static void ResetProfilerRawDrainDiag() noexcept;
    static ProfilerRawDrainDiag GetProfilerRawDrainDiag() noexcept;

    /** Maps the app-sandbox view of a path (/data/storage/el2/base/...) to the real storage
     *  path (/data/app/el2/<userId>/base/<bundle>/...) that hdc works with. */
    static std::string ToHostVisiblePath(const std::string& sandboxPath) noexcept;
    /** Name of the HAP module that hosts this library, read from its own mapping path in
     *  /proc/self/maps; empty when the mapping cannot name the module. */
    static std::string ModuleNameFromMaps() noexcept;

private:
    AgentBootstrap() = default;
    ~AgentBootstrap() = default;

    AgentBootstrap(const AgentBootstrap&) = delete;
    AgentBootstrap& operator=(const AgentBootstrap&) = delete;

    struct ClientConnection {
        int fd = -1;
        bool isWebSocket = false;
        bool isProfilerStream = false;
        std::unique_ptr<CdpSession> session;

        // --- Send side: managed per frame, so backpressure drops only on frame boundaries ---
        /** Bytes already admitted to the send window (may end mid-frame, so never dropped). */
        std::string pendingOut;
        /** Length of the written prefix in pendingOut (avoids a large memmove on every write). */
        size_t pendingOffset = 0;
        /** Complete WS frames not yet in the send window (backpressure drops the oldest here). */
        std::deque<std::string> queuedFrames;
        /** Total byte count held in queuedFrames. */
        size_t queuedBytes = 0;
        /** Frames dropped under backpressure (oldest only, never breaking the session). */
        uint64_t droppedFrames = 0;
        /** Dropped frames already reported; the delta is sent after drain, so not re-dropped. */
        uint64_t reportedDropped = 0;
        uint64_t pendingCdpDropped = 0;
        uint64_t reportedCoroutineEpoch = 0;
        uint64_t reportedEvicted = 0;
        /** Monotonic ms of the last ping sent / last frame or pong received (session liveness). */
        int64_t lastPingMs = 0;
        int64_t lastPongMs = 0;
        /** Inbound fragmented text message retained while a pong waits for POLLOUT. */
        std::string partialText;
        bool fragmentedText = false;

        [[nodiscard]] size_t OutPendingBytes() const noexcept
        {
            return pendingOut.size() - pendingOffset + queuedBytes;
        }
        [[nodiscard]] bool HasPendingOut() const noexcept
        {
            return OutPendingBytes() > 0;
        }
    };

    void IoLoop() noexcept;
    void ProfilerRawLoop() noexcept;
    void WakeProfilerRawThread() noexcept;
    void DrainProfilerRawWakePipe() noexcept;
    void FlushProfilerStream(ClientConnection& client) noexcept;
    bool FlushProfilerSampleChunk(ClientConnection& client) noexcept;
    void CloseProfilerRawSocket(ClientConnection& client) noexcept;
    bool FlushProfilerPauseChunk(
        ClientConnection& client,
        const kotlin::dfx::profiling::PauseMarker* pauses,
        size_t pauseN) noexcept;
    void CollectProfilerRawPollFds(
        std::vector<pollfd>& fds,
        bool& hasPendingOut,
        bool& hasProfilerClient,
        bool profilingActive,
        bool hasRingData) noexcept;
    void ProfilerRawDrainBurstRound(bool profilingActive) noexcept;
    void PollProfilerRawClientsReady(int ready, const std::vector<pollfd>& fds) noexcept;
    void HandleProfilerRawInboundIo(int fd) noexcept;
    void EraseDeadProfilerRawClientsLocked() noexcept;
    void MaybeCloseProfilerStreamAfterDrain(ClientConnection& client) noexcept;
    void InitializeNotifyChannel() noexcept;
    void CleanupFailedStart() noexcept;
    void DispatchClientMessage(ClientConnection& client, const std::string& payload);
    bool HandleReadResult(ClientConnection& client, WebSocket::ReadResult result) noexcept;
    /** One poll-round front half: listening socket, notify pipe and every live client fd. */
    void BuildPollSet(std::vector<pollfd>& fds, bool* hasPendingEvents) noexcept;
    /** Accepts at most one pending connection and runs the HTTP / WebSocket entry point. */
    void AcceptNewConnection() noexcept;
    /** Drains the self-wakeup pipe when its poll entry reported POLLIN. */
    void DrainNotifyIfReadable(const std::vector<pollfd>& fds, int ready) noexcept;
    /** Readable half of one client slot; caller holds mutex_ (unique_lock, may relock after stop). */
    void HandleClientReadable(
        size_t index, const std::vector<pollfd>& fds, int ready, std::unique_lock<std::mutex>& lock) noexcept;
    /** Write half of one client slot: flushes the send side, true when the slot is dead. */
    [[nodiscard]] bool HandleClientWritable(size_t index) noexcept;
    /** Dispatches every client slot for one poll round and collects the dead ones. */
    void DispatchClientEvents(const std::vector<pollfd>& fds, int ready, bool* controlSessionEnded) noexcept;
    /** Log-arrival callback (dfx_api invokes it after a log enters the ring): writes 1 byte to
     * the self-wakeup pipe. */
    static void OnLogNotify(void* ctx) noexcept;
    /** Drain the self-wakeup pipe and disarm the notification. */
    void DrainNotifyChannel() noexcept;
    void HandleNewConnection(int clientFd) noexcept;
    /** /json/list publishes the credential path, never the token. */
    void ServeJsonList(int clientFd, int port) noexcept;
    /** WebSocket upgrade branch: token check, handshake, then session take-over. */
    void ServeWebSocketUpgrade(int clientFd, const HttpRequest& request, const std::string& token) noexcept;
    /** Profiler-raw binary stream upgrade (separate from the CDP control socket). */
    void ServeProfilerRawUpgrade(int clientFd, const HttpRequest& request, const std::string& token) noexcept;
    /** Installs the just-handshaked socket as the single control session; true on take-over. */
    [[nodiscard]] bool AttachSession(int clientFd) noexcept;
    void HandleClientIO(ClientConnection& client, std::unique_lock<std::mutex>& lock) noexcept;
    void FlushPendingEvents(ClientConnection& client) noexcept;
    void KeepAlive(ClientConnection& client) noexcept;
    /** Closes sessions whose peer is already gone; true when the single slot is free afterwards. */
    bool ReapDeadSession() noexcept;
    /** Non-blocking flush of one connection's send buffer; if it is not writable, keep the data
     * for POLLOUT. */
    void FlushClientOut(ClientConnection& client) noexcept;
    /** Enqueue one complete WS frame (triggers the backpressure check). */
    void EnqueueOutFrame(ClientConnection& client, std::string frame) noexcept;
    /**
     * Queue one frame that must reach the Host (pong reply, command response, close notice). It is
     * placed behind the bytes still pending instead of into the droppable event queue, so a direct
     * write can never interleave with the tail of a frame the socket has not accepted yet. Returns
     * false once the connection is gone: closed by the write, or dropped for exceeding the cap.
     */
    bool QueuePendingFrame(ClientConnection& client, std::string frame) noexcept;
    /** Queue a close frame carrying a reason, then drop the connection. */
    void CloseClientWith(ClientConnection& client, uint16_t code) noexcept;
    /** Backpressure: when the buffer exceeds the cap, drop the **oldest** pending frames (this
     * keeps WS framing intact and the session alive). */
    void DropOldestOutFrames(ClientConnection& client) noexcept;
    /** Backpressure notice frame: tells the host how many of the oldest entries were dropped. */
    [[nodiscard]] static std::string BuildBackpressureNotice(uint64_t dropped);
    /** Once the buffer is drained or at the low-water mark, send the deferred drop notice (here
     * it cannot be dropped again). */
    void ReportDroppedFrames(ClientConnection& client) noexcept;
    /**
     * Resource-exhaustion report (30004): take the event-queue drop count and the eviction delta,
     * and enqueue one event carrying a business code for each.
     * Emitted only when the delta > 0; zero overhead on the normal path.
     */
    void ReportResourceExhaustion(ClientConnection& client) noexcept;
    void ReportCdpDrops(ClientConnection& client);
    void ReportCoroutineEvictions(ClientConnection& client);
    void FlushNotices(ClientConnection& client);
    /** Caller holds mutex_. Locates any live client slot by fd after clients_ may have shifted. */
    [[nodiscard]] size_t FindClientIndexByFdLocked(int fd) const noexcept;
    /** Caller holds mutex_. Locates a control (non-profiler-stream) client by fd. */
    [[nodiscard]] size_t FindControlClientIndexByFdLocked(int fd) const noexcept;
    void RemoveClient(size_t index) noexcept;
    void CloseAllClients() noexcept;

    [[nodiscard]] std::string CurrentToken() const;
    void RotateToken() noexcept;
    /** Writes token_ to credentialPath_ (0600, atomic rename); no-op when the path is empty. */
    void WriteCredentialFileLocked() noexcept;
    bool PrepareCredentialLocked() noexcept;
    void RemoveCredentialFileLocked() noexcept;
    /** Closes every live WebSocket session (new connection takes over the single slot). */
    void TakeOverSessionsLocked(uint16_t closeCode) noexcept;
    /** Path of the published credential file, or empty while no file exists behind it. */
    [[nodiscard]] std::string CredentialPath() const;

    static bool IsDisabledByEnv() noexcept;
    static int PreferredPortFromEnv(int fallback) noexcept;
    static std::string GenerateToken() noexcept;
    /** Sandbox credential path when the app did not provide one: env KMP_CDP_TOKEN_DIR, else
     *  derived from our own module sandbox (OHOS: <sandbox>/haps/<module>/files/dfx/cdp.txt). */
    static std::string DeriveCredentialPath() noexcept;
    /** Bundle name of the running app, taken from /proc/self/cmdline. */
    static std::string BundleNameFromProc() noexcept;

    // Latency budget: poll period is 5, so that the runtime-to-IO-thread
    // handoff stays <= 5 ms; the log self-wakeup pipe makes new logs readable almost
    // immediately, so 5 ms is only a fallback.
    static constexpr int POLL_TIMEOUT_MS = 5;
    static constexpr int profilerDrainBatchesPerTurn = 512;
    static constexpr int profilerDrainBurstPasses = 64;
    // Upper bound on disarm+drain rounds per wakeup: closes the notify lost-wakeup window without
    // letting a saturated producer keep the IO thread spinning inside the drain loop.
    static constexpr int NOTIFY_DRAIN_ROUNDS = 8;
    // Max events dispatched per loop: one publish round is bounded by the ring capacity (1024),
    // so 1024 drains a full round without monopolizing the IO thread for long.
    static constexpr size_t MAX_DRAIN_PER_LOOP = 1024;
    // Coalescing batch for a single write: the same order of magnitude as the MSS, turning "one
    // small TCP packet per frame" into "one segment per batch".
    static constexpr size_t WRITE_BATCH_BYTES = 64 * 1024;
    // Per-connection unsent buffer cap: when the peer stops reading, drop the oldest (the control
    // session stays usable); never disconnect because of it.
    static constexpr size_t MAX_OUT_BUFFER_BYTES = 4 * 1024 * 1024;
    // Per-frame cap: abnormally large frames are dropped outright, so a single frame cannot fill
    // the buffer and make dropping per frame impossible.
    static constexpr size_t MAX_SINGLE_FRAME_BYTES = 1024 * 1024;
    /** Liveness probe period for the single Host session (Host browsers answer pings natively). */
    static constexpr int64_t KEEP_ALIVE_INTERVAL_MS = 5000;
    /** A peer that answers nothing for this long is treated as gone and the session is freed. */
    static constexpr int64_t KEEP_ALIVE_TIMEOUT_MS = 12000;
    /** Close code sent to the *old* Host when an authenticated connection takes the slot over. */
    static constexpr uint16_t CLOSE_TAKE_OVER = 4001;
    /** Close code sent to the Host on a deliberate device-side shutdown (not a killed process). */
    static constexpr uint16_t CLOSE_SHUTDOWN = 4002;

    // Serializes Start/Stop without holding mutex_ while joining the IO thread.
    std::mutex stopMutex_;
    mutable std::mutex mutex_;
    std::optional<kotlin::UtilityThread> ioThread_;
    std::optional<kotlin::UtilityThread> profilerRawThread_;
    TcpServer server_;
    int notifyReadFd_ = -1;
    int notifyWriteFd_ = -1;
    int profilerRawWakeReadFd_ = -1;
    int profilerRawWakeWriteFd_ = -1;
    std::vector<ClientConnection> clients_;
    std::atomic<bool> stopRequested_{false};
    std::atomic<int> runningPort_{-1};
    std::string token_;
    /** Absolute path of the credential file; explicit empty configuration disables startup. */
    std::string credentialPath_;
    bool credentialDirConfigured_ = false;
    /** True only while the file at credentialPath_ holds the current token. */
    bool credentialFileWritten_ = false;

    static std::atomic<uint64_t> diagSendOkBatches_;
    static std::atomic<uint64_t> diagSendWouldBlock_;
    static std::atomic<uint64_t> diagSendPartial_;
    static std::atomic<uint64_t> diagSendError_;
    static std::atomic<uint64_t> diagPendingOutStalls_;
    static std::atomic<uint64_t> diagRawFdClosed_;
};

} // namespace debug_agent
} // namespace kmp
