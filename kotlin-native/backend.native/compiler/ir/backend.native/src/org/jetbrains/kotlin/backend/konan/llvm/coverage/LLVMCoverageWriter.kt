/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import kotlinx.cinterop.*
import llvm.*
import org.jetbrains.kotlin.backend.konan.NativeGenerationState
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.path
import org.jetbrains.kotlin.konan.file.File

private fun RegionKind.toLLVMCoverageRegionKind(): LLVMCoverageRegionKind = when (this) {
    RegionKind.Code -> LLVMCoverageRegionKind.CODE
    RegionKind.Gap -> LLVMCoverageRegionKind.GAP
    RegionKind.Skipped -> LLVMCoverageRegionKind.SKIPPED
    is RegionKind.Expansion -> LLVMCoverageRegionKind.EXPANSION
}

private fun LLVMCoverageRegion.populateFrom(region: Region, regionId: Int, filesIndex: Map<IrFile, Int>,
        start: Pair<Int, Int>, end: Pair<Int, Int>,
) = apply {

    fileId = filesIndex.getValue(region.file)
    lineStart = start.first
    columnStart = start.second
    lineEnd = end.first
    columnEnd = end.second
    counterId = regionId
    falseCounterId = 0
    kind = region.kind.toLLVMCoverageRegionKind()
    expandedFileId = if (region.kind is RegionKind.Expansion) filesIndex.getValue(region.kind.expandedFile) else 0
}

private fun LLVMCoverageRegion.populateBranchFrom(
        region: Region,
        counters: Pair<Int, Int>,
        filesIndex: Map<IrFile, Int>,
        start: Pair<Int, Int>, end: Pair<Int, Int>,
) = apply {
    fileId = filesIndex.getValue(region.file)
    lineStart = start.first
    columnStart = start.second
    lineEnd = end.first
    columnEnd = end.second
    counterId = counters.first
    falseCounterId = counters.second
    expandedFileId = 0
    kind = LLVMCoverageRegionKind.BRANCH
}

private sealed interface CoverageMappingItem {
    val region: Region
    val start: Pair<Int, Int>
    val end: Pair<Int, Int>

    data class Code(override val region: Region, val counterId: Int) : CoverageMappingItem {
        override val start = region.startLineAndColumn
        override val end = region.endLineAndColumn
    }
    data class Branch(override val region: Region, val counters: Pair<Int, Int>) : CoverageMappingItem {
        override val start = region.startLineAndColumn
        override val end = region.endLineAndColumn
    }
}

/**
 * Writes all of the coverage information to the [org.jetbrains.kotlin.backend.konan.NativeGenerationState.llvm.module].
 * See http://llvm.org/docs/CoverageMappingFormat.html for the format description.
 */
private fun buildFilesIndex(filesRegionsInfo: List<FileRegionInfo>): Map<IrFile, Int> {
    val referencedFiles = buildList {
        filesRegionsInfo.forEach { fileInfo ->
            add(fileInfo.file)
            fileInfo.functions.forEach { functionRegions ->
                functionRegions.regions.values.forEach { region ->
                    add(region.file)
                    (region.kind as? RegionKind.Expansion)?.let { add(it.expandedFile) }
                }
                functionRegions.branches.values.forEach { add(it.file) }
            }
        }
    }.distinct()
    // Coverage mapping version 6 reserves filename entry 0 for the compilation
    // directory. Source file IDs therefore start at 1.
    return referencedFiles.mapIndexed { index, file -> file to index + 1 }.toMap()
}

