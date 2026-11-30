/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.driver.phases

import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import llvm.LLVMAddGlobal
import llvm.LLVMArrayType
import llvm.LLVMConstArray
import llvm.LLVMConstBitCast
import llvm.LLVMDeleteGlobal
import llvm.LLVMDumpModule
import llvm.LLVMGetArrayLength
import llvm.LLVMGetInitializer
import llvm.LLVMGetModuleContext
import llvm.LLVMGetNamedFunction
import llvm.LLVMGetNamedGlobal
import llvm.LLVMGetOperand
import llvm.LLVMGetValueName
import llvm.LLVMIsAConstantArray
import llvm.LLVMIsAConstantExpr
import llvm.LLVMIsDeclaration
import llvm.LLVMLinkage
import llvm.LLVMModuleRef
import llvm.LLVMPointerTypeInContext
import llvm.LLVMSetInitializer
import llvm.LLVMSetLinkage
import llvm.LLVMSetSection
import llvm.LLVMTypeOf
import llvm.LLVMValueRef
import llvm.LLVMWriteBitcodeToFile
import llvm.LLVMContextCreate
import llvm.LLVMContextDispose
import llvm.LLVMTypeRef
import org.jetbrains.kotlin.cli.reportInfo
import org.jetbrains.kotlin.config.LoggingContext
import org.jetbrains.kotlin.backend.common.phaser.PhaseEngine
import org.jetbrains.kotlin.backend.common.phaser.createSimpleNamedCompilerPhase
import org.jetbrains.kotlin.backend.konan.*
import org.jetbrains.kotlin.config.nativeBinaryOptions.StackProtectorMode.ALL
import org.jetbrains.kotlin.config.nativeBinaryOptions.StackProtectorMode.NO
import org.jetbrains.kotlin.config.nativeBinaryOptions.StackProtectorMode.STRONG
import org.jetbrains.kotlin.config.nativeBinaryOptions.StackProtectorMode.YES
import org.jetbrains.kotlin.backend.konan.driver.BasicNativeBackendPhaseContext
import org.jetbrains.kotlin.backend.konan.driver.NativeBackendPhaseContext
import org.jetbrains.kotlin.backend.konan.driver.utilities.LlvmIrHolder
import org.jetbrains.kotlin.backend.konan.driver.utilities.createTempFiles
import org.jetbrains.kotlin.backend.konan.driver.utilities.getDefaultLlvmModuleActions
import org.jetbrains.kotlin.backend.konan.llvm.LlvmFunctionAttribute
import org.jetbrains.kotlin.backend.konan.llvm.K2RStubFunctions
import org.jetbrains.kotlin.backend.konan.llvm.addLlvmFunctionEnumAttribute
import org.jetbrains.kotlin.backend.konan.llvm.getFunctions
import org.jetbrains.kotlin.backend.konan.llvm.name
import org.jetbrains.kotlin.backend.konan.llvm.parseBitcodeFile
import org.jetbrains.kotlin.backend.konan.llvm.verifyModule
import org.jetbrains.kotlin.backend.konan.llvm.coverage.runCoveragePass
import org.jetbrains.kotlin.backend.konan.optimizations.RemoveRedundantSafepointsPass
import org.jetbrains.kotlin.config.nativeBinaryOptions.SanitizerKind
import org.jetbrains.kotlin.util.PerformanceManager
import java.io.File
import java.io.IOException
import kotlin.sequences.forEach
import kotlinx.coroutines.*


internal data class WriteBitcodeFileInput(
        override val llvmModule: LLVMModuleRef,
        val outputFile: File,
) : LlvmIrHolder

/**
 * Write in-memory LLVM module to filesystem as a bitcode.
 */
internal val WriteBitcodeFilePhase = createSimpleNamedCompilerPhase<NativeBackendPhaseContext, WriteBitcodeFileInput>(
        "WriteBitcodeFile",
        postactions = getDefaultLlvmModuleActions(),
) { context, (llvmModule, outputFile) ->
    // Insert `_main` after pipeline, so we won't worry about optimizations corrupting entry point.
    insertAliasToEntryPoint(context, llvmModule)
    LLVMWriteBitcodeToFile(llvmModule, outputFile.canonicalPath)
}

