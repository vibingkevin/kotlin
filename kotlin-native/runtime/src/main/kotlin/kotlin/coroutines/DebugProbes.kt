/*
 * Copyright 2010-2018 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package kotlin.coroutines.native.internal

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.createCoroutineUnintercepted
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.native.concurrent.ThreadLocal
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.internal.escapeAnalysis.Escapes

// The registry collects DebugProbes events after coroutine analysis is enabled.

internal typealias CoroutineJobIdResolver = (CoroutineContext) -> Long?
internal typealias CoroutineJobParentResolver = (CoroutineContext) -> Long?
internal typealias CoroutineJobCompletionRegistrar = (CoroutineContext, Long, (Throwable?) -> Unit) -> Boolean

/** Resolves kotlinx CoroutineName without introducing a stdlib dependency on kotlinx. */
internal typealias CoroutineJobNameResolver = (CoroutineContext) -> String?

internal object CoroutineProbeHooks {
    // Negative synthetic ids cannot collide with the positive SDK Job ids. Never reset across sessions.
    val fallbackId = AtomicLong(0)
    val jobIdResolver = AtomicReference<CoroutineJobIdResolver?>(null)
    val jobParentResolver = AtomicReference<CoroutineJobParentResolver?>(null)
    val jobNameResolver = AtomicReference<CoroutineJobNameResolver?>(null)
    val jobCompletionRegistrar = AtomicReference<CoroutineJobCompletionRegistrar?>(null)
}

internal fun installCoroutineJobIdResolverHook(resolveId: CoroutineJobIdResolver) {
    CoroutineProbeHooks.jobIdResolver.store(resolveId)
}

internal fun installCoroutineJobParentResolverHook(resolveParentId: CoroutineJobParentResolver) {
    CoroutineProbeHooks.jobParentResolver.store(resolveParentId)
}

internal fun installCoroutineJobNameResolverHook(resolveName: CoroutineJobNameResolver) {
    CoroutineProbeHooks.jobNameResolver.store(resolveName)
}

internal fun installCoroutineJobCompletionRegistrarHook(register: CoroutineJobCompletionRegistrar) {
    CoroutineProbeHooks.jobCompletionRegistrar.store(register)
}

/**
 * Routes an auxiliary Job-terminal subscriber through the one completion registrar that owns the
 * per-Job invokeOnCompletion. Returns false when no registrar is installed.
 */
internal fun registerCoroutineJobCompletion(
    context: CoroutineContext,
    registration: Long,
    callback: (Throwable?) -> Unit,
): Boolean = CoroutineProbeHooks.jobCompletionRegistrar.load()?.invoke(context, registration, callback) ?: false


@ThreadLocal
internal object CoroutineSuspendSiteHolder {
    // Thread-local: the record->probe call pair runs on one thread, so suspend sites cannot leak
    // across coroutines running on other threads.
    var lastFile: String = ""
    var lastLine: Int = -1
    // The compiler marks suspend sites that belong to the coroutine library itself
    // (kotlinx.coroutines / kotlin.coroutines). The registry uses it to keep reporting the nearest
    // user-code site instead of a library-internal frame.
    var lastFromLibrary: Boolean = false
}

/**
 * A suspend call in tail position (`return foo(...)` inside a function whose suspend calls
 * are *all* tail calls) is delegated without a state machine, so that frame neither records a site nor
 * probes. The compiler reports the delegation site here, right before handing control to the callee,
 * and the callee's own probe picks it up as "the nearest user-code frame".
 *
 * Scoped by job id (resolved from the continuation being passed) so a pending entry can never be
 * attributed to another coroutine; cleared as soon as it is consumed, on resume of the same job, and
 * whenever a more precise user-code site is recorded.
 */
@ThreadLocal
internal object CoroutineTailDelegationHolder {
    var jobId: Long = 0L
    var file: String = ""
    var line: Int = -1
    var fromLibrary: Boolean = false

    fun clear() {
        jobId = 0L
        file = ""
        line = -1
        fromLibrary = false
    }
}

@GCUnsafeCall("KotlinDfxIsCoroutineEnabled")
private external fun isCoroutineEnabledNative(): Boolean

@GCUnsafeCall("KotlinDfxObjectToNativePtr")
@Escapes.Nothing // takes the address only; no Kotlin reference is kept
private external fun objectToNativePtr(obj: Any?): Long

@GCUnsafeCall("KotlinDfxOnJobCreatedTracked")
private external fun onJobCreatedNative(label: Long, jobId: Long, parentId: Long): Long

@GCUnsafeCall("KotlinDfxOnJobNamedTracked")
@Escapes.Nothing // the C side copies the String and frees it immediately
private external fun onJobNamedNative(label: Long, jobId: Long, registrationId: Long, name: String)

@GCUnsafeCall("KotlinDfxOnJobTerminated")
private external fun onJobTerminatedNative(jobId: Long, registrationId: Long)

// Resolver ids are stable signed 64-bit values; null and zero mean no Job.
private fun normalizeJobId(raw: Long?): Long = raw ?: 0L

