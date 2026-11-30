/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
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

package org.jetbrains.kotlin.native.executors

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * Resolves the connected OHOS device's SDK API level via
 * `hdc [-t deviceId] shell param get const.ohos.apiversion`.
 *
 * Results are cached per [deviceId] for the lifetime of the JVM process.
 * A failed hdc invocation or unparseable output fails hard (no silent fallback).
 */
class OhosDeviceApiLevel(
    private val hostExecutor: Executor = HostExecutor(),
    private val hdcAbsolutePath: String = findHdcOnPath(),
    private val deviceId: String? = null,
) {
    fun query(): Int {
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val args = buildList {
            if (deviceId != null) {
                add("-t")
                add(deviceId)
            }
            add("shell")
            add("param")
            add("get")
            add(API_VERSION_PARAM)
        }
        val response = hostExecutor.execute(
            ExecuteRequest(
                executableAbsolutePath = hdcAbsolutePath,
                args = args.toMutableList(),
                stdout = stdout,
                stderr = stderr,
                timeout = HDC_TIMEOUT,
            )
        )
        val output = (String(stdout.toByteArray(), Charsets.UTF_8) + String(stderr.toByteArray(), Charsets.UTF_8)).trim()
        if (response.exitCode != 0) {
            error(
                "Failed to read OHOS API level via hdc" +
                    (deviceId?.let { " -t $it" } ?: "") +
                    " shell param get $API_VERSION_PARAM" +
                    ": exit=${response.exitCode}, output='$output'"
            )
        }
        // hdc may append a trailing space / newline; take the first integer token.
        val token = output.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?: error("Empty output when reading OHOS API level via hdc (deviceId=$deviceId)")
        return token.toIntOrNull()
            ?: error("Unparseable OHOS API level from hdc output: '$output' (deviceId=$deviceId)")
    }

    companion object {
        private const val API_VERSION_PARAM = "const.ohos.apiversion"
        private val HDC_TIMEOUT = 30.seconds

        private val cache = ConcurrentHashMap<String, Int>()

        /**
         * Process-wide cached resolve. [deviceId] `null` means "default hdc device"
         * (same semantics as [OhosExecutor] without `-t`).
         */
        fun resolve(deviceId: String? = null): Int =
            cache.computeIfAbsent(deviceId.orEmpty()) {
                OhosDeviceApiLevel(deviceId = deviceId).query()
            }

        /** Test hook: drop cached values. */
        fun clearCache() {
            cache.clear()
        }

        /** First executable named `hdc` on PATH, as an absolute path. */
        fun findHdcOnPath(): String {
            for (dir in (System.getenv("PATH") ?: "").split(File.pathSeparatorChar)) {
                if (dir.isEmpty()) continue
                val candidate = File(dir, "hdc")
                try {
                    if (candidate.isFile && candidate.canExecute()) return candidate.absolutePath
                } catch (_: SecurityException) {
                    // Skip PATH entries the SecurityManager does not allow reading.
                }
            }
            error("hdc not found on PATH")
        }
    }
}
