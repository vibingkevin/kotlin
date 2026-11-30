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

#include "coroutine/CoroutineRegistry.h"

#include <algorithm>
#include <unordered_set>
#include <utility>
#include <vector>

#include "Logging.hpp"
#include "Utf8Utils.h"

namespace dfx {
namespace coroutine {
namespace {
// Reserve estimate for one serialized Job node, and the fixed part of the payload around them.
constexpr size_t JSON_BYTES_PER_JOB = 200;
constexpr size_t JSON_RESERVE_BYTES = 200;
// Bound both free-text fields so even JSON control-character escaping fits one 1024-byte log
// record. Keep UTF-8 code points intact when a name/site needs a preview.
constexpr size_t EVICTION_LOG_TEXT_BYTES = 48;
constexpr unsigned HEX_NIBBLE_SHIFT = 4;
constexpr unsigned HEX_NIBBLE_MASK = 0x0F;
constexpr unsigned char CONTROL_CHAR_LIMIT = 0x20;
constexpr char HEX_DIGITS[] = "0123456789abcdef";
constexpr size_t LIVE_ID_RESERVE_FACTOR = 2;
constexpr int PARTIAL_RESULT_CODE = 30005;

void AppendHexLabel(std::string& out, int64_t label)
{
    constexpr size_t hexDigitsPerByte = 2;
    char digits[sizeof(uint64_t) * hexDigitsPerByte];
    size_t offset = sizeof(digits);
    auto value = static_cast<uint64_t>(label);
    do {
        digits[--offset] = HEX_DIGITS[value & HEX_NIBBLE_MASK];
        value >>= HEX_NIBBLE_SHIFT;
    } while (value != 0);
    out += "0x";
    out.append(digits + offset, sizeof(digits) - offset);
}

int64_t EffectiveJobId(int64_t jobId, int64_t label) noexcept
{
    // A zero id uses the continuation label; nonzero ids, including negative ones, remain valid.
    return jobId != 0 ? jobId : label;
}

} // namespace

CoroutineRegistry& CoroutineRegistry::Instance() noexcept
{
    static CoroutineRegistry registry;
    return registry;
}

void CoroutineRegistry::SetEnabled(bool enabled) noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    // Only clear the table on a disabled->enabled transition: calling enable while already
    // enabled keeps the existing records, so suspended demos survive (a suspend is not re-reported).
    if (enabled && !enabled_) {
        ++sessionEpoch_;
        // A fresh enable starts a new diagnosis session: drop the previous session's records so
        // the panel does not show nodes that belong to an earlier attach.
        jobs_.clear();
        labelToKey_.clear();
        evictedCount_ = 0;
        unfinishedEvictedCount_ = 0;
        createdCount_ = 0;
        reRegisteredCount_ = 0;
        terminatedCount_ = 0;
        duplicateCreatedCount_ = 0;
    }
    enabled_ = enabled;
    probeEnabled_.store(enabled, std::memory_order_release);
}

bool CoroutineRegistry::IsEnabled() const noexcept
{
    return probeEnabled_.load(std::memory_order_acquire);
}

int64_t CoroutineRegistry::ResolveKey(int64_t label, int64_t jobId) const noexcept
{
    if (jobId != 0) {
        return jobId;
    }
    const auto mapped = labelToKey_.find(label);
    return mapped == labelToKey_.end() ? label : mapped->second;
}

void CoroutineRegistry::RemoveLabelLocked(int64_t label, int64_t key) noexcept
{
    const auto mapped = labelToKey_.find(label);
    if (mapped != labelToKey_.end() && mapped->second == key) {
        labelToKey_.erase(mapped);
    }
}

void CoroutineRegistry::BindLabelLocked(JobRecord& job, int64_t label)
{
    if (job.label != job.creationLabel) {
        RemoveLabelLocked(job.label, job.jobId);
    }
    job.label = label;
    labelToKey_[label] = job.jobId;
}

void CoroutineRegistry::EraseRecordLocked(int64_t key) noexcept
{
    const auto it = jobs_.find(key);
    if (it == jobs_.end()) {
        return;
    }
    RemoveLabelLocked(it->second.creationLabel, key);
    RemoveLabelLocked(it->second.label, key);
    jobs_.erase(it);
}

void CoroutineRegistry::EvictIfNeededLocked()
{
    if (jobs_.size() < maxActive) {
        return;
    }
    if (jobs_.empty()) {
        return;
    }

    const auto victim = std::min_element(jobs_.begin(), jobs_.end(), [](const auto& lhs, const auto& rhs) {
        return lhs.second.registeredAt < rhs.second.registeredAt;
    });

    const int64_t victimKey = victim->first;
    const size_t detachedChildren = DetachChildrenLocked(victimKey);
    // Emit under the registry lock, before erasing the record: seq follows the actual eviction
    // order even with concurrent producers. No formatting/allocation when rt=info is disabled.
    LogEvictionLocked(victim->second, detachedChildren);
    EraseRecordLocked(victimKey);
    ++evictedCount_;
    ++totalEvictedCount_;
    ++unfinishedEvictedCount_;
}

void CoroutineRegistry::LogEvictionLocked(const JobRecord& job, size_t detachedChildren) const
{
    if (!kotlin::logging::internal::enabled(kotlin::logging::Level::kInfo, {kotlin::logging::Tag::kRT})) {
        return;
    }
    std::string message = "CoroutineRegistry eviction {\"seq\":" + std::to_string(evictedCount_ + 1) +
        ",\"reason\":\"oldest_unfinished\",\"sizeBefore\":" + std::to_string(jobs_.size()) +
        ",\"sizeAfter\":" + std::to_string(jobs_.size() - 1) +
        ",\"capacity\":" + std::to_string(maxActive) +
        ",\"completedCandidates\":0" +
        ",\"id\":" + std::to_string(job.jobId) +
        ",\"label\":" + std::to_string(job.label) +
        ",\"parentId\":" + std::to_string(job.parentId) +
        ",\"state\":\"" + StateName(job.state) +
        "\",\"registeredAt\":" + std::to_string(job.registeredAt) +
        ",\"detachedChildren\":" + std::to_string(detachedChildren) +
        ",\"suspendedLine\":" + std::to_string(job.suspendLine) +
        ",\"suspendedSiteFromLibrary\":" + (job.suspendSiteFromLibrary ? "true" : "false") +
        ",\"name\":";
    const auto nameLength = kotlin::utf8::CompleteUtf8PrefixLength(
        job.name.data(), std::min(job.name.size(), EVICTION_LOG_TEXT_BYTES));
    AppendEscapedString(message, job.name.substr(0, nameLength));
    message += ",\"suspendedFile\":";
    const auto fileLength = kotlin::utf8::CompleteUtf8PrefixLength(
        job.suspendFile.data(), std::min(job.suspendFile.size(), EVICTION_LOG_TEXT_BYTES));
    AppendEscapedString(message, job.suspendFile.substr(0, fileLength));
    message += ",\"textTruncated\":";
    message += (nameLength < job.name.size() || fileLength < job.suspendFile.size()) ? "true}" : "false}";
    RuntimeLogInfo({kotlin::logging::Tag::kRT}, "%s", message.c_str());
}

size_t CoroutineRegistry::DetachChildrenLocked(int64_t key) noexcept
{
    size_t detached = 0;
    for (auto& entry : jobs_) {
        if (entry.second.parentId == key) {
            entry.second.parentId = 0;
            ++detached;
        }
    }
    return detached;
}

void CoroutineRegistry::TerminateLocked(int64_t label, int64_t jobId) noexcept
{
    const auto mapped = labelToKey_.find(label);
    if (mapped == labelToKey_.end()) {
        return;
    }
    const int64_t key = jobId == 0 ? mapped->second : ResolveKey(label, jobId);
    // An observer from an evicted or completed lifetime must not end a reused Job id.
    if (mapped->second != key || jobs_.find(key) == jobs_.end()) {
        return;
    }
    // A later Job can reuse this id. Existing children must not attach to that new lifetime.
    DetachChildrenLocked(key);
    EraseRecordLocked(key);
    ++terminatedCount_;
}

void CoroutineRegistry::OnJobCreated(int64_t label, int64_t jobId, int64_t parentId) noexcept
{
    OnJobCreatedTracked(label, jobId, parentId);
}

uint64_t CoroutineRegistry::OnJobCreatedTracked(int64_t label, int64_t jobId, int64_t parentId) noexcept
try {
    if (label == 0 || !IsEnabled()) {
        return 0;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return 0;
    }

    const int64_t key = EffectiveJobId(jobId, label);
    const auto existing = jobs_.find(key);
    ++createdCount_;
    if (existing != jobs_.end()) {
        ++duplicateCreatedCount_;
        // Duplicate creation keeps the lifetime and state; only the current frame alias changes.
        BindLabelLocked(existing->second, label);
        return existing->second.registeredAt;
    }
    EvictIfNeededLocked();
    JobRecord record;
    record.label = label;
    record.creationLabel = label;
    record.jobId = key;
    // Retain unresolved Scope parent ids so children can attach when the parent registers later.
    record.parentId = parentId;
    record.registeredAt = ++nextRegistration_;
    jobs_[key] = record;
    labelToKey_[label] = key;
    return record.registeredAt;
} catch (...) {
    // Diagnostics must not terminate the application after a partial allocation failure.
    SetEnabled(false);
    return 0;
}


bool CoroutineRegistry::ClaimCompletionObserver(int64_t jobId, uint64_t registrationId) noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = jobs_.find(jobId);
    if (!enabled_ || it == jobs_.end() || it->second.registeredAt != registrationId ||
        it->second.completionObserver != CompletionObserverState::UNREQUESTED) {
        return false;
    }
    it->second.completionObserver = CompletionObserverState::INSTALLING;
    return true;
}

