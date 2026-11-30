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
#include <mutex>
#include <string>
#include <thread>

#include "CdpDomain.h"

#include "dfx/heap/DfxHeapSampler.h"

namespace kmp {
namespace debug_agent {

class CdpSession;

// SR003 Memory observability: the CDP face of the runtime heap sampler (design doc §4.2).
//
// Methods: KMPMemory.enable / disable / setSamplingSize / getSamplingSize / getAllocationSamples / refresh.
// Events:  KMPMemory.heapUsage / gcTimeline / samplingSizeChanged / refreshed.
//
// The domain owns the only timer of the feature: a 20 ms polling thread that turns the sampler state into
// two batched event streams, so the runtime hooks only ever touch a bounded queue. Every piece of mutable
// state that outlives one session (threshold, last emitted allocated-bytes reading, live bytes, sampled
// stacks) lives in the process-wide DfxHeapSampler singleton; this domain is a view on it.
class KMPMemoryDomain : public CdpDomain {
public:
    explicit KMPMemoryDomain(CdpSession& session) noexcept;
    ~KMPMemoryDomain() override;

    KMPMemoryDomain(const KMPMemoryDomain&) = delete;
    KMPMemoryDomain& operator=(const KMPMemoryDomain&) = delete;

    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;

private:
    // Polling cadence of the heap-usage data point (§4.2.3).
    static constexpr uint64_t kPollIntervalMs = 20;
    // Batched flush: this many heap points, or this much wall time, whichever comes first.
    static constexpr size_t kHeapFlushPoints = 16;
    static constexpr uint64_t kFlushIntervalMs = 500;
    // Bounded pending buffers: full means drop the oldest and count it toward `dropped` (§4.2.4).
    static constexpr size_t kMaxBufferedRecords = 256;
    // A wall clock jump is reported when the wall delta and the monotonic delta disagree by more than this.
    static constexpr uint64_t kWallJumpToleranceMs = 200;
    // Bound the response size of getAllocationSamples: the Host requests a window, not the whole store, and
    // one CDP frame is capped at 1 MiB (WebSocket::MAX_FRAME_SIZE).
    static constexpr size_t kMaxSamplesPerResponse = 128;

    void StartPollThread();
    void StopPollThread();
    void PollLoop() noexcept;

    void DrainSamplerEvents(uint64_t monoNowUs, uint64_t wallNowMs) noexcept;
    void FlushBatches(uint64_t wallNowMs) noexcept;

    void AppendHeapPoint(uint64_t allocatedBytes, uint64_t liveBytes, uint64_t monoUs, uint64_t wallMs) noexcept;
    void AppendTimelineEntry(std::string entry) noexcept;
    void AppendBounded(std::deque<std::string>& buffer, size_t cap, std::string entry, uint64_t& dropped) noexcept;
    // Both take/write helpers require batchMutex_ to be held by the caller.
    // Not noexcept: both build the payload string, and the caller turns an allocation failure into a
    // dropped batch instead of std::terminate.
    std::string TakeHeapUsagePayloadLocked(uint64_t wallNowMs);
    std::string TakeTimelinePayloadLocked(uint64_t wallNowMs);
    void ClearBatches() noexcept;
    // Runs a blocking GC on a worker thread, drops the session buffers, then tells the Host to clear the
    // chart (KMPMemory.refreshed); the next heapUsage/gcTimeline event redraws from a fresh state.
    void Refresh() noexcept;

    // Per-method handlers of HandleMethod keep each one small (code check: oversized function,
    // deep nesting, cyclomatic complexity).
    bool HandleRefresh(int id, std::string& outResponse);
    bool HandleEnable(int id, std::string& outResponse);
    bool HandleDisable(int id, std::string& outResponse);
    bool HandleSetSamplingSize(int id, const std::string& params, std::string& outResponse);
    bool HandleGetSamplingSize(int id, std::string& outResponse);
    bool HandleGetAllocationSamples(int id, const std::string& params, std::string& outResponse);

    // Split out of DrainSamplerEvents/PollLoop to keep the nesting depth of both under the limit.
    void AppendSamplerEvent(const kotlin::dfx::heap::HeapEvent& event, uint64_t monoNowUs,
        uint64_t wallNowMs);
    void DetectWallJump(uint64_t monoUs, uint64_t wallMs) noexcept;

    void SendEvent(const std::string& method, const std::string& paramsJson);

    CdpSession& session_;

    std::thread pollThread_;
    std::atomic<bool> pollStop_{false};
    // KMPMemory.refresh worker: at most one blocking GC at a time; joined in the destructor.
    std::thread refreshThread_;
    std::atomic<bool> refreshRunning_{false};
    // Session view of the process-wide sampling switch: guards thread start/stop only.
    std::atomic<bool> enabled_{false};

    std::mutex batchMutex_;
    std::deque<std::string> heapPoints_;
    std::deque<std::string> timelineEntries_;
    uint64_t droppedHeapPoints_ = 0;
    uint64_t droppedTimelineEntries_ = 0;
    uint64_t lastHeapFlushMs_ = 0;
    uint64_t lastTimelineFlushMs_ = 0;

    // Wall clock jump tracking: sampled every poll tick, attached to the next record produced.
    bool haveTick_ = false;
    uint64_t lastTickMonoUs_ = 0;
    uint64_t lastTickWallMs_ = 0;
    bool pendingWallJump_ = false;
    int64_t pendingWallJumpMs_ = 0;
};

} // namespace debug_agent
} // namespace kmp
