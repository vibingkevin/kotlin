/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary - StableRef alive table (undisposed alert).
 *
 * Licensed under the Apache License, Version 2.0.
 */

@file:OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class, ExperimentalTime::class)

package kotlin.dfx.leakcanary.internal

import kotlin.dfx.leakcanary.api.ILeakDetectCallbacks
import kotlin.dfx.leakcanary.api.UndisposedStableRefInfo
import kotlin.dfx.leakcanary.api.WatcherConfig
import kotlin.dfx.leakcanary.platform.WatcherLogger
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.runtime.LeakWatch
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.sync.Mutex

/**
 * Android GlobalRef-style tracking: create registers, dispose unregisters;
 * aged or lifecycle-boundary survivors are reported as undisposed handle risk.
 *
 * create/dispose hooks may run on a different thread than [scanAged] (FFRT detect loop).
 * All [alive] access goes through [withLockBlocking] to avoid map corruption / NPE.
 */
internal object StableRefAliveTracker {
    private data class AliveEntry(
        val stableRefId: Long,
        val className: String,
        val createEpochMs: Long,
        val createStackPcs: LongArray,
        var alerted: Boolean = false,
    )

    private var installed = false
    private var enabled = true
    private var smartFilter = true
    private var alertAfterMs: Long = 15_000
    private var maxSize: Int = 200
    private val alive = linkedMapOf<Long, AliveEntry>()
    private val mutex = Mutex()
    private var callbacks: ILeakDetectCallbacks? = null

    private val skipExactSimpleNames = setOf("Companion", "Unit")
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

    fun install(config: WatcherConfig, callbacks: ILeakDetectCallbacks?) {
        enabled = config.trackStableRefAlive
        smartFilter = config.stableRefSmartFilter
        alertAfterMs = config.stableRefUndisposedAlertAfterMs.coerceAtLeast(0)
        maxSize = config.stableRefAliveMaxSize.coerceAtLeast(1)
        this.callbacks = callbacks
        if (!enabled) {
            uninstall()
            return
        }
        if (installed) return
        installed = true
        LeakWatch.registerStableRefCreateHandler { referent, stableRefId, createStackPcs ->
            onCreate(referent, stableRefId, createStackPcs)
        }
    }

    fun updateCallbacks(callbacks: ILeakDetectCallbacks?) {
        this.callbacks = callbacks
    }

    fun uninstall() {
        if (!installed) return
        LeakWatch.unregisterStableRefCreateHandler()
        installed = false
        withLockBlocking { alive.clear() }
    }

    fun onDispose(stableRefId: Long) {
        withLockBlocking { alive.remove(stableRefId) }
    }

    /** Periodic / lifecycle scan: alert entries older than [alertAfterMs]. */
    fun scanAged(reason: String = "age") {
        if (!enabled || !installed) return
        val now = nowEpochMs()
        val due = withLockBlocking {
            alive.values
                .filter { entry -> !entry.alerted && now - entry.createEpochMs >= alertAfterMs }
                .onEach { it.alerted = true }
                .toList()
        }
        due.forEach { entry ->
            emit(entry, now - entry.createEpochMs, reason)
        }
    }

    /** Ability/page destroy: alert all still-alive (non-alerted) entries. */
    fun scanOnLifecycleDestroy(reason: String) {
        if (!enabled || !installed) return
        val now = nowEpochMs()
        val pending = withLockBlocking {
            alive.values
                .filter { entry -> !entry.alerted }
                .onEach { it.alerted = true }
                .toList()
        }
        pending.forEach { entry ->
            emit(entry, now - entry.createEpochMs, reason)
        }
    }

    fun aliveCount(): Int = withLockBlocking { alive.size }

    private fun onCreate(referent: Any, stableRefId: Long, createStackPcs: LongArray) {
        if (!enabled) return
        if (smartFilter && isFrameworkNoise(referent)) return
        val className = referent::class.qualifiedName
            ?: referent::class.simpleName
            ?: "Unknown"
        val createPcsCopy = createStackPcs.copyOf()
        val createEpoch = nowEpochMs()
        withLockBlocking {
            while (alive.size >= maxSize && alive.isNotEmpty()) {
                val oldestKey = alive.keys.first()
                alive.remove(oldestKey)
                WatcherLogger.log(
                    "stableRef alive table full - dropped oldest id=0x${oldestKey.toULong().toString(16)}",
                )
            }
            alive[stableRefId] = AliveEntry(
                stableRefId = stableRefId,
                className = className,
                createEpochMs = createEpoch,
                createStackPcs = createPcsCopy,
            )
            WatcherLogger.debug(
                "stableRef create track id=0x${stableRefId.toULong().toString(16)} " +
                    "class=$className alive=${alive.size}",
            )
        }
    }

    private fun emit(entry: AliveEntry, ageMs: Long, reason: String) {
        val info = UndisposedStableRefInfo(
            stableRefId = entry.stableRefId,
            className = entry.className,
            createTimeEpochMs = entry.createEpochMs,
            ageMs = ageMs,
            reason = reason,
            createStackPcs = entry.createStackPcs,
        )
        WatcherLogger.log(
            "[undisposed] stableRef:0x${entry.stableRefId.toULong().toString(16)} " +
                "class=${entry.className} ageMs=$ageMs reason=$reason",
        )
        runCatching { callbacks?.onUndisposedStableRef(info) }
            .onFailure { e -> WatcherLogger.error("onUndisposedStableRef failed: ${e.message}") }
    }

    /**
     * Non-suspend lock for create/dispose hooks (same pattern as ComposeLeakWatcher queue).
     * Brief spin only - holders never GC/dump under this lock.
     */
    private inline fun <T> withLockBlocking(action: () -> T): T {
        while (!mutex.tryLock()) {
            // spin
        }
        try {
            return action()
        } finally {
            mutex.unlock()
        }
    }

    private fun nowEpochMs(): Long = Clock.System.now().toEpochMilliseconds()

    private fun isFrameworkNoise(referent: Any): Boolean {
        if (isBuiltinSkip(referent)) return true
        val simple = referent::class.simpleName
        if (simple != null && simple in skipExactSimpleNames) return true
        val qn = referent::class.qualifiedName ?: return false
        return skipClassNamePrefixes.any { qn.startsWith(it) }
    }

    private fun isBuiltinSkip(ref: Any): Boolean = when (ref) {
        is String, is Char, is Byte, is Short, is Int, is Long, is Float, is Double, is Boolean -> true
        else -> false
    }
}
