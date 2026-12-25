package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments

/**
 * A comment a person wrote on a work item, as the learning base keeps it (machine-learning R39): the instant the
 * tracker gives it, and its text. The author is not kept.
 */
data class RecordedComment(val at: String, val body: String)

/** What a text of a work item names (machine-learning R40). */
enum class MentionKind { WORK_ITEM, REQUEST }

/**
 * A mention (machine-learning R40): the work item [number] of the followed [project], or the request [number] of
 * the links, whose [project] is empty; and the [sentence] around it, [SENTENCE_LENGTH] characters at most.
 */
data class Mention(val kind: MentionKind, val project: String, val number: Long, val sentence: String)

/**
 * A mention as the base keeps it: [origin] says where it was read, [DESCRIPTION] or the instant of the comment, and
 * [day] is the day of that text.
 */
data class RecordedMention(val number: Long, val origin: String, val day: String, val mention: Mention)

/** The origin of a mention read in the description of a work item. */
const val DESCRIPTION = "description"

/** The longest sentence kept around a mention (machine-learning R40). */
const val SENTENCE_LENGTH = 200

/** What the base keeps of the comments of a work item: no author. */
fun recorded(comments: List<HumanComment>): List<RecordedComment> = comments.map { RecordedComment(it.createdAt, it.body) }

/**
 * The comments of a work item after a refresh read its [recent] ones (machine-learning R39), from those the base
 * [held], oldest first. The recent ones replace every comment from the time they start at, so that an edited
 * comment gets its new text and a comment the tracker no longer gives leaves; the older ones stay. When the recent
 * ones are all the notes of the work item, they replace every comment.
 */
fun afterRefresh(held: List<RecordedComment>, recent: RecentComments): List<RecordedComment> {
    val since = recent.since ?: return recorded(recent.comments)
    return held.filter { it.at < since } + recorded(recent.comments)
}

/**
 * The comments of a work item after its older ones were [read] with its history (machine-learning R39, R57), from
 * those the base [held]. What was read replaces every comment up to its latest one; the comments the base holds
 * after it, which a refresh read since, stay. A reading that gives no comment changes nothing.
 */
fun afterHistory(held: List<RecordedComment>, read: List<HumanComment>): List<RecordedComment> {
    val older = recorded(read).sortedBy { it.at }
    val latest = older.lastOrNull()?.at ?: return held
    return older + held.filter { it.at > latest }
}

// A reference as people write it: an optional path, then the number after "#".
private val REFERENCE = Regex("""([\w.\-/:&]*)#(\d+)""")

/**
 * The rule that reads the mentions of a text of the work item of a number (machine-learning R40), for the work
 * items of [project]: a work item of a followed project named by its number after `#`, alone for one of the same
 * project or after the path of a [followed] one, or by its web address, which [workItemLink] reads with its number
 * in its first group; and a request of the links, which [requestLink] reads the same way, when the profile has one.
 * A work item does not mention itself; what is named twice is kept once, where it is named first; the mentions come
 * in the order of the text.
 */
fun mentioning(project: String, followed: Set<String>, workItemLink: Regex, requestLink: Regex?): (number: Long, text: String) -> List<Mention> {
    val projects = followed + project
    return { number, text ->
        val found = mutableListOf<Triple<IntRange, MentionKind, Pair<String, Long>>>()
        // The text without its web addresses of work items, at the same positions: a request link or a "#" is not read inside one.
        val rest = StringBuilder(text)
        for (match in workItemLink.findAll(text)) {
            val named = match.groupValues.getOrNull(1)?.toLongOrNull()
            // What stands before the link, up to a space or a bracket, ends with the path of the project.
            val before = text.substring(0, match.range.first).takeLastWhile { !it.isWhitespace() && it !in "()[]<>\"'" }
            val target = projects.filter { before == it || before.endsWith("/$it") }.maxByOrNull { it.length }
            if (named != null && target != null) found += Triple(match.range, MentionKind.WORK_ITEM, target to named)
            for (index in match.range) rest[index] = ' '
        }
        if (requestLink != null) {
            for (match in requestLink.findAll(rest)) {
                val named = match.groupValues.getOrNull(1)?.toLongOrNull() ?: continue
                found += Triple(match.range, MentionKind.REQUEST, "" to named)
                for (index in match.range) rest[index] = ' '
            }
        }
        for (match in REFERENCE.findAll(rest)) {
            val named = match.groupValues[2].toLongOrNull() ?: continue
            // "#12a" is no number, and "&#12;" a character of a web page.
            if (rest.getOrNull(match.range.last + 1)?.let { it.isLetterOrDigit() || it == '_' || it == ';' } == true) continue
            val path = match.groupValues[1]
            val target = when {
                path.none { it.isLetterOrDigit() } && '&' !in path && '/' !in path -> project
                path in projects -> path
                else -> continue
            }
            found += Triple(match.range, MentionKind.WORK_ITEM, target to named)
        }
        found.sortedBy { it.first.first }
            .filterNot { (_, kind, target) -> kind == MentionKind.WORK_ITEM && target == project to number }
            .distinctBy { it.second to it.third }
            .map { (range, kind, target) -> Mention(kind, target.first, target.second, sentenceAround(text, range)) }
    }
}

/**
 * The sentence of [text] that holds [range], on one line (machine-learning R40): from the end of the sentence
 * before, a full stop, an exclamation or a question mark followed by a space, or a line break, to its own. Beyond
 * [SENTENCE_LENGTH] characters, what is kept is cut around [range].
 */
fun sentenceAround(text: String, range: IntRange): String {
    fun ends(index: Int): Boolean {
        val c = text[index]
        return c == '\n' || (c in ".!?" && (index + 1 == text.length || text[index + 1].isWhitespace()))
    }
    var from = range.first
    while (from > 0 && !ends(from - 1)) from--
    var to = range.last + 1
    while (to < text.length && !ends(to)) to++
    if (to < text.length && text[to] != '\n') to++
    fun plain(part: String) = part.replace(Regex("""\s+"""), " ")
    val before = plain(text.substring(from, range.first)).trimStart()
    val named = plain(text.substring(range.first, range.last + 1))
    val after = plain(text.substring(range.last + 1, to)).trimEnd()
    if (before.length + named.length + after.length <= SENTENCE_LENGTH) return before + named + after
    val around = (SENTENCE_LENGTH - named.length).coerceAtLeast(0)
    val left = minOf(before.length, maxOf(around / 2, around - after.length))
    return (before.takeLast(left) + named + after.take(around - left)).take(SENTENCE_LENGTH)
}

private val DAY_OF = Regex("""\d{4}-\d{2}-\d{2}""")

/** The day of an instant as a tracker writes it, `YYYY-MM-DD`; [otherwise] when it does not start with one. */
fun dayOf(instant: String?, otherwise: String): String = instant?.take(10)?.takeIf { DAY_OF.matches(it) } ?: otherwise

/**
 * The rule of the mentions for the work items of a project, and what it reads with, in a text: the base reads its
 * texts again when the [signature] is no longer the one it read them with (a project followed since, another
 * pattern of the requests).
 */
class MentionRules(val signature: String, val read: (number: Long, text: String) -> List<Mention>)

/** [mentioning], with the signature of what it reads with. */
fun mentionRules(project: String, followed: Set<String>, workItemLink: Regex, requestLink: Regex?): MentionRules =
    MentionRules(
        listOf("1", (followed + project).sorted().joinToString(","), workItemLink.pattern, requestLink?.pattern.orEmpty()).joinToString("|"),
        mentioning(project, followed, workItemLink, requestLink),
    )
