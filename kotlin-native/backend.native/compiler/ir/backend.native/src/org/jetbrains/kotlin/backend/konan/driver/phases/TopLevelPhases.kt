/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.driver.phases

import kotlinx.cinterop.toKString
import llvm.LLVMGetValueName
import llvm.LLVMModuleRef
import llvm.LLVMDisposeModule
import llvm.LLVMContextCreate
import llvm.LLVMContextDispose
import llvm.LLVMWriteBitcodeToFile
import org.jetbrains.kotlin.backend.common.phaser.PhaseEngine
import org.jetbrains.kotlin.backend.konan.*
import org.jetbrains.kotlin.backend.konan.driver.PerformanceManagerContext
import org.jetbrains.kotlin.backend.konan.driver.NativeBackendPhaseContext
import org.jetbrains.kotlin.backend.konan.driver.utilities.CExportFiles
import org.jetbrains.kotlin.backend.konan.driver.utilities.createTempFiles
import org.jetbrains.kotlin.backend.konan.ir.konanLibrary
import org.jetbrains.kotlin.backend.konan.llvm.parseBitcodeFile
import org.jetbrains.kotlin.backend.konan.llvm.runKsgPhase
import org.jetbrains.kotlin.backend.konan.serialization.CacheDeserializationStrategy
import org.jetbrains.kotlin.backend.konan.serialization.PartialCacheInfo
import org.jetbrains.kotlin.cli.common.config.kotlinSourceRoots
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.cli.reportInfo
import org.jetbrains.kotlin.config.LoggingContext
import org.jetbrains.kotlin.config.incrementalCompilation
import org.jetbrains.kotlin.config.phaser.NamedCompilerPhase
import org.jetbrains.kotlin.ir.IrBasedFunctionFactory.Companion.isFunctionInterfaceFile
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.impl.IrFileImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.ir.declarations.path
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.konan.TempFiles
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.config.verifyBitcode
import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.library.javaFile
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.util.PerformanceManager
import org.jetbrains.kotlin.util.PerformanceManagerImpl
import org.jetbrains.kotlin.util.PhaseType
import org.jetbrains.kotlin.util.tryMeasureDynamicPhaseTime
import org.jetbrains.kotlin.util.tryMeasurePhaseTime
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal fun PhaseEngine<NativeBackendPhaseContext>.runFrontend(config: NativeSecondStageCompilationConfig, environment: KotlinCoreEnvironment): FrontendPhaseOutput.Full? {
    val languageVersion = config.languageVersionSettings.languageVersion
    val kotlinSourceRoots = environment.configuration.kotlinSourceRoots
    if (languageVersion.usesK2 && kotlinSourceRoots.isNotEmpty()) {
        throw Error("Attempt to run K1 from unsupported LV=${languageVersion}")
    }

    val frontendOutput = useContext(FrontendContextImpl(config)) { it.runPhase(FrontendPhase, environment) }
    return frontendOutput as? FrontendPhaseOutput.Full
}

internal fun PhaseEngine<NativeBackendPhaseContext>.linkKlibs(
        frontendOutput: FrontendPhaseOutput.Full,
): LinkKlibsOutput = linkKlibs(frontendOutput, {}).first

internal fun <T> PhaseEngine<NativeBackendPhaseContext>.linkKlibs(
        frontendOutput: FrontendPhaseOutput.Full,
        produceAdditionalOutput: (PhaseEngine<out LinkKlibsContext>) -> T
): Pair<LinkKlibsOutput, T> {
    val config = this.context.config
    val psiToIrContext = LinkKlibsContextImpl(config, frontendOutput.moduleDescriptor, frontendOutput.bindingContext)
    val [linkKlibsOutput, additionalOutput] = useContext(psiToIrContext) { psiToIrEngine ->
        val additionalOutput = produceAdditionalOutput(psiToIrEngine)
        val linkKlibsInput = LinkKlibsInput(frontendOutput.moduleDescriptor)
        val output = psiToIrEngine.runAndMeasurePhase(LinkKlibsPhase, linkKlibsInput)
        psiToIrEngine.runSpecialBackendChecks(output.irModule, output.irBuiltIns, output.symbols)
        output to additionalOutput
    }
    runAndMeasurePhase(CopyDefaultValuesToActualPhase, Pair(linkKlibsOutput.irModule, linkKlibsOutput.irBuiltIns))
    return linkKlibsOutput to additionalOutput
}

