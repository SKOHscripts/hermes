package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.syncedBlockers
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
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
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
    private val format = dependencies.sectionFormat(GitLabTracker.WORK_ITEM_LINK, example.requestLink)
    private val steering = Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end)

    /** Item 5 declares the blockers 3 and 9, and has the links of 3 (blocker), 1 (related) and 2 (blocked by it). */
    private val items = listOf(
        item(1, state, "theme:core", "bug", milestone = "0.1", assignees = listOf("ana")),
        item(2, open = false),
        item(3, "theme:reports", "theme:reports:kpi"),
        item(5).copy(description = withBlockedBySection("Intro.\n\n${steering.start}\nkept\n${steering.end}", listOf(3, 9), emptyMap(), listOf(3), format, steering)),
    )
    private val fake = FakeGitLab(TEST_TOKEN).apply {
        addProject(PROJECT, items, milestones, members)
        addLink(PROJECT, 5, Link(1, 3, null, LinkType.IS_BLOCKED_BY))
        addLink(PROJECT, 5, Link(2, 1, null, LinkType.RELATES_TO))
        addLink(PROJECT, 5, Link(3, 2, null, LinkType.BLOCKS))
    }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)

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
            backlogEdit(listOf(Reached(profile, tracker, writing(profile, store))), store, notice, errors::add)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun options(html: String, name: String) =
        Regex("<option value=\"([^\"]*)\">([^<]*)</option>").findAll(html.substringAfter("<select name=\"$name\">", "").substringBefore("</select>")).map { it.groupValues[1] to it.groupValues[2] }.toList()

    /** backlog R8: a row links to its edit page, which shows the form with the lists of the profile, of the cache and of the tracker, for a closed item too; an unknown one has none. */
    @Test
    fun showsTheEditForm() {
        pages { client ->
            val inventory = client.get("/work-items?label=bug").bodyAsText()
            assertTrue("<a href=\"/work-items/1/edit?label=bug\" aria-label=\"Edit #1\">Edit</a>" in inventory, inventory)
            val all = client.get("/work-items").bodyAsText()
            assertTrue("<a href=\"/work-items/3/edit\" aria-label=\"Edit #3\">Edit</a>" in all, all)
            assertTrue("<a href=\"/work-items/2/edit?state=closed\" aria-label=\"Edit #2\">Edit</a>" in client.get("/work-items?state=closed").bodyAsText())
            // The table of the inventory, in the form of the bulk edit: the panel of the dependencies comes before it.
            assertEquals("Edit", rows(all.substringAfter("<form action=\"/work-items/bulk\"")).first().last())

            val answer = client.get("/work-items/1/edit?state=all&label=bug")
            assertEquals(HttpStatusCode.OK, answer.status)
            val html = answer.bodyAsText()
            for (part in listOf(
                "<html lang=\"en\">", "<title>Edit #1 · HERMES</title>", "<h1>#1 Title 1</h1>",
                "<a href=\"/work-items?state=all&amp;label=bug\" class=\"button button-secondary\">Back to the work items</a>",
                "<form action=\"/work-items/1?state=all&amp;label=bug\" method=\"post\">",
                "<input type=\"text\" name=\"addLabels\">", "<input type=\"text\" name=\"removeLabels\">", "<input type=\"text\" name=\"newThemes\">",
                "<input type=\"hidden\" name=\"manageThemes\" value=\"1\">", "<legend>Themes</legend>",
                "<div class=\"options\"><label><input type=\"checkbox\" name=\"themes\" value=\"core\" checked=\"checked\">core</label>",
                "<input type=\"checkbox\" name=\"themes\" value=\"reports\">reports</label>", "<input type=\"checkbox\" name=\"themes\" value=\"reports:kpi\">reports:kpi</label>",
                "<button type=\"submit\" class=\"button-primary\">Save</button>",
            )) assertTrue(part in html, "$part\n$html")
            // The first choice of a list sends nothing; what it says is by showsWhatTheItemHas.
            assertEquals(listOf("") + dependencies.workflowStates, options(html, "state").map { it.first })
            assertEquals(dependencies.workflowStates, options(html, "state").drop(1).map { it.second })
            assertEquals(listOf("") + dependencies.priorityScale, options(html, "priority").map { it.first })
            assertEquals(listOf("" to "unchanged: 0.1", "0.1" to "0.1", "0.2" to "0.2"), options(html, "milestone"))
            assertEquals(listOf("" to "unchanged: ana", "1" to "Ana Example (ana)", "2" to "Ben Example (ben)"), options(html, "assignee"))
            for (name in listOf("Workflow state", "Priority", "Release", "Assignee", "Labels to add, separated by commas", "Labels to remove, separated by commas", "New themes, separated by commas")) {
                assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(html), name)
            }
            assertEquals(HttpStatusCode.OK, client.get("/work-items/2/edit").status)
            for (missing in listOf("/work-items/99/edit", "/work-items/x/edit")) assertEquals(HttpStatusCode.NotFound, client.get(missing).status, missing)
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
            assertFalse("<legend>Themes</legend>" in html || "manageThemes" in html)
            assertTrue(options(html, "state").size > 1)
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            val html = client.get("/work-items/1/edit").bodyAsText()
            assertEquals(emptyList(), options(html, "state") + options(html, "priority"))
            assertFalse("<fieldset" in html)
            assertEquals(3, options(html, "assignee").size)
        }
    }

    /** backlog R8, R13: a profile whose lists are empty offers no state, no priority and no "Blocked by", and a form shown before that still asks for them writes nothing. */
    @Test
    fun offersOnlyWhatTheProfileNames() = pages(example.copy(dependencies = DependencySettings())) { client ->
        val html = client.get("/work-items/1/edit").bodyAsText()
        assertEquals(emptyList(), options(html, "state") + options(html, "priority"))
        assertFalse("<fieldset" in html || "manageBlockers" in html || message("edit.state") in html || message("edit.priority") in html, html)
        assertTrue("<span class=\"chip\">open</span>" in html, html)
        client.form("/work-items/1", "state" to "state::doing", "priority" to "priority::1", "manageBlockers" to "1", "addBlockers" to "2")
        assertEquals(0, fake.writeAttempts)
    }

    /** What a browser sends for the form of an edit page left as it was shown: the first choice of each list, the texts as they are, the hidden fields and the ticked boxes. */
    private fun untouched(html: String): List<Pair<String, String>> {
        val form = html.substringAfter("<form action=\"/work-items/").substringBefore("</form>")
        return Regex("<select name=\"([^\"]+)\">\\s*<option value=\"([^\"]*)\"|<input type=\"(text|hidden|checkbox)\" name=\"([^\"]+)\"(?: value=\"([^\"]*)\")?( checked=\"checked\")?").findAll(form).mapNotNull {
            val (list, first, type, name, value, ticked) = it.destructured
            when {
                list.isNotEmpty() -> list to first
                type == "checkbox" -> if (ticked.isEmpty()) null else name to value
                else -> name to value
            }
        }.toList()
    }

    /** backlog R8: the edit page says what the item has, in its title block, in the first choice of each list and as tags, and saving it as it was shown writes nothing. */
    @Test
    fun showsWhatTheItemHas() = pages { client ->
        val html = client.get("/work-items/1/edit?label=bug").bodyAsText()
        val flat = html.replace(Regex(">\\s+<"), "><")
        // The title block: the project, the state as the row of the item says it, the link to the tracker; the way back beside it.
        assertTrue(
            "<div class=\"title-row\"><div><h1>#1 Title 1</h1><p class=\"muted\">example-group/example-project on gitlab.example.org · <span class=\"chips\"><span class=\"chip\" title=\"$state\">${state.substringAfterLast("::")}</span></span>" +
                " · <a href=\"https://gitlab.example.org/$PROJECT/-/issues/1\">Open in the tracker</a></p></div>" +
                "<div class=\"actions\"><a href=\"/work-items?label=bug\" class=\"button button-secondary\">Back to the work items</a></div></div>" in flat,
            flat,
        )
        assertEquals("" to "unchanged: $state", options(html, "state").first())
        assertEquals("" to "unchanged: none", options(html, "priority").first())
        assertEquals("" to "unchanged: 0.1", options(html, "milestone").first())
        assertEquals("" to "unchanged: ana", options(html, "assignee").first())
        assertEquals("" to "unchanged: open", options(html, "closing").first())
        // Its labels as tags, a theme with its scope apart; an item without label says "none".
        assertTrue(
            "<p class=\"shown\"><span>Labels</span><span class=\"chips\"><span class=\"chip chip-label\" title=\"$state\">" in flat &&
                "<span class=\"chip chip-label\" title=\"theme:core\"><span class=\"scope\">theme:</span>core</span><span class=\"chip chip-label\" title=\"bug\">bug</span></span></p>" in flat,
            flat,
        )
        // "Save" is the one main button, in the bar that stays in sight.
        assertTrue("<p class=\"stay\"><button type=\"submit\" class=\"button-primary\">Save</button></p>" in flat, flat)
        assertEquals(1, Regex("class=\"button-primary\"").findAll(html).count())

        val bare = client.get("/work-items/5/edit").bodyAsText().replace(Regex(">\\s+<"), "><")
        assertTrue("<p class=\"shown\"><span>Labels</span><span class=\"muted\">none</span></p>" in bare, bare)
        assertTrue(" · <span class=\"chip chip-short\">missing</span> · <a href=" in bare, bare)
        for (name in listOf("state", "priority", "milestone", "assignee")) assertEquals("" to "unchanged: none", options(bare, name).first(), name)
        // An item whose address is no web address has no link.
        store.replaceProjectCache(API, PROJECT, items + item(6).copy(webUrl = "javascript:alert(1)"), milestones)
        val unsafe = client.get("/work-items/6/edit").bodyAsText()
        assertFalse("javascript:" in unsafe || "Open in the tracker" in unsafe, unsafe)

        // Showing a value never writes it: each page sent as it was shown changes nothing, blockers and themes included.
        for (number in listOf(1, 2, 3, 5)) {
            val fields = untouched(client.get("/work-items/$number/edit").bodyAsText())
            assertTrue(fields.map { it.first }.containsAll(listOf("state", "priority", "milestone", "assignee", "closing", "addLabels", "removeLabels", "manageBlockers", "addBlockers", "manageThemes", "newThemes")), "$fields")
            assertEquals(listOf("", "", "", "", ""), fields.take(5).map { it.second }, "$fields")
            val answer = client.form("/work-items/$number", *fields.toTypedArray())
            assertEquals(HttpStatusCode.SeeOther, answer.status)
            assertTrue("<p role=\"status\">#$number: nothing to change.</p>" in client.get("/work-items").bodyAsText(), "#$number")
        }
        assertEquals(listOf("manageBlockers" to "1", "shownBlockers" to "3", "blockedBy" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to ""), untouched(client.get("/work-items/5/edit").bodyAsText()).filter { "lockers" in it.first || it.first == "blockedBy" })
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), errors)
    }

    /** backlog R10: the planned change goes to the tracker in one write, its answer replaces the cached item, and the inventory says so once, with its filters. */
    @Test
    fun appliesAnEdit() = pages { client ->
        val answer = client.form(
            "/work-items/1?state=all&label=docs",
            "state" to otherState, "priority" to dependencies.priorityScale[0], "milestone" to "0.2", "assignee" to "2",
            "addLabels" to "docs, ux ,", "removeLabels" to "bug, absent",
            "manageThemes" to "1", "themes" to "core", "newThemes" to "ops:alerts",
        )
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=all&label=docs", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(listOf("PUT"), fake.writes.map { it.method })
        assertEquals(1, fake.writeAttempts)
        val changed = cached(1)
        assertEquals(listOf("theme:core", "docs", "ux", "theme:ops", "theme:ops:alerts", otherState, dependencies.priorityScale[0]), changed.labels)
        assertEquals("0.2", changed.milestone)
        assertEquals(listOf("ben"), changed.assignees)
        assertEquals("Title 1", changed.title)
        assertEquals(items[2], cached(3))
        assertEquals(emptyList(), errors)
        val page = client.get("/work-items?state=all&label=docs").bodyAsText()
        assertTrue("<p role=\"status\">#1 changed.</p>" in page, page)
        assertTrue("theme:ops:alerts" in page)
        assertFalse("#1 changed." in client.get("/work-items").bodyAsText())
        // A filter the address does not know is not carried back.
        assertEquals("/work-items", client.form("/work-items/3?back=https://elsewhere.example.org/&type=dev", "addLabels" to "docs").headers[HttpHeaders.Location])
    }

    /** backlog R10: an empty change sends nothing and says so; an unknown item is 404, and a form from another origin 403. */
    @Test
    fun sendsNothingWhenNothingChanges() = pages { client ->
        val answer = client.form("/work-items/1", "state" to "", "milestone" to "", "assignee" to "", "addLabels" to " , ", "removeLabels" to "")
        assertEquals(HttpStatusCode.SeeOther to "/work-items", answer.status to answer.headers[HttpHeaders.Location])
        assertTrue("<p role=\"status\">#1: nothing to change.</p>" in client.get("/work-items").bodyAsText())
        // What the item already has, what the profile does not know, a milestone that is not cached, an assignee that is no number.
        client.form("/work-items/1", "state" to state, "priority" to "urgent", "milestone" to "0.1", "addLabels" to "bug", "removeLabels" to "absent", "assignee" to "ben")
        client.form("/work-items/1", "milestone" to "2.0", "manageThemes" to "1", "themes" to "core")
        assertEquals(HttpStatusCode.NotFound, client.form("/work-items/99", "addLabels" to "docs").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/work-items/1", "addLabels" to "docs", origin = "https://elsewhere.example.org").status)
        assertEquals(0, fake.writeAttempts)
        assertEquals(items[0], cached(1))
        assertEquals(emptyList(), errors)
    }

    /** backlog R22: the form closes an open item and reopens a closed one, in the one write of the edit, which leaves the rest of the item and the items it blocks; the notice says where to take a closing back. */
    @Test
    fun closesAndReopensAWorkItem() = pages { client ->
        fun sent() = fake.writes.map { it.path.substringAfterLast('/') to it.body.toString() }
        assertEquals(listOf("" to "unchanged: open", "close" to "close"), options(client.get("/work-items/3/edit").bodyAsText(), "closing"))
        val answer = client.form("/work-items/3?type=development", "closing" to "close")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?type=development", answer.status to answer.headers[HttpHeaders.Location])
        val close = "3" to """{"state_event":"close"}"""
        assertEquals(listOf(close), sent())
        assertEquals(items[2].copy(state = WorkItemState.CLOSED, closedAt = assertNotNull(cached(3).closedAt)), cached(3))
        // It blocks item 5, which is left as it was until the next synchronisation.
        assertEquals(items[3], cached(5))
        val page = client.get("/work-items").bodyAsText()
        assertTrue("<p role=\"status\">#3 closed. It is now under &quot;Closed&quot;, where &quot;Edit&quot; can reopen it.</p>" in page, page)
        assertFalse("/work-items/3/edit" in page, page)

        // Taken back from its own page: the item is as it was.
        assertTrue("/work-items/3/edit?state=closed" in client.get("/work-items?state=closed").bodyAsText())
        assertEquals(listOf("" to "unchanged: closed", "reopen" to "reopen"), options(client.get("/work-items/3/edit").bodyAsText(), "closing"))
        client.form("/work-items/3", "closing" to "reopen")
        val reopen = "3" to """{"state_event":"reopen"}"""
        assertEquals(listOf(close, reopen), sent())
        assertEquals(items[2], cached(3))
        assertTrue("<p role=\"status\">#3 changed.</p>" in client.get("/work-items").bodyAsText())

        // With the rest of the form, in the same write.
        client.form("/work-items/1", "state" to otherState, "closing" to "close")
        val both = "1" to """{"add_labels":"$otherState","remove_labels":"$state","state_event":"close"}"""
        assertEquals(listOf(close, reopen, both), sent())

        // The state it has, a value that is neither, and the form of several items: nothing.
        client.form("/work-items/3", "closing" to "reopen")
        client.form("/work-items/2", "closing" to "close")
        client.form("/work-items/3", "closing" to "delete")
        client.form("/work-items/bulk", "item" to "3", "closing" to "close")
        assertEquals(listOf(close, reopen, both), sent())
        assertEquals(emptyList(), errors)
    }

    /** backlog R10: a write that fails leaves the cache as it was and says why, on the page and on the standard error. */
    @Test
    fun saysWhenTheWriteFails() = pages { client ->
        fake.fault = Fault.Status(500)
        val answer = client.form("/work-items/1?state=all", "addLabels" to "docs")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=all", answer.status to answer.headers[HttpHeaders.Location])
        fake.fault = null
        val notice = Regex("$FAILED_NOTICE(The change of #1 failed: [^<]*500[^<]*\\.)</p>").find(client.get("/work-items").bodyAsText())?.groupValues?.get(1)
        assertEquals(listOf("edit: $notice"), errors)
        assertFalse(TEST_TOKEN in errors.single())
        assertEquals(items[0], cached(1))
    }

    /** backlog R11: the table is a form with a box on each row, and after it, in a folded panel, the change to apply: milestone, labels and a theme. */
    @Test
    fun showsTheBulkForm() {
        pages { client ->
            val html = client.get("/work-items?label=bug").bodyAsText()
            assertTrue("<form action=\"/work-items/bulk?label=bug\" method=\"post\" id=\"work-items\">" in html, html)
            assertTrue("<input type=\"checkbox\" name=\"item\" value=\"1\" aria-label=\"Select #1\">" in html, html)
            assertTrue("<input type=\"checkbox\" id=\"select-all\" hidden=\"hidden\" aria-label=\"Select every work item\">" in html, html)
            // The change is a folded panel that stays at the bottom of the window; its closed line counts the selection, which the script keeps up.
            assertTrue("<details class=\"fold stay\" id=\"bulk-edit\"><summary>Change the selected work items <span class=\"muted\" id=\"selected-count\" data-text=\"{0} selected\" data-pending=\"change pending\">0 selected</span></summary>" in html.replace(Regex(">\\s+<"), "><"), html)
            assertTrue(html.indexOf("<details class=\"fold stay\" id=\"bulk-edit\">") > html.indexOf("</table>") && html.indexOf("<details class=\"fold stay\" id=\"bulk-edit\">") < html.indexOf("</form>", html.indexOf("</table>")), "the panel is in the form of the table, after it")
            assertEquals(listOf("" to "unchanged", "-" to "remove the release", "0.1" to "0.1", "0.2" to "0.2"), options(html.substringAfter("<fieldset>"), "milestone"))
            val themes = listOf("" to "none", "core" to "core", "reports" to "reports", "reports:kpi" to "reports:kpi")
            assertEquals(themes, options(html, "addTheme"))
            assertEquals(themes, options(html, "removeTheme"))
            val fields = html.substringAfter("<fieldset>").substringBefore("</fieldset>")
            for (part in listOf("<input type=\"text\" name=\"addLabels\">", "<input type=\"text\" name=\"removeLabels\">", "<button type=\"submit\">Apply to the selected work items</button>")) {
                assertTrue(part in fields, part)
            }
            for (name in listOf("Release", "Theme to add", "Theme to remove", "Labels to add, separated by commas")) assertTrue(Regex("<label>${Regex.escape(name)}\\s").containsMatchIn(fields), name)
            assertTrue("getElementById('select-all')" in html.substringAfter("<script>"))
            // A closed item can be selected too.
            assertTrue("name=\"item\" value=\"2\"" in client.get("/work-items?state=all").bodyAsText())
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
            "/work-items/bulk?state=all",
            "item" to "3", "item" to "1", "item" to "4", "item" to "2", "item" to "3", "item" to "77", "item" to "x",
            "milestone" to "0.1", "addLabels" to "docs", "removeLabels" to "bug", "addTheme" to "reports:kpi", "removeTheme" to "core",
        )
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=all", answer.status to answer.headers[HttpHeaders.Location])
        // In the order of the numbers; the closed item too.
        assertEquals(listOf(1L, 2L, 3L), fake.writes.map { it.path.substringAfterLast('/').toLong() })
        assertEquals(4, fake.writeAttempts)
        assertEquals(listOf(state, "docs", "theme:reports:kpi", "theme:reports"), cached(1).labels)
        assertEquals("0.1", cached(1).milestone)
        assertEquals(listOf("ana"), cached(1).assignees)
        assertEquals(listOf("docs", "theme:reports:kpi", "theme:reports") to "0.1", cached(2).labels to cached(2).milestone)
        assertEquals(listOf("theme:reports", "theme:reports:kpi", "docs") to "0.1", cached(3).labels to cached(3).milestone)
        assertEquals(listOf("bug"), cached(4).labels)
        val notice = Regex("$FAILED_NOTICE([^<]*)</p>").find(client.get("/work-items").bodyAsText())!!.groupValues[1]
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

    /** The boxes of "Blocked by": the number each sends, its name, and whether it is ticked. */
    /** backlog R24: on one page of a long list, the words of the selection say the page, "Edit" comes back to it, and one box takes the work items of every page. */
    @Test
    fun changesTheWholeListFromOnePage() {
        val many = (1L..1_100L).map { item(it, if (it % 2 == 0L) "bug" else "docs") }
        store.replaceProjectCache(API, PROJECT, many, milestones)
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, many, milestones, members) }
        val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)
        testApplication {
            application {
                val notice = Notice()
                backlogPage(example, store, notice)
                backlogEdit(listOf(Reached(example, tracker, writing(example, store))), store, notice, errors::add)
            }
            val client = createClient { followRedirects = false }
            val html = client.get("/work-items?label=bug&page=2").bodyAsText()
            assertEquals(100, Regex("name=\"item\" value").findAll(html).count())
            for (part in listOf(
                "<form action=\"/work-items/bulk?label=bug&amp;page=2\" method=\"post\" id=\"work-items\">", "<a href=\"/work-items/202/edit?label=bug&amp;page=2\" aria-label=\"Edit #202\">",
                "aria-label=\"Select every work item of this page\"", "data-text=\"{0} selected on this page\" data-pending=\"change pending\">0 selected on this page</span>",
                "data-text=\"550 selected, on all the pages\"> Every work item of the list that has a box, on all its pages: 550</label>",
            )) assertTrue(part in html, "$part\n$html")
            assertFalse("data-text=\"{0} selected\"" in html)
            assertTrue("<a href=\"/work-items?label=bug&amp;page=2\" class=\"button button-secondary\">Back to the work items</a>" in client.get("/work-items/202/edit?label=bug&page=2").bodyAsText())
            assertEquals("/work-items?label=bug&page=2", client.form("/work-items/202?label=bug&page=2").headers[HttpHeaders.Location])

            // Without the box, those ticked; with it, those of every page, and an item that is in no list is left out.
            assertEquals("/work-items?label=bug&page=2", client.form("/work-items/bulk?label=bug&page=2", "item" to "202", "addLabels" to "ux").headers[HttpHeaders.Location])
            assertEquals(1, fake.writes.size)
            fun listed(html: String) = Regex("name=\"listed\" id=\"select-list\" value=\"([^\"]*)\"").find(html)!!.groupValues[1]
            assertEquals((2L..1_100L step 2).toList(), listed(html).split(' ').map(String::toLong))
            client.form("/work-items/bulk?label=bug&page=2", "listed" to "${listed(html)} 5000", "addLabels" to "ux")
            assertTrue("Changed: 549. Already as asked: 1." in client.get("/work-items").bodyAsText())
            // More work items than a form may have fields.
            client.form("/work-items/bulk", "listed" to listed(client.get("/work-items").bodyAsText()), "addLabels" to "seen")
            assertTrue("Changed: 1,100. Already as asked: 0." in client.get("/work-items").bodyAsText())
            assertTrue(store.workItems(API, PROJECT).all { "seen" in it.labels })
        }
    }

    /** backlog R24: the work items that an insight ticks come first in a long list, on its first page; its other pages keep what it filled in. */
    @Test
    fun showsFirstWhatAnInsightTicks() = pages { client ->
        store.replaceProjectCache(API, PROJECT, (1L..230L).map { item(it) }, milestones)
        fun shown(html: String) = Regex("name=\"item\" value=\"([0-9]+)\"( checked=\"checked\")?").findAll(html).map { it.groupValues[1].toInt() to it.groupValues[2].isNotEmpty() }.toList()
        val html = client.get("/work-items?from=insights&select=150&select=229&fill-milestone=0.2").bodyAsText()
        assertEquals(listOf(150 to true, 229 to true) + (1..98).map { it to false }, shown(html))
        assertTrue(">2 selected on this page</span>" in html, html)
        assertTrue("nothing is written until you save. The work items ticked come first in the list. <a href=\"/insights\">" in html, html)
        assertTrue("<a href=\"/work-items?page=2&amp;from=insights&amp;select=150&amp;select=229&amp;fill-milestone=0.2#list\">Next</a>" in html, html)
        val second = client.get("/work-items?page=2&from=insights&select=150&select=229&fill-milestone=0.2").bodyAsText()
        assertEquals((99..149) + (151..199), shown(second).map { it.first })
        assertTrue(">0 selected on this page</span>" in second && "<option value=\"0.2\" selected=\"selected\">" in second, second)
        // A list of one page keeps its order.
        store.replaceProjectCache(API, PROJECT, (1L..99L).map { item(it) }, milestones)
        val short = client.get("/work-items?from=insights&select=50").bodyAsText()
        assertEquals((1..99).toList(), shown(short).map { it.first })
        assertFalse("come first in the list" in short)
    }

    private fun blockerBoxes(html: String) =
        Regex("<input type=\"checkbox\" name=\"blockedBy\" value=\"(\\d+)\"( checked=\"checked\")?> ([^<]*)</label>").findAll(html).map { Triple(it.groupValues[1], it.groupValues[3].trim(), it.groupValues[2].isNotEmpty()) }.toList()

    /** backlog R13: the form gives a ticked box for each blocker that the description declares, a closed one marked, one the cache lacks included, "none" without any, then the field of the numbers. */
    @Test
    fun showsTheBlockers() {
        // Item 6 declares a closed blocker.
        store.replaceProjectCache(API, PROJECT, items + item(6).copy(description = withBlockedBySection("", listOf(2), emptyMap(), null, format, steering)), milestones)
        pages { client ->
            val html = client.get("/work-items/5/edit").bodyAsText()
            assertEquals(listOf(Triple("3", "#3 Title 3", true), Triple("9", "#9", true)), blockerBoxes(html))
            // Each box says that the page showed it: only a box shown and then unticked removes a blocker.
            assertEquals(listOf("3", "9"), Regex("<input type=\"hidden\" name=\"shownBlockers\" value=\"(\\d+)\">\\s*<label>\\s*<input type=\"checkbox\" name=\"blockedBy\" value=\"\\1\"").findAll(html).map { it.groupValues[1] }.toList())
            assertTrue("<legend>Blocked by</legend>" in html, html)
            assertTrue("<input type=\"hidden\" name=\"manageBlockers\" value=\"1\">" in html)
            assertTrue(Regex("<label>Add blockers\\s+<input type=\"text\" name=\"addBlockers\" placeholder=\"numbers, separated by spaces or commas\">").containsMatchIn(html), html)
            assertEquals(listOf(Triple("2", "#2 Title 2 (closed)", true)), blockerBoxes(client.get("/work-items/6/edit").bodyAsText()))
            // None declared: the word, and the field to add some.
            val none = client.get("/work-items/1/edit").bodyAsText()
            assertEquals(emptyList(), blockerBoxes(none))
            assertTrue(Regex("<legend>Blocked by</legend>\\s*<input type=\"hidden\" name=\"manageBlockers\" value=\"1\">\\s*<p class=\"muted\">none</p>").containsMatchIn(none), none)
            assertTrue("name=\"addBlockers\"" in none)
            assertFalse("<select name=\"blockedBy\"" in html + none)
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            val html = client.get("/work-items/5/edit").bodyAsText()
            assertFalse("blockedBy" in html || "manageBlockers" in html || "addBlockers" in html)
        }
    }

    /** The cache with one more work item, 77, that the tracker does not hold: a link to it cannot be written. */
    private fun cacheAnItemTheTrackerLacks() = store.replaceProjectCache(API, PROJECT, items + item(77), milestones)

    private fun blockedByLinks(number: Long) = fake.links(PROJECT, number).filter { it.type == LinkType.IS_BLOCKED_BY }.map { it.number }.sorted()

    /** backlog R13: the form sends the boxes it showed, those left ticked and the numbers typed, with or without "#": a box unticked takes its blocker away and a typed number adds one, as R14 writes them. */
    @Test
    fun sendsTheBlockersOfTheForm() = pages { client ->
        cacheAnItemTheTrackerLacks()
        // Nothing unticked and nothing typed, then a number typed that is declared already: nothing to write.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "blockedBy" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to "")
        assertTrue("<p role=\"status\">#5: nothing to change.</p>" in client.get("/work-items").bodyAsText())
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "blockedBy" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to " #3 ,, 3 ")
        assertTrue("<p role=\"status\">#5: nothing to change.</p>" in client.get("/work-items").bodyAsText())
        assertEquals(0, fake.writeAttempts)

        // The box of 3 unticked, 1 and 77 typed: the section declares 1, 9 and 77.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to "#1, 77 1")
        assertEquals(listOf(1L, 9L, 77L), declaredBlockers(cached(5).description, format).workItems)
        assertEquals(listOf(1L), blockedByLinks(5))
        assertEquals(1, store.descriptionBackups(API, PROJECT, "5").size)
        // The page then shows the three boxes.
        assertEquals(listOf("1", "9", "77"), blockerBoxes(client.get("/work-items/5/edit").bodyAsText()).map { it.first })

        // A box that the page did not show removes nothing, ticked or not.
        val writes = fake.writeAttempts
        client.form("/work-items/5", "manageBlockers" to "1", "blockedBy" to "3")
        client.form("/work-items/5", "manageBlockers" to "1")
        // The numbers typed mean nothing without the field that says the form manages the blockers.
        client.form("/work-items/5", "addBlockers" to "2 3", "shownBlockers" to "1")
        assertEquals(writes, fake.writeAttempts)
        assertEquals(listOf(1L, 9L, 77L), declaredBlockers(cached(5).description, format).workItems)
    }

    /** backlog R13: a typed piece that is no number of another work item of the project refuses the whole save: nothing is written, not even the properties asked with it, and the alert names what was refused. */
    @Test
    fun refusesATypedBlockerThatIsNoWorkItem() = pages { client ->
        // 77 is no work item of the cache, "abc" no number, 5 the item itself; 2 is a closed item, which may block.
        val answer = client.form("/work-items/5?state=all", "manageBlockers" to "1", "shownBlockers" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to "#2, 77 abc 5 -4", "addLabels" to "docs", "milestone" to "0.1")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=all", answer.status to answer.headers[HttpHeaders.Location])
        val html = client.get("/work-items").bodyAsText().replace(Regex(">\\s+<"), "><")
        assertTrue(
            "<p role=\"alert\"><span class=\"chip chip-error\">failed</span> #5: nothing was written. &quot;Add blockers&quot; takes the numbers of work items of the project, other than #5; refused: 77, abc, 5, -4.</p>" in html,
            html,
        )
        assertEquals(0, fake.writeAttempts)
        assertEquals(items[3], cached(5))
        assertEquals(emptyList(), store.descriptionBackups(API, PROJECT, "5"))
        // The same numbers mean nothing in a form that does not manage the blockers: its properties are written.
        client.form("/work-items/5", "addBlockers" to "77", "addLabels" to "docs")
        assertEquals(listOf("docs"), cached(5).labels)
    }

    /** backlog R14: what the form asks is applied to the blockers that the live description declares: one declared in the tracker since the last refresh stays, with its link, whatever is unticked or typed. */
    @Test
    fun keepsABlockerDeclaredSinceTheRefresh() = pages { client ->
        // A colleague declared 1 in the tracker and linked it; the cache still says 3 and 9.
        tracker.update(5, WorkItemChange(description = withBlockedBySection(items[3].description, listOf(1, 3, 9), emptyMap(), listOf(1, 3), format, steering)))
        tracker.removeLink(5, fake.links(PROJECT, 5).single { it.type == LinkType.RELATES_TO }.linkId)
        tracker.addLink(5, 1, LinkType.IS_BLOCKED_BY)
        assertEquals(listOf(3L, 9L), declaredBlockers(cached(5).description, format).workItems)
        val methods = fake.writes.size

        // Nothing unticked, 2 typed: the three stay and 2 joins them (2 is blocked by the item: no link).
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "blockedBy" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to "2")
        assertEquals(listOf(1L, 2L, 3L, 9L), declaredBlockers(cached(5).description, format).workItems)
        assertEquals(listOf(1L, 3L), blockedByLinks(5))
        assertEquals(listOf("PUT"), fake.writes.drop(methods).map { it.method })

        // The box of 3 unticked, on a page as stale: 3 alone goes.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "shownBlockers" to "9", "blockedBy" to "9")
        assertEquals(listOf(1L, 2L, 9L), declaredBlockers(fake.workItem(PROJECT, 5).description, format).workItems)
        assertEquals(listOf(1L), blockedByLinks(5))
        assertEquals(listOf("PUT", "DELETE", "PUT"), fake.writes.drop(methods).map { it.method })
    }

    /** application-theme R27: an edit whose "blocked by" link could not be written leaves an alert, with its chip, that counts the links that failed, though the rest was written. */
    @Test
    fun saysALinkThatCouldNotBeWritten() = pages { client ->
        cacheAnItemTheTrackerLacks()
        // The tracker holds neither 9, declared and never linked, nor 77, typed: two links fail, the section is written.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "3", "blockedBy" to "3", "shownBlockers" to "9", "blockedBy" to "9", "addBlockers" to "77")
        assertEquals(listOf(3L, 9L, 77L), declaredBlockers(cached(5).description, format).workItems)
        val html = client.get("/work-items").bodyAsText().replace(Regex(">\\s+<"), "><")
        assertTrue("<p role=\"alert\"><span class=\"chip chip-error\">failed</span> #5 changed, except its &quot;blocked by&quot; links: 2 failed, detailed on the error output.</p>" in html, html)
        assertEquals(2, errors.size, "$errors")
    }

    /** backlog R14: a new set of blockers changes the native links first, then the section in the one write, the previous description saved; the same set writes nothing. */
    @Test
    fun changesTheBlockers() = pages { client ->
        cacheAnItemTheTrackerLacks()
        val shown = arrayOf("manageBlockers" to "1", "shownBlockers" to "3", "shownBlockers" to "9")
        val before = items[3].description

        // The boxes left ticked, in another order and with noise; then a form that does not manage the blockers.
        client.form("/work-items/5", *shown, "blockedBy" to "9", "blockedBy" to "3", "blockedBy" to "5", "blockedBy" to "x", "blockedBy" to "3")
        assertTrue("<p role=\"status\">#5: nothing to change.</p>" in client.get("/work-items").bodyAsText())
        client.form("/work-items/5", "shownBlockers" to "3", "blockedBy" to "9", "addBlockers" to "1")
        assertEquals(0, fake.writeAttempts)
        assertEquals(before, cached(5).description)

        // 3 and 9 go; 1 replaces its "relates to" link, 2 is blocked by the item and gets none, 77 is unknown to the tracker.
        val answer = client.form("/work-items/5?state=all", *shown, "addBlockers" to "1 2 77", "addLabels" to "docs")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?state=all", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(listOf(1L), blockedByLinks(5))
        assertEquals(emptyList(), fake.links(PROJECT, 5).filter { it.type == LinkType.RELATES_TO })
        assertEquals(listOf("DELETE", "POST", "DELETE", "PUT"), fake.writes.map { it.method })
        val after = cached(5)
        assertEquals(listOf(1L, 2L, 77L), declaredBlockers(after.description, format).workItems)
        assertEquals(listOf(1L), syncedBlockers(after.description, format))
        assertTrue(after.description.startsWith("Intro.") && "${steering.start}\nkept\n${steering.end}" in after.description, after.description)
        assertEquals(listOf("docs"), after.labels)
        assertEquals(after.description, fake.workItem(PROJECT, 5).description)
        assertEquals(listOf(before), store.descriptionBackups(API, PROJECT, "5").map { it.text })
        // The link to 77 failed: the notice is an alert (saysALinkThatCouldNotBeWritten).
        assertTrue("#5 changed, except its" in client.get("/work-items").bodyAsText())
        assertEquals(2, errors.size, "$errors")
        assertEquals("edit: #5 and #2 block each other: the native link is not created.", errors[0])
        assertTrue(Regex("edit: #5: the \"blocked by\" link to #77 could not be changed: .*404.*\\.").matches(errors[1]), errors[1])

        // A change of links and section that goes through is a status.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "77")
        assertTrue("<p role=\"status\">#5 changed.</p>" in client.get("/work-items").bodyAsText())

        // No blocker left: the link goes and the section says so.
        client.form("/work-items/5", "manageBlockers" to "1", "shownBlockers" to "1", "shownBlockers" to "2")
        assertEquals(emptyList(), blockedByLinks(5))
        assertEquals(emptyList(), declaredBlockers(cached(5).description, format).workItems)
        assertEquals(3, store.descriptionBackups(API, PROJECT, "5").size)

        // The item cannot be read: a failed edit, and nothing is written.
        val writes = fake.writeAttempts
        fake.fault = Fault.Status(500)
        client.form("/work-items/5", "manageBlockers" to "1", "addBlockers" to "3", "addLabels" to "ux")
        fake.fault = null
        assertTrue(Regex("The change of #5 failed: [^<]*500").containsMatchIn(client.get("/work-items").bodyAsText()))
        assertEquals(writes, fake.writeAttempts)
    }

    /**
     * product R2: with one tracker, the list of the work items and the form of one are, byte for byte, the pages that they were before HERMES
     * looked for the same work in two trackers, though two of its work items have the same title.
     */
    @Test
    fun keepsThePagesOfOneTracker() {
        val same = listOf(3L, 5L).map { number -> items.single { it.number == number }.copy(title = "Export the list of the invoices", createdAt = "2026-03-10T09:00:00Z") }
        store.replaceProjectCache(API, PROJECT, items.filter { one -> same.none { it.number == one.number } } + same, milestones)
        val now = StringBuilder()
        testApplication {
            application {
                val notice = Notice()
                backlogPage(listOf(Reached(example, tracker, writing(example, store))), store, notice, today = { LocalDate.parse("2026-03-18") })
                backlogEdit(listOf(Reached(example, tracker, writing(example, store))), store, notice, errors::add)
            }
            for (address in listOf("/work-items", "/work-items?state=all&search=Export", "/work-items/3/edit")) {
                now.append(client.get(address).bodyAsText().substringAfter("<main").substringBefore("</main>").replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")).append("\n==\n")
            }
        }
        val left = File("build/work-items-one-tracker.html").apply { writeText("$now") }
        assertEquals(BacklogEditTest::class.java.getResource("/work-items-one-tracker.html")?.readText(), "$now", "the pages of now are in ${left.absolutePath}")
    }
}
