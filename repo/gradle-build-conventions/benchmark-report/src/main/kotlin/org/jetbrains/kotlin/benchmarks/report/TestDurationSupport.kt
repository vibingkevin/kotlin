/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.benchmarks.report

import com.google.gson.JsonParser
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.regex.Pattern

data class TestDurationResult(
    val totalDuration: Duration,
    val totalMinutes: Double,
    val durations: List<Pair<String, Duration>>,
    val missingReports: List<Pair<String, String>>,
    val unparseableReports: List<Pair<String, String>>,
    val exceeded: Boolean,
    val thresholdMinutes: Double,
) {
    val incompleteReports: List<Pair<String, String>>
        get() = missingReports + unparseableReports
}

object TestDurationSupport {
    const val TESTS_COMMON_NEW_CMD =
        "./gradlew :compiler:tests-common-new:test --tests \"org.jetbrains.kotlin.test.runners.DiagnosticTestGenerated\" --tests \"org.jetbrains.kotlin.test.runners.codegen.IrBlackBoxCodegenTestGenerated\" --rerun-tasks --no-build-cache"
    const val TESTS_SPEC_PARSING_CMD = "./gradlew :compiler:tests-spec:test"
    const val TESTS_SPEC_CODEGEN_CMD =
        "./gradlew :compiler:fir:fir2ir:test --tests \"*FirBlackBoxCodegenTestSpecGenerated*\""
    const val TESTS_SPEC_DIAGNOSTICS_CMD =
        "./gradlew :compiler:fir:analysis-tests:test --tests \"*FirPsiDiagnosticTestSpecGenerated*\" --tests \"*FirLightTreeDiagnosticTestSpecGenerated*\""
    const val BENCHMARKS_CMD = "./gradlew :benchmarks:benchmark"

    val TESTS_SPEC_CMDS: List<String> = listOf(
        TESTS_SPEC_PARSING_CMD,
        TESTS_SPEC_CODEGEN_CMD,
        TESTS_SPEC_DIAGNOSTICS_CMD,
    )

    fun testsCommonNewReportPath(repoRoot: File): File =
        File(repoRoot, "compiler/tests-common-new/build/reports/tests/test/index.html")

    fun testsSpecParsingReportPath(repoRoot: File): File =
        File(repoRoot, "compiler/tests-spec/build/reports/tests/test/index.html")

    fun testsSpecCodegenReportPath(repoRoot: File): File =
        File(repoRoot, "compiler/fir/fir2ir/build/reports/tests/test/index.html")

    fun testsSpecDiagnosticsReportPath(repoRoot: File): File =
        File(repoRoot, "compiler/fir/analysis-tests/build/reports/tests/test/index.html")

    fun latestBenchmarkMainJson(repoRoot: File): File? =
        BenchmarkCompareSupport.findLatestMainJson(File(repoRoot, "benchmarks"))

    private val durationBoxReNew = Pattern.compile(
        """<div class="infoBox duration">\s*<div class="counter">(.*?)</div>""",
        Pattern.DOTALL,
    )
    private val testsBoxReNew = Pattern.compile(
        """<div class="infoBox">\s*<div class="counter">(.*?)</div>\s*<p>tests</p>""",
        Pattern.DOTALL,
    )
    private val durationBoxReLegacy = Pattern.compile(
        """<div[^>]*(?:class="infoBox"|id="duration")[^>]*(?:class="infoBox"|id="duration")[^>]*>.*?<div class="counter">(.*?)</div>""",
        Pattern.DOTALL,
    )
    private val testsBoxReLegacy = Pattern.compile(
        """<div[^>]*(?:class="infoBox"|id="tests")[^>]*(?:class="infoBox"|id="tests")[^>]*>.*?<div class="counter">(.*?)</div>""",
        Pattern.DOTALL,
    )

    fun check(
        testsCommonNewReport: File?,
        testsSpecParsingReport: File?,
        testsSpecCodegenReport: File?,
        testsSpecDiagnosticsReport: File?,
        benchmarkMainJson: File?,
        thresholdMinutes: Double,
    ): TestDurationResult {
        var total = Duration.ZERO
        val durations = mutableListOf<Pair<String, Duration>>()
        val missing = mutableListOf<Pair<String, String>>()
        val unparseable = mutableListOf<Pair<String, String>>()

        processHtmlSuite(
            name = "tests-common-new",
            report = testsCommonNewReport,
            command = TESTS_COMMON_NEW_CMD,
            durations = durations,
            missing = missing,
            unparseable = unparseable,
        )?.let { total += it }

        processTestsSpecSuite(
            parsingReport = testsSpecParsingReport,
            codegenReport = testsSpecCodegenReport,
            diagnosticsReport = testsSpecDiagnosticsReport,
            durations = durations,
            missing = missing,
            unparseable = unparseable,
        )?.let { total += it }

        processBenchmarkSuite(
            report = benchmarkMainJson,
            durations = durations,
            missing = missing,
            unparseable = unparseable,
        )?.let { total += it }

        val totalMinutes = total.seconds / 60.0 + total.nano / 60_000_000_000.0
        return TestDurationResult(
            totalDuration = total,
            totalMinutes = totalMinutes,
            durations = durations,
            missingReports = missing,
            unparseableReports = unparseable,
            exceeded = totalMinutes > thresholdMinutes,
            thresholdMinutes = thresholdMinutes,
        )
    }

