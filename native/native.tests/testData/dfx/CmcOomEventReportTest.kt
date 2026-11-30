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
// DISABLE_NATIVE: isAppleTarget=true
// DISABLE_NATIVE: targetFamily=LINUX
// DISABLE_NATIVE: targetFamily=MINGW
// DISABLE_NATIVE: targetFamily=ANDROID
// DISABLE_NATIVE: gcType=NOOP
// TARGET_BACKEND: NATIVE
// LIVE_STRESS: requires DFX_OOM_STRESS=1; retains ~1.7GB heap; device needs >=2GB free RAM (else kernel OOM killer).
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlinx.cinterop.ExperimentalForeignApi -Xbinary=gc=cmc -Xallocator=crt

import kotlin.native.runtime.GC
import kotlin.test.*
import kotlinx.cinterop.*
import platform.BasicServicesKit.DeviceInfo.OH_GetSdkApiVersion
import platform.posix.*

/**
 * Live check that CMC reports a HiAppEvent framework memory anomaly (no heap dump) when the Kotlin heap
 * crosses 1536 MiB, see `MaybeReportOomEvent` in CRTAllocator.cpp.
 *
 * Each call to OH_HiAppEvent_ReportFrameworkMemAnomaly logs
 * "HiAppEvent: ReportFrameworkMemAnomaly finished. result=<rc>" (tag KotlinRuntime). The test counts those
 * lines for its own pid in hilog:
 *   - staying below the threshold reports nothing;
 *   - crossing it reports exactly once, even while allocation continues above it;
 *   - dropping below and crossing again reports once more.
 * The second report may be rate-limited by the system (result=-300, one report per minute); this test checks
 * that the runtime calls the API, not that the system accepted it. A command-line test process has no
 * application context, so the system does not persist the event: end-to-end delivery to a
 * HIVIEWDFX/FW_MEM_ANOMALY watcher has to be checked inside an application.
 *
 * Opt-in like [OomMemDumpLiveStressTest]:
 *   hdc shell touch /data/local/tmp/dfx_oom_stress_enable
 *   ./scripts/test-dfx.sh -c CmcOomEventReportTest
 */
@OptIn(
    kotlin.native.runtime.NativeRuntimeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
)
class CmcOomEventReportTest {

    private val stressEnableMarkerFile = "/data/local/tmp/dfx_oom_stress_enable"
    private val ohosOomMinApi = 26
    private val reportLogLine = "HiAppEvent: ReportFrameworkMemAnomaly finished. result="
    private val chunkBytes = 1024 * 1024
    private val belowThresholdMiB = 1000
    private val aboveThresholdMiB = 1700
    private val logWaitMs = 3_000

    private fun logLine(msg: String) = println(msg)

    private fun isOomStressEnabled(): Boolean {
        if (getenv("DFX_OOM_STRESS")?.toKString() == "1") return true
        return access(stressEnableMarkerFile, F_OK) == 0
    }

    private fun sdkApiVersion(): Int = try {
        OH_GetSdkApiVersion()
    } catch (e: Throwable) {
        -1
    }

    /** Report lines logged by this process, e.g. "... 51353 51353 I A0FF00/x.kexe/KotlinRuntime: HiAppEvent: ...". */
    private fun reportResults(): List<String> {
        val pid = getpid().toString()
        val pipe = popen("hilog -x 2>/dev/null", "r") ?: fail("cannot run hilog")
        val results = mutableListOf<String>()
        try {
            memScoped {
                val bufferSize = 4096
                val buffer = allocArray<ByteVar>(bufferSize)
                while (fgets(buffer, bufferSize, pipe) != null) {
                    val line = buffer.toKString()
                    val fields = line.trim().split(Regex("\\s+"))
                    if (fields.size > 2 && fields[2] == pid && line.contains(reportLogLine)) {
                        results.add(line.substringAfter(reportLogLine).trim())
                    }
                }
            }
        } finally {
            pclose(pipe)
        }
        return results
    }

    private fun waitForReportCount(expected: Int): List<String> {
        var results = reportResults()
        var waitedMs = 0
        while (results.size < expected && waitedMs < logWaitMs) {
            usleep(100_000u)
            waitedMs += 100
            results = reportResults()
        }
        return results
    }

    private fun retain(mib: Int, tag: Int): ArrayList<ByteArray> {
        val kept = ArrayList<ByteArray>(mib)
        repeat(mib) { i ->
            kept.add(ByteArray(chunkBytes).also { it[0] = (i + tag).toByte(); it[chunkBytes - 1] = tag.toByte() })
        }
        return kept
    }

    private fun verify(kept: List<ByteArray>, tag: Int) {
        for ((i, a) in kept.withIndex()) {
            assertEquals((i + tag).toByte(), a[0], "payload head corrupted at $i")
            assertEquals(tag.toByte(), a[chunkBytes - 1], "payload tail corrupted at $i")
        }
    }

    /** Drops the retained heap and runs allocations so the CMC slow path observes the lower heap and re-arms. */
    private fun release(kept: ArrayList<ByteArray>) {
        kept.clear()
        GC.collect()
        GC.collect()
        var sink = 0
        repeat(200_000) { sink += ByteArray(64).size }
        assertTrue(sink > 0)
    }

    @Test
    fun testCmcReportsOncePerThresholdCrossing() {
        if (sdkApiVersion() < ohosOomMinApi) {
            logLine("skip: OH_GetSdkApiVersion=${sdkApiVersion()} < $ohosOomMinApi")
            return
        }
        if (!isOomStressEnabled()) {
            logLine("skip: live OOM stress disabled; touch $stressEnableMarkerFile or set DFX_OOM_STRESS=1")
            return
        }
        assertTrue(reportResults().isEmpty(), "no report expected before allocation")

        val below = retain(belowThresholdMiB, 1)
        verify(below, 1)
        assertEquals(emptyList(), waitForReportCount(1), "heap below the threshold must not report")
        release(below)

        val first = retain(aboveThresholdMiB, 2)
        verify(first, 2)
        val afterFirst = waitForReportCount(1)
        logLine("after first crossing: $afterFirst")
        assertEquals(1, afterFirst.size, "crossing the threshold must report once")
        assertEquals("0", afterFirst[0], "first report must be accepted")
        // Keep allocating above the threshold: still one report for this excursion.
        repeat(200) { assertEquals(chunkBytes, ByteArray(chunkBytes).size) }
        assertEquals(1, reportResults().size, "staying above the threshold must not report again")
        release(first)

        val second = retain(aboveThresholdMiB, 3)
        verify(second, 3)
        val afterSecond = waitForReportCount(2)
        logLine("after second crossing: $afterSecond")
        assertEquals(2, afterSecond.size, "crossing again after dropping below must report again")
        release(second)
    }
}
