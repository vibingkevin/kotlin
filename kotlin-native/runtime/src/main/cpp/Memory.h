/*
 * Copyright 2010-2018 JetBrains s.r.o.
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

#ifndef RUNTIME_MEMORY_H
#define RUNTIME_MEMORY_H

#include <utility>
#include <std_support/Atomic.hpp>

#include "Alignment.hpp"
#include "DisallowSafepointScope.h"
#include "KAssert.h"
#include "Common.h"
#include "TypeInfo.h"
#include "PointerBits.h"
#include "MemoryManagerSwitch.hpp"
#include "CRTFastpathUtils.hpp"
#include "Utils.hpp"

#ifdef KONAN_OHOS
#include <deviceinfo.h>

#include "memory_trace.h"

#ifndef OHOS_RESTRACE_MIN_API
#define OHOS_RESTRACE_MIN_API 21
#endif
#endif

constexpr uintptr_t kKotlinObjectTagMask = (1u << 2) - 1;
#if KONAN_NEED_SMALL_BINARY
#define CODEGEN_INLINE_POLICY NO_INLINE
#else
#define CODEGEN_INLINE_POLICY ALWAYS_INLINE
#endif

#ifdef ENABLE_STACKMAP
// Bit 59 is KNStateWord::kValidBit. Clear the full high tag area before
// dereferencing TypeInfo/ExtraObjectData pointers; keep low Kotlin object tags
// separate so heap/stack/permanent classification does not observe kValidBit.
constexpr uintptr_t kImmTypeInfoMask = sizeof(uintptr_t) == sizeof(uint64_t)
        ? static_cast<uintptr_t>(0x0000fffffffffffcULL)
        : ~kKotlinObjectTagMask;
#else
constexpr uintptr_t kImmTypeInfoMask = ~kKotlinObjectTagMask;
#endif

typedef enum : uintptr_t {
    OBJECT_TAG_HEAP = 0,
    OBJECT_TAG_PERMANENT = 1, // Must match to permanentTag() in Kotlin.
    OBJECT_TAG_STACK = 3,
    KOTLIN_OBJECT_TAG_MASK = kKotlinObjectTagMask,
    // Keep in sync with immTypeInfoMask in Kotlin.
    OBJECT_TAG_MASK = ~kImmTypeInfoMask
} ObjectTag;

// Tag bits to strip from typeInfoOrMeta_ to recover a dereferenceable pointer.
// Without HWASan this is OBJECT_TAG_MASK, unchanged. Under HWASan KNStateWord::valid
// moves to bit 2 (see TypeInfo.h) so the mask must reach the low 3 bits, and kNative
// must additionally keep the top byte, which holds the HWASan/MTE tag of a
// std-allocated meta object -- clearing it would break the ->typeInfo_ shadow check.
// Both globals are app-emitted constants, so this folds per app at link time.
ALWAYS_INLINE inline uintptr_t objectTagMask() noexcept {
    if (!kotlin::compiler::isHwasanEnabled()) return static_cast<uintptr_t>(OBJECT_TAG_MASK);
    return checkUseCRT<CheckMode::Slow>(
            [] { return static_cast<uintptr_t>(0xffff000000000007ULL); },
            [] { return static_cast<uintptr_t>(0x0000000000000007ULL); });
}

struct ArrayHeader;
struct MetaObjHeader;

template <typename T> class KHandle;

// Header of every object.
#define OBJ_HEADER_FIELDS \
  TypeInfo* typeInfoOrMeta_;

struct ObjHeader {
  OBJ_HEADER_FIELDS

  // Returns `nullptr` if it's not a meta object.
  static MetaObjHeader* AsMetaObject(TypeInfo* typeInfo) noexcept {
      // objectTagMask() already clears the top 16 bits, except under kNative+HWASan
      // where the top byte is the HWASan tag and must survive (TBI resolves it on
      // deref), so the extra `& 0xffffffffffff` this used to do is both redundant
      // and wrong there.
      auto* typeInfoOrMeta = clearPointerBits(typeInfo, objectTagMask());
      if (typeInfoOrMeta != typeInfoOrMeta->typeInfo_) {
          return reinterpret_cast<MetaObjHeader*>(typeInfoOrMeta);
      } else {
          return nullptr;
      }
  }

  TypeInfo* typeInfoOrMetaRelaxed() const { return kotlin::std_support::atomic_ref{typeInfoOrMeta_}.load(std::memory_order_relaxed);}
  TypeInfo* typeInfoOrMetaAcquire() const { return kotlin::std_support::atomic_ref{typeInfoOrMeta_}.load(std::memory_order_acquire);}

  /**
   * Formally, this code data races with installing ExtraObject. Even though, we are okey, with reading
   * both typeInfo and meta-object pointer, llvm memory model doesn't guarantee, that if we are able to
   * see metaObject, written by other thread, we would be able to see metaObject->typeInfo.
   *
   * To make this correct with llvm memory model we need to use [LLVMAtomicOrdering.LLVMAtomicOrderingAcquire] here.
   * Unfortunately, this is dramatically harmful for performance on arm architecture. So, we are using
   * [LLVMAtomicOrdering.LLVMAtomicOrderingMonotonic] for both this read and following load of metaObject->typeInfo.
   * At this point, we have no data race, but llvm memory model allows uninitialized value to be read from metaObject->typeInfo.
   *
   * Hardware guaranties on many supported platforms doesn't allow this to happen.
   */
  const TypeInfo* type_info() const {
      auto typeInfoOrMeta = clearPointerBits(typeInfoOrMetaRelaxed(), objectTagMask());
      auto atomicTypeInfoPtr = kotlin::std_support::atomic_ref{typeInfoOrMeta->typeInfo_};
      const TypeInfo* typeInfo = atomicTypeInfoPtr.load(std::memory_order_relaxed);
      RuntimeAssert(typeInfo != nullptr, "TypeInfo ptr in object %p in null", this);
      return typeInfo;
  }

  bool has_meta_object() const {
      return meta_object_or_null() != nullptr;
  }

  MetaObjHeader* meta_object() {
      if (auto* metaObject = AsMetaObject(typeInfoOrMetaAcquire())) {
          return metaObject;
      }
      return createMetaObject(this);
  }

  MetaObjHeader* meta_object_or_null() const noexcept { return AsMetaObject(typeInfoOrMetaAcquire()); }

