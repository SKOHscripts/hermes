package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.FarReader

/**
 * How the blocked-by section reads and is written (dependencies § Business rules): the texts of the profile and the
 * link syntax of the trackers. [headings] and [liftedWords] are accepted spellings, the first one written; [columns]
 * are the five column titles; [syncMarker] holds `{ids}` and [contextMarkers]' start `{id}`; [workItemLink] and
 * [requestLink] capture the number in their first group; [workItemUrl] and [requestUrl] hold `{id}`, `null` writing a
 * short reference; [contextTable] gives the texts of a request's context table, `null` writing none; [elsewhere] reads
 * the work items of other projects, in a product of several trackers (product R18), whose state the rows tell when a run
 * that does not read them [believesRows] (ci-robot R18).
 */
data class SectionFormat(
    val headings: List<String>,
    val columns: List<String>,
    val workItemSource: String,
    val requestSource: String,
    val liftedWords: List<String>,
    val blockingWord: String,
    val openWord: String,
    val developmentFinishedWord: String,
    val closedWord: String,
    val help: String,
    val table: Markers,
    val syncMarker: String,
    val contextMarkers: Markers,
    val workItemLink: Regex,
    val requestLink: Regex,
    val workItemUrl: String?,
    val requestUrl: String?,
    val contextTable: ContextTable? = null,
    val elsewhere: FarReader? = null,
    val believesRows: Boolean = false,
) {
    // A placeholder is split out before escaping: an escaped text may be quoted whole, placeholder included.
    internal val sync = Regex(placeholder(syncMarker, "{ids}", "([\\d,]*)"))
    internal val context = Regex(placeholder(contextMarkers.start, "{id}", "(\\d+)") + "\\n?([\\s\\S]*?)\\n?" + Regex.escape(contextMarkers.end))
    private val sources = "(" + Regex.escape(workItemSource) + "|" + Regex.escape(requestSource) + ")"
    internal val row = Regex("^\\|\\s*([^|]*?)\\s*\\|\\s*$sources\\s*\\|(.*)$")
    internal val olderRow = Regex("^\\|\\s*$sources\\s*\\|(.*)\\|\\s*$")

    internal fun source(name: String) = if (name == workItemSource) BlockerSource.WORK_ITEM else BlockerSource.REQUEST

    /** [text] without its references to the work items of other projects, and these. */
    internal fun apart(text: String): Pair<String, List<FarItem>> {
        val found = elsewhere?.invoke(text).orEmpty()
        return found.foldRight(text) { (range, _), left -> left.replaceRange(range, " ") } to found.map { it.second }
    }

    internal fun isLifted(cell: String) = cell.trim(' ', '*', '_').let { word -> liftedWords.any { it.equals(word, ignoreCase = true) } }
}

/** What the caller knows of a request (dependencies R26); [done] when it is resolved. */
data class RequestInfo(val version: String = "", val status: String = "", val done: Boolean = false, val subject: String = "", val batch: String = "")

/**
 * The profile's texts of a request's context table (dependencies R27): [title] holds `{link}`, [columns] are the two
 * column titles and [fields] name the subject, the status, the target version and the batch.
 */
data class ContextTable(val title: String, val columns: List<String>, val fields: List<String>)

/**
 * What a section is written with beyond its own text (dependencies R26 to R28): the requests [known] by number, those
 * [added] to the ones it declares, and those that a link ties to its work item, [linked].
 */
class SectionRequests(val known: Map<Long, RequestInfo> = emptyMap(), val added: List<Long> = emptyList(), val linked: Collection<Long> = emptyList())

/**
 * What a section declares (dependencies R2): numbers in order, without duplicates; the lifted requests among them; the
 * work items of other projects, [elsewhere] (product R18, R19).
 */
data class DeclaredBlockers(val workItems: List<Long>, val requests: List<Long>, val liftedRequests: List<Long>, val elsewhere: List<FarItem> = emptyList())

enum class BlockerSource { WORK_ITEM, REQUEST }

/** A row already written in the table (dependencies R3); an empty text for what the row does not say. */
data class BlockerRow(val source: BlockerSource, val id: Long, val version: String, val status: String, val lifted: Boolean)

