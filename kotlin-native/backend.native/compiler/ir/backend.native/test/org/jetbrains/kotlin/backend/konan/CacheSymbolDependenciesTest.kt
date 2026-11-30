/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.common.serialization.*
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinaryNameAndType
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.common.serialization.proto.*
import org.jetbrains.kotlin.backend.konan.CacheSymbolDependencies.PropagationReason
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.arguments.copyK2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.arguments.parseCommandLineArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.library.isImplicitlyLoadedFromKotlinNativeDistribution
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.loader.KlibLoader
import org.jetbrains.kotlin.library.uniqueName
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CacheSymbolDependenciesTest {
    private val a = CacheSymbolDependencies.FileKey("library", "A.kt")

    @Test
    fun `missing provider cache invalidates cached downstream libraries but not independent ones`() {
        val librariesWithCache = setOf("B", "C", "Independent")
        val libraries = listOf("A", "B", "C", "Independent")
        val graph = mapOf("A" to listOf("B"), "B" to listOf("C"), "C" to listOf("B"))
        assertEquals(setOf("A", "B", "C"), CacheSymbolDependencies.dependentClosure(
                libraries.filterNot { it in librariesWithCache }, graph))
    }

    @Test
    fun `export and function contract loading are independent and memoized`() {
        var symbolsRead = 0
        var exportsRead = 0
        val file = CacheSymbolDependencies.Contracts.FileContracts(
                symbols = { symbolsRead++; mapOf("x" to "Int()") },
                fingerprint = { exportsRead++; "exports-v1:test" },
        )
        repeat(2) { assertEquals("exports-v1:test", file.fingerprint) }
        assertEquals(0, symbolsRead, "Checking exports must not resolve function parameter types")
        assertEquals(1, exportsRead)
        repeat(2) { assertEquals("Int()", file.symbols["x"]) }
        assertEquals(1, symbolsRead)
        assertEquals(1, exportsRead)
    }

    @Test
    fun `unknown symbol uses retain conservative propagation after the provider gate`() {
        val unknown = CacheSymbolDependencies.Snapshot(mapOf(a to null), "external")
        assertTrue(unknown.usesChangedSymbols(a) { error("Use the community file edge") })
        assertTrue(unknown.usesChangedSymbols(a.copy(file = "missing")) { error("Missing observations are conservative") })
    }

    @Test
    fun `changed exports only invalidate the symbols actually used`() {
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(a to mapOf("x" to "Int()")), "external")
        assertFalse(snapshot.usesChangedSymbols(a) { "Int()" })
        assertTrue(snapshot.usesChangedSymbols(a) { "Long()" })
        assertTrue(snapshot.usesChangedSymbols(a) { null })
    }

    @Test
    fun `a caller rejected by one edge is still reachable through another provider`() {
        val graph = mapOf("A" to listOf("B"), "C" to listOf("B"), "B" to listOf("D"))
        val dirty = mutableSetOf<String>()
        val checked = mutableListOf<Pair<String, String>>()
        val propagation = CacheSymbolDependencies.Propagation<String>(dirty) { from, _ ->
            graph[from].orEmpty().filter { to ->
                checked += from to to
                from != "A"
            }
        }
        propagation.invalidate("A")
        assertEquals(setOf("A"), dirty)
        propagation.invalidate("C")
        assertEquals(setOf("A", "B", "C", "D"), dirty)
        assertEquals(listOf("A" to "B", "C" to "B", "B" to "D"), checked)
    }

    @Test
    fun `recompiling a file does not force its unchanged exported symbols dirty`() {
        val dirty = mutableSetOf<String>()
        val graph = mapOf("A" to listOf("B"), "B" to listOf("D"))
        CacheSymbolDependencies.Propagation<String>(dirty) { provider, _ ->
            if (provider == "B") emptyList() else graph[provider].orEmpty()
        }.invalidate("A")
        assertEquals(setOf("A", "B"), dirty)
    }

    @Test
    fun `a root can be revisited after switching to conservative PL invalidation`() {
        val dirty = mutableSetOf<String>()
        val propagation = CacheSymbolDependencies.Propagation<String>(dirty) { provider, reason ->
            if (provider == "A" && reason == PropagationReason.FULL_REBUILD) listOf("B") else emptyList()
        }
        propagation.invalidate("A")
        assertEquals(setOf("A"), dirty)
        propagation.invalidate("A", PropagationReason.FULL_REBUILD)
        assertEquals(setOf("A", "B"), dirty)
    }

    @Test
    fun `a source-only stop is revisited when an inline dependency also changes`() {
        for (roots in listOf(listOf("B", "A"), listOf("A", "B"))) {
            val dirty = mutableSetOf<String>()
            val expanded = mutableListOf<Pair<String, PropagationReason>>()
            val propagation = CacheSymbolDependencies.Propagation<String>(dirty) { provider, reason ->
                expanded += provider to reason
                when {
                    provider == "A" -> listOf("B")
                    provider == "B" && reason == PropagationReason.DEPENDENCY_CHANGE -> listOf("D")
                    else -> emptyList()
                }
            }
            roots.forEach { propagation.invalidate(it) }
            assertEquals(setOf("A", "B", "D"), dirty)
            assertEquals(1, expanded.count { it == "B" to PropagationReason.DEPENDENCY_CHANGE })
        }
    }

    @Test
    fun `cycles and repeated roots only expand a file once per stronger reason`() {
        val dirty = mutableSetOf<String>()
        val expanded = mutableListOf<Pair<String, PropagationReason>>()
        val propagation = CacheSymbolDependencies.Propagation<String>(dirty) { provider, reason ->
            expanded += provider to reason
            listOf(if (provider == "A") "B" else "A")
        }
        repeat(3) { propagation.invalidate("A") }
        assertEquals(setOf("A", "B"), dirty)
        assertEquals(3, expanded.size)
        repeat(3) { propagation.invalidate("A", PropagationReason.FULL_REBUILD) }
        assertEquals(4, expanded.size)
    }

    @Test
    fun `ordinary implementation change does not invalidate other symbols in the file`() {
        val c = CacheSymbolDependencies.Snapshot(mapOf(a to mapOf("y" to "Int()")), "external")
        val b = CacheSymbolDependencies.Snapshot(mapOf(a to mapOf("x" to "Int()")), "external")
        val current = mapOf("x" to "Long()", "y" to "Int()")
        assertTrue(c.matches { _, signature -> current[signature] })
        assertFalse(b.matches { _, signature -> current[signature] })
        assertFalse(b.matches { _, _ -> null }, "Removed symbols invalidate their users")
    }

    @Test
    fun `unknown use retains the conservative file edge`() {
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(a to null), "external")
        assertFalse(snapshot.covers(a))
        assertFalse(snapshot.covers(a.copy(file = "B.kt")))
    }

    @Test
    fun `corrupt sidecar is null rather than an error signal`(@TempDir directory: Path) {
        val path = directory.resolve(CacheSymbolDependencies.FILE_NAME)
        val snapshot = CacheSymbolDependencies.Snapshot(mapOf(a to mapOf("x" to "Int()")), "exports-v1:test")
        CacheSymbolDependencies.write(path, snapshot)
        Files.write(path, Files.readAllBytes(path).copyOf(4))
        assertNull(CacheSymbolDependencies.readUnchecked(path))
    }

    @Test
    fun `sidecar roundtrip and interrupted writes`(@TempDir directory: Path) {
        val path = directory.resolve("deps")
        assertNull(CacheSymbolDependencies.read(path))
        val snapshot = CacheSymbolDependencies.Snapshot(
                mapOf(a to mapOf("x" to "Int()"), a.copy(file = "B.kt") to null), "exports")
        CacheSymbolDependencies.write(path, snapshot)
        assertEquals(snapshot, CacheSymbolDependencies.read(path))
        val bytes = Files.readAllBytes(path)
        Files.write(path, bytes.copyOf(bytes.size - 1))
        assertNull(CacheSymbolDependencies.read(path))
        Files.write(path, byteArrayOf(0, 0, 0, 99))
        assertNull(CacheSymbolDependencies.read(path))
    }

    @Test
    fun `enablement is isolated to OHOS`() {
        assertTrue(CacheSymbolDependencies.isEnabled(KonanTarget.OHOS_ARM64, true))
        assertTrue(CacheSymbolDependencies.isEnabled(KonanTarget.OHOS_X64, true))
        assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.OHOS_ARM64, false))
        assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.OHOS_X64, false))
        assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.IOS_ARM64, true))
        assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.IOS_X64, true))
        assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.IOS_SIMULATOR_ARM64, true))
    }

    @Test
    fun `standalone escape hatch is parsed and disables symbol invalidation on both OHOS targets`() {
        for (suffix in listOf(null, "", "=true", "=false")) {
            val enabled = suffix != "=false"
            val arguments = K2NativeCompilerArguments()
            parseCommandLineArguments(suffix?.let { listOf("-Xic-symbol-cache-enabled$it") } ?: emptyList(), arguments)
            assertNull(arguments.errors)
            assertEquals(enabled, arguments.icSymbolCacheEnabled)
            assertEquals(enabled, copyK2NativeCompilerArguments(arguments, K2NativeCompilerArguments()).icSymbolCacheEnabled)
            for (target in listOf(KonanTarget.OHOS_ARM64, KonanTarget.OHOS_X64)) {
                assertEquals(enabled, CacheSymbolDependencies.isEnabled(target, true, arguments.icSymbolCacheEnabled))
                assertFalse(CacheSymbolDependencies.isEnabled(target, false, enabled))
            }
            assertFalse(CacheSymbolDependencies.isEnabled(KonanTarget.IOS_ARM64, true, enabled))
        }
    }

    @Test
    fun `escape hatch controls cache analysis and is forwarded to cache child compilations`() {
        val disposable = Disposer.newDisposable()
        try {
            val project = MockProject(null, disposable)
            for (target in listOf(KonanTarget.OHOS_ARM64, KonanTarget.IOS_ARM64)) {
                for (suffix in listOf(null, "", "=true", "=false")) {
                    val enabled = suffix != "=false"
                    val arguments = K2NativeCompilerArguments().apply {
                        kotlinHome = findKonanHome()
                        this.target = target.name
                        produce = "library"
                        nostdlib = true
                        nodefaultlibs = true
                        parseCommandLineArguments(suffix?.let { listOf("-Xic-symbol-cache-enabled$it") } ?: emptyList(), this)
                    }
                    val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                        phaseConfig = PhaseConfig()
                        languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                        setupFromArguments(arguments)
                        put(CommonConfigurationKeys.INCREMENTAL_COMPILATION, true)
                    }
                    val config = NativeSecondStageCompilationConfig(project, configuration)
                    val expected = target == KonanTarget.OHOS_ARM64 && enabled
                    assertEquals(expected, config.useSymbolCache)
                    assertEquals(if (target == KonanTarget.OHOS_ARM64) expected else null, config.cacheInvalidationMode)
                    val child = CompilerConfiguration.create(messageCollector = MessageCollector.NONE)
                    child.setupCommonOptionsForCaches(config)
                    assertEquals(enabled, child.get(NativeConfigurationKeys.IC_SYMBOL_CACHE_ENABLED))
                }
            }
        } finally {
            Disposer.dispose(disposable)
        }
    }

    @Test
    fun `cache metadata distinguishes symbol legacy and unknown invalidation modes`() {
        for (mode in listOf(true, false, null)) {
            val fingerprint = FingerprintHash.fromString("0.0")!!
            val metadata = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata(
                    fingerprint, KonanTarget.MACOS_ARM64, KonanTarget.OHOS_ARM64, "compiler", null, fingerprint,
                    icSymbolCache = mode)
            val output = java.io.StringWriter()
            org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.serialize(output, metadata)
            fun read(text: String) = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer
                    .deserialize(java.io.StringReader(text)).icSymbolCache
            assertEquals(mode, read(output.toString()))
            val legacy = output.toString().lineSequence().filterNot { it.startsWith("icSymbolCache=") }.joinToString("\n")
            assertNull(read(legacy))
            assertNull(read("$legacy\nicSymbolCache=invalid\n"))
        }
    }

    private fun library(path: Path, name: String, dependencies: String = ""): KotlinLibrary {
        val manifest = Files.createDirectories(path.resolve("default")).resolve("manifest")
        Files.write(manifest, "unique_name=$name\nabi_version=2.2.0\nbuiltins_platform=NATIVE\ndepends=$dependencies\n".toByteArray())
        return KlibLoader { libraryPaths(path) }.load().librariesStdlibFirst.single()
    }

    @Test
    fun `monolithic export summaries avoid content invalidation and malformed summaries fall back`(@TempDir directory: Path) {
        val external = library(directory.resolve("external"), "external")
        val libraries = mapOf(external.uniqueName to external)
        val summary = "library-contract-v1:" + "a".repeat(64)
        fun fingerprint(value: String?) = CacheLibraryContracts.dependenciesFingerprint(listOf(external), { value }) {
            CacheLibraryContracts.contentDependenciesFingerprint(it, libraries, { false }, mutableMapOf())
        }
        val abi = fingerprint(summary)
        val content = fingerprint(null)
        assertNotEquals(abi, content)
        assertEquals(content, fingerprint("malformed"))
        Files.write(directory.resolve("external/content"), "implementation changed".toByteArray())
        assertEquals(abi, fingerprint(summary))
        assertNotEquals(content, fingerprint(null))
        assertNotEquals(abi, fingerprint("library-contract-v1:" + "b".repeat(64)))
    }

    @Test
    fun `cache metadata accepts old records and persists monolithic export summaries`() {
        val fingerprint = FingerprintHash.fromString("0.0")!!
        val metadata = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadata(
                fingerprint, KonanTarget.MACOS_ARM64, KonanTarget.OHOS_ARM64, "compiler", null, fingerprint,
                "library-contract-v1:" + "a".repeat(64))
        val output = java.io.StringWriter()
        org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.serialize(output, metadata)
        val restored = org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.deserialize(java.io.StringReader(output.toString()))
        assertEquals(metadata.exportsFingerprint, restored.exportsFingerprint)
        assertEquals(metadata.dependenciesFingerprint, restored.dependenciesFingerprint)
        val legacy = output.toString().lineSequence().filterNot { it.startsWith("exportsFingerprint=") }.joinToString("\n")
        assertNull(org.jetbrains.kotlin.backend.konan.serialization.CacheMetadataSerializer.deserialize(java.io.StringReader(legacy)).exportsFingerprint)
    }

    @Test
    fun `missing and malformed library export metadata use the conservative fallback`(@TempDir directory: Path) {
        val path = directory.resolve("metadata.properties")
        assertNull(CacheLibraryContracts.readMetadata(path))
        Files.write(path, "exportsFingerprint=malformed\n".toByteArray())
        assertNull(CacheLibraryContracts.readMetadata(path))
        val summary = "library-contract-v1:" + "a".repeat(64)
        Files.write(path, "exportsFingerprint=$summary\n".toByteArray())
        assertEquals(summary, CacheLibraryContracts.readMetadata(path))
    }

    @Test
    fun `bitcode file dependencies define the snapshot and missing uses remain conservative`(@TempDir directory: Path) {
        val provider = library(directory.resolve("provider"), "library")
        val missing = a.copy(file = "missing")
        val unused = a.copy(file = "unused")
        val dependencies = listOf(DependenciesTracker.ResolvedDependency.certainFiles(provider, listOf(
                DependenciesTracker.FileDependency(a.file, false),
                DependenciesTracker.FileDependency(missing.file, false))))
        val symbols = CacheSymbolDependencies.reconcile(dependencies, mapOf(
                a to mapOf("x" to "Int()"), unused to mapOf("y" to "Int()")))
        assertEquals(setOf(a, missing), symbols.keys)
        assertNotNull(symbols[a])
        assertNull(symbols[missing])
        val weak = dependencies + DependenciesTracker.ResolvedDependency.certainFiles(provider,
                listOf(DependenciesTracker.FileDependency(a.file, true)))
        assertNull(CacheSymbolDependencies.reconcile(weak, symbols)[a])
    }

    @Test
    fun `content fingerprints are independent of parent and child loading modes`(@TempDir directory: Path) {
        val distributionKlib = directory.resolve("dist/klib")
        val platform = library(distributionKlib.resolve("platform/ohos_arm64/platform.test"), "platform.test")
        val external = library(directory.resolve("external"), "external", platform.uniqueName)
        val libraries = listOf(platform, external).associateBy { it.uniqueName }
        fun fingerprint(dependency: KotlinLibrary): String {
            val distribution = CacheSymbolDependencies.DistributionLibraries(distributionKlib)
            return CacheLibraryContracts.contentDependenciesFingerprint(
                    dependency, libraries, { it in distribution }, mutableMapOf()).toString()
        }

        platform.isImplicitlyLoadedFromKotlinNativeDistribution = true
        val direct = fingerprint(platform)
        val transitive = fingerprint(external)
        platform.isImplicitlyLoadedFromKotlinNativeDistribution = false
        assertEquals(direct, fingerprint(platform))
        assertEquals(transitive, fingerprint(external), "Platform dependencies must be excluded in both compilations")

        Files.write(distributionKlib.resolve("platform/ohos_arm64/platform.test/content"), "changed platform".toByteArray())
        assertEquals(transitive, fingerprint(external), "Compiler fingerprint tracks distribution changes separately")
        Files.write(directory.resolve("external/content"), "changed dependency".toByteArray())
        assertNotEquals(transitive, fingerprint(external), "External dependency changes must still invalidate the file")
    }

    @Test
    fun `content fingerprints retain the owner and project dependencies`(@TempDir directory: Path) {
        val provider = library(directory.resolve("provider"), "provider")
        val consumer = library(directory.resolve("consumer"), "consumer", provider.uniqueName)
        val libraries = listOf(provider, consumer).associateBy { it.uniqueName }
        fun fingerprint() = CacheLibraryContracts.contentDependenciesFingerprint(consumer, libraries, { false }, mutableMapOf())
        val initial = fingerprint()
        Files.write(directory.resolve("provider/content"), "changed project dependency".toByteArray())
        val changed = fingerprint()
        assertNotEquals(initial, changed)
        Files.write(directory.resolve("consumer/content"), "changed PL owner".toByteArray())
        assertNotEquals(changed, fingerprint())
    }

    @Test
    fun `distribution identity respects path boundaries and symlinks`(@TempDir directory: Path) {
        val root = Files.createDirectories(directory.resolve("dist/klib"))
        val platform = library(root.resolve("platform/test"), "platform.test")
        val external = library(directory.resolve("dist/klib-other/external"), "external")
        val alias = Files.createSymbolicLink(directory.resolve("dist-alias"), root)
        val distribution = CacheSymbolDependencies.DistributionLibraries(alias)
        assertTrue(platform in distribution)
        assertFalse(external in distribution, "A matching string prefix does not make a library part of the distribution")
        external.isImplicitlyLoadedFromKotlinNativeDistribution = true
        assertFalse(external in distribution, "Loading context must not hide external dependency changes")
    }

    private open class Reader(private val offset: Int, private val signatureDebugInfo: Int? = null) : IrLibraryFile() {
        override fun string(index: Int) = when (index - offset) { 0 -> "kotlin"; 1 -> "Int"; 2 -> "parameter"; else -> error("Unexpected string") }
        override fun type(index: Int): IrType = IrType.newBuilder().setSimple(IrSimpleType.newBuilder()
                .setClassifier(BinarySymbolData.encode(BinarySymbolData.SymbolKind.CLASS_SYMBOL, offset))).build()
        override fun signature(index: Int): IdSignature = IdSignature.newBuilder().setPublicSig(CommonIdSignature.newBuilder()
                .addPackageFqName(offset).addDeclarationFqName(offset + 1)
                .apply { signatureDebugInfo?.let { setDebugInfo(it) } }).build()
        override fun declaration(index: Int): IrDeclaration = error("Not needed")
        override fun expressionBody(index: Int): IrExpression = error("Bodies must not be read")
        override fun statementBody(index: Int): IrStatement = error("Bodies must not be read")
        override fun debugInfo(index: Int): String? = null
        override fun fileEntry(index: Int): FileEntry? = null
    }

    private fun function(offset: Int, body: Int, inline: Boolean = false, default: Boolean = false): IrFunction {
        val base = IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(offset)
        val parameter = IrValueParameter.newBuilder().setBase(base)
                .setNameType(BinaryNameAndType.encode(offset + 2, offset))
        if (default) parameter.defaultValue = body
        return IrFunction.newBuilder().setBase(IrFunctionBase.newBuilder().setBase(base.clone().setFlags(
                if (inline) IrFlags.IS_INLINE.toFlags(true).toLong() else 0))
                .setNameType(BinaryNameAndType.encode(offset, offset)).addRegularParameter(parameter).setBody(body)).build()
    }

    private fun contract(offset: Int, body: Int, inline: Boolean = false, default: Boolean = false): String? {
        val reader = Reader(offset)
        return CacheSymbolDependencies.Contracts().ordinaryContract(function(offset, body, inline, default), reader,
                IdSignatureDeserializer(reader, null, IrInterningService()))
    }

    @Test
    fun `contract excludes bodies and normalizes serialized table indices`() {
        assertNotNull(contract(0, 1))
        assertEquals(contract(0, 1), contract(100, 999))
    }

    @Test
    fun `inline bodies and default arguments require conservative tracking`() {
        assertNull(contract(0, 1, inline = true))
        assertNull(contract(0, 1, default = true))
    }

    private fun exportFingerprint(
            offset: Int = 0, body: Int = 1, inline: Boolean = false, default: Boolean = false,
            retainedValue: Int = 7, initializerValue: Int = 7, classFlags: Long = 0, propertyFlags: Long = 0,
            localHelper: Boolean = false, initializerText: String? = null,
            retainedCoordinates: Long? = null, fullFile: String? = null,
            signatureDebugInfo: Int? = null, lineStarts: List<Int> = listOf(0),
            getter: Boolean = false, setter: Boolean = false,
    ): String {
        val base = IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(offset).setGlobalCoordinates(body.toLong())
        val klass = IrClass.newBuilder().setBase(base.clone().setFlags(classFlags)).setName(offset + 1)
                .setThisReceiver(IrValueParameter.newBuilder().setBase(base.clone().setSymbol(
                        BinarySymbolData.encode(BinarySymbolData.SymbolKind.RECEIVER_PARAMETER_SYMBOL, offset + 7)))
                        .setNameType(BinaryNameAndType.encode(offset + 2, offset)))
        val property = IrProperty.newBuilder().setBase(base.clone().setFlags(propertyFlags)).setName(offset + 2)
                .setBackingField(IrField.newBuilder().setBase(base).setNameType(BinaryNameAndType.encode(offset + 2, offset))
                        .setInitializer(4))
        if (getter) property.setGetter(function(offset, body))
        if (setter) property.setSetter(function(offset, body))
        val declarations = listOf(
                IrDeclaration.newBuilder().setIrFunction(function(offset, body, inline, default)).build(),
                IrDeclaration.newBuilder().setIrClass(klass).build(),
                IrDeclaration.newBuilder().setIrProperty(property).build(),
        )
        val reader = object : Reader(offset, signatureDebugInfo) {
            override fun declaration(index: Int) = declarations[index - offset]
            override fun string(index: Int): String = if (index == offset + 3) initializerText!! else super.string(index)
            override fun signature(index: Int): IdSignature = if (index == offset + 7)
                IdSignature.newBuilder().setScopedLocalSig(body).build() else super.signature(index)
            override fun expressionBody(index: Int): IrExpression = IrExpression.newBuilder().setType(offset)
                    .setOpConst(if (index == 4 && initializerText != null) IrConst.newBuilder().setString(offset + 3)
                    else IrConst.newBuilder().setInt(if (index == 4) initializerValue else retainedValue)).build()
            override fun statementBody(index: Int): IrStatement = if (localHelper && index == body) {
                IrStatement.newBuilder().setBlockBody(IrBlockBody.newBuilder().addStatement(
                        IrStatement.newBuilder().setDeclaration(IrDeclaration.newBuilder()
                                .setIrFunction(function(offset, body + 1))))).build()
            } else {
                check(inline || default || localHelper || getter || setter) { "Ordinary function bodies must not be read" }
                IrStatement.newBuilder().setExpression(expressionBody(index)).apply {
                    retainedCoordinates?.let { setGlobalCoordinates(it) }
                }.build()
            }
        }
        val file = IrFile.newBuilder().addAllDeclarationId((offset..offset + 2).toList()).addFqName(offset)
                .setFileEntry(FileEntry.newBuilder().setNameOld("file.kt").addAllLineStartOffset(lineStarts)).build()
        return CacheExportFingerprint(reader).fingerprint(file) {
            fullFile ?: error("All these declarations must be described structurally")
        }
    }

    @Test
    fun `mixed class property and function exports exclude ordinary bodies and table offsets`() {
        assertEquals(exportFingerprint(body = 1), exportFingerprint(offset = 100, body = 999))
        assertTrue(exportFingerprint().startsWith("exports-v1:"))
    }

    @Test
    fun `property accessor bodies invalidate exports but ordinary implementations do not`() {
        assertEquals(exportFingerprint(retainedValue = 1), exportFingerprint(retainedValue = 42))
        assertNotEquals(exportFingerprint(getter = true, retainedValue = 1),
                exportFingerprint(getter = true, retainedValue = 42))
        assertNotEquals(exportFingerprint(setter = true, retainedValue = 1),
                exportFingerprint(setter = true, retainedValue = 42))
        assertEquals(exportFingerprint(getter = true), exportFingerprint(offset = 100, body = 999, getter = true))
        assertNotEquals(exportFingerprint(getter = true, localHelper = true, retainedValue = 1),
                exportFingerprint(getter = true, localHelper = true, retainedValue = 42))
    }

    @Test
    fun `signature debug info does not force the whole file fallback`() {
        assertEquals(exportFingerprint(), exportFingerprint(signatureDebugInfo = 3))
        assertEquals(exportFingerprint(inline = true), exportFingerprint(inline = true, signatureDebugInfo = 3))
    }

    @Test
    fun `class property inline default and initializer changes participate in exports`() {
        assertNotEquals(exportFingerprint(), exportFingerprint(classFlags = 1))
        assertNotEquals(exportFingerprint(), exportFingerprint(propertyFlags = 1))
        assertNotEquals(exportFingerprint(), exportFingerprint(initializerValue = 8))
        assertNotEquals(exportFingerprint(inline = true), exportFingerprint(inline = true, retainedValue = 8))
        assertNotEquals(exportFingerprint(default = true), exportFingerprint(default = true, retainedValue = 8))
    }

    @Test
    fun `non inline local helper bodies inside inline bodies remain included`() {
        assertNotEquals(exportFingerprint(inline = true, localHelper = true),
                exportFingerprint(inline = true, localHelper = true, retainedValue = 8))
    }

    @Test
    fun `only inline bodies retain debug coordinates and the file line table`() {
        val inline = exportFingerprint(inline = true, retainedCoordinates = 11)
        assertTrue(inline.startsWith("exports-v1:"))
        assertNotEquals(inline, exportFingerprint(inline = true, retainedCoordinates = 12))
        assertNotEquals(inline, exportFingerprint(inline = true, retainedCoordinates = 11, lineStarts = listOf(0, 5)))
        assertEquals(exportFingerprint(retainedCoordinates = 11), exportFingerprint(retainedCoordinates = 12))
        assertEquals(exportFingerprint(), exportFingerprint(lineStarts = listOf(0, 5)))
        assertEquals(exportFingerprint(default = true, retainedCoordinates = 11),
                exportFingerprint(default = true, retainedCoordinates = 12, lineStarts = listOf(0, 5)))
    }

    @Test
    fun `unknown serialized fields use the whole file fallback`() {
        // Field 99, varint 1. Preserved by protobuf, but absent from the recognized IR schema.
        val file = IrFile.parseFrom(byteArrayOf(0x98.toByte(), 0x06, 0x01))
        assertEquals("content-v1:full", CacheExportFingerprint(Reader(0)).fingerprint(file) { "full" })
    }

    @Test
    fun `string constants retain unpaired surrogate code points`() {
        assertNotEquals(exportFingerprint(initializerText = "\uD800"), exportFingerprint(initializerText = "\uD801"))
    }

    @Test
    fun `renumbering local symbols preserves which parameter a retained body reads`() {
        fun fingerprint(counter: Int, selectedParameter: Int): String {
            fun symbol(index: Int) = BinarySymbolData.encode(BinarySymbolData.SymbolKind.VALUE_PARAMETER_SYMBOL, index)
            val base = IrDeclarationBase.newBuilder().setSymbol(0).setOriginName(0)
            val function = IrFunctionBase.newBuilder().setBase(base.clone().setFlags(IrFlags.IS_INLINE.toFlags(true).toLong()))
                    .setNameType(BinaryNameAndType.encode(2, 0)).setBody(0)
            for (index in 1..2) {
                function.addRegularParameter(IrValueParameter.newBuilder().setBase(base.clone().setSymbol(symbol(index)))
                        .setNameType(BinaryNameAndType.encode(index, 0)))
            }
            val reader = object : Reader(0) {
                override fun declaration(index: Int) = IrDeclaration.newBuilder()
                        .setIrFunction(IrFunction.newBuilder().setBase(function)).build()
                override fun signature(index: Int): IdSignature = if (index in 1..2)
                    IdSignature.newBuilder().setScopedLocalSig(counter + index).build() else super.signature(index)
                override fun statementBody(index: Int) = IrStatement.newBuilder().setExpression(IrExpression.newBuilder()
                        .setType(0).setOpGetValue(IrGetValue.newBuilder().setSymbol(symbol(selectedParameter)))).build()
            }
            return CacheExportFingerprint(reader).fingerprint(IrFile.newBuilder().addDeclarationId(0).build()) {
                error("Local symbols must be normalized")
            }
        }
        assertEquals(fingerprint(0, 1), fingerprint(100, 1))
        assertNotEquals(fingerprint(0, 1), fingerprint(0, 2))
    }
}
