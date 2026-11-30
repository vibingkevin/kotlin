/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import llvm.*
import org.jetbrains.kotlin.backend.konan.*
import org.jetbrains.kotlin.backend.konan.llvm.LlvmCallable
import org.jetbrains.kotlin.backend.konan.reportCompilationError
import org.jetbrains.kotlin.descriptors.ModuleDescriptor
import org.jetbrains.kotlin.ir.ObsoleteDescriptorBasedAPI
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.backend.konan.llvm.computeSymbolName
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.moduleDescriptor
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.supportsCodeCoverage

/**
 * "Umbrella" class of all the of the code coverage related logic.
 */
internal class CoverageManager(val generationState: NativeGenerationState) {
    private val context = generationState.context
    private val config = generationState.config

    private val shouldCoverSources: Boolean =
            config.shouldCoverSources

    private val librariesToCover: Set<java.nio.file.Path> =
            config.coveredLibraries.map { it.path }.toSet()

    private val defaultOutputFilePath: String by lazy {
        defaultCoverageProfilePath(generationState.outputFile,
                config.target.family == Family.OHOS, config.produce == CompilerOutputKind.DYNAMIC)
    }

    internal val profileOutputPath: String =
            if (config.produce.isCache) "" else config.configuration.get(NativeConfigurationKeys.PROFRAW_PATH)
                    ?.let { File(it).absolutePath }
                    ?: defaultOutputFilePath

    val enabled: Boolean =
            shouldCoverSources || librariesToCover.isNotEmpty()

    init {
        if (enabled && !checkRestrictions()) {
            generationState.reportCompilationError("Coverage is not supported for ${config.target}.")
        }
    }

    private fun checkRestrictions(): Boolean  {
        val isKindAllowed = config.produce.involvesBitcodeGeneration
        val target = config.target
        val isTargetAllowed = target.supportsCodeCoverage()
        return isKindAllowed && isTargetAllowed
    }

    private val filesRegionsInfo = mutableListOf<FileRegionInfo>()
    private val profileNames = mutableMapOf<FunctionRegions, LLVMValueRef>()
    private val regionsByFunction = mutableMapOf<IrFunction, MutableList<FunctionRegions>>()

    private fun getFunctionRegions(irFunction: IrFunction) =
            regionsByFunction[irFunction].orEmpty()

    internal fun profileNameGlobal(regions: FunctionRegions): LLVMValueRef = profileNames.getOrPut(regions) {
        val name = regions.profileName ?: (regions.function as IrSimpleFunction).let { function ->
            if (function == regions.instrumentationFunction) {
                generationState.llvmDeclarations.forFunction(function).name!!
            } else {
                // The original suspend declaration may have no physical symbol.
                function.computeSymbolName(context, forImplementation = true)
            }
        }
        // Keep zero-count records even if LLVM folds away every execution path to
        // an inline instance. The private anchor is never called and has no covfun record.
        LLVMCreateCoverageProfileAnchor(generationState.llvm.module, name, regions.structuralHash, regions.counterCount)!!
    }

    private val coveredModules: Set<ModuleDescriptor> by lazy {
        CoverageModuleFilter.coveredModuleDescriptors(
                shouldCoverSources = shouldCoverSources,
                sourcesModules = context.sourcesModules,
                librariesToCover = librariesToCover,
                // The dependency-only map omits the library currently being cached.
                // Cache compilations select that library through -Xlibrary-to-cover.
                irModulesByPath = context.irLinker.modules,
        )
    }

    @OptIn(ObsoleteDescriptorBasedAPI::class)
    private fun fileCoverageFilter(file: IrFile) =
            CoverageModuleFilter.fileShouldBeCovered(file.moduleDescriptor, coveredModules)

    /**
     * Walk [irModuleFragment] subtree and collect [FileRegionInfo] for files that are part of [coveredModules].
     */
    fun collectRegions(irModuleFragment: IrModuleFragment) {
        if (enabled) {
            val linkedFiles = context.irModules.values.flatMap { it.files }
            val regions = CoverageRegionCollector(this::fileCoverageFilter)
                    .collectFunctionRegions(irModuleFragment, linkedFiles)
            filesRegionsInfo += regions
            regions.forEach { file ->
                file.functions.forEach { function ->
                    regionsByFunction.getOrPut(function.instrumentationFunction) { mutableListOf() }.add(function)
                }
            }
            // Inline definitions may have no physical function body at all. Retain
            // their zero-count definition records before processing any call sites.
            regions.flatMap { it.functions }.filter { it.profileName != null }.forEach { profileNameGlobal(it) }
        }
    }

    /**
     * @return [LLVMCoverageInstrumentation] instance if [irFunction] should be covered.
     */
    fun tryGetInstrumentation(irFunction: IrFunction?, callSitePlacer: (function: LlvmCallable, args: List<LLVMValueRef>) -> Unit) =
            if (enabled && irFunction != null) {
                getFunctionRegions(irFunction).takeIf { it.isNotEmpty() }?.let { regions ->
                    LLVMCoverageInstrumentation(generationState, regions.first(), callSitePlacer, regions.drop(1))
                }
            } else {
                null
            }

    /**
     * Add __llvm_coverage_mapping to the LLVM module.
     */
    fun writeRegionInfo() {
        if (enabled) {
            val filesWithInstrumentation = filesRegionsInfo.mapNotNull { fileInfo ->
                // Names/counters survive optimization through the retained private anchors.
                val instrumentedRegions = fileInfo.functions.filter { functionRegions ->
                    // Every instantiated profile has a retained zero-count anchor,
                    // including functions never reached at runtime.
                    functionRegions in profileNames
                }
                if (instrumentedRegions.isEmpty()) null else FileRegionInfo(fileInfo.file, instrumentedRegions)
            }
            LLVMCoverageWriter(generationState, filesWithInstrumentation).write()
        }
    }


}

// Executables retain the initial link-output path. A relocated executable should set
// LLVM_PROFILE_FILE on the device; shared libraries instead start with the OHOS sandbox convention.
internal fun defaultCoverageProfilePath(outputFile: String, isOhos: Boolean, isShared: Boolean): String =
        if (isOhos && isShared) "/data/storage/el2/base/haps/entry/files/coverage/coverage.profraw"
        else "$outputFile.profraw"

internal fun runCoveragePass(generationState: NativeGenerationState) {
    if (!generationState.coverage.enabled) return
    // This phase runs after LLVM/LTO optimization. Emit mapping records only for
    // functions that survived optimization and therefore have profile names.
    generationState.coverage.writeRegionInfo()
    LLVMApplyInstrProfForModule(generationState.llvm.module, generationState.coverage.profileOutputPath)
}
