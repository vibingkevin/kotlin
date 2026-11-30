/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm

import kotlinx.cinterop.*
import llvm.*

/**
 * Runs the function-level half of the Kotlin stub generator before bitcode splitting.
 *
 * The clang-stage pass only rematerializes the globals and declarations needed by the
 * assembler. Function attributes must be attached here so they remain with their
 * definitions through llvm-split and llvm-link.
 */
internal fun runKsgPhase(module: LLVMModuleRef, enableStackmap: Boolean) {
    if (!enableStackmap) return
    runKotlinStubGenerator(module)
}

internal fun runKotlinStubGenerator(module: LLVMModuleRef) {
    val context = LLVMGetModuleContext(module) ?: return

    lowerInteropBridgeAnnotationsToAttrs(module)

    var function = LLVMGetFirstFunction(module)
    while (function != null) {
        if (LLVMIsDeclaration(function) == 0) {
            markN2kCalleesFromCaller(function, context)
            markK2nCalleesFromCallSite(function, context)
        }
        function = LLVMGetNextFunction(function)
    }

    applyStubBoundaryNoInline(module)
}

private fun getAnnotationString(element: LLVMValueRef?): String? {
    if (element == null || LLVMIsAConstantStruct(element) == null) return null
    val annotationField = LLVMGetOperand(element, 1) ?: return null
    val global = if (LLVMIsAConstantExpr(annotationField) != null) {
        if (LLVMGetConstOpcode(annotationField) != LLVMOpcode.LLVMGetElementPtr) return null
        LLVMGetOperand(annotationField, 0) ?: return null
    } else {
        annotationField
    }
    if (LLVMIsAGlobalVariable(global) == null) return null
    val initializer = LLVMGetInitializer(global) ?: return null
    if (LLVMIsAConstantDataArray(initializer) == null) return null
    return memScoped {
        val length = alloc<size_tVar>()
        LLVMGetAsString(initializer, length.ptr)?.toKString()
    }
}

private fun getAnnotatedFunction(element: LLVMValueRef?): LLVMValueRef? {
    if (element == null || LLVMIsAConstantStruct(element) == null) return null
    val functionField = LLVMGetOperand(element, 0) ?: return null
    return if (LLVMIsAConstantExpr(functionField) != null &&
            LLVMGetConstOpcode(functionField) == LLVMOpcode.LLVMBitCast) {
        LLVMGetOperand(functionField, 0)
    } else {
        functionField
    }
}

private fun stripBitcastConstantExpr(value: LLVMValueRef?): LLVMValueRef? {
    var current = value ?: return null
    while (LLVMIsAConstantExpr(current) != null && LLVMGetConstOpcode(current) == LLVMOpcode.LLVMBitCast) {
        current = LLVMGetOperand(current, 0) ?: return null
    }
    return current
}

private fun markN2kCalleesFromCaller(caller: LLVMValueRef, context: LLVMContextRef) {
    val callerHasKtstub = hasStringFnAttr(caller, KTSTUB_ATTRIBUTE)
    var block = LLVMGetFirstBasicBlock(caller)
    while (block != null) {
        var instruction = LLVMGetFirstInstruction(block)
        while (instruction != null) {
            if (LLVMIsACallInst(instruction) != null || LLVMIsAInvokeInst(instruction) != null) {
                val callee = stripBitcastConstantExpr(LLVMGetCalledValue(instruction))
                if (callee != null && LLVMIsAFunction(callee) != null && !hasStringFnAttr(callee, N2K_ATTRIBUTE)) {
                    val bridgeFromKtstub = callerHasKtstub && hasStringFnAttr(callee, KONAN_FN_BRIDGE_ATTRIBUTE)
                    val konanStart = LLVMGetValueName(callee)?.toKString() == "Konan_start"
                    if (bridgeFromKtstub || konanStart) {
                        addStringFnAttrIfMissing(callee, context, N2K_ATTRIBUTE)
                    }
                }
            }
            instruction = LLVMGetNextInstruction(instruction)
        }
        block = LLVMGetNextBasicBlock(block)
    }
}

private fun markK2nCalleesFromCallSite(caller: LLVMValueRef, context: LLVMContextRef) {
    var block = LLVMGetFirstBasicBlock(caller)
    while (block != null) {
        var instruction = LLVMGetFirstInstruction(block)
        while (instruction != null) {
            if (LLVMIsACallInst(instruction) != null || LLVMIsAInvokeInst(instruction) != null) {
                if (LLVMGetCallSiteStringAttribute(instruction, LLVMAttributeFunctionIndex, K2N_ATTRIBUTE, K2N_ATTRIBUTE.length) != null) {
                    val callee = stripBitcastConstantExpr(LLVMGetCalledValue(instruction))
                    if (callee != null && LLVMIsAFunction(callee) != null && !hasStringFnAttr(callee, K2N_ATTRIBUTE)) {
                        addStringFnAttrIfMissing(callee, context, K2N_ATTRIBUTE)
                    }
                }
            }
            instruction = LLVMGetNextInstruction(instruction)
        }
        block = LLVMGetNextBasicBlock(block)
    }
}

internal fun hasStringFnAttr(function: LLVMValueRef, name: String): Boolean =
        LLVMGetStringAttributeAtIndex(function, LLVMAttributeFunctionIndex, name, name.length) != null

private fun addStringFnAttrIfMissing(function: LLVMValueRef, context: LLVMContextRef, name: String) {
    if (hasStringFnAttr(function, name)) return
    LLVMAddAttributeAtIndex(
            function,
            LLVMAttributeFunctionIndex,
            LLVMCreateStringAttribute(context, name, name.length, "", 0),
    )
}

