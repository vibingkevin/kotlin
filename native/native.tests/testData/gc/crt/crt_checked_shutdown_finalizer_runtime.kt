// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// OUTPUT_REGEX: CRT-CHECKED-SHUTDOWN test completed.*
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt

/**
 * Verifies that the runtime-owned CRT finalizer thread is recognized during a
 * checked full shutdown.
 *
 * CMC/CRT starts a finalizer thread which attaches a Kotlin runtime. It is a
 * known runtime, not a leaked application thread. A broken CRT implementation
 * reports that no finalizer thread is running, so shutdown observes one
 * unexpected runtime and aborts with:
 *
 *   Cannot run checkers when there are 1 alive runtimes at the shutdown
 *
 * The fixed runtime must print the marker and exit normally.
 */

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

import kotlin.native.Platform
import kotlin.native.runtime.Debugging
import kotlin.test.Test

@Test
fun checkedShutdownRecognizesFinalizerRuntime() {
    Debugging.forceCheckedShutdown = true
    Platform.isMemoryLeakCheckerActive = true
    println("CRT-CHECKED-SHUTDOWN test completed")
}
