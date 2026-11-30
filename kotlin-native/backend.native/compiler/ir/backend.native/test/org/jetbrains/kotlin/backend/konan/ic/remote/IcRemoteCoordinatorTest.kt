/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import com.sun.net.httpserver.HttpServer
import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.konan.CachedLibraries
import org.jetbrains.kotlin.backend.konan.NativeSecondStageCompilationConfig
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
import org.jetbrains.kotlin.backend.konan.setupFromArguments
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.config.icRemoteNamespace
import org.jetbrains.kotlin.konan.config.icRemotePush
import org.jetbrains.kotlin.konan.config.icRemoteUrl
import org.jetbrains.kotlin.konan.file.File as KonanFile
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.loader.KlibLoader
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class IcRemoteCoordinatorTest {
    private lateinit var server: HttpServer
    private lateinit var baseUri: URI
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private var namespaceProbeCode: Int = 200
    private lateinit var disposable: com.intellij.openapi.Disposable
    private var createdCompilerFingerprint = false

    @BeforeEach
    fun startServer() {
        disposable = Disposer.newDisposable()
        objects.clear()
        namespaceProbeCode = 200
        ensureCompilerFingerprint()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            // Strip the /kotlin-ic/ servlet root so tests can address objects by relative path.
            val path = exchange.requestURI.path.removePrefix("/").removePrefix("kotlin-ic/").trimStart('/')
            when (exchange.requestMethod) {
                "GET" -> {
                    if (path == "default/" || path == "ns/" || path.endsWith("/default/") || path.endsWith("/ns/") ||
                        path == "default" || path == "ns"
                    ) {
                        exchange.sendResponseHeaders(namespaceProbeCode, -1)
                        exchange.close()
                        return@createContext
                    }
                    val body = objects[path]
                    if (body == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        exchange.sendResponseHeaders(200, body.size.toLong())
                        exchange.responseBody.use { it.write(body) }
                    }
                    exchange.close()
                }
                "PUT" -> {
                    val bytes = exchange.requestBody.readBytes()
                    objects[path] = bytes
                    exchange.sendResponseHeaders(201, -1)
                    exchange.close()
                }
                else -> {
                    exchange.sendResponseHeaders(405, -1)
                    exchange.close()
                }
            }
        }
        server.start()
        baseUri = URI("http://127.0.0.1:${server.address.port}/kotlin-ic/")
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
        Disposer.dispose(disposable)
        if (createdCompilerFingerprint) {
            File(findKonanHome(), "konan/compiler.fingerprint").delete()
            createdCompilerFingerprint = false
        }
    }

    private fun ensureCompilerFingerprint() {
        val file = File(findKonanHome(), "konan/compiler.fingerprint")
        if (!file.exists()) {
            file.parentFile.mkdirs()
            file.writeText("test-compiler-fingerprint")
            createdCompilerFingerprint = true
        }
    }

    private fun fingerprint(value: String = "0.0") = FingerprintHash.fromString(value)!!

    private fun settings(
        isPull: Boolean = true,
        isPush: Boolean = true,
        namespace: String = "default",
    ) = IcRemoteSettings(
        baseUri = baseUri,
        namespace = namespace,
        compilerFingerprint = "cfp",
        flavor = "debug",
        binaryName = "app",
        isPull = isPull,
        isPush = isPush,
        readToken = null,
        writeToken = null,
    )

    private fun configuration() = CompilerConfiguration.create(messageCollector = MessageCollector.NONE)

    private fun config(): NativeSecondStageCompilationConfig {
        val arguments = K2NativeCompilerArguments().apply {
            kotlinHome = findKonanHome()
            target = KonanTarget.OHOS_ARM64.name
            produce = "program"
            nostdlib = true
            nodefaultlibs = true
            overrideKonanProperties = arrayOf(
                "targetToolchain.host-${KonanTarget.OHOS_ARM64.name}=/tmp/ic-remote-test-toolchain",
                "llvmHome.host-${KonanTarget.OHOS_ARM64.name}=/tmp/ic-remote-test-llvm",
                "llvmHome.host=/tmp/ic-remote-test-llvm",
            )
        }
        val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
            phaseConfig = PhaseConfig()
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
            setupFromArguments(arguments)
        }
        return NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
    }

    private fun coordinator(
        isPush: Boolean = true,
        isPull: Boolean = true,
    ): IcRemoteCoordinator {
        val s = settings(isPull = isPull, isPush = isPush)
        return IcRemoteCoordinator(s, IcRemoteHttp(s, configuration()), config())
    }

    private fun writeUnit(
        unitDir: File,
        hash: FingerprintHash,
        depsLine: String = "lib|A.kt",
        depsFp: String = "fpA",
    ) {
        unitDir.mkdirs()
        val metadata = CacheMetadata(
            hash = hash,
            host = KonanTarget.MACOS_ARM64,
            target = KonanTarget.OHOS_ARM64,
            compilerFingerprint = "cfp",
            runtimeFingerprint = null,
            dependenciesFingerprint = null,
        )
        unitDir.resolve(CachedLibraries.METADATA_FILE_NAME).bufferedWriter().use {
            CacheMetadataSerializer.serialize(it, metadata)
        }
        val bin = unitDir.resolve(CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME).also { it.mkdirs() }
        bin.resolve(CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME).writeText("$depsLine\n")
        bin.resolve("payload.bin").writeBytes(byteArrayOf(1, 2, 3))
        val resolver = IcRemoteFingerprintResolver { lib, file ->
            if (lib == "lib" && file == "A.kt") depsFp else null
        }
        assertTrue(IcRemoteDepsHash.recordIntoUnit(unitDir, resolver))
    }

    private fun packUnitToObjectStore(
        settings: IcRemoteSettings,
        libraryCacheDirName: String,
        fileId: String,
        hash: FingerprintHash,
        unitDir: File,
    ) {
        val objectPath = IcRemotePaths.perFileObjectPath(settings, libraryCacheDirName, fileId, hash.toString())
        val temp = File.createTempFile("unit-", ".tgz")
        try {
            IcRemoteTar.pack(unitDir, temp)
            objects[objectPath] = temp.readBytes()
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `tryPullPerFileUnits returns empty for empty request`(@TempDir dir: Path) {
        val pulled = coordinator().tryPullPerFileUnits(
            libraryCacheDirName = "lib-per-file-cache",
            units = emptyList(),
            perFileCacheDir = dir.toFile(),
            fingerprints = IcRemoteFingerprintResolver { _, _ -> null },
        )
        assertTrue(pulled.isEmpty())
    }

    @Test
    fun `tryPullPerFileUnits materializes matching unit`(@TempDir dir: Path) {
        val hash = fingerprint()
        // Avoid '/' in fileId: URI path decoding would turn %2F into '/' and miss the stored object.
        val fileId = "pkg.File.kt"
        val libDirName = "org.example-lib-per-file-cache"
        val unitSrc = dir.resolve("src-unit").toFile()
        writeUnit(unitSrc, hash)
        packUnitToObjectStore(settings(), libDirName, fileId, hash, unitSrc)

        val cacheRoot = dir.resolve("cache").createDirectories().toFile()
        val pulled = coordinator().tryPullPerFileUnits(
            libraryCacheDirName = libDirName,
            units = listOf(fileId to hash),
            perFileCacheDir = cacheRoot,
            fingerprints = IcRemoteFingerprintResolver { lib, file ->
                if (lib == "lib" && file == "A.kt") "fpA" else null
            },
        )
        assertEquals(setOf(fileId), pulled)
        assertTrue(File(cacheRoot, "$fileId/${CachedLibraries.METADATA_FILE_NAME}").isFile)
    }

    @Test
    fun `tryPullPerFileUnits counts miss when object absent`(@TempDir dir: Path) {
        val pulled = coordinator().tryPullPerFileUnits(
            libraryCacheDirName = "lib-per-file-cache",
            units = listOf("missing.kt" to fingerprint()),
            perFileCacheDir = dir.toFile(),
            fingerprints = IcRemoteFingerprintResolver { _, _ -> "fp" },
        )
        assertTrue(pulled.isEmpty())
    }

    @Test
    fun `tryPullPerFileUnits rejects mismatched metadata hash`(@TempDir dir: Path) {
        val stored = fingerprint("0.0")
        val requested = fingerprint("1.0")
        val fileId = "pkg.File.kt"
        val libDirName = "lib-per-file-cache"
        val unitSrc = dir.resolve("src-unit").toFile()
        writeUnit(unitSrc, stored)
        packUnitToObjectStore(settings(), libDirName, fileId, requested, unitSrc)

        val pulled = coordinator().tryPullPerFileUnits(
            libraryCacheDirName = libDirName,
            units = listOf(fileId to requested),
            perFileCacheDir = dir.resolve("cache").createDirectories().toFile(),
            fingerprints = IcRemoteFingerprintResolver { lib, file ->
                if (lib == "lib" && file == "A.kt") "fpA" else null
            },
        )
        assertTrue(pulled.isEmpty())
        assertFalse(dir.resolve("cache/$fileId").toFile().exists())
    }

    @Test
    fun `tryPullPerFileUnits rejects stale dependency hash`(@TempDir dir: Path) {
        val hash = fingerprint()
        val fileId = "pkg.File.kt"
        val libDirName = "lib-per-file-cache"
        val unitSrc = dir.resolve("src-unit").toFile()
        writeUnit(unitSrc, hash, depsFp = "fp-old")
        packUnitToObjectStore(settings(), libDirName, fileId, hash, unitSrc)

        val pulled = coordinator().tryPullPerFileUnits(
            libraryCacheDirName = libDirName,
            units = listOf(fileId to hash),
            perFileCacheDir = dir.resolve("cache").createDirectories().toFile(),
            fingerprints = IcRemoteFingerprintResolver { lib, file ->
                if (lib == "lib" && file == "A.kt") "fp-new" else null
            },
        )
        assertTrue(pulled.isEmpty())
    }

    @Test
    fun `pushPerFileUnit uploads when push enabled`(@TempDir dir: Path) {
        val hash = fingerprint()
        val fileId = "pkg.File.kt"
        val libDirName = "lib-per-file-cache"
        val unitDir = dir.resolve("unit").toFile()
        writeUnit(unitDir, hash)
        val objectPath = IcRemotePaths.perFileObjectPath(settings(), libDirName, fileId, hash.toString())

        coordinator(isPush = true).pushPerFileUnit(
            libraryCacheDirName = libDirName,
            fileId = fileId,
            fingerprint = hash,
            unitDir = unitDir,
            fingerprints = IcRemoteFingerprintResolver { lib, file ->
                if (lib == "lib" && file == "A.kt") "fpA" else null
            },
        )
        assertTrue(objects.containsKey(objectPath), "uploaded keys=${objects.keys}")
    }

    @Test
    fun `pushPerFileUnit is no-op when push disabled`(@TempDir dir: Path) {
        val hash = fingerprint()
        val fileId = "pkg.File.kt"
        val libDirName = "lib-per-file-cache"
        val unitDir = dir.resolve("unit").toFile()
        writeUnit(unitDir, hash)
        val objectPath = IcRemotePaths.perFileObjectPath(settings(), libDirName, fileId, hash.toString())

        coordinator(isPush = false).pushPerFileUnit(
            libraryCacheDirName = libDirName,
            fileId = fileId,
            fingerprint = hash,
            unitDir = unitDir,
            fingerprints = IcRemoteFingerprintResolver { lib, file ->
                if (lib == "lib" && file == "A.kt") "fpA" else null
            },
        )
        assertFalse(objects.containsKey(objectPath))
    }

    @Test
    fun `tryPullPerKlib returns true when local cache already present`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "demo")
        val cache = KonanFile(dir.resolve("cache/demo/dep/demo-cache").createDirectories().toString())
        cache.child("bin").apply { mkdirs() }.child("payload").writeBytes(byteArrayOf(9))
        assertTrue(coordinator().tryPullPerKlib(lib, cache))
        assertTrue(objects.isEmpty())
    }

    @Test
    fun `tryPullPerKlib downloads and extracts remote cache`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "demo")
        val cachePath = dir.resolve("cache/demo/depHash/demo-cache")
        val cache = KonanFile(cachePath.toString())
        val packed = dir.resolve("packed").createDirectories()
        packed.resolve("bin").createDirectories().resolve("a.bin").writeText("ok")
        val objectPath = IcRemotePaths.perKlibObjectPath(settings(), "demo", "depHash")
        val temp = dir.resolve("remote.tgz").toFile()
        IcRemoteTar.pack(packed.toFile(), temp)
        objects[objectPath] = temp.readBytes()

        assertTrue(coordinator().tryPullPerKlib(lib, cache))
        assertTrue(cachePath.resolve("bin/a.bin").toFile().isFile)
    }

    @Test
    fun `pushIcMonolithic is no-op when push disabled`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "cinterop")
        val cacheDir = dir.resolve("cinterop-cache").createDirectories().toFile().also {
            it.resolve("bin").mkdirs()
            it.resolve("bin/x.bin").writeBytes(byteArrayOf(1))
        }
        coordinator(isPush = false).pushIcMonolithic(lib, cacheDir)
        assertTrue(objects.isEmpty())
    }

    @Test
    fun `pushIcMonolithic uploads packed cache`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "cinterop")
        val hash = org.jetbrains.kotlin.backend.common.serialization.SerializedKlibFingerprint(lib.path.toFile()).klibFingerprint
        val cacheDir = dir.resolve("cinterop-cache").createDirectories().toFile().also {
            it.resolve("bin").mkdirs()
            it.resolve("bin/x.bin").writeBytes(byteArrayOf(1))
            it.resolve(CachedLibraries.METADATA_FILE_NAME).bufferedWriter().use { writer ->
                CacheMetadataSerializer.serialize(
                    writer,
                    CacheMetadata(
                        hash = hash,
                        host = KonanTarget.MACOS_ARM64,
                        target = KonanTarget.OHOS_ARM64,
                        compilerFingerprint = "cfp",
                        runtimeFingerprint = null,
                        dependenciesFingerprint = null,
                    ),
                )
            }
        }
        val objectPath = IcRemotePaths.icMonolithicObjectPath(settings(), "cinterop", hash.toString())
        coordinator(isPush = true).pushIcMonolithic(lib, cacheDir)
        assertTrue(objects.containsKey(objectPath))
    }

    @Test
    fun `IcRemoteSettings load returns null without url`(@TempDir dir: Path) {
        val cfg = config()
        assertNull(IcRemoteSettings.load(cfg))
    }

    @Test
    fun `IcRemoteSettings load returns null when namespace unreachable`(@TempDir dir: Path) {
        namespaceProbeCode = 404
        val cfg = config()
        cfg.configuration.icRemoteUrl = baseUri.toString()
        cfg.configuration.icRemotePush = false
        assertNull(IcRemoteSettings.load(cfg))
    }

    @Test
    fun `IcRemoteSettings load enables pull when namespace reachable`(@TempDir dir: Path) {
        namespaceProbeCode = 200
        val cfg = config()
        cfg.configuration.icRemoteUrl = baseUri.toString()
        cfg.configuration.icRemoteNamespace = "default"
        cfg.configuration.icRemotePush = true
        val loaded = IcRemoteSettings.load(cfg)
        assertEquals(true, loaded?.isPull)
        assertEquals(true, loaded?.isPush)
        assertEquals("default", loaded?.namespace)
    }

    @Test
    fun `create returns coordinator when remote is reachable`() {
        namespaceProbeCode = 200
        val cfg = config()
        cfg.configuration.icRemoteUrl = baseUri.toString()
        cfg.configuration.icRemotePush = true
        assertNotNull(IcRemoteCoordinator.create(cfg))
    }

    private fun library(path: Path, name: String): KotlinLibrary {
        val manifest = Files.createDirectories(path.resolve("default")).resolve("manifest")
        Files.write(
            manifest,
            "unique_name=$name\nabi_version=2.2.0\nbuiltins_platform=NATIVE\ndepends=\n".toByteArray(),
        )
        return KlibLoader { libraryPaths(path) }.load().librariesStdlibFirst.single()
    }
}
