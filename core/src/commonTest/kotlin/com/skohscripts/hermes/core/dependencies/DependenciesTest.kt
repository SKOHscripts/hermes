package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Invented texts and tracker syntax, so that nothing here assumes a real tracker or instance. */
class DependenciesTest {
    private val format = SectionFormat(
        headings = listOf("Waiting on", "Waits on"),
        columns = listOf("Blocker", "Origin", "Version", "State", "Blocking"),
        workItemSource = "Board",
        requestSource = "Desk",
        liftedWords = listOf("cleared", "clear"),
        blockingWord = "**blocking**",
        openWord = "open",
        developmentFinishedWord = "built",
        closedWord = "done",
        help = "_Add a work item number or a request link here._",
        table = Markers("<!-- WAIT:START -->", "<!-- WAIT:END -->"),
        syncMarker = "<!-- WAIT:LINKS {ids} -->",
        contextMarkers = Markers("<!-- WAIT:CONTEXT {id} -->", "<!-- WAIT:CONTEXT:END -->"),
        workItemLink = Regex("/board/items/(\\d+)"),
        requestLink = Regex("/desk/(\\d+)"),
        workItemUrl = "https://tracker.example.org/board/items/{id}",
        requestUrl = "https://requests.example.org/desk/{id}",
    )

    private fun declared(text: String) = declaredBlockers(text, format)

    /** dependencies R1: any level, case, colon and spacing, and any accepted spelling; a sentence is not a heading. */
    @Test
    fun findsTheSectionByAnyAcceptedSpelling() {
        assertEquals(7 until 31, blockedBySection("Intro\n\n### waiting  ON :\n\n#21\n\n# Next\n\n#22", format.headings))
        assertEquals(0 until 14, blockedBySection("#Waits on\n#23\n", format.headings))
        assertNull(blockedBySection("This item is waiting on #24.", format.headings))
        assertEquals(DeclaredBlockers(emptyList(), emptyList(), emptyList()), declared("Goal\n\n#12 and https://requests.example.org/desk/101"))
        assertEquals(listOf(21L), declared("Intro\n\n### waiting  ON :\n\n#21\n\n# Next\n\n#22").workItems)
    }

    /**
     * dependencies R2: rows by their source, free text by kind (work-item links, request links, short references), links
     * and anchors are no short references, context tables and the help sentence are skipped, duplicates and 0 dropped.
     */
    @Test
    fun readsTheBlockersOfTheSection() {
        val free = "## Waiting on\n\n- #12 and !13, #12 again, #0\n- https://tracker.example.org/board/items/14\n" +
            "- https://requests.example.org/desk/101\n- [#102](https://requests.example.org/desk/102)\n- ##not a ref, a#5, #6b\n" +
            "${format.help}\n\n## Notes\n\n#99"
        assertEquals(DeclaredBlockers(listOf(14, 12, 13), listOf(101, 102), emptyList()), declared(free))
        val table = "## Waiting on\n\n| Blocker | Origin | Version | State | Blocking |\n|---|---|---|---|---|\n" +
            "| [#101](https://requests.example.org/desk/101) | Desk | 1.3.0 | Taken | _Clear_ |\n" +
            "| #102 | Desk | - | - | **blocking** |\n" +
            "| [#12](https://tracker.example.org/board/items/12) | Board | - | open | **blocking** |\n" +
            "<!-- WAIT:CONTEXT 101 -->\n| Field | #555 https://requests.example.org/desk/556 |\n<!-- WAIT:CONTEXT:END -->\n" +
            "| Desk | #103 _(v2.0.0)_ |\nAlso #30 and #12."
        assertEquals(DeclaredBlockers(listOf(12, 30), listOf(101, 102, 103), listOf(101)), declared(table))
        // A help sentence that names a reference is still never read.
        val helpful = format.copy(help = "Add #7 here")
        assertEquals(emptyList(), declaredBlockers("## Waiting on\nAdd #7 here\n", helpful).workItems)
    }

    /** dependencies R3: current rows give their three cells, older rows their noted versions; the first row wins. */
    @Test
    fun readsTheRowsAlreadyWritten() {
        val text = "## Waiting on\n\n| #101 | Desk | 1.3.0 | Taken | cleared |\n| #102 | Desk |\n" +
            "| #12 | Board | - | done | **blocking** |\n| #12 | Board | v2 | open | cleared |\n" +
            "| Desk | [#103](https://requests.example.org/desk/103) _(1.4.0)_, #104 _(v2.0.0)_, #105 |\n| Board | #13 _(v1)_ |\n"
        assertEquals(
            listOf(
                BlockerRow(BlockerSource.REQUEST, 101, "1.3.0", "Taken", true),
                BlockerRow(BlockerSource.REQUEST, 102, "", "", false),
                BlockerRow(BlockerSource.WORK_ITEM, 12, "", "done", false),
                BlockerRow(BlockerSource.REQUEST, 103, "1.4.0", "", false),
                BlockerRow(BlockerSource.REQUEST, 104, "v2.0.0", "", false),
                BlockerRow(BlockerSource.WORK_ITEM, 13, "v1", "", false),
            ),
            blockerRows(text, format),
        )
        // An escaped pipe stays inside its cell, unescaped.
        assertEquals(listOf(BlockerRow(BlockerSource.REQUEST, 7, "1.3 | beta", "Taken", true)), blockerRows("## Waiting on\n| #7 | Desk | 1.3 \\| beta | Taken | clear |", format))
        assertEquals(emptyList(), blockerRows("| #12 | Board | v1 | open | x |", format))
        assertEquals(emptyList(), blockerRows(null, format))
    }

