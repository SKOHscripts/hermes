package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FlowItem
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What moved between two recorded days, and the drift of a release (machine-learning R50). */
class DriftTest {
    private val friday = "2026-12-18"
    private val monday = "2026-12-21"

    /** A forecast of [release] on a [day]: its corrected cautious date, 20 days after the median one, and the current one a year before. */
    private fun forecast(release: String, day: String, cautious: String?, due: String? = "2027-02-28", done: Int = 2, current: String? = cautious?.let { "2026" + it.drop(4) }) =
        RecordedForecast(release, day, current, current, current, scope = 10, done = done, dueDate = due, correctedP50 = cautious?.let { "${LocalDate.parse(it).plus(-20, DateTimeUnit.DAY)}" }, correctedP85 = cautious)

    private fun timeline(vararg forecasts: RecordedForecast, since: String = "2026-12-01", items: List<FlowItem> = emptyList(), events: List<RecordedEvent> = emptyList(), refused: Set<Long> = emptySet(), blocked: Set<Long> = emptySet()) =
        Timeline(forecasts.sortedWith(compareBy({ it.release }, { it.day })), since, items, events, refused, blocked)

    private fun Timeline.names() = moved(friday).map { it.move to it.release }

    /** machine-learning R50: a due date passed comes first, then a date lost, one later, one held again, one earlier, the largest first; under 5 working days, and for a release that is over, nothing moved. */
    @Test
    fun ranksWhatMoved() {
        val moved = timeline(
            forecast("quiet", friday, "2027-02-01"), forecast("quiet", monday, "2027-02-05"),
            forecast("earlier", friday, "2027-02-08"), forecast("earlier", monday, "2027-02-01"),
            forecast("held", friday, "2027-03-01"), forecast("held", monday, "2027-02-26"),
            forecast("later", friday, "2027-02-01"), forecast("later", monday, "2027-02-08"),
            forecast("much later", friday, "2027-01-04"), forecast("much later", monday, "2027-02-08"),
            forecast("lost", friday, "2027-02-01"), forecast("lost", monday, null),
            forecast("done", friday, "2027-01-04"), forecast("done", monday, null, done = 10),
            forecast("closed", friday, "2027-01-04"),
            forecast("new", monday, "2027-02-01"),
            forecast("missed", friday, "2027-02-26"), forecast("missed", monday, "2027-03-01"),
        )
        assertEquals(listOf(Move.MISSED to "missed", Move.LOST to "lost", Move.LATER to "much later", Move.LATER to "later", Move.HELD to "held", Move.EARLIER to "earlier"), moved.names())
        val (missed, lost, much, later) = moved.moved(friday)
        assertEquals(Moved(Move.MISSED, "missed", LocalDate(2027, 2, 26), LocalDate(2027, 3, 1), 1, LocalDate(2027, 2, 28), LocalDate(2027, 2, 28)), missed)
        assertEquals(LocalDate(2027, 2, 1), lost.from)
        assertEquals(25 to 5, much.days to later.days)
        // A holiday is no working day: 4 are left.
        assertFalse(moved.moved(friday, holidays = setOf(LocalDate(2027, 2, 3))).any { it.release == "later" })
        // A due date put back holds the same date again, and a release without one only moves.
        assertEquals(listOf(Move.HELD to "2.0"), timeline(forecast("2.0", friday, "2027-02-10", due = "2027-02-01"), forecast("2.0", monday, "2027-02-10", due = "2027-02-15")).names())
        assertEquals(listOf(Move.LATER to "2.0"), timeline(forecast("2.0", friday, "2027-02-10", due = null), forecast("2.0", monday, "2027-03-10", due = null)).names())
    }

    /** machine-learning R50: the corrected dates are compared with the corrected ones, else the current with the current, never one with the other. */
    @Test
    fun comparesLikeWithLike() {
        val before = forecast("2.0", friday, null, due = null, current = "2027-01-04")
        assertEquals(emptyList(), timeline(before, forecast("2.0", monday, "2027-06-01", due = null, current = "2027-01-05")).names())
        assertEquals(LocalDate(2027, 3, 1), timeline(before, forecast("2.0", monday, "2027-06-01", due = null, current = "2027-03-01")).moved(friday).single().to)
    }

