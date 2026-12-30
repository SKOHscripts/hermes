package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.core.roles.Permission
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
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a person takes in "To do" from a tracker that is not in it (work-queues R43): app is there whole; lib, which HERMES writes to, and desk, which it reads, are not. */
class TakenTest {
    private val store = LocalStore.open(createTempDirectory("taken").resolve("local.db"))
    private val notice = Notice()
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val shared = example - "deliveryTracker" - "requestTracker" + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))
    private val names = listOf("app", "lib", "desk")
    private val fakes = names.associateWith { FakeGitLab("token") }
    private var today = LocalDate.parse("2026-03-18")
    private val app = tracker("app", """, "access": "write"""")
    private val lib = tracker("lib", """, "access": "write", "parts": ["backlog", "releases"]""")
    private val desk = tracker("desk", """, "parts": ["links"]""")

    init {
        hold("app", item("app", 1, "Draw the map", "state::doing", "priority::1"), item("app", 2, "Search a station", "state::ready", "priority::2"), item("app", 3, "Print the timesheet", "state::ready", "priority::3"))
        hold("lib", item("lib", 12, "Export the report"), item("lib", 13, "Import the report", "state::doing"), item("lib", 14, "Export the old report", open = false))
        hold("desk", item("desk", 12, "The export is slow", "state::blocked", text = blockedBy(at("desk", 13), at("desk", 14))), item("desk", 13, "Move the server"), item("desk", 14, "Buy a server", open = false))
    }

    @AfterTest
    fun close() = store.close()

    private fun tracker(name: String, more: String) = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$name.example.org/api/v4", "project": "group/$name"$more}"""

    private fun productOf(vararg trackers: String): Product = parseProduct("${JsonObject(shared + ("product" to Json.parseToJsonElement("""{"trackers": ${trackers.toList() + REQUESTS}}""")))}")

    private fun at(name: String, number: Long) = "https://$name.example.org/group/$name/-/issues/$number"

    private fun blockedBy(vararg blockers: String) = "Goal\n\n## Blocked by\n\n${blockers.joinToString("\n")}\n"

    private fun item(name: String, number: Long, title: String, vararg labels: String, text: String = "", open: Boolean = true) =
        WorkItem(number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number), text, labels.toList(), createdAt = "2026-03-02T08:00:00Z", projectId = 1)

    private fun hold(name: String, vararg items: WorkItem) {
        store.replaceProjectCache("https://$name.example.org/api/v4", "group/$name", items.toList(), emptyList())
        fakes.getValue(name).addProject("group/$name", items.toList(), emptyList())
    }

    private fun pages(product: Product = productOf(app, lib, desk), roles: RoleStore? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        val trackers = reach(product, product.read.map { LiveSecret("token") }, product.read.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, null, emptyList())) {
            mockClient(fakes[it.substringAfter("//").substringBefore('.')] ?: FakeGitLab("token"))
        }
        application {
            if (roles != null) install(RoleGate) { this.roles = roles }
            val insights = Insights(trackers, store) { today }
            val desk = trackers.last { !it.profile.deliveryTracker.followed }
            val sync = LinkSync(desk.profile, store, desk.dryRun, tracker = desk.tracker)
            homePage({ installation() }, notice, today = Today(trackers, store, sync, insights, {}) { today })
            backlogPage(trackers, store, notice, product.without(Part.BACKLOG)) { today }
            backlogEdit(trackers, store, notice, {}, insights.similar) { "$today" }
            linksPage(desk.profile, store, notice, sync, of = desk, desk = trackers.firstOrNull { it.name == "lib" })
            similarWorkPage(insights.similar, store, notice, sync.links, insights.today)
            productPage(trackers, store, notice, insights) { today }
            insightsPage(insights, store, notice, product.without(Part.BACKLOG))
            toDoPage(trackers, store, notice, product.without(Part.QUEUES)) { today }
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String = "/to-do", cookie: String = "") = get(path) { header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    private suspend fun HttpClient.send(vararg fields: Pair<String, String>, cookie: String = "", origin: String? = null): HttpResponse = post(TAKEN_PAGE) {
        header(HttpHeaders.Cookie, cookie)
        origin?.let { header(HttpHeaders.Origin, it) }
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.take(item: String) = send("item" to item, "answer" to "take")

    /** What the two buttons copy. */
    private fun copied(html: String) = html.substringAfter("<div id=\"plan-copy\"").substringBefore("<details")

    /** The lines of the queues, the reference and the title of each. */
    private fun lines(html: String) = rows(copied(html).substringBefore("id=\"waiting\"")).filter { '#' in it[0] }.map { it[0] to it[1] }

    private fun panel(html: String) = visible(html.substringAfter("<details class=\"fold\" id=\"taken\">").substringBefore("</details>"))

    private val note = "HERMES alone knows that these work items are here: nothing changes in their tracker. Each one leaves this list by itself once it is closed."

    /** backlog R24: the long list of a tracker that somebody picked is cut in pages too, without a word of a selection that it does not have, and "Put in “To do”" comes back to its page. */
    @Test
    fun comesBackToThePageOfALongList() {
        hold("desk", *(1L..130L).map { item("desk", it, "Request $it") }.toTypedArray())
        pages { client ->
            val html = client.page("/work-items?tracker=desk&page=2")
            assertEquals((101L..130L).map { "desk#$it" }, rows(html.substringAfter("<caption>")).drop(1).map { it[0] })
            assertTrue("<a href=\"/work-items?tracker=desk&amp;page=2#list\" aria-current=\"page\">Page 2 of 2</a>" in html, html)
            for (part in listOf("select-list", "select-all", "on this page")) assertFalse(part in html, part)
            assertTrue("name=\"back\" value=\"/work-items?tracker=desk&amp;page=2\"" in html, html)
            assertEquals("/work-items?tracker=desk&page=2", client.send("item" to "desk#110", "answer" to "take", "back" to "/work-items?tracker=desk&page=2").headers[HttpHeaders.Location])
        }
    }

    /** work-queues R43: a work item taken from its form is in the list with the others, in its place, with the day it was; its tracker is in the filter, and has neither capacity nor settings there; given back, the page is what it was. Nothing is written in a tracker. */
    @Test
    fun takesOneWorkItemOfAnotherTracker() = pages { client ->
        val before = client.page()
        assertEquals(listOf("app#1" to "Draw the map", "app#2" to "Search a station", "app#3" to "Print the timesheet"), lines(before))
        assertEquals("Taken from another tracker nothing is taken $note Work item Put in “To do”", panel(before))
        assertTrue("Not in this page, by the profile: lib, desk, requests." in visible(before), visible(before))

        val form = client.page("/work-items/lib/12/edit?from=insights")
        assertTrue("aria-label=\"Put in “To do”: lib#12\"" in form && "name=\"back\" value=\"/work-items/lib/12/edit?from=insights\"" in form, form)
        assertFalse("Put in “To do”" in client.page("/work-items/app/2/edit") || "Put in “To do”" in client.page("/work-items/lib/14/edit"), "neither one that is there nor a closed one")
        val taken = client.send("item" to "lib#12", "answer" to "take", "back" to "/work-items/lib/12/edit?from=insights")
        assertEquals(HttpStatusCode.SeeOther to "/work-items/lib/12/edit?from=insights", taken.status to taken.headers[HttpHeaders.Location])
        val after = client.page("/work-items/lib/12/edit?from=insights")
        assertTrue("<a href=\"/to-do#taken\">in “To do”</a>" in after && "Put in “To do”" !in after && "lib#12 is in “To do”." in visible(after), after)

        val html = client.page()
        assertEquals(listOf("app#1" to "Draw the map", "app#2" to "Search a station", "app#3" to "Print the timesheet", "lib#12" to "Export the report taken on 2026-03-18"), lines(html))
        assertTrue("Of lib, this list has only the work items that a person took, all of them, whatever the limit." in visible(copied(html)) && "One list for" !in visible(html), visible(html))
        assertEquals("Taken from another tracker 1 work item Work item Taken Answer lib#12 Export the report Taken on 2026-03-18 Give back $note Work item Put in “To do”", panel(html))
        assertTrue("Not in this page, by the profile: desk, requests." in visible(html) && "Tracker: all app lib" in visible(html), visible(html))
        // The pace and the settings are those of the team: the page has them for app alone, as before.
        for (id in listOf("capacity", "to-do-settings")) {
            fun part(page: String) = page.substringAfter("id=\"$id\"").substringBefore("</details>").replace("known-themes-app", "")
            assertEquals(visible(part(before)), visible(part(html)))
        }
        assertFalse("/to-do/limit/lib" in html, html)
        assertEquals(listOf("lib#12"), lines(client.page("/to-do?tracker=lib")).map { it.first })
        assertTrue("lib" in visible(html.substringAfter("<div id=\"release-copy\"").substringBefore("</details>")), html)

        // Taken again another day, it stays as it was; and one that has a state goes to its queue.
        today = today.plusDays(1)
        client.take("lib#12")
        client.take(" lib#13 ")
        assertEquals(listOf("app#1", "lib#13", "app#2", "app#3", "lib#12"), lines(client.page()).map { it.first })
        assertTrue("Export the report taken on 2026-03-18" in visible(client.page()))

        for (one in listOf("lib#12", "lib#13")) client.send("item" to "https://lib.example.org/api/v4 group/$one".replace("group/lib#", "group/lib#"), "answer" to "back")
        assertEquals(emptyList(), store.takenItems())
        assertEquals(copied(before).replace("2026-03-18", ""), copied(client.page()).replace("2026-03-19", ""))
        assertEquals(listOf(0, 0, 0), names.map { fakes.getValue(it).writeAttempts })
    }

    /** work-queues R43: one that waits for an open work item of its tracker waits here too, by its reference; the ones that it waits for and are closed are lifted. */
    @Test
    fun waitsForItsOwnTracker() = pages { client ->
        client.take("desk#12")
        val waiting = visible(copied(client.page()).substringAfter("id=\"waiting\""))
        assertTrue("desk#13" in waiting && "desk#12 The export is slow" in waiting && "desk#14" !in waiting, waiting)
        hold("desk", item("desk", 12, "The export is slow", "state::blocked", text = blockedBy(at("desk", 14))), item("desk", 14, "Buy a server", open = false))
        val html = client.page()
        assertTrue("Blocked state without blocker (1): desk#12" in visible(copied(html)), visible(copied(html)))
    }

    /**
     * work-queues R27, R28: once a refresh found it in a text, a request that HERMES read whole has its name, its title and its own address in the waiting list and beside a line, in the copies too, and
     * blocks no more once it is closed. One that it did not read keeps its number alone, and so do all of them while their tracker is not read whole.
     */
    @Test
    fun namesTheRequestsThatAreReadWhole() {
        fun request(number: Long, title: String, open: Boolean = true) = WorkItem(number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://requests.example.org/issues/$number?own", createdAt = "2026-03-02T08:00:00Z", projectId = 7)
        fun waitsFor(vararg requests: Int) = "Goal\n\n## Blocked by\n\n| Blocker | Source | Version | Status | Blocking |\n|---|---|---|---|---|\n" + requests.joinToString("\n") { "| [#$it](https://requests.example.org/issues/$it) | Request | - | open | **blocking** |" }
        store.replaceProjectCache("https://requests.example.org", "example", listOf(request(101, "Open the <port>"), request(102, "Order a server", open = false)), emptyList())
        hold("app", item("app", 1, "Draw the map", "state::blocked", text = waitsFor(101)), item("app", 2, "Search a station", "state::ready", text = waitsFor(102, 103)))
        // What a refresh keeps of these sections (product R77).
        store.replaceItemLinks("https://app.example.org/api/v4", "group/app", listOf(1L to 101, 2L to 102, 2L to 103).map { (item, request) -> ItemLink(item, LinkKind.MENTION, "https://requests.example.org/issues/$request") })
        fun product(requests: String) = parseProduct("${JsonObject(shared + ("product" to Json.parseToJsonElement("""{"trackers": [$app, $requests]}""")))}")
        pages(product(REQUESTS.replace("\"role\"", "\"history\": true, \"parts\": [\"links\"], \"role\""))) { client ->
            val html = client.page()
            assertTrue("requests#101 Open the <port> app#1 Draw the map" in visible(html.substringAfter("id=\"waiting\"")), visible(html))
            assertTrue("href=\"https://requests.example.org/issues/101?own\"" in html && "Open the &lt;port&gt;" in html, html)
            assertTrue("blocked by Request #103" in visible(copied(html)) && "102" !in copied(html), visible(copied(html)))
        }
        pages(product(REQUESTS)) { client ->
            val html = client.page()
            assertTrue("Request #101 #1 Draw the map" in visible(html.substringAfter("id=\"waiting\"")) && "Open the" !in html, visible(html))
        }
    }

    /** work-queues R43: the page "Links", the search of similar work and the closest work items have the button beside each open work item of a tracker that is not in "To do", even one that HERMES only reads, and not beside the others. */
    @Test
    fun offersItWhereItIsNamed() {
        store.saveSetting("https://desk.example.org/api/v4", "group/desk", "links", """[{"request": 7, "workItems": [12, 14], "subject": "The export"}]""")
        fun offered(html: String) = Regex("aria-label=\"Put in “To do”: ([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList()
        pages { client ->
            for (path in listOf("/links", "/links?view=work-items")) assertEquals(listOf("desk#12"), offered(client.page(path)), path)
            val near = client.page("$SIMILAR_PAGE?title=Export+the+report")
            assertEquals(setOf("lib#12", "lib#13"), offered(near).filter { it.startsWith("lib") }.toSet(), near)
            client.take("desk#12")
            assertTrue("in “To do”" in visible(client.page("/links")) && offered(client.page("/links")).isEmpty(), client.page("/links"))
        }
    }

    /**
     * work-queues R43: "Links" has the button beside each request too, in both views, when HERMES reads their tracker whole and it is not in "To do": not beside one that is closed, in the cache or by
     * its last synchronisation, nor beside one that the last refresh did not read.
     */
    @Test
    fun offersTheRequestsOfTheLinks() {
        store.saveSetting(
            "https://desk.example.org/api/v4", "group/desk", "links",
            """[{"request": 12, "workItems": [13]}, {"request": 13, "workItems": [14], "closedAt": "2026-03-10T08:00:00Z"}, {"request": 14, "workItems": [14]}, {"request": 99, "workItems": [14]}]""",
        )
        fun offered(html: String) = Regex("aria-label=\"Put in “To do”: ([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList()
        pages { client ->
            assertEquals(listOf("lib#12", "desk#13"), offered(client.page("/links")))
            // Their whole list is on the page of the work items (product R48).
            assertTrue("<a href=\"/work-items?tracker=lib\">See all the open requests of lib</a>" in client.page("/links"), client.page("/links"))
            assertEquals(setOf("lib#12", "desk#13"), offered(client.page("/links?view=work-items")).toSet())
            client.take("lib#12")
            assertEquals(listOf("desk#13"), offered(client.page("/links")))
            assertTrue("lib#12 Export the report" in panel(client.page()), panel(client.page()))
        }
        pages(productOf(app, lib.replace(""""backlog", """, """"backlog", "queues", """), desk)) { client -> assertEquals(listOf("desk#13"), offered(client.page("/links"))) }
    }

    /** work-queues R43: a number alone is that of the one tracker outside "To do" that has it open; of several, or of none, the notice says what to write. A name that is no open work item there is refused with its name, an address of another site takes nobody there, and a form of another site is refused. */
    @Test
    fun refusesWhatItCannotTake() = pages { client ->
        for (wrong in listOf("lib#99", "lib#14", "app#2", "99", "14", "other#1", "")) {
            assertEquals("/to-do#taken", client.take(wrong).headers[HttpHeaders.Location])
            val said = visible(client.page())
            assertTrue("HERMES knows no open work item $wrong outside “To do”.".replace("  ", " ") in said, wrong)
            assertEquals("lib" !in wrong, "outside “To do”. Write its tracker and its number, as lib#12 or desk#12." in said, said)
        }
        client.take("12")
        assertTrue("Several trackers have an open work item 12. Write the one that you want: lib#12 or desk#12." in visible(client.page()))
        assertEquals(emptyList(), store.takenItems())
        // Closed in lib, or known there alone: one tracker has it open.
        hold("lib", item("lib", 12, "Export the report"), item("lib", 13, "Import the report", open = false), item("lib", 15, "Sign the report"))
        for ((typed, name) in listOf("13" to "desk#13", " #15 " to "lib#15")) {
            client.take(typed)
            assertTrue("$name is in “To do”." in visible(client.page()), name)
            store.giveBack(store.takenItems().single().item)
        }
        for (address in listOf("https://other.example.org/", "//other.example.org/", "/\\other.example.org")) assertEquals("/to-do#taken", client.send("item" to "lib#12", "answer" to "take", "back" to address).headers[HttpHeaders.Location])
        assertEquals(HttpStatusCode.Forbidden, client.send("item" to "lib#13", "answer" to "take", origin = "https://other.example.org").status)
        assertEquals(listOf("lib#12"), store.takenItems().map { "${it.tracker}#${it.item.number}" })
    }

    /** work-queues R43: once closed it has left the list, said once to who may write, and open again it does not come back; one that is gone, that moved or whose tracker is no longer read is said until somebody presses "Do not say it again". */
    @Test
    fun saysWhatLeftTheList() {
        pages { client ->
            for (one in listOf("lib#12", "lib#13", "desk#13")) client.take(one)
            client.page()
            hold("lib", item("lib", 12, "Export the report", open = false))
            val html = client.page()
            assertTrue("lib#12 “Export the report”, taken on 2026-03-18, is closed: it has left this list." in visible(html), visible(html))
            val gone = "lib#13 “Import the report”, taken on 2026-03-18, is no longer in its tracker: it has left this list. Do not say it again"
            assertTrue(gone in visible(html), visible(html))
            assertEquals(listOf("app#1", "app#2", "app#3", "desk#13"), lines(html).map { it.first })
            val next = visible(client.page())
            assertTrue("is closed: it has" !in next && gone in next, next)
            hold("lib", item("lib", 12, "Export the report"))
            assertFalse("lib#12" in copied(client.page()))
            client.send("item" to "https://lib.example.org/api/v4 group/lib#13", "answer" to "back")
            assertFalse("is no longer" in visible(client.page()))
        }
        pages(productOf(app, lib)) { client ->
            assertTrue("desk#13 “Move the server”, taken on 2026-03-18, is of a tracker that HERMES no longer reads: it has left this list. Do not say it again" in visible(client.page()), visible(client.page()))
        }
        // In "To do" whole, it is there as the others are, and nothing is said of it.
        pages(productOf(app, lib, tracker("desk", ""))) { client ->
            assertTrue("desk#13 Move the server" in visible(copied(client.page())) && "taken on" !in visible(client.page()), visible(client.page()))
        }
    }

    /** work-queues R43: who may not write reads who took it, without a button, and does not end what is said once; the role that takes is named. */
    @Test
    fun asksForTheRightToWrite() {
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("lead" to roles.role(Permission.entries, "lead"), "Reader" to roles.role(READER, "Reader")))
        val (lead, reader) = listOf("lead", "Reader").map { "$SESSION_COOKIE=${roles.cookie(it)}" }
        pages(roles = roles) { client ->
            assertEquals(HttpStatusCode.Forbidden, client.send("item" to "lib#12", "answer" to "take", cookie = reader).status)
            assertEquals(HttpStatusCode.SeeOther, client.send("item" to "lib#12", "answer" to "take", cookie = lead).status)
            val read = client.page(cookie = reader)
            assertTrue("Export the report taken on 2026-03-18 by lead" in visible(copied(read)), visible(read))
            assertFalse("Give back" in read || "Put in “To do”" in read, read)
            hold("lib", item("lib", 12, "Export the report", open = false))
            for (cookie in listOf(reader, reader, lead)) assertTrue("taken on 2026-03-18 by lead, is closed" in visible(client.page(cookie = cookie)))
            assertFalse("is closed: it has" in visible(client.page(cookie = lead)))
        }
    }

    /** work-queues R43: the home page counts it with the others, and "What HERMES sees" (insights R15) reads it: one that holds three work items is pointed out, unless it waits for one that nobody took. */
    @Test
    fun isCountedWhereToDoIs() {
        hold("app", *(1L..3L).map { item("app", it, "Item $it", "state::blocked", text = blockedBy(at("desk", 13))) }.toTypedArray(), item("app", 4, "Item 4", "state::ready"))
        pages { client ->
            suspend fun toStart() = Regex("(?s)href=\"/to-do#queue-next-to-start\".*?class=\"figure[^\"]*\">(\\d+)<").find(client.page("/"))?.groupValues?.get(1)
            assertEquals("1", toStart())
            assertFalse("desk#13" in visible(client.page("/insights")), visible(client.page("/insights")))
            client.take("desk#13")
            // The three that wait for it come after it.
            assertEquals("2", toStart())
            assertTrue("desk#13 Move the server" in visible(client.page("/insights")), visible(client.page("/insights")))
            assertEquals(listOf("desk#13", "app#4", "app#1", "app#2", "app#3"), lines(client.page()).map { it.first })
            hold("desk", item("desk", 13, "Move the server", text = blockedBy(at("desk", 15))), item("desk", 15, "Wait for the supplier"))
            assertFalse("desk#13 Move the server" in visible(client.page("/insights")), visible(client.page("/insights")))
        }
    }

    private companion object {
        const val REQUESTS = """{"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
    }
}
