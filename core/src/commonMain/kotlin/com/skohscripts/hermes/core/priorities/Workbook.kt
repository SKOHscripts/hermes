package com.skohscripts.hermes.core.priorities

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.links.LinkRow
import com.skohscripts.hermes.core.links.RequestLink
import kotlin.math.round

/** The keys of the workbook's first row (collaborative-priorities R9): the import finds its columns by them. */
const val REQUEST_KEY = "requestId"
const val ARBITRATION_KEY = "arbitration"
const val PRIORITY_KEY = "priority:"
const val COMMENT_KEY = "comment:"

/** One cell of the workbook (collaborative-priorities R10): its [number] when it is one, else its [text]; [address] is where it links to. */
data class SheetCell(val text: String = "", val number: Double? = null, val address: String? = null)

/** The texts of the workbook, which the application takes from its catalogue. */
class WorkbookTexts(
    /** The label of a fixed key. */
    val label: (key: String) -> String,
    val priority: (name: String) -> String,
    val comment: (name: String) -> String,
    val subRequest: (request: Long, parent: Long) -> String,
    val open: String,
    val closed: String,
)

/**
 * The sheet of [rows] (collaborative-priorities R9, R10): the keys, the labels, then one row per link, with the
 * [followed] fields of the profile and a pair of columns per stakeholder. [cached] gives the addresses of the work
 * items of [project], and [requestAddress] the address of a request, `{id}` being its number.
 */
fun workbookRows(
    rows: List<LinkRow>,
    stakeholders: List<Stakeholder>,
    followed: List<String>,
    project: String,
    cached: Map<Long, WorkItem>,
    requestAddress: String?,
    texts: WorkbookTexts,
): List<List<SheetCell>> {
    val fixed = listOf(REQUEST_KEY, "batch", "subject", "status", "version")
    val keys = fixed + followed.map { "followed:$it" } + listOf("workItems", "workItemState") +
        stakeholders.flatMap { listOf(PRIORITY_KEY + it.id, COMMENT_KEY + it.id) } + listOf(ARBITRATION_KEY, "mean")
    val labels = fixed.map(texts.label) + followed + listOf("workItems", "workItemState").map(texts.label) +
        stakeholders.flatMap { listOf(texts.priority(it.name), texts.comment(it.name)) } + listOf(ARBITRATION_KEY, "mean").map(texts.label)
    fun number(value: Number?) = SheetCell(number = value?.toDouble())
    return listOf(keys.map(::SheetCell), labels.map(::SheetCell)) + rows.map { row ->
        val link = row.link
        val address = requestAddress?.replace("{id}", "${link.request}")
        val request = link.parent?.let { SheetCell(texts.subRequest(link.request, it), address = address) } ?: SheetCell(number = link.request.toDouble(), address = address)
        val state = if (row.closed) texts.closed else if (link.workItems.isEmpty()) "" else texts.open
        val workItems = SheetCell(
            link.workItems.joinToString(", ") { "$project#$it" },
            address = link.workItems.firstNotNullOfOrNull { number -> cached[number]?.webUrl?.takeIf(String::isNotEmpty) },
        )
        listOf(request, SheetCell(link.batch), SheetCell(link.subject), SheetCell(link.status), SheetCell(link.version.orEmpty())) +
            followed.map { SheetCell(link.followed[it].orEmpty()) } + listOf(workItems, SheetCell(state)) +
            stakeholders.flatMap { listOf(number(link.reviews[it.id]?.priority), SheetCell(link.reviews[it.id]?.comment.orEmpty())) } +
            listOf(number(link.arbitration), number(weightedMean(link.reviews, stakeholders)?.let { round(it * 100) / 100 }))
    }
}

/** A filled value that replaced a different stored one (collaborative-priorities R12): [field] is "priority", "comment" or "arbitration". */
data class Divergence(val request: Long, val field: String, val stakeholder: String?, val old: String?, val new: String)

/** A row that the import skipped, or the sheet it refused (collaborative-priorities R12). */
data class RowError(val row: Int, val kind: String)

const val MISSING_REQUEST_KEY = "missingRequestIdKey"
const val INVALID_REQUEST = "invalidRequestId"
const val INVALID_VALUE = "invalidValue"

