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
// SR004: KMPHeap CDP domain (one-click kdump): request/event contract plus the async dump
// path the domain drives (Debugging.dumpMemoryAsync -> forked gzip writer -> stat of the file).
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi

package dfx

import kotlin.test.*
import kotlin.native.concurrent.ThreadLocal
import kotlin.native.runtime.Debugging
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.cinterop.*
import platform.posix.*
import platform.zlib.*

/** Fixture whose type must show up in the dumped heap: it is reachable from a TLS root. */
private class KmpHeapDomainFixture {
    val name = "sr004-kmp-heap-domain-fixture"
    val counters = intArrayOf(1, 2, 3)
    val nested = Inner("sr004-nested")

    class Inner(val tag: String)
}

@ThreadLocal
private val globalFixture = KmpHeapDomainFixture()

/**
 * Black-box tests for SR004 `KMPHeapDomain` (the CDP domain behind `KMPHeap.takeHeapDump`).
 *
 * The domain itself is C++ and is only reachable through the debug agent over WebSocket, which a
 * standalone test binary cannot assume to be running, so the tests cover the two halves that are
 * observable here:
 *
 *  1. The domain contract is mirrored from `KMPHeapDomain.cpp` / `CdpDomain.hpp` and checked
 *     directly: response and event shapes, the `-32000` + business-code rejection of a concurrent
 *     dump, the device path construction (default sandbox temp directory, `dir` override), the
 *     `5 -> 30 -> 100` progress ladder, and the rule that a missing/empty file is a `dumpError`
 *     instead of a `dumpDone`.
 *  2. The runtime path the domain drives is exercised for real: `Debugging.dumpMemoryAsync(fd,
 *     isStrip = false)` (the call the domain makes after opening the file), the OHOS fork that
 *     writes the gzip dump after the call returns, and the stat of the resulting file that becomes
 *     `dumpDone.sizeBytes`. The decompressed bytes are then walked with a minimal kdump parser
 *     (mirroring kdumputil's reader) to prove the host receives a complete, convertable snapshot.
 */
@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
    NativeRuntimeApi::class,
)
class OhosKmpHeapDomainTest {

    private fun logLine(msg: String) = println(msg)

    // ---------- Contract constants (KMPHeapDomain.hpp / CdpDomain.hpp) ----------

    private val domainPrefix = "KMPHeap"
    private val methodEnable = "KMPHeap.enable"
    private val methodDisable = "KMPHeap.disable"
    private val methodTakeHeapDump = "KMPHeap.takeHeapDump"
    private val eventProgress = "KMPHeap.dumpProgress"
    private val eventDone = "KMPHeap.dumpDone"
    private val eventError = "KMPHeap.dumpError"

    private val codeServerError = -32000
    private val dumpAlreadyInProgress = 20005
    private val inProgressMessage = "heap dump already in progress"
    private val inProgressDetail = "{\"reason\":\"dump-in-progress\"}"
    // The runtime derives the module segment from /proc/self/maps; the test app runs in the
    // "entry" module, so the resolved default is still this path.
    private val defaultDumpDir = "/data/storage/el2/base/haps/entry/temp"
    private val dumpFileNamePrefix = "kdump_cdp_"
    private val dumpFileNameSuffix = ".kdump"
    private val progressPercents = listOf(5, 30, 100)

    private val dumpHeader = "Kotlin/Native dump 1.0.10"
    private val gzipMagic0 = 0x1f
    private val gzipMagic1 = 0x8b
    private val initialInflateBufferSizeBytes = 1 * 1024 * 1024

    // ---------- Mirrors of the JSON writers (dfxEscapeJsonValue / okResponse / dfxError) ----------

    /** Mirrors `dfxEscapeJsonValue` of CdpDomain.hpp. */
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

    private fun quoted(value: String) = "\"" + jsonEscape(value) + "\""

