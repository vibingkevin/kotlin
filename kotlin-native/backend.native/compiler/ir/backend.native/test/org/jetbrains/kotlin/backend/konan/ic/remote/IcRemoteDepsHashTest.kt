/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.jetbrains.kotlin.backend.konan.CachedLibraries
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class IcRemoteDepsHashTest {
    private fun resolver(vararg entries: Pair<Pair<String, String?>, String>) =
            IcRemoteFingerprintResolver { lib, file ->
                entries.toMap()[lib to file]
            }

    @Test
    fun `empty deps yield stable non-null hash`() {
        val hash = IcRemoteDepsHash.compute(emptyList(), resolver())
        assertNotNull(hash)
        assertEquals(hash, IcRemoteDepsHash.compute(emptyList(), resolver()))
    }

    @Test
    fun `weak edges are ignored`() {
        val fp = resolver("lib" to "A.kt" to "fpA", "lib" to "B.kt" to "fpB")
        val withWeak = IcRemoteDepsHash.compute(listOf("lib|A.kt", "lib|B.kt@weak"), fp)
        val withoutWeak = IcRemoteDepsHash.compute(listOf("lib|A.kt"), fp)
        assertEquals(withoutWeak, withWeak)
    }

    @Test
    fun `dependency fingerprint change moves depsHash`() {
        val edges = listOf("lib|A.kt", "other|")
        val before = IcRemoteDepsHash.compute(
                edges,
                resolver("lib" to "A.kt" to "fpA", "other" to null to "libFp1"),
        )
        val after = IcRemoteDepsHash.compute(
                edges,
                resolver("lib" to "A.kt" to "fpA", "other" to null to "libFp2"),
        )
        assertNotNull(before)
        assertNotNull(after)
        assertNotEquals(before, after)
    }

    @Test
    fun `edge order does not affect depsHash`() {
        val fp = resolver("lib" to "A.kt" to "a", "lib" to "B.kt" to "b")
        val h1 = IcRemoteDepsHash.compute(listOf("lib|A.kt", "lib|B.kt"), fp)
        val h2 = IcRemoteDepsHash.compute(listOf("lib|B.kt", "lib|A.kt"), fp)
        assertEquals(h1, h2)
    }

    @Test
    fun `unresolved fingerprint yields null`() {
        assertNull(IcRemoteDepsHash.compute(listOf("missing|A.kt"), resolver()))
    }

    @Test
    fun `matchesCurrentWorld accepts recorded hash and rejects moved dependency`(@TempDir dir: Path) {
        val unitDir = dir.toFile()
        val bin = dir.resolve(CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME).createDirectories()
        bin.resolve(CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME).writeText("lib|A.kt\n")
        val world1 = resolver("lib" to "A.kt" to "fp1")
        val hash = IcRemoteDepsHash.compute(listOf("lib|A.kt"), world1)!!
        IcRemoteDepsHash.writeIntoUnit(unitDir, hash)
        assertTrue(IcRemoteDepsHash.matchesCurrentWorld(unitDir, world1))
        assertFalse(IcRemoteDepsHash.matchesCurrentWorld(unitDir, resolver("lib" to "A.kt" to "fp2")))
    }

    @Test
    fun `matchesCurrentWorld rejects missing recorded hash`(@TempDir dir: Path) {
        val unitDir = dir.toFile()
        val bin = dir.resolve(CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME).createDirectories()
        bin.resolve(CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME).writeText("lib|A.kt\n")
        assertFalse(IcRemoteDepsHash.matchesCurrentWorld(unitDir, resolver("lib" to "A.kt" to "fp1")))
    }

    @Test
    fun `recordIntoUnit writes deps hash file`(@TempDir dir: Path) {
        val unitDir = dir.toFile()
        val bin = dir.resolve(CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME).createDirectories()
        bin.resolve(CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME).writeText("lib|A.kt\n")
        assertTrue(IcRemoteDepsHash.recordIntoUnit(unitDir, resolver("lib" to "A.kt" to "fp1")))
        val recorded = IcRemoteDepsHash.readFromUnit(unitDir)
        assertEquals(IcRemoteDepsHash.compute(listOf("lib|A.kt"), resolver("lib" to "A.kt" to "fp1")), recorded)
    }

    @Test
    fun `recordIntoUnit returns false without bitcode deps`(@TempDir dir: Path) {
        assertFalse(IcRemoteDepsHash.recordIntoUnit(dir.toFile(), resolver()))
    }

    @Test
    fun `compute rejects malformed dependency line`() {
        assertNull(IcRemoteDepsHash.compute(listOf("no-delimiter"), resolver()))
    }
}
