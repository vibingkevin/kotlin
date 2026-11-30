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

#ifndef RUNTIME_MM_CPU_SAMPLER_PAUSE_H
#define RUNTIME_MM_CPU_SAMPLER_PAUSE_H

#include <cstddef>
#include <cstdint>

#include "ProfilingTypes.h"

namespace kotlin {
namespace dfx {
namespace profiling {

namespace sampler_pause {

/** New CpuSampler session: reset pause marker stream only (not g_stwPauseDepth / open interval). */
void Reset() noexcept;

void OnStwBegin() noexcept;
void OnStwWorldStopped(bool samplerRunning) noexcept;
void OnStwEnd() noexcept;

/** Close in-flight pause interval (e.g. on stop). */
void CloseOpenInterval(uint64_t endNs) noexcept;

bool IsPaused() noexcept;

bool HasPauseStream() noexcept;
size_t PeekPauseStream(PauseMarker* out, size_t max) noexcept;
void ConsumePauseStream(size_t n) noexcept;

uint64_t PauseDroppedCount() noexcept;

} // namespace sampler_pause

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_CPU_SAMPLER_PAUSE_H
