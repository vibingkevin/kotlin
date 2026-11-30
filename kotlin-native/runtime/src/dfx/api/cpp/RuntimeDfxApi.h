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

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "log/LogRingBuffer.h"
#include "coroutine/CoroutineSnapshot.h"

namespace dfx {
// Runtime DFX API consumed by the CDP domain layer.
void RuntimeDfxOnRuntimeEnable() noexcept;
void RuntimeDfxOnRuntimeDisable() noexcept;

// RuntimeLog entry points and the consumer queue. dfx_api is always linked; the main runtime
// can call it safely.
void RuntimeDfxOnRuntimeLogEntry(
    int level, const char* tag, const char* message, int64_t threadId, int64_t timestampNs,
    int64_t generatedAtNs, bool truncated = false) noexcept;
/**
 * Removes and returns up to `max` oldest unconsumed records (ascending sequence order). The ring is
 * a consumer queue: a taken record is gone and a later Log.enable / reconnect cannot replay it.
 */
std::vector<LogRecord> RuntimeDfxTakeRuntimeLogEntries(size_t max);
/** Drops every unconsumed record: the Host cleared its console, so nothing may be replayed. */
void RuntimeDfxClearRuntimeLogs() noexcept;
/** Whether a consumer (the Debug Agent) is attached: when not attached every collection entry
 *  returns immediately (near-zero overhead in Release). */
bool RuntimeDfxIsLogConsumerActive() noexcept;
// Three-source capture: stdout / stderr (Kotlin print/println, System.err.*, C++ consolePrintf/
// consoleErrorf). It feeds the same ring buffer as the runtime log and differs only in tag/level
// (stdout = INFO, stderr = ERROR). Called from Console.cpp (semantic layer, knows about line
// endings) and from Porting.cpp (fallback layer covering direct C++ calls). `isLineEnd` is true
// when the write ends with a newline; the fallback layer passes false for fragments without one and
// the line buffer aggregates them. The suppression window opened by ConsoleSuppressBegin/End keeps
// the two hook layers from capturing the same content twice.
void RuntimeDfxOnConsoleChunk(
    const char* data, int32_t length, bool isStderr, bool isLineEnd, int64_t threadId) noexcept;
void RuntimeDfxConsoleSuppressBegin() noexcept;
void RuntimeDfxConsoleSuppressEnd() noexcept;
/** Whether the current thread is inside the suppression window (the lower porting hook skips
 *  duplicate capture based on it). */
bool RuntimeDfxIsConsoleSuppressed() noexcept;

/** Unconsumed backlog size waiting for the agent (0 .. ring capacity). */
size_t RuntimeDfxGetRuntimeLogPendingCount() noexcept;

// Log-arrival notification: fires once on the 0 -> 1 edge each time a log enters the ring.
// Debug/Profile: registered by the Debug Agent (writes the self-wakeup pipe); when unregistered
// in Release it is a single atomic read with no side effects.
using LogNotifyFn = void (*)(void* ctx) noexcept;
void RuntimeDfxSetLogNotifyHook(LogNotifyFn fn, void* ctx) noexcept;
/** Called by the consumer before draining: disarms so subsequent logs can trigger the callback
 *  again (no lost wakeups). */
void RuntimeDfxResetLogNotify() noexcept;

/** Enables collection, clearing records only when transitioning from disabled. */
void RuntimeDfxOnCoroutineEnable() noexcept;
/** Disables collection while retaining the current records. */
void RuntimeDfxOnCoroutineDisable() noexcept;
/** Writes the tree as JSON; disabled collection returns an empty jobs array. */
bool RuntimeDfxGetJobTreeJson(char* buf, size_t cap) noexcept;
/** Dynamically sized JSON to avoid a too-small fixed buffer. */
std::string RuntimeDfxGetJobTreeJsonString();
/** Protocol query: state and tree are captured in one registry snapshot. */
CoroutineQueryResult RuntimeDfxGetJobTreeSnapshot();
/** Atomic collection epoch and session eviction count for incremental notices. */
CoroutineCollectionState RuntimeDfxGetCoroutineCollectionState() noexcept;
/** Writes one Job as JSON; returns false if the buffer cannot hold it. */
bool RuntimeDfxGetJobJson(char* buf, size_t cap, int64_t jobId) noexcept;
/** Returns one retained Job as JSON, or a null Job if absent. */
std::string RuntimeDfxGetJobJsonString(int64_t jobId);
/** Protocol query: distinguishes disabled, absent and found without a separate preflight lookup. */
CoroutineQueryResult RuntimeDfxGetJobSnapshot(int64_t jobId);

// Coroutine collection state and capacity diagnostics.
/** Whether collection was enabled by the agent (KMPCoroutine.enable). */
bool RuntimeDfxIsCoroutineEnabled() noexcept;
/** Whether the Job is in the active table; absent Job queries return a null node. */
bool RuntimeDfxIsJobRegistered(int64_t jobId) noexcept;
/** Jobs dropped by table-full eviction (monotonic, cumulative). */
uint64_t RuntimeDfxGetCoroutineEvictedCount() noexcept;
/** Registry capacity (1024), reported in the 30004 detail. */
size_t RuntimeDfxGetCoroutineTableCapacity() noexcept;

// Log error-code surface (30005 backfill completeness)
/** Log records lost to ring-buffer overwrite (monotonic, cumulative). */
uint64_t RuntimeDfxGetRuntimeLogDroppedCount() noexcept;
/** Evictions since the previous call, reset on read: the delta carried by one 30005 notice. */
uint64_t RuntimeDfxTakeRuntimeLogDroppedDelta() noexcept;
/** Ring capacity (1024), reported in Log.enable stats. */
size_t RuntimeDfxGetRuntimeLogCapacity() noexcept;

// Probe events update active Job records; terminal events remove their records and label mappings.
void RuntimeDfxOnJobCreated(long label, long jobId, long parentId) noexcept;
void RuntimeDfxOnJobNamed(long label, long jobId, const char* name) noexcept;

void RuntimeDfxOnJobResumed(long label, long jobId) noexcept;
void RuntimeDfxOnJobSuspended(long label, long jobId, const char* file, int line, bool fromLibrary) noexcept;
void RuntimeDfxOnJobCompleted(long label, long jobId) noexcept;
void RuntimeDfxOnJobCancelled(long label, long jobId) noexcept;
/** Abnormal completion: the coroutine ended with a non-cancellation exception. */
void RuntimeDfxOnJobFailed(long label, long jobId) noexcept;

} // namespace dfx

// C entry points called from the console hooks (Console.cpp, Porting.cpp) and from the Kotlin
// logging side. Declared here so callers include this header instead of re-declaring the symbols.
extern "C" {
void KotlinDfxOnConsoleChunk(const char* data, int32_t length, bool isStderr, bool isLineEnd,
    int64_t threadId);
void KotlinDfxConsoleSuppressBegin();
void KotlinDfxConsoleSuppressEnd();
bool KotlinDfxIsConsoleCaptured();
bool KotlinDfxIsConsoleSuppressed();
}
