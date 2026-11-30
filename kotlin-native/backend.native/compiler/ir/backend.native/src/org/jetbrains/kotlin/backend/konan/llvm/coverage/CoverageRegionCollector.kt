/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.common.pop
import org.jetbrains.kotlin.backend.common.push
import org.jetbrains.kotlin.backend.common.lower.FINALLY_EXPRESSION
import org.jetbrains.kotlin.backend.konan.DECLARATION_ORIGIN_INLINE_CLASS_SPECIAL_FUNCTION
import org.jetbrains.kotlin.backend.konan.descriptors.synthesizedName
import org.jetbrains.kotlin.backend.konan.lower.DECLARATION_ORIGIN_BRIDGE_METHOD
import org.jetbrains.kotlin.backend.konan.lower.originalConstructor
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrFileEntry
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.declarations.*
import org.jetbrains.kotlin.ir.expressions.*
import org.jetbrains.kotlin.ir.symbols.IrFunctionSymbol
import org.jetbrains.kotlin.ir.util.getSourceFile
import org.jetbrains.kotlin.ir.util.innerInlinedBlockOrThis
import org.jetbrains.kotlin.ir.util.isObject
import org.jetbrains.kotlin.ir.util.isTrueConst
import org.jetbrains.kotlin.ir.util.statements
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

/**
 * Collect all regions in the module.
 * @param fileFilter filters files that should be processed.
 */
internal class CoverageRegionCollector(private val fileFilter: (IrFile) -> Boolean) {

    fun collectFunctionRegions(
            irModuleFragment: IrModuleFragment,
            knownFiles: Collection<IrFile> = emptyList(),
    ): List<FileRegionInfo> {
        // An inlined function can originate in a dependency KLIB, so its file entry is not
        // necessarily present in the module fragment whose call site is being collected.
        // Resolve expansion entries against all linked IR files, not only the current module.
        val allFiles = knownFiles + irModuleFragment.files
        val fileByEntry = allFiles.associateBy { it.fileEntry }
        val filesByName = allFiles.groupBy { it.fileEntry.name }
        fun resolveFile(fileEntry: IrFileEntry): IrFile? =
                fileByEntry[fileEntry] ?: filesByName[fileEntry.name]?.singleOrNull()
        return irModuleFragment.files
                .map { file ->
                    val collector = FunctionsCollector(file, ::resolveFile)
                    collector.visitFile(file)
                    FileRegionInfo(file, collector.functionRegions)
                }
    }

    private inner class FunctionsCollector(
            val file: IrFile,
            val resolveFile: (IrFileEntry) -> IrFile?,
    ) : IrVisitorVoid() {

        val functionRegions = mutableListOf<FunctionRegions>()
        private var inlineFunctionNesting = 0

        override fun visitElement(element: IrElement) {
            element.acceptChildrenVoid(this)
        }

        override fun visitFunction(declaration: IrFunction) {
            // [ConstructorsLowering] moves body to [IrConstructor.loweredConstructorFunction]; codegen instruments the lowered fun.
            if (declaration is IrConstructor) {
                declaration.acceptChildrenVoid(this)
                return
            }
            // Lambdas declared inside an inline function are mapped at each inline expansion
            // site by IrFunctionRegionsCollector. They do not have an independent runtime
            // function in the linked binary, so emitting a covfun record for their generated
            // LOCAL_FUNCTION_FOR_LAMBDA can leave a mapping name with no instrprof name.
            val isExpandedLambda = inlineFunctionNesting > 0 &&
                    declaration.origin == IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA
            val body = declaration.body
            val sourceEntry = declaration.getSourceFile()
            // Local declarations lifted out of an inline body keep their definition
            // offsets, even when their generated class lives in the caller's file.
            val sourceFile = if (sourceEntry == null || sourceEntry == file.fileEntry) file else resolveFile(sourceEntry)
            if (sourceFile != null && body != null && declaration.coverageOwnsStateMachine != true &&
                    !isExpandedLambda && !declaration.isExternal && !declaration.isGeneratedByCompiler) {
                val regionsCollector = IrFunctionRegionsCollector(
                        fileFilter,
                        sourceFile,
                        resolveFile,
                        declaration.symbol,
                )
                declaration.acceptVoid(regionsCollector)
                if (regionsCollector.regions.isNotEmpty()) {
                    regionsCollector.removeNestedDuplicateRegions(body)
                    val coroutineEntry = declaration.coverageCoroutineEntry
                    val sourceFunction = coroutineEntry ?: declaration
                    val definitionName = if (sourceFunction.isInline)
                        "coverage.inline.definition:${sourceFile.fileEntry.name}:${sourceFunction.startOffset}:${sourceFunction.endOffset}" else null
                    if (fileFilter(sourceFile)) {
                        val suspendable = (body as? IrBlockBody)?.statements?.filterIsInstance<IrSuspendableExpression>()?.singleOrNull()
                        val entryRegion = regionsCollector.regions[body]
                        if (coroutineEntry != null && suspendable != null && entryRegion != null) {
                            // Only the initial dispatch evaluates result. Resumptions
                            // jump directly to resume blocks in the same state machine.
                            val regions = linkedMapOf<IrElement, Region>(suspendable.result to entryRegion)
                            regionsCollector.regions.remove(body)
                            regionsCollector.regions.remove(suspendable)
                            regionsCollector.regions.remove(suspendable.result)
                            regions.putAll(regionsCollector.regions)
                            functionRegions += FunctionRegions(coroutineEntry, regions, regionsCollector.branches,
                                    instrumentationFunction = declaration, profileName = definitionName)
                        } else {
                            functionRegions += FunctionRegions(declaration, regionsCollector.regions, regionsCollector.branches,
                                    profileName = definitionName)
                        }
                    }
                    functionRegions += regionsCollector.inlineFunctions
                }
            }
            // Local functions are separate [IrFunction] nodes; each gets its own [FunctionRegions] entry.
            if (declaration.isInline) inlineFunctionNesting++
            declaration.acceptChildrenVoid(this)
            if (declaration.isInline) inlineFunctionNesting--
        }
    }
}

