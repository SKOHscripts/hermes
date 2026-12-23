package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.themes.ThemeRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReleasePlanTest {
    private val rules = ThemeRules(":", listOf("analysis", "ready", "doing", "review", "integration", "delivered"), listOf("integration", "delivered"), "blocked")

    private fun item(
        id: Long,
        release: String? = null,
        due: String? = null,
        state: String? = "analysis",
        priority: Int? = 2,
        importance: Importance? = null,
        themes: List<String> = emptyList(),
        blockedBy: List<Long> = emptyList(),
        open: Boolean = true,
    ) = PlanItem(id, open, state, priority = priority, importance = importance, themes = themes, blockedBy = blockedBy, release = release, releaseDue = due)

    /** work-queues R36: the open items come in the order to handle them, grouped by release then by leaf themes, each group at the place of its first item. */
    @Test
    fun groupsTheOpenItemsByReleaseAndTheme() {
        val plan = releasePlan(
            listOf(
                item(1, "1.2", priority = 1, themes = listOf("core", "core:api")),
                // A must-have item waits for #9, for #99 that was not read, and for #8, which is closed.
                item(2, "1.3", "2026-06-30", "review", importance = Importance.MUST_HAVE, blockedBy = listOf(9, 99, 8, 2)),
                item(3, "1.10", "2026-05-29", "ready"),
                item(4, "1.10", "2026-05-29", "review", themes = listOf("reports")),
                item(5, "1.2", priority = 1, importance = Importance.OPTIONAL),
                // "corex" goes on without the separator: it is no level under "core".
                item(6, priority = 3, themes = listOf("corex", "core")),
                item(7, "1.10", "2026-05-29", "ready", themes = listOf("reports")),
                item(8, "1.10", "2026-05-29", open = false),
                item(9, state = "doing", priority = 4, themes = listOf("ops", "reports", "ops:db", "ops")),
            ),
            rules, 1.0, "2026-03-18",
        )
        assertEquals(8, plan.total)
        // #9 takes the place of the must-have item it unblocks, and brings the items without release first.
        assertEquals(
            listOf(
                null to listOf(ThemeGroup(listOf("ops:db", "reports"), listOf(9)), ThemeGroup(listOf("core", "corex"), listOf(6))),
                "1.3" to listOf(ThemeGroup(emptyList(), listOf(2))),
                "1.10" to listOf(ThemeGroup(listOf("reports"), listOf(4, 7)), ThemeGroup(emptyList(), listOf(3))),
                "1.2" to listOf(ThemeGroup(listOf("core:api"), listOf(1)), ThemeGroup(emptyList(), listOf(5))),
            ),
            plan.releases.map { it.release to it.groups },
        )
        assertEquals(listOf(2, 1, 3, 2), plan.releases.map { it.count })
        assertEquals(mapOf(2L to listOf(9L, 99L)), plan.openBlockers.filterValues { it.isNotEmpty() })
        assertEquals(plan.releases.flatMap { release -> release.groups.flatMap { it.items } }.toSet(), plan.openBlockers.keys)

        assertEquals(ReleasePlan(0, emptyList(), emptyMap()), releasePlan(listOf(item(1, open = false)), rules, 1.0, "2026-03-18"))
        assertEquals(listOf("a:b", "c"), leafThemes(listOf("c", "a", "a:b", "c"), ":"))
    }

    /** work-queues R37: a dated release has its weeks left, its cumulative rate needed, and says when it is overdue or above the team throughput. */
    @Test
    fun weighsEachDatedRelease() {
        val items = listOf(
            item(1, "1.0", "2026-03-10"),
            item(2, "1.1", "2026-03-18"),
            item(3, "1.2", "2026-04-15T00:00:00Z", "review"),
            item(4, "1.2", "2026-04-15", "integration"),
            item(5, "1.3", "2026-04-15"),
            item(6, "1.4", "2026-04-01"),
            item(9, "2.0"),
            item(10),
            item(11, "2.1", "soon"),
            item(12, "1.2", "2026-04-15", open = false),
            item(13, "1.5", "2026-05-13", "delivered"),
        )
        data class Load(val release: String?, val due: String?, val count: Int, val remaining: Int, val weeksLeft: Double?, val overdue: Boolean, val rate: Double?, val above: Boolean)
        fun loads(throughput: Double) = releasePlan(items, rules, throughput, "2026-03-18").releases.map {
            Load(it.release, it.dueDate, it.count, it.remaining, it.weeksLeft, it.overdue, it.neededRate, it.aboveThroughput)
        }
        assertEquals(
            listOf(
                // Overdue: 8 days late, no rate.
                Load("1.0", "2026-03-10", 1, 1, -1.1, true, null, true),
                // Due today: no week left, no rate, not overdue yet.
                Load("1.1", "2026-03-18", 1, 1, 0.0, false, null, false),
                // What is left of the three releases due before it, in 2 weeks.
                Load("1.4", "2026-04-01", 1, 1, 2.0, false, 1.5, true),
                // A near-final item is open and not left to do; a rate equal to the throughput is not above it.
                Load("1.2", "2026-04-15", 2, 1, 4.0, false, 1.0, false),
                // Due the same day and listed after: it counts the one before; 1.25 goes to the even digit.
                Load("1.3", "2026-04-15", 1, 1, 4.0, false, 1.2, true),
                Load("1.5", "2026-05-13", 1, 0, 8.0, false, 0.6, false),
                Load("2.0", null, 1, 1, null, false, null, false),
                // A due date that is not a real day is none.
                Load("2.1", null, 1, 1, null, false, null, false),
                Load(null, null, 1, 1, null, false, null, false),
            ),
            loads(1.0),
        )
        // A team without throughput: every rate above 0 is above it, and a rate of 0 is not.
        assertEquals(listOf(true, false, true, true, true, true, false, false, false), loads(0.0).map { it.above })
        val done = releasePlan(listOf(item(1, "1.0", "2026-04-15", "delivered")), rules, 0.0, "2026-03-18").releases.single()
        assertEquals(listOf(0.0, false), listOf(done.neededRate, done.aboveThroughput))
        assertFailsWith<IllegalArgumentException> { releasePlan(items, rules, 1.0, "soon") }
    }
}
