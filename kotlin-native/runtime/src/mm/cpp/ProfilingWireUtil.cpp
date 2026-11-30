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

#include "ProfilingTypes.h"

#include <cstring>

namespace kotlin {
namespace dfx {
namespace profiling {

void WireMemcpy(void* dst, const void* src, size_t byteCount) noexcept {
    if (byteCount == 0 || dst == nullptr || src == nullptr) {
        return;
    }
    std::memcpy(dst, src, byteCount);
}

size_t RoundUpRingCapacity(size_t need) noexcept {
    size_t cap = K_RING_CAPACITY_MIN;
    while (cap < need && cap < K_RING_CAPACITY_MAX) {
        cap <<= 1;
    }
    if (cap > K_RING_CAPACITY_MAX) {
        cap = K_RING_CAPACITY_MAX;
    }
    if (cap < K_RING_CAPACITY_MIN) {
        cap = K_RING_CAPACITY_MIN;
    }
    return cap;
}

size_t RingCapacityMaxByBytes() noexcept {
    const size_t per = RingBytesPerSlot();
    if (per == 0) {
        return K_RING_CAPACITY_MIN;
    }
    size_t maxSlots = K_RING_MAX_BYTES / per;
    if (maxSlots < K_RING_CAPACITY_MIN) {
        return K_RING_CAPACITY_MIN;
    }
    size_t cap = K_RING_CAPACITY_MIN;
    while ((cap << 1) <= maxSlots && (cap << 1) <= K_RING_CAPACITY_MAX) {
        cap <<= 1;
    }
    return cap;
}

size_t ClampRingCapacity(size_t cap) noexcept {
    const size_t byteCap = RingCapacityMaxByBytes();
    if (cap > byteCap) {
        cap = byteCap;
    }
    if (cap > K_RING_CAPACITY_MAX) {
        cap = K_RING_CAPACITY_MAX;
    }
    if (cap < K_RING_CAPACITY_MIN) {
        cap = K_RING_CAPACITY_MIN;
    }
    return cap;
}

size_t ComputeRingCapacity(int intervalUs, int threadCount) noexcept {
    if (intervalUs < K_MIN_INTERVAL_US) {
        intervalUs = K_MIN_INTERVAL_US;
    }
    if (threadCount < 1) {
        threadCount = 1;
    }
    const double rate =
        static_cast<double>(K_RING_TARGET_CAPTURE_SECONDS) * 1'000'000.0 / static_cast<double>(intervalUs);
    const double samples = rate * static_cast<double>(threadCount) * K_RING_HEADROOM;
    size_t need = static_cast<size_t>(samples);
    if (need < K_RING_CAPACITY_MIN) {
        need = K_RING_CAPACITY_MIN;
    }
    return ClampRingCapacity(RoundUpRingCapacity(need));
}

size_t PackWirePauseChunk(uint8_t* dst, size_t cap, const PauseMarker* markers, size_t count) noexcept {
    if (dst == nullptr || markers == nullptr || count == 0) {
        return 0;
    }
    size_t n = count;
    while (n > 0 && PackedPauseChunkBytes(n) > cap) {
        --n;
    }
    if (n == 0) {
        return 0;
    }
    if (n > K_RAW_WIRE_PAUSE_COUNT_MAX) {
        n = K_RAW_WIRE_PAUSE_COUNT_MAX;
    }
    const uint16_t n16 = static_cast<uint16_t>(n);
    WriteRawWireChunkHeader(dst, K_RAW_WIRE_VERSION_PAUSE, n16);
    WireMemcpy(dst + K_RAW_WIRE_PAYLOAD_OFFSET, markers, n * K_RAW_WIRE_PAUSE_RECORD_BYTES);
    return PackedPauseChunkBytes(n);
}

namespace {

void PackWireFromSpan(
    const RawStreamSpan& span,
    size_t maxCount,
    size_t& packed,
    size_t& off,
    bool& stop,
    uint8_t* out,
    size_t cap) noexcept {
    if (stop || span.data == nullptr || span.sampleCount == 0) {
        return;
    }
    const auto* samples = static_cast<const RawSample*>(span.data);
    for (size_t i = 0; i < span.sampleCount && packed < maxCount; ++i) {
        const size_t need = PackedWireSampleBytes(samples[i].depth);
        if (off + need > cap) {
            stop = true;
            return;
        }
        off += PackWireSample(out + off, samples[i]);
        ++packed;
    }
}

} // namespace

size_t PackWireFromSpans(
    const RawStreamSpan& a,
    const RawStreamSpan& b,
    size_t maxCount,
    uint8_t* out,
    size_t cap,
    size_t* outCount) noexcept {
    if (outCount != nullptr) {
        *outCount = 0;
    }
    if (out == nullptr || cap == 0 || maxCount == 0) {
        return 0;
    }
    size_t packed = 0;
    size_t off = 0;
    bool stop = false;
    PackWireFromSpan(a, maxCount, packed, off, stop, out, cap);
    PackWireFromSpan(b, maxCount, packed, off, stop, out, cap);
    if (outCount != nullptr) {
        *outCount = packed;
    }
    return off;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin