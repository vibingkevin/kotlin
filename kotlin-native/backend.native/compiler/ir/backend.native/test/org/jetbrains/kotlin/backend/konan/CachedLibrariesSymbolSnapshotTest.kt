/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CachedLibrariesSymbolSnapshotTest {
    private val fileKey = CacheSymbolDependencies.FileKey("library", "A.kt")

    private fun perFileCache(
            root: Path,
            vararg files: Pair<String, (Path) -> Unit>,
    ): CachedLibraries.Cache.PerFile {
        val cacheRoot = root.resolve("cache")
        val fileDirs = files.map { entry ->
            val fileId = entry.first
            val writeSymbolDeps = entry.second
            val fileDir = cacheRoot.resolve(fileId)
            Files.createDirectories(fileDir.resolve("bin"))
            writeSymbolDeps(fileDir.resolve("bin").resolve(CacheSymbolDependencies.FILE_NAME))
            File(fileDir.toString())
        }
        return CachedLibraries.Cache.PerFile(
                KonanTarget.OHOS_ARM64,
                CachedLibraries.Kind.STATIC,
                cacheRoot.toString(),
                fileDirs,
                complete = true,
        )
    }

    @Test
    fun `getSymbolSnapshot returns a valid sidecar`(@TempDir directory: Path) {
        val fileId = "pkg.A.abc"
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(fileKey to mapOf("x" to "Int()")), "exports-v1:test")
        val cache = perFileCache(directory, fileId to { path ->
            CacheSymbolDependencies.write(path, snapshot)
        })
        assertEquals(snapshot, cache.getSymbolSnapshot(fileId))
    }

    @Test
    fun `getSymbolSnapshot returns null for a missing sidecar`(@TempDir directory: Path) {
        val fileId = "pkg.B.def"
        val cache = perFileCache(directory, fileId to { })
        assertNull(cache.getSymbolSnapshot(fileId))
    }

    @Test
    fun `getSymbolSnapshot returns null for a corrupt sidecar`(@TempDir directory: Path) {
        val fileId = "pkg.C.ghi"
        val cache = perFileCache(directory, fileId to { path ->
            CacheSymbolDependencies.write(
                    path,
                    CacheSymbolDependencies.Snapshot(mapOf(fileKey to mapOf("x" to "Int()")), "exports-v1:test"),
            )
            Files.write(path, byteArrayOf(0, 1, 2, 3))
        })
        assertNull(cache.getSymbolSnapshot(fileId))
    }

    @Test
    fun `getSymbolSnapshot returns null for an unknown file id`(@TempDir directory: Path) {
        val fileId = "pkg.D.jkl"
        val cache = perFileCache(directory, fileId to { path ->
            CacheSymbolDependencies.write(
                    path,
                    CacheSymbolDependencies.Snapshot(mapOf(fileKey to mapOf("x" to "Int()")), "exports-v1:test"),
            )
        })
        assertNull(cache.getSymbolSnapshot("unknown-file-id"))
    }

    @Test
    fun `getSymbolSnapshot loads only the requested file`(@TempDir directory: Path) {
        val goodId = "pkg.E.one"
        val pendingId = "pkg.E.two"
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(fileKey to mapOf("x" to "Int()")), "exports-v1:test")
        val cache = perFileCache(
                directory,
                goodId to { path -> CacheSymbolDependencies.write(path, snapshot) },
                pendingId to { },
        )
        val pendingSidecar = directory.resolve("cache").resolve(pendingId).resolve("bin")
                .resolve(CacheSymbolDependencies.FILE_NAME)

        assertEquals(snapshot, cache.getSymbolSnapshot(goodId))
        CacheSymbolDependencies.write(pendingSidecar, snapshot)
        assertEquals(snapshot, cache.getSymbolSnapshot(pendingId))
    }

    @Test
    fun `getSymbolSnapshot caches null for the rest of the link round`(@TempDir directory: Path) {
        val fileId = "pkg.F.missing-then-written"
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(fileKey to mapOf("x" to "Int()")), "exports-v1:late")
        val sidecar = directory.resolve("cache").resolve(fileId).resolve("bin")
                .resolve(CacheSymbolDependencies.FILE_NAME)
        val cache = perFileCache(directory, fileId to { })

        assertNull(cache.getSymbolSnapshot(fileId))
        CacheSymbolDependencies.write(sidecar, snapshot)
        assertNull(cache.getSymbolSnapshot(fileId))
    }
}
