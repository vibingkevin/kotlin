/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.backend.common.lower.FINALLY_EXPRESSION
import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.declarations.addValueParameter
import org.jetbrains.kotlin.ir.builders.declarations.buildClass
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.builders.declarations.buildVariable
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFileImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.ir.expressions.*
import org.jetbrains.kotlin.ir.expressions.impl.*
import org.jetbrains.kotlin.ir.symbols.impl.IrFileSymbolImpl
import org.jetbrains.kotlin.ir.types.defaultTypeWithoutArguments
import org.jetbrains.kotlin.ir.util.NaiveSourceBasedFileEntryImpl
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.*

/**
 * Collector contracts for lowered IR, without a Native distribution, frontend, LLVM or device.
 * These tests check mapping/counter structure, not runtime execution or emitted LLVM sections.
 */
class CoverageControlFlowTest {
    @TempDir
    lateinit var directory: File

    private inner class Fixture(bodySource: String) {
        val source = "fun probe() {}\nfun subject() {\n$bodySource\n}\n"
        val module = IrModuleFragmentImpl(ModuleDescriptorImpl(Name.special("<coverage-flow>"),
                LockBasedStorageManager("coverage-flow"), DefaultBuiltIns.Instance))
        private val lineStarts = buildList {
            add(0)
            source.forEachIndexed { index, c -> if (c == '\n') add(index + 1) }
        }.toIntArray()
        val file = IrFileImpl(NaiveSourceBasedFileEntryImpl(
                directory.resolve("flow.kt").apply { writeText(source) }.path, lineStarts, source.length),
                IrFileSymbolImpl(), FqName("kotlin"), module).also { module.files.add(it) }
        val type = IrFactoryImpl.buildClass { name = Name.identifier("Unit") }
                .apply { parent = file }.symbol.defaultTypeWithoutArguments
        val boolType = IrFactoryImpl.buildClass { name = Name.identifier("Boolean") }
                .apply { parent = file }.symbol.defaultTypeWithoutArguments
        val probe = function("probe", 0, source.indexOf('}') + 1)
        val subject = function("subject", source.indexOf("fun subject"), source.lastIndexOf('}') + 1)
        val body get() = subject.body as IrBlockBody

        private fun function(name: String, start: Int, end: Int) = IrFactoryImpl.buildFun {
            this.name = Name.identifier(name)
            returnType = type
            startOffset = start
            endOffset = end
        }.apply {
            parent = file
            body = IrFactoryImpl.createBlockBody(source.indexOf('{', start), end)
            file.declarations.add(this)
        }

        fun offset(token: String): Int = source.indexOf(token, subject.startOffset).also {
            require(it >= 0) { "Missing fixture token: $token" }
        }

        fun call(token: String) = IrCallImpl(offset(token), offset(token) + token.length, type, probe.symbol)

        fun condition(token: String, value: Boolean = false) =
                IrConstImpl.boolean(offset(token), offset(token) + token.length, boolType, value)

        fun otherwise(result: IrExpression) = IrBranchImpl(
                IrConstImpl.boolean(result.endOffset, result.endOffset, boolType, true), result)

        fun regions(): FunctionRegions = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(
                CoverageRegionCollectorTesting.collectRegions(module), "subject"))

