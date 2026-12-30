package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Categorised
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.categorise
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.dependencies.ancestors
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ThemeSettings
import kotlinx.serialization.Serializable

/** The name of this use in the base (machine-learning § Data model). */
const val SUGGESTIONS = "ML8"

/** The categorised work items that a criterion asks for before it suggests anything, and those that the criterion of the themes does (machine-learning § The suggested values). */
const val LEAST_CATEGORISED = 100
const val LEAST_THEMED = 200

/** The categorised work items learned from, the latest ones; how many of them must bear a value for it to be suggested, and how many one of these values. */
const val LATEST_CATEGORISED = 2_000
const val LEAST_BORNE = 3
private const val LEAST_BEARING = 10

/** The work items whose words say what is rare in the project, and among which a value is suggested to the open ones. */
internal const val LATEST_READ = 5_000

/** The past cases replayed, and those that one learning serves at least: HERMES learns at a refresh, not at each label. */
private const val REPLAYED = 300
private const val SERVED = 25

/** The level before anything was judged here; then the levels tried, how often the suggestions must be right there, in %, and how many must have reached it (machine-learning R47). */
private const val FIRST_LEVEL = 0.8
private val LEVELS = (60..95 step 5).map { it / 100.0 }
const val LEAST_RIGHT = 80
private const val LEAST_REACHED = 20

/** How many of the work items that weighed the most are named with a suggestion (machine-learning R14). */
private const val NAMED = 3

/** What a title starts with that is no part of it: "[Bug]", "feat:", "fix(export):". */
private val PREFIX = Regex("^\\s*(?:\\[[^\\]]{1,30}\\]\\s*[:-]?\\s*)+|^\\s*[A-Za-zé]{2,14}(?:\\([^)]{1,30}\\))?\\s*:\\s+(?=\\S)")

/** A [title] without what is no part of it, whole when nothing else is left. */
internal fun titleAlone(title: String): String = title.replaceFirst(PREFIX, "").ifEmpty { title }

/** The texts of the [items] of a tracker as they are learned from and searched: the title without its prefix, then the lines that are no habit of the tracker, nor what HERMES [wrote]. */
internal class LearnedTexts(items: List<WorkItem>, private val wrote: OwnWriting = OwnWriting()) {
    private val borne = HashMap<String, Int>()

    init {
        for (item in items) for (line in lines(item).toSet()) borne[line] = (borne[line] ?: 0) + 1
    }

    private fun lines(item: WorkItem) = linesOf(comparedText(item.copy(title = titleAlone(item.title)), wrote))

    /** The title of the [item], then the rest of its text. */
    fun parts(item: WorkItem): Pair<String, List<String>> = lines(item).toList().let { lines -> lines.firstOrNull().orEmpty() to lines.drop(1).filter { (borne[it] ?: 0) <= HABIT } }

    /** The text of the [item], its title as many [times]: three for a criterion, which most titles tell. */
    fun of(item: WorkItem, times: Int = 3): String = parts(item).let { (title, rest) -> (List(times) { title } + rest).joinToString("\n") }
}

/**
 * A value that HERMES suggests for a work item (machine-learning R29): the [criterion], by its prefix, that lacks it, the label, its [share], from 0
 * to 1, and the work items that weighed the most for it, which all bear it.
 */
@Serializable
data class Suggestion(val criterion: String, val value: String, val share: Double, val because: List<Long>)

/** A [suggestion] that a page made on a [day] for the work item [number] (machine-learning R47): [applied] or refused, `null` while neither is known. */
data class Made(val number: Long, val suggestion: Suggestion, val day: String, val applied: Boolean?)

/**
 * What the replay of a criterion on the past of a project gave (machine-learning R11, R29): of [cases] work items that a person filled without help,
 * HERMES would have [suggested] a value for so many, each time with what was known before, and been [right] so many times, where the most
 * [frequent] value was right for so many of the same ones. [level] is the share that a suggestion must reach now, `null` when none is right often enough.
 * The pages have [proposed] so many values, of which so many were [applied] and [refused] (R47). The texts were read by their words, and by what a training
 * made of these too when [trained] (R60).
 */
@Serializable
data class CriterionTrial(
    val name: String, val criterion: String, val categorised: Int, val least: Int, val cases: Int, val suggested: Int, val right: Int, val frequent: Int, val level: Double?,
    val proposed: Int = 0, val applied: Int = 0, val refused: Int = 0, val trained: Boolean = false,
) {
    /** `null` while the criterion has too few categorised work items. */
    val verdict: Verdict?
        get() = when {
            categorised < least -> null
            level == null -> Verdict.REFUSED
            cases < FEWEST_CASES -> Verdict.PUBLIC
            // How often each was wrong; a value that is always right leaves nothing to beat.
            right > frequent && beats(1.0 * (suggested - right), 1.0 * (suggested - frequent)) -> Verdict.PROVEN
            else -> Verdict.REFUSED
        }
}

