// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// FREE_COMPILER_ARGS: -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative -Xallocator=crt -Xbinary=gc=cmc

// Exercise optimized code with the moving collector regardless of the process environment.

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

package crt.runtime.stacktraceroots

import kotlin.concurrent.AtomicInt
import kotlin.native.NoInline
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.GC
import kotlin.test.*

private const val stackTraceDepth = 2048

private val stopTraceCollector = AtomicInt(0)
private val traceCollections = AtomicInt(0)

// NativePtrArray is internal to the stdlib. Any preserves its managed object
// ABI for these runtime entry points.
@GCUnsafeCall("Kotlin_getCurrentStackTrace")
private external fun captureStackTrace(): Any

@GCUnsafeCall("Kotlin_getStackTraceStrings")
private external fun stackTraceStrings(stackTrace: Any): Array<String>

@GCUnsafeCall("Kotlin_NativePtrArray_getArrayLength")
private external fun stackTraceSize(stackTrace: Any): Int

@NoInline
private fun stackTraceAtDepth(depth: Int): Any {
    if (depth == 0) return captureStackTrace()
    val trace = stackTraceAtDepth(depth - 1)
    check(stackTraceSize(trace) > 0)
    return trace
}

@Test
fun stackTraceStringsSurviveConcurrentCollection() {
    stopTraceCollector.value = 0
    traceCollections.value = 0
    val collector = Worker.start()
    val future = collector.execute(TransferMode.SAFE, { Unit }) {
        do {
            GC.collect()
            traceCollections.incrementAndGet()
        } while (stopTraceCollector.value == 0)
    }
    try {
        while (traceCollections.value == 0) {
            // Keep polling until the collector has started.
        }
        // Reuse the addresses across collections and bypass Throwable's string cache.
        // A deep trace allocates more than one 256 KiB CMC region of strings.
        val stackTrace = stackTraceAtDepth(stackTraceDepth)
        val collectionsBefore = traceCollections.value
        var tracesRead = 0
        do {
            val trace = stackTraceStrings(stackTrace)
            assertTrue(trace.size >= stackTraceDepth, "Incomplete stack trace: ${trace.size}")
            for (line in trace) assertTrue(line.isNotEmpty())
            ++tracesRead
        } while (tracesRead < 200 || traceCollections.value < collectionsBefore + 3)
    } finally {
        stopTraceCollector.value = 1
        future.result
        collector.requestTermination().result
    }
}
