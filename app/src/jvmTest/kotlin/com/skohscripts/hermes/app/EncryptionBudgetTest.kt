package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.CopyKeys
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionFile
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

/**
 * The bounds of encryption § Non-functional requirements, measured. The unlock is measured at each run of the tests.
 * The two others run on request, `HERMES_MEASURES=1 ./gradlew :app:jvmTest --rerun --tests '*EncryptionBudgetTest*'`:
 * one compares times of a few milliseconds, which a machine shared with other work makes fail by chance, and the
 * other fills a base of 100,000 work items.
 */
class EncryptionBudgetTest {
    private val dir = createTempDirectory("encryption-budget")
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val settings = profile.deliveryTracker
    private val clock = Clock.fixed(Instant.parse("2026-03-18T12:00:00Z"), ZoneOffset.UTC)
    private val passphrase = "correct horse battery"

    private fun onRequest() = assumeTrue("measured on request: HERMES_MEASURES=1", System.getenv("HERMES_MEASURES") == "1")

    // Texts of the length of a real work item: a title, and a description of a few paragraphs.
    private fun text(number: Long, words: Int) = (1..words).joinToString(" ") { "word${(number * 31 + it * 17) % 997}" }

    private val listed = (1..500L).map {
        WorkItem(
            it, "Item $it ${text(it, 6)}", if (it % 3 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://tracker.example.org/$it", description = text(it, 150),
            labels = listOf("state::doing", "priority::${it % 4}", "theme::t${it % 7}"), milestone = "0.${it % 5}", createdAt = "2026-01-05T09:00:00Z",
        )
    }

    /** An installation of [profile] in the data directory [folder], encrypted with [key] or in clear, with its cache and its record open. */
    private inner class Installation(folder: Path, key: InstallationKey?, private val profile: Profile = this.profile) : AutoCloseable {
        val store = LocalStore.open(folder.also(Files::createDirectories).resolve("hermes.db"), clock, key?.of(KeyUse.CACHE))
        val record = openRecord(profile, folder, {}, clock, key)!!

        /** A refresh from [tracker]. */
        fun refresh(tracker: DeliveryTracker): Duration = measureTime { runBlocking { refreshCache(tracker, store, profile.deliveryTracker, profile.tracking(), record) } }

        /** The page of the work items. */
        fun page(): Duration = measureTime {
            testApplication {
                application { backlogPage(profile, store, Notice()) { LocalDate.parse("2026-03-18") } }
                assertTrue("Item 500 " in client.get("/work-items").bodyAsText())
            }
        }

        override fun close() {
            record.close()
            store.close()
        }
    }

    /**
     * encryption R7: a page of 500 work items, and a refresh of 500 work items, each take at most 50 ms more on an
     * encrypted installation than in clear (§ Non-functional requirements). The tracker is the fake one, served on
     * the same machine. The two installations work in turn, so that whatever slows the machine slows both, and the
     * fastest run of each is compared, after four that warm the machine up: a run slowed by something else says
     * nothing of the cipher.
     */
    @Test
    fun aPageAndARefreshCostLittleMore() {
        onRequest()
        val (_, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        val server = runBlocking { FakeGitLabServer.start(FakeGitLab("demo-token").apply { addProject(settings.project, listed) }) }
        val remote = profile.copy(deliveryTracker = settings.copy(apiUrl = server.apiUrl))
        val tracker = GitLabTracker(server.apiUrl, settings.project, "demo-token", Outbound.of(emptyMap()).client(server.apiUrl))
        val best = mutableMapOf<String, Duration>()
        try {
            Installation(dir.resolve("clear"), null, remote).use { clear ->
                Installation(dir.resolve("encrypted"), key, remote).use { encrypted ->
                    repeat(16) { run ->
                        for ((name, installation) in listOf("clear" to clear, "encrypted" to encrypted)) {
                            val times = mapOf("refresh" to installation.refresh(tracker), "page" to installation.page())
                            if (run > 3) for ((part, time) in times) best["$name $part"] = minOf(best["$name $part"] ?: Duration.INFINITE, time)
                        }
                    }
                }
            }
        } finally {
            server.stop()
        }
        val measured = listOf("refresh", "page").associateWith { best.getValue("clear $it") to best.getValue("encrypted $it") }
        for ((part, times) in measured) println("encryption budget: $part of 500 work items, clear ${times.first}, encrypted ${times.second}, ${times.second - times.first} more")
        for ((part, times) in measured) assertTrue(times.second - times.first <= 50.milliseconds, "$part: clear ${times.first}, encrypted ${times.second}")
    }

    /**
     * encryption R3: unlocking an installation of 500 work items takes less than 2 seconds, the derivation of the key
     * at its real cost included (§ Non-functional requirements): the key file is read, the passphrase tried, the
     * cache and the learning base opened, and the base checked.
     */
    @Test
    fun unlocksInTime() {
        val folder = dir.resolve("unlock")
        Files.createDirectories(folder)
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray())
        ProtectionFile.write(folder, protection)
        Installation(folder, key).use { it.refresh(InMemoryTracker(listed)) }
        val time = measureTime {
            val read = ProtectionFile.read(folder) as Protection.Encrypted
            val unlocked = ProtectionFile.unlock(read, passphrase.toCharArray())!!
            Installation(folder, unlocked).use { assertEquals(500, it.store.workItems(settings.apiUrl, settings.project).size) }
        }
        println("encryption budget: unlock in $time")
        assertTrue(time < 2.seconds, "unlock in $time")
    }

    /**
     * encryption R12: the automatic copy of a base of 100,000 work items is written, compressed, sealed and read
     * back in less than 10 seconds (§ Non-functional requirements).
     */
    @Test
    fun copiesALargeBaseInTime() {
        onRequest()
        val (_, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        val folder = dir.resolve("large")
        Files.createDirectories(folder)
        val copies = LearningCopies(folder.resolve("backups"), CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES)))
        LearningStore.open(folder.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            for (project in 1..10) {
                val recorded = (1..10_000L).map { RecordedItem(it, "Item $it ${text(it, 6)}", text(it + project, 60), WorkItemState.OPEN, listOf("state::doing", "priority::${it % 4}")) }
                base.recordRefresh(settings.apiUrl, "group/project-$project", recorded, "2026-03-17", "2026-03-17T10:00:00Z")
            }
            assertEquals(100_000, base.content().items)
            val (copy, time) = measureTimedValue { copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18"))) }
            println("encryption budget: copy of a base of 100,000 work items (${Files.size(folder.resolve("learning.db"))} bytes) written in $time, ${Files.size(copy.file)} bytes")
            assertTrue(time < 10.seconds, "copy in $time")
        }
    }
}
