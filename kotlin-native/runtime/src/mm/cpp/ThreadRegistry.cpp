/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "ThreadRegistry.hpp"
#include "ProfilingGate.h"
#include "ProfilingPlatform.h"

#include "GlobalData.hpp"
#include "Porting.h"
#include "ThreadData.hpp"
#include "ThreadState.hpp"
#include "MemoryManagerSwitch.hpp"

#if KONAN_DFX_PROFILING_ENABLED
#include <pthread.h>
#include "CpuSampler.h"
#endif

using namespace kotlin;

void mm::ThreadData::RefreshNativeStackBounds() noexcept {
#if KONAN_DFX_PROFILING_ENABLED
    if (!kotlin::dfx::profiling::IsDfxProfilingActive()) {
        nativeStackLow_ = 0;
        nativeStackHigh_ = 0;
        return;
    }
    pthread_attr_t attr;
    if (pthread_getattr_np(pthread_self(), &attr) != 0) {
        nativeStackLow_ = 0;
        nativeStackHigh_ = 0;
        return;
    }
    void* base = nullptr;
    size_t size = 0;
    if (pthread_attr_getstack(&attr, &base, &size) != 0 || base == nullptr || size == 0) {
        pthread_attr_destroy(&attr);
        nativeStackLow_ = 0;
        nativeStackHigh_ = 0;
        return;
    }
    pthread_attr_destroy(&attr);
    nativeStackLow_ = reinterpret_cast<uintptr_t>(base);
    nativeStackHigh_ = nativeStackLow_ + size;
#else
    nativeStackLow_ = 0;
    nativeStackHigh_ = 0;
#endif
}

// static
mm::ThreadRegistry& mm::ThreadRegistry::Instance() noexcept {
    return mm::GlobalData::Instance().threadRegistry();
}

mm::ThreadRegistry::Node* mm::ThreadRegistry::RegisterCurrentThread() noexcept {
    auto threadHolder = checkUseCRT<CheckMode::Slow>([] { // CheckMode::Slow because x28 is not yet set
        // First take lock of MutatorManager for gc, avoid dead lock while gc iterate ThreadRegistry
        // Kotlin::ThreadData is 1-1 corresponding to CRT ThreadHolder
        // This also assume ThreadData is created on a new OSThread
        auto threadHolder = common::ThreadHolder::CreateAndRegisterNewThreadHolder(nullptr);
        threadHolder->BindMutator();
        return threadHolder;
    }, [] {
        return static_cast<common::ThreadHolder*>(nullptr);
    });

    auto lock = list_.LockForIter();
    auto* threadDataNode = list_.Emplace(konan::currentThreadId());
    // only here ThreadData constructor is invoked and x28 is set
    AssertThreadState(threadDataNode->Get(), ThreadState::kNative);
    Node*& currentDataNode = currentThreadDataNode_;
    RuntimeAssert(!IsCurrentThreadRegistered(), "This thread already had some data assigned to it.");
    currentDataNode = threadDataNode;
    threadDataNode->Get()->gc().onThreadRegistration();
    threadDataNode->Get()->RefreshNativeStackBounds();
    const size_t nativeStackBytes = threadDataNode->Get()->NativeStackSizeBytes();
    checkUseCRT<CheckMode::Slow>([&] {
        threadDataNode->Get()->SetThreadHolder(threadHolder);
    });
#if KONAN_DFX_PROFILING_ENABLED
    if (kotlin::dfx::profiling::IsDfxProfilingActive()) {
        kotlin::dfx::profiling::CpuSampler::NotifyKotlinWorkerRegistered(
            static_cast<int64_t>(konan::currentThreadId()),
            nativeStackBytes);
    }
#endif
    return threadDataNode;
}

void mm::ThreadRegistry::Unregister(Node* threadDataNode) noexcept {
    AssertThreadState(threadDataNode->Get(), ThreadState::kNative);
#if KONAN_DFX_PROFILING_ENABLED
    if (kotlin::dfx::profiling::IsDfxProfilingActive()) {
        const auto tid = static_cast<int64_t>(threadDataNode->Get()->threadId());
        kotlin::dfx::profiling::CpuSampler::NotifyKotlinWorkerUnregistered(tid);
    }
#endif
    list_.Erase(threadDataNode);
    // Do not touch `currentThreadData_` as TLS may already have been deallocated.
}

mm::ThreadRegistry::Iterable mm::ThreadRegistry::LockForIter() noexcept {
    return list_.LockForIter();
}

std::optional<mm::ThreadRegistry::Iterable> mm::ThreadRegistry::TryLockForIter() noexcept {
    return list_.TryLockForIter();
}

std::unique_lock<mm::ThreadRegistry::Mutex> mm::ThreadRegistry::Lock() noexcept {
    return list_.Lock();
}

PERFORMANCE_INLINE mm::ThreadData* mm::ThreadRegistry::CurrentThreadData() const noexcept {
    return CurrentThreadDataNode()->Get();
}

void mm::ThreadRegistry::PublishAll() noexcept {
    for (auto& thread : LockForIter()) {
        thread.Publish();
    }
}

mm::ThreadRegistry::ThreadRegistry() = default;
mm::ThreadRegistry::~ThreadRegistry() = default;

// static
THREAD_LOCAL_VARIABLE mm::ThreadRegistry::Node* mm::ThreadRegistry::currentThreadDataNode_ = nullptr;
