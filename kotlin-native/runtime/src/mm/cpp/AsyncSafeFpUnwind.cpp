/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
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

#include "AsyncSafeFpUnwind.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <ucontext.h>

#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

// Frame pointers chain upward (addresses grow on descending stacks); SP is the low watermark.
// Out-of-window FP must not be dereferenced (signal context — no faulting probes).
// When native stack bounds are unknown, keep the interrupted PC only and truncate.
constexpr size_t kFrameLinkWords = 2;
constexpr size_t kFrameLinkBytes = kFrameLinkWords * sizeof(uintptr_t);

struct StackCheck {
    uintptr_t low = 0;
    uintptr_t high = 0;
    bool known = false;
};

/** Registers captured from ucontext at the SIGPROF boundary (POSIX); consumed only in this TU. */
struct FpUnwindSeed {
    uintptr_t pc = 0;
    uintptr_t fp0 = 0;
    uintptr_t sp = 0;
    uintptr_t fpAlignMask = 0;
};

#if defined(__aarch64__) || defined(__x86_64__)

StackCheck stackCheckForSignalThread() noexcept {
    StackCheck sc{};
    if (auto* node = mm::ThreadRegistry::Instance().CurrentThreadDataNodeOrNull()) {
        const auto* td = node->Get();
        if (td->NativeStackBoundsKnown()) {
            sc.low = td->NativeStackLow();
            sc.high = td->NativeStackHigh();
            sc.known = true;
        }
    }
    return sc;
}

inline bool frameRecordFitsHigh(uintptr_t fp, uintptr_t high) noexcept {
    if (fp > high || high < kFrameLinkBytes) {
        return false;
    }
    return fp <= high - kFrameLinkBytes;
}

inline bool isPlausibleFp(uintptr_t fp, uintptr_t sp, const StackCheck& stack, uintptr_t alignMask) noexcept {
    if (!stack.known || fp == 0 || (fp & alignMask) != 0) {
        return false;
    }
    if (fp < stack.low || fp < sp) {
        return false;
    }
    return frameRecordFitsHigh(fp, stack.high);
}

UnwindResult unwindFromFramePointerChain(
    const FpUnwindSeed& seed, uintptr_t* outPcs, uint16_t maxDepth) noexcept {
    UnwindResult result{};
    const StackCheck stack = stackCheckForSignalThread();
    const uintptr_t pc = seed.pc;
    uintptr_t fp0 = seed.fp0;
    const uintptr_t sp = seed.sp;
    const uintptr_t fpAlignMask = seed.fpAlignMask;

    outPcs[0] = pc;
    result.depth = 1;
    if (!stack.known) {
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }
    if (result.depth >= maxDepth) {
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    // fp0 may be garbage from frameless native code; validate before dereference.
    if (!isPlausibleFp(fp0, sp, stack, fpAlignMask)) {
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    uintptr_t fp = fp0;
    while (result.depth < maxDepth) {
        if (!isPlausibleFp(fp, sp, stack, fpAlignMask)) {
            result.flags = K_FLAG_TRUNCATED;
            break;
        }

        // AArch64 / x86-64 RBP chain: [fp+0]=prev_fp, [fp+8]=return address
        const auto* frame = reinterpret_cast<const uintptr_t*>(fp);
        const uintptr_t nextFp = frame[0];
        const uintptr_t retPc = frame[1];

        if (retPc == 0) {
            break;
        }
        // Pre-check next fp so the following dereference only touches validated links.
        if (nextFp <= fp || !isPlausibleFp(nextFp, sp, stack, fpAlignMask)) {
            result.flags = K_FLAG_TRUNCATED;
            outPcs[result.depth++] = retPc;
            break;
        }

        outPcs[result.depth++] = retPc;
        fp = nextFp;
    }

    if (result.depth >= maxDepth) {
        result.flags = K_FLAG_TRUNCATED;
    }
    return result;
}

#endif // __aarch64__ || __x86_64__

} // namespace

#if defined(__aarch64__)

UnwindResult AsyncSafeUnwindFromUcontext(
    const void* ucontext, uintptr_t* outPcs, uint16_t maxDepth) noexcept {
    if (ucontext == nullptr || outPcs == nullptr || maxDepth == 0) {
        UnwindResult result{};
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    const auto* uc = static_cast<const ucontext_t*>(ucontext);
    // Linux/musl aarch64 mcontext: regs[0..30], separate sp/pc fields.
    const auto& mctx = uc->uc_mcontext;
    const uintptr_t pc = static_cast<uintptr_t>(mctx.pc);
    const uintptr_t fp0 = static_cast<uintptr_t>(mctx.regs[29]);
    const uintptr_t sp = static_cast<uintptr_t>(mctx.sp);
    constexpr uintptr_t kFpAlignmentMask = 0xFu;
    const FpUnwindSeed seed{pc, fp0, sp, kFpAlignmentMask};
    return unwindFromFramePointerChain(seed, outPcs, maxDepth);
}

#elif defined(__x86_64__)

#include <sys/ucontext.h>

UnwindResult AsyncSafeUnwindFromUcontext(
    const void* ucontext, uintptr_t* outPcs, uint16_t maxDepth) noexcept {
    if (ucontext == nullptr || outPcs == nullptr || maxDepth == 0) {
        UnwindResult result{};
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    const auto* uc = static_cast<const ucontext_t*>(ucontext);
    const auto& mctx = uc->uc_mcontext;
    const uintptr_t pc = static_cast<uintptr_t>(mctx.gregs[REG_RIP]);
    const uintptr_t fp0 = static_cast<uintptr_t>(mctx.gregs[REG_RBP]);
    const uintptr_t sp = static_cast<uintptr_t>(mctx.gregs[REG_RSP]);
    constexpr uintptr_t kFpAlignmentMask = 0x7u;
    const FpUnwindSeed seed{pc, fp0, sp, kFpAlignmentMask};
    return unwindFromFramePointerChain(seed, outPcs, maxDepth);
}

#else

UnwindResult AsyncSafeUnwindFromUcontext(
    const void* /*ucontext*/, uintptr_t* /*outPcs*/, uint16_t /*maxDepth*/) noexcept {
    UnwindResult result{};
    result.flags = K_FLAG_TRUNCATED;
    return result;
}

#endif // arch

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // !KONAN_DFX_PROFILING_ENABLED

namespace kotlin {
namespace dfx {
namespace profiling {

UnwindResult AsyncSafeUnwindFromUcontext(
    const void* /*ucontext*/, uintptr_t* /*outPcs*/, uint16_t /*maxDepth*/) noexcept {
    UnwindResult result{};
    result.flags = K_FLAG_TRUNCATED;
    return result;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // KONAN_DFX_PROFILING_ENABLED