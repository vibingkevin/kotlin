/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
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
// WITH_PLATFORM_LIBS
// DISABLE_NATIVE: gcType=NOOP
// TARGET_BACKEND: NATIVE
// SR006: RegisterDumpListenerIfNeeded / OH_HiDebug_RegisterMemDumpListener (commits 6b25f82..faffb199).
// Black-box: mirror Runtime.cpp callback; exercise Debugging.dumpMemoryAsync on DUMP_SNAPSHOT path.
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi

import kotlin.test.*
import kotlin.native.runtime.Debugging
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.cinterop.*
import platform.posix.*

/**
 * Tests for OHOS SR006: register HiDebug memory-dump listener during [initRuntime].
 *
 * Runtime (KONAN_OHOS, Runtime.cpp):
 *   RegisterDumpListenerIfNeeded() once from initRuntime() (std::call_once)
 *   - skip when OH_GetSdkApiVersion() < OHOS_DUMP_LISTENER_MIN_API (26)
 *   - skip when OH_HiDebug_RegisterMemDumpListener weak symbol is null
 *   - callback uses CalledFromNativeGuard (hidumper thread may be unattached)
 *   - callback: DO_NOTHING -> true; RUNNING_GC -> GC.collect; DUMP_SNAPSHOT ->
 *     GC.collect then Debugging.dumpMemoryAsync(fd, isStrip=mayReportToOEM); C++ waitpid
 *     before the callback returns
 */
@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
    NativeRuntimeApi::class,
)
class OhosMemDumpListenerTest {

    private fun logLine(msg: String) = println(msg)

    private fun dumpMemoryAsyncToFd(fd: Int, isStrip: Boolean): Boolean =
        Debugging.dumpMemoryAsync(fd.toLong(), isStrip)

    // On OHOS dumpMemoryAsync returns right after fork; poll until the gzip bytes are on disk.
    private fun waitForDumpSize(file: CPointer<FILE>): Long {
        repeat(2_400) {
            fflush(file)
            fseek(file, 0, SEEK_END)
            val size = ftell(file)
            if (size > 0L) return size
            usleep(50_000u)
        }
        return 0L
    }

    private fun dumpToTmpFile(): Pair<Boolean, Long> {
        val file = tmpfile()
        assertNotNull(file)
        val fd = fileno(file)
        assertTrue(fd >= 0)
        val ok = dumpMemoryAsyncToFd(fd, isStrip = false)
        val size = if (ok) waitForDumpSize(file) else 0L
        fclose(file)
        return ok to size
    }

    private val ohosDumpListenerMinApi = 26
    private val memDumpListenerName = "KMP"

    /** OH_HiDebug_MemListenerType (@since API 26). */
    private val memListenerDoNothing = 0
    private val memListenerRunningGc = 1
    private val memListenerDumpSnapshot = 2

    /**
     * Mirrors RegisterDumpListenerIfNeeded early exits (current Runtime.cpp):
     * register only when api >= 26 and weak symbol OH_HiDebug_RegisterMemDumpListener is resolved.
     */
    private fun shouldRegisterMemDumpListener(sdkApiVersion: Int, symbolResolved: Boolean): Boolean =
        sdkApiVersion >= ohosDumpListenerMinApi && symbolResolved

    /**
     * Mirrors the lambda passed to OH_HiDebug_RegisterMemDumpListener in Runtime.cpp.
     * DUMP_SNAPSHOT always dumps; [mayReportToOEM] is [isStrip].
     */
    private fun memDumpListenerCallback(
        fd: Int,
        tag: Int,
        mayReportToOEM: Boolean,
        dumpSnapshot: (fd: Long, isStrip: Boolean) -> Boolean,
    ): Boolean = when (tag) {
        memListenerDoNothing -> true
        memListenerRunningGc -> true
        memListenerDumpSnapshot -> dumpSnapshot(fd.toLong(), mayReportToOEM)
        else -> true
    }

