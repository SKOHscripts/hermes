package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.DESCRIPTION
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.Mention
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.RecordedComment
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.forecastsOf
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.RecordedMention
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecordTest {
    private val dir = createTempDirectory("record-test")
    private val err = mutableListOf<String>()
    // The example profile without its `learning` object: the record is on without a word of the profile.
    private val example = parseProfile(File("../profiles/example.json").readText()).copy(learning = null)
    private val settings = example.deliveryTracker

    private fun clock(day: String) = Clock.fixed(Instant.parse("${day}T10:00:00Z"), ZoneOffset.UTC)

    private fun base() = LearningStore.open(dir.resolve(LEARNING_FILE))

    /** A refresh of [day] with the record of [profile]; whether the profile has one. */
    private suspend fun refresh(profile: Profile, day: String, vararg items: WorkItem): Boolean =
        LocalStore.open(dir.resolve("hermes.db"), clock(day)).use { store ->
            val record = openRecord(profile, dir, err::add, clock(day))
            record.use { refreshCache(InMemoryTracker(items.toList()), store, settings, profile.tracking(), it) }
            record != null
        }

    /**
     * machine-learning R38: without a word of the profile, the history is recorded at each refresh, in the base of
     * the data directory: every work item, open or closed, and what changed since the refresh before; the
     * application says at its start that it records, and a demo records nothing.
     */
    @Test
    fun recordsWithLearningOff() = runTest {
        val one = WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("state::ready"), milestone = "0.2", createdAt = "2026-01-05T09:00:00Z")
        val two = WorkItem(2, "Two", WorkItemState.CLOSED, "", closedAt = "2025-11-03T09:00:00Z")
        assertTrue(refresh(example, "2026-03-10", one, two))
        refresh(example, "2026-03-18", one.copy(labels = listOf("state::doing")), two)
        base().use { base ->
            assertEquals(listOf("state::doing" to WorkItemState.OPEN, null to WorkItemState.CLOSED), base.items(settings.apiUrl, settings.project).map { it.workflowState to it.state })
            assertEquals(
                listOf(
                    RecordedEvent(2, "2025-11-03", EventKind.CLOSED, fromTracker = true),
                    RecordedEvent(1, "2026-03-18", EventKind.STATE_LEFT, "state::ready"), RecordedEvent(1, "2026-03-18", EventKind.STATE_ENTERED, "state::doing"),
                    RecordedEvent(1, "2026-03-18", EventKind.LABEL_REMOVED, "state::ready"), RecordedEvent(1, "2026-03-18", EventKind.LABEL_ADDED, "state::doing"),
                ),
                base.events(settings.apiUrl, settings.project),
            )
            assertEquals(BaseCounts(1, 2, 1, 5, "2026-03-10", 2), base.counts())
        }
        assertEquals(emptyList(), err)

        // The application opens the base of its data directory and says so; a demo has none.
        val out = mutableListOf<String>()
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/xdg", "HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN))
        val running = assertIs<Launch.Running>(launch(listOf("--profile", exampleProfile()), env, MemoryKeyring(), out::add, err::add) { null })
        running.stop()
        val file = dir.resolve("xdg/hermes/$LEARNING_FILE")
        assertTrue(file.exists())
        assertTrue("The history of the work items is recorded in $file at each refresh (profile key learning.record)." in out, out.toString())
        out.clear()
        assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), out::add, err::add, invented = ::smallProject) { null }).stop()
        assertTrue(out.none { "recorded" in it }, out.toString())
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R5: the record keeps the parent that the hierarchy of a refresh gives, and the one it knew
     * when the tracker refuses the hierarchy.
     */
    @Test
    fun recordsTheParentsOfTheHierarchy() = runTest {
        val demo = settings.copy(project = DemoData.PROJECT)
        val profile = example.copy(deliveryTracker = demo)
        val fake = DemoData.fake(TEST_TOKEN)
        val tracker = GitLabTracker(demo.apiUrl, demo.project, TEST_TOKEN, mockClient(fake), retries = 0)
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(profile, dir, err::add)!!.use { record ->
                refreshCache(tracker, store, demo, profile.tracking(), record)
                fake.failingQueries = setOf("Hierarchy", "LastComments")
                refreshCache(tracker, store, demo, profile.tracking(), record)
            }
        }
        base().use { base ->
            val kept = base.items(demo.apiUrl, demo.project)
            assertEquals(12, kept.size)
            assertEquals(mapOf(3L to 2L), kept.filter { it.parent != null }.associate { it.number to it.parent!! })
            assertEquals(0, fake.writeAttempts)
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R38: a profile that turns the record off adds nothing to the base, which stays as it is, and
     * creates none; the application then says nothing of a record.
     */
    @Test
    fun recordsNothingWhenOff() = runTest {
        val off = example.copy(learning = LearningSettings(record = false))
        assertFalse(refresh(off, "2026-03-10", WorkItem(1, "One", WorkItemState.OPEN, "")))
        assertFalse(dir.resolve(LEARNING_FILE).exists())
        // A base recorded before stays, byte for byte.
        refresh(example, "2026-03-10", WorkItem(1, "One", WorkItemState.OPEN, ""))
        val bytes = dir.resolve(LEARNING_FILE).readBytes()
        assertFalse(refresh(off, "2026-03-18", WorkItem(1, "One", WorkItemState.CLOSED, ""), WorkItem(2, "Two", WorkItemState.OPEN, "")))
        assertContentEquals(bytes, dir.resolve(LEARNING_FILE).readBytes())

        val file = File(exampleProfile())
        file.writeText(file.readText().replace("\"record\": true", "\"record\": false").also { assertTrue("\"record\": false" in it) })
        val out = mutableListOf<String>()
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/xdg", "HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN))
        assertIs<Launch.Running>(launch(listOf("--profile", file.path), env, MemoryKeyring(), out::add, err::add) { null }).stop()
        assertTrue(dir.resolve("xdg/hermes/hermes.db").exists() && !dir.resolve("xdg/hermes/$LEARNING_FILE").exists())
        assertTrue(out.none { "recorded" in it }, out.toString())
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R8: a project that the profile excludes leaves the base at the next refresh, with its events,
     * and is not recorded; the other projects stay.
     */
    @Test
    fun anExcludedProjectLeavesTheBase() = runTest {
        val item = WorkItem(1, "One", WorkItemState.OPEN, "")
        refresh(example, "2026-03-10", item)
        refresh(example, "2026-03-11", item.copy(labels = listOf("a")))
        base().use { it.recordRefresh(settings.apiUrl, "group/other", listOf(RecordedItem(1, "Other", "", WorkItemState.OPEN)), "2026-03-11", "2026-03-11T10:00:00Z") }
        // Another project excluded: it leaves, and the project of the profile is recorded as before.
        base().use { assertEquals(BaseCounts(2, 2, 0, 1, "2026-03-10", 2), it.counts()) }
        refresh(example.copy(learning = LearningSettings(excluded = listOf("group/other"))), "2026-03-12", item.copy(labels = listOf("a", "b")))
        base().use { assertEquals(BaseCounts(1, 1, 0, 2, "2026-03-10", 1), it.counts()) }
        // The project of the profile excluded: nothing of it stays.
        refresh(example.copy(learning = LearningSettings(excluded = listOf(settings.project))), "2026-03-13", item)
        base().use { base ->
            assertEquals(emptyList(), base.items(settings.apiUrl, settings.project))
            assertEquals(emptyList(), base.events(settings.apiUrl, settings.project))
            assertEquals(BaseCounts(0, 0, 0, 0, "2026-03-10", 0), base.counts())
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R41: a base that this HERMES cannot read, written by a newer one, or that fails during a
     * refresh, stops nothing: the reason goes to the error output, the cache is refreshed, and the file is left as
     * it is.
     */
    @Test
    fun aBaseThatFailsStopsNothing() = runTest {
        fun newer(file: java.nio.file.Path) = java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
            c.createStatement().use { s -> s.execute("CREATE TABLE learning_item (number INTEGER)"); s.execute("PRAGMA user_version = 99") }
        }
        val file = dir.resolve(LEARNING_FILE)
        newer(file)
        val bytes = file.readBytes()
        assertNull(openRecord(example, dir, err::add))
        assertEquals(2, err.size, err.toString())
        assertTrue(err[0].startsWith("learning base $file: "), err[0])
        assertEquals("The history of the work items is not recorded during this run.", err[1])
        assertContentEquals(bytes, file.readBytes())
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/xdg", "HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN))
        Files.createDirectories(dir.resolve("xdg/hermes"))
        newer(dir.resolve("xdg/hermes/$LEARNING_FILE"))
        assertIs<Launch.Running>(launch(listOf("--profile", exampleProfile()), env, MemoryKeyring(), {}, err::add) { null }).stop()
        assertEquals(4, err.size, err.toString())

        // A base that fails once open: the refresh ends, and says why nothing was recorded.
        err.clear()
        Files.delete(file)
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(example, dir, err::add)!!.use { record ->
                file.writeText("This is not a database, and it is longer than the header of one: ".repeat(8))
                val counts = refreshCache(InMemoryTracker(listOf(WorkItem(1, "One", WorkItemState.OPEN, ""))), store, settings, example.tracking(), record)
                assertEquals(RefreshCounts(1, 1, 0, 0), counts)
                assertEquals(1, store.workItems(settings.apiUrl, settings.project).size)
            }
        }
        assertEquals(1, err.size, err.toString())
        assertTrue(err.single().startsWith("learning base: "), err.single())
    }

    /**
     * machine-learning R19: at the end of a refresh, the base keeps the forecast of each open release as the pages
     * give it, with its work items, the done ones and its due date, and with its corrected dates once the past was
     * replayed; a second refresh of the day replaces it, and a closed release has none.
     */
    @Test
    fun recordsTheForecastOfEachOpenRelease() = runTest {
        val milestones = listOf(Milestone(1, "0.1", false, "2026-01-01", "2026-02-28"), Milestone(2, "0.2", true, "2026-03-01", "2026-06-30"))
        // Two work items closed each week of the six before the refresh, and three left open in the release.
        val closed = (0 until 12).map {
            val day = java.time.LocalDate.parse("2026-02-09").plusDays(7L * (it / 2) + it % 2)
            WorkItem(10L + it, "Done $it", WorkItemState.CLOSED, "", milestone = if (it < 4) "0.1" else "0.2", closedAt = "${day}T09:00:00Z")
        }
        val open = (1L..3L).map { WorkItem(it, "Open $it", WorkItemState.OPEN, "", milestone = "0.2") }
        fun tracker(items: List<WorkItem>): GitLabTracker {
            val fake = FakeGitLab(TEST_TOKEN).apply { addProject(settings.project, items, milestones) }
            return GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
        }
        lateinit var shown: List<RecordedForecast>
        LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-23")).use { store ->
            openRecord(example, dir, err::add, clock("2026-03-23"))!!.use { record ->
                refreshCache(tracker(closed + open), store, settings, example.tracking(), record)
                // What the pages compute from the same cache on the same day.
                val rows = releases(
                    example, store.workItems(settings.apiUrl, settings.project), store.milestones(settings.apiUrl, settings.project), kotlinx.datetime.LocalDate.parse("2026-03-23"),
                    store.stateDurations(settings.apiUrl, settings.project), historyRead = false,
                ).rows
                shown = forecastsOf(rows, "2026-03-23")
                val done = open.first().copy(state = WorkItemState.CLOSED, closedAt = "2026-03-23T09:30:00Z")
                refreshCache(tracker(closed + done + open.drop(1)), store, settings, example.tracking(), record)
            }
        }
        val first = shown.single()
        assertEquals(RecordedForecast("0.2", "2026-03-23", first.p50, first.p85, first.p95, scope = 11, done = 8, dueDate = "2026-06-30"), first)
        assertTrue(first.p50 != null && first.p50!! <= first.p85!! && first.p85!! <= first.p95!!, first.toString())
        base().use { base ->
            // The second refresh of the day, one more work item done: one forecast for the day, the last.
            val kept = base.forecasts(settings.apiUrl, settings.project).single()
            assertEquals(first.copy(p50 = kept.p50, p85 = kept.p85, p95 = kept.p95, done = 9, correctedP50 = kept.correctedP50, correctedP85 = kept.correctedP85), kept)
            // The past was replayed after the first refresh: the second one has the corrected dates.
            assertEquals(listOf(null, null), listOf(first.correctedP50, first.correctedP85))
            assertTrue(kept.correctedP50!! <= kept.correctedP85!!, kept.toString())
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R39, R40: a refresh reads into the base the comments people wrote among the last notes of
     * each work item, with their text and their instant, without their author and without the notes of the tracker
     * itself, and the work items that the descriptions and the comments name, by reads only. A profile whose
     * `learning.comments` is false keeps none: those of the project leave the base and its file at the next refresh.
     */
    @Test
    fun recordsTheCommentsAndTheMentions() = runTest {
        val one = WorkItem(1, "One", WorkItemState.OPEN, "", description = "Needs #2 first.", createdAt = "2026-01-05T09:00:00Z")
        val two = WorkItem(2, "Two", WorkItemState.OPEN, "", createdAt = "2026-01-06T09:00:00Z")
        val fake = FakeGitLab(TEST_TOKEN).apply {
            addProject(settings.project, listOf(one, two))
            setNotes(
                settings.project, 2,
                HumanComment("Ana Example", "Is it the same as #1? Not sure.", "2026-03-09T08:00:00Z") to false,
                HumanComment("Tracker", "changed the labels", "2026-03-09T09:00:00Z") to true,
            )
        }
        val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
        suspend fun refresh(profile: Profile): CommentsRead? = LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-10")).use { store ->
            openRecord(profile, dir, err::add, clock("2026-03-10"))!!.use { record ->
                refreshCache(tracker, store, settings, profile.tracking(), record)
                record.commentsRead
            }
        }
        assertIs<CommentsRead.Read>(refresh(example))
        base().use { base ->
            assertEquals(mapOf(2L to listOf(RecordedComment("2026-03-09T08:00:00Z", "Is it the same as #1? Not sure."))), base.comments(settings.apiUrl, settings.project))
            assertEquals(
                listOf(
                    RecordedMention(1, DESCRIPTION, "2026-01-05", Mention(MentionKind.WORK_ITEM, settings.project, 2, "Needs #2 first.")),
                    RecordedMention(2, "2026-03-09T08:00:00Z", "2026-03-09", Mention(MentionKind.WORK_ITEM, settings.project, 1, "Is it the same as #1?")),
                ),
                base.mentions(settings.apiUrl, settings.project),
            )
        }
        val file = dir.resolve(LEARNING_FILE)
        fun holds(text: String) = String(file.readBytes(), Charsets.ISO_8859_1).contains(text)
        assertTrue(holds("Not sure."))
        assertFalse(holds("Ana Example"))
        assertFalse(holds("changed the labels"))

        // The comments are turned off: those of the project leave the base and its file, with what they named.
        refresh(example.copy(learning = LearningSettings(comments = false)))
        base().use { base ->
            assertEquals(emptyMap(), base.comments(settings.apiUrl, settings.project))
            // The mention of the description stays: it is a text of the work item.
            assertEquals(listOf(1L), base.mentions(settings.apiUrl, settings.project).map { it.number })
        }
        assertFalse(holds("Not sure."))
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
    }
}
