/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.native.interop.gen

import org.jetbrains.kotlin.native.interop.indexer.CPPBoolType
import org.jetbrains.kotlin.native.interop.indexer.CBoolType
import org.jetbrains.kotlin.native.interop.indexer.IntegerType
import org.jetbrains.kotlin.native.interop.indexer.Language
import org.jetbrains.kotlin.native.interop.indexer.Typedef
import org.jetbrains.kotlin.native.interop.indexer.unwrapTypedefs
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Covers C++-oriented indexing changes from OHOS cinterop work:
 * CPPBoolType, char16/char32, extern "C" linkage, declarationSpelling, isDeclarationOnly.
 */
class CppIndexerSupportTests : IndexerTestsBase() {

    @Test
    fun `C++ bool return type is CPPBoolType`() {
        val function = index("""
            bool flag();
        """.trimIndent(), language = Language.CPP).function

        assertEquals(CPPBoolType, function.returnType)
    }

    @Test
    fun `C _Bool remains CBoolType`() {
        val function = index("""
            _Bool flag(void);
        """.trimIndent(), language = Language.C).function

        assertEquals(CBoolType, function.returnType)
    }

    @Test
    fun `C++ typedef of bool is CPPBoolType`() {
        val typedef = index("""
            typedef bool MyBool;
        """.trimIndent(), language = Language.CPP).index.typedefs.single { it.name == "MyBool" }

        assertEquals(CPPBoolType, typedef.aliased)
    }

    @Test
    fun `C++ char16_t and char32_t are unsigned integer types`() {
        val index = index("""
            char16_t c16();
            char32_t c32();
        """.trimIndent(), language = Language.CPP).index

        val c16 = index.functions.single { it.name == "c16" }.returnType
        val c32 = index.functions.single { it.name == "c32" }.returnType

        assertIs<IntegerType>(c16)
        assertFalse(c16.isSigned)
        assertEquals(2, c16.size)

        assertIs<IntegerType>(c32)
        assertFalse(c32.isSigned)
        assertEquals(4, c32.size)
    }

    @Test
    fun `C++ extern C block typedef is kept`() {
        val typedef = index("""
            extern "C" {
                typedef int ExternCInt;
            }
        """.trimIndent(), language = Language.CPP).index.typedefs.single { it.name == "ExternCInt" }

        assertIs<IntegerType>(typedef.aliased)
    }

    @Test
    fun `C++ extern C global is indexed with spelling`() {
        val global = index("""
            extern "C" {
                extern int extern_c_global;
            }
        """.trimIndent(), language = Language.CPP).global

        assertEquals("extern_c_global", global.name)
        assertNotNull(global.declarationSpelling)
        assertTrue(global.declarationSpelling!!.contains("extern_c_global"))
        assertTrue(global.isDeclarationOnly)
    }

    @Test
    fun `C++ function has declarationSpelling`() {
        val function = index("""
            int cpp_add(int a, int b);
        """.trimIndent(), language = Language.CPP).function

        assertNotNull(function.declarationSpelling)
        assertTrue(function.declarationSpelling!!.contains("cpp_add"))
        assertTrue(function.declarationSpelling!!.contains("("))
    }

    @Test
    fun `C function has no declarationSpelling`() {
        val function = index("""
            int c_add(int a, int b);
        """.trimIndent(), language = Language.C).function

        assertNull(function.declarationSpelling)
    }

    @Test
    fun `C++ global with initializer is not declarationOnly`() {
        val global = index("""
            int initialized_global = 42;
        """.trimIndent(), language = Language.CPP).global

        assertFalse(global.isDeclarationOnly)
    }

    @Test
    fun `C++ unnamed enum spelling is preserved`() {
        val enum = index("""
            enum { CPP_ZERO };
        """.trimIndent(), language = Language.CPP).index.enums.single()

        assertTrue(enum.isAnonymous)
        assertTrue(
                enum.spelling.startsWith("(unnamed enum") || enum.spelling.startsWith("enum"),
                "Unexpected spelling: ${enum.spelling}"
        )
    }

    @Test
    fun `C++ typedef of bool inside extern C is CPPBoolType`() {
        val typedef = index("""
            extern "C" {
                typedef bool ExternCBool;
            }
        """.trimIndent(), language = Language.CPP).index.typedefs.single { it.name == "ExternCBool" }

        assertEquals(CPPBoolType, typedef.aliased.unwrapTypedefs())
    }
}