/** What a training of the suggestions recorded (machine-learning R62), one trial for each criterion. */
@Serializable
data class SuggestionTrials(val criteria: List<CriterionTrial>)

/** What was learned of a criterion: its [trial], what it suggests, by work item, and what became of what the pages [made]. */
class LearnedCriterion(val trial: CriterionTrial, val suggested: Map<Long, Suggestion>, val made: List<Made> = emptyList())

/** The share that a suggestion must reach (machine-learning R47), from the [past] ones in time; `null` when no level is right often enough. */
internal fun levelOf(past: List<PastSuggestion>): Double? {
    if (past.size < FEWEST_CASES) return FIRST_LEVEL
    return LEVELS.firstOrNull { level ->
        val reached = past.takeLast(REPLAYED).filter { it.share >= level }
        reached.size >= LEAST_REACHED && reached.count { it.right } * 100 >= LEAST_RIGHT * reached.size
    }
}

/** A categorised work item: the [values] that fill the criterion, the [day] it was first filled, and whether that came [late], once a person had seen it without. */
internal class Filled(val item: WorkItem, val values: Set<String>, val day: String, val late: Boolean)

/** The most frequent of the values of these work items, the first by name of several. */
private fun List<Filled>.frequent(): String? = flatMap { it.values }.groupingBy { it }.eachCount().entries.minWithOrNull(compareBy({ -it.value }, { it.key }))?.key

/** What the work items [filled] teach, whose closeness to each other is [close], in the same order (machine-learning § The suggested values). */
internal class Lesson(filled: List<Filled>, close: List<FloatArray>, alive: () -> Unit = {}) {
    val values = filled.flatMap { it.values }.groupingBy { it }.eachCount().filterValues { it >= LEAST_BORNE }.keys.sorted()
    private val places = filled.indices.filter { place -> filled[place].values.any { it in values } }.toIntArray()
    private val learned = places.map { filled[it] }

    // One value alone would be suggested for everything, and where most values are borne once or twice, little is left to learn from.
    private val classifier = if (values.size < 2 || places.size < LEAST_BEARING) null else classifier(places.map { close[it].at(places) }, values.map { value -> BooleanArray(learned.size) { value in learned[it].values } }, alive)

    private fun FloatArray.at(places: IntArray) = FloatArray(places.size) { this[places[it]] }

    /** The value of the highest share for a text so [close] to each of the work items learned, among those that [may] be suggested, with the work items that weighed the most for it. */
    fun best(criterion: String, close: FloatArray, may: (String) -> Boolean = { true }): Suggestion? {
        val read = classifier ?: return null
        val near = close.at(places)
        val (value, share) = values.indices.filter { may(values[it]) }.map { it to read.share(it, near) }.maxByOrNull { it.second } ?: return null
        val because = learned.indices.filter { values[value] in learned[it].values }.sortedByDescending { read.speaks(value, it, near[it]) }.take(NAMED)
        return Suggestion(criterion, values[value], share, because.map { learned[it].item.number })
    }
}

/** Those of these work items that are read for the rarity of their words: the open ones, then the closed ones, the latest first. */
internal fun List<WorkItem>.latest(most: Int = LATEST_READ): List<WorkItem> =
    if (size <= most) this else sortedWith(compareBy<WorkItem> { it.state != WorkItemState.OPEN }.thenByDescending { it.createdAt.orEmpty() }.thenByDescending { it.number }).take(most)

/**
 * What the categorised [items] of a project teach of each criterion of its [profile], with the label events [added] to them, and what they suggest for the
 * open ones that lack a value (machine-learning R29): nothing that a person refused among what the pages [made]. A criterion whose values are workflow states has none.
 * What a training made of the texts, [trained], reads them beside their words for the criteria where it won (R60).
 */
fun suggestions(
    items: List<RecordedItem>, added: List<RecordedEvent>, profile: Profile, made: List<Made> = emptyList(), trained: TrainedTexts? = null, alive: () -> Unit = {},
): List<LearnedCriterion> {
    val project = CategorisedProject(items, added, profile, made, alive)
    val read = trained?.reader(project)
    return project.criteria.map { one -> trained?.trials?.criteria?.find { it.criterion == one.of.criterion && it.wins }?.let { one.suggested(it, read!!) } ?: one.suggested() }
}

/** The work items of a project as its criteria are learned (machine-learning § The suggested values), and what [alive] says between two steps. */
internal class CategorisedProject(items: List<RecordedItem>, added: List<RecordedEvent>, profile: Profile, made: List<Made>, val alive: () -> Unit) {
    val read = items.map { WorkItem(it.number, it.title, it.state, "", it.description, labels = it.labels, createdAt = it.createdAt) }
    private val latest = read.latest()
    val texts by lazy { LearnedTexts(latest, OwnWriting(listOf(profile))) }
    private val resemblance by lazy { Resemblance(latest.asSequence().onEach { alive() }.map(texts::of)) }
    val criteria: List<TaughtCriterion>

