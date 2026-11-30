/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package chain

import kdump.Id

/**
 * Budgets of one chain analysis.
 *
 * - [maxHops] bounds the reported chain: a longer chain is reported as `TRUNCATED` together with its
 *   verified prefix of `maxHops + 1` nodes. No chain is ever extended past the budget.
 * - [maxVisited] and [timeBudgetMs] bound the search itself: exhausting either one reports
 *   `BUDGET_EXCEEDED`, and the chains found before the abort are still returned.
 * - [maxReferrers] bounds the referrer sample of an unreachable target.
 */
data class ChainSearchRequest(
        val maxHops: Int = DEFAULT_MAX_HOPS,
        val maxVisited: Int = DEFAULT_MAX_VISITED,
        val timeBudgetMs: Long = DEFAULT_TIME_BUDGET_MS,
        val maxReferrers: Int = DEFAULT_MAX_REFERRERS,
) {
    val isValid: Boolean
        get() = maxHops >= 1 && maxVisited >= 1 && timeBudgetMs >= 1 && maxReferrers >= 1

    companion object {
        const val DEFAULT_MAX_HOPS = 64
        const val DEFAULT_MAX_VISITED = 2_000_000
        const val DEFAULT_TIME_BUDGET_MS = 20_000L
        const val DEFAULT_MAX_REFERRERS = 20
    }
}

/** Result of one search: one entry per distinct target, plus the number of objects the walk visited. */
data class ChainSearchResult(
        val results: List<ReferenceChainInfo>,
        val visitedObjects: Int,
)

/** The edge that discovered a node, kept for the back trace from the target to its root. */
private class ParentEdge(val parent: Id, val kind: ChainEdgeKind, val name: String)

private class ReferrerScan(val referrers: List<Id>, val count: Int, val complete: Boolean)

private const val CLOCK_CHECK_INTERVAL_OBJECTS = 4096

/**
 * Finds one holding chain per target on the graph of [index].
 *
 * The walk is a multi source BFS from the root set, so the first chain found for a target is the
 * shortest one (the most shallow holding path, which is what the leak panel shows first). The parent
 * map records the discovering edge of every node; the chain is then restored by walking the parents
 * back to a root and reversing the result. A batch of targets shares one walk.
 *
 * Statuses follow the contract of the second level design: `OK` for a complete chain, `TRUNCATED`
 * when the hop budget cuts the chain, `BUDGET_EXCEEDED` when the visited-object or wall-clock budget
 * stops the search, `NOT_REACHABLE` when the target is in the snapshot but no root reaches it, and
 * `NOT_IN_SNAPSHOT` when the target is not an object of the snapshot at all (collected, or a wrong
 * address). Unreachable targets additionally get a bounded referrer scan over the objects the walk
 * discovered, so the panel can still show a holder lower bound.
 */
fun searchReferenceChains(
        index: ChainIndex,
        targets: List<Id>,
        request: ChainSearchRequest = ChainSearchRequest(),
): ChainSearchResult {
    val distinctTargets = LinkedHashSet(targets)
    if (!request.isValid) {
        val reason = "invalid budgets: maxHops=${request.maxHops} maxVisited=${request.maxVisited} " +
                "timeBudgetMs=${request.timeBudgetMs} maxReferrers=${request.maxReferrers}"
        return ChainSearchResult(
                distinctTargets.map { ReferenceChainInfo(hexId(it), ChainStatus.INVALID_TARGET, reason = reason) },
                visitedObjects = 0,
        )
    }

    val parent = HashMap<Id, ParentEdge>()
    val depth = HashMap<Id, Int>()
    val rootLabels = LinkedHashMap<Id, String>()
    val queue = ArrayDeque<Id>()
    val pending = LinkedHashSet(distinctTargets.filter { index.contains(it) })

    for (root in index.roots) {
        val id = root.objectId
        if (depth.containsKey(id)) continue
        depth[id] = 0
        rootLabels[id] = root.label
        queue.addLast(id)
        pending.remove(id)
    }

    var aborted = false
    var visitedObjects = 0
    val startNanos = System.nanoTime()
    val budgetNanos = request.timeBudgetMs * 1_000_000L

    while (queue.isNotEmpty() && pending.isNotEmpty()) {
        val node = queue.removeFirst()
        visitedObjects += 1
        if (visitedObjects > request.maxVisited) {
            aborted = true
            break
        }
        if (visitedObjects % CLOCK_CHECK_INTERVAL_OBJECTS == 0 && System.nanoTime() - startNanos > budgetNanos) {
            aborted = true
            break
        }

        val nodeDepth = depth.getValue(node)
        for (edge in index.outEdges(node)) {
            val child = edge.target
            if (depth.containsKey(child) || !index.contains(child)) continue
            depth[child] = nodeDepth + 1
            parent[child] = ParentEdge(node, edge.kind, edge.name)
            queue.addLast(child)
            pending.remove(child)
        }
    }

    val results = ArrayList<ReferenceChainInfo>(distinctTargets.size)
    for (target in distinctTargets) {
        if (!index.contains(target)) {
            results += ReferenceChainInfo(
                    target = hexId(target),
                    status = ChainStatus.NOT_IN_SNAPSHOT,
                    reason = "the address is not an object of the snapshot (already collected, or a wrong address)",
            )
            continue
        }

        if (!depth.containsKey(target)) {
            val status = if (aborted) ChainStatus.BUDGET_EXCEEDED else ChainStatus.NOT_REACHABLE
            val scan = scanReferrers(index, target, depth.keys, request.maxReferrers, !aborted, startNanos, budgetNanos)
            results += ReferenceChainInfo(
                    target = hexId(target),
                    status = status,
                    firstReferrer = scan.referrers.firstOrNull()?.let(::hexId),
                    referrerCount = scan.count,
                    referrerScanComplete = scan.complete,
                    referrers = scan.referrers.map(::hexId),
                    reason = if (aborted) "the search stopped on the visited-object or wall-clock budget" else null,
            )
            continue
        }

        results += buildChain(index, target, parent, rootLabels, request.maxHops)
    }

    return ChainSearchResult(results, visitedObjects)
}

