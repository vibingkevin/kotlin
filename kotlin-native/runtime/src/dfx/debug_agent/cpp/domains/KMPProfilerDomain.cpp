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

#include "domains/KMPProfilerDomain.h"

#include <chrono>
#include <climits>
#include <sstream>

#include "AgentBootstrap.h"
#include "CdpDomain.h"
#include "CdpSession.h"
#include "HttpDiscovery.h"
#include "JsonReader.h"
#include "Logging.hpp"
#include "ProfilingSession.h"
#include "ProfilingTypes.h"

namespace kmp {
namespace debug_agent {
namespace {

/** Link-time anchor: `strings libkn.so | grep DFX_LIBKN_BUILD` after CrossDist + cleanLink. */
extern "C" const char kDfxLibKnBuildAnchor[] = "DFX_LIBKN_BUILD_20251124_STOP";

using kotlin::dfx::profiling::ProfilingError;
using kotlin::dfx::profiling::ProfilingSession;
using kotlin::dfx::profiling::ThreadScope;

std::string OkResponse(int id, const std::string& resultJson) {
    return "{\"id\":" + std::to_string(id) + ",\"result\":" + resultJson + "}";
}

std::string InvalidSamplingIntervalResponse(int id, const std::string& message, const std::string& detailJson) {
    return DfxError(id, JsonRpcError::INVALID_PARAMS, message, DfxErrorCode::INVALID_PARAMS, detailJson);
}

std::string ProfilingOperationError(int id, ProfilingError rc, const char* operation) {
    switch (rc) {
        case ProfilingError::K_ALREADY_RUNNING:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "Profiling is already running", DfxErrorCode::BUSY,
                "{\"reason\":\"profiling-already-running\",\"operation\":\"" + std::string(operation) + "\"}");
        case ProfilingError::K_NOT_SUPPORTED:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "CPU profiling is not supported in this build",
                DfxErrorCode::NOT_ENABLED, "{\"reason\":\"profiling-not-supported\",\"operation\":\"" +
                                                     std::string(operation) + "\"}");
        case ProfilingError::K_INVALID_ARGUMENT:
            return DfxError(id, JsonRpcError::INVALID_PARAMS, "Invalid profiling request",
                DfxErrorCode::INVALID_PARAMS, "{\"reason\":\"invalid-profiling-state\",\"operation\":\"" +
                                                      std::string(operation) + "\"}");
        case ProfilingError::K_EXPORT_FAILED:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "Profiling export failed", DfxErrorCode::EXPORT_FAILED,
                "{\"reason\":\"profiling-export-failed\",\"operation\":\"" + std::string(operation) + "\"}");
        case ProfilingError::K_NOT_RUNNING:
            return DfxError(id, JsonRpcError::SERVER_ERROR, "No active profiling session", DfxErrorCode::BUSY,
                "{\"reason\":\"profiling-not-running\",\"operation\":\"" + std::string(operation) + "\"}");
        case ProfilingError::K_OK:
            break;
    }
    return DfxError(id, JsonRpcError::SERVER_ERROR, "Profiling operation failed", DfxErrorCode::NOT_SUPPORTED,
        "{\"reason\":\"profiling-internal\",\"operation\":\"" + std::string(operation) + "\"}");
}

/**
 * Parses optional [samplingIntervalUs]: absent → default; present → strict JSON integer in {500,1000,5000}.
 * @return false when [outError] carries the unified -32602 / dfxCode 20004 body.
 */
bool ParseSamplingIntervalUs(int id, const std::string& params, int& intervalUs, std::string& outError) {
    using kotlin::dfx::profiling::IsAllowedSamplingIntervalUs;
    using kotlin::dfx::profiling::K_DEFAULT_INTERVAL_US;

    dfx::JsonDocument document;
    if (!dfx::ReadJsonDocument(params, document) || document.type != dfx::JsonType::OBJECT ||
        document.duplicateMembers) {
        outError = InvalidSamplingIntervalResponse(
            id, "Invalid params", "{\"param\":\"params\",\"expectedType\":\"object\"}");
        return false;
    }
    const auto* field = document.Find("samplingIntervalUs");
    if (field == nullptr) {
        intervalUs = K_DEFAULT_INTERVAL_US;
        return true;
    }
    int64_t parsed = 0;
    if (!field->ReadInt64(parsed)) {
        outError = InvalidSamplingIntervalResponse(
            id, "samplingIntervalUs must be a JSON integer",
            "{\"param\":\"samplingIntervalUs\",\"expectedType\":\"integer\",\"constraint\":\"no-fraction-or-exponent\"}");
        return false;
    }
    if (parsed < INT32_MIN || parsed > INT32_MAX) {
        outError = InvalidSamplingIntervalResponse(
            id, "samplingIntervalUs is out of range",
            "{\"param\":\"samplingIntervalUs\",\"expectedType\":\"integer\",\"constraint\":\"int32\"}");
        return false;
    }
    intervalUs = static_cast<int>(parsed);
    if (!IsAllowedSamplingIntervalUs(intervalUs)) {
        outError = InvalidSamplingIntervalResponse(
            id, "samplingIntervalUs must be one of 500, 1000, 5000",
            "{\"param\":\"samplingIntervalUs\",\"allowed\":[500,1000,5000]}");
        return false;
    }
    return true;
}

