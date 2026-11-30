/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class OhosPlatformInventoryTest : OhosAbiGuardTestSupport() {
    @Test
    fun dumpEmitsReadableLayoutAndRemovesStaleOutput() {
        val config = config()
        config.klibRoot.resolve("common/default").mkdirs()
        val module = layoutModule(layoutClass())
        config.targets.forEach { target ->
            writeLayoutKlib(config.platformDir(target.konanName).resolve("test"), module)
        }
        val stale = writeFile(config.currentDir, "stale", "old")
        val extraction = RecordingAbiTools(config)
        val result = OhosToolchainAbiDumper(config, extraction).dump()
        assertFalse(stale.exists())
        assertEquals(2, result.dumpOk)
        assertEquals(2, result.platformOk)
        assertEquals(3, extraction.extracted.size)
        config.targets.forEach { target ->
            val dir = config.currentDir.resolve(target.dumpDirName)
            assertTrue(dir.resolve("test$KLIB_DUMP_SUFFIX").isFile)
            assertTrue(dir.resolve("test$KLIB_DUMP_SUFFIX").readText().contains("native-layout: CStruct.VarType(align=8, size=16)"))
        }
    }

    @Test
    fun allAndSampleSelectExpectedLibrariesAndProduceLayoutDumps() {
        val config = config()
        config.klibRoot.resolve("common/default").mkdirs()
        val names = (1..5).map { "extra$it" } + listOf(
            "org.jetbrains.kotlin.native.platform.posix",
            "org.jetbrains.kotlin.native.platform.zlib",
            "org.jetbrains.kotlin.native.platform.ohos",
        )
        config.targets.forEach { target ->
            names.forEach { name -> writeLayoutKlib(config.platformDir(target.konanName).resolve(name), layoutModule(layoutClass())) }
        }
        for (mode in listOf(PlatformLibsMode.ALL, PlatformLibsMode.SAMPLE)) {
            val extraction = RecordingAbiTools(config)
            val result = OhosToolchainAbiDumper(config.copy(platformLibsMode = mode), extraction).dump()
            val expectedPerTarget = if (mode == PlatformLibsMode.ALL) 8 else 5
            assertEquals(expectedPerTarget * config.targets.size, result.platformOk)
            assertEquals(result.platformOk, config.currentDir.walkTopDown().count { it.isFile && it.name.endsWith(KLIB_DUMP_SUFFIX) && it.name != "stdlib$KLIB_DUMP_SUFFIX" })
            if (mode == PlatformLibsMode.SAMPLE) {
                names.takeLast(3).forEach { preferred -> assertTrue(extraction.extracted.any { it.name == preferred }) }
            }
        }
    }

    @Test
    fun missingAndEmptyInventoriesFailInAllAndSampleModes() {
        for (mode in listOf(PlatformLibsMode.ALL, PlatformLibsMode.SAMPLE)) {
            val config = config(mode)
            for (createDirectories in listOf(false, true)) {
                if (createDirectories) config.targets.forEach { config.currentDir.resolve(it.dumpDirName).mkdirs() }
                val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
                assertTrue(result.failed)
                assertEquals(config.targets.map { "MISSING_PLATFORM_LIBS ${it.dumpDirName}" }, result.platformForks)
            }
            config.currentDir.deleteRecursively()
        }
    }

    @Test
    fun singleTargetEmptyInventoryAlsoFails() {
        val config = config().let { it.copy(targets = it.targets.take(1)) }
        val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
        assertTrue(result.failed)
        assertEquals(listOf("MISSING_PLATFORM_LIBS ${config.targets.single().dumpDirName}"), result.platformForks)
    }

    @Test
    fun stdlibAndUnrelatedFilesDoNotCountAsPlatformApiDumps() {
        val config = config()
        config.targets.forEach { target ->
            writeFile(config.currentDir, "${target.dumpDirName}/stdlib$KLIB_DUMP_SUFFIX", testDump(listOf(target)))
            writeFile(config.currentDir, "${target.dumpDirName}/test.ignored", "not a dump")
        }
        val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
        assertTrue(result.failed)
        assertEquals(2, result.platformForks.size)
    }

    @Test
    fun matchingNonemptyInventoriesPass() {
        val config = config()
        config.targets.forEach { target ->
            writeFile(config.currentDir, "${target.dumpDirName}/test$KLIB_DUMP_SUFFIX", testDump(listOf(target)))
        }
        val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
        assertFalse(result.failed)
        assertEquals(1, result.platformCompared)
    }

    @Test
    fun oneMissingInventoryFailsEvenWhenApiForksAreAllowed() {
        val config = config().copy(failOnPlatformFork = false)
        val target = config.targets.first()
        writeFile(config.currentDir, "${target.dumpDirName}/test$KLIB_DUMP_SUFFIX", testDump(listOf(target)))
        val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
        assertTrue(result.failed)
        assertTrue("MISSING_PLATFORM_LIBS ${config.targets.last().dumpDirName}" in result.platformForks)
    }

    @Test
    fun skipModeIgnoresPlatformInventoriesIncludingStaleFiles() {
        val config = config(PlatformLibsMode.SKIP)
        writeFile(config.currentDir, "${config.targets.first().dumpDirName}/test$KLIB_DUMP_SUFFIX", "stale dump")
        assertFalse(OhosToolchainAbiChecker(config).checkCrossTargetOnly().failed)
    }

    @Test
    fun resolvedApiForkRemovesStaleReport() {
        val config = config()
        config.targets.forEachIndexed { index, target ->
            writeFile(config.currentDir, "${target.dumpDirName}/test$KLIB_DUMP_SUFFIX", testDump(listOf(target),
                "final fun platform.test/test$index() // platform.test/test$index|test$index(){}[0]"))
        }
        assertTrue(OhosToolchainAbiChecker(config).checkCrossTargetOnly().failed)
        val report = config.reportDir.resolve("merge/platform/test-fork.txt")
        assertTrue(report.isFile)
        config.targets.forEach { target ->
            writeFile(config.currentDir, "${target.dumpDirName}/test$KLIB_DUMP_SUFFIX", testDump(listOf(target)))
        }
        assertFalse(OhosToolchainAbiChecker(config).checkCrossTargetOnly().failed)
        assertFalse(report.exists())
    }

    @Test
    fun missingAndEmptyPlatformDirectoriesFailBeforeDumpingAndPreserveExistingOutput() {
        for (mode in listOf(PlatformLibsMode.ALL, PlatformLibsMode.SAMPLE)) {
            val config = config(mode)
            config.klibRoot.resolve("common/default").mkdirs()
            val sentinel = writeFile(config.currentDir, "sentinel", "keep")
            val missing = assertFailsWith<OhosAbiGuardEnvException> { OhosToolchainAbiDumper(config).dump() }
            assertTrue(missing.message.orEmpty().contains("directory not found"))
            config.targets.forEach { config.platformDir(it.konanName).mkdirs() }
            val empty = assertFailsWith<OhosAbiGuardEnvException> { OhosToolchainAbiDumper(config).dump() }
            assertTrue(empty.message.orEmpty().contains("No platform libraries"))
            assertEquals("keep", sentinel.readText())
            config.klibRoot.deleteRecursively()
        }
    }

    @Test
    fun secondTargetMissingDirectoryFailsPreflight() {
        val config = config()
        config.klibRoot.resolve("common/default").mkdirs()
        config.platformDir(config.targets.first().konanName).resolve("test/default").mkdirs()
        val error = assertFailsWith<OhosAbiGuardEnvException> { OhosToolchainAbiDumper(config).dump() }
        assertTrue(error.message.orEmpty().contains(config.targets.last().konanName))
    }

    @Test
    fun skipDumpsOnlyStdlibWithoutPlatformDirectories() {
        val config = config(PlatformLibsMode.SKIP)
        config.klibRoot.resolve("common/default").mkdirs()
        val extraction = RecordingAbiTools(config)
        val result = OhosToolchainAbiDumper(config, extraction).dump()
        assertEquals(listOf(config.stdlibKlib), extraction.extracted)
        assertEquals(2, result.dumpOk)
        assertEquals(0, result.platformOk)
        assertEquals(0, config.currentDir.walkTopDown().count { it.isFile && it.name.endsWith(KLIB_DUMP_SUFFIX) && it.name != "stdlib$KLIB_DUMP_SUFFIX" })
        config.targets.forEach { assertTrue(config.currentDir.resolve("${it.dumpDirName}/stdlib$KLIB_DUMP_SUFFIX").isFile) }
    }
}
