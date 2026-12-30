package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.product.ItemRef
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
 * What a release of the product is made of (product R29), beside its [id]: its [parts], the releases of its trackers, by the name of the tracker and the
 * title, the one [dated] as it is, `null` when its due date was given by hand, and the [moves] that its due date asks for.
 */
data class ProductParts(val id: Long, val parts: Set<Pair<String?, String>>, val dated: Pair<String?, String>?, val moves: List<DateMove> = emptyList())

/** The milestone [title] of a [tracker], [due] on a day, that moves [to] another one with the release of the product (insights § The kinds); its [number] is 0 when its tracker does not list it. */
data class DateMove(val tracker: String, val title: String, val number: Long, val due: LocalDate, val to: LocalDate)

/**
 * A release that holds too much (insights K4): its [title] in its [tracker], or that of the [product], its [due] date and its corrected [chance] to hold it,
 * the work items that are [left] in it, and its corrected cautious [date], `null` beyond the horizon. Without [spare] of these
 * its chance is [then], and [next] holds the release that they would go to in each tracker that has one. Those [waiting] for another tracker beyond its [date] are not in the chance.
 */
data class LateRelease(
    val tracker: String?, val title: String, val due: LocalDate, val chance: Int, val left: Set<ItemRef>, val date: LocalDate?, val next: Map<String?, String> = emptyMap(),
    val spare: Int = 0, val then: Int = chance, val product: ProductParts? = null, val waiting: List<InsightItem> = emptyList(),
) {
    /** By how many days its cautious date misses its due date. */
    val late: Int get() = date?.let(due::daysUntil) ?: FAR_DAYS

    /** The releases of the trackers that it is about: itself, or what a release of the product is made of. */
    val parts: Set<Pair<String?, String>> get() = product?.parts ?: setOf(tracker to title)

    /** The release of a tracker that holds its due date, `null` for one given by hand. */
    val dated: Pair<String?, String>? get() = if (product == null) tracker to title else product.dated

    val trackers: Set<String?> get() = if (product == null) setOf(tracker) else left.map { it.tracker }.toSet() + parts.map { it.first }
}

/**
 * K4 (insights § The kinds): the release that is [late] and the work items to move out of it, the fewest from the end of [left] that bring
 * its chance to [LIKELY]. [left] is what remains in it, in the order of "To do": what another one of them waits for stays, and so do half
 * of them at least and those that are not [free]. [chance] gives the chance of the release without some of them. When all that may move are not enough, the insight has none.
 */
fun holdsTooMuch(late: LateRelease, left: List<InsightItem>, free: (InsightItem) -> Boolean = { true }, chance: (Set<ItemRef>) -> Int?): Insight {
    val holding = left.flatMap { it.blockers }.toSet()
    val movable = left.asReversed().filter { it.ref !in holding && free(it) }.take(left.size / 2)
    fun without(items: List<InsightItem>) = if (items.isEmpty()) late.chance else chance(items.map { it.ref }.toSet()) ?: 0
    fun without(count: Int) = without(movable.take(count))
    val most = without(movable.size)
    if (most < LIKELY) return Insight(Fact.TOO_MUCH, emptyList(), release = late.copy(spare = movable.size, then = most))
    // Less work never ends later (machine-learning R49), so that half of the counts left are ruled out at each step.
    var (tooFew, enough) = 0 to movable.size
    while (enough - tooFew > 1) {
        val middle = (tooFew + enough) / 2
        if (without(middle) < LIKELY) tooFew = middle else enough = middle
    }
    var moved = movable.take(enough)
    // A release of several trackers ends with the last of them: the work of the others may well stay.
    for (tracker in moved.map { it.ref.tracker }.distinct()) moved.filter { it.ref.tracker != tracker }.let { fewer -> if (fewer.isNotEmpty() && without(fewer) >= LIKELY) moved = fewer }
    return Insight(Fact.TOO_MUCH, emptyList(), moved.asReversed(), release = late.copy(spare = moved.size, then = without(moved)))
}

/**
 * What K4 was worth on public projects, for the [chance] of the release (insights § The kinds): of 100 releases, 69 were late under
 * 33 %, 52 from there to [UNLIKELY], and 34 without the sign. Measured with the corrected dates: another formula is another measure.
 */
fun publicLate(chance: Int): Reliability = Reliability(Right(if (chance < 33) 69 else 52, 100), Right(34, 100))
