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

#ifndef KOTLIN_NATIVE_DFX_COROUTINE_REGISTRY_H
#define KOTLIN_NATIVE_DFX_COROUTINE_REGISTRY_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>

#include "coroutine/CoroutineSnapshot.h"

namespace dfx {
namespace coroutine {

enum class JobState : int {
    CREATED = 0,
    RUNNING = 1,
    SUSPENDED = 2,
    COMPLETED = 3,
};

enum class CompletionObserverState { UNREQUESTED, INSTALLING, INSTALLED, DECLINED };

struct JobRecord {
    int64_t label = 0;
    int64_t creationLabel = 0;
    int64_t jobId = 0;
    // Raw parent id as reported by the probes, even when that parent is not registered (Scope /
    // SupervisorJob never runs a coroutine body). The serializer resolves the edge against the
    // live set of each frame, so a parent that registers later attaches its children without any
    // placeholder record.
    int64_t parentId = 0;
    // Coroutine name resolved by the application (kotlinx CoroutineName). Empty when
    // the Job is unnamed or the application installed no name resolver; the panel then shows the id.
    std::string name;
    JobState state = JobState::CREATED;
    std::string suspendFile;
    int suspendLine = -1;
    // True when suspendFile/Line is the fallback taken from inside the coroutine
    // library (kotlinx.coroutines / kotlin.coroutines). Once a user-code site is known for the
    // current suspension chain, later library-internal frames must not overwrite it.
    bool suspendSiteFromLibrary = false;
    // Registration order, used to evict the oldest active Job when the table is full.
    uint64_t registeredAt = 0;
    CompletionObserverState completionObserver = CompletionObserverState::UNREQUESTED;
    bool bodyFinished = false;
    uint64_t activation = 0;
};

// Thread-safe coroutine Job registry recording only the real Jobs reported by DebugProbes.
// Terminal events remove records immediately. Only creation admits records; unknown resume and
// suspend events are ignored, so a removed lifetime cannot be resurrected by a late event.
class CoroutineRegistry final {
public:
    static constexpr size_t maxActive = 1024;

    /** Returns the process-wide registry. */
    static CoroutineRegistry& Instance() noexcept;

    CoroutineRegistry(const CoroutineRegistry&) = delete;
    CoroutineRegistry& operator=(const CoroutineRegistry&) = delete;
    CoroutineRegistry(CoroutineRegistry&&) = delete;
    CoroutineRegistry& operator=(CoroutineRegistry&&) = delete;

    /** Clears retained records on a disabled-to-enabled transition. */
    void SetEnabled(bool enabled) noexcept;
    /** Reports whether probe events are being collected. */
    bool IsEnabled() const noexcept;

    /** Registers a Job; duplicate creation preserves its state and registration order. */
    void OnJobCreated(int64_t label, int64_t jobId, int64_t parentId) noexcept;
    /** Returns the registration sequence, or zero when collection is disabled. */
    uint64_t OnJobCreatedTracked(int64_t label, int64_t jobId, int64_t parentId) noexcept;
    bool ClaimCompletionObserver(int64_t jobId, uint64_t registrationId) noexcept;
    void ResolveCompletionObserver(int64_t jobId, uint64_t registrationId, bool installed) noexcept;
    void OnJobBodyFinished(int64_t jobId, uint64_t registrationId) noexcept;
    /** Removes only the matching lifetime; stale callbacks cannot end a reused id. */
    void OnJobTerminated(int64_t jobId, uint64_t registrationId) noexcept;
    /** Copies a resolved name onto an existing record. */
    void OnJobNamed(int64_t label, int64_t jobId, const char* name, uint64_t registrationId = 0) noexcept;
    /** Records a resume and clears the previous suspension site. */
    void OnJobResumed(int64_t label, int64_t jobId, uint64_t registrationId = 0) noexcept;
    uint64_t BeginResume(int64_t label, int64_t jobId, uint64_t registrationId) noexcept;
    /** Records a suspension without replacing a user site with a library fallback. */
    void OnJobSuspended(int64_t label, int64_t jobId, const char* file, int line, bool fromLibrary,
        uint64_t registrationId = 0) noexcept;
    void OnJobSuspendedActivation(int64_t label, int64_t jobId, const char* file, int line, bool fromLibrary,
        uint64_t registrationId, uint64_t activation) noexcept;
    /** Removes a completed Job and its label mappings immediately. */
    void OnJobCompleted(int64_t label, int64_t jobId) noexcept;
    /** Removes a cancelled Job immediately. */
    void OnJobCancelled(int64_t label, int64_t jobId) noexcept;
    /** Removes a failed Job immediately. */
    void OnJobFailed(int64_t label, int64_t jobId) noexcept;