#if defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)
  void* GetAssociatedObject() const;
  void SetAssociatedObject(void* obj);
  void* CasAssociatedObject(void* expectedObj, void* obj);
#endif

  inline bool stack() const {
    return getPointerBits(typeInfoOrMetaRelaxed(), KOTLIN_OBJECT_TAG_MASK) == OBJECT_TAG_STACK;
  }

  // Unsafe cast to ArrayHeader. Use carefully!
  // TODO: RuntimeAssert on type_info()->IsArray()?
  ArrayHeader* array() { return reinterpret_cast<ArrayHeader*>(this); }
  const ArrayHeader* array() const { return reinterpret_cast<const ArrayHeader*>(this); }

  inline bool permanent() const {
    return getPointerBits(typeInfoOrMetaRelaxed(), KOTLIN_OBJECT_TAG_MASK) == OBJECT_TAG_PERMANENT;
  }

  inline bool heap() const {
    return getPointerBits(typeInfoOrMetaRelaxed(), KOTLIN_OBJECT_TAG_MASK) == OBJECT_TAG_HEAP;
  }

  inline bool local() const {
    return getPointerBits(typeInfoOrMetaRelaxed(), KOTLIN_OBJECT_TAG_MASK) == OBJECT_TAG_STACK;
  }

  static MetaObjHeader* createMetaObject(ObjHeader* object);
  static void destroyMetaObject(ObjHeader* object);
};
static_assert(alignof(ObjHeader) <= kotlin::kObjectAlignment);

// Header of value type array objects.
// Element size is stored in instanceSize_ field of TypeInfo, negated.
#define ARRAY_HEADER_FIELDS \
  OBJ_HEADER_FIELDS \
  uint32_t count_;

struct ArrayHeader {
  ARRAY_HEADER_FIELDS

  ObjHeader* obj() { return reinterpret_cast<ObjHeader*>(this); }
  const ObjHeader* obj() const { return reinterpret_cast<const ObjHeader*>(this); }
  const TypeInfo* type_info() const { return obj()->type_info(); }
};
static_assert(alignof(ArrayHeader) <= kotlin::kObjectAlignment);

static inline ObjHeader* const kInitializingSingleton = reinterpret_cast<ObjHeader*>(1);
ALWAYS_INLINE inline bool isNullOrMarker(const ObjHeader* obj) noexcept {
    return reinterpret_cast<uintptr_t>(obj) <= 1;
}

ALWAYS_INLINE bool isPermanentOrFrozen(const ObjHeader* obj);

struct FrameOverlay;

#ifdef __cplusplus
extern "C" {
#endif

// Kotlin references use AS1 only while producing compiler_interface.bc. In
// the regular runtime build AS1 is empty, so C++ definitions keep their native ABI.
typedef AS1 ObjHeader* HeapObjPtr;
typedef const AS1 ObjHeader* ConstHeapObjPtr;
typedef AS1 ObjHeader* AS1* HeapDerivedPtr;

#define OBJ_RESULT __result__
#define OBJ_GETTER0(name) HeapObjPtr name(HeapObjPtr* OBJ_RESULT)
#define OBJ_GETTER(name, ...) HeapObjPtr name(__VA_ARGS__, HeapObjPtr* OBJ_RESULT)
#define RETURN_OBJ(value) { HeapObjPtr __obj = value; \
    UpdateReturnRef(OBJ_RESULT, __obj);               \
    return __obj; }
#define RETURN_RESULT_OF0(name) {       \
    HeapObjPtr __obj = name(OBJ_RESULT);  \
    return __obj;                         \
  }
#define RETURN_RESULT_OF(name, ...) {                   \
    HeapObjPtr __result = name(__VA_ARGS__, OBJ_RESULT);  \
    return __result;                                      \
  }

struct MemoryState;

MemoryState* InitMemory();
void DeinitMemory(MemoryState*);
void ClearMemoryForTests(MemoryState*);

//
// Object allocation.
//
// Allocation can happen in either GLOBAL, FRAME or ARENA scope. Depending on that,
// Alloc* or ArenaAlloc* is called. Regular alloc means allocation happens in the heap,
// and each object gets its individual container. Otherwise, allocator uses aux slot in
// an implementation-defined manner, current behavior is to keep arena pointer there.
// Arena containers are not reference counted, and is explicitly freed when leaving
// its owner frame.
// Escape analysis algorithm is the provider of information for decision on exact aux slot
// selection, and comes from upper bound estimation of object lifetime.
//
OBJ_GETTER(AllocInstance, const TypeInfo* type_info) RUNTIME_NOTHROW;

OBJ_GETTER(AllocArrayInstance, const TypeInfo* type_info, int32_t elements);

#if KONAN_OHOS
OBJ_GETTER(AllocStringInstance, int32_t elements);
#endif

OBJ_GETTER(AllocInstanceForCI, const TypeInfo* type_info) RUNTIME_NOTHROW;

OBJ_GETTER(AllocArrayInstanceForCI, const TypeInfo* type_info, int32_t elements);

void RegisterGlobal(HeapObjPtr* location) RUNTIME_NOTHROW;

//
// Object reference management.
//
// Reference management scheme we use assumes significant degree of flexibility, so that
// one could implement either pure reference counting scheme, or tracing collector without
// much ado.
// Most important primitive is Update*Ref() API, which modifies location to use new
// object reference. In pure reference counted scheme it will check old value,
// decrement reference, increment counter on the new value, and store it into the field.
// In tracing collector-like scheme, only field updates counts, and all other operations are
// essentially no-ops.
//
// On codegeneration phase we adopt following approaches:
//  - every stack frame has several slots, holding object references (allRefs)
//  - those are known by compiler (and shall be grouped together)
//  - it keeps all locally allocated objects in such slot
//  - all local variables keeping an object also allocate a slot
//  - most manipulations on objects happens in SSA variables and do no affect slots
//  - exception handlers knowns slot locations for every function, and can update references
//    in intermediate frames when throwing
//

