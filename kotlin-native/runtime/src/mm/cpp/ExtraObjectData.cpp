/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "ExtraObjectData.hpp"

#include "MemoryManagerSwitch.hpp"
#include "PointerBits.h"
#include "ThreadData.hpp"

#ifdef KONAN_OBJC_INTEROP
#include "ObjCMMAPI.h"
#endif

#ifdef KONAN_OHOS
#include "ArkTSMMAPI.h"
#endif

#ifdef ENABLE_CRT
#include "HeapInterface.hpp"
#endif

using namespace kotlin;

// static
mm::ExtraObjectData& mm::ExtraObjectData::Install(ObjHeader* object) noexcept {
    // TODO: Consider extracting initialization scheme with speculative load.
    // `object->typeInfoOrMeta_` is assigned at most once. If we read some old value (i.e. not a meta object),
    // we will fail at CAS below. If we read the new value, we will immediately return it.
    TypeInfo* typeInfoWithTags = object->typeInfoOrMetaAcquire();

    if (auto* metaObject = ObjHeader::AsMetaObject(typeInfoWithTags)) {
        return mm::ExtraObjectData::FromMetaObjHeader(metaObject);
    }

    auto* typeInfo = clearPointerBits(typeInfoWithTags, objectTagMask());
    auto tags = getPointerBits(typeInfoWithTags, objectTagMask());
    auto& allocator = mm::ThreadRegistry::Instance().CurrentThreadData()->allocator();
    auto& data = allocator.allocateExtraObjectData(object, typeInfo);
    // Refresh after a possible allocation safepoint. CRTAllocator may move the
    // base object and stores the live pointer in weakReferenceOrBaseObject_.
    // Refresh the live base pointer before compare-exchange and registration.
    object = data.weakReferenceOrBaseObject_.load(std::memory_order_relaxed);
    auto* extraObjectWithTags = setPointerBits(reinterpret_cast<TypeInfo*>(&data), tags);
    std_support::atomic_ref objectAtomicTypeInfo{object->typeInfoOrMeta_};
    if (!objectAtomicTypeInfo.compare_exchange_strong(typeInfoWithTags, extraObjectWithTags)) {
        // Somebody else created `mm::ExtraObjectData` for this object.
        allocator.destroyUnattachedExtraObjectData(data);
        auto* metaObject = ObjHeader::AsMetaObject(typeInfoWithTags);
        RuntimeAssert(
            metaObject != nullptr, "Concurrent ExtraObjectData install produced a non-meta header %p",
            typeInfoWithTags);
        return mm::ExtraObjectData::FromMetaObjHeader(metaObject);
    }

    // We have successfully installed the `data`.
    checkUseCRT<CheckMode::Fast>([&] {
        // Object with an ExtraObj installed has to be finalized
        // to ensure that possible associated object is released and original `object` header is restored.
        if (!(typeInfo->flags_ & TF_HAS_FINALIZER)) { // avoid registering finalizable objects twice
            common::BaseFinalizerProcessor::RegisterFinalizableObject(reinterpret_cast<common::BaseObject*>(object));
        }
    });

    return data;
}

void mm::ExtraObjectData::UnlinkFromBaseObject() noexcept {
    auto* object = checkUseCRT<CheckMode::Slow>(
            [&] {
                auto field = mm::RefFieldAccessor{
                        reinterpret_cast<ObjHeader**>(&weakReferenceOrBaseObject_),
                        reinterpret_cast<ObjHeader*>(this)};
                return field.exchange(nullptr, std::memory_order_seq_cst);
            },
            [&] {
                // CMS may call this from a GC thread, which is never kRunnable.
                return weakReferenceOrBaseObject_.exchange(nullptr, std::memory_order_seq_cst);
            });
    RuntimeAssert(
            !hasPointerBits(object, WEAK_REF_TAG), "ExtraObjectData %p has uncleared weak reference %p during unlink", this,
            clearPointerBits(object, WEAK_REF_TAG));
    auto tags = getPointerBits(object->typeInfoOrMeta_, objectTagMask());
    auto* typeInfoWithTags = setPointerBits(const_cast<TypeInfo*>(typeInfo_), tags);
    std_support::atomic_ref{object->typeInfoOrMeta_}.store(typeInfoWithTags, std::memory_order_release);
    RuntimeAssert(
            !object->has_meta_object(), "Object %p has metaobject %p after removing metaobject %p", object, object->meta_object_or_null(),
            this);
}

void mm::ExtraObjectData::ReleaseAssociatedObject() noexcept {
#ifdef KONAN_OHOS
    if (void* associatedObject = associatedObject_) {
        Kotlin_ArkTS_releaseAssociatedObject(associatedObject);
        associatedObject_ = nullptr;
    }
#endif
#ifdef KONAN_OBJC_INTEROP
    if (void* associatedObject = associatedObject_) {
        Kotlin_ObjCExport_releaseAssociatedObject(associatedObject);
        associatedObject_ = nullptr;
    }
#endif
}

void mm::ExtraObjectData::Uninstall() noexcept {
    UnlinkFromBaseObject();
    ReleaseAssociatedObject();
}

bool mm::ExtraObjectData::HasAssociatedObject() noexcept {
#if defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)
    return associatedObject_ != nullptr;
#else
    return false;
#endif
}

void mm::ExtraObjectData::ClearRegularWeakReferenceImpl() noexcept {
    assertNotCRT();
    auto *object = GetBaseObject();
    // Not using `mm::SetHeapRef here`, because this code is called during sweep phase by the GC thread,
    // and so cannot affect marking.
    // TODO: Asserts on the above?
    weakReferenceOrBaseObject_ = object;
}

mm::ExtraObjectData::~ExtraObjectData() {
    auto* weakReference = weakReferenceOrBaseObject_.load(std::memory_order_relaxed);
    if (hasPointerBits(weakReference, WEAK_REF_TAG)) {
        weakReference = clearPointerBits(weakReference, WEAK_REF_TAG);
    } else {
        weakReference = nullptr;
    }
    RuntimeAssert(weakReference == nullptr, "ExtraObjectData %p must have cleared weak reference %p", this, weakReference);

#if defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)
    auto* associatedObject = associatedObject_.load(std::memory_order_relaxed);
    RuntimeAssert(associatedObject == nullptr, "ExtraObjectData %p must have cleared associated object %p", this, associatedObject);
#endif
}