internal fun <C : NativeBackendPhaseContext> PhaseEngine<C>.runBackend(backendContext: Context, irModule: IrModuleFragment, performanceManager: PerformanceManager?) {
    val config = context.config
    useContext(backendContext) { backendEngine ->
        backendEngine.runAndMeasurePhase(functionsWithoutBoundCheck)
        var dependenciesToCompilePrinted = false

        fun createGenerationState(fragment: BackendJobFragment): NativeGenerationState {
            val outputPath = config.cacheSupport.tryGetImplicitOutput(fragment.cacheDeserializationStrategy) ?: config.outputPath
            val outputFiles = OutputFiles(outputPath, config.target, config.produce)
            val generationState = NativeGenerationState(context.config, backendContext,
                    fragment.cacheDeserializationStrategy, fragment.dependenciesTracker, fragment.llvmModuleSpecification, outputFiles,
                    llvmModuleName = "out", // TODO: Currently, all llvm modules are named as "out" which might lead to collisions.
                    fragment.performanceManager
            )
            try {
                val module = fragment.irModule
                newEngine(generationState) { generationStateEngine ->
                    if (context.config.produce.isCache) {
                        generationStateEngine.runAndMeasurePhase(BuildAdditionalCacheInfoPhase, module)
                        if (context.config.produce.isHeaderCache) return@newEngine
                    }
                    if (context.config.produce == CompilerOutputKind.PROGRAM) {
                        generationStateEngine.runAndMeasurePhase(EntryPointPhase, module)
                    }
                }
                return generationState
            } catch (t: Throwable) {
                generationState.dispose()
                throw t
            }
        }

        fun NativeGenerationState.runEngineForLowerings(block: PhaseEngine<NativeGenerationState>.() -> Unit) {
            try {
                newEngine(this) { generationStateEngine ->
                    generationStateEngine.block()
                }
            } catch (t: Throwable) {
                this.dispose()
                throw t
            }
        }

        fun NativeGenerationState.runSpecifiedLowerings(fragment: BackendJobFragment, loweringsToLaunch: LoweringList) {
            runEngineForLowerings {
                if (context.config.printModule && !dependenciesToCompilePrinted) {
                    val dependenciesToCompile = findDependenciesToCompile()
                    val uniqueNameByModule = context.config.librariesWithDependencies()
                            .mapNotNull { library ->
                                context.context.irModules[library.path]
                                        ?.takeIf { context.llvmModuleSpecification.containsModule(it) }
                                        ?.let { it to library.uniqueName }
                            }
                            .toMap()
                    dependenciesToCompile.forEach { dependencyModule ->
                        val uniqueName = uniqueNameByModule[dependencyModule] ?: dependencyModule.name.asString()
                        println("[dependenciesToCompile] $uniqueName")
                    }
                    dependenciesToCompilePrinted = true
                    throw KonanCompilationException("Stopped after printing dependenciesToCompile (-Xbinary=printModule=true)")
                }
                val module = fragment.irModule
                partiallyLowerModuleWithDependencies(module, loweringsToLaunch, performanceManager)
            }
        }

        fun NativeGenerationState.runSpecifiedLowerings(fragment: BackendJobFragment, moduleLowering: ModuleLowering) {
            runEngineForLowerings {
                val module = fragment.irModule
                partiallyLowerModuleWithDependencies(module, moduleLowering, performanceManager)
            }
        }

        fun NativeGenerationState.finalizeLowerings(fragment: BackendJobFragment) {
            runEngineForLowerings {
                val module = fragment.irModule
                val dependenciesToCompile = findDependenciesToCompile()
                mergeDependencies(module, dependenciesToCompile)
            }
        }

        fun List<BackendJobFragment>.runAllLowerings(): List<NativeGenerationState> {
            val generationStates = this.map { fragment -> createGenerationState(fragment) }
            val fragmentWithState = this.zip(generationStates)

            // In Kotlin/Native, lowerings are run not over modules, but over individual files.
            // This means that there is no guarantee that after running a lowering in file A, the same lowering has already been run in file B,
            // and vice versa.
            // However, in order to validate IR after inlining, we have to make sure that all the modules being compiled are lowered to the same
            // stage, because otherwise we may be actually validating a partially lowered IR that may not pass certain checks
            // (like IR visibility checks).
            // This is what we call a 'lowering synchronization point'.
            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, validateIrBeforeLowering) }
            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, checkInlineCallCyclesPhase) }

            run {
                // This is a so-called "KLIB Common Lowerings Prefix".
                //
                // Note: All lowerings up to but excluding "InlineAllFunctions" are supposed to modify only the lowered file.
                // By contrast, "InlineAllFunctions" may mutate multiple files at the same time, and some files can be even
                // mutated several times by little pieces. Which is a completely different behavior as compared to other lowerings.
                // "InlineAllFunctions" expects that for an inlined function all preceding lowerings (including generation of
                // synthetic accessors) have been already applied.
                // To avoid overcomplicating things and to keep running the preceding lowerings with "modify-only-lowered-file"
                // invariant, we would like to put a synchronization point immediately before "InlineAllFunctions".
                fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, getLoweringsUpToAndIncludingSyntheticAccessors()) }
                fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, validateIrAfterInliningOnlyPrivateFunctions) }
                fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, listOf(inlineAllFunctionsPhase)) }
                fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, listOf(specialObjCValidationPhase, redundantCastsRemoverPhase)) }
            }

            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, validateIrAfterInliningAllFunctions) }
            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, listOf(constEvaluationPhase)) }
            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, state.context.config.getLoweringsAfterInlining()) }
            fragmentWithState.forEach { [fragment, state] -> state.runSpecifiedLowerings(fragment, validateIrAfterLowering) }

            fragmentWithState.forEach { [fragment, state] -> state.finalizeLowerings(fragment) }

            return generationStates
        }

        fun runAfterLowerings(fragment: BackendJobFragment, generationState: NativeGenerationState) {
            val tempFiles = createTempFiles(config, fragment.cacheDeserializationStrategy)
            val outputFiles = generationState.outputFiles
            if (context.config.produce.isHeaderCache) {
                newEngine(generationState) { generationStateEngine ->
                    generationStateEngine.runAndMeasurePhase(SaveAdditionalCacheInfoPhase)
                    File(outputFiles.nativeBinaryFile).createNew()
                    generationStateEngine.runAndMeasurePhase(FinalizeCachePhase, outputFiles)
                }
                return
            }
            try {
                fragment.performanceManager?.notifyPhaseStarted(PhaseType.Backend)
                backendEngine.useContext(generationState, copyState = true) { generationStateEngine ->
                    val bitcodeFile = tempFiles.create(generationState.llvmModuleName, ".bc").javaFile()
                    val cExportFiles = if (config.produceCInterface) {
                        CExportFiles(
                                cppAdapter = tempFiles.create("api", ".cpp").javaFile(),
                                bitcodeAdapter = tempFiles.create("api", ".bc").javaFile(),
                                header = outputFiles.cAdapterHeader.javaFile(),
                                def = if (config.target.family == Family.MINGW) outputFiles.cAdapterDef.javaFile() else null,
                        )
                    } else null
                    // TODO: Make this work if we first compile all the fragments and only after that run the link phases.
                    var thinLtoPartitions = generationStateEngine.compileModule(fragment.irModule, backendContext.irBuiltIns, bitcodeFile, cExportFiles)
                    if (generationState.config.emitRuntimeOpt.value == 1) {
                        if (config.enableThinLTO) {
                            generationState.dispose()
                            val runtimeContext = LLVMContextCreate()!!
                            var ownsRuntimeContext = true
                            try {
                                val runtimeModule = parseBitcodeFile(generationState, generationState.diagnosticReporter,
                                        runtimeContext, generationState.config.runtimeBitcodePath)
                                var ownsRuntimeModule = true
                                try {
                                    runKsgPhase(runtimeModule, config.enableStackmap)
                                    thinLtoPartitions = generationStateEngine.runAndMeasurePhase(ThinLtoPreLinkPhase,
                                            ThinLtoPreLinkInput(runtimeModule, bitcodeFile, takeModule = {
                                                ownsRuntimeModule = false
                                                runtimeModule
                                            }, releaseContext = {
                                                LLVMContextDispose(runtimeContext)
                                                ownsRuntimeContext = false
                                            }))
                                } finally {
                                    if (ownsRuntimeModule) LLVMDisposeModule(runtimeModule)
                                }
                            } finally {
                                if (ownsRuntimeContext) LLVMContextDispose(runtimeContext)
                            }
                        } else {
                            java.io.File(generationState.config.runtimeBitcodePath).copyTo(java.io.File(bitcodeFile.path),true)
                            // Split-module quirk: the dist runtime bitcode we just stamped in carries the
                            // export_for_cpp_runtime_k markers only as @llvm.global.annotations (it was
                            // clang-compiled C++ and never saw the Kotlin-side KSG lower). In a monolithic
                            // build these get lowered when runtime.bc is llvm-linked into the Kotlin module;
                            // here runtime.bc IS the module, so re-run KSG on it — annotate -> stubtype fn
                            // attr — else the clang-stage KSG (which reads fn attrs only) leaves cross-so
                            // C->K calls (e.g. WorkerExecuteAfterLaunchpad) bare and GC stack-walking then
                            // misreads the C++ caller frames as Kotlin frames. Gated on enableStackmap
                            // (same gate as runKsgPhase; OFF is a no-op there anyway).
                            if (generationState.config.enableStackmap) {
                                val ksgCtx = LLVMContextCreate()
                                        ?: throw OutOfMemoryError("Failed to create LLVM context for runtime-module KSG lower")
                                try {
                                    val runtimeModule = parseBitcodeFile(
                                            generationState, generationState.diagnosticReporter, ksgCtx, bitcodeFile.path)
                                    runKsgPhase(runtimeModule, enableStackmap = true)
                                    LLVMWriteBitcodeToFile(runtimeModule, bitcodeFile.path)
                                } finally {
                                    LLVMContextDispose(ksgCtx)
                                }
                            }
                        }
                    }
                    // Split here
                    val dependenciesTrackingResult = generationState.dependenciesTracker.collectResult()
                    val depsFilePath = config.writeSerializedDependencies
                    if (!depsFilePath.isNullOrEmpty()) {
                        depsFilePath.File().writeLines(DependenciesTrackingResult.serialize(dependenciesTrackingResult))
                    }
                    val moduleCompilationOutput = ModuleCompilationOutput(bitcodeFile, dependenciesTrackingResult, thinLtoPartitions)
                    generationStateEngine.compileAndLink(
                            moduleCompilationOutput,
                            outputFiles.mainFileName,
                            outputFiles,
                            tempFiles,
                    )
                }
            } finally {
                tempFiles.dispose()
                fragment.performanceManager?.notifyPhaseFinished(PhaseType.Backend)
            }
        }

        val fragments = backendEngine.splitIntoFragments(irModule, performanceManager)
        val fragmentsList = fragments.toList()
        val generationStates = performanceManager.tryMeasurePhaseTime(PhaseType.IrLowering) {
            fragmentsList.runAllLowerings()
        }

        val threadsCount = context.config.threadsCount
        if (threadsCount == 1) {
            fragmentsList.zip(generationStates).forEach { [fragment, generationState] ->
                runAfterLowerings(fragment, generationState)
            }
        } else {
            if (fragmentsList.size == 1) {
                runAfterLowerings(fragmentsList.first(), generationStates.first())
            } else {
                // We'd love to run entire pipeline in parallel, but it's difficult (mainly because of the lowerings,
                // which need cross-file access all the time and it's not easy to overcome this). So, for now,
                // we split the pipeline into two parts - everything before lowerings (including them)
                // which is run sequentially, and everything else which is run in parallel.
                val executor = Executors.newFixedThreadPool(threadsCount)
                val thrownFromThread = AtomicReference<Throwable?>(null)
                val tasks = fragmentsList.zip(generationStates).map { [fragment, generationState] ->
                    Callable {
                        try {
                            // Currently, it's not possible to initialize the correct thread on `PerformanceManager` creation
                            // because new threads are spawned here when `fragment` with its `PerformanceManager` is already initialized.
                            fragment.performanceManager?.initializeCurrentThread()
                            runAfterLowerings(fragment, generationState)
                        } catch (t: Throwable) {
                            thrownFromThread.set(t)
                        }
                    }
                }
                executor.invokeAll(tasks.toList())
                executor.shutdown()
                executor.awaitTermination(1, TimeUnit.DAYS)
                thrownFromThread.get()?.let { throw it }
            }
        }

        if (performanceManager != null) {
            fragments.forEach {
                performanceManager.addOtherUnitStats(it.performanceManager?.unitStats)
            }
        }
    }
}

