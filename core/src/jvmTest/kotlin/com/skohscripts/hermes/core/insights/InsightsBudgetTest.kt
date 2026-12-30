package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class InsightsBudgetTest {
    /** insights R18: the facts of 10 trackers and 50,000 work items, 5,000 of them open in chains of 10, are found in under 2 s. */
    @Test
    fun readsTenTrackersInTime() {
        val profile = parseProfile(PROFILE)
        val link = Regex("/-/issues/(\\d+)")
        val request = Regex("requests\\.example\\.org/issues/(\\d+)")
        val trackers = (0..9).map { tracker ->
            (1L..5000L).map { number ->
                val open = number <= 500
                WorkItem(
                    number, "Work $number of the tracker ${tracker / 2}", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://tracker.example/$tracker/$number",
                    "A text of some length. ".repeat(20) + if (number % 10 == 1L) "" else "\n\n## Blocked by\n\n- #${number - 1}\n",
                    listOf("state::ready", "theme: a"), createdAt = "2026-12-0${1 + tracker % 2}T08:00:00Z", closedAt = "2026-12-20T08:00:00Z".takeIf { !open },
                )
            }
        }
        val (found, time) = measureTimedValue { facts(trackers.flatMapIndexed { index, items -> insightItems(items, profile, "t$index", link, request) }, TODAY) }
        assertEquals(500, found.size)
        assertEquals(setOf(9), found.map { it.figure }.toSet())
        assertTrue(time < 2.seconds, "found in $time")
    }

    /** insights R6, R18: K5 to K8 are replayed over ten years of 10 trackers and 50,000 work items of 200 themes, then computed, and K10 in each tracker, in under 60 s. */
    @Test
    fun replaysTenTrackersInTime() {
        val day = LocalDate(2026, 12, 28)
        val items = (0 until 50_000).map { number ->
            val before = 1 + number * 7 % 3_650
            val open = number % 9 == 0
            val item = WorkItem(
                number.toLong(), "Work $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", author = "person ${number % 50}",
                createdAt = "${day.minus(before, DateTimeUnit.DAY)}T08:00:00Z", closedAt = "${day.minus(before - minOf(before, number % 200), DateTimeUnit.DAY)}T08:00:00Z".takeIf { !open },
            )
            InsightItem(ItemRef("t${number % 10}", item.number), item, subjects = listOf("theme ${number % 200}", "type ${number % 5}").map { InsightSubject(it, it, it, true) })
        }
        val (cases, time) = measureTimedValue {
            trends(items, day, publicWorth.keys)
            // The end of November, for K10 to have its say.
            val paces = items.groupBy { it.ref.tracker }.values.map(::Pace).flatMap { it.drop(LocalDate(2026, 11, 20)); it.replays(day) }
            trendReplays(items, day, publicWorth.keys - InsightKind.K10) + (InsightKind.K10 to paces)
        }
        assertTrue(cases.values.all { it.isNotEmpty() }, "$cases")
        assertTrue(time < 60.seconds, "found in $time")
        println("K5 to K8 and K10 over 50,000 work items: $time")
    }
}
