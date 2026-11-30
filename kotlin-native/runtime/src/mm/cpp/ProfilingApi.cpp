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

#include "KString.h"
#include "Natives.h"
#include "ProfilingSession.h"
#include "ProfilingTypes.h"
#include "Types.h"
#include "Memory.h"
#include "StackCapture.hpp"

#include <cstdint>
#include <cstring>
#include <vector>

using kotlin::dfx::profiling::IsAllowedSamplingIntervalUs;
using kotlin::dfx::profiling::ProfilingError;
using kotlin::dfx::profiling::ProfilingSession;
using kotlin::dfx::profiling::ThreadScope;
using kotlin::dfx::profiling::WireMemcpy;

extern "C" {
namespace {

bool parseThreadScope(KInt threadScopeArg, ThreadScope* out) noexcept {
    if (threadScopeArg == static_cast<KInt>(ThreadScope::K_ALL_KOTLIN_WORKERS)) {
        *out = ThreadScope::K_ALL_KOTLIN_WORKERS;
        return true;
    }
    return false;
}

} // namespace

RUNTIME_NOTHROW int Kotlin_native_runtime_Profiling_start(KInt intervalUs, KInt threadScopeArg) {
    if (!IsAllowedSamplingIntervalUs(static_cast<int>(intervalUs))) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    ThreadScope scope = ThreadScope::K_ALL_KOTLIN_WORKERS;
    if (!parseThreadScope(threadScopeArg, &scope)) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    return static_cast<int>(ProfilingSession::Instance().Start(static_cast<int>(intervalUs), scope));
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_diagHandlerEnter() {
    return static_cast<KLong>(ProfilingSession::Instance().DiagHandlerEnter());
}

RUNTIME_NOTHROW int Kotlin_native_runtime_Profiling_stop() {
    return static_cast<int>(ProfilingSession::Instance().Stop());
}

RUNTIME_NOTHROW int Kotlin_native_runtime_Profiling_clear() {
    return static_cast<int>(ProfilingSession::Instance().Clear());
}

RUNTIME_NOTHROW KBoolean Kotlin_native_runtime_Profiling_isRunning() {
    return ProfilingSession::Instance().IsRunning();
}

RUNTIME_NOTHROW int Kotlin_native_runtime_Profiling_dumpRawSamples(KRef pathObj) {
    if (pathObj == nullptr) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    char* path = CreateCStringFromString(pathObj);
    if (path == nullptr) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    const int code = static_cast<int>(ProfilingSession::Instance().DumpRawSamples(path));
    DisposeCString(path);
    return code;
}

RUNTIME_NOTHROW int Kotlin_native_runtime_Profiling_exportSession(KRef pathObj) {
    if (pathObj == nullptr) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    char* path = CreateCStringFromString(pathObj);
    if (path == nullptr) {
        return static_cast<int>(ProfilingError::K_INVALID_ARGUMENT);
    }
    const int code = static_cast<int>(ProfilingSession::Instance().ExportSession(path));
    DisposeCString(path);
    return code;
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_sampleCount() {
    return static_cast<KLong>(ProfilingSession::Instance().SampleCount());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_droppedSampleCount() {
    return static_cast<KLong>(ProfilingSession::Instance().DroppedSampleCount());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_dropLockSampleCount() {
    return static_cast<KLong>(ProfilingSession::Instance().DropLockSampleCount());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_overwrittenSampleCount() {
    return static_cast<KLong>(ProfilingSession::Instance().OverwrittenSampleCount());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_unreadOverwrittenSampleCount() {
    return static_cast<KLong>(ProfilingSession::Instance().UnreadOverwrittenSampleCount());
}

OBJ_GETTER(Kotlin_native_runtime_Profiling_pullRawSamples, KInt maxBytes) {
    if (maxBytes < 8) {
        RETURN_OBJ(nullptr);
    }
    size_t cap = static_cast<size_t>(maxBytes);
    if (cap > 2u * 1024u * 1024u) {
        cap = 2u * 1024u * 1024u;
    }
    std::vector<uint8_t> buf(cap);
    const size_t n = ProfilingSession::Instance().PullRawSamples(buf.data(), cap);
    if (n == 0) {
        RETURN_OBJ(nullptr);
    }
    ObjHolder holder;
    ObjHeader* arr = AllocArrayInstance(theByteArrayTypeInfo, static_cast<uint32_t>(n), holder.slot());
    if (arr == nullptr) {
        RETURN_OBJ(nullptr);
    }
    WireMemcpy(ByteArrayAddressOfElementAt(arr->array(), 0), buf.data(), n);
    RETURN_OBJ(holder.obj());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_targetThreadCount() {
    return static_cast<KLong>(ProfilingSession::Instance().TargetThreadCount());
}

RUNTIME_NOTHROW KLong Kotlin_native_runtime_Profiling_discoveredThreadCount() {
    return static_cast<KLong>(ProfilingSession::Instance().DiscoveredThreadCount());
}

RUNTIME_NOTHROW KBoolean Kotlin_native_runtime_Profiling_isTargetListCapped() {
    return ProfilingSession::Instance().IsTargetListCapped();
}


RUNTIME_EXPORT OBJ_GETTER(Kotlin_native_runtime_Profiling_captureStackPcs, KInt maxDepth, KInt skipFrames) {
    constexpr int MIN_CAPTURE_DEPTH = 1;
    constexpr int MAX_CAPTURE_DEPTH = 128;
    int depth = maxDepth;
    if (depth < MIN_CAPTURE_DEPTH) {
        depth = MIN_CAPTURE_DEPTH;
    } else if (depth > MAX_CAPTURE_DEPTH) {
        depth = MAX_CAPTURE_DEPTH;
    }
    const auto depthCap = static_cast<uint16_t>(depth);
    const auto skip = static_cast<uint16_t>(skipFrames < 0 ? 0 : skipFrames);

    std::vector<uintptr_t> buffer(static_cast<size_t>(depthCap));
    const auto captured = kotlin::dfx::profiling::CaptureCurrentThreadStack(buffer.data(), depthCap, skip);

    ObjHolder holder;
    ObjHeader* result = AllocArrayInstance(theLongArrayTypeInfo, static_cast<int32_t>(captured.depth), holder.slot());
    if (result == nullptr) {
        RETURN_OBJ(nullptr);
    }
    for (uint16_t index = 0; index < captured.depth; ++index) {
        *LongArrayAddressOfElementAt(result->array(), static_cast<KInt>(index)) = static_cast<KLong>(buffer[index]);
    }
    RETURN_OBJ(holder.obj());
}

} // extern "C"
