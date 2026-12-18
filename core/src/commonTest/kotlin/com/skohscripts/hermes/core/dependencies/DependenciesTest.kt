package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection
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
}
