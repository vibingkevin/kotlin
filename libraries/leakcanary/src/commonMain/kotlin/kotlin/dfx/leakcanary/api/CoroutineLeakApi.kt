/*
 * Copyright (C) 2026. SR008-min - coroutine Job boundary leak watch contract.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.api

import kotlin.reflect.KClass

/** SR008 `RefKind` - classification hint for [LeakWatchFilter]. */
enum class RefKind {
    LifecycleSensitive,
    Unknown,
    Skip,
}

/** SR008 job scope classification (PoC: caller supplies; full SR008 may infer). */
enum class JobScopeKind {
    Structured,
    GlobalScope,
    Unknown,
}

/** One captured reference reported when a Job finishes (SR008 contract). */
data class CapturedRef(
    val ref: Any,
    val kind: RefKind = RefKind.Unknown,
)

/**
 * SR008-min entry: Job completion hands captured refs to LeakCanary (SR013 consumes).
 *
 * PoC: Sample calls [onJobFinished] from `Job.invokeOnCompletion`.
 * Full SR008 may call the same API from Runtime after automatic capture.
 */
object CoroutineLeakWatch {
    private var consumer: ((jobId: Long, jobScope: JobScopeKind, capturedRefs: List<CapturedRef>) -> Unit)? = null

    internal fun setConsumer(
        handler: (jobId: Long, jobScope: JobScopeKind, capturedRefs: List<CapturedRef>) -> Unit,
    ) {
        consumer = handler
    }

    internal fun clearConsumer() {
        consumer = null
    }

    fun onJobFinished(
        jobId: Long,
        jobScope: JobScopeKind,
        capturedRefs: List<CapturedRef>,
    ) {
        if (capturedRefs.isEmpty()) return
        consumer?.invoke(jobId, jobScope, capturedRefs)
    }
}

/**
 * PoC helper: register [CoroutineLeakWatch.onJobFinished] when this [Job] completes.
 * Sample fills [capturedRefsProvider] from **inside** the Job body (SR008-min stand-in).
 * OHOS product path: prefer [installLeakWatchAutoCapture] / page-scoped captures (see ohosMain).
 */
fun kotlinx.coroutines.Job.notifyLeakWatchOnCompletion(
    jobScope: JobScopeKind,
    capturedRefsProvider: () -> List<CapturedRef>,
) {
    invokeOnCompletion {
        val refs = capturedRefsProvider()
        if (refs.isNotEmpty()) {
            CoroutineLeakWatch.onJobFinished(
                jobId = hashCode().toLong(),
                jobScope = jobScope,
                capturedRefs = refs,
            )
        }
    }
}

/** Optional marker - implementing types are skipped by [LeakWatchFilter]. */
interface LeakWatchSkipMarker

/**
 * SR013 filter for SR008 [CapturedRef] lists.
 * Does not traverse Continuation; only applies configured rules.
 */
object LeakWatchFilter {
    var skipMarkerInterface: KClass<*> = LeakWatchSkipMarker::class

    private val skipKClasses = mutableSetOf<KClass<*>>()
    private val skipClassNamePrefixes = mutableSetOf<String>()
    private val watchKClasses = mutableSetOf<KClass<*>>()

    fun registerSkip(kclass: KClass<*>) {
        skipKClasses.add(kclass)
    }

    fun registerSkip(classNamePrefix: String) {
        if (classNamePrefix.isNotEmpty()) {
            skipClassNamePrefixes.add(classNamePrefix)
        }
    }

    fun registerWatch(kclass: KClass<*>) {
        watchKClasses.add(kclass)
    }

    fun resetForTests() {
        skipKClasses.clear()
        skipClassNamePrefixes.clear()
        watchKClasses.clear()
        skipMarkerInterface = LeakWatchSkipMarker::class
        watchedCount = 0
        skippedCount = 0
    }

    var watchedCount: Int = 0
        private set

    var skippedCount: Int = 0
        private set

    fun shouldWatch(jobScope: JobScopeKind, captured: CapturedRef): Boolean {
        val watch = shouldWatchInternal(jobScope, captured)
        if (watch) watchedCount++ else skippedCount++
        return watch
    }

    private fun shouldWatchInternal(jobScope: JobScopeKind, captured: CapturedRef): Boolean {
        if (jobScope == JobScopeKind.GlobalScope) return false
        if (captured.kind == RefKind.Skip) return false

        val ref = captured.ref
        if (isBuiltinSkip(ref)) return false
        if (skipMarkerInterface.isInstance(ref)) return false

        val refClass = ref::class
        if (refClass in skipKClasses) return false

        val className = refClass.simpleName ?: return captured.kind == RefKind.LifecycleSensitive
        if (skipClassNamePrefixes.any { className.startsWith(it) }) return false

        if (watchKClasses.isNotEmpty()) {
            return refClass in watchKClasses || captured.kind == RefKind.LifecycleSensitive
        }

        return true
    }

    private fun isBuiltinSkip(ref: Any): Boolean = when (ref) {
        is String,
        is Char,
        is Byte,
        is Short,
        is Int,
        is Long,
        is Float,
        is Double,
        is Boolean,
        -> true
        else -> false
    }
}