int64_t NowSteadyMs() noexcept {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
                   std::chrono::steady_clock::now().time_since_epoch())
            .count();
}

void AppendStopProfilerStats(
    std::ostringstream& out,
    const ProfilingSession& session,
    const AgentBootstrap::ProfilerRawDrainDiag& diag,
    uint64_t pulledChunks) {
    out << "\"sampleCount\":" << session.SampleCount() << ",\"droppedSampleCount\":" << session.DroppedSampleCount()
        << ",\"unreadOverwrittenSampleCount\":" << session.UnreadOverwrittenSampleCount()
        << ",\"hostStreamConsumedSampleCount\":" << session.HostStreamConsumedSampleCount()
        << ",\"profilerRawSendOkBatches\":" << diag.sendOkBatches
        << ",\"profilerRawSendWouldBlock\":" << diag.sendWouldBlock
        << ",\"profilerRawSendPartial\":" << diag.sendPartial << ",\"profilerRawSendError\":" << diag.sendError
        << ",\"profilerRawPendingOutStalls\":" << diag.pendingOutStalls
        << ",\"profilerRawFdClosed\":" << diag.rawFdClosed
        << ",\"dropLockSampleCount\":" << session.DropLockSampleCount()
        << ",\"kotlinCandidateThreadCount\":" << session.TargetThreadCount()
        << ",\"targetThreadCount\":" << session.TargetThreadCount()
        << ",\"discoveredThreadCount\":" << session.DiscoveredThreadCount()
        << ",\"isTargetListCapped\":" << (session.IsTargetListCapped() ? "true" : "false")
        << ",\"busySetLive\":" << session.OnCpuBusySetLive() << ",\"busySetAvg\":" << session.OnCpuBusySetAvg()
        << ",\"busySetCap\":" << session.OnCpuBusySetCap() << ",\"diagHandlerEnter\":" << session.DiagHandlerEnter()
        << ",\"diagCpuFilterKeep\":" << session.DiagCpuFilterKeep()
        << ",\"diagCpuFilterSkip\":" << session.DiagCpuFilterSkip()
        << ",\"diagTimerOverruns\":" << session.DiagTimerOverruns() << ",\"agentPulledChunks\":" << pulledChunks
        << ",\"stwExcludedSamples\":" << session.StwDroppedSampleCount();
}

std::string buildStopResultJson(
    const ProfilingSession& session,
    const std::string& meta,
    const AgentBootstrap::ProfilerRawDrainDiag& diag,
    uint64_t pulledChunks) {
    std::ostringstream out;
    // Bump when validating libkn on device: strings libkn.so | grep DFX_KMP_STOP_BUILD
    out << "{\"stopped\":true,\"dfxBuildId\":\"DFX_KMP_STOP_BUILD_20251124\",\"profile\":null,"
           "\"transport\":\"ws-binary-opcode2\",\"meta\":" << meta << ",\"stats\":{";
    AppendStopProfilerStats(out, session, diag, pulledChunks);
    out << "},\"hostSymbolize\":\"dfx-symbolize-session.py --raw <payloads> "
        << "--meta meta.json --libkn libkn.so\"}";
    return out.str();
}

} // namespace

KMPProfilerDomain::KMPProfilerDomain(CdpSession& session) noexcept : session_(session) {}

void KMPProfilerDomain::OnHostStreamDrained() noexcept {
    streaming_.store(false, std::memory_order_release);
    session_.SendEvent("KMPProfiler.streamDrained", "{}");
}

