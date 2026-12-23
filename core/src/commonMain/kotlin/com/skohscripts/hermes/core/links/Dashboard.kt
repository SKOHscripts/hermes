package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.finalPriority
import kotlin.math.round

/** How a link and its work items disagree (links R16). */
enum class Drift { TO_CLOSE, REOPENED }

/**
 * A link as the dashboard sees it (links R16): [closed] when it has work items and all of them are closed; [priority]
 * is its final priority and [myPriority] the owner's own rating (collaborative-priorities R4).
 */
data class LinkRow(val link: RequestLink, val closed: Boolean, val priority: Double? = null, val myPriority: Int? = null) {
    val resolved: Boolean get() = link.closedAt != null
    val toClose: Boolean get() = resolved && !closed
    val drift: Drift?
        get() = when {
            link.workItems.isEmpty() -> null
            toClose -> Drift.TO_CLOSE
            closed && !resolved -> Drift.REOPENED
            else -> null
        }
}

/**
 * [link] as the dashboard sees it, [closed] being the closed work items that the cache holds (links R16), with its
 * final priority among [stakeholders] and the rating of their owner (collaborative-priorities R4).
 */
fun linkRow(link: RequestLink, closed: Set<Long>, stakeholders: List<Stakeholder> = emptyList()): LinkRow = LinkRow(
    link,
    link.workItems.isNotEmpty() && closed.containsAll(link.workItems),
    finalPriority(link.arbitration, link.reviews, stakeholders),
    stakeholders.firstOrNull { it.owner }?.let { link.reviews[it.id]?.priority },
)

/** The filters of the dashboard (links R18): the values of one list are alternatives, and everything else adds up. */
data class LinkFilters(
    val batches: List<String> = emptyList(),
    val statuses: List<String> = emptyList(),
    val versions: List<String> = emptyList(),
    val myPriorities: List<String> = emptyList(),
    val remainingOnly: Boolean = false,
    val resolvedOnly: Boolean = false,
    val driftOnly: Boolean = false,
    val withoutWorkItem: Boolean = false,
) {
    val none: Boolean get() = this == LinkFilters()
}

/** The rating that no stakeholder gave, among [LinkFilters.myPriorities]. */
const val NOT_RATED = "none"

/** The [rows] that pass [filters], in the order of the dashboard (links R18, R19). */
fun dashboardRows(rows: List<LinkRow>, filters: LinkFilters = LinkFilters()): List<LinkRow> {
    val kept = rows.filter { row ->
        (filters.batches.isEmpty() || row.link.batch in filters.batches) &&
            (filters.statuses.isEmpty() || row.link.status in filters.statuses) &&
            (filters.versions.isEmpty() || row.link.version in filters.versions) &&
            (filters.myPriorities.isEmpty() || (row.myPriority?.toString() ?: NOT_RATED) in filters.myPriorities) &&
            (!filters.remainingOnly || !row.closed) &&
            (!filters.resolvedOnly || row.resolved) &&
            (!filters.driftOnly || row.drift != null) &&
            (!filters.withoutWorkItem || row.link.workItems.isEmpty())
    }.sortedWith(compareBy({ it.link.batch }, { it.priority == null }, { it.priority ?: 0.0 }, { it.link.request }))
    val parents = kept.filter { it.link.parent == null }
    val listed = parents.map { it.link.request }.toSet()
    val children = kept.filter { it.link.parent in listed }.groupBy { it.link.parent }
    return parents.flatMap { listOf(it) + children[it.link.request].orEmpty() } + kept.filter { it.link.parent != null && it.link.parent !in listed }
}

/**
 * The groups of [rows], each with its name, `null` for the links without one (links R19): by batch in the order of
 * the list, or by version, sorted by name with the links without version last.
 */
fun groupRows(rows: List<LinkRow>, byVersion: Boolean): List<Pair<String?, List<LinkRow>>> {
    val groups = rows.groupBy { (if (byVersion) it.link.version else it.link.batch)?.takeIf(String::isNotEmpty) }.toList()
    return if (byVersion) groups.sortedWith(compareBy({ it.first == null }, { it.first.orEmpty() })) else groups
}

/**
 * A work item as the links see it (links R25): every link that targets it, the requests without parent first, and
 * whether its requests are all resolved, as the sync reads it before it gives the solvable state (links R11).
 */
data class LinkedWorkItem(val number: Long, val links: List<RequestLink>, val allResolved: Boolean) {
    /** Targeted by several links. */
    val shared: Boolean get() = links.size > 1
}

/**
 * The work items that the [listed] links target, by number, each with every one of [links] that targets it, whatever
 * the filters that chose [listed] (links R25). A link never read leaves its work items unresolved.
 */
fun linkedWorkItems(links: List<RequestLink>, listed: List<RequestLink>, triggerStatuses: List<String>): List<LinkedWorkItem> =
    listed.flatMap { it.workItems }.distinct().sorted().map { number ->
        val own = links.filter { number in it.workItems }.sortedWith(compareBy({ it.parent != null }, { it.request }))
        LinkedWorkItem(number, own, own.isNotEmpty() && own.all { it.syncedAt != null && statusIsSolvable(it.status, triggerStatuses) })
    }

/** The links of one version, and those among them whose work is not closed. */
data class VersionCount(val version: String?, val total: Int, val remaining: Int)

/** The counts of the dashboard (links R17). */
data class LinkStats(
    val total: Int,
    val resolved: Int,
    val resolvedPercent: Int,
    val remaining: Int,
    val toClose: Int,
    val drifted: Int,
    val withoutWorkItem: Int,
    val byVersion: List<VersionCount>,
    val withoutVersion: VersionCount?,
)

/** Counts [rows] (links R17). */
fun linkStats(rows: List<LinkRow>): LinkStats {
    val versions = groupRows(rows, byVersion = true).map { (version, links) -> VersionCount(version, links.size, links.count { !it.closed }) }
    val resolved = rows.count { it.resolved }
    return LinkStats(
        total = rows.size,
        resolved = resolved,
        // kotlin.math.round sends a half to the even number, as the reference's rounding does.
        resolvedPercent = if (rows.isEmpty()) 0 else round(100.0 * resolved / rows.size).toInt(),
        remaining = rows.count { !it.closed },
        toClose = rows.count { it.toClose },
        drifted = rows.count { it.drift != null },
        withoutWorkItem = rows.count { it.link.workItems.isEmpty() },
        byVersion = versions.filter { it.version != null },
        withoutVersion = versions.firstOrNull { it.version == null },
    )
}
