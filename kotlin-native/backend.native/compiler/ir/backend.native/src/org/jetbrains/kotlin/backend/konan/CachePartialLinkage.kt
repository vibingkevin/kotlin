/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageSupportForLinker
import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageSupportForLowerings
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

/** PL can erase file dependencies, so a PL cache uses conservative library invalidation. */
internal class CachePartialLinkage(
    private val linker: PartialLinkageSupportForLinker,
    private val lowerings: PartialLinkageSupportForLowerings,
) {
    val linkerDetected: Boolean get() = linker.hasPatchedIr
    val loweringDetected: Boolean get() = lowerings.hasPatchedIr
    val detected: Boolean get() = linkerDetected || loweringDetected

    companion object {
        const val MARKER_FILE = "partial_linkage"

        /** Only after a successful full rebuild: obsolete files must not retain old metadata or PL markers. */
        @OptIn(ExperimentalPathApi::class)
        fun pruneRemovedFiles(cacheDirectory: Path, currentFileIds: Set<String>) {
            if (!Files.isDirectory(cacheDirectory)) return
            Files.list(cacheDirectory).use { files ->
                files.filter { Files.isDirectory(it) && it.fileName.toString() !in currentFileIds }
                        .forEach { it.deleteRecursively() }
            }
        }

        fun hasMarker(cacheDirectory: Path): Boolean {
            if (Files.exists(cacheDirectory.resolve("bin").resolve(MARKER_FILE))) return true
            if (!Files.isDirectory(cacheDirectory)) return false
            return Files.list(cacheDirectory).use { files ->
                files.anyMatch { Files.exists(it.resolve("bin").resolve(MARKER_FILE)) }
            }
        }
    }
}
