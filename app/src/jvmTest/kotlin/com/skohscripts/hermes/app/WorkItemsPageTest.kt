package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

const val TEST_TOKEN = "glpat-RECOGNISABLE-test-token"
private const val API = "https://gitlab.example.org/api/v4"

/** The synthetic tracker in memory behind Ktor's MockEngine, as a client for [GitLabTracker]. */
fun mockClient(fake: FakeGitLab) = HttpClient(
    MockEngine { request ->
        val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
        val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"])
        val headers = HeadersBuilder().apply {
            answer.headers.forEach { (name, value) -> append(name, value) }
            append("Content-Type", "application/json")
        }.build()
        respond(answer.body, HttpStatusCode.fromValue(answer.status), headers)
    },
)

class WorkItemsPageTest {
    private val fake = DemoData.fake(TEST_TOKEN)
    private val errors = mutableListOf<String>()
    private val profile = Profile("example", DeliveryTrackerSettings("gitlab", API, DemoData.PROJECT))

    private fun page(path: String = "/work-items", post: Boolean = false, check: suspend (HttpResponse) -> Unit) = testApplication {
        application { workItemsPage(profile, GitLabTracker(API, DemoData.PROJECT, TEST_TOKEN, mockClient(fake)), errors::add) }
        val client = createClient { followRedirects = false }
        check(if (post) client.post(path) else client.get(path))
    }

    /** skeleton R11, R20: the demo items in a table, in the order of R1, with links, states and the count; nothing written. */
    @Test
    fun listsWorkItems() = page { response ->
        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>Work items · HERMES</title>", "name=\"viewport\"", "<h1>Work items</h1>",
            "<p>example-group/example-project on gitlab.example.org</p>", "<p>12 work items</p>",
            "<caption>Work items of example-group/example-project</caption>", "<th scope=\"col\">#</th>",
            "<th scope=\"col\">Title</th>", "<th scope=\"col\">State</th>",
            "<a href=\"https://gitlab.example.org/example-group/example-project/-/issues/1\">#1</a>",
        )) assertTrue(part in html, part)
        val rows = Regex("<a href=\"[^\"]+\">#(\\d+)</a>\\s*</td>\\s*<td>([^<]*)</td>\\s*<td>(\\w+)</td>").findAll(html).toList()
        assertEquals(DemoData.workItems.map { Triple("${it.number}", it.title, if (it.state == WorkItemState.OPEN) "open" else "closed") }, rows.map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) })
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), errors)
    }

    /** skeleton R11: markup in a title is shown as text, never interpreted; one item says "1 work item". */
    @Test
    fun escapesTitles() {
        fake.addProject(DemoData.PROJECT, listOf(WorkItem(1, "<script>alert(1)</script> & <b>bold</b>", WorkItemState.OPEN, "javascript:alert(1)")))
        page { response ->
            val html = response.bodyAsText()
            assertTrue("&lt;script&gt;alert(1)&lt;/script&gt; &amp; &lt;b&gt;bold&lt;/b&gt;" in html, html)
            assertFalse("<script>" in html)
            assertFalse("javascript:" in html)
            assertTrue("<p>1 work item</p>" in html)
        }
    }

    /** skeleton R11: `/` redirects (303) to /work-items; any other path or method is 404. */
    @Test
    fun rootRedirectsAndOthersAreNotFound() {
        page("/") { response ->
            assertEquals(HttpStatusCode.SeeOther, response.status)
            assertEquals("/work-items", response.headers["Location"])
        }
        for (path in listOf("/other", "/work-items/1", "/work-items.json")) page(path) { assertEquals(HttpStatusCode.NotFound, it.status, path) }
        page(post = true) { assertEquals(HttpStatusCode.NotFound, it.status) }
        assertEquals(0, fake.writeAttempts)
    }

    /** skeleton R12: a project without work items shows the empty state, without count or table. */
    @Test
    fun showsEmptyState() {
        fake.addProject(DemoData.PROJECT, emptyList())
        page { response ->
            assertEquals(HttpStatusCode.OK, response.status)
            val html = response.bodyAsText()
            assertTrue("<h1>Work items</h1>" in html && "<p>example-group/example-project on gitlab.example.org</p>" in html)
            assertTrue("<p>No work items in example-group/example-project.</p>" in html, html)
            assertFalse("<table" in html || "work item</p>" in html || "work items</p>" in html)
        }
    }

    /** skeleton R13: a failed read answers 502 with the message of R5, and the same line goes to the standard error. */
    @Test
    fun showsErrorState() {
        fake.fault = Fault.Status(500)
        page { response ->
            assertEquals(HttpStatusCode.BadGateway, response.status)
            val html = response.bodyAsText()
            assertTrue("<h1>Work items</h1>" in html && "<p>example-group/example-project on gitlab.example.org</p>" in html)
            assertTrue("<p>The delivery tracker could not be read: the tracker answered HTTP 500.</p>" in html, html)
            assertFalse("<table" in html)
        }
        assertEquals(listOf("work items: The delivery tracker could not be read: the tracker answered HTTP 500."), errors)
    }

    /** skeleton R5, R13: neither the page nor the standard error ever shows the token, whatever the failure. */
    @Test
    fun pageNeverShowsTheToken() {
        for (fault in listOf(null, Fault.Status(401), Fault.Status(403), Fault.Status(404), Fault.Redirect("https://gitlab.example.org/x"), Fault.Body("[{]"))) {
            fake.fault = fault
            page { assertFalse(TEST_TOKEN in it.bodyAsText()) }
        }
        assertTrue(errors.size == 5 && errors.none { TEST_TOKEN in it }, errors.toString())
    }
}
