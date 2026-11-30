/*
 * Copyright 2010-2017 JetBrains s.r.o.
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
#include <cstdlib>
#include <stdio.h>
#include <string.h>
#include <stdint.h>
#include <iomanip>
#include <sstream>
#include <string>
#include <vector>

#include <exception>
#include <unistd.h>

#include "KAssert.h"
#include "Exceptions.h"
#include "ExecFormat.h"
#include "Memory.h"
#include <std_support/Atomic.hpp>
#include "concurrent/Mutex.hpp"
#include "Porting.h"
#include "Types.h"
#include "Utils.hpp"
#include "ObjCExceptions.h"

#ifdef KONAN_OHOS
#include "BuildIdUtils.h"
#include "KString.h"
#include "Natives.h"
#include "CompilerConstants.hpp"
#include <dlfcn.h>
#include <deviceinfo.h>
#include "hidebug/hidebug.h"
#include "hidebug/hidebug_type.h"
#endif

#ifdef KONAN_OHOS
namespace {

constexpr int OHOS_HIDEBUG_MIN_API = 23;
constexpr size_t LARGE_BUFFER_SIZE = 64 * 1024;
constexpr size_t LARGE_BUFFER_RESERVED = 20;
constexpr size_t SMALL_BUFFER_SIZE = 1004;
constexpr int FRAME_NO_WIDTH = 2;
constexpr int PC_ADDR_WIDTH = 16;

using OHHiDebugSetCrashObjFn = uint64_t (*)(HiDebug_CrashObjType type, void* address);

// Defined in Throwable.kt and ObjCExportUtils.kt. Both functions are actual
// Kotlin runtime producers and therefore need the C-to-Kotlin stub annotation
// when the precise-stackmap runtime is compiled.
extern "C" EXPORT_FOR_CPP_RUNTIME_DECL OBJ_GETTER(Kotlin_Throwable_getStackTrace, KRef throwable);
extern "C" EXPORT_FOR_CPP_RUNTIME_DECL OBJ_GETTER(Kotlin_Throwable_getMessage, KRef throwable);
extern "C" __attribute__((weak)) void set_fatal_message(const char* message);

OHHiDebugSetCrashObjFn resolveOHHiDebugSetCrashObj() {
    static OHHiDebugSetCrashObjFn function = reinterpret_cast<OHHiDebugSetCrashObjFn>(
            dlsym(RTLD_DEFAULT, "OH_HiDebug_SetCrashObj"));
    return function;
}

std::string getExceptionSummary(KRef exception) {
    if (exception == nullptr) {
        return "unknown";
    }

    try {
        const TypeInfo* typeInfo = exception->type_info();
        if (typeInfo == nullptr) {
            return "unknown";
        }

        std::string result = typeInfo->fqName();
        ObjHolder messageHolder;
        KRef message = Kotlin_Throwable_getMessage(exception, messageHolder.slot());
        if (message != nullptr) {
            result += ": ";
            result += kotlin::to_string<KStringConversionMode::UNCHECKED>(message);
        }
        return result;
    } catch (...) {
        // Exception reporting must not recursively enter the terminate path.
        return "unknown";
    }
}

std::string modulePath(const Dl_info& info, uintptr_t address, const std::vector<MapsEntry>& mapCache) {
    std::string path = BuildIdUtils::findSoPathFromMaps(address, mapCache);
    if (path.empty() && info.dli_fname != nullptr) {
        path = info.dli_fname;
    }
    return path.empty() ? "<unknown>" : path;
}

std::string moduleName(const std::string& path) {
    const size_t slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

uintptr_t codeOffset(uintptr_t address, uintptr_t imageBase) {
    // The old OHOS formatter reports the return-PC offset (address-base-1),
    // while avoiding unsigned underflow for malformed or unavailable bases.
    return address > imageBase ? address - imageBase - 1 : 0;
}

size_t getFatalMessageSize(bool useCrashObject) {
    return useCrashObject ? LARGE_BUFFER_SIZE - LARGE_BUFFER_RESERVED : SMALL_BUFFER_SIZE;
}

size_t utf8PrefixSize(const std::string& text, size_t maximum) {
    if (text.size() <= maximum) {
        return text.size();
    }

    size_t codePointStart = maximum;
    while (codePointStart > 0 && (static_cast<unsigned char>(text[codePointStart]) & 0xc0) == 0x80) {
        --codePointStart;
    }
    if (codePointStart == maximum) {
        return maximum;
    }
    return codePointStart;
}

std::string boundedUtf8(const std::string& text, size_t maximum) {
    return text.substr(0, utf8PrefixSize(text, maximum));
}

std::string buildReasonPrefix(const std::string& heading, const std::string& reason,
                              const std::string& requiredSuffix, size_t messageSize) {
    if (heading.size() + requiredSuffix.size() >= messageSize) {
        return boundedUtf8(heading + requiredSuffix, messageSize);
    }
    const size_t reasonBudget = messageSize - heading.size() - requiredSuffix.size();
    return heading + boundedUtf8(reason, reasonBudget) + requiredSuffix;
}

std::string buildStandardBacktrace(const ArrayHeader* stackTrace,
                                   std::vector<MapsEntry>& mapCache,
                                   size_t messageSize,
                                   const std::string& reason) {
    std::string result = buildReasonPrefix(
        "\nUncaught Kotlin exception at following addresses:\nReason: ", reason, "\n", messageSize);
    if (stackTrace == nullptr) {
        return result;
    }

    uint32_t frameNumber = 0;
    for (uint32_t index = 0; index < stackTrace->count_; ++index) {
        const KNativePtr pointer = *PrimitiveArrayAddressOfElementAt<KNativePtr>(stackTrace, index);
        Dl_info info {};
        if (pointer == nullptr || dladdr(pointer, &info) == 0) {
            continue;
        }

        const uintptr_t address = reinterpret_cast<uintptr_t>(pointer);
        const std::string path = modulePath(info, address, mapCache);
        std::vector<uint8_t> buildId;
        const std::string buildIdString = BuildIdUtils::getSoBuildId(path, buildId);
        const std::string module = buildIdString.empty() ? path : path + "(" + buildIdString + ")";

        std::ostringstream frame;
        frame << "#" << std::setw(FRAME_NO_WIDTH) << std::setfill('0') << frameNumber
              << " pc " << std::setw(PC_ADDR_WIDTH) << std::setfill('0') << std::hex
              << codeOffset(address, reinterpret_cast<uintptr_t>(info.dli_fbase))
              << " " << module;
        if (info.dli_sname != nullptr) {
            const uintptr_t symbol = reinterpret_cast<uintptr_t>(info.dli_saddr);
            const uintptr_t symbolOffset = address > symbol ? address - symbol : 0;
            frame << " (" << info.dli_sname << "+0x" << std::hex << symbolOffset << ")";
        }
        frame << "\n";

        const std::string line = frame.str();
        if (result.size() >= messageSize || line.size() >= messageSize - result.size()) {
            break;
        }
        result += line;
        ++frameNumber;
    }
    return result;
}

std::string buildCompressedBacktrace(const ArrayHeader* stackTrace,
                                     std::vector<MapsEntry>& mapCache,
                                     size_t messageSize,
                                     const std::string& reason) {
    constexpr char kSectionSuffix[] = "\nsofiles:\n\naddresses:";
    std::string prefixWithSections = buildReasonPrefix(
        "\nUncaught Kotlin exception:\nReason: ", reason, kSectionSuffix, messageSize);
    const size_t sectionOffset = prefixWithSections.rfind(kSectionSuffix);
    if (sectionOffset == std::string::npos) {
        return prefixWithSections;
    }
    const std::string prefix = prefixWithSections.substr(0, sectionOffset + 1);
    std::vector<std::string> soFiles;
    std::string soFilesText;
    std::string addressesText;
    std::string previousIndex;

    if (stackTrace != nullptr) {
        for (uint32_t index = 0; index < stackTrace->count_; ++index) {
            const KNativePtr pointer = *PrimitiveArrayAddressOfElementAt<KNativePtr>(stackTrace, index);
            Dl_info info {};
            if (pointer == nullptr || dladdr(pointer, &info) == 0) {
                continue;
            }

            const uintptr_t address = reinterpret_cast<uintptr_t>(pointer);
            const std::string path = modulePath(info, address, mapCache);
            std::vector<uint8_t> buildId;
            const std::string buildIdString = BuildIdUtils::getSoBuildId(path, buildId);
            const std::string module = buildIdString.empty()
                    ? moduleName(path)
                    : moduleName(path) + "(" + buildIdString + ")";

            int moduleIndex = -1;
            for (size_t candidate = 0; candidate < soFiles.size(); ++candidate) {
                if (soFiles[candidate] == module) {
                    moduleIndex = static_cast<int>(candidate);
                    break;
                }
            }
            const bool newModule = moduleIndex == -1;
            if (newModule) {
                moduleIndex = static_cast<int>(soFiles.size());
            }

            const std::string indexText = std::to_string(moduleIndex);
            std::ostringstream addressStream;
            addressStream << "0x" << std::hex << codeOffset(address, reinterpret_cast<uintptr_t>(info.dli_fbase));
            const std::string addressText = (previousIndex.empty() || previousIndex != indexText)
                    ? "\n[" + indexText + "] " + addressStream.str()
                    : " " + addressStream.str();
            const std::string candidateModules = newModule
                    ? (soFilesText.empty() ? module : soFilesText + "," + module)
                    : soFilesText;
            const std::string candidateAddresses = addressesText + addressText;
            const std::string candidate = prefix + "sofiles:\n" + candidateModules +
                    "\naddresses:" + candidateAddresses;
            if (candidate.size() >= messageSize) {
                break;
            }

            if (newModule) {
                soFiles.push_back(module);
                soFilesText = candidateModules;
            }
            addressesText = candidateAddresses;
            previousIndex = indexText;
        }
    }

    return prefix + "sofiles:\n" + soFilesText + "\naddresses:" + addressesText;
}

void ReportBacktraceToOhosLog(KRef exception) {
    try {
        const int apiVersion = OH_GetSdkApiVersion();
        OHHiDebugSetCrashObjFn setCrashObj = resolveOHHiDebugSetCrashObj();
        const bool useCrashObject = apiVersion >= OHOS_HIDEBUG_MIN_API && setCrashObj != nullptr;
        const bool useFatalMessage = set_fatal_message != nullptr;
        if (!useCrashObject && !useFatalMessage) {
            return;
        }

        ObjHolder stackTraceHolder;
        KRef stackTraceObject = Kotlin_Throwable_getStackTrace(exception, stackTraceHolder.slot());
        const ArrayHeader* stackTrace = stackTraceObject == nullptr ? nullptr : stackTraceObject->array();
        std::vector<MapsEntry> mapCache = BuildIdUtils::parseMapsFile();
        const std::string reason = getExceptionSummary(exception);

        // A missing API-23 crash-object symbol must use the small fatal-message
        // budget even when the device advertises API 23 or newer.
        const size_t messageSize = getFatalMessageSize(useCrashObject);
        const std::string fatalMessage = useCrashObject
                ? buildStandardBacktrace(stackTrace, mapCache, messageSize, reason)
                : buildCompressedBacktrace(stackTrace, mapCache, messageSize, reason);

        // HiDebug retains the pointer until the crash is recorded. This static
        // storage also prevents a temporary string from going out of scope.
        static std::string publishedMessage;
        publishedMessage.assign(fatalMessage, 0, utf8PrefixSize(fatalMessage, messageSize));
        if (useCrashObject) {
            setCrashObj(HIDEBUG_CRASHOBJ_STRING, const_cast<char*>(publishedMessage.c_str()));
        } else if (useFatalMessage) {
            set_fatal_message(publishedMessage.c_str());
        }
    } catch (...) {
        // DFX is best effort and must never replace the normal abort path.
    }
}

} // namespace
#endif

// Defined in RuntimeUtils.kt
extern "C" EXPORT_FOR_CPP_RUNTIME_DECL void Kotlin_runUnhandledExceptionHook(KRef exception);
extern "C" EXPORT_FOR_CPP_RUNTIME_DECL void ReportUnhandledException(KRef exception);

NO_SAFEPOINT
void ThrowException(KRef exception) {
  RuntimeAssert(exception != nullptr && IsInstanceInternal(exception, theThrowableTypeInfo),
                "Throwing something non-throwable");
  ExceptionObjHolder::Throw(exception);
}

void ThrowIllegalStateExceptionFromCString(const char* message) {
  fflush(stderr);
  // Called from cinterop stub (Native state). Use CalledFromNativeGuard so Kotlin_initRuntimeIfNeeded()
  // runs and thread is registered before we switch to Runnable and call Kotlin code.
  kotlin::CalledFromNativeGuard guard(/* reentrant = */ true);
  ObjHolder holder;
  std::string fullMessage = message ? message : "";
  CreateStringFromCString(fullMessage.c_str(), holder.slot());
  ThrowIllegalStateExceptionWithMessage(holder.obj());
}

