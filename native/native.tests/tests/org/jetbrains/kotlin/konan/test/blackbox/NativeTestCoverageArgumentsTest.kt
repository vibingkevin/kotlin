/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.konan.test.blackbox

import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.test.blackbox.support.compilation.NativeTestCoverage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

@Tag("infrastructure")
class NativeTestCoverageArgumentsTest {
    @Test
    fun `final OHOS binaries are instrumented without duplicating explicit coverage`() {
        for (target in listOf(KonanTarget.OHOS_ARM64, KonanTarget.OHOS_X64)) {
            for (kind in listOf("program", "dynamic", "static", "framework")) {
                val args = arrayOf("-produce", kind, "main.kt")
                val covered = NativeTestCoverage.compilerArguments(args, target, enabled = true)
                assertEquals(1, covered.count { it == "-Xcoverage" })
                assertContentEquals(covered, NativeTestCoverage.compilerArguments(covered, target, enabled = true))
                assertContentEquals(args, NativeTestCoverage.compilerArguments(args, target, enabled = false))
            }
        }
    }

    @Test
    fun `intermediate stages and diagnostic CLI invocations retain their arguments`() {
        for (args in listOf(arrayOf("-p", "library", "main.kt"), arrayOf("-produce=static_cache"),
            arrayOf("-p", "dynamic_cache"), arrayOf("-version"), arrayOf("-help"), arrayOf("-list-targets"))) {
            assertContentEquals(args, NativeTestCoverage.compilerArguments(args, KonanTarget.OHOS_ARM64, enabled = true))
        }
    }

    @Test
    fun `driver target override is respected including host utilities`() {
        val ohos = arrayOf("-target=ohos_x64", "main.kt")
        assertEquals("-Xcoverage", NativeTestCoverage.compilerArguments(ohos, KonanTarget.MACOS_ARM64, enabled = true).last())
        val host = arrayOf("-target", "macos_arm64", "main.kt")
        assertContentEquals(host, NativeTestCoverage.compilerArguments(host, KonanTarget.OHOS_ARM64, enabled = true))
    }

    @Test
    fun `empty command and explicit unknown target stay unchanged`() {
        val empty = emptyArray<String>()
        assertContentEquals(empty, NativeTestCoverage.compilerArguments(empty, KonanTarget.OHOS_ARM64, enabled = true))
        val unsupported = arrayOf("-target=not_a_konan_target", "main.kt")
        assertContentEquals(unsupported, NativeTestCoverage.compilerArguments(unsupported, KonanTarget.OHOS_ARM64, enabled = true))
    }

    @Test
    fun `coverage flag is added to an explicit OHOS target with an equals output kind`() {
        val args = arrayOf("-target", "ohos_arm64", "-produce=dynamic", "main.kt")
        assertContentEquals(
            args + "-Xcoverage",
            NativeTestCoverage.compilerArguments(args, KonanTarget.MACOS_ARM64, enabled = true),
        )
    }
}
