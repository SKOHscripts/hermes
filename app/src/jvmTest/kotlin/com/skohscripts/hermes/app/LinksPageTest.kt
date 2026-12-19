package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class LinksPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("links-test").resolve("hermes.db"))
    private val links = LinkStore(store, example.deliveryTracker)

    init {
        store.replaceProjectCache(
            API, PROJECT,
            listOf(
                WorkItem(12, "Export <the> list", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/12"),
                WorkItem(13, "Old import", WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/13"),
            ),
            emptyList(),
        )
    }

    @AfterTest
    fun close() = store.close()

    private fun pages(
        profile: Profile = example,
        requests: RequestTracker? = null,
        err: (String) -> Unit = {},
        tracker: DeliveryTracker? = null,
        check: suspend (HttpClient) -> Unit,
    ) = testApplication {
        application { linksPage(profile, store, Notice(), LinkSync(profile, store, requests, err, tracker)) }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/links").bodyAsText())?.groupValues?.get(1)

    /** links R3: the page lists the links by request number with their cached work items, the forms of each, and the creation form; without a request tracker it says so. */
    @Test
    fun listsTheLinks() {
        pages { client ->
            val empty = client.get("/links").bodyAsText()
            assertTrue("<p>No link recorded.</p>" in empty && "<table" !in empty, empty)
            links.change { listOf(RequestLink(205, listOf(13, 12, 99)), RequestLink(101)) }
            val answer = client.get("/links")
            assertEquals(HttpStatusCode.OK, answer.status)
            val html = answer.bodyAsText()
            for (part in listOf(
                "<html lang=\"en\">", "<title>Links · HERMES</title>", "<h1>Links</h1>",
                "<a href=\"/milestones\">Milestones</a> · <a href=\"/links\" aria-current=\"page\">Links</a>",
                "<p>$PROJECT on gitlab.example.org</p>", "<caption>Links of $PROJECT</caption>",
                "<a href=\"https://requests.example.org/issues/205\">#205</a>",
                "<li><a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a> Export &lt;the&gt; list</li>",
                "<li><a href=\"https://gitlab.example.org/$PROJECT/-/issues/13\">#13</a> Old import (closed)</li>", "<li>#99</li>",
                "<h2>New link</h2>", "<form action=\"/links\" method=\"post\">", "<input type=\"number\" name=\"request\" min=\"1\" required=\"required\">",
                "<input type=\"text\" name=\"workItems\">", "<button type=\"submit\">Record the link</button>", "<p>The work items are those of $PROJECT.</p>",
                "<summary>Edit the link of request #205</summary>", "<form action=\"/links/205\" method=\"post\">",
                "<input type=\"text\" name=\"workItems\" value=\"13, 12, 99\">", "<form action=\"/links/205/delete\" method=\"post\">",
                "<input type=\"checkbox\" name=\"confirm\" required=\"required\"> Delete the link of request #205; neither tracker is touched",
            )) assertTrue(part in html, "$part\n$html")
            assertEquals(
                listOf(listOf("Request", "Work items", "Edit"), listOf("#101", "no work item"), listOf("#205", "#13 Old import (closed) #12 Export <the> list #99")),
                rows(html).mapIndexed { index, row -> if (index == 0) listOf(row[0], row[6], row[7]) else listOf(row[0], row[6]) },
            )
            for (name in listOf("Request number", "Work item numbers, separated by commas")) assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(html), name)
        }
        // Without an address for requests, the number is not a link.
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            assertTrue("<td>#205</td>" in client.get("/links").bodyAsText())
        }
        pages(example.copy(requestTracker = null)) { client ->
            val html = client.get("/links").bodyAsText()
            assertTrue("<p>The profile names no request tracker: links need one.</p>" in html, html)
            assertFalse("<form" in html || "<table" in html)
            assertTrue("<a href=\"/links\" aria-current=\"page\">Links</a>" in html)
        }
        // A kept text that cannot be read is an error, not an empty list.
        store.saveSetting(API, PROJECT, "links", "not json")
        assertFailsWith<Exception> { links.all() }
    }

    /** links R1, R4: a link is recorded with its work items or none, once per request and per project; a bad number, another origin and a profile without request tracker record nothing. */
    @Test
    fun recordsALink() {
        pages { client ->
            val answer = client.form("/links", "request" to " 205 ", "workItems" to "12; 13, x, 12")
            assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("Link of request #205 recorded.", client.notice())
            assertEquals(null, client.notice())
            client.form("/links", "request" to "101")
            // A work item is in the links of several requests.
            client.form("/links", "request" to "150", "workItems" to "12")
            assertEquals(listOf(RequestLink(101), RequestLink(150, listOf(12)), RequestLink(205, listOf(12, 13))), links.all())

            client.form("/links", "request" to "205", "workItems" to "99")
            assertEquals("Request #205 already has a link: change it in the list.", client.notice())
            for (bad in listOf("", "x", "0", "-4", "1.5")) {
                client.form("/links", "request" to bad, "workItems" to "12")
                assertEquals("A link needs the number of a request.", client.notice(), bad)
            }
            assertEquals(HttpStatusCode.Forbidden, client.form("/links", "request" to "300", origin = "https://elsewhere.example.org").status)
            assertEquals(3, links.all().size)
            assertEquals(listOf(12L, 13L), links.all().last().workItems)
        }
        // Another project has its own links.
        val other = example.copy(deliveryTracker = example.deliveryTracker.copy(project = "example-group/other"))
        pages(other) { client ->
            client.form("/links", "request" to "205", "workItems" to "4")
            assertEquals(listOf(RequestLink(205, listOf(4))), LinkStore(store, other.deliveryTracker).all())
        }
        assertEquals(3, links.all().size)
        pages(example.copy(requestTracker = null)) { client ->
            assertEquals(HttpStatusCode.NotFound, client.form("/links", "request" to "300").status)
            assertEquals(HttpStatusCode.NotFound, client.form("/links/205", "workItems" to "1").status)
            assertEquals(HttpStatusCode.NotFound, client.form("/links/205/delete", "confirm" to "on").status)
        }
        assertEquals(listOf(12L, 13L), links.all().last().workItems)
    }

    /** links R5: the work items of a link are replaced by those of the form, or emptied; an unknown request is 404. */
    @Test
    fun changesALink() = pages { client ->
        links.change { listOf(RequestLink(101, listOf(12)), RequestLink(205, listOf(13))) }
        val answer = client.form("/links/205", "workItems" to "14, 13;;14")
        assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("Link of request #205 changed.", client.notice())
        assertEquals(listOf(RequestLink(101, listOf(12)), RequestLink(205, listOf(14, 13))), links.all())
        client.form("/links/101", "workItems" to " ")
        assertEquals(RequestLink(101), links.all().first())
        for (missing in listOf("/links/999", "/links/x")) assertEquals(HttpStatusCode.NotFound, client.form(missing, "workItems" to "1").status, missing)
        assertEquals(HttpStatusCode.Forbidden, client.form("/links/205", "workItems" to "1", origin = "https://elsewhere.example.org").status)
        assertEquals(listOf(14L, 13L), links.all().last().workItems)
    }

    /** links R6: a link is deleted with the box ticked and only then; an unknown request is 404; the other links stay. */
    @Test
    fun deletesALink() = pages { client ->
        links.change { listOf(RequestLink(101, listOf(12)), RequestLink(205, listOf(13))) }
        client.form("/links/205/delete")
        assertEquals("Tick the box to delete the link of request #205.", client.notice())
        assertEquals(2, links.all().size)
        assertEquals(HttpStatusCode.Forbidden, client.form("/links/205/delete", "confirm" to "on", origin = "https://elsewhere.example.org").status)
        assertEquals(HttpStatusCode.NotFound, client.form("/links/999/delete", "confirm" to "on").status)
        val answer = client.form("/links/205/delete", "confirm" to "on")
        assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("Link of request #205 deleted.", client.notice())
        assertEquals(listOf(RequestLink(101, listOf(12))), links.all())
        assertEquals(HttpStatusCode.NotFound, client.form("/links/205/delete", "confirm" to "on").status)
    }

    /** links R7, R8, R10: without the key the page says so and offers no sync; with it the sync reads each request, keeps an error on its link, discovers, and the page shows what was read; what a form changed during the sync is kept. */
    @Test
    fun synchronisesTheRequests() {
        pages { client ->
            val html = client.get("/links").bodyAsText()
            assertTrue("<p>No key for the request tracker: run `hermes token set --request-tracker` or set HERMES_REQUEST_TRACKER_KEY.</p>" in html, html)
            assertFalse("/links/sync" in html)
            assertEquals(HttpStatusCode.NotFound, client.form("/links/sync").status)
        }
        val tracker = StubRequests(
            mutableMapOf(
                101L to Request(101, "Export", "In progress", "Batch A", "2.1", customFields = mapOf("customer" to "Team A")),
                102L to Request(102, "Export as CSV", "New", "Batch A"),
            ),
            mapOf(101L to listOf(102L)),
        )
        val err = mutableListOf<String>()
        pages(requests = tracker, err = err::add) { client ->
            links.change { listOf(RequestLink(101, listOf(12)), RequestLink(205)) }
            val before = client.get("/links").bodyAsText()
            assertTrue("<form action=\"/links/sync\" method=\"post\">" in before && "<button type=\"submit\">Synchronise the requests</button>" in before, before)
            assertFalse("No key for the request tracker" in before)
            assertEquals(HttpStatusCode.Forbidden, client.form("/links/sync", origin = "https://elsewhere.example.org").status)
            assertEquals(listOf(RequestLink(101, listOf(12)), RequestLink(205)), links.all())

            val answer = client.form("/links/sync")
            assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
            val html = client.get("/links").bodyAsText()
            assertTrue("<p role=\"status\">Synchronised: 2 requests read, 1 failed, 1 sub-request discovered.</p>" in html, html)
            assertEquals(listOf("sync: #205: request #205 was not found (HTTP 404)"), err)
            val table = rows(html)
            assertEquals(listOf("Request", "Status", "Batch", "Version", "Followed fields", "Synchronised", "Work items", "Edit"), table[0])
            assertEquals(listOf("#101 Export", "In progress", "Batch A", "2.1", "Customer: Team A"), table[1].take(5))
            assertTrue(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}").matches(table[1][5]), table[1][5])
            assertEquals(listOf("#102 Export as CSV · sub-request of #101", "New", "Batch A", "", "Customer:"), table[2].take(5))
            assertEquals("#12 Export <the> list", table[2][6])
            assertEquals(listOf("#205 · Error: request #205 was not found (HTTP 404)", "", "", "", "", "", "no work item"), table[3].take(7))

            // A followed field that changed says what it was; a form sent during the sync keeps its work items and its deletion.
            tracker.requests[101] = tracker.requests.getValue(101).copy(customFields = mapOf("Customer" to "Team B"))
            tracker.requests[205] = Request(205, "Back", "New", "Batch C")
            tracker.onRead = {
                tracker.onRead = {}
                links.change { all -> all.filterNot { it.request == 205L }.map { if (it.request == 101L) it.copy(workItems = listOf(13)) else it } }
            }
            client.form("/links/sync")
            val after = rows(client.get("/links").bodyAsText())
            assertEquals(listOf("#101 Export", "In progress", "Batch A", "2.1", "Customer: Team B (was Team A)"), after[1].take(5))
            assertEquals("#13 Old import (closed)", after[1][6])
            assertEquals(listOf(101L, 102L), links.all().map { it.request })
        }
    }

    /** links R14: the sync gives the solvable state and the version labels, marks the work items of a request related, keeps what the tracker answers in the cache, and keeps the error of a work item on its links. */
    @Test
    fun writesAtSync() {
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, store.workItems(API, PROJECT)) }
        val delivery = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)
        val profile = example.copy(workQueues = example.workQueues!!.copy(solvableState = "state::solvable"))
        val tracker = StubRequests(
            mutableMapOf(101L to Request(101, "Export", "Resolved", "Batch A", "2.1"), 102L to Request(102, "Import", "New", "Batch A", "2.2")),
            emptyMap(),
        )
        val err = mutableListOf<String>()
        pages(profile, tracker, err::add, delivery) { client ->
            links.change { listOf(RequestLink(101, listOf(12, 13)), RequestLink(102, listOf(13, 99)), RequestLink(103)) }
            tracker.requests[103] = Request(103, "Alone", "Resolved", "Batch A", "9.9")
            client.form("/links/sync")
            val html = client.get("/links").bodyAsText()
            assertTrue(
                "<p role=\"status\">Synchronised: 3 requests read, 0 failed, 0 sub-requests discovered. Work items: 2 changed, 1 failed; related marks added: 1.</p>" in html,
                html,
            )
            assertEquals(listOf("state::solvable", "version:2.1"), fake.workItem(PROJECT, 12).labels)
            assertEquals(listOf("version:2.1", "version:2.2"), fake.workItem(PROJECT, 13).labels)
            assertEquals(listOf(12L, 13L).map { fake.workItem(PROJECT, it).labels }, store.workItems(API, PROJECT).sortedBy { it.number }.map { it.labels })
            assertEquals(listOf(13L to LinkType.RELATES_TO), fake.links(PROJECT, 12).map { it.number to it.type })
            val missing = "work item #99: work item #99 was not found (HTTP 404)"
            assertEquals("sync: $missing", err[0])
            assertTrue(err.size == 2 && err[1].startsWith("sync: related #13 and #99: "), "$err")
            assertEquals(listOf("#101 Export", "#102 Import · Error: $missing", "#103 Alone"), rows(html).drop(1).map { it[0] })
            assertEquals(listOf(null, missing, null), links.all().map { it.error })

            // A second sync has nothing to change, and tries the failed ones again.
            client.form("/links/sync")
            assertEquals("Synchronised: 3 requests read, 0 failed, 0 sub-requests discovered. Work items: 0 changed, 1 failed; related marks added: 0.", client.notice())
            assertEquals(listOf("state::solvable", "version:2.1"), fake.workItem(PROJECT, 12).labels)
            assertEquals(1, fake.links(PROJECT, 12).size)
        }
    }

    /** links R9: recording a link with work items, or giving work items to a link that had none, links the leaves of its request; a failure is written and is not an error of the form. */
    @Test
    fun discoversAfterAForm() {
        val tracker = StubRequests(
            (listOf(101L, 102L, 103L, 300L, 301L)).associateWith { Request(it) }.toMutableMap(),
            mapOf(101L to listOf(102L, 103L), 300L to listOf(301L)),
        )
        val err = mutableListOf<String>()
        pages(requests = tracker, err = err::add) { client ->
            client.form("/links", "request" to "101", "workItems" to "12, 13")
            assertEquals("Link of request #101 recorded. Sub-requests linked: #102, #103.", client.notice())
            assertEquals(
                listOf(RequestLink(101, listOf(12, 13)), RequestLink(102, listOf(12, 13), parent = 101), RequestLink(103, listOf(12, 13), parent = 101)),
                links.all(),
            )
            // Without work item nothing is discovered; the first ones start the discovery, the next ones do not.
            client.form("/links", "request" to "300")
            assertEquals("Link of request #300 recorded.", client.notice())
            client.form("/links/300", "workItems" to "13")
            assertEquals("Link of request #300 changed. Sub-requests linked: #301.", client.notice())
            assertEquals(RequestLink(301, listOf(13), parent = 300), links.all().last())
            links.change { all -> all.filterNot { it.request == 301L } }
            client.form("/links/300", "workItems" to "12")
            assertEquals("Link of request #300 changed.", client.notice())
            assertEquals(emptyList(), err)
            // A request that cannot be read: the link is recorded all the same.
            assertEquals(HttpStatusCode.SeeOther, client.form("/links", "request" to "999", "workItems" to "12").status)
            assertEquals("Link of request #999 recorded.", client.notice())
            assertEquals(listOf("sync: sub-requests of #999: request #999 was not found (HTTP 404)"), err)
        }
    }
}

/** A request tracker with sub-requests, answered from [requests] and [leaves]; [onRead] runs before each read of a request. */
internal class StubRequests(val requests: MutableMap<Long, Request>, private val leaves: Map<Long, List<Long>>) : RequestTracker {
    var onRead: suspend () -> Unit = {}
    override val capabilities = setOf(RequestCapability.SUB_REQUESTS)

    override suspend fun request(id: Long): Request {
        onRead()
        return requests[id] ?: throw TrackerException(TrackerError.RequestNotFound(id))
    }

    override suspend fun leafSubRequests(id: Long): List<Long> =
        if (id in requests) leaves[id].orEmpty() else throw TrackerException(TrackerError.RequestNotFound(id))
}
