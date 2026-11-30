/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.native.interop.gen

import org.jetbrains.kotlin.native.interop.indexer.CPPBoolType
import org.jetbrains.kotlin.native.interop.indexer.CBoolType
import org.jetbrains.kotlin.native.interop.indexer.CharType
import org.jetbrains.kotlin.native.interop.indexer.EnumConstant
import org.jetbrains.kotlin.native.interop.indexer.EnumDef
import org.jetbrains.kotlin.native.interop.indexer.EnumType
import org.jetbrains.kotlin.native.interop.indexer.HeaderId
import org.jetbrains.kotlin.native.interop.indexer.IntegerType
import org.jetbrains.kotlin.native.interop.indexer.Language
import org.jetbrains.kotlin.native.interop.indexer.Location
import org.jetbrains.kotlin.native.interop.indexer.PointerType
import org.jetbrains.kotlin.native.interop.indexer.VoidType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class TypeUtilsCppTests {

    private val location = Location(HeaderId("test.h"))

    private fun namedEnum(spelling: String = "enum Color"): EnumDef =
            object : EnumDef(spelling, IntegerType(4, true, "int")) {
                override val constants: List<EnumConstant> = emptyList()
                override val isAnonymous: Boolean = false
                override val location: Location = this@TypeUtilsCppTests.location
            }

    private fun anonymousEnum(): EnumDef =
            object : EnumDef("(unnamed enum at test.h:1:1)", IntegerType(4, true, "int")) {
                override val constants: List<EnumConstant> = emptyList()
                override val isAnonymous: Boolean = true
                override val location: Location = this@TypeUtilsCppTests.location
            }

    @Test
    fun `CPPBoolType string representation is bool`() {
        assertEquals("bool", CPPBoolType.getStringRepresentation())
        assertEquals("_Bool", CBoolType.getStringRepresentation())
    }

    @Test
    fun `enum pointer is void-star in C mode`() {
        val pointee = EnumType(namedEnum())
        assertEquals("void*", getPointerTypeStringRepresentation(pointee))
        assertEquals("void*", getPointerTypeStringRepresentation(pointee, Language.C))
        assertEquals("void*", PointerType(pointee).getStringRepresentation())
    }

    @Test
    fun `enum pointer keeps enum spelling in C++ mode`() {
        val pointee = EnumType(namedEnum("enum Color"))
        assertEquals("enum Color*", getPointerTypeStringRepresentation(pointee, Language.CPP))
        assertEquals("enum Color*", PointerType(pointee).getStringRepresentation(Language.CPP))
    }

    @Test
    fun `anonymous enum pointer uses base type in C++ mode`() {
        val pointee = EnumType(anonymousEnum())
        assertEquals("int*", getPointerTypeStringRepresentation(pointee, Language.CPP))
        assertEquals("int*", PointerType(pointee).getStringRepresentation(Language.CPP))
    }

    @Test
    fun `nested pointer string representation`() {
        val nested = PointerType(PointerType(CharType))
        assertEquals("char**", nested.getStringRepresentation())
        assertEquals("char**", getPointerTypeStringRepresentation(PointerType(CharType)))
    }

    @Test
    fun `void pointer string representation`() {
        assertEquals("void*", PointerType(VoidType).getStringRepresentation())
        assertEquals("void*", getPointerTypeStringRepresentation(VoidType))
    }
}
