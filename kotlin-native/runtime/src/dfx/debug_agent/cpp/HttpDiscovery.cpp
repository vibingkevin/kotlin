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
#include "CdpDomain.h"

#include <algorithm>
#include <cctype>
#include <chrono>
#include <poll.h>
#include <sstream>
#include <string_view>
#include <unistd.h>

namespace kmp {
namespace debug_agent {
namespace {
// Initial capacity of the raw request buffer: a discovery request head is only a few hundred bytes.
constexpr size_t REQUEST_RESERVE_BYTES = 4096;

// Size of one socket read into the request buffer.
constexpr size_t PEEK_BUFFER_BYTES = 1024;

// Hard cap on one request head plus body; a larger peer is treated as hostile and dropped.
constexpr size_t MAX_REQUEST_BYTES = 64 * 1024;

// Length of the "\r\n\r\n" header terminator.
constexpr size_t HEADER_TERMINATOR_LENGTH = 4;

// Length of the "\r\n" line terminator.
constexpr size_t LINE_TERMINATOR_LENGTH = 2;

// Status codes returned by the discovery endpoints.
constexpr int STATUS_OK = 200;
constexpr int STATUS_NOT_FOUND = 404;
constexpr int STATUS_UNAUTHORIZED = 401;
// RFC6455 requires a base64-encoded 16-byte nonce (22 data characters and two padding characters).
constexpr size_t WEBSOCKET_KEY_DATA_LENGTH = 22;
constexpr size_t WEBSOCKET_KEY_PADDING_LENGTH = 2;

bool IequalsPrefix(std::string_view a, std::string_view b)
{
    if (a.size() < b.size()) {
        return false;
    }
    for (size_t i = 0; i < b.size(); ++i) {
        if (std::tolower(static_cast<unsigned char>(a[i])) != std::tolower(static_cast<unsigned char>(b[i]))) {
            return false;
        }
    }
    return true;
}

std::string Trim(std::string s)
{
    auto notSpace = [](unsigned char c) { return !std::isspace(c); };
    s.erase(s.begin(), std::find_if(s.begin(), s.end(), notSpace));
    s.erase(std::find_if(s.rbegin(), s.rend(), notSpace).base(), s.end());
    return s;
}

bool HasHeaderToken(const std::string& value, const std::string& expected)
{
    std::istringstream stream(value);
    std::string token;
    while (std::getline(stream, token, ',')) {
        token = Trim(token);
        if (token.size() == expected.size() && IequalsPrefix(token, expected)) {
            return true;
        }
    }
    return false;
}

bool IsWebSocketKey(const std::string& key)
{
    if (key.size() != WEBSOCKET_KEY_DATA_LENGTH + WEBSOCKET_KEY_PADDING_LENGTH ||
        key.substr(WEBSOCKET_KEY_DATA_LENGTH) != "==") {
        return false;
    }
    return key.find_first_not_of("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/") ==
        WEBSOCKET_KEY_DATA_LENGTH && std::string_view("AQgw").find(key[WEBSOCKET_KEY_DATA_LENGTH - 1]) !=
        std::string_view::npos;
}

bool CredentialEquals(const std::string& actual, const std::string& expected)
{
    if (actual.size() != expected.size()) {
        return false;
    }
    unsigned char difference = 0;
    for (size_t i = 0; i < expected.size(); ++i) {
        difference |= static_cast<unsigned char>(actual[i]) ^ static_cast<unsigned char>(expected[i]);
    }
    return difference == 0;
}

} // namespace

namespace {
// Reads until the blank line that terminates the HTTP header. The overall deadline is
// enforced across the whole loop, so a peer that trickles one byte per poll cannot hold
// the single-threaded agent loop beyond the intended request timeout.
bool ReadHeaderBlock(int fd, std::string& raw, int timeoutMs)
{
    char buf[PEEK_BUFFER_BYTES];
    const auto requestStart = std::chrono::steady_clock::now();
    while (raw.find("\r\n\r\n") == std::string::npos) {
        int waitMs = timeoutMs;
        if (timeoutMs > 0) {
            const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - requestStart);
            const auto left = std::chrono::milliseconds(timeoutMs) - elapsed;
            if (left.count() <= 0) {
                return false;
            }
            waitMs = static_cast<int>(left.count());
        }
        pollfd pfd{};
        pfd.fd = fd;
        pfd.events = POLLIN;
        const int pollResult = ::poll(&pfd, 1, waitMs);
        if (pollResult <= 0) {
            return false;
        }
        const ssize_t readBytes = ::read(fd, buf, sizeof(buf));
        if (readBytes <= 0) {
            return false;
        }
        raw.append(buf, static_cast<size_t>(readBytes));
        if (raw.size() > MAX_REQUEST_BYTES) {
            return false;
        }
    }
    return true;
}
}  // namespace

bool HttpDiscovery::ReadRequest(int fd, HttpRequest& out, int timeoutMs)
{
    out = {};
    std::string raw;
    raw.reserve(REQUEST_RESERVE_BYTES);
    if (!ReadHeaderBlock(fd, raw, timeoutMs)) {
        return false;
    }

    const auto headerEnd = raw.find("\r\n\r\n");
    const std::string headerBlock = raw.substr(0, headerEnd);
    out.body = raw.substr(headerEnd + HEADER_TERMINATOR_LENGTH);

    const auto lineEnd = headerBlock.find("\r\n");
    if (lineEnd == std::string::npos) {
        return false;
    }
    const std::string requestLine = headerBlock.substr(0, lineEnd);

    const auto sp1 = requestLine.find(' ');
    const auto sp2 = requestLine.rfind(' ');
    if (sp1 == std::string::npos || sp2 == std::string::npos || sp1 == sp2) {
        return false;
    }

    out.method = requestLine.substr(0, sp1);
    out.path = requestLine.substr(sp1 + 1, sp2 - sp1 - 1);
    out.headers = headerBlock.substr(lineEnd + LINE_TERMINATOR_LENGTH);
    return true;
}

std::string HttpDiscovery::RequestPath(const std::string& requestTarget)
{
    const auto query = requestTarget.find('?');
    if (query == std::string::npos) {
        return requestTarget;
    }
    return requestTarget.substr(0, query);
}

bool HttpDiscovery::IsWebSocketUpgrade(const HttpRequest& request, const std::string& expectedPath)
{
    if (request.method != "GET") {
        return false;
    }
    if (RequestPath(request.path) != expectedPath) {
        return false;
    }
    const auto upgrade = ExtractHeader(request, "Upgrade");
    const auto connection = ExtractHeader(request, "Connection");
    const auto key = ExtractHeader(request, "Sec-WebSocket-Key");
    if (!IsWebSocketKey(key) || ExtractHeader(request, "Sec-WebSocket-Version") != "13") {
        return false;
    }
    if (upgrade.size() != std::string_view("websocket").size() || !IequalsPrefix(upgrade, "websocket")) {
        return false;
    }
    return HasHeaderToken(connection, "Upgrade");
}

std::string HttpDiscovery::ExtractHeader(const HttpRequest& request, const char* name)
{
    const std::string prefix = std::string(name) + ":";
    std::istringstream stream(request.headers);
    std::string line;
    std::string result;
    bool found = false;
    while (std::getline(stream, line)) {
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        if (IequalsPrefix(line, prefix)) {
            if (found) {
                return {};
            }
            found = true;
            result = Trim(line.substr(prefix.size()));
        }
    }
    return result;
}

bool HttpDiscovery::IsAuthenticatedUpgrade(const HttpRequest& request, const std::string& token)
{
    if (token.empty()) {
        return false;
    }
    const std::string path = RequestPath(request.path);
    const bool pagePath =
        path == BuildPagePath() && IsWebSocketUpgrade(request, BuildPagePath());
    const bool rawPath =
        path == std::string(profilerRawPath) && IsWebSocketUpgrade(request, profilerRawPath);
    if (!pagePath && !rawPath) {
        return false;
    }
    std::istringstream protocols(ExtractHeader(request, "Sec-WebSocket-Protocol"));
    std::string protocol;
    bool hasProtocol = false;
    bool hasCredential = false;
    const std::string expected = "kmp-token." + token;
    while (std::getline(protocols, protocol, ',')) {
        protocol = Trim(protocol);
        if (protocol == "kmp-cdp" && !hasProtocol) {
            hasProtocol = true;
        } else if (CredentialEquals(protocol, expected) && !hasCredential) {
            hasCredential = true;
        } else {
            return false;
        }
    }
    return hasProtocol && hasCredential;
}

std::string HttpDiscovery::BuildJsonVersionResponse()
{
    // Only the fields the host panel and the JSON/1.0 discovery contract use: the engine
    // version fields of a browser-shaped response carry nothing here and would name a
    // third-party engine in code delivered to customers.
    const std::string body =
        R"({"Browser":"KMP/1.0","Protocol-Version":"1.3","User-Agent":"KMP Debug Agent"})";
    return BuildHttpResponse(STATUS_OK, "OK", body);
}

std::string HttpDiscovery::BuildPagePath()
{
    return std::string("/devtools/page/") + PAGE_ID;
}

std::string HttpDiscovery::BuildJsonListResponse(int port, const std::string& credentialPath,
    const std::string& credentialDevicePath)
{
    std::ostringstream body;
    body << "[{\"description\":\"KMP Debug Target\",\"id\":\"" << PAGE_ID <<
         "\",\"title\":\"KMP\",\"type\":\"page\",\"url\":\"kmp://debug\",\"webSocketDebuggerUrl\":\"ws://127.0.0.1:" <<
         port << BuildPagePath();
    body << "\"";
    if (!credentialPath.empty()) {
        body << ",\"credentialPath\":\"" << DfxEscapeJsonValue(credentialPath) << "\"";
    }
    if (!credentialDevicePath.empty() && credentialDevicePath != credentialPath) {
        body << ",\"credentialDevicePath\":\"" << DfxEscapeJsonValue(credentialDevicePath) << "\"";
    }
    body << ",\"kmpProfilerRawWebSocketUrl\":\"ws://127.0.0.1:"
         << port << profilerRawPath << "\"}]";
    return BuildHttpResponse(STATUS_OK, "OK", body.str());
}

std::string HttpDiscovery::BuildHttpResponse(int statusCode, const char* statusText, const std::string& body,
    const char* contentType)
{
    std::ostringstream oss;
    oss << "HTTP/1.1 " << statusCode << ' ' << statusText << "\r\n" <<
        "Content-Type: " << contentType << "\r\n" <<
        "Content-Length: " << body.size() << "\r\n" <<
        "Access-Control-Allow-Origin: *\r\n" <<
        "Access-Control-Allow-Methods: GET, OPTIONS\r\n" <<
        "Access-Control-Allow-Headers: Content-Type\r\n" <<
        "Connection: close\r\n" <<
        "\r\n" <<
        body;
    return oss.str();
}

std::string HttpDiscovery::BuildNotFoundResponse()
{
    return BuildHttpResponse(STATUS_NOT_FOUND, "Not Found", "{}", "application/json");
}

std::string HttpDiscovery::BuildUnauthorizedResponse()
{
    return BuildHttpResponse(STATUS_UNAUTHORIZED, "Unauthorized", "{\"error\":\"Unauthorized\"}", "application/json");
}

} // namespace debug_agent
} // namespace kmp
