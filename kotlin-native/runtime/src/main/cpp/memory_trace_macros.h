/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#ifndef RUNTIME_MEMORY_TRACE_MACROS_H
#define RUNTIME_MEMORY_TRACE_MACROS_H

#include "memory_trace.h"

#if (defined(KONAN_OHOS) || defined(PANDA_TARGET_OHOS)) && defined(HOOK_ENABLE)
#define KMP_TRACE_ENABLED 1
#endif

#ifdef KMP_TRACE_ENABLED

#include <deviceinfo.h>

#ifndef OHOS_RESTRACE_MIN_API
#define OHOS_RESTRACE_MIN_API 21
#endif

inline bool KmpTraceSupported() {
    static const bool supported = OH_GetSdkApiVersion() >= OHOS_RESTRACE_MIN_API;
    return supported;
}

#define MEMORY_TRACE_ALLOCATE(obj, size)                                            \
    do {                                                                            \
        if (KmpTraceSupported() && restrace) {                                      \
            restrace(RES_KMP_HEAP_MASK, (void*)(obj), (size_t)(size),               \
                     TAG_RES_KMP_HEAP_MASK, true);                                  \
        }                                                                           \
    } while (0)

#define MEMORY_TRACE_MOVE(from, to, size)                                           \
    do {                                                                            \
        if (KmpTraceSupported() && resTraceMove) {                                  \
            resTraceMove(RES_KMP_HEAP_MASK, (void*)(from), (void*)(to),             \
                         (size_t)(size));                                           \
        }                                                                           \
    } while (0)

#define MEMORY_TRACE_FREEREGION(start, size)                                        \
    do {                                                                            \
        if (KmpTraceSupported() && resTraceFreeRegion) {                            \
            resTraceFreeRegion(RES_KMP_HEAP_MASK, (void*)(start), (size_t)(size));  \
        }                                                                           \
    } while (0)

#else

#define MEMORY_TRACE_ALLOCATE(obj, size)     ((void)(obj), (void)(size))
#define MEMORY_TRACE_MOVE(from, to, size)    ((void)(from), (void)(to), (void)(size))
#define MEMORY_TRACE_FREEREGION(start, size) ((void)(start), (void)(size))

#endif // KMP_TRACE_ENABLED

#endif // RUNTIME_MEMORY_TRACE_MACROS_H
