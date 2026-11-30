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

#include "CdpSession.h"
#include "HttpDiscovery.h"
#include "ProfilingSession.h"
#include "ProfilingTypes.h"

#include "gtest/gtest.h"

#include <string>

using namespace kmp::debug_agent;
using kotlin::dfx::profiling::ProfilingSession;

namespace {

constexpr int K_CDP_ID_IS_RUNNING_IDLE = 1;
constexpr int K_CDP_ID_CLEAR_IDLE = 2;
constexpr int K_CDP_ID_STOP_IDLE = 3;
constexpr int K_CDP_ID_START_INVALID_INTERVAL = 4;
constexpr int K_CDP_ID_LIFECYCLE_START = 5;
constexpr int K_CDP_ID_LIFECYCLE_RUNNING = 6;
constexpr int K_CDP_ID_LIFECYCLE_STOP = 7;
constexpr int K_CDP_ID_LIFECYCLE_CLEAR = 8;
constexpr int K_CDP_ID_LIFECYCLE_IDLE = 9;
constexpr int K_CDP_ID_DEFAULT_START = 10;
constexpr int K_CDP_ID_DEFAULT_RUNNING = 11;
constexpr int K_CDP_ID_DEFAULT_STOP = 12;
constexpr int K_CDP_ID_INTERVAL_WHITESPACE = 20;
constexpr int K_CDP_ID_INTERVAL_FRACTION = 21;
constexpr int K_CDP_ID_DOUBLE_START = 22;

class KMPProfilerCdpTest : public ::testing::Test {
protected:
    void SetUp() override
    {
        auto& s = ProfilingSession::Instance();
        if (s.IsRunning()) {
            s.Stop();
        }
        s.Clear();
    }

    void TearDown() override { SetUp(); }

    static std::string Call(CdpSession& session, int id, const char* method, const char* paramsJson)
    {
        const std::string msg = std::string("{\"id\":") + std::to_string(id) + ",\"method\":\"" + method +
                                "\",\"params\":" + paramsJson + "}";
        return session.HandleMessage(msg);
    }
};

} // namespace

// 4) sampling status
TEST_F(KMPProfilerCdpTest, IsRunningWhenIdle)
{
    CdpSession session;
    const auto resp = Call(session, K_CDP_ID_IS_RUNNING_IDLE, "KMPProfiler.isRunning", "{}");
    EXPECT_NE(resp.find("\"isRunning\":false"), std::string::npos);
    EXPECT_NE(resp.find("\"id\":" + std::to_string(K_CDP_ID_IS_RUNNING_IDLE)), std::string::npos);
}

// 3) clear
TEST_F(KMPProfilerCdpTest, ClearWhenIdle)
{
    CdpSession session;
    const auto resp = Call(session, K_CDP_ID_CLEAR_IDLE, "KMPProfiler.clear", "{}");
    EXPECT_NE(resp.find("\"cleared\":true"), std::string::npos);
}

TEST_F(KMPProfilerCdpTest, ClearRejectsWhileProfilingActive)
{
    CdpSession session;
    const auto start = Call(session, K_CDP_ID_DEFAULT_START, "KMPProfiler.start", "{}");
    ASSERT_EQ(start.find("\"error\""), std::string::npos) << start;
    const auto resp = Call(session, K_CDP_ID_CLEAR_IDLE, "KMPProfiler.clear", "{}");
    EXPECT_NE(resp.find("\"code\":-32000"), std::string::npos);
    EXPECT_NE(resp.find("\"dfxCode\":30001"), std::string::npos);
    EXPECT_NE(resp.find("\"reason\":\"profiling-active\""), std::string::npos);
    EXPECT_NE(resp.find("Cannot clear data while profiling is active"), std::string::npos);
    Call(session, K_CDP_ID_DEFAULT_STOP, "KMPProfiler.stop", "{}");
}

// 2) stop
TEST_F(KMPProfilerCdpTest, StopWhenNotRunning)
{
    CdpSession session;
    const auto resp = Call(session, K_CDP_ID_STOP_IDLE, "KMPProfiler.stop", "{}");
    EXPECT_NE(resp.find("\"profile\":null"), std::string::npos);
    EXPECT_NE(resp.find("\"stats\""), std::string::npos);
}

// 1) start — omitted samplingIntervalUs → default 1000µs
TEST_F(KMPProfilerCdpTest, StartDefaultsTo1000WhenParamOmitted)
{
    CdpSession session;
    const auto start = Call(session, K_CDP_ID_DEFAULT_START, "KMPProfiler.start", "{}");
    ASSERT_EQ(start.find("\"error\""), std::string::npos) << start;
    EXPECT_NE(
        start.find("\"samplingIntervalUs\":" + std::to_string(kotlin::dfx::profiling::K_DEFAULT_INTERVAL_US)),
        std::string::npos);
    const auto status = Call(session, K_CDP_ID_DEFAULT_RUNNING, "KMPProfiler.isRunning", "{}");
    EXPECT_NE(status.find("\"isRunning\":true"), std::string::npos);
    Call(session, K_CDP_ID_DEFAULT_STOP, "KMPProfiler.stop", "{}");
}

