package com.skohscripts.hermes.core.learning

import com.skohscripts.wip.forecast.Percentiles
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.round
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** The name of this use in the base (machine-learning § Data model): that of decision 0008. */
const val ADDITIONS = "ML5"

/**
 * The work items that a release will gain before its end (machine-learning R27): 10 % of the past gave fewer than [p10], half no
 * more than [p50], 10 % more than [p90].
 */
@Serializable
data class Additions(val p10: Int, val p50: Int, val p90: Int) {
    operator fun contains(added: Int): Boolean = added in p10..p90
}

/**
 * What a release usually gains, on ln(1 + n), from its open work items, held within what the public projects showed; and by how
 * much 5, 10, … 100 % of their releases went beyond it at most (machine-learning § What will still be added). Measured once, on 43
 * public projects, on 2026-12-30: to change them is to measure again.
 */
private const val USUAL = 1.322
private const val POWER = 0.411
private val OPEN = 3..81
private val PUBLIC_GAPS = listOf(-2.13, -1.77, -1.22, -1.01, -0.79, -0.57, -0.39, -0.27, -0.11, 0.03, 0.17, 0.32, 0.43, 0.59, 0.79, 0.99, 1.21, 1.55, 2.03, 5.19)

/** What their releases gained, as a share of the work items they held: the current method, that the learned one must beat (machine-learning § Measures). */
private val PUBLIC_SHARES = listOf(0.0, 0.02, 0.0714, 0.118, 0.158, 0.212, 0.259, 0.321, 0.389, 0.48, 0.583, 0.696, 0.833, 1.0, 1.21, 1.56, 1.91, 2.67, 4.56, 132.0)

private fun usual(open: Int): Double = USUAL + POWER * ln(open.coerceIn(OPEN).toDouble())

/** Those of the [releases] of one project that ended before [day], the [release] itself left out: all that its additions are learned from (machine-learning R27). */
private fun before(releases: List<PastRelease>, day: LocalDate, release: String) = releases.filter { it.end < day && it.title != release }

/** The three weighed percentiles of what the cases of [read] [gave], a release weighing 1, beside the [shipped] values of the public ones, 5 in all, as work items. */
private fun range(read: List<PastRelease>, shipped: List<Double>, gave: (PastCase) -> Double, items: (Double) -> Double): Additions {
    val samples = read.flatMap { release -> release.cases.map { Percentiles.Sample(gave(it), 1.0 / release.cases.size) } } + shipped.map { Percentiles.Sample(it, OTHERS_WEIGHT.toDouble() / shipped.size) }
    fun at(share: Double) = maxOf(0, round(items(Percentiles.weighted(samples, share)!!)).toInt())
    return Additions(at(0.1), at(0.5), at(0.9))
}

/** What the [release], with [open] work items to be done on [day], will still gain, learned on the delivered [releases] of its project (machine-learning R27). */
fun additions(releases: List<PastRelease>, day: LocalDate, release: String, open: Int): Additions =
    range(before(releases, day, release), PUBLIC_GAPS, { ln1p(it.added.toDouble()) - usual(it.open) }) { expm1(usual(open) + it) }

private fun shares(releases: List<PastRelease>, day: LocalDate, release: String, total: Int): Additions =
    range(before(releases, day, release), PUBLIC_SHARES, { it.added.toDouble() / it.total }) { it * total }

/** The cases that a replay reads, the latest releases first, and the fewest, with the releases they come from, that judge a figure (machine-learning R11): a long release alone gives 50. */
private const val REPLAYED = 300
const val FEWEST_CASES = 50
const val FEWEST_JUDGED = 10

/** By how much a learned figure must be better, and how many of the real values its range must hold, in % (machine-learning R11, R13). */
internal const val MARGIN = 0.05
const val LEAST_HELD = 70
const val MOST_HELD = 90

/** Whether a learned figure is better than the current one by the margin (machine-learning R11). */
internal val Scores.beats: Boolean get() = beats(with, without)

internal fun beats(with: Double, without: Double): Boolean = with <= (1 - MARGIN) * without

/** What a replay says of a learned figure (machine-learning R11): shown, and proven here or on the public projects alone; or not shown. */
enum class Verdict { PROVEN, PUBLIC, REFUSED }

/**
 * What the replay of a learned figure on the past of a project gave (machine-learning R11): over so many [cases] of [releases], [inside]
 * % of the real values within its range, each release counting for one, and its [scores] beside those of the current method, `null`
 * without a case. With one forecast a release, the range [held] for that many of them.
 */
@Serializable
data class Trial(val cases: Int, val releases: Int, val held: Int, val inside: Int, val scores: Scores?) {
    val verdict: Verdict
        get() = when {
            cases < FEWEST_CASES || releases < FEWEST_JUDGED -> Verdict.PUBLIC
            scores!!.beats && inside >= LEAST_HELD -> Verdict.PROVEN
            else -> Verdict.REFUSED
        }
}

/** Replays the additions of the delivered [releases] of a project (machine-learning R11, R27), each time with what was known that day, beside the shares of the past. */
fun additionsTrial(releases: List<PastRelease>): Trial {
    var cases = 0
    // Whole releases, the first one whatever its length.
    val replayed = releases.sortedByDescending { it.end }.takeWhile { release -> (cases == 0 || cases + release.cases.size <= REPLAYED).also { if (it) cases += release.cases.size } }
    if (replayed.isEmpty()) return Trial(0, 0, 0, 0, null)
    fun loss(given: Additions, added: Int) = missed(1.0 + given.p50, 1.0 + added, 0.5) + missed(1.0 + given.p90, 1.0 + added, 0.9)
    var held = 0
    var inside = 0.0
    val pairs = replayed.map { release ->
        val given = release.cases.map { additions(releases, it.day, release.title, it.open) }
        val within = release.cases.zip(given) { case, range -> case.added in range }
        if (within[(within.size - 1) / 2]) held++
        inside += within.count { it }.toDouble() / within.size
        release.cases.zip(given) { case, range -> loss(range, case.added) }.average() to release.cases.map { loss(shares(releases, it.day, release.title, it.total), it.added) }.average()
    }
    return Trial(cases, replayed.size, held, round(100 * inside / replayed.size).toInt(), scores(pairs))
}

/** The fewest releases that judge the ranges once shown, and the last ones that do (machine-learning R13, R45). */
private const val FEWEST_SETTLED = 30
private const val LAST_SETTLED = 50

/** How what the pages showed stood once it was over (machine-learning R13): [held] for that many of the last [releases], or work items, [most] % at most when it is reliable. */
data class Settled(val held: Int, val releases: Int, val most: Int = MOST_HELD) {
    val reliable: Boolean get() = held * 100 in LEAST_HELD * releases..most * releases
}

/** What was shown on a [day] for a [release], or a work item, and whether it [held] once it was over (machine-learning R19). */
data class Shown(val release: String, val day: LocalDate, val held: Boolean)

/** What was [shown] was worth, the middle one of each release, the latest releases first; `null` under 30 releases (machine-learning R13). */
fun settled(shown: List<Shown>, most: Int = MOST_HELD): Settled? {
    val one = shown.groupBy { it.release }.values.map { days -> days.sortedBy { it.day }.let { it[(it.size - 1) / 2] } }.sortedByDescending { it.day }.take(LAST_SETTLED)
    return if (one.size < FEWEST_SETTLED) null else Settled(one.count { it.held }, one.size, most)
}
