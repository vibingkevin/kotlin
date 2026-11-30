/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "gtest/gtest.h"

#include <cstdint>
#include <iterator>
#include <limits>
#include <memory>
#include <string>
#include <string_view>

#if KONAN_OHOS

#include <deviceinfo.h>
#include <napi/native_api.h>

#include "ArkTSConfig.h"
#include "ArkTSStringRef.h"
#include "ExtraObjectData.hpp"
#include "GlobalData.hpp"
#include "KString.h"
#include "KStringProxyOHOS.h"
#include "Memory.h"
#include "NapiInterfaceMockTest.hpp"
#include "TestSupport.hpp"

using namespace kotlin;

extern "C" KNativePtr Kotlin_napi_create_int32(KNativePtr env, KInt value);
extern "C" KInt Kotlin_napi_get_value_int32(KNativePtr env, KNativePtr value);
extern "C" KNativePtr Kotlin_napi_create_uint32(KNativePtr env, KUInt value);
extern "C" KUInt Kotlin_napi_get_value_uint32(KNativePtr env, KNativePtr value);
extern "C" KNativePtr Kotlin_napi_create_int64(KNativePtr env, KLong value);
extern "C" KLong Kotlin_napi_get_value_int64(KNativePtr env, KNativePtr value);
extern "C" KNativePtr Kotlin_napi_create_bool(KNativePtr env, KBoolean value);
extern "C" KBoolean Kotlin_napi_get_value_bool(KNativePtr env, KNativePtr value);
extern "C" KNativePtr Kotlin_napi_create_double(KNativePtr env, KDouble value);
extern "C" KDouble Kotlin_napi_get_value_double(KNativePtr env, KNativePtr value);
extern "C" KNativePtr Kotlin_String_toNapiValue(KConstRef thiz, KNativePtr env);
extern "C" OBJ_GETTER(Kotlin_napi_get_kotlin_string_utf16, KNativePtr env, KNativePtr value);
extern "C" KBoolean Kotlin_String_equals(KConstRef thiz, KConstRef other);
extern "C" KInt Kotlin_String_getStringLength(KConstRef thiz);

void setArkTSApiOverrideForTests(int apiVersion, void* (*resolver)(const char*));

namespace {

constexpr int64_t kArktsSafeIntegerMax = (1LL << 53) - 1;
constexpr int64_t kArktsSafeIntegerMin = -kArktsSafeIntegerMax;
constexpr int kExternalStringApi = 22;
constexpr int kCriticalScopeApi = 23;
constexpr std::u16string_view kCopyText = u"copy";
constexpr std::u16string_view kArkText = u"ark";

napi_value makeUtf16(napi_env env, std::u16string_view text) {
    return fake_napi_make_utf16_string(env, text.data(), text.size());
}

struct ConfigBackup {
    bool arkToKotlin = false;
    bool kotlinToArk = false;
    KInt minArk = 0;
    KInt minKotlin = 0;
    KInt cleanupBatch = 0;

    ConfigBackup() {
        arkToKotlin = Kotlin_ArkTSConfig_getArkToKotlinEnabled();
        kotlinToArk = Kotlin_ArkTSConfig_getKotlinToArkEnabled();
        minArk = Kotlin_ArkTSConfig_getMinLengthForArkString();
        minKotlin = Kotlin_ArkTSConfig_getMinLengthForKotlinString();
        cleanupBatch = Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize();
    }

    ~ConfigBackup() {
        Kotlin_ArkTSConfig_setArkToKotlinEnabled(arkToKotlin);
        Kotlin_ArkTSConfig_setKotlinToArkEnabled(kotlinToArk);
        Kotlin_ArkTSConfig_setMinLengthForArkString(minArk);
        Kotlin_ArkTSConfig_setMinLengthForKotlinString(minKotlin);
        Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(cleanupBatch);
    }
};

struct OptionalApiOverride {
    void resolveAt(int api) {
        setArkTSApiOverrideForTests(api, fake_napi_resolve_optional_api);
        Kotlin_ArkTS_initStringRef();
        setArkTSApiOverrideForTests(0, nullptr);
    }

    ~OptionalApiOverride() {
        Kotlin_ArkTS_initStringRef();
    }
};

class NapiInterfaceTest : public ::testing::Test {
protected:
    void SetUp() override {
        fake_napi_reset();
        env_ = fake_napi_env();
        envPtr_ = reinterpret_cast<KNativePtr>(env_);
    }

    napi_env env_ = nullptr;
    KNativePtr envPtr_ = nullptr;
    ConfigBackup config_;
};

} // namespace

