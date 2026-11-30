/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.library.abi.impl

import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.abi.*

/** Tool-side metadata reader; compiler distributions only need the serialized IR reader. */
@ExperimentalLibraryAbiReader
internal interface InteropLibraryAbiReader {
    fun readDeclarations(
        library: KotlinLibrary,
        signatureVersions: Set<AbiSignatureVersion>,
        filter: AbiReadingFilter.Composite?,
    ): AbiTopLevelDeclarations
}
