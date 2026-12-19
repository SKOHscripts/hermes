package com.skohscripts.hermes.core.guards

/** The lines of a managed block that only carry a timestamp (guards R6), as the block's writer formats them. */
data class TimestampLines(val syncLinePrefix: String, val modifiedRowLabel: String) {
    internal val patterns = listOf(
        Regex("^" + Regex.escape(syncLinePrefix) + ".*$", RegexOption.MULTILINE),
        Regex("^\\|\\s*" + Regex.escape(modifiedRowLabel) + "\\s*\\|.*$", RegexOption.MULTILINE),
    )
}

/**
 * True when blocks [a] and [b] say the same thing (guards R6): line endings, timestamp lines and the blank lines
 * around the block do not count, so a timestamp alone never causes a write.
 */
fun sameBlockContent(a: String?, b: String?, timestamps: TimestampLines): Boolean {
    fun normalise(block: String?): String {
        val text = block.orEmpty().replace("\r\n", "\n").replace('\r', '\n')
        return timestamps.patterns.fold(text) { acc, regex -> regex.replace(acc, "") }.trim()
    }
    return normalise(a) == normalise(b)
}

/** [description] with [block] in place of every block between [markers], or appended after a blank line (guards R7). */
fun replaceOrAppendBlock(description: String?, block: String, markers: Markers): String {
    val text = description.orEmpty()
    if (markers.region.containsMatchIn(text)) return markers.region.replace(text) { block } // lambda: `$` and `\` stay literal
    return appendBlock(text, block)
}

/** [description] without its blocks between [markers], then [block] appended as its last lines (guards R8). */
fun moveBlockToEnd(description: String?, block: String, markers: Markers): String =
    appendBlock(markers.region.replace(description.orEmpty(), ""), block)

private fun appendBlock(text: String, block: String): String {
    val kept = text.trimEnd()
    return if (kept.isEmpty()) "$block\n" else "$kept\n\n$block\n"
}

/**
 * Free text made inert for a table cell of Textile markup (guards R9): whitespace runs, line breaks included, become
 * one space, the column separator becomes `&#124;`, every `=` becomes `&#61;` (guards R12), and the rest is wrapped in
 * `==…==`; no text is a dash.
 */
fun textileCellText(text: String?): String {
    val flat = text.orEmpty().map { if (it.isWhitespace()) ' ' else it }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    // An "=" of the text would end the "==" wrapper early (R12).
    return if (flat.isEmpty()) "-" else "==" + flat.replace("|", "&#124;").replace("=", "&#61;") + "=="
}

/**
 * True when [status] starts with one of [finishedStatuses], case and accents ignored on both sides (guards R10): a
 * request in a finished status is never written to.
 */
fun isFinishedStatus(status: String?, finishedStatuses: List<String>): Boolean {
    if (status.isNullOrEmpty()) return false
    val folded = fold(status)
    return finishedStatuses.any { folded.startsWith(fold(it)) }
}

/** Lower case, without accents, trimmed. */
internal fun fold(text: String): String = buildString {
    for (c in text.lowercase()) {
        if (c in '\u0300'..'\u036f') continue // combining marks of an already decomposed text
        append(ACCENTS[c] ?: c)
    }
}.trim()

// shortcut: precomposed letters of Latin-1 and Latin Extended-A only (common code has no Unicode normalisation, as in
// Kairos's SearchFold); extend the table when a tracker's statuses use other accented letters.
private val ACCENTS: Map<Char, Char> = buildMap {
    fun map(letters: String, base: Char) = letters.forEach { put(it, base) }
    map("àáâãäåāăą", 'a')
    map("çćĉċč", 'c')
    map("ď", 'd')
    map("èéêëēĕėęě", 'e')
    map("ĝğġģ", 'g')
    map("ĥ", 'h')
    map("ìíîïĩīĭį", 'i')
    map("ĵ", 'j')
    map("ķ", 'k')
    map("ĺļľ", 'l')
    map("ñńņň", 'n')
    map("òóôõöōŏő", 'o')
    map("ŕŗř", 'r')
    map("śŝşš", 's')
    map("ţť", 't')
    map("ùúûüũūŭůűų", 'u')
    map("ŵ", 'w')
    map("ýÿŷ", 'y')
    map("źżž", 'z')
}