@GCUnsafeCall("KotlinDfxClaimCompletionObserver")
private external fun claimCompletionObserver(jobId: Long, sequence: Long): Boolean

@GCUnsafeCall("KotlinDfxResolveCompletionObserver")
private external fun resolveCompletionObserver(jobId: Long, sequence: Long, installed: Boolean)

@GCUnsafeCall("KotlinDfxOnJobBodyFinished")
private external fun onJobBodyFinished(jobId: Long, sequence: Long)

internal class CoroutineProbeRegistration(val jobId: Long, val sequence: Long)

internal class CoroutineProbeActivation(val registration: CoroutineProbeRegistration, val ticket: Long)

@ThreadLocal
internal object CoroutineProbeActivationHolder {
    var current: CoroutineProbeActivation? = null
}

@GCUnsafeCall("KotlinDfxBeginJobResume")
private external fun beginResumeNative(label: Long, jobId: Long, sequence: Long): Long

@GCUnsafeCall("KotlinDfxOnJobSuspendedActivation")
@Escapes.Nothing
private external fun suspendedActivationNative(
    label: Long, jobId: Long, sequence: Long, activation: Long, file: String, line: Int, fromLibrary: Int,
)

private fun resolveRegistration(frame: Continuation<*>): CoroutineProbeRegistration? {
    var completion: Continuation<*>? = frame
    while (completion is BaseContinuationImpl) {
        completion = completion.completion
    }
    return (completion as? ProbeCompletionContinuation<*>)?.registration
}

private fun resolveParentId(context: CoroutineContext): Long =
    normalizeJobId(CoroutineProbeHooks.jobParentResolver.load()?.invoke(context))

private fun notifyCreated(frame: Continuation<*>): CoroutineProbeRegistration? {
    if (!isCoroutineEnabledNative()) return null
    val resolver = CoroutineProbeHooks.jobIdResolver.load()
    val jobId = if (resolver == null) {
        CoroutineProbeHooks.fallbackId.addAndFetch(-1)
    } else {
        normalizeJobId(resolver(frame.context))
    }
    // An installed resolver can exclude non-Job continuations. Exhausted synthetic ids must not enter the SDK range.
    if (jobId == 0L || (resolver == null && jobId > 0L)) return null
    val parentId = resolveParentId(frame.context)
    val label = objectToNativePtr(frame)
    if (label == 0L) return null
    val sequence = onJobCreatedNative(label, jobId, parentId)
    if (sequence == 0L) return null
    val name = CoroutineProbeHooks.jobNameResolver.load()?.invoke(frame.context)
    if (!name.isNullOrEmpty()) {
        onJobNamedNative(label, jobId, sequence, name)
    }
    val registrar = CoroutineProbeHooks.jobCompletionRegistrar.load()
    // Capture only numeric identity; the observer cannot keep a continuation or context alive.
    if (registrar != null && claimCompletionObserver(jobId, sequence)) {
        var installed = false
        try {
            installed = registrar(frame.context, sequence) { _ -> onJobTerminatedNative(jobId, sequence) }
        } finally {
            resolveCompletionObserver(jobId, sequence, installed)
        }
    }
    return CoroutineProbeRegistration(jobId, sequence)
}

internal fun beginCoroutineProbeActivation(frame: Continuation<*>): CoroutineProbeActivation? {
    val registration = resolveRegistration(frame) ?: return null
    if (!isCoroutineEnabledNative()) return null
    val label = objectToNativePtr(frame)
    if (label == 0L) return null
    if (CoroutineTailDelegationHolder.jobId == registration.jobId) CoroutineTailDelegationHolder.clear()
    val ticket = beginResumeNative(label, registration.jobId, registration.sequence)
    return if (ticket == 0L) null else CoroutineProbeActivation(registration, ticket)
}

private fun notifySuspended(frame: Continuation<*>) {
    val registration = resolveRegistration(frame) ?: return
    if (!isCoroutineEnabledNative()) return
    val label = objectToNativePtr(frame)
    if (label == 0L) return
    val jobId = registration.jobId

    var file = CoroutineSuspendSiteHolder.lastFile
    var line = CoroutineSuspendSiteHolder.lastLine
    var fromLibrary = CoroutineSuspendSiteHolder.lastFromLibrary

    // A tail-delegated site belongs to this job and was recorded just before control went to the
    // callee, so it is the innermost *user* frame of this suspension chain - prefer it.
    val tail = CoroutineTailDelegationHolder
    if (tail.jobId != 0L && tail.jobId == jobId) {
        file = tail.file
        line = tail.line
        fromLibrary = tail.fromLibrary
        tail.clear()
    }

    val activation = CoroutineProbeActivationHolder.current ?: return
    if (activation.registration.jobId != jobId || activation.registration.sequence != registration.sequence) return
    suspendedActivationNative(
        label, jobId, registration.sequence, activation.ticket, file, line, if (fromLibrary) 1 else 0,
    )
}