internal val CheckExternalCallsPhase = createSimpleNamedCompilerPhase<NativeGenerationState, Unit>(
        name = "CheckExternalCalls",
        postactions = getDefaultLlvmModuleActions(),
) { context, _ ->
    checkLlvmModuleExternalCalls(context)
}

/**
 * Rewrites globals for external calls checker after optimizer run.
 */
internal val RewriteExternalCallsCheckerGlobals = createSimpleNamedCompilerPhase<NativeGenerationState, Unit>(
        name = "RewriteExternalCallsCheckerGlobals",
        postactions = getDefaultLlvmModuleActions(),
) { context, _ ->
    addFunctionsListSymbolForChecker(context)
}

internal data class RewriteExternalCallsCheckerGlobalsInput(
        val generationState: NativeGenerationState,
        val module: LLVMModuleRef
)

internal val RewriteExternalCallsCheckerGlobalsWithModule = createSimpleNamedCompilerPhase<NativeBackendPhaseContext, RewriteExternalCallsCheckerGlobalsInput>(
        name = "RewriteExternalCallsCheckerGlobalsWithModule",
) { _, input ->
    addFunctionsListSymbolForCheckerCoroutines(input.generationState, input.module)
}

internal class OptimizationState(
        config: NativeSecondStageCompilationConfig,
        val llvmConfig: LlvmPipelineConfig,
        override val performanceManager: PerformanceManager?,
) : BasicNativeBackendPhaseContext(config)

internal fun optimizationPipelinePass(name: String, pipeline: (LlvmPipelineConfig, PerformanceManager?, LoggingContext) -> LlvmOptimizationPipeline) =
        createSimpleNamedCompilerPhase<OptimizationState, LLVMModuleRef>(
                name = name,
                postactions = getDefaultLlvmModuleActions(),
        ) { context, module ->
            pipeline(context.llvmConfig.copyConfiguringSaveIr(context, name), context.performanceManager, context).use {
                it.execute(module)
            }
        }

internal val MandatoryBitcodeLLVMPostprocessingPhase = optimizationPipelinePass(
        name = "MandatoryBitcodeLLVMPostprocessingPhase",
        pipeline = ::MandatoryOptimizationPipeline,
)

internal val ModuleBitcodeOptimizationPhase = optimizationPipelinePass(
        name = "ModuleBitcodeOptimization",
        pipeline = ::ModuleOptimizationPipeline,
)

internal val LTOBitcodeOptimizationPhase = optimizationPipelinePass(
        name = "LTOBitcodeOptimization",
        pipeline = ::LTOOptimizationPipeline
)

internal val ThreadSanitizerPhase = optimizationPipelinePass(
        name = "ThreadSanitizerPhase",
        pipeline = ::ThreadSanitizerPipeline
)

internal val StackProtectorPhaseInCompiler = createSimpleNamedCompilerPhase<OptimizationState, LLVMModuleRef>(
        name = "StackProtectorPhase",
        postactions = getDefaultLlvmModuleActions(),
        op = { context: OptimizationState, module: LLVMModuleRef ->
            val attribute = when (context.llvmConfig.sspMode) {
                NO -> null
                YES -> LlvmFunctionAttribute.Ssp
                STRONG -> LlvmFunctionAttribute.SspStrong
                ALL -> LlvmFunctionAttribute.SspReq
            }
            attribute?.let { sspAttribute ->
                getFunctions(module)
                        .filter { LLVMIsDeclaration(it) == 0 && it.name != "__clang_call_terminate" }
                        .forEach { addLlvmFunctionEnumAttribute(it, sspAttribute) }
            }
        }
)

internal val StackProtectorPhaseInLLVM = optimizationPipelinePass(
        name = "StackProtectorPhase",
        pipeline = ::StackProtectorPipeline
)

internal val AddressSanitizerPhase = optimizationPipelinePass(
        name = "AddressSanitizerPhase",
        pipeline = ::AddressSanitizerPipeline
)