NO_SAFEPOINT
void RUNTIME_NORETURN HandleCurrentExceptionWhenLeavingKotlinCode() {
  try {
      std::rethrow_exception(std::current_exception());
  } catch (ExceptionObjHolder& e) {
      std::terminate();  // Terminate when it's a kotlin exception.
  }
}

namespace {

class {
    /**
     * Timeout 5 sec for concurrent (second) terminate attempt to give a chance the first one to finish.
     * If the terminate handler hangs for 5 sec it is probably fatally broken, so let's do abnormal _Exit in that case.
     */
    unsigned int timeoutSec = 5;
    std::atomic<int> terminatingFlag = 0;
  public:
    template <class Fun> RUNTIME_NORETURN void operator()(Fun block) {
      if (kotlin::std_support::atomic_compare_exchange_strong(terminatingFlag, 0, 1)) {
        block();
        // block() is supposed to be NORETURN, otherwise go to normal abort()
        std::abort();
      } else {
        kotlin::NativeOrUnregisteredThreadGuard guard(/* reentrant = */ true);
        sleep(timeoutSec);
        // We come here when another terminate handler hangs for 5 sec, that looks fatally broken. Go to forced exit now.
      }
      _Exit(EXIT_FAILURE); // force exit
    }
} concurrentTerminateWrapper;

NO_SAFEPOINT
void RUNTIME_NORETURN terminateWithUnhandledException(KRef exception) {
    kotlin::AssertThreadState(kotlin::ThreadState::kRunnable);
    concurrentTerminateWrapper([exception]() {
        ReportUnhandledException(exception);

        // Just in case.
        // At this stage we are more interested in the exception than in the thread state checker failure.
        kotlin::CallsCheckerIgnoreGuard ignoreCallChecks;

#if KONAN_REPORT_BACKTRACE_TO_IOS_CRASH_LOG
        ReportBacktraceToIosCrashLog(exception);
#endif

#ifdef KONAN_OHOS
        ReportBacktraceToOhosLog(exception);
#endif

        kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);

        // Best effort to make sure the reported exception gets actually printed:
        konan::consoleFlush();

        std::abort();
    });
}

