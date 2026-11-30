/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.konan.driver.BasicNativeBackendPhaseContext
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DebugInfoGCCompressTest {

    @Test
    fun `getGCCommandLine - returns llvm-dwarfutil command when tool exists in target toolchain`(@TempDir tempDir: Path) {
        val toolchainDir = tempDir.resolve("toolchain")
        val llvmHomeDir = tempDir.resolve("llvm")
        createExecutable(toolchainDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-dwarfutil")}"))

        val context = createPhaseContext(
            toolchainDir = toolchainDir.toString(),
            llvmHomeDir = llvmHomeDir.toString(),
        )
        val command = DebugInfoGCCompress(context).getGCCommandLine("input.so", "output.so")

        assertEquals(
            listOf(
                toolchainDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-dwarfutil")}").toAbsolutePath().toString(),
                "--garbage-collection",
                "--odr-deduplication",
                "--build-accelerator=DWARF",
                "input.so",
                "output.so",
            ),
            command?.argsWithExecutable,
        )
    }

    @Test
    fun `getGCCommandLine - falls back to llvm home when tool is missing in target toolchain`(@TempDir tempDir: Path) {
        val toolchainDir = tempDir.resolve("toolchain")
        val llvmHomeDir = tempDir.resolve("llvm")
        createExecutable(llvmHomeDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-dwarfutil")}"))

        val context = createPhaseContext(
            toolchainDir = toolchainDir.toString(),
            llvmHomeDir = llvmHomeDir.toString(),
        )
        val command = DebugInfoGCCompress(context).getGCCommandLine("input.so", "output.so")

        assertEquals(
            llvmHomeDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-dwarfutil")}").toAbsolutePath().toString(),
            command?.argsWithExecutable?.first(),
        )
    }

    @Test
    fun `getCompressCommandLine - returns llvm-objcopy command when tool exists`(@TempDir tempDir: Path) {
        val toolchainDir = tempDir.resolve("toolchain")
        val llvmHomeDir = tempDir.resolve("llvm")
        createExecutable(toolchainDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-objcopy")}"))

        val context = createPhaseContext(
            toolchainDir = toolchainDir.toString(),
            llvmHomeDir = llvmHomeDir.toString(),
        )
        val command = DebugInfoGCCompress(context).getCompressCommandLine("input.so")

        assertEquals(
            listOf(
                toolchainDir.resolve("bin/${DebugInfoGCCompress.hostLlvmToolFileName("llvm-objcopy")}").toAbsolutePath().toString(),
                "--compress-debug-sections",
                "input.so",
            ),
            command?.argsWithExecutable,
        )
    }

    @Test
    fun `getGCCommandLine - returns null when llvm-dwarfutil is missing`(@TempDir tempDir: Path) {
        val context = createPhaseContext(
            toolchainDir = tempDir.resolve("toolchain").toString(),
            llvmHomeDir = tempDir.resolve("llvm").toString(),
        )

        assertNull(DebugInfoGCCompress(context).getGCCommandLine("input.so", "output.so"))
    }

    @Test
    fun `splitBCfile - defaults to 1 for ohos arm64 when not configured`() {
        val context = createPhaseContext(
            toolchainDir = "/missing/toolchain",
            llvmHomeDir = "/missing/llvm",
        )
        assertEquals(1u, context.config.splitBCfile)
    }

    @Test
    fun `splitBCfile - stays 1 for non-ohos arm64 targets`() {
        val context = createPhaseContext(
            toolchainDir = "/missing/toolchain",
            llvmHomeDir = "/missing/llvm",
            target = KonanTarget.LINUX_X64.name,
        )
        assertEquals(1u, context.config.splitBCfile)
    }

    private fun createPhaseContext(
        toolchainDir: String,
        llvmHomeDir: String,
        target: String = KonanTarget.OHOS_ARM64.name,
    ): BasicNativeBackendPhaseContext {
        val host = HostManager.host.name
        val arguments = K2NativeCompilerArguments().apply {
            kotlinHome = findKonanHome()
            this.target = target
            produce = "library"
            nostdlib = true
            nodefaultlibs = true
            overrideKonanProperties = arrayOf(
                // OHOS resolves llvmHome/targetToolchain via host-target keys first.
                "targetToolchain.$host-$target=$toolchainDir",
                "llvmHome.$host-$target=$llvmHomeDir",
                "llvmHome.$host=$llvmHomeDir",
            )
        }
        val configuration = CompilerConfiguration.create(
            messageCollector = MessageCollector.NONE,
        ).apply {
            phaseConfig = PhaseConfig()
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
            setupFromArguments(arguments)
        }
        return BasicNativeBackendPhaseContext(
            NativeSecondStageCompilationConfig(
                MockProject(null, Disposer.newDisposable()),
                configuration,
            ),
        )
    }

    private fun createExecutable(path: Path) {
        path.parent.toFile().mkdirs()
        val file = path.toFile()
        file.writeText("#!/bin/sh\nexit 0\n")
        file.setExecutable(true)
    }
}
