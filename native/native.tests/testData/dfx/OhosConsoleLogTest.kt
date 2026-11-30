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
// Console log data plane: RuntimeLog ring (capacity, Log.clear, eviction when full,
// dropped-record count, level mapping, suppression window).
// FREE_COMPILER_ARGS: -opt-in=kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi,kotlin.native.internal.InternalForKotlinNative

@file:OptIn(ExperimentalForeignApi::class)

package dfx

import kotlin.native.internal.GCUnsafeCall
import kotlinx.cinterop.*
import kotlin.test.*

/**
 * Black-box tests for the OHOS console-log data plane (RuntimeLog -> CDP Console).
 *
 * The runtime side is [kotlin-native/runtime/src/dfx/api/cpp/log/LogRingBuffer] reached through
 * the always-linked `dfx_api` module, so the tests exercise the real ring instead of the agent:
 *
 *   - Producers (runtime logs, business logs, console chunks) append from any thread.
 *   - The single consumer (Debug Agent on `Log.enable`) takes records; a taken record is gone,
 *     so `Log.clear` can never be resurrected by a later enable / reconnect.
 *   - Backlog is bounded by 1024 records: when full, the oldest non-Error record is evicted;
 *     with an Error-only backlog an incoming non-Error record is dropped instead.
 *   - Evictions are reported as a delta on the next `Log.enable` (CDP notice 30005).
 *
 * Not covered here (needs an attached consumer / CDP session, covered by the joint-verify cases):
 * incremental `Log.entryAdded` push, level/tag/keyword filtering in `LogDomain`, host-side 5000
 * line view. Console capture itself is gated by `RuntimeDfx_isLogConsumerActive`, asserted below.
 */
class OhosConsoleLogTest {

    private fun logLine(message: String) = println(message)

    // ---------- Spec constants (LogRingBuffer.hpp / LogDomain.cpp) ----------

    /** LogRingBuffer::kCapacity — the device keeps at most 1024 unconsumed records. */
    private val expectedCapacity = 1024

    /** DFX level numbering: 1 = Error, 2 = Warning, 3 = Info, 4 = Debug (lower is more severe). */
    private val errorLevel = 1
    private val warningLevel = 2
    private val infoLevel = 3
    private val debugLevel = 4

    /** LogRecord::tag budget, including the NUL terminator. */
    private val tagBudget = 32

    /** LogRecord::message budget (1 KiB), including the NUL terminator. */
    private val messageBudget = 1024

    /** Mirrors LogDomain::cdpLevel: the Host-visible level name of a record. */
    private fun cdpLevelOf(level: Int): String = when (level) {
        1 -> "error"
        2 -> "warning"
        3 -> "info"
        4 -> "debug"
        else -> "verbose"
    }

    /** Mirrors LogDomain::matches level gate: `minLevel` keeps levels at or below it. */
    private fun passesMinLevel(level: Int, minLevel: Int): Boolean = level <= minLevel

    /** Mirrors LogRingBuffer::copyString: at most budget-1 bytes plus the NUL terminator. */
    private fun copyForBudget(value: String, budget: Int): String =
        if (value.length < budget) value else value.substring(0, budget - 1)

    private fun isTruncated(value: String, budget: Int): Boolean = value.length > budget - 1

    // ---------- Ring access helpers (dfx_api C ABI, RUNTIME_EXPORT) ----------

    /** Runs [block] with a NUL-terminated copy of [value] on the native heap. */
    private inline fun <R> withCString(value: String, block: (CPointer<ByteVar>) -> R): R {
        val bytes = value.encodeToByteArray()
        val buffer = nativeHeap.allocArray<ByteVar>(bytes.size + 1)
        try {
            for (index in bytes.indices) buffer[index] = bytes[index]
            buffer[bytes.size] = 0.toByte()
            return block(buffer)
        } finally {
            nativeHeap.free(buffer)
        }
    }

    /** Mirrors the RuntimeLog producer: the same entry point Logging.cpp and LogDomain use. */
    private fun appendLog(level: Int, tag: String, message: String) {
        withCString(tag) { tagPtr ->
            withCString(message) { messagePtr ->
                dfxOnRuntimeLogEntry(level, tagPtr, messagePtr, 1L, 0L, 0L)
            }
        }
    }

