/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.watcher

import kotlin.dfx.leakcanary.platform.WatcherLogger

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * OHOS: defer watch off Composition dispose stack.
 * Sync watch + captureStackPcs during dispose has raced with FFRT detect (SIGSEGV).
 */
internal actual fun registerRememberInCurrentPage(value: Any) {
    val simple = value::class.simpleName.orEmpty()
    if (simple.contains("MutableState") || simple.contains("SnapshotState") || simple == "State") {
        WatcherLogger.debug("TrackRemember bind SKIPPED (compose state) class=$simple")
        return
    }
    val pageId = LifecycleLeakWatcher.currentPageId()
    if (pageId != null) {
        LifecycleLeakWatcher.registerPageScoped(value, pageId)
        WatcherLogger.debug(
            "TrackRemember bind page-scope page=$pageId class=${value::class.simpleName}",
        )
    } else {
        LifecycleLeakWatcher.registerAbilityScoped(value)
        WatcherLogger.debug(
            "TrackRemember bind ability-scope ability=${LifecycleLeakWatcher.currentAbility()} " +
                "class=${value::class.simpleName}",
        )
    }
}

internal actual fun trackRememberOnDispose(value: Any, tag: String) {
    WatcherLogger.debug("TrackRemember onDispose -> schedule watch tag=$tag class=${value::class.simpleName}")
    // Post to Main after current dispose/frame - avoid Runtime work on Composition teardown stack.
    CoroutineScope(Dispatchers.Main).launch {
        delay(1)
        while (ComposeLeakWatcher.DEFAULT_WATCHER.isDfxHeavyWork()) {
            delay(50)
        }
        WatcherLogger.debug("TrackRemember onDispose -> watch tag=$tag class=${value::class.simpleName}")
        ComposeLeakWatcher.DEFAULT_WATCHER.watch(value, tag)
    }
}
