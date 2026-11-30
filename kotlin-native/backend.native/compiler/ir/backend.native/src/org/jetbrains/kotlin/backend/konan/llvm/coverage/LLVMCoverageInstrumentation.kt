/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import llvm.*
import org.jetbrains.kotlin.backend.konan.NativeGenerationState
import org.jetbrains.kotlin.backend.konan.llvm.*
import org.jetbrains.kotlin.ir.IrElement

/**
 * Places calls to `llvm.instrprof.increment` in the beginning of the each
 * region in [functionRegions].
 */
internal class LLVMCoverageInstrumentation(
        override val generationState: NativeGenerationState,
        private val functionRegions: FunctionRegions,
        private val callSitePlacer: (function: LlvmCallable, args: List<LLVMValueRef>) -> Unit,
        relatedRegions: List<FunctionRegions> = emptyList(),
) : ContextUtils {

    private val functionNameGlobal = LLVMConstBitCast(generationState.coverage.profileNameGlobal(functionRegions), llvm.pointerType)!!
    private val related = relatedRegions.map {
        LLVMCoverageInstrumentation(generationState, it, callSitePlacer)
    }
    private val relatedElements = buildCoverageAssociationIndex(related) { it.functionRegions.regions.keys }
    private val relatedBranches = buildCoverageAssociationIndex(related) { it.functionRegions.branches.keys }

    private val functionHash = llvm.int64(functionRegions.structuralHash)

    private val instrProfIncrement by lazy {
        val incrementFun = LLVMInstrProfIncrement(llvm.module)!!
        LlvmCallable(
                getGlobalFunctionType(incrementFun),
                false,
                incrementFun,
                LlvmFunctionAttributeProvider.copyFromExternal(incrementFun)
        )
    }

    // TODO: It's a great place for some debug output.
    fun instrumentIrElement(element: IrElement) {
        functionRegions.regions[element]?.let {
            placeRegionIncrement(it)
        }
        relatedElements[element]?.forEach { it.instrumentIrElement(element) }
    }

    fun instrumentBranch(element: IrElement, trueOutcome: Boolean) {
        functionRegions.branchCounterEnumeration[element]?.let { counters ->
            placeCounterIncrement(if (trueOutcome) counters.first else counters.second)
        }
        relatedBranches[element]?.forEach { it.instrumentBranch(element, trueOutcome) }
    }

    fun hasBranchCoverage(element: IrElement): Boolean = element in functionRegions.branchCounterEnumeration || element in relatedBranches

    /**
     * See https://llvm.org/docs/LangRef.html#llvm-instrprof-increment-intrinsic
     */
    private fun placeRegionIncrement(region: Region) {
        placeCounterIncrement(functionRegions.regionEnumeration.getValue(region))
    }

    private fun placeCounterIncrement(counterId: Int) {
        val numberOfRegions = llvm.int32(functionRegions.counterCount)
        val regionNumber = llvm.int32(counterId)
        val args = listOf(functionNameGlobal, functionHash, numberOfRegions, regionNumber)
        callSitePlacer(instrProfIncrement, args)
    }

}

/** Preserve expansion order and multiple profiles for the same IR element without temporary pairs. */
internal fun <K, V> buildCoverageAssociationIndex(values: List<V>, keys: (V) -> Collection<K>): Map<K, List<V>> {
    if (values.isEmpty()) return emptyMap()
    val result = mutableMapOf<K, MutableList<V>>()
    for (value in values) {
        for (key in keys(value)) result.getOrPut(key) { mutableListOf() }.add(value)
    }
    return result
}