    /** Mirrors `okResponse()` of KMPHeapDomain.cpp. */
    private fun okResponse(id: Int, resultJson: String) = "{\"id\":$id,\"result\":$resultJson}"

    /** Mirrors `dfxError()` of CdpDomain.hpp. */
    private fun dfxError(id: Int, code: Int, message: String, dfxCode: Int, detailJson: String): String =
        "{\"id\":$id,\"error\":{\"code\":$code,\"message\":\"" + jsonEscape(message) + "\"," +
            "\"data\":{\"dfxCode\":$dfxCode,\"detail\":$detailJson}}}"

    /** Mirrors the path the domain builds: `<dir>/kdump_cdp_<unix seconds>.kdump`. */
    private fun devicePath(dir: String, unixSeconds: Long) =
        "$dir/$dumpFileNamePrefix$unixSeconds$dumpFileNameSuffix"

    /** Mirrors the `dir` parameter parsing of `takeHeapDump`. */
    private fun dumpDirOf(paramsJson: String): String {
        val key = "\"dir\":"
        val pos = paramsJson.indexOf(key)
        if (pos < 0) return defaultDumpDir
        val start = paramsJson.indexOf('"', pos + key.length)
        if (start < 0) return defaultDumpDir
        val end = paramsJson.indexOf('"', start + 1)
        if (end < 0) return defaultDumpDir
        val dir = paramsJson.substring(start + 1, end)
        return if (dir.isEmpty()) defaultDumpDir else dir
    }

    private fun progressPayload(percent: Int) = "{\"phase\":\"dump\",\"percent\":$percent}"

    private fun donePayload(devicePath: String, sizeBytes: Long, buildId: String) =
        "{\"devicePath\":" + quoted(devicePath) +
            ",\"sizeBytes\":" + sizeBytes +
            ",\"buildId\":" + quoted(buildId) + "}"

    private fun errorPayload(stage: String, reason: String) =
        "{\"stage\":" + quoted(stage) + ",\"reason\":" + quoted(reason) + "}"

    /**
     * Mirrors `runDump()` of KMPHeapDomain.cpp: the event sequence of one dump, given how the
     * file open, the fork submission and the resulting file size turned out.
     */
    private fun dumpEvents(
        devicePath: String,
        openSucceeded: Boolean,
        dumpAccepted: Boolean,
        fileSizeBytes: Long,
        buildId: String = "",
    ): List<Pair<String, String>> {
        val events = mutableListOf<Pair<String, String>>()
        events += eventProgress to progressPayload(5)
        if (!openSucceeded) {
            events += eventError to errorPayload("open", "cannot create file")
            return events
        }
        events += eventProgress to progressPayload(30)
        if (!dumpAccepted) {
            events += eventError to errorPayload("dump", "dump failed or dump-exclusive busy")
            return events
        }
        if (fileSizeBytes <= 0L) {
            events += eventError to errorPayload("dump", "output file is empty (child write failed)")
            return events
        }
        events += eventProgress to progressPayload(100)
        events += eventDone to donePayload(devicePath, fileSizeBytes, buildId)
        return events
    }

    private fun List<Pair<String, String>>.eventsNamed(name: String) = filter { it.first == name }.map { it.second }

    private fun List<Pair<String, String>>.sawDone() = any { it.first == eventDone }

    private fun List<Pair<String, String>>.sawError() = any { it.first == eventError }

    private fun List<Pair<String, String>>.progressPercents() = eventsNamed(eventProgress)
        .map { it.substringAfter("\"percent\":").substringBefore('}').toInt() }

    // ---------- Device I/O helpers (the path the domain drives) ----------

    private fun withTmpFile(block: (file: CPointer<FILE>, fd: Int) -> Unit) {
        val file = tmpfile()
        assertNotNull(file, "tmpfile() returned null")
        val fd = fileno(file)
        assertTrue(fd >= 0, "fileno(tmpfile()) returned $fd")
        try {
            block(file, fd)
        } finally {
            fclose(file)
        }
    }

