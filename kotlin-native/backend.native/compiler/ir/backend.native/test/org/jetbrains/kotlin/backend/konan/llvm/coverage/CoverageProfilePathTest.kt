/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CoverageProfilePathTest {
    @Test
    fun `OHOS shared binaries use the sandbox and executables retain their initial output path`() {
        assertEquals("/data/storage/el2/base/haps/entry/files/coverage/coverage.profraw",
                defaultCoverageProfilePath("/ci/libdemo.so", isOhos = true, isShared = true))
        assertEquals("/ci/demo.kexe.profraw",
                defaultCoverageProfilePath("/ci/demo.kexe", isOhos = true, isShared = false))
        assertEquals("/ci/libdemo.dylib.profraw",
                defaultCoverageProfilePath("/ci/libdemo.dylib", isOhos = false, isShared = true))
    }

}
