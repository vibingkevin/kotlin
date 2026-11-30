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
// SR003: KMPMemory CDP domain (heap sampler observability) contract: the five methods, the
// three events, the 20 ms poll-loop rules (heap threshold, wall-clock jump, batched flush),
// the 256-record bounded response buffers, the sampling window/truncation of
// getAllocationSamples and the -32000/-32602 error shapes.
// The domain itself is C++ and only reachable through the debug agent over WebSocket, which a
// standalone test binary cannot assume to be running, so - exactly like OhosKmpHeapDomainTest
// for SR004 - its wire contract is mirrored here from KMPMemoryDomain.h/.cpp and
// DfxHeapSampler.h and asserted as pure logic: no device I/O, no threads, no sleeps.
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi

package dfx


import kotlin.test.*

// ---------------------------------------------------------------------------------------------
// Constants mirrored from the runtime headers.
// ---------------------------------------------------------------------------------------------

// KMPMemoryDomain.h: method and event names, poll loop and bounded buffers.
private const val DOMAIN_PREFIX = "KMPMemory"
private const val METHOD_ENABLE = "KMPMemory.enable"
private const val METHOD_DISABLE = "KMPMemory.disable"
private const val METHOD_SET_SAMPLING_SIZE = "KMPMemory.setSamplingSize"
private const val METHOD_GET_SAMPLING_SIZE = "KMPMemory.getSamplingSize"
private const val METHOD_GET_ALLOCATION_SAMPLES = "KMPMemory.getAllocationSamples"
private const val EVENT_HEAP_USAGE = "KMPMemory.heapUsage"
private const val EVENT_GC_TIMELINE = "KMPMemory.gcTimeline"
private const val EVENT_SAMPLING_SIZE_CHANGED = "KMPMemory.samplingSizeChanged"

private const val POLL_INTERVAL_MS = 20L
private const val HEAP_FLUSH_POINTS = 16
private const val FLUSH_INTERVAL_MS = 500L
private const val MAX_BUFFERED_RECORDS = 256
private const val WALL_JUMP_TOLERANCE_MS = 200L
private const val MAX_SAMPLES_PER_RESPONSE = 128

// DfxHeapSampler.h: threshold bounds, sampling density and the sampler-side bounds.
private const val DEFAULT_THRESHOLD_BYTES = 32768L
private const val MIN_THRESHOLD_BYTES = 1024L
private const val MAX_THRESHOLD_BYTES = 1048576L
private const val DEFAULT_SAMPLE_EVERY = 4096L
private const val MAX_QUEUED_EVENTS = 4096
private const val MAX_STORED_SAMPLES = 4096
private const val MAX_FRAMES = 32

// CdpDomain.h: JSON-RPC transport codes and the DFX business code.
private const val CODE_SERVER_ERROR = -32000
private const val CODE_INVALID_PARAMS = -32602
private const val DFX_INVALID_PARAMS = 20004

// CdpDomain.h: message strings of the two error paths this domain owns.
private const val MESSAGE_MISSING_SAMPLING_SIZE = "params.samplingSize is required"
private const val MESSAGE_OUT_OF_RANGE = "samplingSize out of range [1024, 1048576]"

// KMPMemoryDomain.cpp: getSamplingSize's degraded-run reason (one concatenated literal there).
private const val UNSUPPORTED_REASON = "current collector does not expose heap accounting (CMC/CRT); allocation sampling is still available via KMPMemory.getAllocationSamples"

// samplingSizeChanged.changedBy vocabulary: the panel (devtools) or the app-side API.
private const val CHANGED_BY_DEVTOOLS = "devtools"
private const val CHANGED_BY_APP = "app"

// ---------------------------------------------------------------------------------------------
// Mirrors of the JSON writers: DfxEscapeJsonValue()/okResponse()/dfxError() of CdpDomain.hpp,
// OkResponse()/Quoted() of KMPMemoryDomain.cpp and the event envelope of CdpSession::SendEvent.
// ---------------------------------------------------------------------------------------------

/** Mirrors `DfxEscapeJsonValue` of CdpDomain.hpp. */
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

/** Mirrors `Quoted()` of KMPMemoryDomain.cpp. */
private fun quoted(value: String) = "\"" + jsonEscape(value) + "\""

/** Mirrors `OkResponse()` of KMPMemoryDomain.cpp. */
private fun okResponse(id: Int, resultJson: String) = "{\"id\":" + id + ",\"result\":" + resultJson + "}"

/** Mirrors `DfxError()` of CdpDomain.hpp. */
private fun dfxError(id: Int, code: Int, message: String, dfxCode: Int, detailJson: String = "{}") =
    "{\"id\":" + id + ",\"error\":{\"code\":" + code + ",\"message\":" + quoted(message) +
        ",\"data\":{\"dfxCode\":" + dfxCode + ",\"detail\":" + detailJson + "}}}"

/** Mirrors the frame `CdpSession::SendEvent` builds around a domain payload. */
private fun eventFrame(method: String, paramsJson: String) =
    "{\"method\":\"" + method + "\",\"params\":" + paramsJson + "}"

// ---------------------------------------------------------------------------------------------
// Mirrors of the KMPMemory response payloads.
// ---------------------------------------------------------------------------------------------

/** Mirrors the `availableMetrics` object of `KMPMemory.enable`. */
private fun availableMetricsJson(allocatedBytes: Boolean, liveBytes: Boolean, gcTimeline: Boolean) =
    "{\"allocatedBytes\":" + allocatedBytes + ",\"liveBytes\":" + liveBytes +
        ",\"gcTimeline\":" + gcTimeline + ",\"allocationSamples\":true}"

/** Mirrors the result of `KMPMemory.enable`. */
private fun enableResult(
    samplingSize: Long,
    allocatedBytes: Boolean = true,
    liveBytes: Boolean = true,
    gcTimeline: Boolean = true,
) = "{\"availableMetrics\":" + availableMetricsJson(allocatedBytes, liveBytes, gcTimeline) +
    ",\"samplingSize\":" + samplingSize +
    ",\"defaultSize\":" + DEFAULT_THRESHOLD_BYTES +
    ",\"minSize\":" + MIN_THRESHOLD_BYTES +
    ",\"maxSize\":" + MAX_THRESHOLD_BYTES +
    ",\"pollIntervalMs\":" + POLL_INTERVAL_MS + "}"

/** Mirrors the applied receipt of `KMPMemory.setSamplingSize`. */
private fun setSamplingSizeResult(appliedSize: Long, previousSize: Long, appliedAt: Long, scope: String) =
    "{\"appliedSize\":" + appliedSize +
        ",\"previousSize\":" + previousSize +
        ",\"appliedAt\":" + appliedAt +
        ",\"scope\":" + quoted(scope) + "}"

/** Mirrors the out-of-range rejection of `KMPMemory.setSamplingSize`. */
private fun outOfRangeError(id: Int, requestedSize: Long) =
    dfxError(
        id, CODE_INVALID_PARAMS, MESSAGE_OUT_OF_RANGE, DFX_INVALID_PARAMS,
        "{\"minSize\":" + MIN_THRESHOLD_BYTES +
            ",\"maxSize\":" + MAX_THRESHOLD_BYTES +
            ",\"requestedSize\":" + requestedSize + "}",
    )

/** Mirrors the missing-parameter rejection of `KMPMemory.setSamplingSize`. */
private fun missingSamplingSizeError(id: Int) =
    dfxError(id, CODE_INVALID_PARAMS, MESSAGE_MISSING_SAMPLING_SIZE, DFX_INVALID_PARAMS)

/** Mirrors the result of `KMPMemory.getSamplingSize`. */
private fun getSamplingSizeResult(samplingSize: Long, supported: Boolean) = buildString {
    append("{\"samplingSize\":").append(samplingSize)
    append(",\"defaultSize\":").append(DEFAULT_THRESHOLD_BYTES)
    append(",\"minSize\":").append(MIN_THRESHOLD_BYTES)
    append(",\"maxSize\":").append(MAX_THRESHOLD_BYTES)
    append(",\"supported\":").append(supported)
    if (!supported) {
        // The degraded run explains the disabled threshold box instead of hiding it.
        append(",\"unsupportedReason\":").append(quoted(UNSUPPORTED_REASON))
    }
    append('}')
}

