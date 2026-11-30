/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdlib>
#include <limits>
#include <stdexcept>
#include <string>

#include "gtest/gtest.h"

#include "Natives.h"
#include "ObjectTestSupport.hpp"
#include "Porting.h"
#include "Runtime.h"
#include "TestSupport.hpp"

using namespace kotlin;

extern "C" void Kotlin_Array_fillImpl(KRef array, KInt from, KInt to, KRef value);
extern "C" void Kotlin_Array_copyImpl(KConstRef source, KInt from, KRef destination, KInt to, KInt count);
extern "C" void Kotlin_IntArray_fillImpl(KRef array, KInt from, KInt to, KInt value);
extern "C" void Kotlin_IntArray_copyImpl(KConstRef source, KInt from, KRef destination, KInt to, KInt count);
extern "C" OBJ_GETTER(AllocArrayInstance, const TypeInfo* typeInfo, KInt count);
extern "C" OBJ_GETTER(Kotlin_Array_get, KConstRef array, KInt index);

namespace {

void markPermanent(ObjHeader* header) {
    header->typeInfoOrMeta_ = setPointerBits(header->typeInfoOrMeta_, OBJECT_TAG_PERMANENT);
}

} // namespace

TEST(RuntimeArrayTest, EmptyRangeDoesNotMutatePermanentObjectArray) {
    test_support::ObjectArray<0> empty;
    markPermanent(empty.header());
    ASSERT_TRUE(empty.header()->permanent());

    Kotlin_Array_fillImpl(empty.header(), 0, 0, nullptr);
    Kotlin_Array_copyImpl(empty.header(), 0, empty.header(), 0, 0);
    EXPECT_EQ(0u, empty.arrayHeader()->count_);
}

TEST(RuntimeArrayTest, EmptyRangeDoesNotMutatePermanentPrimitiveArray) {
    test_support::IntArray<1> array;
    array.elements()[0] = 42;
    markPermanent(array.header());
    ASSERT_TRUE(array.header()->permanent());

    Kotlin_IntArray_fillImpl(array.header(), 1, 1, 99);
    Kotlin_IntArray_copyImpl(array.header(), 1, array.header(), 1, 0);
    EXPECT_EQ(42, array.elements()[0]);
}

TEST(RuntimeArrayTest, NonEmptyRangesStillWriteToMutableArrays) {
    RunInNewThreadAndClearHeapForTests([] {
        test_support::IntArray<2> ints;
        test_support::IntArray<2> copy;
        Kotlin_IntArray_fillImpl(ints.header(), 0, 2, 42);
        Kotlin_IntArray_copyImpl(ints.header(), 1, copy.header(), 0, 1);
        EXPECT_EQ(42, copy.elements()[0]);
        EXPECT_EQ(0, copy.elements()[1]);

        ObjHolder objects;
        ObjHolder copied;
        ObjHolder element;
        AllocArrayInstance(theArrayTypeInfo, 1, objects.slot());
        AllocArrayInstance(theArrayTypeInfo, 1, copied.slot());
        AllocArrayInstance(theIntArrayTypeInfo, 1, element.slot());
        Kotlin_Array_fillImpl(objects.obj(), 0, 1, element.obj());
        Kotlin_Array_copyImpl(objects.obj(), 0, copied.obj(), 0, 1);
        ObjHolder read;
        Kotlin_Array_get(copied.obj(), 0, read.slot());
        EXPECT_EQ(element.obj(), read.obj());
    });
}

