package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedComment
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The learning sources of a profile: other projects of its tracker, read for the learning base only. */
class SourcesTest {
    private val dir = createTempDirectory("sources-test")
    private val err = mutableListOf<String>()
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val settings = example.deliveryTracker
    private val library = "example-group/library"

    private fun profile(vararg sources: String, excluded: List<String> = emptyList()) = example.copy(learning = LearningSettings(sources = sources.toList(), excluded = excluded))

    private fun clock(day: String) = Clock.fixed(Instant.parse("${day}T10:00:00Z"), ZoneOffset.UTC)

    private fun base() = LearningStore.open(dir.resolve(LEARNING_FILE))

    private val one = WorkItem(1, "One", WorkItemState.OPEN, "", description = "Waits for $library#5.", createdAt = "2026-01-05T09:00:00Z")
    private val five = WorkItem(5, "Five", WorkItemState.CLOSED, "", description = "The plan of the library, asked in ${settings.project}#1.", createdAt = "2026-01-02T09:00:00Z", closedAt = "2026-02-20T09:00:00Z")
    private val six = WorkItem(6, "Six", WorkItemState.OPEN, "", createdAt = "2026-01-03T09:00:00Z")

    /** A tracker that holds the project of the profile and the library, the second with a history and a comment. */
    private fun trackers() = FakeGitLab(TEST_TOKEN).apply {
        addProject(settings.project, listOf(one))
        addProject(library, listOf(five, six))
        addHistory(library, 5, labels = listOf(HistoryEvent(1, true, "2026-02-01T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-20T08:59:00Z", "state::ready")))
        setNotes(library, 6, HumanComment("Ana Example", "Seen with #5.", "2026-03-09T08:00:00Z") to false)
    }

