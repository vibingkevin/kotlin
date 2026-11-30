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
 * Header stays POSIX-free; implementation is in CpuSamplerTimer.cpp.
 */

#ifndef RUNTIME_MM_CPU_SAMPLER_TIMER_H
#define RUNTIME_MM_CPU_SAMPLER_TIMER_H

#include <atomic>
#include <cstdint>
#include <memory>

#include "CpuSamplerCommon.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSamplerTimerBase;

/** Owns the timer thread; delegates wall-clock waits to [CpuSamplerTimerBase]. */
class CpuSamplerTimer final {
public:
    CpuSamplerTimer() noexcept;
    ~CpuSamplerTimer();

    CpuSamplerTimer(const CpuSamplerTimer&) = delete;
    CpuSamplerTimer& operator=(const CpuSamplerTimer&) = delete;

    void ResetCounters() noexcept;

    /**
     * [isRunningCtx] / [onTickCtx] are opaque user cookies passed to the wall-loop hooks
     * (async-signal-safe on the timer thread only).
     */
    bool Start(
            int intervalUs,
            CpuSamplerTimerIsRunningFn isRunningFn,
            void* isRunningCtx,
            CpuSamplerTimerTickFn onTick,
            void* onTickCtx) noexcept;

    void Join() noexcept;

    CpuSamplerTimerType ActiveType() const noexcept;
    uint64_t TimerWakes() const noexcept;
    uint64_t SkippedExpirations() const noexcept;
    int64_t TimerTid() const noexcept;
    const char* ActiveTypeName() const noexcept;

    /** Wall-loop hooks for CpuSamplerTimer* backends (separate TUs). */
    int WallIntervalUs() const noexcept;
    bool PollSamplerRunning() const noexcept;
    void DispatchWallTick() noexcept;
    void NoteWallWake(uint64_t coalescedSkipped) noexcept;
    void NoteWallCatchUpSkipped(uint64_t skipped) noexcept;

private:
    friend class CpuSamplerTimerBase;

    struct Impl;
    std::unique_ptr<Impl> impl_;

    /** Timer thread: scheduling boost, backend select, then [CpuSamplerTimerBase::runLoop]. */
    void RunTimerLoop() noexcept;

    std::atomic<CpuSamplerTimerType> type_{CpuSamplerTimerType::K_NONE};
    std::atomic<uint64_t> wakes_{0};
    std::atomic<uint64_t> skipped_{0};
    std::atomic<int64_t> timerTid_{0};
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_TIMER_H