internal val HWASanSanitizerPhase = optimizationPipelinePass(
        name = "HWASanSanitizerPhase",
        pipeline = ::HWASanSanitizerPipeline
)

internal val RemoveRedundantSafepointsPhase = createSimpleNamedCompilerPhase<BitcodePostProcessingContext, Unit>(
        name = "RemoveRedundantSafepoints",
        postactions = getDefaultLlvmModuleActions(),
        op = { context, _ ->
            val isSafepointInliningAllowed = context.shouldInlineSafepoints()
            RemoveRedundantSafepointsPass().runOnModule(
                    module = context.llvm.module,
                    isSafepointInliningAllowed = isSafepointInliningAllowed,
                    enableStackmap = context.config.enableStackmap,
                    safepointExpansionMode = context.config.safepointExpansionMode(),
                    isHWAsanEnabled = context.config.sanitizer == SanitizerKind.HWADDRESS,
            )
        }
)

internal val CStubsPhase = createSimpleNamedCompilerPhase<NativeGenerationState, Unit>(
        name = "CStubs",
        postactions = getDefaultLlvmModuleActions(),
        op = { context, _ -> produceCStubs(context) }
)

internal val LinkBitcodeDependenciesPhase = createSimpleNamedCompilerPhase<NativeGenerationState, List<File>>(
        name = "LinkBitcodeDependencies",
        postactions = getDefaultLlvmModuleActions(),
        op = { context, input -> linkBitcodeDependencies(context, input) }
)

internal val VerifyBitcodePhase = createSimpleNamedCompilerPhase<NativeBackendPhaseContext, LLVMModuleRef>(
        name = "VerifyBitcode",
        op = { _, llvmModule -> verifyModule(llvmModule) }
)

internal val PrintBitcodePhase = createSimpleNamedCompilerPhase<NativeBackendPhaseContext, LLVMModuleRef>(
        name = "PrintBitcode",
        op = { _, llvmModule -> LLVMDumpModule(llvmModule) }
)

internal val CoveragePhase = createSimpleNamedCompilerPhase<NativeGenerationState, Unit>(
        name = "Coverage",
        postactions = getDefaultLlvmModuleActions(),
        op = { context, _ -> runCoveragePass(context) },
)

internal fun <T : BitcodePostProcessingContext> PhaseEngine<T>.runBitcodePostProcessing() {
    val optimizationConfig = createLTOFinalPipelineConfig(
            context,
            context.llvm.targetTriple,
            closedWorld = context.config.isFinalBinary,
            timePasses = context.config.phaseConfig.needProfiling,
    ).let {
        if (context.config.enableThinLTO) it.copy(makeDeclarationsHidden = true, runLLVMPassesInCompiler = false) else it
    }
    if (context.config.enableStackmap) {
        pinK2RStubCalleesInLlvmUsed(
            this@runBitcodePostProcessing.context.llvmModule,
            K2RStubFunctions.linkRootSetFor(context.config.target),
        )
    }
    useContext(OptimizationState(context.config, optimizationConfig, context.performanceManager)) {
        val module = this@runBitcodePostProcessing.context.llvmModule
        if (context.config.runLLVMPassesInCompiler) {
            it.runAndMeasurePhase(StackProtectorPhaseInCompiler, module)
        } else {
            it.runAndMeasurePhase(StackProtectorPhaseInLLVM, module)
        }
        it.runAndMeasurePhase(MandatoryBitcodeLLVMPostprocessingPhase, module)
        // ThinLTO defers optimization, safepoints and used-list cleanup to ThinLtoPreLink.
        if (context.config.enableThinLTO) return@useContext
        it.runAndMeasurePhase(ModuleBitcodeOptimizationPhase, module)
        it.runAndMeasurePhase(LTOBitcodeOptimizationPhase, module)
        when (context.config.sanitizer) {
            SanitizerKind.THREAD -> it.runAndMeasurePhase(ThreadSanitizerPhase, module)
            SanitizerKind.ADDRESS -> it.runAndMeasurePhase(AddressSanitizerPhase, module)
            SanitizerKind.HWADDRESS -> it.runAndMeasurePhase(HWASanSanitizerPhase, module)
            null -> {}
        }
    }
    (context as? NativeGenerationState)?.takeIf { it.coverage.enabled }?.let { state ->
        newEngine(state) { it.runAndMeasurePhase(CoveragePhase) }
    }
    if (context.config.enableThinLTO) return
    runAndMeasurePhase(RemoveRedundantSafepointsPhase)
    // Strip TypeInfo entries that were temporarily added to llvm.used for split SO mode.
    // After optimization, LLVMAddInternalizePass has already run, so we no longer need them.
    (context as? NativeGenerationState)?.llvm?.stripSplitSoTypeInfoFromLlvmUsed()
}

