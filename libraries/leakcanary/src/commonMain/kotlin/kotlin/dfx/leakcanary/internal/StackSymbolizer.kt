/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

@file:OptIn(NativeRuntimeApi::class)

package kotlin.dfx.leakcanary.internal

import kotlin.dfx.leakcanary.api.SymbolizedStackFrame
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.Profiling

/**
 * Lazy symbolization - the only call site for [Profiling.symbolizeStack] in the library (L1).
 * [leak point] frame selection lives in [WatchedTarget.selectLeakPoint] (business frames with line>0 first).
 *
 * When Profiling returns no line>0 (common if capture PCs miss DWARF), fall back to
 * [Throwable.getStackTrace] lines captured at watch() - same engine as exceptions.
 */
internal object StackSymbolizer {
    private var invocationCount = 0
    private val sourceLineInTrace = Regex("""\(([^()\n]+):(\d+)(?::(\d+))?\)""")

    fun symbolizeStackInvocationCount(): Int = invocationCount

    fun resetSymbolizeStackInvocationCount() {
        invocationCount = 0
    }

    fun symbolizeWatchStack(
        pcs: LongArray,
        registrationTraceLines: Array<String>? = null,
    ): List<SymbolizedStackFrame>? {
        if (pcs.isEmpty() && registrationTraceLines.isNullOrEmpty()) return null
        val fromPcs = if (pcs.isNotEmpty()) {
            runCatching {
                invocationCount++
                Profiling.symbolizeStack(pcs).map { frame ->
                    SymbolizedStackFrame(
                        functionName = frame.functionName,
                        sourceFile = frame.sourceFile,
                        lineNumber = frame.lineNumber,
                        column = frame.column,
                        image = frame.image,
                        imageOffset = frame.imageOffset,
                    )
                }
            }.getOrNull()
        } else {
            null
        }
        val withLine = fromPcs?.count { it.lineNumber > 0 } ?: 0
        // Stripped builds have no device-side line info by design; the address pair is then
        // the authoritative payload and must not be discarded in favour of trace text.
        val withAddress = fromPcs?.count { it.image.isNotEmpty() && it.imageOffset >= 0 } ?: 0
        if (withLine > 0 || withAddress > 0) return fromPcs
        val fromTrace = framesFromTraceLines(registrationTraceLines)
        return fromTrace ?: fromPcs
    }

    fun symbolizeDisposeStack(pcs: LongArray): List<SymbolizedStackFrame>? =
        symbolizeWatchStack(pcs, registrationTraceLines = null)

    internal fun framesFromTraceLines(lines: Array<String>?): List<SymbolizedStackFrame>? {
        if (lines.isNullOrEmpty()) return null
        val out = ArrayList<SymbolizedStackFrame>(lines.size)
        for (line in lines) {
            val m = sourceLineInTrace.find(line) ?: continue
            val file = m.groupValues[1]
            if (file.contains("<unknown>")) continue
            val ln = m.groupValues[2].toIntOrNull() ?: continue
            if (ln < 0) continue
            val col = m.groupValues[3].toIntOrNull() ?: -1
            out.add(
                SymbolizedStackFrame(
                    functionName = line.trim().take(160),
                    sourceFile = file,
                    lineNumber = ln,
                    column = col,
                )
            )
        }
        return out.ifEmpty { null }
    }
}
