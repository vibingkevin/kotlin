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
// WITH_PLATFORM_LIBS
// DISABLE_NATIVE: gcType=NOOP
// TARGET_BACKEND: NATIVE
// SR007: KMPLeak CDP domain contract (pure logic, no device): the six KMPLeak.* methods, the
// leakcanary record shapes the domain forwards, the bounded pending/history queue behind them,
// the KMPLeak.leakDetected event (at most 16 records per round, overflow stays queued) and
// triggerHeapDump routing into KMPHeap.takeHeapDump (-32000 + dfxCode 20005 while in progress).
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi

package dfx


import kotlin.test.*

// ---------- Contract constants (KMPLeakDomain.cpp / CdpDomain.h) ----------

private const val DOMAIN_PREFIX = "KMPLeak"
private const val METHOD_ENABLE = "KMPLeak.enable"
private const val METHOD_DISABLE = "KMPLeak.disable"
private const val METHOD_GET_RECORDS = "KMPLeak.getRecords"
private const val METHOD_CLEAR = "KMPLeak.clear"
private const val METHOD_EXPORT_JSON = "KMPLeak.exportJson"
private const val METHOD_TRIGGER_HEAP_DUMP = "KMPLeak.triggerHeapDump"
private const val EVENT_LEAK_DETECTED = "KMPLeak.leakDetected"

// dfx::leak control ops shared with LeakCdpBridge.handleControlOp.
private const val CONTROL_START = 1
private const val CONTROL_STOP = 0
private const val CONTROL_CLEAR = 2

// CdpDomain.h: JSON-RPC transport code and the DFX business code next to it.
private const val CODE_SERVER_ERROR = -32000
private const val DUMP_ALREADY_IN_PROGRESS = 20005
private const val IN_PROGRESS_MESSAGE = "heap dump already in progress"
private const val IN_PROGRESS_DETAIL = "{\"reason\":\"dump-in-progress\"}"

// KMPLeakDomain.cpp / RuntimeDfxLeakApi.cpp: one event round pushes at most 16 of the queued
// records (the rest waits for the next round), and the queue/history are bounded to 256 entries.
private const val MAX_RECORDS_PER_EVENT = 16
private const val MAX_QUEUED_RECORDS = 256

// KMPLeakDomain.cpp: exact reason returned by enable when the app-side bridge is not installed.
private const val UNSUPPORTED_REASON =
    "LeakCanary.start() not called by the app; records will be forwarded once the app starts monitoring"

// KMPHeapDomain.cpp: the sandbox temp directory used when `dir` is absent or empty.
private const val DEFAULT_DUMP_DIR = "/data/storage/el2/base/haps/entry/temp"

// ---------- Mirrors of the JSON writers (CdpDomain.h, KMPLeakDomain.cpp) ----------

/** Mirrors `DfxEscapeJsonValue` of CdpDomain.cpp. */
private fun jsonEscape(value: String): String = buildString {
    for (ch in value) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else ->
                if (ch.code < 0x20) {
                    append("\\u00")
                    append("0123456789abcdef"[(ch.code shr 4) and 0x0F])
                    append("0123456789abcdef"[ch.code and 0x0F])
                } else {
                    append(ch)
                }
        }
    }
}

/** Mirrors `OkResponse` of KMPLeakDomain.cpp / KMPHeapDomain.cpp. */
private fun okResponse(id: Int, resultJson: String) = "{\"id\":$id,\"result\":$resultJson}"

/** Mirrors `DfxError` of CdpDomain.h: transport code in error.code, business code in data.dfxCode. */
private fun dfxError(id: Int, code: Int, message: String, dfxCode: Int, detailJson: String) =
    "{\"id\":$id,\"error\":{\"code\":$code,\"message\":\"" + jsonEscape(message) + "\"," +
        "\"data\":{\"dfxCode\":$dfxCode,\"detail\":$detailJson}}}"

/**
 * Mirrors the payload LeakCdpBridge.publishLeak (libraries/leakcanary, ohosMain) pushes through
 * DfxLeakBridge.publishLeakRecord, field order included. The domain never re-serializes a record;
 * it concatenates the string it polled from the runtime queue, so this is the exact record the
 * panel receives in records[].
 *
 * The panel's tag is carried as `holder` (`LeakObjectInfo.tag`), the object it locates in the
 * kdump is `objectAddress`, and the dump state is `kdumpStatus` (OK/PENDING/FAILED). `buildId`
 * is not part of a leak record: it is delivered by KMPHeap.dumpDone for the same kdumpPath.
 */
