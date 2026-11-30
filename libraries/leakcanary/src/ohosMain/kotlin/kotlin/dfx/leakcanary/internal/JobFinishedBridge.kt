/*
 * Copyright (C) 2026. SR013 - SR008-min Job finished -> LeakWatchFilter -> watch().
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.internal

import kotlin.dfx.leakcanary.api.CapturedRef
import kotlin.dfx.leakcanary.api.CoroutineLeakWatch
import kotlin.dfx.leakcanary.api.JobScopeKind
import kotlin.dfx.leakcanary.api.LeakWatchFilter
import kotlin.dfx.leakcanary.platform.WatcherLogger
import kotlin.dfx.leakcanary.watcher.ComposeLeakWatcher
import kotlin.native.runtime.LeakWatch
import kotlin.native.runtime.NativeRuntimeApi

@OptIn(NativeRuntimeApi::class)
internal object JobFinishedBridge {
    private var installed = false
    private var runtimeHookInstalled = false

    fun installHook(watcher: ComposeLeakWatcher = ComposeLeakWatcher.DEFAULT_WATCHER) {
        if (installed) return
        installed = true
        CoroutineLeakWatch.setConsumer { jobId, jobScope, capturedRefs ->
            consumeJobFinished(watcher, jobId, jobScope, capturedRefs)
        }
    }

    /**
     * Runtime Job-finished sink: when Runtime/coroutines notify without refs,
     * fall back to page-scoped captures registered by the host page container.
     */
    fun installRuntimeJobHook() {
        if (runtimeHookInstalled) return
        runtimeHookInstalled = true
        LeakWatch.registerJobFinishedHandler { jobId, structured ->
            val scope = if (structured) JobScopeKind.Structured else JobScopeKind.GlobalScope
            val refs = kotlin.dfx.leakcanary.api.LeakWatchCapture.snapshotForCurrentPage()
            if (refs.isEmpty()) {
                WatcherLogger.debug(
                    "runtime jobFinished jobId=0x${jobId.toULong().toString(16)} structured=$structured " +
                        "(no page-scoped captures)",
                )
                return@registerJobFinishedHandler
            }
            WatcherLogger.log(
                "runtime jobFinished -> page-scope capture count=${refs.size} jobId=0x${jobId.toULong().toString(16)}",
            )
            consumeJobFinished(
                ComposeLeakWatcher.DEFAULT_WATCHER,
                jobId,
                scope,
                refs,
            )
        }
    }

    fun uninstallHook() {
        if (!installed) return
        installed = false
        CoroutineLeakWatch.clearConsumer()
        if (runtimeHookInstalled) {
            LeakWatch.unregisterJobFinishedHandler()
            runtimeHookInstalled = false
        }
    }

    private fun consumeJobFinished(
        watcher: ComposeLeakWatcher,
        jobId: Long,
        jobScope: JobScopeKind,
        capturedRefs: List<CapturedRef>,
    ) {
        capturedRefs.forEach { captured ->
            if (!LeakWatchFilter.shouldWatch(jobScope, captured)) {
                WatcherLogger.debug(
                    "jobFinished skip jobId=$jobId scope=$jobScope ref=${captured.ref::class.simpleName}",
                )
                return@forEach
            }
            val tag = buildString {
                append("job:0x")
                append(jobId.toULong().toString(16))
                append(':')
                append(captured.kind.name)
            }
            WatcherLogger.log("jobFinished watch tag=$tag class=${captured.ref::class.simpleName}")
            watcher.watch(captured.ref, tag)
        }
    }
}
