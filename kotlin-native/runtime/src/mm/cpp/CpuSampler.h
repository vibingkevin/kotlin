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
 * ALL_KOTLIN_WORKERS: wall timer @ IntervalUs then sIGPROF (on-CPU top-K tgkill).
 * Never LockForIter or heavy work inside SIGPROF handler.
 * Header stays platform-neutral: no POSIX signal/thread types here so all
 * kotlin-native targets (mobile POSIX, iOS, OHOS, …) can compile the mm module.
 */

#ifndef RUNTIME_MM_CPU_SAMPLER_H
#define RUNTIME_MM_CPU_SAMPLER_H

#include <atomic>

#include "ProfilingTypes.h"
#include "RawSampleBuffer.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSampler {
public:
    static CpuSampler& Instance() noexcept;

    /** [IntervalUs] must be 500, 1000, or 5000 µs ([IsAllowedSamplingIntervalUs]). */
    ProfilingError Start(int intervalUs, ThreadScope scope) noexcept;
    ProfilingError Stop() noexcept;
    bool IsRunning() const noexcept;
    /** Wall timer loop gate; cleared before join on Stop (separate from [running_]). */
    bool IsCadenceActive() const noexcept;

    /**
     * When idle: shrink the sample ring toward the default-interval footprint (1000µs × nproc).
     * Used after KMPProfiler.clear when the user had previously started at a faster interval (500µs).
     */
    void ShrinkSampleRingToDefaultFootprint() noexcept;

    RawSampleBuffer& Buffer() noexcept { return buffer_; }
    const RawSampleBuffer& Buffer() const noexcept { return buffer_; }

    int IntervalUs() const noexcept { return intervalUs_; }
    /** Rounded down whole milliseconds (for legacy logs); prefer [IntervalUs]. */
    int IntervalMs() const noexcept { return intervalUs_ / 1000; }
    ThreadScope ActiveThreadScope() const noexcept { return scope_; }
    // Signal pipeline diagnostics (cumulative since process start).
    static uint64_t DiagHandlerEnter() noexcept;
    static uint64_t DiagCpuFilterKeep() noexcept;
    static uint64_t DiagCpuFilterSkip() noexcept;
    static uint64_t DiagTimerOverruns() noexcept;

    /** GC/kdump STW: nested-safe pause so SIGPROF does not record fake hotspots. */
    void OnStwBegin() noexcept;
    /** After waitAllThreads: world is stopped; stamp pause startNs. */
    void OnStwWorldStopped() noexcept;
    void OnStwEnd() noexcept;
    bool IsStwPaused() const noexcept;

    uint64_t StwDroppedCount() const noexcept;
    bool HasPauseStream() const noexcept;
    size_t PeekPauseStream(PauseMarker* out, size_t max) const noexcept;
    void ConsumePauseStream(size_t n) noexcept;

    /**
     * SIGPROF entry from the runtime signal trampoline.
     * [ucontext] is owned by the OS and valid only for the duration of this call.
     * [overrun] is extra timer expirations coalesced into this delivery (0 if unknown).
     */
    void OnSignal(int signo, void* ucontext, int overrun = 0) noexcept;

    /** Discovery metrics (stable until next start). ALL_KOTLIN: registry candidate count. */
    int TargetThreadCount() const noexcept {
        return targetThreadCount_.load(std::memory_order_acquire);
    }
    int DiscoveredThreadCount() const noexcept {
        return discoveredThreadCount_.load(std::memory_order_acquire);
    }
    /** Host/CDP stop stats: on-CPU SIGPROF spray (busySet), not kotlinCandidateThreadCount. */
    int OnCpuBusySetLive() const noexcept;
    uint64_t OnCpuBusySetAvg() const noexcept;
    int OnCpuBusySetCap() const noexcept;
    bool IsTargetListCapped() const noexcept {
        return targetListCapped_.load(std::memory_order_acquire) != 0;
    }

    void SetDiscoveryMetrics(int target, int discovered, bool capped) noexcept {
        targetThreadCount_.store(target, std::memory_order_release);
        discoveredThreadCount_.store(discovered, std::memory_order_release);
        targetListCapped_.store(capped ? 1 : 0, std::memory_order_release);
    }

    /** ALL_KOTLIN: ThreadRegistry Register/Unregister → SampleThreads roster. */
    static void NotifyKotlinWorkerRegistered(int64_t threadId, size_t nativeStackBytes) noexcept;
    static void NotifyKotlinWorkerUnregistered(int64_t threadId) noexcept;

    void ResetDiagnostics() noexcept {
        targetThreadCount_.store(0, std::memory_order_relaxed);
        discoveredThreadCount_.store(0, std::memory_order_relaxed);
        targetListCapped_.store(0, std::memory_order_relaxed);
    }

private:
    CpuSampler() noexcept = default;
    ~CpuSampler();

    CpuSampler(const CpuSampler&) = delete;
    CpuSampler& operator=(const CpuSampler&) = delete;

    ProfilingError PrepareSampleRingForStart(int threadFactor) noexcept;
    ProfilingError StartCadenceOrRollback(bool tickOk) noexcept;
    ProfilingError CompleteStartLaunch(int tidCount, ThreadScope scope, bool tickOk) noexcept;
    void RollbackStartAfterCadenceFailure() noexcept;
    void LogStopStats(const char* backendName) const noexcept;

    RawSampleBuffer buffer_;
    std::atomic<bool> running_{false};
    std::atomic<bool> cadenceActive_{false};
    int intervalUs_ = K_DEFAULT_INTERVAL_US;
    ThreadScope scope_ = ThreadScope::K_ALL_KOTLIN_WORKERS;

    std::atomic<int> targetThreadCount_{0};
    std::atomic<int> discoveredThreadCount_{0};
    std::atomic<int> targetListCapped_{0};
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_H
