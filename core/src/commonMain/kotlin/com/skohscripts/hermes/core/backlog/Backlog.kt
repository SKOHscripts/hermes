package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.queues.epochDay
import kotlin.math.round

/** The type of a work item (backlog R18): it answers a request that a link names, or it is a development. */
enum class ItemType { TRACKED_REQUEST, DEVELOPMENT }

/** The type of the item of this [number], given the numbers that the links name (backlog R18). */
fun itemType(number: Long, tracked: Set<Long>): ItemType = if (number in tracked) ItemType.TRACKED_REQUEST else ItemType.DEVELOPMENT

/** The filters of the inventory (backlog R2); `null` filters nothing. */
data class BacklogFilter(
    val state: WorkItemState? = null,
    val milestone: String? = null,
    val label: String? = null,
    val type: ItemType? = null,
    /** A text that the title holds, without case, or the number of the item, with or without "#". */
    val search: String? = null,
    /** The names of the trackers to list, all when empty (product R43): a list holds the items of one, so its caller applies it. */
    val trackers: List<String> = emptyList(),
    /** Whether the list begins with those that have the best chance to be closed soon (machine-learning R71): an order, which filters nothing. */
    val soonest: Boolean = false,
)

/** Whether [item] passes the [search] of a filter (backlog R2): the number is compared whole, so that "12" does not find #120. */
private fun found(item: WorkItem, search: String): Boolean {
    val text = search.trim()
    return text.isEmpty() || item.title.contains(text, ignoreCase = true) || text.removePrefix("#") == "${item.number}"
}

/** The items that pass every filter, by number (backlog R2, R4); [tracked] holds the numbers that the links name (R18). */
fun filterBacklog(items: List<WorkItem>, filter: BacklogFilter, tracked: Set<Long> = emptySet()): List<WorkItem> = items
    .filter { item ->
        (filter.state == null || item.state == filter.state) &&
            (filter.milestone == null || item.milestone == filter.milestone) &&
            (filter.label == null || filter.label in item.labels) &&
            (filter.type == null || itemType(item.number, tracked) == filter.type) &&
            (filter.search == null || found(item, filter.search))
    }
    .sortedBy { it.number }

/** The counters of a list (backlog R3): [trackedPercent] is the rounded share of the tracked requests, 0 for an empty list. */
data class BacklogCounters(val total: Int, val open: Int, val closed: Int, val tracked: Int, val development: Int, val trackedPercent: Int)

/** Counts [items] by state and by type (backlog R3), [tracked] holding the numbers that the links name (R18). */
fun backlogCounters(items: List<WorkItem>, tracked: Set<Long>): BacklogCounters =
    counters(items.size, items.count { it.state == WorkItemState.OPEN }, items.count { it.number in tracked })

/** The counters of the lists of several trackers, added up (product R43); the share is that of the whole. */
fun List<BacklogCounters>.total(): BacklogCounters = counters(sumOf { it.total }, sumOf { it.open }, sumOf { it.tracked })

private fun counters(total: Int, open: Int, tracked: Int): BacklogCounters {
    // A half goes to the even number, as in the reference and in the other shares of the application.
    val percent = if (total == 0) 0 else round(100.0 * tracked / total).toInt()
    return BacklogCounters(total, open, total - open, tracked, total - tracked, percent)
}

/** What an item has among what the profile can tell (backlog R5); [missing] names the rest: "state", "theme", "milestone", "assignee". */
data class Completeness(val points: Int, val possible: Int, val missing: List<String>)

/** The profile's [workflowStates] and [themes] are `null` when the profile cannot tell them; a list without any state tells none. */
fun completeness(item: WorkItem, workflowStates: List<String>?, themes: ThemeSettings?): Completeness {
    val has = listOfNotNull(
        workflowStates?.takeIf { it.isNotEmpty() }?.let { states -> "state" to item.labels.any { label -> states.any { it.equals(label.trim(), ignoreCase = true) } } },
        themes?.let { "theme" to item.labels.any { label -> label.startsWith(it.prefix) && !label.substring(it.prefix.length).startsWith(it.separator) } },
        "milestone" to !item.milestone.isNullOrEmpty(),
        "assignee" to item.assignees.isNotEmpty(),
    )
    return Completeness(has.count { it.second }, has.size, has.filterNot { it.second }.map { it.first })
}

/** The hygiene of the open items (backlog R6): three counts, and the stale items with the first of them, by number. */
data class Hygiene(val noMilestone: Int, val noAssignee: Int, val noLabel: Int, val staleCount: Int, val stale: List<WorkItem>)

fun backlogHygiene(items: List<WorkItem>, today: String, staleDays: Int = 30, top: Int = 20): Hygiene {
    val open = items.filter { it.state == WorkItemState.OPEN }
    val now = epochDay(today)
    val stale = open.filter { item -> epochDay(item.updatedAt)?.let { now != null && now - it >= staleDays } == true }.sortedBy { it.number }
    return Hygiene(open.count { it.milestone.isNullOrEmpty() }, open.count { it.assignees.isEmpty() }, open.count { it.labels.isEmpty() }, stale.size, stale.take(top))
}

private val CSV_COLUMNS = listOf(
    "number", "title", "state", "labels", "milestone", "milestone_due", "assignees", "author", "created", "closed", "updated", "weight",
    "tracked_request", "blocked_by_work_items", "blocked_by_requests", "link",
)

/**
 * The lines of the CSV export (backlog R7), the column names first, each line as its cells; [tracked] holds the
 * numbers that the links name (R18), and [blockers] gives what an item's description declares, `null` when the profile
 * cannot tell. The name of the [tracker] of the items, when the product has several, is the first column (product R43).
 */
fun backlogCsvRows(items: List<WorkItem>, tracked: Set<Long>, tracker: String? = null, blockers: (WorkItem) -> DeclaredBlockers?): List<List<String>> = listOf(listOfNotNull("tracker".takeIf { tracker != null }) + CSV_COLUMNS) + items.map { item ->
    val declared = blockers(item)
    listOfNotNull(tracker?.let(::text)) + listOf(
        "${item.number}",
        text(item.title),
        if (item.state == WorkItemState.OPEN) "open" else "closed",
        text(item.labels.joinToString(" ")),
        text(item.milestone),
        item.milestoneDueDate.orEmpty(),
        text(item.assignees.joinToString(" ")),
        text(item.author),
        item.createdAt.orEmpty(),
        item.closedAt.orEmpty(),
        item.updatedAt.orEmpty(),
        item.weight?.toString().orEmpty(),
        if (item.number in tracked) "yes" else "no",
        text((declared?.workItems.orEmpty() + declared?.elsewhere.orEmpty().map { it.name.ifEmpty { "?" } }).joinToString(" ")),
        declared?.let { it.requests - it.liftedRequests.toSet() }.orEmpty().joinToString(" "),
        text(item.webUrl),
    )
}

/** [rows] as a CSV text (backlog R7), without the byte-order mark, which belongs to the file. */
fun csv(rows: List<List<String>>): String = rows.joinToString("") { line -> line.joinToString(";", postfix = "\r\n", transform = ::quoted) }

// A spreadsheet runs a cell that starts with one of these as a formula: the apostrophe makes it text.
private fun text(value: String?): String = value.orEmpty().let { if (it.firstOrNull() in setOf('=', '+', '-', '@')) "'$it" else it }

private fun quoted(field: String): String =
    if (field.any { it == ';' || it == '"' || it == '\n' || it == '\r' } || field != field.trim()) "\"${field.replace("\"", "\"\"")}\"" else field
