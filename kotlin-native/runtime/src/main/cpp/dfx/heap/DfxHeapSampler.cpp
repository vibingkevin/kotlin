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

#include "dfx/heap/DfxHeapSampler.h"

#include "Allocator.hpp"
#include "Porting.h"

namespace kotlin {
namespace dfx {
namespace heap {

DfxHeapSampler& DfxHeapSampler::instance() noexcept {
    static DfxHeapSampler sampler;
    return sampler;
}

void DfxHeapSampler::push(const HeapEvent& event) noexcept {
    try {
        std::lock_guard<std::mutex> lock(eventsMutex_);
        // setEnabled(false) flips the flag before it takes this mutex and clears the queue: a producer
        // that read enabled=true earlier and arrives here afterwards must not refill the queue.
        if (!enabled_.load(std::memory_order_relaxed)) {
            return;
        }
        if (events_.size() >= kMaxQueuedEvents) {
            // Bounded queue: the newest events describe "what just happened", so the oldest goes.
            events_.pop_front();
            ++droppedEvents_;
        }
        events_.push_back(event);
    } catch (...) {
        // Hook paths must never leak an exception into the allocation / GC control flow.
    }
}

void DfxHeapSampler::noteAllocation() noexcept {
    // Off: a single relaxed load and return.
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    const uint64_t n = allocCounter_.fetch_add(1, std::memory_order_relaxed) + 1;
    const uint64_t every = sampleEvery_.load(std::memory_order_relaxed);
    if (every == 0 || (n % every) != 0) {
        return;
    }
    HeapEvent event;
    event.kind = HeapEvent::Kind::kAllocSample;
    event.tUs = konan::getTimeMicros();
    event.weight = every;
    // Skip the sampler's own frame.
    event.frames = kotlin::StackTrace<HeapEvent::kMaxFrames>::current(1, HeapEvent::kMaxFrames);
    push(event);
}

void DfxHeapSampler::pushMarker(HeapEvent::Kind kind, uint64_t tUs, uint64_t epoch,
                                uint64_t liveBytes) noexcept {
    HeapEvent event;
    event.kind = kind;
    event.tUs = tUs;
    event.epoch = epoch;
    event.liveBytes = liveBytes;
    push(event);
}

void DfxHeapSampler::noteGcStart(uint64_t epoch) noexcept {
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kGcStart, konan::getTimeMicros(), epoch, 0);
}

void DfxHeapSampler::noteGcEnd(uint64_t epoch, uint64_t liveBytes) noexcept {
    // Live bytes are process state, not a session view: keep them even while sampling is off, because the
    // heap-usage data point reads them on every poll.
    liveBytes_.store(liveBytes, std::memory_order_relaxed);
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kGcEnd, konan::getTimeMicros(), epoch, liveBytes);
}

void DfxHeapSampler::noteStwEnter(uint64_t epoch) noexcept {
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kStwEnter, konan::getTimeMicros(), epoch, 0);
}

void DfxHeapSampler::noteStwExit(uint64_t epoch) noexcept {
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kStwExit, konan::getTimeMicros(), epoch, 0);
}

void DfxHeapSampler::noteGcCycleStart(uint64_t epoch, uint64_t startUs) noexcept {
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kGcStart, startUs, epoch, 0);
}

void DfxHeapSampler::noteGcCycleEnd(uint64_t epoch, uint64_t endUs, uint64_t liveBytes) noexcept {
    liveBytes_.store(liveBytes, std::memory_order_relaxed);
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kGcEnd, endUs, epoch, liveBytes);
}

void DfxHeapSampler::noteStwPhase(uint64_t epoch, uint64_t startUs, uint64_t endUs) noexcept {
    if (!enabled_.load(std::memory_order_relaxed)) {
        return;
    }
    pushMarker(HeapEvent::Kind::kStwEnter, startUs, epoch, 0);
    pushMarker(HeapEvent::Kind::kStwExit, endUs, epoch, 0);
}

void DfxHeapSampler::setEnabled(bool enabled) noexcept {
    enabled_.store(enabled, std::memory_order_relaxed);
    if (!enabled) {
        // Disable drops the backlog as well: a later session must not receive events from before it attached.
        try {
            std::lock_guard<std::mutex> lock(eventsMutex_);
            events_.clear();
        } catch (...) {
            // Diagnostic path: an allocation failure here must not escape into the runtime.
        }
    }
}