    /** machine-learning R50: a forecast recorded before the dates were counted as they are now is compared with none; what came in still is told. */
    @Test
    fun comparesNoDateCountedOtherwise() {
        val both = arrayOf(forecast("2.0", friday, "2027-01-04"), forecast("2.0", monday, "2027-05-04"))
        assertEquals(listOf(Move.MISSED to "2.0"), timeline(*both, since = friday).names())
        assertEquals(emptyList(), timeline(*both, since = monday).names())
        assertEquals(listOf(Move.SCOPE to "2.0"), timeline(*both, since = monday, items = listOf(FlowItem(1, release = "2.0", createdAt = "2026-12-20T08:00:00Z"))).names())
        assertNull(timeline(forecast("2.0", "2026-12-01", "2027-01-04"), *both, since = friday).drift("2.0"))
    }

    /** machine-learning R50: what a release holds on the last day and did not hold on the first came in, a work item created in it included; what it no longer holds went out, one cancelled included. */
    @Test
    fun countsWhatCameInAndWentOut() {
        fun item(number: Long, release: String?, open: Boolean = true, created: String = "2026-11-02T08:00:00Z") = FlowItem(number, open, release = release, createdAt = created, closedAt = if (open) null else "2026-12-20T08:00:00Z")
        val items = listOf(
            item(1, "2.0"), item(2, "2.0"), item(3, "2.0", created = "2026-12-19T08:00:00Z"), item(4, null), item(5, "3.0"), item(6, "2.0", open = false), item(7, "2.0", open = false), item(8, "2.0"),
        )
        val events = listOf(
            RecordedEvent(2, "2026-12-20", EventKind.RELEASE_ENTERED, "2.0"),
            RecordedEvent(4, "2026-12-20", EventKind.RELEASE_LEFT, "2.0"),
            RecordedEvent(5, "2026-12-21", EventKind.RELEASE_LEFT, "2.0"), RecordedEvent(5, "2026-12-21", EventKind.RELEASE_ENTERED, "3.0"),
            // Closed as done, then closed without being done.
            RecordedEvent(6, "2026-12-20", EventKind.CLOSED), RecordedEvent(7, "2026-12-20", EventKind.CLOSED),
            // It left and came back.
            RecordedEvent(8, "2026-12-19", EventKind.RELEASE_LEFT, "2.0"), RecordedEvent(8, "2026-12-20", EventKind.RELEASE_ENTERED, "2.0"),
        )
        val moved = timeline(forecast("2.0", friday, "2027-02-01"), forecast("2.0", monday, "2027-02-02"), items = items, events = events, refused = setOf(7)).moved(friday).single()
        assertEquals(Moved(Move.SCOPE, "2.0", entered = 2, left = 3), moved)
        // On one line with the date that moved.
        val later = timeline(forecast("2.0", friday, "2027-02-01"), forecast("2.0", monday, "2027-02-22"), items = items, events = events, refused = setOf(7)).moved(friday).single()
        assertEquals(listOf(Move.LATER, 2, 3), listOf(later.move, later.entered, later.left))
    }

    /** machine-learning R50: a work item blocked on the last day and not on the first, one created blocked included; one that is blocked no more, when it is still open. */
    @Test
    fun findsWhatIsBlockedSince() {
        fun item(number: Long, open: Boolean = true, created: String = "2026-11-02T08:00:00Z") = FlowItem(number, open, createdAt = created, closedAt = if (open) null else "2026-12-20T08:00:00Z")
        val items = listOf(item(1), item(2, created = "2026-12-19T08:00:00Z"), item(3), item(4), item(5, open = false), item(6), item(7))
        fun event(number: Long, day: String, kind: EventKind) = RecordedEvent(number, day, kind)
        val events = listOf(
            event(1, "2026-12-20", EventKind.BLOCKED), event(4, monday, EventKind.UNBLOCKED),
            event(5, "2026-12-20", EventKind.UNBLOCKED), event(5, "2026-12-20", EventKind.CLOSED),
            // Lifted, then blocked again; and the contrary.
            event(6, "2026-12-19", EventKind.UNBLOCKED), event(6, "2026-12-20", EventKind.BLOCKED),
            event(7, "2026-12-19", EventKind.BLOCKED), event(7, "2026-12-20", EventKind.UNBLOCKED),
        )
        val moved = timeline(forecast("2.0", friday, null), forecast("2.0", monday, null), items = items, events = events, blocked = setOf(1, 2, 3, 6)).moved(friday)
        assertEquals(listOf(Moved(Move.BLOCKED, items = listOf(1, 2)), Moved(Move.FREED, items = listOf(4))), moved)
    }