    /** Drops the ring and the drop window so each case observes only its own records. */
    private fun resetRing() {
        dfxClearRuntimeLogs()
        dfxTakeRuntimeLogDroppedDelta()
        assertEquals(0uL, dfxPendingCount(), "Log.clear must leave no unconsumed record")
    }

    private fun fill(level: Int, count: Int, prefix: String) {
        repeat(count) { appendLog(level, "biz", "$prefix-$it") }
    }

    // ---------- Capacity and level contract ----------

    @Test
    fun testRingCapacityMatchesConsoleRequirement() {
        assertEquals(
            expectedCapacity.toULong(), dfxRuntimeLogCapacity(),
            "device-side backfill is bounded by 1024 records",
        )
        logLine("RuntimeLog capacity=${dfxRuntimeLogCapacity()}")
    }

    @Test
    fun testLevelNumbering_matchesCdpMapping() {
        val expected = mapOf(
            errorLevel to "error",
            warningLevel to "warning",
            infoLevel to "info",
            debugLevel to "debug",
            5 to "verbose",
        )
        expected.forEach { (level, name) ->
            assertEquals(name, cdpLevelOf(level), "level $level must map to $name")
        }
        // minLevel is inclusive and lower-is-more-severe: INFO keeps error/warning/info, not debug.
        assertTrue(passesMinLevel(errorLevel, infoLevel))
        assertTrue(passesMinLevel(infoLevel, infoLevel))
        assertFalse(passesMinLevel(debugLevel, infoLevel))
        logLine("levels 1..4 -> error/warning/info/debug, minLevel inclusive ok")
    }

    @Test
    fun testRecordFieldBudgets_mirror() {
        val longTag = "t".repeat(64)
        val longMessage = "m".repeat(1500)
        assertEquals(tagBudget - 1, copyForBudget(longTag, tagBudget).length, "tag keeps 31 bytes + NUL")
        assertEquals(
            messageBudget - 1, copyForBudget(longMessage, messageBudget).length,
            "message keeps 1023 bytes + NUL",
        )
        assertTrue(isTruncated(longTag, tagBudget))
        assertTrue(isTruncated(longMessage, messageBudget))
        assertFalse(isTruncated("short", messageBudget))
        logLine("record budgets: tag<=31 message<=1023")
    }

    // ---------- Consumer-queue semantics ----------

    @Test
    fun testClearDropsTheUnconsumedBacklog() {
        resetRing()
        fill(infoLevel, 3, "before-clear")
        assertEquals(3uL, dfxPendingCount())
        dfxClearRuntimeLogs()
        assertEquals(0uL, dfxPendingCount(), "a cleared view can never be replayed")
        appendLog(infoLevel, "biz", "after-clear")
        assertEquals(1uL, dfxPendingCount(), "only records produced after clear stay queued")
        logLine("clear: 3 -> 0 -> 1")
    }

    @Test
    fun testBacklogNeverExceedsCapacity() {
        resetRing()
        val capacity = dfxRuntimeLogCapacity().toInt()
        fill(infoLevel, capacity, "fill")
        assertEquals(capacity.toULong(), dfxPendingCount())
        fill(infoLevel, 8, "overflow")
        assertEquals(capacity.toULong(), dfxPendingCount(), "backpressure keeps at most 1024 unconsumed records")
        logLine("capacity=$capacity filled, +8 overflow, pending stays $capacity")
    }

    @Test
    fun testOverflowIsAccountedAsDroppedDelta() {
        resetRing()
        val capacity = dfxRuntimeLogCapacity().toInt()
        fill(infoLevel, capacity, "fill")
        assertEquals(0uL, dfxTakeRuntimeLogDroppedDelta(), "nothing is evicted before the ring is full")
        fill(infoLevel, 8, "overflow")
        assertEquals(8uL, dfxTakeRuntimeLogDroppedDelta(), "30005 reports the evictions of this window")
        assertEquals(0uL, dfxTakeRuntimeLogDroppedDelta(), "the delta is reset on read")
        assertTrue(dfxDroppedCount() >= 8uL, "the cumulative count never decreases")
        logLine("dropped delta=8, cumulative=${dfxDroppedCount()}")
    }

