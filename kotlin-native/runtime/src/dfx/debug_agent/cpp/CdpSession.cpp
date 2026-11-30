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

#include <algorithm>
#include <limits>

#include "JsonReader.h"
#include "WebSocket.h"
#include "domains/KMPCoroutineDomain.h"
#include "domains/KMPHeapDomain.h"
#include "domains/KMPLeakDomain.h"
#include "domains/KMPLockDomain.h"
#include "domains/KMPProfilerDomain.h"
#include "domains/KMPThreadDomain.h"
#include "domains/LogDomain.h"
#include "domains/KMPMemoryDomain.h"
#include "domains/RuntimeDomain.h"

namespace kmp {
namespace debug_agent {
namespace {
std::string RequestError(const std::string& id, JsonRpcError code, const char* message, const char* reason)
{
    return DfxErrorWithId(id, code, message, DfxErrorCode::BAD_REQUEST,
        "{\"reason\":\"" + std::string(reason) + "\"}");
}

bool ReadRequestId(const dfx::JsonDocument& document, int& id)
{
    const auto* member = document.Find("id");
    int64_t value = 0;
    if (member == nullptr || !member->ReadInt64(value) || value < std::numeric_limits<int>::min() ||
        value > std::numeric_limits<int>::max()) {
        return false;
    }
    id = static_cast<int>(value);
    return true;
}

std::string LimitResponse(int id, std::string response)
{
    if (response.size() <= WebSocket::MAX_FRAME_SIZE) {
        return response;
    }
    return DfxError(id, JsonRpcError::SERVER_ERROR, "Result exceeds transport frame capacity",
        DfxErrorCode::SESSION_DROPPED,
        "{\"source\":\"ws-frame\",\"reason\":\"result-too-large\",\"capacityUnit\":\"bytes\",\"capacity\":" +
        std::to_string(WebSocket::MAX_FRAME_SIZE) + ",\"requiredBytes\":" + std::to_string(response.size()) + "}");
}

std::string DomainPrefix(const std::string& method)
{
    auto dot = method.find('.');
    if (dot == std::string::npos) {
        return {};
    }
    return method.substr(0, dot);
}

} // namespace

bool extractJsonInt64Field(const std::string& json, const char* key, int64_t& out)
{
    return dfx::RuntimeDfxReadJsonInt64Field(json.data(), json.size(), key, &out);
}

CdpSession::CdpSession()
{
    RegisterDomain("Runtime", std::make_unique<RuntimeDomain>());
    RegisterDomain("KMPCoroutine", std::make_unique<KMPCoroutineDomain>());
    // SR007 needs the heap domain (its dump worker backs KMPLeak), SR002 registers the profiler.
    auto heapDomain = std::make_unique<KMPHeapDomain>(*this);
    auto* heapDomainPtr = heapDomain.get();
    RegisterDomain("KMPHeap", std::move(heapDomain));
    RegisterDomain("KMPLeak", std::make_unique<KMPLeakDomain>(*this, *heapDomainPtr));
    RegisterDomain("KMPProfiler", std::make_unique<KMPProfilerDomain>(*this));
    auto logDomain = std::make_unique<LogDomain>(*this);
    logDomain_ = logDomain.get();
    RegisterDomain("Log", std::move(logDomain));
    RegisterDomain("KMPThread", std::make_unique<KMPThreadDomain>());
    auto lockDomain = std::make_unique<KMPLockDomain>(*this);
    lockDomain_ = lockDomain.get();
    RegisterDomain("KMPLock", std::move(lockDomain));
    // SR003 Memory observability: heap usage points, GC timeline and allocation samples.
    RegisterDomain("KMPMemory", std::make_unique<KMPMemoryDomain>(*this));
}

CdpSession::~CdpSession() = default;

void CdpSession::RegisterDomain(const std::string& prefix, std::unique_ptr<CdpDomain> domain)
{
    domainByPrefix_[prefix] = domain.get();
    domains_.push_back(std::move(domain));
}

std::string CdpSession::HandleMessage(const std::string& message)
{
    if (message.size() > WebSocket::MAX_FRAME_SIZE) {
        return RequestError("null", JsonRpcError::PARSE_ERROR, "Parse error: message too large", "message-too-large");
    }
    dfx::JsonDocument document;
    if (!dfx::ReadJsonDocument(message, document)) {
        return RequestError("null", JsonRpcError::PARSE_ERROR, "Invalid JSON", "invalid-json");
    }
    int id = 0;
    if (document.type != dfx::JsonType::OBJECT || document.duplicateMembers || !ReadRequestId(document, id)) {
        return RequestError("null", JsonRpcError::PARSE_ERROR, "Invalid request", "invalid-envelope");
    }
    const auto* method = document.Find("method");
    if (method == nullptr || method->type != dfx::JsonType::STRING || method->text.empty()) {
        return RequestError(std::to_string(id), JsonRpcError::PARSE_ERROR, "Invalid method", "invalid-method");
    }
    const auto* params = document.Find("params");
    if (params != nullptr && params->type != dfx::JsonType::OBJECT && params->type != dfx::JsonType::NULL_VALUE) {
        return DfxError(id, JsonRpcError::INVALID_PARAMS, "Invalid params", DfxErrorCode::INVALID_PARAMS,
            "{\"param\":\"params\",\"expectedType\":\"object\"}");
    }
    const auto it = domainByPrefix_.find(DomainPrefix(method->text));
    std::string response;
    const std::string parameters = params == nullptr || params->type == dfx::JsonType::NULL_VALUE ? "{}" : params->raw;
    if (it != domainByPrefix_.end() && it->second->HandleMethod(method->text, id, parameters, response)) {
        return LimitResponse(id, std::move(response));
    }
    return LimitResponse(id, DfxError(id, JsonRpcError::METHOD_NOT_FOUND, "Method not found",
        DfxErrorCode::NOT_SUPPORTED, "{\"method\":\"" + DfxEscapeJsonValue(method->text) + "\"}"));
}

void CdpSession::SendEvent(const std::string& method, const std::string& paramsJson)
{
    // Format outside the lock: the frame build allocates, and holding a mutex across it would
    // serialize the IO thread against a domain worker for no reason.
    std::string event = "{\"method\":\"" + method + "\",\"params\":" + paramsJson + "}";
    std::lock_guard<std::mutex> guard(eventsMutex_);
    if (pendingEvents_.size() >= MAX_PENDING_EVENTS) {
        pendingEvents_.pop_front();
        ++droppedEvents_;
    }
    pendingEvents_.push_back(std::move(event));
}

uint64_t CdpSession::TakeDroppedEvents() noexcept
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    const uint64_t dropped = droppedEvents_;
    droppedEvents_ = 0;
    return dropped;
}

bool CdpSession::SendDfxNotice(DfxErrorCode dfxCode, const std::string& detailJson, const std::string& text,
    uint64_t coroutineEpoch)
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    if (pendingNotices_.size() >= maxPendingNotices) {
        return false;
    }
    pendingNotices_.push_back({"{\"method\":\"Log.entryAdded\",\"params\":" +
        DfxNoticeParams(dfxCode, detailJson, text) + "}", coroutineEpoch});
    return true;
}

