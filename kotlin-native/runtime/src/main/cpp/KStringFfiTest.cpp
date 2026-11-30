/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "KString.h"
#include "KStringExtract.h"

#include "gtest/gtest.h"

#include "Memory.h"
#include "Natives.h"
#include "TestSupport.hpp"

using namespace kotlin;

extern "C" KBoolean Kotlin_String_equals(KConstRef thiz, KConstRef other);
extern "C" KInt Kotlin_String_compareTo(KConstRef thiz, KConstRef other);
extern "C" KInt Kotlin_String_getStringLength(KConstRef thiz);
extern "C" KInt Kotlin_String_hashCode(KRef thiz);
extern "C" KInt Kotlin_String_indexOfChar(KConstRef thiz, KChar ch, KInt fromIndex);
extern "C" KInt Kotlin_String_lastIndexOfChar(KConstRef thiz, KChar ch, KInt fromIndex);
extern "C" KChar Kotlin_String_get(KConstRef thiz, KInt index);
extern "C" KInt Kotlin_String_indexOfString(KConstRef thiz, KConstRef other, KInt fromIndex);
extern "C" KBoolean Kotlin_String_unsafeRangeEquals(KConstRef thiz, KInt thizOffset, KConstRef other, KInt otherOffset, KInt length);
extern "C" OBJ_GETTER(CreateStringFromUtf16, const KChar* utf16, uint32_t length);
extern "C" OBJ_GETTER(ConvertStringToUtf16, KRef kstringPtr);
extern "C" OBJ_GETTER(Kotlin_String_plusImpl, KConstRef thiz, KConstRef other);
extern "C" OBJ_GETTER(Kotlin_String_subSequence, KConstRef thiz, KInt startIndex, KInt endIndex);
extern "C" OBJ_GETTER(Kotlin_String_replace, KConstRef thiz, KChar oldChar, KChar newChar);
extern "C" KConstNativePtr Kotlin_Arrays_getStringAddressOfElement(KConstRef thiz, KInt index);

namespace {

struct PermanentString {
    KRef ref;
    explicit PermanentString(const char* utf8) : ref(CreatePermanentStringFromCString(utf8)) {}
    ~PermanentString() { FreePermanentStringForTests(ref); }
};

} // namespace

TEST(KStringFfiTest, EqualsAndCompare_NonProxyPermanentStrings) {
    PermanentString a("kotlin");
    PermanentString b("kotlin");
    PermanentString c("native");
    EXPECT_TRUE(Kotlin_String_equals(a.ref, a.ref));
    EXPECT_TRUE(Kotlin_String_equals(a.ref, b.ref));
    EXPECT_FALSE(Kotlin_String_equals(a.ref, c.ref));
    EXPECT_EQ(0, Kotlin_String_compareTo(a.ref, b.ref));
    EXPECT_LT(Kotlin_String_compareTo(a.ref, c.ref), 0);
    EXPECT_GT(Kotlin_String_compareTo(c.ref, a.ref), 0);
}

TEST(KStringFfiTest, Equals_RejectsNullAndNonString) {
    PermanentString s("x");
    EXPECT_FALSE(Kotlin_String_equals(s.ref, nullptr));
}

TEST(KStringFfiTest, HashCodeAndLength_NonProxy) {
    PermanentString s("ohos");
    EXPECT_EQ(4, Kotlin_String_getStringLength(s.ref));
    const KInt h1 = Kotlin_String_hashCode(s.ref);
    const KInt h2 = Kotlin_String_hashCode(s.ref);
    EXPECT_EQ(h1, h2);
    EXPECT_NE(0, h1);
}

TEST(KStringFfiTest, GetStringAddressOfElement_NonProxy) {
    PermanentString s("za");
    auto ptr = Kotlin_Arrays_getStringAddressOfElement(s.ref, 1);
    EXPECT_EQ(u'a', *reinterpret_cast<const KChar*>(ptr));
}

