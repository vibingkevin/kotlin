/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "KStringExtract.h"

#include "KString.h"

#include "gtest/gtest.h"

using namespace kotlin;

namespace {

KRef permanentAscii(const char* utf8) {
    return CreatePermanentStringFromCString(utf8);
}

} // namespace

TEST(KStringExtractTest, CachedHashCode_EmptyStringIsZero) {
    auto s = permanentAscii("");
    auto hash = hmm::string::Kotlin_String_cachedHashCode(s);
    ASSERT_TRUE(hash.has_value());
    EXPECT_EQ(0, *hash);
    FreePermanentStringForTests(s);
}

TEST(KStringExtractTest, CachedHashCode_UsesStoredHashWhenPresent) {
    auto s = permanentAscii("x");
    auto* header = StringHeader::of(s);
    header->hashCode_ = 424242;
    auto hash = hmm::string::Kotlin_String_cachedHashCode(s);
    ASSERT_TRUE(hash.has_value());
    EXPECT_EQ(424242, *hash);
    FreePermanentStringForTests(s);
}

TEST(KStringExtractTest, CachedHashCode_HashCodeIsZeroFlag) {
    auto s = permanentAscii("y");
    auto* header = StringHeader::of(s);
    header->flags_ |= StringHeader::HASHCODE_IS_ZERO;
    auto hash = hmm::string::Kotlin_String_cachedHashCode(s);
    ASSERT_TRUE(hash.has_value());
    EXPECT_EQ(0, *hash);
    FreePermanentStringForTests(s);
}

TEST(KStringExtractTest, CachedHashCode_MissingWhenNotComputed) {
    auto s = permanentAscii("uncached");
    EXPECT_FALSE(hmm::string::Kotlin_String_cachedHashCode(s).has_value());
    FreePermanentStringForTests(s);
}

TEST(KStringExtractTest, ToStringImpl_Utf16Unchecked) {
    const KChar data[] = {u'h', u'i', 0xD83D, 0xDE00};
    auto utf8 = hmm::string::to_string_impl<KStringConversionMode::UNCHECKED>(data, data + 4);
    EXPECT_FALSE(utf8.empty());
}

TEST(KStringExtractTest, ToStringImpl_Utf16CheckedValid) {
    const KChar data[] = {u'o', u'k'};
    EXPECT_EQ("ok", hmm::string::to_string_impl<KStringConversionMode::CHECKED>(data, data + 2));
}

TEST(KStringExtractTest, ToStringImpl_Utf16ReplaceInvalid) {
    const KChar loneHigh = 0xD800;
    auto utf8 = hmm::string::to_string_impl<KStringConversionMode::REPLACE_INVALID>(&loneHigh, &loneHigh + 1);
    EXPECT_FALSE(utf8.empty());
}

TEST(KStringExtractTest, ToStringImpl_Latin1Bytes) {
    const uint8_t latin1[] = {0x41, 0xC3, 0x80, 0x7F};
    auto utf8 = hmm::string::to_string_impl<KStringConversionMode::UNCHECKED>(latin1, latin1 + sizeof(latin1));
    EXPECT_GE(utf8.size(), sizeof(latin1));
}

TEST(KStringExtractTest, CompareAt_AllOrderingBranches) {
    const KChar a[] = {u'a'};
    const KChar b[] = {u'b'};
    EXPECT_EQ(-1, hmm::string::Kotlin_String_compareAt(a, a, b, b + 1));
    EXPECT_EQ(1, hmm::string::Kotlin_String_compareAt(b, b + 1, a, a));
    EXPECT_EQ(-1, hmm::string::Kotlin_String_compareAt(a, a + 1, b, b + 1));
    EXPECT_EQ(1, hmm::string::Kotlin_String_compareAt(b, b + 1, a, a + 1));
}

TEST(KStringExtractTest, EncodingAware_SelectsLatin1OrUtf16) {
    auto ascii = permanentAscii("z");
    auto codeUnit = hmm::string::encodingAware(ascii, [](auto view) { return *view.begin(); });
    EXPECT_EQ(static_cast<KChar>('z'), codeUnit);
    FreePermanentStringForTests(ascii);
}