internal fun <C : NativeBackendPhaseContext> PhaseEngine<C>.runBitcodeBackend(
        context: BitcodePostProcessingContext,
        dependencies: DependenciesTrackingResult,
        takeModule: () -> LLVMModuleRef,
        releaseContext: () -> Unit,
) {
    useContext(context) { bitcodeEngine ->
        val tempFiles = createTempFiles(context.config, null)
        try {
            val bitcodeFile = tempFiles.create(context.config.shortModuleName ?: "out", ".bc").javaFile()
            val outputPath = context.config.outputPath
            val outputFiles = OutputFiles(outputPath, context.config.target, context.config.produce)
            runKsgPhase(context.llvm.module, context.config.enableStackmap)
            val partitions = if (context.config.enableThinLTO) {
                bitcodeEngine.runBitcodePostProcessing()
                bitcodeEngine.runAndMeasurePhase(ThinLtoPreLinkPhase,
                        ThinLtoPreLinkInput(context.llvmModule, bitcodeFile, takeModule, releaseContext))
            } else {
                if (context.config.splitBCfile == 1u) {
                    bitcodeEngine.runBitcodePostProcessing()
                    runAndMeasurePhase(WriteBitcodeFilePhase, WriteBitcodeFileInput(context.llvm.module, bitcodeFile))
                } else {
                    newEngine(context) { it.runBitcodePostProcessingCoroutines(bitcodeFile) }
                    context.config.configuration.reportInfo("=== Skipping WriteBitcodeFilePhase because splitBCfile is enabled ===")
                }
                null
            }
            val moduleCompilationOutput = ModuleCompilationOutput(bitcodeFile, dependencies, partitions)
            compileAndLink(moduleCompilationOutput, outputFiles.mainFileName, outputFiles, tempFiles)
        } finally {
            tempFiles.dispose()
        }
    }
}

