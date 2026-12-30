package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.Correction
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.PastCase
import com.skohscripts.hermes.core.learning.PastRelease
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Reading
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.correctedDates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

private const val SERVER = "https://gitlab.example.org/api/v4"

class ProductLearningTest {
    private val start = LocalDate(2026, 1, 5)
    private fun day(offset: Int) = start.plus(offset, DateTimeUnit.DAY).toString()

    private fun closed(number: Long, on: Int, release: String? = null) = FlowItem(number, open = false, closedAt = "${day(on)}T09:00:00Z", release = release, createdAt = "${day(-400)}T09:00:00Z")
    private fun open(number: Long, release: String? = null) = FlowItem(number, release = release, createdAt = "${day(-400)}T09:00:00Z")
    private fun entered(number: Long, on: Int = 0) = RecordedEvent(number, day(on), EventKind.RELEASE_ENTERED, "2.0", fromTracker = true)

    /**
     * What a tracker did: two work items every week, one of which is of the release for its first [weeks]. They came in the milestone 2.0 on the
     * first day, or hang from a [parent]; [more] are others that it holds, with their [events].
     */
    private fun part(weeks: Int, parent: Boolean = false, more: List<FlowItem> = emptyList(), events: List<RecordedEvent> = emptyList(), closings: IntRange = -52..13): PastPart {
        val own = (1..weeks).map { closed(it.toLong(), 7 * it, "2.0".takeIf { !parent }) }
        val others = closings.map { closed(100L + it, 7 * it) } + closings.filter { it !in 1..weeks }.map { closed(300L + it, 7 * it) }
        val items = own + others + more
        val moves = items.filter { !it.open }.map { RecordedEvent(it.id, it.closedAt!!.take(10), EventKind.CLOSED, fromTracker = true) } + if (parent) emptyList() else own.map { entered(it.id) }
        val numbers = own.map { it.id }.toSet()
        return PastPart(items, moves + events, emptyList(), 26, if (parent) emptyMap() else mapOf("2.0" to null), numbers, if (parent) numbers else emptySet())
    }

    private fun PastRelease?.said() = this?.cases?.map { Triple(start.daysUntil(it.day), it.p50, it.took) }

