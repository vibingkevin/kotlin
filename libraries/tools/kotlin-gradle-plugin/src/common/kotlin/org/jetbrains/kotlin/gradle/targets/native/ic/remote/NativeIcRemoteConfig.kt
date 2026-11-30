/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.ic.remote

import org.gradle.api.Project
import org.gradle.api.logging.Logger
import org.jetbrains.kotlin.gradle.plugin.PropertiesProvider
import java.io.File
import java.io.Serializable
import java.net.URI

private const val DEFAULT_IC_REMOTE_NAMESPACE = "default"

internal const val IC_REMOTE_URL_ARG = "-Xic-remote-url"
internal const val IC_REMOTE_NAMESPACE_ARG = "-Xic-remote-namespace"
internal const val IC_REMOTE_PUSH_ARG = "-Xic-remote-push"
internal const val IC_REMOTE_TOKEN_READ_ARG = "-Xic-remote-token-read"
internal const val IC_REMOTE_TOKEN_WRITE_ARG = "-Xic-remote-token-write"

/**
 * Non-secret Native IC remote settings captured at configuration time.
 * Tokens are intentionally excluded and re-read at task execution.
 */
internal data class NativeIcRemoteCompilerArgs(
    val url: String,
    val namespace: String,
    val isPush: Boolean,
) : Serializable {
    fun toArgumentList(tokens: NativeIcRemoteTokens): List<String> = buildList {
        add("$IC_REMOTE_URL_ARG=$url")
        add("$IC_REMOTE_NAMESPACE_ARG=$namespace")
        if (isPush) add(IC_REMOTE_PUSH_ARG)
        if (tokens.read != null) add("$IC_REMOTE_TOKEN_READ_ARG=${tokens.read}")
        if (isPush && tokens.write != null) add("$IC_REMOTE_TOKEN_WRITE_ARG=${tokens.write}")
    }
}

/**
 * Resolves non-secret `kotlin.native.ic.remote.*` settings for konanc.
 * Returns null when remote IC is off or URL is missing/invalid.
 *
 * Tokens must be appended later via [NativeIcRemoteCompilerArgs.toArgumentList]
 * after [readNativeIcRemoteTokensFromUserGradleProperties] at execution time.
 */
internal fun resolveNativeIcRemoteCompilerArgs(project: Project): NativeIcRemoteCompilerArgs? {
    val props = PropertiesProvider(project)
    if (props.nativeIcRemote != true) return null

    val url = props.nativeIcRemoteUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (url == null) {
        project.logger.warn(
            "kotlin.native.ic.remote=true but kotlin.native.ic.remote.url is missing; " +
                    "remote IC sync disabled"
        )
        return null
    }
    // Must be absolute http(s) so konanc can open it via URI.toURL(); relative URIs parse but fail later.
    val uri = runCatching { URI(url) }.getOrNull()
    val scheme = uri?.scheme?.lowercase()
    if (uri == null || !uri.isAbsolute || scheme !in setOf("http", "https")) {
        project.logger.warn(
            "kotlin.native.ic.remote.url must be an absolute http(s) URI (got '$url'); " +
                    "remote IC sync disabled"
        )
        return null
    }

    val namespace = props.nativeIcRemoteNamespace?.trim()?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_IC_REMOTE_NAMESPACE
    val isPush = props.nativeIcRemotePush ?: false
    // lifecycle = visible at default Gradle log level (unlike logger.info).
    project.logger.lifecycle(
        "Native IC remote: enabled (url=$url, namespace=$namespace, push=$isPush)"
    )
    return NativeIcRemoteCompilerArgs(
        url = url,
        namespace = namespace,
        isPush = isPush,
    )
}

/**
 * Builds full `-Xic-remote-*` arguments, re-reading tokens from the user
 * `gradle.properties` on every call (task execution).
 */
internal fun NativeIcRemoteCompilerArgs.toCompilerArgumentsWithFreshTokens(
    gradleUserHomeDir: File,
    logger: Logger,
): List<String> = toArgumentList(
    readNativeIcRemoteTokensFromUserGradleProperties(gradleUserHomeDir, logger)
)

/**
 * Redacts secret Native IC remote arguments before logging.
 * Handles both `-Xic-remote-token-*=value` and separate flag/value forms.
 */
internal fun List<String>.redactNativeIcRemoteSecretsForLogging(): List<String> {
    if (isEmpty()) return this
    val result = ArrayList<String>(size)
    var i = 0
    while (i < size) {
        val arg = this[i]
        when {
            arg.startsWith("$IC_REMOTE_TOKEN_READ_ARG=") -> {
                result += "$IC_REMOTE_TOKEN_READ_ARG=***"
                i++
            }
            arg.startsWith("$IC_REMOTE_TOKEN_WRITE_ARG=") -> {
                result += "$IC_REMOTE_TOKEN_WRITE_ARG=***"
                i++
            }
            arg == IC_REMOTE_TOKEN_READ_ARG || arg == IC_REMOTE_TOKEN_WRITE_ARG -> {
                result += arg
                i++
                if (i < size) {
                    result += "***"
                    i++
                }
            }
            else -> {
                result += arg
                i++
            }
        }
    }
    return result
}
