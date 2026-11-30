/*
 * Copyright 2010-2023 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

@file:OptIn(NativeRuntimeApi::class)

package kotlin.native.runtime

import kotlin.native.internal.escapeAnalysis.Escapes
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.internal.InternalForKotlinNative

/**
 * __Note__: this API is unstable and may change in any release.
 *
 * A set of utilities for debugging Kotlin/Native runtime.
 */
@NativeRuntimeApi
@SinceKotlin("1.9")
public object Debugging {
    @Deprecated("Checked deinitialization is deprecated.")
    public var forceCheckedShutdown: Boolean = false

    /**
     * Whether the current thread's state allows running Kotlin code.
     *
     * Used by Kotlin/Native internal tests.
     * If it returns `false`, it's a bug.
     */
    @InternalForKotlinNative
    public val isThreadStateRunnable: Boolean
        get() = Debugging_isThreadStateRunnable()

    /**
     * Dump memory in binary format to the given POSIX file descriptor and
     * returns success flag.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpMemory")
    @Escapes.Nothing
    public external fun dumpMemory(fd: Long): Boolean

    /**
     * Starts a gzip-compressed memory dump in an isolated OHOS child process.
     * When [isStrip] is true, primitive-array payload bytes are omitted.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpMemoryAsync")
    @Escapes.Nothing
    public external fun dumpMemoryAsync(fd: Long, isStrip: Boolean): Boolean

    /**
     * Non-blocking heap dump: tries to acquire the GC/STW lock without waiting.
     *
     * @return [TryDumpMemoryResult.SUCCESS] on success,
     * [TryDumpMemoryResult.LOCK_BUSY] when another GC or dump holds the lock (retry later),
     * [TryDumpMemoryResult.FAILED] when the lock was acquired but the dump failed.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_tryDumpMemory")
    @Escapes.Nothing
    public external fun tryDumpMemoryRaw(fd: Long): Int

    public fun tryDumpMemory(fd: Long): TryDumpMemoryResult = when (tryDumpMemoryRaw(fd)) {
        1 -> TryDumpMemoryResult.SUCCESS
        0 -> TryDumpMemoryResult.LOCK_BUSY
        else -> TryDumpMemoryResult.FAILED
    }

    /**
     * Heap object identity used as kdump object id (`ObjHeader*` address).
     * Also the address form used by [ReferenceChain] hops.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_getObjectAddress")
    @Escapes.Nothing
    public external fun getObjectAddress(obj: Any): Long

    /**
     * In-app shortest strong retaining paths (SR007-C5).
     *
     * Acquires the GC lock and runs a stop-the-world search from ThreadRegistry roots
     * (same lock family as [tryDumpMemory]). Does **not** write a kdump file.
     *
     * Call from a Kotlin **Runnable** thread (e.g. LeakCanary detect path). Targets in
     * [objects] must remain strongly reachable for the duration of the call.
     *
     * @param objects leak suspects (batch shares one STW)
     * @param maxHops truncate after this many nodes (clamped to at least 1; default 64)
     * @param maxVisited visit budget (clamped to at least 1; default 500_000);
     *        unfinished targets become [RetainingPathComputeStatus.FALLBACK]
     * @param mode [RetainingPathMode.ROOTS_BFS] (default, lighter) or
     *        [RetainingPathMode.FULL_HEAP_TWO_PASS] (design two-pass, heavier / fuller graph)
     * @return [TryRetainingPathsResult.LockBusy] if lock held (retry later or [tryDumpMemory]);
     *         [TryRetainingPathsResult.Completed] with per-target status OK/NO_PATH/TRUNCATED/FALLBACK
     */
    public fun tryFindRetainingPaths(
        objects: Array<Any>,
        maxHops: Int = 64,
        maxVisited: Int = 500_000,
        mode: RetainingPathMode = RetainingPathMode.ROOTS_BFS,
        /**
         * Wall-clock budget for the stop-the-world walk (SR007 port). 0 disables it.
         * Keeps one freeze bounded (~300 ms) on a large heap: when it expires the unfinished
         * targets degrade to [RetainingPathComputeStatus.FALLBACK].
         */
        timeBudgetMs: Int = 300,
    ): TryRetainingPathsResult {
        if (objects.isEmpty()) {
            return TryRetainingPathsResult.Completed(emptyList())
        }
        val hops = if (maxHops < 1) 1 else maxHops
        val visited = if (maxVisited < 1) 1 else maxVisited
        val modeOrdinal = when (mode) {
            RetainingPathMode.ROOTS_BFS -> 0
            RetainingPathMode.FULL_HEAP_TWO_PASS -> 1
        }
        val raw = tryFindRetainingPathsRaw(objects, hops, visited, modeOrdinal, timeBudgetMs)
            ?: return TryRetainingPathsResult.LockBusy
        val paths = ArrayList<InAppRetainingPath>(raw.size)
        for (flat in raw) {
            paths.add(parseRetainingPathFlat(flat))
        }
        return TryRetainingPathsResult.Completed(paths)
    }

