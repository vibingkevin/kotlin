/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

#pragma once

#include <cstddef>
#include <napi/native_api.h>

napi_env fake_napi_env();
void fake_napi_reset();
void fake_napi_inject_next_status(napi_status status);
void fake_napi_inject_status_after(std::size_t successfulCalls, napi_status status);
napi_value fake_napi_make_utf16_string(napi_env env, const char16_t* data, std::size_t lengthInChars);
void* fake_napi_resolve_optional_api(const char* name);
std::size_t fake_napi_optional_lookups();
std::size_t fake_napi_scopes_opened();
std::size_t fake_napi_scopes_closed();
std::size_t fake_napi_live_references();
bool fake_napi_finalize_external_string();
