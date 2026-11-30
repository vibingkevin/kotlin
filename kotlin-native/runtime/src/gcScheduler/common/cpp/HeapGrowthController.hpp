/*
 * Copyright 2010-2023 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>

#include "GCSchedulerConfig.hpp"
#include "Logging.hpp"

namespace kotlin::gcScheduler::internal {
// Number of bytes in one mebibyte (MiB).
constexpr uint32_t BYTES_PER_MB = 1024 * 1024;

class HeapGrowthController {
public:
    enum class MemoryBoundary {
        // Memory usage is low.
        kNone,
        // Memory usage is high, GC should be triggered.
        kTrigger,
        // Memory usage is critical, GC is running behind the mutators. Mutators should pause.
        kTarget,
    };

    explicit HeapGrowthController(GCSchedulerConfig& config) noexcept : config_(config) {}

    // Can be called by any thread.
    MemoryBoundary boundaryForHeapSize(size_t totalAllocatedBytes) noexcept {
        const size_t targetHeapBytes =
                static_cast<size_t>(config_.targetHeapBytes.load(std::memory_order_acquire));
        const size_t triggerHeapBytes = static_cast<size_t>(
                targetHeapBytes * config_.heapTriggerCoefficient.load(std::memory_order_relaxed));
        RuntimeLogDebug({logging::Tag::kGCScheduler}, "Total allocated %zu bytes", totalAllocatedBytes);
        if (totalAllocatedBytes >= targetHeapBytes) {
            return config_.mutatorAssists() ? MemoryBoundary::kTarget : MemoryBoundary::kTrigger;
        } else if (totalAllocatedBytes >= triggerHeapBytes) {
            return MemoryBoundary::kTrigger;
        } else {
            return MemoryBoundary::kNone;
        }
    }

    // Called by the GC thread.
    void updateBoundaries(size_t aliveBytes) noexcept {
        if (config_.autoTune.load()) {
            const double oldTargetHeapBytes = config_.targetHeapBytes.load(std::memory_order_relaxed);
            const double estimatedTargetHeapBytes =
                    static_cast<double>(aliveBytes) / config_.targetHeapUtilization;
            double targetHeapBytes = (estimatedTargetHeapBytes + oldTargetHeapBytes) / 2;
            RuntimeLogInfo({kTagGC}, "Epoch: heap sizes (MiB): alive=%u, previousTarget=%u, "
                                   "estimatedTarget=%u, averagedTarget=%u",
                           (uint32_t)(aliveBytes / BYTES_PER_MB),
                           (uint32_t)(oldTargetHeapBytes / BYTES_PER_MB),
                           (uint32_t)(estimatedTargetHeapBytes / BYTES_PER_MB),
                           (uint32_t)(targetHeapBytes / BYTES_PER_MB));

            if (!std::isfinite(targetHeapBytes)) {
                // This shouldn't happen in practice: targetHeapUtilization is in (0, 1]. But in case it does, don't touch anything.
                return;
            }
            double minHeapBytes = static_cast<double>(config_.minHeapBytes.load(std::memory_order_relaxed));
            double maxHeapBytes = static_cast<double>(config_.maxHeapBytes.load(std::memory_order_relaxed));
            targetHeapBytes = std::min(std::max(targetHeapBytes, minHeapBytes), maxHeapBytes);
            config_.targetHeapBytes.store(static_cast<int64_t>(targetHeapBytes), std::memory_order_release);
        }
        const size_t targetHeapBytesSnapshot = targetHeapBytes();
        const size_t triggerHeapBytesSnapshot = static_cast<size_t>(
            targetHeapBytesSnapshot * config_.heapTriggerCoefficient.load(std::memory_order_relaxed));
        RuntimeLogInfo(
            {logging::Tag::kGCScheduler}, "Updated heap boundaries: alive %zu, target %zu, trigger %zu", aliveBytes,
            targetHeapBytesSnapshot, triggerHeapBytesSnapshot);
    }

    size_t targetHeapBytes() const noexcept {
        return static_cast<size_t>(config_.targetHeapBytes.load(std::memory_order_acquire));
    }

    size_t triggerHeapBytes() const noexcept {
        const size_t targetHeapBytesSnapshot = targetHeapBytes();
        return static_cast<size_t>(
                targetHeapBytesSnapshot * config_.heapTriggerCoefficient.load(std::memory_order_relaxed));
    }

private:
    GCSchedulerConfig& config_;
};

} // namespace kotlin::gcScheduler::internal
