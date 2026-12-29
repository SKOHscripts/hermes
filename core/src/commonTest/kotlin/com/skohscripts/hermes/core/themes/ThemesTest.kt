package com.skohscripts.hermes.core.themes

import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.onCommonScale
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.product.planKey
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.PlanSource
import com.skohscripts.hermes.core.queues.QueueRules
import kotlin.test.Test
import kotlin.test.assertEquals

class ThemesTest {
    private val rules = ThemeRules(":", listOf("ready", "doing", "review", "blocked"), listOf("review"), "blocked")

    private val items = listOf(
        PlanItem(1, workflowState = "Doing", priority = 2, importance = Importance.MUST_HAVE, themes = listOf("billing")),
        PlanItem(2, priority = 1, importance = Importance.OPTIONAL, themes = listOf("billing", "billing:invoices")),
        PlanItem(3, workflowState = "review", priority = 1, themes = listOf("billing")),
        PlanItem(4, open = false, themes = listOf("billing")),
        PlanItem(5, workflowState = "ready", priority = 1, importance = Importance.MUST_HAVE, themes = listOf("billing", "billing:invoices")),
        PlanItem(6, open = false, themes = listOf("ops")),
        PlanItem(7, workflowState = "ready"),
        PlanItem(8, open = false),
        // In the blocked state: neither without state nor on its way.
        PlanItem(9, workflowState = "blocked", blocked = true, priority = 3, themes = listOf("billing")),
    )

    /** themes R1: every theme an item bears, by name, with its place in the tree; a known theme without item makes its parent one that has children. */
    @Test
    fun placesTheThemesInTheirTree() {
        val rows = themesOverview(items, rules, known = listOf("ops:alerts"))
        assertEquals(listOf("billing", "billing:invoices", "ops"), rows.map { it.name })
        assertEquals(listOf("billing", "invoices", "ops"), rows.map { it.shortName })
        assertEquals(listOf(0, 1, 0), rows.map { it.depth })
        assertEquals(listOf(null, "billing", null), rows.map { it.parent })
        assertEquals(listOf(true, false, true), rows.map { it.hasChildren })
        assertEquals(listOf(true, false, false), themesOverview(items, rules).map { it.hasChildren })
        // The open items by importance, then priority; the closed ones apart.
        assertEquals(listOf(5L, 1L, 3L, 9L, 2L), rows[0].openItems)
        assertEquals(listOf(4L), rows[0].closedItems)
        assertEquals(emptyList(), themesOverview(listOf(PlanItem(1), PlanItem(2, open = false)), rules))
        // Another separator, and a theme borne twice counts once.
        val slashed = themesOverview(listOf(PlanItem(1, themes = listOf("a/b", "a/b", "a"))), rules.copy(separator = "/"))
        assertEquals(listOf(Triple("a", null, 1), Triple("a/b", "a", 1)), slashed.map { Triple(it.name, it.parent, it.figures.total) })
    }

    /** themes R2: the counts of a theme, its closed share and its progress, where a closed item counts 1, an open one the rank of its state, and none without state or blocked; no item is without state when the profile names none. */
    @Test
    fun weighsTheProgressOfATheme() {
        val billing = themesOverview(items, rules).first()
        // 1 closed; doing 2/5, review 3/5, ready 1/5; none for the two others: 2.2 of 6.
        assertEquals(ThemeFigures(6, 5, 1, 2, 1, 37, 17, billing.figures.byState), billing.figures)
        assertEquals(1, billing.withoutState)
        val ops = themesOverview(items, rules).last()
        assertEquals(ThemeFigures(1, 0, 1, 0, 0, 100, 100, emptyList()), ops.figures)
        assertEquals(0, ops.withoutState)
        val unnamed = themesOverview(items, rules.copy(workflowStates = emptyList())).first()
        assertEquals(0 to ThemeFigures(6, 5, 1, 2, 1, 17, 17, emptyList()), unnamed.withoutState to unnamed.figures)
    }