private fun leakRecord(
    className: String = "com.example.Foo",
    holder: String = "tag-1",
    stableRefId: Long? = 7L,
    objectAddress: Long? = 4096L,
    kdumpPath: String? = "/data/storage/el2/base/haps/entry/files/leak.kdump",
    kdumpStatus: String? = "OK",
    leakPoint: Pair<String, Int>? = "Foo.kt" to 12,
    chain: String? = "Root -> Foo",
    watchStack: List<Triple<String, String, Int>> = listOf(Triple("com.example.Foo.onCreate", "Foo.kt", 12)),
    watchStackPcs: List<Long> = listOf(4096L, 8192L),
): String = buildString {
    append("{\"kind\":\"leak\"")
    append(",\"className\":\"").append(jesc(className)).append('"')
    append(",\"holder\":\"").append(jesc(holder)).append('"')
    append(",\"stableRefId\":").append(stableRefId?.toString() ?: "null")
    append(",\"objectAddress\":").append(objectAddress?.toString() ?: "null")
    append(",\"kdumpPath\":").append(kdumpPath?.let { "\"" + jesc(it) + "\"" } ?: "null")
    append(",\"kdumpStatus\":").append(kdumpStatus?.let { "\"" + it + "\"" } ?: "null")
    append(",\"leakPoint\":").append(
        leakPoint?.let { "{\"file\":\"" + jesc(it.first) + "\",\"line\":" + it.second + "}" } ?: "null",
    )
    append(",\"chain\":").append(chain?.let { "\"" + jesc(it) + "\"" } ?: "null")
    append(",\"watchStack\":[").append(
        watchStack.take(MAX_RECORDS_PER_EVENT).joinToString(",") {
            "{\"functionName\":\"" + jesc(it.first) + "\",\"file\":\"" + jesc(it.second) +
                "\",\"line\":" + it.third + "}"
        },
    ).append(']')
    append(",\"watchStackPcs\":[").append(
        watchStackPcs.take(MAX_RECORDS_PER_EVENT).joinToString(","),
    ).append(']')
    append('}')
}

/** Mirrors LeakCdpBridge.publishUndisposed: the StableRef-not-disposed variant of the record. */
private fun undisposedRecord(
    className: String = "com.example.Old",
    stableRefId: Long = 12L,
    ageMs: Long = 60_000L,
    reason: String = "not disposed before lifecycle destroy",
    watchStackPcs: List<Long> = listOf(48L),
): String = buildString {
    append("{\"kind\":\"undisposed\"")
    append(",\"className\":\"").append(jesc(className)).append('"')
    append(",\"stableRefId\":").append(stableRefId)
    append(",\"ageMs\":").append(ageMs)
    append(",\"objectAddress\":null,\"kdumpPath\":null,\"kdumpStatus\":null")
    append(",\"reason\":\"").append(jesc(reason)).append('"')
    append(",\"leakPoint\":null,\"chain\":null,\"watchStack\":[]")
    append(",\"watchStackPcs\":[").append(
        watchStackPcs.take(MAX_RECORDS_PER_EVENT).joinToString(","),
    ).append(']')
    append('}')
}

/** Mirrors `jesc` of LeakCdpBridge.kt (a subset of the C++ writer: no \b/\f/\u00XX escapes). */
private fun jesc(value: String): String = buildString {
    for (c in value) {
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
    }
}

// ---------- Mirrors of the runtime leak queue (RuntimeDfxLeakApi.cpp) ----------

/**
 * The `dfx::leak` record store:
 *  - `pending` is drained by KMPLeak.leakDetected, `history` is what getRecords/exportJson render;
 *  - both are bounded to MAX_QUEUED_RECORDS and drop the oldest entry when full;
 *  - publishing a null/empty record is ignored.
 */
private class LeakQueueMirror {
    private val pending = ArrayDeque<String>()
    private val history = ArrayDeque<String>()

    fun pendingCount(): Int = pending.size

    fun publish(record: String) {
        if (record.isEmpty()) return
        if (pending.size >= MAX_QUEUED_RECORDS) pending.removeFirst()
        if (history.size >= MAX_QUEUED_RECORDS) history.removeFirst()
        pending.addLast(record)
        history.addLast(record)
    }

    fun poll(): String? = pending.removeFirstOrNull()

    /** Mirrors SnapshotLeakRecords: renders the history as `[<record>,...]` without consuming it. */
    fun snapshot(): String = history.joinToString(",", prefix = "[", postfix = "]")

    fun snapshotCount(): Int = history.size

    fun clear() {
        pending.clear()
        history.clear()
    }
}

/** Mirrors the KMPHeap half of takeHeapDump that triggerHeapDump is routed into. */
private class HeapDomainMirror {
    var dumpRunning = false
        private set
    var lastDir: String? = null
        private set
    val calls = mutableListOf<Pair<Int, String>>()

    fun handle(method: String, id: Int, params: String): String? {
        if (method != "KMPHeap.takeHeapDump") return null
        calls += id to params
        if (dumpRunning) {
            return dfxError(id, CODE_SERVER_ERROR, IN_PROGRESS_MESSAGE, DUMP_ALREADY_IN_PROGRESS, IN_PROGRESS_DETAIL)
        }
        dumpRunning = true
        lastDir = dumpDirOf(params)
        return okResponse(id, "{\"accepted\":true}")
    }

    /** The worker finished; the next dump is accepted again. */
    fun finishDump() {
        dumpRunning = false
    }
}

/** Mirrors the `dir` extraction of KMPHeapDomain.cpp (default on missing/non-string/empty). */
private fun dumpDirOf(paramsJson: String): String {
    val key = "\"dir\":"
    val pos = paramsJson.indexOf(key)
    if (pos < 0) return DEFAULT_DUMP_DIR
    var start = pos + key.length
    while (start < paramsJson.length && paramsJson[start].isWhitespace()) start++
    if (start >= paramsJson.length || paramsJson[start] != '"') return DEFAULT_DUMP_DIR
    val end = paramsJson.indexOf('"', start + 1)
    if (end < 0) return DEFAULT_DUMP_DIR
    val dir = paramsJson.substring(start + 1, end)
    return if (dir.isEmpty()) DEFAULT_DUMP_DIR else dir
}

