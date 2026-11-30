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
import org.jetbrains.kotlin.native.interop.indexer.CharType
import org.jetbrains.kotlin.native.interop.indexer.CompilationImpl
import org.jetbrains.kotlin.native.interop.indexer.DirectAccess
import org.jetbrains.kotlin.native.interop.indexer.EnumConstant
import org.jetbrains.kotlin.native.interop.indexer.EnumDef
import org.jetbrains.kotlin.native.interop.indexer.EnumType
import org.jetbrains.kotlin.native.interop.indexer.FunctionDecl
import org.jetbrains.kotlin.native.interop.indexer.GlobalDecl
import org.jetbrains.kotlin.native.interop.indexer.HeaderId
import org.jetbrains.kotlin.native.interop.indexer.IncompleteArrayType
import org.jetbrains.kotlin.native.interop.indexer.IntegerType
import org.jetbrains.kotlin.native.interop.indexer.Language
import org.jetbrains.kotlin.native.interop.indexer.Location
import org.jetbrains.kotlin.native.interop.indexer.NativeIndex
import org.jetbrains.kotlin.native.interop.indexer.ObjCCategory
import org.jetbrains.kotlin.native.interop.indexer.ObjCClass
import org.jetbrains.kotlin.native.interop.indexer.ObjCProtocol
import org.jetbrains.kotlin.native.interop.indexer.Parameter
import org.jetbrains.kotlin.native.interop.indexer.PointerType
import org.jetbrains.kotlin.native.interop.indexer.RecordType
import org.jetbrains.kotlin.native.interop.indexer.StructDecl
import org.jetbrains.kotlin.native.interop.indexer.StructDef
import org.jetbrains.kotlin.native.interop.indexer.Typedef
import org.jetbrains.kotlin.native.interop.indexer.TypedefDef
import org.jetbrains.kotlin.native.interop.indexer.VoidType
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Unit tests for C++ wrapper generation paths added for OHOS undefined-API protection
 * and related C++ type rendering.
 */
class CWrappersGeneratorCppTests {

    private val location = Location(HeaderId("test.h"))
    private val unavailable = DirectAccess.Unavailable("test")

    private fun configuration(
            language: Language,
            enableUndefinedApiProtection: Boolean = false,
            pkgName: String = "test.pkg",
    ): InteropConfiguration = InteropConfiguration(
            library = CompilationImpl(
                    includes = emptyList(),
                    additionalPreambleLines = emptyList(),
                    compilerArgs = emptyList(),
                    language = language,
            ),
            pkgName = pkgName,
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
            enableUndefinedApiProtection = enableUndefinedApiProtection,
    )

    private fun generator(
            language: Language,
            enableUndefinedApiProtection: Boolean = false,
    ): CWrappersGenerator {
        val context = StubIrContext(
                log = {},
                configuration = configuration(language, enableUndefinedApiProtection),
                nativeIndex = EmptyNativeIndex,
                imports = object : Imports {
                    override fun getPackage(location: Location): String? = null
                    override fun isImported(headerId: HeaderId): Boolean = false
                },
                platform = KotlinPlatform.NATIVE,
                generationMode = GenerationMode.METADATA,
                libName = "test",
                allowPrecompiledHeaders = false,
                metadataVersion = KlibMetadataVersion.LATEST_STABLE_SUPPORTED,
        )
        return CWrappersGenerator(context)
    }

    private fun function(
            name: String,
            returnType: org.jetbrains.kotlin.native.interop.indexer.Type = VoidType,
            parameters: List<Parameter> = emptyList(),
            isVararg: Boolean = false,
            declarationSpelling: String? = null,
    ) = FunctionDecl(
            name = name,
            parameters = parameters,
            returnType = returnType,
            isVararg = isVararg,
            directAccess = unavailable,
            declarationSpelling = declarationSpelling,
    )

    private fun global(
            name: String,
            type: org.jetbrains.kotlin.native.interop.indexer.Type,
            isDeclarationOnly: Boolean = false,
            declarationSpelling: String? = null,
            isConst: Boolean = false,
    ) = GlobalDecl(
            name = name,
            type = type,
            isConst = isConst,
            directAccess = unavailable,
            declarationSpelling = declarationSpelling,
            isDeclarationOnly = isDeclarationOnly,
    )

    private fun structDecl(spelling: String): StructDecl =
            object : StructDecl(spelling) {
                override val def: StructDef? = null
                override val isAnonymous: Boolean = false
                override val location: Location = this@CWrappersGeneratorCppTests.location
            }

