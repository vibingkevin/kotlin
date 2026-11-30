/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "ThreadDump.hpp"

#include "gmock/gmock.h"
#include "gtest/gtest.h"

#include "Common.h"
#include "Porting.h"

#if KONAN_OHOS && defined(__x86_64__)
#include <chrono>
#include <thread>

#include "NativeStackAnchor.hpp"
#include "TestSupport.hpp"
#endif

using namespace kotlin;

#if KONAN_OHOS

#if defined(__x86_64__)
namespace {

constexpr auto kThreadReadyTimeout = std::chrono::seconds(2);
constexpr auto kThreadReadyPollInterval = std::chrono::milliseconds(1);
constexpr int kStackAdjustmentBytes = sizeof(uintptr_t);
constexpr size_t kMinimumRecoveredFrameCount = 3;

// Model native code that uses RBP as a general register and adjusts RSP.
NO_INLINE void waitWithoutFramePointer(int& ready, const int& done) {
    // Keep the input addresses in RDI and RSI while RBP is cleared.
    asm volatile(
            "movq %%rbp, %%r11\n\t"
            "pushq $0\n\t"
            "xorl %%ebp, %%ebp\n\t"
            "movl $1, (%0)\n\t"
            "1: pause\n\t"
            "cmpl $0, (%1)\n\t"
            "je 1b\n\t"
            "addq $%c2, %%rsp\n\t"
            "movq %%r11, %%rbp"
            :
            : "D"(&ready), "S"(&done), "i"(kStackAdjustmentBytes)
            : "r11", "cc", "memory");
}

NO_INLINE void enterFramelessNativeCode(int& ready, const int& done) {
    void* frame = __builtin_frame_address(0);
    asm volatile("" : : "r"(frame) : "memory");
    Kotlin_mm_switchThreadStateNativeWithStackAnchor();
    waitWithoutFramePointer(ready, done);
    Kotlin_mm_switchThreadStateRunnable();
}

} // namespace

TEST(ThreadDumpTest, AnchorFallbackUsesTwoFilteredPrimaryFrames) {
    EXPECT_TRUE(thread_dump::shouldUseNativeStackAnchorFallback(2, 3));
    EXPECT_FALSE(thread_dump::shouldUseNativeStackAnchorFallback(3, 4));
    EXPECT_FALSE(thread_dump::shouldUseNativeStackAnchorFallback(2, 2));
}

TEST(ThreadDumpTest, NativeStackAnchorRestoresNestedCallbackFrames) {
    thread_dump::NativeStackAnchorStack anchors;
    const thread_dump::NativeStackAnchor outer{0x1000, 0x2000};
    const thread_dump::NativeStackAnchor inner{0x3000, 0x4000};

    anchors.setCurrent(outer);
    anchors.pushCurrent();
    EXPECT_EQ(0u, anchors.current().framePointer);
    anchors.setCurrent(inner);
    anchors.pushCurrent();
    anchors.setCurrent({0x5000, 0x6000});
    anchors.popCurrent();
    EXPECT_EQ(inner.framePointer, anchors.current().framePointer);
    anchors.clearCurrent();
    anchors.popCurrent();
    EXPECT_EQ(outer.framePointer, anchors.current().framePointer);
}

TEST(ThreadDumpTest, AnchorFallbackThresholdMatchesSignalCaptureLimit) {
    EXPECT_TRUE(thread_dump::shouldUseNativeStackAnchorFallback(2, 3));
    EXPECT_FALSE(thread_dump::shouldUseNativeStackAnchorFallback(3, 4));
}

TEST(ThreadDumpTest, CaptureAcrossFramelessNativeCode) {
    int ready = 0;
    int done = 0;
    uint64_t tid = 0;
    std::thread target([&] {
        ScopedMemoryInit memory;
        tid = static_cast<uint64_t>(konan::currentThreadId());
        enterFramelessNativeCode(ready, done);
    });
    const auto deadline = std::chrono::steady_clock::now() + kThreadReadyTimeout;
    while (__atomic_load_n(&ready, __ATOMIC_ACQUIRE) == 0 && std::chrono::steady_clock::now() < deadline) {
        std::this_thread::sleep_for(kThreadReadyPollInterval);
    }
    const bool entered = __atomic_load_n(&ready, __ATOMIC_ACQUIRE) != 0;
    auto status = thread_dump::CaptureStatus::FAILED;
    auto frames = entered ? thread_dump::captureThreadStack(tid, thread_dump::kSingleCaptureBudgetMs, status)
                          : StackTrace<>{};
    __atomic_store_n(&done, 1, __ATOMIC_RELEASE);
    target.join();

    ASSERT_TRUE(entered);
    ASSERT_EQ(status, thread_dump::CaptureStatus::CAPTURED);
    // Require a caller recovered from the stack beyond the interrupted PC and the anchor.
    EXPECT_GE(frames.size(), kMinimumRecoveredFrameCount);
}
#endif // __x86_64__

TEST(ThreadDumpTest, ExclusiveMutex) {
    ASSERT_TRUE(thread_dump::tryAcquireDumpExclusive());
    EXPECT_TRUE(thread_dump::isDumpExclusiveHeld());
    EXPECT_FALSE(thread_dump::tryAcquireDumpExclusive());
    thread_dump::releaseDumpExclusive();
    EXPECT_FALSE(thread_dump::isDumpExclusiveHeld());
    EXPECT_TRUE(thread_dump::tryAcquireDumpExclusive());
    thread_dump::releaseDumpExclusive();
}

TEST(ThreadDumpTest, CaptureCurrentThreadStack) {
    auto tid = static_cast<uint64_t>(konan::currentThreadId());
    auto frames = thread_dump::captureThreadStack(tid);
    auto symbolic = GetStackTraceStrings(frames.data());
    EXPECT_EQ(symbolic.size(), frames.size());
    EXPECT_LE(frames.size(), thread_dump::kMaxUserVisibleStackFrames);
}

TEST(ThreadDumpTest, FileDumpsRejectInvalidFileDescriptor) {
    const auto tid = static_cast<uint64_t>(konan::currentThreadId());
    EXPECT_FALSE(thread_dump::dumpThreadStackToFd(tid, -1));
    EXPECT_FALSE(thread_dump::dumpAllThreadStacksToFd(-1));
}

#else

TEST(ThreadDumpTest, NonOhosStubs) {
    // Non-OHOS: empty implementations must keep the pre-existing behaviour and
    // stay inert (list empty, captures empty, dumps fail).
    EXPECT_TRUE(thread_dump::tryAcquireDumpExclusive());
    EXPECT_FALSE(thread_dump::isDumpExclusiveHeld());
    EXPECT_TRUE(thread_dump::listThreads().empty());
    EXPECT_EQ(thread_dump::captureThreadStack(1).size(), 0u);
    EXPECT_FALSE(thread_dump::dumpThreadStack(1));
    EXPECT_FALSE(thread_dump::dumpAllThreadStacks());
    EXPECT_FALSE(thread_dump::dumpThreadStackToFd(1, -1));
    EXPECT_FALSE(thread_dump::dumpAllThreadStacksToFd(-1));
}

#endif