/** The blockers that the section of [description] declares (dependencies R2); none without a section. */
fun declaredBlockers(description: String?, format: SectionFormat): DeclaredBlockers {
    val text = description.orEmpty()
    val bounds = blockedBySection(text, format.headings) ?: return DeclaredBlockers(emptyList(), emptyList(), emptyList())
    val (rows, free) = scan(text.substring(bounds), format)
    val (rest, far) = format.apart(free)
    val workItems = rows.filter { it.source == BlockerSource.WORK_ITEM }.flatMap { it.ids }.toMutableList()
    val requests = rows.filter { it.source == BlockerSource.REQUEST }.flatMap { it.ids }.toMutableList()
    val lifted = rows.filter { it.source == BlockerSource.REQUEST && !it.older && format.isLifted(it.cells.last()) }.flatMap { it.ids }
    workItems += numbers(format.workItemLink, rest)
    requests += numbers(format.requestLink, format.workItemLink.replace(rest, " "))
    workItems += numbers(SHORT_REFERENCE, format.workItemLink.replace(MARKDOWN_LINK.replace(rest, " "), " "))
    val declaredRequests = distinctPositive(requests)
    val named = (rows.flatMap { row -> row.elsewhere.map { format.believed(it, row.cells.getOrNull(1)) } } + far).distinctBy { it.key }
    // A move that led back to this project names a number of its own (product R18).
    val (mine, elsewhere) = named.partition { it.mine }
    workItems += mine.map { it.ref!!.number }
    return DeclaredBlockers(distinctPositive(workItems), declaredRequests, distinctPositive(lifted).filter { it in declaredRequests }, elsewhere)
}

/** The rows already written in the table of [description], one per blocker, the first one kept (dependencies R3). */
fun blockerRows(description: String?, format: SectionFormat): List<BlockerRow> {
    val text = description.orEmpty()
    val bounds = blockedBySection(text, format.headings) ?: return emptyList()
    val found = LinkedHashMap<Pair<BlockerSource, Long>, BlockerRow>()
    for (row in scan(text.substring(bounds), format).first) {
        if (row.older) {
            for (note in OLDER_NOTE.findAll(row.cells.single())) {
                val id = note.groupValues[1].ifEmpty { note.groupValues[2] }.toLongOrNull() ?: continue
                found.getOrPut(row.source to id) { BlockerRow(row.source, id, note.groupValues[3], "", false) }
            }
            continue
        }
        val (version, status, blocking) = (row.cells + listOf("", "", "")).take(3).map { if (it == "-") "" else it }
        for (id in row.ids) found.getOrPut(row.source to id) { BlockerRow(row.source, id, version, status, format.isLifted(blocking)) }
    }
    return found.values.toList()
}

/**
 * True when [a] and [b] say the same thing once line endings, the spaces at the end of each line and the blank lines
 * at both ends are ignored (dependencies R4): a round trip through the tracker never causes a write.
 */
fun descriptionsEquivalent(a: String?, b: String?): Boolean = canonical(a) == canonical(b)

/** The native links recorded by the sync marker of [description], `null` when it has none (dependencies R5). */
fun syncedBlockers(description: String?, format: SectionFormat): List<Long>? =
    format.sync.find(description.orEmpty())?.groupValues?.get(1)?.split(',')?.mapNotNull { it.toLongOrNull() }

/**
 * The work-item blockers wanted once the [section]'s numbers are merged with the [native] links (dependencies R5): the
 * native links are the truth, a number added to the section since the [synced] record is kept, and without a record
 * both sides are kept. The section's order first, then the others ascending; a number that is not positive is dropped.
 */
fun mergeBlockers(section: List<Long>, native: List<Long>, synced: List<Long>?): List<Long> {
    val keep = (if (synced == null) section + native else native + (section - synced.toSet())).filter { it > 0 }.toSet()
    val ordered = section.filter { it > 0 }.distinct().filter { it in keep }
    return ordered + keep.filter { it !in ordered }.sorted()
}