// 1) start — invalid interval
TEST_F(KMPProfilerCdpTest, StartRejectsInvalidInterval)
{
    CdpSession session;
    const auto resp = Call(session, K_CDP_ID_START_INVALID_INTERVAL, "KMPProfiler.start", "{\"samplingIntervalUs\":250}");
    EXPECT_NE(resp.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(resp.find("\"dfxCode\":20004"), std::string::npos);
    EXPECT_NE(resp.find("\"param\":\"samplingIntervalUs\""), std::string::npos);
    EXPECT_NE(resp.find("\"allowed\":[500,1000,5000]"), std::string::npos);
    EXPECT_NE(resp.find("500, 1000, 5000"), std::string::npos);
}

TEST_F(KMPProfilerCdpTest, StartAcceptsWhitespaceAroundMemberName)
{
    CdpSession session;
    const auto start = Call(
        session, K_CDP_ID_INTERVAL_WHITESPACE, "KMPProfiler.start", "{\"samplingIntervalUs\" : 5000}");
    ASSERT_EQ(start.find("\"error\""), std::string::npos) << start;
    EXPECT_NE(
        start.find("\"samplingIntervalUs\":" + std::to_string(kotlin::dfx::profiling::K_INTERVAL_US5000)),
        std::string::npos);
    Call(session, K_CDP_ID_DEFAULT_STOP, "KMPProfiler.stop", "{}");
}

TEST_F(KMPProfilerCdpTest, StartRejectsFractionalInterval)
{
    CdpSession session;
    const auto resp = Call(
        session, K_CDP_ID_INTERVAL_FRACTION, "KMPProfiler.start", "{\"samplingIntervalUs\":500.5}");
    EXPECT_NE(resp.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(resp.find("\"dfxCode\":20004"), std::string::npos);
    EXPECT_NE(resp.find("\"expectedType\":\"integer\""), std::string::npos);
    EXPECT_NE(resp.find("\"param\":\"samplingIntervalUs\""), std::string::npos);
}

TEST_F(KMPProfilerCdpTest, StartRejectsAlreadyRunning)
{
    CdpSession session;
    const auto first = Call(session, K_CDP_ID_DOUBLE_START, "KMPProfiler.start", "{}");
    ASSERT_EQ(first.find("\"error\""), std::string::npos) << first;
    const auto second = Call(session, K_CDP_ID_DOUBLE_START + 1, "KMPProfiler.start", "{}");
    EXPECT_NE(second.find("\"code\":-32000"), std::string::npos);
    EXPECT_NE(second.find("\"dfxCode\":30001"), std::string::npos);
    EXPECT_NE(second.find("\"reason\":\"profiling-already-running\""), std::string::npos);
    Call(session, K_CDP_ID_DEFAULT_STOP, "KMPProfiler.stop", "{}");
}

// 1) start — happy path (500µs)
TEST_F(KMPProfilerCdpTest, StartStopLifecycle)
{
    CdpSession session;
    const std::string startParams =
        "{\"samplingIntervalUs\":" + std::to_string(kotlin::dfx::profiling::K_INTERVAL_US500) + "}";
    const auto start = Call(session, K_CDP_ID_LIFECYCLE_START, "KMPProfiler.start", startParams);
    ASSERT_EQ(start.find("\"error\""), std::string::npos) << start;
    EXPECT_NE(start.find("\"started\":true"), std::string::npos);
    EXPECT_NE(
        start.find("\"samplingIntervalUs\":" + std::to_string(kotlin::dfx::profiling::K_INTERVAL_US500)),
        std::string::npos);
    EXPECT_NE(start.find("\"sampleRing\""), std::string::npos);
    // 5) sampling data: Host attaches profiler-raw WS; start advertises the path.
    EXPECT_NE(start.find(HttpDiscovery::profilerRawPath), std::string::npos);

    const auto running = Call(session, K_CDP_ID_LIFECYCLE_RUNNING, "KMPProfiler.isRunning", "{}");
    EXPECT_NE(running.find("\"isRunning\":true"), std::string::npos);

    const auto stop = Call(session, K_CDP_ID_LIFECYCLE_STOP, "KMPProfiler.stop", "{}");
    EXPECT_EQ(stop.find("\"error\""), std::string::npos) << stop;

    Call(session, K_CDP_ID_LIFECYCLE_CLEAR, "KMPProfiler.clear", "{}");
    const auto idle = Call(session, K_CDP_ID_LIFECYCLE_IDLE, "KMPProfiler.isRunning", "{}");
    EXPECT_NE(idle.find("\"isRunning\":false"), std::string::npos);
}