void CoroutineRegistry::ResolveCompletionObserver(int64_t jobId, uint64_t registrationId, bool installed) noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = jobs_.find(jobId);
    if (!enabled_ || it == jobs_.end() || it->second.registeredAt != registrationId ||
        it->second.completionObserver != CompletionObserverState::INSTALLING) {
        return;
    }
    it->second.completionObserver = installed ? CompletionObserverState::INSTALLED : CompletionObserverState::DECLINED;
    if (!installed && it->second.bodyFinished) {
        RemoveTerminatedJobLocked(jobId);
    }
}

void CoroutineRegistry::OnJobBodyFinished(int64_t jobId, uint64_t registrationId) noexcept
{
    if (!IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = jobs_.find(jobId);
    if (!enabled_ || it == jobs_.end() || it->second.registeredAt != registrationId ||
        it->second.completionObserver == CompletionObserverState::INSTALLED) {
        return;
    }
    if (it->second.completionObserver == CompletionObserverState::INSTALLING) {
        it->second.bodyFinished = true;
        return;
    }
    RemoveTerminatedJobLocked(jobId);
}

void CoroutineRegistry::OnJobTerminated(int64_t jobId, uint64_t registrationId) noexcept
{
    if (!IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = jobs_.find(jobId);
    if (!enabled_ || it == jobs_.end() || registrationId == 0 || it->second.registeredAt != registrationId) {
        return;
    }
    RemoveTerminatedJobLocked(jobId);
}

void CoroutineRegistry::RemoveTerminatedJobLocked(int64_t jobId) noexcept
{
    DetachChildrenLocked(jobId);
    EraseRecordLocked(jobId);
    ++terminatedCount_;
}

/**
 * Attach the coroutine name resolved by the application right after creation.
 * Kept separate from OnJobCreated so the older call sites (and the C ABI they use) stay unchanged.
 */
void CoroutineRegistry::OnJobNamed(int64_t label, int64_t jobId, const char* name,
    uint64_t registrationId) noexcept
try {
    if (label == 0 || name == nullptr || !IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return;
    }

    const int64_t key = ResolveKey(label, jobId);
    auto it = jobs_.find(key);
    // Completion or capacity eviction may remove the Job before its name arrives.
    if (it == jobs_.end() || (registrationId != 0 && it->second.registeredAt != registrationId)) {
        return;
    }
    it->second.name = name;
} catch (...) {
    // Diagnostics must not terminate the application after a partial allocation failure.
    SetEnabled(false);
}


void CoroutineRegistry::OnJobResumed(int64_t label, int64_t jobId, uint64_t registrationId) noexcept
{
    BeginResume(label, jobId, registrationId);
}

uint64_t CoroutineRegistry::BeginResume(int64_t label, int64_t jobId, uint64_t registrationId) noexcept
try {
    if (label == 0 || !IsEnabled()) {
        return 0;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return 0;
    }

    const int64_t key = ResolveKey(label, jobId);
    auto it = jobs_.find(key);
    // Only creation admits a lifetime. Unknown resume events cannot resurrect a terminated Job.
    if (it == jobs_.end() || (registrationId != 0 && it->second.registeredAt != registrationId)) {
        return 0;
    }

    BindLabelLocked(it->second, label);
    ++it->second.activation;
    it->second.state = JobState::RUNNING;
    it->second.suspendFile.clear();
    it->second.suspendLine = -1;
    it->second.suspendSiteFromLibrary = false;
    return it->second.activation;
} catch (...) {
    // Diagnostics must not terminate the application after a partial allocation failure.
    SetEnabled(false);
    return 0;
}


void CoroutineRegistry::OnJobSuspended(int64_t label, int64_t jobId, const char* file, int line,
    bool fromLibrary, uint64_t registrationId) noexcept
{
    OnJobSuspendedActivation(label, jobId, file, line, fromLibrary, registrationId, 0);
}

void CoroutineRegistry::OnJobSuspendedActivation(int64_t label, int64_t jobId, const char* file, int line,
    bool fromLibrary, uint64_t registrationId, uint64_t activation) noexcept
try {
    if (label == 0 || !IsEnabled()) {
        return;
    }
    // Extracted before the lock: a path scan and a heap allocation would otherwise sit inside the
    // critical section that every resume/suspend of the app contends on.
    const std::string fileName = SuspendFileName(file);

    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return;
    }

    const int64_t key = ResolveKey(label, jobId);
    auto it = jobs_.find(key);
    if (it == jobs_.end() || (registrationId != 0 && it->second.registeredAt != registrationId)) {
        return;
    }

    if (activation != 0 && activation != it->second.activation) {
        return;
    }
    BindLabelLocked(it->second, label);
    it->second.state = JobState::SUSPENDED;
    // A library-internal frame does not replace an already known user-code site of this chain:
    // the panel must keep pointing at the user's line, not at kotlinx internals.
    if (!fromLibrary || it->second.suspendFile.empty()) {
        it->second.suspendFile = fileName;
        it->second.suspendLine = line;
        it->second.suspendSiteFromLibrary = fromLibrary;
    }
} catch (...) {
    // Diagnostics must not terminate the application after a partial allocation failure.
    SetEnabled(false);
}


std::string CoroutineRegistry::SuspendFileName(const char* file)
{
    if (file == nullptr) {
        return std::string();
    }
    // Publish only the basename to keep suspension-site output compact.
    const char* slash = file;
    for (const char* p = file; *p != '\0'; ++p) {
        if (*p == '/' || *p == '\\') {
            slash = p + 1;
        }
    }
    return std::string(slash);
}

void CoroutineRegistry::OnJobCompleted(int64_t label, int64_t jobId) noexcept
{
    if (!IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return;
    }
    TerminateLocked(label, jobId);
}

void CoroutineRegistry::OnJobCancelled(int64_t label, int64_t jobId) noexcept
{
    if (!IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return;
    }
    TerminateLocked(label, jobId);
}

void CoroutineRegistry::OnJobFailed(int64_t label, int64_t jobId) noexcept
{
    if (!IsEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) {
        return;
    }
    TerminateLocked(label, jobId);
}

const char* CoroutineRegistry::StateName(JobState state) noexcept
{
    switch (state) {
        case JobState::CREATED:
            return "CREATED";
        case JobState::RUNNING:
            return "RUNNING";
        case JobState::SUSPENDED:
            return "SUSPENDED";
        case JobState::COMPLETED:
            return "COMPLETED";
        default:
            return "Unknown";
    }
}

void CoroutineRegistry::AppendEscapedString(std::string& out, const std::string& value)
{
    out.push_back('"');
    for (char c : value) {
        switch (c) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                out += "\\r";
                break;
            case '\t':
                out += "\\t";
                break;
            default:
                if (static_cast<unsigned char>(c) < CONTROL_CHAR_LIMIT) {
                    const auto byte = static_cast<unsigned char>(c);
                    out += "\\u00";
                    out.push_back(HEX_DIGITS[byte >> HEX_NIBBLE_SHIFT]);
                    out.push_back(HEX_DIGITS[byte & HEX_NIBBLE_MASK]);
                } else {
                    out.push_back(c);
                }
        }
    }
    out.push_back('"');
}

void CoroutineRegistry::AppendJobJson(std::string& out, const JobRecord& job, bool parentInFrame) const
{
    out += '{';
    out += "\"id\":" + std::to_string(job.jobId) + ',';
    if (job.parentId != 0 && parentInFrame) {
        out += "\"parentId\":" + std::to_string(job.parentId) + ',';
    } else if (job.parentId != 0) {
        // A child may not point outside the frame. Scope Jobs (SupervisorJob /
        // CoroutineScope) run no coroutine body, so the probes never register them. Report an
        // absent parent as a root and retain its raw id in "orphanParentId" for diagnostics.
        out += "\"parentId\":null,\"orphanParentId\":" + std::to_string(job.parentId) + ',';
    } else {
        out += "\"parentId\":null,";
    }
    out += "\"label\":\"";
    AppendHexLabel(out, job.label);
    out += "\",\"state\":\"";
    out += StateName(job.state);
    out += "\",\"name\":";
    AppendEscapedString(out, job.name);
    out += ",\"suspendedFile\":";
    AppendEscapedString(out, job.suspendFile);
    out += ",\"suspendedLine\":" + std::to_string(job.suspendLine);
    // True only when the reported site is a library-internal fallback, so callers can
    // tell "user code is stopped here" from "we only know a kotlinx-coroutines frame".
    out += ",\"suspendedSiteFromLibrary\":";
    out += (job.suspendSiteFromLibrary && !job.suspendFile.empty()) ? "true" : "false";
    out += '}';
}