    /** product R14: where an item without state is one that is ready, no theme says how many lack a state, and the figures stay. */
    @Test
    fun asksForNoState() {
        val ready = rules.copy(asksForState = false)
        assertEquals(listOf(0, 0, 0), themesOverview(items, ready).map { it.withoutState })
        assertEquals(themesOverview(items, rules).map { it.figures }, themesOverview(items, ready).map { it.figures })
        assertEquals(emptyList(), themeReport(items, "billing", ready).withoutState)
    }

    /** themes R3: the open items of a theme by workflow state, in the order of the workflow, only the states that have some, the near-final ones marked. */
    @Test
    fun countsTheOpenItemsByState() {
        val billing = themesOverview(items, rules).first()
        assertEquals(listOf(StateCount("ready", 1, false), StateCount("doing", 1, false), StateCount("review", 1, true), StateCount("blocked", 1, false)), billing.figures.byState)
        assertEquals(listOf(StateCount("ready", 1, false)), themesOverview(items, rules)[1].figures.byState)
    }

    /** product R64: the report of a subject over several trackers counts each work item once, by the workflow of its own tracker: the progress is that of all of them, not the mean; the order is one, a state counting by the share of its workflow, a blocker of the other tracker before what it holds. */
    @Test
    fun reportsTheWorkItemsOfSeveralTrackers() {
        val short = ThemeRules("/", listOf("todo", "wip"), emptyList())
        val app = listOf(PlanItem(1, workflowState = "doing", priority = 2, themes = listOf("search")), PlanItem(2, open = false, themes = listOf("search")), PlanItem(3, workflowState = "ready", themes = listOf("ops")))
        // Two labels of the subject on one work item, one closed without being done, and one that the third of app waits for.
        val lib = listOf(
            PlanItem(1, workflowState = "wip", priority = 2, themes = listOf("find", "lookup")), PlanItem(2, workflowState = "todo", priority = 3, themes = listOf("find")),
            PlanItem(3, open = false, notDelivered = true, themes = listOf("find")), PlanItem(4, priority = 2, themes = listOf("find")),
        )
        val sources = onCommonScale(listOf(PlanSource(app + PlanItem(4, workflowState = "ready", priority = 1, themes = listOf("search"), blockedElsewhere = listOf(FarItem("", ref = ItemRef("lib", 2)))), QueueRules(), ":", name = "app"), PlanSource(lib, QueueRules(), "/", name = "lib")))
        val report = subjectReport(sources.flatMap { it.items }, "search", { if (placeOf(it.id) == 0) rules else short }) { item -> item.themes.any { it in listOf("search", "find", "lookup") } }
        // app: closed 1, doing 2/5, ready 1/5; lib: wip 2/3, todo 1/3, none 0: 2.6 of 6.
        val figures = report.figures
        assertEquals(listOf(6, 5, 1, 43, 17), listOf(figures.total, figures.open, figures.closed, figures.progress, figures.closedPercent))
        assertEquals(listOf("ready 1", "doing 1", "todo 1", "wip 1"), figures.byState.map { "${it.state} ${it.count}" })
        // lib#2 takes the priority of app#4, which waits for it; then, at one priority, wip is 2/3 of its way and doing 2/5.
        assertEquals(listOf("1#2", "0#4", "1#1", "0#1", "1#4"), report.openItems.map { "${placeOf(it)}#${numberOf(it)}" })
        assertEquals(1 to listOf(planKey(1, 2)), report.blockedCount to report.openBlockers[4L])
        assertEquals(listOf(planKey(1, 4)), report.withoutState)
        // The row of the same work items has the same figures.
        val own = sources.flatMap { it.items }.filter { item -> item.themes.any { it != "ops" } }
        assertEquals(figures to 1, themeRow("search", own) { if (placeOf(it.id) == 0) rules else short }.let { it.figures to it.withoutState })
    }

    /** themes R5: the open items that bear no theme. */
    @Test
    fun findsTheItemsWithoutTheme() {
        assertEquals(listOf(7L), itemsWithoutTheme(items).map { it.id })
        assertEquals(emptyList(), itemsWithoutTheme(items.filter { it.themes.isNotEmpty() }))
    }