    private fun tracker(fake: FakeGitLab) = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)

    private fun connector(fake: FakeGitLab) = sourceConnector { source -> GitLabTracker(settings.apiUrl, source, TEST_TOKEN, mockClient(fake), retries = 0) }

    /** A refresh of [day] with the record of [profile], its first reading and the reading of its sources ended; then [check]. */
    private suspend fun refresh(profile: Profile, fake: FakeGitLab, day: String, check: suspend (Record, LocalStore) -> Unit = { _, _ -> }) {
        LocalStore.open(dir.resolve("hermes.db"), clock(day)).use { store ->
            openRecord(profile, dir, err::add, clock(day))!!.use { record ->
                record.connect = connector(fake)
                // The whole history of the project was read once (storage R30): what waits of it is read after each refresh.
                store.replaceHistory(settings.apiUrl, settings.project, emptyMap(), emptyList())
                refreshCache(tracker(fake), store, settings, profile.tracking(), record)
                record.catchUp(tracker(fake), store).join()
                check(record, store)
            }
        }
    }

    private fun holds(text: String) = String(dir.resolve(LEARNING_FILE).readBytes(), Charsets.ISO_8859_1).contains(text)

    /**
     * machine-learning R7: after a refresh, the work items of a learning source enter the base with their history,
     * their comments and what their texts mention, by reads only, and the cache holds nothing of them; its
     * connector refuses a write before anything is sent. A source is read once a day. The project of the profile
     * and a path listed twice are no more sources, and what a text names in a project the base follows is kept.
     * With the comments turned off in the profile, those of a source leave the base as those of the project do.
     */
    @Test
    fun readsTheLearningSourcesWithoutWriting() = runTest {
        val fake = trackers()
        val listed = profile(library, settings.project, library)
        refresh(listed, fake, "2026-03-18") { record, store ->
            assertEquals(listOf(library), record.sources)
            assertEquals(mapOf(library to "2026-03-18"), record.sourcesRead())
            assertEquals(emptyList(), store.workItems(settings.apiUrl, library))
            val refused = assertFailsWith<TrackerException> { connector(fake)(library).addComment(5, "A word") }
            assertIs<TrackerError.DryRun>(refused.reason)
        }
        base().use { base ->
            assertEquals(listOf(5L, 6L), base.items(settings.apiUrl, library).map { it.number })
            assertEquals(
                listOf(
                    RecordedEvent(5, "2026-02-20", EventKind.CLOSED, fromTracker = true),
                    RecordedEvent(5, "2026-02-01", EventKind.LABEL_ADDED, "state::ready", fromTracker = true),
                    RecordedEvent(5, "2026-02-01", EventKind.STATE_ENTERED, "state::ready", fromTracker = true),
                    RecordedEvent(5, "2026-02-20", EventKind.LABEL_REMOVED, "state::ready", fromTracker = true),
                    RecordedEvent(5, "2026-02-20", EventKind.STATE_LEFT, "state::ready", fromTracker = true),
                ),
                base.events(settings.apiUrl, library),
            )
            assertEquals(mapOf(6L to listOf(RecordedComment("2026-03-09T08:00:00Z", "Seen with #5."))), base.comments(settings.apiUrl, library))
            // Each project names the work items of the other by its path, and its own by their number alone.
            assertEquals(listOf(Triple(1L, library, 5L)), base.mentions(settings.apiUrl, settings.project).map { Triple(it.number, it.mention.project, it.mention.number) })
            assertEquals(
                listOf(Triple(5L, settings.project, 1L), Triple(6L, library, 5L)),
                base.mentions(settings.apiUrl, library).map { Triple(it.number, it.mention.project, it.mention.number) },
            )
            assertEquals(0, base.counts().waiting)
        }

        // Read once a day: what arrives in the source is seen the day after.
        val seven = WorkItem(7, "Seven", WorkItemState.OPEN, "", createdAt = "2026-03-18T09:30:00Z")
        fake.addProject(library, listOf(five, six, seven))
        refresh(listed, fake, "2026-03-18")
        base().use { assertEquals(listOf(5L, 6L), it.items(settings.apiUrl, library).map { item -> item.number }) }
        refresh(listed, fake, "2026-03-19") { record, _ -> assertEquals(mapOf(library to "2026-03-19"), record.sourcesRead()) }
        base().use { assertEquals(listOf(5L, 6L, 7L), it.items(settings.apiUrl, library).map { item -> item.number }) }

        // A profile that keeps no comment keeps none of its sources either, in the base nor in its file.
        assertTrue(holds("Seen with #5."))
        refresh(listed.copy(learning = listed.learning!!.copy(comments = false)), fake, "2026-03-20")
        base().use { assertEquals(emptyMap(), it.comments(settings.apiUrl, library)) }
        assertFalse(holds("Seen with #5."))
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R7: a source that the tracker refuses is skipped, said on the error output and kept for the
     * learning page, and the other sources are read; it is tried again at the next refresh.
     */
    @Test
    fun aSourceThatCannotBeReadIsSkippedAndNamed() = runTest {
        val fake = trackers()
        val missing = "example-group/missing"
        val listed = profile(missing, library)
        refresh(listed, fake, "2026-03-18") { record, _ ->
            val why = record.sourceFailures.getValue(missing)
            assertTrue(why.isNotEmpty())
            assertEquals(setOf(missing), record.sourceFailures.keys)
            assertEquals(listOf("learning base: the source $missing could not be read: $why"), err)
            assertEquals(mapOf(library to "2026-03-18"), record.sourcesRead())
        }
        base().use { assertEquals(listOf(5L, 6L), it.items(settings.apiUrl, library).map { item -> item.number }) }

        err.clear()
        fake.addProject(missing, listOf(WorkItem(1, "Found", WorkItemState.OPEN, "")))
        refresh(listed, fake, "2026-03-18") { record, _ ->
            assertEquals(emptyMap(), record.sourceFailures)
            assertEquals(mapOf(library to "2026-03-18", missing to "2026-03-18"), record.sourcesRead())
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R7, R8: a source taken out of the list leaves the base and its file at the next refresh, and
     * an excluded project is no source.
     */
    @Test
    fun aSourceTakenOutOfTheListLeavesTheBase() = runTest {
        val fake = trackers()
        refresh(profile(library), fake, "2026-03-18")
        assertTrue(holds("The plan of the library"))

        refresh(profile(), fake, "2026-03-18") { record, _ -> assertEquals(emptyMap(), record.sourcesRead()) }
        base().use { base ->
            assertEquals(emptyList(), base.items(settings.apiUrl, library))
            assertEquals(listOf(settings.project), base.projects().map { it.project })
        }
        assertFalse(holds("The plan of the library"))

        refresh(profile(library, excluded = listOf(library)), fake, "2026-03-18") { record, _ -> assertEquals(emptyList(), record.sources) }
        base().use { assertEquals(emptyList(), it.items(settings.apiUrl, library)) }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R35: the learning page gets what HERMES said of the base while it opened, and not what the
     * record says later in the run, which the error output alone receives.
     */
    @Test
    fun keepsForThePageWhatTheStartSaidOnly() = runTest {
        Files.writeString(dir.resolve(LEARNING_FILE), "no base")
        val missing = "example-group/missing"
        val stores = openStores(profile(missing), mapOf("XDG_DATA_HOME" to dir.toString()), dir, null, err::add)!!
        try {
            val start = stores.saidOfTheBase
            assertEquals(err, start)
            assertTrue(start.isNotEmpty())
            val record = stores.record!!
            record.connect = connector(trackers())
            assertEquals(0, record.readSources())
            assertEquals(start.size + 1, err.size)
            assertTrue("the source $missing could not be read" in err.last())
            assertEquals(start, stores.saidOfTheBase)
        } finally {
            stores.record?.close()
            stores.store.close()
        }
    }
}
