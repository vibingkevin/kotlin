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

#include "CpuSamplerOnCpuThreads.h"

#include <atomic>
#include <cerrno>
#include <cstring>
#include <ctime>

#include "CpuSamplerSampleThreads.h"
#include "Logging.hpp"
#include "Porting.h"
#include "ProfilingTypes.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

#ifndef CPUCLOCK_SCHED
// Some platform libcs omit these; values match Linux uapi clockid encoding.
constexpr int kCpuClockSchedFlag = 2;
#else
constexpr int kCpuClockSchedFlag = CPUCLOCK_SCHED;
#endif
#ifndef CPUCLOCK_PERTHREAD_MASK
constexpr int kCpuClockPerThreadMask = 4;
#else
constexpr int kCpuClockPerThreadMask = CPUCLOCK_PERTHREAD_MASK;
#endif
constexpr int kCpuClockTidEncodeShift = 3;

constexpr int K_MAX_TARGETS = K_MAX_SAMPLE_TARGETS;
constexpr int kBusySetCapMax = CpuSamplerOnCpuThreads::K_ACTIVE_SET_CAP_MAX;
constexpr uint64_t kJoinFloorMinNs = 5'000;

struct BusySet {
    pid_t tids[kBusySetCapMax] = {};
    int count = 0;
};

/** Ping-pong busy sets: publisher writes inactive buffer then flips g_busyActive. */
constexpr int kBusySetBufferCount = 2;
constexpr int kBusySetActiveIndexMask = kBusySetBufferCount - 1;

BusySet g_busySets[kBusySetBufferCount] = {};
std::atomic<int> g_busyActive{0};
std::atomic<uint32_t> g_busyEpoch{0};

std::atomic<pid_t> g_watchTid[K_MAX_TARGETS]{};
std::atomic<uint64_t> g_watchCpuNs[K_MAX_TARGETS]{};
std::atomic<uint64_t> g_handlerCpuNs[K_MAX_TARGETS]{};

std::atomic<uint64_t> g_busyRebuilds{0};
std::atomic<int> g_busyRebuildPeriodTicks{8};
std::atomic<int> g_busySetLive{0};
std::atomic<uint64_t> g_busySetSizeSum{0};

clockid_t makeThreadCpuClockId(pid_t tid) noexcept {
    const int cpuClockBits = kCpuClockSchedFlag | kCpuClockPerThreadMask;
    return static_cast<clockid_t>(
            ((~static_cast<clockid_t>(tid)) << kCpuClockTidEncodeShift) | static_cast<unsigned>(cpuClockBits));
}

uint64_t threadCpuNanosTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return 0;
    }
    timespec ts{};
    if (clock_gettime(makeThreadCpuClockId(tid), &ts) != 0) {
        return 0;
    }
    return static_cast<uint64_t>(ts.tv_sec) * 1000000000ull + static_cast<uint64_t>(ts.tv_nsec);
}

int cpuWatchSlot(pid_t tid) noexcept {
    int empty = -1;
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        const pid_t v = g_watchTid[i].load(std::memory_order_relaxed);
        if (v == tid) {
            return i;
        }
        if (v == 0 && empty < 0) {
            empty = i;
        }
    }
    if (empty < 0) {
        return -1;
    }
    pid_t expected = 0;
    if (g_watchTid[empty].compare_exchange_strong(
        expected, tid, std::memory_order_relaxed, std::memory_order_relaxed)) {
        g_watchCpuNs[empty].store(0, std::memory_order_relaxed);
        g_handlerCpuNs[empty].store(0, std::memory_order_relaxed);
        return empty;
    }
    if (g_watchTid[empty].load(std::memory_order_relaxed) == tid) {
        return empty;
    }
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        if (g_watchTid[i].load(std::memory_order_relaxed) == tid) {
            return i;
        }
    }
    return -1;
}

struct BusyCandidate {
    pid_t tid;
    uint64_t delta;
};

int collectBusyCandidates(
    const pid_t* tids,
    int count,
    CpuSamplerOnCpuThreads::ServiceTidFilter isServiceTid,
    uint64_t joinFloorNs,
    BusyCandidate* out,
    int outCap) noexcept {
    int candN = 0;
    for (int i = 0; i < count; ++i) {
        const pid_t tid = tids[i];
        if (tid <= 0 || (isServiceTid != nullptr && isServiceTid(tid))) {
            continue;
        }
        const uint64_t now = threadCpuNanosTid(tid);
        if (now == 0) {
            continue;
        }
        const int slot = cpuWatchSlot(tid);
        if (slot < 0) {
            continue;
        }
        const uint64_t prev = g_watchCpuNs[slot].exchange(now, std::memory_order_relaxed);
        const uint64_t handlerCost = g_handlerCpuNs[slot].exchange(0, std::memory_order_relaxed);
        if (prev == 0 || now < prev) {
            continue;
        }
        const uint64_t raw = now - prev;
        const uint64_t adj = raw > handlerCost ? raw - handlerCost : 0;
        if (adj < joinFloorNs) {
            continue;
        }
        if (candN < outCap) {
            out[candN++] = BusyCandidate{tid, adj};
        }
    }
    return candN;
}

