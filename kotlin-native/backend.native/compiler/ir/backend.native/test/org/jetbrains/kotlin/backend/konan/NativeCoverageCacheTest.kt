/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.Hash128Bits
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.*
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.config.coverageEnabled
import org.jetbrains.kotlin.konan.config.librariesToCover
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.jetbrains.kotlin.library.KlibAttributes
import org.jetbrains.kotlin.library.KotlinLibrary
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.lang.reflect.Proxy
import java.util.Properties
import kotlin.test.*

class NativeCoverageCacheTest {

    @Test
    fun `direct and spawned cache compilation use the same flavored output without double suffix`() {
        val target = KonanTarget.OHOS_ARM64
        val path = directory.resolve("fixture.klib").toPath()
        val properties = Properties().apply { setProperty("unique_name", "fixture") }
        val library = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KotlinLibrary::class.java)) { proxy, method, args ->
            when (method.name) {
                "getPath" -> path
                "getManifestProperties" -> properties
                "equals" -> proxy === args.single()
                "hashCode" -> System.identityHashCode(proxy)
                else -> error("Unused: $method")
            }
        } as KotlinLibrary
        val resolved = object : org.jetbrains.kotlin.library.metadata.resolver.KotlinLibraryResolveResult {
            override fun getFullList() = listOf(library)
            override fun filterRoots(predicate: (org.jetbrains.kotlin.library.metadata.resolver.KotlinResolvedLibrary) -> Boolean) = error("Unused")
            override fun forEach(action: (KotlinLibrary) -> Unit) = action(library)
        }
        val base = org.jetbrains.kotlin.konan.file.File(directory.resolve("base-flavor").path)
        val fingerprint = "test-coverage-variant"
        fun output(root: org.jetbrains.kotlin.konan.file.File, alreadyFlavored: Boolean): String? {
            root.mkdirs()
            val configuration = CompilerConfiguration.create().apply {
                put(org.jetbrains.kotlin.konan.config.NativeConfigurationKeys.AUTO_CACHEABLE_FROM, emptyList())
                put(org.jetbrains.kotlin.konan.config.NativeConfigurationKeys.CACHE_DIRECTORIES, listOf(root.absolutePath))
                put(org.jetbrains.kotlin.konan.config.NativeConfigurationKeys.CACHED_LIBRARIES, emptyMap())
                put(org.jetbrains.kotlin.konan.config.NativeConfigurationKeys.KONAN_LIBRARY_TO_ADD_TO_CACHE, path.toString())
            }
            return CacheSupport(configuration, resolved, null, base, base, null, target, CompilerOutputKind.STATIC_CACHE,
                    mapOf(library to fingerprint), alreadyFlavored).tryGetImplicitOutput(null)
        }
        val expected = coverageCacheDirectory(base, fingerprint).child(CachedLibraries.getCachedLibraryName(library)).absolutePath
        assertEquals(expected, output(base, false))
        assertEquals(expected, output(coverageCacheDirectory(base, fingerprint), true))
    }

    @Test
    fun `cache metadata preserves ordinary fields without a coverage marker`() {
        val metadata = CacheMetadata(FingerprintHash(Hash128Bits(1uL)), KonanTarget.OHOS_ARM64,
                KonanTarget.OHOS_ARM64, "compiler", null, null, exportsFingerprint = "exports", icSymbolCache = true)
        val writer = java.io.StringWriter()
        CacheMetadataSerializer.serialize(writer, metadata)
        assertFalse(writer.toString().contains("coverageFingerprint"))
        val restored = CacheMetadataSerializer.deserialize(java.io.StringReader(writer.toString()))
        assertEquals(metadata.compilerFingerprint, restored.compilerFingerprint)
        assertEquals(metadata.exportsFingerprint, restored.exportsFingerprint)
        assertEquals(metadata.icSymbolCache, restored.icSymbolCache)
    }

    @Test
    fun `resolved dependency graph uses transitive selected names and leaves unrelated libraries ordinary`() {
        fun library(name: String, vararg dependencies: String): KotlinLibrary {
            val manifest = Properties().apply {
                setProperty("unique_name", name)
                setProperty("depends", dependencies.joinToString(" "))
            }
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KotlinLibrary::class.java)) { proxy, method, args ->
                when (method.name) {
                    "getPath" -> directory.resolve("$name.klib").toPath()
                    "getManifestProperties" -> manifest
                    "equals" -> proxy === args.single()
                    "hashCode" -> System.identityHashCode(proxy)
                    else -> error("Unused: $method")
                }
            } as KotlinLibrary
        }
        val leaf = library("leaf")
        val api = library("api", "leaf")
        val caller = library("caller", "api")
        val stdlib = library("stdlib")
        val libraries = mapOf("leaf" to leaf, "api" to api, "caller" to caller, "stdlib" to stdlib)
        val settings = NativeCoverageCacheSettings(false, emptyList(), listOf(leaf.path.toString()))
        val withUnrelated = NativeCoverageCacheSettings(false, emptyList(),
                listOf(leaf.path.toString(), directory.resolve("unrelated.klib").path))
        assertNotNull(settings.fingerprintFor(caller, libraries))
        assertEquals(settings.fingerprintFor(api, libraries), settings.fingerprintFor(caller, libraries))
        assertNotEquals(settings.fingerprintFor(leaf, libraries), settings.fingerprintFor(caller, libraries))
        assertEquals(settings.fingerprintFor(caller, libraries), withUnrelated.fingerprintFor(caller, libraries))
        assertNull(settings.fingerprintFor(stdlib, libraries))
    }

    @Test
    fun `implicit coverage flavors coexist and concurrent readers do not delete either archive`() {
        val target = KonanTarget.OHOS_ARM64
        val path = directory.resolve("fixture.klib").toPath()
        val manifest = Properties().apply { setProperty("unique_name", "coverage-fixture") }
        val attributes = KlibAttributes::class.java.getDeclaredConstructor().newInstance()
        val library = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KotlinLibrary::class.java)) { proxy, method, args ->
            when (method.name) {
                "getPath" -> path
                "getManifestProperties" -> manifest
                "getAttributes" -> attributes
                "equals" -> proxy === args.single()
                "hashCode" -> System.identityHashCode(proxy)
                else -> error("Unused: $method")
            }
        } as KotlinLibrary
        val base = org.jetbrains.kotlin.konan.file.File(directory.resolve("flavor").path)
        val settings = NativeCoverageCacheSettings(false, emptyList(), listOf(path.toString()))
        val fingerprint = assertNotNull(settings.fingerprintFor(path.toString(), emptyList()))
        val binaryName = "${CompilerOutputKind.STATIC_CACHE.prefix(target)}${CachedLibraries.getCachedLibraryName(library)}${CompilerOutputKind.STATIC_CACHE.suffix(target)}"
        fun writeCache(fingerprint: String?): File {
            val variant = coverageCacheDirectory(base, fingerprint)
            val cache = File(variant.absolutePath, CachedLibraries.getCachedLibraryName(library)).apply { mkdirs() }
            cache.resolve("bin").mkdirs()
            cache.resolve("bin/$binaryName").writeText("archive:$fingerprint")
            cache.resolve(CachedLibraries.METADATA_FILE_NAME).writer().use {
                CacheMetadataSerializer.serialize(it, CacheMetadata(FingerprintHash(Hash128Bits(1uL)), target, target,
                        "compiler", null, null))
            }
            return cache
        }
        val ordinary = writeCache(null)
        fun select(expected: String?) = CachedLibraries(
                CompilerConfiguration.create(), target, listOf(library), emptyMap(), listOf(base), base, emptyList(), null,
                expected?.let { mapOf(library to it) }.orEmpty(),
        ).getLibraryCache(library)
        assertNull(select(fingerprint), "Missing covered flavor must not fall back to the ordinary archive")
        assertNotNull(select(null))
        val covered = writeCache(fingerprint)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val readers = listOf<String?>(null, fingerprint).map { expected ->
                pool.submit(java.util.concurrent.Callable {
                    repeat(30) {
                        val cache = assertNotNull(select(expected))
                        assertEquals(if (expected == null) ordinary.path else covered.path, cache.rootDirectory)
                        assertEquals("archive:$expected", File(cache.rootDirectory, "bin/$binaryName").readText())
                    }
                })
            }
            readers.forEach { it.get() }
        } finally { pool.shutdownNow() }
        assertEquals("archive:null", ordinary.resolve("bin/$binaryName").readText())
        assertEquals("archive:$fingerprint", covered.resolve("bin/$binaryName").readText())
    }
    @TempDir
    lateinit var directory: File

    @Test
    fun `variants depend on own instrumentation and covered transitive dependencies only`() {
        val ordinary = NativeCoverageCacheSettings(false, emptyList(), emptyList())
        val selected = NativeCoverageCacheSettings(false, emptyList(), listOf("inline.klib", "unrelated.klib"))
        val same = NativeCoverageCacheSettings(false, emptyList(), listOf("inline.klib"))
        val dependencies = listOf("inline.klib" to "inline-api", "stdlib" to "stdlib")
        assertNull(ordinary.fingerprintFor("main.klib", dependencies))
        assertNull(selected.fingerprintFor("stdlib", emptyList()))
        assertEquals(selected.fingerprintFor("main.klib", dependencies), same.fingerprintFor("main.klib", dependencies))
        assertNotNull(selected.fingerprintFor("main.klib", dependencies))
        assertNotEquals(selected.fingerprintFor("main.klib", dependencies),
                selected.fingerprintFor("inline.klib", emptyList()))
        assertEquals(selected.fingerprintFor("main.klib", dependencies),
                selected.fingerprintFor("main.klib", dependencies.reversed() + dependencies))
    }

    @Test
    fun `identical scopes in different checkouts share variants without absolute paths`() {
        fun variant(root: String, source: Boolean): String? {
            val settings = NativeCoverageCacheSettings(source, listOf("$root/main.klib"), listOf("$root/api.klib"))
            return settings.fingerprintFor("$root/main.klib", listOf("$root/api.klib" to "api"))
        }
        assertEquals(variant("/checkout/a", true), variant("/other/b", true))
        assertNotEquals(variant("/checkout/a", true), variant("/checkout/a", false))
    }

    @Test
    fun `cache subcompilations preserve scope identity and instrument only selected libraries`() {
        val settings = NativeCoverageCacheSettings(true, listOf("main.klib"), listOf("dependency.klib"))
        for (path in listOf("main.klib", "dependency.klib", "other.klib", "stdlib")) {
            val configuration = CompilerConfiguration.create()
            settings.configureCache(configuration, path)
            assertSame(settings, configuration[NativeCoverageCacheSettings.KEY])
            assertFalse(configuration.coverageEnabled)
            assertEquals(if (path in listOf("main.klib", "dependency.klib")) listOf(path) else emptyList(), configuration.librariesToCover)
        }
    }

    @Test
    fun `cache callers retain coverage of selected inline dependencies without opting in other libraries`() {
        val settings = NativeCoverageCacheSettings(true, listOf("main.klib"), listOf("inline.klib", "unrelated.klib"))
        val configuration = CompilerConfiguration.create()
        settings.configureCache(configuration, "main.klib", listOf("inline.klib", "stdlib", "other.klib"))
        assertEquals(listOf("main.klib", "inline.klib"), configuration.librariesToCover)
        assertFalse(configuration.coverageEnabled)
        assertSame(settings, configuration[NativeCoverageCacheSettings.KEY])
        val unselectedCaller = CompilerConfiguration.create()
        settings.configureCache(unselectedCaller, "other.klib", listOf("inline.klib", "stdlib"))
        assertEquals(listOf("inline.klib"), unselectedCaller.librariesToCover)
    }

    @Test
    fun `debug and optimized base flavors compose with per-library coverage and sanitizer`() {
        val disposable = Disposer.newDisposable()
        try {
            fun config(optimized: Boolean, scope: NativeCoverageCacheSettings, sanitized: Boolean = false): NativeSecondStageCompilationConfig {
                val arguments = K2NativeCompilerArguments().apply {
                    kotlinHome = findKonanHome()
                    target = "ohos_arm64"
                    produce = "dynamic"
                    debug = !optimized
                    optimization = optimized
                    coverage = scope.coverSources
                    nostdlib = true
                    nodefaultlibs = true
                    incrementalCacheDir = directory.path
                    binaryOptions = arrayOf("enableReleaseBinaryCache=true") +
                            if (sanitized) arrayOf("sanitizer=address") else emptyArray()
                }
                val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                    phaseConfig = PhaseConfig()
                    languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                    setupFromArguments(arguments)
                    put(NativeCoverageCacheSettings.KEY, scope)
                }
                return NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
            }
            for (optimized in listOf(false, true)) {
                val ordinary = config(optimized, NativeCoverageCacheSettings(false, emptyList(), emptyList()))
                val scope = NativeCoverageCacheSettings(true, listOf("main.klib"), emptyList())
                val covered = config(optimized, scope)
                val repeated = config(optimized, scope)
                assertNull(covered.ignoreCacheReason)
                assertEquals(ordinary.systemCacheDirectory, covered.systemCacheDirectory)
                assertEquals(ordinary.autoCacheDirectory, covered.autoCacheDirectory)
                assertEquals(ordinary.incrementalCacheDirectory, covered.incrementalCacheDirectory)
                assertEquals(covered.systemCacheDirectory, repeated.systemCacheDirectory)
                assertEquals(covered.autoCacheDirectory, repeated.autoCacheDirectory)
                assertEquals(covered.incrementalCacheDirectory, repeated.incrementalCacheDirectory)
                val fingerprint = assertNotNull(scope.fingerprintFor("main.klib", emptyList()))
                val plainRoot = ordinary.incrementalCacheDirectory!!
                val instrumentedRoot = coverageCacheDirectory(covered.incrementalCacheDirectory!!, fingerprint)
                assertNotEquals(plainRoot, instrumentedRoot)
                assertEquals(instrumentedRoot, coverageCacheDirectory(repeated.incrementalCacheDirectory!!, fingerprint))
                val sanitized = config(optimized, scope, sanitized = true)
                assertNotNull(sanitized.sanitizer)
                assertTrue(sanitized.incrementalCacheDirectory!!.absolutePath.contains("sanitizerADDRESS"))
                val combined = coverageCacheDirectory(sanitized.incrementalCacheDirectory, fingerprint)
                assertNotEquals(combined, instrumentedRoot)
                assertNotEquals(combined, sanitized.incrementalCacheDirectory)
                assertTrue(combined.absolutePath.contains("-coverage-"))
            }
        } finally {
            Disposer.dispose(disposable)
        }
    }

    @Test
    fun `explicit cached artifacts honor user paths without coverage metadata`() {
        val target = KonanTarget.OHOS_ARM64
        val path = directory.resolve("fixture.klib").toPath()
        val manifest = Properties().apply { setProperty("unique_name", "coverage-fixture") }
        val attributes = KlibAttributes::class.java.getDeclaredConstructor().newInstance()
        val library = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KotlinLibrary::class.java)) { proxy, method, args ->
            when (method.name) {
                "getPath" -> path
                "getManifestProperties" -> manifest
                "getAttributes" -> attributes
                "equals" -> proxy === args.single()
                "hashCode" -> System.identityHashCode(proxy)
                else -> error("Unused: $method")
            }
        } as KotlinLibrary
        val cache = directory.resolve("cache").apply { mkdirs() }
        val name = CachedLibraries.getCachedLibraryName(library)
        cache.resolve("bin").mkdirs()
        cache.resolve("bin/${CompilerOutputKind.STATIC_CACHE.prefix(target)}$name${CompilerOutputKind.STATIC_CACHE.suffix(target)}").writeText("")
        fun writeMetadata() {
            cache.resolve(CachedLibraries.METADATA_FILE_NAME).writer().use {
                CacheMetadataSerializer.serialize(it, CacheMetadata(FingerprintHash(Hash128Bits(1uL)), target, target,
                        "compiler", null, null))
            }
        }
        fun select(fingerprint: String?) = CachedLibraries(
                CompilerConfiguration.create(), target, listOf(library), mapOf(library to cache.path),
                emptyList(), org.jetbrains.kotlin.konan.file.File(directory.path), emptyList(), null,
                fingerprint?.let { mapOf(library to it) }.orEmpty(),
        ).getLibraryCache(library)
        writeMetadata() // Legacy/non-instrumented cache.
        assertTrue(cache.resolve(CachedLibraries.METADATA_FILE_NAME).delete())
        assertNotNull(select(null)) // Old ordinary caches without a coverage marker remain usable.
        assertNotNull(select("coverage-a"))
        writeMetadata()
        assertNotNull(select("coverage-a"))
        assertNotNull(select("coverage-a")) // Same artifact can be reused repeatedly.
        assertNotNull(select(null))
        assertNotNull(select("coverage-b"))
        val metadata = cache.resolve(CachedLibraries.METADATA_FILE_NAME).reader().use(CacheMetadataSerializer::deserialize)
        assertEquals("compiler", metadata.compilerFingerprint)
        assertTrue(cache.exists(), "Explicit cache selection must not remove the supplied archive")
    }
}
