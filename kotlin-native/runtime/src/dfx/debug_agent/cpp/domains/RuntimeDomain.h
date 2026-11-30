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

#ifndef DFX_DEBUG_AGENT_DOMAINS_RUNTIME_DOMAIN_H
#define DFX_DEBUG_AGENT_DOMAINS_RUNTIME_DOMAIN_H

#include <string>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {
// Runtime domain: enable / disable only.
class RuntimeDomain : public CdpDomain {
public:
    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_DOMAINS_RUNTIME_DOMAIN_H
