/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 *
 * SR007 on-device reference chain: types and the parser for the runtime text protocol.
 * The protocol is produced by kotlin-native/runtime/src/mm/cpp/RefChain.cpp.
 */

package kotlin.native.runtime

/**
 * Budgets for [Debugging.resolveReferenceChain].
 *
 * The resolver always tries the shallow probe first and only falls back to the full search,
 * so [shallowTimeBudgetMs] bounds the common case and [timeBudgetMs] bounds the worst case.
 */
public data class ChainBudget(
    val shallowMaxHops: Int = 16,
    val shallowTimeBudgetMs: Int = 20,
    val shallowMaxVisited: Int = 50_000,
    val maxHops: Int = 64,
    val timeBudgetMs: Int = 300,
    val maxVisited: Int = 500_000,
    /**
     * Heap-size gate: a heap above this size is reported as [ChainStatus.HEAP_TOO_LARGE]
     * instead of walking it. 0 disables the gate. Only enforced where the allocator can
     * report a total, i.e. not in CRT builds (OHOS), where [footprintLimitBytes] applies.
     */
    val heapSizeLimitBytes: Long = 128L * 1024 * 1024,
    /**
     * Process-footprint gate, used where the allocator cannot report a heap total: on
     * OHOS/CRT builds this process's PSS is read from Hidebug and compared instead. 0
     * disables it; inert on platforms that cannot report the reading.
     */
    val footprintLimitBytes: Long = 512L * 1024 * 1024,
    /**
     * Upper bound for the "who holds the target" scan. The effective budget is capped at a
     * quarter of the level budget that produced the chain.
     */
    val referrerScanBudgetMs: Int = 20,
)

/**
 * Outcome of a chain resolution. Only [OK] carries a complete path; every other value
 * describes a degraded answer, and [ReferenceChain.firstReferrer] may still name a holder.
 */
public enum class ChainStatus {
    OK,
    /** The target was not reached within the hop budget. */
    TRUNCATED,
    /** The time or visit budget ran out before the target was reached. */
    BUDGET_EXCEEDED,
    /** The heap is larger than [ChainBudget.heapSizeLimitBytes]. */
    HEAP_TOO_LARGE,
    /** The walk covered the reachable heap and found no holder. */
    NOT_REACHABLE,
    /** The resolver could not run, e.g. its working set did not fit. */
    NOT_SUPPORTED,
    /** Another GC or heap dump holds the lock; retry later. */
    LOCK_BUSY,
    INVALID_ARGUMENT,
    /** The path could not be re-read after the mutators were resumed. */
    VERIFICATION_FAILED,
    /** The runtime reported a status this version does not know. */
    UNKNOWN,
}

/** Kind of the holding root the chain starts from. */
public enum class ChainRootKind {
    /** Global / static root, e.g. an object owned by a singleton. */
    GLOBAL,
    /** Thread root: a stack slot, TLS slot or local handle. */
    THREAD,
    /** Stable reference (kotlinx.cinterop StableRef). */
    STABLE_REF,
    UNKNOWN,
}

/** How the edge enters the next object. */
public enum class ChainHopKind {
    OBJECT,
    ARRAY,
}

/**
 * One edge of the chain: `owner.field -> next`, or `owner[index] -> next` for arrays.
 *
 * [address] is the ObjHeader address of the object the edge points to.
 */
public data class ChainHop(
    val kind: ChainHopKind,
    val ownerTypeName: String,
    val fieldName: String,
    val fieldIndex: Int,
    val arrayIndex: Int,
    val address: Long,
) {
    /**
     * True when the type carries no field name (Release build) and only [fieldIndex] is
     * available. The panel keeps the node and marks the field as unresolved.
     */
    val fieldUnresolved: Boolean
        get() = kind == ChainHopKind.OBJECT && fieldName.isEmpty()
}

/**
 * A resolved retaining path: `root -> ... -> target`.
 *
 * [path] is ordered from the holding root to the target, so `path.last()` points at the
 * leaked object itself. `hops == path.size`.
 */
public data class ReferenceChain(
    val status: ChainStatus,
    /** 1 = shallow probe answered, 2 = full search answered, 0 = no search produced a path. */
    val level: Int,
    val hops: Int,
    val rootKind: ChainRootKind,
    /** Objects the walk visited before answering. */
    val visitedObjects: Long,
    /** Time spent preparing the visited set. */
    val setupUs: Long,
    /** Time spent walking to the answer. */
    val walkUs: Long,
    /** Time spent on the bounded "who holds the target" scan. */
    val referrerScanUs: Long,
    /** A holding object, as an ObjHeader address; null when no holder was found. */
    val firstReferrer: Long?,
    /**
     * Holding objects found by the bounded scan. It is an exact total only when [status] is
     * [ChainStatus.NOT_REACHABLE] and [referrerScanComplete] is true; otherwise it is a
     * lower bound, because the walk stops at the first hit and the scan covers only the
     * objects visited before that.
     */
    val referrerCount: Int,
    /** False when the referrer scan stopped at its time or count limit. */
    val referrerScanComplete: Boolean,
    /** Addresses of up to 8 holding objects found by the scan. */
    val referrers: List<Long>,
    val path: List<ChainHop>,
) {
    val elapsedUs: Long get() = setupUs + walkUs + referrerScanUs
}

