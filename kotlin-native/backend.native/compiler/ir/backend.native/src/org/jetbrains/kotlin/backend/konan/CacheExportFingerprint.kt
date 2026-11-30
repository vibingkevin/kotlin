/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.IrLibraryFile
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryNameAndType
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.encodings.FunctionFlags
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFile
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFunction
import org.jetbrains.kotlin.library.encodings.WobblyTF8
import org.jetbrains.kotlin.protobuf.CodedInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Shared by per-file and monolithic caches. Include serialized IR by default; omit only signature
 * debug info, ordinary non-inline function implementations and source coordinates outside retained bodies.
 * Property accessor bodies are retained: their shape (e.g. a trivial val getter) affects caller codegen.
 * Table references are resolved by value, so strings/types introduced by an omitted body cannot
 * change a declaration's fingerprint.
 * Unrecognized wire fields or recursive table entries use the caller's full-file fallback.
 */
internal class CacheExportFingerprint(private val reader: IrLibraryFile) {
    private class UnsupportedFormat : RuntimeException()

    private data class TableKey(val kind: String, val index: Int, val inlineBody: Boolean)

    private val tables = mutableMapOf<TableKey, ByteArray>()
    private val visiting = mutableSetOf<TableKey>()
    private val localIds = mutableMapOf<Pair<String, Long>, Int>()
    private var retainsCoordinates = false

