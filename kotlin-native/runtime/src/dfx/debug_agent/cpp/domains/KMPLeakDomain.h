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

#include <mutex>
#include <string>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {

class CdpSession;
class KMPHeapDomain;

// SR007 CDP KMPLeak domain: forwards leakcanary detection records (published by Kotlin through
// the dfx_api queue) as KMPLeak.leakDetected events, and toggles app-side monitoring through the
// control callback. triggerHeapDump is routed in-process to KMPHeap.takeHeapDump so the panel
// keeps one dump contract (accepted:true / -32000 + 20005 while a dump is in progress).
class KMPLeakDomain : public CdpDomain {
public:
    KMPLeakDomain(CdpSession& session, KMPHeapDomain& heapDomain) noexcept;
    ~KMPLeakDomain() override;

    bool HandleMethod(const std::string& method, int id, const std::string& params,
        std::string& outResponse) override;

    /** Session poll point: pushes at most one event with up to 16 queued records. */
    void PublishPending() override;

private:
    // Per-method handlers of HandleMethod: keep each one small (code check oversized-function/G.FUD.05).
    bool HandleEnable(int id, std::string& outResponse);
    bool HandleDisable(int id, std::string& outResponse);
    bool HandleGetRecords(int id, std::string& outResponse);
    bool HandleClear(int id, std::string& outResponse);
    bool HandleExportJson(int id, std::string& outResponse);
    bool HandleTriggerHeapDump(int id, const std::string& params, std::string& outResponse);

    CdpSession& session_;
    KMPHeapDomain& heapDomain_;
    std::mutex mutex_;
    bool subscribed_ = false;
};

} // namespace debug_agent
} // namespace kmp