// User doesn't bother about compiler-generated declarations.
// So lets filter them.
private val IrFunction.isGeneratedByCompiler: Boolean
    get() {
        if (name.asString() == "Konan_start") return true
        if (origin == DECLARATION_ORIGIN_INLINE_CLASS_SPECIAL_FUNCTION || origin is DECLARATION_ORIGIN_BRIDGE_METHOD) return true
        return when (origin) {
            IrDeclarationOrigin.DEFINED,
            IrDeclarationOrigin.LOCAL_FUNCTION,
            IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA,
            IrDeclarationOrigin.DEFAULT_PROPERTY_ACCESSOR,
            -> false
            else -> origin.isSynthetic || origin.name == "ANONYMOUS_INITIALIZER"
        }
    }

/**
 * Very similar to [org.jetbrains.kotlin.backend.konan.llvm.CodeGeneratorVisitor] but instead of bitcode generation we collect regions.
 * [fileFilter]: specify which files should be processed by code coverage. Here it is required
 * for checking calls to inline functions from other files.
 */
private class IrFunctionRegionsCollector(
        val fileFilter: (IrFile) -> Boolean,
        val irFile: IrFile,
        private val resolveFile: (IrFileEntry) -> IrFile?,
        private val rootFunction: IrFunctionSymbol,
        private val profilePrefix: String = "coverage.${irFile.fileEntry.name}:${rootFunction.owner.startOffset}:${rootFunction.owner.endOffset}",
) : IrVisitorVoid() {

    private data class StatementContext(val current: IrStatement, val next: IrStatement?)

    val regions = mutableMapOf<IrElement, Region>()
    val branches = mutableMapOf<IrElement, Region>()
    val inlineFunctions = mutableListOf<FunctionRegions>()


    private val regionStack = mutableListOf<Region>()

    // Lowered inline arguments can carry offsets from a different declaration.
    // Such offsets must not become regions of this function: LLVM takes the
    // first source region as its function execution count.
    private var sourceBounds: IntRange? = null
    private var enclosingDecision: Region? = null
    private var siblingDeclarationBounds: List<IntRange> = emptyList()

    private fun Region.isInSourceBounds(): Boolean = (sourceBounds?.let {
        startOffset >= it.first && endOffset <= it.last
    } ?: true) && siblingDeclarationBounds.none {
        startOffset < it.last && endOffset > it.first
    }

    private fun constructorSiblingBounds(function: IrSimpleFunction): List<IntRange> {
        val original = function.originalConstructor ?: return emptyList()
        val klass = function.parent as? IrClass ?: return emptyList()
        return klass.declarations.flatMap { declaration ->
            when (declaration) {
                function, original -> emptyList()
                is IrFunction, is IrClass -> listOf(declaration)
                // Property initializers belong to the constructor, explicit accessor bodies do not.
                is IrProperty -> listOfNotNull(declaration.getter, declaration.setter)
                        .filter {
                            // Generated accessors can share the entire property range,
                            // including initialization of its backing/delegate field.
                            it.origin != IrDeclarationOrigin.DEFAULT_PROPERTY_ACCESSOR &&
                                    it.origin != IrDeclarationOrigin.DELEGATED_PROPERTY_ACCESSOR &&
                                    // ObjectClassLowering's synthetic singleton getter spans the
                                    // entire object. It does not own any source in the constructor.
                                    !(klass.isObject && declaration.name == "instance".synthesizedName &&
                                            it.startOffset == klass.startOffset && it.endOffset == klass.endOffset)
                        }
                else -> emptyList()
            }
        }.filter { it.startOffset >= 0 && it.endOffset > it.startOffset }
                .map { it.startOffset..it.endOffset }
    }

    private val irStatementsStack = mutableListOf<StatementContext>()

    private val currentFile: IrFile
        get() = irFile

    private val currentRegion: Region
        get() = regionStack.last()

    override fun visitElement(element: IrElement) {
        // Codegen records expression entry, not successful completion. Give nested
        // expressions their own counters as well: arguments may throw before the
        // enclosing call reaches its callee.
        if (element is IrExpression || element is IrVariable) recordRegion(element)
        element.acceptChildrenVoid(this)
    }

    override fun visitSimpleFunction(declaration: IrSimpleFunction) {
        if (declaration.symbol != rootFunction) return
        declaration.body?.let { body ->
            val entry = if (declaration.isInline) recordRegion(body, declaration.startOffset, declaration.endOffset)
                    else recordRegion(body)
            if (entry != null) {
                // ConstructorsLowering moves property/init statements into a
                // function whose own offsets can cover only the constructor header.
                // Class bounds retain moved property/init code even after initializer lowering
                // has erased its original declarations. Exclude sibling declarations explicitly:
                // borrowed inline/default-argument offsets inside the class are not constructor source.
                siblingDeclarationBounds = constructorSiblingBounds(declaration)
                val sourceDeclaration = if (declaration.originalConstructor != null)
                    declaration.parent as? IrClass ?: declaration else declaration
                val declarationRegion = Region.fromIr(sourceDeclaration, currentFile)
                sourceBounds = minOf(entry.startOffset, declarationRegion?.startOffset ?: entry.startOffset)..
                        maxOf(entry.endOffset, declarationRegion?.endOffset ?: entry.endOffset)
            }
            visitInRegionContext(entry ?: return) {
                body.acceptVoid(this)
            }
        }
    }

    override fun visitBody(body: IrBody) = visitInStatementContext(body.statements)

    override fun visitFunctionAccess(expression: IrFunctionAccessExpression) {
        recordRegion(expression)
        var previousEnd = expression.startOffset
        expression.arguments.filterNotNull().forEach { argument ->
            argument.acceptVoid(this)
            if (previousEnd <= argument.startOffset) {
                recordRegion(argument, previousEnd, argument.endOffset)
            }
            previousEnd = argument.endOffset
        }
    }

    override fun visitContainerExpression(expression: IrContainerExpression) {
        if (expression.origin == FINALLY_EXPRESSION) {
            // FinallyBlocksLowering clones the source finally body into these composites before codegen.
            // Map each copied statement so the codegen visit can increment its counter.
            expression.statements.forEach { statement ->
                recordRegion(statement)
            }
        }
        if (expression.origin == IrStatementOrigin.LAMBDA ||
                expression.origin == IrStatementOrigin.ANONYMOUS_FUNCTION) {
            recordRegion(expression)
        }
        val statements = expression.statements
        if (expression is IrBlock && expression.origin == null && statements.size > 1 &&
                (statements.first() as? IrVariable)?.origin == IrDeclarationOrigin.IR_TEMPORARY_VARIABLE &&
                statements.first().hasSameOffsetsAs(expression) && statements.last().hasSameOffsetsAs(expression)) {
            // Constructors and string concatenations lower to a sequence of operations
            // that borrow the original expression's offsets. Count the sequence on entry.
            recordRegion(expression)
        }
        when (expression) {
            is IrReturnableBlock -> {
                val inlined = expression.innerInlinedBlockOrThis
                if (inlined is IrInlinedFunctionBlock) {
                    collectInlinedFunctionBlock(inlined)
                } else {
                    recordRegion(expression)
                    visitInStatementContext(statements)
                }
            }
            is IrInlinedFunctionBlock -> collectInlinedFunctionBlock(expression)
            else -> visitInStatementContext(statements)
        }
    }

    override fun visitInlinedFunctionBlock(inlinedBlock: IrInlinedFunctionBlock) {
        collectInlinedFunctionBlock(inlinedBlock)
    }

    private fun collectInlinedFunctionBlock(inlinedBlock: IrInlinedFunctionBlock) {
        val owner = inlinedBlock.inlinedFunctionSymbol?.owner
        val symbolFile = owner?.containingIrFile()
        val expandedFile = resolveFile(inlinedBlock.inlinedFunctionFileEntry) ?: symbolFile
        if (expandedFile != null && fileFilter(expandedFile)) {
            // Keep the caller's call site, and use a separate profile identity for the
            // inline definition. LLVM can group instances by their definition location.
            recordRegion(inlinedBlock)
            val name = "$profilePrefix.inline.${inlinedBlock.inlinedFunctionStartOffset}.${inlinedBlock.startOffset}.${inlineFunctions.size}"
            val collector = IrFunctionRegionsCollector(fileFilter, expandedFile, resolveFile, rootFunction, name)
            val entry = collector.recordRegion(inlinedBlock,
                    inlinedBlock.inlinedFunctionStartOffset, inlinedBlock.inlinedFunctionEndOffset)
                    ?: owner?.let { collector.recordRegion(inlinedBlock, it.startOffset, it.endOffset) }
            if (entry != null) {
                collector.visitInRegionContext(entry) { collector.visitInStatementContext(inlinedBlock.statements) }
                collector.removeNestedDuplicateRegions(inlinedBlock)
                inlineFunctions += FunctionRegions(owner ?: rootFunction.owner, collector.regions, collector.branches, rootFunction.owner, name)
                inlineFunctions += collector.inlineFunctions
            } else {
                visitInStatementContext(inlinedBlock.statements)
            }
        } else if (expandedFile != null) {
            // The library implementation is excluded, but an inline lambda nested
            // inside it may still belong to a selected user file. Traverse only to
            // discover those expansions, without assigning library offsets to callers.
            inlinedBlock.acceptChildrenVoid(object : IrVisitorVoid() {
                override fun visitElement(element: IrElement) = element.acceptChildrenVoid(this)
                override fun visitFunction(declaration: IrFunction) {}
                override fun visitInlinedFunctionBlock(inlinedBlock: IrInlinedFunctionBlock) = collectInlinedFunctionBlock(inlinedBlock)
            })
        } else {
            visitInStatementContext(inlinedBlock.statements)
        }
    }

    private fun IrFunction.containingIrFile(): IrFile? {
        var parent: IrDeclarationParent? = parent
        while (parent != null) {
            if (parent is IrFile) return parent
            parent = (parent as? IrDeclaration)?.parent
        }
        return null
    }

    override fun visitWhen(expression: IrWhen) {
        // A subject comparison can wrap a comma alternative's short-circuit expression
        // (for example, comparing the result of c && d with the when subject).
        if (enclosingDecision != null && collectShortCircuitOperands(expression)) return
        expression.branches.forEach { branch ->
            val condition = branch.condition
            val result = branch.result

            if (condition.isTrueConst() && (branch is IrElseBranch || condition.endOffset == result.endOffset ||
                        expression.isLoweredNullCheckFallback(branch))) {
                recordRegion(result)
            } else {
                recordRegion(condition)
                recordRegion(result, condition.endOffset, result.endOffset)
                if (expression.origin != IrStatementOrigin.WHEN || !collectWhenAlternatives(condition)) {
                    (Region.fromIr(condition, currentFile) ?: Region.fromIr(branch, currentFile) ?: Region.fromIr(result, currentFile))
                            ?.takeIf { it.isInSourceBounds() && !it.hasSameRangeAs(enclosingDecision) }
                            ?.let { branches[branch] = it }
                    condition.acceptVoid(this)
                }
            }
            result.acceptVoid(this)
        }
    }

    private fun IrWhen.isLoweredNullCheckFallback(branch: IrBranch): Boolean {
        // A lowered safe call or Elvis can keep the null check's offsets on its
        // unconditional fallback even after inlining changes the result's offsets.
        // KLIB deserialization represents that fallback as a plain IrBranch.
        if (origin != null || branches.size != 2 || branches.last() !== branch) return false
        val nullCheck = branches.first().condition as? IrCall ?: return false
        return (nullCheck.origin == IrStatementOrigin.EQEQ || nullCheck.origin == IrStatementOrigin.EQEQEQ) &&
                nullCheck.arguments.any { it is IrConst && it.value == null } &&
                branch.condition.hasSameOffsetsAs(nullCheck)
    }

    private fun collectWhenAlternatives(condition: IrExpression): Boolean {
        val disjunction = condition as? IrWhen ?: return false
        if (disjunction.origin != IrStatementOrigin.OROR || disjunction.branches.size != 2) return false
        val left = disjunction.branches[0]
        val right = disjunction.branches[1]
        // A comma-separated when arm can reuse the first alternative's offsets for
        // the disjunction. The aggregate outcome cannot describe that alternative.
        if (!condition.hasSameOffsetsAs(left.condition) || !right.condition.isTrueConst() ||
                right.result.startOffset < left.condition.endOffset) return false
        return collectShortCircuitOperands(disjunction)
    }

    private fun collectShortCircuitOperands(expression: IrWhen): Boolean {
        if (expression.branches.size != 2) return false
        val left = expression.branches[0]
        val right = expression.branches[1]
        if (!right.condition.isTrueConst()) return false
        val rightOperand = when (expression.origin) {
            IrStatementOrigin.OROR -> right.result.takeIf { left.result.isTrueConst() }
            IrStatementOrigin.ANDAND -> left.result.takeIf { (right.result as? IrConst)?.value == false }
            else -> null
        } ?: return false
        if (rightOperand.startOffset < left.condition.endOffset) return false
        val leftRegion = Region.fromIr(left.condition, currentFile)?.takeIf { it.isInSourceBounds() } ?: return false
        val rightRegion = Region.fromIr(rightOperand, currentFile)?.takeIf { it.isInSourceBounds() } ?: return false
        collectWhenAlternative(left, left.condition, leftRegion)
        collectWhenAlternative(rightOperand, rightOperand, rightRegion)
        return true
    }

    private fun collectWhenAlternative(counterElement: IrElement, expression: IrExpression, region: Region) {
        // Nested short circuits evaluate their operands separately. A counter for
        // the combined outcome would be attached to an operand's borrowed offset.
        if (expression is IrWhen && collectShortCircuitOperands(expression)) return
        branches[counterElement] = region
        recordRegion(expression)
        // Nullable equality contains a generated null guard with the same source
        // range. Only the outcome of the complete comparison belongs to this range.
        val previous = enclosingDecision
        enclosingDecision = region
        expression.acceptVoid(this)
        enclosingDecision = previous
    }

    private fun IrElement.hasSameOffsetsAs(other: IrElement): Boolean =
            startOffset == other.startOffset && endOffset == other.endOffset

    private fun Region.hasSameRangeAs(other: Region?): Boolean =
            other != null && file == other.file && startOffset == other.startOffset && endOffset == other.endOffset

    override fun visitLoop(loop: IrLoop) {
        val condition = loop.condition
        recordRegion(condition)
        (Region.fromIr(condition, currentFile) ?: Region.fromIr(loop, currentFile))
                ?.takeIf { it.isInSourceBounds() }?.let { branches[loop] = it }
        condition.acceptVoid(this)

        val body = loop.body ?: return
        when (loop) {
            is IrWhileLoop -> recordRegion(body, condition.endOffset, body.endOffset)
            is IrDoWhileLoop -> recordRegion(body, body.startOffset, condition.startOffset)
        }
        body.acceptVoid(this)
    }

    override fun visitBreakContinue(jump: IrBreakContinue) {
        val context = irStatementsStack.lastOrNull() ?: return
        val next = context.next ?: return
        recordRegion(next, context.current.endOffset, jump.loop.endOffset)
    }

    override fun visitReturn(expression: IrReturn) {
        // Synthetic returns without source offsets are visited without pushing a
        // statement context. Expression bodies can also reach here with an empty
        // stack. Still visit the return value below: it may contain user regions.
        irStatementsStack.dropLast(1)
                .filter { (current, next) -> next != null && current.endOffset > expression.endOffset }
                .forEach { (current, next) -> recordRegion(next!!, expression.endOffset, current.endOffset) }
        val next = irStatementsStack.lastOrNull()?.next
        if (next != null) {
            val nextRegion = recordRegion(next, expression.endOffset, currentRegion.endOffset)
            if (nextRegion != null) {
                regionStack.pop()
                regionStack.push(nextRegion)
            }
        }
        // Return values contain executable expressions too (including when/if and short-circuit branches).
        expression.value.acceptVoid(this)
    }

    override fun visitTry(aTry: IrTry) {
        recordRegion(aTry.tryResult)
        aTry.tryResult.acceptVoid(this)
        aTry.catches.forEach { catch ->
            recordRegion(catch.result)
            catch.result.acceptVoid(this)
        }
        aTry.finallyExpression?.let { finallyExpr ->
            recordRegion(finallyExpr)
            finallyExpr.acceptVoid(this)
        }
    }

    override fun visitThrow(expression: IrThrow) {
        recordRegion(expression.value)
        expression.value.acceptVoid(this)
    }

    private fun visitInRegionContext(region: Region, visit: () -> Unit) {
        // An inline-instance collector enters here directly, with the definition's
        // source range rather than the physical caller's declaration range.
        if (sourceBounds == null) sourceBounds = region.startOffset..region.endOffset
        regionStack.push(region)
        visit()
        regionStack.pop()
    }

    private fun visitInStatementContext(
            statements: List<IrStatement>,
            visit: (IrStatement) -> Unit = { statement -> statement.acceptVoid(this) }
    ) {
        for (i in 0..statements.lastIndex) {
            val current = statements[i]
            if (!current.hasValidOffsets()) {
                // Lowerings place real default-argument expressions inside synthetic
                // temporaries. The wrapper has no source location, its children do.
                visit(current)
                continue
            }
            val nextInContext = irStatementsStack.lastOrNull()?.next
            val next = if (i < statements.lastIndex && statements[i + 1].hasValidOffsets()) statements[i + 1] else nextInContext
            irStatementsStack.push(StatementContext(current, next))
            // An exception in a preceding statement must not make this statement
            // inherit the function/body entry count.
            visit(current)
            if ((current is IrExpression || current is IrVariable) &&
                    (current as? IrContainerExpression)?.origin != IrStatementOrigin.INLINE_ARGS_CONTAINER) {
                // This synthetic container starts before receiver and argument evaluation.
                // Its child statements have their own regions, including the inline body
                // entered only after the arguments have been evaluated successfully.
                val previous = statements.getOrNull(i - 1)
                // Start after the preceding statement, so LLVM's wrapped line
                // count is this statement's count, not its enclosing body's count.
                val start = previous?.endOffset?.takeIf { previous.hasValidOffsets() && it <= current.startOffset }
                        ?: current.startOffset
                recordRegion(current, start, current.endOffset)
            }
            irStatementsStack.pop()
        }
    }

    fun removeNestedDuplicateRegions(root: IrElement) {
        val activeRanges = mutableSetOf<Pair<Int, Int>>()
        root.acceptVoid(object : IrVisitorVoid() {
            override fun visitFunction(declaration: IrFunction) {
                // Nested functions are collected and instrumented separately.
            }

            override fun visitElement(element: IrElement) {
                val region = regions[element]
                // A loop condition can run multiple times for one loop entry.
                // Each lowered finally body must also retain its own executable regions.
                if (region?.kind != RegionKind.Code || element is IrLoop ||
                        (element as? IrContainerExpression)?.origin == FINALLY_EXPRESSION) {
                    element.acceptChildrenVoid(this)
                    return
                }

                val range = region.startOffset to region.endOffset
                // Lowering can give an expression and its wrappers identical source offsets.
                // Each evaluation should count once at entry, even when a child throws.
                // Equal ranges in independent subtrees (for example, copied finally bodies)
                // remain separate so their counts can be combined.
                val added = activeRanges.add(range)
                if (!added) regions.remove(element)
                element.acceptChildrenVoid(this)
                if (added) activeRanges.remove(range)
            }
        })
    }

    private fun recordRegion(irElement: IrElement, kind: RegionKind = RegionKind.Code)
            = Region.fromIr(irElement, currentFile, kind)?.takeIf { it.isInSourceBounds() }?.also { regions[irElement] = it }

    private fun recordRegion(irElement: IrElement, startOffset: Int, endOffset: Int, kind: RegionKind = RegionKind.Code)
            = Region.fromOffset(startOffset, endOffset, currentFile, kind)?.takeIf { it.isInSourceBounds() }?.also { regions[irElement] = it }

    private fun IrElement.hasValidOffsets() = startOffset != UNDEFINED_OFFSET && endOffset != UNDEFINED_OFFSET
            && startOffset != endOffset
}