/**
 * Restores the chain of [target] from the BFS parents and applies the hop budget.
 *
 * A chain that does not end at a root is discarded as `INTERNAL_ERROR` instead of being reported:
 * an unfinished chain would be a fabricated edge, and this analysis never fabricates.
 */
private fun buildChain(
        index: ChainIndex,
        target: Id,
        parent: Map<Id, ParentEdge>,
        rootLabels: Map<Id, String>,
        maxHops: Int,
): ReferenceChainInfo {
    val reversed = ArrayList<ReferenceChainNode>()
    var current = target
    var reachedRoot = false

    while (true) {
        val node = index.node(current) ?: break
        val rootLabel = rootLabels[current]
        if (rootLabel != null) {
            reversed += ReferenceChainNode(ChainEdgeKind.GC_ROOT, rootLabel, node.className, hexId(current))
            reachedRoot = true
            break
        }
        val edge = parent[current] ?: break
        reversed += ReferenceChainNode(edge.kind, edge.name, node.className, hexId(current))
        current = edge.parent
    }

    if (!reachedRoot) {
        return ReferenceChainInfo(
                target = hexId(target),
                status = ChainStatus.INTERNAL_ERROR,
                reason = "the chain of the target does not start at a root",
        )
    }

    val chain = reversed.asReversed().toList()
    val hops = chain.size - 1
    if (hops > maxHops) {
        return ReferenceChainInfo(
                target = hexId(target),
                status = ChainStatus.TRUNCATED,
                nodes = chain.take(maxHops + 1),
                reason = "the chain is $hops hops long, truncated to maxHops=$maxHops",
        )
    }

    return ReferenceChainInfo(hexId(target), ChainStatus.OK, nodes = chain)
}

/**
 * Bounded scan for the direct holders of [target] among the objects the walk already discovered.
 *
 * The count is exact only when the scan saw every discovered object and the walk itself was not
 * stopped by a budget; otherwise it is a lower bound and the panel renders it as `>= N`.
 */
private fun scanReferrers(
        index: ChainIndex,
        target: Id,
        discovered: Collection<Id>,
        maxReferrers: Int,
        searchComplete: Boolean,
        startNanos: Long,
        budgetNanos: Long,
): ReferrerScan {
    val referrers = ArrayList<Id>()
    var count = 0
    var scanned = 0
    var complete = searchComplete

    for (owner in discovered) {
        if (scanned % CLOCK_CHECK_INTERVAL_OBJECTS == 0 && System.nanoTime() - startNanos > budgetNanos) {
            complete = false
            break
        }
        scanned += 1

        for (edge in index.outEdges(owner)) {
            if (edge.target != target) continue
            count += 1
            if (referrers.size < maxReferrers) referrers += owner
            break // one referrer per owner, however many of its fields point at the target
        }
    }

    return ReferrerScan(referrers, count, complete)
}