private fun isReferencedByNativeRuntime(declarations: List<IrDeclaration>): Boolean =
        declarations.any {
            it.hasAnnotation(RuntimeNames.exportTypeInfoAnnotation)
                    || it.hasAnnotation(RuntimeNames.exportForCppRuntime)
        } || declarations.any {
            it is IrClass && isReferencedByNativeRuntime(it.declarations)
        }

private data class BackendJobFragment(
        val irModule: IrModuleFragment,
        val cacheDeserializationStrategy: CacheDeserializationStrategy?,
        val dependenciesTracker: DependenciesTracker,
        val llvmModuleSpecification: LlvmModuleSpecification,
        val performanceManager: PerformanceManager?,
)

private fun PhaseEngine<out Context>.splitIntoFragments(
        input: IrModuleFragment,
        mainPerfManager: PerformanceManager?,
): Sequence<BackendJobFragment> {
    val config = context.config
    return if (context.config.producePerFileCache) {
        val files = input.files.toList()
        val containsStdlib = config.libraryToCache!!.klib == context.stdlibModule.konanLibrary

        files.asSequence().filter { !it.isFunctionInterfaceFile }.map { file ->
            val cacheDeserializationStrategy = CacheDeserializationStrategy.SingleFile(file.path, file.packageFqName.asString())
            val llvmModuleSpecification = CacheLlvmModuleSpecification(
                    config.cachedLibraries,
                    PartialCacheInfo(config.libraryToCache!!.klib, cacheDeserializationStrategy),
                    containsStdlib = containsStdlib
            )
            val dependenciesTracker = DependenciesTrackerImpl(llvmModuleSpecification, context.config, context)
            val fragment = IrModuleFragmentImpl(input.descriptor)
            fragment.files += file
            if (containsStdlib && cacheDeserializationStrategy.containsKFunctionImpl)
                fragment.files += files.filter { it.isFunctionInterfaceFile }

            if (containsStdlib && cacheDeserializationStrategy.containsRuntime) {
                files.filter { isReferencedByNativeRuntime(it.declarations) }
                        .forEach { dependenciesTracker.add(it) }
            }

            fragment.files.filterIsInstance<IrFileImpl>().forEach {
                it.module = fragment
            }
            BackendJobFragment(
                    fragment,
                    cacheDeserializationStrategy,
                    dependenciesTracker,
                    llvmModuleSpecification,
                    PerformanceManagerImpl.createChildIfNeeded(mainPerfManager, start = false),
            )
        }
    } else {
        val llvmModuleSpecification = if (config.produce.isCache) {
            val containsStdlib = config.libraryToCache!!.klib == context.stdlibModule.konanLibrary
            CacheLlvmModuleSpecification(config.cachedLibraries, context.config.libraryToCache!!, containsStdlib = containsStdlib)
        } else {
            DefaultLlvmModuleSpecification(config.cachedLibraries)
        }
        sequenceOf(
                BackendJobFragment(
                        input,
                        context.config.libraryToCache?.strategy,
                        DependenciesTrackerImpl(llvmModuleSpecification, context.config, context),
                        llvmModuleSpecification,
                        PerformanceManagerImpl.createChildIfNeeded(mainPerfManager, start = false),
                )
        )
    }
}

