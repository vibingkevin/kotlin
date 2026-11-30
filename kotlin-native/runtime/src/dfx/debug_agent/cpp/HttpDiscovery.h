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

#include <string>

namespace kmp {
namespace debug_agent {
struct HttpRequest {
    std::string method;
    std::string path;
    std::string headers;
    std::string body;
};

// HTTP discovery and WebSocket upgrade detection (L1; does not know CDP methods).
class HttpDiscovery {
public:
    static constexpr const char* PAGE_ID = "1";
    /** CDP profiler-raw WebSocket path (Chrome DevTools Protocol HTTP prefix). */
    static constexpr const char profilerRawPath[] = "/devtools/profiler-raw/1";

    /** The only place that spells the page path: /json/list and the upgrade check share it. */
    [[nodiscard]] static std::string BuildPagePath();
    /**
     * Read timeout for one discovery request header, in milliseconds. The read runs on the single
     * IO thread, so this value is also the longest time an unresponsive local connection can hold
     * up log dispatch and WebSocket traffic; a real Host sends its header within a few round trips.
     */
    static constexpr int DEFAULT_READ_TIMEOUT_MS = 200;

    /** Reads and parses an HTTP request header from the socket; blocks until the header
     *  ends or the timeout expires. */
    static bool ReadRequest(int fd, HttpRequest& out, int timeoutMs = DEFAULT_READ_TIMEOUT_MS);

    [[nodiscard]] static bool IsWebSocketUpgrade(const HttpRequest& request, const std::string& expectedPath);
    /** Authenticate before upgrading; credentials are never accepted in a request URL. */
    [[nodiscard]] static bool IsAuthenticatedUpgrade(const HttpRequest& request, const std::string& token);

    [[nodiscard]] static std::string ExtractHeader(const HttpRequest& request, const char* name);

    [[nodiscard]] static std::string RequestPath(const std::string& requestTarget);

    [[nodiscard]] static std::string BuildJsonVersionResponse();
    /** Discovery publishes paths only; the Host retrieves credentials with hdc recv. */
    [[nodiscard]] static std::string BuildJsonListResponse(int port, const std::string& credentialPath,
        const std::string& credentialDevicePath = {});
    [[nodiscard]] static std::string BuildHttpResponse(int statusCode, const char* statusText, const std::string& body,
        const char* contentType = "application/json");
    [[nodiscard]] static std::string BuildNotFoundResponse();
    [[nodiscard]] static std::string BuildUnauthorizedResponse();
};

} // namespace debug_agent
} // namespace kmp
