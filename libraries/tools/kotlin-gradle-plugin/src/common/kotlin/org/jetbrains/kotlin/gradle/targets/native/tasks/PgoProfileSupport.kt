/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.tasks

import java.io.File
import java.nio.file.InvalidPathException

private const val PROFILE_USE_BINARY_OPTION = "profile-use"

/**
 * Resolves a `profile-use` `.profdata` path against [rootDir] (the Gradle root project directory) unless it is absolute.
 * Absoluteness follows the host platform rules of [java.nio.file.Path] (e.g. `C:\` / UNC paths on Windows).
 * The compiler process working directory is not stable, so relative paths must not reach it.
 */
internal fun resolvePgoProfileUsePath(path: String, rootDir: File): String {
    if (path.isBlank()) return path
    return try {
        rootDir.toPath().resolve(path).normalize().toString()
    } catch (_: InvalidPathException) {
        path
    }
}

internal fun resolvePgoProfileUseBinaryOptions(binaryOptions: Map<String, String>, rootDir: File): Map<String, String> =
    binaryOptions.mapValues { (name, value) ->
        if (name == PROFILE_USE_BINARY_OPTION) resolvePgoProfileUsePath(value, rootDir) else value
    }

internal fun resolvePgoProfileUseArgument(argument: String, rootDir: File): String {
    val (name, value) = argument.takeBinaryOption() ?: return argument
    if (name != PROFILE_USE_BINARY_OPTION) return argument
    return "-Xbinary=$PROFILE_USE_BINARY_OPTION=${resolvePgoProfileUsePath(value, rootDir)}"
}

/**
 * `.profdata` files consumed by `-Xbinary=profile-use=<path>`, from both [binaryOptions] and `-Xbinary=` [freeCompilerArgs],
 * resolved like [resolvePgoProfileUsePath].
 * The compiler reads the file content, so link tasks must track it as an input, not only the argument string.
 */
internal fun pgoProfileUsePaths(
    binaryOptions: Map<String, String>,
    freeCompilerArgs: List<String>,
    rootDir: File,
): List<String> = buildList {
    binaryOptions[PROFILE_USE_BINARY_OPTION]?.let(::add)
    freeCompilerArgs.forEach { argument ->
        argument.takeBinaryOption()?.let { (name, value) ->
            if (name == PROFILE_USE_BINARY_OPTION) add(value)
        }
    }
}.filter { it.isNotBlank() }.map { resolvePgoProfileUsePath(it, rootDir) }.distinct()