    /**
     * Native batch retaining-path. Signature objects may be read under STW; neither
     * [objects] nor the returned arrays are stored in globals (equivalent to Escapes(0)).
     * @param mode 0 = ROOTS_BFS, 1 = FULL_HEAP_TWO_PASS
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_tryFindRetainingPaths")
    @Escapes(0)
    private external fun tryFindRetainingPathsRaw(
        objects: Array<Any>,
        maxHops: Int,
        maxVisited: Int,
        mode: Int,
        /** Wall-clock budget in ms; 0 = unlimited. All-Int on purpose: mixed Int/Long
         *  parameter lists do not survive the GCUnsafeCall bridge on AArch64. */
        timeBudgetMs: Int,
    ): Array<Array<String>>?

    /**
     * Device-side in-place resolver (RefChain engine, SR007 first landing).
     * New code should prefer [tryFindRetainingPaths]; this stays for existing
     * [ReferenceChain] consumers. Resolves the retaining path of [target] on the device,
     * without a heap dump.
     *
     * The call stops the world for at most [ChainBudget.timeBudgetMs], so it must not be
     * called from a thread that is holding runtime locks; it never throws, every failure is
     * reported as a [ChainStatus].
     */
    public fun resolveReferenceChain(target: Any, budget: ChainBudget = ChainBudget()): ReferenceChain =
        parseReferenceChain(
            resolveRefChainRaw(
                target,
                budget.maxHops,
                budget.shallowMaxHops,
                budget.timeBudgetMs,
                budget.maxVisited,
                // The size gates travel as MiB: a mixed Int/Long argument list does not
                // survive the GCUnsafeCall bridge on AArch64.
                (budget.heapSizeLimitBytes / BYTES_PER_MIB).toInt(),
                budget.referrerScanBudgetMs,
                (budget.footprintLimitBytes / BYTES_PER_MIB).toInt(),
            ),
        )

    /**
     * Resolves several targets. Each target is resolved in its own stop-the-world window,
     * which keeps a single freeze bounded by the budget instead of multiplying it by the
     * number of targets.
     */
    public fun resolveReferenceChains(
        targets: List<Any>,
        budget: ChainBudget = ChainBudget(),
    ): List<ReferenceChain> = targets.map { resolveReferenceChain(it, budget) }

    /**
     * Raw form of [resolveReferenceChain]: returns the unresolved text record described in
     * RefChain.hpp. Prefer the parsed API.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_resolveRefChainRaw")
    @Escapes.Nothing
    public external fun resolveRefChainRaw(
        target: Any,
        maxHops: Int,
        shallowMaxHops: Int,
        timeBudgetMs: Int,
        maxVisited: Int,
        heapLimitMb: Int,
        referrerScanBudgetMs: Int,
        footprintLimitMb: Int,
    ): String

/**
 * Enumerates threads registered in the ThreadRegistry.
 * Each snapshot line is `tid\tdomain\tosState\tname`; control characters in names are escaped.
 */
    public fun listThreads(): List<ThreadInfo> {
        val snapshot = listThreadsSnapshot()
        if (snapshot.isEmpty()) return emptyList()
        return snapshot.lineSequence()
                .filter { it.isNotEmpty() }
                .map { line ->
                    val parts = line.split('\t', limit = 4)
                    ThreadInfo(
                            tid = parts.getOrNull(0)?.toLongOrNull() ?: 0L,
                            domain = parts.getOrNull(1) ?: "Unknown",
                            osState = parts.getOrNull(2) ?: "Unknown",
                            name = parts.getOrNull(3)?.let(::decodeThreadName)?.takeIf { it.isNotEmpty() },
                    )
                }
                .toList()
    }

    private fun decodeThreadName(encoded: String): String {
        val decoded = StringBuilder(encoded.length)
        var index = 0
        while (index < encoded.length) {
            val character = encoded[index++]
            if (character != '\\' || index == encoded.length) {
                decoded.append(character)
                continue
            }
            when (val escaped = encoded[index++]) {
                '\\' -> decoded.append('\\')
                't' -> decoded.append('\t')
                'n' -> decoded.append('\n')
                'r' -> decoded.append('\r')
                else -> decoded.append('\\').append(escaped)
            }
        }
        return decoded.toString()
    }

    /**
     * Captures and logs the stack of [tid]. Mutually exclusive with [dumpMemory].
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpThreadStack")
    @Escapes.Nothing
    public external fun dumpThreadStack(tid: Long): Boolean

    /**
     * Captures and logs stacks for all registered threads. Mutually exclusive with [dumpMemory].
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpAllThreadStacks")
    @Escapes.Nothing
    public external fun dumpAllThreadStacks(): Boolean

    /**
     * Dumps the stack of [tid] to the given file descriptor.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpThreadStackToFile")
    @Escapes.Nothing
    public external fun dumpThreadStackToFile(tid: Long, fd: Int): Boolean

    /**
     * Dumps stacks of all registered threads to the given file descriptor.
     */
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dumpAllThreadStacksToFile")
    @Escapes.Nothing
    public external fun dumpAllThreadStacksToFile(fd: Int): Boolean
}

