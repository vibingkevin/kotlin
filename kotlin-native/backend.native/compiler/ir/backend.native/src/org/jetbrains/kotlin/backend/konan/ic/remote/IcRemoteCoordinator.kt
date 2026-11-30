/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.SerializedKlibFingerprint
import org.jetbrains.kotlin.backend.konan.CachedLibraries
import org.jetbrains.kotlin.backend.konan.NativeSecondStageCompilationConfig
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.cli.reportLog
import org.jetbrains.kotlin.konan.file.File as KonanFile
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.uniqueName
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

internal class IcRemoteCoordinator(
    private val settings: IcRemoteSettings,
    private val http: IcRemoteHttp,
    private val config: NativeSecondStageCompilationConfig,
) {
    companion object {
        fun create(config: NativeSecondStageCompilationConfig): IcRemoteCoordinator? {
            return try {
                // Settings come from KGP-validated -Xic-remote-*; missing URL → null, no warning.
                val settings = IcRemoteSettings.load(config) ?: return null
                IcRemoteCoordinator(settings, IcRemoteHttp(settings, config.configuration), config)
            } catch (e: Exception) {
                config.configuration.reportLog("Native IC remote: disabled (${e.message})")
                null
            }
        }
    }

    val isPull: Boolean get() = settings.isPull
    val isPush: Boolean get() = settings.isPush

    /**
     * Download content-addressed per-file units, then reject any whose packed depsHash
     * does not match the current world ([fingerprints]).
     *
     * @return fileIds that were successfully materialized locally
     */
    fun tryPullPerFileUnits(
        libraryCacheDirName: String,
        units: List<Pair<String, FingerprintHash>>,
        perFileCacheDir: File,
        fingerprints: IcRemoteFingerprintResolver,
    ): Set<String> {
        if (units.isEmpty()) return emptySet()

        val pulled = ConcurrentMutableSet()
        val miss = AtomicInteger()
        val rejectDeps = AtomicInteger()
        val rejectOther = AtomicInteger()
        fun discard(targetDir: File, counter: AtomicInteger) {
            targetDir.deleteRecursively()
            counter.incrementAndGet()
        }

        http.mapConcurrent(units) { (first, second) ->
            val fileId = first
            val fingerprint = second
            val objectPath = IcRemotePaths.perFileObjectPath(
                    settings, libraryCacheDirName, fileId, fingerprint.toString(),
            )
            val targetDir = File(perFileCacheDir, fileId)
            val temp = File.createTempFile("ic-per-file-", ".tgz")
            try {
                if (!http.download(objectPath, temp)) {
                    miss.incrementAndGet()
                    return@mapConcurrent
                }
                if (targetDir.exists()) targetDir.deleteRecursively()
                targetDir.mkdirs()
                try {
                    IcRemoteTar.extract(temp, targetDir)
                    val metadataFile = File(targetDir, CachedLibraries.METADATA_FILE_NAME)
                    if (!metadataFile.isFile) {
                        discard(targetDir, rejectOther)
                        return@mapConcurrent
                    }
                    val metadata = metadataFile.bufferedReader().use { CacheMetadataSerializer.deserialize(it) }
                    if (metadata.hash != fingerprint) {
                        discard(targetDir, rejectOther)
                        return@mapConcurrent
                    }
                    if (!IcRemoteDepsHash.matchesCurrentWorld(targetDir, fingerprints)) {
                        discard(targetDir, rejectDeps)
                        return@mapConcurrent
                    }
                    pulled.add(fileId)
                } catch (_: Exception) {
                    discard(targetDir, rejectOther)
                }
            } finally {
                temp.delete()
            }
        }
        val result = pulled.toSet()
        val hit = result.size
        config.configuration.reportLog(
                "Native IC remote: per-file pull for $libraryCacheDirName: " +
                        "hit=$hit miss=${miss.get()} reject(deps-stale)=${rejectDeps.get()} reject(other)=${rejectOther.get()} " +
                        "(attempted=${units.size})"
        )
        return result
    }

    /**
     * @param libraryCache local auto-cache root `{base}/{uniqueName}/{depHash}/{uniqueName}-cache`
     */
    fun tryPullPerKlib(
        library: KotlinLibrary,
        libraryCache: KonanFile,
    ): Boolean {
        if (libraryCache.exists && File(libraryCache.absolutePath).walkTopDown().any { it.isFile }) return true
        val uniqueName = library.uniqueName
        val depHash = libraryCache.parentFile.name
        val objectPath = IcRemotePaths.perKlibObjectPath(settings, uniqueName, depHash)
        val temp = File.createTempFile("ic-per-klib-", ".tgz")
        return try {
            if (!http.download(objectPath, temp)) return false
            val target = File(libraryCache.absolutePath)
            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            IcRemoteTar.extract(temp, target)
            val ok = target.walkTopDown().any { it.isFile }
            if (!ok) target.deleteRecursively()
            if (ok) {
                config.configuration.reportLog(
                    "Native IC remote: pulled per-klib cache for $uniqueName"
                )
            }
            ok
        } catch (e: Exception) {
            config.configuration.reportLog(
                    "Native IC remote: per-klib pull failed for $uniqueName: ${e.message}"
            )
            File(libraryCache.absolutePath).deleteRecursively()
            false
        } finally {
            temp.delete()
        }
    }

    /**
     * Pull monolithic cache into IC directory: `{icRoot}/{uniqueName}-cache/`.
     * Remote object is keyed by klib content fingerprint to avoid serving stale cinterop caches.
     */
    fun tryPullIcMonolithic(library: KotlinLibrary, icRoot: KonanFile): Boolean {
        val uniqueName = library.uniqueName
        val libraryCache = icRoot.child(CachedLibraries.getCachedLibraryName(library))
        val expectedHash = SerializedKlibFingerprint(library.path.toFile()).klibFingerprint
        if (libraryCache.exists && File(libraryCache.absolutePath).walkTopDown().any { it.isFile }) {
            val metadataFile = File(libraryCache.absolutePath, CachedLibraries.METADATA_FILE_NAME)
            if (metadataFile.isFile) {
                val metadata = metadataFile.bufferedReader().use { CacheMetadataSerializer.deserialize(it) }
                if (metadata.hash == expectedHash) return true
            }
            File(libraryCache.absolutePath).deleteRecursively()
        }
        val temp = File.createTempFile("ic-mono-", ".tgz")
        return try {
            val objectPath = IcRemotePaths.icMonolithicObjectPath(settings, uniqueName, expectedHash.toString())
            if (!http.download(objectPath, temp)) return false
            val target = File(libraryCache.absolutePath)
            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            IcRemoteTar.extract(temp, target)
            val metadataFile = File(target, CachedLibraries.METADATA_FILE_NAME)
            val ok = metadataFile.isFile && metadataFile.bufferedReader().use {
                CacheMetadataSerializer.deserialize(it).hash == expectedHash
            }
            if (!ok) target.deleteRecursively()
            if (ok) {
                config.configuration.reportLog(
                    "Native IC remote: pulled IC monolithic cache for $uniqueName"
                )
            }
            ok
        } catch (e: Exception) {
            config.configuration.reportLog(
                    "Native IC remote: IC monolithic pull failed for $uniqueName: ${e.message}"
            )
            File(libraryCache.absolutePath).deleteRecursively()
            false
        } finally {
            temp.delete()
        }
    }

    /**
     * Upload a locally built IC monolithic cache (idempotent overwrite).
     * Called only after a successful local cache build for this library.
     */
    fun pushIcMonolithic(library: KotlinLibrary, libraryCache: File) {
        if (!settings.isPush) return
        if (!libraryCache.isDirectory || !libraryCache.walkTopDown().any { it.isFile }) return
        val uniqueName = library.uniqueName
        val fingerprint = SerializedKlibFingerprint(library.path.toFile()).klibFingerprint
        val objectPath = IcRemotePaths.icMonolithicObjectPath(settings, uniqueName, fingerprint.toString())
        val temp = File.createTempFile("ic-mono-up-", ".tgz")
        try {
            IcRemoteTar.pack(libraryCache, temp)
            if (http.uploadWithRetries(objectPath, temp)) {
                config.configuration.reportLog(
                    "Native IC remote: pushed IC monolithic cache for $uniqueName"
                )
            } else {
                reportPushFailure(objectPath, "IC monolithic cache for $uniqueName")
            }
        } catch (e: Exception) {
            reportPushFailure(objectPath, "IC monolithic cache for $uniqueName", e.message)
        } finally {
            temp.delete()
        }
    }

    /**
     * Upload a locally built per-file unit (idempotent overwrite).
     * Writes [IcRemoteDepsHash.FILE_NAME] into the unit before packing so pull can validate
     * dependency freshness without a separate remote sidecar.
     */
    fun pushPerFileUnit(
        libraryCacheDirName: String,
        fileId: String,
        fingerprint: FingerprintHash,
        unitDir: File,
        fingerprints: IcRemoteFingerprintResolver,
    ) {
        if (!settings.isPush) return
        if (!IcRemoteDepsHash.recordIntoUnit(unitDir, fingerprints)) return
        val objectPath = IcRemotePaths.perFileObjectPath(
                settings, libraryCacheDirName, fileId, fingerprint.toString(),
        )
        val temp = File.createTempFile("ic-per-file-up-", ".tgz")
        try {
            IcRemoteTar.pack(unitDir, temp)
            if (http.uploadWithRetries(objectPath, temp)) {
                config.configuration.reportLog(
                    "Native IC remote: pushed per-file unit $fileId"
                )
            } else {
                reportPushFailure(objectPath, "per-file unit $fileId")
            }
        } catch (e: Exception) {
            reportPushFailure(objectPath, "per-file unit $fileId", e.message)
        } finally {
            temp.delete()
        }
    }

    /**
     * Upload a locally built external auto-cache directory (idempotent overwrite).
     * [libraryCache] must be the concrete cache directory that was just built
     * (monolithic `{uniqueName}-cache` or per-file `{uniqueName}-per-file-cache`).
     */
    fun pushPerKlibDirectory(
        library: KotlinLibrary,
        libraryCache: File,
        uniqueNameToLibrary: Map<String, KotlinLibrary>,
        uniqueNameToHash: MutableMap<String, FingerprintHash>,
    ) {
        if (!settings.isPush) return
        if (!libraryCache.isDirectory || !libraryCache.walkTopDown().any { it.isFile }) return
        val cacheDir = CachedLibraries.computeLibraryCacheDirectory(
            config.autoCacheDirectory,
            library,
            uniqueNameToLibrary,
            uniqueNameToHash,
        )
        val uniqueName = library.uniqueName
        val depHash = cacheDir.name
        val objectPath = IcRemotePaths.perKlibObjectPath(settings, uniqueName, depHash)
        val temp = File.createTempFile("ic-per-klib-up-", ".tgz")
        try {
            IcRemoteTar.pack(libraryCache, temp)
            if (http.uploadWithRetries(objectPath, temp)) {
                config.configuration.reportLog(
                    "Native IC remote: pushed per-klib cache for $uniqueName"
                )
            } else {
                reportPushFailure(objectPath, "per-klib cache for $uniqueName")
            }
        } catch (e: Exception) {
            reportPushFailure(objectPath, "per-klib cache for $uniqueName", e.message)
        } finally {
            temp.delete()
        }
    }

    private fun reportPushFailure(objectPath: String, what: String, detail: String? = null) {
        val remoteUri = http.absoluteUri(objectPath)
        val detailSuffix = detail?.let { ": $it" }.orEmpty()
        config.configuration.report(
                    CliDiagnostics.KONAN_ARGUMENT_WARNING,
                    "Native IC remote: push failed for $what$detailSuffix. " +
                    "Remote: $remoteUri — delete if partial, then re-run with push.",
        )
    }
}

private class ConcurrentMutableSet {
    private val impl = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun add(value: String) { impl.add(value) }
    fun toSet(): Set<String> = impl.toSet()
}

internal fun KonanFile.toJavaFile(): File = File(absolutePath)
