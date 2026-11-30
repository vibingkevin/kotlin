/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#ifndef RUNTIME_MM_THREAD_DATA_H
#define RUNTIME_MM_THREAD_DATA_H

#include <atomic>
#include <cstdint>
#include <vector>

#include "DisallowSafepointScope.h"
#include "HandleScope.h"
#include "GlobalData.hpp"
#include "GlobalsRegistry.hpp"
#include "GC.hpp"
#include "ShadowStack.hpp"
#include "ExternalRCRefRegistry.hpp"
#include "ThreadLocalStorage.hpp"
#include "Utils.hpp"
#include "ThreadSuspension.hpp"

#include "CRTStubs.hpp"
#include "Runtime.h"
#include "MemoryManagerSwitch.hpp"

#if KONAN_OHOS && defined(__x86_64__)
#include "ThreadDump.hpp"
#endif

#ifdef ENABLE_CRT
#include "HeapInterface.hpp"
#endif

struct ObjHeader;

namespace kotlin {
namespace mm {

enum class FrameStatus : uint8_t {
    RISKY,
    RELIABLE,
};

struct FrameAddress {
    FrameAddress* prevThreadState;
    const uint32_t* returnAddr;
};

struct LastFrameInfo {
    FrameAddress* lastFrame = nullptr;
    FrameStatus status = FrameStatus::RELIABLE;
    uint32_t* lastPC = nullptr;
};

// `ThreadData` is supposed to be thread local singleton.
// Pin it in memory to prevent accidental copying.
class ThreadData final : private Pinned {
public:
    explicit ThreadData(uintptr_t threadId) noexcept :
        threadId_(threadId),
        globalsThreadQueue_(GlobalsRegistry::Instance()),
        externalRCRefRegistry_(ExternalRCRefRegistry::instance()),
        gcScheduler_(GlobalData::Instance().gcScheduler(), *this),
        allocator_(GlobalData::Instance().allocator()),
        gc_(GlobalData::Instance().gc(), *this),
        suspensionData_(ThreadState::kNative, *this) {}

    ~ThreadData() = default;

    uintptr_t threadId() const noexcept { return threadId_; }

    /** pthread stack mapping captured at registration (signal path reads these; no pthread calls there). */
    void RefreshNativeStackBounds() noexcept;
    bool NativeStackBoundsKnown() const noexcept { return nativeStackHigh_ > nativeStackLow_; }
    uintptr_t NativeStackLow() const noexcept { return nativeStackLow_; }
    uintptr_t NativeStackHigh() const noexcept { return nativeStackHigh_; }
    size_t NativeStackSizeBytes() const noexcept {
        return nativeStackHigh_ > nativeStackLow_ ? nativeStackHigh_ - nativeStackLow_ : 0;
    }

    GlobalsRegistry::ThreadQueue& globalsThreadQueue() noexcept { return globalsThreadQueue_; }

    ThreadLocalStorage& tls() noexcept { return tls_; }

    ExternalRCRefRegistry::ThreadQueue& externalRCRefRegistry() noexcept { return externalRCRefRegistry_; }

    ThreadState state() noexcept { return suspensionData_.state(); }

    ThreadState setState(ThreadState state) noexcept {
#if KONAN_OHOS && defined(__x86_64__)
        if (state == ThreadState::kRunnable) {
            thread_dump::clearCurrentNativeStackAnchor();
        }
#endif
        return suspensionData_.setState(state);
    }

    ShadowStack& shadowStack() noexcept { return shadowStack_; }

    std::vector<std::pair<ObjHeader**, ObjHeader*>>& initializingSingletons() noexcept { return initializingSingletons_; }

    gcScheduler::GCScheduler::ThreadData& gcScheduler() noexcept { return gcScheduler_; }

    alloc::Allocator::ThreadData& allocator() noexcept { return allocator_; }

    gc::GC::ThreadData& gc() noexcept { return gc_; }

    ThreadSuspensionData& suspensionData() { return suspensionData_; }

    const LastFrameInfo& GetLastFrameInfo() const noexcept { return lastFrameInfo_; }

    void SetLastFrameInfo(LastFrameInfo lastFrameInfo) noexcept { lastFrameInfo_ = lastFrameInfo; }

    ALWAYS_INLINE void RuntimeSetLastFrame() noexcept {
        if (lastFrameInfo_.status != FrameStatus::RISKY) {
            void* frameAddress = __builtin_frame_address(0);
            lastFrameInfo_.lastFrame = static_cast<FrameAddress*>(frameAddress)->prevThreadState;
            lastFrameInfo_.lastPC = static_cast<uint32_t*>(__builtin_return_address(0));
        }
    }