    /** dependencies R4: line endings, trailing spaces and edge blank lines do not count; the rest does. */
    @Test
    fun comparesDescriptionsByTheirContent() {
        assertTrue(descriptionsEquivalent("Goal  \r\n- one\t\r\n", "\n\nGoal\n- one"))
        assertTrue(descriptionsEquivalent(null, " \n \n"))
        assertTrue(descriptionsEquivalent("a\rb", "a\nb"))
        assertFalse(descriptionsEquivalent("  Goal", "Goal"))
        assertFalse(descriptionsEquivalent("Goal\n\n- one", "Goal\n- one"))
        assertFalse(descriptionsEquivalent("Goal\n- one", "Goal\n- two"))
    }

    /** dependencies R5: native links are the truth, the sync marker tells additions from removals; never 0 or less. */
    @Test
    fun mergesTheSectionWithNativeLinks() {
        assertEquals(listOf(3L, 2, 4, 5), mergeBlockers(listOf(3, 2), listOf(5, 2, 4), null))
        assertEquals(listOf(2L, 6), mergeBlockers(listOf(2), listOf(2, 6), listOf(2)))
        assertEquals(listOf(2L, 7), mergeBlockers(listOf(2, 7), listOf(2), listOf(2)))
        assertEquals(listOf(2L, 3), mergeBlockers(emptyList(), listOf(2, 3), listOf(2, 3)))
        assertEquals(listOf(2L), mergeBlockers(listOf(2, 3), listOf(2), listOf(2, 3)))
        // The reference put a non-positive number back at the end: dropped here (owner's decision).
        assertEquals(listOf(4L, 2), mergeBlockers(listOf(0, 4, 4, -1, 2, 4), listOf(2), listOf(2)))
        assertEquals(listOf(3L), mergeBlockers(listOf(3), listOf(0), null))
        assertEquals(listOf(2L, 3), syncedBlockers("Text\n<!-- WAIT:LINKS 2,3 -->\n", format))
        assertEquals(emptyList(), syncedBlockers("<!-- WAIT:LINKS  -->", format))
        assertNull(syncedBlockers("Text", format))
    }

    private val nearFinal = listOf("flow::testing", "flow::shipped")

    /** dependencies R6: unread, closed (over a near-final state), near-final in any case, open. */
    @Test
    fun decidesTheStatusOfAWorkItemBlocker() {
        assertEquals(BlockerStatus.UNREAD, blockerStatus(null, nearFinal))
        assertEquals(BlockerStatus.CLOSED, blockerStatus(DependencyItem(2, open = false, labels = listOf("flow::testing")), nearFinal))
        assertEquals(BlockerStatus.DEVELOPMENT_FINISHED, blockerStatus(DependencyItem(2, open = true, labels = listOf("kind::bug", "Flow::Shipped")), nearFinal))
        assertEquals(BlockerStatus.OPEN, blockerStatus(DependencyItem(2, open = true, labels = listOf("flow::ready")), nearFinal))
        assertEquals(BlockerStatus.OPEN, blockerStatus(DependencyItem(2, open = true, labels = listOf("flow::testing")), emptyList()))
        assertFalse(BlockerStatus.UNREAD.lifted)
        assertTrue(BlockerStatus.DEVELOPMENT_FINISHED.lifted && BlockerStatus.CLOSED.lifted)
    }

    /** dependencies R7: a closed item never; a request not lifted, or a work item not lifted (unread too) blocks; itself never. */
    @Test
    fun decidesWhetherAnItemIsBlocked() {
        val read = listOf(
            DependencyItem(2, open = false),
            DependencyItem(3, open = true, labels = listOf("flow::testing")),
            DependencyItem(4, open = true, labels = listOf("flow::review")),
        ).associateBy { it.id }
        fun blocked(item: DependencyItem) = isBlocked(item, read, nearFinal)
        assertFalse(blocked(DependencyItem(1, open = false, blockedBy = listOf(4), requestBlockers = listOf(101))))
        assertTrue(blocked(DependencyItem(1, open = true, requestBlockers = listOf(101, 102), liftedRequests = listOf(102))))
        assertFalse(blocked(DependencyItem(1, open = true, requestBlockers = listOf(101, 102), liftedRequests = listOf(101, 102))))
        assertFalse(blocked(DependencyItem(1, open = true, blockedBy = listOf(2, 3))))
        assertTrue(blocked(DependencyItem(1, open = true, blockedBy = listOf(2, 4))))
        assertTrue(blocked(DependencyItem(1, open = true, blockedBy = listOf(9))))
        assertFalse(blocked(DependencyItem(1, open = true, blockedBy = listOf(1))))
        assertFalse(blocked(DependencyItem(1, open = true)))
    }

