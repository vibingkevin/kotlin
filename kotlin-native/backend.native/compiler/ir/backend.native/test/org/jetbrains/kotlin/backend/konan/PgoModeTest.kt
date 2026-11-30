/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.LinkerOutputKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PgoModeTest {

    private class PgoArgumentError(message: String) : Exception(message)

    private fun resolve(
            profileGenerate: String? = null,
            profileUse: String? = null,
            target: KonanTarget = KonanTarget.OHOS_ARM64,
            optimizationsEnabled: Boolean = true,
            hasCustomLlvmPasses: Boolean = false,
            isFinalBinary: Boolean = true,
            enableReleaseBinaryCache: Boolean = false,
            splitBCfile: UInt = 1u,
            incrementalCompilation: Boolean = false,
            warnings: MutableList<String> = mutableListOf(),
    ): PgoMode = resolvePgoMode(
            profileGenerate = profileGenerate,
            profileUse = profileUse,
            target = target,
            optimizationsEnabled = optimizationsEnabled,
            hasCustomLlvmPasses = hasCustomLlvmPasses,
            isFinalBinary = isFinalBinary,
            produceName = "library",
            enableReleaseBinaryCache = enableReleaseBinaryCache,
            splitBCfile = splitBCfile,
            incrementalCompilation = incrementalCompilation,
            warn = warnings::add,
            fail = { throw PgoArgumentError(it) },
    )

    private fun assertRejected(expectedMessagePart: String, block: () -> Unit) {
        val error = assertThrows(PgoArgumentError::class.java, block)
        assertTrue(error.message!!.contains(expectedMessagePart), error.message)
    }

    // region resolvePgoMode

    @Test
    fun `resolve - no options is off even for unsupported configurations`() {
        assertEquals(
                PgoMode.Off,
                resolve(target = KonanTarget.MACOS_ARM64, optimizationsEnabled = false, isFinalBinary = false, enableReleaseBinaryCache = true),
        )
    }

    @Test
    fun `resolve generate - default device dir`() {
        assertEquals(
                PgoMode.Generate(BinaryOptions.PROFILE_GENERATE_DEFAULT_DIR),
                resolve(profileGenerate = BinaryOptions.PROFILE_GENERATE_DEFAULT_DIR),
        )
    }

    @Test
    fun `resolve generate - rejects empty and blank values even for debug builds`() {
        for (value in listOf("", "  ")) {
            assertRejected("remove '='") { resolve(profileGenerate = value) }
            assertRejected("remove '='") { resolve(profileGenerate = value, optimizationsEnabled = false) }
        }
    }

    @Test
    fun `resolve generate - explicit absolute dir`() {
        assertEquals(
                PgoMode.Generate("/data/storage/el2/base/files/custom-folder/"),
                resolve(profileGenerate = "/data/storage/el2/base/files/custom-folder/"),
        )
    }

    @Test
    fun `resolve generate - rejects relative dir`() {
        assertRejected("absolute on-device path") { resolve(profileGenerate = "files/pgo") }
    }

    @Test
    fun `resolve generate - rejects profraw and profdata file paths`() {
        assertRejected("not a file path") { resolve(profileGenerate = "/data/pgo/default.profraw") }
        assertRejected("not a file path") { resolve(profileGenerate = "/data/pgo/default.PROFDATA") }
    }

    @Test
    fun `resolve generate - rejects nul character`() {
        assertRejected("not a file path") { resolve(profileGenerate = "/data/pgo\u0000x") }
    }

    @Test
    fun `resolve - rejects generate together with use`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        assertRejected("mutually exclusive") {
            resolve(profileGenerate = "/data/pgo", profileUse = profdata.absolutePath)
        }
    }

    @Test
    fun `resolve - rejects non ohos arm64 targets`() {
        assertRejected("only supported on ohos_arm64") {
            resolve(profileGenerate = "/data/pgo", target = KonanTarget.OHOS_X64)
        }
        assertRejected("only supported on ohos_arm64") {
            resolve(profileGenerate = "/data/pgo", target = KonanTarget.MACOS_ARM64)
        }
    }

    @Test
    fun `resolve - debug builds warn and ignore pgo`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        for ([generate, use] in listOf("/data/pgo" to null, null to profdata.absolutePath)) {
            val warnings = mutableListOf<String>()
            assertEquals(PgoMode.Off, resolve(profileGenerate = generate, profileUse = use, optimizationsEnabled = false, warnings = warnings))
            assertEquals(1, warnings.size, warnings.toString())
            assertTrue(warnings.single().contains("ignored for non-Release builds"), warnings.single())
        }
    }

    @Test
    fun `resolve - debug builds skip remaining validation`() {
        val warnings = mutableListOf<String>()
        assertEquals(
                PgoMode.Off,
                resolve(
                        profileGenerate = "relative/dir",
                        target = KonanTarget.MACOS_ARM64,
                        optimizationsEnabled = false,
                        isFinalBinary = false,
                        enableReleaseBinaryCache = true,
                        warnings = warnings,
                ),
        )
        assertEquals(1, warnings.size, warnings.toString())
    }

    @Test
    fun `resolve - debug builds still reject generate together with use`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        assertRejected("mutually exclusive") {
            resolve(profileGenerate = "/data/pgo", profileUse = profdata.absolutePath, optimizationsEnabled = false)
        }
    }

    @Test
    fun `resolve - release builds do not warn`() {
        val warnings = mutableListOf<String>()
        resolve(profileGenerate = "/data/pgo", warnings = warnings)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `resolve - rejects split bitcode`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        for (split in listOf(0u, 2u, 4u)) {
            assertRejected("splitBCfile=$split") { resolve(profileGenerate = "/data/pgo", splitBCfile = split) }
            assertRejected("splitBCfile=$split") { resolve(profileUse = profdata.absolutePath, splitBCfile = split) }
        }
    }

    @Test
    fun `resolve - rejects incremental compilation`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        assertRejected("incremental compilation") { resolve(profileGenerate = "/data/pgo", incrementalCompilation = true) }
        assertRejected("incremental compilation") { resolve(profileUse = profdata.absolutePath, incrementalCompilation = true) }
    }

    @Test
    fun `resolve - debug builds ignore split bitcode and incremental compilation conflicts`() {
        val warnings = mutableListOf<String>()
        assertEquals(
                PgoMode.Off,
                resolve(
                        profileGenerate = "/data/pgo",
                        optimizationsEnabled = false,
                        splitBCfile = 2u,
                        incrementalCompilation = true,
                        warnings = warnings,
                ),
        )
        assertEquals(1, warnings.size, warnings.toString())
    }

    @Test
    fun `resolve - rejects custom llvm passes`() {
        assertRejected("custom -Xllvm-module-passes") { resolve(profileGenerate = "/data/pgo", hasCustomLlvmPasses = true) }
    }

    @Test
    fun `resolve - rejects non final binaries`() {
        assertRejected("got produce=library") { resolve(profileGenerate = "/data/pgo", isFinalBinary = false) }
    }

    @Test
    fun `resolve - rejects release binary cache`() {
        assertRejected("enableReleaseBinaryCache") { resolve(profileGenerate = "/data/pgo", enableReleaseBinaryCache = true) }
    }

    @Test
    fun `resolve use - existing profdata resolves to absolute path`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        assertEquals(PgoMode.Use(profdata.absolutePath), resolve(profileUse = profdata.path))
    }

    @Test
    fun `resolve use - rejects blank path`() {
        assertRejected("requires a host-readable .profdata") { resolve(profileUse = "") }
    }

    @Test
    fun `resolve use - rejects missing file and directory`(@TempDir tempDir: Path) {
        assertRejected("missing or unreadable") { resolve(profileUse = tempDir.resolve("absent.profdata").toString()) }
        assertRejected("missing or unreadable") { resolve(profileUse = tempDir.toString()) }
    }

    // endregion

    // region passOptions

    @Test
    fun `generate - module stage instruments with on-device filename pattern`() {
        assertEquals(
                PgoPassOptions(PgoPassAction.IR_INSTR, "/data/pgo/default_%p_%m.profraw"),
                PgoMode.Generate("/data/pgo/").passOptions(PgoPipelineStage.MODULE),
        )
    }

    @Test
    fun `generate - lto stage only finalizes`() {
        assertEquals(
                PgoPassOptions(PgoPassAction.IR_FINALIZE, profilePath = null),
                PgoMode.Generate("/data/pgo").passOptions(PgoPipelineStage.LTO),
        )
    }

    @Test
    fun `use - only module stage consumes profdata`() {
        val mode = PgoMode.Use("/host/default.profdata")
        assertEquals(PgoPassOptions(PgoPassAction.IR_USE, "/host/default.profdata"), mode.passOptions(PgoPipelineStage.MODULE))
        assertNull(mode.passOptions(PgoPipelineStage.LTO))
    }

    @Test
    fun `off - no pass options for any stage`() {
        PgoPipelineStage.entries.forEach { assertNull(PgoMode.Off.passOptions(it)) }
    }

    @Test
    fun `pass action names match LLVMKotlinRunPasses contract`() {
        assertEquals(
                listOf("IRInstr", "IRUse", "IRFinalize"),
                PgoPassAction.entries.map { it.llvmName },
        )
    }

    @Test
    fun `generate - filename pattern normalizes trailing slashes`() {
        assertEquals("/data/pgo/default_%p_%m.profraw", PgoMode.Generate("/data/pgo").profileFilenamePattern)
        assertEquals("/data/pgo/default_%p_%m.profraw", PgoMode.Generate("/data/pgo//").profileFilenamePattern)
    }

    // endregion

    // region pgoModeInfoMessage

    @Test
    fun `info message - generate prints device dir pattern and profdata tool`() {
        val message = pgoModeInfoMessage(PgoMode.Generate("/data/pgo"), llvmProfdata = "/llvm/bin/llvm-profdata")
        assertEquals(
                "PGO: mode=generate (device dir=/data/pgo, pattern=/data/pgo/default_%p_%m.profraw); " +
                        "host llvm-profdata=/llvm/bin/llvm-profdata " +
                        "(merge with: /llvm/bin/llvm-profdata merge <profraw...> -o default.profdata)",
                message,
        )
    }

    @Test
    fun `info message - use prints profdata path`() {
        val message = pgoModeInfoMessage(PgoMode.Use("/host/default.profdata"), llvmProfdata = "/llvm/bin/llvm-profdata")
        assertTrue(message.startsWith("PGO: mode=use (profdata=/host/default.profdata); "), message)
    }

    // endregion

    // region profile runtime linkage

    @Test
    fun `runtime linkage - archive path follows clang resource dir layout`() {
        assertEquals(
                "/toolchain/lib/clang/19/lib/aarch64-linux-ohos/libclang_rt.profile.a",
                ohosProfileRuntimeArchivePath("/toolchain", "19"),
        )
    }

    @Test
    fun `runtime linkage - off and use never resolve the archive`() {
        listOf(PgoMode.Off, PgoMode.Use("/host/default.profdata")).forEach { mode ->
            LinkerOutputKind.entries.forEach { kind ->
                assertSame(
                        ProfileRuntimeLinkage.NONE,
                        profileRuntimeLinkage(mode, kind) { error("archive must not be resolved for $mode") },
                )
            }
        }
    }

    @Test
    fun `runtime linkage - dynamic library and executable force profile runtime symbol`() {
        listOf(LinkerOutputKind.DYNAMIC_LIBRARY, LinkerOutputKind.EXECUTABLE).forEach { kind ->
            val linkage = profileRuntimeLinkage(PgoMode.Generate("/data/pgo"), kind) { "/rt/libclang_rt.profile.a" }
            assertEquals(listOf("-u__llvm_profile_runtime", "/rt/libclang_rt.profile.a"), linkage.linkerArgs)
            assertEquals(emptyList<String>(), linkage.staticLibraries)
        }
    }

    @Test
    fun `runtime linkage - static library embeds archive without linker flags`() {
        val linkage = profileRuntimeLinkage(PgoMode.Generate("/data/pgo"), LinkerOutputKind.STATIC_LIBRARY) {
            "/rt/libclang_rt.profile.a"
        }
        assertEquals(emptyList<String>(), linkage.linkerArgs)
        assertEquals(listOf("/rt/libclang_rt.profile.a"), linkage.staticLibraries)
    }

    @Test
    fun `runtime linkage - archive resolved once`() {
        var calls = 0
        profileRuntimeLinkage(PgoMode.Generate("/data/pgo"), LinkerOutputKind.DYNAMIC_LIBRARY) {
            calls++
            "/rt/libclang_rt.profile.a"
        }
        assertEquals(1, calls)
    }

    // endregion
}
