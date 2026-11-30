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

#include "CpuSamplerTimerFactory.h"

#include "Logging.hpp"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <cerrno>
#include <cstdlib>
#include <cstring>
#include <strings.h>
#include <sys/timerfd.h>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

enum class WallTimerPreference : std::uint8_t {
    kAuto = 0,
    kTimerFd,
    kNanosleep,
};

WallTimerPreference wallTimerPreferenceFromEnv() noexcept {
    const char* v = std::getenv("KMP_DFX_WALL_TIMER");
    if (v == nullptr || v[0] == '\0') {
        return WallTimerPreference::kAuto;
    }
    if (strcasecmp(v, "timerfd") == 0) {
        return WallTimerPreference::kTimerFd;
    }
    if (strcasecmp(v, "nanosleep") == 0) {
        return WallTimerPreference::kNanosleep;
    }
    RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX KMP_DFX_WALL_TIMER=%s ignored; using auto (timerfd→nanosleep)",
        v);
    return WallTimerPreference::kAuto;
}

} // namespace

bool cpuSamplerTimerTimerFdProbeArm(int intervalUs, int* outFd) noexcept;
std::unique_ptr<CpuSamplerTimerBase> makeCpuSamplerTimerTimerFd() noexcept;
std::unique_ptr<CpuSamplerTimerBase> makeCpuSamplerTimerNanosleep() noexcept;

std::unique_ptr<CpuSamplerTimerBase> tryTimerFd(int intervalUs) noexcept {
    int probeFd = -1;
    if (!cpuSamplerTimerTimerFdProbeArm(intervalUs, &probeFd)) {
        return nullptr;
    }
    if (probeFd >= 0) {
        ::itimerspec disarmed{};
        // Probe fd is discarded; ignore disarm errors.
        (void)timerfd_settime(probeFd, 0, &disarmed, nullptr);
        close(probeFd);
    }
    return makeCpuSamplerTimerTimerFd();
}
std::unique_ptr<CpuSamplerTimerBase> CpuSamplerTimerFactory::Create(int intervalUs) noexcept {
    const WallTimerPreference pref = wallTimerPreferenceFromEnv();
    if (pref == WallTimerPreference::kNanosleep) {
        RuntimeLogInfo({kotlin::logging::Tag::kRT}, "DFX wall timer forced nanosleep");
        return makeCpuSamplerTimerNanosleep();
    }

    if (pref == WallTimerPreference::kTimerFd) {
        if (auto backend = tryTimerFd(intervalUs)) {
            return backend;
        }
        RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX timerfd unavailable errno=%d; forced fallback nanosleep",
        errno);
        return makeCpuSamplerTimerNanosleep();
    }

    if (auto backend = tryTimerFd(intervalUs)) {
        return backend;
    }
    RuntimeLogWarning(
        {kotlin::logging::Tag::kRT},
        "DFX timerfd unavailable errno=%d; fallback nanosleep",
        errno);
    return makeCpuSamplerTimerNanosleep();
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else

namespace kotlin {
namespace dfx {
namespace profiling {

std::unique_ptr<CpuSamplerTimerBase> CpuSamplerTimerFactory::Create(int /*intervalUs*/) noexcept {
    return nullptr;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
