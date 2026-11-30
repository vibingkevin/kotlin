/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#if KONAN_OHOS

#include <memory>
#include <stdexcept>

#include "ArkTSMMAPI.h"
#include "ArkTSStringRef.h"
#include "KString.h"
#include "KStringProxyOHOS.h"

#include "gtest/gtest.h"

#include "Memory.h"
#include "TestSupport.hpp"

using kotlin::RunInNewThreadAndClearHeapForTests;

extern "C" KBoolean Kotlin_String_equals(KConstRef thiz, KConstRef other);
extern "C" KInt Kotlin_String_compareTo(KConstRef thiz, KConstRef other);
extern "C" KInt Kotlin_String_getStringLength(KConstRef thiz);
extern "C" KInt Kotlin_String_hashCode(KRef thiz);
extern "C" KConstNativePtr Kotlin_Arrays_getStringAddressOfElement(KConstRef thiz, KInt index);
extern "C" KInt Kotlin_String_indexOfChar(KConstRef thiz, KChar ch, KInt fromIndex);
extern "C" KInt Kotlin_String_lastIndexOfChar(KConstRef thiz, KChar ch, KInt fromIndex);
extern "C" KChar Kotlin_String_get(KConstRef thiz, KInt index);
extern "C" KInt Kotlin_String_indexOfString(KConstRef thiz, KConstRef other, KInt fromIndex);
extern "C" KBoolean Kotlin_String_unsafeRangeEquals(KConstRef thiz, KInt thizOffset, KConstRef other, KInt otherOffset, KInt length);
extern "C" OBJ_GETTER(Kotlin_String_plusImpl, KConstRef thiz, KConstRef other);
extern "C" OBJ_GETTER(Kotlin_String_subSequence, KConstRef thiz, KInt startIndex, KInt endIndex);
extern "C" OBJ_GETTER(Kotlin_String_replace, KConstRef thiz, KChar oldChar, KChar newChar);
extern "C" char* CreateCStringFromString(KConstRef kref);
extern "C" void DisposeCString(char* cstring);
extern "C" OBJ_GETTER(Kotlin_String_unsafeStringToUtf8, KConstRef thiz, KInt start, KInt size);
extern "C" OBJ_GETTER(Kotlin_String_unsafeStringToUtf8OrThrow, KConstRef thiz, KInt start, KInt size);
extern "C" OBJ_GETTER(Kotlin_String_toCharArray, KConstRef string, KRef destination, KInt destinationOffset, KInt start, KInt size);
extern "C" OBJ_GETTER(AllocArrayInstance, const TypeInfo* type_info, int32_t elements);
extern "C" OBJ_GETTER(ConvertStringToUtf16, KRef string);

namespace {

struct PermanentCString {
    KRef ref;
    explicit PermanentCString(const char* utf8) : ref(CreatePermanentStringFromCString(utf8)) {}
    ~PermanentCString() { FreePermanentStringForTests(ref); }
};

class ProxyString {
public:
    explicit ProxyString(std::u16string content)
        : ref_(ArkTSStringRef::createForTest(std::move(content))) {
        hmm::Kotlin_ArkTS_CreateStringByProxy(ref_.get(), holder_.slot());
    }

    ~ProxyString() { get()->SetAssociatedObject(nullptr); }

    KRef get() const { return const_cast<KRef>(holder_.obj()); }
    ArkTSStringRef* ref() const { return ref_.get(); }

private:
    std::unique_ptr<ArkTSStringRef> ref_;
    ObjHolder holder_;
};

} // namespace

