/*
 * Copyright (C) 2026. Compose page container - framework inject for remember/page scope.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package kotlin.dfx.leakcanary.watcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Framework page container: enter/leave page scope + watch [pageToken] on dispose.
 * Host/Nav should call this at **one** route wrap point (not every business page).
 *
 * [SideEffect] sets [LifecycleLeakWatcher.enterPage] before child [SideEffect]s so
 * KCP [TrackRemember] can bind into the current page scope (DisposableEffect alone
 * can run after children).
 */
@Composable
fun LeakWatchPage(
    pageId: String,
    content: @Composable () -> Unit,
) {
    val pageToken = remember(pageId) { PageLeakToken(pageId) }
    // Parent SideEffect is recorded before [content] composes -> runs before child binds.
    SideEffect {
        LifecycleLeakWatcher.enterPage(pageId)
        LifecycleLeakWatcher.registerPageScoped(pageToken, pageId)
    }
    DisposableEffect(pageId) {
        onDispose {
            LifecycleLeakWatcher.watchOnDestroy(pageToken, "page:$pageId")
            LifecycleLeakWatcher.leavePage(pageId)
        }
    }
    // Auto-track page token at remember dispose (same boundary as TrackRemember).
    TrackRemember(value = pageToken, tag = "auto-track-page:$pageId")
    content()
}

class PageLeakToken(val pageId: String)

/**
 * Register [value] into page scope and TrackRemember - preferred in-page API when
 * compiler plugin is not enabled yet.
 */
@Composable
fun RememberTracked(
    value: Any,
    tag: String,
) {
    SideEffect {
        LifecycleLeakWatcher.registerPageScoped(value)
    }
    TrackRemember(value = value, tag = tag)
}
