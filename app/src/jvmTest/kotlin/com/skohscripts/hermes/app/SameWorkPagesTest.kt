package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.Said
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
import kotlinx.coroutines.runBlocking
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val TITLE = "Keep the form when the session ends"
private const val TEXT = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."

/** The same work in the trackers of a product of three projects of one GitLab group: app and lib, which HERMES writes to, and site, which it only reads. */
class SameWorkPagesTest {
    /** product R77: the texts that HERMES compares are bounded: the small trackers whole, a part of the others, their open work items first, then the last closed. */
    @Test
    fun comparesTheLatest() {
        fun items(count: Long, open: Long) = (1..count).map { WorkItem(it, "", if (it <= open) WorkItemState.OPEN else WorkItemState.CLOSED, "", closedAt = if (it <= open) null else "2026-03-${it % 28 + 1}T08:00:00Z".replace(Regex("-(\\d)T"), "-0$1T")) }
        val (small, large) = items(3, 0) to items(20, 2)
        assertEquals(listOf(small, large), listOf(small, large).latest(23))
        val (whole, part) = listOf(small, large).latest(8)
        assertEquals(small, whole)
        assertEquals(listOf(1L, 2L, 20L, 19L, 18L), part.map { it.number })
        assertEquals(listOf(2, 2), listOf(large, large).latest(4).map { it.size })
    }

    /** product R77: each of the two comparisons has its own bound, and says how many work items it leaves out. */
    @Test
    fun leavesOutWhatItsBoundDoes() = runBlocking {
        hold("app", *(1L..4L).map { item("app", it, "Work $it", closed = "2026-03-0$it") }.toTypedArray())
        val drawn = Drawn(trackers.take(1), store, { today }, most = 3) { items, _, _: Set<String>? -> items.keys.map { "$it" }.toSet() }
        assertEquals(setOf("app#4", "app#3", "app#2") to 1, drawn.now() to drawn.older)
        // The search holds what it reads: its bound follows the memory, down to that of the same work.
        assertEquals(listOf(10_000, 25_000, 50_000, 50_000), listOf(128L, 512L, 1_020L, 4_096L).map { searchedAtMost(it shl 20) })
    }

