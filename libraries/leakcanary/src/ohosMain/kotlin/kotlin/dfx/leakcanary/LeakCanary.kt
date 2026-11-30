/*
 * Copyright (C) 2026. Product entry - DevTools / Sample global LeakCanary start.
 */

package kotlin.dfx.leakcanary

import kotlin.dfx.leakcanary.api.ILeakDetectCallbacks
import kotlin.dfx.leakcanary.api.LeakDetectResult
import kotlin.dfx.leakcanary.api.LeakObjectInfo
import kotlin.dfx.leakcanary.api.RetainingPathMode
import kotlin.dfx.leakcanary.api.WatcherConfig
import kotlin.dfx.leakcanary.internal.StackSymbolizer
import kotlin.dfx.leakcanary.internal.WatchedTarget
import kotlin.dfx.leakcanary.platform.LeakCdpBridge
import kotlin.dfx.leakcanary.watcher.ComposeLeakWatcher
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Product-facing bootstrap. Host calls [start] once at process / Ability entry by default.
 * Business pages may [stop] / [start] later; they should not need to start on every page.
 */
object LeakCanary {
    private var started = false
    private var defaultCallbacksInstalled = false

    fun isStarted(): Boolean = started

    /**
     * Idempotent global start. Safe to call again while already running.
     */
    fun start(
        callbacks: ILeakDetectCallbacks? = null,
        config: WatcherConfig = productDefaultConfig(),
    ) {
        if (!kotlin.dfx.leakcanary.internal.LEAK_WATCH_HOOKS_ENABLED) {
            println("[LeakCanary] hooks disabled (ENABLE_LEAK_WATCH_HOOKS=0)")
            return
        }
        LeakCdpBridge.install()
        if (callbacks != null) {
            ComposeLeakWatcher.DEFAULT_WATCHER.registerLeakDetectCallbacks(callbacks)
        } else {
            installDefaultCallbacksOnce()
        }
        if (started) return
        started = true
        ComposeLeakWatcher.DEFAULT_WATCHER.start(config)
        println(
            "[LeakCanary] started " +
                "stableRefHook=${config.installStableRefHook} " +
                "smartFilter=${config.stableRefSmartFilter} " +
                "maxPerSec=${config.stableRefMaxPerSecond}",
        )
    }

    /**
     * Stop the detect loop. [watch] registrations are kept; [start] resumes detection.
     */
    fun stop() {
        if (!started) return
        ComposeLeakWatcher.DEFAULT_WATCHER.stop()
        started = false
        println("[LeakCanary] stopped")
    }

    /**
     * Host default entry. Same as [start]; kept so existing Sample code still compiles.
     */
    fun startForDevTools(
        callbacks: ILeakDetectCallbacks? = null,
        config: WatcherConfig = productDefaultConfig(),
    ) {
        start(callbacks, config)
    }

    fun productDefaultConfig(): WatcherConfig =
        WatcherConfig(
            threshold = 1,
            maxQueueSize = 500,
            maxSymbolizePerRound = 16,
            maxReportPerRound = 16,
            maxReportPerSession = 100,
            installStableRefHook = true,
            trackStableRefAlive = true,
            stableRefUndisposedAlertAfterMs = 15_000,
            stableRefSmartFilter = true,
            stableRefMaxPerSecond = 0,
            // SR007: the reference chain is produced on the Host after a manual dump (4.13),
            // so the detect path must not stop the world to walk the heap. The device-side
            // resolver is kept for explicit callers but is off by default.
            computeRetainingPathOnDetect = false,
            retainingPathMode = RetainingPathMode.ROOTS_BFS,
            retainingPathMaxHops = 32,
            retainingPathMaxVisited = 1_000_000,
            retainingPathMaxTargetsPerRound = 4,
            fullHeapMinIntervalMs = 60_000,
            enableFullHeapEscalate = false,
            // Per-object retained delay ~ LeakCanary 5s; one GC then judge.
            beforeDetectInterval = 5.seconds,
            afterDetectInterval = 1.seconds,
            beforeGCInterval = Duration.ZERO,
            afterGCInterval = 100.milliseconds,
            dumpRetryDelayMs = 5_000,
        )

    /** Hot-switch config (e.g. [RetainingPathMode]) without restarting the detect loop. */
    fun updateConfig(config: WatcherConfig) {
        ComposeLeakWatcher.DEFAULT_WATCHER.updateConfig(config)
    }

    fun getConfig(): WatcherConfig = ComposeLeakWatcher.DEFAULT_WATCHER.getConfig()

    fun setRetainingPathMode(mode: RetainingPathMode) {
        val cur = getConfig()
        // Do NOT force computeRetainingPathOnDetect=true - enabling STW on FFRT caused SIGSEGV.
        updateConfig(cur.copy(retainingPathMode = mode))
        println("[LeakCanary] retainingPathMode=$mode computeOnDetect=${cur.computeRetainingPathOnDetect}")
    }

