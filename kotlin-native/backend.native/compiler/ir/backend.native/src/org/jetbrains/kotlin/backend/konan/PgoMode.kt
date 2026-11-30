/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.LinkerOutputKind
import java.io.File

/**
 * IR-PGO mode for Kotlin/Native (OHOS arm64 Release O3 / LTO O3).
 *
 * Matches `-Xbinary=profile-generate=<dir>` (`=` alone → default dir) and `-Xbinary=profile-use=<profdata>`.
 */
sealed class PgoMode {
    /** PGO options passed to `LLVMKotlinRunPasses` for the given [stage], or `null` when PGO does not apply. */
    abstract fun passOptions(stage: PgoPipelineStage): PgoPassOptions?

    data object Off : PgoMode() {
        override fun passOptions(stage: PgoPipelineStage): PgoPassOptions? = null
    }

    /**
     * Instrument IR and emit counters. [deviceOutputDir] and [PROFILE_RAW_FILENAME_PATTERN]
     * are embedded as the compile-time profile filename (`__llvm_profile_filename`),
     * `<dir>/default_%p_%m.profraw` (aligned with CPF compiler-rt).
     *
     * Runtime expands `%p` to the process id and `%m` to the in-process merge slot;
     * e.g. `default_12345_9876543210_0.profraw`. SIGUSR2 overwrites that resolved
     * path (no cross-window merge) via CPF `dumpProfileOnSignal`.
     */
    data class Generate(val deviceOutputDir: String) : PgoMode() {
        val profileFilenamePattern: String
            get() = deviceOutputDir.trimEnd('/') + "/" + PROFILE_RAW_FILENAME_PATTERN

        override fun passOptions(stage: PgoPipelineStage): PgoPassOptions = when (stage) {
            PgoPipelineStage.MODULE -> PgoPassOptions(PgoPassAction.IR_INSTR, profileFilenamePattern)
            PgoPipelineStage.LTO -> PgoPassOptions(PgoPassAction.IR_FINALIZE, profilePath = null)
        }
    }

    /** Consume a host-side merged `.profdata` during `default<O3>`. */
    data class Use(val profdataPath: String) : PgoMode() {
        override fun passOptions(stage: PgoPipelineStage): PgoPassOptions? = when (stage) {
            PgoPipelineStage.MODULE -> PgoPassOptions(PgoPassAction.IR_USE, profdataPath)
            PgoPipelineStage.LTO -> null
        }
    }

    companion object {
        /** LLVM instr profile pattern (not the literal on-disk name after `%p` / `%m` expansion). */
        const val PROFILE_RAW_FILENAME_PATTERN: String = "default_%p_%m.profraw"
    }
}

/** LLVM pipelines that take part in PGO: `llvm-default` ([MODULE]) and `llvm-lto` ([LTO]). */
enum class PgoPipelineStage {
    MODULE,
    LTO,
}

/** `PGOAction` of `LLVMKotlinRunPasses`; [llvmName] must stay in sync with `CAPIExtensions.cpp`. */
enum class PgoPassAction(val llvmName: String) {
    IR_INSTR("IRInstr"),
    IR_USE("IRUse"),
    IR_FINALIZE("IRFinalize"),
}

data class PgoPassOptions(val action: PgoPassAction, val profilePath: String?)

/**
 * Resolves [PgoMode] from the raw `profile-generate` / `profile-use` binary option values.
 * Non-Release links (e.g. debug binaries of a target configured with PGO options) report via [warn] and fall back to [PgoMode.Off].
 * [fail] reports an argument error and must not return.
 */
