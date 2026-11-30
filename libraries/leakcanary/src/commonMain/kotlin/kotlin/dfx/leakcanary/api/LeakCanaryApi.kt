/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary.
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

package kotlin.dfx.leakcanary.api

import kotlin.dfx.leakcanary.internal.StackSymbolizer
import kotlin.native.runtime.ChainBudget
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

typealias VoidFunctionCall = () -> Unit

/** Leak detection entry point. */
interface ILeakWatcher {
    /**
     * @param leakPointHint optional [leak point] when Profiling frames have no line>0
     *   (e.g. Demo STEP7). Prefer `File.kt:line` from call-site Throwable if needed.
     */
    fun watch(target: Any, tag: String = target.toString(), leakPointHint: String? = null)
    fun watchStableRefBoundarySync(referent: Any, stableRefId: Long, disposeStackPcs: LongArray)
    fun start(config: WatcherConfig = WatcherConfig())
    fun stop()
    fun getStatus(): Int
    fun registerGC(func: VoidFunctionCall)
    fun registerLeakDetectCallbacks(callbacks: ILeakDetectCallbacks)
    fun getConfig(): WatcherConfig
    /**
     * Hot-update config while running (e.g. retaining-path mode switch).
     * Does not restart the detect loop.
     */
    fun updateConfig(config: WatcherConfig) {
        // default no-op for stubs
    }
    /** Pending kdump retries (SR007-C4 PoC P4). Default 0 for stubs. */
    fun pendingDumpQueueSize(): Int = 0
}

interface ILeakDetectCallbacks {
    /**
     * Fired when leaks are confirmed. Do not wait for kdump.
     * Prefer one invocation per detect round with the batch (possibly size 1).
     * Payload is already capped by [WatcherConfig.maxReportPerRound] / [WatcherConfig.maxReportPerSession].
     */
    fun onDetected(leakInfos: List<LeakObjectInfo>)
    fun onDetectCompleted(result: LeakDetectResult)
    fun onDetectFailed(tag: String, reason: String)

    /**
     * StableRef created and still alive past [WatcherConfig.stableRefUndisposedAlertAfterMs]
     * or past a lifecycle destroy boundary (Android GlobalRef-style handle leak).
     */
    fun onUndisposedStableRef(info: UndisposedStableRefInfo) {}
}

/** Alive StableRef that was never dispose()'d (handle / GC-root leak risk). */
data class UndisposedStableRefInfo(
    val stableRefId: Long,
    val className: String,
    val createTimeEpochMs: Long,
    val ageMs: Long,
    val reason: String,
    val createStackPcs: LongArray? = null,
)

enum class KdumpStatus {
    OK, PENDING, FAILED,
}

/** Result of non-blocking heap dump ([KmpAbility.tryDump]). */
enum class TryDumpResult {
    SUCCESS,
    LOCK_BUSY,
    DUMP_FAILED,
    IO_FAILED,
}

/**
 * One symbolized frame from Lazy [Profiling.symbolizeStack] (SR007-C2).
 *
 * In stripped release builds [functionName]/[sourceFile]/[lineNumber] degrade, while
 * [image]/[imageOffset] stay authoritative: the host maps them to symbols with the
 * matching symbol file (build-id keyed).
 */
data class SymbolizedStackFrame(
    val functionName: String,
    val sourceFile: String,
    val lineNumber: Int,
    val column: Int = -1,
    val image: String = "",
    val imageOffset: Long = -1L,
)

