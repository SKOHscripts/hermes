package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.deliveryTime
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.reconstructBurn
import com.skohscripts.hermes.core.forecast.releaseReadiness
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.report.reportPeriodStats
import com.skohscripts.hermes.core.report.reportWindow
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.core.themes.themeReport
import com.skohscripts.hermes.core.themes.themesOverview
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ProductItemsTest {
    private val today = LocalDate.parse("2026-03-18")

    /** An item of the release 1.0, created on 2 March, closed on [closed] when there is a day. */
    private fun item(number: Long, closed: String? = null, notDelivered: Boolean = false, vararg labels: String) = WorkItem(
        number, "Item $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels.toList(), milestone = "1.0",
        createdAt = "2026-03-02T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" }, notDelivered = notDelivered,
    )

    /** product R11: a moved work item is measured once, as the one it became with its day of creation; one still open, or gone outside, stays. */
    @Test
    fun countsAMovedItemOnce() {
        val lib = "https://gitlab.example.org/group/lib/-/issues/7"
        val references = References(listOf(Place("lib", "https://gitlab.example.org", "group/lib", false)))
        val before = listOf(item(1), item(2, "2026-03-06"))
        val items = before + item(3, "2026-03-16")
        val moves = mapOf(1L to lib, 2L to "https://gitlab.example.org/group/tool/-/issues/1", 3L to lib)
        val moved = movedAway(items, moves, references)
        assertEquals(setOf(3L), moved.keys)
        fun measures(items: List<WorkItem>) = flowItems(items, emptyList()).let { flow ->
            val row = releaseReadiness(flow, emptyList(), emptyList(), emptyList(), today, 1.0).single()
            listOf(teamThroughput(flow, emptyList(), "$today").perWeek, deliveryTime(flow), row.open, row.closed, row.progressPercent, reconstructBurn(flow, today))
        }
        assertEquals(measures(before), measures(items.filter { it.number !in moved }))
        assertEquals(listOf(2L), reportWindow(items.filter { it.number !in moved }, today, days = 17).closed.map { it.number })
    }

    /** product R12: a work item closed without being done is in no throughput, duration, release, burn-up nor figure of a theme, and blocks nothing; the report counts it closed, without its duration. */
    @Test
    fun countsNoDeliveryForNotPlanned() {
        val done = listOf(item(1), item(2, "2026-03-06"))
        val items = done + item(3, "2026-03-16", notDelivered = true)
        fun measures(items: List<WorkItem>) = flowItems(items, emptyList()).let { flow ->
            val row = releaseReadiness(flow, emptyList(), emptyList(), emptyList(), today, 1.0).single()
            listOf(teamThroughput(flow, emptyList(), "$today").perWeek, deliveryTime(flow), row.open, row.closed, row.progressPercent, reconstructBurn(flow, today))
        }
        assertEquals(measures(done), measures(items))

        // The first item waits for the third one: closed, even without being done, it blocks nothing.
        fun plan(items: List<WorkItem>) = items.map { PlanItem(it.number, it.state == WorkItemState.OPEN, themes = listOf("core"), blockedBy = if (it.number == 1L) listOf(3) else emptyList(), notDelivered = it.notDelivered) }
        val rules = ThemeRules(":", emptyList(), emptyList())
        assertEquals(themesOverview(plan(done), rules), themesOverview(plan(items), rules))
        assertEquals(themeReport(plan(done), "core", rules).figures, themeReport(plan(items), "core", rules).figures)
        assertEquals(1 to 0, themeReport(plan(done), "core", rules).blockedCount to themeReport(plan(items), "core", rules).blockedCount)
        assertEquals(listOf(2L), themeReport(plan(items), "core", rules).closedItems)
        // A theme that only such an item bears stays listed, at zero.
        assertEquals(listOf("core" to 0), themesOverview(plan(items.takeLast(1)), rules).map { it.name to it.figures.total })

        val window = reportWindow(items, today, days = 17)
        val stats = reportPeriodStats(items, window, emptyList())
        assertEquals(listOf(3L, 2L), window.closed.map { it.number })
        assertEquals(1, stats.leadTimeCount)
        assertEquals(4.0, stats.indicators.single { it.key == "lead" }.value)
    }
}
