package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection

/**
 * How the blocked-by section reads and is written (dependencies § Business rules): the texts of the profile and the
 * link syntax of the trackers. [headings] and [liftedWords] are accepted spellings, the first one written; [columns]
 * are the five column titles; [syncMarker] holds `{ids}` and [contextMarkers]' start `{id}`; [workItemLink] and
 * [requestLink] capture the number in their first group; [workItemUrl] and [requestUrl] hold `{id}`, `null` writing a
 * short reference.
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
) {
    // A placeholder is split out before escaping: an escaped text may be quoted whole, placeholder included.
    internal val sync = Regex(placeholder(syncMarker, "{ids}", "([\\d,]*)"))
    internal val context = Regex(placeholder(contextMarkers.start, "{id}", "(\\d+)") + "\\n?([\\s\\S]*?)\\n?" + Regex.escape(contextMarkers.end))
    private val sources = "(" + Regex.escape(workItemSource) + "|" + Regex.escape(requestSource) + ")"
    internal val row = Regex("^\\|\\s*([^|]*?)\\s*\\|\\s*$sources\\s*\\|(.*)$")
    internal val olderRow = Regex("^\\|\\s*$sources\\s*\\|(.*)\\|\\s*$")

    internal fun source(name: String) = if (name == workItemSource) BlockerSource.WORK_ITEM else BlockerSource.REQUEST

    internal fun isLifted(cell: String) = cell.trim(' ', '*', '_').let { word -> liftedWords.any { it.equals(word, ignoreCase = true) } }
}

/** What a section declares (dependencies R2): numbers in order, without duplicates; the lifted requests among them. */
data class DeclaredBlockers(val workItems: List<Long>, val requests: List<Long>, val liftedRequests: List<Long>)

enum class BlockerSource { WORK_ITEM, REQUEST }

/** A row already written in the table (dependencies R3); an empty text for what the row does not say. */
data class BlockerRow(val source: BlockerSource, val id: Long, val version: String, val status: String, val lifted: Boolean)

/** The blockers that the section of [description] declares (dependencies R2); none without a section. */
fun declaredBlockers(description: String?, format: SectionFormat): DeclaredBlockers {
    val text = description.orEmpty()
    val bounds = blockedBySection(text, format.headings) ?: return DeclaredBlockers(emptyList(), emptyList(), emptyList())
    val (rows, rest) = scan(text.substring(bounds), format)
    val workItems = rows.filter { it.source == BlockerSource.WORK_ITEM }.flatMap { it.ids }.toMutableList()
    val requests = rows.filter { it.source == BlockerSource.REQUEST }.flatMap { it.ids }.toMutableList()
    val lifted = rows.filter { it.source == BlockerSource.REQUEST && !it.older && format.isLifted(it.cells.last()) }.flatMap { it.ids }
    workItems += numbers(format.workItemLink, rest)
    requests += numbers(format.requestLink, format.workItemLink.replace(rest, " "))
    workItems += numbers(SHORT_REFERENCE, format.workItemLink.replace(MARKDOWN_LINK.replace(rest, " "), " "))
    val declaredRequests = distinctPositive(requests)
    return DeclaredBlockers(distinctPositive(workItems), declaredRequests, distinctPositive(lifted).filter { it in declaredRequests })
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

private class ScannedRow(val source: BlockerSource, val ids: List<Long>, val cells: List<String>, val older: Boolean)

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
                rows += ScannedRow(source, references(row.groupValues[1], source, format), cells(row.groupValues[3]), older = false)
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

private fun cells(rest: String): List<String> = rest.trim().trim('|').split('|').map { it.trim() }

// shortcut: a number past a signed 64-bit integer is not read; no tracker numbers its items that far.
private fun numbers(regex: Regex, text: String): List<Long> = regex.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()

internal fun distinctPositive(numbers: List<Long>): List<Long> = numbers.filter { it > 0 }.distinct()

private fun canonical(text: String?): String =
    text.orEmpty().replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString("\n") { it.trimEnd() }.trim('\n')

private fun placeholder(text: String, name: String, pattern: String): String = text.split(name).joinToString(pattern) { Regex.escape(it) }