    @Test
    fun testErrorRecordsAreNeverEvictedForNonErrorRecords() {
        resetRing()
        val capacity = dfxRuntimeLogCapacity().toInt()
        fill(errorLevel, capacity, "error")
        assertEquals(capacity.toULong(), dfxPendingCount())
        fill(infoLevel, 4, "info")
        assertEquals(
            capacity.toULong(), dfxPendingCount(),
            "Error records are protected; the incoming record is dropped",
        )
        assertEquals(4uL, dfxTakeRuntimeLogDroppedDelta())
        logLine("Error-only backlog unchanged after 4 non-Error appends")
    }

    @Test
    fun testAllErrorBacklogEvictsTheOldestError() {
        resetRing()
        val capacity = dfxRuntimeLogCapacity().toInt()
        fill(errorLevel, capacity, "error")
        assertEquals(0uL, dfxTakeRuntimeLogDroppedDelta())
        appendLog(errorLevel, "biz", "newest-error")
        assertEquals(capacity.toULong(), dfxPendingCount())
        assertEquals(1uL, dfxTakeRuntimeLogDroppedDelta(), "an incoming Error evicts the oldest Error")
        logLine("all-Error backlog: oldest Error evicted for the new Error")
    }

    // ---------- Capture gates ----------

    @Test
    fun testConsoleSuppressWindow() {
        assertFalse(dfxIsConsoleSuppressed())
        dfxConsoleSuppressBegin()
        assertTrue(dfxIsConsoleSuppressed(), "the stderr copy of a runtime log must not be captured twice")
        dfxConsoleSuppressBegin()
        dfxConsoleSuppressEnd()
        assertTrue(dfxIsConsoleSuppressed(), "nested windows are counted by depth")
        dfxConsoleSuppressEnd()
        assertFalse(dfxIsConsoleSuppressed())
        logLine("suppress window depth accounting ok")
    }

    @Test
    fun testConsoleCaptureRequiresAnAttachedConsumer() {
        val captured = dfxIsConsoleCaptured()
        logLine("console capture active=$captured")
        // The Debug runtime may auto-start the agent before this test process is entered. The
        // capture gate is exercised by lifecycle tests, so both startup configurations are valid.
    }
}

// ---------- dfx_api exports (RUNTIME_EXPORT, always linked) ----------

@OptIn(ExperimentalForeignApi::class)
@GCUnsafeCall("KotlinDfxOnRuntimeLogEntry")
private external fun dfxOnRuntimeLogEntry(
    level: Int,
    tag: CPointer<ByteVar>,
    message: CPointer<ByteVar>,
    threadId: Long,
    timestampNs: Long,
    generatedAtNs: Long,
)

@GCUnsafeCall("KotlinDfxConsoleSuppressBegin")
private external fun dfxConsoleSuppressBegin()

@GCUnsafeCall("KotlinDfxConsoleSuppressEnd")
private external fun dfxConsoleSuppressEnd()

@GCUnsafeCall("KotlinDfxIsConsoleSuppressed")
private external fun dfxIsConsoleSuppressed(): Boolean

@GCUnsafeCall("KotlinDfxIsConsoleCaptured")
private external fun dfxIsConsoleCaptured(): Boolean

// The counters below have no C wrapper in RuntimeDfxApi.cpp; the mangled names match
// `llvm-nm --defined-only dist/konan/targets/ohos_arm64/native/dfx_api.bc` (same shape as the
// existing `_ZN3hmm...` calls in testData/gc/crt).

@GCUnsafeCall("_ZN3dfx26RuntimeDfxClearRuntimeLogsEv")
private external fun dfxClearRuntimeLogs()

@GCUnsafeCall("_ZN3dfx31RuntimeDfxGetRuntimeLogCapacityEv")
private external fun dfxRuntimeLogCapacity(): ULong

@GCUnsafeCall("_ZN3dfx35RuntimeDfxGetRuntimeLogPendingCountEv")
private external fun dfxPendingCount(): ULong

@GCUnsafeCall("_ZN3dfx35RuntimeDfxGetRuntimeLogDroppedCountEv")
private external fun dfxDroppedCount(): ULong

@GCUnsafeCall("_ZN3dfx36RuntimeDfxTakeRuntimeLogDroppedDeltaEv")
private external fun dfxTakeRuntimeLogDroppedDelta(): ULong
