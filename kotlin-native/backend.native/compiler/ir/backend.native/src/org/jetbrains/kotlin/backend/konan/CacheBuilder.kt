/*
 * Copyright 2010-2022 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.analyzer.CompilationErrorException
import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.SerializedIrFileFingerprint
import org.jetbrains.kotlin.backend.common.serialization.SerializedKlibFingerprint
import org.jetbrains.kotlin.backend.konan.CacheSymbolDependencies.PropagationReason
import org.jetbrains.kotlin.backend.konan.llvm.LlvmStubsFlavorConflictNeedIsolate
import org.jetbrains.kotlin.backend.konan.util.compilerFingerprint
import org.jetbrains.kotlin.backend.konan.util.reportCompilationErrorAndThrow
import org.jetbrains.kotlin.cli.reportLog
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.konan.config.*
import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.library.isExplicitlySpecifiedByUserInCLIArgument
import org.jetbrains.kotlin.konan.library.isImplicitlyLoadedFromKotlinNativeDistribution
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.isNativeStdlib
import org.jetbrains.kotlin.library.metadata.isCInteropLibrary
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.library.unresolvedDependencies
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import org.jetbrains.kotlin.backend.konan.ic.remote.IcRemoteCoordinator
import org.jetbrains.kotlin.backend.konan.ic.remote.IcRemoteFingerprintResolver
import org.jetbrains.kotlin.backend.konan.ic.remote.toJavaFile
import org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
import org.jetbrains.kotlin.io.canonicalPathString

internal fun KotlinLibrary.getAllTransitiveDependencies(allLibraries: Map<String, KotlinLibrary>): List<KotlinLibrary> {
    val allDependencies = mutableSetOf<KotlinLibrary>()

    fun traverseDependencies(library: KotlinLibrary) {
        library.unresolvedDependencies.forEach {
            val dependency = allLibraries[it.path] ?: return@forEach
            if (dependency !in allDependencies) {
                allDependencies += dependency
                traverseDependencies(dependency)
            }
        }
    }

    traverseDependencies(this)
    return allDependencies.toList()
}

// TODO: deleteRecursively might throw an exception!
class CacheBuilder(
        val config: NativeSecondStageCompilationConfig,
        val compilationSpawner: CompilationSpawner
) {
    private enum class PropagationMode { NONE, SYMBOLS, ALL }

    private val configuration = config.configuration
    private val autoCacheableFrom = configuration[NativeConfigurationKeys.AUTO_CACHEABLE_FROM]!!.map { File(it) }
    private val icEnabled = configuration[CommonConfigurationKeys.INCREMENTAL_COMPILATION]!!
    private val includedLibraries = configuration.konanIncludedLibraries.toSet()
    private val generateTestRunner = configuration.getNotNull(NativeConfigurationKeys.GENERATE_TEST_RUNNER)

    fun needToBuild() = config.ignoreCacheReason == null
            && (config.isFinalBinary || config.produce.isFullCache)
            && (autoCacheableFrom.isNotEmpty() || icEnabled)

    private val allLibraries by lazy { config.resolvedLibraries.getFullList() }
    private val uniqueNameToLibrary by lazy { allLibraries.associateBy { it.uniqueName } }
    private val uniqueNameToHash = mutableMapOf<String, FingerprintHash>()
    private val remote = IcRemoteCoordinator.create(config)

    /**
     * Shared fingerprint lookup for remote per-file dependency validation / push-time depsHash.
     * Caches per-file IR fingerprints so materialize/pull/push hash each IR file at most once.
     * Only constructed when [remote] is enabled (via [remoteFingerprints]).
     */
    private inner class RemoteFingerprintResolver : IcRemoteFingerprintResolver {
        private val fileIndexByLibrary = java.util.concurrent.ConcurrentHashMap<String, Map<String, Int>>()
        private val fileFingerprintCache = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, FingerprintHash>()
        private val libraryHashLock = Any()

        fun warm(library: KotlinLibrary, fileId: String, fingerprint: FingerprintHash) {
            fileFingerprintCache.putIfAbsent(library.uniqueName to fileId, fingerprint)
        }

        /** Return cached fingerprint or compute once from [fileIndex] / library file table. */
        fun fingerprint(library: KotlinLibrary, fileId: String, fileIndex: Int? = null): FingerprintHash? {
            val key = library.uniqueName to fileId
            fileFingerprintCache[key]?.let { return it }
            val index = fileIndex ?: fileIndexByLibrary.computeIfAbsent(library.uniqueName) {
                library.getFilesWithFqNames().withIndex().associate {
                    CacheSupport.cacheFileId(it.value.fqName, it.value.filePath) to it.index
                }
            }[fileId] ?: return null
            val fp = SerializedIrFileFingerprint(library, index).fileFingerprint
            fileFingerprintCache.putIfAbsent(key, fp)
            return fileFingerprintCache.getValue(key)
        }

        override fun resolve(libraryUniqueName: String, fileId: String?): String? {
            val library = uniqueNameToLibrary[libraryUniqueName] ?: return null
            if (fileId == null) {
                synchronized(libraryHashLock) {
                    return uniqueNameToHash.getOrPut(libraryUniqueName) {
                        SerializedKlibFingerprint(library.path.toFile()).klibFingerprint
                    }.toString()
                }
            }
            return fingerprint(library, fileId)?.toString()
        }
    }

    private val remoteFingerprints by lazy { RemoteFingerprintResolver() }

    private val caches = mutableMapOf<KotlinLibrary, CachedLibraries.Cache>()
    private val cacheRootDirectories = mutableMapOf<KotlinLibrary, String>()
    private val legacyInvalidationLibraries = mutableSetOf<KotlinLibrary>()

    private fun useSymbolInvalidation(library: KotlinLibrary): Boolean =
            config.useSymbolCache && library !in legacyInvalidationLibraries

    // If libA depends on libB, then dependableLibraries[libB] contains libA.
    private val dependableLibraries = mutableMapOf<KotlinLibrary, MutableList<KotlinLibrary>>()

    private fun findAllDependable(libraries: List<KotlinLibrary>): Set<KotlinLibrary> =
            CacheSymbolDependencies.dependentClosure(libraries, dependableLibraries)

    private data class LibraryFile(val library: KotlinLibrary, val file: String) {
        override fun toString() = "${library.uniqueName}|$file"
    }

    private val KotlinLibrary.isExternal: Boolean
        get() {
            val libraryCanonicalPath = Path(path.canonicalPathString())
            return autoCacheableFrom.any { libraryCanonicalPath.startsWith(Path(it.canonicalPath)) }
        }

    private val KotlinLibrary.isSubjectOfIC: Boolean
        get() = isExplicitlySpecifiedByUserInCLIArgument && !isExternal && !isNativeStdlib

    // Among the IC'ed libraries only the cinterop ones are cached monolithically (see buildLibraryCache).
    private val KotlinLibrary.isCachedPerFile: Boolean
        get() = isSubjectOfIC && !isCInteropLibrary()

    // PL can erase file edges, so that library also tracks per-file dependencies and its own content.
    // Distribution libraries are tracked by the compiler fingerprint separately.
    private val dependenciesFingerprints = mutableMapOf<Pair<KotlinLibrary, Boolean>, FingerprintHash>()
    private val contentFingerprints = mutableMapOf<KotlinLibrary, FingerprintHash>()

    private fun contentFingerprint(library: KotlinLibrary): FingerprintHash = contentFingerprints.getOrPut(library) {
        CacheLibraryContracts.contentDependenciesFingerprint(library, uniqueNameToLibrary,
                { it in config.cacheDistributionLibraries }, uniqueNameToHash)
    }

    private fun computeDependenciesFingerprint(library: KotlinLibrary, includePerFile: Boolean = false): FingerprintHash =
            dependenciesFingerprints.getOrPut(library to includePerFile) {
                calculateDependenciesFingerprint(library, includePerFile)
            }

    private fun calculateDependenciesFingerprint(library: KotlinLibrary, includePerFile: Boolean): FingerprintHash {
        if (includePerFile) return contentFingerprint(library)
        val dependencies = library.getAllTransitiveDependencies(uniqueNameToLibrary)
        val cachedDependencies = dependencies.filter {
            !it.isCachedPerFile &&
                    !it.isImplicitlyLoadedFromKotlinNativeDistribution && !it.isNativeStdlib
        }
        if (config.useSymbolCache) return CacheLibraryContracts.dependenciesFingerprint(cachedDependencies, { dependency ->
            libraryExports.getOrPut(dependency) {
                lazy {
                    if (dependency.isCInteropLibrary()) null else cacheRootDirectories[dependency]?.let { root ->
                        val metadata = File(root).child(CachedLibraries.METADATA_FILE_NAME)
                        CacheLibraryContracts.readMetadata(Paths.get(metadata.absolutePath))
                    }
                }
            }.value
        }, ::contentFingerprint)
        return CachedLibraries.computeDependenciesFingerprint(cachedDependencies, uniqueNameToHash)
    }

    private val libraryExports = mutableMapOf<KotlinLibrary, Lazy<String?>>()

    private val currentCompilerFingerprint by lazy { config.distribution.compilerFingerprint }

    // Returns a human-readable reason if the cache of an IC'ed library cannot be reused, or null if it is up to date.
    private fun staleCacheReason(library: KotlinLibrary, cache: CachedLibraries.Cache): String? {
        val metadata = when (cache) {
            is CachedLibraries.Cache.Monolithic -> cache.getMetadataOrNull() // A cinterop library.
            is CachedLibraries.Cache.PerFile -> {
                // All files of a per-file cache are produced against the same compiler and dependencies,
                // so any file's metadata identifies the fingerprints of the whole cache.
                val anyCachedFile = File(cache.path).listFiles.firstOrNull()?.name ?: return null
                cache.getMetadataOrNull(anyCachedFile)
            }
        }
        return when {
            metadata == null ->
                "has no metadata (it was produced by a compiler older than 2.2.20)"
            metadata.compilerFingerprint != currentCompilerFingerprint ->
                "was produced by a different compiler version"
            metadata.icSymbolCache != config.cacheInvalidationMode ->
                "was produced with a different icSymbolCache setting"
            metadata.dependenciesFingerprint != computeDependenciesFingerprint(
                    library, includePerFile = library in legacyInvalidationLibraries) ->
                "was produced against different dependencies"
            cache is CachedLibraries.Cache.Monolithic
                    && metadata.hash != SerializedKlibFingerprint(library.path.toFile()).klibFingerprint ->
                "does not match the current content of the library"
            else -> null
        }
    }

    fun build() {
        val externalLibrariesToCache = mutableListOf<KotlinLibrary>()
        val icedLibraries = mutableListOf<KotlinLibrary>()
        val lastRebuiltArchives = mutableListOf<Path>()

        allLibraries.forEach { library ->
            // For MinGW target avoid compiling caches for anything except stdlib.
            if (config.target == KonanTarget.MINGW_X64 && !library.isNativeStdlib) {
                return@forEach
            }
            val isSubjectOfIC = library.isSubjectOfIC
            val cache = config.cachedLibraries.getLibraryCache(library, allowIncomplete = isSubjectOfIC)
            cache?.let {
                caches[library] = it
                cacheRootDirectories[library] = it.rootDirectory
            }
            if (isSubjectOfIC) {
                icedLibraries += library
            } else if (cache == null) {
                val libraryCache = externalLibraryCachePath(library)
                val pulled = remote?.takeIf { it.isPull }?.tryPullPerKlib(library, libraryCache) == true
                if (pulled) {
                    cacheRootDirectories[library] = libraryCache.absolutePath
                } else {
                    externalLibrariesToCache += library
                }
            }
            library.unresolvedDependencies.forEach dependenciesLoop@{
                val dependency = uniqueNameToLibrary[it.path] ?: return@dependenciesLoop
                dependableLibraries.getOrPut(dependency) { mutableListOf() }.add(library)
            }
        }

        externalLibrariesToCache.forEach { library ->
            val builtCachePaths = buildLibraryCache(library, true, emptyList())
            lastRebuiltArchives.addAll(builtCachePaths)
        }

        if (config.useSymbolCache) {
            legacyInvalidationLibraries += icedLibraries.filter { library ->
                cacheRootDirectories[library]?.let { CachePartialLinkage.hasMarker(Paths.get(it)) } == true
            }
        }

        if (!icEnabled) {
            dumpLastRebuiltArchivesToDisk(lastRebuiltArchives)
            return
        }

        // Materialize missing IC caches from remote before symbol-IC dependent invalidation.
        // Without this, cold machines mark all consumers of uncached providers for full rebuild
        // even when the provider cache is available remotely.
        tryMaterializeMissingIcCachesFromRemote(icedLibraries)

        // The incremental dirty-file check later on only compares the IR content hash of each source file. So switching to
        // a different compiler without running `clean` would silently reuse the bitcode produced by the previous compiler,
        // leading to linkage/runtime errors. Each cache records the producing compiler's fingerprint, so force a full rebuild
        // of any cached library whose fingerprint does not match the current compiler. (Distribution/auto caches live inside
        // the compiler distribution directory so they are naturally rebuilt with each compiler version.)
        // Similarly, the dirty-file check doesn't notice changes in external cached dependencies if their caches already exist.
        // This happens when a dependency is changed to an already-cached version, e.g. rolled back to the version it had before
        // an update (KT-87194). Each cache records the fingerprint of such dependencies, so force a full rebuild whenever
        // it doesn't match the current dependencies.
        // The dirty-file check doesn't cover the monolithically cached cinterop libraries either: their caches are looked up
        // by the library name, so a changed library would silently reuse the stale cache (KT-87273). Each cache records
        // the fingerprint of its library, so force a rebuild whenever it doesn't match the current library.
        // Caches produced by compilers older than 2.2.20 don't have the metadata at all; rebuild them as well (KT-87202).
        val staleCaches = icedLibraries.mapNotNull { library ->
            val cache = caches[library] ?: return@mapNotNull null
            staleCacheReason(library, cache)?.let { reason ->
                configuration.reportLog("Incremental cache for ${library.path} $reason; rebuilding it")
                library to cache
            }
        }

        // Unlike per-file caches, which are rebuilt in place file by file, a stale monolithic cache is deleted and rebuilt
        // right away: the dependent cache builds spawned below read it at its fixed name-keyed location.
        val [staleMonolithicCaches, stalePerFileCaches] = staleCaches.partition { it.second is CachedLibraries.Cache.Monolithic }
        staleMonolithicCaches.forEach { [library, cache] ->
            File(cache.rootDirectory).deleteRecursively()
            lastRebuiltArchives.addAll(buildLibraryCache(library, false, emptyList()))
        }

        // Eligible consumers compare the aggregate export summary in staleCacheReason instead.
        val needFullRebuild = findAllDependable(externalLibrariesToCache)
                .filterNot { useSymbolInvalidation(it) && it.isCachedPerFile }.toMutableSet()
        needFullRebuild += stalePerFileCaches.map { it.first }
        if (config.useSymbolCache) {
            // Without the provider's old cache there is no sound file/symbol diff. Its consumers
            // must not survive solely because their own serialized IR has not changed.
            needFullRebuild += findAllDependable(icedLibraries.filter { caches[it] == null })
        }
        val symbolContracts = if (config.useSymbolCache) config.cacheSymbolContracts else null

        val libraryFilesWithFqNames = mutableMapOf<KotlinLibrary, List<FileWithFqName>>()

        val changedFiles = mutableListOf<LibraryFile>()
        val removedFiles = mutableListOf<LibraryFile>()
        val addedFiles = mutableListOf<LibraryFile>()
        val contentChangedFiles = mutableSetOf<LibraryFile>()
        val invalidCacheInputs = mutableSetOf<LibraryFile>()
        val reversedPerFileDependencies = mutableMapOf<LibraryFile, MutableList<LibraryFile>>()
        val reversedWholeLibraryDependencies = mutableMapOf<KotlinLibrary, MutableList<LibraryFile>>()
        val symbolSnapshots = mutableMapOf<LibraryFile, CacheSymbolDependencies.Snapshot?>()

        fun loadSymbolSnapshot(libraryFile: LibraryFile): CacheSymbolDependencies.Snapshot? {
            if (libraryFile in symbolSnapshots) return symbolSnapshots[libraryFile]
            val perFileCache = caches[libraryFile.library] as? CachedLibraries.Cache.PerFile ?: return null
            val snapshot = perFileCache.getSymbolSnapshot(libraryFile.file)
            symbolSnapshots[libraryFile] = snapshot
            return snapshot
        }

        for (library in icedLibraries) {
            if (library in needFullRebuild || library.isCInteropLibrary()) continue
            val useSymbols = useSymbolInvalidation(library)

            val actualFilesWithFqNames = library.getFilesWithFqNames()
            libraryFilesWithFqNames[library] = actualFilesWithFqNames
            val actualFiles = actualFilesWithFqNames.withIndex()
                    .associate { CacheSupport.cacheFileId(it.value.fqName, it.value.filePath) to it.index }
                    .toMutableMap()

            val cache = caches[library]
            if (cache == null) {
                for (newFile in actualFiles.keys)
                    addedFiles.add(LibraryFile(library, newFile))
                continue
            }
            check(cache is CachedLibraries.Cache.PerFile)

            val libraryCacheRootDir = File(cache.path)
            val cachedFiles = libraryCacheRootDir.listFiles.map { it.name }

            for (cachedFile in cachedFiles) {
                val libraryFile = LibraryFile(library, cachedFile)
                val fileIndex = actualFiles[cachedFile]
                if (fileIndex == null) {
                    removedFiles.add(libraryFile)
                } else {
                    actualFiles.remove(cachedFile)
                    val actualContentHash = SerializedIrFileFingerprint(library, fileIndex).fileFingerprint
                    if (remote != null) remoteFingerprints.warm(library, cachedFile, actualContentHash)
                    // Missing metadata (a cache produced by a compiler older than 2.2.20) means the file has to be rebuilt.
                    val previousContentHash = cache.getMetadataOrNull(cachedFile)?.hash
                    // A recorded dependency on a library that is not among the resolved libraries anymore
                    // (e.g. the module was removed from the project after the cache had been built, KT-61644)
                    // also means the file has to be rebuilt (the cache references a missing library which would lead
                    // to a linkage error otherwise); there is nothing to propagate through such an edge.
                    val [knownDependencies, removedDependencies] = cache.getFileDependencies(cachedFile)
                            .partition { it.libName in uniqueNameToLibrary }
                    val contentUnchanged = previousContentHash == actualContentHash
                    val deferSymbolRead = useSymbols && contentUnchanged && removedDependencies.isEmpty()
                    val symbolSidecarPresent = if (deferSymbolRead) {
                            Files.exists(cache.symbolDepsPath(cachedFile))
                    } else true
                    if (useSymbols && !deferSymbolRead) {
                        loadSymbolSnapshot(libraryFile)
                    }
                    // External dependencies use the library-level compatibility check above.
                    val validSymbols = !useSymbols || if (deferSymbolRead) symbolSidecarPresent else symbolSnapshots[libraryFile] != null
                    if (previousContentHash != actualContentHash) contentChangedFiles += libraryFile
                    if (previousContentHash == null || removedDependencies.isNotEmpty() || !validSymbols)
                        invalidCacheInputs += libraryFile
                    if (libraryFile in contentChangedFiles || libraryFile in invalidCacheInputs)
                        changedFiles.add(libraryFile)

                    for (dependency in knownDependencies) {
                        val dependentLibrary = uniqueNameToLibrary[dependency.libName]!!
                        when (val kind = dependency.kind) {
                            is DependenciesTracker.DependencyKind.WholeModule ->
                                reversedWholeLibraryDependencies.getOrPut(dependentLibrary) { mutableListOf() }.add(libraryFile)
                            is DependenciesTracker.DependencyKind.CertainFiles ->
                                kind.files.forEach { (name, weak) ->
                                    if (!weak) {
                                        // A weak virtual-trampoline edge does not invalidate the caller.
                                        reversedPerFileDependencies.getOrPut(LibraryFile(dependentLibrary, name)) { mutableListOf() }.add(libraryFile)
                                    }
                                }
                        }
                    }
                }
            }
            for (newFile in actualFiles.keys)
                addedFiles.add(LibraryFile(library, newFile))
        }

        configuration.reportLog("IC analysis results")
        configuration.reportLog("    CACHED:")
        icedLibraries.filter { caches[it] != null }.forEach { configuration.reportLog("        ${it.path}") }
        configuration.reportLog("    NO LOCAL CACHE (all files added):")
        icedLibraries.filter { caches[it] == null && !it.isCInteropLibrary() }.forEach { configuration.reportLog("        ${it.path}") }
        configuration.reportLog("    FULL REBUILD:")
        icedLibraries.filter { it in needFullRebuild }.forEach { configuration.reportLog("        ${it.path}") }
        configuration.reportLog("    ADDED FILES:")
        addedFiles.forEach { configuration.reportLog("        $it") }
        configuration.reportLog("    REMOVED FILES:")
        removedFiles.forEach { configuration.reportLog("        $it") }
        configuration.reportLog("    CHANGED FILES:")
        changedFiles.forEach { configuration.reportLog("        $it") }

        val dirtyFiles = mutableSetOf<LibraryFile>()
        val forcePropagation = (removedFiles + addedFiles + invalidCacheInputs).toSet()
        val sourceModes = mutableMapOf<LibraryFile, PropagationMode>()

        // Evaluate a source change once, before looking up any reverse file edges.
        fun sourceMode(provider: LibraryFile): PropagationMode = sourceModes.getOrPut(provider) {
            if (provider in forcePropagation) return@getOrPut PropagationMode.ALL
            if (provider !in contentChangedFiles) return@getOrPut PropagationMode.NONE
            val previous = loadSymbolSnapshot(provider)?.exportsFingerprint
            if (previous.isNullOrEmpty()) return@getOrPut PropagationMode.ALL
            val current = symbolContracts!!.fingerprint(provider.library, provider.file)
            if (previous == current) PropagationMode.NONE else PropagationMode.SYMBOLS
        }

        fun fileEdgeInvalidates(provider: LibraryFile, caller: LibraryFile, reason: PropagationReason): Boolean {
            if (reason == PropagationReason.FULL_REBUILD || provider in forcePropagation ||
                    !useSymbolInvalidation(provider.library) || provider.library in needFullRebuild ||
                    !useSymbolInvalidation(caller.library)) return true
            val mode = sourceMode(provider)
            if (mode == PropagationMode.ALL) return true
            val snapshot = loadSymbolSnapshot(caller) ?: return true
            val key = CacheSymbolDependencies.FileKey(provider.library.uniqueName, provider.file)
            // A function contract may include a type declared in another file. Compare exact
            // uses even if this provider's own serialized exports have not changed.
            if (snapshot.covers(key)) return snapshot.usesChangedSymbols(key) { signature ->
                symbolContracts!!.get(provider.library, provider.file, signature)
            }
            // Unknown uses retain the original file edge after an export or upstream change.
            return mode == PropagationMode.SYMBOLS || reason == PropagationReason.DEPENDENCY_CHANGE
        }

        val propagation = CacheSymbolDependencies.Propagation<LibraryFile>(dirtyFiles) { provider, reason ->
            val fileCallers = reversedPerFileDependencies[provider].orEmpty().filter { caller ->
                fileEdgeInvalidates(provider, caller, reason)
            }
            // WholeModule has no precise file edge, so propagate to its callers conservatively.
            fileCallers + reversedWholeLibraryDependencies[provider.library].orEmpty()
        }

        fun invalidateFile(libraryFile: LibraryFile, reason: PropagationReason = PropagationReason.SOURCE_CHANGE) {
            if (!config.useSymbolCache) {
                if (!dirtyFiles.add(libraryFile)) return
                reversedPerFileDependencies[libraryFile]?.forEach { if (it !in dirtyFiles) invalidateFile(it) }
                return
            }
            propagation.invalidate(libraryFile, reason)
        }

        fun invalidateWholeLibrary(library: KotlinLibrary, fileIds: Iterable<String>) {
            fileIds.forEach { invalidateFile(LibraryFile(library, it), PropagationReason.FULL_REBUILD) }
            reversedWholeLibraryDependencies[library]?.forEach { invalidateFile(it, PropagationReason.DEPENDENCY_CHANGE) }
        }

        removedFiles.forEach {
            invalidateFile(it)
        }
        changedFiles.forEach {
            invalidateFile(it)
        }
        needFullRebuild.filter { config.useSymbolCache && it in icedLibraries &&
                caches[it] is CachedLibraries.Cache.PerFile }.forEach { library ->
            val cache = caches[library] as CachedLibraries.Cache.PerFile
            val fileIds = File(cache.path).listFiles.map { file -> file.name } +
                    library.getFilesWithFqNames().map { CacheSupport.cacheFileId(it.fqName, it.filePath) } +
                    reversedPerFileDependencies.keys.filter { it.library == library }.map { it.file }
            invalidateWholeLibrary(library, fileIds.distinct())
        }
        if (config.useSymbolCache) addedFiles.forEach { invalidateFile(it) } else dirtyFiles.addAll(addedFiles)

        removedFiles.forEach {
            dirtyFiles.remove(it)
            File(caches[it.library]!!.rootDirectory).child(it.file).deleteRecursively()
        }

        val groupedDirtyFiles = dirtyFiles.filterNot { it.library in needFullRebuild }
                .groupBy { it.library }.toMutableMap()
        if (config.useSymbolCache) {
            configuration.reportLog("Native symbol IC: ${dirtyFiles.size} dirty files; ${needFullRebuild.size} libraries require a full rebuild")
        }
        configuration.reportLog("    DIRTY FILES:")
        groupedDirtyFiles.values.flatten().forEach {
            configuration.reportLog("        $it")
        }

        // Content-addressed remote keys cannot usefully serve pure dependency-dirty units
        // (same contentHash → often download-then-reject). Only pull added/content-changed files;
        // post-download depsHash validation still guards A-same-B-changed on cold materialize.
        val pullableFiles = (addedFiles + changedFiles).toSet()
        remote?.takeIf { it.isPull }?.let { coordinator ->
            val icRoot = config.incrementalCacheDirectory ?: return@let
            val fingerprints = remoteFingerprints
            for ((key, value) in groupedDirtyFiles) {
                val library = key
                val dirty = value
                if (library in needFullRebuild || library.isCInteropLibrary()) continue
                if (caches[library] == null) continue
                // Prefer fingerprints warmed during IC analysis; compute only for added files.
                val units = dirty.filter { it in pullableFiles }.mapNotNull { libraryFile ->
                    val fp = fingerprints.fingerprint(library, libraryFile.file) ?: return@mapNotNull null
                    libraryFile.file to fp
                }
                if (units.isEmpty()) continue

                val libDirName = CachedLibraries.getPerFileCachedLibraryName(library)
                val pulled = coordinator.tryPullPerFileUnits(
                        libDirName, units, icRoot.child(libDirName).toJavaFile(),
                        fingerprints,
                )
                if (pulled.isNotEmpty()) {
                    dirtyFiles.removeAll { it.library == library && it.file in pulled }
                    cacheRootDirectories[library] = icRoot.child(libDirName).absolutePath
                }
            }
            groupedDirtyFiles.clear()
            groupedDirtyFiles.putAll(dirtyFiles.filterNot { it.library in needFullRebuild }.groupBy { it.library })
        }

        for (library in icedLibraries) {
            val filesToCache = groupedDirtyFiles[library]?.let { libraryFiles ->
                val filesWithFqNames = libraryFilesWithFqNames[library]!!.associateBy {
                    CacheSupport.cacheFileId(it.fqName, it.filePath)
                }
                libraryFiles.map { filesWithFqNames[it.file]!!.filePath }
            }.orEmpty()

            val isFirstBuild = caches[library] == null

            val builtWholeLibrary = isFirstBuild || library in needFullRebuild
            var builtCachePaths = when {
                library in needFullRebuild -> {
                    buildLibraryCache(library, false, emptyList())
                }
                // CInterop is skipped by per-file analysis; after removing isFirstBuild as a
                // catch-all, still need an explicit whole-library build when materialize missed.
                library.isCInteropLibrary() && caches[library] == null -> {
                    buildLibraryCache(library, false, emptyList())
                }
                filesToCache.isNotEmpty() -> {
                    buildLibraryCache(library, false, filesToCache)
                }
                else -> emptyList()
            }

            // A PL repair can first appear while compiling a changed file. Complete this library
            // conservatively now; ordinary downstream libraries retain their symbol analysis.
            if (builtCachePaths.isNotEmpty() && useSymbolInvalidation(library) &&
                    CachePartialLinkage.hasMarker(Paths.get(cacheRootDirectories.getValue(library)))) {
                legacyInvalidationLibraries += library
                needFullRebuild += library
                configuration.reportLog("Partial linkage in ${library.path}; using library cache invalidation")
                if (!builtWholeLibrary) builtCachePaths = buildLibraryCache(library, false, emptyList())
                invalidateWholeLibrary(library, library.getFilesWithFqNames().map { file ->
                    CacheSupport.cacheFileId(file.fqName, file.filePath)
                })
                dirtyFiles.filterNot { it.library in needFullRebuild }.groupBy { it.library }.forEach { entry ->
                    groupedDirtyFiles[entry.key] = entry.value
                }
            }

            lastRebuiltArchives.addAll(builtCachePaths)
        }

        dumpLastRebuiltArchivesToDisk(lastRebuiltArchives)
    }

    private fun KotlinLibrary.getPerFileCachedBinaryFilePaths(cacheRoot: Path, filesToCache: List<String>): List<Path> {
        // Restrict to the files rebuilt this run (empty = whole-library build) so the IC build output doesn't list untouched files as rebuilt.
        return getFilesWithFqNames()
                .filter { filesToCache.isEmpty() || it.filePath in filesToCache }
                .map { fqnFile ->
                    val fileId = CacheSupport.cacheFileId(fqnFile.fqName, fqnFile.filePath)
                    cacheRoot.resolve(fileId).resolve("bin").resolve("lib$fileId.a")
                }
    }

    private fun KotlinLibrary.getMonolithicCachedBinaryFilePaths(cacheRoot: Path): List<Path> {
        val libraryFilename = "lib${CachedLibraries.getCachedLibraryName(this)}.a"
        return listOf(cacheRoot.resolve("bin").resolve(libraryFilename))
    }

    private fun buildLibraryCache(library: KotlinLibrary, isExternal: Boolean, filesToCache: List<String>): List<Path> {
        val dependencies = library.getAllTransitiveDependencies(uniqueNameToLibrary)
        val dependencyCaches = dependencies.map {
            cacheRootDirectories[it] ?: run {
                configuration.reportLog("SKIPPING ${library.path} as some of the dependencies aren't cached")
                return emptyList()
            }
        }

        configuration.reportLog("CACHING ${library.path}")
        filesToCache.forEach { configuration.reportLog("    $it") }

        // Produce monolithic caches for external libraries for now, except debug stdlib:
        // its cache is per-file by default (see [NativeSecondStageCompilationConfig.perFileCacheForStdlib]),
        // so when it has to be rebuilt here it must match the per-file layout the distribution ships.
        val makePerFileCache = !library.isCInteropLibrary() &&
                (!isExternal || (library.isNativeStdlib && config.perFileCacheForStdlib)) &&
                !(library.isNativeStdlib && config.optimizationsEnabled)

        val coverageFingerprint = config.coverageCacheFingerprints[library]
        val libraryCacheDirectory = when {
            library.isImplicitlyLoadedFromKotlinNativeDistribution || library.isNativeStdlib ->
                coverageCacheDirectory(config.systemCacheDirectory, coverageFingerprint)
            isExternal -> CachedLibraries.computeLibraryCacheDirectory(
                    coverageCacheDirectory(config.autoCacheDirectory, coverageFingerprint),
                    library, uniqueNameToLibrary, uniqueNameToHash)
            else -> coverageCacheDirectory(config.incrementalCacheDirectory!!, coverageFingerprint)
        }
        val libraryCache = libraryCacheDirectory.child(
                if (makePerFileCache)
                    CachedLibraries.getPerFileCachedLibraryName(library)
                else
                    CachedLibraries.getCachedLibraryName(library)
        )
        libraryCacheDirectory.mkdirs()

        /*
         * Use lock file to not allow caches building in parallel. Actually, this is OK (there are some synchronization
         * mechanisms in the compiler) but may take up a lot of memory (especially when building stdlib cache). In particular,
         * this happens during some tests which specify certain binary options which won't allow to use the precompiled caches.
         */
        val lockFileName = "${libraryCache.absolutePath}.lock"
        val lockFile = if (isExternal) {
            // External (system/auto) caches are shared between processes and may be built
            // in parallel so guard their construction with a file lock.
            File(lockFileName)
        } else {
            // Incremental caches live in a per-project directory and are never built in parallel.
            null
        }

        buildUnderFileLock(lockFile, skipBuildAction = {
            libraryCache.exists.also {
                if (it) cacheRootDirectories[library] = libraryCache.absolutePath
            }
        }) {
            tryBuildingLibraryCache(
                    library, dependencies, dependencyCaches, libraryCacheDirectory,
                    makePerFileCache, filesToCache, libraryCache, isExternal
            )
        }

        val cacheRootPath = Path(libraryCache.absolutePath)

        return if (makePerFileCache) {
            library.getPerFileCachedBinaryFilePaths(cacheRootPath, filesToCache)
        } else {
            library.getMonolithicCachedBinaryFilePaths(cacheRootPath)
        }
    }

    /**
     * If [lockFile] is `null`, performs [buildAction] without any synchronization.
     * Otherwise, acquires an OS-level file lock on [lockFile], calls [skipBuildAction] under the lock
     * to check whether the build should be skipped (e.g. the cache was already built by another process),
     * and if not, runs [buildAction] under the lock.
     * The lock file is created if it didn't exist before.
     *
     * Note: it is not absolutely necessary to always achieve mutual exclusion: the [buildAction] is
     * thread-safe and idempotent. The goal of the synchronization is to avoid memory pressure
     * caused by simultaneous build of the cache for a large library like stdlib.
     *
     * The lock file is intentionally **never deleted**. If you delete the lock file after
     * releasing the lock, this race appears:
     *  1. Process A holds a lock on `cache.lock`.
     *  2. Process B has already opened that file and is blocked waiting on the lock.
     *  3. Process A releases the lock and deletes `cache.lock`.
     *  4. Process C creates a new `cache.lock` and locks that new file.
     *  5. Process B acquires the lock on the old, now-unlinked inode it opened earlier.
     *
     * Now B and C both think they own "the" cache lock, but they are locking different
     * filesystem inodes. That breaks mutual exclusion.
     */
    private fun buildUnderFileLock(
            lockFile: File?,
            skipBuildAction: () -> Boolean,
            buildAction: () -> Unit,
    ) {
        if (lockFile == null) {
            return buildAction()
        }

        FileChannel.open(
                Paths.get(lockFile.absolutePath),
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE
        ).use { channel ->
            channel.acquireLockWithRetry().use {
                if (skipBuildAction()) return
                buildAction()
            }
        }
    }

    private fun FileChannel.acquireLockWithRetry(): FileLock {
        while (true) {
            try {
                return this.lock()
            } catch (_: OverlappingFileLockException) {
                // Another thread in the same JVM holds the lock. Just wait:
                // — if that thread dies with a crash, the whole process dies.
                // - if that thread fails with an exception, the lock is released.
                // - if that thread hangs, we might be tight on resources, so waiting is wise.
                Thread.sleep(200L)
            }
        }
    }

    private fun tryBuildingLibraryCache(
            library: KotlinLibrary,
            dependencies: List<KotlinLibrary>,
            dependencyCaches: List<String>,
            libraryCacheDirectory: File,
            makePerFileCache: Boolean,
            filesToCache: List<String>,
            libraryCache: File,
            isExternal: Boolean,
    ) {
        try {
            // TODO: Run monolithic cache builds in parallel.
            spawnLibraryCacheBuild(library, dependencies, dependencyCaches, libraryCacheDirectory, makePerFileCache, filesToCache)
            // Full rebuilds skip the removed-file scan, including when switching to legacy IC.
            // Do not let a deleted file's old mode metadata survive a successful rebuild.
            if (makePerFileCache && filesToCache.isEmpty()) {
                CachePartialLinkage.pruneRemovedFiles(Paths.get(libraryCache.absolutePath),
                        library.getFilesWithFqNames().mapTo(mutableSetOf()) {
                            CacheSupport.cacheFileId(it.fqName, it.filePath)
                        })
            }
            cacheRootDirectories[library] = libraryCache.absolutePath
            pushBuiltCache(library, isExternal, makePerFileCache, filesToCache, libraryCache)
        } catch (t: LlvmStubsFlavorConflictNeedIsolate) {
            // Let K2Native isolate in a fresh JVM instead of turning this into a cache build error.
            throw t
        } catch (t: Throwable) {
            try {
                libraryCache.deleteRecursively()
            } catch (_: Throwable) {
                // Nothing to do.
            }
            val message = (t as? CompilationErrorException)?.message
                    ?: run {
                        val workaround = when {
                            // The stdlib per-file cache is a system cache, not part of incremental compilation.
                            makePerFileCache && !library.isNativeStdlib ->
                                "incremental compilation (kotlin.incremental.native=false)"
                            makePerFileCache && library.isNativeStdlib ->
                                "stdlib per-file cache (-Xbinary=perFileCacheForStdlib=false)"
                            else ->
                                "compiler caches (https://kotl.in/disable-native-cache)"
                        }
                        val extraUserInfo = buildString {
                            appendLine("Failed to build cache for ${library.path}.")
                            if (autoCacheableFrom.isNotEmpty() || icEnabled) {
                                appendLine("Try deleting the following generated cache directories and rebuilding:")
                                if (autoCacheableFrom.isNotEmpty()) {
                                    appendLine("    Auto cache: ${config.autoCacheDirectory.absolutePath}")
                                }
                                if (icEnabled) {
                                    config.incrementalCacheDirectory?.let {
                                        appendLine("    Incremental cache: ${it.absolutePath}")
                                    }
                                }
                            }
                            if (config.useSymbolCache) {
                                appendLine("If the failure persists, try -Xic-symbol-cache-enabled=false to disable symbol-based cache invalidation.")
                            }
                            appendLine("As a workaround, please try to disable $workaround")
                            appendLine()
                            append("Also, consider filing an issue with full Gradle log here: https://kotl.in/issue")
                        }
                        "$extraUserInfo\n\n${t.message}\n\n${t.stackTraceToString()}"
                    }
            configuration.reportCompilationErrorAndThrow(message)
        }
    }

    private fun spawnLibraryCacheBuild(
            library: KotlinLibrary,
            dependencies: List<KotlinLibrary>,
            dependencyCaches: List<String>,
            libraryCacheDirectory: File,
            makePerFileCache: Boolean,
            filesToCache: List<String>,
    ) {
        compilationSpawner.spawn(config.additionalCacheFlags /* TODO: Some way to put them directly to CompilerConfiguration? */) {
            config.configuration.konanHome?.let {
                this.konanHome = it
            }
            val libraryPath = library.path.absolutePathString()
            val libraries = dependencies.filter { it.isExplicitlySpecifiedByUserInCLIArgument }.map { it.path.absolutePathString() }
            val cachedLibraries = dependencies.zip(dependencyCaches).associate { it.first.path.absolutePathString() to it.second }
            configuration.reportLog(
                    "-p static_cache -Xadd-cache=${library.path} \\\n" +
                            libraries.joinToString("\n") { "-library $it \\" } + "\n" +
                            cachedLibraries.entries.joinToString("\n") { "-Xcached-library=${it.key},${it.value} \\" } + "\n" +
                            "-Xcache-directory=${libraryCacheDirectory.absolutePath}\n"
            )

            setupCommonOptionsForCaches(config)
            config.coverageCacheSettings.configureCache(this, libraryPath, dependencies.map { it.path.absolutePathString() })
            konanProducedArtifactKind = CompilerOutputKind.STATIC_CACHE
            // CHECK_DEPENDENCIES is computed based on outputKind, which is overwritten in the line above
            // So we have to change CHECK_DEPENDENCIES accordingly, otherwise they might not be downloaded (see KT-67547)
            checkDependencies = true
            konanLibraryToAddToCache = libraryPath
            konanNoDefaultLibs = true
            konanNoStdlib = true
            konanLibraries = libraries
            val generateTestRunner = this@CacheBuilder.generateTestRunner
            if (generateTestRunner != TestRunnerKind.NONE && libraryPath in this@CacheBuilder.includedLibraries) {
                konanFriendLibraries = config.friendModuleFiles.map { it.absolutePath }
                this.generateTestRunner = generateTestRunner
                konanIncludedLibraries = listOf(libraryPath)
                configuration.testDumpOutputPath?.let { testDumpOutputPath = it }
            }
            this.cachedLibraries = cachedLibraries
            cacheDirectories = listOf(libraryCacheDirectory.absolutePath)
            this.makePerFileCache = makePerFileCache
            if (library.isSubjectOfIC)
                cachedLibraryDependenciesFingerprint = computeDependenciesFingerprint(
                        library, includePerFile = library in legacyInvalidationLibraries).toString()
            if (filesToCache.isNotEmpty())
                this.filesToCache = filesToCache
        }
    }

    private fun dumpLastRebuiltArchivesToDisk(lastRebuiltArchives: List<Path>) {
        config.dumpBuiltCachesTo?.let { outputPath ->
            val rebuiltArchivesFile = File(outputPath)
            val fileContent = if (lastRebuiltArchives.isEmpty())
                ""
            else
                lastRebuiltArchives.joinToString("\n") { it.absolutePathString() } + "\n"
            rebuiltArchivesFile.writeText(fileContent)
        }
    }


    private fun externalLibraryCachePath(library: KotlinLibrary): File {
        val libraryCacheDirectory = CachedLibraries.computeLibraryCacheDirectory(
                config.autoCacheDirectory, library, uniqueNameToLibrary, uniqueNameToHash
        )
        val makePerFileCache = !library.isCInteropLibrary() &&
                library.isNativeStdlib && config.perFileCacheForStdlib
        return libraryCacheDirectory.child(
                if (makePerFileCache) CachedLibraries.getPerFileCachedLibraryName(library)
                else CachedLibraries.getCachedLibraryName(library)
        )
    }

    /**
     * Pull missing project IC caches from remote and register them in [caches] so that
     * symbol-IC dependent analysis can see provider snapshots.
     */
    private fun tryMaterializeMissingIcCachesFromRemote(icedLibraries: List<KotlinLibrary>) {
        val coordinator = remote?.takeIf { it.isPull } ?: return
        val icRoot = config.incrementalCacheDirectory ?: return
        for (library in icedLibraries) {
            if (caches[library] != null) continue
            if (library.isCInteropLibrary()) {
                if (!coordinator.tryPullIcMonolithic(library, icRoot)) continue
                val dir = icRoot.child(CachedLibraries.getCachedLibraryName(library))
                val opened = CachedLibraries.openCacheDirectory(config.target, library, dir) ?: continue
                caches[library] = opened
                cacheRootDirectories[library] = opened.rootDirectory
                continue
            }
            val filesWithFq = library.getFilesWithFqNames()
            if (filesWithFq.isEmpty()) continue
            val fingerprints = remoteFingerprints
            val units = filesWithFq.withIndex().mapNotNull { (index, value) ->
                val file = value
                val fileId = CacheSupport.cacheFileId(file.fqName, file.filePath)
                val fp = fingerprints.fingerprint(library, fileId, index) ?: return@mapNotNull null
                fileId to fp
            }
            val libDirName = CachedLibraries.getPerFileCachedLibraryName(library)
            val pulled = coordinator.tryPullPerFileUnits(
                    libDirName, units, icRoot.child(libDirName).toJavaFile(),
                    fingerprints,
            )
            if (pulled.isEmpty()) continue
            val dir = icRoot.child(libDirName)
            val opened = CachedLibraries.openCacheDirectory(config.target, library, dir) ?: continue
            caches[library] = opened
            cacheRootDirectories[library] = opened.rootDirectory
        }
    }

    /**
     * Push caches that were just built locally in this session (on-demand upload).
     * [filesToCache] empty means a full library rebuild — upload all units present under [libraryCache].
     */
    private fun pushBuiltCache(
            library: KotlinLibrary,
            isExternal: Boolean,
            makePerFileCache: Boolean,
            filesToCache: List<String>,
            libraryCache: File,
    ) {
        val coordinator = remote ?: return
        if (!coordinator.isPush) return
        if (isExternal) {
            // [libraryCache] is the directory that was just built (mono or per-file stdlib).
            coordinator.pushPerKlibDirectory(library, libraryCache.toJavaFile(), uniqueNameToLibrary, uniqueNameToHash)
            return
        }
        if (!makePerFileCache) {
            // Project cinterop (and other IC-dir monolithic) caches.
            coordinator.pushIcMonolithic(library, java.io.File(libraryCache.absolutePath))
            return
        }
        val names = library.getFilesWithFqNames()
        val pathToId = names.associate { it.filePath to CacheSupport.cacheFileId(it.fqName, it.filePath) }
        // Local rebuild set: explicit dirty files, or every unit after a full rebuild.
        val ids = if (filesToCache.isEmpty()) pathToId.values else filesToCache.mapNotNull { pathToId[it] }
        val libDirName = CachedLibraries.getPerFileCachedLibraryName(library)
        for (fileId in ids) {
            val unitDir = java.io.File(libraryCache.absolutePath, fileId)
            val metadataFile = java.io.File(unitDir, CachedLibraries.METADATA_FILE_NAME)
            if (!metadataFile.isFile) continue
            val hash = metadataFile.bufferedReader().use { CacheMetadataSerializer.deserialize(it) }.hash
            coordinator.pushPerFileUnit(libDirName, fileId, hash, unitDir, remoteFingerprints)
        }
    }
}
