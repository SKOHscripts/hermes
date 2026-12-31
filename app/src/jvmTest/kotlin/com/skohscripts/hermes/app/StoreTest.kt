package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.ChildTask
import com.skohscripts.hermes.core.backlog.CutReading
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.LastComment
import com.skohscripts.hermes.core.backlog.NO_TRACKING
import com.skohscripts.hermes.core.backlog.TrackedItem
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.providers.deliveryTracker
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.sql.DriverManager
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreTest {
    private val dir = createTempDirectory("store-test")
    private val err = mutableListOf<String>()
    private val settings = DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", DemoData.PROJECT)

    private suspend fun run(vararg args: String, env: Map<String, String>) =
        launch(args.toList(), env + ("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN), MemoryKeyring(), {}, err::add) { null }

    private fun permissions(path: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))

    /** storage R14: the store is `hermes.db` in the data directory, from XDG_DATA_HOME or the home directory, created for the user only. */
    @Test
    fun opensTheStoreInTheDataDirectory() = runTest {
        assertEquals(dir.resolve("xdg/hermes"), dataDirectory(mapOf("XDG_DATA_HOME" to "$dir/xdg", "HOME" to "$dir/home")))
        assertEquals(dir.resolve("home/.local/share/hermes"), dataDirectory(mapOf("XDG_DATA_HOME" to "", "HOME" to "$dir/home")))
        assertEquals(Path.of(System.getProperty("user.home"), ".local/share/hermes"), dataDirectory(emptyMap()))

        val running = assertIs<Launch.Running>(run("--profile", exampleProfile(), env = inClear(mapOf("XDG_DATA_HOME" to "$dir/xdg"))))
        try {
            assertTrue(dir.resolve("xdg/hermes/hermes.db").exists())
            assertEquals("rwx------", permissions(dir.resolve("xdg/hermes")))
            // This profile turns off the reading that HERMES starts by itself (storage R28): the cache waits for a refresh.
            assertNull(running.store.refreshedAt(settings.apiUrl, settings.project))
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)

        // A directory that exists keeps its permissions, and its file its data.
        val shared = Files.createDirectories(dir.resolve("shared/hermes"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwxr-xr-x")))
        openStore(mapOf("XDG_DATA_HOME" to "$dir/shared"), err::add)!!.use { it.replaceProjectCache("t", "p", listOf(WorkItem(1, "Kept", WorkItemState.OPEN, "")), emptyList()) }
        openStore(mapOf("XDG_DATA_HOME" to "$dir/shared"), err::add)!!.use { assertEquals(listOf("Kept"), it.workItems("t", "p").map { item -> item.title }) }
        assertEquals("rwxr-xr-x", permissions(shared))
    }

    /** storage R14, R37: a directory that cannot be created, or a file of a newer HERMES, stops the start with the message, the copy to go back to and code 2; --version opens nothing. */
    @Test
    fun stopsWhenTheStoreDoesNotOpen() = runTest {
        val blocked = dir.resolve("blocked").apply { writeText("a file where the data directory should be") }
        assertEquals(Launch.Exit(2), run("--profile", exampleProfile(), env = mapOf("XDG_DATA_HOME" to "$blocked")))
        assertTrue(err.single().startsWith("local database $blocked/hermes/hermes.db: "), err.single())

        err.clear()
        val newer = Files.createDirectories(dir.resolve("newer/hermes")).resolve("hermes.db")
        DriverManager.getConnection("jdbc:sqlite:$newer").use { c -> c.createStatement().use { it.execute("PRAGMA user_version = 99") } }
        assertEquals(Launch.Exit(2), run("--profile", exampleProfile(), env = inClear(mapOf("XDG_DATA_HOME" to "$dir/newer"))))
        assertEquals(
            "local database $newer: The local database $newer has schema version 99, newer than version <known> that this HERMES knows: open it with a newer HERMES.",
            // Which version it knows is for StorageTest to say.
            err.single().replace(Regex("(?<=newer than version )\\d+"), "<known>"),
        )

        // The copy that the upgrade kept is named, the newest that this HERMES knows (storage R37).
        err.clear()
        val copy = Files.createDirectories(newer.resolveSibling("backups")).resolve("hermes-v11-2026-12-29.db").apply { writeText("a copy") }
        copy.resolveSibling("hermes-v98-2026-12-30.db").writeText("another")
        assertEquals(Launch.Exit(2), run("--profile", exampleProfile(), env = inClear(mapOf("XDG_DATA_HOME" to "$dir/newer"))))
        assertEquals("To go back to this HERMES, put the copy $copy in the place of that file: what was done since that copy is lost.", err.last())
        assertEquals(2, err.size)

        assertEquals(Launch.Exit(0), run("--version", env = mapOf("XDG_DATA_HOME" to "$dir/unused")))
        assertTrue(!dir.resolve("unused").exists())
    }

    /** storage R16: a refresh that ends after one that began later gives its counts, and leaves the cache and the learning base as that one left them. */
    @Test
    fun leavesWhatALaterRefreshKept() = runTest {
        fun item(number: Long, title: String) = WorkItem(number, title, WorkItemState.OPEN, "")
        val profile = parseProfile(File("../profiles/example.json").readText()).copy(deliveryTracker = settings)
        LocalStore.open(dir.resolve("overtaken.db")).use { store ->
            openRecord(profile, dir, err::add)!!.use { record ->
                fun titles() = store.workItems(settings.apiUrl, settings.project).map { it.title }
                val slow = object : DeliveryTracker by InMemoryTracker(emptyList()) {
                    // A milestone changes while this one reads: the refresh that follows begins later and ends before it.
                    override suspend fun workItems(): List<WorkItem> {
                        refreshCache(InMemoryTracker(listOf(item(1, "After"))), store, settings, NO_TRACKING, record)
                        return listOf(item(1, "Before"), item(2, "Moved since"))
                    }
                }
                assertEquals(RefreshCounts(2, 2, 0, 0), refreshCache(slow, store, settings, NO_TRACKING, record))
                assertEquals(listOf("After"), titles())
                assertEquals(1, record.state().counts.items)
                refreshCache(InMemoryTracker(listOf(item(1, "Next"))), store, settings, NO_TRACKING, record)
                assertEquals(listOf("Next"), titles())
            }
        }
        assertEquals(emptyList(), err)
    }

    /** storage R15: the demo's store is in a temporary folder outside the data directory, refreshed before the first request and deleted at the stop. */
    @Test
    fun demoKeepsItsStoreInATemporaryFile() = runTest {
        val before = temporaryStores()
        val out = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), mapOf("XDG_DATA_HOME" to "$dir/demo"), MemoryKeyring(), out::add, err::add, invented = ::smallProject) { null })
        val created = temporaryStores() - before
        try {
            assertEquals(1, created.size)
            val api = out[0].substringAfter("Demo tracker at ").substringBefore(",")
            assertEquals(DemoData.workItems.map { it.title }, running.store.workItems(api, DemoData.PROJECT).map { it.title })
            assertNotNull(running.store.refreshedAt(api, DemoData.PROJECT))
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
        assertTrue(!created.single().exists())
        assertTrue(!dir.resolve("demo").exists())
        assertEquals(emptyList(), err)
    }

    /** storage R16: a refresh replaces the cache with the items and the milestones read, gives the four counts, and writes nothing. */
    @Test
    fun refreshReplacesTheCacheByReadsOnly() = runTest {
        val fake = DemoData.fake(TEST_TOKEN)
        val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake))
        LocalStore.open(dir.resolve("refresh.db")).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, listOf(WorkItem(98, "Gone", WorkItemState.OPEN, ""), WorkItem(99, "Gone too", WorkItemState.CLOSED, "")), emptyList())
            val counts = refreshCache(tracker, store, settings, NO_TRACKING, null)
            val open = DemoData.workItems.count { it.state == WorkItemState.OPEN }
            assertEquals(RefreshCounts(items = 12, open = open, closed = 12 - open, pruned = 2), counts)
            assertEquals(tracker.workItems(), store.workItems(settings.apiUrl, settings.project))
            assertEquals(tracker.milestones(), store.milestones(settings.apiUrl, settings.project))
            assertEquals(0, fake.writeAttempts)

            // A tracker without the milestones capability is not asked for them.
            val milestone = Milestone(3, "Q1", open = true)
            val plain = InMemoryTracker(listOf(WorkItem(1, "Only", WorkItemState.OPEN, "")), listOf(milestone))
            assertEquals(RefreshCounts(1, 1, 0, 11), refreshCache(plain, store, settings, NO_TRACKING, null))
            assertEquals(listOf(milestone), store.milestones(settings.apiUrl, settings.project))
            val without = object : DeliveryTracker by plain {
                override val capabilities = plain.capabilities - Capability.MILESTONES
                override suspend fun milestones(): List<Milestone> = error("not asked")
            }
            assertEquals(RefreshCounts(1, 1, 0, 0), refreshCache(without, store, settings, NO_TRACKING, null))
            assertEquals(emptyList(), store.milestones(settings.apiUrl, settings.project))
        }
    }

    /** storage R16, R19: a refresh gives each work item its entry days, by the tracking of the profile, and records the state it left. */
    @Test
    fun refreshFollowsTheEntryDays() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val item = WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("state::doing"), milestone = "0.2", createdAt = "2026-01-05T09:00:00Z", updatedAt = "2026-03-10T15:00:00Z")
        val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-03-18T10:00:00Z"), java.time.ZoneOffset.UTC)
        LocalStore.open(dir.resolve("tracked.db"), clock).use { store ->
            fun cached() = store.workItems(settings.apiUrl, settings.project).single()
            refreshCache(InMemoryTracker(listOf(item)), store, settings, profile.tracking(), null)
            // First sight: the creation for the release, the last update for the state.
            assertEquals(item.copy(releaseSince = "2026-01-05", stateSince = "2026-03-10"), cached())
            val moved = item.copy(labels = listOf("state::blocked"), updatedAt = "2026-03-18T08:00:00Z")
            refreshCache(InMemoryTracker(listOf(moved)), store, settings, profile.tracking(), null)
            assertEquals(moved.copy(releaseSince = "2026-01-05", stateSince = "2026-03-18", blockedSince = "2026-03-18"), cached())
            assertEquals(listOf(StateDuration("state::doing", 8)), store.stateDurations(settings.apiUrl, settings.project))
        }
    }

    /** storage R25: the stays of a work item closed without being done are not among the durations that the reading replaces (product R12). */
    @Test
    fun leavesTheStaysOfWhatWasNotDelivered() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText()).copy(notDelivered = listOf("duplicate"))
        val items = listOf("done", "duplicate").mapIndexed { index, label -> WorkItem(index + 1L, label, WorkItemState.CLOSED, "", labels = listOf(label)) }
        val fake = com.skohscripts.hermes.conformance.FakeGitLab(TEST_TOKEN).apply {
            addProject(settings.project, items)
            for ((number, left) in listOf(1L to "2026-02-08", 2L to "2026-03-01")) {
                addHistory(settings.project, number, labels = listOf(HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::doing"), HistoryEvent(2, false, "${left}T08:00:00Z", "state::doing")), milestones = emptyList())
            }
        }
        val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
        val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-03-18T10:00:00Z"), java.time.ZoneOffset.UTC)
        LocalStore.open(dir.resolve("not-delivered.db"), clock).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, items, emptyList(), profile.tracking())
            backfillHistory(tracker, store, settings, profile.dependencies, profile.requestLink, null)
            assertEquals(listOf(StateDuration("state::doing", 5)), store.stateDurations(settings.apiUrl, settings.project))
        }
    }

    /**
     * storage R25: the reading of the history corrects the entry days that the events settle, clears the blocked day of an item that
     * does not bear the blocked label, rebuilds the durations, skips an item the tracker no longer has, and changes nothing when the
     * project cannot be read or the cache is empty.
     */
    @Test
    fun readsTheHistoryOfTheTracker() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val one = WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("state::doing", "scope::must-have"), milestone = "0.2")
        val two = WorkItem(2, "Two", WorkItemState.OPEN, "", labels = listOf("state::ready"), milestone = "0.2")
        val fake = com.skohscripts.hermes.conformance.FakeGitLab(TEST_TOKEN).apply {
            addProject(settings.project, listOf(one, two))
            addHistory(
                settings.project, 1,
                labels = listOf(
                    HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-10T08:00:00Z", "state::ready"),
                    HistoryEvent(3, true, "2026-02-10T08:00:01Z", "state::doing"), HistoryEvent(4, true, "2026-02-11T08:00:00Z", "scope::must-have"),
                ),
                milestones = listOf(HistoryEvent(5, true, "2026-02-01T08:00:00Z", "0.2")),
            )
        }
        fun tracker(token: String) = GitLabTracker(settings.apiUrl, settings.project, token, mockClient(fake), retries = 0)
        val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-03-18T10:00:00Z"), java.time.ZoneOffset.UTC)
        LocalStore.open(dir.resolve("history.db"), clock).use { store ->
            fun days() = store.workItems(settings.apiUrl, settings.project).associate { it.number to EntryDays(it.releaseSince, it.stateSince, it.blockedSince) }
            // Nothing cached: nothing read, nothing dated.
            assertEquals(BackfillCounts(0, 0, 0, 0), backfillHistory(tracker(TEST_TOKEN), store, settings, profile.dependencies, profile.requestLink, null))
            assertNull(store.historyReadAt(settings.apiUrl, settings.project))

            // What the refreshes recorded: the same days for the three items, the third one gone from the tracker since.
            val recorded = EntryDays("2026-01-05", "2026-03-10", "2026-03-10")
            store.replaceProjectCache(settings.apiUrl, settings.project, listOf(one, two, WorkItem(3, "Three", WorkItemState.OPEN, "", milestone = "0.2")), emptyList(), track = { _, item, _ ->
                TrackedItem(item.copy(releaseSince = recorded.release, stateSince = recorded.state, blockedSince = recorded.blocked), StateDuration("state::doing", 99))
            })
            // A token that is refused, missing or that a request cannot carry is an error of the project: nothing is written.
            for (token in listOf("another-token", "", "left\rright")) assertFailsWith<TrackerException> { backfillHistory(tracker(token), store, settings, profile.dependencies, profile.requestLink, null) }
            // What answers in place of the tracker does so for every work item.
            for (fault in listOf(Fault.Body("<html>"), Fault.Redirect("https://proxy.example.org/sign-in"))) {
                fake.fault = fault
                assertFailsWith<TrackerException> { backfillHistory(tracker(TEST_TOKEN), store, settings, profile.dependencies, profile.requestLink, null) }
            }
            fake.fault = null
            assertEquals(mapOf(1L to recorded, 2L to recorded, 3L to recorded), days())
            assertEquals(3, store.stateDurations(settings.apiUrl, settings.project).size)
            assertNull(store.historyReadAt(settings.apiUrl, settings.project))

            assertEquals(BackfillCounts(2, 1, 1, 1), backfillHistory(tracker(TEST_TOKEN), store, settings, profile.dependencies, profile.requestLink, null))
            assertEquals(
                mapOf(
                    // The events settle the release and the state; no item bears the blocked label of the profile.
                    1L to EntryDays("2026-02-01", "2026-02-10", null),
                    // No event: the days recorded stay, but the blocked one.
                    2L to recorded.copy(blocked = null),
                    3L to recorded,
                ),
                days(),
            )
            assertEquals(listOf(StateDuration("state::ready", 7)), store.stateDurations(settings.apiUrl, settings.project))
            assertEquals(clock.instant(), store.historyReadAt(settings.apiUrl, settings.project))
            // Read again: the same.
            assertEquals(BackfillCounts(2, 1, 1, 1), backfillHistory(tracker(TEST_TOKEN), store, settings, profile.dependencies, profile.requestLink, null))
            assertEquals(listOf(StateDuration("state::ready", 7)), store.stateDurations(settings.apiUrl, settings.project))
        }
    }

    /**
     * storage R25: a reading that the tracker stops changes nothing and keeps what it read; the next one asks for the work items left and for
     * those that changed since, and leaves the store that one reading in one go leaves. One that follows asks for what changed only.
     */
    @Test
    fun goesOnFromACutReading() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-03-18T10:00:00Z"), java.time.ZoneOffset.UTC)
        // Each work item was in "state::doing" from 2 February, for as many days as its number, then in "state::ready".
        val stays = (1L..11L).associateWith { it }.toMutableMap()
        val releases = (1L..11L).associateWith { "0.2" }.toMutableMap()
        val asked = mutableListOf<Long>()
        var answers = 0
        var wait: Long? = 3600
        val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override suspend fun milestoneEvents(number: Long): List<HistoryEvent> {
                if (asked.size == answers) throw TrackerException(TrackerError.LimitReached(wait))
                asked += number
                return listOf(HistoryEvent(1, true, "2026-02-01T08:00:00Z", releases.getValue(number)))
            }

            override suspend fun labelEvents(number: Long): List<HistoryEvent> {
                val left = "${java.time.LocalDate.of(2026, 2, 2).plusDays(stays.getValue(number))}T08:00:00Z"
                return listOf(HistoryEvent(2, true, "2026-02-02T08:00:00Z", "state::doing"), HistoryEvent(3, false, left, "state::doing"), HistoryEvent(4, true, left, "state::ready"))
            }
        }
        fun item(number: Long, changed: String = "2026-03-01T08:00:00Z") =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = listOf("state::ready"), milestone = releases[number], updatedAt = changed)
        /** What the pages use of the history: the days of the work items, the durations and the time of the reading. */
        fun shown(store: LocalStore) = Triple(
            store.workItems(settings.apiUrl, settings.project).associate { it.number to EntryDays(it.releaseSince, it.stateSince, it.blockedSince) },
            store.stateDurations(settings.apiUrl, settings.project), store.historyReadAt(settings.apiUrl, settings.project),
        )
        /** A reading whose tracker answers for [items] work items before its limit; the work items it was asked for are in [asked]. */
        suspend fun read(store: LocalStore, items: Int = Int.MAX_VALUE, dependencies: DependencySettings? = profile.dependencies): BackfillCounts {
            asked.clear()
            answers = items
            return backfillHistory(tracker, store, settings, dependencies, profile.requestLink, null)
        }
        LocalStore.open(dir.resolve("cut.db"), clock).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, (1L..10L).map { item(it) }, emptyList(), track = { _, item, _ -> TrackedItem(item, StateDuration("state::ready", 99)) })
            val before = shown(store)
            /** A reading that the limit stops after [items] work items: how far the store says that it is. */
            suspend fun cut(items: Int): CutReading? {
                assertEquals(wait, assertIs<TrackerError.LimitReached>(assertFailsWith<TrackerException> { read(store, items) }.reason).seconds)
                return store.cutReading(settings)
            }
            assertEquals(CutReading(0, 10), cut(items = 0))
            assertEquals(CutReading(4, 10), cut(items = 4))
            assertEquals(before, shown(store))

            // Before the next one, work item 2 changed, 3 left the project, 11 came, and the milestone of 4 was renamed, which leaves its time of
            // change alone; the tracker then stops it again, without a time.
            stays[2] = 20
            releases[4] = "0.2.0"
            val changed = listOf(item(1), item(2, "2026-03-02T08:00:00Z")) + (4L..11L).map { item(it) }
            store.replaceProjectCache(settings.apiUrl, settings.project, changed, emptyList(), profile.tracking())
            wait = null
            assertEquals(CutReading(5, 10), cut(items = 4))
            assertEquals(listOf(2L, 4L, 5L, 6L), asked)

            assertEquals(BackfillCounts(10, 10, 10, 0), read(store))
            assertEquals((7L..11L).toList(), asked)
            assertNull(store.cutReading(settings))
            LocalStore.open(dir.resolve("whole.db"), clock).use { whole ->
                whole.replaceProjectCache(settings.apiUrl, settings.project, changed, emptyList(), profile.tracking())
                read(whole)
                assertEquals(shown(whole), shown(store))
            }
            // The next one asks for nothing, as nothing changed; one that follows a change of the workflow states, for every work item.
            assertEquals(BackfillCounts(10, 10, 10, 0), read(store))
            assertEquals(emptyList(), asked)
            read(store, dependencies = profile.dependencies!!.let { it.copy(workflowStates = it.workflowStates + "state::done") })
            assertEquals(changed.map { it.number }, asked)
        }
    }

    /**
     * storage R35: a reading asks for the histories of the 50 work items that come next; one that the answer leaves out is read alone, as are
     * the 50 of a call that fails; the limit of requests stops the reading, which goes on from what it read.
     */
    @Test
    fun asksForFiftyWorkItemsAhead() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val asked = mutableListOf<List<Long>>()
        val alone = mutableListOf<Long>()
        var limited = true
        val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> {
                asked += numbers
                if (asked.size == 2) throw TrackerException(TrackerError.HttpStatus(500))
                if (asked.size == 3 && limited) throw TrackerException(TrackerError.LimitReached(3600))
                return numbers.filter { it != 7L }.associateWith { ReadHistory(emptyList(), emptyList()) }
            }

            override suspend fun milestoneEvents(number: Long) = emptyList<HistoryEvent>().also { alone += number }
            override suspend fun labelEvents(number: Long) = emptyList<HistoryEvent>()
        }
        LocalStore.open(dir.resolve("ahead.db")).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, (1L..120L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "") }, emptyList())
            suspend fun read() = backfillHistory(tracker, store, settings, profile.dependencies, profile.requestLink, null)
            assertFailsWith<TrackerException> { read() }
            assertEquals(listOf(50, 50, 20), asked.map { it.size })
            assertEquals(listOf(7L) + (51L..100L), alone)
            assertEquals(CutReading(100, 120), store.cutReading(settings))

            limited = false
            asked.clear()
            alone.clear()
            assertEquals(120, read().items)
            assertEquals(listOf((101L..120L).toList()), asked)
            assertEquals(emptyList(), alone)
        }
    }

    /**
     * storage R25: the closed work items are read first, the last closed first, then the open ones. One that the tracker refuses is
     * asked for once more after the others, unless the tracker no longer has it, then skipped, while the tracker still gives the events of
     * the one read last, or of one of the two before when it no longer has that one; when it does not, the reading stops with what it said
     * then. A reading that has read nothing yet stops at the third refusal, or at the last work item. The progress is told at each work
     * item, and what was read is kept after every 100.
     */
    @Test
    fun tellsARefusedItemFromATrackerThatIsDown() = runTest {
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val refused = TrackerError.HttpStatus(500)
        val asked = mutableListOf<Long>()
        var refuses: (Long) -> TrackerError? = { null }
        val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override suspend fun milestoneEvents(number: Long): List<HistoryEvent> {
                asked += number
                refuses(number)?.let { throw TrackerException(it) }
                return emptyList()
            }

            override suspend fun labelEvents(number: Long): List<HistoryEvent> = refuses(number)?.let { throw TrackerException(it) } ?: emptyList()
        }
        fun closed(number: Long, day: Int) = WorkItem(number, "Item $number", WorkItemState.CLOSED, "", closedAt = "2026-03-0${day}T08:00:00Z")
        val few = listOf(WorkItem(1, "Item 1", WorkItemState.OPEN, ""), closed(2, day = 1), closed(3, day = 5), WorkItem(4, "Item 4", WorkItemState.OPEN, ""))
        val told = mutableListOf<Pair<Int, Int>>()

        /** The work items asked for by a first reading of [items], and what it gives or what stops it. */
        suspend fun reading(items: List<WorkItem>, refusal: (Long) -> TrackerError?): Pair<List<Long>, Any> = LocalStore.open(kotlin.io.path.createTempDirectory("refused").resolve("local.db")).use { store ->
            asked.clear()
            told.clear()
            refuses = refusal
            store.replaceProjectCache(settings.apiUrl, settings.project, items, emptyList())
            val given = try {
                backfillHistory(tracker, store, settings, profile.dependencies, profile.requestLink, null) { read, all, _ -> told += read to all }
            } catch (e: TrackerException) {
                e.reason to store.cutReading(settings)?.read
            }
            asked.toList() to given
        }
        assertEquals(listOf(3L, 2L, 1L, 4L) to BackfillCounts(4, 0, 0, 0), reading(few) { null })
        assertEquals((0..3).map { it to 4 }, told)
        assertEquals(listOf(3L, 2L, 1L, 4L, 3L, 2L) to BackfillCounts(2, 0, 0, 2), reading(few) { if (it in 2L..3L) refused else null })
        // A failure in passing: the work item is read all the same.
        assertEquals(listOf(3L, 2L, 1L, 4L, 1L) to BackfillCounts(4, 0, 0, 0), reading(few) { if (it == 1L && asked.size == 3) refused else null })
        // The tracker no longer has the work item, nor the one read last.
        fun gone(vararg from: Pair<Long, Int>): (Long) -> TrackerError? = { number -> TrackerError.WorkItemNotFound(number).takeIf { from.any { (it, asks) -> it == number && asked.size >= asks } } }
        assertEquals(listOf(3L, 2L, 1L, 4L) to BackfillCounts(3, 0, 0, 1), reading(few, gone(2L to 3, 1L to 3)))
        // It has none of those read any more: it is the project that is out of reach.
        assertEquals(TrackerError.WorkItemNotFound(4).message to 3, (reading(few) { number -> TrackerError.WorkItemNotFound(number).takeIf { asked.size > 3 } }.second as Pair<*, *>).let { (it.first as TrackerError).message to it.second })
        // From the third work item on, the tracker answers nothing.
        assertEquals(listOf(3L, 2L, 1L) to (refused to 2), reading(few) { if (asked.size > 2) refused else null })
        assertEquals(listOf(3L, 2L, 1L) to (refused to 0), reading(few) { refused })
        assertEquals(listOf(3L) to (refused to 0), reading(few.filter { it.number == 3L }) { refused })

        // What the store holds while the 121st of 150 work items is asked for.
        LocalStore.open(dir.resolve("batches.db")).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, (1L..150L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "") }, emptyList())
            var kept: Pair<CutReading?, Int>? = null
            fun events() = Regex("\"number\":").findAll(store.setting(settings.apiUrl, settings.project, "history.events").orEmpty()).count()
            refuses = { number -> null.also { if (number == 121L) kept = store.cutReading(settings) to events() } }
            backfillHistory(tracker, store, settings, profile.dependencies, profile.requestLink, null)
            assertEquals(CutReading(100, 150) to 100, kept)
            assertEquals(null to 150, store.cutReading(settings) to events())
        }
    }

    /** backlog R19: a refresh reads the hierarchy and the last comments and keeps them beside the cache; a tracker that refuses either read stops nothing. */
    @Test
    fun refreshReadsTheHierarchy() = runTest {
        val fake = DemoData.fake(TEST_TOKEN)
        val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
        val address = "https://gitlab.example.org/${DemoData.PROJECT}/-/issues"
        LocalStore.open(dir.resolve("hierarchy.db")).use { store ->
            assertNull(store.hierarchy(settings))
            val counts = refreshCache(tracker, store, settings, NO_TRACKING, null)
            val read = Hierarchy(
                parents = mapOf(3L to 2L),
                tasks = mapOf(1L to listOf(ChildTask(101, "Describe the installation", false, "$address/101"), ChildTask(102, "List the known limits", true, "$address/102"))),
                lastComments = mapOf(1L to LastComment("Ana Example", "2026-02-05", "Checked on the demo.")),
                read = 14,
            )
            assertEquals(read, store.hierarchy(settings))
            assertEquals(0, fake.writeAttempts)

            // The comments refused: the hierarchy is kept, with what the tracker said.
            fake.failingQueries = setOf("LastComments")
            assertEquals(counts, refreshCache(tracker, store, settings, NO_TRACKING, null))
            val refusal = "unexpected answer from the tracker: the query endpoint answered: the field of"
            assertEquals(read.copy(lastComments = emptyMap(), commentsFailure = "$refusal LastComments does not exist"), store.hierarchy(settings))

            // The hierarchy refused: the refresh succeeds all the same, and nothing of the hierarchy is known.
            fake.failingQueries = setOf("Hierarchy", "LastComments")
            assertEquals(counts, refreshCache(tracker, store, settings, NO_TRACKING, null))
            assertEquals(Hierarchy(failure = "$refusal Hierarchy does not exist"), store.hierarchy(settings))
            assertEquals(12, store.workItems(settings.apiUrl, settings.project).size)

            // What is kept and cannot be read counts as never read.
            store.saveSetting(settings.apiUrl, settings.project, "hierarchy", "not a hierarchy")
            assertNull(store.hierarchy(settings))
        }
        // A tracker without hierarchy is not asked.
        LocalStore.open(dir.resolve("flat.db")).use { store ->
            refreshCache(InMemoryTracker(listOf(WorkItem(1, "Only", WorkItemState.OPEN, ""))), store, settings, NO_TRACKING, null)
            assertNull(store.hierarchy(settings))
        }
    }

    /** providers R34, R37: a profile of a GitHub repository fills the same cache, with its hierarchy, its history and its last comments, and its own link to an issue. */
    @Test
    fun refreshesFromGitHub() = runTest {
        val settings = DeliveryTrackerSettings("github", "https://api.github.com", "example/app")
        val address = "https://github.com/example/app/issues"
        val items = listOf(
            WorkItem(1, "Export", WorkItemState.OPEN, "$address/1", "See $address/2 and https://github.com/example/app/pull/9", listOf("type: feature"), "v1.0", "2026-06-30", commentCount = 1, projectId = 7),
            WorkItem(2, "Import", WorkItemState.CLOSED, "$address/2", closedAt = "2026-02-03T08:00:00Z", projectId = 7),
        )
        val fake = FakeGitHub(TEST_TOKEN).apply {
            addRepository(settings.project, 7, items, listOf(Milestone(1, "v1.0", true, null, "2026-06-30")), labels = listOf(Label(0, "type: feature", "#336699", true)))
            setParent(GitHubIssue(settings.project, 2), GitHubIssue(settings.project, 1))
            setComments(GitHubIssue(settings.project, 1), HumanComment("Ana", "Checked.", "2026-02-05T08:00:00Z") to false)
        }
        val tracker = deliveryTracker(settings, { TEST_TOKEN }, mockClient(fake))
        LocalStore.open(dir.resolve("github.db")).use { store ->
            refreshCache(tracker, store, settings, NO_TRACKING, null)
            assertEquals(items, store.workItems(settings.apiUrl, settings.project).map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
            val read = store.hierarchy(settings)!!
            assertEquals(mapOf(2L to 1L) to mapOf(1L to LastComment("Ana", "2026-02-05", "Checked.")), read.parents to read.lastComments)
        }
        assertEquals(listOf("2"), settings.workItemLink.findAll(items[0].description).map { it.groupValues[1] }.toList())
    }

    /** storage R16: a read that fails raises the tracker's error and keeps the cache and the time of its last refresh. */
    @Test
    fun keepsTheCacheWhenARefreshFails() = runTest {
        val fake = DemoData.fake(TEST_TOKEN)
        val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
        LocalStore.open(dir.resolve("failed.db")).use { store ->
            refreshCache(tracker, store, settings, NO_TRACKING, null)
            val cached = store.workItems(settings.apiUrl, settings.project)
            val time = store.refreshedAt(settings.apiUrl, settings.project)
            fake.fault = Fault.Status(500)
            assertFailsWith<TrackerException> { refreshCache(tracker, store, settings, NO_TRACKING, null) }
            assertEquals(cached, store.workItems(settings.apiUrl, settings.project))
            assertEquals(time, store.refreshedAt(settings.apiUrl, settings.project))
        }
    }

    private fun temporaryStores(): Set<Path> = Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("hermes-demo*").toSet()
}
