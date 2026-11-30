/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "domains/KMPLockDomain.h"

#include <vector>

#include "CdpSession.h"
#include "LockRegistry.hpp"
#include "StackTrace.hpp"
#include "ThreadDump.hpp"
#include "DfxJson.h"

namespace kmp {
namespace debug_agent {

using kotlin::lock_report::LockReport;

namespace {

constexpr size_t kMaxPendingReports = 32;

std::string okResponse(int id, const std::string& resultJson) {
    return "{\"id\":" + std::to_string(id) + ",\"result\":" + resultJson + "}";
}

std::string framesJsonFromTrace(const kotlin::StackTrace<>& frames) {
    std::string out = "[";
    bool first = true;
    size_t emittedFrames = 0;
    for (const auto& part : kotlin::GetStackTraceFrameParts(frames.data())) {
        if (part.inlinedFramesSkipped) {
            continue;
        }
        if (emittedFrames >= kotlin::thread_dump::kMaxUserVisibleStackFrames) {
            break;
        }
        if (!first) {
            out += ',';
        }
        first = false;
        std::string file;
        long line = -1;
        dfx::splitLocation(part.location, file, line);
        out += dfx::frameJson(part.symbol, file, line, part.image, part.imageOffset, part.inlined);
        ++emittedFrames;
    }
    out += "]";
    return out;
}

std::string framesJsonFromPcs(const void* const* pcs, size_t count) {
    if (pcs == nullptr || count == 0) {
        return "[]";
    }
    // Copy explicitly: Android NDK libc++ rejects vector<void*>(const void* const*, ...).
    std::vector<void*> buf(count);
    for (size_t i = 0; i < count; ++i) {
        buf[i] = const_cast<void*>(pcs[i]);
    }
    return framesJsonFromTrace(kotlin::StackTrace<>::fromFrames(std::move(buf)));
}

} // namespace

KMPLockDomain::KMPLockDomain(CdpSession& session) noexcept : session_(session) {}

KMPLockDomain::~KMPLockDomain() {
    kotlin::lock_registry::setReportCallback(nullptr, nullptr);
}

void KMPLockDomain::onReportThunk(const LockReport& report, void* ctx) noexcept {
    if (ctx == nullptr) {
        return;
    }
    // The callback comes from the watchdog thread; onReport must not throw.
    static_cast<KMPLockDomain*>(ctx)->onReport(report);
}

void KMPLockDomain::onReport(const LockReport& report) noexcept {
    try {
        std::string waiterFrames = framesJsonFromPcs(report.waiterPcs, report.waiterPcCount);
        // Holder stacks are not cached on the uncontended acquire path; capture them here.
        std::string holderFrames = "null";
        if (report.holderTid != 0) {
            kotlin::StackTrace<> frames;
            {
                kotlin::thread_dump::ExclusiveDumpGuard exclusive;
                if (exclusive) {
                    frames = kotlin::thread_dump::captureThreadStack(report.holderTid);
                }
            }
            if (frames.size() != 0) {
                holderFrames = framesJsonFromTrace(frames);
            }
        }
        std::string json = "{\"kind\":\"";
        json += report.isCycle ? "cycle" : "timeout";
        json += "\",\"lockId\":";
        json += std::to_string(report.lockId);
        json += ",\"lockType\":\"";
        json += dfx::jsonEscape(report.lockType != nullptr ? report.lockType : "unknown");
        json += "\",\"holderTid\":";
        json += std::to_string(report.holderTid);
        json += ",\"waiterTid\":";
        json += std::to_string(report.waiterTid);
        json += ",\"waitMs\":";
        json += std::to_string(report.waitMs);
        json += ",\"holderStack\":";
        json += holderFrames;
        json += ",\"waiterStack\":";
        json += waiterFrames;
        json += "}";
        {
            std::lock_guard lock(mutex_);
            if (pending_.size() >= kMaxPendingReports) {
                pending_.pop_front();
                ++droppedReports_;
            }
            pending_.push_back(std::move(json));
        }
    } catch (...) {
        // Watchdog thread: dropping this report is preferable to killing the process.
    }
}

bool KMPLockDomain::HandleMethod(const std::string& method, int id, const std::string& params,
                                 std::string& outResponse) {
    if (method == "KMPLock.enable") {
        if (!kotlin::lock_registry::enabled()) {
            outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "lock registry is not enabled",
                    DfxErrorCode::NOT_ENABLED, "{\"reason\":\"lock-registry-off\"}");
            return true;
        }
        if (subscribed_) {
            outResponse = okResponse(id, "{\"supported\":true}");
            return true;
        }
        kotlin::lock_registry::setReportCallback(&KMPLockDomain::onReportThunk, this);
        subscribed_ = true;
        outResponse = okResponse(id, "{\"supported\":true}");
        return true;
    }
    if (method == "KMPLock.disable") {
        if (subscribed_) {
            kotlin::lock_registry::setReportCallback(nullptr, nullptr);
            subscribed_ = false;
        }
        outResponse = okResponse(id, "{}");
        return true;
    }
    if (method == "KMPLock.getStatus") {
        std::string out = "{\"supported\":";
        out += kotlin::lock_registry::enabled() ? "true" : "false";
        out += ",\"enabled\":";
        out += subscribed_ ? "true" : "false";
        out += ",\"timeoutMs\":";
        out += std::to_string(kotlin::lock_registry::getContentionTimeoutMs());
        out += ",\"watchdogIntervalMs\":";
        out += std::to_string(kotlin::lock_registry::getWatchdogIntervalMs());
        out += "}";
        outResponse = okResponse(id, out);
        return true;
    }
    return false;
}

void KMPLockDomain::publishPending() {
    std::deque<std::string> batch;
    size_t dropped = 0;
    {
        std::lock_guard lock(mutex_);
        batch.swap(pending_);
        dropped = droppedReports_;
        droppedReports_ = 0;
    }
    for (auto& json : batch) {
        session_.SendEvent("KMPLock.report", json);
    }
    if (dropped == 0) {
        return;
    }
    const std::string detail = std::string("{\"source\":\"KMPLock.report\",\"dropped\":") +
            std::to_string(dropped) + ",\"capacity\":" + std::to_string(kMaxPendingReports) +
            ",\"unit\":\"reports\"}";
    if (!session_.SendDfxNotice(DfxErrorCode::SESSION_DROPPED, detail,
            "lock report queue dropped the oldest reports")) {
        std::lock_guard lock(mutex_);
        droppedReports_ += dropped;
    }
}

} // namespace debug_agent
} // namespace kmp
