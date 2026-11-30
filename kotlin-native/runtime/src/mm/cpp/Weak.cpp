/*
 * Copyright 2010-2023 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "Weak.hpp"

#ifdef ENABLE_CRT
#include "CRTFastpathUtils.hpp"
#include "crt/cpp/KNBaseObject.hpp"
#endif
#include "ExternalRCRef.hpp"
#include "ExtraObjectData.hpp"
#include "KAssert.h"
#include "MemoryManagerSwitch.hpp"
#include "ThreadState.hpp"
#include "Types.h"

using namespace kotlin;

extern "C" {
    // Shared stdlib references this entry point even when CRT is disabled.
    RUNTIME_NOTHROW OBJ_GETTER(Konan_CRTWeakReferenceImpl_get, ObjHeader* weakRef)
    {
#ifdef ENABLE_CRT
        auto addr = reinterpret_cast<uintptr_t>(weakRef);
        auto field = reinterpret_cast<ObjHeader**>(addr + sizeof(ObjHeader));
        auto ref = reinterpret_cast<uintptr_t>(ReadHeapRef(field, weakRef));
        RETURN_OBJ(reinterpret_cast<ObjHeader*>(ref & common::WEAK_REF_TAGS_MASK));
#else
        RuntimeFail("CRT weak references are unavailable without ENABLE_CRT");
#endif
    }

#ifdef ENABLE_CRT
// Defined in WeakPrivate.kt (@ExportForCppRuntime).
EXPORT_FOR_CPP_RUNTIME_DECL
OBJ_GETTER0(makeCRTWeakReferenceImpl);
#endif

// Defined in WeakPrivate.kt (@ExportForCppRuntime).
EXPORT_FOR_CPP_RUNTIME_DECL
OBJ_GETTER(makeRegularWeakReferenceImpl, KRef, void*);
}

namespace {

#ifdef ENABLE_CRT
static_assert(sizeof(ObjHeader*) == sizeof(KLong));
RUNTIME_NOTHROW ALWAYS_INLINE void initCRTWeakReferenceImpl(ObjHeader* weakRef, ObjHeader* referred)
{
    auto addr = reinterpret_cast<uintptr_t>(weakRef);
    auto field = reinterpret_cast<KLong*>(addr + sizeof(ObjHeader));
    // The raw tagged store bypasses RefAccessor<Heap>, so emit the write barrier
    // explicitly; otherwise SATB and remembered-set updates are missed.
    common::BaseRuntime::WriteBarrier(weakRef, field, referred, common::GetMutatorOrNull());
    *field = reinterpret_cast<KLong>(referred) | common::REF_FIELD_TAG_WEAK;
    reinterpret_cast<common::KNBaseObject*>(weakRef)->SetWeakRefImplObjectFlag(true);
}
#endif

struct RegularWeakReferenceImpl {
    ObjHeader header;
    mm::RawExternalRCRef* weakRef;
    void* referred;
};

RegularWeakReferenceImpl* asRegularWeakReferenceImpl(ObjHeader* weakRef) noexcept {
    return reinterpret_cast<RegularWeakReferenceImpl*>(weakRef);
}

} // namespace

OBJ_GETTER(mm::createRegularWeakReferenceImpl, ObjHeader* object) noexcept {
#ifdef ENABLE_CRT
    return checkUseCRT<CheckMode::Fast>(
            [&] {
                ObjHolder holder(object);
                auto* weakRef = makeCRTWeakReferenceImpl(OBJ_RESULT);
                initCRTWeakReferenceImpl(weakRef, holder.obj());
                return weakRef;
            },
            [&] {
#endif
    auto* thread = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(thread, ThreadState::kRunnable);

    auto& extraObject = mm::ExtraObjectData::GetOrInstall(object);
    if (auto* weakRef = extraObject.GetRegularWeakReferenceImpl()) {
        RETURN_OBJ(weakRef);
    }
    ObjHolder holder;
    auto* weakRef = makeRegularWeakReferenceImpl(object, object, holder.slot());
    auto* setWeakRef = extraObject.GetOrSetRegularWeakReferenceImpl(object, weakRef);
    RETURN_OBJ(setWeakRef);
#ifdef ENABLE_CRT
            });
#endif
}

void mm::disposeRegularWeakReferenceImpl(ObjHeader* weakRef) noexcept {
    mm::disposeExternalRCRef(asRegularWeakReferenceImpl(weakRef)->weakRef);
}

ObjHeader* mm::regularWeakReferenceImplBaseObjectUnsafe(ObjHeader* weakRef) noexcept {
    return static_cast<ObjHeader*>(asRegularWeakReferenceImpl(weakRef)->referred);
}
