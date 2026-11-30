/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.common.serialization.*
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryNameAndType
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.encodings.FunctionFlags
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFile
import org.jetbrains.kotlin.backend.common.serialization.proto.IrFunction
import org.jetbrains.kotlin.backend.common.serialization.proto.IrValueParameter
import org.jetbrains.kotlin.ir.util.IdSignature
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.components.irOrFail
import org.jetbrains.kotlin.library.isNativeStdlib
import org.jetbrains.kotlin.library.metadata.isCInteropLibrary
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.protobuf.ExtensionRegistryLite
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** Invalidation dependencies are deliberately separate from the bitcode dependencies used by the linker. */
internal object CacheSymbolDependencies {
    const val FILE_NAME = "symbol_deps"
    private const val VERSION = 1

    fun isEnabled(target: KonanTarget, incremental: Boolean, enabled: Boolean = true) =
            target.family == Family.OHOS && incremental && enabled

    /** Missing provider records cannot prove any downstream cache reusable. Includes the roots. */
    fun <T> dependentClosure(roots: Collection<T>, callers: Map<T, List<T>>): Set<T> {
        val result = mutableSetOf<T>()
        val pending = ArrayDeque<T>()
        pending.addAll(roots)
        while (pending.isNotEmpty()) {
            val next = pending.removeLast()
            if (result.add(next)) pending.addAll(callers[next].orEmpty())
        }
        return result
    }

    // A platform library is implicit in the linking compilation but can be explicitly loaded
    // by a cache-building child. Its distribution identity must not depend on that context.
    class DistributionLibraries(distributionKlib: Path) {
        private val root = distributionKlib.toFile().canonicalFile.toPath()
        private val libraries = java.util.concurrent.ConcurrentHashMap<KotlinLibrary, Boolean>()

        operator fun contains(library: KotlinLibrary): Boolean = libraries.computeIfAbsent(library) {
            it.isNativeStdlib || it.path.toFile().canonicalFile.toPath().startsWith(root)
        }
    }

    data class FileKey(val library: String, val file: String)

    // A null value means that at least one use of this file cannot be described by ordinary function ABI.
    data class Snapshot(
            val symbols: Map<FileKey, Map<String, String>?>,
            val exportsFingerprint: String = "",
    ) {
        fun covers(key: FileKey) = !symbols[key].isNullOrEmpty()

        fun usesChangedSymbols(key: FileKey, current: (String) -> String?): Boolean {
            val contracts = symbols[key]
            if (contracts.isNullOrEmpty()) return true
            return contracts.any { [signature, contract] -> current(signature) != contract }
        }

        fun matches(current: (FileKey, String) -> String?): Boolean = symbols.all { [file, contracts] ->
            contracts == null || contracts.all { [signature, contract] -> current(file, signature) == contract }
        }

    }

    // Later reasons include the effects of earlier ones. A source-only check may stop at equal
    // exports, but a dependency change must still visit unknown uses (for example nested inline calls).
    enum class PropagationReason { SOURCE_CHANGE, DEPENDENCY_CHANGE, FULL_REBUILD }

    class Propagation<T>(
            private val dirty: MutableSet<T>,
            private val affectedCallers: (T, PropagationReason) -> Iterable<T>,
    ) {
        private val expanded = mutableMapOf<T, PropagationReason>()

        fun invalidate(source: T, reason: PropagationReason = PropagationReason.SOURCE_CHANGE) {
            val pending = ArrayDeque<Pair<T, PropagationReason>>()
            pending.add(source to reason)
            while (pending.isNotEmpty()) {
                val next = pending.removeLast()
                val provider = next.first
                val cause = next.second
                dirty.add(provider)
                val previous = expanded[provider]
                if (previous != null && previous >= cause) continue
                expanded[provider] = cause
                for (caller in affectedCallers(provider, cause)) {
                    pending.add(caller to PropagationReason.DEPENDENCY_CHANGE)
                }
            }
        }
    }

    fun signatureKey(signature: IdSignature?): String? {
        val common = signature as? IdSignature.CommonSignature ?: return null
        // Member and local declarations require layout/dispatch or enclosing declaration tracking.
        if (common.nameSegments.size != 1) return null
        return "${common.packageFqName}/${common.declarationFqName}/${common.id}/${common.mask}"
    }

    // bitcode_deps defines the file universe. An absent symbol observation never proves an edge safe.
    fun reconcile(
            dependencies: List<DependenciesTracker.ResolvedDependency>,
            observations: Map<FileKey, Map<String, String>?>,
    ): Map<FileKey, Map<String, String>?> = buildMap {
        for ((library, kind) in dependencies) {
            if (kind is DependenciesTracker.DependencyKind.CertainFiles) for (file in kind.files) {
                val key = FileKey(library.uniqueName, file.name)
                val observed = observations[key]
                if (file.weak || observed.isNullOrEmpty()) put(key, null)
                else if (!containsKey(key)) put(key, observed)
            }
        }
    }

    /** Function contracts remain selective; export summaries include every declaration by default. */
    class Contracts(allLibraries: Collection<KotlinLibrary> = emptyList()) {
        private val files = java.util.concurrent.ConcurrentHashMap<Pair<KotlinLibrary, String>, FileContracts>()
        private val indices = java.util.concurrent.ConcurrentHashMap<KotlinLibrary, Map<String, Int>>()
        private val irReadLocks = java.util.concurrent.ConcurrentHashMap<KotlinLibrary, Any>()
        private val types = CacheTypeContracts(allLibraries)

        private fun <T> synchronizedIrRead(library: KotlinLibrary, block: () -> T): T {
            val lock = irReadLocks.computeIfAbsent(library) { Any() }
            synchronized(lock) { return block() }
        }

