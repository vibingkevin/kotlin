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

#ifndef RUNTIME_MM_CPU_SAMPLER_SIGNAL_SENDER_H
#define RUNTIME_MM_CPU_SAMPLER_SIGNAL_SENDER_H

#include <cstdint>
#include <sys/types.h>

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSampler;

namespace signal_sender {

/** Sampler threads not in the Kotlin roster (timer, rebuild, …). */
using ExtraServiceTidFilter = bool (*)(pid_t tid) noexcept;

int PickPoolN() noexcept;
bool OpenEventFds(int n) noexcept;
void StartWorkers(CpuSampler* sampler) noexcept;
void WakeWorkers() noexcept;
void JoinWorkers() noexcept;

void SetExtraServiceTidFilter(ExtraServiceTidFilter filter) noexcept;
bool IsPoolWorkerTid(pid_t tid) noexcept;

void OnWallTimerTick(CpuSampler* sampler) noexcept;

void ResetSessionCounters() noexcept;

int PoolN() noexcept;

uint64_t TgkillSentCount() noexcept;
uint64_t TickMergedCount() noexcept;
uint64_t TickMergedByWorker(int worker) noexcept;
uint64_t BusyFireCount() noexcept;
uint64_t SprayNsAvg() noexcept;
uint64_t SprayNsMax() noexcept;

} // namespace signal_sender

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_SIGNAL_SENDER_H
