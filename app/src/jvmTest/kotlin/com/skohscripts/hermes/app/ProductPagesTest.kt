package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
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
import io.ktor.http.Url
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    private fun reached(product: Product, record: Record? = null): List<Reached> =
        reach(product, product.trackers.map { "token-${it.deliveryTracker.name}" }, dryRuns.take(product.trackers.size), Stores(store, record, emptyList())) { mockClient(fakes.getValue(Url(it).host.substringBefore('.'))) }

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
            categorisationPage(trackers, store, notice, err::add, product.without(Part.BACKLOG)) { "2026-03-18" }
            milestonesPage(trackers, store, notice, err::add, product.without(Part.RELEASES)) { "2026-03-18" }
            reportPage(trackers.first(), store) { LocalDate.parse("2026-03-18") }
            dryRunPages(trackers, store, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, cookie: String = ""): HttpResponse = post(path) {
        header(HttpHeaders.Cookie, cookie)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** The labels that the cache and the tracker of that name give its work item. */
    private fun labels(name: String, number: Long): List<String> = store.workItems("https://$name.example.org/api/v4", "group/$name").single { it.number == number }.labels

    private fun writes() = names.map { fakes.getValue(it).writeAttempts }

    /** What the tracker of that name received and wrote. */
    private fun sent(name: String): List<String> = fakes.getValue(name).writes.map { "${it.method} ${it.path} ${it.body}" }

    private fun criteria(vararg texts: String) = """, "context": {"categorisation": {"criteria": ${texts.map { "\"$it\"" }}}}"""

    /** app and lib with criteria of their own, "Priority" being in both, and site with what [site] gives it. */
    private fun triaged(site: String = ""): Product = productOf(
        JsonObject(example - "categorisation"),
        tracker("app", """, "access": "write"""" + criteria("Priority=priority::", "Theme=theme:", "State=state::")),
        tracker("lib", """, "access": "write"""" + criteria("Team=team:", "Priority=priority::")),
        tracker("site", site),
    )

    /** Gives the tracker of that name, and its cache, those [items] and [milestones]. */
    private fun hold(name: String, items: List<WorkItem>, milestones: List<Milestone> = emptyList()) {
        store.replaceProjectCache("https://$name.example.org/api/v4", "group/$name", items, milestones)
        fakes.getValue(name).addProject("group/$name", items, milestones)
    }

    private fun milestones(name: String): List<Milestone> = store.milestones("https://$name.example.org/api/v4", "group/$name").sortedBy { it.id }

    /** Gives the trackers the same work items in releases of the same titles, the same identifiers and nearly the same dates; app alone has a work item done, which gives its team a pace. */
    private fun holdTheSameReleases() = names.forEach { name ->
        val app = name == "app"
        val thirteen = if (app) WorkItem(13, "Thirteen of app", WorkItemState.CLOSED, "", milestone = "1.0", closedAt = "2026-03-16T09:00:00Z") else WorkItem(13, "Thirteen of $name", WorkItemState.OPEN, "", milestone = "1.0")
        hold(
            name, listOf(WorkItem(12, "Twelve of $name", WorkItemState.OPEN, "", milestone = "1.0"), thirteen, WorkItem(14, "Fourteen of $name", WorkItemState.OPEN, "", milestone = "2.0")),
            listOf(Milestone(1, "1.0", true, "2026-03-01", if (app) "2026-04-30" else "2026-04-15"), Milestone(2, "2.0", true, "2026-04-01", "2026-07-01")),
        )
    }

    /** Gives the trackers the same numbers and the same labels, a day apart, and app the label "priority::9" besides. */
    private fun holdTheSame() = names.forEachIndexed { index, name ->
        fun item(number: Long, title: String, day: Int, vararg labels: String) =
            WorkItem(number, "$title of $name", if (number == 14L) WorkItemState.CLOSED else WorkItemState.OPEN, "", labels = labels.toList(), createdAt = "2026-03-${10 + day + index}T09:00:00Z")
        hold(name, listOf(item(12, "Twelve", 4, "priority::1", "theme:core", "state::qa"), item(13, "Thirteen", 0), item(14, "Fourteen", 2, "priority::2", *listOfNotNull("priority::9".takeIf { name == "app" }).toTypedArray())))
    }

    /** product R43: the list goes tracker after tracker, and what a number names (a parent, a task, a comment, a request, a blocker) is looked for in its tracker alone; a tracker that is only read has no form, one without a scale no priority to miss. */
    @Test
    fun listsTheItemsOfEveryTracker() {
        val own = """, "access": "write", "context": {"dependencies": ${example["dependencies"]}, "workQueues": ${example["workQueues"]}}"""
        val product = productOf(JsonObject(example - "dependencies" - "workQueues" - "categorisation" - "priorities"), tracker("app", own), tracker("lib", """, "access": "write""""), tracker("site"))
        val settings = product.trackers.first().dependencies!!
        val blocked = withBlockedBySection("Intro.", listOf(12), emptyMap(), emptyList(), settings.sectionFormat(Regex("""/issues/(\d+)"""), product.trackers.first().requestLink), Markers(settings.steeringMarkers.start, settings.steeringMarkers.end))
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

    /** product R43: "Categorise" reads each work item with the criteria and the labels of its tracker, adds up the counts of the criteria of one name, lists the rows of every tracker in one order, and sends each list with the form of its row; a tracker without criteria is named. */
    @Test
    fun categorisesOverTheTrackers() {
        holdTheSame()
        val product = triaged()
        pages(product, reached(product)) { client ->
            suspend fun listed(query: String) = rows(client.get("/categorisation$query").bodyAsText().substringAfter("<caption>", "")).drop(1).map { it[0].substringBefore(' ') }
            val html = client.get("/categorisation").bodyAsText()
            val text = visible(html)
            for (said in listOf(
                "app group/app on app.example.org lib group/lib on lib.example.org No categorisation criteria in the profile for: site.",
                "1 of 4", "All 3 Priority 2 Theme 1 State 1 Team 2", "Work items to categorise of app, lib", "Tracker: all",
                "app: State labels that the workflow of the profile does not name: state::qa (1)", "lib: No label yet under: team:", "lib: State labels",
            )) assertTrue(said in text, "$said\n$text")
            assertFalse("of site" in text || "app: No label" in text, text)

            val table = rows(html.substringAfter("<caption>"))
            assertEquals(listOf("Work item", "Tracker", "Author", "Created", "Score", "Fix"), table[0])
            assertEquals(listOf(listOf("lib#12 Twelve of lib", "lib", "1/2"), listOf("lib#13 Thirteen of lib", "lib", "0/2"), listOf("app#13 Thirteen of app", "app", "0/3")), table.drop(1).map { listOf(it[0], it[1], it[4]) })
            // The most recent first over both trackers, then the least filled first.
            assertEquals(listOf("lib#12", "app#12", "lib#13", "app#13"), listed("?complete=1"))
            assertEquals(listOf("app#13", "lib#13", "lib#12", "app#12"), listed("?complete=1&sort=least"))

            // The rank of "missing" is that of the list of the page: a tracker without that criterion has no row, and a rank of none filters nothing.
            assertEquals(listOf(listOf("lib#13", "app#13"), listOf("app#13"), listOf("lib#12", "lib#13"), listOf("lib#12", "lib#13", "app#13")), listOf(0, 1, 3, 9).map { listed("?missing=$it") })
            val lib = client.get("/categorisation?missing=3&tracker=lib").bodyAsText()
            assertTrue("All 2 Priority 1 Theme 0 State 0 Team 2" in visible(lib) && "value=\"3\" aria-pressed=\"true\"" in lib && "Tracker: lib" in visible(lib) && "group/app on" !in visible(lib), lib)
            assertTrue("name=\"back\" value=\"missing=3&amp;tracker=lib\"" in lib, lib)
            assertEquals(listOf("lib#12", "lib#13"), listed("?missing=3&tracker=lib"))
            assertEquals(3, listed("?tracker=app&tracker=lib").size)

            // The browser sends a list with the form it names: that of its row, at the address of its work item.
            val written = Regex("<tr>.*?</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.value }.filter { "<select" in it }.toList()
            assertEquals(3, written.size)
            for (row in written) {
                val (name, number) = Regex("""(\w+)#(\d+)""").find(visible(row))!!.destructured
                val (action, id) = Regex("<form action=\"([^\"]*)\" method=\"post\" id=\"([^\"]*)\">").find(row)!!.destructured
                assertEquals("/categorisation/$name/$number", action)
                assertEquals(setOf(id), Regex(" form=\"([^\"]*)\"").findAll(row).map { it.groupValues[1] }.toSet())
                assertEquals(1, html.split(" id=\"$id\"").size - 1, id)
                assertTrue("aria-label=\"Priority of $name#$number\"" in row && "aria-label=\"Save the labels of $name#$number\"" in row, row)
                // What app alone has is offered to its work items only: a tracker creates the label it is given.
                assertEquals(name == "app", "<option>priority::9</option>" in row, row)
            }
        }

        val apart = triaged(criteria("Priority=priority::") + """, "parts": ["links"]""")
        pages(apart, reached(apart)) { client ->
            val text = visible(client.get("/categorisation?tracker=site").bodyAsText())
            assertTrue("Not in this page, by the profile: site." in text && "All 3" in text && "No categorisation" !in text && "of site" !in text, text)
        }
        val bare = productOf(JsonObject(example - "categorisation"), tracker("app"), tracker("lib"))
        pages(bare, reached(bare)) { client ->
            val text = visible(client.get("/categorisation").bodyAsText())
            assertTrue("lib group/lib on lib.example.org The profile has no categorisation criteria." in text && "Thirteen" !in text, text)
        }
    }

    /** product R43: "Milestones" lists the releases of every tracker in one table, each forecast and overlapped in its tracker alone; what leads to work items names the tracker, what writes is there for each one that HERMES writes to, and the figures of several trackers are never added up. */
    @Test
    fun listsTheMilestonesOfEveryTracker() {
        holdTheSameReleases()
        fun table(html: String) = rows(html.substringAfter("<caption>Milestones of").substringBefore("</table>"))
        fun links(html: String) = Regex("href=\"(/work-items\\?[^\"]*)\"").findAll(html.substringAfter("<main")).map { it.groupValues[1] }.toList()
        fun actions(html: String) = Regex("<form action=\"(/milestones[^\"]*)\" method=\"post\">").findAll(html).map { it.groupValues[1] }.toList()
        fun panels(html: String) = Regex("<details class=\"fold\">\\s*<summary>(.*?)<span class=\"muted\">", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()
        pages { client ->
            val html = client.get("/milestones").bodyAsText()
            val releases = table(html)
            assertEquals(listOf("Title", "Tracker", "Risk", "Progress", "Remaining", "Due date", "Projected end", "Cautious date (P85)", "Edit"), releases[0])
            // The open ones by due date, then by title, whatever their tracker; each counts the work items of its own.
            assertEquals(
                listOf(listOf("1.0", "lib", "0 % 0 of 2 done"), listOf("1.0", "site", "0 % 0 of 2 done"), listOf("1.0", "app", "50 % 1 of 2 done"), listOf("2.0", "app", "0 % 0 of 1 done"), listOf("2.0", "lib", "0 % 0 of 1 done"), listOf("2.0", "site", "0 % 0 of 1 done")),
                releases.drop(1).map { listOf(it[0], it[1], it[3]) },
            )
            // The pace of app projects its releases, of which one overlaps the other: it gives no end to the same releases of lib and of site.
            assertEquals(listOf(false, false, true, true, false, false), releases.drop(1).map { "overlap" in it[2] })
            assertEquals(listOf(true, true, false, false, true, true), releases.drop(1).map { it[6] == "undetermined" })
            assertEquals(listOf(true, false, true, true, true, false), releases.drop(1).map { it[8].startsWith("Edit") })
            assertTrue("aria-label=\"Edit 1.0 · lib\"" in html && "aria-label=\"Edit 1.0 · app\"" in html, html)
            assertEquals(listOf("/milestones/lib/1", "/milestones/app/1", "/milestones/app/2", "/milestones/lib/2", "/milestones/app", "/milestones/lib"), actions(html))
            assertEquals(listOf("Figures", "Roadmap · app", "Roadmap · lib", "Roadmap · site", "New milestone · app", "New milestone · lib"), panels(html))

            // Every link to the work items, in the table and in the roadmaps, names the tracker: "1.0" alone is a release of three.
            assertTrue(links(html).isNotEmpty() && links(html).all { "&amp;tracker=" in it }, "${links(html)}")
            assertTrue("<a href=\"/work-items?state=all&amp;milestone=1.0&amp;tracker=lib\">1.0</a>" in html, html)
            assertEquals(listOf("lib#12", "lib#13"), items(client.get("/work-items?state=all&milestone=1.0&tracker=lib").bodyAsText()))

            val text = visible(html)
            for (said in listOf("app group/app on app.example.org", "site group/site on site.example.org", "Tracker: all", "Milestones of app, lib, site")) assertTrue(said in text, "$said\n$text")
            // One block of figures for each tracker, never a sum.
            val figures = Regex("(app|lib|site) work items a week.*?≈ ([\\d.]+) open milestones (\\d+) with a due date (\\d+)").findAll(text.substringBefore("Milestones of app")).map { it.groupValues.drop(1) }.toList()
            assertEquals(listOf(listOf("app", "2.0", "2", "2"), listOf("lib", "3.0", "2", "2"), listOf("site", "3.0", "2", "2")), figures)

            val lib = client.get("/milestones?tracker=lib").bodyAsText()
            assertEquals(listOf("1.0 lib", "2.0 lib"), table(lib).drop(1).map { "${it[0]} ${it[1]}" })
            assertEquals(listOf("/milestones/lib/1?tracker=lib", "/milestones/lib/2?tracker=lib", "/milestones/lib?tracker=lib"), actions(lib))
            assertEquals(listOf("Roadmap · lib", "New milestone · lib"), panels(lib))
            assertTrue("<section class=\"card\" aria-label=\"Figures\">" in lib && "Tracker: lib" in visible(lib) && "group/app on" !in visible(lib), lib)
        }

        // The page of the work items does not cover site, whose name would filter nothing there; lib has no release here.
        val apart = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "parts": ["backlog"]"""), tracker("site", """, "parts": ["releases"]"""))
        pages(apart, reached(apart)) { client ->
            val html = client.get("/milestones").bodyAsText()
            assertEquals(listOf("1.0 site", "1.0 app", "2.0 app", "2.0 site"), table(html).drop(1).map { "${it[0]} ${it[1]}" })
            assertTrue("Not in this page, by the profile: lib." in visible(html), html)
            assertEquals(setOf("app"), links(html).map { it.substringAfter("tracker=") }.toSet())
        }
        for (name in names) hold(name, emptyList())
        pages { client ->
            val text = visible(client.get("/milestones").bodyAsText())
            assertTrue("lib: The history of the tracker was never read" in text && "No milestone in the cache. New milestone · app" in text && "Figures" !in text, text)
        }
    }

    /** product R43: a release of the weekly report leads to the work items of its tracker alone, and nowhere when their page does not cover it. */
    @Test
    fun leadsFromTheReportToItsTracker() {
        holdTheSameReleases()
        fun releases(html: String) = html.substringAfter("<h2>Ongoing releases").substringBefore("<h2")
        pages { client ->
            val html = client.get("/report").bodyAsText()
            assertEquals(listOf("1.0", "2.0").map { "/work-items?milestone=$it&amp;tracker=app" }, Regex("href=\"(/work-items\\?[^\"]*)\"").findAll(html.substringAfter("<main")).map { it.groupValues[1] }.toList())
        }
        val apart = productOf(example, tracker("app", """, "parts": ["report"]"""), tracker("lib"))
        pages(apart, reached(apart)) { client ->
            val html = client.get("/report").bodyAsText()
            assertTrue("<span class=\"mono\">1.0</span>" in releases(html) && "/work-items?" !in html.substringAfter("<main"), html)
        }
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
        val addresses = listOf(
            "/work-items", "/work-items?state=all&milestone=0.1", "/work-items?tracker=app&search=12", "/work-items.csv", "/work-items.csv?search=12",
            "/categorisation", "/categorisation?days=14&missing=1&complete=1&sort=least&tracker=app", "/milestones", "/milestones?tracker=app",
        )
        val answers = listOf(listed, named).map { product ->
            val answers = mutableListOf<String>()
            pages(product, reached(product)) { client -> for (address in addresses) answers += client.get(address).bodyAsText() }
            answers
        }
        assertEquals(answers[1], answers[0])
        for (page in answers[0].filter { "<html" in it }) assertFalse("Tracker" in page || "app#1" in page || "Not in this page" in page || "tracker=" in page, page)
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

    /** product R4: the fix of a row of "Categorise" reaches the tracker of that row alone, with its token, its criteria, its dry run and its access; a number alone, a name that is none and a tracker outside the page have no fix. */
    @Test
    fun fixesTheRowOfItsTracker() {
        holdTheSame()
        val product = triaged(criteria("Priority=priority::"))
        fun held(but: String) = (names - but).map { store.workItems("https://$it.example.org/api/v4", "group/$it") }
        pages(product, reached(product)) { client ->
            val others = held(but = "lib")
            // Its number and its labels are those of the row 13 of the two others; the theme is a criterion of app only.
            val answer = client.form("/categorisation/lib/13", "label" to "priority::1", "label" to "theme:core", "back" to "missing=0&tracker=lib&tracker=other")
            assertEquals(HttpStatusCode.SeeOther to "/categorisation?missing=0&tracker=lib", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("Work item lib#13 categorised." to false, notice.take()?.let { it.text to it.failed })
            // Each fake refuses any token but its own.
            assertEquals(listOf("PUT /api/v4/projects/group%2Flib/issues/13 {\"add_labels\":\"priority::1\"}"), sent("lib"))
            assertEquals(listOf(0, 1, 0), writes())
            assertEquals(others to listOf("priority::1"), held(but = "lib") to labels("lib", 13))

            dryRuns[1].turn(true)
            client.form("/categorisation/lib/12", "label" to "priority::2")
            assertEquals("Dry run, nothing was sent. lib#12: labels added: priority::2; labels removed: priority::1.", notice.take()?.text)
            client.form("/categorisation/app/12", "label" to "priority::2")
            assertEquals("Work item app#12 categorised.", notice.take()?.text)
            assertEquals(listOf(1, 1, 0), writes())
            assertEquals(listOf("priority::1" to 1, "priority::2" to 1), listOf("lib", "app").map { name -> labels(name, 12).single { it.startsWith("priority") } to sent(name).size })
            dryRuns[1].turn(false)

            // site is only read: its row has no list, and a form sent all the same reaches nothing.
            val site = client.get("/categorisation?tracker=site").bodyAsText()
            assertTrue("site#13 Thirteen of site" in visible(site) && "form=\"fix-" !in site && "/categorisation/site" !in site, site)
            client.form("/categorisation/site/13", "label" to "priority::1")
            assertEquals("Work item site#13 not changed: site is read-only in the profile" to true, notice.take()?.let { it.text to it.failed })
            assertEquals(listOf("categorise: Work item site#13 not changed: site is read-only in the profile"), err)

            for (address in listOf("/categorisation/13", "/categorisation/other/13", "/categorisation/lib/14", "/categorisation/lib/99")) {
                assertEquals(HttpStatusCode.NotFound, client.form(address, "label" to "priority::2").status, address)
            }
            assertEquals(listOf(1, 1, 0), writes())
        }
        for (outside in listOf("", criteria("Priority=priority::") + """, "parts": ["links"]""")) {
            val product = triaged(outside)
            pages(product, reached(product)) { client -> assertEquals(HttpStatusCode.NotFound, client.form("/categorisation/site/13", "label" to "priority::1").status, outside) }
        }
    }

    /** product R4: a milestone is created and changed in the tracker that the address names alone, with its token, its dry run and its access, and the cache of no other is read again; an identifier alone, a name that is none and a tracker outside the page have no milestone. */
    @Test
    fun writesTheMilestonesOfItsTracker() {
        holdTheSameReleases()
        fun held(but: String) = (names - but).map(::milestones)
        pages { client ->
            val others = held(but = "lib")
            // Its identifier and its title are those of the first milestone of the two others.
            val answer = client.form("/milestones/lib/1?tracker=lib&tracker=other", "title" to "1.0.1", "dueDate" to "2026-05-31")
            assertEquals(HttpStatusCode.SeeOther to "/milestones?tracker=lib", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("lib: Milestone 1.0.1 changed." to false, notice.take()?.let { it.text to it.failed })
            assertEquals("/milestones", client.form("/milestones/lib", "title" to "3.0").headers[HttpHeaders.Location])
            assertEquals("lib: Milestone 3.0 created." to false, notice.take()?.let { it.text to it.failed })
            // lib alone has the identifier 3: it is looked for in the milestones of the tracker of the address.
            client.form("/milestones/lib/3", "title" to "3.1")
            assertEquals("lib: Milestone 3.1 changed.", notice.take()?.text)
            // Each fake refuses any token but its own.
            val project = "/api/v4/projects/group%2Flib/milestones"
            assertEquals(listOf("PUT $project/1", "POST $project", "PUT $project/3"), sent("lib").map { it.substringBefore(" {") })
            assertEquals(listOf(0, 3, 0), writes())
            assertEquals(others to listOf("1.0.1", "2.0", "3.1"), held(but = "lib") to milestones("lib").map { it.title })

            dryRuns[1].turn(true)
            client.form("/milestones/lib/2", "title" to "2.0", "state" to "close")
            assertEquals("lib: Dry run, nothing was sent. Milestone 2.0: start date 2026-04-01 → -; due date 2026-07-01 → -; closed.", notice.take()?.text)
            client.form("/milestones/app/2", "title" to "2.0", "state" to "close")
            assertEquals("app: Milestone 2.0 changed.", notice.take()?.text)
            assertEquals(listOf(1, 3, 0), writes())
            assertEquals(listOf(false, true, true), names.map { name -> milestones(name).single { it.id == 2L }.open })
            dryRuns[1].turn(false)

            // site is only read: a form sent all the same reaches nothing.
            client.form("/milestones/site/1", "title" to "1.0.1")
            assertEquals("site: The milestone could not be saved: site is read-only in the profile." to true, notice.take()?.let { it.text to it.failed })
            client.form("/milestones/site", "title" to "3.0")
            assertEquals(List(2) { "milestones: site: The milestone could not be saved: site is read-only in the profile." }, err)
            client.form("/milestones/lib", "title" to " ")
            assertEquals("lib: A milestone needs a title.", notice.take()?.text)

            for (address in listOf("/milestones", "/milestones/1", "/milestones/other", "/milestones/other/1", "/milestones/lib/99", "/milestones/app/3")) {
                assertEquals(HttpStatusCode.NotFound, client.form(address, "title" to "3.0").status, address)
            }
        }
        val apart = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "parts": ["backlog"]"""))
        pages(apart, reached(apart)) { client ->
            for (address in listOf("/milestones/lib", "/milestones/lib/1")) assertEquals(HttpStatusCode.NotFound, client.form(address, "title" to "4.0").status, address)
        }
        assertEquals(listOf(1, 3, 0), writes())
    }

    /** product R8: what a change of a milestone reads again, and what the histories give, are recorded in the learning base for their tracker and for no other. */
    @Test
    fun recordsEachTrackerApart() {
        val written = listOf("app", "lib")
        for (name in names) fakes.getValue(name).addHistory("group/$name", 12, labels = listOf(HistoryEvent(1, true, "2026-03-01T08:00:00Z", "of $name")))
        val folder = createTempDirectory("product-pages-record")
        openRecord(product.recorded().first(), folder, err = {})!!.use { record ->
            val trackers = reached(product, record)
            pages(product, trackers) { client ->
                for (name in written) client.form("/milestones/$name", "title" to "3.0")
                readHistories(trackers, store, err::add)
            }
        }
        LearningStore.open(folder.resolve(LEARNING_FILE)).use { base ->
            for (name in written) {
                val address = "https://$name.example.org/api/v4"
                assertEquals(listOf("Twelve of $name", "Thirteen of $name"), base.items(address, "group/$name").map { it.title })
                assertEquals(listOf("of $name"), base.events(address, "group/$name").map { it.value })
            }
            // Nothing read site again: the base holds none of its work items.
            assertEquals(written.map { "group/$it" }, base.projects().map { it.project })
        }
        assertEquals(emptyList(), err)
    }

    /** product R4: the address of a tracker asks for the right that the page of one tracker asks for, and the connector of each refuses a role without it, whatever a page lets through. */
    @Test
    fun refusesWhatTheRoleMayNotWrite() = testApplication {
        holdTheSameReleases()
        val product = triaged()
        val trackers = reached(product)
        val roles = RoleStore(store, rounds = 1)
        // "Writer" writes the work items and no milestone, "Manager" the milestones and no work item.
        val rights = mapOf("Admin" to Permission.entries, "Writer" to READER + Permission.WORK_ITEMS_WRITE, "Manager" to READER + Permission.PROJECT_MANAGE, "Reader" to READER)
        roles.save(rights.mapValues { (name, own) -> roles.role(own, name) })
        application {
            install(RoleGate) { this.roles = roles }
            categorisationPage(trackers, store, notice, err::add)
            milestonesPage(trackers, store, notice, err::add)
        }
        val client = createClient { followRedirects = false }
        val forms = listOf("/categorisation/lib/13" to ("label" to "priority::1"), "/milestones/lib" to ("title" to "3.0"), "/milestones/lib/1" to ("title" to "1.0.1"))
        suspend fun answers(role: String) = forms.map { (path, field) -> client.form(path, field, cookie = "$SESSION_COOKIE=${roles.cookie(role)}").status.value }
        assertEquals(listOf(403, 403, 403) to listOf(0, 0, 0), answers("Reader") to writes())
        assertEquals(listOf(303, 403, 403) to listOf(0, 1, 0), answers("Writer") to writes())
        assertEquals(listOf(403, 303, 303) to listOf(0, 3, 0), answers("Manager") to writes())

        for (one in trackers.dropLast(1)) for (write in listOf<suspend () -> Any>({ one.tracker.update(12, WorkItemChange(addLabels = listOf("seen"))) }, { one.tracker.createMilestone(MilestoneChange("3.0")) })) {
            val refused = assertFailsWith<TrackerException> { withContext(CurrentRole(setOf("links.write"))) { write() } }
            assertTrue("the current role may not write to the tracker" in refused.message.orEmpty(), refused.message)
        }
        assertEquals(listOf(0, 3, 0), writes())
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
