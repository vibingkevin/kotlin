/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.konan.llvm.computeSymbolName
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.util.fileOrNull
import java.util.zip.CRC32

/**
 * Stable hash for [llvm.instrprof.increment] and covmap function records (same value in both places).
 */
internal fun computeCoverageStructuralHash(function: IrFunction): Long {
    val crc = CRC32()
    val identity = try {
        function.computeSymbolName()
    } catch (_: IllegalArgumentException) {
        // Local functions do not have a standalone Native ABI symbol. Their source range
        // distinguishes same-named local functions and remains stable between mapping
        // generation and the corresponding instrumentation pass.
        buildString {
            append(function.fileOrNull?.fileEntry?.name.orEmpty())
            append('#').append(function.name.asString())
            append('@').append(function.startOffset).append(':').append(function.endOffset)
        }
    }
    crc.update(identity.encodeToByteArray())
    return crc.value
}

internal fun computeCoverageStructuralHash(function: IrFunction, regions: Collection<Region>, branches: Collection<Region>): Long {
    val crc = CRC32()
    crc.update(computeCoverageStructuralHash(function).toString().encodeToByteArray())
    for (region in regions + branches) {
        crc.update("${region.file.fileEntry.name}:${region.startOffset}:${region.endOffset}:${region.kind::class.simpleName};".encodeToByteArray())
    }
    crc.update("regions=${regions.size};branches=${branches.size}".encodeToByteArray())
    return crc.value
}
