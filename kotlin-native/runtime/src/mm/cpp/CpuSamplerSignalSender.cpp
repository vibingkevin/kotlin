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

#include "CpuSamplerSignalSender.h"

#include "CpuSampler.h"
#include "CpuSamplerOnCpuThreads.h"
#include "CpuSamplerServicePriority.h"
#include "CpuSamplerSignalHandler.h"
#include "Porting.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <atomic>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <poll.h>
#include <signal.h>
#include <sys/eventfd.h>
#include <sys/syscall.h>
#include <thread>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {
namespace signal_sender {

namespace {

constexpr int kMaxSenderPoolWorkers = 8;
constexpr int kTidsPerSenderPoolWorker = 10;
constexpr int kDefaultSenderPoolWorkers = 1;

std::thread g_senderPoolThreads[kMaxSenderPoolWorkers];
std::atomic<pid_t> g_senderPoolWorkerTids[kMaxSenderPoolWorkers]{};
int g_senderTickEventFds[kMaxSenderPoolWorkers] = {-1, -1, -1, -1, -1, -1, -1, -1};
int g_senderPoolN = 0;

std::atomic<uint64_t> g_tickMerged{0};
std::atomic<uint64_t> g_tickMergedByWorker[kMaxSenderPoolWorkers]{};
std::atomic<uint64_t> g_tgkillSent{0};
std::atomic<uint64_t> g_busyFire{0};
std::atomic<uint64_t> g_sprayNsSum{0};
std::atomic<uint64_t> g_sprayNsMax{0};
std::atomic<uint64_t> g_sprayPulses{0};

ExtraServiceTidFilter g_extraServiceTid = nullptr;

int tgkillAsyncSafe(pid_t pid, pid_t tid, int sig) noexcept {
#if defined(__NR_tgkill)
    return static_cast<int>(syscall(__NR_tgkill, pid, tid, sig));
#else
    return tgkill(pid, tid, sig);
#endif
}

bool shouldSkipTargetTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return true;
    }
    const int n = g_senderPoolN;
    for (int i = 0; i < n; ++i) {
        const pid_t wt = g_senderPoolWorkerTids[i].load(std::memory_order_relaxed);
        if (wt > 0 && tid == wt) {
            return true;
        }
    }
    if (g_extraServiceTid != nullptr && g_extraServiceTid(tid)) {
        return true;
    }
    return false;
}

void signalTidsActiveShard(int worker, int poolN) noexcept {
    if (poolN < 1) {
        return;
    }
    int w = worker;
    if (w < 0) {
        w = 0;
    }

    CpuSamplerOnCpuThreads::ActiveView bs{};
    CpuSamplerOnCpuThreads::LoadActive(&bs);
    const int count = bs.count;
    if (count <= 0) {
        return;
    }

    const pid_t pid = getpid();
    const uint64_t t0 = signal_handler::MonotonicNanosAsyncSafe();
    for (int i = w; i < count; i += poolN) {
        const pid_t tid = bs.tids[i];
        if (shouldSkipTargetTid(tid)) {
            continue;
        }
        g_busyFire.fetch_add(1, std::memory_order_relaxed);
        g_tgkillSent.fetch_add(1, std::memory_order_relaxed);
        if (tgkillAsyncSafe(pid, tid, SIGPROF) != 0 && errno != ESRCH) {
        }
    }
    const uint64_t t1 = signal_handler::MonotonicNanosAsyncSafe();
    if (t1 >= t0) {
        const uint64_t dt = t1 - t0;
        g_sprayNsSum.fetch_add(dt, std::memory_order_relaxed);
        g_sprayPulses.fetch_add(1, std::memory_order_relaxed);
        uint64_t mx = g_sprayNsMax.load(std::memory_order_relaxed);
        while (dt > mx && !g_sprayNsMax.compare_exchange_weak(
            mx, dt, std::memory_order_relaxed, std::memory_order_relaxed)) {
        }
    }
}

void emitSamplePulseShard(CpuSampler* sampler, int worker, int poolN) noexcept {
    if (sampler->IsStwPaused()) {
        return;
    }
    signalTidsActiveShard(worker, poolN);
}

