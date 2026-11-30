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

#include "StackCapture.hpp"

#if (defined(KONAN_OHOS) || defined(KONAN_ANDROID)) && defined(__aarch64__)

#include <pthread.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

inline bool isAligned16(uintptr_t fp) noexcept {
    return (fp & 0xFu) == 0;
}

struct StackBounds {
    uintptr_t low = 0;
    uintptr_t high = 0;
    bool valid = false;
};

StackBounds currentStackBounds() noexcept {
    StackBounds b{};
    pthread_attr_t attr;
    if (pthread_getattr_np(pthread_self(), &attr) != 0) {
        return b;
    }
    void* base = nullptr;
    size_t size = 0;
    if (pthread_attr_getstack(&attr, &base, &size) != 0 || base == nullptr || size == 0) {
        pthread_attr_destroy(&attr);
        return b;
    }
    pthread_attr_destroy(&attr);
    b.low = reinterpret_cast<uintptr_t>(base);
    b.high = b.low + size;
    b.valid = b.high > b.low;
    return b;
}

inline bool fpInStack(uintptr_t fp, const StackBounds& b) noexcept {
    if (!b.valid) return false;
    // Need room for [fp][lr] (2 x uintptr_t).
    return fp >= b.low && fp + sizeof(uintptr_t) * 2 <= b.high && isAligned16(fp);
}

} // namespace

CaptureResult CaptureCurrentThreadStack(
        uintptr_t* outPcs,
        uint16_t maxDepth,
        uint16_t skipFrames) noexcept {
    CaptureResult result{};
    if (outPcs == nullptr || maxDepth == 0) {
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    const StackBounds bounds = currentStackBounds();
    uintptr_t fp = reinterpret_cast<uintptr_t>(__builtin_frame_address(0));
    if (!fpInStack(fp, bounds)) {
        // FFRT / no-FP threads: refuse walk rather than SEGV.
        result.flags = K_FLAG_TRUNCATED;
        return result;
    }

    uint16_t skipped = 0;
    while (result.depth < maxDepth && fp != 0) {
        if (!fpInStack(fp, bounds)) {
            result.flags = K_FLAG_TRUNCATED;
            break;
        }

        const auto* frame = reinterpret_cast<const uintptr_t*>(fp);
        const uintptr_t nextFp = frame[0];
        const uintptr_t retPc = frame[1];

        if (skipped < skipFrames) {
            ++skipped;
        } else {
            outPcs[result.depth++] = retPc;
        }

        if (nextFp == 0 || nextFp <= fp) {
            if (result.depth < maxDepth) {
                result.flags = K_FLAG_TRUNCATED;
            }
            break;
        }
        fp = nextFp;
    }

    if (result.depth >= maxDepth) {
        result.flags = K_FLAG_TRUNCATED;
    }
    return result;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else // neither OHOS nor Android

namespace kotlin {
namespace dfx {
namespace profiling {

CaptureResult CaptureCurrentThreadStack(
        uintptr_t* /*outPcs*/,
        uint16_t /*maxDepth*/,
        uint16_t /*skipFrames*/) noexcept {
    CaptureResult result{};
    result.flags = K_FLAG_TRUNCATED;
    return result;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
