package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.SavedBase
import com.skohscripts.hermes.storage.SavedForm
import com.skohscripts.hermes.storage.notInClear
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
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

    // Whether the calls of a test come from another machine than the one that runs HERMES.
    private var away = false

    /**
     * One refresh of the day, recorded and copied, then [check] with the record still open and the pages served; on
     * an installation encrypted with [key], when there is one.
     */
    private fun recorded(
        keeps: Profile = profile,
        start: List<String> = emptyList(),
        key: InstallationKey? = null,
        paged: Map<BaseProject, String> = emptyMap(),
        readings: List<String> = emptyList(),
        check: suspend (HttpClient, Record, LocalStore) -> Unit,
    ) = testApplication {
        LocalStore.open(dir.resolve("hermes.db"), key = key?.of(KeyUse.CACHE)).use { store ->
            openRecord(keeps, dir, {}, noon, key)!!.use { record ->
                refreshCache(InMemoryTracker(items), store, settings, keeps.tracking(), record)
                record.backUp().join()
                application { learningPage(keeps, record, dir, start, Notice(), paged, { readings }) { away } }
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
     * machine-learning R35, R7: the learning page lists the learning sources of the profile, each with the day it
     * was last read, and says of a source that could not be read what the tracker said; the base counts the
     * projects it read among its own.
     */
    @Test
    fun listsTheLearningSources() {
        val library = "example-group/library"
        val missing = "example-group/missing"
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(library, listOf(WorkItem(5, "Five", WorkItemState.OPEN, ""))) }
        recorded(profile.copy(learning = profile.learning!!.copy(sources = listOf(library, missing)))) { client, record, _ ->
            fun sources(html: String) = rows(html.substringAfter("The learning sources of the profile").substringBefore("</table>"))
            assertEquals(
                listOf(listOf("Source", "Last read"), listOf(library, "not read yet: it is read after the next refresh"), listOf(missing, "not read yet: it is read after the next refresh")),
                sources(client.get("/learning").bodyAsText()),
            )
            record.connect = sourceConnector { source -> GitLabTracker(settings.apiUrl, source, TEST_TOKEN, mockClient(fake), retries = 0) }
            assertEquals(1, record.readSources())
            val html = client.get("/learning").bodyAsText()
            assertEquals(
                listOf(listOf("Source", "Last read"), listOf(library, "2026-03-18"), listOf(missing, "could not be read: ${record.sourceFailures.getValue(missing)}")),
                sources(html),
            )
            assertParts(html, "Projects 2", "Work items 4 1 closed")
            assertFalse("Five" in html)
        }
    }

    /**
     * machine-learning R39: with the comments turned off in the profile, the learning page says under their count
     * that they are not read, and why.
     */
    @Test
    fun saysWhyNoCommentIsRead() = recorded(profile.copy(learning = profile.learning!!.copy(comments = false))) { client, _, _ ->
        assertParts(client.get("/learning").bodyAsText(), "Comments 0 not read: learning.comments is false in the settings", "Mentions 0")
    }

    /** machine-learning R35: the learning page names the tracker whose closed work items keep their past, which HERMES never reads and does not count (storage R38), and says how far the reading that runs is. */
    @Test
    fun saysWhichPastIsNotRead() = recorded(paged = mapOf(BaseProject(settings.apiUrl, settings.project) to "desk"), readings = listOf("desk: past read for 1 of its 2 open work items")) { client, record, _ ->
        val html = client.get("/learning").bodyAsText()
        assertParts(html, "History to read 2 read from the tracker in the background, without the closed work items of desk: HERMES does not ask for their past", "desk: past read for 1 of its 2 open work items")
        assertTrue(listOf("example-group/example-project", "gitlab.example.org", "3", "1", "2") in rows(html))
        for (item in items.filter { it.state == WorkItemState.OPEN }) record.recordHistory(InMemoryTracker(items), ItemEvents(item.number, emptyList(), emptyList(), noon.instant()))
        assertParts(client.get("/learning").bodyAsText(), "History to read 0 without the closed work items of desk: HERMES does not ask for their past")
    }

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
            "Comments 0 the tracker has no comments",
            "Mentions 0",
            "Forecasts of releases 0",
            "History to read 3 read from the tracker in the background",
            "Size ${fileSize(Files.size(dir.resolve("learning.db")))}",
            "HERMES copies the base once a day, after the first refresh that changed it, into ${dir.resolve("backups")}",
            "the last 7 days that have a copy and the first copy of each of the last 4 weeks that have one",
            "The dates of the releases are corrected by what the past ones really took", "Nothing else is learned while learning is off",
        )
        val copy = copies().single()
        assertEquals(
            listOf(
                listOf("Project", "Tracker", "Work items", "Closed", "History to read"),
                listOf("example-group/example-project", "gitlab.example.org", "3", "1", "3"),
                listOf("Day", "Size", "Restore"),
                listOf("2026-03-18", fileSize(copy.bytes), "Restore the copy of 2026-03-18"),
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
            assertParts(html, "The project of the demo is invented: its history goes in a folder that is deleted when the demo stops.")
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
                "Delete what is recorded: 3 work items, 1 event, no comment, no forecast, 1 automatic copy",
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

    private suspend fun HttpResponse.to() = status to headers[HttpHeaders.Location]

    private val seeLearning = HttpStatusCode.SeeOther to "/learning"
    private val seeRestore = HttpStatusCode.SeeOther to "/learning/restore"

    private suspend fun HttpClient.save(passphrase: String? = null, again: String? = passphrase, origin: String? = null): HttpResponse = submitForm(
        "/learning/save",
        parameters {
            if (passphrase != null) append("passphrase", passphrase)
            if (again != null) append("again", again)
        },
    ) { if (origin != null) header(HttpHeaders.Origin, origin) }

    private suspend fun HttpClient.give(bytes: ByteArray, name: String, origin: String? = null, field: String = "file"): HttpResponse = submitFormWithBinaryData(
        "/learning/restore/file",
        formData { append(field, bytes, Headers.build { append(HttpHeaders.ContentDisposition, "filename=\"$name\"") }) },
    ) { if (origin != null) header(HttpHeaders.Origin, origin) }

    private suspend fun HttpClient.confirm(confirmed: Boolean = true, origin: String? = null): HttpResponse =
        submitForm("/learning/restore/confirm", parameters { if (confirmed) append("confirm", "on") }) { if (origin != null) header(HttpHeaders.Origin, origin) }

    private suspend fun HttpClient.post(path: String, vararg fields: Pair<String, String>): HttpResponse = submitForm(path, parameters { fields.forEach { (name, value) -> append(name, value) } })

    private val more = items + listOf(WorkItem(4, "Archive the invoices", WorkItemState.OPEN, ""), WorkItem(5, "Translate the notice", WorkItemState.OPEN, ""))

    /** Every file under the data directory that shows [text] in clear. */
    private fun showing(text: String) = Files.walk(dir).use { all -> all.filter { Files.isRegularFile(it) && holds(it, text) }.map { dir.relativize(it).toString() }.sorted().toList() }

    private fun restoring() = Files.list(dir).use { files -> files.map { it.fileName.toString() }.filter { "restor" in it }.sorted().toList() }

    /**
     * machine-learning R44: "Save the base to a file" answers the base as a file to download, a copy as the
     * automatic ones, and leaves nothing behind it. "Restore" reads a file given, shows what it holds next to what
     * the base holds, and replaces the base only once confirmed: the base then holds what the file held, and the
     * base replaced is kept as the copy of the day. A form that another site sends does nothing, and every address
     * asks for the right "settings and roles".
     */
    @Test
    fun savesAndRestoresAFile() = recorded { client, record, store ->
        assertParts(
            client.get("/learning").bodyAsText(),
            "Save the base to a file",
            "The file holds the titles, the descriptions and the comments of the work items",
            "This installation is in clear, and so is the file.",
            "A restore replaces: it never merges two bases.",
            "File to restore",
        )
        assertEquals(HttpStatusCode.Forbidden, client.save(origin = "https://elsewhere.example.org").status)
        val answer = client.save()
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("attachment; filename=\"hermes-learning-2026-03-18.db.gz\"", answer.headers[HttpHeaders.ContentDisposition])
        val saved = answer.bodyAsBytes()
        assertEquals(SavedForm.COMPRESSED, SavedBase.form { saved.inputStream() })
        val content = record.state().content
        // Nothing is left of the file in the directory of the copies.
        assertEquals(listOf("learning-2026-03-18.db.gz"), Files.list(dir.resolve("backups")).use { files -> files.map { it.fileName.toString() }.toList() })

        // The base goes on: two more work items.
        refreshCache(InMemoryTracker(more), store, settings, profile.tracking(), record)
        assertEquals(5L, record.state().content.items)

        assertEquals(HttpStatusCode.Forbidden, client.give(saved, "saved.db.gz", origin = "https://elsewhere.example.org").status)
        assertEquals(seeLearning, client.get("/learning/restore").to())
        assertEquals(seeRestore, client.give(saved, "/home/someone/saved.db.gz").to())
        val asked = client.get("/learning/restore").bodyAsText()
        assertParts(
            asked,
            "Restore · HERMES",
            "This is what the file saved.db.gz holds, next to what the base holds now. Nothing is replaced yet.",
            "The base replaced is kept as one more automatic copy of 2026-03-18: it takes the place of none.",
            "Replace the base with this one",
            "Give up",
        )
        assertEquals(
            listOf(
                listOf("Content", "To restore", "The base now"),
                listOf("Work items", "3", "5"),
                listOf("Events", "1", "1"),
                listOf("Comments", "0", "0"),
                listOf("Forecasts of releases", "0", "0"),
                listOf("First day", "2026-03-18", "2026-03-18"),
                listOf("Last day", "2026-03-18", "2026-03-18"),
            ),
            rows(asked),
        )
        assertParts(client.get("/learning").bodyAsText(), "A restore waits for its confirmation.", "See what it would replace")

        // Not confirmed, or sent by another site: nothing is replaced.
        assertEquals(seeRestore, client.confirm(confirmed = false).to())
        assertEquals(HttpStatusCode.Forbidden, client.confirm(origin = "https://elsewhere.example.org").status)
        assertEquals(5L, record.state().content.items)

        assertEquals(seeLearning, client.confirm().to())
        assertParts(
            client.get("/learning").bodyAsText(),
            "The base was restored from the file saved.db.gz: it holds 3 work items and 1 event. The base it replaced is kept as the automatic copy of 2026-03-18-2.",
            "Work items 3 1 closed",
        )
        assertEquals(content, record.state().content)
        assertEquals(emptyList(), restoring())
        val kept = dir.resolve("kept").also(Files::createDirectories).resolve("learning.db")
        assertEquals(listOf("2026-03-18", "2026-03-18-2"), copies().map { it.id })
        LearningCopies(dir.resolve("backups")).restore(copies().last(), kept).use { assertEquals(5L, it.content().items) }
        assertEquals(listOf(listOf("Day", "Size", "Restore"), listOf("2026-03-18-2", fileSize(copies().last().bytes), "Restore the copy of 2026-03-18-2")), rows(client.get("/learning").bodyAsText()).drop(2).take(2))
        // Nothing waits any more.
        assertEquals(seeLearning, client.get("/learning/restore").to())
        assertEquals(seeLearning, client.confirm().to())

        for (path in listOf("/learning/save", "/learning/restore", "/learning/restore/file", "/learning/restore/open", "/learning/restore/confirm", "/learning/restore/give-up")) {
            assertEquals(Permission.ADMIN_SETTINGS, permissionFor(HttpMethod.Post, path), path)
        }
        assertEquals(Permission.ADMIN_SETTINGS, permissionFor(HttpMethod.Get, "/learning/restore"))
    }

    /**
     * machine-learning R43: each automatic copy has its "Restore the copy of <day>", which restores as a file does:
     * the comparison, then the confirmation. A day that has no copy restores nothing, and a restore given up
     * replaces nothing and leaves nothing beside the base.
     */
    @Test
    fun restoresAnAutomaticCopy() = recorded { client, record, store ->
        assertParts(client.get("/learning").bodyAsText(), "Restore the copy of 2026-03-18")
        refreshCache(InMemoryTracker(more), store, settings, profile.tracking(), record)

        assertEquals(seeLearning, client.post("/learning/restore", "copy" to "2026-01-01").to())
        assertParts(client.get("/learning").bodyAsText(), "There is no automatic copy of 2026-01-01.")
        assertEquals(seeLearning, client.post("/learning/restore", "copy" to "../../learning").to())
        assertEquals(emptyList(), restoring())

        assertEquals(seeRestore, client.post("/learning/restore", "copy" to "2026-03-18").to())
        assertEquals(listOf("learning.db.restoring"), restoring())
        assertEquals(seeLearning, client.post("/learning/restore/give-up").to())
        assertParts(client.get("/learning").bodyAsText(), "The restore was given up: nothing was replaced.", "Work items 5")
        assertEquals(emptyList(), restoring())
        // Nothing waits: giving up again says nothing.
        assertEquals(seeLearning, client.post("/learning/restore/give-up").to())
        assertFalse("given up" in client.get("/learning").bodyAsText())

        assertEquals(seeRestore, client.post("/learning/restore", "copy" to "2026-03-18").to())
        assertParts(client.get("/learning/restore").bodyAsText(), "This is what the automatic copy of 2026-03-18 holds, next to what the base holds now.")
        assertEquals(seeLearning, client.confirm().to())
        assertParts(
            client.get("/learning").bodyAsText(),
            "The base was restored from the automatic copy of 2026-03-18: it holds 3 work items and 1 event. The base it replaced is kept as the automatic copy of 2026-03-18-2.",
            "Work items 3 1 closed",
        )
        assertEquals(3L, record.state().content.items)
    }

    /**
     * machine-learning R44: what is no base of HERMES, a base that a newer HERMES saved, and a form without a file
     * are refused with their reason: nothing waits, and nothing is kept of the file.
     */
    @Test
    fun refusesAFileThatIsNoBase() = recorded { client, record, _ ->
        assertEquals(seeLearning, client.give("Export the yearly report, in a note".toByteArray(), "notes.txt").to())
        assertParts(client.get("/learning").bodyAsText(), "This file is not a learning base of HERMES.")
        assertEquals(emptyList(), restoring())

        val newer = dir.resolve("newer.db")
        Files.copy(dir.resolve("learning.db"), newer)
        java.sql.DriverManager.getConnection("jdbc:sqlite:$newer").use { it.createStatement().use { statement -> statement.execute("PRAGMA user_version = 999") } }
        val saved = java.io.ByteArrayOutputStream().also { bytes -> java.util.zip.GZIPOutputStream(bytes).use { it.write(Files.readAllBytes(newer)) } }.toByteArray()
        Files.delete(newer)
        assertEquals(seeLearning, client.give(saved, "newer.db.gz").to())
        assertParts(client.get("/learning").bodyAsText(), "This base was saved by a newer HERMES.")

        assertEquals(seeLearning, client.give(saved, "saved.db.gz", field = "other").to())
        assertParts(client.get("/learning").bodyAsText(), "Choose a file to restore.")
        assertEquals(null, record.waiting)
        assertEquals(emptyList(), restoring())
        assertEquals(3L, record.state().content.items)
    }

    private val key = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000).second
    private val ofTheFile = "a passphrase for the file"

    /**
     * encryption R13: on an encrypted installation, the file on request is encrypted under a passphrase of its own,
     * asked twice and of 12 characters or more; restoring it asks for that passphrase, and a wrong one opens
     * nothing. The base restored is encrypted as the installation is. From another machine, no passphrase of a
     * file is typed: the forms are not shown, and their addresses refuse.
     */
    @Test
    fun theFileOfAnEncryptedInstallationHasItsOwnPassphrase() = recorded(key = key) { client, record, store ->
        val page = client.get("/learning").bodyAsText()
        assertParts(page, "The file is encrypted under a passphrase of its own, of 12 characters or more", "Passphrase of the file", "The same passphrase again")
        assertFalse("This installation is in clear" in page)

        assertEquals(seeLearning, client.save("too short").to())
        assertParts(client.get("/learning").bodyAsText(), "A passphrase has 12 characters or more.")
        assertEquals(seeLearning, client.save(ofTheFile, again = "another passphrase").to())
        assertParts(client.get("/learning").bodyAsText(), "The two passphrases differ.")

        val answer = client.save(ofTheFile)
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("attachment; filename=\"hermes-learning-2026-03-18.rows.gz.enc\"", answer.headers[HttpHeaders.ContentDisposition])
        val saved = answer.bodyAsBytes()
        assertEquals(SavedForm.PASSPHRASE, SavedBase.form { saved.inputStream() })
        assertFalse("Export the yearly report" in String(saved, Charsets.ISO_8859_1))
        val content = record.state().content
        refreshCache(InMemoryTracker(more), store, settings, profile.tracking(), record)

        assertEquals(seeRestore, client.give(saved, "saved.rows.gz.enc").to())
        val asked = client.get("/learning/restore").bodyAsText()
        assertParts(asked, "The file saved.rows.gz.enc is encrypted under a passphrase of its own: type it to read what the file holds.", "Passphrase of the file", "Open the file")
        assertFalse("Nothing is replaced yet" in asked)
        // No comparison yet: a confirmation replaces nothing.
        assertEquals(seeLearning, client.confirm().to())
        assertEquals(5L, record.state().content.items)

        assertEquals(seeRestore, client.post("/learning/restore/open", "passphrase" to "correct horse battery").to())
        assertParts(client.get("/learning/restore").bodyAsText(), "This is not the passphrase of this file, or the file is damaged.", "Open the file")
        assertEquals(seeRestore, client.post("/learning/restore/open", "passphrase" to ofTheFile).to())
        assertParts(client.get("/learning/restore").bodyAsText(), "This is what the file saved.rows.gz.enc holds, next to what the base holds now.")
        assertEquals(listOf("learning.db.restoring"), restoring())
        assertTrue(notInClear(dir.resolve("learning.db.restoring")))

        assertEquals(seeLearning, client.confirm().to())
        assertEquals(content, record.state().content)
        assertTrue(notInClear(dir.resolve("learning.db")))
        assertEquals(emptyList(), showing("Export the yearly report"))

        // From another machine.
        away = true
        val elsewhere = client.get("/learning").bodyAsText()
        assertParts(elsewhere, "On an encrypted installation, the passphrase of a file is typed on the machine that runs HERMES.")
        assertFalse("Passphrase of the file" in elsewhere)
        assertEquals(HttpStatusCode.Forbidden, client.save(ofTheFile).status)
        assertEquals(seeRestore, client.give(saved, "saved.rows.gz.enc").to())
        val there = client.get("/learning/restore").bodyAsText()
        assertParts(there, "On an encrypted installation, the passphrase of a file is typed on the machine that runs HERMES.")
        assertFalse("Open the file" in there)
        assertEquals(HttpStatusCode.Forbidden, client.post("/learning/restore/open", "passphrase" to ofTheFile).status)
        assertEquals(null, record.waiting?.content)
    }

    /**
     * encryption R13: a file in clear restores on an encrypted installation without a passphrase of its own, and
     * nothing of it is written in clear on the way: while the restore waits and once it is done, no file of the
     * data directory shows a text of the file.
     */
    @Test
    fun aFileInClearEntersAnEncryptedInstallationEncrypted() {
        val other = createTempDirectory("learning-page-test-clear")
        val file = other.resolve("saved.db.gz")
        LearningStore.open(other.resolve("learning.db")).use { base ->
            base.recordRefresh("https://tracker.example.org/api/v4", "group/app", listOf(RecordedItem(1, "A title written in clear", "", WorkItemState.OPEN)), "2026-03-10", "2026-03-10T10:00:00Z")
            SavedBase.save(base.snapshot(other.resolve("snapshot.tmp")), file)
        }
        val saved = Files.readAllBytes(file)
        recorded(key = key) { client, record, _ ->
            assertEquals(seeRestore, client.give(saved, "saved.db.gz").to())
            assertParts(client.get("/learning/restore").bodyAsText(), "This is what the file saved.db.gz holds, next to what the base holds now.")
            assertEquals(listOf("learning.db.restoring"), restoring())
            assertTrue(notInClear(dir.resolve("learning.db.restoring")))
            assertEquals(emptyList(), showing("A title written in clear"))

            assertEquals(seeLearning, client.confirm().to())
            assertEquals(1L, record.state().content.items)
            assertTrue(notInClear(dir.resolve("learning.db")))
            assertEquals(emptyList(), showing("A title written in clear"))
            // The base replaced is the copy of the day, encrypted as the copies of this installation are.
            assertEquals(
                listOf("learning-2026-03-18-2.rows.gz.enc", "learning-2026-03-18.rows.gz.enc"),
                Files.list(dir.resolve("backups")).use { files -> files.map { it.fileName.toString() }.sorted().toList() },
            )
        }
    }
}
