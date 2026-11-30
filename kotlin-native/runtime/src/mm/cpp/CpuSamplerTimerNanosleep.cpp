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

#include "CpuSamplerTimerBase.h"

#include "CpuSamplerTimer.h"
#include "Logging.hpp"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <errno.h>
#include <time.h>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

void addIntervalUs(timespec* ts, int intervalUs) noexcept {
    ts->tv_nsec += static_cast<long>(intervalUs) * 1000L;
    while (ts->tv_nsec >= 1000000000L) {
        ts->tv_nsec -= 1000000000L;
        ts->tv_sec += 1;
    }
}

bool timespecLess(const timespec& a, const timespec& b) noexcept {
    if (a.tv_sec != b.tv_sec) {
        return a.tv_sec < b.tv_sec;
    }
    return a.tv_nsec < b.tv_nsec;
}

void sleepUntilAbs(const timespec& deadline, CpuSamplerTimer& timer) noexcept {
    constexpr int64_t kMaxNudgeNs = 50'000;

    while (timer.PollSamplerRunning()) {
        timespec now{};
        if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) {
            return;
        }
        if (!timespecLess(now, deadline)) {
            return;
        }
        const int rc = clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &deadline, nullptr);
        if (rc == 0) {
            return;
        }
        if (rc == EINTR) {
            continue;
        }
        if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) {
            return;
        }
        if (!timespecLess(now, deadline)) {
            return;
        }
        const int64_t remNs =
                (static_cast<int64_t>(deadline.tv_sec) - static_cast<int64_t>(now.tv_sec)) * 1000000000LL
                + (static_cast<int64_t>(deadline.tv_nsec) - static_cast<int64_t>(now.tv_nsec));
        if (remNs <= 0) {
            return;
        }
        const int64_t nudgeNs = remNs < kMaxNudgeNs ? remNs : kMaxNudgeNs;
        timespec rel{};
        rel.tv_nsec = static_cast<long>(nudgeNs);
        nanosleep(&rel, nullptr);
    }
}

} // namespace

class CpuSamplerTimerNanosleep final : public CpuSamplerTimerBase {
public:
    CpuSamplerTimerType Type() const noexcept override { return CpuSamplerTimerType::K_NANOSLEEP; }

    void RunLoop(CpuSamplerTimer& timer) noexcept override {
        const int intervalUs = timer.WallIntervalUs();
        RuntimeLogInfo({kotlin::logging::Tag::kRT}, "DFX nanosleep wall clock IntervalUs=%d", intervalUs);
        timespec nextDeadline{};
        clock_gettime(CLOCK_MONOTONIC, &nextDeadline);
        addIntervalUs(&nextDeadline, intervalUs);

        while (timer.PollSamplerRunning()) {
            timer.NoteWallWake(0);
            timer.DispatchWallTick();

            sleepUntilAbs(nextDeadline, timer);
            addIntervalUs(&nextDeadline, intervalUs);

            timespec nowAbs{};
            clock_gettime(CLOCK_MONOTONIC, &nowAbs);
            uint64_t skipped = 0;
            while (timespecLess(nextDeadline, nowAbs)) {
                addIntervalUs(&nextDeadline, intervalUs);
                ++skipped;
            }
            if (skipped > 0) {
                timer.NoteWallCatchUpSkipped(skipped);
            }
        }
    }
};

std::unique_ptr<CpuSamplerTimerBase> makeCpuSamplerTimerNanosleep() noexcept {
    return std::make_unique<CpuSamplerTimerNanosleep>();
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
