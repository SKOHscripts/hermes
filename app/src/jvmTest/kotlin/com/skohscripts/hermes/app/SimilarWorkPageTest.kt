package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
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
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val TITLE = "Keep the form when the session ends"
private const val TEXT = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."
private const val WORTH = "Of 100 known duplicates, 59 were in the first five lines of their tracker on public projects, 46 with a search of the words of the title."
private const val TITLE_WORTH = "Of 100 known duplicates, 50 were in the first five lines of their tracker on public projects when a title was all there was, 59 with a description too."
private const val SAME_WORTH = "two work items like these were the same work 23 times out of 30"

/** The search of similar work in one GitLab project, or in the two trackers of a product; nothing is recorded nor learned. */
class SimilarWorkPageTest {
    private val store = LocalStore.open(createTempDirectory("similar-work").resolve("local.db"))
    private val notice = Notice()
    private val gitLab = FakeGitLab("token")
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val shared = example - "deliveryTracker" - "requestTracker" + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))
    private val today = LocalDate.parse("2026-03-18")
    private val one = productOf(tracker("app", WRITES))
    private val two = productOf(tracker("app", WRITES), tracker("lib", WRITES))

    @AfterTest
    fun close() = store.close()

    private fun tracker(name: String, more: String = "") = """{"name": "$name", "provider": "gitlab", "apiUrl": "$API", "project": "group/$name"$more}"""

    private fun productOf(vararg trackers: String): Product = parseProduct(
        "${JsonObject(shared + ("product" to Json.parseToJsonElement("""{"trackers": ${trackers.toList() + REQUESTS}}""")))}",
    )

    private fun item(name: String, number: Long, title: String, text: String = "", created: String = "2026-03-02", closed: String? = null, milestone: String? = null) = WorkItem(
        number, title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/group/$name/-/issues/$number", text, listOf("type::bug"),
        milestone = milestone, createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" }, projectId = 1,
    )

    private fun hold(name: String, vararg items: WorkItem) {
        store.replaceProjectCache(API, "group/$name", items.toList(), emptyList())
        gitLab.addProject("group/$name", items.toList(), emptyList())
    }

    /** Two work items of one title in app, the first one closed, and what is near and far from them; the same in lib. */
    private fun holdTheWork() {
        hold(
            "app", item("app", 7, TITLE, TEXT, "2026-03-01", closed = "2026-03-05", milestone = "2.0"), item("app", 12, "[Bug] $TITLE", "$TEXT Again.", "2026-03-09"),
            item("app", 13, "The session is too short", "It ends after ten minutes."), item("app", 11, "Print the timesheet of the month", "The accountant prints it on the last day."),
        )
        hold("lib", item("lib", 3, "The form is lost after the session", TEXT), item("lib", 8, "Draw the stations on a map", "Each station has its colour and its name."))
    }

    private fun link(number: Long, subject: String, vararg items: Long) = RequestLink(number, items.toList(), subject = subject)

    private fun pages(product: Product = one, byDefault: Boolean = false, roles: RoleStore? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        val trackers = reach(product, product.trackers.map { LiveSecret("token") }, product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = byDefault) }, Stores(store, null, emptyList())) { mockClient(gitLab) }
        val first = trackers.linked
        val sync = LinkSync(first.profile, store, first.dryRun, tracker = first.tracker)
        application {
            if (roles != null) install(RoleGate) {
                this.roles = roles
            }
            val insights = Insights(trackers, store) { today }
            backlogPage(trackers, store, notice) { today }
            backlogEdit(trackers, store, notice, {}, insights.similar) { "$today" }
            categorisationPage(trackers, store, notice, {}, similar = insights.similar) { "$today" }
            linksPage(first.profile, store, notice, sync, of = first)
            productPage(trackers, store, notice, insights) { today }
            similarWorkPage(insights.similar, store, notice, sync.links, insights.today)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String) = get(path).bodyAsText()
    private suspend fun HttpClient.answer(vararg fields: Pair<String, String>, path: String = SIMILAR_PAGE, origin: String? = null): HttpResponse = post(path) {
        origin?.let { header(HttpHeaders.Origin, it) }
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun lines(html: String) = if ("id=\"similar-items\"" !in html) emptyList() else rows(html.substringAfter("id=\"similar-items\"").substringBefore("</table>")).drop(1)
    /** The lists of a product, by the tracker that each names. */
    private fun lists(html: String) = html.split("<caption>").drop(1).associate { it.substringBefore(':') to rows(it.substringBefore("</table>")).drop(1) }
    private fun answers() = store.proposalAnswers().map { "${it.one.number} ${it.said} ${it.other.number}" }

    /** machine-learning R30: before one is created, a title finds the closest work items, open, closed or both as asked, each with its state, its release, the day it was closed and how long it took, and what such lines are worth; no line claims a closeness, nor has an answer. */
    @Test
    fun findsFromATitle() = pages { client ->
        holdTheWork()
        assertTrue("href=\"/work-items/similar\">Before you create a work item, look for similar work" in client.page("/work-items"))
        assertFalse("known duplicates" in client.page(SIMILAR_PAGE))
        val html = client.page("$SIMILAR_PAGE?title=feat:+keep+the+form+of+a+session")
        val lines = lines(html)
        assertEquals(setOf("#7 $TITLE", "#12 [Bug] $TITLE"), lines.take(2).map { it[0].substringBefore(" Release") }.toSet(), html)
        assertEquals(listOf("closed", "2.0", "2026-03-05", "4 days"), lines.first { it[0].startsWith("#7") }.subList(1, 5))
        assertEquals(6, lines[0].size)
        for ((state, found) in mapOf("closed" to setOf("closed"), "open" to setOf("open"), "gone" to setOf("open", "closed"))) client.page("$SIMILAR_PAGE?title=keep+the+form+of+a+session&state=$state").let { page ->
            assertEquals(found, lines(page).map { it[1] }.toSet(), state)
            // What was measured is a list of both.
            assertEquals(found.size == 2, TITLE_WORTH in visible(page), state)
        }
        assertTrue(TITLE_WORTH in visible(html) && WORTH !in visible(html), visible(html))
        assertTrue("No work item is close to it." in client.page("$SIMILAR_PAGE?title=giraffe"))
        assertTrue("No work item of the product is named 99." in client.page("$SIMILAR_PAGE?item=99"))
    }

    /** machine-learning R30: beside a work item, "Link" writes "relates to" in its tracker once, and is held back by a dry run; a form of another site, or about a work item that is not there, changes nothing. */
    @Test
    fun linksInTheTracker() {
        holdTheWork()
        pages(byDefault = true) { client ->
            client.answer("item" to "12", "item" to "13", "answer" to "link")
            assertEquals("Dry run, nothing was sent. #12, #13: would be written in the tracker.", noticeOf(client.page(SIMILAR_PAGE)))
            assertEquals(0 to emptyList(), gitLab.writeAttempts to answers())
        }
        pages { client ->
            val html = client.page("$SIMILAR_PAGE?item=%2312")
            assertTrue(WORTH in visible(html), visible(html))
            assertEquals(listOf("#7", "#13"), lines(html).map { it[0].substringBefore(' ') }.take(2))
            assertTrue(lines(html).all { it.last() == "Link" } && "aria-label=\"Link #12 and #13\"" in html, html)
            assertEquals(HttpStatusCode.Forbidden, client.answer("item" to "12", "item" to "13", "answer" to "link", origin = "https://other.example").status)
            client.answer("item" to "12", "item" to "99", "answer" to "link")
            assertEquals("failed: This is not proposed any more: nothing was changed.", noticeOf(client.page(SIMILAR_PAGE)))
            assertEquals(HttpStatusCode.NotFound, client.answer("item" to "12", "answer" to "link").status)
            assertEquals(0, gitLab.writeAttempts)
            assertEquals("$SIMILAR_PAGE?item=%2312", client.answer("item" to "#12", "item" to "#13", "answer" to "link").headers[HttpHeaders.Location])
            assertEquals("#12, #13: written in the tracker.", noticeOf(client.page(SIMILAR_PAGE)))
            assertEquals(1, gitLab.writeAttempts)
            client.answer("item" to "12", "item" to "13", "answer" to "link")
            assertEquals("#12, #13: already written in the tracker.", noticeOf(client.page(SIMILAR_PAGE)))
            assertEquals(1, gitLab.writeAttempts)
        }
    }

    /** machine-learning R30: in a product, each tracker has its list, that of the work item first, or those alone that the filter keeps; a line of another tracker leads to the page that says what the two are, and an answer about one tracker is none of the product's. */
    @Test
    fun findsInTheProduct() = pages(two) { client ->
        holdTheWork()
        val html = client.page("$SIMILAR_PAGE?item=app%2312")
        assertEquals(listOf("app", "lib"), lists(html).keys.toList())
        assertEquals(listOf("app#7 Link", "app#13 Link", "lib#3 Link Say what the two are"), lists(html).values.flatten().map { "${it[0].substringBefore(' ')} ${it.last()}" })
        assertTrue(WORTH in visible(html) && "nothing says that they are linked" in visible(html), visible(html))
        assertTrue("href=\"/product/closest?item=app%2312&amp;with=lib%233\"" in html, html)
        assertEquals(listOf("lib#3"), lines(client.page("$SIMILAR_PAGE?item=app%2312&tracker=lib")).map { it[0].substringBefore(' ') })
        assertEquals("/work-items/app/12/edit", client.answer("item" to "app#12", "item" to "app#7", "answer" to "refuse", "from" to "item").headers[HttpHeaders.Location])
        assertEquals(listOf("12 REFUSED 7"), answers())
        assertFalse("Answers given" in visible(client.page("/product")))
    }

    /** machine-learning R30: a tracker that is there for its links alone is searched as one that the page "Work items" lists; one that has neither is not. */
    @Test
    fun searchesATrackerOfTheLinksAlone() {
        holdTheWork()
        for ((parts, found) in mapOf("links" to listOf("lib#3"), "report" to null)) pages(productOf(tracker("app"), tracker("lib", """, "parts": ["$parts"]"""))) { client ->
            assertEquals(found, lists(client.page("$SIMILAR_PAGE?item=app%2312"))["lib"]?.map { it[0].substringBefore(' ') }, parts)
        }
    }

    /** machine-learning R30: the form of the later work item and its row in "Categorise" say that it has the title of an older one; "Not the same" is remembered, and taken back on the form; "Link" writes the link, and the line goes too. */
    @Test
    fun saysTheSameTitle() = pages { client ->
        holdTheWork()
        val said = "Same title as #7 closed"
        for (path in listOf("/work-items/12/edit", "/categorisation?days=30")) visible(client.page(path)).let { assertTrue("$said Link Not the same" in it && SAME_WORTH in it, it) }
        for (path in listOf("/work-items/13/edit", "/work-items/7/edit")) assertFalse("Same title" in client.page(path), path)
        assertTrue("href=\"/work-items/similar?item=%2312\"" in client.page("/work-items/12/edit"))
        val pair = arrayOf("item" to "#12", "item" to "#7")
        // Its filters come back, and no address of the form's choice.
        assertEquals("/categorisation?days=30", client.answer(*pair, "answer" to "refuse", "from" to "categorisation", "back" to "days=30&next=https://other.example").headers[HttpHeaders.Location])
        assertEquals("#12, #7: not the same work, HERMES says it no more. The form of #12 takes this back.", noticeOf(client.page("/categorisation")))
        hold("app", *store.workItems(API, "group/app").map { it.copy(updatedAt = "2026-03-17T08:00:00Z") }.toTypedArray())
        assertFalse("Same title" in client.page("/categorisation"))
        visible(client.page("/work-items/12/edit")).let { assertTrue("You said that it is not the same work as #7 . Take back" in it && SAME_WORTH !in it, it) }
        client.answer(*pair, "answer" to "back", "from" to "item")
        assertTrue(said in visible(client.page("/categorisation")))
        client.answer("item" to "#12", "item" to "#13", "answer" to "refuse")
        assertEquals(emptyList(), answers())
        client.answer(*pair, "answer" to "link", "from" to "item")
        assertEquals(listOf("12 RELATED 7"), answers())
        assertFalse("Same title" in client.page("/work-items/12/edit"))
        assertEquals(1, gitLab.writeAttempts)
    }

    /** machine-learning R30: a page waits for 1,000 work items at most; of more, it says that they are being compared, then what was read last, until the background has read them again. */
    @Test
    fun leavesManyToTheBackground() = testApplication {
        val many = (1L..1_001L).map { item("app", it, "Work ${it}x of the week") }
        hold("app", *many.toTypedArray())
        val trackers = reach(one, listOf(LiveSecret("token")), listOf(DryRun(store, one.trackers.single().deliveryTracker, byDefault = false)), Stores(store, null, emptyList())) { mockClient(gitLab) }
        val similar = SimilarWorks(trackers, store) { today }
        application { similarWorkPage(similar, store, notice, LinkStore(store, trackers.single().profile.deliveryTracker)) { today } }
        assertTrue("HERMES is comparing the texts" in client.get("$SIMILAR_PAGE?title=week").bodyAsText())
        val read = similar.read()
        assertEquals(1, lines(client.get("$SIMILAR_PAGE?title=7x").bodyAsText()).size)
        hold("app", *many.dropLast(1).toTypedArray())
        assertSame(read, similar.now())
        // A state is no text: what the texts gave serves again.
        hold("app", *many.map { it.copy(state = WorkItemState.CLOSED) }.toTypedArray())
        similar.read()!!.let { assertTrue(it.texts === read!!.texts && it.items.values.all { item -> item.state == WorkItemState.CLOSED }) }
        hold("app", *many.dropLast(1).toTypedArray())
        assertEquals(1_000, similar.read()!!.items.size)
    }

    /** machine-learning R31: a request that has a subject and no work item leads to the same search in the tracker of the page "Links"; "Link" records the link and keeps the work items that the request has. */
    @Test
    fun linksARequest() = pages(two) { client ->
        holdTheWork()
        store.saveSetting(API, "group/app", "links", Json.encodeToString(listOf(link(301, "The form is lost with the session"), link(302, "Nothing yet", 11), link(303, ""))))
        val links = client.page("/links")
        assertEquals(listOf("301"), Regex("href=\"/work-items/similar\\?request=(\\d+)\"").findAll(links).map { it.groupValues[1] }.toList())
        val html = client.page("$SIMILAR_PAGE?request=301")
        assertTrue("Request #301: The form is lost with the session" in visible(html) && TITLE_WORTH in visible(html), visible(html))
        assertTrue(lines(html).size >= 2 && lines(html).all { it[0].startsWith("app#") && it.last() == "Link" }, "${lines(html)}")
        assertTrue("action=\"/links/301\"" in html && "name=\"workItems\" value=\"12\"" in html, html)
        client.answer("workItems" to "12", path = "/links/301")
        assertTrue("name=\"workItems\" value=\"12, 7\"" in client.page("$SIMILAR_PAGE?request=301"))
        assertFalse("similar?request=" in client.page("/links"))
        for (unknown in listOf("303", "304")) assertTrue("HERMES knows no subject for the request $unknown." in client.page("$SIMILAR_PAGE?request=$unknown"))
    }

    /** machine-learning R30: who reads the work items searches them; the forms are for who writes what they change; a shared view neither opens nor names the page; a tracker that HERMES only reads gets no "Link". */
    @Test
    fun opensToWhoMayRead() {
        holdTheWork()
        store.saveSetting(API, "group/app", "links", Json.encodeToString(listOf(link(301, "The form is lost with the session"))))
        val roles = RoleStore(store, rounds = 1)
        fun role(name: String, vararg rights: Permission) = name to roles.role(rights.toList(), name)
        roles.save(mapOf(role("Admin", *Permission.entries.toTypedArray()), "Reader" to roles.role(READER, "Reader"), role("Links", Permission.LINKS_READ, Permission.LINKS_WRITE), role("Delivery", Permission.DELIVERY_READ)))
        pages(roles = roles) { client ->
            suspend fun read(path: String, role: String) = client.get(path) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }
            assertFalse("method=\"post\"" in read("$SIMILAR_PAGE?item=12", "Reader").bodyAsText().substringAfter("<main"))
            for (path in listOf("/categorisation", "/work-items/12/edit")) visible(read(path, "Reader").bodyAsText()).let { assertTrue("Same title as #7" in it && "Not the same" !in it, it) }
            assertEquals(HttpStatusCode.Forbidden, read(SIMILAR_PAGE, "Links").status)
            assertFalse(SIMILAR_PAGE in read("/links", "Links").bodyAsText())
            assertTrue("knows no subject" in read("$SIMILAR_PAGE?request=301", "Delivery").bodyAsText())
            assertFalse("/links/301" in read("$SIMILAR_PAGE?request=301", "Reader").bodyAsText())
        }
        assertFalse(sharedOpens(io.ktor.http.HttpMethod.Get, SIMILAR_PAGE))
        pages(productOf(tracker("app"))) { client ->
            assertTrue(SIMILAR_PAGE in client.page("/work-items"))
            client.page("$SIMILAR_PAGE?item=12").let { assertTrue(lines(it).isNotEmpty() && "aria-label=\"Link" !in it, it) }
            visible(client.page("/categorisation")).let { assertTrue("Same title as #7 closed Not the same" in it, it) }
            // Its work items have no form: the row takes the answer back.
            client.answer("item" to "#12", "item" to "#7", "answer" to "refuse", "from" to "categorisation")
            visible(client.page("/categorisation")).let { assertTrue("“Take back”, in the row, takes this back." in it && "You said that it is not the same work as #7 . Take back" in it && SAME_WORTH !in it, it) }
            client.answer("item" to "#12", "item" to "#7", "answer" to "back", "from" to "categorisation")
            assertTrue("Same title as #7 closed Not the same" in visible(client.page("/categorisation")))
        }
    }

    private companion object {
        const val WRITES = """, "access": "write""""
        const val REQUESTS = """{"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
    }
}
