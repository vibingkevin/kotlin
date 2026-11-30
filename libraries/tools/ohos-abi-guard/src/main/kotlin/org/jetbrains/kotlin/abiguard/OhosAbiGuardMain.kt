/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess

object OhosAbiGuardMain {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            run(args)
        } catch (e: OhosAbiGuardEnvException) {
            failEnv(e.message ?: "environment or configuration error")
        } catch (e: IllegalArgumentException) {
            failEnv(e.message ?: "illegal argument")
        } catch (e: Throwable) {
            failEnv(e.message ?: e.toString())
        }
    }

    private fun run(args: Array<String>) {
        val command = args.firstOrNull()
            ?: configError("Usage: OhosAbiGuardMain <dump|check|update|check-cross-target> [--key=value]")
        val options = parseOptions(args.drop(1))
        val config = configFrom(options)
        when (command) {
            "dump" -> {
                val result = OhosToolchainAbiDumper(config).dump()
                printBanner(
                    title = "OHOS ABI DUMP",
                    lines = listOf(
                        "dump ok=${result.dumpOk}  skipped=${result.dumpSkipped}  platform=${result.platformOk}",
                        "result=OK",
                        "exit=${OhosAbiGuardExit.OK}",
                    ),
                )
            }
            "check" -> {
                OhosToolchainAbiDumper(config).dump()
                val result = OhosToolchainAbiChecker(config).check()
                printCheckResult(result, config.reportDir, config.whitelist.ruleCount, config.mergeWhitelist.ruleCount)
                if (result.failed) exitProcess(OhosAbiGuardExit.ABI)
            }
            "update" -> {
                OhosToolchainAbiDumper(config).dump()
                OhosToolchainAbiChecker(config).updateFrom()
                printBanner(
                    title = "OHOS ABI UPDATE",
                    lines = listOf(
                        "baseline=${config.baselineDir.absolutePath}",
                        "result=OK",
                        "exit=${OhosAbiGuardExit.OK}",
                    ),
                )
            }
            "check-cross-target" -> {
                OhosToolchainAbiDumper(config).dump()
                val result = OhosToolchainAbiChecker(config).checkCrossTargetOnly()
                printMergeResult(result, config.reportDir)
                if (result.failed) exitProcess(OhosAbiGuardExit.ABI)
            }
            else -> configError("Unknown command: $command")
        }
    }

    private fun printCheckResult(
        result: OhosToolchainAbiChecker.Result,
        reportDir: File,
        whitelistRules: Int,
        mergeWhitelistRules: Int,
    ) {
        result.diffs.forEach { println("DIFF $it") }
        result.stdlibForks.forEach { println("FORK $it") }
        result.platformForks.forEach { println("FORK $it") }
        if (result.diffs.isNotEmpty() || result.forks.isNotEmpty()) {
            println()
        }
        val status = when {
            result.skipped -> "SKIPPED"
            result.failed -> "FAILED"
            else -> "OK"
        }
        val exit = if (result.failed) OhosAbiGuardExit.ABI else OhosAbiGuardExit.OK
        printBanner(
            title = "OHOS ABI CHECK",
            lines = listOf(
                "compared=${result.compared}  missingBaseline=${result.missingBaseline}  missingCurrent=${result.missingCurrent}",
                "diffs=${result.diffs.size}  forks=${result.forks.size}  skipped=${result.skipped}  whitelistRules=$whitelistRules  mergeWhitelistRules=$mergeWhitelistRules  mergeIgnored=${result.mergeIgnoredForks}",
                "result=$status",
                "exit=$exit",
                "report=${reportDir.absolutePath}",
            ),
        )
    }

    private fun printMergeResult(result: OhosToolchainAbiChecker.Result, reportDir: File) {
        result.stdlibForks.forEach { println("FORK $it") }
        result.platformForks.forEach { println("FORK $it") }
        if (result.stdlibForks.isNotEmpty() || result.platformForks.isNotEmpty()) {
            println()
        }
        val status = when {
            result.stdlibTargets < 2 -> "SKIPPED"
            result.failed -> "FAILED"
            else -> "OK"
        }
        val exit = if (result.failed) OhosAbiGuardExit.ABI else OhosAbiGuardExit.OK
        printBanner(
            title = "OHOS ABI MERGE",
            lines = listOf(
                "stdlibTargets=${result.stdlibTargets}  stdlibCompared=${result.stdlibCompared}  stdlibForks=${result.stdlibForks.size}",
                "platformLibs=${result.platformCounts.joinToString(",")}  platformCompared=${result.platformCompared}  platformForks=${result.platformForks.size}",
                "forks=${result.forks.size}  mergeIgnored=${result.mergeIgnoredForks}",
                "result=$status",
                "exit=$exit",
                "report=${reportDir.absolutePath}",
            ),
        )
    }

    private fun failEnv(message: String): Nothing {
        System.err.println(message)
        printBanner(
            title = "OHOS ABI ERROR",
            lines = listOf(
                "result=ENV",
                "exit=${OhosAbiGuardExit.ENV}",
            ),
            to = System.err,
        )
        exitProcess(OhosAbiGuardExit.ENV)
    }

    private fun printBanner(title: String, lines: List<String>, to: PrintStream = System.out) {
        val width = (sequenceOf(title) + lines.asSequence()).maxOf { it.length }.coerceAtLeast(28)
        val rule = "=".repeat(width)
        to.println(rule)
        to.println(title)
        lines.forEach { to.println(it) }
        to.println(rule)
        to.flush()
    }

    private fun parseOptions(args: List<String>): Map<String, String> = args.associate { arg ->
        if (!arg.startsWith("--") || !arg.contains('=')) {
            configError("Expected --key=value, got $arg")
        }
        val raw = arg.removePrefix("--")
        val eq = raw.indexOf('=')
        raw.substring(0, eq) to raw.substring(eq + 1)
    }

    private fun whitelistFile(options: Map<String, String>, key: String, defaultName: String): File {
        val raw = options[key]
        if (!raw.isNullOrBlank()) return File(raw).absoluteFile
        return File(options["baselineDir"] ?: configError("Missing --baselineDir=")).resolve(defaultName).absoluteFile
    }

    private fun configFrom(options: Map<String, String>): OhosAbiGuardConfig {
        fun required(name: String): File =
            File(options[name] ?: configError("Missing --$name=")).absoluteFile

        return OhosAbiGuardConfig(
            klibRoot = required("klibRoot"),
            baselineDir = required("baselineDir"),
            currentDir = required("currentDir"),
            reportDir = required("reportDir"),
            targets = OhosAbiGuardConfig.DEFAULT_TARGETS,
            platformLibsMode = PlatformLibsMode.parse(options["platformLibsMode"] ?: "all"),
            skipIfNoBaseline = options["skipIfNoBaseline"]?.toBoolean() ?: false,
            failOnStdlibFork = options["failOnStdlibFork"]?.toBoolean() ?: true,
            failOnPlatformFork = options["failOnPlatformFork"]?.toBoolean() ?: true,
            whitelist = OhosAbiWhitelist.load(whitelistFile(options, "whitelist", WHITELIST_FILE_NAME)),
            mergeWhitelist = OhosAbiWhitelist.load(whitelistFile(options, "mergeWhitelist", MERGE_WHITELIST_FILE_NAME)),
        )
    }
}
