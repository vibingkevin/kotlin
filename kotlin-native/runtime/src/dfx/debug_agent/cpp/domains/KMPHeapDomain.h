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
#include <thread>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {

class CdpSession;

// SR004 one-click kdump: dumps the Kotlin heap into the application sandbox and reports the device
// path, so the host pulls the file over hdc and converts it to HPROF with kdumputil.
//
// The snapshot itself is the runtime's own async dump entry: it takes the dump guard, enters STW
// and (on OHOS) forks the gzip writer. This domain only orchestrates it, on a worker thread, and
// reports progress, so the CDP IO thread stays free to answer the request and stream events:
//   KMPHeap.takeHeapDump -> {"accepted":true}
//   KMPHeap.dumpProgress -> {"phase":"dump","percent":5|30|100}
//   KMPHeap.dumpDone     -> {"devicePath","sizeBytes","buildId"}
//   KMPHeap.dumpError    -> {"stage":"open"|"dump","reason"}
// Release builds link noop_debugAgent instead, so the whole domain is absent there.
class KMPHeapDomain : public CdpDomain {
public:
    explicit KMPHeapDomain(CdpSession& session) noexcept;
    ~KMPHeapDomain() override;

    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;

private:
    void RunDump(const std::string& dir);
    void SendDumpProgress(int percent);
    void SendDumpError(const std::string& stage, const std::string& reason);
    void FinishDump() noexcept;
    void FailDump(int fd, const std::string& path, const std::string& stage, const std::string& reason) noexcept;
    void SendEvent(const std::string& method, const std::string& paramsJson);

    CdpSession& session_;
    std::thread dumpThread_;
    bool dumpRunning_ = false; // guarded by dumpMutex_
    std::mutex dumpMutex_;
};

} // namespace debug_agent
} // namespace kmp