std::string CoroutineRegistry::GetJobTreeJsonString() const
{
    return GetJobTreeSnapshot().json;
}

CoroutineQueryResult CoroutineRegistry::GetJobTreeSnapshot() const
{
    CoroutineQueryResult snapshot;
    // Copy the records under the lock, then serialize outside it: holding the registry mutex for
    // the whole JSON build (up to 1024 nodes) stalled every resume/suspend in the app.
    std::vector<JobRecord> jobs;
    Stats stats;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!enabled_) {
            snapshot.status = CoroutineQueryStatus::DISABLED;
            snapshot.json = "{\"jobs\":[]}";
            return snapshot;
        }
        jobs.reserve(jobs_.size());
        for (const auto& entry : jobs_) {
            jobs.push_back(entry.second);
        }
        stats = SnapshotStatsLocked(0);
    }
    // A child's parent has to exist in the same frame. Build the live id set first so an edge to
    // an unregistered Scope Job is published as a root instead of a dangling reference.
    std::unordered_set<int64_t> liveIds;
    liveIds.reserve(jobs.size() * LIVE_ID_RESERVE_FACTOR + 1);
    for (const auto& job : jobs) {
        liveIds.insert(job.jobId);
    }
    uint64_t unresolvedParents = 0;
    for (const auto& job : jobs) {
        if (job.parentId != 0 && liveIds.find(job.parentId) == liveIds.end()) {
            ++unresolvedParents;
        }
    }

    std::string& result = snapshot.json;
    snapshot.sessionEpoch = stats.sessionEpoch;
    snapshot.snapshotId = stats.snapshotId;
    result.reserve(jobs.size() * JSON_BYTES_PER_JOB + JSON_RESERVE_BYTES);
    result += "{\"jobs\":";
    AppendJobsJson(result, jobs, liveIds);
    stats.unresolvedParents = unresolvedParents;
    AppendCompletenessJson(result, stats);
    AppendStatsJson(result, stats);
    // Closes the tree object opened by `{"jobs":`; AppendStatsJson only closes its own `stats`.
    result += '}';
    return snapshot;
}