        fun assertCounters(regions: FunctionRegions) {
            val ids = regions.regionEnumeration.values.toList() +
                    regions.branchCounterEnumeration.values.flatMap { listOf(it.first, it.second) }
            assertEquals(ids.size, ids.toSet().size, "Region and branch counters must not alias")
            assertEquals((0 until regions.counterCount).toSet(), ids.toSet(), "Counter IDs must be contiguous")
            regions.regions.values.forEach {
                assertTrue(it.startOffset < it.endOffset, "All emitted source ranges must be ordered")
            }
        }
    }

    @Test
    fun `undefined and zero width synthetic returns retain their executable values`() {
        for (offset in listOf(UNDEFINED_OFFSET, 0)) {
            val f = Fixture("  probe()")
            val call = f.call("probe()")
            f.body.statements.add(IrReturnImpl(offset, offset, f.type, f.subject.symbol, call))
            val regions = f.regions()
            assertTrue(call in regions.regions)
            f.assertCounters(regions)
        }
    }

    @Test
    fun `synthetic containers without offsets retain nested return values`() {
        val f = Fixture("  probe()")
        val call = f.call("probe()")
        val ret = IrReturnImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, f.type, f.subject.symbol, call)
        val wrapper = IrCompositeImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, f.type).apply { statements.add(ret) }
        f.body.statements.add(wrapper)
        assertTrue(call in f.regions().regions)
    }

    @Test
    fun `if else has one condition pair and independently mapped bodies`() {
        val f = Fixture("  if (flag) yes() else no()")
        val yes = f.call("yes()")
        val no = f.call("no()")
        val condition = f.condition("flag")
        val branch = IrBranchImpl(condition, yes)
        f.body.statements.add(IrWhenImpl(condition.startOffset, no.endOffset, f.type).apply {
            branches.add(branch)
            branches.add(f.otherwise(no))
        })
        val regions = f.regions()
        assertEquals(setOf(branch), regions.branches.keys, "Unconditional else must not create a condition pair")
        assertTrue(listOf(condition, yes, no).all { it in regions.regions })
        assertNotEquals(regions.regionEnumeration[regions.regions[yes]], regions.regionEnumeration[regions.regions[no]])
        f.assertCounters(regions)
    }

    @Test
    fun `multi arm when keeps every explicit condition and excludes else from branch pairs`() {
        val f = Fixture("  when { first -> one(); second -> two(); third -> three(); else -> other() }")
        val pairs = listOf("first" to "one()", "second" to "two()", "third" to "three()")
                .map { pair -> IrBranchImpl(f.condition(pair.first), f.call(pair.second)) }
        val otherwise = f.call("other()")
        f.body.statements.add(IrWhenImpl(pairs.first().startOffset, otherwise.endOffset, f.type).apply {
            branches.addAll(pairs)
            branches.add(f.otherwise(otherwise))
        })
        val regions = f.regions()
        assertEquals(pairs.toSet(), regions.branches.keys)
        assertEquals(6, regions.branchCounterEnumeration.values.flatMap { listOf(it.first, it.second) }.toSet().size)
        f.assertCounters(regions)
    }

    @Test
    fun `lowered safe call fallback sharing null check offsets has no branch counter`() {
        val f = Fixture("  outer?.let { yes() } ?: no()")
        val yes = f.call("yes()")
        val no = f.call("no()")
        val start = f.offset("outer")
        val end = start + "outer".length
        val equals = IrFactoryImpl.buildFun {
            name = Name.identifier("equals")
            returnType = f.boolType
        }.apply {
            parent = f.file
            addValueParameter("receiver", f.type)
            addValueParameter("other", f.type)
        }
        val nullCheck = IrCallImpl(start, end, f.boolType, equals.symbol, origin = IrStatementOrigin.EQEQEQ).apply {
            arguments[0] = f.call("outer")
            arguments[1] = IrConstImpl.constNull(start, end, f.type)
        }
        val nullArm = IrBranchImpl(nullCheck, no)
        val fallback = IrBranchImpl(IrConstImpl.boolean(start, end, f.boolType, true), yes)
        f.body.statements.add(IrWhenImpl(start, no.endOffset, f.type).apply {
            branches.add(nullArm)
            branches.add(fallback)
        })

        val regions = f.regions()
        assertEquals(setOf(nullArm), regions.branches.keys)
        assertTrue(yes in regions.regions)
        f.assertCounters(regions)
    }

    @Test
    fun `comma separated when alternatives use their individual results`() {
        val f = Fixture("  when (subject) { first, second -> yes(); else -> no() }")
        val first = f.condition("first")
        val second = f.condition("second")
        val left = IrBranchImpl(first, f.condition("first", value = true))
        val condition = IrWhenImpl(first.startOffset, first.endOffset, f.boolType, IrStatementOrigin.OROR).apply {
            branches.add(left)
            branches.add(f.otherwise(second))
        }
        val yes = f.call("yes()")
        val no = f.call("no()")
        f.body.statements.add(IrWhenImpl(first.startOffset, no.endOffset, f.type, IrStatementOrigin.WHEN).apply {
            branches.add(IrBranchImpl(condition, yes))
            branches.add(f.otherwise(no))
        })
        val regions = f.regions()
        assertEquals(setOf(left, second), regions.branches.keys)
        f.assertCounters(regions)
    }

    @Test
    fun `nested when alternatives retain short circuit operands inside a comparison`() {
        val f = Fixture("  when (subject) { first, second, third && guard -> yes(); else -> no() }")
        fun or(first: IrExpression, rest: IrExpression) =
                IrWhenImpl(first.startOffset, first.endOffset, f.boolType, IrStatementOrigin.OROR).apply {
                    branches.add(IrBranchImpl(first, IrConstImpl.boolean(first.startOffset, first.endOffset, f.boolType, true)))
                    branches.add(f.otherwise(rest))
                }
        val guard = f.condition("guard")
        val third = f.condition("third")
        val conjunction = IrWhenImpl(third.startOffset, guard.endOffset, f.boolType, IrStatementOrigin.ANDAND).apply {
            branches.add(IrBranchImpl(third, guard))
            branches.add(f.otherwise(f.condition("guard")))
        }
        // Subject-based when compares each alternative with the subject. Keep the
        // nested conjunction inside a call, as it is after lowering primitive equality.
        val comparison = IrFactoryImpl.buildFun {
            name = Name.identifier("compare")
            returnType = f.boolType
        }.apply {
            parent = f.file
            addValueParameter("alternative", f.boolType)
        }
        val comparedConjunction = IrCallImpl(conjunction.startOffset, conjunction.endOffset, f.boolType, comparison.symbol).apply {
            arguments[0] = conjunction
        }
        val tail = or(f.condition("second"), comparedConjunction)
        val condition = or(f.condition("first"), tail)
        val yes = f.call("yes()")
        val no = f.call("no()")
        f.body.statements.add(IrWhenImpl(condition.startOffset, no.endOffset, f.type, IrStatementOrigin.WHEN).apply {
            branches.add(IrBranchImpl(condition, yes))
            branches.add(f.otherwise(no))
        })

        val regions = f.regions()
        assertEquals(
                setOf(condition.branches.first(), tail.branches.first(), comparedConjunction, conjunction.branches.first(), guard),
                regions.branches.keys,
        )
        val guardRegion = assertNotNull(regions.branches[guard])
        assertEquals(guard.startOffset, guardRegion.startOffset)
        assertEquals(guard.endOffset, guardRegion.endOffset)
        f.assertCounters(regions)
    }

    @Test
    fun `nested lowered short circuit conditions keep separate branch pairs`() {
        val f = Fixture("  if (left) { if (right) yes() else no() } else other()")
        val yes = f.call("yes()")
        val no = f.call("no()")
        val innerBranch = IrBranchImpl(f.condition("right"), yes)
        val inner = IrWhenImpl(innerBranch.startOffset, no.endOffset, f.type).apply {
            branches.add(innerBranch)
            branches.add(f.otherwise(no))
        }
        val outerBranch = IrBranchImpl(f.condition("left"), inner)
        val other = f.call("other()")
        f.body.statements.add(IrWhenImpl(outerBranch.startOffset, other.endOffset, f.type).apply {
            branches.add(outerBranch)
            branches.add(f.otherwise(other))
        })
        val regions = f.regions()
        assertEquals(setOf(innerBranch, outerBranch), regions.branches.keys)
        assertTrue(listOf(yes, no, other).all { it in regions.regions })
        f.assertCounters(regions)
    }

    @Test
    fun `return value containing when still collects both outcomes`() {
        val f = Fixture("  return if (flag) yes() else no()")
        val yes = f.call("yes()")
        val no = f.call("no()")
        val branch = IrBranchImpl(f.condition("flag"), yes)
        val value = IrWhenImpl(branch.startOffset, no.endOffset, f.type).apply {
            branches.add(branch)
            branches.add(f.otherwise(no))
        }
        f.body.statements.add(IrReturnImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, f.type, f.subject.symbol, value))
        val regions = f.regions()
        assertEquals(setOf(branch), regions.branches.keys)
        assertTrue(listOf(yes, no).all { it in regions.regions })
    }

    @Test
    fun `while and do while retain independent condition and body counters`() {
        for (doWhile in listOf(false, true)) {
            val f = Fixture(if (doWhile) "  do probe() while (flag)" else "  while (flag) probe()")
            val call = f.call("probe()")
            val condition = f.condition("flag")
            val loop: IrLoop = if (doWhile) IrDoWhileLoopImpl(call.startOffset, condition.endOffset, f.type, null)
                    else IrWhileLoopImpl(condition.startOffset, call.endOffset, f.type, null)
            loop.condition = condition
            loop.body = call
            f.body.statements.add(loop)
            val regions = f.regions()
            assertEquals(setOf(loop), regions.branches.keys)
            assertTrue(condition in regions.regions)
            assertTrue(call in regions.regions)
            f.assertCounters(regions)
        }
    }

    @Test
    fun `empty loop still records its condition outcomes`() {
        val f = Fixture("  while (flag) {}")
        val condition = f.condition("flag")
        val loop = IrWhileLoopImpl(condition.startOffset, condition.endOffset, f.type, null).apply { this.condition = condition }
        f.body.statements.add(loop)
        val regions = f.regions()
        assertEquals(setOf(loop), regions.branches.keys)
        assertTrue(condition in regions.regions)
    }

    @Test
    fun `break and continue preserve successor source regions inside loops`() {
        for (isBreak in listOf(false, true)) {
            val f = Fixture("  while (flag) { jump; after() }\n  successor()")
            val condition = f.condition("flag")
            val after = f.call("after()")
            val successor = f.call("successor()")
            val loop = IrWhileLoopImpl(condition.startOffset, after.endOffset + 2, f.type, null).apply { this.condition = condition }
            val jump = if (isBreak) IrBreakImpl(f.offset("jump"), f.offset("jump") + 4, f.type, loop)
                    else IrContinueImpl(f.offset("jump"), f.offset("jump") + 4, f.type, loop)
            loop.body = IrBlockImpl(jump.startOffset, after.endOffset, f.type).apply { statements.addAll(listOf(jump, after)) }
            f.body.statements.addAll(listOf(loop, successor))
            val regions = f.regions()
            assertTrue(after in regions.regions)
            assertTrue(successor in regions.regions)
            assertNotEquals(regions.regions[after], regions.regions[successor])
            f.assertCounters(regions)
        }
    }

    @Test
    fun `try catch finally and thrown argument each retain source regions`() {
        val f = Fixture("  try { throw failure() } catch (e: Exception) { recover() } finally { cleanup() }")
        val failure = f.call("failure()")
        val thrown = IrThrowImpl(f.offset("throw"), failure.endOffset, f.type, failure)
        val recover = f.call("recover()")
        val cleanup = f.call("cleanup()")
        val parameter = buildVariable(f.subject, recover.startOffset, recover.startOffset + 1,
                IrDeclarationOrigin.CATCH_PARAMETER, Name.identifier("e"), f.type)
        val catch = IrCatchImpl(recover.startOffset, recover.endOffset, parameter, recover)
        f.body.statements.add(IrTryImpl(thrown.startOffset, cleanup.endOffset, f.type, thrown, listOf(catch), cleanup))
        val regions = f.regions()
        assertTrue(listOf(failure, recover, cleanup).all { it in regions.regions })
        val ids = listOf(failure, recover, cleanup).map { regions.regionEnumeration.getValue(regions.regions.getValue(it)) }
        assertEquals(3, ids.toSet().size, "Entering try must not imply execution of catch or finally")
        f.assertCounters(regions)
    }

    @Test
    fun `cloned finally expressions have distinct counters even with identical source ranges`() {
        val f = Fixture("  cleanup()")
        val first = f.call("cleanup()")
        val second = f.call("cleanup()")
        for (call in listOf(first, second)) {
            f.body.statements.add(IrCompositeImpl(call.startOffset, call.endOffset, f.type, FINALLY_EXPRESSION).apply {
                statements.add(call)
            })
        }
        val regions = f.regions()
        val counters = listOf(first, second).map { regions.regionEnumeration.getValue(regions.regions.getValue(it)) }
        assertEquals(2, counters.toSet().size)
        f.assertCounters(regions)
    }

    @Test
    fun `call arguments are mapped independently from their callee entry`() {
        val f = Fixture("  consume(first(), second())")
        f.probe.addValueParameter("a", f.type)
        f.probe.addValueParameter("b", f.type)
        val first = f.call("first()")
        val second = f.call("second()")
        val outer = f.call("consume(first(), second())").apply {
            arguments[0] = first
            arguments[1] = second
        }
        f.body.statements.add(outer)
        val regions = f.regions()
        val counters = listOf(first, second, outer).map { regions.regionEnumeration.getValue(regions.regions.getValue(it)) }
        assertEquals(3, counters.toSet().size, "A throwing first argument must not count the second argument as executed")
        f.assertCounters(regions)
    }

    @Test
    fun `invalid source ranges are omitted without discarding valid child expressions`() {
        val f = Fixture("  probe()")
        val call = f.call("probe()")
        f.body.statements.add(IrCompositeImpl(call.endOffset, call.startOffset, f.type).apply { statements.add(call) })
        val regions = f.regions()
        assertTrue(call in regions.regions)
        f.assertCounters(regions)
        assertNull(Region.fromOffset(UNDEFINED_OFFSET, call.endOffset, f.file))
        assertNull(Region.fromOffset(call.startOffset, call.startOffset, f.file))
        assertNull(Region.fromOffset(call.endOffset, call.startOffset, f.file))
    }

    @Test
    fun `recollecting the same IR preserves counter layout and structural hash`() {
        val f = Fixture("  first()\n  second()")
        f.body.statements.addAll(listOf(f.call("first()"), f.call("second()")))
        val first = f.regions()
        val second = f.regions()
        assertEquals(first.structuralHash, second.structuralHash)
        assertEquals(first.regionEnumeration.values.toList(), second.regionEnumeration.values.toList())
        assertEquals(first.counterCount, second.counterCount)
        f.assertCounters(first)
    }

    @Test
    fun `return successor does not share the preceding call counter`() {
        val f = Fixture("  before()\n  return value()\n  after()")
        val before = f.call("before()")
        val value = f.call("value()")
        val after = f.call("after()")
        f.body.statements.addAll(listOf(before,
                IrReturnImpl(f.offset("return"), value.endOffset, f.type, f.subject.symbol, value), after))
        val regions = f.regions()
        val ids = listOf(before, value, after).map { regions.regionEnumeration.getValue(regions.regions.getValue(it)) }
        assertEquals(3, ids.toSet().size, "Entering a function must not imply execution after an early return")
        f.assertCounters(regions)
    }

    @Test
    fun `local function body is mapped separately from the outer function`() {
        val f = Fixture("  fun local() { nested() }\n  local()")
        val nested = f.call("nested()")
        val local = IrFactoryImpl.buildFun {
            name = Name.identifier("local")
            returnType = f.type
            origin = IrDeclarationOrigin.LOCAL_FUNCTION
            startOffset = f.offset("fun local")
            endOffset = nested.endOffset + 2
        }.apply {
            parent = f.subject
            body = IrFactoryImpl.createBlockBody(nested.startOffset, endOffset).apply { statements.add(nested) }
        }
        f.body.statements.add(local)
        val files = CoverageRegionCollectorTesting.collectRegions(f.module)
        val outer = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "subject"))
        val inner = assertNotNull(CoverageRegionCollectorTesting.findFunctionRegions(files, "local"))
        assertFalse(nested in outer.regions, "Declaring a local function must not count its body as executed")
        assertTrue(nested in inner.regions)
        assertSame(local, inner.instrumentationFunction)
        f.assertCounters(inner)
    }

    @Test
    fun `default property accessor retains its lowered return value`() {
        val f = Fixture("  probe()")
        f.subject.origin = IrDeclarationOrigin.DEFAULT_PROPERTY_ACCESSOR
        val call = f.call("probe()")
        f.body.statements.add(IrReturnImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, f.type, f.subject.symbol, call))
        assertTrue(call in f.regions().regions, "A default accessor can contain user property initialization/access")
    }

    @Test
    fun `external declarations and generated entry points do not create user profiles`() {
        for (external in listOf(false, true)) {
            val f = Fixture("  probe()")
            if (external) f.subject.isExternal = true else f.subject.name = Name.identifier("Konan_start")
            f.body.statements.add(f.call("probe()"))
            val files = CoverageRegionCollectorTesting.collectRegions(f.module)
            assertTrue(files.flatMap { it.functions }.none { it.function == f.subject })
        }
    }
}