    private fun enumDef(spelling: String = "enum Color"): EnumDef =
            object : EnumDef(spelling, IntegerType(4, true, "int")) {
                override val constants: List<EnumConstant> = emptyList()
                override val isAnonymous: Boolean = false
                override val location: Location = this@CWrappersGeneratorCppTests.location
            }

    @Test
    fun `C++ simple void function wrapper`() {
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("foo"),
                "knifunptr_foo",
        ).lines

        assertTrue(lines.any { it.contains("void test_pkg_foo_wrapper0()") })
        assertTrue(lines.any { it.trim() == "foo();" })
        assertTrue(lines.any { it.startsWith("extern \"C\" const void* knifunptr_foo") })
    }

    @Test
    fun `C++ non-void function wrapper returns casted result`() {
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("bar", returnType = IntegerType(4, true, "int")),
                "knifunptr_bar",
        ).lines

        assertTrue(lines.any { it.contains("int test_pkg_bar_wrapper0()") })
        assertTrue(lines.any { it.contains("return (int)(bar());") })
    }

    @Test
    fun `C++ struct-named return uses struct prefix`() {
        val decl = structDecl("Point")
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("Point", returnType = RecordType(decl)),
                "knifunptr_Point",
        ).lines

        assertTrue(lines.any { it.contains("struct Point test_pkg_Point_wrapper0()") })
        assertTrue(lines.any { it.contains("return (struct Point)(Point());") })
    }

    @Test
    fun `C++ const char-star-star parameter keeps const`() {
        val paramType = PointerType(PointerType(CharType, pointeeIsConst = true))
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "takes_argv",
                        parameters = listOf(Parameter("argv", paramType, nsConsumed = false)),
                ),
                "knifunptr_takes_argv",
        ).lines

        assertTrue(lines.any { it.contains("const char** p0") }, lines.joinToString("\n"))
        assertTrue(lines.any { it.contains("(const char**)(p0)") }, lines.joinToString("\n"))
    }

    @Test
    fun `C++ IncompleteArrayType of const pointer keeps const`() {
        val paramType = IncompleteArrayType(PointerType(CharType, pointeeIsConst = true))
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "takes_argv_arr",
                        parameters = listOf(Parameter(null, paramType, nsConsumed = false)),
                ),
                "knifunptr_takes_argv_arr",
        ).lines

        assertTrue(lines.any { it.contains("const char** p0") }, lines.joinToString("\n"))
    }

    @Test
    fun `C++ va_list typedef parameter uses va_list spelling`() {
        val vaList = Typedef(TypedefDef(PointerType(VoidType), "va_list", location))
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "vprintf_like",
                        parameters = listOf(Parameter("ap", vaList, nsConsumed = false)),
                ),
                "knifunptr_vprintf_like",
        ).lines

        assertTrue(lines.any { it.contains("va_list p0") }, lines.joinToString("\n"))
        assertTrue(lines.any { it.contains("(va_list)(p0)") }, lines.joinToString("\n"))
    }

    @Test
    fun `C++ enum and record parameter casts`() {
        val enumParam = Parameter("c", EnumType(enumDef()), nsConsumed = false)
        val recordParam = Parameter("p", RecordType(structDecl("Point")), nsConsumed = false)
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("paint", parameters = listOf(enumParam, recordParam)),
                "knifunptr_paint",
        ).lines

        assertContains(lines.joinToString("\n"), "(enum Color)(p0)")
        assertContains(lines.joinToString("\n"), "(Point)(p1)")
    }

    @Test
    fun `C++ LV reference parameter uses star cast`() {
        val refType = PointerType(IntegerType(4, true, "int"), isLVReference = true)
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "incr",
                        parameters = listOf(Parameter("x", refType, nsConsumed = false)),
                ),
                "knifunptr_incr",
        ).lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("*(int*)(p0)"), joined)
    }

    @Test
    fun `vararg function only binds symbol`() {
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("printf_like", isVararg = true),
                "knifunptr_printf",
        ).lines

        assertEquals(2, lines.size)
        assertTrue(lines.all { it.contains("knifunptr_printf") })
        assertFalse(lines.any { it.contains("wrapper") })
    }

    @Test
    fun `undefined API protection emits preamble weak decl and nullptr check`() {
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true).generateCCalleeWrapper(
                function(
                        "api_func",
                        returnType = IntegerType(4, true, "int"),
                        declarationSpelling = "int api_func(void)",
                ),
                "knifunptr_api_func",
        ).lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("namespace kotlin"))
        assertTrue(joined.contains("ThrowIllegalStateExceptionFromCString"))
        assertTrue(joined.contains("__attribute__((noreturn))"))
        assertTrue(joined.contains("extern \"C\" __attribute__((weak)) int api_func(void);"))
        assertTrue(joined.contains("if (&api_func == nullptr)"))
        assertTrue(joined.contains("Missing API symbol: api_func"))
        assertTrue(joined.contains("return (int)(api_func());"))
    }

    @Test
    fun `undefined API protection void function has no return in else branch`() {
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true).generateCCalleeWrapper(
                function("api_void", declarationSpelling = "void api_void()"),
                "knifunptr_api_void",
        ).lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("api_void();"))
        assertFalse(joined.contains("return (void)"))
    }

    @Test
    fun `undefined API protection without spelling still emits fallback`() {
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true).generateCCalleeWrapper(
                function("api_no_spell", returnType = IntegerType(4, true, "int")),
                "knifunptr_api_no_spell",
        ).lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("if (&api_no_spell == nullptr)"))
        assertFalse(joined.contains("__attribute__((weak))"))
    }

    @Test
    fun `C language wrapper path`() {
        val lines = generator(Language.C).generateCCalleeWrapper(
                function("c_foo", returnType = IntegerType(4, true, "int")),
                "knifunptr_c_foo",
        ).lines

        assertTrue(lines.any { it.contains("int test_pkg_c_foo_wrapper0()") })
        assertTrue(lines.any { it.contains("return (int)(c_foo());") })
        assertFalse(lines.any { it.startsWith("extern \"C\"") })
    }

    @Test
    fun `C++ global getter preserves const pointer return type`() {
        val g = global("kMessage", PointerType(CharType, pointeeIsConst = true))
        val lines = generator(Language.CPP).generateCGlobalGetter(g, "knifunptr_kMessage").lines

        assertTrue(lines.any { it.contains("const char* test_pkg_kMessage_getter_wrapper0()") }, lines.joinToString("\n"))
        assertTrue(lines.any { it.contains("return kMessage;") })
    }

    @Test
    fun `C++ global getter without const uses plain type`() {
        val g = global("counter", IntegerType(4, true, "int"))
        val lines = generator(Language.CPP).generateCGlobalGetter(g, "knifunptr_counter").lines

        assertTrue(lines.any { it.contains("int test_pkg_counter_getter_wrapper0()") })
    }

    @Test
    fun `C global getter ignores const pointer special-case`() {
        val g = global("kMessage", PointerType(CharType, pointeeIsConst = true))
        val lines = generator(Language.C).generateCGlobalGetter(g, "knifunptr_kMessage").lines

        // C path uses getStringRepresentation which drops const on pointee.
        assertTrue(lines.any { it.contains("char* ") }, lines.joinToString("\n"))
    }

    @Test
    fun `weak declaration-only C++ global getter`() {
        val g = global(
                name = "optional_api",
                type = IntegerType(4, true, "int"),
                isDeclarationOnly = true,
                declarationSpelling = "int optional_api",
        )
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true)
                .generateCGlobalGetter(g, "knifunptr_optional_api").lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("namespace kotlin"))
        assertTrue(joined.contains("extern \"C\" __attribute__((weak)) int optional_api;"))
        assertTrue(joined.contains("if (&optional_api == nullptr)"))
        assertTrue(joined.contains("Missing symbol: optional_api"))
        assertTrue(joined.contains("return optional_api;"))
    }

    @Test
    fun `weak declaration-only C++ global by-pointer getter returns const void-star`() {
        val g = global(
                name = "optional_ptr",
                type = IntegerType(4, true, "int"),
                isDeclarationOnly = true,
                declarationSpelling = "int optional_ptr",
        )
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true)
                .generateCGlobalByPointerGetter(g, "knifunptr_optional_ptr").lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("const void*"), joined)
        assertTrue(joined.contains("optional_ptr_getter_wrapper"), joined)
        assertTrue(joined.contains("return &optional_ptr;"))
        assertTrue(joined.contains("__attribute__((weak))"))
    }

    @Test
    fun `plain global by-pointer getter returns void-star`() {
        val g = global("plain", IntegerType(4, true, "int"))
        val lines = generator(Language.CPP).generateCGlobalByPointerGetter(g, "knifunptr_plain").lines

        assertTrue(lines.any { it.contains("void* test_pkg_plain_getter_wrapper0()") })
        assertTrue(lines.any { it.contains("return &plain;") })
        assertFalse(lines.any { it.contains("weak") })
    }

    @Test
    fun `global setter wrapper`() {
        val g = global("mutable_value", IntegerType(4, true, "int"))
        val lines = generator(Language.CPP).generateCGlobalSetter(g, "knifunptr_setter").lines

        assertTrue(lines.any { it.contains("void test_pkg_mutable_value_setter_wrapper0(int p1)") })
        assertTrue(lines.any { it.contains("mutable_value = p1;") })
    }

    @Test
    fun `undefined API protection disabled skips weak global path`() {
        val g = global(
                name = "optional_api",
                type = IntegerType(4, true, "int"),
                isDeclarationOnly = true,
                declarationSpelling = "int optional_api",
        )
        val lines = generator(Language.CPP, enableUndefinedApiProtection = false)
                .generateCGlobalGetter(g, "knifunptr_optional_api").lines

        assertFalse(lines.any { it.contains("weak") })
        assertFalse(lines.any { it.contains("ThrowIllegalStateExceptionFromCString") })
    }


    @Test
    fun `C++ pointer with spelling uses spelling cast`() {
        val paramType = PointerType(CharType, spelling = "MyCharPtr")
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "takes_alias",
                        parameters = listOf(Parameter("p", paramType, nsConsumed = false)),
                ),
                "knifunptr_takes_alias",
        ).lines

        assertTrue(lines.any { it.contains("(MyCharPtr)(p0)") }, lines.joinToString("\n"))
    }

    @Test
    fun `C++ LV reference return uses ampersand prefix`() {
        val refReturn = PointerType(IntegerType(4, true, "int"), isLVReference = true)
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function("ref_ret", returnType = refReturn),
                "knifunptr_ref_ret",
        ).lines

        assertTrue(lines.any { it.contains("return (int*)&(ref_ret());") }, lines.joinToString("\n"))
    }

    @Test
    fun `const already-prefixed base type avoids duplicate const`() {
        val paramType = PointerType(PointerType(IntegerType(4, true, "const int"), pointeeIsConst = true))
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "takes_const_int_pp",
                        parameters = listOf(Parameter(null, paramType, nsConsumed = false)),
                ),
                "knifunptr_takes_const_int_pp",
        ).lines

        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("const int** p0"), joined)
        assertFalse(joined.contains("const const int**"), joined)
    }


    @Test
    fun `C++ pointer spelling with LV reference appends star`() {
        val paramType = PointerType(IntegerType(4, true, "int"), isLVReference = true, spelling = "IntRef")
        val lines = generator(Language.CPP).generateCCalleeWrapper(
                function(
                        "takes_ref_alias",
                        parameters = listOf(Parameter("p", paramType, nsConsumed = false)),
                ),
                "knifunptr_takes_ref_alias",
        ).lines

        assertTrue(lines.any { it.contains("(IntRef)*(p0)") }, lines.joinToString("\n"))
    }

    @Test
    fun `blank declarationSpelling skips weak function decl`() {
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true).generateCCalleeWrapper(
                function("blank_spell", declarationSpelling = "   \n  "),
                "knifunptr_blank_spell",
        ).lines

        assertTrue(lines.any { it.contains("if (&blank_spell == nullptr)") })
        assertFalse(lines.any { it.contains("__attribute__((weak))") })
    }

    @Test
    fun `declaration-only global without spelling skips weak path`() {
        val g = global(
                name = "no_spell_global",
                type = IntegerType(4, true, "int"),
                isDeclarationOnly = true,
                declarationSpelling = null,
        )
        val lines = generator(Language.CPP, enableUndefinedApiProtection = true)
                .generateCGlobalGetter(g, "knifunptr_no_spell_global").lines

        assertFalse(lines.any { it.contains("weak") })
        assertFalse(lines.any { it.contains("ThrowIllegalStateExceptionFromCString") })
    }

    @Test
    fun `C with undefined API protection does not emit C++ fallback`() {
        val lines = generator(Language.C, enableUndefinedApiProtection = true).generateCCalleeWrapper(
                function("c_api", declarationSpelling = "void c_api(void)"),
                "knifunptr_c_api",
        ).lines

        assertFalse(lines.any { it.contains("ThrowIllegalStateExceptionFromCString") })
        assertFalse(lines.any { it.contains("weak") })
    }

    private object EmptyNativeIndex : NativeIndex() {
        override val structs: Collection<StructDecl> = emptyList()
        override val enums: Collection<EnumDef> = emptyList()
        override val objCClasses: Collection<ObjCClass> = emptyList()
        override val objCProtocols: Collection<ObjCProtocol> = emptyList()
        override val objCCategories: Collection<ObjCCategory> = emptyList()
        override val typedefs = emptyList<TypedefDef>()
        override val functions = emptyList<FunctionDecl>()
        override val macroConstants = emptyList<org.jetbrains.kotlin.native.interop.indexer.ConstantDef>()
        override val wrappedMacros = emptyList<org.jetbrains.kotlin.native.interop.indexer.WrappedMacroDef>()
        override val globals = emptyList<GlobalDecl>()
        override val includedHeaders: Collection<HeaderId> = emptyList()
    }
}
