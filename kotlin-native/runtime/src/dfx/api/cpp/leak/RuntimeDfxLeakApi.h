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

#include <cstddef>
#include <string>

// SR007 CDP bridge (KMPLeak domain <-> Kotlin leakcanary):
//  - when monitoring starts, the Kotlin side registers a control callback via setLeakWatchControl
//    (op: 1=start, 0=stop, 2=clear), letting DevTools start/stop monitoring over CDP;
//  - detection results are pushed as JSON into the queue via publishLeakRecord; the KMPLeak domain
//    polls it and emits the KMPLeak.leakDetected event.
namespace dfx {
namespace leak {

// Control op codes shared with LeakCdpBridge.handleControlOp on the Kotlin side.
constexpr int LEAK_CONTROL_START = 1;
constexpr int LEAK_CONTROL_STOP = 0;
constexpr int LEAK_CONTROL_CLEAR = 2;

using LeakWatchControlCallback = void (*)(int op) noexcept;

void SetLeakWatchControl(LeakWatchControlCallback callback) noexcept;
bool HasLeakWatchControl() noexcept;
void InvokeLeakWatchControl(int op) noexcept;

void PublishLeakRecord(const char* json) noexcept;
bool PollLeakRecord(std::string& out) noexcept;
size_t PendingLeakRecords() noexcept;
void ClearLeakRecords() noexcept;
/**
 * Renders every currently queued record as a JSON array without consuming it:
 * `[<record>,...]`. Returns the number of records rendered. This is the source of
 * KMPLeak.getRecords and KMPLeak.exportJson, so both report the same history.
 */
size_t SnapshotLeakRecords(std::string& outJsonArray) noexcept;

} // namespace leak
} // namespace dfx
