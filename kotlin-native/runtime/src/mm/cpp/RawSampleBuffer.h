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
 *
 * Multi-producer (SIGPROF) via fetch_add ticket + per-slot sequence;
 *     Single stream reader (Agent pull / PullRawSamples) via stream cursor (does not move head_).
 * Full ring overwrites oldest (advances head_); never blocks; dropLock path removed.
 */

#ifndef RUNTIME_MM_RAW_SAMPLE_BUFFER_H
#define RUNTIME_MM_RAW_SAMPLE_BUFFER_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <memory>
#include <new>

#include "ProfilingTypes.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class RawSampleBuffer {
public:
    /** Ring storage is allocated on Start via EnsureCapacity (Release keeps capacity_=0). */
    RawSampleBuffer() noexcept { Reset(); }

    ~RawSampleBuffer() noexcept { ReleaseRetiredStorage(); }

    RawSampleBuffer(const RawSampleBuffer&) = delete;
    RawSampleBuffer& operator=(const RawSampleBuffer&) = delete;

    /** Drop ring storage replaced by [EnsureCapacity]; safe only when producers are quiesced. */
    void ReleaseRetiredStorage() noexcept {
        retiredSlots_.reset();
        retiredSeqs_.reset();
    }

    void Reset() noexcept {
        head_.store(0, std::memory_order_relaxed);
        tail_.store(0, std::memory_order_relaxed);
        streamPos_.store(0, std::memory_order_relaxed);
        hostStreamConsumed_.store(0, std::memory_order_relaxed);
        pushedCount_.store(0, std::memory_order_relaxed);
        droppedCount_.store(0, std::memory_order_relaxed);
        unreadOverwrittenCount_.store(0, std::memory_order_relaxed);
        dropLockCount_.store(0, std::memory_order_relaxed);
        if (seqs_.get() != nullptr && capacity_ > 0) {
            for (size_t i = 0; i < capacity_; ++i) {
                seqs_[i].store(static_cast<size_t>(-1), std::memory_order_relaxed);
            }
        }
    }

    bool EnsureCapacity(size_t capacity) noexcept {
        if (capacity < K_RING_CAPACITY_MIN) {
            capacity = K_RING_CAPACITY_MIN;
        }
        capacity = ClampRingCapacity(capacity);
        if (!IsRingAllocCapacityValid(capacity)) {
            return false;
        }
        if (slots_.get() != nullptr && capacity_ == capacity && seqs_.get() != nullptr) {
            return true;
        }
        auto nextSlots = allocateSlots(capacity);
        auto nextSeqs = allocateSeqs(capacity);
        if (!nextSlots || !nextSeqs) {
            return false;
        }
        auto oldSlots = std::move(slots_);
        auto oldSeqs = std::move(seqs_);
        slots_ = std::move(nextSlots);
        seqs_ = std::move(nextSeqs);
        capacity_ = capacity;
        if (oldSlots) {
            ReleaseRetiredStorage();
            retiredSlots_ = std::move(oldSlots);
            retiredSeqs_ = std::move(oldSeqs);
        }
        Reset();
        return true;
    }

    size_t Capacity() const noexcept { return capacity_; }

    /**
     * Signal-safe: claim a slot pointer for in-place fill (no stack RawSample copy).
     * Caller writes fields then [CommitSlot].
     */
    RawSample* ClaimSlot(size_t* outPos) noexcept {
        const size_t cap = capacity_;
        if (slots_.get() == nullptr || seqs_.get() == nullptr || cap == 0 || outPos == nullptr) {
            droppedCount_.fetch_add(1, std::memory_order_relaxed);
            return nullptr;
        }
        const size_t pos = tail_.fetch_add(1, std::memory_order_relaxed);
        size_t h = head_.load(std::memory_order_relaxed);
        if (pos - h >= cap) {
            const size_t newH = pos - cap + 1;
            while (h < newH) {
                if (head_.compare_exchange_weak(
                    h, newH, std::memory_order_release, std::memory_order_relaxed)) {
                    break;
                }
            }
            // Producer still owns head_. streamPos_ is consumer-only; load is
            // async-signal-safe. newH > streamPos means this wrap ate unread slots.
            droppedCount_.fetch_add(1, std::memory_order_relaxed);
            const size_t sp = streamPos_.load(std::memory_order_relaxed);
            if (newH > sp) {
                unreadOverwrittenCount_.fetch_add(1, std::memory_order_relaxed);
            }
        }
        *outPos = pos;
        return &slots_[SlotIndex(pos, cap)];
    }

    void CommitSlot(size_t pos) noexcept {
        const size_t cap = capacity_;
        if (seqs_.get() == nullptr || cap == 0) {
            return;
        }
        seqs_[SlotIndex(pos, cap)].store(pos, std::memory_order_release);
        pushedCount_.fetch_add(1, std::memory_order_relaxed);
    }

    /** Up to two contiguous ring regions (wrap); pointers into slots_, no memcpy. */
    struct ZeroCopySpan {
        const RawSample* ptr = nullptr;
        size_t count = 0;
        size_t beginPos = 0;
    };

    bool PeekStream(size_t maxCount, ZeroCopySpan* out0, ZeroCopySpan* out1, size_t* outTotal) const noexcept {
        if (out0 == nullptr || out1 == nullptr || outTotal == nullptr) {
            return false;
        }
        *out0 = {};
        *out1 = {};
        *outTotal = 0;
        if (slots_.get() == nullptr || seqs_.get() == nullptr || capacity_ == 0 || maxCount == 0) {
            return false;
        }
        size_t sp = streamPos_.load(std::memory_order_relaxed);
        const size_t h = head_.load(std::memory_order_acquire);
        const size_t t = tail_.load(std::memory_order_acquire);
        // head_ passed streamPos_: [sp,h) are already reclaimed; peek only from h (const — no store).
        if (sp < h) {
            sp = h;
        }
        const size_t cap = capacity_;
        size_t n = 0;
        while (n < maxCount && sp + n < t) {
            if (seqs_[SlotIndex(sp + n, cap)].load(std::memory_order_acquire) != sp + n) {
                break;
            }
            ++n;
        }
        if (n == 0) {
            return false;
        }
        const size_t idx = SlotIndex(sp, cap);
        const size_t first = cap - idx;
        if (n <= first) {
            out0->ptr = &slots_[idx];
            out0->count = n;
            out0->beginPos = sp;
        } else {
            out0->ptr = &slots_[idx];
            out0->count = first;
            out0->beginPos = sp;
            out1->ptr = &slots_[0];
            out1->count = n - first;
            out1->beginPos = sp + first;
        }
        *outTotal = n;
        return true;
    }

    void ConsumeStream(size_t count) noexcept {
        if (count == 0) {
            return;
        }
        size_t sp = streamPos_.load(std::memory_order_relaxed);
        const size_t h = head_.load(std::memory_order_acquire);
        if (sp < h) {
            sp = h;
        }
        streamPos_.store(sp + count, std::memory_order_release);
        hostStreamConsumed_.fetch_add(count, std::memory_order_relaxed);
    }

    /** Samples acked by HOST pull (ConsumeStream); for stop stats / drain diagnostics. */
    size_t HostStreamConsumedCount() const noexcept {
        return hostStreamConsumed_.load(std::memory_order_relaxed);
    }

    size_t PushedCountApprox() const noexcept {
        return pushedCount_.load(std::memory_order_relaxed);
    }

    /** Ring wrap claims (head jumped); includes already-consumed slots. */
    size_t DroppedCount() const noexcept {
        return droppedCount_.load(std::memory_order_relaxed);
    }

    /** Wrap claims that advanced head past the HOST stream cursor (true loss). */
    size_t UnreadOverwrittenCount() const noexcept {
        return unreadOverwrittenCount_.load(std::memory_order_relaxed);
    }

    /** MPSC path never increments this (kept for API / diagnostics). */
    size_t DropLockCount() const noexcept {
        return dropLockCount_.load(std::memory_order_relaxed);
    }

    RawSampleStats Stats() const noexcept {
        return RawSampleStats{PushedCountApprox(), DroppedCount()};
    }

    template <typename F>
    void ForEach(F&& fn) const noexcept {
        const size_t cap = capacity_;
        if (slots_.get() == nullptr || cap == 0) {
            return;
        }
        const size_t h = head_.load(std::memory_order_relaxed);
        const size_t t = tail_.load(std::memory_order_acquire);
        for (size_t i = h; i < t; ++i) {
            if (seqs_.get() != nullptr && seqs_[SlotIndex(i, cap)].load(std::memory_order_acquire) != i) {
                continue;
            }
            fn(slots_[SlotIndex(i, cap)]);
        }
    }

