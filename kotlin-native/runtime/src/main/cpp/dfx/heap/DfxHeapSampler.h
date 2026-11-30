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

#ifndef RUNTIME_DFX_HEAP_SAMPLER_H
#define RUNTIME_DFX_HEAP_SAMPLER_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <deque>
#include <mutex>
#include <vector>

#include "StackTrace.hpp"

namespace kotlin {
namespace dfx {
namespace heap {

// SR003 on-device data sources (design doc §4.1):
//  - allocation stacks: AllocInstance/AllocArrayInstance push one sample every sampleEvery() allocations
//    (sampled profiling: each sample carries a weight equal to the sampling density);
//  - GC / STW timeline: GCHandle lifecycle (create/finished) and stopTheWorld/resumeTheWorld;
//  - heap usage: the allocated-bytes counter is read by the KMPMemory domain polling thread. The read lives
//    here (not in the domain) because the capability depends on the allocator the *runtime* was built with:
//    the allocator answers it through alloc::supportsAllocatedBytes() (CRT/CMC has no allocation accounting).
//
// Threading model: multiple producers (any Kotlin/GC thread), single consumer per hand-off (the domain poll);
// every container is bounded and drops the oldest entry when full; each hook returns after a single relaxed
// atomic load when sampling is off.
struct HeapEvent {
    enum class Kind : uint8_t {
        kAllocSample,
        kGcStart,
        kGcEnd,
        kStwEnter,
        kStwExit,
    };

    // Deepest stack a single sample keeps; the design caps allocation stacks at 32 frames.
    static constexpr size_t kMaxFrames = 32;

    Kind kind = Kind::kAllocSample;
    uint64_t tUs = 0;       // konan::getTimeMicros(): steady clock microseconds
    uint64_t epoch = 0;     // GC events
    uint64_t liveBytes = 0; // kGcEnd: live bytes right after the GC
    uint64_t weight = 0;    // kAllocSample: number of allocations this sample stands for
    kotlin::StackTrace<kMaxFrames> frames;
};

/** One stored allocation stack: raw PCs only, symbolization happens on the Host. */
struct AllocationSample {
    uint64_t tUs = 0;
    uint64_t weight = 0;
    std::vector<uintptr_t> pcs;
};

/**
 * Process-wide SR003 sampler. A singleton because the queues and the samples are runtime state: a second CDP
 * session (after the first one detached) must still see the samples collected so far, and enable/disable
 * therefore has process scope rather than session scope.
 */
class DfxHeapSampler {
public:
    // Heap usage data point trigger: allocatedBytes moves by at least threshold from the last emitted point.
    static constexpr uint64_t kDefaultThresholdBytes = 32768;
    static constexpr uint64_t kMinThresholdBytes = 1024;
    static constexpr uint64_t kMaxThresholdBytes = 1048576;
    // Allocations between two captured stacks.
    static constexpr uint64_t kDefaultSampleEvery = 4096;
    // Bounded event queue / sample store: the only protection against a GC storm.
    static constexpr size_t kMaxQueuedEvents = 4096;
    static constexpr size_t kMaxStoredSamples = 4096;

    static DfxHeapSampler& instance() noexcept;

    // ---- Hooks (hot paths; no allocation unless the sample window is hit) ----
    /** Allocation hot path: one relaxed atomic load, one increment and a modulo test. */
    void noteAllocation() noexcept;
    void noteGcStart(uint64_t epoch) noexcept;
    void noteGcEnd(uint64_t epoch, uint64_t liveBytes) noexcept;
    void noteStwEnter(uint64_t epoch) noexcept;
    void noteStwExit(uint64_t epoch) noexcept;
    // CMC publishes one GCSnapshot per cycle with the exact start/end/STW times; use them instead of
    // "now" so the timeline keeps real durations. Emit start -> STW phases -> end, the order the CMS
    // callbacks produce, because the consumer appends events in queue order.
    void noteGcCycleStart(uint64_t epoch, uint64_t startUs) noexcept;
    void noteGcCycleEnd(uint64_t epoch, uint64_t endUs, uint64_t liveBytes) noexcept;
    void noteStwPhase(uint64_t epoch, uint64_t startUs, uint64_t endUs) noexcept;

    // ---- Sampling control ----
    void setEnabled(bool enabled) noexcept;
    bool enabled() const noexcept;
    /** Sampling density; 0 restores the default (4096). */
    void setSampleEvery(uint64_t every) noexcept;
    uint64_t sampleEvery() const noexcept;

    // ---- Consumer side (the domain polling thread) ----
    /** Builds one marker event and queues it; the caller checks enabled_. */
    void pushMarker(HeapEvent::Kind kind, uint64_t tUs, uint64_t epoch, uint64_t liveBytes) noexcept;

    /** Pops one event; false when the queue is empty. */
    bool popEvent(HeapEvent& out) noexcept;
    /** Takes and resets the number of events dropped because the queue was full. */
    uint64_t takeDroppedEvents() noexcept;
    /** Stores an allocation sample (bounded, oldest dropped). */
    void storeSample(uint64_t tUs, uint64_t weight, void* const *pcs, size_t count) noexcept;
    /** Bounded snapshot copy of the sample store, oldest first. */
    std::vector<AllocationSample> snapshotSamples() const noexcept;
    /** Takes and resets the number of samples dropped because the store was full. */
    uint64_t takeDroppedSamples() noexcept;

    // ---- Live bytes / heap usage state (shared by all sessions) ----
    uint64_t liveBytes() const noexcept;
    uint64_t threshold() const noexcept;
    void setThreshold(uint64_t bytes) noexcept;
    /** Allocated-bytes reading of the last emitted data point: the baseline of the threshold test. */
    uint64_t lastReported() const noexcept;
    void setLastReported(uint64_t bytes) noexcept;

    // ---- Platform capability ----------------------------------------------------------------
    // CMC/CRT (OHOS default) has no allocation accounting in libcrt and does not run the CMS
    // GCHandle/stopTheWorld callbacks, so only allocation sampling is available there (§4.1.5).
    static bool supportsAllocatedBytes() noexcept;
    static bool supportsLiveBytes() noexcept;
    static bool supportsGcTimeline() noexcept;
    /** Current allocator-accounted heap occupancy; 0 when the platform does not provide it. */
    uint64_t allocatedBytes() const noexcept;

private:
    DfxHeapSampler() noexcept = default;

    void push(const HeapEvent& event) noexcept;

    std::atomic<bool> enabled_{false};
    std::atomic<uint64_t> allocCounter_{0};
    std::atomic<uint64_t> sampleEvery_{kDefaultSampleEvery};
    std::atomic<uint64_t> liveBytes_{0};
    std::atomic<uint64_t> threshold_{kDefaultThresholdBytes};
    std::atomic<uint64_t> lastReported_{0};

    mutable std::mutex eventsMutex_;
    std::deque<HeapEvent> events_;
    uint64_t droppedEvents_ = 0; // guarded by eventsMutex_

    mutable std::mutex samplesMutex_;
    std::deque<AllocationSample> samples_;
    uint64_t droppedSamples_ = 0; // guarded by samplesMutex_
};

} // namespace heap
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_DFX_HEAP_SAMPLER_H
