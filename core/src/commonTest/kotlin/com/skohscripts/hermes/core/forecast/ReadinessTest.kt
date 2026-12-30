package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.StateDuration
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadinessTest {
    private val states = listOf("analysis", "ready", "in-progress", "review", "integration", "delivered")
    private val nearFinal = listOf("integration", "delivered")
    private val today = LocalDate(2026, 3, 18) // a Wednesday

    /** One closed item and four open ones of v1.4.0: one near-final, so 2 done and 3 remaining. */
    private val items = listOf(
        FlowItem(1, open = false, closedAt = "2026-03-02T10:00:00Z", release = "v1.4.0"),
        FlowItem(2, workflowState = "Integration", release = "v1.4.0"),
        FlowItem(3, workflowState = "in-progress", release = "v1.4.0"),
        FlowItem(4, workflowState = "analysis", release = "v1.4.0"),
        FlowItem(5, release = "v1.4.0"),
    )

    private fun release(due: String? = "2026-05-29", start: String? = null) = listOf(Milestone(14, "v1.4.0", true, start, due))

    private fun readiness(
        milestones: List<Milestone> = release(),
        items: List<FlowItem> = this.items,
        throughput: Double = 2.0,
        holidays: Set<LocalDate> = emptySet(),
        samples: List<Int>? = null,
        trials: Int = FORECAST_TRIALS,
        costs: Map<String, Double>? = null,
        scopeGrowth: Double = 0.0,
    ) = releaseReadiness(items, milestones, states, nearFinal, today, throughput, holidays, samples, trials, costs, scopeGrowth)

    /** forecast R29: a state costs the median of its recorded durations from three, else the median age of its open items, else the mean of the others, and the source says which. */
    @Test
    fun costsTheStates() {
        fun durations(vararg days: Pair<String, Int>) = days.map { StateDuration(it.first, it.second) }
        val flow = listOf("a", "b", "c")
        val open = listOf(
            FlowItem(1, workflowState = "B", stateSince = "2026-03-10"),
            FlowItem(2, workflowState = "b", stateSince = "2026-03-14T08:00:00Z"),
            // Left out of the ages: closed, without entry day, in a state the profile does not list.
            FlowItem(3, open = false, workflowState = "b", stateSince = "2026-01-01"),
            FlowItem(4, workflowState = "b"),
            FlowItem(5, workflowState = "z", stateSince = "2026-01-01"),
        )
        // "a": the median of four durations, between the two middle ones; "b": the ages 8 and 4; "c": the mean of 5 and 6.
        assertEquals(
            StateCosts(mapOf("a" to 5.0, "b" to 6.0, "c" to 5.5), CostSource.MIXED),
            stateCosts(durations("A" to 9, "a" to 2, "a" to 4, "a" to 6, "c" to 30, "c" to 40, "z" to 1), open, flow, today),
        )
        assertEquals(StateCosts(mapOf("a" to 4.0), CostSource.RECORDED), stateCosts(durations("a" to 9, "a" to 2, "a" to 4), open, listOf("a"), today))
        // Two durations are not enough, and an entry day after the day is an age of 0.
        assertEquals(
            StateCosts(mapOf("b" to 0.0), CostSource.AGES),
            stateCosts(durations("b" to 9, "b" to 2), listOf(FlowItem(1, workflowState = "b", stateSince = "2026-03-20")), listOf("b"), today),
        )
        assertEquals(StateCosts(mapOf("a" to 1.0, "b" to 1.0, "c" to 1.0), CostSource.UNIFORM), stateCosts(emptyList(), emptyList(), flow, today))
        assertEquals(StateCosts(emptyMap(), CostSource.UNIFORM), stateCosts(durations("a" to 1), open, emptyList(), today))
    }

    /** forecast R30: the scope growth is the items entered after the start date of their milestone over those that were there, all such releases together; a release without one counts for nothing. */
    @Test
    fun measuresTheScopeGrowth() {
        fun entered(id: Long, release: String?, since: String?) = FlowItem(id, release = release, releaseSince = since)
        val milestones = listOf(Milestone(1, "1.0", true, "2026-03-02", null), Milestone(2, "2.0", true, null, null), Milestone(3, "3.0", true, "not a day", null))
        val own = listOf(
            // 1.0 starts on its start date: two items there, the one of the start day included, and two added.
            entered(1, "1.0", "2026-02-20"), entered(2, "1.0", "2026-03-02"), entered(3, "1.0", "2026-03-03"), entered(4, "1.0", "2026-03-18T10:00:00Z"),
            // Left out: 2.0 and 3.0 have no start date, "Later" has no milestone at all. All that came after their first day would count as added.
            entered(5, "2.0", "2026-03-05"), entered(6, "2.0", "2026-03-05"), entered(7, "2.0", "2026-03-09"),
            entered(8, "3.0", "2026-03-01"), entered(9, "Later", "2026-03-01"), entered(10, "Later", "2026-03-02"),
            // Left out: no release, no entry day, an entry that is not a day.
            entered(11, null, "2026-03-10"), entered(12, "", "2026-03-10"), entered(13, "1.0", null), entered(14, "1.0", "soon"),
        )
        assertEquals(2.0 / 2, scopeGrowth(own, milestones))
        assertEquals(0.0, scopeGrowth(own.filter { it.release != "1.0" }, milestones))
        // Nothing was there at a start: no growth, and none without entry days or without items.
        assertEquals(0.0, scopeGrowth(listOf(entered(1, "1.0", "2026-03-03")), milestones))
        assertEquals(0.0, scopeGrowth(listOf(entered(1, "1.0", null)), milestones))
        assertEquals(0.0, scopeGrowth(emptyList(), milestones))
    }

    /** forecast R10: every milestone and every release only items name, by due date then title, with its counts, its progress and its open items by state. */
    @Test
    fun listsTheReleases() {
        val named = FlowItem(6, workflowState = "ready", release = "v2.1.0", releaseDue = "2026-09-30")
        val rows = readiness(release() + Milestone(30, "v3.0.0", true) + Milestone(9, "Backlog", true), items + named + FlowItem(7) + FlowItem(8, release = ""))
        assertEquals(listOf("v1.4.0", "v2.1.0", "Backlog", "v3.0.0"), rows.map { it.release })
        assertEquals(listOf(14L, null, 9L, 30L), rows.map { it.milestone?.id })

        val first = rows[0]
        assertEquals(listOf(4, 1, 5, 2, 3), listOf(first.open, first.closed, first.total, first.done, first.remaining))
        assertEquals(20 to 46, first.closedPercent to first.progressPercent)
        assertEquals(
            listOf(StateCount("analysis", 1, false), StateCount("in-progress", 1, false), StateCount("integration", 1, true)),
            first.breakdown,
        )
        assertEquals(LocalDate(2026, 5, 29) to 72, first.dueDate to first.daysRemaining)
        // The due date a release has from its items only; none, and nothing to count, for an empty one.
        assertEquals(LocalDate(2026, 9, 30) to 196, rows[1].dueDate to rows[1].daysRemaining)
        assertEquals(listOf(0, 0, 0, 0), listOf(rows[3].total, rows[3].closedPercent, rows[3].progressPercent, rows[3].remaining))
        assertNull(rows[3].dueDate ?: rows[3].daysRemaining)
        // A due date that passed counts its days below zero; one that is not a day is none.
        assertEquals(-8, readiness(release("2026-03-10")).single().daysRemaining)
        assertNull(readiness(release("soon")).single().dueDate)
    }

    /** forecast R10: a cached work item is read with its most advanced workflow state, its milestone and the due date it carries. */
    @Test
    fun readsTheCacheAsFlowItems() {
        val cached = listOf(
            WorkItem(1, "One", WorkItemState.CLOSED, "", labels = listOf("bug"), milestone = "v1.4.0", milestoneDueDate = "2026-05-29", createdAt = "2026-01-05T09:00:00Z", closedAt = "2026-03-02T10:00:00Z"),
            WorkItem(2, "Two", WorkItemState.OPEN, "", labels = listOf("READY", "review")),
        )
        assertEquals(
            listOf(
                FlowItem(1, open = false, closedAt = "2026-03-02T10:00:00Z", release = "v1.4.0", releaseDue = "2026-05-29", createdAt = "2026-01-05T09:00:00Z"),
                FlowItem(2, workflowState = "review"),
            ),
            flowItems(cached, states),
        )
    }

    /** forecast R11, R32: the remainder over the throughput, in working days from the later of the day and the start, its slip, the state costs and the scope margin. */
    @Test
    fun projectsTheEnd() {
        fun end(row: Readiness) = row.projectedEnd to row.slip(row.projectedEnd)
        // 3 items at 2 a week: 7.5 days, 8 by the even half, from the day.
        val row = readiness().single()
        assertEquals(LocalDate(2026, 3, 30) to -60, end(row))
        assertEquals(today to 3.0, row.projectedFrom to row.remainingEffort)
        assertEquals(LocalDate(2026, 4, 8) to 12, end(readiness(release("2026-03-27"), throughput = 1.0).single()))
        assertEquals(LocalDate(2026, 3, 30) to null, end(readiness(release(null)).single()))
        // A release that starts later is projected from its start; one that started, from the day.
        val later = readiness(release("2026-05-15", "2026-04-13")).single()
        assertEquals(LocalDate(2026, 4, 13) to LocalDate(2026, 4, 23), later.projectedFrom to later.projectedEnd)
        assertEquals(today, readiness(release(start = "2026-01-05")).single().projectedFrom)
        // 15 working days end a day later when one of them is a holiday.
        assertEquals(LocalDate(2026, 4, 9), readiness(throughput = 1.0, holidays = setOf(LocalDate(2026, 4, 6))).single().projectedEnd)
        // With costs, what remains of an item in progress is the share of the workflow from its state on.
        val costs = mapOf("analysis" to 4.0, "ready" to 1.0, "in-progress" to 6.0, "review" to 2.0, "integration" to 2.0, "delivered" to 1.0)
        val weighed = readiness(costs = costs).single()
        assertEquals(2.6875 to LocalDate(2026, 3, 27), weighed.remainingEffort to weighed.projectedEnd)
        // The scope margin inflates the remainder of a second projection only.
        val margin = readiness(release("2026-04-30"), scopeGrowth = 0.5).single()
        assertEquals(LocalDate(2026, 3, 30) to LocalDate(2026, 4, 2), margin.projectedEnd to margin.projectedEndWithScopeMargin)
        assertEquals(-28, margin.slip(margin.projectedEndWithScopeMargin))
        // It is shown for a release with a start date, when it is another day.
        assertEquals(listOf(null, LocalDate(2026, 4, 2), null), listOf(margin, readiness(release("2026-04-30", "2026-03-02"), scopeGrowth = 0.5).single(), readiness(release("2026-04-30", "2026-03-02")).single()).map { it.shownMargin })
        // No throughput, or nothing remaining: no projected end.
        assertEquals(listOf(null, null), readiness(throughput = 0.0).single().let { listOf(it.projectedEnd, it.projectedEndWithScopeMargin) })
        assertNull(readiness(items = items.take(2)).single().projectedEnd)
    }

    /** forecast R12: the weeks of each percentile become dates in working days from the same start; no samples, no usable one or no trial give none. */
    @Test
    fun datesTheForecast() {
        // 3 items at 1 a week, whatever the draw: 15 working days.
        val row = readiness(release("2026-03-31"), samples = listOf(1, 1, 1, 1)).single()
        assertEquals(List(3) { LocalDate(2026, 4, 8) }, listOf(row.forecastP50, row.forecastP85, row.forecastP95))
        assertEquals(8, row.slip(row.forecastP85))
        assertEquals(LocalDate(2026, 5, 4), readiness(release(start = "2026-04-13"), samples = listOf(1)).single().forecastP85)
        for (none in listOf(readiness(), readiness(samples = listOf(0, 0)), readiness(samples = listOf(1), trials = 0), readiness(items = items.take(2), samples = listOf(1)))) {
            assertEquals(listOf(null, null, null), none.single().let { listOf(it.forecastP50, it.forecastP85, it.forecastP95) })
        }
    }

    /**
     * forecast R34: the chance to be done by the due date is the share of the trials whose date is on or before it, each
     * trial dated as a percentile is; 0 % for a due date before the start point, none without due date or without trial.
     */
    @Test
    fun givesTheChanceToBeDoneByTheDueDate() {
        fun chance(due: String?, samples: List<Int>? = listOf(1, 1, 1, 1), start: String? = null, holidays: Set<LocalDate> = emptySet(), trials: Int = 1_000) =
            readiness(release(due, start), samples = samples, holidays = holidays, trials = trials).single().onTimeChance
        // 3 items at 1 a week, whatever the draw: done on 2026-04-08, a day later with a holiday on the way.
        assertEquals(listOf<Int?>(0, 100, 100), listOf("2026-04-07", "2026-04-08", "2026-05-29").map { chance(it) })
        assertEquals(listOf<Int?>(0, 100), listOf("2026-04-08", "2026-04-09").map { chance(it, holidays = setOf(LocalDate(2026, 4, 6))) })
        // The weeks are counted from the start of the milestone when it is still to come.
        assertEquals(listOf<Int?>(0, 0, 100), listOf("2026-04-01", "2026-05-01", "2026-05-04").map { chance(it, start = "2026-04-13") })
        // A due date in the past, and one further than the horizon of the trials.
        assertEquals(listOf<Int?>(0, 100), listOf("2026-03-10", "2040-01-01").map { chance(it) })
        // Uneven weeks: 5 weeks end on 2026-04-22, so the trials in time are those of 5 weeks or fewer, and of 4 a day earlier.
        val uneven = listOf(1, 0, 2, 0, 1, 3, 0, 0)
        fun within(weeks: Int) = monteCarloForecast(uneven, 3.0, trials = 1_000, within = weeks).chance
        assertEquals(listOf(within(5), within(4)), listOf("2026-04-22", "2026-04-21").map { chance(it, uneven) })
        assertTrue(within(4)!! in 1..<within(5)!! && within(5)!! < 100, "${within(4)} then ${within(5)}")
        // The chance and the cautious date never disagree: 85 % or more exactly when the P85 date is not after the due date.
        for (days in 0..120 step 3) {
            val due = LocalDate.fromEpochDays(today.toEpochDays() + days)
            val row = readiness(release("$due"), samples = uneven, trials = 999).single()
            assertEquals(row.forecastP85!! <= due, row.onTimeChance!! >= 85, "due $due: P85 ${row.forecastP85}, ${row.onTimeChance} %")
        }
        // No chance without a due date, without samples, without a usable one, without trial or without item remaining.
        assertEquals(listOf<Int?>(null, null, null, null), listOf(chance(null), chance("2026-05-29", null), chance("2026-05-29", listOf(0, 0)), chance("2026-05-29", trials = 0)))
        assertNull(readiness(items = items.take(2), samples = listOf(1)).single().onTimeChance)
    }

    /** forecast R13: the first rule that matches: empty, done, overdue, due within a week, the slip, no throughput with a due date, ok. */
    @Test
    fun ratesTheRisk() {
        fun risk(due: String?, throughput: Double = 2.0, items: List<FlowItem> = this.items) = readiness(release(due), items, throughput).single().risk
        assertEquals(Risk.EMPTY, risk("2026-03-10", items = emptyList()))
        assertEquals(Risk.DONE, risk("2026-03-10", items = items.take(1)))
        assertEquals(Risk.OVERDUE, risk("2026-03-17"))
        // Due in 6 days with items remaining, however fast the team; in 7 days the slip decides.
        assertEquals(Risk.AT_RISK, risk("2026-03-24", throughput = 50.0))
        assertEquals(Risk.OK, risk("2026-03-25", throughput = 50.0))
        assertEquals(Risk.AT_RISK, risk("2026-03-27", throughput = 1.0))
        assertEquals(Risk.OK, risk("2026-03-30"))
        assertEquals(Risk.AT_RISK, risk("2026-06-30", throughput = 0.0))
        assertEquals(Risk.OK, risk(null, throughput = 0.0))
        // Open items that are all near-final: nothing remains, even on the eve of the due date.
        assertEquals(Risk.OK, risk("2026-03-19", items = items.take(2)))
    }

    /** machine-learning R54: an open milestone is to close once its work items are all closed, and none entered it for 7 days or its due date has passed; an empty one never is. */
    @Test
    fun saysWhichReleasesToClose() {
        fun toClose(due: String? = null, open: Boolean = true, items: List<FlowItem>) = readiness(listOf(Milestone(14, "v1.4.0", open, null, due)), items).single().toClose
        fun closed(since: String?) = this.items.take(1).map { it.copy(releaseSince = since) }
        assertEquals(listOf(true, true, false), listOf(null, "2026-03-11", "2026-03-12").map { toClose(items = closed(it)) })
        assertEquals(listOf(true, false), listOf("2026-03-17", "2026-03-18").map { toClose(it, items = closed("2026-03-12")) })
        assertEquals(false, toClose(open = false, items = closed(null)))
        assertEquals(false, toClose("2026-03-17", items = emptyList()))
        // One in a near-final state is still open: closing its release would leave it there.
        assertEquals(false, toClose("2026-03-17", items = items.take(2)))
        assertEquals(false, readiness(emptyList(), closed(null)).single().toClose)
    }

    /** forecast R14: a projected end after the declared start of the next version flags both, in the order of the versions, and moves no date. */
    @Test
    fun flagsOverlaps() {
        fun span(release: String, start: String?, end: String?, due: String? = null) =
            ReleaseSpan(release, start?.let(LocalDate::parse), end?.let(LocalDate::parse), due?.let(LocalDate::parse))
        assertEquals(
            mapOf("v1.1.0" to Overlap(next = "v1.2.0", nextDays = 11), "v1.2.0" to Overlap(previous = "v1.1.0", previousDays = 11)),
            versionOverlaps(listOf(span("v1.2.0", "2026-03-30", "2026-05-29"), span("v1.1.0", "2026-01-05", "2026-04-10"))),
        )
        // v1.10 follows v1.9: a release in the middle overlaps and is overlapped.
        val chain = versionOverlaps(listOf(span("v1.10.0", "2026-06-01", "2026-07-31"), span("v1.2.0", "2026-03-30", "2026-06-12"), span("v1.9.0", "2026-05-04", "2026-06-05")))
        assertEquals(Overlap("v1.10.0", 4, "v1.2.0", 39), chain["v1.9.0"])
        // The same version twice: the earlier due date first.
        assertEquals(setOf("1.2 beta", "1.2"), versionOverlaps(listOf(span("1.2", "2026-03-01", null, "2026-06-30"), span("1.2 beta", null, "2026-03-10", "2026-03-31"))).keys)
        // A maintenance release declared to start after the last day of the later version, then before it: its due date, or a later projected end.
        val later = span("2.0", "2026-04-01", "2026-06-10", "2026-05-29")
        assertEquals(emptyMap(), versionOverlaps(listOf(span("1.9", "2026-06-11", "2026-07-10"), later)))
        assertEquals(setOf("1.9", "2.0"), versionOverlaps(listOf(span("1.9", "2026-06-10", "2026-07-10"), later)).keys)
        // An end on the start day, no projected end, no declared start: nothing.
        assertEquals(emptyMap(), versionOverlaps(listOf(span("v1", null, "2026-03-30"), span("v2", "2026-03-30", null), span("v3", null, "2026-09-01"), span("v4", null, null))))
    }

    /** forecast R26: releases of which none but the first declares its start tell nothing, in the order of the versions; one release alone overlaps nothing. */
    @Test
    fun saysWhenNothingCompares() {
        fun unknown(vararg starts: Pair<String, String?>) = nothingToCompare(inVersionOrder(starts.map { (release, start) -> ReleaseSpan(release, start?.let(LocalDate::parse), null, null) }).map { it.startDate })
        assertEquals(
            listOf(true, true, false, false, false),
            listOf(
                unknown("1.0" to null, "1.1" to null), unknown("1.10" to null, "1.9" to "2026-03-30"), unknown("1.9" to null, "1.10" to "2026-03-30"),
                unknown("1.0" to null), unknown(),
            ),
        )
    }
}
