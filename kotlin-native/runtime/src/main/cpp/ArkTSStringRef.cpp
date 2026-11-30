/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#ifdef KONAN_OHOS

#include <deviceinfo.h>
#include <dlfcn.h>
#include "ArkTSConfig.h"
#include "ArkTSNapiRefCleaner.h"
#include "ArkTSStringRef.h"
#include "Memory.h"
#include "MemoryManagerSwitch.hpp"
#include "Natives.h"
#include "Runtime.h"
#include "Types.h"

namespace {
// Minimum OpenHarmony SDK API level that exposes napi_open_critical_scope /
// napi_close_critical_scope / napi_get_buffer_string_utf16_in_critical_scope.
constexpr int kMinApiLevelForCriticalScope = 23;
// Minimum OpenHarmony SDK API level that exposes napi_create_external_string_utf16.
constexpr int kMinApiLevelForExternalString = 22;
} // namespace

// Forward declarations
typedef void (*napi_finalize_callback)(void* finalize_data, void* finalize_hint);
extern "C" void* CreateStablePointer(ObjHeader* object);
extern "C" void DisposeStablePointer(void* ref);
// DerefStablePointer is declared as OBJ_GETTER in Memory.cpp; spell out its
// post-macro-expansion signature here so ExternalStringFinalizer can recover
// the Kotlin object handle for CRT_UnPin without pulling in mm internals.
extern "C" ObjHeader* DerefStablePointer(void* ref, ObjHeader** OBJ_RESULT);

typedef napi_status (*OpenScopeFunc)(napi_env env, NapiCriticalScope* scope);
typedef napi_status (*CloseScopeFunc)(napi_env env, NapiCriticalScope scope);
typedef napi_status (*GetBufferStringFunc)(
    napi_env env, napi_value value, const char16_t** buffer, size_t* length);
typedef napi_status (*CreateExternalUtf16StringFunc)(
    napi_env env,
    const char16_t* str,
    size_t length,
    napi_finalize_callback finalize_callback,
    void* finalize_hint,
    napi_value* result);

struct {
    // napi_open_critical_scope.
    OpenScopeFunc openScope;
    // napi_close_critical_scope.
    CloseScopeFunc closeScope;
    // napi_get_buffer_string_utf16_in_critical_scope.
    GetBufferStringFunc getBufferString;
    // napi_create_external_string_utf16.
    CreateExternalUtf16StringFunc createExternalUtf16String;
} g_arkApis;

namespace {
// Indicates whether the napi_get_buffer_string_utf16_in_critical_scope API is available.
static bool g_isGetBufferStringApiAvailable = false;

// Indicates whether the napi_create_external_string_utf16 API is available.
static bool g_isCreateExternalStringApiAvailable = false;

} // namespace

extern "C" {
void Kotlin_ArkTS_initStringRef() {
    int version = OH_GetSdkApiVersion();
    RuntimeLogInfo({ kotlin::logging::Tag::kRT },
                   "[StringZeroCopy] OH_GetSdkApiVersion() = %d", version);
    if (version >= kMinApiLevelForCriticalScope) {
        g_arkApis.openScope =
            (OpenScopeFunc)dlsym(RTLD_DEFAULT, "napi_open_critical_scope");
        g_arkApis.closeScope =
            (CloseScopeFunc)dlsym(RTLD_DEFAULT, "napi_close_critical_scope");
        g_arkApis.getBufferString = (GetBufferStringFunc)dlsym(
            RTLD_DEFAULT, "napi_get_buffer_string_utf16_in_critical_scope");
        RuntimeAssert(g_arkApis.openScope != nullptr,
                      "napi_open_critical_scope must be found");
        RuntimeAssert(g_arkApis.closeScope != nullptr,
                      "napi_close_critical_scope must be found");
        RuntimeAssert(g_arkApis.getBufferString != nullptr,
                      "napi_get_buffer_string_utf16_in_critical_scope must be found");
        g_isGetBufferStringApiAvailable =
            g_arkApis.openScope && g_arkApis.closeScope && g_arkApis.getBufferString;
    }
    if (version >= kMinApiLevelForExternalString) {
        g_arkApis.createExternalUtf16String = (CreateExternalUtf16StringFunc)dlsym(
            RTLD_DEFAULT, "napi_create_external_string_utf16");
        RuntimeAssert(g_arkApis.createExternalUtf16String != nullptr,
                      "napi_create_external_string_utf16 must be found");
        g_isCreateExternalStringApiAvailable =
            g_arkApis.createExternalUtf16String != nullptr;
    }
}

bool Kotlin_ArkTS_isGetBufferStringApiAvailable() {
    return g_isGetBufferStringApiAvailable;
}

bool Kotlin_ArkTS_isCreateExternalStringApiAvailable() {
    return g_isCreateExternalStringApiAvailable;
}
} // extern "C"

