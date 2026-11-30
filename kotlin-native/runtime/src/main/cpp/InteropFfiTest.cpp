/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "KString.h"
#include "Memory.h"
#include "Types.h"
#include "TestSupport.hpp"

#include "gtest/gtest.h"

using namespace kotlin;

extern "C" OBJ_GETTER(Kotlin_Interop_pinnable, KRef any);
extern "C" KBoolean Kotlin_String_equals(KConstRef thiz, KConstRef other);

TEST(InteropFfiTest, Pinnable_ConvertsPlainStringToUtf16) {
    RunInNewThreadAndClearHeapForTests([] {
        const char* ascii = "interop";
        auto permanent = CreatePermanentStringFromCString(ascii);
        ObjHolder holder;
        Kotlin_Interop_pinnable(permanent, holder.slot());
        EXPECT_NE(nullptr, holder.obj());
        EXPECT_TRUE(Kotlin_String_equals(permanent, holder.obj()));
        FreePermanentStringForTests(permanent);
    });
}

TEST(InteropFfiTest, Pinnable_NonStringPassesThrough) {
    RunInNewThreadAndClearHeapForTests([] {
        ObjHolder intArray;
        AllocArrayInstance(theIntArrayTypeInfo, 1, intArray.slot());
        ObjHolder out;
        Kotlin_Interop_pinnable(intArray.obj(), out.slot());
        EXPECT_EQ(intArray.obj(), out.obj());
    });
}

extern "C" OBJ_GETTER(AllocArrayInstance, const TypeInfo* type_info, int32_t elements);

TEST(InteropFfiTest, Pinnable_NullStaysNull) {
    RunInNewThreadAndClearHeapForTests([] {
        ObjHolder holder;
        Kotlin_Interop_pinnable(nullptr, holder.slot());
        EXPECT_EQ(nullptr, holder.obj());
    });
}