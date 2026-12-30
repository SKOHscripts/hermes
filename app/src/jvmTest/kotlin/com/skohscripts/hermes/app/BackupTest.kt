package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.BaseContent
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.NewerStoreException
import com.skohscripts.hermes.storage.SavedBaseException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {
    private val dir = createTempDirectory("backup-test")
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val settings = profile.deliveryTracker

    /**
     * machine-learning R41: the base is `learning.db` in the data directory, apart from the cache: a cache emptied,
     * then deleted and rebuilt, takes nothing from the base.
     */
    @Test
    fun theCacheTakesNothingFromTheBase() = runTest {
        val cache = dir.resolve("hermes.db")
        val items = listOf(WorkItem(1, "One", WorkItemState.OPEN, ""), WorkItem(2, "Two", WorkItemState.CLOSED, "", closedAt = "2026-02-02T09:00:00Z"))
        LocalStore.open(cache).use { store ->
            val clock = Clock.fixed(Instant.parse("2026-03-18T10:00:00Z"), ZoneOffset.UTC)
            openRecord(profile, dir, {}, clock)!!.use { record -> refreshCache(InMemoryTracker(items), store, settings, profile.tracking(), record) }
            // The cache emptied: a project whose tracker lists nothing any more.
            store.replaceProjectCache(settings.apiUrl, settings.project, emptyList(), emptyList())
            assertEquals(emptyList(), store.workItems(settings.apiUrl, settings.project))
        }
        fun held() = LearningStore.open(dir.resolve("learning.db")).use { it.counts() to it.items(settings.apiUrl, settings.project).map { item -> item.title } }
        val recorded = BaseCounts(1, 2, 1, 1, "2026-03-18", 2) to listOf("One", "Two")
        assertEquals(recorded, held())
        // The cache deleted and rebuilt.
        Files.delete(cache)
        LocalStore.open(cache).use { assertEquals(emptyList(), it.workItems(settings.apiUrl, settings.project)) }
        assertEquals(recorded, held())
    }

    private fun noon(day: String) = Clock.fixed(Instant.parse("${day}T12:00:00Z"), ZoneOffset.UTC)

    private fun keeping(days: Int, weeks: Int) =
        parseProfile(File("../profiles/example.json").readText().replace(""""backupDays": 7, "backupWeeks": 4""", """"backupDays": $days, "backupWeeks": $weeks"""))

    private fun copies() = LearningCopies(dir.resolve("backups")).list()

    /** One day of an installation: a start, a refresh that lists [count] work items when there is one, and the copy of the day, waited for. */
    private suspend fun day(day: String, keeps: Profile, count: Int?) {
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(keeps, dir, {}, noon(day))!!.use { record ->
                if (count != null) refreshCache(InMemoryTracker((1..count).map { WorkItem(it.toLong(), "Item $it", WorkItemState.OPEN, "") }), store, settings, keeps.tracking(), record)
                record.backUp().join()
            }
        }
    }

    /**
     * machine-learning R42: the first refresh of a day writes the copy of the day, which holds what the base holds;
     * a later refresh of the day writes none, nor a day on which the base did not change; the copies beyond those
     * the profile keeps are deleted, and a profile that asks for none deletes them all.
     */
    @Test
    fun copiesOnceADayAndPrunes() = runTest {
        val keeps = keeping(days = 2, weeks = 2)
        // 2026-03-02 is a Monday.
        day("2026-03-02", keeps, count = 2)
        val first = copies().single()
        assertEquals("2026-03-02", first.day)
        val read = dir.resolve("read.db")
        GZIPInputStream(Files.newInputStream(first.file)).use { input -> Files.newOutputStream(read).use(input::copyTo) }
        // Two work items seen for the first time, so without an event, and in no release, so without a forecast.
        LearningStore.open(read).use { assertEquals(BaseContent(items = 2, events = 0, forecasts = 0, firstDay = "2026-03-02", lastDay = "2026-03-02"), it.content()) }
        val bytes = Files.readAllBytes(first.file)

        // A second refresh of the day, which lists one more work item: the copy of the day stays the first one.
        day("2026-03-02", keeps, count = 3)
        assertContentEquals(bytes, Files.readAllBytes(copies().single().file))

        for (next in listOf("2026-03-03", "2026-03-04", "2026-03-05")) day(next, keeps, count = 3)
        assertEquals(listOf("2026-03-02", "2026-03-04", "2026-03-05"), copies().map { it.day }, "two days, and the first copy of the week")
        day("2026-03-09", keeps, count = 4)
        assertEquals(listOf("2026-03-02", "2026-03-05", "2026-03-09"), copies().map { it.day })

        // A day without a refresh: the base did not change since its copy, and no copy is written.
        day("2026-03-10", keeps, count = null)
        assertEquals(listOf("2026-03-02", "2026-03-05", "2026-03-09"), copies().map { it.day })

        // No copy asked: none is written, and those that exist are deleted at the next refresh.
        day("2026-03-11", keeping(days = 0, weeks = 0), count = 4)
        assertEquals(emptyList(), copies())
        assertEquals(emptyList(), Files.list(dir.resolve("backups")).use { it.toList() })
    }

    /**
     * machine-learning R42: a copy that cannot be written is said once on the error output and kept for the learning
     * page, leaves no file, and stops neither the refresh nor the record, which tries again at the next refresh.
     */
    @Test
    fun aCopyThatFailsStopsNothing() = runTest {
        val errors = mutableListOf<String>()
        val said = CompletableDeferred<Unit>()
        // A file where the directory of the copies should be.
        Files.writeString(dir.resolve("backups"), "not a directory")
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(profile, dir, { errors += it; said.complete(Unit) }, noon("2026-03-02"))!!.use { record ->
                val counts = refreshCache(InMemoryTracker(listOf(WorkItem(1, "One", WorkItemState.OPEN, ""))), store, settings, profile.tracking(), record)
                // The copy that the refresh starts: backUp() would try again, and fail again, once this one is over.
                said.await()
                assertEquals(1, counts.items)
                assertTrue(assertNotNull(record.copyFailure).startsWith("the copy of 2026-03-02 failed: "), record.copyFailure)
                assertEquals(listOf("learning base: ${record.copyFailure}"), errors)
                // The directory is there again: the next refresh writes the copy of the day.
                Files.delete(dir.resolve("backups"))
                refreshCache(InMemoryTracker(listOf(WorkItem(1, "One", WorkItemState.OPEN, ""))), store, settings, profile.tracking(), record)
                record.backUp().join()
                assertNull(record.copyFailure)
                assertEquals(listOf("2026-03-02"), copies().map { it.day })
            }
        }
        LearningStore.open(dir.resolve("learning.db")).use { assertEquals(1L, it.content().items) }
    }

    private fun damaged() = Files.list(dir).use { files -> files.map { it.fileName.toString() }.filter { it.startsWith("learning-damaged-") }.sorted().toList() }

    /**
     * machine-learning R43: a base that does not open as a learning base, or that fails its check, is set aside
     * under a dated name, unchanged; an empty base records again, and no copy is
     * deleted while a base set aside waits. A base of a newer HERMES is not damaged: it stays where it is, and
     * nothing is recorded during the run.
     */
    @Test
    fun setsADamagedBaseAside() = runTest {
        val keeps = keeping(days = 1, weeks = 0)
        val base = dir.resolve("learning.db")
        day("2026-03-02", keeps, count = 2)
        assertEquals(listOf("2026-03-02"), copies().map { it.day })

        // The file is no longer a database.
        Files.writeString(base, "This is not a database, and it is longer than the header of one: ".repeat(8))
        val bytes = Files.readAllBytes(base)
        val errors = mutableListOf<String>()
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(keeps, dir, errors::add, noon("2026-03-03"))!!.use { record ->
                assertEquals(2, errors.size, errors.toString())
                assertTrue(errors[0].startsWith("learning base $base: "), errors[0])
                assertEquals("The base was set aside as learning-damaged-2026-03-03.db, and an empty one records again; the copies of backups/ are kept until it is dealt with.", errors[1])
                assertEquals(listOf("learning-damaged-2026-03-03.db"), damaged())
                assertContentEquals(bytes, Files.readAllBytes(dir.resolve("learning-damaged-2026-03-03.db")))
                refreshCache(InMemoryTracker(listOf(WorkItem(7, "Seven", WorkItemState.OPEN, ""))), store, settings, keeps.tracking(), record)
                record.backUp().join()
            }
        }
        LearningStore.open(base).use { assertEquals(BaseContent(1, 0, 0, "2026-03-03", "2026-03-03"), it.content()) }
        // One day is kept, and yet the copy of the day before stays: it is what the base can be restored from.
        assertEquals(listOf("2026-03-02", "2026-03-03"), copies().map { it.day })
        assertEquals(listOf("learning base $base: ", "The base was set aside"), errors.map { it.take(if (it.startsWith("The")) 22 else "learning base $base: ".length) })

        // A base that opens and fails the check of SQLite: a page of it was overwritten. A second one of the day gets another name.
        LearningStore.open(base).use { store ->
            store.recordRefresh(settings.apiUrl, settings.project, (1..400L).map { com.skohscripts.hermes.core.learning.RecordedItem(it, "Item $it", "Text ".repeat(200), WorkItemState.OPEN) }, "2026-03-03", "2026-03-03T13:00:00Z")
        }
        java.io.RandomAccessFile(base.toFile(), "rw").use { file -> file.seek(8192); file.write(ByteArray(4096) { 0x5A }) }
        errors.clear()
        openRecord(keeps, dir, errors::add, noon("2026-03-03"))!!.close()
        assertEquals(2, errors.size, errors.toString())
        assertEquals(listOf("learning-damaged-2026-03-03-2.db", "learning-damaged-2026-03-03.db"), damaged())

        // The bases set aside are dealt with: the next copy deletes those the profile does not keep.
        damaged().forEach { Files.delete(dir.resolve(it)) }
        day("2026-03-04", keeps, count = 3)
        assertEquals(listOf("2026-03-04"), copies().map { it.day })

        // A base of a newer HERMES is sound: it is left where it is, and this run records nothing.
        java.sql.DriverManager.getConnection("jdbc:sqlite:$base").use { c -> c.createStatement().use { it.execute("PRAGMA user_version = 99") } }
        val newer = Files.readAllBytes(base)
        errors.clear()
        assertNull(openRecord(keeps, dir, errors::add, noon("2026-03-05")))
        assertEquals("The history of the work items is not recorded during this run.", errors[1])
        assertContentEquals(newer, Files.readAllBytes(base))
        assertEquals(emptyList(), damaged())
    }

    /**
     * machine-learning R41: a sound base of an older version that cannot be copied is left as it is, never set aside: this run
     * records nothing, and the next one upgrades it. A damaged one of an older version is set aside as any other. A base that a
     * newer HERMES upgraded names the copy that goes back.
     */
    @Test
    fun leavesABaseThatItCannotUpgrade() = runTest {
        val base = dir.resolve("learning.db")
        val item = com.skohscripts.hermes.core.learning.RecordedItem(1, "One", "Text ".repeat(9000), WorkItemState.OPEN)
        LearningStore.open(base).use { it.recordRefresh(settings.apiUrl, settings.project, listOf(item), "2026-03-02", "2026-03-02T09:00:00Z") }
        fun execute(sql: String) = java.sql.DriverManager.getConnection("jdbc:sqlite:$base").use { c -> c.createStatement().use { it.execute(sql) } }
        val current = java.sql.DriverManager.getConnection("jdbc:sqlite:$base").use { c -> c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } } }
        // As its upgrade had never run: the version it says is older, and what the migration adds is there already.
        execute("PRAGMA user_version = ${current - 1}")
        val bytes = Files.readAllBytes(base)
        val errors = mutableListOf<String>()
        val backups = Files.writeString(dir.resolve("backups"), "a file where the folder should be")
        repeat(2) { attempt ->
            assertNull(openRecord(profile, dir, errors::add, noon("2026-03-03")))
            assertTrue(errors[0].startsWith("learning base $base: The learning base $base was not upgraded"), errors[0])
            assertEquals("The history of the work items is not recorded during this run.", errors[1])
            assertContentEquals(bytes, Files.readAllBytes(base))
            assertEquals(emptyList(), damaged())
            if (attempt == 0) Files.delete(backups)
            errors.clear()
        }
        val copy = dir.resolve("backups/learning-v${current - 1}-2026-03-03.db")
        assertTrue(Files.exists(copy))

        execute("PRAGMA user_version = 99")
        assertNull(openRecord(profile, dir, errors::add, noon("2026-03-03")))
        assertEquals("To go back to this HERMES, put the copy $copy in the place of that file: what was recorded since that copy is lost.", errors[2])

        execute("PRAGMA user_version = ${current - 1}")
        java.io.RandomAccessFile(base.toFile(), "rw").use { file -> file.seek(Files.size(base) - 4096); file.write(ByteArray(4096) { 0x5A }) }
        openRecord(profile, dir, errors::add, noon("2026-03-04"))!!.close()
        assertEquals(listOf("learning-damaged-2026-03-04.db"), damaged())
        assertEquals(listOf(copy.fileName.toString()), Files.list(dir.resolve("backups")).use { files -> files.map { it.fileName.toString() }.toList() })
    }

    private fun titles() = LearningStore.open(dir.resolve("learning.db")).use { base -> base.items(settings.apiUrl, settings.project).map { it.title } }

    private fun beside() = Files.list(dir).use { files -> files.map { it.fileName.toString() }.filter { "restor" in it }.sorted().toList() }

    /**
     * machine-learning R44: a restore replaces the base and never merges two. Restored from the copy of an earlier
     * day, the base holds what that copy held and nothing of what it recorded since; the base replaced is first
     * kept as one more automatic copy of the day, and replaces none: a second restore of the day keeps both;
     * nothing is left beside the base, and the record goes on. A restore given up, and one that nothing waits for,
     * replace nothing.
     */
    @Test
    fun aRestoreReplacesAndNeverMerges() = runTest {
        val keeps = keeping(days = 7, weeks = 4)
        day("2026-03-02", keeps, count = 2)
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(keeps, dir, {}, noon("2026-03-03"))!!.use { record ->
                val later = (1..5).map { WorkItem(it.toLong(), "Later $it", WorkItemState.OPEN, "") }
                refreshCache(InMemoryTracker(later), store, settings, keeps.tracking(), record)
                record.backUp().join()
                assertEquals(listOf("2026-03-02", "2026-03-03"), copies().map { it.day })

                // Nothing waits, and no copy bears that day.
                assertNull(record.restore())
                assertNull(record.copy("2026-03-01"))
                assertNull(record.waiting)

                // Given up: what the restore wrote beside the base is deleted, and the base stays.
                assertEquals(2L, record.copy("2026-03-02")!!.content!!.items)
                assertEquals(listOf("learning.db.restoring"), beside())
                record.giveUp()
                assertEquals(emptyList(), beside())
                assertNull(record.restore())
                assertEquals(List(5) { "Later ${it + 1}" }, titles())

                record.copy("2026-03-02")
                val done = record.restore()!!
                assertEquals(RestoreSource.Copy("2026-03-02"), done.from)
                assertEquals(2L, done.content.items)
                assertEquals(Replaced.Kept("2026-03-03-2"), done.replaced)
                // Replaced, not merged: the three work items recorded since are not in the base.
                assertEquals(listOf("Item 1", "Item 2"), titles())
                assertEquals(2L, record.state().content.items)
                assertNull(record.waiting)
                assertEquals(emptyList(), beside())

                // The record goes on, in the base restored.
                refreshCache(InMemoryTracker(later.take(3)), store, settings, keeps.tracking(), record)
                assertEquals(listOf("Later 1", "Later 2", "Later 3"), titles())

                // A second restore of the day: the base it replaces is one more copy, and the others stay as they were.
                record.copy("2026-03-02")
                assertEquals(Replaced.Kept("2026-03-03-3"), record.restore()!!.replaced)
                assertEquals(listOf("2026-03-02", "2026-03-03", "2026-03-03-2", "2026-03-03-3"), copies().map { it.id })
                val held = copies().mapIndexed { index, copy ->
                    val read = dir.resolve("kept$index").also(Files::createDirectories).resolve("learning.db")
                    LearningCopies(dir.resolve("backups")).restore(copy, read).use { it.content().items }
                }
                assertEquals(listOf(2L, 5L, 5L, 3L), held)
                refreshCache(InMemoryTracker(later.take(3)), store, settings, keeps.tracking(), record)
            }
        }
        // What a restore left when HERMES stopped is deleted at the next start, and the base is the one restored.
        Files.writeString(dir.resolve("learning.db.restoring"), "left")
        Files.writeString(dir.resolve("learning-restore.given"), "left")
        openRecord(keeps, dir, {}, noon("2026-03-04"))!!.use { record ->
            assertEquals(emptyList(), beside())
            assertEquals(3L, record.state().content.items)
        }
    }

    /**
     * machine-learning R44: the base that a restore replaces is not kept when it holds nothing, nor when the
     * profile keeps no automatic copy, which the next refresh would delete: the restore says which.
     */
    @Test
    fun keepsNoCopyOfAnEmptyBaseNorWithoutCopies() = runTest {
        day("2026-03-02", profile, count = 2)
        lateinit var saved: ByteArray
        openRecord(profile, dir, {}, noon("2026-03-03"))!!.use { record ->
            saved = record.save(null).let { file -> Files.readAllBytes(file).also { Files.delete(file) } }
            record.forget()
            assertEquals(emptyList(), copies())
            record.given("saved.db.gz") { it.write(saved) }
            assertEquals(Replaced.Empty, record.restore()!!.replaced)
            assertEquals(emptyList(), copies())
            assertEquals(listOf("Item 1", "Item 2"), titles())
        }
        openRecord(keeping(days = 0, weeks = 0), dir, {}, noon("2026-03-04"))!!.use { record ->
            record.given("saved.db.gz") { it.write(saved) }
            assertEquals(Replaced.NotKept, record.restore()!!.replaced)
            assertEquals(emptyList(), copies())
            assertEquals(listOf("Item 1", "Item 2"), titles())
        }
    }

    /**
     * machine-learning R44: a file that a newer HERMES saved is refused as such, and a file that is no base as
     * such: nothing waits, nothing is left in the data directory, and the base stays as it was.
     */
    @Test
    fun refusesANewerFormat() = runTest {
        day("2026-03-02", profile, count = 2)
        val newer = dir.resolve("newer.db")
        Files.copy(dir.resolve("learning.db"), newer)
        DriverManager.getConnection("jdbc:sqlite:$newer").use { it.createStatement().use { statement -> statement.execute("PRAGMA user_version = 999") } }
        val saved = ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(Files.readAllBytes(newer)) } }.toByteArray()
        Files.delete(newer)
        openRecord(profile, dir, {}, noon("2026-03-03"))!!.use { record ->
            assertFailsWith<NewerStoreException> { record.given("newer.db.gz") { it.write(saved) } }
            assertEquals(SavedBaseException.Problem.NOT_A_BASE, assertFailsWith<SavedBaseException> { record.given("notes.txt") { it.write("notes".toByteArray()) } }.problem)
            assertNull(record.waiting)
            assertNull(record.restore())
            assertEquals(emptyList(), beside())
            assertFalse(Files.exists(dir.resolve("learning-restore.given")))
            assertEquals(listOf("Item 1", "Item 2"), titles())
        }
    }
}
