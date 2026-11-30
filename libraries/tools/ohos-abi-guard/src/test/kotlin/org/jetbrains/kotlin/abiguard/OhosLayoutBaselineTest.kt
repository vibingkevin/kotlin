/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class OhosLayoutBaselineTest : OhosAbiGuardTestSupport() {
    private val relativePath = "ohosArm64/test$KLIB_DUMP_SUFFIX"
    private val baselineDump = testDump(OhosAbiGuardConfig.DEFAULT_TARGETS.take(1)).trimEnd() +
        " /* native-layout: CStruct.VarType(align=8, size=16) */\n"
    private val currentDump = baselineDump.replace("size=16", "size=24")

    @Test
    fun resolvedDiffIsRemovedWhileUnresolvedDiffIsRegenerated() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.baselineDir, relativePath, baselineDump)
        val current = writeFile(config.currentDir, relativePath, currentDump)
        val checker = OhosToolchainAbiChecker(config)
        val report = config.reportDir.resolve(relativePath.replace('/', '_') + ".diff")
        assertTrue(checker.check().failed)
        assertTrue(report.isFile)
        checker.checkCrossTargetOnly()
        assertTrue(report.isFile)
        assertTrue(checker.check().failed)
        assertTrue(report.isFile)
        current.writeText(baselineDump)
        assertFalse(checker.check().failed)
        assertFalse(report.exists())
    }

    @Test
    fun removedLibraryDoesNotLeaveItsOldDiff() {
        val config = config(PlatformLibsMode.SKIP)
        val baseline = writeFile(config.baselineDir, relativePath, baselineDump)
        val current = writeFile(config.currentDir, relativePath, currentDump)
        val checker = OhosToolchainAbiChecker(config)
        assertTrue(checker.check().failed)
        baseline.delete()
        current.delete()
        writeFile(config.baselineDir, "remaining$KLIB_DUMP_SUFFIX", baselineDump)
        writeFile(config.currentDir, "remaining$KLIB_DUMP_SUFFIX", baselineDump)
        assertFalse(checker.check().failed)
        assertFalse(config.reportDir.resolve(relativePath.replace('/', '_') + ".diff").exists())
    }

    @Test
    fun ignoredMemberChangesPassButLayoutChangesStillFail() {
        val signature = "platform.test/Box.call|call(){}[0]"
        val original = testDump(OhosAbiGuardConfig.DEFAULT_TARGETS.take(1), """
            final class platform.test/Box { // platform.test/Box|null[0]
                final fun call(): kotlin/Int // $signature /* native-layout: CStruct.MemberAt(offset=8) */
            }
        """.trimIndent())
        val config = config(PlatformLibsMode.SKIP).copy(
            whitelist = OhosAbiWhitelist.EMPTY.copy(ignoreSignatures = listOf(signature)),
        )
        writeFile(config.baselineDir, relativePath, original)
        val current = writeFile(config.currentDir, relativePath, original.replace("kotlin/Int", "kotlin/Long"))
        assertFalse(OhosToolchainAbiChecker(config).check().failed)
        current.writeText(original.replace("offset=8", "offset=16"))
        assertTrue(OhosToolchainAbiChecker(config).check().failed)
    }

    @Test
    fun layoutAttributesDoNotChangeWhitelistSignatures() {
        val declaration = baselineDump.lineSequence().first { it.contains("native-layout:") }
        assertEquals("platform.test/test|test(){}[0]", signatureOf(declaration))
        assertEquals(testDump(OhosAbiGuardConfig.DEFAULT_TARGETS.take(1)).trimEnd(),
            baselineDump.lineSequence().joinToString("\n", transform = ::withoutNativeLayout).trimEnd())
    }

    @Test
    fun changedLayoutDumpFailsBaselineCheckAndProducesDiff() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.baselineDir, relativePath, baselineDump)
        writeFile(config.currentDir, relativePath, currentDump)
        val result = OhosToolchainAbiChecker(config).check()
        assertTrue(result.failed)
        assertEquals(listOf(relativePath), result.diffs)
        val diff = config.reportDir.resolve(relativePath.replace('/', '_') + ".diff").readText()
        assertTrue(diff.contains("size=16"))
        assertTrue(diff.contains("size=24"))
    }

    @Test
    fun identicalLayoutDumpsPass() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.baselineDir, relativePath, baselineDump)
        writeFile(config.currentDir, relativePath, baselineDump)
        val result = OhosToolchainAbiChecker(config).check()
        assertFalse(result.failed)
        assertEquals(1, result.compared)
    }

    @Test
    fun missingCurrentLayoutDumpFails() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.baselineDir, relativePath, baselineDump)
        val result = OhosToolchainAbiChecker(config).check()
        assertTrue(result.failed)
        assertEquals(1, result.missingCurrent)
        assertEquals(listOf("MISSING_CURRENT $relativePath"), result.diffs)
    }

    @Test
    fun newLayoutDumpRequiresBaseline() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.baselineDir, "old$KLIB_DUMP_SUFFIX", baselineDump)
        writeFile(config.currentDir, "old$KLIB_DUMP_SUFFIX", baselineDump)
        writeFile(config.currentDir, relativePath, currentDump)
        val result = OhosToolchainAbiChecker(config).check()
        assertTrue(result.failed)
        assertEquals(1, result.missingBaseline)
        assertEquals(listOf("NEW $relativePath"), result.diffs)
    }

    @Test
    fun apiAndMergeWhitelistsDoNotHideLayoutDifferences() {
        val whitelist = OhosAbiWhitelist.EMPTY.copy(excludePackages = listOf("**"), ignoreSignatures = listOf("**"))
        val config = config(PlatformLibsMode.SKIP).copy(whitelist = whitelist, mergeWhitelist = whitelist)
        writeFile(config.baselineDir, relativePath, baselineDump)
        writeFile(config.currentDir, relativePath, currentDump)
        assertTrue(OhosToolchainAbiChecker(config).check().failed)
    }

    @Test
    fun architectureSpecificLayoutsAreComparedOnlyToTheirOwnBaseline() {
        val config = config()
        config.targets.forEachIndexed { index, target ->
            val api = testDump(listOf(target)).trimEnd() +
                " /* native-layout: CStruct.VarType(align=8, size=${16 + index * 8}) */\n"
            val path = "${target.dumpDirName}/test$KLIB_DUMP_SUFFIX"
            writeFile(config.baselineDir, path, api)
            writeFile(config.currentDir, path, api)
        }
        assertFalse(OhosToolchainAbiChecker(config).check().failed)
        assertFalse(OhosToolchainAbiChecker(config).checkCrossTargetOnly().failed)
    }

    @Test
    fun updateCopiesLayoutDumpsPreservesConfigurationAndRemovesObsoleteFiles() {
        val config = config(PlatformLibsMode.SKIP)
        val old = writeFile(config.baselineDir, "obsolete$KLIB_DUMP_SUFFIX", baselineDump)
        PRESERVED_BASELINE_NAMES.forEach { writeFile(config.baselineDir, it, "preserve $it") }
        writeFile(config.currentDir, relativePath, currentDump)
        writeFile(config.currentDir, "dump-manifest.txt", "not a baseline")
        OhosToolchainAbiChecker(config).updateFrom()
        assertFalse(old.exists())
        assertEquals(currentDump, config.baselineDir.resolve(relativePath).readText())
        PRESERVED_BASELINE_NAMES.forEach { assertEquals("preserve $it", config.baselineDir.resolve(it).readText()) }
        assertFalse(config.baselineDir.resolve("dump-manifest.txt").exists())
    }
}