    fun fingerprint(file: IrFile, fullFile: () -> String): String = try {
        val digest = MessageDigest.getInstance("SHA-256")
        append(digest, message("IrFile", file.toByteArray(), implementation = false, inlineBody = false))
        // Callers copy inline bodies with their offsets; Debug line numbers also need the file's line table.
        if (retainsCoordinates) append(digest, when {
            file.hasFileEntry() -> message("FileEntry", file.fileEntry.toByteArray(), implementation = true, inlineBody = false)
            file.hasFileEntryId() -> reference("fileEntry", file.fileEntryId, inlineBody = false)
            else -> throw UnsupportedFormat()
        })
        "exports-v1:" + digest.digest().hex()
    } catch (_: UnsupportedFormat) {
        "content-v1:" + fullFile()
    } catch (e: IllegalArgumentException) {
        // KLIB table readers reject nested buffer.use; fall back like an unsupported export shape.
        if (e.message?.contains("use {} cannot be called recursively") != true) throw e
        "content-v1:" + fullFile()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun append(digest: MessageDigest, bytes: ByteArray) {
        digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }

    private fun number(value: Long) = ByteBuffer.allocate(8).putLong(value).array()

    // Types, signatures, strings and file entries are context-free values shared by retained and omitted code.
    private fun reference(kind: String, index: Int, inlineBody: Boolean): ByteArray {
        val key = TableKey(kind, index, inlineBody && kind in BODY_TABLES)
        return tables.getOrPut(key) {
            if (!visiting.add(key)) throw UnsupportedFormat()
            try {
                when (kind) {
                    "string" -> WobblyTF8.encode(reader.string(index))
                    "type" -> message("IrType", reader.type(index).toByteArray(), implementation = true, inlineBody = false)
                    "signature" -> message("IdSignature", reader.signature(index).toByteArray(), implementation = true, inlineBody = false)
                    "declaration" -> message("IrDeclaration", reader.declaration(index).toByteArray(), implementation = false, key.inlineBody)
                    "expression" -> message("IrExpression", reader.expressionBody(index).toByteArray(), implementation = true, key.inlineBody)
                    "statement" -> message("IrStatement", reader.statementBody(index).toByteArray(), implementation = true, key.inlineBody)
                    "fileEntry" -> message("FileEntry", (reader.fileEntry(index) ?: throw UnsupportedFormat()).toByteArray(),
                            implementation = true, inlineBody = false)
                    else -> throw UnsupportedFormat()
                }
            } finally {
                visiting.remove(key)
            }
        }
    }

    private fun scalar(kind: String, value: Long, inlineBody: Boolean): ByteArray = when (kind) {
        "string", "type", "signature", "declaration", "expression", "statement", "fileEntry" -> reference(kind, value.toInt(), inlineBody)
        "symbol" -> {
            val symbol = BinarySymbolData.decode(value)
            number(value and 0xff) + reference("signature", symbol.signatureId, inlineBody = false)
        }
        "nameType" -> {
            val pair = BinaryNameAndType.decode(value)
            val digest = MessageDigest.getInstance("SHA-256")
            append(digest, reference("string", pair.nameIndex, inlineBody = false))
            append(digest, reference("type", pair.typeIndex, inlineBody = false))
            digest.digest()
        }
        "argument" -> if (value == 0L) number(0) else number(value and 3) + reference("type", (value ushr 2).toInt(), inlineBody = false)
        // Local IDs are allocation counters, including declarations in bodies we intentionally omit.
        // Renumber on first retained use, preserving identity between definitions and references.
        "local", "scoped" -> number(localIds.getOrPut(kind to value) { localIds.size }.toLong())
        "number" -> number(value)
        else -> throw UnsupportedFormat()
    }

    private fun message(name: String, bytes: ByteArray, implementation: Boolean, inlineBody: Boolean): ByteArray {
        val schema = SCHEMA[name] ?: throw UnsupportedFormat()
        val digest = MessageDigest.getInstance("SHA-256")
        append(digest, name.toByteArray(Charsets.UTF_8))
        val input = CodedInputStream.newInstance(bytes)
        val isInline = name == "IrFunction" && FunctionFlags.decode(IrFunction.parseFrom(bytes).base.base.flags).isInline
        // Never erase local helper bodies inside a retained inline/default/initializer body.
        val omitBody = name == "IrFunction" && !implementation && !isInline
        while (!input.isAtEnd) {
            val tag = input.readTag()
            val field = tag ushr 3
            var rule = schema[field] ?: throw UnsupportedFormat()
            val wire = tag and 7
            // Callers copy inline bodies, so their source coordinates affect Debug stepping.
            val coordinates = rule.startsWith("coord:")
            if (coordinates) {
                rule = rule.removePrefix("coord:")
                if (inlineBody) retainsCoordinates = true
            }
            if (rule == "skip" || coordinates && !inlineBody || name == "IrFunctionBase" && field == 7 && !implementation) {
                if (!input.skipField(tag)) throw UnsupportedFormat()
                continue
            }
            fun emit(value: ByteArray) {
                append(digest, number(field.toLong()))
                append(digest, value)
            }
            val childImplementation = when {
                name == "IrProperty" && field in 4..5 -> true
                name == "IrFunction" && field == 1 -> !omitBody
                name == "IrConstructor" && field == 1 -> true
                else -> implementation
            }
            val childInlineBody = inlineBody || isInline && field == 1
            when {
                rule.startsWith("message:") -> {
                    if (wire != 2) throw UnsupportedFormat()
                    emit(message(rule.removePrefix("message:"), input.readByteArray(), childImplementation, childInlineBody))
                }
                rule == "text" -> {
                    if (wire != 2) throw UnsupportedFormat()
                    emit(input.readByteArray())
                }
                wire == 2 -> {
                    // All non-message length-delimited fields in this schema are packed scalars.
                    val packed = CodedInputStream.newInstance(input.readByteArray())
                    while (!packed.isAtEnd) emit(scalar(rule, packed.readRawVarint64(), childInlineBody))
                }
                wire == 0 -> emit(scalar(rule, input.readRawVarint64(), childInlineBody))
                wire == 1 -> emit(scalar(rule, input.readFixed64(), childInlineBody))
                wire == 5 -> emit(scalar(rule, input.readFixed32().toLong(), childInlineBody))
                else -> throw UnsupportedFormat()
            }
        }
        return digest.digest()
    }

    companion object {
        private val BODY_TABLES = setOf("declaration", "expression", "statement")

        // Mirrors KotlinIr.proto, including fields that are deliberately omitted. Unknown fields
        // must trigger a full-file fingerprint, rather than silently extending the exclusion list.
        // Scalar rules resolve KLIB table indices and the packed name/type and symbol encodings.
        // `skip` is signature debug info or the file's own line table; `coord:` is kept only inside inline bodies.
        private val SCHEMA: Map<String, Map<Int, String>> = """
            FileEntry 1=text,4=string,2=number,5=number,3=number
            IrFile 1=declaration,2=skip,7=skip,3=string,4=message:IrAnnotation,5=symbol
            CommonIdSignature 1=string,2=string,3=number,6=number,4=number,5=skip
            AccessorIdSignature 1=signature,2=string,3=number,4=number,5=skip
            FileLocalIdSignature 1=signature,2=local
            CompositeSignature 1=signature,2=signature
            LocalSignature 1=string,2=number
            FileSignature
            IdSignature 1=message:CommonIdSignature,2=message:FileLocalIdSignature,3=message:AccessorIdSignature,4=scoped,5=message:CompositeSignature,6=message:LocalSignature,7=message:FileSignature
            IrSimpleTypeLegacy 1=message:IrAnnotation,2=symbol,3=number,4=argument
            IrSimpleType 1=message:IrAnnotation,2=symbol,3=number,4=argument
            IrDynamicType 1=message:IrAnnotation
            IrDefinitelyNotNullType 1=type
            IrErrorType 1=message:IrAnnotation
            IrType 1=message:IrSimpleTypeLegacy,2=message:IrDynamicType,3=message:IrErrorType,4=message:IrDefinitelyNotNullType,5=message:IrSimpleType
            IrBreak 1=number,2=string
            IrBlock 1=message:IrStatement,2=string
            IrReturnableBlock 1=symbol,2=message:IrBlock
            IrInlinedFunctionBlock 1=symbol,2=coord:message:FileEntry,3=message:IrBlock,4=coord:number,5=coord:number,6=coord:fileEntry
            MemberAccessCommonPre_2_4_0 6=message:NullableIrExpression,1=message:IrExpression,2=message:IrExpression,3=message:NullableIrExpression,4=type
            IrCall 1=symbol,2=message:MemberAccessCommonPre_2_4_0,5=message:IrExpression,6=type,3=symbol,4=string
            IrConstructorCall 1=symbol,2=number,3=message:MemberAccessCommonPre_2_4_0,5=message:IrExpression,6=type,4=string
            IrAnnotation 1=symbol,2=number,3=message:MemberAccessCommonPre_2_4_0,5=message:IrExpression,6=type,4=string,7=coord:number
            IrFunctionReference 1=symbol,2=string,3=message:MemberAccessCommonPre_2_4_0,5=message:IrExpression,6=type,4=symbol
            IrLocalDelegatedPropertyReference 1=symbol,2=symbol,3=symbol,4=symbol,5=string
            IrPropertyReference 1=symbol,2=symbol,3=symbol,4=string,5=message:MemberAccessCommonPre_2_4_0,7=message:IrExpression,8=type,6=symbol
            IrRichFunctionReference 1=message:IrExpression,2=symbol,3=symbol,4=message:IrFunction,5=number,6=string
            IrRichPropertyReference 1=message:IrExpression,2=symbol,3=message:IrFunction,4=message:IrFunction,5=string
            IrComposite 1=message:IrStatement,2=string
            IrClassReference 1=symbol,2=type
            IrConst 1=number,2=number,3=number,4=number,5=number,6=number,7=number,8=number,9=number,10=string
            IrContinue 1=number,2=string
            IrDelegatingConstructorCall 1=symbol,2=message:MemberAccessCommonPre_2_4_0,3=message:IrExpression,4=type
            IrDoWhile 1=message:Loop
            IrEnumConstructorCall 1=symbol,2=message:MemberAccessCommonPre_2_4_0,3=message:IrExpression,4=type
            IrGetClass 1=message:IrExpression
            IrGetEnumValue 1=symbol
            FieldAccessCommon 1=symbol,2=symbol,3=message:IrExpression
            IrGetField 1=message:FieldAccessCommon,2=string
            IrGetValue 1=symbol,2=string
            IrGetObject 1=symbol
            IrInstanceInitializerCall 1=symbol
            Loop 1=number,2=message:IrExpression,3=string,4=message:IrExpression,5=string
            IrReturn 1=symbol,2=message:IrExpression
            IrSetField 1=message:FieldAccessCommon,2=message:IrExpression,3=string
            IrSetValue 1=symbol,2=message:IrExpression,3=string
            IrSpreadElement 1=message:IrExpression,2=coord:number,3=coord:number
            IrStringConcat 1=message:IrExpression
            IrThrow 1=message:IrExpression
            IrTry 1=message:IrExpression,2=message:IrStatement,3=message:IrExpression
            IrTypeOp 1=number,2=type,3=message:IrExpression
            IrVararg 1=type,2=message:IrVarargElement
            IrVarargElement 1=message:IrExpression,2=message:IrSpreadElement
            IrWhen 1=message:IrStatement,2=string
            IrWhile 1=message:Loop
            IrFunctionExpression 1=message:IrFunction,2=string
            IrErrorExpression 1=string
            IrErrorCallExpression 1=string,2=message:IrExpression,3=message:IrExpression
            IrDynamicMemberExpression 1=string,2=message:IrExpression
            IrDynamicOperatorExpression 1=number,2=message:IrExpression,3=message:IrExpression
            IrOperationPre_2_4_0 1=message:IrBlock,2=message:IrBreak,3=message:IrCall,4=message:IrClassReference,5=message:IrComposite,6=message:IrConst,7=message:IrContinue,8=message:IrDelegatingConstructorCall,9=message:IrDoWhile,10=message:IrEnumConstructorCall,11=message:IrFunctionReference,12=message:IrGetClass,13=message:IrGetEnumValue,14=message:IrGetField,15=message:IrGetObject,16=message:IrGetValue,17=message:IrInstanceInitializerCall,18=message:IrPropertyReference,19=message:IrReturn,20=message:IrSetField,21=message:IrSetValue,22=message:IrStringConcat,23=message:IrThrow,24=message:IrTry,25=message:IrTypeOp,26=message:IrVararg,27=message:IrWhen,28=message:IrWhile,29=message:IrDynamicMemberExpression,30=message:IrDynamicOperatorExpression,31=message:IrLocalDelegatedPropertyReference,32=message:IrConstructorCall,33=message:IrFunctionExpression,34=message:IrErrorExpression,35=message:IrErrorCallExpression,36=message:IrReturnableBlock,37=message:IrInlinedFunctionBlock,38=message:IrRichFunctionReference,39=message:IrRichPropertyReference
            IrExpression 5=message:IrConst,6=message:IrGetValue,7=message:IrSetValue,8=message:IrCall,9=message:IrConstructorCall,10=message:IrBlock,11=message:IrReturnableBlock,12=message:IrReturn,13=message:IrWhen,14=message:IrTypeOp,15=message:IrGetField,16=message:IrSetField,17=message:IrGetObject,18=message:IrGetClass,19=message:IrClassReference,20=message:IrGetEnumValue,21=message:IrComposite,22=message:IrBreak,23=message:IrContinue,24=message:IrWhile,25=message:IrDoWhile,26=message:IrDelegatingConstructorCall,27=message:IrEnumConstructorCall,28=message:IrInstanceInitializerCall,29=message:IrStringConcat,30=message:IrThrow,31=message:IrTry,32=message:IrVararg,33=message:IrDynamicMemberExpression,34=message:IrDynamicOperatorExpression,35=message:IrLocalDelegatedPropertyReference,36=message:IrFunctionExpression,37=message:IrErrorExpression,38=message:IrErrorCallExpression,39=message:IrFunctionReference,40=message:IrPropertyReference,41=message:IrRichFunctionReference,42=message:IrRichPropertyReference,43=message:IrInlinedFunctionBlock,44=message:IrMissingExpression,1=message:IrOperationPre_2_4_0,2=type,3=coord:number,4=coord:number
            NullableIrExpression 1=message:IrExpression
            IrMissingExpression
            IrDeclarationBase 1=symbol,2=string,3=coord:number,6=coord:number,4=number,5=message:IrAnnotation
            IrFunctionBase 1=message:IrDeclarationBase,2=nameType,3=message:IrTypeParameter,4=message:IrValueParameter,9=message:IrValueParameter,5=message:IrValueParameter,6=message:IrValueParameter,7=statement,10=symbol
            IrFunction 1=message:IrFunctionBase,2=symbol,3=coord:fileEntry
            IrConstructor 1=message:IrFunctionBase
            IrField 1=message:IrDeclarationBase,2=nameType,3=expression
            IrLocalDelegatedProperty 1=message:IrDeclarationBase,2=nameType,3=message:IrVariable,4=message:IrFunction,5=message:IrFunction
            IrProperty 1=message:IrDeclarationBase,2=string,3=message:IrField,4=message:IrFunction,5=message:IrFunction
            IrVariable 1=message:IrDeclarationBase,2=nameType,3=message:IrExpression
            IrValueParameter 1=message:IrDeclarationBase,2=nameType,3=type,4=expression
            IrTypeParameter 1=message:IrDeclarationBase,2=string,3=type
            IrClass 1=message:IrDeclarationBase,2=string,3=message:IrValueParameter,4=message:IrTypeParameter,5=message:IrDeclaration,6=type,7=message:IrInlineClassRepresentation,8=symbol
            IrTypeAlias 1=message:IrDeclarationBase,2=nameType,3=message:IrTypeParameter
            IrEnumEntry 1=message:IrDeclarationBase,2=string,3=expression,4=message:IrClass
            IrAnonymousInit 1=message:IrDeclarationBase,2=statement
            IrDeclaration 1=message:IrAnonymousInit,2=message:IrClass,3=message:IrConstructor,4=message:IrEnumEntry,5=message:IrField,6=message:IrFunction,7=message:IrProperty,8=message:IrTypeParameter,9=message:IrVariable,10=message:IrValueParameter,11=message:IrLocalDelegatedProperty,12=message:IrTypeAlias
            IrBranch 1=message:IrExpression,2=message:IrExpression
            IrBlockBody 1=message:IrStatement
            IrCatch 1=message:IrVariable,2=message:IrExpression
            IrSyntheticBody 1=number
            IrStatement 1=coord:number,8=coord:number,2=message:IrDeclaration,3=message:IrExpression,4=message:IrBlockBody,5=message:IrBranch,6=message:IrCatch,7=message:IrSyntheticBody
            IrInlineClassRepresentation 1=string,2=type
        """.trimIndent().lineSequence().associate { line ->
            val parts = line.split(' ', limit = 2)
            parts[0] to parts.getOrElse(1) { "" }.split(',').filter { it.isNotEmpty() }.associate {
                val field = it.split('=', limit = 2)
                field[0].toInt() to field[1]
            }
        }
    }
}
