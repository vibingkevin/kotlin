/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0.
 */

#ifdef KONAN_OHOS

#include <napi/native_api.h>

#include "ArkTSNapiRefCleaner.h"
#include "Logging.hpp"
#include "Memory.h"
#include "Natives.h"

extern "C" KNativePtr Konan_ArkInterop_createWeakReference(KNativePtr envPtr, KNativePtr valuePtr) {
    auto env = reinterpret_cast<napi_env>(envPtr);
    auto value = reinterpret_cast<napi_value>(valuePtr);
    if (env == nullptr || value == nullptr) return nullptr;

    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
    if (!RegisterNapiRefCleaner(env)) return nullptr;

    napi_ref ref = nullptr;
    auto status = napi_create_reference(env, value, 0, &ref);
    if (status != napi_ok) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "ArkWeakReference: napi_create_reference failed, status = %d", status);
        return nullptr;
    }
    return reinterpret_cast<KNativePtr>(ref);
}

extern "C" KNativePtr Konan_ArkInterop_getWeakReferenceValue(KNativePtr envPtr, KNativePtr refPtr) {
    auto env = reinterpret_cast<napi_env>(envPtr);
    auto ref = reinterpret_cast<napi_ref>(refPtr);
    if (env == nullptr || ref == nullptr) return nullptr;

    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
    napi_value value = nullptr;
    auto status = napi_get_reference_value(env, ref, &value);
    if (status != napi_ok) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "ArkWeakReference: napi_get_reference_value failed, status = %d", status);
        return nullptr;
    }
    // A collected weak referent is reported as napi_ok with a null value.
    return reinterpret_cast<KNativePtr>(value);
}

extern "C" void Konan_ArkInterop_disposeWeakReference(KNativePtr envPtr, KNativePtr refPtr) {
    auto env = reinterpret_cast<napi_env>(envPtr);
    auto ref = reinterpret_cast<napi_ref>(refPtr);
    if (env == nullptr || ref == nullptr) return;
    EnqueueNapiRefDelete(env, ref);
}

#endif // KONAN_OHOS
