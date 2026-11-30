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

#include "CpuSamplerSignalHandler.h"

#include "AsyncSafeFpUnwind.h"
#include "CpuSampler.h"
#include "CpuSamplerOnCpuThreads.h"
#include "Logging.hpp"
#include "Porting.h"
#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <cerrno>
#include <csignal>
#include <ctime>

#include <signal.h>
#include <time.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

std::atomic<uint64_t> g_handlerEnter{0};
std::atomic<uint64_t> g_cpuFilterKeep{0};
std::atomic<uint64_t> g_cpuFilterSkip{0};
std::atomic<uint64_t> g_stwDropped{0};
std::atomic<uint64_t> g_timerOverrunsReported{0};
std::atomic<uint64_t> g_timerOverrunsCaught{0};

/** CON-07: K/N clang frontend may not know the final target; verify at handler install (non-signal). */
bool signalPathAtomicsLockFree() noexcept {
    alignas(uint64_t) unsigned char u64[sizeof(uint64_t)] = {};
    alignas(int) unsigned char i32[sizeof(int)] = {};
    alignas(bool) unsigned char flag[sizeof(bool)] = {};
    return __atomic_is_lock_free(sizeof(uint64_t), u64) != 0 && __atomic_is_lock_free(sizeof(int), i32) != 0
        && __atomic_is_lock_free(sizeof(bool), flag) != 0;
}

struct sigaction g_previousAction {};
bool g_handlerInstalled = false;

/** CON-07: clock_gettime and libc helpers may touch errno; restore before returning to guest code. */
void sampleSignalHandler(int /*signo*/, siginfo_t* info, void* ucontext) {
    const int savedErrno = errno;
    int overrun = 0;
    if (info != nullptr && info->si_code == SI_TIMER) {
        overrun = info->si_overrun;
        if (overrun < 0) {
            overrun = 0;
        }
    }
    CpuSampler::Instance().OnSignal(0, ucontext, overrun);
    errno = savedErrno;
}

} // namespace

ProfilingError signal_handler::InstallSigprofHandler() noexcept {
    if (!signalPathAtomicsLockFree()) {
        RuntimeLogWarning({kotlin::logging::Tag::kRT}, "DFX SIGPROF: signal-path atomics are not lock-free");
        return ProfilingError::K_NOT_SUPPORTED;
    }
    struct sigaction sa {};
    sa.sa_sigaction = &sampleSignalHandler;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = SA_RESTART | SA_SIGINFO;

    if (sigaction(SIGPROF, &sa, &g_previousAction) != 0) {
        RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX sigaction(SIGPROF) failed errno=%d (%s)",
        errno,
        std::strerror(errno));
        konan::consoleErrorf("DFX CpuSampler start failed: sigaction errno=%d\n", errno);
        return ProfilingError::K_NOT_SUPPORTED;
    }
    g_handlerInstalled = true;
    RuntimeLogInfo({kotlin::logging::Tag::kRT}, "DFX SIGPROF handler installed");
    return ProfilingError::K_OK;
}

void signal_handler::UninstallSigprofHandler() noexcept {
    if (!g_handlerInstalled) {
        return;
    }
    if (sigaction(SIGPROF, &g_previousAction, nullptr) != 0) {
        RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX restore SIGPROF handler failed errno=%d",
        errno);
    }
    g_handlerInstalled = false;
}

uint64_t signal_handler::MonotonicNanosAsyncSafe() noexcept {
    timespec ts{};
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return static_cast<uint64_t>(ts.tv_sec) * 1000000000ull + static_cast<uint64_t>(ts.tv_nsec);
}

void signal_handler::ResetHandlerCounters() noexcept {
    g_handlerEnter.store(0, std::memory_order_relaxed);
    g_cpuFilterKeep.store(0, std::memory_order_relaxed);
    g_cpuFilterSkip.store(0, std::memory_order_relaxed);
    g_stwDropped.store(0, std::memory_order_relaxed);
    g_timerOverrunsReported.store(0, std::memory_order_relaxed);
    g_timerOverrunsCaught.store(0, std::memory_order_relaxed);
}

uint64_t signal_handler::HandlerEnterCount() noexcept {
    return g_handlerEnter.load(std::memory_order_relaxed);
}

uint64_t signal_handler::CpuFilterKeepCount() noexcept {
    return g_cpuFilterKeep.load(std::memory_order_relaxed);
}

uint64_t signal_handler::CpuFilterSkipCount() noexcept {
    return g_cpuFilterSkip.load(std::memory_order_relaxed);
}

uint64_t signal_handler::TimerOverrunsReportedCount() noexcept {
    return g_timerOverrunsReported.load(std::memory_order_relaxed);
}

uint64_t signal_handler::TimerOverrunsCaughtCount() noexcept {
    return g_timerOverrunsCaught.load(std::memory_order_relaxed);
}

uint64_t signal_handler::StwDroppedCount() noexcept {
    return g_stwDropped.load(std::memory_order_relaxed);
}