TEST_F(NapiInterfaceTest, SafeIntegerRangeMatchesEcmaScript) {
    EXPECT_EQ(kArktsSafeIntegerMax, 9007199254740991LL);
    EXPECT_EQ(kArktsSafeIntegerMin, -9007199254740991LL);
}

TEST_F(NapiInterfaceTest, Int32RoundTrip) {
    constexpr KInt sample = 42;
    auto handle = Kotlin_napi_create_int32(envPtr_, sample);
    ASSERT_NE(nullptr, handle);
    EXPECT_EQ(sample, Kotlin_napi_get_value_int32(envPtr_, handle));
}

TEST_F(NapiInterfaceTest, CreateInt32ReturnsNullWhenNapiFails) {
    fake_napi_inject_next_status(napi_generic_failure);
    EXPECT_EQ(nullptr, Kotlin_napi_create_int32(envPtr_, 1));
}

TEST_F(NapiInterfaceTest, CreateInt64RejectsUnsafeIntegerWithoutCallingNapi) {
    EXPECT_EQ(nullptr, Kotlin_napi_create_int64(envPtr_, kArktsSafeIntegerMax + 1));
    EXPECT_EQ(nullptr, Kotlin_napi_create_int64(envPtr_, kArktsSafeIntegerMin - 1));
}

TEST_F(NapiInterfaceTest, Int64RoundTripWithinSafeRange) {
    const KLong sample = 123456789012345LL;
    auto handle = Kotlin_napi_create_int64(envPtr_, sample);
    ASSERT_NE(nullptr, handle);
    EXPECT_EQ(sample, Kotlin_napi_get_value_int64(envPtr_, handle));
}

TEST_F(NapiInterfaceTest, BoolAndDoubleRoundTrip) {
    auto b = Kotlin_napi_create_bool(envPtr_, true);
    ASSERT_NE(nullptr, b);
    EXPECT_TRUE(Kotlin_napi_get_value_bool(envPtr_, b));

    constexpr KDouble sample = 3.5;
    auto d = Kotlin_napi_create_double(envPtr_, sample);
    ASSERT_NE(nullptr, d);
    EXPECT_DOUBLE_EQ(sample, Kotlin_napi_get_value_double(envPtr_, d));
}

TEST_F(NapiInterfaceTest, UInt32RoundTripPreservesHighBit) {
    constexpr KUInt value = std::numeric_limits<KUInt>::max();
    auto handle = Kotlin_napi_create_uint32(envPtr_, value);
    ASSERT_NE(nullptr, handle);
    EXPECT_EQ(value, Kotlin_napi_get_value_uint32(envPtr_, handle));
}

TEST_F(NapiInterfaceTest, NumericCreatorsReturnNullOnNapiError) {
    fake_napi_inject_next_status(napi_generic_failure);
    EXPECT_EQ(nullptr, Kotlin_napi_create_uint32(envPtr_, 1));
    fake_napi_inject_next_status(napi_generic_failure);
    EXPECT_EQ(nullptr, Kotlin_napi_create_int64(envPtr_, kArktsSafeIntegerMax));
    fake_napi_inject_next_status(napi_generic_failure);
    EXPECT_EQ(nullptr, Kotlin_napi_create_bool(envPtr_, true));
    fake_napi_inject_next_status(napi_generic_failure);
    constexpr KDouble sample = 1.5;
    EXPECT_EQ(nullptr, Kotlin_napi_create_double(envPtr_, sample));
}

TEST_F(NapiInterfaceTest, NumericReadersReturnDefaultsForWrongType) {
    auto text = makeUtf16(env_, u"wrong type");
    ASSERT_NE(nullptr, text);
    auto handle = reinterpret_cast<KNativePtr>(text);
    EXPECT_EQ(0, Kotlin_napi_get_value_int32(envPtr_, handle));
    EXPECT_EQ(0u, Kotlin_napi_get_value_uint32(envPtr_, handle));
    EXPECT_EQ(0, Kotlin_napi_get_value_int64(envPtr_, handle));
    EXPECT_FALSE(Kotlin_napi_get_value_bool(envPtr_, handle));
    EXPECT_EQ(0.0, Kotlin_napi_get_value_double(envPtr_, handle));
}

