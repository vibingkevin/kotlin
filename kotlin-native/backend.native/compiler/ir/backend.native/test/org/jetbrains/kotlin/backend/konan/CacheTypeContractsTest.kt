/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.*
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryTypeProjection
import org.jetbrains.kotlin.backend.common.serialization.encodings.ClassFlags
import org.jetbrains.kotlin.backend.common.serialization.proto.*
import org.jetbrains.kotlin.metadata.ProtoBuf
import org.jetbrains.kotlin.types.Variance
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CacheTypeContractsTest {
    private class Reader(private val name: String, private val packageName: String = "sample", private val offset: Int = 0) : IrLibraryFile() {
        var nullable = false
        var arguments = emptyList<Long>()
        var classifierKind = BinarySymbolData.SymbolKind.CLASS_SYMBOL
        var publicSignature = true
        override fun string(index: Int) = when (index - offset) { 0 -> packageName; 1 -> name; else -> error("Unexpected string") }
        override fun type(index: Int): IrType = IrType.newBuilder().setSimple(IrSimpleType.newBuilder()
                .setClassifier(BinarySymbolData.encode(classifierKind, offset))
                .setNullability(if (nullable) IrSimpleTypeNullability.MARKED_NULLABLE else IrSimpleTypeNullability.NOT_SPECIFIED)
                .addAllArgument(arguments)).build()
        override fun signature(index: Int): IdSignature = if (publicSignature) IdSignature.newBuilder().setPublicSig(
                CommonIdSignature.newBuilder().addPackageFqName(offset).addDeclarationFqName(offset + 1)).build()
                else IdSignature.newBuilder().setLocalSig(LocalSignature.newBuilder().addLocalFqName(offset)).build()
        override fun declaration(index: Int): IrDeclaration = error("Bodies must not be read")
        override fun expressionBody(index: Int): IrExpression = error("Bodies must not be read")
        override fun statementBody(index: Int): IrStatement = error("Bodies must not be read")
        override fun debugInfo(index: Int): String? = null
        override fun fileEntry(index: Int): FileEntry? = null
    }

    private fun flags(kind: ProtoBuf.Class.Kind = ProtoBuf.Class.Kind.CLASS, data: Boolean = false, value: Boolean = false,
                      external: Boolean = false, modality: ProtoBuf.Modality = ProtoBuf.Modality.FINAL): Long =
            IrFlags.getClassFlags(false, ProtoBuf.Visibility.PUBLIC, modality, kind, false, data, external, false, value, false, false).toLong()

    private fun contract(reader: Reader, classFlags: Long = flags(), generic: Boolean = false, fileAnnotated: Boolean = false,
                         library: String = "sample", supers: List<Int> = emptyList()): String? {
        val signatures = IdSignatureDeserializer(reader, null, IrInterningService())
        val declaration = IrClass.newBuilder().setBase(IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(0).setFlags(classFlags))
                .setName(0).addAllSuperType(supers)
        if (generic) declaration.addTypeParameter(IrTypeParameter.newBuilder()
                .setBase(IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(0)).setName(0))
        val header = CacheTypeContracts.ClassHeader(declaration.build(), reader, signatures, library, fileAnnotated)
        return CacheTypeContracts().contract(0, reader, signatures) { header }
    }

    @Test
    fun `reference kinds include ordinary data interface object enum and sealed classes`() {
        val reader = Reader("User")
        for (kind in listOf(ProtoBuf.Class.Kind.CLASS, ProtoBuf.Class.Kind.INTERFACE, ProtoBuf.Class.Kind.OBJECT, ProtoBuf.Class.Kind.ENUM_CLASS)) {
            assertNotNull(contract(reader, flags(kind)), kind.name)
        }
        assertNotNull(contract(reader, flags(data = true)))
        assertNotNull(contract(reader, flags(modality = ProtoBuf.Modality.SEALED)))
        assertNull(contract(reader, flags(ProtoBuf.Class.Kind.ANNOTATION_CLASS)))
    }

    @Test
    fun `intrinsics include Any and every primitive array but exclude unsigned and generic arrays`() {
        for (name in listOf("Any", "BooleanArray", "ByteArray", "ShortArray", "IntArray", "LongArray", "CharArray", "FloatArray", "DoubleArray")) {
            val reader = Reader(name, "kotlin")
            assertNotNull(CacheTypeContracts().contract(0, reader, IdSignatureDeserializer(reader, null, IrInterningService())), name)
        }
        for (name in listOf("UInt", "ULong", "Array", "Function0")) {
            val reader = Reader(name, "kotlin")
            assertNull(CacheTypeContracts().contract(0, reader, IdSignatureDeserializer(reader, null, IrInterningService())), name)
        }
    }

    @Test
    fun `reference contracts normalize indices and distinguish identity nullability and class headers`() {
        val original = contract(Reader("User"))
        assertEquals(original, contract(Reader("User", offset = 100)))
        assertNotEquals(original, contract(Reader("Other")))
        assertNotEquals(original, contract(Reader("User", packageName = "other")))
        assertNotEquals(original, contract(Reader("User"), library = "other"))
        assertNotEquals(original, contract(Reader("User").apply { nullable = true }))
        assertNotEquals(original, contract(Reader("User"), flags(data = true)))
        assertNotEquals(original, contract(Reader("User"), flags(modality = ProtoBuf.Modality.ABSTRACT)))
    }

    @Test
    fun `unsupported or unresolved types retain conservative dependencies`() {
        assertNull(contract(Reader("User"), flags(value = true)))
        assertNull(contract(Reader("User"), flags(external = true)))
        assertNull(contract(Reader("User"), generic = true))
        assertNull(contract(Reader("User"), fileAnnotated = true))
        assertNull(contract(Reader("NativePointed", packageName = "kotlinx.cinterop")))
        assertNull(contract(Reader("PlatformClass", packageName = "platform.test")))
        assertNull(contract(Reader("User").apply { classifierKind = BinarySymbolData.SymbolKind.TYPE_PARAMETER_SYMBOL }))
        assertNull(contract(Reader("User").apply { publicSignature = false }))
        assertNull(contract(Reader("User").apply { arguments = listOf(BinaryTypeProjection.encodeType(Variance.INVARIANT, 0)) }))
        assertNull(contract(Reader("User"), supers = listOf(0)), "Cyclic ancestry must fall back")
        assertNull(contract(Reader("User".repeat(3000))), "Oversized reference headers must fall back before writing the sidecar")
        val reader = Reader("Missing")
        assertNull(CacheTypeContracts().contract(0, reader, IdSignatureDeserializer(reader, null, IrInterningService())))
    }

    @Test
    fun `enum self ancestry is admitted without admitting generic parameter types`() {
        val reader = object : IrLibraryFile() {
            override fun string(index: Int) = listOf("sample", "Status", "kotlin", "Enum")[index]
            override fun type(index: Int): IrType = IrType.newBuilder().setSimple(IrSimpleType.newBuilder()
                    .setClassifier(BinarySymbolData.encode(BinarySymbolData.SymbolKind.CLASS_SYMBOL, index)).apply {
                        if (index == 1) addArgument(BinaryTypeProjection.encodeType(Variance.INVARIANT, 0))
                    }).build()
            override fun signature(index: Int): IdSignature = IdSignature.newBuilder().setPublicSig(CommonIdSignature.newBuilder()
                    .addPackageFqName(index * 2).addDeclarationFqName(index * 2 + 1)).build()
            override fun declaration(index: Int): IrDeclaration = error("Not needed")
            override fun expressionBody(index: Int): IrExpression = error("Bodies must not be read")
            override fun statementBody(index: Int): IrStatement = error("Bodies must not be read")
            override fun debugInfo(index: Int): String? = null
            override fun fileEntry(index: Int): FileEntry? = null
        }
        val signatures = IdSignatureDeserializer(reader, null, IrInterningService())
        val declaration = IrClass.newBuilder().setBase(IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(0)
                .setFlags(flags(ProtoBuf.Class.Kind.ENUM_CLASS))).setName(1).addSuperType(1).build()
        val header = CacheTypeContracts.ClassHeader(declaration, reader, signatures, "sample")
        val policy = CacheTypeContracts()
        assertNotNull(policy.contract(0, reader, signatures) { header })
        assertNull(policy.contract(1, reader, signatures) { header }, "Enum<Status> itself is still a generic signature")
    }

    @Test
    fun `reference ancestry changes and unsupported bases invalidate contracts`() {
        val childReader = Reader("Child")
        val baseReader = Reader("Base")
        val childSignatures = IdSignatureDeserializer(childReader, null, IrInterningService())
        val baseSignatures = IdSignatureDeserializer(baseReader, null, IrInterningService())
        fun header(reader: IrLibraryFile, signatures: IdSignatureDeserializer, classFlags: Long, supers: List<Int>) =
                CacheTypeContracts.ClassHeader(IrClass.newBuilder().setBase(IrDeclarationBase.newBuilder()
                        .setSymbol(0).setOriginName(0).setFlags(classFlags)).setName(0).addAllSuperType(supers).build(),
                        reader, signatures, "sample")
        // Read the child's supertype in the base reader, so local index 0 denotes Base rather than Child.
        val child = header(baseReader, baseSignatures, flags(), listOf(0))
        fun contractWithBase(baseFlags: Long): String? = CacheTypeContracts().contract(0, childReader, childSignatures) {
            if (it.declarationFqName == "Child") child else header(baseReader, baseSignatures, baseFlags, emptyList())
        }
        val original = contractWithBase(flags())
        assertNotNull(original)
        assertNotEquals(original, contractWithBase(flags(modality = ProtoBuf.Modality.ABSTRACT)))
        assertNull(contractWithBase(flags(value = true)))
        assertNull(contractWithBase(flags(external = true)))
    }
}