/**
 * [description] with its blocked-by section written from the profile's texts (dependencies R13) and placed above the
 * steering block, in place, or at the end (R14): the requests it declares, then the work-item blockers [workItems]
 * with their [statuses], then those of other projects that it declares (product R18); the native links [synced]
 * recorded, `null` keeping the marker in place. A description without a section, given no blocker, no native link and no
 * request to add, is returned unchanged. [requests] refreshes the rows and the context tables of the requests that are
 * known, and adds requests (R26 to R28).
 */
fun withBlockedBySection(
    description: String?,
    workItems: List<Long>,
    statuses: Map<Long, BlockerStatus>,
    synced: List<Long>?,
    format: SectionFormat,
    steering: Markers,
    requests: SectionRequests = SectionRequests(),
): String {
    val text = description.orEmpty()
    val blockers = distinctPositive(workItems)
    val section = blockedBySection(text, format.headings)
    if (section == null && blockers.isEmpty() && synced.isNullOrEmpty() && requests.added.isEmpty()) return text
    val rows = blockerRows(text, format).associateBy { it.source to it.id }
    val contexts = format.table.region.find(text)?.value
        ?.let { table -> format.context.findAll(table).associate { it.groupValues[1].toLongOrNull() to it.groupValues[2].trim() } }.orEmpty()
    val lines = mutableListOf("## " + format.headings.first(), "", format.table.start)
    (synced?.distinct()?.sorted() ?: syncedBlockers(text, format))?.let { lines += format.syncMarker.replace("{ids}", it.joinToString(",")) }
    lines += "| " + format.columns.joinToString(" | ") + " |"
    lines += "| " + format.columns.joinToString(" | ") { "---" } + " |"
    val read = declaredBlockers(text, format)
    val declared = distinctPositive(read.requests + requests.added)
    for (id in declared) {
        // A request that is not known keeps what its row says (R13).
        val row = rows[BlockerSource.REQUEST to id]
        val known = requests.known[id]
        lines += row(link(format.requestUrl, id), format.requestSource, known?.version ?: row?.version, known?.status ?: row?.status, known?.done ?: (row?.lifted == true), format)
    }
    for (id in blockers) {
        // An unread blocker keeps the status its row says (R13).
        val status = statuses[id]?.let { format.word(it) } ?: rows[BlockerSource.WORK_ITEM to id]?.status.orEmpty()
        lines += row(link(format.workItemUrl, id), format.workItemSource, null, status, format.lifts(status), format)
    }
    val far = section?.let { scan(text.substring(it), format).first }.orEmpty().flatMap { row -> row.elsewhere.filterNot { it.followed }.map { it.key to row.cells.getOrNull(1) } }.toMap()
    for (item in read.elsewhere) {
        val status = format.word(item.status) ?: far[item.key].orEmpty()
        lines += row("[${item.path}](${item.address})", format.workItemSource, null, status, format.lifts(status), format)
    }
    if (declared.isEmpty() && blockers.isEmpty() && read.elsewhere.isEmpty()) lines += "| " + format.columns.joinToString(" | ") { "-" } + " |"
    for (id in declared) {
        val known = requests.known[id]
        val table = format.contextTable
        val context = when {
            known == null || table == null -> contexts[id]
            // The context of a linked request is the steering block's (R27).
            id in requests.linked -> null
            else -> contextTable(table, link(format.requestUrl, id), known)
        }?.takeIf { it.isNotEmpty() } ?: continue
        lines += listOf("", format.contextMarkers.start.replace("{id}", id.toString()), context, format.contextMarkers.end)
    }
    lines += listOf(format.table.end, "", format.help)
    return place(text, lines.joinToString("\n"), format.headings, steering)
}

/**
 * [description] with one line more, which names the [blocker] of another project, and nothing else of it changed (product R73): a row after the
 * last one of the table of HERMES, or in place of its row of dashes; else the first line under the heading of the section; else a section of its
 * own, above the [steering] block or at the end. The text itself when it names that blocker already; `null` when the line would stand in a block
 * of code or in a comment, or when the result would not read as before with that blocker. A blocker that is a [request] is written as the run
 * writes one (dependencies R13): the row of a request, after the other requests. A [bare] address is written for a text whose markup is not known.
 */
