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
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.product.productOf
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.redmine.RedmineTracker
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
import kotlinx.html.div
import kotlinx.html.p
import kotlinx.html.stream.createHTML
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
        application { linksPage(profile, store, Notice(), LinkSync(profile, store, writing(profile, store), requests, err, tracker)) }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/links").bodyAsText())?.groupValues?.get(1)

    /** links R3: as long as stakeholders of the profile come from the example, the page names them, with the way to their field for who may change it; a shared view says nothing of it. */
    @Test
    fun saysThatTheStakeholdersComeFromTheExample() {
        fun find(html: String) = Regex("<p>[^<]*the example profile.*?</p>").find(html)?.value
        fun said(profile: Profile): String? {
            var html = ""
            pages(profile) { html = it.get("/links").bodyAsText() }
            return find(html)
        }
        fun said(profile: Profile, viewer: Viewer) = find(createHTML(prettyPrint = false).div { exampleStakeholders(profile, viewer) })
        val first = example.copy(example = example)
        val link = " <a href=\"/settings#v:priorities.stakeholders\">Settings</a>"
        val three = "<p>Amy Lind, Bo Chen, Cy Moreau come from the example profile: replace them with those who rate your requests."
        assertEquals("$three$link</p>", said(first))
        val one = first.copy(priorities = first.priorities!!.copy(stakeholders = listOf("amy=Ana Roe", "bo=Bo Chen")))
        assertEquals("<p>Bo Chen comes from the example profile: replace them with those who rate your requests.$link</p>", said(one))
        assertEquals(null, said(first.copy(priorities = first.priorities!!.copy(stakeholders = listOf("ana=Ana Roe")))))
        assertEquals(null, said(example))
        val rights = setOf(Permission.LINKS_READ, Permission.OWN_SETTINGS)
        assertEquals("$three</p>", said(first, Viewer("Reader", rights, open = false)))
        assertEquals(null, said(first, Viewer(null, rights, open = false, shared = true)))
    }

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure() = Regex("$FAILED_NOTICE([^<]*)</p>").find(get("/links").bodyAsText())?.groupValues?.get(1)

    /** links R3: the page lists the links by request number with their cached work items and the menu of the forms of each, the creation form in a folded panel above the tables, open when no link is recorded; without a request tracker it says so. */
    @Test
    fun listsTheLinks() {
        pages { client ->
            val empty = client.get("/links").bodyAsText()
            assertTrue("<p class=\"empty\" id=\"links\">No link recorded.</p>" in empty && "<table" !in empty && "class=\"figures\"" !in empty, empty)
            // The form that records the first link is there all the same, open: the page has nothing else to show.
            assertTrue("<form action=\"/links\" method=\"post\">" in empty, empty)
            assertTrue(Regex("<p class=\"empty\" id=\"links\">No link recorded.</p>\\s*<details class=\"fold\" id=\"new-link\" open=\"open\">\\s*<summary>New link ").containsMatchIn(empty), empty)
            links.change { listOf(RequestLink(205, listOf(13, 12, 99)), RequestLink(101)) }
            val answer = client.get("/links")
            assertEquals(HttpStatusCode.OK, answer.status)
            val html = answer.bodyAsText()
            for (part in listOf(
                "<html lang=\"en\">", "<title>Links · HERMES</title>", "<h1>Links</h1>",
                "<li><a href=\"/milestones\">Deliver</a></li>", "<li><a href=\"/links\" aria-current=\"page\">Links</a></li>",
                "<p class=\"muted\">$PROJECT on gitlab.example.org</p>", "<caption>No batch: 2 links</caption>",
                "<a href=\"https://requests.example.org/issues/205\">#205</a>",
                "<div><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a></span> Export &lt;the&gt; list</div>",
                "<div><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/13\">#13</a></span> Old import <span class=\"chip chip-done\">closed</span></div>",
                "<div><span class=\"mono\">#99</span></div>", "<span class=\"muted\">no work item</span>",
                "<details class=\"fold\" id=\"new-link\"><summary>New link <span class=\"muted\">a request and the work items that answer it</span></summary>",
                "<form action=\"/links\" method=\"post\">", "<input type=\"number\" name=\"request\" min=\"1\" required=\"required\">",
                "<input type=\"text\" name=\"workItems\">", "<button type=\"submit\" class=\"button-primary\">Record the link</button>",
                "<p class=\"note\">The work items are those of $PROJECT.</p>",
                // The forms of a row open from a menu named for who does not see the row.
                "<details class=\"menu menu-end\" name=\"menu\"><summary aria-label=\"Edit the link of request #205\">Edit</summary>", "<form action=\"/links/205\" method=\"post\">",
                "<input type=\"text\" name=\"workItems\" value=\"13, 12, 99\">", "<form action=\"/links/205/delete\" method=\"post\">",
                "<input type=\"checkbox\" name=\"confirm\" required=\"required\"> Delete the link of request #205; neither tracker is touched",
            )) assertTrue(part in html, "$part\n$html")
            assertEquals(
                listOf(listOf("Request", "Work items", "Edit"), listOf("#101", "no work item"), listOf("#205", "#13 Old import closed #12 Export <the> list #99")),
                rows(html).mapIndexed { index, row -> if (index == 0) listOf(row[0], row[5], row.last()) else listOf(row[0], row[5]) },
            )
            // The panel of a new link stands above the tables, after the figures and before the filters, folded: its main button is a press away on the first screen.
            assertTrue(html.indexOf("class=\"figures\"") < html.indexOf("<summary>New link ") && html.indexOf("<summary>New link ") < html.indexOf("class=\"filters\""), html)
            assertTrue(html.indexOf("<summary>New link ") < html.indexOf("<table") && "<details class=\"fold\" id=\"new-link\">" in html, html)
            for (name in listOf("Request number", "Work item numbers, separated by commas")) assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(html), name)
        }
        // Without an address for requests, the number is not a link.
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            assertTrue("<td><span class=\"mono\">#205</span></td>" in client.get("/links").bodyAsText())
        }
        pages(example.copy(requestTracker = null)) { client ->
            val html = client.get("/links").bodyAsText()
            assertTrue("<p>The profile names no request tracker: links need one." in html, html)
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
            assertEquals("Request #205 already has a link: change it in the list.", client.failure())
            for (bad in listOf("", "x", "0", "-4", "1.5")) {
                client.form("/links", "request" to bad, "workItems" to "12")
                assertEquals("A link needs the number of a request.", client.failure(), bad)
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

    /** collaborative-priorities R6: each table has a column per stakeholder and the final priority with what it comes from, lists the comments under the request, and orders the links by final priority. */
    @Test
    fun showsThePrioritiesOfTheStakeholders() = pages { client ->
        links.change {
            listOf(
                RequestLink(101, reviews = mapOf("amy" to Review(1, "Needs <it> first"), "bo" to Review(3), "cy" to Review(4, "After the audit"), "dee" to Review(0, "Gone"))),
                RequestLink(102, reviews = mapOf("bo" to Review(comment = "No opinion"))),
                RequestLink(103, reviews = mapOf("amy" to Review(2), "bo" to Review(1)), arbitration = 0),
                RequestLink(104, reviews = mapOf("bo" to Review(2), "cy" to Review(1))),
                RequestLink(105, arbitration = 2),
            )
        }
        val html = client.get("/links").bodyAsText()
        val table = rows(html)
        assertEquals(listOf("Work items", "Amy Lind", "Bo Chen", "Cy Moreau", "Priority", "Edit"), table[0].drop(5))
        // The owner first, then by ID; the rating of somebody the profile does not declare is neither shown nor counted.
        assertEquals(
            listOf(
                listOf("#103", "2", "1", "·", "0 arbitrated, mean 1.67"),
                listOf("#104", "·", "2", "1", "1.5 mean"),
                listOf("#105", "·", "·", "·", "2 arbitrated"),
                listOf("#101 Amy Lind: Needs <it> first Cy Moreau: After the audit", "1", "3", "4", "2.25 mean"),
                listOf("#102 Bo Chen: No opinion", "·", "·", "·", "–"),
            ),
            table.drop(1).map { listOf(it[0]) + it.subList(6, 10) },
        )
        // The final priority is a chip, in the monospace as the ratings; a comment is a line under the request.
        assertTrue("<td><span class=\"chip mono\">1.5</span><br><span class=\"sub\">mean</span></td>" in html && "<td><span class=\"mono\">·</span></td>" in html, html)
        assertTrue("<br><span class=\"sub\">Amy Lind: Needs &lt;it&gt; first</span><br><span class=\"sub\">Cy Moreau: After the audit</span></td>" in html, html)
        // Without stakeholders in the profile, the four defaults.
        pages(example.copy(priorities = null)) { defaults ->
            assertEquals(listOf("Lead", "Reviewer 1", "Reviewer 2", "Reviewer 3", "Priority"), rows(defaults.get("/links").bodyAsText())[0].subList(6, 11))
        }
    }

    /** collaborative-priorities R7, R8: the forms record the owner's priority and comment and the arbitration, a blank clears, an absent field leaves, and a priority that is no whole number of 0 or more changes nothing. */
    @Test
    fun recordsTheOwnersRating() = pages { client ->
        client.form("/links", "request" to "101", "workItems" to "12", "priority" to "2", "comment" to " Before the audit ")
        assertEquals(listOf(RequestLink(101, listOf(12), reviews = mapOf("amy" to Review(2, "Before the audit")))), links.all())
        client.form("/links", "request" to "102", "priority" to "", "comment" to "")
        assertEquals(RequestLink(102), links.all().last())
        for (bad in listOf("-1", "1.5", "high")) {
            client.form("/links", "request" to "103", "priority" to bad)
            assertEquals("A priority is a whole number, 0 or more: nothing was changed.", client.failure(), bad)
        }
        assertEquals(listOf(101L, 102L), links.all().map { it.request })

        links.change { all -> all.map { if (it.request == 101L) it.copy(reviews = it.reviews + ("bo" to Review(5, "Later"))) else it } }
        val html = client.get("/links").bodyAsText()
        for (part in listOf(
            "<input type=\"number\" name=\"priority\" min=\"0\">", "<input type=\"text\" name=\"comment\" value=\"\">",
            "<input type=\"number\" name=\"priority\" min=\"0\" value=\"2\">", "<input type=\"text\" name=\"comment\" value=\"Before the audit\">",
            "<input type=\"number\" name=\"arbitration\" min=\"0\">",
        )) assertTrue(part in html, "$part\n$html")
        for (name in listOf("My priority (0 is the most urgent)", "My comment", "Arbitration (replaces the mean)")) assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(html), name)
        // The creation form has no arbitration: one field per link of the list.
        assertEquals(2, Regex("name=\"arbitration\"").findAll(html).count())

        client.form("/links/101", "workItems" to "12", "priority" to "0", "comment" to "Now", "arbitration" to "4")
        assertEquals("Link of request #101 changed.", client.notice())
        val rated = RequestLink(101, listOf(12), reviews = mapOf("amy" to Review(0, "Now"), "bo" to Review(5, "Later")), arbitration = 4)
        assertEquals(rated, links.all().first())
        // A form without the fields leaves them; a refused one changes nothing, work items included.
        client.form("/links/101", "workItems" to "12, 13")
        assertEquals(rated.copy(workItems = listOf(12, 13)), links.all().first())
        for ((field, bad) in listOf("priority" to "-2", "arbitration" to "soon")) {
            val answer = client.form("/links/101", "workItems" to "", field to bad, "back" to "batch=Batch+A")
            assertEquals(HttpStatusCode.SeeOther to "/links?batch=Batch+A", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("A priority is a whole number, 0 or more: nothing was changed.", client.failure())
        }
        assertEquals(rated.copy(workItems = listOf(12, 13)), links.all().first())
        // Blank fields clear the owner's rating and the arbitration, and nobody else's.
        client.form("/links/101", "workItems" to "12, 13", "priority" to "", "comment" to " ", "arbitration" to "")
        assertEquals(RequestLink(101, listOf(12, 13), reviews = mapOf("bo" to Review(5, "Later"))), links.all().first())
    }

    /** links R6: a link is deleted with the box ticked and only then; an unknown request is 404; the other links stay. */
    @Test
    fun deletesALink() = pages { client ->
        links.change { listOf(RequestLink(101, listOf(12)), RequestLink(205, listOf(13))) }
        client.form("/links/205/delete")
        assertEquals("Tick the box to delete the link of request #205.", client.failure())
        assertEquals(2, links.all().size)
        assertEquals(HttpStatusCode.Forbidden, client.form("/links/205/delete", "confirm" to "on", origin = "https://elsewhere.example.org").status)
        assertEquals(HttpStatusCode.NotFound, client.form("/links/999/delete", "confirm" to "on").status)
        val answer = client.form("/links/205/delete", "confirm" to "on")
        assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("Link of request #205 deleted.", client.notice())
        assertEquals(listOf(RequestLink(101, listOf(12))), links.all())
        assertEquals(HttpStatusCode.NotFound, client.form("/links/205/delete", "confirm" to "on").status)
    }

    /** settings R9: a key stored while HERMES runs offers the sync at once; one that waits for the next start is not asked for again. */
    @Test
    fun takesAKeyStoredWhileItRuns() = testApplication {
        val key = LiveSecret()
        application { linksPage(example, store, Notice(), LinkSync(example, store, writing(example, store), StubRequests(mutableMapOf(), emptyMap()), key = key)) }
        val client = createClient { followRedirects = false }
        suspend fun page() = client.get("/links").bodyAsText()
        page().let { html -> assertTrue("No key for the request tracker" in html && "/links/sync" !in html, html) }
        key.store(Given("key", null))
        page().let { html -> assertTrue("<p>The key of the request tracker is stored, and HERMES uses it once it restarts. <a href=\"/settings\">Settings</a></p>" in html && "No key" !in html && "/links/sync" !in html, html) }
        assertEquals(HttpStatusCode.NotFound, client.form("/links/sync").status)
        key.settle(requestKeyOf(productOf(example)), runs = true)
        page().let { html -> assertTrue("key" !in visible(html) && "<form action=\"/links/sync\" method=\"post\"" in html, html) }
        assertEquals(HttpStatusCode.SeeOther, client.form("/links/sync").status)
    }

    /** settings R17: a key that was given for another address is as no key; who may open "Settings" reads both addresses, the others and a shared view neither. */
    @Test
    fun saysThatTheKeyIsForAnotherAddress() = testApplication {
        val key = LiveSecret().apply {
            store(Given("key", "https://requests.example.com (redmine)"))
            settle(requestKeyOf(productOf(example)), runs = true)
        }
        val sync = LinkSync(example, store, writing(example, store), StubRequests(mutableMapOf(), emptyMap()), key = key)
        application { linksPage(example, store, Notice(), sync) }
        val html = client.get("/links").bodyAsText()
        assertTrue(
            "<p>Key of the request tracker: given for https://requests.example.com (redmine), while the profile says https://requests.example.org (redmine). HERMES sends it nowhere. Check the address, then give it again. " +
                "<a href=\"/settings#secrets\">Settings</a></p>" in html && "/links/sync" !in html, html,
        )
        assertEquals(HttpStatusCode.NotFound, client.form("/links/sync").status)
        for (viewer in listOf(Viewer("Reader", setOf(Permission.LINKS_READ), open = false), Viewer(null, setOf(Permission.LINKS_READ), open = false, shared = true))) {
            assertEquals("<p>The key of the request tracker was given for another address: HERMES reads none of its requests.</p>", createHTML(prettyPrint = false).p { keyless(sync, viewer) })
        }
    }

    /** links R7, R8, R10: without the key the page says so, sends to "Settings" whoever may open it, and offers no sync; with it the sync reads each request, keeps an error on its link, discovers, and the page shows what was read; what a form changed during the sync is kept. */
    @Test
    fun synchronisesTheRequests() {
        pages { client ->
            val html = client.get("/links").bodyAsText()
            assertTrue("<p>No key for the request tracker: HERMES reads none of its requests. <a href=\"/settings#secrets\">Settings</a></p>" in html, html)
            assertFalse("/links/sync" in html)
            assertEquals(HttpStatusCode.NotFound, client.form("/links/sync").status)
        }
        // Whoever may not open "Settings" is not sent there.
        val reader = Viewer("Reader", setOf(Permission.LINKS_READ), open = false)
        assertEquals("<p>No key for the request tracker: HERMES reads none of its requests.</p>", createHTML(prettyPrint = false).p { keyless(LinkSync(example, store, writing(example, store)), reader) })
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
            assertTrue("<form action=\"/links/sync\" method=\"post\" id=\"sync-requests\">" in before && "<button type=\"submit\">Synchronise the requests</button>" in before, before)
            assertFalse("No key for the request tracker" in before)
            assertEquals(HttpStatusCode.Forbidden, client.form("/links/sync", origin = "https://elsewhere.example.org").status)
            assertEquals(listOf(RequestLink(101, listOf(12)), RequestLink(205)), links.all())

            val answer = client.form("/links/sync")
            assertEquals(HttpStatusCode.SeeOther to "/links", answer.status to answer.headers[HttpHeaders.Location])
            val html = client.get("/links").bodyAsText()
            assertTrue("${FAILED_NOTICE}Synchronised: 2 requests read, 1 failed, 1 sub-request discovered.</p>" in html, html)
            assertEquals(listOf("sync: #205: request #205 was not found (HTTP 404)"), err)
            // One table per batch, which its caption names: the heading once, then the rows by request.
            val table = rows(html).let { all -> listOf(all[0]) + all.drop(1).map { listOf(request(it[0])) + it.drop(1) }.filter { it[0].startsWith("#") }.sortedBy { it[0] } }
            assertEquals(listOf("Request", "Status", "Version", "Followed fields", "Synchronised", "Work items"), table[0].take(6))
            assertEquals(listOf("#101 Export", "In progress", "2.1", "Customer: Team A"), table[1].take(4))
            assertTrue(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2} Synchronise").matches(table[1][4]), table[1][4])
            assertEquals(listOf("#102 Export as CSV sub-request of #101", "New", "", "Customer:"), table[2].take(4))
            assertEquals("#12 Export <the> list", table[2][5])
            // A link that could not be read has no status: the row says so, and why.
            assertEquals(listOf("#205", "not synchronised failed request #205 was not found (HTTP 404)", "", "", "Synchronise", "no work item"), table[3].take(6))
            assertTrue("<span class=\"chip chip-error\">failed</span><br><span class=\"sub\">request #205 was not found (HTTP 404)</span>" in html, html)
            assertTrue("<span aria-hidden=\"true\">↳\u00A0</span><span class=\"mono\"><a href=\"https://requests.example.org/issues/102\">#102</a></span> Export as CSV<br><span class=\"sub\">sub-request of #101</span>" in html, html)
            assertTrue("<span class=\"chip\">In progress</span>" in html && "<button type=\"submit\" class=\"button-text\" aria-label=\"Synchronise request #101\">Synchronise</button>" in html, html)

            // A followed field that changed says what it was; a form sent during the sync keeps its work items and its deletion.
            tracker.requests[101] = tracker.requests.getValue(101).copy(customFields = mapOf("Customer" to "Team B"))
            tracker.requests[205] = Request(205, "Back", "New", "Batch C")
            tracker.onRead = {
                tracker.onRead = {}
                links.change { all -> all.filterNot { it.request == 205L }.map { if (it.request == 101L) it.copy(workItems = listOf(13), reviews = mapOf("amy" to Review(4)), arbitration = 1) else it } }
            }
            client.form("/links/sync")
            val after = rows(client.get("/links").bodyAsText())
            // The rating and the arbitration that the form gave during the sync are kept too.
            assertEquals(mapOf("amy" to Review(4)) to 1, links.all().first { it.request == 101L }.let { it.reviews to it.arbitration })
            // Its work is now #13, closed, while the request is not resolved (links R16).
            assertEquals(
                listOf("#101 Export", "In progress reopened The work is closed, the request is not resolved.", "2.1", "Customer: Team B (was Team A)"),
                after[1].take(4),
            )
            assertEquals("#13 Old import closed", after[1][5])
            assertEquals(listOf(101L, 102L), links.all().map { it.request })
        }
    }

    /** links R10: the error of a link is shown without a cause that is not plain text, and whole otherwise. */
    @Test
    fun leavesOutACauseThatIsNotPlainText() = pages { client ->
        links.change {
            listOf(
                RequestLink(101, error = "cannot reach requests.example.org: Connection reset\rby the peer"),
                RequestLink(102, listOf(12), error = "work item #12: cannot reach gitlab.example.org: Connection reset\nby the peer"),
                RequestLink(103, error = "cannot reach requests.example.org: Connection refused"),
            )
        }
        val html = client.get("/links").bodyAsText()
        assertEquals(
            setOf("cannot reach requests.example.org", "work item #12: cannot reach gitlab.example.org", "cannot reach requests.example.org: Connection refused"),
            Regex("chip-error\">failed</span><br><span class=\"sub\">([^<]*)</span>").findAll(html).map { it.groupValues[1] }.toSet(),
        )
        assertFalse("by the peer" in html)
    }

    /** links R10, R14, R22: the sync gives the solvable state, the version labels and the steering block, marks the work items of a request related, keeps what the tracker answers in the cache, and keeps the error of a work item on its links. The page says the error of a write with the status of its link. */
    @Test
    fun writesAtSync() {
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, store.workItems(API, PROJECT)) }
        val delivery = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0, descriptionWrites = descriptionWrites(example, store))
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
                "${FAILED_NOTICE}Synchronised: 3 requests read, 0 failed, 0 sub-requests discovered. Work items: 2 changed, 1 failed; related marks added: 1.</p>" in html,
                html,
            )
            assertEquals(listOf("state::solvable", "version:2.1"), fake.workItem(PROJECT, 12).labels)
            assertEquals(listOf("version:2.1", "version:2.2"), fake.workItem(PROJECT, 13).labels)
            // The steering block goes with the labels, in the one change of each work item (links R22).
            val blocks = listOf(12L, 13L).map { fake.workItem(PROJECT, it).description }
            assertTrue("### Steering (synchronised - do not edit by hand)" in blocks[0] && "| Request | [#101](https://requests.example.org/issues/101) |" in blocks[0], blocks[0])
            assertTrue("> This work item covers **2 requests**: #101, #102." in blocks[1] && "#### Request #102" in blocks[1], blocks[1])
            assertEquals(listOf(12L, 13L).map { fake.workItem(PROJECT, it).labels }, store.workItems(API, PROJECT).sortedBy { it.number }.map { it.labels })
            assertEquals(listOf(13L to LinkType.RELATES_TO), fake.links(PROJECT, 12).map { it.number to it.type })
            val missing = "work item #99: work item #99 was not found (HTTP 404)"
            assertEquals("sync: $missing", err[0])
            assertTrue(err.size == 2 && err[1].startsWith("sync: related #13 and #99: "), "$err")
            assertEquals(listOf("#101 Export", "#102 Import", "#103 Alone"), rows(html).drop(1).map { it[0] })
            // The error of a write is said with the status of its link.
            assertEquals(listOf(false, true, false), rows(html).drop(1).map { it[1].endsWith(" failed $missing") })
            assertEquals(listOf(null, missing, null), links.all().map { it.error })

            // A second sync has nothing to change, and tries the failed ones again.
            client.form("/links/sync")
            assertEquals("Synchronised: 3 requests read, 0 failed, 0 sub-requests discovered. Work items: 0 changed, 1 failed; related marks added: 0.", client.failure())
            assertEquals(listOf("state::solvable", "version:2.1"), fake.workItem(PROJECT, 12).labels)
            assertEquals(1, fake.links(PROJECT, 12).size)
        }
    }

    /** settings R10: a profile without request tracker leads to the box that gives it, or to the trackers when it lists them. */
    @Test
    fun leadsToTheSettingItLacks() {
        val none = example.copy(requestTracker = null)
        for ((profile, link) in listOf(none to " <a href=\"/settings#has:requestTracker\">Settings</a>", none.copy(deliveryTracker = none.deliveryTracker.copy(name = "app")) to " <a href=\"/settings#trackers\">Settings</a>")) {
            pages(profile) { client ->
                val html = client.get("/links").bodyAsText()
                assertTrue("<p>The profile names no request tracker: links need one.$link</p>" in html, html)
            }
        }
    }

    /** links R11: a profile that names no workflow state cannot say that a work item has none: the sync gives no solvable state, and still gives the version label. */
    @Test
    fun givesNoSolvableStateWithoutWorkflowStates() {
        val items = store.workItems(API, PROJECT)
        val dependencies = example.dependencies!!
        for ((given, labels) in listOf(
            dependencies to listOf("state::solvable", "version:2.1"),
            dependencies.copy(workflowStates = emptyList()) to listOf("version:2.1"),
            null to listOf("version:2.1"),
        )) {
            store.replaceProjectCache(API, PROJECT, items, emptyList())
            val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items) }
            val profile = example.copy(dependencies = given, workQueues = example.workQueues!!.copy(solvableState = "state::solvable"), priorities = null)
            val tracker = StubRequests(mutableMapOf(101L to Request(101, "Export", "Resolved", "Batch A", "2.1")), emptyMap())
            pages(profile, tracker, tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)) { client ->
                links.change { listOf(RequestLink(101, listOf(12))) }
                client.form("/links/sync")
                assertEquals(labels, fake.workItem(PROJECT, 12).labels)
            }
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

    private val day = "2026-03-01T10:00:00Z"

    /** Five links: #101 to close with its sub-request #104, #102 reopened, #103 without work item, #105 without batch. */
    private suspend fun dashboard() = links.change {
        listOf(
            RequestLink(101, listOf(12), status = "Resolved", batch = "Batch B", version = "2.1", closedAt = day),
            RequestLink(102, listOf(13), status = "New", batch = "Batch A", version = "2.0"),
            RequestLink(103, status = "New", batch = "Batch A"),
            RequestLink(104, listOf(13), parent = 101, status = "Resolved", batch = "Batch B", version = "2.1", closedAt = day),
            RequestLink(105, listOf(12)),
        )
    }

    /** What the first cell of a row says without the mark of a sub-request, which ends with a no-break space that the helper follows with a space. */
    private fun request(cell: String) = cell.removePrefix("↳\u00A0 ")

    private fun listed(html: String) = rows(html).map { request(it[0]) }.filter { it.startsWith("#") }.map { it.substringBefore(" ") }

    /** The card of figures: each name, the address it leads to, its value and its note. */
    private fun figures(html: String) = Regex("<dt>(?:<a href=\"([^\"]*)\">)?([^<]+)(?:</a>)?</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span>(?:<span class=\"muted\">([^<]+)</span>)?</dd>")
        .findAll(html).map { listOf(it.groupValues[2], it.groupValues[3], it.groupValues[4], it.groupValues[1]) }.toList()

    /** links R3, R10, R16, R17, R19: the page counts every link in a card of figures, each count but the first two a link to its filter, says the drift of a row, and shows one table per batch, or per version, in the order of the dashboard. A table leaves out the column that its caption says, and a link never read says so. */
    @Test
    fun showsTheDashboard() = pages { client ->
        dashboard()
        val html = client.get("/links").bodyAsText()
        // None of the five was read yet: the links of the test are written as a sync would leave them, but for its time.
        assertEquals(
            listOf(
                listOf("links", "5", "", ""), listOf("to synchronise", "5", "", ""), listOf("resolved", "2", "40 %", "/links?resolved=1"),
                listOf("remaining", "3", "", "/links?remaining=1"), listOf("to close", "1", "", "/links?remaining=1&amp;resolved=1"),
                listOf("drifts", "2", "", "/links?drift=1"), listOf("without work item", "1", "", "/links?unlinked=1"),
            ),
            figures(html),
        )
        for (part in listOf(
            "<section class=\"card\" aria-label=\"Figures\">",
            "<p><a href=\"/links?version=2.0\">2.0: 0 of 1 remaining</a> · <a href=\"/links?version=2.1\">2.1: 1 of 2 remaining</a> · No version: 2 of 2 remaining</p>",
        )) assertTrue(part in html, "$part\n$html")
        assertEquals(listOf("No batch: 1 link", "Batch A: 2 links", "Batch B: 2 links"), Regex("<caption>([^<]*)</caption>").findAll(html).map { it.groupValues[1] }.toList())
        assertEquals(listOf("#105", "#102", "#103", "#101", "#104"), listed(html))
        // A table by batch has no column for the batch, which its caption says.
        assertEquals(listOf("Request", "Status", "Version", "Followed fields"), rows(html)[0].take(4))
        val statuses = rows(html).map { listOf(request(it[0])) + it.drop(1) }.filter { it[0].startsWith("#") }.associate { it[0].substringBefore(" ") to it[1] }
        assertEquals("Resolved to close The request is resolved, the work is open.", statuses["#101"])
        assertEquals("New reopened The work is closed, the request is not resolved.", statuses["#102"])
        assertEquals(listOf("New", "Resolved", "not synchronised"), listOf("#103", "#104", "#105").map { statuses[it] })
        // The state of a request is a chip, green once resolved; a drift is an outlined chip, with its sentence under it.
        assertTrue(
            "<td><span class=\"chip chip-done\">Resolved</span> <span class=\"chip chip-watch\">to close</span><br><span class=\"sub\">The request is resolved, the work is open.</span></td>" in html &&
                "<td><span class=\"chip\">New</span></td>" in html && "<td><span class=\"muted\">not synchronised</span></td>" in html,
            html,
        )
        assertFalse("links shown" in html || "No link matches" in html)

        val byVersion = client.get("/links?view=version").bodyAsText()
        assertEquals(listOf("2.0: 1 link", "2.1: 2 links", "No version: 2 links"), Regex("<caption>([^<]*)</caption>").findAll(byVersion).map { it.groupValues[1] }.toList())
        assertEquals(listOf("#102", "#101", "#104", "#105", "#103"), listed(byVersion))
        // There the column is the batch.
        assertEquals(listOf("Request", "Status", "Batch", "Followed fields"), rows(byVersion)[0].take(4))
        // The counts keep the view.
        assertTrue(listOf("drifts", "2", "", "/links?drift=1&amp;view=version") in figures(byVersion), byVersion)
        // One link, one drift: the singular. Once read, it is no longer to synchronise.
        links.change { all -> all.take(1).map { it.copy(syncedAt = day) } }
        assertEquals(listOf("link" to "1", "to synchronise" to "0", "drift" to "1"), figures(client.get("/links").bodyAsText()).filter { it[0] in listOf("link", "to synchronise", "drift") }.map { it[0] to it[1] })
    }

    /** links R26: the view by work item lists the work items of the listed links, each with every request that targets it, the chips "shared" and "all resolved", and the sentence that says what to check. */
    @Test
    fun showsTheWorkItemsOfTheLinks() = pages { client ->
        links.change {
            listOf(
                RequestLink(101, listOf(12), subject = "Export", status = "Resolved", batch = "Batch B", syncedAt = day, closedAt = day),
                RequestLink(102, listOf(13, 14), status = "New", batch = "Batch A", syncedAt = day),
                RequestLink(103, status = "New", batch = "Batch A"),
                RequestLink(104, listOf(13, 12), parent = 101, status = "Closed <late>", batch = "Batch B", syncedAt = day),
                RequestLink(105, listOf(14)),
            )
        }
        val html = client.get("/links?view=work-items").bodyAsText()
        assertEquals(listOf("Work items of the links: 3 work items"), Regex("<caption>([^<]*)</caption>").findAll(html).map { it.groupValues[1] }.toList())
        assertEquals(
            listOf(
                listOf("Work item", "Requests", "To check"),
                // The mark of a sub-request ends with a no-break space, and the helper puts a space where a tag ends.
                listOf("#12 Export <the> list", "#101 (Resolved) ↳\u00A0 #104 (Closed <late>) · sub-request of #101", "shared by 2 requests all resolved"),
                listOf("#13 Old import closed", "#102 (New) ↳\u00A0 #104 (Closed <late>) · sub-request of #101", "shared by 2 requests"),
                // The cache does not hold #14, and #105 was never read.
                listOf("#14", "#102 (New) #105 (not synchronised)", "shared by 2 requests"),
            ),
            rows(html),
        )
        for (part in listOf(
            "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a></span> Export &lt;the&gt; list",
            "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/13\">#13</a></span> Old import <span class=\"chip chip-done\">closed</span>",
            "<a href=\"https://requests.example.org/issues/104\">#104</a></span> (Closed &lt;late&gt;)",
            "<span class=\"chip chip-watch\">shared by 2 requests</span>", "<span class=\"chip chip-done\">all resolved</span>",
            "<p class=\"note\">A work item shared by several requests: check that it answers each of them. " +
                "When all the requests of a work item are resolved, check that no other request is still to link to it.</p>",
            "<button name=\"view\" type=\"submit\" value=\"work-items\" aria-pressed=\"true\">work item</button>",
            "<button name=\"view\" type=\"submit\" value=\"batch\" aria-pressed=\"false\">batch</button>",
            // "Filter" keeps the view.
            "<button name=\"view\" type=\"submit\" value=\"work-items\">Filter</button>",
        )) assertTrue(part in html, "$part\n$html")
        // The counts stay those of the links, and keep the view.
        assertTrue(listOf("links", "5", "", "") in figures(html) && listOf("drift", "1", "", "/links?drift=1&amp;view=work-items") in figures(html), html)
        // A row is a work item: no form of a link, and the requests of a row are one per line.
        assertFalse("/links/101/sync" in html || "action=\"/links/102\"" in html, html)
        assertTrue(Regex("<td>\\s*<div><span class=\"mono\"><a [^>]*>#101</a></span> \\(Resolved\\)</div>\\s*<div><span aria-hidden=\"true\">↳\u00A0</span><span class=\"mono\"><a ").containsMatchIn(html), html)

        // The filters choose the work items; a row keeps every request that targets its work item.
        val filtered = client.get("/links?view=work-items&batch=Batch+B").bodyAsText()
        assertEquals(listOf("#12 Export <the> list", "#13 Old import closed"), rows(filtered).drop(1).map { it[0] })
        assertTrue("#102 (New)" in rows(filtered)[2][1] && "<p>2 of 5 links shown. <a href=\"/links?view=work-items\">Show all links</a></p>" in filtered, filtered)
        assertTrue("Work items of the links: 2 work items" in filtered)
        val one = client.get("/links?view=work-items&status=Resolved").bodyAsText()
        assertTrue("<caption>Work items of the links: 1 work item</caption>" in one, one)
        // No listed link has a work item.
        val none = client.get("/links?view=work-items&unlinked=1").bodyAsText()
        assertTrue("<p class=\"empty\">No work item is linked.</p>" in none && "<caption>" !in none, none)
        // The other views are unchanged, and offer the third one.
        assertTrue("<button name=\"view\" type=\"submit\" value=\"work-items\" aria-pressed=\"false\">work item</button>" in client.get("/links").bodyAsText())
    }

    /** links R18: the filters of the address keep the links that pass them all, several values of one being alternatives; the form shows the choice on one line, a menu of boxes per filter, the page says how many are shown, and the forms of a row come back to the same view. */
    @Test
    fun filtersTheLinks() = pages { client ->
        dashboard()
        suspend fun at(query: String) = client.get("/links$query").bodyAsText()
        val html = at("?batch=Batch+A&batch=Batch+B&status=New")
        assertEquals(listOf("#102", "#103"), listed(html))
        for (part in listOf(
            "<form action=\"/links\" method=\"get\" class=\"filters\">",
            // A menu names the values it filters on; one without a choice says its name alone.
            "<details class=\"menu\" name=\"menu\"><summary>Batches <span class=\"muted\">Batch A, Batch B</span></summary>",
            "<details class=\"menu\" name=\"menu\"><summary>Statuses <span class=\"muted\">New</span></summary>", "<details class=\"menu\" name=\"menu\"><summary>Versions</summary>",
            "<label><input type=\"checkbox\" name=\"batch\" value=\"Batch A\" checked=\"checked\"> Batch A</label>",
            "<label><input type=\"checkbox\" name=\"batch\" value=\"Batch B\" checked=\"checked\"> Batch B</label>",
            "<label><input type=\"checkbox\" name=\"status\" value=\"New\" checked=\"checked\"> New</label>", "<label><input type=\"checkbox\" name=\"status\" value=\"Resolved\"> Resolved</label>",
            "<label><input type=\"checkbox\" name=\"version\" value=\"2.0\"> 2.0</label>",
            "<input type=\"checkbox\" name=\"drift\" value=\"1\">",
            "<span class=\"grouped\"><span class=\"muted\">Group by</span><span class=\"segmented\" role=\"group\" aria-label=\"Group by\">",
            "<button name=\"view\" type=\"submit\" value=\"batch\" aria-pressed=\"true\">batch</button>", "<button name=\"view\" type=\"submit\" value=\"batch\">Filter</button>",
            "<p>2 of 5 links shown. <a href=\"/links\">Show all links</a></p>",
            "<input type=\"hidden\" name=\"back\" value=\"batch=Batch+A&amp;batch=Batch+B&amp;status=New\">",
        )) assertTrue(part in html, "$part\n$html")
        // The counts are those of every link.
        assertTrue(listOf("links", "5", "", "") in figures(html) && listOf("remaining", "3", "", "/links?remaining=1") in figures(html), html)
        // The owner's own rating: a number, or none.
        links.change { all -> all.map { if (it.request in listOf(102L, 105L)) it.copy(reviews = mapOf("amy" to Review(if (it.request == 102L) 0 else 3), "bo" to Review(7))) else it } }
        assertEquals(listOf("#105"), listed(at("?mine=3")))
        assertEquals(listOf("#105", "#102"), listed(at("?mine=3&mine=0")))
        assertEquals(listOf("#103", "#101", "#104"), listed(at("?mine=none")))
        val mine = at("?mine=none&mine=0")
        for (part in listOf(
            "<details class=\"menu\" name=\"menu\"><summary>My priority <span class=\"muted\">0, not rated by me</span></summary>",
            "<label><input type=\"checkbox\" name=\"mine\" value=\"0\" checked=\"checked\"> 0</label>", "<label><input type=\"checkbox\" name=\"mine\" value=\"3\"> 3</label>",
            "<label><input type=\"checkbox\" name=\"mine\" value=\"none\" checked=\"checked\"> not rated by me</label>", "<input type=\"hidden\" name=\"back\" value=\"mine=none&amp;mine=0\">",
        )) assertTrue(part in mine, "$part\n$mine")
        assertEquals(listOf("#102", "#101"), listed(at("?drift=1")))
        assertEquals(listOf("#103"), listed(at("?unlinked=1")))
        assertEquals(listOf("#101"), listed(at("?resolved=1&remaining=1")))
        assertEquals(listOf("#105", "#103", "#101"), listed(at("?remaining=1")))
        assertEquals(listOf("#101", "#104"), listed(at("?version=2.1&version=9.9")))
        val flagged = at("?drift=1&view=version")
        for (part in listOf(
            "<input type=\"checkbox\" name=\"drift\" value=\"1\" checked=\"checked\">", "<button name=\"view\" type=\"submit\" value=\"version\" aria-pressed=\"true\">version</button>",
            "<button name=\"view\" type=\"submit\" value=\"version\">Filter</button>",
            "<p>2 of 5 links shown. <a href=\"/links?view=version\">Show all links</a></p>",
        )) assertTrue(part in flagged, "$part\n$flagged")
        val none = at("?status=Nope")
        assertTrue("<p class=\"empty\" id=\"links\">No link matches the filters.</p>" in none && "<table" !in none && "<p>0 of 5 links shown. " in none, none)
        // Empty values are no filter.
        val all = at("?batch=&status=&drift=")
        assertTrue(listed(all).size == 5 && "links shown" !in all, all)
        // A filter with no value to offer has no menu: no link of the page has a batch, a status or a version.
        links.change { listOf(RequestLink(301, listOf(12))) }
        val bare = at("")
        assertTrue("<summary>My priority</summary>" in bare && "<summary>Batches" !in bare && "<summary>Statuses" !in bare && "<summary>Versions" !in bare, bare)
        dashboard()

        // The forms of a row come back to the view they were sent from, and nowhere else.
        assertEquals("/links?status=New&view=version", client.form("/links/102", "workItems" to "12", "back" to "status=New&view=version").headers[HttpHeaders.Location])
        assertEquals("/links?drift=1", client.form("/links/105/delete", "confirm" to "on", "back" to "drift=1").headers[HttpHeaders.Location])
        assertEquals("/links", client.form("/links/102", "workItems" to "12", "back" to "https://elsewhere.example.org/?next=1").headers[HttpHeaders.Location])
    }

    /** links R20: the sync of one row reads its request and the sub-requests it discovers, leaves the other links, and writes its work items only, planned with every link that targets them. */
    @Test
    fun synchronisesOneRow() {
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, store.workItems(API, PROJECT)) }
        val delivery = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0, descriptionWrites = descriptionWrites(example, store))
        val profile = example.copy(workQueues = example.workQueues!!.copy(solvableState = "state::solvable"))
        val tracker = StubRequests(
            mutableMapOf(
                101L to Request(101, "Export", "Resolved", "Batch A", "2.1"), 102L to Request(102, "Import", "New", "Batch A", "2.2"),
                300L to Request(300, "Leaf", "Resolved", "Batch A", "2.1"),
            ),
            mapOf(101L to listOf(300L)),
        )
        pages(profile, tracker, tracker = delivery) { client ->
            links.change { listOf(RequestLink(101, listOf(12, 13)), RequestLink(102, listOf(13))) }
            val page = client.get("/links").bodyAsText()
            assertTrue("<form action=\"/links/101/sync\" method=\"post\">" in page && "<button type=\"submit\" class=\"button-text\" aria-label=\"Synchronise request #101\">Synchronise</button>" in page, page)

            val answer = client.form("/links/101/sync", "back" to "view=version")
            assertEquals(HttpStatusCode.SeeOther to "/links?view=version", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("Synchronised: 2 requests read, 0 failed, 1 sub-request discovered. Work items: 1 changed, 0 failed; related marks added: 1.", client.notice())
            assertEquals(listOf("Resolved", "", "Resolved"), links.all().map { it.status })
            assertEquals(listOf(true, false, true), links.all().map { it.syncedAt != null })
            assertEquals(Triple(300L, 101L, listOf(12L, 13L)), links.all().last().let { Triple(it.request, it.parent, it.workItems) })
            assertEquals(listOf("state::solvable", "version:2.1"), fake.workItem(PROJECT, 12).labels)
            // #13 is also the work of #102, which was never read: nothing is written on it yet.
            assertEquals(emptyList(), fake.workItem(PROJECT, 13).labels)

            client.form("/links/102/sync")
            assertEquals("Synchronised: 1 request read, 0 failed, 0 sub-requests discovered. Work items: 1 changed, 0 failed; related marks added: 0.", client.notice())
            assertEquals(listOf("version:2.1", "version:2.2"), fake.workItem(PROJECT, 13).labels)

            assertEquals(HttpStatusCode.NotFound, client.form("/links/999/sync").status)
            assertEquals(HttpStatusCode.Forbidden, client.form("/links/101/sync", origin = "https://elsewhere.example.org").status)
        }
        // Without the key: no button, and no route.
        pages(profile) { client ->
            assertFalse("/links/101/sync" in client.get("/links").bodyAsText())
            assertEquals(HttpStatusCode.NotFound, client.form("/links/101/sync").status)
        }
    }
}

