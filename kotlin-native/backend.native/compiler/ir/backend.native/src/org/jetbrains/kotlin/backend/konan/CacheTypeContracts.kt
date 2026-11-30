/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.*
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryTypeProjection
import org.jetbrains.kotlin.backend.common.serialization.encodings.ClassFlags
import org.jetbrains.kotlin.backend.common.serialization.proto.IrClass
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFile
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.ir.util.IdSignature
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.components.irOrFail
import org.jetbrains.kotlin.library.metadata.isCInteropLibrary
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.protobuf.ExtensionRegistryLite

/**
 * The single admission policy for parameter and return types in ordinary cache contracts.
 * Unknown types return null: callers must retain their conservative file/external dependencies.
 * Supporting a reference type does not cover its constructors, members, singleton reads or enum operations.
 */
internal class CacheTypeContracts(libraries: Collection<KotlinLibrary> = emptyList()) {
    internal data class ClassHeader(
            val declaration: IrClass,
            val reader: IrLibraryFile,
            val signatures: IdSignatureDeserializer,
            val library: String,
            val hasFileAnnotations: Boolean = false,
    )

    private data class ClassFile(val library: KotlinLibrary, val index: Int)

    // Index package names first; do not parse every dependency's declarations for each cache-building child.
    private val filesByPackage by lazy {
        val result = mutableMapOf<String, MutableList<ClassFile>>()
        for (library in libraries) {
            if (library.isCInteropLibrary()) continue
            library.getFilesWithFqNames().forEachIndexed { index, file ->
                result.getOrPut(file.fqName) { mutableListOf() }.add(ClassFile(library, index))
            }
        }
        result
    }
    private val headersByPackage = java.util.concurrent.ConcurrentHashMap<String, Map<IdSignature.CommonSignature, ClassHeader?>>()

    private fun readPackage(packageName: String): Map<IdSignature.CommonSignature, ClassHeader?> {
        val result = mutableMapOf<IdSignature.CommonSignature, ClassHeader?>()
        for ((library, index) in filesByPackage[packageName].orEmpty()) {
            val reader = IrLibraryFileFromBytes(IrKlibBytesSource(library.irOrFail, index))
            val signatures = IdSignatureDeserializer(reader, null, IrInterningService())
            val file = IrFile.parseFrom(library.irOrFail.irFile(index).codedInputStream, ExtensionRegistryLite.getEmptyRegistry())
            fun collect(declaration: IrClass) {
                val symbol = BinarySymbolData.decode(declaration.base.symbol)
                val signature = publicClassSignature(symbol, reader, signatures)
                if (signature != null) {
                    val header = ClassHeader(declaration, reader, signatures, library.uniqueName, file.annotationCount != 0)
                    // Ambiguous identities cannot safely describe a cross-library ABI.
                    if (result.containsKey(signature)) result[signature] = null else result[signature] = header
                }
                declaration.declarationList.filter { it.hasIrClass() }.forEach { collect(it.irClass) }
            }
            file.declarationIdList.map { reader.declaration(it) }.filter { it.hasIrClass() }.forEach { collect(it.irClass) }
        }
        return result
    }

    fun contract(index: Int, reader: IrLibraryFile, signatures: IdSignatureDeserializer): String? =
            contract(index, reader, signatures) { headersByPackage.computeIfAbsent(it.packageFqName, ::readPackage)[it] }

    internal fun contract(
            index: Int,
            reader: IrLibraryFile,
            signatures: IdSignatureDeserializer,
            resolve: (IdSignature.CommonSignature) -> ClassHeader?,
    ): String? = typeContract(index, reader, signatures, resolve, mutableSetOf())

