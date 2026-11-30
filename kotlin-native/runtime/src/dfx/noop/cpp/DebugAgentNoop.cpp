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

#include "Common.h"
#include "export/kotlin_debug_agent.h"

extern "C" {
RUNTIME_EXPORT void KotlinDebugAgentSetCredentialDir(const char* /*dir*/) {}

RUNTIME_EXPORT Kotlin_DebugAgentStatus KotlinDebugAgentStart(int /*preferred_port*/)
{
    return KMP_DEBUG_AGENT_ERR_DISABLED;
}

RUNTIME_EXPORT void KotlinDebugAgentStop(void) {}

RUNTIME_EXPORT Kotlin_DebugAgentStatus KotlinDebugAgentIsRunning(int* out_port)
{
    if (out_port != nullptr) {
        *out_port = -1;
    }
    return KMP_DEBUG_AGENT_ERR_DISABLED;
}

RUNTIME_EXPORT int KotlinDebugAgentGetPort(void)
{
    return -1;
}

RUNTIME_EXPORT void KotlinDebugAgentEmitRuntimeLog(int /*level*/, const char* /*message*/) {}

RUNTIME_EXPORT void KotlinDebugAgentEmitRuntimeLogTag(
    int /*level*/, const char* /*tag*/, const char* /*message*/) {}
} // extern "C"
