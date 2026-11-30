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

#include "CpuSampler.h"

#include <atomic>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include "AsyncSafeFpUnwind.h"
#include "CpuSamplerOnCpuRebuild.h"
#include "CpuSamplerOnCpuThreads.h"
#include "CpuSamplerSampleThreads.h"
#include "CpuSamplerPause.h"
#include "CpuSamplerSignalSender.h"
#include "CpuSamplerSignalHandler.h"
#include "CpuSamplerServicePriority.h"
#include "CpuSamplerTimer.h"
#include "Logging.hpp"
#include "Porting.h"
#include "ProfilingGate.h"
#include "ProfilingPlatform.h"
// Wall-timer + SIGPROF platform backend (OHOS / Android) at file scope below [kotlin::dfx::profiling].
// Handler install/unwind live in CpuSamplerSignalHandler / AsyncSafeFpUnwind.
#if KONAN_DFX_TIMER_BACKEND

#include <pthread.h>
#include <time.h>
#include <unistd.h>

#include <new>
#include <system_error>
#include <thread>
#include <vector>

#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"

namespace kotlin {
namespace dfx {
namespace profiling {

std::atomic<int> g_samplerScopeValue{0};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

namespace {

using kotlin::dfx::profiling::g_samplerScopeValue;
namespace on_cpu_rebuild = kotlin::dfx::profiling::on_cpu_rebuild;
namespace sampler_pause = kotlin::dfx::profiling::sampler_pause;
namespace signal_sender = kotlin::dfx::profiling::signal_sender;
namespace signal_handler = kotlin::dfx::profiling::signal_handler;

kotlin::dfx::profiling::CpuSamplerTimer g_wallTimer;

bool isSamplerServiceTid(pid_t tid) noexcept;

bool extraServiceTidForSender(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    const pid_t TimerTid = static_cast<pid_t>(g_wallTimer.TimerTid());
    if (TimerTid > 0 && tid == TimerTid) {
        return true;
    }
    return on_cpu_rebuild::IsWorkerTid(tid);
}

void joinTimerThread() noexcept {
    signal_sender::WakeWorkers();
    signal_sender::JoinWorkers();
    on_cpu_rebuild::JoinWorker();
    g_wallTimer.Join();
}

bool isSamplerServiceTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    if (extraServiceTidForSender(tid)) {
        return true;
    }
    return signal_sender::IsPoolWorkerTid(tid);
}

void resetSamplerSessionCounters() noexcept {
    signal_handler::ResetHandlerCounters();
    signal_sender::ResetSessionCounters();
    kotlin::dfx::profiling::CpuSamplerOnCpuThreads::ResetSession();
}

bool wallTimerIsRunning(void* ctx) noexcept {
    auto* sampler = static_cast<kotlin::dfx::profiling::CpuSampler*>(ctx);
    return sampler->IsCadenceActive();
}

void wallTimerOnTick(void* ctx) noexcept {
    signal_sender::OnWallTimerTick(static_cast<kotlin::dfx::profiling::CpuSampler*>(ctx));
}

const char* scopeLabel(kotlin::dfx::profiling::ThreadScope scope) noexcept {
    (void)scope;
    return "ALL_KOTLIN";
}

} // namespace

#endif // KONAN_DFX_TIMER_BACKEND

namespace kotlin {
namespace dfx {
namespace profiling {

CpuSampler& CpuSampler::Instance() noexcept {
    static CpuSampler instance;
    return instance;
}

CpuSampler::~CpuSampler() {
#if KONAN_DFX_TIMER_BACKEND
    if (running_.load(std::memory_order_acquire)) {
        Stop();
    }
#endif
}

void CpuSampler::NotifyKotlinWorkerRegistered(int64_t threadId, size_t nativeStackBytes) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!IsDfxProfilingActive()) {
        return;
    }
    const pid_t tid = static_cast<pid_t>(threadId);
    CpuSamplerSampleThreads::NotifyWorkerRegistered(tid, nativeStackBytes);
    auto& sampler = Instance();
    if (sampler.IsRunning()) {
        const int n = CpuSamplerSampleThreads::WorkerCount();
        sampler.SetDiscoveryMetrics(n > 0 ? n : 0, n > 0 ? n : 0, false);
    }
#else
    (void)threadId;
    (void)nativeStackBytes;
#endif
}

void CpuSampler::NotifyKotlinWorkerUnregistered(int64_t threadId) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!IsDfxProfilingActive()) {
        return;
    }
    const pid_t tid = static_cast<pid_t>(threadId);
    auto& sampler = Instance();
    const bool running = sampler.IsRunning();
    CpuSamplerSampleThreads::NotifyWorkerUnregistered(tid);
    if (running) {
        kotlin::dfx::profiling::CpuSamplerOnCpuThreads::ClearWatchSlotForTid(tid);
        const int n = CpuSamplerSampleThreads::WorkerCount();
        sampler.SetDiscoveryMetrics(n > 0 ? n : 0, n > 0 ? n : 0, false);
    }
#else
    (void)threadId;
#endif
}

bool CpuSampler::IsCadenceActive() const noexcept {
    return cadenceActive_.load(std::memory_order_acquire);
}

ProfilingError CpuSampler::PrepareSampleRingForStart(int threadFactor) noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    (void)threadFactor;
    return ProfilingError::K_NOT_SUPPORTED;
#else
    buffer_.ReleaseRetiredStorage();
    ShrinkSampleRingToDefaultFootprint();
    const size_t ringCap = ComputeRingCapacity(intervalUs_, threadFactor);
    RuntimeLogInfo({logging::Tag::kRT}, "DFX CpuSampler ensureCapacity=%zu", ringCap);
    if (!buffer_.EnsureCapacity(ringCap)) {
        signal_handler::UninstallSigprofHandler();
        g_samplerScopeValue.store(0, std::memory_order_release);
        running_.store(false, std::memory_order_release);
        RuntimeLogWarning(
        {logging::Tag::kRT},
        "DFX ring ensureCapacity(%zu) failed IntervalUs=%d threads=%d",
        ringCap,
        intervalUs_,
        threadFactor);
        konan::consoleErrorf("DFX CpuSampler start failed: ring ensureCapacity(%zu) failed\n", ringCap);
        return ProfilingError::K_NOT_SUPPORTED;
    }
    buffer_.Reset();
    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler ring ready capacity=%zu ringBytes=%zu (cap=%lluMiB)",
        buffer_.Capacity(),
        RingAllocatedBytes(buffer_.Capacity()),
        static_cast<unsigned long long>(K_RING_MAX_BYTES / (1024u * 1024u)));
    return ProfilingError::K_OK;
