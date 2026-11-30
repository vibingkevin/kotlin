/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

import chain.ChainIndex
import chain.ChainSearchRequest
import chain.buildChainReport
import collections.nextOrNull
import hprof.item
import hprof.normalize
import hprof.readProfile
import hprof.write
import kdump.hprof.toHProfProfile
import kdump.item
import kdump.readDump
import export.mainNativePtrs
import export.mainStableRefs
import text.prettyPrintln
import java.io.File

fun main(args: Array<String>) {
    main(args.iterator())
}

fun main(args: Iterator<String>) {
    when (args.nextOrNull()) {
        "print" ->
            args.nextOrNull()?.let { format ->
                args.nextOrNull()?.let { pathname ->
                    when (format) {
                        "kdump" -> mainPrintKdump(pathname)
                        "hprof" -> mainPrintHprof(pathname)
                        else -> null
                    }
                }
            }

        "chain" ->
            args.nextOrNull()?.let { pathname -> mainChain(pathname, args) }

        "stableRefs" ->
            args.nextOrNull()?.let { pathname -> mainStableRefs(pathname) }

        "nativePtrs" ->
            args.nextOrNull()?.let { pathname -> mainNativePtrs(pathname) }

        "convert" ->
            args.nextOrNull()?.let { inFormat ->
                args.nextOrNull()?.let { inPathname ->
                    args.nextOrNull()?.let { outFormat ->
                        args.nextOrNull()?.let { outPathname ->
                            when (inFormat) {
                                "kdump" ->
                                    when (outFormat) {
                                        "hprof" -> mainConvertKdumpHprof(inPathname, outPathname)
                                        else -> null
                                    }

                                else -> null
                            }
                        }
                    }
                }
            }

        else -> null
    } ?: mainUsage()
}

fun mainUsage() {
    println("Usage:")
    println("  kdumputil print kdump <file>")
    println("  kdumputil print hprof <file>")
    println("  kdumputil convert kdump <file> hprof <file>")
    println("  kdumputil chain <kdump> --target 0x<addr>[,0x<addr>...]")
    println("      [--max-hops 64] [--max-visited 2000000] [--time-budget-ms 20000]")
    println("      [--max-referrers 20] [--max-index-mb 1024] [--json <out.json>]")
    println()
    println("  chain reports, for every --target, the reference chain from a GC root to that object,")
    println("  read from the kdump on the host: which object holds a leaked object, and how. The text")
    println("  protocol goes to stdout as one 'target <addr> status <status> hops <n> ...' line per")
    println("  target, followed by a 'node <index> <addr> <edgeKind> <edgeName> <class>' line per hop;")
    println("  --json additionally writes the same content as JSON. Unreachable or unknown targets are")
    println("  reported with their status and a holder lower bound, never as a guessed chain.")
}

fun mainPrintKdump(pathname: String) {
    File(pathname).readDump().let { prettyPrintln { item(it) } }
}

fun mainPrintHprof(pathname: String) {
    File(pathname).readProfile().let { prettyPrintln { item(it) } }
}

fun mainConvertKdumpHprof(inPathname: String, outPathname: String) {
    File(inPathname)
            .readDump()
            .toHProfProfile()
            .normalize()
            .run { File(outPathname).write(this) }
}

private class ChainOptions(
        val targets: List<String>,
        val request: ChainSearchRequest,
        val maxIndexBytes: Long,
        val jsonOut: String?,
)

fun mainChain(pathname: String, args: Iterator<String>) {
    val options = parseChainOptions(args)
    val report = buildChainReport(pathname, options.targets, options.request, options.maxIndexBytes)
    print(report.toText())
    options.jsonOut?.let { outPathname -> File(outPathname).writeText(report.toJson()) }
}

private fun parseChainOptions(args: Iterator<String>): ChainOptions {
    val targets = ArrayList<String>()
    var maxHops = ChainSearchRequest.DEFAULT_MAX_HOPS
    var maxVisited = ChainSearchRequest.DEFAULT_MAX_VISITED
    var timeBudgetMs = ChainSearchRequest.DEFAULT_TIME_BUDGET_MS
    var maxReferrers = ChainSearchRequest.DEFAULT_MAX_REFERRERS
    var maxIndexBytes = ChainIndex.DEFAULT_MAX_INDEX_BYTES
    var jsonOut: String? = null

    while (args.hasNext()) {
        when (val option = args.next()) {
            "--target" ->
                targets.addAll(args.nextOrNull().orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() })

            "--max-hops" -> maxHops = args.nextOrNull()?.toIntOrNull() ?: -1
            "--max-visited" -> maxVisited = args.nextOrNull()?.toIntOrNull() ?: -1
            "--time-budget-ms" -> timeBudgetMs = args.nextOrNull()?.toLongOrNull() ?: -1L
            "--max-referrers" -> maxReferrers = args.nextOrNull()?.toIntOrNull() ?: -1

            "--max-index-mb" -> args.nextOrNull()?.toLongOrNull()?.takeIf { it > 0 }?.let { megabytes ->
                maxIndexBytes = megabytes * 1024 * 1024
            }

            "--json" -> jsonOut = args.nextOrNull()
            else -> System.err.println("kdumputil chain: unknown option '$option'")
        }
    }

    return ChainOptions(
            targets = targets,
            request = ChainSearchRequest(maxHops, maxVisited, timeBudgetMs, maxReferrers),
            maxIndexBytes = maxIndexBytes,
            jsonOut = jsonOut,
    )
}