private fun addStringFnAttrWithValueIfMissing(
        function: LLVMValueRef,
        context: LLVMContextRef,
        name: String,
        value: String,
) {
    if (hasStringFnAttr(function, name)) return
    LLVMAddAttributeAtIndex(
            function,
            LLVMAttributeFunctionIndex,
            LLVMCreateStringAttribute(context, name, name.length, value, value.length),
    )
}

internal fun lowerInteropBridgeAnnotationsToAttrs(module: LLVMModuleRef) {
    val context = LLVMGetModuleContext(module) ?: return
    val annotations = LLVMGetNamedGlobal(module, "llvm.global.annotations") ?: return
    val initializer = LLVMGetInitializer(annotations) ?: return
    if (LLVMIsAConstantArray(initializer) == null) return

    val keptEntries = mutableListOf<LLVMValueRef>()
    var consumedEntries = 0
    for (index in 0 until LLVMGetNumOperands(initializer)) {
        val entry = LLVMGetOperand(initializer, index) ?: continue
        when (val annotation = getAnnotationString(entry)) {
            EXPORT_FOR_CPP_RUNTIME_ANNOTATION -> {
                getAnnotatedFunction(entry)?.let {
                    addStringFnAttrWithValueIfMissing(
                            it,
                            context,
                            STUBTYPE_ATTRIBUTE,
                            EXPORT_FOR_CPP_RUNTIME_ANNOTATION,
                    )
                }
                consumedEntries++
            }
            in CONSUMED_ANNOTATION_TAGS -> {
                getAnnotatedFunction(entry)?.let { addStringFnAttrIfMissing(it, context, annotation!!) }
                consumedEntries++
            }
            else -> keptEntries += entry
        }
    }
    if (consumedEntries == 0) return

    val elementType = LLVMGetElementType(LLVMTypeOf(initializer) ?: return) ?: return
    if (keptEntries.isEmpty()) {
        LLVMDeleteGlobal(annotations)
        return
    }

    val newArrayType = LLVMArrayType(elementType, keptEntries.size) ?: return
    val newInitializer = memScoped {
        val references = allocArray<LLVMValueRefVar>(keptEntries.size)
        keptEntries.forEachIndexed { index, reference -> references[index] = reference }
        LLVMConstArray2(elementType, references, keptEntries.size.toLong())
    } ?: return

    val temporaryName = "llvm.global.annotations.kn_strip_tmp"
    LLVMSetValueName2(annotations, temporaryName, temporaryName.length.toLong())
    val replacement = LLVMAddGlobal(module, newArrayType, "llvm.global.annotations") ?: return
    LLVMSetInitializer(replacement, newInitializer)
    LLVMSetLinkage(replacement, LLVMLinkage.LLVMAppendingLinkage)
    LLVMSetSection(replacement, "llvm.metadata")
    LLVMDeleteGlobal(annotations)
}

private fun isExportForCppRuntime(function: LLVMValueRef): Boolean {
    val attribute = LLVMGetStringAttributeAtIndex(
            function,
            LLVMAttributeFunctionIndex,
            STUBTYPE_ATTRIBUTE,
            STUBTYPE_ATTRIBUTE.length,
    ) ?: return false
    return memScoped {
        val length = alloc<IntVar>()
        val value = LLVMGetStringAttributeValue(attribute, length.ptr) ?: return@memScoped false
        value.readBytes(length.value).toKString() == EXPORT_FOR_CPP_RUNTIME_ANNOTATION
    }
}

private fun applyStubBoundaryNoInline(module: LLVMModuleRef) {
    val context = LLVMGetModuleContext(module) ?: return
    val alwaysInlineKind = LLVMGetEnumAttributeKindForName("alwaysinline", "alwaysinline".length.toLong())
    val noInlineKind = LLVMGetEnumAttributeKindForName("noinline", "noinline".length.toLong())

    var function = LLVMGetFirstFunction(module)
    while (function != null) {
        if (LLVMIsDeclaration(function) == 0 && isStubBoundary(function)) {
            if (LLVMGetEnumAttributeAtIndex(function, LLVMAttributeFunctionIndex, alwaysInlineKind) != null) {
                LLVMRemoveEnumAttributeAtIndex(function, LLVMAttributeFunctionIndex, alwaysInlineKind)
            }
            if (LLVMGetEnumAttributeAtIndex(function, LLVMAttributeFunctionIndex, noInlineKind) == null) {
                LLVMAddAttributeAtIndex(
                        function,
                        LLVMAttributeFunctionIndex,
                        LLVMCreateEnumAttribute(context, noInlineKind, 1),
                )
            }
        }
        function = LLVMGetNextFunction(function)
    }
}

private fun isStubBoundary(function: LLVMValueRef): Boolean =
        hasStringFnAttr(function, KONAN_FN_BRIDGE_ATTRIBUTE) ||
                hasStringFnAttr(function, K2N_ATTRIBUTE) ||
                hasStringFnAttr(function, KTSTUB_ATTRIBUTE) ||
                isExportForCppRuntime(function)

private const val K2N_ATTRIBUTE = "k2n"
private const val KTSTUB_ATTRIBUTE = "ktstub"
private const val N2K_ATTRIBUTE = "n2k"
private const val KONAN_FN_BRIDGE_ATTRIBUTE = "konan-fn-bridge"
private const val STUBTYPE_ATTRIBUTE = "stubtype"
private const val EXPORT_FOR_CPP_RUNTIME_ANNOTATION = "export_for_cpp_runtime_k"

private val CONSUMED_ANNOTATION_TAGS = setOf(K2N_ATTRIBUTE, KTSTUB_ATTRIBUTE)
