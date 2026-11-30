/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "CompilerConstants.hpp"

#include "gtest/gtest.h"

#if KONAN_OHOS

extern "C" int32_t Kotlin_printToOhosHiLog;

TEST(CompilerConstantsOhosTest, PrintToOhosHiLogFollowsCompilerFlag) {
    const auto saved = Kotlin_printToOhosHiLog;
    Kotlin_printToOhosHiLog = 0;
    EXPECT_FALSE(kotlin::compiler::printToOhosHiLog());
    Kotlin_printToOhosHiLog = 1;
    EXPECT_TRUE(kotlin::compiler::printToOhosHiLog());
    Kotlin_printToOhosHiLog = saved;
}

#else

TEST(CompilerConstantsOhosTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#endif