TEST(KStringProxyOhosBehaviorTest, ProxyEqualsAndCompare) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p1(u"proxy");
        ProxyString p2(u"proxy");
        ProxyString p3(u"other");
        PermanentCString plain("proxy");

        EXPECT_TRUE(hmm::IsKStringProxy(p1.get()));
        EXPECT_FALSE(hmm::IsKStringProxy(plain.ref));

        EXPECT_TRUE(Kotlin_String_equals(p1.get(), p2.get()));
        EXPECT_FALSE(Kotlin_String_equals(p1.get(), p3.get()));
        EXPECT_TRUE(Kotlin_String_equals(p1.get(), plain.ref));
        EXPECT_TRUE(Kotlin_String_equals(plain.ref, p1.get()));

        EXPECT_EQ(0, Kotlin_String_compareTo(p1.get(), p2.get()));
        EXPECT_EQ(Kotlin_String_compareTo(p1.get(), p3.get()), -Kotlin_String_compareTo(p3.get(), p1.get()));
    });
}

TEST(KStringProxyOhosBehaviorTest, ProxyHashLengthIndexGet) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"abca");
        EXPECT_EQ(4, Kotlin_String_getStringLength(p.get()));
        const KInt hash1 = Kotlin_String_hashCode(p.get());
        const KInt hash2 = Kotlin_String_hashCode(p.get());
        EXPECT_EQ(hash1, hash2);
        EXPECT_EQ(0, Kotlin_String_indexOfChar(p.get(), u'a', 0));
        EXPECT_EQ(3, Kotlin_String_lastIndexOfChar(p.get(), u'a', 4));
        EXPECT_EQ(u'b', Kotlin_String_get(p.get(), 1));
        ProxyString needle(u"bc");
        EXPECT_EQ(1, Kotlin_String_indexOfString(p.get(), needle.get(), 0));
    });
}

TEST(KStringProxyOhosBehaviorTest, ProxyUnsafeRangeEquals) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString left(u"abcdef");
        ProxyString right(u"cdefgh");
        EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(left.get(), 2, right.get(), 0, 4));
        EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(left.get(), 0, right.get(), 0, 0));
    });
}

TEST(KStringProxyOhosBehaviorTest, ProxyPlusAndSubSequence) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString a(u"ab");
        ProxyString b(u"cd");
        ObjHolder joined;
        Kotlin_String_plusImpl(a.get(), b.get(), joined.slot());
        EXPECT_EQ(4, Kotlin_String_getStringLength(joined.obj()));
        ObjHolder sub;
        Kotlin_String_subSequence(a.get(), 1, 2, sub.slot());
        EXPECT_EQ(1, Kotlin_String_getStringLength(sub.obj()));
    });
}

TEST(KStringProxyOhosBehaviorTest, ArkTSStringRefTestHooks) {
    RunInNewThreadAndClearHeapForTests([] {
        std::unique_ptr<ArkTSStringRef> ref(ArkTSStringRef::createForTest(u"hook"));
        EXPECT_EQ(4u, ref->getLength());
        EXPECT_EQ(u'h', ref->getChar(0));
        ref->setHashCode(99);
        ASSERT_TRUE(ref->getHashCode().has_value());
        EXPECT_EQ(99, *ref->getHashCode());
        auto utf8 = ref->to_string<KStringConversionMode::UNCHECKED>();
        EXPECT_FALSE(utf8.empty());
    });
}

TEST(KStringProxyOhosBehaviorTest, IndexOfString_MixedProxyAndPlain) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString haystack(u"xxabcyy");
        ProxyString needleProxy(u"abc");
        PermanentCString needlePlain("abc");
        EXPECT_EQ(2, Kotlin_String_indexOfString(haystack.get(), needleProxy.get(), 0));
        EXPECT_EQ(2, Kotlin_String_indexOfString(haystack.get(), needlePlain.ref, 0));
        PermanentCString hayPlain("xxabcyy");
        EXPECT_EQ(2, Kotlin_String_indexOfString(hayPlain.ref, needleProxy.get(), 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(haystack.get(), needleProxy.get(), 3));
    });
}

TEST(KStringProxyOhosBehaviorTest, UnsafeRangeEquals_MixedOperands) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"012345");
        PermanentCString plain("234567");
        EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(proxy.get(), 2, plain.ref, 0, 4));
        EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(plain.ref, 0, proxy.get(), 2, 4));
    });
}

