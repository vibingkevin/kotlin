/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "domains/KMPThreadDomain.h"

#include "CdpSession.h"
#include "thread/ThreadJsonApi.h"

namespace kmp {
namespace debug_agent {
namespace {

std::string okResponse(int id, const std::string& resultJson) {
    return "{\"id\":" + std::to_string(id) + ",\"result\":" + resultJson + "}";
}

bool extractTid(const std::string& params, int64_t& tid) {
    return extractJsonInt64Field(params, "tid", tid);
}

std::string invalidTidResponse(int id) {
    return DfxError(id, JsonRpcError::INVALID_PARAMS,
            "params.tid is required and must be a positive integer",
            DfxErrorCode::INVALID_PARAMS,
            "{\"param\":\"tid\",\"constraint\":\"positive integer\"}");
}

std::string responseForQuery(int id, const dfx::StackQuery& query) {
    switch (query.kind) {
        case dfx::StackQueryKind::RESULT:
            return okResponse(id, query.body);
        case dfx::StackQueryKind::BUSY:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "exclusive dump in progress",
                    DfxErrorCode::BUSY, query.body);
        case dfx::StackQueryKind::NOT_FOUND:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "thread is not registered",
                    DfxErrorCode::TARGET_GONE, query.body);
        case dfx::StackQueryKind::TIMEOUT:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "stack capture timed out",
                    DfxErrorCode::TIMEOUT, query.body);
        case dfx::StackQueryKind::FAILED:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "stack capture failed",
                    DfxErrorCode::TIMEOUT, query.body);
        default:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "stack capture failed",
                    DfxErrorCode::TIMEOUT, "{\"reason\":\"capture-failed\"}");
    }
}

} // namespace

bool KMPThreadDomain::HandleMethod(const std::string& method, int id, const std::string& params,
                                   std::string& outResponse) {
    if (method == "KMPThread.enable" || method == "KMPThread.disable") {
        outResponse = okResponse(id, "{}");
        return true;
    }
    if (method == "KMPThread.getThreads") {
        outResponse = okResponse(id, dfx::threadListJson());
        return true;
    }
    if (method == "KMPThread.getStack") {
        int64_t tid = 0;
        if (!extractTid(params, tid) || tid <= 0) {
            outResponse = invalidTidResponse(id);
            return true;
        }
        outResponse = responseForQuery(id, dfx::queryThreadStack(tid));
        return true;
    }
    if (method == "KMPThread.dumpAllStacks") {
        outResponse = responseForQuery(id, dfx::queryAllStacks());
        return true;
    }
    return false;
}

} // namespace debug_agent
} // namespace kmp
