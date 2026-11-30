/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(NativeRuntimeApi::class)

package kotlin.native.runtime

import kotlin.native.internal.GCUnsafeCall
import kotlin.native.internal.escapeAnalysis.Escapes

@NativeRuntimeApi
@SinceKotlin("2.4")
public enum class ProfilingThreadScope(public val value: Int) {
    ALL_KOTLIN_WORKERS(1),
    @Deprecated("Not supported; use ALL_KOTLIN_WORKERS.")
    ALL_OS_THREADS(2),
}

/**
 * One frame of a captured PC stack.
 *
 * Symbolization happens on the Host, so [Profiling.symbolizeStack] reports no frames; the class is
 * kept so the panel/library contract stays stable and a future device-side symbolizer can fill it.
 */
@NativeRuntimeApi
@SinceKotlin("1.9")
public class StackFrame(
/**
 * Wall timer + SIGPROF sampling. The runtime records raw PCs into a ring only — **no symbolization**
 * on device (no StackSymbolizer / no name resolution in libkn).
 * Consumers read bytes via [pullRawSamples], [dumpRawSamples], or [exportSession] and decode offline.
 *
 * Error codes: 0 OK, 1 ALREADY_RUNNING, 2 NOT_RUNNING, 3 EXPORT_FAILED,
 * 4 INVALID_ARGUMENT, 5 NOT_SUPPORTED.
 *
 * Sampling interval must be exactly [INTERVAL_US_500], [INTERVAL_US_1000], or [INTERVAL_US_5000].
 * Thread scope is always all Kotlin workers; callers do not pass a scope.
 */
    public val functionName: String,
    public val sourceFile: String,
    public val lineNumber: Int,
    public val column: Int = -1,
    /** Owning module basename, e.g. "libkn.so"; empty when unknown. */
    public val image: String = "",
    /** [functionName]'s address re-based to the module start; -1 when unknown. */
    public val imageOffset: Long = -1L,
)

@NativeRuntimeApi
@SinceKotlin("2.4")
public object Profiling {

    /**
     * SR007: captures up to [maxDepth] return addresses, skipping [skipFrames] innermost frames.
     * Registration only records machine addresses; the Host symbolizes them against the build's
     * `.debug` file, so the device never pays DWARF cost on the detection path.
     */
    public fun captureStackPcs(maxDepth: Int = 24, skipFrames: Int = 3): LongArray =
        Profiling_captureStackPcs(maxDepth, skipFrames)

    /**
     * Device-side symbolization is intentionally absent: LeakCanary falls back to the registration
     * Throwable stack for the temporary leak point and keeps the raw PCs for Host symbolization.
     */
    public fun symbolizeStack(pcs: LongArray): Array<StackFrame> = emptyArray()

    public const val INTERVAL_US_500: Int = 500
    public const val INTERVAL_US_1000: Int = 1_000
    public const val INTERVAL_US_5000: Int = 5_000

    public const val DEFAULT_INTERVAL_US: Int = INTERVAL_US_1000

    public const val INVALID_ARGUMENT: Int = 4

    private val allowedIntervalUs: IntArray =
        intArrayOf(INTERVAL_US_500, INTERVAL_US_1000, INTERVAL_US_5000)

    public fun isAllowedIntervalUs(intervalUs: Int): Boolean =
        intervalUs in allowedIntervalUs

    /** Start with default sampling interval [INTERVAL_US_1000] (1000 µs). */
    public fun start(): Int = start(INTERVAL_US_1000)

    public fun start(intervalUs: Int): Int {
        if (!isAllowedIntervalUs(intervalUs)) {
            return INVALID_ARGUMENT
        }
        return Profiling_start(intervalUs, ProfilingThreadScope.ALL_KOTLIN_WORKERS.value)
    }

    public fun diagHandlerEnter(): Long = Profiling_diagHandlerEnter()

    public fun stop(): Int = Profiling_stop()

    public fun clear(): Int = Profiling_clear()

    public fun isRunning(): Boolean = Profiling_isRunning()

    public fun dumpRawSamples(path: String): Int = Profiling_dumpRawSamples(path)

    public fun sampleCount(): Long = Profiling_sampleCount()

    public fun droppedSampleCount(): Long = Profiling_droppedSampleCount()

    public fun dropLockSampleCount(): Long = Profiling_dropLockSampleCount()

    public fun overwrittenSampleCount(): Long = Profiling_overwrittenSampleCount()

    public fun unreadOverwrittenSampleCount(): Long = Profiling_unreadOverwrittenSampleCount()

    /** Pull a binary raw-sample chunk from the ring stream cursor. Returns null when empty. */
    public fun pullRawSamples(maxBytes: Int = 1_048_576): ByteArray? =
        Profiling_pullRawSamples(maxBytes.coerceIn(8, 2_097_152))

    public fun targetThreadCount(): Long = Profiling_targetThreadCount()

    public fun discoveredThreadCount(): Long = Profiling_discoveredThreadCount()

    public fun isTargetListCapped(): Boolean = Profiling_isTargetListCapped()

    /** Write session JSON (raw PCs + libkn path/fbase metadata). No symbol names in the file. */
    public fun exportSession(path: String): Int = Profiling_exportSession(path)
}

@GCUnsafeCall("Kotlin_native_runtime_Profiling_start")
private external fun Profiling_start(intervalUs: Int, threadScope: Int): Int

@GCUnsafeCall("Kotlin_native_runtime_Profiling_diagHandlerEnter")
private external fun Profiling_diagHandlerEnter(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_stop")
private external fun Profiling_stop(): Int

@GCUnsafeCall("Kotlin_native_runtime_Profiling_clear")
private external fun Profiling_clear(): Int

@GCUnsafeCall("Kotlin_native_runtime_Profiling_isRunning")
private external fun Profiling_isRunning(): Boolean

@GCUnsafeCall("Kotlin_native_runtime_Profiling_dumpRawSamples")
@Escapes.Nothing
private external fun Profiling_dumpRawSamples(path: String): Int

@GCUnsafeCall("Kotlin_native_runtime_Profiling_sampleCount")
private external fun Profiling_sampleCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_droppedSampleCount")
private external fun Profiling_droppedSampleCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_dropLockSampleCount")
private external fun Profiling_dropLockSampleCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_overwrittenSampleCount")
private external fun Profiling_overwrittenSampleCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_unreadOverwrittenSampleCount")
private external fun Profiling_unreadOverwrittenSampleCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_pullRawSamples")
@Escapes.Nothing
private external fun Profiling_pullRawSamples(maxBytes: Int): ByteArray?

@GCUnsafeCall("Kotlin_native_runtime_Profiling_targetThreadCount")
private external fun Profiling_targetThreadCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_discoveredThreadCount")
private external fun Profiling_discoveredThreadCount(): Long

@GCUnsafeCall("Kotlin_native_runtime_Profiling_isTargetListCapped")
private external fun Profiling_isTargetListCapped(): Boolean

@GCUnsafeCall("Kotlin_native_runtime_Profiling_exportSession")
@Escapes.Nothing
private external fun Profiling_exportSession(path: String): Int

@GCUnsafeCall("Kotlin_native_runtime_Profiling_captureStackPcs")
@Escapes.Nothing
private external fun Profiling_captureStackPcs(maxDepth: Int, skipFrames: Int): LongArray
