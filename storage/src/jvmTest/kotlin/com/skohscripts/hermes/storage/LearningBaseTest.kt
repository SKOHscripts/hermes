package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.TrackerHistory
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LearningBaseTest {
    private val dir = createTempDirectory("learning-base-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"

    private fun file(name: String = "learning.db"): Path = dir.resolve(name)

    private fun sql(file: Path, vararg statements: String) =
        DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { s -> statements.forEach(s::execute) } }

    /** A refresh of [day], at ten in the morning. */
    private fun LearningStore.refresh(tracker: String, project: String, items: List<RecordedItem>, day: String, parentsRead: Boolean = true) =
        recordRefresh(tracker, project, items, day, "${day}T10:00:00Z", parentsRead)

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
            assertEquals(BaseCounts(0, 0, 0, 0, null, 0), base.counts())
            assertEquals(RecordCounts(2, 2, 0), base.refresh(tracker, project, listOf(full, item(2)), "2026-03-10"))
            assertEquals(listOf(full, item(2)), base.items(tracker, project))
            assertEquals(emptyList(), base.events(tracker, project))
            // The same project on another tracker, and another project, are other work items.
            assertEquals(RecordCounts(1, 1, 0), base.refresh("https://other.example.org/api/v4", project, listOf(item(1)), "2026-03-11"))
            assertEquals(RecordCounts(1, 1, 0), base.refresh(tracker, "group/other", listOf(item(1)), "2026-03-11"))
            assertEquals(BaseCounts(3, 4, 0, 0, "2026-03-10", 4), base.counts())
        }
        val moved = full.copy(labels = listOf("state::doing", "type::feature"), workflowState = "state::doing", blocked = false, weight = 5)
        LearningStore.open(file()).use { base ->
            // The second work item is no longer listed, a third one arrives.
            assertEquals(RecordCounts(2, 1, 6), base.refresh(tracker, project, listOf(moved, item(3)), "2026-03-18"))
            assertEquals(listOf(moved, item(2), item(3)), base.items(tracker, project))
            fun event(kind: EventKind, value: String = "") = RecordedEvent(1, "2026-03-18", kind, value)
            val first = listOf(
                event(EventKind.STATE_LEFT, "state::ready"), event(EventKind.STATE_ENTERED, "state::doing"), event(EventKind.UNBLOCKED),
                event(EventKind.LABEL_REMOVED, "state::ready"), event(EventKind.LABEL_ADDED, "state::doing"), event(EventKind.WEIGHT_CHANGED, "5"),
            )
            assertEquals(first, base.events(tracker, project))
            // A refresh that changes nothing adds nothing, and the same day gives no second event.
            assertEquals(RecordCounts(2, 0, 0), base.refresh(tracker, project, listOf(moved, item(3)), "2026-03-18"))
            // A closing keeps the day the tracker gives.
            val closed = item(3, WorkItemState.CLOSED).copy(closedAt = "2026-03-19T16:00:00Z")
            assertEquals(RecordCounts(1, 0, 1), base.refresh(tracker, project, listOf(closed), "2026-03-20"))
            assertEquals(first + RecordedEvent(3, "2026-03-19", EventKind.CLOSED, fromTracker = true), base.events(tracker, project))
            assertEquals(emptyList(), base.events(tracker, "group/other"))
            assertEquals(BaseCounts(3, 5, 1, 7, "2026-03-10", 5), base.counts())
        }
    }

    /**
     * machine-learning R5: a refresh that could not read the parents keeps the parent the base knew, where one that
     * read them replaces it.
     */
    @Test
    fun keepsTheParentARefreshDidNotRead() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1).copy(parent = 9), item(2)), "2026-03-10")
            base.refresh(tracker, project, listOf(item(1), item(2).copy(parent = 9), item(3).copy(parent = 9)), "2026-03-11", parentsRead = false)
            assertEquals(listOf(9L, null, null), base.items(tracker, project).map { it.parent })
            base.refresh(tracker, project, listOf(item(1), item(2).copy(parent = 9)), "2026-03-12")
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
            assertEquals(RecordCounts(3, 3, 2), base.refresh(tracker, project, listOf(old, recent, item(3)), "2026-03-10"))
            assertEquals(listOf(old, recent, item(3)), base.items(tracker, project))
            assertEquals(
                listOf(RecordedEvent(1, "2017-04-12", EventKind.CLOSED, fromTracker = true), RecordedEvent(2, "2026-03-01", EventKind.CLOSED, fromTracker = true)),
                base.events(tracker, project),
            )
            assertEquals(BaseCounts(1, 3, 2, 2, "2026-03-10", 3), base.counts())
            // A reopening, then a closing: both stay.
            base.refresh(tracker, project, listOf(recent.copy(state = WorkItemState.OPEN, closedAt = null)), "2026-03-12")
            base.refresh(tracker, project, listOf(recent.copy(closedAt = "2026-03-14T09:00:00Z")), "2026-03-15")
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
            base.refresh(tracker, project, listOf(item(1), item(2)), "2026-03-10")
            base.refresh(tracker, project, listOf(item(1, WorkItemState.OPEN, "a")), "2026-03-11")
            base.refresh(tracker, "group/other", listOf(item(1)), "2026-03-11")
            assertEquals(2, base.removeProject(tracker, project))
            assertEquals(emptyList(), base.items(tracker, project))
            assertEquals(emptyList(), base.events(tracker, project))
            assertEquals(listOf(item(1)), base.items(tracker, "group/other"))
            assertEquals(0, base.removeProject(tracker, project))
            assertEquals(BaseCounts(1, 1, 0, 0, "2026-03-10", 1), base.counts())
        }
    }

    /**
     * machine-learning R41: the base is a file of its own, with its own schema version; a base of a newer HERMES
     * and a file that is no learning base are refused, unchanged.
     */
    @Test
    fun refusesAFileItCannotRead() {
        LearningStore.open(file()).use { it.refresh(tracker, project, listOf(item(1)), "2026-03-10") }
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

    /**
     * machine-learning R6: what the history of the tracker gives for a work item replaces, with its real days, the
     * events of the same kinds that a refresh dated, and those of an earlier reading; the other events stay, and a
     * work item that the base does not hold receives nothing.
     */
    @Test
    fun theTrackerHistoryReplacesRefreshDays() {
        fun fromTracker(day: String, kind: EventKind, value: String) = RecordedEvent(1, day, kind, value, fromTracker = true)
        val labelKinds = setOf(EventKind.LABEL_ADDED, EventKind.LABEL_REMOVED, EventKind.STATE_ENTERED, EventKind.STATE_LEFT)
        LearningStore.open(file()).use { base ->
            val before = item(1, WorkItemState.OPEN, "state::ready").copy(release = "0.1", workflowState = "state::ready")
            base.refresh(tracker, project, listOf(before, item(2)), "2026-03-10")
            base.refresh(tracker, project, listOf(before.copy(labels = listOf("state::doing"), release = "0.2", workflowState = "state::doing", weight = 3), item(2)), "2026-03-18")
            val dated = base.events(tracker, project)
            assertEquals(7, dated.size)
            assertTrue(dated.all { it.day == "2026-03-18" && !it.fromTracker })

            val read = listOf(
                fromTracker("2026-02-03", EventKind.LABEL_ADDED, "state::ready"), fromTracker("2026-02-03", EventKind.STATE_ENTERED, "state::ready"),
                fromTracker("2026-03-17", EventKind.LABEL_REMOVED, "state::ready"), fromTracker("2026-03-17", EventKind.STATE_LEFT, "state::ready"),
                fromTracker("2026-03-17", EventKind.LABEL_ADDED, "state::doing"), fromTracker("2026-03-17", EventKind.STATE_ENTERED, "state::doing"),
            )
            assertTrue(
                base.recordHistory(tracker, project, 1, "2026-03-19") { seenAt ->
                    // The instant of the last refresh that listed the work item.
                    assertEquals("2026-03-18T10:00:00Z", seenAt)
                    TrackerHistory(read, labelKinds)
                },
            )
            // The releases and the weight keep the day of the refresh: the history read gave none.
            val kept = dated.filter { it.kind !in labelKinds }
            assertEquals(listOf(EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED, EventKind.WEIGHT_CHANGED), kept.map { it.kind })
            assertEquals(kept + read, base.events(tracker, project))

            // Read again: the same, never twice. A history that gives nothing replaces nothing.
            base.recordHistory(tracker, project, 1, "2026-03-20") { TrackerHistory(read, labelKinds) }
            base.recordHistory(tracker, project, 1, "2026-03-21") { TrackerHistory(emptyList(), emptySet()) }
            assertEquals(kept + read, base.events(tracker, project))

            // A work item that the base does not hold: nothing is asked and nothing recorded.
            assertFalse(base.recordHistory(tracker, project, 9, "2026-03-19") { error("not asked") })
            assertFalse(base.recordHistory(tracker, "group/other", 1, "2026-03-19") { error("not asked") })
            // A history that is not to be recorded: nothing changes, and the work item still waits.
            assertFalse(base.recordHistory(tracker, project, 2, "2026-03-19") { null })
            assertEquals(kept + read, base.events(tracker, project))
            assertEquals(listOf(2L), base.waiting(tracker, project, 500))
        }
    }

    /**
     * machine-learning R57: every work item waits for the first reading of its history, the closed ones first, the
     * last closed first, then the open ones; one whose history was read, or that the tracker no longer has, waits no
     * more, whatever the refreshes that follow.
     */
    @Test
    fun theLastClosedWaitFirst() {
        fun closed(number: Long, at: String?) = item(number, WorkItemState.CLOSED).copy(closedAt = at)
        val items = listOf(item(1), closed(2, "2026-01-10T09:00:00Z"), closed(3, "2026-02-20T09:00:00Z"), closed(4, null), item(5))
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, items, "2026-03-10")
            base.refresh(tracker, "group/other", listOf(closed(7, "2026-03-01T09:00:00Z")), "2026-03-10")
            assertEquals(listOf(3L, 2L, 4L, 1L, 5L), base.waiting(tracker, project, 500))
            assertEquals(listOf(3L, 2L), base.waiting(tracker, project, 2))
            assertEquals(listOf(7L), base.waiting(tracker, "group/other", 500))
            assertEquals(6, base.counts().waiting)

            base.recordHistory(tracker, project, 3, "2026-03-10") { TrackerHistory(emptyList(), emptySet()) }
            base.skipHistory(tracker, project, 2, "2026-03-10")
            assertEquals(listOf(4L, 1L, 5L), base.waiting(tracker, project, 500))
            // The events of a work item passed over stay: its closing.
            assertEquals(listOf(2L, 3L), base.events(tracker, project).map { it.number })

            // The next refresh changes a work item that was read and brings a new one: only the new one joins the wait.
            base.refresh(tracker, project, items.map { if (it.number == 3L) it.copy(title = "Renamed") else it } + item(6), "2026-03-11")
            assertEquals(listOf(4L, 1L, 5L, 6L), base.waiting(tracker, project, 500))
            assertEquals(5, base.counts().waiting)
        }
    }

    /**
     * machine-learning R19: the forecasts of a release are kept day after day; a second record on a day replaces
     * the forecast of that day, and a project that leaves the base takes its forecasts with it.
     */
    @Test
    fun recordsTheForecastsOfARelease() {
        val first = RecordedForecast("0.2", "2026-03-10", "2026-05-11", "2026-06-01", "2026-06-22", 8, 4, "2026-06-30")
        val later = RecordedForecast("Later", "2026-03-10", null, null, null, 2, 0, null)
        LearningStore.open(file()).use { base ->
            assertEquals(emptyList(), base.forecasts(tracker, project))
            base.recordForecasts(tracker, project, listOf(first, later))
            base.recordForecasts(tracker, "group/other", listOf(first))
            // The same day again, after a work item was done: the forecast of the day is the last one.
            val second = first.copy(p50 = "2026-05-04", done = 5)
            base.recordForecasts(tracker, project, listOf(second))
            val next = second.copy(day = "2026-03-11", p85 = "2026-06-08", dueDate = "2026-07-15")
            base.recordForecasts(tracker, project, listOf(next))
            assertEquals(listOf(second, next, later), base.forecasts(tracker, project))
        }
        // Kept from one opening to the next; a project that leaves takes its own forecasts only.
        LearningStore.open(file()).use { base ->
            assertEquals(3, base.forecasts(tracker, project).size)
            base.removeProject(tracker, project)
            assertEquals(emptyList(), base.forecasts(tracker, project))
            assertEquals(listOf(first), base.forecasts(tracker, "group/other"))
        }
    }

    private fun holds(file: Path, text: String) = String(file.readBytes(), Charsets.ISO_8859_1).contains(text)

    /**
     * machine-learning R35: the base says what it holds of each project, for the learning page: its work items, the
     * closed ones among them, and those whose history still waits to be read.
     */
    @Test
    fun countsEachProject() {
        LearningStore.open(file()).use { base ->
            assertEquals(emptyList(), base.projects())
            base.refresh(tracker, project, listOf(item(1), item(2, WorkItemState.CLOSED), item(3, WorkItemState.CLOSED)), "2026-03-10")
            base.refresh(tracker, "group/other", listOf(item(1)), "2026-03-10")
            base.recordHistory(tracker, project, 2, "2026-03-11") { TrackerHistory(emptyList(), emptySet()) }
            assertEquals(
                listOf(ProjectCounts(tracker, project, items = 3, closed = 2, waiting = 2), ProjectCounts(tracker, "group/other", items = 1, closed = 0, waiting = 1)),
                base.projects(),
            )
        }
    }

    /**
     * machine-learning R8: "Forget what was learned" leaves nothing in the base, neither a work item, an event, a
     * forecast nor the day its record began, and nothing of their texts in its file; the base then records again,
     * from the day of the next refresh.
     */
    @Test
    fun forgetsEverything() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1).copy(title = "Export the yearly report", description = "A goal nobody else should read")), "2026-03-10")
            base.refresh(tracker, project, listOf(item(1, WorkItemState.CLOSED).copy(title = "Export the yearly report", description = "A goal nobody else should read")), "2026-03-11")
            base.recordForecasts(tracker, project, listOf(RecordedForecast("1.0", "2026-03-11", "2026-04-01", "2026-04-08", "2026-04-15", 4, 1, null)))
            assertTrue(holds(file(), "Export the yearly report") && holds(file(), "A goal nobody else should read"))
            assertTrue(base.changedSinceCopy())

            base.forget()

            assertEquals(BaseCounts(0, 0, 0, 0, null, 0), base.counts())
            assertEquals(BaseContent(0, 0, 0, null, null), base.content())
            assertEquals(emptyList(), base.forecasts(tracker, project))
            // An empty base is not copied.
            assertFalse(base.changedSinceCopy())
            assertFalse(holds(file(), "Export the yearly report") || holds(file(), "A goal nobody else should read"))

            assertEquals(RecordCounts(1, 1, 0), base.refresh(tracker, project, listOf(item(1)), "2026-03-20"))
            assertEquals(BaseCounts(1, 1, 0, 0, "2026-03-20", 1), base.counts())
        }
        // The file is still a base that opens, at the version of its format.
        LearningStore.open(file()).use { assertEquals(1, it.counts().items) }
    }

    /** machine-learning R8: a project that leaves the base leaves nothing of its texts in the file once the base is compacted. */
    @Test
    fun aProjectTakenOutLeavesNoTextInTheFile() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1).copy(description = "The plan of the excluded project")), "2026-03-10")
            base.refresh(tracker, "group/kept", listOf(item(1).copy(description = "The plan of the project kept")), "2026-03-10")
            assertEquals(1, base.removeProject(tracker, project))
            base.compact()
            assertFalse(holds(file(), "The plan of the excluded project"))
            assertTrue(holds(file(), "The plan of the project kept"))
            assertEquals(listOf(ProjectCounts(tracker, "group/kept", 1, 0, 1)), base.projects())
        }
    }
}
