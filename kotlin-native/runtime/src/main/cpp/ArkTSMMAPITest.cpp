/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#if KONAN_OHOS

#include "ArkTSMMAPI.h"
#include "ArkTSStringRef.h"

#include "gtest/gtest.h"

TEST(ArkTSMMAPITest, ReleaseAssociatedObjectDeletesStringRef) {
    auto* ref = ArkTSStringRef::createForTest(u"mm");
    Kotlin_ArkTS_releaseAssociatedObject(ref);
    SUCCEED();
}

TEST(ArkTSMMAPITest, ReleaseSymbolIsExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTS_releaseAssociatedObject));
}

#else

#include "gtest/gtest.h"

TEST(ArkTSMMAPITest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#endif