    /**
     * dependencies R8: the blocked label set, kept, lifted with a state left, lifted to the fallback state or to nothing,
     * switched off; the plan leaves closed items and empty changes out.
     */
    @Test
    fun putsTheDerivedStatesInLine() {
        val states = listOf("flow::ready", "flow::stuck", "flow::doing")
        fun change(labels: List<String>, blocked: Boolean, fallback: String? = "flow::free", label: String? = "flow::stuck") =
            derivedStateChange(labels, blocked, label, fallback, states)
        assertEquals(WorkItemChange(addLabels = listOf("flow::stuck")), change(listOf("kind::bug", "flow::ready"), blocked = true))
        assertEquals(WorkItemChange(), change(listOf("Flow::Stuck"), blocked = true))
        assertEquals(WorkItemChange(removeLabels = listOf("flow::stuck")), change(listOf("flow::stuck", "flow::doing"), blocked = false))
        assertEquals(
            WorkItemChange(addLabels = listOf("flow::free"), removeLabels = listOf("Flow::Stuck")),
            change(listOf("kind::bug", "Flow::Stuck"), blocked = false),
        )
        assertEquals(WorkItemChange(removeLabels = listOf("flow::stuck")), change(listOf("flow::stuck"), blocked = false, fallback = null))
        assertEquals(WorkItemChange(), change(listOf("flow::ready"), blocked = false))
        assertEquals(WorkItemChange(), change(listOf("flow::ready"), blocked = true, label = null))
        val items = listOf(
            DependencyItem(1, open = true, labels = listOf("flow::ready"), blockedBy = listOf(2)),
            DependencyItem(2, open = true, labels = listOf("flow::stuck")),
            DependencyItem(3, open = false, labels = listOf("flow::stuck")),
            DependencyItem(4, open = true, labels = listOf("flow::doing")),
        )
        assertEquals(
            mapOf(
                1L to WorkItemChange(addLabels = listOf("flow::stuck")),
                2L to WorkItemChange(addLabels = listOf("flow::free"), removeLabels = listOf("flow::stuck")),
            ),
            derivedStateChanges(items, nearFinal, "flow::stuck", "flow::free", states),
        )
    }

    /**
     * dependencies R40: on a tracker with exclusive scoped labels, a scoped label replaces the labels of its scope,
     * the text before its last double colon; a change gains the removals that the rule implies.
     */
    @Test
    fun replacesTheLabelsOfAScope() {
        assertEquals(listOf("kind::bug", "flow::stuck"), applyLabelChange(listOf("kind::bug", "flow::ready"), add = listOf("flow::stuck"), remove = emptyList()))
        // A nested scope: "flow::step::two" replaces "flow::step::one" and leaves "flow::ready".
        assertEquals(listOf("flow::ready", "flow::step::two"), applyLabelChange(listOf("flow::step::one", "flow::ready"), listOf("flow::step::two"), emptyList()))
        // A label without scope replaces nothing, and a prefix with one colon is no scope.
        assertEquals(listOf("kind::bug", "theme:a", "urgent", "theme:b"), applyLabelChange(listOf("kind::bug", "theme:a"), listOf("urgent", "theme:b"), emptyList()))
        assertEquals(listOf("urgent", "kind::bug"), applyLabelChange(listOf("urgent", "kind::bug"), listOf("urgent"), emptyList()))
        // The removals first: a label removed and added again comes last.
        assertEquals(listOf("kind::bug", "flow::free"), applyLabelChange(listOf("flow::stuck", "kind::bug"), listOf("flow::free"), listOf("flow::stuck")))
        // Two labels of one scope added together: the last one stays, as on the tracker.
        assertEquals(listOf("flow::b"), applyLabelChange(listOf("flow::ready"), listOf("flow::a", "flow::b"), emptyList()))

        val labels = listOf("kind::bug", "flow::ready", "flow::old", "urgent")
        assertEquals(
            WorkItemChange(addLabels = listOf("flow::stuck"), removeLabels = listOf("flow::ready", "flow::old")),
            WorkItemChange(addLabels = listOf("flow::stuck")).withScopeRule(labels),
        )
        // What the change already removes is not listed twice, and its other parts are kept.
        assertEquals(
            WorkItemChange(description = "text", addLabels = listOf("flow::free"), removeLabels = listOf("flow::ready", "flow::old"), milestoneId = 4),
            WorkItemChange(description = "text", addLabels = listOf("flow::free"), removeLabels = listOf("flow::ready"), milestoneId = 4).withScopeRule(labels),
        )
        // Nothing to add to a change without a scoped label, or whose scope the item does not bear.
        val plain = WorkItemChange(addLabels = listOf("later"), removeLabels = listOf("urgent"))
        assertEquals(plain, plain.withScopeRule(labels))
        assertEquals(WorkItemChange(addLabels = listOf("size::s")), WorkItemChange(addLabels = listOf("size::s")).withScopeRule(labels))
        assertEquals(WorkItemChange(), WorkItemChange().withScopeRule(labels))
    }

    private val suffix = " (ops)"

    private fun plan(vararg items: DependencyItem, versions: Map<Long, String> = emptyMap()) = propagationPlan(items.toList(), versions, 3, suffix)

    private fun raised(item: Long, level: Int, vararg blocked: Long) =
        PlannedChange(item, level, Cause(CauseKind.ONE_LEVEL_ABOVE_BLOCKED, blocked.toList()), null, null)