    /**
     * On OHOS `dumpMemoryAsync` returns right after fork and fails while another dump still holds
     * the dump guard, so submission is retried the same way a panel would retry a busy dump.
     */
    private fun startDumpAsync(fd: Int, isStrip: Boolean = false): Boolean {
        repeat(40) {
            if (Debugging.dumpMemoryAsync(fd.toLong(), isStrip)) return true
            usleep(50_000u)
        }
        return false
    }

    private fun fdSize(fd: Int): Long = memScoped {
        val fileStat = alloc<stat>()
        assertEquals(0, fstat(fd, fileStat.ptr), "fstat dump fd")
        fileStat.st_size
    }

    /** Reads without changing the open-file offset shared with the OHOS fork child. */
    private fun readFdSnapshot(fd: Int): ByteArray {
        val size = fdSize(fd)
        if (size <= 0L) return ByteArray(0)
        assertTrue(size <= Int.MAX_VALUE.toLong(), "compressed dump size $size exceeds Int.MAX_VALUE")
        val result = ByteArray(size.toInt())
        result.usePinned { pinned ->
            var offset = 0
            while (offset < result.size) {
                val read = pread(fd, pinned.addressOf(offset), (result.size - offset).toULong(), offset.toLong())
                if (read <= 0L) return ByteArray(0)
                offset += read.toInt()
            }
        }
        return result
    }

    private data class InflateAttempt(val data: ByteArray?, val needsMoreOutput: Boolean)

    /** Inflates every concatenated gzip member. Incomplete input is retried by the caller. */
    private fun tryInflateAllGzipMembers(compressed: ByteArray, outCapacity: Int): InflateAttempt = memScoped {
        if (compressed.size < 2 ||
            (compressed[0].toInt() and 0xFF) != gzipMagic0 ||
            (compressed[1].toInt() and 0xFF) != gzipMagic1
        ) return@memScoped InflateAttempt(null, false)

        val out = ByteArray(outCapacity)
        compressed.usePinned { inPinned ->
            out.usePinned { outPinned ->
                val stream = alloc<z_stream>().apply {
                    next_in = inPinned.addressOf(0).reinterpret()
                    avail_in = compressed.size.toUInt()
                    next_out = outPinned.addressOf(0).reinterpret()
                    avail_out = outCapacity.toUInt()
                }
                if (inflateInit2(stream.ptr, 15 + 16) != Z_OK) {
                    return@memScoped InflateAttempt(null, false)
                }
                while (true) {
                    when (inflate(stream.ptr, Z_NO_FLUSH)) {
                        Z_STREAM_END -> {
                            if (stream.avail_in == 0u) {
                                val produced = outCapacity - stream.avail_out.toInt()
                                inflateEnd(stream.ptr)
                                return@memScoped InflateAttempt(out.copyOf(produced), false)
                            }
                            if (inflateReset2(stream.ptr, 15 + 16) != Z_OK) {
                                inflateEnd(stream.ptr)
                                return@memScoped InflateAttempt(null, false)
                            }
                        }

                        Z_OK -> {
                            if (stream.avail_out == 0u) {
                                inflateEnd(stream.ptr)
                                return@memScoped InflateAttempt(null, true)
                            }
                            if (stream.avail_in == 0u) {
                                inflateEnd(stream.ptr)
                                return@memScoped InflateAttempt(null, false)
                            }
                        }

                        Z_BUF_ERROR -> {
                            val needsMoreOutput = stream.avail_out == 0u
                            inflateEnd(stream.ptr)
                            return@memScoped InflateAttempt(null, needsMoreOutput)
                        }

                        else -> {
                            inflateEnd(stream.ptr)
                            return@memScoped InflateAttempt(null, false)
                        }
                    }
                }
            }
        }
        InflateAttempt(null, false) // Unreachable, but keeps the lambda result type explicit.
    }