private:
    struct SlotArrayDeleter {
        void operator()(RawSample* p) const noexcept { delete[] p; }
    };
    struct SeqArrayDeleter {
        void operator()(std::atomic<size_t>* p) const noexcept { delete[] p; }
    };
    using SlotOwner = std::unique_ptr<RawSample[], SlotArrayDeleter>;
    using SeqOwner = std::unique_ptr<std::atomic<size_t>[], SeqArrayDeleter>;

    /** G.MEM.01: same predicates as allocateSlots/allocateSeqs (EnsureCapacity gate). */
    static bool IsRingAllocCapacityValid(size_t capacity) noexcept {
        if (capacity == 0) {
            return false;
        }
        if (capacity < K_RING_CAPACITY_MIN || capacity > K_RING_CAPACITY_MAX) {
            return false;
        }
        const size_t byteCap = RingCapacityMaxByBytes();
        if (capacity > byteCap) {
            return false;
        }
        if (capacity > SIZE_MAX / sizeof(RawSample)) {
            return false;
        }
        if (capacity > SIZE_MAX / sizeof(std::atomic<size_t>)) {
            return false;
        }
        return true;
    }

    static SlotOwner allocateSlots(size_t capacity) noexcept {
        // G.MEM.01: validate element count immediately before new[] (inlined for static analysis).
        if (capacity == 0) {
            return SlotOwner();
        }
        if (capacity < K_RING_CAPACITY_MIN || capacity > K_RING_CAPACITY_MAX) {
            return SlotOwner();
        }
        if (capacity > RingCapacityMaxByBytes()) {
            return SlotOwner();
        }
        if (capacity > SIZE_MAX / sizeof(RawSample)) {
            return SlotOwner();
        }
        const size_t allocCount = capacity;
        RawSample* const block = new (std::nothrow) RawSample[allocCount];
        return SlotOwner(block);
    }

    static SeqOwner allocateSeqs(size_t capacity) noexcept {
        // G.MEM.01: validate element count immediately before new[] (inlined for static analysis).
        if (capacity == 0) {
            return SeqOwner();
        }
        if (capacity < K_RING_CAPACITY_MIN || capacity > K_RING_CAPACITY_MAX) {
            return SeqOwner();
        }
        if (capacity > RingCapacityMaxByBytes()) {
            return SeqOwner();
        }
        if (capacity > SIZE_MAX / sizeof(std::atomic<size_t>)) {
            return SeqOwner();
        }
        const size_t allocCount = capacity;
        auto seqs = SeqOwner(new (std::nothrow) std::atomic<size_t>[allocCount]);
        if (!seqs) {
            return seqs;
        }
        for (size_t i = 0; i < allocCount; ++i) {
            seqs[i].store(static_cast<size_t>(-1), std::memory_order_relaxed);
        }
        return seqs;
    }

    /** capacity_ is always a power of two (see ComputeRingCapacity / ClampRingCapacity). */
    static size_t SlotIndex(size_t pos, size_t cap) noexcept { return pos & (cap - 1u); }

    SlotOwner slots_;
    SeqOwner seqs_;
    SlotOwner retiredSlots_;
    SeqOwner retiredSeqs_;
    size_t capacity_ = 0;
    std::atomic<size_t> head_{0};
    std::atomic<size_t> tail_{0};
    std::atomic<size_t> streamPos_{0};
    std::atomic<size_t> hostStreamConsumed_{0};
    std::atomic<size_t> pushedCount_{0};
    std::atomic<size_t> droppedCount_{0};
    std::atomic<size_t> unreadOverwrittenCount_{0};
    std::atomic<size_t> dropLockCount_{0};
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_RAW_SAMPLE_BUFFER_H
