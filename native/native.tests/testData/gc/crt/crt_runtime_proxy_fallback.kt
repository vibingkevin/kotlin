// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// WITH_PLATFORM_LIBS
// REQUIRES_OHOS_API: 23
// FREE_COMPILER_ARGS: -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative,kotlinx.cinterop.ExperimentalForeignApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=runtimeAssertionsMode=panic

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package crt.runtime.proxyfallback

import kotlinx.cinterop.*
import platform.ArkTS.ArkTS_Napi_NativeModule.*
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.dlerror
import platform.posix.RTLD_NOW
import platform.posix.usleep
import platform.posix.setpriority
import platform.posix.PRIO_PROCESS
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicReference
import kotlin.native.ref.WeakReference
import kotlin.native.NoInline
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

// Keep the owner and callback on one CPU so reclamation can run before the
// publishing callback resumes its final NAPI-reference cleanup.
private fun pinCurrentThread() = memScoped {
    val library = checkNotNull(dlopen(null, RTLD_NOW))
    val getAffinity = checkNotNull(dlsym(library, "sched_getaffinity"))
        .reinterpret<CFunction<(Int, ULong, CPointer<ByteVar>?) -> Int>>()
    val setAffinity = checkNotNull(dlsym(library, "sched_setaffinity"))
        .reinterpret<CFunction<(Int, ULong, CPointer<ByteVar>?) -> Int>>()
    val mask = allocArray<ByteVar>(128)
    repeat(128) { mask[it] = 0 }
    assertEquals(0, getAffinity(0, 128uL, mask))
    val cpu = (0 until 1024).first { mask[it / 8].toInt() and (1 shl (it % 8)) != 0 }
    repeat(128) { mask[it] = 0 }
    mask[cpu / 8] = (1 shl (cpu % 8)).toByte()
    assertEquals(0, setAffinity(0, 128uL, mask))
}

@NoInline
private fun readAndRelease(slot: AtomicReference<String?>): WeakReference<String> {
    val string = checkNotNull(slot.getAndSet(null))
    check(string.length == 512)
    check(string[0].code == 0x4e00)
    check(string[511].code == 0x4e7f)
    return WeakReference(string)
}

@NoInline
private fun queueProxyAccess(env: napi_env, worker: Worker): Future<Boolean> = memScoped {
    val scope = alloc<napi_handle_scopeVar>().apply { value = null }
    assertEquals(napi_ok, napi_open_handle_scope(env, scope.ptr), "open NAPI handle scope")
    val chars = CharArray(512) { (0x4e00 + it % 128).toChar() }
    val value = alloc<napi_valueVar>().apply { value = null }
    chars.usePinned { data ->
        assertEquals(napi_ok, napi_create_string_utf16(env, data.addressOf(0).reinterpret(), chars.size.convert(), value.ptr))
    }
    val proxy = getStringFromValue(env.rawValue, value.value!!.rawValue)
    assertTrue(isStringProxy(proxy), "Expected the ArkTS String proxy path")
    assertEquals(napi_ok, napi_close_handle_scope(env, scope.value), "close NAPI handle scope")
    val slot = AtomicReference<String?>(proxy)
    worker.execute(TransferMode.SAFE, { slot }) { owner ->
        val weak = readAndRelease(owner)
        repeat(2) { GC.collect() }
        val until = kotlin.time.TimeSource.Monotonic.markNow()
        while (until.elapsedNow().inWholeMilliseconds < 5) {
            // Keep the released owner's thread runnable while the callback resumes.
        }
        weak.get() == null
    }
}

@Test
fun proxyFallbackSurvivesOwnerReclamation() = memScoped {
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
    assertTrue(proxyApiAvailable())
    StringProxyConfig.isArkToKotlinEnabled = true
    StringProxyConfig.minArkStringLength = 1
    StringProxyConfig.napiRefCleanupBatchSize = 1
    pinCurrentThread()
    val stop = AtomicInt(0)
    val collections = AtomicInt(0)
    val collector = Worker.start()
    val gc = collector.execute(TransferMode.SAFE, { stop to collections }) { (stop, count) ->
        while (stop.value == 0) { GC.collect(); count.incrementAndGet() }
    }
    val readers = List(8) { Worker.start() }
    readers.forEach { it.execute(TransferMode.SAFE, {}) { }.result }
    assertEquals(0, setpriority(PRIO_PROCESS, 0u, 19))
    try {
        repeat(512) {
            val reads = readers.map { queueProxyAccess(env, it) }
            while (reads.any { it.state == FutureState.SCHEDULED }) {
                drainTasks()
                usleep(100u)
            }
            reads.forEach { assertTrue(it.result, "The worker must release its proxy before completing") }
            drainTasks()
        }
        assertTrue(collections.value > 0)
    } finally {
        stop.value = 1
        gc.result
        readers.forEach { it.requestTermination().result }
        collector.requestTermination().result
    }
}
