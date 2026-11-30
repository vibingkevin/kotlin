/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.native.interop.indexer

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HeaderToIdMapperTests : IndexerTests() {

    @Test
    fun testRelativeIdForHeaderUnderSysroot() {
        val files = TempFiles("headerToIdRelative")
        val header = files.file("include/foo.h", "// foo")

        val mapper = HeaderToIdMapper(listOf(files.directory.absolutePath))
        assertEquals(HeaderId("include/foo.h"), mapper.getHeaderId(header.absolutePath))
    }

    @Test
    fun testFirstMatchingSysrootWins() {
        val files = TempFiles("headerToIdFirstWins")
        val nested = File(files.directory, "nested").also { it.mkdirs() }
        val header = File(nested, "bar.h").also { it.writeText("// bar") }

        val mapper = HeaderToIdMapper(listOf(files.directory.absolutePath, nested.absolutePath))
        assertEquals(HeaderId("nested/bar.h"), mapper.getHeaderId(header.absolutePath))
    }

    @Test
    fun testOutsideSysrootsUsesContentHash() {
        val sysroot = TempFiles("headerToIdSysroot")
        val outside = TempFiles("headerToIdOutside")
        val header = outside.file("baz.h", "// baz unique")

        val mapper = HeaderToIdMapper(listOf(sysroot.directory.absolutePath))
        val id = mapper.getHeaderId(header.absolutePath)
        assertEquals(HeaderId(headerContentsHash(header.absolutePath)), id)
        assertNotEquals("baz.h", id.value)
    }

    @Test
    fun testDuplicateSysrootPathsAreDeduplicated() {
        val files = TempFiles("headerToIdDup")
        val header = files.file("dup.h", "// dup")

        val mapper = HeaderToIdMapper(listOf(files.directory.absolutePath, files.directory.absolutePath))
        assertEquals(HeaderId("dup.h"), mapper.getHeaderId(header.absolutePath))
    }
}
