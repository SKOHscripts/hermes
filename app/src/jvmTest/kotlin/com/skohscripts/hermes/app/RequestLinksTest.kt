package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.RedmineIssue
import com.skohscripts.hermes.conformance.RedmineRelation
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.learning.comparedText
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val GITLAB = "https://gitlab.example.org/api/v4"
private const val REDMINE = "https://desk.example.org"
private const val TITLE = "Keep the form when the session ends"
private const val TEXT = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."

/** The links between the work items of a GitLab, app, and the requests of a Redmine followed with its history, desk; synthetic trackers only. */
class RequestLinksTest {
    private val opened = mutableListOf<LocalStore>()

    @AfterTest
    fun close() = opened.forEach { it.close() }

    /** app and desk, over synthetic servers of their own; the [access] is that of desk, and [dry] says whether the dry run of app is on; without [history], HERMES reads the requests one at a time. */
    private inner class World(access: String = "write", dry: Boolean = false, history: Boolean = true, section: Boolean = false) {
        val store = LocalStore.open(createTempDirectory("requests").resolve("local.db")).also { opened += it }
        val notice = Notice()
        val gitLab = FakeGitLab("token")
        val desk = FakeRedmine("key").apply { addProject("desk", 7) }
        val today: LocalDate = LocalDate.parse("2026-03-18")
        private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        private val steering = if (section) """, "steeringSection": {"markers": {"start": "<!-- P -->", "end": "<!-- /P -->"}, "finishedStatuses": ["Closed"]}""" else ""
        val product = parseProduct(
            "${JsonObject(example - "deliveryTracker" - "requestTracker" + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress" - "requestAddress")) + ("product" to Json.parseToJsonElement(
                """{"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "$GITLAB", "project": "group/app", "access": "write"},
                    {"name": "lib", "provider": "gitlab", "apiUrl": "$GITLAB", "project": "group/lib", "access": "read"},
                    {"name": "desk", "provider": "redmine", "role": "requests", "apiUrl": "$REDMINE", "project": "desk", "access": "$access", "history": $history, "context": {"solvableStatuses": ["Closed"]$steering}}]}""",
            )))}",
        )
        private val own = product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }
        private val ofDesk = requestDryRun(product.requestTrackers.single(), access == "write", store, own.first(), forced = false, byDefault = dry)
        val reached = reach(product, listOf("token", "token", "key").take(product.read.size).map { LiveSecret(it) }, own + product.followed.map { ofDesk }, Stores(store, null, emptyList())) { api ->
            HttpClient(MockEngine { request ->
                val (method, path, query) = Triple(request.method.value, request.url.encodedPath, request.url.parameters.names().associateWith { request.url.parameters[it]!! })
                val body = (request.body as? TextContent)?.text
                val answer = if (api == REDMINE) desk.handle(method, path, query, request.headers["X-Redmine-API-Key"], body) else gitLab.handle(method, path, query, request.headers["PRIVATE-TOKEN"], body)
                respond(answer.body, HttpStatusCode.fromValue(answer.status), headersOf(*answer.headers.map { (name, value) -> name to listOf(value) }.toTypedArray()))
            })
        }

        /** Puts app#12, with that [text], lib#5 and the requests in their trackers, and reads them. */
        fun hold(text: String = TEXT, vararg requests: RedmineIssue) {
            fun item(name: String, number: Long, title: String, text: String) = WorkItem(number, title, WorkItemState.OPEN, "https://gitlab.example.org/group/$name/-/issues/$number", text, createdAt = "2026-03-02T08:00:00Z", projectId = 1)
            gitLab.addProject("group/app", listOf(item("app", 11, "Print the timesheet of the month", "The accountant prints it on the last day."), item("app", 12, TITLE, text)), emptyList())
            gitLab.addProject("group/lib", listOf(item("lib", 5, "Draw the stations on a map", "Each station has its colour.")), emptyList())
            for (one in requests) desk.put(one)
            read()
        }

        fun read() = runBlocking {
            for (one in reached.filter { it.tracker.pages != null }) readWhole(one.tracker.pages!!, store, one.profile.deliveryTracker) {}
            refreshProduct(reached, store).forEach { assertEquals(null, it.error?.message) }
        }

        fun text(): String = gitLab.workItem("group/app", 12).description
        fun writes() = gitLab.writes.size + desk.writeAttempts
        fun backups(tracker: Int, item: String) = reached[tracker].profile.deliveryTracker.let { store.descriptionBackups(it.apiUrl, it.project, item).map { copy -> copy.text } }

        fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
            application {
                val insights = Insights(reached, store) { today }
                backlogPage(reached, store, notice) { today }
                backlogEdit(reached, store, notice, {})
                productPage(reached, store, notice, insights) { today }
                val first = reached.linked
                similarWorkPage(SimilarWorks(reached, store) { today }, store, notice, LinkStore(store, first.profile.deliveryTracker)) { today }
                syncPage(reached, store, notice, LinkSync(first.profile, store, first.dryRun, null, {}, first.tracker, Journal(store, first.profile), tracking = first::tracking), {})
            }
            check(createClient { followRedirects = false })
        }
    }

    /** An issue of desk, closed or not. */
    private fun request(id: Long, title: String = "Request $id", text: String = "", closed: Boolean = false) = RedmineIssue(
        id, title, "2026-02-${"${id % 28 + 1}".padStart(2, '0')}T08:00:00Z", project = 7, description = text, status = if (closed) 3 else 2,
        createdOn = "2026-02-01T08:00:00Z", closedOn = if (closed) "2026-02-20T08:00:00Z" else null,
    )

    private val close13 = request(13, TITLE, "$TEXT Seen by a customer.", closed = true)

    private suspend fun HttpClient.page(path: String) = get(path).bodyAsText()
    private suspend fun HttpClient.send(path: String, vararg fields: Pair<String, String>): String {
        post(path) { setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } })) }
        return noticeOf(page("/product"))!!.substringBefore(" “Answers given”")
    }

    /** What a person chooses beside desk#13 on the page of the closest to app#12: each value and its text, the one shown first of all. */
    private suspend fun HttpClient.choices(other: String = "desk#13"): List<Pair<String, String>> {
        val form = page("/product/closest?item=app%2312&with=${other.replace("#", "%23")}").split("<form ").first { "name=\"item\" value=\"$other\"" in it && "<select" in it }
        return Regex("<option value=\"([^\"]*)\"([^>]*)>(.*?)</option>", RegexOption.DOT_MATCHES_ALL).findAll(form).map { it.groupValues }.sortedByDescending { "selected" in it[2] }.map { it[1] to visible(it[3]) }.toList()
    }

    private suspend fun HttpClient.confirm(what: String, other: String = "desk#13") = send("/product/same-work", "item" to "app#12", "item" to other, "by" to "hand", "answer" to "confirm", "as" to what)

    /**
     * product R24: from a work item, the closest request, closed for long, and the link written with one click: "related" is chosen first, in the description of the work item, whose
     * text stays the same around it. HERMES reads it again as a mention, on both, and writes nothing a second time.
     */
    @Test
    fun relatesAWorkItemToAPastRequest() = with(World()) {
        hold(requests = arrayOf(close13, request(14)))
        pages { client ->
            val similar = client.page("/work-items/similar?item=app%2312")
            assertTrue("desk#13" in similar && "/product/closest?item=app%2312&amp;with=desk%2313" in similar, visible(similar))
            val choices = client.choices()
            assertEquals("related-back description" to "related: written in the description of app#12", choices.first())
            assertTrue("related description" to "related: written in the description of desk#13" in choices, "$choices")
            assertEquals("app#12, desk#13: answer kept, written in the description of app#12.", client.confirm("related-back description"))
            assertEquals("$TEXT\n\nRelated to $REDMINE/issues/13\n", text())
            assertEquals(1, writes())
            assertTrue("written in the description of app#12" in visible(client.page("/product")).substringAfter("Answers given"), visible(client.page("/product")))
            assertTrue("desk#13" in visible(client.page("/work-items")))

            // Taken back, then said again: the line is there.
            client.send("/product/same-work", "item" to "app#12", "item" to "desk#13", "answer" to "back")
            assertEquals("app#12, desk#13: answer kept, already written in the description of app#12.", client.confirm("related-back description"))
            assertEquals(1, writes())
        }
        read()
        assertEquals(listOf("desk#13"), store.linksOf(reached)[reached.first()]!!.mentions[12]?.map { it.name })
        assertEquals(listOf(12L), store.linksOf(reached)[reached[2]]!!.mentions[13]?.map { it.ref!!.number })
    }

    /** product R24, R77: the line may go to the request: above the section that HERMES keeps there, by the bare address, after a copy of the text; no other field of it is sent. */
    @Test
    fun writesInTheRequest() = with(World(section = true)) {
        val priorities = "<!-- P -->\n| Final priority | 1 |\n<!-- /P -->\n"
        hold(requests = arrayOf(close13.copy(description = "$TEXT !form.png!\n\n$priorities")))
        pages { client ->
            assertEquals("app#12, desk#13: answer kept, written in the description of desk#13.", client.confirm("related description"))
            assertEquals("$TEXT !form.png!\n\nRelated to https://gitlab.example.org/group/app/-/issues/12\n\n$priorities", desk.description(13))
            assertEquals(listOf("$TEXT !form.png!\n\n$priorities"), backups(2, "13"))
            assertEquals(TEXT to 1, text() to writes())
            // A request has no form, and nothing else of it is written.
            assertEquals(HttpStatusCode.NotFound, client.get("/work-items/desk/13/edit").status)
            assertEquals(HttpStatusCode.NotFound, client.post("/work-items/desk/13") { setBody(FormDataContent(Parameters.build { append("description", "x") })) }.status)
            assertEquals(1, writes())
        }
    }

    /** machine-learning R32: neither the line of a related work item, in either language, nor the section written in a request is compared: its text is what the team wrote. */
    @Test
    fun comparesNothingThatItWrote() {
        for (language in listOf("en", "fr")) with(World()) {
            useLanguage(language)
            try {
                hold(requests = arrayOf(close13, request(14, text = "The page is blank.")))
                pages { client ->
                    client.confirm("related description")
                    client.confirm("blocks description", "desk#14")
                }
            } finally {
                useLanguage("en")
            }
            assertEquals(2, desk.writeAttempts)
            val wrote = OwnWriting(reached.map { it.profile })
            for ((id, text) in mapOf(13L to close13.description, 14L to "The page is blank.")) {
                assertTrue(desk.description(id).startsWith(text) && "/issues/12" in desk.description(id), desk.description(id))
                assertEquals(listOf("Title", text), comparedText(WorkItem(id, "Title", WorkItemState.OPEN, "", desk.description(id)), wrote).lines().filter { it.isNotBlank() }.map { it.trim() })
            }
        }
    }

    /** product R24, R73, R77: a request blocks a work item: the section has the row that the dependency run writes, and the pages one blocker, the request that HERMES holds; and the other way, the request says it by a bare address. */
    @Test
    fun blocksBetweenAWorkItemAndARequest() = with(World()) {
        val section = "## Blocked by\n\n- [#14]($REDMINE/issues/14)\n"
        hold("$TEXT\n\n$section", close13.copy(status = 2, closedOn = null), request(14))
        fun blockers() = store.linksOf(reached)[reached.first()]!!.blockers.getValue(12).let { it.elsewhere.map { one -> one.name } to it.requests }
        assertEquals(listOf("desk#14") to emptyList(), blockers())
        pages { client ->
            // The page "Product" says what "To do" says: the work item waits for the request.
            val waits = client.page("/product").substringAfter("id=\"waiting\"").substringBefore("</table>")
            assertTrue(visible(waits).let { "app#12 $TITLE" in it && "desk#14 Request 14" in it }, visible(waits))
            assertTrue(client.choices().any { it == "blocked description" to "desk#13 blocks app#12: written in the description of app#12" }, "${client.choices()}")
            assertEquals("app#12, desk#13: answer kept, written in the description of app#12.", client.confirm("blocked description"))
            assertEquals("$TEXT\n\n## Blocked by\n\n- [#13]($REDMINE/issues/13)\n- [#14]($REDMINE/issues/14)\n", text())
            assertEquals(listOf("desk#13", "desk#14") to emptyList(), blockers())
            assertEquals("app#12, desk#13: already written in the description of app#12.", client.send("/product/same-work", "item" to "app#12", "item" to "desk#13", "answer" to "description"))

            val mutual = client.confirm("blocks description", "desk#14")
            assertTrue(mutual.startsWith("failed: ") && "desk#14 blocks app#12 already" in mutual, mutual)
            assertEquals(1, writes())
        }
        read()
        assertEquals(listOf("desk#13", "desk#14") to emptyList(), blockers())
        with(World()) {
            hold(requests = arrayOf(request(14)))
            pages { client ->
                assertEquals("app#12, desk#14: answer kept, written in the description of desk#14.", client.confirm("blocks description", "desk#14"))
                assertEquals("## Blocked by\n\n- https://gitlab.example.org/group/app/-/issues/12\n", desk.description(14))
                assertEquals(listOf("app#12"), store.linksOf(reached)[reached[2]]!!.blockers.getValue(14).elsewhere.map { it.name })
            }
        }
    }

    /** The words that app#12 and its closest requests share, each in few of them. */
    private val shared = listOf("keep", "form", "session", "ends", "person", "page", "nothing", "filling", "lost")

    /** desk#13, then twelve requests that each share a word with app#12, the first four closed. */
    private val many = arrayOf(close13, *(14L..25L).map { request(it, "The ${shared[it.toInt() % shared.size]} of colour${it}x", closed = it < 18) }.toTypedArray())

    /** The lists of the search, by the tracker that each names. */
    private fun lists(html: String) = html.split("<caption>").drop(1).associate { it.substringBefore(':') to rows(it.substringBefore("</table>")).drop(1) }
    private fun List<List<String>>.names() = map { it[0].substringBefore(' ') }

    /**
     * machine-learning R30: from a work item, or its name typed in the field, ten requests come first, then those of its own tracker, then of the others, open, closed or both as asked, each with its day and its
     * days, and how long most of the closed ones took; from a request, the work of the team comes first.
     */
    @Test
    fun findsFromEitherSide() = with(World()) {
        hold(requests = many)
        pages { client ->
            val html = client.page("/work-items/similar?item=app%2312")
            val said = visible(html)
            assertTrue(Regex("desk: the closest work items .* app: no work item is close to it\\. lib: no work item is close to it\\.").containsMatchIn(said), said)
            val near = lists(html).getValue("desk")
            assertEquals(10, near.size)
            assertEquals(listOf("desk#13", "closed", "2026-02-20", "19 days", "Link Say what the two are"), near.first().let { listOf(it[0].substringBefore(' '), it[1], it[3], it[4], it.last()) })
            assertEquals(1, Regex("54 had it in the ten lines of that tracker on public projects, 33 with a search").findAll(said).count(), said)
            val closed = client.page("/work-items/similar?item=app%2312&state=closed&tracker=desk")
            assertEquals(setOf("desk#13", "desk#14", "desk#15", "desk#16", "desk#17"), lists(closed).getValue("desk").names().toSet())
            assertTrue("5 of these 5 closed ones were closed 2 to 3 weeks after their creation: a fact about them, no forecast." in visible(closed) && "app: no work item" !in visible(closed) && "54 had it" !in visible(closed), visible(closed))
            assertTrue("closed ones" !in visible(client.page("/work-items/similar?item=app%2312&state=open")))
            assertEquals(lists(html), lists(client.page("/work-items/similar?title=app%2312")))
            // What is typed and names nothing is a title.
            assertEquals(10, lists(client.page("/work-items/similar?title=app%2399+keep+the+form+of+a+session+ends+person+page+nothing+filling+lost")).getValue("desk").size)
            val back = client.page("/work-items/similar?item=desk%2313")
            assertEquals(listOf("app", "desk"), lists(back).keys.toList())
            assertEquals(listOf("app#12") to 5, lists(back).getValue("app").names() to lists(back).getValue("desk").size)
            assertTrue("54 had it" !in visible(back))
        }
    }

    /**
     * machine-learning R30: "Link" beside a line of another tracker writes what the page of the same work writes, where the page of the search says, comes back to the search with its filters, and
     * says how to take it back; what is linked already is said and offered no more, nor what a person said to be something else.
     */
    @Test
    fun linksFromTheSearch() = with(World()) {
        hold(requests = arrayOf(close13, request(14, TITLE, TEXT)))
        pages { client ->
            val path = "/work-items/similar?item=app%2312&tracker=desk&state=closed"
            val form = client.page(path).split("<form ").first { "value=\"desk#13\"" in it }.substringBefore("</form>")
            val fields = Regex("name=\"([^\"]*)\"[^>]* value=\"([^\"]*)\"").findAll(form).map { it.groupValues[1] to it.groupValues[2].replace("&amp;", "&") }.toList()
            assertEquals(listOf("app#12", "desk#13", "hand", "related-back description", "similar", "item=app%2312&tracker=desk&state=closed", "confirm"), fields.map { it.second })
            assertTrue("action=\"/product/same-work\"" in form && "“Link” writes a line in the description of the work item of app." in visible(client.page(path)), form)
            val answer = client.post("/product/same-work") { setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } })) }
            assertEquals(path, answer.headers["Location"])
            assertEquals("$TEXT\n\nRelated to $REDMINE/issues/13\n" to 1, text() to writes())
            val after = client.page(path)
            assertEquals("app#12, desk#13: written in the description of app#12. “Answers given”, on the page “Product”, takes it back.", noticeOf(after))
            assertEquals("linked already Say what the two are", lists(after).getValue("desk").single().last())
            client.send("/product/same-work", "item" to "app#12", "item" to "desk#14", "by" to "hand", "answer" to "refuse")
            assertEquals("Say what the two are Put in “To do”", lists(client.page("/work-items/similar?item=app%2312")).getValue("desk").first { it[0].startsWith("desk#14") }.last())
            // The other side knows it too, and an address of the form's choice leads nowhere.
            assertEquals("linked already Say what the two are", lists(client.page("/work-items/similar?item=desk%2313")).getValue("app").single().last())
            val elsewhere = client.post("/product/same-work") { setBody(FormDataContent(Parameters.build { append("from", "similar"); append("back", "https://other.example/?next=1") })) }
            assertEquals("/work-items/similar", elsewhere.headers["Location"])
        }
    }

    /** machine-learning R31: a request of the page "Links" that HERMES reads whole is searched by its whole text, and "Link" there keeps the work items that it has, whatever its text names. */
    @Test
    fun searchesByTheWholeRequest() = with(World()) {
        hold(requests = arrayOf(request(13, "Lost", "$TEXT Seen by a customer, see https://gitlab.example.org/group/app/-/issues/12"), request(14, TITLE, TEXT)))
        store.saveSetting(GITLAB, "group/app", "links", Json.encodeToString(listOf(RequestLink(13, listOf(11), subject = "Lost"))))
        pages { client ->
            val html = client.page("/work-items/similar?request=13")
            assertEquals(listOf("app", "desk"), lists(html).keys.toList())
            assertEquals("app#12" to "Link Say what the two are", lists(html).getValue("app").single().let { it[0].substringBefore(' ') to it.last() })
            assertTrue("action=\"/links/13\"" in html && "name=\"workItems\" value=\"11, 12\"" in html, html)
            store.saveSetting(GITLAB, "group/app", "links", Json.encodeToString(listOf(RequestLink(13, listOf(11, 12), subject = "Lost"))))
            assertEquals("linked already Say what the two are", lists(client.page("/work-items/similar?request=13")).getValue("app").single().last())
        }
    }

    /** product R24, R77: two requests of the Redmine are linked by a relation of its own, "relates" or "blocks", from the search of similar work; one that is there is not sent again. */
    @Test
    fun linksTwoRequests() = with(World()) {
        hold(requests = arrayOf(close13, request(14, TITLE, TEXT), request(15, TITLE, "$TEXT Again.")))
        pages { client ->
            val row = client.page("/work-items/similar?item=desk%2313").split("<form ").first { "value=\"desk#14\"" in it }
            assertEquals(listOf("link", "blocks", "blocked"), Regex("<option value=\"([^\"]*)\"").findAll(row).map { it.groupValues[1] }.toList())
            suspend fun say(one: String, answer: String, other: String) = client.send("/work-items/similar", "item" to one, "item" to other, "answer" to answer)
            assertEquals("desk#13, desk#14: written in the tracker.", say("desk#13", "link", "desk#14"))
            assertEquals("desk#13, desk#15: written in the tracker.", say("desk#13", "blocked", "desk#15"))
            assertEquals(listOf(RedmineRelation(13, 14, "relates"), RedmineRelation(15, 13, "blocks")), desk.relations)
            assertEquals("desk#13, desk#14: already written in the tracker.", say("desk#13", "link", "desk#14"))
            assertEquals(2, writes())
        }
        // The relations come with the requests: the block is known.
        read()
        assertEquals(setOf(Triple(ItemRef("desk", 15), LinkKind.BLOCKS, ItemRef("desk", 13))), store.keptTies(reached.map { it.profile }))
    }

    /** product R77: a request that is only read is offered no write, and the dry run of the requests holds back what a person confirms on one, a relation included, while the work items are written. */
    @Test
    fun holdsBackWhatIsNotToBeWritten() {
        with(World(access = "read")) {
            hold(requests = arrayOf(close13, request(14, TITLE, TEXT)))
            pages { client ->
                assertEquals(listOf("related: written in the description of app#12"), client.choices().map { it.second }.filter { it.startsWith("related") })
                assertTrue("app#12 blocks desk#13" in client.choices().map { it.second })
                assertTrue("value=\"blocked\"" !in client.page("/work-items/similar?item=desk%2313"))
            }
        }
        with(World(dry = true)) {
            hold(requests = arrayOf(close13, request(14, TITLE, TEXT)))
            pages { client ->
                val said = client.confirm("related description")
                assertTrue("would be written in the description of desk#13" in said, said)
                val relation = client.send("/work-items/similar", "item" to "desk#13", "item" to "desk#14", "answer" to "link")
                assertTrue("would be written in the tracker" in relation, relation)
                assertEquals(0, writes())
                val card = visible(client.page("/sync"))
                assertTrue("Dry run · app off" in card && "Dry run · desk on" in card && "what HERMES writes on the requests goes to desk.example.org, and" in card, card)
                assertEquals("app#12, desk#14: answer kept, written in the description of app#12.", client.confirm("related-back description", "desk#14"))
                assertEquals(1, writes())
            }
        }
    }

    /** product R77: a pair that a person recorded on the page "Links" is known: it is not proposed as the same work, and the pages name each beside the other. */
    @Test
    fun knowsThePairsOfThePageLinks() = with(World()) {
        hold(requests = arrayOf(close13, request(14)))
        pages { client ->
            assertTrue("id=\"same-work\"" in client.page("/product") && "desk#13" in client.page("/product").substringAfter("id=\"same-work\""), visible(client.page("/product")))
            store.saveSetting(GITLAB, "group/app", "links", Json.encodeToString(listOf(RequestLink(13, listOf(12)))))
            assertTrue("<p class=\"empty\" id=\"same-work\">" in client.page("/product"), visible(client.page("/product")))
            assertTrue("desk#13" in visible(client.page("/work-items")))
        }
        assertEquals(listOf(ItemRef("desk", 13) to ItemRef("app", 12)), store.recordedPairs(reached.map { it.profile }))
        assertEquals(emptyMap(), store.linksOf(reached, answers = false)[reached.first()]!!.mentions, "the writers know what the trackers hold")
    }

    /** product R77: reading the requests whole changes nothing of what a synchronisation writes: the preview is the same without the history. */
    @Test
    fun changesNothingOfTheRun() {
        fun preview(history: Boolean): String = with(World(history = history)) {
            hold("$TEXT\n\n## Blocked by\n\n#11 $REDMINE/issues/13 $REDMINE/issues/14 https://gitlab.example.org/group/lib/-/issues/5", close13, request(14))
            var said = ""
            pages { client -> said = visible(client.page("/sync/preview")).substringBefore("lib group/lib") }
            assertEquals(0, writes())
            said
        }
        val (whole, alone) = preview(true) to preview(false)
        assertTrue("#13" in whole, whole)
        assertEquals(alone, whole)
    }
}
