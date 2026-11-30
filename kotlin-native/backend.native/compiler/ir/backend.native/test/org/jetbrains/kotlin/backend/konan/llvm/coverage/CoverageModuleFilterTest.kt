/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.descriptors.ModuleDescriptor
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.platform.konan.NativePlatforms
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.file.Paths

class CoverageModuleFilterTest {

    @Test
    fun coveredModules_unionSourcesAndListedLibraries() {
        val sourceModule = testModule("sources")
        val libModule = testModule("lib")
        val otherModule = testModule("other")

        val libPath = Paths.get("/tmp/covered.klib")
        val otherPath = Paths.get("/tmp/other.klib")
        val irModules = mapOf(
            libPath to IrModuleFragmentImpl(libModule),
            otherPath to IrModuleFragmentImpl(otherModule),
        )

        val covered = CoverageModuleFilter.coveredModuleDescriptors(
            shouldCoverSources = true,
            sourcesModules = setOf(sourceModule),
            librariesToCover = setOf(libPath),
            irModulesByPath = irModules,
        )

        assertEquals(setOf(sourceModule, libModule), covered)
        assertFalse(CoverageModuleFilter.fileShouldBeCovered(otherModule, covered))
        assertTrue(CoverageModuleFilter.fileShouldBeCovered(libModule, covered))
    }

    @Test
    fun libraryOnly_whenSourcesFlagOff() {
        val libModule = testModule("lib")
        val libPath = Paths.get("/klib.klib")

        val covered = CoverageModuleFilter.coveredModuleDescriptors(
            shouldCoverSources = false,
            sourcesModules = setOf(testModule("sources")),
            librariesToCover = setOf(libPath),
            irModulesByPath = mapOf(libPath to IrModuleFragmentImpl(libModule)),
        )

        assertEquals(setOf(libModule), covered)
    }

    private fun testModule(name: String): ModuleDescriptor =
            ModuleDescriptorImpl(
                    Name.special("<$name>"),
                    LockBasedStorageManager("CoverageModuleFilterTest"),
                    DefaultBuiltIns.Instance,
                    NativePlatforms.unspecifiedNativePlatform,
            )
}