TEST(RuntimeArrayTest, CopyRejectsEachInvalidRangeBeforeWriting) {
    struct CopyRange {
        KInt from;
        KInt to;
        KInt count;
    };
    constexpr CopyRange invalidRanges[] = {
        {0, 0, -1},  // Negative count.
        {-1, 0, 0},  // Negative source index.
        {2, 0, 2},   // Source range extends past the end.
        {0, -1, 0},  // Negative destination index.
        {0, 2, 2},   // Destination range extends past the end.
    };

    RunInNewThreadAndClearHeapForTests([&] {
        test_support::IntArray<3> source;
        test_support::IntArray<3> destination;
        source.elements().fill(5);
        destination.elements().fill(42);
        const auto original = destination.elements();
        ObjHolder objectSource;
        ObjHolder objectDestination;
        ObjHolder marker;
        AllocArrayInstance(theArrayTypeInfo, 3, objectSource.slot());
        AllocArrayInstance(theArrayTypeInfo, 3, objectDestination.slot());
        AllocArrayInstance(theIntArrayTypeInfo, 1, marker.slot());
        Kotlin_Array_fillImpl(objectDestination.obj(), 0, 3, marker.obj());

        for (const auto range : invalidRanges) {
            SCOPED_TRACE(testing::Message() << "from=" << range.from << ", to=" << range.to << ", count=" << range.count);
            EXPECT_THROW(
                    Kotlin_IntArray_copyImpl(source.header(), range.from, destination.header(), range.to, range.count),
                    std::runtime_error);
            EXPECT_THROW(
                    Kotlin_Array_copyImpl(objectSource.obj(), range.from, objectDestination.obj(), range.to, range.count),
                    std::runtime_error);
            EXPECT_EQ(original, destination.elements());
            for (KInt index = 0; index < 3; ++index) {
                ObjHolder value;
                Kotlin_Array_get(objectDestination.obj(), index, value.slot());
                EXPECT_EQ(marker.obj(), value.obj());
            }
        }
    });
}

TEST(RuntimeArrayTest, CopyOverlappingObjectArrayToHigherIndexPreservesSourceValues) {
    RunInNewThreadAndClearHeapForTests([] {
        ObjHolder array;
        std::array<ObjHolder, 3> values;
        AllocArrayInstance(theArrayTypeInfo, values.size(), array.slot());
        for (KInt index = 0; index < static_cast<KInt>(values.size()); ++index) {
            AllocArrayInstance(theIntArrayTypeInfo, 1, values[index].slot());
            Kotlin_Array_fillImpl(array.obj(), index, index + 1, values[index].obj());
        }

        Kotlin_Array_copyImpl(array.obj(), 0, array.obj(), 1, 2);
        ObjHolder first;
        ObjHolder second;
        ObjHolder third;
        Kotlin_Array_get(array.obj(), 0, first.slot());
        Kotlin_Array_get(array.obj(), 1, second.slot());
        Kotlin_Array_get(array.obj(), 2, third.slot());
        EXPECT_EQ(values[0].obj(), first.obj());
        EXPECT_EQ(values[0].obj(), second.obj());
        EXPECT_EQ(values[1].obj(), third.obj());
    });
}

#if GTEST_HAS_DEATH_TEST
TEST(RuntimeArrayDeathTest, NonEmptyFillAndCopyRejectPermanentDestinations) {
    test_support::IntArray<1> ints;
    test_support::ObjectArray<1> objects;
    markPermanent(ints.header());
    markPermanent(objects.header());

    EXPECT_DEATH(Kotlin_IntArray_fillImpl(ints.header(), 0, 1, 42), "Invalid mutability");
    EXPECT_DEATH(Kotlin_IntArray_copyImpl(ints.header(), 0, ints.header(), 0, 1), "Invalid mutability");
    EXPECT_DEATH(Kotlin_Array_fillImpl(objects.header(), 0, 1, nullptr), "Invalid mutability");
    EXPECT_DEATH(Kotlin_Array_copyImpl(objects.header(), 0, objects.header(), 0, 1), "Invalid mutability");
}
#endif

