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

#include "CpuSamplerOnCpuRebuild.h"

#include "CpuSampler.h"
#include "CpuSamplerPause.h"
#include "CpuSamplerServicePriority.h"
#include "CpuSamplerSignalHandler.h"
#include "Porting.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <atomic>
#include <thread>
#include <time.h>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {
namespace on_cpu_rebuild {

namespace {

std::thread g_rebuildThread;
std::atomic<pid_t> g_rebuildTid{0};
ServiceTidFilter g_serviceTidFilter = nullptr;

void rebuildOnce(CpuSampler* sampler) noexcept {
    PrimeBusySet(sampler, g_serviceTidFilter);
}

void rebuildLoopWorker(CpuSampler* sampler) noexcept {
    g_rebuildTid.store(static_cast<pid_t>(konan::currentThreadId()), std::memory_order_release);
    BoostCpuSamplerServicePriority("rebuild");

    rebuildOnce(sampler);

    while (sampler->IsCadenceActive()) {
        const uint64_t deadline = signal_handler::MonotonicNanosAsyncSafe() + CpuSamplerOnCpuThreads::RebuildWallNs();
        while (sampler->IsCadenceActive()) {
            const uint64_t nowNs = signal_handler::MonotonicNanosAsyncSafe();
            if (nowNs >= deadline) {
                break;
            }
            uint64_t rem = deadline - nowNs;
            if (rem > 10000000ull) {
                rem = 10000000ull;
            }
            timespec ts{};
            ts.tv_sec = static_cast<time_t>(rem / 1000000000ull);
            ts.tv_nsec = static_cast<long>(rem % 1000000000ull);
            (void)nanosleep(&ts, nullptr);
        }
        if (!sampler->IsCadenceActive()) {
            break;
        }
        if (sampler->IsStwPaused()) {
            continue;
        }
        rebuildOnce(sampler);
    }
    g_rebuildTid.store(0, std::memory_order_release);
}

} // namespace

void PrimeBusySet(CpuSampler* sampler, ServiceTidFilter isServiceTid) noexcept {
    if (sampler == nullptr || isServiceTid == nullptr) {
        return;
    }
    CpuSamplerOnCpuThreads::RebuildAllKotlinWorkers(isServiceTid, sampler->IntervalUs());
}

void StartWorker(CpuSampler* sampler, ServiceTidFilter isServiceTid) {
    if (sampler == nullptr || isServiceTid == nullptr) {
        return;
    }
    g_serviceTidFilter = isServiceTid;
    g_rebuildThread = std::thread(rebuildLoopWorker, sampler);
}

void JoinWorker() noexcept {
    if (g_rebuildThread.joinable()) {
        g_rebuildThread.join();
    }
    g_rebuildTid.store(0, std::memory_order_relaxed);
    g_serviceTidFilter = nullptr;
}

bool IsWorkerTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    const pid_t rebuildTid = g_rebuildTid.load(std::memory_order_relaxed);
    return rebuildTid > 0 && tid == rebuildTid;
}

pid_t WorkerTid() noexcept {
    return g_rebuildTid.load(std::memory_order_relaxed);
}

} // namespace on_cpu_rebuild
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else

namespace kotlin {
namespace dfx {
namespace profiling {
namespace on_cpu_rebuild {

void PrimeBusySet(CpuSampler*, ServiceTidFilter) noexcept {}
void StartWorker(CpuSampler*, ServiceTidFilter) {}
void JoinWorker() noexcept {}
bool IsWorkerTid(pid_t) noexcept {
    return false;
}
pid_t WorkerTid() noexcept {
    return 0;
}

} // namespace on_cpu_rebuild
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
