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

#include "leak/RuntimeDfxLeakApi.h"

#include <atomic>
#include <deque>
#include <mutex>
#include <utility>

#include "Common.h"
#include "KString.h"
#include "Types.h"

namespace dfx {
namespace leak {

namespace {
// Bounded record queue: the device side must never grow without a bound because a Host
// stopped reading. Full queue drops the oldest record, matching the watch queue policy.
constexpr size_t MAX_QUEUED_LEAK_RECORDS = 256;

std::atomic<LeakWatchControlCallback> g_controlCallback{nullptr};
std::mutex g_queueMutex;
// Unpushed records: KMPLeak.leakDetected drains this queue.
std::deque<std::string> g_pending;
// Visible history: getRecords/exportJson read this. Both are bounded and share the same cap;
// clear() resets both so the panel view and the device history stay in step.
std::deque<std::string> g_history;
} // namespace

void SetLeakWatchControl(LeakWatchControlCallback callback) noexcept
{
    g_controlCallback.store(callback, std::memory_order_release);
}

bool HasLeakWatchControl() noexcept
{
    return g_controlCallback.load(std::memory_order_acquire) != nullptr;
}

void InvokeLeakWatchControl(int op) noexcept
{
    auto callback = g_controlCallback.load(std::memory_order_acquire);
    if (callback != nullptr) {
        callback(op);
    }
}

void PublishLeakRecord(const char* json) noexcept
{
    if (json == nullptr || json[0] == '\0') {
        return;
    }
    try {
        std::lock_guard lock(g_queueMutex);
        if (g_pending.size() >= MAX_QUEUED_LEAK_RECORDS) {
            g_pending.pop_front();
        }
        if (g_history.size() >= MAX_QUEUED_LEAK_RECORDS) {
            g_history.pop_front();
        }
        g_pending.emplace_back(json);
        g_history.emplace_back(json);
    } catch (...) {
        // A failed allocation only loses this record; it must not propagate to the app thread.
    }
}

bool PollLeakRecord(std::string& out) noexcept
{
    try {
        std::lock_guard lock(g_queueMutex);
        if (g_pending.empty()) {
            return false;
        }
        out = std::move(g_pending.front());
        g_pending.pop_front();
        return true;
    } catch (...) {
        return false;
    }
}

size_t PendingLeakRecords() noexcept
{
    try {
        std::lock_guard lock(g_queueMutex);
        return g_pending.size();
    } catch (...) {
        return 0;
    }
}

void ClearLeakRecords() noexcept
{
    try {
        std::lock_guard lock(g_queueMutex);
        g_pending.clear();
        g_history.clear();
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

size_t SnapshotLeakRecords(std::string& outJsonArray) noexcept
{
    try {
        std::lock_guard lock(g_queueMutex);
        outJsonArray.clear();
        outJsonArray.push_back('[');
        size_t count = 0;
        for (const auto& record : g_history) {
            if (count != 0) {
                outJsonArray.push_back(',');
            }
            outJsonArray += record;
            ++count;
        }
        outJsonArray.push_back(']');
        return count;
    } catch (...) {
        outJsonArray = "[]";
        return 0;
    }
}

} // namespace leak
} // namespace dfx

// ---- Kotlin @GCUnsafeCall entries (bound by Debugging/DfxLeakBridge) ----
// Convention: the first parameter of an object method is the receiver (ObjHeader*).
extern "C" RUNTIME_EXPORT void Kotlin_native_runtime_Debugging_dfxSetLeakWatchControl(
    ObjHeader* /*thiz*/, dfx::leak::LeakWatchControlCallback callback)
{
    dfx::leak::SetLeakWatchControl(callback);
}

extern "C" RUNTIME_EXPORT void Kotlin_native_runtime_Debugging_dfxPublishLeakRecord(
    ObjHeader* /*thiz*/, KRef json)
{
    if (json == nullptr) {
        return;
    }
    char* text = CreateCStringFromString(json);
    if (text == nullptr) {
        return;
    }
    dfx::leak::PublishLeakRecord(text);
    DisposeCString(text);
}