    DisallowSafepointScopeData& GetDisallowSafepointScopeData() noexcept { return disallowSafepointScopeData_; }
    HandleScopeData& GetHandleScopeData() noexcept { return handleScopeData_; }

    common::ThreadHolder* GetThreadHolder() const
    {
        assertUseCRT();
        return threadHolder;
    }

    void SetThreadHolder(common::ThreadHolder* holder)
    {
        assertUseCRT();
        threadHolder = holder;
        auto mutator = static_cast<common::MutatorBase*>(holder->GetMutator());
        mutator->SetThread(this, UpdateStateCallback);
        RuntimeAssert(mutator->GetThread() == this, "unknown error");
    }

    // CRT invokes this callback when it switches the mutator's safe state, so K/N's ThreadData
    // mirror is kept in sync. Ported from upstream edcfa299. Wrapped with CallToFFixedX28
    // because CRT code is compiled without -ffixed-x28 and we must not leak its x28 value into
    // ThreadData::setState (which is -ffixed-x28).
    static void UpdateStateCallback(void* threadData, bool toRunnable)
    {
        [[maybe_unused]] common::CallToFFixedX28 guard{};
        static_cast<ThreadData*>(threadData)->setState(toRunnable ? ThreadState::kRunnable : ThreadState::kNative);
    }

    void ClearThreadHolder()
    {
        assertUseCRT();
        // Must precede UnbindMutator, which nulls allocBuffer_ without releasing it —
        // otherwise the buffer and its TL regions leak. Same order as ~TryBindMutatorScope.
        threadHolder->ReleaseAllocBuffer();
        threadHolder->UnbindMutator();
        // The Mutator owns this ThreadHolder (~Mutator deletes it), and DestroyThreadHolder only
        // unregisters the pair, so take the owner before the holder pointer is dropped.
        auto* mutator = static_cast<common::Mutator*>(threadHolder->GetMutator());
        common::ThreadHolder::DestroyThreadHolder(threadHolder);
        threadHolder = nullptr;
        // ~ThreadHolder clears the TLS slot of whichever thread runs it, which is the GC thread when
        // destruction is deferred, so clear this thread's slot explicitly before the holder can die.
        common::ThreadHolder::SetCurrent(nullptr);
        // Frees the pair now if no GC holds the mutator-management write lock; otherwise queues it
        // for DestroyExpiredMutators at the end of the current GC, after the GC's last mutator use.
        common::MutatorManager::Instance().DestroyMutator(mutator);
    }

    static ThreadData* EvalKotlinThreadData(common::ThreadHolder* threadHolder)
    {
        assertUseCRT();
        auto* mutator = reinterpret_cast<common::MutatorBase*>(threadHolder->GetMutator());
        auto* result = reinterpret_cast<ThreadData*>(mutator->GetThread());
        if (result == nullptr) {
            return nullptr;
        }
        RuntimeAssert(result->threadHolder == threadHolder, "threadHolder must be bound correctly");
        return result;
    }

    void Publish() noexcept {
        // TODO: These use separate locks, which is inefficient.
        globalsThreadQueue_.Publish();
        externalRCRefRegistry_.publish();
    }

    void ClearForTests() noexcept {
        globalsThreadQueue_.ClearForTests();
        externalRCRefRegistry_.clearForTests();
        allocator_.clearForTests();
    }

private:
    const uintptr_t threadId_;
    GlobalsRegistry::ThreadQueue globalsThreadQueue_;
    ThreadLocalStorage tls_;
    ExternalRCRefRegistry::ThreadQueue externalRCRefRegistry_;
    ShadowStack shadowStack_;
    gcScheduler::GCScheduler::ThreadData gcScheduler_;
    alloc::Allocator::ThreadData allocator_;
    gc::GC::ThreadData gc_;
    std::vector<std::pair<ObjHeader**, ObjHeader*>> initializingSingletons_;
    ThreadSuspensionData suspensionData_;
    DisallowSafepointScopeData disallowSafepointScopeData_;
    HandleScopeData handleScopeData_;
    LastFrameInfo lastFrameInfo_{nullptr, FrameStatus::RISKY, nullptr};
    common::ThreadHolder* threadHolder = nullptr;
    uintptr_t nativeStackLow_ = 0;
    uintptr_t nativeStackHigh_ = 0;
};

} // namespace mm
} // namespace kotlin

#endif // RUNTIME_MM_THREAD_DATA_H