    /**
     * dependencies R9: closed and unread blockers propagate nothing; only an item on a cycle is reported, the cycle keeps
     * its values and gives nothing to the items it blocks, which propagate with the others; a blocker outside is raised.
     */
    @Test
    fun leavesCyclesAndClosedItemsOut() {
        assertEquals(
            PropagationPlan(emptyList(), emptyList(), emptyList()),
            plan(
                DependencyItem(1, true, blockedBy = listOf(2, 9), priority = 3),
                DependencyItem(2, false, priority = 3, release = "v2.0.0"),
                DependencyItem(3, false, blockedBy = listOf(4), priority = 3),
                DependencyItem(4, true, priority = 3),
            ),
        )
        assertEquals(
            PropagationPlan(emptyList(), listOf(1, 2), emptyList()),
            plan(
                DependencyItem(1, true, blockedBy = listOf(2), priority = 3),
                DependencyItem(2, true, blockedBy = listOf(1), priority = 3, release = "v1.1.0"),
                DependencyItem(3, true, blockedBy = listOf(1), priority = 3),
            ),
        )
        // Item 3 is downstream of the cycle: not reported, given nothing by member 1, and it propagates with 6 and 7.
        assertEquals(
            PropagationPlan(
                listOf(
                    PlannedChange(3, 2, Cause(CauseKind.ONE_LEVEL_ABOVE_BLOCKED, listOf(7)), "v2.0.0", Cause(CauseKind.BLOCKER_RELEASE, listOf(6))),
                    raised(6, 1, 3),
                    PlannedChange(7, null, null, "v2.0.0", Cause(CauseKind.BLOCKER_RELEASE, listOf(3))),
                ),
                listOf(1, 2),
                emptyList(),
            ),
            plan(
                DependencyItem(1, true, blockedBy = listOf(2), priority = 3, release = "v3.0.0"),
                DependencyItem(2, true, blockedBy = listOf(1), priority = 3),
                DependencyItem(3, true, blockedBy = listOf(1, 6), priority = 3),
                DependencyItem(6, true, priority = 3, release = "v2.0.0"),
                DependencyItem(7, true, blockedBy = listOf(3), priority = 3),
            ),
        )
        // Item 3, between two cycles, is on neither: only the cycles' members are reported.
        assertEquals(
            PropagationPlan(listOf(raised(3, 2, 4)), listOf(1, 2, 4, 5), emptyList()),
            plan(
                DependencyItem(1, true, blockedBy = listOf(2), priority = 3),
                DependencyItem(2, true, blockedBy = listOf(1), priority = 3),
                DependencyItem(3, true, blockedBy = listOf(1), priority = 3),
                DependencyItem(4, true, blockedBy = listOf(3, 5), priority = 3),
                DependencyItem(5, true, blockedBy = listOf(4), priority = 3),
            ),
        )
        assertEquals(
            PropagationPlan(listOf(raised(4, 2, 1)), listOf(1, 2), emptyList()),
            plan(
                DependencyItem(1, true, blockedBy = listOf(2, 4), priority = 3),
                DependencyItem(2, true, blockedBy = listOf(1), priority = 3),
                DependencyItem(4, true, priority = 3),
            ),
        )
        assertEquals(listOf(5L), plan(DependencyItem(5, true, blockedBy = listOf(5))).cycles)
    }

    /**
     * dependencies R10: a blocker goes one level above what it blocks, never lower; a chain packs to the top; a tie at
     * the top is reported; an item in a dependency without priority starts at the lowest level.
     */
    @Test
    fun raisesBlockersOneLevelAbove() {
        assertEquals(
            listOf(raised(2, 2, 1), raised(3, 1, 2)),
            plan(DependencyItem(1, true, blockedBy = listOf(2), priority = 3), DependencyItem(2, true, blockedBy = listOf(3), priority = 3), DependencyItem(3, true, priority = 3)).changes,
        )
        assertEquals(emptyList(), plan(DependencyItem(1, true, blockedBy = listOf(2), priority = 3), DependencyItem(2, true, priority = 1)).changes)
        assertEquals(
            PropagationPlan(listOf(raised(2, 1, 1)), emptyList(), listOf(Tie(1, 2))),
            plan(DependencyItem(1, true, blockedBy = listOf(2), priority = 1), DependencyItem(2, true, priority = 2)),
        )
        assertEquals(
            listOf(PlannedChange(1, 3, Cause(CauseKind.DEFAULT_PRIORITY), null, null), raised(2, 2, 1)),
            plan(DependencyItem(1, true, blockedBy = listOf(2)), DependencyItem(2, true), DependencyItem(3, true)).changes,
        )
        // Two items blocked by one: the cause names both, sorted.
        assertEquals(
            listOf(raised(3, 1, 1, 2)),
            plan(DependencyItem(2, true, blockedBy = listOf(3), priority = 2), DependencyItem(1, true, blockedBy = listOf(3), priority = 2), DependencyItem(3, true, priority = 3)).changes,
        )
    }

    /** dependencies R47: without a scale, no priority is planned and no tie is named, and the releases go on; without a suffix, no release moves, not even to take its prefix, whatever a request says, and the priorities go on. */
    @Test
    fun plansNothingWithoutAScaleOrASuffix() {
        val items = listOf(
            DependencyItem(1, true, blockedBy = listOf(2), requestBlockers = listOf(101), release = "1.0.0"),
            DependencyItem(2, true, release = "v2.0.0"),
        )
        val versions = mapOf(101L to "3.0.0")
        assertEquals(PropagationPlan(emptyList(), emptyList(), emptyList()), propagationPlan(items, versions, 0, ""))
        val release = PlannedChange(1, null, null, "v3.0.0$suffix", Cause(CauseKind.REQUEST_BLOCKER_VERSION))
        assertEquals(PropagationPlan(listOf(release), emptyList(), emptyList()), propagationPlan(items, versions, 0, suffix))
        val priorities = listOf(PlannedChange(1, 3, Cause(CauseKind.DEFAULT_PRIORITY), null, null), raised(2, 2, 1))
        assertEquals(PropagationPlan(priorities, emptyList(), emptyList()), propagationPlan(items, versions, 3, ""))
    }

