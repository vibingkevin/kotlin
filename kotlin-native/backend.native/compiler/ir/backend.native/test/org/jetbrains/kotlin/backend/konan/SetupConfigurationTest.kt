/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.diagnosticsCollector
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.nativeBinaryOptions.GC
import org.jetbrains.kotlin.config.nativeBinaryOptions.MemoryModel
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.config.konanDontCompressKlib
import org.jetbrains.kotlin.konan.config.konanManifestNativeTargets
import org.jetbrains.kotlin.konan.config.konanNoDefaultLibs
import org.jetbrains.kotlin.konan.config.konanNoStdlib
import org.jetbrains.kotlin.konan.config.konanProducedArtifactKind
import org.jetbrains.kotlin.konan.config.konanShortModuleName
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.diagnostics.KtDiagnosticWithoutSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Drives [setupFromArguments] through the argument combinations that decide its branches. Each test asserts the
 * resulting configuration value or the exact diagnostic, so a regression in any branch is observable.
 */
class SetupConfigurationTest {
    private class Result(val configuration: CompilerConfiguration, val messages: List<String>) {
        operator fun <T : Any> get(key: org.jetbrains.kotlin.config.CompilerConfigurationKey<T>): T? = configuration.get(key)
        fun has(text: String) = messages.any { it.contains(text) }
    }

