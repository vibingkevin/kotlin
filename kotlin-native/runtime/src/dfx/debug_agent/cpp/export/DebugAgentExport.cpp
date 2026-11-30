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

#include "AgentBootstrap.h"

#include <chrono>
#include <cstdint>
#include <string>

#include "Common.h"
#include "RuntimeDfxApi.h"
#include "Logging.hpp"
#include "export/kotlin_debug_agent.h"

namespace {

constexpr int64_t NO_THREAD_ID = 0;
// Log levels mirrored from the Kotlin-side RuntimeLog API: 1 = error, 2 = warning, 3 = info,
// 4 = debug. Unknown values fall back to debug, matching the Kotlin default level.
constexpr int LOG_LEVEL_ERROR = 1;
constexpr int LOG_LEVEL_WARNING = 2;
constexpr int LOG_LEVEL_INFO = 3;
constexpr int LOG_LEVEL_DEBUG = 4;

} // namespace

extern "C" {
RUNTIME_EXPORT void KotlinDebugAgentSetCredentialDir(const char* dir)
{
    kmp::debug_agent::AgentBootstrap::Instance().SetCredentialDir(dir != nullptr ? std::string(dir) : std::string());
}

RUNTIME_EXPORT Kotlin_DebugAgentStatus KotlinDebugAgentStart(int preferred_port)
{
    return kmp::debug_agent::AgentBootstrap::Instance().Start(preferred_port);
}

RUNTIME_EXPORT void KotlinDebugAgentStop(void)
{
    kmp::debug_agent::AgentBootstrap::Instance().Stop();
}

RUNTIME_EXPORT Kotlin_DebugAgentStatus KotlinDebugAgentIsRunning(int* out_port)
{
    return kmp::debug_agent::AgentBootstrap::Instance().IsRunning(out_port);
}

RUNTIME_EXPORT int KotlinDebugAgentGetPort(void)
{
    return kmp::debug_agent::AgentBootstrap::Instance().GetPort();
}

RUNTIME_EXPORT void KotlinDebugAgentEmitRuntimeLog(int level, const char* message)
{
    const char* safeMessage = message != nullptr ? message : "";
    switch (level) {
        case LOG_LEVEL_ERROR:
            RuntimeLogError({kotlin::logging::Tag::kRT}, "%s", safeMessage);
            break;
        case LOG_LEVEL_WARNING:
            RuntimeLogWarning({kotlin::logging::Tag::kRT}, "%s", safeMessage);
            break;
        case LOG_LEVEL_INFO:
            RuntimeLogInfo({kotlin::logging::Tag::kRT}, "%s", safeMessage);
            break;
        case LOG_LEVEL_DEBUG:
            RuntimeLogDebug({kotlin::logging::Tag::kRT}, "%s", safeMessage);
            break;
        default:
            RuntimeLogDebug({kotlin::logging::Tag::kRT}, "%s", safeMessage);
            break;
    }
}

RUNTIME_EXPORT void KotlinDebugAgentEmitRuntimeLogTag(int level, const char* tag, const char* message)
{
    // The tag is caller-supplied, so it cannot use RuntimeLog's compile-time tag macro; the
    // record goes straight to the DFX ring. When no debug agent is attached,
    // RuntimeDfxIsLogConsumerActive() returns immediately, so Release cost is ~zero.
    if (!dfx::RuntimeDfxIsLogConsumerActive()) {
        return;
    }
    const char* safeTag = (tag != nullptr && tag[0] != '\0') ? tag : "biz";
    const char* safeMessage = message != nullptr ? message : "";
    const int64_t nowNs = static_cast<int64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
    // The compiler-side entry has no thread information: the ring stores 0 for it.
    dfx::RuntimeDfxOnRuntimeLogEntry(level, safeTag, safeMessage, NO_THREAD_ID, nowNs, nowNs);
}

} // extern "C"