fun withBlockerLine(description: String?, blocker: FarItem, format: SectionFormat, steering: Markers, request: RequestInfo? = null, bare: Boolean = false): String? {
    val text = description.orEmpty()
    val before = declaredBlockers(text, format)
    val number = blocker.ref?.number.takeIf { request != null }
    if (number in before.requests || before.elsewhere.any { it.key == blocker.key }) return text
    val section = blockedBySection(text, format.headings)
    val end = if ("\r\n" in text) "\r\n" else "\n"
    val reference = if (bare) blocker.address else if (number == null) "[${blocker.path}](${blocker.address})" else link(format.requestUrl ?: blocker.address, number)
    val status = format.word(blocker.status).orEmpty()
    val row = if (request == null) row(reference, format.workItemSource, null, status, format.lifts(status), format)
        else row(reference, format.requestSource, request.version, request.status, request.done, format)
    val (place, line) = when {
        section == null -> newSection(text, "- $reference", end, format, steering)
        else -> tableRow(text, section, row, end, format, amongRequests = request != null) ?: firstLine(text, section, reference, end)
    }
    if (hidden(text, place.first)) return null
    val new = text.replaceRange(place.first, place.last + 1, line)
    val read = declaredBlockers(new, format)
    val added = if (number == null) read.elsewhere.count { it.key == blocker.key } else read.requests.count { it == number }
    val kept = if (number == null) read.copy(elsewhere = read.elsewhere.filterNot { it.key == blocker.key }) else read.copy(requests = read.requests - number, liftedRequests = read.liftedRequests - number)
    return new.takeIf { added == 1 && kept == before }
}

/**
 * [description] with a paragraph more, the [line] that names a related work item, and nothing else of it changed (product R24): above its blocked-by
 * section, where it would say a blocker, and above the [steering] block, else at the end. `null` when it would stand in a block of code or in a
 * comment, or when the section would not read as before.
 */
fun withRelatedLine(description: String?, line: String, format: SectionFormat?, steering: Markers): String? {
    val text = description.orEmpty()
    val at = listOf(text.indexOf(steering.start), format?.let { blockedBySection(text, it.headings)?.first } ?: -1).filter { it >= 0 }.minOrNull() ?: text.length
    val end = if ("\r\n" in text) "\r\n" else "\n"
    if (hidden(text, at)) return null
    val new = text.replaceRange(at, at, "${gap(text.substring(0, at), end)}$line$end${if (at < text.length) end else ""}")
    return new.takeIf { format == null || declaredBlockers(new, format) == declaredBlockers(text, format) }
}

/** Where the [row] goes in the table of HERMES that the [section] of [text] holds, last or [amongRequests], and what is written there; `null` without that table. */
private fun tableRow(text: String, section: IntRange, row: String, end: String, format: SectionFormat, amongRequests: Boolean): Pair<IntRange, String>? {
    val table = format.table.region.find(text, section.first)?.takeIf { it.range.last in section } ?: return null
    var at = table.range.first
    val rows = mutableListOf<IntRange>()
    for (line in table.value.split('\n')) {
        val written = line.removeSuffix("\r")
        if (written.trimStart().startsWith("|")) rows += at until at + written.length else if (rows.isNotEmpty()) break
        at += line.length + 1
    }
    // The titles and their separator.
    if (rows.size < 2) return null
    val last = rows.last()
    if (text.substring(last).trim() == "| " + format.columns.joinToString(" | ") { "-" } + " |") return last to row
    val after = if (!amongRequests) last else rows.drop(2).lastOrNull { format.row.matchEntire(text.substring(it).trim())?.groupValues?.get(2) == format.requestSource } ?: rows[1]
    return (after.last + 1..after.last) to end + row
}

/** The [reference] as the first line under the heading of the [section] of [text], with the mark of the list that starts there. */
private fun firstLine(text: String, section: IntRange, reference: String, end: String): Pair<IntRange, String> {
    val heading = text.indexOf('\n', section.first).takeIf { it in section } ?: return (text.length until text.length) to "$end$end- $reference$end"
    var at = heading + 1
    for (line in text.substring(at, section.last + 1).split('\n')) {
        if (line.isNotBlank()) {
            val mark = LIST_MARK.find(line)?.value
            return (at until at) to "${mark ?: "- "}$reference$end${if (mark == null) end else ""}"
        }
        at += line.length + 1
    }
    return (heading + 1..heading) to "$end- $reference$end"
}