void emitSamplePulse(CpuSampler* sampler) noexcept {
    emitSamplePulseShard(sampler, 0, 1);
}

void senderPoolWorkerLoop(CpuSampler* sampler, int worker) noexcept {
    if (worker < 0 || worker >= kMaxSenderPoolWorkers) {
        return;
    }
    g_senderPoolWorkerTids[worker].store(static_cast<pid_t>(konan::currentThreadId()), std::memory_order_release);
    BoostCpuSamplerServicePriority("signalSender");

    constexpr int kPollTimeoutMs = 50;
    const int fd = g_senderTickEventFds[worker];
    const int poolN = g_senderPoolN > 0 ? g_senderPoolN : 1;
    // Exit on cadence shutdown (Stop clears cadence before join); must not rely on IsRunning() alone
    // (regression f8543e cleared cadence then joined while running_ was still true).
    while (sampler->IsCadenceActive()) {
        if (fd < 0) {
            break;
        }
        pollfd pfd{};
        pfd.fd = fd;
        pfd.events = POLLIN;
        const int pr = poll(&pfd, 1, kPollTimeoutMs);
        if (!sampler->IsCadenceActive()) {
            break;
        }
        if (pr < 0) {
            if (errno == EINTR) {
                continue;
            }
            break;
        }
        if (pr == 0 || (pfd.revents & POLLIN) == 0) {
            continue;
        }
        uint64_t ticks = 0;
        const ssize_t n = read(fd, &ticks, sizeof(ticks));
        if (n != static_cast<ssize_t>(sizeof(ticks)) || ticks == 0) {
            continue;
        }
        if (ticks > 1) {
            const uint64_t extra = ticks - 1;
            g_tickMerged.fetch_add(extra, std::memory_order_relaxed);
            g_tickMergedByWorker[worker].fetch_add(extra, std::memory_order_relaxed);
        }
        emitSamplePulseShard(sampler, worker, poolN);
    }
    g_senderPoolWorkerTids[worker].store(0, std::memory_order_release);
}

} // namespace

int PickPoolN() noexcept {
    (void)kTidsPerSenderPoolWorker;
    return kDefaultSenderPoolWorkers;
}

bool OpenEventFds(int n) noexcept {
    for (int i = 0; i < kMaxSenderPoolWorkers; ++i) {
        if (g_senderTickEventFds[i] >= 0) {
            close(g_senderTickEventFds[i]);
            g_senderTickEventFds[i] = -1;
        }
    }
    if (n < 1) {
        n = 1;
    }
    if (n > kMaxSenderPoolWorkers) {
        n = kMaxSenderPoolWorkers;
    }
    for (int i = 0; i < n; ++i) {
        const int fd = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
        if (fd < 0) {
            for (int j = 0; j < i; ++j) {
                close(g_senderTickEventFds[j]);
                g_senderTickEventFds[j] = -1;
            }
            g_senderPoolN = 0;
            return false;
        }
        g_senderTickEventFds[i] = fd;
    }
    g_senderPoolN = n;
    return true;
}

void StartWorkers(CpuSampler* sampler) noexcept {
    if (sampler == nullptr || g_senderPoolN <= 0) {
        return;
    }
    for (int i = 0; i < g_senderPoolN; ++i) {
        g_senderPoolThreads[i] = std::thread(senderPoolWorkerLoop, sampler, i);
    }
}

void WakeWorkers() noexcept {
    const int n = g_senderPoolN;
    uint64_t one = 1;
    for (int i = 0; i < n; ++i) {
        const int fd = g_senderTickEventFds[i];
        if (fd >= 0) {
            (void)write(fd, &one, sizeof(one));
        }
    }
}

