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

#ifndef RUNTIME_MM_CPU_SAMPLER_COMMON_H
#define RUNTIME_MM_CPU_SAMPLER_COMMON_H

#include <cstddef>
#include <cstdint>

namespace kotlin {
namespace dfx {
namespace profiling {

enum class CpuSamplerTimerType : std::uint8_t {
    K_NONE = 0,
    K_TIMER_FD = 1,
    K_NANOSLEEP = 2,
};

using CpuSamplerTimerIsRunningFn = bool (*)(void* ctx) noexcept;
using CpuSamplerTimerTickFn = void (*)(void* ctx) noexcept;

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_COMMON_H
