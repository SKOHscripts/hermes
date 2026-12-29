package com.skohscripts.hermes.core.categorisation

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.LabelChanges
import com.skohscripts.hermes.core.profile.CategorisationSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CategorisationTest {
    private val criteria = listOf(Criterion("Priority", "priority::"), Criterion("Theme", "theme:"), Criterion("Team", "team:"))
    private val themes = ThemeSettings("theme:", ":")

    private fun item(number: Long, created: String?, vararg labels: String, open: Boolean = true) =
        WorkItem(number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels.toList(), createdAt = created)

    private val items = listOf(
        item(1, "2026-03-16T09:00:00Z", "priority::high", "theme:billing:invoices", "team:alpha"),
        item(2, "2026-03-12T09:00:00Z", "priority::low", "theme:billing"),
        item(3, "2026-03-10T09:00:00Z", "theme:search", "team:beta", "team:gamma"),
        item(4, "2026-03-04T09:00:00Z", "kind::bug"),
        item(5, "2026-02-02T09:00:00Z", "priority::high", "theme:search", "team::alpha"),
        item(6, "2026-03-17T09:00:00Z", "priority::high", "theme:billing", "team:beta"),
        item(7, "2026-03-15T09:00:00Z", "theme:reports", open = false),
        item(8, null),
    )

    /** categorisation R2, R3: a label is a value of a criterion by its prefix, the old exclusive form apart; a criterion without value is missing, and so is the theme criterion while a theme is to specify. */
    @Test
    fun tellsWhatIsMissing() {
        assertTrue(labelFills("team:alpha", "team:") && labelFills("priority::high", "priority::") && labelFills("area::web::forms", "area::"))
        assertFalse(labelFills("team::alpha", "team:") || labelFills("teams:alpha", "team:") || labelFills("priority:high", "priority::"))
        assertTrue(Criterion("Priority", "priority::").exclusive && !Criterion("Team", "team:").exclusive)

        val known = items.flatMap { it.labels }.toSet()
        val row = categorise(items[4], criteria, known, null)
        assertEquals(listOf(listOf("priority::high"), listOf("theme:search"), emptyList()), row.values)
        assertEquals(listOf(2) to 2, row.missing to row.score)

        // "theme:billing" has a known sub-theme that the item lacks: to specify, and the theme criterion is missing.
        assertEquals(listOf("theme:billing"), impreciseThemes(items[1].labels, known, themes))
        val precise = categorise(items[1], criteria, known, themes)
        assertEquals(Triple(listOf(1, 2), listOf("theme:billing"), 1), Triple(precise.missing, precise.imprecise, precise.score))
        assertEquals(listOf(listOf("priority::low"), listOf("theme:billing"), emptyList()), precise.values)
        // With one of its sub-themes, or without the rule, it is not.
        assertEquals(emptyList(), impreciseThemes(listOf("theme:billing", "theme:billing:invoices"), known, themes))
        assertEquals(emptyList(), categorise(items[0], criteria, known, themes).missing)
        assertEquals(listOf(2), categorise(items[1], criteria, known, null).missing)
        // "theme:bill" is not the parent of "theme:billing".
        assertEquals(emptyList(), impreciseThemes(listOf("theme:bill"), known, themes))
    }

    /** categorisation R4, R5, R6, R7: the open items of the window, the counts before the filters, the filter on a criterion, the complete rows on demand, both orders, and the values offered. */
    @Test
    fun buildsTheView() {
        // A theme prefix that ends with a space is that of the criterion written without it.
        val area = ThemeSettings("area: ", ":")
        val specify = categorise(item(9, null, "area: a"), listOf(Criterion("Theme", "area:")), setOf("area: a", "area: a:b"), area)
        assertEquals(listOf(0), specify.missing)
        fun view(query: TriageQuery, precise: Boolean = false) = triageView(items, criteria, themes.takeIf { precise }, query, "2026-03-18")
        fun rows(query: TriageQuery, precise: Boolean = false) = view(query, precise).rows.map { it.item.number }

        val fortnight = view(TriageQuery(days = 14))
        assertEquals(listOf(2L, 3, 4), fortnight.rows.map { it.item.number })
        assertEquals(TriageCounts(5, 2, listOf(2, 1, 2)), fortnight.counts)
        assertEquals(3 to 40, fortnight.counts.incomplete to fortnight.counts.percentComplete)
        assertEquals(
            listOf(listOf("priority::high", "priority::low"), listOf("theme:billing", "theme:billing:invoices", "theme:reports", "theme:search"), listOf("team:alpha", "team:beta", "team:gamma")),
            fortnight.choices,
        )
        // No window: the item without creation date is in, last.
        assertEquals(TriageCounts(7, 2, listOf(3, 2, 4)), view(TriageQuery()).counts)
        assertEquals(29, view(TriageQuery()).counts.percentComplete)
        assertEquals(listOf(2L, 3, 4, 5, 8), rows(TriageQuery()))
        assertEquals(listOf(4L, 8), rows(TriageQuery(missing = 1)))
        // A rank that is no criterion filters nothing.
        assertEquals(rows(TriageQuery()), rows(TriageQuery(missing = 9)))
        assertEquals(rows(TriageQuery()), rows(TriageQuery(missing = -1)))
        assertEquals(listOf(6L, 1, 2, 3, 4, 5, 8), rows(TriageQuery(showComplete = true)))
        assertEquals(listOf(4L, 8, 2, 3, 5, 6, 1), rows(TriageQuery(showComplete = true, leastFilled = true)))
        assertEquals(TriageCounts(7, 1, listOf(3, 4, 4)), view(TriageQuery(), precise = true).counts)
        // Nothing in the window: 100 % complete.
        val empty = triageView(emptyList(), criteria, null, TriageQuery(days = 7), "2026-03-18")
        assertEquals(Triple(0, 100, emptyList<Long>()), Triple(empty.counts.total, empty.counts.percentComplete, empty.rows.map { it.item.number }))
    }

    /** categorisation R8: a wanted label replaces the labels of its scope, a configured prefix or what precedes its last double colon; a label already there is left, and one without scope is only added; a theme comes with the parents that the item lacks. */
    @Test
    fun plansScopedLabels() {
        assertEquals("kind::", labelScope("kind::bug", emptyList()))
        assertEquals("area::web::", labelScope("area::web::forms", emptyList()))
        assertEquals("", labelScope("team:alpha", emptyList()))
        assertEquals("team:alpha:", labelScope("team:alpha:core", listOf("team:", "", "team:alpha:")))
        assertEquals("kind::", labelScope("kind::bug", listOf("team:")))

        assertEquals(LabelChanges(listOf("kind::feature"), listOf("kind::bug")), scopedLabelChange(listOf("kind::bug", "team:alpha"), listOf("kind::feature"), emptyList()))
        assertEquals(LabelChanges(emptyList(), listOf("kind::task")), scopedLabelChange(listOf("kind::bug", "kind::task"), listOf("kind::bug"), emptyList()))
        assertEquals(
            LabelChanges(listOf("team:gamma"), listOf("team:alpha", "team:beta")),
            scopedLabelChange(listOf("team:alpha", "team:beta", "kind::bug"), listOf("team:gamma"), listOf("team:")),
        )
        assertEquals(LabelChanges(listOf("urgent"), emptyList()), scopedLabelChange(listOf("team:alpha"), listOf("urgent", " ", "urgent"), emptyList()))

        val themes = ThemeSettings("theme:", ":")
        assertEquals(LabelChanges(listOf("theme:a:b:c", "theme:a:b"), emptyList()), scopedLabelChange(listOf("theme:a", "theme:d"), listOf("theme:a:b:c"), emptyList(), themes))
        // A parent is never what an exclusive criterion replaces.
        assertEquals(LabelChanges(listOf("theme:a:b"), listOf("theme:d")), scopedLabelChange(listOf("theme:a", "theme:d"), listOf("theme:a:b"), listOf("theme:"), themes))
    }

    /** categorisation R9: the labels under the prefix that the workflow states share, when neither a state nor the blocked label, counted and ordered; nothing without a shared prefix. */
    @Test
    fun listsUnknownStateLabels() {
        assertEquals("state::", statePrefix(listOf("state::analysis", "state::review", "state::done")))
        assertEquals("flow::", statePrefix(listOf("flow::ready", "flow::build::p1")))
        assertEquals("flow::build::", statePrefix(listOf("flow::build::p0", "flow::build::p1")))
        assertNull(statePrefix(listOf("state::ready", "doing")))
        assertNull(statePrefix(emptyList()))

        val carrying = listOf(
            item(1, null, "state::triage", "kind::bug"), item(2, null, "State::Review"), item(3, null, "state::triage", open = false),
            item(4, null, "state::waiting", "state::blocked"), item(5, null, "state::qa"),
        )
        val states = listOf("state::analysis", "state::review", "state::done")
        assertEquals(listOf("state::triage" to 2, "state::qa" to 1, "state::waiting" to 1), unknownStateLabels(carrying, "state::", states, "state::blocked"))
        assertEquals(emptyList(), unknownStateLabels(carrying, null, states, "state::blocked"))
    }

    /** categorisation R1: a listed criterion takes its labels whatever the case, several of them, and offers those the project has. */
    @Test
    fun readsAListedCriterion() {
        val (type) = CategorisationSettings(listOf("Type=bug, enhancement")).criteria()
        assertEquals("Type" to listOf("bug", "enhancement"), type.name to type.labels)
        assertFalse(type.exclusive)
        assertTrue(type.fills("Bug") && type.value("bug") == "bug" && !type.fills("bugfix"))
        val view = triageView(listOf(item(1, "2026-03-01", "Bug"), item(2, "2026-03-02", "enhancement", "other")), listOf(type), null, TriageQuery(showComplete = true), "2026-03-18")
        assertEquals(listOf("Bug", "enhancement"), view.choices.single())
        assertEquals(0, view.counts.incomplete)
    }
}
