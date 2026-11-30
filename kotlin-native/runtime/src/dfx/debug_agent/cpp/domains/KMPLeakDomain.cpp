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

#include "domains/KMPLeakDomain.h"

#include <string>

#include "CdpSession.h"
#include "Runtime.h"
#include "domains/KMPHeapDomain.h"
#include "leak/RuntimeDfxLeakApi.h"

namespace kmp {
namespace debug_agent {
namespace {
// One publish round pushes at most this many records; the rest stays queued for the next round.
constexpr int MAX_LEAK_RECORDS_PER_EVENT = 16;

// The control callback enters Kotlin (LeakCanary.start/stop) and is invoked from the CDP IO
// thread, which is a plain std::thread. Attach it to the runtime first, exactly like the dump
// worker does, or the Kotlin side runs on an unregistered thread.
void InvokeLeakControl(int op) noexcept
{
    kotlin::CalledFromNativeGuard guard(/*reentrant=*/true);
    dfx::leak::InvokeLeakWatchControl(op);
}
} // namespace

KMPLeakDomain::KMPLeakDomain(CdpSession& session, KMPHeapDomain& heapDomain) noexcept
    : session_(session), heapDomain_(heapDomain)
{
}

KMPLeakDomain::~KMPLeakDomain() = default;

bool KMPLeakDomain::HandleMethod(const std::string& method, int id, const std::string& params,
    std::string& outResponse)
{
    if (method == "KMPLeak.enable") {
        return HandleEnable(id, outResponse);
    }
    if (method == "KMPLeak.disable") {
        return HandleDisable(id, outResponse);
    }
    if (method == "KMPLeak.getRecords") {
        return HandleGetRecords(id, outResponse);
    }
    if (method == "KMPLeak.clear") {
        return HandleClear(id, outResponse);
    }
    if (method == "KMPLeak.exportJson") {
        return HandleExportJson(id, outResponse);
    }
    if (method == "KMPLeak.triggerHeapDump") {
        return HandleTriggerHeapDump(id, params, outResponse);
    }
    return false;
}

bool KMPLeakDomain::HandleEnable(int id, std::string& outResponse)
{
    // Monitoring lives in the app: LeakCanary.start() installs the bridge and registers the
    // control callback. Without it the domain still serves getRecords/exportJson.
    {
        std::lock_guard lock(mutex_);
        subscribed_ = true;
    }
    if (dfx::leak::HasLeakWatchControl()) {
        InvokeLeakControl(dfx::leak::LEAK_CONTROL_START);
        outResponse = DfxOkResponse(id, "{\"supported\":true,\"monitoringStarted\":true}");
    } else {
        outResponse = DfxOkResponse(id,
            "{\"supported\":false,\"monitoringStarted\":false,"
            "\"unsupportedReason\":\"LeakCanary.start() not called by the app; records will be "
            "forwarded once the app starts monitoring\"}");
    }
    return true;
}

bool KMPLeakDomain::HandleDisable(int id, std::string& outResponse)
{
    if (dfx::leak::HasLeakWatchControl()) {
        InvokeLeakControl(dfx::leak::LEAK_CONTROL_STOP);
    }
    {
        std::lock_guard lock(mutex_);
        subscribed_ = false;
    }
    outResponse = DfxOkResponse(id, "{}");
    return true;
}

bool KMPLeakDomain::HandleGetRecords(int id, std::string& outResponse)
{
    std::string records;
    dfx::leak::SnapshotLeakRecords(records);
    outResponse = DfxOkResponse(id, "{\"records\":" + records + "}");
    return true;
}

bool KMPLeakDomain::HandleClear(int id, std::string& outResponse)
{
    if (dfx::leak::HasLeakWatchControl()) {
        InvokeLeakControl(dfx::leak::LEAK_CONTROL_CLEAR);
    }
    dfx::leak::ClearLeakRecords();
    outResponse = DfxOkResponse(id, "{\"cleared\":true}");
    return true;
}

bool KMPLeakDomain::HandleExportJson(int id, std::string& outResponse)
{
    std::string records;
    dfx::leak::SnapshotLeakRecords(records);
    outResponse = DfxOkResponse(id, "{\"json\":" + records + "}");
    return true;
}

bool KMPLeakDomain::HandleTriggerHeapDump(int id, const std::string& params, std::string& outResponse)
{
    // Dump itself is SR004's contract; this only routes, so the panel calls one method and
    // still receives KMPHeap.dumpProgress / dumpDone / dumpError.
    return heapDomain_.HandleMethod("KMPHeap.takeHeapDump", id, params, outResponse);
}

void KMPLeakDomain::PublishPending()
{
    {
        std::lock_guard lock(mutex_);
        if (!subscribed_) {
            return;
        }
    }
    std::string records = "[";
    std::string json;
    int count = 0;
    // At most 16 records per event round; the remaining records stay queued.
    while (count < MAX_LEAK_RECORDS_PER_EVENT && dfx::leak::PollLeakRecord(json)) {
        if (count != 0) {
            records += ',';
        }
        records += json;
        ++count;
    }
    if (count == 0) {
        return;
    }
    records += ']';
    session_.SendEvent("KMPLeak.leakDetected", "{\"records\":" + records + "}");
}

} // namespace debug_agent
} // namespace kmp