    /**
     * product R35: a product release is replayed as one release, on each past day by the trials of its trackers: six work items of app and twelve
     * of lib, at two a week in each, take the weeks of lib, which ends 84 days after the start. A work item of a parent counts from its creation, one that
     * left the milestone until then, one that gave way to its children never. Nothing comes of a release too small, or of a day when a tracker had no pace.
     * The dates of another one are then corrected by it, as by a release of the project: not by itself, nor by its own milestones.
     */
    @Test
    fun correctsAProductRelease() {
        val cases = listOf(Triple(10, 42, 74), Triple(24, 35, 60), Triple(38, 28, 46), Triple(52, 21, 32), Triple(66, 14, 18))
        val past = pastRelease("1", listOf(part(6), part(12)))!!
        assertEquals(cases, past.said())
        assertEquals(listOf<Any?>(PRODUCT, "1", LocalDate(2026, 3, 30), null), listOf(past.project, past.title, past.end, past.cases.first().projected))
        assertEquals(cases, pastRelease("1", listOf(part(6), part(12, parent = true))).said())
        val gone = listOf(open(501), open(502))
        val moves = gone.flatMap { listOf(entered(it.id), RecordedEvent(it.id, day(30), EventKind.RELEASE_LEFT, "2.0", fromTracker = true)) }
        assertEquals(listOf(Triple(10, 49, 74), Triple(24, 42, 60)) + cases.drop(2), pastRelease("1", listOf(part(6), part(12, more = gone, events = moves))).said())
        assertEquals(cases, pastRelease("1", listOf(part(6), part(12, more = listOf(open(503, "2.0")), events = listOf(entered(503))))).said())
        assertNull(pastRelease("1", listOf(part(3), part(3))))
        // app closes its first work items with the release: on the 10th day, it has closed one alone.
        assertEquals(listOf(24, 38, 52, 66), pastRelease("1", listOf(part(6, closings = 1..0), part(12))).said()?.map { it.first })

        val today = LocalDate(2026, 6, 1)
        fun release(project: BaseProject, title: String, miss: Int) = PastRelease(project, title, LocalDate(2026, 5, 1), listOf(PastCase(LocalDate(2026, 3, 1), 28, 42, 22, 28 * miss, Standing(8, 0, 1))))
        val app = BaseProject(SERVER, "group/app")
        val source = ReleaseSource("app", SERVER, app.project, listOf(WorkItem(1, "One", WorkItemState.OPEN, "", milestone = "2.0"), WorkItem(2, "Two", WorkItemState.OPEN, "", milestone = "2.0")), listOf(Milestone(1, "2.0", true, dueDate = "2026-12-31")))
        val count = ReleaseCounter(listOf(source)).count(ProductRelease(7, "Summer", listOf(ReleasePart(SERVER, app.project, PartKind.MILESTONE, 1, "2.0"))))
        val base = listOf(release(app, "1.0", 2), release(app, "2.0", 9), release(PRODUCT, "7", 9))
        val alone = productCorrection(count, base, today)
        assertEquals(listOf(0, 1), listOf(alone.own, alone.others))
        val first = productCorrection(count, base + release(PRODUCT, "3", 2), today)
        assertEquals(listOf(1, 1), listOf(first.own, first.others))

        // A milestone of a delivered product release counts in it, and no more in its project.
        assertEquals(listOf("3", "1.0"), productPast(listOf(release(app, "1.0", 2), release(app, "2.0", 9)), listOf(release(PRODUCT, "3", 2)), setOf(app to "2.0"), setOf(app), Reading(Selection())).readBy(PRODUCT).map { it.title })

        // The product learns from what one of its projects learns from (machine-learning R67), and teaches none.
        val lib = BaseProject(SERVER, "group/lib")
        fun read(selection: Selection, by: BaseProject = PRODUCT) = productPast(listOf(release(app, "1.0", 2), release(lib, "1.0", 2), release(BaseProject("https://far.example/api", "a/b"), "1.0", 2)), listOf(release(PRODUCT, "3", 2)), emptySet(), setOf(app, lib), Reading(selection))
            .readBy(by).map { it.project.project }
        assertEquals(listOf("", "group/app", "group/lib", "a/b"), read(Selection()))
        assertEquals(listOf("", "group/app", "group/lib"), read(Selection(dates = Reach.PROJECT)))
        assertEquals(listOf("", "group/app", "group/lib"), read(Selection(unselected = setOf("far.example/a/b"))))
        assertEquals(listOf("group/app", "group/lib", "a/b"), read(Selection(), by = app))

        // Two work items, no start and nothing finished (machine-learning R64): 29 days, from today.
        fun corrected(correction: Correction, pace: Int = 1) = correctedDates(readiness(count, releaseEnds(count, today) { TrackerPace(List(26) { pace }, null) }, null, today), standing(standings(count, today) { true }), correction)
        val dates = corrected(first)!!
        assertEquals(Standing(2, null, 0) to today, dates.standing to dates.from)
        assertEquals(true to true, (dates.p50!! > LocalDate(2026, 6, 15)) to (dates.chance != null))
        assertNull(corrected(alone)!!.chance)
        assertNull(corrected(first, pace = 0))
    }