/**
 * Injected by the compiler in COROUTINE_SUSPENDED branches: records the suspend site
 * (file/line are compile-time constants), see NativeSuspendFunctionLowering.
 */
@SinceKotlin("1.3")
internal fun recordCoroutineSuspendSite(file: String, line: Int, fromLibrary: Int) {
    CoroutineSuspendSiteHolder.lastFile = file
    CoroutineSuspendSiteHolder.lastLine = line
    CoroutineSuspendSiteHolder.lastFromLibrary = fromLibrary != 0
    // A real user-code suspend point is more precise than a pending delegation hint.
    if (fromLibrary == 0) CoroutineTailDelegationHolder.clear()
}

/**
 * Injected by the compiler right before a tail-position suspend call is delegated
 * (`return foo(...)` in a function that needs no state machine). Records the delegation site,
 * scoped to the job the callee will run in.
 */
@SinceKotlin("1.3")
internal fun recordCoroutineTailDelegation(frame: Continuation<*>, file: String, line: Int, fromLibrary: Int) {
    val registration = resolveRegistration(frame) ?: return
    if (!isCoroutineEnabledNative()) return
    val jobId = registration.jobId
    val holder = CoroutineTailDelegationHolder
    // One suspension chain can delegate through several tail calls (user helper -> kotlinx await
    // -> library internals). Each callee records its own site before suspending, so a later
    // library-internal record must not overwrite the user-code line recorded by the outermost
    // caller: keep the first user site of the chain and only let user code replace a library one.
    if (holder.jobId == jobId && !holder.fromLibrary) return
    holder.jobId = jobId
    holder.file = file
    holder.line = line
    holder.fromLibrary = fromLibrary != 0
}

internal class ProbeCompletionContinuation<T>(
    private val delegate: Continuation<T>,
    val registration: CoroutineProbeRegistration,
) : Continuation<T> {
    // A coroutine reaches a terminal state exactly once; resumeWith may be called again by broken
    // callers, and reporting twice would double-count in the registry. 0 = not reported, 1 = reported.
    private val terminated = AtomicInt(0)

    override val context: CoroutineContext
        get() = delegate.context

    internal fun finishBody() {
        if (terminated.compareAndSet(0, 1)) {
            onJobBodyFinished(registration.jobId, registration.sequence)
        }
    }

    override fun resumeWith(result: Result<T>) {
        finishBody()
        delegate.resumeWith(result)
    }
}

/**
 * This probe is invoked when coroutine is being created and it can replace completion
 * with its own wrapped object to intercept completion of this coroutine.
 *
 * This probe is invoked from stdlib implementation of [createCoroutineUnintercepted] function.
 *
 * Once created, coroutine is repeatedly [resumed][probeCoroutineResumed] and [suspended][probeCoroutineSuspended],
 * until it is complete. On completion, the object that was returned by this probe is invoked.
 *
 * ```
 * +-------+  probeCoroutineCreated +-----------+
 * | START | ---------------------->| SUSPENDED |
 * +-------+                        +-----------+
 *                probeCoroutineResumed |   ^ probeCoroutineSuspended
 *                                      V   |
 *                                  +------------+ completion invoked  +-----------+
 *                                  |   RUNNING  | ------------------->| COMPLETED |
 *                                  +------------+                     +-----------+
 * ```
 */
@SinceKotlin("1.3")
internal fun <T> probeCoroutineCreated(completion: Continuation<T>): Continuation<T> {
    // A nested suspend lambda may use the enclosing frame as its completion. Wrapping that
    // frame would report the enclosing Job again and complete it while it is still running.
    if (completion is BaseContinuationImpl) return completion
    val registration = notifyCreated(completion) ?: return completion
    return ProbeCompletionContinuation(completion, registration)
}

/**
 * This probe is invoked when coroutine is resumed using [Continuation.resumeWith].
 *
 * The stdlib resume loop uses [beginCoroutineProbeActivation] to retain the execution ticket
 * until invokeSuspend returns. This entry point remains available for probe callers.
 *
 * Coroutines machinery implementation guarantees that the actual [frame] instance extends
 * [BaseContinuationImpl] class, despite the fact that the declared type of [frame]
 * parameter in this function is `Continuation<*>`. See [probeCoroutineCreated] for details.
 */
@SinceKotlin("1.3")
internal fun probeCoroutineResumed(frame: Continuation<*>) {
    CoroutineProbeActivationHolder.current = beginCoroutineProbeActivation(frame)
}

/**
 * This probe is invoked when coroutine is suspended using [suspendCoroutineUninterceptedOrReturn], that is
 * when the corresponding `block` returns [COROUTINE_SUSPENDED].
 *
 * This probe is invoked from compiler-generated code in `NativeSuspendFunctionLowering.irReturnIfSuspended`,
 * which is why the suspend site is taken from [CoroutineSuspendSiteHolder] rather than from an argument.
 */
@SinceKotlin("1.3")
internal fun probeCoroutineSuspended(frame: Continuation<*>) {
    notifySuspended(frame)
}
