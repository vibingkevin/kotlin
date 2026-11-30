/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0.
 */

package org.jetbrains.kotlin.backend.konan.cexport

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.konan.NativeSecondStageCompilationConfig
import org.jetbrains.kotlin.backend.konan.setupFromArguments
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * Regression test: the C export adapter (api.cpp) must be compiled with the same x28 reservation
 * as Kotlin code (`+reserve-x28`) and the runtime (`-ffixed-x28`), otherwise clang can allocate x28
 * inside `ScopedFastPathGuard` / `*_impl` bridges.
 */
class CAdapterCompileTest {

    @Test
    fun `ohos arm64 - C adapter is compiled with -ffixed-x28`(@TempDir tempDir: Path) {
        val config = createConfig(KonanTarget.OHOS_ARM64, tempDir)
        val features = config.platform.configurables.targetCpuFeatures
        assertTrue(features.orEmpty().split(',').contains("+reserve-x28"),
                "OHOS arm64 Kotlin code is expected to reserve x28, got targetCpuFeatures=$features")

        val command = cAdapterClangCommand(config.clang, CPP, BC, features)

        assertTrue("-ffixed-x28" in command, "C adapter must reserve x28 like Kotlin code and runtime: $command")
        assertTrue(command.indexOf("-ffixed-x28") < command.indexOf(CPP.absoluteFile.normalize().path),
                "-ffixed-x28 must be passed to the compilation of the adapter source: $command")
    }

    @Test
    fun `targets that do not reserve x28 - C adapter command is unchanged`(@TempDir tempDir: Path) {
        val config = createConfig(KonanTarget.OHOS_X64, tempDir)
        val command = cAdapterClangCommand(config.clang, CPP, BC, config.platform.configurables.targetCpuFeatures)

        assertFalse(command.any { it.startsWith("-ffixed-") }, "unexpected fixed register flag: $command")
        assertEquals(
                listOf("-std=c++17", CPP.absoluteFile.normalize().path, "-emit-llvm", "-c", "-o", BC.absoluteFile.normalize().path),
                command.takeLast(6),
        )
    }

    @Test
    fun `cAdapterFixedRegisterArgs - follows +reserve-x28 in target features`() {
        assertEquals(emptyList<String>(), cAdapterFixedRegisterArgs(null))
        assertEquals(emptyList<String>(), cAdapterFixedRegisterArgs(""))
        assertEquals(emptyList<String>(), cAdapterFixedRegisterArgs("+aes,+neon"))
        assertEquals(emptyList<String>(), cAdapterFixedRegisterArgs("+aes,-reserve-x28"))
        assertEquals(listOf("-ffixed-x28"), cAdapterFixedRegisterArgs("+reserve-x28"))
        assertEquals(listOf("-ffixed-x28"), cAdapterFixedRegisterArgs("+aes,+fp,+neon,+sha2,+asimd,+reserve-x28"))
        assertEquals(listOf("-ffixed-x28"), cAdapterFixedRegisterArgs("+aes, +reserve-x28 ,+neon"))
    }

    private fun createConfig(target: KonanTarget, tempDir: Path): NativeSecondStageCompilationConfig {
        val host = HostManager.host.name
        val arguments = K2NativeCompilerArguments().apply {
            kotlinHome = findKonanHome()
            this.target = target.name
            produce = "library"
            nostdlib = true
            nodefaultlibs = true
            // Point toolchain dependencies to a temporary directory: only the command line is checked.
            overrideKonanProperties = arrayOf(
                    "targetToolchain.$host-${target.name}=${tempDir.resolve("toolchain")}",
                    "llvmHome.$host-${target.name}=${tempDir.resolve("llvm")}",
                    "llvmHome.$host=${tempDir.resolve("llvm")}",
                    "targetSysRoot.${target.name}=${tempDir.resolve("sysroot")}",
            )
        }
        val configuration = CompilerConfiguration.create(
                messageCollector = MessageCollector.NONE,
        ).apply {
            phaseConfig = PhaseConfig()
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
            setupFromArguments(arguments)
        }
        return NativeSecondStageCompilationConfig(MockProject(null, Disposer.newDisposable()), configuration)
    }

    private companion object {
        val CPP = File("api.cpp")
        val BC = File("api.bc")
    }
}