        internal class FileContracts(symbols: () -> Map<String, String>, fingerprint: () -> String) {
            val symbols by lazy(symbols)
            val fingerprint by lazy(fingerprint)
        }

        private fun file(library: KotlinLibrary, file: String): FileContracts = files.computeIfAbsent(library to file) {
            val index = indices.computeIfAbsent(library) {
                it.getFilesWithFqNames().mapIndexed { index, source ->
                    CacheSupport.cacheFileId(source.fqName, source.filePath) to index
                }.toMap()
            }[file]
            if (index == null || library.isCInteropLibrary()) FileContracts({ emptyMap() }, { "" }) else readFile(library, index)
        }

        fun get(library: KotlinLibrary, file: String, signature: String): String? =
                file(library, file).symbols[signature]

        fun fingerprint(library: KotlinLibrary, file: String): String = file(library, file).fingerprint

        private fun readFile(library: KotlinLibrary, index: Int): FileContracts {
            val proto = synchronizedIrRead(library) {
                IrFile.parseFrom(library.irOrFail.irFile(index).codedInputStream, ExtensionRegistryLite.getEmptyRegistry())
            }
            return FileContracts(
                    symbols = {
                        synchronizedIrRead(library) {
                            readSymbols(proto, IrLibraryFileFromBytes(IrKlibBytesSource(library.irOrFail, index)))
                        }
                    },
                    fingerprint = {
                        synchronizedIrRead(library) {
                            val reader = IrLibraryFileFromBytes(IrKlibBytesSource(library.irOrFail, index))
                            CacheExportFingerprint(reader).fingerprint(proto) {
                                SerializedIrFileFingerprint(library, index).toString()
                            }
                        }
                    },
            )
        }

        private fun readSymbols(proto: IrFile, reader: IrLibraryFile): Map<String, String> {
            val contracts = mutableMapOf<String, String>()
            // File annotations can affect generated entry points and calling conventions.
            if (proto.annotationCount == 0) {
                val signatures = IdSignatureDeserializer(reader, null, IrInterningService())
                for (id in proto.declarationIdList) {
                    val declaration = reader.declaration(id)
                    if (!declaration.hasIrFunction()) continue
                    val function = declaration.irFunction
                    val symbol = BinarySymbolData.decode(function.base.base.symbol)
                    // Private/file-local signatures need a file signature and are intentionally unsupported.
                    val key = if (reader.signature(symbol.signatureId).hasPublicSig())
                        signatureKey(signatures.deserializeIdSignature(symbol.signatureId)) else null
                    val contract = ordinaryContract(function, reader, signatures)
                    if (key != null && contract != null) contracts[key] = contract
                }
            }
            return contracts
        }

        internal fun ordinaryContract(function: IrFunction, reader: IrLibraryFile, signatures: IdSignatureDeserializer): String? {
            val base = function.base
            val flags = FunctionFlags.decode(base.base.flags)
            if (flags.isInline || flags.isExternal || flags.isSuspend || flags.isExpect || flags.isFakeOverride ||
                    base.base.annotationCount != 0 || base.typeParameterCount != 0 || base.hasDispatchReceiver() ||
                    base.hasExtensionReceiver() || base.contextParameterCount != 0 || base.hasCompanionExtensionClass() ||
                    function.overriddenCount != 0) return null
            val result = types.contract(BinaryNameAndType.decode(base.nameType).typeIndex, reader, signatures) ?: return null
            val parameters = base.regularParameterList.map { parameterContract(it, reader, signatures) ?: return null }
            return "${base.base.flags}:$result(${parameters.joinToString(",")})".takeIf { it.length <= 16384 }
        }

        private fun parameterContract(parameter: IrValueParameter, reader: IrLibraryFile, signatures: IdSignatureDeserializer): String? {
            if (parameter.base.annotationCount != 0 || parameter.hasDefaultValue() || parameter.hasVarargElementType()) return null
            val nameType = BinaryNameAndType.decode(parameter.nameType)
            val type = types.contract(nameType.typeIndex, reader, signatures) ?: return null
            return "${reader.string(nameType.nameIndex)}:${parameter.base.flags}:$type"
        }
    }

    // Written inside the temporary cache directory and published together with the successful cache binary.
    fun write(path: Path, snapshot: Snapshot) {
        DataOutputStream(Files.newOutputStream(path)).use { output ->
            output.writeInt(VERSION)
            output.writeUTF(snapshot.exportsFingerprint)
            output.writeInt(snapshot.symbols.size)
            snapshot.symbols.forEach { [file, contracts] ->
                output.writeUTF(file.library)
                output.writeUTF(file.file)
                output.writeInt(contracts?.size ?: -1)
                contracts?.forEach { [signature, contract] ->
                    output.writeUTF(signature)
                    output.writeUTF(contract)
                }
            }
        }
    }

    fun read(path: Path): Snapshot? = readUnchecked(path)

    internal fun readUnchecked(path: Path): Snapshot? = try {
        DataInputStream(Files.newInputStream(path)).use { input ->
            if (input.readInt() != VERSION) return null
            val exportsFingerprint = input.readUTF()
            val symbols = mutableMapOf<FileKey, Map<String, String>?>()
            repeat(input.readCount()) {
                val key = FileKey(input.readUTF(), input.readUTF())
                val contractCount = input.readInt()
                val contracts = if (contractCount == -1) null else buildMap<String, String> {
                    require(contractCount in 0..1_000_000)
                    repeat(contractCount) { put(input.readUTF(), input.readUTF()) }
                }
                require(!symbols.containsKey(key))
                symbols[key] = contracts
            }
            require(input.read() == -1)
            Snapshot(symbols, exportsFingerprint)
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun DataInputStream.readCount(): Int = readInt().also { require(it in 0..1_000_000) }
}
