/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

// Fake napi_* for main_test kexe only: Gradle main bitcode excludes `**/*Test.cpp` from runtime.bc.
// Do not rename away from the *Test.cpp suffix.

#if KONAN_OHOS

#include "NapiInterfaceMockTest.hpp"

#include <cstring>
#include <optional>
#include <string>
#include <unordered_map>

namespace {

enum class FakeValueKind {
    kInt32,
    kUint32,
    kInt64,
    kDouble,
    kBool,
    kUtf16String,
};

struct FakeValue {
    FakeValueKind kind;
    int32_t i32 = 0;
    uint32_t u32 = 0;
    int64_t i64 = 0;
    double d = 0.0;
    bool b = false;
    std::u16string utf16;
};

struct FakeNapiState {
    std::unordered_map<uintptr_t, FakeValue> values;
    uintptr_t nextId = 1;
    std::optional<napi_status> injectNext;
    size_t callsUntilFailure = 0;
    std::unordered_map<napi_ref, napi_value> references;
    napi_threadsafe_function_call_js dispatch = nullptr;
    void* dispatchContext = nullptr;
    size_t scopesOpened = 0;
    size_t scopesClosed = 0;
    size_t scopeDepth = 0;
    size_t optionalLookups = 0;
    void (*externalFinalizer)(void*, void*) = nullptr;
    void* externalHint = nullptr;
};

FakeNapiState g_state;

FakeValue* resolve(napi_value value) {
    if (value == nullptr) return nullptr;
    auto it = g_state.values.find(reinterpret_cast<uintptr_t>(value));
    return it == g_state.values.end() ? nullptr : &it->second;
}

napi_value make_handle(FakeValue value) {
    uintptr_t id = g_state.nextId++;
    g_state.values[id] = std::move(value);
    return reinterpret_cast<napi_value>(id);
}

napi_status take_status() {
    if (!g_state.injectNext) return napi_ok;
    if (g_state.callsUntilFailure == 0) {
        auto s = *g_state.injectNext;
        g_state.injectNext.reset();
        return s;
    }
    --g_state.callsUntilFailure;
    return napi_ok;
}

bool env_matches(napi_env env) {
    return env == reinterpret_cast<napi_env>(&g_state);
}

} // namespace

napi_env fake_napi_env() {
    return reinterpret_cast<napi_env>(&g_state);
}

void fake_napi_reset() {
    g_state.values.clear();
    g_state.nextId = 1;
    g_state.injectNext.reset();
    g_state.callsUntilFailure = 0;
    g_state.references.clear();
    g_state.scopesOpened = 0;
    g_state.scopesClosed = 0;
    g_state.scopeDepth = 0;
    g_state.optionalLookups = 0;
}

size_t fake_napi_optional_lookups() { return g_state.optionalLookups; }
size_t fake_napi_scopes_opened() { return g_state.scopesOpened; }
size_t fake_napi_scopes_closed() { return g_state.scopesClosed; }
size_t fake_napi_live_references() { return g_state.references.size(); }

bool fake_napi_finalize_external_string() {
    auto callback = g_state.externalFinalizer;
    auto hint = g_state.externalHint;
    g_state.externalFinalizer = nullptr;
    g_state.externalHint = nullptr;
    if (callback == nullptr) return false;
    callback(nullptr, hint);
    return true;
}

void fake_napi_inject_next_status(napi_status status) {
    g_state.injectNext = status;
    g_state.callsUntilFailure = 0;
}

void fake_napi_inject_status_after(size_t successfulCalls, napi_status status) {
    g_state.injectNext = status;
    g_state.callsUntilFailure = successfulCalls;
}

napi_value fake_napi_make_utf16_string(napi_env env, const char16_t* data, size_t lengthInChars) {
    if (!env_matches(env) || data == nullptr) return nullptr;
    FakeValue v;
    v.kind = FakeValueKind::kUtf16String;
    v.utf16.assign(data, data + lengthInChars);
    return make_handle(std::move(v));
}

#define FAKE_NAPI __attribute__((weak))

