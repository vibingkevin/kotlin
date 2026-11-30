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

#ifndef RUNTIME_MM_PROFILING_TYPES_H
#define RUNTIME_MM_PROFILING_TYPES_H

#include <cstddef>
#include <cstdint>
#include <cstring>

namespace kotlin {
namespace dfx {
namespace profiling {

/** Bounded wire-layout copy; all pack paths go through this helper (wraps memcpy). */
void WireMemcpy(void* dst, const void* src, size_t byteCount) noexcept;

/** Sampling period in microseconds (timer interval). Product allows only [IsAllowedSamplingIntervalUs] values. */
constexpr int K_DEFAULT_INTERVAL_US = 1'000;
constexpr int K_INTERVAL_US500 = 500;
constexpr int K_INTERVAL_US1000 = 1'000;
constexpr int K_INTERVAL_US5000 = 5'000;
constexpr int K_MIN_INTERVAL_US = K_INTERVAL_US500;
constexpr int K_MAX_INTERVAL_US = K_INTERVAL_US5000;

/** True when [IntervalUs] is 500, 1000, or 5000 (start API rejects others). */
inline bool IsAllowedSamplingIntervalUs(int intervalUs) noexcept {
    return intervalUs == K_INTERVAL_US500 || intervalUs == K_INTERVAL_US1000 || intervalUs == K_INTERVAL_US5000;
}

/** Legacy ms aliases (1ms .. 20ms); prefer *Us APIs for sub-ms. */
constexpr int K_DEFAULT_INTERVAL_MS = 1;
constexpr int K_MIN_INTERVAL_MS = 1;
constexpr int K_MAX_INTERVAL_MS = 20;
constexpr size_t K_MAX_STACK_DEPTH = 256;
/** SIGPROF unwind cap = K_MAX_STACK_DEPTH. Wire is packed by actual depth; ring stays fixed slots. */
/** Max extra ring commits from timer overrun in one signal (density recovery). */
constexpr int K_MAX_OVERRUN_CATCHUP = 32;
/** Max pause markers bundled per HOST pull / profiler-raw drain. */
constexpr int K_MAX_PAUSE_MARKERS_PER_PEEK = K_MAX_OVERRUN_CATCHUP;
constexpr double K_MICROSECONDS_PER_MILLISECOND = 1000.0;
constexpr int K_MICROSECONDS_PER_SECOND = 1'000'000;
constexpr long K_NANOSECONDS_PER_MICROSECOND = 1000L;

/**
 * Ring sizing: [K_RING_TARGET_CAPTURE_SECONDS] × rate × threadCount × [K_RING_HEADROOM], then clamped to
 * [K_RING_CAPACITY_MIN, K_RING_CAPACITY_MAX] and [K_RING_MAX_BYTES] (slots + seqs_, power-of-two slots).
 * sizeof(RawSample)≈2072B (256 PCs). Wire binary: magic 3R03 + version 2 (header + pcs[0..depth]).
 *
 * Rate switching policy: sampling may not change interval while running (stop first). Each start
 * calls ensureCapacity(ComputeRingCapacity(IntervalUs, nproc)). After clear while idle, the ring
 * shrinks toward ComputeRingCapacity(K_DEFAULT_INTERVAL_US, nproc) so a prior 500µs session does not
 * hold peak RAM until the next 5000µs start.
 */
constexpr size_t K_RING_CAPACITY_MIN = 4096;
constexpr size_t K_RING_CAPACITY_MAX = 262144; // 2^18 upper bound before byte cap
constexpr size_t K_RING_MAX_BYTES = 64u * 1024u * 1024u; // product cap: resident ring <= 64MiB
constexpr int K_RING_TARGET_CAPTURE_SECONDS = 1;
constexpr double K_RING_HEADROOM = 1.2;

/** Round up to power of two within [K_RING_CAPACITY_MIN, K_RING_CAPACITY_MAX]. */
size_t RoundUpRingCapacity(size_t need) noexcept;

enum class ProfilingError : int32_t {
    K_OK = 0,
    K_ALREADY_RUNNING = 1,
    K_NOT_RUNNING = 2,
    K_EXPORT_FAILED = 3,
    K_INVALID_ARGUMENT = 4,
    K_NOT_SUPPORTED = 5,
};

enum class ThreadScope : int32_t {
    /**
     * Kotlin workers (ThreadRegistry): wall [IntervalUs] pulse + on-CPU top-K tgkill(SIGPROF).
     * Sole supported scope.
     */
    K_ALL_KOTLIN_WORKERS = 1,
    /** Not supported. */
    K_ALL_OS_THREADS = 2,
};

/** Cap for tid snapshots (ALL_KOTLIN); timer path only. */
constexpr int K_MAX_SAMPLE_TARGETS = 128;
/** Re-scan /proc + Registry at most this often (signal still every sample interval). */
constexpr int K_TID_SNAPSHOT_REFRESH_US = 100'000; // 100ms
constexpr int K_MAX_EQUAL_INTERVAL_KN_THREADS = 128;
/** Max tids to tgkill(SIGPROF) per wall tick (on-CPU active set cap; safety clamp). */
constexpr int K_MAX_SEND_SIGNAL_PER_TICK = 32;
/** Cap-rotate / budget hilog at most once per this many ns. */
constexpr uint64_t K_TID_CAP_LOG_MIN_INTERVAL_NS = 5'000'000'000uLL; // 5s

struct RawSample {
    uint64_t timestampNs = 0;
    uintptr_t threadId = 0;
    uint16_t depth = 0;
    uint16_t flags = 0;
    uintptr_t pcs[K_MAX_STACK_DEPTH] = {};
};
constexpr size_t K_RAW_SAMPLE_PCS_OFFSET64 = 24;
constexpr size_t K_RAW_SAMPLE_PCS_OFFSET32 = 16;
constexpr size_t K_UINTPTR_BYTE_WIDTH_64 = 8;
constexpr size_t K_UINTPTR_BYTE_WIDTH_32 = 4;
static_assert(
    sizeof(uintptr_t) == K_UINTPTR_BYTE_WIDTH_64
        ? offsetof(RawSample, pcs) == K_RAW_SAMPLE_PCS_OFFSET64
        : offsetof(RawSample, pcs) == K_RAW_SAMPLE_PCS_OFFSET32,
    "unexpected RawSample layout for this pointer size");

inline size_t RingBytesPerSlot() noexcept {
    return sizeof(RawSample) + sizeof(size_t);
}

/** Largest power-of-two slot count with slots_ + seqs_ total <= K_RING_MAX_BYTES. */
size_t RingCapacityMaxByBytes() noexcept;

size_t ClampRingCapacity(size_t cap) noexcept;

/**
 * Ring slot count for [IntervalUs] and [threadCount] (>=1): target ~1s at 1.2x headroom,
 * round up to a power of two, then apply [K_RING_MAX_BYTES] (256-PC slots → typically 16384 cap).
 */
size_t ComputeRingCapacity(int intervalUs, int threadCount) noexcept;

/** Resident bytes after ensureCapacity(cap) (approximate, for logging). */
inline size_t RingAllocatedBytes(size_t slotCount) noexcept {
    return slotCount * RingBytesPerSlot();
}

/** JSON `format` field for [ProfilingSession::ExportSession] and CDP meta fragments. */
inline constexpr const char K_PROFILING_SESSION_JSON_FORMAT[] = "kmp-native-cpu-session-v1";

/** Wire chunk prefix: magic u32 + version u16 + count u16 (bytes). */
constexpr size_t K_RAW_WIRE_CHUNK_HEADER_BYTES = 8;
constexpr size_t K_WIRE_BYTES_U32 = sizeof(uint32_t);
constexpr size_t K_WIRE_BYTES_U16 = sizeof(uint16_t);
constexpr size_t K_WIRE_BYTES_U64 = sizeof(uint64_t);
constexpr size_t K_RAW_WIRE_MAGIC_OFFSET = 0;
constexpr size_t K_RAW_WIRE_VERSION_OFFSET = K_WIRE_BYTES_U32;
constexpr size_t K_RAW_WIRE_COUNT_OFFSET = K_WIRE_BYTES_U32 + K_WIRE_BYTES_U16;
constexpr size_t K_RAW_WIRE_PAYLOAD_OFFSET = K_RAW_WIRE_CHUNK_HEADER_BYTES;
constexpr size_t K_RAW_WIRE_PACK_TIMESTAMP_OFFSET = 0;
constexpr size_t K_RAW_WIRE_PACK_THREAD_ID_OFFSET = K_WIRE_BYTES_U64;
constexpr size_t K_RAW_WIRE_PACK_DEPTH_OFFSET = K_WIRE_BYTES_U64 + K_WIRE_BYTES_U64;
constexpr size_t K_RAW_WIRE_PACK_FLAGS_OFFSET = K_RAW_WIRE_PACK_DEPTH_OFFSET + K_WIRE_BYTES_U16;
constexpr size_t K_RAW_WIRE_PACK_PCS_OFFSET = K_RAW_WIRE_PACK_FLAGS_OFFSET + K_WIRE_BYTES_U16;

/** Wire header for HOST pull: Agent/Host consume this, not an extra publish ring. */
constexpr uint32_t K_RAW_WIRE_MAGIC = 0x33523033u; // '3R03'
/** v2: packed samples (20B header + depth×u64 PCs). v1 was fixed 1048B / 128 PCs. */
constexpr uint16_t K_RAW_WIRE_VERSION = 2;
/** v3 sidecar chunk: pause markers (not samples). Same magic, concatenated after v2. */
constexpr uint16_t K_RAW_WIRE_VERSION_PAUSE = 3;

inline void WriteRawWireChunkHeader(
    uint8_t* dst, uint16_t version, uint16_t count) noexcept {
    const uint32_t magic = K_RAW_WIRE_MAGIC;
    WireMemcpy(dst + K_RAW_WIRE_MAGIC_OFFSET, &magic, K_WIRE_BYTES_U32);
    WireMemcpy(dst + K_RAW_WIRE_VERSION_OFFSET, &version, K_WIRE_BYTES_U16);
    WireMemcpy(dst + K_RAW_WIRE_COUNT_OFFSET, &count, K_WIRE_BYTES_U16);
}
/** Max pause markers in one wire chunk (u16 count field). */
constexpr uint32_t K_RAW_WIRE_PAUSE_COUNT_MAX = 0xFFFFu;
/** ts u64 + tid u64 + depth u16 + flags u16 (no in-memory 4B pad). */
constexpr size_t K_RAW_WIRE_SAMPLE_HEADER_BYTES = 20;

/** GC / kdump STW hole on the Host timeline. Not a stack sample. */
constexpr uint32_t K_PAUSE_REASON_GC_STW = 1;

struct PauseMarker {
    uint64_t startNs = 0;
    uint64_t endNs = 0;
    uint32_t reason = K_PAUSE_REASON_GC_STW;
    uint32_t flags = 0;
};
/** startNs u64 + endNs u64 + reason u32 + flags u32. */
constexpr size_t K_RAW_WIRE_PAUSE_RECORD_BYTES = 24;
static_assert(sizeof(PauseMarker) == K_RAW_WIRE_PAUSE_RECORD_BYTES, "pause wire ABI");

inline size_t PackedPauseChunkBytes(size_t count) noexcept {
    return K_RAW_WIRE_CHUNK_HEADER_BYTES + count * K_RAW_WIRE_PAUSE_RECORD_BYTES;
}

constexpr size_t K_MAX_PAUSE_CHUNK_BYTES = K_RAW_WIRE_CHUNK_HEADER_BYTES
    + static_cast<size_t>(K_MAX_PAUSE_MARKERS_PER_PEEK) * K_RAW_WIRE_PAUSE_RECORD_BYTES;

inline size_t PauseMarkerCountFromChunkBytes(size_t chunkBytes) noexcept {
    if (chunkBytes < K_RAW_WIRE_CHUNK_HEADER_BYTES) {
        return 0;
    }
    return (chunkBytes - K_RAW_WIRE_CHUNK_HEADER_BYTES) / K_RAW_WIRE_PAUSE_RECORD_BYTES;
}

size_t PackWirePauseChunk(uint8_t* dst, size_t cap, const PauseMarker* markers, size_t count) noexcept;

inline uint16_t ClampSampleDepth(uint16_t depth) noexcept {
    return depth > static_cast<uint16_t>(K_MAX_STACK_DEPTH) ? static_cast<uint16_t>(K_MAX_STACK_DEPTH) : depth;
}

inline size_t PackedWireSampleBytes(uint16_t depth) noexcept {
    return K_RAW_WIRE_SAMPLE_HEADER_BYTES + static_cast<size_t>(ClampSampleDepth(depth)) * sizeof(uint64_t);
}

inline size_t PackWireSample(uint8_t* dst, const RawSample& sample) noexcept {
    const uint16_t depth = ClampSampleDepth(sample.depth);
    WireMemcpy(dst + K_RAW_WIRE_PACK_TIMESTAMP_OFFSET, &sample.timestampNs, K_WIRE_BYTES_U64);
    WireMemcpy(dst + K_RAW_WIRE_PACK_THREAD_ID_OFFSET, &sample.threadId, K_WIRE_BYTES_U64);
    WireMemcpy(dst + K_RAW_WIRE_PACK_DEPTH_OFFSET, &depth, K_WIRE_BYTES_U16);
    WireMemcpy(dst + K_RAW_WIRE_PACK_FLAGS_OFFSET, &sample.flags, K_WIRE_BYTES_U16);
    if (depth != 0) {
        WireMemcpy(dst + K_RAW_WIRE_PACK_PCS_OFFSET, sample.pcs, static_cast<size_t>(depth) * sizeof(uintptr_t));
    }
    return PackedWireSampleBytes(depth);
}

struct RawStreamSpan {
    const void* data = nullptr;
    size_t bytes = 0;
    size_t sampleCount = 0;
};

size_t PackWireFromSpans(
    const RawStreamSpan& a,
    const RawStreamSpan& b,
    size_t maxCount,
    uint8_t* out,
    size_t cap,
    size_t* outCount) noexcept;

constexpr uint16_t K_FLAG_TRUNCATED = 1u << 0;

struct RawSampleStats {
    size_t pushedCount = 0;
    size_t droppedCount = 0;
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_PROFILING_TYPES_H
