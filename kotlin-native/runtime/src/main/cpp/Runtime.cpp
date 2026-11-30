/*
 * Copyright 2010-2022 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "DisallowSafepointScope.h"
#include "std_support/Atomic.hpp"
#include "CompilerConstants.hpp"
#include "Exceptions.h"
#include "KAssert.h"
#include "Memory.h"
#include "Logging.hpp"
#include "ObjCExportInit.h"
#include "Porting.h"
#include "Runtime.h"
#include "RuntimePrivate.hpp"
#include "Worker.h"
#include "KString.h"
#include "CrashHandler.hpp"
#include "EnterKotlinFromCpp.h"
#include "debug_agent/cpp/export/kotlin_debug_agent.h"
#include "LockRegistry.hpp"
#ifdef ENABLE_CRT
#include "crt/cpp/CRTRuntime.hpp"
#endif
#include "MemoryManagerSwitch.hpp"
#ifdef KONAN_OHOS
#include "ArkTSInit.h"
#endif
#include <atomic>
#include <cstdint>
#include <cstdlib>
#include <mutex>
#include <thread>

#if KONAN_WINDOWS
#include "concurrent/Mutex.hpp"
#endif

#ifdef KONAN_OHOS
#include "MemoryDump.hpp"
#include <deviceinfo.h>
#include <hidebug/hidebug.h>
#include <hilog/log.h>

#define OHOS_DUMP_LISTENER_MIN_API 26

extern "C" __attribute__((weak)) HiDebug_ErrorCode OH_HiDebug_RegisterMemDumpListener(
    const char*, OH_HiDebug_MemDumpListener);
#endif

using namespace kotlin;

using kotlin::internal::FILE_NOT_INITIALIZED;
using kotlin::internal::FILE_BEING_INITIALIZED;
using kotlin::internal::FILE_INITIALIZED;
using kotlin::internal::FILE_FAILED_TO_INITIALIZE;

namespace {

constexpr int PREFERRED_CDP_PORT = 9222;
// The file-init state packs the owning thread id above the low state bits: the thread id is
// shifted left by THREAD_ID_SHIFT and the low FILE_STATE_BITS hold the state itself.
constexpr uintptr_t THREAD_ID_SHIFT = 2;
constexpr uintptr_t FILE_STATE_MASK = (uintptr_t{1} << THREAD_ID_SHIFT) - 1;

InitNode* initHeadNode = nullptr;
InitNode* initTailNode = nullptr;

enum class RuntimeStatus {
    kUninitialized,
    kRunning,
    kDestroying,
};

struct RuntimeState {
    MemoryState* memoryState;
    Worker* worker;
    RuntimeStatus status = RuntimeStatus::kUninitialized;
};

// Must be synchronized with IrToBitcode.kt
enum {
  ALLOC_THREAD_LOCAL_GLOBALS = 0,
  INIT_GLOBALS = 1,
  INIT_THREAD_LOCAL_GLOBALS = 2,
};

#ifdef ENABLE_STACKMAP
NO_INLINE void InitOrDeinitGlobalVariables(int initialize, MemoryState* memory)
{
  InitNode* currentNode = initHeadNode;
  while (currentNode != nullptr) {
    (void)EnterKotlinFromCppStub(
        reinterpret_cast<void*>(currentNode->init),
        reinterpret_cast<void*>(static_cast<intptr_t>(initialize)),
        reinterpret_cast<void*>(memory));
    currentNode = currentNode->next;
  }
}
#else
void InitOrDeinitGlobalVariables(int initialize, MemoryState* memory)
{
  InitNode* currentNode = initHeadNode;
  while (currentNode != nullptr) {
    currentNode->init(initialize, memory);
    currentNode = currentNode->next;
  }
}
#endif

constexpr RuntimeState* kInvalidRuntime = nullptr;

THREAD_LOCAL_VARIABLE RuntimeState* runtimeState = kInvalidRuntime;

PERFORMANCE_INLINE inline bool isValidRuntime()
{
  return ::runtimeState != kInvalidRuntime;
}

std::atomic<int> aliveRuntimesCount = 0;

enum GlobalRuntimeStatus {
    kGlobalRuntimeUninitialized = 0,
    kGlobalRuntimeRunning,
    kGlobalRuntimeShutdown,
};

std::atomic<GlobalRuntimeStatus> globalRuntimeStatus = kGlobalRuntimeUninitialized;

void Kotlin_deinitRuntimeCallback(void* argument);

#ifdef KONAN_OHOS
namespace {

struct DumpListenerRequest {
    int32_t fd;
    OH_HiDebug_MemListenerType tag;
    bool mayReportToOEM;
    bool accepted = true;
};

// Body of the HiDebug listener. Must run with the Kotlin runtime context installed (see RunInKotlinContext).
NO_INLINE void* RunDumpListener(void* argument, void*)
{
    auto& request = *static_cast<DumpListenerRequest*>(argument);
    Kotlin_native_internal_GC_collect(nullptr);
    if (request.tag == OH_HiDebug_MemListenerType::OH_HIDEBUG_DUMP_SNAPSHOT) {
        // Arm before fork so a concurrent dump does not reap this child;
        // waitpid before the callback returns so the gzip stream is complete.
        mm::ArmForkedDumpWaiter();
        request.accepted = Kotlin_native_runtime_Debugging_dumpMemoryAsync(
            nullptr, request.fd, request.mayReportToOEM);
        if (request.accepted) {
            request.accepted = mm::WaitForLastForkedDump();
        } else {
            mm::DisarmForkedDumpWaiter();
        }
        OH_LOG_Print(
            LOG_APP, LOG_INFO, 0xFF00, "KotlinRuntime",
            "Kotlin memory dump snapshot accepted=%{public}d", request.accepted);
    }
    return nullptr;
}

// HiDebug invokes the listener from native code: the thread may be unattached or in the native state,
// and x28 holds the caller's value, while GC and dump expect a runnable thread whose x28 is the CRT TLS.
// Enter through the same native->Kotlin boundary as other C++ entries: it saves x28, attaches,
// switches to runnable, installs x28 and the stack anchor, and restores all of them on return.
bool RunInKotlinContext(DumpListenerRequest& request)
{
#ifdef ENABLE_STACKMAP
    (void)EnterKotlinFromCppStub(reinterpret_cast<void*>(RunDumpListener), &request, nullptr);
#else
    CalledFromNativeGuard guard(/* reentrant = */ true);
    RunDumpListener(&request, nullptr);