HAS_SAFEPOINT
void processUnhandledException(KRef exception) noexcept {
    kotlin::AssertThreadState(kotlin::ThreadState::kRunnable);
    try {
        Kotlin_runUnhandledExceptionHook(exception);
    } catch (ExceptionObjHolder& e) {
        terminateWithUnhandledException(e.GetExceptionObject());
    }
}

} // namespace

PERFORMANCE_INLINE RUNTIME_NOTHROW OBJ_GETTER(Kotlin_getExceptionObject, void* holder) {
    RETURN_OBJ(static_cast<ExceptionObjHolder*>(holder)->GetExceptionObject());
}

namespace {
// Copy, move and assign would be safe, but not much useful, so let's delete all (rule of 5)
class TerminateHandler : private kotlin::Pinned {
  RUNTIME_NORETURN static void queuedHandler() {
      concurrentTerminateWrapper([]() {
          // Not a Kotlin exception - call default handler
          instance().queuedHandler_();
      });
  }

  // In fact, it's safe to call my_handler directly from outside: it will do the job and then invoke original handler,
  // even if it has not been initialized yet. So one may want to make it public and/or not the class member
  RUNTIME_NORETURN static void kotlinHandler() {
      if (auto currentException = std::current_exception()) {
        try {
          std::rethrow_exception(currentException);
        } catch (ExceptionObjHolder& e) {
          // Both thread states are allowed here because there is no guarantee that
          // C++ runtime will unwind the stack for an unhandled exception. Thus there
          // is no guarantee that state switches made on interop borders will be rolled back.

          // Moreover, a native code can catch an exception thrown by a Kotlin callback,
          // store it to a global and then re-throw it in another thread which is not attached
          // to the Kotlin runtime. To handle this case, use the CalledFromNativeGuard.
          // TODO: Forbid throwing Kotlin exceptions through the interop border to get rid of this case.
          kotlin::CalledFromNativeGuard guard(/* reentrant = */ true);
          processUnhandledException(e.GetExceptionObject());
          terminateWithUnhandledException(e.GetExceptionObject());
        } catch (...) {
          // Not a Kotlin exception - call default handler
          kotlin::NativeOrUnregisteredThreadGuard guard(/* reentrant = */ true);
          queuedHandler();
        }
      }
      // Come here in case of direct terminate() call or unknown exception - go to default terminate handler.
      kotlin::NativeOrUnregisteredThreadGuard guard(/* reentrant = */ true);
      queuedHandler();
  }

