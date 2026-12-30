package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.profile.LearningSettings
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** How far a project looks for the past of the others (machine-learning R67): nowhere, in its tracker, or in every selected project. */
enum class Reach {
    PROJECT, TRACKER, SELECTED;

    /** Its value in the profile. */
    val key: String get() = name.lowercase()
}

/**
 * Which projects teach the others (machine-learning R67): all but those [unselected], each by its [BaseProject.id], and how far
 * the [dates] reach.
 */
data class Selection(val unselected: Set<String> = emptySet(), val dates: Reach = Reach.SELECTED) {
    /** Whether [project] learns from the past of [other]: from its own, always. */
    fun teaches(other: BaseProject, project: BaseProject): Boolean = other == project || other.id !in unselected && when (dates) {
        Reach.PROJECT -> false
        Reach.TRACKER -> other.tracker == project.tracker
        Reach.SELECTED -> true
    }

    /** Those of the [releases] that [project] learns from. */
    fun read(releases: List<PastRelease>, project: BaseProject): List<PastRelease> = releases.filter { teaches(it.project, project) }
}

/** The selection that the settings of a profile say (machine-learning R67). */
fun LearningSettings?.selection(): Selection = if (this == null) Selection() else Selection(unselected.toSet(), Reach.entries.first { it.key == datesReach })

/** Under this many past releases of the project that learns, what another one brings to its dates is not said (machine-learning R68). */
const val MEASURED_RELEASES = 15

/** The projects that one measure compares at most, those with the most delivered releases (machine-learning R68). */
const val MEASURED_PROJECTS = 10

/**
 * How many times the releases are drawn again for the interval of a gap, and how many draws the intervals of one measure leave out
 * on each side, one in 40, shared between its projects: more projects do not make a word given by chance more likely.
 */
private const val DRAWS = 2_000
private const val LEFT_OUT = DRAWS / 40

/** What a project brings to the dates of another (machine-learning R68), in a word. */
enum class Brings { HELPS, HARMS, NOTHING, TOO_FEW }

/**
 * The mean loss of the corrected dates [with] a project and [without] it, lower being better, and the interval of the gap, from [low] to
 * [high] (machine-learning R68); or that of a learned figure and of the current one (R11).
 */
@Serializable
data class Scores(val with: Double, val without: Double, val low: Double, val high: Double) {
    /** By how much a [gap] brings the figure closer, as a percentage of what it missed without what is compared; under 0, it is further. */
    fun closer(gap: Double): Int = if (without == 0.0) 0 else (-100 * gap / without).roundToInt()

    /** By how much what is compared brings the figure closer. */
    val closer: Int get() = closer(with - without)
}

/** What the [project], named by its [BaseProject.id], brings to the dates of another over so many of its [releases]; no [scores] when they are too few (machine-learning R68). */
@Serializable
data class Contribution(val project: String, val releases: Int, val scores: Scores? = null) {
    val brings: Brings
        get() = when {
            scores == null -> Brings.TOO_FEW
            scores.high < 0 -> Brings.HELPS
            scores.low > 0 -> Brings.HARMS
            else -> Brings.NOTHING
        }
}

/** What a measure of [day] found each project to bring (machine-learning R68), under the selection of that day: the projects [unselected] and the reach of the [dates]. */
@Serializable
data class Measure(val day: String, val unselected: List<String>, val dates: Reach, val found: List<Contribution>) {
    val selection: Selection get() = Selection(unselected.toSet(), dates)
}

/** What a [given] median (0.5) or cautious (0.85, 0.9) value costs beside the [real] one, on their logarithm: a [share] of the real ones should not exceed it. */
internal fun missed(given: Double, real: Double, share: Double): Double = (ln(real) - ln(given)).let { if (it > 0) share * it else (share - 1) * it }

/** The means of the [gaps] of releases drawn again [DRAWS] times, in order: their ends give the interval of the mean. */
private fun means(gaps: List<Double>): List<Double> {
    val random = Random(FORECAST_SEED)
    return List(DRAWS) { List(gaps.size) { gaps.random(random) }.average() }.sorted()
}

/** The mean losses of [pairs], one a release, [out] draws left out on each side of the interval of their gap. */
internal fun scores(pairs: List<Pair<Double, Double>>, out: Int = LEFT_OUT): Scores {
    val means = means(pairs.map { (with, without) -> with - without })
    return Scores(pairs.map { it.first }.average(), pairs.map { it.second }.average(), means[out - 1], means[DRAWS - out - 1])
}

/** How far the dates of [release], corrected by the releases [read] on the day of [case], were from its end (machine-learning § What a project brings). */
private fun loss(read: List<PastRelease>, release: PastRelease, case: PastCase): Double {
    val judged = Judged(release, case, correction(read, release.project, case.day))
    fun missed(given: Int, share: Double) = missed(given.toDouble(), case.took.toDouble(), share)
    return missed(judged.correctedP50, 0.5) + missed(judged.correctedP85, 0.85)
}

/**
 * What each project within the reach of [project] brings to its corrected dates (machine-learning R68), one after the other: the
 * dates of its past releases, with what the selection of [past] gives them to read, then without that project.
 * shortcut: each case weighs the whole past again, 15 s for 100 releases against 10 projects of 50; add up the weights once when bases grow past that.
 */
fun contributions(past: Past, project: BaseProject): Sequence<Contribution> {
    val read = past.readBy(project)
    val own = read.filter { it.project == project }
    val with by lazy { own.associateWith { release -> release.cases.associateWith { loss(read, release, it) } } }
    val others = read.filter { it.project != project }.groupBy { it.project }.entries.sortedWith(compareBy({ -it.value.size }, { it.key.id })).take(MEASURED_PROJECTS)
    return others.asSequence().map { (other, taught) ->
        val known = taught.minOf { it.end }
        // Before the first release of the other project, the two corrections are the same: these cases say nothing of it.
        val cases = own.associateWith { release -> release.cases.filter { it.day > known } }.filterValues { it.isNotEmpty() }
        if (cases.size < MEASURED_RELEASES) return@map Contribution(other.id, cases.size)
        val left = read.filter { it.project != other }
        val pairs = cases.map { (release, held) -> held.map { with.getValue(release).getValue(it) }.average() to held.map { loss(left, release, it) }.average() }
        Contribution(other.id, cases.size, scores(pairs, LEFT_OUT / others.size))
    }
}