void sortBusyCandidatesDescending(BusyCandidate* cands, int candN) noexcept {
    for (int i = 1; i < candN; ++i) {
        BusyCandidate key = cands[i];
        int j = i - 1;
        while (j >= 0 && cands[j].delta < key.delta) {
            cands[j + 1] = cands[j];
            --j;
        }
        cands[j + 1] = key;
    }
}

void publishBusySet(const BusyCandidate* cands, int candN, int cap, int intervalUs) noexcept {
    const int cur = g_busyActive.load(std::memory_order_relaxed);
    const int next = (cur + 1) & kBusySetActiveIndexMask;
    BusySet& out = g_busySets[next];
    const int n = candN < cap ? candN : cap;
    for (int i = 0; i < n; ++i) {
        out.tids[i] = cands[i].tid;
    }
    out.count = n;
    std::atomic_thread_fence(std::memory_order_release);
    g_busyActive.store(next, std::memory_order_release);
    g_busyEpoch.fetch_add(1, std::memory_order_release);
    g_busySetLive.store(n, std::memory_order_relaxed);
    g_busySetSizeSum.fetch_add(static_cast<uint64_t>(n), std::memory_order_relaxed);
    g_busyRebuilds.fetch_add(1, std::memory_order_relaxed);
    (void)CpuSamplerOnCpuThreads::RebuildPeriodTicksForInterval(intervalUs);
    // Return value ignored: period clamp is advisory for rebuild thread pacing.
}

void rebuildBusySetFromTids(
    const pid_t* tids,
    int count,
    CpuSamplerOnCpuThreads::ServiceTidFilter isServiceTid,
    int intervalUs) noexcept {
    const int cap = CpuSamplerOnCpuThreads::Cap();
    BusyCandidate cands[K_MAX_TARGETS];
    const int candN =
        collectBusyCandidates(tids, count, isServiceTid, kJoinFloorMinNs, cands, K_MAX_TARGETS);
    sortBusyCandidatesDescending(cands, candN);
    publishBusySet(cands, candN, cap, intervalUs);
}

} // namespace

int CpuSamplerOnCpuThreads::OnlineProcessorCount() noexcept {
    long n = sysconf(_SC_NPROCESSORS_ONLN);
    if (n < 1) {
        n = 1;
    }
    if (n > K_MAX_SEND_SIGNAL_PER_TICK) {
        n = K_MAX_SEND_SIGNAL_PER_TICK;
    }
    return static_cast<int>(n);
}

void CpuSamplerOnCpuThreads::ResetSession() noexcept {
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        g_watchTid[i].store(0, std::memory_order_relaxed);
        g_watchCpuNs[i].store(0, std::memory_order_relaxed);
        g_handlerCpuNs[i].store(0, std::memory_order_relaxed);
    }
    for (int b = 0; b < kBusySetBufferCount; ++b) {
        g_busySets[b] = {};
    }
    g_busyActive.store(0, std::memory_order_relaxed);
    g_busyEpoch.store(0, std::memory_order_relaxed);
    g_busySetLive.store(0, std::memory_order_relaxed);
    g_busyRebuildPeriodTicks.store(1, std::memory_order_relaxed);
    g_busyRebuilds.store(0, std::memory_order_relaxed);
    g_busySetSizeSum.store(0, std::memory_order_relaxed);
}

void CpuSamplerOnCpuThreads::ReleaseStaleWatchSlots() noexcept {
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        const pid_t tid = g_watchTid[i].load(std::memory_order_relaxed);
        if (tid <= 0) {
            continue;
        }
        if (!CpuSamplerSampleThreads::WorkerListContains(tid)) {
            g_watchTid[i].store(0, std::memory_order_relaxed);
            g_watchCpuNs[i].store(0, std::memory_order_relaxed);
            g_handlerCpuNs[i].store(0, std::memory_order_relaxed);
        }
    }
}

void CpuSamplerOnCpuThreads::ClearWatchSlotForTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return;
    }
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        if (g_watchTid[i].load(std::memory_order_relaxed) == tid) {
            g_watchTid[i].store(0, std::memory_order_relaxed);
            g_watchCpuNs[i].store(0, std::memory_order_relaxed);
            g_handlerCpuNs[i].store(0, std::memory_order_relaxed);
        }
    }
}

void CpuSamplerOnCpuThreads::NoteHandlerCpuCost(pid_t tid, uint64_t deltaNs) noexcept {
    if (tid <= 0 || deltaNs == 0) {
        return;
    }
    for (int i = 0; i < K_MAX_TARGETS; ++i) {
        if (g_watchTid[i].load(std::memory_order_relaxed) == tid) {
            g_handlerCpuNs[i].fetch_add(deltaNs, std::memory_order_relaxed);
            return;
        }
    }
}