internal class LLVMCoverageWriter(
        private val generationState: NativeGenerationState,
        private val filesRegionsInfo: List<FileRegionInfo>
) {
    fun write() {
        if (filesRegionsInfo.isEmpty()) return

        val module = generationState.llvm.module
        val filesIndex = buildFilesIndex(filesRegionsInfo)
        val sourceLines = mutableMapOf<IrFile, Set<Int>?>()

        memScoped {
            val functionPairs = filesRegionsInfo.flatMap { it.functions }.map { functionRegions ->
                memScoped {
                    // CoverageMappingWriter expects region file IDs to be virtual IDs local to
                    // this function, and VirtualFileMapping to translate those IDs to the
                    // module's filename table. Regions and expansion targets must both appear
                    // in the mapping, in contiguous local-ID order.
                    val functionFiles = functionRegions.regions.values.flatMap { region ->
                        listOfNotNull(region.file, (region.kind as? RegionKind.Expansion)?.expandedFile)
                    } + functionRegions.branches.values.map { it.file }
                    val distinctFunctionFiles = functionFiles.distinct().sortedBy { filesIndex.getValue(it) }
                    val localFilesIndex = distinctFunctionFiles.mapIndexed { index, file -> file to index }.toMap()
                    val fileIds = distinctFunctionFiles.map { filesIndex.getValue(it) }.toIntArray()
                    // Cross-file inline expansions make the collector visit source files in call-site
                    // order, which can interleave their regions. CoverageMappingWriter requires the
                    // regions grouped by virtual file and ordered by source location.
                    val mappingItems = buildList {
                        functionRegions.regions.values.forEach { region ->
                            add(CoverageMappingItem.Code(region, functionRegions.regionEnumeration.getValue(region)))
                        }
                        for (entry in functionRegions.branches.entries) {
                            add(CoverageMappingItem.Branch(
                                    entry.value,
                                    functionRegions.branchCounterEnumeration.getValue(entry.key),
                            ))
                        }
                        coverageSkippedRegions(functionRegions.regions) { file ->
                            if (file !in sourceLines) sourceLines[file] = coverageSourceLines(file)
                            sourceLines[file]
                        }.forEach { region ->
                            add(CoverageMappingItem.Code(region, 0))
                        }
                    }.sortedWith(
                            compareBy<CoverageMappingItem> { localFilesIndex.getValue(it.region.file) }
                                    .thenBy { it.start.first }
                                    .thenBy { it.start.second }
                                    .thenByDescending { it.end.first }
                                    .thenByDescending { it.end.second }
                                    .thenBy { if (it is CoverageMappingItem.Branch) 1 else 0 }
                    )
                    val regions = mappingItems.map { item ->
                        when (item) {
                            is CoverageMappingItem.Code -> alloc<LLVMCoverageRegion>()
                                    .populateFrom(item.region, item.counterId, localFilesIndex, item.start, item.end).ptr
                            is CoverageMappingItem.Branch -> alloc<LLVMCoverageRegion>()
                                    .populateBranchFrom(item.region, item.counters, localFilesIndex, item.start, item.end).ptr
                        }
                    }
                    val functionCoverage = LLVMWriteCoverageRegionMapping(
                            fileIds.toCValues(), fileIds.size.signExtend(),
                            regions.toCValues(), regions.size.signExtend())

                    val functionName = generationState.coverage.profileNameGlobal(functionRegions)
                    val functionMappingRecord = LLVMAddFunctionMappingRecord(LLVMGetModuleContext(generationState.llvm.module),
                            functionName, functionRegions.structuralHash, functionCoverage)!!

                    functionMappingRecord to functionCoverage
                }
            }
            val functionMappingRecords = functionPairs.map { it.first }
            val functionCoverages = functionPairs.map { it.second }

            val fileEntries = filesIndex.entries.toList()
            val filenames = listOf(File(".").absolutePath) + fileEntries.map { entry -> File(entry.key.path).absolutePath }
            val fileIds = filenames.indices.toList()
            val retval = LLVMCoverageEmit(module, functionMappingRecords.toCValues(), functionMappingRecords.size.signExtend(),
                    filenames.toCStringArray(this), fileIds.toIntArray().toCValues(), fileIds.size.signExtend(),
                    functionCoverages.toCValues(), functionCoverages.size.signExtend())!!

            // TODO: Is there a better way to cleanup fields of T* type in `memScoped`?
            functionCoverages.forEach { coverage -> LLVMFunctionCoverageDispose(coverage) }

            retval
        }
        // LLVMCoverageEmit adds the mapping global to llvm.used alongside its covfun records.
    }
}