NapiScopeGuard::NapiScopeGuard(napi_env env) {
    RuntimeAssert(env, "NapiScopeGuard env must be valid");
    env_ = env;
    auto status = g_arkApis.openScope(env_, &scope_);
    RuntimeAssert(status == napi_ok, "napi_open_critical_scope failed(%d)", status);
}

ALWAYS_INLINE void NapiScopeGuard::Close() {
    if (scope_) {
        auto status = g_arkApis.closeScope(env_, scope_);
        RuntimeAssert(status == napi_ok, "napi_close_critical_scope failed(%d)", status);
        scope_ = nullptr;
    }
}

NapiScopeGuard::~NapiScopeGuard() {
    Close();
}

ArkTSStringRef* ArkTSStringRef::tryCreate(napi_env env, napi_value value) {
    // If api is not available, or current thread is not main thread, will fallback to copy.
    if (!Kotlin_ArkTSConfig_getArkToKotlinEnabled() ||
        !Kotlin_ArkTS_isGetBufferStringApiAvailable() ||
        !IsArkTSMainThread()) {
        return nullptr;
    }
    const char16_t* buffer = nullptr;
    size_t length = 0;
    {
        kotlin::ThreadStateGuard threadStateGuard(kotlin::ThreadState::kNative, true);
        NapiScopeGuard guard(env);
        auto status = g_arkApis.getBufferString(env, value, &buffer, &length);
        // This operation may fail due to the ArkTS string is not encoded in UTF-16.
        if (status != napi_ok) {
            RuntimeLogWarning(
                { kotlin::logging::Tag::kRT },
                "[String0Copy] ArkTSStringRef::tryCreate: napi_get_buffer_string_utf16_in_critical_scope failed(%d)",
                status);
            return nullptr;
        }
    }
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
    if (!RegisterNapiRefCleaner(env)) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "[String0Copy] failed to register NapiRefCleaner");
        return nullptr;
    }
    napi_ref ref = nullptr;
    auto status = napi_create_reference(env, value, 1, &ref);
    RuntimeAssert(status == napi_ok,
                  "ArkTSStringRef::tryCreate: napi_create_reference failed(%d)", status);
    RuntimeLogDebug({ kotlin::logging::Tag::kRT },
                    "[String0Copy] share ArkTS string to Kotlin, length = %zu", length);
    return new ArkTSStringRef(env, ref, length);
}

ArkTSStringRef::~ArkTSStringRef() {
    napi_ref oldRef = this->ref_.exchange(nullptr, std::memory_order_release);
    if (env_ == nullptr || oldRef == nullptr) {
        return;
    }
    EnqueueNapiRefDelete(env_, oldRef);
}

std::u16string_view ArkTSStringRef::getStringView() {
    if (hasCached_.load(std::memory_order_acquire)) {
        return cachedString_;
    }
    if (isSameThread()) {
        const char16_t* buffer = nullptr;
        size_t length = 0;
        RuntimeAssert(value_, "ArkTSStringRef::getStringView: napi_value must be valid");
        // Must ensure that the scope has been opened before invoking this function.
        auto status = g_arkApis.getBufferString(env_, value_, &buffer, &length);
        RuntimeAssert(status == napi_ok,
                      "ArkTSStringRef::getStringView: getBufferString failed(%d)", status);
        RuntimeAssert(buffer,
                      "ArkTSStringRef::getStringView: getBufferString must return valid buffer");
        return std::u16string_view(buffer, length);
    }

    // Accessing this object on another thread requires degradation to string copying.
    fallbackToCopy();
    return cachedString_;
}