namespace {

void NoteHandlerCpuCost(pid_t selfTid, uint64_t handlerMonoEnter) noexcept {
    const uint64_t mLeave = signal_handler::MonotonicNanosAsyncSafe();
    if (mLeave > handlerMonoEnter) {
        CpuSamplerOnCpuThreads::NoteHandlerCpuCost(selfTid, mLeave - handlerMonoEnter);
    }
}

bool captureUnwindSample(CpuSampler& sampler, void* ucontext, RawSample* outCopy) noexcept {
    if (!sampler.IsRunning()) {
        return false;
    }
    size_t pos = 0;
    RawSample* slot = sampler.Buffer().ClaimSlot(&pos);
    if (slot == nullptr) {
        return false;
    }
    if (!sampler.IsRunning()) {
        return false;
    }
    slot->timestampNs = signal_handler::MonotonicNanosAsyncSafe();
    slot->threadId = konan::currentThreadId();
    const UnwindResult unwind = AsyncSafeUnwindFromUcontext(
        ucontext, slot->pcs, static_cast<uint16_t>(K_MAX_STACK_DEPTH));
    slot->depth = unwind.depth;
    slot->flags = unwind.flags;
    if (!sampler.IsRunning()) {
        return false;
    }
    sampler.Buffer().CommitSlot(pos);
    if (outCopy != nullptr) {
        *outCopy = *slot;
    }
    return true;
}

void replayOverrunSamples(CpuSampler& sampler, const RawSample& proto, int overrun) noexcept {
    int extra = overrun;
    if (extra > K_MAX_OVERRUN_CATCHUP) {
        extra = K_MAX_OVERRUN_CATCHUP;
    }
    for (int i = 0; i < extra; ++i) {
        if (!sampler.IsRunning()) {
            break;
        }
        size_t pos = 0;
        RawSample* slot = sampler.Buffer().ClaimSlot(&pos);
        if (slot == nullptr) {
            break;
        }
        slot->timestampNs = signal_handler::MonotonicNanosAsyncSafe();
        slot->threadId = proto.threadId;
        slot->depth = proto.depth;
        slot->flags = proto.flags;
        for (uint16_t d = 0; d < proto.depth; ++d) {
            slot->pcs[d] = proto.pcs[d];
        }
        if (!sampler.IsRunning()) {
            break;
        }
        sampler.Buffer().CommitSlot(pos);
        g_timerOverrunsCaught.fetch_add(1, std::memory_order_relaxed);
    }
}

} // namespace

void CpuSampler::OnSignal(int /*signo*/, void* ucontext, int overrun) noexcept {
    if (!running_.load(std::memory_order_acquire)) {
        return;
    }
    g_handlerEnter.fetch_add(1, std::memory_order_relaxed);
    const pid_t selfTid = static_cast<pid_t>(konan::currentThreadId());
    const uint64_t handlerMonoEnter = signal_handler::MonotonicNanosAsyncSafe();

    if (IsStwPaused()) {
        g_stwDropped.fetch_add(1, std::memory_order_relaxed);
        NoteHandlerCpuCost(selfTid, handlerMonoEnter);
        return;
    }

    if (overrun > 0) {
        g_timerOverrunsReported.fetch_add(static_cast<uint64_t>(overrun), std::memory_order_relaxed);
    }

    const int scope = g_samplerScopeValue.load(std::memory_order_acquire);
    if (scope == static_cast<int>(ThreadScope::K_ALL_KOTLIN_WORKERS) &&
        !CpuSamplerOnCpuThreads::Contains(selfTid)) {
        g_cpuFilterSkip.fetch_add(1, std::memory_order_relaxed);
        NoteHandlerCpuCost(selfTid, handlerMonoEnter);
        return;
    }
    g_cpuFilterKeep.fetch_add(1, std::memory_order_relaxed);

    RawSample primary{};
    if (!captureUnwindSample(*this, ucontext, &primary)) {
        NoteHandlerCpuCost(selfTid, handlerMonoEnter);
        return;
    }
    replayOverrunSamples(*this, primary, overrun);
    NoteHandlerCpuCost(selfTid, handlerMonoEnter);
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // !KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {

std::atomic<int> g_samplerScopeValue{0};

ProfilingError signal_handler::InstallSigprofHandler() noexcept {
    return ProfilingError::K_NOT_SUPPORTED;
}
void signal_handler::UninstallSigprofHandler() noexcept {}
uint64_t signal_handler::MonotonicNanosAsyncSafe() noexcept {
    return 0;
}
void signal_handler::ResetHandlerCounters() noexcept {}
uint64_t signal_handler::HandlerEnterCount() noexcept {
    return 0;
}
uint64_t signal_handler::CpuFilterKeepCount() noexcept {
    return 0;
}
uint64_t signal_handler::CpuFilterSkipCount() noexcept {
    return 0;
}
uint64_t signal_handler::TimerOverrunsReportedCount() noexcept {
    return 0;
}
uint64_t signal_handler::TimerOverrunsCaughtCount() noexcept {
    return 0;
}
uint64_t signal_handler::StwDroppedCount() noexcept {
    return 0;
}

void CpuSampler::OnSignal(int, void*, int) noexcept {}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
