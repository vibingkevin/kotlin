/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.ir.builders.declarations.buildClass
import org.jetbrains.kotlin.ir.builders.declarations.buildConstructor
import org.jetbrains.kotlin.backend.konan.descriptors.synthesizedName
import org.jetbrains.kotlin.backend.konan.lower.originalConstructor
import org.jetbrains.kotlin.ir.builders.declarations.addGetter
import org.jetbrains.kotlin.ir.builders.declarations.buildProperty
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFileImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrBlockImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrCallImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrInlinedFunctionBlockImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrReturnImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrSuspendableExpressionImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrFileSymbolImpl
import org.jetbrains.kotlin.ir.util.NaiveSourceBasedFileEntryImpl
import org.jetbrains.kotlin.ir.util.sourceFileWhenInlined
import org.jetbrains.kotlin.ir.types.defaultTypeWithoutArguments
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.junit.jupiter.api.io.TempDir
import java.io.File
import org.junit.jupiter.api.Test
import kotlin.test.*

class CoverageAccuracyTest {
    @TempDir
    lateinit var directory: File

    private inner class Fixture(val source: String) {
        val module = IrModuleFragmentImpl(ModuleDescriptorImpl(Name.special("<coverage>"),
                LockBasedStorageManager("coverage"), DefaultBuiltIns.Instance))
        val starts = buildList { add(0); source.forEachIndexed { index, char -> if (char == '\n') add(index + 1) } }.toIntArray()
        val sourceFile = directory.resolve("main.kt").apply { writeText(source) }
        val file = IrFileImpl(NaiveSourceBasedFileEntryImpl(sourceFile.path, starts, source.length),
                IrFileSymbolImpl(), FqName("kotlin"), module).also { module.files.add(it) }
        val type = IrFactoryImpl.buildClass { name = Name.identifier("Unit") }.apply { parent = file }.symbol.defaultTypeWithoutArguments

        fun function(name: String, inline: Boolean = false): IrSimpleFunction {
            val start = source.indexOf("fun $name")
            val bodyStart = source.indexOf('{', start)
            val end = source.indexOf('}', bodyStart) + 1
            return IrFactoryImpl.buildFun {
                this.name = Name.identifier(name)
                returnType = type
                startOffset = start
                endOffset = end
                isInline = inline
            }.apply {
                parent = file
                body = IrFactoryImpl.createBlockBody(bodyStart, end)
                file.declarations.add(this)
            }
        }

        fun call(target: IrSimpleFunction, offset: Int) = IrCallImpl(offset, offset + target.name.asString().length + 2, type, target.symbol)
    }

    @Test
    fun `lowered constructor header bounds must retain object init source regions`() {
        val fixture = Fixture("fun first() {}\nobject Holder {\n fun member() { first() }\n init { first() }\n}\n")
        val first = fixture.function("first")
        val start = fixture.source.indexOf("object Holder")
        val headerEnd = fixture.source.indexOf('{', start)
        val klass = IrFactoryImpl.buildClass {
            name = Name.identifier("Holder")
            kind = ClassKind.OBJECT
            startOffset = start
            endOffset = fixture.source.lastIndexOf('}') + 1
        }.apply { parent = fixture.file }
        fixture.file.declarations.add(klass)
        val original = IrFactoryImpl.buildConstructor {
            isPrimary = true
            returnType = klass.symbol.defaultTypeWithoutArguments
            startOffset = start
            endOffset = headerEnd
        }.apply { parent = klass }
        val memberStart = fixture.source.indexOf("fun member")
        val memberEnd = fixture.source.indexOf('}', memberStart) + 1
        val member = IrFactoryImpl.buildFun {
            name = Name.identifier("member")
            returnType = fixture.type
            startOffset = memberStart
            endOffset = memberEnd
        }.apply { parent = klass }
        klass.declarations.add(member)
        val singletonProperty = IrFactoryImpl.buildProperty {
            name = "instance".synthesizedName
            startOffset = klass.startOffset
            endOffset = klass.endOffset
        }.apply {
            parent = klass
            addGetter {
                startOffset = klass.startOffset
                endOffset = klass.endOffset
                returnType = klass.symbol.defaultTypeWithoutArguments
            }
        }
        klass.declarations.add(singletonProperty)

        // An inline/default-argument lowering can leave a borrowed sibling offset
        // inside the constructor's physical IR. It is not constructor source.
        val borrowed = fixture.call(first, fixture.source.indexOf("first()", memberStart))
        val call = fixture.call(first, fixture.source.indexOf("first()", fixture.source.indexOf("init {")))
        val lowered = IrFactoryImpl.buildFun {
            name = Name.special("<init>")
            returnType = fixture.type
            startOffset = start
            endOffset = headerEnd
        }.apply {
            parent = klass
            originalConstructor = original
            body = IrFactoryImpl.createBlockBody(start, headerEnd).apply {
                statements.add(borrowed)
                statements.add(call)
            }
        }
        klass.declarations.add(lowered)

        val files = CoverageRegionCollectorTesting.collectRegions(fixture.module)
        val regions = assertNotNull(CoverageRegionCollectorTesting.findLoweredConstructorRegions(files, "Holder"))
        assertTrue(call in regions.regions, "Constructor header offsets must not discard property/init execution")
        assertFalse(borrowed in regions.regions, "A sibling member's offsets must not become constructor regions")
    }

