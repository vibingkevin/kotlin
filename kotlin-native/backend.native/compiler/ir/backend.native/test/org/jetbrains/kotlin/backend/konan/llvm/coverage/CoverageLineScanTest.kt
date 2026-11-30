/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CoverageLineScanTest {
    @Test
    fun `candidate scan preserves full scan intersections including exclusive endpoints`() {
        val random = Random(17)
        repeat(100) {
            val starts = IntArray(30)
            starts[0] = random.nextInt(0, 20)
            for (index in 1 until starts.size) starts[index] = starts[index - 1] + random.nextInt(1, 20)
            val fileEnd = starts.last() + 10
            repeat(100) {
                val start = random.nextInt(fileEnd)
                val end = random.nextInt(start + 1, fileEnd + 1)
                fun intersects(index: Int): Boolean = starts[index] < end &&
                        (starts.getOrNull(index + 1) ?: fileEnd) > start
                assertEquals(starts.indices.filter(::intersects),
                        coverageCandidateLineIndices(starts, start, end).filter(::intersects))
            }
            for (index in 1 until starts.size) {
                assertEquals((0 until index).toList(),
                        coverageCandidateLineIndices(starts, 0, starts[index]).toList())
            }
        }
        assertEquals(emptyList<Int>(), coverageCandidateLineIndices(intArrayOf(), 0, 1).toList())
        assertEquals(emptyList<Int>(), coverageCandidateLineIndices(intArrayOf(0), 1, 1).toList())
    }
}
