/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.AbstractKtSourceElement
import org.jetbrains.kotlin.backend.common.linkage.partial.createPartialLinkageSupportForLinker
import org.jetbrains.kotlin.backend.common.linkage.partial.createPartialLinkageSupportForLowerings
import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageCase
import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageIssueSignificance
import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageSources
import org.jetbrains.kotlin.backend.common.linkage.partial.PartialLinkageSupportForLowerings
import org.jetbrains.kotlin.backend.common.overrides.FileLocalAwareLinker
import org.jetbrains.kotlin.backend.common.overrides.IrLinkerFakeOverrideProvider
import org.jetbrains.kotlin.backend.common.serialization.CompatibilityMode
import org.jetbrains.kotlin.backend.konan.serialization.KonanManglerIr
import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.config.PartialLinkageConfig
import org.jetbrains.kotlin.config.PartialLinkageLogLevel
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.diagnostics.KtSourcelessDiagnosticFactory
import org.jetbrains.kotlin.ir.IrDiagnosticReporter
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.declarations.buildClass
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFileImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrCallImpl
import org.jetbrains.kotlin.ir.symbols.IrPropertySymbol
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.impl.IrClassSymbolImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrFileSymbolImpl
import org.jetbrains.kotlin.ir.types.impl.IrSimpleTypeImpl
import org.jetbrains.kotlin.ir.util.IdSignature
import org.jetbrains.kotlin.ir.util.NaiveSourceBasedFileEntryImpl
import org.jetbrains.kotlin.ir.util.SymbolTable
import org.jetbrains.kotlin.ir.util.createThisReceiverParameter
import org.jetbrains.kotlin.ir.util.defaultType
import org.jetbrains.kotlin.library.KotlinAbiVersion
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CachePartialLinkageTest {
    @Test
    fun `successful full rebuild prunes deleted PL files only`(@TempDir directory: Path) {
        val deleted = Files.createDirectories(directory.resolve("Old/bin"))
        Files.createFile(deleted.resolve(CachePartialLinkage.MARKER_FILE))
        val current = Files.createDirectories(directory.resolve("Current/bin"))
        val archive = Files.write(current.resolve("libCurrent.a"), byteArrayOf(1, 2, 3))
        val metadata = Files.write(directory.resolve("notes.txt"), byteArrayOf(7))
        assertTrue(CachePartialLinkage.hasMarker(directory))
        CachePartialLinkage.pruneRemovedFiles(directory, setOf("Current"))
        assertFalse(Files.exists(directory.resolve("Old")))
        assertFalse(CachePartialLinkage.hasMarker(directory))
        assertTrue(Files.exists(archive))
        assertTrue(Files.exists(metadata))
    }
    private val silentReporter = object : IrDiagnosticReporter {
        override val hasErrors = false
        override fun report(factory: KtSourcelessDiagnosticFactory, message: String, location: CompilerMessageSourceLocation?) {}
        override fun at(irDeclaration: IrDeclaration): IrDiagnosticReporter.IrDiagnosticContext = error("Not used")
        override fun at(irElement: IrElement, containingIrFile: IrFile): IrDiagnosticReporter.IrDiagnosticContext = error("Not used")
        override fun at(irElement: IrElement, containingIrDeclaration: IrDeclaration): IrDiagnosticReporter.IrDiagnosticContext = error("Not used")
        override fun at(sourceElement: AbstractKtSourceElement?, irElement: IrElement, containingFile: IrFile): IrDiagnosticReporter.IrDiagnosticContext = error("Not used")
    }

    @Test
    fun `minor lowering PL marks cache without a linker repair or runtime throw`() =
        assertLoweringRepairDetected(PartialLinkageIssueSignificance.MINOR)

    @Test
    fun `major lowering PL marks cache without a linker repair`() =
        assertLoweringRepairDetected(PartialLinkageIssueSignificance.MAJOR)

    private fun assertLoweringRepairDetected(significance: PartialLinkageIssueSignificance) {
        val fixture = RepairFixture()
        val lowerings = createPartialLinkageSupportForLowerings(PartialLinkageConfig(PartialLinkageLogLevel.WARNING), silentReporter)
        val linkage = CachePartialLinkage(fixture.support, lowerings)
        assertFalse(linkage.linkerDetected)
        assertFalse(linkage.loweringDetected)
        assertFalse(linkage.detected)

        val function = fixture.function("value").apply { isSuspend = true }
        val call = IrCallImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, function.returnType, function.symbol)
        lowerings.renderAndLogLinkageError(PartialLinkageCase.SuspendableFunctionCallWithoutCoroutineContext(call),
            call, PartialLinkageSources.File.IrBased(fixture.consumer), significance)

        assertFalse(linkage.linkerDetected)
        assertTrue(linkage.loweringDetected)
        assertTrue(linkage.detected)
    }

    private inner class RepairFixture {
        val diagnostics = mutableListOf<KtSourcelessDiagnosticFactory>()
        private val factory = IrFactoryImpl
        private val stdlib = file("stdlib")
        val consumer = file("consumer")
        val anyClass = clazz(stdlib, "Any")
        private val nothingClass = clazz(stdlib, "Nothing")
        private val unitClass = clazz(stdlib, "Unit")
        val symbolTable = SymbolTable(null, factory)
        val support = createPartialLinkageSupportForLinker(
            PartialLinkageConfig(PartialLinkageLogLevel.WARNING), factory, anyClass.symbol, nothingClass.symbol,
            object : IrDiagnosticReporter by silentReporter {
                override fun report(factory: KtSourcelessDiagnosticFactory, message: String, location: CompilerMessageSourceLocation?) {
                    diagnostics += factory
                }
            }
        )

        private fun file(name: String): IrFile {
            val descriptor = ModuleDescriptorImpl(Name.special("<$name>"), LockBasedStorageManager(name), DefaultBuiltIns.Instance)
            val module = IrModuleFragmentImpl(descriptor)
            return IrFileImpl(NaiveSourceBasedFileEntryImpl("$name.kt"), IrFileSymbolImpl(), FqName(name), module)
                .also { module.files += it }
        }

        fun clazz(file: IrFile, name: String): IrClass = factory.buildClass { this.name = Name.identifier(name) }.apply {
            parent = file
            createThisReceiverParameter()
            file.declarations += this
        }

        fun function(name: String) = factory.buildFun {
            this.name = Name.identifier(name)
            returnType = unitClass.defaultType
        }.apply { parent = consumer; consumer.declarations += this }

        fun missingType() = IrSimpleTypeImpl(
            IrClassSymbolImpl(null, IdSignature.CommonSignature("api", "Missing", null, 0L, description = null)),
            hasQuestionMark = true, arguments = emptyList(), annotations = emptyList()
        )

        fun preprocess(clazz: IrClass) {
            val linker = object : FileLocalAwareLinker {
                override fun tryReferencingSimpleFunctionByLocalSignature(file: IrFile?, idSignature: IdSignature): IrSimpleFunctionSymbol? = null
                override fun tryReferencingPropertyByLocalSignature(file: IrFile?, idSignature: IdSignature): IrPropertySymbol? = null
            }
            val overrides = IrLinkerFakeOverrideProvider(linker, symbolTable, KonanManglerIr, emptyMap(), support)
            overrides.fakeOverrideCandidates[clazz] = CompatibilityMode(KotlinAbiVersion.CURRENT)
            support.exploreClassifiers(overrides)
            support.preprocessBeforeFakeOverridesBuilding(symbolTable, overrides)
        }
    }

    @Test
    fun `invalid inheritance repair is recorded before declaration patching`() {
        val fixture = RepairFixture()
        val parent = fixture.clazz(fixture.consumer, "FinalParent")
        val child = fixture.clazz(fixture.consumer, "Child").apply { superTypes = listOf(parent.defaultType) }

        fixture.preprocess(child)

        assertEquals(listOf(fixture.anyClass.defaultType), child.superTypes)
        assertTrue(fixture.support.hasPatchedIr)
        assertTrue(fixture.support.collectAllStubbedSymbols().isEmpty())
        assertTrue(fixture.diagnostics.isEmpty())
        val linkage = CachePartialLinkage(fixture.support, PartialLinkageSupportForLowerings.DISABLED)
        assertTrue(linkage.linkerDetected)
        assertFalse(linkage.loweringDetected)
        assertTrue(linkage.detected)
    }

    @Test
    fun `inheritance repair due to missing classifier is recorded without a diagnostic`() {
        val fixture = RepairFixture()
        val child = fixture.clazz(fixture.consumer, "Child").apply { superTypes = listOf(fixture.missingType()) }

        fixture.preprocess(child)

        assertEquals(listOf(fixture.anyClass.defaultType), child.superTypes)
        assertTrue(fixture.support.hasPatchedIr)
        assertTrue(fixture.diagnostics.isEmpty())
    }

    @Test
    fun `marker covers per-file and monolithic cache layouts`(@TempDir directory: Path) {
        assertFalse(CachePartialLinkage.hasMarker(directory))
        val marker = Files.createFile(Files.createDirectories(directory.resolve("file/bin"))
                .resolve(CachePartialLinkage.MARKER_FILE))
        assertTrue(CachePartialLinkage.hasMarker(directory))
        Files.delete(marker)
        assertFalse(CachePartialLinkage.hasMarker(directory))
        Files.createFile(Files.createDirectories(directory.resolve("bin")).resolve(CachePartialLinkage.MARKER_FILE))
        assertTrue(CachePartialLinkage.hasMarker(directory))
    }
}