// ---------------------------------------------------------------------------------------------
// Mirrors of the KMPMemory event payloads.
// ---------------------------------------------------------------------------------------------

/** Mirrors one element of `KMPMemory.heapUsage.params.points`. */
private fun heapPointJson(
    allocatedBytes: Long,
    liveBytes: Long,
    tUs: Long,
    wallMs: Long,
    wallJump: Boolean,
    wallJumpMs: Long = 0L,
): String {
    var point = "{\"allocatedBytes\":" + allocatedBytes +
        ",\"liveBytes\":" + liveBytes +
        ",\"tUs\":" + tUs +
        ",\"wallMs\":" + wallMs +
        ",\"wallJump\":" + wallJump
    if (wallJump) {
        point += ",\"wallJumpMs\":" + wallJumpMs
    }
    return point + "}"
}

/** Mirrors the `KMPMemory.heapUsage` params object. */
private fun heapUsagePayload(points: List<String>, dropped: Long) =
    "{\"points\":[" + points.joinToString(",") + "],\"dropped\":" + dropped + "}"

/** Mirrors one element of `KMPMemory.gcTimeline.params.events`. */
private fun timelineEntryJson(
    type: String,
    startUs: Long,
    wallMs: Long,
    epoch: Long,
    liveBytes: Long? = null,
    wallJump: Boolean = false,
    wallJumpMs: Long = 0L,
): String {
    var entry = "{\"type\":\"" + type + "\"" +
        ",\"startUs\":" + startUs +
        ",\"wallMs\":" + wallMs +
        ",\"epoch\":" + epoch
    if (liveBytes != null) {
        // Only kGcEnd carries the heap reading taken right after the collection.
        entry += ",\"liveBytes\":" + liveBytes
    }
    // AppendTimelineEntry always appends the wall-jump marker, even when it is false.
    entry += ",\"wallJump\":" + wallJump
    if (wallJump) {
        entry += ",\"wallJumpMs\":" + wallJumpMs
    }
    return entry + "}"
}

/** Mirrors the `KMPMemory.gcTimeline` params object. */
private fun gcTimelinePayload(entries: List<String>, dropped: Long) =
    "{\"events\":[" + entries.joinToString(",") + "],\"dropped\":" + dropped + "}"

/** Mirrors the `KMPMemory.samplingSizeChanged` params object. */
private fun samplingSizeChangedPayload(previousSize: Long, currentSize: Long, changedBy: String, timestamp: Long) =
    "{\"previousSize\":" + previousSize +
        ",\"currentSize\":" + currentSize +
        ",\"changedBy\":" + quoted(changedBy) +
        ",\"timestamp\":" + timestamp + "}"

// ---------------------------------------------------------------------------------------------
// Mirrors of the getAllocationSamples payload.
// ---------------------------------------------------------------------------------------------

/** Mirrors one element of `samples[].frames`. */
private fun frameJson(pc: Long, image: String, imageOffset: Long) =
    "{\"pc\":" + pc + ",\"image\":" + quoted(image) + ",\"imageOffset\":" + imageOffset + "}"

/** Mirrors one element of `KMPMemory.getAllocationSamples.params.samples`. */
private fun sampleJson(tUs: Long, weight: Long, frames: List<String>) =
    "{\"tUs\":" + tUs + ",\"weight\":" + weight + ",\"frames\":[" + frames.joinToString(",") + "]}"

/** Mirrors `AllocationSample` of DfxHeapSampler.h (raw PCs only, symbolization is host-side). */
private data class StoredSample(val tUs: Long, val weight: Long, val pcs: List<Long>)

/** One `/proc/self/maps` entry, the input of `ResolveFrameImage`. */
private data class MapsEntry(val startAddr: Long, val endAddr: Long, val soPath: String)

/** The `getAllocationSamples` result, with the same field order as the C++ concatenation. */
private class SamplesResponse(
    val samples: List<String>,
    val truncated: Boolean,
    val droppedSamples: Long,
    val buildId: String,
) {
    val sampleCount: Int get() = samples.size

    fun json(): String = "{\"samples\":[" + samples.joinToString(",") + "]" +
        ",\"sampleCount\":" + sampleCount +
        ",\"truncated\":" + truncated +
        ",\"droppedSamples\":" + droppedSamples +
        ",\"buildId\":" + quoted(buildId) + "}"

    fun sampleTUses(): List<Long> =
        samples.map { it.substringAfter("\"tUs\":").substringBefore(',').toLong() }
}

/** Mirrors the window/truncation loop of `getAllocationSamples`. */
private fun buildSamplesResponse(
    stored: List<StoredSample>,
    fromUs: Long?,
    toUs: Long?,
    droppedSamples: Long,
    buildId: String,
    imageOf: (Long) -> Pair<String, Long> = { pc -> "" to pc },
): SamplesResponse {
    val samples = mutableListOf<String>()
    var truncated = false
    for (sample in stored) {
        if (fromUs != null && sample.tUs < fromUs) continue
        if (toUs != null && sample.tUs > toUs) continue
        if (samples.size >= MAX_SAMPLES_PER_RESPONSE) {
            truncated = true
            break
        }
        val frames = sample.pcs.map { pc ->
            val (image, imageOffset) = imageOf(pc)
            frameJson(pc, image, imageOffset)
        }
        samples += sampleJson(sample.tUs, sample.weight, frames)
    }
    return SamplesResponse(samples, truncated, droppedSamples, buildId)
}

/** Mirrors `BaseName` of KMPMemoryDomain.cpp. */
private fun baseName(path: String): String =
    if (path.contains('/')) path.substringAfterLast('/') else path

/** Mirrors `ResolveFrameImage`: a mapped pc gets image + offset, an unmapped one keeps the raw pc. */
private fun resolveFrameImage(pc: Long, maps: List<MapsEntry>): Pair<String, Long> {
    for (entry in maps) {
        if (pc >= entry.startAddr && pc < entry.endAddr) {
            return baseName(entry.soPath) to (pc - entry.startAddr)
        }
    }
    return "" to pc
}

/** Mirrors the `HeapEvent::Kind` of DfxHeapSampler.h. */
private enum class HeapEventKind { ALLOC_SAMPLE, GC_START, GC_END, STW_ENTER, STW_EXIT }

/** Mirrors the `type` names `DrainSamplerEvents` writes into the gcTimeline. */
private fun timelineType(kind: HeapEventKind): String = when (kind) {
    HeapEventKind.GC_START -> "gcStart"
    HeapEventKind.GC_END -> "gcEnd"
    HeapEventKind.STW_ENTER -> "stwEnter"
    HeapEventKind.STW_EXIT -> "stwExit"
    HeapEventKind.ALLOC_SAMPLE -> error("allocation samples go to the sample store, not the timeline")
}

/** Mirrors the wall-clock shift of `DrainSamplerEvents`. */
private fun timelineWallMs(eventTUs: Long, monoNowUs: Long, wallNowMs: Long): Long =
    if (monoNowUs >= eventTUs) wallNowMs - (monoNowUs - eventTUs) / 1000 else wallNowMs

// ---------------------------------------------------------------------------------------------
// Mirrors of the poll-loop / sampler state machines.
// ---------------------------------------------------------------------------------------------

/** Mirrors the heap data point trigger of `PollLoop`. */
private fun shouldEmitHeapPoint(allocatedBytes: Long, lastReported: Long, threshold: Long): Boolean =
    allocatedBytes != 0L &&
        (allocatedBytes >= lastReported + threshold || allocatedBytes < lastReported)

/** Mirrors `AppendBounded` and the drop accounting of both response buffers. */
private class BoundedQueue<T>(private val capacity: Int) {
    private val items = ArrayDeque<T>()
    private var dropped = 0L

    val size: Int get() = items.size

    fun offer(item: T) {
        if (items.size >= capacity) {
            items.removeFirst()
            dropped++
        }
        items += item
    }

    fun snapshot(): List<T> = items.toList()

    /** Mirrors `Take*PayloadLocked`: drains the buffer and resets the drop counter. */
    fun take(): Pair<List<T>, Long> {
        val taken = items.toList()
        items.clear()
        val taken_dropped = dropped
        dropped = 0L
        return taken to taken_dropped
    }

