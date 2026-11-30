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

#ifndef RUNTIME_MM_CPU_SAMPLER_SAMPLE_THREADS_H
#define RUNTIME_MM_CPU_SAMPLER_SAMPLE_THREADS_H

#include <cstddef>
#include <cstdint>

#include <sys/types.h>

namespace kotlin {
namespace dfx {
namespace profiling {

/** Maintains which OS tids are Kotlin workers (ThreadRegistry Register/Unregister). */
class CpuSamplerSampleThreads final {
public:
    CpuSamplerSampleThreads() = delete;

    /** Current roster size (discovery / hilog). */
    static int WorkerCount() noexcept;

    static void NotifyWorkerRegistered(pid_t tid, size_t nativeStackBytes) noexcept;

    static void NotifyWorkerUnregistered(pid_t tid) noexcept;

    /** Copy roster under lock; [out] must hold at least K_MAX_SAMPLE_TARGETS entries. */
    static void CopyWorkerList(pid_t* out, int* outCount) noexcept;

    static bool WorkerListContains(pid_t tid) noexcept;
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_SAMPLE_THREADS_H
