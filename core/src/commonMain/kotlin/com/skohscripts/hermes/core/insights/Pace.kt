package com.skohscripts.hermes.core.insights

import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

private const val WEEK = 7
private const val PERCENT = 100

/** K10: the weeks that are read, those before them that say what is usual, how many of these have work done, and the weeks that the statement is about. */
private const val DROP_WEEKS = 3
private const val USUAL_WEEKS = 26
private const val BUSY_WEEKS = 4
private const val NEXT_WEEKS = 4
private const val DROP_DAYS = DROP_WEEKS * WEEK
internal const val NEXT_DAYS = NEXT_WEEKS * WEEK

/** How many draws of 100, at most, give less than what is a drop, and than what is usual. */
private const val RARELY = 5
private const val HALF = 50

/** The same day of the week, a year before. */
private const val YEAR_BEFORE = 52 * WEEK

/** The first and the last day, as month and day, whose weeks read or to come hold one from 20 December to 3 January. */
private const val QUIET_FROM = 1122
private const val QUIET_TO = 123

/** Whether K10 says nothing on that [day] (insights § The kinds): work stops at the end of a year, and no public project was read there. */
fun isEndOfYear(day: LocalDate): Boolean = (day.month.number * PERCENT + day.day).let { it >= QUIET_FROM || it <= QUIET_TO }

/**
 * K10: in a [tracker], the [done] work items of the 3 weeks up to a [day], for the [usual] number, and whether they dropped at the same time [lastYear] too.
 * So many are [inProgress], and so many working days of these weeks were [daysOff] in the profile, which [namesStates] or not: without workflow states, nothing says where the work waits.
 * In a tracker that is only followed, so many work items of the others are [waiting] for one of its own (insights R15).
 */
data class Drop(val tracker: String?, val day: LocalDate, val done: Int, val usual: Int, val lastYear: Boolean, val inProgress: Int, val daysOff: Int, val namesStates: Boolean = true, val waiting: Int? = null) : Trend {
    override val byTracker: Map<String?, Int?> get() = mapOf(tracker to done)

    /** How many fewer than usual. */
    override val weight: Int get() = usual - done
}

/** The work done day by day in one tracker, from its [items] (insights § The kinds, K10): each function reads a day with what was known on it. */
class Pace(private val items: List<InsightItem>) {
    private val all = lives(items)
    private val first = all.minOfOrNull { it.opened } ?: Long.MAX_VALUE
    private val known = Days(all.map { it.opened })
    private val done = Days(all.filter { it.delivered }.mapNotNull { it.closed })

    private fun doneBy(day: Long) = done.within(day - DROP_DAYS, day)

    /** The work done in each of the 26 weeks before the 3 last ones; `null` when they are too few, or too empty, to say what is usual. */
    private fun usual(day: Long): List<Int>? {
        val before = day - DROP_DAYS
        if (first > before - USUAL_WEEKS * WEEK || known.within(Long.MIN_VALUE, day) < SIGN_ITEMS) return null
        return List(USUAL_WEEKS) { week -> done.within(before - WEEK * (week + 1), before - WEEK * week) }.takeIf { weeks -> weeks.count { it > 0 } >= BUSY_WEEKS }
    }

    private fun drops(day: Long): Boolean = usual(day)?.let { doneBy(day) < it.drawn(DROP_WEEKS, RARELY) } == true

    /** Whether the past says what is usual on that [day]. */
    fun isKnown(day: LocalDate): Boolean = usual(day.toEpochDays()) != null

    /** K10 on [day], with the [holidays] of the profile, which [namesStates] or not, and what is [waiting] for this tracker when it is only followed; `null` when the pace does not drop. */
    fun drop(day: LocalDate, holidays: Set<LocalDate> = emptySet(), namesStates: Boolean = true, waiting: Int? = null): Insight? {
        val on = day.toEpochDays()
        if (isEndOfYear(day) || !drops(on)) return null
        val from = LocalDate.fromEpochDays(on - DROP_DAYS)
        val daysOff = Workdays.businessDaysBetween(from, day) - Workdays.businessDaysBetween(from, day, holidays)
        val trend = Drop(items.first().ref.tracker, day, doneBy(on), usual(on)!!.drawn(DROP_WEEKS, HALF), drops(on - YEAR_BEFORE), items.count { it.inProgress }, daysOff, namesStates, waiting)
        return Insight(Fact.DROPS, emptyList(), trend = trend)
    }

    /** The past cases up to [day] (insights R7), every 4 weeks: whether the pace dropped, where it could, and whether less than usual was done in the 4 weeks that followed. */
    fun replays(day: LocalDate): List<Replay> = generateSequence(day.toEpochDays() - NEXT_DAYS) { it - NEXT_DAYS }.takeWhile { it >= first }.filterNot { isEndOfYear(LocalDate.fromEpochDays(it)) }.mapNotNull { on ->
        val low = usual(on)?.drawn(DROP_WEEKS, RARELY)?.takeIf { it > 0 } ?: return@mapNotNull null
        Replay(doneBy(on) < low, after(on)!!.cameTrue)
    }.toList()

    /** What was done in the 4 weeks after a [day], beside the usual number of that day (insights R13). */
    internal fun after(day: Long): After? = usual(day)?.drawn(NEXT_WEEKS, HALF)?.let { usual -> done.within(day, day + NEXT_DAYS).let { After(it < usual, it, usual) } }
}

/** The smallest number that so many [weeks], each drawn among these, reach together or stay under in [percent] draws of 100 or more: every draw is counted, none is made at random. */
private fun List<Int>.drawn(weeks: Int, percent: Int): Int {
    // How many draws give each number.
    var ways = longArrayOf(1)
    repeat(weeks) {
        val next = LongArray(ways.size + max())
        for (week in this) for ((number, count) in ways.withIndex()) next[number + week] += count
        ways = next
    }
    val draws = ways.sum()
    var under = 0L
    return ways.indices.first { number ->
        under += ways[number]
        under * PERCENT >= percent * draws
    }
}