#endif
}

void CpuSampler::RollbackStartAfterCadenceFailure() noexcept {
#if KONAN_DFX_TIMER_BACKEND
    cadenceActive_.store(false, std::memory_order_release);
    running_.store(false, std::memory_order_release);
    joinTimerThread();
    signal_handler::UninstallSigprofHandler();
    g_samplerScopeValue.store(0, std::memory_order_release);
    RuntimeLogWarning({logging::Tag::kRT}, "DFX CpuSampler start failed: timer or rebuild thread");
    konan::consoleErrorf("DFX CpuSampler start failed: timer or rebuild thread creation failed\n");
#endif
}

ProfilingError CpuSampler::StartCadenceOrRollback(bool tickOk) noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    (void)tickOk;
    return ProfilingError::K_NOT_SUPPORTED;
#else
    try {
        if (tickOk) {
            signal_sender::StartWorkers(this);
        }
        on_cpu_rebuild::StartWorker(this, isSamplerServiceTid);
        cadenceActive_.store(true, std::memory_order_release);
        if (!g_wallTimer.Start(intervalUs_, wallTimerIsRunning, this, wallTimerOnTick, this)) {
            cadenceActive_.store(false, std::memory_order_release);
            throw std::system_error(std::make_error_code(std::errc::resource_unavailable_try_again),
                                    "CpuSamplerTimer start");
        }
        RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler timer IntervalUs=%d signalSenderPool=%d rebuildThread=%d "
        "cadence=wall+onCpuTopK rebuildWallMs=%llums busyCap=%d busyLive=%d",
        intervalUs_,
        signal_sender::PoolN(),
        1,
        static_cast<unsigned long long>(CpuSamplerOnCpuThreads::K_REBUILD_WALL_NS / 1'000'000ull),
        CpuSamplerOnCpuThreads::Cap(),
        CpuSamplerOnCpuThreads::LiveCount());
        return ProfilingError::K_OK;
    } catch (const std::system_error&) {
        RollbackStartAfterCadenceFailure();
        return ProfilingError::K_NOT_SUPPORTED;
    }
