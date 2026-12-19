package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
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

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application { linksPage(profile, store, Notice()) }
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
                rows(html).mapIndexed { index, row -> if (index == 0) row else row.take(2) },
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
}
