/*
 * Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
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

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.konan.exec.Command
import org.jetbrains.kotlin.backend.konan.driver.NativeBackendPhaseContext
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.HostManager
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

internal data class DebugInfoGCCompress(
        private val context: NativeBackendPhaseContext
) {

    fun getGCCommandLine(inputFile: String, outputFile: String): Command? {
        val dwarfUtilPath = resolveLlvmTool("llvm-dwarfutil")
        if (dwarfUtilPath != null) {
            return Command(dwarfUtilPath.toString()).apply {
                +"--garbage-collection"
                +"--odr-deduplication"
                +"--build-accelerator=DWARF"
                +inputFile
                +outputFile
            }
        }
        context.config.configuration.report(
                CliDiagnostics.KONAN_ARGUMENT_WARNING,
                "llvm-dwarfutil not found at: ${candidateLlvmToolPaths("llvm-dwarfutil").joinToString(" or ")}",
        )
        return null
    }

    fun getCompressCommandLine(inputFile: String): Command? {
        val objCopyPath = resolveLlvmTool("llvm-objcopy")
        if (objCopyPath != null) {
            return Command(objCopyPath.toString()).apply {
                +"--compress-debug-sections"
                +inputFile
            }
        }
        context.config.configuration.report(
                CliDiagnostics.KONAN_ARGUMENT_WARNING,
                "llvm-objcopy not found at: ${candidateLlvmToolPaths("llvm-objcopy").joinToString(" or ")}",
        )
        return null
    }

    private fun resolveLlvmTool(toolBaseName: String): Path? =
            candidateLlvmToolPaths(toolBaseName).firstOrNull { Files.exists(it) }

    private fun candidateLlvmToolPaths(toolBaseName: String): List<Path> {
        val toolchainDir = context.config.platform.configurables.absoluteTargetToolchain
        val llvmHomeDir = context.config.platform.configurables.absoluteLlvmHome
        val toolName = hostLlvmToolFileName(toolBaseName)
        return listOf(
                Paths.get(toolchainDir).resolve("bin").resolve(toolName),
                Paths.get(llvmHomeDir).resolve("bin").resolve(toolName),
        ).map { it.toAbsolutePath() }
    }

    companion object {
        /** Match Clang.kt / konan.properties: Win host tools use a `.exe` suffix. */
        internal fun hostLlvmToolFileName(toolBaseName: String): String =
                if (HostManager.host.family == Family.MINGW) "$toolBaseName.exe" else toolBaseName
    }
}
