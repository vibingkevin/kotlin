/*
 * Copyright 2010-2023 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
@file:OptIn(ExperimentalForeignApi::class, NativeRuntimeApi::class)
package kotlinx.cinterop

import kotlin.native.internal.ref.*
import kotlin.native.runtime.LeakWatch
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.Profiling

internal fun createStablePointer(any: Any): COpaquePointer {
    val raw = createRetainedExternalRCRef(any)
    notifyStableRefCreateIfNeeded(raw, any)
    return interpretCPointer<CPointed>(raw)!!
}

internal fun disposeStablePointer(pointer: COpaquePointer) {
    val ref: ExternalRCRef = pointer.getRawValue()
    // SR012: Hook before GCUnsafeCall release/dispose — Runnable + safepoint OK for WeakReference.
    notifyStableRefDisposeIfNeeded(ref)
    releaseExternalRCRef(ref)
    disposeExternalRCRef(ref)
}

private fun notifyStableRefCreateIfNeeded(ref: ExternalRCRef, referent: Any) {
    if (!LeakWatch.hasStableRefCreateHandler()) return
    val createStackPcs = runCatching {
        Profiling.captureStackPcs(maxDepth = 24, skipFrames = 3)
    }.getOrElse { longArrayOf() }
    LeakWatch.notifyStableRefCreate(referent, ref.toLong(), createStackPcs)
}

private fun notifyStableRefDisposeIfNeeded(ref: ExternalRCRef) {
    if (!LeakWatch.hasStableRefDisposeHandler()) return
    val referent = dereferenceExternalRCRef(ref) ?: return
    val disposeStackPcs = runCatching {
        Profiling.captureStackPcs(maxDepth = 24, skipFrames = 3)
    }.getOrElse { longArrayOf() }
    LeakWatch.notifyStableRefDispose(referent, ref.toLong(), disposeStackPcs)
}

@PublishedApi
internal fun derefStablePointer(pointer: COpaquePointer): Any {
    val ref: ExternalRCRef = pointer.getRawValue()
    return dereferenceExternalRCRef(ref)!!
}
