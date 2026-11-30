// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt

// Regression test for GRW-001: string construction paths captured raw C++ pointers
// to movable source objects across the target-string allocation. If GC relocates
// the source while the mutator is parked in that allocation,
// the copy reads stale from-space memory — corrupted content, usually without a crash.
// Covers Kotlin_String_unsafeStringFromCharArray (concatToString), Kotlin_ByteArray_
// unsafeStringFromUtf8{,OrThrow} (decodeToString) and Kotlin_String_subSequence (substring).
// Sources are built at runtime: literals are permanent objects and never move.
// Each source is allocated surrounded by soon-dead garbage so its region ends up
// sparse — dense regions are exempted from evacuation and would never move.
// Odd rounds mix in CJK chars so both the kLatin1 and kUTF16 branches are exercised
// whichever way the latin1Strings compiler default points.

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

import kotlin.test.*
import kotlin.concurrent.AtomicInt
import kotlin.native.runtime.GC
import kotlin.native.concurrent.Worker

private const val ROUNDS = 200

private val stop = AtomicInt(0)

// Background churn: keeps GC cycles running so the main thread's string-construction
// allocations park mid-cycle while the collector is moving objects.
private fun startChurnWorker(): Worker {
    val worker = Worker.start()
    worker.executeAfter(0L) {
        var sink: Any? = null
        var i = 0
        while (stop.value == 0) {
            sink = Array(64) { ByteArray(4096) }
            if (i % 8 == 0) GC.collect()
            i++
        }
        if (sink === stop) throw IllegalStateException("unreachable")
    }
    return worker
}

private fun charAt(index: Int, round: Int): Char =
    if (round % 2 == 1 && index % 13 == 0) '中' else ('!' + (index * 37 + 11) % 94)

private var ageSink: Any? = null

// Allocate the live object surrounded by soon-dead garbage: its region ends up
// mostly garbage, making it an evacuation candidate for the next GC.
private fun <T> aged(make: () -> T): T {
    repeat(16) { ageSink = ByteArray(16 * 1024) }
    val live = make()
    repeat(48) { ageSink = ByteArray(16 * 1024) }
    return live
}

@Test fun testConcatToStringMovingSource() {
    stop.value = 0
    val worker = startChurnWorker()
    try {
        for (round in 0 until ROUNDS) {
            val size = 16 * 1024 + (round % 7) * 1024
            val source = aged { CharArray(size) { charAt(it, round) } }
            val result = source.concatToString()
            assertEquals(size, result.length, "round $round: length")
            for (i in 0 until size step 997) {
                assertEquals(charAt(i, round), result[i], "round $round: content at $i")
            }
            assertEquals(charAt(size - 1, round), result[size - 1], "round $round: last char")
        }
    } finally {
        stop.value = 1
        worker.requestTermination().result
    }
}

@Test fun testDecodeToStringMovingSource() {
    stop.value = 0
    val worker = startChurnWorker()
    try {
        for (round in 0 until ROUNDS) {
            val size = 16 * 1024 + (round % 7) * 1024
            // ASCII payload; alternate rounds use the throwing decoder to cover both entries.
            val bytes = aged { ByteArray(size) { (32 + (it + round) % 95).toByte() } }
            val result = if (round % 2 == 0) bytes.decodeToString()
                         else bytes.decodeToString(throwOnInvalidSequence = true)
            assertEquals(size, result.length, "round $round: length")
            for (i in 0 until size step 997) {
                assertEquals((32 + (i + round) % 95).toChar(), result[i], "round $round: content at $i")
            }
            // Non-ASCII payload: forces the UTF-16 transcode path over the same raw pointer.
            val cn = "中文测试".repeat(1024 + round % 32)
            val decoded = cn.encodeToByteArray().decodeToString()
            assertEquals(cn.length, decoded.length, "round $round: utf16 length")
            assertEquals(cn[decoded.length / 2], decoded[decoded.length / 2], "round $round: utf16 mid")
        }
    } finally {
        stop.value = 1
        worker.requestTermination().result
    }
}

@Test fun testSubSequenceMovingSource() {
    stop.value = 0
    val worker = startChurnWorker()
    try {
        for (round in 0 until ROUNDS) {
            val size = 16 * 1024 + (round % 7) * 1024
            // Heap-built source (not a literal — literals are permanent and never move).
            val source = aged { CharArray(size) { charAt(it, round) }.concatToString() }
            val from = round % 128
            val to = size - (round % 64)
            val sub = source.substring(from, to)
            assertEquals(to - from, sub.length, "round $round: length")
            for (i in 0 until sub.length step 991) {
                assertEquals(charAt(from + i, round), sub[i], "round $round: content at $i")
            }
        }
        // Surrogate-pair boundaries: force the UTF-16 re-encode branch of subSequence.
        for (round in 0 until ROUNDS / 4) {
            val emoji = buildString { repeat(4096) { append("😀a") } }
            val esub = emoji.substring(1, emoji.length - 2) // start and end both land mid-pair
            assertEquals(emoji.length - 3, esub.length, "round $round: surrogate length")
            assertEquals('\uDE00', esub[0], "round $round: dangling low surrogate kept")
            assertEquals('\uD83D', esub[esub.length - 1], "round $round: dangling high surrogate kept")
        }
    } finally {
        stop.value = 1
        worker.requestTermination().result
    }
}