    @Test
    fun `foreign inline offsets cannot precede the physical function entry region`() {
        val fixture = Fixture("fun first() {}\nfun helper() { first() }\nfun caller() { first() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper")
        val caller = fixture.function("caller")
        val foreignCall = fixture.call(first, fixture.source.indexOf("first()", helper.startOffset))
        val userCall = fixture.call(first, fixture.source.indexOf("first()", caller.startOffset))
        (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.addAll(listOf(foreignCall, userCall))

        val files = CoverageRegionCollectorTesting.collectRegions(fixture.module)
        val regions = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "caller"))
        assertFalse(foreignCall in regions.regions, "A dependency's offsets must not produce a false zero entry count")
        assertTrue(userCall in regions.regions)
        assertTrue(regions.regions.values.all { it.startOffset >= caller.startOffset && it.endOffset <= caller.endOffset })
    }

    @Test
    fun `synthetic return without statement context still collects its value`() {
        val fixture = Fixture("fun value() {}\nfun subject() { value() }\n")
        val target = fixture.function("value")
        val subject = fixture.function("subject")
        val call = fixture.call(target, fixture.source.indexOf("value()", subject.startOffset))
        val body = subject.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody
        body.statements.add(IrReturnImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, fixture.type, subject.symbol, call))

        val files = CoverageRegionCollectorTesting.collectRegions(fixture.module)
        val regions = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "subject"))
        assertTrue(call in regions.regions, "The synthetic return must not hide its executable source value")
    }

    @Test
    fun `source return in expression body still collects its value`() {
        val fixture = Fixture("fun value() {}\nfun subject() { return value() }\n")
        val target = fixture.function("value")
        val subject = fixture.function("subject")
        val call = fixture.call(target, fixture.source.indexOf("value()", subject.startOffset))
        val start = fixture.source.indexOf("return", subject.startOffset)
        val expression = IrReturnImpl(start, call.endOffset, fixture.type, subject.symbol, call)
        subject.body = IrFactoryImpl.createExpressionBody(start, call.endOffset, expression)

        val files = CoverageRegionCollectorTesting.collectRegions(fixture.module)
        val regions = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "subject"))
        assertTrue(call in regions.regions, "Return value expressions must still receive coverage regions")
    }

    @Test
    fun `comments blank lines and delimiter-only lines are not executable`() {
        val source = "fun demo() {\n  before()\n\n  /* outer\n     /* nested */ comment */\n  // after comment\n  after(\n  )\n}\n"
        assertEquals(setOf(1, 2, 7), coverageExecutableLines(source))
    }

    @Test
    fun `comment delimiters in strings remain executable`() {
        val source = "fun demo() {\n  val a = \"// not a comment\"\n  val b = \"/* string */\"\n}\n"
        assertEquals(setOf(1, 2, 3), coverageExecutableLines(source))
    }

    @Test
    fun `each successive call has a distinct region counter even without explicit branches`() {
        val fixture = Fixture("fun first() {}\nfun mayThrow() {}\nfun after() {}\nfun subject() {\n first()\n mayThrow()\n after()\n}\n")
        val targets = listOf("first", "mayThrow", "after").map { fixture.function(it) }
        val subject = fixture.function("subject")
        val body = subject.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody
        targets.forEach { body.statements.add(fixture.call(it, fixture.source.indexOf(it.name.asString() + "()", subject.startOffset))) }
        val module = fixture.module
        val files = CoverageRegionCollectorTesting.collectRegions(module)
        val function = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "subject"))
        val calls = function.regions.entries.filter { it.key is IrCall }
        assertEquals(setOf(5, 6, 7), calls.map { module.files.single().fileEntry.getLineNumber(it.key.startOffset) + 1 }.toSet())
        assertEquals(3, calls.map { function.regionEnumeration.getValue(it.value) }.toSet().size)
        val after = calls.single { (it.key as IrCall).symbol.owner.name.asString() == "after" }
        assertTrue(after.value.startOffset < after.key.startOffset, "A zero successor counter must also govern the inter-statement gap")
        val skipped = coverageSkippedRegions(function.regions)
        assertTrue(skipped.any { it.startLineAndColumn.first == 8 })
        val withoutSource = coverageSkippedRegions(function.regions) { null }
        assertTrue(withoutSource.none { it.startLineAndColumn.first in setOf(5, 6, 7) })
    }

    @Test
    fun `uncalled inline definitions have their own logical zero-count record`() {
        val fixture = Fixture("fun first() {}\ninline fun unused() { first() }\nfun entry() {}\n")
        val first = fixture.function("first")
        val unused = fixture.function("unused", inline = true)
        (unused.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(
                fixture.call(first, fixture.source.indexOf("first()", unused.startOffset)))
        fixture.function("entry")
        val module = fixture.module
        val files = CoverageRegionCollectorTesting.collectRegions(module)
        val definition = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "unused"))
        assertNotNull(definition.profileName)
        assertTrue(definition.counterCount > 0)
        assertEquals(0, definition.regionEnumeration.values.min())
        val entry = files.flatMap { it.functions }.single { it.function.name.asString() == "entry" }
        assertNull(entry.profileName)
    }

    @Test
    fun `inline instance owns a definition record executed from its physical caller`() {
        val fixture = Fixture("fun first() {}\ninline fun helper() { first() }\nfun caller() { helper() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper", inline = true)
        val caller = fixture.function("caller")
        val bodyCall = fixture.source.indexOf("first()", helper.startOffset)
        (helper.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(fixture.call(first, bodyCall))
        val callSite = fixture.source.indexOf("helper()", caller.startOffset)
        val block = IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, helper.symbol,
                helper.startOffset, helper.endOffset, fixture.file.fileEntry).apply {
            statements.add(fixture.call(first, bodyCall))
        }
        (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(block)
        val records = CoverageRegionCollectorTesting.collectRegions(fixture.module).flatMap { it.functions }
        val instance = records.single { it.function == helper && it.instrumentationFunction == caller }
        val definition = records.single { it.function == helper && it.instrumentationFunction == helper }
        assertNotEquals(instance.profileName, definition.profileName)
        assertEquals(definition.regions.values.first().startOffset, instance.regions.values.first().startOffset)
        assertEquals(0, instance.regionEnumeration.getValue(instance.regions.getValue(block)))
    }

    @Test
    fun `selected inline library is collected even when the caller source is excluded`() {
        val fixture = Fixture("fun first() {}\ninline fun helper() { first() }\nfun caller() { helper() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper", inline = true)
        val caller = fixture.function("caller")
        val source = directory.resolve("library.kt").apply { writeText(fixture.source) }
        val libraryFile = IrFileImpl(NaiveSourceBasedFileEntryImpl(source.path, fixture.starts, fixture.source.length),
                IrFileSymbolImpl(), FqName("kotlin"), fixture.module).also { fixture.module.files.add(it) }
        fixture.file.declarations.remove(helper)
        libraryFile.declarations.add(helper)
        helper.parent = libraryFile
        val bodyCall = fixture.source.indexOf("first()", helper.startOffset)
        (helper.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(fixture.call(first, bodyCall))
        val callSite = fixture.source.indexOf("helper()", caller.startOffset)
        val block = IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, helper.symbol,
                helper.startOffset, helper.endOffset, libraryFile.fileEntry).apply { statements.add(fixture.call(first, bodyCall)) }
        (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(block)
        val records = CoverageRegionCollectorTesting.collectRegions(fixture.module) { it == libraryFile }.flatMap { it.functions }
        assertTrue(records.any { it.instrumentationFunction == caller && it.profileName != null })
        assertTrue(records.none { it.function == caller && it.profileName == null })
    }

    @Test
    fun `two inline instances with identical source ranges retain separate profile identities`() {
        val fixture = Fixture("fun first() {}\ninline fun helper() { first() }\nfun caller() { helper() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper", inline = true)
        val caller = fixture.function("caller")
        val callSite = fixture.source.indexOf("helper()", caller.startOffset)
        val bodyCall = fixture.source.indexOf("first()", helper.startOffset)
        repeat(2) {
            (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(
                    IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, helper.symbol,
                            helper.startOffset, helper.endOffset, fixture.file.fileEntry).apply {
                        statements.add(fixture.call(first, bodyCall))
                    })
        }
        val records = CoverageRegionCollectorTesting.collectRegions(fixture.module).flatMap { it.functions }
                .filter { it.function == helper && it.instrumentationFunction == caller }
        assertEquals(2, records.size)
        assertEquals(2, records.map { it.profileName }.toSet().size)
        assertTrue(records.all { it.counterCount > 0 })
    }

    @Test
    fun `invalid inline definition offsets fall back to collecting executable children`() {
        val fixture = Fixture("fun first() {}\ninline fun helper() { first() }\nfun caller() { helper() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper", inline = true)
        val caller = fixture.function("caller")
        val callSite = fixture.source.indexOf("helper()", caller.startOffset)
        val call = fixture.call(first, fixture.source.indexOf("first()", helper.startOffset))
        val block = IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, helper.symbol,
                UNDEFINED_OFFSET, UNDEFINED_OFFSET, fixture.file.fileEntry).apply { statements.add(call) }
        (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(block)
        val files = CoverageRegionCollectorTesting.collectRegions(fixture.module)
        val instance = files.flatMap { it.functions }.single {
            it.function == helper && it.instrumentationFunction == caller
        }
        assertTrue(call in instance.regions, "Fallback must retain the inline body's source ownership")
        assertTrue(instance.regions.values.all { it.startOffset >= helper.startOffset && it.endOffset <= helper.endOffset })
    }

    @Test
    fun `suspend entry and state machine body share the source function record`() {
        for (inline in listOf(false, true)) {
            val fixture = Fixture("fun entry() { work() }\nfun machine() {}\nfun work() {}\n")
            val entry = fixture.function("entry", inline = inline)
            val machine = fixture.function("machine")
            val work = fixture.function("work")
            val call = fixture.call(work, fixture.source.indexOf("work()"))
            entry.coverageOwnsStateMachine = true
            machine.coverageCoroutineEntry = entry
            val sourceBody = assertNotNull(entry.body)
            val initialDispatch = IrBlockImpl(sourceBody.startOffset, sourceBody.endOffset, fixture.type).apply {
                statements.add(call)
            }
            val suspendable = IrSuspendableExpressionImpl(sourceBody.startOffset, sourceBody.endOffset, fixture.type,
                    fixture.call(work, UNDEFINED_OFFSET), initialDispatch)
            machine.body = IrFactoryImpl.createBlockBody(sourceBody.startOffset, sourceBody.endOffset).apply {
                statements.add(suspendable)
            }
            machine.startOffset = entry.startOffset
            machine.endOffset = entry.endOffset

            val records = CoverageRegionCollectorTesting.collectRegions(fixture.module).flatMap { it.functions }
            val record = records.single { it.function == entry }
            assertSame(machine, record.instrumentationFunction)
            assertEquals(0, record.regionEnumeration.getValue(record.regions.getValue(initialDispatch)))
            assertFalse(suspendable in record.regions)
            assertTrue(call in record.regions)
            assertFalse(assertNotNull(machine.body) in record.regions)
            assertFalse(records.any { it.function == machine })
            assertEquals(inline, record.profileName?.startsWith("coverage.inline.definition:") == true)
        }
    }

    @Test
    fun `nested copies of a source range count once per evaluation`() {
        val fixture = Fixture("fun first() {}\nfun caller() { first() }\n")
        val first = fixture.function("first")
        val caller = fixture.function("caller")
        val start = fixture.source.indexOf("first()", caller.startOffset)
        val firstEvaluation = fixture.call(first, start)
        val secondEvaluation = fixture.call(first, start)
        val firstWrapper = IrBlockImpl(start, firstEvaluation.endOffset, fixture.type).apply {
            statements.add(firstEvaluation)
        }
        val secondWrapper = IrBlockImpl(start, secondEvaluation.endOffset, fixture.type).apply {
            statements.add(secondEvaluation)
        }
        (caller.body as IrBlockBody).statements.addAll(listOf(firstWrapper, secondWrapper))

        val regions = CoverageRegionCollectorTesting.collectRegions(fixture.module)
                .flatMap { it.functions }.single { it.function == caller }.regions
        assertTrue(firstWrapper in regions)
        assertTrue(secondWrapper in regions)
        assertFalse(firstEvaluation in regions)
        assertFalse(secondEvaluation in regions)
    }

    @Test
    fun `inline argument evaluation does not claim coverage of the inline body`() {
        val fixture = Fixture("fun receiver() {}\nfun lambdaBody() {}\nfun caller() { receiver().run { lambdaBody() } }\n")
        val receiver = fixture.function("receiver")
        val lambdaBody = fixture.function("lambdaBody")
        val caller = fixture.function("caller")
        val callStart = fixture.source.indexOf("receiver().run")
        val runStart = fixture.source.indexOf("run {", callStart)
        val bodyStart = fixture.source.indexOf("lambdaBody()", runStart)
        val callEnd = fixture.source.indexOf('}', bodyStart) + 1
        val receiverCall = fixture.call(receiver, callStart)
        val bodyCall = fixture.call(lambdaBody, bodyStart)
        val arguments = IrBlockImpl(runStart, callEnd, fixture.type, IrStatementOrigin.INLINE_ARGS_CONTAINER).apply {
            statements.addAll(listOf(receiverCall, bodyCall))
        }
        (caller.body as IrBlockBody).statements.add(arguments)

        val regions = CoverageRegionCollectorTesting.collectRegions(fixture.module)
                .flatMap { it.functions }.single { it.function == caller }.regions
        assertFalse(arguments in regions, "Argument evaluation must not count the entire inline call range")
        assertEquals(receiverCall.endOffset, regions.getValue(receiverCall).endOffset)
        assertEquals(bodyCall.endOffset, regions.getValue(bodyCall).endOffset)
    }

    @Test
    fun `lifted inline lambda uses its inherited definition file and coverage scope`() {
        val fixture = Fixture("fun work() {}\nfun invoke() { work() }\n")
        val work = fixture.function("work")
        val invoke = fixture.function("invoke")
        val call = fixture.call(work, fixture.source.lastIndexOf("work()"))
        (invoke.body as IrBlockBody).statements.add(call)

        val caller = IrFileImpl(NaiveSourceBasedFileEntryImpl(directory.resolve("Caller.kt").path, intArrayOf(0), 100),
                IrFileSymbolImpl(), FqName("caller"), fixture.module)
        fixture.module.files.add(caller)
        val lifted = IrFactoryImpl.buildClass { name = Name.identifier("LiftedLambda") }.apply {
            parent = caller
            sourceFileWhenInlined = fixture.file.fileEntry
        }
        caller.declarations.add(lifted)
        fixture.file.declarations.remove(invoke)
        invoke.parent = lifted
        lifted.declarations.add(invoke)

        val definitionCoverage = CoverageRegionCollectorTesting.collectRegions(fixture.module) { it == fixture.file }
        val record = definitionCoverage.flatMap { it.functions }.single { it.function == invoke }
        assertSame(fixture.file, record.regions.getValue(call).file)
        val callerCoverage = CoverageRegionCollectorTesting.collectRegions(fixture.module) { it == caller }
        assertFalse(callerCoverage.flatMap { it.functions }.any { it.function == invoke })
    }

    @Test
    fun `user inline lambda survives traversal through an excluded library expansion`() {
        val fixture = Fixture("fun first() {}\ninline fun helper() { first() }\nfun caller() { helper() }\n")
        val first = fixture.function("first")
        val helper = fixture.function("helper", inline = true)
        val caller = fixture.function("caller")
        val source = directory.resolve("library.kt").apply { writeText(fixture.source) }
        val libraryFile = IrFileImpl(NaiveSourceBasedFileEntryImpl(source.path, fixture.starts, fixture.source.length),
                IrFileSymbolImpl(), FqName("kotlin"), fixture.module).also { fixture.module.files.add(it) }
        fixture.file.declarations.remove(helper)
        libraryFile.declarations.add(helper)
        helper.parent = libraryFile
        val callSite = fixture.source.indexOf("helper()", caller.startOffset)
        val lambdaCall = fixture.call(first, callSite)
        val lambda = IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, caller.symbol,
                caller.startOffset, caller.endOffset, fixture.file.fileEntry).apply { statements.add(lambdaCall) }
        val excluded = IrInlinedFunctionBlockImpl(callSite, callSite + 8, fixture.type, helper.symbol,
                helper.startOffset, helper.endOffset, libraryFile.fileEntry).apply { statements.add(lambda) }
        (caller.body as org.jetbrains.kotlin.ir.expressions.IrBlockBody).statements.add(excluded)

        val records = CoverageRegionCollectorTesting.collectRegions(fixture.module) { it == fixture.file }
                .flatMap { it.functions }
        assertTrue(records.any { lambdaCall in it.regions }, "Filtering a library must not discard the selected user's inline lambda")
        assertTrue(records.flatMap { it.regions.values }.none { it.file == libraryFile })
    }
}