    /** machine-learning R50: the recorded day before the last one, or the last on or before the day asked, else the first after it; none without two days; up to a day, for a period that is over. */
    @Test
    fun choosesTheDayToCompareWith() {
        val days = listOf("2026-12-09", "2026-12-16", friday, monday).map { forecast("2.0", it, "2027-02-01") }.toTypedArray()
        val all = timeline(*days)
        assertEquals(friday, all.dayFor(null))
        assertEquals("2026-12-16", all.dayFor("2026-12-17"))
        assertEquals("2026-12-09", all.dayFor("2026-11-01"))
        assertEquals(friday, all.dayFor("2027-01-01"))
        assertEquals("2026-12-09", all.dayFor("2026-12-10", until = "2026-12-17"))
        assertNull(all.dayFor("2026-12-01", until = "2026-12-10"))
        val first = timeline(days.first())
        assertTrue(first.starts)
        assertNull(first.dayFor(null))
        assertFalse(all.starts)
    }

    /** machine-learning R50: the last forecast of each of the last weeks, by how many working days the cautious date moved back, and whether it recedes, by as many days as went by; nothing under 2 weeks. */
    @Test
    fun givesTheDriftOfAForecast() {
        val start = LocalDate(2026, 11, 23)
        /** A forecast each Monday, whose cautious date moves back by [by] days a week. */
        fun weekly(by: Int, weeks: Int = 5) = timeline(*(0..weeks).map { forecast("2.0", "${start.plus(it * 7, DateTimeUnit.DAY)}", "${LocalDate(2027, 2, 1).plus(it * by, DateTimeUnit.DAY)}") }.toTypedArray(), since = "2026-11-01")
        val receding = assertNotNull(weekly(7).drift("2.0"))
        assertEquals(listOf("2026-11-30", "2026-12-07", "2026-12-14", "2026-12-21", "2026-12-28"), receding.weeks.map { "${it.day}" })
        assertEquals(WeekEnd(LocalDate(2026, 12, 28), LocalDate(2027, 2, 16), LocalDate(2027, 3, 8), LocalDate(2027, 2, 28)), receding.weeks.last())
        assertEquals(listOf(20, true, true), listOf(receding.days, receding.recedes, receding.whole))
        assertEquals(listOf(10, false), weekly(4).drift("2.0")!!.let { listOf(it.days, it.recedes) })
        assertEquals(listOf(-20, false), weekly(-7).drift("2.0")!!.let { listOf(it.days, it.recedes) })
        // A day off between the two dates: a working day less, and the end recedes all the same; a day short of the time gone by, it does not.
        assertEquals(listOf(19, true), weekly(7).drift("2.0", setOf(LocalDate(2027, 2, 15)))!!.let { listOf(it.days, it.recedes) })
        val short = timeline(forecast("2.0", "2026-11-30", "2027-02-08"), forecast("2.0", "2026-12-28", "2027-03-07"), since = "2026-11-01")
        assertEquals(false, short.drift("2.0")!!.recedes)
        // Over 2 weeks only: the mark, not over the whole time.
        assertEquals(listOf(10, true, false), weekly(7, weeks = 2).drift("2.0")!!.let { listOf(it.days, it.recedes, it.whole) })
        assertNull(weekly(7, weeks = 1).drift("2.0"))
        assertNull(weekly(7).drift("3.0"))
        // The current dates when the first week has no corrected one, and a week without a forecast has no line.
        val current = timeline(forecast("2.0", "2026-12-07", null, current = "2027-01-04"), forecast("2.0", "2026-12-21", "2027-06-01", current = "2027-01-18"), forecast("2.0", "2026-12-28", "2027-06-01", current = "2027-01-25"))
        assertEquals(listOf("2027-01-04", "2027-01-18", "2027-01-25"), current.drift("2.0")!!.weeks.map { "${it.cautious}" })
    }
}
