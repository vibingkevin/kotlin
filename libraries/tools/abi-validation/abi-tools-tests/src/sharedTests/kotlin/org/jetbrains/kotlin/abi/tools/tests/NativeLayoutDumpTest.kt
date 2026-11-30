/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abi.tools.tests

import java.io.File
import org.jetbrains.kotlin.abi.tools.KlibTarget
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeLayoutDumpTest {
    private fun sample(target: String, size: Int): String = """
        // Klib ABI Dump
        // Targets: [$target]
        // Rendering settings:
        // - Signature version: 2
        // - Show manifest properties: true
        // - Show declarations: true

        // Library unique name: <test>
        final class platform.test/Struct { // platform.test/Struct|null[100] /* native-layout: CStruct.VarType(align=8, size=$size) */
            final val field // platform.test/Struct.field|{}field[100]
                final fun <get-field>(): kotlin/Int // platform.test/Struct.field.<get-field>|<get-field>(){}[100] /* native-layout: CStruct.MemberAt(offset=8) */
        }
    """.trimIndent() + "\n"

    @Test
    fun extractionPreservesOriginalMetadataPackageNamesAfterRelocation() {
        val fixture = File("src/sharedTests/resources/precompiled/klib/layout.klib")
        val dump = AbiToolsImpl.extractKlibAbi(fixture, KlibTarget("ohosArm64"))
        val text = dump.print(StringBuilder()).toString()
        assertTrue(text.contains("native-layout: CStruct.VarType(align=8, size=16)"), text)
        assertTrue(text.contains("native-layout: CStruct.MemberAt(offset=8)"), text)
    }

    @Test
    fun layoutSurvivesLoadPrintAndCopy() {
        val source = sample("ohosArm64", 16)
        val dump = AbiToolsImpl.loadKlibDump(source)
        assertEquals(source, dump.print(StringBuilder()).toString())
        assertEquals(source, dump.copy().print(StringBuilder()).toString())
    }

    @Test
    fun targetSpecificLayoutSurvivesMergeReloadRetainAndReplace() {
        val arm = sample("ohosArm64", 16)
        val x64 = sample("ohosX64", 24)
        val merged = AbiToolsImpl.loadKlibDump(arm)
        merged.merge(AbiToolsImpl.loadKlibDump(x64))
        val text = merged.print(StringBuilder()).toString()
        assertTrue(text.contains("size=16"))
        assertTrue(text.contains("size=24"))
        assertTrue(text.contains("CStruct.MemberAt(offset=8)"))
        val reloaded = AbiToolsImpl.loadKlibDump(text)
        val retained = reloaded.copy()
        retained.retain(listOf(KlibTarget("ohosArm64")))
        assertEquals(arm, retained.print(StringBuilder()).toString())
        reloaded.replace(AbiToolsImpl.loadKlibDump(sample("ohosX64", 32)))
        val replaced = reloaded.print(StringBuilder()).toString()
        assertTrue(replaced.contains("size=16"))
        assertTrue(replaced.contains("size=32"))
        assertFalse(replaced.contains("size=24"))
    }
}
