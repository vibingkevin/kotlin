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

@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package kotlin.dfx.logging

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.AtomicArray
import kotlin.native.identityHashCode
import kotlin.native.ref.WeakReference
import kotlin.native.EagerInitialization
import co.touchlab.kermit.Logger
import kotlin.native.runtime.CoroutineAnalysis
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job

private var dfxCoroutineResolversInstalled = false

private sealed interface CompletionState

/**
 * One Job terminal notification, dispatched to both DFX subscribers.
 *
 * [registration]/[callback] belong to the coroutine registry and keep the "newest registration wins"
 * rule, so reinstalling the registry cannot stack handlers. [listeners] is the append-only slot for
 * auxiliary subscribers (LeakCanary's Job leak watch, which uses a reserved negative registration):
 * without it the two subsystems would each install their own invokeOnCompletion on the same Job.
 */
private class WaitingCompletion(
    val registration: Long,
    val callback: ((Throwable?) -> Unit)?,
    val listeners: List<(Throwable?) -> Unit> = emptyList(),
) : CompletionState {
    fun dispatch(cause: Throwable?) {
        // Each subscriber is an independent DFX subsystem: a throwing coroutine-registry callback must
        // not stop the leak watch from seeing the terminal state (that would report the Job as leaked).
        notifySafely(callback, cause)
        listeners.forEach { notifySafely(it, cause) }
    }

    private fun notifySafely(callback: ((Throwable?) -> Unit)?, cause: Throwable?) {
        try {
            callback?.invoke(cause)
        } catch (t: Throwable) {
            // The remaining subscribers still have to be notified, but the failure must stay visible:
            // this module is the DFX observability layer, so a silent catch would hide its own bugs.
            Logger.e("Job completion subscriber failed", t)
        }
    }
}

private object FinishedCompletion : CompletionState

private class JobIdentity(val reference: WeakReference<Job>, val id: Long) {
    private val installed = AtomicInt(0)
    private val completion = AtomicReference<CompletionState>(WaitingCompletion(0, null))

    fun observe(job: Job, registration: Long, callback: (Throwable?) -> Unit) {
        while (true) {
            val previous = completion.load()
            if (previous === FinishedCompletion) {
                // Late observers only need the terminal notification to remove the registry record.
                callback(null)
                return
            }
            val waiting = previous as WaitingCompletion
            val next = if (registration < 0) {
                // Auxiliary subscriber: append once, never replace the coroutine-registry callback.
                if (waiting.listeners.any { it === callback }) return
                WaitingCompletion(waiting.registration, waiting.callback, waiting.listeners + callback)
            } else {
                if (waiting.registration > registration) return
                WaitingCompletion(registration, callback, waiting.listeners)
            }
            if (completion.compareAndSet(previous, next)) break
        }
        if (installed.compareAndSet(0, 1)) {
            // The Job retains one bridge; callbacks keep only numeric identity.
            job.invokeOnCompletion { cause ->
                val previous = completion.exchange(FinishedCompletion)
                (previous as? WaitingCompletion)?.dispatch(cause)
            }
        }
    }
}

private object JobIdentities {
    private val nextId = AtomicLong(0)
    private const val BUCKET_COUNT = 256
    private val buckets = AtomicArray<List<JobIdentity>>(BUCKET_COUNT) { emptyList() }

    fun id(job: Job?): Long? = if (job == null) null else entry(job).id

    fun observe(job: Job, registration: Long, callback: (Throwable?) -> Unit) {
        entry(job).observe(job, registration, callback)
    }

    private fun entry(job: Job): JobIdentity {
        val bucket = job.identityHashCode() and (BUCKET_COUNT - 1)
        while (true) {
            val previous = buckets.loadAt(bucket)
            val existing = previous.firstOrNull { it.reference.get() === job }
            if (existing != null) return existing
            val id = nextId.addAndFetch(1)
            check(id > 0) { "Coroutine identity space exhausted" }
            val entry = JobIdentity(WeakReference(job), id)
            val live = previous.filter { it.reference.get() != null }
            if (buckets.compareAndSetAt(bucket, previous, live + entry)) return entry
        }
    }
}

/**
 * Installs kotlinx Job resolvers from the SDK because the Kotlin/Native stdlib cannot depend on kotlinx.
 */
@OptIn(NativeRuntimeApi::class, ExperimentalCoroutinesApi::class)
internal fun installDfxCoroutineResolversOnce() {
    if (dfxCoroutineResolversInstalled) return
    dfxCoroutineResolversInstalled = true
    CoroutineAnalysis.installJobIdResolver { context -> JobIdentities.id(context[Job]) }
    CoroutineAnalysis.installJobParentResolver { context -> JobIdentities.id(context[Job]?.parent) }
    CoroutineAnalysis.installJobNameResolver { context -> context[CoroutineName]?.name }
    CoroutineAnalysis.installJobCompletionBridge { context, registration, onCompletion ->
        val job = context[Job]
        if (job == null) {
            false
        } else {
            JobIdentities.observe(job, registration, onCompletion)
            true
        }
    }
}

@Suppress("DEPRECATION")
@OptIn(ExperimentalStdlibApi::class)
@EagerInitialization
private val dfxCoroutineResolvers: Unit = installDfxCoroutineResolversOnce()