#endif
}

ProfilingError CpuSampler::CompleteStartLaunch(int tidCount, ThreadScope scope, bool tickOk) noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    (void)tidCount;
    (void)scope;
    (void)tickOk;
    return ProfilingError::K_NOT_SUPPORTED;
#else
    if (!tickOk) {
        RuntimeLogWarning(
        {logging::Tag::kRT},
        "DFX CpuSampler eventfd pool open failed poolN=%d; wall tick will use direct spray",
        signal_sender::PoolN());
    }
    resetSamplerSessionCounters();
    g_wallTimer.ResetCounters();
    on_cpu_rebuild::PrimeBusySet(this, isSamplerServiceTid);
    const ProfilingError cadenceErr = StartCadenceOrRollback(tickOk);
    if (cadenceErr != ProfilingError::K_OK) {
        return cadenceErr;
    }
    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler started IntervalUs=%d (~%.2fms) scope=%s tidCount=%d ringCapacity=%zu "
        "cadence=wall+signalSender+rebuild signalSenderPool=%d",
        intervalUs_,
        intervalUs_ / K_MICROSECONDS_PER_MILLISECOND,
        scopeLabel(scope),
        tidCount,
        buffer_.Capacity(),
        signal_sender::PoolN());
    return ProfilingError::K_OK;
#endif
}

void CpuSampler::LogStopStats(const char* backendName) const noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    (void)backendName;
#else
    const int poolNStopped = signal_sender::PoolN();
    const uint64_t rebuilds = CpuSamplerOnCpuThreads::RebuildCount();
    const uint64_t busySetAvg = rebuilds == 0 ? 0 : CpuSamplerOnCpuThreads::SizeSum() / rebuilds;
    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler stopped pushed=%zu dropped=%zu ringCapacity=%zu "
        "TimerWakes=%llu SkippedExpirations=%llu overrunsReported=%llu overrunsCaught=%llu "
        "cpuFilterKeep=%llu cpuFilterSkip=%llu stwDropped=%llu "
        "tgkillSent=%llu handlerEnter=%llu signalSenderTickMerged=%llu signalSenderTickMerged0=%llu "
        "signalSenderTickMerged1=%llu "
        "busyFire=%llu busyRebuilds=%llu busySet=%d busySetAvg=%llu rebuildTicks=%d "
        "RebuildWallNs=%llu SprayNsAvg=%llu SprayNsMax=%llu signalSenderPool=%d backend=%s",
        buffer_.PushedCountApprox(),
        buffer_.DroppedCount(),
        buffer_.Capacity(),
        static_cast<unsigned long long>(g_wallTimer.TimerWakes()),
        static_cast<unsigned long long>(g_wallTimer.SkippedExpirations()),
        static_cast<unsigned long long>(signal_handler::TimerOverrunsReportedCount()),
        static_cast<unsigned long long>(signal_handler::TimerOverrunsCaughtCount()),
        static_cast<unsigned long long>(signal_handler::CpuFilterKeepCount()),
        static_cast<unsigned long long>(signal_handler::CpuFilterSkipCount()),
        static_cast<unsigned long long>(signal_handler::StwDroppedCount()),
        static_cast<unsigned long long>(signal_sender::TgkillSentCount()),
        static_cast<unsigned long long>(signal_handler::HandlerEnterCount()),
        static_cast<unsigned long long>(signal_sender::TickMergedCount()),
        static_cast<unsigned long long>(signal_sender::TickMergedByWorker(0)),
        static_cast<unsigned long long>(signal_sender::TickMergedByWorker(1)),
        static_cast<unsigned long long>(signal_sender::BusyFireCount()),
        static_cast<unsigned long long>(rebuilds),
        CpuSamplerOnCpuThreads::LiveCount(),
        static_cast<unsigned long long>(busySetAvg),
        CpuSamplerOnCpuThreads::LastRebuildPeriodTicks(),
        static_cast<unsigned long long>(CpuSamplerOnCpuThreads::K_REBUILD_WALL_NS),
        static_cast<unsigned long long>(signal_sender::SprayNsAvg()),
        static_cast<unsigned long long>(signal_sender::SprayNsMax()),
        poolNStopped,
        backendName);