// ---------- Mirror of KMPLeakDomain.cpp ----------

private class LeakDomainMirror(
    private val queue: LeakQueueMirror,
    private val heap: HeapDomainMirror,
    controlInstalled: Boolean,
) {
    var controlInstalled = controlInstalled
    val controlOps = mutableListOf<Int>()
    /** Events the domain handed to the session as (method, params) pairs. */
    val events = mutableListOf<Pair<String, String>>()
    var subscribed = false
        private set

    fun handle(method: String, id: Int, params: String = "{}"): String? = when (method) {
        METHOD_ENABLE -> {
            // Monitoring lives in the app: the domain only forwards the start op when the bridge
            // was installed, but it subscribes either way (records can still be forwarded later).
            subscribed = true
            if (controlInstalled) {
                controlOps += CONTROL_START
                okResponse(id, "{\"supported\":true,\"monitoringStarted\":true}")
            } else {
                okResponse(
                    id,
                    "{\"supported\":false,\"monitoringStarted\":false," +
                        "\"unsupportedReason\":\"$UNSUPPORTED_REASON\"}",
                )
            }
        }

        METHOD_DISABLE -> {
            if (controlInstalled) controlOps += CONTROL_STOP
            subscribed = false
            okResponse(id, "{}")
        }

        // Both readers render the same non-consuming history snapshot.
        METHOD_GET_RECORDS -> okResponse(id, "{\"records\":" + queue.snapshot() + "}")

        METHOD_CLEAR -> {
            if (controlInstalled) controlOps += CONTROL_CLEAR
            queue.clear()
            okResponse(id, "{\"cleared\":true}")
        }

        METHOD_EXPORT_JSON -> okResponse(id, "{\"json\":" + queue.snapshot() + "}")

        // Routed in-process to the KMPHeap domain; KMPLeak adds no state of its own here.
        METHOD_TRIGGER_HEAP_DUMP -> heap.handle("KMPHeap.takeHeapDump", id, params)

        else -> null
    }

    /** One poll round: at most one KMPLeak.leakDetected event with up to 16 queued records. */
    fun publishPending() {
        if (!subscribed) return
        val batch = mutableListOf<String>()
        while (batch.size < MAX_RECORDS_PER_EVENT) {
            batch += queue.poll() ?: break
        }
        if (batch.isEmpty()) return
        events += EVENT_LEAK_DETECTED to "{\"records\":[" + batch.joinToString(",") + "]}"
    }

    /** Mirrors CdpSession::SendEvent, which wraps params into the CDP event envelope. */
    fun eventEnvelopes(): List<String> =
        events.map { "{\"method\":\"${it.first}\",\"params\":${it.second}}" }
}

private class Fixture(controlInstalled: Boolean = false) {
    val queue = LeakQueueMirror()
    val heap = HeapDomainMirror()
    val domain = LeakDomainMirror(queue, heap, controlInstalled)
}

/**
 * Black-box tests for SR007 `KMPLeakDomain` (the CDP domain behind `KMPLeak.*`).
 *
 * The domain itself is C++ and only reachable over WebSocket, which a standalone test binary
 * cannot assume to be running, so the tests pin the contract at the two observable boundaries,
 * exactly like OhosKmpHeapDomainTest does for SR004:
 *
 *  1. Every method surface and response JSON is mirrored from `KMPLeakDomain.cpp` /
 *     `CdpDomain.h` and checked literally: ids preserved, `supported`/`monitoringStarted`/
 *     `unsupportedReason` on enable, empty results for disable, `records[]` / `json[]` for the
 *     readers, `cleared:true`, and the `-32000` + `data.dfxCode 20005` rejection with its
 *     `data.detail` object while a heap dump is in progress.
 *  2. The record pipeline is modelled from `RuntimeDfxLeakApi.cpp` (bounded pending + history,
 *     drop-oldest at 256) and `LeakCdpBridge.kt` (the JSON the app publishes, field by field), so
 *     the batching rule of `KMPLeak.leakDetected` (<= 16 records per round, overflow stays queued
 *     and keeps FIFO order) and the "records survive disable/clear semantics" rules are testable
 *     without a device.
 *
 * Pure logic only: no sleeps, no network, no device calls.
 */
class OhosKmpLeakDomainTest {

    // ---------- Method surface ----------

    @Test
    fun testDomainMethodSurface() {
        val handled = setOf(
            METHOD_ENABLE,
            METHOD_DISABLE,
            METHOD_GET_RECORDS,
            METHOD_CLEAR,
            METHOD_EXPORT_JSON,
            METHOD_TRIGGER_HEAP_DUMP,
        )
        assertEquals(6, handled.size)
        assertEquals(
            setOf(
                "KMPLeak.enable",
                "KMPLeak.disable",
                "KMPLeak.getRecords",
                "KMPLeak.clear",
                "KMPLeak.exportJson",
                "KMPLeak.triggerHeapDump",
            ),
            handled,
        )
        assertTrue(handled.all { it.startsWith("$DOMAIN_PREFIX.") })

        val fixture = Fixture()
        // Unknown methods fall through to the session dispatcher (-32601 Method not found), and the
        // leak domain answers only KMPLeak.*: KMPHeap.* is routed to, never handled locally.
        assertNull(fixture.domain.handle("KMPLeak.getStatus", 1))
        assertNull(fixture.domain.handle("KMPHeap.takeHeapDump", 2))
        assertNull(fixture.domain.handle("KMPLeak", 3))
    }

