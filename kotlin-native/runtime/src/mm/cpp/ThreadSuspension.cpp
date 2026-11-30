/*
 * Copyright 2010-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "ThreadData.hpp"
#include "ThreadSuspension.hpp"

#include <condition_variable>

#include "CRTFastpathUtils.hpp"
#include "CallsChecker.hpp"
#include "ProfilingPlatform.h"
#if KONAN_DFX_PROFILING_ENABLED
#include "CpuSampler.h"
#include "ProfilingGate.h"
#endif
#include "Logging.hpp"
#include "Porting.h"
#include "SafePoint.hpp"
#include "MemoryManagerSwitch.hpp"

#ifdef ENABLE_CRT
#include "crt/cpp/HeapInterface.hpp"
#endif

using namespace kotlin;

namespace {

[[clang::no_destroy]] thread_local std::optional<mm::SafePointActivator> gSafePointActivator = std::nullopt;
[[clang::no_destroy]] std::mutex gSuspensionRequestMutex;
[[clang::no_destroy]] std::condition_variable gSuspensionCondVar;

} // namespace

std::atomic<mm::internal::SuspensionReason> mm::internal::gSuspensionRequestReason = nullptr;

PERFORMANCE_INLINE mm::ThreadSuspensionData::MutatorPauseHandle::MutatorPauseHandle(const char* reason, mm::ThreadData& threadData) noexcept
    : reason_(reason), threadData_(threadData), pauseStartTimeMicros_(konan::getTimeMicros())
{
    assertNotCRT();
    auto prevState = threadData_.suspensionData().setStateNoSafePoint(ThreadState::kNative);
    // no special reason, fill free to implement pause from native if needed
    RuntimeAssert(prevState == ThreadState::kRunnable, "Expected runnable state");
    RuntimeLogDebug({logging::Tag::kPause}, "Suspending mutation (%s)", reason_);
}

PERFORMANCE_INLINE mm::ThreadSuspensionData::MutatorPauseHandle::~MutatorPauseHandle() noexcept {
    if (!resumed) resume();
}

PERFORMANCE_INLINE void mm::ThreadSuspensionData::MutatorPauseHandle::resume() noexcept {
    RuntimeAssert(!resumed, "Must not be resumed yet");
    auto prevState = threadData_.suspensionData().setStateNoSafePoint(ThreadState::kRunnable);
    RuntimeAssert(prevState == ThreadState::kNative, "Expected native state");
    auto pauseTimeMicros = konan::getTimeMicros() - pauseStartTimeMicros_;
    RuntimeLogInfo({logging::Tag::kPause}, "Resuming mutation after %" PRIu64 " microseconds of suspension (%s)", pauseTimeMicros, reason_);
    resumed = true;
}

kotlin::ThreadState kotlin::mm::ThreadSuspensionData::setState(kotlin::ThreadState newState) noexcept {
    // CheckMode can't be Fast as it is reachable from places where x28 isn't set,
    // e.g. from `Kotlin_deinitRuntimeCallback`.
    // Moreover, it's used for kNative -> kRunnable state switch and x28 value is not guaranteed in kNative.
    return checkUseCRT<CheckMode::Slow>([&] {
        ThreadState oldState = state_.exchange(newState);
        // runnable -> runnable is no-op, otherwise we enter safepoint without a valid LastFrameInfo
        if (oldState == ThreadState::kNative && newState == ThreadState::kRunnable) {
            auto* th = threadData_.GetThreadHolder();
            th->TransferToRunning();
            common::RestoreThreadLocalDataReg(&threadData_);
        } else if (newState == ThreadState::kNative) {
            threadData_.GetThreadHolder()->TransferToNative();
        }
        return oldState;
    }, [&] {
        ThreadState oldState = state_.exchange(newState);
        if (oldState == ThreadState::kNative && newState == ThreadState::kRunnable) {
            // Must use already acquired `ThreadData` because TLS may be in invalid state e.g. during thread detach.
            // Also, this must load SP in sequentially consistent order, because GC
            // may have touched this thread's data, and we must synchronize before
            // continuing.
            // GC would have either changed stored SP handler (with seq_cst),
            // or would have changed `internal::gSuspensionRequested` (with seq_cst),
            // so, loading SP here, or checking `internal::gSuspensionRequested` in
            // `suspendIfRequested` is enough.
            safePoint(threadData_, std::memory_order_seq_cst);
            common::ZeroThreadLocalDataReg();
        }
        return oldState;
    });
}

NO_EXTERNAL_CALLS_CHECK void kotlin::mm::ThreadSuspensionData::suspendIfRequested() noexcept {
    if (IsThreadSuspensionRequested()) {
        auto pauseHandle = pauseMutationInScope(internal::gSuspensionRequestReason.load(std::memory_order_relaxed));

        threadData_.gc().OnSuspendForGC();
        std::unique_lock lock(gSuspensionRequestMutex);
        gSuspensionCondVar.wait(lock, []() { return !IsThreadSuspensionRequested(); });

        // Must return to running state under the lock.
        pauseHandle.resume();
    }
}

void mm::ThreadSuspensionData::requestThreadsSuspension(const char* reason) noexcept {
    assertNotCRT();
    RuntimeAssert(state() == ThreadState::kRunnable, "Requesting thread suspension from the Native state may lead to a deadlock");

    while (!TryRequestThreadsSuspension(reason)) {
        mm::safePoint(threadData_);
    }
}

PERFORMANCE_INLINE mm::ThreadSuspensionData::MutatorPauseHandle mm::ThreadSuspensionData::pauseMutationInScope(const char* reason) noexcept {
    return MutatorPauseHandle(reason, threadData_);
}

void kotlin::mm::RequestThreadsSuspension(internal::SuspensionReason reason) noexcept {
    assertNotCRT();
    RuntimeAssert(!mm::ThreadRegistry::Instance().IsCurrentThreadRegistered(),
                  "Registered thread must properly handle concurrent suspension requests (suspend if requested)");

    while (!TryRequestThreadsSuspension(reason)) {
        std::unique_lock lock(gSuspensionRequestMutex);
        gSuspensionCondVar.wait(lock, []() { return !IsThreadSuspensionRequested(); });
    }
}

bool kotlin::mm::TryRequestThreadsSuspension(internal::SuspensionReason reason) noexcept {
    assertNotCRT();
    CallsCheckerIgnoreGuard guard;

    RuntimeAssert(gSafePointActivator == std::nullopt, "Current thread already suspended threads.");
    {
        std::unique_lock lock(gSuspensionRequestMutex);
        // Someone else has already suspended threads.
        if (internal::gSuspensionRequestReason.load(std::memory_order_relaxed) != nullptr) {
            return false;
        }
        // First enable safepoints.
        gSafePointActivator = mm::SafePointActivator();
        // At this point, the mutators are starting to enter safepoint slow paths, but they are not getting
        // suspended there and continue executing user code.
        // Now request the threads suspension.
        internal::gSuspensionRequestReason.store(reason);
        // The mutators will now start to suspend on their next encountered safepoints.
    }

    return true;
}

void kotlin::mm::WaitForThreadsSuspension() noexcept {
    assertNotCRT(); // TODO: CRT does not support thread suspension yet, or we still need this?

#if defined(KONAN_OHOS) || defined(KONAN_ANDROID)
#if KONAN_DFX_PROFILING_ENABLED
    // Pause CPU profiler before spinning; covers GC STW and kdump DumpMemoryWithSTW.
    if (kotlin::dfx::profiling::IsDfxProfilingActive()) {
        kotlin::dfx::profiling::CpuSampler::Instance().OnStwBegin();
    }
#endif
#endif

    auto& threadRegistry = kotlin::mm::ThreadRegistry::Instance();
    auto* currentThread = (threadRegistry.IsCurrentThreadRegistered()) ? threadRegistry.CurrentThreadData() : nullptr;
    // Spin waiting for threads to suspend. Ignore Native threads.
    threadRegistry.waitAllThreads([currentThread](mm::ThreadData& thread) noexcept {
        return &thread == currentThread || thread.suspensionData().suspendedOrNative();
    });
#if defined(KONAN_OHOS) || defined(KONAN_ANDROID)
#if KONAN_DFX_PROFILING_ENABLED
    if (kotlin::dfx::profiling::IsDfxProfilingActive()) {
        kotlin::dfx::profiling::CpuSampler::Instance().OnStwWorldStopped();
    }
#endif
#endif
}

void kotlin::mm::ResumeThreads() noexcept {
    assertNotCRT(); // TODO: CRT does not support thread suspension yet, or we still need this?
    RuntimeAssert(gSafePointActivator != std::nullopt, "Current thread must have suspended threads");

#if defined(KONAN_OHOS) || defined(KONAN_ANDROID)
#if KONAN_DFX_PROFILING_ENABLED
    if (kotlin::dfx::profiling::IsDfxProfilingActive()) {
        kotlin::dfx::profiling::CpuSampler::Instance().OnStwEnd();
    }
#endif
#endif

    gSafePointActivator = std::nullopt;

    // From the std::condition_variable docs:
    // Even if the shared variable is atomic, it must be modified under
    // the mutex in order to correctly publish the modification to the waiting thread.
    // https://en.cppreference.com/w/cpp/thread/condition_variable
    {
        std::unique_lock lock(gSuspensionRequestMutex);
        internal::gSuspensionRequestReason.store(nullptr);
    }
    gSuspensionCondVar.notify_all();
}
