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
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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
        // A file where the directory of the copies should be.
        Files.writeString(dir.resolve("backups"), "not a directory")
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(profile, dir, errors::add, noon("2026-03-02"))!!.use { record ->
                val counts = refreshCache(InMemoryTracker(listOf(WorkItem(1, "One", WorkItemState.OPEN, ""))), store, settings, profile.tracking(), record)
                record.backUp().join()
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
}