    /**
     * dependencies R11: a blocked item takes a higher release of its blocker, through chains; a request's version becomes a
     * release of the convention; an unprefixed release of the convention gets its prefix, on open items only; nothing is
     * lowered.
     */
    @Test
    fun propagatesReleases() {
        val changes = plan(
            DependencyItem(1, true, blockedBy = listOf(2, 3), priority = 2, release = "v1.2.0"),
            DependencyItem(2, true, priority = 1, release = "v1.2.0"),
            DependencyItem(3, true, priority = 1, release = "v1.10.0"),
            DependencyItem(4, true, blockedBy = listOf(1), priority = 3, release = "v9.0.0"),
        ).changes
        assertEquals(listOf(PlannedChange(1, null, null, "v1.10.0", Cause(CauseKind.BLOCKER_RELEASE, listOf(3)))), changes)
        val requested = plan(
            DependencyItem(1, true, requestBlockers = listOf(101, 102), release = "v1.2.0$suffix"),
            DependencyItem(2, true, blockedBy = listOf(1), requestBlockers = listOf(103), priority = 3),
            DependencyItem(3, true, requestBlockers = listOf(104), release = "v4.0.0$suffix"),
            DependencyItem(4, false, requestBlockers = listOf(101)),
            DependencyItem(5, true, requestBlockers = listOf(105), release = "1.2.0$suffix"),
            DependencyItem(6, true, release = "1.2.0"),
            DependencyItem(7, true, release = "Sprint 2"),
            DependencyItem(8, false, release = "1.2.0$suffix"),
            versions = mapOf(101L to " 1.3.0 ", 102L to "V1.10.0", 103L to "1.4", 104L to "2.0", 105L to ""),
        ).changes
        assertEquals(
            listOf(
                PlannedChange(1, 2, Cause(CauseKind.ONE_LEVEL_ABOVE_BLOCKED, listOf(2)), "V1.10.0$suffix", Cause(CauseKind.REQUEST_BLOCKER_VERSION)),
                PlannedChange(2, null, null, "V1.10.0$suffix", Cause(CauseKind.BLOCKER_RELEASE, listOf(1))),
                PlannedChange(5, null, null, "v1.2.0$suffix", Cause(CauseKind.VERSION_PREFIX_ADDED)),
            ),
            requested,
        )
    }

    /** dependencies R12: a planned change becomes one write: priority labels swapped, the milestone by ID or left out. */
    @Test
    fun turnsAPlannedChangeIntoOneWrite() {
        val scale = listOf("rank::1", "rank::2", "rank::3")
        assertEquals(2, priorityLevel(listOf("kind::bug", "Rank::2", "rank::1"), scale))
        assertNull(priorityLevel(listOf("rank::4"), scale))
        val ids = mapOf("v1.2.0" to 7L)
        assertEquals(
            WorkItemChange(addLabels = listOf("rank::1"), removeLabels = listOf("rank::2"), milestoneId = 7),
            PlannedChange(1, 1, null, "v1.2.0", null).toWorkItemChange(2, scale, ids),
        )
        assertEquals(WorkItemChange(addLabels = listOf("rank::3")), PlannedChange(1, 3, null, "v9.0.0", null).toWorkItemChange(null, scale, ids))
        assertNull(PlannedChange(1, null, null, "v9.0.0", null).toWorkItemChange(2, scale, ids))
        assertEquals(WorkItemChange(milestoneId = 7), PlannedChange(1, null, null, "v1.2.0", null).toWorkItemChange(2, scale, ids))
    }

    private val steering = Markers("<!-- STEER:START -->", "<!-- STEER:END -->")

    private fun section(vararg rows: String, links: String? = null, contexts: List<String> = emptyList()) = (
        listOf("## Waiting on", "", "<!-- WAIT:START -->") + listOfNotNull(links) +
            listOf("| Blocker | Origin | Version | State | Blocking |", "| --- | --- | --- | --- | --- |") + rows + contexts +
            listOf("<!-- WAIT:END -->", "", format.help)
        ).joinToString("\n")

    /**
     * dependencies R13: requests keep what their row says, work items show their status (or keep it when unread), an
     * older table is rewritten with its versions, contexts stay, the sync marker is written or kept, cells are escaped,
     * and writing the result again changes nothing.
     */
    @Test
    fun writesTheSectionFromTheProfileTexts() {
        val old = "Goal\n\n### waits on:\n\n| #101 | Desk | 1.3 \\| beta | Taken | _cleared_ |\n| Desk | #102 _(v2.0)_ |\n" +
            "| #12 | Board | - | built | cleared |\n| #13 | Board | - | open | **blocking** |\nhttps://requests.example.org/desk/103 and #14\n" +
            "<!-- WAIT:START -->\n<!-- WAIT:LINKS 12 -->\n<!-- WAIT:CONTEXT 102 -->\n| Field | Value |\n<!-- WAIT:CONTEXT:END -->\n" +
            "<!-- WAIT:CONTEXT 7 -->\nGone\n<!-- WAIT:CONTEXT:END -->\n<!-- WAIT:END -->\n"
        val statuses = mapOf(12L to BlockerStatus.UNREAD, 13L to BlockerStatus.CLOSED, 14L to BlockerStatus.OPEN)
        val written = withBlockedBySection(old, listOf(12, 13, 14, 13, 0), statuses, null, format, steering)
        val expected = "Goal\n\n" + section(
            "| [#101](https://requests.example.org/desk/101) | Desk | 1.3 \\| beta | Taken | cleared |",
            "| [#102](https://requests.example.org/desk/102) | Desk | v2.0 | - | **blocking** |",
            "| [#103](https://requests.example.org/desk/103) | Desk | - | - | **blocking** |",
            "| [#12](https://tracker.example.org/board/items/12) | Board | - | built | cleared |",
            "| [#13](https://tracker.example.org/board/items/13) | Board | - | done | cleared |",
            "| [#14](https://tracker.example.org/board/items/14) | Board | - | open | **blocking** |",
            links = "<!-- WAIT:LINKS 12 -->",
            contexts = listOf("", "<!-- WAIT:CONTEXT 102 -->", "| Field | Value |", "<!-- WAIT:CONTEXT:END -->"),
        )
        assertEquals(expected, written)
        assertEquals(written, withBlockedBySection(written, listOf(12, 13, 14), statuses, null, format, steering))
        // Short references without addresses, a cell escaped, the native links given recorded sorted without duplicates.
        val plain = format.copy(workItemUrl = null, requestUrl = null, openWord = " to do | next\nweek ")
        assertEquals(
            section("| #3 | Board | - | to do \\| next week | **blocking** |", links = "<!-- WAIT:LINKS 2,3 -->"),
            withBlockedBySection("## Waiting on\n| #3 | Board | - | x |\n", listOf(3), mapOf(3L to BlockerStatus.OPEN), listOf(3, 2, 3), plain, steering),
        )
        // No blocker left: a row of dashes, no marker kept when there was none.
        assertEquals(section("| - | - | - | - | - |"), withBlockedBySection("## Waits on\n", emptyList(), emptyMap(), null, plain, steering))
    }

