package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.queues.epochDay

/** The filters of the inventory (backlog R2); `null` filters nothing. */
data class BacklogFilter(val state: WorkItemState? = null, val milestone: String? = null, val label: String? = null)

/** The items that pass every filter, by number (backlog R2, R4). */
fun filterBacklog(items: List<WorkItem>, filter: BacklogFilter): List<WorkItem> = items
    .filter { item ->
        (filter.state == null || item.state == filter.state) &&
            (filter.milestone == null || item.milestone == filter.milestone) &&
            (filter.label == null || filter.label in item.labels)
    }
    .sortedBy { it.number }

/** What an item has among what the profile can tell (backlog R5); [missing] names the rest: "state", "theme", "milestone", "assignee". */
data class Completeness(val points: Int, val possible: Int, val missing: List<String>)

/** The profile's [workflowStates] and [themes] are `null` when the profile cannot tell them. */
fun completeness(item: WorkItem, workflowStates: List<String>?, themes: ThemeSettings?): Completeness {
    val has = listOfNotNull(
        workflowStates?.let { states -> "state" to item.labels.any { label -> states.any { it.equals(label.trim(), ignoreCase = true) } } },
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
    "blocked_by_work_items", "blocked_by_requests", "link",
)

/**
 * The lines of the CSV export (backlog R7), the column names first, each line as its cells; [blockers] gives what an
 * item's description declares, `null` when the profile cannot tell.
 */
fun backlogCsvRows(items: List<WorkItem>, blockers: (WorkItem) -> DeclaredBlockers?): List<List<String>> = listOf(CSV_COLUMNS) + items.map { item ->
    val declared = blockers(item)
    listOf(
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
        declared?.workItems.orEmpty().joinToString(" "),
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