internal data class ModuleCompilationOutput(
        val bitcodeFile: java.io.File,
        val dependenciesTrackingResult: DependenciesTrackingResult,
        val thinLtoPartitions: List<java.io.File>?,
)

/**
 * 1. Runs IR lowerings
 * 2. Runs LTO.
 * 3. Translates IR to LLVM IR.
 * 4. Optimizes it.
 * 5. Serializes it to a bitcode file.
 */
internal fun PhaseEngine<NativeGenerationState>.compileModule(
        module: IrModuleFragment,
        irBuiltIns: IrBuiltIns,
        bitcodeFile: java.io.File,
        cExportFiles: CExportFiles?,
): List<java.io.File>? {
    runBackendCodegen(module, irBuiltIns, cExportFiles)
    val checkExternalCalls = context.config.checkStateAtExternalCalls
    if (checkExternalCalls) {
        runAndMeasurePhase(CheckExternalCallsPhase)
    }
    runKsgPhase(context.llvm.module, context.config.enableStackmap)
    if (context.config.enableThinLTO) {
        // Standalone runtime emission uses the distribution's bitcode instead.
        if (context.config.emitRuntimeOpt.value == 1) return null
        newEngine(context as BitcodePostProcessingContext) { it.runBitcodePostProcessing() }
        val llvm = context.llvm
        val temporaryTypeInfoNames = llvm.splitSoTypeInfoUsedGlobals
                .mapNotNull { LLVMGetValueName(it)?.toKString()?.takeIf(String::isNotEmpty) }
                .toSet()
        return runAndMeasurePhase(ThinLtoPreLinkPhase,
                ThinLtoPreLinkInput(context.llvmModule, bitcodeFile, context::takeLlvmModule, context::dispose) { partition ->
                    llvm.stripSplitSoTypeInfoFromLlvmUsed(partition, temporaryTypeInfoNames)
                })
    }
    if (context.config.splitBCfile == 1u) {
        newEngine(context as BitcodePostProcessingContext) { it.runBitcodePostProcessing() }
        if (checkExternalCalls) {
            runAndMeasurePhase(RewriteExternalCallsCheckerGlobals)
        }
        if (context.config.produce.isFullCache) {
            runAndMeasurePhase(SaveAdditionalCacheInfoPhase)
        }
        runAndMeasurePhase(WriteBitcodeFilePhase, WriteBitcodeFileInput(context.llvm.module, bitcodeFile))
    } else {
        newEngine(context as BitcodePostProcessingContext) { it.runBitcodePostProcessingCoroutines(bitcodeFile) }
    }
    return null
}


