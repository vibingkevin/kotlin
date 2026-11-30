/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.common.serialization.SerializedIrFileFingerprint
import org.jetbrains.kotlin.backend.common.serialization.proto.FileEntry
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFile
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
import org.jetbrains.kotlin.cli.common.diagnosticsCollector
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.config.*
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.jetbrains.kotlin.library.*
import org.jetbrains.kotlin.library.impl.BuiltInsPlatform
import org.jetbrains.kotlin.library.impl.IrArrayWriter
import org.jetbrains.kotlin.library.impl.IrDeclarationWriter
import org.jetbrains.kotlin.library.impl.IrStringWriter
import org.jetbrains.kotlin.library.loader.KlibLoader
import org.jetbrains.kotlin.library.writer.KlibWriter
import org.jetbrains.kotlin.library.writer.includeIr
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Real KLIB/cache IO, with only the LLVM child compilation replaced by a recording spawner. */
class CacheBuilderInvalidationTest {
    private class Fixture(val directory: Path) : AutoCloseable {
        private val disposable = Disposer.newDisposable()
        private val home = directory.resolve("home").also {
            java.io.File(findKonanHome(), "konan").copyRecursively(it.resolve("konan").toFile())
            it.resolve("konan/compiler.fingerprint").toFile().writeText("test-compiler")
        }
        val cacheDirectory: Path = Files.createDirectories(directory.resolve("ic"))
        val builds = mutableListOf<CompilerConfiguration>()
        var failure: Throwable? = null
        var partialLinkage = false

        fun library(name: String, files: Map<String, Int> = mapOf("A.kt" to 0), dependencies: List<String> = emptyList()): Path {
            val empty = IrArrayWriter(emptyList(), false).writeIntoMemory()
            val irFiles = files.map { entry ->
                val path = entry.key
                val revision = entry.value
                val file = IrFile.newBuilder().setFileEntry(FileEntry.newBuilder().setNameOld(path)
                        .addLineStartOffset(0).addLineStartOffset(revision)).build()
                SerializedIrFile(file.toByteArray(), "", path, empty, empty,
                        IrStringWriter(emptyList(), false).writeIntoMemory(), empty,
                        IrDeclarationWriter(emptyList()).writeIntoMemory(), null, null, null)
            }
            return directory.resolve(name).also { path ->
                KlibWriter {
                    includeIr(SerializedIrModule(irFiles, null))
                    manifest {
                        moduleName(name)
                        platformAndTargets(BuiltInsPlatform.NATIVE, "ohos_arm64")
                        versions(KotlinLibraryVersioning(null, KotlinAbiVersion.CURRENT, null))
                        customProperties { setProperty("depends", dependencies.joinToString(" ")) }
                    }
                }.writeTo(path)
            }
        }

        fun config(libraries: List<Path>, symbols: Boolean = true, incremental: Boolean = true,
                   modify: K2NativeCompilerArguments.() -> Unit = {}): NativeSecondStageCompilationConfig {
            val arguments = K2NativeCompilerArguments().apply {
                kotlinHome = home.toString()
                target = "ohos_arm64"
                produce = "library"
                nostdlib = true
                nodefaultlibs = true
                this.libraries = libraries.map(Path::toString).toTypedArray()
                incrementalCompilation = incremental
                incrementalCacheDir = if (incremental) cacheDirectory.toString() else null
                icSymbolCacheEnabled = symbols
                dumpBuiltCachesTo = directory.resolve("rebuilt.txt").toString()
                modify()
            }
            val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                phaseConfig = PhaseConfig()
                languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                setupFromArguments(arguments)
                put(CommonConfigurationKeys.INCREMENTAL_COMPILATION, incremental)
                checkDependencies = false
            }
            assertFalse(configuration.diagnosticsCollector.hasErrors, "The cache fixture must use a valid compiler configuration")
            return NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
        }

