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
 *
 * Signal-context only. No malloc / locks / libbacktrace / GetStackFrame.
 */

#ifndef RUNTIME_MM_ASYNC_SAFE_FP_UNWIND_H
#define RUNTIME_MM_ASYNC_SAFE_FP_UNWIND_H

#include <cstdint>

#include "ProfilingTypes.h"

namespace kotlin {
namespace dfx {
namespace profiling {

struct UnwindResult {
    uint16_t depth = 0;
    uint16_t flags = 0;
};

// [ucontext] is ucontext_t* from the POSIX signal handler (untyped at this boundary only).
UnwindResult AsyncSafeUnwindFromUcontext(
    const void* ucontext, uintptr_t* outPcs, uint16_t maxDepth) noexcept;

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_ASYNC_SAFE_FP_UNWIND_H
