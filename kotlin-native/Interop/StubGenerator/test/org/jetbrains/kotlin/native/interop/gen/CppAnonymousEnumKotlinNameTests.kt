/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.native.interop.gen

import kotlinx.metadata.klib.KlibMetadataVersion
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.native.interop.gen.jvm.CCallMode
import org.jetbrains.kotlin.native.interop.gen.jvm.GenerationMode
import org.jetbrains.kotlin.native.interop.gen.jvm.InteropConfiguration
import org.jetbrains.kotlin.native.interop.gen.jvm.KotlinPlatform
import org.jetbrains.kotlin.native.interop.indexer.CompilationImpl
import org.jetbrains.kotlin.native.interop.indexer.Language
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CppAnonymousEnumKotlinNameTests : IndexerTestsBase() {
    @Test
    fun `unnamed enum kotlinName keeps clang spelling in C++`() {
        val indexerResult = index("""
            enum { CPP_ANON_ZERO };
        """.trimIndent(), language = Language.CPP)
        val enum = indexerResult.index.enums.single()

        assumeTrue(enum.spelling.startsWith("(unnamed enum")) {
            "Host clang spelling is ${enum.spelling}; unnamed-enum kotlinName branch needs (unnamed enum prefix"
        }

        val stubContext = StubIrContext(
                log = {},
                configuration = InteropConfiguration(
                        library = CompilationImpl(emptyList(), emptyList(), emptyList(), Language.CPP),
                        pkgName = "test",
                        excludedFunctions = emptySet(),
                        excludedMacros = emptySet(),
                        strictEnums = emptySet(),
                        nonStrictEnums = emptySet(),
                        noStringConversion = emptySet(),
                        exportForwardDeclarations = emptyList(),
                        allowedOverloadsForCFunctions = emptySet(),
                        disableDesignatedInitializerChecks = false,
                        disableExperimentalAnnotation = true,
                        target = HostManager.host,
                        cCallMode = CCallMode.INDIRECT,
                ),
                nativeIndex = indexerResult.index,
                imports = ImportsMock(),
                platform = KotlinPlatform.NATIVE,
                generationMode = GenerationMode.METADATA,
                libName = "test",
                allowPrecompiledHeaders = false,
                metadataVersion = KlibMetadataVersion.LATEST_STABLE_SUPPORTED,
        )

        val name = with(StubsBuildingContextImpl(stubContext)) { enum.kotlinName }
        assertEquals(enum.spelling, name)
    }
}