data class LeakObjectInfo(
    val obj: Any?,
    val tag: String,
    val className: String,
    val watchTime: Long,
    val objectHash: String,
    val watchStackPcs: LongArray? = null,
    val disposeStackPcs: LongArray? = null,
    val stableRefId: Long? = null,
    val objectAddress: Long? = null,
    val kdumpPath: String? = null,
    val kdumpStatus: KdumpStatus? = null,
    val symbolizedWatchStack: List<SymbolizedStackFrame>? = null,
    val symbolizedLeakPoint: String? = null,
    val symbolizedDisposeStack: List<SymbolizedStackFrame>? = null,
    val symbolizedDisposePoint: String? = null,
    /**
     * In-app retaining path (Root -> ... -> object). Null when not computed, LOCK_BUSY, or disabled.
     * Host kdump/`leak-path` remains the deep-dive fallback ([kdumpPath]).
     */
    val referenceChain: ReferenceChainInfo? = null,
)

/** Device-side retaining path hop (heap map: type + field + address). */
data class ReferenceChainNodeInfo(
    val objectAddress: Long,
    val className: String?,
    val edgeKind: String,
    val edgeName: String?,
)

data class ReferenceChainInfo(
    /** OK / NO_PATH / TRUNCATED / FALLBACK / FAILED / LOCK_BUSY */
    val status: String,
    val nodes: List<ReferenceChainNodeInfo> = emptyList(),
) {
    val truncated: Boolean get() = status == "TRUNCATED"

    fun format(): String {
        if (nodes.isEmpty()) return status
        return buildString {
            append(status)
            append(": ")
            nodes.forEachIndexed { index, node ->
                if (index > 0) append(" -> ")
                val edge = node.edgeName?.takeIf { it.isNotEmpty() } ?: node.edgeKind
                append(edge)
                append(' ')
                append(node.className ?: "?")
                append('@')
                append("0x")
                append(node.objectAddress.toString(16))
            }
            if (truncated) append(" ...(truncated)")
        }
    }
}

data class LeakDetectResult(
    val leakedObjects: List<LeakObjectInfo>,
    val kdump: String?,
    val leakinfo: String?,
)

/**
 * In-app retaining-path algorithm (switch via [WatcherConfig.retainingPathMode]).
 * - [HYBRID]: batch ROOTS_BFS first; on first NO_PATH/FALLBACK and cooldown elapsed,
 *   one FULL_HEAP snapshot then remaining objects in the batch use only that snapshot
 * - [ROOTS_BFS]: lighter forward BFS only
 * - [FULL_HEAP_TWO_PASS]: full-heap two-pass only
 */
enum class RetainingPathMode {
    HYBRID,
    ROOTS_BFS,
    FULL_HEAP_TWO_PASS,
}