    /** Those of the themes, whose labels say a subject. */
    var themes: TaughtCriterion? = null
        private set

    init {
        val settings = profile.categorisation
        val states = profile.dependencies?.workflowStates.orEmpty()
        val themes = profile.dependencies?.themes
        val criteria = settings?.criteria().orEmpty()
        val labels = read.flatMap { it.labels }.toSet()
        val rows = read.map { categorise(it, criteria, labels, themes.takeIf { settings?.preciseThemes == true }) }
        val rowOf = rows.associateBy { it.item.number }
        val open = latest.filter { it.state == WorkItemState.OPEN }.map { it.number }.toSet()
        val events = added.groupBy { it.number }
        this.criteria = criteria.indices.filterNot { rank -> states.any(criteria[rank]::fills) }.map { rank ->
            val criterion = criteria[rank]
            val ofThemes = themes != null && criterion.prefix == themes.prefix.trimEnd()
            val filled = rows.filter { rank !in it.missing }.map { it.filled(rank, criterion, themes, events[it.item.number].orEmpty()) }.sortedWith(compareBy({ it.day }, { it.item.number }))
            // Once the criterion is filled, by its value or by another, what nobody answered is answered.
            val own = made.filter { it.suggestion.criterion == criterion.prefix }.map { one ->
                val row = rowOf[one.number]
                if (one.applied != null || row == null || rank in row.missing) one else one.copy(applied = one.suggestion.value in row.values[rank])
            }
            val before = CriterionTrial(
                criterion.name, criterion.prefix, filled.size, if (ofThemes) LEAST_THEMED else LEAST_CATEGORISED, 0, 0, 0, 0, null,
                own.size, own.count { it.applied == true }, own.count { it.applied == false },
            )
            val lacking = rows.filter { it.item.number in open && it.values[rank].isEmpty() }.map { it.item }
            // A theme that must be made more precise would leave the criterion as it is.
            val precise = { value: String -> !ofThemes || !settings!!.preciseThemes || labels.none { it.startsWith(value + themes!!.separator) } }
            TaughtCriterion(before, filled, lacking, own, precise, { resemblance.read(texts.of(it)) }, alive).also { if (ofThemes) this.themes = it }
        }
    }
}

/** This row as it teaches the criterion of this [rank]: a theme counts without those above it, which come with it. */
private fun Categorised.filled(rank: Int, criterion: Criterion, themes: ThemeSettings?, added: List<RecordedEvent>): Filled {
    val created = item.createdAt.orEmpty().take(10)
    val first = added.filter { it.kind == EventKind.LABEL_ADDED && criterion.fills(it.value) }.minByOrNull { it.day }
    val above = themes?.let { ancestors(values[rank], it) }.orEmpty()
    // What a refresh dated was seen without the label by the one before.
    return Filled(item, values[rank].toSet() - above.toSet(), first?.day ?: created, first != null && (first.day > created || !first.fromTracker))
}

/** A past suggestion as it was judged (machine-learning R47): its [day], its [share], and whether it was [right]. */
@Serializable
data class PastSuggestion(val day: String, val share: Double, val right: Boolean)

/** What the replay of a criterion gave: each case as it was [judged], how many were [suggested], how many of these were [right], and how many the most [frequent] value. */
internal class Replay(val judged: List<PastSuggestion>, val suggested: Int, val right: Int, val frequent: Int)

/** Gives the vector of the text of a work item, as a training reads it (machine-learning R60). */
internal typealias TextReader = (WorkItem) -> FloatArray

/**
 * A criterion of a project as it is learned and judged: the work items that are [filled], by the day they were, those that are [lacking] a value, what the
 * pages [made] of it, which values are [precise] enough, and what the words of a text [read] give.
 */
