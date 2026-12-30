package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.backlog.StateDuration
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class TeamFlowTest {
    private val today = LocalDate(2026, 3, 18)
    private val nearFinal = listOf("delivered")

    private fun closed(id: Long, created: String?, closed: String?) = FlowItem(id, open = false, createdAt = created, closedAt = closed)

    /** forecast R21: the days from creation to closing of the closed dated items, their 85th percentile between two values, the median, the share within a horizon; no sample, no time. */
    @Test
    fun measuresTheDeliveryTime() {
        val items = listOf(
            closed(1, "2026-01-05T09:00:00Z", "2026-01-07T21:00:00Z"),
            closed(2, "2026-01-05T09:00:00Z", "2026-01-19T09:00:00Z"),
            // An offset is read as the same instant: three days.
            closed(3, "2026-02-02T11:00:00+02:00", "2026-02-05T09:00:00.000Z"),
            closed(4, "2026-02-10T09:00:00Z", "2026-03-12T15:00:00Z"),
            // Left out: open, without one of its dates, closed before its creation, a text that is no date.
            FlowItem(5, createdAt = "2026-03-01T09:00:00Z", closedAt = "2026-03-02T09:00:00Z"),
            closed(6, "2026-03-01T09:00:00Z", null),
            closed(7, null, "2026-03-02T09:00:00Z"),
            closed(8, "2026-03-05T09:00:00Z", "2026-03-02T09:00:00Z"),
            closed(9, "yesterday", "2026-03-02T09:00:00Z"),
        )
        // 2.5, 3, 14 and 30.25 days: the rank 0.85 × 3 falls between the last two.
        assertEquals(DeliveryTime(4, 85, 22.9, 8.5), deliveryTime(items))
        assertEquals(DeliveryTime(4, 85, 22.9, 8.5, 10, 50), deliveryTime(items, horizonDays = 10))
        assertEquals(DeliveryTime(4, 50, 8.5, 8.5, 3, 50), deliveryTime(items, 0.5, 3))
        assertEquals(DeliveryTime(1, 85, 2.5, 2.5), deliveryTime(items.take(1)))
        // 2.5 and 14 days: a median of 8.25, the half going to the even digit.
        assertEquals(8.2, deliveryTime(items.take(2)).medianDays)
        assertEquals(DeliveryTime(0, 85, horizonDays = 10), deliveryTime(items.drop(4), horizonDays = 10))
    }

    /** forecast R22: per state in the order of the workflow, the count, the median and the oldest age of the open items that have their entry day; the highest median above 0 is the bottleneck. */
    @Test
    fun findsTheBottlenecks() {
        val states = listOf("analysis", "ready", "doing", "review", "delivered")
        fun item(id: Long, state: String?, since: String?, open: Boolean = true) = FlowItem(id, open, workflowState = state, stateSince = since)
        val items = listOf(
            item(1, "review", "2026-03-04"), item(2, "review", "2026-02-16T08:00:00Z"), item(3, "analysis", "2026-03-11"), item(4, "doing", "2026-03-16"),
            item(5, "doing", "2026-03-14"), item(6, "Review", "2026-03-17"), item(7, "delivered", "2026-01-30"),
            // Left out: closed, without state, without entry day.
            item(8, "review", "2026-01-01", open = false), item(9, null, "2026-01-01"), item(10, "ready", null),
        )
        assertEquals(
            listOf(
                Bottleneck("analysis", 1, 7.0, 7, 3, false), Bottleneck("doing", 2, 3.0, 4, 5, false),
                Bottleneck("review", 3, 14.0, 30, 2, false), Bottleneck("delivered", 1, 47.0, 47, 7, true, bottleneck = true),
            ),
            stateBottlenecks(items, states, nearFinal, today),
        )
        // The same median twice: both are tagged. Ages of 0: none is.
        assertEquals(listOf(true, true), stateBottlenecks(listOf(item(1, "ready", "2026-03-13"), item(2, "doing", "2026-03-13")), states, nearFinal, today).map { it.bottleneck })
        assertEquals(listOf(Bottleneck("ready", 1, 0.0, 0, 1, false)), stateBottlenecks(listOf(item(1, "ready", "2026-03-18")), states, nearFinal, today))
        assertEquals(emptyList(), stateBottlenecks(listOf(item(10, "ready", null)), states, nearFinal, today))
    }

    /** forecast R23: the open upstream items by age since their entry day, or their creation, the oldest listed first, each rated against the two thresholds of the delivery time, and the counts of them all. */
    @Test
    fun ratesTheStuckItems() {
        fun item(id: Long, state: String?, since: String? = null, created: String? = null, open: Boolean = true, release: String? = null) =
            FlowItem(id, open, workflowState = state, stateSince = since, createdAt = created, release = release)
        val items = listOf(
            item(1, "review", "2026-01-20", created = "2025-06-01T08:00:00Z", release = "1.4"), item(2, "doing", "2026-03-06"), item(3, "analysis", created = "2026-02-25T10:00:00Z"),
            item(6, "ready", "2026-03-17"), item(9, "ready", "2026-03-08"),
            // Left out: near-final, without state, closed, without any day.
            item(4, "Delivered", "2025-12-01"), item(5, null, created = "2025-11-01T10:00:00Z"), item(7, "ready", "2025-10-01", open = false), item(8, "ready"),
        )
        val stuck = stuckItems(items, nearFinal, today, 10.0, 30.0)
        assertEquals(
            listOf(
                StuckItem(1, "review", "1.4", 57, AgeLevel.BEYOND_P85), StuckItem(3, "analysis", null, 21, AgeLevel.BEYOND_MEDIAN), StuckItem(2, "doing", null, 12, AgeLevel.BEYOND_MEDIAN),
                // An age equal to a threshold is not beyond it.
                StuckItem(9, "ready", null, 10, AgeLevel.WITHIN_BOUNDS), StuckItem(6, "ready", null, 1, AgeLevel.WITHIN_BOUNDS),
            ),
            stuck.rows,
        )
        assertEquals(mapOf(AgeLevel.UNUSUAL to 0, AgeLevel.BEYOND_P85 to 1, AgeLevel.BEYOND_MEDIAN to 2, AgeLevel.WITHIN_BOUNDS to 2) to 5, stuck.counts to stuck.total)
        // The counts cover every item, whatever the number listed.
        val two = stuckItems(items, nearFinal, today, 10.0, 30.0, 2)
        assertEquals(Triple(listOf(1L, 3L), stuck.counts, 5), Triple(two.rows.map { it.item }, two.counts, two.total))
        assertEquals(listOf(0, 0, 3, 2), stuckItems(items, nearFinal, today, 10.0, null).counts.values.toList())
        assertEquals(listOf(0, 0, 0, 5), stuckItems(items, nearFinal, today, null, null).counts.values.toList())
    }

    /**
     * forecast R23: an age is judged beside the past stays in its state, the closings there included, from 20 of them on; with fewer, or without the
     * day the item entered its state, beside the delivery time. The furthest level comes first, a younger one before an older one.
     */
    @Test
    fun judgesAnAgeByItsState() {
        fun item(id: Long, state: String?, since: String?, closed: String? = null) = FlowItem(id, closed == null, closed, state, since, createdAt = "2026-01-10T08:00:00Z")
        // 1 to 18 days, then two work items closed in the state after 19 and 20 days.
        val left = (1..18).map { StateDuration("doing", it) }
        val closed = listOf(item(101, "Doing", "2026-02-01", "2026-02-20T08:00:00Z"), item(102, "doing", "2026-02-01", "2026-02-21T08:00:00Z"))
        val doing = UsualStay(20, 0, median = 10, p85 = 17, p90 = 18)
        // Not counted: a stay of 0 days, one that ended too long ago, one without its first day or its state, and a state of 19 stays.
        val rest = listOf(item(103, "doing", "2026-02-01", "2026-02-01T08:00:00Z"), item(104, "doing", "2024-05-01", "2024-06-01T08:00:00Z"), item(105, "doing", null, "2026-02-01T08:00:00Z"), item(106, null, "2026-01-01", "2026-02-01T08:00:00Z"))
        val usual = usualStays(left + StateDuration("doing", 0) + (1..19).map { StateDuration("ready", it) }, closed + rest, today)
        assertEquals(mapOf("doing" to doing), usual)
        assertEquals(emptyMap(), usualStays(left, closed.take(1), today))
        assertEquals(
            listOf(AgeLevel.WITHIN_BOUNDS, AgeLevel.BEYOND_MEDIAN, AgeLevel.BEYOND_MEDIAN, AgeLevel.BEYOND_P85, AgeLevel.UNUSUAL),
            listOf(10, 11, 17, 18, 19).map(doing::level),
        )
        val stuck = stuckItems(listOf(item(1, "ready", "2026-02-06"), item(2, "DOING", "2026-02-27"), item(3, "doing", null), item(4, "doing", "2026-03-08")), nearFinal, today, 10.0, 30.0, usual = usual)
        assertEquals(
            listOf(
                StuckItem(2, "DOING", null, 19, AgeLevel.UNUSUAL, doing), StuckItem(3, "doing", null, 67, AgeLevel.BEYOND_P85), StuckItem(1, "ready", null, 40, AgeLevel.BEYOND_P85),
                StuckItem(4, "doing", null, 10, AgeLevel.WITHIN_BOUNDS, doing),
            ),
            stuck.rows,
        )
        assertEquals(listOf(1, 2, 0, 1), stuck.counts.values.toList())
    }

    /**
     * forecast R23: a stay that goes on counts up to today, as one that lasts longer, and gives no past stay; when too many go on, there is no day by
     * which 9 in 10 are over, and nothing is unusually long.
     */
    @Test
    fun countsTheStaysThatGoOn() {
        fun open(id: Long, since: String?) = FlowItem(id, true, workflowState = "Doing", stateSince = since)
        val left = (1..20).map { StateDuration("doing", it) }
        // Those of 40 days lengthen every share; that of 5 days counts among those there up to day 5; those of today and of an unknown day do not count.
        val going = listOf(open(1, "2026-02-06"), open(2, "2026-02-06"), open(3, "2026-03-13"), open(4, "2026-03-18"), open(5, null))
        assertEquals(mapOf("doing" to UsualStay(20, 3, median = 12, p85 = 19, p90 = 20)), usualStays(left, going, today))
        val many = usualStays(left, (1L..4).map { open(it, "2026-02-06") }, today).getValue("doing")
        assertEquals(UsualStay(20, 4, median = 12, p85 = null, p90 = null), many)
        assertEquals(listOf(AgeLevel.WITHIN_BOUNDS, AgeLevel.BEYOND_MEDIAN), listOf(12, 400).map(many::level))
        assertEquals(emptyMap(), usualStays(left.drop(1), going, today))
        // Half of the stays go on: no day at all.
        val none = usualStays(left, (1L..30).map { open(it, "2026-02-06") }, today).getValue("doing")
        assertEquals(UsualStay(20, 30, null, null, null) to AgeLevel.WITHIN_BOUNDS, none to none.level(400))
    }
}