    private sealed class SpecReportStatus {
        data object Missing : SpecReportStatus()
        data object Unparseable : SpecReportStatus()
        data class Ok(val duration: Duration) : SpecReportStatus()
    }

    private fun processTestsSpecSuite(
        parsingReport: File?,
        codegenReport: File?,
        diagnosticsReport: File?,
        durations: MutableList<Pair<String, Duration>>,
        missing: MutableList<Pair<String, String>>,
        unparseable: MutableList<Pair<String, String>>,
    ): Duration? {
        val statuses = listOf(parsingReport, codegenReport, diagnosticsReport).map { report ->
            when {
                report == null || !report.isFile -> SpecReportStatus.Missing
                else -> extractDurationFromHtml(report)?.let { SpecReportStatus.Ok(it) } ?: SpecReportStatus.Unparseable
            }
        }

        return when {
            statuses.all { it is SpecReportStatus.Ok } -> {
                val specTotal = statuses.fold(Duration.ZERO) { acc, status ->
                    acc + (status as SpecReportStatus.Ok).duration
                }
                durations += "tests-spec" to specTotal
                specTotal
            }
            statuses.any { it is SpecReportStatus.Missing } -> {
                TESTS_SPEC_CMDS.forEach { cmd -> missing += "tests-spec" to cmd }
                null
            }
            else -> {
                TESTS_SPEC_CMDS.forEach { cmd -> unparseable += "tests-spec" to cmd }
                null
            }
        }
    }

    private fun processHtmlSuite(
        name: String,
        report: File?,
        command: String,
        durations: MutableList<Pair<String, Duration>>,
        missing: MutableList<Pair<String, String>>,
        unparseable: MutableList<Pair<String, String>>,
    ): Duration? {
        if (report == null || !report.isFile) {
            missing += name to command
            return null
        }
        val duration = extractDurationFromHtml(report)
        return if (duration != null) {
            durations += name to duration
            duration
        } else {
            unparseable += name to command
            null
        }
    }

    private fun processBenchmarkSuite(
        report: File?,
        durations: MutableList<Pair<String, Duration>>,
        missing: MutableList<Pair<String, String>>,
        unparseable: MutableList<Pair<String, String>>,
    ): Duration? {
        if (report == null || !report.isFile) {
            missing += "benchmarks" to BENCHMARKS_CMD
            return null
        }
        val duration = extractDurationFromBenchmarkJson(report)
        return if (duration != null) {
            durations += "benchmarks" to duration
            duration
        } else {
            unparseable += "benchmarks" to BENCHMARKS_CMD
            null
        }
    }

    private fun extractDurationFromHtml(htmlPath: File): Duration? {
        val html = try {
            htmlPath.readText(StandardCharsets.UTF_8)
        } catch (_: java.nio.charset.MalformedInputException) {
            return null
        }
        val testsCounter = firstRegexMatch(testsBoxReNew, testsBoxReLegacy, html)
        if (testsCounter == "0" || testsCounter == "-" || testsCounter.isNullOrEmpty()) {
            return null
        }
        val durationCounter = firstRegexMatch(durationBoxReNew, durationBoxReLegacy, html)
        if (durationCounter == null || durationCounter == "-" || durationCounter.isEmpty()) {
            return null
        }
        return DurationParser.parse(durationCounter)
    }

    private fun firstRegexMatch(primary: Pattern, legacy: Pattern, text: String): String? {
        primary.matcher(text).let { if (it.find()) return it.group(1).trim() }
        legacy.matcher(text).let { if (it.find()) return it.group(1).trim() }
        return null
    }

    private fun extractDurationFromBenchmarkJson(jsonPath: File): Duration? {
        val text = try {
            jsonPath.readText(StandardCharsets.UTF_8)
        } catch (_: java.nio.charset.MalformedInputException) {
            return null
        }
        val data = JsonParser.parseString(text)
        if (!data.isJsonArray) return null
        var total = Duration.ZERO
        data.asJsonArray.forEach { element ->
            if (!element.isJsonObject) return@forEach
            val item = element.asJsonObject
            val forks = (item.get("forks")?.asInt ?: 1).toLong()
            val warmupIterations = (item.get("warmupIterations")?.asInt ?: 0).toLong()
            val warmupTime = DurationParser.parse(item.get("warmupTime")?.asString ?: "0 s") ?: Duration.ZERO
            val measurementIterations = (item.get("measurementIterations")?.asInt ?: 0).toLong()
            val measurementTime = DurationParser.parse(item.get("measurementTime")?.asString ?: "0 s") ?: Duration.ZERO
            val itemDuration = Duration.ofNanos(
                forks * (
                    warmupIterations * warmupTime.toNanos() +
                        measurementIterations * measurementTime.toNanos()
                )
            )
            total += itemDuration
        }
        return total.takeIf { it > Duration.ZERO }
    }
}