TEST(KStringFfiTest, IndexAndGet_NonProxy) {
    PermanentString s("abca");
    EXPECT_EQ(0, Kotlin_String_indexOfChar(s.ref, u'a', 0));
    EXPECT_EQ(3, Kotlin_String_indexOfChar(s.ref, u'a', 1));
    EXPECT_EQ(-1, Kotlin_String_indexOfChar(s.ref, u'z', 0));
    EXPECT_EQ(3, Kotlin_String_lastIndexOfChar(s.ref, u'a', 10));
    EXPECT_EQ(u'b', Kotlin_String_get(s.ref, 1));
    PermanentString needle("bc");
    EXPECT_EQ(1, Kotlin_String_indexOfString(s.ref, needle.ref, 0));
}

TEST(KStringFfiTest, UnsafeRangeEquals_NonProxy) {
    PermanentString left("abcdef");
    PermanentString right("cdefgh");
    EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(left.ref, 2, right.ref, 0, 4));
    EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(left.ref, 0, right.ref, 0, 0));
    EXPECT_FALSE(Kotlin_String_unsafeRangeEquals(left.ref, 0, right.ref, 0, 1));
}

TEST(KStringFfiTest, PlusSubSequenceAndReplace_NonProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        PermanentString left("ab");
        PermanentString right("cd");
        ObjHolder joined;
        Kotlin_String_plusImpl(left.ref, right.ref, joined.slot());
        EXPECT_EQ(4, Kotlin_String_getStringLength(joined.obj()));
        ObjHolder sub;
        Kotlin_String_subSequence(joined.obj(), 1, 3, sub.slot());
        PermanentString expectedBc("bc");
        EXPECT_TRUE(Kotlin_String_equals(sub.obj(), expectedBc.ref));
        ObjHolder replaced;
        Kotlin_String_replace(sub.obj(), u'b', u'z', replaced.slot());
        PermanentString expectedZc("zc");
        EXPECT_TRUE(Kotlin_String_equals(replaced.obj(), expectedZc.ref));
    });
}

TEST(KStringFfiTest, ConvertStringToUtf16_KeepsAlreadyUtf16) {
    RunInNewThreadAndClearHeapForTests([] {
        const KChar data[] = {u'u', u't', u'f', u'1', u'6'};
        ObjHolder holder;
        CreateStringFromUtf16(data, 5, holder.slot());
        KRef input = holder.obj();
        ObjHolder out;
        ConvertStringToUtf16(input, out.slot());
        EXPECT_EQ(input, out.obj());
    });
}

TEST(KStringFfiTest, Equals_UsesCachedHashShortCircuit) {
    PermanentString a("same");
    PermanentString b("same");
    StringHeader::of(a.ref)->hashCode_ = 100;
    StringHeader::of(b.ref)->hashCode_ = 200;
    EXPECT_FALSE(Kotlin_String_equals(a.ref, b.ref));
}

TEST(KStringFfiTest, HashCode_ZeroFlagShortCircuit) {
    PermanentString s("z");
    auto* header = StringHeader::of(s.ref);
    header->flags_ |= StringHeader::HASHCODE_IS_ZERO;
    EXPECT_EQ(0, Kotlin_String_hashCode(s.ref));
    EXPECT_EQ(0, *hmm::string::Kotlin_String_cachedHashCode(s.ref));
}

TEST(KStringFfiTest, EqualsAndCompare_CrossLatin1AndUtf16Content) {
    RunInNewThreadAndClearHeapForTests([] {
        const KChar utf16[] = {u'c', u'a', u'f', 0xE9};
        ObjHolder utf16Holder;
        CreateStringFromUtf16(utf16, 4, utf16Holder.slot());
        PermanentString latin("café");
        EXPECT_TRUE(Kotlin_String_equals(latin.ref, utf16Holder.obj()));
        EXPECT_EQ(0, Kotlin_String_compareTo(latin.ref, utf16Holder.obj()));
    });
}

#if KONAN_OHOS
TEST(KStringFfiTest, ConvertStringToUtf16_AllocatesFromLatin1Permanent) {
    RunInNewThreadAndClearHeapForTests([] {
        PermanentString latin("hello");
        EXPECT_EQ(StringEncoding::kLatin1, StringHeader::of(latin.ref)->encoding());
        ObjHolder converted;
        ConvertStringToUtf16(latin.ref, converted.slot());
        EXPECT_NE(nullptr, converted.obj());
        EXPECT_TRUE(Kotlin_String_equals(latin.ref, converted.obj()));
    });
}
#endif