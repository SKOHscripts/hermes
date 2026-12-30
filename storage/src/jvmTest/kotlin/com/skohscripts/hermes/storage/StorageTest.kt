package com.skohscripts.hermes.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.backlog.Stay
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.backlog.TrackedItem
import com.skohscripts.hermes.core.insights.Answered
import com.skohscripts.hermes.core.insights.Came
import com.skohscripts.hermes.core.insights.Fact
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.InsightOutcome
import com.skohscripts.hermes.core.insights.OutcomeEnd
import com.skohscripts.hermes.core.insights.OutcomeRelease
import com.skohscripts.hermes.core.insights.SeenChange
import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.storage.db.HermesDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageTest {
    private val dir = createTempDirectory("storage-test")
    private val tracker = "https://tracker.example.org/api/v4"

    private fun file(name: String = "hermes.db"): Path = dir.resolve(name)

    private fun sql(file: Path, vararg statements: String) =
        DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { s -> statements.forEach(s::execute) } }

    private fun userVersion(file: Path): Long =
        DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
            c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getLong(1) } }
        }

    private fun item(number: Long, title: String = "Item $number", state: WorkItemState = WorkItemState.OPEN) =
        WorkItem(number, title, state, "https://tracker.example.org/group/app/-/issues/$number")

    /** storage R1: a missing or empty file gets the current schema; a reopened file keeps its data. */
    @Test
    fun createsTheSchemaInANewFile() {
        val missing = file()
        LocalStore.open(missing).use { store ->
            store.saveDescriptionBackup(tracker, "group/app", "12", "Before")
            assertEquals(0, store.replaceProjectCache(tracker, "group/app", listOf(item(1)), listOf(Milestone(7, "Q1", true))))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(missing))
        LocalStore.open(missing).use { store ->
            assertEquals(listOf("Before"), store.descriptionBackups(tracker, "group/app", "12").map { it.text })
            assertEquals(listOf(item(1)), store.workItems(tracker, "group/app"))
            assertEquals(listOf(Milestone(7, "Q1", true)), store.milestones(tracker, "group/app"))
        }
        val empty = Files.createFile(file("empty.db"))
        LocalStore.open(empty).use { store -> assertEquals(emptyList(), store.workItems(tracker, "group/app")) }
        assertEquals(HermesDatabase.Schema.version, userVersion(empty))
    }

    /** storage R2: a file at version 1 with backups is upgraded to the current version, its backups kept. */
    @Test
    fun upgradesAVersionOneFileKeepingItsBackups() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 1) }
        sql(
            old,
            "INSERT INTO description_backup (tracker, project, item, description, saved_at) " +
                "VALUES ('$tracker', 'group/app', '12', 'Kept text', 1000)",
            "PRAGMA user_version = 1",
        )
        LocalStore.open(old).use { store ->
            assertEquals(
                listOf(DescriptionBackup("Kept text", Instant.ofEpochMilli(1000))),
                store.descriptionBackups(tracker, "group/app", "12"),
            )
            assertEquals(emptyList(), store.workItems(tracker, "group/app"))
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
            assertEquals(listOf(item(1)), store.workItems(tracker, "group/app"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R2, R13: a file at version 2 keeps its cached rows, which read with their other fields empty and their milestones open. */
    @Test
    fun upgradesAVersionTwoFileKeepingItsCache() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 2) }
        sql(
            old,
            "INSERT INTO work_item (tracker, project, number, title, state, web_url) VALUES ('$tracker', 'group/app', 4, 'Kept', 'CLOSED', 'https://tracker.example.org/4')",
            "INSERT INTO milestone (tracker, project, id, title, due_date) VALUES ('$tracker', 'group/app', 7, 'Q1', '2027-03-31')",
            "PRAGMA user_version = 2",
        )
        LocalStore.open(old).use { store ->
            assertEquals(listOf(WorkItem(4, "Kept", WorkItemState.CLOSED, "https://tracker.example.org/4")), store.workItems(tracker, "group/app"))
            assertEquals(listOf(Milestone(7, "Q1", open = true, dueDate = "2027-03-31")), store.milestones(tracker, "group/app"))
            assertEquals(null, store.refreshedAt(tracker, "group/app"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R3: a file written by a newer HERMES is refused, untouched. */
    @Test
    fun refusesAFileOfANewerHermes() {
        val newer = file()
        val known = HermesDatabase.Schema.version
        sql(newer, "CREATE TABLE future (x INTEGER)", "PRAGMA user_version = ${known + 1}")
        val before = newer.readBytes()
        val error = assertFailsWith<StoreOpenException> { LocalStore.open(newer) }
        assertEquals(
            "The local database $newer has schema version ${known + 1}, newer than version $known that this HERMES knows: " +
                "open it with a newer HERMES.",
            error.message,
        )
        assertContentEquals(before, newer.readBytes())
    }

    /** storage R4: another application's SQLite database is refused, untouched. */
    @Test
    fun refusesAnotherApplicationsDatabase() {
        val other = file()
        sql(other, "CREATE TABLE notes (text TEXT)", "INSERT INTO notes VALUES ('theirs')")
        val before = other.readBytes()
        val error = assertFailsWith<StoreOpenException> { LocalStore.open(other) }
        assertEquals("The file $other is not a HERMES database: it holds tables but no schema version.", error.message)
        assertContentEquals(before, other.readBytes())
    }

    /** storage R5, R7: the 20 newest backups of an item are kept, every text saved, read newest first. */
    @Test
    fun keepsTheTwentyNewestBackupsOfAnItem() {
        var now = Instant.parse("2026-12-18T10:00:00Z")
        val clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
            override fun instant() = now
        }
        LocalStore.open(file(), clock).use { store ->
            for (n in 1..23) {
                store.saveDescriptionBackup(tracker, "group/app", "12", "Text $n")
                now = now.plusSeconds(60)
            }
            // Equal to the newest, then empty, both in the same instant: saved, in the order of saving.
            store.saveDescriptionBackup(tracker, "group/app", "12", "Text 23")
            store.saveDescriptionBackup(tracker, "group/app", "12", "")
            val backups = store.descriptionBackups(tracker, "group/app", "12")
            assertEquals(LocalStore.BACKUPS_KEPT, backups.size)
            assertEquals(listOf("", "Text 23", "Text 23") + (22 downTo 6).map { "Text $it" }, backups.map { it.text })
            assertEquals(Instant.parse("2026-12-18T10:23:00Z"), backups.first().savedAt)
            assertEquals(Instant.parse("2026-12-18T10:05:00Z"), backups.last().savedAt)
            assertEquals(emptyList(), store.descriptionBackups(tracker, "group/app", "13"))
        }
    }

    /** storage R6: the same number in two projects, or the same project on two trackers, keep separate backups. */
    @Test
    fun keepsBackupsApartByTrackerProjectAndItem() {
        val otherTracker = "https://other.example.org/api/v4"
        LocalStore.open(file()).use { store ->
            for (n in 1..21) {
                store.saveDescriptionBackup(tracker, "group/app", "12", "app $n")
                store.saveDescriptionBackup(tracker, "group/lib", "12", "lib $n")
                store.saveDescriptionBackup(otherTracker, "group/app", "12", "other $n")
            }
            assertFalse(store.hasDescriptionBackups(tracker, ""))
            store.saveDescriptionBackup(tracker, "", "4321", "request")
            assertEquals(listOf(true, false), listOf(tracker, otherTracker).map { store.hasDescriptionBackups(it, "") })
            fun texts(tracker: String, project: String) = store.descriptionBackups(tracker, project, "12").map { it.text }
            assertEquals((21 downTo 2).map { "app $it" }, texts(tracker, "group/app"))
            assertEquals((21 downTo 2).map { "lib $it" }, texts(tracker, "group/lib"))
            assertEquals((21 downTo 2).map { "other $it" }, texts(otherTracker, "group/app"))
            assertEquals(listOf("request"), store.descriptionBackups(tracker, "", "4321").map { it.text })
        }
    }

    /** storage R8: a save that fails raises and leaves the item's backups as they were. */
    @Test
    fun keepsTheBackupsWhenASaveFails() {
        val path = file()
        LocalStore.open(path).use { store ->
            for (n in 1..20) store.saveDescriptionBackup(tracker, "group/app", "12", "Text $n")
            sql(path, "CREATE TRIGGER no_delete BEFORE DELETE ON description_backup BEGIN SELECT RAISE(ABORT, 'disk refused'); END")
            val error = assertFailsWith<Exception> { store.saveDescriptionBackup(tracker, "group/app", "12", "Text 21") }
            assertTrue("disk refused" in error.message.orEmpty(), error.message)
            assertEquals((20 downTo 1).map { "Text $it" }, store.descriptionBackups(tracker, "group/app", "12").map { it.text })
        }
    }

    /** storage R9: a refresh replaces the cache of its project only, read sorted. */
    @Test
    fun replacesTheCacheOfOneProject() {
        LocalStore.open(file()).use { store ->
            store.replaceProjectCache(tracker, "group/lib", listOf(item(5)), listOf(Milestone(1, "Lib", true)))
            store.replaceProjectCache(tracker, "group/app", listOf(item(2), item(1)), listOf(Milestone(9, "Old", true)))
            val due = "2027-03-31"
            store.replaceProjectCache(
                tracker,
                "group/app",
                listOf(item(3, "Renamed", WorkItemState.CLOSED), item(1, "", WorkItemState.CLOSED), item(2)),
                listOf(Milestone(9, "Q1", true, dueDate = due), Milestone(4, "Q0", true)),
            )
            assertEquals(
                listOf(item(1, "", WorkItemState.CLOSED), item(2), item(3, "Renamed", WorkItemState.CLOSED)),
                store.workItems(tracker, "group/app"),
            )
            assertEquals(listOf(Milestone(4, "Q0", true), Milestone(9, "Q1", true, dueDate = due)), store.milestones(tracker, "group/app"))
            assertEquals(listOf(item(5)), store.workItems(tracker, "group/lib"))
            assertEquals(listOf(Milestone(1, "Lib", true)), store.milestones(tracker, "group/lib"))
            assertEquals(emptyList(), store.workItems("https://other.example.org/api/v4", "group/app"))
        }
    }

    /** storage R10: what vanished is removed, and the count of removed items is returned. */
    @Test
    fun prunesWhatVanishedAndCountsIt() {
        LocalStore.open(file()).use { store ->
            store.replaceProjectCache(tracker, "group/app", (1L..5L).map { item(it) }, listOf(Milestone(1, "A", true), Milestone(2, "B", true)))
            assertEquals(2, store.replaceProjectCache(tracker, "group/app", listOf(item(1), item(3), item(5), item(6)), listOf(Milestone(2, "B", true))))
            assertEquals(listOf(1L, 3L, 5L, 6L), store.workItems(tracker, "group/app").map { it.number })
            assertEquals(listOf(2L), store.milestones(tracker, "group/app").map { it.id })
            assertEquals(4, store.replaceProjectCache(tracker, "group/app", emptyList(), emptyList()))
            assertEquals(emptyList(), store.workItems(tracker, "group/app"))
            assertEquals(emptyList(), store.milestones(tracker, "group/app"))
        }
    }

    /** storage R11: a refresh that fails keeps the whole previous cache of the project. */
    @Test
    fun keepsThePreviousCacheWhenARefreshFails() {
        LocalStore.open(file()).use { store ->
            val items = listOf(item(1), item(2))
            val milestones = listOf(Milestone(1, "A", true))
            store.replaceProjectCache(tracker, "group/app", items, milestones)
            assertFailsWith<Exception> {
                store.replaceProjectCache(tracker, "group/app", listOf(item(3), item(4), item(3)), emptyList())
            }
            assertFailsWith<Exception> {
                store.replaceProjectCache(tracker, "group/app", listOf(item(3)), listOf(Milestone(2, "B", true), Milestone(2, "C", true)))
            }
            assertEquals(items, store.workItems(tracker, "group/app"))
            assertEquals(milestones, store.milestones(tracker, "group/app"))
        }
    }

    /** storage R12: the time of a refresh is the store's clock, per project; none before, and a failed refresh keeps the old one. */
    @Test
    fun recordsTheTimeOfARefresh() {
        var now = Instant.parse("2026-03-18T09:00:00Z")
        val clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
            override fun instant() = now
        }
        LocalStore.open(file(), clock).use { store ->
            assertEquals(null, store.refreshedAt(tracker, "group/app"))
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
            assertEquals(now, store.refreshedAt(tracker, "group/app"))
            assertEquals(null, store.refreshedAt(tracker, "group/lib"))
            val first = now
            now = first.plusSeconds(60)
            assertFailsWith<Exception> { store.replaceProjectCache(tracker, "group/app", listOf(item(2), item(2)), emptyList()) }
            assertEquals(first, store.refreshedAt(tracker, "group/app"))
            store.replaceProjectCache(tracker, "group/app", emptyList(), emptyList())
            assertEquals(now, store.refreshedAt(tracker, "group/app"))
        }
    }

    /** storage R13: a work item and a milestone read back with every field a refresh handed, lists in their order. */
    @Test
    fun keepsEveryFieldOfTheCache() {
        val full = WorkItem(
            number = 12,
            title = "Export \"all\"",
            state = WorkItemState.CLOSED,
            webUrl = "https://tracker.example.org/group/app/-/issues/12",
            description = "Line one\n\n## Blocked by\n",
            labels = listOf("state::doing", "theme:core", "a, \"b\""),
            milestone = "1.2",
            milestoneDueDate = "2027-03-31",
            assignees = listOf("zoe", "ana"),
            author = "sam",
            createdAt = "2026-01-05T09:00:00Z",
            updatedAt = "2026-02-01T10:00:00.000+01:00",
            closedAt = "2026-02-02T10:00:00Z",
            dueDate = "2026-04-01",
            weight = 3,
            commentCount = 7,
            projectId = 42,
            releaseSince = "2026-01-05",
            stateSince = "2026-01-20",
            blockedSince = "2026-01-22",
            notDelivered = true,
        )
        val milestone = Milestone(9, "1.2", open = false, startDate = "2027-01-01", dueDate = "2027-03-31", description = "Spring", webUrl = "https://tracker.example.org/m/9")
        LocalStore.open(file()).use { store ->
            store.replaceProjectCache(tracker, "group/app", listOf(full, item(1)), listOf(milestone))
            assertEquals(listOf(item(1), full), store.workItems(tracker, "group/app"))
            assertEquals(listOf(milestone), store.milestones(tracker, "group/app"))
        }
    }

    /** storage R2: a file at version 4 keeps its cached rows, which read without entry days. */
    @Test
    fun upgradesAVersionFourFileKeepingItsCache() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 4) }
        sql(old, "INSERT INTO work_item (tracker, project, number, title, state, web_url, milestone) VALUES ('$tracker', 'group/app', 4, 'Kept', 'OPEN', '', '1.0')", "PRAGMA user_version = 4")
        LocalStore.open(old).use { store ->
            assertEquals(listOf(WorkItem(4, "Kept", WorkItemState.OPEN, "", milestone = "1.0")), store.workItems(tracker, "group/app"))
            assertEquals(emptyList(), store.stateDurations(tracker, "group/app"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R2, R21: a file at version 5 keeps its cache and opens without draft. */
    @Test
    fun upgradesAVersionFiveFileKeepingItsCache() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 5) }
        sql(old, "INSERT INTO work_item (tracker, project, number, title, state, web_url) VALUES ('$tracker', 'group/app', 4, 'Kept', 'OPEN', '')", "PRAGMA user_version = 5")
        LocalStore.open(old).use { store ->
            assertEquals(listOf(4L), store.workItems(tracker, "group/app").map { it.number })
            assertEquals(emptyList(), store.releaseNotes(tracker, "group/app"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R22: the entries of a run are stored in their order and read newest first, up to a limit, by project; a file at version 6 keeps its settings and opens without entry. */
    @Test
    fun keepsTheHistory() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 6) }
        sql(old, "INSERT INTO setting (tracker, project, key, value) VALUES ('$tracker', 'group/app', 'kept', 'yes')", "PRAGMA user_version = 6")
        LocalStore.open(old).use { store ->
            assertEquals("yes", store.setting(tracker, "group/app", "kept"))
            assertEquals(emptyList(), store.history(tracker, "group/app", 10))
            assertEquals(0, store.historySize(tracker, "group/app"))
            val first = listOf(
                HistoryEntry("2026-03-18T09:00:00Z", "2026-03-18T09:00:01Z", "links", Outcome.OK, "First synchronisation: status New.", request = 4021),
                HistoryEntry("2026-03-18T09:00:00Z", "2026-03-18T09:00:02Z", "links", Outcome.ERROR, "request 4022: HTTP 500"),
            )
            val second = listOf(HistoryEntry("2026-03-18T10:00:00Z", "2026-03-18T10:00:03Z", "sync", Outcome.INFO, "<b>a note</b>", item = 12))
            store.addHistory(tracker, "group/app", first)
            store.addHistory(tracker, "group/app", second)
            store.addHistory(tracker, "group/other", first.take(1))
            store.addHistory(tracker, "group/app", emptyList())
            assertEquals(second + first.reversed(), store.history(tracker, "group/app", 10))
            assertEquals(second + first.takeLast(1), store.history(tracker, "group/app", 2))
            assertEquals(listOf(3L, 1L, 0L), listOf("group/app", "group/other", "group/none").map { store.historySize(tracker, it) })
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R23: each refresh records what the releases hold on the day, the last of a day replacing the others, by project; a file at version 7 keeps its settings and opens without snapshot. */
    @Test
    fun keepsTheSnapshotOfEachDay() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 7) }
        sql(old, "INSERT INTO setting (tracker, project, key, value) VALUES ('$tracker', 'group/app', 'kept', 'yes')", "PRAGMA user_version = 7")
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        fun day(text: String) = kotlinx.datetime.LocalDate.parse(text)
        fun of(number: Long, release: String?, state: WorkItemState = WorkItemState.OPEN) = item(number, state = state).copy(milestone = release)
        LocalStore.open(old, clock).use { store ->
            assertEquals("yes", store.setting(tracker, "group/app", "kept"))
            assertEquals(emptyList(), store.releaseSnapshots(tracker, "group/app", "1.0"))
            // An item closed without being done is in no snapshot, as its tracking settles it (product R12).
            store.replaceProjectCache(tracker, "group/app", listOf(of(1, "1.0"), of(2, "1.0"), of(3, "2.0"), of(4, null), of(5, ""), of(6, "1.0", WorkItemState.CLOSED)), emptyList(), track = { _, item, _ ->
                TrackedItem(item.copy(notDelivered = item.number == 6L))
            })
            store.replaceProjectCache(tracker, "group/other", listOf(of(1, "1.0", WorkItemState.CLOSED)), emptyList())
            assertEquals(listOf(BurnPoint(day("2026-03-18"), 2, 0)), store.releaseSnapshots(tracker, "group/app", "1.0"))
            assertEquals(listOf(BurnPoint(day("2026-03-18"), 0, 1)), store.releaseSnapshots(tracker, "group/other", "1.0"))
            assertEquals(emptyList(), store.releaseSnapshots(tracker, "group/app", ""))
            // A second refresh of the day replaces its snapshot, a release that lost its items included.
            clock.now = clock.now.plusSeconds(3600)
            store.replaceProjectCache(tracker, "group/app", listOf(of(1, "1.0", WorkItemState.CLOSED), of(2, "1.0"), of(6, "1.0")), emptyList())
            assertEquals(listOf(BurnPoint(day("2026-03-18"), 2, 1)), store.releaseSnapshots(tracker, "group/app", "1.0"))
            assertEquals(emptyList(), store.releaseSnapshots(tracker, "group/app", "2.0"))
            // The save of one item records nothing, and the next day adds a point.
            store.saveWorkItem(tracker, "group/app", of(7, "1.0"))
            clock.now = clock.now.plusSeconds(86_400)
            store.replaceProjectCache(tracker, "group/app", listOf(of(1, "1.0", WorkItemState.CLOSED), of(2, "1.0", WorkItemState.CLOSED)), emptyList())
            assertEquals(listOf(BurnPoint(day("2026-03-18"), 2, 1), BurnPoint(day("2026-03-19"), 0, 2)), store.releaseSnapshots(tracker, "group/app", "1.0"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /** storage R38: a page reads a few work items of a project by their number, those that it holds, in their order, or those that are open. */
    @Test
    fun readsWorkItemsByTheirNumber() = LocalStore.open(file()).use { store ->
        store.replaceProjectCache(tracker, "group/app", (1L..5L).map(::item), emptyList())
        store.replaceProjectCache(tracker, "group/lib", listOf(item(4)), emptyList())
        assertEquals(store.workItems(tracker, "group/app").filter { it.number in setOf(2L, 4L) }, store.workItems(tracker, "group/app", setOf(4, 2, 9)))
        // More numbers than SQLite takes in one question.
        assertEquals(5, store.workItems(tracker, "group/app", (1L..70_000L).toSet()).size)
        assertEquals(emptyList(), store.workItems(tracker, "group/app", emptySet()))
        store.replaceProjectCache(tracker, "group/app", (1L..5L).map { if (it % 2 == 0L) item(it).copy(state = WorkItemState.CLOSED) else item(it) }, emptyList())
        assertEquals(store.workItems(tracker, "group/app").filter { it.state == WorkItemState.OPEN }, store.openWorkItems(tracker, "group/app"))
        assertEquals(listOf(1L, 3L, 5L), store.openWorkItems(tracker, "group/app").map { it.number })
    }

    /** storage R38: a reading waits for a writing that holds the file longer than the 3 s of the driver, in clear and encrypted. */
    @Test
    fun waitsForALongWriting() {
        for (key in listOf(null, ByteArray(32) { 7 })) connection(dir.resolve("waits-${key != null}.db"), key).use { reader ->
            reader.createStatement().use { asked -> assertEquals("$BUSY_MILLIS", asked.executeQuery("PRAGMA busy_timeout").use { it.next(); it.getString(1) }) }
        }
    }

    /** storage R38: the pages of a whole reading are kept beside the cache, which they leave as it is; a work item read twice is there once, with its last parent, and they go at once. */
    @Test
    fun keepsPagesBesideTheCache() {
        LocalStore.open(file()).use { store ->
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
            store.replaceItemLinks(tracker, "group/app", listOf(ItemLink(1, LinkKind.PARENT, "9")))
            store.savePage(tracker, "group/app", listOf(item(4), item(5)), mapOf(4L to 5L, 5L to 6L), listOf(ItemLink(4, LinkKind.BLOCKS, "at/5"), ItemLink(5, LinkKind.BLOCKED_BY, "at/4")))
            store.savePage(tracker, "group/app", listOf(item(5).copy(title = "Changed"), item(6)), mapOf(6L to 4L))
            val (items, parents, links) = store.pagesRead(tracker, "group/app")
            assertEquals(listOf(4L to item(4).title, 5L to "Changed", 6L to item(6).title), items.map { it.number to it.title })
            assertEquals(mapOf(4L to 5L, 6L to 4L), parents)
            assertEquals(listOf(ItemLink(4, LinkKind.BLOCKS, "at/5")), links)
            assertEquals(listOf(1L), store.workItems(tracker, "group/app").map { it.number })
            store.forgetPages(tracker, "group/app")
            assertEquals(Triple(emptyList(), emptyMap(), emptyList()), store.pagesRead(tracker, "group/app"))
            assertEquals(listOf(1L), store.workItems(tracker, "group/app").map { it.number })
            assertEquals(1, store.itemLinks(tracker, "group/app").size)
        }
    }

    /**
     * storage R34: the links of a project are replaced whole, one hidden by its tracker and one of an unknown state included, and stay apart
     * from those of another project; a file of version 9 keeps its work items and has no link.
     */
    @Test
    fun keepsTheLinksOfAProject() {
        val old = file()
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, 9) }
        sql(old, "INSERT INTO work_item (tracker, project, number, title, state, web_url) VALUES ('$tracker', 'group/app', 4, 'Kept', 'OPEN', '')", "PRAGMA user_version = 9")
        LocalStore.open(old).use { store ->
            assertEquals("Kept", store.workItems(tracker, "group/app").single().title)
            assertEquals(emptyList(), store.itemLinks(tracker, "group/app"))
            assertEquals(null, store.workItemAddress(tracker, "group/app"))
            store.saveWorkItem(tracker, "group/app", item(5).copy(webUrl = "https://tracker.example.org/group/app/-/issues/5"))
            assertEquals("https://tracker.example.org/group/app/-/issues/5", store.workItemAddress(tracker, "group/app"))

            val lib = "https://tracker.example.org/group/lib/-/issues"
            val links = listOf(
                ItemLink(4, LinkKind.BLOCKED_BY, ""), ItemLink(4, LinkKind.BLOCKED_BY, "$lib/7", "Seven", WorkItemState.CLOSED),
                ItemLink(4, LinkKind.MENTION, "$lib/7"), ItemLink(4, LinkKind.PARENT, "$lib/8", "Eight", WorkItemState.OPEN), ItemLink(5, LinkKind.BLOCKS, "$lib/7", "Seven"),
            )
            store.replaceItemLinks(tracker, "group/app", links.reversed())
            store.replaceItemLinks(tracker, "group/other", links.take(1))
            assertEquals(links, store.itemLinks(tracker, "group/app"))
            store.replaceItemLinks(tracker, "group/app", links.drop(4))
            assertEquals(links.drop(4), store.itemLinks(tracker, "group/app"))
            assertEquals(links.take(1), store.itemLinks(tracker, "group/other"))
            val written = ItemLink(4, LinkKind.RELATED, "$lib/9", "Nine", WorkItemState.OPEN)
            repeat(2) { store.saveItemLink(tracker, "group/app", written) }
            assertEquals(listOf(written) + links.drop(4), store.itemLinks(tracker, "group/app"))
        }
        assertEquals(HermesDatabase.Schema.version, userVersion(old))
    }

    /**
     * storage R27: writes of several kinds are kept together or not at all; a backup and a draft keep the times they are given, the
     * entry days of the items named are set, the durations join those recorded, and a snapshot is added unless the store has it.
     */
    @Test
    fun writesWhatAnotherApplicationKept() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        LocalStore.open(file(), clock).use { store ->
            val recorded: EntryTracking = { _, item, _ -> TrackedItem(item.copy(releaseSince = "2026-01-05"), StateDuration("doing", 99)) }
            store.replaceProjectCache(tracker, "group/app", listOf(item(1).copy(milestone = "1.0"), item(2)), emptyList(), recorded)
            val note = ReleaseNote(listOf(7), "Version 1.0", emptyList())
            fun write(day: String) = store.transaction {
                store.saveSetting(tracker, "group/app", "import.at", "now")
                store.saveDescriptionBackup(tracker, "group/app", "1", "Older", Instant.parse("2026-01-05T10:00:00Z"))
                store.createReleaseNote(tracker, "group/app", note, 1_000, 2_000)
                store.setEntryDays(tracker, "group/app", mapOf(1L to EntryDays("2026-02-01", "2026-02-24", null)))
                store.addStateDurations(tracker, "group/app", listOf(Stay("review", 3, "2026-03-01"), Stay("ready", 5, "2024-09-13")))
                store.addSnapshot(tracker, "group/app", day, "1.0", 4, 2)
                "done"
            }
            // The store has the snapshot of the day of its refresh: the write fails, and nothing of the others is kept.
            assertFailsWith<Exception> { write("2026-03-18") }
            assertEquals(null, store.setting(tracker, "group/app", "import.at"))
            assertEquals(emptyList(), store.descriptionBackups(tracker, "group/app", "1"))
            assertEquals(emptyList(), store.releaseNotes(tracker, "group/app"))
            assertEquals("2026-01-05", store.workItems(tracker, "group/app").first().releaseSince)
            assertEquals(2, store.stateDurations(tracker, "group/app").size)

            assertEquals("done", write("2026-03-10"))
            assertEquals("now", store.setting(tracker, "group/app", "import.at"))
            assertEquals(listOf(DescriptionBackup("Older", Instant.parse("2026-01-05T10:00:00Z"))), store.descriptionBackups(tracker, "group/app", "1"))
            assertEquals(listOf(note.copy(id = 1, createdAt = 1_000, updatedAt = 2_000)), store.releaseNotes(tracker, "group/app"))
            assertEquals(
                listOf(EntryDays("2026-02-01", "2026-02-24", null), EntryDays("2026-01-05")),
                store.workItems(tracker, "group/app").map { EntryDays(it.releaseSince, it.stateSince, it.blockedSince) },
            )
            // The duration left 551 days before is not kept; those the refresh recorded stay, after it by their day.
            assertEquals(listOf(StateDuration("review", 3), StateDuration("doing", 99), StateDuration("doing", 99)), store.stateDurations(tracker, "group/app"))
            assertEquals(listOf("2026-03-10" to 4, "2026-03-18" to 1), store.releaseSnapshots(tracker, "group/app", "1.0").map { "${it.date}" to it.open })
        }
    }

    /** storage R19: the day of the first refresh of a project stays, whatever comes after it; that of an older snapshot stands for it, and a project never read has none. */
    @Test
    fun keepsTheDayOfTheFirstRefresh() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        val file = file()
        LocalStore.open(file, clock).use { store ->
            fun first(project: String = "group/app") = store.firstReadOn(tracker, project)?.toString()
            store.saveWorkItem(tracker, "group/app", item(1))
            assertEquals(null, first())
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
            clock.now = clock.now.plusSeconds(3 * 86_400)
            store.replaceProjectCache(tracker, "group/app", listOf(item(1).copy(milestone = "1.0")), emptyList())
            store.replaceProjectCache(tracker, "group/other", emptyList(), emptyList())
            assertEquals(listOf("2026-03-18", "2026-03-21", null), listOf(first(), first("group/other"), first("group/none")))
            store.addSnapshot(tracker, "group/app", "2026-02-01", "1.0", 1, 0)
            assertEquals("2026-02-01", first())
        }
        // A version before this one kept the snapshots, and not the day.
        sql(file, "DELETE FROM setting", "DELETE FROM release_snapshot WHERE day = '2026-02-01'")
        LocalStore.open(file, clock).use { store ->
            clock.now = clock.now.plusSeconds(86_400)
            store.replaceProjectCache(tracker, "group/app", emptyList(), emptyList())
            assertEquals(listOf("2026-03-21", null), listOf("group/app", "group/other").map { store.firstReadOn(tracker, it)?.toString() })
        }
    }

    /** storage R25, R30: the history of the tracker replaces the entry days of the items named and the durations of the project, within the days kept, and dates the reading and its data. */
    @Test
    fun replacesTheRecordedHistory() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        LocalStore.open(file(), clock).use { store ->
            val recorded: EntryTracking = { _, item, _ -> TrackedItem(item.copy(releaseSince = "2026-01-05", stateSince = "2026-03-10", blockedSince = "2026-03-10"), StateDuration("doing", 99)) }
            store.replaceProjectCache(tracker, "group/app", listOf(item(1), item(2), item(3)), emptyList(), recorded)
            store.replaceProjectCache(tracker, "group/other", listOf(item(1)), emptyList(), recorded)
            assertEquals(null, store.historyReadAt(tracker, "group/app"))
            clock.now = clock.now.plusSeconds(7200)
            store.replaceHistory(
                tracker, "group/app",
                mapOf(1L to EntryDays("2026-02-01", "2026-02-24", null), 2L to EntryDays(), 9L to EntryDays("2026-01-01")),
                // Given newest first, read oldest first; the stay left 551 days before is not kept, the one left 550 days before is.
                listOf(Stay("review", 3, "2026-03-01"), Stay("doing", 14, "2026-02-24"), Stay("ready", 5, "2024-09-13"), Stay("ready", 6, "2024-09-14")),
            )
            val days = store.workItems(tracker, "group/app").associate { it.number to EntryDays(it.releaseSince, it.stateSince, it.blockedSince) }
            assertEquals(mapOf(1L to EntryDays("2026-02-01", "2026-02-24", null), 2L to EntryDays(), 3L to EntryDays("2026-01-05", "2026-03-10", "2026-03-10")), days)
            assertEquals(listOf(StateDuration("ready", 6), StateDuration("doing", 14), StateDuration("review", 3)), store.stateDurations(tracker, "group/app"))
            assertEquals(Instant.parse("2026-03-18T11:00:00Z"), store.historyReadAt(tracker, "group/app"))
            assertEquals(Instant.parse("2026-03-18T09:00:00Z"), store.historyDataAt(tracker, "group/app"))
            // The other project keeps what its refreshes recorded.
            assertEquals(listOf(StateDuration("doing", 99)), store.stateDurations(tracker, "group/other"))
            assertEquals("2026-01-05", store.workItems(tracker, "group/other").single().releaseSince)
            assertEquals(null, store.historyReadAt(tracker, "group/other"))
            // A reading that an earlier version dated, without its data.
            store.saveSetting(tracker, "group/other", "historyReadAt", "2026-03-17T09:00:00Z")
            assertEquals(Instant.parse("2026-03-17T09:00:00Z"), store.historyDataAt(tracker, "group/other"))
        }
    }

    /** storage R21: a draft is kept per project under a number never given twice in the file, read newest save first, replaced and deleted. */
    @Test
    fun keepsReleaseNoteDrafts() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        LocalStore.open(file(), clock).use { store ->
            val note = ReleaseNote(listOf(12L, 30L), "Spring", listOf(NoteSection(12, "#12 Spring", "Text", 0), NoteSection(13, "#13 Export", "", 1, included = false)))
            assertEquals(1, store.createReleaseNote(tracker, "group/app", note))
            clock.now = clock.now.plusSeconds(1)
            assertEquals(2, store.createReleaseNote(tracker, "group/app", note.copy(title = "Summer")))
            assertEquals(3, store.createReleaseNote(tracker, "group/other", note))
            val first = store.releaseNote(tracker, "group/app", 1)!!
            assertEquals(note.copy(id = 1, createdAt = first.createdAt, updatedAt = first.createdAt), first)
            assertEquals(listOf("Summer", "Spring"), store.releaseNotes(tracker, "group/app").map { it.title })

            clock.now = clock.now.plusSeconds(1)
            val edited = first.copy(title = "Spring 2", intro = "Summary", extra = "Thanks", components = listOf(mapOf("software" to "Billing", "version" to "2.1.0")))
            assertTrue(store.saveReleaseNote(tracker, "group/app", edited))
            val saved = store.releaseNote(tracker, "group/app", 1)!!
            assertEquals(edited.copy(updatedAt = first.createdAt + 2_000), saved)
            assertEquals(listOf("Spring 2", "Summer"), store.releaseNotes(tracker, "group/app").map { it.title })
            assertEquals("Spring", store.releaseNote(tracker, "group/other", 3)!!.title)
            assertEquals(null, store.releaseNote(tracker, "group/other", 1))
            assertFalse(store.saveReleaseNote(tracker, "group/app", edited.copy(id = 9)))
            assertEquals(null, store.releaseNote("https://other.example.org/api/v4", "group/app", 1))

            assertTrue(store.deleteReleaseNote(tracker, "group/app", 2))
            assertFalse(store.deleteReleaseNote(tracker, "group/app", 2))
            assertEquals(listOf(1L), store.releaseNotes(tracker, "group/app").map { it.id })
            // A number is not given again after a deletion.
            assertEquals(4, store.createReleaseNote(tracker, "group/app", note))
        }
    }

    /** A clock of the tests, whose instant moves. */
    private class MovingClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
        override fun instant() = now
    }

    /**
     * storage R19: a refresh and a save hand each work item to the tracking with the cached item of its number, none at first sight, and the day of the
     * store's clock, and keep the item it gives; without tracking an item keeps the days it carries.
     */
    @Test
    fun keepsTheEntryDaysTheTrackingGives() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        val seen = mutableListOf<Triple<WorkItem?, WorkItem, String>>()
        val track: EntryTracking = { previous, item, today ->
            seen += Triple(previous, item, today)
            TrackedItem(item.copy(stateSince = previous?.stateSince ?: today))
        }
        LocalStore.open(file(), clock).use { store ->
            store.replaceProjectCache(tracker, "group/app", listOf(item(1), item(2)), emptyList(), track)
            val first = listOf(item(1).copy(stateSince = "2026-03-18"), item(2).copy(stateSince = "2026-03-18"))
            assertEquals(first, store.workItems(tracker, "group/app"))
            assertEquals(listOf(Triple(null, item(1), "2026-03-18"), Triple(null, item(2), "2026-03-18")), seen.toList())
            // The next day: the cached item, with its days, is the previous one; a new number has none.
            clock.now = Instant.parse("2026-03-19T09:00:00Z")
            seen.clear()
            store.replaceProjectCache(tracker, "group/app", listOf(item(2, "Renamed"), item(3)), emptyList(), track)
            assertEquals(listOf(Triple(first[1], item(2, "Renamed"), "2026-03-19"), Triple(null, item(3), "2026-03-19")), seen.toList())
            assertEquals(listOf(item(2, "Renamed").copy(stateSince = "2026-03-18"), item(3).copy(stateSince = "2026-03-19")), store.workItems(tracker, "group/app"))
            seen.clear()
            store.saveWorkItem(tracker, "group/app", item(3, "Edited"), track)
            store.saveWorkItem(tracker, "group/app", item(4), track)
            assertEquals(listOf(Triple(item(3).copy(stateSince = "2026-03-19"), item(3, "Edited"), "2026-03-19"), Triple(null, item(4), "2026-03-19")), seen.toList())
            assertEquals(listOf("2026-03-18", "2026-03-19", "2026-03-19"), store.workItems(tracker, "group/app").map { it.stateSince })
            // Without tracking the days are those of the item handed.
            store.saveWorkItem(tracker, "group/app", item(2).copy(blockedSince = "2026-02-02"))
            assertEquals(item(2).copy(blockedSince = "2026-02-02"), store.workItems(tracker, "group/app").first())
        }
    }

    /** storage R20: the duration of a state that the tracking says an item left is recorded on the day, per project, and a recording deletes those older than 550 days. */
    @Test
    fun recordsTheDurationsOfTheStatesLeft() {
        val clock = MovingClock(Instant.parse("2026-03-18T09:00:00Z"))
        fun leaving(vararg left: Pair<Long, StateDuration>): EntryTracking = { _, item, _ -> TrackedItem(item, left.toMap()[item.number]) }
        LocalStore.open(file(), clock).use { store ->
            store.replaceProjectCache(tracker, "group/app", listOf(item(1), item(2), item(3)), emptyList(), leaving(1L to StateDuration("doing", 4), 3L to StateDuration("review", 0)))
            store.saveWorkItem(tracker, "group/lib", item(1), leaving(1L to StateDuration("ready", 9)))
            assertEquals(listOf(StateDuration("doing", 4), StateDuration("review", 0)), store.stateDurations(tracker, "group/app"))
            assertEquals(listOf(StateDuration("ready", 9)), store.stateDurations(tracker, "group/lib"))
            // 550 days later the records are kept, as a refresh that records nothing deletes nothing; the day after, a recording deletes them.
            clock.now = Instant.parse("2027-09-19T09:00:00Z")
            store.saveWorkItem(tracker, "group/app", item(2), leaving(2L to StateDuration("doing", 7)))
            assertEquals(3, store.stateDurations(tracker, "group/app").size)
            clock.now = Instant.parse("2027-09-20T09:00:00Z")
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
            assertEquals(3, store.stateDurations(tracker, "group/app").size)
            store.saveWorkItem(tracker, "group/app", item(1), leaving(1L to StateDuration("review", 2)))
            assertEquals(listOf(StateDuration("doing", 7), StateDuration("review", 2)), store.stateDurations(tracker, "group/app"))
            assertEquals(listOf(StateDuration("ready", 9)), store.stateDurations(tracker, "group/lib"))
        }
    }

    /** storage R18: saving one work item replaces its cached row, or adds it, and leaves the other items, the milestones and the refresh time. */
    @Test
    fun replacesOneCachedWorkItem() {
        val file = createTempDirectory("hermes-store").resolve("hermes.db")
        LocalStore.open(file, Clock.fixed(Instant.parse("2026-03-18T10:00:00Z"), ZoneOffset.UTC)).use { store ->
            val first = WorkItem(1, "First", WorkItemState.OPEN, "https://gitlab.example.org/g/p/-/issues/1", labels = listOf("bug"))
            val second = WorkItem(2, "Second", WorkItemState.OPEN, "https://gitlab.example.org/g/p/-/issues/2")
            store.replaceProjectCache("t", "g/p", listOf(first, second), listOf(Milestone(5, "1.0", true)))
            val changed = WorkItem(
                1, "First, renamed", WorkItemState.CLOSED, "https://gitlab.example.org/g/p/-/issues/1", "Text", listOf("theme:core", "docs"), "1.0", "2026-06-30",
                listOf("ana"), "ben", "2026-01-05T09:00:00Z", "2026-03-18T09:00:00Z", "2026-03-18T09:30:00Z", "2026-04-01", 3, 2, 42,
            )
            store.saveWorkItem("t", "g/p", changed)
            assertEquals(listOf(changed, second), store.workItems("t", "g/p"))
            val added = WorkItem(9, "Ninth", WorkItemState.OPEN, "")
            store.saveWorkItem("t", "g/p", added)
            assertEquals(listOf(changed, second, added), store.workItems("t", "g/p"))
            assertEquals(emptyList(), store.workItems("t", "g/other"))
            assertEquals(listOf(Milestone(5, "1.0", true)), store.milestones("t", "g/p"))
            assertEquals(Instant.parse("2026-03-18T10:00:00Z"), store.refreshedAt("t", "g/p"))
        }
    }

    /** storage R31: when two writes meet, the second waits for the end of the first and neither fails, though the first reads before it writes, whether the store is encrypted or not. */
    @Test
    fun letsTwoWritesMeet() = listOf(null, ByteArray(32) { 7 }).forEachIndexed { index, key ->
        LocalStore.open(file("$index.db"), key = key).use { store ->
            /** Saves a setting beside [first], from the moment that [first] says that it is under way. */
            fun meet(name: String, first: (underWay: () -> Unit) -> Unit) {
                var failure: Throwable? = null
                val second = thread(start = false) { runCatching { store.saveSetting(tracker, "group/app", "met", name) }.onFailure { failure = it } }
                first {
                    second.start()
                    second.join(300)
                }
                second.join()
                assertNull(failure, name)
                assertEquals(name, store.setting(tracker, "group/app", "met"))
            }
            meet("a transaction") { underWay ->
                store.transaction {
                    store.workItems(tracker, "group/app")
                    underWay()
                    store.saveSetting(tracker, "group/app", "other", "")
                }
            }
            meet("a refresh") { underWay -> store.replaceProjectCache(tracker, "group/app", listOf(item(1, "One")), emptyList(), { before, item, _ -> TrackedItem(item, null).also { if (before == null) underWay() } }) }
            meet("a save") { underWay -> store.saveWorkItem(tracker, "group/app", item(1, "Two")) { _, item, _ -> TrackedItem(item, null).also { underWay() } } }
            assertEquals(listOf("Two"), store.workItems(tracker, "group/app").map { it.title })
        }
    }

    /** storage R18: what a work item was saved as while a refresh was reading stays when it ends, one that it did not list included, unless it read a later time of change; what was saved before it began is replaced. */
    @Test
    fun keepsWhatWasSavedDuringARefresh() {
        fun changed(number: Long, title: String, at: String) = item(number, title).copy(updatedAt = at)
        LocalStore.open(file()).use { store ->
            fun titles(project: String = "group/app") = store.workItems(tracker, project).map { it.title }
            store.replaceProjectCache(tracker, "group/app", (1L..4L).map { changed(it, "Old", "2026-03-18T09:00:00Z") }, emptyList())
            store.saveWorkItem(tracker, "group/app", changed(1, "Saved before", "2026-03-18T10:00:00Z"))
            val reading = store.reading()
            for (number in listOf(2L, 3L, 5L)) store.saveWorkItem(tracker, "group/app", changed(number, "Saved", "2026-03-18T10:00:00Z"))
            store.saveWorkItem(tracker, "group/lib", changed(1, "Of another project", "2026-03-18T10:00:00Z"))
            // Two is read at the time it was saved, written in another zone, and three a second later; nobody listed four and five.
            val read = listOf(changed(1, "Read", "2026-03-18T09:00:00Z"), changed(2, "Read", "2026-03-18T12:00:00+02:00"), changed(3, "Read", "2026-03-18T10:00:01Z"))
            assertEquals(1, store.replaceProjectCache(tracker, "group/app", read, emptyList(), since = reading))
            assertEquals(listOf("Read", "Saved", "Read", "Saved"), titles())
            assertEquals(listOf("Of another project"), titles("group/lib"))
            assertEquals(1, store.replaceProjectCache(tracker, "group/app", read, emptyList()))
            assertEquals(listOf("Read", "Read", "Read"), titles())
        }
    }

    /** insights R6: the count of the changes of the cached work items, of their links and of the product releases moves once a refresh or a save is written, and by nothing else: not by a refresh that fails or that comes too late, nor by a setting, unless a refresh read it and it is another text. */
    @Test
    fun countsTheChangesOfTheCache() {
        LocalStore.open(file()).use { store ->
            val late = store.reading()
            val counts = mutableListOf(store.changes)
            val during = mutableListOf<Long>()
            fun after(change: () -> Unit) {
                change()
                counts += store.changes
            }
            after { store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList(), { _, item, _ -> TrackedItem(item, null).also { during += store.changes } }) }
            after { store.saveWorkItem(tracker, "group/app", item(1, "Renamed")) { _, item, _ -> TrackedItem(item, null).also { during += store.changes } } }
            after { store.replaceProjectCache(tracker, "group/app", listOf(item(2)), emptyList(), since = late) }
            after { assertFailsWith<Exception> { store.replaceProjectCache(tracker, "group/app", listOf(item(2), item(2)), emptyList()) } }
            after { store.saveSetting(tracker, "group/app", "toDo.queueLimit", "10") }
            repeat(2) { after { store.saveRead(tracker, "group/app", "hierarchy", "{}") } }
            after { store.replaceItemLinks(tracker, "group/app", listOf(ItemLink(1, LinkKind.BLOCKED_BY, ""))) }
            after { store.saveProductRelease(ProductRelease(0, "2.0", listOf(ReleasePart(tracker, "group/app", PartKind.MILESTONE, 1, "2.0")))) }
            assertEquals(listOf(0L, 1, 2, 2, 2, 2, 3, 3, 4, 5), counts)
            assertEquals(listOf(0L, 1), during)
        }
    }

    /** Every row of each of the [tables] of [file], or of all of them, column by column. */
    private fun rowsOf(file: Path, tables: Collection<String>? = null): Map<String, List<List<Any?>>> = DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
        (tables ?: Rows.tables(c)).associateWith { table ->
            val columns = Rows.columns(c, table)
            c.createStatement().use { s -> s.executeQuery("SELECT * FROM $table ORDER BY rowid").use { rows -> buildList { while (rows.next()) add(columns.map { "$it=${rows.getObject(it)}" }) } } }
        }
    }

    /** Fills each table of a file of each of the [versions], which has so many tables, and opens it twice: every row is as it was, and [check] holds. */
    private fun losesNothing(versions: Map<Long, Int>, check: (LocalStore) -> Unit) {
        for ((version, tables) in versions) {
            val old = file("version-$version.db")
            JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, version) }
            DriverManager.getConnection("jdbc:sqlite:$old").use { c ->
                for (table in Rows.tables(c)) for (row in 1..3) {
                    // A value of its own in each column, by the type that the table declares.
                    val types = c.createStatement().use { s -> s.executeQuery("PRAGMA table_info($table)").use { found -> buildList { while (found.next()) add(found.getString("name") to found.getString("type")) } } }
                    val values = types.map { (name, type) -> if (type == "TEXT") "'$table $name $row'" else "$row" }
                    c.createStatement().use { it.execute("INSERT INTO $table (${types.joinToString { it.first }}) VALUES (${values.joinToString()})") }
                }
                c.createStatement().use { it.execute("PRAGMA user_version = $version") }
            }
            val before = rowsOf(old)
            assertEquals(tables, before.size, "${before.keys}")
            assertTrue(before.values.all { it.size == 3 }, "$before")
            repeat(2) {
                LocalStore.open(old).use { store ->
                    assertEquals("setting value 2", store.setting("setting tracker 2", "setting project 2", "setting key 2"))
                    check(store)
                }
                assertEquals(before, rowsOf(old, before.keys))
                assertEquals(HermesDatabase.Schema.version, userVersion(old))
            }
        }
    }

    /** storage R2: a file of version 10, and one of version 11, with rows in each of their tables, open with every row as it was, twice, and with nothing said of a label. */
    @Test
    fun losesNothingWhenTheSubjectsCome() = losesNothing(mapOf(10L to 10, 11L to 12)) { store -> assertEquals(emptyMap(), store.subjectLabels("setting tracker 2", "setting project 2")) }

    /** storage R2: a file of version 11, and one of version 12, with rows in each of their tables, open with every row as it was, twice, and without a product release. */
    @Test
    fun losesNothingWhenTheReleasesCome() = losesNothing(mapOf(11L to 12, 12L to 13)) { store -> assertEquals(emptyList(), store.productReleases()) }

    /** storage R2: a file of version 12, and one of version 13, with rows in each of their tables, open with every row as it was, twice, and without an answer to a proposal. */
    @Test
    fun losesNothingWhenTheAnswersCome() = losesNothing(mapOf(12L to 13, 13L to 17)) { store -> assertEquals(emptyList(), store.proposalAnswers()) }

    /** storage R2: a file of version 13, and one of version 14, with rows in each of their tables, open with every row as it was, twice, and without an answer about people. */
    @Test
    fun losesNothingWhenThePeopleCome() = losesNothing(mapOf(13L to 17, 14L to 18)) { store -> assertEquals(emptyList(), store.personAnswers()) }

    /** storage R2: a file of version 15, and one of version 16, with rows in each of their tables, open with every row as it was, twice, and without an outcome. */
    @Test
    fun losesNothingWhenTheOutcomesCome() = losesNothing(mapOf(15L to 19, 16L to 19)) { store -> assertEquals(emptyList(), store.outcomes()) }

    /** storage R2: a file of version 17, with rows in each of its tables, opens with every row as it was, twice, and with nothing taken in "To do". */
    @Test
    fun losesNothingWhenWhatIsTakenComes() = losesNothing(mapOf(17L to 20)) { store -> assertEquals(emptyList(), store.takenItems()) }

    /** work-queues R43: what a person took is kept with the role and the day, in the order taken, whatever is refreshed; taken twice, it stays as it was; given back, it is forgotten, and no other with it; each is told as a change. */
    @Test
    fun keepsWhatWasTaken() {
        val kept = file()
        val one = TakenItem(ItemAddress(tracker, "group/lib", 12), "lib", "Export the report", "lead", "2026-03-18")
        val other = TakenItem(ItemAddress(tracker, "group/site", 12), "site", "Search", null, "2026-03-17")
        LocalStore.open(kept).use { store ->
            val before = store.changes
            store.take(one)
            store.take(other)
            store.take(one.copy(title = "Another title", role = null, day = "2026-03-19"))
            assertEquals(before + 3, store.changes)
        }
        LocalStore.open(kept).use { store ->
            store.replaceProjectCache(tracker, "group/lib", emptyList(), emptyList())
            assertEquals(listOf(other, one), store.takenItems(), "a refresh forgets nothing")
            store.giveBack(other.item)
            assertEquals(listOf(one), store.takenItems())
        }
    }

    /** product R74: an answer about two accounts is kept with its day, in the order given, whatever is refreshed; another about the same two, in either order, takes its place; one is forgotten in either order, and no other with it. */
    @Test
    fun keepsTheAnswersOnThePeople() {
        val kept = file()
        val (ana, anaM, sam) = listOf(Account(tracker, "ana"), Account("https://other.example.org/api/v4", "ana-m"), Account("https://other.example.org/api/v4", "ana"))
        val same = AnsweredAccounts(ana, anaM, same = true, "2026-03-17")
        val apart = AnsweredAccounts(ana, sam, same = false, "2026-03-18")
        LocalStore.open(kept).use { store ->
            store.answerPerson(same)
            store.answerPerson(apart)
            assertEquals(listOf(same, apart), store.personAnswers())
            store.answerPerson(AnsweredAccounts(anaM, ana, same = false, "2026-03-19"))
            assertEquals(listOf(apart, AnsweredAccounts(anaM, ana, same = false, "2026-03-19")), store.personAnswers())
            store.answerPerson(same)
        }
        LocalStore.open(kept).use { store ->
            store.replaceProjectCache(tracker, "group/app", emptyList(), emptyList())
            assertEquals(listOf(apart, same), store.personAnswers(), "a refresh forgets nothing")
            store.forgetPerson(sam, ana)
            assertEquals(listOf(same), store.personAnswers())
        }
    }

    /** product R23, R70: an answer about two work items is kept with its day, in the order given; another about the same two, in either order, takes its place; all of a group or none; one is forgotten in either order; and each of these is told as a change. */
    @Test
    fun keepsTheAnswersOnTheSameWork() {
        val kept = file()
        val (app, lib, web) = listOf(ItemAddress(tracker, "group/app", 1), ItemAddress(tracker, "group/lib", 2), ItemAddress("https://other.example.org/api/v4", "group/app", 1))
        val same = AnsweredPair(app, lib, Said.SAME_WORK, "2026-03-17")
        val blocks = AnsweredPair(web, app, Said.BLOCKS, "2026-03-18")
        LocalStore.open(kept).use { store ->
            val before = store.changes
            store.answerProposals(listOf(same, blocks))
            assertEquals(before + 1, store.changes)
            val refused = AnsweredPair(lib, app, Said.REFUSED, "2026-03-19")
            store.answerProposals(listOf(refused))
            assertEquals(listOf(blocks, refused), store.proposalAnswers())
            assertFailsWith<IllegalStateException> {
                store.transaction {
                    store.answerProposals(listOf(same))
                    error("stopped half-way")
                }
            }
            assertEquals(listOf(blocks, refused), store.proposalAnswers())
        }
        LocalStore.open(kept).use { store ->
            assertEquals(2, store.proposalAnswers().size)
            store.replaceProjectCache(tracker, "group/app", emptyList(), emptyList())
            store.replaceItemLinks(tracker, "group/app", emptyList())
            assertEquals(blocks, store.proposalAnswers().first(), "a refresh forgets nothing")
            store.forgetProposalAnswer(app, web)
            assertEquals(listOf(Said.REFUSED), store.proposalAnswers().map { it.said })
        }
    }

    /** product R68, R69: a product release keeps its name, its due date, its parts and whether it is set aside; changed, it keeps its number, its days and the first day of each work item; what stops half-way changes nothing. */
    @Test
    fun keepsTheReleasesOfAProduct() {
        val kept = file()
        val milestone = ReleasePart(tracker, "group/app", PartKind.MILESTONE, 11, "2.0")
        val parent = ReleasePart(tracker, "group/lib", PartKind.PARENT, 3, "Search")
        val shared = ReleasePart(tracker, "group/app", PartKind.MILESTONE, 0, "Autumn")
        val (app, lib) = listOf(tracker to "group/app", tracker to "group/lib")
        fun day(text: String) = kotlinx.datetime.LocalDate.parse(text)
        val (spring, refused) = LocalStore.open(kept).use { store ->
            assertEquals(emptyList(), store.productReleases())
            val made = store.saveProductRelease(ProductRelease(0, "Spring", listOf(milestone, parent), "2026-04-01"))
            val aside = store.saveProductRelease(ProductRelease(0, "Autumn", listOf(shared), aside = true))
            store.recordRelease(made, BurnPoint(day("2026-03-17"), 2, 0), mapOf(app to listOf(1L), lib to listOf(1L)))
            store.recordRelease(made, BurnPoint(day("2026-03-18"), 5, 0), mapOf(app to listOf(1L, 2L)))
            store.recordRelease(made, BurnPoint(day("2026-03-18"), 1, 1), mapOf(app to listOf(1L, 2L)))
            store.recordRelease(aside, BurnPoint(day("2026-03-18"), 9, 9), mapOf(app to listOf(9L)))
            assertEquals(made, store.saveProductRelease(ProductRelease(made, "Summer", listOf(milestone))))
            assertFailsWith<IllegalStateException> {
                store.transaction {
                    store.saveProductRelease(ProductRelease(made, "Winter", listOf(shared)))
                    store.recordRelease(made, BurnPoint(day("2026-03-19"), 7, 7), mapOf(app to listOf(7L)))
                    error("stopped")
                }
            }
            made to aside
        }
        LocalStore.open(kept).use { store ->
            assertEquals(listOf(ProductRelease(spring, "Summer", listOf(milestone)), ProductRelease(refused, "Autumn", listOf(shared), aside = true)), store.productReleases())
            assertEquals(listOf(BurnPoint(day("2026-03-17"), 2, 0), BurnPoint(day("2026-03-18"), 1, 1)), store.releaseDays(spring))
            assertEquals(mapOf(1L to day("2026-03-17"), 2L to day("2026-03-18")), store.releaseEntries(spring, tracker, "group/app"))
            assertEquals(mapOf(1L to day("2026-03-17")), store.releaseEntries(spring, tracker, "group/lib"))
            assertEquals(mapOf(9L to day("2026-03-18")), store.releaseEntries(refused, tracker, "group/app"))
        }
    }

    /** product R65: what a person said of a label is kept by tracker and project, one subject for a label, "none" apart from nothing said, all of it or none. */
    @Test
    fun keepsWhatAPersonSaysOfTheSubjects() {
        val kept = file()
        LocalStore.open(kept).use { store ->
            assertEquals(emptyMap(), store.subjectLabels(tracker, "group/app"))
            store.saveSubjectLabels(tracker, "group/app", mapOf("topic:find" to "search", "topic:search" to ""))
            store.saveSubjectLabels(tracker, "group/lib", mapOf("topic:find" to "docs"))
            store.saveSubjectLabels(tracker, "group/app", mapOf("topic:find" to "Look up", "topic:other" to null))
            assertFailsWith<IllegalStateException> {
                store.transaction {
                    store.saveSubjectLabels(tracker, "group/app", mapOf("topic:find" to null))
                    error("stopped")
                }
            }
        }
        LocalStore.open(kept).use { store ->
            assertEquals(mapOf("topic:find" to "Look up", "topic:search" to ""), store.subjectLabels(tracker, "group/app"))
            assertEquals(mapOf("topic:find" to "docs"), store.subjectLabels(tracker, "group/lib"))
            store.saveSubjectLabels(tracker, "group/app", mapOf("topic:search" to null))
            assertEquals(mapOf("topic:find" to "Look up"), store.subjectLabels(tracker, "group/app"))
        }
    }

    /** insights R6: an insight keeps the day it was first seen as long as it is in force, by kind and subject, and starts again when it comes back; a file of the version before keeps its settings and opens without any. */
    @Test
    fun keepsTheFirstDayOfAnInsight() {
        val old = file()
        val before = HermesDatabase.Schema.version - 1
        JdbcSqliteDriver("jdbc:sqlite:$old").use { driver -> HermesDatabase.Schema.migrate(driver, 0, before) }
        sql(old, "INSERT INTO setting (tracker, project, key, value) VALUES ('$tracker', 'group/app', 'kept', 'yes')", "PRAGMA user_version = $before")
        val (one, other) = listOf(InsightKind.K1 to "HOLDS #8", InsightKind.K2 to "HOLDS #8")
        LocalStore.open(old).use { store ->
            assertEquals("yes", store.setting(tracker, "group/app", "kept"))
            assertEquals(mapOf(one to "2026-12-01"), store.seeInsights(setOf(one), "2026-12-01"))
            assertEquals(mapOf(one to "2026-12-01", other to "2026-12-08"), store.seeInsights(setOf(one, other), "2026-12-08"))
        }
        LocalStore.open(old).use { store ->
            // Not known for now is not gone.
            assertEquals("2026-12-01", store.seeInsights(setOf(other), "2026-12-09", unknown = setOf(one.first))[one])
            assertEquals(mapOf(other to "2026-12-08"), store.seeInsights(setOf(other), "2026-12-09"))
            assertEquals(mapOf(one to "2026-12-10", other to "2026-12-08"), store.seeInsights(setOf(one, other), "2026-12-10"))
        }
    }

    /** storage R3: the file that HERMES 1.4.0 upgrades is no longer that of 1.3.0, which fails on the insights that predict; a kind that a newer HERMES wrote is read by no page, and its answer stays. */
    @Test
    fun readsNoInsightOfANewerKind() {
        assertTrue(HermesDatabase.Schema.version > 15)
        val file = file()
        LocalStore.open(file).use { store -> store.answerInsight(Answered(InsightKind.K1, "HOLDS #8", InsightAnswer.LATER, "2026-12-20", 4, "")) }
        sql(file, "INSERT INTO insight_seen (kind, subject, first_day) VALUES ('K99', 'NEW #1', '2026-12-01')", "INSERT INTO insight_answer (kind, subject, answer, day, figure, reason) VALUES ('K99', 'NEW #1', 'LATER', '2026-12-20', 1, '')")
        LocalStore.open(file).use { store ->
            assertEquals(listOf(InsightKind.K1), store.insightAnswers().map { it.kind })
            assertEquals(setOf(InsightKind.K1 to "HOLDS #8"), store.seeInsights(setOf(InsightKind.K1 to "HOLDS #8"), "2026-12-21").keys)
        }
        java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM insight_answer WHERE kind = 'K99'").use { it.next(); assertEquals(1, it.getInt(1)) } } }
    }

    /** insights R13: an insight has one open case, that of its first answer, which another answer starts again until the change was seen, and "Show again" removes; one with an outcome stays beside the next; none of this is a change of the cache, and one that a newer HERMES wrote is left out and stays. */
    @Test
    fun keepsOneCaseByInsight() {
        val file = file()
        fun case(answer: InsightAnswer, day: String, subject: String = "TOO_MUCH 1.0") =
            InsightOutcome(Fact.TOO_MUCH, subject, answer, day, "1.0 has a chance of 24 %.", others = listOf("https://t.example group/app#1"), release = OutcomeRelease("1.0", "2026-12-31", "https://t.example group/app"))
        LocalStore.open(file).use { store ->
            val before = store.changes
            store.keepOutcome(case(InsightAnswer.LATER, "2026-12-01"))
            store.keepOutcome(case(InsightAnswer.LATER, "2026-12-05"))
            assertEquals(listOf(case(InsightAnswer.LATER, "2026-12-01").copy(id = 1)), store.outcomes())
            store.keepOutcome(case(InsightAnswer.APPLIED, "2026-12-06"))
            // Read before that answer, saved after it.
            store.saveOutcome(case(InsightAnswer.LATER, "2026-12-01").copy(id = 1, change = SeenChange("2026-12-06")))
            store.keepOutcome(case(InsightAnswer.USELESS, "2026-12-06", "TOO_MUCH 2.0"))
            assertEquals(listOf("2026-12-06" to InsightAnswer.APPLIED, "2026-12-06" to InsightAnswer.USELESS), store.outcomes().map { it.day to it.answer })
            store.forgetOutcome(InsightKind.K4, "TOO_MUCH 2.0")
            val seen = store.outcomes().single().copy(change = SeenChange("2026-12-07", 2, "2027-01-10", 58))
            store.saveOutcome(seen)
            store.keepOutcome(case(InsightAnswer.LATER, "2026-12-08"))
            store.forgetOutcome(InsightKind.K4, "TOO_MUCH 1.0")
            assertEquals(listOf(seen), store.outcomes())
            store.saveOutcome(seen.copy(end = OutcomeEnd("2027-01-11", Came.AS_HOPED, on = "2027-01-09")))
            store.keepOutcome(case(InsightAnswer.LATER, "2027-02-01"))
            assertEquals(before, store.changes)
        }
        sql(file, "INSERT INTO insight_outcome (kind, subject, document) VALUES ('K99', 'NEW #1', '{\"fact\": \"NEW\"}')", "UPDATE insight_outcome SET document = replace(document, '{\"fact\"', '{\"later\":1,\"fact\"') WHERE kind = 'K4'")
        LocalStore.open(file).use { store -> assertEquals(listOf("2026-12-06", "2027-02-01"), store.outcomes().map { it.day }) }
        java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM insight_outcome").use { it.next(); assertEquals(3, it.getInt(1)) } } }
    }

    /** insights R11, R12: the last answer to each insight is kept with its reason and its figure, in the order the answers were given; one that is forgotten leaves the others. */
    @Test
    fun keepsTheLastAnswerToEachInsight() {
        fun answer(subject: String, answer: InsightAnswer, reason: String = "", kind: InsightKind = InsightKind.K1) = Answered(kind, subject, answer, "2026-12-20", 4, reason)
        val useless = answer("HOLDS #9", InsightAnswer.USELESS, "It's \"on hold\", as we know")
        val rest = listOf(answer("HOLDS #8", InsightAnswer.APPLIED), answer("HOLDS #8", InsightAnswer.LATER, kind = InsightKind.K2), answer("", InsightAnswer.AGAIN))
        LocalStore.open(file()).use { store -> for (one in listOf(answer("HOLDS #8", InsightAnswer.LATER, "In spring"), useless) + rest) store.answerInsight(one) }
        LocalStore.open(file()).use { store ->
            assertEquals(listOf(useless) + rest, store.insightAnswers())
            store.forgetAnswer(InsightKind.K1, "HOLDS #9")
            assertEquals(rest, store.insightAnswers())
        }
    }

    /** storage R17: a setting is kept per tracker, project and key, replaced by the next save, and survives a refresh and a reopening. */
    @Test
    fun keepsTheSettingsOfAProject() {
        val file = file()
        LocalStore.open(file).use { store ->
            assertEquals(null, store.setting(tracker, "group/app", "toDo.queueLimit"))
            store.saveSetting(tracker, "group/app", "toDo.queueLimit", "10")
            store.saveSetting(tracker, "group/app", "toDo.queueLimit", "25")
            store.saveSetting(tracker, "group/lib", "toDo.queueLimit", "5")
            store.saveSetting("https://other.example.org/api/v4", "group/app", "toDo.queueLimit", "7")
            store.saveSetting(tracker, "group/app", "toDo.otherWeight", "")
            store.replaceProjectCache(tracker, "group/app", listOf(item(1)), emptyList())
        }
        LocalStore.open(file).use { store ->
            assertEquals("25", store.setting(tracker, "group/app", "toDo.queueLimit"))
            assertEquals("5", store.setting(tracker, "group/lib", "toDo.queueLimit"))
            assertEquals("7", store.setting("https://other.example.org/api/v4", "group/app", "toDo.queueLimit"))
            assertEquals("", store.setting(tracker, "group/app", "toDo.otherWeight"))
            assertEquals(null, store.setting(tracker, "group/app", "toDo.initiatives"))
        }
    }
}
