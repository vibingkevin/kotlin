/*
 * Copyright 2010-2018 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.backend.konan.cexport

import org.jetbrains.kotlin.konan.exec.*
import org.jetbrains.kotlin.konan.target.*
import java.io.File

/**
 * Fourth phase of C export: compile runtime bindings to bitcode.
 *
 * [targetCpuFeatures] are the `targetCpuFeatures` of the current target from konan.properties.
 */
fun produceCAdapterBitcode(clang: ClangArgs, cppFile: File, bitcodeFile: File, targetCpuFeatures: String? = null) {
    Command(cAdapterClangCommand(clang, cppFile, bitcodeFile, targetCpuFeatures)).execute()
}

internal fun cAdapterClangCommand(clang: ClangArgs, cppFile: File, bitcodeFile: File, targetCpuFeatures: String?): List<String> =
        clang.clangCXX(
                "-std=c++17",
                *cAdapterFixedRegisterArgs(targetCpuFeatures).toTypedArray(),
                cppFile.absoluteFile.normalize().path,
                "-emit-llvm", "-c",
                "-o", bitcodeFile.absoluteFile.normalize().path
        )

/**
 * The adapter is linked into the same LLVM module as Kotlin code and the runtime, and its functions run
 * between `SaveX28()` and `RestoreX28()` (`ScopedFastPathGuard`) on the C -> Kotlin boundary.
 * When the target reserves x28 for Kotlin code (`+reserve-x28` in `targetCpuFeatures`), the adapter must
 * reserve it too; otherwise clang may allocate x28 in adapter functions and clobber the value Kotlin code
 * and the runtime rely on. `-ffixed-x28` is the flag the runtime bitcode is built with.
 */
internal fun cAdapterFixedRegisterArgs(targetCpuFeatures: String?): List<String> {
    val features = targetCpuFeatures?.split(',')?.map { it.trim() }.orEmpty()
    return if ("+reserve-x28" in features) listOf("-ffixed-x28") else emptyList()
}
