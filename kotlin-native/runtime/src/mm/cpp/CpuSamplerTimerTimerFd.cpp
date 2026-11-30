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
#include "ProfilingTypes.h"

#include "ProfilingPlatform.h"

#if KONAN_DFX_PROFILING_ENABLED

#include <cerrno>
#include <fcntl.h>
#include <poll.h>
#include <sys/timerfd.h>
#include <time.h>
#include <unistd.h>

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

void intervalToTimespec(int intervalUs, timespec* ts) noexcept {
    if (intervalUs < 1) {
        intervalUs = 1;
    }
    ts->tv_sec = intervalUs / K_MICROSECONDS_PER_SECOND;
    ts->tv_nsec = static_cast<long>(intervalUs % K_MICROSECONDS_PER_SECOND) * K_NANOSECONDS_PER_MICROSECOND;
}

} // namespace

class CpuSamplerTimerTimerFd final : public CpuSamplerTimerBase {
public:
    CpuSamplerTimerTimerFd() noexcept = default;
    CpuSamplerTimerTimerFd(const CpuSamplerTimerTimerFd&) = delete;
    CpuSamplerTimerTimerFd& operator=(const CpuSamplerTimerTimerFd&) = delete;

    CpuSamplerTimerType Type() const noexcept override { return CpuSamplerTimerType::K_TIMER_FD; }

    void RunLoop(CpuSamplerTimer& timer) noexcept override {
        const int intervalUs = timer.WallIntervalUs();
        int tfd = -1;
        if (!arm(tfd, intervalUs)) {
            return;
        }
        RuntimeLogInfo({kotlin::logging::Tag::kRT}, "DFX timerfd wall clock IntervalUs=%d", intervalUs);
        constexpr int kPollTimeoutMs = 50;
        while (timer.PollSamplerRunning()) {
            pollfd pfd{};
            pfd.fd = tfd;
            pfd.events = POLLIN;
            const int pr = poll(&pfd, 1, kPollTimeoutMs);
            if (!timer.PollSamplerRunning()) {
                break;
            }
            if (pr < 0) {
                if (errno == EINTR) {
                    continue;
                }
                break;
            }
            if (pr == 0 || (pfd.revents & POLLIN) == 0) {
                continue;
            }
            uint64_t expirations = 0;
            const ssize_t n = read(tfd, &expirations, sizeof(expirations));
            if (n != static_cast<ssize_t>(sizeof(expirations)) || expirations == 0) {
                continue;
            }
            const uint64_t extra = expirations > 1 ? expirations - 1 : 0;
            timer.NoteWallWake(extra);
            timer.DispatchWallTick();
        }
        disarm(tfd);
    }

    static bool probeArm(int intervalUs, int* outFd) noexcept { return armImpl(intervalUs, outFd); }

private:
    static bool armImpl(int intervalUs, int* outFd) noexcept {
        const int tfd = timerfd_create(CLOCK_MONOTONIC, TFD_CLOEXEC);
        if (tfd < 0) {
            return false;
        }
        ::itimerspec its{};
        intervalToTimespec(intervalUs, &its.it_value);
        its.it_interval = its.it_value;
        if (timerfd_settime(tfd, 0, &its, nullptr) != 0) {
            close(tfd);
            return false;
        }
        *outFd = tfd;
        return true;
    }

    bool arm(int& tfd, int intervalUs) noexcept { return armImpl(intervalUs, &tfd); }

    void disarm(int tfd) noexcept {
        if (tfd < 0) {
            return;
        }
        ::itimerspec disarmed{};
        // Best-effort disarm before close; stale ticks after close are harmless.
        (void)timerfd_settime(tfd, 0, &disarmed, nullptr);
        close(tfd);
    }
};

bool cpuSamplerTimerTimerFdProbeArm(int intervalUs, int* outFd) noexcept {
    return CpuSamplerTimerTimerFd::probeArm(intervalUs, outFd);
}

std::unique_ptr<CpuSamplerTimerBase> makeCpuSamplerTimerTimerFd() noexcept {
    return std::make_unique<CpuSamplerTimerTimerFd>();
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif
