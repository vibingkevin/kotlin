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

#pragma once

#include <atomic>
#include <cstdint>
#include <string>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {

class CdpSession;

// CDP KMPProfiler: SIGPROF sampling control; raw samples stream on profiler-raw WebSocket.
class KMPProfilerDomain : public CdpDomain {
public:
    explicit KMPProfilerDomain(CdpSession& session) noexcept;
    ~KMPProfilerDomain() override;

    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;

    bool IsStreaming() const noexcept { return streaming_.load(std::memory_order_acquire); }
    int ActiveIntervalUs() const noexcept { return activeIntervalUs_; }

    uint64_t PulledChunks() const noexcept { return pulledChunks_.load(std::memory_order_relaxed); }

    /** IO thread: profiler-raw fully drained; clears streaming_ and may emit streamDrained. */
    void OnHostStreamDrained() noexcept;

private:
    bool HandleStart(int id, const std::string& params, std::string& outResponse);
    bool HandleStop(int id, std::string& outResponse);
    bool HandleClear(int id, std::string& outResponse);
    bool HandleIsRunning(int id, std::string& outResponse);
    CdpSession& session_;
    std::atomic<bool> streaming_{false};
    std::atomic<int64_t> startSteadyMs_{0};
    std::atomic<bool> durationHintSent_{false};
    int activeIntervalUs_{1000};
    std::atomic<uint64_t> pulledChunks_{0};
};

} // namespace debug_agent
} // namespace kmp