bool DfxHeapSampler::enabled() const noexcept {
    return enabled_.load(std::memory_order_relaxed);
}

void DfxHeapSampler::setSampleEvery(uint64_t every) noexcept {
    sampleEvery_.store(every == 0 ? kDefaultSampleEvery : every, std::memory_order_relaxed);
}

uint64_t DfxHeapSampler::sampleEvery() const noexcept {
    return sampleEvery_.load(std::memory_order_relaxed);
}

bool DfxHeapSampler::popEvent(HeapEvent& out) noexcept {
    try {
        std::lock_guard<std::mutex> lock(eventsMutex_);
        if (events_.empty()) {
            return false;
        }
        out = events_.front();
        events_.pop_front();
        return true;
    } catch (...) {
        return false;
    }
}

uint64_t DfxHeapSampler::takeDroppedEvents() noexcept {
    try {
        std::lock_guard<std::mutex> lock(eventsMutex_);
        const uint64_t dropped = droppedEvents_;
        droppedEvents_ = 0;
        return dropped;
    } catch (...) {
        return 0;
    }
}

void DfxHeapSampler::storeSample(uint64_t tUs, uint64_t weight, void* const* pcs, size_t count) noexcept {
    try {
        AllocationSample sample;
        sample.tUs = tUs;
        sample.weight = weight;
        sample.pcs.reserve(count);
        for (size_t index = 0; index < count; ++index) {
            sample.pcs.push_back(reinterpret_cast<uintptr_t>(pcs[index]));
        }
        std::lock_guard<std::mutex> lock(samplesMutex_);
        if (samples_.size() >= kMaxStoredSamples) {
            samples_.pop_front();
            ++droppedSamples_;
        }
        samples_.push_back(std::move(sample));
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

std::vector<AllocationSample> DfxHeapSampler::snapshotSamples() const noexcept {
    try {
        std::lock_guard<std::mutex> lock(samplesMutex_);
        return std::vector<AllocationSample>(samples_.begin(), samples_.end());
    } catch (...) {
        return {};
    }
}

uint64_t DfxHeapSampler::takeDroppedSamples() noexcept {
    try {
        std::lock_guard<std::mutex> lock(samplesMutex_);
        const uint64_t dropped = droppedSamples_;
        droppedSamples_ = 0;
        return dropped;
    } catch (...) {
        return 0;
    }
}

uint64_t DfxHeapSampler::liveBytes() const noexcept {
    return liveBytes_.load(std::memory_order_relaxed);
}

uint64_t DfxHeapSampler::threshold() const noexcept {
    return threshold_.load(std::memory_order_relaxed);
}

void DfxHeapSampler::setThreshold(uint64_t bytes) noexcept {
    threshold_.store(bytes, std::memory_order_relaxed);
}

uint64_t DfxHeapSampler::lastReported() const noexcept {
    return lastReported_.load(std::memory_order_relaxed);
}

void DfxHeapSampler::setLastReported(uint64_t bytes) noexcept {
    lastReported_.store(bytes, std::memory_order_relaxed);
}

// The allocator answers the capability query, so the sampler does not depend on ENABLE_CRT: a CRT build
// reports false here and never reaches the aborting alloc::allocatedBytes() (libcrt has no heap accounting,
// design §4.1.5).
bool DfxHeapSampler::supportsAllocatedBytes() noexcept {
    return kotlin::alloc::supportsAllocatedBytes();
}

uint64_t DfxHeapSampler::allocatedBytes() const noexcept {
    if (!kotlin::alloc::supportsAllocatedBytes()) {
        return 0;
    }
    return static_cast<uint64_t>(kotlin::alloc::allocatedBytes());
}

// Live bytes and the GC/STW timeline come from the CMS GCHandle/stopTheWorld callbacks, i.e. from
// the same paths that exist while CMS is the active memory manager. ENABLE_CRT alone does not mean
// the CRT manager runs, so ask the allocator instead of the compile-time flag.
bool DfxHeapSampler::supportsLiveBytes() noexcept {
    return kotlin::alloc::supportsAllocatedBytes();
}

bool DfxHeapSampler::supportsGcTimeline() noexcept {
    return kotlin::alloc::supportsAllocatedBytes();
}

} // namespace heap
} // namespace dfx
} // namespace kotlin