const std::string* CdpSession::PeekNotice() const noexcept
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    return pendingNotices_.empty() ? nullptr : &pendingNotices_.front().payload;
}

uint64_t CdpSession::PeekNoticeEpoch() const noexcept
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    return pendingNotices_.empty() ? 0 : pendingNotices_.front().coroutineEpoch;
}

void CdpSession::PopNotice() noexcept
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    if (!pendingNotices_.empty()) {
        pendingNotices_.pop_front();
    }
}

std::vector<std::string> CdpSession::DrainEvents(size_t maxEvents)
{
    std::lock_guard<std::mutex> guard(eventsMutex_);
    const size_t count = std::min(maxEvents, pendingEvents_.size());
    std::vector<std::string> events;
    events.reserve(count);
    for (size_t index = 0; index < count; ++index) {
        events.push_back(std::move(pendingEvents_.front()));
        pendingEvents_.pop_front();
    }
    return events;
}

void CdpSession::PublishPendingLogEvents(size_t maxTake)
{
    if (logDomain_ != nullptr) {
        logDomain_->PublishPendingLogEvents(maxTake);
    }
}

void CdpSession::PublishPendingDomainEvents()
{
    for (auto& domain : domains_) {
        domain->PublishPending();
    }
    if (lockDomain_ != nullptr) {
        lockDomain_->publishPending();
    }
}

void CdpSession::NotifyProfilerHostStreamDrained() noexcept
{
    auto it = domainByPrefix_.find("KMPProfiler");
    if (it == domainByPrefix_.end() || it->second == nullptr) {
        return;
    }
    static_cast<KMPProfilerDomain*>(it->second)->OnHostStreamDrained();
}

} // namespace debug_agent
} // namespace kmp