package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.wip.forecast.Percentiles
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class PastReleasesTest {
    private val project = BaseProject("https://tracker.example/api/v4", "group/app")
    private val start = LocalDate(2026, 1, 5)

    private fun day(offset: Int) = start.plus(offset, DateTimeUnit.DAY).toString()

    private fun closed(number: Long, on: Int, release: String? = null) = FlowItem(number, open = false, closedAt = "${day(on)}T09:00:00Z", release = release, createdAt = "${day(-400)}T09:00:00Z")

    private fun events(item: FlowItem, entered: Int = 0) = listOfNotNull(
        item.release?.let { RecordedEvent(item.id, day(entered), EventKind.RELEASE_ENTERED, it, fromTracker = true) },
        item.closedAt?.let { RecordedEvent(item.id, it.take(10), EventKind.CLOSED, fromTracker = true) },
    )

    // Two work items are done every week, the whole year: one outside any release, and one that is of no release before
    // the start of 0.2, then one of the twelve of 0.2. Every week drawn gives two, so that a forecast is certain.
    private val others = (-52..13).map { closed(100L + it, 7 * it) } + (-52..0).map { closed(300L + it, 7 * it) }
    private val release = (1..12).map { closed(it.toLong(), 7 * it, "0.2") }

    private fun replay(items: List<FlowItem>, events: List<RecordedEvent> = items.flatMap { events(it) }, milestones: List<Milestone> = emptyList(), nearFinal: List<String> = emptyList()) =
        pastReleases(project, items, events, milestones, nearFinal).toList()

    /**
     * machine-learning R64: a delivered release is replayed every 14 days from the 10th after its start, while three of
     * its work items or more are open: the days to its P50 and its P85, to its projected end, and the days it took. Twelve work items at two a week, one of them of the release: eleven are left on the
     * 10th day, one is finished, which take six weeks, and it took 74 days.
     */
    @Test
    fun replaysADeliveredRelease() {
        val milestone = Milestone(1, "0.2", open = false, startDate = day(0))
        val found = replay(others + release, milestones = listOf(milestone)).single()
        assertEquals(LocalDate.parse(day(84)), found.end)
        fun case(offset: Int, forecast: Int, projected: Int, took: Int, open: Int, finished: Int) = PastCase(LocalDate.parse(day(offset)), forecast, forecast, projected, took, Standing(open, offset, finished), total = 12)
        assertEquals(listOf(case(10, 42, 38, 74, 11, 1), case(24, 35, 32, 60, 9, 3), case(38, 28, 24, 46, 7, 4), case(52, 21, 18, 32, 5, 4), case(66, 14, 10, 18, 3, 4)), found.cases)
        // Without a milestone, the release starts on the first day a work item entered it.
        assertEquals(found.cases, replay(others + release).single().cases)
        // On a past day, it is as old as the first entry of what it held that day (R15): one of 20 days before, gone since.
        val gone = closed(562, 300)
        val moves = listOf(RecordedEvent(562, day(-20), EventKind.RELEASE_ENTERED, "0.2"), RecordedEvent(562, day(41), EventKind.RELEASE_LEFT, "0.2"))
        val left = replay(others + release + gone, (others + release).flatMap { events(it) } + events(gone) + moves).single().cases
        assertEquals(listOf(Standing(12, 30, 1), Standing(10, 44, 3), Standing(8, 58, 4), Standing(5, 52, 4), Standing(3, 66, 4)), left.map { it.standing })
    }

    /**
     * machine-learning R64: a release counts as delivered from 8 work items, when 90 % of them are done and when the day
     * 95 % of these were comes 14 days or more after its start; the few that are late do not hold it open.
     */
    @Test
    fun knowsADeliveredRelease() {
        fun ends(items: List<FlowItem>) = replay(others + items).map { it.end.toString() }
        assertEquals(listOf(day(56)), ends(release.take(8)))
        assertEquals(emptyList(), ends(release.take(7)))
        val open = FlowItem(50, release = "0.2", createdAt = day(-400))
        assertEquals(listOf(day(84)), ends(release + open))
        assertEquals(emptyList(), ends(release.take(8) + open))
        // Twelve done in 13 days, then in 14.
        assertEquals(emptyList(), ends((1..12).map { closed(it.toLong(), 1 + it, "0.2") }))
        assertEquals(1, replay(others + (1..12).map { closed(it.toLong(), 2 + it, "0.2") }).size)
        // Of twenty-one, the last one is done a year later: the release ended with the twentieth.
        val slow = (1..20).map { closed(it.toLong(), 3 * it, "0.2") } + closed(21, 400, "0.2")
        assertEquals(listOf(day(60)), ends(slow))
    }

    /**
     * machine-learning R27: what a release gains after a day is what enters it later and is in it at its end: closed before it
     * entered or not, but neither what entered on that day nor what left since. The same count settles a range that a page showed.
     */
    @Test
    fun countsWhatIsAdded() {
        val late = listOf(closed(560, 70, "0.2") to 20, closed(563, 5, "0.2") to 30, closed(564, 75, "0.2") to 24)
        val gone = closed(562, 300)
        val items = others + release + late.map { it.first } + gone
        val events = (others + release).flatMap { events(it) } + late.flatMap { (item, entered) -> events(item, entered) } + events(gone) +
            RecordedEvent(562, day(20), EventKind.RELEASE_ENTERED, "0.2") + RecordedEvent(562, day(60), EventKind.RELEASE_LEFT, "0.2")
        val cases = replay(items, events).single().cases
        assertEquals(listOf(10, 24, 38, 52, 66).map { day(it) }, cases.map { "${it.day}" })
        assertEquals(listOf(Triple(11, 12, 3), Triple(12, 15, 1), Triple(10, 16, 0), Triple(8, 16, 0), Triple(5, 15, 0)), cases.map { Triple(it.open, it.total, it.added) })
        val days = listOf(10, 24, 66, 85).map { LocalDate.parse(day(it)) }
        assertEquals(mapOf("0.2" to mapOf(days[0] to 3, days[1] to 1, days[2] to 0), "0.3" to emptyMap()), gained(items, events, mapOf("0.2" to days, "0.3" to days)))
    }

    /** machine-learning R15: a case reads the events of its day and before; what happens after it changes what the release took, and nothing of what was forecast. */
    @Test
    fun readsNothingFromTheFuture() {
        val before = replay(others + release).single()
        // From the 40th day on, the release slows down, two work items join it and one leaves it.
        val later = release.map { if (it.closedAt!!.take(10) > day(40)) closed(it.id, ((it.id - 5) * 20 + 40).toInt(), "0.2") else it }
        val joined = listOf(closed(60, 200, "0.2"), closed(61, 201, "0.2"))
        val gone = closed(62, 300)
        val events = later.flatMap { events(it) } + joined.flatMap { events(it, entered = 41) } +
            RecordedEvent(62, day(0), EventKind.RELEASE_ENTERED, "0.2") + RecordedEvent(62, day(41), EventKind.RELEASE_LEFT, "0.2") + events(gone)
        val after = replay(others + later + joined + gone, others.flatMap { events(it) } + events).single()
        fun forecasts(release: PastRelease) = release.cases.filter { it.day.toString() <= day(40) }.map { listOf(it.day, it.p50, it.p85, it.projected, it.standing) }
        // The one that left was of the release on these days: it counts among those left to do.
        val held = replay(others + release + closed(62, 300, "0.2")).single()
        assertEquals(forecasts(held), forecasts(after))
        assertEquals(3, forecasts(after).size)
        assertTrue(after.end > before.end)
    }

    /**
     * machine-learning R64: a work item is of the release its events say on a past day. One without event is of its own
     * since it was created; a release renamed since keeps the days its work items entered it under the old name; a
     * near-final state counts as done from the day it was entered.
     */
    @Test
    fun readsTheReleaseOfADay() {
        val expected = replay(others + release).single().cases
        val renamed = (others + release).flatMap { item -> events(item).map { if (it.value == "0.2") it.copy(value = "Next") else it } }
        assertEquals(expected, replay(others + release, renamed).single().cases)
        val milestone = listOf(Milestone(1, "0.2", open = false, startDate = day(0)))
        assertEquals(expected, replay(others + release, (others + release).flatMap { events(it) }.filter { it.kind == EventKind.CLOSED }, milestone).single().cases)
        // Closed on the last day only, and in the near-final state on the days they were closed above.
        val waiting = release.map { it.copy(closedAt = day(90), workflowState = "state::to deploy") }
        val events = others.flatMap { events(it) } + waiting.flatMap { item -> events(item) + RecordedEvent(item.id, day(7 * item.id.toInt()), EventKind.STATE_ENTERED, "state::to deploy") }
        assertEquals(expected.map { it.p50 }, replay(others + waiting, events, nearFinal = listOf("state::to deploy")).single().cases.map { it.p50 })
    }

    /**
     * machine-learning R10: a release weighs 1, shared between its cases, so that a long one
     * counts no more than a short one. Four releases of one case that took the usual time, and one of twenty cases
     * that took ten times that, beside the public ones that weigh five: half of the past did not exceed the usual time.
     */
    @Test
    fun aReleaseWeighsOne() {
        val short = (1..4).map { past("0.$it", 1.0) }
        val long = past("1.0", *DoubleArray(20) { 10.0 })
        val correction = correction(short + long, project, LocalDate(2026, 6, 1))
        assertEquals(1.0, correction.half, 0.05)
        assertEquals(listOf(67, 87), listOf(1.3, 9.0).map { most -> correction.chance { it <= most } })
    }

    /**
     * machine-learning R10: the releases of the other projects weigh as much as those of the project, and five of them in
     * all at most. Six of the project, and a hundred of two others: the median stays that of the project. The public ones
     * weigh what the others leave of these five.
     */
    @Test
    fun theOthersWeighFiveAtMost() {
        val day = LocalDate(2026, 6, 1)
        val own = (1..6).map { past("0.$it", 2.0) }
        fun others(count: Int) = (1..count).map { past("0.$it", 8.0, project = BaseProject("https://other.example/api/v4", "group/${it % 2}")) }
        val many = correction(own + others(100), project, day)
        assertEquals(listOf(6, 100, 2, 1, 0), listOf(many.own, many.others, many.projects, many.trackers, many.shippedReleases))
        assertEquals(listOf(2.0, 8.0), listOf(many.half, many.cautious).map { round(10 * it) / 10 })
        assertEquals(54, many.chance { it <= 2.1 })
        // Three of the others weigh three, and the public ones two: fourteen of twenty are under twice the usual time.
        assertEquals(67, correction(own + others(3), project, day).chance { it <= 2.1 })
        assertEquals(listOf(5, 2), listOf(own, own + others(3)).map { correction(it, project, day).shippedReleases })
    }

    private fun past(title: String, vararg misses: Double, project: BaseProject = this.project, end: LocalDate = LocalDate(2026, 5, 1)) =
        PastRelease(project, title, end, misses.map { PastCase(LocalDate(2026, 1, 1), 28, 28, 28, round(STANDING.counts * it).toInt(), STANDING) })

    private companion object {
        val STANDING = Standing(8, 0, 1)
    }
}
