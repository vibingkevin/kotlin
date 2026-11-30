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

#include "CpuSamplerSampleThreads.h"

#include <atomic>
#include <mutex>

#include "Logging.hpp"
#include "ProfilingTypes.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

constexpr int K_MAX_TARGETS = K_MAX_SAMPLE_TARGETS;

std::mutex g_workerListMu;
pid_t g_workerList[K_MAX_TARGETS] = {};
int g_workerListCount = 0;
std::atomic<int> g_workerCount{0};

void storeWorkerCountLocked() noexcept {
    g_workerCount.store(g_workerListCount, std::memory_order_release);
}

bool workerListContainsLocked(pid_t tid) noexcept {
    for (int i = 0; i < g_workerListCount; ++i) {
        if (g_workerList[i] == tid) {
            return true;
        }
    }
    return false;
}

void workerListAddLocked(pid_t tid) noexcept {
    if (tid <= 0 || workerListContainsLocked(tid)) {
        return;
    }
    if (g_workerListCount >= K_MAX_TARGETS) {
        RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX worker roster full cap=%d drop tid=%d",
        K_MAX_TARGETS,
        static_cast<int>(tid));
        return;
    }
    g_workerList[g_workerListCount++] = tid;
    storeWorkerCountLocked();
}

void workerListRemoveLocked(pid_t tid) noexcept {
    for (int i = 0; i < g_workerListCount; ++i) {
        if (g_workerList[i] == tid) {
            g_workerList[i] = g_workerList[g_workerListCount - 1];
            --g_workerListCount;
            storeWorkerCountLocked();
            return;
        }
    }
}

} // namespace

int CpuSamplerSampleThreads::WorkerCount() noexcept {
    return g_workerCount.load(std::memory_order_acquire);
}

void CpuSamplerSampleThreads::NotifyWorkerRegistered(pid_t tid, size_t nativeStackBytes) noexcept {
    if (tid <= 0) {
        return;
    }
    {
        std::lock_guard<std::mutex> lock(g_workerListMu);
        workerListAddLocked(tid);
    }
    if (nativeStackBytes > 0) {
        RuntimeLogInfo(
        {kotlin::logging::Tag::kRT},
        "DFX worker Register tid=%d nativeStackBytes=%zu",
        static_cast<int>(tid),
        nativeStackBytes);
    }
}

void CpuSamplerSampleThreads::NotifyWorkerUnregistered(pid_t tid) noexcept {
    if (tid <= 0) {
        return;
    }
    std::lock_guard<std::mutex> lock(g_workerListMu);
    workerListRemoveLocked(tid);
}

void CpuSamplerSampleThreads::CopyWorkerList(pid_t* out, int* outCount) noexcept {
    if (out == nullptr || outCount == nullptr) {
        return;
    }
    std::lock_guard<std::mutex> lock(g_workerListMu);
    const int n = g_workerListCount > K_MAX_TARGETS ? K_MAX_TARGETS : g_workerListCount;
    for (int i = 0; i < n; ++i) {
        out[i] = g_workerList[i];
    }
    *outCount = n;
}

bool CpuSamplerSampleThreads::WorkerListContains(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    std::lock_guard<std::mutex> lock(g_workerListMu);
    return workerListContainsLocked(tid);
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // !KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {

int CpuSamplerSampleThreads::WorkerCount() noexcept {
    return 0;
}
void CpuSamplerSampleThreads::NotifyWorkerRegistered(pid_t, size_t) noexcept {}
void CpuSamplerSampleThreads::NotifyWorkerUnregistered(pid_t) noexcept {}
void CpuSamplerSampleThreads::CopyWorkerList(pid_t*, int*) noexcept {}
bool CpuSamplerSampleThreads::WorkerListContains(pid_t) noexcept {
    return false;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
