/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "gtest/gtest.h"

#if KONAN_OHOS

#include <memory>
#include <stdexcept>

#include "ArkTSMMAPI.h"
#include "ArkTSStringRef.h"
#include "TestSupport.hpp"

extern "C" void Kotlin_ArkTS_initStringRef();
extern "C" bool Kotlin_ArkTS_isGetBufferStringApiAvailable();
extern "C" bool Kotlin_ArkTS_isCreateExternalStringApiAvailable();

TEST(ArkTSStringRefTest, ApiProbeSymbolsAreExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTS_initStringRef));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTS_isGetBufferStringApiAvailable));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTS_isCreateExternalStringApiAvailable));
}

// Runs without napi_env: init only resolves dlsym / API level; availability may be false on kexe.
TEST(ArkTSStringRefTest, InitThenApiAvailabilityIsCallable) {
    Kotlin_ArkTS_initStringRef();
    (void)Kotlin_ArkTS_isGetBufferStringApiAvailable();
    (void)Kotlin_ArkTS_isCreateExternalStringApiAvailable();
    SUCCEED();
}

TEST(ArkTSStringRefTest, CreateForTestBypassesNapi) {
    ArkTSStringRef* ref = ArkTSStringRef::createForTest(u"zero");
    EXPECT_EQ(4u, ref->getLength());
    EXPECT_EQ(u'z', ref->getChar(0));
    EXPECT_FALSE(ref->getHashCode().has_value());
    ref->setHashCode(12);
    ASSERT_TRUE(ref->getHashCode().has_value());
    EXPECT_EQ(12, *ref->getHashCode());
    char16_t buffer[4];
    ref->copyTo(buffer, sizeof(buffer));
    EXPECT_EQ(u'e', buffer[1]);
    Kotlin_ArkTS_releaseAssociatedObject(ref);
}

TEST(ArkTSStringRefTest, ToStringChecked_InvalidUtf16Throws) {
    RunInNewThreadAndClearHeapForTests([] {
        std::unique_ptr<ArkTSStringRef> ref(ArkTSStringRef::createForTest(std::u16string(1, 0xD800)));
        EXPECT_THROW((void)ref->to_string<KStringConversionMode::CHECKED>(), std::runtime_error);
        EXPECT_EQ("\xef\xbf\xbd", ref->to_string<KStringConversionMode::REPLACE_INVALID>());
    });
}

TEST(ArkTSStringRefTest, ToStringReplaceInvalid_SurrogatePair) {
    ArkTSStringRef* ref = ArkTSStringRef::createForTest(u"\xD83D\xDE00");
    auto utf8 = ref->to_string<KStringConversionMode::REPLACE_INVALID>();
    EXPECT_FALSE(utf8.empty());
    Kotlin_ArkTS_releaseAssociatedObject(ref);
}

#else

TEST(ArkTSStringRefTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#endif