private fun splitTabs(line: String): List<String> {
    val fields = ArrayList<String>(8)
    var start = 0
    while (true) {
        val tab = line.indexOf('\t', start)
        if (tab < 0) {
            fields.add(line.substring(start))
            return fields
        }
        fields.add(line.substring(start, tab))
        start = tab + 1
    }
}

private fun parseAddress(text: String): Long {
    val body = text.removePrefix("0x").removePrefix("0X")
    if (body.isEmpty()) return 0L
    return body.toULongOrNull(16)?.toLong() ?: 0L
}

private fun parseStatus(name: String): ChainStatus = when (name) {
    "OK" -> ChainStatus.OK
    "TRUNCATED" -> ChainStatus.TRUNCATED
    "BUDGET_EXCEEDED" -> ChainStatus.BUDGET_EXCEEDED
    "HEAP_TOO_LARGE" -> ChainStatus.HEAP_TOO_LARGE
    "NOT_REACHABLE" -> ChainStatus.NOT_REACHABLE
    "NOT_SUPPORTED" -> ChainStatus.NOT_SUPPORTED
    "LOCK_BUSY" -> ChainStatus.LOCK_BUSY
    "INVALID_ARGUMENT" -> ChainStatus.INVALID_ARGUMENT
    "VERIFICATION_FAILED" -> ChainStatus.VERIFICATION_FAILED
    else -> ChainStatus.UNKNOWN
}

private fun parseRootKind(value: Int): ChainRootKind = when (value) {
    0 -> ChainRootKind.GLOBAL
    1 -> ChainRootKind.THREAD
    2 -> ChainRootKind.STABLE_REF
    else -> ChainRootKind.UNKNOWN
}

/**
 * Parses one record of the runtime text protocol. A malformed record never throws: the
 * chain is reported as [ChainStatus.UNKNOWN] with no path.
 */
internal fun parseReferenceChain(text: String): ReferenceChain {
    val lines = text.lineSequence().filter { it.isNotEmpty() }.toList()
    if (lines.isEmpty()) {
        return ReferenceChain(
            status = ChainStatus.UNKNOWN, level = 0, hops = 0, rootKind = ChainRootKind.UNKNOWN,
            visitedObjects = 0, setupUs = 0, walkUs = 0, referrerScanUs = 0,
            firstReferrer = null, referrerCount = 0, referrerScanComplete = false,
            referrers = emptyList(), path = emptyList(),
        )
    }
    val header = splitTabs(lines[0])
    val firstReferrer = parseAddress(header.getOrNull(8) ?: "")
    val path = ArrayList<ChainHop>(lines.size - 1)
    for (index in 1 until lines.size) {
        val fields = splitTabs(lines[index])
        if (fields.size < 6) continue
        path.add(
            ChainHop(
                kind = if (fields[0] == "1") ChainHopKind.ARRAY else ChainHopKind.OBJECT,
                ownerTypeName = fields[1],
                fieldName = fields[2],
                fieldIndex = fields[3].toIntOrNull() ?: -1,
                arrayIndex = fields[4].toIntOrNull() ?: -1,
                address = parseAddress(fields[5]),
            )
        )
    }
    val referrers = (header.getOrNull(11) ?: "")
        .split(',')
        .mapNotNull { entry -> entry.takeIf { it.isNotEmpty() }?.let { parseAddress(it) } }
    return ReferenceChain(
        status = parseStatus(header.getOrNull(0) ?: ""),
        level = header.getOrNull(1)?.toIntOrNull() ?: 0,
        hops = header.getOrNull(2)?.toIntOrNull() ?: path.size,
        rootKind = parseRootKind(header.getOrNull(3)?.toIntOrNull() ?: -1),
        visitedObjects = header.getOrNull(4)?.toLongOrNull() ?: 0L,
        setupUs = header.getOrNull(5)?.toLongOrNull() ?: 0L,
        walkUs = header.getOrNull(6)?.toLongOrNull() ?: 0L,
        referrerScanUs = header.getOrNull(7)?.toLongOrNull() ?: 0L,
        firstReferrer = firstReferrer.takeIf { it != 0L },
        referrerCount = header.getOrNull(9)?.toIntOrNull() ?: 0,
        referrerScanComplete = header.getOrNull(10) == "1",
        referrers = referrers,
        path = path,
    )
}
