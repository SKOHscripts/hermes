package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.learning.ReleaseEnd
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** From this many points of chance, then from this many working days of a cautious date, what a suggestion changes comes before the number of its work items (insights R5). */
private const val POINTS = 5
private const val WORKING_DAYS = 2

/**
 * What a suggestion changes to the release [title] of its [tracker] (insights § What a suggestion changes to a release): without [out], work items among those
 * that are [left] in it, its end goes from [before] to [after], `null` once nothing remains. It holds as long as the release has these work items and this [due] date.
 */
data class Effect(
    val tracker: String?, val title: String, val due: LocalDate?, val left: Set<ItemRef>, val out: List<InsightItem>, val before: ReleaseEnd, val after: ReleaseEnd?,
    private val today: LocalDate, private val holidays: Set<LocalDate> = emptySet(),
) {
    /** Its cautious date and its chance then: today and 100 % once nothing remains. */
    val date: LocalDate? get() = if (after == null) today else after.cautious
    val chance: Int? get() = if (after == null) 100 else after.chance

    val points: Int get() = chance?.let { then -> before.chance?.let { then - it } } ?: 0
    val days: Int get() = between { from, to -> from.daysUntil(to) }
    val workingDays: Int get() = between { from, to -> Workdays.businessDaysBetween(from, to, holidays) }

    /** Whether it is enough to weigh, and to be said. */
    val counts: Boolean get() = points >= POINTS || workingDays >= WORKING_DAYS

    /** By how much the cautious date comes earlier, 0 when one of the two is beyond the horizon. */
    private fun between(count: (LocalDate, LocalDate) -> Int): Int = date?.let { then -> before.cautious?.let { count(then, it) } } ?: 0
}

/** The heaviest first (insights R5): by the points of a chance, then by the working days of a cautious date, when they are enough. */
val BY_EFFECT: Comparator<Effect?> = compareByDescending<Effect?> { it?.points?.takeIf { points -> points >= POINTS } ?: 0 }.thenByDescending { it?.workingDays?.takeIf { days -> days >= WORKING_DAYS } ?: 0 }

/** The points that the suggestion adds to the chance of a release to hold its due date, by the same trials with it and without it (insights R5): that of its cautious date is [LIKELY]. */
private val Insight.points: Int get() = release?.let { maxOf(it.then, if (it.date == null) 0 else LIKELY) - it.chance } ?: effect?.points ?: 0

/**
 * The [insights], the heaviest first (insights R5): those that change the chance of a release, those that bring its cautious date forward, then the others by the
 * open work items that they concern; at equal weight, by kind, then as they come. Of the subjects that rise, and of those that take longer, the heaviest alone has its place there, the next ones after all.
 */
fun byWeight(insights: List<Insight>): List<Insight> {
    val said = mutableSetOf<Fact>()
    return insights.sortedWith(compareByDescending<Insight> { one -> one.points.takeIf { it >= POINTS } ?: 0 }.thenBy(BY_EFFECT) { it.effect }.thenByDescending { it.concerned }.thenBy { it.fact })
        .partition { it.trend?.subject == null || said.add(it.fact) }.let { (first, next) -> first + next }
}
