package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.PastCase
import com.skohscripts.hermes.core.learning.PastRelease
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.Selection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
        fun release(project: BaseProject, title: String, miss: Int) = PastRelease(project, title, LocalDate(2026, 5, 1), listOf(PastCase(LocalDate(2026, 3, 1), 28, 42, 22, 28 * miss)))
        val app = BaseProject(SERVER, "group/app")
        val source = ReleaseSource("app", SERVER, app.project, listOf(WorkItem(1, "One", WorkItemState.OPEN, "", milestone = "2.0"), WorkItem(2, "Two", WorkItemState.OPEN, "", milestone = "2.0")), listOf(Milestone(1, "2.0", true, dueDate = "2026-12-31")))
        val count = ReleaseCounter(listOf(source)).count(ProductRelease(7, "Summer", listOf(ReleasePart(SERVER, app.project, PartKind.MILESTONE, 1, "2.0"))))
        val base = listOf(release(app, "1.0", 2), release(app, "2.0", 9), release(PRODUCT, "7", 9))
        val alone = productCorrection(count, base, today)
        assertEquals(listOf(0, 1), listOf(alone.own, alone.others))
        val first = productCorrection(count, base + release(PRODUCT, "3", 2), today)
        assertEquals(listOf(1, 1), listOf(first.own, first.others))

        // A milestone of a delivered product release counts in it, and no more in its project.
        assertEquals(listOf("3", "1.0"), productPast(listOf(release(app, "1.0", 2), release(app, "2.0", 9)), listOf(release(PRODUCT, "3", 2)), setOf(app to "2.0"), setOf(app), Selection()).readBy(PRODUCT).map { it.title })

        // The product learns from what one of its projects learns from (machine-learning R67), and teaches none.
        val lib = BaseProject(SERVER, "group/lib")
        fun read(selection: Selection, by: BaseProject = PRODUCT) = productPast(listOf(release(app, "1.0", 2), release(lib, "1.0", 2), release(BaseProject("https://far.example/api", "a/b"), "1.0", 2)), listOf(release(PRODUCT, "3", 2)), emptySet(), setOf(app, lib), selection)
            .readBy(by).map { it.project.project }
        assertEquals(listOf("", "group/app", "group/lib", "a/b"), read(Selection()))
        assertEquals(listOf("", "group/app", "group/lib"), read(Selection(dates = Reach.PROJECT)))
        assertEquals(listOf("", "group/app", "group/lib"), read(Selection(unselected = setOf("far.example/a/b"))))
        assertEquals(listOf("group/app", "group/lib", "a/b"), read(Selection(), by = app))

        // One a week: two weeks, 14 days that count for more (machine-learning R64), from today.
        val ends = releaseEnds(count, today) { TrackerPace(List(26) { 1 }, null) }
        assertEquals(14 to today, ends.median() to ends.from)
        val corrected = correctedDates(ends, first, count.due?.date)!!
        assertEquals(14, corrected.median)
        assertEquals(true to true, (corrected.p50!! > ends.forecast!!.p50!!) to (corrected.chance != null))
        assertNull(correctedDates(ends, alone, count.due?.date)!!.chance)
        assertNull(correctedDates(releaseEnds(count, today) { TrackerPace(List(26) { 0 }, null) }, first, null))
    }
}