private const val BYTES_PER_MIB = 1024L * 1024L

/** Result of [Debugging.tryDumpMemory]. */
@NativeRuntimeApi
@SinceKotlin("1.9")
public enum class TryDumpMemoryResult {
    SUCCESS,
    LOCK_BUSY,
    FAILED,
}

/** Status of one in-app retaining path (device-side). */
@NativeRuntimeApi
@SinceKotlin("2.2")
public enum class RetainingPathComputeStatus {
    OK,
    NO_PATH,
    TRUNCATED,
    FALLBACK,
    FAILED,
}

/**
 * In-app retaining-path algorithm (config-switchable).
 * - [ROOTS_BFS]: forward BFS from GC roots (lighter).
 * - [FULL_HEAP_TWO_PASS]: design two-pass over allocated heap (heavier, fuller graph).
 */
@NativeRuntimeApi
@SinceKotlin("2.2")
public enum class RetainingPathMode {
    ROOTS_BFS,
    FULL_HEAP_TWO_PASS,
}

@NativeRuntimeApi
@SinceKotlin("2.2")
public enum class RetainingEdgeKind {
    GC_ROOT,
    INSTANCE_FIELD,
    ARRAY_ELEMENT,
    STABLE_REF,
    EXTRA_OBJECT,
    UNKNOWN,
}

@NativeRuntimeApi
@SinceKotlin("2.2")
public class ReferenceChainNode(
    public val objectAddress: Long,
    public val className: String?,
    public val edgeKind: RetainingEdgeKind,
    public val edgeName: String?,
)

