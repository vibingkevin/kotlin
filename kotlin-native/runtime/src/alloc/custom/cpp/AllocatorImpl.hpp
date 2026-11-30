/*
 * Copyright 2010-2023 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#pragma once

#include "Allocator.hpp"

#include "CustomAllocator.hpp"
#include "CustomFinalizerProcessor.hpp"
#include "GlobalData.hpp"
#include "Heap.hpp"
#include "MemoryManagerSwitch.hpp"
#include "SegregatedFinalizerProcessor.hpp"

#ifdef ENABLE_CRT
#include "CRTAllocator.hpp"
#endif

namespace kotlin::alloc {

class Allocator::Impl : private Pinned {
public:
    Impl() noexcept : finalizerProcessor_([](int64_t epoch) noexcept { mm::GlobalData::Instance().gc().onEpochFinalized(epoch); }) {}

    Heap& heap() noexcept { return heap_; }
    FinalizerQueue& pendingFinalizers() noexcept { return pendingFinalizers_; }
    SegregatedFinalizerProcessor<FinalizerQueueSingle, FinalizerQueueTraits>& finalizerProcessor() noexcept { return finalizerProcessor_; }

private:
    Heap heap_;
    // Preallocated place for finalizers for avoiding memory allocation during GC.
    FinalizerQueue pendingFinalizers_;
    SegregatedFinalizerProcessor<FinalizerQueueSingle, FinalizerQueueTraits> finalizerProcessor_;
};

class Allocator::ThreadData::Impl : private Pinned {
public:
    explicit Impl(Allocator::Impl& allocator) noexcept {
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>(
                [&] { new (&allocator_.crt_) CRTAllocator(); },
                [&] { new (&allocator_.custom_) CustomAllocator(allocator.heap()); });
#else
        new (&allocator_.custom_) CustomAllocator(allocator.heap());
#endif
    }

    ~Impl() {
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>(
                [&] { allocator_.crt_.~CRTAllocator(); },
                [&] { allocator_.custom_.~CustomAllocator(); });
#else
        allocator_.custom_.~CustomAllocator();
#endif
    }

    CustomAllocator& alloc() noexcept {
        assertNotCRT();
        return allocator_.custom_;
    }

#ifdef ENABLE_CRT
    CRTAllocator& crtAlloc() noexcept {
        assertUseCRT();
        return allocator_.crt_;
    }
#endif

private:
    union AllocatorStorage {
        AllocatorStorage() {}
        ~AllocatorStorage() {}

        CustomAllocator custom_;
#ifdef ENABLE_CRT
        CRTAllocator crt_;
#endif
    } allocator_;
};

} // namespace kotlin::alloc
