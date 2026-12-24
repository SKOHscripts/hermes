package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.RequestInfo
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class SyncPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("sync-test").resolve("hermes.db"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, listOf(item(12, "Export"), item(13, "Import"))) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)
    private val requests = StubRequests(
        mutableMapOf(101L to Request(101, "Export for all", "New", "Batch A", "0.2"), 102L to Request(102, "Old import", "Resolved", "Batch A", "0.1")),
        emptyMap(),
    )
    private val err = mutableListOf<String>()

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, title: String, description: String = "Goal") =
        WorkItem(number, title, WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", description, projectId = 1)

    private fun pages(profile: Profile = example, requests: StubRequests? = this.requests, check: suspend (HttpClient, LinkSync) -> Unit) = testApplication {
        val sync = LinkSync(profile, store, writing(profile, store), requests, err::add, tracker)
        application { syncPage(profile, store, Notice(), sync, tracker, err::add, writing(profile, store)) }
        check(createClient { followRedirects = false }, sync)
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/sync").bodyAsText())?.groupValues?.get(1)?.replace("&quot;", "\"")

    private fun blockedBy(number: Long) = fake.workItem(PROJECT, number).description.substringAfter("## Blocked by", "")

    /** The card of figures of a page: each name with its number. */
    private fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure\">(\\d+)</span></dd>").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()

    /** What the page "Synchronise" says it does, step by step. */
    private fun steps(html: String) = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringAfter("<h2>What it does</h2>").substringBefore("</ol>")).map { visible(it.groupValues[1]) }.toList()

    /** dependencies R29: a request is known from its link once read, resolved by its closing date or its status; another one that a description declares is read from the request tracker, and left out when it cannot be. */
    @Test
    fun gathersWhatIsKnownOfTheRequests() = runTest {
        val links = listOf(
            RequestLink(101, listOf(12), subject = "Export", status = "Resolved in 0.2", batch = "Batch A", version = "0.2", syncedAt = "T1"),
            RequestLink(102, status = "New", closedAt = "2026-02-01T10:00:00Z", syncedAt = "T1"),
            RequestLink(103, status = "New", syncedAt = "T1"),
            RequestLink(104, listOf(12), status = "Resolved"),
        )
        val descriptions = listOf("Goal\n\n## Blocked by\n\n| #103 | Request | - | - | **blocking** |\n| #105 | Request | - | - | **blocking** |\n| #106 | Request | - | - | lifted |", "No section")
        requests.requests[105] = Request(105, "By hand", "Closed", "Batch Z", "9.0")
        val fromLinks = mapOf(
            101L to RequestInfo("0.2", "Resolved in 0.2", done = true, subject = "Export", batch = "Batch A"),
            102L to RequestInfo("", "New", done = true),
            103L to RequestInfo("", "New"),
        )
        val known = knownRequests(links, descriptions, example.dependencies!!, listOf("Resolved", "Closed"), requests)
        assertEquals(fromLinks + (105L to RequestInfo("9.0", "Closed", done = true, subject = "By hand", batch = "Batch Z")), known)
        // Without the key of the request tracker, the links alone.
        assertEquals(fromLinks, knownRequests(links, descriptions, example.dependencies!!, listOf("Resolved", "Closed"), null))
    }

    /** dependencies R30: the request sync, the refresh, then the run, their sentences in one notice and the cache as the tracker is after the writes; a failed refresh leaves the run out; a profile without dependency settings has no run. The page says its steps, and why this profile leaves one out. */
    @Test
    fun synchronisesEverything() {
        pages { client, sync ->
            val page = client.get("/sync").bodyAsText()
            for (part in listOf(
                "<title>Synchronise · HERMES</title>", "<h1>Synchronise everything</h1>", "<a href=\"/sync\" aria-current=\"page\">Synchronise</a>",
                "<form action=\"/sync\" method=\"post\">", "<button type=\"submit\" class=\"button-primary\">Synchronise everything</button>",
                "<a href=\"/sync/preview\" class=\"button button-secondary\">Preview the synchronisation</a>",
            )) assertTrue(part in page, "$part\n$page")
            assertEquals(
                listOf(
                    "Reads the linked requests and writes what they change on the work items.", "Refreshes the cache.",
                    "Runs the dependency run: request blockers of the links, ancestor labels and must-have milestone, native links, releases and priorities, blocked-by sections, blocked state.",
                ),
                steps(page),
            )
            assertEquals(HttpStatusCode.Forbidden, client.post("/sync") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
            assertEquals(0, fake.writeAttempts)

            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            val answer = client.post("/sync")
            assertEquals(HttpStatusCode.SeeOther to "/sync", answer.status to answer.headers[HttpHeaders.Location])
            val notice = client.notice()!!
            assertTrue(notice.startsWith("Synchronised: 1 request read, 0 failed, 0 sub-requests discovered. Work items: 1 changed, 0 failed; related marks added: 0. Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed. Dependency run: "), notice)
            assertTrue(Regex("Dependency run: (\\d+) writes sent, 0 failed \\(1 request blockers, 0 ancestor labels and must-have milestone, \\d+ native links, \\d+ propagation, \\d+ blocked-by sections, 1 derived states\\)\\.$").containsMatchIn(notice), notice)
            assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in blockedBy(12), blockedBy(12))
            assertTrue("state::blocked" in fake.workItem(PROJECT, 12).labels)
            // The cache is the tracker after the writes.
            // The cache holds what the tracker holds, and the entry days it records itself (storage R19): #12 is blocked from this run on.
            val cached = store.workItems(API, PROJECT).sortedBy { it.number }
            assertEquals(listOf(12L, 13L).map { fake.workItem(PROJECT, it) }, cached.map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
            assertEquals(listOf(true, false), cached.map { it.blockedSince != null })
            // The notes of the run go to the standard error, and nothing else did.
            assertTrue(err.isNotEmpty() && err.all { it.startsWith("sync: note: ") }, "$err")

            client.post("/sync")
            assertTrue(client.notice()!!.endsWith("Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed. Dependency run: nothing to write."))

            // A refresh that fails is said, and the run is left out.
            fake.fault = Fault.Status(500)
            client.post("/sync")
            val failed = client.notice()!!
            assertTrue("The refresh failed: the tracker answered HTTP 500. The cache is as it was." in failed && "Dependency run" !in failed, failed)
            assertTrue(err.any { it.startsWith("sync: The refresh failed: ") }, "$err")
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client, _ ->
            fake.fault = null
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[2].endsWith("blocked state. The profile has no dependency settings: the dependency run is left out.") && "/sync/preview" in page, page)
            client.post("/sync")
            assertTrue(client.notice()!!.endsWith("Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed."))
            assertTrue("<p>The profile has no dependency settings: the dependency run is left out.</p>" in client.get("/sync/preview").bodyAsText())
        }
        // The requests are left out without the key of their tracker, and without a request tracker.
        pages(requests = null) { client, _ ->
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[0].endsWith("on the work items. No key for the request tracker: run `hermes token set --request-tracker` or set HERMES_REQUEST_TRACKER_KEY."), page)
        }
        pages(example.copy(requestTracker = null), requests = null) { client, _ ->
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[0].endsWith("on the work items. The profile names no request tracker: the requests are left out."), page)
        }
    }

    /** dependencies R32: with a profile in French, the preview and the history say each write of the run in French. */
    @Test
    fun wordsTheWritesInTheLanguageOfTheProfile() = pages { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12))) }
        val said = listOf("bloquants de demande venus des liaisons : +#101", "« state::blocked » posé")
        try {
            useLanguage("fr")
            val preview = client.get("/sync/preview").bodyAsText()
            for (text in said) assertTrue(text in preview, "$text\n$preview")
            client.post("/sync")
            val history = store.history(API, PROJECT, 100).map { it.text }
            for (text in said) assertTrue(text in history, "$text\n$history")
        } finally {
            useLanguage("en")
        }
    }

    /** dependencies R31: the preview plans the run and writes nothing: its writes counted by kind, what it read, its notes and one row per write, with the work item, the step and what would change. */
    @Test
    fun previewsTheRun() = pages { client, sync ->
        store.replaceProjectCache(API, PROJECT, listOf(item(12, "Export <all>"), item(13, "Import")), emptyList())
        sync.links.change { listOf(RequestLink(101, listOf(12), status = "New", version = "0.2", syncedAt = "T1")) }
        val html = client.get("/sync/preview").bodyAsText()
        for (part in listOf(
            "<title>Preview of the synchronisation · HERMES</title>", "<h1>Preview of the synchronisation</h1>", "<h2>Dependency run</h2>", "<caption>Planned writes of $PROJECT</caption>",
            "<span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a></span> Export &lt;all&gt;",
            "<a href=\"/sync\" class=\"button button-secondary\">Back to &quot;Synchronise everything&quot;</a>",
        )) assertTrue(part in html, "$part\n$html")
        val table = rows(html.substringAfter("<caption>Planned writes of $PROJECT</caption>"))
        assertEquals(listOf("Work item", "Step", "Change"), table[0])
        // The description that a write changes is folded in its row (dry-run R10).
        assertEquals(listOf("#12 Export <all>", "request blockers", "request blockers from the links: +#101"), table[1].map { it.substringBefore(" Description Before nothing After ## Blocked by") })
        assertTrue(table.drop(2).all { it[0] == "#12 Export <all>" }, "$table")
        // The writes by kind: the total, those of the links with the rows of their table, then each step of the run with the rows it has.
        val counts = figures(html)
        val ofLinks = rows(html.substringAfter("<caption>Planned writes of the links on $PROJECT</caption>", "").substringBefore("</table>")).drop(1).size
        assertEquals(
            listOf("writes planned", "writes of the links", "request blockers", "ancestor labels and must-have milestone", "native links", "propagation", "blocked-by sections", "derived states"),
            counts.map { it.first },
        )
        assertEquals(listOf(ofLinks + table.size - 1, ofLinks) + counts.drop(2).map { (step, _) -> table.drop(1).count { it[1] == step } }, counts.map { it.second.toInt() })
        assertEquals(1, ofLinks)
        assertTrue("<p class=\"muted\">Synchronised: 1 request read, 0 failed, 0 sub-requests discovered.</p>" in html && "<p class=\"muted\">2 work items read.</p>" in html, html)
        assertEquals(0, fake.writeAttempts)
        assertEquals("Goal", fake.workItem(PROJECT, 12).description)

        // A release without its milestone is a note; nothing to write says so; a read that fails is said.
        assertTrue("<h3>Notes</h3>" in html && "<li>milestone &quot;v0.2 - maintenance&quot; not found: not set on #12</li>" in html, html)
        sync.links.change { emptyList() }
        val empty = client.get("/sync/preview").bodyAsText()
        assertTrue(figures(empty).all { it.second == "0" } && "<p class=\"muted\">2 work items read.</p>" in empty && "<p>Nothing to write.</p>" in empty && "<table" !in empty, empty)
        fake.fault = Fault.Status(500)
        val failed = client.get("/sync/preview").bodyAsText()
        assertTrue("<p>Dependency run impossible: the tracker answered HTTP 500</p>" in failed && "<table" !in failed, failed)
    }

    /**
     * links R24: the preview reads the requests and lists what their sync would write on each linked work item, then plans the run on the result, as the
     * sync that follows shows; nothing is sent and the links are not saved. A profile whose steering block words differ from the descriptions shows one write per linked work item.
     */
    @Test
    fun previewsTheWritesOfTheLinks() {
        fun linkRows(html: String) = rows(html.substringAfter("<caption>Planned writes of the links on $PROJECT</caption>", "").substringBefore("</table>")).drop(1)
        pages { client, sync ->
            store.replaceProjectCache(API, PROJECT, listOf(item(12, "Export"), item(13, "Import")), emptyList())
            sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
            val html = client.get("/sync/preview").bodyAsText()
            assertTrue("<h2>Requests and their work items</h2>" in html && "<p class=\"muted\">Synchronised: 1 request read, 0 failed, 0 sub-requests discovered.</p>" in html, html)
            val links = linkRows(html)
            assertEquals(listOf("#12 Export", "#13 Import", "#12 Export"), links.map { it[0] }, html)
            assertTrue(links.take(2).all { "description updated" in it[1] }, "$links")
            assertEquals("marked as related to #13", links[2][1])
            val counts = figures(html)
            assertTrue("writes of the links" to "3" in counts, html)
            // The run plans the rest of the total.
            val planned = "${counts.drop(2).sumOf { it.second.toInt() }}"
            assertEquals("writes planned" to "${3 + planned.toInt()}", counts[0])
            // Nothing was sent, and the links are as they were: never synchronised.
            assertEquals(0, fake.writeAttempts)
            assertEquals(listOf("Goal", "Goal"), listOf(12L, 13L).map { fake.workItem(PROJECT, it).description })
            assertEquals(listOf<String?>(null), sync.links.all().map { it.syncedAt })

            // The sync that follows writes what the preview listed: two work items, one related mark, and as many writes of the run.
            client.post("/sync")
            val notice = client.notice()!!
            assertTrue("Work items: 2 changed, 0 failed; related marks added: 1." in notice && "Dependency run: $planned writes sent, 0 failed" in notice, "$planned\n$notice")
            val after = client.get("/sync/preview").bodyAsText()
            assertTrue("writes of the links" to "0" in figures(after) && linkRows(after).isEmpty(), after)
        }
        // The same links under a profile whose steering block has another title: every linked work item would be rewritten.
        val other = example.copy(priorities = example.priorities!!.copy(steeringBlock = example.priorities!!.steeringBlock!!.copy(title = "Pilotage")))
        pages(other) { client, _ ->
            val writes = fake.writeAttempts
            val links = linkRows(client.get("/sync/preview").bodyAsText())
            // Each row shows the lines that would change (dry-run R10): here the title of the block tells the words of the profile from those of the project.
            val lines = " Description Before ### Steering (synchronised - do not edit by hand) After ### Pilotage"
            assertEquals(listOf("#12 Export" to "Description updated.$lines", "#13 Import" to "Description updated.$lines"), links.map { it[0] to it[1] })
            assertEquals(writes, fake.writeAttempts)
        }
    }

    /** links R15: a linked request that is not resolved is registered as a blocker of its work item and lifted once resolved; a request already resolved is not added. */
    @Test
    fun registersLinkedRequestsAsBlockers() = pages { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12)), RequestLink(102, listOf(13))) }
        client.post("/sync")
        assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in blockedBy(12), blockedBy(12))
        assertEquals("", blockedBy(13))
        assertTrue("state::blocked" in fake.workItem(PROJECT, 12).labels)

        requests.requests[101] = requests.requests.getValue(101).copy(status = "Resolved")
        client.post("/sync")
        assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | Resolved | lifted |" in blockedBy(12), blockedBy(12))
        assertFalse("state::blocked" in fake.workItem(PROJECT, 12).labels)
        assertEquals("", blockedBy(13))
    }
}