    fun takeDropped(): Long {
        val taken = dropped
        dropped = 0L
        return taken
    }
}

/** Mirrors the batched flush decision of `FlushBatches`. */
private class FlushScheduler(var lastHeapFlushMs: Long, var lastTimelineFlushMs: Long) {
    fun heapDue(pointCount: Int, wallNowMs: Long): Boolean =
        pointCount >= HEAP_FLUSH_POINTS ||
            (pointCount > 0 && wallNowMs - lastHeapFlushMs >= FLUSH_INTERVAL_MS)

    fun timelineDue(entryCount: Int, wallNowMs: Long): Boolean =
        entryCount > 0 && wallNowMs - lastTimelineFlushMs >= FLUSH_INTERVAL_MS
}

/** Mirrors the wall-clock jump tracking of `PollLoop` (sampled every tick, attached once). */
private class WallJumpTracker {
    private var haveTick = false
    private var lastTickMonoUs = 0L
    private var lastTickWallMs = 0L
    var pending: Long? = null
        private set

    fun tick(wallMs: Long, monoUs: Long) {
        if (haveTick) {
            val skew = (wallMs - lastTickWallMs) - (monoUs - lastTickMonoUs) / 1000
            if (skew > WALL_JUMP_TOLERANCE_MS || skew < -WALL_JUMP_TOLERANCE_MS) {
                pending = skew
            }
        }
        lastTickMonoUs = monoUs
        lastTickWallMs = wallMs
        haveTick = true
    }

    /** Attaches the pending jump to the next produced record and clears it. */
    fun attach(): Long? {
        val value = pending
        pending = null
        return value
    }
}

/** Mirrors the allocation hot path of `noteAllocation`. */
private class AllocationSampler(var enabled: Boolean = true, var every: Long = DEFAULT_SAMPLE_EVERY) {
    private var counter = 0L

    fun noteAllocation(): StoredSample? {
        if (!enabled) return null
        counter += 1
        if (every == 0L || counter % every != 0L) return null
        // Sampled profiling: one stack every `every` allocations, and the sample stands for all of them.
        return StoredSample(tUs = counter, weight = every, pcs = emptyList())
    }
}

/** Mirrors the bounded sample store of DfxHeapSampler. */
private class SampleStore(private val capacity: Int = MAX_STORED_SAMPLES) {
    private val samples = ArrayDeque<StoredSample>()
    private var dropped = 0L

    fun store(sample: StoredSample) {
        if (samples.size >= capacity) {
            samples.removeFirst()
            dropped++
        }
        samples += sample
    }

    fun snapshot(): List<StoredSample> = samples.toList()

    fun takeDropped(): Long {
        val taken = dropped
        dropped = 0L
        return taken
    }
}

/** Mirrors the process-wide sampling state the domain mutates. */
private class SamplerState(
    var threshold: Long = DEFAULT_THRESHOLD_BYTES,
    var lastReported: Long = 0L,
    var liveBytes: Long = 0L,
) {
    /** Mirrors `setSamplingSize`: validate, swap, and restart the threshold baseline. */
    fun applySamplingSize(requested: Long): Pair<Long, Long>? {
        if (requested < MIN_THRESHOLD_BYTES || requested > MAX_THRESHOLD_BYTES) {
            return null
        }
        val previous = threshold
        threshold = requested
        lastReported = 0L
        return previous to requested
    }
}

/** Mirrors `setSampleEvery`: 0 restores the default instead of disabling sampling. */
private fun normalizeSampleEvery(every: Long): Long = if (every == 0L) DEFAULT_SAMPLE_EVERY else every

/** Mirrors the `StackTrace<kMaxFrames>` depth cap of one allocation sample. */
private fun clipFrames(pcs: List<Long>): List<Long> = pcs.take(MAX_FRAMES)

// ---------------------------------------------------------------------------------------------
// Mirrors of the flat params parser of KMPMemoryDomain.cpp.
// ---------------------------------------------------------------------------------------------

private fun Char.isJsonWhitespace(): Boolean =
    this == ' ' || this == '\t' || this == '\r' || this == '\n'

/** Mirrors `FindJsonValue`: returns the index of the first non-space char of the value. */
private fun findJsonValue(json: String, key: String): Int? {
    val pattern = "\"" + key + "\""
    var pos = json.indexOf(pattern)
    if (pos < 0) return null
    pos += pattern.length
    while (pos < json.length && json[pos].isJsonWhitespace()) pos++
    if (pos >= json.length || json[pos] != ':') return null
    pos++
    while (pos < json.length && json[pos].isJsonWhitespace()) pos++
    return if (pos < json.length) pos else null
}

/** Mirrors `ExtractSignedField`; null means "not given". */
private fun extractSignedField(json: String, key: String): Long? {
    val pos = findJsonValue(json, key) ?: return null
    var index = pos
    var negative = false
    if (index < json.length && (json[index] == '-' || json[index] == '+')) {
        negative = json[index] == '-'
        index++
    }
    val digitsStart = index
    var value = 0L
    while (index < json.length && json[index] in '0'..'9') {
        value = value * 10 + (json[index] - '0')
        index++
    }
    if (index == digitsStart) return null
    return if (negative) -value else value
}

/** Mirrors `ExtractStringField`; null means "not given". */
private fun extractStringField(json: String, key: String): String? {
    val pos = findJsonValue(json, key) ?: return null
    if (json[pos] != '"') return null
    val start = pos + 1
    val end = json.indexOf('"', start)
    if (end < 0) return null
    return json.substring(start, end)
}

/** Mirrors the `fromUs`/`toUs` parsing: a negative bound is treated as "not given". */
private fun parseOptionalWindow(json: String, key: String): Long? =
    extractSignedField(json, key)?.takeIf { it >= 0L }

/** Mirrors the `scope` echo of `setSamplingSize` (defaults to "session"). */
private fun scopeOf(params: String): String = extractStringField(params, "scope") ?: "session"

/** First `"code"` value of a response (the transport code). */
private fun codeOf(response: String): Int =
    response.substringAfter("\"code\":").substringBefore(',').toInt()

/** First `"dfxCode"` value of a response (the business code). */
private fun dfxCodeOf(response: String): Int =
    response.substringAfter("\"dfxCode\":").substringBefore(',').toInt()

/**
 * Black-box tests for SR003 `KMPMemoryDomain` (the CDP face of DfxHeapSampler).
 *
 * The C++ domain is only reachable over the debug agent's WebSocket, so the wire contract is
 * mirrored here - exactly like OhosKmpHeapDomainTest does for SR004 - and checked directly:
 *
 *  1. Method surface and per-method payloads: enable (availableMetrics + size ladder +
 *     pollIntervalMs), disable (`{}`), setSamplingSize (receipt, scope echo, out-of-range and
 *     missing-parameter rejections), getSamplingSize (supported/unsupportedReason) and
 *     getAllocationSamples (samples/frames/sampleCount/truncated/droppedSamples/buildId).
 *  2. Event payloads: heapUsage (points + dropped), gcTimeline (events + dropped) and
 *     samplingSizeChanged (previous/current/changedBy/timestamp).
 *  3. The poll-loop rules that decide *when* those events exist: the allocated-bytes threshold
 *     (rise by a full threshold, fall unconditionally, zero means "no accounting"), the 16-point
 *     or 500 ms heap flush, the 500 ms-only timeline flush, the 256-record bounded buffers with
 *     drop-oldest accounting, the 200 ms wall-clock jump tolerance, and the sampler-side bounds
 *     (4096 queued events, 4096 stored samples, 32 frames per sample, 4096 allocations between
 *     captured stacks).
 */
class OhosKmpMemoryDomainTest {

    // ---------- Method and event surface ----------

    @Test
    fun testDomainMethodSurface() {
        // The domain answers exactly these five methods; anything else falls through to the
        // session dispatcher, which answers -32601 (Method not found).
        val handled = setOf(
            METHOD_ENABLE,
            METHOD_DISABLE,
            METHOD_SET_SAMPLING_SIZE,
            METHOD_GET_SAMPLING_SIZE,
            METHOD_GET_ALLOCATION_SAMPLES,
        )
        assertEquals(5, handled.size)
        assertEquals(
            setOf(
                "KMPMemory.enable",
                "KMPMemory.disable",
                "KMPMemory.setSamplingSize",
                "KMPMemory.getSamplingSize",
                "KMPMemory.getAllocationSamples",
            ),
            handled,
        )
        assertTrue(handled.all { it.startsWith(DOMAIN_PREFIX + ".") })
        assertFalse("KMPMemory.getStatus" in handled)
        assertFalse("KMPMemory.setThreshold" in handled)
    }

