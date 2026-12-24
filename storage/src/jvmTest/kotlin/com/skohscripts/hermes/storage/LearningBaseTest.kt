package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedItem
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LearningBaseTest {
    private val dir = createTempDirectory("learning-base-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"

    private fun file(name: String = "learning.db"): Path = dir.resolve(name)

    private fun sql(file: Path, vararg statements: String) =
        DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { s -> statements.forEach(s::execute) } }

    private fun item(number: Long, state: WorkItemState = WorkItemState.OPEN, vararg labels: String) =
        RecordedItem(number, "Item $number", "Text of $number", state, labels.toList(), createdAt = "2026-01-05T09:00:00Z")

    /**
     * machine-learning R5, R6: a refresh keeps what is known of each work item and adds the events it shows, dated
     * its day; the base keeps them from one opening to the next, and a work item that a refresh no longer lists
     * stays with its events.
     */
    @Test
    fun recordsTheEventsOfARefresh() {
        val full = RecordedItem(
            1, "Export the report", "Goal", WorkItemState.OPEN, listOf("state::ready", "type::feature"), listOf("ada"), 3, "grace", "1.0", 4,
            "2026-01-05T09:00:00Z", null, "2026-03-31", "state::ready", true, listOf("#7", "request 104"),
        )
        LearningStore.open(file()).use { base ->
            assertEquals(BaseCounts(0, 0, 0, 0, null), base.counts())
            assertEquals(RecordCounts(2, 2, 0), base.recordRefresh(tracker, project, listOf(full, item(2)), "2026-03-10"))
            assertEquals(listOf(full, item(2)), base.items(tracker, project))
            assertEquals(emptyList(), base.events(tracker, project))
            // The same project on another tracker, and another project, are other work items.
            assertEquals(RecordCounts(1, 1, 0), base.recordRefresh("https://other.example.org/api/v4", project, listOf(item(1)), "2026-03-11"))
            assertEquals(RecordCounts(1, 1, 0), base.recordRefresh(tracker, "group/other", listOf(item(1)), "2026-03-11"))
            assertEquals(BaseCounts(3, 4, 0, 0, "2026-03-10"), base.counts())
        }
        val moved = full.copy(labels = listOf("state::doing", "type::feature"), workflowState = "state::doing", blocked = false, weight = 5)
        LearningStore.open(file()).use { base ->
            // The second work item is no longer listed, a third one arrives.
            assertEquals(RecordCounts(2, 1, 6), base.recordRefresh(tracker, project, listOf(moved, item(3)), "2026-03-18"))
            assertEquals(listOf(moved, item(2), item(3)), base.items(tracker, project))
            fun event(kind: EventKind, value: String = "") = RecordedEvent(1, "2026-03-18", kind, value)
            val first = listOf(
                event(EventKind.STATE_LEFT, "state::ready"), event(EventKind.STATE_ENTERED, "state::doing"), event(EventKind.UNBLOCKED),
                event(EventKind.LABEL_REMOVED, "state::ready"), event(EventKind.LABEL_ADDED, "state::doing"), event(EventKind.WEIGHT_CHANGED, "5"),
            )
            assertEquals(first, base.events(tracker, project))
            // A refresh that changes nothing adds nothing, and the same day gives no second event.
            assertEquals(RecordCounts(2, 0, 0), base.recordRefresh(tracker, project, listOf(moved, item(3)), "2026-03-18"))
            // A closing keeps the day the tracker gives.
            val closed = item(3, WorkItemState.CLOSED).copy(closedAt = "2026-03-19T16:00:00Z")
            assertEquals(RecordCounts(1, 0, 1), base.recordRefresh(tracker, project, listOf(closed), "2026-03-20"))
            assertEquals(first + RecordedEvent(3, "2026-03-19", EventKind.CLOSED, fromTracker = true), base.events(tracker, project))
            assertEquals(emptyList(), base.events(tracker, "group/other"))
            assertEquals(BaseCounts(3, 5, 1, 7, "2026-03-10"), base.counts())
        }
    }

    /**
     * machine-learning R5: a refresh that could not read the parents keeps the parent the base knew, where one that
     * read them replaces it.
     */
    @Test
    fun keepsTheParentARefreshDidNotRead() {
        LearningStore.open(file()).use { base ->
            base.recordRefresh(tracker, project, listOf(item(1).copy(parent = 9), item(2)), "2026-03-10")
            base.recordRefresh(tracker, project, listOf(item(1), item(2).copy(parent = 9), item(3).copy(parent = 9)), "2026-03-11", parentsRead = false)
            assertEquals(listOf(9L, null, null), base.items(tracker, project).map { it.parent })
            base.recordRefresh(tracker, project, listOf(item(1), item(2).copy(parent = 9)), "2026-03-12")
            assertEquals(listOf(null, 9L, null), base.items(tracker, project).map { it.parent })
        }
    }

    /**
     * machine-learning R57: every work item of a project enters the base with it, the closed ones included, however
     * long ago they were closed, each with what is known of it and the day of its closing.
     */
    @Test
    fun holdsTheClosedItemsOfAProject() {
        val old = item(1, WorkItemState.CLOSED, "type::bug").copy(createdAt = "2017-02-01T08:00:00Z", closedAt = "2017-04-12T10:00:00Z", weight = 2, release = "0.3")
        val recent = item(2, WorkItemState.CLOSED).copy(closedAt = "2026-03-01T10:00:00Z")
        LearningStore.open(file()).use { base ->
            assertEquals(RecordCounts(3, 3, 2), base.recordRefresh(tracker, project, listOf(old, recent, item(3)), "2026-03-10"))
            assertEquals(listOf(old, recent, item(3)), base.items(tracker, project))
            assertEquals(
                listOf(RecordedEvent(1, "2017-04-12", EventKind.CLOSED, fromTracker = true), RecordedEvent(2, "2026-03-01", EventKind.CLOSED, fromTracker = true)),
                base.events(tracker, project),
            )
            assertEquals(BaseCounts(1, 3, 2, 2, "2026-03-10"), base.counts())
            // A reopening, then a closing: both stay.
            base.recordRefresh(tracker, project, listOf(recent.copy(state = WorkItemState.OPEN, closedAt = null)), "2026-03-12")
            base.recordRefresh(tracker, project, listOf(recent.copy(closedAt = "2026-03-14T09:00:00Z")), "2026-03-15")
            assertEquals(
                listOf(EventKind.CLOSED to "2026-03-01", EventKind.REOPENED to "2026-03-12", EventKind.CLOSED to "2026-03-14"),
                base.events(tracker, project).filter { it.number == 2L }.map { it.kind to it.day },
            )
        }
    }

    /** machine-learning R8: a project taken out of the base leaves with its events, and the others stay. */
    @Test
    fun takesAProjectOutOfTheBase() {
        LearningStore.open(file()).use { base ->
            base.recordRefresh(tracker, project, listOf(item(1), item(2)), "2026-03-10")
            base.recordRefresh(tracker, project, listOf(item(1, WorkItemState.OPEN, "a")), "2026-03-11")
            base.recordRefresh(tracker, "group/other", listOf(item(1)), "2026-03-11")
            assertEquals(2, base.removeProject(tracker, project))
            assertEquals(emptyList(), base.items(tracker, project))
            assertEquals(emptyList(), base.events(tracker, project))
            assertEquals(listOf(item(1)), base.items(tracker, "group/other"))
            assertEquals(0, base.removeProject(tracker, project))
            assertEquals(BaseCounts(1, 1, 0, 0, "2026-03-10"), base.counts())
        }
    }

    /**
     * machine-learning R41: the base is a file of its own, with its own schema version; a base of a newer HERMES
     * and a file that is no learning base are refused, unchanged.
     */
    @Test
    fun refusesAFileItCannotRead() {
        LearningStore.open(file()).use { it.recordRefresh(tracker, project, listOf(item(1)), "2026-03-10") }
        val version = DriverManager.getConnection("jdbc:sqlite:${file()}").use { c ->
            c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getLong(1) } }
        }
        assertEquals(1, version)

        val newer = file("newer.db")
        sql(newer, "CREATE TABLE learning_item (number INTEGER)", "PRAGMA user_version = 99")
        val bytes = newer.readBytes()
        val refused = assertFailsWith<StoreOpenException> { LearningStore.open(newer) }
        assertTrue("schema version 99, newer than version 1" in refused.message!!, refused.message)
        assertContentEquals(bytes, newer.readBytes())

        val foreign = file("foreign.db")
        sql(foreign, "CREATE TABLE notes (text TEXT)")
        val other = foreign.readBytes()
        assertTrue("is not a learning base of HERMES" in assertFailsWith<StoreOpenException> { LearningStore.open(foreign) }.message!!)
        assertContentEquals(other, foreign.readBytes())
    }
}
