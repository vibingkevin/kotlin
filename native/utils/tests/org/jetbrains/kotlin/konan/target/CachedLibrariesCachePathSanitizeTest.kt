/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.konan.target

import org.jetbrains.kotlin.konan.encodeKlibUniqueNameForCachePath
import org.jetbrains.kotlin.konan.monolithicCacheDirectoryName
import org.jetbrains.kotlin.konan.perFileCacheDirectoryName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths

class CachedLibrariesCachePathSanitizeTest {

    @Test
    fun `sample kotlinApp per-file cache directory name on Win host IC`() {
        // Encoded form is path-safe on Windows (raw `:` would throw InvalidPathException).
        assertEquals(
            "com.example@kotlinApp-per-file-cache",
            perFileCacheDirectoryName("com.example:kotlinApp"),
        )
        assertEquals(
            "com.example@kotlinApp-cache",
            monolithicCacheDirectoryName("com.example:kotlinApp"),
        )
    }

    @Test
    fun `only group-artifact separator is encoded not other underscores`() {
        assertNotEquals(
            perFileCacheDirectoryName("a_b:c"),
            perFileCacheDirectoryName("a:b_c"),
        )
        assertEquals("a_b@c-per-file-cache", perFileCacheDirectoryName("a_b:c"))
        assertEquals("a@b_c-per-file-cache", perFileCacheDirectoryName("a:b_c"))
    }

    @Test
    fun `unique names without colon keep stdlib and platform cache dir names`() {
        assertEquals("stdlib", encodeKlibUniqueNameForCachePath("stdlib"))
        assertEquals("stdlib-cache", monolithicCacheDirectoryName("stdlib"))
        assertEquals(
            "org.jetbrains.kotlin.native.platform.Core-cache",
            monolithicCacheDirectoryName("org.jetbrains.kotlin.native.platform.Core"),
        )
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows rejects colon directory and accepts encoded sample name`(@TempDir tempDir: Path) {
        assertThrows(InvalidPathException::class.java) {
            Paths.get("com.example:kotlinApp-per-file-cache")
        }
        val encoded = perFileCacheDirectoryName("com.example:kotlinApp")
        Files.createDirectory(tempDir.resolve(encoded))
        assertEquals("com.example@kotlinApp-per-file-cache", encoded)
    }
}
