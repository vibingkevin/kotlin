/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

/**
 * Kotlin constructs that [CoverageRegionCollector] is intended to map.
 *
 * The route records how source constructs are expected to appear by the time Native codegen
 * collects regions. A construct does not need its own visitor override to be covered.
 */
enum class CoverageCollectorRoute {
    DIRECT_IR_VISITOR,
    LOWERED_IR,
    INLINE_EXPANSION,
}

enum class CoverageRegionSyntaxFeature(
    val description: String,
    val collectorRoute: CoverageCollectorRoute,
) {
    FUNCTION_BODY("Top-level / member function body", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    CONSTRUCTOR_BODY("Constructor body on lowered IrSimpleFunction after ConstructorsLowering", CoverageCollectorRoute.LOWERED_IR),
    WHEN("when branches and conditions", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    WHILE("while / do-while loops", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    FOR("for loops lowered to loop IR", CoverageCollectorRoute.LOWERED_IR),
    IF("if lowered to IrWhen on Native", CoverageCollectorRoute.LOWERED_IR),
    RETURN("return and merge points before subsequent statements", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    BREAK_CONTINUE("break / continue merge regions", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    CONTAINER_BLOCK("block / run / apply bodies via statements", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    RETURNABLE_BLOCK("inline returnable blocks", CoverageCollectorRoute.INLINE_EXPANSION),
    TRY_CATCH("try/catch/finally", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    THROW("throw expressions", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    LAMBDA("lambda blocks and LOCAL_FUNCTION_FOR_LAMBDA", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    LOCAL_FUNCTION("local functions (separate FunctionRegions)", CoverageCollectorRoute.DIRECT_IR_VISITOR),
    PROPERTY_INITIALIZER("property accessors, field/init lowered into ctor or INITIALIZER", CoverageCollectorRoute.LOWERED_IR),
    INLINE_FROM_OTHER_FILE("inline expansion via IrInlinedFunctionBlock + fileEntry", CoverageCollectorRoute.INLINE_EXPANSION),
    SAFE_CALL_AND_ELVIS("safe-call and Elvis branches after lowering to IrWhen", CoverageCollectorRoute.LOWERED_IR),
    NON_NULL_ASSERTION("!! null-check / exceptional path", CoverageCollectorRoute.LOWERED_IR),
    SCOPE_FUNCTIONS("inline let / run / with / apply / also and their lambdas", CoverageCollectorRoute.INLINE_EXPANSION),
    STRING_BUILDING("string templates and buildString", CoverageCollectorRoute.LOWERED_IR),
    COLLECTION_LAMBDAS("filter / map / any / all / firstOrNull lambda bodies", CoverageCollectorRoute.INLINE_EXPANSION),
    VALUE_CLASS_CONSTRUCTOR("value-class constructor body", CoverageCollectorRoute.LOWERED_IR),
}