    /** dependencies R26: a known request's row takes its version and status, lifted when resolved and blocking again when reopened; an unknown one keeps what its row says. */
    @Test
    fun refreshesRequestRows() {
        val old = section(
            "| #101 | Desk | 1.0 | Taken | **blocking** |",
            "| #102 | Desk | 2.0 | Fixed | cleared |",
            "| #103 | Desk | 3.0 | Taken | cleared |",
        )
        val known = mapOf(101L to RequestInfo("1.1", "Fixed", done = true), 102L to RequestInfo("", "Reopened"))
        val written = withBlockedBySection(old, emptyList(), emptyMap(), null, format, steering, SectionRequests(known, added = listOf(104, 101)))
        assertEquals(
            section(
                "| [#101](https://requests.example.org/desk/101) | Desk | 1.1 | Fixed | cleared |",
                "| [#102](https://requests.example.org/desk/102) | Desk | - | Reopened | **blocking** |",
                "| [#103](https://requests.example.org/desk/103) | Desk | 3.0 | Taken | cleared |",
                // A request added is a blocking row after the declared ones; one already declared is not added twice.
                "| [#104](https://requests.example.org/desk/104) | Desk | - | - | **blocking** |",
            ),
            written,
        )
        assertEquals(listOf(101L, 103L), declared(written).liftedRequests)
        // A request added to a description without a section creates the section.
        assertEquals("Goal\n\n" + section("| [#104](https://requests.example.org/desk/104) | Desk | - | - | **blocking** |") + "\n", withBlockedBySection("Goal", emptyList(), emptyMap(), null, format, steering, SectionRequests(added = listOf(104))))
        assertEquals("Goal", withBlockedBySection("Goal", emptyList(), emptyMap(), null, format, steering, SectionRequests(known)))
    }

    /** dependencies R27: a known request gets its context table from the profile's texts, in place of the one written; a linked request gets none; without the texts or for an unknown request the table stays. */
    @Test
    fun writesTheContextTable() {
        val texts = format.copy(contextTable = ContextTable("**Desk {link}** (read only)", listOf("Field", "Value"), listOf("Subject", "State", "Version", "Lot")))
        val old = section(
            "| #101 | Desk | - | - | **blocking** |",
            "| #102 | Desk | - | - | **blocking** |",
            "| #103 | Desk | - | - | **blocking** |",
            contexts = listOf(
                "", "<!-- WAIT:CONTEXT 101 -->", "Old 101", "<!-- WAIT:CONTEXT:END -->", "", "<!-- WAIT:CONTEXT 102 -->", "Old 102", "<!-- WAIT:CONTEXT:END -->",
                "", "<!-- WAIT:CONTEXT 103 -->", "Old 103", "<!-- WAIT:CONTEXT:END -->",
            ),
        )
        val known = mapOf(101L to RequestInfo("1.1", "Taken", subject = "Export | all\nrows", batch = ""), 102L to RequestInfo("2.0", "Taken", subject = "Import"))
        val rows = arrayOf(
            "| [#101](https://requests.example.org/desk/101) | Desk | 1.1 | Taken | **blocking** |",
            "| [#102](https://requests.example.org/desk/102) | Desk | 2.0 | Taken | **blocking** |",
            "| [#103](https://requests.example.org/desk/103) | Desk | - | - | **blocking** |",
        )
        val table = listOf(
            "", "<!-- WAIT:CONTEXT 101 -->", "**Desk [#101](https://requests.example.org/desk/101)** (read only)", "", "| Field | Value |", "| --- | --- |",
            "| Subject | Export \\| all rows |", "| State | Taken |", "| Version | 1.1 |", "| Lot | - |", "<!-- WAIT:CONTEXT:END -->",
        )
        val kept103 = listOf("", "<!-- WAIT:CONTEXT 103 -->", "Old 103", "<!-- WAIT:CONTEXT:END -->")
        val written = withBlockedBySection(old, emptyList(), emptyMap(), null, texts, steering, SectionRequests(known, linked = listOf(102)))
        assertEquals(section(*rows, contexts = table + kept103), written)
        // Written again, nothing changes, and the context is not read as rows or references.
        assertEquals(written, withBlockedBySection(written, emptyList(), emptyMap(), null, texts, steering, SectionRequests(known, linked = listOf(102))))
        assertEquals(listOf(101L, 102L, 103L), declaredBlockers(written, texts).requests)
        // Without the texts every context stays as written.
        val kept = withBlockedBySection(old, emptyList(), emptyMap(), null, format, steering, SectionRequests(known, linked = listOf(102)))
        assertEquals(listOf("Old 101", "Old 102", "Old 103"), Regex("Old 10\\d").findAll(kept).map { it.value }.toList())
    }