#if GTEST_HAS_STREAM_REDIRECTION
TEST(RuntimeConsoleTest, TruncatesFormattedOutputOnUtf8Boundary) {
    const std::string prefix(1022, 'x');
    const std::string suffix = "\xe2\x82\xac!";

    testing::internal::CaptureStdout();
    konan::consolePrintf("%s%s", prefix.c_str(), suffix.c_str());
    EXPECT_EQ(prefix, testing::internal::GetCapturedStdout());

    testing::internal::CaptureStderr();
    konan::consoleErrorf("%s%s", prefix.c_str(), suffix.c_str());
    EXPECT_EQ(prefix, testing::internal::GetCapturedStderr());
}
#endif

#if KONAN_OHOS
extern "C" KFloat Kotlin_math_acosf(KFloat value);
extern "C" void Kotlin_Uuid_getRandomBytes(KRef array, KInt size);
extern "C" KInt Konan_Platform_getOsFamily();

TEST(RuntimeStdlibOhosTest, FloatAcosUsesDoublePrecisionBeforeNarrowing) {
    for (const float input : {-1.0f, -0.99f, -0.5f, -0.1f, 0.0f, 0.1f, 0.5f, 0.99f, 1.0f}) {
        SCOPED_TRACE(input);
        EXPECT_EQ(static_cast<float>(std::acos(static_cast<double>(input))), Kotlin_math_acosf(input));
    }
    EXPECT_TRUE(std::isnan(Kotlin_math_acosf(std::nextafter(1.0f, 2.0f))));
    EXPECT_TRUE(std::isnan(Kotlin_math_acosf(std::numeric_limits<float>::quiet_NaN())));
}

TEST(RuntimeStdlibOhosTest, UuidRandomBytesStayWithinRequestedRange) {
    ScopedMemoryInit init;
    test_support::ByteArray<32> bytes;
    bytes.elements().fill(42);
    const auto untouched = bytes.elements();

    Kotlin_Uuid_getRandomBytes(bytes.header(), 0);
    EXPECT_EQ(untouched, bytes.elements());

    Kotlin_Uuid_getRandomBytes(bytes.header(), 16);
    const auto middle = bytes.elements().begin() + 16;
    EXPECT_FALSE(std::equal(bytes.elements().begin(), middle, untouched.begin()));
    EXPECT_TRUE(std::equal(middle, bytes.elements().end(), untouched.begin() + 16));
    EXPECT_EQ(ThreadState::kRunnable, GetThreadState());
}

TEST(RuntimeStdlibOhosTest, NativeOsFamilyReportsOhos) {
    // Keep this in sync with the OHOS ordinal in kotlin.native.OsFamily.
    EXPECT_EQ(9, Konan_Platform_getOsFamily());
}

TEST(RuntimeStdlibOhosTest, ThreadExitRunsRegisteredCallbacksOnce) {
    int callbacks[] = {0, 0};
    const auto parent = konan::currentThreadId();
    ScopedThread([&] {
        EXPECT_NE(0u, konan::currentThreadId());
        EXPECT_NE(parent, konan::currentThreadId());
        for (int& count : callbacks) {
            konan::onThreadExit([](void* data) { ++*static_cast<int*>(data); }, &count);
        }
        EXPECT_EQ(0, callbacks[0]);
        EXPECT_EQ(0, callbacks[1]);
    });
    EXPECT_EQ(1, callbacks[0]);
    EXPECT_EQ(1, callbacks[1]);
}

#if GTEST_HAS_DEATH_TEST
TEST(RuntimeStdlibOhosDeathTest, LateThreadAttachDoesNotAbortDuringFastShutdown) {
    EXPECT_EXIT({
        CalledFromNativeGuard mainThread;
        Kotlin_shutdownRuntime();
        int result = EXIT_FAILURE;
        ScopedThread([&] {
            CalledFromNativeGuard worker;
            result = GetThreadState() == ThreadState::kRunnable ? EXIT_SUCCESS : EXIT_FAILURE;
        });
        std::_Exit(result);
    }, testing::ExitedWithCode(EXIT_SUCCESS), "");
}
#endif
#endif