        fun build(libraries: List<Path>, symbols: Boolean = true, incremental: Boolean = true) {
            val config = config(libraries, symbols, incremental)
            CacheBuilder(config, object : CompilationSpawner {
                override fun spawn(configuration: CompilerConfiguration) = error("Unexpected top-level compilation")
                override fun spawn(arguments: List<String>, setupConfiguration: CompilerConfiguration.() -> Unit) {
                    val child = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply(setupConfiguration)
                    builds += child
                    failure?.let { throw it }
                    val library = KlibLoader { libraryPaths(child.konanLibraryToAddToCache!!) }.load().librariesStdlibFirst.single()
                    val cache = java.nio.file.Paths.get(child.cacheDirectories.single()).resolve(CachedLibraries.getPerFileCachedLibraryName(library))
                    val contracts = CacheSymbolDependencies.Contracts(listOf(library))
                    library.getFilesWithFqNames().forEachIndexed { index, file ->
                        if (child.filesToCache.isNotEmpty() && file.filePath !in child.filesToCache) return@forEachIndexed
                        val id = CacheSupport.cacheFileId(file.fqName, file.filePath)
                        val fileDirectory = Files.createDirectories(cache.resolve(id))
                        val bin = Files.createDirectories(fileDirectory.resolve("bin"))
                        Files.write(bin.resolve("lib$id.a"), byteArrayOf(1))
                        Files.write(bin.resolve("bitcode_deps"), emptyList<String>())
                        if (partialLinkage) Files.write(bin.resolve(CachePartialLinkage.MARKER_FILE), byteArrayOf())
                        CacheSymbolDependencies.write(bin.resolve(CacheSymbolDependencies.FILE_NAME),
                                CacheSymbolDependencies.Snapshot(emptyMap(), contracts.fingerprint(library, id)))
                        val metadata = CacheMetadata(SerializedIrFileFingerprint(library, index).fileFingerprint,
                                HostManager.host, KonanTarget.OHOS_ARM64, "test-compiler", null,
                                child.cachedLibraryDependenciesFingerprint?.let {
                                    org.jetbrains.kotlin.backend.common.serialization.FingerprintHash.fromString(it)
                                }, icSymbolCache = child.get(NativeConfigurationKeys.IC_SYMBOL_CACHE_ENABLED))
                        Files.newBufferedWriter(fileDirectory.resolve("metadata.properties")).use {
                            CacheMetadataSerializer.serialize(it, metadata)
                        }
                    }
                }
            }).build()
        }

        fun cacheFile(library: Path, file: String, relative: String): Path {
            val config = config(emptyList())
            val klib = KlibLoader { libraryPaths(library) }.load().librariesStdlibFirst.single()
            return java.nio.file.Paths.get(config.incrementalCacheDirectory!!.absolutePath)
                    .resolve(CachedLibraries.getPerFileCachedLibraryName(klib))
                    .resolve(CacheSupport.cacheFileId("", file)).resolve(relative)
        }