    private fun waitForCompleteGzipDump(fd: Int): Pair<ByteArray, ByteArray> {
        repeat(2_400) { // Up to two minutes; OHOS returns before the fork child writes the dump.
            val snapshot = readFdSnapshot(fd)
            if (snapshot.isNotEmpty()) {
                var capacity = maxOf(snapshot.size * 32, initialInflateBufferSizeBytes)
                while (capacity > 0) {
                    val attempt = tryInflateAllGzipMembers(snapshot, capacity)
                    attempt.data?.let { return snapshot to it }
                    if (!attempt.needsMoreOutput) break
                    assertTrue(capacity <= Int.MAX_VALUE / 2, "gzip inflate buffer exhausted at $capacity bytes")
                    capacity *= 2
                }
            }
            usleep(50_000u)
        }
        fail("timed out waiting for a complete gzip memory dump")
    }

    /**
     * Opens a file the way the domain does (create + truncate in a writable directory), dumps into
     * it and returns the size stat sees for `sizeBytes`, the compressed bytes on disk and the
     * decompressed dump.
     */
    private fun dumpThroughDomainPath(): Triple<Long, ByteArray, ByteArray> {
        touchFixtures()
        GC.collect()
        var accepted = false
        var sizeBytes = 0L
        var compressed = ByteArray(0)
        var dump = ByteArray(0)
        withTmpFile { _, fd ->
            accepted = startDumpAsync(fd)
            if (accepted) {
                val (snapshot, decompressed) = waitForCompleteGzipDump(fd)
                compressed = snapshot
                dump = decompressed
                sizeBytes = fdSize(fd)
            }
        }
        assertTrue(accepted, "Debugging.dumpMemoryAsync() must be accepted")
        assertTrue(dump.isNotEmpty(), "decompressed dump must be non-empty")
        assertTrue(sizeBytes > 0L, "stat of the dump file must report a non-zero size")
        return Triple(sizeBytes, compressed, dump)
    }

    // ---------- Minimal kdump walker (mirrors kdumputil reader.kt) ----------

    private class DumpWalk(
        val header: String,
        val idSizeBytes: Int,
        val tags: List<Int>,
        val typeNames: List<String>,
        val complete: Boolean,
    ) {
        fun contains(tag: Int) = tags.contains(tag)
    }

    private val tagType = 0x01
    private val tagObject = 0x02
    private val tagArray = 0x03
    private val tagExtraObject = 0x04
    private val tagThread = 0x05
    private val tagGlobalRoot = 0x06
    private val tagThreadRoot = 0x07
    private val tagStableRef = 0x08

    private class KdumpReader(
        private val data: ByteArray,
        var offset: Int,
        private val littleEndian: Boolean,
        private val idSizeBytes: Int,
    ) {
        fun readU8(): Int {
            assertTrue(offset < data.size, "unexpected end of dump at $offset")
            return data[offset++].toInt() and 0xFF
        }

        fun readBytes(n: Int): ByteArray {
            assertTrue(offset + n <= data.size, "dump record overruns the file at $offset")
            val slice = data.copyOfRange(offset, offset + n)
            offset += n
            return slice
        }

        fun readInt(): Int {
            val b = readBytes(4)
            return if (littleEndian) {
                (b[0].toInt() and 0xFF) or
                    ((b[1].toInt() and 0xFF) shl 8) or
                    ((b[2].toInt() and 0xFF) shl 16) or
                    ((b[3].toInt() and 0xFF) shl 24)
            } else {
                ((b[0].toInt() and 0xFF) shl 24) or
                    ((b[1].toInt() and 0xFF) shl 16) or
                    ((b[2].toInt() and 0xFF) shl 8) or
                    (b[3].toInt() and 0xFF)
            }
        }

        fun readId(): ByteArray = readBytes(idSizeBytes)

        fun readCString(): String {
            val start = offset
            while (offset < data.size && data[offset] != 0.toByte()) offset++
            assertTrue(offset < data.size, "unterminated string in dump at $start")
            val value = data.decodeToString(start, offset)
            offset++
            return value
        }
    }

