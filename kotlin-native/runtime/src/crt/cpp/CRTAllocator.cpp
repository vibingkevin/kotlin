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

#include "CRTAllocator.hpp"

#include <atomic>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <unistd.h>

#include "Common.h"
#include "KAssert.h"
#include "Memory.h"
#include "CRTFastpathUtils.hpp"
#include "CRTUtils.hpp"
#include "ThreadData.hpp"

#include "HeapInterface.hpp"
#include "KNBaseObject.hpp"
#include "MemoryManagerSwitch.hpp"
#include "OomEventReporter.hpp"

#include "../../main/cpp/memory_trace_macros.h"
#include "dfx/heap/DfxHeapSampler.h"

namespace kotlin::alloc {

CRTAllocator::CRTAllocator() noexcept {
    crtTLS = common::GetThreadLocalData();
#ifdef ENABLE_GC_FASTPATH
    // Init fastpath state by moving crtTLS into x28
    SetThreadLocalDataToFixedReg(crtTLS);
    RuntimeLogInfo({kTagGC}, "fastpath initialized");
#endif
}

CRTAllocator::~CRTAllocator() {}

#ifdef KONAN_OHOS
// Reports once per excursion over the threshold; re-armed when the heap drops back below it.
static void MaybeReportOomEvent() noexcept {
    static std::atomic<bool> reported{false};
    auto& heap = common::Heap::GetHeap();
    // Allocated bytes never exceed used pages. The page count is O(1) while GetAllocatedSize() walks
    // the thread-local region list, so this keeps the common under-threshold case cheap.
    if (heap.GetUsedPageSize() <= kOomEventThresholdBytes) {
        reported.store(false, std::memory_order_relaxed);
        return;
    }
    // While copying, live objects are counted in both from- and to-space, so only sample outside of GC.
    if (heap.IsGcStarted() || reported.load(std::memory_order_relaxed)) {
        return;
    }
    size_t allocated = heap.GetAllocatedSize();
    if (allocated <= kOomEventThresholdBytes) {
        reported.store(false, std::memory_order_relaxed);
        return;
    }
    if (heap.IsGcStarted() || reported.exchange(true, std::memory_order_relaxed)) {
        return;
    }
    // HiAppEvent does IPC and file I/O: don't make a pending STW wait for it. The caller has published
    // the frame anchor, and AllocFromCMCSlowPath refreshes x28 afterwards.
    common::ScopedEnterSaferegion enterSafe(false);
    ReportOomEventWithoutDump(allocated, kOomEventThresholdBytes);
}
#endif

static NO_INLINE common::Address AllocFromCMCSlowPath(size_t size) {
#ifdef KONAN_OHOS
    // Must stay before Allocate(): the saferegion is a GC point, and the new object isn't rooted yet.
    MaybeReportOomEvent();
#endif
    auto allocPtr = common::HeapAllocator::Allocate(size, common::LanguageType::KOTLIN);
    common::UpdateThreadLocalDataReg(); // CRT code might step on a safe-point, ensure x28 is updated
    return allocPtr;
}

uint8_t* CRTAllocator::AllocFromCMC(size_t size) {
    size_t allocSize = common::HeapAllocateSize(size);
#ifdef ENABLE_GC_FASTPATH
    uintptr_t tls;
    if (kotlin::compiler::isHwasanEnabled()) {
        tls = common::ThreadLocalRegisterData();
    } else {
        FixedRegToLocalVar(tls);
    }
#else
    auto tls = reinterpret_cast<uintptr_t>(crtTLS);
#endif
    auto buffer = *reinterpret_cast<uintptr_t*>(tls + common::TLS_ALLOC_BUFFER_OFF);
    auto regionAddr = *reinterpret_cast<uintptr_t*>(buffer + common::ALLOC_BUFFER_REGION_OFF);

    uintptr_t allocPtr = *reinterpret_cast<uintptr_t*>(regionAddr + common::REGION_DESC_ALLOC_OFF);
    uintptr_t regionEnd = *reinterpret_cast<uintptr_t*>(regionAddr + common::REGION_DESC_END_OFF);

    auto endOfAlloc = allocPtr + allocSize;
    if (UNLIKELY(endOfAlloc > regionEnd)) {
        // Ported from mpcore/crt_fp_unwind 7e581cd. Slow-path enters CRT C++
        // code which may trigger STW; capture this frame so the GC walker can
        // unwind from here back through the Kotlin caller.
        auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
        threadData->RuntimeSetLastFrame();
        allocPtr = AllocFromCMCSlowPath(size);
    } else {
        *reinterpret_cast<uintptr_t*>(regionAddr + common::REGION_DESC_ALLOC_OFF) = endOfAlloc;
    }
    // Required by Kotlin semantics (matches upstream mpcore/crt_dev): every
    // alloc-site (CreateObject, CreateArray, CreateExtraObjectData...) must see
    // zeroed memory so ref fields don't carry over stale heap-looking
    // pointers from previously-freed objects in the same TLAB region. The
    // pre-port code only memset'd inside CreateArray, leaving CreateObject
    // returning uninitialized memory — the GC then traced garbage in the new
    // object's ref fields and crashed during PRECOPY/Fix when those garbage
    // values happened to point into a now-from-region.
    std::memset(reinterpret_cast<void*>(allocPtr), 0, size);
    return reinterpret_cast<uint8_t*>(allocPtr);
}

// Merge the typeInfo pointer with KOTLIN language tag in one 64-bit value so a single
// store makes the new object simultaneously typed AND tagged for the CRT GC. Doing
// these as two separate stores (write typeInfo, then SetLanguageBitAsKotlin()) opens
// a race: between the stores the object's BaseStateWord reads `language=DYNAMIC`,
// and any concurrent GC inspecting this object (e.g. via the finalizer queue during
// `DoResurrection`) dispatches through the unregistered DYNAMIC operator slot and
// crashes. The bits 60..61 of `typeInfoOrMeta_` overlay `BaseStateWord::language_`.
static constexpr uintptr_t kKotlinLangBits =
    static_cast<uintptr_t>(common::LanguageType::KOTLIN) << 60;

ALWAYS_INLINE ObjHeader* CRTAllocator::CreateObject(const TypeInfo* typeInfo) noexcept {
    RuntimeAssert(!typeInfo->IsArray(), "Must not be an array");
    auto descriptor = CRTHeapObject::descriptorFrom(typeInfo);
    auto& heapObject = *descriptor.construct(AllocFromCMC(descriptor.size()));
    auto* object = heapObject.object();
    object->typeInfoOrMeta_ = reinterpret_cast<TypeInfo*>(
        reinterpret_cast<uintptr_t>(typeInfo) | kKotlinLangBits);
    auto* kobj = reinterpret_cast<common::KNBaseObject*>(object);
    dfx::heap::DfxHeapSampler::instance().noteAllocation();
    // Fire the alloc event as soon as the object is fully typed but before
    // RegisterFinalizableObject, so profilers observe a strict
    // "allocated -> registered" order for finalizable objects.
    MEMORY_TRACE_ALLOCATE(object, descriptor.size());
    if (typeInfo->flags_ & TF_HAS_FINALIZER) {
        common::BaseFinalizerProcessor::RegisterFinalizableObject(kobj);
    }
    return object;
}

ALWAYS_INLINE ArrayHeader* CRTAllocator::CreateArray(const TypeInfo* typeInfo, uint32_t count) noexcept {
    RuntimeAssert(typeInfo->IsArray(), "Must be an array");
    auto descriptor = CRTHeapArray::descriptorFrom(typeInfo, count);
    uint8_t* memory = AllocFromCMC(descriptor.size());
    auto& heapArray = *descriptor.construct(memory);
    ArrayHeader* array = heapArray.array();
    array->typeInfoOrMeta_ = reinterpret_cast<TypeInfo*>(
        reinterpret_cast<uintptr_t>(typeInfo) | kKotlinLangBits);
    array->count_ = count;
    dfx::heap::DfxHeapSampler::instance().noteAllocation();
    MEMORY_TRACE_ALLOCATE(array, descriptor.size());
    return array;
}

mm::ExtraObjectData* CRTAllocator::CreateExtraObjectDataForObject(ObjHeader* object, const TypeInfo* info) noexcept {
    // Ported from mpcore/crt_fp_unwind 7e581cd. The AllocateExtra call below can
    // trigger STW. Record this frame so the GC walker can unwind through it
    // back to the Kotlin caller.
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    threadData->RuntimeSetLastFrame();
    constexpr auto size = sizeof(mm::ExtraObjectData);
    static_assert(size % sizeof(uint64_t) == 0, "non-movable allocator requirement failed");
    // Use `AllocateExtra` (EXTRA_OBJECT region). The GC's marking / resurrection
    // paths special-case EXTRA_OBJECT regions: instead of calling `obj->GetSize()`
    // (which dispatches through `GetOperator()` and crashes on `language=DYNAMIC`),
    // they use the region-level fixed `GetMonoSizeRegionObjectSize()`. Pairing this
    // with `AllocateInNonmove` (NONMOVABLE_OBJECT region) caused DeepRecursiveTest's
    // SIGSEGV because the CRT-mode `ExtraObjectData` constructor's raw write to
    // `typeInfo_` (offset 0) clobbered the KOTLIN language bits that
    // `AllocateInNonmove`'s `SetLanguageType` had just placed; in EXTRA_OBJECT
    // region the GC skips that dispatch entirely.
    //
    // The allocation may step on a safe-point and the GC may move `object`. Publish
    // it as a GC root via ObjHolder, then refresh from the holder after the alloc.
    // Pass the refreshed `object` to the ExtraObjectData constructor so callers can
    // recover the live pointer via `weakReferenceOrBaseObject_`.
    // Mirrors mpcore/crt_fp_unwind's CRTAllocator::CreateExtraObjectDataForObject.
    ObjHolder holder{object};
    auto extraObjectMemory = reinterpret_cast<void*>(
        common::HeapAllocator::AllocateExtra(size, common::LanguageType::KOTLIN));
    common::UpdateThreadLocalDataReg();
    object = holder.obj();
    auto* extra = new (extraObjectMemory) mm::ExtraObjectData(object, info);
    MEMORY_TRACE_ALLOCATE(extra, size);
    return extra;
}

// static
size_t CRTAllocator::GetAllocatedHeapSize(ObjHeader* object) noexcept {
    return CRTHeapObject::from(object).size();
}

} // namespace kotlin::alloc

RUNTIME_NOTHROW extern "C" KInt Kotlin_CRT_GetOrSetHashCode(ObjHeader* thiz)
{
    assertUseCRT();

    // Only object (i.e., non-primitive) can be hashed. Therefore if thiz does not belong to heap
    // it must be (when there is no Escape-analysis) a compiler-generated cached boxing value, which reside
    // in the text section of the program, which is not editable or movable.
    // We simply return the address as hash value in this case.
    // TODO: Add a testcase fot this.
    if (!common::Heap::IsHeapAddress(thiz)) {
        return reinterpret_cast<uintptr_t>(thiz);
    }

    return kotlin::mm::ExtraObjectData::GetOrInstall(thiz).hashCode();
}
