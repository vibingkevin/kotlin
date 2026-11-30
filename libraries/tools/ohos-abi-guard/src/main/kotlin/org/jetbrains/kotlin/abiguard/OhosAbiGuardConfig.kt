/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import org.jetbrains.kotlin.abi.tools.KlibTarget
import java.io.File

internal const val KLIB_DUMP_SUFFIX = ".klib.api"
internal const val STDLIB_ARTIFACT = "stdlib"

internal enum class PlatformLibsMode {
    ALL,
    SAMPLE,
    SKIP,
    ;

    companion object {
        fun parse(value: String): PlatformLibsMode = when (value.lowercase()) {
            "all" -> ALL
            "sample" -> SAMPLE
            "skip" -> SKIP
            else -> configError("Unknown platformLibsMode: $value (use all|sample|skip)")
        }
    }
}

internal data class OhosTargetSpec(
    val konanName: String,
    val klibTarget: KlibTarget,
) {
    val dumpDirName: String get() = klibTarget.targetName
}

internal const val WHITELIST_FILE_NAME = "whitelist.txt"
internal const val MERGE_WHITELIST_FILE_NAME = "merge-whitelist.txt"
internal val PRESERVED_BASELINE_NAMES = setOf("README.md", WHITELIST_FILE_NAME, MERGE_WHITELIST_FILE_NAME)

internal data class OhosAbiGuardConfig(
    val klibRoot: File,
    val baselineDir: File,
    val currentDir: File,
    val reportDir: File,
    val targets: List<OhosTargetSpec>,
    val platformLibsMode: PlatformLibsMode,
    val skipIfNoBaseline: Boolean,
    val failOnStdlibFork: Boolean,
    val failOnPlatformFork: Boolean,
    val whitelist: OhosAbiWhitelist = OhosAbiWhitelist.EMPTY,
    val mergeWhitelist: OhosAbiWhitelist = OhosAbiWhitelist.EMPTY,
) {
    /**
     * Stdlib lives under `common/default/` in dist, but [org.jetbrains.kotlin.library.loader.KlibLoader]
     * expects the klib root (`common/`), not the component directory (`common/default/`).
     */
    val stdlibKlib: File
        get() {
            val commonRoot = klibRoot.resolve("common")
            if (commonRoot.resolve("default").isDirectory) return commonRoot
            val legacyStdlibRoot = klibRoot.resolve("common/stdlib")
            if (legacyStdlibRoot.resolve("default").isDirectory) return legacyStdlibRoot
            return commonRoot
        }

    fun platformDir(konanName: String): File = klibRoot.resolve("platform").resolve(konanName)

    companion object {
        val DEFAULT_TARGETS = listOf(
            OhosTargetSpec("ohos_arm64", KlibTarget.fromKonanTargetName("ohos_arm64")),
            OhosTargetSpec("ohos_x64", KlibTarget.fromKonanTargetName("ohos_x64")),
        )
    }
}
