package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.reports.PRINT_COLOURS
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
import kotlinx.html.p
import kotlinx.html.stream.createHTML
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The colours of the copied list, as the theme gives them (application-theme R14).
private val ACCENT = PRINT_COLOURS.getValue("accent")
private val RED = PRINT_COLOURS.getValue("red")

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = DemoData.PROJECT

class ToDoPageTest {
    // With the address of its own work items, for those that are not cached: that of the example counts as absent (skeleton R25).
    private val example = parseProfile(File("../profiles/example.json").readText()).let { it.copy(dependencies = it.dependencies!!.copy(workItemAddress = "https://gitlab.example.org/$PROJECT/-/issues/{id}")) }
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

    /** A profile whose queue "to specify" has a state. */
    private val withAnalysis = example.copy(
        dependencies = example.dependencies!!.copy(workflowStates = listOf("state::analysis") + example.dependencies!!.workflowStates),
        workQueues = example.workQueues!!.let { it.copy(stateQueues = it.stateQueues.copy(toSpecify = listOf("state::analysis"))) },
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
            val notice = Notice()
            refreshRoute(profile, tracker, store, notice, errors::add)
            backlogPage(profile, store, notice)
            toDoPage(profile, store, notice) { LocalDate.parse("2026-03-18") }
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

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
            "<p class=\"muted\">example-group/example-project on gitlab.example.org · last refresh <span class=\"mono\">", "<a href=\"/work-items\">Work items</a>",
            "<a href=\"/to-do\" aria-current=\"page\">To do</a>",
        )) assertTrue(part in html, part)
        val seen = visible(html)
        assertTrue("Development (1)" in seen, seen)
        assertTrue("Next to start (1)" in seen, seen)
        assertEquals(listOf("#1", "Title 1", "", ""), rowOf(html, "#1"))
        assertFalse("Title 3" in seen)
        assertEquals(0, reads)
        assertEquals(emptyList(), errors)
        // Under the plan, the folded panels: the view by release, the capacity, the settings with the two forms.
        val panels = Regex("<details class=\"fold\" id=\"[a-z-]+\"><summary>([^<]+) <span class=\"muted\">([^<]+)</span></summary>").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(listOf("By release and theme", "Capacity", "Settings of this page"), panels.map { it.first })
        assertEquals("lines per queue, priorities by initiative", panels.last().second)
        assertTrue(html.indexOf("<div id=\"plan-copy\"") < html.indexOf("<details class=\"fold\""))
        val settings = html.substringAfter("<summary>Settings of this page").substringBefore("</details>")
        assertTrue("action=\"/to-do/limit\"" in settings && "action=\"/to-do/initiatives\"" in settings, settings)
        assertFalse("<details open" in html)
        assertTrue("<a href=\"/to-do\">To do</a>" in client.get("/work-items").bodyAsText())
    }

    /**
     * product R2, R45: the page of a product of one tracker is, byte for byte, the one that it had before the list of several trackers. A
     * change wanted for every product replaces the file with what the test leaves in `build/`.
     */
    @Test
    fun keepsThePageOfOneTracker() {
        val profile = withAnalysis.copy(workQueues = withAnalysis.workQueues!!.copy(solvableState = "state::ready"))
        val request = "https://requests.example.org/issues/101"
        cache(
            item(1, "state::doing", "priority::2", "theme:core", assignee = "ana"), item(2, "state::doing", "priority::1", "theme:api"), item(3, "state::review", "theme:core"),
            item(4, "state::ready", "priority::3", "theme:core", due = "2026-03-10"), item(5, "state::ready", "priority::1", "theme:api:v2"), item(6, "state::ready", "scope::optional"),
            item(7, "state::ready", "priority::3", "scope::must-have", blockedBy = "#5"), item(8, "state::analysis", "priority::2", due = "2026-04-02"), item(9, "acceptance::to assign", title = "<Nine> & co"),
            item(10, "state::blocked", "priority::1", "theme:core", blockedBy = "#1 #4"), item(11, "state::blocked", blockedBy = "#10"), item(12, "state::blocked", blockedBy = request),
            item(13, "state::blocked", blockedBy = "#14"), item(14, "state::blocked", blockedBy = "#13"), item(15, "state::blocked"), item(16, "state::blocked", "scope::must-have", blockedBy = "#99"),
            item(17), item(18, "state::other", "priority::4"), item(19, "state::ready", open = false),
        )
        val now = StringBuilder()
        pages(profile) { client ->
            suspend fun keep(address: String) {
                val html = client.get(address).bodyAsText()
                now.append(html.substringAfter("<main").substringBefore("</main>").replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")).append("\n==\n")
            }
            keep("/to-do")
            keep("/to-do?limit=1")
            settings().queueLimit = 2
            settings().otherWeight = 2
            settings().initiatives = listOf(Initiative("Interface", listOf("api"), 3), Initiative("Heart", listOf("core"), 1))
            keep("/to-do")
        }
        val left = File("build/to-do-one-tracker.html").apply { writeText("$now") }
        assertEquals(ToDoPageTest::class.java.getResource("/to-do-one-tracker.html")!!.readText(), "$now", "the page of now is in ${left.absolutePath}")
    }

    /** work-queues R23, R41: with a name and a delivery tracker alone, the open work items stand in one queue, the earliest due date first, with the forms and the two views of the page; nothing says that they lack a state or a priority, and there is no short copy. */
    @Test
    fun plansWithAShortProfile() {
        val bare = parseProfile("""{"name": "bare", "deliveryTracker": {"provider": "gitlab", "apiUrl": "$API", "project": "$PROJECT"}}""")
        cache(item(1), item(2, due = "2026-04-10", assignee = "ana"), item(3, due = "2026-03-25"), item(4, open = false), item(5, "state::doing", "priority::1", blockedBy = "#1"))
        pages(bare) { client ->
            val html = client.get("/to-do").bodyAsText()
            val seen = visible(html)
            assertTrue("To qualify (4)" in seen, seen)
            assertEquals(listOf("#3", "#2", "#1", "#5"), rows(html).mapNotNull { row -> row.first().takeIf { it.startsWith("#") } })
            for (part in listOf("action=\"/to-do/limit\"", "action=\"/to-do/initiatives\"", "id=\"by-release\"", "id=\"capacity\"", "id=\"copy-plan\"")) assertTrue(part in html, part)
            // In the view by release, a line goes on with who has the item.
            assertTrue("#3 Title 3 · unassigned" in seen && "#2 Title 2 · ana" in seen, seen)
            for (absent in listOf("no state", "no priority", message("anomalies.heading"), "blocked by")) assertFalse(absent in seen, absent)
            assertFalse("id=\"copy-brief\"" in html)
        }
    }

    /** work-queues R23: above the figures, the page says what the queues lack, with the link to the setting for whoever may change it: its field, or the box of the object that the profile leaves out; a full profile lacks nothing. */
    @Test
    fun saysWhatTheProfileLacks() {
        cache(item(1, "state::doing"))
        val states = "The profile names no workflow states: the queues need them."
        val queues = "The profile does not say which workflow state feeds which queue."
        fun link(field: String) = " <a href=\"/settings#$field\">Settings</a>"
        // Without any state, the items bear none: the sentence of label-words R2 takes the place, but where they need none.
        val ready = WorkQueueSettings(withoutState = "nextToStart")
        for ((profile, said) in listOf(
            example.copy(dependencies = null, workQueues = ready) to states + link("has:dependencies"),
            example.copy(dependencies = example.dependencies!!.copy(workflowStates = emptyList()), workQueues = ready) to states + link("v:dependencies.workflowStates"),
            example.copy(workQueues = null) to queues + link("has:workQueues"),
            example.copy(workQueues = WorkQueueSettings()) to queues + link("has:workQueues.stateQueues"),
            // A profile that lists its trackers has the same fields.
            example.copy(workQueues = null, deliveryTracker = example.deliveryTracker.copy(name = "app")) to queues + link("has:workQueues"),
        )) pages(profile) { client ->
            val html = client.get("/to-do").bodyAsText().replace(Regex(">\\s+<"), "><")
            assertTrue("<p>$said</p><section class=\"card\"" in html, "$said\n$html")
            // What a copy takes does not say it.
            assertTrue(html.indexOf(said) < html.indexOf("id=\"plan-copy\""))
        }
        pages { client ->
            val html = client.get("/to-do").bodyAsText()
            assertTrue("id=\"copy-brief\"" in html && states !in html && queues !in html, html)
        }
        // A role that may not change the settings reads the sentence alone.
        fun linked(vararg rights: Permission, demo: Boolean = false) = createHTML(prettyPrint = false).p { settingLink(example, "workQueues", Viewer("Somebody", rights.toSet(), open = false, demo = demo)) }
        assertEquals("<p></p>", linked(Permission.DELIVERY_READ))
        assertEquals("<p>${link("has:workQueues")}</p>", linked(Permission.ADMIN_SETTINGS))
        // The page "Settings" of a demo has no field to lead to.
        assertEquals("<p></p>", linked(Permission.ADMIN_SETTINGS, demo = true))
    }

    /** label-words R2: while no open work item bears a state of the profile, "To do" says so and leads to the page of the labels; that of this tracker when there are several; the sentence alone without the right, neither on a shared view, nothing once a state is borne. */
    @Test
    fun leadsToTheLabelsWhileNoStateIsBorne() {
        val said = "None of the 2 open work items bears a state of the profile."
        val link = " <a href=\"/settings/labels\">Say what your labels mean</a>"
        cache(item(1, "Doing"), item(2))
        pages { client -> assertTrue("<p>$said$link</p>" in client.get("/to-do").bodyAsText().replace(Regex(">\\s+<"), "><")) }
        pages(example.copy(deliveryTracker = example.deliveryTracker.copy(name = "app"))) { client ->
            val html = client.get("/to-do").bodyAsText()
            assertTrue("$said$link" in html.replace(Regex(">\\s+<"), "><"), html)
        }
        assertEquals("/settings/labels?tracker=lib", Reached(example, tracker, writing(example, store), name = "lib").labelsPage)
        // Nothing where an item without state is ready (product R14).
        pages(example.copy(workQueues = WorkQueueSettings(withoutState = "nextToStart"))) { client -> assertFalse("bears a state" in client.get("/to-do").bodyAsText()) }
        cache(item(1, "state::doing"), item(2))
        pages { client -> assertFalse("bears a state" in client.get("/to-do").bodyAsText()) }
    }

    /** work-queues R24: without an open item, the page asks for a refresh until the project was read, says after that that the project has none, and keeps the refresh line, its button and the settings. */
    @Test
    fun asksForARefreshWhenNothingIsOpen() = pages { client ->
        for (items in listOf(null, emptyList(), listOf(item(1, "state::doing", open = false)))) {
            if (items != null) cache(*items.toTypedArray())
            val html = client.get("/to-do").bodyAsText()
            val said = if (items == null) "The cache holds no open work item: refresh the backlog." else "The project has no open work item: those you create in the tracker show here after a refresh."
            assertTrue("<p>$said</p>" in html, html)
            assertTrue("action=\"/refresh?back=%2Fto-do\"" in html && "action=\"/to-do/limit\"" in html && "action=\"/to-do/initiatives\"" in html)
            assertTrue((if (items == null) " · never refreshed</p>" else " · last refresh <span") in html && "<summary>Settings of this page" in html, html)
            assertFalse("plan-copy" in html)
            assertFalse("copy-brief" in html)
            assertFalse("class=\"figures\"" in html || "<summary>Capacity" in html || "<summary>By release" in html, html)
        }
    }

    /** work-queues R25: the refresh line, the refresh from the page with its notice shown once, and a failed refresh that keeps the cache. */
    @Test
    fun refreshesTheCacheFromThePage() = pages { client ->
        val never = client.get("/to-do").bodyAsText()
        assertTrue("on gitlab.example.org · never refreshed</p>" in never, never)
        assertTrue("<form action=\"/refresh?back=%2Fto-do\" method=\"post\" id=\"refresh\"><button type=\"submit\" class=\"button-text\">Refresh</button></form>" in never, never)
        val answer = client.post("/refresh")
        assertEquals(HttpStatusCode.SeeOther, answer.status)
        assertEquals("/to-do", answer.headers[HttpHeaders.Location])
        val after = client.get("/to-do").bodyAsText()
        assertTrue("<p role=\"status\">Refreshed: 12 work items read, 8 open, 4 closed, 0 no longer listed.</p>" in after, after)
        assertTrue(Regex(" · last refresh <span class=\"mono\">\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}</span></p>").containsMatchIn(after), after)
        assertFalse("Refreshed:" in client.get("/to-do").bodyAsText())
        // The page of work items gets its user back, and its notice; no other address is ever followed.
        assertTrue("action=\"/refresh?back=%2Fto-do\"" in after, after)
        assertEquals("/work-items", client.post("/refresh?back=/work-items").headers[HttpHeaders.Location])
        assertTrue("Refreshed: 12 work items read" in client.get("/work-items").bodyAsText())
        assertEquals("/to-do", client.post("/refresh?back=https://elsewhere.example.org/").headers[HttpHeaders.Location])
        assertTrue("Refreshed: 12 work items read" in client.get("/to-do").bodyAsText())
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
            item(15, "state::doing", "theme:core", due = "2026-12-31", assignee = "ana").copy(stateSince = "2026-03-10"),
        )
        val plain = client.get("/to-do?limit=0").bodyAsText()
        assertEquals(listOf("Item", "Title", "Due date", "Dependencies"), rows(plain).first { "Dependencies" in it && "Solvable" !in it })
        assertEquals(listOf("Item", "Title", "Solvable", "Due date", "Dependencies"), rows(plain).first { "Solvable" in it })
        assertEquals(listOf("#10", "Title 10", "", "", "unblocks #11 · priority for #12"), rowOf(plain, "#10"))
        assertEquals(listOf("#13", "<b>Bold</b> & co", "Solvable", "2026-03-01 (overdue)", "unblocks #14"), rowOf(plain, "#13"))
        assertEquals(listOf("#14", "Title 14", "", "after #13"), rowOf(plain, "#14"))
        // Nothing ties #15 to another item: its last cell is empty, its days in the state are not said.
        assertEquals(listOf("#15", "Title 15", "2026-12-31", ""), rowOf(plain, "#15"))
        assertTrue("&lt;b&gt;Bold&lt;/b&gt; &amp; co" in plain)
        assertTrue(Regex("<strong style=\"[^\"]+\">2026-03-01</strong>").containsMatchIn(plain))
        assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/10\" style=\"color: $ACCENT;\">#10</a>" in plain, plain)
        assertTrue("Next to start (4)" in visible(plain))
        assertTrue("After unblocking (1)" in visible(plain))
        assertFalse("more, in the same order" in plain)

        settings().initiatives = listOf(Initiative("Platform", listOf("core"), 1), Initiative("Reporting", listOf("reports"), 1))
        val named = client.get("/to-do?limit=0").bodyAsText()
        assertEquals(listOf("Initiative", "Item", "Title", "Solvable", "Due date", "Dependencies"), rows(named).first { "Solvable" in it })
        assertEquals("Platform via #12", rowOf(named, "#10")[0])
        assertEquals("Platform", rowOf(named, "#12")[0])
        assertEquals("Reporting", rowOf(named, "#13")[0])
        // #11 comes from #12, which its dependencies cell names already.
        assertEquals(listOf("Platform", "#11", "Title 11", "", "", "unblocks #12 · blocked by #10"), rowOf(named, "#11"))
        assertTrue("Next to start (4) Platform 3, Reporting 1" in visible(named), visible(named))
        assertTrue("Development (1)" in visible(named))

        val cut = visible(client.get("/to-do?limit=2").bodyAsText())
        assertTrue("+ 2 more, in the same order." in cut, cut)
    }

    /** work-queues R27: a line names all that its item still waits for, work items then requests, whatever its state. */
    @Test
    fun saysWhatEachLineStillWaitsFor() = pages { client ->
        cache(
            item(1, "state::ready"),
            item(2, "state::doing", blockedBy = "#1 #4 https://requests.example.org/issues/101", assignee = "ana"),
            item(3, "state::ready", blockedBy = "https://requests.example.org/issues/102"),
            item(4, "state::doing", assignee = "ana", open = false),
            item(5, "state::blocked", blockedBy = "#1"),
        )
        val html = client.get("/to-do").bodyAsText()
        assertEquals(listOf("#2", "Title 2", "", "blocked by #1 , Request #101"), rowOf(html, "Title 2"))
        assertEquals(listOf("#3", "Title 3", "", "blocked by Request #102"), rowOf(html, "Title 3"))
        assertEquals(listOf("#5", "Title 5", "", "after #1"), rowOf(html, "Title 5"))
        assertTrue("<a href=\"https://requests.example.org/issues/102\" style=\"color: $RED;\">Request #102</a>" in html, html)
    }

    /** work-queues R28: the waiting list is a table of blockers, linked when their address is known, with the items they hold; it names a blocker that the limit hides, and a circle (plan-order R4, R7). */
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
            assertTrue("<a href=\"https://requests.example.org/issues/101\" style=\"color: $RED;\">Request #101</a>" in html, html)
            assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/77\" style=\"color: $RED;\">#77</a>" in html, html)
            assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/23\" style=\"color: $RED;\">#23</a>" in html, html)
            assertTrue("+ 3 more blockers." in visible(client.get("/to-do?limit=1").bodyAsText()))
            assertTrue("+ 1 more blocker." in visible(client.get("/to-do?limit=3").bodyAsText()))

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
        // A blocker whose line the limit leaves out says so, until the limit shows it; a circle says who waits for whom.
        settings().initiatives = emptyList()
        cache(
            item(1, "state::ready", "priority::1"), item(2, "state::ready", "priority::2"), item(3, "state::blocked", "priority::2", blockedBy = "#2"),
            item(50, "state::blocked", "priority::3", blockedBy = "#51"), item(51, "state::blocked", "priority::3", blockedBy = "#50"),
        )
        pages { client ->
            val cut = client.get("/to-do?limit=1").bodyAsText()
            assertEquals(listOf("#2 (further down its queue, not shown)", "#3 Title 3"), rowOf(cut, "#3 Title 3"))
            assertFalse("After unblocking (" in visible(cut), visible(cut))
            val whole = client.get("/to-do").bodyAsText()
            assertFalse("(further down its queue, not shown)" in whole)
            assertEquals(listOf("#3", "Title 3", "", "after #2"), rowOf(whole, "#3"))
            assertEquals(listOf("Circle: #50 waits for #51 , #51 waits for #50", "#50 Title 50 #51 Title 51"), rows(whole).last { "Title 51" in it.last() })
            assertTrue("Waiting (2): by blocker" in visible(whole), visible(whole))
        }
    }

    /** plan-order R8, R11: a line after unblocking says what it comes after, in the order of the list and not as a fault, and the explanation names the two queues and the reason of the waiting list. */
    @Test
    fun saysWhatALineComesAfter() {
        cache(
            item(1, "state::ready"),
            item(2, "state::doing", assignee = "ana"),
            item(3, "state::blocked", blockedBy = "#1 #2"),
            item(4, "state::blocked", blockedBy = "#3"),
        )
        pages { client ->
            val html = client.get("/to-do").bodyAsText()
            // #2 is in development, above #1 that its description names first.
            assertEquals(listOf("#3", "Title 3", "", "unblocks #4 · after #2 , #1"), rowOf(html, "#3"))
            assertEquals(listOf("#4", "Title 4", "", "after #3"), rowOf(html, "#4"))
            assertTrue("after <a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\" style=\"color: $ACCENT;\">#2</a>, <a" in html, html)
            val list = visible(html).substringAfter("How this list is built")
            assertFalse("blocked by" in list.substringBefore("By release and theme"), list)
            for (rule in listOf(
                "One queue per step, from the most advanced to the least: what is started is finished before anything else is opened. \"Almost finished\" comes first: what only needs a last push.",
                "\"After unblocking\" comes last: what becomes possible once the lines above are done, each item under those it waits for.",
                "The waiting list groups by blocker the items that wait for a request, for a work item further down its queue, not shown, or for each other in a circle.",
            )) assertTrue(rule in list, "$rule\n$list")
        }
        // A profile without near-final state never shows "Almost finished", and the explanation does not name it.
        pages(example.copy(dependencies = example.dependencies!!.copy(nearFinalStates = emptyList()))) { client ->
            val list = visible(client.get("/to-do").bodyAsText())
            assertFalse("Almost finished" in list)
            assertTrue("\"After unblocking\" comes last" in list)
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

    /** settings R8: with a due-soon window of 0, a close due date no longer comes before the priority, and the explanation does not name it. */
    @Test
    fun switchesTheDueDatesOff() {
        cache(item(1, "state::ready", "priority::1"), item(2, "state::ready", "priority::2", due = "2026-03-20"))
        fun order(html: String) = listOf("Title 1", "Title 2").sortedBy { html.indexOf(it) }
        pages { client -> assertEquals(listOf("Title 2", "Title 1"), order(client.get("/to-do").bodyAsText())) }
        pages(example.copy(workQueues = example.workQueues!!.copy(dueSoonDays = 0))) { client ->
            val html = client.get("/to-do").bodyAsText()
            assertEquals(listOf("Title 1", "Title 2"), order(html))
            assertTrue("must-have items first, then the priority;" in visible(html) && "a due date within" !in html, html)
        }
    }

    /** work-queues R32: the list explains its initiatives with their shares and the rules of the planner, between its summary and its queues, inside what a copy takes. */
    @Test
    fun explainsHowTheListIsBuilt() {
        // A queue, a waiting item and an inconsistency (in progress without assignee), so that every part of the list is there.
        cache(item(1, "state::ready", "theme:core"), item(2, "state::blocked", blockedBy = "https://requests.example.org/issues/101"), item(3, "state::doing"))
        pages { client ->
            val html = client.get("/to-do").bodyAsText()
            val list = html.substringAfter("<div id=\"plan-copy\"").substringBefore("<details")
            val places = listOf("3 open work items", "How this list is built", "<caption", "Waiting (1)", "Inconsistencies to fix").map { list.indexOf(it) }
            assertTrue(places.all { it >= 0 } && places == places.sorted(), "$places")
            val how = list.substringAfter("How this list is built").substringBefore("<div")
            // Both copies take it: only the three rules that speak of the whole list are left out of the short one.
            assertEquals(3, Regex("data-full-only").findAll(how).count(), how)
            assertFalse(Regex("<p data-full-only=\"\"[^>]*>\\s*How this list is built").containsMatchIn(list))
            val plain = visible(html)
            assertTrue("How this list is built One queue per step, from the most advanced to the least" in plain, plain)
            assertFalse("Priorities of the moment" in plain)
            assertFalse("share the places in proportion" in plain)
            assertTrue("then a due date within 30 days, then the priority" in plain)
            assertTrue("An item that unblocks another one comes before it and takes its urgency. \"After unblocking\" comes last" in plain, plain)
            assertFalse("the Solvable column marks the latter" in plain)
            assertTrue("Optional items stay in their queue, always after all the others. The waiting list groups by blocker the items that wait for a request" in plain)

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
        assertTrue(Regex("<button type=\"button\" class=\"button-primary\" id=\"copy-plan\" data-done=\"Copied\" data-failed=\"Copy failed: select the list and copy it.\">Copy for the team</button>").containsMatchIn(html), html)
        assertTrue(Regex("<button type=\"button\" id=\"copy-brief\" data-done=\"Copied\" data-failed=\"[^\"]+\">Copy next developments and analyses</button>").containsMatchIn(html), html)
        assertTrue("navigator.clipboard.write" in html && "data-brief-only" in html.substringAfter("<script>"))
        val list = html.substringAfter("<div id=\"plan-copy\" style=\"").substringBefore("<details")
        fun marked(text: String) = Regex("<(p|li|div) data-full-only=\"\"[^>]*>(?:\\s*<table[^>]*>\\s*<caption[^>]*>)?\\s*${Regex.escape(text)}").containsMatchIn(list)
        for (full in listOf("Work to do, by step", "4 open work items", "One queue per step", "The waiting list groups by blocker", "Development (1)", "To qualify (1)", "Waiting (1)", "<p style=\"font-weight: bold; margin: 14px 0 4px;\">Inconsistencies")) {
            if (full.startsWith("<p")) assertTrue(Regex("<div data-full-only=\"\">\\s*${Regex.escape(full)}").containsMatchIn(list), full) else assertTrue(marked(full), full)
        }
        for (both in listOf("How this list is built", "Optional items stay", "Next to start (1)")) assertFalse(marked(both), both)
        assertTrue(Regex("<p data-brief-only=\"\" hidden=\"hidden\" style=\"[^\"]+\">Next developments and analyses, by priority: as of 2026-03-18</p>").containsMatchIn(list), list)
        // A queue of the short copy is marked for neither: it only has the place where its figure leads (R40).
        assertTrue(Regex("<div id=\"queue-next-to-start\">\\s*<table[^>]*>\\s*<caption[^>]*>Next to start \\(1\\)").containsMatchIn(list), list)
        // A mail client keeps inline styles only: every cell and heading of the list has its own, and nothing relies on a class.
        assertFalse(Regex("<(th|td|table|caption)\\b(?![^>]*style=)[^>]*>").containsMatchIn(list))
        assertFalse("class=" in list)
        assertTrue(Regex("<caption style=\"[^\"]+\">Development \\(1\\)</caption>").containsMatchIn(list))
        // Its colours are the light ones of the theme: the text, the lines of a table and the head on the colour of the page.
        val light = PRINT_COLOURS
        assertTrue(html.contains("<div id=\"plan-copy\" style=\"font-family: Calibri, Arial, sans-serif; font-size: 11pt; color: ${light["text"]};\">"), html)
        assertTrue("<th scope=\"col\" style=\"border-bottom: 1px solid ${light["separator"]}; background: ${light["page"]}; padding: 5px 10px; text-align: left;\">" in list, list)
        assertTrue("style=\"color: $ACCENT;\">#" in list && "color: ${light["text-2"]};" in list)
        val typed = Regex("#[0-9A-Fa-f]{6}\\b").findAll(list).map { it.value }.toSet()
        assertEquals(emptySet(), typed - light.values.toSet())
    }

    /** plan-order R9, R10: the full copy has every queue in the order of the page, the short one the lines after unblocking that wait for nothing out of it, and the count of the others. */
    @Test
    fun copiesInTheOrderOfThePage() = pages(withAnalysis) { client ->
        fun list(html: String) = html.substringAfter("<div id=\"plan-copy\"").substringAfter(">").substringBefore("<details")

        /** What a copy keeps of the list (to-do.js): all but the parts that carry the [mark] of the other one. */
        fun copied(html: String, mark: String) = Regex("<(p|li|div|tr)\\b[^>]*\\b$mark=\"\"[^>]*>.*?</\\1>", RegexOption.DOT_MATCHES_ALL).replace(list(html), "")
        fun full(html: String) = copied(html, "data-brief-only")
        fun brief(html: String) = copied(html, "data-full-only")
        fun queues(copy: String) = Regex("<caption[^>]*>([^<]+)</caption>").findAll(copy).map { it.groupValues[1].trim() }.toList()
        fun items(copy: String) = rows(copy.replace("<tr data-full-only=\"\">", "<tr>")).mapNotNull { row -> row.firstOrNull { it.startsWith("#") } }

        cache(
            item(1, "state::doing", assignee = "ana"),
            item(2, "state::ready"),
            item(3, "state::analysis"),
            item(4, "state::blocked", blockedBy = "#2"),
            item(5, "state::blocked", blockedBy = "#4 #3"),
            item(6, "state::blocked", blockedBy = "#1"),
            item(7, "state::blocked", blockedBy = "#2 #6"),
            item(8, "state::review", assignee = "ana"),
        )
        val html = client.get("/to-do").bodyAsText()
        val page = listOf("Almost finished (1)", "Development (1)", "Next to start (1)", "To specify (1)", "After unblocking (4)")
        assertEquals(page, queues(list(html)))
        assertEquals(page, queues(full(html)))
        assertEquals(listOf("#8", "#1", "#2", "#3", "#4", "#6", "#5", "#7"), items(full(html)))
        assertFalse("work that is not in this list" in full(html))
        // #6 waits for #1, in development, and #7 waits for #6: both stay out of the short copy, under the last queue.
        assertEquals(page.takeLast(3), queues(brief(html)))
        assertEquals(listOf("#2", "#3", "#4", "#5"), items(brief(html)))
        assertTrue(visible(brief(html)).endsWith("2 more wait for work that is not in this list."), visible(brief(html)))
        assertFalse("in the same order" in list(html))

        // The limit cuts #5 and #7: #5 only waits for the copy, and is not counted with those that wait for something else.
        val cut = client.get("/to-do?limit=2").bodyAsText()
        assertEquals(listOf("#2", "#3", "#4"), items(brief(cut)))
        assertTrue(visible(full(cut)).contains("+ 2 more, in the same order."), visible(full(cut)))
        assertTrue(visible(brief(cut)).endsWith("+ 1 more, in the same order. 2 more wait for work that is not in this list."), visible(brief(cut)))

        // Nothing after unblocking for the short copy: the sentence stands alone, under the last queue it has.
        cache(item(1, "state::doing", assignee = "ana"), item(2, "state::ready"), item(6, "state::blocked", blockedBy = "#1"))
        val alone = client.get("/to-do").bodyAsText()
        assertEquals(listOf("Next to start (1)"), queues(brief(alone)))
        assertTrue(visible(brief(alone)).endsWith("1 more waits for work that is not in this list."), visible(brief(alone)))
        // The person sees neither sentence on the page: the script shows it to the copy.
        assertTrue(Regex("<p data-brief-only=\"\" hidden=\"hidden\"[^>]*>\\s*1 more waits").containsMatchIn(alone), alone)

        // The one line shown waits for #1, out of the short copy, and the one cut for #2, in it: they are not counted together.
        cache(
            item(1, "state::doing", assignee = "ana"), item(2, "state::ready"),
            item(3, "state::blocked", "priority::1", blockedBy = "#1"), item(4, "state::blocked", "priority::2", blockedBy = "#2"),
        )
        val apart = client.get("/to-do?limit=1").bodyAsText()
        assertEquals(listOf("#2"), items(brief(apart)))
        assertTrue(visible(brief(apart)).endsWith("After unblocking (2) + 1 more, in the same order. 1 more waits for work that is not in this list."), visible(brief(apart)))
        assertTrue(visible(full(apart)).contains("+ 1 more, in the same order."), visible(full(apart)))
    }

    /** work-queues R40: the card of figures counts the open items, each queue and the waiting items, outside what a copy takes. */
    @Test
    fun showsTheFigures() = pages { client ->
        fun figures(html: String) = Regex("<dt>(?:<a href=\"[^\"]+\">)?([^<]+)(?:</a>)?</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span>(?:<span class=\"muted\">([^<]+)</span>)?</dd>").findAll(html).map {
            listOf(it.groupValues[1], it.groupValues[2], it.groupValues[3])
        }.toList()
        fun links(html: String) = Regex("<dt><a href=\"#([^\"]+)\">([^<]+)</a></dt>").findAll(html).map { it.groupValues[2] to it.groupValues[1] }.toList()
        cache(
            item(1, "state::doing", assignee = "ana"),
            item(2, "state::ready"),
            item(3, "state::ready", "scope::optional"),
            item(4, "state::blocked", blockedBy = "https://requests.example.org/issues/101"),
        )
        val html = client.get("/to-do").bodyAsText()
        assertTrue("<section class=\"card\" aria-label=\"Figures\">" in html && "<dl class=\"figures\">" in html, html)
        assertEquals(
            listOf(listOf("open work items", "4", "1 optional"), listOf("development", "1", ""), listOf("next to start", "2", ""), listOf("waiting", "1", "")),
            figures(html),
        )
        // The name of a queue leads to that queue lower on the page, and "waiting" to the waiting list; the count of the open items leads nowhere.
        assertEquals(listOf("development" to "queue-development", "next to start" to "queue-next-to-start", "waiting" to "waiting"), links(html))
        for ((_, place) in links(html)) assertEquals(1, Regex(" id=\"${Regex.escape(place)}\"").findAll(html).count(), place)
        assertTrue(html.indexOf(" id=\"queue-development\"") < html.indexOf(" id=\"queue-next-to-start\"") && html.indexOf(" id=\"queue-next-to-start\"") < html.indexOf(" id=\"waiting\""))
        // The card and the line that says what the sheet is come before the list, and no copy takes them.
        assertTrue("<p class=\"muted sheet-label\">What &quot;Copy for the team&quot; takes, as a mail shows it:</p>" in html, html)
        assertTrue(html.indexOf("class=\"figures\"") < html.indexOf("sheet-label") && html.indexOf("sheet-label") < html.indexOf("<div id=\"plan-copy\""))
        // One open item, none optional.
        cache(item(1, "state::doing", assignee = "ana"))
        val one = client.get("/to-do").bodyAsText()
        assertEquals(listOf(listOf("open work item", "1", ""), listOf("development", "1", ""), listOf("waiting", "0", "")), figures(one))
        // Nothing waits: no list to lead to.
        assertEquals(listOf("development" to "queue-development"), links(one))
        // No open item: no card.
        cache(item(1, open = false))
        assertFalse("figures" in client.get("/to-do").bodyAsText())
    }

    /** work-queues R42: the page says how many open work items a label leaves out, with a link to their list, and nothing without the key; they are in the total, in no list of the page, and still named by what waits for them; the copy for the team says it in its summary, the short one nothing. */
    @Test
    fun saysWhatALabelLeavesOut() {
        cache(
            item(1, "state::ready", title = "First"), item(2, "state::ready", "Epic", title = "Whole"), item(3, "state::doing", "epic", assignee = "ana", title = "Other whole"),
            item(4, "state::blocked", blockedBy = "#2", title = "Second"), item(5, "state::doing", "a & b", "epic", title = "Both"), item(6, "epic", open = false),
        )
        pages { client ->
            val html = client.get("/to-do").bodyAsText()
            assertFalse("left out" in html || "left-out" in html, html)
            assertTrue("Whole" in html)
        }
        pages(example.copy(workQueues = example.workQueues!!.copy(leftOut = listOf("epic", "A & B")))) { client ->
            val html = client.get("/to-do").bodyAsText()
            val line = html.substringAfter("<div id=\"left-out\">").substringBefore("</div>")
            assertEquals("3 open work items are left out of this page by a label: Epic (1), a & b (1), epic (2). Settings", visible(line))
            for (link in listOf("/work-items?label=Epic", "/work-items?label=a+%26+b", "/work-items?label=epic")) assertTrue("<a href=\"$link\">" in line, line)
            assertTrue("Open 1 " in visible(client.get("/work-items?label=Epic").bodyAsText()))
            // The figures add up to the total, and the last one leads to the line.
            val card = html.substringAfter("aria-label=\"Figures\">").substringBefore("</section>")
            assertEquals(listOf("5", "1", "1", "3"), Regex("<span class=\"figure\">(\\d+)</span>").findAll(card).map { it.groupValues[1] }.toList())
            assertTrue("<a href=\"#left-out\">left out</a>" in card, card)
            val page = html.substringAfter("</nav>").substringAfter("<main")
            for (title in listOf("Whole", "Other whole", "Both")) assertFalse(title in page, title)
            val copy = html.substringAfter("<div id=\"plan-copy\"")
            assertTrue("5 open work items: 1 next to start · 1 waiting · 3 left out (Epic, a & b, epic)" in visible(copy), visible(copy))
            // The line is outside the list, and its summary is not in the short copy.
            assertFalse("of this page by a label" in visible(copy))
            assertTrue(Regex("<p data-full-only=\"\"[^>]*>5 open work items: ").containsMatchIn(copy), copy)
            // What waits for it is there, and names it.
            assertTrue(rows(copy).any { row -> row.first() == "#2" && "Second" in row.last() }, copy)
        }
    }

    /** work-queues R38: the folded panel gives the team throughput and, by due date, the load of each release with the chips of an overdue one and of one above the throughput. */
    @Test
    fun showsTheCapacityPanel() = pages { client ->
        fun planned(number: Long, state: String, release: String?, due: String? = null) = item(number, state).copy(milestone = release, milestoneDueDate = due)
        cache(
            planned(1, "state::ready", "1.0", "2026-03-10"),
            // A release due later and one due sooner: the rate of the first counts what the second leaves.
            planned(2, "state::doing", "1.1", "2026-04-15"), planned(3, "state::review", "1.1", "2026-04-15"),
            planned(4, "state::ready", "1.2", "2026-04-01"), planned(7, "state::ready", "1.2", "2026-04-01"),
            planned(5, "state::ready", "2.0"), planned(6, "state::ready", null),
            // Twelve work items closed in the window of 12 weeks: one a week.
            *(1..12).map { item(100L + it, open = false).copy(closedAt = "2026-03-${it.toString().padStart(2, '0')}T10:00:00Z") }.toTypedArray(),
        )
        val html = client.get("/to-do").bodyAsText()
        val panel = html.substringAfter("<summary>Capacity").substringBefore("</details>")
        assertTrue("<summary>Capacity <span class=\"muted\">3 dated releases, 1 overdue, 1 above the team throughput</span></summary>" in html, html)
        assertTrue("<p>Team throughput: 1.0 work items a week, over the last 12 weeks.</p>" in panel, panel)
        assertTrue("<p>A work item counts as done once it is closed or in a near-final state. The rate needed counts what is left to do in the release and in those due before it.</p>" in panel, panel)
        assertEquals(
            listOf(
                listOf("Release", "Open work items", "Due date", "Weeks left", "Rate needed (cumulative)"),
                listOf("1.0", "1", "2026-03-10", "-1.1", "overdue"),
                listOf("1.2", "2", "2026-04-01", "2.0", "1.5 a week above the throughput"),
                // A work item in a near-final state is open and no longer to do: (1 + 2 + 1) in 4 weeks.
                listOf("1.1", "2", "2026-04-15", "4.0", "1.0 a week"),
                listOf("2.0", "1", "no due date", "-", "-"),
                listOf("No release", "1", "no due date", "-", "-"),
            ),
            rows(panel),
        )
        assertTrue("<td><span class=\"chip chip-error\">overdue</span></td>" in panel, panel)
        assertTrue("<td>1.5 a week <span class=\"chip chip-watch\">above the throughput</span></td>" in panel, panel)
        // The panel is under the view by release and above the settings, outside the copied list.
        assertTrue(html.indexOf("<summary>By release and theme") < html.indexOf("<summary>Capacity") && html.indexOf("<summary>Capacity") < html.indexOf("action=\"/to-do/initiatives\""))

        // No dated release: the summary says so, and the throughput is undetermined without a work item done.
        cache(planned(5, "state::ready", "2.0"))
        val undated = client.get("/to-do").bodyAsText()
        assertTrue("<summary>Capacity <span class=\"muted\">no dated release</span></summary>" in undated, undated)
        assertTrue("<p>Team throughput: undetermined, no work item has a done day yet. No end is projected.</p>" in undated, undated)
        cache(planned(2, "state::doing", "1.1", "2026-04-15"))
        assertTrue("<summary>Capacity <span class=\"muted\">1 dated release, 1 above the team throughput</span></summary>" in client.get("/to-do").bodyAsText())
        // No open item: no panel.
        cache(item(1, open = false))
        assertFalse("Capacity" in client.get("/to-do").bodyAsText())
    }

    /** work-queues R39: under the list, a folded view gives the open items by release then by leaf themes, in the order to handle them, with its own copy button. */
    @Test
    fun listsTheItemsByReleaseAndTheme() = pages { client ->
        cache(
            item(1, "state::ready", "priority::2", "theme:core", "theme:core:api", title = "Title <1>").copy(milestone = "1.1", milestoneDueDate = "2026-04-15"),
            item(2, "state::doing", "priority::1", "scope::must-have", "theme:core:api", assignee = "ana", blockedBy = "#9 #4 https://requests.example.org/issues/101")
                .copy(milestone = "1.1", milestoneDueDate = "2026-04-15"),
            item(3, "scope::optional").copy(milestone = "1.1", milestoneDueDate = "2026-04-15"),
            item(4, "state::blocked", "priority::3", "theme:reports", blockedBy = "#1").copy(milestone = "2.0"),
            item(5, "state::review", "theme:reports", "theme:core", assignee = "ben"),
            item(6, open = false).copy(milestone = "1.1"),
        )
        val html = client.get("/to-do").bodyAsText()
        assertTrue(html.indexOf("<div id=\"plan-copy\"") < html.indexOf("<summary>By release and theme"))
        assertTrue("<summary>By release and theme <span class=\"muted\">in the order to handle them: importance, release, priority, state</span></summary>" in html, html)
        assertTrue(Regex("<button type=\"button\" id=\"copy-releases\" data-done=\"Copied\" data-failed=\"Copy failed: select the list and copy it.\">Copy this view</button>").containsMatchIn(html), html)
        assertTrue("wire('copy-releases', 'release-copy', false)" in html.substringAfter("<script>"))
        val view = unlinked(html.substringAfter("<div id=\"release-copy\" style=\"").substringBefore("</details>"))
        val lines = Regex("<(p|strong|li) ?[^>]*>(?:(?!<ol|<li|<strong|<p).)*", RegexOption.DOT_MATCHES_ALL).findAll(view).map { visible(it.value) }.filter { it.isNotEmpty() }.toList()
        assertEquals(
            listOf(
                "Work items to handle, in order: as of 2026-03-18",
                // #1 unblocks #4, which unblocks the must-have #2: both take its place, before it.
                "Release 1.1, due 2026-04-15 (3 work items)",
                "Theme core:api",
                "#1 [P2] Title <1> · state::ready · unassigned",
                // The helper puts a space where a link ends.
                "#2 [P1 · must-have] Title 2 · state::doing · ana · blocked by #9 , #4 , Request #101",
                "No theme",
                "#3 [optional] Title 3 · no state · unassigned",
                "Release 2.0, no due date (1 work item)",
                "Theme reports",
                "#4 [P3] Title 4 · blocked · unassigned · blocked by #1",
                "No release (1 work item)",
                "Theme core + reports",
                "#5 Title 5 · state::review · ben",
            ),
            lines,
        )
        assertTrue("Title &lt;1&gt;" in view)
        assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\" style=\"color: $ACCENT;\">#2</a>" in view, view)
        // A blocker that the cache does not hold links to the address of the profile; a request to its own.
        assertTrue("<a href=\"https://gitlab.example.org/example-group/example-project/-/issues/9\" style=\"color: $RED;\">#9</a>" in view, view)
        assertTrue("<a href=\"https://requests.example.org/issues/101\" style=\"color: $RED;\">Request #101</a>" in view, view)
        // A mail client keeps inline styles only.
        assertFalse("class=" in view)
        assertFalse(Regex("<(p|ol|li)\\b(?![^>]*style=)[^>]*>").containsMatchIn(view), view)

        cache(item(1, open = false))
        assertFalse("release-copy" in client.get("/to-do").bodyAsText().substringBefore("<script>"))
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
