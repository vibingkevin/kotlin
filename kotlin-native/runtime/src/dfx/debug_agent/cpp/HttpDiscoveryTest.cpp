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

#include "HttpDiscovery.h"

#include "gtest/gtest.h"

#include <string>

using namespace kmp::debug_agent;

namespace {

constexpr char K_VALID_WS_KEY[] = "dGhlIHNhbXBsZSBub25jZQ==";

HttpRequest MakeWsUpgrade(const std::string& path, const std::string& extraHeaders)
{
    HttpRequest req;
    req.method = "GET";
    req.path = path;
    req.headers =
        "Upgrade: websocket\r\n"
        "Connection: Upgrade\r\n"
        "Sec-WebSocket-Key: " +
        std::string(K_VALID_WS_KEY) + "\r\n"
                                   "Sec-WebSocket-Version: 13\r\n" +
        extraHeaders;
    return req;
}

} // namespace

TEST(HttpDiscoveryTest, RequestPathStripsQueryToken)
{
    const std::string pagePath = HttpDiscovery::BuildPagePath();
    const std::string rawPath = HttpDiscovery::profilerRawPath;
    EXPECT_EQ(HttpDiscovery::RequestPath(pagePath + "?token=deadbeef"), pagePath);
    EXPECT_EQ(HttpDiscovery::RequestPath(std::string(rawPath) + "?token=x"), std::string(rawPath));
}

TEST(HttpDiscoveryTest, JsonListHasNoUrlToken)
{
    const std::string json = HttpDiscovery::BuildJsonListResponse(
        9222, "/data/app/el2/.../cdp.txt", "/data/storage/.../cdp.txt");
    EXPECT_EQ(json.find("?token="), std::string::npos);
    EXPECT_NE(json.find("credentialPath"), std::string::npos);
    EXPECT_NE(json.find("kmpProfilerRawWebSocketUrl"), std::string::npos);
    EXPECT_NE(json.find(HttpDiscovery::profilerRawPath), std::string::npos);
}

TEST(HttpDiscoveryTest, ControlWsAuthRequiresSubprotocol)
{
    const std::string secret = "aabbccddeeff00112233445566778899";
    auto ok = MakeWsUpgrade(
        HttpDiscovery::BuildPagePath(),
        "Sec-WebSocket-Protocol: kmp-cdp, kmp-token." + secret + "\r\n");
    EXPECT_TRUE(HttpDiscovery::IsAuthenticatedUpgrade(ok, secret));

    auto legacyUrlOnly = MakeWsUpgrade(HttpDiscovery::BuildPagePath() + "?token=" + secret, "");
    EXPECT_FALSE(HttpDiscovery::IsAuthenticatedUpgrade(legacyUrlOnly, secret));

    auto missingCred = MakeWsUpgrade(HttpDiscovery::BuildPagePath(), "Sec-WebSocket-Protocol: kmp-cdp\r\n");
    EXPECT_FALSE(HttpDiscovery::IsAuthenticatedUpgrade(missingCred, secret));
}

TEST(HttpDiscoveryTest, ProfilerRawWsAuthSameAsControl)
{
    const std::string secret = "0102030405060708090a0b0c0d0e0f10";
    auto ok = MakeWsUpgrade(
        std::string(HttpDiscovery::profilerRawPath),
        "Sec-WebSocket-Protocol: kmp-cdp, kmp-token." + secret + "\r\n");
    EXPECT_TRUE(HttpDiscovery::IsAuthenticatedUpgrade(ok, secret));

    auto wrongToken = MakeWsUpgrade(
        std::string(HttpDiscovery::profilerRawPath),
        "Sec-WebSocket-Protocol: kmp-cdp, kmp-token.wrong\r\n");
    EXPECT_FALSE(HttpDiscovery::IsAuthenticatedUpgrade(wrongToken, secret));
}

TEST(HttpDiscoveryTest, SamplingDataPlanePathConstant)
{
    EXPECT_STREQ(HttpDiscovery::profilerRawPath, "/devtools/profiler-raw/1");
}