// Zeroes heap location.
void ZeroHeapRef(HeapDerivedPtr location, HeapObjPtr thisPtr = nullptr) RUNTIME_NOTHROW;
// Reads heap locations through the CMC barrier when CRT is linked.
HeapObjPtr ReadHeapRef(HeapDerivedPtr location, HeapObjPtr thisPtr) RUNTIME_NOTHROW;
// Reads static/global locations through the CMC root barrier when CRT is linked.
HeapObjPtr ReadStaticRef(HeapDerivedPtr location) RUNTIME_NOTHROW;
// Reads volatile heap locations through the atomic CMC barrier.
HeapObjPtr ReadVolatileHeapRef(HeapDerivedPtr location, HeapObjPtr thisPtr) RUNTIME_NOTHROW;
// Reads volatile static/global locations through the atomic CMC root barrier.
HeapObjPtr ReadVolatileStaticRef(HeapDerivedPtr location) RUNTIME_NOTHROW;
// Zeroes an array.
void ZeroArrayRefs(ArrayHeader* array) RUNTIME_NOTHROW;
// Zeroes stack location.
void ZeroStackRef(HeapObjPtr* location) RUNTIME_NOTHROW;
// Updates stack location.
void UpdateStackRef(HeapObjPtr* location, ConstHeapObjPtr object) RUNTIME_NOTHROW;
// Updates heap field. thisPtr is the containing object; nullptr means a static/global slot.
void UpdateHeapRef(HeapDerivedPtr location, ConstHeapObjPtr object, HeapObjPtr thisPtr = nullptr) RUNTIME_NOTHROW;
// Updates volatile heap field.
void UpdateVolatileHeapRef(
    HeapDerivedPtr location, ConstHeapObjPtr object, HeapObjPtr thisPtr = nullptr) RUNTIME_NOTHROW;
// OBJ_GETTER appends HeapObjPtr* OBJ_RESULT, so thisPtr cannot carry a default argument.
OBJ_GETTER(
    CompareAndSwapVolatileHeapRef, HeapDerivedPtr location, HeapObjPtr expectedValue, HeapObjPtr newValue,
    HeapObjPtr thisPtr) RUNTIME_NOTHROW;
bool CompareAndSetVolatileHeapRef(
    HeapDerivedPtr location, HeapObjPtr expectedValue, HeapObjPtr newValue,
    HeapObjPtr thisPtr = nullptr) RUNTIME_NOTHROW;
OBJ_GETTER(GetAndSetVolatileHeapRef, HeapDerivedPtr location, HeapObjPtr newValue, HeapObjPtr thisPtr) RUNTIME_NOTHROW;
void UpdateStaticRef(HeapDerivedPtr location, ConstHeapObjPtr object) RUNTIME_NOTHROW;
void UpdateVolatileStaticRef(HeapDerivedPtr location, ConstHeapObjPtr object) RUNTIME_NOTHROW;
OBJ_GETTER(
    CompareAndSwapVolatileStaticRef, HeapDerivedPtr location, HeapObjPtr expectedValue,
    HeapObjPtr newValue) RUNTIME_NOTHROW;
bool CompareAndSetVolatileStaticRef(
    HeapDerivedPtr location, HeapObjPtr expectedValue, HeapObjPtr newValue) RUNTIME_NOTHROW;
OBJ_GETTER(GetAndSetVolatileStaticRef, HeapDerivedPtr location, HeapObjPtr newValue) RUNTIME_NOTHROW;

