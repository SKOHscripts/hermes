package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Far from the end of a year: K10 says nothing there. */
private val DAY = LocalDate(2026, 6, 30)

class PaceTest {
    private var number = 0L

    private fun ago(days: Int) = DAY.minus(days, DateTimeUnit.DAY)

    /** A work item done so many days [before] the check, opened the week before, unless it is still open. */
    private fun work(before: Int, done: Boolean = true, notDelivered: Boolean = false, tracker: String? = null, inProgress: Boolean = false): InsightItem {
        val one = ++number
        val item = WorkItem(
            one, "Work $one", if (done) WorkItemState.CLOSED else WorkItemState.OPEN, "https://tracker.example/$one",
            createdAt = "${ago(before + 7)}T08:00:00Z", closedAt = if (done) "${ago(before)}T12:00:00Z" else null, notDelivered = notDelivered,
        )
        return InsightItem(ItemRef(tracker, one), item, inProgress = inProgress)
    }

    /** So many work items done [each] week, from the week [from] to the week [to] before the check. */
    private fun weeks(each: Int, from: Int, to: Int = 0, tracker: String? = null) = (to until from).flatMap { week -> List(each) { work(7 * week + 1 + it % 5, tracker = tracker) } }

    private fun drop(items: List<InsightItem>, day: LocalDate = DAY) = Pace(items).drop(day)?.trend as Drop?

    private fun cases(items: List<InsightItem>) = Pace(items).replays(DAY).partition { it.sign }.toList().map { some -> some.count { it.came } to some.size }

    /** insights R18: K10 says how many work items were done in 3 weeks, for the middle of what 3 weeks drawn among the 26 before give, once fewer than 5 draws of 100 give so little; not at that number, nor for what was closed without being done. */
    @Test
    fun saysThatThePaceDrops() {
        // One week in two brings 2 work items, the other 6: 3 weeks give 6, 10, 14 or 18, the first one 1 time in 8.
        val before = (3 until 40).flatMap { week -> List(if (week % 2 == 0) 2 else 6) { work(7 * week + 1 + it % 5) } }
        val one = Pace(before + weeks(1, 3) + List(2) { work(2) } + work(9, done = false, inProgress = true)).drop(DAY)!!
        assertEquals(Fact.DROPS, one.fact)
        assertEquals(Drop(null, DAY, done = 5, usual = 10, lastYear = false, inProgress = 1, daysOff = 0), one.trend)
        assertEquals(5 to emptyList(), one.figure to one.others)
        assertEquals(null, drop(before + weeks(2, 3)))
        assertEquals(5, drop(before + weeks(1, 3) + List(2) { work(2) } + List(4) { work(3, notDelivered = true) })!!.done)
        assertEquals(0, drop(before)!!.done)
    }

    /** insights R18: K10 needs 60 work items and 29 weeks of past, with work done in 4 of the 26 before at least; where 3 weeks may usually bring nothing, nothing is a drop. */
    @Test
    fun saysNothingWithoutAUsualPace() {
        fun known(items: List<InsightItem>) = Pace(items).isKnown(DAY)
        assertTrue(known(weeks(4, 40, 3)) && drop(weeks(4, 40, 3)) != null)
        assertFalse(known(weeks(4, 40, 3).take(59)))
        assertFalse(known(weeks(4, 27, 3)))
        assertFalse(known(weeks(20, 6, 3) + weeks(1, 60, 40)))
        // One week in three brings some: 3 weeks bring nothing 30 times in 100.
        val rare = (3 until 60).filter { it % 3 == 0 }.flatMap { week -> List(4) { work(7 * week + 1) } }
        assertTrue(known(rare))
        assertEquals(null, drop(rare))
        assertEquals(listOf(0 to 0, 0 to 0), cases(rare))
    }

    /** insights R18: K10 says nothing from 22 November to 23 January, whose weeks read or to come hold one from 20 December to 3 January. */
    @Test
    fun saysNothingAtTheEndOfAYear() {
        val days = listOf(LocalDate(2026, 11, 21), LocalDate(2026, 11, 22), LocalDate(2026, 12, 31), LocalDate(2027, 1, 1), LocalDate(2027, 1, 23), LocalDate(2027, 1, 24))
        assertEquals(listOf(false, true, true, true, true, false), days.map(::isEndOfYear))
        // One work item every two days until the end of October, and almost none since.
        val stopped = Pace(weeks(4, 60) + (2..124 step 2).map { work(-it) })
        assertTrue(stopped.drop(LocalDate(2026, 11, 21)) != null)
        assertEquals(null, stopped.drop(LocalDate(2026, 11, 22)))
        assertTrue(stopped.isKnown(LocalDate(2026, 11, 22)))
    }

    /** insights R18: K10 says that the pace dropped at the same time last year too, when what HERMES knows of that time says so. */
    @Test
    fun saysThatItDroppedLastYearToo() {
        assertEquals(true, drop(weeks(4, 52, 3) + weeks(4, 100, 55))!!.lastYear)
        assertEquals(false, drop(weeks(4, 100, 3))!!.lastYear)
        // Last year is there, and what is usual then is not.
        assertEquals(false, drop(weeks(4, 52, 3) + weeks(4, 70, 55))!!.lastYear)
    }

    /** insights R18: the days off of the profile change no figure: K10 counts those that would have been worked on. */
    @Test
    fun countsTheDaysOff() {
        val holidays = setOf(LocalDate(2026, 6, 13), LocalDate(2026, 6, 15), LocalDate(2026, 6, 9), LocalDate(2026, 7, 1))
        val items = weeks(4, 40, 3)
        assertEquals(drop(items)!!.copy(daysOff = 1), Pace(items).drop(DAY, holidays)!!.trend)
    }

    /** insights R7: K10 is replayed every 4 weeks, but at the end of a year, against the days when the pace could drop and did not; it came true when less than usual was done in the 4 weeks that followed, and not when as much was. */
    @Test
    fun replaysAPaceThatDrops() {
        // 28, 56, 84, 112 and 140 days ago, then the end of the year, then 252, 280, 308 days ago, and so on.
        val steady = cases(weeks(4, 100))
        assertEquals(0 to 0, steady.first())
        assertEquals(0, steady.last().first)
        // Nothing done for 8 weeks up to the check: 28 days ago the pace had dropped, and it still was.
        assertEquals(1 to 1, cases(weeks(4, 100, 8)).first())
        // Nothing for the 3 weeks before, then the usual 4 a week.
        assertEquals(0 to 1, cases(weeks(4, 100, 7) + weeks(4, 4)).first())
        val days = Pace(weeks(4, 100)).replays(DAY).size
        assertEquals((1..25).map { ago(28 * it) }.count { !isEndOfYear(it) && it >= ago(100 * 7 + 7 - 1).plus(203, DateTimeUnit.DAY) }, days)
    }
}
