package com.skohscripts.hermes.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.storage.db.HermesDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
            assertEquals(0, store.replaceProjectCache(tracker, "group/app", listOf(item(1)), listOf(CachedMilestone(7, "Q1", null))))
        }
        assertEquals(2, userVersion(missing))
        LocalStore.open(missing).use { store ->
            assertEquals(listOf("Before"), store.descriptionBackups(tracker, "group/app", "12").map { it.text })
            assertEquals(listOf(item(1)), store.workItems(tracker, "group/app"))
            assertEquals(listOf(CachedMilestone(7, "Q1", null)), store.milestones(tracker, "group/app"))
        }
        val empty = Files.createFile(file("empty.db"))
        LocalStore.open(empty).use { store -> assertEquals(emptyList(), store.workItems(tracker, "group/app")) }
        assertEquals(2, userVersion(empty))
    }

    /** storage R2: a file at version 1 with backups is upgraded to version 2, its backups kept. */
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
        assertEquals(2, userVersion(old))
    }

    /** storage R3: a file written by a newer HERMES is refused, untouched. */
    @Test
    fun refusesAFileOfANewerHermes() {
        val newer = file()
        sql(newer, "CREATE TABLE future (x INTEGER)", "PRAGMA user_version = 3")
        val before = newer.readBytes()
        val error = assertFailsWith<StoreOpenException> { LocalStore.open(newer) }
        assertEquals(
            "The local database $newer has schema version 3, newer than version 2 that this HERMES knows: " +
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
            store.saveDescriptionBackup(tracker, "", "4321", "request")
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
            store.replaceProjectCache(tracker, "group/lib", listOf(item(5)), listOf(CachedMilestone(1, "Lib", null)))
            store.replaceProjectCache(tracker, "group/app", listOf(item(2), item(1)), listOf(CachedMilestone(9, "Old", null)))
            val due = LocalDate.parse("2027-03-31")
            store.replaceProjectCache(
                tracker,
                "group/app",
                listOf(item(3, "Renamed", WorkItemState.CLOSED), item(1, "", WorkItemState.CLOSED), item(2)),
                listOf(CachedMilestone(9, "Q1", due), CachedMilestone(4, "Q0", null)),
            )
            assertEquals(
                listOf(item(1, "", WorkItemState.CLOSED), item(2), item(3, "Renamed", WorkItemState.CLOSED)),
                store.workItems(tracker, "group/app"),
            )
            assertEquals(listOf(CachedMilestone(4, "Q0", null), CachedMilestone(9, "Q1", due)), store.milestones(tracker, "group/app"))
            assertEquals(listOf(item(5)), store.workItems(tracker, "group/lib"))
            assertEquals(listOf(CachedMilestone(1, "Lib", null)), store.milestones(tracker, "group/lib"))
            assertEquals(emptyList(), store.workItems("https://other.example.org/api/v4", "group/app"))
        }
    }

    /** storage R10: what vanished is removed, and the count of removed items is returned. */
    @Test
    fun prunesWhatVanishedAndCountsIt() {
        LocalStore.open(file()).use { store ->
            store.replaceProjectCache(tracker, "group/app", (1L..5L).map { item(it) }, listOf(CachedMilestone(1, "A", null), CachedMilestone(2, "B", null)))
            assertEquals(2, store.replaceProjectCache(tracker, "group/app", listOf(item(1), item(3), item(5), item(6)), listOf(CachedMilestone(2, "B", null))))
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
            val milestones = listOf(CachedMilestone(1, "A", null))
            store.replaceProjectCache(tracker, "group/app", items, milestones)
            assertFailsWith<Exception> {
                store.replaceProjectCache(tracker, "group/app", listOf(item(3), item(4), item(3)), emptyList())
            }
            assertFailsWith<Exception> {
                store.replaceProjectCache(tracker, "group/app", listOf(item(3)), listOf(CachedMilestone(2, "B", null), CachedMilestone(2, "C", null)))
            }
            assertEquals(items, store.workItems(tracker, "group/app"))
            assertEquals(milestones, store.milestones(tracker, "group/app"))
        }
    }
}