/** A section of one [line], where dependencies R14 puts one. */
private fun newSection(text: String, line: String, end: String, format: SectionFormat, steering: Markers): Pair<IntRange, String> {
    val at = text.indexOf(steering.start).takeIf { it >= 0 } ?: text.length
    return (at until at) to "${gap(text.substring(0, at), end)}## ${format.headings.first()}$end$end$line$end${if (at < text.length) end else ""}"
}

/** What sets a new paragraph apart from the text [before] it. */
private fun gap(before: String, end: String) = when {
    before.isBlank() || before.endsWith(end + end) -> ""
    before.endsWith(end) -> end
    else -> end + end
}

/** Whether the place [at] of [text] is in a block of code between fences or in a comment, where nobody reads a link. */
private fun hidden(text: String, at: Int): Boolean {
    val before = text.substring(0, at)
    if (before.lastIndexOf("<!--") > before.lastIndexOf("-->")) return true
    var open: String? = null
    for (line in before.lines()) {
        val (fence, after) = FENCE.find(line)?.destructured ?: continue
        if (open == null) open = fence.takeUnless { it.startsWith('`') && '`' in after }
        else if (fence.startsWith(open) && after.isBlank()) open = null
    }
    return open != null
}

private val LIST_MARK = Regex("^ {0,3}[-*+][ \t]+")
private val FENCE = Regex("^\\s*(`{3,}|~{3,})(.*)$")

private fun contextTable(table: ContextTable, link: String, known: RequestInfo): String = (
    listOf(table.title.replace("{link}", link), "", "| " + table.columns.joinToString(" | ") + " |", "| " + table.columns.joinToString(" | ") { "---" } + " |") +
        table.fields.zip(listOf(known.subject, known.status, known.version, known.batch)) { name, value -> "| $name | ${cell(value)} |" }
    ).joinToString("\n")

private fun SectionFormat.word(status: BlockerStatus): String? = when (status) {
    BlockerStatus.UNREAD -> null
    BlockerStatus.OPEN -> openWord
    BlockerStatus.DEVELOPMENT_FINISHED -> developmentFinishedWord
    BlockerStatus.CLOSED -> closedWord
}

/**
 * The blocker [item] of another project as the row whose status is [word] says it, for a run that does not read its tracker (ci-robot R18):
 * a link tells an open work item from a closed one, and not that its development is finished.
 */
private fun SectionFormat.believed(item: FarItem, word: String?): FarItem = when {
    !believesRows || item.status.lifted -> item
    word == developmentFinishedWord -> item.copy(status = BlockerStatus.DEVELOPMENT_FINISHED)
    word == closedWord && item.status == BlockerStatus.UNREAD -> item.copy(status = BlockerStatus.CLOSED)
    else -> item
}

/** Whether a row whose status is that word says its blocker lifted (R6). */
private fun SectionFormat.lifts(status: String) = status == developmentFinishedWord || status == closedWord

private fun row(reference: String, source: String, version: String?, status: String?, lifted: Boolean, format: SectionFormat) =
    "| $reference | $source | ${cell(version)} | ${cell(status)} | ${if (lifted) format.liftedWords.first() else format.blockingWord} |"

private fun link(url: String?, id: Long) = if (url == null) "#$id" else "[#$id](${url.replace("{id}", id.toString())})"

private fun cell(text: String?) = text.orEmpty().replace("|", "\\|").replace("\n", " ").trim().ifEmpty { "-" }

