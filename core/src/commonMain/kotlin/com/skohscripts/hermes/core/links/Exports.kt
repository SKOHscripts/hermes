package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.WorkbookTexts
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.priorities.weightedMean

/** The base of the share link as it is kept (exports-and-sharing R9): [text] without the "/" that ends it, and nothing for a blank, which means the address of the page. */
fun shareBase(text: String): String? = text.trim().trimEnd('/').ifEmpty { null }

/**
 * [text] as a spreadsheet reads it as a text (exports-and-sharing R3): an apostrophe in front of what it would run
 * as a formula. A leading "-" stays, because comments often start with one.
 */
fun csvSafe(text: String): String = if (text.firstOrNull() in setOf('=', '+', '@', '\t', '\r')) "'$text" else text

/**
 * The lines of the CSV file of [rows] (exports-and-sharing R2), the column names first, each line as its cells, with
 * the [followed] fields of the profile and a pair of columns per stakeholder, in the words of [texts].
 */
fun linkCsvRows(rows: List<LinkRow>, stakeholders: List<Stakeholder>, followed: List<String>, texts: WorkbookTexts): List<List<String>> {
    val names = listOf("requestId", "parent", "batch", "subject", "status", "version").map(texts.label) + followed +
        listOf("workItems", "workItemState", "finalPriority", "mean").map(texts.label) + stakeholders.flatMap { listOf(texts.priority(it.name), texts.comment(it.name)) }
    return listOf(names) + rows.map { row ->
        val link = row.link
        listOf("${link.request}", link.parent?.toString().orEmpty(), csvSafe(link.batch), csvSafe(link.subject), csvSafe(link.status), csvSafe(link.version.orEmpty())) +
            followed.map { csvSafe(link.followed[it].orEmpty()) } +
            listOf(
                link.workItems.joinToString(","),
                if (link.workItems.isEmpty()) "" else if (row.closed) texts.closed else texts.open,
                shownPriority(row.priority),
                shownPriority(weightedMean(link.reviews, stakeholders)),
            ) +
            stakeholders.flatMap { listOf(link.reviews[it.id]?.priority?.toString().orEmpty(), csvSafe(link.reviews[it.id]?.comment.orEmpty())) }
    }
}

/**
 * The filters that [filters] sets, in the order an export says them (exports-and-sharing R5): the kind of each,
 * and its values for the four lists, `null` being the requests the owner did not rate.
 */
fun filterRecall(filters: LinkFilters): List<Pair<String, List<String?>>> = listOf(
    "batch" to filters.batches,
    "status" to filters.statuses,
    "version" to filters.versions,
    "myPriority" to filters.myPriorities.map { it.takeIf { value -> value != NOT_RATED } },
).filter { it.second.isNotEmpty() } + listOf(
    "remainingOnly" to filters.remainingOnly,
    "resolvedOnly" to filters.resolvedOnly,
    "driftOnly" to filters.driftOnly,
    "withoutWorkItem" to filters.withoutWorkItem,
).filter { it.second }.map { it.first to emptyList() }