/** A request tracker with sub-requests, answered from [requests] and [leaves]; [onRead] runs before each read of a request. */
internal class StubRequests(val requests: MutableMap<Long, Request>, private val leaves: Map<Long, List<Long>>) : RequestTracker {
    var onRead: suspend () -> Unit = {}

    /** Whether the profile asks for the steering section; [refused] is the request whose write fails. */
    var writable = false
    var refused: Long? = null
    val written = mutableListOf<Long>()
    override val capabilities get() = setOfNotNull(RequestCapability.SUB_REQUESTS, RequestCapability.DESCRIPTION_WRITES.takeIf { writable })

    override suspend fun updateDescription(id: Long, change: (String) -> String?): Boolean {
        if (id == refused) throw TrackerException(TrackerError.AccessDenied("request #$id"))
        checkWriteLock("PUT", "/issues/$id", RedmineTracker.REQUEST_TRACKER_WRITE, emptyList())
        val new = change(request(id).description) ?: return false
        requests[id] = requests.getValue(id).copy(description = new)
        written += id
        return true
    }

    override suspend fun request(id: Long): Request {
        onRead()
        return requests[id] ?: throw TrackerException(TrackerError.RequestNotFound(id))
    }

    override suspend fun leafSubRequests(id: Long): List<Long> =
        if (id in requests) leaves[id].orEmpty() else throw TrackerException(TrackerError.RequestNotFound(id))
}