    /** dependencies R14: above the steering block, in place, appended, alone; no empty section is created. */
    @Test
    fun placesTheSection() {
        val plain = format.copy(workItemUrl = null, requestUrl = null)
        val block = section("| #3 | Board | - | open | **blocking** |")
        val open = mapOf(3L to BlockerStatus.OPEN)
        fun write(text: String?, blockers: List<Long> = listOf(3), synced: List<Long>? = null) =
            withBlockedBySection(text, blockers, open, synced, plain, steering)
        val steered = "${steering.start}\n### Steering\n| a |\n${steering.end}"
        assertEquals("Goal\n\n$block\n\n$steered\n", write("Goal\n\n$steered\n"))
        // A section above the block is replaced; one that the block follows directly does not swallow it.
        assertEquals("Goal\n\n$block\n\n$steered\n\n## Notes\nN\n", write("Goal\n## Waiting on\n#3\n$steered\n\n## Notes\nN"))
        assertEquals("Intro\n\n## Goal\nG\n\n$block\n\n$steered\n", write("Intro\n## Waiting on\n#3\n## Goal\nG\n$steered"))
        assertEquals("Goal\n\n$block\n\n## Notes\nN", write("Goal\n## Waiting on\n#3\n\n\n## Notes\nN"))
        assertEquals("$block\n\n## Notes", write("## Waiting on\n#3\n## Notes"))
        assertEquals("Goal\n\n$block\n", write("Goal  \n\n"))
        assertEquals("$block\n", write(null))
        assertEquals("Goal\n", write("Goal\n", blockers = emptyList(), synced = emptyList()))
        assertEquals(" ", write(" ", blockers = emptyList()))
    }

    /** Reads the work items of the projects `group/<name>`, by their address, with the link that leads there, or by their path. */
    private val between = format.copy(elsewhere = { text ->
        Regex("(?:\\[[^\\]]*\\]\\()?https://tracker\\.example\\.org/group/(\\w+)/-/issues/(\\d+)\\)?|group/(\\w+)#(\\d+)").findAll(text).map { match ->
            val (name, number, path, short) = match.destructured
            match.range to far(name + path, (number + short).toLong())
        }.toList()
    })

    private fun far(name: String, number: Long, status: BlockerStatus = BlockerStatus.OPEN) =
        FarItem("https://tracker.example.org/group/$name/-/issues/$number", "Item $number", status, ItemRef(name, number))

    private val lib7 = "[group/lib#7](https://tracker.example.org/group/lib/-/issues/7)"
    private val titles = "| Blocker | Origin | Version | State | Blocking |"

    /** product R73: one line more and the same text around it, whatever its line ends, in the table of HERMES, in a section written by hand with any kind of list, and without a section. */
    @Test
    fun addsOneLineForABlocker() {
        val row = "| $lib7 | Board | - | open | **blocking** |"
        val head = "## Waiting on\n\n<!-- WAIT:START -->\n<!-- WAIT:LINKS 12 -->\n$titles\n| --- | --- | --- | --- | --- |\n"
        val own = "| [#12](https://tracker.example.org/board/items/12) | Board | - | open | **blocking** |"
        val tail = "\n\n<!-- WAIT:CONTEXT 101 -->\n| Field | Value |\n<!-- WAIT:CONTEXT:END -->\n<!-- WAIT:END -->\n\n${format.help}\n\n\n## Notes  \n\n```\n# not a heading\n```\n"
        val block = "${steering.start}\n## Steering\n\nText\n${steering.end}"
        // The text before the line, the line, the text after it.
        val cases = listOf(
            Triple("Goal  \n\n\n$head$own", "\n$row", tail),
            Triple("Goal\n\n### Waits on :\n", "- $lib7\n", "- #12\n- #13\n\nWe wait.\n\n## Notes\n"),
            Triple("## Waiting on\n\n\n", "* $lib7\n", "* #12\n* #13"),
            Triple("## Waiting on\n\n", " +  $lib7\n", " +  [ ] #12\n"),
            Triple("## Waiting on\n", "- $lib7\n\n", "We wait for #12.\n"),
            // A line that starts with "#" in a block of code looks like the next heading.
            Triple("## Waiting on\n\n", "- $lib7\n\n", "```\n#12\n# a comment\n```\n"),
            Triple("## Waiting on\n", "\n- $lib7\n", "\n## Notes"),
            Triple("Goal\n\n## Waiting on", "\n\n- $lib7\n", ""),
            Triple("", "## Waiting on\n\n- $lib7\n", ""),
            Triple("Goal, see group/site#3", "\n\n## Waiting on\n\n- $lib7\n", ""),
            Triple("Goal\n", "\n## Waiting on\n\n- $lib7\n", ""),
            Triple("Goal\n\n\n", "## Waiting on\n\n- $lib7\n", ""),
            Triple("Goal\n\n", "## Waiting on\n\n- $lib7\n\n", "$block\n\nMore\n"),
            Triple("```\nmake\n```\n", "\n## Waiting on\n\n- $lib7\n\n", block),
        )
        for ((before, line, after) in cases) for (end in listOf("\n", "\r\n")) {
            val (start, added, rest) = listOf(before, line, after).map { it.replace("\n", end) }
            // Without any line end, a text says nothing of its own.
            if ("\n" !in before + after && end != "\n") continue
            assertEquals(start + added + rest, withBlockerLine(start + rest, far("lib", 7), between, steering))
            assertEquals(start + added + rest, withBlockerLine(start + added + rest, far("lib", 7), between, steering), "a second time")
        }
        // The row of dashes is the only thing ever replaced.
        val empty = "${head}| - | - | - | - | - |$tail"
        assertEquals("$head| $lib7 | Board | - | done | cleared |$tail", withBlockerLine(empty, far("lib", 7, BlockerStatus.CLOSED), between, steering))
    }

