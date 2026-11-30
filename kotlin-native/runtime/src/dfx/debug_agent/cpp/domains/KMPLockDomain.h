/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef DFX_DEBUG_AGENT_DOMAINS_KMP_LOCK_DOMAIN_H
#define DFX_DEBUG_AGENT_DOMAINS_KMP_LOCK_DOMAIN_H

#include <cstddef>
#include <deque>
#include <mutex>
#include <string>

#include "CdpDomain.h"

namespace kotlin {
namespace lock_report {
struct LockReport;
} // namespace lock_report
} // namespace kotlin

namespace kmp {
namespace debug_agent {

// CDP KMPLock domain (deadlock / lock contention): LockRegistry watchdog timeout and cycle reports,
// KMPLock.report CDP events for the frontend; stacks symbolized on the callback thread before enqueue.
class CdpSession;

class KMPLockDomain : public CdpDomain {
public:
    explicit KMPLockDomain(CdpSession& session) noexcept;
    ~KMPLockDomain() override;

    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;

    /** Session poll point: converts pending reports into CDP events. */
    void publishPending();

private:
    static void onReportThunk(const kotlin::lock_report::LockReport& report, void* ctx) noexcept;
    void onReport(const kotlin::lock_report::LockReport& report) noexcept;

    CdpSession& session_;
    std::mutex mutex_;
    std::deque<std::string> pending_;
    size_t droppedReports_ = 0;
    bool subscribed_ = false;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_DOMAINS_KMP_LOCK_DOMAIN_H
