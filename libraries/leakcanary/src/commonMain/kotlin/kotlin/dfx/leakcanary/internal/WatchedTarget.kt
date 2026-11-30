/*
 * Copyright (C) 2026. OHOS KMP DFX LeakCanary.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package kotlin.dfx.leakcanary.internal

import kotlin.dfx.leakcanary.api.KdumpStatus
import kotlin.dfx.leakcanary.api.LeakObjectInfo
import kotlin.dfx.leakcanary.api.ReferenceChainInfo
import kotlin.dfx.leakcanary.api.SymbolizedStackFrame
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

internal class WatchedTarget(
    obj: Any,
    val tag: String,
    val watchTime: Long,
    val watchStackPcs: LongArray,
    val disposeStackPcs: LongArray? = null,
    val stableRefId: Long? = null,
    /**
     * [Throwable.getStackTrace] at watch() time. Same unwind+adjustAddress path as exception
     * stacks. Used for the [leak point] only when Profiling.symbolizeStack yields no frame with line>0
     * (STEP7 maxq FP PCs often all Raw PC while Throwable lines still resolve).
     */
    val registrationTraceLines: Array<String>? = null,
    /** Explicit [leak point] from the caller (demo/test) when both auto symbolize and trace lack line info. */
    val leakPointHint: String? = null,
) {
    @OptIn(ExperimentalNativeApi::class)
    private val weakRef = WeakReference(obj)

    @OptIn(ExperimentalNativeApi::class)
    fun isRetained(): Boolean = weakRef.get() != null

    @OptIn(ExperimentalNativeApi::class)
    fun referentIdentity(): Any? = weakRef.get()

    @OptIn(ExperimentalNativeApi::class)
    fun toLeakInfo(
        kdumpPath: String? = null,
        kdumpStatus: KdumpStatus? = null,
        symbolizedWatchStack: List<SymbolizedStackFrame>? = null,
        symbolizedDisposeStack: List<SymbolizedStackFrame>? = null,
        /** KN dump id (`ObjHeader*`); from [kotlin.native.runtime.Debugging.getObjectAddress]. */
        objectAddress: Long? = null,
        referenceChain: ReferenceChainInfo? = null,
    ): LeakObjectInfo {
        val objInstance = weakRef.get()
        val fromPcs = selectLeakPoint(symbolizedWatchStack)
        val hint = leakPointHint?.takeIf { it.isNotBlank() }
        val leakPoint = when {
            fromPcs != null && fromPcs.lineNumber > 0 -> formatLeakPoint(fromPcs)
            hint != null -> hint
            else -> selectLeakPointFromTraceLines(registrationTraceLines)
                ?: fromPcs?.let { formatLeakPoint(it) }
        }
        val disposePoint = selectLeakPoint(symbolizedDisposeStack)?.let { formatLeakPoint(it) }
        return LeakObjectInfo(
            obj = objInstance,
            tag = tag,
            // Qualified name: LeakWhitelist matches full names and package prefixes, so reporting the
            // simple name made "com.example.Foo" / "com.example." entries match nothing.
            className = objInstance?.let { ref -> ref::class.qualifiedName ?: ref::class.simpleName ?: "Unknown" }
                ?: "Unknown",
            watchTime = watchTime,
            objectHash = objInstance?.hashCode()?.toString(16) ?: "released",
            watchStackPcs = watchStackPcs,
            disposeStackPcs = disposeStackPcs,
            stableRefId = stableRefId,
            objectAddress = objectAddress,
            kdumpPath = kdumpPath,
            kdumpStatus = kdumpStatus,
            symbolizedWatchStack = symbolizedWatchStack,
            symbolizedLeakPoint = leakPoint,
            symbolizedDisposeStack = symbolizedDisposeStack,
            symbolizedDisposePoint = disposePoint,
            referenceChain = referenceChain,
        )
    }

    companion object {
        /** KN GetStackTraceStrings: `(path/File.kt:12)` or `(path/File.kt:12:3)`; path may omit `.kt`. */
        private val sourceLineInTrace = Regex("""\(([^()\n]+):(\d+)(?::(\d+))?\)""")

        internal fun formatLeakPoint(frame: SymbolizedStackFrame): String {
            val file = frame.sourceFile
            val line = frame.lineNumber
            val fn = frame.functionName
            return when {
                file.isNotEmpty() && line > 0 -> "$file:$line $fn"
                file.isNotEmpty() -> "$file $fn"
                line > 0 && (fn.contains(".kt") || fn.contains('/')) -> fn
                else -> "$file:$line $fn"
            }
        }

        /**
         * Prefer business frame with real line (P1c). Skip library / Interop / Raw-PC-only frames.
         */
        internal fun selectLeakPoint(frames: List<SymbolizedStackFrame>?): SymbolizedStackFrame? {
            if (frames.isNullOrEmpty()) return null
            val nonLib = frames.filter { !isNoiseFrame(it) }
            val pool = nonLib.ifEmpty { frames }
            return pool.firstOrNull { it.lineNumber > 0 }
                ?: pool.firstOrNull { hasKotlinSourceHint(it) }
                ?: pool.firstOrNull { !isRawPcOnly(it) }
                ?: pool.first()
        }

        /**
         * Pick first non-library source:line from [Throwable.getStackTrace] lines.
         */
        internal fun selectLeakPointFromTraceLines(lines: Array<String>?): String? {
            if (lines.isNullOrEmpty()) return null
            var fallback: String? = null
            for (line in lines) {
                if (lineContainsLeakCanary(line)) continue
                if (line.contains("NativeStableRef") || line.contains("kotlinx.cinterop")) continue
                val m = sourceLineInTrace.find(line) ?: continue
                val rawFile = m.groupValues[1]
                if (rawFile.contains("<unknown>")) continue
                val file = rawFile.substringAfterLast('/').substringAfterLast('\\')
                val ln = m.groupValues[2].toIntOrNull() ?: continue
                if (ln <= 0) continue
                if (fileContainsLeakCanary(file) || file == "Throwable.kt") continue
                val point = "$file:$ln"
                // Prefer real .kt frames; keep first non-.kt only as last resort.
                if (rawFile.contains(".kt") || file.contains(".kt")) return point
                if (fallback == null) fallback = point
            }
            return fallback
        }

        private fun lineContainsLeakCanary(line: String): Boolean =
            line.contains("kotlin/dfx/leakcanary") ||
                line.contains("kotlin.dfx.leakcanary") ||
                line.contains("/libraries/leakcanary/")

        private fun fileContainsLeakCanary(file: String): Boolean =
            file.contains("leakcanary", ignoreCase = true) ||
                file.startsWith("ComposeLeakWatch") ||
                file.startsWith("WatchedTarget") ||
                file.startsWith("StackSymbolizer")

        private fun hasKotlinSourceHint(frame: SymbolizedStackFrame): Boolean {
            val file = frame.sourceFile
            val fn = frame.functionName
            return file.contains(".kt") || fn.contains(".kt") || file.contains('/')
        }

        private fun isRawPcOnly(frame: SymbolizedStackFrame): Boolean {
            if (frame.lineNumber > 0) return false
            if (frame.sourceFile.isNotEmpty()) return false
            val fn = frame.functionName
            return fn.startsWith("0x") || fn.startsWith("0X")
        }

        private fun isNoiseFrame(frame: SymbolizedStackFrame): Boolean {
            if (isLeakCanaryLibraryFrame(frame)) return true
            val file = frame.sourceFile
            val fn = frame.functionName
            return file.contains("kotlinx/cinterop") ||
                file.contains("kotlinx.cinterop") ||
                file.contains("NativeStableRef.kt") ||
                fn.contains("kotlinx.cinterop") ||
                fn.contains("NativeStableRef")
        }

        private fun isLeakCanaryLibraryFrame(frame: SymbolizedStackFrame): Boolean {
            val file = frame.sourceFile
            val fn = frame.functionName
            return file.contains("kotlin/dfx/leakcanary") ||
                file.contains("kotlin.dfx.leakcanary") ||
                file.contains("/libraries/leakcanary/") ||
                fn.contains("kotlin.dfx.leakcanary")
        }
    }
}
