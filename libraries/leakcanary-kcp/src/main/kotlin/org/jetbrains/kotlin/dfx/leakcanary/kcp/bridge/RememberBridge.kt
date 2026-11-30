/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge

/**
 * FIR -> IR bridge.
 * - Remember -> TrackRememberProxy (Composable only)
 * - Job -> registerJobForAutomaticLeakWatch (any function with launch)
 */
object RememberBridge {
    enum class TargetKind {
        Remember,
        Job,
    }

    data class VarInfo(
        val filePath: String,
        val startOffset: Int,
        val endOffset: Int,
        val varName: String,
        val kind: TargetKind,
    ) {
        // Offsets identify the declaration: two functions in one file can declare the same local name.
        override fun equals(other: Any?) =
            other is VarInfo &&
                filePath == other.filePath &&
                startOffset == other.startOffset &&
                endOffset == other.endOffset &&
                varName == other.varName &&
                kind == other.kind

        override fun hashCode(): Int {
            var result = filePath.hashCode()
            result = result * 31 + startOffset
            result = result * 31 + endOffset
            result = result * 31 + varName.hashCode()
            return result * 31 + kind.hashCode()
        }
    }

    val varsByFile = mutableSetOf<VarInfo>()

    fun reset() {
        varsByFile.clear()
    }

    fun add(
        filePath: String,
        startOffset: Int,
        endOffset: Int,
        varName: String,
        kind: TargetKind,
    ) {
        varsByFile.add(VarInfo(filePath, startOffset, endOffset, varName, kind))
        println(
            "[leakcanary-kcp fir] add target: kind=$kind file=$filePath " +
                "var=$varName range=[$startOffset,$endOffset]",
        )
    }
}
