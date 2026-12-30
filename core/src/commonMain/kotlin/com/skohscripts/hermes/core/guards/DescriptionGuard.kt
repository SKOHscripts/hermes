package com.skohscripts.hermes.core.guards

/** The two marker lines around a region of a description that HERMES manages. */
data class Markers(val start: String, val end: String) {
    /** Every region from a start marker to the next end marker, across lines. */
    val region: Regex = Regex(Regex.escape(start) + "[\\s\\S]*?" + Regex.escape(end)) // no DOT_MATCHES_ALL on native
}

/**
 * What the description guard must know of one tracker (guards R2 to R4): the [attachments] references of its markup,
 * each the regex's first group when it has one, else the whole match; the [steering] region HERMES writes; and the
 * accepted spellings of the [blockedByHeadings] of the dependency section, none on a tracker that has no section.
 */
class DescriptionRules(val attachments: List<Regex>, val steering: Markers, val blockedByHeadings: List<String> = emptyList())

/** A rule that a description rewrite would break (guards R5). */
sealed interface DescriptionProblem {
    data object Erased : DescriptionProblem

    data class LostAttachments(val names: List<String>) : DescriptionProblem

    data class LostLines(val lines: List<String>, val others: Int) : DescriptionProblem
}

/**
 * The rules that rewriting [old] into [new] would break (guards R1 to R5), empty when the write is safe: total erasure
 * alone, or the lost attachments then the lost team lines.
 */
fun descriptionProblems(old: String?, new: String?, rules: DescriptionRules): List<DescriptionProblem> {
    val before = old.orEmpty()
    val after = new.orEmpty()
    if (before.isNotBlank() && after.isBlank()) return listOf(DescriptionProblem.Erased)
    val problems = mutableListOf<DescriptionProblem>()
    val lost = attachmentReferences(before, rules) - attachmentReferences(after, rules)
    if (lost.isNotEmpty()) {
        problems += DescriptionProblem.LostAttachments(lost.map { it.substringAfterLast(':').substringAfterLast('/') }.sorted())
    }
    // A line may move anywhere, even into a managed region: it only has to appear in the new text (guards R3).
    val missing = teamText(before, rules).lines().map { it.trim() }.filter { it.isNotEmpty() && it !in after }
    if (missing.isNotEmpty()) problems += DescriptionProblem.LostLines(missing.take(SHOWN_LINES).map { it.take(SHOWN_CHARS) }, maxOf(0, missing.size - SHOWN_LINES))
    return problems
}

/** One readable sentence naming every broken rule (guards R5). */
fun refusalMessage(problems: List<DescriptionProblem>): String =
    "The description is not written, as it would lose content: " + problems.joinToString("; ") {
        when (it) {
            DescriptionProblem.Erased -> "the whole description would be erased"
            is DescriptionProblem.LostAttachments -> "attachments would disappear: ${it.names.joinToString()}"
            is DescriptionProblem.LostLines ->
                "team lines would disappear: " + it.lines.joinToString(" / ") { line -> "\"$line\"" } +
                    if (it.others > 0) " (+${it.others} more)" else ""
        }
    }

private const val SHOWN_LINES = 3
private const val SHOWN_CHARS = 60

private fun attachmentReferences(text: String, rules: DescriptionRules): Set<String> =
    rules.attachments.flatMap { regex -> regex.findAll(text).map { it.groupValues.getOrNull(1) ?: it.value } }.toSet()

/** [text] without the regions HERMES manages: every steering region, then the first blocked-by section. */
private fun teamText(text: String, rules: DescriptionRules): String {
    val stripped = rules.steering.region.replace(text, "")
    val section = blockedBySection(stripped, rules.blockedByHeadings) ?: return stripped
    return stripped.removeRange(section)
}

/**
 * The first blocked-by section of [text], its heading being one of the accepted [headings]: from the heading to the
 * next heading, or to the end (guards R3, dependencies R1); none without a heading.
 */
fun blockedBySection(text: String, headings: List<String>): IntRange? {
    if (headings.isEmpty() || '#' !in text) return null
    val spellings = headings.joinToString("|") { heading -> heading.trim().split(Regex("[ \t]+")).joinToString("[ \t]+") { Regex.escape(it) } }
    val match = Regex("^[ \t]*#{1,6}[ \t]*(?:$spellings)[ \t]*:?[ \t]*$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        .find(text) ?: return null
    val rest = text.substring(match.range.last + 1)
    val next = NEXT_HEADING.find(rest)
    val end = if (next != null) match.range.last + 1 + next.range.first else text.length
    return match.range.first until end
}

private val NEXT_HEADING = Regex("^[ \t]*#{1,6}[ \t]+\\S", RegexOption.MULTILINE)