internal fun <C : NativeBackendPhaseContext> PhaseEngine<C>.compileAndLink(
        moduleCompilationOutput: ModuleCompilationOutput,
        linkerOutputFile: String,
        outputFiles: OutputFiles,
        temporaryFiles: TempFiles,
) {
    val compilationResults = moduleCompilationOutput.thinLtoPartitions ?: run {
        val result = temporaryFiles.create(File(outputFiles.nativeBinaryFile).name, ".o").javaFile()
        runAndMeasurePhase(ObjectFilesPhase, ObjectFilesPhaseInput(moduleCompilationOutput.bitcodeFile, result))
        listOf(result)
    }
    val linkerOutputKind = determineLinkerOutput(context)
    val [linkerInputs, cacheBinaries] = run {
        val resolvedCacheBinaries by lazy { resolveCacheBinaries(context.config.cachedLibraries, moduleCompilationOutput.dependenciesTrackingResult) }
        when {
            context.config.produce == CompilerOutputKind.STATIC_CACHE -> {
                compilationResults to ResolvedCacheBinaries(emptyList(), emptyList())
            }
            shouldPerformPreLink(context.config, resolvedCacheBinaries, linkerOutputKind) -> {
                val prelinkResult = temporaryFiles.create("withStaticCaches", ".o").javaFile()
                runAndMeasurePhase(PreLinkCachesPhase, PreLinkCachesInput(compilationResults, resolvedCacheBinaries, prelinkResult))
                // Static caches are linked into binary, so we don't need to pass them.
                listOf(prelinkResult) to ResolvedCacheBinaries(emptyList(), resolvedCacheBinaries.dynamic)
            }
            else -> {
                compilationResults to resolvedCacheBinaries
            }
        }
    }
    val linkerPhaseInput = LinkerPhaseInput(
            linkerOutputFile,
            linkerOutputKind,
            linkerInputs.map { it.canonicalPath },
            moduleCompilationOutput.dependenciesTrackingResult,
            outputFiles,
            temporaryFiles,
            cacheBinaries,
            isCoverageEnabled = context.config.isCoverageEnabled,
    )
    runAndMeasurePhase(LinkerPhase, linkerPhaseInput)
    if (context.config.produce.isCache) {
        runAndMeasurePhase(FinalizeCachePhase, outputFiles)
    }

    // OHOS debug + incremental: strip unreferenced DWARF and compress debug sections.
    // Default: nativeDebuginfoMinify = true.
    val nativeDebuginfoMinify: Boolean =
            context.config.configuration.get(NativeConfigurationKeys.NATIVE_DEBUGINFO_MINIFY) ?: true
    if (Family.OHOS == context.config.target.family &&
            CompilerOutputKind.DYNAMIC == context.config.produce &&
            context.config.debug &&
            context.config.configuration.incrementalCompilation &&
            nativeDebuginfoMinify
    ) {
        runPhase(
                DebugInfoGCCompressPhase,
                DebugInfoGCCompressInput(binaryFile = linkerOutputFile),
        )
    }
}

