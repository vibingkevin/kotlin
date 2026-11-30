/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.backend.konan.lower.originalConstructor
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Validates that [CoverageRegionCollector] produces regions for representative Kotlin syntax.
 *
 * Requires a usable Kotlin/Native dist ([findKonanHome]) and host target enabled.
 * Skipped in environments without Native (e.g. pure JVM CI slice).
 */
class CoverageRegionCollectorSyntaxTest {

    @Test
    fun delegatedLazyInitializer_isRetainedWithoutAccessingProperty() {
        val source = "class LazyHolder {\n val value: Int by lazy { 42 }\n}\n"
        val module = requireNotNull(CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)) {
            "The delegated-property regression requires a usable local Native distribution"
        }
        val klass = module.files.flatMap { it.declarations }.filterIsInstance<IrClass>()
                .single { it.name.asString() == "LazyHolder" }
        val property = klass.declarations.filterIsInstance<IrProperty>().single { it.name.asString() == "value" }
        val getter = requireNotNull(property.getter)
        val initializer = requireNotNull(property.backingField?.initializer).expression
        assertEquals(IrDeclarationOrigin.DELEGATED_PROPERTY_ACCESSOR, getter.origin)
        assertTrue(initializer.startOffset < getter.endOffset && initializer.endOffset > getter.startOffset,
                "Verify real frontend offsets overlap: accessor and delegate initialization")
        val original = klass.declarations.filterIsInstance<IrConstructor>().single { it.isPrimary }
        // The frontend test stops before Native lowering. Move the actual delegate
        // expression into a lowered constructor fixture, as initializer lowering does.
        val lowered = IrFactoryImpl.buildFun {
            name = Name.special("<init>")
            returnType = original.returnType
            startOffset = original.startOffset
            endOffset = original.endOffset
        }.apply {
            parent = klass
            originalConstructor = original
            body = IrFactoryImpl.createBlockBody(original.startOffset, original.endOffset).apply {
                statements.add(initializer)
            }
        }
        klass.declarations.add(lowered)
        val regions = requireNotNull(CoverageRegionCollectorTesting.findLoweredConstructorRegions(
                CoverageRegionCollectorTesting.collectRegions(module), "LazyHolder"))
        assertTrue(initializer in regions.regions,
                "Constructing the delegate executes even when its lazy property is never read")
    }

    @Test
    fun selectedCoverageLibrary_loadsUnreferencedFunctionsWithoutTestOnlyEnqueue() {
        val module = requireNotNull(CoverageRegionIrTestCompiler.tryCompileSourceToIr(
                "fun libraryEntry(): Int = 1\nfun libraryNeverCalled(): Int = 99\n",
                coverCompiledLibrary = true,
        )) { "The selected-library linkage regression requires a usable local Native distribution" }
        val regions = CoverageRegionCollectorTesting.collectRegions(module)
        val uncalled = requireNotNull(CoverageRegionCollectorTesting.findFunctionRegions(regions, "libraryNeverCalled")) {
            "Explicit KLIB coverage must include unreferenced declarations in its denominator"
        }
        assertTrue(uncalled.counterCount > 0)
    }

    @Test
    fun manifest_listsAllCollectorRoutesUsedByTests() {
        assertEquals(
            setOf(CoverageCollectorRoute.DIRECT_IR_VISITOR, CoverageCollectorRoute.LOWERED_IR, CoverageCollectorRoute.INLINE_EXPANSION),
            CoverageRegionSyntaxFeature.entries.map { it.collectorRoute }.toSet(),
        )
    }

    @Test
    fun syntaxFeaturesFile_collectsRegionsForWhenAndWhile() {
        assumeTrue(HostManager().isEnabled(HostManager.host), "Host Native target disabled")

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null, "Konan frontend/link not available (missing dist or analysis failed)")

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        assertTrue(
            CoverageRegionCollectorTesting.totalRegionCount(fileRegions) > 0,
            "Expected at least one coverage region",
        )
        fileRegions.flatMap { it.functions }.forEach { function ->
            function.regions.values.forEach { region ->
                assertTrue(
                    region.startLineAndColumn.first < region.endLineAndColumn.first ||
                        region.startLineAndColumn.first == region.endLineAndColumn.first &&
                        region.startLineAndColumn.second <= region.endLineAndColumn.second,
                    "Coverage region must have ordered source locations: $region",
                )
            }
        }

        val whenRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "whenFeature")
        assertNotNull(whenRegions, "whenFeature should be collected")
        assertTrue(whenRegions!!.branches.isNotEmpty(), "when conditions should have branch counter pairs")
        assertTrue(
            whenRegions.regions.isNotEmpty(),
            "whenFeature should have a source region before Native lowering",
        )
        assertNotEquals(0L, whenRegions.structuralHash, "covmap/instrprof function hash should be computed")
        val whenLines = CoverageRegionCollectorTesting.coveredLinesForFunction(fileRegions, "whenFeature")
        assertTrue(7 in whenLines, "when body should map to its Kotlin source line, got $whenLines")

        val whileRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "whileFeature")
        assertNotNull(whileRegions, "whileFeature should be collected")
        assertEquals(1, whileRegions!!.branches.size, "while condition should have true/false branch counters")
        assertTrue(
            whileRegions.regions.isNotEmpty(),
            "while loop should produce regions",
        )
        val whileLines = CoverageRegionCollectorTesting.coveredLinesForFunction(fileRegions, "whileFeature")
        assertTrue(15 in whileLines, "while condition/body should touch loop line 15, got $whileLines")

        val returnRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "returnFeature")
        assertNotNull(returnRegions, "returnFeature should be collected")

        val ifRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "ifFeature")
        assertNotNull(ifRegions, "ifFeature should be collected")
        assertTrue(ifRegions!!.regions.isNotEmpty(), "if/when lowered branches should produce regions")
    }

    @Test
    fun tryFeature_collectsTryAndCatchRegions() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val tryRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "tryFeature")
        assertNotNull(tryRegions, "tryFeature should be collected")
        assertTrue(tryRegions!!.regions.isNotEmpty(), "try/catch function should have a source region before Native lowering")

        val tryLines = CoverageRegionCollectorTesting.coveredLinesForFunction(fileRegions, "tryFeature")
        assertTrue(37 in tryLines || 38 in tryLines, "try block lines should be covered, got $tryLines")
        assertTrue(tryLines.isNotEmpty(), "try/catch function should retain source locations, got $tryLines")
    }

    @Test
    fun propertyInitAndLocalFunction_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val localOuter = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "localFunFeature")
        assertNotNull(localOuter, "localFunFeature should be collected")

        val localInner = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "localAdd")
        assertNotNull(localInner, "local function should get its own FunctionRegions")
        assertNotEquals(0L, localInner!!.structuralHash, "local functions need a stable instrprof/covmap hash")

        val withInit = irModule.files.flatMap { it.declarations }.filterIsInstance<IrClass>()
            .single { it.name.asString() == "WithInit" }
        assertTrue(withInit.declarations.isNotEmpty(), "property and init declarations should survive KLIB serialization")
        val localLines = CoverageRegionCollectorTesting.coveredLinesForFunction(fileRegions, "localFunFeature")
        assertTrue(59 in localLines || 60 in localLines,
            "local function body or call site should be mapped, got $localLines")

    }

    @Test
    fun secondaryConstructor_isPresentBeforeNativeLowering() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val module = requireNotNull(irModule)
        val withSecondary = module.files.flatMap { it.declarations }.filterIsInstance<IrClass>()
            .single { it.name.asString() == "WithSecondary" }
        assertTrue(
            withSecondary.declarations.filterIsInstance<IrConstructor>().size >= 2,
            "primary and secondary constructors should both be present before ConstructorsLowering",
        )
    }

    @Test
    fun crossFileInline_callSiteIsCollectedBeforeInlining() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileResourceFilesToIr(
            "inline_use.kt",
            "inline_helper.kt",
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val useRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "useCrossFileInline")
        assertNotNull(useRegions, "caller should be collected")

        assertTrue(
            useRegions!!.regions.isNotEmpty(),
            "the caller body should be collected; cross-file expansion is formed by Native lowering and is verified by the OHOS binary test",
        )
    }

    @Test
    fun inlineFunctionLocalLambda_isMappedAtExpansionNotAsAnIndependentFunction() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val inlineCallSite = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "inlineLocalLambdaFeature")
        assertNotNull(inlineCallSite, "the non-inline call site should be collected")
        assertTrue(
            inlineCallSite!!.regions.isNotEmpty(),
            "inline body source regions should be attributed to its call site",
        )

        val nestedInlineLambdaRegions = fileRegions.flatMap { it.functions }.filter { functionRegions ->
            var parent = functionRegions.function.parent
            var nestedInInlineFunction = false
            while (parent is IrDeclaration) {
                if (parent is IrFunction && parent.isInline) {
                    nestedInInlineFunction = true
                    break
                }
                parent = parent.parent
            }
            nestedInInlineFunction
        }
        assertTrue(
            nestedInlineLambdaRegions.isEmpty(),
            "inline-local lambdas must not emit independent covfun records without runtime profile functions",
        )
    }

    @Test
    fun fileFilter_excludesNonCoveredKlibSources() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileResourceFilesToIr(
            "inline_use.kt",
            "inline_helper.kt",
        )
        assumeTrue(irModule != null)

        val onlyUseFile = CoverageRegionCollectorTesting.collectRegions(irModule!!) { file ->
            file.fileEntry.name != "inline_helper.kt"
        }
        assertTrue(
            CoverageRegionCollectorTesting.coveredLinesInFile(onlyUseFile, "inline_helper.kt").isEmpty(),
            "filtered collection must not map regions into excluded helper file",
        )
        assertTrue(
            CoverageRegionCollectorTesting.findFunctionRegions(onlyUseFile, "useCrossFileInline") != null,
        )
    }

    @Test
    fun lambdaFeature_collectsLambdaBody() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val lambdaFn = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "lambdaFeature")
        assertNotNull(lambdaFn, "lambdaFeature should be collected")
        assertTrue(lambdaFn!!.regions.isNotEmpty())

        val lines = CoverageRegionCollectorTesting.coveredLinesForFunction(fileRegions, "lambdaFeature")
        assertTrue(70 in lines || 71 in lines, "lambda body lines should be mapped, got $lines")
    }

    @Test
    fun classMethod_isCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val source = CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(source)
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val methodRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "method")
        assertNotNull(methodRegions, "member function method() should be collected")
    }

    @Test
    fun doWhileForAndLoopJumps_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(
            CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        for (name in listOf("doWhileFeature", "forFeature")) {
            val regions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, name)
            assertNotNull(regions, "$name should have collected regions")
            assertTrue(regions!!.regions.size > 1, "$name should have loop/branch regions, got ${regions.regions}")
        }
    }

    @Test
    fun safeCallElvisAndNotNullAssertion_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(
            CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        for (name in listOf("safeCallAndElvisFeature", "elvisFeature")) {
            val regions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, name)
            assertNotNull(regions, "$name should have collected regions")
            assertTrue(
                regions!!.regions.isNotEmpty(),
                "$name should have a source region before Native lowering creates null-check branches",
            )
        }

        val notNull = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "nonNullAssertionFeature")
        assertNotNull(notNull, "!! expression's containing function should be collected")
        assertTrue(notNull!!.regions.isNotEmpty(), "!! expression's containing function should have a source region")
    }

    @Test
    fun scopeFunctionsAndInlineLambdas_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(
            CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val scopeRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "scopeFunctionsFeature")
        assertNotNull(scopeRegions, "scope function caller should be collected")
        assertTrue(
            scopeRegions!!.regions.size > 1,
            "inline scope-function/lambda regions should supplement the body region, got ${scopeRegions.regions}",
        )
    }

    @Test
    fun stringBuilderTemplatesAndCollectionLambdas_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(
            CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        val builderRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "stringTemplateAndBuilderFeature")
        assertNotNull(builderRegions, "buildString caller should be collected")
        assertTrue(builderRegions!!.regions.isNotEmpty(), "buildString function should have a source region before lowering")

        val collectionRegions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, "collectionOperationsFeature")
        assertNotNull(collectionRegions, "collection operation caller should be collected")
        assertTrue(collectionRegions!!.regions.isNotEmpty(), "collection function should have a source region before inline expansion")
    }

    @Test
    fun valueClassInlineLambdaAndSuspendBodies_areCollected() {
        assumeTrue(HostManager().isEnabled(HostManager.host))

        val irModule = CoverageRegionIrTestCompiler.tryCompileSourceToIr(
            CoverageRegionIrTestCompiler.readTestResource("syntax_features.kt")
        )
        assumeTrue(irModule != null)

        val fileRegions = CoverageRegionCollectorTesting.collectRegions(irModule!!)
        for (name in listOf("valueClassFeature", "inlineLambdaFeature", "suspendFeature")) {
            val regions = CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, name)
            assertNotNull(regions, "$name should have source regions")
            assertTrue(regions!!.regions.isNotEmpty(), "$name should have at least one region")
        }

        for (name in listOf("<CheckedValue-box>", "<CheckedValue-unbox>", "<CheckedValue-setValue>")) {
            assertNull(
                CoverageRegionCollectorTesting.findFunctionRegions(fileRegions, name),
                "$name is a compiler-generated value-class helper and must not get a user source mapping",
            )
        }
    }
}
