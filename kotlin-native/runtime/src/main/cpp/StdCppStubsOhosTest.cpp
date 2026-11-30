/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include <cstddef>
#include <system_error>

#include "gtest/gtest.h"

#if KONAN_LINUX || KONAN_WINDOWS || KONAN_OHOS

extern "C" char* Konan_cxa_demangle(
        const char* mangledName, char* outputBuffer, std::size_t* length, int* status);

TEST(StdCppStubsTest, Konan_cxa_demangle_RejectsInvalidMangledName) {
    int status = 0;
    char* result = Konan_cxa_demangle("not_a_valid_mangled_name", nullptr, nullptr, &status);
    EXPECT_EQ(nullptr, result);
    EXPECT_EQ(-2, status);
}

#if KONAN_OHOS
const std::error_category& legacySystemCategory() noexcept __asm("_ZSt15system_categoryv");

TEST(StdCppStubsTest, LegacySystemCategorySymbolReturnsSystemCategory) {
    EXPECT_EQ(&std::system_category(), &legacySystemCategory());
}
#endif

#else

TEST(StdCppStubsTest, InactiveOnThisTarget) {
    SUCCEED();
}

#endif
