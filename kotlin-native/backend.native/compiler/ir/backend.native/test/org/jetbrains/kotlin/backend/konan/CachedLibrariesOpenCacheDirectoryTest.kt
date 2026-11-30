/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.loader.KlibLoader
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes

class CachedLibrariesOpenCacheDirectoryTest {
    private fun library(path: Path, name: String): KotlinLibrary {
        val manifest = Files.createDirectories(path.resolve("default")).resolve("manifest")
        Files.write(
            manifest,
            "unique_name=$name\nabi_version=2.2.0\nbuiltins_platform=NATIVE\ndepends=\n".toByteArray(),
        )
        return KlibLoader { libraryPaths(path) }.load().librariesStdlibFirst.single()
    }

    @Test
    fun `returns null for missing or empty directory`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "demo")
        assertNull(CachedLibraries.openCacheDirectory(KonanTarget.OHOS_ARM64, lib, File(dir.resolve("missing").toString())))
        val empty = dir.resolve("empty").createDirectories()
        assertNull(CachedLibraries.openCacheDirectory(KonanTarget.OHOS_ARM64, lib, File(empty.toString())))
    }

    @Test
    fun `opens monolithic static cache directory`(@TempDir dir: Path) {
        val lib = library(dir.resolve("klib"), "demo")
        val cacheRoot = dir.resolve("demo-cache").createDirectories()
        val bin = cacheRoot.resolve(CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME).createDirectories()
        val baseName = CachedLibraries.getCachedLibraryName(lib)
        val artifact = "${CompilerOutputKind.STATIC_CACHE.prefix(KonanTarget.OHOS_ARM64)}$baseName${CompilerOutputKind.STATIC_CACHE.suffix(KonanTarget.OHOS_ARM64)}"
        bin.resolve(artifact).writeBytes(byteArrayOf(1))
        val opened = CachedLibraries.openCacheDirectory(KonanTarget.OHOS_ARM64, lib, File(cacheRoot.toString()))
        assertNotNull(opened)
        assertTrue(opened is CachedLibraries.Cache.Monolithic)
    }
}
