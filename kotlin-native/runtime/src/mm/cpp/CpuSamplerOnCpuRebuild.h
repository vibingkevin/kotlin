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

#ifndef RUNTIME_MM_CPU_SAMPLER_ON_CPU_REBUILD_H
#define RUNTIME_MM_CPU_SAMPLER_ON_CPU_REBUILD_H

#include <sys/types.h>

#include "CpuSamplerOnCpuThreads.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSampler;

namespace on_cpu_rebuild {

using ServiceTidFilter = CpuSamplerOnCpuThreads::ServiceTidFilter;

/** One on-CPU top-K refresh (same work as rebuild thread's rebuildOnce). */
void PrimeBusySet(CpuSampler* sampler, ServiceTidFilter isServiceTid) noexcept;

/** Spawns rebuild loop; throws std::system_error on thread creation failure. */
void StartWorker(CpuSampler* sampler, ServiceTidFilter isServiceTid);
void JoinWorker() noexcept;

bool IsWorkerTid(pid_t tid) noexcept;
pid_t WorkerTid() noexcept;

} // namespace on_cpu_rebuild

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_ON_CPU_REBUILD_H
