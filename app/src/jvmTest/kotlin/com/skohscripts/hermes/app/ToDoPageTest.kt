package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.queues.Initiative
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
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = DemoData.PROJECT

class ToDoPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("to-do-test").resolve("hermes.db"))
    private val fake = DemoData.fake(TEST_TOKEN)
    private val errors = mutableListOf<String>()
    private var reads = 0
    private val tracker = object : DeliveryTracker by GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0) {
        private val inner = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

        override suspend fun workItems(): List<WorkItem> {
            reads++
            return inner.workItems()
        }
    }

    @AfterTest
    fun close() = store.close()

    /** A profile whose queues know a solvable state. */
    private val withSolvable = example.copy(
        dependencies = example.dependencies!!.copy(workflowStates = listOf("state::solvable") + example.dependencies!!.workflowStates),
        workQueues = example.workQueues!!.let {
            it.copy(solvableState = "state::solvable", stateQueues = it.stateQueues.copy(nextToStart = it.stateQueues.nextToStart + "state::solvable"))
        },
    )

    private fun item(number: Long, vararg labels: String, title: String = "Title $number", blockedBy: String = "", due: String? = null, assignee: String? = null, open: Boolean = true) =
        WorkItem(
            number = number,
            title = title,
            state = if (open) WorkItemState.OPEN else WorkItemState.CLOSED,
            webUrl = "https://gitlab.example.org/$PROJECT/-/issues/$number",
            description = if (blockedBy.isEmpty()) "" else "## Blocked by\n\n$blockedBy\n",
            labels = labels.toList(),
            assignees = listOfNotNull(assignee),
            createdAt = "2026-01-05T09:00:00Z",
            dueDate = due,
        )

    private fun cache(vararg items: WorkItem) {
        store.replaceProjectCache(API, PROJECT, items.toList(), emptyList())
    }

    private fun settings() = ToDoSettings(store, API, PROJECT)

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            workItemsPage(profile, tracker, errors::add)
            toDoPage(profile, tracker, store, errors::add) { LocalDate.parse("2026-03-18") }
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** What a reader sees: the page without its script and its tags, its spaces collapsed. */
    private fun visible(html: String): String =
        html.replace(Regex("<script>.*?</script>", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("<[^>]+>"), " ").unescaped().replace(Regex("\\s+"), " ").trim()

    private fun String.unescaped() = replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

    /** The rows of every table, each as the visible text of its cells. */
    private fun rows(html: String): List<List<String>> = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { row ->
        Regex("<t[dh][^>]*>(.*?)</t[dh]>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).map { visible(it.groupValues[1]) }.toList()
    }.toList()

    private fun rowOf(html: String, item: String): List<String> = rows(html).single { item in it }

    /** work-queues R22: the page shows the plan of the cache without reading the tracker, and links to the page of work items, which links back. */
    @Test
    fun showsThePlanOfTheCache() = pages { client ->
        cache(item(1, "state::doing", "priority::1", assignee = "ana"), item(2, "state::ready", "priority::2"), item(3, "state::doing", open = false))
        val response = client.get("/to-do")
        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>To do · HERMES</title>", "name=\"viewport\"", "<h1>To do</h1>",
            "<p>example-group/example-project on gitlab.example.org</p>", "<a href=\"/work-items\">Work items</a>",
            "<a href=\"/to-do\" aria-current=\"page\">To do</a>",
        )) assertTrue(part in html, part)
        val seen = visible(html)
        assertTrue("Development (1)" in seen, seen)
        assertTrue("Next to start (1)" in seen, seen)
        assertEquals(listOf("#1", "Title 1", "", ""), rowOf(html, "#1"))
        assertFalse("Title 3" in seen)
        assertEquals(0, reads)
        assertEquals(emptyList(), errors)
        assertTrue("<a href=\"/to-do\">To do</a>" in client.get("/work-items").bodyAsText())
    }

    /** work-queues R23: a profile without the objects the plan needs says which, in place of the forms and of the plan. */
    @Test
    fun saysWhatTheProfileLacks() {
        cache(item(1, "state::doing"))
        pages(example.copy(workQueues = null)) { client ->
            val html = client.get("/to-do").bodyAsText()
            assertTrue("The profile example has no `workQueues` object: the plan needs it." in visible(html), html)
            assertFalse("dependencies` object" in html)
            assertFalse("<form" in html)
            assertFalse("plan-copy" in html)
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client ->
            val seen = visible(client.get("/to-do").bodyAsText())
            assertTrue("The profile example has no `dependencies` object: the plan needs it. The profile example has no `workQueues` object: the plan needs it." in seen, seen)
        }
    }

    /** work-queues R24: without an open item in the cache the page asks for a refresh, and keeps the refresh line and the forms. */
    @Test
    fun asksForARefreshWhenNothingIsOpen() = pages { client ->
        for (items in listOf(emptyList(), listOf(item(1, "state::doing", open = false)))) {
            if (items.isNotEmpty()) cache(*items.toTypedArray())
            val html = client.get("/to-do").bodyAsText()
            assertTrue("The cache holds no open work item: refresh the backlog." in html, html)
            assertTrue("action=\"/refresh\"" in html && "action=\"/to-do/limit\"" in html && "action=\"/to-do/initiatives\"" in html)
            assertFalse("plan-copy" in html)
            assertFalse("copy-brief" in html)
        }
    }

    /** work-queues R25: the refresh line, the refresh from the page with its notice shown once, and a failed refresh that keeps the cache. */
    @Test
    fun refreshesTheCacheFromThePage() = pages { client ->
        assertTrue("Never refreshed." in client.get("/to-do").bodyAsText())
        val answer = client.post("/refresh")
        assertEquals(HttpStatusCode.SeeOther, answer.status)
        assertEquals("/to-do", answer.headers[HttpHeaders.Location])
        val after = client.get("/to-do").bodyAsText()
        assertTrue("<p role=\"status\">Refreshed: 12 work items read, 8 open, 4 closed, 0 no longer listed.</p>" in after, after)
        assertTrue(Regex("Last refresh: \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}\\.").containsMatchIn(after), after)
        assertFalse("Refreshed:" in client.get("/to-do").bodyAsText())
        assertEquals(12, store.workItems(API, PROJECT).size)
        assertEquals(0, fake.writeAttempts)

        fake.fault = Fault.Status(500)
        assertEquals(HttpStatusCode.SeeOther, client.post("/refresh").status)
        val failed = visible(client.get("/to-do").bodyAsText())
        val notice = Regex("The refresh failed: .+\\. The cache is as it was\\.").find(failed)?.value
        assertTrue(notice != null && "500" in notice, failed)
        assertEquals(listOf("refresh: ${errors.single().removePrefix("refresh: ")}"), errors)
        assertTrue(errors.single().startsWith("refresh: The refresh failed: "), errors.single())
        assertEquals(12, store.workItems(API, PROJECT).size)
        assertTrue("8 open work items" in failed, failed)
    }

    /** work-queues R26: the list starts with its title for today and the summary of the queues, the optional items and the waiting ones. */
    @Test
    fun summarisesThePlan() = pages { client ->
        cache(
            item(1, "state::doing", assignee = "ana"),
            item(2, "state::ready", "scope::optional"),
            item(3, "state::ready"),
            item(4, "state::blocked", blockedBy = "https://requests.example.org/issues/101"),
        )
        val seen = visible(client.get("/to-do").bodyAsText())
        assertTrue("Work to do, by step and by priority: as of 2026-03-18" in seen, seen)
        assertTrue("4 open work items, 1 of them optional: 1 development · 2 next to start · 1 waiting" in seen, seen)
        cache(item(1))
        val one = visible(client.get("/to-do").bodyAsText())
        assertTrue("1 open work item: 1 to qualify · 0 waiting" in one, one)
    }

    /** work-queues R27: a queue is a table with one column per datum, and each line says what explains its place. */
    @Test
    fun showsEachQueueAsATable() = pages(withSolvable) { client ->
        cache(
            item(10, "state::ready", "priority::3", "theme:misc"),
            item(11, "state::ready", "priority::3", "theme:misc", blockedBy = "#10"),
            item(12, "state::ready", "priority::1", "theme:core", blockedBy = "#11"),
            item(13, "state::solvable", "theme:reports", title = "<b>Bold</b> & co", due = "2026-03-01"),
            item(14, "state::blocked", "theme:reports", blockedBy = "#13"),
            item(15, "state::doing", "theme:core", due = "2026-12-31", assignee = "ana"),
        )
        val plain = client.get("/to-do?limit=0").bodyAsText()
        assertEquals(listOf("Item", "Title", "Due date", "Dependencies"), rows(plain).first { "Dependencies" in it && "Solvable" !in it })
        assertEquals(listOf("Item", "Title", "Solvable", "Due date", "Dependencies"), rows(plain).first { "Solvable" in it })
        assertEquals(listOf("#10", "Title 10", "", "", "unblocks #11 · priority for #12"), rowOf(plain, "#10"))
        assertEquals(listOf("#13", "<b>Bold</b> & co", "Solvable", "2026-03-01 (overdue)", "unblocks #14"), rowOf(plain, "#13"))
        assertEquals(listOf("#14", "Title 14", "", "", "blocked by #13"), rowOf(plain, "#14"))
        assertEquals(listOf("#15", "Title 15", "2026-12-31", ""), rowOf(plain, "#15"))
        assertTrue("&lt;b&gt;Bold&lt;/b&gt; &amp; co" in plain)
        assertTrue(Regex("<strong style=\"[^\"]+\">2026-03-01</strong>").containsMatchIn(plain))
        assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/10\" style=\"color: #335780;\">#10</a>" in plain, plain)
        assertTrue("Next to start (5)" in visible(plain))
        assertFalse("more, in the same order" in plain)

        settings().initiatives = listOf(Initiative("Platform", listOf("core"), 1), Initiative("Reporting", listOf("reports"), 1))
        val named = client.get("/to-do?limit=0").bodyAsText()
        assertEquals(listOf("Initiative", "Item", "Title", "Solvable", "Due date", "Dependencies"), rows(named).first { "Solvable" in it })
        assertEquals("Platform via #12", rowOf(named, "#10")[0])
        assertEquals("Platform", rowOf(named, "#12")[0])
        assertEquals("Reporting", rowOf(named, "#13")[0])
        // #11 comes from #12, which its dependencies cell names already.
        assertEquals(listOf("Platform", "#11", "Title 11", "", "", "unblocks #12"), rowOf(named, "#11"))
        assertTrue("Next to start (5) Platform 3, Reporting 2" in visible(named), visible(named))
        assertTrue("Development (1)" in visible(named))

        val cut = visible(client.get("/to-do?limit=2").bodyAsText())
        assertTrue("+ 3 more, in the same order." in cut, cut)
    }

    /** work-queues R28: the waiting list is a table of blockers, linked when their address is known, with the items they hold. */
    @Test
    fun showsTheWaitingList() {
        val items = arrayOf(
            item(20, "state::blocked", "priority::1", "theme:core", blockedBy = "https://requests.example.org/issues/101"),
            item(21, "state::blocked", "priority::3", blockedBy = "#77 https://requests.example.org/issues/102"),
            item(22, "state::blocked", "priority::2", blockedBy = "#23 https://requests.example.org/issues/101"),
            item(23, "state::ready"),
        )
        cache(*items)
        pages { client ->
            val html = client.get("/to-do").bodyAsText()
            assertTrue("Waiting (3): by blocker, the most penalising first" in visible(html), visible(html))
            assertEquals(listOf("Blocker", "Items held"), rows(html).first { "Blocker" in it })
            assertEquals(listOf("Request #101", "#20 Title 20 #22 Title 22"), rowOf(html, "Request #101"))
            assertEquals(listOf("#77", "#21 Title 21"), rowOf(html, "#77"))
            assertTrue("<a href=\"https://requests.example.org/issues/101\" style=\"color: #892e31;\">Request #101</a>" in html, html)
            assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/77\" style=\"color: #892e31;\">#77</a>" in html, html)
            assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/23\" style=\"color: #892e31;\">#23</a>" in html, html)
            assertTrue("+ 3 more blockers." in visible(client.get("/to-do?limit=1").bodyAsText()))

            settings().initiatives = listOf(Initiative("Platform", listOf("core"), 1))
            val named = client.get("/to-do").bodyAsText()
            assertTrue("Waiting (3): by blocker, the first initiative first" in visible(named))
            assertEquals(listOf("Platform", "Request #101", "#20 Title 20 #22 Title 22"), rowOf(named, "Request #101"))
            assertEquals(listOf("Other themes", "#77", "#21 Title 21"), rowOf(named, "#77"))
        }
        // Without the addresses of the profile, a request and an item that is not cached are plain text.
        pages(example.copy(dependencies = example.dependencies!!.copy(workItemAddress = null, requestAddress = null))) { client ->
            val html = client.get("/to-do").bodyAsText()
            assertFalse("requests.example.org" in html.substringAfter("plan-copy"))
            assertFalse("issues/77" in html)
            assertEquals(listOf("Platform", "Request #101", "#20 Title 20 #22 Title 22"), rowOf(html, "Request #101"))
            assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/23\"" in html)
        }
    }

    /** work-queues R29: the inconsistencies are listed by kind, with their count and their items linked. */
    @Test
    fun listsTheInconsistenciesOnThePage() = pages { client ->
        cache(item(1, "state::doing", "priority::1"), item(2, "state::blocked", "priority::1"), item(3))
        val html = client.get("/to-do").bodyAsText()
        val seen = visible(html)
        assertTrue("Inconsistencies to fix In progress without assignee (1): #1 Blocked state without blocker (1): #2 No state (1): #3 No priority (1): #3" in seen, seen)
        assertTrue(Regex("No priority \\(1\\): \\s*<a href=\"https://gitlab.example.org/$PROJECT/-/issues/3\"").containsMatchIn(html), html)
        cache(item(1, "state::doing", "priority::1", assignee = "ana"))
        assertFalse("Inconsistencies to fix" in client.get("/to-do").bodyAsText())
    }

    /** work-queues R30: the queue limit is 10 until set, kept by its form, unchanged by an input that is no whole number from 0, and overridden once by the parameter. */
    @Test
    fun keepsTheQueueLimit() = pages { client ->
        cache(item(1, "state::ready"))
        fun limitField(html: String) = Regex("<input type=\"number\" name=\"limit\" min=\"0\" value=\"(\\d+)\">").find(html)?.groupValues?.get(1)
        val first = client.get("/to-do").bodyAsText()
        assertEquals("10", limitField(first))
        assertTrue("Queues not started and the waiting list are limited to 10 lines." in first)
        assertTrue(Regex("<label>Lines per queue\\s").containsMatchIn(first), first)

        val answer = client.form("/to-do/limit", "limit" to " 3 ")
        assertEquals(HttpStatusCode.SeeOther to "/to-do", answer.status to answer.headers[HttpHeaders.Location])
        for (ignored in listOf("abc", "-1", "", "2.5")) assertEquals(HttpStatusCode.SeeOther, client.form("/to-do/limit", "limit" to ignored).status)
        assertEquals(HttpStatusCode.SeeOther, client.form("/to-do/limit").status)
        val kept = client.get("/to-do").bodyAsText()
        assertEquals("3", limitField(kept))
        assertTrue("limited to 3 lines." in kept)

        val once = client.get("/to-do?limit=2").bodyAsText()
        assertEquals("3", limitField(once))
        assertTrue("limited to 2 lines." in once)
        assertTrue("limited to 3 lines." in client.get("/to-do?limit=many").bodyAsText())
        assertTrue("limited to 3 lines." in client.get("/to-do?limit=-4").bodyAsText())

        client.form("/to-do/limit", "limit" to "0")
        assertTrue("Everything is shown." in client.get("/to-do").bodyAsText())
        assertEquals("0", store.setting(API, PROJECT, "toDo.queueLimit"))
    }

    /** work-queues R31: the initiatives form shows the kept rows and three blank ones, and keeps the rows it receives, ordered by rank and cleaned, per project. */
    @Test
    fun keepsTheInitiatives() = pages { client ->
        cache(item(1, "state::ready", "theme:core:api"), item(2, "state::ready", "theme:reports"), item(3, "state::ready", "theme:<i>odd</i>"))
        fun names(html: String) = Regex("name=\"name\" aria-label=\"Name\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toList()
        val empty = client.get("/to-do").bodyAsText()
        assertTrue("<details open=\"open\">" in empty, empty)
        assertTrue("Priorities by initiative : no initiative: every theme shares the queues equally" in visible(empty), visible(empty))
        assertEquals(listOf("", "", ""), names(empty))
        assertTrue("<option value=\"core:api\">" in empty && "<option value=\"reports\">" in empty, empty)
        assertTrue("Known themes: <i>odd</i>, core:api, reports." in visible(empty), visible(empty))
        assertTrue("Known themes: &lt;i&gt;odd&lt;/i&gt;" in empty)
        assertTrue(Regex("<input type=\"number\" name=\"otherWeight\" min=\"0\" value=\"1\">").containsMatchIn(empty))

        val answer = client.form(
            "/to-do/initiatives",
            "rank" to "2", "name" to " Platform ", "themes" to "theme:core; core , ;api", "weight" to "3",
            "rank" to "x", "name" to "Reporting", "themes" to "reports", "weight" to "many",
            "rank" to "1", "name" to "Search", "themes" to "search", "weight" to "0",
            "rank" to "4", "name" to "", "themes" to "dropped", "weight" to "1",
            "rank" to "5", "name" to "No theme", "themes" to " , ", "weight" to "1",
            "otherWeight" to "",
        )
        assertEquals(HttpStatusCode.SeeOther to "/to-do", answer.status to answer.headers[HttpHeaders.Location])
        // Search has rank 1; Platform and Reporting share rank 2, the second by its position, and keep their order.
        val kept = listOf(Initiative("Search", listOf("search"), 0), Initiative("Platform", listOf("core", "api"), 3), Initiative("Reporting", listOf("reports"), 1))
        assertEquals(kept, settings().initiatives)
        assertEquals(0, settings().otherWeight)
        val html = client.get("/to-do").bodyAsText()
        assertFalse("<details open" in html)
        assertTrue("<details>" in html)
        assertTrue("Priorities by initiative : 1. Search (weight 0) · 2. Platform (weight 3) · 3. Reporting (weight 1) · other themes (weight 0)" in visible(html), visible(html))
        assertEquals(listOf("Search", "Platform", "Reporting", "", "", ""), names(html))
        assertTrue("aria-label=\"Themes (separated by commas)\" value=\"core, api\" list=\"known-themes\"" in html, html)
        assertEquals(0, fake.writeAttempts)

        client.form("/to-do/initiatives", "otherWeight" to "x")
        assertEquals(emptyList(), settings().initiatives)
        assertEquals(1, settings().otherWeight)
        client.form("/to-do/initiatives", "otherWeight" to "-3")
        assertEquals(0, settings().otherWeight)
        client.form("/to-do/initiatives", "rank" to "1", "name" to "Platform", "themes" to "core", "weight" to "2", "otherWeight" to "4")
        assertEquals(listOf(Initiative("Platform", listOf("core"), 2)), settings().initiatives)
        assertEquals(4, settings().otherWeight)
        // Another project of the same store keeps its own.
        assertEquals(emptyList(), ToDoSettings(store, API, "another/project").initiatives)
        assertEquals(1, ToDoSettings(store, API, "another/project").otherWeight)
        // A kept value that cannot be read counts as not set.
        store.saveSetting(API, PROJECT, "toDo.initiatives", "not json")
        store.saveSetting(API, PROJECT, "toDo.queueLimit", "-2")
        assertEquals(emptyList(), settings().initiatives)
        assertEquals(10, settings().queueLimit)
        assertNull(ToDoSettings(store, API, "another/project").let { store.setting(API, "another/project", "toDo.queueLimit") })
    }

    /** work-queues R32: the list explains its initiatives with their shares and the rules of the planner. */
    @Test
    fun explainsHowTheListIsBuilt() {
        cache(item(1, "state::ready", "theme:core"))
        pages { client ->
            val plain = visible(client.get("/to-do").bodyAsText())
            assertTrue("How this list is built One queue per step, from the most advanced to the least" in plain, plain)
            assertFalse("Priorities of the moment" in plain)
            assertFalse("share the places in proportion" in plain)
            assertTrue("then a due date within 30 days, then the priority" in plain)
            assertTrue("An item that unblocks another one comes before it and takes its urgency. An item blocked by other work items only" in plain, plain)
            assertFalse("the Solvable column marks the latter" in plain)
            assertTrue("Optional items stay in their queue, always after all the others. Only the items that wait for a request stay waiting, grouped by request." in plain)

            settings().initiatives = listOf(Initiative("Platform", listOf("core", "api"), 3), Initiative("Later", listOf("later"), 0))
            val named = visible(client.get("/to-do").bodyAsText())
            assertTrue("Priorities of the moment, in order: Platform (core, api): about 75 % of the places of each queue Later (later): after the others Other themes : about 25 % of the places of each queue" in named, named)
            assertTrue("In each queue, the initiatives share the places in proportion to their weight" in named)
            assertTrue("it joins the first initiative of what it unblocks (Dependencies column)." in named)
            settings().otherWeight = 0
            assertTrue("Other themes : after the others" in visible(client.get("/to-do").bodyAsText()))
        }
        pages(withSolvable) { client ->
            assertTrue("the Solvable column marks the latter." in visible(client.get("/to-do").bodyAsText()))
        }
    }

    /** work-queues R33: the list is one element with inline styles, its parts marked for the copy that takes them, with the two buttons and their script. */
    @Test
    fun marksWhatEachCopyTakes() = pages { client ->
        cache(
            item(1, "state::doing", assignee = "ana"),
            item(2, "state::ready"),
            item(3, "state::blocked", blockedBy = "https://requests.example.org/issues/101"),
            item(4),
        )
        val html = client.get("/to-do").bodyAsText()
        assertTrue(Regex("<button type=\"button\" id=\"copy-plan\" data-done=\"Copied\" data-failed=\"Copy failed: select the list and copy it.\">Copy for the team</button>").containsMatchIn(html), html)
        assertTrue(Regex("<button type=\"button\" id=\"copy-brief\" data-done=\"Copied\" data-failed=\"[^\"]+\">Copy next developments and analyses</button>").containsMatchIn(html), html)
        assertTrue("navigator.clipboard.write" in html && "data-brief-only" in html.substringAfter("<script>"))
        val list = html.substringAfter("<div id=\"plan-copy\" style=\"").substringBefore("<script>")
        fun marked(text: String) = Regex("<(p|li|div) data-full-only=\"\"[^>]*>(?:\\s*<table[^>]*>\\s*<caption[^>]*>)?\\s*${Regex.escape(text)}").containsMatchIn(list)
        for (full in listOf("Work to do, by step", "4 open work items", "One queue per step", "Only the items that wait", "Development (1)", "To qualify (1)", "Waiting (1)", "<p style=\"font-weight: bold; margin: 14px 0 4px;\">Inconsistencies")) {
            if (full.startsWith("<p")) assertTrue(Regex("<div data-full-only=\"\">\\s*${Regex.escape(full)}").containsMatchIn(list), full) else assertTrue(marked(full), full)
        }
        for (both in listOf("How this list is built", "Optional items stay", "Next to start (1)")) assertFalse(marked(both), both)
        assertTrue(Regex("<p data-brief-only=\"\" hidden=\"hidden\" style=\"[^\"]+\">Next developments and analyses, by priority: as of 2026-03-18</p>").containsMatchIn(list), list)
        assertTrue(Regex("<div>\\s*<table[^>]*>\\s*<caption[^>]*>Next to start \\(1\\)").containsMatchIn(list), list)
        // A mail client keeps inline styles only: every cell and heading of the list has its own, and nothing relies on a class.
        assertFalse(Regex("<(th|td|table|caption)\\b(?![^>]*style=)[^>]*>").containsMatchIn(list))
        assertFalse("class=" in list)
        assertTrue(Regex("<caption style=\"[^\"]+\">Development \\(1\\)</caption>").containsMatchIn(list))
    }

    /** work-queues R34: a form sent from another origin is refused and changes nothing; the page's own origin and a request without the header pass. */
    @Test
    fun refusesAPostFromAnotherOrigin() = pages { client ->
        assertEquals(HttpStatusCode.Forbidden, client.form("/to-do/limit", "limit" to "7", origin = "https://elsewhere.example.org").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/to-do/limit", "limit" to "7", origin = "null").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/to-do/limit", "limit" to "7", origin = "http://localhost:8000").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/to-do/initiatives", "name" to "X", "themes" to "x", origin = "https://elsewhere.example.org").status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/refresh") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
        assertEquals(10, settings().queueLimit)
        assertEquals(emptyList(), settings().initiatives)
        assertNull(store.refreshedAt(API, PROJECT))
        assertEquals(0, reads)

        assertEquals(HttpStatusCode.SeeOther, client.form("/to-do/limit", "limit" to "7", origin = "http://localhost").status)
        assertEquals(7, settings().queueLimit)
        assertEquals(HttpStatusCode.SeeOther, client.form("/to-do/limit", "limit" to "8").status)
        assertEquals(8, settings().queueLimit)
    }
}
