/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary - SR012 StableRef dispose Hook bridge.
 *
 * Licensed under the Apache License, Version 2.0.
 */

@file:OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)

package kotlin.dfx.leakcanary.internal

import kotlin.dfx.leakcanary.watcher.ComposeLeakWatcher
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.identityHashCode
import kotlin.native.runtime.LeakWatch
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex

/**
 * StableRef.dispose -> watch bridge.
 *
 * Product path: **smart filter** (skip Compose/framework noise) is the primary gate.
 * Hard rate-limit is only a last-resort safety valve (default unlimited when smart filter on).
 */
internal object StableRefHookBridge {
    private var installed = false
    private var forwardAll: Boolean = false
    private var armedRemaining: Int = 0
    private var smartFilter: Boolean = true
    /** 0 = unlimited (preferred with smartFilter). */
    private var maxPerSecond: Int = 0
    private val monoStart = TimeSource.Monotonic.markNow()
    private var windowStartMs: Long = 0L
    private var windowCount: Int = 0

    /** Identity dedup: same referent within [dedupWindowMs] is forwarded at most once. */
    private var dedupWindowMs: Long = 2_000L
    private val recentForwardIdentity = mutableMapOf<Int, Long>()
    private val dedupMutex = Mutex()

    private val skipExactSimpleNames = setOf(
        "Companion",
        "Unit",
    )

    /** Compose / KN framework noise that floods dispose during recomposition. */
    private val skipClassNamePrefixes = listOf(
        "androidx.",
        "kotlinx.coroutines.",
        "kotlin.coroutines.",
        "kotlin.native.",
        "kotlinx.cinterop.",
        "org.jetbrains.skia.",
        "org.jetbrains.skiko.",
        "com.tencent.compose.ui.",
    )

    fun installHook(
        forwardAllDisposes: Boolean = true,
        maxPerSecond: Int = 0,
        smartFilter: Boolean = true,
    ) {
        forwardAll = forwardAllDisposes
        this.maxPerSecond = maxPerSecond.coerceAtLeast(0)
        this.smartFilter = smartFilter
        if (installed) return
        installed = true
        LeakWatch.registerStableRefDisposeHandler { referent, stableRefId, disposeStackPcs ->
            StableRefAliveTracker.onDispose(stableRefId)
            if (!shouldForward(referent)) return@registerStableRefDisposeHandler
            ComposeLeakWatcher.DEFAULT_WATCHER.watchStableRefBoundarySync(
                referent = referent,
                stableRefId = stableRefId,
                disposeStackPcs = disposeStackPcs,
            )
        }
    }

    fun updateRateLimit(maxPerSecond: Int) {
        this.maxPerSecond = maxPerSecond.coerceAtLeast(0)
    }

    fun updateSmartFilter(enabled: Boolean) {
        smartFilter = enabled
    }

    /**
     * Temporarily disable/enable dispose->watch forwarding without uninstalling the Runtime hook.
     * Used by maxQueue E2E so StableRef traffic cannot FIFO-drop a full batch.
     */
    fun setForwardAllDisposes(enabled: Boolean) {
        forwardAll = enabled
    }

    /** Extra one-shot captures that bypass smart filter + rate limit. */
    fun armNextDisposes(count: Int = 1) {
        if (count <= 0) return
        if (!installed) {
            installHook(forwardAllDisposes = false, maxPerSecond = 0, smartFilter = true)
        }
        armedRemaining += count
    }

    private fun shouldForward(referent: Any): Boolean {
        val armed = armedRemaining
        if (armed > 0) {
            armedRemaining = armed - 1
            return true
        }
        if (!forwardAll) return false

        // Avoid enqueue during symbolize / retaining-path STW (SIGSEGV on FFRT).
        if (ComposeLeakWatcher.DEFAULT_WATCHER.isDfxHeavyWork()) {
            return false
        }

        if (smartFilter && isFrameworkNoise(referent)) {
            return false
        }

        if (!passIdentityDedup(referent)) {
            return false
        }

        if (maxPerSecond <= 0) return true
        val now = monoStart.elapsedNow().inWholeMilliseconds
        if (windowStartMs == 0L || now - windowStartMs >= 1000L) {
            windowStartMs = now
            windowCount = 0
        }
        if (windowCount >= maxPerSecond) return false
        windowCount++
        return true
    }

    private fun passIdentityDedup(referent: Any): Boolean {
        val now = monoStart.elapsedNow().inWholeMilliseconds
        val id = referent.identityHashCode()
        return withDedupLockBlocking {
            pruneDedupUnlocked(now)
            val last = recentForwardIdentity[id]
            if (last != null && now - last < dedupWindowMs) {
                return@withDedupLockBlocking false
            }
            recentForwardIdentity[id] = now
            true
        }
    }

    private fun pruneDedupUnlocked(now: Long) {
        if (recentForwardIdentity.size < 256) return
        val it = recentForwardIdentity.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (now - e.value >= dedupWindowMs) it.remove()
        }
    }

    private inline fun <T> withDedupLockBlocking(action: () -> T): T {
        while (!dedupMutex.tryLock()) {
            // spin - holders only touch the dedup map
        }
        try {
            return action()
        } finally {
            dedupMutex.unlock()
        }
    }

    private fun isFrameworkNoise(referent: Any): Boolean {
        if (isBuiltinSkip(referent)) return true
        val kClass = referent::class
        val simple = kClass.simpleName
        if (simple != null && simple in skipExactSimpleNames) return true
        val qn = kClass.qualifiedName ?: return false
        return skipClassNamePrefixes.any { qn.startsWith(it) }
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
