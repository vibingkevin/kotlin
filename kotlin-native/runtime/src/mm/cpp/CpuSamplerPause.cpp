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

#include "CpuSamplerPause.h"

#include "CpuSamplerSignalHandler.h"

#include <atomic>

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {
namespace sampler_pause {

namespace {

constexpr int kPauseStreamCap = 256;

PauseMarker g_pauseStream[kPauseStreamCap]{};
std::atomic<uint32_t> g_pauseW{0};
std::atomic<uint32_t> g_pauseR{0};
std::atomic<uint64_t> g_pauseDropped{0};
std::atomic<uint64_t> g_stwOpenStartNs{0};
std::atomic<int> g_stwPauseDepth{0};

void pushCompleted(uint64_t startNs, uint64_t endNs) noexcept {
    if (startNs == 0 || endNs < startNs) {
        return;
    }
    PauseMarker m{};
    m.startNs = startNs;
    m.endNs = endNs;
    m.reason = K_PAUSE_REASON_GC_STW;
    m.flags = 0;
    const uint32_t r = g_pauseR.load(std::memory_order_acquire);
    const uint32_t w = g_pauseW.load(std::memory_order_relaxed);
    if (w - r >= static_cast<uint32_t>(kPauseStreamCap)) {
        g_pauseDropped.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    g_pauseStream[w % static_cast<uint32_t>(kPauseStreamCap)] = m;
    g_pauseW.store(w + 1, std::memory_order_release);
}

} // namespace

/** Clears pause markers for a new profiling session; does not alter in-flight GC/kdump STW state. */
void Reset() noexcept {
    g_pauseW.store(0, std::memory_order_relaxed);
    g_pauseR.store(0, std::memory_order_relaxed);
    g_pauseDropped.store(0, std::memory_order_relaxed);
}

void OnStwBegin() noexcept {
    g_stwPauseDepth.fetch_add(1, std::memory_order_acq_rel);
}

void OnStwWorldStopped(bool samplerRunning) noexcept {
    if (g_stwPauseDepth.load(std::memory_order_acquire) <= 0) {
        return;
    }
    if (!samplerRunning) {
        return;
    }
    uint64_t expected = 0;
    const uint64_t now = signal_handler::MonotonicNanosAsyncSafe();
    (void)g_stwOpenStartNs.compare_exchange_strong(
        expected, now, std::memory_order_acq_rel, std::memory_order_relaxed);
}

void OnStwEnd() noexcept {
    int prev = g_stwPauseDepth.load(std::memory_order_relaxed);
    while (prev > 0) {
        if (g_stwPauseDepth.compare_exchange_weak(prev, prev - 1, std::memory_order_acq_rel)) {
            if (prev == 1) {
                CloseOpenInterval(signal_handler::MonotonicNanosAsyncSafe());
            }
            return;
        }
    }
}

void CloseOpenInterval(uint64_t endNs) noexcept {
    const uint64_t start = g_stwOpenStartNs.exchange(0, std::memory_order_acq_rel);
    if (start != 0) {
        pushCompleted(start, endNs != 0 ? endNs : start);
    }
}

bool IsPaused() noexcept {
    return g_stwPauseDepth.load(std::memory_order_acquire) > 0;
}

bool HasPauseStream() noexcept {
    const uint32_t r = g_pauseR.load(std::memory_order_acquire);
    const uint32_t w = g_pauseW.load(std::memory_order_acquire);
    return w > r;
}

size_t PeekPauseStream(PauseMarker* out, size_t max) noexcept {
    if (out == nullptr || max == 0) {
        return 0;
    }
    const uint32_t r = g_pauseR.load(std::memory_order_acquire);
    const uint32_t w = g_pauseW.load(std::memory_order_acquire);
    size_t n = 0;
    for (uint32_t i = r; i != w && n < max; ++i) {
        out[n++] = g_pauseStream[i % static_cast<uint32_t>(kPauseStreamCap)];
    }
    return n;
}

void ConsumePauseStream(size_t n) noexcept {
    if (n == 0) {
        return;
    }
    const uint32_t r = g_pauseR.load(std::memory_order_relaxed);
    const uint32_t w = g_pauseW.load(std::memory_order_acquire);
    const uint32_t avail = w - r;
    const uint32_t take = n < avail ? static_cast<uint32_t>(n) : avail;
    g_pauseR.store(r + take, std::memory_order_release);
}

uint64_t PauseDroppedCount() noexcept {
    return g_pauseDropped.load(std::memory_order_relaxed);
}

} // namespace sampler_pause
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else

namespace kotlin {
namespace dfx {
namespace profiling {
namespace sampler_pause {

void Reset() noexcept {}
void OnStwBegin() noexcept {}
void OnStwWorldStopped(bool) noexcept {}
void OnStwEnd() noexcept {}
void CloseOpenInterval(uint64_t) noexcept {}
bool IsPaused() noexcept {
    return false;
}
bool HasPauseStream() noexcept {
    return false;
}
size_t PeekPauseStream(PauseMarker*, size_t) noexcept {
    return 0;
}
void ConsumePauseStream(size_t) noexcept {}
uint64_t PauseDroppedCount() noexcept {
    return 0;
}

} // namespace sampler_pause
} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