private fun collectUsedSymbolNames(module: LLVMModuleRef, globalName: String): List<String> {
    val usedGlobal = LLVMGetNamedGlobal(module, globalName) ?: return emptyList()
    val initializer = LLVMGetInitializer(usedGlobal) ?: return emptyList()
    val arrayType = LLVMTypeOf(initializer) ?: return emptyList()
    val numElements = LLVMGetArrayLength(arrayType)

    return (0 until numElements).mapNotNull { index ->
        var operand = LLVMGetOperand(initializer, index) ?: return@mapNotNull null
        while (LLVMIsAConstantExpr(operand) != null) {
            operand = LLVMGetOperand(operand, 0) ?: return@mapNotNull null
        }
        LLVMGetValueName(operand)?.toKString()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * Keeps runtime helpers referenced only from the external K2R assembly object alive
 * across internalization and GlobalDCE. Missing names are deliberately ignored: a
 * module only pins the helpers it actually defines.
 */
private fun pinK2RStubCalleesInLlvmUsed(module: LLVMModuleRef, names: Collection<String>) {
    if (names.isEmpty()) return
    val context = LLVMGetModuleContext(module) ?: return
    val pointerType = LLVMPointerTypeInContext(context, 0) ?: return
    val existingNames = collectUsedSymbolNames(module, "llvm.used").toMutableSet()
    val newEntries = names.mapNotNull { name ->
        if (name in existingNames) return@mapNotNull null
        val value = LLVMGetNamedGlobal(module, name)
            ?: LLVMGetNamedFunction(module, name)
            ?: return@mapNotNull null
        existingNames.add(name)
        LLVMConstBitCast(value, pointerType)
    }
    if (newEntries.isEmpty()) return

    val carriedOver = mutableListOf<LLVMValueRef>()
    val existingUsed = LLVMGetNamedGlobal(module, "llvm.used")
    if (existingUsed != null) {
        val initializer = LLVMGetInitializer(existingUsed)
        if (initializer != null && LLVMIsAConstantArray(initializer) != null) {
            val count = LLVMGetArrayLength(LLVMTypeOf(initializer))
            for (index in 0 until count) {
                LLVMGetOperand(initializer, index)?.let(carriedOver::add)
            }
        }
        LLVMDeleteGlobal(existingUsed)
    }

    val allEntries = carriedOver + newEntries
    val arrayType = LLVMArrayType(pointerType, allEntries.size) ?: return
    memScoped {
        val entries = allocArrayOf(allEntries)
        val initializer = LLVMConstArray(pointerType, entries, allEntries.size) ?: return@memScoped
        val newUsed = LLVMAddGlobal(module, arrayType, "llvm.used") ?: return@memScoped
        LLVMSetInitializer(newUsed, initializer)
        LLVMSetLinkage(newUsed, LLVMLinkage.LLVMAppendingLinkage)
        LLVMSetSection(newUsed, "llvm.metadata")
    }
}

private data class SavedLlvmUsed(
    val arrayType: LLVMTypeRef,
    val constantArray: LLVMValueRef,
    val numElements: Int
)

private fun saveLlvmUsedComplete(module: LLVMModuleRef): SavedLlvmUsed? {
    val llvmUsed = LLVMGetNamedGlobal(module, "llvm.used") ?: return null

    val initializer = LLVMGetInitializer(llvmUsed) ?: return null
    val arrayType = LLVMTypeOf(initializer) ?: return null
    val numElements = LLVMGetArrayLength(arrayType)
    return SavedLlvmUsed(arrayType, initializer, numElements)
}

private fun restoreLlvmUsedComplete(
        phaseContext: NativeBackendPhaseContext,
        module: LLVMModuleRef,
        savedUsed: SavedLlvmUsed?,
) {
    if (savedUsed == null) {
        phaseContext.config.configuration.reportInfo("  No saved llvm.used to restore")
        return
    }

    // delete ori llvm.used
    val existingUsed = LLVMGetNamedGlobal(module, "llvm.used")
    if (existingUsed != null) {
        LLVMDeleteGlobal(existingUsed)
    }

    val context = LLVMGetModuleContext(module) ?: throw RuntimeException("Cannot get module context")

    val ptrType = LLVMPointerTypeInContext(context, 0) ?: throw RuntimeException("Cannot create ptr type")

    // get elements from llvm.used
    val elements = (0 until savedUsed.numElements).mapNotNull { i ->
        var operand = LLVMGetOperand(savedUsed.constantArray, i) ?: return@mapNotNull null

        //  bitcast/constantexpr, get symbol
        while (LLVMIsAConstantExpr(operand) != null) {
            operand = LLVMGetOperand(operand, 0) ?: return@mapNotNull null
        }

        val symbolName = LLVMGetValueName(operand)?.toKString()
        if (symbolName.isNullOrEmpty()) {
            phaseContext.diagnosticReporter.report(
                    NativeBackendDiagnostics.LLVM_WARNING,
                    "    Warning: Empty symbol name at index $i",
            )
            return@mapNotNull null
        }

        // find symbol in new module
        val newValue = LLVMGetNamedGlobal(module, symbolName)
                       ?: LLVMGetNamedFunction(module, symbolName)

        if (newValue == null) {
            phaseContext.diagnosticReporter.report(
                    NativeBackendDiagnostics.LLVM_WARNING,
                    "    Warning: Symbol not found in new module: $symbolName",
            )
            return@mapNotNull null
        }

        LLVMConstBitCast(newValue, ptrType)
    }

    if (elements.isEmpty()) {
        throw IllegalStateException("Error: No elements could be restored")
    }
    
    val arrayType = LLVMArrayType(ptrType, elements.size)
            ?: throw IllegalStateException("Error: Cannot create array type")
    
    memScoped {
        val elementsArray = allocArrayOf(elements)
        val newArrayValue = LLVMConstArray(ptrType, elementsArray, elements.size)
                ?: throw IllegalStateException("Error: Cannot create constant array")
    
        val newUsed = LLVMAddGlobal(module, arrayType, "llvm.used")
                ?: throw IllegalStateException("Error: Cannot add llvm.used global")
        LLVMSetInitializer(newUsed, newArrayValue)
        LLVMSetLinkage(newUsed, LLVMLinkage.LLVMAppendingLinkage)
        LLVMSetSection(newUsed, "llvm.metadata")
    }
}

internal fun linkBitcodeFilesWithLlvmLink(context: NativeBackendPhaseContext, inputFiles: List<String>, outputFile: String) {
    val platform = context.config.platform
    val llvmLinkPath = "${platform.absoluteLlvmHome}/bin/llvm-link"
    val command = mutableListOf<String>().apply {
        add(llvmLinkPath)
        add("-o")
        add(outputFile)
        addAll(inputFiles)
    }
    val processBuilder = ProcessBuilder(command)
    processBuilder.redirectErrorStream(true)
    val process = processBuilder.start()
    val output = process.inputStream.bufferedReader().readText()
    val exitCode = process.waitFor()

    if (exitCode != 0) {
        throw RuntimeException("llvm-link failed with exit code $exitCode: $output")
    }

    val outputExists = File(outputFile).exists()
    val outputSize = if (outputExists) File(outputFile).length() else 0

    if (!outputExists || outputSize == 0L) {
        throw RuntimeException("llvm-link produced empty or missing output file")
    }
}

internal fun splitBitcodeFile(context: NativeBackendPhaseContext, inputBitcodePath: String, numPartitions: UInt, outputPrefix: String) {
    val command = listOf(
        context.config.llvmSplitPath,
        "-j=$numPartitions",
        "-o=$outputPrefix",
        "--preserve-locals",
        inputBitcodePath
    )
    context.config.configuration.reportInfo("llvm-split command: ${command.joinToString(" ")}")
    val processBuilder = ProcessBuilder(command)
    processBuilder.redirectErrorStream(true)

    try {
        val process = processBuilder.start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()

        if (exitCode != 0) {
            throw RuntimeException("llvm-split failed with exit code $exitCode: $output")
        }
    } catch (e: IOException) {
        throw RuntimeException("Failed to execute llvm-split: ${e.message}", e)
    }
}

internal fun <T : BitcodePostProcessingContext> PhaseEngine<T>.runBitcodePostProcessingCoroutines(bitcodeFileOri: java.io.File) {
    var savedUsed: SavedLlvmUsed? = null
    val tempFiles = createTempFiles(context.config, null)
    val bitcodeFiletmp = tempFiles.create(context.config.shortModuleName ?: "tmp_ori", ".bc")
    val originalModule = this@runBitcodePostProcessingCoroutines.context.llvmModule
    val bitcodeFile = File(bitcodeFiletmp.toString())

    if (context.config.enableStackmap) {
        pinK2RStubCalleesInLlvmUsed(
            originalModule,
            K2RStubFunctions.linkRootSetFor(context.config.target),
        )
    }

    savedUsed = saveLlvmUsedComplete(originalModule)
    val splitSoTypeInfoNames = (context as? NativeGenerationState)
            ?.llvm
            ?.splitSoTypeInfoUsedGlobals
            ?.mapNotNull { LLVMGetValueName(it)?.toKString()?.takeIf(String::isNotEmpty) }
            ?.toSet()
            .orEmpty()
    LLVMWriteBitcodeToFile(originalModule, bitcodeFile.absolutePath)
    val outputPrefix = bitcodeFile.absolutePath.removeSuffix(".bc") + "_part_"
    splitBitcodeFile(context, bitcodeFile.absolutePath, context.config.splitBCfile, outputPrefix)

    val processedModules = runBlocking {
        val jobs = (0 until context.config.splitBCfile.toInt()).map { i ->
            async(Dispatchers.Default) {
                val partFile = "${bitcodeFile.absolutePath.removeSuffix(".bc")}_part_$i"
                val independentContext = LLVMContextCreate() ?: throw OutOfMemoryError("Failed to create LLVM context")
                try {
                    val optimizationConfig = createLTOFinalPipelineConfig(
                            context,
                            context.llvm.targetTriple,
                            closedWorld = false,
                            timePasses = context.config.phaseConfig.needProfiling,
                    )
                    useContext(OptimizationState(context.config, optimizationConfig, context.performanceManager)) { bitcodeEngine ->
                        if (File(partFile).exists()) {
                            val partModule = parseBitcodeFile(context, context.diagnosticReporter, independentContext, partFile)
                            if (context.config.runLLVMPassesInCompiler) {
                                bitcodeEngine.runPhase(StackProtectorPhaseInCompiler, partModule)
                            } else {
                                bitcodeEngine.runPhase(StackProtectorPhaseInLLVM, partModule)
                            }
                            bitcodeEngine.runPhase(MandatoryBitcodeLLVMPostprocessingPhase, partModule)
                            bitcodeEngine.runPhase(ModuleBitcodeOptimizationPhase, partModule)
                            val tempFile = "${bitcodeFile.absolutePath.removeSuffix(".bc")}_opt_temp_$i.bc"
                            LLVMWriteBitcodeToFile(partModule, tempFile)
                            tempFile
                        } else {
                            null
                        }
                    }
                } finally {
                    LLVMContextDispose(independentContext)
                }
            }
        }
        jobs.awaitAll().filterNotNull()
    }

    if (processedModules.isNotEmpty()) {
        context.config.configuration.reportInfo("=== Success using parallel ===")

        val tempBitcodeFiles = mutableListOf<String>()
        processedModules.forEachIndexed { index, processedModule ->
            val tempFile = "${bitcodeFile.absolutePath.removeSuffix(".bc")}_opt_temp_$index.bc"
            tempBitcodeFiles.add(tempFile)
        }

        var bitcodeFileOriFinal: File? = null
        bitcodeFileOriFinal = File(bitcodeFileOri.toString())
        linkBitcodeFilesWithLlvmLink(context, tempBitcodeFiles, bitcodeFileOriFinal.absolutePath)

        val tmpContext = LLVMContextCreate() ?: throw RuntimeException("Failed to create context for merged module")
        var moduleTmp = parseBitcodeFile(context, context.diagnosticReporter, tmpContext, bitcodeFileOriFinal.absolutePath)
        // restore llvm.used
        restoreLlvmUsedComplete(context, moduleTmp, savedUsed)

        // Create a new BitcodePostProcessingContext for moduleTmp which makes the phases operate on the correct module
        val tmpBitcodeContext = BitcodePostProcessingContextImpl(
            context.config,
            moduleTmp,
            tmpContext
        )

        useContext(tmpBitcodeContext) { tmpPhaseEngine ->
            val ltoOptimizationConfig = createLTOFinalPipelineConfig(
                context,
                tmpBitcodeContext.llvm.targetTriple,
                closedWorld = context.config.isFinalBinary,
                timePasses = context.config.phaseConfig.needProfiling,
            )
            tmpPhaseEngine.useContext(OptimizationState(context.config, ltoOptimizationConfig, context.performanceManager)) { bitcodeEngine ->
                bitcodeEngine.runPhase(LTOBitcodeOptimizationPhase, moduleTmp)
                when (context.config.sanitizer) {
                    SanitizerKind.THREAD -> bitcodeEngine.runPhase(ThreadSanitizerPhase, moduleTmp)
                    SanitizerKind.ADDRESS -> bitcodeEngine.runPhase(AddressSanitizerPhase, moduleTmp)
                    SanitizerKind.HWADDRESS -> bitcodeEngine.runPhase(HWASanSanitizerPhase, moduleTmp)
                    null -> {}
                }
            }
            // Run RemoveRedundantSafepointsPhase unconditionally for both ON and
            // OFF: the OFF baseline runs the phase safely and gating it off
            // regresses throughput.
            tmpPhaseEngine.runPhase(RemoveRedundantSafepointsPhase)

            // Strip TypeInfo entries that were temporarily added to llvm.used for split SO mode.
            // After optimization, LLVMAddInternalizePass has already run, so we no longer need them.
            (context as? NativeGenerationState)?.llvm?.stripSplitSoTypeInfoFromLlvmUsed(moduleTmp,
                splitSoTypeInfoNames)

            // Use the new phase that accepts module as explicit parameter
            val originalNativeState = this@runBitcodePostProcessingCoroutines.context as NativeGenerationState
            val checkExternalCalls = context.config.checkStateAtExternalCalls
            if (checkExternalCalls) {
                tmpPhaseEngine.runPhase(
                    RewriteExternalCallsCheckerGlobalsWithModule,
                    RewriteExternalCallsCheckerGlobalsInput(originalNativeState, moduleTmp)
                )
            }
        }

        if (context.config.produce.isFullCache) {
            val originalNativeState = context as NativeGenerationState
            newEngine(originalNativeState) { nativeEngine ->
                nativeEngine.runPhase(SaveAdditionalCacheInfoPhase)
            }
        }

        runPhase(WriteBitcodeFilePhase, WriteBitcodeFileInput(moduleTmp, bitcodeFileOriFinal))

        // clear temp file
        tempBitcodeFiles.forEach { tempFile ->
            try {
                File(tempFile).delete()
            } catch (e: Exception) {
                context.diagnosticReporter.report(
                        NativeBackendDiagnostics.LLVM_WARNING,
                        "Warning: Failed to clean up $tempFile: ${e.message}",
                )
            }
        }

        for (i in 0 until context.config.splitBCfile.toInt()) {
           val partFile = "${bitcodeFile.absolutePath.removeSuffix(".bc")}_part_$i"
           File(partFile).delete()
        }
    } else {
        throw IllegalStateException("llvm-split produced no partitions for ${bitcodeFile.absolutePath}")
    }
}
