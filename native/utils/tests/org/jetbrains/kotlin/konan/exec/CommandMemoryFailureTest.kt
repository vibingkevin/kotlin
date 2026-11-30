/*
 * Copyright 2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.konan.exec

import org.jetbrains.kotlin.konan.KonanExternalToolFailure
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

class CommandMemoryFailureTest {
    @Test
    fun killedProcessReportsPossibleOom() {
        val command = object : Command("konan-lto") {
            override fun runProcess(): Int = 137
        }
        val error = assertThrows(KonanExternalToolFailure::class.java) { command.execute() }
        assertTrue(error.message!!.contains("possibly due to insufficient memory"))
        assertTrue(error.message!!.contains("does not confirm"))
    }

    @Test
    fun allocationFailurePreservesOriginalDiagnostic() {
        assumeTrue(File("/bin/sh").canExecute())
        val error = assertThrows(KonanExternalToolFailure::class.java) {
            Command("/bin/sh", "-c", "echo 'LLVM ERROR: out of memory' >&2; exit 1").execute()
        }
        assertTrue(error.message!!.contains("Memory allocation failed."))
        assertTrue(error.message!!.contains("LLVM ERROR: out of memory"))
        assertTrue(error.message!!.contains("-Xbinary=thinLtoJobs=<N>"))
        assertTrue(error.message!!.contains("kotlin.native.binary.thinLtoJobs=<N>"))
        assertTrue(error.message!!.contains("local_jobs=<N>"))
        assertTrue(error.message!!.contains("-Xbinary=enableThinLTO=false"))
    }

    @Test
    fun workerMarkerDoesNotClaimConfirmedOom() {
        assumeTrue(File("/bin/sh").canExecute())
        val error = assertThrows(KonanExternalToolFailure::class.java) {
            Command("/bin/sh", "-c", "echo 'KONAN_THINLTO_MEMORY_FAILURE: possible OOM' >&2; exit 86").execute()
        }
        assertTrue(error.message!!.contains("see worker diagnostics"))
        assertFalse(error.message!!.contains("Memory allocation failed."))
    }

    @Test
    fun ordinaryFailureIsNotReportedAsOom() {
        val command = object : Command("ld.lld") {
            override fun runProcess(): Int = 1
        }
        val error = assertThrows(KonanExternalToolFailure::class.java) { command.execute() }
        assertFalse(error.message!!.contains("memory"))
    }
}
