/*
 * Copyright (C) 2026. SR007/SR008 - LeakWatch boundary hooks (StableRef + Job).
 *
 * Licensed under the Apache License, Version 2.0.
 */

@file:OptIn(NativeRuntimeApi::class)

package kotlin.native.runtime

/**
 * Boundary hooks for LeakCanary / DevTools automatic registration.
 *
 * - StableRef create: [kotlinx.cinterop.createStablePointer] after ExternalRCRef is created.
 * - StableRef dispose: [kotlinx.cinterop.disposeStablePointer] before release.
 * - Job: invoked when Runtime (or library bridge) observes a Job terminal state.
 *   Full kotlinx.coroutines auto-capture is SR008; this API is the Runtime side sink.
 */
public object LeakWatch {
    private var stableRefCreateHandler: ((referent: Any, stableRefId: Long, createStackPcs: LongArray) -> Unit)? = null
    private var stableRefDisposeHandler: ((referent: Any, stableRefId: Long, disposeStackPcs: LongArray) -> Unit)? = null
    private var jobFinishedHandler: ((jobId: Long, structured: Boolean) -> Unit)? = null

    public fun registerStableRefCreateHandler(
        handler: (referent: Any, stableRefId: Long, createStackPcs: LongArray) -> Unit,
    ) {
        stableRefCreateHandler = handler
    }

    public fun unregisterStableRefCreateHandler() {
        stableRefCreateHandler = null
    }

    internal fun hasStableRefCreateHandler(): Boolean = stableRefCreateHandler != null

    internal fun notifyStableRefCreate(referent: Any, stableRefId: Long, createStackPcs: LongArray) {
        stableRefCreateHandler?.invoke(referent, stableRefId, createStackPcs)
    }

    public fun registerStableRefDisposeHandler(
        handler: (referent: Any, stableRefId: Long, disposeStackPcs: LongArray) -> Unit,
    ) {
        stableRefDisposeHandler = handler
    }

    public fun unregisterStableRefDisposeHandler() {
        stableRefDisposeHandler = null
    }

    internal fun hasStableRefDisposeHandler(): Boolean = stableRefDisposeHandler != null

    internal fun notifyStableRefDispose(referent: Any, stableRefId: Long, disposeStackPcs: LongArray) {
        stableRefDisposeHandler?.invoke(referent, stableRefId, disposeStackPcs)
    }

    /**
     * Register Job-finished boundary handler (SR008).
     * [structured] true ~ structured concurrency scope; false ~ GlobalScope-like.
     */
    public fun registerJobFinishedHandler(
        handler: (jobId: Long, structured: Boolean) -> Unit,
    ) {
        jobFinishedHandler = handler
    }

    public fun unregisterJobFinishedHandler() {
        jobFinishedHandler = null
    }

    /**
     * Notify Job reached a terminal state. Called from library bridge today;
     * future kotlinx.coroutines / Runtime integration should call this automatically.
     */
    public fun notifyJobFinished(jobId: Long, structured: Boolean = true) {
        jobFinishedHandler?.invoke(jobId, structured)
    }
}