TEST(KStringProxyOhosBehaviorTest, CreateCStringAndUtf8OnProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"napi-free");
        char* cstr = CreateCStringFromString(proxy.get());
        ASSERT_NE(nullptr, cstr);
        EXPECT_STREQ("napi-free", cstr);
        DisposeCString(cstr);
        ObjHolder utf8;
        Kotlin_String_unsafeStringToUtf8(proxy.get(), 0, 4, utf8.slot());
        EXPECT_NE(nullptr, utf8.obj());
    });
}

TEST(KStringProxyOhosBehaviorTest, ProxyPlusMixedWithPlainString) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"xy");
        PermanentCString plain("z");
        ObjHolder joined;
        Kotlin_String_plusImpl(proxy.get(), plain.ref, joined.slot());
        EXPECT_EQ(3, Kotlin_String_getStringLength(joined.obj()));
        ObjHolder joined2;
        Kotlin_String_plusImpl(plain.ref, proxy.get(), joined2.slot());
        EXPECT_EQ(3, Kotlin_String_getStringLength(joined2.obj()));
    });
}

TEST(KStringProxyOhosBehaviorTest, ProxyReplace) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString src(u"aba");
        ObjHolder replaced;
        Kotlin_String_replace(src.get(), u'a', u'x', replaced.slot());
        PermanentCString expected("xbx");
        EXPECT_TRUE(Kotlin_String_equals(replaced.obj(), expected.ref));
        EXPECT_EQ(3, Kotlin_String_getStringLength(replaced.obj()));
    });
}

TEST(KStringProxyOhosBehaviorTest, CompareToMatrix_ProxyPlainAndProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString smaller(u"abc");
        ProxyString larger(u"abd");
        ProxyString same(u"abc");
        PermanentCString plain("abc");
        EXPECT_LT(Kotlin_String_compareTo(smaller.get(), larger.get()), 0);
        EXPECT_GT(Kotlin_String_compareTo(larger.get(), smaller.get()), 0);
        EXPECT_EQ(0, Kotlin_String_compareTo(smaller.get(), same.get()));
        EXPECT_EQ(0, Kotlin_String_compareTo(smaller.get(), plain.ref));
    });
}

TEST(KStringProxyOhosBehaviorTest, IndexOfString_ProxyProxyAndEmptyNeedle) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString haystack(u"foofoo");
        ProxyString needle(u"ofo");
        EXPECT_EQ(2, Kotlin_String_indexOfString(haystack.get(), needle.get(), 0));
        PermanentCString empty("");
        EXPECT_EQ(2, Kotlin_String_indexOfString(haystack.get(), empty.ref, 2));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(haystack.get(), needle.get(), 4));
    });
}

TEST(KStringProxyOhosBehaviorTest, IndexOfChar_OutOfRangeFromIndex) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"ab");
        EXPECT_EQ(-1, Kotlin_String_indexOfChar(p.get(), u'a', 100));
        EXPECT_EQ(-1, Kotlin_String_indexOfChar(p.get(), u'x', 0));
    });
}

TEST(KStringProxyOhosBehaviorTest, LastIndexOfChar_EdgeFromIndex) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"ababa");
        EXPECT_EQ(-1, Kotlin_String_lastIndexOfChar(p.get(), u'z', 10));
        EXPECT_EQ(-1, Kotlin_String_lastIndexOfChar(p.get(), u'a', -1));
        EXPECT_EQ(4, Kotlin_String_lastIndexOfChar(p.get(), u'a', 4));
    });
}

TEST(KStringProxyOhosBehaviorTest, HashCode_UsesRefCacheWhenPreset) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"cached");
        proxy.ref()->setHashCode(424242);
        EXPECT_EQ(424242, Kotlin_String_hashCode(proxy.get()));
    });
}

TEST(KStringProxyOhosBehaviorTest, GetStringAddressOfElement_OnProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"wxy");
        auto addr = Kotlin_Arrays_getStringAddressOfElement(p.get(), 1);
        ASSERT_NE(nullptr, addr);
        EXPECT_EQ(u'x', *reinterpret_cast<const KChar*>(addr));
    });
}

