package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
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

/** The pages over a product of three trackers, app and lib, which HERMES writes to, and site, which it reads; each has a work item 12. */
class ProductPagesTest {
    private val store = LocalStore.open(createTempDirectory("product-pages").resolve("local.db"))
    private val err = mutableListOf<String>()
    private val notice = Notice()
    private val names = listOf("app", "lib", "site")
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val product = run {
        val lib = """, "access": "write", "context": {"dependencies": {"workflowStates": ["todo", "doing"]}, "workQueues": {"solvableState": "todo"}}"""
        productOf(example, tracker("app", """, "access": "write""""), tracker("lib", lib), tracker("site"))
    }
    private val fakes = names.associateWith { name ->
        val items = listOf(WorkItem(12, "Twelve of $name", WorkItemState.OPEN, ""), WorkItem(13, "Thirteen of $name", WorkItemState.OPEN, ""))
        val milestones = if (name == "app") listOf(Milestone(1, "0.1", true)) else listOf(Milestone(1, "2.0", true))
        store.replaceProjectCache("https://$name.example.org/api/v4", "group/$name", items, milestones)
        FakeGitLab("token-$name").apply { addProject("group/$name", items, milestones) }
    }
    private val dryRuns = product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }
    private val trackers = reached(product)

    private fun tracker(name: String, more: String = "") = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$name.example.org/api/v4", "project": "group/$name"$more}"""

    /** The product of those [trackers], whose conventions are those of [shared], without the address of the items of one project (product R5). */
    private fun productOf(shared: JsonObject, vararg trackers: String): Product {
        val conventions = shared + listOfNotNull(shared["dependencies"]?.let { "dependencies" to JsonObject(it.jsonObject - "workItemAddress") })
        return parseProduct("${JsonObject(conventions - "deliveryTracker" - "requestTracker" + ("product" to Json.parseToJsonElement("""{"trackers": ${trackers.toList()}}""")))}")
    }

    private fun reached(product: Product): List<Reached> =
        reach(product, product.trackers.map { "token-${it.deliveryTracker.name}" }, dryRuns.take(product.trackers.size), Stores(store, null, emptyList())) { mockClient(fakes.getValue(Url(it).host.substringBefore('.'))) }

    private fun setting(name: String, key: String, value: String) = store.saveSetting("https://$name.example.org/api/v4", "group/$name", key, value)

    /** The rows of the list of the work items: the cells by the name of their column. */
    private fun list(html: String): List<Map<String, String>> =
        rows(html.substringAfter("<caption>Work items of")).let { table -> table.drop(1).map { table.first().zip(it).toMap() } }

    /** The trackers of the list, in its order, each with its numbers. */
    private fun items(html: String): List<String> = list(html).map { it.getValue("Item").removePrefix("↳").trim() }

    @AfterTest
    fun close() = store.close()

    private fun pages(product: Product = this.product, trackers: List<Reached> = this.trackers, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            backlogPage(trackers, store, notice, product.without(Part.BACKLOG)) { LocalDate.parse("2026-03-18") }
            backlogEdit(trackers, store, notice, err::add)
            dryRunPages(trackers, store, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>): HttpResponse =
        post(path) { setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } })) }

    /** The labels that the cache and the tracker of that name give its work item. */
    private fun labels(name: String, number: Long): List<String> = store.workItems("https://$name.example.org/api/v4", "group/$name").single { it.number == number }.labels

    private fun writes() = names.map { fakes.getValue(it).writeAttempts }

    /** product R43: the list goes tracker after tracker, and what a number names (a parent, a task, a comment, a request, a blocker) is looked for in its tracker alone; a tracker that is only read has no form, one without a scale no priority to miss. */
    @Test
    fun listsTheItemsOfEveryTracker() {
        val own = """, "access": "write", "context": {"dependencies": ${example["dependencies"]}, "workQueues": ${example["workQueues"]}}"""
        val product = productOf(JsonObject(example - "dependencies" - "workQueues" - "categorisation" - "priorities"), tracker("app", own), tracker("lib", """, "access": "write""""), tracker("site"))
        val settings = product.trackers.first().dependencies!!
        val blocked = withBlockedBySection("Intro.", listOf(12), emptyMap(), emptyList(), settings.sectionFormat(Regex("""/issues/(\d+)""")), Markers(settings.steeringMarkers.start, settings.steeringMarkers.end))
        store.replaceProjectCache(
            "https://app.example.org/api/v4", "group/app",
            listOf(WorkItem(12, "Twelve of app", WorkItemState.OPEN, "", labels = listOf("priority::1", "theme:core")), WorkItem(13, "Thirteen of app", WorkItemState.OPEN, "", description = blocked)),
            listOf(Milestone(1, "0.1", true)),
        )
        setting("app", "links", """[{"request": 7, "workItems": [12]}]""")
        setting("lib", "hierarchy", """{"parents": {"13": 12}, "tasks": {"12": [{"number": 40, "title": "A task of lib", "open": true}]}, "lastComments": {"12": {"author": "ana", "day": "2026-03-01", "excerpt": "Soon."}}, "read": 3}""")
        pages(product, reached(product)) { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(listOf("app#12", "app#13", "lib#12", "lib#40", "lib#13", "site#12", "site#13"), items(html))
            val cells = list(html).associateBy { it.getValue("Item").removePrefix("↳").trim() }
            assertEquals(listOf("app", "app", "lib", "lib", "lib", "site", "site"), list(html).map { it["Tracker"] })
            assertEquals("request Twelve of app", cells.getValue("app#12")["Title"])
            assertEquals("Twelve of lib 1 child Last comment (ana, 2026-03-01): Soon.", cells.getValue("lib#12")["Title"])
            assertEquals("Thirteen of lib child of lib#12", cells.getValue("lib#13")["Title"])
            assertEquals("A task of lib task of lib#12", cells.getValue("lib#40")["Title"])
            assertEquals(listOf("Twelve of site", "Thirteen of app"), listOf("site#12", "app#13").map { cells.getValue(it)["Title"] })
            // app alone has a scale and themes: its other item misses a theme, those of lib and site miss none.
            assertEquals(listOf("1" to "core", "–" to "missing", "" to "", "" to ""), listOf("app#12", "app#13", "lib#12", "site#13").map { cells.getValue(it).getValue("Priority") to cells.getValue(it).getValue("Theme") })

            assertEquals(listOf("app#12", "app#13", "lib#12", "lib#13"), Regex("name=\"item\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toList())
            assertEquals(listOf("app/12", "app/13", "lib/12", "lib/13"), Regex("href=\"/work-items/([^\"]*)/edit\"").findAll(html).map { it.groupValues[1] }.distinct().toList())
            // Once folded, the column "Tracker" would repeat what the number says.
            assertFalse("folded-name\">Tracker" in html, html)
            assertTrue("aria-label=\"Select lib#12\"" in html && "aria-label=\"Edit lib#12\"" in html, html)
            assertTrue("name=\"milestone\"" in html.substringAfter("<fieldset>") && listOf("0.1", "2.0").all { "<option value=\"$it\">" in html.substringAfter("<fieldset>") }, html)

            val text = visible(html)
            for (said in listOf(
                "app group/app on app.example.org", "lib group/lib on lib.example.org", "6 work items · 1 tracked request (17 %)", "Open 6",
                "lib Hierarchy at the last refresh: 3 work items read", "Among the 6 open work items: 6 without milestone", "app#13 Thirteen of app core".removeSuffix(" core"),
            )) assertTrue(said in text, "$said\n$text")
            assertFalse("Not in this page" in text, text)
        }
    }

    /** product R43: the filter "Tracker" keeps the trackers of the address on the page, in its links and in its export; all of them, or a name that is none, filter nothing. */
    @Test
    fun filtersByTracker() = pages { client ->
        val html = client.get("/work-items?tracker=site&tracker=lib&milestone=&state=all").bodyAsText()
        assertEquals(listOf("lib#12", "lib#13", "site#12", "site#13"), items(html))
        val text = visible(html)
        for (said in listOf("4 of 6 work items", "All 4", "Tracker: lib, site", "Tracker: lib ·")) assertTrue(said in text, "$said\n$text")
        assertFalse("group/app on" in text, text)
        assertEquals(listOf("app" to false, "lib" to true, "site" to true), Regex("name=\"tracker\" value=\"([^\"]*)\"( checked=\"checked\")?").findAll(html).map { it.groupValues[1] to it.groupValues[2].isNotEmpty() }.toList())
        assertTrue("href=\"/work-items/lib/12/edit?state=all&amp;tracker=lib&amp;tracker=site\"" in html, html)
        assertTrue("href=\"/work-items?state=all&amp;tracker=site\"" in html, html)

        // The change of the selection, and the edit of one, return to the same trackers.
        val back = client.form("/work-items/bulk?state=all&tracker=lib&tracker=site", "item" to "lib#12", "addLabels" to "seen").headers[HttpHeaders.Location]
        assertEquals("/work-items?state=all&tracker=lib&tracker=site", back)

        // One title in two trackers is two releases, each with its dashboard.
        val release = visible(client.get("/work-items?milestone=2.0").bodyAsText())
        for (heading in listOf("Version 2.0 · lib", "Version 2.0 · site")) assertTrue(heading in release, "$heading\n$release")
        assertFalse("· app" in release, release)

        for (whole in listOf("", "?tracker=", "?tracker=other", "?tracker=app&tracker=lib&tracker=site")) {
            assertEquals(6, items(client.get("/work-items$whole").bodyAsText()).size, whole)
            assertFalse("Clear all" in client.get("/work-items$whole").bodyAsText(), whole)
        }

        val export = client.get("/work-items.csv?tracker=site&tracker=lib").bodyAsText().drop(1).lines().filter(String::isNotEmpty)
        assertTrue(export.first().startsWith("tracker;number;title;"), export.first())
        assertEquals(listOf("lib;12", "lib;13", "site;12", "site;13"), export.drop(1).map { it.split(';').take(2).joinToString(";") })
        assertEquals(7, client.get("/work-items.csv").bodyAsText().lines().count(String::isNotEmpty))
    }

    /** product R48: a page covers the trackers that take part in it, offers no other, and names those that the profile leaves out. */
    @Test
    fun coversTheTrackersOfEachPart() {
        val requests = """{"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
        val product = productOf(example, tracker("app", """, "access": "write""""), tracker("lib"), tracker("site", """, "parts": ["links"]"""), requests)
        pages(product, reached(product)) { client ->
            for (address in listOf("/work-items", "/work-items?tracker=site")) {
                val html = client.get(address).bodyAsText()
                assertEquals(listOf("app#12", "app#13", "lib#12", "lib#13"), items(html), address)
                assertTrue("Not in this page, by the profile: site, requests." in visible(html), html)
                assertFalse("value=\"site\"" in html, html)
            }
            assertFalse("of site" in client.get("/work-items.csv").bodyAsText())
        }
        val none = productOf(example, tracker("site", """, "parts": ["links"]"""))
        pages(none, reached(none)) { client ->
            val html = client.get("/work-items").bodyAsText()
            assertTrue("Not in this page, by the profile: site." in visible(html), html)
            assertFalse("<table" in html || "Twelve" in html, html)
        }
    }

    /** product R2: a product of one tracker, with a request tracker, has the page and the export of a profile that names the same trackers. */
    @Test
    fun changesNothingForOneTracker() {
        val request = """{"provider": "redmine", "apiUrl": "https://requests.example.org"}"""
        val listed = productOf(example, tracker("app", """, "access": "write""""), request.dropLast(1) + """, "name": "requests", "project": "example", "role": "requests"}""")
        val address = Json.parseToJsonElement("""{"provider": "gitlab", "apiUrl": "https://app.example.org/api/v4", "project": "group/app"}""")
        val conventions = example + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))
        val named = parseProduct("${JsonObject(conventions + mapOf("deliveryTracker" to address, "requestTracker" to Json.parseToJsonElement(request)))}")
        val addresses = listOf("/work-items", "/work-items?state=all&milestone=0.1", "/work-items?tracker=app&search=12", "/work-items.csv", "/work-items.csv?search=12")
        val answers = listOf(listed, named).map { product ->
            val answers = mutableListOf<String>()
            pages(product, reached(product)) { client -> for (address in addresses) answers += client.get(address).bodyAsText() }
            answers
        }
        assertEquals(answers[1], answers[0])
        assertFalse("Tracker" in answers[0][0] || "app#12" in answers[0][0] || "Not in this page" in answers[0][0], answers[0][0])
        assertTrue(answers[0][3].drop(1).startsWith("number;title;"), answers[0][3])
    }

    /** product R4: the edit of a work item is at the address of its tracker, in the words of that tracker, and reaches no other; a number alone, and a tracker that HERMES only reads, have none. */
    @Test
    fun writesToTheTrackerOfTheItem() = pages { client ->
        val html = client.get("/work-items/lib/12/edit").bodyAsText()
        assertTrue("<h1>lib#12 Twelve of lib</h1>" in html, html)
        assertTrue("<form action=\"/work-items/lib/12\" method=\"post\">" in html, html)
        for (own in listOf("todo", "doing", "2.0")) assertTrue("<option value=\"$own\">" in html, own)
        for (other in product.trackers.first().dependencies!!.workflowStates + "0.1") assertFalse("<option value=\"$other\">" in html, other)

        assertEquals(HttpStatusCode.SeeOther, client.form("/work-items/lib/12", "state" to "doing").status)
        assertEquals("lib#12 changed.", notice.take()?.text)
        assertEquals(listOf(0, 1, 0), writes())
        assertEquals(listOf(emptyList(), listOf("doing"), emptyList()), names.map { labels(it, 12) })

        for (address in listOf("/work-items/12", "/work-items/other/12", "/work-items/lib/99")) {
            assertEquals(HttpStatusCode.NotFound, client.get("$address/edit").status, address)
            assertEquals(HttpStatusCode.NotFound, client.form(address, "addLabels" to "seen").status, address)
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/work-items/site/12/edit").status)
        client.form("/work-items/site/12", "addLabels" to "seen")
        assertEquals("The change of site#12 failed: site is read-only in the profile.", notice.take()?.text)
        assertEquals(listOf(0, 1, 0), writes())
    }

    /** product R4: the change of several work items is written to the tracker of each, with its own milestones; what a tracker lacks is said, and a number alone selects nothing. */
    @Test
    fun changesTheItemsOfSeveralTrackers() = pages { client ->
        val both = arrayOf("item" to "app#12", "item" to "lib#12")
        assertEquals("/work-items", client.form("/work-items/bulk", *both, "item" to "13", "addLabels" to "seen").headers[HttpHeaders.Location])
        assertEquals("Changed: 2. Already as asked: 0." to false, notice.take()?.let { it.text to it.failed })
        assertEquals(listOf(1, 1, 0), writes())
        assertEquals(listOf(listOf("seen"), listOf("seen"), emptyList()), names.map { labels(it, 12) })
        assertEquals(listOf(emptyList(), emptyList(), emptyList<String>()), names.map { labels(it, 13) })

        // "0.1" is a milestone of app: lib says that it has none of that name, and its item is not "already as asked".
        client.form("/work-items/bulk", *both, "milestone" to "0.1")
        assertEquals("Changed: 1. Already as asked: 0. lib has no milestone 0.1." to true, notice.take()?.let { it.text to it.failed })
        client.form("/work-items/bulk", *both, "item" to "site#12", "addLabels" to "late")
        assertEquals("Changed: 2. Already as asked: 0. Failed: site#12 (site is read-only in the profile)." to true, notice.take()?.let { it.text to it.failed })
        assertEquals(listOf("edit: site#12: site is read-only in the profile"), err)
        assertEquals(listOf(3, 2, 0), writes())
    }

    /** product R4: each tracker follows its own dry run; the page of what was held back has a block for each one that held its writes, and says what the others received. */
    @Test
    fun holdsTheWritesOfEachTracker() = pages { client ->
        dryRuns[1].turn(true)
        val both = arrayOf("item" to "app#12", "item" to "lib#12", "addLabels" to "seen")
        assertEquals(HELD_PAGE, client.form("/work-items/bulk", *both).headers[HttpHeaders.Location])
        assertEquals(listOf(1, 0, 0), writes())
        val one = visible(client.get(HELD_PAGE).bodyAsText())
        assertTrue("Changed: 1. Already as asked: 0." in one, one)
        assertTrue("lib#12 Twelve of lib" in one, one)
        assertFalse("Twelve of app" in one, one)

        dryRuns[0].turn(true)
        client.form("/work-items/bulk", "item" to "app#13", "item" to "lib#13", "addLabels" to "seen")
        val all = visible(client.get(HELD_PAGE).bodyAsText())
        for (row in listOf("app group/app on app.example.org", "app#13 Thirteen of app", "lib group/lib on lib.example.org", "lib#13 Thirteen of lib")) assertTrue(row in all, "$row\n$all")
        assertFalse("Changed:" in all, all)

        // The last operation alone is shown, whichever tracker held it.
        dryRuns[0].turn(false)
        client.form("/work-items/bulk", "item" to "lib#12", "addLabels" to "later")
        assertFalse("Thirteen" in visible(client.get(HELD_PAGE).bodyAsText()))
        assertEquals(listOf(1, 0, 0), writes())
    }
}
