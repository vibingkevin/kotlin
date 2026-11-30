/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm

import kotlinx.cinterop.loadKonanLibrary
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.KonanTarget

/**
 * Loads LLVM stubs for [target]: community `llvmstubs` (LLVM 21) or OHOS `llvmstubs-ohos` (cpf-19).
 * Both flavors must not be loaded in the same JVM process.
 */
fun llvmStubsLibraryNameForTarget(target: KonanTarget): String =
    if (target.family == Family.OHOS) "llvmstubs-ohos" else "llvmstubs"

/** True when [target] needs a different libllvmstubs flavor than already loaded in this JVM. */
fun hasLlvmStubsFlavorConflict(target: KonanTarget): Boolean {
    val previous = loadedLlvmStubsFlavor ?: return false
    return previous != llvmStubsLibraryNameForTarget(target)
}

/**
 * Thrown when a compilation needs a different LLVM stubs flavor than already loaded in this JVM.
 * K2Native catches this and re-runs the compilation in a fresh process.
 */
class LlvmStubsFlavorConflictNeedIsolate(
    previousFlavor: String,
    requestedFlavor: String,
) : RuntimeException(
    "LLVM stubs already loaded as '$previousFlavor'; cannot load '$requestedFlavor' in the same process. " +
            "Restart the Gradle daemon / compiler process before switching LLVM flavors."
)

internal fun loadLlvmStubsForTarget(konanHome: String?, target: KonanTarget) {
    val libraryName = llvmStubsLibraryNameForTarget(target)
    val previous = loadedLlvmStubsFlavor
    if (previous != null && previous != libraryName) {
        throw LlvmStubsFlavorConflictNeedIsolate(previous, libraryName)
    }
    loadKonanLibrary(libraryName, konanHome)
    loadedLlvmStubsFlavor = libraryName
}

private var loadedLlvmStubsFlavor: String? = null
