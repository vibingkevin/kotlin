/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native

internal const val KONAN_DEPENDENCIES_URL_KEY = "dependenciesUrl"

private const val OVERRIDE_KONAN_PROPERTIES_FLAG = "-Xoverride-konan-properties"

/**
 * One free argument for kotlinc-native. The compiler accepts `flag=value` in a single token.
 * Empty when the URL is unset, or when [existingArgs] already overrides [KONAN_DEPENDENCIES_URL_KEY].
 * A second flag is used when another konan property is already overridden: the compiler appends repeated flags.
 */
internal fun dependenciesUrlOverrideArguments(existingArgs: List<String>, dependenciesUrl: String?): List<String> {
    val url = dependenciesUrl?.takeIf { it.isNotEmpty() } ?: return emptyList()
    if (existingArgs.containsDependenciesUrlOverride()) return emptyList()
    return listOf("$OVERRIDE_KONAN_PROPERTIES_FLAG=$KONAN_DEPENDENCIES_URL_KEY=$url")
}

/**
 * cinterop and generate-platform use kotlinx.cli with the JVM prefix style.
 * That parser looks up the whole token as the option name and does not split on `=`,
 * so the property value has to be the next argument.
 */
internal fun MutableList<String>.appendDependenciesUrlOverride(dependenciesUrl: String?) {
    val url = dependenciesUrl?.takeIf { it.isNotEmpty() } ?: return
    if (containsDependenciesUrlOverride()) return
    add(OVERRIDE_KONAN_PROPERTIES_FLAG)
    add("$KONAN_DEPENDENCIES_URL_KEY=$url")
}

internal fun konanDependenciesUrlOverrides(dependenciesUrl: String?): Map<String, String>? =
    dependenciesUrl?.takeIf { it.isNotEmpty() }?.let { mapOf(KONAN_DEPENDENCIES_URL_KEY to it) }

private fun List<String>.containsDependenciesUrlOverride(): Boolean {
    forEachIndexed { index, arg ->
        val value = when {
            arg.startsWith("$OVERRIDE_KONAN_PROPERTIES_FLAG=") -> arg.substringAfter('=')
            arg == OVERRIDE_KONAN_PROPERTIES_FLAG -> getOrNull(index + 1)
            else -> null
        } ?: return@forEachIndexed
        val overridesDependenciesUrl = value.split(';').any { entry ->
            entry.substringBefore('=') == KONAN_DEPENDENCIES_URL_KEY
        }
        if (overridesDependenciesUrl) return true
    }
    return false
}
