/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.dfx.leakcanary.kcp.ir

import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge.TargetKind
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.declarations.name
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBody
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementContainer
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrGetValueImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrVariableSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.FqName

/**
 * Insert hook as the next statement after the target variable (no IrBlock wrap).
 */
class RememberVarRewriter(
    private val pluginContext: IrPluginContext,
    private val irFile: IrFile,
    private val irFunction: IrFunction,
    private val hookSymbol: IrSimpleFunctionSymbol,
    private val targetKind: TargetKind,
    private val targets: Map<IrVariableSymbol, String>,
) : IrElementTransformerVoid() {

    override fun visitBlockBody(body: IrBlockBody): IrBody {
        rewriteContainer(body)
        body.transformChildrenVoid(this)
        return body
    }

    override fun visitBlock(expression: IrBlock): IrExpression {
        rewriteContainer(expression)
        expression.transformChildrenVoid(this)
        return expression
    }

    private fun rewriteContainer(container: IrStatementContainer) {
        val stmts = container.statements
        if (stmts.none { it is IrVariable && (it as IrVariable).symbol in targets }) return
        val out = ArrayList<IrStatement>(stmts.size + targets.size)
        for (stmt in stmts) {
            out.add(stmt)
            val variable = stmt as? IrVariable
            val varName = variable?.let { targets[it.symbol] }
            if (variable != null && varName != null) {
                out.add(buildHookCall(variable, varName))
            }
        }
        stmts.clear()
        stmts.addAll(out)
    }

    @OptIn(UnsafeDuringIrConstructionAPI::class)
    private fun buildHookCall(variable: IrVariable, varName: String): IrExpression {
        val start = variable.startOffset
        val end = variable.endOffset
        val valueExpr = DeclarationIrBuilder(pluginContext, irFunction.symbol, start, end)
            .irGet(variable)
        return DeclarationIrBuilder(pluginContext, irFunction.symbol, start, end)
            .irCall(hookSymbol).apply {
                val regularParams = hookSymbol.owner.parameters
                    .filter { it.kind == IrParameterKind.Regular }
                require(regularParams.isNotEmpty()) {
                    "hook has no regular params: ${hookSymbol.owner.parameters.map { it.name }}"
                }
                arguments[regularParams[0].indexInParameters] = valueExpr
                if (targetKind == TargetKind.Job) return@apply

                require(regularParams.size >= 2) {
                    "TrackRememberProxy unexpected signature: ${hookSymbol.owner.parameters.map { it.name }}"
                }
                val tagValue = "${irFile.name}:$varName"
                arguments[regularParams[1].indexInParameters] = IrConstImpl.string(
                    start, end, pluginContext.irBuiltIns.stringType, tagValue,
                )
                if (regularParams.size >= 4) {
                    val composerParam = irFunction.parameters.firstOrNull {
                        it.type.classFqName == FqName("androidx.compose.runtime.Composer")
                    } ?: error("Cannot find Composer parameter in function ${irFunction.name}")
                    arguments[regularParams[2].indexInParameters] = IrGetValueImpl(
                        startOffset = UNDEFINED_OFFSET,
                        endOffset = UNDEFINED_OFFSET,
                        type = composerParam.type,
                        symbol = composerParam.symbol,
                    )
                    arguments[regularParams[3].indexInParameters] = IrConstImpl.int(
                        startOffset = UNDEFINED_OFFSET,
                        endOffset = UNDEFINED_OFFSET,
                        type = pluginContext.irBuiltIns.intType,
                        value = 0,
                    )
                }
            }
    }
}