    @Test
    fun testDomainEventSurface() {
        val events = setOf(EVENT_HEAP_USAGE, EVENT_GC_TIMELINE, EVENT_SAMPLING_SIZE_CHANGED)
        assertEquals(3, events.size)
        assertEquals(
            setOf("KMPMemory.heapUsage", "KMPMemory.gcTimeline", "KMPMemory.samplingSizeChanged"),
            events,
        )
        assertTrue(events.all { it.startsWith(DOMAIN_PREFIX + ".") })
        // Allocation samples are pulled through getAllocationSamples, never pushed as an event.
        assertFalse("KMPMemory.allocationSamples" in events)
    }

    @Test
    fun testBoundedBufferAndCadenceConstants() {
        assertEquals(20L, POLL_INTERVAL_MS)
        assertEquals(16, HEAP_FLUSH_POINTS)
        assertEquals(500L, FLUSH_INTERVAL_MS)
        assertEquals(256, MAX_BUFFERED_RECORDS)
        assertEquals(200L, WALL_JUMP_TOLERANCE_MS)
        assertEquals(128, MAX_SAMPLES_PER_RESPONSE)
        assertEquals(4096, MAX_QUEUED_EVENTS)
        assertEquals(4096, MAX_STORED_SAMPLES)
        assertEquals(32, MAX_FRAMES)
        // A full count-flush batch must fit in the bounded response buffer.
        assertTrue(HEAP_FLUSH_POINTS < MAX_BUFFERED_RECORDS)
        // min < default < max: the ladder the panel renders.
        assertTrue(MIN_THRESHOLD_BYTES < DEFAULT_THRESHOLD_BYTES)
        assertTrue(DEFAULT_THRESHOLD_BYTES < MAX_THRESHOLD_BYTES)
        assertEquals(32768L, DEFAULT_THRESHOLD_BYTES)
        assertEquals(1024L, MIN_THRESHOLD_BYTES)
        assertEquals(1048576L, MAX_THRESHOLD_BYTES)
        assertEquals(4096L, DEFAULT_SAMPLE_EVERY)
    }

    // ---------- KMPMemory.enable ----------

    @Test
    fun testEnableResponseCarriesAvailableMetricsAndSizes() {
        val response = okResponse(1, enableResult(samplingSize = DEFAULT_THRESHOLD_BYTES))
        assertEquals(
            "{\"id\":1,\"result\":{\"availableMetrics\":{\"allocatedBytes\":true,\"liveBytes\":true," +
                "\"gcTimeline\":true,\"allocationSamples\":true},\"samplingSize\":32768," +
                "\"defaultSize\":32768,\"minSize\":1024,\"maxSize\":1048576,\"pollIntervalMs\":20}}",
            response,
        )
        assertTrue(response.contains("\"allocationSamples\":true"))
        assertTrue(response.contains("\"pollIntervalMs\":20"))
        assertFalse(response.contains("\"error\""))
    }

    @Test
    fun testEnableOnCmcCrtReportsDegradedMetrics() {
        // CMC/CRT (the OHOS default) has no allocation accounting and no GCHandle/STW callbacks:
        // the three heap metrics go false, but allocation sampling stays available.
        val result = enableResult(
            DEFAULT_THRESHOLD_BYTES,
            allocatedBytes = false,
            liveBytes = false,
            gcTimeline = false,
        )
        assertTrue(result.contains("\"allocatedBytes\":false"))
        assertTrue(result.contains("\"liveBytes\":false"))
        assertTrue(result.contains("\"gcTimeline\":false"))
        assertTrue(result.contains("\"allocationSamples\":true"))
        // The size ladder is reported either way, so the panel can show the disabled state.
        assertTrue(result.contains("\"defaultSize\":32768"))
        assertTrue(result.contains("\"minSize\":1024"))
        assertTrue(result.contains("\"maxSize\":1048576"))
    }

    @Test
    fun testEnableReportsTheCurrentSamplingSizeNotTheDefault() {
        // samplingSize is the process-wide threshold, which a previous setSamplingSize may have moved.
        val result = enableResult(samplingSize = 65536L)
        assertTrue(result.contains("\"samplingSize\":65536"))
        assertTrue(result.contains("\"defaultSize\":32768"))
        assertFalse(result.contains("\"samplingSize\":32768"))
    }

    // ---------- KMPMemory.disable ----------

    @Test
    fun testDisableReturnsEmptyResult() {
        // disable only tears the poll thread down; it never reports state back.
        assertEquals("{\"id\":7,\"result\":{}}", okResponse(7, "{}"))
        assertFalse(okResponse(7, "{}").contains("\"error\""))
        assertFalse(okResponse(7, "{}").contains("availableMetrics"))
    }

    // ---------- KMPMemory.setSamplingSize ----------

    @Test
    fun testSetSamplingSizeReceipt() {
        val response = okResponse(
            2,
            setSamplingSizeResult(65536L, 32768L, 1_730_000_000_000L, "session"),
        )
        assertEquals(
            "{\"id\":2,\"result\":{\"appliedSize\":65536,\"previousSize\":32768," +
                "\"appliedAt\":1730000000000,\"scope\":\"session\"}}",
            response,
        )
        assertTrue(response.contains("\"appliedSize\":65536"))
        assertTrue(response.contains("\"previousSize\":32768"))
        assertTrue(response.contains("\"appliedAt\":"))
    }

    @Test
    fun testSetSamplingSizeEchoesTheScope() {
        assertEquals("session", scopeOf("{}"))
        assertEquals("process", scopeOf("{\"scope\":\"process\"}"))
        assertEquals("process", scopeOf("{\"samplingSize\":65536,\"scope\":\"process\"}"))
        // The value is echoed as parsed, even when it is empty: both scopes share the
        // process-wide threshold, the field only tells the panel where the change came from.
        assertEquals("", scopeOf("{\"scope\":\"\"}"))
        assertTrue(
            setSamplingSizeResult(65536L, 32768L, 5L, "process")
                .contains("\"scope\":\"process\""),
        )
    }

    @Test
    fun testSetSamplingSizeBroadcastsSamplingSizeChanged() {
        val changedAt = 1_730_000_000_000L
        val event = eventFrame(
            EVENT_SAMPLING_SIZE_CHANGED,
            samplingSizeChangedPayload(32768L, 65536L, CHANGED_BY_DEVTOOLS, changedAt),
        )
        assertEquals(
            "{\"method\":\"KMPMemory.samplingSizeChanged\",\"params\":{\"previousSize\":32768," +
                "\"currentSize\":65536,\"changedBy\":\"devtools\",\"timestamp\":1730000000000}}",
            event,
        )
        // The receipt and the event share one clock reading: appliedAt == timestamp.
        val receipt = setSamplingSizeResult(65536L, 32768L, changedAt, "session")
        assertTrue(receipt.contains("\"appliedAt\":" + changedAt))
        assertTrue(event.contains("\"timestamp\":" + changedAt))
        assertEquals(changedAt.toString(), event.substringAfter("\"timestamp\":").substringBefore('}'))
    }

    @Test
    fun testChangedByVocabulary() {
        // changedBy is either the panel (a setSamplingSize request) or the app-side API.
        assertEquals(listOf("devtools", "app"), listOf(CHANGED_BY_DEVTOOLS, CHANGED_BY_APP))
        assertTrue(
            samplingSizeChangedPayload(1L, 2L, CHANGED_BY_DEVTOOLS, 3L)
                .contains("\"changedBy\":\"devtools\""),
        )
        assertTrue(
            samplingSizeChangedPayload(1L, 2L, CHANGED_BY_APP, 3L)
                .contains("\"changedBy\":\"app\""),
        )
        // The app-side payload keeps the same shape; only the origin differs.
        assertFalse(
            samplingSizeChangedPayload(1L, 2L, CHANGED_BY_APP, 3L).contains("devtools"),
        )
    }

