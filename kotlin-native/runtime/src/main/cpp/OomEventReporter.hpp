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

namespace kotlin {

/** Kotlin heap size above which the runtime reports a framework memory anomaly. */
inline constexpr std::size_t kOomEventThresholdBytes = 1536 * 1024 * 1024;

/**
 * Reports the heap being over [threshold] through HiAppEvent. Does nothing outside OHOS, and on OHOS only logs
 * when the API is unavailable. [dumpPath] may be null when no heap dump accompanies the event.
 */
void ReportOomEvent(const char* dumpPath, std::size_t memoryUsage, std::size_t threshold, const char* timestamp) noexcept;

/** Same as [ReportOomEvent] without a heap dump, stamped with the current local time. */
void ReportOomEventWithoutDump(std::size_t memoryUsage, std::size_t threshold) noexcept;

} // namespace kotlin
