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

#ifndef KOTLIN_DEBUG_AGENT_H
#define KOTLIN_DEBUG_AGENT_H

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    KMP_DEBUG_AGENT_OK = 0,
    KMP_DEBUG_AGENT_ERR_DISABLED = 1,
    KMP_DEBUG_AGENT_ERR_ALREADY = 2,
    KMP_DEBUG_AGENT_ERR_BIND = 3,
    KMP_DEBUG_AGENT_ERR_INTERNAL = 4,
} Kotlin_DebugAgentStatus;

/** Credential directory (the app sandbox files dir). The agent writes <dir>/cdp.txt there and
 *  publishes only its path in /json/list. Call before start(); NULL/"" or a relative directory
 *  disables startup. Changes while running are ignored. The Host reads the file with hdc recv. */
void KotlinDebugAgentSetCredentialDir(const char* dir);

/** Start the CDP server; preferred_port <= 0 selects the default 9222. */
Kotlin_DebugAgentStatus KotlinDebugAgentStart(int preferred_port);

/** Stop the CDP server and release the IO thread. */
void KotlinDebugAgentStop(void);

/** Query the running state; out_port may be NULL. */
Kotlin_DebugAgentStatus KotlinDebugAgentIsRunning(int* out_port);

/** Return the current listening port, or -1 when not running. */
int KotlinDebugAgentGetPort(void);

/** For demos that verify the RuntimeLog -> CDP Log.entryAdded path. */
void KotlinDebugAgentEmitRuntimeLog(int level, const char* message);

/** Business log reporting: the tag is caller-supplied (for example a module name), so the
 *  console can tell entries apart by module. */
void KotlinDebugAgentEmitRuntimeLogTag(int level, const char* tag, const char* message);

#ifdef __cplusplus
}
#endif

#endif // KOTLIN_DEBUG_AGENT_H