CoroutineCollectionState CoroutineRegistry::CollectionState() const noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    return {enabled_, sessionEpoch_, evictedCount_};
}

void CoroutineRegistry::AppendJobsJson(std::string& out, const std::vector<JobRecord>& jobs,
    const std::unordered_set<int64_t>& liveIds) const
{
    out += '[';
    bool first = true;
    for (const auto& job : jobs) {
        if (!first) {
            out += ',';
        }
        first = false;
        const bool parentInFrame = job.parentId == 0 || liveIds.find(job.parentId) != liveIds.end();
        AppendJobJson(out, job, parentInFrame);
    }
    out += ']';
}

CoroutineRegistry::Stats CoroutineRegistry::SnapshotStatsLocked(uint64_t unresolvedParents) const noexcept
{
    Stats stats;
    stats.sessionEpoch = sessionEpoch_;
    stats.snapshotId = ++nextSnapshot_;
    stats.liveCount = 0;
    for (const auto& entry : jobs_) {
        if (entry.second.state != JobState::COMPLETED) {
            ++stats.liveCount;
        }
    }
    stats.evicted = evictedCount_;
    stats.unfinishedEvicted = unfinishedEvictedCount_;
    stats.unresolvedParents = unresolvedParents;
    stats.created = createdCount_;
    stats.reRegistered = reRegisteredCount_;
    stats.terminated = terminatedCount_;
    stats.duplicateCreated = duplicateCreatedCount_;
    return stats;
}