    @Test
    fun testSetSamplingSizeRejectsOutOfRangeWithInvalidParams() {
        val response = outOfRangeError(3, 512L)
        assertEquals(
            "{\"id\":3,\"error\":{\"code\":-32602,\"message\":\"samplingSize out of range [1024, 1048576]\"," +
                "\"data\":{\"dfxCode\":20004,\"detail\":{\"minSize\":1024,\"maxSize\":1048576," +
                "\"requestedSize\":512}}}}",
            response,
        )
        assertEquals(CODE_INVALID_PARAMS, codeOf(response))
        assertEquals(DFX_INVALID_PARAMS, dfxCodeOf(response))
        assertFalse(response.contains("\"result\""), "a rejected change must not look applied")
        // The rejection reports the accepted range and the offending value.
        assertTrue(response.contains("\"minSize\":1024"))
        assertTrue(response.contains("\"maxSize\":1048576"))
        assertTrue(response.contains("\"requestedSize\":512"))
    }

    @Test
    fun testSetSamplingSizeBoundariesAreInclusiveAndRejectionsKeepTheValue() {
        val state = SamplerState()
        assertEquals(32768L to 1024L, state.applySamplingSize(1024L))
        assertEquals(1024L to 1048576L, state.applySamplingSize(1048576L))
        // Out of range: rejected with -32602 and the process-wide value is untouched.
        for (bad in listOf(0L, 1L, 1023L, 1048577L, 1_000_000_000L)) {
            assertNull(state.applySamplingSize(bad), "samplingSize=$bad must be rejected")
            assertEquals(MAX_THRESHOLD_BYTES, state.threshold)
            assertEquals(CODE_INVALID_PARAMS, codeOf(outOfRangeError(9, bad)))
        }
        assertTrue(
            outOfRangeError(9, 1048577L)
                .contains("\"detail\":{\"minSize\":1024,\"maxSize\":1048576,\"requestedSize\":1048577}"),
        )
    }

    @Test
    fun testSetSamplingSizeRequiresTheParameter() {
        val response = missingSamplingSizeError(4)
        assertEquals(
            "{\"id\":4,\"error\":{\"code\":-32602,\"message\":\"params.samplingSize is required\"," +
                "\"data\":{\"dfxCode\":20004,\"detail\":{}}}}",
            response,
        )
        assertEquals(CODE_INVALID_PARAMS, codeOf(response))
        assertEquals(DFX_INVALID_PARAMS, dfxCodeOf(response))
        // Missing / non-numeric / look-alike keys all fail the lookup.
        assertNull(extractSignedField("{}", "samplingSize"))
        assertNull(extractSignedField("{\"size\":1024}", "samplingSize"))
        assertNull(extractSignedField("{\"samplingSize\":}", "samplingSize"))
        assertNull(extractSignedField("{\"oldSamplingSize\":1}", "samplingSize"))
        assertEquals(65536L, extractSignedField("{\"samplingSize\":65536}", "samplingSize"))
    }

    @Test
    fun testSetSamplingSizeResetsTheThresholdBaseline() {
        val state = SamplerState(lastReported = 100_000L, liveBytes = 262_144L)
        assertEquals(32768L to 65536L, state.applySamplingSize(65536L))
        // The baseline of the last emitted point no longer compares against the new threshold.
        assertEquals(0L, state.lastReported)
        // Live bytes are not touched by a sampling-size change.
        assertEquals(262_144L, state.liveBytes)
        assertEquals(65536L, state.threshold)
    }

    // ---------- KMPMemory.getSamplingSize ----------

    @Test
    fun testGetSamplingSizeSupportedShape() {
        val result = getSamplingSizeResult(DEFAULT_THRESHOLD_BYTES, supported = true)
        assertEquals(
            "{\"samplingSize\":32768,\"defaultSize\":32768,\"minSize\":1024,\"maxSize\":1048576," +
                "\"supported\":true}",
            result,
        )
        assertFalse(result.contains("unsupportedReason"))
        assertEquals(
            "{\"id\":5,\"result\":" + result + "}",
            okResponse(5, result),
        )
    }

    @Test
    fun testGetSamplingSizeUnsupportedCarriesReason() {
        val result = getSamplingSizeResult(DEFAULT_THRESHOLD_BYTES, supported = false)
        assertTrue(result.contains("\"supported\":false"))
        assertTrue(result.contains("\"unsupportedReason\":" + quoted(UNSUPPORTED_REASON)))
        assertTrue(result.contains("CMC/CRT"))
        assertTrue(result.contains("getAllocationSamples"))
        // The ladder is still reported so the panel can render the disabled input.
        assertTrue(result.contains("\"samplingSize\":32768"))
        assertTrue(result.contains("\"defaultSize\":32768"))
        assertTrue(result.contains("\"minSize\":1024"))
        assertTrue(result.contains("\"maxSize\":1048576"))
    }

    @Test
    fun testGetSamplingSizeReflectsTheCurrentThreshold() {
        assertEquals(
            "{\"samplingSize\":1048576,\"defaultSize\":32768,\"minSize\":1024,\"maxSize\":1048576," +
                "\"supported\":true}",
            getSamplingSizeResult(MAX_THRESHOLD_BYTES, supported = true),
        )
    }

    // ---------- KMPMemory.getAllocationSamples ----------

    @Test
    fun testAllocationSamplesResponseShape() {
        val maps = listOf(MapsEntry(4096L, 8192L, "/data/app/libapp.so"))
        val stored = listOf(StoredSample(tUs = 1_000L, weight = 4096L, pcs = listOf(4219L)))
        val built = buildSamplesResponse(
            stored,
            fromUs = null,
            toUs = null,
            droppedSamples = 0L,
            buildId = "",
            imageOf = { pc -> resolveFrameImage(pc, maps) },
        )
        assertEquals(
            "{\"samples\":[{\"tUs\":1000,\"weight\":4096,\"frames\":[{\"pc\":4219," +
                "\"image\":\"libapp.so\",\"imageOffset\":123}]}],\"sampleCount\":1," +
                "\"truncated\":false,\"droppedSamples\":0,\"buildId\":\"\"}",
            built.json(),
        )
        assertEquals(
            "{\"id\":6,\"result\":" + built.json() + "}",
            okResponse(6, built.json()),
        )
        assertEquals(1, built.sampleCount)
        assertFalse(built.truncated)
        assertTrue(built.json().contains("\"weight\":4096"))
        assertTrue(built.json().contains("\"imageOffset\":123"))
        assertTrue(built.json().contains("\"buildId\":\"\""))
    }

    @Test
    fun testFrameResolutionKeepsRawPcWhenUnmapped() {
        val maps = listOf(MapsEntry(4096L, 8192L, "/data/app/libapp.so"))
        assertEquals("libapp.so" to 123L, resolveFrameImage(4219L, maps))
        // Upper bound is exclusive in ResolveFrameImage.
        assertEquals("" to 8192L, resolveFrameImage(8192L, maps))
        // Not mapped (or maps unreadable): image stays empty and imageOffset is the raw pc.
        assertEquals("" to 0xDEADBEEFL, resolveFrameImage(0xDEADBEEFL, maps))
        assertEquals("" to 4096L, resolveFrameImage(4096L, emptyList()))
        // Only the file name is reported: the host symbolizes by module + offset.
        assertEquals("libapp.so", baseName("/data/app/libapp.so"))
        assertEquals("libapp.so", baseName("libapp.so"))
    }

    @Test
    fun testAllocationSamplesWindowIsInclusiveAndNegativeMeansUnbounded() {
        val stored = listOf(
            StoredSample(1_000L, 4096L, listOf(1L)),
            StoredSample(2_000L, 4096L, listOf(2L)),
            StoredSample(3_000L, 4096L, listOf(3L)),
        )
        fun windowed(fromUs: Long?, toUs: Long?) =
            buildSamplesResponse(stored, fromUs, toUs, 0L, "").sampleTUses()

        assertEquals(listOf(1_000L, 2_000L, 3_000L), windowed(null, null))
        assertEquals(listOf(2_000L, 3_000L), windowed(1_500L, 3_000L))
        assertEquals(listOf(2_000L, 3_000L), windowed(2_000L, null))
        assertEquals(listOf(1_000L, 2_000L), windowed(null, 2_000L))
        // Both bounds are inclusive.
        assertEquals(listOf(2_000L), windowed(2_000L, 2_000L))
        assertEquals(emptyList(), windowed(3_001L, null))
        // The params parser treats a negative bound as "not given", not as a filter.
        assertNull(parseOptionalWindow("{\"fromUs\":-1}", "fromUs"))
        assertNull(parseOptionalWindow("{\"toUs\":-1}", "toUs"))
        assertEquals(0L, parseOptionalWindow("{\"fromUs\":0}", "fromUs"))
        assertEquals(1_000L, parseOptionalWindow("{\"fromUs\":1000}", "fromUs"))
        assertNull(parseOptionalWindow("{}", "fromUs"))
        assertNull(parseOptionalWindow("{\"delayUs\":1000}", "fromUs"))
    }

