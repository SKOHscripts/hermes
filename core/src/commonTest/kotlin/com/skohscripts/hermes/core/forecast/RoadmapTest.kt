package com.skohscripts.hermes.core.forecast

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoadmapTest {
    private val today = LocalDate(2026, 3, 18)

    private fun day(text: String) = LocalDate.parse(text)

    private fun span(release: String, start: String? = null, due: String? = null, remaining: Int = 1, projected: String? = null, empty: Boolean = false) =
        ReleaseSpan(release, start?.let(::day), projected?.let(::day), due?.let(::day), remaining, empty)

    /** forecast R25: the dated releases that are not empty, each from its start, or the day, or a past due date, to its due date, sorted, on one axis with its months. */
    @Test
    fun placesTheReleases() {
        val roadmap = releaseRoadmap(
            listOf(
                span("1.3", due = "2026-06-30", remaining = 4), span("1.2", due = "2026-03-06", remaining = 2), span("1.4", start = "2026-07-01"),
                // Left out: empty, and without any date.
                span("1.5", start = "2026-08-03", empty = true), span("1.6"),
            ),
            today, 2.0,
        )!!
        assertEquals(
            listOf(
                listOf("1.2", day("2026-03-06"), day("2026-03-06"), null, "1.3"), listOf("1.3", today, day("2026-06-30"), null, "1.4"),
                listOf("1.4", day("2026-07-01"), day("2026-07-01"), day("2026-07-01"), null),
            ),
            roadmap.rows.map { listOf(it.release, it.start, it.end, it.declaredStart, it.nextRelease) },
        )
        assertEquals(listOf(day("2026-03-06"), day("2026-07-01")), listOf(roadmap.axisStart, roadmap.axisEnd))
        assertEquals(listOf("2026-04-01", "2026-05-01", "2026-06-01", "2026-07-01").map(::day), roadmap.months)
        // 12 days of 117; a day outside the axis is on its edge.
        assertEquals(listOf(0.0, 10.26, 100.0, 0.0, 100.0), listOf("2026-03-06", "2026-03-18", "2026-07-01", "2026-01-01", "2027-01-01").map { roadmap.place(day(it)) })

        // The axis reaches the day and a projected end; a first day of month on its edge is a tick.
        val projected = releaseRoadmap(listOf(span("2.0", "2026-04-01", "2026-05-15", projected = "2026-09-01")), today, 1.0)!!
        assertEquals(listOf(today, day("2026-09-01"), day("2026-09-01")), listOf(projected.axisStart, projected.axisEnd, projected.months.last()))
        // An axis of one day places everything at its start.
        assertEquals(0.0, releaseRoadmap(listOf(span("3.0", "2026-03-18")), today, 1.0)!!.place(today))
        assertNull(releaseRoadmap(listOf(span("1.5", start = "2026-08-03", empty = true), span("1.6")), today, 2.0))
    }

    /** forecast R26: a gap runs from the due date of a release, or a later projected end, to the start declared for the next; a projected end after the due date is late. */
    @Test
    fun findsTheGaps() {
        fun gaps(vararg releases: ReleaseSpan) = releaseRoadmap(releases.toList(), today, 1.0)!!.gaps
        val roadmap = releaseRoadmap(
            listOf(
                // Late past the start of the next, then early, then late but short of the next, then an end on the start day.
                span("2.0", "2026-04-01", "2026-05-01", projected = "2026-05-20"), span("2.1", "2026-05-04", "2026-06-12", projected = "2026-06-10"),
                span("2.2", "2026-07-01", "2026-07-31", projected = "2026-08-04"), span("2.3", "2026-08-10", "2026-08-14"), span("2.4", "2026-08-14", "2026-09-30"),
            ),
            today, 1.0,
        )!!
        assertEquals(
            listOf(RoadmapGap("2.1", "2.2", 19, day("2026-06-12"), day("2026-07-01")), RoadmapGap("2.2", "2.3", 6, day("2026-08-04"), day("2026-08-10"))),
            roadmap.gaps,
        )
        assertEquals(listOf(true, false, true, false, false), roadmap.rows.map { it.late })
        // The next one is assumed to start on the day, the first to end on its start: neither date is known.
        assertEquals(emptyList(), gaps(span("3.0", "2026-01-05", "2026-03-06", remaining = 0), span("3.1", due = "2026-06-30")))
        assertEquals(emptyList(), gaps(span("3.2", "2026-04-01"), span("3.3", "2026-05-04")))
    }

    /** forecast R26: whatever their dates, two releases never both overlap and leave a gap. */
    @Test
    fun neverLeavesAGapInAnOverlap() {
        val days = listOf(null, "2026-03-02", "2026-04-01", "2026-05-01")
        val said = mutableListOf<Pair<Boolean, Boolean>>()
        for (start in days) for (due in days) for (end in days) for (nextStart in days) for (nextDue in days) for (nextEnd in days) {
            val pair = listOf(span("1.9", start, due, projected = end), span("2.0", nextStart, nextDue, projected = nextEnd))
            said += versionOverlaps(pair).isNotEmpty() to releaseRoadmap(pair, today, 1.0)?.gaps.orEmpty().isNotEmpty()
            assertTrue(said.last() != true to true, "$pair")
        }
        assertEquals(setOf(false to false, true to false, false to true), said.toSet())
    }

    /** forecast R27: the capacity of a window is the throughput over its working days, its past part included; what remains beyond it overloads the release, by the rounded excess. */
    @Test
    fun measuresTheOverload() {
        val roadmap = releaseRoadmap(
            listOf(
                span("3.0", "2026-03-02", "2026-04-10", remaining = 20), span("3.1", "2026-04-13", "2026-05-29", remaining = 3),
                // A window of one day has no capacity to compare with.
                span("3.2", "2026-06-01", "2026-06-01", remaining = 9),
            ),
            today, 2.5, setOf(day("2026-04-06")),
        )!!
        // 28 working days, the holiday left out: 14 work items at 2.5 a week.
        assertEquals(listOf(Triple(14, true, 6), Triple(17, false, 0), Triple(null, false, 0)), roadmap.rows.map { Triple(it.windowCapacity, it.overloaded, it.excess) })
        // Without throughput the capacity is 0 and anything that remains overloads; nothing remaining never does.
        val idle = releaseRoadmap(listOf(span("4.0", "2026-03-16", "2026-03-27"), span("4.1", "2026-03-30", "2026-04-10", remaining = 0)), today, 0.0)!!
        assertEquals(listOf(Triple(0, true, 1), Triple(0, false, 0)), idle.rows.map { Triple(it.windowCapacity, it.overloaded, it.excess) })
    }
}