TEST_F(NapiInterfaceTest, Utf16ReadErrorsLeaveResultNull) {
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(false);
    Kotlin_ArkTSConfig_setMinLengthForArkString(kCopyText.size() + 1);
    auto text = makeUtf16(env_, kCopyText);
    ASSERT_NE(nullptr, text);
    RunInNewThreadAndClearHeapForTests([this, text] {
        for (size_t successfulCalls : {0u, 1u}) {
            ObjHolder result;
            fake_napi_inject_status_after(successfulCalls, napi_generic_failure);
            Kotlin_napi_get_kotlin_string_utf16(envPtr_, reinterpret_cast<KNativePtr>(text), result.slot());
            EXPECT_EQ(nullptr, result.obj()) << "successful NAPI calls before failure: " << successfulCalls;
        }
    });
}

TEST_F(NapiInterfaceTest, LongUtf16InputFallsBackWhenProxyIsDisabled) {
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(false);
    Kotlin_ArkTSConfig_setMinLengthForArkString(1);
    constexpr std::u16string_view input = u"\u0100x";
    auto text = makeUtf16(env_, input);
    ASSERT_NE(nullptr, text);
    RunInNewThreadAndClearHeapForTests([this, text, input] {
        ObjHolder result;
        Kotlin_napi_get_kotlin_string_utf16(envPtr_, reinterpret_cast<KNativePtr>(text), result.slot());
        ASSERT_NE(nullptr, result.obj());
        EXPECT_FALSE(hmm::IsKStringProxy(result.obj()));
        EXPECT_EQ(static_cast<KInt>(input.size()), Kotlin_String_getStringLength(result.obj()));
    });
}

TEST_F(NapiInterfaceTest, Utf16OutputFallsBackToCopyAndPropagatesNapiError) {
    Kotlin_ArkTSConfig_setKotlinToArkEnabled(false);
    RunInNewThreadAndClearHeapForTests([this] {
        ObjHolder source;
        CreateUninitializedString(StringEncoding::kUTF16, 1, source.slot());
        reinterpret_cast<KChar*>(StringHeader::of(source.obj())->data())[0] = u'\u0100';
        auto converted = reinterpret_cast<napi_value>(Kotlin_String_toNapiValue(source.obj(), envPtr_));
        ASSERT_NE(nullptr, converted);
        char16_t content[2]{};
        size_t length = 0;
        ASSERT_EQ(napi_ok, napi_get_value_string_utf16(env_, converted, content, std::size(content), &length));
        EXPECT_EQ(1u, length);
        EXPECT_EQ(u'\u0100', content[0]);

        fake_napi_inject_next_status(napi_generic_failure);
        EXPECT_EQ(nullptr, Kotlin_String_toNapiValue(source.obj(), envPtr_));
    });
}

TEST_F(NapiInterfaceTest, CopiesCachedProxyToNapi) {
    RunInNewThreadAndClearHeapForTests([this] {
        std::unique_ptr<ArkTSStringRef> ref(ArkTSStringRef::createForTest(u"proxy"));
        ObjHolder source;
        hmm::Kotlin_ArkTS_CreateStringByProxy(ref.get(), source.slot());
        auto converted = reinterpret_cast<napi_value>(Kotlin_String_toNapiValue(source.obj(), envPtr_));
        source.obj()->SetAssociatedObject(nullptr);
        ASSERT_NE(nullptr, converted);
        char16_t content[6]{};
        size_t length = 0;
        ASSERT_EQ(napi_ok, napi_get_value_string_utf16(env_, converted, content, std::size(content), &length));
        EXPECT_EQ(std::u16string(u"proxy"), std::u16string(content, length));
    });
}

TEST_F(NapiInterfaceTest, ResolvesOptionalApisAtTheirSdkThresholds) {
    if (OH_GetSdkApiVersion() < kCriticalScopeApi) GTEST_SKIP() << "Requires SDK 23+ to restore device API bindings";
    OptionalApiOverride apis;
    apis.resolveAt(kExternalStringApi - 1);
    EXPECT_EQ(0u, fake_napi_optional_lookups());
    apis.resolveAt(kExternalStringApi);
    EXPECT_EQ(1u, fake_napi_optional_lookups());
    apis.resolveAt(kCriticalScopeApi);
    EXPECT_EQ(5u, fake_napi_optional_lookups());
}

