package com.skohscripts.hermes.core.report

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.planKey
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WeeklyReportTest {
    private val today = LocalDate(2026, 3, 18)
    private val states = listOf("state::todo", "state::doing")

    private fun item(
        number: Long,
        created: String?,
        closed: String? = null,
        labels: List<String> = emptyList(),
        release: String? = null,
        assignees: List<String> = emptyList(),
        releaseSince: String? = null,
        blockedSince: String? = null,
        open: Boolean = closed == null,
        updated: String? = null,
    ) = WorkItem(
        number, "Title $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels, milestone = release, assignees = assignees,
        createdAt = created, updatedAt = updated, closedAt = closed, releaseSince = releaseSince, blockedSince = blockedSince,
    )

    private val items = listOf(
        item(1, "2026-03-12T09:00:00Z", labels = listOf("State::Doing"), release = "1.0", assignees = listOf("ana", "ben"), releaseSince = "2026-03-13", blockedSince = "2026-03-16"),
        item(2, "2026-03-01T08:00:00Z", "2026-03-15T08:00:00Z", release = "1.0", assignees = listOf("ana")),
        item(3, "2026-03-10T12:00:00Z", "2026-03-17T00:00:00Z"),
        item(4, "2026-03-05T00:00:00Z", "2026-03-08T00:00:00Z"),
        // Blocked in the period; without a release its entry day counts for nothing.
        item(5, "2026-01-01T00:00:00Z", releaseSince = "2026-03-18", blockedSince = "2026-03-11"),
        // Closed: neither a new blockage nor a release entry.
        item(6, "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z", release = "1.0", releaseSince = "2026-03-12", blockedSince = "2026-03-12"),
        item(7, "2026-03-18T23:30:00Z", release = "2.0", releaseSince = "2026-03-18"),
        // Of the previous period, and without a readable creation.
        item(8, "last week", release = "1.0", releaseSince = "2026-03-04", blockedSince = "2026-03-05"),
        // Closed before it was created: no lead time.
        item(9, "2026-03-16T00:00:00Z", "2026-03-11T00:00:00Z", open = true),
    )

    private fun numbers(items: List<WorkItem>) = items.map { it.number }

    /** weekly-report R1: a sliding window covers the days before today and today; a free range ends today without an end, and its reversed bounds are swapped. */
    @Test
    fun boundsThePeriod() {
        fun bounds(window: ReportWindow) = Triple("${window.since}", "${window.until}", window.days)
        assertEquals(Triple("2026-03-11", "2026-03-18", 8), bounds(reportWindow(items, today)))
        assertEquals(Triple("2026-02-16", "2026-03-18", 31), bounds(reportWindow(items, today, days = 30)))
        assertEquals(Triple("2026-03-14", "2026-03-18", 5), bounds(reportWindow(items, today, since = LocalDate(2026, 3, 14))))
        assertEquals(Triple("2026-03-05", "2026-03-11", 7), bounds(reportWindow(items, today, since = LocalDate(2026, 3, 11), until = LocalDate(2026, 3, 5))))
        assertEquals(Triple("2026-03-18", "2026-03-18", 1), bounds(reportWindow(items, today, since = today)))
    }

    /** weekly-report R2: what was created and closed in the period, newest first, and the open items blocked or entered in a release in it. */
    @Test
    fun listsWhatHappenedInThePeriod() {
        val window = reportWindow(items, today)
        assertEquals(listOf(7L, 9L, 1L), numbers(window.created))
        assertEquals(listOf(3L, 2L, 9L), numbers(window.closed))
        assertEquals(listOf(1L, 5L), numbers(window.newBlockages))
        assertEquals(listOf(1L, 7L), numbers(window.releaseEntries))
        val empty = reportWindow(items, today, since = LocalDate(2025, 1, 1), until = LocalDate(2025, 1, 31))
        assertEquals(emptyList(), empty.created + empty.closed + empty.newBlockages + empty.releaseEntries)
    }

    /** weekly-report R3: each indicator against the previous period of the same length, with its difference and the way it gets better; no difference without one of the two. */
    @Test
    fun comparesWithThePreviousPeriod() {
        val stats = reportPeriodStats(items, reportWindow(items, today), states)
        assertEquals("2026-03-03" to "2026-03-10", "${stats.previousSince}" to "${stats.previousUntil}")
        assertEquals(
            listOf(
                Indicator("created", 3.0, 2.0, Better.NEUTRAL), Indicator("closed", 3.0, 1.0, Better.UP), Indicator("net", 0.0, 1.0, Better.DOWN),
                Indicator("blocked", 2.0, 1.0, Better.DOWN), Indicator("milestone", 2.0, 1.0, Better.NEUTRAL), Indicator("lead", 10.2, 3.0, Better.DOWN),
            ),
            stats.indicators,
        )
        assertEquals(listOf(1.0, 2.0, -1.0, 1.0, 1.0, 7.2), stats.indicators.map { it.delta })
        // A period without a closed item has no lead time, and no difference with the day before, which has one.
        val quiet = reportPeriodStats(items, reportWindow(items, today, since = LocalDate(2026, 3, 18)), states).indicators.last()
        assertEquals(Indicator("lead", null, 6.5, Better.DOWN), quiet)
        assertNull(quiet.delta)
    }

    /** weekly-report R4: the lead times of the items closed in the period, hours included, give a median, an 85th percentile and a count; the new blockages an average age. */
    @Test
    fun measuresTheLeadTimeAndTheBlockages() {
        val stats = reportPeriodStats(items, reportWindow(items, today), states)
        // 6.5 and 14 days: the item closed before its creation gives none.
        assertEquals(2, stats.leadTimeCount)
        assertEquals(12.9, stats.leadTimeP85)
        // Blocked 2 and 7 days before the end of the period.
        assertEquals(4.5, stats.newBlockageAverageAge)
        val empty = reportPeriodStats(items, reportWindow(items, today, since = LocalDate(2025, 1, 1), until = LocalDate(2025, 1, 31)), states)
        assertEquals(0, empty.leadTimeCount)
        assertNull(empty.leadTimeP85)
        assertNull(empty.newBlockageAverageAge)
    }

    /** weekly-report R5: the period cut in slices of 7 days from its start, the last one shorter, with the highest count, 1 at least. */
    @Test
    fun slicesTheThroughput() {
        val stats = reportPeriodStats(items, reportWindow(items, today), states)
        assertEquals(listOf(Slice(LocalDate(2026, 3, 11), LocalDate(2026, 3, 17), 2, 3), Slice(today, today, 1, 0)), stats.slices)
        assertEquals(3, stats.slicePeak)
        val empty = reportPeriodStats(items, reportWindow(items, today, since = LocalDate(2025, 1, 1), until = LocalDate(2025, 1, 15)), states)
        assertEquals(listOf("2025-01-01" to "2025-01-07", "2025-01-08" to "2025-01-14", "2025-01-15" to "2025-01-15"), empty.slices.map { "${it.start}" to "${it.end}" })
        assertEquals(1, empty.slicePeak)
    }

    /** weekly-report R6: the items created or closed in the period, each once, by state, release and assignee, the 8 largest groups first. */
    @Test
    fun distributesTheActiveItems() {
        val stats = reportPeriodStats(items, reportWindow(items, today), states)
        assertEquals(5, stats.activeCount)
        assertEquals(listOf(Share(null, 2, 40), Share(CLOSED_GROUP, 2, 40), Share("state::doing", 1, 20)), stats.byState)
        assertEquals(listOf(Share(null, 2, 40), Share("1.0", 2, 40), Share("2.0", 1, 20)), stats.byRelease)
        // An item counts for each of its assignees.
        assertEquals(listOf(Share(null, 3, 60), Share("ana", 2, 40), Share("ben", 1, 20)), stats.byAssignee)
        val many = (1..10L).map { number -> item(number, "2026-03-12T00:00:00Z", assignees = (0 until number).map { "p$it" }) }
        assertEquals((0..7).map { Share("p$it", 10 - it, 100 - 10 * it) }, reportPeriodStats(many, reportWindow(many, today), states).byAssignee)
        assertEquals(emptyList(), reportPeriodStats(emptyList(), reportWindow(emptyList(), today), states).byState)
    }

    /** weekly-report R9: the items that bear the flag label, in any case, the open ones first, each group by its latest update; none without a label. */
    @Test
    fun ordersTheFlaggedItems() {
        val flagged = listOf(
            item(1, null, labels = listOf("to-raise"), updated = "2026-03-01T09:00:00Z"),
            item(2, null, labels = listOf("To-Raise"), open = false, updated = "2026-03-17T09:00:00Z"),
            item(3, null, labels = listOf("other", "to-raise"), updated = "2026-03-10T09:00:00Z"),
            item(4, null, labels = listOf("to-raise-later"), updated = "2026-03-18T09:00:00Z"),
            item(5, null, labels = listOf("to-raise"), open = false),
        )
        assertEquals(listOf(3L, 1L, 2L, 5L), numbers(flaggedItems(flagged, "to-raise")))
        assertEquals(emptyList(), flaggedItems(flagged, null) + flaggedItems(flagged, "") + flaggedItems(flagged, "absent"))
    }

    /** weekly-report R12: the entries of a period that starts before their days are known are missing, not 0, and a change lacks them; of two trackers, the one that knows is counted alone, and compared with itself alone. */
    @Test
    fun countsNoEntryOfTheDaysNotKnown() {
        fun entries(items: List<WorkItem>, known: List<KnownFrom>): Pair<ReportWindow, PeriodStats> {
            val window = reportWindow(items, today, known = known)
            return window to reportPeriodStats(items, window, states)
        }
        fun PeriodStats.of(key: String) = indicators.single { it.key == key }
        val day = LocalDate(2026, 3, 11)
        // The period starts on the first day known, the one before it does not.
        val (window, stats) = entries(items, listOf(KnownFrom(blocked = day.plus(DatePeriod(days = 1)), release = day)))
        assertEquals(emptyList<Long>() to listOf(1L, 7L), numbers(window.newBlockages) to numbers(window.releaseEntries))
        assertEquals(listOf(false) to listOf(true), window.blockagesKnown to window.entriesKnown)
        assertEquals(Indicator("blocked", null, null, Better.DOWN), stats.of("blocked"))
        assertEquals(Indicator("milestone", 2.0, null, Better.NEUTRAL), stats.of("milestone"))
        assertEquals(listOf(null, null, null), listOf(stats.newBlockageAverageAge, stats.of("blocked").delta, stats.of("milestone").delta))
        // What the tracker dates by itself stays, and the day the period before starts on is enough for both.
        assertEquals(listOf(1.0, 2.0, -1.0), stats.indicators.take(3).map { it.delta })
        val before = LocalDate(2026, 3, 3)
        assertEquals(reportPeriodStats(items, reportWindow(items, today), states).indicators, entries(items, listOf(KnownFrom(before, before))).second.indicators)

        // The second tracker holds the same work items, and does not know the period before.
        val two = items + items.map { it.copy(number = planKey(1, it.number)) }
        val (both, halves) = entries(two, listOf(KnownFrom(), KnownFrom(day, day)))
        assertEquals(4 to 4, both.newBlockages.size to both.releaseEntries.size)
        assertEquals(Indicator("milestone", 4.0, 1.0, Better.NEUTRAL, comparable = false), halves.of("milestone"))
        assertNull(halves.of("milestone").delta)
        val (one, alone) = entries(two, listOf(KnownFrom(), KnownFrom(today, today)))
        assertEquals(listOf(1L, 5L) to listOf(1L, 7L), numbers(one.newBlockages) to numbers(one.releaseEntries))
        assertEquals(listOf(1.0, 1.0), listOf(alone.of("blocked").delta, alone.of("milestone").delta))
        assertEquals(4.5, alone.newBlockageAverageAge)
    }
}
