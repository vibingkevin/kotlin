/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.backend.common.phaser.PhaseEngine
import org.jetbrains.kotlin.backend.konan.NativeSecondStageCompilationConfig
import org.jetbrains.kotlin.backend.konan.driver.phases.FrontendPhaseOutput
import org.jetbrains.kotlin.backend.konan.driver.phases.linkKlibs
import org.jetbrains.kotlin.backend.konan.driver.phases.runFrontend
import org.jetbrains.kotlin.backend.konan.driver.startTopLevel
import org.jetbrains.kotlin.backend.konan.setupFromArguments
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.config.ApiVersion
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersion
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import java.io.File
import java.nio.file.Files

@OptIn(CoreEnvironmentDeprecation::class)
internal object CoverageRegionIrTestCompiler {
    fun tryCompileSourceToIr(source: String, coverCompiledLibrary: Boolean = false): IrModuleFragment? =
            tryCompileResourceFilesToIr(mapOf("main.kt" to source), coverCompiledLibrary)

    fun tryCompileResourceFilesToIr(vararg resourceNames: String): IrModuleFragment? {
        val sources = resourceNames.associate { name -> name to readTestResource(name) }
        return tryCompileResourceFilesToIr(sources)
    }

    fun tryCompileResourceFilesToIr(
            namedSources: Map<String, String>,
            coverCompiledLibrary: Boolean = false,
    ): IrModuleFragment? {
        if (!HostManager().isEnabled(HostManager.host)) return null

        val disposable = Disposer.newDisposable("CoverageRegionIrTestCompiler")
        try {
            val tempDir = Files.createTempDirectory("coverage-region-ir").toFile()
            val sourcePaths = namedSources.map { entry ->
                tempDir.resolve(entry.key).also { it.writeText(entry.value) }.absolutePath
            }
            val outputKlib = tempDir.resolve("out.klib")
            val konanHome = File(findKonanHome())
            // A locally built Native distribution keeps its compiler and klibs under dist/.
            val builtDistribution = konanHome.resolve("dist")
            val nativeDistributionHome = if (builtDistribution.resolve("klib/common/stdlib/default/manifest").isFile) {
                builtDistribution
            } else {
                konanHome
            }
            if (!nativeDistributionHome.resolve("klib/common/stdlib/default/manifest").isFile) return null

            val compileResult = ProcessBuilder(
                nativeDistributionHome.resolve("bin/konanc").absolutePath,
                "-produce", "library",
                "-target", HostManager.host.name,
                "-g",
                "-Xcoverage",
                "-Xmulti-platform",
                "-Xcommon-sources=${sourcePaths.joinToString(",")}",
                "-o", outputKlib.absolutePath,
                *sourcePaths.toTypedArray(),
            ).redirectErrorStream(true).start()
            val compileOutput = compileResult.inputStream.bufferedReader().readText()
            check(compileResult.waitFor() == 0) {
                "Failed to compile coverage test sources to KLIB:\n$compileOutput"
            }

            val arguments = K2NativeCompilerArguments().apply {
                kotlinHome = nativeDistributionHome.absolutePath
                target = HostManager.host.name
                produce = "library"
                libraries = arrayOf(outputKlib.absolutePath)
                if (coverCompiledLibrary) coveredLibraries = arrayOf(outputKlib.absolutePath)
                debug = true
            }

            val configuration = CompilerConfiguration.create(
                messageCollector = MessageCollector.NONE,
            ).apply {
                phaseConfig = PhaseConfig()
                // This test harness invokes the Native PSI frontend directly, which is limited to K1 language versions.
                languageVersionSettings = LanguageVersionSettingsImpl(LanguageVersion.KOTLIN_1_9, ApiVersion.KOTLIN_1_9)
                setupFromArguments(arguments)
            }

            val environment = KotlinCoreEnvironment.createForProduction(
                disposable,
                configuration,
                EnvironmentConfigFiles.NATIVE_CONFIG_FILES,
            )

            val config = NativeSecondStageCompilationConfig(
                environment.project,
                configuration,
            )

            var irModule: IrModuleFragment? = null
            PhaseEngine.startTopLevel(config) { engine ->
                when (val frontend = engine.runFrontend(config, environment)) {
                    is FrontendPhaseOutput.Full -> {
                        val linked = engine.linkKlibs(frontend)
                        val sourceNames = namedSources.keys
                        // Ordinary frontend fixtures explicitly load declarations so syntax
                        // assertions can inspect them. The coverage-library regression must
                        // exercise the production selection strategy without that workaround.
                        if (!coverCompiledLibrary) linked.irLinker.moduleDeserializers.values
                            .forEach { deserializer ->
                                deserializer.getDeserializationStates()
                                    .filter { state -> sourceNames.any { sourceName ->
                                        state.file.fileEntry.name == sourceName || state.file.fileEntry.name.endsWith("/$sourceName")
                                    } }
                                    .forEach { state ->
                                        state.enqueueAllDeclarations()
                                        state.deserializeAllFileReachableTopLevel()
                                    }
                            }
                        fun IrModuleFragment.containsSources() = sourceNames.all { sourceName ->
                            files.any { it.fileEntry.name == sourceName || it.fileEntry.name.endsWith("/$sourceName") }
                        }
                        irModule = linked.irModules.values.firstOrNull { module ->
                            module.containsSources()
                        } ?: linked.irModule.takeIf { module ->
                            module.containsSources()
                        }
                        check(irModule != null) {
                            "Could not find source IR module for $sourceNames. Linked modules: " +
                                    linked.irModules.entries.joinToString { entry ->
                                        "${entry.key}: ${entry.value.files.map { it.fileEntry.name }}"
                                    } +
                                    "; main module: ${linked.irModule.files.map { it.fileEntry.name }}"
                        }
                    }
                    FrontendPhaseOutput.ShouldNotGenerateCode -> {
                        irModule = null
                    }
                }
            }
            return irModule
        } catch (failure: Throwable) {
            throw AssertionError("Failed to compile Kotlin/Native coverage test source to IR", failure)
        } finally {
            Disposer.dispose(disposable)
        }
    }

    fun readTestResource(name: String): String {
        val url = CoverageRegionIrTestCompiler::class.java.getResource("/coverage/$name")
            ?: error("Missing test resource /coverage/$name")
        return File(url.toURI()).readText()
    }
}
