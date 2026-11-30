/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.dfx.leakcanary.kcp.fir

import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge
import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge.TargetKind
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirSimpleFunction
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Discover remember (Composable) and launch (any function - Demo STEP4 is non-Composable).
 */
object RememberTargetDiscoveryChecker :
    FirDeclarationChecker<FirSimpleFunction>(MppCheckerKind.Common) {

    private const val COMPOSABLE_FQNAME = "androidx.compose.runtime.Composable"
    private const val REMEMBER_FQNAME = "androidx.compose.runtime.remember"

    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirSimpleFunction) {
        val bodyBlock = declaration.body ?: return
        val filePath = context.containingFilePath
            ?: context.containingFileSymbol?.sourceFile?.path
            ?: return
        val composable = isComposable(declaration)

        scanTargets(bodyBlock) { startOffset, endOffset, varName, kind ->
            if (kind == TargetKind.Remember && !composable) return@scanTargets
            RememberBridge.add(filePath, startOffset, endOffset, varName, kind)
        }
    }

    private fun isComposable(funDecl: FirSimpleFunction): Boolean {
        val fqNames =
            funDecl.annotations.mapNotNull { it.annotationTypeRef.coneType.classId?.asFqNameString() }
        return fqNames.contains(COMPOSABLE_FQNAME)
    }

    private fun scanTargets(
        body: FirBlock?,
        onFound: (Int, Int, String, TargetKind) -> Unit,
    ) {
        if (body == null) return
        var depth = 0
        body.accept(object : FirVisitorVoid() {
            override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
                depth++
                anonymousFunction.body?.accept(this)
                depth--
            }

            override fun visitElement(element: FirElement) {
                element.acceptChildren(this)
            }

            override fun visitProperty(property: FirProperty) {
                if (depth <= 3) {
                    // `by remember { mutableStateOf }` - UI state, never instrument.
                    if (property.delegate == null) {
                        considerCall(property.initializer as? FirFunctionCall, property, onFound)
                    }
                }
                super.visitProperty(property)
            }
        })
    }

    private fun considerCall(
        call: FirFunctionCall?,
        property: FirProperty,
        onFound: (Int, Int, String, TargetKind) -> Unit,
    ) {
        if (call == null || property.source == null) return
        val kind = call.targetKind() ?: return
        onFound(
            property.source!!.startOffset,
            property.source!!.endOffset,
            property.name.asString(),
            kind,
        )
    }

    private fun FirFunctionCall.targetKind(): TargetKind? {
        val resolved = calleeReference as? FirResolvedNamedReference ?: return null
        val resolvedSymbol = resolved.resolvedSymbol as? FirNamedFunctionSymbol ?: return null
        val pkg = resolvedSymbol.callableId.packageName.asString()
        val name = resolvedSymbol.callableId.callableName.asString()
        return when {
            "$pkg.$name" == REMEMBER_FQNAME -> TargetKind.Remember
            name == "launch" && pkg.contains("coroutines") -> TargetKind.Job
            else -> null
        }
    }
}
