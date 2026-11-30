/*
 * Copyright 2010-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "FinalizerHooks.hpp"

#include "gtest/gtest.h"
#include "gmock/gmock.h"

#include "ExtraObjectData.hpp"
#include "FinalizerHooksTestSupport.hpp"
#include "Memory.h"
#include "ObjectTestSupport.hpp"
#include "TestSupport.hpp"

using namespace kotlin;

using ::testing::_;

namespace {

struct EmptyPayload {
    static constexpr test_support::NoRefFields<EmptyPayload> kFields{};
};

class FinalizerHooksTest : public testing::Test {
public:
    testing::MockFunction<void(ObjHeader*)>& finalizerHook() { return finalizerHooks_.finalizerHook(); }

private:
    FinalizerHooksTestSupport finalizerHooks_;
};

void checkFinalizedExtraObject(ObjHeader* object) {
#ifdef ENABLE_CRT
    // CRT-enabled main_test links custom_alloc. In kNative mode it leaves
    // the finalized metadata attached until sweep.
    ASSERT_TRUE(object->has_meta_object());
    auto* extra = mm::ExtraObjectData::Get(object);
    EXPECT_TRUE(extra->getFlag(mm::ExtraObjectData::FLAGS_FINALIZED));
    // The base object is stack-allocated in these tests and will not be swept.
    extra->UnlinkFromBaseObject();
#else
    EXPECT_FALSE(object->has_meta_object());
#endif
}

} // namespace

TEST_F(FinalizerHooksTest, TypeWithFinalizerHookWithoutExtra) {
    ScopedMemoryInit init;
    test_support::TypeInfoHolder type{test_support::TypeInfoHolder::ObjectBuilder<EmptyPayload>().addFlag(TF_HAS_FINALIZER)};
    test_support::Object<EmptyPayload> object(type.typeInfo());
    ObjHeader* obj = object.header();
    ASSERT_FALSE(obj->has_meta_object());

    EXPECT_TRUE(HasFinalizers(obj));
    EXPECT_CALL(finalizerHook(), Call(obj));
    RunFinalizers(obj);
    EXPECT_FALSE(obj->has_meta_object());
}

TEST_F(FinalizerHooksTest, TypeWithFinalizerHookWithExtra) {
    ScopedMemoryInit init;
    test_support::TypeInfoHolder type{test_support::TypeInfoHolder::ObjectBuilder<EmptyPayload>().addFlag(TF_HAS_FINALIZER)};
    test_support::Object<EmptyPayload> object(type.typeInfo());
    ObjHeader* obj = object.header();
    ObjHeader::createMetaObject(obj);
    ASSERT_TRUE(obj->has_meta_object());

    EXPECT_TRUE(HasFinalizers(obj));
    EXPECT_CALL(finalizerHook(), Call(obj));
    RunFinalizers(obj);
    checkFinalizedExtraObject(obj);
}

TEST_F(FinalizerHooksTest, TypeWithoutFinalizerHookWithoutExtra) {
    test_support::TypeInfoHolder type{test_support::TypeInfoHolder::ObjectBuilder<EmptyPayload>()};
    test_support::Object<EmptyPayload> object(type.typeInfo());
    ObjHeader* obj = object.header();
    ASSERT_FALSE(obj->has_meta_object());

    EXPECT_FALSE(HasFinalizers(obj));
    EXPECT_CALL(finalizerHook(), Call(_)).Times(0);
    RunFinalizers(obj);
    EXPECT_FALSE(obj->has_meta_object());
}

TEST_F(FinalizerHooksTest, TypeWithoutFinalizerHookWithExtra) {
    ScopedMemoryInit init;
    test_support::TypeInfoHolder type{test_support::TypeInfoHolder::ObjectBuilder<EmptyPayload>()};
    test_support::Object<EmptyPayload> object(type.typeInfo());
    ObjHeader* obj = object.header();
    ObjHeader::createMetaObject(obj);
    ASSERT_TRUE(obj->has_meta_object());

    EXPECT_TRUE(HasFinalizers(obj));
    EXPECT_CALL(finalizerHook(), Call(_)).Times(0);
    RunFinalizers(obj);
    checkFinalizedExtraObject(obj);
}
