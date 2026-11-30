/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.llvm.coverage

import org.jetbrains.kotlin.lexer.KotlinLexer
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrBody
import java.io.File

/** Lex tokens, rather than stripping comments with regexes (strings may contain comment delimiters). */
internal fun coverageExecutableLines(source: String): Set<Int> {
    val starts = buildList { add(0); source.forEachIndexed { index, char -> if (char == '\n') add(index + 1) } }
    fun line(offset: Int): Int = starts.binarySearch(offset).let { if (it >= 0) it + 1 else -it - 1 }
    val result = mutableSetOf<Int>()
    val lexer = KotlinLexer()
    lexer.start(source)
    val punctuation = setOf(KtTokens.LBRACE, KtTokens.RBRACE, KtTokens.LPAR, KtTokens.RPAR,
            KtTokens.LBRACKET, KtTokens.RBRACKET, KtTokens.COMMA, KtTokens.SEMICOLON)
    while (lexer.tokenType != null) {
        val type = lexer.tokenType
        if (type != KtTokens.WHITE_SPACE && !KtTokens.COMMENTS.contains(type) && type !in punctuation) {
            result.addAll(line(lexer.tokenStart)..line((lexer.tokenEnd - 1).coerceAtLeast(lexer.tokenStart)))
        }
        lexer.advance()
    }
    return result
}

/** Skipped regions do not own counters and do not contribute to line/region denominators. */
internal fun coverageSourceLines(file: IrFile): Set<Int>? =
        try {
            File(file.fileEntry.name).takeIf { it.isFile }?.readText()?.let(::coverageExecutableLines)
        } catch (_: java.io.IOException) {
            null
        }

internal fun coverageSkippedRegions(
        regions: Map<IrElement, Region>,
        sourceLines: (IrFile) -> Set<Int>? = ::coverageSourceLines,
): List<Region> =
        regions.entries.groupBy { it.value.file }.flatMap { group ->
            val file = group.key
            val entries = group.value
            val executable = sourceLines(file) ?: buildSet {
                // A linked KLIB need not have its original sources on the compilation host.
                // Use executable IR anchors; never treat a whole body span as executable text.
                entries.forEach { entry ->
                    val element = entry.key
                    val region = entry.value
                    if (element !is IrBody && element !is IrContainerExpression) {
                        add(file.fileEntry.getLineNumber(element.startOffset) + 1)
                        if (element is IrConst) addAll(region.startLineAndColumn.first..region.endLineAndColumn.first)
                    }
                }
            }
            val starts = file.fileEntry.lineStartOffsets
            val firstLine = file.fileEntry.firstRelevantLineIndex + 1
            val spans = entries.map { it.value.startOffset until it.value.endOffset }
            coverageCandidateLineIndices(starts, spans.minOf { it.first }, spans.maxOf { it.last } + 1).mapNotNull { index ->
                val start = starts[index]
                val end = if (index + 1 < starts.size) starts[index + 1] else file.fileEntry.maxOffset
                if (index + firstLine in executable || start >= end || spans.none { start < it.last + 1 && end > it.first }) null
                else Region.fromOffset(start, end, file, RegionKind.Skipped)
            }
        }

/** Restrict scanning to lines intersecting the region envelope; disjoint spans are checked by the caller. */
internal fun coverageCandidateLineIndices(starts: IntArray, startOffset: Int, endOffset: Int): IntRange {
    if (starts.isEmpty() || startOffset >= endOffset) return IntRange.EMPTY
    val start = starts.binarySearch(startOffset).let { if (it >= 0) it else (-it - 2).coerceAtLeast(0) }
    val end = starts.binarySearch(endOffset).let { if (it >= 0) it else -it - 1 }
    return start until end
}