        override fun close() = Disposer.dispose(disposable)
    }

    @Test
    fun `cold cache builds all files and warm cache reuses them`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            assertEquals(1, fixture.builds.size)
            assertTrue(fixture.builds.single().filesToCache.isEmpty())
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertTrue(fixture.builds.isEmpty(), "A warm unchanged cache must not start a child compilation")
            assertTrue(directory.resolve("rebuilt.txt").toFile().readText().isBlank())
        }
    }

    @Test
    fun `implementation changes rebuild only the changed file`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            fixture.builds.clear()
            fixture.library("sample", mapOf("A.kt" to 5, "B.kt" to 0))
            fixture.build(listOf(library))
            assertEquals(listOf("A.kt"), fixture.builds.single().filesToCache)
        }
    }

    @Test
    fun `missing symbol sidecar rebuilds the affected file`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            Files.delete(fixture.cacheFile(library, "A.kt", "bin/${CacheSymbolDependencies.FILE_NAME}"))
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertEquals(listOf("A.kt"), fixture.builds.single().filesToCache)
        }
    }

    @Test
    fun `removed files are pruned and new files are built`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            val removed = fixture.cacheFile(library, "A.kt", "bin").parent
            fixture.builds.clear()
            fixture.library("sample", mapOf("B.kt" to 0, "C.kt" to 0))
            fixture.build(listOf(library))
            assertEquals(listOf("C.kt"), fixture.builds.single().filesToCache)
            assertFalse(Files.exists(removed))
        }
    }

    @Test
    fun `compiler and invalidation mode changes force a complete rebuild`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample")
            fixture.build(listOf(library))
            val metadata = fixture.cacheFile(library, "A.kt", "metadata.properties")
            metadata.toFile().writeText(metadata.toFile().readText().replace("test-compiler", "old-compiler"))
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertTrue(fixture.builds.single().filesToCache.isEmpty())
            fixture.builds.clear()
            fixture.build(listOf(library), symbols = false)
            assertTrue(fixture.builds.single().filesToCache.isEmpty())
        }
    }

    @Test
    fun `unchanged exports preserve callers but export changes invalidate their unknown uses`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val provider = fixture.library("provider")
            val consumer = fixture.library("consumer", dependencies = listOf("provider"))
            val libraries = listOf(provider, consumer)
            fixture.build(libraries)
            val fileId = CacheSupport.cacheFileId("", "A.kt")
            fixture.cacheFile(consumer, "A.kt", "bin/bitcode_deps").toFile().writeText("provider|$fileId\n")
            fixture.library("provider", mapOf("A.kt" to 5))
            fixture.builds.clear()
            fixture.build(libraries)
            assertEquals(listOf(provider.toString()), fixture.builds.map { it.konanLibraryToAddToCache })

            val sidecar = fixture.cacheFile(provider, "A.kt", "bin/${CacheSymbolDependencies.FILE_NAME}")
            CacheSymbolDependencies.write(sidecar, CacheSymbolDependencies.Snapshot(emptyMap(), "exports-v1:previous"))
            fixture.library("provider", mapOf("A.kt" to 10))
            fixture.builds.clear()
            fixture.build(libraries)
            assertEquals(setOf(provider.toString(), consumer.toString()), fixture.builds.map { it.konanLibraryToAddToCache }.toSet())
        }
    }

    @Test
    fun `whole module edges propagate while weak file edges do not`(@TempDir directory: Path) {
        for ([suffix, dependency, expected] in listOf(
                Triple("whole", "provider|", true),
                Triple("weak", "provider|${CacheSupport.cacheFileId("", "A.kt")}@weak", false))) {
            Fixture(Files.createDirectories(directory.resolve(suffix))).use { fixture ->
                val provider = fixture.library("provider")
                val consumer = fixture.library("consumer", dependencies = listOf("provider"))
                val libraries = listOf(provider, consumer)
                fixture.build(libraries)
                fixture.cacheFile(consumer, "A.kt", "bin/bitcode_deps").toFile().writeText("$dependency\n")
                fixture.library("provider", mapOf("A.kt" to 5))
                fixture.builds.clear()
                fixture.build(libraries)
                assertEquals(expected, fixture.builds.any { it.konanLibraryToAddToCache == consumer.toString() }, suffix)
            }
        }
    }

    @Test
    fun `missing provider cache forces its cached consumer to rebuild`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val provider = fixture.library("provider")
            val consumer = fixture.library("consumer", dependencies = listOf("provider"))
            val libraries = listOf(provider, consumer)
            fixture.build(libraries)
            fixture.cacheFile(provider, "A.kt", "bin").parent.parent.toFile().deleteRecursively()
            fixture.builds.clear()
            fixture.build(libraries)
            assertEquals(setOf(provider.toString(), consumer.toString()), fixture.builds.map { it.konanLibraryToAddToCache }.toSet())
            assertTrue(fixture.builds.all { it.filesToCache.isEmpty() })
        }
    }

    @Test
    fun `missing metadata and dependency fingerprint changes never reuse a cache`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample")
            fixture.build(listOf(library))
            val metadata = fixture.cacheFile(library, "A.kt", "metadata.properties")
            Files.delete(metadata)
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertEquals(1, fixture.builds.size)
            val text = metadata.toFile().readText().lineSequence().filterNot { it.startsWith("dependenciesFingerprint=") }
                    .joinToString("\n") + "\ndependenciesFingerprint=0.0\n"
            metadata.toFile().writeText(text)
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertEquals(1, fixture.builds.size)
            assertTrue(fixture.builds.single().filesToCache.isEmpty())
        }
    }

    @Test
    fun `legacy invalidation propagates file edges without symbol sidecars`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val provider = fixture.library("provider")
            val consumer = fixture.library("consumer", dependencies = listOf("provider"))
            val libraries = listOf(provider, consumer)
            fixture.build(libraries, symbols = false)
            val fileId = CacheSupport.cacheFileId("", "A.kt")
            fixture.cacheFile(consumer, "A.kt", "bin/bitcode_deps").toFile().writeText("provider|$fileId\n")
            fixture.library("provider", mapOf("A.kt" to 5))
            fixture.builds.clear()
            fixture.build(libraries, symbols = false)
            assertEquals(setOf(provider.toString(), consumer.toString()), fixture.builds.map { it.konanLibraryToAddToCache }.toSet())
        }
    }

    @Test
    fun `failed child compilation removes partially published cache`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample")
            fixture.build(listOf(library))
            val root = fixture.cacheFile(library, "A.kt", "bin").parent.parent
            fixture.library("sample", mapOf("A.kt" to 5))
            fixture.failure = IllegalStateException("simulated LLVM failure")
            assertThrows(org.jetbrains.kotlin.backend.konan.KonanCompilationException::class.java) {
                fixture.build(listOf(library))
            }
            assertFalse(Files.exists(root), "Failed cache outputs must not survive")
        }
    }

    @Test
    fun `disabled incremental compilation does not rebuild project file caches`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample")
            fixture.build(listOf(library), incremental = false)
            assertTrue(fixture.builds.isEmpty())
            assertTrue(directory.resolve("rebuilt.txt").toFile().readText().isBlank())
        }
    }

    @Test
    fun `library export summaries exclude ordinary IR changes but retain resource payloads`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val path = fixture.library("sample")
            fun exports(): String {
                val library = KlibLoader { libraryPaths(path) }.load().librariesStdlibFirst.single()
                return CacheLibraryContracts.exports(library, CacheSymbolDependencies.Contracts(listOf(library)))
            }
            val original = exports()
            fixture.library("sample", mapOf("A.kt" to 5))
            assertEquals(original, exports(), "Line-table-only edits must not change exported contracts")
            val payload = path.resolve("default/resources/native-data")
            Files.createDirectories(payload.parent)
            payload.toFile().writeText("first")
            val withResource = exports()
            assertNotEquals(original, withResource)
            payload.toFile().writeText("second")
            assertNotEquals(withResource, exports(), "Resources are part of the conservative library contract")

            val archive = directory.resolve("sample.klib")
            java.util.zip.ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
                Files.walk(path).use { files ->
                    files.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
                        zip.putNextEntry(java.util.zip.ZipEntry(path.relativize(file).toString().replace('\\', '/')))
                        Files.copy(file, zip)
                        zip.closeEntry()
                    }
                }
            }
            val packed = KlibLoader { libraryPaths(archive) }.load().librariesStdlibFirst.single()
            assertEquals(exports(), CacheLibraryContracts.exports(packed, CacheSymbolDependencies.Contracts(listOf(packed))))
        }
    }

    @Test
    fun `unknown files and empty files have conservative memoized contracts`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val path = fixture.library("sample")
            val library = KlibLoader { libraryPaths(path) }.load().librariesStdlibFirst.single()
            val contracts = CacheSymbolDependencies.Contracts(listOf(library))
            val id = CacheSupport.cacheFileId("", "A.kt")
            repeat(2) {
                assertNull(contracts.get(library, id, "missing"))
                assertTrue(contracts.fingerprint(library, id).startsWith("exports-v1:"))
                assertNull(contracts.get(library, "unknown-file", "missing"))
                assertEquals("", contracts.fingerprint(library, "unknown-file"))
            }
        }
    }

    @Test
    fun `cache recording modes distinguish normal monolithic per-file and disabled compilation`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample")
            val plain = fixture.config(listOf(library))
            assertFalse(plain.recordCacheSymbols)
            assertFalse(plain.recordCachePartialLinkage)
            assertFalse(plain.recordCacheLibraryContracts)
            val perFile = fixture.config(listOf(library)) {
                produce = "static_cache"
                libraryToAddToCache = library.toString()
                makePerFileCache = true
            }
            assertTrue(perFile.recordCacheSymbols)
            assertTrue(perFile.recordCachePartialLinkage)
            assertFalse(perFile.recordCacheLibraryContracts)
            val monolithic = fixture.config(listOf(library)) {
                produce = "static_cache"
                libraryToAddToCache = library.toString()
            }
            assertFalse(monolithic.recordCacheSymbols)
            assertTrue(monolithic.recordCacheLibraryContracts)
            val disabled = fixture.config(listOf(library), symbols = false) {
                produce = "static_cache"
                libraryToAddToCache = library.toString()
                makePerFileCache = true
            }
            assertFalse(disabled.recordCacheSymbols)
            assertFalse(disabled.recordCachePartialLinkage)
            assertFalse(disabled.recordCacheLibraryContracts)
        }
    }

    @Test
    fun `new partial linkage repair upgrades a partial rebuild to a full library rebuild`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            fixture.library("sample", mapOf("A.kt" to 5, "B.kt" to 0))
            fixture.partialLinkage = true
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertEquals(2, fixture.builds.size)
            assertEquals(listOf("A.kt"), fixture.builds.first().filesToCache)
            assertTrue(fixture.builds.last().filesToCache.isEmpty())
            assertTrue(Files.exists(fixture.cacheFile(library, "A.kt", "bin/${CachePartialLinkage.MARKER_FILE}")))
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertTrue(fixture.builds.isEmpty(), "Warm PL caches should remain reusable with content fingerprints")
        }
    }

    @Test
    fun `known missing symbol and unknown export snapshots invalidate real file edges`(@TempDir directory: Path) {
        for (knownSymbols in listOf(true, false)) {
            Fixture(Files.createDirectories(directory.resolve(knownSymbols.toString()))).use { fixture ->
                val provider = fixture.library("provider")
                val consumer = fixture.library("consumer", dependencies = listOf("provider"))
                val libraries = listOf(provider, consumer)
                fixture.build(libraries)
                val id = CacheSupport.cacheFileId("", "A.kt")
                val providerSidecar = fixture.cacheFile(provider, "A.kt", "bin/${CacheSymbolDependencies.FILE_NAME}")
                val oldProvider = CacheSymbolDependencies.read(providerSidecar)!!
                CacheSymbolDependencies.write(providerSidecar, oldProvider.copy(exportsFingerprint = ""))
                fixture.cacheFile(consumer, "A.kt", "bin/bitcode_deps").toFile().writeText("provider|$id\n")
                val sidecar = fixture.cacheFile(consumer, "A.kt", "bin/${CacheSymbolDependencies.FILE_NAME}")
                val old = CacheSymbolDependencies.read(sidecar)!!
                val observed = if (knownSymbols) mapOf("missing-public-symbol" to "old-contract") else null
                CacheSymbolDependencies.write(sidecar,
                        old.copy(symbols = mapOf(CacheSymbolDependencies.FileKey("provider", id) to observed)))
                // Known symbol comparisons must run even if the provider export summary is unchanged.
                if (knownSymbols) CacheSymbolDependencies.write(providerSidecar, oldProvider)
                fixture.library("provider", mapOf("A.kt" to 5))
                fixture.builds.clear()
                fixture.build(libraries)
                assertEquals(setOf(provider.toString(), consumer.toString()),
                        fixture.builds.map { it.konanLibraryToAddToCache }.toSet())
            }
        }
    }

    @Test
    fun `removed dependency records and corrupt snapshots force conservative recompilation`(@TempDir directory: Path) {
        Fixture(directory).use { fixture ->
            val library = fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 0))
            fixture.build(listOf(library))
            fixture.cacheFile(library, "A.kt", "bin/bitcode_deps").toFile().writeText("removed-library|missing\n")
            fixture.cacheFile(library, "B.kt", "bin/${CacheSymbolDependencies.FILE_NAME}").toFile().writeText("corrupt")
            fixture.library("sample", mapOf("A.kt" to 0, "B.kt" to 5))
            fixture.builds.clear()
            fixture.build(listOf(library))
            assertEquals(setOf("A.kt", "B.kt"), fixture.builds.single().filesToCache.toSet())
        }
    }
}
