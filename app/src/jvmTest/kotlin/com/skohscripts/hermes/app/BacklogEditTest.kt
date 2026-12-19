package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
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

class BacklogEditTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val dependencies = example.dependencies!!
    private val store = LocalStore.open(createTempDirectory("edit-test").resolve("hermes.db"))
    private val errors = mutableListOf<String>()
    private val milestones = listOf(Milestone(1, "0.1", true), Milestone(2, "0.2", true), Milestone(3, "old", false))
    private val members = listOf(Member(1, "ana", "Ana Example"), Member(2, "ben", "Ben Example"))
    private val state = dependencies.workflowStates[0]
    private val otherState = dependencies.workflowStates[1]
    private val items = listOf(
        item(1, state, "theme:core", "bug", milestone = "0.1", assignees = listOf("ana")),
        item(2, open = false),
        item(3, "theme:reports", "theme:reports:kpi"),
    )
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items, milestones, members) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

    init {
        store.replaceProjectCache(API, PROJECT, items, milestones)
    }

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg labels: String, open: Boolean = true, milestone: String? = null, assignees: List<String> = emptyList()) =
        WorkItem(number, "Title $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number", labels = labels.toList(), milestone = milestone, assignees = assignees)

    private fun cached(number: Long) = store.workItems(API, PROJECT).single { it.number == number }

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val notice = Notice()
            backlogPage(profile, store, notice)
            backlogEdit(profile, tracker, store, notice, errors::add)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun options(html: String, name: String) =
        Regex("<option value=\"([^\"]*)\">([^<]*)</option>").findAll(html.substringAfter("<select name=\"$name\">", "").substringBefore("</select>")).map { it.groupValues[1] to it.groupValues[2] }.toList()

    /** backlog R8: an open row links to its edit page, which shows the form with the lists of the profile, of the cache and of the tracker; a closed or unknown item has none. */
    @Test
    fun showsTheEditForm() {
        pages { client ->
            val inventory = client.get("/work-items?label=bug").bodyAsText()
            assertTrue("<a href=\"/work-items/1/edit?label=bug\">Edit #1</a>" in inventory, inventory)
            val all = client.get("/work-items").bodyAsText()
            assertTrue("<a href=\"/work-items/3/edit\">Edit #3</a>" in all, all)
            assertFalse("/work-items/2/edit" in all)
            assertEquals("Edit", rows(all).first().last())

            val answer = client.get("/work-items/1/edit?state=open&label=bug")
            assertEquals(HttpStatusCode.OK, answer.status)
            val html = answer.bodyAsText()
            for (part in listOf(
                "<html lang=\"en\">", "<title>Edit #1 · HERMES</title>", "<h1>#1 Title 1</h1>",
                "<form action=\"/work-items/1?state=open&amp;label=bug\" method=\"post\">",
                "<input type=\"text\" name=\"addLabels\">", "<input type=\"text\" name=\"removeLabels\">", "<input type=\"text\" name=\"newThemes\">",
                "<input type=\"hidden\" name=\"manageThemes\" value=\"1\">", "<legend>Themes</legend>",
                "<input type=\"checkbox\" name=\"themes\" value=\"core\" checked=\"checked\"> core",
                "<input type=\"checkbox\" name=\"themes\" value=\"reports\"> reports", "<input type=\"checkbox\" name=\"themes\" value=\"reports:kpi\"> reports:kpi",
                "<a href=\"/work-items?state=open&amp;label=bug\">Back to the work items</a>", "<button type=\"submit\">Save</button>",
            )) assertTrue(part in html, "$part\n$html")
            assertEquals(listOf("" to "unchanged") + dependencies.workflowStates.map { it to it }, options(html, "state"))
            assertEquals(listOf("" to "unchanged") + dependencies.priorityScale.map { it to it }, options(html, "priority"))
            assertEquals(listOf("" to "unchanged", "0.1" to "0.1", "0.2" to "0.2"), options(html, "milestone"))
            assertEquals(listOf("" to "unchanged", "1" to "Ana Example (ana)", "2" to "Ben Example (ben)"), options(html, "assignee"))
            for (name in listOf("Workflow state", "Priority", "Milestone", "Assignee", "Labels to add, separated by commas", "Labels to remove, separated by commas", "New themes, separated by commas")) {
                assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(html), name)
            }
            for (missing in listOf("/work-items/2/edit", "/work-items/99/edit", "/work-items/x/edit")) assertEquals(HttpStatusCode.NotFound, client.get(missing).status, missing)
            assertEquals(0, fake.writeAttempts)

            // The members cannot be read: the form stays, without that list.
            fake.fault = Fault.Status(500)
            val without = client.get("/work-items/1/edit")
            assertEquals(HttpStatusCode.OK, without.status)
            val text = without.bodyAsText()
            assertTrue(Regex("<p>The members could not be read: [^<]*500[^<]*\\.</p>").containsMatchIn(text), text)
            assertEquals(emptyList(), options(text, "assignee"))
            assertEquals(3, options(text, "milestone").size)
            fake.fault = null
        }
        // What the profile cannot tell is not asked.
        pages(example.copy(dependencies = dependencies.copy(themes = null))) { client ->
            val html = client.get("/work-items/1/edit").bodyAsText()
            assertFalse("<fieldset" in html || "manageThemes" in html)
            assertTrue(options(html, "state").size > 1)
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            val html = client.get("/work-items/1/edit").bodyAsText()
            assertEquals(emptyList(), options(html, "state") + options(html, "priority"))
            assertFalse("<fieldset" in html)
            assertEquals(3, options(html, "assignee").size)
        }
    }

    /** backlog R10: the planned change goes to the tracker in one write, its answer replaces the cached item, and the inventory says so once, with its filters. */
    @Test
    fun appliesAnEdit() = pages { client ->
        val answer = client.form(
            "/work-items/1?state=open&label=docs",
            "state" to otherState, "priority" to dependencies.priorityScale[0], "milestone" to "0.2", "assignee" to "2",
            "addLabels" to "docs, ux ,", "removeLabels" to "bug, absent",
            "manageThemes" to "1", "themes" to "core", "newThemes" to "ops:alerts",
        )
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=open&label=docs", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(listOf("PUT"), fake.writes.map { it.method })
        assertEquals(1, fake.writeAttempts)
        val changed = cached(1)
        assertEquals(listOf("theme:core", "docs", "ux", "theme:ops", "theme:ops:alerts", otherState, dependencies.priorityScale[0]), changed.labels)
        assertEquals("0.2", changed.milestone)
        assertEquals(listOf("ben"), changed.assignees)
        assertEquals("Title 1", changed.title)
        assertEquals(items[2], cached(3))
        assertEquals(emptyList(), errors)
        val page = client.get("/work-items?state=open&label=docs").bodyAsText()
        assertTrue("<p role=\"status\">#1 changed.</p>" in page, page)
        assertTrue("theme:ops:alerts" in page)
        assertFalse("#1 changed." in client.get("/work-items").bodyAsText())
        // A filter the address does not know is not carried back.
        assertEquals("/work-items", client.form("/work-items/3?back=https://elsewhere.example.org/&type=dev", "addLabels" to "docs").headers[HttpHeaders.Location])
    }

    /** backlog R10: an empty change sends nothing and says so; a closed or unknown item is 404, and a form from another origin 403. */
    @Test
    fun sendsNothingWhenNothingChanges() = pages { client ->
        val answer = client.form("/work-items/1", "state" to "", "milestone" to "", "assignee" to "", "addLabels" to " , ", "removeLabels" to "")
        assertEquals(HttpStatusCode.SeeOther to "/work-items", answer.status to answer.headers[HttpHeaders.Location])
        assertTrue("<p role=\"status\">#1: nothing to change.</p>" in client.get("/work-items").bodyAsText())
        // What the item already has, what the profile does not know, a milestone that is not cached, an assignee that is no number.
        client.form("/work-items/1", "state" to state, "priority" to "urgent", "milestone" to "0.1", "addLabels" to "bug", "removeLabels" to "absent", "assignee" to "ben")
        client.form("/work-items/1", "milestone" to "2.0", "manageThemes" to "1", "themes" to "core")
        assertEquals(HttpStatusCode.NotFound, client.form("/work-items/2", "addLabels" to "docs").status)
        assertEquals(HttpStatusCode.NotFound, client.form("/work-items/99", "addLabels" to "docs").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/work-items/1", "addLabels" to "docs", origin = "https://elsewhere.example.org").status)
        assertEquals(0, fake.writeAttempts)
        assertEquals(items[0], cached(1))
        assertEquals(emptyList(), errors)
    }

    /** backlog R10: a write that fails leaves the cache as it was and says why, on the page and on the standard error. */
    @Test
    fun saysWhenTheWriteFails() = pages { client ->
        fake.fault = Fault.Status(500)
        val answer = client.form("/work-items/1?state=open", "addLabels" to "docs")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=open", answer.status to answer.headers[HttpHeaders.Location])
        fake.fault = null
        val notice = Regex("<p role=\"status\">(The change of #1 failed: [^<]*500[^<]*\\.)</p>").find(client.get("/work-items").bodyAsText())?.groupValues?.get(1)
        assertEquals(listOf("edit: $notice"), errors)
        assertFalse(TEST_TOKEN in errors.single())
        assertEquals(items[0], cached(1))
    }

    /** backlog R11: the table is a form with a box on each row, and under it the change to apply: milestone, labels and a theme. */
    @Test
    fun showsTheBulkForm() {
        pages { client ->
            val html = client.get("/work-items?label=bug").bodyAsText()
            assertTrue("<form action=\"/work-items/bulk?label=bug\" method=\"post\">" in html, html)
            assertTrue("<input type=\"checkbox\" name=\"item\" value=\"1\" aria-label=\"Select #1\">" in html, html)
            assertTrue("<input type=\"checkbox\" id=\"select-all\" hidden=\"hidden\" aria-label=\"Select every work item\">" in html, html)
            assertTrue("<legend>Change the selected work items</legend>" in html, html)
            assertTrue("<p id=\"selected-count\" data-text=\"{0} selected\"></p>" in html, html)
            assertEquals(listOf("" to "unchanged", "-" to "remove the milestone", "0.1" to "0.1", "0.2" to "0.2"), options(html.substringAfter("<fieldset>"), "milestone"))
            val themes = listOf("" to "none", "core" to "core", "reports" to "reports", "reports:kpi" to "reports:kpi")
            assertEquals(themes, options(html, "addTheme"))
            assertEquals(themes, options(html, "removeTheme"))
            val fields = html.substringAfter("<fieldset>").substringBefore("</fieldset>")
            for (part in listOf("<input type=\"text\" name=\"addLabels\">", "<input type=\"text\" name=\"removeLabels\">", "<button type=\"submit\">Apply to the selected work items</button>")) {
                assertTrue(part in fields, part)
            }
            for (name in listOf("Milestone", "Theme to add", "Theme to remove", "Labels to add, separated by commas")) assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(fields), name)
            assertTrue("getElementById('select-all')" in html.substringAfter("<script>"))
            // A closed item can be selected too.
            assertTrue("name=\"item\" value=\"2\"" in client.get("/work-items").bodyAsText())
        }
        pages(example.copy(dependencies = dependencies.copy(themes = null))) { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(emptyList(), options(html, "addTheme") + options(html, "removeTheme"))
            assertTrue("name=\"addLabels\"" in html)
        }
    }

    /** backlog R12: each selected item gets the change in one write when it changes anything, a failure does not stop the others, and the notice counts them. */
    @Test
    fun changesTheSelectedItems() = pages { client ->
        // Cached, and gone from the tracker since.
        store.saveWorkItem(API, PROJECT, item(4, "bug"))
        val answer = client.form(
            "/work-items/bulk?state=open",
            "item" to "3", "item" to "1", "item" to "4", "item" to "2", "item" to "3", "item" to "77", "item" to "x",
            "milestone" to "0.1", "addLabels" to "docs", "removeLabels" to "bug", "addTheme" to "reports:kpi", "removeTheme" to "core",
        )
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=open", answer.status to answer.headers[HttpHeaders.Location])
        // In the order of the numbers; the closed item too.
        assertEquals(listOf(1L, 2L, 3L), fake.writes.map { it.path.substringAfterLast('/').toLong() })
        assertEquals(4, fake.writeAttempts)
        assertEquals(listOf(state, "docs", "theme:reports:kpi", "theme:reports"), cached(1).labels)
        assertEquals("0.1", cached(1).milestone)
        assertEquals(listOf("ana"), cached(1).assignees)
        assertEquals(listOf("docs", "theme:reports:kpi", "theme:reports") to "0.1", cached(2).labels to cached(2).milestone)
        assertEquals(listOf("theme:reports", "theme:reports:kpi", "docs") to "0.1", cached(3).labels to cached(3).milestone)
        assertEquals(listOf("bug"), cached(4).labels)
        val notice = Regex("<p role=\"status\">([^<]*)</p>").find(client.get("/work-items").bodyAsText())!!.groupValues[1]
        assertTrue(Regex("Changed: 3\\. Already as asked: 0\\. Failed: #4 \\(.*404.*\\)\\.").matches(notice), notice)
        assertTrue(errors.single().startsWith("edit: #4: "), errors.single())

        // The same again: the three are as asked, the fourth still fails.
        client.form("/work-items/bulk", "item" to "1", "item" to "2", "item" to "3", "milestone" to "0.1", "addLabels" to "docs", "removeTheme" to "core")
        assertTrue("<p role=\"status\">Changed: 0. Already as asked: 3.</p>" in client.get("/work-items").bodyAsText())
        assertEquals(4, fake.writeAttempts)

        // The milestone removed, of the items that have one; the theme removed alone, its sub-theme kept.
        client.form("/work-items/bulk", "item" to "1", "item" to "3", "milestone" to "-", "removeTheme" to "reports")
        assertEquals(listOf(null, null), listOf(cached(1).milestone, cached(3).milestone))
        assertEquals(listOf(state, "docs", "theme:reports:kpi"), cached(1).labels)
        assertEquals("0.1", cached(2).milestone)
        assertTrue("Changed: 2. Already as asked: 0." in client.get("/work-items").bodyAsText())

        // Nothing selected, nothing asked, an unknown milestone alone: nothing is sent.
        val writes = fake.writeAttempts
        for (fields in listOf(listOf("addLabels" to "ux"), listOf("item" to "1", "milestone" to "", "addLabels" to " "), listOf("item" to "99", "addLabels" to "ux"))) {
            assertEquals(HttpStatusCode.SeeOther, client.form("/work-items/bulk", *fields.toTypedArray()).status)
            assertTrue("<p role=\"status\">Nothing to change: select work items and say what to change.</p>" in client.get("/work-items").bodyAsText(), "$fields")
        }
        client.form("/work-items/bulk", "item" to "1", "milestone" to "2.0")
        assertTrue("Changed: 0. Already as asked: 1." in client.get("/work-items").bodyAsText())
        assertEquals(HttpStatusCode.Forbidden, client.form("/work-items/bulk", "item" to "1", "addLabels" to "ux", origin = "https://elsewhere.example.org").status)
        assertEquals(writes, fake.writeAttempts)
    }
}