void ArkTSStringRef::fallbackToCopy() {
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
    {
        std::unique_lock<std::mutex> lock(mutex_);
        if (hasCached_.load(std::memory_order_acquire)) {
            return;
        }
        if (isCaching_) {
            cv_.wait(lock, [this]() { return this->hasCached_.load(std::memory_order_acquire); });
            return;
        }
        isCaching_ = true;
    }

    auto submitted = SubmitTaskToArkTSMainThread([this, env = env_]() {
        RuntimeLogWarning({ kotlin::logging::Tag::kRT },
                          "[String0Copy] ArkTSStringRef::getStringView: fallback to string copying");
        napi_value result = nullptr;
        auto status = napi_get_reference_value(this->env_, this->ref_.load(std::memory_order_acquire), &result);
        RuntimeAssert(status == napi_ok,
                      "ArkTSStringRef: napi_get_reference_value failed, status = %d", status);
        size_t length = 0;
        status = napi_get_value_string_utf16(this->env_, result, nullptr, 0, &length);
        RuntimeAssert(status == napi_ok,
                      "ArkTSStringRef: napi_get_value_string_utf16 get length failed, status = %d",
                      status);
        std::u16string utf16(length, u'\0');
        status = napi_get_value_string_utf16(this->env_, result, utf16.data(), length + 1, nullptr);
        RuntimeAssert(status == napi_ok,
                      "ArkTSStringRef: napi_get_value_string_utf16 get data failed, status = %d",
                      status);
        napi_ref oldRef;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            cachedString_ = std::move(utf16);
            oldRef = ref_.exchange(nullptr, std::memory_order_release);
            hasCached_.store(true, std::memory_order_release);
            isCaching_ = false;
            // Waiters may release this proxy once they acquire the mutex.
            cv_.notify_all();
        }
        if (oldRef != nullptr) {
            napi_delete_reference(env, oldRef);
        }
    });
    RuntimeAssert(submitted, "ArkTSStringRef: failed to submit string copy to the main ArkTS thread");

    std::unique_lock<std::mutex> lock(mutex_);
    cv_.wait(lock, [this]() { return this->hasCached_.load(std::memory_order_acquire); });
}

napi_value ArkTSStringRef::toNapiValue(napi_env env) {
    // it's too complicated to check if napi_ref/napi_value is valid, so here we
    // just copy to a new ark string and return.
    std::u16string copiedString = this->withStringView([](std::u16string_view sv) { return std::u16string(sv); });
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
    napi_value result = nullptr;
    auto status = napi_create_string_utf16(env, copiedString.data(), copiedString.size(), &result);
    RuntimeAssert(status == napi_ok, "napi_create_string_utf16 failed(%d)", status);
    return result;
}

static void ExternalStringFinalizer(void *data, void* hint) {
    // Dispose stable pointer when ArkTS string is destroyed.
    if (hint != nullptr) {
        kotlin::CalledFromNativeGuard guard(true);
        ObjHeader* slot_ = nullptr;
        ObjHeader* obj = DerefStablePointer(hint, &slot_);
        if (obj != nullptr) {
            // CRT_UnPin reaches into CRT runtime state which is uninitialized under CMS GC;
            // wrap with checkUseCRT so the non-CRT path is a no-op.
            checkUseCRT<CheckMode::Slow>([&] {
                CRT_UnPin(reinterpret_cast<const void*>(obj));
            });
        }
        DisposeStablePointer(hint);
    }
}

/**
 * Cannot run with kNative thread state.
 */
napi_value CreateExternalStringUtf16(napi_env env, KConstRef thiz) {
    // Check if the configuration enabled, and if the API is available.
    if (!Kotlin_ArkTSConfig_getKotlinToArkEnabled()
            || !Kotlin_ArkTS_isCreateExternalStringApiAvailable()) {
        return nullptr;
    }

    auto strHeader = StringHeader::of(thiz);
    auto strLength = strHeader->size() / sizeof(char16_t);

    if (strLength < static_cast<size_t>(Kotlin_ArkTSConfig_getMinLengthForKotlinString())) {
        return nullptr;
    }

    kotlin::AssertThreadState(kotlin::ThreadState::kRunnable);
    // Create a stable pointer to prevent Kotlin GC from reclaiming the string during ArkTS usage.
    void *stablePtr = CreateStablePointer(const_cast<ObjHeader*>(thiz));
    napi_value result = nullptr;
    napi_status status = napi_ok;
    checkUseCRT<CheckMode::Slow>([&] {
        CRT_Pin(reinterpret_cast<const void*>(thiz));
    });
    {
        kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative, true);
        status = g_arkApis.createExternalUtf16String(
            env,
            reinterpret_cast<const char16_t*>(strHeader->data()),
            strLength,
            ExternalStringFinalizer,
            stablePtr,
            &result);
    }
    if (status != napi_ok) {
        checkUseCRT<CheckMode::Slow>([&] {
            CRT_UnPin(reinterpret_cast<const void*>(thiz));
        });
        DisposeStablePointer(stablePtr);
        RuntimeLogWarning({ kotlin::logging::Tag::kRT },
                          "[String0Copy] napi_create_external_string_utf16 failed, status = %d",
                          status);
        return nullptr;
    }

    RuntimeLogDebug({ kotlin::logging::Tag::kRT },
                    "[String0Copy] share Kotlin string to ArkTS, length = %zu", strLength);
    return result;
}

#endif // KONAN_OHOS