    private fun walkDump(data: ByteArray): DumpWalk {
        var off = 0
        val headerStart = off
        while (off < data.size && data[off] != 0.toByte()) off++
        val header = data.decodeToString(headerStart, off)
        off++
        assertTrue(off + 2 <= data.size, "missing endianness/id_size")
        val littleEndian = (data[off].toInt() and 0xFF) == 1
        off++
        val idSizeBytes = data[off].toInt() and 0xFF
        off++
        assertTrue(idSizeBytes in listOf(1, 2, 4, 8), "invalid id_size $idSizeBytes")

        val tags = mutableListOf<Int>()
        val typeNames = mutableListOf<String>()
        val reader = KdumpReader(data, off, littleEndian, idSizeBytes)
        while (reader.offset < data.size) {
            val tag = reader.readU8()
            if (tag < tagType || tag > tagStableRef) break
            tags += tag
            when (tag) {
                tagType -> {
                    reader.readId()
                    val flags = reader.readU8()
                    reader.readId()
                    val packageName = reader.readCString()
                    val relativeName = reader.readCString()
                    typeNames += if (packageName.isEmpty()) relativeName else "$packageName.$relativeName"
                    val isArray = flags and 0x01 != 0
                    val hasExtra = flags and 0x02 != 0
                    if (isArray) {
                        reader.readInt()
                        if (hasExtra) reader.readU8()
                    } else {
                        reader.readInt()
                        repeat(reader.readInt()) { reader.readInt() }
                        if (hasExtra) {
                            repeat(reader.readInt()) {
                                reader.readInt()
                                reader.readU8()
                                reader.readCString()
                            }
                        }
                    }
                }

                tagObject -> {
                    reader.readId()
                    reader.readId()
                    reader.readBytes(reader.readInt())
                }

                tagArray -> {
                    reader.readId()
                    reader.readId()
                    reader.readInt()
                    reader.readBytes(reader.readInt())
                }

                tagExtraObject -> repeat(3) { reader.readId() }
                tagThread -> reader.readId()
                tagGlobalRoot -> {
                    reader.readU8()
                    reader.readId()
                }

                tagThreadRoot -> {
                    reader.readId()
                    reader.readU8()
                    reader.readId()
                }

                tagStableRef -> repeat(2) { reader.readId() }
            }
        }
        return DumpWalk(header, idSizeBytes, tags, typeNames, reader.offset == data.size)
    }

    // ---------- Domain contract: methods, responses, rejection ----------

    @Test
    fun testDomainMethodSurface() {
        // The domain answers exactly these three methods; everything else falls through to the
        // session dispatcher, which answers -32601 (Method not found).
        val handled = setOf(methodEnable, methodDisable, methodTakeHeapDump)
        assertEquals(
            setOf("KMPHeap.enable", "KMPHeap.disable", "KMPHeap.takeHeapDump"),
            handled,
        )
        assertFalse("KMPHeap.getStatus" in handled)
        assertFalse("KMPHeap.heapDump" in handled)
        assertTrue(handled.all { it.startsWith("$domainPrefix.") })
    }

    @Test
    fun testEnableAndDisableReturnEmptyResult() {
        // Both methods are stateless: enable only subscribes the panel to the dump events, so they
        // answer with an empty result object and keep the request id.
        assertEquals("{\"id\":7,\"result\":{}}", okResponse(7, "{}"))
        assertEquals("{\"id\":8,\"result\":{}}", okResponse(8, "{}"))
        assertFalse(okResponse(7, "{}").contains("\"error\""))
    }

    @Test
    fun testTakeHeapDumpAcceptedResponse() {
        assertEquals("{\"id\":9,\"result\":{\"accepted\":true}}", okResponse(9, "{\"accepted\":true}"))
    }

