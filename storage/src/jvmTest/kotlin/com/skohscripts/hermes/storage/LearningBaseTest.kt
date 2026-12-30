package com.skohscripts.hermes.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.AdjustedVectors
import com.skohscripts.hermes.core.learning.DESCRIPTION
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.Mention
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.RecordedComment
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.REPLAYED_KINDS
import com.skohscripts.hermes.core.learning.RecordedMention
import com.skohscripts.hermes.core.learning.TrackerHistory
import com.skohscripts.hermes.core.learning.mentionRules
import com.skohscripts.hermes.storage.learning.LearningDatabase
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
        assertEquals(5, version)

        val newer = file("newer.db")
        sql(newer, "CREATE TABLE learning_item (number INTEGER)", "PRAGMA user_version = 99")
        val bytes = newer.readBytes()
        val refused = assertFailsWith<StoreOpenException> { LearningStore.open(newer) }
        assertTrue("schema version 99, newer than version 5" in refused.message!!, refused.message)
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
     * machine-learning R50: the first forecast that this version records notes since when the dates are counted as they are now, which
     * a later one does not move, except the first one after the whole history was read; a base of before has no such day and nothing
     * to compare, and a project that leaves takes its own.
     */
    @Test
    fun notesSinceWhenTheDatesAreCountedSo() {
        fun forecast(day: String) = listOf(RecordedForecast("0.2", day, "2026-05-11", "2026-06-01", null, 8, 4, null))
        val file = file()
        LearningStore.open(file).use { base ->
            assertEquals(null, base.timeline(tracker, project))
            base.recordForecasts(tracker, project, forecast("2026-03-10"))
        }
        DriverManager.getConnection("jdbc:sqlite:$file").use { it.createStatement().executeUpdate("DELETE FROM learning_meta WHERE key LIKE 'forecastMethod %'") }
        LearningStore.open(file).use { base ->
            assertEquals(null, base.timeline(tracker, project))
            base.recordForecasts(tracker, project, forecast("2026-03-11"))
            base.recordForecasts(tracker, project, forecast("2026-03-12"))
            assertEquals("2026-03-11", base.timeline(tracker, project)?.since)
            assertEquals("2026-03-11", base.timeline(tracker, project)?.dayFor(null))
            for ((day, read) in listOf("2026-03-13" to true, "2026-03-14" to true, "2026-03-15" to false)) base.recordForecasts(tracker, project, forecast(day), read)
            assertEquals("2026-03-13", base.timeline(tracker, project)?.since)
            base.removeProject(tracker, project)
            base.recordForecasts(tracker, project, forecast("2026-03-16"))
            assertEquals("2026-03-16", base.timeline(tracker, project)?.since)
        }
    }

    /**
     * machine-learning R19: the forecasts of a release are kept day after day, with its corrected dates when it has
     * any; a second record on a day replaces the forecast of that day, and a project that leaves the base takes its
     * forecasts with it.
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
            val next = second.copy(day = "2026-03-11", p85 = "2026-06-08", dueDate = "2026-07-15", correctedP50 = "2026-06-15", correctedP85 = "2026-09-28")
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
                listOf(ProjectCounts(tracker, project, items = 3, closed = 2, waiting = 2, waitingClosed = 1), ProjectCounts(tracker, "group/other", items = 1, closed = 0, waiting = 1, waitingClosed = 0)),
                base.projects(),
            )
        }
    }

    /** product R39: the base keeps the first day since when a tracker learns alone, over its restarts, until it learns from the others again or leaves. */
    @Test
    fun keepsSinceWhenATrackerLearnsAlone() {
        fun days(base: LearningStore) = listOf(project, "group/other").map { base.aloneSince(tracker, it) }
        val file = file()
        LearningStore.open(file).use { base ->
            for (one in listOf(project, "group/other")) base.refresh(tracker, one, listOf(item(1)), "2026-03-10")
            for (day in listOf("2026-03-11", "2026-03-12")) base.learnsAlone(tracker, project, true, day)
            base.learnsAlone(tracker, "group/other", false, "2026-03-11")
            assertEquals(listOf("2026-03-11", null), days(base))
        }
        LearningStore.open(file).use { base ->
            base.learnsAlone(tracker, project, true, "2026-03-13")
            assertEquals(listOf("2026-03-11", null), days(base))
            base.learnsAlone(tracker, project, false, "2026-03-14")
            for (one in listOf(project, "group/other")) base.learnsAlone(tracker, one, true, "2026-03-15")
            assertEquals(listOf("2026-03-15", "2026-03-15"), days(base))
            base.removeProject(tracker, project)
            assertEquals(listOf(null, "2026-03-15"), days(base))
        }
    }

    /** product R37: the base keeps that the releases of a tracker teach nothing, until a profile says otherwise or the project leaves. */
    @Test
    fun keepsWhoseReleasesTeachNothing() {
        fun apart(base: LearningStore) = listOf(project, "group/other").map { base.isApart(tracker, it) }
        val file = file()
        LearningStore.open(file).use { base ->
            for (one in listOf(project, "group/other")) base.refresh(tracker, one, listOf(item(1)), "2026-03-10")
            base.keepApart(tracker, project, true)
            base.keepApart(tracker, "group/other", false)
        }
        LearningStore.open(file).use { base ->
            assertEquals(listOf(true, false), apart(base))
            base.keepApart(tracker, project, false)
            base.keepApart(tracker, "group/other", true)
            assertEquals(listOf(false, true), apart(base))
            base.removeProject(tracker, "group/other")
            assertEquals(listOf(false, false), apart(base))
        }
    }

    /**
     * machine-learning R67, R68: the base keeps, for each profile, the projects it held when the selection was last saved, and
     * the last measure of what each project brings; a project that leaves takes both with it, and one that was not there does not.
     */
    @Test
    fun keepsWhatASelectionSawAndMeasured() {
        LearningStore.open(file()).use { base ->
            for (one in listOf(project, "group/other", "group/third")) base.refresh(tracker, one, listOf(item(1)), "2026-03-10")
            assertEquals(emptySet(), base.seen(tracker, project))
            base.markSeen(tracker, project, "2026-03-11")
            for (measure in listOf("first", "second")) base.saveMeasure(tracker, project, measure)
            base.refresh(tracker, "group/fourth", listOf(item(1)), "2026-03-12")
            assertEquals(0, base.removeProject(tracker, "group/never"))
            assertEquals(setOf(project, "group/other", "group/third").map { BaseProject(tracker, it) }.toSet(), base.seen(tracker, project))
            assertEquals(listOf("second", null), listOf(project, "group/other").map { base.measure(tracker, it) })
            base.removeProject(tracker, "group/other")
            assertEquals(setOf(project, "group/third").map { BaseProject(tracker, it) }.toSet(), base.seen(tracker, project))
            assertEquals(null, base.measure(tracker, project))
        }
        assertFalse(holds(file(), "group/other").also { LearningStore.open(file()).use { it.compact() } } && holds(file(), "group/other"))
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
            assertEquals(listOf(ProjectCounts(tracker, "group/kept", 1, 0, 1, 0)), base.projects())
        }
    }

    /**
     * machine-learning R20, R64: the replay of the past reads the work items of a project without their texts, nor those
     * closed without being done, and the events of the kinds it asks; a refresh that says a work item was refused after
     * all takes it out, and so does one that no longer lists it. The time that remains asks for those closed without being done too.
     */
    @Test
    fun givesWhatTheReplayReads() {
        val done = item(2, WorkItemState.CLOSED, "state::review").copy(closedAt = "2026-03-01T10:00:00Z", release = "0.3", workflowState = "state::review")
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1), done, item(3, WorkItemState.CLOSED).copy(notDelivered = true)), "2026-03-10")
            base.refresh(tracker, "group/other", listOf(item(1)), "2026-03-10")
            assertEquals(listOf(true), base.items(tracker, project).filter { it.number == 3L }.map { it.notDelivered })
            val created = "2026-01-05T09:00:00Z"
            assertEquals(
                listOf(FlowItem(1, createdAt = created), FlowItem(2, open = false, closedAt = "2026-03-01T10:00:00Z", workflowState = "state::review", release = "0.3", createdAt = created)),
                base.flow(tracker, project),
            )
            assertEquals(listOf(1L, 2L, 3L), base.flow(tracker, project, refused = true).map { it.id })
            base.refresh(tracker, project, listOf(item(1, WorkItemState.OPEN, "a").copy(release = "0.4"), done.copy(notDelivered = true)), "2026-03-11")
            assertEquals(listOf(1L), base.flow(tracker, project).map { it.id })
            assertEquals(listOf(EventKind.CLOSED, EventKind.RELEASE_ENTERED), base.events(tracker, project, REPLAYED_KINDS).map { it.kind })
            assertEquals(3, base.events(tracker, project).size)
            // One that the tracker no longer lists stays in the base, and is in no forecast.
            base.refresh(tracker, project, listOf(done), "2026-03-12")
            assertEquals(listOf(2L), base.flow(tracker, project).map { it.id })
            assertEquals(3, base.items(tracker, project).size)
        }
    }

    private fun version(file: Path) = DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
        c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getLong(1) } }
    }

    /**
     * machine-learning R41: a base written at the first version of the format, which held neither comments nor
     * mentions, is upgraded when it is opened and keeps what it held.
     */
    @Test
    fun upgradesABaseOfTheFirstVersion() {
        LearningStore.open(file()).use { it.refresh(tracker, project, listOf(item(1)), "2026-03-10") }
        sql(
            file(), "DROP TABLE learning_texts", "DROP TABLE learning_prediction", "DROP TABLE learning_training", "DROP TABLE learning_comment", "DROP TABLE learning_mention", "ALTER TABLE learning_item DROP COLUMN not_delivered",
            "ALTER TABLE learning_forecast DROP COLUMN corrected_p50", "ALTER TABLE learning_forecast DROP COLUMN corrected_p85", "PRAGMA user_version = 1",
        )
        LearningStore.open(file()).use { base ->
            assertEquals(listOf(item(1)), base.items(tracker, project))
            assertEquals(1, base.recordComments(tracker, project, mapOf(1L to RecentComments(listOf(HumanComment("Ana Example", "Seen", "2026-03-10T09:00:00Z")))), "2026-03-11"))
            assertEquals(1, base.counts().comments)
        }
        assertEquals(5, version(file()))
    }

    /** The rows of each of [tables], each column by its name, as SQLite holds them. */
    private fun rows(file: Path, tables: Collection<String>): Map<String, List<Map<String, Any?>>> = DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
        tables.associateWith { table ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT * FROM $table ORDER BY rowid").use { r ->
                    buildList { while (r.next()) add((1..r.metaData.columnCount).associate { r.metaData.getColumnName(it) to r.getObject(it) }) }
                }
            }
        }
    }

    /**
     * machine-learning R41: a base of the second version, made with its own schema and with rows in each of its tables,
     * loses none of them, whether its file is opened or its rows are restored: every column has the value it had. It knew
     * neither the work items closed without being done nor the corrected dates: the next refresh says which ones were not
     * done.
     */
    @Test
    fun upgradesABaseOfTheSecondVersion() {
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file()}")
        LearningDatabase.Schema.migrate(driver, 0, 2)
        driver.close()
        val item = "'$tracker', '$project'"
        sql(
            file(), "PRAGMA user_version = 2",
            "INSERT INTO learning_item VALUES ($item, 1, 'Item 1', 'Text of 1', 'OPEN', '[\"a\"]', '[\"ana\"]', 3, 'lee', '1.0', 7, '2026-01-05T09:00:00Z', NULL, '2026-04-01', 'state::to do', 1, '[\"#2\"]', '2026-03-09', '2026-03-10T10:00:00Z', '2026-03-10')",
            "INSERT INTO learning_item VALUES ($item, 2, 'Item 2', 'Text of 2', 'CLOSED', '[]', '[]', NULL, NULL, NULL, NULL, '2026-01-05T09:00:00Z', '2026-03-01T10:00:00Z', NULL, NULL, 0, '[]', '2026-03-09', '2026-03-10T10:00:00Z', NULL)",
            "INSERT INTO learning_event (tracker, project, number, day, kind, value, from_tracker) VALUES ($item, 1, '2026-02-01', 'RELEASE_ENTERED', '1.0', 1), ($item, 2, '2026-03-01', 'CLOSED', '', 0)",
            "INSERT INTO learning_forecast VALUES ($item, '1.0', '2026-03-09', '2026-04-01', '2026-04-08', NULL, 3, 1, '2026-04-30'), ($item, '1.0', '2026-03-10', '2026-04-02', '2026-04-09', '2026-05-01', 4, 1, NULL)",
            "INSERT INTO learning_meta VALUES ('since', '2026-03-09'), ('revision', '12')",
            "INSERT INTO learning_comment (tracker, project, number, at, body) VALUES ($item, 1, '2026-03-02T10:00:00Z', 'After #2')",
            "INSERT INTO learning_mention (tracker, project, number, origin, day, kind, target_project, target, sentence) VALUES ($item, 1, 'description', '2026-03-02', 'WORK_ITEM', '$project', 2, 'After #2')",
        )
        val tables = listOf("learning_item", "learning_event", "learning_forecast", "learning_meta", "learning_comment", "learning_mention")
        val before = rows(file(), tables)
        assertEquals(listOf(2, 2, 2, 2, 1, 1), before.values.map { it.size })
        val saved = ByteArrayOutputStream()
        DriverManager.getConnection("jdbc:sqlite:${file()}").use { Rows.write(it, saved) }

        LearningStore.open(file()).close()
        LearningStore.fromRows(file("restored.db"), saved.toByteArray().inputStream()).close()
        for (upgraded in listOf(file(), file("restored.db"))) {
            assertEquals(5, version(upgraded))
            val after = rows(upgraded, tables)
            assertEquals(before, after.mapValues { (table, rows) -> rows.map { row -> row.filterKeys { it in before.getValue(table).first() } } })
            assertEquals(setOf<Any?>(0), after.getValue("learning_item").map { it["not_delivered"] }.toSet())
        }
        LearningStore.open(file()).use { base ->
            assertEquals(listOf(1L, 2L), base.flow(tracker, project).map { it.id })
            assertEquals(listOf(null, null), base.forecasts(tracker, project).map { it.correctedP50 })
            base.refresh(tracker, project, base.items(tracker, project).map { it.copy(notDelivered = it.number == 2L) }, "2026-03-11")
            assertEquals(listOf(1L), base.flow(tracker, project).map { it.id })
        }
    }

    /**
     * machine-learning R19: the base keeps the first thing a page said of a subject on a day, for any use, then what happened; a
     * page read again changes nothing, and a copy is due only when something was added. They leave with their project (R8).
     */
    @Test
    fun keepsWhatThePagesSaid() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1)), "2026-03-10")
            fun said() = base.predictions(tracker, project, "ML5")
            for ((day, said) in listOf("2026-03-10" to "a", "2026-03-10" to "b", "2026-03-11" to "c")) base.recordPrediction(tracker, project, "ML5", "1.0", day, said)
            base.recordPrediction(tracker, project, "ML1", "1", "2026-03-10", "d")
            assertEquals(listOf(Prediction("1.0", "2026-03-10", "a"), Prediction("1.0", "2026-03-11", "c")), said())
            assertEquals(3, base.content().predictions)
            val copied = base.snapshot(file("copy.db"))
            base.copied(copied.revision)
            assertEquals(3, copied.content.predictions)
            base.recordPrediction(tracker, project, "ML5", "1.0", "2026-03-11", "e")
            assertFalse(base.changedSinceCopy())
            base.settle(tracker, project, "ML5", listOf(said().first().copy(outcome = "7")), "2026-04-01")
            assertTrue(base.changedSinceCopy())
            assertEquals(listOf("7", null), said().map { it.outcome })
            base.removeProject(tracker, project)
            assertEquals(emptyList(), said())
        }
    }

    /**
     * machine-learning R62: the last training that ended on each day is kept, for the 730 most recent days that have one, and the last
     * one that failed until another ends; "Forget what was learned" deletes them (R8).
     */
    @Test
    fun keepsTheTrainings() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1)), "2026-03-10")
            fun train(at: String, failure: String? = null) = base.recordTraining(tracker, project, "ML5", TrainingRun(at, 12, "refresh", 1234, at.takeIf { failure == null }, failure))
            fun kept() = base.trainings(tracker, project, "ML5").map { it.at to it.failure }
            train("2026-03-10T09:00:00Z")
            train("2026-03-10T10:00:00Z")
            for (hour in 11..12) train("2026-03-10T$hour:00:00Z", failure = "no")
            assertEquals(listOf("2026-03-10T12:00:00Z" to "no", "2026-03-10T10:00:00Z" to null), kept())
            train("2026-03-11T09:00:00Z")
            assertEquals(listOf("2026-03-11T09:00:00Z" to null, "2026-03-10T10:00:00Z" to null), kept())
            for (day in 1L..730L) train("${java.time.LocalDate.parse("2026-03-11").plusDays(day)}T09:00:00Z")
            assertEquals(730 to "2026-03-12T09:00:00Z", kept().size to kept().last().first)
            base.forget()
            assertEquals(emptyList(), kept())
        }
    }

    /**
     * machine-learning R8, R42, R60: the base keeps what the last training made of the texts of each project, and owes no copy for it; no copy holds it. It goes with
     * the comments it was learned from, with its project, and with all that is forgotten.
     */
    @Test
    fun keepsWhatWasLearnedFromTheTextsApart() {
        val mark = "what the texts gave"
        fun texts(day: String, start: Float = 100.5f) = KeptTexts(day, AdjustedVectors(longArrayOf(-7, 12), mark.toByteArray() + ByteArray(512 - mark.length) { (it - 128).toByte() }, start), """{"of":"$day"}""")
        fun read(base: LearningStore, project: String = this.project) = base.texts(tracker, project)?.let { listOf(it.day, it.trials, it.vectors.seeds.toList(), it.vectors.vectors.toList(), it.vectors.start) }
        fun KeptTexts.all() = listOf(day, trials, vectors.seeds.toList(), vectors.vectors.toList(), vectors.start)
        LearningStore.open(file()).use { base ->
            for (one in listOf(project, "group/other")) {
                base.refresh(tracker, one, listOf(item(1)), "2026-03-10")
                base.recordComments(tracker, one, mapOf(1L to RecentComments(listOf(said(1, "First")))), "2026-03-10")
            }
            assertNull(base.texts(tracker, project))
            base.copied(base.snapshot(file("before.db")).revision)
            base.saveTexts(tracker, project, texts("2026-03-10"))
            base.saveTexts(tracker, "group/other", texts("2026-03-11"))
            base.saveTexts(tracker, project, texts("2026-03-12", 99f))
            assertEquals(texts("2026-03-12", 99f).all(), read(base))
            assertFalse(base.changedSinceCopy())
            assertTrue(holds(file(), mark))
            val copy = base.snapshot(file("copy.db"))
            assertFalse(holds(copy.file, mark))
            LearningStore.open(copy.file).use { assertEquals(base.content() to null, it.content() to it.texts(tracker, project)) }
            assertEquals(mapOf(1L to listOf(kept(1, "First")), 2L to emptyList()), base.comments(tracker, project, listOf(1, 2)))

            assertEquals(1, base.removeComments(tracker, project))
            assertNull(base.texts(tracker, project))
            assertEquals(1, base.removeProject(tracker, "group/other"))
            assertNull(base.texts(tracker, "group/other"))
            base.saveTexts(tracker, project, texts("2026-03-13"))
            base.forget()
            assertNull(base.texts(tracker, project))
            assertFalse(holds(file(), mark))
        }
    }

    private fun said(day: Int, text: String) = HumanComment("Ana Example", text, "2026-03-0${day}T10:00:00Z")

    private fun kept(day: Int, text: String) = RecordedComment("2026-03-0${day}T10:00:00Z", text)

    /**
     * machine-learning R39: the comments people wrote among the last notes of a work item are kept with their text
     * and their instant, without their author. The recent ones replace those from the time they start at: an edited
     * comment gets its new text, one the tracker no longer gives leaves, and the older ones stay; those read with
     * the history replace every comment up to their latest. A profile that reads none takes them out of the file, a
     * project that leaves takes its own, and forgetting takes all.
     */
    @Test
    fun keepsTheCommentsPeopleWrote() {
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1), item(2)), "2026-03-10")
            // All the notes of the work item. A work item the base does not hold is passed over.
            val first = mapOf(1L to RecentComments(listOf(said(1, "First"), said(2, "Second"))), 9L to RecentComments(listOf(said(1, "Elsewhere"))))
            assertEquals(1, base.recordComments(tracker, project, first, "2026-03-10"))
            assertEquals(mapOf(1L to listOf(kept(1, "First"), kept(2, "Second"))), base.comments(tracker, project))
            assertFalse(holds(file(), "Ana Example"))
            assertEquals(0, base.recordComments(tracker, project, first, "2026-03-10"))

            // The last notes start on the 2nd: its comment was edited, one arrives, and the first stays.
            val next = RecentComments(listOf(said(2, "Second, edited"), said(3, "Third")), since = "2026-03-02T09:00:00Z")
            assertEquals(1, base.recordComments(tracker, project, mapOf(1L to next), "2026-03-11"))
            assertEquals(listOf(kept(1, "First"), kept(2, "Second, edited"), kept(3, "Third")), base.comments(tracker, project)[1])
            // A comment the tracker no longer gives leaves.
            assertEquals(1, base.recordComments(tracker, project, mapOf(1L to next.copy(comments = listOf(said(3, "Third")))), "2026-03-11"))
            assertEquals(listOf(kept(1, "First"), kept(3, "Third")), base.comments(tracker, project)[1])

            // Read with the history: every comment up to the latest one read, and those a refresh read since.
            assertTrue(base.recordOlderComments(tracker, project, 1, listOf(said(2, "Second, read again"), said(1, "First, as it is")), "2026-03-12"))
            assertEquals(listOf(kept(1, "First, as it is"), kept(2, "Second, read again"), kept(3, "Third")), base.comments(tracker, project)[1])
            assertFalse(base.recordOlderComments(tracker, project, 1, emptyList(), "2026-03-12"))
            assertEquals(3, base.counts().comments)
            assertEquals(3, base.content().comments)

            base.refresh(tracker, "group/kept", listOf(item(1)), "2026-03-10")
            base.recordComments(tracker, "group/kept", mapOf(1L to RecentComments(listOf(said(1, "Kept elsewhere")))), "2026-03-10")
            assertEquals(3, base.removeComments(tracker, project))
            assertEquals(0, base.removeComments(tracker, project))
            base.compact()
            assertFalse(holds(file(), "First, as it is"))
            assertTrue(holds(file(), "Kept elsewhere"))
            assertEquals(1, base.removeProject(tracker, "group/kept"))
            assertEquals(0, base.counts().comments)

            base.recordComments(tracker, project, first, "2026-03-13")
            base.forget()
            assertEquals(0, base.counts().comments)
            assertFalse(holds(file(), "Second"))
        }
    }

    /**
     * machine-learning R40: the mentions of a description are kept with the day of the text: the day the work item
     * was created when it enters the base, the day of the refresh for a mention that arrives later; a mention that
     * stays keeps its day, and one that leaves the text leaves the base. Those of a comment bear the day of the
     * comment. When the rule reads otherwise, a project followed since, every text is read again.
     */
    @Test
    fun keepsTheMentionsOfTheTexts() {
        val link = Regex("/-/(?:issues|work_items)/(\\d+)")
        val rules = mentionRules(project, emptySet(), link, Regex("""requests\.example\.org/issues/(\d+)"""))
        fun described(text: String) = item(1).copy(description = text)
        val other = item(7).copy(description = "Uses group/lib#3.")
        fun refresh(base: LearningStore, text: String, day: String, with: com.skohscripts.hermes.core.learning.MentionRules = rules) =
            base.recordRefresh(tracker, project, listOf(described(text), other), day, "${day}T10:00:00Z", mentions = with)
        LearningStore.open(file()).use { base ->
            refresh(base, "Needs #7 first.", "2026-03-10")
            assertEquals(listOf(RecordedMention(1, DESCRIPTION, "2026-01-05", Mention(MentionKind.WORK_ITEM, project, 7, "Needs #7 first."))), base.mentions(tracker, project))

            refresh(base, "Needs #7 first. See https://requests.example.org/issues/104 too.", "2026-03-12")
            assertEquals(listOf("2026-01-05" to 7L, "2026-03-12" to 104L), base.mentions(tracker, project).map { it.day to it.mention.number })
            refresh(base, "See https://requests.example.org/issues/104 too.", "2026-03-13")
            assertEquals(listOf("2026-03-12" to 104L), base.mentions(tracker, project).map { it.day to it.mention.number })

            val asked = mapOf(1L to RecentComments(listOf(HumanComment("Ana Example", "Same as #7? Not sure.", "2026-03-11T08:00:00Z"))))
            assertEquals(1, base.recordComments(tracker, project, asked, "2026-03-13", rules))
            assertEquals(
                RecordedMention(1, "2026-03-11T08:00:00Z", "2026-03-11", Mention(MentionKind.WORK_ITEM, project, 7, "Same as #7?")),
                base.mentions(tracker, project).last(),
            )
            assertEquals(2, base.counts().mentions)

            // Another project is followed, and the requests are no longer read: every text is read again.
            val wider = mentionRules(project, setOf("group/lib"), link, null)
            refresh(base, "See https://requests.example.org/issues/104 too.", "2026-03-14", wider)
            assertEquals(0, base.recordComments(tracker, project, asked, "2026-03-14", wider))
            assertEquals(
                listOf(Triple(1L, "2026-03-11", 7L), Triple(7L, "2026-01-05", 3L)),
                base.mentions(tracker, project).map { Triple(it.number, it.day, it.mention.number) },
            )
            assertEquals("group/lib", base.mentions(tracker, project).last().mention.project)

            // A project that leaves takes its mentions.
            base.removeProject(tracker, project)
            assertEquals(0, base.counts().mentions)
        }
    }

    /**
     * machine-learning R7, R8: the base knows the learning sources that the profile of a project had read, with the
     * day of each reading, and the reading of a source is no refresh of a followed project. A source that is no
     * longer listed leaves the base with its texts, unless a profile follows the project or another one lists it.
     */
    @Test
    fun keepsTheSourcesOfAProfile() {
        fun LearningStore.source(project: String, day: String) = recordRefresh(tracker, project, listOf(item(1).copy(description = "The plan of $project")), day, "${day}T10:00:00Z", followed = false)
        LearningStore.open(file()).use { base ->
            base.refresh(tracker, project, listOf(item(1)), "2026-03-10")
            base.source("group/lib", "2026-03-12")
            base.markSource(tracker, project, "group/lib", "2026-03-12")
            base.source("group/shared", "2026-03-12")
            base.markSource(tracker, project, "group/shared", "2026-03-12")
            base.markSource(tracker, "group/other", "group/shared", "2026-03-11")
            // The project of another profile, which this one lists as a source too.
            base.refresh(tracker, "group/followed", listOf(item(1)), "2026-03-11")
            base.markSource(tracker, project, "group/followed", "2026-03-12")
            base.markSource(tracker, project, "group/lib", "2026-03-13")

            assertEquals(mapOf("group/followed" to "2026-03-12", "group/lib" to "2026-03-13", "group/shared" to "2026-03-12"), base.sources(tracker, project))
            assertEquals(mapOf("group/shared" to "2026-03-11"), base.sources(tracker, "group/other"))
            assertEquals(emptyMap(), base.sources("https://other.example.org/api/v4", project))
            // The last refresh the base recorded is the one of a followed project.
            assertEquals("2026-03-11", base.content().lastDay)

            assertEquals(1, base.removeSource(tracker, project, "group/lib"))
            assertEquals(0, base.removeSource(tracker, project, "group/shared"))
            assertEquals(0, base.removeSource(tracker, project, "group/followed"))
            assertEquals(emptyMap(), base.sources(tracker, project))
            assertEquals(listOf("group/app", "group/followed", "group/shared"), base.projects().map { it.project })
            base.compact()
            assertFalse(holds(file(), "The plan of group/lib"))
            // The last profile that listed it takes it out.
            assertEquals(1, base.removeSource(tracker, "group/other", "group/shared"))
            // An excluded project is followed no more: listed again as a source then taken out, it leaves.
            base.removeProject(tracker, "group/followed")
            base.source("group/followed", "2026-03-14")
            base.markSource(tracker, project, "group/followed", "2026-03-14")
            assertEquals(1, base.removeSource(tracker, project, "group/followed"))
            assertEquals(listOf("group/app"), base.projects().map { it.project })
        }
    }
}