// Updates location if it is null, atomically.
// Updates reference in return slot.
void UpdateReturnRef(HeapObjPtr* returnSlot, ConstHeapObjPtr object) RUNTIME_NOTHROW;
// Called on frame enter, if it has object slots.
void EnterFrame(HeapObjPtr* start, int parameters, int count) RUNTIME_NOTHROW;
// Called on frame leave, if it has object slots.
void LeaveFrame(HeapObjPtr* start, int parameters, int count) RUNTIME_NOTHROW;
// Set current frame in case if exception caught.
void SetCurrentFrame(HeapObjPtr* start) RUNTIME_NOTHROW;
FrameOverlay* getCurrentFrame() RUNTIME_NOTHROW;
#ifdef ENABLE_STACKMAP
// ON path uses ALWAYS_INLINE on this declaration. OFF path falls back to the
// upstream form without the explicit inline hint.
ALWAYS_INLINE void CheckCurrentFrame(HeapObjPtr* frame) RUNTIME_NOTHROW;
#else
void CheckCurrentFrame(HeapObjPtr* frame) RUNTIME_NOTHROW;
#endif

// Add TLS object storage, called by the generated code.
void AddTLSRecord(MemoryState* memory, void** key, int size) RUNTIME_NOTHROW;
// Allocate storage for TLS. `AddTLSRecord` cannot be called after this.
void CommitTLSStorage(MemoryState* memory) RUNTIME_NOTHROW;
// Clear TLS object storage.
void ClearTLS(MemoryState* memory) RUNTIME_NOTHROW;
// Lookup element in TLS object storage.
HeapObjPtr* LookupTLS(void** key, int index) RUNTIME_NOTHROW;

// APIs for GC pin, used only internally by Runtime.
#ifdef ENABLE_CRT
// Defined in the crt module (crt/cpp/CRTRuntime.cpp), which is linked only for the CRT and
// runtime-switch memory managers. Weak, so that a CMS binary still links when it uses the
// static runtime cache, which keeps the CRT branches of checkUseCRT that LTO would otherwise
// drop. Every caller reaches these only under checkUseCRT, so a CMS binary never calls them.
__attribute__((weak)) void CRT_Pin(const void* obj);
__attribute__((weak)) void CRT_UnPin(const void* obj);
#else
void CRT_Pin(const void* obj);
void CRT_UnPin(const void* obj);
#endif

void Kotlin_native_internal_GC_collect(HeapObjPtr);
void Kotlin_native_internal_GC_setTuneThreshold(HeapObjPtr, bool value);
bool Kotlin_native_internal_GC_getTuneThreshold(HeapObjPtr);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpMemory(HeapObjPtr, int fd);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpMemoryAsync(HeapObjPtr, int fd, bool isStrip);

void PerformFullGC(MemoryState* memory) RUNTIME_NOTHROW;

// Sets state of the current thread to NATIVE (used by the new MM).
RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNative();
#if KONAN_OHOS && defined(__x86_64__)
NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNativeWithStackAnchor();
#endif
// K2NStub.s uses this entry point after saving LFI itself, so the state switch
// must not overwrite the frame recorded by the assembly boundary.
NO_INLINE RUNTIME_NOTHROW RUNTIME_EXPORT void Kotlin_mm_switchThreadStateNativeWithoutUpdateLastFrame();
// Sets state of the current thread to RUNNABLE (used by the new MM).
RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateRunnable();
// No-inline versions of the functions above are used in debug mode to workaround KT-67567 
// by outlining certain CAS instructions from user code:
NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateNative_debug();
NO_INLINE RUNTIME_NOTHROW void Kotlin_mm_switchThreadStateRunnable_debug();

// Safe point callbacks from Kotlin code generator.
void Kotlin_mm_safePointFunctionPrologue() RUNTIME_NOTHROW;
void Kotlin_mm_safePointWhileLoopBody() RUNTIME_NOTHROW;

RUNTIME_NOTHROW void DisposeRegularWeakReferenceImpl(HeapObjPtr counter);
ALWAYS_INLINE RUNTIME_NOTHROW RUNTIME_EXPORT void SetLastFrameReliable();

#ifdef __cplusplus
}
#endif

struct FrameOverlay {
  FrameOverlay* previous;
  // As they go in pair, sizeof(FrameOverlay) % sizeof(void*) == 0 is always held.
  int32_t parameters;
  int32_t count;
};

