/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef DFX_DEBUG_AGENT_DOMAINS_KMP_THREAD_DOMAIN_H
#define DFX_DEBUG_AGENT_DOMAINS_KMP_THREAD_DOMAIN_H

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {

// CDP KMPThread domain (thread dump for deadlock diagnostics): list / single stack / all stacks (<=128 frames).
class KMPThreadDomain : public CdpDomain {
public:
    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_DOMAINS_KMP_THREAD_DOMAIN_H
