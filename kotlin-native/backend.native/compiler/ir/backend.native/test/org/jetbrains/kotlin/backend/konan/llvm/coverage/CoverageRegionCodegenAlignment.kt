/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

/**
 * Collector region keys vs [org.jetbrains.kotlin.backend.konan.llvm.CodeGeneratorVisitor] instrumentation.
 *
 * Instrumentation runs only in [org.jetbrains.kotlin.backend.konan.llvm.CodeGeneratorVisitor.evaluateExpression]
 * via [org.jetbrains.kotlin.backend.konan.llvm.coverage.LLVMCoverageInstrumentation.instrumentIrElement].
 *
 * | Collector records on | Codegen path | Notes |
 * |---------------------|--------------|-------|
 * | `IrWhen` branch condition / result | `evaluateWhen` → `evaluateExpression` | Aligned |
 * | `IrLoop` condition / body (custom offsets on body) | `evaluateLoop` → condition + body statements | Body block region may differ from inner statements |
 * | `IrReturn` merge regions on `next` statement | `evaluateReturn` → `evaluateExpression` on return value | Merge gaps use statement keys |
 * | `IrTry.tryResult`, `IrCatch.result` | `evaluateTry` → `evaluateExpressionAndJump` on try/catch results | Aligned after `visitTry` |
 * | `IrThrow.value` | `evaluateExpression` on throw | Aligned after `visitThrow` |
 * | `IrInlinedFunctionBlock` statements | `evaluateInlinedBlock` → `evaluateContainerExpression` | Regions use [IrInlinedFunctionBlock.inlinedFunctionFileEntry] file |
 * | Local `IrSimpleFunction` | Separate LLVM function + own instrumentation | Collector skips nested locals in outer map ([rootFunction] guard) |
 * | Property / init | Primary ctor or `INITIALIZER` synthetic fun | Same as ctor / [visitSimpleFunction] |
 * | Function body `IrBody` | Entered via `visitSimpleFunction`; inner via statements | Body region tied to `IrBody` — verify at P0 if hits match |
 *
 * Gaps to revisit before E2E: loop body keyed as whole block, [RegionKind.Expansion] vs separate file entries, lambdas.
 */

internal object CoverageRegionCodegenAlignment