// Class holding reference to an object, holding object during C++ scope.
// TODO adopt ref accessors
class ObjHolder {
 public:
   ObjHolder() : obj_(nullptr) {
     EnterFrame(frame(), 0, sizeof(*this)/sizeof(void*));
   }

   explicit ObjHolder(ConstHeapObjPtr obj) {
     EnterFrame(frame(), 0, sizeof(*this)/sizeof(void*));
     ::UpdateStackRef(slot(), obj);
   }

   ~ObjHolder() {
     LeaveFrame(frame(), 0, sizeof(*this)/sizeof(void*));
   }

   HeapObjPtr obj() { return obj_; }

   ConstHeapObjPtr obj() const { return obj_; }

   HeapObjPtr* slot() {
     return &obj_;
   }

   void clear() { ::ZeroStackRef(&obj_); }

 private:
   HeapObjPtr* frame() { return reinterpret_cast<HeapObjPtr*>(&frame_); }

   FrameOverlay frame_;
   HeapObjPtr obj_;
};

class ExceptionObjHolder {
public:
    static void Throw(HeapObjPtr exception) RUNTIME_NORETURN;

    HeapObjPtr GetExceptionObject() noexcept;

    // Exceptions are not on a hot path, so having virtual dispatch is fine.
    virtual ~ExceptionObjHolder();
};

namespace kotlin {
#if KONAN_OHOS && defined(__x86_64__)
namespace thread_dump {
void popNativeStackAnchor() noexcept;
}
#endif
namespace mm {

// Returns the MemoryState for the current thread.
// The current thread must be attached to the runtime.
// Try not to use it very often, as (1) thread local access can be slow on some platforms,
// (2) TLS gets deallocated before our thread destruction hooks run.
MemoryState* GetMemoryState() noexcept;

// TODO: Replace with direct access to ThreadRegistry.
// Checks if the current thread is attached to the runtime.
// This function accesses a TLS variable, so it must not be called from a thread destructor.
bool IsCurrentThreadRegistered() noexcept;

} // namespace mm

enum class ThreadState {
    kRunnable, kNative
};

ThreadState GetThreadState(MemoryState* thread) noexcept;

inline ThreadState GetThreadState() noexcept {
    return GetThreadState(mm::GetMemoryState());
}

// Switches the state of the given thread to `newState` and returns the previous thread state.
[[clang::not_tail_called]] ThreadState SwitchThreadState(
    MemoryState* thread, ThreadState newState, bool reentrant = false, bool needSetLastFrame = true) noexcept;

// Asserts that the given thread is in the given state.
void AssertThreadState(MemoryState* thread, ThreadState expected) noexcept;
void AssertThreadState(MemoryState* thread, std::initializer_list<ThreadState> expected) noexcept;

// Asserts that the current thread is in the the given state.
ALWAYS_INLINE inline void AssertThreadState(ThreadState expected) noexcept {
    // Avoid redundant TLS access in GetMemoryState if runtime asserts are disabled.
    if (compiler::runtimeAssertsMode() != compiler::RuntimeAssertsMode::kIgnore) {
        AssertThreadState(mm::GetMemoryState(), expected);
    }
}

ALWAYS_INLINE inline void AssertThreadState(std::initializer_list<ThreadState> expected) noexcept {
    // Avoid redundant TLS access in GetMemoryState if runtime asserts are disabled.
    if (compiler::runtimeAssertsMode() != compiler::RuntimeAssertsMode::kIgnore) {
        AssertThreadState(mm::GetMemoryState(), expected);
    }
}

// Scopely sets the given thread state for the given thread.
class ThreadStateGuard final : private MoveOnly {
public:
    // Do not set any state. Useful to create a variable to move another guard into.
    ALWAYS_INLINE ThreadStateGuard() : thread_(nullptr), oldState_(ThreadState::kNative), reentrant_(false) {}

    // Set the state for the given thread.
    ALWAYS_INLINE ThreadStateGuard(MemoryState* thread, ThreadState state, bool reentrant = false) noexcept
        : thread_(thread), reentrant_(reentrant) {
        oldState_ = SwitchThreadState(thread_, state, reentrant_);
    }

