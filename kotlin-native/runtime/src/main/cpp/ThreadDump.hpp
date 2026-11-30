/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef RUNTIME_THREAD_DUMP_H
#define RUNTIME_THREAD_DUMP_H

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "Memory.h"
#if KONAN_OHOS && defined(__x86_64__)
#include "NativeStackAnchor.hpp"
#endif
#include "StackTrace.hpp"
#include "Types.h"

namespace kotlin {
namespace thread_dump {

// Upper bound on user-visible frames (after skipping diagnostic frames); beyond it the stack bottom is dropped,
// keeping the top.
constexpr size_t kMaxUserVisibleStackFrames = 128;
// One remote capture waits at most this long. A dump-all walk passes a shorter remainder.
constexpr int64_t kSingleCaptureBudgetMs = 500;

// Why captureThreadStack returned the frames it did. Empty frames with CAPTURED are a real stack.
enum class CaptureStatus : uint8_t {
    CAPTURED = 0,
    NOT_REGISTERED = 1,
    TIMED_OUT = 2,
    FAILED = 3,
};

struct ThreadInfo {
    uint64_t tid = 0;
    const char* domain = "Unknown"; // "Kotlin" | "Native": which world the thread is executing in
    std::string osState = "Unknown"; // OS scheduling state: Running / Sleeping / DiskSleep / Stopped / Zombie
    std::string name; // may be empty
};

// These APIs have real implementations only on KONAN_OHOS; other platforms are no-ops (dumpMemory mutex not involved).

bool tryAcquireDumpExclusive() noexcept;
void releaseDumpExclusive() noexcept;
bool isDumpExclusiveHeld() noexcept;
void serviceSafePointIfNeeded() noexcept;

#if KONAN_OHOS && defined(__x86_64__)
void setNativeStackAnchor(uintptr_t framePointer, uintptr_t programCounter) noexcept;
void clearCurrentNativeStackAnchor() noexcept;
void clearNativeStackAnchor() noexcept;
void pushNativeStackAnchor() noexcept;
void popNativeStackAnchor() noexcept;
#endif

/** RAII wrapper around tryAcquireDumpExclusive / releaseDumpExclusive. */
class ExclusiveDumpGuard {
public:
    ExclusiveDumpGuard() noexcept : acquired_(tryAcquireDumpExclusive()) {}
    ~ExclusiveDumpGuard() {
        if (acquired_) {
            releaseDumpExclusive();
        }
    }
    explicit operator bool() const noexcept { return acquired_; }
    ExclusiveDumpGuard(const ExclusiveDumpGuard&) = delete;
    ExclusiveDumpGuard& operator=(const ExclusiveDumpGuard&) = delete;

private:
    bool acquired_;
};

std::vector<ThreadInfo> listThreads() noexcept;
StackTrace<> captureThreadStack(uint64_t tid) noexcept;
StackTrace<> captureThreadStack(uint64_t tid, int64_t budgetMs, CaptureStatus& status) noexcept;
bool dumpThreadStack(uint64_t tid) noexcept;
bool dumpAllThreadStacks() noexcept;
bool dumpThreadStackToFd(uint64_t tid, int fd) noexcept;
bool dumpAllThreadStacksToFd(int fd) noexcept;

} // namespace thread_dump
} // namespace kotlin

#ifdef __cplusplus
extern "C" {
#endif

OBJ_GETTER0(Kotlin_native_runtime_Debugging_listThreadsSnapshot);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpThreadStack(KRef, KLong tid);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpAllThreadStacks(KRef);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpThreadStackToFile(KRef, KLong tid, KInt fd);
RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpAllThreadStacksToFile(KRef, KInt fd);

#ifdef __cplusplus
} // extern "C"
#endif

#endif // RUNTIME_THREAD_DUMP_H