internal fun resolvePgoMode(
        profileGenerate: String?,
        profileUse: String?,
        target: KonanTarget,
        optimizationsEnabled: Boolean,
        hasCustomLlvmPasses: Boolean,
        isFinalBinary: Boolean,
        produceName: String,
        enableReleaseBinaryCache: Boolean,
        splitBCfile: UInt,
        incrementalCompilation: Boolean,
        warn: (String) -> Unit,
        fail: (String) -> Nothing,
): PgoMode {
    if (profileGenerate == null && profileUse == null) return PgoMode.Off

    if (profileGenerate != null && profileUse != null) {
        fail("Conflicting binary options: profile-generate and profile-use are mutually exclusive")
    }
    if (profileGenerate != null && profileGenerate.isBlank()) {
        fail(BinaryOptions.PROFILE_GENERATE_EMPTY_VALUE_ERROR)
    }
    if (!optimizationsEnabled) {
        warn("PGO options are ignored for non-Release builds; PGO applies only to Release (-opt) final binaries")
        return PgoMode.Off
    }
    if (incrementalCompilation) {
        fail(
                "PGO is not supported together with incremental compilation (-Xenable-incremental-compilation); " +
                        "disable incremental compilation for Release binaries, or disable PGO.",
        )
    }
    if (splitBCfile != 1u) {
        fail("PGO is not supported together with -Xbinary=splitBCfile=$splitBCfile; remove splitBCfile, or disable PGO.")
    }
    if (enableReleaseBinaryCache) {
        fail(
                "PGO is incompatible with -Xbinary=enableReleaseBinaryCache=true; " +
                        "use PGO cache flavor isolation without release binary cache, or disable PGO.",
        )
    }
    if (target != KonanTarget.OHOS_ARM64) {
        fail("PGO is only supported on ohos_arm64 (got ${target.name})")
    }
    if (hasCustomLlvmPasses) {
        fail("PGO is not supported together with custom -Xllvm-module-passes / -Xllvm-lto-passes")
    }
    if (!isFinalBinary) {
        fail(
                "PGO is only supported when linking a final binary (program, dynamic/static library, framework, test bundle); " +
                        "got produce=$produceName. Remove profile-generate/profile-use for klibs and cache builds.",
        )
    }

    if (profileGenerate != null) {
        val dir = profileGenerate
        if (!dir.startsWith('/')) {
            fail("profile-generate directory must be an absolute on-device path (start with '/'): '$dir'")
        }
        if (dir.contains('\u0000') || dir.endsWith(".profraw", ignoreCase = true) ||
                dir.endsWith(".profdata", ignoreCase = true)
        ) {
            fail("profile-generate expects a writable on-device directory, not a file path: '$dir'")
        }
        return PgoMode.Generate(dir)
    }

    val profdataPath = profileUse!!
    if (profdataPath.isBlank()) {
        fail("profile-use requires a host-readable .profdata file path")
    }
    val profdata = File(profdataPath)
    if (!profdata.isFile || !profdata.canRead()) {
        fail("profile-use file is missing or unreadable: '$profdataPath'")
    }
    return PgoMode.Use(profdata.absolutePath)
}

/** Build log line pointing developers at the `llvm-profdata` matching this compiler's LLVM. */
internal fun pgoModeInfoMessage(mode: PgoMode, llvmProfdata: String): String {
    val modeLabel = when (mode) {
        is PgoMode.Generate -> "generate (device dir=${mode.deviceOutputDir}, pattern=${mode.profileFilenamePattern})"
        is PgoMode.Use -> "use (profdata=${mode.profdataPath})"
        PgoMode.Off -> "off"
    }
    return "PGO: mode=$modeLabel; host llvm-profdata=$llvmProfdata " +
            "(merge with: $llvmProfdata merge <profraw...> -o default.profdata)"
}

/**
 * Profile runtime linkage for OHOS `profile-generate`, equivalent to clang's `ToolChain::addProfileRTLibs`:
 * programs and dynamic libraries force `__llvm_profile_runtime` and link the archive;
 * static libraries embed the archive so the final consumer link pulls it in.
 * Kept in the backend so `native/utils` / bootstrap stay free of PGO-specific linking.
 */
internal class ProfileRuntimeLinkage(val linkerArgs: List<String>, val staticLibraries: List<String>) {
    companion object {
        val NONE = ProfileRuntimeLinkage(emptyList(), emptyList())
    }
}

internal fun ohosProfileRuntimeArchivePath(targetToolchain: String, llvmVersion: String): String =
        "$targetToolchain/lib/clang/$llvmVersion/lib/aarch64-linux-ohos/libclang_rt.profile.a"

internal fun profileRuntimeLinkage(
        pgoMode: PgoMode,
        linkerOutput: LinkerOutputKind,
        profileRuntimeArchive: () -> String,
): ProfileRuntimeLinkage {
    if (pgoMode !is PgoMode.Generate) return ProfileRuntimeLinkage.NONE
    val archive = profileRuntimeArchive()
    return if (linkerOutput == LinkerOutputKind.STATIC_LIBRARY) {
        ProfileRuntimeLinkage(linkerArgs = emptyList(), staticLibraries = listOf(archive))
    } else {
        ProfileRuntimeLinkage(linkerArgs = listOf("-u__llvm_profile_runtime", archive), staticLibraries = emptyList())
    }
}
