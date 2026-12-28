package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VersionDashboardTest {
    private val today = LocalDate(2026, 3, 18)

    private fun point(date: String, open: Int, delivered: Int) = BurnPoint(LocalDate.parse(date), open, delivered)

    /** Four points of a release whose scope grows from 6 to 10 while 7 are delivered. */
    /** forecast R31: the series is the rebuilt points before the first snapshot, then the snapshots; without snapshot, the rebuilt points. */
    @Test
    fun joinsTheSnapshots() {
        val rebuilt = listOf(point("2026-03-01", 2, 0), point("2026-03-02", 2, 1), point("2026-03-03", 1, 2), point("2026-03-04", 1, 2))
        val snapshots = listOf(point("2026-03-02", 4, 1), point("2026-03-04", 3, 3))
        assertEquals(listOf(point("2026-03-01", 2, 0)) + snapshots, burnSeries(rebuilt, snapshots))
        assertEquals(rebuilt, burnSeries(rebuilt, emptyList()))
        assertEquals(snapshots, burnSeries(emptyList(), snapshots))
        assertEquals(snapshots, burnSeries(rebuilt, listOf(point("2026-02-01", 9, 9)) + snapshots).drop(1))
    }

    private val series = listOf(point("2026-01-05", 6, 0), point("2026-02-02", 5, 3), point("2026-03-02", 4, 5), point("2026-03-18", 3, 7))

    /** forecast R18: one point a day from the first creation to the day, an item counted from its creation and delivered from its closing; a long history is sampled and ends on the day. */
    @Test
    fun rebuildsTheBurnUp() {
        val items = listOf(
            FlowItem(1, createdAt = "2026-03-12T09:00:00Z", closedAt = "2026-03-16T15:00:00Z"),
            FlowItem(2, createdAt = "2026-03-14T09:00:00Z"),
            FlowItem(3, createdAt = "2026-03-17T23:30:00Z", closedAt = "2026-03-18T08:00:00Z"),
            // Without a creation date an item is in no point.
            FlowItem(4, open = false, closedAt = "2026-03-13T08:00:00Z"),
        )
        assertEquals(
            listOf(
                point("2026-03-12", 1, 0), point("2026-03-13", 1, 0), point("2026-03-14", 2, 0), point("2026-03-15", 2, 0),
                point("2026-03-16", 1, 1), point("2026-03-17", 2, 1), point("2026-03-18", 1, 2),
            ),
            reconstructBurn(items, today),
        )
        assertEquals(3, reconstructBurn(items, today).last().scope)
        // 198 days in 10 points at most: a step of 19 days, and the day itself added at the end.
        val long = reconstructBurn(listOf(FlowItem(1, createdAt = "2025-09-01T09:00:00Z", closedAt = "2025-12-01T09:00:00Z"), FlowItem(2, createdAt = "2026-01-15T09:00:00Z")), today, 10)
        assertEquals(12, long.size)
        assertEquals(listOf(point("2025-09-01", 1, 0), point("2025-09-20", 1, 0)), long.take(2))
        assertEquals(listOf(point("2026-03-10", 1, 1), point("2026-03-18", 1, 1)), long.takeLast(2))
        // A release born on the day has one point; no creation date, no series.
        assertEquals(listOf(point("2026-03-18", 1, 0)), reconstructBurn(listOf(FlowItem(1, createdAt = "2026-03-18T07:00:00Z")), today))
        assertEquals(emptyList(), reconstructBurn(listOf(FlowItem(4, open = false, closedAt = "2026-03-13T08:00:00Z")), today))
    }

    /** forecast R19: a window of 365 days that ends on the due date or on a later date to show, the lines, the projection, the forecast lines, the marks; older history cut. */
    @Test
    fun drawsTheBurnUp() {
        fun points(vararg pairs: Pair<Double, Double>) = pairs.map { ChartPoint(it.first, it.second) }
        val chart = burnupChart(series, today, LocalDate(2026, 6, 30), LocalDate(2026, 4, 24))!!
        assertEquals(listOf(LocalDate(2025, 6, 30), LocalDate(2026, 6, 30)), listOf(chart.windowStart, chart.windowEnd))
        assertEquals(10 to 100.0, chart.yMax to chart.dueX)
        assertEquals(points(51.8 to 36.0, 59.5 to 25.2, 67.1 to 18.0, 71.5 to 10.8), chart.deliveredLine)
        assertEquals(points(51.8 to 14.4, 59.5 to 7.2, 67.1 to 3.6, 71.5 to 0.0), chart.scopeLine)
        assertEquals(points(71.5 to 10.8, 81.6 to 0.0) to LocalDate(2026, 4, 24), chart.projectionLine to chart.projectionDate)
        assertEquals(12, chart.months.size)
        assertEquals(listOf(LocalDate(2025, 7, 1) to 0.3, LocalDate(2026, 6, 1) to 92.1), listOf(chart.months.first(), chart.months.last()))
        assertTrue(chart.forecastLines.isEmpty())

        // A projection and a forecast after the due date push the right edge to the latest of them.
        val late = burnupChart(series, today, LocalDate(2026, 4, 10), LocalDate(2026, 5, 8), LocalDate(2026, 5, 1), LocalDate(2026, 5, 22))!!
        assertEquals(LocalDate(2026, 5, 22) to 88.5, late.windowEnd to late.dueX)
        assertEquals(
            listOf(ForecastLine("p50", LocalDate(2026, 5, 1), points(82.2 to 10.8, 94.2 to 0.0)), ForecastLine("p85", LocalDate(2026, 5, 22), points(82.2 to 10.8, 100.0 to 0.0))),
            late.forecastLines,
        )
        // Without any date to show, the window ends on the day; history before it starts from its value at the left edge.
        val cut = burnupChart(listOf(point("2025-01-06", 2, 0), point("2025-02-03", 3, 1)) + series, today)!!
        assertEquals(LocalDate(2025, 3, 18) to null, cut.windowStart to cut.dueX)
        assertEquals(ChartPoint(0.0, 32.4) to 5, cut.deliveredLine.first() to cut.deliveredLine.size)
        assertTrue(cut.projectionLine.isEmpty() && cut.projectionDate == null)
        // Nothing remaining: no projection, no forecast line. No point: no chart.
        val done = burnupChart(listOf(point("2026-02-02", 2, 1), point("2026-03-18", 0, 3)), today, LocalDate(2026, 4, 30), LocalDate(2026, 3, 20), LocalDate(2026, 3, 25), LocalDate(2026, 3, 27))!!
        assertTrue(done.projectionLine.isEmpty() && done.projectionDate == null && done.forecastLines.isEmpty())
        assertNull(burnupChart(emptyList(), today, LocalDate(2026, 4, 30)))
        // A release without scope keeps a scale.
        assertEquals(1, burnupChart(listOf(point("2026-03-18", 0, 0)), today)!!.yMax)
    }

    /** forecast R19: a forecast years away keeps the day and the last weeks in the window, with fewer marks of the months. */
    @Test
    fun keepsTodayInTheWindowOfAFarForecast() {
        val far = burnupChart(series, today, LocalDate(2026, 6, 30), p85 = LocalDate(2031, 3, 18))!!
        assertEquals(today.minus(90, DateTimeUnit.DAY) to LocalDate(2031, 3, 18), far.windowStart to far.windowEnd)
        assertEquals(ChartPoint(100.0, 0.0), far.forecastLines.single().line.last())
        // 1916 days: one mark every 6 months, from the first one.
        assertEquals(listOf(LocalDate(2026, 1, 1), LocalDate(2026, 7, 1), LocalDate(2027, 1, 1)), far.months.take(3).map { it.first })
        assertEquals(11, far.months.size)
        // Up to 275 days ahead, 365 days before the latest date hold today and its 90 days: the window keeps its size.
        val near = burnupChart(series, today, today.plus(275, DateTimeUnit.DAY))!!
        assertEquals(today.minus(90, DateTimeUnit.DAY), near.windowStart)
        assertEquals(365, near.windowStart.daysUntil(near.windowEnd))
    }

    /** forecast R20: six checks in order, each with what fails it, and "go" only when all pass. */
    @Test
    fun checksTheGoNoGo() {
        val nearFinal = listOf("integration", "delivered")
        val due = LocalDate(2026, 4, 30)
        fun results(gate: GoNoGo) = gate.checks.map { Triple(it.ok, it.count, it.items) }
        val closed = listOf(GateItem(1, open = false), GateItem(2, open = false, mustHave = true))
        val go = goNoGo(closed, closed, nearFinal, due, null)
        assertTrue(go.go)
        assertEquals(GateCheck.entries, go.checks.map { it.check })
        assertEquals(List(6) { Triple(true, null, emptyList<Long>()) }, results(go))
        // An early end is no slip; an open near-final item fails the first check only.
        val nearlyDone = goNoGo(listOf(GateItem(1, workflowState = "Integration")), emptyList(), nearFinal, due, -3)
        assertEquals(listOf(false, true, true, true, true, true), nearlyDone.checks.map { it.ok })
        assertEquals(1, nearlyDone.checks.first().count)
        assertFalse(nearlyDone.go)

        // Eight must-have items blocked by an open one, one item blocked by a request: six numbers listed at most.
        val blocker = GateItem(20)
        val release = (1L..8L).map { GateItem(it, workflowState = "ready", mustHave = true, blockedBy = listOf(20)) } + GateItem(9, requestBlockers = listOf(101))
        assertEquals(
            listOf(
                Triple(false, 9, emptyList()), Triple(false, null, (1L..6L).toList()), Triple(false, null, (1L..6L).toList()),
                Triple(false, 9, emptyList()), Triple(false, null, emptyList()), Triple(false, 6, emptyList()),
            ),
            results(goNoGo(release, release + blocker, nearFinal, null, 6)),
        )
        // A closed blocker and one the project does not hold block nothing; an open one does, even near-final.
        val others = listOf(GateItem(20, open = false), GateItem(21, workflowState = "delivered"))
        val blocked = listOf(GateItem(1, blockedBy = listOf(20)), GateItem(2, blockedBy = listOf(21)), GateItem(3, blockedBy = listOf(22)))
        assertEquals(listOf(2L), goNoGo(blocked, blocked + others, nearFinal, due, 0).checks[2].items)
    }

    /** forecast R20: a cached work item is read with its state, the must-have label, and every blocker its section lists, a lifted request included. */
    @Test
    fun readsTheCacheForTheGoNoGo() {
        val dependencies = parseProfile(
            """
            {"name": "example", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "g/p"},
             "dependencies": {
               "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
               "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "**blocking**",
               "openWord": "open", "developmentFinishedWord": "development finished", "closedWord": "closed", "help": "_Help._",
               "tableMarkers": {"start": "<!-- B:START -->", "end": "<!-- B:END -->"}, "syncMarker": "<!-- B:SYNC {ids} -->",
               "contextMarkers": {"start": "<!-- B:CONTEXT {id} -->", "end": "<!-- B:CONTEXT:END -->"},
               "steeringMarkers": {"start": "<!-- S:START -->", "end": "<!-- S:END -->"},
               "nearFinalStates": ["state::review"], "workflowStates": ["state::ready", "state::doing", "state::review"],
               "priorityScale": ["priority::1", "priority::2"], "releaseSuffix": " - m"}}
            """.trimIndent(),
        ).dependencies!!
        val section = "Goal\n\n## Blocked by\n\n| #7 | Tracker | - | - | **blocking** |\n| #103 | Request | - | - | **blocking** |\n| #106 | Request | - | - | lifted |"
        val items = listOf(
            WorkItem(1, "One", WorkItemState.OPEN, "", description = section, labels = listOf("State::Doing", "Scope::Must-Have")),
            WorkItem(2, "Two", WorkItemState.CLOSED, "", labels = listOf("scope::optional")),
        )
        val link = Regex("""https://gitlab\.example\.org/[^\s|]*/-/issues/(\d+)""")
        val requestLink = Regex("/issues/(\\d+)")
        assertEquals(
            listOf(GateItem(1, true, "state::doing", true, listOf(7), listOf(103, 106)), GateItem(2, false)),
            gateItems(items, dependencies, "scope::must-have", link, requestLink),
        )
        assertEquals(listOf(false, false), gateItems(items, dependencies, null, link, requestLink).map { it.mustHave })
    }
}
