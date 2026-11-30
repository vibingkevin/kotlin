/*
 * Copyright 2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.nativeBinaryOptions.LlvmBinaryOptimizationLevel
import org.jetbrains.kotlin.config.nativeBinaryOptions.SanitizerKind
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThinLtoOptInTest {
    private val pluginName = when {
        HostManager.hostIsMingw -> "KotlinThinLTO.dll"
        HostManager.hostIsMac -> "libKotlinThinLTO.dylib"
        else -> "libKotlinThinLTO.so"
    }

    @Test
    fun `ThinLTO requires explicit opt-in`() {
        val disposable = Disposer.newDisposable()
        try {
            for (requested in listOf(null, false, true)) {
                val arguments = K2NativeCompilerArguments().apply {
                    kotlinHome = findKonanHome()
                    target = KonanTarget.OHOS_ARM64.name
                    produce = "dynamic"
                    optimization = true
                    nostdlib = true
                    nodefaultlibs = true
                }
                val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                    phaseConfig = PhaseConfig()
                    languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                    setupFromArguments(arguments)
                    if (requested != null) put(BinaryOptions.enableThinLTO, requested)
                }
                val config = NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
                assertEquals(requested == true, config.enableThinLTO, "request=$requested")
                assertEquals(emptyList<String>(), config.thinLtoLinkerOptions().filter { it.startsWith("--thinlto-cache-dir=") })
                for (cacheDir in listOf("", " ", "/tmp/cache with spaces")) {
                    configuration.put(BinaryOptions.thinLTOCacheDir, cacheDir)
                    assertEquals(
                            if (cacheDir.isBlank()) emptyList() else listOf("--thinlto-cache-dir=$cacheDir"),
                            config.thinLtoLinkerOptions().filter { it.startsWith("--thinlto-cache-dir=") },
                    )
                }
            }
        } finally {
            Disposer.dispose(disposable)
        }
    }

    private fun withConfig(
            arguments: K2NativeCompilerArguments.() -> Unit = {},
            configure: CompilerConfiguration.() -> Unit = {},
            check: (NativeSecondStageCompilationConfig) -> Unit,
    ) {
        val disposable = Disposer.newDisposable()
        try {
            val args = K2NativeCompilerArguments().apply {
                kotlinHome = findKonanHome()
                target = KonanTarget.OHOS_ARM64.name
                produce = "dynamic"
                optimization = true
                nostdlib = true
                nodefaultlibs = true
                arguments()
            }
            val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                phaseConfig = PhaseConfig()
                languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                setupFromArguments(args)
                put(BinaryOptions.enableThinLTO, true)
                configure()
            }
            check(NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration))
        } finally {
            Disposer.dispose(disposable)
        }
    }

    @Test
    fun `only macOS Arm64 and Linux x64 support distributed ThinLTO`() {
        for (host in listOf(KonanTarget.MACOS_ARM64, KonanTarget.LINUX_X64)) {
            assertEquals(true, supportsDistributedThinLto(host), host.name)
        }
        for (host in listOf(KonanTarget.MINGW_X64, KonanTarget.MACOS_X64, KonanTarget.LINUX_ARM64)) {
            assertEquals(false, supportsDistributedThinLto(host), host.name)
        }
    }

    @Test
    fun `eligible final outputs enable ThinLTO`() {
        for (konanTarget in listOf(KonanTarget.OHOS_ARM64, KonanTarget.OHOS_X64)) {
            for (output in listOf("program", "dynamic")) {
                withConfig(arguments = {
                    target = konanTarget.name
                    produce = output
                }) { assertEquals(true, it.enableThinLTO, "${konanTarget.name}: $output") }
            }
        }
    }

    @Test
    fun `optimized builds with debug information enable ThinLTO`() {
        for (konanTarget in listOf(KonanTarget.OHOS_ARM64, KonanTarget.OHOS_X64)) {
            withConfig(arguments = {
                target = konanTarget.name
                debug = true
            }) { assertEquals(true, it.enableThinLTO, konanTarget.name) }
        }
    }

    @Test
    fun `unsupported compilation modes fall back to Full LTO`() {
        val cases: List<Pair<String, K2NativeCompilerArguments.() -> Unit>> = listOf(
                "target" to { target = if (HostManager.hostIsMingw) KonanTarget.MINGW_X64.name else KonanTarget.LINUX_X64.name },
                "unoptimized" to { optimization = false },
                "static" to { produce = "static" },
                "bitcode" to { produce = "bitcode" },
                "module pipeline" to { llvmModulePasses = "default<O3>" },
        )
        for (case in cases) {
            withConfig(arguments = case.second) { assertEquals(false, it.enableThinLTO, case.first) }
        }
    }

    @Test
    fun `incompatible binary options fall back to Full LTO`() {
        val cases: List<Pair<String, CompilerConfiguration.() -> Unit>> = listOf(
                "incremental" to { put(CommonConfigurationKeys.INCREMENTAL_COMPILATION, true) },
                "clang override" to { put(NativeConfigurationKeys.OVERRIDE_CLANG_OPTIONS, listOf("-O1")) },
                "sanitizer" to { put(BinaryOptions.sanitizer, SanitizerKind.ADDRESS) },
                "external checks" to { put(BinaryOptions.checkStateAtExternalCalls, true) },
                "LTO pipeline" to { put(NativeConfigurationKeys.LLVM_LTO_PASSES, "default<O3>") },
        )
        for (case in cases) {
            withConfig(configure = case.second) { assertEquals(false, it.enableThinLTO, case.first) }
        }
    }

    @Test
    fun `size optimized builds use size pipelines in every ThinLTO phase`() {
        val cases: List<Triple<String, CompilerConfiguration.() -> Unit, String>> = listOf(
                Triple("default", {}, "O3"),
                Triple("smallBinary", { put(BinaryOptions.smallBinary, true) }, "Oz"),
                Triple("Os", { put(BinaryOptions.llvmOptimizationLevel, LlvmBinaryOptimizationLevel.Os) }, "Os"),
                // Like Full LTO, an explicit Os wins over smallBinary.
                Triple("Os and smallBinary", {
                    put(BinaryOptions.smallBinary, true)
                    put(BinaryOptions.llvmOptimizationLevel, LlvmBinaryOptimizationLevel.Os)
                }, "Os"),
        )
        for ([name, configure, flag] in cases) {
            withConfig(configure = configure) {
                assertEquals(true, it.enableThinLTO, name)
                assertEquals(flag, it.thinLtoOptimizationFlag, name)
                val options = it.thinLtoLinkerOptions()
                val pipeline = "--lto-newpm-passes=thinlto<$flag>"
                assertEquals(flag != "O3", pipeline in options, name)
                assertEquals(0, options.count { option -> option.startsWith("--lto-newpm-passes=") && option != pipeline }, name)
            }
        }
    }

    @Test
    fun `backend job count defaults and explicit values reach linker`() {
        for (case in listOf(null to 8, 0u to 8, 1u to 1, 16u to 16)) {
            val requested = case.first
            val expected = case.second
            withConfig(configure = { requested?.let { put(BinaryOptions.thinLtoJobs, it) } }) {
                assertEquals(expected, it.thinLtoJobs)
                assertEquals(listOf("--thinlto-jobs=$expected"),
                        it.thinLtoLinkerOptions().filter { option -> option.startsWith("--thinlto-jobs=") })
            }
        }
    }

    @Test
    fun `explicit split count sets ThinLTO partitions on every OHOS target`() {
        for (targetName in listOf(KonanTarget.OHOS_ARM64.name, KonanTarget.OHOS_X64.name)) {
            withConfig(arguments = { target = targetName }, configure = {
                put(BinaryOptions.thinLtoJobs, 2u)
                put(BinaryOptions.splitBCfile, 4u)
            }) {
                assertEquals(4, it.thinLtoPartitions, targetName)
                assertEquals(2, it.thinLtoJobs, targetName)
            }
        }
    }

    @Test
    fun `ThinLTO partitions default to the job count on every OHOS target`() {
        for (targetName in listOf(KonanTarget.OHOS_ARM64.name, KonanTarget.OHOS_X64.name)) {
            withConfig(arguments = { target = targetName }, configure = { put(BinaryOptions.thinLtoJobs, 3u) }) {
                assertEquals(3, it.thinLtoPartitions, targetName)
            }
        }
    }

    @Test
    fun `plugin and linker options use the compiler distribution`() {
        withConfig {
            val toolDirectory = java.io.File(it.distribution.konanHome, "tools")
            assertEquals(toolDirectory.resolve("konan-lto").path, it.thinLtoWorkerPath)
            assertEquals(toolDirectory.resolve(pluginName).path, it.thinLtoPluginPath)
            assertEquals(toolDirectory.resolve("konan-thin-lld.exe").path, it.windowsThinLtoLinkerPath)
            val options = it.thinLtoLinkerOptions()
            assertEquals(1, options.count { option -> option == "--load-pass-plugin=${it.thinLtoPluginPath}" })
            assertEquals(HostManager.hostIsMingw, "--rsp-quoting=windows" in options)
            assertEquals(true, "--lto-O3" in options)
            assertEquals(true, "--lto-CGO3" in options)
        }
    }

    @Test
    fun `distributor requires an eligible compilation and a nonblank command`() {
        val command = "/tmp/thinlto-distributor"
        withConfig(configure = { put(BinaryOptions.thinLtoDistributor, command) }) {
            assertEquals(command.takeIf { supportsDistributedThinLto(HostManager.host) }, it.thinLtoDistributor)
        }
        withConfig(configure = { put(BinaryOptions.thinLtoDistributor, " ") }) {
            assertEquals(null, it.thinLtoDistributor)
        }
        withConfig(configure = {
            put(BinaryOptions.enableThinLTO, false)
            put(BinaryOptions.thinLtoDistributor, command)
        }) {
            assertEquals(null, it.thinLtoDistributor)
        }
    }

    @Test
    fun `stackmap-only LLVM flags are filtered when stackmaps are disabled`() {
        for (enabled in listOf(false, true)) {
            withConfig(configure = { put(BinaryOptions.enableStackmap, enabled) }) {
                assertEquals(enabled, it.enableStackmap)
                val options = it.thinLtoLinkerOptions()
                assertEquals(enabled, "--mllvm=-enable-compressed-bitmap-stackmap=true" in options)
                assertEquals(enabled, "--mllvm=-enable-kotlin-stub-generator=true" in options)
                assertEquals(true, options.any { option -> option.startsWith("--mllvm=-mattr=") })
            }
        }
    }
}