    @Test
    fun testAllocationSamplesTruncateAtResponseCap() {
        // The Host requests a window, not the whole store: one CDP frame is capped at 1 MiB.
        val exact = (1..MAX_SAMPLES_PER_RESPONSE).map { StoredSample(it.toLong(), 4096L, listOf(it.toLong())) }
        val exactBuilt = buildSamplesResponse(exact, null, null, 0L, "")
        assertEquals(128, exactBuilt.sampleCount)
        assertFalse(exactBuilt.truncated, "128 samples fit exactly")

        val stored = (1..200).map { StoredSample(it.toLong(), 4096L, listOf(it.toLong())) }
        val built = buildSamplesResponse(stored, null, null, 0L, "")
        assertEquals(MAX_SAMPLES_PER_RESPONSE, built.sampleCount)
        assertTrue(built.truncated)
        assertTrue(built.json().contains("\"truncated\":true"))
        assertTrue(built.json().contains("\"sampleCount\":128"))
        // Truncated samples were not dropped by the store, so they are not counted as drops.
        assertEquals(0L, built.droppedSamples)
        // The oldest 128 samples of the window are the ones returned, in monotonic order.
        assertEquals((1L..128L).toList(), built.sampleTUses())
    }

    @Test
    fun testAllocationSamplesDroppedSamplesIsOneShot() {
        val store = SampleStore()
        repeat(MAX_STORED_SAMPLES + 5) {
            store.store(StoredSample(it.toLong(), 4096L, listOf(it.toLong())))
        }
        assertEquals(MAX_STORED_SAMPLES, store.snapshot().size)
        // Oldest dropped: the snapshot starts at tUs == 5.
        assertEquals(5L, store.snapshot().first().tUs)
        assertEquals((MAX_STORED_SAMPLES + 4).toLong(), store.snapshot().last().tUs)
        // takeDroppedSamples() resets the counter: the second response reports 0.
        assertEquals(5L, store.takeDropped())
        assertEquals(0L, store.takeDropped())
        // The drop count is reported next to the samples in the same response and is reset by
        // the very call that reports it.
        val built = buildSamplesResponse(emptyList(), null, null, 5L, "")
        assertTrue(built.json().contains("\"droppedSamples\":5"))
        assertFalse(built.json().contains("\"droppedSamples\":0"))
    }

    @Test
    fun testBuildIdShape() {
        // BuildIdUtils renders an ELF build id as 40 lowercase hex chars; the domain reports ""
        // when it cannot be resolved (non-ELF image or an image without a readable note).
        fun validBuildId(value: String): Boolean = value.isEmpty() || value.matches(Regex("[0-9a-f]{40}"))

        assertTrue(validBuildId(""))
        assertTrue(validBuildId("0123456789abcdef0123456789abcdef01234567"))
        assertFalse(validBuildId("0123456789ABCDEF0123456789ABCDEF01234567"))
        assertFalse(validBuildId("abc"))
        assertTrue(
            buildSamplesResponse(emptyList(), null, null, 0L, "").json()
                .contains("\"buildId\":\"\""),
        )
    }

    // ---------- KMPMemory.heapUsage ----------

    @Test
    fun testHeapUsagePayloadShape() {
        val point = heapPointJson(32768L, 0L, 1_000_000L, 1_730_000_000_000L, wallJump = false)
        assertEquals(
            "{\"allocatedBytes\":32768,\"liveBytes\":0,\"tUs\":1000000," +
                "\"wallMs\":1730000000000,\"wallJump\":false}",
            point,
        )
        val payload = heapUsagePayload(listOf(point), dropped = 0L)
        assertEquals("{\"points\":[" + point + "],\"dropped\":0}", payload)
        val frame = eventFrame(EVENT_HEAP_USAGE, payload)
        assertEquals(
            "{\"method\":\"KMPMemory.heapUsage\",\"params\":{\"points\":[{\"allocatedBytes\":32768," +
                "\"liveBytes\":0,\"tUs\":1000000,\"wallMs\":1730000000000,\"wallJump\":false}]," +
                "\"dropped\":0}}",
            frame,
        )
        assertFalse(payload.contains("\"events\""))
    }

    @Test
    fun testHeapUsagePointCarriesWallJumpWhenDetected() {
        val point = heapPointJson(
            allocatedBytes = 32768L,
            liveBytes = 262_144L,
            tUs = 1_000_000L,
            wallMs = 1_730_000_000_000L,
            wallJump = true,
            wallJumpMs = -1_500L,
        )
        assertTrue(point.contains("\"wallJump\":true"))
        assertTrue(point.contains("\"wallJumpMs\":-1500"))
        // wallJumpMs is only present when the marker is set.
        assertFalse(
            heapPointJson(1L, 1L, 1L, 1L, wallJump = false).contains("wallJumpMs"),
        )
    }

    @Test
    fun testHeapPointTriggeredByThresholdIncrease() {
        // Emitted when allocatedBytes moved by at least the threshold since the last point.
        assertFalse(shouldEmitHeapPoint(allocatedBytes = 0L, lastReported = 0L, threshold = 32768L))
        assertFalse(shouldEmitHeapPoint(32_767L, 0L, 32_768L))
        assertTrue(shouldEmitHeapPoint(32_768L, 0L, 32_768L))
        // The baseline moves to the emitted reading: the next point needs another full threshold.
        assertFalse(shouldEmitHeapPoint(65_535L, 32_768L, 32_768L))
        assertTrue(shouldEmitHeapPoint(65_536L, 32_768L, 32_768L))
        // A larger configured threshold is honoured just the same.
        assertFalse(shouldEmitHeapPoint(1_048_575L, 0L, 1_048_576L))
        assertTrue(shouldEmitHeapPoint(1_048_576L, 0L, 1_048_576L))
    }

    @Test
    fun testHeapPointTriggeredOnAnyDecrease() {
        // A drop is emitted unconditionally: the panel must see every freed byte, not only a
        // full threshold of it.
        assertTrue(shouldEmitHeapPoint(65_535L, 65_536L, 32_768L))
        assertTrue(shouldEmitHeapPoint(1L, 1_048_576L, 32_768L))
        // ... except a zero reading, which means "this allocator has no accounting", not "empty".
        assertFalse(shouldEmitHeapPoint(0L, 65_536L, 32_768L))
        // No movement, no point.
        assertFalse(shouldEmitHeapPoint(65_536L, 65_536L, 32_768L))
    }

    @Test
    fun testHeapBatchFlushesAtSixteenPoints() {
        val buffer = BoundedQueue<String>(MAX_BUFFERED_RECORDS)
        val scheduler = FlushScheduler(lastHeapFlushMs = 0L, lastTimelineFlushMs = 0L)
        repeat(HEAP_FLUSH_POINTS - 1) { buffer.offer("p" + it) }
        assertFalse(scheduler.heapDue(buffer.size, wallNowMs = 0L))
        buffer.offer("p15")
        assertEquals(HEAP_FLUSH_POINTS, buffer.size)
        assertTrue(scheduler.heapDue(buffer.size, wallNowMs = 0L))
    }

    @Test
    fun testHeapBatchAlsoFlushesByTime() {
        val buffer = BoundedQueue<String>(MAX_BUFFERED_RECORDS)
        val scheduler = FlushScheduler(lastHeapFlushMs = 1_000L, lastTimelineFlushMs = 1_000L)
        buffer.offer("one")
        // 500 ms after the previous flush a single point is flushed.
        assertFalse(scheduler.heapDue(buffer.size, wallNowMs = 1_499L))
        assertTrue(scheduler.heapDue(buffer.size, wallNowMs = 1_500L))
        // An empty buffer never produces an event, however long it has been idle.
        val empty = BoundedQueue<String>(MAX_BUFFERED_RECORDS)
        assertFalse(scheduler.heapDue(empty.size, wallNowMs = 60_000L))
    }

