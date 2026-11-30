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
 * HiLog NDK stub header for the DFX logging puncture.
 *
 * Declares only the surface the puncture uses. The real declarations come from the OHOS NDK
 * (//base/hiviewdfx/hilog/interfaces/native/innerkits/include/hilog/log.h); this stub is kept
 * minimal on purpose so the cinterop does not depend on an NDK include path being configured.
 *
 * Symbol availability: OH_LOG_Print is API 8+. Do NOT switch to OH_LOG_PrintMsg (API 18+):
 * on older runtimes that symbol may be unresolved and fault at call time.
 */
#ifndef DFX_HILOG_STUB_H
#define DFX_HILOG_STUB_H

#include <stdarg.h>

#ifdef __cplusplus
extern "C" {
#endif

/** Log types. */
#define LOG_APP 0

/** Log levels (numeric values are the HiLog wire levels, not an enum). */
#define LOG_DEBUG 3
#define LOG_INFO 4
#define LOG_WARN 5
#define LOG_ERROR 6
#define LOG_FATAL 7

/**
 * Writes one record to HiLog.
 *
 * @param type     LOG_APP for application logs.
 * @param level    One of LOG_DEBUG / LOG_INFO / LOG_WARN / LOG_ERROR / LOG_FATAL.
 * @param domain   Service domain, e.g. 0xD002.
 * @param tag      Record tag shown in DevEco Log.
 * @param fmt      printf-style format; use "%{public}s" to avoid the default redaction.
 */
int OH_LOG_Print(int type, int level, unsigned int domain, const char* tag, const char* fmt, ...);

#ifdef __cplusplus
}
#endif

#endif /* DFX_HILOG_STUB_H */
