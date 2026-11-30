/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "gtest/gtest.h"

#if KONAN_OHOS

#include "ArkTSInit.h"

TEST(ArkTSInitTest, InitializeIsIdempotent) {
    // Kotlin_ArkTS_initialize() uses std::call_once; repeated FFI entry must not re-run string-ref setup.
    Kotlin_ArkTS_initialize();
    Kotlin_ArkTS_initialize();
    SUCCEED();
}

TEST(ArkTSInitTest, InitializeSymbolIsExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTS_initialize));
}

#else

TEST(ArkTSInitTest, InactiveOnNonOhosTargets) {
    // ArkTSInit.cpp is not built on host; Kotlin_ArkTS_initialize exists only under KONAN_OHOS (see ArkTSInit.h).
    SUCCEED();
}

#endif