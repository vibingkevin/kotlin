/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.cityHash128
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.uniqueName
import java.nio.ByteBuffer
import java.nio.file.Path
import java.nio.file.Files
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

/** Whole-library export summaries only gate invalidation of consumers, never reuse of the provider binary. */
internal object CacheLibraryContracts {
    private const val PREFIX = "library-contract-v1:"

    fun isValid(summary: String?): Boolean = summary != null && summary.startsWith(PREFIX) &&
            summary.length == PREFIX.length + 64 && summary.substring(PREFIX.length).all { it in '0'..'9' || it in 'a'..'f' }

    fun readMetadata(path: Path): String? = try {
        Properties().apply { Files.newBufferedReader(path).use { load(it) } }
                .getProperty("exportsFingerprint")?.takeIf(::isValid)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun append(digest: MessageDigest, bytes: ByteArray) {
        digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }

    fun exports(library: KotlinLibrary, contracts: CacheSymbolDependencies.Contracts): String {
        val digest = MessageDigest.getInstance("SHA-256")
        append(digest, library.uniqueName.toByteArray(Charsets.UTF_8))
        val files = library.getFilesWithFqNames().map { CacheSupport.cacheFileId(it.fqName, it.filePath) }.sorted()
        for (file in files) {
            append(digest, file.toByteArray(Charsets.UTF_8))
            append(digest, contracts.fingerprint(library, file).toByteArray(Charsets.UTF_8))
        }
        // Only serialized IR has been described above. Preserve manifest, metadata, native objects,
        // resources and any unknown payload; never silently omit an unfamiliar KLIB section.
        fun include(name: String) = !name.startsWith("default/ir/")
        val path = library.path.toFile().toPath()
        if (Files.isDirectory(path)) {
            Files.walk(path).use { paths ->
                paths.filter { Files.isRegularFile(it) }.sorted().forEach { entry ->
                    val name = path.relativize(entry).toString().replace('\\', '/')
                    if (include(name)) {
                        append(digest, name.toByteArray(Charsets.UTF_8))
                        append(digest, Files.readAllBytes(entry))
                    }
                }
            }
        } else {
            ZipFile(path.toFile()).use { archive ->
                for (entry in archive.entries().asSequence().filter { !it.isDirectory && include(it.name) }.sortedBy { it.name }) {
                    append(digest, entry.name.toByteArray(Charsets.UTF_8))
                    archive.getInputStream(entry).use { append(digest, it.readBytes()) }
                }
            }
        }
        return PREFIX + digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun dependenciesFingerprint(
            dependencies: List<KotlinLibrary>,
            summary: (KotlinLibrary) -> String?,
            contentFingerprint: (KotlinLibrary) -> FingerprintHash,
    ): FingerprintHash {
        val digest = MessageDigest.getInstance("SHA-256")
        for (dependency in dependencies.sortedBy { it.uniqueName }) {
            append(digest, dependency.uniqueName.toByteArray(Charsets.UTF_8))
            val exports = summary(dependency)
            val value = if (isValid(exports)) exports!! else "content:" + contentFingerprint(dependency)
            append(digest, value.toByteArray(Charsets.UTF_8))
        }
        return FingerprintHash(cityHash128(digest.digest()))
    }

    fun contentDependenciesFingerprint(
            library: KotlinLibrary,
            allLibraries: Map<String, KotlinLibrary>,
            isDistributionLibrary: (KotlinLibrary) -> Boolean,
            hashes: MutableMap<String, FingerprintHash>,
    ): FingerprintHash = CachedLibraries.computeDependenciesFingerprint(
            (listOf(library) + library.getAllTransitiveDependencies(allLibraries)).filterNot(isDistributionLibrary), hashes)
}