    // Serialize to JSON: {"jobs":[...],"stats":{...}}; returns false when the buffer is too small.
    bool GetJobTreeJson(char* buf, size_t cap) const noexcept;
    /** Returns a dynamically sized tree and stats from one registry snapshot. */
    std::string GetJobTreeJsonString() const;
    /** Copies collection state and records under one lock for protocol-level status handling. */
    CoroutineQueryResult GetJobTreeSnapshot() const;
    /** Returns the session epoch and its eviction count from the same instant. */
    CoroutineCollectionState CollectionState() const noexcept;

    // Single-node query: {"job":{...}} or {"job":null}.
    bool GetJobJson(char* buf, size_t cap, int64_t jobId) const noexcept;
    /** Returns one retained Job as JSON, or a null Job if absent. */
    std::string GetJobJsonString(int64_t jobId) const;
    /** Resolves enabled/missing/found atomically while preserving the internal JSON API. */
    CoroutineQueryResult GetJobSnapshot(int64_t jobId) const;

    /** Whether the Job is still in the registry (evicted / never registered => false). */
    bool IsRegistered(int64_t jobId) const noexcept;
    /** Process-lifetime table-full eviction count, retained across collection epochs. */
    uint64_t EvictedCount() const noexcept;
    /** Number of retained frame aliases, bounded by twice the active Job count. */
    size_t LabelMappingCount() const noexcept;

private:
    CoroutineRegistry() = default;

    // Serialized counters, taken under the lock so one payload never mixes two moments.
    struct Stats {
        size_t liveCount = 0;
        uint64_t sessionEpoch = 0;
        uint64_t snapshotId = 0;
        uint64_t evicted = 0;
        uint64_t unfinishedEvicted = 0;
        uint64_t unresolvedParents = 0;
        uint64_t created = 0;
        uint64_t reRegistered = 0;
        uint64_t terminated = 0;
        uint64_t duplicateCreated = 0;
    };

    // Requires mutex_; an explicit id wins, otherwise use the known label mapping before the raw label.
    int64_t ResolveKey(int64_t label, int64_t jobId) const noexcept;
    void BindLabelLocked(JobRecord& job, int64_t label);
    void RemoveLabelLocked(int64_t label, int64_t key) noexcept;
    // Releases the oldest active registration. Children of a released parent become roots.
    void EvictIfNeededLocked();
    void LogEvictionLocked(const JobRecord& job, size_t detachedChildren) const;
    size_t DetachChildrenLocked(int64_t key) noexcept;
    // Drops one record and keeps labelToKey_ consistent.
    void EraseRecordLocked(int64_t key) noexcept;
    // Removes the lifetime and its label mappings without counting a capacity eviction.
    void TerminateLocked(int64_t label, int64_t jobId) noexcept;
    void RemoveTerminatedJobLocked(int64_t jobId) noexcept;
    static const char* StateName(JobState state) noexcept;
    static void AppendEscapedString(std::string& out, const std::string& value);
    void AppendJobJson(std::string& out, const JobRecord& job, bool parentInFrame = true) const;
    // Serialized jobs array ([{...},...]) and the trailing stats object.
    void AppendJobsJson(std::string& out, const std::vector<JobRecord>& jobs,
        const std::unordered_set<int64_t>& liveIds) const;
    void AppendStatsJson(std::string& out, const Stats& stats) const;
    static void AppendCompletenessJson(std::string& out, const Stats& stats);
    Stats SnapshotStatsLocked(uint64_t unresolvedParents) const noexcept;
    // File name part of a suspension site; extracted before the lock is taken.
    static std::string SuspendFileName(const char* file);
    mutable std::mutex mutex_;
    bool enabled_ = false;
    // Published after the locked transition; event fast paths still recheck enabled_ under the lock.
    std::atomic<bool> probeEnabled_{false};
    uint64_t sessionEpoch_ = 0;
    mutable uint64_t nextSnapshot_ = 0;
    // Key: jobId when it is non-zero (negative ids are legal), otherwise the label.
    std::unordered_map<int64_t, JobRecord> jobs_;
    // Monotonic registration counter (eviction order: the oldest registration goes first).
    uint64_t nextRegistration_ = 0;
    // At most two mappings per Job: its creation frame and its current frame.
    std::unordered_map<int64_t, int64_t> labelToKey_;
    // Session count for tree statistics; the process count never resets across enable cycles.
    uint64_t evictedCount_ = 0;
    uint64_t totalEvictedCount_ = 0;
    uint64_t unfinishedEvictedCount_ = 0;
    // Diagnostic counters (reset with the enable transition): they let a caller explain a tree with
    // fewer nodes than requested without guessing - created, duplicated, terminated or evicted.
    uint64_t createdCount_ = 0;
    // Retained in the response schema; event-driven re-registration is no longer permitted.
    uint64_t reRegisteredCount_ = 0;
    uint64_t terminatedCount_ = 0;
    uint64_t duplicateCreatedCount_ = 0;
};

} // namespace coroutine
} // namespace dfx

#endif // KOTLIN_NATIVE_DFX_COROUTINE_REGISTRY_H
