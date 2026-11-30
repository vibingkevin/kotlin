/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey
import org.jetbrains.kotlin.konan.config.coverageEnabled
import org.jetbrains.kotlin.konan.config.librariesToCover
import java.io.File
import java.security.MessageDigest
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.konan.file.File as KonanFile

/** The original link's coverage scope, shared by all its cache subcompilations. */
internal class NativeCoverageCacheSettings(
        val coverSources: Boolean,
        sourceLibraries: Collection<String>,
        coveredLibraries: Collection<String>,
) {
    private val sourcePaths = if (coverSources) sourceLibraries.map(::normalizePath).toSortedSet() else sortedSetOf()
    private val libraryPaths = coveredLibraries.map(::normalizePath).toSortedSet()

    /** Only the selected libraries that can contribute code to this cache affect its variant.
     * Paths locate selections within this invocation; stable KLIB names identify the variant.
     * Existing cache content/dependency fingerprints continue to identify the actual KLIB bits.
     */
    fun fingerprintFor(library: KotlinLibrary, allLibraries: Map<String, KotlinLibrary>): String? {
        if (sourcePaths.isEmpty() && libraryPaths.isEmpty()) return null
        val dependencies = library.getAllTransitiveDependencies(allLibraries)
        return fingerprintFor(library.path.toString(), dependencies.map { it.path.toString() to it.uniqueName })
    }

    internal fun fingerprintFor(libraryPath: String, dependencies: Collection<Pair<String, String>>): String? {
        val ownCoverage = coversLibrary(libraryPath)
        val coveredDependencies = dependencies.filter { coversLibrary(it.first) }.map { it.second }.toSortedSet()
        if (!ownCoverage && coveredDependencies.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        // Bump whenever counter/region/mapping compatibility changes.
        val values = listOf("coverage-v2", ownCoverage.toString()) + coveredDependencies
        values.forEach { value ->
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update("${bytes.size}:".toByteArray(Charsets.UTF_8))
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    fun coversLibrary(path: String): Boolean {
        val normalized = normalizePath(path)
        return normalized in libraryPaths || (coverSources && normalized in sourcePaths)
    }

    fun configureCache(
            configuration: CompilerConfiguration,
            libraryPath: String,
            availableLibraryPaths: Collection<String> = listOf(libraryPath),
    ) {
        configuration.put(KEY, this)
        // A cache has no new source module. Keep explicitly covered dependencies
        // in its scope as well: their inline bodies execute in this cache's callers.
        // Cached dependency headers do not cause their ordinary bodies to be rebuilt.
        configuration.coverageEnabled = false
        configuration.librariesToCover = (listOf(libraryPath) + availableLibraryPaths).distinct().filter(::coversLibrary)
    }

    companion object {
        val KEY = CompilerConfigurationKey.create<NativeCoverageCacheSettings>("Native coverage cache scope")
        private fun normalizePath(path: String): String = File(path).canonicalPath
    }
}

/** Extend the existing sanitizer/GC/etc. flavor; preserve legacy paths for unaffected libraries. */
internal fun coverageCacheDirectory(base: KonanFile, fingerprint: String?): KonanFile =
        if (fingerprint == null) base else KonanFile(base.absolutePath + "-coverage-" + fingerprint)