    private fun typeContract(
            index: Int,
            reader: IrLibraryFile,
            signatures: IdSignatureDeserializer,
            resolve: (IdSignature.CommonSignature) -> ClassHeader?,
            visiting: MutableSet<IdSignature.CommonSignature>,
    ): String? {
        val type = reader.type(index)
        if (!type.hasSimple()) return null
        val simple = type.simple
        // Generic signatures, function types, projections and type annotations are not admitted yet.
        if (simple.annotationCount != 0 || simple.argumentCount != 0) return null
        val signature = publicClassSignature(BinarySymbolData.decode(simple.classifier), reader, signatures) ?: return null
        if (signature.packageFqName == "kotlin" && signature.declarationFqName in intrinsicTypes)
            return "${signature.declarationFqName}:${simple.nullability.number}"
        if (signature.packageFqName == "kotlinx.cinterop" || signature.packageFqName.startsWith("kotlinx.cinterop.") ||
                signature.packageFqName == "platform" || signature.packageFqName.startsWith("platform.")) return null
        val header = resolve(signature) ?: return null
        val declaration = header.declaration
        val flags = ClassFlags.decode(declaration.base.flags)
        if (flags.isValue || flags.isExternal || flags.isExpect || flags.isInner ||
                flags.kind !in referenceKinds || declaration.hasInlineClassRepresentation() ||
                declaration.typeParameterCount != 0 || declaration.base.annotationCount != 0 || header.hasFileAnnotations) return null
        // Kotlin interop wrappers can look like ordinary classes. Their ancestry must also be admitted.
        if (visiting.size >= 32 || !visiting.add(signature)) return null
        try {
            val supers = declaration.superTypeList.map { superIndex ->
                enumSupertype(superIndex, header, signature, flags.kind)
                        ?: typeContract(superIndex, header.reader, header.signatures, resolve, visiting)
                        ?: return null
            }
            // Bodies, members and sealed-subclass lists are deliberately absent: those uses keep their own edges.
            val contract = "reference[${header.library}|${signature.packageFqName}/${signature.declarationFqName}/${signature.id}/${signature.mask}" +
                    "|${declaration.base.flags}|${supers.joinToString(";")}]?${simple.nullability.number}"
            // Bound nested headers; oversized contracts fall back instead of overflowing the sidecar's UTF field.
            return contract.takeIf { it.length <= 8192 }
        } finally {
            visiting.remove(signature)
        }
    }

    // Enum<E> is the sole generic ancestry admitted here; this does not enable generic function signatures.
    private fun enumSupertype(index: Int, header: ClassHeader, owner: IdSignature.CommonSignature, kind: ClassKind): String? {
        if (kind != ClassKind.ENUM_CLASS) return null
        val type = header.reader.type(index)
        if (!type.hasSimple()) return null
        val simple = type.simple
        if (simple.annotationCount != 0 || simple.argumentCount != 1) return null
        val signature = publicClassSignature(BinarySymbolData.decode(simple.classifier), header.reader, header.signatures) ?: return null
        if (signature.packageFqName != "kotlin" || signature.declarationFqName != "Enum") return null
        val argument = BinaryTypeProjection.decode(simple.argumentList.single())
        if (argument.isStarProjection) return null
        val argumentType = header.reader.type(argument.typeIndex)
        if (!argumentType.hasSimple() || argumentType.simple.annotationCount != 0 || argumentType.simple.argumentCount != 0) return null
        if (publicClassSignature(BinarySymbolData.decode(argumentType.simple.classifier), header.reader, header.signatures) != owner) return null
        return "Enum<${argument.variance}:${argumentType.simple.nullability.number}>:${simple.nullability.number}"
    }

    private fun publicClassSignature(symbol: BinarySymbolData, reader: IrLibraryFile, signatures: IdSignatureDeserializer): IdSignature.CommonSignature? {
        if (symbol.kind != BinarySymbolData.SymbolKind.CLASS_SYMBOL || !reader.signature(symbol.signatureId).hasPublicSig()) return null
        // Cached class headers share a deserializer and its mutable signature/interner caches.
        return synchronized(signatures) {
            signatures.deserializeIdSignature(symbol.signatureId) as? IdSignature.CommonSignature
        }
    }

    private companion object {
        val intrinsicTypes = setOf(
                "Boolean", "Byte", "Short", "Int", "Long", "Char", "Float", "Double", "Unit", "Nothing", "String", "Any",
                "BooleanArray", "ByteArray", "ShortArray", "IntArray", "LongArray", "CharArray", "FloatArray", "DoubleArray",
        )
        val referenceKinds = setOf(ClassKind.CLASS, ClassKind.INTERFACE, ClassKind.OBJECT, ClassKind.ENUM_CLASS)
    }
}