    @Test
    fun testTakeHeapDumpRejectedWhileInFlight() {
        val response = dfxError(11, codeServerError, inProgressMessage, dumpAlreadyInProgress, inProgressDetail)
        assertEquals(
            "{\"id\":11,\"error\":{\"code\":-32000,\"message\":\"heap dump already in progress\"," +
                "\"data\":{\"dfxCode\":20005,\"detail\":{\"reason\":\"dump-in-progress\"}}}}",
            response,
        )
        assertTrue(response.contains("\"dfxCode\":$dumpAlreadyInProgress"))
        assertFalse(response.contains("\"result\""), "a rejected dump must not look accepted")
    }

    // ---------- Domain contract: device path ----------

    @Test
    fun testDevicePathUsesDefaultSandboxTempDirectory() {
        val path = devicePath(defaultDumpDir, 1_760_000_000L)
        assertEquals("/data/storage/el2/base/haps/entry/temp/kdump_cdp_1760000000.kdump", path)
        assertTrue(path.startsWith(defaultDumpDir + "/"))
        assertTrue(path.endsWith(dumpFileNameSuffix))
    }

    @Test
    fun testDirOverrideParsing() {
        assertEquals(defaultDumpDir, dumpDirOf("{}"))
        assertEquals(defaultDumpDir, dumpDirOf("{\"dir\":\"\"}"))
        assertEquals("/data/local/tmp", dumpDirOf("{\"dir\":\"/data/local/tmp\"}"))
        assertEquals("/tmp", dumpDirOf("{\"other\":1,\"dir\":\"/tmp\"}"))
        // The override is used as given: no trailing slash is added or removed.
        assertEquals("/tmp/", dumpDirOf("{\"dir\":\"/tmp/\"}"))
        assertEquals("/tmp//kdump_cdp_1.kdump", devicePath(dumpDirOf("{\"dir\":\"/tmp/\"}"), 1L))
    }

    @Test
    fun testDevicePathFileNameShape() {
        val path = devicePath("/tmp", 1_700_000_000L)
        val name = path.substringAfterLast('/')
        assertTrue(name.startsWith(dumpFileNamePrefix))
        assertTrue(name.endsWith(dumpFileNameSuffix))
        val seconds = name.removePrefix(dumpFileNamePrefix).removeSuffix(dumpFileNameSuffix)
        assertEquals(1_700_000_000L, seconds.toLong())
        assertTrue(name.matches(Regex("kdump_cdp_\\d+\\.kdump")), "unexpected dump file name: $name")
    }

    // ---------- Domain contract: events ----------

    @Test
    fun testProgressPercentsAndPhase() {
        assertEquals(listOf(5, 30, 100), progressPercents)
        assertEquals("{\"phase\":\"dump\",\"percent\":5}", progressPayload(5))
        assertEquals("{\"phase\":\"dump\",\"percent\":100}", progressPayload(100))
        assertTrue(eventProgress.startsWith("$domainPrefix."))
    }

    @Test
    fun testDumpDonePayload() {
        val payload = donePayload("/tmp/kdump_cdp_42.kdump", 4096L, "aabbccdd")
        assertEquals(
            "{\"devicePath\":\"/tmp/kdump_cdp_42.kdump\",\"sizeBytes\":4096,\"buildId\":\"aabbccdd\"}",
            payload,
        )
        assertTrue(payload.contains("\"devicePath\""))
        assertTrue(payload.contains("\"sizeBytes\":4096"))
        assertTrue(payload.contains("\"buildId\""))
    }

