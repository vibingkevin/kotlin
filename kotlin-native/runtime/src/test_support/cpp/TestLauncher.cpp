/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "gmock/gmock.h"
#include "gtest/gtest.h"

#include "Runtime.h"

extern "C" void Kotlin_TestSupport_AssertClearGlobalState();

namespace {

class GlobalStateChecker : public testing::Environment {
public:
    void TearDown() override { Kotlin_TestSupport_AssertClearGlobalState(); }
};

} // namespace

#if KONAN_OHOS
namespace {

thread_local int arkTSApiVersion = 0;
thread_local void* (*arkTSApiResolver)(const char*) = nullptr;

} // namespace

// Only OHOS main_test links with --wrap. The other test binaries share this
// launcher, so the __real_* references must be optional there.
extern "C" int __real_OH_GetSdkApiVersion() __attribute__((weak));
extern "C" void* __real_dlsym(void* handle, const char* name) __attribute__((weak));

void setArkTSApiOverrideForTests(int apiVersion, void* (*resolver)(const char*)) {
    arkTSApiVersion = apiVersion;
    arkTSApiResolver = resolver;
}

extern "C" int __wrap_OH_GetSdkApiVersion() {
    return arkTSApiResolver ? arkTSApiVersion : __real_OH_GetSdkApiVersion();
}

extern "C" void* __wrap_dlsym(void* handle, const char* name) {
    if (arkTSApiResolver) {
        if (auto* symbol = arkTSApiResolver(name)) return symbol;
    }
    return __real_dlsym(handle, name);
}
#endif // KONAN_OHOS

int main(int argc, char** argv) {
    testing::InitGoogleMock(&argc, argv);

    // Use the `threadsafe` style to mitigate possible issues with multithreaded death tests.
    // See more about death test styles: https://github.com/google/googletest/blob/master/googletest/docs/advanced.md#how-it-works
    testing::FLAGS_gtest_death_test_style="threadsafe";

    // Googletest takes ownership of the registered environment object.
    testing::AddGlobalTestEnvironment(new GlobalStateChecker());

    kotlin::initializeGlobalRuntimeIfNeeded();

    return RUN_ALL_TESTS();
}
