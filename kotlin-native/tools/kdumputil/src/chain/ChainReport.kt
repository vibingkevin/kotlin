/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package chain

import kdump.Id
import java.io.File

/** Status of one target analysis; the names are part of the CLI and leak panel contract. */
enum class ChainStatus {
    /** A complete chain from a root to the target. */
    OK,

    /** The chain was cut at `maxHops`; [ReferenceChainInfo.nodes] holds its verified prefix. */
    TRUNCATED,

    /** The visited-object or wall-clock budget stopped the search before the target was reached. */
    BUDGET_EXCEEDED,

    /** The target address is not an object of the snapshot: collected, or a wrong address. */
    NOT_IN_SNAPSHOT,

    /** The target is in the snapshot, but no root reaches it. */
    NOT_REACHABLE,

    /** The snapshot could not be read (truncated, not a kdump, unsupported header). */
    SNAPSHOT_UNREADABLE,

    /** The target address or a budget is not a valid value. */
    INVALID_TARGET,

    /** The analysis could not produce a trustworthy answer (index too large, broken parent chain). */
    INTERNAL_ERROR,
}

/** One hop of a chain: the edge that leads to [objectAddress], and the type found at that address. */
data class ReferenceChainNode(
        val edgeKind: ChainEdgeKind,
        val edgeName: String,
        val className: String,
        val objectAddress: String,
)

/**
 * The host side counterpart of the panel's `ReferenceChainInfo`: the chain of one target plus the
 * degradation payload. `nodes` is empty when the status alone is the answer.
 */
data class ReferenceChainInfo(
        val target: String,
        val status: ChainStatus,
        val nodes: List<ReferenceChainNode> = emptyList(),
        val firstReferrer: String? = null,
        val referrerCount: Int = 0,
        val referrerScanComplete: Boolean = false,
        val referrers: List<String> = emptyList(),
        val reason: String? = null,
)

/** Report of one `kdumputil chain` invocation, rendered as text for people and as JSON for tooling. */
class ChainReport(
        val results: List<ReferenceChainInfo>,
        val visitedObjects: Int,
        val indexCacheHit: Boolean,
) {
    /** Tab separated text protocol: a summary line per target, then one `node` line per hop. */
    fun toText(): String = buildString {
        append("# kdumputil chain report\tvisited=").append(visitedObjects)
        append("\tindexCacheHit=").append(indexCacheHit).append('\n')
        for (result in results) {
            append("target\t").append(result.target.ifEmpty { "-" })
            append("\tstatus\t").append(result.status.name)
            append("\thops\t").append(if (result.nodes.isEmpty()) 0 else result.nodes.size - 1)
            append("\tfirstReferrer\t").append(result.firstReferrer ?: "-")
            append("\treferrerCount\t").append(result.referrerCount)
            append("\treferrerScanComplete\t").append(result.referrerScanComplete)
            append("\treferrers\t").append(if (result.referrers.isEmpty()) "-" else result.referrers.joinToString(","))
            result.reason?.let { append("\treason\t").append(it.replace('\n', ' ')) }
            append('\n')
            result.nodes.forEachIndexed { index, node ->
                append("node\t").append(index)
                append('\t').append(node.objectAddress)
                append('\t').append(node.edgeKind.name)
                append('\t').append(node.edgeName)
                append('\t').append(node.className)
                append('\n')
            }
        }
    }

    /** JSON with the same content as [toText]; the fields match the panel's `ReferenceChainInfo`. */
    fun toJson(): String = buildString {
        append("{\"visitedObjects\":").append(visitedObjects)
        append(",\"indexCacheHit\":").append(indexCacheHit)
        append(",\"results\":[")
        results.forEachIndexed { index, result ->
            if (index > 0) append(',')
            append("{\"target\":").appendJsonString(result.target)
            append(",\"status\":").appendJsonString(result.status.name)
            append(",\"nodes\":[")
            result.nodes.forEachIndexed { nodeIndex, node ->
                if (nodeIndex > 0) append(',')
                append("{\"edgeKind\":").appendJsonString(node.edgeKind.name)
                append(",\"edgeName\":").appendJsonString(node.edgeName)
                append(",\"className\":").appendJsonString(node.className)
                append(",\"objectAddress\":").appendJsonString(node.objectAddress)
                append('}')
            }
            append("],\"firstReferrer\":")
            val firstReferrer = result.firstReferrer
            if (firstReferrer == null) append("null") else appendJsonString(firstReferrer)
            append(",\"referrerCount\":").append(result.referrerCount)
            append(",\"referrerScanComplete\":").append(result.referrerScanComplete)
            append(",\"referrers\":[")
            result.referrers.forEachIndexed { referrerIndex, referrer ->
                if (referrerIndex > 0) append(',')
                appendJsonString(referrer)
            }
            append(']')
            result.reason?.let { reason -> append(",\"reason\":").appendJsonString(reason) }
            append('}')
        }
        append("]}\n")
    }
}

