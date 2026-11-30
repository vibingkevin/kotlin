/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

package kotlin.native.runtime

import kotlin.native.internal.GCUnsafeCall
import kotlin.native.internal.escapeAnalysis.Escapes
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.ExperimentalForeignApi

/**
 * SR007 CDP bridge (KMPLeak domain <-> leakcanary):
 *  - [setLeakWatchControl]: leakcanary registers the control callback at startup (op: 1=start, 0=stop, 2=clear);
 DevTools starts/stops monitoring over CDP;
 *  - [publishLeakRecord]: detection results are pushed as JSON into the runtime queue; the KMPLeak domain polls it and
 emits the KMPLeak.leakDetected event.
 */
@OptIn(ExperimentalForeignApi::class)
public object DfxLeakBridge {

    public fun setLeakWatchControl(callback: CPointer<CFunction<(Int) -> Unit>>?): Unit =
            dfxSetLeakWatchControl(callback)

    public fun publishLeakRecord(json: String): Unit = dfxPublishLeakRecord(json)

    @Escapes(0)
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dfxSetLeakWatchControl")
    private external fun dfxSetLeakWatchControl(callback: CPointer<CFunction<(Int) -> Unit>>?)

    @Escapes(0)
    @GCUnsafeCall("Kotlin_native_runtime_Debugging_dfxPublishLeakRecord")
    private external fun dfxPublishLeakRecord(json: String)
}