void CoroutineRegistry::AppendCompletenessJson(std::string& out, const Stats& stats)
{
    out += ",\"sessionEpoch\":" + std::to_string(stats.sessionEpoch) +
        ",\"snapshotId\":" + std::to_string(stats.snapshotId);
    if (stats.evicted == 0) {
        out += ",\"complete\":true,\"warnings\":[]";
        return;
    }
    // Capacity loss is known; an exact expected live count cannot be reconstructed from evictions.
    out += ",\"complete\":false,\"warnings\":[{\"code\":" + std::to_string(PARTIAL_RESULT_CODE) +
        ",\"detail\":{\"source\":\"coroutine-table\",";
    out += "\"reason\":\"capacity-eviction\",\"received\":" + std::to_string(stats.liveCount) +
        ",\"dropped\":" + std::to_string(stats.evicted) + ",\"droppedUnit\":\"jobs\"," +
        "\"sessionEpoch\":" + std::to_string(stats.sessionEpoch) +
        ",\"snapshotId\":" + std::to_string(stats.snapshotId) + "}}]";
}

void CoroutineRegistry::AppendStatsJson(std::string& out, const Stats& stats) const
{
    out += ",\"stats\":{\"maxActiveJobs\":" + std::to_string(maxActive) +
        ",\"registryOverflow\":" + (stats.unfinishedEvicted > 0 ? "true" : "false") +
        ",\"evictedJobCount\":" + std::to_string(stats.evicted) +
        ",\"liveJobCount\":" + std::to_string(stats.liveCount) +
        ",\"createdJobCount\":" + std::to_string(stats.created) +
        ",\"reRegisteredJobCount\":" + std::to_string(stats.reRegistered) +
        ",\"terminatedJobCount\":" + std::to_string(stats.terminated) +
        ",\"duplicateCreatedJobCount\":" + std::to_string(stats.duplicateCreated) +
        // Edges whose parent is not in this frame (for example, unregistered Scope Jobs) are
        // reported as roots and counted here, so a caller can tell "real root" from "parent absent".
        ",\"unresolvedParentEdges\":" + std::to_string(stats.unresolvedParents) + "}";
}

bool CoroutineRegistry::GetJobTreeJson(char* buf, size_t cap) const noexcept
{
    if (buf == nullptr || cap == 0) {
        return false;
    }
    try {
        const std::string json = GetJobTreeJsonString();
        if (json.size() + 1 > cap) {
            return false;
        }
        std::copy(json.begin(), json.end(), buf);
        buf[json.size()] = '\0';
        return true;
    } catch (...) {
        return false;
    }
}

std::string CoroutineRegistry::GetJobJsonString(int64_t jobId) const
{
    return GetJobSnapshot(jobId).json;
}

CoroutineQueryResult CoroutineRegistry::GetJobSnapshot(int64_t jobId) const
{
    CoroutineQueryResult snapshot;
    JobRecord job;
    bool parentInFrame = false;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        snapshot.sessionEpoch = sessionEpoch_;
        snapshot.snapshotId = ++nextSnapshot_;
        const auto it = jobs_.find(jobId);
        if (!enabled_ || it == jobs_.end()) {
            snapshot.status = enabled_ ? CoroutineQueryStatus::NOT_FOUND : CoroutineQueryStatus::DISABLED;
            snapshot.json = "{\"job\":null}";
            return snapshot;
        }
        job = it->second;
        parentInFrame = job.parentId == 0 || jobs_.find(job.parentId) != jobs_.end();
    }
    snapshot.json = "{\"job\":";
    AppendJobJson(snapshot.json, job, parentInFrame);
    snapshot.json += '}';
    return snapshot;
}

bool CoroutineRegistry::IsRegistered(int64_t jobId) const noexcept
{
    if (jobId == 0) {
        return false;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    return enabled_ && jobs_.find(jobId) != jobs_.end();
}

uint64_t CoroutineRegistry::EvictedCount() const noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    return totalEvictedCount_;
}

size_t CoroutineRegistry::LabelMappingCount() const noexcept
{
    std::lock_guard<std::mutex> lock(mutex_);
    return labelToKey_.size();
}

bool CoroutineRegistry::GetJobJson(char* buf, size_t cap, int64_t jobId) const noexcept
{
    if (buf == nullptr || cap == 0) {
        return false;
    }
    try {
        const std::string json = GetJobJsonString(jobId);
        if (json.size() + 1 > cap) {
            return false;
        }
        std::copy(json.begin(), json.end(), buf);
        buf[json.size()] = '\0';
        return true;
    } catch (...) {
        return false;
    }
}

} // namespace coroutine
} // namespace dfx
