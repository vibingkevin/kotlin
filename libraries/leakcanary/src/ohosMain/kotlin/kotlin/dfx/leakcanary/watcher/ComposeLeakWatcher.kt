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

package kotlin.dfx.leakcanary.watcher

import kotlin.concurrent.Volatile
import kotlin.dfx.leakcanary.api.ILeakDetectCallbacks
import kotlin.dfx.leakcanary.api.ILeakWatcher
import kotlin.dfx.leakcanary.api.KdumpStatus
import kotlin.dfx.leakcanary.api.LeakDetectResult
import kotlin.dfx.leakcanary.api.LeakObjectInfo
import kotlin.dfx.leakcanary.api.ReferenceChainInfo
import kotlin.dfx.leakcanary.api.ReferenceChainNodeInfo
import kotlin.dfx.leakcanary.api.RetainingPathMode
import kotlin.dfx.leakcanary.api.TryDumpResult
import kotlin.dfx.leakcanary.api.UndisposedStableRefInfo
import kotlin.dfx.leakcanary.api.VoidFunctionCall
import kotlin.dfx.leakcanary.api.WatcherConfig
import kotlin.dfx.leakcanary.internal.JobFinishedBridge
import kotlin.dfx.leakcanary.internal.StackSymbolizer
import kotlin.dfx.leakcanary.internal.StableRefAliveTracker
import kotlin.dfx.leakcanary.internal.StableRefHookBridge
import kotlin.dfx.leakcanary.internal.WatchedTarget
import kotlin.dfx.leakcanary.platform.DUMP_DIR
import kotlin.dfx.leakcanary.platform.FOLDER_NAME
import kotlin.dfx.leakcanary.platform.KmpAbility
import kotlin.dfx.leakcanary.platform.WatcherLogger
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.runtime.Debugging
import kotlin.native.runtime.InAppRetainingPath
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.Profiling
import kotlin.native.runtime.RetainingPathComputeStatus
import kotlin.native.runtime.RetainingPathMode as NativeRetainingPathMode
import kotlin.native.runtime.TryRetainingPathsResult
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ComposeLeakWatcher private constructor(
    leakDetectCallbacks: ILeakDetectCallbacks? = null,
) : ILeakWatcher {
    private val watchedQueue = mutableListOf<WatchedTarget>()
    private val queueMutex = Mutex()
    private val pendingDumpQueue = mutableListOf<PendingDumpRequest>()
    private val pendingDumpMutex = Mutex()
    private val detectMutex = Mutex()
    private var isRunning = false
    /** Bumped on stop/start so an in-flight loop cannot overlap a newly started loop. */
    private var loopGeneration = 0
    /** When true, detect loop spins until cleared (enqueue a full maxQueue batch safely). */
    @Volatile private var detectPaused = false
    /**
     * Symbolize + in-app retaining-path (may STW). Mute StableRef.dispose->watch while set
     * to avoid SIGSEGV races with FFRT / Main StableRef flood (seen on OS_FFRT_*).
     */
    @Volatile private var dfxHeavyWork = false
    /** When set, ignore watch/stableRef tags that do not start with this prefix. */
    @Volatile private var exclusiveTagPrefix: String? = null
    @Volatile private var loggedRegTraceSample = false
    /** Latest retained batch. [requestDump] uses this when the caller passes no list. */
    @Volatile private var lastConfirmedLeaks: List<LeakObjectInfo> = emptyList()
    /** Session-total leaks already pushed to [ILeakDetectCallbacks.onDetected]. */
    @Volatile private var sessionReportedCount = 0
    /** Epoch ms of last **successful** full-heap snapshot (HYBRID cooldown). 0 = never. */
    @Volatile private var lastSuccessfulFullHeapEpochMs: Long = 0L
    private var leakDetectCallbacks: ILeakDetectCallbacks? = leakDetectCallbacks
    private var config = WatcherConfig()

    /**
     * Sync enqueue + stack capture (L4). Uses non-suspend [Mutex.tryLock] because
     * [watch] is called from Compose onDispose (non-coroutine context).
     */
    @OptIn(ExperimentalNativeApi::class)
    override fun watch(target: Any, tag: String, leakPointHint: String?) {
        val exclusive = exclusiveTagPrefix
        if (exclusive != null && !tag.startsWith(exclusive)) return
        val stackPcs = captureWatchStack()
        // KN getStackTrace() is Array<String> (exception unwind + adjustAddress). Keep for
        // [leak point] when FP-PC Profiling.symbolizeStack has no line>0 (STEP7).
        val registrationTrace = runCatching {
            Throwable("leakcanary-watch").getStackTrace()
        }.getOrNull()
        if (!loggedRegTraceSample && registrationTrace != null) {
            loggedRegTraceSample = true
            val withKt = registrationTrace.count { it.contains(".kt:") }
            WatcherLogger.log(
                "regTrace sample size=${registrationTrace.size} withKt=$withKt " +
                    "hint=${leakPointHint ?: "-"} top=${registrationTrace.take(4).joinToString(" || ")}"
            )
        }
        WatcherLogger.log("watch target=$target tag=$tag pcs=${stackPcs.size}")
        runCatching {
            withQueueLockBlocking {
                val alreadyQueued = watchedQueue.any { it.referentIdentity() === target }
                if (alreadyQueued) return@withQueueLockBlocking

                if (watchedQueue.size >= config.maxQueueSize) {
                    watchedQueue.removeAt(0)
                    WatcherLogger.log("queue full - dropped oldest entry (max=${config.maxQueueSize})")
                }
                watchedQueue.add(
                    WatchedTarget(
                        obj = target,
                        tag = tag,
                        watchTime = nowEpochMillis(),
                        watchStackPcs = stackPcs,
                        registrationTraceLines = registrationTrace,
                        leakPointHint = leakPointHint,
                    )
                )
            }
        }.onFailure { e ->
            leakDetectCallbacks?.onDetectFailed(tag, e.message ?: "watch failed")
        }
    }

    override fun watchStableRefBoundarySync(referent: Any, stableRefId: Long, disposeStackPcs: LongArray) {
        val tag = "stableRef:0x${stableRefId.toULong().toString(16)}"
        val exclusive = exclusiveTagPrefix
        if (exclusive != null && !tag.startsWith(exclusive)) return
        WatcherLogger.log("watchStableRefBoundarySync tag=$tag pcs=${disposeStackPcs.size}")
        runCatching {
            withQueueLockBlocking {
                val alreadyQueued = watchedQueue.any { it.referentIdentity() === referent }
                if (alreadyQueued) return@withQueueLockBlocking

                if (watchedQueue.size >= config.maxQueueSize) {
                    watchedQueue.removeAt(0)
                    WatcherLogger.log("queue full - dropped oldest entry (max=${config.maxQueueSize})")
                }
                watchedQueue.add(
                    WatchedTarget(
                        obj = referent,
                        tag = tag,
                        watchTime = nowEpochMillis(),
                        watchStackPcs = longArrayOf(),
                        disposeStackPcs = disposeStackPcs.copyOf(),
                        stableRefId = stableRefId,
                    )
                )
            }
        }.onFailure { e ->
            leakDetectCallbacks?.onDetectFailed(tag, e.message ?: "watchStableRefBoundarySync failed")
        }
    }

    /**
     * Demo/E2E: pause detect, clear queue, and only accept [tagPrefix] watches until [endExclusiveWatch].
     * Also mutes StableRef dispose->watch forwarding so FIFO cannot drop the batch.
     */
    fun beginExclusiveWatchBatch(tagPrefix: String) {
        detectPaused = true
        exclusiveTagPrefix = tagPrefix
        StableRefHookBridge.setForwardAllDisposes(false)
        // Wait out any in-flight detect (pause check is outside this mutex).
        while (!detectMutex.tryLock()) {
            // spin briefly; holders only run one detect cycle
        }
        try {
            withQueueLockBlocking { watchedQueue.clear() }
        } finally {
            detectMutex.unlock()
        }
        WatcherLogger.log("exclusive watch batch begin prefix=$tagPrefix queue cleared, detect paused")
    }

    /** Resume detect while keeping the exclusive tag filter (until [endExclusiveWatch]). */
    fun finishExclusiveEnqueue() {
        detectPaused = false
        WatcherLogger.log("exclusive enqueue finished, detect resumed prefix=$exclusiveTagPrefix")
    }

    fun endExclusiveWatch() {
        detectPaused = false
        exclusiveTagPrefix = null
        if (config.installStableRefHook) {
            StableRefHookBridge.setForwardAllDisposes(true)
        }
        WatcherLogger.log("exclusive watch batch end, StableRef forward restored=${config.installStableRefHook}")
    }

    fun watchedQueueSize(): Int = withQueueLockBlocking { watchedQueue.size }

    /** True while Lazy Symbolize or retaining-path STW is in progress. */
    internal fun isDfxHeavyWork(): Boolean = dfxHeavyWork

    override fun registerGC(func: VoidFunctionCall) {
        KmpAbility.runtimeGcHook = func
    }

    override fun registerLeakDetectCallbacks(callbacks: ILeakDetectCallbacks) {
        val existing = leakDetectCallbacks
        leakDetectCallbacks = when (existing) {
            null -> callbacks
            else -> CompositeLeakDetectCallbacks(listOf(existing, callbacks))
        }
        StableRefAliveTracker.updateCallbacks(leakDetectCallbacks)
    }

    override fun start(config: WatcherConfig) {
        if (isRunning) return
        this.config = config.copy(threshold = config.threshold.coerceAtLeast(1))
        if (this.config.installStableRefHook || this.config.trackStableRefAlive) {
            StableRefHookBridge.installHook(
                forwardAllDisposes = this.config.installStableRefHook,
                maxPerSecond = this.config.stableRefMaxPerSecond,
                smartFilter = this.config.stableRefSmartFilter,
            )
        } else {
            StableRefHookBridge.updateRateLimit(this.config.stableRefMaxPerSecond)
            StableRefHookBridge.updateSmartFilter(this.config.stableRefSmartFilter)
        }
        StableRefAliveTracker.install(this.config, leakDetectCallbacks)
        JobFinishedBridge.installHook(this)
        JobFinishedBridge.installRuntimeJobHook()
        WatcherLogger.log(
            "ComposeLeakWatcher start threshold=${this.config.threshold} " +
                "maxQueue=${this.config.maxQueueSize} " +
                "maxSymbolizePerRound=${this.config.maxSymbolizePerRound} " +
                "maxReportPerRound=${this.config.maxReportPerRound} " +
                "maxReportPerSession=${this.config.maxReportPerSession} " +
                "retainingPathMode=${this.config.retainingPathMode} " +
                "stableRefHook=${this.config.installStableRefHook} " +
                "stableRefAlive=${this.config.trackStableRefAlive} " +
                "stableRefSmartFilter=${this.config.stableRefSmartFilter} " +
                "stableRefMaxPerSec=${this.config.stableRefMaxPerSecond}",
        )
        isRunning = true
        sessionReportedCount = 0
        val gen = ++loopGeneration
        runLeakLoop(gen)
    }

    override fun stop() {
        isRunning = false
        loopGeneration++
        detectPaused = false
        JobFinishedBridge.uninstallHook()
        StableRefAliveTracker.uninstall()
        // LeakObjectInfo holds a strong reference to the business object for chain/dump work; keeping the
        // last batch across stop() would pin objects the app already released.
        lastConfirmedLeaks = emptyList()
        WatcherLogger.log("ComposeLeakWatcher stopped sessionReported=$sessionReportedCount")
    }

    override fun getStatus(): Int = if (isRunning) 1 else 0

    override fun getConfig(): WatcherConfig = config

    override fun updateConfig(config: WatcherConfig) {
        this.config = config.copy(threshold = config.threshold.coerceAtLeast(1))
        WatcherLogger.log(
            "ComposeLeakWatcher updateConfig retainingPathMode=${this.config.retainingPathMode} " +
                "enableFullHeapEscalate=${this.config.enableFullHeapEscalate} " +
                "fullHeapMinIntervalMs=${this.config.fullHeapMinIntervalMs} " +
                "computeRetainingPath=${this.config.computeRetainingPathOnDetect} " +
                "maxReportPerRound=${this.config.maxReportPerRound} " +
                "maxReportPerSession=${this.config.maxReportPerSession} " +
                "maxHops=${this.config.retainingPathMaxHops}",
        )
    }

    override fun pendingDumpQueueSize(): Int = pendingDumpQueue.size

    private fun runLeakLoop(generation: Int) {
        // Never Dispatchers.Default on OHOS - FFRT + STW/GCUnsafe -> SIGSEGV.
        CoroutineScope(detectDispatcher).launch {
            while (isRunning && generation == loopGeneration) {
                detectLeaks(isLast = false)
            }
            if (generation == loopGeneration) {
                detectLeaks(isLast = true)
            }
        }
    }

    private suspend fun detectLeaks(isLast: Boolean) {
        while (detectPaused) {
            if (!isRunning) return
            delay(50)
        }
        detectMutex.withLock {
            if (detectPaused) return
            detectLeaksLocked(isLast)
        }
    }

    private suspend fun detectLeaksLocked(isLast: Boolean) {
        retryPendingDumps()
        StableRefAliveTracker.scanAged(reason = "age")

        if (detectPaused) return

        val retainedDelayMs = config.beforeDetectInterval.inWholeMilliseconds.coerceAtLeast(0)
        val now = nowEpochMillis()
        val (snapshot, belowThreshold) = queueMutex.withLock {
            if (!isLast && watchedQueue.size < config.threshold) {
                emptyList<WatchedTarget>() to true
            } else {
                // Per-object wait: only judge targets watched at least retainedDelayMs ago.
                watchedQueue.filter { now - it.watchTime >= retainedDelayMs } to false
            }
        }
        if (belowThreshold || snapshot.isEmpty()) {
            delay(config.afterDetectInterval.inWholeMilliseconds)
            return
        }

        // Mute StableRef->watch for GC + symbolize + path-find (STW / libbacktrace / FFRT races).
        dfxHeavyWork = true
        try {
            val beforeGcMs = config.beforeGCInterval.inWholeMilliseconds
            if (beforeGcMs > 0) {
                delay(beforeGcMs)
                if (detectPaused) return
            }
            // Single GC then judge (aligned with LeakCanary check path).
            KmpAbility.triggerGC()
            delay(config.afterGCInterval.inWholeMilliseconds)
            delay(config.weakRefSettleDelayMs)

            val leaked = snapshot.filter { it.isRetained() }
            queueMutex.withLock {
                watchedQueue.removeAll { target ->
                    snapshot.any { it === target } && !target.isRetained()
                }
            }

            if (leaked.isEmpty()) {
                delay(config.afterDetectInterval.inWholeMilliseconds)
                return
            }

            // L1/L1b: Lazy symbolize outside queueMutex, on Main (Runnable); libbacktrace needs kNative inside Runtime.
            // Cap DWARF work per round (Flutter-style); over-budget leaks still dump with Raw PC fallback.
            val symbolizeBudget = config.maxSymbolizePerRound.coerceAtLeast(0)
            val leakInfos = withContext(Dispatchers.Main) {
                leaked.mapIndexed { index, target ->
                    val doSymbolize = symbolizeBudget == 0 || index < symbolizeBudget
                    val symbolizedWatch = if (doSymbolize) {
                        StackSymbolizer.symbolizeWatchStack(
                            pcs = target.watchStackPcs,
                            registrationTraceLines = target.registrationTraceLines,
                        )
                    } else {
                        // Budget exceeded: skip libbacktrace; keep cheap registration-trace frames if any.
                        StackSymbolizer.framesFromTraceLines(target.registrationTraceLines)
                    }
                    val symbolizedDispose = if (doSymbolize) {
                        target.disposeStackPcs?.let { pcs ->
                            StackSymbolizer.symbolizeDisposeStack(pcs)
                        }
                    } else {
                        null
                    }
                    @OptIn(NativeRuntimeApi::class)
                    val objectAddress = target.referentIdentity()?.let { Debugging.getObjectAddress(it) }
                    target.toLeakInfo(
                        symbolizedWatchStack = symbolizedWatch,
                        symbolizedDisposeStack = symbolizedDispose,
                        objectAddress = objectAddress,
                    )
                }
            }
            if (symbolizeBudget > 0 && leaked.size > symbolizeBudget) {
                WatcherLogger.log(
                    "symbolize capped per round budget=$symbolizeBudget " +
                        "symbolized=$symbolizeBudget skipped=${leaked.size - symbolizeBudget} " +
                        "(Raw PC fallback; dump unchanged)",
                )
            }

            // Cap report count before STW path-finding (skip work for suppressed items).
            val toReportBase = takeReportBudget(leakInfos)
            // Path STW must NOT run on Dispatchers.Default (OHOS FFRT -> SIGSEGV / stack overflow).
            // Dedicated Worker thread + ROOTS_BFS + capped targets.
            val withChains = if (toReportBase.isEmpty()) {
                emptyList()
            } else if (config.computeRetainingPathOnDetect) {
                val pathBudget = config.retainingPathMaxTargetsPerRound.coerceAtLeast(1)
                val head = toReportBase.take(pathBudget)
                val tail = toReportBase.drop(pathBudget)
                val headed = withContext(detectDispatcher) {
                    runCatching { attachInAppRetainingPaths(head) }
                        .onFailure { e ->
                            WatcherLogger.error(
                                "in-app retaining path crashed: ${e.message}; " +
                                    "leaving chain empty (Host leak-path fallback)",
                            )
                        }
                        .getOrDefault(head)
                }
                if (tail.isEmpty()) headed else headed + tail
            } else {
                toReportBase
            }

            // One batched onDetected per round. Does not wait for kdump.
            if (withChains.isNotEmpty()) {
                withChains.forEach { WatcherLogger.logSymbolized(it) }
                leakDetectCallbacks?.onDetected(withChains)
                sessionReportedCount += withChains.size
            }
            queueMutex.withLock {
                watchedQueue.removeAll { t -> leaked.any { it === t } }
            }
            // Full confirmed set for manual dump; panel only received [withChains].
            lastConfirmedLeaks = leakInfos
        } finally {
            dfxHeavyWork = false
        }
        delay(config.afterDetectInterval.inWholeMilliseconds)
    }

    /**
     * Apply [WatcherConfig.maxReportPerRound] and [WatcherConfig.maxReportPerSession].
     * 0 means unlimited for that dimension. Does not mutate [sessionReportedCount].
     */
    private fun takeReportBudget(all: List<LeakObjectInfo>): List<LeakObjectInfo> {
        if (all.isEmpty()) return emptyList()
        val perRound = config.maxReportPerRound
        val perSession = config.maxReportPerSession
        var limit = all.size
        if (perRound > 0) limit = minOf(limit, perRound)
        if (perSession > 0) {
            val remaining = (perSession - sessionReportedCount).coerceAtLeast(0)
            limit = minOf(limit, remaining)
        }
        if (limit <= 0) {
            WatcherLogger.log(
                "report suppressed count=${all.size} " +
                    "sessionReported=$sessionReportedCount maxReportPerSession=$perSession " +
                    "maxReportPerRound=$perRound",
            )
            return emptyList()
        }
        if (limit < all.size) {
            WatcherLogger.log(
                "report capped take=$limit of ${all.size} " +
                    "maxReportPerRound=$perRound maxReportPerSession=$perSession " +
                    "sessionReported=$sessionReportedCount",
            )
        }
        return all.take(limit)
    }

    /**
     * Attach in-app retaining paths.
     *
     * [RetainingPathMode.HYBRID] (default):
     * 1) One STW ROOTS_BFS for the whole batch (light)
     * 2) Walk in list order; keep light OK/TRUNCATED
     * 3) On first NO_PATH/FALLBACK: if cooldown since last **successful** full-heap allows,
     *    one STW FULL_HEAP for that object + all later objects; those use only the snapshot
     *    (no more light BFS). Refresh last-success time when snapshot is usable.
     * 4) If still in cooldown, leave remaining light failures as-is
     *
     * Force modes: single algorithm for the whole batch.
     * LOCK_BUSY -> short delay retry (up to 2), then leave chain null.
     */
    @OptIn(NativeRuntimeApi::class)
    private suspend fun attachInAppRetainingPaths(leakInfos: List<LeakObjectInfo>): List<LeakObjectInfo> {
        if (leakInfos.isEmpty()) return leakInfos
        val livePairs = leakInfos.mapIndexedNotNull { index, info ->
            val obj = info.obj ?: return@mapIndexedNotNull null
            index to obj
        }
        if (livePairs.isEmpty()) return leakInfos

        return when (config.retainingPathMode) {
            RetainingPathMode.ROOTS_BFS ->
                applySingleModePaths(leakInfos, livePairs, NativeRetainingPathMode.ROOTS_BFS)
            RetainingPathMode.FULL_HEAP_TWO_PASS ->
                applySingleModePaths(leakInfos, livePairs, NativeRetainingPathMode.FULL_HEAP_TWO_PASS)
            RetainingPathMode.HYBRID ->
                applyHybridPaths(leakInfos, livePairs)
        }
    }

    @OptIn(NativeRuntimeApi::class)
    private suspend fun applySingleModePaths(
        leakInfos: List<LeakObjectInfo>,
        livePairs: List<Pair<Int, Any>>,
        nativeMode: NativeRetainingPathMode,
    ): List<LeakObjectInfo> {
        val live = livePairs.map { it.second }.toTypedArray()
        val result = tryFindPathsWithRetry(live, nativeMode) ?: return leakInfos
        return mergePathsOntoLeakInfos(leakInfos, livePairs, result.paths, pathModeLabel = config.retainingPathMode.name)
    }

    /**
     * HYBRID: light batch -> escalate once -> snapshot for tail of list.
     */
    @OptIn(NativeRuntimeApi::class)
    private suspend fun applyHybridPaths(
        leakInfos: List<LeakObjectInfo>,
        livePairs: List<Pair<Int, Any>>,
    ): List<LeakObjectInfo> {
        val live = livePairs.map { it.second }.toTypedArray()
        val lightResult = tryFindPathsWithRetry(live, NativeRetainingPathMode.ROOTS_BFS) ?: return leakInfos
        val lightPaths = lightResult.paths

        // First live-slot that needs escalate (list order == livePairs order).
        val escalateLiveIdx = lightPaths.indices.firstOrNull { idx ->
            needsFullHeapEscalate(lightPaths.getOrNull(idx))
        }

        if (escalateLiveIdx == null) {
            return mergePathsOntoLeakInfos(leakInfos, livePairs, lightPaths, pathModeLabel = "HYBRID/ROOTS_BFS")
        }

        val now = nowEpochMillis()
        val interval = config.fullHeapMinIntervalMs.coerceAtLeast(0L)
        val escalateEnabled = config.enableFullHeapEscalate
        val cooledDown = escalateEnabled && (
            interval == 0L ||
                lastSuccessfulFullHeapEpochMs == 0L ||
                now - lastSuccessfulFullHeapEpochMs >= interval
            )

        if (!escalateEnabled) {
            WatcherLogger.debug(
                "HYBRID skip full-heap (enableFullHeapEscalate=false) escalateFromLiveIdx=$escalateLiveIdx",
            )
            return mergePathsOntoLeakInfos(leakInfos, livePairs, lightPaths, pathModeLabel = "HYBRID/ROOTS_BFS")
        }

        if (!cooledDown) {
            WatcherLogger.debug(
                "HYBRID skip full-heap (cooldown) " +
                    "sinceLast=${now - lastSuccessfulFullHeapEpochMs}ms min=${interval}ms " +
                    "escalateFromLiveIdx=$escalateLiveIdx",
            )
            return mergePathsOntoLeakInfos(leakInfos, livePairs, lightPaths, pathModeLabel = "HYBRID/ROOTS_BFS")
        }

        val tailPairs = livePairs.subList(escalateLiveIdx, livePairs.size)
        val tailObjs = tailPairs.map { it.second }.toTypedArray()
        WatcherLogger.log(
            "HYBRID escalate FULL_HEAP tail=${tailObjs.size}/${live.size} " +
                "fromLiveIdx=$escalateLiveIdx",
        )
        val fullResult = tryFindPathsWithRetry(tailObjs, NativeRetainingPathMode.FULL_HEAP_TWO_PASS)
        if (fullResult == null) {
            // LOCK_BUSY after retries: keep light results (including NO_PATH).
            return mergePathsOntoLeakInfos(leakInfos, livePairs, lightPaths, pathModeLabel = "HYBRID/ROOTS_BFS")
        }

        if (isFullHeapSnapshotUsable(fullResult.paths)) {
            lastSuccessfulFullHeapEpochMs = nowEpochMillis()
            WatcherLogger.log("HYBRID full-heap snapshot OK lastSuccess=$lastSuccessfulFullHeapEpochMs")
        } else {
            WatcherLogger.log("HYBRID full-heap not usable (all FALLBACK/FAILED); cooldown unchanged")
        }

        // Merge: keep light for [0, escalateLiveIdx); overwrite tail with snapshot paths.
        val merged = ArrayList<InAppRetainingPath>(livePairs.size)
        for (i in 0 until escalateLiveIdx) {
            merged.add(lightPaths[i])
        }
        fullResult.paths.forEach { merged.add(it) }
        while (merged.size < livePairs.size) {
            val i = merged.size
            merged.add(
                lightPaths.getOrElse(i) {
                    InAppRetainingPath(RetainingPathComputeStatus.FAILED, emptyList())
                },
            )
        }
        return mergePathsOntoLeakInfos(leakInfos, livePairs, merged, pathModeLabel = "HYBRID")
    }

    @OptIn(NativeRuntimeApi::class)
    private fun needsFullHeapEscalate(path: InAppRetainingPath?): Boolean {
        if (path == null) return true
        return when (path.status) {
            RetainingPathComputeStatus.NO_PATH,
            RetainingPathComputeStatus.FALLBACK,
            -> true
            else -> false
        }
    }

    /** Snapshot usable => refresh cooldown (even if some targets remain NO_PATH). */
    @OptIn(NativeRuntimeApi::class)
    private fun isFullHeapSnapshotUsable(paths: List<InAppRetainingPath>): Boolean {
        if (paths.isEmpty()) return false
        return paths.any { path ->
            when (path.status) {
                RetainingPathComputeStatus.OK,
                RetainingPathComputeStatus.NO_PATH,
                RetainingPathComputeStatus.TRUNCATED,
                -> true
                else -> false
            }
        }
    }

    @OptIn(NativeRuntimeApi::class)
    private suspend fun tryFindPathsWithRetry(
        objects: Array<Any>,
        nativeMode: NativeRetainingPathMode,
    ): TryRetainingPathsResult.Completed? {
        val maxAttempts = 3
        var attempt = 0
        while (attempt < maxAttempts) {
            when (
                val result = Debugging.tryFindRetainingPaths(
                    objects = objects,
                    maxHops = config.retainingPathMaxHops,
                    maxVisited = config.retainingPathMaxVisited,
                    mode = nativeMode,
                )
            ) {
                is TryRetainingPathsResult.LockBusy -> {
                    attempt++
                    if (attempt >= maxAttempts) {
                        WatcherLogger.log(
                            "in-app retaining path LOCK_BUSY after $maxAttempts attempts " +
                                "nativeMode=$nativeMode count=${objects.size}; " +
                                "use requestDump + Host leak-path as fallback",
                        )
                        return null
                    }
                    WatcherLogger.debug(
                        "in-app retaining path LOCK_BUSY retry=$attempt/$maxAttempts " +
                            "nativeMode=$nativeMode count=${objects.size}",
                    )
                    delay(50L * attempt)
                }
                is TryRetainingPathsResult.Completed -> return result
            }
        }
        return null
    }

    @OptIn(NativeRuntimeApi::class)
    private fun mergePathsOntoLeakInfos(
        leakInfos: List<LeakObjectInfo>,
        livePairs: List<Pair<Int, Any>>,
        paths: List<InAppRetainingPath>,
        pathModeLabel: String,
    ): List<LeakObjectInfo> {
        val byLeakIndex = HashMap<Int, InAppRetainingPath>(livePairs.size)
        livePairs.forEachIndexed { liveIdx, (leakIdx, _) ->
            paths.getOrNull(liveIdx)?.let { byLeakIndex[leakIdx] = it }
        }
        return leakInfos.mapIndexed { index, info ->
            if (info.obj == null) return@mapIndexed info
            val path = byLeakIndex[index]
            val chain = path?.toReferenceChainInfo()
            if (chain != null) {
                WatcherLogger.debug("[chain] mode=$pathModeLabel tag=${info.tag} ${chain.format()}")
            } else {
                WatcherLogger.debug(
                    "[chain] mode=$pathModeLabel tag=${info.tag} " +
                        "no chain (NO_PATH/unresolved); no chain does not mean no leak; use requestDump",
                )
            }
            info.copy(referenceChain = chain)
        }
    }

    /**
     * Write a kdump for [leakInfos], or the latest confirmed batch when omitted.
     * Does not run from the detect loop. LOCK_BUSY still retries on that loop.
     */
    fun requestDump(leakInfos: List<LeakObjectInfo>? = null) {
        val targets = leakInfos ?: lastConfirmedLeaks
        if (targets.isEmpty()) {
            WatcherLogger.log("dump skipped: no confirmed leaks")
            return
        }
        CoroutineScope(detectDispatcher).launch {
            executeMemoryDump(targets)
        }
    }

    private suspend fun executeMemoryDump(leakInfos: List<LeakObjectInfo>) {
        val kdumpPath = "$DUMP_DIR$FOLDER_NAME/${nowEpochMillis()}.kdump"
        val request = PendingDumpRequest(
            leakInfos = leakInfos,
            kdumpPath = kdumpPath,
            attemptsRemaining = config.maxDumpRetries,
            lastAttemptEpochMs = nowEpochMillis(),
        )
        when (performDumpAttempt(request)) {
            DumpAttemptOutcome.SUCCESS -> Unit
            DumpAttemptOutcome.LOCK_BUSY -> enqueuePendingDump(request)
            DumpAttemptOutcome.FAILED -> notifyDumpCompleted(request.leakInfos, kdumpPath, KdumpStatus.FAILED)
        }
    }

    /** Scheduler-driven retry; never holds queueMutex during dump/STW. */
    private suspend fun retryPendingDumps() {
        val now = nowEpochMillis()
        val due = pendingDumpMutex.withLock {
            pendingDumpQueue.filter { request ->
                now - request.lastAttemptEpochMs >= config.dumpRetryDelayMs
            }.toList()
        }
        for (request in due) {
            when (performDumpAttempt(request)) {
                DumpAttemptOutcome.SUCCESS -> {
                    pendingDumpMutex.withLock { pendingDumpQueue.remove(request) }
                }
                DumpAttemptOutcome.LOCK_BUSY -> {
                    val exhausted = pendingDumpMutex.withLock {
                        request.attemptsRemaining--
                        request.lastAttemptEpochMs = now
                        if (request.attemptsRemaining <= 0) {
                            pendingDumpQueue.remove(request)
                            true
                        } else {
                            false
                        }
                    }
                    if (exhausted) {
                        WatcherLogger.log("kdumpStatus=FAILED path=${request.kdumpPath} retries exhausted")
                        notifyDumpCompleted(request.leakInfos, request.kdumpPath, KdumpStatus.FAILED)
                    } else {
                        WatcherLogger.log(
                            "kdumpStatus=PENDING path=${request.kdumpPath} " +
                                "remaining=${request.attemptsRemaining}",
                        )
                    }
                }
                DumpAttemptOutcome.FAILED -> {
                    pendingDumpMutex.withLock { pendingDumpQueue.remove(request) }
                    notifyDumpCompleted(request.leakInfos, request.kdumpPath, KdumpStatus.FAILED)
                }
            }
        }
    }

    private suspend fun performDumpAttempt(request: PendingDumpRequest): DumpAttemptOutcome {
        request.lastAttemptEpochMs = nowEpochMillis()
        return when (KmpAbility.tryDump(request.kdumpPath)) {
            TryDumpResult.SUCCESS -> {
                WatcherLogger.log("kdumpStatus=OK path=${request.kdumpPath}")
                notifyDumpCompleted(request.leakInfos, request.kdumpPath, KdumpStatus.OK)
                DumpAttemptOutcome.SUCCESS
            }
            TryDumpResult.LOCK_BUSY -> DumpAttemptOutcome.LOCK_BUSY
            TryDumpResult.DUMP_FAILED,
            TryDumpResult.IO_FAILED,
            -> DumpAttemptOutcome.FAILED
        }
    }

    private suspend fun enqueuePendingDump(request: PendingDumpRequest) {
        val queuedSize = pendingDumpMutex.withLock {
            pendingDumpQueue.add(request)
            pendingDumpQueue.size
        }
        WatcherLogger.log("kdumpStatus=PENDING path=${request.kdumpPath} queued=$queuedSize")
        notifyDumpCompleted(request.leakInfos, request.kdumpPath, KdumpStatus.PENDING)
    }

    private fun notifyDumpCompleted(
        leakInfos: List<LeakObjectInfo>,
        kdumpPath: String,
        status: KdumpStatus,
    ) {
        val result = LeakDetectResult(
            leakedObjects = leakInfos.map { info ->
                info.copy(
                    kdumpPath = if (status == KdumpStatus.OK) kdumpPath else info.kdumpPath ?: kdumpPath,
                    kdumpStatus = status,
                )
            },
            kdump = if (status == KdumpStatus.OK) kdumpPath else null,
            leakinfo = null,
        )
        if (status == KdumpStatus.OK) {
            // The retaining path no longer comes from the dump: it was already resolved on
            // the device at detection time, so the dump only has to agree with it.
            val resolved = leakInfos.count { it.referenceChain != null }
            WatcherLogger.log("kdump OK path=$kdumpPath chains=$resolved/${leakInfos.size}")
        }
        leakDetectCallbacks?.onDetectCompleted(result)
    }

    private data class PendingDumpRequest(
        val leakInfos: List<LeakObjectInfo>,
        val kdumpPath: String,
        var attemptsRemaining: Int,
        var lastAttemptEpochMs: Long,
    )

    private enum class DumpAttemptOutcome {
        SUCCESS, LOCK_BUSY, FAILED,
    }

    /** Non-suspend critical section for [watch] (L4). Sections are tiny (L3). */
    private inline fun <T> withQueueLockBlocking(action: () -> T): T {
        while (!queueMutex.tryLock()) {
            // Brief spin: holders only touch the queue list, never GC/dump.
        }
        try {
            return action()
        } finally {
            queueMutex.unlock()
        }
    }

    @OptIn(ExperimentalTime::class)
    private fun nowEpochMillis(): Long = Clock.System.now().toEpochMilliseconds()

    @OptIn(NativeRuntimeApi::class)
    private fun captureWatchStack(): LongArray {
        return runCatching {
            Profiling.captureStackPcs(config.stackDepth, config.skipFrames)
        }.getOrElse { longArrayOf() }
    }

    private class CompositeLeakDetectCallbacks(
        private val delegates: List<ILeakDetectCallbacks>,
    ) : ILeakDetectCallbacks {
        // Snapshot before notify so a nested registerLeakDetectCallbacks cannot race our iteration.
        private fun snapshot(): List<ILeakDetectCallbacks> = delegates.toList()

        override fun onDetected(leakInfos: List<LeakObjectInfo>) {
            snapshot().forEach { cb -> runCatching { cb.onDetected(leakInfos) } }
        }

        override fun onDetectCompleted(result: LeakDetectResult) {
            snapshot().forEach { cb -> runCatching { cb.onDetectCompleted(result) } }
        }

        override fun onDetectFailed(tag: String, reason: String) {
            snapshot().forEach { cb -> runCatching { cb.onDetectFailed(tag, reason) } }
        }

        override fun onUndisposedStableRef(info: UndisposedStableRefInfo) {
            snapshot().forEach { cb -> runCatching { cb.onUndisposedStableRef(info) } }
        }
    }

    companion object {
        val DEFAULT_WATCHER = ComposeLeakWatcher()

        /**
         * Dedicated KN Worker for detect loop, dump, and in-app retaining-path STW.
         * Must not use [Dispatchers.Default] on OHOS (FFRT) - SIGSEGV /
         * "coroutine stack-buffer-overflow" under tryGcLock / bad FP walks.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        private val detectDispatcher =
            newSingleThreadContext("LeakCanary-Detect")

        /**
         * Arm the next [count] StableRef.dispose events for automatic watch registration.
         * Use when [WatcherConfig.installStableRefHook] is false to avoid Compose dispose flood.
         */
        fun armStableRefAutoRegister(count: Int = 1) {
            StableRefHookBridge.armNextDisposes(count)
        }

        fun build(block: Builder.() -> Unit): ComposeLeakWatcher {
            val builder = Builder()
            builder.block()
            return ComposeLeakWatcher(leakDetectCallbacks = builder.leakDetectCallbacks)
        }

        class Builder {
            var leakDetectCallbacks: ILeakDetectCallbacks? = null
        }
    }
}

@OptIn(NativeRuntimeApi::class)
private fun InAppRetainingPath.toReferenceChainInfo(): ReferenceChainInfo =
    ReferenceChainInfo(
        status = status.name,
        nodes = nodes.map { node ->
            ReferenceChainNodeInfo(
                objectAddress = node.objectAddress,
                className = node.className,
                edgeKind = node.edgeKind.name,
                edgeName = node.edgeName,
            )
        },
    )
