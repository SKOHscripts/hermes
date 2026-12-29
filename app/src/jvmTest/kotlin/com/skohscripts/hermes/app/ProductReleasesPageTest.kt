package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import kotlinx.datetime.LocalDate as Day

private const val API = "https://gitlab.example.org/api/v4"

/** The releases of a product of three projects of one GitLab group: app and lib, which HERMES writes to, and site, which it only reads. */
class ProductReleasesPageTest {
    private val store = LocalStore.open(createTempDirectory("product-releases").resolve("local.db"))
    private val notice = Notice()
    private val gitLab = FakeGitLab("token")
    private var today = "2026-03-18"
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val product = productOf(tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "context": {"dependencies": {"workflowStates": ["todo", "doing"], "nearFinalStates": []}}"""), tracker("site"))
    private val trackers = reached(product)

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

    private fun item(name: String, number: Long, milestone: String? = null, closed: String? = null, notDelivered: Boolean = false, created: String = "2026-01-05", vararg labels: String) = WorkItem(
        number, "Item $number of $name", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number), labels = labels.toList(), milestone = milestone,
        createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" }, notDelivered = notDelivered, projectId = 1,
    )

    /** Puts what a refresh read of a tracker in the cache: its items, their [parents] in it, and those of other trackers. */
    private fun hold(name: String, items: List<WorkItem>, milestones: List<Milestone> = emptyList(), parents: String = "", elsewhere: Map<Long, String> = emptyMap(), failure: String? = null) {
        store.replaceProjectCache(API, "group/$name", items, milestones)
        store.saveSetting(API, "group/$name", "hierarchy", """{"parents": {$parents}${failure?.let { """, "failure": "$it"""" }.orEmpty()}}""")
        store.saveSetting(API, "group/$name", "links.failure", "")
        store.replaceItemLinks(API, "group/$name", elsewhere.map { (number, to) -> ItemLink(number, LinkKind.PARENT, to) })
    }

    /** An epic of app with children in app and in lib, and a version 2.0 in both. */
    private fun holdTheProduct() {
        hold(
            "app", listOf(item("app", 1), item("app", 2, "2.0", closed = "2026-03-02"), item("app", 3, "2.0", labels = arrayOf("state::review")), item("app", 4, "2.0", closed = "2026-03-03", notDelivered = true)),
            listOf(Milestone(11, "2.0", true, dueDate = "2026-04-01"), Milestone(12, "1.0", false)), parents = """"3": 1""",
        )
        hold("lib", listOf(item("lib", 1, "v2.0.0", labels = arrayOf("doing")), item("lib", 2)), listOf(Milestone(21, "v2.0.0", true), Milestone(22, "1.0", false)), elsewhere = mapOf(2L to at("app", 1)))
        hold("site", listOf(item("site", 1)), listOf(Milestone(31, "Autumn", true)))
    }

    private fun milestone(name: String, number: Long, title: String) = ReleasePart(API, "group/$name", PartKind.MILESTONE, number, title)
    private fun parent(name: String, number: Long) = ReleasePart(API, "group/$name", PartKind.PARENT, number, "Item $number of $name")
    private fun ReleasePart.value() = "${kind.name} $number $tracker $project $title"
    private fun release(name: String, vararg parts: ReleasePart, aside: Boolean = false, dueDate: String? = null) = store.saveProductRelease(ProductRelease(0, name, parts.toList(), dueDate, aside))
    private fun releases() = store.productReleases().map { one -> one.name to one.parts.map { "${it.project.removePrefix("group/")} ${it.kind.name.lowercase()} ${it.number}" } }
    private fun days(id: Long) = store.releaseDays(id).map { "${it.date} ${it.open}+${it.delivered}" }

    private fun pages(product: Product = this.product, trackers: List<Reached> = this.trackers, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            milestonesPage(trackers, store, notice, {}) { today }
            reportPage(trackers, store) { LocalDate.parse(today) }
            refreshRoute(trackers, store, notice, {})
            productPage(trackers, store, notice) { LocalDate.parse(today) }
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, cookie: String = "", origin: String? = null): HttpResponse = post(path) {
        header(HttpHeaders.Cookie, cookie)
        origin?.let { header(HttpHeaders.Origin, it) }
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun table(html: String, id: String) = rows(html.substringAfter("id=\"$id\"").substringBefore("</table>")).drop(1)

    /** The hidden parts of the forms of the proposals, each with its fields. */
    private fun proposals(html: String) = Regex("<form action=\"/product/releases\" method=\"post\"[^>]*>(.*?)</form>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringBefore("id=\"new-product-release\""))
        .map { form -> Regex("name=\"part\" value=\"([^\"]*)\"").findAll(form.groupValues[1]).map { "part" to it.groupValues[1] }.toList() }.toList()

    /** product R67: the figures over the trackers with the part of each, each work item once; the table of the parts, how they add up, the due date with where it comes from, and no date to come. */
    @Test
    fun showsAReleaseOfTheProduct() {
        holdTheProduct()
        val id = release("Spring", milestone("app", 11, "2.0"), milestone("lib", 21, "2.0"), parent("app", 1))
        val other = release("Library", milestone("lib", 21, "2.0"))
        pages { client ->
            val html = client.get("/product/releases/$id").bodyAsText()
            val text = visible(html)
            assertTrue("<title>Spring · HERMES</title>" in html && "<h1>Product release Spring</h1>" in html, html)
            // app: 2 is done, 3 is near its end; lib: 1 and 2 remain. The epic gives way, and 4 was never delivered.
            for (said in listOf(
                "in progress · due on 2026-04-01 · the latest of its trackers, that of 2.0 · app · without due date: v2.0.0 · lib",
                "app 2 of 2 done · lib 0 of 2 done", "work items remaining 2 app 0 · lib 2",
                "The parts bring 5 work items, 1 of them by several parts: 4 are counted. 1 work item closed without being done is left out.",
                "HERMES gives no end date for a release of several trackers yet", "Open work items (3)", "the next refresh begins its record",
            )) assertTrue(said in text, "$said\n$text")
            for (date in listOf("projected end", "cautious", "the projection", "chance")) assertFalse(date in text.replace("each projected end on the page", ""), "$date\n$text")
            assertEquals(
                listOf(
                    listOf("2.0", "app", "2 of 2 done", "2026-04-01"), listOf("v2.0.0 also in Library", "lib", "0 of 1 done", "–"), listOf("app#1 Item 1 of app", "app", "1 of 2 done", "–"),
                ).sortedBy { it[0] },
                table(html, "parts").sortedBy { it[0] },
            )
            assertTrue("href=\"/milestones/app/2.0\"" in html && "href=\"/product/releases/$other\"" in html, html)
            assertTrue("action=\"/refresh?back=%2Fproduct%2Freleases%2F$id\"" in html, html)
            assertEquals("/product/releases/$id", client.form("/refresh?back=/product/releases/$id").headers[HttpHeaders.Location])
            for (none in listOf("99", "x", "$id/more")) assertEquals(HttpStatusCode.NotFound, client.get("/product/releases/$none").status, none)
            today = "2026-04-02"
            assertTrue("overdue · due on 2026-04-01" in visible(client.get("/product/releases/$id").bodyAsText()))
        }
    }

    /** product R67, R30: a tracker never read, one whose hierarchy or links were not read, a part that is gone and one of a tracker out of the profile are named, each with its name. */
    @Test
    fun saysWhatTheCountLacks() {
        holdTheProduct()
        val id = release("Spring", milestone("app", 11, "2.0"), milestone("lib", 99, "0.9"), parent("app", 1), ReleasePart(API, "group/old", PartKind.MILESTONE, 3, "2.0"))
        hold("lib", listOf(item("lib", 2)), elsewhere = mapOf(2L to at("app", 1)), failure = "HTTP 502")
        store.saveSetting(API, "group/site", "links.failure", "HTTP 403")
        pages { client ->
            val text = visible(client.get("/product/releases/$id").bodyAsText())
            for (said in listOf(
                "incomplete", "lib: the last refresh did not read the parents of its work items.", "site: the last refresh did not read its links with other trackers.",
                "2.0 · group/old: the profile no longer lists its tracker.", "0.9 · lib is no longer in the tracker, and brings nothing.", "Nothing is recorded in the burn-up meanwhile.",
            )) assertTrue(said in text, "$said\n$text")
            store.recordReleases(trackers, Day.parse("2026-03-18"))
            assertEquals(emptyList(), days(id))
        }
        val unread = productOf(tracker("app"), tracker("lib"), tracker("new"))
        pages(unread, reached(unread)) { client -> assertTrue("new was never read." in visible(client.get("/product/releases/$id").bodyAsText())) }
        // One that the profile keeps out of the releases brings nothing, whatever the cache holds of it.
        val out = productOf(tracker("app"), tracker("lib", """, "parts": ["backlog", "links"]"""))
        val library = release("Library", milestone("app", 11, "2.0"), milestone("lib", 21, "2.0"))
        pages(out, reached(out)) { client -> assertTrue("2.0 · lib: the profile keeps its tracker out of the releases." in visible(client.get("/product/releases/$library").bodyAsText())) }
    }

    /** product R2, R67: with one tracker, no product release has a page, and nothing makes one. */
    @Test
    fun hasNoReleaseWithOneTracker() {
        holdTheProduct()
        val id = release("Spring", milestone("app", 11, "2.0"))
        val one = productOf(tracker("app", """, "access": "write""""))
        pages(one, reached(one)) { client ->
            assertEquals(HttpStatusCode.NotFound, client.get("/product/releases/$id").status)
            for (path in listOf("/product/releases", "/product/releases/$id", "/product/releases/$id/aside")) assertEquals(HttpStatusCode.NotFound, client.form(path, "name" to "Summer", "aside" to "yes").status, path)
            assertFalse("/product/releases" in client.get("/milestones").bodyAsText())
        }
        assertEquals(listOf("Spring"), releases().map { it.first })
    }

    /** product R68, R29: a proposal counts nowhere until a person confirms it; refused, it is set aside and not made again; what comes later is proposed for the release that has the others; and a second click changes nothing. */
    @Test
    fun answersAProposal() {
        holdTheProduct()
        pages { client ->
            val html = client.get("/product").bodyAsText()
            assertEquals(listOf(listOf("2.0 · app, v2.0.0 · lib the same number", "Make one release Not together")), table(html, "to-confirm").map { row -> row.map { it.replace(" ,", ",") } })
            assertTrue("No release of the product yet." in visible(html), visible(html))
            val form = proposals(html).single().toTypedArray()
            val made = client.form("/product/releases", *form, "answer" to "together")
            assertEquals(listOf("2.0" to listOf("app milestone 11", "lib milestone 21")), releases())
            val id = store.productReleases().single().id
            assertEquals("/product/releases/$id", made.headers[HttpHeaders.Location])
            assertEquals("Release 2.0 made. Nothing was written in the trackers.", noticeOf(client.get("/product").bodyAsText()))
            // Twice is once.
            client.form("/product/releases", *form, "answer" to "together")
            assertEquals("failed: This is not proposed any more: nothing was changed.", noticeOf(client.get("/product").bodyAsText()))
            assertEquals(1, releases().size)

            // site delivers it too, later.
            hold("site", listOf(item("site", 1, "2.0.0")), listOf(Milestone(31, "2.0.0", true)))
            val grown = client.get("/product").bodyAsText()
            assertTrue("Add to 2.0" in visible(grown), visible(grown))
            assertEquals("/product", client.form("/product/releases", *proposals(grown).single().toTypedArray(), "answer" to "apart").headers[HttpHeaders.Location])
            assertFalse("To confirm" in visible(client.get("/product").bodyAsText()))
            assertEquals(2, store.productReleases().first().parts.size)

            // The refusal taken back is a release of its own, and set aside again it is proposed no more.
            val refused = store.productReleases().last()
            assertTrue(refused.aside)
            assertTrue("Set aside (1)" in visible(client.get("/product").bodyAsText()))
            assertEquals("/product/releases/${refused.id}", client.form("/product/releases/${refused.id}/aside", "aside" to "no").headers[HttpHeaders.Location])
            assertFalse(store.productReleases().last().aside)
            client.form("/product/releases/${refused.id}/aside", "aside" to "yes")

            // Without that answer, it is added.
            store.saveProductRelease(refused.copy(parts = refused.parts.take(1)))
            client.form("/product/releases", *proposals(client.get("/product").bodyAsText()).single().toTypedArray(), "answer" to "together")
            assertEquals(listOf("app milestone 11", "lib milestone 21", "site milestone 31"), releases().first().second)
        }
        assertEquals(0, gitLab.writeAttempts)
    }

    /** product R68: answers sent at the same time, as by a double click, make one release. */
    @Test
    fun takesOneAnswerOfTwoClicks() {
        holdTheProduct()
        pages { client ->
            val form = proposals(client.get("/product").bodyAsText()).single().toTypedArray()
            coroutineScope { List(8) { async(Dispatchers.IO) { client.form("/product/releases", *form, "answer" to "together") } }.awaitAll() }
            assertEquals(listOf("2.0" to listOf("app milestone 11", "lib milestone 21")), releases())
        }
    }

    /** product R68: a release made by hand and changed, a part that brings nothing kept by the form; what is wrong changes nothing and is said; nothing is sent to a tracker. */
    @Test
    fun makesAReleaseByHand() {
        holdTheProduct()
        val gone = milestone("lib", 99, "0.9")
        pages { client ->
            suspend fun said(path: String, vararg fields: Pair<String, String>): String? = client.form(path, *fields).let { notice.take()?.text }
            val part = "part" to milestone("site", 31, "Autumn").value()
            for ((expected, fields) in listOf(
                "A product release needs a name" to arrayOf("name" to " ", part), "A product release needs a release of a tracker" to arrayOf("name" to "Autumn"),
                "A date is written YYYY-MM-DD" to arrayOf("name" to "Autumn", "dueDate" to "2026-02-30", part),
                "No work item of the product is named lib#77, 12" to arrayOf("name" to "Autumn", "parents" to "app#1, lib#77 12", part),
                "A release of the form is no longer offered" to arrayOf("name" to "Autumn", "part" to gone.value()),
            )) said("/product/releases", *fields).let { assertTrue(it.orEmpty().startsWith(expected.take(20)), "$expected\n$it") }
            assertEquals(emptyList(), releases())

            // site is only read, and its milestone is offered all the same.
            client.form("/product/releases", "name" to "Autumn", "dueDate" to "2026-10-01", part, "parents" to "app#1")
            assertEquals(listOf("Autumn" to listOf("site milestone 31", "app parent 1")), releases())
            val made = store.productReleases().single()
            assertEquals("2026-10-01", made.dueDate)
            store.saveProductRelease(made.copy(parts = made.parts + gone))

            val html = client.get("/product/releases/${made.id}").bodyAsText()
            val ticked = Regex("name=\"part\" value=\"([^\"]*)\" checked").findAll(html).map { it.groupValues[1] }.toList()
            assertEquals(3, ticked.size, html)
            client.form("/product/releases/${made.id}", "name" to "Winter", *ticked.map { "part" to it }.toTypedArray())
            assertEquals(listOf("Winter" to listOf("lib milestone 99", "site milestone 31", "app parent 1")), releases())
            assertNull(store.productReleases().single().dueDate)
            client.form("/product/releases/${made.id}", "name" to "Winter", part)
            assertEquals(listOf("Winter" to listOf("site milestone 31")), releases())
            // An error leaves it as it is.
            client.form("/product/releases/${made.id}", "name" to "Winter")
            assertEquals(listOf("Winter" to listOf("site milestone 31")), releases())
            assertEquals(HttpStatusCode.NotFound, client.form("/product/releases/77", "name" to "Winter", part).status)
        }
        assertEquals(0, gitLab.writeAttempts)
    }

    /** product R68: only who writes the work items answers, makes and changes a release; the page opens to who reads them and in a shared view, without a form; a form of another site is refused. */
    @Test
    fun opensToWhoMayWrite() {
        holdTheProduct()
        val id = release("Autumn", milestone("site", 31, "Autumn"))
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Writer" to roles.role(READER + Permission.WORK_ITEMS_WRITE, "Writer"), "Reader" to roles.role(READER, "Reader"), "Guest" to roles.role(listOf(Permission.LINKS_READ), "Guest")))
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    severalTrackers = true
                }
                productPage(trackers, store, notice)
            }
            val client = createClient { followRedirects = false }
            fun cookie(role: String) = "$SESSION_COOKIE=${roles.cookie(role)}"
            suspend fun read(path: String, role: String) = client.get(path) { header(HttpHeaders.Cookie, cookie(role)) }
            for (path in listOf("/product", "/product/releases/$id")) {
                assertEquals(HttpStatusCode.Forbidden, read(path, "Guest").status, path)
                val writing = Regex("action=\"/product/[^\"]*\" method=\"post\"")
                assertFalse(writing.containsMatchIn(read(path, "Reader").bodyAsText()), path)
                assertTrue(writing.containsMatchIn(read(path, "Writer").bodyAsText()), path)
            }
            assertTrue("To confirm" in read("/product", "Reader").bodyAsText())
            for (path in listOf("/product/releases", "/product/releases/$id", "/product/releases/$id/aside")) {
                assertEquals(HttpStatusCode.Forbidden, client.form(path, "name" to "Autumn", cookie = cookie("Reader")).status, path)
                assertEquals(HttpStatusCode.Forbidden, client.form(path, "name" to "Autumn", cookie = cookie("Writer"), origin = "https://elsewhere.example.org").status, path)
                assertEquals(HttpStatusCode.SeeOther, client.form(path, "name" to "Autumn", cookie = cookie("Writer")).status, path)
            }
        }
        assertTrue(sharedOpens(HttpMethod.Get, "/product/releases/$id"))
        assertFalse(sharedOpens(HttpMethod.Post, "/product/releases/$id"))
    }

    /** product R43, R44: the product releases on "Product" and on "Releases", the open ones first, by due date; a milestone names the one it is in; those of another product, and those set aside, are not there. */
    @Test
    fun listsTheReleasesOfTheProduct() {
        holdTheProduct()
        val spring = release("Spring", milestone("app", 11, "2.0"), milestone("lib", 21, "v2.0.0"))
        release("Autumn", milestone("site", 31, "Autumn"), parent("app", 1))
        release("Old", milestone("app", 12, "1.0"), dueDate = "2026-01-01")
        release("Refused", milestone("lib", 22, "1.0"), aside = true)
        release("Another product", ReleasePart(API, "other/app", PartKind.MILESTONE, 1, "2.0"))
        store.recordReleases(trackers, Day.parse(today))
        pages { client ->
            val html = client.get("/product").bodyAsText()
            val listed = table(html, "product-releases")
            assertEquals(listOf("Old", "Spring", "Autumn"), listed.map { it[0] })
            assertEquals(listOf("Spring", "app, lib", "in progress", "76 % 2 of 3 done", "1", "+0 %", "2026-04-01"), listed[1])
            assertEquals("empty", listed[0][2])
            // A parent brings work items of a tracker that has no part in it.
            assertEquals("app, lib, site", listed[2][1])
            assertFalse("Another product" in html, html)
            assertTrue("Set aside (1)" in visible(html))

            val releases = client.get("/milestones").bodyAsText()
            assertEquals(3, table(releases, "product-releases").size)
            assertTrue(table(releases, "releases").any { it[0] == "2.0 in Spring" }, "${table(releases, "releases")}")
            assertEquals(listOf("Autumn"), table(client.get("/milestones?tracker=site").bodyAsText(), "product-releases").map { it[0] })
            assertTrue("href=\"/product/releases/$spring\"" in releases)
        }
        // Without a product release, "Releases" is as it was.
        for (one in store.productReleases()) store.saveProductRelease(one.copy(aside = true))
        pages { client -> assertFalse("product-releases" in client.get("/milestones").bodyAsText()) }
    }

    /** product R46: the milestones of one product release are one line of the weekly report, the others keep the name of their tracker. */
    @Test
    fun joinsTheReleasesInTheReport() {
        holdTheProduct()
        val names = listOf("2.0 · app", "v2.0.0 · lib")
        pages { client ->
            val before = visible(client.get("/report?since=2026-01-01").bodyAsText())
            for (name in names) assertTrue(name in before, "$name\n$before")
            release("Spring", milestone("app", 11, "2.0"), milestone("lib", 21, "v2.0.0"))
            val after = client.get("/report?since=2026-01-01").bodyAsText()
            for (name in names) assertFalse(name in visible(after), name)
            assertTrue(rows(after).any { it.first() == "Spring" }, "${rows(after)}")
        }
    }

    /** product R31, R69: on the day a part is added the scope goes up by the work items it brings and the days before stay, and the other way when it is taken out; what is added after the start is the scope growth, each work item by the day it was first seen. */
    @Test
    fun recordsWhatAReleaseCounts() {
        holdTheProduct()
        pages { client ->
            today = "2026-03-10"
            val app = milestone("app", 11, "2.0")
            val lib = milestone("lib", 21, "v2.0.0")
            client.form("/product/releases", "name" to "Spring", "part" to app.value())
            val id = store.productReleases().single().id
            assertEquals(listOf("2026-03-10 1+1"), days(id))
            today = "2026-03-12"
            client.form("/product/releases/$id", "name" to "Spring", "part" to app.value(), "part" to lib.value(), "parents" to "app#1")
            assertEquals(listOf("2026-03-10 1+1", "2026-03-12 3+1"), days(id))
            val text = visible(client.get("/product/releases/$id").bodyAsText())
            assertTrue("+100 % 2 added since 2026-03-10, to the 2 there" in text, text)
            val label = Regex("aria-label=\"(Burn-up of [^\"]*)\"").find(client.get("/product/releases/$id").bodyAsText())!!.groupValues[1]
            assertEquals("Burn-up of Spring: scope 4, delivered 1 on 2026-03-12", label)
            today = "2026-03-14"
            client.form("/product/releases/$id", "name" to "Spring", "part" to app.value())
            assertEquals(listOf("2026-03-10 1+1", "2026-03-12 3+1", "2026-03-14 1+1"), days(id))
            // The days before the first one recorded are rebuilt from what was there on that day: lib#1, lib#2 and app#1 came later.
            val before = store.releaseBook(trackers)!!.let { it.line(it.counts.single(), Day.parse(today)) }.series.filter { "${it.date}" < "2026-03-10" }
            assertEquals(2, before.last().scope, "${before.takeLast(3)}")
            client.form("/product/releases/$id", "name" to "Spring", "part" to app.value(), "part" to lib.value())
            assertEquals(before, store.releaseBook(trackers)!!.let { it.line(it.counts.single(), Day.parse(today)) }.series.filter { "${it.date}" < "2026-03-10" })
            client.form("/product/releases/$id", "name" to "Spring", "part" to app.value())
            // Set aside, nothing is recorded; taken back, what was recorded is there.
            client.form("/product/releases/$id/aside", "aside" to "yes")
            store.recordReleases(trackers, Day.parse("2026-03-15"))
            today = "2026-03-16"
            client.form("/product/releases/$id/aside", "aside" to "no")
            assertEquals(listOf("2026-03-10", "2026-03-12", "2026-03-14", "2026-03-16"), days(id).map { it.take(10) })
            // The same day again takes the place of the last.
            hold("app", listOf(item("app", 2, "2.0", closed = "2026-03-02")), listOf(Milestone(11, "2.0", true)))
            store.recordReleases(trackers, Day.parse("2026-03-16"))
            assertEquals("2026-03-16 0+1", days(id).last())
        }
    }

    /** product R29, R69: a refresh makes one release of a milestone that two projects of a group share, once: a person who set it aside is not contradicted; and it records what each one counts. */
    @Test
    fun makesTheReleaseOfAGroup() {
        gitLab.addProject("group/app", listOf(item("app", 1, "Autumn"), item("app", 2, "2.0")), listOf(Milestone(11, "2.0", true)))
        gitLab.addProject("group/lib", listOf(item("lib", 1, "Autumn"), item("lib", 2, "Autumn", closed = "2026-03-02")))
        gitLab.addProject("group/site", listOf(item("site", 1)))
        pages { client ->
            client.form("/refresh?back=/product")
            assertEquals(listOf("Autumn" to listOf("app milestone 0", "lib milestone 0")), releases())
            val id = store.productReleases().single().id
            assertEquals(listOf("2+1"), days(id).map { it.substringAfter(' ') })
            assertEquals(listOf("Autumn"), table(client.get("/product").bodyAsText(), "product-releases").map { it[0] })
            client.form("/product/releases/$id/aside", "aside" to "yes")
            client.form("/refresh?back=/product")
            assertEquals(1, releases().size)
            assertTrue(store.productReleases().single().aside)
        }
        assertEquals(0, gitLab.writeAttempts)
    }
}