/** The section [block] put into [text]: above the steering block, else in place of the section, else at the end (R14). */
private fun place(text: String, block: String, headings: List<String>, steering: Markers): String {
    if (steering.start in text) {
        var rest = text
        blockedBySection(rest, headings)?.let { section ->
            // A steering block that starts inside the section is not part of it: its own heading ends the section late.
            val steeringAt = rest.indexOf(steering.start, section.first)
            val end = if (steeringAt in section) steeringAt else section.last + 1
            rest = rest.substring(0, section.first).trimEnd() + "\n\n" + rest.substring(end).trimStart('\n')
        }
        val at = rest.indexOf(steering.start)
        return listOf(rest.substring(0, at).trimEnd(), block, rest.substring(at).trim('\n')).filter { it.isNotEmpty() }.joinToString("\n\n") + "\n"
    }
    val section = blockedBySection(text, headings)
    if (section != null) {
        val before = text.substring(0, section.first).trimEnd()
        val after = text.substring(section.last + 1).trimStart('\n')
        return listOf(before, block).filter { it.isNotEmpty() }.joinToString("\n\n") + if (after.isNotEmpty()) "\n\n$after" else ""
    }
    return if (text.isNotBlank()) text.trimEnd() + "\n\n" + block + "\n" else block + "\n"
}

private class ScannedRow(val source: BlockerSource, val ids: List<Long>, val cells: List<String>, val older: Boolean, val elsewhere: List<FarItem> = emptyList())

// Not after a word character, `#` or `!` (headings, anchors), and a whole number.
private val SHORT_REFERENCE = Regex("(?<![\\w#!])[#!](\\d+)\\b")
private val MARKDOWN_LINK = Regex("\\[[^\\]]*\\]\\([^)]*\\)")
private val OLDER_NOTE = Regex("(?:\\[#(\\d+)\\]\\([^)]*\\)|(?<![\\w\\[#])#(\\d+)) _\\(([^)]*)\\)_")

/** The table rows of a [section] by source, and the free text left once rows, context tables and help are taken out. */
private fun scan(section: String, format: SectionFormat): Pair<List<ScannedRow>, String> {
    val rows = mutableListOf<ScannedRow>()
    val rest = mutableListOf<String>()
    for (line in format.context.replace(section, " ").lines()) {
        val text = line.trim()
        val row = format.row.matchEntire(text)
        val older = format.olderRow.matchEntire(text)
        when {
            row != null -> {
                val source = format.source(row.groupValues[2])
                val (own, far) = if (source == BlockerSource.WORK_ITEM) format.apart(row.groupValues[1]) else row.groupValues[1] to emptyList()
                rows += ScannedRow(source, references(own, source, format), cells(row.groupValues[3]), older = false, far)
            }
            older != null -> {
                val source = format.source(older.groupValues[1])
                rows += ScannedRow(source, references(older.groupValues[2], source, format), listOf(older.groupValues[2]), older = true)
            }
            text != format.help.trim() -> rest += line
        }
    }
    return rows to rest.joinToString("\n")
}

/** The references of a row's cell, read by the row's [source]: a bare `#<n>` on a request row is a request. */
private fun references(cell: String, source: BlockerSource, format: SectionFormat): List<Long> {
    val links = when (source) {
        BlockerSource.WORK_ITEM -> numbers(format.workItemLink, cell)
        BlockerSource.REQUEST -> numbers(format.requestLink, format.workItemLink.replace(cell, " "))
    }
    return links + numbers(SHORT_REFERENCE, format.workItemLink.replace(MARKDOWN_LINK.replace(cell, " "), " "))
}

// A cell's `\|` is part of it (R13 escapes it): split at the other pipes, then unescape, so the value round-trips.
private fun cells(rest: String): List<String> = rest.trim().trim('|').split(UNESCAPED_PIPE).map { it.trim().replace("\\|", "|") }

private val UNESCAPED_PIPE = Regex("(?<!\\\\)\\|")

// shortcut: a number past a signed 64-bit integer is not read; no tracker numbers its items that far.
private fun numbers(regex: Regex, text: String): List<Long> = regex.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()

internal fun distinctPositive(numbers: List<Long>): List<Long> = numbers.filter { it > 0 }.distinct()

private fun canonical(text: String?): String =
    text.orEmpty().replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString("\n") { it.trimEnd() }.trim('\n')

private fun placeholder(text: String, name: String, pattern: String): String = text.split(name).joinToString(pattern) { Regex.escape(it) }
