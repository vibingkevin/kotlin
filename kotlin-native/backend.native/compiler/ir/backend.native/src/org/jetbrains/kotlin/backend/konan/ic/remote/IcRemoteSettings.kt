/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.jetbrains.kotlin.backend.konan.NativeSecondStageCompilationConfig
import org.jetbrains.kotlin.backend.konan.util.compilerFingerprint
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.konan.config.icRemoteNamespace
import org.jetbrains.kotlin.konan.config.icRemotePush
import org.jetbrains.kotlin.konan.config.icRemoteTokenRead
import org.jetbrains.kotlin.konan.config.icRemoteTokenWrite
import org.jetbrains.kotlin.konan.config.icRemoteUrl
import java.net.URI

internal class IcRemoteSettings(
    val baseUri: URI,
    val namespace: String,
    val compilerFingerprint: String,
    val flavor: String,
    val binaryName: String,
    val isPull: Boolean,
    val isPush: Boolean,
    val readToken: String?,
    val writeToken: String?,
) {
    companion object {
        fun load(config: NativeSecondStageCompilationConfig): IcRemoteSettings? {
            val url = config.configuration.icRemoteUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val icDir = config.incrementalCacheDirectory
            val flavor = icDir?.name ?: config.autoCacheDirectory.name
            val binaryName = icDir?.parentFile?.name ?: "unknown"
            val isPush = config.configuration.icRemotePush
            val readToken = config.configuration.icRemoteTokenRead?.trim()?.takeIf { it.isNotEmpty() }
            val writeToken = config.configuration.icRemoteTokenWrite?.trim()?.takeIf { it.isNotEmpty() }
            val namespace = config.configuration.icRemoteNamespace?.trim()?.takeIf { it.isNotEmpty() } ?: "default"

            val probe = IcRemoteHttp.probeNamespace(uri, namespace, readToken, config.configuration)
            val isPull = when (probe) {
                IcRemoteProbeResult.UNREACHABLE -> {
                    config.configuration.report(
                        CliDiagnostics.KONAN_ARGUMENT_WARNING,
                        "Native IC remote: disabled, url unreachable ($uri)",
                    )
                    return null
                }
                IcRemoteProbeResult.NOT_FOUND -> {
                    config.configuration.report(
                        CliDiagnostics.KONAN_ARGUMENT_WARNING,
                        "Native IC remote: no cache available to pull under namespace=$namespace (url=$uri)",
                    )
                    if (!isPush) return null
                    false
                }
                IcRemoteProbeResult.UNAUTHORIZED -> {
                    config.configuration.report(
                        CliDiagnostics.KONAN_ARGUMENT_WARNING,
                        "Native IC remote: auth failed (HTTP 401), pull disabled (namespace=$namespace, url=$uri)",
                    )
                    if (!isPush) return null
                    false
                }
                IcRemoteProbeResult.REACHABLE -> true
            }

            return IcRemoteSettings(
                baseUri = uri,
                namespace = namespace,
                compilerFingerprint = config.distribution.compilerFingerprint,
                flavor = flavor,
                binaryName = binaryName,
                isPull = isPull,
                isPush = isPush,
                readToken = readToken,
                writeToken = writeToken,
            )
        }
    }
}