data class WatcherConfig(
    val threshold: Int = 10,
    val maxQueueSize: Int = 500,
    val stackDepth: Int = 24,
    /**
     * Extra frames to drop above capture (ProfilingApi / captureWatchStack / watch).
     * Default 3 restores the C2 P1c/P2 contract; [leak point] is still skipped by selectLeakPoint for library frames.
     */
    val skipFrames: Int = 3,
    val weakRefSettleDelayMs: Long = 50,
    /**
     * Per-object delay after [watch] before the object may be judged retained
     * (LeakCanary-style retainedDelay; default 5s).
     */
    val beforeDetectInterval: Duration = 5.seconds,
    /** Poll interval when no watched object is old enough / queue idle. */
    val afterDetectInterval: Duration = 1.seconds,
    val beforeGCInterval: Duration = Duration.ZERO,
    /** Settle after a single GC before retained check (~LeakCanary 100ms). */
    val afterGCInterval: Duration = 100.milliseconds,
    val maxDumpRetries: Int = 3,
    val dumpRetryDelayMs: Long = 10_000,
    /**
     * When true (default), [start] installs StableRef dispose Hook.
     */
    val installStableRefHook: Boolean = true,
    /**
     * Skip Compose/framework StableRef noise. Product default true - primary anti-freeze gate.
     */
    val stableRefSmartFilter: Boolean = true,
    /**
     * Max StableRef dispose -> watch registrations per second when hook is on.
     * 0 = unlimited. Prefer smart filter over hard rate limit for product path.
     */
    val stableRefMaxPerSecond: Int = 0,
    /**
     * Track StableRef.create -> dispose alive table and alert when still alive too long
     * (Android GlobalRef-style). Uses same smart filter as dispose hook.
     */
    val trackStableRefAlive: Boolean = true,
    /** Age after create before an undisposed StableRef is alerted (periodic scan). */
    val stableRefUndisposedAlertAfterMs: Long = 15_000,
    /** Max entries in alive StableRef table; FIFO drop oldest when full. */
    val stableRefAliveMaxSize: Int = 200,
    /**
     * Max leaks to DWARF-symbolize (`Profiling.symbolizeStack`) per detect round.
     * Remainder still reported with Raw PC / registration-trace fallback. Dump is manual.
     * 0 = unlimited. Aligns with Flutter leak_tracker `maxRequestsForRetainingPath`.
     */
    val maxSymbolizePerRound: Int = 16,
    /**
     * Max leaks to emit via [ILeakDetectCallbacks.onDetected] per detect round.
     * Excess confirmed leaks are dropped from this round's report (still removed from watch queue).
     * 0 = unlimited. Prefer batching the capped list in one callback.
     */
    val maxReportPerRound: Int = 16,
    /**
     * Max [ILeakDetectCallbacks.onDetected] leak items per process session (across rounds).
     * 0 = unlimited. Prevents DevTools/log flood on pathological leak storms.
     */
    val maxReportPerSession: Int = 100,
    /**
     * When true (default), compute in-app retaining paths on detect.
     * Runs on dedicated KN Worker (not OHOS FFRT Default); ROOTS_BFS + capped targets.
     * LOCK_BUSY / empty chain -> [requestDump] + Host `leak-path` FALLBACK.
     */
    val computeRetainingPathOnDetect: Boolean = true,
    /**
     * Algorithm for in-app paths. Product default [RetainingPathMode.ROOTS_BFS]
     * (lighter than HYBRID/FULL_HEAP; escalate stays off).
     */
    val retainingPathMode: RetainingPathMode = RetainingPathMode.ROOTS_BFS,
    /**
     * Min interval between **successful** full-heap snapshots when [enableFullHeapEscalate] is true.
     * Success = snapshot built (OK/NO_PATH/TRUNCATED present). 0 = no cooldown.
     * Default 60s. First escalate still requires [enableFullHeapEscalate]=true.
     */
    val fullHeapMinIntervalMs: Long = 60_000,
    /**
     * When false (default), [RetainingPathMode.HYBRID] never runs FULL_HEAP (ROOTS_BFS only).
     * Full-heap STW can trigger OHOS APP_INPUT_BLOCK / THREAD_BLOCK_*; enable only for
     * deliberate Debug deep-dive.
     */
    val enableFullHeapEscalate: Boolean = false,
    /** Truncate in-app path after this many hops. */
    val retainingPathMaxHops: Int = 32,
    /**
     * STW visit/edge budget; exceed -> FALLBACK (prompt dump).
     * Default 1M - aggressive; watch APP_INPUT_BLOCK on large heaps.
     */
    val retainingPathMaxVisited: Int = 1_000_000,
    /**
     * Max leak objects to STW-walk for in-app paths per detect round.
     * Remainder are still reported without [LeakObjectInfo.referenceChain].
     */
    val retainingPathMaxTargetsPerRound: Int = 4,
)

/** Debug counters for PoC P1b (Lazy Symbolize regression) and P6 (LeakWatchFilter). */
object LeakCanaryDebug {
    fun symbolizeStackInvocationCount(): Int = StackSymbolizer.symbolizeStackInvocationCount()

    fun resetSymbolizeStackInvocationCount() {
        StackSymbolizer.resetSymbolizeStackInvocationCount()
    }

    fun leakWatchFilterWatchedCount(): Int = LeakWatchFilter.watchedCount

    fun leakWatchFilterSkippedCount(): Int = LeakWatchFilter.skippedCount
}