internal class TaughtCriterion(
    val of: CriterionTrial, val filled: List<Filled>, private val lacking: List<WorkItem>, private val made: List<Made>, private val precise: (String) -> Boolean,
    private val read: (WorkItem) -> ComparedText, private val alive: () -> Unit,
) {
    // How many were categorised before the day of each: what was labelled the same day is not known yet, as HERMES learns at a refresh.
    private val before = HashMap<String, Int>().also { before -> filled.forEachIndexed { place, one -> before.getOrPut(one.day) { place } } }

    /** The past cases that are judged. Without those that got a suggestion, applied or not: with the refused ones alone, HERMES would look wrong as it is used, with the others right by itself. */
    private val cases = made.map { it.number }.toSet().let { helped ->
        if (filled.size < of.least) emptyList()
        else filled.indices.toList().takeLast(LATEST_CATEGORISED).filter { filled[it].late && filled[it].item.number !in helped && known(it) >= of.least }.takeLast(REPLAYED)
    }
    val days: List<String> get() = cases.map { filled[it].day }
    private val from = (minOf(filled.size, cases.firstOrNull()?.let(::known) ?: filled.size) - LATEST_CATEGORISED).coerceAtLeast(0)
    private val vectors by lazy { filled.drop(from).map { alive(); read(it.item) } }
    private val closenesses by lazy { Closenesses(vectors) }
    private val close by lazy { vectors.map { alive(); closenesses.to(it) } }

    private fun known(place: Int) = before.getValue(filled[place].day)

    /** What those filled from [start] to [end] teach, their texts read by their words, and by [reader] too when there is one. */
    private inner class Taught(private val start: Int, private val end: Int, private val reader: TextReader?) {
        private val near = reader?.let { read -> Nearness(filled.subList(start, end).map { alive(); read(it.item) }) }
        private val lesson = Lesson(filled.subList(start, end), (start until end).map { alive(); close(filled[it].item, close[it - from]) }, alive)

        /** The closeness of an [item] to each of them: the mean of the two by [words], and of that of the training when there is one. */
        private fun close(item: WorkItem, words: FloatArray): FloatArray = words.copyOfRange(start - from, end - from).also { close ->
            if (near != null) near.to(reader!!(item)).let { own -> for (index in close.indices) close[index] = (2 * close[index] + own[index]) / 3 }
        }

        fun best(item: WorkItem, words: FloatArray, may: (String) -> Boolean = { true }) = lesson.best(of.criterion, close(item, words), may)
    }

    /** Judges the past cases, each with what was known before its day and at the level of that moment; [readers] are what the trainings made of the texts, each from its day on. */
    fun replay(readers: List<Pair<String, TextReader>> = emptyList()): Replay {
        val judged = mutableListOf<PastSuggestion>()
        var (suggested, right, frequent) = Triple(0, 0, 0)
        fun reader(case: Int) = readers.lastOrNull { it.first <= filled[case].day }
        while (judged.size < cases.size) {
            val done = judged.size
            val end = known(cases[done])
            val reader = reader(cases[done])
            val taught = Taught((end - LATEST_CATEGORISED).coerceAtLeast(0), end, reader?.second)
            val common = filled.subList(0, end).frequent()
            for (case in cases.subList(done, minOf(cases.size, done + maxOf(SERVED, end / 20))).takeWhile { reader(it) === reader }) {
                val truth = filled[case].values
                val best = taught.best(filled[case].item, close[case - from])
                val level = levelOf(judged)
                if (best != null && level != null && best.share >= level) {
                    suggested++
                    if (best.value in truth) right++
                    if (common in truth) frequent++
                }
                judged += PastSuggestion(filled[case].day, best?.share ?: 0.0, best?.value in truth)
            }
        }
        return Replay(judged, suggested, right, frequent)
    }

    /** What a replay of the [past] says of this criterion, at the level that it sets now with the answers. */
    fun trial(past: Replay) = of.copy(cases = past.judged.size, suggested = past.suggested, right = past.right, frequent = past.frequent, level = level(past.judged))

    /** What the words suggest for the work items that lack a value, once they were judged on the past. */
    fun suggested(): LearnedCriterion = if (filled.size < of.least) LearnedCriterion(of, emptyMap(), made) else suggested(trial(replay()), null)

    /** What the words and a training suggest, as this [trial] of the training judged them on the past, with the answers since. */
    fun suggested(trial: TextTrial, reader: TextReader): LearnedCriterion = suggested(
        trial.trained.copy(categorised = of.categorised, level = level(trial.judged), proposed = of.proposed, applied = of.applied, refused = of.refused), reader,
    )

    /** The level that the past cases [judged] and the answers set (machine-learning R47). */
    private fun level(judged: List<PastSuggestion>): Double? =
        levelOf((judged + made.mapNotNull { one -> one.applied?.let { PastSuggestion(one.day, one.suggestion.share, it) } }).sortedBy { it.day })

    private fun suggested(trial: CriterionTrial, reader: TextReader?): LearnedCriterion {
        if (trial.verdict == Verdict.REFUSED || lacking.isEmpty()) return LearnedCriterion(trial, emptyMap(), made)
        val taught = Taught((filled.size - LATEST_CATEGORISED).coerceAtLeast(0), filled.size, reader)
        val refused = made.filter { it.applied == false }.map { it.number to it.suggestion.value }.toSet()
        return LearnedCriterion(
            trial,
            lacking.mapNotNull { item ->
                alive()
                taught.best(item, closenesses.to(read(item))) { precise(it) && (item.number to it) !in refused }?.takeIf { it.share >= trial.level!! }?.let { item.number to it }
            }.toMap(),
            made,
        )
    }
}
