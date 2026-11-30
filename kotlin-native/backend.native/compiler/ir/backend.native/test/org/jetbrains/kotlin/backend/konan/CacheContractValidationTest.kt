/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.*
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryNameAndType
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.proto.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path

class CacheContractValidationTest {
    private val base = IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(0).build()
    private val parameter = IrValueParameter.newBuilder().setBase(base).setNameType(BinaryNameAndType.encode(2, 0)).build()

    private open class Reader : IrLibraryFile() {
        override fun string(index: Int) = listOf("kotlin", "Int", "argument")[index]
        override fun type(index: Int): IrType = IrType.newBuilder().setSimple(IrSimpleType.newBuilder()
                .setClassifier(BinarySymbolData.encode(BinarySymbolData.SymbolKind.CLASS_SYMBOL, 0))).build()
        override fun signature(index: Int): IdSignature = IdSignature.newBuilder().setPublicSig(
                CommonIdSignature.newBuilder().addPackageFqName(0).addDeclarationFqName(1)).build()
        override fun declaration(index: Int): IrDeclaration = error("No declaration lookup expected")
        override fun expressionBody(index: Int): IrExpression = error("No body lookup expected")
        override fun statementBody(index: Int): IrStatement = error("No body lookup expected")
        override fun debugInfo(index: Int): String? = null
        override fun fileEntry(index: Int): FileEntry? = null
    }

    private fun contract(init: IrFunctionBase.Builder.() -> Unit): String? {
        val reader = Reader()
        val function = IrFunction.newBuilder().setBase(IrFunctionBase.newBuilder()
                .setBase(base).setNameType(BinaryNameAndType.encode(2, 0)).addRegularParameter(parameter).apply(init)).build()
        return CacheSymbolDependencies.Contracts().ordinaryContract(function, reader,
                IdSignatureDeserializer(reader, null, IrInterningService()))
    }

    @Test
    fun `external suspend expect and fake override functions require conservative invalidation`() {
        assertNotNull(contract { })
        for (flags in listOf(IrFlags.IS_EXTERNAL_FUNCTION.toFlags(true), IrFlags.IS_SUSPEND.toFlags(true),
                IrFlags.IS_EXPECT_FUNCTION.toFlags(true),
                IrFlags.MEMBER_KIND.toFlags(org.jetbrains.kotlin.metadata.ProtoBuf.MemberKind.FAKE_OVERRIDE))) {
            assertNull(contract { setBase(base.toBuilder().setFlags(flags.toLong())) }, "flags=$flags")
        }
    }

    @Test
    fun `receiver generic context and annotated functions require conservative invalidation`() {
        val annotation = IrAnnotation.newBuilder().setSymbol(0).setConstructorTypeArgumentsCount(0).build()
        val generic = IrTypeParameter.newBuilder().setBase(base).setName(2).build()
        val modifications = listOf<IrFunctionBase.Builder.() -> Unit>(
                { setBase(base.toBuilder().addAnnotation(annotation)) },
                { addTypeParameter(generic) }, { setDispatchReceiver(parameter) },
                { setExtensionReceiver(parameter) }, { addContextParameter(parameter) },
                { setCompanionExtensionClass(0) })
        for (modify in modifications) assertNull(contract(modify))
    }

    @Test
    fun `annotated default and vararg parameters require conservative invalidation`() {
        val annotation = IrAnnotation.newBuilder().setSymbol(0).setConstructorTypeArgumentsCount(0).build()
        for (modified in listOf(
                parameter.toBuilder().setBase(base.toBuilder().addAnnotation(annotation)),
                parameter.toBuilder().setDefaultValue(0), parameter.toBuilder().setVarargElementType(0))) {
            assertNull(contract { clearRegularParameter(); addRegularParameter(modified) })
        }
    }