/** What an import did (collaborative-priorities R12): [updated] counts the requests that had a link and were read. */
data class ImportReport(
    val updated: Int = 0,
    val created: List<Long> = emptyList(),
    val undeclared: List<String> = emptyList(),
    val divergences: List<Divergence> = emptyList(),
    val errors: List<RowError> = emptyList(),
) {
    /** A sheet without the request key: nothing was read. */
    val refused: Boolean get() = errors.any { it.kind == MISSING_REQUEST_KEY }
}

private val NUMBER = Regex("\\d+")

/**
 * [links] after the import of [sheet], rows of cell texts, and what it did (collaborative-priorities R11, R12): the
 * columns are found by the keys of the first row, a filled cell replaces, an empty one keeps, a request without link
 * gets one, and a row in error is skipped whole.
 */
fun importSheet(links: List<RequestLink>, sheet: List<List<String?>>, stakeholders: List<Stakeholder>): Pair<List<RequestLink>, ImportReport> {
    if (sheet.isEmpty()) return links to ImportReport()
    val columns = sheet[0].withIndex().filter { !it.value.isNullOrBlank() }.associate { it.value!!.trim() to it.index }
    val requestColumn = columns[REQUEST_KEY] ?: return links to ImportReport(errors = listOf(RowError(1, MISSING_REQUEST_KEY)))
    val ids = columns.keys.filter { it.startsWith(PRIORITY_KEY) || it.startsWith(COMMENT_KEY) }.map { it.substringAfter(':') }.distinct().sorted()
    val names = stakeholders.associate { it.id to it.name }
    fun request(text: String?): Long? =
        text?.trim()?.let { it.toDoubleOrNull()?.takeIf(Double::isFinite)?.toLong() ?: NUMBER.find(it)?.value?.toLongOrNull() }?.takeIf { it > 0 }

    val merged = links.associateByTo(LinkedHashMap()) { it.request }
    var updated = 0
    val created = mutableListOf<Long>()
    val divergences = mutableListOf<Divergence>()
    val errors = mutableListOf<RowError>()
    // Row 2 is the labels, unless somebody deleted them and a request sits there.
    val first = if (request(sheet.getOrNull(1)?.getOrNull(requestColumn)) != null) 1 else 2
    for ((index, row) in sheet.withIndex().drop(first)) {
        fun cell(key: String) = columns[key]?.let(row::getOrNull)?.trim().orEmpty()
        if (row.getOrNull(requestColumn).isNullOrBlank()) continue
        val number = request(row[requestColumn])
        if (number == null) {
            errors += RowError(index + 1, INVALID_REQUEST)
            continue
        }
        val stored = merged[number]
        var link = stored ?: RequestLink(number)
        val found = mutableListOf<Divergence>()
        var bad = false
        for (id in ids) {
            val priority = wholePriority(cell(PRIORITY_KEY + id)).getOrElse { null.also { bad = true } }
            val comment = cell(COMMENT_KEY + id)
            if (priority == null && comment.isEmpty()) continue
            val old = link.reviews[id] ?: Review()
            if (priority != null && priority != old.priority) found += Divergence(number, "priority", names[id] ?: id, old.priority?.toString(), "$priority")
            if (comment.isNotEmpty() && comment != old.comment) found += Divergence(number, "comment", names[id] ?: id, old.comment.ifEmpty { null }, comment)
            link = link.copy(reviews = link.reviews + (id to Review(priority ?: old.priority, comment.ifEmpty { old.comment })))
        }
        val arbitration = wholePriority(cell(ARBITRATION_KEY)).getOrElse { null.also { bad = true } }
        if (arbitration != null) {
            if (arbitration != link.arbitration) found += Divergence(number, "arbitration", null, link.arbitration?.toString(), "$arbitration")
            link = link.copy(arbitration = arbitration)
        }
        if (bad) {
            errors += RowError(index + 1, INVALID_VALUE)
            continue
        }
        merged[number] = link
        if (stored == null) {
            created += number
        } else {
            updated++
            divergences += found
        }
    }
    return merged.values.toList() to ImportReport(updated, created, ids.filter { it !in names }, divergences, errors)
}
