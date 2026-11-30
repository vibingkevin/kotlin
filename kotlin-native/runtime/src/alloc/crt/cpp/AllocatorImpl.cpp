/*
 * Copyright (c) 2025 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include <atomic>

#include "AllocatorImpl.hpp"
#include "crt/cpp/CRTUtils.hpp"
#include "crt/cpp/KNFinalizer.hpp"
#include "crt/cpp/HeapInterface.hpp"

using namespace kotlin;

namespace common {
void* LoadCachedCRTTLS(alloc::Allocator::ThreadData::Impl& impl)
{
    return impl.crt_alloc().GetCrtTls();
}
} // namespace common

alloc::Allocator::ThreadData::ThreadData(Allocator& allocator) noexcept
    : impl_(std::make_unique<Impl>(allocator.impl())) {}

alloc::Allocator::ThreadData::~ThreadData() = default;

ALWAYS_INLINE ObjHeader* alloc::Allocator::ThreadData::allocateObject(const TypeInfo* typeInfo) noexcept
{
    return impl_->crt_alloc().CreateObject(typeInfo);
}

ALWAYS_INLINE ArrayHeader* alloc::Allocator::ThreadData::allocateArray(const TypeInfo* typeInfo,
    uint32_t elements) noexcept
    {
        return impl_->crt_alloc().CreateArray(typeInfo, elements);
    }

ALWAYS_INLINE mm::ExtraObjectData& alloc::Allocator::ThreadData::allocateExtraObjectData(
    ObjHeader* object, const TypeInfo* typeInfo) noexcept
    {
        return *impl_->crt_alloc().CreateExtraObjectDataForObject(object, typeInfo);
    }

ALWAYS_INLINE void alloc::Allocator::ThreadData::destroyUnattachedExtraObjectData(
    mm::ExtraObjectData&) noexcept
    {
        // nothing to do, GC will collect it as garbage
    }

void alloc::Allocator::ThreadData::prepareForGC() noexcept {}

void alloc::Allocator::ThreadData::clearForTests() noexcept {}

alloc::Allocator::Allocator() noexcept : impl_(std::make_unique<Impl>()) {}

alloc::Allocator::~Allocator() = default;

void alloc::Allocator::prepareForGC() noexcept {}

void alloc::Allocator::clearForTests() noexcept {}

void alloc::initObjectPool() noexcept {}

void alloc::compactObjectPoolInCurrentThread() noexcept {}

gc::GC::ObjectData& alloc::objectDataForObject(ObjHeader* object) noexcept
{
    NOT_SUPPORTED_BY_CRT();
}

ObjHeader* alloc::objectForObjectData(gc::GC::ObjectData& objectData) noexcept
{
    NOT_SUPPORTED_BY_CRT();
}

size_t alloc::allocatedHeapSize(ObjHeader* object) noexcept
{
    return CRTAllocator::GetAllocatedHeapSize(object);
}

// Last heap size read outside a copying GC. CMC counts live objects in both from- and to-space while
// it copies (see MaybeReportOomEvent above), so GetAllocatedSize() doubles mid-copy; publishing that
// value would show a fake peak in the memory chart, therefore a poll that lands inside a GC keeps the
// previous reading.
size_t alloc::allocatedBytes() noexcept
{
    // Function-local so the cache stays an implementation detail of this translation unit.
    static std::atomic<size_t> lastStableBytes{0};
    auto& heap = common::Heap::GetHeap();
    if (heap.IsGcStarted()) {
        return lastStableBytes.load(std::memory_order_relaxed);
    }
    const size_t current = static_cast<size_t>(heap.GetAllocatedSize());
    lastStableBytes.store(current, std::memory_order_relaxed);
    return current;
}

bool alloc::supportsAllocatedBytes() noexcept
{
    // Backed by the snapshot-driven live bytes and by GetAllocatedSize() above.
    return true;
}

void alloc::destroyExtraObjectData(mm::ExtraObjectData& extraObject) noexcept
{
    // base object's typeInfoOrMeta_ is restored to the original TypeInfo* (with
    // tag bits preserved) before the ExtraObject memory is reclaimed.
    extraObject.Uninstall();
}

void alloc::Allocator::startFinalizerThreadIfNeeded() noexcept
{
    RuntimeAssert(common::KNFinalizationInterface::FinalizerThreadIsRunning(),
        "CRT finalizer thread is expected to start during init");
}

void alloc::Allocator::stopFinalizerThreadIfRunning() noexcept {}

bool alloc::Allocator::finalizersThreadIsRunning() noexcept
{
    return common::KNFinalizationInterface::FinalizerThreadIsRunning();
}

void alloc::Allocator::configureMainThreadFinalizerProcessor(
    std::function<void(alloc::RunLoopFinalizerProcessorConfig&)>) noexcept { NOT_SUPPORTED_BY_CRT(); }

bool alloc::Allocator::mainThreadFinalizerProcessorAvailable() noexcept { return false; }

void alloc::Allocator::TraverseAllocatedObjects(std::function<void(ObjHeader*)>) noexcept {
    // CMC owns heap iteration in common-rt; the 2.4 Allocator surface still
    // requires these symbols. A later cluster can bind KNRootsVisitor here.
}

void alloc::Allocator::TraverseAllocatedExtraObjects(std::function<void(mm::ExtraObjectData*)>) noexcept {}

void alloc::Allocator::sweep(gc::GCHandle) noexcept {
    // Sweep is performed by common-rt CMC, not by the K/N custom-heap sweeper.
}

void alloc::Allocator::scheduleFinalization(gc::GCHandle) noexcept {
    // Finalizers are registered through KNFinalizationInterface.
}
