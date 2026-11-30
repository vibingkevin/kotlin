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

#ifndef RUNTIME_MM_CPU_SAMPLER_SIGNAL_HANDLER_H
#define RUNTIME_MM_CPU_SAMPLER_SIGNAL_HANDLER_H

#include <atomic>
#include <cstdint>

#include "ProfilingTypes.h"

namespace kotlin {
namespace dfx {
namespace profiling {

/** Async-safe scope mirror (set on start/stop; read from handler + signal sender pool). */
extern std::atomic<int> g_samplerScopeValue;

namespace signal_handler {

ProfilingError InstallSigprofHandler() noexcept;
void UninstallSigprofHandler() noexcept;

uint64_t MonotonicNanosAsyncSafe() noexcept;

void ResetHandlerCounters() noexcept;

uint64_t HandlerEnterCount() noexcept;
uint64_t CpuFilterKeepCount() noexcept;
uint64_t CpuFilterSkipCount() noexcept;
uint64_t TimerOverrunsReportedCount() noexcept;
uint64_t TimerOverrunsCaughtCount() noexcept;
uint64_t StwDroppedCount() noexcept;

} // namespace signal_handler

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_SIGNAL_HANDLER_H