    // ---------- enable ----------

    @Test
    fun testEnableWithoutBridgeReportsUnsupportedReason() {
        val fixture = Fixture(controlInstalled = false)
        val response = fixture.domain.handle(METHOD_ENABLE, 3)!!
        assertEquals(
            "{\"id\":3,\"result\":{\"supported\":false,\"monitoringStarted\":false," +
                "\"unsupportedReason\":\"$UNSUPPORTED_REASON\"}}",
            response,
        )
        assertTrue(response.contains("\"supported\":false"))
        assertTrue(response.contains("\"monitoringStarted\":false"))
        assertTrue(response.contains("\"unsupportedReason\":\"$UNSUPPORTED_REASON\""))
        assertFalse(response.contains("\"supported\":true"))
        // No control callback exists, so no op is invoked, but the panel is still subscribed.
        assertTrue(fixture.domain.controlOps.isEmpty())
        assertTrue(fixture.domain.subscribed)
    }

    @Test
    fun testEnableWithBridgeStartsMonitoring() {
        val fixture = Fixture(controlInstalled = true)
        assertEquals(
            "{\"id\":4,\"result\":{\"supported\":true,\"monitoringStarted\":true}}",
            fixture.domain.handle(METHOD_ENABLE, 4),
        )
        assertEquals(listOf(CONTROL_START), fixture.domain.controlOps)
        assertTrue(fixture.domain.subscribed)
    }

    @Test
    fun testEnableSubscribesEvenWhenUnsupported() {
        // The "records will be forwarded once the app starts monitoring" half of the reason: the
        // domain subscribes on enable regardless of the bridge, so already-published records flow.
        val fixture = Fixture(controlInstalled = false)
        val records = List(2) { leakRecord(className = "com.example.Sub$it") }
        records.forEach { fixture.queue.publish(it) }
        fixture.domain.handle(METHOD_ENABLE, 5)
        fixture.domain.publishPending()
        assertEquals(1, fixture.domain.events.size)
        assertEquals(
            "{\"records\":[" + records.joinToString(",") + "]}",
            fixture.domain.events.single().second,
        )
    }

    // ---------- disable ----------

    @Test
    fun testDisableReturnsEmptyResultAndKeepsExistingRecords() {
        val fixture = Fixture()
        val records = listOf(leakRecord(className = "com.example.A"), undisposedRecord(className = "com.example.B"))
        records.forEach { fixture.queue.publish(it) }
        fixture.domain.handle(METHOD_ENABLE, 6)

        assertEquals("{\"id\":7,\"result\":{}}", fixture.domain.handle(METHOD_DISABLE, 7))
        assertFalse(fixture.domain.subscribed)
        assertFalse(fixture.domain.handle(METHOD_DISABLE, 8)!!.contains("\"error\""))

        // Nothing was pushed before disable, but the history is untouched: records produced before
        // (or while) monitoring was off stay queryable.
        assertEquals(0, fixture.domain.events.size)
        assertEquals(
            "{\"id\":9,\"result\":{\"records\":[" + records.joinToString(",") + "]}}",
            fixture.domain.handle(METHOD_GET_RECORDS, 9),
        )
        assertEquals(
            "{\"id\":10,\"result\":{\"json\":[" + records.joinToString(",") + "]}}",
            fixture.domain.handle(METHOD_EXPORT_JSON, 10),
        )
        // While disabled, poll rounds do not consume the queue.
        fixture.domain.publishPending()
        assertEquals(0, fixture.domain.events.size)
        assertEquals(2, fixture.queue.pendingCount())
    }

    @Test
    fun testDisableInvokesStopOpOnlyWhenBridgeInstalled() {
        val installed = Fixture(controlInstalled = true)
        installed.domain.handle(METHOD_ENABLE, 1)
        installed.domain.handle(METHOD_DISABLE, 2)
        assertEquals(listOf(CONTROL_START, CONTROL_STOP), installed.domain.controlOps)

        val absent = Fixture(controlInstalled = false)
        absent.domain.handle(METHOD_ENABLE, 3)
        absent.domain.handle(METHOD_DISABLE, 4)
        assertTrue(absent.domain.controlOps.isEmpty())
    }

    // ---------- getRecords ----------

