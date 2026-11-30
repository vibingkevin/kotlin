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

#include "RuntimeDfxApi.h"

#include "coroutine/CoroutineRegistry.h"

#include "KString.h"
#include "Porting.h"
#include "Types.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdlib>
#include <cstring>
#include <thread>

namespace dfx {
void RuntimeDfxOnRuntimeEnable() noexcept
{
}

void RuntimeDfxOnRuntimeDisable() noexcept
{
    // Nothing to release yet: Runtime.enable only advertises domain support.
}

namespace {
// Lifetime protocol between a log producer and RuntimeDfxSetLogNotifyHook(nullptr, ...).

// Producer: raise the in-flight count, then load the entry point, then call it.
// Teardown: clear the entry point, then wait for the count to reach zero before returning.

// The three operations below are seq_cst on purpose. With acquire/release only, a producer can
// increment the count and reload the entry point while a teardown's clear is still sitting in a
// store buffer (the Dekker store-buffer shape): the teardown then reads a zero count, the
// producer reads the stale pointer, and the callback runs while the descriptors are being closed.
// seq_cst puts the count and the pointer in one total order, which rules that interleaving out:
// every producer ordered before the teardown's count read has already finished its call, and
// every producer ordered after it observes the cleared pointer. A Relacy model of this protocol
// passes 1e5 runs once the three operations are seq_cst.
std::atomic<LogNotifyFn> g_logNotifyFn{nullptr};
std::atomic<void*> g_logNotifyCtx{nullptr};
// Producers currently inside the hook. A teardown waits for it to reach zero before the agent
// closes the wakeup descriptors the hook writes to.
std::atomic<int> g_logNotifyInFlight{0};
// Fires only when no notification is currently pending, so each log entry does not write the pipe.
// Not part of the lifetime protocol: it only avoids redundant wakeups.
std::atomic<bool> g_logNotifyArmed{false};

/** Unified notification after a log enters the ring: fires once on the 0->1 edge, so one wakeup
 *  covers a whole batch of entries instead of one pipe write per entry. */
void NotifyLogConsumers() noexcept
{
    if (g_logNotifyFn.load(std::memory_order_acquire) == nullptr) {
        return;
    }
    // Account for every producer that might call the hook before it checks the coalescing flag;
    // teardown must wait for these early-return paths too, or a producer can arm after the final
    // reset and leave the next session without a wakeup.
    g_logNotifyInFlight.fetch_add(1, std::memory_order_seq_cst);
    const LogNotifyFn fn = g_logNotifyFn.load(std::memory_order_seq_cst);
    if (fn != nullptr && !g_logNotifyArmed.exchange(true, std::memory_order_acq_rel)) {
        fn(g_logNotifyCtx.load(std::memory_order_seq_cst));
    }
    g_logNotifyInFlight.fetch_sub(1, std::memory_order_seq_cst);
}

} // namespace

// Three-source capture: stdout / stderr line buffering.
// One fixed buffer per thread avoids dynamic allocation on the capture side;
// the whole line enters LogRingBuffer on flush.
namespace {
constexpr size_t CONSOLE_LINE_CAPACITY = 1024;   // aligned with LogRecord::message (1024 B)
// A UTF-8 continuation byte carries 10xxxxxx: a 0xC0 mask with a 0x80 value.
constexpr unsigned char UTF8_CONTINUATION_MASK = 0xC0;
constexpr unsigned char UTF8_CONTINUATION_BITS = 0x80;
// Suppression is a nesting counter: the cap only exists so a missing End cannot overflow it.
// Reaching the cap means a Begin/End pair was lost, which is why the value is deliberately small
// and independent of any call-site nesting depth in the runtime.
constexpr int CONSOLE_SUPPRESS_DEPTH_LIMIT = 8;
// Level scale shared with the runtime logging bridge: a captured line has to land on the same
// numbers the bridge reports (logging::Level: Error=1, Warning=2, Info=3, Debug=4).
constexpr int LOG_LEVEL_ERROR = 1;
constexpr int LOG_LEVEL_WARNING = 2;
constexpr int LOG_LEVEL_INFO = 3;
constexpr int LOG_LEVEL_DEBUG = 4;
constexpr const char* STDOUT_TAG = "stdout";
constexpr const char* STDERR_TAG = "stderr";
// stdout has no level of its own (an unmarked line stays Info); stderr is always Error.
constexpr int STDOUT_LEVEL = LOG_LEVEL_INFO;
constexpr int STDERR_LEVEL = LOG_LEVEL_ERROR;

/** ASCII case fold. Markers are ASCII, so this stays locale-independent. */
unsigned char FoldAscii(unsigned char value) noexcept
{
    return (value >= 'A' && value <= 'Z') ? static_cast<unsigned char>(value - 'A' + 'a') : value;
}

// ASCII case-insensitive prefix test; only ever applied to the fixed marker table below.
bool StartsWithIgnoreCase(const char* text, const char* prefix) noexcept
{
    while (*prefix != '\0') {
        if (*text == '\0') {
            return false;
        }
        if (FoldAscii(static_cast<unsigned char>(*text)) != FoldAscii(static_cast<unsigned char>(*prefix))) {
            return false;
        }
        ++text;
        ++prefix;
    }
    return true;
}

/**
 * Captured stdout may carry the writer's own level marker. Compose / ArkUI lines look like
 * "[DEBUG] VsyncOnDemand..." or "[INFO] ..."; a plain println has no marker.
 *
 * The stdout channel has no level of its own, so an unmarked line stays Info. A leading marker
 * (after spaces or tabs, any ASCII case) is mapped onto the DFX scale instead, which is what
 * makes the panel badge agree with the word already printed in the text. The marker is left in
 * the stored line: this only classifies, it does not rewrite the message.
 *
 * Longer spellings are listed before the shorter ones they share a prefix with ("[WARNING]"
 * before "[WARN]"). Stderr is not passed through here; that channel stays Error.
 */
int ConsoleLevelFromPrefix(const char* line) noexcept
{
    if (line == nullptr) {
        return STDOUT_LEVEL;
    }
    while (*line == ' ' || *line == '\t' || *line == '\r') {
        ++line;
    }

    struct Marker {
        const char* text;
        int level;
    };
    static constexpr Marker MARKERS[] = {
        {"[verbose]", LOG_LEVEL_DEBUG},
        {"[warning]", LOG_LEVEL_WARNING},
        {"[debug]", LOG_LEVEL_DEBUG},
        {"[error]", LOG_LEVEL_ERROR},
        {"[fatal]", LOG_LEVEL_ERROR},
        {"[info]", LOG_LEVEL_INFO},
        {"[warn]", LOG_LEVEL_WARNING},
    };
    for (const Marker& marker : MARKERS) {
        if (StartsWithIgnoreCase(line, marker.text)) {
            return marker.level;
        }
    }
    return STDOUT_LEVEL;
}

// Per-thread staging area for one console line: fragments without a newline accumulate here and the
// whole line enters the ring on flush, so a line is never split across records.
struct ConsoleLineBuffer {
    char data[CONSOLE_LINE_CAPACITY] = {};
    size_t length = 0;
    bool hasUnflushedStderr = false;   // whether the buffer holds stderr fragments (stderr wins when interleaved)
};

// Suppression count: > 0 means the current thread is inside the "upper hook already reported"
// window, so the lower hook must skip.
thread_local int g_consoleSuppressDepth = 0;
// Re-entrancy guard: copying a LogRecord produces no output, so this only defends against
// accidental re-entry (e.g. future allocator logging).
thread_local bool g_inConsoleAppend = false;

// Buffer owned by the calling thread; created on first capture, so threads that never print pay
// nothing for it.
ConsoleLineBuffer& ConsoleLineStore() noexcept
{
    static thread_local ConsoleLineBuffer buffer;
    return buffer;
}

/**
 * Wall clock (epoch ns).
 *
 * Every log record carries ONE clock in `timestampNs` — epoch nanoseconds — regardless of
 * whether it came from the runtime logging bridge or from stdout/stderr capture. Console rows are
 * rendered/sorted by the host with `new Date(timestamp)`, so a relative (process-uptime) stamp here
 * printed the uptime instead of the wall clock and broke ordering against runtime lines.
 * End-to-end latency is still measured with `generatedAtNs`, which uses the same epoch clock.
 */
int64_t WallClockNs() noexcept
{
    return static_cast<int64_t>(
        std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
}

// Flushes the buffered line; declared before AppendConsoleLine because the full-buffer case has to
// flush from inside the append loop.
void FlushConsoleLine(bool force) noexcept;

/**
 * Appends one captured chunk to the calling thread's line buffer.
 *
 * A newline inside the chunk ends the line, so the pending content is flushed as one record; a
 * chunk without a newline stays buffered until the caller declares the line end or the buffer
 * fills up, in which case the stored line is capped at LogRecord::message rather than dropped.
 * stderr fragments mark the whole line as stderr, because stderr wins when the two interleave.
 */
void AppendConsoleLine(const char* data, size_t length, bool isStderr) noexcept
{
    if (data == nullptr || g_inConsoleAppend) {
        return;
    }
    if (length == 0) {
        return;
    }
    if (!RuntimeDfxIsLogConsumerActive()) {
        return;   // no consumer attached: capture nothing
    }

    ConsoleLineBuffer& buffer = ConsoleLineStore();
    size_t consumed = 0;
    while (consumed < length) {
        // Line full: flush what is buffered first so long lines do not lose their tail (LogRecord holds 1024 B).
        if (buffer.length >= CONSOLE_LINE_CAPACITY - 1) {
            FlushConsoleLine(true);
        }
        const char* newline = static_cast<const char*>(std::memchr(data + consumed, '\n', length - consumed));
        const size_t chunk = (newline == nullptr ? length : static_cast<size_t>(newline - data) + 1) - consumed;
        const size_t room = CONSOLE_LINE_CAPACITY - 1 - buffer.length;
        size_t copied = chunk < room ? chunk : room;
        if (copied < chunk) {
            // A partial copy must not end inside a multi-byte character: the record would carry an
            // invalid sequence, and the JSON escaper passes those bytes through, so the whole text
            // frame could be rejected. Step back to the last character boundary and let the next
            // record carry that character in full.
            while (copied > 0 &&
                (static_cast<unsigned char>(data[consumed + copied]) & UTF8_CONTINUATION_MASK) ==
                UTF8_CONTINUATION_BITS) {
                --copied;
            }
            if (copied == 0) {
                // The whole remaining room belongs to one character: flush the complete line and
                // restart the copy, which always makes progress because the buffer is not empty.
                FlushConsoleLine(true);
                continue;
            }
        }
        std::copy_n(data + consumed, copied, buffer.data + buffer.length);
        buffer.length += copied;
        if (isStderr) {
            buffer.hasUnflushedStderr = true;
        }
        consumed += copied;
        if (newline != nullptr && copied == chunk) {
            FlushConsoleLine(false);
        }
    }
}

/**
 * Emits the buffered line as one ring record and empties the buffer.
 *
 * The level comes from the writer's own marker (stdout) or from the channel (stderr), and
 * classification never rewrites the stored text. `force` only skips the empty-buffer early return,
 * so the full-buffer path always ends with a normalized buffer; an empty buffer still emits no
 * record.
 */
void FlushConsoleLine(bool force) noexcept
{
    ConsoleLineBuffer& buffer = ConsoleLineStore();
    if (buffer.length == 0 && !force) {
        return;
    }
    if (buffer.length > 0) {
        buffer.data[buffer.length] = '\0';
        g_inConsoleAppend = true;
        // Both timestamps come from the same read: the record was produced and captured now.
        const int64_t nowNs = WallClockNs();
        const LogRingBuffer::LogEntry entry{
            buffer.hasUnflushedStderr ? STDERR_LEVEL : ConsoleLevelFromPrefix(buffer.data),
            buffer.hasUnflushedStderr ? STDERR_TAG : STDOUT_TAG,
            buffer.data,
            static_cast<int64_t>(konan::currentThreadId()),
            nowNs,
            nowNs,
        };
        LogRingBuffer::Instance().Append(entry);
        g_inConsoleAppend = false;
        NotifyLogConsumers();
    }
    buffer.length = 0;
    buffer.hasUnflushedStderr = false;
}

} // namespace

void RuntimeDfxOnConsoleChunk(
    const char* data, int32_t length, bool isStderr, bool isLineEnd, int64_t threadId) noexcept
{
    if (data == nullptr || length < 0) {
        return;
    }
    if (!RuntimeDfxIsLogConsumerActive()) {
        return;   // Release / no consumer: one atomic read and return
    }

    if (length > 0) {
        AppendConsoleLine(data, static_cast<size_t>(length), isStderr);
    }
    if (isLineEnd) {
        // println's line end is represented by this flag, including after an embedded newline or
        // for an empty string, because the delegated write is suppressed from capture.
        FlushConsoleLine(false);
    }
}

void RuntimeDfxConsoleSuppressBegin() noexcept
{
    if (g_consoleSuppressDepth < CONSOLE_SUPPRESS_DEPTH_LIMIT) {
        ++g_consoleSuppressDepth;
    }
}

void RuntimeDfxConsoleSuppressEnd() noexcept
{
    if (g_consoleSuppressDepth > 0) {
        --g_consoleSuppressDepth;
    }
}

bool RuntimeDfxIsConsoleSuppressed() noexcept
{
    return g_consoleSuppressDepth > 0;
}

bool RuntimeDfxIsLogConsumerActive() noexcept
{
    return g_logNotifyFn.load(std::memory_order_acquire) != nullptr;
}

void RuntimeDfxSetLogNotifyHook(LogNotifyFn fn, void* ctx) noexcept
{
    if (fn == nullptr) {
        // Unhook first, then wait for a producer that already entered the hook: the caller closes
        // the wakeup descriptors as soon as this returns, and a late write would land in a closed -
        // and possibly reused - descriptor. See the lifetime protocol above for why these are
        // seq_cst and why the wait is bounded (the callback is a single non-blocking write).
        g_logNotifyFn.store(nullptr, std::memory_order_seq_cst);
        while (g_logNotifyInFlight.load(std::memory_order_seq_cst) != 0) {
            std::this_thread::yield();
        }
        g_logNotifyCtx.store(nullptr, std::memory_order_seq_cst);
        g_logNotifyArmed.store(false, std::memory_order_release);
        return;
    }
    g_logNotifyCtx.store(ctx, std::memory_order_seq_cst);
    g_logNotifyFn.store(fn, std::memory_order_seq_cst);
}

void RuntimeDfxResetLogNotify() noexcept
{
    g_logNotifyArmed.store(false, std::memory_order_release);
}

void RuntimeDfxOnRuntimeLogEntry(
    int level, const char* tag, const char* message, int64_t threadId, int64_t timestampNs,
    int64_t generatedAtNs, bool truncated) noexcept
{
    LogRingBuffer::LogEntry entry{level, tag, message, threadId, timestampNs, generatedAtNs, truncated};
    LogRingBuffer::Instance().Append(entry);
    NotifyLogConsumers();
}

std::vector<LogRecord> RuntimeDfxTakeRuntimeLogEntries(size_t max)
{
    return LogRingBuffer::Instance().TakePending(max);
}

void RuntimeDfxClearRuntimeLogs() noexcept
{
    LogRingBuffer::Instance().ClearPending();
}

size_t RuntimeDfxGetRuntimeLogPendingCount() noexcept
{
    return LogRingBuffer::Instance().PendingCount();
}

uint64_t RuntimeDfxGetRuntimeLogDroppedCount() noexcept
{
    return LogRingBuffer::Instance().DroppedCount();
}

uint64_t RuntimeDfxTakeRuntimeLogDroppedDelta() noexcept
{
    return LogRingBuffer::Instance().TakeDroppedDelta();
}

size_t RuntimeDfxGetRuntimeLogCapacity() noexcept
{
    return LogRingBuffer::Capacity();
}

} // namespace dfx

extern "C" {
RUNTIME_EXPORT void KotlinDfxOnConsoleChunk(
    const char* data, int32_t length, bool isStderr, bool isLineEnd, int64_t threadId)
{
    dfx::RuntimeDfxOnConsoleChunk(data, length, isStderr, isLineEnd, threadId);
}

RUNTIME_EXPORT void KotlinDfxConsoleSuppressBegin()
{
    dfx::RuntimeDfxConsoleSuppressBegin();
}

RUNTIME_EXPORT void KotlinDfxConsoleSuppressEnd()
{
    dfx::RuntimeDfxConsoleSuppressEnd();
}

RUNTIME_EXPORT bool KotlinDfxIsConsoleCaptured()
{
    return dfx::RuntimeDfxIsLogConsumerActive();
}

// Runtime-side spelling of the same predicate: Logging.cpp asks it before building a record for
// the ring, so the two producers (console chunks and runtime logs) share one gate.
RUNTIME_EXPORT bool KotlinDfxIsLogConsumerActive()
{
    return dfx::RuntimeDfxIsLogConsumerActive();
}

RUNTIME_EXPORT bool KotlinDfxIsConsoleSuppressed()
{
    return dfx::RuntimeDfxIsConsoleSuppressed();
}

RUNTIME_EXPORT bool KotlinDfxIsCoroutineEnabled()
{
    return dfx::coroutine::CoroutineRegistry::Instance().IsEnabled();
}

RUNTIME_EXPORT KLong KotlinDfxObjectToNativePtr(KConstRef obj)
{
    return reinterpret_cast<KLong>(obj);
}

RUNTIME_EXPORT void KotlinDfxOnRuntimeLogEntry(
    int level, const char* tag, const char* message, int64_t threadId, int64_t timestampNs,
    int64_t generatedAtNs)
{
    dfx::RuntimeDfxOnRuntimeLogEntry(level, tag, message, threadId, timestampNs, generatedAtNs);
}

RUNTIME_EXPORT void KotlinDfxOnRuntimeLogEntryWithTruncation(
    int level, const char* tag, const char* message, int64_t threadId, int64_t timestampNs, int64_t generatedAtNs,
    bool truncated)
{
    dfx::RuntimeDfxOnRuntimeLogEntry(level, tag, message, threadId, timestampNs, generatedAtNs, truncated);
}

RUNTIME_EXPORT bool KotlinDfxGetJobJson(char* buffer, size_t capacity, KLong jobId)
{
    return dfx::RuntimeDfxGetJobJson(buffer, capacity, jobId);
}

RUNTIME_EXPORT KLong KotlinDfxOnJobCreatedTracked(KLong label, KLong jobId, KLong parentId)
{
    const auto sequence = dfx::coroutine::CoroutineRegistry::Instance().OnJobCreatedTracked(label, jobId, parentId);
    return static_cast<KLong>(sequence);
}

RUNTIME_EXPORT bool KotlinDfxClaimCompletionObserver(KLong jobId, KLong registrationId)
{
    return dfx::coroutine::CoroutineRegistry::Instance().ClaimCompletionObserver(
        jobId, static_cast<uint64_t>(registrationId));
}

RUNTIME_EXPORT void KotlinDfxResolveCompletionObserver(KLong jobId, KLong registrationId, KBoolean installed)
{
    dfx::coroutine::CoroutineRegistry::Instance().ResolveCompletionObserver(
        jobId, static_cast<uint64_t>(registrationId), installed);
}

RUNTIME_EXPORT void KotlinDfxOnJobBodyFinished(KLong jobId, KLong registrationId)
{
    dfx::coroutine::CoroutineRegistry::Instance().OnJobBodyFinished(jobId, static_cast<uint64_t>(registrationId));
}

RUNTIME_EXPORT void KotlinDfxOnJobTerminated(KLong jobId, KLong registrationId)
{
    dfx::coroutine::CoroutineRegistry::Instance().OnJobTerminated(jobId, static_cast<uint64_t>(registrationId));
}

RUNTIME_EXPORT KLong KotlinDfxGetCoroutineLabelMappingCount()
{
    return static_cast<KLong>(dfx::coroutine::CoroutineRegistry::Instance().LabelMappingCount());
}

RUNTIME_EXPORT KLong KotlinDfxBeginJobResume(KLong label, KLong jobId, KLong registrationId)
{
    return static_cast<KLong>(dfx::coroutine::CoroutineRegistry::Instance().BeginResume(
        label, jobId, static_cast<uint64_t>(registrationId)));
}

RUNTIME_EXPORT void KotlinDfxOnJobSuspendedActivation(KLong label, KLong jobId, KLong registrationId,
    KLong activation, KConstRef file, KInt line, KInt fromLibrary)
{
    if (activation == 0 || !dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    char* allocated = file == nullptr ? nullptr : CreateCStringFromString(file);
    dfx::coroutine::CoroutineRegistry::Instance().OnJobSuspendedActivation(
        label, jobId, allocated == nullptr ? "" : allocated, line, fromLibrary != 0,
        static_cast<uint64_t>(registrationId), static_cast<uint64_t>(activation));
    std::free(allocated);
}

RUNTIME_EXPORT void KotlinDfxOnJobResumedTracked(KLong label, KLong jobId, KLong registrationId)
{
    if (registrationId == 0 || !dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    dfx::coroutine::CoroutineRegistry::Instance().OnJobResumed(label, jobId, static_cast<uint64_t>(registrationId));
}

RUNTIME_EXPORT void KotlinDfxOnJobNamedTracked(KLong label, KLong jobId, KLong registrationId, KConstRef name)
{
    if (registrationId == 0 || !dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    char* allocated = name == nullptr ? nullptr : CreateCStringFromString(name);
    dfx::coroutine::CoroutineRegistry::Instance().OnJobNamed(
        label, jobId, allocated == nullptr ? "" : allocated, static_cast<uint64_t>(registrationId));
    std::free(allocated);
}

RUNTIME_EXPORT void KotlinDfxOnJobSuspendedTracked(KLong label, KLong jobId, KLong registrationId,
    KConstRef file, KInt line, KInt fromLibrary)
{
    if (registrationId == 0 || !dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    char* allocated = file == nullptr ? nullptr : CreateCStringFromString(file);
    dfx::coroutine::CoroutineRegistry::Instance().OnJobSuspended(
        label, jobId, allocated == nullptr ? "" : allocated, line, fromLibrary != 0,
        static_cast<uint64_t>(registrationId));
    std::free(allocated);
}

RUNTIME_EXPORT void KotlinDfxOnJobCreated(KLong label, KLong jobId, KLong parentId)
{
    dfx::RuntimeDfxOnJobCreated(label, jobId, parentId);
}

RUNTIME_EXPORT void KotlinDfxOnJobNamed(KLong label, KLong jobId, KConstRef name)
{
    if (!dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    const char* nameChars = "";
    char* allocated = nullptr;
    if (name != nullptr) {
        allocated = CreateCStringFromString(name);
        if (allocated != nullptr) {
            nameChars = allocated;
        }
    }
    dfx::RuntimeDfxOnJobNamed(label, jobId, nameChars);
    if (allocated != nullptr) {
        std::free(allocated);
    }
}

RUNTIME_EXPORT void KotlinDfxOnJobResumed(KLong label, KLong jobId)
{
    dfx::RuntimeDfxOnJobResumed(label, jobId);
}

RUNTIME_EXPORT void KotlinDfxOnJobSuspended(KLong label, KLong jobId, KConstRef file, KInt line, KInt fromLibrary)
{
    if (!dfx::coroutine::CoroutineRegistry::Instance().IsEnabled()) {
        return;
    }
    const char* fileChars = "";
    char* allocated = nullptr;
    if (file != nullptr) {
        allocated = CreateCStringFromString(file);
        if (allocated != nullptr) {
            fileChars = allocated;
        }
    }
    dfx::RuntimeDfxOnJobSuspended(label, jobId, fileChars, line, fromLibrary != 0);
    if (allocated != nullptr) {
        std::free(allocated);
    }
}

RUNTIME_EXPORT void KotlinDfxOnJobCompleted(KLong label, KLong jobId)
{
    dfx::RuntimeDfxOnJobCompleted(label, jobId);
}

RUNTIME_EXPORT void KotlinDfxOnJobCancelled(KLong label, KLong jobId)
{
    dfx::RuntimeDfxOnJobCancelled(label, jobId);
}

RUNTIME_EXPORT void KotlinDfxOnJobFailed(KLong label, KLong jobId)
{
    dfx::RuntimeDfxOnJobFailed(label, jobId);
}

} // extern "C"
