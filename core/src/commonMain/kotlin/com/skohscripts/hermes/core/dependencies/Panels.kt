package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.product.FarItem

/** A dependency between two themes (dependencies R33): an open item of [blocked] waits for an item of [blocker]. */
data class ThemeEdge(val blocker: String, val blocked: String)

/**
 * The themes by their dependencies (dependencies R33, R34): the [order] to treat them in, blockers first; the themes of
 * [cycles], sorted, which no order can hold; the [edges], sorted; and by theme, the open items that wait
 * ([blockedCount]) and the blockers they wait for ([blockingCount]).
 */
data class ThemeOrder(
    val order: List<String>,
    val cycles: List<String>,
    val edges: List<ThemeEdge>,
    val blockedCount: Map<String, Int>,
    val blockingCount: Map<String, Int>,
) {
    /** True when one theme at least waits for another. */
    val hasDependencies: Boolean get() = edges.isNotEmpty()
}

/** An open item and the blockers it declares (dependencies R35), those that still block and those lifted; those of other projects apart (product R18). */
data class BlockedItem(
    val item: Long,
    val openBlockers: List<Long>,
    val liftedBlockers: List<Long>,
    val requestBlockers: List<Long>,
    val liftedRequests: List<Long>,
    val openElsewhere: List<FarItem> = emptyList(),
    val liftedElsewhere: List<FarItem> = emptyList(),
) {
    /** True while a work item or a request still blocks the item, as its derived state says (dependencies R7). */
    val active: Boolean get() = openBlockers.isNotEmpty() || requestBlockers.isNotEmpty() || openElsewhere.isNotEmpty()
}

/** An open item whose open [blocker] has a later release than its own (dependencies R36). */
data class VersionInversion(val item: Long, val release: String, val blocker: Long, val blockerRelease: String)

/**
 * The dependencies between the themes of the [items] read (dependencies R33) and the order they give (R34); [themes]
 * holds the themes of each item by its number, [nearFinal] the near-final workflow states of the profile.
 */
fun themeDependencyOrder(items: List<DependencyItem>, themes: Map<Long, List<String>>, nearFinal: List<String>): ThemeOrder {
    val read = items.associateBy { it.id }
    val edges = HashSet<ThemeEdge>()
    val blocked = HashMap<String, Int>()
    val blocking = HashMap<String, Int>()
    for (item in items.filter { it.open }) {
        val waitsFor = workItemBlockers(item, read, nearFinal).first
        if (waitsFor.isEmpty()) continue
        val waiting = themes[item.id].orEmpty().distinct()
        for (theme in waiting) blocked[theme] = (blocked[theme] ?: 0) + 1
        for (blocker in waitsFor) {
            for (theme in themes[blocker].orEmpty().distinct()) {
                blocking[theme] = (blocking[theme] ?: 0) + 1
                waiting.filter { it != theme }.mapTo(edges) { ThemeEdge(theme, it) }
            }
        }
    }
    val cycles = cycleMembers(edges.map { it.blocked to it.blocker })
    val blocks = edges.groupBy({ it.blocker }, { it.blocked })
    // The themes outside the cycles, and those each one holds back, directly or through others, a cycle included: a
    // theme that waits for a cycle still comes after the themes that block that cycle (R34).
    val orderable = edges.flatMap { listOf(it.blocker, it.blocked) }.distinct().filterNot { it in cycles }
    val heldBack = orderable.associateWith { theme -> reached(theme, blocks).filterNot { it in cycles } }
    val waits = orderable.associateWithTo(HashMap()) { theme -> heldBack.values.count { theme in it } }
    val largestFirst = compareByDescending<String> { blocks[it].orEmpty().size }.thenBy { it }
    val ready = waits.filterValues { it == 0 }.keys.sortedWith(largestFirst).toMutableList()
    val order = ArrayList<String>()
    while (ready.isNotEmpty()) {
        val theme = ready.removeAt(0)
        order += theme
        for (next in heldBack.getValue(theme)) {
            val left = waits.getValue(next) - 1
            waits[next] = left
            if (left == 0) ready += next
        }
        ready.sortWith(largestFirst)
    }
    return ThemeOrder(order, cycles.sorted(), edges.sortedWith(compareBy({ it.blocker }, { it.blocked })), blocked, blocking)
}

/** The open [items] that declare a blocker other than themselves (dependencies R35), by number. */
fun blockedItems(items: List<DependencyItem>, nearFinal: List<String>): List<BlockedItem> {
    val read = items.associateBy { it.id }
    return items.filter { it.open }.map { item ->
        val (open, lifted) = workItemBlockers(item, read, nearFinal)
        val (liftedRequests, requests) = item.requestBlockers.partition { it in item.liftedRequests }
        val (liftedElsewhere, elsewhere) = item.elsewhere.partition { it.status.lifted }
        BlockedItem(item.id, open, lifted, requests, liftedRequests, elsewhere, liftedElsewhere)
    }.filter { it.active || it.liftedBlockers.isNotEmpty() || it.liftedRequests.isNotEmpty() || it.liftedElsewhere.isNotEmpty() }
        .sortedBy { it.item }
}

/**
 * The open [items] with a release that an open blocker of a later release holds back (dependencies R36), by the release
 * of the item blocked, then its number.
 */
fun versionInversions(items: List<DependencyItem>): List<VersionInversion> {
    val read = items.associateBy { it.id }
    return items.filter { it.open }.flatMap { item ->
        val release = item.release?.takeIf { it.isNotEmpty() } ?: return@flatMap emptyList()
        item.blockedBy.mapNotNull { read[it] }.filter { it.open }.mapNotNull { blocker ->
            blocker.release?.takeIf { it.isNotEmpty() && higher(it, release) }?.let { VersionInversion(item.id, release, blocker.id, it) }
        }
    }.sortedWith(compareBy<VersionInversion, String>(RELEASE_ORDER) { it.release }.thenBy { it.item })
}

/** The themes that [start] blocks, directly or through others. */
private fun reached(start: String, blocks: Map<String, List<String>>): Set<String> {
    val seen = LinkedHashSet<String>()
    val next = ArrayDeque(blocks[start].orEmpty())
    while (next.isNotEmpty()) {
        val theme = next.removeLast()
        if (seen.add(theme)) next += blocks[theme].orEmpty()
    }
    return seen
}

/** The work-item blockers of [item] other than itself, in the order declared: those that still block, then those lifted (R6, R7). */
private fun workItemBlockers(item: DependencyItem, read: Map<Long, DependencyItem>, nearFinal: List<String>): Pair<List<Long>, List<Long>> =
    item.blockedBy.filter { it != item.id }.distinct().partition { !blockerStatus(read[it], nearFinal).lifted }
