/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "Types.h"

#include "gtest/gtest.h"

#ifndef KONAN_OHOS

TEST(ArkWeakReferenceTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#else

extern "C" KNativePtr Konan_ArkInterop_createWeakReference(KNativePtr envPtr, KNativePtr valuePtr);
extern "C" KNativePtr Konan_ArkInterop_getWeakReferenceValue(KNativePtr envPtr, KNativePtr refPtr);
extern "C" void Konan_ArkInterop_disposeWeakReference(KNativePtr envPtr, KNativePtr refPtr);

TEST(ArkWeakReferenceTest, WeakRefFfiSymbolsAreExported) {
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Konan_ArkInterop_createWeakReference));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Konan_ArkInterop_getWeakReferenceValue));
    EXPECT_NE(nullptr, reinterpret_cast<void*>(&Konan_ArkInterop_disposeWeakReference));
}

TEST(ArkWeakReferenceTest, NullEnvOrValueReturnsNullWithoutNapi) {
    EXPECT_EQ(nullptr, Konan_ArkInterop_createWeakReference(nullptr, nullptr));
    EXPECT_EQ(nullptr, Konan_ArkInterop_createWeakReference(reinterpret_cast<KNativePtr>(1), nullptr));
    EXPECT_EQ(nullptr, Konan_ArkInterop_getWeakReferenceValue(nullptr, reinterpret_cast<KNativePtr>(1)));
    EXPECT_EQ(nullptr, Konan_ArkInterop_getWeakReferenceValue(reinterpret_cast<KNativePtr>(1), nullptr));
}

TEST(ArkWeakReferenceTest, DisposeWeakReferenceAcceptsNull) {
    Konan_ArkInterop_disposeWeakReference(nullptr, nullptr);
    Konan_ArkInterop_disposeWeakReference(reinterpret_cast<KNativePtr>(1), nullptr);
    SUCCEED();
}

#endif