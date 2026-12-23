package com.skohscripts.hermes.core.dependencies

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Invented themes and workflow states, so that nothing here assumes a real tracker or instance. */
class DependencyPanelsTest {
    private val nearFinal = listOf("flow::testing")

    private fun order(items: List<DependencyItem>, themes: Map<Long, List<String>>) = themeDependencyOrder(items, themes, nearFinal)

    private fun open(id: Long, vararg blockedBy: Long, release: String? = null, requests: List<Long> = emptyList(), lifted: List<Long> = emptyList()) =
        DependencyItem(id, open = true, blockedBy = blockedBy.toList(), requestBlockers = requests, liftedRequests = lifted, release = release)

    /**
     * dependencies R33: an open item that waits counts once per theme, each blocker once per theme of its own, and each
     * theme of the blocker blocks each other theme of the item, once; lifted blockers, closed items and the item itself add nothing.
     */
    @Test
    fun readsTheDependenciesBetweenThemes() {
        val items = listOf(
            open(1, 2, 3, 9, 1),
            open(2),
            DependencyItem(3, open = true, labels = listOf("FLOW::Testing")),
            open(4, 2),
            DependencyItem(5, open = false, blockedBy = listOf(2)),
            open(6, 7),
            open(7),
        )
        val themes = mapOf(1L to listOf("billing", "billing:invoices"), 2L to listOf("accounts", "billing"), 4L to listOf("billing"), 5L to listOf("search"), 6L to listOf("search"), 7L to listOf("search"))
        val result = order(items, themes)
        // #1 waits for #2 and the unread #9, #4 for #2, #6 for #7 of its own theme; #3 is lifted and #5 closed.
        assertEquals(mapOf("billing" to 2, "billing:invoices" to 1, "search" to 1), result.blockedCount)
        assertEquals(mapOf("accounts" to 2, "billing" to 2, "search" to 1), result.blockingCount)
        assertEquals(
            listOf(ThemeEdge("accounts", "billing"), ThemeEdge("accounts", "billing:invoices"), ThemeEdge("billing", "billing:invoices")),
            result.edges,
        )
        assertTrue(result.hasDependencies)

        // A dependency inside one theme counts its items and gives no dependency between themes.
        val inside = order(listOf(open(6, 7), open(7)), themes)
        assertEquals(mapOf("search" to 1), inside.blockedCount)
        assertFalse(inside.hasDependencies)
        assertEquals(emptyList(), inside.order)
    }

    /**
     * dependencies R34: blockers first, the theme that blocks more themes before the others, then by name; the themes
     * of a cycle are reported apart, and those a cycle blocks are ordered with the others.
     */
    @Test
    fun ordersTheThemesBlockersFirst() {
        fun themed(vararg pairs: Pair<Long, String>) = pairs.associate { it.first to listOf(it.second) }
        // "delta" blocks two themes and "epsilon" one: delta first, then epsilon, then those they free, by name.
        val wide = order(
            listOf(open(1, 4), open(2, 4), open(3, 5), open(4), open(5)),
            themed(1L to "beta", 2L to "alpha", 3L to "gamma", 4L to "delta", 5L to "epsilon"),
        )
        assertEquals(listOf("delta", "epsilon", "alpha", "beta", "gamma"), wide.order)
        assertEquals(emptyList(), wide.cycles)

        // A chain: a theme comes once every theme that blocks it has come.
        val chain = order(listOf(open(1, 2), open(2, 3), open(3)), themed(1L to "alpha", 2L to "beta", 3L to "gamma"))
        assertEquals(listOf("gamma", "beta", "alpha"), chain.order)

        // "alpha" and "beta" block each other; "zeta" blocks the cycle, "gamma" waits for it and "delta" for "gamma".
        val cycle = order(
            listOf(open(1, 2, 6), open(2, 1), open(3, 1), open(4, 3), open(6)),
            themed(1L to "alpha", 2L to "beta", 3L to "gamma", 4L to "delta", 6L to "zeta"),
        )
        assertEquals(listOf("alpha", "beta"), cycle.cycles)
        assertEquals(listOf("zeta", "gamma", "delta"), cycle.order)
        assertTrue(ThemeEdge("alpha", "gamma") in cycle.edges)

        // Without any dependency, nothing is ordered.
        val none = order(listOf(open(1), open(2)), themed(1L to "alpha", 2L to "beta"))
        assertEquals(ThemeOrder(emptyList(), emptyList(), emptyList(), emptyMap(), emptyMap()), none)
    }

    /**
     * dependencies R35: the open items that declare a blocker, by number, with what still blocks and what is lifted, in
     * the order declared; a request not lifted is enough to keep the item blocked, and an item never blocks itself.
     */
    @Test
    fun listsTheOpenItemsThatDeclareABlocker() {
        val items = listOf(
            open(8, 3, 2, 9, 4, requests = listOf(102, 101), lifted = listOf(101)),
            open(2),
            DependencyItem(3, open = false),
            DependencyItem(4, open = true, labels = listOf("flow::testing")),
            open(5, requests = listOf(103)),
            open(6, 3, requests = listOf(104), lifted = listOf(104)),
            open(7, 7),
            DependencyItem(1, open = false, blockedBy = listOf(2)),
        )
        assertEquals(
            listOf(
                BlockedItem(5, emptyList(), emptyList(), listOf(103), emptyList()),
                BlockedItem(6, emptyList(), listOf(3), emptyList(), listOf(104)),
                BlockedItem(8, listOf(2, 9), listOf(3, 4), listOf(102), listOf(101)),
            ),
            blockedItems(items, nearFinal),
        )
        assertEquals(listOf(true, false, true), blockedItems(items, nearFinal).map { it.active })
    }

    /**
     * dependencies R36: an open item with a release and an open blocker of a later release, by the version of the
     * release of the item blocked, then its number; closed, unread or undated items and equal versions are not reported.
     */
    @Test
    fun reportsTheBlockersOfALaterRelease() {
        val items = listOf(
            open(7, 9, release = "v2.0.0"),
            open(3, 9, 11, 12, 13, 99, release = "Release 2.0"),
            open(5, 9, 10, release = "v1.5.0"),
            open(9, release = "v2.1.0"),
            open(10, release = "v1.10.0"),
            open(11, release = "v2.0.0"),
            open(12),
            DependencyItem(13, open = false, release = "v3.0.0"),
            DependencyItem(14, open = false, blockedBy = listOf(9), release = "v1.0.0"),
            open(15, 9),
            DependencyItem(16, open = true, labels = listOf("flow::testing"), release = "v9.0.0"),
            open(17, 16, release = "v1.0.0"),
        )
        assertEquals(
            listOf(
                // A blocker whose development is finished is still open: its release still comes later.
                VersionInversion(17, "v1.0.0", 16, "v9.0.0"),
                VersionInversion(5, "v1.5.0", 9, "v2.1.0"),
                VersionInversion(5, "v1.5.0", 10, "v1.10.0"),
                VersionInversion(3, "Release 2.0", 9, "v2.1.0"),
                VersionInversion(7, "v2.0.0", 9, "v2.1.0"),
            ),
            versionInversions(items),
        )
    }
}