TEST(KStringProxyOhosBehaviorTest, ToCharArray_FromProxyIntoCharArray) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"abcd");
        ObjHolder charArray;
        AllocArrayInstance(theCharArrayTypeInfo, 6, charArray.slot());
        ObjHolder result;
        Kotlin_String_toCharArray(p.get(), charArray.obj(), 1, 1, 2, result.slot());
        EXPECT_EQ(u'b', *CharArrayAddressOfElementAt(charArray.obj()->array(), 1));
        EXPECT_EQ(u'c', *CharArrayAddressOfElementAt(charArray.obj()->array(), 2));
    });
}

TEST(KStringProxyOhosBehaviorTest, SubSequence_EmptyRangeOnProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"abcd");
        ObjHolder emptySlice;
        Kotlin_String_subSequence(p.get(), 2, 2, emptySlice.slot());
        EXPECT_EQ(0, Kotlin_String_getStringLength(emptySlice.obj()));
        ObjHolder slice;
        Kotlin_String_subSequence(p.get(), 1, 3, slice.slot());
        PermanentCString expected("bc");
        EXPECT_TRUE(Kotlin_String_equals(slice.obj(), expected.ref));
    });
}

TEST(KStringProxyOhosBehaviorTest, UnsafeUtf8OrThrow_OnProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString p(u"utf16");
        ObjHolder bytes;
        Kotlin_String_unsafeStringToUtf8OrThrow(p.get(), 0, 3, bytes.slot());
        EXPECT_NE(nullptr, bytes.obj());
    });
}

TEST(KStringProxyOhosBehaviorTest, UnsafeRangeEquals_ProxyProxy) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString left(u"xyzz");
        ProxyString right(u"ayzz");
        EXPECT_TRUE(Kotlin_String_unsafeRangeEquals(left.get(), 1, right.get(), 1, 3));
        EXPECT_FALSE(Kotlin_String_unsafeRangeEquals(left.get(), 0, right.get(), 0, 1));
    });
}

TEST(KStringProxyOhosBehaviorTest, SearchBoundsWithProxyOnEitherSide) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"ab");
        ProxyString longProxy(u"abc");
        ProxyString missingProxy(u"z");
        PermanentCString plain("ab");
        PermanentCString empty("");
        PermanentCString longPlain("abc");
        PermanentCString missing("z");

        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxy.get(), longProxy.get(), 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxy.get(), proxy.get(), 2));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxy.get(), longPlain.ref, 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxy.get(), plain.ref, 2));
        EXPECT_EQ(2, Kotlin_String_indexOfString(proxy.get(), empty.ref, 3));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxy.get(), missing.ref, 0));

        EXPECT_EQ(-1, Kotlin_String_indexOfString(plain.ref, longProxy.get(), 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(plain.ref, proxy.get(), 2));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(plain.ref, missingProxy.get(), 0));
    });
}

TEST(KStringProxyOhosBehaviorTest, SearchUtf16WithProxyOnEitherSide) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxyHaystack(u"x\u0100y");
        ProxyString proxyNeedle(u"\u0100");
        ProxyString missingProxy(u"\u0101");
        PermanentCString utf16Haystack("x\xc4\x80y");
        PermanentCString utf16Needle("\xc4\x80");
        PermanentCString missingUtf16("\xc4\x81");
        ASSERT_EQ(StringEncoding::kUTF16, StringHeader::of(utf16Haystack.ref)->encoding());
        ASSERT_EQ(StringEncoding::kUTF16, StringHeader::of(utf16Needle.ref)->encoding());

        EXPECT_EQ(1, Kotlin_String_indexOfString(proxyHaystack.get(), utf16Needle.ref, 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(proxyHaystack.get(), missingUtf16.ref, 0));
        EXPECT_EQ(1, Kotlin_String_indexOfString(utf16Haystack.ref, proxyNeedle.get(), 0));
        EXPECT_EQ(-1, Kotlin_String_indexOfString(utf16Haystack.ref, missingProxy.get(), 0));
    });
}

