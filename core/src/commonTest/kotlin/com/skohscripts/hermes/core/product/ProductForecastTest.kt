package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.releaseReadiness
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private const val SERVER = "https://gitlab.example.org/api/v4"
private val STATES = listOf("ready", "doing", "review")

class ProductForecastTest {
    // A Monday.
    private val today = LocalDate(2026, 3, 2)
    private fun works(day: LocalDate) = day.plus(7, DateTimeUnit.DAY)

    private fun work(name: String, effort: Double, samples: List<Int>, from: LocalDate = today) = TrackerWork(name, effort, samples, from)

    private fun item(number: Long, milestone: String? = "2.0", open: Boolean = true, state: String? = null) =
        WorkItem(number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = listOfNotNull(state), milestone = milestone)

    private fun source(name: String, items: List<WorkItem>, start: String? = null, lacks: Set<Lack> = emptySet(), listed: Boolean = true) =
        ReleaseSource(name, SERVER, "group/$name", items, listOf(Milestone(1, "2.0", true, startDate = start, dueDate = "2026-06-01")), emptyMap(), STATES, listOf("review"), emptyMap(), lacks, listed)

    private fun count(vararg sources: ReleaseSource) =
        ReleaseCounter(sources.toList()).count(ProductRelease(1, "Spring", sources.map { ReleasePart(SERVER, "group/${it.name}", PartKind.MILESTONE, 1, "2.0") }))

    /** product R33: the end of the whole is that of the last tracker in each trial, not the latest of their dates; the tracker that ends last most often says so, a tie counts for each in equal parts, and one beyond the horizon takes the whole with it. */
    @Test
    fun endsWithTheLastTracker() {
        // One a week: app takes 3 weeks and lib 5, in every trial.
        val sure = productForecast(listOf(work("app", 3.0, List(26) { 1 }), work("lib", 5.0, List(26) { 1 })), due = LocalDate(2026, 4, 5), week = ::works)
        assertEquals(listOf(LocalDate(2026, 4, 6), LocalDate(2026, 4, 6), LocalDate(2026, 4, 6)), listOf(sure.p50, sure.p85, sure.p95))
        assertEquals(listOf(0, 100), sure.trackers.map { it.last })
        assertEquals(LocalDate(2026, 3, 23), sure.trackers.first().p85)
        assertEquals(0, sure.chance)
        assertEquals(100, productForecast(listOf(work("app", 3.0, List(26) { 1 })), due = LocalDate(2026, 3, 23), week = ::works).chance)
        // The start of a tracker counts in the end of the whole.
        val later = productForecast(listOf(work("app", 3.0, List(26) { 1 }, LocalDate(2026, 6, 1)), work("lib", 5.0, List(26) { 1 })), week = ::works)
        assertEquals(LocalDate(2026, 6, 22) to 100, later.p50 to later.trackers.first().last)
        assertEquals(listOf(50, 50), productForecast(listOf(work("app", 3.0, List(26) { 1 }), work("lib", 3.0, List(26) { 1 })), week = ::works).trackers.map { it.last })

        // On samples drawn at random: never before a tracker, never after their latest P95 taken together, and shares that add up.
        val random = Random(3)
        repeat(20) {
            val trackers = List(1 + random.nextInt(4)) { work("t$it", 1.0 + random.nextInt(20), List(26) { random.nextInt(4) }, today.plus(random.nextInt(30), DateTimeUnit.DAY)) }.filter { it.samples.sum() > 0 }
            val whole = productForecast(trackers, trials = 500, week = ::works)
            assertTrue(whole.trackers.all { it.p50!! <= whole.p50!! && it.p85!! <= whole.p85!! && it.p95!! <= whole.p95!! })
            assertTrue(whole.trackers.sumOf { it.last } in 100 - trackers.size..100, "${whole.trackers.map { it.last }}")
            // More work in one tracker never ends the whole earlier.
            val more = productForecast(trackers.mapIndexed { index, one -> if (index == 0) work(one.name, one.effort + 3, one.samples, one.from) else one }, trials = 500, week = ::works)
            assertTrue(more.p50!! >= whole.p50!! && more.trackers.first().last >= whole.trackers.first().last)
        }

        val stuck = productForecast(listOf(work("app", 3.0, List(26) { 1 }), work("lib", 900.0, List(26) { 1 })), due = LocalDate(2099, 1, 1), week = ::works)
        assertEquals(listOf(null, null, 0, 100), listOf(stuck.p50, stuck.p95, stuck.chance, stuck.trackers.last().last))
    }

