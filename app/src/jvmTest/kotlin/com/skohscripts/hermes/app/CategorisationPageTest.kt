package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.CategorisationSettings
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class CategorisationPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("categorisation-test").resolve("hermes.db"))
    private val items = listOf(
        item(12, "Export <all>", "2026-03-16T09:00:00Z", "priority::1", "theme:billing", "state::ready", author = "ana"),
        item(13, "Import", "2026-03-10T09:00:00Z", "state::qa"),
        item(14, "Done right", "2026-03-01T09:00:00Z", "priority::2", "theme:search", "state::doing"),
        item(15, "Closed", "2026-03-17T09:00:00Z", "theme:billing:invoices", "state::qa", open = false),
        item(16, "Bare", null),
    )
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)
    private val err = mutableListOf<String>()

    init {
        store.replaceProjectCache(API, PROJECT, items, emptyList())
    }

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, title: String, created: String?, vararg labels: String, author: String? = null, open: Boolean = true) = WorkItem(
        number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number",
        labels = labels.toList(), author = author, createdAt = created, projectId = 1,
    )

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application { categorisationPage(profile, tracker, store, Notice(), err::add, writing(profile, store)) { "2026-03-18" } }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/categorisation").bodyAsText())?.groupValues?.get(1)

    private fun listed(html: String) = rows(html).filter { it[0].startsWith("#") }

    /** categorisation R10: the page counts the open work items of the cache, links each count and each choice while keeping the others, lists the rows with their values, what is missing or to specify and the lists of the form, and names the criteria without label and the state labels the workflow does not name; without criteria it says so. */
    @Test
    fun listsWhatToCategorise() {
        pages { client ->
            val answer = client.get("/categorisation")
            assertEquals(HttpStatusCode.OK, answer.status)
            val html = answer.bodyAsText()
            for (part in listOf(
                "<html lang=\"en\">", "<title>Categorise · HERMES</title>", "<h1>Categorise</h1>",
                "<li><a href=\"/to-do\">To do</a></li>", "<li><a href=\"/categorisation\" aria-current=\"page\">Categorise</a></li>", "<li><a href=\"/milestones\">Releases</a></li>",
                "<p class=\"muted\">$PROJECT on gitlab.example.org</p>", "<p>1 of 4 open work items complete (25 %).</p>",
                "<p>All: 3 to complete · <a href=\"/categorisation?missing=0\">Priority: 2 to complete</a> · <a href=\"/categorisation?missing=1\">Theme: 3 to complete</a> · " +
                    "<a href=\"/categorisation?missing=2\">State: 1 to complete</a></p>",
                "<p>Created in the last: <a href=\"/categorisation?days=7\">7 days</a> <a href=\"/categorisation?days=14\">14 days</a> <a href=\"/categorisation?days=30\">30 days</a> all · " +
                    "<a href=\"/categorisation?complete=1\">Show the complete ones</a> · <a href=\"/categorisation?sort=least\">Least filled first</a></p>",
                "<caption>Work items to categorise of $PROJECT</caption>",
                "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a> Export &lt;all&gt;",
                "<select name=\"label\" form=\"fix-12\" aria-label=\"Theme of #12\">", "<option value=\"\">add none</option>", "<option value=\"\">no change</option>",
                "<option>theme:billing:invoices</option>", "<form action=\"/categorisation/12\" method=\"post\" id=\"fix-12\">",
                "<input type=\"hidden\" name=\"back\" value=\"\">", "<button type=\"submit\" aria-label=\"Save the labels of #12\">Save</button>",
                "<p>State labels that the workflow of the profile does not name: state::qa (2)</p>",
            )) assertTrue(part in html, "$part\n$html")
            assertEquals(listOf("Work item", "Author", "Created", "Priority", "Theme", "State", "Score", "Fix"), rows(html)[0])
            val table = listed(html)
            assertEquals(listOf("#12 Export <all>", "#13 Import", "#16 Bare"), table.map { it[0] })
            assertEquals(listOf("ana", "unknown", "unknown"), table.map { it[1] })
            assertEquals(listOf("2026-03-16", "2026-03-10", ""), table.map { it[2] })
            assertEquals(listOf("2/3", "1/3", "0/3"), table.map { it[6] })
            // #12: its priority and the other one offered; a theme to specify; its state.
            assertEquals("priority::1 no change priority::2", table[0][3])
            assertEquals("theme:billing (to specify) add none theme:billing:invoices theme:search", table[0][4])
            assertTrue(table[1][3].startsWith("missing no change priority::1") && table[1][5].startsWith("state::qa no change state::doing"), "${table[1]}")
            assertFalse("No label yet under" in html)

            // Every choice at once: the window, one criterion, the complete ones, the least filled first.
            val chosen = client.get("/categorisation?days=14&missing=1&complete=1&sort=least").bodyAsText()
            for (part in listOf(
                "<p>0 of 2 open work items complete (0 %).</p>",
                "<a href=\"/categorisation?days=14&amp;complete=1&amp;sort=least\">All: 2 to complete</a>", " · Theme: 2 to complete · ",
                "<a href=\"/categorisation?days=7&amp;missing=1&amp;complete=1&amp;sort=least\">7 days</a> 14 days <a",
                "<a href=\"/categorisation?days=14&amp;missing=1&amp;sort=least\">Hide the complete ones</a>",
                "<a href=\"/categorisation?days=14&amp;missing=1&amp;complete=1\">Most recent first</a>",
                "<input type=\"hidden\" name=\"back\" value=\"days=14&amp;missing=1&amp;complete=1&amp;sort=least\">",
            )) assertTrue(part in chosen, "$part\n$chosen")
            assertEquals(listOf("#13 Import", "#12 Export <all>"), listed(chosen).map { it[0] })
            assertEquals(listOf("#12 Export <all>", "#13 Import", "#14 Done right", "#16 Bare"), listed(client.get("/categorisation?complete=yes").bodyAsText()).map { it[0] })
            // A window out of bounds is brought back, and a week holds one item.
            assertTrue("30 days</a> all · " in client.get("/categorisation?days=-5").bodyAsText())
            assertEquals(listOf("#12 Export <all>"), listed(client.get("/categorisation?days=7").bodyAsText()).map { it[0] })
            val none = client.get("/categorisation?missing=2&days=14").bodyAsText()
            assertTrue("<p>Nothing to categorise.</p>" in none && "<table" !in none, none)
        }
        // A criterion that no label fills yet is named.
        pages(example.copy(categorisation = CategorisationSettings(listOf("Team=team:", "Priority=priority::")))) { client ->
            val html = client.get("/categorisation").bodyAsText()
            assertTrue("<p>No label yet under: team:</p>" in html && "aria-label=\"Team of #12\"" !in html, html)
        }
        pages(example.copy(categorisation = null)) { client ->
            val html = client.get("/categorisation").bodyAsText()
            assertTrue("<p>The profile has no categorisation criteria.</p>" in html && "<table" !in html && "to complete" !in html, html)
            assertEquals(HttpStatusCode.NotFound, client.form("/categorisation/12", "label" to "priority::2").status)
        }
    }

    /** categorisation R11: a fix replaces the value of an exclusive criterion and adds one to another, writes nothing when nothing changes, ignores a label that is no value of a criterion, says a failure, and comes back to the choices it was sent from. */
    @Test
    fun fixesARow() = pages { client ->
        val answer = client.form("/categorisation/12", "label" to "priority::2", "label" to "theme:billing:invoices", "label" to "", "back" to "missing=1&days=14")
        assertEquals(HttpStatusCode.SeeOther to "/categorisation?days=14&missing=1", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("Work item #12 categorised.", client.notice())
        assertEquals(setOf("priority::2", "theme:billing", "theme:billing:invoices", "state::ready"), fake.workItem(PROJECT, 12).labels.toSet())
        assertEquals(fake.workItem(PROJECT, 12).labels, store.workItems(API, PROJECT).first { it.number == 12L }.labels)

        // Nothing to change, and a label that is no value of a criterion: no write.
        val writes = fake.writeAttempts
        client.form("/categorisation/12", "label" to "priority::2")
        assertEquals("Nothing to change on work item #12.", client.notice())
        client.form("/categorisation/12", "label" to "urgent", "label" to "scope::must-have")
        assertEquals("Nothing to change on work item #12.", client.notice())
        assertEquals(writes, fake.writeAttempts)
        assertFalse("urgent" in fake.workItem(PROJECT, 12).labels)

        assertEquals("/categorisation", client.form("/categorisation/12", "back" to "https://elsewhere.example.org/?days=7").headers[HttpHeaders.Location])
        for (missing in listOf("/categorisation/15", "/categorisation/99", "/categorisation/x")) {
            assertEquals(HttpStatusCode.NotFound, client.form(missing, "label" to "priority::1").status, missing)
        }
        assertEquals(HttpStatusCode.Forbidden, client.form("/categorisation/13", "label" to "priority::1", origin = "https://elsewhere.example.org").status)

        fake.fault = Fault.Status(500)
        client.form("/categorisation/13", "label" to "priority::1")
        val failed = client.notice()!!
        assertTrue(failed.startsWith("Work item #13 not changed: ") && "500" in failed, failed)
        assertEquals(listOf("categorise: $failed"), err)
        assertEquals(listOf("state::qa"), store.workItems(API, PROJECT).first { it.number == 13L }.labels)
    }
}
