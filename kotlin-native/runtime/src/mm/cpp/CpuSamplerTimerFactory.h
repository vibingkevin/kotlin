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

#ifndef RUNTIME_MM_CPU_SAMPLER_TIMER_FACTORY_H
#define RUNTIME_MM_CPU_SAMPLER_TIMER_FACTORY_H

#include <memory>

#include "CpuSamplerTimerBase.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSamplerTimerFactory final {
public:
    CpuSamplerTimerFactory() = delete;

    /**
     * Pick a wall-clock backend for [IntervalUs].
     * Default order: timerfd → nanosleep.
     * Override with env KMP_DFX_WALL_TIMER=timerfd|nanosleep.
     */
    static std::unique_ptr<CpuSamplerTimerBase> Create(int intervalUs) noexcept;
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_TIMER_FACTORY_H