TEST_F(NapiInterfaceTest, LongArkStringUsesProxyAndReleasesReference) {
    if (OH_GetSdkApiVersion() < kCriticalScopeApi) GTEST_SKIP() << "Requires SDK 23+ to restore device API bindings";
    OptionalApiOverride apis;
    apis.resolveAt(kCriticalScopeApi);
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setMinLengthForArkString(1);
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(1);
    auto text = makeUtf16(env_, kArkText);
    ASSERT_NE(nullptr, text);
    {
        ScopedMemoryInit init;
        ObjHolder result;
        Kotlin_napi_get_kotlin_string_utf16(envPtr_, reinterpret_cast<KNativePtr>(text), result.slot());
        if (result.obj() != nullptr && hmm::IsKStringProxy(result.obj())) {
            EXPECT_EQ(1u, fake_napi_live_references());
            EXPECT_EQ(static_cast<KInt>(kArkText.size()), Kotlin_String_getStringLength(result.obj()));
            auto* ref = static_cast<ArkTSStringRef*>(result.obj()->GetAssociatedObject());
            EXPECT_EQ(u'a', ref->getChar(0));
            mm::ExtraObjectData::Get(result.obj())->ReleaseAssociatedObject();
        } else {
            ADD_FAILURE() << "Expected an ArkTS-backed String proxy";
        }
        EXPECT_EQ(0u, fake_napi_live_references());
        EXPECT_EQ(2u, fake_napi_scopes_opened());
        EXPECT_EQ(2u, fake_napi_scopes_closed());
    }
    mm::GlobalData::Instance().allocator().clearForTests();
}

TEST_F(NapiInterfaceTest, CriticalScopeFailureClosesScopeAndCopiesString) {
    if (OH_GetSdkApiVersion() < kCriticalScopeApi) GTEST_SKIP() << "Requires SDK 23+ to restore device API bindings";
    OptionalApiOverride apis;
    apis.resolveAt(kCriticalScopeApi);
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setMinLengthForArkString(1);
    auto text = makeUtf16(env_, kCopyText);
    ASSERT_NE(nullptr, text);
    {
        ScopedMemoryInit init;
        ObjHolder result;
        fake_napi_inject_status_after(1, napi_generic_failure);
        Kotlin_napi_get_kotlin_string_utf16(envPtr_, reinterpret_cast<KNativePtr>(text), result.slot());
        EXPECT_NE(nullptr, result.obj());
        if (result.obj()) {
            EXPECT_FALSE(hmm::IsKStringProxy(result.obj()));
            EXPECT_EQ(static_cast<KInt>(kCopyText.size()), Kotlin_String_getStringLength(result.obj()));
        }
        EXPECT_EQ(1u, fake_napi_scopes_opened());
        EXPECT_EQ(1u, fake_napi_scopes_closed());
        EXPECT_EQ(0u, fake_napi_live_references());
    }
    mm::GlobalData::Instance().allocator().clearForTests();
}

TEST_F(NapiInterfaceTest, ProxyPairOpensOneScopeAndForeignThreadCachesCopy) {
    if (OH_GetSdkApiVersion() < kCriticalScopeApi) GTEST_SKIP() << "Requires SDK 23+ to restore device API bindings";
    OptionalApiOverride apis;
    apis.resolveAt(kCriticalScopeApi);
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(true);
    Kotlin_ArkTSConfig_setNapiRefCleanupBatchSize(1);
    ScopedMemoryInit init;
    auto text = makeUtf16(env_, kArkText);
    std::unique_ptr<ArkTSStringRef> left(ArkTSStringRef::tryCreate(env_, text));
    std::unique_ptr<ArkTSStringRef> right(ArkTSStringRef::tryCreate(env_, text));
    std::unique_ptr<ArkTSStringRef> cached(ArkTSStringRef::createForTest(u"ark"));
    ASSERT_NE(nullptr, left);
    ASSERT_NE(nullptr, right);
    auto equal = [](std::u16string_view a, std::u16string_view b) { return a == b; };
    const auto scopesBeforeReads = fake_napi_scopes_opened();
    EXPECT_TRUE(left->withStringView(right.get(), equal));
    EXPECT_TRUE(left->withStringView(cached.get(), equal));
    EXPECT_TRUE(cached->withStringView(right.get(), equal));
    constexpr size_t expectedReadScopes = 3;
    EXPECT_EQ(scopesBeforeReads + expectedReadScopes, fake_napi_scopes_opened());
    EXPECT_EQ(fake_napi_scopes_opened(), fake_napi_scopes_closed());

    RunInNewThread([&] { EXPECT_EQ(u'r', left->getChar(1)); });
    EXPECT_EQ(1u, fake_napi_live_references());
    EXPECT_EQ(kArkText.back(), left->getChar(kArkText.size() - 1));
    EXPECT_EQ(scopesBeforeReads + expectedReadScopes, fake_napi_scopes_opened());
    EXPECT_EQ(u'r', *right->getStringAddressOf(1));
    EXPECT_EQ(0u, fake_napi_live_references());
    right.reset();
    EXPECT_EQ(0u, fake_napi_live_references());
}

