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

    /** The text of the [item], its title as many [times]: three for a criterion, which most titles tell. */
    fun of(item: WorkItem, times: Int = 3): String {
        val lines = lines(item).toList()
        return (List(times) { lines.firstOrNull().orEmpty() } + lines.drop(1).filter { (borne[it] ?: 0) <= HABIT }).joinToString("\n")
    }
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
 * The pages have [proposed] so many values, of which so many were [applied] and [refused] (R47).
 */
@Serializable
data class CriterionTrial(
    val name: String, val criterion: String, val categorised: Int, val least: Int, val cases: Int, val suggested: Int, val right: Int, val frequent: Int, val level: Double?,
    val proposed: Int = 0, val applied: Int = 0, val refused: Int = 0,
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

/** The share that a suggestion must reach (machine-learning R47), from the [past] ones in time, each with its share and whether it was right; `null` when no level is right often enough. */
internal fun levelOf(past: List<Pair<Double, Boolean>>): Double? {
    if (past.size < FEWEST_CASES) return FIRST_LEVEL
    return LEVELS.firstOrNull { level ->
        val reached = past.takeLast(REPLAYED).filter { it.first >= level }
        reached.size >= LEAST_REACHED && reached.count { it.second } * 100 >= LEAST_RIGHT * reached.size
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
 */
fun suggestions(items: List<RecordedItem>, added: List<RecordedEvent>, profile: Profile, made: List<Made> = emptyList(), alive: () -> Unit = {}): List<LearnedCriterion> {
    val settings = profile.categorisation ?: return emptyList()
    val states = profile.dependencies?.workflowStates.orEmpty()
    val themes = profile.dependencies?.themes
    val criteria = settings.criteria()
    val read = items.map { WorkItem(it.number, it.title, it.state, "", it.description, labels = it.labels, createdAt = it.createdAt) }
    val latest = read.latest()
    val texts by lazy { LearnedTexts(latest, OwnWriting(listOf(profile))) }
    val resemblance by lazy { Resemblance(latest.asSequence().onEach { alive() }.map(texts::of)) }
    val labels = read.flatMap { it.labels }.toSet()
    val rows = read.map { categorise(it, criteria, labels, themes.takeIf { settings.preciseThemes }) }
    val rowOf = rows.associateBy { it.item.number }
    val open = latest.filter { it.state == WorkItemState.OPEN }.map { it.number }.toSet()
    val events = added.groupBy { it.number }
    return criteria.indices.filterNot { rank -> states.any(criteria[rank]::fills) }.map { rank ->
        val criterion = criteria[rank]
        val ofThemes = themes != null && criterion.prefix == themes.prefix.trimEnd()
        val filled = rows.filter { rank !in it.missing }.map { it.filled(rank, criterion, themes, events[it.item.number].orEmpty()) }.sortedWith(compareBy({ it.day }, { it.item.number }))
        val least = if (ofThemes) LEAST_THEMED else LEAST_CATEGORISED
        // Once the criterion is filled, by its value or by another, what nobody answered is answered.
        val own = made.filter { it.suggestion.criterion == criterion.prefix }.map { one ->
            val row = rowOf[one.number]
            if (one.applied != null || row == null || rank in row.missing) one else one.copy(applied = one.suggestion.value in row.values[rank])
        }
        val before = CriterionTrial(criterion.name, criterion.prefix, filled.size, least, 0, 0, 0, 0, null, own.size, own.count { it.applied == true }, own.count { it.applied == false })
        if (filled.size < least) return@map LearnedCriterion(before, emptyMap(), own)
        val lacking = rows.filter { it.item.number in open && it.values[rank].isEmpty() }.map { it.item }
        // A theme that must be made more precise would leave the criterion as it is.
        val precise = { value: String -> !ofThemes || !settings.preciseThemes || labels.none { it.startsWith(value + themes!!.separator) } }
        learned(before, filled, lacking, own, precise, { resemblance.read(texts.of(it)) }, alive)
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

private fun learned(
    of: CriterionTrial, filled: List<Filled>, lacking: List<WorkItem>, made: List<Made>, precise: (String) -> Boolean, read: (WorkItem) -> ComparedText, alive: () -> Unit,
): LearnedCriterion {
    // Without those that got a suggestion, applied or not: with the refused ones alone, HERMES would look wrong as it is used, with the others right by itself.
    val helped = made.map { it.number }.toSet()
    // How many were categorised before the day of each: what was labelled the same day is not known yet, as HERMES learns at a refresh.
    val before = HashMap<String, Int>()
    filled.forEachIndexed { place, one -> before.getOrPut(one.day) { place } }
    fun known(place: Int) = before.getValue(filled[place].day)
    val cases = filled.indices.toList().takeLast(LATEST_CATEGORISED).filter { filled[it].late && filled[it].item.number !in helped && known(it) >= of.least }.takeLast(REPLAYED)
    val from = (minOf(filled.size, cases.firstOrNull()?.let(::known) ?: filled.size) - LATEST_CATEGORISED).coerceAtLeast(0)
    val vectors = filled.drop(from).map { alive(); read(it.item) }
    val closenesses = Closenesses(vectors)
    val close = vectors.map { alive(); closenesses.to(it) }

    fun lesson(start: Int, end: Int) = Lesson(filled.subList(start, end), close.subList(start - from, end - from).map { it.copyOfRange(start - from, end - from) }, alive)

    val past = mutableListOf<Pair<Double, Boolean>>()
    var (suggested, right, frequent) = Triple(0, 0, 0)
    var done = 0
    while (done < cases.size) {
        val end = known(cases[done])
        val start = (end - LATEST_CATEGORISED).coerceAtLeast(0)
        val lesson = lesson(start, end)
        val common = filled.subList(0, end).frequent()
        val served = cases.subList(done, minOf(cases.size, done + maxOf(SERVED, end / 20)))
        for (case in served) {
            val truth = filled[case].values
            val best = lesson.best(of.criterion, close[case - from].copyOfRange(start - from, end - from))
            val level = levelOf(past)
            if (best != null && level != null && best.share >= level) {
                suggested++
                if (best.value in truth) right++
                if (common in truth) frequent++
            }
            past += (best?.share ?: 0.0) to (best?.value in truth)
        }
        done += served.size
    }
    val dated = cases.mapIndexed { place, case -> filled[case].day to past[place] } + made.mapNotNull { one -> one.applied?.let { one.day to (one.suggestion.share to it) } }
    val level = levelOf(dated.sortedBy { it.first }.map { it.second })
    val trial = of.copy(cases = cases.size, suggested = suggested, right = right, frequent = frequent, level = level)
    if (trial.verdict == Verdict.REFUSED || lacking.isEmpty()) return LearnedCriterion(trial, emptyMap(), made)
    val start = (filled.size - LATEST_CATEGORISED).coerceAtLeast(0)
    val lesson = lesson(start, filled.size)
    val refused = made.filter { it.applied == false }.map { it.number to it.suggestion.value }.toSet()
    return LearnedCriterion(
        trial,
        lacking.mapNotNull { item ->
            alive()
            lesson.best(of.criterion, closenesses.to(read(item)).copyOfRange(start - from, filled.size - from)) { precise(it) && (item.number to it) !in refused }?.takeIf { it.share >= level!! }?.let { item.number to it }
        }.toMap(),
        made,
    )
}
