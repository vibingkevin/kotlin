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

#include "domains/KMPCoroutineDomain.h"

#include "JsonReader.h"
#include "RuntimeDfxApi.h"

namespace kmp {
namespace debug_agent {

bool KMPCoroutineDomain::HandleMethod(const std::string& method, int id, const std::string& params,
    std::string& outResponse)
{
    if (method == "KMPCoroutine.disable") {
        return HandleDisable(id, outResponse);
    }
    if (method == "KMPCoroutine.enable") {
        return HandleEnable(id, outResponse);
    }
    if (method == "KMPCoroutine.getJobTree") {
        return HandleGetJobTree(id, outResponse);
    }
    if (method == "KMPCoroutine.getJob") {
        return HandleGetJob(id, params, outResponse);
    }
    return false;
}

bool KMPCoroutineDomain::HandleEnable(int id, std::string& outResponse)
{
    dfx::RuntimeDfxOnCoroutineEnable();
    outResponse = "{\"id\":" + std::to_string(id) + ",\"result\":{}}";
    return true;
}

bool KMPCoroutineDomain::HandleDisable(int id, std::string& outResponse)
{
    dfx::RuntimeDfxOnCoroutineDisable();
    outResponse = "{\"id\":" + std::to_string(id) + ",\"result\":{}}";
    return true;
}

bool KMPCoroutineDomain::HandleGetJobTree(int id, std::string& outResponse)
{
    const auto snapshot = dfx::RuntimeDfxGetJobTreeSnapshot();
    if (snapshot.status == dfx::CoroutineQueryStatus::DISABLED) {
        outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "Coroutine analysis is not enabled",
            DfxErrorCode::DOMAIN_DISABLED, "{\"reason\":\"domain-disabled\"}");
        return true;
    }
    outResponse = "{\"id\":" + std::to_string(id) + ",\"result\":" + snapshot.json + "}";
    return true;
}

bool KMPCoroutineDomain::HandleGetJob(int id, const std::string& params, std::string& outResponse)
{
    int64_t jobId = 0;
    if (!dfx::RuntimeDfxReadJsonInt64Field(params.data(), params.size(), "id", &jobId)) {
        outResponse = DfxError(id, JsonRpcError::INVALID_PARAMS, "Invalid id: required signed 64-bit integer",
            DfxErrorCode::INVALID_PARAMS,
            "{\"param\":\"id\",\"expectedType\":\"integer\",\"constraint\":\"signed-int64\"}");
        return true;
    }
    const auto snapshot = dfx::RuntimeDfxGetJobSnapshot(jobId);
    if (snapshot.status == dfx::CoroutineQueryStatus::DISABLED) {
        outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "Coroutine analysis is not enabled",
            DfxErrorCode::DOMAIN_DISABLED, "{\"reason\":\"domain-disabled\"}");
        return true;
    }
    if (snapshot.status == dfx::CoroutineQueryStatus::NOT_FOUND) {
        outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "Job is no longer registered", DfxErrorCode::UNKNOWN_JOB,
            "{\"reason\":\"unknown-job\",\"jobId\":" + std::to_string(jobId) + "}");
        return true;
    }
    outResponse = "{\"id\":" + std::to_string(id) + ",\"result\":" + snapshot.json + "}";
    return true;
}

} // namespace debug_agent
} // namespace kmp
