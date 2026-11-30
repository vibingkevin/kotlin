/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

private const val NATIVE_LAYOUT_PREFIX = " /* native-layout: "

internal fun withoutNativeLayout(line: String): String =
    if (line.endsWith(" */")) line.substringBefore(NATIVE_LAYOUT_PREFIX) else line

/** Stable declaration identity plus readable layout, independent of dump formatting order. */
internal fun nativeLayoutSnapshot(text: String): String = text.lineSequence()
    .filter { it.contains(NATIVE_LAYOUT_PREFIX) && it.endsWith(" */") }
    .map { line -> signatureOf(line) + line.substring(line.indexOf(NATIVE_LAYOUT_PREFIX)) }
    .distinct().sorted().joinToString("\n", postfix = "\n")
