package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class MilestonesPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("milestones-test").resolve("hermes.db"))
    private val errors = mutableListOf<String>()
    private val milestones = listOf(
        Milestone(1, "0.3", true, null, null, ""),
        Milestone(2, "0.2", true, "2026-04-01", "2026-06-30", "Second <b>release</b>", "https://gitlab.example.org/$PROJECT/-/milestones/2"),
        Milestone(3, "0.1", false, "2026-01-01", "2026-03-31", "First"),
        Milestone(4, "0.1.1", true, null, "2026-04-15", ""),
    )
    private val items = listOf(WorkItem(1, "Title 1", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/1", milestone = "0.2", milestoneDueDate = "2026-06-30"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items, milestones) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

    init {
        store.replaceProjectCache(API, PROJECT, items, milestones)
    }

    @AfterTest
    fun close() = store.close()

    private fun cached() = store.milestones(API, PROJECT).sortedBy { it.id }

    private fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val notice = Notice()
            refreshRoute(profile, tracker, store, notice, errors::add)
            milestonesPage(profile, tracker, store, notice, errors::add)
            backlogPage(profile, store, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/milestones").bodyAsText())?.groupValues?.get(1)

    /** backlog R15: the page lists the cached milestones, open first then by due date, each with its edit form, and the creation form; an empty cache says so. */
    @Test
    fun listsTheMilestones() = pages { client ->
        val answer = client.get("/milestones")
        assertEquals(HttpStatusCode.OK, answer.status)
        val html = answer.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>Milestones · HERMES</title>", "<h1>Milestones</h1>",
            "<a href=\"/work-items\">Work items</a> · <a href=\"/to-do\">To do</a> · <a href=\"/categorisation\">Categorise</a> · <a href=\"/milestones\" aria-current=\"page\">Milestones</a>",
            "<p>$PROJECT on gitlab.example.org</p>", "<form action=\"/refresh?back=%2Fmilestones\" method=\"post\">",
            "<caption>Milestones of $PROJECT</caption>", "<a href=\"https://gitlab.example.org/$PROJECT/-/milestones/2\">0.2</a>", "<td>0.3</td>",
            "<td>Second &lt;b&gt;release&lt;/b&gt;</td>", "<summary>Edit 0.2</summary>", "<h2>New milestone</h2>",
            // The form of an open milestone, with what it holds.
            "<form action=\"/milestones/2\" method=\"post\">", "<input type=\"text\" name=\"title\" value=\"0.2\">",
            "<input type=\"date\" name=\"startDate\" value=\"2026-04-01\">", "<input type=\"date\" name=\"dueDate\" value=\"2026-06-30\">",
            "<textarea rows=\"3\" name=\"description\">Second &lt;b&gt;release&lt;/b&gt;</textarea>",
            // The creation form.
            "<form action=\"/milestones\" method=\"post\">", "<input type=\"text\" name=\"title\" required=\"required\">",
            "<input type=\"date\" name=\"startDate\">", "<button type=\"submit\">Create the milestone</button>",
        )) assertTrue(part in html, "$part\n$html")
        assertEquals(
            listOf(
                listOf("Title", "State", "Start date", "Due date", "Description", "Edit"),
                listOf("0.1.1", "open", "", "2026-04-15", ""), listOf("0.2", "open", "2026-04-01", "2026-06-30", "Second <b>release</b>"),
                listOf("0.3", "open", "", "", ""), listOf("0.1", "closed", "2026-01-01", "2026-03-31", "First"),
            ),
            rows(html).mapIndexed { index, row -> if (index == 0) row else row.take(5) },
        )
        fun states(id: Int) = Regex("<option value=\"([^\"]*)\">([^<]*)</option>").findAll(html.substringAfter("<form action=\"/milestones/$id\"").substringBefore("</form>")).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(listOf("" to "unchanged", "close" to "close"), states(2))
        assertEquals(listOf("" to "unchanged", "reopen" to "reopen"), states(3))
        assertFalse("name=\"state\"" in html.substringAfter("<h2>New milestone</h2>"))
        assertTrue("<a href=\"/milestones\">Milestones</a>" in client.get("/work-items").bodyAsText())
        assertEquals(0, fake.writeAttempts)

        store.replaceProjectCache(API, PROJECT, items, emptyList())
        val empty = client.get("/milestones").bodyAsText()
        assertTrue("<p>No milestone in the cache.</p>" in empty && "<table" !in empty && "<h2>New milestone</h2>" in empty, empty)
        // The refresh of this page returns to it and fills the cache.
        assertEquals("/milestones", client.form("/refresh?back=%2Fmilestones").headers[HttpHeaders.Location])
        assertEquals(4, cached().size)
    }

    /** backlog R16: a creation sends the trimmed title and dates, refreshes the cache and says so; a blank title, a bad date and another origin send nothing; a failure is said. */
    @Test
    fun createsAMilestone() = pages { client ->
        val answer = client.form("/milestones", "title" to "  0.4 ", "startDate" to "", "dueDate" to " 2026-12-31 ", "description" to "Fourth\nrelease")
        assertEquals(HttpStatusCode.SeeOther to "/milestones", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("""{"title":"0.4","due_date":"2026-12-31","description":"Fourth\nrelease"}""", fake.writes.single().body.toString())
        assertEquals(Milestone(5, "0.4", true, null, "2026-12-31", "Fourth\nrelease"), cached().last())
        assertEquals("Milestone 0.4 created.", client.notice())
        assertEquals(null, client.notice())

        client.form("/milestones", "title" to "   ", "dueDate" to "2026-12-31")
        assertEquals("A milestone needs a title.", client.notice())
        for (bad in listOf("31/12/2026", "2026-1-1", "soon")) {
            client.form("/milestones", "title" to "0.5", "startDate" to bad)
            assertEquals("A date is written YYYY-MM-DD.", client.notice(), bad)
        }
        assertEquals(HttpStatusCode.Forbidden, client.form("/milestones", "title" to "0.5", origin = "https://elsewhere.example.org").status)
        assertEquals(1, fake.writeAttempts)

        fake.fault = Fault.Status(500)
        client.form("/milestones", "title" to "0.5")
        fake.fault = null
        val failed = client.notice()!!
        assertTrue(Regex("The milestone could not be saved: .*500.*\\.").matches(failed), failed)
        assertEquals(listOf("milestones: $failed"), errors)
        assertEquals(5, cached().size)
    }

    /** backlog R17: a change sends the title when given, the dates and the description always, and the state asked; the cached items follow; an unknown milestone is 404. */
    @Test
    fun changesAMilestone() = pages { client ->
        val answer = client.form("/milestones/2", "title" to " 0.2.1 ", "startDate" to "", "dueDate" to "2026-07-15", "description" to "", "state" to "close")
        assertEquals(HttpStatusCode.SeeOther to "/milestones", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(
            """PUT /api/v4/projects/example-group%2Fexample-project/milestones/2 {"title":"0.2.1","start_date":"","due_date":"2026-07-15","description":"","state_event":"close"}""",
            fake.writes.single().let { "${it.method} ${it.path} ${it.body}" },
        )
        assertEquals(milestones[1].copy(title = "0.2.1", open = false, startDate = null, dueDate = "2026-07-15", description = ""), cached()[1])
        assertEquals("0.2.1" to "2026-07-15", store.workItems(API, PROJECT).single().let { it.milestone to it.milestoneDueDate })
        assertEquals("Milestone 0.2.1 changed.", client.notice())

        // A blank title keeps the old one; the state is left alone or reopened.
        client.form("/milestones/2", "title" to " ", "startDate" to "2026-05-01", "dueDate" to "2026-07-15", "description" to "Back", "state" to "reopen")
        assertEquals("""{"start_date":"2026-05-01","due_date":"2026-07-15","description":"Back","state_event":"activate"}""", fake.writes.last().body.toString())
        assertEquals("Milestone 0.2.1 changed.", client.notice())
        client.form("/milestones/2", "title" to "0.2.1", "dueDate" to "2026-07-15", "state" to "other")
        assertEquals("""{"title":"0.2.1","start_date":"","due_date":"2026-07-15","description":""}""", fake.writes.last().body.toString())
        assertTrue(cached()[1].open)

        val writes = fake.writeAttempts
        for (missing in listOf("/milestones/99", "/milestones/x")) assertEquals(HttpStatusCode.NotFound, client.form(missing, "title" to "x").status, missing)
        client.form("/milestones/2", "dueDate" to "tomorrow")
        assertEquals("A date is written YYYY-MM-DD.", client.notice())
        assertEquals(HttpStatusCode.Forbidden, client.form("/milestones/2", "title" to "x", origin = "https://elsewhere.example.org").status)
        assertEquals(writes, fake.writeAttempts)

        fake.fault = Fault.Status(500)
        client.form("/milestones/2", "title" to "x")
        fake.fault = null
        assertTrue(Regex("The milestone could not be saved: .*500.*\\.").matches(client.notice()!!))
        assertEquals("0.2.1", cached()[1].title)
        assertEquals(1, errors.size)
    }
}
