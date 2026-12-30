package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.releaseReadiness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class ScenarioTest {
    private val project = BaseProject("https://tracker.example/api/v4", "group/app")
    private val today = LocalDate(2026, 3, 2)
    private val samples = listOf(3, 1, 0, 2, 4, 2, 2, 5, 1, 0, 3, 2, 1, 2, 6, 0, 1, 3, 2, 2, 4, 1, 0, 2, 3, 1)
    // One work item alone bears the due date of the release, a done one.
    private val items = (1L..30L).map { FlowItem(it, open = it > 5, closedAt = if (it > 5) null else "2026-02-20", release = "0.9", releaseDue = if (it == 1L) "2026-06-30" else null) } + FlowItem(99, release = "1.0")
    private val past = listOf(28, 42, 56, 84, 112).map { PastRelease(project, "0.$it", LocalDate(2025, 6, 1), listOf(PastCase(LocalDate(2025, 1, 1), 28, 42, 22, it, Standing(8, 0, 1)))) }
    private val standing = Standing(25, 60, 5)
    private val correction = correction(past, project, today)

    private fun readiness(items: List<FlowItem>, milestones: List<Milestone>) = releaseReadiness(items, milestones, emptyList(), emptyList(), today, 2.0, samples = samples)

    /** The dates of the release 0.9 as it is, and under the [change]: both with the kind that a page shows first when it is [corrected] or not. */
    private fun both(change: Change, corrected: Boolean = true, milestones: List<Milestone> = emptyList()): Pair<ReleaseEnd, ReleaseEnd?> {
        val row = readiness(items, milestones).first { it.release == "0.9" }
        fun dates(of: Readiness) = if (corrected) correctedDates(of, standing.copy(open = of.remaining), correction) else null
        val now = releaseEnd(row, dates(row))!!
        val then = scenario(row, items, change, ::readiness)
        return now to releaseEnd(then, dates(then), now.kind)
    }

    /** machine-learning R49: a scenario that changes nothing gives the same figures, whatever the dates it reads, and whether the due date is that of a milestone or of the work items. */
    @Test
    fun changesNothingWhenNothingChanges() {
        val dated = listOf(Milestone(1, "0.9", true, "2026-03-09", "2026-06-30"))
        for (milestones in listOf(emptyList(), dated)) for (corrected in listOf(true, false)) {
            // A work item of another release, one already done and one that does not exist change nothing either.
            for (change in listOf(Change(), Change(setOf(1, 99, 1234)), Change(due = LocalDate(2026, 6, 30)))) {
                val (now, then) = both(change, corrected, milestones)
                assertEquals(now, then)
                assertEquals(if (corrected) EndKind.CORRECTED else EndKind.FORECAST, now.kind)
            }
        }
    }

    /** machine-learning R49: the fewer the work items, the earlier each date or the same day, and the higher the chance or the same; with none left there is no date. */
    @Test
    fun removingWorkNeverEndsLater() {
        for (corrected in listOf(true, false)) {
            var before = both(Change(), corrected).first
            for (count in 1..24) {
                val then = both(Change((6L until 6L + count).toSet()), corrected).second!!
                assertTrue(then.median!! <= before.median!! && then.cautious!! <= before.cautious!! && then.chance!! >= before.chance!!, "$count: $before then $then")
                before = then
            }
            assertNull(both(Change((6L..30L).toSet()), corrected).second)
        }
        // Half of the work: corrected dates that come earlier, though not in half the time.
        val (now, half) = both(Change((6L..17L).toSet()))
        assertTrue(half!!.median!! < now.median!! && half.chance!! > now.chance!!)
    }

    /** machine-learning R49: another due date moves the chance and no date; a release without one gets a chance. */
    @Test
    fun anotherDueDateMovesTheChanceAlone() {
        for (corrected in listOf(true, false)) {
            val (now, then) = both(Change(due = LocalDate(2026, 9, 30)), corrected)
            assertEquals(now.median to now.cautious, then!!.median to then.cautious)
            assertTrue(then.chance!! > now.chance!!)
        }
        val row = readiness(items.map { it.copy(releaseDue = null) }, emptyList()).first { it.release == "0.9" }
        assertNull(row.onTimeChance)
        assertTrue(scenario(row, items.map { it.copy(releaseDue = null) }, Change(due = LocalDate(2026, 9, 30)), ::readiness).onTimeChance!! > 0)
    }

    /**
     * forecast R13: with corrected dates, a release is at risk when their median is after its due date, or beyond the horizon, which is a chance under 50 %, whatever
     * the pace says; the rules that no date decides stay, as does the risk of a release without due date or without corrected dates.
     */
    @Test
    fun ratesTheRiskByTheCorrectedMedian() {
        fun row(due: LocalDate?, throughput: Double = 2.0) =
            releaseReadiness(items.filter { it.release == "0.9" }.map { it.copy(releaseDue = due?.toString()) }, emptyList(), emptyList(), emptyList(), today, throughput, samples = samples).single()
        fun dates(row: Readiness) = correctedDates(row, standing, correction)!!
        val median = dates(row(null)).p50!!
        for (days in -30..30) {
            val row = row(median.plus(days, DateTimeUnit.DAY))
            val risk = riskOf(row, dates(row))
            assertEquals(if (days < 0) Risk.AT_RISK else Risk.OK, risk, "$days days")
            assertEquals(dates(row).chance!! < 50, risk == Risk.AT_RISK, "$days days")
        }
        val slow = row(median, throughput = 0.5)
        assertEquals(Risk.AT_RISK to Risk.OK, slow.risk to riskOf(slow, dates(slow)))
        assertEquals(Risk.AT_RISK, row(median).let { riskOf(it, dates(it).copy(p50 = null)) })
        // Under 7 days, past, without a due date, without corrected dates: the risk that the readiness gave.
        for ((due, risk) in listOf(LocalDate(2026, 3, 8) to Risk.AT_RISK, LocalDate(2026, 3, 1) to Risk.OVERDUE, null to Risk.OK)) {
            assertEquals(risk, row(due).let { riskOf(it, dates(it).copy(p50 = today)) })
        }
        assertEquals(Risk.AT_RISK, riskOf(slow, null))
    }

    /** machine-learning R49: the end that a release is read by is the corrected one, else that of the trials, else that of the throughput alone; never one kind for its dates and another for its chance. */
    @Test
    fun readsTheBestEndThatThePageShows() {
        val row = readiness(items, emptyList()).first { it.release == "0.9" }
        val corrected = correctedDates(row, standing, correction)
        assertEquals(ReleaseEnd(EndKind.CORRECTED, corrected!!.p50, corrected.p85, corrected.chance), releaseEnd(row, corrected))
        assertEquals(ReleaseEnd(EndKind.FORECAST, row.forecastP50, row.forecastP85, row.onTimeChance), releaseEnd(row, null))
        // A young project: its corrected dates have no chance, and that of the trials does not stand beside them.
        assertNull(releaseEnd(row, correctedDates(row, standing, correction(emptyList(), project, today)))!!.chance)
        val idle = releaseReadiness(items, emptyList(), emptyList(), emptyList(), today, 0.5, samples = List(26) { 0 }).first { it.release == "0.9" }
        assertEquals(ReleaseEnd(EndKind.PROJECTED, idle.projectedEnd, null, null), releaseEnd(idle, null))
        assertNull(releaseEnd(releaseReadiness(items, emptyList(), emptyList(), emptyList(), today, 0.0).first { it.release == "0.9" }, null))
    }
}