internal fun PhaseEngine<NativeGenerationState>.partiallyLowerModuleWithDependencies(
        module: IrModuleFragment,
        loweringList: LoweringList,
        performanceManager: PerformanceManager?,
) {
    val dependenciesToCompile = findDependenciesToCompile()
    // TODO: KonanLibraryResolver.TopologicalLibraryOrder actually returns libraries in the reverse topological order.
    // TODO: Does the order of files really matter with the new MM? (and with lazy top-levels initialization?)
    val allModulesToLower = listOf(module) + dependenciesToCompile.reversed()

    runLowerings(loweringList, allModulesToLower, performanceManager)
}

internal fun PhaseEngine<NativeGenerationState>.partiallyLowerModuleWithDependencies(
        module: IrModuleFragment,
        lowering: ModuleLowering,
        performanceManager: PerformanceManager?,
) {
    val dependenciesToCompile = findDependenciesToCompile()
    // TODO: KonanLibraryResolver.TopologicalLibraryOrder actually returns libraries in the reverse topological order.
    // TODO: Does the order of files really matter with the new MM? (and with lazy top-levels initialization?)
    val allModulesToLower = listOf(module) + dependenciesToCompile.reversed()

    runModuleWisePhase(lowering, allModulesToLower, performanceManager)
}

internal fun PhaseEngine<NativeGenerationState>.runBackendCodegen(module: IrModuleFragment, irBuiltIns: IrBuiltIns, cExportFiles: CExportFiles?) {
    runCodegen(module, irBuiltIns)
    val generatedBitcodeFiles = if (context.config.produceCInterface) {
        require(cExportFiles != null)
        val input = CExportGenerateApiInput(
                context.context.cAdapterExportedElements!!,
                headerFile = cExportFiles.header,
                defFile = cExportFiles.def,
                cppAdapterFile = cExportFiles.cppAdapter
        )
        runAndMeasurePhase(CExportGenerateApiPhase, input)
        runAndMeasurePhase(CExportCompileAdapterPhase, CExportCompileAdapterInput(cExportFiles.cppAdapter, cExportFiles.bitcodeAdapter))
        listOf(cExportFiles.bitcodeAdapter)
    } else {
        emptyList()
    }
    runAndMeasurePhase(CStubsPhase)
    // TODO: Consider extracting llvmModule and friends from nativeGenerationState and pass them explicitly.
    //  Motivation: possibility to run LTO on bitcode level after separate IR compilation.
    val llvmModule = context.llvm.module
    // TODO: Consider dropping these in favor of proper phases dumping and validation.
    if (context.config.needCompilerVerification || context.config.configuration.verifyBitcode) {
        runAndMeasurePhase(VerifyBitcodePhase, llvmModule)
    }
    if (context.shouldPrintBitCode()) {
        runAndMeasurePhase(PrintBitcodePhase, llvmModule)
    }
    runAndMeasurePhase(LinkBitcodeDependenciesPhase, generatedBitcodeFiles)
}

internal fun <Context, Input, Output, P> PhaseEngine<Context>.runAndMeasurePhase(phase: P, input: Input, disable: Boolean = false): Output
        where Context : LoggingContext, Context : PerformanceManagerContext, P : NamedCompilerPhase<Context, Input, Output> {
    val perfManager = context.performanceManager.takeUnless { disable }
    return perfManager.tryMeasureDynamicPhaseTime(phase.name, PhaseType.Backend) {
        runPhase(phase, input, disable)
    }
}

