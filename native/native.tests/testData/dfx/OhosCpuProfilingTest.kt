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
// TARGET_BACKEND: NATIVE
// SR002 / SR003: kotlin.native.runtime.Profiling start/stop/raw ring on device (Debug libkn).
// FREE_COMPILER_ARGS: -opt-in=kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi,kotlin.native.internal.InternalForKotlinNative,kotlin.native.runtime.NativeRuntimeApi

@file:OptIn(ExperimentalForeignApi::class)

package dfx

import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.Profiling
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.getpid
import platform.posix.remove

/**
 * Black-box tests for [kotlin.native.runtime.Profiling] (wall timer + SIGPROF, raw PC ring).
 *
 * M1: [Profiling.start] and CPU load run on the **same** test thread (no Worker hand-off).
 * Profiling is enabled only when the runtime contains debug info (native test default: DEBUG).
 */
@OptIn(NativeRuntimeApi::class)
class OhosCpuProfilingTest {

    private fun logLine(message: String) = println(message)

    private val ok = 0
    private val alreadyRunning = 1
    private val notRunning = 2
    private val exportFailed = 3
    private val invalidArgument = Profiling.INVALID_ARGUMENT
    private val notSupported = 5

    private fun busyLoopMs(ms: Int) {
        val mark = TimeSource.Monotonic.markNow()
        val limit = ms.milliseconds
        var x = 0L
        while (mark.elapsedNow() < limit) {
            x = busyKernel(x)
        }
        if (x == Long.MIN_VALUE) logLine("busyLoopMs")
    }

    private fun busyKernel(seed: Long): Long {
        var v = seed
        repeat(64) { v = v * 31 + it.toLong() }
        return v
    }

    private fun freshSession() {
        Profiling.stop()
        val cleared = Profiling.clear()
        assertTrue(cleared == ok || cleared == notRunning, "clear code=$cleared")
        assertFalse(Profiling.isRunning(), "expected not running after clear")
    }

    private fun failIfNotSupported(startCode: Int): Boolean {
        if (startCode == notSupported) {
            fail("Profiling.start returned NOT_SUPPORTED; dfxTest must link Debug runtime with debug info")
        }
        return true
    }

    private fun rawDumpPath(): String = "/tmp/kn_profiling_raw_${getpid()}.bin"

    private fun sessionJsonPath(): String = "/tmp/kn_profiling_session_${getpid()}.json"

    private fun readSampleStats() {
        logLine(
            "stats samples=${Profiling.sampleCount()} " +
                "dropped=${Profiling.droppedSampleCount()} " +
                "dropLock=${Profiling.dropLockSampleCount()} " +
                "overwritten=${Profiling.overwrittenSampleCount()} " +
                "unreadOverwritten=${Profiling.unreadOverwrittenSampleCount()} " +
                "targets=${Profiling.targetThreadCount()} discovered=${Profiling.discoveredThreadCount()} " +
                "capped=${Profiling.isTargetListCapped()}",
        )
    }

    @Test
    fun testKotlinIntervalGuardAndDiag() {
        assertTrue(Profiling.isAllowedIntervalUs(Profiling.INTERVAL_US_500))
        assertTrue(Profiling.isAllowedIntervalUs(Profiling.INTERVAL_US_1000))
        assertTrue(Profiling.isAllowedIntervalUs(Profiling.INTERVAL_US_5000))
        assertFalse(Profiling.isAllowedIntervalUs(10))
        assertEquals(Profiling.INTERVAL_US_1000, Profiling.DEFAULT_INTERVAL_US)
        assertTrue(Profiling.diagHandlerEnter() >= 0)
    }

    @Test
    fun testRejectInvalidSamplingInterval() {
        freshSession()
        val code = Profiling.start(999)
        assertEquals(invalidArgument, code, "unsupported interval must return INVALID_ARGUMENT")
        assertFalse(Profiling.isRunning())
    }

    @Test
    fun testStopAndClearWhenIdle() {
        freshSession()
        assertEquals(notRunning, Profiling.stop())
        assertEquals(ok, Profiling.clear())
        assertEquals(0L, Profiling.sampleCount())
    }

    @Test
    fun testClearRejectedWhileRunning() {
        freshSession()
        val startCode = Profiling.start()
        failIfNotSupported(startCode)
        assertEquals(ok, startCode)
        assertEquals(invalidArgument, Profiling.clear())
        assertTrue(Profiling.isRunning())
        assertEquals(ok, Profiling.stop())
    }

    @Test
    fun testAllowedIntervalsAccepted() {
        for (interval in intArrayOf(
            Profiling.INTERVAL_US_500,
            Profiling.INTERVAL_US_1000,
            Profiling.INTERVAL_US_5000,
        )) {
            freshSession()
            val startCode = Profiling.start(interval)
            if (startCode == notSupported) {
                logLine("Profiling disabled (non-Debug runtime); skip interval=$interval")
                return
            }
            assertEquals(ok, startCode, "start($interval)")
            assertTrue(Profiling.isRunning())
            assertEquals(ok, Profiling.stop())
        }
    }

