/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.cli.common.diagnosticsCollector
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.nativeBinaryOptions.GC
import org.jetbrains.kotlin.konan.config.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class CacheCompilerConfigurationTest {
    private fun configure(init: K2NativeCompilerArguments.() -> Unit): CompilerConfiguration =
            CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                setupFromArguments(K2NativeCompilerArguments().apply { produce = "library"; init() })
            }

    @Test
    fun `nullable native options preserve their explicit values`(@TempDir directory: Path) {
        val configuration = configure {
            kotlinHome = directory.toString()
            moduleName = "cacheConsumer"
            target = "ohos_arm64"
            outputName = directory.resolve("out").toString()
            headerKlibPath = directory.resolve("header").toString()
            mainPackage = "sample"
            manifestFile = directory.resolve("manifest").toString()
            runtimeFile = directory.resolve("runtime.bc").toString()
            temporaryFilesDir = directory.resolve("tmp").toString()
            writeDependenciesOfProducedKlibTo = directory.resolve("dependencies").toString()
            friendModules = directory.toString() + java.io.File.pathSeparator + directory.resolve("friend")
            emitLazyObjCHeader = directory.resolve("objc.h").toString()
            autoCacheDir = directory.resolve("auto").toString()
            incrementalCompilation = true
            incrementalCacheDir = directory.resolve("ic").toString()
            icSymbolCacheEnabled = false
            icRemoteUrl = "https://cache.example.invalid"
            icRemoteNamespace = "test"
            icRemoteTokenRead = "test-read"
            icRemoteTokenWrite = "test-write"
            dumpBuiltCachesTo = directory.resolve("rebuilt").toString()
            externalDependencies = directory.resolve("external").toString()
            testDumpOutputPath = directory.resolve("tests").toString()
            backendThreads = "2"
            filesToCache = arrayOf("A.kt")
            makePerFileCache = true
        }
        assertEquals("cacheConsumer", configuration.get(CommonConfigurationKeys.MODULE_NAME))
        assertEquals(directory.toString(), configuration.konanHome)
        assertEquals("ohos_arm64", configuration.konanTarget)
        assertEquals(directory.resolve("ic").toString(), configuration.incrementalCacheDir)
        assertEquals("test", configuration.get(NativeConfigurationKeys.IC_REMOTE_NAMESPACE))
        assertEquals(false, configuration.get(NativeConfigurationKeys.IC_SYMBOL_CACHE_ENABLED))
        assertEquals(listOf("A.kt"), configuration.filesToCache)
        assertTrue(configuration.makePerFileCache)
        assertEquals(2, configuration.get(CommonConfigurationKeys.PARALLEL_BACKEND_THREADS))
        assertEquals(2, configuration.konanFriendLibraries.size)
    }

    @Test
    fun `tri state debug and lazy initialization options retain valid values`() {
        for ([value, expected] in listOf("enable" to true, "disable" to false, "invalid" to null, null to null)) {
            val configuration = configure {
                lightDebugString = value
                generateDebugTrampolineString = value
                propertyLazyInitialization = value
            }
            assertEquals(expected, configuration.get(NativeConfigurationKeys.LIGHT_DEBUG), "lightDebug=$value")
            assertEquals(expected, configuration.get(NativeConfigurationKeys.GENERATE_DEBUG_TRAMPOLINE), "trampoline=$value")
            assertEquals(if (value == "invalid") false else expected,
                    configuration.get(NativeConfigurationKeys.PROPERTY_LAZY_INITIALIZATION), "lazy=$value")
        }
    }

    @Test
    fun `legacy gc values respect stackmap mode and explicit binary option priority`() {
        val expected = mapOf("noop" to GC.NOOP, "stms" to GC.STOP_THE_WORLD_MARK_AND_SWEEP,
                "cmc" to GC.CONCURRENT_MARK_AND_COPY)
        for ([value, gc] in expected) assertEquals(gc, configure { this.gc = value }.get(BinaryOptions.gc))
        assertEquals(GC.CONCURRENT_MARK_AND_SWEEP, configure { target = "ohos_arm64"; gc = "cms" }.get(BinaryOptions.gc))
        assertEquals(GC.PARALLEL_MARK_CONCURRENT_SWEEP, configure { target = "ios_arm64"; gc = "cms" }.get(BinaryOptions.gc))
        assertEquals(GC.CONCURRENT_MARK_AND_SWEEP, configure { target = "macos_arm64"; gc = "cms" }.get(BinaryOptions.gc))
        assertNull(configure { gc = "unknown" }.get(BinaryOptions.gc))
        assertEquals(GC.NOOP, configure { gc = "cmc"; binaryOptions = arrayOf("gc=noop") }.get(BinaryOptions.gc))
        assertEquals(GC.PARALLEL_MARK_CONCURRENT_SWEEP,
                configure { target = "ohos_arm64"; gc = "cms"; binaryOptions = arrayOf("enableStackmap=false") }.get(BinaryOptions.gc))
    }

    @Test
    fun `legacy allocator values are translated to cache configuration`() {
        for ([value, expected] in listOf("std" to AllocationMode.STD, "custom" to AllocationMode.CUSTOM,
                "crt" to AllocationMode.CRT, "mimalloc" to AllocationMode.CUSTOM, "invalid" to AllocationMode.CUSTOM)) {
            assertEquals(expected, configure { allocator = value }.get(NativeConfigurationKeys.ALLOCATION_MODE), value)
        }
        assertNull(configure { }.get(NativeConfigurationKeys.ALLOCATION_MODE))
    }

    @Test
    fun `test runner selection has a deterministic priority`() {
        assertEquals(TestRunnerKind.NONE, configure { }.get(NativeConfigurationKeys.GENERATE_TEST_RUNNER))
        assertEquals(TestRunnerKind.MAIN_THREAD_NO_EXIT,
                configure { generateNoExitTestRunner = true }.get(NativeConfigurationKeys.GENERATE_TEST_RUNNER))
        assertEquals(TestRunnerKind.MAIN_THREAD,
                configure { generateTestRunner = true; generateNoExitTestRunner = true }.get(NativeConfigurationKeys.GENERATE_TEST_RUNNER))
        assertEquals(TestRunnerKind.WORKER, configure {
            generateWorkerTestRunner = true; generateTestRunner = true; generateNoExitTestRunner = true
        }.get(NativeConfigurationKeys.GENERATE_TEST_RUNNER))
    }

    @Test
    fun `dependency checks are enabled only for inputs that need the toolchain`() {
        assertFalse(configure { }.checkDependencies)
        for (init in listOf<K2NativeCompilerArguments.() -> Unit>(
                { freeArgs = listOf("source.kt") }, { includes = arrayOf("included.klib") },
                { produce = "program"; libraries = arrayOf("dependency.klib") },
                { produce = "static_cache"; libraryToAddToCache = "cache.klib" }, { checkDependencies = true })) {
            assertTrue(configure(init).checkDependencies)
        }
    }

    @Test
    fun `backend thread auto and oversubscription values are preserved`() {
        val processors = Runtime.getRuntime().availableProcessors()
        assertEquals(processors, configure { backendThreads = "0" }.get(CommonConfigurationKeys.PARALLEL_BACKEND_THREADS))
        assertEquals(processors + 1,
                configure { backendThreads = (processors + 1).toString() }.get(CommonConfigurationKeys.PARALLEL_BACKEND_THREADS))
        assertEquals(1, configure { backendThreads = "1" }.get(CommonConfigurationKeys.PARALLEL_BACKEND_THREADS))
    }

    @Test
    fun `memory model freezing and destruction compatibility options are translated`() {
        for (model in listOf("experimental", "strict", "relaxed", "invalid")) {
            val config = configure { memoryModel = model }
            assertEquals(if (model == "invalid") null else model.uppercase(), config.get(BinaryOptions.memoryModel)?.name)
        }
        for (mode in listOf("legacy", "on-shutdown", "invalid")) {
            assertEquals(mode != "on-shutdown", configure { destroyRuntimeMode = mode }.diagnosticsCollector.hasErrors, mode)
        }
        for (value in listOf("true", "false")) {
            assertEquals(value == "true", configure { verifyCompiler = value }.get(NativeConfigurationKeys.VERIFY_COMPILER))
        }
        assertTrue(configure { checkExternalCalls = true }.get(BinaryOptions.checkStateAtExternalCalls)!!)
        assertFalse(configure { binaryOptions = arrayOf("checkStateAtExternalCalls=false"); checkExternalCalls = true }
                .get(BinaryOptions.checkStateAtExternalCalls)!!)
    }

    @Test
    fun `llvm variant supports named and custom distributions`(@TempDir directory: Path) {
        for (variant in listOf("user", "dev", "dev-with-asserts", directory.toString())) {
            assertNotNull(configure { llvmVariant = variant }.get(NativeConfigurationKeys.LLVM_VARIANT), variant)
        }
        assertNull(configure { llvmVariant = directory.resolve("absent").toString() }.get(NativeConfigurationKeys.LLVM_VARIANT))
    }

    @Test
    fun `incremental cache directory and enablement must be supplied together`() {
        for ([directory, enabled, errors] in listOf(
                Triple(null, null, false), Triple("cache", true, false),
                Triple(null, true, true), Triple("cache", false, true))) {
            val config = configure { incrementalCacheDir = directory; incrementalCompilation = enabled }
            assertEquals(errors, config.diagnosticsCollector.hasErrors, "directory=$directory, enabled=$enabled")
            assertEquals(directory, config.incrementalCacheDir)
        }
    }

    @Test
    fun `explicit output kind and debug optimization flags survive cache setup`() {
        assertEquals(org.jetbrains.kotlin.konan.target.CompilerOutputKind.PROGRAM,
                configure { produce = null }.konanProducedArtifactKind)
        for ([debugging, optimizing] in listOf(true to false, false to true, true to true)) {
            val config = configure { debug = debugging; optimization = optimizing }
            assertEquals(debugging, config.debug)
            assertEquals(optimizing, config.optimization)
        }
        assertEquals("Kotlin", configure {
            moduleName = "Custom"; binaryOptions = arrayOf("swiftExport=true")
        }.get(NativeConfigurationKeys.FULL_EXPORTED_NAME_PREFIX))
        assertEquals("short", configure { shortModuleName = "short" }.konanShortModuleName)
        assertFalse(configure { noObjcGenerics = true }.get(NativeConfigurationKeys.OBJC_GENERICS)!!)
    }

    @Test
    fun `explicit binary memory model wins and obsolete freezing values are diagnosed`() {
        val config = configure { memoryModel = "strict"; binaryOptions = arrayOf("memoryModel=experimental") }
        assertEquals("EXPERIMENTAL", config.get(BinaryOptions.memoryModel)?.name)
        assertFalse(config.diagnosticsCollector.hasErrors)
        assertFalse(configure { binaryOptions = arrayOf("freezing=disabled") }.diagnosticsCollector.hasErrors)
        assertTrue(configure { binaryOptions = arrayOf("freezing=full") }.diagnosticsCollector.hasErrors)
    }

    @Test
    fun `empty friend and refinement entries are discarded`() {
        val config = configure {
            friendModules = "friend" + java.io.File.pathSeparator + java.io.File.pathSeparator + "other"
            refinesPaths = arrayOf("", "refined")
        }
        assertEquals(listOf("friend", "other"), config.konanFriendLibraries)
        assertEquals(listOf("refined"), config.konanRefinesModules)
        assertTrue(configure { exportedLibraries = arrayOf("exported.klib") }.checkDependencies)
    }

    @Test
    fun `cache output path conflict is diagnosed and implicit output remains valid`() {
        val valid = configure { produce = "static_cache"; libraryToAddToCache = "library.klib" }
        assertFalse(valid.diagnosticsCollector.hasErrors)
        assertEquals("library.klib", valid.konanLibraryToAddToCache)
        val invalid = configure {
            produce = "static_cache"; libraryToAddToCache = "library.klib"; outputName = "explicit-output"
        }
        assertTrue(invalid.diagnosticsCollector.hasErrors)
    }
}