    /** product R73: nothing is written where nobody would read it, in a block of code or a comment, nor what HERMES would not read as that blocker. */
    @Test
    fun writesNoLineThatItCannotRead() {
        for (text in listOf(
            "```\n## Waiting on\n\n- #12\n```\n", "~~~~ md\n~~~\n## Waiting on\n~~~~\n", "<!--\n## Waiting on\n-->\n", "Goal\n\n```\nmake", "Goal <!-- to do",
        )) assertNull(withBlockerLine(text, far("lib", 7), between, steering), text)
        // An address that its reader does not know.
        assertNull(withBlockerLine("Goal", FarItem("https://elsewhere.example.org/items/7", ref = ItemRef("lib", 7)), between, steering))
        // A steering block without heading, whose request the new section would take for a blocker.
        assertNull(withBlockerLine("Goal\n\n${steering.start}\nhttps://requests.example.org/desk/101\n${steering.end}", far("lib", 7), between, steering))
    }

    /** product R73: the row is the one that a dependency run writes: the section that HERMES writes again is the same text; that of a line under a heading becomes one row of the table. */
    @Test
    fun writesTheRowOfTheRun() {
        fun run(text: String) = withBlockedBySection(text, declaredBlockers(text, between).workItems, emptyMap(), null, between, steering)
        val written = run("Goal\n\n## Waiting on\n\n#12 group/app#3")
        val added = withBlockerLine(written, far("lib", 7), between, steering)!!
        assertEquals(added, run(added))
        val byHand = run(withBlockerLine("Goal", far("lib", 7), between, steering)!!)
        assertEquals(1, byHand.split("group/lib#7").size - 1, byHand)
        assertEquals(listOf("lib#7"), declaredBlockers(byHand, between).elsewhere.map { it.name })
    }

    /** product R73, R77: a request that blocks a work item is the row that the run writes for it, after the other requests, or a line of a section written by hand; the run changes nothing of it. */
    @Test
    fun writesTheRowOfARequest() {
        val known = mapOf(101L to RequestInfo("1.1", "Taken"), 102L to RequestInfo("", "Fixed", done = true))
        fun run(text: String) = withBlockedBySection(text, declaredBlockers(text, between).workItems, emptyMap(), null, between, steering, SectionRequests(known))
        fun add(text: String, number: Long) = withBlockerLine(text, FarItem("https://requests.example.org/desk/$number", ref = ItemRef("desk", number)), between, steering, known.getValue(number))
        val written = run("Goal\n\n## Waiting on\n\n#12 group/app#3")
        val one = add(written, 101)!!
        assertEquals(one, run(one))
        val both = add(one, 102)!!
        assertEquals(both, run(both))
        assertEquals(DeclaredBlockers(listOf(12), listOf(101, 102), listOf(102)), declaredBlockers(both, between).copy(elsewhere = emptyList()))
        assertEquals(both, add(both, 101), "a second time")
        val empty = section("| - | - | - | - | - |")
        assertEquals(section("| [#101](https://requests.example.org/desk/101) | Desk | 1.1 | Taken | **blocking** |"), add(empty, 101))
        assertEquals("Goal\n\n## Waiting on\n\n- [#101](https://requests.example.org/desk/101)\n", add("Goal", 101))
    }

    /** product R24: the line that names a related work item is a paragraph of its own, above the section, where it would say a blocker, and above a block of HERMES; the rest of the text is as it was. */
    @Test
    fun addsOneLineForARelatedItem() {
        val line = "Related to https://tracker.example.org/group/lib/-/issues/7"
        val block = "${steering.start}\n## Steering\n\nText\n${steering.end}"
        val cases = listOf(
            Triple("", "$line\n", ""), Triple("Goal", "\n\n$line\n", ""), Triple("Goal\n", "\n$line\n", ""),
            Triple("Goal\n\n", "$line\n\n", "## Waiting on\n\n- #12\n\n## Notes\n"),
            Triple("Goal\n", "\n$line\n\n", "$block\n\nMore\n\n## Waiting on\n\n- #12"),
            Triple("- a\n- b", "\n\n$line\n", ""),
        )
        for ((before, added, after) in cases) for (end in listOf("\n", "\r\n")) {
            if ("\n" !in before + after && end != "\n") continue
            fun ended(text: String) = text.replace("\n", end)
            assertEquals(ended(before + added + after), withRelatedLine(ended(before + after), line, between, steering))
        }
        // Without a section in the profile, and where nobody would read it.
        assertEquals("Goal\n\n$line\n", withRelatedLine("Goal", line, null, steering))
        for (text in listOf("Goal\n\n```\nmake", "Goal <!-- to do")) assertNull(withRelatedLine(text, line, between, steering), text)
    }
}