#endif
    return request.accepted;
}

} // namespace

// Registered with OH_HiDebug_RegisterMemDumpListener; keeps the callback body out of the
// registration lambda so neither function nests deeper than the style allows.
static bool HandleDumpListenerEvent(int32_t fd, OH_HiDebug_MemListenerType tag, bool mayReportToOEM,
    const char*)
{
    OH_LOG_Print(
        LOG_APP, LOG_INFO, 0xFF00, "KotlinRuntime",
        "Kotlin memory dump listener invoked: tag=%{public}d, mayReportToOEM=%{public}d",
        static_cast<int>(tag), mayReportToOEM);
    switch (tag) {
        case OH_HiDebug_MemListenerType::OH_HIDEBUG_DO_NOTHING:
            return true;
        case OH_HiDebug_MemListenerType::OH_HIDEBUG_RUNNING_GC:
        case OH_HiDebug_MemListenerType::OH_HIDEBUG_DUMP_SNAPSHOT: {
            // Both tags enter Kotlin context (x28 / attach). RunDumpListener always collects;
            // waitpid runs only for DUMP_SNAPSHOT.
            DumpListenerRequest request{fd, tag, mayReportToOEM};
            return RunInKotlinContext(request);
        }
        default:
            return true;
    }
}

void RegisterDumpListenerIfNeeded()
{
    static std::once_flag registerOnce;
    std::call_once(registerOnce, [] {
        if (OH_GetSdkApiVersion() < OHOS_DUMP_LISTENER_MIN_API || !OH_HiDebug_RegisterMemDumpListener) {
            return;
        }
        auto result = OH_HiDebug_RegisterMemDumpListener("KMP", &HandleDumpListenerEvent);
        if (result == HIDEBUG_SUCCESS) {
            OH_LOG_Print(
                LOG_APP, LOG_INFO, 0xFF00, "KotlinRuntime", "Successfully registered Kotlin memory dump listener.");
        } else {
            OH_LOG_Print(
                LOG_APP, LOG_WARN, 0xFF00, "KotlinRuntime",
                "Failed to register Kotlin memory dump listener: %{public}d", result);
        }
    });
}
#endif