    @Test
    fun testLeakRecordShape() {
        // Pins LeakCdpBridge.publishLeak field by field. `holder` is LeakObjectInfo.tag (the panel
        // tag), `objectAddress` locates the object in the kdump, `kdumpStatus` is OK/PENDING/FAILED.
        val record = leakRecord()
        assertEquals(
            "{\"kind\":\"leak\",\"className\":\"com.example.Foo\",\"holder\":\"tag-1\",\"stableRefId\":7," +
                "\"objectAddress\":4096," +
                "\"kdumpPath\":\"/data/storage/el2/base/haps/entry/files/leak.kdump\"," +
                "\"kdumpStatus\":\"OK\",\"leakPoint\":{\"file\":\"Foo.kt\",\"line\":12}," +
                "\"chain\":\"Root -> Foo\"," +
                "\"watchStack\":[{\"functionName\":\"com.example.Foo.onCreate\",\"file\":\"Foo.kt\"," +
                "\"line\":12}],\"watchStackPcs\":[4096,8192]}",
            record,
        )
        val requiredFields = listOf(
            "\"kind\":\"leak\"",
            "\"className\":\"com.example.Foo\"",
            "\"holder\":\"tag-1\"",
            "\"stableRefId\":7",
            "\"objectAddress\":4096",
            "\"kdumpPath\":\"/data/storage/el2/base/haps/entry/files/leak.kdump\"",
            "\"kdumpStatus\":\"OK\"",
            "\"leakPoint\":{\"file\":\"Foo.kt\",\"line\":12}",
            "\"chain\":\"Root -> Foo\"",
            "\"watchStack\":[",
            "\"watchStackPcs\":[4096,8192]",
        )
        for (field in requiredFields) {
            assertTrue(record.contains(field), "leak record must carry $field; got $record")
        }
        // No inferred/default fields: a record without them writes JSON null, it does not drop keys.
        val bare = leakRecord(stableRefId = null, objectAddress = null, kdumpPath = null, kdumpStatus = null,
            leakPoint = null, chain = null)
        assertTrue(bare.contains("\"stableRefId\":null"))
        assertTrue(bare.contains("\"objectAddress\":null"))
        assertTrue(bare.contains("\"kdumpPath\":null"))
        assertTrue(bare.contains("\"kdumpStatus\":null"))
        assertTrue(bare.contains("\"leakPoint\":null"))
        assertTrue(bare.contains("\"chain\":null"))
    }

    @Test
    fun testUndisposedRecordShape() {
        val record = undisposedRecord()
        assertEquals(
            "{\"kind\":\"undisposed\",\"className\":\"com.example.Old\",\"stableRefId\":12," +
                "\"ageMs\":60000,\"objectAddress\":null,\"kdumpPath\":null,\"kdumpStatus\":null," +
                "\"reason\":\"not disposed before lifecycle destroy\",\"leakPoint\":null,\"chain\":null," +
                "\"watchStack\":[],\"watchStackPcs\":[48]}",
            record,
        )
        // An undisposed StableRef never has a dump: the three dump fields stay null.
        assertTrue(record.contains("\"kind\":\"undisposed\""))
        assertTrue(record.contains("\"reason\":\"not disposed before lifecycle destroy\""))
        assertTrue(record.contains("\"ageMs\":60000"))
        assertTrue(record.contains("\"objectAddress\":null"))
        assertTrue(record.contains("\"kdumpStatus\":null"))
    }

    @Test
    fun testRecordStacksAreCappedAtSixteenFrames() {
        val stack = List(20) { Triple("fn$it", "File.kt", it) }
        val pcs = List(20) { it.toLong() }
        val record = leakRecord(watchStack = stack, watchStackPcs = pcs)
        assertEquals(16, Regex("\"functionName\"").findAll(record).count())
        assertTrue(record.contains("\"watchStackPcs\":[" + (0 until 16).joinToString(",") + "]"))
    }

    @Test
    fun testGetRecordsReturnsSnapshotWithFields() {
        val fixture = Fixture()
        val leak = leakRecord(className = "com.example.Foo", holder = "tag-1")
        val undisposed = undisposedRecord(className = "com.example.Old")
        fixture.queue.publish(leak)
        fixture.queue.publish(undisposed)

        val response = fixture.domain.handle(METHOD_GET_RECORDS, 11)!!
        assertEquals("{\"id\":11,\"result\":{\"records\":[$leak,$undisposed]}}", response)
        assertTrue(response.contains("\"records\":[{"))
        assertTrue(response.contains("\"kind\":\"leak\""))
        assertTrue(response.contains("\"className\":\"com.example.Foo\""))
        assertTrue(response.contains("\"holder\":\"tag-1\""))
        assertTrue(response.contains("\"objectAddress\":4096"))
        assertTrue(response.contains("\"kdumpStatus\":\"OK\""))
        // The domain forwards the app-record byte-for-byte: same history, same field order.
        assertEquals("[$leak,$undisposed]", fixture.queue.snapshot())
    }

    @Test
    fun testGetRecordsIsNonConsumingAndMatchesExportJson() {
        val fixture = Fixture()
        val records = List(3) { leakRecord(className = "com.example.R$it", holder = "tag-$it") }
        records.forEach { fixture.queue.publish(it) }
        val expectedRecords = "[" + records.joinToString(",") + "]"

        val first = fixture.domain.handle(METHOD_GET_RECORDS, 12)!!
        val second = fixture.domain.handle(METHOD_GET_RECORDS, 13)!!
        assertEquals("{\"id\":12,\"result\":{\"records\":$expectedRecords}}", first)
        assertEquals(
            "{\"id\":13,\"result\":{\"records\":$expectedRecords}}",
            second,
            "getRecords must not consume the records it renders",
        )
        assertEquals(3, fixture.queue.pendingCount())

        // exportJson renders the same source, so the two readers agree on the array.
        assertEquals(
            "{\"id\":14,\"result\":{\"json\":$expectedRecords}}",
            fixture.domain.handle(METHOD_EXPORT_JSON, 14),
        )

        // Draining the pending queue for events does not shrink the history behind getRecords.
        fixture.domain.handle(METHOD_ENABLE, 15)
        fixture.domain.publishPending()
        assertEquals(0, fixture.queue.pendingCount())
        assertEquals("{\"id\":16,\"result\":{\"records\":$expectedRecords}}",
            fixture.domain.handle(METHOD_GET_RECORDS, 16))
    }