extern "C" {

FAKE_NAPI napi_status napi_create_int32(napi_env env, int32_t value, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kInt32;
    v.i32 = value;
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_int32(napi_env env, napi_value value, int32_t* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kInt32) return napi_string_expected;
    *result = v->i32;
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_uint32(napi_env env, uint32_t value, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kUint32;
    v.u32 = value;
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_uint32(napi_env env, napi_value value, uint32_t* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kUint32) return napi_string_expected;
    *result = v->u32;
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_int64(napi_env env, int64_t value, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kInt64;
    v.i64 = value;
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_int64(napi_env env, napi_value value, int64_t* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kInt64) return napi_string_expected;
    *result = v->i64;
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_boolean(napi_env env, bool value, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kBool;
    v.b = value;
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_bool(napi_env env, napi_value value, bool* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kBool) return napi_string_expected;
    *result = v->b;
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_double(napi_env env, double value, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kDouble;
    v.d = value;
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_double(napi_env env, napi_value value, double* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kDouble) return napi_string_expected;
    *result = v->d;
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_string_latin1(napi_env env, const char* str, size_t length, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
  FakeValue v;
    v.kind = FakeValueKind::kUtf16String;
    v.utf16.reserve(length);
    for (size_t i = 0; i < length; ++i) {
        v.utf16.push_back(static_cast<char16_t>(static_cast<unsigned char>(str[i])));
    }
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_string_utf16(napi_env env, const char16_t* str, size_t length, napi_value* result) {
    if (!env_matches(env) || result == nullptr) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    FakeValue v;
    v.kind = FakeValueKind::kUtf16String;
    v.utf16.assign(str, str + length);
    *result = make_handle(std::move(v));
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_value_string_utf16(
        napi_env env, napi_value value, char16_t* buf, size_t bufsize, size_t* result) {
    if (!env_matches(env) || (buf == nullptr && result == nullptr)) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* v = resolve(value);
    if (v == nullptr || v->kind != FakeValueKind::kUtf16String) return napi_string_expected;
    const size_t len = v->utf16.size();
    if (result != nullptr) *result = len;
    if (buf == nullptr || bufsize == 0) {
        return napi_ok;
    }
    const size_t toCopy = (len < bufsize) ? len : bufsize - 1;
    if (toCopy > 0) {
        std::memcpy(buf, v->utf16.data(), toCopy * sizeof(char16_t));
    }
    if (toCopy < bufsize) {
        buf[toCopy] = 0;
    }
    return napi_ok;
}

FAKE_NAPI napi_status napi_create_reference(napi_env env, napi_value value, uint32_t, napi_ref* result) {
    if (!env_matches(env) || !resolve(value) || !result) return napi_invalid_arg;
    *result = reinterpret_cast<napi_ref>(g_state.nextId++);
    g_state.references.emplace(*result, value);
    return napi_ok;
}

FAKE_NAPI napi_status napi_get_reference_value(napi_env env, napi_ref reference, napi_value* result) {
    if (!env_matches(env) || !result) return napi_invalid_arg;
    const auto it = g_state.references.find(reference);
    if (it == g_state.references.end()) return napi_invalid_arg;
    *result = it->second;
    return napi_ok;
}

FAKE_NAPI napi_status napi_delete_reference(napi_env env, napi_ref reference) {
    return env_matches(env) && g_state.references.erase(reference) == 1 ? napi_ok : napi_invalid_arg;
}

FAKE_NAPI napi_status napi_create_string_utf8(napi_env env, const char* text, size_t length, napi_value* result) {
    if (!env_matches(env) || !text || !result) return napi_invalid_arg;
    if (length == NAPI_AUTO_LENGTH) length = std::strlen(text);
    return napi_create_string_latin1(env, text, length, result);
}

FAKE_NAPI napi_status napi_create_threadsafe_function(napi_env env, napi_value, napi_value, napi_value,
        size_t, size_t, void*, napi_finalize, void* context, napi_threadsafe_function_call_js call,
        napi_threadsafe_function* result) {
    if (!env_matches(env) || !call || !result) return napi_invalid_arg;
    g_state.dispatch = call;
    g_state.dispatchContext = context;
    *result = reinterpret_cast<napi_threadsafe_function>(&g_state);
    return napi_ok;
}

FAKE_NAPI napi_status napi_add_env_cleanup_hook(napi_env env, void (*)(void*), void*) {
    return env_matches(env) ? napi_ok : napi_invalid_arg;
}

FAKE_NAPI napi_status napi_unref_threadsafe_function(napi_env env, napi_threadsafe_function function) {
    return env_matches(env) && function == reinterpret_cast<napi_threadsafe_function>(&g_state) ? napi_ok : napi_invalid_arg;
}

FAKE_NAPI napi_status napi_call_threadsafe_function(napi_threadsafe_function function, void* data, napi_threadsafe_function_call_mode) {
    if (function != reinterpret_cast<napi_threadsafe_function>(&g_state) || !g_state.dispatch) return napi_invalid_arg;
    // Inline dispatch keeps tests deterministic. The fake does not model an ArkTS event loop.
    g_state.dispatch(fake_napi_env(), nullptr, g_state.dispatchContext, data);
    return napi_ok;
}

FAKE_NAPI napi_status napi_open_handle_scope(napi_env env, napi_handle_scope* result) {
    if (!env_matches(env) || !result) return napi_invalid_arg;
    *result = reinterpret_cast<napi_handle_scope>(&g_state);
    return napi_ok;
}

FAKE_NAPI napi_status napi_close_handle_scope(napi_env env, napi_handle_scope scope) {
    return env_matches(env) && scope == reinterpret_cast<napi_handle_scope>(&g_state) ? napi_ok : napi_invalid_arg;
}

} // extern "C"

namespace {

napi_status openCriticalScope(napi_env env, void** scope) {
    if (!env_matches(env) || !scope) return napi_invalid_arg;
    ++g_state.scopesOpened;
    ++g_state.scopeDepth;
    *scope = &g_state;
    return napi_ok;
}

napi_status closeCriticalScope(napi_env env, void* scope) {
    if (!env_matches(env) || scope != &g_state || g_state.scopeDepth == 0) return napi_invalid_arg;
    ++g_state.scopesClosed;
    --g_state.scopeDepth;
    return napi_ok;
}

napi_status getCriticalUtf16(napi_env env, napi_value value, const char16_t** content, size_t* length) {
    if (!env_matches(env) || !content || !length || g_state.scopeDepth == 0) return napi_invalid_arg;
    auto status = take_status();
    if (status != napi_ok) return status;
    auto* stored = resolve(value);
    if (!stored || stored->kind != FakeValueKind::kUtf16String) return napi_string_expected;
    *content = stored->utf16.data();
    *length = stored->utf16.size();
    return napi_ok;
}

napi_status createExternalUtf16(napi_env env, const char16_t* content, size_t length,
        void (*finalizer)(void*, void*), void* hint, napi_value* result) {
    auto status = napi_create_string_utf16(env, content, length, result);
    if (status == napi_ok) {
        g_state.externalFinalizer = finalizer;
        g_state.externalHint = hint;
    }
    return status;
}

} // namespace

void* fake_napi_resolve_optional_api(const char* name) {
    ++g_state.optionalLookups;
    if (std::strcmp(name, "napi_create_external_string_utf16") == 0) {
        return reinterpret_cast<void*>(&createExternalUtf16);
    }
    if (std::strcmp(name, "napi_open_critical_scope") == 0) {
        return reinterpret_cast<void*>(&openCriticalScope);
    }
    if (std::strcmp(name, "napi_close_critical_scope") == 0) {
        return reinterpret_cast<void*>(&closeCriticalScope);
    }
    if (std::strcmp(name, "napi_get_buffer_string_utf16_in_critical_scope") == 0) {
        return reinterpret_cast<void*>(&getCriticalUtf16);
    }
    return nullptr;
}

#endif // KONAN_OHOS