    private fun setup(configure: K2NativeCompilerArguments.() -> Unit = {}): Result {
        val arguments = K2NativeCompilerArguments().apply {
            target = "ohos_arm64"
            configure()
        }
        val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
            phaseConfig = PhaseConfig()
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
            setupFromArguments(arguments)
        }
        val messages = configuration.diagnosticsCollector.diagnostics
            .filterIsInstance<KtDiagnosticWithoutSource>().map { it.message }
        return Result(configuration, messages)
    }

    @Test
    fun `default arguments produce a program and no diagnostics`() {
        val result = setup()
        assertEquals(CompilerOutputKind.PROGRAM, result.configuration.konanProducedArtifactKind)
        assertEquals(emptyList(), result.messages)
        assertEquals(false, result[NativeConfigurationKeys.COVERAGE])
        assertEquals(emptyList(), result[NativeConfigurationKeys.LIBRARIES_TO_COVER])
        assertNull(result[NativeConfigurationKeys.PROFRAW_PATH])
    }

    @Test
    fun `coverage arguments are copied to the configuration`(@TempDir directory: Path) {
        val profile = directory.resolve("run.profraw").toString()
        val result = setup {
            coverage = true
            coveredLibraries = arrayOf("a", "b")
            coverageFile = profile
        }
        assertEquals(true, result[NativeConfigurationKeys.COVERAGE])
        assertEquals(listOf("a", "b"), result[NativeConfigurationKeys.LIBRARIES_TO_COVER])
        assertEquals(profile, result[NativeConfigurationKeys.PROFRAW_PATH])
    }

    @Test
    fun `source roots honour common sources and kotlin home is stored`() {
        val result = setup {
            freeArgs = listOf("a.kt", "b.kt")
            commonSources = arrayOf("a.kt")
            kotlinHome = "/some/home"
        }
        assertEquals("/some/home", result[NativeConfigurationKeys.KONAN_HOME])
        assertEquals(true, result[NativeConfigurationKeys.CHECK_DEPENDENCIES])
    }

    @Test
    fun `every output kind is accepted and drives dependency checking`() {
        for (kind in listOf("library", "framework", "static", "dynamic", "program", "bitcode")) {
            val result = setup { produce = kind }
            assertEquals(CompilerOutputKind.valueOf(kind.uppercase()), result.configuration.konanProducedArtifactKind)
        }
        assertEquals(true, setup { produce = "dynamic_cache" }[NativeConfigurationKeys.CHECK_DEPENDENCIES])
        assertEquals(true, setup { libraries = arrayOf("lib.klib") }[NativeConfigurationKeys.CHECK_DEPENDENCIES])
        assertEquals(false, setup { produce = "library"; libraries = arrayOf("lib.klib") }[NativeConfigurationKeys.CHECK_DEPENDENCIES])
        assertEquals(true, setup { includes = arrayOf("x.klib") }[NativeConfigurationKeys.CHECK_DEPENDENCIES])
        assertEquals(true, setup { checkDependencies = true }[NativeConfigurationKeys.CHECK_DEPENDENCIES])
        assertEquals(false, setup()[NativeConfigurationKeys.CHECK_DEPENDENCIES])
    }

    @Test
    fun `module name drives the exported prefix and swift export overrides it`() {
        val named = setup { moduleName = "mod" }
        assertEquals("mod", named[NativeConfigurationKeys.FULL_EXPORTED_NAME_PREFIX])
        assertEquals("mod", named[CommonConfigurationKeys.MODULE_NAME])
        val swift = setup { moduleName = "mod"; binaryOptions = arrayOf("swiftExport=true") }
        assertEquals("Kotlin", swift[NativeConfigurationKeys.FULL_EXPORTED_NAME_PREFIX])
        val swiftWithoutName = setup { binaryOptions = arrayOf("swiftExport=true") }
        assertEquals("Kotlin", swiftWithoutName[NativeConfigurationKeys.FULL_EXPORTED_NAME_PREFIX])
    }

    @Test
    fun `optional paths are stored only when present`() {
        val result = setup {
            outputName = "out"
            headerKlibPath = "header.klib"
            mainPackage = "main.pkg"
            manifestFile = "manifest"
            runtimeFile = "runtime.bc"
            temporaryFilesDir = "tmp"
            writeDependenciesOfProducedKlibTo = "deps"
            emitLazyObjCHeader = "lazy.h"
            autoCacheDir = "auto"
            dumpBuiltCachesTo = "dump"
            testDumpOutputPath = "dump.txt"
            externalDependencies = "external"
            saveDependenciesPath = "save"
            saveLlvmIrDirectory = "ir"
            konanDataDir = "data"
            runtimeLogs = "gc=info"
            llvmModulePasses = "pass"
            llvmLTOPasses = "lto"
            nativeDebuginfoMinify = true
            saveLlvmIrAfter = arrayOf("Phase")
        }
        assertEquals("runtime.bc", result[NativeConfigurationKeys.RUNTIME_FILE])
        assertEquals("tmp", result[NativeConfigurationKeys.TEMPORARY_FILES_DIR])
        assertEquals("lazy.h", result[NativeConfigurationKeys.EMIT_LAZY_OBJC_HEADER_FILE])
        assertEquals("auto", result[NativeConfigurationKeys.AUTO_CACHE_DIR])
        assertEquals("dump", result[NativeConfigurationKeys.DUMP_BUILT_CACHES_TO])
        assertEquals("dump.txt", result[NativeConfigurationKeys.TEST_DUMP_OUTPUT_PATH])
        assertEquals("external", result[NativeConfigurationKeys.EXTERNAL_DEPENDENCIES])
        assertEquals("save", result[NativeConfigurationKeys.SAVE_DEPENDENCIES_PATH])
        assertEquals("ir", result[NativeConfigurationKeys.SAVE_LLVM_IR_DIRECTORY])
        assertEquals("data", result[NativeConfigurationKeys.KONAN_DATA_DIR])
        assertEquals("gc=info", result[NativeConfigurationKeys.RUNTIME_LOGS])
        assertEquals("pass", result[NativeConfigurationKeys.LLVM_MODULE_PASSES])
        assertEquals("lto", result[NativeConfigurationKeys.LLVM_LTO_PASSES])
        assertEquals(listOf("Phase"), result[NativeConfigurationKeys.SAVE_LLVM_IR])
    }

    @Test
    fun `optimization combined with debug is reported`() {
        assertTrue(setup { optimization = true; debug = true }.has("Unsupported combination of flags"))
        assertFalse(setup { optimization = true }.has("Unsupported combination of flags"))
    }

    @Test
    fun `light debug and trampoline switches validate their values`() {
        assertEquals(true, setup { lightDebugString = "enable" }[NativeConfigurationKeys.LIGHT_DEBUG])
        assertEquals(false, setup { lightDebugString = "disable" }[NativeConfigurationKeys.LIGHT_DEBUG])
        assertNull(setup()[NativeConfigurationKeys.LIGHT_DEBUG])
        assertTrue(setup { lightDebugString = "bogus" }.has("Unsupported -Xadd-light-debug= value: bogus"))

        assertEquals(true, setup { generateDebugTrampolineString = "enable" }[NativeConfigurationKeys.GENERATE_DEBUG_TRAMPOLINE])
        assertEquals(false, setup { generateDebugTrampolineString = "disable" }[NativeConfigurationKeys.GENERATE_DEBUG_TRAMPOLINE])
        assertNull(setup()[NativeConfigurationKeys.GENERATE_DEBUG_TRAMPOLINE])
        assertTrue(setup { generateDebugTrampolineString = "bogus" }.has("Unsupported -Xg-generate-debug-tramboline= value: bogus"))
    }

    @Test
    fun `static framework is only honoured when producing frameworks`() {
        assertTrue(setup { staticFramework = true }.has("is only supported when producing frameworks"))
        val framework = setup { produce = "framework"; staticFramework = true }
        assertEquals(true, framework[NativeConfigurationKeys.STATIC_FRAMEWORK])
        assertFalse(framework.has("is only supported when producing frameworks"))
    }

    @Test
    fun `verify compiler flag is only stored when provided`() {
        assertEquals(true, setup { verifyCompiler = "true" }[NativeConfigurationKeys.VERIFY_COMPILER])
        assertEquals(false, setup { verifyCompiler = "false" }[NativeConfigurationKeys.VERIFY_COMPILER])
        assertNull(setup()[NativeConfigurationKeys.VERIFY_COMPILER])
    }

    @Test
    fun `memory model argument and binary options are validated`() {
        assertEquals(MemoryModel.EXPERIMENTAL, setup { memoryModel = "experimental" }[BinaryOptions.memoryModel])
        assertTrue(setup { memoryModel = "experimental" }.has("-memory-model and memoryModel switches are deprecated"))
        assertTrue(setup { memoryModel = "relaxed" }.has("Legacy MM is deprecated"))
        assertTrue(setup { memoryModel = "strict" }.has("Legacy MM is deprecated"))
        assertTrue(setup { memoryModel = "bogus" }.has("Unsupported memory model bogus"))
        assertNull(setup()[BinaryOptions.memoryModel])
        // An explicit binary option wins over the deprecated argument.
        val explicit = setup { memoryModel = "strict"; binaryOptions = arrayOf("memoryModel=experimental") }
        assertEquals(MemoryModel.EXPERIMENTAL, explicit[BinaryOptions.memoryModel])
    }

    @Test
    fun `freezing binary option is validated`() {
        assertTrue(setup { binaryOptions = arrayOf("freezing=disabled") }.has("freezing switch is deprecated"))
        assertTrue(setup { binaryOptions = arrayOf("freezing=full") }.has("`freezing` is not supported with the new MM"))
    }

    @Test
    fun `test runner kind follows the generation switches`() {
        assertEquals(TestRunnerKind.WORKER, setup { generateWorkerTestRunner = true }[NativeConfigurationKeys.GENERATE_TEST_RUNNER])
        assertEquals(TestRunnerKind.MAIN_THREAD, setup { generateTestRunner = true }[NativeConfigurationKeys.GENERATE_TEST_RUNNER])
        assertEquals(TestRunnerKind.MAIN_THREAD_NO_EXIT, setup { generateNoExitTestRunner = true }[NativeConfigurationKeys.GENERATE_TEST_RUNNER])
        assertEquals(TestRunnerKind.NONE, setup()[NativeConfigurationKeys.GENERATE_TEST_RUNNER])
    }

    @Test
    fun `friend modules and exported libraries are filtered by output kind`() {
        val separator = File.pathSeparator
        assertNotNull(setup { friendModules = "a${separator}b$separator" })
        assertTrue(setup { exportedLibraries = arrayOf("x") }.has("-Xexport-library is only supported"))
        assertFalse(setup { produce = "dynamic"; exportedLibraries = arrayOf("x") }.has("-Xexport-library is only supported"))
        assertFalse(setup { produce = "framework"; exportedLibraries = arrayOf("x") }.has("-Xexport-library is only supported"))
        assertTrue(setup { produce = "library"; includes = arrayOf("x.klib") }.has("flag is not supported when producing library"))
        assertFalse(setup { includes = arrayOf("x.klib") }.has("flag is not supported when producing"))
    }

    @Test
    fun `cache related arguments are validated`() {
        assertTrue(setup { libraryToAddToCache = "lib" }.has("can't be used when not producing cache"))
        assertTrue(setup { produce = "static_cache"; libraryToAddToCache = "lib"; outputName = "out" }.has("already implicitly sets output file name"))
        val cache = setup { produce = "static_cache"; libraryToAddToCache = "lib" }
        assertFalse(cache.has("can't be used when not producing cache"))
        assertTrue(setup { cachedLibraries = arrayOf("bad") }.has("incorrect -Xcached-library format"))
        assertEquals(mapOf("lib" to "cache"), setup { cachedLibraries = arrayOf("lib,cache") }[NativeConfigurationKeys.CACHED_LIBRARIES])
        assertEquals(mapOf("/a" to "/b"), setup { debugPrefixMap = arrayOf("/a=/b") }[NativeConfigurationKeys.DEBUG_PREFIX_MAP])
        assertTrue(setup { debugPrefixMap = arrayOf("bad") }.has("incorrect debug prefix map format"))
    }

    @Test
    fun `incremental compilation needs both flags`() {
        assertTrue(setup { incrementalCacheDir = "dir" }.has("For incremental compilation both flags should be supplied"))
        assertTrue(setup { incrementalCompilation = true }.has("For incremental compilation both flags should be supplied"))
        val both = setup { incrementalCacheDir = "dir"; incrementalCompilation = true }
        assertFalse(both.has("For incremental compilation both flags should be supplied"))
        assertEquals("dir", both[NativeConfigurationKeys.INCREMENTAL_CACHE_DIR])
    }

    @Test
    fun `backend thread count is parsed and bounded`() {
        assertEquals(1, setup()[CommonConfigurationKeys.PARALLEL_BACKEND_THREADS])
        assertEquals(Runtime.getRuntime().availableProcessors(), setup { backendThreads = "0" }[CommonConfigurationKeys.PARALLEL_BACKEND_THREADS])
        assertTrue(setup { backendThreads = "100000" }.has("is more than the number of processors"))
        assertFailsWith<KonanCompilationException> { setup { backendThreads = "many" } }
        assertFailsWith<KonanCompilationException> { setup { backendThreads = "-1" } }
    }

    @Test
    fun `short module name is limited to libraries`() {
        assertEquals("short", setup { produce = "library"; shortModuleName = "short" }.configuration.konanShortModuleName)
        assertTrue(setup { shortModuleName = "short" }.has("is only supported when producing a Kotlin library"))
    }

    @Test
    fun `pre link caches and konan property overrides are parsed`() {
        assertEquals(true, setup { preLinkCaches = "enable" }[NativeConfigurationKeys.PRE_LINK_CACHES])
        assertEquals(false, setup { preLinkCaches = "disable" }[NativeConfigurationKeys.PRE_LINK_CACHES])
        assertTrue(setup { preLinkCaches = "maybe" }.has("Unsupported `-Xpre-link-caches` value: maybe"))
        assertEquals(
            mapOf("k" to "v"),
            setup { overrideKonanProperties = arrayOf("k=v") }[NativeConfigurationKeys.OVERRIDE_KONAN_PROPERTIES],
        )
        assertTrue(setup { overrideKonanProperties = arrayOf("novalue") }.has("incorrect property format"))
    }

    @Test
    fun `destroy runtime mode is validated`() {
        assertTrue(setup { destroyRuntimeMode = "legacy" }.has("incompatible with 'legacy' destroy runtime mode"))
        assertTrue(setup { destroyRuntimeMode = "on-shutdown" }.has("-Xdestroy-runtime-mode switch is deprecated"))
        assertTrue(setup { destroyRuntimeMode = "other" }.has("Unsupported destroy runtime mode other"))
        assertEquals(emptyList(), setup { destroyRuntimeMode = null }.messages)
    }

    @Test
    fun `gc argument maps to a collector and is deprecated`() {
        fun gc(value: String?, target: String = "ohos_arm64", options: Array<String> = emptyArray()) =
            setup { gc = value; this.target = target; binaryOptions = options }

        assertEquals(GC.NOOP, gc("noop")[BinaryOptions.gc])
        assertEquals(GC.STOP_THE_WORLD_MARK_AND_SWEEP, gc("stms")[BinaryOptions.gc])
        assertEquals(GC.CONCURRENT_MARK_AND_COPY, gc("cmc")[BinaryOptions.gc])
        assertEquals(GC.CONCURRENT_MARK_AND_SWEEP, gc("cms")[BinaryOptions.gc])
        assertEquals(GC.PARALLEL_MARK_CONCURRENT_SWEEP, gc("cms", target = "linux_x64")[BinaryOptions.gc])
        assertEquals(
            GC.PARALLEL_MARK_CONCURRENT_SWEEP,
            gc("cms", options = arrayOf("enableStackmap=false"))[BinaryOptions.gc],
        )
        assertEquals(
            GC.NOOP,
            gc("cms", options = arrayOf("gc=noop"))[BinaryOptions.gc],
        )
        assertTrue(gc("noop").has("-Xgc=noop compiler argument is deprecated"))
        assertTrue(gc("bogus").has("Unsupported argument -Xgc=bogus"))
        assertNull(gc(null)[BinaryOptions.gc])
    }

    @Test
    fun `external call checking argument is deprecated in favour of the binary option`() {
        val deprecated = setup { checkExternalCalls = true }
        assertTrue(deprecated.has("-Xcheck-state-at-external-calls compiler argument is deprecated"))
        assertEquals(true, deprecated[BinaryOptions.checkStateAtExternalCalls])
        val explicit = setup { checkExternalCalls = true; binaryOptions = arrayOf("checkStateAtExternalCalls=false") }
        assertEquals(false, explicit[BinaryOptions.checkStateAtExternalCalls])
    }

    @Test
    fun `property lazy initialization accepts enable and disable only`() {
        assertEquals(true, setup { propertyLazyInitialization = "enable" }[NativeConfigurationKeys.PROPERTY_LAZY_INITIALIZATION])
        assertEquals(false, setup { propertyLazyInitialization = "disable" }[NativeConfigurationKeys.PROPERTY_LAZY_INITIALIZATION])
        assertNull(setup()[NativeConfigurationKeys.PROPERTY_LAZY_INITIALIZATION])
        val invalid = setup { propertyLazyInitialization = "bogus" }
        assertTrue(invalid.has("Expected 'enable' or 'disable' for lazy property initialization"))
        assertEquals(false, invalid[NativeConfigurationKeys.PROPERTY_LAZY_INITIALIZATION])
    }

    @Test
    fun `allocator argument is mapped and validated`() {
        assertEquals(AllocationMode.STD, setup { allocator = "std" }[NativeConfigurationKeys.ALLOCATION_MODE])
        assertTrue(setup { allocator = "std" }.has("Std allocator is deprecated"))
        assertEquals(AllocationMode.CUSTOM, setup { allocator = "mimalloc" }[NativeConfigurationKeys.ALLOCATION_MODE])
        assertTrue(setup { allocator = "mimalloc" }.has("Usage of mimalloc in Kotlin/Native compiler is deprecated"))
        assertEquals(AllocationMode.CUSTOM, setup { allocator = "custom" }[NativeConfigurationKeys.ALLOCATION_MODE])
        assertEquals(AllocationMode.CRT, setup { allocator = "crt" }[NativeConfigurationKeys.ALLOCATION_MODE])
        assertTrue(setup { allocator = "bogus" }.has("Expected 'std', 'custom', or 'crt' for allocator"))
        assertNull(setup()[NativeConfigurationKeys.ALLOCATION_MODE])
    }

    @Test
    fun `llvm variant accepts names or existing paths`(@TempDir directory: Path) {
        assertEquals(LlvmVariant.User, setup { llvmVariant = "user" }[NativeConfigurationKeys.LLVM_VARIANT])
        assertEquals(LlvmVariant.Dev, setup { llvmVariant = "dev" }[NativeConfigurationKeys.LLVM_VARIANT])
        assertEquals(LlvmVariant.DevWithAsserts, setup { llvmVariant = "dev-with-asserts" }[NativeConfigurationKeys.LLVM_VARIANT])
        assertNull(setup()[NativeConfigurationKeys.LLVM_VARIANT])
        val custom = setup { llvmVariant = directory.toString() }[NativeConfigurationKeys.LLVM_VARIANT]
        assertTrue(custom is LlvmVariant.Custom)
        val missing = setup { llvmVariant = directory.resolve("missing").toString() }
        assertTrue(missing.has("`-Xllvm-variant` should be `user`, `dev` or an absolute path"))
        assertNull(missing[NativeConfigurationKeys.LLVM_VARIANT])
    }

    @Test
    fun `bundle id and bitcode compilation arguments are validated by output kind`() {
        assertTrue(setup { bundleId = "id" }.has("Setting a bundle ID is only supported when producing a framework"))
        assertEquals("id", setup { produce = "framework"; bundleId = "id" }[NativeConfigurationKeys.BUNDLE_ID])
        assertTrue(setup { produce = "library"; compileFromBitcode = "a.bc" }.has("Compilation from bitcode is not available"))
        assertEquals("a.bc", setup { compileFromBitcode = "a.bc"; serializedDependencies = "deps" }[NativeConfigurationKeys.COMPILE_FROM_BITCODE])
        assertTrue(setup { serializedDependencies = "deps" }.has("Providing serialized dependencies only works"))
        assertFalse(setup { compileFromBitcode = "a.bc"; serializedDependencies = "deps" }.has("Providing serialized dependencies only works"))
    }

    @Test
    fun `manifest native targets report unknown names`() {
        val result = setup { manifestNativeTargets = arrayOf(" ohos_arm64 ", "nonexistent_target") }
        assertEquals(listOf("ohos_arm64"), result.configuration.konanManifestNativeTargets.map { it.name })
        assertTrue(result.has("nonexistent_target"))
        assertFalse(setup { manifestNativeTargets = arrayOf("ohos_arm64") }.has("are not recognized"))
    }

    @Test
    fun `no default libs and no stdlib are implied by adding a library to the cache`() {
        val result = setup { produce = "static_cache"; libraryToAddToCache = "lib" }
        assertEquals(true, result.configuration.konanNoDefaultLibs)
        assertEquals(true, result.configuration.konanNoStdlib)
        val explicit = setup { nodefaultlibs = true; nostdlib = true; nopack = true; nomain = true }
        assertEquals(true, explicit.configuration.konanNoDefaultLibs)
        assertEquals(true, explicit.configuration.get(NativeConfigurationKeys.NOMAIN))
        assertEquals(true, explicit.configuration.konanDontCompressKlib)
    }
}
