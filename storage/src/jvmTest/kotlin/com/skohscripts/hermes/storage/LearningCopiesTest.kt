package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LearningCopiesTest {
    private val dir = createTempDirectory("learning-copies-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"
    private val copies = LearningCopies(dir.resolve("backups"))

    private fun item(number: Long, state: WorkItemState = WorkItemState.OPEN) =
        RecordedItem(number, "Item $number", "Text of $number", state, listOf("type::bug"), createdAt = "2026-01-05T09:00:00Z")

    private fun LearningStore.refresh(day: String, vararg items: RecordedItem) = recordRefresh(tracker, project, items.toList(), day, "${day}T10:00:00Z")

    private fun files() = Files.list(dir.resolve("backups")).use { all -> all.map { it.name }.sorted().toList() }

    private fun unzipped(copy: Path): Path = dir.resolve("read-${copy.name}.db").also { into ->
        GZIPInputStream(Files.newInputStream(copy)).use { input -> Files.newOutputStream(into).use(input::copyTo) }
    }

    /**
     * machine-learning R42: a copy is the base as it was between two writes, compressed, under the name of its day;
     * it opens as a base of the same format and holds the same work items, events and forecasts.
     */
    @Test
    fun aCopyHoldsWhatTheBaseHolds() {
        LearningStore.open(dir.resolve("learning.db")).use { base ->
            base.refresh("2026-03-17", item(1), item(2))
            base.refresh("2026-03-18", item(1, WorkItemState.CLOSED).copy(closedAt = "2026-03-18T08:00:00Z"), item(2), item(3))
            base.recordForecasts(tracker, project, listOf(RecordedForecast("1.0", "2026-03-18", "2026-04-01", "2026-04-08", null, 3, 1, "2026-04-30")))
            assertEquals(BaseContent(items = 3, events = 1, forecasts = 1, firstDay = "2026-03-17", lastDay = "2026-03-18"), base.content())

            val copy = copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18")))
            assertEquals("learning-2026-03-18.db.gz", copy.file.name)
            assertEquals(listOf(copy), copies.list())
            assertEquals(Files.size(copy.file), copy.bytes)
            assertEquals(listOf("learning-2026-03-18.db.gz"), files(), "nothing is left beside the copy")

            LearningStore.open(unzipped(copy.file)).use { read ->
                assertEquals(base.content(), read.content())
                assertEquals(base.items(tracker, project), read.items(tracker, project))
                assertEquals(base.events(tracker, project), read.events(tracker, project))
                assertEquals(base.forecasts(tracker, project), read.forecasts(tracker, project))
            }
        }
    }

    /**
     * machine-learning R42: the base knows whether it changed since its last copy; a base that holds nothing has
     * nothing to copy, and a copy of an older day says nothing of what came after it.
     */
    @Test
    fun knowsWhetherItChangedSinceItsLastCopy() {
        LearningStore.open(dir.resolve("learning.db")).use { base ->
            assertFalse(base.changedSinceCopy(), "an empty base")
            base.refresh("2026-03-17", item(1))
            assertTrue(base.changedSinceCopy())
            val snapshot = base.snapshot(copies.snapshotFile("2026-03-17"))
            copies.write("2026-03-17", snapshot)
            base.copied(snapshot.revision)
            assertFalse(base.changedSinceCopy())
            base.recordForecasts(tracker, project, emptyList())
            assertFalse(base.changedSinceCopy(), "a write that wrote nothing")
            base.recordForecasts(tracker, project, listOf(RecordedForecast("1.0", "2026-03-17", null, null, null, 1, 0, null)))
            assertTrue(base.changedSinceCopy())
            // A change made while the copy was being written is not lost: the copy bears the revision it was taken at.
            val second = base.snapshot(copies.snapshotFile("2026-03-18"))
            base.skipHistory(tracker, project, 1, "2026-03-18")
            copies.write("2026-03-18", second)
            base.copied(second.revision)
            assertTrue(base.changedSinceCopy())
        }
        // What the base knows of its copies is in its file.
        LearningStore.open(dir.resolve("learning.db")).use { assertTrue(it.changedSinceCopy()) }
    }

    /**
     * machine-learning R42: a copy that does not hold what the base held is deleted with what was written for it,
     * and the copies of the other days stay.
     */
    @Test
    fun aCopyThatFailsIsDeletedAndLeavesTheOthers() {
        LearningStore.open(dir.resolve("learning.db")).use { base ->
            base.refresh("2026-03-17", item(1))
            val first = copies.write("2026-03-17", base.snapshot(copies.snapshotFile("2026-03-17")))
            base.refresh("2026-03-18", item(1), item(2))
            val snapshot = base.snapshot(copies.snapshotFile("2026-03-18"))
            val other = snapshot.copy(content = snapshot.content.copy(items = 5))
            val refused = assertFailsWith<IllegalStateException> { copies.write("2026-03-18", other) }
            assertEquals("the copy holds 2 work items, 0 events, 0 comments, 0 forecasts and 0 predictions, and the base 5 work items, 0 events, 0 comments, 0 forecasts and 0 predictions", refused.message)
            assertEquals(listOf(first), copies.list())
            assertEquals(listOf("learning-2026-03-17.db.gz"), files())
            // A snapshot that is no base at all.
            val broken = copies.snapshotFile("2026-03-18").also { Files.write(it, ByteArray(2048) { 7 }) }
            assertFailsWith<Exception> { copies.write("2026-03-18", snapshot.copy(file = broken)) }
            assertEquals(listOf("learning-2026-03-17.db.gz"), files())
        }
    }

    /** machine-learning R42: the copies of the days that are not kept are deleted, and nothing else of the directory. */
    @Test
    fun deletesTheCopiesThatAreNotKept() {
        assertEquals(emptyList(), copies.list(), "no directory yet")
        assertEquals(emptyList(), copies.prune(emptySet()))
        LearningStore.open(dir.resolve("learning.db")).use { base ->
            for (day in listOf("2026-03-16", "2026-03-17", "2026-03-18")) {
                base.refresh(day, item(1))
                copies.write(day, base.snapshot(copies.snapshotFile(day)))
            }
        }
        Files.writeString(dir.resolve("backups").resolve("notes.txt"), "mine")
        assertEquals(listOf("2026-03-16", "2026-03-17", "2026-03-18"), copies.list().map { it.day })
        assertEquals(listOf("2026-03-17"), copies.prune(setOf("2026-03-16", "2026-03-18")))
        assertEquals(listOf("learning-2026-03-16.db.gz", "learning-2026-03-18.db.gz", "notes.txt"), files())
    }
}
