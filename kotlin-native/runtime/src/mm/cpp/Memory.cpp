/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "Memory.h"
#include "Common.h"
#include <stack>
#include "MemoryPrivate.hpp"

#include "Allocator.hpp"
#include "CallsChecker.hpp"
#include "DisallowSafepointScope.h"
#include "Exceptions.h"
#include "ExternalRCRef.hpp"
#include "ExtraObjectData.hpp"
#include "GC.hpp"
#include "GlobalsRegistry.hpp"
#include "KAssert.h"
#include "MemoryManagerSwitch.hpp"
#include "Natives.h"
#include "ObjectOps.hpp"
#include "Porting.h"
#include "ReferenceOps.hpp"
#include "Runtime.h"
#include "SafePoint.hpp"
#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"
#include "ThreadState.hpp"
#include "MemoryDump.hpp"
#ifdef KONAN_OHOS
#include "dfx/heap/DfxHeapSampler.h"
#endif
#include "CRTFastpathUtils.hpp"

#ifdef ENABLE_CRT
#include "crt/cpp/CRTRuntime.hpp"
#include "crt/cpp/HeapInterface.hpp"
#endif


using namespace kotlin;

#if defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)

PERFORMANCE_INLINE void* ObjHeader::GetAssociatedObject() const {
    auto metaObject = meta_object_or_null();
    if (metaObject == nullptr) {
        return nullptr;
    }
    return mm::ExtraObjectData::FromMetaObjHeader(metaObject).AssociatedObject().load(std::memory_order_acquire);
}

PERFORMANCE_INLINE void ObjHeader::SetAssociatedObject(void* obj) {
    auto& extraObject = mm::ExtraObjectData::FromMetaObjHeader(meta_object());
#ifdef KONAN_OBJC_INTEROP
    // TODO: Consider additional filtering based on types:
    //       * have some kind of an allowlist that can be populated by the user
    //         to specify that objects of these types must be finalized only on
    //         the main thread.
    //       * prepopulate it for the system frameworks.
    //       * if that were to be done at runtime, library authors could register
    //         their types in a library initialization code.
    if (pthread_main_np() == 1) {
        extraObject.setFlag(mm::ExtraObjectData::FLAGS_RELEASE_ON_MAIN_QUEUE);
    }
#endif
    return extraObject.AssociatedObject().store(obj, std::memory_order_release);
}

PERFORMANCE_INLINE void* ObjHeader::CasAssociatedObject(void* expectedObj, void* obj) {
    auto& extraObject = mm::ExtraObjectData::FromMetaObjHeader(meta_object());
    bool success = extraObject.AssociatedObject().compare_exchange_strong(expectedObj, obj);
    (void)success;
#ifdef KONAN_OBJC_INTEROP
    // TODO: Consider additional filtering outlined above.
    if (success && pthread_main_np() == 1) {
        extraObject.setFlag(mm::ExtraObjectData::FLAGS_RELEASE_ON_MAIN_QUEUE);
    }
#endif
    return expectedObj;
}

#endif // defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)

// static
MetaObjHeader* ObjHeader::createMetaObject(ObjHeader* object) {
    return mm::ExtraObjectData::Install(object).AsMetaObjHeader();
}

// static
void ObjHeader::destroyMetaObject(ObjHeader* object) {
    RuntimeAssert(object->has_meta_object(), "Object must have a meta object set");
    auto &extraObject = *mm::ExtraObjectData::Get(object);
    alloc::destroyExtraObjectData(extraObject);
}

ALWAYS_INLINE bool isPermanentOrFrozen(const ObjHeader* obj)
{
    return obj->permanent();
}

extern "C" MemoryState* InitMemory() {
    mm::waitGlobalDataInitialized();
    return mm::ToMemoryState(mm::ThreadRegistry::Instance().RegisterCurrentThread());
}

void kotlin::initGlobalMemory() noexcept {
    mm::GlobalData::init();
}

extern "C" void DeinitMemory(MemoryState* state) {
    // We need the native state to avoid a deadlock on unregistering the thread.
    // The deadlock is possible if we are in the runnable state and the GC already locked
    // the thread registery and waits for threads to suspend or go to the native state.
    AssertThreadState(state, ThreadState::kNative);
    auto* node = mm::FromMemoryState(state);
    checkUseCRT<CheckMode::Slow>([&] {
        node->Get()->ClearThreadHolder();
    });
    if (!konan::isOnThreadExitNotSetOrAlreadyStarted()) {
        // we can clear reference in advance, as Unregister function can't use it anyway
        mm::ThreadRegistry::ClearCurrentThreadData();
    }
    mm::ThreadRegistry::Instance().Unregister(node);
}