    private val store = LocalStore.open(createTempDirectory("same-work").resolve("local.db"))
    private val notice = Notice()
    private val gitLab = FakeGitLab("token")
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val product = productOf(tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write""""), tracker("site"))
    private val trackers = reached(product)
    private val today = LocalDate.parse("2026-03-18")

    @AfterTest
    fun close() = store.close()

    private fun tracker(name: String, more: String = "") = """{"name": "$name", "provider": "gitlab", "apiUrl": "$API", "project": "group/$name"$more}"""

    private fun productOf(vararg trackers: String): Product {
        val shared = JsonObject(example - "deliveryTracker" - "requestTracker" + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress")))
        return parseProduct("${JsonObject(shared + ("product" to Json.parseToJsonElement("""{"trackers": ${trackers.toList()}}""")))}")
    }

    private fun reached(product: Product): List<Reached> =
        reach(product, product.trackers.map { LiveSecret("token") }, product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, null, emptyList())) { mockClient(gitLab) }

    private fun at(name: String, number: Long) = "https://gitlab.example.org/group/$name/-/issues/$number"

    private fun item(name: String, number: Long, title: String, text: String = "", created: String = "2026-03-02", closed: String? = null, vararg labels: String) = WorkItem(
        number, title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number), text, labels.toList(),
        createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" }, projectId = 1,
    )

    /** Puts what a refresh read of a tracker in the cache, and gives it to the tracker. */
    private fun hold(name: String, vararg items: WorkItem) {
        store.replaceProjectCache(API, "group/$name", items.toList(), emptyList())
        store.saveSetting(API, "group/$name", "links.failure", "")
        gitLab.addProject("group/$name", items.toList(), emptyList())
    }

    /** One work in app and in lib, that of lib opened first, among others that no tracker shares. */
    private fun holdTheSameWork(closed: String? = null) {
        hold("app", item("app", 11, "Print the timesheet of the month", "The accountant prints it on the last day."), item("app", 12, TITLE, TEXT))
        hold("lib", item("lib", 7, TITLE, "$TEXT Seen in lib.", created = "2026-03-01", closed = closed), item("lib", 8, "Draw the stations on a map", "Each station has its colour and its name."))
        hold("site", item("site", 3, "Send the invoices by post", "An envelope for each customer."))
    }

    private fun address(name: String, number: Long) = ItemAddress(API, "group/$name", number)
    private fun say(one: ItemAddress, said: Said, other: ItemAddress) = store.answerProposals(listOf(AnsweredPair(one, other, said, "2026-03-17")))
    private fun answers() = store.proposalAnswers().map { "${it.one.project.removePrefix("group/")}#${it.one.number} ${it.said} ${it.other.project.removePrefix("group/")}#${it.other.number} ${it.day}" }

    private fun pages(trackers: List<Reached> = this.trackers, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val insights = Insights(trackers, store) { today }
            backlogPage(trackers, store, notice) { today }
            backlogEdit(trackers, store, notice, {})
            toDoPage(trackers, store, notice, insights = insights) { today }
            themesPages(trackers, store, notice, {}, insights = insights)
            insightsPage(insights, store, notice)
            refreshRoute(trackers, store, notice, {})
            productPage(trackers, store, notice, insights) { today }
            val first = trackers.linked
            syncPage(trackers, store, notice, LinkSync(first.profile, store, first.dryRun, null, {}, first.tracker, Journal(store, first.profile), tracking = first::tracking), {})
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.answer(vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post("/product/same-work") {
        origin?.let { header(HttpHeaders.Origin, it) }
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.page(path: String = "/product") = get(path).bodyAsText()
    private fun table(html: String, id: String = "same-work") = if ("<p class=\"empty\" id=\"$id\">" in html) emptyList() else rows(html.substringAfter("id=\"$id\"").substringBefore("</table>")).drop(1)
    private val pair = arrayOf("item" to "lib#7", "item" to "app#12")

    /** product R21, R23, R44: "Product" proposes the same work with its reason, the first one opened first; each answer is kept as it is said, from which to which, in HERMES alone where it writes to neither tracker; one already linked, mentioned or answered is not proposed. */
    @Test
    fun proposesTheSameWork() = pages(reached(productOf(tracker("app"), tracker("lib"), tracker("site")))) { client ->
        holdTheSameWork()
        val html = client.page()
        val row = table(html).single()
        assertEquals("lib#7 $TITLE app#12 $TITLE", row[0])
        assertTrue(Regex("the same title, closeness 0\\.\\d\\d").matches(row[1]), row[1])
        assertTrue("lib#7 moved to app#12" in row[2] && "app#12 blocks lib#7" in row[2] && row[2].endsWith("Confirm Not the same work"), row[2])
        assertTrue("<option value=\"same\" selected" in html, html)
        for ((chosen, kept) in listOf(
            "same" to "lib#7 SAME_WORK app#12", "moved" to "lib#7 MOVED app#12", "moved-back" to "app#12 MOVED lib#7",
            "related" to "lib#7 RELATED app#12", "blocks" to "lib#7 BLOCKS app#12", "blocked" to "app#12 BLOCKS lib#7",
        )) {
            assertEquals("/product#same-work", client.answer(*pair, "answer" to "confirm", "as" to chosen).headers[HttpHeaders.Location])
            assertEquals(listOf("$kept 2026-03-18"), answers())
            val after = client.page()
            assertEquals("lib#7, app#12: answer kept, known to HERMES only. “Answers given”, below, takes it back.", noticeOf(after))
            assertEquals(emptyList(), table(after), chosen)
            store.forgetProposalAnswer(address("app", 12), address("lib", 7))
        }
        store.replaceItemLinks(API, "group/app", listOf(ItemLink(12, LinkKind.MENTION, at("lib", 7))))
        assertEquals(emptyList(), table(client.page()))
        store.replaceItemLinks(API, "group/app", listOf(ItemLink(12, LinkKind.PARENT, at("lib", 7))))
        assertEquals(emptyList(), table(client.page()))
        assertEquals(0, gitLab.writeAttempts)
    }

    /** product R21, R77: once one more tracker was read for the first time, HERMES says that it compares, in place of a comparison that knows nothing of it. */
    @Test
    fun comparesAgainOnceATrackerIsRead() = testApplication {
        holdTheSameWork()
        val drawn = Drawn(trackers.take(2) + reached(productOf(tracker("app"), tracker("lib"), tracker("late"))).last(), store, { today }) { items, _, _: Int? -> items.size }
        assertEquals(4, drawn.now())
        hold("app", item("app", 12, TITLE, TEXT))
        assertEquals(3, drawn.now())
        hold("late", *(1L..FEW + 1L).map { item("late", it, "Item $it") }.toTypedArray())
        assertEquals(null, drawn.now())
        assertEquals(FEW + 4, drawn.again())
        assertEquals(FEW + 4, drawn.now())
    }

    /** product R21: a tracker that has no work item is read too, and what is known of the others stays. */
    @Test
    fun knowsTheOthersOnceAnEmptyTrackerIsRead() = runBlocking {
        holdTheSameWork()
        val drawn = Drawn(trackers.take(2) + reached(productOf(tracker("app"), tracker("lib"), tracker("late"))).last(), store, { today }) { items, _, _: Int? -> items.size }
        assertEquals(4, drawn.now())
        store.replaceProjectCache(API, "group/late", emptyList(), emptyList())
        assertEquals(4, drawn.now())
        assertEquals(4, drawn.again())
    }

    /** product R23: a refusal is for good, whatever a refresh brings, and silences the insight K3 too. */
    @Test
    fun keepsARefusal() = pages { client ->
        holdTheSameWork(closed = "2026-03-10")
        visible(client.page("/insights")).let { assertTrue("app#12 is open, and the same work is done in lib#7" in it, it) }
        assertTrue("lib#7 $TITLE (closed) app#12" in table(client.page()).single()[0])
        client.answer(*pair, "answer" to "refuse", "as" to "same")
        assertEquals(listOf("lib#7 REFUSED app#12 2026-03-18"), answers())
        hold("app", item("app", 12, TITLE, "$TEXT It happens every day."))
        val after = client.page()
        assertEquals(emptyList(), table(after))
        assertTrue("Answers given (1)" in visible(after) && "lib#7 $TITLE (closed) is not the same work as app#12 $TITLE · 2026-03-18" in visible(after), visible(after))
        assertFalse("the same work is done in" in visible(client.page("/insights")))
    }

    /** product R23: of three work items, those ticked are the same work or are not, each two of them; what is already confirmed keeps its answer; nothing else can be said of three. */
    @Test
    fun answersAGroup() = pages { client ->
        holdTheSameWork()
        hold("site", item("site", 3, TITLE, TEXT, created = "2026-03-03"))
        val html = client.page()
        assertEquals("lib#7 $TITLE app#12 $TITLE site#3 $TITLE", table(html).single()[0])
        assertEquals(3, Regex("<input type=\"checkbox\" name=\"item\" value=\"[a-z]+#\\d+\" checked=\"checked\" form=\"same-work-1\"").findAll(html).count(), html)
        val all = arrayOf("item" to "lib#7", "item" to "app#12", "item" to "site#3")
        client.answer(*all, "answer" to "confirm", "as" to "blocks")
        assertEquals(emptyList(), answers())
        client.answer(*pair, "answer" to "confirm", "as" to "same", "place" to "lib#7 app#12 tracker")
        assertEquals("lib#7 $TITLE app#12 $TITLE site#3 $TITLE", table(client.page()).single()[0])
        client.answer(*all, "answer" to "refuse")
        assertEquals(listOf("lib#7 SAME_WORK app#12", "lib#7 REFUSED site#3", "app#12 REFUSED site#3").map { "$it 2026-03-18" }, answers())
        assertEquals(emptyList(), table(client.page()))
        for ((one, other) in listOf("lib" to 7L, "app" to 12L).map { address(it.first, it.second) to address("site", 3) }) store.forgetProposalAnswer(one, other)
        client.answer(*all, "answer" to "confirm", "as" to "same")
        assertEquals(3, answers().count { "SAME_WORK" in it })
    }

    /** product R23, R70: what is not proposed is not answered, nor from another site, nor by who may only read, who sees the proposals and no button. */
    @Test
    fun refusesWhatIsNotProposed() {
        holdTheSameWork()
        pages { client ->
            for (wrong in listOf(arrayOf("item" to "lib#7"), arrayOf("item" to "lib#8", "item" to "app#11"), arrayOf("item" to "other#1", "item" to "app#12"), emptyArray())) {
                client.answer(*wrong, "answer" to "confirm", "as" to "same")
                assertEquals("failed: This is not proposed any more: nothing was changed.", noticeOf(client.page()))
            }
            client.answer(*pair, "answer" to "confirm", "as" to "twins")
            client.answer(*pair, "answer" to "back")
            assertEquals(HttpStatusCode.Forbidden, client.answer(*pair, "answer" to "refuse", origin = "https://elsewhere.example").status)
            assertEquals(emptyList(), answers())
        }
        say(address("lib", 8), Said.REFUSED, address("app", 11))
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Reader" to roles.role(READER, "Reader")))
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    severalTrackers = true
                }
                productPage(trackers, store, notice) { today }
            }
            val html = client.get("/product") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("Reader")}") }.bodyAsText()
            assertEquals(2, table(html).single().size)
            assertTrue("Answers given (1)" in visible(html) && "/product/same-work\"" !in html, html)
        }
    }

    /** backlog R24: the same work that two trackers hold stays on one page of a long list, and the page before is then shorter. */
    @Test
    fun keepsTheSameWorkOnOnePage() {
        hold("app", *(1L..100L).map { item("app", it, "Work $it") }.toTypedArray())
        hold("lib", *(1L..9L).map { item("lib", it, "Other $it", created = "2026-03-09") }.toTypedArray())
        say(address("app", 100), Said.SAME_WORK, address("lib", 7))
        pages { client ->
            suspend fun page(number: Int) = rows(client.page("/work-items?page=$number").substringAfter("Work items of")).drop(1).map { it[1] }
            assertEquals((1..99).map { "app#$it" }, page(1))
            assertEquals(listOf("app#100", "lib#7", "lib#1"), page(2).take(3))
            assertEquals(10, page(2).size)
        }
    }

    /** product R70: an answer taken back is forgotten, and the two are proposed again; one about a work item that is gone says so, and one of a project that the profile does not list is kept and not shown. */
    @Test
    fun takesAnAnswerBack() = pages { client ->
        holdTheSameWork()
        say(address("app", 12), Said.REFUSED, address("lib", 7))
        say(address("app", 99), Said.SAME_WORK, address("lib", 8))
        say(address("other", 1), Said.SAME_WORK, address("lib", 8))
        val html = visible(client.page())
        assertTrue("Answers given (2)" in html && "app#99 (no longer readable) is the same work as lib#8 Draw the stations on a map · 2026-03-17 · known to HERMES only Take back" in html, html)
        client.answer(*pair, "answer" to "back")
        assertEquals(listOf("app#99 SAME_WORK lib#8 2026-03-17", "other#1 SAME_WORK lib#8 2026-03-17"), answers())
        val after = client.page()
        assertEquals("lib#7, app#12: answer taken back.", noticeOf(after))
        assertEquals(1, table(after).size)
    }

    /** product R71: what a person says blocks a work item blocks it on the pages at once, and the dependency run neither plans nor writes anything of it. */
    @Test
    fun blocksInThePagesOnly() = pages { client ->
        holdTheSameWork()
        suspend fun planned() = visible(client.page("/sync/preview"))
        val before = planned()
        say(address("lib", 7), Said.BLOCKS, address("app", 12))
        assertTrue("blocked by lib#7" in visible(client.page("/to-do")))
        assertEquals("app#12 $TITLE", table(client.page(), "waiting").single()[0])
        assertEquals("lib#7 $TITLE", table(client.page(), "waiting").single()[1])
        assertEquals(before, planned())
        client.post("/sync")
        assertFalse(gitLab.writes.any { "lib" in it.body.orEmpty() || "Blocked by" in it.body.orEmpty() }, "${gitLab.writes}")
        client.answer("item" to "lib#7", "item" to "app#12", "answer" to "back")
        assertFalse("blocked by lib#7" in visible(client.page("/to-do")))
        say(address("lib", 7), Said.RELATED, address("app", 12))
        assertTrue("Mentioned with lib#7" in visible(client.page("/work-items")))
    }

    /** product R11, R71: a closed work item that a person says moved leaves the lists and the figures at once, and an answer taken back brings it back as it was, with its days, whatever was refreshed in between; one still open stays. */
    @Test
    fun dropsWhatAPersonSaysMoved() = pages { client ->
        holdTheSameWork(closed = "2026-03-02")
        client.post("/refresh")
        fun cached() = store.workItems(API, "group/lib").single { it.number == 7L }
        suspend fun shown() = ("lib#7" in visible(client.page("/work-items?state=all"))) to table(client.page(), "trackers").single { it[0] == "lib" }[5]
        val before = cached()
        assertEquals(true to "1", shown())
        say(address("lib", 7), Said.MOVED, address("app", 12))
        assertEquals(false to "0", shown())
        client.post("/refresh")
        assertEquals(false to "0", shown())
        assertEquals(before, cached())
        assertTrue("lib#7 moved to app#12 $TITLE · 2026-03-17" in visible(client.page()))
        client.answer(*pair, "answer" to "back")
        assertEquals(true to "1", shown())
        assertEquals(before, cached())
        holdTheSameWork()
        say(address("lib", 7), Said.MOVED, address("app", 12))
        assertEquals(true to "0", shown())
    }

    /** product R71: a move that a person says changes nothing of what a synchronisation writes in the work items that name the one that moved, in its tracker or in another. */
    @Test
    fun writesNothingOfAMoveThatAPersonSays() = pages { client ->
        val row = "## Blocked by\n\n| Blocker | Source | Version | Status | Blocking |\n|---|---|---|---|---|\n| [%s](${at("lib", 7)}) | Tracker | - | open | **blocking** |\n"
        suspend fun written(moved: Boolean): List<Any> {
            holdTheSameWork(closed = "2026-03-02")
            hold("app", gitLab.workItem("group/app", 11).copy(description = row.format("group/lib#7"), labels = listOf("state::blocked")), gitLab.workItem("group/app", 12))
            hold("lib", gitLab.workItem("group/lib", 7), gitLab.workItem("group/lib", 8).copy(description = row.format("#7"), labels = listOf("state::blocked")))
            if (moved) say(address("lib", 7), Said.MOVED, address("app", 12))
            client.post("/refresh")
            assertEquals(moved, "lib#7" !in visible(client.page("/work-items?state=all&tracker=lib")).substringAfter("Work items of"))
            val before = gitLab.writes.size
            val planned = visible(client.page("/sync/preview"))
            client.post("/sync")
            return listOf(planned, gitLab.writes.drop(before), gitLab.workItem("group/app", 11).description, gitLab.workItem("group/lib", 8).description)
        }
        // The fake tracker keeps the native links of a first synchronisation: the two compared both start with them.
        written(moved = false)
        val without = written(moved = false)
        assertTrue("lib#7" in "${without[2]}" && "closed" in "${without[2]}", "${without[2]}")
        for ((expected, said) in without.zip(written(moved = true))) assertEquals(expected, said)
    }

    /** product R25: the work items that are the same work follow the first one opened, and each says where the others are, in "To do" too, which keeps its order; the counts and the filters do not move. */
    @Test
    fun groupsTheSameWork() = pages { client ->
        holdTheSameWork()
        fun listed(html: String) = rows(html.substringAfter("<caption>Work items of")).let { table -> table.drop(1).map { table.first().zip(it).toMap() }.map { it.getValue("Item") to it.getValue("Title") } }
        suspend fun order() = Regex("(app|lib|site)#\\d+ (?:$TITLE|Print|Draw|Send)").findAll(visible(client.page("/to-do"))).map { it.value }.toList()
        val before = client.page("/work-items")
        val toDo = order()
        say(address("app", 12), Said.SAME_WORK, address("lib", 7))
        val html = client.page("/work-items")
        assertEquals(listOf("app#11", "lib#7", "app#12", "lib#8", "site#3"), listed(html).map { it.first })
        assertEquals("$TITLE Same work as app#12", listed(html)[1].second)
        assertEquals("$TITLE Same work as lib#7", listed(html)[2].second)
        fun counts(page: String) = Regex("\\b\\d+ (?:open|work items?)\\b").findAll(visible(page)).map { it.value }.toList()
        assertEquals(counts(before), counts(html))
        // The filter leaves the other out, and the line still names it.
        assertEquals(listOf("app#11" to "Print the timesheet of the month", "app#12" to "$TITLE Same work as lib#7"), listed(client.page("/work-items?tracker=app")))
        assertEquals(toDo, order())
        assertTrue("Same work as lib#7" in visible(client.page("/to-do")))
    }

    /** product R25: a work item that its label leaves out of "To do" (work-queues R42) is not brought back by the same work, whose line still names it. */
    @Test
    fun bringsBackNothingLeftOut() {
        val product = productOf(tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "context": {"workQueues": {"leftOut": ["epic"]}}"""), tracker("site"))
        pages(reached(product)) { client ->
            holdTheSameWork()
            hold("lib", gitLab.workItem("group/lib", 7).copy(labels = listOf("epic")), gitLab.workItem("group/lib", 8))
            suspend fun listed() = Regex("(app|lib|site)#\\d+ (?:$TITLE|Print|Draw|Send)").findAll(visible(client.page("/to-do"))).map { it.value }.toList()
            val before = listed()
            assertTrue(before.isNotEmpty() && before.none { it.startsWith("lib#7 ") }, "$before")
            say(address("lib", 7), Said.SAME_WORK, address("app", 12))
            assertEquals(before, listed())
            assertTrue("Same work as lib#7" in visible(client.page("/to-do")))
        }
    }

    /** product R22: the closest work items of each other tracker, with the words that count most and nothing that says they are linked; an unknown name says so. */
    @Test
    fun givesTheClosestItems() = pages { client ->
        holdTheSameWork()
        // The form leads to the search of the whole product only (machine-learning R30).
        assertFalse("/product/closest" in client.page("/work-items/app/12/edit"))
        val html = client.page("/product/closest?item=app%2312")
        val near = table(html, "closest-items")
        assertEquals("lib#7 $TITLE", near[0][0])
        assertEquals(3, near[0][1].split(", ").size)
        // The others share "the" with it, which tells nothing.
        assertEquals(listOf("lib#7"), near.map { it[0].substringBefore(' ') })
        assertTrue("A help to search: nothing says that they are linked." in visible(html))
        for (unknown in listOf("app%2399", "other%231", "nothing")) assertTrue("No work item of the product is named" in visible(client.page("/product/closest?item=$unknown")))
        assertFalse("No work item of the product is named" in visible(client.page("/product/closest")))
    }

    /** product R21, R22: a tracker that is there for its links alone, in no list, is compared all the same; one that is not in the links is not, whatever lists it. */
    @Test
    fun comparesATrackerOfTheLinksAlone() {
        holdTheSameWork()
        fun with(parts: String) = reached(productOf(tracker("app", """, "access": "write""""), tracker("lib", """, "parts": [$parts]"""), tracker("site")))
        pages(with("\"links\"")) { client ->
            assertEquals(listOf("lib#7"), table(client.page("/product/closest?item=app%2312"), "closest-items").map { it[0].substringBefore(' ') })
            assertEquals(listOf("app#12"), table(client.page("/product/closest?item=lib%237"), "closest-items").map { it[0].substringBefore(' ') })
            val proposed = visible(table(client.page()).joinToString())
            assertTrue("lib#7" in proposed && "app#12" in proposed, proposed)
            assertFalse("lib#7" in visible(client.page("/work-items")))
        }
        pages(with("\"backlog\"")) { client ->
            assertEquals(emptyList(), table(client.page("/product/closest?item=app%2312"), "closest-items"))
            assertFalse("lib#7" in client.page())
        }
    }

    /** product R28: the choice of a label for a subject opens on the closest by the texts of their work items, and selects none. */
    @Test
    fun ordersTheLabelsByTheirTexts() = pages { client ->
        hold("app", item("app", 12, TITLE, TEXT, labels = arrayOf("theme:session")), item("app", 13, "Say why the session ends", TEXT, labels = arrayOf("theme:session")))
        hold("lib", item("lib", 7, "The form is lost", TEXT, labels = arrayOf("zz-forms")), item("lib", 8, "Draw the stations on a map", "Each has its colour.", labels = arrayOf("aa-map")))
        hold("site", item("site", 3, "Send the invoices by post"))
        val html = client.page("/product/subjects/session")
        val groups = Regex("<optgroup label=\"([^\"]*)\">(.*?)</optgroup>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { group -> group.groupValues[1] to Regex("value=\"([^\"]*)\"").findAll(group.groupValues[2]).map { it.groupValues[1] }.toList() }.toList()
        assertEquals("Closest by their texts · lib", groups.first().first)
        assertEquals("lib zz-forms", groups.first().second.first())
        assertEquals("lib" to listOf("lib aa-map", "lib zz-forms"), groups.last())
        assertFalse(Regex("<option[^>]*selected").containsMatchIn(html.substringAfter("id=\"add-label\"")))
    }

    /** product R21: above 1,000 work items, no page waits for the comparison: it says that HERMES compares them, then shows the proposals once this is done, and the last ones while it compares them again; an answer alone compares nothing again. */
    @Test
    fun comparesManyInTheBackground() {
        holdTheSameWork()
        hold("site", *(1L..1_001L).map { item("site", it, "Work $it of the site", created = "2024-01-01", closed = "2024-02-01") }.toTypedArray())
        val same = SameWorks(trackers, store) { today }
        runBlocking {
            assertNull(same.now())
            val first = same.compare()
            assertEquals(1, first?.found?.size)
            assertTrue(first === same.now())
            say(address("lib", 7), Said.REFUSED, address("app", 12))
            assertTrue(first === same.compare())
            hold("lib")
            assertTrue(first === same.now())
            assertEquals(0, same.compare()?.found?.size)
        }
        pages { client -> assertTrue("HERMES is comparing the texts of the work items: load this page again in a few seconds." in visible(client.page())) }
    }

    /** product R2: a product of one tracker compares nothing, and has neither the answers nor the closest work items. */
    @Test
    fun hasNothingWithOneTracker() {
        holdTheSameWork()
        val alone = reached(productOf(tracker("app", """, "access": "write"""")))
        pages(alone) { client ->
            for (path in listOf("/product", "/product/closest?item=app%2312")) assertEquals(HttpStatusCode.NotFound, client.get(path).status)
            assertEquals(HttpStatusCode.NotFound, client.answer(*pair, "answer" to "confirm", "as" to "same").status)
            assertFalse("/product/closest" in client.page("/work-items/app/12/edit"))
        }
        assertFalse(SameWorks(alone, store) { today }.compares)
        assertEquals(emptyList(), answers())
    }
}