NO_INLINE RuntimeState* initRuntime()
{
    SetKonanTerminateHandler();
    initObjectPool();
    RuntimeState* result = new RuntimeState();
    if (!result) {
        return kInvalidRuntime;
    }
    RuntimeCheck(!isValidRuntime(), "No active runtimes allowed");
    ::runtimeState = result;

    // First update `aliveRuntimesCount` and then update `globalRuntimeStatus`, for synchronization with
    // runtime shutdown, which does it the other way around.
    ++aliveRuntimesCount;

    bool firstRuntime = initializeGlobalRuntimeIfNeeded();
    result->memoryState = InitMemory();
    // Switch thread state because worker and globals inits require the runnable state.
    // This call may block if GC requested suspending threads.
    ThreadStateGuard stateGuard(result->memoryState, kotlin::ThreadState::kRunnable);
    result->worker = WorkerInit(result->memoryState);

    InitOrDeinitGlobalVariables(ALLOC_THREAD_LOCAL_GLOBALS, result->memoryState);
    CommitTLSStorage(result->memoryState);
    // Keep global variables in state as well.
    if (firstRuntime) {
        InitOrDeinitGlobalVariables(INIT_GLOBALS, result->memoryState);
    }
    InitOrDeinitGlobalVariables(INIT_THREAD_LOCAL_GLOBALS, result->memoryState);
    RuntimeAssert(result->status == RuntimeStatus::kUninitialized, "Runtime must still be in the uninitialized state");
    result->status = RuntimeStatus::kRunning;

    // Register runtime deinit function at thread cleanup.
    konan::onThreadExit(Kotlin_deinitRuntimeCallback, runtimeState);

#ifdef KONAN_OHOS
    if (firstRuntime) {
        RegisterDumpListenerIfNeeded();
    }
#endif

    return result;
}

void deinitRuntime(RuntimeState* state)
{
  AssertThreadState(state->memoryState, kotlin::ThreadState::kRunnable);
  RuntimeAssert(state->status == RuntimeStatus::kRunning, "Runtime must be in the running state");
  state->status = RuntimeStatus::kDestroying;
  // This may be called after TLS is zeroed out, so ::runtimeState and ::memoryState in Memory cannot be trusted.
  // TODO: This may in fact reallocate TLS without guarantees that it'll be deallocated again.
  ::runtimeState = state;
  --aliveRuntimesCount;
  ClearTLS(state->memoryState);

  // Do not use ThreadStateGuard because memoryState will be destroyed during DeinitMemory.
  kotlin::SwitchThreadState(state->memoryState, kotlin::ThreadState::kNative);

  auto workerId = GetWorkerId(state->worker);
  WorkerDeinit(state->worker);

  // Ordinary last-detach leaves CRT running so a later attach can initialize
  // memory without restarting GC work. Only explicit shutdown stops CRT GC.
  DeinitMemory(state->memoryState);
  delete state;
  WorkerDestroyThreadDataIfNeeded(workerId);
  ::runtimeState = kInvalidRuntime;
}

void Kotlin_deinitRuntimeCallback(void* argument)
{
  common::CallToFFixedX28 guard{};
  auto* state = reinterpret_cast<RuntimeState*>(argument);
  // This callback may be called from any state, make sure it runs in the runnable state.
  kotlin::SwitchThreadState(state->memoryState, kotlin::ThreadState::kRunnable, /* reentrant = */ true);
  deinitRuntime(state);
}

}  // namespace

bool kotlin::initializeGlobalRuntimeIfNeeded() noexcept
{
    // Keep concurrent entrants here until GlobalData, interop and CRT are initialized.
#if KONAN_WINDOWS
    static SpinLock initMutex;
#else
    [[clang::no_destroy]] static std::mutex initMutex;
#endif
    std::lock_guard guard{initMutex};
    auto lastStatus = std_support::atomic_compare_swap_strong(
        globalRuntimeStatus, kGlobalRuntimeUninitialized, kGlobalRuntimeRunning);
    if (lastStatus != kGlobalRuntimeUninitialized)
        return false;

    konan::consoleInit();
    logging::OnRuntimeInit();
    crashHandlerInit();
    kotlin::lock_registry::setRuntimeEnabled(compiler::lockRegistry());
    // In Debug/Profile builds the in-process CDP server starts by default (port 9222 first, TcpServer
    // falls back to the next free port; KMP_CDP=0 disables it, KMP_CDP_PORT overrides the preferred port).
    // A Release build links noop_debugAgent, so this call returns ERR_DISABLED immediately and keeps the
    // "Release is not connectable + link-time physical stripping" guarantee.
    KotlinDebugAgentStart(PREFERRED_CDP_PORT);
    initGlobalMemory();
#if KONAN_OBJC_INTEROP
    Kotlin_ObjCExport_initialize();
#endif
#ifdef KONAN_OHOS
    Kotlin_ArkTS_initialize();
#endif
    checkUseCRT<CheckMode::Slow>([] { // x28 is initialized after this function returns.
        InitCRTRuntime();
    });
    return true;
}

