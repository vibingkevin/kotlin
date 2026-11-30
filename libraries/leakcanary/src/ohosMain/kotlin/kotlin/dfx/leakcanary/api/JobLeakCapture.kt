/*
 * Copyright (C) 2026. SR008 - Job terminal auto-capture (page-scope).
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.api

import kotlin.dfx.leakcanary.watcher.LifecycleLeakWatcher
import kotlin.native.runtime.CoroutineAnalysis
import kotlin.native.runtime.LeakWatch
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.coroutines.Job

/**
 * Page/Ability-scoped capture buffer for Job completion (product auto path).
 */
object LeakWatchCapture {
    fun bind(ref: Any) {
        LifecycleLeakWatcher.registerPageScoped(ref)
    }

    fun snapshotForCurrentPage(): List<CapturedRef> = snapshotForPage(LifecycleLeakWatcher.currentPageId())

    /**
     * Snapshot bound to [pageId] rather than to whatever page is current when the Job finishes: a Job
     * started on page A must not adopt page B's objects after a page switch.
     */
    fun snapshotForPage(pageId: String?): List<CapturedRef> {
        val merged = mutableListOf<Any>()
        fun addAll(items: List<Any>) {
            items.forEach { item ->
                if (merged.none { it === item }) merged.add(item)
            }
        }
        if (pageId != null) {
            addAll(LifecycleLeakWatcher.pageScopedSnapshot(pageId))
        }
        addAll(LifecycleLeakWatcher.abilityScopedSnapshot())
        return merged.map { CapturedRef(it, RefKind.LifecycleSensitive) }
    }
}

/**
 * Compiler-plugin target. Business code must not call this directly.
 *
 * KCP inserts this after a local `launch` result; completion is forwarded to the
 * Runtime hook, which snapshots the current page scope and registers retained watches.
 */
@OptIn(NativeRuntimeApi::class)
fun registerJobForAutomaticLeakWatch(job: Job) {
    val jobId = job.hashCode().toLong()
    val onCompletion: (Throwable?) -> Unit = {
        LeakWatch.notifyJobFinished(jobId, structured = true)
    }
    // SR006 already owns one completion hook per Job (CoroutineAnalysis' completion registrar).
    // Subscribing there keeps a single invokeOnCompletion on the Job and fans the terminal state out
    // to both the coroutine registry and the leak watch; a second hook would duplicate the boundary.
    if (CoroutineAnalysis.registerJobCompletionListener(job, onCompletion)) return
    // No completion registrar (dfxlogging not linked): keep one local hook so the watch still works.
    job.invokeOnCompletion(onCompletion)
}

/**
 * Install automatic Job-finished -> [CoroutineLeakWatch.onJobFinished] using page-scoped captures.
 * Idempotent enough for Demo: multiple installs may duplicate watches (watcher dedups by identity).
 */
fun Job.installLeakWatchAutoCapture(
    jobScope: JobScopeKind = JobScopeKind.Structured,
    extraRefs: () -> List<CapturedRef> = { emptyList() },
) {
    // Resolve the page now: the completion callback may run after the user moved to another page.
    val registrationPageId = LifecycleLeakWatcher.currentPageId()
    invokeOnCompletion {
        val refs = buildList {
            addAll(LeakWatchCapture.snapshotForPage(registrationPageId))
            addAll(extraRefs())
        }
        if (refs.isEmpty()) return@invokeOnCompletion
        CoroutineLeakWatch.onJobFinished(
            jobId = hashCode().toLong(),
            jobScope = jobScope,
            capturedRefs = refs,
        )
    }
}

/** Product convenience: auto-capture from current page scope (no manual CapturedRef list). */
fun Job.notifyLeakWatchOnCompletion(jobScope: JobScopeKind = JobScopeKind.Structured) {
    notifyLeakWatchOnCompletion(jobScope) { LeakWatchCapture.snapshotForCurrentPage() }
}
