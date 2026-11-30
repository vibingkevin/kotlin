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

#include "CpuSamplerStwBridge.h"

#include "CpuSampler.h"
#include "ProfilingGate.h"
#include "ProfilingPlatform.h"

void KonanDfxStwBegin(void) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!kotlin::dfx::profiling::IsDfxProfilingActive()) {
        return;
    }
    kotlin::dfx::profiling::CpuSampler::Instance().OnStwBegin();
#else
    (void)0;
#endif
}

void KonanDfxStwWorldStopped(void) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!kotlin::dfx::profiling::IsDfxProfilingActive()) {
        return;
    }
    kotlin::dfx::profiling::CpuSampler::Instance().OnStwWorldStopped();
#else
    (void)0;
#endif
}

void KonanDfxStwEnd(void) noexcept {
#if KONAN_DFX_TIMER_BACKEND
    if (!kotlin::dfx::profiling::IsDfxProfilingActive()) {
        return;
    }
    kotlin::dfx::profiling::CpuSampler::Instance().OnStwEnd();
#else
    (void)0;
#endif
}