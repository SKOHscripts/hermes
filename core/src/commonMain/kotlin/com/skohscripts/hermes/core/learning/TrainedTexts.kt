package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.profile.Profile
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.Serializable

/** The name of the training of the texts in the base (machine-learning § Data model). */
const val TEXTS = "R60"

/** How many times a training starts again on what was known on a day of the past, and what it reads of the comments of a work item. */
private const val PARTS = 4
private const val COMMENTS_READ = 5_000

/** After how many days, or how much of a base that grew, in hundredths, the texts of a project are read again (machine-learning R60). */
const val TEXTS_DAYS = 7
const val TEXTS_GROWTH = 10

/** Two work items of a project of which one names the other, since the [day] of that text (machine-learning R60). */
data class DatedLink(val one: Long, val other: Long, val day: String)

/**
 * What the [words] alone and the words with the training gave on the same past cases of a criterion (machine-learning R11, R60). [judged] holds the cases of the training, on which its
 * level is set again as people answer: it stays with the vectors, out of the record.
 */
@Serializable
data class TextTrial(val words: CriterionTrial, val trained: CriterionTrial, val judged: List<PastSuggestion> = emptyList()) {
    val criterion get() = trained.criterion

    /** Whether the training serves for this criterion: it is right often enough, and gives clearly more good suggestions than the words. */
    val wins: Boolean get() = trained.verdict == Verdict.PROVEN && trained.right > words.right && trained.right >= (1 + MARGIN) * words.right
}

/** What a training of the texts read (machine-learning R69): so many work items, of which some with a [described] text, with comments and with a [subjects], and the [links] between them. */
@Serializable
data class TextsRead(val items: Int, val described: Int, val commented: Int, val links: Int, val subjects: Int)

/** What the comments of a work item give to a training: the first [COMMENTS_READ] characters of what they say, each with its day, without the reminders that HERMES [wrote] (machine-learning R60). */
fun toRead(comments: List<RecordedComment>, wrote: OwnWriting): List<RecordedComment> {
    var left = COMMENTS_READ
    return comments.filterNot { wrote.reminds(it.body) }.mapNotNull { one -> if (left <= 0) null else RecordedComment(one.at.take(10), comparedText(one.body).take(left).also { left -= it.length + 1 }) }
}

/** What a training of the texts measured, for each criterion, and what it [read] (machine-learning R62). */
@Serializable
data class TextTrials(val criteria: List<TextTrial>, val read: TextsRead) {
    /** What the record keeps of them: the figures, without the cases. */
    fun report() = copy(criteria = criteria.map { it.copy(judged = emptyList()) })
}

/** The latest of these work items, whose texts a training reads, in the order of their creation (machine-learning R60). */
fun latest(items: List<RecordedItem>): List<RecordedItem> = items.sortedWith(compareBy({ it.createdAt.orEmpty() }, { it.number })).takeLast(LATEST_READ)

/**
 * Whether the texts of a project of so many [items] are to be read [today] (machine-learning R60): nothing was made of them yet, or it was [on] a day a week ago, or the
 * work items were a tenth fewer when they were [read]. It is asked only once something has changed.
 */
fun textsDue(items: Int, read: TextsRead, on: LocalDate, today: LocalDate): Boolean = on.daysUntil(today) >= TEXTS_DAYS || minOf(items, LATEST_READ) * 100 >= read.items * (100 + TEXTS_GROWTH)

/** What a training made of the texts of a project (machine-learning R60): the [vectors] of its words, and what they were worth for each criterion. */
class TrainedTexts(val vectors: AdjustedVectors, val trials: TextTrials) {
    /** How the texts of a [project] are read by these vectors. */
    internal fun reader(project: CategorisedProject): TextReader = reader(vectors, Vocabulary(), project.texts)
}

private fun reader(vectors: AdjustedVectors, vocabulary: Vocabulary, texts: LearnedTexts): TextReader = { item -> vectors.read(vocabulary, vocabulary.read(texts, item)) }

private fun Vocabulary.read(texts: LearnedTexts, item: WorkItem): WordCounts = texts.parts(item).let { (title, rest) -> read(title, rest.joinToString("\n")) }

/**
 * Trains the vectors of the words of a project on its history (machine-learning R60): the texts of its latest [items], the [comments] people wrote on them ([toRead]), the [links]
 * between them and their themes. It is judged first on the past cases of each criterion (R11): the vectors are adjusted on what was known before each of four days of the past (R15),
 * then once more on everything. `null` while no criterion has the past cases to judge it on. What the words gave on the same work items, [byWords], is not made again.
 */
fun trainTexts(
    items: List<RecordedItem>, added: List<RecordedEvent>, comments: Map<Long, List<RecordedComment>>, links: List<DatedLink>, profile: Profile, made: List<Made> = emptyList(),
    byWords: List<CriterionTrial> = emptyList(), alive: () -> Unit = {},
): TrainedTexts? {
    val project = CategorisedProject(items, added, profile, made, alive)
    val judged = project.criteria.filter { it.days.size >= FEWEST_CASES }
    if (judged.isEmpty()) return null
    val vocabulary = Vocabulary()
    val read = project.read.associateBy { it.number }.let { of -> latest(items).map { of.getValue(it.number) } }
    val places = read.withIndex().associate { (place, item) -> item.number to place }
    val texts = read.map { alive(); vocabulary.read(project.texts, it) }
    val subjects = project.themes?.filled.orEmpty().mapNotNull { one -> places[one.item.number]?.let { Triple(it, one.day, one.values) } }

    /** What was known before a [day], everything without one; a work item that did not exist yet has no text, so that it keeps its place. */
    fun known(day: String?): Known {
        val count = if (day == null) read.size else read.indexOfFirst { it.createdAt.orEmpty().take(10) >= day }.let { if (it < 0) read.size else it }
        val about = arrayOfNulls<Set<String>>(count)
        for ((place, since, values) in subjects) if (place < count && (day == null || since < day)) about[place] = values
        return Known(
            texts.subList(0, count),
            (0 until count).map { place -> comments[read[place].number].orEmpty().takeWhile { day == null || it.at < day }.takeIf { it.isNotEmpty() }?.let { alive(); vocabulary.read("", it.joinToString("\n") { one -> one.body }) } },
            links.filter { day == null || it.day < day }.mapNotNull { link ->
                val (one, other) = (places[link.one] ?: return@mapNotNull null) to (places[link.other] ?: return@mapNotNull null)
                (maxOf(one, other) to minOf(one, other)).takeIf { one != other && it.first < count }
            }.distinct().sortedWith(compareBy({ it.first }, { it.second })),
            about.map { it.orEmpty() },
        )
    }

    val days = judged.flatMap { it.days }.sorted()
    val readers = (0 until PARTS).map { days[it * days.size / PARTS] }.distinct().map { day -> day to reader(known(day).let { adjusted(vocabulary, it, alive) }, vocabulary, project.texts) }
    val trials = judged.map { one -> one.replay(readers).let { TextTrial(byWords.find { trial -> trial.criterion == one.of.criterion && !trial.trained } ?: one.trial(one.replay()), one.trial(it).copy(trained = true), it.judged) } }
    val all = known(null)
    return TrainedTexts(
        adjusted(vocabulary, all, alive),
        TextTrials(trials, TextsRead(read.size, all.texts.count { it.rest.sum() >= LEAST_WORDS }, all.said.count { it != null }, all.links.size, all.subjects.count { it.isNotEmpty() })),
    )
}