void JoinWorkers() noexcept {
    for (int i = 0; i < kMaxSenderPoolWorkers; ++i) {
        if (g_senderTickEventFds[i] >= 0) {
            close(g_senderTickEventFds[i]);
            g_senderTickEventFds[i] = -1;
        }
    }
    for (int i = 0; i < kMaxSenderPoolWorkers; ++i) {
        if (g_senderPoolThreads[i].joinable()) {
            g_senderPoolThreads[i].join();
        }
    }
    for (int i = 0; i < kMaxSenderPoolWorkers; ++i) {
        g_senderPoolWorkerTids[i].store(0, std::memory_order_relaxed);
    }
    g_senderPoolN = 0;
}

void SetExtraServiceTidFilter(ExtraServiceTidFilter filter) noexcept {
    g_extraServiceTid = filter;
}

bool IsPoolWorkerTid(pid_t tid) noexcept {
    if (tid <= 0) {
        return false;
    }
    const int n = g_senderPoolN;
    for (int i = 0; i < n; ++i) {
        const pid_t wt = g_senderPoolWorkerTids[i].load(std::memory_order_relaxed);
        if (wt > 0 && tid == wt) {
            return true;
        }
    }
    return false;
}

void OnWallTimerTick(CpuSampler* sampler) noexcept {
    if (sampler == nullptr) {
        return;
    }
    if (g_senderPoolN > 0) {
        WakeWorkers();
    } else {
        emitSamplePulse(sampler);
    }
}

void ResetSessionCounters() noexcept {
    g_tgkillSent.store(0, std::memory_order_relaxed);
    g_tickMerged.store(0, std::memory_order_relaxed);
    g_busyFire.store(0, std::memory_order_relaxed);
    g_sprayNsSum.store(0, std::memory_order_relaxed);
    g_sprayNsMax.store(0, std::memory_order_relaxed);
    g_sprayPulses.store(0, std::memory_order_relaxed);
    for (int i = 0; i < kMaxSenderPoolWorkers; ++i) {
        g_tickMergedByWorker[i].store(0, std::memory_order_relaxed);
    }
}

int PoolN() noexcept {
    return g_senderPoolN;
}

uint64_t TgkillSentCount() noexcept {
    return g_tgkillSent.load(std::memory_order_relaxed);
}

uint64_t TickMergedCount() noexcept {
    return g_tickMerged.load(std::memory_order_relaxed);
}

uint64_t TickMergedByWorker(int worker) noexcept {
    if (worker < 0 || worker >= kMaxSenderPoolWorkers) {
        return 0;
    }
    return g_tickMergedByWorker[worker].load(std::memory_order_relaxed);
}

uint64_t BusyFireCount() noexcept {
    return g_busyFire.load(std::memory_order_relaxed);
}

uint64_t SprayNsAvg() noexcept {
    const uint64_t pulses = g_sprayPulses.load(std::memory_order_relaxed);
    if (pulses == 0) {
        return 0;
    }
    return g_sprayNsSum.load(std::memory_order_relaxed) / pulses;
}

uint64_t SprayNsMax() noexcept {
    return g_sprayNsMax.load(std::memory_order_relaxed);
}

} // namespace signal_sender
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // !KONAN_OHOS && !KONAN_ANDROID

namespace kotlin {
namespace dfx {
namespace profiling {
namespace signal_sender {

int PickPoolN() noexcept { return 0; }
bool OpenEventFds(int) noexcept { return false; }
void StartWorkers(CpuSampler*) noexcept {}
void WakeWorkers() noexcept {}
void JoinWorkers() noexcept {}
void SetExtraServiceTidFilter(ExtraServiceTidFilter) noexcept {}
bool IsPoolWorkerTid(pid_t) noexcept { return false; }
void OnWallTimerTick(CpuSampler*) noexcept {}
void ResetSessionCounters() noexcept {}
int PoolN() noexcept { return 0; }
uint64_t TgkillSentCount() noexcept { return 0; }
uint64_t TickMergedCount() noexcept { return 0; }
uint64_t TickMergedByWorker(int) noexcept { return 0; }
uint64_t BusyFireCount() noexcept { return 0; }
uint64_t SprayNsAvg() noexcept { return 0; }
uint64_t SprayNsMax() noexcept { return 0; }

} // namespace signal_sender
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
