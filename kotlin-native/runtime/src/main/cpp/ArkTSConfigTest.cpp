/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "ArkTSConfig.h"

#include "gtest/gtest.h"

namespace {

constexpr KInt kDefaultMinStringLength = 100;
constexpr KInt kDefaultNapiRefCleanupBatchSize = 500;
constexpr KInt kDefaultNapiRefCleanupIntervalSec = 7;

void restoreArkTsConfigDefaults() {
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(false);
    Kotlin_ArkTSConfig_setKotlinToArkEnabled(false);
    Kotlin_ArkTSConfig_setMinLengthForArkString(kDefaultMinStringLength);
    Kotlin_ArkTSConfig_setMinLengthForKotlinString(kDefaultMinStringLength);
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(kDefaultNapiRefCleanupBatchSize);
    Kotlin_ArkTSConfig_setNapiRefCleanupIntervalSec(kDefaultNapiRefCleanupIntervalSec);
}

} // namespace

#if KONAN_OHOS

TEST(ArkTSConfigTest, DefaultValues) {
    restoreArkTsConfigDefaults();
    EXPECT_FALSE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
    EXPECT_FALSE(Kotlin_ArkTSConfig_getKotlinToArkEnabled());
    EXPECT_EQ(kDefaultMinStringLength, Kotlin_ArkTSConfig_getMinLengthForArkString());
    EXPECT_EQ(kDefaultMinStringLength, Kotlin_ArkTSConfig_getMinLengthForKotlinString());
    EXPECT_EQ(kDefaultNapiRefCleanupBatchSize, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    EXPECT_EQ(kDefaultNapiRefCleanupIntervalSec, Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec());
}

TEST(ArkTSConfigTest, RoundTripBooleanFlags) {
    restoreArkTsConfigDefaults();
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setKotlinToArkEnabled(true);
    EXPECT_TRUE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
    EXPECT_TRUE(Kotlin_ArkTSConfig_getKotlinToArkEnabled());
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(false);
    EXPECT_FALSE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
}

TEST(ArkTSConfigTest, RoundTripThresholds) {
    restoreArkTsConfigDefaults();
    Kotlin_ArkTSConfig_setMinLengthForArkString(42);
    Kotlin_ArkTSConfig_setMinLengthForKotlinString(7);
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(128);
    Kotlin_ArkTSConfig_setNapiRefCleanupIntervalSec(3);
    EXPECT_EQ(42, Kotlin_ArkTSConfig_getMinLengthForArkString());
    EXPECT_EQ(7, Kotlin_ArkTSConfig_getMinLengthForKotlinString());
    EXPECT_EQ(128, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    EXPECT_EQ(3, Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec());
    restoreArkTsConfigDefaults();
}

TEST(ArkTSConfigTest, ThresholdsAcceptZeroAndLargeValues) {
    restoreArkTsConfigDefaults();
    Kotlin_ArkTSConfig_setMinLengthForArkString(0);
    Kotlin_ArkTSConfig_setMinLengthForKotlinString(0);
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(1);
    Kotlin_ArkTSConfig_setNapiRefCleanupIntervalSec(0);
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getMinLengthForArkString());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getMinLengthForKotlinString());
    EXPECT_EQ(1, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec());
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(10000);
    EXPECT_EQ(10000, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    restoreArkTsConfigDefaults();
}

TEST(ArkTSConfigTest, FieldsAreIndependent) {
    restoreArkTsConfigDefaults();
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setMinLengthForKotlinString(17);
    EXPECT_TRUE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
    EXPECT_FALSE(Kotlin_ArkTSConfig_getKotlinToArkEnabled());
    EXPECT_EQ(kDefaultMinStringLength, Kotlin_ArkTSConfig_getMinLengthForArkString());
    EXPECT_EQ(17, Kotlin_ArkTSConfig_getMinLengthForKotlinString());
    restoreArkTsConfigDefaults();
}

TEST(ArkTSConfigTest, FfiSymbolsAreExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_getArkToKotlinEnabled));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_setMinLengthForArkString));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec));
}

#else

TEST(ArkTSConfigTest, InactiveOnNonOhosTargets) {
    EXPECT_FALSE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
    EXPECT_FALSE(Kotlin_ArkTSConfig_getKotlinToArkEnabled());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getMinLengthForArkString());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getMinLengthForKotlinString());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec());
    // Setters are no-ops off OHOS; must not affect observable getters.
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setMinLengthForArkString(99);
    EXPECT_FALSE(Kotlin_ArkTSConfig_getArkToKotlinEnabled());
    EXPECT_EQ(0, Kotlin_ArkTSConfig_getMinLengthForArkString());
}

TEST(ArkTSConfigTest, FfiSymbolsAreExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_getArkToKotlinEnabled));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_setMinLengthForArkString));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec));
}

#endif