    @Test
    fun testGetRecordsAndExportJsonAreEmptyArraysWhenNothingWasPublished() {
        val fixture = Fixture()
        assertEquals("{\"id\":1,\"result\":{\"records\":[]}}", fixture.domain.handle(METHOD_GET_RECORDS, 1))
        assertEquals("{\"id\":2,\"result\":{\"json\":[]}}", fixture.domain.handle(METHOD_EXPORT_JSON, 2))
    }

    @Test
    fun testExportJsonIsAJsonArrayShape() {
        val fixture = Fixture()
        val records = listOf(leakRecord(className = "com.example.One"))
        records.forEach { fixture.queue.publish(it) }
        val response = fixture.domain.handle(METHOD_EXPORT_JSON, 17)!!
        assertEquals("{\"id\":17,\"result\":{\"json\":[" + records.joinToString(",") + "]}}", response)
        assertTrue(response.contains("\"json\":[{"), "exportJson must be an array of records")
        assertTrue(response.endsWith("]}}"))
        assertFalse(response.contains("\"json\":{\""), "exportJson must not wrap the records in an object")
    }

    // ---------- clear ----------

    @Test
    fun testClearDropsPendingAndHistory() {
        val fixture = Fixture(controlInstalled = true)
        fixture.domain.handle(METHOD_ENABLE, 20)
        repeat(5) { fixture.queue.publish(leakRecord(className = "com.example.Old$it")) }
        fixture.domain.publishPending() // drains the pending queue into one event
        assertEquals(0, fixture.queue.pendingCount())
        repeat(2) { fixture.queue.publish(leakRecord(className = "com.example.Pending$it")) }
        assertEquals(7, fixture.queue.snapshotCount())

        assertEquals("{\"id\":21,\"result\":{\"cleared\":true}}", fixture.domain.handle(METHOD_CLEAR, 21))
        assertEquals(listOf(CONTROL_START, CONTROL_CLEAR), fixture.domain.controlOps)
        assertEquals(0, fixture.queue.pendingCount(), "clear must drop the pending queue")
        assertEquals(0, fixture.queue.snapshotCount(), "clear must drop the visible history")
        assertEquals("{\"id\":22,\"result\":{\"records\":[]}}", fixture.domain.handle(METHOD_GET_RECORDS, 22))
        assertEquals("{\"id\":23,\"result\":{\"json\":[]}}", fixture.domain.handle(METHOD_EXPORT_JSON, 23))

        // The domain keeps working after clear: the next record is the first of a new history.
        val fresh = leakRecord(className = "com.example.Fresh")
        fixture.queue.publish(fresh)
        assertEquals("{\"id\":24,\"result\":{\"records\":[$fresh]}}",
            fixture.domain.handle(METHOD_GET_RECORDS, 24))
    }

    @Test
    fun testClearWithoutBridgeStillClears() {
        // clear() must not depend on the control callback: it always resets the runtime queue.
        val fixture = Fixture(controlInstalled = false)
        fixture.queue.publish(leakRecord())
        fixture.domain.handle(METHOD_CLEAR, 25)
        assertTrue(fixture.domain.controlOps.isEmpty())
        assertEquals("{\"id\":26,\"result\":{\"records\":[]}}", fixture.domain.handle(METHOD_GET_RECORDS, 26))
    }

    // ---------- leakDetected event ----------

