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

#ifndef DFX_DEBUG_AGENT_CDP_DOMAIN_H
#define DFX_DEBUG_AGENT_CDP_DOMAIN_H

#include <chrono>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>

namespace kmp {
namespace debug_agent {
// One millisecond in nanoseconds: CDP log timestamps are emitted in milliseconds.
constexpr int64_t NS_PER_MS = 1'000'000;
// Slack for the escaping of one short JSON string value.
constexpr size_t JSON_ESCAPE_RESERVE_BYTES = 8;
// One hexadecimal digit of a \u00XX escape: the shift and the mask that select it.
constexpr unsigned HEX_NIBBLE_SHIFT = 4;
constexpr unsigned HEX_NIBBLE_MASK = 0x0F;
// Highest byte that a JSON escape must turn into \u00XX (C0 control characters).
constexpr unsigned char CONTROL_CHAR_LIMIT = 0x20;

/**
 * Escape a string into the content of a JSON string literal (without the quotes).
 * Defined in CdpDomain.cpp: the switch is far longer than the inline budget.
 */
std::string DfxEscapeJsonValue(const std::string& value);

// JSON-RPC 2.0 transport codes used when answering a request.
enum class JsonRpcError : int32_t {
    SERVER_ERROR = -32000,
    METHOD_NOT_FOUND = -32601,
    INVALID_PARAMS = -32602,
    // Also used when the request id or method is missing or invalid.
    PARSE_ERROR = -32700,
};

// DFX business codes carried next to the transport code (error.data.dfxCode / params.code).
enum class DfxErrorCode : int32_t {
    BAD_REQUEST = 20001,
    NOT_SUPPORTED = 20002,
    /** Domain or diagnostic feature is not enabled (coroutine domain or lock registry). */
    NOT_ENABLED = 20003,
    DOMAIN_DISABLED = NOT_ENABLED,
    INVALID_PARAMS = 20004,
    DUMP_ALREADY_IN_PROGRESS = 20005,
    BUSY = 30001,
    TIMEOUT = 30003,
    SESSION_DROPPED = 30004,
    PARTIAL_RESULT = 30005,
    LOG_EVICTED = PARTIAL_RESULT,
    /** Target thread or coroutine Job is absent from the registry. */
    TARGET_GONE = 30006,
    UNKNOWN_JOB = TARGET_GONE,
    /** Profiling stop/export could not write artifacts (disk, permissions, I/O). */
    EXPORT_FAILED = 30007,
};

/**
 * Split code table (v4) unified error response: the standard JSON-RPC code stays in error.code,
 * the business code always goes to error.data.dfxCode, and details go to error.data.detail.
 * Business classification uses data.dfxCode while the standard transport code remains available
 * for protocol diagnostics and compatibility.
 */
inline std::string DfxErrorWithId(const std::string& idJson, JsonRpcError code, const std::string& message,
    DfxErrorCode dfxCode, const std::string& detailJson = "{}")
{
    return "{\"id\":" + idJson +
           ",\"error\":{\"code\":" + std::to_string(static_cast<int32_t>(code)) +
           ",\"message\":\"" + DfxEscapeJsonValue(message) + "\"" +
           ",\"data\":{\"dfxCode\":" + std::to_string(static_cast<int32_t>(dfxCode)) +
           ",\"detail\":" + detailJson + "}}}";
}

/** Constructs a successful JSON-RPC result for a validated integer request id. */
inline std::string DfxOkResponse(int id, const std::string& resultJson)
{
    return "{\"id\":" + std::to_string(id) + ",\"result\":" + resultJson + "}";
}

/** Constructs a business error for a validated integer request id. */
inline std::string DfxError(int id, JsonRpcError code, const std::string& message, DfxErrorCode dfxCode,
    const std::string& detailJson = "{}")
{
    return DfxErrorWithId(std::to_string(id), code, message, dfxCode, detailJson);
}

/**
 * Split code table (v4) event payload: the business code goes to params.code and details go to
 * params.detail, while a Log.entryAdded entry is kept so clients that are not adapted still
 * see one line of output in the console.
 */
inline std::string DfxNoticeParams(DfxErrorCode dfxCode, const std::string& detailJson, const std::string& text)
{
    const auto nowNs = static_cast<int64_t>(
        std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
    return "{\"code\":" + std::to_string(static_cast<int32_t>(dfxCode)) +
           ",\"detail\":" + detailJson +
           ",\"entry\":{\"source\":\"other\",\"level\":\"warning\"" +
           ",\"text\":\"" + DfxEscapeJsonValue(text) + "\"" +
           ",\"timestamp\":" + std::to_string(nowNs / NS_PER_MS) +
           ",\"kmpTag\":\"dfx\"}}";
    // Note: diagnostic events deliberately carry no kmpSeq / kmpGeneratedAtNs, because they are
    // not log records; a seq=0 would make assertions such as "seq is contiguous" or "only the
    // latest 1024 entries are kept" count them as a log entry (a trap we hit before).
}

// Base class for CDP domains: each domain implements HandleMethod.
class CdpDomain {
public:
    virtual ~CdpDomain() = default;

    /** @return true if handled; false if this domain does not recognize the method. */
    virtual bool HandleMethod(const std::string& method, int id, const std::string& params,
        std::string& outResponse) = 0;

    /**
     * Session poll point: converts in-domain pending state into CDP events (no-op by default).
     * The IO thread calls it once per round so asynchronous producers (e.g. leak detection) do
     * not need to touch the session from their own thread.
     */
    virtual void PublishPending() {}
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_CDP_DOMAIN_H
