/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.watcher

import kotlinx.coroutines.sync.Mutex

/**
 * OHOS lifecycle / Ability / page-scope boundary helpers.
 *
 * Framework injects at Ability destroy and page dispose; business code should not call watch manually.
 *
 * Maps/lists are touched from UI, Job-completion, and NAPI lifecycle callbacks concurrently -
 * all mutations and snapshots go through [withLockBlocking] to avoid ConcurrentModificationException.
 */
object LifecycleLeakWatcher {
    private class AbilityToken(val name: String)

    private val mutex = Mutex()
    private val abilityTokens = mutableMapOf<String, AbilityToken>()
    private val abilityScopedTargets = mutableMapOf<String, MutableList<Any>>()
    private val pageScopedTargets = mutableMapOf<String, MutableList<Any>>()
    private var currentAbilityName: String = "EntryAbility"
    private var currentPageId: String? = null

    fun watchOnDestroy(target: Any, tag: String = "lifecycle:onDestroy") {
        ComposeLeakWatcher.DEFAULT_WATCHER.watch(target, tag)
    }

    fun watchOnCleared(target: Any, tag: String = "lifecycle:onCleared") {
        ComposeLeakWatcher.DEFAULT_WATCHER.watch(target, tag)
    }

    /** Host Ability onCreate - establishes Ability-scoped token. */
    fun notifyAbilityCreate(abilityName: String) {
        val name = abilityName.ifBlank { "EntryAbility" }
        withLockBlocking {
            currentAbilityName = name
            abilityTokens.getOrPut(name) { AbilityToken(name) }
            abilityScopedTargets.getOrPut(name) { mutableListOf() }
        }
    }

    /**
     * Host Ability onDestroy - watches Ability token + all Ability-scoped registered targets.
     * Called from ArkTS via NAPI -> @CName.
     */
    fun notifyAbilityDestroy(abilityName: String) {
        val (name, token, scoped) = withLockBlocking {
            val resolved = abilityName.ifBlank { currentAbilityName }
            val destroyedToken = abilityTokens.remove(resolved) ?: AbilityToken(resolved)
            val targets = abilityScopedTargets.remove(resolved)?.toList().orEmpty()
            if (currentAbilityName == resolved) {
                currentAbilityName = "EntryAbility"
            }
            Triple(resolved, destroyedToken, targets)
        }
        watchOnDestroy(token, "ability:$name")
        scoped.forEach { target ->
            watchOnDestroy(target, "ability:$name:scoped")
        }
        kotlin.dfx.leakcanary.internal.StableRefAliveTracker.scanOnLifecycleDestroy("abilityDestroy:$name")
    }

    fun currentAbility(): String = withLockBlocking { currentAbilityName }

    fun enterPage(pageId: String) {
        withLockBlocking {
            currentPageId = pageId
            pageScopedTargets.getOrPut(pageId) { mutableListOf() }
        }
    }

    fun leavePage(pageId: String) {
        val scoped = withLockBlocking {
            val targets = pageScopedTargets.remove(pageId)?.toList().orEmpty()
            // A target registered before this fix may still sit in the Ability table; drop it so the
            // watcher stops holding it after the page is gone.
            targets.forEach { unregisterAbilityScopedUnlocked(it) }
            if (currentPageId == pageId) currentPageId = null
            targets
        }
        scoped.forEach { target ->
            watchOnDestroy(target, "page:$pageId:scoped")
        }
        kotlin.dfx.leakcanary.internal.StableRefAliveTracker.scanOnLifecycleDestroy("pageLeave:$pageId")
    }

    /**
     * Register a target bound to the current page (and Ability).
     * Used by framework inject / Job auto-capture; Demo scenarios may also register intentionally leaked objects.
     */
    fun registerPageScoped(target: Any, pageId: String? = null) {
        withLockBlocking {
            val pid = pageId ?: currentPageId
            if (pid != null) {
                // Page-scoped only: also pinning the Ability kept the object alive after leavePage(),
                // where only the page list is cleared, and the detector then reported it as a leak
                // held by the watcher itself.
                pageScopedTargets.getOrPut(pid) { mutableListOf() }.let { list ->
                    if (list.none { it === target }) list.add(target)
                }
            } else {
                registerAbilityScopedUnlocked(target, currentAbilityName)
            }
        }
    }

    /**
     * Bind [target] to the current Ability even when no page is active.
     * Ability destroy will [watchOnDestroy] these without a manual watch in business code.
     */
    fun registerAbilityScoped(target: Any, abilityName: String? = null) {
        withLockBlocking {
            registerAbilityScopedUnlocked(target, abilityName ?: currentAbilityName)
        }
    }

    fun pageScopedSnapshot(pageId: String? = null): List<Any> = withLockBlocking {
        val pid = pageId ?: currentPageId ?: return@withLockBlocking emptyList()
        pageScopedTargets[pid]?.toList().orEmpty()
    }

    fun abilityScopedSnapshot(abilityName: String? = null): List<Any> = withLockBlocking {
        val name = (abilityName ?: currentAbilityName).ifBlank { currentAbilityName }
        abilityScopedTargets[name]?.toList().orEmpty()
    }

    fun currentPageId(): String? = withLockBlocking { currentPageId }

    private fun unregisterAbilityScopedUnlocked(target: Any) {
        abilityScopedTargets.values.forEach { list -> list.removeAll { it === target } }
    }

    private fun registerAbilityScopedUnlocked(target: Any, abilityName: String) {
        val name = abilityName.ifBlank { currentAbilityName }
        abilityScopedTargets.getOrPut(name) { mutableListOf() }.let { list ->
            if (list.none { it === target }) list.add(target)
        }
    }

    /** Brief spin - holders only touch maps/lists, never GC/dump. */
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
}