KMPProfilerDomain::~KMPProfilerDomain() {
    auto& s = ProfilingSession::Instance();
    if (s.IsRunning()) {
        s.Stop();
        streaming_.store(false, std::memory_order_release);
        startSteadyMs_.store(0, std::memory_order_relaxed);
        RuntimeLogInfo({::kotlin::logging::Tag::kRT},
                       "[KMPProfiler] orphan sampling auto-stopped on session teardown");
    } else {
        streaming_.store(false, std::memory_order_release);
        startSteadyMs_.store(0, std::memory_order_relaxed);
    }
}

bool KMPProfilerDomain::HandleMethod(
    const std::string& method, int id, const std::string& params, std::string& outResponse) {
    if (method == "KMPProfiler.enable" || method == "KMPProfiler.disable") {
        outResponse = OkResponse(id, "{}");
        return true;
    }
    if (method == "KMPProfiler.start") {
        return HandleStart(id, params, outResponse);
    }
    if (method == "KMPProfiler.stop") {
        return HandleStop(id, outResponse);
    }
    if (method == "KMPProfiler.clear") {
        return HandleClear(id, outResponse);
    }
    if (method == "KMPProfiler.isRunning") {
        return HandleIsRunning(id, outResponse);
    }
    return false;
}

bool KMPProfilerDomain::HandleStart(int id, const std::string& params, std::string& outResponse) {
    auto& session = ProfilingSession::Instance();
    int intervalUs = 0;
    if (!ParseSamplingIntervalUs(id, params, intervalUs, outResponse)) {
        return true;
    }
    const auto rc = session.Start(intervalUs, ThreadScope::K_ALL_KOTLIN_WORKERS);
    if (rc != ProfilingError::K_OK) {
        outResponse = ProfilingOperationError(id, rc, "start");
        return true;
    }
    activeIntervalUs_ = intervalUs;
    pulledChunks_.store(0, std::memory_order_relaxed);
    startSteadyMs_.store(NowSteadyMs(), std::memory_order_release);
    durationHintSent_.store(false, std::memory_order_release);
    streaming_.store(true, std::memory_order_release);
    AgentBootstrap::ResetProfilerRawDrainDiag();
    AgentBootstrap::NudgeProfilerRawDrain();
    const std::string meta = session.BuildHostMetaJson(intervalUs);
    std::ostringstream result;
    result << "{\"started\":true,\"samplingIntervalUs\":" << intervalUs
           <<
           ",\"threadScope\":\"ALL_KOTLIN_WORKERS\""
           <<
           ",\"transport\":\"ws-binary-opcode2\""
           <<
           ",\"rawWebSocketPath\":\"" << HttpDiscovery::profilerRawPath << "\""
           <<
           ",\"meta\":" << meta << "}";
    outResponse = OkResponse(id, result.str());
    return true;
}

bool KMPProfilerDomain::HandleStop(int id, std::string& outResponse) {
    // Prevent dead-stripping the build anchor in release links.
    if (kDfxLibKnBuildAnchor[0] == '\0') {
        return false;
    }
    auto& session = ProfilingSession::Instance();
    const auto rc = session.Stop();
    startSteadyMs_.store(0, std::memory_order_relaxed);
    streaming_.store(false, std::memory_order_release);
    if (rc != ProfilingError::K_OK && rc != ProfilingError::K_NOT_RUNNING) {
        outResponse = ProfilingOperationError(id, rc, "stop");
        return true;
    }
    const std::string meta = session.BuildHostMetaJson(activeIntervalUs_);
    const auto diag = AgentBootstrap::GetProfilerRawDrainDiag();
    const std::string result = buildStopResultJson(
        session,
        meta,
        diag,
        pulledChunks_.load(std::memory_order_relaxed));
    outResponse = OkResponse(id, result);
    return true;
}

bool KMPProfilerDomain::HandleClear(int id, std::string& outResponse) {
    auto& session = ProfilingSession::Instance();
    if (session.IsRunning()) {
        outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "Cannot clear data while profiling is active",
            DfxErrorCode::BUSY, "{\"reason\":\"profiling-active\"}");
        return true;
    }
    streaming_.store(false, std::memory_order_release);
    const ProfilingError rc = session.Clear();
    if (rc != ProfilingError::K_OK) {
        outResponse = ProfilingOperationError(id, rc, "clear");
        return true;
    }
    outResponse = OkResponse(id, "{\"cleared\":true}");
    return true;
}

bool KMPProfilerDomain::HandleIsRunning(int id, std::string& outResponse) {
    auto& session = ProfilingSession::Instance();
    const char* runningLit = session.IsRunning() ? "true" : "false";
    outResponse = OkResponse(id, std::string("{\"isRunning\":") + runningLit + "}");
    return true;
}

} // namespace debug_agent
} // namespace kmp