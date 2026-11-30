/*
 * Copyright 2010-2022 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.lower

import org.jetbrains.kotlin.backend.common.lower.coroutines.AbstractAddContinuationToFunctionCallsLowering
import org.jetbrains.kotlin.backend.common.lower.createIrBuilder
import org.jetbrains.kotlin.backend.konan.Context
import org.jetbrains.kotlin.ir.builders.at
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrInlinedFunctionBlock
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrReturnImpl
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.util.deepCopyWithSymbols
import org.jetbrains.kotlin.ir.util.fileOrNull
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.overrides
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.FqName

internal class NativeAddContinuationToFunctionCallsLowering(
        override val context: Context
) : AbstractAddContinuationToFunctionCallsLowering() {
    /*
     * In complex cases suspend functions are converted to state-machine class with invokeSuspend method.
     * In that case continuation is an object itself
     * In simple cases, function is left as is, and receives continuation as its last parameter
     * We should handle both cases here
     */
    override fun IrSimpleFunction.isContinuationItself(): Boolean = overrides(context.symbols.invokeSuspendFunction.owner)

    // Tail-delegated suspend calls have no state machine to report their source site.
    override fun lower(irBody: IrBody, container: IrDeclaration) {
        super.lower(irBody, container)
        // Lowered suspend functions carry a continuation but no longer have isSuspend set.
        if (container !is IrSimpleFunction) return
        if (container.fileOrNull?.fileEntry == null) return

        irBody.transformChildrenVoid(TailDelegationTransformer(container))
    }

    private inner class TailDelegationTransformer(
        private val container: IrSimpleFunction,
    ) : IrElementTransformerVoid() {
        private val symbols = context.symbols
        private val irBuiltIns = context.irBuiltIns
        private val sites = SuspendSiteResolver()

        override fun visitBody(body: IrBody): IrBody {
            // Nested function bodies are handled by the base class' own
            // runOnFilePostfix(withLocalDeclarations = true) pass; do not walk them here to
            // avoid instrumenting the same place twice.
            return body
        }

        override fun visitInlinedFunctionBlock(inlinedBlock: IrInlinedFunctionBlock): IrExpression {
            sites.enter(inlinedBlock)
            return try {
                super.visitInlinedFunctionBlock(inlinedBlock)
            } finally {
                sites.leave()
            }
        }

        override fun visitReturn(expression: IrReturn): IrExpression {
            expression.transformChildrenVoid(this)

            val call = expression.value as? IrCall ?: return expression
            if (call.symbol == symbols.returnIfSuspended) return expression
            // The base class has already rewritten the call to the lowered suspend function
            // (isSuspend is false), so decide by whether the callee carries a continuation
            // parameter instead of checking isSuspend.
            if (call.symbol.owner.parameters.lastOrNull()?.origin != IrDeclarationOrigin.CONTINUATION) {
                return expression
            }

            // The base class has just appended the continuation as the last argument. Two
            // shapes: a regular suspend function receives `$completion` (Continuation); a
            // continuation itself (invokeSuspend of a suspend lambda) receives the lambda
            // object, which also implements Continuation. If neither matches, the call was
            // not rewritten (e.g. partial linkage) - there is no Job context, so report nothing.
            val frame = call.arguments.lastOrNull() ?: return expression
            val containerIsContinuationItself =
                    container.overrides(symbols.invokeSuspendFunction.owner)
            if (!containerIsContinuationItself &&
                    frame.type.classOrNull?.owner?.fqNameWhenAvailable != continuationFqName) {
                return expression
            }

            return instrumentTailCall(expression, call, frame)
        }

        private fun instrumentTailCall(expression: IrReturn, call: IrCall, frame: IrExpression): IrExpression {
            val site = sites.resolve(container, call.startOffset)
            val builder = irBuiltIns.createIrBuilder(container.symbol, call.startOffset, call.endOffset)
            val record = builder.at(call.startOffset, call.endOffset)
                    .irCall(symbols.recordCoroutineTailDelegation).apply {
                        // An IR expression belongs to one parent; the original stays in the call.
                        arguments[0] = frame.deepCopyWithSymbols()
                        arguments[1] = builder.irString(site.file)
                        arguments[2] = IrConstImpl.int(
                                call.startOffset, call.endOffset, irBuiltIns.intType, site.line)
                        arguments[3] = IrConstImpl.int(
                                call.startOffset, call.endOffset, irBuiltIns.intType,
                                if (site.fromLibrary) 1 else 0)
                    }
            val block = builder.irBlock {
                +record
                +call
            }

            return IrReturnImpl(
                    expression.startOffset, expression.endOffset, expression.type,
                    expression.returnTargetSymbol,
                    block,
            )
        }
    }

    private companion object {
        val continuationFqName = FqName("kotlin.coroutines.Continuation")
    }
}