    @Test
    fun testTakeResetsTheFillClockAndDropCounter() {
        val buffer = BoundedQueue<String>(MAX_BUFFERED_RECORDS)
        repeat(MAX_BUFFERED_RECORDS + 44) { buffer.offer("rec" + it) }
        assertEquals(MAX_BUFFERED_RECORDS, buffer.size)
        val (records, dropped) = buffer.take()
        assertEquals(44L, dropped)
        assertEquals(MAX_BUFFERED_RECORDS, records.size)
        // Drop-oldest: the first 44 records are gone, the newest 256 are kept in order.
        assertEquals("rec44", records.first())
        assertEquals("rec299", records.last())
        assertEquals(0, buffer.size)
        // After the take, both the buffer and the drop counter start clean.
        assertEquals(0L, buffer.takeDropped())
        assertTrue(heapUsagePayload(records, dropped).contains("\"dropped\":44"))
        val (_, droppedSecond) = buffer.take()
        assertEquals(0L, droppedSecond)
    }

    @Test
    fun testBoundedHeapBufferDropsOldestAt256() {
        val buffer = BoundedQueue<String>(MAX_BUFFERED_RECORDS)
        repeat(300) { buffer.offer("p" + it) }
        assertEquals(256, buffer.size)
        val snapshot = buffer.snapshot()
        assertEquals("p44", snapshot.first())
        assertEquals("p299", snapshot.last())
        assertEquals(44L, buffer.takeDropped())
    }

    @Test
    fun testWallJumpTolerance() {
        assertEquals(200L, WALL_JUMP_TOLERANCE_MS)
        // A skew of exactly the tolerance is tolerated; one millisecond more is a jump.
        assertNull(detectWallJump(wallDeltaMs = 500L, monotonicDeltaMs = 300L))
        assertEquals(201L, detectWallJump(500L, 299L))
        assertEquals(-201L, detectWallJump(299L, 500L))
        // Clock adjustments below the tolerance are the normal case: no marker.
        assertNull(detectWallJump(20L, 20L))
        assertNull(detectWallJump(21L, 20L))
        assertNull(detectWallJump(0L, 0L))
    }

    @Test
    fun testPendingWallJumpIsAttachedOnlyOnce() {
        val tracker = WallJumpTracker()
        tracker.tick(wallMs = 1_000L, monoUs = 1_000_000L) // first tick: no baseline yet
        assertNull(tracker.pending)
        // Wall advanced 2_600 ms while the monotonic clock advanced 501 ms: skew 2_099 ms.
        tracker.tick(wallMs = 3_600L, monoUs = 1_501_000L)
        assertEquals(2_099L, tracker.pending)
        // The marker is attached to the next produced record, then cleared.
        assertEquals(2_099L, tracker.attach())
        assertNull(tracker.pending)
        assertNull(tracker.attach())
        // The following tick compares against the latest tick again.
        tracker.tick(wallMs = 3_620L, monoUs = 1_521_000L)
        assertNull(tracker.pending)
    }

    // ---------- KMPMemory.gcTimeline ----------

    @Test
    fun testGcTimelineEventTypes() {
        assertEquals("gcStart", timelineType(HeapEventKind.GC_START))
        assertEquals("gcEnd", timelineType(HeapEventKind.GC_END))
        assertEquals("stwEnter", timelineType(HeapEventKind.STW_ENTER))
        assertEquals("stwExit", timelineType(HeapEventKind.STW_EXIT))
        assertEquals(
            setOf("gcStart", "gcEnd", "stwEnter", "stwExit"),
            listOf(
                HeapEventKind.GC_START,
                HeapEventKind.GC_END,
                HeapEventKind.STW_ENTER,
                HeapEventKind.STW_EXIT,
            ).map { timelineType(it) }.toSet(),
        )
        // Allocation samples are not timeline entries: they go to the sample store instead.
        assertFailsWith<IllegalStateException> { timelineType(HeapEventKind.ALLOC_SAMPLE) }
    }

    @Test
    fun testTimelineEntryCarriesLiveBytesOnlyForGcEnd() {
        val gcEnd = timelineEntryJson(
            timelineType(HeapEventKind.GC_END),
            startUs = 1_000_000L,
            wallMs = 1_730_000_000_000L,
            epoch = 7L,
            liveBytes = 262_144L,
        )
        assertEquals(
            "{\"type\":\"gcEnd\",\"startUs\":1000000,\"wallMs\":1730000000000,\"epoch\":7," +
                "\"liveBytes\":262144,\"wallJump\":false}",
            gcEnd,
        )
        // The other three kinds have no heap reading, but always carry their epoch.
        for (kind in listOf(HeapEventKind.GC_START, HeapEventKind.STW_ENTER, HeapEventKind.STW_EXIT)) {
            val entry = timelineEntryJson(timelineType(kind), 1L, 2L, epoch = 7L)
            assertFalse(entry.contains("liveBytes"), "unexpected liveBytes for $kind")
            assertTrue(entry.contains("\"epoch\":7"))
            assertTrue(entry.contains("\"wallJump\":false"))
        }
    }

    @Test
    fun testGcTimelinePayloadShape() {
        val entry = timelineEntryJson("gcStart", 1_000_000L, 1_730_000_000_000L, epoch = 7L)
        val payload = gcTimelinePayload(listOf(entry), dropped = 3L)
        assertEquals("{\"events\":[" + entry + "],\"dropped\":3}", payload)
        assertEquals(
            "{\"method\":\"KMPMemory.gcTimeline\",\"params\":{\"events\":[{\"type\":\"gcStart\"," +
                "\"startUs\":1000000,\"wallMs\":1730000000000,\"epoch\":7,\"wallJump\":false}]," +
                "\"dropped\":3}}",
            eventFrame(EVENT_GC_TIMELINE, payload),
        )
        assertFalse(payload.contains("\"points\""))
    }

    @Test
    fun testTimelinePreservesSamplerOrderAndEpoch() {
        val kinds = listOf(
            HeapEventKind.GC_START,
            HeapEventKind.STW_ENTER,
            HeapEventKind.GC_END,
            HeapEventKind.STW_EXIT,
        )
        val entries = kinds.mapIndexed { index, kind ->
            timelineEntryJson(
                timelineType(kind),
                startUs = index.toLong(),
                wallMs = index.toLong(),
                epoch = 11L,
                liveBytes = if (kind == HeapEventKind.GC_END) 4096L else null,
            )
        }
        assertEquals(
            "{\"type\":\"gcStart\",\"startUs\":0,\"wallMs\":0,\"epoch\":11,\"wallJump\":false}",
            entries.first(),
        )
        assertEquals(
            "{\"type\":\"stwExit\",\"startUs\":3,\"wallMs\":3,\"epoch\":11,\"wallJump\":false}",
            entries.last(),
        )
        val payload = gcTimelinePayload(entries, dropped = 0L)
        // Order is preserved: the domain drains the queue front to back.
        assertEquals(listOf("gcStart", "stwEnter", "gcEnd", "stwExit"), entries.map { it.substringAfter("\"type\":\"").substringBefore('"') })
        assertEquals(4, Regex("\"type\":").findAll(payload).count())
        // One GC owns all four events, all carrying its epoch.
        assertEquals(4, Regex("\"epoch\":11").findAll(payload).count())
    }

    @Test
    fun testTimelineWallClockIsBackdatedFromTheMonotonicTimestamp() {
        // eventWallMs = wallNow - (monoNow - event.tUs) / 1000, integer division, clamped to now.
        assertEquals(
            1_729_998_500L,
            timelineWallMs(eventTUs = 8_500_000L, monoNowUs = 10_000_000L, wallNowMs = 1_730_000_000L),
        )
        // An event timestamped in the future relative to the drain tick keeps "now".
        assertEquals(
            1_730_000_000L,
            timelineWallMs(eventTUs = 10_000_001L, monoNowUs = 10_000_000L, wallNowMs = 1_730_000_000L),
        )
    }