    /** Opt-in in-app retaining path during detect (STW). Default off for stability. */
    fun setComputeRetainingPathOnDetect(enabled: Boolean) {
        val cur = getConfig()
        updateConfig(cur.copy(computeRetainingPathOnDetect = enabled))
        println("[LeakCanary] computeRetainingPathOnDetect=$enabled")
    }

    /**
     * Manual heap dump. Omit [leakInfos] to dump the latest retained batch.
     * No-op when nothing has been confirmed yet. Result arrives on [ILeakDetectCallbacks.onDetectCompleted].
     */
    fun dump(leakInfos: List<LeakObjectInfo>? = null) {
        ComposeLeakWatcher.DEFAULT_WATCHER.requestDump(leakInfos)
    }

    /**
     * Whether [info] still has Raw PCs that can be DWARF-symbolized for UI detail.
     * True even if a cheap registration-trace fallback already filled some frames.
     */
    fun needsSymbolize(info: LeakObjectInfo): Boolean {
        val watchPcs = info.watchStackPcs
        val disposePcs = info.disposeStackPcs
        if (watchPcs != null && watchPcs.isNotEmpty()) {
            val hasLine = info.symbolizedWatchStack.orEmpty().any { it.lineNumber > 0 }
            if (!hasLine) return true
        }
        if (disposePcs != null && disposePcs.isNotEmpty() && info.symbolizedDisposeStack.isNullOrEmpty()) {
            return true
        }
        return false
    }

    /**
     * On-demand DWARF symbolize for UI detail (after retained).
     * Prefer calling on the Main thread (same constraint as detect-path Lazy Symbolize).
     * Returns a copy with watch/dispose stacks enriched from Raw PCs; kdump fields unchanged.
     */
    fun symbolize(info: LeakObjectInfo): LeakObjectInfo {
        val watchPcs = info.watchStackPcs
        val symbolizedWatch = if (watchPcs != null && watchPcs.isNotEmpty()) {
            StackSymbolizer.symbolizeWatchStack(pcs = watchPcs, registrationTraceLines = null)
                ?: info.symbolizedWatchStack
        } else {
            info.symbolizedWatchStack
        }
        val symbolizedDispose = info.disposeStackPcs?.let { pcs ->
            if (pcs.isNotEmpty()) {
                StackSymbolizer.symbolizeDisposeStack(pcs) ?: info.symbolizedDisposeStack
            } else {
                info.symbolizedDisposeStack
            }
        } ?: info.symbolizedDisposeStack

        val leakPoint = WatchedTarget.selectLeakPoint(symbolizedWatch)?.let { WatchedTarget.formatLeakPoint(it) }
            ?: info.symbolizedLeakPoint
        val disposePoint = WatchedTarget.selectLeakPoint(symbolizedDispose)?.let { WatchedTarget.formatLeakPoint(it) }
            ?: info.symbolizedDisposePoint

        return info.copy(
            symbolizedWatchStack = symbolizedWatch,
            symbolizedDisposeStack = symbolizedDispose,
            symbolizedLeakPoint = leakPoint,
            symbolizedDisposePoint = disposePoint,
        )
    }

    private fun installDefaultCallbacksOnce() {
        if (defaultCallbacksInstalled) return
        defaultCallbacksInstalled = true
        ComposeLeakWatcher.DEFAULT_WATCHER.registerLeakDetectCallbacks(
            object : ILeakDetectCallbacks {
                override fun onDetected(leakInfos: List<LeakObjectInfo>) {
                    leakInfos.forEach { info ->
                        println("[LeakCanary] retained tag=${info.tag} class=${info.className}")
                        info.referenceChain?.let { chain ->
                            println("[LeakCanary][chain] ${chain.format()}")
                        }
                        if (!LeakCdpBridge.suppressed(info)) {
                            LeakCdpBridge.publishLeak(info)
                        }
                    }
                }

                override fun onDetectCompleted(result: LeakDetectResult) {
                    println("[LeakCanary] kdump=${result.kdump}")
                }

                override fun onDetectFailed(tag: String, reason: String) {
                    println("[LeakCanary] failed tag=$tag reason=$reason")
                }

                override fun onUndisposedStableRef(info: kotlin.dfx.leakcanary.api.UndisposedStableRefInfo) {
                    if (!LeakCdpBridge.suppressed(info)) {
                        LeakCdpBridge.publishUndisposed(info)
                    }
                    println(
                        "[LeakCanary] [undisposed] id=0x${info.stableRefId.toULong().toString(16)} " +
                            "class=${info.className} ageMs=${info.ageMs} reason=${info.reason}",
                    )
                }
            },
        )
    }
}