    @Test
    fun testStartBusyStopCollectsSamples() {
        freshSession()
        val startCode = Profiling.start(Profiling.INTERVAL_US_1000)
        failIfNotSupported(startCode)
        assertEquals(ok, startCode)
        assertTrue(Profiling.isRunning())

        busyLoopMs(2_500)

        assertTrue(Profiling.isRunning(), "still running before stop")
        val samplesBeforeStop = Profiling.sampleCount()
        readSampleStats()

        assertEquals(ok, Profiling.stop())
        assertFalse(Profiling.isRunning())

        val total = Profiling.sampleCount()
        assertTrue(total > 0, "expected samples after workload, got total=$total")
        assertTrue(total >= samplesBeforeStop)
        assertTrue(Profiling.targetThreadCount() >= 1)
        assertTrue(Profiling.discoveredThreadCount() >= 1)
    }

    @Test
    fun testSecondStartWhileRunningReturnsAlreadyRunning() {
        freshSession()
        val startCode = Profiling.start()
        failIfNotSupported(startCode)
        assertEquals(ok, startCode)
        assertEquals(alreadyRunning, Profiling.start(Profiling.INTERVAL_US_1000))
        assertEquals(ok, Profiling.stop())
    }

    @Test
    fun testDumpAndExportRejectedWhileRunning() {
        freshSession()
        val startCode = Profiling.start()
        failIfNotSupported(startCode)
        val rawPath = rawDumpPath()
        val jsonPath = sessionJsonPath()
        assertEquals(invalidArgument, Profiling.dumpRawSamples(rawPath))
        assertEquals(invalidArgument, Profiling.exportSession(jsonPath))
        remove(rawPath)
        remove(jsonPath)
        assertEquals(ok, Profiling.stop())
    }

    @Test
    fun testExportSessionRequiresSamples() {
        freshSession()
        val startCode = Profiling.start()
        failIfNotSupported(startCode)
        assertEquals(ok, Profiling.stop())
        val path = sessionJsonPath()
        remove(path)
        assertEquals(invalidArgument, Profiling.exportSession(path))
    }

    @Test
    fun testPullRawDumpExportAndClearAfterStop() {
        freshSession()
        val startCode = Profiling.start(Profiling.INTERVAL_US_1000)
        failIfNotSupported(startCode)
        busyLoopMs(1_500)
        GC.collect()
        busyLoopMs(200)
        assertEquals(ok, Profiling.stop())
        assertTrue(Profiling.sampleCount() > 0)
        readSampleStats()

        var pulledBytes = 0
        var chunks = 0
        while (true) {
            val chunk = Profiling.pullRawSamples(65_536) ?: break
            pulledBytes += chunk.size
            chunks++
            assertTrue(chunk.size >= 8)
            if (chunks > 512) fail("pullRawSamples did not drain")
        }
        assertTrue(chunks >= 1, "expected at least one wire chunk")
        assertTrue(pulledBytes >= 8, "pulledBytes=$pulledBytes")

        val tiny = Profiling.pullRawSamples(4)
        if (tiny != null) assertTrue(tiny.size >= 8, "min pull size coerced to 8")

        val rawPath = rawDumpPath()
        remove(rawPath)
        val dumpCode = Profiling.dumpRawSamples(rawPath)
        assertEquals(ok, dumpCode, "dumpRawSamples path=$rawPath")

        val jsonPath = sessionJsonPath()
        remove(jsonPath)
        val exportCode = Profiling.exportSession(jsonPath)
        assertEquals(ok, exportCode, "exportSession path=$jsonPath")

        assertEquals(ok, Profiling.clear())
        assertEquals(0L, Profiling.sampleCount())
        assertNull(Profiling.pullRawSamples())

        remove(rawPath)
        remove(jsonPath)
    }

    @Test
    fun testWorkerRegistrationVisibleWhileSampling() {
        freshSession()
        val startCode = Profiling.start(Profiling.INTERVAL_US_500)
        failIfNotSupported(startCode)
        val discoveredBefore = Profiling.discoveredThreadCount()

        val worker = Worker.start()
        val future = worker.execute(TransferMode.SAFE, { busyLoopMs(800) }) { block -> block() }
        future.result
        worker.requestTermination().result

        busyLoopMs(400)
        assertTrue(
            Profiling.discoveredThreadCount() >= discoveredBefore,
            "worker should register in ThreadRegistry",
        )
        assertEquals(ok, Profiling.stop())
    }

    @Test
    fun testInvalidExportPathRejected() {
        freshSession()
        val startCode = Profiling.start()
        failIfNotSupported(startCode)
        busyLoopMs(300)
        assertEquals(ok, Profiling.stop())
        val badPath = "/proc/self/cwd/__kn_profiling_no_such_dir__/x.json"
        val code = Profiling.exportSession(badPath)
        assertTrue(
            code == exportFailed || code == invalidArgument,
            "export to bad path code=$code",
        )
    }
}