  using QH = __attribute__((noreturn)) void(*)();
  QH queuedHandler_;

  /// Use machinery like Meyers singleton to provide thread safety
  TerminateHandler()
    : queuedHandler_((QH)std::set_terminate(kotlinHandler)) {}

  static TerminateHandler& instance() {
    static TerminateHandler singleton [[clang::no_destroy]];
    return singleton;
  }

  // Dtor might be in use to restore original handler. However, consequent install
  // will not reconstruct handler anyway, so let's keep dtor deleted to avoid confusion.
  ~TerminateHandler() = delete;
public:
  /// First call will do the job, all consequent will do nothing.
  static void install() {
    instance(); // Use side effect of warming up
  }
};
} // anon namespace

// Use one public function to limit access to the class declaration
void SetKonanTerminateHandler() {
  TerminateHandler::install();
}

HAS_SAFEPOINT
extern "C" void RUNTIME_NORETURN Kotlin_terminateWithUnhandledException(KRef exception) {
    kotlin::AssertThreadState(kotlin::ThreadState::kRunnable);
    terminateWithUnhandledException(exception);
}

HAS_SAFEPOINT
extern "C" void Kotlin_processUnhandledException(KRef exception) {
    kotlin::AssertThreadState(kotlin::ThreadState::kRunnable);
    processUnhandledException(exception);
}

HAS_SAFEPOINT
void kotlin::ProcessUnhandledException(KRef exception) noexcept {
    // This may be called from any state, do reentrant state switch to runnable.
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kRunnable, /* reentrant = */ true);
    processUnhandledException(exception);
}

HAS_SAFEPOINT
void RUNTIME_NORETURN kotlin::TerminateWithUnhandledException(KRef exception) noexcept {
    // This may be called from any state, do reentrant state switch to runnable.
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kRunnable, /* reentrant = */ true);
    terminateWithUnhandledException(exception);
}

void ThrowInvalidMutabilityException(KConstRef where)
{
    // Declared RUNTIME_NORETURN: RuntimeAssert returns when runtime assertions only log,
    // which would fall through into the next function. Writing into a permanent object
    // is a runtime/compiler bug under every memory manager, so fail unconditionally.
    RuntimeFail("Invalid mutability for object at %p", where);
}
