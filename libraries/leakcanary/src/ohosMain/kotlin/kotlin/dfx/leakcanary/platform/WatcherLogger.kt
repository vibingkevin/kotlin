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

package kotlin.dfx.leakcanary.platform

import kotlin.dfx.leakcanary.api.LeakObjectInfo

internal object WatcherLogger {
    private const val LOG_TAG = "LeakCanary"

    /**
     * Per-object debug output (for example the Compose remember registration) is opt-in: a recomposing
     * page would otherwise print one line per dispose and flood the host log.
     */
    var debugEnabled: Boolean = false

    fun log(message: String) {
        println("[$LOG_TAG] $message")
    }

    fun debug(message: String) {
        if (!debugEnabled) {
            return
        }
        println("[$LOG_TAG][debug] $message")
    }

    fun error(message: String) {
        println("[$LOG_TAG][error] $message")
    }

    fun logSymbolized(info: LeakObjectInfo) {
        val leakPoint = info.symbolizedLeakPoint
        if (leakPoint != null) {
            val stack = info.symbolizedWatchStack
            val withLine = stack?.count { it.lineNumber > 0 } ?: 0
            log(
                "symbolized tag=${info.tag} frames=${stack?.size ?: 0} " +
                    "withLine=$withLine leakPoint=$leakPoint"
            )
            stack?.take(8)?.forEachIndexed { index, frame ->
                log("  #$index ${frame.sourceFile}:${frame.lineNumber} ${frame.functionName}")
            }
        } else {
            val pcs = info.watchStackPcs?.joinToString(prefix = "[", postfix = "]") ?: "[]"
            log("symbolize fallback tag=${info.tag} pcs=$pcs")
        }
        info.stableRefId?.let { id ->
            log("stableRefId=0x${id.toULong().toString(16)}")
        }
        info.symbolizedDisposePoint?.let { disposePoint ->
            log("[dispose call site] $disposePoint")
            info.symbolizedDisposeStack?.take(8)?.forEachIndexed { index, frame ->
                log("  dispose#$index ${frame.sourceFile}:${frame.lineNumber} ${frame.functionName}")
            }
        } ?: info.disposeStackPcs?.let { disposePcs ->
            if (disposePcs.isNotEmpty()) {
                log("dispose fallback pcs=${disposePcs.joinToString(prefix = "[", postfix = "]")}")
            }
        }
        info.referenceChain?.let { chain ->
            log("[chain] ${chain.format()}")
        } ?: run {
            log("[chain] not computed (LOCK_BUSY / disabled / no live object); use requestDump + host leak-path")
        }
    }
}

internal const val DUMP_DIR = "/data/storage/el2/base/haps/entry/files/"
internal const val FOLDER_NAME = "leakcanary"
