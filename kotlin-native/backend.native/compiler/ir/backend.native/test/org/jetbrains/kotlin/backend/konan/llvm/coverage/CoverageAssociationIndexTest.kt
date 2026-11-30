/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CoverageAssociationIndexTest {
    private data class Profile(val id: Int, val elements: List<Int>)

    @Test
    fun `shared element retains all inline profiles in encounter order`() {
        val first = Profile(1, listOf(10, 20))
        val second = Profile(2, listOf(10))
        val third = Profile(3, listOf(20, 10))
        val index = buildCoverageAssociationIndex(listOf(first, second, third)) { it.elements }
        assertEquals(listOf(first, second, third), index[10])
        assertEquals(listOf(first, third), index[20])
        assertEquals(null, index[30])
    }

    @Test
    fun `empty profiles and repeated associations preserve prior grouping semantics`() {
        assertEquals(emptyMap<Int, List<Profile>>(), buildCoverageAssociationIndex(emptyList<Profile>()) { it.elements })
        val profile = Profile(1, listOf(10, 10))
        assertEquals(mapOf(10 to listOf(profile, profile)), buildCoverageAssociationIndex(listOf(profile)) { it.elements })
    }

    @Test
    fun `direct indexing equals prior grouping for generated overlapping expansions`() {
        val random = Random(31)
        repeat(100) {
            val profiles = List(50) { Profile(it, List(random.nextInt(10)) { random.nextInt(15) }) }
            val prior = profiles.flatMap { profile -> profile.elements.map { it to profile } }
                    .groupBy({ it.first }, { it.second })
            assertEquals(prior, buildCoverageAssociationIndex(profiles) { it.elements })
        }
    }
}
