/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.konan.llvm.computeSymbolName
import org.jetbrains.kotlin.backend.konan.llvm.lineAndColumn
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.name
import org.jetbrains.kotlin.ir.irAttribute
import org.jetbrains.kotlin.ir.util.ir2string

internal var IrFunction.coverageCoroutineEntry: IrFunction? by irAttribute(copyByDefault = false)
internal var IrFunction.coverageOwnsStateMachine: Boolean? by irAttribute(copyByDefault = false)

/**
 * The most important class in the coverage package.
 * It describes textual region of the code that is associated with IrElement.
 * Besides the obvious [file] and line/column borders, it has [RegionKind] which is described later.
 */
class Region(
        val startOffset: Int,
        val endOffset: Int,
        val file: IrFile,
        val kind: RegionKind
) {
    val startLineAndColumn: Pair<Int, Int>
        get() = file.fileEntry.lineAndColumn(startOffset)

    val endLineAndColumn: Pair<Int, Int>
        get() = file.fileEntry.lineAndColumn(endOffset)

    companion object {
        fun fromIr(irElement: IrElement, irFile: IrFile, kind: RegionKind = RegionKind.Code) =
                fromOffset(irElement.startOffset, irElement.endOffset, irFile, kind)

        fun fromOffset(startOffset: Int, endOffset: Int, irFile: IrFile, kind: RegionKind = RegionKind.Code) =
                // LLVM coverage mapping requires each source range to be ordered. Some lowered IR
                // nodes can retain offsets in reverse order (for example, synthesized branch
                // ranges), which would make the whole mapping unreadable to llvm-cov.
                if (startOffset == UNDEFINED_OFFSET || endOffset == UNDEFINED_OFFSET || startOffset >= endOffset) null
                else Region(startOffset, endOffset, irFile, kind)
    }

    override fun toString(): String {
        val expansion = (kind as? RegionKind.Expansion)?.let { " expand to " + it.expandedFile.name } ?: ""
        return "${file.name}$expansion: ${kind::class.simpleName} $startLineAndColumn -> $endLineAndColumn"
    }
}

/**
 * Describes what is the given code region.
 * Based on llvm::coverage::CounterMappingRegion.
 * [RegionKind.Code] is the default; [RegionKind.Expansion] marks cross-file inline call sites.
 */
sealed class RegionKind {
    /**
     * Regular peace of code.
     */
    object Code : RegionKind()
    /**
     * Empty line.
     */
    object Gap : RegionKind()
    object Skipped : RegionKind()
    /**
     * Region of code that is an expansion of another source file.
     * Used for inline function.
     */
    class Expansion(val expandedFile: IrFile) : RegionKind()
}

/**
 * "Regional" description of the [function].
 */
class FunctionRegions(
        val function: IrFunction,
        val regions: Map<IrElement, Region>,
        /** Branch source ranges keyed by the IR node whose control-flow edges are instrumented. */
        val branches: Map<IrElement, Region> = emptyMap(),
        /** Physical codegen owner; an inline instance has its own logical profile record. */
        val instrumentationFunction: IrFunction = function,
        val profileName: String? = null,
) {
    // Enumeration is required for serialization and instrumentation calls.
    val regionEnumeration = regions.values.mapIndexed { index, region -> region to index }.toMap()
    val branchCounterEnumeration = branches.keys.mapIndexed { index, element ->
        element to (regions.size + index * 2 to regions.size + index * 2 + 1)
    }.toMap()
    val counterCount: Int = regions.size + branches.size * 2
    val structuralHash: Long = computeCoverageStructuralHash(function, regions.values, branches.values)

    override fun toString(): String = buildString {
        appendLine("${function.computeSymbolName()} regions:")
        regions.forEach { entry -> appendLine("${ir2string(entry.key)} -> (${entry.value})") }
    }
}

/**
 * Since file is the biggest unit in terms of the code coverage
 * we aggregate [FunctionRegions] per [file].
 */
class FileRegionInfo(
        val file: IrFile,
        val functions: List<FunctionRegions>
)
