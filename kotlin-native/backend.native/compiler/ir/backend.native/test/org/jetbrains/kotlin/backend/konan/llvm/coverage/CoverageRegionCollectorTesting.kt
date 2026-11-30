/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.konan.lower.originalConstructor
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction

/**
 * Test-only helpers for [CoverageRegionCollector]. Same module tests can call these directly (`internal` visibility).
 */
internal object CoverageRegionCollectorTesting {
    fun collectRegions(
        module: IrModuleFragment,
        fileFilter: (IrFile) -> Boolean = { true },
    ): List<FileRegionInfo> = CoverageRegionCollector(fileFilter).collectFunctionRegions(module)

    fun totalRegionCount(filesRegionsInfo: List<FileRegionInfo>): Int =
            filesRegionsInfo.sumOf { fileInfo -> fileInfo.functions.sumOf { it.regions.size } }

    /** Line numbers (1-based) touched by at least one collected region in [file]. */
    fun coveredSourceLines(file: IrFile, filesRegionsInfo: List<FileRegionInfo>): Set<Int> {
        val fileInfo = filesRegionsInfo.singleOrNull { it.file == file } ?: return emptySet()
        return fileInfo.functions.flatMap { it.regions.values }.flatMap { region ->
            val startLine = region.startLineAndColumn.first
            val endLine = region.endLineAndColumn.first
            startLine..endLine
        }.toSet()
    }

    fun findFunctionRegions(filesRegionsInfo: List<FileRegionInfo>, name: String): FunctionRegions? =
            filesRegionsInfo.flatMap { it.functions }.firstOrNull { fn ->
                (fn.function as? IrSimpleFunction)?.name?.asString() == name
            }

    /** [ConstructorsLowering] profile target for [className]'s constructor (lowered [IrSimpleFunction]). */
    fun findLoweredConstructorRegions(filesRegionsInfo: List<FileRegionInfo>, className: String): FunctionRegions? =
            filesRegionsInfo.flatMap { it.functions }.firstOrNull { fn ->
                val simple = fn.function as? IrSimpleFunction ?: return@firstOrNull false
                simple.originalConstructor != null &&
                        (simple.parent as? IrClass)?.name?.asString() == className
            }

    /** 1-based source line numbers covered by regions in [functionName]. */
    fun coveredLinesForFunction(filesRegionsInfo: List<FileRegionInfo>, functionName: String): Set<Int> {
        val functionRegions = findFunctionRegions(filesRegionsInfo, functionName) ?: return emptySet()
        return functionRegions.regions.values.flatMap { region ->
            val startLine = region.startLineAndColumn.first
            val endLine = region.endLineAndColumn.first
            startLine..endLine
        }.toSet()
    }

    fun hasExpansionToFile(filesRegionsInfo: List<FileRegionInfo>, functionName: String, expandedFileName: String): Boolean {
        val functionRegions = findFunctionRegions(filesRegionsInfo, functionName) ?: return false
        return functionRegions.regions.values.any { region ->
            (region.kind as? RegionKind.Expansion)?.expandedFile?.fileEntry?.name == expandedFileName
        }
    }

    fun coveredLinesInFile(filesRegionsInfo: List<FileRegionInfo>, fileName: String): Set<Int> =
            filesRegionsInfo
                    .flatMap { fileInfo -> fileInfo.functions.flatMap { it.regions.values } }
                    .filter { region -> region.file.fileEntry.name == fileName }
                    .flatMap { region ->
                        val startLine = region.startLineAndColumn.first
                        val endLine = region.endLineAndColumn.first
                        startLine..endLine
                    }
                    .toSet()
}