    @Test
    fun testLeakDetectedEventPayloadAndEnvelope() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_ENABLE, 30)
        val records = List(2) { leakRecord(className = "com.example.Event$it") }
        records.forEach { fixture.queue.publish(it) }
        fixture.domain.publishPending()

        assertEquals(1, fixture.domain.events.size)
        val (method, params) = fixture.domain.events.single()
        assertEquals(EVENT_LEAK_DETECTED, method)
        assertEquals("{\"records\":[" + records.joinToString(",") + "]}", params)
        // CdpSession wraps the params into the CDP event envelope.
        assertEquals(
            "{\"method\":\"KMPLeak.leakDetected\",\"params\":{\"records\":[" +
                records.joinToString(",") + "]}}",
            fixture.domain.eventEnvelopes().single(),
        )
    }

    @Test
    fun testLeakDetectedPushesAtMostSixteenRecordsPerRound() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_ENABLE, 31)
        val records = List(20) { leakRecord(className = "com.example.Batch$it") }
        records.forEach { fixture.queue.publish(it) }

        fixture.domain.publishPending()
        assertEquals(1, fixture.domain.events.size)
        assertEquals(
            "{\"records\":[" + records.take(MAX_RECORDS_PER_EVENT).joinToString(",") + "]}",
            fixture.domain.events[0].second,
        )
        assertEquals(4, fixture.queue.pendingCount(), "the overflow stays queued for the next round")

        fixture.domain.publishPending()
        assertEquals(2, fixture.domain.events.size)
        assertEquals(
            "{\"records\":[" + records.drop(MAX_RECORDS_PER_EVENT).joinToString(",") + "]}",
            fixture.domain.events[1].second,
        )
        assertEquals(0, fixture.queue.pendingCount())

        // An empty round produces no event at all.
        fixture.domain.publishPending()
        assertEquals(2, fixture.domain.events.size)
    }

    @Test
    fun testOverflowKeepsFifoOrderAcrossRounds() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_ENABLE, 32)
        val records = List(40) { leakRecord(className = "com.example.Order$it") }
        records.forEach { fixture.queue.publish(it) }

        fixture.domain.publishPending() // 16
        fixture.domain.publishPending() // 32
        fixture.domain.publishPending() // 40
        fixture.domain.publishPending() // empty

        assertEquals(listOf(16, 16, 8), fixture.domain.events.map { countRecords(it.second) })
        assertEquals(3, fixture.domain.events.size)
        val flattened = fixture.domain.events.flatMap { parseRecordArray(it.second) }
        assertEquals(records, flattened, "events must reproduce the published order exactly")
    }

    @Test
    fun testNoEventBeforeSubscribeOrWithoutRecords() {
        val fixture = Fixture()
        fixture.queue.publish(leakRecord())
        fixture.domain.publishPending()
        assertEquals(0, fixture.domain.events.size, "publishPending is a no-op until enable subscribes")

        fixture.domain.handle(METHOD_ENABLE, 33)
        fixture.domain.publishPending()
        assertEquals(1, fixture.domain.events.size)

        fixture.domain.publishPending()
        assertEquals(1, fixture.domain.events.size, "an empty round must not emit an empty records[] event")
    }

    // ---------- bounded queue ----------

    @Test
    fun testQueueDropsOldestWhenFull() {
        val fixture = Fixture()
        val records = List(300) { leakRecord(className = "com.example.Drop$it") }
        records.forEach { fixture.queue.publish(it) }

        assertEquals(MAX_QUEUED_RECORDS, fixture.queue.pendingCount())
        assertEquals(MAX_QUEUED_RECORDS, fixture.queue.snapshotCount())
        val snapshot = fixture.queue.snapshot()
        assertFalse(snapshot.contains("\"className\":\"com.example.Drop43\""), "oldest record must be evicted")
        assertTrue(snapshot.contains("\"className\":\"com.example.Drop44\""), "the eviction boundary must be exact")
        assertTrue(snapshot.contains("\"className\":\"com.example.Drop299\""))
        // The pending queue drops the same oldest entry, so events resume at Drop44.
        assertEquals(records[records.size - MAX_QUEUED_RECORDS], fixture.queue.poll())
    }

    @Test
    fun testEmptyRecordIsIgnored() {
        // RuntimeDfxLeakApi.cpp rejects a null/empty JSON string; the queue must stay untouched.
        val fixture = Fixture()
        fixture.queue.publish("")
        assertEquals(0, fixture.queue.pendingCount())
        assertEquals(0, fixture.queue.snapshotCount())
        assertEquals("{\"id\":40,\"result\":{\"records\":[]}}", fixture.domain.handle(METHOD_GET_RECORDS, 40))
    }

    // ---------- triggerHeapDump ----------

    @Test
    fun testTriggerHeapDumpIsAcceptedAndRoutedToKmpHeap() {
        val fixture = Fixture()
        assertEquals("{\"id\":41,\"result\":{\"accepted\":true}}",
            fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 41))
        // Exactly one call reached KMPHeap.takeHeapDump, with the same id and params.
        assertEquals(listOf(41 to "{}"), fixture.heap.calls)
        assertTrue(fixture.heap.dumpRunning)
        assertEquals(DEFAULT_DUMP_DIR, fixture.heap.lastDir)
        // Routing a dump does not touch the leak record pipeline.
        assertEquals(0, fixture.queue.pendingCount())
        assertEquals(0, fixture.domain.events.size)
    }

    @Test
    fun testTriggerHeapDumpDirOverrideAndDefault() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 42, "{\"dir\":\"/tmp\"}")
        assertEquals("/tmp", fixture.heap.lastDir)
        fixture.heap.finishDump()

        fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 43, "{\"dir\":\"\"}")
        assertEquals(DEFAULT_DUMP_DIR, fixture.heap.lastDir, "an empty dir falls back to the sandbox temp")
        fixture.heap.finishDump()

        fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 44, "{\"other\":1}")
        assertEquals(DEFAULT_DUMP_DIR, fixture.heap.lastDir)
    }

    @Test
    fun testTriggerHeapDumpRejectedWhileInProgress() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 45)

        val rejected = fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 46)!!
        assertEquals(
            "{\"id\":46,\"error\":{\"code\":-32000,\"message\":\"heap dump already in progress\"," +
                "\"data\":{\"dfxCode\":20005,\"detail\":{\"reason\":\"dump-in-progress\"}}}}",
            rejected,
        )
        assertTrue(rejected.contains("\"dfxCode\":20005"))
        assertTrue(rejected.contains("\"detail\":{\"reason\":\"dump-in-progress\"}"))
        assertFalse(rejected.contains("\"result\""), "a rejected dump must not look accepted")
        assertEquals(2, fixture.heap.calls.size)

        // The worker finished: the next trigger is accepted again.
        fixture.heap.finishDump()
        assertEquals("{\"id\":47,\"result\":{\"accepted\":true}}",
            fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 47))
    }

    @Test
    fun testTriggerHeapDumpDoesNotDrainLeakRecords() {
        val fixture = Fixture()
        fixture.domain.handle(METHOD_ENABLE, 48)
        val records = List(3) { leakRecord(className = "com.example.Keep$it") }
        records.forEach { fixture.queue.publish(it) }

        fixture.domain.handle(METHOD_TRIGGER_HEAP_DUMP, 49)
        assertEquals(3, fixture.queue.pendingCount())
        assertEquals("{\"id\":50,\"result\":{\"records\":[" + records.joinToString(",") + "]}}",
            fixture.domain.handle(METHOD_GET_RECORDS, 50))
        assertEquals(0, fixture.domain.events.size)
    }

    // ---------- buildId pairing ----------

    @Test
    fun testBuildIdIsCarriedByDumpDoneNotByLeakRecord() {
        // A leak record points the panel at the kdump (path + status); the symbol/build identity of
        // that dump is delivered by the KMPHeap.dumpDone event, keyed by the same devicePath.
        val record = leakRecord(kdumpPath = "/tmp/kdump_cdp_1.kdump", kdumpStatus = "OK")
        assertTrue(record.contains("\"kdumpPath\":\"/tmp/kdump_cdp_1.kdump\""))
        assertTrue(record.contains("\"kdumpStatus\":\"OK\""))
        assertFalse(record.contains("\"buildId\""), "the leak record has no buildId field")

        val dumpDone = "{\"devicePath\":\"/tmp/kdump_cdp_1.kdump\",\"sizeBytes\":4096," +
            "\"buildId\":\"0123456789abcdef0123456789abcdef01234567\"}"
        assertTrue(dumpDone.contains("\"devicePath\":\"/tmp/kdump_cdp_1.kdump\""))
        assertTrue(dumpDone.contains("\"buildId\":\"0123456789abcdef0123456789abcdef01234567\""))
        assertEquals("/tmp/kdump_cdp_1.kdump", devicePathOf(dumpDone))
        assertEquals("/tmp/kdump_cdp_1.kdump", kdumpPathOf(record))
    }

    // ---------- escaping / opacity ----------

    @Test
    fun testJsonEscapingMatchesTheCppWriter() {
        assertEquals("a\\\"b\\\\c", jsonEscape("a\"b\\c"))
        assertEquals("\\u0001", jsonEscape("\u0001"))
        assertEquals("\\n\\t", jsonEscape("\n\t"))
        assertEquals("\\b\\f", jsonEscape("\b\u000C"))
        // The only domain-authored strings in KMPLeak are the dfxError message and the reason.
        assertEquals(
            "{\"id\":1,\"error\":{\"code\":-32000,\"message\":\"a\\\"b\"," +
                "\"data\":{\"dfxCode\":20005,\"detail\":{}}}}",
            dfxError(1, CODE_SERVER_ERROR, "a\"b", DUMP_ALREADY_IN_PROGRESS, "{}"),
        )
        assertEquals("\"a\\\"b\"", "\"" + jsonEscape("a\"b") + "\"")
    }

    @Test
    fun testRecordsAreForwardedOpaque() {
        // The domain does not parse/re-serialize records: whatever the app published is what the
        // readers and the event carry, escaping included.
        val escaped = leakRecord(
            className = "com.example.Quote\"Class",
            holder = "tag\\1",
            chain = "root -> a\nb",
            leakPoint = "Dir:my file.kt" to -1,
        )
        assertTrue(escaped.contains("com.example.Quote\\\"Class"))
        assertTrue(escaped.contains("\"holder\":\"tag\\\\1\""))
        assertTrue(escaped.contains("root -> a\\nb"))
        assertTrue(escaped.contains("\"leakPoint\":{\"file\":\"Dir:my file.kt\",\"line\":-1}"))

        val fixture = Fixture()
        fixture.domain.handle(METHOD_ENABLE, 51)
        fixture.queue.publish(escaped)
        assertEquals("{\"id\":52,\"result\":{\"records\":[$escaped]}}",
            fixture.domain.handle(METHOD_GET_RECORDS, 52))
        fixture.domain.publishPending()
        assertEquals("{\"records\":[$escaped]}", fixture.domain.events.single().second)
    }

    // ---------- helpers ----------

    /** Counts the records of a `{"records":[...]}` payload, respecting strings and nesting. */
    private fun countRecords(paramsJson: String): Int = splitTopLevel(recordsArray(paramsJson)).size

    private fun parseRecordArray(paramsJson: String): List<String> = splitTopLevel(recordsArray(paramsJson))

    private fun recordsArray(paramsJson: String): String {
        val prefix = "{\"records\":["
        assertTrue(paramsJson.startsWith(prefix), "unexpected event payload: $paramsJson")
        assertTrue(paramsJson.endsWith("]}"), "unexpected event payload: $paramsJson")
        return paramsJson.substring(prefix.length, paramsJson.length - 2)
    }

    /** Splits a JSON array body on the commas that are at depth 0 outside string literals. */
    private fun splitTopLevel(arrayBody: String): List<String> {
        if (arrayBody.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var depth = 0
        var inString = false
        var escaped = false
        var start = 0
        for (index in arrayBody.indices) {
            val ch = arrayBody[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> depth--
                ',' -> if (depth == 0) {
                    out += arrayBody.substring(start, index)
                    start = index + 1
                }
            }
        }
        out += arrayBody.substring(start)
        return out
    }

    private fun devicePathOf(dumpDoneJson: String): String = stringField(dumpDoneJson, "devicePath")

    private fun kdumpPathOf(recordJson: String): String = stringField(recordJson, "kdumpPath")

    private fun stringField(json: String, key: String): String {
        val marker = "\"" + key + "\":\""
        val start = json.indexOf(marker)
        assertTrue(start >= 0, "missing string field $key in $json")
        val begin = start + marker.length
        val end = json.indexOf('"', begin)
        assertTrue(end >= 0, "unterminated string field $key in $json")
        return json.substring(begin, end)
    }
}
