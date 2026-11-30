/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import org.jetbrains.kotlin.abi.tools.AbiTools
import java.io.File

private const val TARGETS_LIST_PREFIX = "// Targets: ["

internal class OhosToolchainAbiChecker(
    private val config: OhosAbiGuardConfig,
    private val abiTools: AbiTools = AbiTools.getInstance(),
) {
    data class Result(
        val compared: Int,
        val missingBaseline: Int,
        val missingCurrent: Int,
        val diffs: List<String>,
        val forks: List<String>,
        val skipped: Boolean,
        val stdlibTargets: Int = 0,
        val stdlibCompared: Int = 0,
        val stdlibForks: List<String> = emptyList(),
        val platformCounts: List<String> = emptyList(),
        val platformCompared: Int = 0,
        val platformForks: List<String> = emptyList(),
        val mergeIgnoredForks: Int = 0,
    ) {
        val failed: Boolean
            get() = diffs.isNotEmpty() || missingCurrent > 0 || forks.isNotEmpty()
    }

    private data class ForkDetection(
        val targets: Int = 0,
        val compared: Int = 0,
        val forks: List<String> = emptyList(),
        val ignored: Int = 0,
    )

    fun check(currentDir: File = config.currentDir): Result =
        checkInternal(currentDir, compareBaseline = true, mergeCrossTarget = true)

    fun checkCrossTargetOnly(currentDir: File = config.currentDir): Result =
        checkInternal(currentDir, compareBaseline = false, mergeCrossTarget = true)

    private fun checkInternal(
        currentDir: File,
        compareBaseline: Boolean,
        mergeCrossTarget: Boolean,
    ): Result {
        config.reportDir.mkdirs()
        if (compareBaseline) {
            // Rebuild baseline reports, including when a previously changed library disappears.
            config.reportDir.listFiles()?.filter { it.isFile && it.name.endsWith(".diff") }?.forEach { it.delete() }
            config.reportDir.resolve("check-skipped.txt").delete()
        }
        val diffs = mutableListOf<String>()
        var compared = 0
        var missingBaseline = 0
        var missingCurrent = 0

        if (compareBaseline) {
            val baselineFiles = collectGuardFiles(config.baselineDir)
            if (baselineFiles.isEmpty()) {
                if (config.skipIfNoBaseline) {
                    val report = config.reportDir.resolve("check-skipped.txt")
                    report.writeText("No baseline under ${config.baselineDir.absolutePath}; skipped.\n")
                    return Result(0, 0, 0, emptyList(), emptyList(), skipped = true)
                }
                configError("No baseline dumps under ${config.baselineDir.absolutePath}. Run updateOhosToolchainAbi first.")
            }

            val currentFiles = collectGuardFiles(currentDir).associateBy { it.relativeTo(currentDir).invariantSeparatorsPath }
            for (baseline in baselineFiles) {
                val rel = baseline.relativeTo(config.baselineDir).invariantSeparatorsPath
                val current = currentFiles[rel]
                if (current == null) {
                    missingCurrent++
                    diffs += "MISSING_CURRENT $rel"
                    continue
                }
                val left = applyWhitelist(baseline, rel, "baseline")
                val right = applyWhitelist(current, rel, "current")
                val apiDiff = abiTools.filesDiff(left, right)
                // API exclusions must not suppress native layout changes.
                val layoutDiff = if (config.whitelist.isEmpty) null else {
                    val layoutLeft = writeLayoutSnapshot(baseline, rel, "baseline")
                    val layoutRight = writeLayoutSnapshot(current, rel, "current")
                    abiTools.filesDiff(layoutLeft, layoutRight)
                }
                val diff = listOfNotNull(apiDiff, layoutDiff).takeIf { it.isNotEmpty() }?.joinToString("\n")
                compared++
                if (diff != null) {
                    diffs += rel
                    config.reportDir.resolve(rel.replace('/', '_') + ".diff").apply {
                        parentFile.mkdirs()
                        writeText(diff)
                    }
                }
            }
            val baselineRels = baselineFiles.map { it.relativeTo(config.baselineDir).invariantSeparatorsPath }.toSet()
            for (rel in currentFiles.keys) {
                if (rel !in baselineRels) {
                    missingBaseline++
                    diffs += "NEW $rel"
                }
            }
        }

        var stdlib = ForkDetection()
        var platform = PlatformInventory()
        if (mergeCrossTarget) {
            stdlib = detectStdlibFork(currentDir)
            platform = detectPlatformInventory(currentDir)
        }

        val failingForks = buildList {
            if (config.failOnStdlibFork) addAll(stdlib.forks)
            addAll(platform.inventoryForks)
            if (config.failOnPlatformFork) addAll(platform.apiForks)
        }

        val reportName = if (compareBaseline) "check-report.txt" else "merge-report.txt"
        config.reportDir.resolve(reportName).writeText(buildString {
            if (compareBaseline) {
                appendLine("compared=$compared")
                appendLine("missingBaseline=$missingBaseline")
                appendLine("missingCurrent=$missingCurrent")
                appendLine("diffs=${diffs.size}")
                diffs.forEach { appendLine("DIFF $it") }
            }
            appendLine("stdlibTargets=${stdlib.targets}")
            appendLine("stdlibCompared=${stdlib.compared}")
            appendLine("stdlibForks=${stdlib.forks.size}")
            appendLine("platformLibs=${platform.counts.joinToString(",")}")
            appendLine("platformCompared=${platform.compared}")
            appendLine("platformForks=${platform.forks.size}")
            appendLine("forks=${failingForks.size}")
            appendLine("whitelist=${config.whitelist.source?.absolutePath ?: ""}")
            appendLine("whitelistRules=${config.whitelist.ruleCount}")
            appendLine("mergeWhitelist=${config.mergeWhitelist.source?.absolutePath ?: ""}")
            appendLine("mergeWhitelistRules=${config.mergeWhitelist.ruleCount}")
            appendLine("mergeIgnoredForks=${stdlib.ignored + platform.ignored}")
            stdlib.forks.forEach { appendLine("FORK $it") }
            platform.forks.forEach { appendLine("FORK $it") }
        })

        return Result(
            compared = compared,
            missingBaseline = missingBaseline,
            missingCurrent = missingCurrent,
            diffs = diffs,
            forks = failingForks,
            skipped = false,
            stdlibTargets = stdlib.targets,
            stdlibCompared = stdlib.compared,
            stdlibForks = stdlib.forks,
            platformCounts = platform.counts,
            platformCompared = platform.compared,
            platformForks = platform.forks,
            mergeIgnoredForks = stdlib.ignored + platform.ignored,
        )
    }

    fun updateFrom(currentDir: File = config.currentDir) {
        if (!currentDir.isDirectory) {
            configError("current dump dir does not exist: ${currentDir.absolutePath}")
        }
        config.baselineDir.mkdirs()
        config.baselineDir.listFiles()?.forEach { child ->
            if (child.name !in PRESERVED_BASELINE_NAMES) child.deleteRecursively()
        }
        currentDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(KLIB_DUMP_SUFFIX) }
            .forEach { file ->
                val rel = file.relativeTo(currentDir)
                val dest = config.baselineDir.resolve(rel.path)
                dest.parentFile.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
    }

    private fun detectStdlibFork(currentDir: File): ForkDetection {
        val dumps = config.targets.mapNotNull { target ->
            val file = currentDir.resolve(target.dumpDirName).resolve(STDLIB_ARTIFACT + KLIB_DUMP_SUFFIX)
            if (file.isFile) target to file else null
        }
        if (dumps.size < 2) return ForkDetection(targets = dumps.size)
        val detection = mergeDumps(
            files = dumps,
            artifactLabel = "stdlib.klib.api",
            reportStem = "stdlib",
            writeMergedAlways = true,
        )
        return ForkDetection(
            targets = dumps.size,
            compared = dumps.size - 1,
            forks = detection.forks.map { fork -> "stdlib ${fork.targetsLine} ${fork.declarationPreview}".trim() },
            ignored = detection.ignored.size,
        )
    }

    private data class PlatformInventory(
        val counts: List<String> = emptyList(),
        val compared: Int = 0,
        val inventoryForks: List<String> = emptyList(),
        val apiForks: List<String> = emptyList(),
        val ignored: Int = 0,
    ) {
        val forks: List<String> get() = inventoryForks + apiForks
    }

    private fun detectPlatformInventory(currentDir: File): PlatformInventory {
        if (config.platformLibsMode == PlatformLibsMode.SKIP || config.targets.isEmpty()) return PlatformInventory()
        val namesByTarget = config.targets.associate { target ->
            val dir = currentDir.resolve(target.dumpDirName)
            val names = dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(KLIB_DUMP_SUFFIX) && it.name != STDLIB_ARTIFACT + KLIB_DUMP_SUFFIX }
                ?.map { it.name.removeSuffix(KLIB_DUMP_SUFFIX) }
                ?.toSet()
                .orEmpty()
            target.dumpDirName to names
        }
        val counts = namesByTarget.entries.map { entry -> "${entry.key}=${entry.value.size}" }
        val inventoryForks = mutableListOf<String>()
        for (entry in namesByTarget) {
            if (entry.value.isEmpty()) inventoryForks += "MISSING_PLATFORM_LIBS ${entry.key}"
        }
        val firstName = config.targets.first().dumpDirName
        val first = namesByTarget[firstName].orEmpty()
        for (target in config.targets.drop(1)) {
            val other = namesByTarget[target.dumpDirName].orEmpty()
            if (first.size != other.size || first != other) {
                inventoryForks += "platformLib count $firstName=${first.size} ${target.dumpDirName}=${other.size}"
                (first - other).sorted().forEach { name -> inventoryForks += "MISSING ${target.dumpDirName} $name" }
                (other - first).sorted().forEach { name -> inventoryForks += "MISSING $firstName $name" }
            }
        }

        var commonNamesAcc: Set<String>? = null
        for (names in namesByTarget.values) {
            commonNamesAcc = if (commonNamesAcc == null) names else commonNamesAcc.intersect(names)
        }
        val commonNames = commonNamesAcc.orEmpty().sorted()
        val apiForks = mutableListOf<String>()
        val ignoredForks = mutableListOf<String>()
        var compared = 0
        for (name in commonNames) {
            val files = config.targets.mapNotNull { target ->
                val file = currentDir.resolve(target.dumpDirName).resolve(name + KLIB_DUMP_SUFFIX)
                if (file.isFile) target to file else null
            }
            if (files.size < 2) continue
            compared++
            val detection = mergeDumps(
                files = files,
                artifactLabel = "$name.klib.api",
                reportStem = "platform/$name",
                writeMergedAlways = false,
            )
            detection.forks.forEach { fork ->
                apiForks += "$name ${fork.targetsLine} ${fork.declarationPreview}".trim()
            }
            detection.ignored.forEach { fork ->
                ignoredForks += "$name ${fork.targetsLine} ${fork.declarationPreview}".trim()
            }
        }
        val forkFile = config.reportDir.resolve("merge/platform-fork.txt")
        val ignoredFile = config.reportDir.resolve("merge/platform-fork-ignored.txt")
        if (apiForks.isNotEmpty()) {
            forkFile.writeText(apiForks.joinToString(separator = "\n", postfix = "\n"))
        } else {
            forkFile.delete()
        }
        if (ignoredForks.isNotEmpty()) {
            ignoredFile.writeText(ignoredForks.joinToString(separator = "\n", postfix = "\n"))
        } else {
            ignoredFile.delete()
        }
        return PlatformInventory(
            counts = counts,
            compared = compared,
            inventoryForks = inventoryForks,
            apiForks = apiForks,
            ignored = ignoredForks.size,
        )
    }

    private data class MergeDetection(
        val forks: List<CrossTargetFork>,
        val ignored: List<CrossTargetFork> = emptyList(),
    )

    private fun mergeDumps(
        files: List<Pair<OhosTargetSpec, File>>,
        artifactLabel: String,
        reportStem: String,
        writeMergedAlways: Boolean,
    ): MergeDetection {
        val merged = abiTools.createKlibDump()
        for (item in files) {
            val target = item.first
            val file = item.second
            merged.merge(
                abiTools.loadKlibDump(
                    applyWhitelist(file, "${target.dumpDirName}/${file.name}", "merge")
                )
            )
        }
        val mergedFile = config.reportDir.resolve("merge/$reportStem.merged.klib.api")
        mergedFile.parentFile.mkdirs()
        merged.print(mergedFile)
        val mergedText = mergedFile.readText()
        val topTargets = parseMergedTopLevelTargets(mergedText)
        val rawForks = findCrossTargetForks(mergedText, topTargets)
        val partitioned = rawForks.partition { config.mergeWhitelist.shouldIgnoreDeclaration(it.declarationPreview) }
        val ignored = partitioned.first
        val forks = partitioned.second
        val forkFile = config.reportDir.resolve("merge/$reportStem-fork.txt")
        if (forks.isNotEmpty()) {
            forkFile.writeText(formatForkReport(artifactLabel, forks) + "\n")
        } else {
            forkFile.delete()
            if (!writeMergedAlways) mergedFile.delete()
        }
        return MergeDetection(forks = forks, ignored = ignored)
    }

    private data class CrossTargetFork(
        val lineNumber: Int,
        val targetsLine: String,
        val declarationPreview: String,
    )

    /**
     * Same rule as `origin/future/abi` `CrossTargetForkReporter`:
     * a merged dump marks a fork as `// Targets: [<singleTarget>]`.
     */
    private fun findCrossTargetForks(mergedDump: String, mergedTargets: Set<String>): List<CrossTargetFork> {
        val forks = mutableListOf<CrossTargetFork>()
        val lines = mergedDump.lineSequence().toList()
        for (index in lines.indices) {
            val value = lines[index]
            val trimmed = value.trimStart()
            if (!trimmed.startsWith(TARGETS_LIST_PREFIX) || !trimmed.endsWith("]")) continue
            val inner = trimmed.removePrefix(TARGETS_LIST_PREFIX).removeSuffix("]").trim()
            val targets = inner.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (targets.size == 1 && targets[0] in mergedTargets) {
                forks += CrossTargetFork(
                    lineNumber = index + 1,
                    targetsLine = trimmed,
                    declarationPreview = lines.getOrNull(index + 1)?.trim().orEmpty(),
                )
            }
        }
        return forks
    }

    private fun formatForkReport(artifactLabel: String, forks: List<CrossTargetFork>): String = buildString {
        appendLine("=== CROSS-TARGET FORK: $artifactLabel (${forks.size}) ===")
        for (fork in forks) {
            appendLine("  at line ${fork.lineNumber}: ${fork.targetsLine}")
            if (fork.declarationPreview.isNotEmpty()) {
                appendLine("    ${fork.declarationPreview}")
            }
        }
    }.trimEnd()

    private fun parseMergedTopLevelTargets(mergedDump: String): Set<String> {
        val line = mergedDump.lineSequence()
            .drop(1)
            .firstOrNull { it.startsWith(TARGETS_LIST_PREFIX) && it.endsWith("]") }
            ?: return emptySet()
        return line.removePrefix(TARGETS_LIST_PREFIX).removeSuffix("]")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun collectGuardFiles(root: File): List<File> {
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(KLIB_DUMP_SUFFIX) }
            .toList()
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }
    }

    private fun writeLayoutSnapshot(file: File, rel: String, side: String): File =
        config.reportDir.resolve("layout/$side/$rel").apply {
            parentFile.mkdirs()
            writeText(nativeLayoutSnapshot(file.readText()))
        }

    private fun applyWhitelist(file: File, rel: String, side: String): File {
        if (!rel.endsWith(KLIB_DUMP_SUFFIX)) return file
        if (config.whitelist.isEmpty && side != "merge") return file
        val filtered = config.reportDir.resolve("filtered").resolve(side).resolve(rel)
        filtered.parentFile.mkdirs()
        val text = config.whitelist.filterDump(file.readText())
        filtered.writeText(if (side == "merge") text.lineSequence().joinToString("\n", transform = ::withoutNativeLayout) else text)
        return filtered
    }
}
