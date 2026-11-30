/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import org.jetbrains.kotlin.abi.tools.AbiTools
import java.io.File

internal class OhosToolchainAbiDumper(
    private val config: OhosAbiGuardConfig,
    private val abiTools: AbiTools = AbiTools.getInstance(),
) {
    data class Result(
        val dumpOk: Int,
        val dumpSkipped: Int,
        val platformOk: Int,
    )

    fun dump(outputDir: File = config.currentDir): Result {
        if (!config.klibRoot.isDirectory) {
            configError("klibRoot does not exist: ${config.klibRoot.absolutePath}")
        }
        if (!config.stdlibKlib.exists()) {
            configError("stdlib klib not found: ${config.stdlibKlib.absolutePath}")
        }

        val platformLibs = if (config.platformLibsMode == PlatformLibsMode.SKIP) emptyMap() else {
            config.targets.associateWith { target ->
                val platformRoot = config.platformDir(target.konanName)
                if (!platformRoot.isDirectory) {
                    configError("Platform library directory not found: ${platformRoot.absolutePath}")
                }
                selectPlatformLibs(platformRoot).also { libs ->
                    if (libs.isEmpty()) configError("No platform libraries found: ${platformRoot.absolutePath}")
                }
            }
        }

        outputDir.deleteRecursively()
        outputDir.mkdirs()

        var dumpOk = 0
        var platformOk = 0

        val stdlibDump = abiTools.extractKlibAbi(config.stdlibKlib)
        for (target in config.targets) {
            if (target.klibTarget !in stdlibDump.targets) {
                configError(
                    "stdlib dump does not contain ${target.klibTarget}. " +
                        "Available: ${stdlibDump.targets.sortedBy { it.toString() }}"
                )
            }
            val perTarget = stdlibDump.copy()
            perTarget.retain(listOf(target.klibTarget))
            val out = outputDir.resolve(target.dumpDirName).resolve(STDLIB_ARTIFACT + KLIB_DUMP_SUFFIX)
            out.parentFile.mkdirs()
            perTarget.print(out)
            dumpOk++
        }

        for (entry in platformLibs) {
            val target = entry.key
            for (lib in entry.value) {
                val out = outputDir.resolve(target.dumpDirName).resolve(lib.name + KLIB_DUMP_SUFFIX)
                dumpPlatformAbi(lib, out, target)
                platformOk++
            }
        }

        outputDir.resolve("dump-manifest.txt").writeText(buildString {
            appendLine("klibRoot=${config.klibRoot.absolutePath}")
            appendLine("dumpOk=$dumpOk")
            appendLine("dumpSkipped=0")
            appendLine("platformOk=$platformOk")
            appendLine("platformLibsMode=${config.platformLibsMode}")
        })
        return Result(dumpOk = dumpOk, dumpSkipped = 0, platformOk = platformOk)
    }

    private fun selectPlatformLibs(platformRoot: File): List<File> {
        val all = platformRoot.listFiles()
            ?.filter { it.isDirectory || it.extension == "klib" }
            ?.sortedBy { it.name }
            .orEmpty()
        return when (config.platformLibsMode) {
            PlatformLibsMode.ALL -> all
            PlatformLibsMode.SAMPLE -> {
                val preferred = listOf(
                    "org.jetbrains.kotlin.native.platform.posix",
                    "org.jetbrains.kotlin.native.platform.zlib",
                    "org.jetbrains.kotlin.native.platform.ohos",
                )
                val picked = preferred.mapNotNull { name -> all.find { it.name == name } }.toMutableList()
                for (lib in all) {
                    if (picked.size >= 5) break
                    if (lib !in picked) picked += lib
                }
                picked
            }
            PlatformLibsMode.SKIP -> emptyList()
        }
    }

    private fun dumpPlatformAbi(klibRoot: File, out: File, target: OhosTargetSpec) {
        out.parentFile.mkdirs()
        val dump = abiTools.extractKlibAbi(klibRoot, target.klibTarget)
        dump.print(out)
    }
}
