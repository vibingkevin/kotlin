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

#include "domains/RuntimeDomain.h"

#include <sstream>

#include "RuntimeDfxApi.h"

namespace kmp {
namespace debug_agent {
bool RuntimeDomain::HandleMethod(const std::string& method, int id, const std::string& /*params*/,
    std::string& outResponse)
{
    if (method == "Runtime.disable") {
        dfx::RuntimeDfxOnRuntimeDisable();
        std::ostringstream oss;
        oss << "{\"id\":" << id << ",\"result\":{}}";
        outResponse = oss.str();
        return true;
    }
    if (method == "Runtime.enable") {
        dfx::RuntimeDfxOnRuntimeEnable();
        std::ostringstream oss;
        oss << "{\"id\":" << id << ",\"result\":{}}";
        outResponse = oss.str();
        return true;
    }
    return false;
}

} // namespace debug_agent
} // namespace kmp