TEST(KStringProxyOhosBehaviorTest, EqualityChecksIdentityAndCachedHash) {
    RunInNewThreadAndClearHeapForTests([] {
        auto leftRef = std::unique_ptr<ArkTSStringRef>(ArkTSStringRef::createForTest(u"same"));
        auto rightRef = std::unique_ptr<ArkTSStringRef>(ArkTSStringRef::createForTest(u"same"));
        ObjHolder left;
        ObjHolder right;
        ObjHolder alias;
        hmm::Kotlin_ArkTS_CreateStringByProxy(leftRef.get(), left.slot());
        hmm::Kotlin_ArkTS_CreateStringByProxy(rightRef.get(), right.slot());
        hmm::Kotlin_ArkTS_CreateStringByProxy(leftRef.get(), alias.slot());
        EXPECT_TRUE(Kotlin_String_equals(left.obj(), alias.obj()));
        alias.obj()->SetAssociatedObject(nullptr);
        leftRef->setHashCode(42);
        EXPECT_TRUE(Kotlin_String_equals(left.obj(), right.obj()));
        rightRef->setHashCode(42);
        EXPECT_TRUE(Kotlin_String_equals(left.obj(), right.obj()));
        rightRef->setHashCode(43);
        EXPECT_FALSE(Kotlin_String_equals(left.obj(), right.obj()));

        PermanentCString plain("same");
        EXPECT_TRUE(Kotlin_String_equals(left.obj(), plain.ref));
        StringHeader::of(plain.ref)->hashCode_ = 42;
        EXPECT_TRUE(Kotlin_String_equals(left.obj(), plain.ref));
        StringHeader::of(plain.ref)->hashCode_ = 43;
        EXPECT_FALSE(Kotlin_String_equals(left.obj(), plain.ref));
        left.obj()->SetAssociatedObject(nullptr);
        right.obj()->SetAssociatedObject(nullptr);
    });
}

TEST(KStringProxyOhosBehaviorTest, ConvertsProxyAndConcatenatesUtf16OnEitherSide) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"p");
        PermanentCString utf16("\xc4\x80");
        PermanentCString prefix("p\xc4\x80");
        PermanentCString suffix("\xc4\x80p");
        ObjHolder result;
        ConvertStringToUtf16(proxy.get(), result.slot());
        ASSERT_EQ(proxy.get(), result.obj());
        EXPECT_EQ(u'p', Kotlin_String_get(result.obj(), 0));

        Kotlin_String_plusImpl(proxy.get(), utf16.ref, result.slot());
        EXPECT_TRUE(Kotlin_String_equals(result.obj(), prefix.ref));
        Kotlin_String_plusImpl(utf16.ref, proxy.get(), result.slot());
        EXPECT_TRUE(Kotlin_String_equals(result.obj(), suffix.ref));
        EXPECT_GT(Kotlin_String_compareTo(utf16.ref, proxy.get()), 0);
    });
}

TEST(KStringProxyOhosBehaviorTest, ZeroHashIsNotCached) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(std::u16string(1, u'\0'));
        EXPECT_EQ(0, Kotlin_String_hashCode(proxy.get()));
        EXPECT_FALSE(proxy.ref()->getHashCode().has_value());
    });
}

TEST(KStringProxyOhosBehaviorTest, RejectsOutOfBoundsCharacterAndSlice) {
    RunInNewThreadAndClearHeapForTests([] {
        ProxyString proxy(u"ab");
        EXPECT_THROW((void)Kotlin_String_get(proxy.get(), 2), std::runtime_error);
        ObjHolder result;
        EXPECT_THROW(Kotlin_String_subSequence(proxy.get(), -1, 1, result.slot()), std::runtime_error);
        EXPECT_THROW(Kotlin_String_subSequence(proxy.get(), 0, 3, result.slot()), std::runtime_error);
        EXPECT_THROW(Kotlin_String_subSequence(proxy.get(), 1, 0, result.slot()), std::runtime_error);
    });
}

#else

#include "gtest/gtest.h"

TEST(KStringProxyOhosBehaviorTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

#endif
