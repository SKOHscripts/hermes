package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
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
}
