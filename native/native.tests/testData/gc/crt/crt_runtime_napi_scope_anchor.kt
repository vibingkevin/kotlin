// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// WITH_PLATFORM_LIBS
// REQUIRES_OHOS_API: 23
// FREE_COMPILER_ARGS: -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative,kotlinx.cinterop.ExperimentalForeignApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=runtimeAssertionsMode=panic

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

package crt.runtime.napiscopeanchor

import kotlinx.cinterop.*
import platform.ArkTS.ArkTS_Napi_NativeModule.*
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.dlerror
import platform.posix.RTLD_NOW
import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.*
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.GC
import kotlin.native.runtime.StringProxyConfig
import kotlin.test.*

@GCUnsafeCall("Kotlin_ArkTS_initialize")
private external fun initializeArkTS()

@GCUnsafeCall("Kotlin_ArkTS_isGetBufferStringApiAvailable")
private external fun proxyApiAvailable(): Boolean

@GCUnsafeCall("_ZN3hmm14IsKStringProxyEPK9ObjHeader")
private external fun isStringProxy(value: String): Boolean

@Test
fun napiScopeAnchorsSurviveConcurrentCollection() = memScoped {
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
    val stop = AtomicInt(0)
    val collections = AtomicInt(0)
    val collector = Worker.start()
    val collecting = collector.execute(TransferMode.SAFE, { stop to collections }) { (stop, count) ->
        while (stop.value == 0) { GC.collect(); count.incrementAndGet() }
    }
    try {
        fun proxyOf(text: String): String {
            val value = alloc<napi_valueVar>().apply { value = null }
            text.toCharArray().usePinned { chars ->
                assertEquals(napi_ok, napi_create_string_utf16(env, chars.addressOf(0).reinterpret(), text.length.convert(), value.ptr))
            }
            return getStringFromValue(env.rawValue, value.value!!.rawValue).also {
                assertTrue(isStringProxy(it), "Expected the ArkTS String proxy path")
            }
        }
        repeat(2_048) { round ->
            val expected = "\u4E2D\u6587-anchor-$round-".repeat(16)
            val first = proxyOf(expected)
            val second = proxyOf(expected)
            assertEquals(expected[0], first[0])
            assertEquals(0, first.compareTo(second))
            first.usePinned { chars ->
                assertEquals(expected[0], chars.addressOf(0).reinterpret<UShortVar>().pointed.value.toInt().toChar())
            }
            assertEquals(0, first.compareTo(second))
            assertEquals(0, second.compareTo(first))
            GC.collect()
            assertEquals(expected, first)
            assertEquals(expected, second)
            drainTasks()
        }
        assertTrue(collections.value > 0, "Concurrent collection did not run")
    } finally {
        stop.value = 1
        collecting.result
        collector.requestTermination().result
    }
    assertEquals(napi_ok, napi_close_handle_scope(env, scope.value), "close NAPI handle scope")
    println("NAPI SCOPE ANCHOR PASS")
}
