// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// WITH_PLATFORM_LIBS
// REQUIRES_OHOS_API: 23
// FREE_COMPILER_ARGS: -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative,kotlinx.cinterop.ExperimentalForeignApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=runtimeAssertionsMode=panic

// Force allocation pressure and CMC while SetAssociatedObject allocates ExtraObjectData.
// The returned String must be reloaded from its relocated result slot.

// MODULE: cinterop
// FILE: proxyResult.def
package = proxyresult
language = C
headers = proxyResult.h
linkerOpts = --wrap=_ZN6common13HeapAllocator13AllocateExtraEmNS_12LanguageTypeE

// FILE: proxyResult.h
void collectOnNextExtraAllocation(void (*collect)());
int extraAllocationCollectionCount();

// FILE: proxyResult.cpp
#include <atomic>
#include <cstddef>
#include <cstdint>

extern "C" uintptr_t allocateExtra(size_t, int)
        __asm__("__real__ZN6common13HeapAllocator13AllocateExtraEmNS_12LanguageTypeE");

namespace {
std::atomic<bool> collectOnNextExtra{false};
std::atomic<int> collectionCount{0};
using CollectionCallback = void (*)();
CollectionCallback collectWithPressure = nullptr;
}

extern "C" void collectOnNextExtraAllocation(void (*collect)()) {
    collectWithPressure = collect;
    collectionCount.store(0, std::memory_order_relaxed);
    collectOnNextExtra.store(true, std::memory_order_release);
}

extern "C" int extraAllocationCollectionCount() {
    return collectionCount.load(std::memory_order_relaxed);
}

extern "C" uintptr_t __wrap__ZN6common13HeapAllocator13AllocateExtraEmNS_12LanguageTypeE(size_t size, int language) {
    if (collectOnNextExtra.exchange(false, std::memory_order_acq_rel)) {
        collectWithPressure();
        collectionCount.fetch_add(1, std::memory_order_relaxed);
    }
    return allocateExtra(size, language);
}

// MODULE: main(cinterop)
// FILE: main.kt

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

package crt.runtime.proxyresult

import kotlinx.cinterop.*
import proxyresult.*
import platform.ArkTS.ArkTS_Napi_NativeModule.*
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.dlerror
import platform.posix.RTLD_NOW
import kotlin.native.runtime.GC
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.StringProxyConfig
import kotlin.test.*

@GCUnsafeCall("Kotlin_ArkTS_initialize")
private external fun initializeArkTS()

@GCUnsafeCall("Kotlin_ArkTS_isGetBufferStringApiAvailable")
private external fun proxyApiAvailable(): Boolean

@GCUnsafeCall("_ZN3hmm14IsKStringProxyEPK9ObjHeader")
private external fun isStringProxy(value: String): Boolean

private var allocationPressure: ByteArray? = null

private val collectWithPressure = staticCFunction<Unit> {
    repeat(2_048) { allocationPressure = ByteArray(1_024) }
    allocationPressure = null
    GC.collect()
}

@Test
fun proxyStringResultsSurviveCollection() = memScoped {
    val library = checkNotNull(dlopen("libark_interop.z.so", RTLD_NOW)) {
        dlerror()?.toKString() ?: "Cannot load Ark engine"
    }
    val createEngine = checkNotNull(dlsym(library, "ARKTS_CreateEngine")).reinterpret<CFunction<() -> COpaquePointer?>>()
    val getEnvironment = checkNotNull(dlsym(library, "ARKTS_GetNAPIEnv")).reinterpret<CFunction<(COpaquePointer?) -> napi_env?>>()
    val engine = checkNotNull(createEngine()) { "Cannot create Ark engine" }
    val env = checkNotNull(getEnvironment(engine))
    val loop = alloc<COpaquePointerVar>().apply { value = null }
    assertEquals(napi_ok, napi_get_uv_event_loop(env, loop.ptr.reinterpret()), "get Ark event loop")
    val runLoop = checkNotNull(dlsym(library, "uv_run")).reinterpret<CFunction<(COpaquePointer?, Int) -> Int>>()
    fun drainTasks() { runLoop(loop.value, 2) } // UV_RUN_NOWAIT
    initializeArkTS()
    assertTrue(proxyApiAvailable(), "ArkTS critical string API is required")
    StringProxyConfig.isArkToKotlinEnabled = true
    StringProxyConfig.minArkStringLength = 1
    StringProxyConfig.napiRefCleanupBatchSize = 1
    val scope = alloc<napi_handle_scopeVar>().apply { value = null }
    assertEquals(napi_ok, napi_open_handle_scope(env, scope.ptr), "open NAPI handle scope")
    val expected = "\u4E2D\u6587-proxy-".repeat(32)
    val value = alloc<napi_valueVar>().apply { value = null }
    expected.toCharArray().usePinned { chars ->
        assertEquals(napi_ok, napi_create_string_utf16(env, chars.addressOf(0).reinterpret(), expected.length.convert(), value.ptr))
    }
    collectOnNextExtraAllocation(collectWithPressure)
    val actual = getStringFromValue(env.rawValue, value.value!!.rawValue)
    assertEquals(1, extraAllocationCollectionCount(), "CMC must run during ExtraObjectData allocation")
    assertTrue(isStringProxy(actual), "Expected the ArkTS String proxy path")
    assertEquals(expected.length, actual.length)
    assertEquals(expected, actual)
    assertEquals(expected.hashCode(), actual.hashCode())
    assertEquals(napi_ok, napi_close_handle_scope(env, scope.value), "close NAPI handle scope")
    drainTasks()
    println("PROXY RESULT PASS")
}