    // Sets the state for the current thread.
    ALWAYS_INLINE explicit ThreadStateGuard(ThreadState state, bool reentrant = false) noexcept
        : ThreadStateGuard(mm::GetMemoryState(), state, reentrant) {};

    ALWAYS_INLINE ThreadStateGuard(ThreadStateGuard&& other) noexcept
        : thread_(other.thread_), oldState_(other.oldState_), reentrant_(other.reentrant_) {
        other.thread_ = nullptr;
    }

    ALWAYS_INLINE ~ThreadStateGuard() noexcept {
        if (thread_ != nullptr) {
            SwitchThreadState(thread_, oldState_, reentrant_, false /* needSetLastFrame */);
        }
    }

    ThreadStateGuard& operator=(ThreadStateGuard&& other) noexcept {
        thread_ = other.thread_;
        oldState_ = other.oldState_;
        reentrant_ = other.reentrant_;
        other.thread_ = nullptr;
        return *this;
    }

private:
    MemoryState* thread_;
    ThreadState oldState_;
    bool reentrant_;
};

// Scopely sets the kRunnable thread state for the current thread,
// and initializes runtime if needed for new MM.
// No-op for old GC.
class CalledFromNativeGuard final : private Pinned {
public:
    CalledFromNativeGuard(bool reentrant = false) noexcept;

    ~CalledFromNativeGuard() noexcept {
        SwitchThreadState(thread_, oldState_, reentrant_, false /* needSetLastFrame */);
#if KONAN_OHOS && defined(__x86_64__)
        if (oldState_ == ThreadState::kNative) {
            thread_dump::popNativeStackAnchor();
        }
#endif
    }
private:
    MemoryState* thread_;
    ThreadState oldState_;
    bool reentrant_;
    [[maybe_unused]] common::CallToFFixedX28 guard{};
};

class CurrentFrameGuard : Pinned {
public:
    CurrentFrameGuard() : frame_(getCurrentFrame()) {}
    ~CurrentFrameGuard() { SetCurrentFrame(reinterpret_cast<HeapObjPtr*>(frame_)); }
private:
    FrameOverlay* frame_;
};

template <ThreadState state, typename R, typename... Args>
ALWAYS_INLINE inline R CallWithThreadState(R(*function)(Args...), Args... args) {
    ThreadStateGuard guard(state);
    return function(std::forward<Args>(args)...);
}

class NativeOrUnregisteredThreadGuard final : private MoveOnly {
public:
    // The constructor must not become the retired frame retained in LastFrameInfo.
    ALWAYS_INLINE explicit NativeOrUnregisteredThreadGuard(bool reentrant = false) noexcept {
        // The default ctor of ThreadStateGuard doesn't set the state.
        // So the actual state switching is performed only if the thread is registered.
        if (kotlin::mm::IsCurrentThreadRegistered()) {
            backingGuard_ = kotlin::ThreadStateGuard(kotlin::ThreadState::kNative, reentrant);
        }
    }
#ifdef ENABLE_STACKMAP
    ALWAYS_INLINE ~NativeOrUnregisteredThreadGuard() noexcept {}
#endif

private:
    ThreadStateGuard backingGuard_;
};

void initGlobalMemory() noexcept;

void OnMemoryAllocation(size_t totalAllocatedBytes) noexcept;

void initObjectPool() noexcept;
void compactObjectPoolInCurrentThread() noexcept;

} // namespace kotlin

RUNTIME_NOTHROW extern "C" void Kotlin_processObjectInMark(void* state, HeapObjPtr object);
RUNTIME_NOTHROW extern "C" void Kotlin_processArrayInMark(void* state, HeapObjPtr object);
RUNTIME_NOTHROW extern "C" void Kotlin_processEmptyObjectInMark(void* state, HeapObjPtr object);
RUNTIME_NOTHROW extern "C" void SaveX28() noexcept;
RUNTIME_NOTHROW extern "C" void RestoreX28() noexcept;

#endif // RUNTIME_MEMORY_H
