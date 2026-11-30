/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0.
 */

#ifndef RUNTIME_ARKTSNAPIREFCLEANER_H
#define RUNTIME_ARKTSNAPIREFCLEANER_H

#ifdef KONAN_OHOS

#include <functional>

#include <napi/native_api.h>

bool IsArkTSMainThread();

// Runs a task immediately on the main ArkTS thread, or dispatches it through
// the TSFN owned by the main thread's EnvContext.
bool SubmitTaskToArkTSMainThread(std::function<void()> callback);

// Must be called on the ArkTS thread that owns env.
bool RegisterNapiRefCleaner(napi_env env);

// May be called from any thread. Deletion is dispatched to env's ArkTS thread.
void EnqueueNapiRefDelete(napi_env env, napi_ref ref);

#endif // KONAN_OHOS

#endif // RUNTIME_ARKTSNAPIREFCLEANER_H