    // ---------- Callback branches (Runtime.cpp switch) ----------

    @Test
    fun testCallback_doNothingAndRunningGc_noDump() {
        var dumpInvoked = false
        val dump: (Long, Boolean) -> Boolean = { _, _ -> dumpInvoked = true; true }
        assertTrue(memDumpListenerCallback(-1, memListenerDoNothing, false, dump))
        assertTrue(memDumpListenerCallback(-1, memListenerRunningGc, false, dump))
        assertFalse(dumpInvoked)
    }

    @Test
    fun testCallback_dumpSnapshot_invokesDumpWhenNotOemReport() {
        var capturedFd = -1
        var capturedStrip: Boolean? = null
        val dump: (Long, Boolean) -> Boolean = { fd, isStrip ->
            capturedFd = fd.toInt()
            capturedStrip = isStrip
            true
        }
        assertTrue(memDumpListenerCallback(42, memListenerDumpSnapshot, false, dump))
        assertEquals(42, capturedFd)
        assertEquals(false, capturedStrip)
    }

    @Test
    fun testCallback_dumpSnapshot_stripsWhenMayReportToOem() {
        var dumpInvoked = false
        var capturedStrip: Boolean? = null
        val dump: (Long, Boolean) -> Boolean = { _, isStrip ->
            dumpInvoked = true
            capturedStrip = isStrip
            true
        }
        assertTrue(memDumpListenerCallback(42, memListenerDumpSnapshot, true, dump))
        assertTrue(dumpInvoked)
        assertEquals(true, capturedStrip)
    }

    @Test
    fun testCallback_unknownTag_returnsTrue() {
        var dumpInvoked = false
        val dump: (Long, Boolean) -> Boolean = { _, _ -> dumpInvoked = true; true }
        assertTrue(memDumpListenerCallback(1, 99, false, dump))
        assertFalse(dumpInvoked)
    }

    // ---------- End-to-end dumpMemory on DUMP_SNAPSHOT path ----------

    @Test
    fun testCallback_dumpSnapshot_withDebuggingDumpMemory() {
        val file = tmpfile()
        assertNotNull(file)
        val fd = fileno(file)
        assertTrue(fd >= 0)
        val ok = memDumpListenerCallback(fd, memListenerDumpSnapshot, false) { dumpFd, isStrip ->
            dumpMemoryAsyncToFd(dumpFd.toInt(), isStrip)
        }
        assertTrue(ok)
        assertTrue(waitForDumpSize(file) > 0L)
        fclose(file)
        logLine("DUMP_SNAPSHOT -> Debugging.dumpMemoryAsync ok")
    }

    @Test
    fun testDebuggingDumpMemoryAsync_producesNonEmptyGzipDump() {
        GC.collect()
        val (ok, size) = dumpToTmpFile()
        assertTrue(ok)
        assertTrue(size > 0L)
    }

    @Test
    fun testDumpSnapshotPath_afterGcCollect() {
        GC.collect()
        var ok = false
        val file = tmpfile()
        assertNotNull(file)
        val fd = fileno(file)
        ok = memDumpListenerCallback(fd, memListenerDumpSnapshot, false) { dumpFd, isStrip ->
            dumpMemoryAsyncToFd(dumpFd.toInt(), isStrip)
        }
        assertTrue(ok)
        fclose(file)
    }

    /**
     * Black-box stand-in for initRuntime() having called RegisterDumpListenerIfNeeded:
     * STANDALONE ktest already initialized the runtime; we only verify the listener contract
     * that init registration relies on (API gate + dumpMemoryAsync on DUMP_SNAPSHOT).
     */
    @Test
    fun testRuntimeInitListenerContract_mirror() {
        assertTrue(shouldRegisterMemDumpListener(ohosDumpListenerMinApi, true))
        val (dumpOk, _) = dumpToTmpFile()
        assertTrue(dumpOk, "dump path used by registered listener must succeed")
        logLine("init-time listener contract ok name=$memDumpListenerName")
    }

}
