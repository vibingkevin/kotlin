/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.tasks

import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.File

internal fun shouldCopyOhosLibCrt(
    target: KonanTarget,
    binaryOptions: Map<String, String>,
    freeCompilerArgs: List<String>,
): Boolean {
    if (target != KonanTarget.OHOS_ARM64) return false

    val effectiveBinaryOptions = binaryOptions.toMutableMap()
    freeCompilerArgs.forEach { argument ->
        argument.takeBinaryOption()?.let { (name, value) ->
            effectiveBinaryOptions[name] = value
        }
    }

    val requiresCrt = effectiveBinaryOptions["gc"] == "cmc"
    val emitsRuntime = effectiveBinaryOptions["emitRuntime"] == "true"
    val emitsStdlib = effectiveBinaryOptions["emitStdlib"] == "true"
    val isOutputModule = "outputModule" in effectiveBinaryOptions

    // 1. CRT sidecar only when the link explicitly opts into CMC / runtime MM switch.
    if (!requiresCrt) return false
    // 2. emitRuntime alone is sufficient; emitStdlib / outputModule vetoes do not apply.
    if (emitsRuntime) return true
    // 3. std link never ships libcrt next to libstd.so.
    if (emitsStdlib) return false
    // 4. modular kn link never ships libcrt next to libkn.so.
    if (isOutputModule) return false
    // Non-modular kn / other business links without the flags above.
    return true
}

internal fun copyOhosLibCrt(source: File, destinationDirectory: File) {
    check(source.isFile) {
        "libcrt.so not found at ${source.absolutePath}. " +
                "-Xbinary=gc=cmc requires a CRT-enabled distribution."
    }
    source.copyTo(destinationDirectory.resolve("libcrt.so"), overwrite = true)
}

internal fun String.takeBinaryOption(): Pair<String, String>? {
    val option = removePrefix("-Xbinary=").takeIf { startsWith("-Xbinary=") } ?: return null
    val separator = option.indexOf('=')
    if (separator <= 0) return null

    return option.substring(0, separator) to option.substring(separator + 1)
}