bool CpuSamplerOnCpuThreads::Contains(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    for (int r = 0; r < kBusySetBufferCount; ++r) {
        const uint32_t e = g_busyEpoch.load(std::memory_order_acquire);
        const BusySet& bs = g_busySets[g_busyActive.load(std::memory_order_acquire) & kBusySetActiveIndexMask];
        int n = bs.count;
        if (n > kBusySetCapMax) {
            n = kBusySetCapMax;
        } else if (n < 0) {
            n = 0;
        }
        for (int i = 0; i < n; ++i) {
            if (bs.tids[i] == tid) {
                if (g_busyEpoch.load(std::memory_order_acquire) == e) {
                    return true;
                }
                break;
            }
        }
        if (g_busyEpoch.load(std::memory_order_acquire) == e) {
            return false;
        }
    }
    return false;
}

int CpuSamplerOnCpuThreads::Cap() noexcept {
    return OnlineProcessorCount();
}

uint64_t CpuSamplerOnCpuThreads::RebuildWallNs() noexcept {
    return K_REBUILD_WALL_NS;
}

int CpuSamplerOnCpuThreads::RebuildPeriodTicksForInterval(int intervalUs) noexcept {
    uint64_t intervalNs = static_cast<uint64_t>(intervalUs) * 1000ull;
    if (intervalUs <= 0) {
        intervalNs = 1;
    }
    if (intervalNs < 1) {
        intervalNs = 1;
    }
    const uint64_t wallNs = K_REBUILD_WALL_NS;
    int ticks = static_cast<int>((wallNs + intervalNs - 1) / intervalNs);
    if (ticks < 1) {
        ticks = 1;
    }
    if (ticks > K_MAX_REBUILD_PERIOD_TICKS) {
        ticks = K_MAX_REBUILD_PERIOD_TICKS;
    }
    g_busyRebuildPeriodTicks.store(ticks, std::memory_order_relaxed);
    return ticks;
}

void CpuSamplerOnCpuThreads::RebuildAllKotlinWorkers(ServiceTidFilter isServiceTid, int intervalUs) noexcept {
    pid_t local[K_MAX_TARGETS];
    int count = 0;
    CpuSamplerSampleThreads::CopyWorkerList(local, &count);
    rebuildBusySetFromTids(local, count, isServiceTid, intervalUs);
    ReleaseStaleWatchSlots();
}

void CpuSamplerOnCpuThreads::LoadActive(ActiveView* out) noexcept {
    if (out == nullptr) {
        return;
    }
    for (int r = 0; r < kBusySetBufferCount; ++r) {
        const uint32_t e = g_busyEpoch.load(std::memory_order_acquire);
        const BusySet& bs = g_busySets[g_busyActive.load(std::memory_order_acquire) & kBusySetActiveIndexMask];
        int n = bs.count;
        if (n > kBusySetCapMax) {
            n = kBusySetCapMax;
        } else if (n < 0) {
            n = 0;
        }
        out->count = n;
        for (int i = 0; i < n; ++i) {
            out->tids[i] = bs.tids[i];
        }
        if (g_busyEpoch.load(std::memory_order_acquire) == e) {
            return;
        }
    }
    out->count = 0;
}

int CpuSamplerOnCpuThreads::LiveCount() noexcept {
    return g_busySetLive.load(std::memory_order_relaxed);
}

uint64_t CpuSamplerOnCpuThreads::SizeSum() noexcept {
    return g_busySetSizeSum.load(std::memory_order_relaxed);
}

uint64_t CpuSamplerOnCpuThreads::RebuildCount() noexcept {
    return g_busyRebuilds.load(std::memory_order_relaxed);
}

int CpuSamplerOnCpuThreads::LastRebuildPeriodTicks() noexcept {
    return g_busyRebuildPeriodTicks.load(std::memory_order_relaxed);
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // !KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {

int CpuSamplerOnCpuThreads::OnlineProcessorCount() noexcept {
    return 1;
}
void CpuSamplerOnCpuThreads::ResetSession() noexcept {}
void CpuSamplerOnCpuThreads::ReleaseStaleWatchSlots() noexcept {}
void CpuSamplerOnCpuThreads::ClearWatchSlotForTid(pid_t) noexcept {}
void CpuSamplerOnCpuThreads::NoteHandlerCpuCost(pid_t, uint64_t) noexcept {}
bool CpuSamplerOnCpuThreads::Contains(pid_t) noexcept {
    return false;
}
int CpuSamplerOnCpuThreads::Cap() noexcept {
    return 1;
}
uint64_t CpuSamplerOnCpuThreads::RebuildWallNs() noexcept {
    return 0;
}
int CpuSamplerOnCpuThreads::RebuildPeriodTicksForInterval(int) noexcept {
    return 0;
}
void CpuSamplerOnCpuThreads::RebuildAllKotlinWorkers(ServiceTidFilter, int) noexcept {}
void CpuSamplerOnCpuThreads::LoadActive(ActiveView* out) noexcept {
    if (out != nullptr) {
        out->count = 0;
    }
}
int CpuSamplerOnCpuThreads::LiveCount() noexcept {
    return 0;
}
uint64_t CpuSamplerOnCpuThreads::SizeSum() noexcept {
    return 0;
}
uint64_t CpuSamplerOnCpuThreads::RebuildCount() noexcept {
    return 0;
}
int CpuSamplerOnCpuThreads::LastRebuildPeriodTicks() noexcept {
    return 0;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