#endif
}

ProfilingError CpuSampler::Start(int intervalUs, enum ThreadScope scope) noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    (void)intervalUs;
    (void)scope;
    return ProfilingError::K_NOT_SUPPORTED;
#else
    if (!IsDfxProfilingActive()) {
        return ProfilingError::K_NOT_SUPPORTED;
    }
    if (scope != ThreadScope::K_ALL_KOTLIN_WORKERS) {
        return ProfilingError::K_INVALID_ARGUMENT;
    }

    bool expected = false;
    if (!running_.compare_exchange_strong(expected, true, std::memory_order_acq_rel)) {
        return ProfilingError::K_ALREADY_RUNNING;
    }

    if (!IsAllowedSamplingIntervalUs(intervalUs)) {
        running_.store(false, std::memory_order_release);
        return ProfilingError::K_INVALID_ARGUMENT;
    }

    intervalUs_ = intervalUs;
    scope_ = scope;
    g_samplerScopeValue.store(static_cast<int>(scope), std::memory_order_release);
    ResetDiagnostics();
    sampler_pause::Reset();

    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler start enter IntervalUs=%d scope=%s",
        intervalUs_,
        scopeLabel(scope));

    // FIRST: install sIGPROF (default action = terminate → silent exit).
    // Must precede ring alloc, tid snapshot, and any timer_create.
    const ProfilingError installErr = signal_handler::InstallSigprofHandler();
    if (installErr != ProfilingError::K_OK) {
        g_samplerScopeValue.store(0, std::memory_order_release);
        running_.store(false, std::memory_order_release);
        return installErr;
    }

    kotlin::dfx::profiling::CpuSamplerOnCpuThreads::ReleaseStaleWatchSlots();
    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler worker roster count=%d",
        CpuSamplerSampleThreads::WorkerCount());

    const int tidCount = CpuSamplerSampleThreads::WorkerCount();
    int threadFactor = CpuSamplerOnCpuThreads::OnlineProcessorCount();
    if (threadFactor < 1) {
        threadFactor = 1;
    }
    const ProfilingError ringErr = PrepareSampleRingForStart(threadFactor);
    if (ringErr != ProfilingError::K_OK) {
        return ringErr;
    }

    SetDiscoveryMetrics(tidCount > 0 ? tidCount : 0, tidCount > 0 ? tidCount : 0, false);
    joinTimerThread();
    signal_sender::SetExtraServiceTidFilter(extraServiceTidForSender);
    const bool tickOk = signal_sender::OpenEventFds(signal_sender::PickPoolN());
    return CompleteStartLaunch(tidCount, scope, tickOk);
#endif
}

ProfilingError CpuSampler::Stop() noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    return ProfilingError::K_NOT_SUPPORTED;
#else
    if (!running_.load(std::memory_order_acquire)) {
        return ProfilingError::K_NOT_RUNNING;
    }

    RuntimeLogInfo({logging::Tag::kRT}, "DFX CpuSampler stop enter");
    konan::consoleErrorf("DFX CpuSampler stop enter\n");
    // Workers/timer gate on IsCadenceActive(); running_ must clear before join as well (f8543e order).
    cadenceActive_.store(false, std::memory_order_release);
    running_.store(false, std::memory_order_release);
    joinTimerThread();
    konan::consoleErrorf("DFX CpuSampler stop join done\n");
    sampler_pause::CloseOpenInterval(signal_handler::MonotonicNanosAsyncSafe());
    g_samplerScopeValue.store(0, std::memory_order_release);

    signal_handler::UninstallSigprofHandler();
    LogStopStats(g_wallTimer.ActiveTypeName());
    return ProfilingError::K_OK;
#endif
}

bool CpuSampler::IsRunning() const noexcept {
    return running_.load(std::memory_order_acquire);
}

