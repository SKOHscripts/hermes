package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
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
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
