/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.dfx.leakcanary.kcp.ir

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge
import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge.TargetKind
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrVariableSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Insert TrackRememberProxy / registerJobForAutomaticLeakWatch from FIR targets.
 * Collect-then-rewrite.
 */
class RememberIrGen : IrGenerationExtension {

    private data class PendingInsert(
        val kind: TargetKind,
        val function: IrFunction,
        val irFile: IrFile,
        val varName: String,
        val targetSymbol: IrVariableSymbol,
    )

    @OptIn(UnsafeDuringIrConstructionAPI::class)
    override fun generate(
        moduleFragment: IrModuleFragment,
        pluginContext: IrPluginContext,
    ) {
        val trackRememberSymbol = moduleFragment.files
            .flatMap { it.declarations }
            .filterIsInstance<IrSimpleFunction>()
            .firstOrNull { it.name.asString() == PROXY_NAME }
            ?.symbol
            ?: error(
                "$PROXY_NAME not found in module - add same-module " +
                    "@Composable fun TrackRememberProxy(value: Any?, tag: String)",
            )
        val registerJobSymbol = pluginContext.referenceFunctions(
            CallableId(FqName(REGISTER_JOB_PACKAGE), Name.identifier(REGISTER_JOB_NAME)),
        ).firstOrNull()
            ?: error(
                "$REGISTER_JOB_NAME not found - ensure project depends on :leakcanary",
            )

        println(
            "[leakcanary-kcp instrument] start! firTargets=${RememberBridge.varsByFile.size} " +
                "files=${moduleFragment.files.size}",
        )

        val pending = mutableListOf<PendingInsert>()

        moduleFragment.files.forEach { irFile ->
            val firTargets = RememberBridge.varsByFile.filter {
                pathMatches(it.filePath, irFile.fileEntry.name)
            }
            if (firTargets.isEmpty()) return@forEach

            irFile.acceptChildrenVoid(object : IrVisitorVoid() {
                var currentFunction: IrFunction? = null

                override fun visitElement(element: IrElement) {
                    element.acceptChildrenVoid(this)
                }

                override fun visitFunction(declaration: IrFunction) {
                    val prev = currentFunction
                    currentFunction = declaration
                    declaration.acceptChildrenVoid(this)
                    currentFunction = prev
                }

                override fun visitVariable(declaration: IrVariable) {
                    val fn = currentFunction
                    val targets = firTargets.filter {
                        declaration.startOffset <= it.startOffset &&
                            declaration.endOffset >= it.endOffset &&
                            declaration.name.asString() == it.varName
                    }
                    when {
                        targets.size > 1 -> {
                            println(
                                "[leakcanary-kcp instrument] error more than 1 target: " +
                                    "file=${irFile.fileEntry.name} var=${declaration.name}",
                            )
                        }
                        targets.size == 1 && fn != null -> {
                            val kind = targets.single().kind
                            if (kind == TargetKind.Remember && isUnsafeRememberType(declaration)) {
                                println(
                                    "[leakcanary-kcp instrument] skip unsafe remember: " +
                                        "var=${declaration.name} type=${declaration.type}",
                                )
                            } else {
                                pending.add(
                                    PendingInsert(
                                        kind = kind,
                                        function = fn,
                                        irFile = irFile,
                                        varName = declaration.name.asString(),
                                        targetSymbol = declaration.symbol,
                                    ),
                                )
                            }
                        }
                    }
                    super.visitVariable(declaration)
                }
            })
        }

        var insertCount = 0
        pending.groupBy { it.function to it.kind }.forEach { (key, inserts) ->
            val (fn, kind) = key
            val hookSymbol: IrSimpleFunctionSymbol =
                if (kind == TargetKind.Remember) trackRememberSymbol else registerJobSymbol
            val targetMap = inserts.associate { it.targetSymbol to it.varName }
            val sample = inserts.first()
            fn.transform(
                RememberVarRewriter(
                    pluginContext = pluginContext,
                    irFile = sample.irFile,
                    irFunction = fn,
                    hookSymbol = hookSymbol,
                    targetKind = kind,
                    targets = targetMap,
                ),
                null,
            )
            inserts.forEach { item ->
                println(
                    "[leakcanary-kcp instrument] insert $kind hook success: " +
                        "filepath=${item.irFile.fileEntry.name} varName=${item.varName}",
                )
                insertCount++
            }
        }

        println("[leakcanary-kcp instrument] done inserts=$insertCount")
    }

    // Comparing only the file name merged different directories that both hold Screen.kt: the FIR
    // match then hit several targets, the ambiguity check skipped them and the file got no inserts.
    private fun pathMatches(firPath: String, irPath: String): Boolean {
        if (firPath == irPath) return true
        val a = firPath.replace('\\', '/')
        val b = irPath.replace('\\', '/')
        return a.endsWith("/" + b) || b.endsWith("/" + a)
    }

    private fun isUnsafeRememberType(declaration: IrVariable): Boolean {
        val fq = declaration.type.classFqName?.asString().orEmpty()
        if (fq.startsWith("androidx.compose.runtime") &&
            (fq.endsWith(".State") || fq.endsWith(".MutableState") || fq.contains("SnapshotState"))
        ) {
            return true
        }
        if (fq.endsWith(".State") || fq.endsWith(".MutableState")) return true
        if (fq.contains("SnapshotMutableState") || fq.contains("MutableState")) return true
        if (fq.contains("ScrollState") || fq.contains("CoroutineScope")) return true
        // Compose UI types remembered for rendering - not leak targets.
        if (fq.startsWith("androidx.compose.ui.")) return true
        return false
    }

    companion object {
        const val PROXY_NAME = "TrackRememberProxy"
        const val REGISTER_JOB_PACKAGE = "kotlin.dfx.leakcanary.api"
        const val REGISTER_JOB_NAME = "registerJobForAutomaticLeakWatch"
    }
}