/**
 * Entry point of `kdumputil chain`: parses the target addresses, loads (or reuses) the graph index of
 * the snapshot and runs one shared search over all targets.
 *
 * Failures are reported inside the result set with a status and a reason instead of being thrown, so
 * the caller always renders a report: the panel marks the affected entries and keeps the rest usable.
 */
fun buildChainReport(
        pathname: String,
        targetSpecs: List<String>,
        request: ChainSearchRequest = ChainSearchRequest(),
        maxIndexBytes: Long = ChainIndex.DEFAULT_MAX_INDEX_BYTES,
): ChainReport {
    if (targetSpecs.isEmpty()) {
        return ChainReport(
                listOf(ReferenceChainInfo("", ChainStatus.INVALID_TARGET, reason = "no --target was given")),
                visitedObjects = 0,
                indexCacheHit = false,
        )
    }

    val parsed = targetSpecs.map { parseHexAddress(it) }
    if (parsed.any { it == null }) {
        return ChainReport(
                parsed.map { address ->
                    ReferenceChainInfo(
                            target = address?.let(::hexId) ?: "",
                            status = ChainStatus.INVALID_TARGET,
                            reason = "the target is not a hexadecimal address",
                    )
                },
                visitedObjects = 0,
                indexCacheHit = false,
        )
    }
    val targets = parsed.filterNotNull()

    val load = try {
        ChainIndexCache.load(File(pathname), maxIndexBytes)
    } catch (e: ChainIndexTooLargeException) {
        return failedReport(targets, ChainStatus.INTERNAL_ERROR, "the reference graph index is too large: ${e.message}")
    } catch (e: OutOfMemoryError) {
        // The index can exhaust the heap before the size check fires; report it like the size limit
        // instead of letting the JVM-wide error escape the CLI.
        return failedReport(targets, ChainStatus.INTERNAL_ERROR, "the reference graph index ran out of memory")
    } catch (e: Exception) {
        return failedReport(
                targets,
                ChainStatus.SNAPSHOT_UNREADABLE,
                "cannot read the snapshot: ${e.message ?: e.javaClass.simpleName}",
        )
    }

    val search = searchReferenceChains(load.index, targets, request)
    return ChainReport(search.results, search.visitedObjects, load.cacheHit)
}

/** Formats an object address the way the panel and the report show it. */
fun hexId(id: Id): String = "0x" + id.long.toULong().toString(16)

/** Parses `0x` prefixed or bare hexadecimal addresses; `null` when the text is not an address. */
fun parseHexAddress(spec: String): Id? {
    val text = spec.trim().removePrefix("0x").removePrefix("0X")
    if (text.isEmpty() || text.length > 16) return null
    if (!text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return try {
        Id(java.lang.Long.parseUnsignedLong(text, 16))
    } catch (e: NumberFormatException) {
        null
    }
}

private fun failedReport(targets: List<Id>, status: ChainStatus, reason: String): ChainReport =
        ChainReport(
                targets.map { ReferenceChainInfo(hexId(it), status, reason = reason) },
                visitedObjects = 0,
                indexCacheHit = false,
        )

private fun StringBuilder.appendJsonString(value: String): StringBuilder {
    append('"')
    for (char in value) {
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char < ' ') append("\\u").append(char.code.toString(16).padStart(4, '0')) else append(char)
        }
    }
    append('"')
    return this
}
