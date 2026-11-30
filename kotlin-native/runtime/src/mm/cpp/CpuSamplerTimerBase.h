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

#ifndef RUNTIME_MM_CPU_SAMPLER_TIMER_BASE_H
#define RUNTIME_MM_CPU_SAMPLER_TIMER_BASE_H

#include <memory>

#include "CpuSamplerCommon.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class CpuSamplerTimer;

/** How to wait for the next wall-clock tick; [runLoop] runs on the timer thread. */
class CpuSamplerTimerBase {
public:
    virtual ~CpuSamplerTimerBase() = default;

    virtual CpuSamplerTimerType Type() const noexcept = 0;

    virtual void RunLoop(CpuSamplerTimer& timer) noexcept = 0;

protected:
    CpuSamplerTimerBase() noexcept = default;
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_TIMER_BASE_H
