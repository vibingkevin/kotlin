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

#ifndef RUNTIME_MM_STACK_CAPTURE_H
#define RUNTIME_MM_STACK_CAPTURE_H

#include <cstdint>

// Only the shared flag constants are needed; the profiling types themselves live in this header
// (SrcProfilingTypes.hpp was a duplicate of ProfilingTypes.h with the same include guard).
#include "ProfilingTypes.h"


namespace kotlin {
namespace dfx {
namespace profiling {

struct CaptureResult {
    uint16_t depth = 0;
    uint16_t flags = 0;
};

// Captures return PCs for the calling thread. [0] is innermost after skipFrames.
CaptureResult CaptureCurrentThreadStack(
        uintptr_t* outPcs,
        uint16_t maxDepth,
        uint16_t skipFrames) noexcept;

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_STACK_CAPTURE_H