    @Test
    fun `invalid sidecar sizes duplicate keys and trailing data are rejected`(@TempDir directory: Path) {
        val file = directory.resolve("symbol_deps")
        fun write(body: DataOutputStream.() -> Unit) {
            DataOutputStream(Files.newOutputStream(file)).use { output ->
                output.writeInt(1)
                output.writeUTF("exports")
                output.body()
            }
        }
        for (count in listOf(-1, 1_000_001)) {
            write { writeInt(count) }
            assertNull(CacheSymbolDependencies.read(file), "file count=$count")
        }
        for (count in listOf(-2, 1_000_001)) {
            write { writeInt(1); writeUTF("lib"); writeUTF("A"); writeInt(count) }
            assertNull(CacheSymbolDependencies.read(file), "contract count=$count")
        }
        write {
            writeInt(2)
            repeat(2) { writeUTF("lib"); writeUTF("A"); writeInt(-1) }
        }
        assertNull(CacheSymbolDependencies.read(file), "Duplicate providers are corrupt")
        write { writeInt(0); writeByte(7) }
        assertNull(CacheSymbolDependencies.read(file), "Trailing bytes must not be accepted")
        write { writeInt(0) }
        assertEquals(CacheSymbolDependencies.Snapshot(emptyMap(), "exports"), CacheSymbolDependencies.read(file))
    }

    @Test
    fun `library summary validation rejects malformed lengths prefixes and hex digits`() {
        val valid = "library-contract-v1:" + "0a".repeat(32)
        assertTrue(CacheLibraryContracts.isValid(valid))
        for (invalid in listOf(null, "", "wrong-prefix:" + "a".repeat(64), valid.dropLast(1), valid + "a",
                "library-contract-v1:" + "g".repeat(64), "library-contract-v1:" + "A".repeat(64))) {
            assertFalse(CacheLibraryContracts.isValid(invalid), invalid)
        }
    }

    @Test
    fun `malformed properties metadata uses the conservative fallback`(@TempDir directory: Path) {
        val file = directory.resolve("metadata.properties")
        file.toFile().writeText("exportsFingerprint=\\uQQQQ")
        assertNull(CacheLibraryContracts.readMetadata(file))
        file.toFile().writeText("compilerFingerprint=unrelated")
        assertNull(CacheLibraryContracts.readMetadata(file))
    }

    @Test
    fun `nested klib buffer use falls back but unrelated invalid arguments are not swallowed`() {
        val file = IrFile.newBuilder().addDeclarationId(0).build()
        fun fingerprint(failure: IllegalArgumentException): String {
            val reader = object : Reader() {
                override fun declaration(index: Int): IrDeclaration = throw failure
            }
            return CacheExportFingerprint(reader).fingerprint(file) { "original-content" }
        }
        assertEquals("content-v1:original-content", fingerprint(IllegalArgumentException("use {} cannot be called recursively")))
        val invalid = IllegalArgumentException("unexpected schema error")
        assertSame(invalid, assertThrows(IllegalArgumentException::class.java) { fingerprint(invalid) })
        val noMessage = IllegalArgumentException()
        assertSame(noMessage, assertThrows(IllegalArgumentException::class.java) { fingerprint(noMessage) })
    }

    @Test
    fun `cache metadata preserves all optional fingerprints and absent dependencies`() {
        val hash = FingerprintHash.fromString("0.0")!!
        val metadata = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata(
                hash, org.jetbrains.kotlin.konan.target.KonanTarget.MACOS_ARM64,
                org.jetbrains.kotlin.konan.target.KonanTarget.OHOS_ARM64, "compiler", "runtime", null,
                "library-contract-v1:" + "a".repeat(64), true)
        val writer = java.io.StringWriter()
        org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.serialize(writer, metadata)
        val restored = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.deserialize(
                java.io.StringReader(writer.toString()))
        assertEquals("runtime", restored.runtimeFingerprint)
        assertNull(restored.dependenciesFingerprint)
        assertEquals(metadata.exportsFingerprint, restored.exportsFingerprint)
        assertEquals(true, restored.icSymbolCache)
    }
}
