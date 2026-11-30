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

#include "CpuSamplerTimer.h"

#include "CpuSamplerServicePriority.h"
#include "CpuSamplerTimerFactory.h"
#include "Porting.h"

#include <memory>
#include <thread>

#include "ProfilingPlatform.h"

namespace kotlin {
namespace dfx {
namespace profiling {

struct CpuSamplerTimer::Impl {
    std::thread thread;
    int intervalUs = 0;
    CpuSamplerTimerIsRunningFn isRunningFn = nullptr;
    void* isRunningCtx = nullptr;
    CpuSamplerTimerTickFn onTick = nullptr;
    void* onTickCtx = nullptr;
};

CpuSamplerTimer::CpuSamplerTimer() noexcept : impl_(std::make_unique<Impl>()) {}

CpuSamplerTimer::~CpuSamplerTimer() {
    Join();
}

void CpuSamplerTimer::ResetCounters() noexcept {
    type_.store(CpuSamplerTimerType::K_NONE, std::memory_order_relaxed);
    wakes_.store(0, std::memory_order_relaxed);
    skipped_.store(0, std::memory_order_relaxed);
    timerTid_.store(0, std::memory_order_relaxed);
}

int CpuSamplerTimer::WallIntervalUs() const noexcept {
    return impl_ ? impl_->intervalUs : 0;
}

bool CpuSamplerTimer::PollSamplerRunning() const noexcept {
    if (impl_ == nullptr || impl_->isRunningFn == nullptr) {
        return false;
    }
    return impl_->isRunningFn(impl_->isRunningCtx);
}

void CpuSamplerTimer::DispatchWallTick() noexcept {
    if (impl_ != nullptr && impl_->onTick != nullptr) {
        impl_->onTick(impl_->onTickCtx);
    }
}

void CpuSamplerTimer::NoteWallWake(uint64_t coalescedSkipped) noexcept {
    wakes_.fetch_add(1, std::memory_order_relaxed);
    if (coalescedSkipped > 0) {
        skipped_.fetch_add(coalescedSkipped, std::memory_order_relaxed);
    }
}

void CpuSamplerTimer::NoteWallCatchUpSkipped(uint64_t skipped) noexcept {
    if (skipped > 0) {
        skipped_.fetch_add(skipped, std::memory_order_relaxed);
    }
}

CpuSamplerTimerType CpuSamplerTimer::ActiveType() const noexcept {
    return type_.load(std::memory_order_acquire);
}

uint64_t CpuSamplerTimer::TimerWakes() const noexcept {
    return wakes_.load(std::memory_order_relaxed);
}

uint64_t CpuSamplerTimer::SkippedExpirations() const noexcept {
    return skipped_.load(std::memory_order_relaxed);
}

int64_t CpuSamplerTimer::TimerTid() const noexcept {
    return timerTid_.load(std::memory_order_relaxed);
}

const char* CpuSamplerTimer::ActiveTypeName() const noexcept {
    switch (ActiveType()) {
        case CpuSamplerTimerType::K_TIMER_FD:
            return "timerfd";
        case CpuSamplerTimerType::K_NANOSLEEP:
            return "nanosleep";
        default:
            return "undefined";
    }
}

void CpuSamplerTimer::Join() noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (impl_ && impl_->thread.joinable()) {
        impl_->thread.join();
    }
#else
    (void)impl_;
#endif
}

#if KONAN_DFX_TIMER_BACKEND

void CpuSamplerTimer::RunTimerLoop() noexcept {
    timerTid_.store(static_cast<int64_t>(konan::currentThreadId()), std::memory_order_release);
    BoostCpuSamplerServicePriority("timer");

    std::unique_ptr<CpuSamplerTimerBase> backend =
            CpuSamplerTimerFactory::Create(WallIntervalUs());
    if (backend == nullptr) {
        timerTid_.store(0, std::memory_order_release);
        return;
    }

    type_.store(backend->Type(), std::memory_order_release);
    backend->RunLoop(*this);

    type_.store(CpuSamplerTimerType::K_NONE, std::memory_order_release);
    timerTid_.store(0, std::memory_order_release);
}

bool CpuSamplerTimer::Start(
    int intervalUs,
    CpuSamplerTimerIsRunningFn isRunningFn,
    void* isRunningCtx,
    CpuSamplerTimerTickFn onTick,
    void* onTickCtx) noexcept {
    Join();
    ResetCounters();
    if (intervalUs < 1 || isRunningFn == nullptr || onTick == nullptr) {
        return false;
    }
    impl_->intervalUs = intervalUs;
    impl_->isRunningFn = isRunningFn;
    impl_->isRunningCtx = isRunningCtx;
    impl_->onTick = onTick;
    impl_->onTickCtx = onTickCtx;
    try {
        impl_->thread = std::thread([this]() noexcept { RunTimerLoop(); });
    } catch (const std::system_error&) {
        ResetCounters();
        return false;
    }
    return true;
}

#else // !KONAN_DFX_TIMER_BACKEND

void CpuSamplerTimer::RunTimerLoop() noexcept {}

bool CpuSamplerTimer::Start(
    int /*intervalUs*/,
    CpuSamplerTimerIsRunningFn /*isRunningFn*/,
    void* /*isRunningCtx*/,
    CpuSamplerTimerTickFn /*onTick*/,
    void* /*onTickCtx*/) noexcept {
    return false;
}

#endif

} // namespace profiling
} // namespace dfx
} // namespace kotlin
