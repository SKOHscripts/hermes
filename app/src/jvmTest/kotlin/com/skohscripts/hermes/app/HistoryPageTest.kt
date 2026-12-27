package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class HistoryPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("history-test").resolve("hermes.db"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, listOf(item(12, "Export"), item(13, "Import"))) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)
    private val requests = StubRequests(mutableMapOf(101L to Request(101, "Export for all", "New", "Batch A", "0.2")), emptyMap())
    private val journal = Journal(store, example)
    private val sync = LinkSync(example, store, writing(example, store), requests, {}, tracker, journal)

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, title: String) = WorkItem(number, title, WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", "Goal", projectId = 1)

    private fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            syncPage(example, store, Notice(), sync, tracker, {}, writing(example, store), journal, patience = Duration.INFINITE)
            historyPage(example, store)
        }
        check(createClient { followRedirects = false })
    }

    /** The runs of the store, the last first, each entry as its outcome, what it is about and its text. */
    private fun runs() = historyRuns(store.history(API, PROJECT, 500)).map { run ->
        run.source to run.entries.map { Triple(it.outcome, it.item?.let { n -> "item $n" } ?: it.request?.let { n -> "request $n" }, it.text) }
    }

    /** history R2: a sync of the links writes one entry for each request whose data changed, with what changed, one for each work item written, with its labels and its description, and one for each failure; a sync that changes nothing writes no run. */
    @Test
    fun journalsTheSynchronisationOfTheLinks() = runTest {
        sync.links.change { listOf(RequestLink(101, listOf(12)), RequestLink(103, listOf(13))) }
        sync.run(requests)
        val first = runs().single()
        assertEquals("links", first.first)
        assertTrue(Triple(Outcome.OK, "request 101", "First synchronisation: status New.") in first.second, "$first")
        // The cache does not hold the work item yet: what changed in it cannot be said.
        assertTrue(Triple(Outcome.OK, "item 12", "Updated.") in first.second, "$first")
        val failures = first.second.filter { it.first == Outcome.ERROR }
        assertTrue(failures.isNotEmpty() && failures.all { it.second == null && "#103 was not found" in it.third }, "$failures")
        assertFalse(first.second.any { it.second == "request 103" })

        requests.requests[101] = Request(101, "Export for all", "Resolved", "Batch A", "0.3")
        requests.requests[103] = Request(103, "Import", "New", "Batch A", null)
        sync.run(requests)
        val second = runs().first().second
        assertTrue(Triple(Outcome.OK, "request 101", "Status New → Resolved; version 0.2 → 0.3.") in second, "$second")
        assertTrue(Triple(Outcome.OK, "request 103", "First synchronisation: status New.") in second, "$second")
        // The label of the version follows the request, and the steering block is written again.
        assertEquals(Triple(Outcome.OK, "item 12", "Labels added: version:0.3; labels removed: version:0.2; description updated."), second.single { it.second == "item 12" })
        assertEquals(2, runs().size)

        // Another batch alone: the data of the request changed, neither its status nor its version.
        requests.requests[103] = Request(103, "Import", "New", "Batch B", null)
        sync.run(requests, only = 103)
        assertTrue(Triple(Outcome.OK, "request 103", "The data of the request changed.") in runs().first().second, "${runs().first()}")
        // A sync that finds the requests as they were says nothing of them.
        val before = runs().size
        sync.run(requests)
        assertFalse(runs().take(runs().size - before).any { run -> run.second.any { it.second?.startsWith("request") == true } })
    }

    /** history R1, R3, R4: a whole synchronisation is one run, with the entries of the links, the refresh, the notes of the dependency run and each of its writes with its cause; a refresh that fails is an entry, and a run that fails keeps its entries. */
    @Test
    fun journalsAWholeSynchronisation() {
        pages { client ->
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            client.post("/sync")
            val (source, entries) = runs().single()
            assertEquals("sync", source)
            assertEquals(Triple(Outcome.OK, "request 101", "First synchronisation: status New."), entries.first())
            val refresh = entries.indexOfFirst { it.third.startsWith("Refreshed: 2 work items read, 2 open, 0 closed") }
            assertTrue(refresh > 0 && entries[refresh].first == Outcome.OK && entries[refresh].second == null, "$entries")
            assertEquals(1, entries.count { it.third.startsWith("Refreshed") })
            // The refresh comes before the first write (dry-run R6): the writes of the links, then the run.
            assertEquals(Triple(Outcome.OK, "item 12", "Labels added: version:0.2; description updated."), entries[refresh + 1])
            val run = entries.drop(refresh + 2)
            assertTrue(run.isNotEmpty() && run.takeWhile { it.first == Outcome.INFO }.all { it.second == null }, "$run")
            val writes = run.dropWhile { it.first == Outcome.INFO }
            assertTrue(writes.isNotEmpty() && writes.all { it.first == Outcome.OK && it.second == "item 12" || it.second == "item 13" }, "$writes")
            assertTrue(writes.any { it.second == "item 12" && "101" in it.third }, "$writes")

            fake.fault = Fault.Status(500)
            client.post("/sync")
            val failed = runs().first().second
            assertTrue(failed.any { it.first == Outcome.ERROR && it.third.startsWith("The refresh failed") }, "$failed")
            assertEquals(2, runs().size)
        }
        runTest {
            assertFailsWith<IllegalStateException> {
                journal.record("sync") {
                    it.ok("Before the failure.")
                    error("stopped")
                }
            }
            assertEquals("sync" to listOf(Triple(Outcome.OK, null, "Before the failure.")), runs().first())
        }
    }

    /** history R5: a text stops before a cause that is not plain text, whatever its outcome, and is whole otherwise. */
    @Test
    fun leavesOutACauseThatIsNotPlainText() = pages { client ->
        val run = "2026-03-18T09:00:00Z"
        val texts = listOf(
            Outcome.ERROR to "The refresh failed: cannot reach gitlab.example.org: Connection reset\rby the peer. The cache is as it was.",
            Outcome.ERROR to "#101: cannot reach requests.example.org: Connection refused",
            Outcome.INFO to "The section was not written: cannot reach requests.example.org: Connection reset\nby the peer",
        )
        store.addHistory(API, PROJECT, texts.map { (outcome, text) -> HistoryEntry(run, run, "sync", outcome, text) })
        val html = client.get("/history").bodyAsText()
        assertEquals(
            listOf("The refresh failed: cannot reach gitlab.example.org", "#101: cannot reach requests.example.org: Connection refused", "The section was not written: cannot reach requests.example.org"),
            rows(html).drop(1).map { it[3] },
        )
        assertFalse("by the peer" in html)
    }

    /** history R5, R6: the page shows the runs, the last first and open, each with its counts and its entries, a work item and a request linked, a text as text; it says when older entries are not shown, and when there is none; the right "history" reads it. */
    @Test
    fun showsTheHistory() = pages { client ->
        val empty = client.get("/history").bodyAsText()
        for (part in listOf("<title>History · HERMES</title>", "<h1>History</h1>", "<a href=\"/history\" aria-current=\"page\">History</a>", "<p class=\"empty\">Nothing was synchronised yet.</p>")) assertTrue(part in empty, "$part\n$empty")
        assertFalse("<details" in empty)

        store.saveWorkItem(API, PROJECT, item(12, "Export"), example.tracking())
        val nine = "2026-03-18T09:00:00Z"
        val ten = "2026-03-18T10:00:00Z"
        store.addHistory(
            API, PROJECT,
            listOf(
                HistoryEntry(nine, "2026-03-18T09:00:01Z", "links", Outcome.OK, "First synchronisation: status New.", request = 101),
                HistoryEntry(nine, "2026-03-18T09:00:02Z", "links", Outcome.ERROR, "request 103: <b>not found</b>"),
            ),
        )
        store.addHistory(
            API, PROJECT,
            listOf(
                HistoryEntry(ten, "2026-03-18T10:00:01Z", "sync", Outcome.OK, "Labels added: state::blocked.", item = 12),
                HistoryEntry(ten, "2026-03-18T10:00:02Z", "sync", Outcome.INFO, "A cycle: #12, #13."),
                HistoryEntry(ten, "2026-03-18T10:00:03Z", "sync", Outcome.OK, "Blocked by the request #101.", item = 14),
            ),
        )
        val html = client.get("/history").bodyAsText()
        fun time(instant: String) = localTime(Instant.parse(instant))
        val summaries = Regex("<summary>(.*?)</summary>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()
        assertEquals(listOf("${time(ten)} whole synchronisation 3 entries: 2 done 1 note", "${time(nine)} links 2 entries: 1 done 1 failed"), summaries.map(::visible))
        // The closed line of a run: its start in the monospace, its counts muted, its notes and its failures in their chips.
        assertTrue(
            "<span class=\"mono\">${time(ten)}</span>" in summaries[0] && "<span class=\"muted\">3 entries: 2 done</span>" in summaries[0] &&
                "<span class=\"chip chip-short\">1 note</span>" in summaries[0] && "chip-error" !in summaries[0],
            summaries[0],
        )
        assertTrue("<span class=\"chip chip-error\">1 failed</span>" in summaries[1] && "chip-short" !in summaries[1], summaries[1])
        assertEquals(1, Regex("<details class=\"fold\" open").findAll(html).count())
        assertTrue(html.indexOf("<details class=\"fold\" open") < html.indexOf(time(ten)) && html.indexOf(time(ten)) < html.indexOf("<details class=\"fold\">"), html)
        val header = listOf("Time", "About", "Outcome", "What happened")
        assertEquals(
            listOf(
                header,
                listOf(time("2026-03-18T10:00:01Z"), "#12", "done", "Labels added: state::blocked."),
                listOf(time("2026-03-18T10:00:02Z"), "", "note", "A cycle: #12, #13."),
                listOf(time("2026-03-18T10:00:03Z"), "#14", "done", "Blocked by the request #101."),
                header,
                listOf(time("2026-03-18T09:00:01Z"), "request #101", "done", "First synchronisation: status New."),
                listOf(time("2026-03-18T09:00:02Z"), "", "failed", "request 103: <b>not found</b>"),
            ),
            rows(html),
        )
        // A cached work item and a request are links; a work item that the cache does not hold is text.
        for (part in listOf(
            "<span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a></span>", "<a href=\"https://requests.example.org/issues/101\">request #101</a>",
            "<td><span class=\"mono\">#14</span></td>", "&lt;b&gt;not found&lt;/b&gt;", "<caption>What the run of ${time(ten)} did</caption>",
            // The outcome of an entry is a chip: green, outlined, red.
            "<td><span class=\"chip chip-done\">done</span></td>", "<td><span class=\"chip chip-short\">note</span></td>", "<td><span class=\"chip chip-error\">failed</span></td>",
        )) assertTrue(part in html, "$part\n$html")
        assertFalse("Only the 2,000 newest" in html)

        store.addHistory(API, PROJECT, (1..1999).map { HistoryEntry("2026-03-19T08:00:00Z", "2026-03-19T08:00:01Z", "sync", Outcome.OK, "Entry $it.") })
        val limited = client.get("/history").bodyAsText()
        assertTrue("<p>Only the 2,000 newest entries are shown.</p>" in limited)
        assertEquals(2000 + 2, rows(limited).size)
        assertTrue("1,999 entries: 1999 done" in limited && "<span class=\"muted\">1 entry: 1 done</span>" in limited, limited.take(4000))

        assertEquals(Permission.HISTORY_READ, permissionFor(HttpMethod.Get, "/history"))
        assertEquals(Permission.ADMIN_SETTINGS, permissionFor(HttpMethod.Post, "/history"))
    }
}
