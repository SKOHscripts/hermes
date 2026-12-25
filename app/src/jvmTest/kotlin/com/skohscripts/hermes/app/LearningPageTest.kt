package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LearningPageTest {
    private val dir = createTempDirectory("learning-page-test")
    private val example = File("../profiles/example.json").readText()
    private val profile = parseProfile(example)
    private val settings = profile.deliveryTracker
    private val noon = Clock.fixed(Instant.parse("2026-03-18T12:00:00Z"), ZoneOffset.UTC)
    private val items = listOf(
        WorkItem(1, "Export the yearly report", WorkItemState.OPEN, ""),
        WorkItem(2, "Import the budget", WorkItemState.CLOSED, "", closedAt = "2026-02-02T09:00:00Z"),
        WorkItem(3, "Print the summary", WorkItemState.OPEN, ""),
    )

    private fun copies() = LearningCopies(dir.resolve("backups")).list()

    /** One refresh of the day, recorded and copied, then [check] with the record still open and the pages served. */
    private fun recorded(keeps: Profile = profile, start: List<String> = emptyList(), check: suspend (HttpClient, Record, LocalStore) -> Unit) = testApplication {
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            openRecord(keeps, dir, {}, noon)!!.use { record ->
                refreshCache(InMemoryTracker(items), store, settings, keeps.tracking(), record)
                record.backUp().join()
                application { learningPage(keeps, record, dir, start, Notice()) }
                check(createClient { followRedirects = false }, record, store)
            }
        }
    }

    /** The pages of an installation whose record is not open: [folder] is its data directory, `null` for a demo. */
    private fun notRecorded(keeps: Profile, folder: java.nio.file.Path?, start: List<String> = emptyList(), check: suspend (HttpClient) -> Unit) = testApplication {
        application { learningPage(keeps, null, folder, start, Notice()) }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.forget(confirmed: Boolean, origin: String? = null): HttpResponse =
        submitForm("/learning/forget", parameters { if (confirmed) append("confirm", "on") }) { if (origin != null) header(HttpHeaders.Origin, origin) }

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { text -> parts.forEach { assertTrue(it in text, "missing: $it\n$text") } }

    private fun holds(file: java.nio.file.Path, text: String) = String(file.readBytes(), Charsets.ISO_8859_1).contains(text)

    /**
     * machine-learning R35: the learning page says that the record is on and since when, what the base holds, in
     * all and project by project, with the work items whose history still waits, its size, its automatic copies
     * with their day and size and what the profile keeps of them, and that nothing is learned yet. It reads the
     * right "delivery".
     */
    @Test
    fun showsTheRecordAndTheBase() = recorded { client, _, _ ->
        val html = client.get("/learning").bodyAsText()
        assertParts(
            html,
            "Learning · HERMES",
            "The record is on since 2026-03-18; the last refresh recorded is of 2026-03-18.",
            "Projects 1",
            "Work items 3 1 closed",
            "Events 1",
            "Forecasts of releases 0",
            "History to read 3 read from the tracker after the next refreshes",
            "Size ${fileSize(Files.size(dir.resolve("learning.db")))}",
            "HERMES copies the base once a day, after the first refresh that changed it, into ${dir.resolve("backups")}",
            "the last 7 days that have a copy and the first copy of each of the last 4 weeks that have one",
            "Nothing is learned yet",
        )
        val copy = copies().single()
        assertEquals(
            listOf(
                listOf("Project", "Tracker", "Work items", "Closed", "History to read"),
                listOf("example-group/example-project", "gitlab.example.org", "3", "1", "3"),
                listOf("Day", "Size"),
                listOf("2026-03-18", fileSize(copy.bytes)),
            ),
            rows(html),
        )
        // No title of a work item is shown: the page counts.
        assertFalse("Export the yearly report" in html)
        assertEquals(Permission.DELIVERY_READ, permissionFor(HttpMethod.Get, "/learning"))
        assertEquals("/learning" to "nav.learning", PAGES.last())
        assertEquals(listOf("512 B", "2.1 kB", "16.0 MB", "1.5 GB"), listOf(512L, 2_147L, 16_000_000L, 1_500_000_000L).map(::fileSize))
    }

    /**
     * machine-learning R35: the page says why nothing is recorded, and how to turn the record on: in a demo, with
     * the record off in the profile, and when the base did not open at the start, with what HERMES said of it. It
     * names a base set aside, gives the reason of a copy that failed, and says that a base cannot be read any more.
     */
    @Test
    fun saysWhyNothingIsRecorded() {
        notRecorded(profile, null) { client ->
            val html = client.get("/learning").bodyAsText()
            assertParts(html, "The demo records nothing: its project is synthetic.")
            assertFalse("Forget what was learned" in html)
            assertEquals(HttpStatusCode.NotFound, client.forget(confirmed = true).status)
        }
        val off = parseProfile(example.replace(""""record": true""", """"record": false"""))
        assertEquals(false, off.learning?.record)
        // A base recorded before the record was turned off.
        LearningStore.open(dir.resolve("learning.db")).use { it.recordRefresh(settings.apiUrl, settings.project, emptyList(), "2026-03-01", "2026-03-01T10:00:00Z") }
        notRecorded(off, dir) { client ->
            assertParts(
                client.get("/learning").bodyAsText(),
                "The record is off: nothing is recorded. Set learning.record to true in the settings, then restart HERMES.",
                "The base recorded before stays as it is (${fileSize(Files.size(dir.resolve("learning.db")))}).",
            )
        }
        val said = listOf("learning base ${dir.resolve("learning.db")}: newer than this HERMES knows", "The history of the work items is not recorded during this run.")
        notRecorded(profile, dir, said) { client ->
            assertParts(client.get("/learning").bodyAsText(), "The base is not open during this run, and nothing is recorded.", "What HERMES said of the base at its start:", said[0], said[1])
        }
        // A base set aside at the start, and a file where the directory of the copies should be.
        Files.delete(dir.resolve("learning.db"))
        Files.writeString(dir.resolve("learning-damaged-2026-03-17.db"), "damaged")
        Files.writeString(dir.resolve("backups"), "not a directory")
        recorded(start = listOf("The base was set aside as learning-damaged-2026-03-17.db, and an empty one records again; the copies of backups/ are kept until it is dealt with.")) { client, record, _ ->
            assertParts(
                client.get("/learning").bodyAsText(),
                "The record is on since 2026-03-18",
                "What HERMES said of the base at its start: The base was set aside as learning-damaged-2026-03-17.db",
                "A damaged base was set aside as learning-damaged-2026-03-17.db: no automatic copy is deleted while it is there.",
                "The last copy failed: ${record.copyFailure}",
                "No copy yet",
            )
            // A base that cannot be read any more says why in place of its figures, and offers nothing to forget.
            Files.writeString(dir.resolve("learning.db"), "not a base")
            val unread = client.get("/learning").bodyAsText()
            assertParts(unread, "The base could not be read: ")
            assertFalse("The base is not open" in unread || "Projects 1" in visible(unread) || "Forget what was learned" in unread, unread)
        }
    }

    /**
     * machine-learning R8: "Forget what was learned" asks for a confirmation that names what is deleted, then
     * deletes the base and its automatic copies and nothing else: the cache and a base set aside stay, the file of
     * the base holds no text any more, and the next refresh records again. A form that is not confirmed, or that
     * another site sends, deletes nothing. It asks for the right "settings and roles".
     */
    @Test
    fun forgetsWhatWasLearned() {
        Files.writeString(dir.resolve("learning-damaged-2026-03-17.db"), "damaged")
        recorded { client, record, store ->
            val base = dir.resolve("learning.db")
            assertParts(
                client.get("/learning").bodyAsText(),
                "Forget what was learned",
                "Deletes the base and its automatic copies, and nothing else",
                "Delete what is recorded: 3 work items, 1 event, no forecast, 1 automatic copy",
            )
            assertTrue(holds(base, "Export the yearly report"))
            // What a copy that did not end left, and a file that is not HERMES's.
            val left = listOf("learning-2026-03-10.db.tmp", "learning-2026-03-10.db.tmp-journal", "learning-2026-03-11.db.gz.partial").map { dir.resolve("backups").resolve(it) }
            left.forEach { Files.writeString(it, "Export the yearly report") }
            Files.writeString(dir.resolve("backups/notes.txt"), "mine")

            assertEquals(HttpStatusCode.Forbidden, client.forget(confirmed = true, origin = "https://elsewhere.example.org").status)
            assertEquals(HttpStatusCode.SeeOther to "/learning", client.forget(confirmed = false).let { it.status to it.headers[HttpHeaders.Location] })
            assertEquals(BaseCounts(1, 3, 1, 1, "2026-03-18", 3), record.state().counts)
            assertEquals(1, copies().size)

            assertEquals(HttpStatusCode.SeeOther to "/learning", client.forget(confirmed = true).let { it.status to it.headers[HttpHeaders.Location] })
            val after = client.get("/learning").bodyAsText()
            assertParts(after, "What was learned is forgotten: the base is empty, and 1 automatic copy was deleted.", "No refresh was recorded yet: the next one starts the base.", "Work items 0")
            assertEquals(BaseCounts(0, 0, 0, 0, null, 0), record.state().counts)
            assertEquals(emptyList(), copies())
            assertEquals(listOf("notes.txt"), Files.list(dir.resolve("backups")).use { files -> files.map { it.fileName.toString() }.toList() })
            assertFalse(holds(base, "Export the yearly report") || holds(base, "Import the budget"))
            // Nothing else: the cache, and the base that was set aside.
            assertEquals(3, store.workItems(settings.apiUrl, settings.project).size)
            assertEquals("damaged", Files.readString(dir.resolve("learning-damaged-2026-03-17.db")))

            Files.delete(dir.resolve("backups/notes.txt"))
            // The record goes on: the next refresh starts the base again, and the day gets its copy.
            refreshCache(InMemoryTracker(items), store, settings, profile.tracking(), record)
            record.backUp().join()
            assertEquals(BaseCounts(1, 3, 1, 1, "2026-03-18", 3), record.state().counts)
            assertEquals(listOf("2026-03-18"), copies().map { it.day })
        }
        // With the record off, the base is a file that nothing holds open: it is deleted with its copies.
        val off = parseProfile(example.replace(""""record": true""", """"record": false"""))
        notRecorded(off, dir) { client ->
            assertParts(client.get("/learning").bodyAsText(), "Delete the file of the base and its automatic copy")
            assertEquals(HttpStatusCode.SeeOther, client.forget(confirmed = true).status)
            assertFalse(Files.exists(dir.resolve("learning.db")))
            assertEquals(emptyList(), copies())
            assertTrue(Files.exists(dir.resolve("learning-damaged-2026-03-17.db")) && Files.exists(dir.resolve("hermes.db")))
            assertParts(client.get("/learning").bodyAsText(), "What was learned is forgotten: the base is empty, and 1 automatic copy was deleted.")
        }
        assertEquals(listOf(Permission.ADMIN_SETTINGS, Permission.ADMIN_SETTINGS), listOf(HttpMethod.Post to "/learning/forget", HttpMethod.Get to "/learning/forget").map { permissionFor(it.first, it.second) })
    }
}
