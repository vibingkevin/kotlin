/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.Hash128Bits
import org.jetbrains.kotlin.backend.common.serialization.cityHash128WithSeed
import org.jetbrains.kotlin.backend.konan.CachedLibraries
import org.jetbrains.kotlin.util.capitalizeDecapitalize.toLowerCaseAsciiOnly
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Resolves the current fingerprint of a bitcode dependency edge.
 * [fileId] is null for a WholeModule dependency.
 */
internal fun interface IcRemoteFingerprintResolver {
    fun resolve(libraryUniqueName: String, fileId: String?): String?
}

/**
 * Hash of a unit's non-weak bitcode dependency fingerprints (current world).
 *
 * Stored inside the packed unit as [FILE_NAME] at push time; after download the pull side
 * recomputes it from [CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME] + [IcRemoteFingerprintResolver]
 * and rejects the unit when they differ (A unchanged, B moved).
 */
internal object IcRemoteDepsHash {
    const val FILE_NAME = "ic_remote_deps_hash"

    private const val DEPENDENCIES_DELIMITER = '|'
    private const val DEPENDENCY_KIND_DELIMITER = '@'
    private const val DEPENDENCY_WEAK = "weak"
    private val UTF8 = StandardCharsets.UTF_8

    private fun binaryDir(unitDir: File): File =
            File(unitDir, CachedLibraries.PER_FILE_CACHE_BINARY_LEVEL_DIR_NAME)

    fun depsHashFile(unitDir: File): File = binaryDir(unitDir).resolve(FILE_NAME)

    fun readBitcodeDepsLines(unitDir: File): List<String>? {
        val depsFile = binaryDir(unitDir).resolve(CachedLibraries.BITCODE_DEPENDENCIES_FILE_NAME)
        if (!depsFile.isFile) return null
        return depsFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun writeIntoUnit(unitDir: File, depsHash: String) {
        val file = depsHashFile(unitDir)
        file.parentFile?.mkdirs()
        file.writeText(depsHash)
    }

    fun readFromUnit(unitDir: File): String? {
        val file = depsHashFile(unitDir)
        if (!file.isFile) return null
        return file.readText().trim().takeIf { it.isNotEmpty() }
    }

    /** Compute depsHash from [unitDir]'s bitcode_deps and write [FILE_NAME]. */
    fun recordIntoUnit(unitDir: File, fingerprints: IcRemoteFingerprintResolver): Boolean {
        val depsLines = readBitcodeDepsLines(unitDir) ?: return false
        val depsHash = compute(depsLines, fingerprints) ?: return false
        writeIntoUnit(unitDir, depsHash)
        return true
    }

    /**
     * @return true when the unit’s recorded depsHash matches the current world.
     * Missing bitcode_deps / recorded hash, or unresolved fingerprints → false (reject).
     */
    fun matchesCurrentWorld(unitDir: File, fingerprints: IcRemoteFingerprintResolver): Boolean {
        val recorded = readFromUnit(unitDir) ?: return false
        val depsLines = readBitcodeDepsLines(unitDir) ?: return false
        val current = compute(depsLines, fingerprints) ?: return false
        return recorded == current
    }

    fun compute(depsLines: List<String>, fingerprints: IcRemoteFingerprintResolver): String? {
        val tokens = ArrayList<String>(depsLines.size)
        for (line in depsLines) {
            val delimiterIndex = line.lastIndexOf(DEPENDENCIES_DELIMITER)
            if (delimiterIndex < 0) return null
            val libName = line.substring(0, delimiterIndex)
            val rest = line.substring(delimiterIndex + 1)
            if (rest.isEmpty()) {
                val fp = fingerprints.resolve(libName, null) ?: return null
                tokens += "$libName|$fp"
                continue
            }
            val kindDelimiterIndex = rest.lastIndexOf(DEPENDENCY_KIND_DELIMITER)
            val fileId: String
            if (kindDelimiterIndex < 0) {
                fileId = rest
            } else {
                val kind = rest.substring(kindDelimiterIndex + 1).toLowerCaseAsciiOnly()
                if (kind == DEPENDENCY_WEAK) continue
                fileId = rest.substring(0, kindDelimiterIndex)
            }
            val fp = fingerprints.resolve(libName, fileId) ?: return null
            tokens += "$libName|$fileId|$fp"
        }
        tokens.sort()
        var hash = Hash128Bits(tokens.size.toULong())
        if (tokens.isEmpty()) {
            hash = cityHash128WithSeed(hash, "empty-deps".toByteArray(UTF8))
        } else {
            for (token in tokens) {
                hash = cityHash128WithSeed(hash, token.toByteArray(UTF8))
            }
        }
        return FingerprintHash(hash).toString()
    }
}
