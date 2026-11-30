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

#include "OomEventReporter.hpp"

#ifdef KONAN_OHOS

#include <cstring>
#include <ctime>
#include <deviceinfo.h>
#include <dlfcn.h>
#include <hilog/log.h>
#include <iomanip>
#include <sstream>
#include <string>
#include "hiappevent/hiappevent.h"

#define OHOS_OOM_EVENT_MIN_API 26
#define OOM_EVENT_LOG_INFO(fmt, ...) OH_LOG_Print(LOG_APP, LOG_INFO, 0xFF00, "KotlinRuntime", fmt, ##__VA_ARGS__)
#define OOM_EVENT_LOG_ERROR(fmt, ...) OH_LOG_Print(LOG_APP, LOG_ERROR, 0xFF00, "KotlinRuntime", fmt, ##__VA_ARGS__)

#define KN_STRINGIFY_(value) #value
#define KN_STRINGIFY(value) KN_STRINGIFY_(value)

#ifndef KOTLIN_NATIVE_HIAPPEVENT_FW_VERSION
#define KOTLIN_NATIVE_HIAPPEVENT_FW_VERSION unknown
#endif

namespace {

using OHHiAppEventReportFrameworkMemAnomalyFn =
        int (*)(OH_HiAppEvent_FrameworkType type, const char* value, const char* description);

OHHiAppEventReportFrameworkMemAnomalyFn ResolveReportFrameworkMemAnomaly() {
    // Only available starting from a minimum API version.
    if (OH_GetSdkApiVersion() < OHOS_OOM_EVENT_MIN_API) {
        return nullptr;
    }

    static OHHiAppEventReportFrameworkMemAnomalyFn fn =
            reinterpret_cast<OHHiAppEventReportFrameworkMemAnomalyFn>(
                    dlsym(RTLD_DEFAULT, "OH_HiAppEvent_ReportFrameworkMemAnomaly"));
    if (fn == nullptr) {
        OOM_EVENT_LOG_ERROR("HiAppEvent: ReportFrameworkMemAnomaly symbol not found");
    }
    return fn;
}

} // namespace

void kotlin::ReportOomEvent(
        const char* dumpPath, std::size_t memoryUsage, std::size_t threshold, const char* timestamp) noexcept {
    OHHiAppEventReportFrameworkMemAnomalyFn report = ResolveReportFrameworkMemAnomaly();
    if (report == nullptr) {
        OOM_EVENT_LOG_ERROR("OH_HiAppEvent_ReportFrameworkMemAnomaly is unavailable");
        return;
    }

    std::ostringstream description;
    description << "Kotlin/Native heap over OOM threshold;";
    if (dumpPath != nullptr) {
        description << " dump_path=" << dumpPath << ";";
    }
    description << " memory_usage=" << memoryUsage << "; oom_threshold=" << threshold << "; timestamp=" << timestamp;
    std::string descriptionStr = description.str();

    int result = report(OH_KMP_KOTLIN, KN_STRINGIFY(KOTLIN_NATIVE_HIAPPEVENT_FW_VERSION), descriptionStr.c_str());
    OOM_EVENT_LOG_INFO("HiAppEvent: ReportFrameworkMemAnomaly finished. result=%{public}d", result);
}

void kotlin::ReportOomEventWithoutDump(std::size_t memoryUsage, std::size_t threshold) noexcept {
    std::time_t now = std::time(nullptr);
    std::tm localTime{};
    if (localtime_r(&now, &localTime) == nullptr) {
        std::memset(&localTime, 0, sizeof(localTime));
    }
    std::ostringstream timestamp;
    timestamp << std::put_time(&localTime, "%Y-%m-%d %H:%M:%S");
    ReportOomEvent(nullptr, memoryUsage, threshold, timestamp.str().c_str());
}

#else

void kotlin::ReportOomEvent(const char*, std::size_t, std::size_t, const char*) noexcept {}

void kotlin::ReportOomEventWithoutDump(std::size_t, std::size_t) noexcept {}

#endif