const char* kotlin::programName = nullptr;

extern "C" {
RUNTIME_NOTHROW void AppendToInitializersTail(InitNode *next)
{
  // TODO: use RuntimeState.
  if (initHeadNode == nullptr) {
    initHeadNode = next;
  } else {
    initTailNode->next = next;
  }
  initTailNode = next;
}

PERFORMANCE_INLINE RUNTIME_NOTHROW void Kotlin_initRuntimeIfNeeded()
{
  if (!isValidRuntime()) {
    initRuntime();
  }
}

void deinitRuntimeIfNeeded()
{
  if (isValidRuntime()) {
    deinitRuntime(::runtimeState);
  }
}

// TODO: Consider exporting it to interop API.
void Kotlin_shutdownRuntime()
{
    auto* runtime = ::runtimeState;
    RuntimeAssert(runtime != kInvalidRuntime, "Current thread must have Kotlin runtime initialized on it");

    auto lastStatus = std_support::atomic_compare_swap_strong(globalRuntimeStatus, kGlobalRuntimeRunning, kGlobalRuntimeShutdown);
    RuntimeAssert(lastStatus == kGlobalRuntimeRunning, "Invalid runtime status for shutdown");
    // The main thread is not doing anything Kotlin anymore, but will stick around to cleanup C++ globals and the like.
    // Mark the thread native, and don't make the GC thread wait on it.
    kotlin::SwitchThreadState(runtime->memoryState, kotlin::ThreadState::kNative);
    // Stop the Debug Agent before the runtime starts tearing memory down: it joins the IO thread,
    // closes the listening socket and the wakeup pipe, and removes the credential file. The noop
    // implementation used by Release and by unsupported targets does nothing here.
    KotlinDebugAgentStop();
    // Fast shutdown stops CRT GC work only. Full CRT destruction remains
    // deferred until ThreadHolder and root references can be safely detached.
    checkUseCRT<CheckMode::Slow>([] {
        StopCRTGCWork();
    });
    return;
}

KInt Konan_Platform_canAccessUnaligned()
{
#if KONAN_NO_UNALIGNED_ACCESS
  return 0;
#else
  return 1;
#endif
}

KInt Konan_Platform_isLittleEndian()
{
#ifdef __BIG_ENDIAN__
  return 0;
#else
  return 1;
#endif
}

KInt Konan_Platform_getOsFamily()
{
#if KONAN_MACOSX
  return 1;
#elif KONAN_IOS
  return 2;
#elif KONAN_LINUX
  return 3;
#elif KONAN_WINDOWS
  return 4;
#elif KONAN_ANDROID
  return 5;
#elif KONAN_TVOS
  return 7;
#elif KONAN_WATCHOS
  return 8;
#elif KONAN_OHOS
  return 9;
#else
#warning "Unknown platform"
  return 0;
#endif
}

KInt Konan_Platform_getCpuArchitecture()
{
#if KONAN_ARM32
  return 1;
#elif KONAN_ARM64
  return 2;
#elif KONAN_X86
  return 3;
#elif KONAN_X64
  return 4;
#else
#warning "Unknown CPU"
  return 0;
#endif
}

KBoolean Konan_Platform_isDebugBinary()
{
  return kotlin::compiler::shouldContainDebugInfo();
}

KInt Konan_Platform_getAllocator()
{
    if (!compiler::pagedAllocator()) {
        // Allocator.PER_OBJECT
        return 1;
    }
    // Allocator.PAGED
    return 0;
}

HAS_SAFEPOINT
OBJ_GETTER0(Konan_Platform_getProgramName)
{
    if (kotlin::programName == nullptr) {
        // null in case Platform.getProgramName is called from within a library and the main function of
        // the binary is not built with Kotlin
        RETURN_OBJ(nullptr)
    } else {
        RETURN_RESULT_OF(CreateStringFromCString, kotlin::programName)
    }
}

KInt Konan_Platform_getAvailableProcessors()
{
    auto res = std::thread::hardware_concurrency();
    // C++ standard says that if this function can return 0 if value is not "well defined or not computable"
    // In current libstdc++ implementation, seems it can happen only on unsupported targets.
    // We consider such systems as single-threaded
    if (res == 0) {
        res = 1;
    }
    // Probably it can't happen, but let's not allow overflows
    if (res > std::numeric_limits<int>::max()) {
        res = std::numeric_limits<int>::max();
    }
    return static_cast<KInt>(res);
}

HAS_SAFEPOINT
OBJ_GETTER0(Konan_Platform_getAvailableProcessorsEnv)
{
    char* env = getenv("KOTLIN_NATIVE_AVAILABLE_PROCESSORS");
    if (env == nullptr) {
        RETURN_OBJ(nullptr)
    }
    RETURN_RESULT_OF(CreateStringFromCString, env)
}

KBoolean Kotlin_Debugging_isThreadStateRunnable()
{
    return kotlin::GetThreadState() == kotlin::ThreadState::kRunnable;
}

KBoolean Kotlin_Debugging_isThreadStateNative()
{
    return kotlin::GetThreadState() == kotlin::ThreadState::kNative;
}

KBoolean Kotlin_Debugging_isPermanent(KRef obj)
{
    return obj->permanent();
}

RUNTIME_NOTHROW KBoolean Kotlin_Debugging_isStack(KRef obj)
{
    return obj->stack();
}

static void CallInitGlobalAwaitInitialized(uintptr_t* state)
{
    uintptr_t localState;
    // Switch to the native state to avoid dead-locks.
    {
        kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
        do {
            localState = std_support::atomic_ref{*state}.load(std::memory_order_acquire);
        } while (localState != FILE_INITIALIZED && localState != FILE_FAILED_TO_INITIALIZE);
    }
    if (localState == FILE_FAILED_TO_INITIALIZE) {
        ThrowFileFailedToInitializeException(nullptr);
    }
}

HAS_SAFEPOINT
NO_INLINE void CallInitGlobalPossiblyLock(uintptr_t* state, void (*init)())
{
    uintptr_t localState = std_support::atomic_ref{*state}.load(std::memory_order_acquire);
    if (localState == FILE_INITIALIZED) {
        return;
    }
    if (localState == FILE_FAILED_TO_INITIALIZE)
        ThrowFileFailedToInitializeException(nullptr);
    uintptr_t threadId = konan::currentThreadId();
    if ((localState & FILE_STATE_MASK) == FILE_BEING_INITIALIZED) {
        if ((localState & ~FILE_STATE_MASK) != (threadId << THREAD_ID_SHIFT)) {
            CallInitGlobalAwaitInitialized(state);
        }
        return;
    }
    if (std_support::atomic_compare_swap_strong(std_support::atomic_ref{*state}, FILE_NOT_INITIALIZED,
        FILE_BEING_INITIALIZED | (threadId << THREAD_ID_SHIFT)) == FILE_NOT_INITIALIZED) {
        // actual initialization
        try {
            CurrentFrameGuard guard;
#ifdef ENABLE_STACKMAP
            (void)EnterKotlinFromCppStub(reinterpret_cast<void*>(init), nullptr, nullptr);
#else
            init();
#endif
        } catch (ExceptionObjHolder& e) {
            ObjHolder holder;
            auto *exception = Kotlin_getExceptionObject(&e, holder.slot());
            std_support::atomic_ref{*state}.store(FILE_FAILED_TO_INITIALIZE, std::memory_order_release);
            ThrowFileFailedToInitializeException(exception);
        }
        std_support::atomic_ref{*state}.store(FILE_INITIALIZED, std::memory_order_release);
    } else {
        CallInitGlobalAwaitInitialized(state);
    }
}

HAS_SAFEPOINT
void CallInitThreadLocal(uintptr_t volatile* globalState, uintptr_t* localState, void (*init)())
{
    if (*localState == FILE_FAILED_TO_INITIALIZE || (globalState != nullptr && *globalState == FILE_FAILED_TO_INITIALIZE))
        ThrowFileFailedToInitializeException(nullptr);
    *localState = FILE_INITIALIZED;
    try {
        CurrentFrameGuard guard;
#ifdef ENABLE_STACKMAP
        (void)EnterKotlinFromCppStub(reinterpret_cast<void*>(init), nullptr, nullptr);
#else
        init();
#endif
    } catch(ExceptionObjHolder& e)
    {
        ObjHolder holder;
        auto *exception = Kotlin_getExceptionObject(&e, holder.slot());
        *localState = FILE_FAILED_TO_INITIALIZE;
        ThrowFileFailedToInitializeException(exception);
    }
}

}  // extern "C"