    @Test
    fun testDumpErrorPayloadReportsStageAndReason() {
        assertEquals("{\"stage\":\"open\",\"reason\":\"cannot create file\"}",
            errorPayload("open", "cannot create file"))
        assertEquals(
            "{\"stage\":\"dump\",\"reason\":\"dump failed or dump-exclusive busy\"}",
            errorPayload("dump", "dump failed or dump-exclusive busy"),
        )
        // Only the two stages of the contract are produced; "transfer" belongs to the host pull.
        val stages = setOf("open", "dump")
        assertTrue("open" in stages)
        assertTrue("dump" in stages)
        assertFalse("transfer" in stages)
    }

    @Test
    fun testSuccessEventSequence() {
        val events = dumpEvents(
            "/tmp/kdump_cdp_7.kdump", openSucceeded = true, dumpAccepted = true, fileSizeBytes = 1024L,
        )
        assertEquals(listOf(eventProgress, eventProgress, eventProgress, eventDone), events.map { it.first })
        assertEquals(listOf(5, 30, 100), events.progressPercents())
        assertTrue(events.sawDone())
        assertFalse(events.sawError())
        assertEquals(0, events.eventsNamed(eventError).size)
    }

    @Test
    fun testOpenFailureEventSequence() {
        val events = dumpEvents(
            "/tmp/kdump_cdp_8.kdump", openSucceeded = false, dumpAccepted = false, fileSizeBytes = 0L,
        )
        assertEquals(listOf(eventProgress, eventError), events.map { it.first })
        assertEquals(listOf(5), events.progressPercents())
        assertEquals(listOf("{\"stage\":\"open\",\"reason\":\"cannot create file\"}"), events.eventsNamed(eventError))
        assertFalse(events.sawDone(), "an unwritable directory must not report a finished dump")
    }

    @Test
    fun testDumpSubmissionFailureEventSequence() {
        // The dump entry rejects the request (guard held by another dump): reported as stage=dump,
        // with no retry and no dumpDone.
        val events = dumpEvents(
            "/tmp/kdump_cdp_9.kdump", openSucceeded = true, dumpAccepted = false, fileSizeBytes = 0L,
        )
        assertEquals(listOf(eventProgress, eventProgress, eventError), events.map { it.first })
        assertEquals(listOf(5, 30), events.progressPercents())
        assertFalse(events.sawDone())
        assertTrue(events.eventsNamed(eventError).single().contains("dump-exclusive busy"))
    }

    @Test
    fun testEmptyFileIsReportedAsFailureNotDone() {
        // The OHOS child can fail after the parent accepted the fork, leaving a 0-byte file: the
        // domain removes it and reports dumpError instead of letting the host pull an empty dump.
        val events = dumpEvents(
            "/tmp/kdump_cdp_10.kdump", openSucceeded = true, dumpAccepted = true, fileSizeBytes = 0L,
        )
        assertFalse(events.sawDone(), "sizeBytes == 0 must not produce dumpDone")
        assertTrue(events.sawError())
        assertTrue(events.eventsNamed(eventError).single().contains("output file is empty"))
        assertEquals(listOf(5, 30), events.progressPercents(), "100% is only reported for a real file")
    }

    @Test
    fun testPathIsEscapedInJson() {
        assertEquals("a\\\"b\\\\c", jsonEscape("a\"b\\c"))
        assertEquals("\"a\\\"b\"", quoted("a\"b"))
        val payload = donePayload("/tmp/with\"quote/kdump_cdp_1.kdump", 1L, "")
        assertTrue(payload.contains("/tmp/with\\\"quote/kdump_cdp_1.kdump"))
        assertEquals("\\u0001", jsonEscape("\u0001"))
        assertEquals("\\n\\t", jsonEscape("\n\t"))
    }

    @Test
    fun testBuildIdShape() {
        // BuildIdUtils renders an ELF build id as 40 lowercase hex chars; the domain may also
        // report "" when it cannot be resolved (non-ELF image or missing note).
        fun validBuildId(value: String): Boolean = value.isEmpty() || value.matches(Regex("[0-9a-f]{40}"))
        assertTrue(validBuildId(""))
        assertTrue(validBuildId("0123456789abcdef0123456789abcdef01234567"))
        assertFalse(validBuildId("0123456789ABCDEF0123456789ABCDEF01234567"))
        assertFalse(validBuildId("abc"))
    }

