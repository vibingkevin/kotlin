/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.config.nativeBinaryOptions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BinaryOptionsParsingTest {

    @Test
    fun `profile-generate - bare form uses default directory`() {
        val errors = mutableListOf<String>()
        val parsed = parseBinaryOptions(arrayOf("profile-generate"), {}, errors::add).single()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(BinaryOptions.profileGenerate, parsed.compilerConfigurationKey)
        assertEquals(BinaryOptions.PROFILE_GENERATE_DEFAULT_DIR, parsed.value)
        assertEquals("-Xbinary=profile-generate=${BinaryOptions.PROFILE_GENERATE_DEFAULT_DIR}", parsed.asCompilerCliArgument())
    }

    @Test
    fun `profile-generate - empty value is rejected`() {
        val errors = mutableListOf<String>()
        val parsed = parseBinaryOptions(arrayOf("profile-generate="), {}, errors::add)
        assertTrue(parsed.isEmpty())
        assertEquals(listOf(BinaryOptions.PROFILE_GENERATE_EMPTY_VALUE_ERROR), errors)
    }

    @Test
    fun `bare form is still rejected for other options`() {
        for (name in listOf("profile-use", "runtimeName", "gc")) {
            val errors = mutableListOf<String>()
            val parsed = parseBinaryOptions(arrayOf(name), {}, errors::add)
            assertTrue(parsed.isEmpty())
            assertEquals(1, errors.size, errors.toString())
            assertTrue(errors.single().contains("expected '<key>=<value>'"), errors.toString())
        }
    }

    @Test
    fun `empty value is still accepted for other string options`() {
        val errors = mutableListOf<String>()
        val parsed = parseBinaryOptions(arrayOf("runtimeName="), {}, errors::add)
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals("", parsed.single().value)
    }

    @Test
    fun `profile-generate - explicit directory`() {
        val errors = mutableListOf<String>()
        val parsed = parseBinaryOptions(arrayOf("profile-generate=/data/pgo"), {}, errors::add)
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals("/data/pgo", parsed.single().value)
    }

    @Test
    fun `profile-use - explicit profdata path`() {
        val errors = mutableListOf<String>()
        val parsed = parseBinaryOptions(arrayOf("profile-use=/host/default.profdata"), {}, errors::add)
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(BinaryOptions.profileUse, parsed.single().compilerConfigurationKey)
        assertEquals("/host/default.profdata", parsed.single().value)
    }

    @Test
    fun `profile options - registered under hyphenated cli names only`() {
        assertNotNull(BinaryOptions.getByName("profile-generate"))
        assertNotNull(BinaryOptions.getByName("profile-use"))
        assertNull(BinaryOptions.getByName("profileGenerate"))
        assertNull(BinaryOptions.getByName("profileUse"))
    }

    @Test
    fun `profile-generate - round-trips to the hyphenated cli argument`() {
        val parsed = parseBinaryOptions(arrayOf("profile-generate=/data/pgo"), {}, { error(it) }).single()
        assertEquals(BinaryOptions.profileGenerate, parsed.compilerConfigurationKey)
        assertEquals("-Xbinary=profile-generate=/data/pgo", parsed.asCompilerCliArgument())
    }
}
