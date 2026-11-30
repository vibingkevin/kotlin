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

#ifndef RUNTIME_MM_PROFILING_PLATFORM_H
#define RUNTIME_MM_PROFILING_PLATFORM_H

/** Mobile POSIX targets with SIGPROF sampling (OHOS arm64/x64, KONAN_ANDROID). */
#if defined(KONAN_OHOS) || defined(KONAN_ANDROID)
#define KONAN_DFX_SIGPROF_PLATFORM 1
#else
#define KONAN_DFX_SIGPROF_PLATFORM 0
#endif

/**
 * Compile-time inclusion of the SR003 sampling data plane (mm bitcode).
 * Set to 0 when building a profiler-stub mm module; default 1 keeps OH/Android bodies.
 * Per-binary Debug vs Release is gated at runtime via [IsDfxProfilingActive] (Kotlin_needDebugInfo).
 */
#ifndef KONAN_DFX_PROFILING_BUILD
#define KONAN_DFX_PROFILING_BUILD 1
#endif

#if KONAN_DFX_SIGPROF_PLATFORM && KONAN_DFX_PROFILING_BUILD
#define KONAN_DFX_PROFILING_ENABLED 1
#else
#define KONAN_DFX_PROFILING_ENABLED 0
#endif

/** Legacy alias: timer/SIGPROF backend tracks [KONAN_DFX_PROFILING_ENABLED]. */
#if KONAN_DFX_PROFILING_ENABLED
#define KONAN_DFX_TIMER_BACKEND 1
#else
#define KONAN_DFX_TIMER_BACKEND 0
#endif

#endif // RUNTIME_MM_PROFILING_PLATFORM_H