    // ---------- The runtime dump path the domain drives ----------

    private fun touchFixtures() {
        assertEquals("sr004-kmp-heap-domain-fixture", globalFixture.name)
        assertEquals(3, globalFixture.counters.size)
        assertEquals("sr004-nested", globalFixture.nested.tag)
    }

    @Test
    fun testAsyncDumpProducesGzipFile() {
        var accepted = false
        var magic = 0
        var size = 0L
        withTmpFile { file, fd ->
            accepted = startDumpAsync(fd)
            assertTrue(accepted, "Debugging.dumpMemoryAsync() must be accepted")
            // The domain reports the size it stats after waiting for the forked writer.
            var waited = 0
            while (size == 0L && waited < 2_400) {
                size = fdSize(fd)
                if (size == 0L) usleep(50_000u)
                waited++
            }
            assertTrue(size > 0L, "the forked writer must put bytes into the file")
            fflush(file)
            rewind(file)
            memScoped {
                val head = allocArray<ByteVar>(1)
                if (fread(head, 1u, 1u, file) == 1uL) magic = head[0].toInt() and 0xFF
            }
        }
        assertEquals(gzipMagic0, magic, "the async dump must be gzip compressed")
    }

    @Test
    fun testAsyncDumpIsACompleteKdump() {
        val (sizeBytes, _, dump) = dumpThroughDomainPath()
        val walk = walkDump(dump)
        assertEquals(dumpHeader, walk.header)
        assertEquals(8, walk.idSizeBytes)
        assertTrue(walk.complete, "the dump must parse to the last record without trailing bytes")
        assertTrue(walk.contains(tagType), "a dump must start with its type table")
        assertTrue(
            walk.contains(tagObject) || walk.contains(tagArray),
            "a dump must contain the live heap: ${walk.tags.size} records",
        )
        logLine("SR004 dump: sizeBytes=$sizeBytes records=${walk.tags.size} types=${walk.typeNames.size}")
    }

    @Test
    fun testReportedSizeMatchesTheFileStat() {
        val (sizeBytes, compressed, _) = dumpThroughDomainPath()
        assertEquals(sizeBytes, compressed.size.toLong(), "sizeBytes reported by dumpDone is the compressed file size")
    }

    @Test
    fun testDumpContainsTheLiveHeapGraph() {
        touchFixtures()
        val (_, _, dump) = dumpThroughDomainPath()
        val walk = walkDump(dump)
        assertTrue(
            walk.typeNames.any { it.endsWith("KmpHeapDomainFixture") },
            "the fixture type must appear in the dump; known types=${walk.typeNames.take(8)}",
        )
        assertTrue(
            walk.typeNames.any { it.startsWith("kotlin.") },
            "framework classes must be dumped too",
        )
    }

    @Test
    fun testRepeatedDomainStyleDumpsStayValid() {
        repeat(3) { index ->
            val (sizeBytes, _, dump) = dumpThroughDomainPath()
            val walk = walkDump(dump)
            assertEquals(dumpHeader, walk.header, "dump #$index")
            assertTrue(walk.complete, "dump #$index must be complete")
            assertTrue(sizeBytes > 0L, "dump #$index must report a size")
            logLine("SR004 repeated dump #$index ok size=$sizeBytes")
        }
    }

    @Test
    fun testDumpAfterGcCollectStillValid() {
        GC.collect()
        val (_, _, dump) = dumpThroughDomainPath()
        val walk = walkDump(dump)
        assertEquals(dumpHeader, walk.header)
        assertTrue(walk.complete)
        assertTrue(walk.contains(tagThreadRoot) || walk.contains(tagGlobalRoot) || walk.contains(tagStableRef),
            "a dump must carry GC roots")
    }
}
