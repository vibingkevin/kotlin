/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import java.io.File

/**
 * Extra ignore rules on top of abi-tools' public-visibility dump.
 *
 * Visibility (not configured here):
 * - ordinary `internal` / `private` never enter `.klib.api`
 * - `public` and `@PublishedApi internal` do enter and stay gated unless listed below
 *
 * [OhosAbiGuardConfig.whitelist] is applied when comparing dumps to the baseline.
 * [OhosAbiGuardConfig.mergeWhitelist] is applied only after cross-target merge,
 * so known arm64/x64 forks can be ignored without hiding the same symbols from check.
 */
internal data class OhosAbiWhitelist(
    val source: File?,
    val excludePackages: List<String>,
    val excludeClasses: List<String>,
    val ignoreSignatures: List<String>,
    val keepClasses: List<String>,
    val keepSignatures: List<String>,
) {
    val isEmpty: Boolean
        get() = excludePackages.isEmpty() &&
            excludeClasses.isEmpty() &&
            ignoreSignatures.isEmpty()

    val ruleCount: Int
        get() = excludePackages.size + excludeClasses.size + ignoreSignatures.size +
            keepClasses.size + keepSignatures.size

    fun shouldDrop(qualifiedName: String, signature: String): Boolean {
        if (isEmpty) return false
        if (keepClasses.any { matchGlob(it, qualifiedName) }) return false
        if (keepSignatures.any { matchGlob(it, signature) }) return false
        if (excludePackages.any { matchGlob(it, qualifiedName) }) return true
        if (excludeClasses.any { it == qualifiedName || matchGlob(it, qualifiedName) }) return true
        if (ignoreSignatures.any { it == signature || matchGlob(it, signature) }) return true
        return false
    }

    fun shouldIgnoreDeclaration(preview: String): Boolean {
        if (isEmpty) return false
        val signature = signatureOf(preview)
        return shouldDrop(qualifiedNameOf(signature), signature)
    }

    fun filterDump(text: String): String {
        if (isEmpty) return text
        var excludedDepth: Int? = null
        var keptDepth: Int? = null
        return buildString {
            for (line in text.lineSequence()) {
                // Blank lines carry no ABI information; normalize them so removing a declaration
                // cannot leave a formatting-only difference against a dump where it is absent.
                if (line.isBlank()) continue
                val depth = line.takeWhile { it == ' ' }.length
                val trimmed = line.trimStart()
                val excluded = excludedDepth
                if (excluded != null) {
                    if (depth > excluded) continue
                    excludedDepth = null
                    if (depth == excluded && trimmed == "}") continue
                }
                if (keptDepth?.let { depth <= it } == true) keptDepth = null
                if (keptDepth == null && line.contains(" // ")) {
                    val signature = signatureOf(line)
                    val name = qualifiedNameOf(signature)
                    if (shouldDrop(name, signature)) {
                        excludedDepth = depth
                        continue
                    }
                    if (keepClasses.any { matchGlob(it, name) } || keepSignatures.any { matchGlob(it, signature) }) {
                        keptDepth = depth
                    }
                }
                appendLine(line)
            }
        }
    }

    companion object {
        val EMPTY: OhosAbiWhitelist = OhosAbiWhitelist(null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        fun load(file: File): OhosAbiWhitelist {
            if (!file.isFile) return EMPTY.copy(source = file)
            val excludePackages = mutableListOf<String>()
            val excludeClasses = mutableListOf<String>()
            val ignoreSignatures = mutableListOf<String>()
            val keepClasses = mutableListOf<String>()
            val keepSignatures = mutableListOf<String>()
            file.readLines().forEachIndexed { index, raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
                val split = line.split(Regex("\\s+"), limit = 2)
                if (split.size != 2) {
                    configError("Invalid whitelist line ${index + 1} in ${file.absolutePath}: $raw")
                }
                val directive = split[0]
                val value = split[1].trim()
                if (value.isEmpty()) {
                    configError("Empty whitelist value at line ${index + 1} in ${file.absolutePath}")
                }
                when (directive) {
                    "exclude-package" -> excludePackages += normalizePackagePattern(value)
                    "exclude-class" -> excludeClasses += value
                    "ignore-signature" -> ignoreSignatures += value
                    "keep-class" -> keepClasses += value
                    "keep-signature" -> keepSignatures += value
                    else -> configError(
                        "Unknown whitelist directive '$directive' at line ${index + 1} in ${file.absolutePath}. " +
                            "Use exclude-package|exclude-class|ignore-signature|keep-class|keep-signature"
                    )
                }
            }
            return OhosAbiWhitelist(file, excludePackages, excludeClasses, ignoreSignatures, keepClasses, keepSignatures)
        }

        internal fun normalizePackagePattern(pattern: String): String {
            if (pattern.contains('*') || pattern.contains('?')) return pattern
            return "$pattern.**"
        }

        internal fun matchGlob(pattern: String, value: String): Boolean = globToRegex(pattern).matches(value)

        internal fun globToRegex(pattern: String): Regex {
            val sb = StringBuilder("^")
            var i = 0
            while (i < pattern.length) {
                when {
                    pattern.startsWith("**", i) -> {
                        sb.append(".*")
                        i += 2
                    }
                    pattern[i] == '*' -> {
                        sb.append("[^.]*")
                        i++
                    }
                    pattern[i] == '?' -> {
                        sb.append('.')
                        i++
                    }
                    else -> {
                        val c = pattern[i]
                        if (c in ".()[]{}+^$|\\") sb.append('\\')
                        sb.append(c)
                        i++
                    }
                }
            }
            sb.append('$')
            return sb.toString().toRegex()
        }
    }
}

internal fun signatureOf(firstLine: String): String {
    val declaration = withoutNativeLayout(firstLine)
    val idx = declaration.lastIndexOf(" // ")
    return if (idx >= 0) declaration.substring(idx + 4).trim() else declaration.trim()
}

internal fun qualifiedNameOf(signature: String): String {
    val raw = signature.substringBefore('|')
    return raw.replace('/', '.')
}
