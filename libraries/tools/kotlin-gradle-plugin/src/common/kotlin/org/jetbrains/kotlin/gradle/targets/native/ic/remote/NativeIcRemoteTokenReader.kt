/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.ic.remote

import org.gradle.api.logging.Logger
import org.jetbrains.kotlin.konan.target.HostManager
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermission

internal const val IC_REMOTE_TOKEN_READ_PROPERTY = "kotlin.native.ic.remote.token.read"
internal const val IC_REMOTE_TOKEN_WRITE_PROPERTY = "kotlin.native.ic.remote.token.write"

internal data class NativeIcRemoteTokens(
    val read: String?,
    val write: String?,
)

/**
 * Reads Native IC remote tokens only from `$GRADLE_USER_HOME/gradle.properties`
 * (default `~/.gradle/gradle.properties`). Other Gradle property sources are ignored.
 *
 * Tokens are accepted only when the file is a regular (non-symlink) file with no
 * group/other POSIX permissions; insecure permissions produce a warning, other
 * rejection cases are silent. Windows hosts never load tokens.
 *
 * Call this at task execution time so token changes are picked up even when
 * Configuration Cache reuses the task graph.
 */
internal fun readNativeIcRemoteTokensFromUserGradleProperties(
    gradleUserHomeDir: File,
    logger: Logger,
): NativeIcRemoteTokens {
    if (HostManager.hostIsMingw || !supportsPosixFilePermissions) {
        return NativeIcRemoteTokens(read = null, write = null)
    }

    val file = gradleUserHomeDir.resolve("gradle.properties")
    val path = file.toPath()
    // NOFOLLOW: treat dangling symlinks as present and reject them (silently).
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
        return NativeIcRemoteTokens(read = null, write = null)
    }
    if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        return NativeIcRemoteTokens(read = null, write = null)
    }

    val permissions = runCatching {
        Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)
    }.getOrNull() ?: return NativeIcRemoteTokens(read = null, write = null)
    if (permissions.any { it in GROUP_OR_OTHERS_PERMISSIONS }) {
        logger.warn(
            "Ignoring $IC_REMOTE_TOKEN_READ_PROPERTY / $IC_REMOTE_TOKEN_WRITE_PROPERTY from " +
                    "${file.absolutePath}: file must not be accessible by group or others"
        )
        return NativeIcRemoteTokens(read = null, write = null)
    }

    // Literal key=value parse (no java.util.Properties escapes) so '\' in tokens is kept as-is.
    val values = runCatching { readLiteralGradleProperties(file) }.getOrNull()
        ?: return NativeIcRemoteTokens(read = null, write = null)
    fun token(name: String): String? = values[name]?.trim()?.takeIf { it.isNotEmpty() }
    return NativeIcRemoteTokens(
        read = token(IC_REMOTE_TOKEN_READ_PROPERTY),
        write = token(IC_REMOTE_TOKEN_WRITE_PROPERTY),
    )
}

/**
 * Minimal `key=value` reader for user gradle.properties token lines.
 * Unlike [java.util.Properties], backslashes and unicode escapes are not interpreted.
 * Blank lines and `#` comments are ignored; the last occurrence of a key wins.
 */
private fun readLiteralGradleProperties(file: File): Map<String, String> {
    val result = linkedMapOf<String, String>()
    file.bufferedReader().useLines { lines ->
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf('=')
            if (separator <= 0) continue
            val key = line.substring(0, separator).trim()
            if (key.isEmpty()) continue
            result[key] = line.substring(separator + 1)
        }
    }
    return result
}

private val supportsPosixFilePermissions: Boolean by lazy {
    FileSystems.getDefault().supportedFileAttributeViews().contains("posix")
}

private val GROUP_OR_OTHERS_PERMISSIONS = setOf(
    PosixFilePermission.GROUP_READ,
    PosixFilePermission.GROUP_WRITE,
    PosixFilePermission.GROUP_EXECUTE,
    PosixFilePermission.OTHERS_READ,
    PosixFilePermission.OTHERS_WRITE,
    PosixFilePermission.OTHERS_EXECUTE,
)
