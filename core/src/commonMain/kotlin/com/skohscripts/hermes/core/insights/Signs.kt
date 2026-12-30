package com.skohscripts.hermes.core.insights

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** The work items from which the signs that predict are read in a project (insights § Errors and edge cases). */
const val SIGN_ITEMS = 60

/** Under this chance, in %, a release holds too much; what HERMES suggests brings it to the other (insights K4). */
const val UNLIKELY = 50
const val LIKELY = 85

/** The days late of a release whose cautious date is beyond the 10 years of the forecasts (insights R11). */
private const val FAR_DAYS = 3_650

/**
 * A release that holds too much (insights K4): its [title] in its [tracker], its [due] date and its corrected [chance] to hold it, the
 * numbers of the work items that are [left] in it, and its corrected cautious [date], `null` beyond the horizon. Without [spare] of these
 * its chance is [then], and [next] is the release that they would go to, `null` without one.
 */
data class LateRelease(
    val tracker: String?, val title: String, val due: LocalDate, val chance: Int, val left: Set<Long>, val date: LocalDate?, val next: String? = null,
    val spare: Int = 0, val then: Int = chance,
) {
    /** By how many days its cautious date misses its due date. */
    val late: Int get() = date?.let(due::daysUntil) ?: FAR_DAYS
}

/**
 * K4 (insights § The kinds): the release that is [late] and the work items to move out of it, the fewest from the end of [left] that bring
 * its chance to [LIKELY]. [left] is what remains in it, in the order of "To do": what another one of them waits for stays, and so does half
 * of them at least. [chance] gives the chance of the release without those numbers. When all that may move are not enough, the insight has none.
 */
fun holdsTooMuch(late: LateRelease, left: List<InsightItem>, chance: (Set<Long>) -> Int?): Insight {
    val holding = left.flatMap { it.blockers }.toSet()
    val movable = left.asReversed().filter { it.ref !in holding }.take(left.size / 2)
    fun without(count: Int) = if (count == 0) late.chance else chance(movable.take(count).map { it.ref.number }.toSet()) ?: 0
    val most = without(movable.size)
    if (most < LIKELY) return Insight(Fact.TOO_MUCH, emptyList(), release = late.copy(spare = movable.size, then = most))
    // Less work never ends later (machine-learning R49), so that half of the counts left are ruled out at each step.
    var (tooFew, enough) = 0 to movable.size
    while (enough - tooFew > 1) {
        val middle = (tooFew + enough) / 2
        if (without(middle) < LIKELY) tooFew = middle else enough = middle
    }
    return Insight(Fact.TOO_MUCH, emptyList(), movable.take(enough).asReversed(), release = late.copy(spare = enough, then = without(enough)))
}

/**
 * What K4 was worth on public projects, for the [chance] of the release (insights § The kinds): of 100 releases, 69 were late under
 * 33 %, 52 from there to [UNLIKELY], and 34 without the sign. Measured with the corrected dates: another formula is another measure.
 */
fun publicLate(chance: Int): Reliability = Reliability(Right(if (chance < 33) 69 else 52, 100), Right(34, 100))
