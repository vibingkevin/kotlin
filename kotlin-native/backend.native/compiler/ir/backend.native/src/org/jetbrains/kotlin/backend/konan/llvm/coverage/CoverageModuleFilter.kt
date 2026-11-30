/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.konan.Context
import org.jetbrains.kotlin.ir.ObsoleteDescriptorBasedAPI
import org.jetbrains.kotlin.ir.declarations.moduleDescriptor
import org.jetbrains.kotlin.ir.declarations.IrFile

import org.jetbrains.kotlin.descriptors.ModuleDescriptor
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import java.nio.file.Path

internal object CoverageModuleFilter {

    fun coveredModuleDescriptors(
        shouldCoverSources: Boolean,
        sourcesModules: Set<ModuleDescriptor>,
        librariesToCover: Set<Path>,
        irModulesByPath: Map<Path, IrModuleFragment>,
    ): Set<ModuleDescriptor> {
        val fromSources = if (shouldCoverSources) sourcesModules else emptySet()
        val fromLibraries = irModulesByPath
                .filterKeys { it in librariesToCover }
                .values
                .map { it.descriptor }
                .toSet()
        return fromSources + fromLibraries
    }

    fun fileShouldBeCovered(fileModule: ModuleDescriptor, coveredModules: Set<ModuleDescriptor>): Boolean =
            fileModule in coveredModules
}

@OptIn(ObsoleteDescriptorBasedAPI::class)
internal fun coverageFiles(context: Context, module: IrModuleFragment): Set<IrFile> {
    if (!context.config.isCoverageEnabled) return emptySet()
    val covered = CoverageModuleFilter.coveredModuleDescriptors(context.config.shouldCoverSources,
            context.sourcesModules, context.config.coveredLibraries.map { it.path }.toSet(), context.irLinker.modules)
    return module.files.filter { it.moduleDescriptor in covered }.toSet()
}