    @Test
    fun testTimelineEntryCarriesWallJumpWhenPending() {
        val entry = timelineEntryJson("stwEnter", 1L, 2L, epoch = 3L, wallJump = true, wallJumpMs = 2_500L)
        // The marker is appended last, after the optional liveBytes.
        assertTrue(entry.endsWith(",\"wallJump\":true,\"wallJumpMs\":2500}"))
        assertEquals(
            "{\"type\":\"gcEnd\",\"startUs\":1,\"wallMs\":2,\"epoch\":3,\"liveBytes\":4," +
                "\"wallJump\":true,\"wallJumpMs\":-7}",
            timelineEntryJson("gcEnd", 1L, 2L, 3L, liveBytes = 4L, wallJump = true, wallJumpMs = -7L),
        )
    }

    @Test
    fun testTimelineBatchFlushesByTimeOnly() {
        val scheduler = FlushScheduler(lastHeapFlushMs = 0L, lastTimelineFlushMs = 2_000L)
        assertFalse(scheduler.timelineDue(entryCount = 1, wallNowMs = 2_499L))
        assertTrue(scheduler.timelineDue(entryCount = 1, wallNowMs = 2_500L))
        // Unlike heap points, a GC storm is never flushed by count: 500 ms is already the
        // densest rate the panel can show.
        assertFalse(scheduler.timelineDue(entryCount = MAX_BUFFERED_RECORDS, wallNowMs = 2_499L))
        assertFalse(scheduler.timelineDue(entryCount = 0, wallNowMs = 60_000L))
    }

    // ---------- DfxHeapSampler side: density, bounds, snapshots ----------

    @Test
    fun testAllocationSamplingDensityAndWeight() {
        val sampler = AllocationSampler()
        val samples = (1..(DEFAULT_SAMPLE_EVERY * 3).toInt()).mapNotNull { sampler.noteAllocation() }
        // One stack every 4096 allocations; the sample weight is the density it stands for.
        assertEquals(3, samples.size)
        assertTrue(samples.all { it.weight == DEFAULT_SAMPLE_EVERY })
        assertEquals(listOf(4_096L, 8_192L, 12_288L), samples.map { it.tUs })
    }

    @Test
    fun testAllocationSamplingIsGuardedByTheEnableSwitch() {
        val sampler = AllocationSampler(enabled = false)
        repeat(DEFAULT_SAMPLE_EVERY.toInt() * 2) {
            assertNull(sampler.noteAllocation())
        }
        // The hot path returns before counting while sampling is off.
        sampler.enabled = true
        assertEquals(1, (1..(DEFAULT_SAMPLE_EVERY).toInt()).mapNotNull { sampler.noteAllocation() }.size)
    }

    @Test
    fun testCustomDensityAndZeroRestore() {
        val sampler = AllocationSampler(every = 7L)
        val samples = (1..21).mapNotNull { sampler.noteAllocation() }
        assertEquals(listOf(7L, 7L, 7L), samples.map { it.weight })
        // setSampleEvery(0) restores 4096 instead of storing 0 (which would never sample).
        assertEquals(DEFAULT_SAMPLE_EVERY, normalizeSampleEvery(0L))
        assertEquals(7L, normalizeSampleEvery(7L))
        assertEquals(1_048_576L, normalizeSampleEvery(1_048_576L))
    }

    @Test
    fun testSamplerEventQueueIsBoundedAndDroppedIsOneShot() {
        val queue = BoundedQueue<Int>(MAX_QUEUED_EVENTS)
        repeat(MAX_QUEUED_EVENTS + 3) { queue.offer(it) }
        assertEquals(MAX_QUEUED_EVENTS, queue.size)
        val snapshot = queue.snapshot()
        assertEquals(3, snapshot.first())
        assertEquals(MAX_QUEUED_EVENTS + 2, snapshot.last())
        assertEquals(3L, queue.takeDropped())
        assertEquals(0L, queue.takeDropped())
    }

    @Test
    fun testAllocationStackDepthIsCappedAt32() {
        assertEquals(32, MAX_FRAMES)
        val deep = (1..64).map { it.toLong() }
        assertEquals(MAX_FRAMES, clipFrames(deep).size)
        assertEquals(1L, clipFrames(deep).first())
        assertEquals(32L, clipFrames(deep).last())
        // Shallower stacks are kept as they are.
        assertEquals(listOf(1L, 2L, 3L), clipFrames(listOf(1L, 2L, 3L)))
        assertEquals(emptyList(), clipFrames(emptyList()))
    }

    // ---------- Cross-method state ----------

    @Test
    fun testSamplingSizeRoundTripAcrossMethods() {
        val state = SamplerState()
        assertEquals(32768L, state.threshold)
        assertEquals(32768L to 65536L, state.applySamplingSize(65536L))
        assertEquals(0L, state.lastReported)
        // A rejected change leaves the process-wide value untouched.
        assertNull(state.applySamplingSize(MAX_THRESHOLD_BYTES + 1))
        assertEquals(65536L, state.threshold)
        // Both getSamplingSize and the next enable report the mutated value, not the default.
        assertTrue(getSamplingSizeResult(state.threshold, supported = true).contains("\"samplingSize\":65536"))
        assertTrue(enableResult(state.threshold).contains("\"samplingSize\":65536"))
        assertTrue(enableResult(state.threshold).contains("\"defaultSize\":32768"))
    }

    // ---------- Error shapes ----------

    @Test
    fun testErrorShapeUsesTransportAndBusinessCodes() {
        // The standard JSON-RPC code stays in error.code; the business code always goes to
        // error.data.dfxCode, so several business codes can coexist under one transport code.
        assertEquals(-32000, CODE_SERVER_ERROR)
        assertEquals(-32602, CODE_INVALID_PARAMS)
        assertEquals(20004, DFX_INVALID_PARAMS)

        val serverError = dfxError(
            21,
            CODE_SERVER_ERROR,
            "heap sampler control failed",
            DFX_INVALID_PARAMS,
            "{\"reason\":\"sampler-unavailable\"}",
        )
        assertEquals(
            "{\"id\":21,\"error\":{\"code\":-32000,\"message\":\"heap sampler control failed\"," +
                "\"data\":{\"dfxCode\":20004,\"detail\":{\"reason\":\"sampler-unavailable\"}}}}",
            serverError,
        )
        assertEquals(CODE_SERVER_ERROR, codeOf(serverError))
        assertEquals(DFX_INVALID_PARAMS, dfxCodeOf(serverError))

        // The two rejections this domain actually owns are both -32602 / 20004.
        for (response in listOf(outOfRangeError(22, 0L), missingSamplingSizeError(23))) {
            assertEquals(CODE_INVALID_PARAMS, codeOf(response))
            assertEquals(DFX_INVALID_PARAMS, dfxCodeOf(response))
            assertTrue(response.contains("\"data\":{\"dfxCode\":"))
            assertFalse(response.contains("\"result\""))
        }
    }

    @Test
    fun testJsonValuesAreEscaped() {
        assertEquals("a\\\"b\\\\c", jsonEscape("a\"b\\c"))
        assertEquals("\"a\\\"b\"", quoted("a\"b"))
        assertEquals("\\u0001", jsonEscape("\u0001"))
        assertEquals("\\n\\t", jsonEscape("\n\t"))
        // The degraded reason is plain text, but it goes through the same escaper.
        assertTrue(
            getSamplingSizeResult(1L, supported = false)
                .contains("\"unsupportedReason\":" + quoted(UNSUPPORTED_REASON)),
        )
        // An image path with a quote stays inside the string literal.
        assertTrue(
            frameJson(1L, "/tmp/with\"quote/libapp.so", 2L)
                .contains("/tmp/with\\\"quote/libapp.so"),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Free helpers used by the tests above.
// ---------------------------------------------------------------------------------------------

/** Mirrors the wall-jump test of `PollLoop` (kept free-standing so it is trivially testable). */
private fun detectWallJump(wallDeltaMs: Long, monotonicDeltaMs: Long): Long? {
    val skew = wallDeltaMs - monotonicDeltaMs
    return if (skew > WALL_JUMP_TOLERANCE_MS || skew < -WALL_JUMP_TOLERANCE_MS) skew else null
}