@NativeRuntimeApi
@SinceKotlin("2.2")
public class InAppRetainingPath(
    public val status: RetainingPathComputeStatus,
    public val nodes: List<ReferenceChainNode>,
    /**
     * Direct holders of the target found by the bounded "who holds it" scan (SR007 port).
     * It is an exact total only when [referrerScanComplete]; otherwise a lower bound.
     */
    public val referrerCount: Int = 0,
    /** First holder address ("0x..."), null when no holder was found. */
    public val firstReferrer: String? = null,
    public val referrerScanComplete: Boolean = false,
) {
    public val truncated: Boolean
        get() = status == RetainingPathComputeStatus.TRUNCATED

    /** Human-readable Root -> ... -> target. */
    public fun format(): String {
        if (nodes.isEmpty()) return status.name
        val sb = StringBuilder()
        sb.append(status.name)
        sb.append(": ")
        var index = 0
        for (node in nodes) {
            if (index > 0) sb.append(" -> ")
            val edge = if (node.edgeName != null && node.edgeName.isNotEmpty()) {
                node.edgeName
            } else {
                node.edgeKind.name
            }
            sb.append(edge)
            sb.append(' ')
            sb.append(node.className ?: "?")
            sb.append('@')
            sb.append("0x")
            sb.append(node.objectAddress.toString(16))
            index++
        }
        if (truncated) sb.append(" ...(truncated)")
        return sb.toString()
    }
}

@NativeRuntimeApi
@SinceKotlin("2.2")
public sealed class TryRetainingPathsResult {
    public object LockBusy : TryRetainingPathsResult()
    public class Completed(public val paths: List<InAppRetainingPath>) : TryRetainingPathsResult()
}

private fun parseRetainingPathFlat(flat: Array<String>): InAppRetainingPath {
    if (flat.isEmpty()) {
        return InAppRetainingPath(RetainingPathComputeStatus.FAILED, emptyList())
    }
    val status = when (flat[0]) {
        "OK" -> RetainingPathComputeStatus.OK
        "NO_PATH" -> RetainingPathComputeStatus.NO_PATH
        "TRUNCATED" -> RetainingPathComputeStatus.TRUNCATED
        "FALLBACK" -> RetainingPathComputeStatus.FALLBACK
        "LOCK_BUSY" -> RetainingPathComputeStatus.FAILED
        else -> RetainingPathComputeStatus.FAILED
    }
    val referrerCount = (flat.getOrNull(1) ?: "0").toIntOrNull() ?: 0
    val firstReferrer = flat.getOrNull(2)?.takeIf { it.isNotEmpty() && it != "0x0" }
    val nodes = ArrayList<ReferenceChainNode>()
    // Layout (SR007 port): [status, referrerCount, firstReferrerHex, then 4 fields per node].
    var i = 3
    while (i + 3 < flat.size) {
        val addrStr = flat[i]
        val className = if (flat[i + 1].isEmpty()) null else flat[i + 1]
        val kind = when (flat[i + 2]) {
            "GC_ROOT" -> RetainingEdgeKind.GC_ROOT
            "INSTANCE_FIELD" -> RetainingEdgeKind.INSTANCE_FIELD
            "ARRAY_ELEMENT" -> RetainingEdgeKind.ARRAY_ELEMENT
            "STABLE_REF" -> RetainingEdgeKind.STABLE_REF
            "EXTRA_OBJECT" -> RetainingEdgeKind.EXTRA_OBJECT
            else -> RetainingEdgeKind.UNKNOWN
        }
        val edgeName = if (flat[i + 3].isEmpty()) null else flat[i + 3]
        val hex = when {
            addrStr.startsWith("0x") || addrStr.startsWith("0X") -> addrStr.substring(2)
            else -> addrStr
        }
        val addr = hex.toLongOrNull(16) ?: 0L
        nodes.add(ReferenceChainNode(addr, className, kind, edgeName))
        i += 4
    }
    return InAppRetainingPath(status, nodes, referrerCount, firstReferrer, referrerCount > 0)
}


/**
 * Summary of a Kotlin/Native registered thread. Only the OHOS runtime fills this;
 * other platforms return an empty list from [Debugging.listThreads].
 */
@NativeRuntimeApi
public data class ThreadInfo(
        public val tid: Long,
        /** Execution domain: "Kotlin" (managed) or "Native". */
        public val domain: String,
        /** OS scheduling state: Running / Sleeping / DiskSleep / Stopped / Zombie. */
        public val osState: String,
        public val name: String?,
)

@GCUnsafeCall("Kotlin_native_runtime_Debugging_listThreadsSnapshot")
@Escapes.Nothing
private external fun listThreadsSnapshot(): String

@GCUnsafeCall("Kotlin_Debugging_isThreadStateRunnable")
private external fun Debugging_isThreadStateRunnable(): Boolean
