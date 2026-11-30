/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import org.jetbrains.kotlin.abi.tools.AbiTools
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OhosAbiWhitelistTest {
    private val memberSignature = "platform.test/Box.call|call(){}[0]"
    private val dump = testDump(OhosAbiGuardConfig.DEFAULT_TARGETS.take(1), """
        final class platform.test/Box { // platform.test/Box|null[0]
            final val value // platform.test/Box.value|{}value[0]
                final fun <get-value>(): kotlin/Int // platform.test/Box.value.<get-value>|<get-value>(){}[0]
            final fun call() // $memberSignature
            final fun keep() // platform.test/Box.keep|keep(){}[0]

            final class Nested { // platform.test/Box.Nested|null[0]
                final fun nested() // platform.test/Box.Nested.nested|nested(){}[0]
            }
        }
        final fun platform.test/outside() // platform.test/outside|outside(){}[0]
    """.trimIndent())

    private fun ignoring(vararg signatures: String) = OhosAbiWhitelist.EMPTY.copy(ignoreSignatures = signatures.toList())

    private fun assertValid(text: String) {
        AbiTools.getInstance().loadKlibDump(text)
    }

    @Test
    fun ignoringAccessorPreservesPropertyAndOtherMembers() {
        val filtered = ignoring("platform.test/Box.value.<get-value>|<get-value>(){}[0]").filterDump(dump)
        assertTrue(filtered.contains("final val value"))
        assertFalse(filtered.contains("<get-value>"))
        assertTrue(filtered.contains("final fun call()"))
        assertValid(filtered)
    }

    @Test
    fun memberGlobMatchesWithinNestedClass() {
        val filtered = ignoring("platform.test/Box.Nested.**").filterDump(dump)
        assertFalse(filtered.contains("final fun nested()"))
        assertTrue(filtered.contains("final class Nested"))
        assertTrue(filtered.contains("final fun call()"))
        assertValid(filtered)
    }

    @Test
    fun ignoresMemberAndPreservesClassAndSiblings() {
        val filtered = ignoring(memberSignature).filterDump(dump)
        assertFalse(filtered.contains("final fun call()"))
        assertTrue(filtered.contains("final class platform.test/Box"))
        assertTrue(filtered.contains("final fun keep()"))
        assertTrue(filtered.contains("final fun nested()"))
        assertTrue(filtered.contains("final fun platform.test/outside()"))
        assertValid(filtered)
    }

    @Test
    fun ignoringPropertyRemovesItsAccessors() {
        val filtered = ignoring("platform.test/Box.value|{}value[0]").filterDump(dump)
        assertFalse(filtered.contains("final val value"))
        assertFalse(filtered.contains("<get-value>"))
        assertTrue(filtered.contains("final fun call()"))
        assertValid(filtered)
    }

    @Test
    fun ignoringNestedClassRemovesItsBodyAndClosingBrace() {
        val filtered = ignoring("platform.test/Box.Nested|null[0]").filterDump(dump)
        assertFalse(filtered.contains("Nested"))
        assertTrue(filtered.contains("final fun keep()"))
        assertValid(filtered)
    }

    @Test
    fun ignoringTopLevelClassRemovesAllMembers() {
        val filtered = ignoring("platform.test/Box|null[0]").filterDump(dump)
        assertFalse(filtered.contains("Box"))
        assertFalse(filtered.contains("final fun keep()"))
        assertTrue(filtered.contains("outside()"))
        assertValid(filtered)
    }

    @Test
    fun keepSignatureOverridesMemberExclusion() {
        val whitelist = ignoring(memberSignature).copy(keepSignatures = listOf(memberSignature))
        assertTrue(whitelist.filterDump(dump).contains("final fun call()"))
    }

    @Test
    fun keepClassPreservesItsWholeBodyInsideExcludedPackage() {
        val whitelist = OhosAbiWhitelist.EMPTY.copy(
            excludePackages = listOf("platform.test.**"), keepClasses = listOf("platform.test.Box"),
        )
        val filtered = whitelist.filterDump(dump)
        assertTrue(filtered.contains("final fun call()"))
        assertTrue(filtered.contains("final fun nested()"))
        assertFalse(filtered.contains("outside()"))
        assertValid(filtered)
    }

    @Test
    fun ignoredMemberBeingAbsentProducesNoFormattingDifference() {
        val whitelist = ignoring(memberSignature)
        assertEquals(whitelist.filterDump(dump), whitelist.filterDump(dump.lineSequence()
            .filterNot { it.contains(memberSignature) }.joinToString("\n")))
    }

    @Test
    fun layoutSuffixDoesNotPreventMemberSignatureMatching() {
        val withLayout = dump.replace("// $memberSignature", "// $memberSignature /* native-layout: CStruct.MemberAt(offset=8) */")
        assertFalse(ignoring(memberSignature).filterDump(withLayout).contains("final fun call()"))
    }

    @Test
    fun emptyWhitelistPreservesDumpExactly() {
        assertEquals(dump, OhosAbiWhitelist.EMPTY.filterDump(dump))
    }
}
