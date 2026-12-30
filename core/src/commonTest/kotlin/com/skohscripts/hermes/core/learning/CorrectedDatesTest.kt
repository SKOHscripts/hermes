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

    // Eight open work items, one finished in the last 4 weeks, on the first day: such a release usually takes 28.4 days.
    private val standing = Standing(8, 0, 1)

    private fun corrected(row: Readiness, past: List<PastRelease>, holidays: Set<LocalDate> = emptySet()) = correctedDates(row, standing, correction(past, project, today), holidays)

    /** A release replayed on one day, when it was [standing] so, that took [miss] times the usual days: 28, 43, 57, 85 and 114 days for the [five] ones. */
    private fun past(miss: Double, title: String = "$miss", project: BaseProject = this.project): PastRelease {
        val took = round(standing.counts * miss).toInt()
        return PastRelease(project, title, LocalDate(2025, 1, 1).plus(took, DateTimeUnit.DAY), listOf(PastCase(LocalDate(2025, 1, 1), 28, 42, 22, took, standing)))
    }

    private val five = listOf(1.0, 1.5, 2.0, 3.0, 4.0).map { past(it) }

    /**
     * machine-learning R64: such a release usually takes 28 days. Of the five past releases, and the public ones that
     * weigh as much, half took at most one and a half times these, 85 % at most four times: 43 and 114 days. A date that falls on a day off moves to the next
     * working day, and the count starts with the milestone when it starts later.
     */
    @Test
    fun multipliesByThePastMisses() {
        fun dates(row: Readiness, past: List<PastRelease> = five, holidays: Set<LocalDate> = emptySet()) = corrected(row, past, holidays)?.let { it.p50.toString() to it.p85.toString() }
        assertEquals("2026-04-14" to "2026-06-24", dates(row()))
        assertEquals("2026-04-15" to "2026-06-24", dates(row(), holidays = setOf(LocalDate(2026, 4, 14))))
        assertEquals("2026-04-21" to "2026-07-01", dates(row(start = LocalDate(2026, 3, 9))))
        // A release that ended after the day is not known yet.
        assertEquals("2026-04-14" to "2026-06-24", dates(row(), five + past(9.0).copy(end = LocalDate(2026, 5, 1))))
        // The release to correct never counts for itself, though 90 % of its work items may be done.
        assertEquals(listOf(6, 5), listOf(null, "0.9").map { correction(five + past(0.5, "0.9"), project, today, it).own })
        // Beyond the 520 weeks of the forecasts, there is no date.
        fun far(miss: Double) = corrected(row(), (1..5).map { past(miss, "$it").copy(end = LocalDate(2026, 1, 1)) })!!.p85
        assertEquals(listOf(true, false), listOf(128.0, 128.2).map { far(it) != null })
        // Without a current date there is no corrected one.
        assertNull(dates(row(open = 0)))
        assertNull(dates(row(samples = List(26) { 0 })))
    }

    /** machine-learning R64: without a delivered release in the base, the public ones correct the dates alone, 28.4 days times 1.04 and 3.61, and give no chance (R65). */
    @Test
    fun usesThePublicReleasesWithoutHistory() {
        val row = row(due = LocalDate(2026, 12, 31))
        val alone = corrected(row, emptyList())!!
        assertTrue(alone.correction.shipped)
        // 30 days, then 103, which fall on a Saturday.
        assertEquals(LocalDate(2026, 4, 1) to LocalDate(2026, 6, 15), alone.p50 to alone.p85)
        assertNull(alone.chance)
        // From the first release of the project, both count.
        val first = corrected(row, five.take(1))!!
        assertEquals(listOf(false, 1, 0, 5), listOf(first.correction.shipped, first.correction.own, first.correction.others, first.correction.shippedReleases))
        assertTrue(first.p50!! < alone.p50!! && first.chance != null)
        // The releases of another project correct the dates, and give no chance either.
        val other = corrected(row, (1..3).map { past(2.0, "1.$it", BaseProject(project.tracker, "group/other")) })!!
        assertEquals(listOf(false, 0, 3, 2), listOf(other.correction.shipped, other.correction.own, other.correction.others, other.correction.shippedReleases))
        assertNull(other.chance)
    }

    /**
     * machine-learning R64: what a release usually takes grows with its open work items and its age, and shrinks with what it finished in the last 4 weeks. Out of
     * what the public releases showed, the nearest number counts: 3 work items for 1 or 2, 1,494 days, 39 finished. Over 81 work items, it grows in proportion. A start
     * that nobody knows counts as today.
     */
    @Test
    fun countsWhatReleasesUsuallyTake() {
        fun days(open: Int, age: Int? = 0, finished: Int = 0) = round(Standing(open, age, finished).counts).toInt()
        assertEquals(listOf(28, 48), listOf(days(8, 0, 1), days(12, 90, 5)))
        assertEquals(listOf(29, 29, 31, 83, 166), listOf(1, 3, 4, 81, 162).map { days(it) })
        assertEquals(listOf(true, true, true), listOf(days(12, 90) > days(12, 30), days(12, 90, 9) < days(12, 90, 5), days(12, null) == days(12, 0)))
        assertEquals(days(12, 1494, 39), days(12, 5000, 400))
    }

    /**
     * machine-learning R49, R64: whatever the age of a release and what it finished, one work item more never brings a corrected date
     * closer nor raises the chance, so that one less never does the opposite: from 1 open work item to beyond the 81 that the public releases showed.
     */
    @Test
    fun moreWorkNeverEndsEarlier() {
        val row = row(due = today.plus(90, DateTimeUnit.DAY))
        for (past in listOf(emptyList(), five)) for (age in listOf(null, 0, 1, 30, 400, 3000)) for (finished in listOf(0, 1, 5, 60)) {
            val dates = (1..200).map { correctedDates(row, Standing(it, age, finished), correction(past, project, today))!! }
            for ((less, more) in dates.zipWithNext()) assertTrue(less.p50!! <= more.p50!! && less.p85!! <= more.p85!! && (less.chance ?: 0) >= (more.chance ?: 0), "$less then $more")
            assertTrue(dates.first().p85!! < dates.last().p85!!)
        }
    }

    /**
     * machine-learning R64: on a day, a release stands with the work items it holds: those left, near-final ones being done, and those done since less than 28 days. It is as old
     * as its start date says, else as the first entry among them; never younger than 0 day, and of no known age without either, as before the history of its tracker is read.
     */
    @Test
    fun saysWhereAReleaseStands() {
        fun done(id: Long, on: String) = FlowItem(id, open = false, closedAt = on, releaseSince = "2026-01-20")
        val items = listOf(FlowItem(1, releaseSince = "2026-01-15"), FlowItem(2), FlowItem(3, workflowState = "review", stateSince = "2026-02-20"), done(4, "2026-03-01"), done(5, "2026-02-03"), done(6, "2026-02-02"))
        fun on(start: String? = null, held: List<FlowItem> = items) = standing(held, listOf("review"), start?.let { LocalDate.parse(it).toEpochDays() }, today)
        assertEquals(Standing(2, 46, 3), on())
        assertEquals(listOf(Standing(2, 60, 3), Standing(2, 0, 3)), listOf(on("2026-01-01"), on("2026-04-01")))
        assertEquals(Standing(2, null, 3), on(held = items.withEntryDays(false)))
        assertEquals(items, items.withEntryDays(true))
    }

    /**
     * machine-learning R65: the chance is the share of the past misses that still end by the due date: 60 days are 2.1
     * times the usual 28, and three misses of five are under it, with fourteen public ones of twenty. None is once the date has passed, and it is 85
     * or more exactly when the corrected cautious date is in time.
     */
    @Test
    fun givesTheCorrectedChance() {
        fun chance(due: LocalDate?, past: List<PastRelease> = five) = corrected(row(due = due), past)!!.chance
        assertEquals(65, chance(today.plus(60, DateTimeUnit.DAY)))
        assertEquals(0, chance(LocalDate(2026, 2, 1)))
        assertEquals(97, chance(LocalDate(2027, 2, 1)))
        assertNull(chance(null))
        val random = Random(1)
        repeat(20) {
            val own = (1..5 + random.nextInt(20)).map { past(0.3 + 4 * random.nextDouble(), "own $it") }
            val others = (1..random.nextInt(60)).map { past(0.3 + 8 * random.nextDouble(), "other $it", BaseProject("https://other.example/api/v4", "group/app")) }
            val correction = correction(own + others, project, today)
            val dates = correctedDates(row(), standing, correction)!!
            // The day of each corrected date, the one before, where the rule may break, and a few others.
            val days = listOf(dates.p50!!, dates.p85!!).flatMap { listOf(it.plus(-1, DateTimeUnit.DAY), it) } + List(4) { today.plus(random.nextInt(301), DateTimeUnit.DAY) }
            var before = 0
            for (due in days.sorted()) {
                val corrected = correctedDates(row(due = due), standing, correction)!!
                assertEquals(corrected.p85!! <= due, corrected.chance!! >= 85)
                assertEquals(corrected.p50!! <= due, corrected.chance!! >= 50)
                assertTrue(corrected.chance!! >= before)
                before = corrected.chance!!
            }
        }
    }

    /**
     * machine-learning R48: the share that ends in each week is what the chance by its Sunday adds to that by the Sunday
     * before, so that the bars add up to 100 and never contradict a chance. The last one holds what ends after the week of the
     * latest day asked. Over 26 weeks, a bar holds several.
     */
    @Test
    fun givesTheShareByWeek() {
        val dates = corrected(row(), five)!!
        val weeks = dates.byWeek(dates.p85!!)
        // From the week of Monday 2 March to that of 22 June, then what ends later.
        assertEquals(List(17) { today.plus(it, DateTimeUnit.WEEK) }, weeks.dropLast(1).map { it.from })
        assertEquals(WeekShare(LocalDate(2026, 6, 29), null, 100 - weeks[16].by, 100), weeks.last())
        assertEquals(100, weeks.sumOf { it.share })
        for (week in weeks.dropLast(1)) assertEquals(listOf(1, dates.chanceBy(week.from.plus(6, DateTimeUnit.DAY))), listOf(week.weeks, week.by))
        // Ten in all, the public misses a quarter each: one of them by 8 March, three more by the 15th, three by the 22nd, one by the 29th, then two
        // and the first of the five, on Monday 30 March: 2.5, 10, 17.5, 20 and 35 %, rounded down.
        assertEquals(listOf(2, 8, 7, 3, 15), weeks.take(5).map { it.share })
        val long = dates.byWeek(today.plus(400, DateTimeUnit.DAY))
        assertEquals(listOf(100, 20), listOf(long.sumOf { it.share }, long.size - 1))
        assertTrue(long.dropLast(1).all { it.weeks == 3 })
        // The first day that 10 % of the outcomes do not exceed.
        assertTrue(dates.chanceBy(dates.p10!!)!! >= 10 && dates.chanceBy(dates.p10!!.plus(-1, DateTimeUnit.DAY))!! < 10)
        // Without a delivered release of the project, no chance (R65), so no share.
        assertEquals(emptyList(), corrected(row(), emptyList())!!.byWeek(today))
    }

    /**
     * machine-learning R64: on histories drawn from one law, whatever its spread, the corrected cautious date holds for
     * 85 % of the releases that follow. Forty histories of 100 past releases, each followed by 100 more: the rank read is
     * about the 85th of 100, as the public ones weigh 5 beside them, whose expected share is 85/101; the standard error of the share of a history, 3.6 points, gives 0.6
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
            val corrected = corrected(row, (1..100).map { past(miss(), "$it") }.map { it.copy(end = LocalDate(2026, 1, 1)) })!!
            repeat(100) { if (today.plus(round(standing.counts * miss()).toInt(), DateTimeUnit.DAY) <= corrected.p85!!) held++ }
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
        val cases = listOf(PastCase(LocalDate(2025, 1, 1), 10, 10, 10, 80, Standing(12, 0, 0)), PastCase(LocalDate(2025, 1, 15), 50, 70, 40, 66, Standing(12, 14, 3)), PastCase(LocalDate(2025, 1, 29), 52, 60, 52, 52, Standing(12, 28, 9)))
        val long = PastRelease(project, "long", LocalDate(2025, 3, 22), cases)
        val past = Past(listOf(past(0.5), past(2.0), long, past(9.0, project = BaseProject(project.tracker, "group/other"))))
        // Forecast 28, 28 and 50 days; took 14, 57 and 66.
        assertEquals(Worth(1, 3, 51, 100), past.worth(project) { it.case.p50 })
        assertEquals(Worth(2, 3, 26, 200), past.worth(project) { it.case.p85 })
        assertNull(past.worth(BaseProject(project.tracker, "group/new")) { it.case.p50 })
        // The misses of that day: those of the public releases alone, as none of the project had ended.
        // 30, 30 and 42 days for 14, 57 and 66: twelve open work items, 14 days old, three finished.
        assertEquals(Worth(1, 3, 47, 114), past.worth(project) { it.correctedP50 })
    }

    /**
     * machine-learning R65: what a chance is worth is read on the past releases that the project learns from: their
     * chance to end in as many days, by what had ended before them, and whether they did. Five first ones took 28 to 114
     * days; the four that follow had, with them, 65 chances in 100 to end within 60 days.
     */
    @Test
    fun saysWhatChancesWereWorth() {
        val first = five.map { it.copy(end = LocalDate(2024, 12, 1), cases = it.cases.map { case -> case.copy(day = LocalDate(2024, 1, 1)) }) }
        val then = listOf(1.0, 2.0, 3.0, 4.0).map { past(it, "then $it") }
        val past = Past(first + then)
        assertEquals(ChanceWorth(2, 4, 1), past.worth(project, 55, 60))
        // Another third: nobody had such a chance. The first ones had no past to give them one.
        assertEquals(ChanceWorth(0, 0, 2), past.worth(project, 90, 60))
        assertEquals(ChanceWorth(4, 4, 2), past.worth(project, 90, 336))
        fun worth(row: Readiness) = chanceWorth(row, corrected(row, past.releases), past, project)
        // In 60 days, 60 chances in 100 now that nine have ended: the same third as these four.
        assertEquals(ChanceWorth(2, 4, 1), worth(row(due = today.plus(60, DateTimeUnit.DAY))))
        assertNull(worth(row(due = today)))
        assertNull(worth(row(due = null)))
    }

    /**
     * insights R8: the insights ask one question of each past release of the project, whatever is open today: the chance that it had to end
     * within the days that half of them took, 57 here, and whether it did. The first ones had no chance, and those of another project do not count.
     */
    @Test
    fun saysWhichChancesHeld() {
        val first = five.map { it.copy(end = LocalDate(2024, 12, 1), cases = it.cases.map { case -> case.copy(day = LocalDate(2024, 1, 1)) }) }
        val then = listOf(1.0, 2.0, 3.0, 4.0).map { past(it, "then $it") }
        val past = Past(first + then + past(9.0, project = BaseProject(project.tracker, "group/other")))
        assertEquals(listOf(65 to true, 65 to true, 65 to false, 65 to false), past.chancesHeld(project))
        assertEquals(emptyList(), past.chancesHeld(BaseProject(project.tracker, "group/new")))
    }
}