    /** themes R6: the report of a theme holds the items that bear exactly it, its stateless and blocked items, and is empty for a theme no item bears. */
    @Test
    fun reportsOneTheme() {
        val all = items + listOf(
            PlanItem(10, workflowState = "doing", themes = listOf("billing"), blockedBy = listOf(11, 4, 99, 10)),
            PlanItem(11, workflowState = "ready"),
            PlanItem(12, themes = listOf("billing"), blockedBy = listOf(3), requestBlockers = listOf(4321)),
        )
        val report = themeReport(all, "billing", rules)
        assertEquals(8, report.figures.total)
        assertEquals(listOf(4L), report.closedItems)
        assertEquals(setOf(1L, 2L, 3L, 5L, 9L, 10L, 12L), report.openItems.toSet())
        // 9 is blocked, not stateless.
        assertEquals(listOf(2L, 12L), report.withoutState.sorted())
        // 10 waits for an open item and for one the cache does not hold; a closed one, a nearly done one and itself hold nothing.
        assertEquals(listOf(11L, 99L), report.openBlockers[10])
        // 12 waits for a request only: its blocker among the work items is nearly done.
        assertEquals(emptyList(), report.openBlockers[12])
        assertEquals(2, report.blockedCount)
        assertEquals(listOf(5L, 2L), themeReport(all, "billing:invoices", rules).openItems)
        val unknown = themeReport(all, "nowhere", rules)
        assertEquals(ThemeFigures(0, 0, 0, 0, 0, 0, 0, emptyList()), unknown.figures)
        assertEquals(emptyList(), unknown.openItems + unknown.closedItems + unknown.withoutState)
    }

    /** themes R7: the order to handle the open items: importance, release, priority, a blocker before what it unblocks with its urgency, then the most advanced state. */
    @Test
    fun ordersTheOpenItemsOfATheme() {
        fun order(vararg items: PlanItem) = themeReport(items.toList(), "t", rules).openItems
        val t = listOf("t")
        // Importance first: must-have, none, optional.
        assertEquals(listOf(2L, 3L, 1L), order(PlanItem(1, importance = Importance.OPTIONAL, priority = 1, themes = t), PlanItem(2, importance = Importance.MUST_HAVE, priority = 4, themes = t), PlanItem(3, themes = t)))
        // Then the release: the nearest due date, then the version number, an undated release after, none last.
        assertEquals(
            listOf(4L, 3L, 5L, 2L, 1L),
            order(
                PlanItem(1, priority = 1, themes = t), PlanItem(2, themes = t, release = "v1.10"), PlanItem(3, themes = t, release = "v2.0", releaseDue = "2026-06-30"),
                PlanItem(4, themes = t, release = "v3.0", releaseDue = "2026-04-30T00:00:00Z"), PlanItem(5, themes = t, release = "v1.9"),
            ),
        )
        // Then the priority, an item without one last, then the number.
        assertEquals(listOf(3L, 1L, 2L, 4L), order(PlanItem(1, priority = 2, themes = t), PlanItem(2, themes = t), PlanItem(3, priority = 1, themes = t), PlanItem(4, themes = t)))
        // A blocker outside the theme lends nothing to list, but the one inside takes the urgency of what it unblocks and comes before it.
        assertEquals(
            listOf(3L, 1L, 2L),
            order(
                PlanItem(1, importance = Importance.MUST_HAVE, themes = t, blockedBy = listOf(3, 9)), PlanItem(2, priority = 1, themes = t),
                PlanItem(3, importance = Importance.OPTIONAL, themes = t), PlanItem(9, priority = 1),
            ),
        )
        // At equal urgency: the most advanced state first, then no state and the blocked state, the nearly done last.
        assertEquals(
            listOf(2L, 1L, 4L, 5L, 3L),
            order(
                PlanItem(1, workflowState = "ready", themes = t), PlanItem(2, workflowState = "doing", themes = t), PlanItem(3, workflowState = "review", themes = t),
                PlanItem(4, themes = t), PlanItem(5, workflowState = "blocked", themes = t),
            ),
        )
        // A cycle keeps every item, each with its own urgency.
        assertEquals(listOf(2L, 1L), order(PlanItem(1, priority = 2, themes = t, blockedBy = listOf(2)), PlanItem(2, priority = 1, themes = t, blockedBy = listOf(1))))
    }
}