    /**
     * product R35: a product release never ends before one of its trackers. app and lib have eight work items left each, app since today and lib for 200 days, and the past releases of lib
     * took three to five times as long as those of app and of the product: the median date and the cautious one are those of lib, before which the release would else have ended, the earliest is the latest of the three,
     * and the chance by any day the lowest.
     * Without the work items of lib, they are its own again. A tracker that ends beyond the horizon leaves the release without a date.
     */
    @Test
    fun neverEndsBeforeOneOfItsTrackers() {
        val today = LocalDate(2026, 6, 1)
        val (app, lib) = listOf("app", "lib").map { BaseProject(SERVER, "group/$it") }
        fun past(project: BaseProject, title: String, times: Double) = PastRelease(project, title, LocalDate(2026, 5, 1), Standing(8, 20, 2).let { listOf(PastCase(LocalDate(2026, 3, 1), 28, 42, 22, (it.counts * times).toInt(), it)) })
        val base = (1..12).flatMap { listOf(past(app, "0.$it", 1.0), past(lib, "0.$it", 3.0 + it / 6.0)) } + past(lib, "2.0", 90.0)
        fun source(project: BaseProject, start: LocalDate) = ReleaseSource(project.project.substringAfter('/'), SERVER, project.project, (1L..8).map { WorkItem(it, "$it", WorkItemState.OPEN, "", milestone = "2.0") }, listOf(Milestone(1, "2.0", true, startDate = "$start", dueDate = "2026-07-31")))
        val count = ReleaseCounter(listOf(source(app, today), source(lib, today.plus(-200, DateTimeUnit.DAY)))).count(ProductRelease(7, "Summer", listOf(app, lib).map { ReleasePart(SERVER, it.project, PartKind.MILESTONE, 1, "2.0") }))
        val standings = standings(count, today) { true }
        assertEquals(mapOf("app" to Standing(8, 0, 0), "lib" to Standing(8, 200, 0)), standings)
        val alone = Reading(Selection(dates = Reach.PROJECT))
        val row = readiness(count, releaseEnds(count, today) { TrackerPace(List(26) { 2 }, null) }, null, today)
        val correction = productCorrection(count, (1..12).map { past(PRODUCT, "$it", 1.0) }, today)
        fun part(project: BaseProject, releases: List<PastRelease> = base) = partDates(count, Past(releases, alone.selection), project, standings.getValue(project.project.substringAfter('/')), today, today, emptySet())
        // Its own milestone does not count, though it took 90 times as long.
        assertEquals(12, part(lib).correction.own)

        val whole = correctedDates(row, standing(standings), correction, parts = listOf(part(app), part(lib)))!!
        val unbound = correctedDates(row, standing(standings), correction)!!
        assertTrue(unbound.p85!! < part(lib).p50!!, "${unbound.p85} is not before ${part(lib).p50}")
        assertEquals(part(lib).let { it.p50 to it.p85 }, whole.p50 to whole.p85)
        assertEquals(listOf(unbound, part(app), part(lib)).maxOf { it.p10!! }, whole.p10)
        for (offset in 0..700 step 7) {
            val by = today.plus(offset, DateTimeUnit.DAY)
            assertEquals(listOf(unbound, part(app), part(lib)).minOf { it.chanceBy(by)!! }, whole.chanceBy(by))
        }
        assertEquals(whole.chanceBy(LocalDate(2026, 7, 31)), whole.chance)
        assertTrue(unbound.chanceBy(unbound.p85!!)!! >= 85 && whole.chanceBy(unbound.p85!!)!! < 50)
        assertTrue(whole.chanceBy(whole.p85!!)!! >= 85)
        assertEquals(100, whole.byWeek(whole.p85!!).sumOf { it.share })

        assertEquals(unbound.p85, correctedDates(row, standing(standings), correction, parts = listOf(part(app)))!!.p85)
        assertNull(correctedDates(row, standing(standings), correction, parts = listOf(part(lib, (1..12).map { past(lib, "0.$it", 400.0) })))!!.p50)
    }

    /**
     * product R35: a product release stands as one release: the work items left and those finished in the last 4 weeks are those of all its trackers, one without work left included,
     * and it is as old as the oldest of them, by the start date of its milestone, else by the first entry of a work item, which counts once the history of the tracker is read. On a past day too.
     */
    @Test
    fun standsAsOneRelease() {
        val today = LocalDate(2026, 6, 1)
        fun item(number: Long, since: String, closed: String? = null) = WorkItem(number, "$number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = "2.0", closedAt = closed, releaseSince = since)
        fun source(name: String, start: String?, vararg items: WorkItem) = ReleaseSource(name, SERVER, "group/$name", items.toList(), listOf(Milestone(1, "2.0", true, startDate = start)))
        // The start date of app comes before the entries of its work items, which say nothing then.
        val app = source("app", "2026-05-02", item(1, "2026-03-01"), item(2, "2026-05-10"), item(3, "2026-05-10", closed = "2026-05-20"))
        val lib = source("lib", null, item(1, "2026-04-12", closed = "2026-04-30"), item(2, "2026-04-20", closed = "2026-05-31"))
        val count = ReleaseCounter(listOf(app, lib)).count(ProductRelease(7, "Summer", listOf(app, lib).map { ReleasePart(SERVER, it.project, PartKind.MILESTONE, 1, "2.0") }))
        assertEquals(Standing(2, 50, 2), standing(standings(count, today) { true }))
        assertEquals(Standing(2, 30, 2), standing(standings(count, today) { it.name == "app" }))
        // On the 10th day, each has done one: five of app are left, and eleven of lib.
        assertEquals(listOf(Standing(16, 10, 2), Standing(12, 24, 6), Standing(8, 38, 8), Standing(5, 52, 7), Standing(3, 66, 5)), pastRelease("1", listOf(part(6), part(12)))!!.cases.map { it.standing })
    }
}