    /** product R33: a trial draws the same past weeks for every tracker, so two that have the same past and the same work end together, as each would alone; the same seed gives the same dates; and a tracker has here the dates of the page of its milestone (forecast R12). */
    @Test
    fun drawsTheSameWeeks() {
        val samples = List(26) { listOf(0, 0, 1, 5)[it % 4] }
        fun forecast(vararg names: String) = productForecast(names.map { work(it, 20.0, samples) }, week = ::works)
        val alone = forecast("app")
        val two = forecast("app", "lib")
        assertTrue(alone.p50!! < alone.p95!!)
        // Drawn apart, the later of two would come later than one.
        assertEquals(listOf(alone.p50, alone.p85, alone.p95), listOf(two.p50, two.p85, two.p95))
        assertEquals(listOf(50, 50), two.trackers.map { it.last })
        assertEquals(two.p85, forecast("app", "lib").p85)
        assertFailsWith<IllegalArgumentException> { productForecast(listOf(work("app", 1.0, samples), work("lib", 1.0, samples.take(12))), week = ::works) }

        val items = (1L..9L).map { item(it, state = STATES[(it % 2).toInt()]) } + item(10, open = false) + item(11, state = "review")
        val costs = mapOf("ready" to 3.0, "doing" to 2.0, "review" to 1.0)
        val holidays = setOf(LocalDate(2026, 3, 9))
        val app = source("app", items, start = "2026-03-16")
        val page = releaseReadiness(
            items.map { FlowItem(it.number, it.state == WorkItemState.OPEN, workflowState = it.labels.singleOrNull(), release = "2.0") }, app.milestones, STATES, listOf("review"), today, 1.5, holidays, samples, costs = costs,
        ).single()
        val counted = count(app, source("lib", listOf(item(1))))
        val ends = releaseEnds(counted, today, holidays) { TrackerPace(samples, costs) }
        val end = ends.forecast!!.trackers.first()
        assertEquals(listOf(page.forecastP50, page.forecastP85, page.forecastP95), listOf(end.p50, end.p85, end.p95))
        assertEquals(page.remainingEffort, end.work.effort)
        // The correction counts each work item as one, in calendar days from the first day of a tracker: lib starts today.
        assertEquals(today, ends.from)
        assertTrue(ends.median()!! >= 14)
        val row = readiness(counted, ends, null, today)
        assertEquals(listOf<Any?>("Spring", 12, 10, ends.forecast.p85, null, Risk.OK), listOf(row.release, row.total, row.remaining, row.forecastP85, row.projectedEnd, row.risk))
    }

    /** product R34: a tracker with work left and under 2 closings in the window, one never read and a count that is incomplete leave no date of the whole, but the dates of the others, and say who and why; a tracker without work left needs no sample. */
    @Test
    fun givesNoWholeDateWithoutATracker() {
        val steady = List(26) { 1 }
        val rare = List(26) { if (it == 3) 1 else 0 }
        val app = source("app", listOf(item(1), item(2)))
        fun ends(count: ReleaseCount, lib: List<Int> = steady) = releaseEnds(count, today) { TrackerPace(if (it.name == "app") steady else lib, null) }
        fun ReleaseEnds.said() = without.map { (name, why) -> "$name $why" }

        val whole = ends(count(app, source("lib", listOf(item(1)))))
        assertTrue(whole.whole && whole.forecast!!.chance == 100 && whole.median() == 14)

        val without = ends(count(app, source("lib", listOf(item(1)))), rare)
        assertFalse(without.whole)
        assertEquals(listOf("lib NO_SAMPLE"), without.said())
        assertEquals(listOf("app") to LocalDate(2026, 3, 16), without.forecast!!.trackers.map { it.work.name } to without.forecast.p50)
        assertEquals(listOf("app", "lib"), without.remains.map { it.name })
        assertEquals(listOf(null, null), listOf(without.forecast.chance, without.median()))
        val row = readiness(count(app, source("lib", listOf(item(1)))), without, null, today)
        assertNull(row.forecastP50 ?: row.onTimeChance)
        // One closing more is enough, and what is done needs no pace.
        assertTrue(ends(count(app, source("lib", listOf(item(1)))), rare.map { it * 2 }).whole)
        assertTrue(ends(count(app, source("lib", listOf(item(1, open = false), item(2, state = "review")))), rare).whole)

        assertEquals(listOf("lib NEVER_READ"), ends(count(app, source("lib", emptyList(), lacks = setOf(Lack.NEVER_READ)))).said())
        assertEquals(listOf("2.0 · lib KEPT_OUT"), ends(count(app, source("lib", listOf(item(1)), listed = false))).said())
        val none = releaseEnds(count(app), today) { TrackerPace(rare, null) }
        assertEquals(null to listOf("app NO_SAMPLE"), none.forecast to none.said())
        assertTrue(ends(count(source("app", listOf(item(1, open = false))))).let { it.forecast == null && it.without.isEmpty() && it.from == null })
    }

    /** product R36: a blocker of another tracker planned after the cautious date, or without a date, is said, the latest first; not one planned before, one that the release counts, nor one of a work item that is done or of another release. */
    @Test
    fun saysTheDateThatDoesNotHold() {
        val counted = count(source("app", (1L..6L).map { item(it) } + item(7, state = "review") + item(8, milestone = null)), source("lib", listOf(item(1))))
        fun wait(number: Long, blocker: Long, tracker: String = "web") = Waiting("app", item(number), FarItem("", status = BlockerStatus.OPEN, ref = ItemRef(tracker, blocker)), null)
        val planned = mapOf(11L to "2026-05-02", 12L to "2026-05-01", 13L to "2026-07-01", 15L to "2026-07-01", 16L to "2026-07-01").mapValues { LocalDate.parse(it.value) }
        val waits = listOf(wait(1, 11), wait(2, 12), wait(3, 14), wait(4, 13), wait(5, 1, "lib"), wait(7, 15), wait(8, 16))
        fun said(cautious: LocalDate?) = unheld(counted, waits, cautious) { planned[it.blocker.ref!!.number] }.map { "${it.wait.item.number} ${it.planned}" }
        assertEquals(listOf("4 2026-07-01", "1 2026-05-02", "3 null"), said(LocalDate(2026, 5, 1)))
        // Without a cautious date, there is none to doubt.
        assertEquals(listOf("3 null"), said(null))
    }
}