TEST_F(NapiInterfaceTest, Utf16ExternalStringHonorsThresholdAndReleasesStableReference) {
    if (OH_GetSdkApiVersion() < kCriticalScopeApi) GTEST_SKIP() << "Requires SDK 23+ to restore device API bindings";
    OptionalApiOverride apis;
    apis.resolveAt(kCriticalScopeApi);
    Kotlin_ArkTSConfig_setKotlinToArkEnabled(true);
    ScopedThread([this] {
        CalledFromNativeGuard guard;
        ObjHolder source;
        constexpr KInt sourceLength = 1;
        CreateUninitializedString(StringEncoding::kUTF16, sourceLength, source.slot());
        reinterpret_cast<KChar*>(StringHeader::of(source.obj())->data())[0] = u'\u0100';

        Kotlin_ArkTSConfig_setMinLengthForKotlinString(sourceLength + 1);
        EXPECT_NE(nullptr, Kotlin_String_toNapiValue(source.obj(), envPtr_));
        EXPECT_FALSE(fake_napi_finalize_external_string());

        Kotlin_ArkTSConfig_setMinLengthForKotlinString(sourceLength);
        fake_napi_inject_next_status(napi_generic_failure);
        EXPECT_NE(nullptr, Kotlin_String_toNapiValue(source.obj(), envPtr_));
        EXPECT_FALSE(fake_napi_finalize_external_string());

        EXPECT_NE(nullptr, Kotlin_String_toNapiValue(source.obj(), envPtr_));
        EXPECT_TRUE(fake_napi_finalize_external_string());
    });
    mm::GlobalData::Instance().allocator().clearForTests();
}

TEST_F(NapiInterfaceTest, GetKotlinStringUtf16_CopyPath) {
    Kotlin_ArkTSConfig_setArkToKotlinEnabled(false);
    Kotlin_ArkTSConfig_setMinLengthForArkString(kCopyText.size() + 1);
    napi_value napiStr = makeUtf16(env_, kCopyText);
    ASSERT_NE(nullptr, napiStr);

    RunInNewThreadAndClearHeapForTests([=] {
        ObjHolder holder;
        Kotlin_napi_get_kotlin_string_utf16(
                reinterpret_cast<KNativePtr>(env_), reinterpret_cast<KNativePtr>(napiStr), holder.slot());
        ASSERT_NE(nullptr, holder.obj());
        EXPECT_EQ(static_cast<KInt>(kCopyText.size()), Kotlin_String_getStringLength(holder.obj()));
    });
}

TEST_F(NapiInterfaceTest, StringToNapiValue_FromPermanentLatin1) {
    Kotlin_ArkTSConfig_setKotlinToArkEnabled(false);
    RunInNewThreadAndClearHeapForTests([this] {
        auto kstr = CreatePermanentStringFromCString("napi");
        auto napiVal = reinterpret_cast<napi_value>(Kotlin_String_toNapiValue(kstr, envPtr_));
        FreePermanentStringForTests(kstr);

        ASSERT_NE(nullptr, napiVal);
        constexpr std::u16string_view expected = u"napi";
        char16_t content[expected.size() + 1]{};
        size_t length = 0;
        ASSERT_EQ(napi_ok, napi_get_value_string_utf16(env_, napiVal, content, std::size(content), &length));
        EXPECT_EQ(expected, std::u16string_view(content, length));
    });
}

TEST_F(NapiInterfaceTest, EmptyUtf16NapiStringMapsToEmptyKotlin) {
    napi_value empty = makeUtf16(env_, u"");
    RunInNewThreadAndClearHeapForTests([=] {
        ObjHolder holder;
        Kotlin_napi_get_kotlin_string_utf16(
                reinterpret_cast<KNativePtr>(env_), reinterpret_cast<KNativePtr>(empty), holder.slot());
        EXPECT_EQ(0, Kotlin_String_getStringLength(holder.obj()));
    });
}

#else

TEST(NapiInterfaceTest, InactiveOnNonOhosTargets) {
    SUCCEED();
}

TEST(NapiInterfaceTest, SafeIntegerRangeDocumentedOnHost) {
    constexpr int64_t kMax = (1LL << 53) - 1;
    EXPECT_EQ(9007199254740991LL, kMax);
}

#endif
