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

#ifndef RUNTIME_MM_CPU_SAMPLER_ON_CPU_THREADS_H
#define RUNTIME_MM_CPU_SAMPLER_ON_CPU_THREADS_H

#include <cstdint>

#include <sys/types.h>

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSamplerOnCpuThreads final {
public:
    CpuSamplerOnCpuThreads() = delete;

    static constexpr int K_ACTIVE_SET_CAP_MAX = 64;
    /** Upper bound for rebuild-period length in wall-timer ticks. */
    static constexpr int K_MAX_REBUILD_PERIOD_TICKS = K_ACTIVE_SET_CAP_MAX;
    /** Fixed wall interval between top-K rebuilds (rebuild thread sleeps this long). */
    static constexpr uint64_t K_REBUILD_WALL_NS = 8'000'000; // 8ms

    using ServiceTidFilter = bool (*)(pid_t) noexcept;

    static int OnlineProcessorCount() noexcept;

    static void ResetSession() noexcept;

    static void ReleaseStaleWatchSlots() noexcept;
    static void ClearWatchSlotForTid(pid_t tid) noexcept;
    static void NoteHandlerCpuCost(pid_t tid, uint64_t deltaNs) noexcept;

    static bool Contains(pid_t tid) noexcept;
    static int Cap() noexcept;
    static uint64_t RebuildWallNs() noexcept;
    static int RebuildPeriodTicksForInterval(int intervalUs) noexcept;

    /** Rebuild thread: worker roster → top-k (excludes service tids). */
    static void RebuildAllKotlinWorkers(ServiceTidFilter isServiceTid, int intervalUs) noexcept;

    struct ActiveView {
        pid_t tids[K_ACTIVE_SET_CAP_MAX];
        int count = 0;
    };
    static void LoadActive(ActiveView* out) noexcept;

    static int LiveCount() noexcept;
    static uint64_t SizeSum() noexcept;
    static uint64_t RebuildCount() noexcept;
    static int LastRebuildPeriodTicks() noexcept;
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_ON_CPU_THREADS_H
