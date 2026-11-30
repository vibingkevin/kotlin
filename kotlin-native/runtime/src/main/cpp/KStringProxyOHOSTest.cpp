/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "gtest/gtest.h"

// String proxy: KStringProxyOHOS.cpp / ArkTSStringRef.cpp (KONAN_OHOS only).
// Integration: native/native.tests/testData/gc/crt/crt_runtime_proxy_*.kt

#ifndef KONAN_OHOS

TEST(KStringProxyOHOSTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#else

TEST(KStringProxyOHOSTest, CompilesOnOhosTargets) {
    SUCCEED();
}

#endif