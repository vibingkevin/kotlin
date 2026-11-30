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

#include "CpuSamplerServicePriority.h"

#include "Logging.hpp"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <cerrno>
#include <pthread.h>
#include <sched.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {

void BoostCpuSamplerServicePriority(const char* role) noexcept {
    const pid_t tid = static_cast<pid_t>(syscall(__NR_gettid));
    int fifo = 0;
    sched_param sp{};
    sp.sched_priority = sched_get_priority_min(SCHED_FIFO);
    if (sp.sched_priority < 1) {
        sp.sched_priority = 1;
    }
    if (pthread_setschedparam(pthread_self(), SCHED_FIFO, &sp) == 0) {
        fifo = 1;
    }
    const int fifoErr = fifo ? 0 : errno;
    int niceVal = 99;
    int niceErr = 0;
    const int kNices[] = {-20, -10, -5, -1};
    for (int n : kNices) {
        errno = 0;
        if (setpriority(PRIO_PROCESS, tid, n) == 0) {
            niceVal = n;
            niceErr = 0;
            break;
        }
        niceErr = errno;
    }
    RuntimeLogInfo(
        {kotlin::logging::Tag::kRT},
        "DFX %s sched tid=%d fifo=%d fifoErrno=%d nice=%d niceErrno=%d",
        role != nullptr ? role : "svc",
        static_cast<int>(tid),
        fifo,
        fifoErr,
        niceVal,
        niceErr);
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#else

namespace kotlin {
namespace dfx {
namespace profiling {

void BoostCpuSamplerServicePriority(const char* /*role*/) noexcept {}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
