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

/*
 * DFX log bridge cinterop header.
 *
 * Binds the runtime's existing C exports (debug_agent.bc / noop_debugAgent.bc):
 *  - KotlinDebugAgentEmitRuntimeLogTag: feeds the LogRingBuffer, surfaced through
 *    the CDP Log domain as `Log.entryAdded`.
 *  - KotlinDebugAgentGetPort: current CDP server listening port, -1 when not running.
 *
 * The header mirrors kotlin-native/runtime/src/dfx/debug_agent/cpp/export/kotlin_debug_agent.h;
 * it is duplicated here because the cinterop consumer lives in a separate repository.
 */
#ifndef DFXLOG_H
#define DFXLOG_H

#ifdef __cplusplus
extern "C" {
#endif

void KotlinDebugAgentEmitRuntimeLogTag(int level, const char* tag, const char* message);
int KotlinDebugAgentGetPort(void);

#ifdef __cplusplus
}
#endif

#endif /* DFXLOG_H */
