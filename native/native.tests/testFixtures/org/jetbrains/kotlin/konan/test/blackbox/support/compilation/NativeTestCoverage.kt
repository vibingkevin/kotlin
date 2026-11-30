/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.konan.test.blackbox.support.compilation

import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.supportsCodeCoverage

/** Shared by in-process fixture compilations and direct konanc driver invocations. */
object NativeTestCoverage {
    val enabled: Boolean
        get() = System.getProperty("kotlin.native.coverage", "false").let { value ->
            value.toBooleanStrictOrNull()
                ?: error("kotlin.native.coverage must be true or false, but was '$value'")
        }

    fun compilerArguments(args: Array<String>, defaultTarget: KonanTarget, enabled: Boolean = this.enabled): Array<String> {
        if (!enabled || args.isEmpty() || "-Xcoverage" in args) return args
        fun option(vararg names: String): String? {
            for (index in args.indices) {
                val arg = args[index]
                if (arg in names) return args.getOrNull(index + 1)
                for (name in names) if (arg.startsWith("$name=")) return arg.substringAfter('=')
            }
            return null
        }
        val kind = option("-produce", "-p") ?: "program"
        // Frontend-only KLIB, header and cache stages must retain their original arguments.
        if (kind !in setOf("program", "dynamic", "static", "framework")) return args
        if (args.any { it in setOf("-version", "-help", "--help", "-X", "-list-targets") }) return args
        val target = option("-target")?.let { KonanTarget.predefinedTargets[it] ?: return args }
            ?: defaultTarget
        // Driver suites can build host utilities alongside OHOS binaries. Keep those host
        // invocations unchanged, consistently with runtime's supported-target filter.
        if (!target.supportsCodeCoverage()) return args
        return args + "-Xcoverage"
    }
}
