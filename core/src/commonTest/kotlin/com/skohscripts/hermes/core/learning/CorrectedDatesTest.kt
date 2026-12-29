package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.releaseReadiness
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class CorrectedDatesTest {
    private val project = BaseProject("https://tracker.example/api/v4", "group/app")
    private val today = LocalDate(2026, 3, 2)

    // Two work items every week: a forecast is certain.
    private val samples = List(26) { 2 }

    /** The release 0.9 on [today], with [open] work items and its [due] date, over the weekly [samples]. */
    private fun row(open: Int = 8, due: LocalDate? = null, samples: List<Int> = this.samples, start: LocalDate? = null): Readiness = releaseReadiness(
        (1..open).map { FlowItem(it.toLong(), release = "0.9") }, listOf(Milestone(1, "0.9", open = true, startDate = start?.toString(), dueDate = due?.toString())), emptyList(), emptyList(), today, 2.0, samples = samples,
    ).single()

    /** A release replayed on one day that took [miss] times its forecast of a hundred days. */
    private fun past(miss: Double, title: String = "$miss", project: BaseProject = this.project): PastRelease {
        val took = round(100 * miss).toInt()
        return PastRelease(project, title, LocalDate(2025, 1, 1).plus(took, DateTimeUnit.DAY), listOf(PastCase(LocalDate(2025, 1, 1), 100, 150, 80, took)))
    }

    private val five = listOf(1.0, 1.5, 2.0, 3.0, 4.0).map { past(it) }

    /**
     * machine-learning R64: eight work items at two a week take 28 days. Half of the five past releases took at most twice
     * their forecast, 85 % of them at most four times: 56 and 112 days. A date that falls on a day off moves to the next
     * working day, and the count starts with the milestone when it starts later.
     */
    @Test
    fun multipliesByThePastMisses() {
        fun dates(row: Readiness, past: List<PastRelease> = five, holidays: Set<LocalDate> = emptySet()) = correctedDates(row, samples, correction(past, project, today), holidays)?.let { it.p50.toString() to it.p85.toString() }
        assertEquals("2026-04-27" to "2026-06-22", dates(row()))
        assertEquals("2026-04-28" to "2026-06-22", dates(row(), holidays = setOf(LocalDate(2026, 4, 27))))
        assertEquals("2026-05-04" to "2026-06-29", dates(row(start = LocalDate(2026, 3, 9))))
        // A release that ended after the day is not known yet.
        assertEquals("2026-04-27" to "2026-06-22", dates(row(), five + past(9.0)))
        // The release to correct never counts for itself, though 90 % of its work items may be done.
        assertEquals(listOf(6, 5), listOf(null, "0.9").map { correction(five + past(0.5, "0.9"), project, today, it).own })
        // Beyond the 520 weeks of the forecasts, there is no date.
        fun far(miss: Double) = correctedDates(row(), samples, correction((1..5).map { past(miss, "$it").copy(end = LocalDate(2026, 1, 1)) }, project, today))!!.p85
        assertEquals(listOf(true, false), listOf(130.0, 131.0).map { far(it) != null })
        // Without a current date there is no corrected one.
        assertNull(dates(row(open = 0)))
        assertNull(dates(row(samples = List(26) { 0 })))
    }

    /** machine-learning R64: under 5 releases of the project and 20 of the base, the factors that HERMES ships, 2.3 and 10, and no chance (R65). */
    @Test
    fun usesTheShippedFactorsWithoutHistory() {
        val row = row(due = LocalDate(2026, 12, 31))
        val shipped = correctedDates(row, samples, correction(five.take(4), project, today))!!
        assertEquals(listOf(true, 4, 0), listOf(shipped.correction.shipped, shipped.correction.own, shipped.correction.others))
        // 28 days times 2.3, then times 10.
        assertEquals(LocalDate(2026, 5, 5) to LocalDate(2026, 12, 7), shipped.p50 to shipped.p85)
        assertNull(shipped.chance)
        val other = BaseProject("https://other.example/api/v4", "group/app")
        val sixteen = (1..16).map { past(2.0, "1.$it", other) }
        assertTrue(correction(five.take(4) + sixteen.drop(1), project, today).shipped)
        val read = correctedDates(row, samples, correction(five.take(4) + sixteen, project, today))!!
        assertEquals(listOf(false, 4, 16, 1, 1), listOf(read.correction.shipped, read.correction.own, read.correction.others, read.correction.projects, read.correction.trackers))
    }

    /**
     * machine-learning R65: the chance is the share of the past misses that still end by the due date: 60 days are 2.1
     * times the 28 of the forecast, and three misses of five are under it. None is once the date has passed, and it is 85
     * or more exactly when the corrected cautious date is in time.
     */
    @Test
    fun givesTheCorrectedChance() {
        fun chance(due: LocalDate?, past: List<PastRelease> = five) = correctedDates(row(due = due), samples, correction(past, project, today))!!.chance
        assertEquals(60, chance(today.plus(60, DateTimeUnit.DAY)))
        assertEquals(0, chance(LocalDate(2026, 2, 1)))
        assertEquals(100, chance(LocalDate(2027, 2, 1)))
        assertNull(chance(null))
        val random = Random(1)
        repeat(20) {
            val own = (1..5 + random.nextInt(20)).map { past(0.3 + 4 * random.nextDouble(), "own $it") }
            val others = (1..random.nextInt(60)).map { past(0.3 + 8 * random.nextDouble(), "other $it", BaseProject("https://other.example/api/v4", "group/app")) }
            val correction = correction(own + others, project, today)
            val dates = correctedDates(row(), samples, correction)!!
            // The day of each corrected date, the one before, where the rule may break, and a few others.
            val days = listOf(dates.p50!!, dates.p85!!).flatMap { listOf(it.plus(-1, DateTimeUnit.DAY), it) } + List(4) { today.plus(random.nextInt(301), DateTimeUnit.DAY) }
            var before = 0
            for (due in days.sorted()) {
                val corrected = correctedDates(row(due = due), samples, correction)!!
                assertEquals(corrected.p85!! <= due, corrected.chance!! >= 85)
                assertEquals(corrected.p50!! <= due, corrected.chance!! >= 50)
                assertTrue(corrected.chance!! >= before)
                before = corrected.chance!!
            }
        }
    }

    /**
     * machine-learning R64: on histories drawn from one law, whatever its spread, the corrected cautious date holds for
     * 85 % of the releases that follow. Forty histories of 100 past releases, each followed by 100 more: the rank read is
     * the 85th of 100, whose expected share is 85/101; the standard error of the share of a history, 3.6 points, gives 0.6
     * for the forty, and that of the 4,000 releases 0.6 more: 3 points are more than three times both.
     */
    @Test
    fun holdsTheShareItSays() {
        val random = Random(20)
        fun gaussian() = sqrt(-2 * ln(1 - random.nextDouble())) * cos(2 * PI * random.nextDouble())
        val row = row(open = 100)
        var held = 0
        repeat(40) { history ->
            fun miss() = exp(0.5 + (0.3 + 0.02 * history) * gaussian())
            val corrected = correctedDates(row, samples, correction((1..100).map { past(miss(), "$it") }.map { it.copy(end = LocalDate(2026, 1, 1)) }, project, today))!!
            repeat(100) { if (today.plus(round(corrected.median * miss()).toInt(), DateTimeUnit.DAY) <= corrected.p85!!) held++ }
        }
        assertTrue(abs(held / 4000.0 - 0.85) < 0.03, "$held of 4000")
    }

    /**
     * machine-learning R45, R66: a past release is judged once, on the forecast of the middle of its life, with what was
     * known on that day: how many ended by the date, and by how much it missed the time they took, at the median and at the
     * 85th percentile. The releases of another project do not count.
     */
    @Test
    fun judgesEachReleaseOnce() {
        val cases = listOf(PastCase(LocalDate(2025, 1, 1), 10, 10, 10, 80), PastCase(LocalDate(2025, 1, 15), 50, 70, 40, 66), PastCase(LocalDate(2025, 1, 29), 52, 60, 52, 52))
        val long = PastRelease(project, "long", LocalDate(2025, 3, 22), cases)
        val past = Past(listOf(past(0.5), past(2.0), long, past(9.0, project = BaseProject(project.tracker, "group/other"))))
        // Forecast 100, 100 and 50 days; took 50, 200 and 66.
        assertEquals(Worth(1, 3, 50, 100), past.worth(project) { it.case.p50 })
        assertEquals(Worth(2, 3, 25, 200), past.worth(project) { it.case.p85 })
        assertNull(past.worth(BaseProject(project.tracker, "group/new")) { it.case.p50 })
        // The factors of that day: those that HERMES ships, as fewer than 5 releases had ended.
        // 230, 230 and 115 days for 50, 200 and 66.
        assertEquals(Worth(3, 3, 74, 360), past.worth(project) { it.correctedP50 })
    }

    /**
     * machine-learning R65: what a chance is worth is read on the past releases of the base, whatever their project: their
     * chance to end in as many days, by what had ended before them, and whether they did. Five first ones took 100 to 400
     * days for a forecast of 100; the four that follow had, with them, 60 chances in 100 to end within 210 days.
     */
    @Test
    fun saysWhatChancesWereWorth() {
        val first = five.map { it.copy(end = LocalDate(2024, 12, 1), cases = it.cases.map { case -> case.copy(day = LocalDate(2024, 1, 1)) }) }
        val then = listOf(1.0, 2.0, 3.0, 4.0).map { past(it, "then $it") }
        val past = Past(first + then)
        assertEquals(ChanceWorth(2, 4, 1), past.worth(60, 210))
        // Another third: nobody had such a chance. The first ones had no past to give them one.
        assertEquals(ChanceWorth(0, 0, 2), past.worth(90, 210))
        assertEquals(ChanceWorth(4, 4, 2), past.worth(90, 400))
        fun worth(row: Readiness) = chanceWorth(row, correctedDates(row, samples, correction(past.releases, project, today)), past)
        // In 60 days, five misses of nine end in time, and none of these four was given as much.
        assertEquals(ChanceWorth(0, 0, 1), worth(row(due = today.plus(60, DateTimeUnit.DAY))))
        assertNull(worth(row(due = today)))
        assertNull(worth(row(due = null)))
    }
}