void CpuSampler::ShrinkSampleRingToDefaultFootprint() noexcept {
#if !KONAN_DFX_TIMER_BACKEND
    return;
#else
    if (running_.load(std::memory_order_acquire)) {
        return;
    }
    buffer_.ReleaseRetiredStorage();
    int threadFactor = CpuSamplerOnCpuThreads::OnlineProcessorCount();
    if (threadFactor < 1) {
        threadFactor = 1;
    }
    const size_t target = ComputeRingCapacity(K_DEFAULT_INTERVAL_US, threadFactor);
    if (buffer_.Capacity() <= target) {
        return;
    }
    (void)buffer_.EnsureCapacity(target);
    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX CpuSampler ring shrink to default footprint slots=%zu bytes=%zu",
        buffer_.Capacity(),
        RingAllocatedBytes(buffer_.Capacity()));
#endif
}

void CpuSampler::OnStwBegin() noexcept {
    // Depth only - do not RuntimeLog here. WaitForThreadsSuspension calls this under STW;
    // on OHOS RuntimeLog->HiLog has SEGV_ACCERR'd inside tryFindRetainingPaths / STW.
#if KONAN_DFX_TIMER_BACKEND
    if (!IsDfxProfilingActive()) {
        return;
    }
    sampler_pause::OnStwBegin();
#else
    (void)0;
#endif
}

void CpuSampler::OnStwWorldStopped() noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!IsDfxProfilingActive()) {
        return;
    }
    sampler_pause::OnStwWorldStopped(running_.load(std::memory_order_acquire));
#endif
}

void CpuSampler::OnStwEnd() noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!IsDfxProfilingActive()) {
        return;
    }
    sampler_pause::OnStwEnd();
#endif
}

bool CpuSampler::IsStwPaused() const noexcept {
#if KONAN_DFX_TIMER_BACKEND
    return sampler_pause::IsPaused();
#else
    return false;
#endif
}

uint64_t CpuSampler::StwDroppedCount() const noexcept {
#if KONAN_DFX_TIMER_BACKEND
    return signal_handler::StwDroppedCount();
#else
    return 0;
#endif
}

bool CpuSampler::HasPauseStream() const noexcept {
#if KONAN_DFX_TIMER_BACKEND
    return sampler_pause::HasPauseStream();
#else
    return false;
#endif
}

size_t CpuSampler::PeekPauseStream(PauseMarker* out, size_t max) const noexcept {
#if KONAN_DFX_TIMER_BACKEND
    return sampler_pause::PeekPauseStream(out, max);
#else
    (void)out;
    (void)max;
    return 0;
#endif
}

void CpuSampler::ConsumePauseStream(size_t n) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    sampler_pause::ConsumePauseStream(n);
#else
    (void)n;
#endif
}

#if KONAN_DFX_TIMER_BACKEND
uint64_t CpuSampler::DiagHandlerEnter() noexcept { return signal_handler::HandlerEnterCount(); }
uint64_t CpuSampler::DiagCpuFilterKeep() noexcept { return signal_handler::CpuFilterKeepCount(); }
uint64_t CpuSampler::DiagCpuFilterSkip() noexcept { return signal_handler::CpuFilterSkipCount(); }
uint64_t CpuSampler::DiagTimerOverruns() noexcept { return signal_handler::TimerOverrunsReportedCount(); }

int CpuSampler::OnCpuBusySetLive() const noexcept {
    return CpuSamplerOnCpuThreads::LiveCount();
}

uint64_t CpuSampler::OnCpuBusySetAvg() const noexcept {
    const uint64_t rebuilds = CpuSamplerOnCpuThreads::RebuildCount();
    if (rebuilds == 0) {
        return 0;
    }
    return CpuSamplerOnCpuThreads::SizeSum() / rebuilds;
}

int CpuSampler::OnCpuBusySetCap() const noexcept {
    return CpuSamplerOnCpuThreads::Cap();
}
#else
uint64_t CpuSampler::DiagHandlerEnter() noexcept { return 0; }
uint64_t CpuSampler::DiagCpuFilterKeep() noexcept { return 0; }
uint64_t CpuSampler::DiagCpuFilterSkip() noexcept { return 0; }
uint64_t CpuSampler::DiagTimerOverruns() noexcept { return 0; }
int CpuSampler::OnCpuBusySetLive() const noexcept { return 0; }
uint64_t CpuSampler::OnCpuBusySetAvg() const noexcept { return 0; }
int CpuSampler::OnCpuBusySetCap() const noexcept { return 0; }
#endif

} // namespace profiling
} // namespace dfx
} // namespace kotlin
