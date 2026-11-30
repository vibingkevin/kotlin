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

import kotlin.dfx.leakcanary.api.TryDumpResult
import kotlin.native.runtime.Debugging
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.TryDumpMemoryResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.posix.O_CREAT
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.mkdir
import platform.posix.open

private const val DUMP_FILE_MODE = 0b110100100u // 0644
private const val DUMP_DIR_MODE = 0b111101101u // 0755

internal object KmpAbility {
    @OptIn(NativeRuntimeApi::class)
    fun forceGC() {
        try {
            WatcherLogger.debug("kotlin runtime gc")
            GC.collect()
        } catch (_: Exception) {
            WatcherLogger.error("Exception of force gc")
        }
    }

    /**
     * Non-blocking heap dump (SR007-C4). Never waits on GC/STW lock.
     * Must not be called while holding [ComposeLeakWatcher]'s queueMutex.
     */
    @OptIn(NativeRuntimeApi::class)
    suspend fun tryDump(filePath: String): TryDumpResult = withContext(Dispatchers.Default) {
        try {
            ensureParentDir(filePath)
            val fileFd = open(filePath, O_CREAT or O_WRONLY or O_TRUNC, DUMP_FILE_MODE)
            if (fileFd < 0) {
                WatcherLogger.error("open failed: $filePath")
                return@withContext TryDumpResult.IO_FAILED
            }
            try {
                when (Debugging.tryDumpMemory(fileFd.toLong())) {
                    TryDumpMemoryResult.SUCCESS -> {
                        WatcherLogger.debug("tryDumpMemory success path=$filePath")
                        TryDumpResult.SUCCESS
                    }
                    TryDumpMemoryResult.LOCK_BUSY -> {
                        WatcherLogger.log("tryDumpMemory LOCK_BUSY path=$filePath")
                        TryDumpResult.LOCK_BUSY
                    }
                    TryDumpMemoryResult.FAILED -> {
                        WatcherLogger.error("tryDumpMemory FAILED path=$filePath")
                        TryDumpResult.DUMP_FAILED
                    }
                }
            } finally {
                close(fileFd)
            }
        } catch (e: Exception) {
            WatcherLogger.error("tryDump failed: ${e.message}")
            TryDumpResult.IO_FAILED
        }
    }

    /** Create parent dir if missing; [open] with O_CREAT does not mkdir intermediate paths. */
    private fun ensureParentDir(filePath: String) {
        val slash = filePath.lastIndexOf('/')
        if (slash <= 0) return
        val dirPath = filePath.substring(0, slash)
        mkdir(dirPath, DUMP_DIR_MODE)
        // EEXIST is fine; other errno logged only when open still fails later.
    }

    var runtimeGcHook: kotlin.dfx.leakcanary.api.VoidFunctionCall? = null

    fun triggerGC() {
        runtimeGcHook?.invoke()
        forceGC()
    }
}