extern "C" void ClearMemoryForTests(MemoryState* state) {
    state->GetThreadData()->ClearForTests();
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW OBJ_GETTER(AllocInstance, const TypeInfo* typeInfo) {
#ifdef KONAN_OHOS
    // SR003: sampled allocation profiling. One relaxed load plus a counter increment on the hot path; the
    // stack is unwound only when the sampling window is hit, and only while a KMPMemory session enabled it.
    kotlin::dfx::heap::DfxHeapSampler::instance().noteAllocation();
#endif
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    RETURN_RESULT_OF(mm::AllocateObject, threadData, typeInfo);
}

HAS_SAFEPOINT
extern "C" OBJ_GETTER(AllocArrayInstance, const TypeInfo* typeInfo, int32_t elements) {
    if (elements < 0) {
        ThrowIllegalArgumentException();
    }
#ifdef KONAN_OHOS
    // SR003: allocation sampling; the same sampler and density as AllocInstance.
    kotlin::dfx::heap::DfxHeapSampler::instance().noteAllocation();
#endif
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    RETURN_RESULT_OF(mm::AllocateArray, threadData, typeInfo, static_cast<uint32_t>(elements));
}

#if KONAN_OHOS
HAS_SAFEPOINT
extern "C" ALWAYS_INLINE OBJ_GETTER(AllocStringInstance, int32_t elements) {
    if (elements < 0 || elements >= INT32_MAX) RETURN_OBJ(nullptr);
    ArrayHeader* array = AllocArrayInstance(theStringTypeInfo, elements + 1, OBJ_RESULT)->array();
    KChar* c = CharArrayAddressOfElementAt(array, elements);
    *c = static_cast<KChar>(0);
    array->count_ -= 1;
    RETURN_OBJ(array->obj());
}
#endif

HAS_SAFEPOINT
extern "C" ALWAYS_INLINE RUNTIME_NOTHROW OBJ_GETTER(AllocInstanceForCI, const TypeInfo* typeInfo) {
    RETURN_RESULT_OF(AllocInstance, typeInfo);
}

HAS_SAFEPOINT
extern "C" NO_INLINE OBJ_GETTER(AllocArrayInstanceForCI, const TypeInfo* typeInfo, int32_t elements) {
    RETURN_RESULT_OF(AllocArrayInstance, typeInfo, elements);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void RegisterGlobal(ObjHeader** location) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    mm::GlobalsRegistry::Instance().RegisterStorageForGlobal(threadData, location);
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW ObjHeader *ReadHeapRef(ObjHeader** location, ObjHeader* thisPtr) {
    // Barrier dispatch (CRT vs CMS, fast vs slow path) is fully encapsulated in
    // RefFieldAccessor::load → loadWithBarrier (see ReferenceOps.cpp). Don't
    // duplicate the x28 rb-bit check here — that previously bypassed the
    // barrier under CRT because the slow path also went through DirectRefAccessor
    // which wasn't actually wired to BaseRuntime::ReadBarrier in any meaningful way.
    return mm::RefFieldAccessor{location, thisPtr}.load();
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW ObjHeader* ReadVolatileHeapRef(ObjHeader** location, ObjHeader* thisPtr) {
    return mm::RefFieldAccessor{location, thisPtr}.loadAtomic(std::memory_order_seq_cst);
}

// Ported from upstream 33af2848b3c: globals get their own access path so
// barrier dispatch can route through RefAccessor<Global>::beforeStore →
// BaseRuntime::WriteRoot instead of pretending to be a heap ref with
// thisPtr==NULL. The Kotlin codegen emits these for `var`/`val` declared at
// file or singleton scope.
HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW ObjHeader* ReadStaticRef(ObjHeader** location) {
    return mm::GlobalRefAccessor{location}.load();
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW ObjHeader* ReadVolatileStaticRef(ObjHeader** location) {
    return mm::GlobalRefAccessor{location}.loadAtomic(std::memory_order_seq_cst);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void ZeroHeapRef(ObjHeader** location, ObjHeader* thisPtr) {
    mm::RefFieldAccessor{location, thisPtr} = nullptr;
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void ZeroArrayRefs(ArrayHeader* array) {
    for (uint32_t index = 0; index < array->count_; ++index) {
        ObjHeader** location = ArrayAddressOfElementAt(array, index);
        mm::RefFieldAccessor{location, array->obj()} = nullptr;
    }
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void ZeroStackRef(ObjHeader** location) {
    mm::StackRefAccessor{location} = nullptr;
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void UpdateStackRef(ObjHeader** location, const ObjHeader* object) {
    mm::StackRefAccessor{location} = const_cast<ObjHeader*>(object);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void UpdateHeapRef(
    ObjHeader** location, const ObjHeader* object, ObjHeader* thisPtr) {
    mm::RefFieldAccessor{location, thisPtr} = const_cast<ObjHeader*>(object);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void UpdateVolatileHeapRef(
    ObjHeader** location, const ObjHeader* object, ObjHeader* thisPtr) {
    mm::RefFieldAccessor{location, thisPtr}.storeAtomic(const_cast<ObjHeader*>(object), std::memory_order_seq_cst);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW OBJ_GETTER(
    CompareAndSwapVolatileHeapRef, ObjHeader** location, ObjHeader* expectedValue, ObjHeader* newValue,
    ObjHeader* thisPtr) {
    ObjHeader* actual = expectedValue;
    mm::RefFieldAccessor{location, thisPtr}.compareAndExchange(actual, newValue, std::memory_order_seq_cst);
    RETURN_OBJ(actual);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW bool CompareAndSetVolatileHeapRef(
    ObjHeader** location, ObjHeader* expectedValue, ObjHeader* newValue, ObjHeader* thisPtr) {
    return mm::RefFieldAccessor{location, thisPtr}.compareAndExchange(
        expectedValue, newValue, std::memory_order_seq_cst);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW OBJ_GETTER(
    GetAndSetVolatileHeapRef, ObjHeader** location, ObjHeader* newValue, ObjHeader* thisPtr) {
    RETURN_OBJ((mm::RefFieldAccessor{location, thisPtr}.exchange(newValue, std::memory_order_seq_cst)));
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void UpdateStaticRef(ObjHeader** location, const ObjHeader* object) {
    mm::GlobalRefAccessor{location} = const_cast<ObjHeader*>(object);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void UpdateVolatileStaticRef(
    ObjHeader** location, const ObjHeader* object) {
    mm::GlobalRefAccessor{location}.storeAtomic(const_cast<ObjHeader*>(object), std::memory_order_seq_cst);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW OBJ_GETTER(
    CompareAndSwapVolatileStaticRef, ObjHeader** location, ObjHeader* expectedValue, ObjHeader* newValue) {
    ObjHeader* actual = expectedValue;
    mm::GlobalRefAccessor{location}.compareAndExchange(actual, newValue, std::memory_order_seq_cst);
    RETURN_OBJ(actual);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW bool CompareAndSetVolatileStaticRef(
    ObjHeader** location, ObjHeader* expectedValue, ObjHeader* newValue) {
    return mm::GlobalRefAccessor{location}.compareAndExchange(expectedValue, newValue, std::memory_order_seq_cst);
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW OBJ_GETTER(
    GetAndSetVolatileStaticRef, ObjHeader** location, ObjHeader* newValue) {
    RETURN_OBJ(mm::GlobalRefAccessor{location}.exchange(newValue, std::memory_order_seq_cst));
}

NO_SAFEPOINT
extern "C" ALWAYS_INLINE RUNTIME_NOTHROW void UpdateReturnRef(ObjHeader** returnSlot, const ObjHeader* object) {
    UpdateStackRef(returnSlot, object);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void EnterFrame(ObjHeader** start, int parameters, int count) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->shadowStack().EnterFrame(start, parameters, count);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void LeaveFrame(ObjHeader** start, int parameters, int count) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->shadowStack().LeaveFrame(start, parameters, count);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void SetCurrentFrame(ObjHeader** start) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->shadowStack().SetCurrentFrame(start);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW FrameOverlay* getCurrentFrame() {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    return threadData->shadowStack().getCurrentFrame();
}

NO_SAFEPOINT
extern "C" PERFORMANCE_INLINE RUNTIME_NOTHROW void CheckCurrentFrame(ObjHeader** frame) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    return threadData->shadowStack().checkCurrentFrame(reinterpret_cast<FrameOverlay*>(frame));
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void AddTLSRecord(MemoryState* memory, void** key, int size) {
    auto* threadData = memory->GetThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->tls().AddRecord(key, size);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void CommitTLSStorage(MemoryState* memory) {
    auto* threadData = memory->GetThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->tls().Commit();
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void ClearTLS(MemoryState* memory) {
    auto* threadData = memory->GetThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    threadData->tls().Clear();
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW ObjHeader** LookupTLS(void** key, int index) {
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    AssertThreadState(threadData, ThreadState::kRunnable);
    return threadData->tls().Lookup(key, index);
}

extern "C" RUNTIME_NOTHROW void Kotlin_Pinned_GCPin(ObjHeader*, ObjHeader* obj) {
    checkUseCRT<CheckMode::Slow>([obj] { CRT_Pin(obj); });
}

extern "C" RUNTIME_NOTHROW void Kotlin_Pinned_GCUnpin(ObjHeader*, ObjHeader* obj) {
    checkUseCRT<CheckMode::Slow>([obj] { CRT_UnPin(obj); });
}

HAS_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_collect(ObjHeader*) {
    checkUseCRT<CheckMode::Slow>([] {
        auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
        threadData->RuntimeSetLastFrame();
        // sync GC, be consistent with `scheduleAndWaitFinalized`
        common::BaseRuntime::RequestGC(common::GCReason::GC_REASON_FORCE, false, common::GCType::GC_TYPE_FULL);
        // A plain @SymbolName import reaches here through Kotlin_K2NStub in kNative, where x28
        // is not the CRT TLS. The stub's switch back to kRunnable reloads x28, so only refresh it
        // when called in kRunnable (the @GCUnsafeCall path of GC.collect()).
        if (threadData->state() == ThreadState::kRunnable) {
            common::UpdateThreadLocalDataReg();
        }
    }, [] {
#ifdef ENABLE_STACKMAP
        // ON keeps the AssertThreadState check; OFF drops it to match baseline.
        auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
        AssertThreadState(threadData, ThreadState::kRunnable);
#endif
        mm::GlobalData::Instance().gcScheduler().scheduleAndWaitFinalized();
    });
}

HAS_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_schedule(ObjHeader*) {
    // Asynchronous scheduling is a no-op under CMC (CRT GC::Schedule returns
    // epoch 0). Avoid entering the Native scheduler state in CRT mode;
    // synchronous collection and user GC use the direct CRT request API.
    checkNotCRT<CheckMode::Slow>(
            [] { mm::GlobalData::Instance().gcScheduler().schedule(); });
}

#ifdef ENABLE_CRT
namespace {
// RAII GC ownership so a dump exception cannot leave isGcStarted_ stuck.
class ScopedGCOwnership {
public:
    ScopedGCOwnership() { common::BaseRuntime::EnterGCCriticalSection(); }
    ~ScopedGCOwnership() { common::BaseRuntime::ExitGCCriticalSection(); }
    ScopedGCOwnership(const ScopedGCOwnership&) = delete;
    ScopedGCOwnership& operator=(const ScopedGCOwnership&) = delete;
};
} // namespace
#endif

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpMemory(ObjHeader*, int fd) {
    mm::DumpGuard dumpGuard;
    if (!dumpGuard) { return false; }
#ifdef ENABLE_CRT
    return checkUseCRT<CheckMode::Slow>(
        [fd] {
            // Pin the Kotlin caller frame before the saferegion: lastFrameInfo is empty
            // while this thread runs native dump code, so a concurrent GC would skip
            // stack roots and free objects still referenced from the Kotlin stack.
            if (auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData()) {
                threadData->RuntimeSetLastFrame();
            }
            // CRT path: RAII saferegion + STW (LIBCRT_STANDALONE fixes VLOG symbol mismatch).
            Kotlin_initRuntimeIfNeeded();
            bool success;
            {
                common::ScopedEnterSaferegion enterSafe(false);
                ScopedGCOwnership gcOwnership;
                common::STWParam stwParam { .stwReason = "Kotlin HeapDump" };
                common::ScopedStopTheWorld stw(stwParam);
                success = mm::DumpMemory(fd);
            }
            // Releasing GC ownership lets a waiting cycle advance this thread's phase while it
            // is still in the saferegion, and leaving the saferegion restores the x28 saved
            // before that change, so reload the read-barrier bit before returning to Kotlin.
            common::UpdateThreadLocalDataReg();
            return success;
        },
        [fd] {
            // CMS path: original STW protocol.
            auto mainGCLock = mm::GlobalData::Instance().gc().gcLock();
            auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
            threadData->suspensionData().requestThreadsSuspension("Memory dump");
            CallsCheckerIgnoreGuard guard;
            mm::WaitForThreadsSuspension();
            bool success = mm::DumpMemory(fd);
            mm::ResumeThreads();
            return success;
        }
    );
#else
    // CMS-only path when CRT is not enabled at compile time.
    auto mainGCLock = mm::GlobalData::Instance().gc().gcLock();

    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    threadData->suspensionData().requestThreadsSuspension("Memory dump");
    CallsCheckerIgnoreGuard guard;
    // We're in the runnable state, but everything else (including the GC thread) will be suspended.
    // It's fine to wait for that suspension and execute long-running operations (I/O) here.
    mm::WaitForThreadsSuspension();
    bool success = mm::DumpMemory(fd);
    mm::ResumeThreads();
    return success;
#endif
}

namespace {

// Same STW protocol as dumpMemory above, but the caller already holds mm::DumpGuard. Returns 0 when
// another GC holds the lock (LOCK_BUSY), 1 on success and -1 on a failed dump, so the non-blocking
// SR007 tryDumpMemory entry never waits.
int DumpMemoryWithStw(int fd) {
#ifdef ENABLE_CRT
    return checkUseCRT<CheckMode::Slow>(
        [fd] {
            if (auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData()) {
                threadData->RuntimeSetLastFrame();
            }
            Kotlin_initRuntimeIfNeeded();
            common::ScopedEnterSaferegion enterSafe(false);
            ScopedGCOwnership gcOwnership;
            common::STWParam stwParam { .stwReason = "Kotlin HeapDump (try)" };
            common::ScopedStopTheWorld stw(stwParam);
            return mm::DumpMemory(fd) ? 1 : -1;
        },
        [fd] {
            // tryGcLock: DumpGuard only excludes other dumps, so a plain gcLock() would wait for a
            // running GC instead of reporting LOCK_BUSY as the interface promises.
            auto mainGCLock = mm::GlobalData::Instance().gc().tryGcLock();
            if (!mainGCLock) {
                return 0;
            }
            auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
            threadData->suspensionData().requestThreadsSuspension("Memory dump (try)");
            CallsCheckerIgnoreGuard guard;
            mm::WaitForThreadsSuspension();
            bool success = mm::DumpMemory(fd);
            mm::ResumeThreads();
            return success ? 1 : -1;
        }
    );
#else
    auto mainGCLock = mm::GlobalData::Instance().gc().tryGcLock();
    if (!mainGCLock) {
        return 0;
    }
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    threadData->suspensionData().requestThreadsSuspension("Memory dump (try)");
    CallsCheckerIgnoreGuard guard;
    mm::WaitForThreadsSuspension();
    bool success = mm::DumpMemory(fd);
    mm::ResumeThreads();
    return success ? 1 : -1;
#endif
}

#ifdef ENABLE_CRT
// CRT path: RAII saferegion + STW (LIBCRT_STANDALONE fixes the VLOG symbol mismatch).
// The saferegion/STW symbols exist only in the CRT build, so the definition must be guarded:
// Android and the other non-CRT targets call dumpAsyncViaCms only.
bool dumpAsyncViaCrt(int fd, bool isStrip, bool allowParallel) {
    // Same frame pin as dumpMemory before entering the saferegion.
    if (auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData()) {
        threadData->RuntimeSetLastFrame();
    }
    Kotlin_initRuntimeIfNeeded();
    bool success;
    {
        common::ScopedEnterSaferegion enterSafe(false);
        // Wait out in-flight CMC so the forked dump child sees a quiescent heap.
        ScopedGCOwnership gcOwnership;
        common::STWParam stwParam { .stwReason = "Kotlin HeapDump Async" };
        common::ScopedStopTheWorld stw(stwParam);
        success = mm::DumpMemoryAsync(fd, isStrip, allowParallel);
    }
    // Same x28 reload as dumpMemory.
    common::UpdateThreadLocalDataReg();
    return success;
}
#endif

// CMS path. On OHOS the forked child owns a frozen snapshot, so the parent does not wait for a
// CMS stop-the-world (it hangs when a Kotlin thread is blocked in native code, e.g. the x64
// emulator); the child has a watchdog, so a corrupted snapshot only fails that dump.
bool dumpAsyncViaCms(int fd, bool isStrip, bool allowParallel) {
    auto mainGCLock = mm::GlobalData::Instance().gc().gcLock();
#ifdef KONAN_OHOS
    // OHOS keeps the GC lock even though it skips the CMS STW: the lock excludes a runtime GC
    // during the fork, which keeps the frozen address-space snapshot consistent.
    static_cast<void>(mainGCLock);
    return mm::DumpMemoryAsync(fd, isStrip, allowParallel);
#else
    auto* threadData = mm::ThreadRegistry::Instance().CurrentThreadData();
    threadData->suspensionData().requestThreadsSuspension("Memory dump async");
    CallsCheckerIgnoreGuard guard;
    mm::WaitForThreadsSuspension();
    bool success = mm::DumpMemoryAsync(fd, isStrip, allowParallel);
    mm::ResumeThreads();
    return success;
#endif
}

bool dumpMemoryAsyncWithParallel(int fd, bool isStrip, bool allowParallel) {
    mm::DumpGuard dumpGuard;
    if (!dumpGuard) { return false; }
#ifdef ENABLE_CRT
    return checkUseCRT<CheckMode::Slow>(
        [fd, isStrip, allowParallel] { return dumpAsyncViaCrt(fd, isStrip, allowParallel); },
        [fd, isStrip, allowParallel] { return dumpAsyncViaCms(fd, isStrip, allowParallel); });
#else
    return dumpAsyncViaCms(fd, isStrip, allowParallel);
#endif
}

} // namespace

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpMemoryAsync(ObjHeader*, int fd, bool isStrip) {
    return dumpMemoryAsyncWithParallel(fd, isStrip, /*allowParallel=*/true);
}

bool kotlin::mm::DumpMemoryAsyncGuarded(int fd, bool isStrip, bool allowParallel) noexcept {
    return dumpMemoryAsyncWithParallel(fd, isStrip, allowParallel);
}

// SR007 non-blocking dump: 0 = lock busy, 1 = success, -1 = dump failed.
extern "C" RUNTIME_NOTHROW int Kotlin_native_runtime_Debugging_tryDumpMemory(ObjHeader*, int fd) {
    mm::DumpGuard dumpGuard;
    if (!dumpGuard) {
        return 0;
    }
    return DumpMemoryWithStw(fd);
}

// SR007: KN dump object id == ObjHeader* address. The first argument is the Debugging receiver,
// the second is the Kotlin argument.
extern "C" RUNTIME_NOTHROW KLong Kotlin_native_runtime_Debugging_getObjectAddress(KConstRef /*thiz*/,
    KConstRef object) {
    return static_cast<KLong>(reinterpret_cast<uintptr_t>(object));
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setTuneThreshold(ObjHeader*, KBoolean value) {
    mm::GlobalData::Instance().gcScheduler().config().autoTune = value;
}

NO_SAFEPOINT
extern "C" KBoolean Kotlin_native_internal_GC_getTuneThreshold(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().autoTune.load();
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_internal_GC_getRegularGCIntervalMicroseconds(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().regularGcIntervalMicroseconds.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setRegularGCIntervalMicroseconds(ObjHeader*, KLong value) {
    RuntimeAssert(value >= 0, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().regularGcIntervalMicroseconds = value;
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_internal_GC_getTargetHeapBytes(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().targetHeapBytes.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setTargetHeapBytes(ObjHeader*, KLong value) {
    RuntimeAssert(value >= 0, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().targetHeapBytes = value;
}

NO_SAFEPOINT
extern "C" KDouble Kotlin_native_internal_GC_getTargetHeapUtilization(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().targetHeapUtilization.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setTargetHeapUtilization(ObjHeader*, KDouble value) {
    RuntimeAssert(value > 0 && value <= 1, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().targetHeapUtilization = value;
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_internal_GC_getMaxHeapBytes(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().maxHeapBytes.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setMaxHeapBytes(ObjHeader*, KLong value) {
    RuntimeAssert(value >= 0, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().maxHeapBytes = value;
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_internal_GC_getMinHeapBytes(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().minHeapBytes.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setMinHeapBytes(ObjHeader*, KLong value) {
    RuntimeAssert(value >= 0, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().minHeapBytes = value;
}

NO_SAFEPOINT
extern "C" KDouble Kotlin_native_internal_GC_getHeapTriggerCoefficient(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().heapTriggerCoefficient.load();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setHeapTriggerCoefficient(ObjHeader*, KDouble value) {
    RuntimeAssert(value > 0 && value <= 1, "Must be handled by the caller");
    mm::GlobalData::Instance().gcScheduler().config().heapTriggerCoefficient = value;
}

NO_SAFEPOINT
extern "C" KBoolean Kotlin_native_internal_GC_getPauseOnTargetHeapOverflow(ObjHeader*) {
    return mm::GlobalData::Instance().gcScheduler().config().mutatorAssists();
}

NO_SAFEPOINT
extern "C" void Kotlin_native_internal_GC_setPauseOnTargetHeapOverflow(ObjHeader*, KBoolean value) {
    mm::GlobalData::Instance().gcScheduler().config().setMutatorAssists(value);
}

NO_SAFEPOINT
extern "C" KBoolean Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_isAvailable(ObjHeader* gc) {
    return mm::GlobalData::Instance().allocator().mainThreadFinalizerProcessorAvailable();
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_getMaxTimeInTask(ObjHeader* gc) {
    KLong result;
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor([&](auto& config) noexcept -> void {
        result = std::chrono::duration_cast<std::chrono::microseconds>(config.maxTimeInTask).count();
    });
    return result;
}

NO_SAFEPOINT
extern "C" void Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_setMaxTimeInTask(ObjHeader* gc, KLong value) {
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor(
            [=](auto& config) noexcept -> void { config.maxTimeInTask = std::chrono::microseconds(value); });
}

NO_SAFEPOINT
extern "C" KLong Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_getMinTimeBetweenTasks(ObjHeader* gc) {
    KLong result;
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor([&](auto& config) noexcept -> void {
        result = std::chrono::duration_cast<std::chrono::microseconds>(config.minTimeBetweenTasks).count();
    });
    return result;
}

NO_SAFEPOINT
extern "C" void Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_setMinTimeBetweenTasks(ObjHeader* gc, KLong value) {
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor(
            [=](auto& config) noexcept -> void { config.minTimeBetweenTasks = std::chrono::microseconds(value); });
}

NO_SAFEPOINT
extern "C" KULong Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_getBatchSize(ObjHeader* gc) {
    KULong result;
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor(
            [&](auto& config) noexcept -> void { result = config.batchSize; });
    return result;
}

NO_SAFEPOINT
extern "C" void Kotlin_native_runtime_GC_MainThreadFinalizerProcessor_setBatchSize(ObjHeader* gc, KULong value) {
    mm::GlobalData::Instance().allocator().configureMainThreadFinalizerProcessor(
            [=](auto& config) noexcept -> void { config.batchSize = value; });
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW void PerformFullGC(MemoryState* memory) {
    checkUseCRT<CheckMode::Slow>([&] {
        common::BaseRuntime::RequestGC(common::GCReason::GC_REASON_USER, false, common::GCType::GC_TYPE_FULL);
        common::UpdateThreadLocalDataReg(memory->GetThreadData()->GetThreadHolder());
    }, [] {
        mm::GlobalData::Instance().gcScheduler().scheduleAndWaitFinalized();
    });
}

// Used in C export.
NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW mm::RawExternalRCRef* CreateStablePointer(ObjHeader* object) {
    AssertThreadState(ThreadState::kRunnable);
    return mm::createRetainedExternalRCRef(object);
}

// Used in C export.
NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void DisposeStablePointer(mm::RawExternalRCRef* pointer) {
    // Can be safely called in any thread state.
    mm::releaseExternalRCRef(pointer);
    mm::disposeExternalRCRef(pointer);
}

// Used in C export.
NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW OBJ_GETTER(DerefStablePointer, mm::RawExternalRCRef* pointer) {
    AssertThreadState(ThreadState::kRunnable);
    RETURN_OBJ(mm::dereferenceExternalRCRef(pointer));
}

// it would be inlined manually in RemoveRedundantSafepointsPass
HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW NO_INLINE RUNTIME_EXPORT void Kotlin_mm_safePointFunctionPrologue() {
    mm::safePoint();
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW CODEGEN_INLINE_POLICY RUNTIME_EXPORT void Kotlin_mm_safePointWhileLoopBody() {
    mm::safePoint();
}

#if KONAN_OHOS && defined(__x86_64__)
// Record the caller of the state switch, whose frame stays live during the native call.
HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNativeWithStackAnchor() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kNative);
    const auto* frame = static_cast<const mm::FrameAddress*>(__builtin_frame_address(0));
    thread_dump::setNativeStackAnchor(reinterpret_cast<uintptr_t>(frame->prevThreadState),
                                      reinterpret_cast<uintptr_t>(__builtin_return_address(0)));
}
#endif

HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNative() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kNative);
}

HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNativeWithoutUpdateLastFrame() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kNative, false, false);
}

HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNative_debug() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kNative);
}

HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateRunnable() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kRunnable);
}

HAS_SAFEPOINT
extern "C" NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateRunnable_debug() {
    SwitchThreadState(mm::ThreadRegistry::Instance().CurrentThreadData(), ThreadState::kRunnable);
}

static thread_local std::stack<common::CallToFFixedX28> globalX28Guard;
ALWAYS_INLINE extern "C" RUNTIME_NOTHROW void SaveX28() noexcept {
    globalX28Guard.emplace();
}

ALWAYS_INLINE extern "C" RUNTIME_NOTHROW void RestoreX28() noexcept {
    if (globalX28Guard.empty()) {
        RuntimeLogInfo({kTagGC}, "unmatched x28 restore");
        RuntimeAssert(false, "try to restore x28 with non-saved value");
        return;
    }
    globalX28Guard.pop();
}


MemoryState* kotlin::mm::GetMemoryState() noexcept {
    return ToMemoryState(ThreadRegistry::Instance().CurrentThreadDataNode());
}

bool kotlin::mm::IsCurrentThreadRegistered() noexcept {
    return ThreadRegistry::IsCurrentThreadRegistered();
}

PERFORMANCE_INLINE kotlin::CalledFromNativeGuard::CalledFromNativeGuard(bool reentrant) noexcept : reentrant_(reentrant) {
    Kotlin_initRuntimeIfNeeded();
    thread_ = mm::GetMemoryState();
#if KONAN_OHOS && defined(__x86_64__)
    if (GetThreadState(thread_) == ThreadState::kNative) {
        thread_dump::pushNativeStackAnchor();
    }
#endif
    oldState_ = SwitchThreadState(thread_, ThreadState::kRunnable, reentrant_);
}

RUNTIME_NOTHROW extern "C" void Kotlin_processObjectInMark(void* state, ObjHeader* object) {
    gc::GC::processObjectInMark(state, object);
}

RUNTIME_NOTHROW extern "C" void Kotlin_processArrayInMark(void* state, ObjHeader* object) {
    gc::GC::processArrayInMark(state, object->array());
}

RUNTIME_NOTHROW extern "C" void Kotlin_processEmptyObjectInMark(void* state, ObjHeader* object) {
    // Empty object. Nothing to do.
    // TODO: Try to generate it in the code generator.
}

// Defined in WeakPrivate.kt (@ExportForCppRuntime).
HAS_SAFEPOINT
extern "C" EXPORT_FOR_CPP_RUNTIME_DECL OBJ_GETTER(makePermanentWeakReferenceImpl, ObjHeader*);
extern "C" OBJ_GETTER(makeObjCWeakReferenceImpl, void*);
#if KONAN_OHOS
extern "C" OBJ_GETTER(makeArkWeakReferenceImpl, ObjHeader*);
#endif

HAS_SAFEPOINT
#if !KONAN_OHOS
RUNTIME_NOTHROW
#endif
extern "C" OBJ_GETTER(Konan_getWeakReferenceImpl, ObjHeader* referred) {
    if (referred->permanent()) {
        RETURN_RESULT_OF(makePermanentWeakReferenceImpl, referred);
    }
#if KONAN_OBJC_INTEROP
    if (IsInstanceInternal(referred, theObjCObjectWrapperTypeInfo)) {
        RETURN_RESULT_OF(makeObjCWeakReferenceImpl, referred->GetAssociatedObject());
    }
#endif // KONAN_OBJC_INTEROP
#if KONAN_OHOS
    if (IsInstanceInternal(referred, theArkWeakableTypeInfo)) {
        RETURN_RESULT_OF(makeArkWeakReferenceImpl, referred);
    }
#endif // KONAN_OHOS
    RETURN_RESULT_OF(mm::createRegularWeakReferenceImpl, referred);
}

NO_SAFEPOINT
RUNTIME_NOTHROW extern "C" void DisposeRegularWeakReferenceImpl(ObjHeader* weakRef) {
    mm::disposeRegularWeakReferenceImpl(weakRef);
}

void kotlin::OnMemoryAllocation(size_t totalAllocatedBytes) noexcept {
    mm::GlobalData::Instance().gcScheduler().setAllocatedBytes(totalAllocatedBytes);
}

void kotlin::initObjectPool() noexcept {
    alloc::initObjectPool();
}

void kotlin::compactObjectPoolInCurrentThread() noexcept {
    alloc::compactObjectPoolInCurrentThread();
}

#ifndef ENABLE_CRT
// With CRT enabled these live in the crt module, see Memory.h.
void CRT_Pin(const void* obj)
{
    if (common::IsHeapAddress(obj)) {
        common::BaseObjectPinned(reinterpret_cast<common::BaseObject*>(const_cast<void*>(obj)));
    }
}

void CRT_UnPin(const void* obj)
{
    if (common::IsHeapAddress(obj)) {
        common::BaseObjectUnPinned(reinterpret_cast<common::BaseObject*>(const_cast<void*>(obj)));
    }
}
#endif