internal fun <Context, Output, P> PhaseEngine<Context>.runAndMeasurePhase(phase: P, disable: Boolean = false): Output
        where Context : LoggingContext, Context : PerformanceManagerContext, P : NamedCompilerPhase<Context, Unit, Output> {
    return runAndMeasurePhase(phase, Unit, disable)
}

/**
 * Compile lowered [module] to object file.
 * @return absolute path to object file.
 */
private fun PhaseEngine<NativeGenerationState>.runCodegen(module: IrModuleFragment, irBuiltIns: IrBuiltIns) {
    val optimize = context.shouldOptimize()
    // It's ok to run global optimizations on a cache as long as it doesn't have other dependencies (stdlib)
    val runGlobalOptimizations = optimize && !context.config.cachedLibraries.hasStaticCaches
    val enablePreCodegenInliner = context.config.preCodegenInlineThreshold != 0U && runGlobalOptimizations
    module.files.forEach {
        // Have to run after link dependencies phase, because fields from dependencies can be changed during lowerings.
        // Inline accessors only in optimized builds due to separate compilation and possibility to get broken debug information.
        runAndMeasurePhase(PropertyAccessorInlinePhase, it, disable = !optimize)
        runAndMeasurePhase(InlineClassPropertyAccessorsPhase, it, disable = !optimize)
    }
    val moduleDFG = runAndMeasurePhase(BuildDFGPhase, module, disable = !runGlobalOptimizations)
    runAndMeasurePhase(RemoveRedundantCallsToStaticInitializersPhase, RedundantCallsInput(moduleDFG, module), disable = !enablePreCodegenInliner)
    runAndMeasurePhase(PreCodegenInlinerPhase, PreCodegenInlinerInput(module, moduleDFG), disable = !enablePreCodegenInliner)
    runAndMeasurePhase(DevirtualizationAnalysisPhase, DevirtualizationAnalysisInput(module, moduleDFG), disable = !runGlobalOptimizations)
    // KT-72336: This is more optimal but contradicts with the pre-codegen inliner.
    runAndMeasurePhase(RemoveRedundantCallsToStaticInitializersPhase, RedundantCallsInput(moduleDFG, module), disable = enablePreCodegenInliner || !runGlobalOptimizations)
    runAndMeasurePhase(DevirtualizationPhase, DevirtualizationInput(module, moduleDFG), disable = !runGlobalOptimizations)
    module.files.forEach {
        runAndMeasurePhase(RedundantCoercionsCleaningPhase, it)
        // depends on redundantCoercionsCleaningPhase
        runAndMeasurePhase(UnboxInlinePhase, it, disable = !optimize)
    }
    runAndMeasurePhase(PreCodegenInlinerPhase, PreCodegenInlinerInput(module, moduleDFG), disable = !enablePreCodegenInliner)
    val dceResult = runAndMeasurePhase(DCEPhase, DCEInput(module, moduleDFG), disable = !runGlobalOptimizations)
    module.files.forEach {
        runAndMeasurePhase(CoroutinesVarSpillingPhase, it)
    }
    runAndMeasurePhase(CollectKlibSymbolsPhase, module, disable = !context.config.codesizeOpt)
    runAndMeasurePhase(CreateLLVMDeclarationsPhase, module)
    runAndMeasurePhase(GHAPhase, module, disable = !runGlobalOptimizations || context.config.produce.isCache)
    runAndMeasurePhase(RTTIPhase, RTTIInput(module, dceResult))
    // Precise stack maps require escape analysis to stay disabled. Otherwise use
    // the global-optimization gate, including its cache constraints.
    val lifetimes = runAndMeasurePhase(
            EscapeAnalysisPhase,
            EscapeAnalysisInput(module, moduleDFG),
            disable = context.config.enableStackmap || !runGlobalOptimizations
    )
    runAndMeasurePhase(CodegenPhase, CodegenInput(module, irBuiltIns, lifetimes))
}

private fun PhaseEngine<NativeGenerationState>.findDependenciesToCompile(): List<IrModuleFragment> {
    return context.config.librariesWithDependencies()
            .mapNotNull { context.context.irModules[it.path] }
            .filter { context.llvmModuleSpecification.containsModule(it) }
}

// Save all files for codegen in reverse topological order.
// This guarantees that libraries initializers are emitted in correct order.
private fun mergeDependencies(targetModule: IrModuleFragment, dependencies: List<IrModuleFragment>) {
    targetModule.files.addAll(0, dependencies.flatMap { it.files })
}
