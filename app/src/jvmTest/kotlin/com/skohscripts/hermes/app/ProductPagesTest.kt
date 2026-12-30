package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.RunDuration
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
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
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.Locale
import com.skohscripts.hermes.core.report.reportPeriodStats
import com.skohscripts.hermes.core.report.reportWindow
import kotlin.random.Random
import kotlinx.datetime.LocalDate as KDay
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import io.ktor.http.HttpMethod
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** The pages over a product of three trackers, app and lib, which HERMES writes to, and site, which it reads; each has a work item 12. */
class ProductPagesTest {
    private val database = createTempDirectory("product-pages").resolve("local.db")
    private val store = LocalStore.open(database)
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
        // First read long before the days of the tests: the report knows the days of its entries (weekly-report R12).
        store.saveSetting("https://$name.example.org/api/v4", "group/$name", "firstReadOn", "2024-01-01")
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

    /** The trackers of [product] as HERMES reaches them, each with its token but the one [without]. */
    private fun reached(product: Product, record: Record? = null, without: String? = null): List<Reached> =
        reach(product, product.trackers.map { one -> LiveSecret("token-${Url(one.deliveryTracker.apiUrl).host.substringBefore('.')}".takeIf { one.deliveryTracker.name != without }.orEmpty()) }, dryRuns.take(product.trackers.size), Stores(store, record, emptyList())) { mockClient(fakes.getValue(Url(it).host.substringBefore('.'))) }

    /** What a person said of the labels of the tracker of that name (product R65), and what is kept of it. */
    private fun said(name: String, vararg said: Pair<String, String?>) = store.saveSubjectLabels("https://$name.example.org/api/v4", "group/$name", said.toMap())
    private fun said(name: String) = store.subjectLabels("https://$name.example.org/api/v4", "group/$name")

    private fun setting(name: String, key: String, value: String) = store.saveSetting("https://$name.example.org/api/v4", "group/$name", key, value)

    /** The rows of the list of the work items: the cells by the name of their column. */
    private fun list(html: String): List<Map<String, String>> =
        rows(html.substringAfter("<caption>Work items of")).let { table -> table.drop(1).map { table.first().zip(it).toMap() } }

    /** The trackers of the list, in its order, each with its numbers. */
    private fun items(html: String): List<String> = list(html).map { it.getValue("Item").removePrefix("↳").trim() }

    /** The titles of the folded panels of a page. */
    private fun panels(html: String): List<String> = Regex("<details class=\"fold\" id=\"[a-z-]+\">\\s*<summary>(.*?)<span class=\"muted\">", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()

    /** forecast R35: in a product of several trackers, a release has a page in each tracker that knows it, and none without the name of one. */
    @Test
    fun hasOnePageForEachTracker() = pages { client ->
        for (name in listOf("lib", "site")) {
            val html = client.get("/milestones/$name/2.0").bodyAsText()
            assertTrue("<h1>Release 2.0 · $name</h1>" in html, html)
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/milestones/app/2.0").status)
        val alone = client.get("/milestones/2.0")
        assertEquals(HttpStatusCode.NotFound, alone.status)
        assertTrue("HERMES knows no release of this name" in alone.bodyAsText())
        val table = client.get("/milestones").bodyAsText()
        for (address in listOf("/milestones/app/0.1", "/milestones/lib/2.0", "/milestones/site/2.0")) assertTrue("href=\"$address\"" in table, table)
    }

    @AfterTest
    fun close() = store.close()

    private fun pages(product: Product = this.product, trackers: List<Reached> = this.trackers, share: Pair<RoleStore, ShareLink>? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            if (share != null) install(RoleGate) {
                roles = share.first
                this.share = share.second
            }
            backlogPage(trackers, store, notice, product.without(Part.BACKLOG)) { LocalDate.parse("2026-03-18") }
            backlogEdit(trackers, store, notice, err::add)
            categorisationPage(trackers, store, notice, err::add, product.without(Part.BACKLOG)) { "2026-03-18" }
            milestonesPage(trackers, store, notice, err::add, product.without(Part.RELEASES)) { "2026-03-18" }
            themesPages(trackers, store, notice, err::add, product.without(Part.BACKLOG))
            toDoPage(trackers, store, notice, product.without(Part.QUEUES)) { LocalDate.parse("2026-03-18") }
            releaseNotesPages(trackers, store, notice, err::add, product.without(Part.RELEASES)) { "2026-03-18" }
            reportPage(trackers, store, notHere = product.without(Part.REPORT)) { LocalDate.parse("2026-03-18") }
            insightsPage(Insights(trackers, store), store, notice, product.without(Part.BACKLOG))
            refreshRoute(trackers, store, notice, err::add)
            dryRunPages(trackers, store, notice)
            val first = trackers.linked
            val links = LinkSync(first.profile, store, first.dryRun, requests.takeIf { first.profile.requestTracker != null }, err::add, first.tracker, Journal(store, first.profile), tracking = first::tracking)
            syncPage(trackers, store, notice, links, err::add, patience = Duration.INFINITE, ticks = ticks, now = { clock.also { clock = it.plusSeconds(60) } })
            historyPage(trackers, store)
            productPage(trackers, store, notice) { LocalDate.parse("2026-03-18") }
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

    /** Gives the trackers the same numbers and the same tree of themes; app alone has a work item done, the theme "billing" and the work item 99, which the 13 of each waits for. */
    private fun holdTheSameThemes() = names.forEach { name ->
        val app = name == "app"
        fun item(number: Long, title: String, vararg labels: String, open: Boolean = true, description: String = "") =
            WorkItem(number, "$title of $name", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://$name.example.org/items/$number", labels = labels.toList(), description = description)
        hold(
            name, listOf(
                item(12, "Twelve", "theme:core"), item(13, "Thirteen", "theme:core:api", description = "## Blocked by\n\n#12\n#99\nhttps://lib.example.org/tickets/7\n"), item(14, "Fourteen", "theme:core", open = !app), item(15, "Fifteen"),
                if (app) item(99, "Ninety-nine", "theme:billing") else item(16, "Sixteen", "theme:docs"),
            ),
        )
    }

    /** Gives the trackers the same numbers and the same labels, a day apart, and app the label "priority::9" besides. */
    private fun holdTheSame() = names.forEachIndexed { index, name ->
        fun item(number: Long, title: String, day: Int, vararg labels: String) =
            WorkItem(number, "$title of $name", if (number == 14L) WorkItemState.CLOSED else WorkItemState.OPEN, "", labels = labels.toList(), createdAt = "2026-03-${10 + day + index}T09:00:00Z")
        hold(name, listOf(item(12, "Twelve", 4, "priority::1", "theme:core", "state::qa"), item(13, "Thirteen", 0), item(14, "Fourteen", 2, "priority::2", *listOfNotNull("priority::9".takeIf { name == "app" }).toTypedArray())))
    }

    /** The time that the progress of a synchronisation reads, and the instant it is kept at: a minute later at each one. */
    private val ticks = TestTimeSource()
    private var clock = Instant.parse("2026-03-18T09:00:00Z")

    /** The request 101, not finished, of the request tracker of [steered]. */
    private val requests = StubRequests(mutableMapOf(101L to Request(101, "Export for all", "New", "Batch A", "0.2")), emptyMap())

    /** app, lib and site with a request tracker; lib says in its own words what blocks a work item, and [more] of the context of lib. */
    private fun steered(more: String = ""): Product = productOf(
        example, tracker("app", """, "access": "write""""),
        tracker("lib", """, "access": "write", "context": {"dependencies": {"headings": ["Waits for"], "blockedLabel": "waiting", "workflowStates": ["todo", "doing"], "fallbackState": "todo"}$more}"""),
        tracker("site"), """{"name": "tickets", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}""",
    )

    /** Gives the trackers the same numbers, where the 13 of each waits for its 12, in the words of the tracker; the request 101 is linked to the 12 of app, and the 14 that lib alone has names it. */
    private fun holdTheSameBlockers() {
        for (name in names) {
            fun item(number: Long, title: String, description: String) = WorkItem(number, "$title of $name", WorkItemState.OPEN, "https://$name.example.org/items/$number", description, projectId = 1)
            val same = listOf(item(12, "Twelve", "Goal"), item(13, "Thirteen", "Goal\n\n## ${if (name == "lib") "Waits for" else "Blocked by"}\n\n#12\n"))
            hold(name, if (name == "lib") same + item(14, "Fourteen", "Goal\n\n## Waits for\n\nhttps://requests.example.org/issues/101\n") else same)
        }
        setting("app", "links", """[{"request": 101, "workItems": [12]}]""")
    }

    /** app and lib, whose states and themes have words of their own, and site, which HERMES only reads and whose profile does not say what its states feed. */
    private fun planned(): Product = productOf(
        example, tracker("app", """, "access": "write""""),
        tracker(
            "lib", """, "access": "write", "context": {"dependencies": {"workflowStates": ["todo", "doing"], "blockedLabel": "waiting", "fallbackState": "todo", "nearFinalStates": [], "themes": {"prefix": "subject:", "separator": ":"}},
                "workQueues": {"stateQueues": {"development": ["doing"], "nextToStart": ["todo"]}}}""",
        ),
        tracker("site", """, "context": {"workQueues": {"stateQueues": {"controlAndMonitoring": [], "development": [], "nextToStart": []}}}"""),
    )

    /** Gives the trackers the same numbers, in the words of [planned]: 12 is in progress, 13 and 14 are ready, the second after the first, and 15 waits for the request 101; app alone has a release, which is late. */
    private fun holdTheSamePlans() = names.forEach { name ->
        val words = if (name == "lib") listOf("doing", "todo", "waiting", "subject:core") else listOf("state::doing", "state::ready", "state::blocked", "theme:core")
        fun item(number: Long, title: String, word: Int, blockedBy: String = "") = WorkItem(
            number, "$title of $name", WorkItemState.OPEN, "https://$name.example.org/items/$number", if (blockedBy.isEmpty()) "" else "## Blocked by\n\n$blockedBy\n",
            labels = listOf(words[word], words[3]), assignees = listOf("ana"), milestone = "1.0".takeIf { name == "app" }, milestoneDueDate = "2026-03-10".takeIf { name == "app" },
        )
        hold(name, listOf(item(12, "Twelve", 0), item(13, "Thirteen", 1), item(14, "Fourteen", 1, "#13"), item(15, "Fifteen", 2, "https://requests.example.org/issues/101")))
    }

    private fun plansOf(name: String) = ToDoSettings(store, "https://$name.example.org/api/v4", "group/$name")

    /** The list of "To do", as the page shows it. */
    private fun planCopy(html: String) = html.substringAfter("<div id=\"plan-copy\"").substringAfter(">").substringBefore("<details")

    /** What a copy keeps of [html] (to-do.js): all but the elements that carry the [mark] of the other copy, with what they hold. */
    private fun copied(html: String, mark: String): String {
        val opening = Regex("<(p|li|div|tr)\\b[^>]*\\b$mark=\"\"[^>]*>").find(html) ?: return html
        var depth = 0
        val end = Regex("<(/?)${opening.groupValues[1]}\\b[^>]*>").findAll(html, opening.range.first).first { part -> depth += if (part.groupValues[1].isEmpty()) 1 else -1; depth == 0 }
        return copied(html.removeRange(opening.range.first, end.range.last + 1), mark)
    }

    /** The names of the queues of a list, with their count. */
    private fun queues(list: String) = Regex("<caption[^>]*>([^<]+)<").findAll(list).map { it.groupValues[1].trim() }.toList()

    /** Gives app and lib that many work items marked as waiting, which wait for nothing: the run takes the mark off, one write for each. */
    private fun holdTheUnblocked(app: Int, lib: Int) = listOf(Triple("app", app, "state::blocked"), Triple("lib", lib, "waiting")).forEach { (name, count, label) ->
        hold(name, (101L..100 + count).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "", labels = listOf(label), projectId = 1) })
    }

    /** What a test does before the tracker of that name is read whole, or written to; what it throws, the tracker answers. */
    private var onTracker: suspend (name: String, writes: Boolean) -> Unit = { _, _ -> }

    /** The trackers of [product], which tell [onTracker] what they are asked. */
    private fun watched(product: Product): List<Reached> = reached(product).map { one ->
        val watched = object : DeliveryTracker by one.tracker {
            override suspend fun workItems(): List<WorkItem> = onTracker(one.name!!, false).let { one.tracker.workItems() }

            override suspend fun update(number: Long, change: WorkItemChange): WorkItem = onTracker(one.name!!, true).let { one.tracker.update(number, change) }
        }
        Reached(one.profile, watched, one.dryRun, one.record, one.name)
    }

    /** The headings of the blocks of a page of planned writes, one for each tracker. */
    private fun blocks(html: String) = Regex("<h2>([^<]*)</h2>").findAll(html).map { it.groupValues[1] }.toList()

    private fun history(name: String) = store.history("https://$name.example.org/api/v4", "group/$name", 100).reversed().map { "${it.outcome} ${it.text}" }

    /** How long the synchronisations of the product lasted, each with its kind. */
    private fun durations() = store.setting("", "example", RUN_DURATIONS)?.let { Json.decodeFromString<List<RunDuration>>(it) }.orEmpty().map { it.kind to it.seconds }

    private suspend fun HttpClient.synchronise(vararg fields: Pair<String, String>): String? = form("/sync", *fields).headers[HttpHeaders.Location]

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
                "lib Hierarchy at the last refresh: 3 work items read", "Among the 6 open work items: 6 without release", "app#13 Thirteen of app core".removeSuffix(" core"),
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

        // One title in two trackers is two releases, each leading to its page.
        val release = client.get("/work-items?milestone=2.0").bodyAsText()
        assertEquals(listOf("/milestones/lib/2.0", "/milestones/site/2.0"), Regex("<a href=\"(/milestones/[^\"]+)\"").findAll(release).map { it.groupValues[1] }.toList())

        for (whole in listOf("", "?tracker=", "?tracker=other", "?tracker=app&tracker=lib&tracker=site")) {
            assertEquals(6, items(client.get("/work-items$whole").bodyAsText()).size, whole)
            assertFalse("Clear all" in client.get("/work-items$whole").bodyAsText(), whole)
        }

        val export = client.get("/work-items.csv?tracker=site&tracker=lib").bodyAsText().drop(1).lines().filter(String::isNotEmpty)
        assertTrue(export.first().startsWith("tracker;number;title;"), export.first())
        assertEquals(listOf("lib;12", "lib;13", "site;12", "site;13"), export.drop(1).map { it.split(';').take(2).joinToString(";") })
        assertEquals(7, client.get("/work-items.csv").bodyAsText().lines().count(String::isNotEmpty))
    }

    /** The address of the work item of that number of a tracker. */
    /** product R11: the reading that follows a write from a page keeps a moved work item out. */
    @Test
    fun keepsAMovedItemOutAfterAWrite() {
        val items = listOf(WorkItem(12, "Twelve of app", WorkItemState.OPEN, ""), WorkItem(13, "Thirteen of app", WorkItemState.CLOSED, ""))
        fakes.getValue("app").apply {
            addProject("group/app", items, listOf(Milestone(1, "0.1", true)))
            setMoved("group/app", 13, at("lib", 12))
        }
        pages { client ->
            fun numbers() = store.workItems("https://app.example.org/api/v4", "group/app").map { it.number }.sorted()
            client.form("/refresh")
            assertEquals(listOf(12L), numbers())
            client.form("/milestones/app", "title" to "0.2")
            assertEquals(listOf(12L), numbers())
        }
    }

    /** product R18: a blocker added in the form leaves the native link to a moved work item, and the row is written on the one it became; a link to a work item of another project that has its number is not taken for it. */
    @Test
    fun keepsTheLinkToAMovedItemInTheForm() {
        fun item(number: Long, description: String = "", state: WorkItemState = WorkItemState.OPEN) = WorkItem(number, "Item $number", state, "", description, projectId = 1)
        fakes.getValue("app").apply {
            addProject("group/app", listOf(item(12, state = WorkItemState.CLOSED), item(13, "## Blocked by\n\n#12"), item(14), item(15)), emptyList())
            addLink("group/app", 13, Link(101, 12, 1, LinkType.IS_BLOCKED_BY))
            addLink("group/app", 15, Link(102, 12, 99, LinkType.IS_BLOCKED_BY))
            setMoved("group/app", 12, at("lib", 12))
        }
        pages { client ->
            client.form("/refresh")
            client.form("/work-items/app/13", "manageBlockers" to "1", "addBlockers" to "14")
            val fake = fakes.getValue("app")
            assertEquals(listOf(12L, 14L), fake.links("group/app", 13).map { it.number }.sorted())
            val description = fake.workItem("group/app", 13).description
            assertTrue("[group/lib#12](${at("lib", 12)})" in description && "| #12 |" !in description, description)
            client.form("/work-items/app/15", "manageBlockers" to "1", "addBlockers" to "14")
            val marker = fake.workItem("group/app", 15).description.lines().first { it.startsWith("<!--") && "14" in it }
            assertEquals(listOf("14"), Regex("\\d+").findAll(marker).map { it.value }.toList(), marker)
        }
    }

    private fun at(name: String, number: Long) = "https://$name.example.org/group/$name/-/issues/$number"

    /**
     * Gives the trackers work items tied to those of the others, and to some outside the product, by their native links, their descriptions
     * and their comments, and refreshes them: the 13 of lib and that of site have a parent elsewhere, and the 13 and the 14 of app, with the 12 of lib, wait.
     */
    private suspend fun holdTheLinks(trackers: List<Reached> = this.trackers) {
        fun item(name: String, number: Long, title: String, description: String = "", closed: Boolean = false, release: String? = null, vararg labels: String) =
            WorkItem(number, "$title of $name", if (closed) WorkItemState.CLOSED else WorkItemState.OPEN, at(name, number), description, labels.toList(), release, projectId = 1)
        fun linked(name: String, number: Long, title: String) = LinkedItem(at(name, number), "$title of $name", WorkItemState.OPEN)
        val blocked = "Goal\n\n## Blocked by\n\ngroup/lib#12\n${at("lib", 14)}\n"
        hold(
            "app", listOf(
                item("app", 12, "Twelve", "As ${at("site", 12)} says"), item("app", 13, "Thirteen", blocked, release = "1.0", labels = arrayOf("theme:core")), item("app", 14, "Fourteen", release = "1.0"),
            ), listOf(Milestone(1, "1.0", true)),
        )
        val unread = "## Blocked by\n\nother/tool#9\n${at("site", 40)}\n"
        hold("lib", listOf(item("lib", 12, "Twelve", unread), item("lib", 13, "Thirteen"), item("lib", 14, "Fourteen", closed = true)))
        hold("site", listOf(item("site", 12, "Twelve"), item("site", 13, "Thirteen")))
        val tool = "https://lib.example.org/other/tool/-/work_items"
        fakes.getValue("app").setNativeLinks("group/app", NativeLinks(14, blockedBy = listOf(LinkedItem("$tool/3", "Fix the tool", WorkItemState.OPEN), LinkedItem("$tool/4", "Paint it", WorkItemState.CLOSED), LinkedItem())))
        fakes.getValue("lib").setNativeLinks("group/lib", NativeLinks(13, linked("app", 12, "Twelve")))
        fakes.getValue("site").setNativeLinks("group/site", NativeLinks(13, LinkedItem("https://site.example.org/groups/group/-/epics/1", "The epic", WorkItemState.CLOSED), blocks = listOf(linked("lib", 12, "Twelve"))))
        fakes.getValue("site").setNotes("group/site", 13, HumanComment("Ana Example", "Same as ${at("app", 14)}", "2026-03-01T10:00:00Z") to false)
        assertEquals(emptyList(), refreshProduct(trackers, store).mapNotNull { it.error })
    }

    /** The cells of the column of that name of the list, by work item. */
    private fun column(html: String, name: String) = list(html).associate { it.getValue("Item").removePrefix("↳").trim() to it.getValue(name) }

    /** product R18, R19: a child follows its parent of another tracker when the list holds both; it names its parent in all cases, by its address outside the product. */
    @Test
    fun placesAChildUnderAParentOfAnotherTracker() = pages { client ->
        holdTheLinks()
        val html = client.get("/work-items").bodyAsText()
        assertEquals(listOf("app#12", "lib#13", "app#13", "app#14", "lib#12", "site#12", "site#13"), items(html))
        assertEquals(listOf("lib#13"), list(html).map { it.getValue("Item") }.filter { it.startsWith("↳") }.map { it.removePrefix("↳").trim() })
        val titles = column(html, "Title")
        assertEquals("Twelve of app 1 child Mentioned with site#12", titles["app#12"])
        assertEquals("Thirteen of lib child of app#12 Twelve of app", titles["lib#13"])
        assertTrue("child of <a href=\"${at("app", 12)}\">app#12</a>" in html, html)
        assertTrue(titles.getValue("site#13").startsWith("Thirteen of site child of https://site.example.org/groups/group/-/epics/1 The epic (closed) "), titles["site#13"])
        for ((name, count) in listOf("lib" to "3 work items read, 1 listed", "site" to "2 work items read, 0 listed")) assertTrue("$name Hierarchy at the last refresh: $count under their parent" in visible(html), visible(html))

        val lib = client.get("/work-items?tracker=lib").bodyAsText()
        assertEquals(listOf("lib#12", "lib#13"), items(lib))
        assertEquals("Thirteen of lib child of app#12 Twelve of app", column(lib, "Title")["lib#13"])
        assertFalse("↳" in lib, lib)
    }

    /**
     * product R18, R19: a blocker of another tracker, or outside the product, blocks as one of the tracker does: in the panel and the export, in the
     * go/no-go of a release, in the report of a theme and in the form of a work item, which leaves it as it is.
     */
    @Test
    fun namesTheBlockersOfOtherProjects() = pages { client ->
        holdTheLinks()
        val html = client.get("/work-items").bodyAsText()
        fun panel(html: String) = rows(html.substringAfter("id=\"dependencies\"").substringBefore("</details>")).filter { '#' in it[0] }.map { row -> listOf(row[0], row[3], row[4], row.last()) }
        val tool = "https://lib.example.org/other/tool/-/work_items"
        val app = listOf(
            listOf("app#13", "lib#12", "lib#14", "blocked"),
            listOf("app#14", "a work item that the tracker does not show, $tool/3 Fix the tool", "$tool/4 Paint it (closed)", "blocked"),
        )
        val lib = listOf("lib#12", "https://lib.example.org/other/tool/-/issues/9 (state unknown), site#40 (not in the cache), site#13", "", "blocked")
        assertEquals(app + listOf(lib), panel(html))
        assertEquals(app, panel(client.get("/work-items?tracker=app").bodyAsText()))
        for (said in listOf("Dependencies 3 blocked items", "Read from the \"Blocked by\" section and the links of the open work items.")) assertTrue(said in visible(html), visible(html))
        assertTrue("<a href=\"${at("lib", 12)}\">lib#12</a>" in html && "<a href=\"$tool/3\">$tool/3</a>" in html, html)

        val export = client.get("/work-items.csv").bodyAsText().drop(1).lines().filter(String::isNotEmpty).map { it.split(';') }
        val place = export.first().indexOf("blocked_by_work_items")
        assertEquals(
            mapOf("app;13" to "lib#12 lib#14", "app;14" to "? $tool/3 $tool/4", "lib;12" to "https://lib.example.org/other/tool/-/issues/9 site#40 site#13"),
            export.drop(1).associate { "${it[0]};${it[1]}" to it[place] }.filterValues { it.isNotEmpty() },
        )

        val release = visible(client.get("/milestones/app/1.0").bodyAsText())
        assertTrue("no open work item is blocked (app#13, app#14)" in release, release)
        val theme = client.get("/themes/app/core").bodyAsText()
        assertTrue("· unassigned · blocked by lib#12 Closed" in visible(theme), visible(theme))
        assertTrue("blocked by <a href=\"${at("lib", 12)}\">lib#12</a>" in theme, theme)
        assertEquals(listOf(listOf("app#13", "lib#12", "lib#14", "blocked")), panel(client.get("/themes").bodyAsText()).filter { it[0] == "app#13" })

        // The form names them beside the boxes of the tracker, and a blocker added there leaves their rows.
        val form = visible(client.get("/work-items/app/13/edit").bodyAsText())
        assertTrue("Blocked by Also blocked by lib#12 , lib#14 . Change a link with another project in the tracker." in form, form)
        assertFalse("Also blocked by" in client.get("/work-items/app/12/edit").bodyAsText())
        client.form("/work-items/app/13", "manageBlockers" to "1", "addBlockers" to "12")
        val words = product.trackers.first().dependencies!!
        val rows = fakes.getValue("app").workItem("group/app", 13).description.lines().filter { it.startsWith("| ") && "#" in it }.map { it.split(" | ").let { cells -> cells[0].drop(2) to cells[3] } }
        assertEquals(listOf("#12" to "-", "[group/lib#12](${at("lib", 12)})" to words.openWord, "[group/lib#14](${at("lib", 14)})" to words.closedWord), rows)
        assertEquals(listOf("app#13", "app#12 , lib#12", "lib#14", "blocked"), panel(client.get("/work-items").bodyAsText()).first())
    }

    /**
     * product R18, R19, R45: in "To do", a work item that waits for one of another tracker, or outside the product, comes after those as urgent
     * that wait for nothing, with what it waits for, in the queues, the waiting list and the view by release; what it unblocks elsewhere counts,
     * and is named. A tracker that the filter leaves out still blocks.
     */
    @Test
    fun plansWithTheLinksOfOtherProjects() = pages { client ->
        holdTheLinks()
        val app = trackers.first().profile.deliveryTracker
        store.replaceProjectCache(app.apiUrl, app.project, store.workItemsOf(trackers.first()).map { if (it.number == 12L) it else it.copy(labels = listOf("state::blocked")) }, emptyList())
        val html = client.get("/to-do").bodyAsText()
        fun lines(html: String) = rows(planCopy(html).substringAfter("<table").substringBefore("</table>")).drop(1).map { it.first() to it.last() }
        val tool = "https://lib.example.org/other/tool/-"
        val waits = "lib#12" to "unblocks app#13 · blocked by $tool/issues/9 (state unknown), site#40 (not in the cache), site#13"
        assertEquals(listOf("site#13" to "unblocks lib#12", "app#12" to "", "lib#13" to "", "site#12" to "", waits), lines(html))
        // What waits for a line of the list comes after it.
        assertEquals(listOf("app#13", "Thirteen of app", "", "after lib#12"), rows(planCopy(html).substringAfter("id=\"queue-after-unblocking\"").substringBefore("</table>")).last())
        assertEquals(
            listOf(listOf("a work item that the tracker does not show", "app#14 Fourteen of app"), listOf("$tool/work_items/3 Fix the tool", "app#14 Fourteen of app")),
            rows(planCopy(html).substringAfter("id=\"waiting\"").substringBefore("</table>")).drop(1).sortedBy { it.last() },
        )
        assertTrue("<a href=\"${at("site", 13)}\" style=\"" in planCopy(html) && "<a href=\"${at("lib", 12)}\" style=\"" in planCopy(html), html)
        assertFalse("#0" in html, html)
        for (said in listOf("app#13 Thirteen of app · blocked · unassigned · blocked by lib#12", "Cites an open blocker without the blocked state (1): lib#12")) assertTrue(said in visible(html), "$said\n${visible(html)}")
        assertEquals(listOf("lib#13" to "", waits), lines(client.get("/to-do?tracker=lib").bodyAsText()))
    }

    /** product R20: the address of a work item of the product in a description or in a comment shows the two as mentioned, on both. */
    @Test
    fun saysWhatIsMentioned() = pages { client ->
        holdTheLinks()
        // The second time, app alone was read again.
        repeat(2) {
            assertEquals(
                mapOf("app#12" to "site#12", "app#14" to "site#13", "site#12" to "app#12", "site#13" to "app#14"),
                column(client.get("/work-items").bodyAsText(), "Title").filterValues { "Mentioned with" in it }.mapValues { it.value.substringAfter("Mentioned with ").substringBefore(" Last comment") },
            )
            refreshProduct(trackers.take(1), store, trackers)
        }
        assertTrue("Mentioned with <a href=\"${at("site", 12)}\">site#12</a>" in client.get("/work-items?tracker=app").bodyAsText())
    }

    /** product R18, R48: a tracker out of the page of the work items still blocks those of the others; one that takes no part in the links is not asked for them, and only what a section declares names it. */
    @Test
    fun readsTheLinksOfTheTrackersThatTakePart() {
        val product = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "parts": ["backlog"]"""), tracker("site", """, "parts": ["links"]"""))
        val trackers = reached(product)
        pages(product, trackers) { client ->
            holdTheLinks(trackers)
            val html = client.get("/work-items").bodyAsText()
            // The parent that lib alone would say is unknown; site, out of the page, still blocks and is still mentioned.
            assertEquals(listOf("app#12", "app#13", "app#14", "lib#12", "lib#13"), items(html))
            assertEquals("Thirteen of lib", column(html, "Title")["lib#13"])
            assertEquals("Twelve of app Mentioned with site#12", column(html, "Title")["app#12"])
            val panel = rows(html.substringAfter("id=\"dependencies\"").substringBefore("</details>")).filter { '#' in it[0] }.map { it[0] to it[3] }
            assertEquals(listOf("app#13" to "lib#12"), panel.filter { it.first == "app#13" })
            assertTrue(panel.single { it.first == "lib#12" }.second.endsWith(", site#13"), "$panel")
        }
    }

    /** product R18: with a profile that names no heading of the blocked-by section, no blocker is shown, read nor written, whatever the trackers say; the parents and the mentions stay. */
    @Test
    fun readsNoBlockerWithoutHeading() {
        val words = JsonObject(example.getValue("dependencies").jsonObject - "headings")
        val product = productOf(JsonObject(example + ("dependencies" to words)), tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write""""), tracker("site"))
        val trackers = reached(product)
        pages(product, trackers) { client ->
            holdTheLinks(trackers)
            val html = client.get("/work-items").bodyAsText()
            val titles = column(html, "Title")
            assertEquals("Thirteen of lib child of app#12 Twelve of app", titles["lib#13"])
            // HERMES does not know that part of the description for a section: what it names is mentioned.
            assertEquals("Thirteen of app Mentioned with lib#12 , lib#14", titles["app#13"])
            val export = client.get("/work-items.csv").bodyAsText().drop(1).lines().filter(String::isNotEmpty).map { it.split(';') }
            assertEquals(setOf(""), export.drop(1).map { it[export.first().indexOf("blocked_by_work_items")] }.toSet())
            for (page in listOf("/work-items", "/work-items?milestone=1.0", "/work-items/app/13/edit", "/work-items/app/14/edit", "/themes", "/themes/app/core")) {
                val shown = client.get(page).also { assertEquals(HttpStatusCode.OK, it.status, page) }.bodyAsText()
                assertFalse("id=\"dependencies\"" in shown, page)
                for (said in listOf("blocked by", "Blocked by", "is blocked")) assertFalse(said in visible(shown), "$page: ${visible(shown)}")
            }
            client.synchronise()
            assertEquals(listOf(emptyList(), emptyList(), emptyList()), names.map { name -> sent(name).filter { "description" in it || "/links" in it || "blocked" in it } })
        }
    }

    /** product R18: a tracker that refuses its links says so on the page, whose links are those of the last reading. */
    @Test
    fun saysThatTheLinksCouldNotBeRead() = pages { client ->
        holdTheLinks()
        assertFalse("links not read" in client.get("/work-items").bodyAsText())
        fakes.getValue("lib").failingQueries = setOf("NativeLinks")
        assertEquals(emptyList(), refreshProduct(trackers, store).mapNotNull { it.error })
        val html = client.get("/work-items").bodyAsText()
        val said = "lib links not read The last refresh could not read the links with other projects: unexpected answer from the tracker: the query endpoint " +
            "answered: the field of NativeLinks does not exist. Those shown are older, or missing."
        assertEquals(1, visible(html).split("links not read").size - 1)
        assertTrue(said in visible(html), visible(html))
        assertEquals("Thirteen of lib child of app#12 Twelve of app", column(html, "Title")["lib#13"])
        assertFalse("links not read" in client.get("/work-items?tracker=app").bodyAsText())
    }

    /** product R18: the run of a tracker keeps the rows of the blockers of other projects, with their state, counts them for the blocked label, and links nothing to another tracker. */
    @Test
    fun synchronisesWithTheBlockersOfOtherProjects() = pages { client ->
        holdTheLinks()
        client.synchronise()
        val app = fakes.getValue("app")
        val thirteen = app.workItem("group/app", 13)
        val words = product.trackers.first().dependencies!!
        assertEquals(
            listOf("[group/lib#12](${at("lib", 12)}) | ${words.workItemSource} | - | ${words.openWord}", "[group/lib#14](${at("lib", 14)}) | ${words.workItemSource} | - | ${words.closedWord}"),
            thirteen.description.lines().filter { it.startsWith("| [group/lib#") }.map { it.removePrefix("| ").substringBeforeLast(" | ") },
        )
        assertTrue(words.blockedLabel in thirteen.labels && words.blockedLabel in app.workItem("group/app", 14).labels, "${thirteen.labels}")
        assertEquals(emptyList(), sent("app").filter { "/links" in it })
        assertEquals(emptyList(), fakes.getValue("lib").writes.filter { "/links" in it.path })
        client.synchronise()
        assertEquals(thirteen, app.workItem("group/app", 13))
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

    /** machine-learning R54: in a product of several trackers, the releases to close go tracker by tracker, whatever their due dates; the button of each names its own, and opens its form on the page of that one alone. */
    @Test
    fun closesAReleaseInItsTracker() {
        for (name in names) hold(name, listOf(WorkItem(12, "Twelve of $name", WorkItemState.CLOSED, "", milestone = "1.0", closedAt = "2026-03-02T10:00:00Z")), listOf(Milestone(1, "1.0", true, null, if (name == "lib") "2026-04-15" else null)))
        pages { client ->
            val line = client.get("/milestones").bodyAsText().substringAfter(" id=\"to-close\"").substringBefore("</p>")
            assertTrue("Every work item of 2 releases is closed" in line, line)
            assertEquals(
                listOf("app", "lib").map { "/milestones?tracker=$it&amp;edit=1&amp;fill-state=close#filled" to "Close 1.0 · $it" },
                Regex("<a href=\"([^\"]+)\"[^>]*>([^<]*)</a>").findAll(line).map { it.groupValues[1] to it.groupValues[2] }.toList(),
            )
            val html = client.get("/milestones?tracker=lib&edit=1&fill-state=close").bodyAsText()
            val form = html.substringAfter(" id=\"filled\"").substringBefore("</form>")
            for (part in listOf("<form action=\"/milestones/lib/1?tracker=lib\"", "<option value=\"close\" selected=\"selected\">", "value=\"2026-04-15\"")) assertTrue(part in form, "$part\n$form")
            assertFalse("group/app on" in visible(html), html)
        }
    }

    /** product R43: "Milestones" lists the releases of every tracker in one table, each forecast and overlapped in its tracker alone; what leads to work items names the tracker, what writes is there for each one that HERMES writes to, and the figures of several trackers are never added up. */
    @Test
    fun listsTheMilestonesOfEveryTracker() {
        holdTheSameReleases()
        fun table(html: String) = rows(html.substringAfter("<caption>Releases of").substringBefore("</table>"))
        fun links(html: String) = Regex("href=\"(/work-items\\?[^\"]*)\"").findAll(html.substringAfter("<main")).map { it.groupValues[1] }.toList()
        fun actions(html: String) = Regex("<form action=\"(/milestones[^\"]*)\" method=\"post\">").findAll(html).map { it.groupValues[1] }.toList()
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
            assertEquals(listOf("Figures", "Where this comes from · app", "Where this comes from · lib", "Where this comes from · site", "Roadmap · app", "Roadmap · lib", "Roadmap · site", "New release · app", "New release · lib"), panels(html))

            // Every link to a release, in the table and in the roadmaps, names the tracker: "1.0" alone is a release of three.
            assertTrue(links(html).isEmpty(), "${links(html)}")
            assertTrue("<a href=\"/milestones/lib/1.0\" data-local=\"true\">1.0</a>" in html, html)
            assertEquals(listOf("lib#12", "lib#13"), items(client.get("/work-items?state=all&milestone=1.0&tracker=lib").bodyAsText()))

            val text = visible(html)
            for (said in listOf("app group/app on app.example.org", "site group/site on site.example.org", "Tracker: all", "Releases of app, lib, site")) assertTrue(said in text, "$said\n$text")
            // One block of figures for each tracker, never a sum.
            val figures = Regex("(app|lib|site) work items a week.*?≈ ([\\d.]+) open releases (\\d+) with a due date (\\d+)").findAll(text.substringBefore("Milestones of app")).map { it.groupValues.drop(1) }.toList()
            assertEquals(listOf(listOf("app", "2.0", "2", "2"), listOf("lib", "3.0", "2", "2"), listOf("site", "3.0", "2", "2")), figures)

            val lib = client.get("/milestones?tracker=lib").bodyAsText()
            assertEquals(listOf("1.0 lib", "2.0 lib"), table(lib).drop(1).map { "${it[0]} ${it[1]}" })
            assertEquals(listOf("/milestones/lib/1?tracker=lib", "/milestones/lib/2?tracker=lib", "/milestones/lib?tracker=lib"), actions(lib))
            assertEquals(listOf("Where this comes from · lib", "Roadmap · lib", "New release · lib"), panels(lib))
            assertTrue("<section class=\"card\" aria-label=\"Figures\">" in lib && "Tracker: lib" in visible(lib) && "group/app on" !in visible(lib), lib)
        }

        // The page of the work items does not cover site, whose name would filter nothing there; lib has no release here.
        val apart = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "parts": ["backlog"]"""), tracker("site", """, "parts": ["releases"]"""))
        pages(apart, reached(apart)) { client ->
            val html = client.get("/milestones").bodyAsText()
            assertEquals(listOf("1.0 site", "1.0 app", "2.0 app", "2.0 site"), table(html).drop(1).map { "${it[0]} ${it[1]}" })
            assertTrue("Not in this page, by the profile: lib." in visible(html), html)
            assertEquals(setOf("app", "site"), Regex("href=\"/milestones/([a-z]+)/[0-9.]+\"").findAll(html).map { it.groupValues[1] }.toSet())
        }
        for (name in names) hold(name, listOfNotNull(WorkItem(9, "Done", WorkItemState.CLOSED, "", closedAt = "2026-03-02T10:00:00Z").takeIf { name == "app" }))
        pages { client ->
            val text = visible(client.get("/milestones").bodyAsText())
            assertTrue("lib: The history of the tracker was never read" in text && "and whether the date holds. app: Team throughput: 0.08 work items a week, over the last 12 weeks. New release · app" in text && "Figures" !in text, text)
        }
    }

    /** product R43: "Themes" goes tracker after tracker, a theme being in the tree and under the dot of its own; it adds up the figures it has from each, and leads each theme, each work item and each form to its tracker. */
    @Test
    fun listsTheThemesOfEveryTracker() {
        holdTheSameThemes()
        // None of them is the subject of its name: each stays the theme of its tracker.
        for (name in names) said(name, "theme:core" to "", "theme:core:api" to "", "theme:docs" to "")
        fun table(html: String) = rows(html.substringBefore(">Open work items without theme").substringAfterLast("<table"))
        fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">([^<]+)</span>").findAll(html).map { it.groupValues[2] }.toList()
        fun all(pattern: String, html: String) = Regex(pattern).findAll(html).map { one -> one.groupValues.drop(1).joinToString(" ") }.toList()
        fun forms(html: String, action: String) = all("<form action=\"/themes/([^\"]*)/$action([^\"]*)\" method=\"post\">\\s*<input type=\"hidden\" name=\"theme\" value=\"([^\"]*)\">", html)
        pages { client ->
            for (one in trackers.dropLast(1)) one.tracker.createLabel("theme:spare", "#6699cc")
            val html = client.get("/themes").bodyAsText()
            assertEquals(listOf("Theme", "Tracker", "Progress", "Open", "By state", "Edit"), table(html)[0])
            assertEquals(
                listOf("billing app 0 of 1", "core app 1 of 2", "api app 0 of 1", "core lib 0 of 2", "api lib 0 of 1", "docs lib 0 of 1", "core site 0 of 2", "api site 0 of 1", "docs site 0 of 1"),
                table(html).drop(1).map { "${it[0].substringBefore(' ')} ${it[1]} ${it[2].substringAfter("% ").substringBefore(" closed")}" },
            )
            // "core" is the second theme of app and the first of the two others.
            assertEquals(
                listOf("2 app/core", "2 app/core:api", "1 lib/core", "1 lib/core:api", "2 lib/docs", "1 site/core", "1 site/core:api", "2 site/docs"),
                all("<span class=\"$KIND $KIND-(\\d)\"><a href=\"/themes/([^\"]+)\">", html).drop(1),
            )
            assertEquals(3, html.split("padding-left: 1.5em").size - 1)
            assertEquals(3, html.split("<td class=\"col-key fold-4\"><span class=\"mono\">lib</span></td>").size - 1)
            assertEquals(listOf("9", "2", "3"), figures(html))
            assertTrue("<form action=\"/themes\" method=\"get\" class=\"filters\">" in html, html)

            // A form names its tracker, in its address and for who does not see its row; site, which is only read, has none.
            val written = listOf("app  billing", "app  core", "app  core:api", "lib  core", "lib  core:api", "lib  docs", "app  spare", "lib  spare")
            assertEquals(written to written, forms(html, "rename") to forms(html, "delete"))
            assertEquals(listOf("app", "lib"), all("<form action=\"/themes/([^\"/]*)\" method=\"post\">", html))
            assertEquals(listOf("Dependencies", "New theme · app", "New theme · lib"), panels(html))
            assertTrue("aria-label=\"Edit theme:core · lib\"" in html && "aria-label=\"Edit theme:spare · lib\"" in html, html)
            assertEquals(listOf("app/15", "lib/15"), all("href=\"/work-items/([^\"]*)/edit\"", html))
            val text = visible(html)
            for (said in listOf(
                "app group/app on app.example.org", "site group/site on site.example.org", "Tracker: all", "lib: Delete theme:core and its sub-themes",
                "app#15 Fifteen of app · Assign a theme lib#15 Fifteen of lib · Assign a theme site#15 Fifteen of site Themes without work item (2) app theme:spare", "site: Every theme of the tracker has a work item.",
            )) assertTrue(said in text, "$said\n$text")
            // The order of the themes by their dependencies leads to the reports of each tracker.
            assertEquals(listOf("app/billing", "app/core", "app/core:api", "lib/core", "lib/core:api", "site/core", "site/core:api"), all("<li><a href=\"/themes/([^\"]+)\">", html))

            val lib = client.get("/themes?tracker=lib").bodyAsText()
            assertEquals(listOf("core lib", "api lib", "docs lib"), table(lib).drop(1).map { "${it[0].substringBefore(' ')} ${it[1]}" })
            assertEquals(listOf("3", "1", "1"), figures(lib))
            assertEquals(listOf("core", "core:api", "docs", "spare").map { "lib ?tracker=lib $it" }, forms(lib, "rename"))
            assertEquals(listOf("lib?tracker=lib"), all("<form action=\"/themes/([^\"/]*)\" method=\"post\">", lib))
            assertTrue("Tracker: lib" in visible(lib) && "group/app on" !in visible(lib), lib)

            // What one tracker does not answer is not counted without it, and stops the page of no other.
            fakes.getValue("site").fault = Fault.Status(401)
            val unread = client.get("/themes").bodyAsText()
            assertEquals(listOf("9", "–", "3"), figures(unread))
            assertTrue("site could not be read: the token was refused (HTTP 401)." in visible(unread) && "lib theme:spare" in visible(unread), unread)
            assertEquals("1", figures(client.get("/themes?tracker=lib").bodyAsText())[1])
            assertEquals(listOf("themes: site: the labels of the tracker were not read: the token was refused (HTTP 401)"), err)
            fakes.getValue("site").fault = null
        }
        // A tracker without its token is asked nothing: its fake would refuse any other.
        pages(trackers = reached(product, without = "lib")) { client ->
            val text = visible(client.get("/themes").bodyAsText())
            assertTrue("lib: no token, not read." in text && "app theme:spare" in text && "site: Every theme of the tracker has a work item." in text, text)
        }

        // app alone has theme labels, and the page of the themes does not cover site.
        val dependencies = example.getValue("dependencies").jsonObject
        val without = JsonObject(example + ("dependencies" to JsonObject(dependencies - "themes")))
        val apart = productOf(without, tracker("app", """, "context": {"dependencies": {"themes": ${dependencies["themes"]}}}"""), tracker("lib"), tracker("site", """, "parts": ["releases"]"""))
        pages(apart, reached(apart)) { client ->
            val html = client.get("/themes").bodyAsText()
            assertEquals(listOf("billing app", "core app", "api app"), table(html).drop(1).map { "${it[0].substringBefore(' ')} ${it[1]}" })
            assertTrue("Not in this page, by the profile: site. No theme labels in the profile for: lib." in visible(html) && "name=\"tracker\"" !in html, html)
            assertEquals(listOf(200, 404, 404), names.map { client.get("/themes/$it/core").status.value })
        }
        val none = productOf(without, tracker("app"), tracker("lib"))
        pages(none, reached(none)) { client ->
            for (address in listOf("/themes", "/themes/lib/core")) client.get(address).bodyAsText().let { assertTrue("names no theme labels" in visible(it) && "<table" !in it && "<form action=\"/themes" !in it, it) }
        }
    }

    /** app and lib with theme labels of their own prefixes and separators, and site without any; lib has two workflow states of its own. */
    private fun shared(): Product {
        val dependencies = example.getValue("dependencies").jsonObject
        return productOf(
            JsonObject(example + ("dependencies" to JsonObject(dependencies - "themes"))),
            tracker("app", """, "access": "write", "context": {"dependencies": {"themes": {"prefix": "theme:", "separator": ":"}}}"""),
            tracker("lib", """, "access": "write", "context": {"dependencies": {"themes": {"prefix": "topic/", "separator": "/"}, "workflowStates": ["todo", "wip"], "priorityScale": ["high", "low"]}}"""),
            tracker("site"),
        )
    }

    /** Gives the trackers work items of one subject, "search": two themes of that name, one of another name in lib, one of them on a work item that bears both, and a label that is no theme in site. */
    private fun holdASubject() {
        fun item(name: String, number: Long, vararg labels: String, open: Boolean = true, blockedBy: String? = null) = WorkItem(
            number, "Title $number of $name", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number), blockedBy?.let { "## Blocked by\n\n$it\n" }.orEmpty(), labels = labels.toList(), assignees = listOf("ana"),
        )
        hold("app", listOf(item("app", 1, "theme:Search", "state::doing", "priority::1", blockedBy = at("lib", 2)), item("app", 2, "theme:Search", open = false), item("app", 3, "theme:Search:index"), item("app", 4, "theme:billing"), item("app", 5)))
        hold("lib", listOf(item("lib", 1, "topic/search", "topic/find", "wip", "high"), item("lib", 2, "topic/find", "todo", "low"), item("lib", 3, "topic/other", "bug")))
        hold("site", listOf(item("site", 1, "area-search", "priority::2"), item("site", 2, "bug")))
    }

    private fun themesOf(html: String, id: String = "themes") = rows(html.substringAfter("id=\"$id\"").substringBefore("</table>")).drop(1)

    /** product R27, R43: in "Themes", the subjects that the trackers shown share come first, one row each over its trackers, a work item counted once, the states of each in its words, and their themes have no other row; one tracker alone has its own rows, and one without theme labels is in the filter once a label of it is in a subject. */
    @Test
    fun listsTheSubjectsFirst() {
        holdASubject()
        val product = shared()
        fun figure(html: String) = Regex("<span class=\"figure\">(\\d+)</span>").find(html)!!.groupValues[1]
        pages(product, reached(product)) { client ->
            val named = client.get("/themes").bodyAsText()
            assertEquals(
                listOf("Search app theme:Search lib topic/search" to "app, lib", "Search:index theme:Search:index" to "app", "billing theme:billing" to "app", "find topic/find" to "lib", "other topic/other" to "lib"),
                themesOf(named).map { it[0] to it[1] },
            )
            assertEquals("5", figure(named))
            assertTrue("<a href=\"/product/subjects/search\">Search</a>" in named && "No theme labels in the profile for: site." in visible(named) && "Tracker: all" in visible(named) && "value=\"site\"" !in named, named)

            said("lib", "topic/find" to "Search")
            said("site", "area-search" to "Search")
            val html = client.get("/themes").bodyAsText()
            val row = themesOf(html).first()
            assertEquals("app, lib, site", row[1])
            assertTrue("1 of 5 closed (20 %)" in row[2] && row[3] == "4", "$row")
            assertEquals("app doing 1 lib todo 1 wip 1 site 1 without state", row[4])
            assertEquals("4", figure(html))
            assertTrue("value=\"site\"" in html && !Regex("aria-label=\"Edit [^\"]*theme:Search\"").containsMatchIn(html), html)
            // Alone, each tracker has its own themes.
            assertEquals(listOf("app", "app", "app"), themesOf(client.get("/themes?tracker=app").bodyAsText()).map { it[1] })
            assertEquals(listOf("lib", "lib", "lib"), themesOf(client.get("/themes?tracker=lib").bodyAsText()).map { it[1] })
            assertTrue("href=\"/product/subjects/search?tracker=app&amp;tracker=lib\"" in client.get("/themes?tracker=app&tracker=lib").bodyAsText())
            assertEquals(listOf(0, 0, 0), writes())
        }
    }

    /** product R64: the page of a subject has the work items of every tracker, one of two labels once; its counts add up with the part of each, its progress is that of all of them; its labels each lead to their tracker; one list to copy, in one order, each line in the words of its tracker; the filter; and the way there from the report of a theme. */
    @Test
    fun showsTheSubjectOfSeveralTrackers() {
        holdASubject()
        said("lib", "topic/find" to "search")
        said("site", "area-search" to "search")
        val product = shared()
        pages(product, reached(product)) { client ->
            for (address in listOf("/themes/app/Search", "/themes/lib/find")) assertTrue("<a href=\"/product/subjects/search\" class=\"$LINK_BUTTON\">Its subject in the product</a>" in client.get(address).bodyAsText(), address)
            val html = client.get("/product/subjects/search").bodyAsText()
            val seen = visible(html)
            assertEquals(html, client.get("/product/subjects/Se-arch").bodyAsText())
            assertTrue("<title>Search · HERMES</title>" in html && "<h1>Subject Search</h1>" in html && "<a href=\"/themes\" aria-current=\"page\">" in html, html)
            for (said in listOf("app group/app on app.example.org", "lib group/lib", "site group/site", "Tracker: all")) assertTrue(said in seen, "$said\n$seen")
            val figures = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure\">([^<]+)</span><span class=\"muted\">([^<]+)</span>").findAll(html).map { it.groupValues.drop(1).joinToString(" | ") }.toList()
            assertEquals(listOf("work items | 5 | app 2 · lib 2 · site 1; 1 closed", "open | 4 | app 1 · lib 2 · site 1; 0 must-have · 0 optional"), figures.drop(1))
            assertTrue(Regex("progress \\| \\d+ % \\| app \\d+ % · lib 50 % · site 0 %; 20 % closed").matches(figures.first()), figures.first())

            val labels = themesOf(html, "labels")
            assertEquals(listOf("theme:Search" to "app", "topic/find added by hand" to "lib", "topic/search" to "lib", "area-search added by hand" to "site"), labels.map { it[0] to it[1] })
            assertEquals(listOf("1", "2", "1", "1"), labels.map { it[3] })
            assertTrue("1 work item bears two of these labels or more: the subject counts it once." in seen, seen)
            for (link in listOf("/themes/app/Search", "/themes/lib/find", "/work-items?state=all&amp;label=area-search&amp;tracker=site")) assertTrue("<a href=\"$link\">" in html, link)
            assertEquals(listOf("app theme:Search", "lib topic/find", "lib topic/search", "site area-search"), Regex("name=\"label\" value=\"([^\"]+)\">\\s*<input type=\"hidden\" name=\"in\" value=\"no\"").findAll(html).map { it.groupValues[1] }.toList())
            // The forms of a theme are those of a tracker that HERMES writes to.
            assertEquals(listOf("app Search", "lib find", "lib search"), Regex("action=\"/themes/([a-z]+)/rename\" method=\"post\">\\s*<input type=\"hidden\" name=\"theme\" value=\"([^\"]+)\"").findAll(html).map { "${it.groupValues[1]} ${it.groupValues[2]}" }.toList())
            // What may be added: every other label, the themes of a tracker first.
            assertEquals(
                listOf("", "app theme:Search:index", "app theme:billing", "app priority::1", "app state::doing", "lib topic/other", "lib bug", "lib high", "lib low", "lib todo", "lib wip", "site bug", "site priority::2"),
                Regex("<option value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toList(),
            )

            val copied = visible(html.substringAfter("id=\"plan-copy\"").substringBefore("<script"))
            assertTrue("Search: 5 work items," in copied && "app: state::doing: 1" in copied && "lib: wip: 1" in copied, copied)
            // lib#2 comes before what it blocks in app; each line has the priority that its own tracker gives.
            assertEquals(listOf("lib#1", "lib#2", "app#1", "site#1"), Regex("<li>\\s*<a href=\"[^\"]+\">([a-z]+#\\d+)</a>").findAll(html.substringAfter("<ol>").substringBefore("</ol>")).map { it.groupValues[1] }.toList())
            assertTrue("app#1 [P1] Title 1 of app · state::doing · no release · ana · blocked by lib#2" in copied && "lib#2 [P2] Title 2 of lib · todo" in copied, copied)
            assertTrue("app#2 Title 2 of app · ana" in seen.substringAfter("Closed work items (1)"), seen)

            val two = client.get("/product/subjects/search?tracker=lib").bodyAsText()
            assertTrue("Tracker: lib" in visible(two) && "of app" !in visible(two) && "lib: wip" !in visible(two), two)
            assertTrue("work items 2 0 closed" in visible(two), visible(two))
            assertEquals("No work item bears a label of nothing.", Regex("<p class=\"empty\">([^<]+)<").find(client.get("/product/subjects/nothing").bodyAsText())?.groupValues?.get(1))
            assertEquals(HttpStatusCode.NotFound, client.get("/product/subjects/-").status)
            useLanguage("fr")
            val french = try { visible(client.get("/product/subjects/search").bodyAsText()) } finally { useLanguage("en") }
            for (said in listOf("Sujet commun Search", "Labels de ce sujet commun", "ajouté à la main", "1 fiche porte au moins deux de ces labels", "le sujet commun la compte une seule fois.")) assertTrue(said in french, "$said\n$french")
        }
        // Who may not write sees the page without a form.
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Reader" to roles.role(READER, "Reader")))
        testApplication {
            application {
                install(RoleGate) { this.roles = roles }
                themesPages(reached(product), store, notice, err::add)
            }
            val html = client.get("/product/subjects/search") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("Reader")}") }.bodyAsText()
            assertTrue("Labels of this subject" in html && "action=\"/product/subjects" !in html.replace(Regex("<form action=\"[^\"]+\" method=\"get\""), "") && "/rename" !in html, html)
        }
    }

    /** product R65: a person adds a label, a theme or not, and takes one out; each is undone from the same page, and nothing is kept of what a name says by itself; what is unknown, and another site, change nothing; no tracker is written to, whatever its access and its dry run. */
    @Test
    fun keepsWhatAPersonSaysOfASubject() {
        holdASubject()
        val product = shared()
        val page = "/product/subjects/search"
        fun kept() = names.map(::said)
        val nothing = listOf(emptyMap<String, String>(), emptyMap(), emptyMap())
        pages(product, reached(product)) { client ->
            dryRuns.forEach { it.turn(true) }
            suspend fun say(label: String, belongs: String, path: String = page): String? {
                val answer = client.form(path, "label" to label, "in" to belongs)
                assertEquals(HttpStatusCode.SeeOther to page, answer.status to answer.headers[HttpHeaders.Location]?.substringBefore('?'))
                return notice.take()?.let { "${it.text}${if (it.failed) " (failed)" else ""}" }
            }
            assertEquals("lib topic/find is in the subject Search.", say("lib topic/find", "yes"))
            assertEquals("site area-search is in the subject Search.", say("site area-search", "yes", "$page?tracker=lib"))
            assertEquals(listOf(emptyMap(), mapOf("topic/find" to "Search"), mapOf("area-search" to "Search")), kept())
            // Said twice, it changes nothing; taken out, each is as if nobody had said anything.
            say("lib topic/find", "yes")
            assertEquals("lib topic/find is not in the subject Search any more.", say("lib topic/find", "no"))
            say("site area-search", "no")
            assertEquals(nothing, kept())

            // A theme of the same name that is something else: its page says so, and puts it back.
            say("lib topic/search", "no")
            assertEquals(mapOf("topic/search" to ""), said("lib"))
            val out = client.get(page).bodyAsText()
            assertTrue("Same name, not in this subject lib topic/search Put back" in visible(out), visible(out))
            assertTrue("app, lib" !in visible(client.get("/themes").bodyAsText()))
            assertTrue("<a href=\"$page\"" in client.get("/themes/lib/search").bodyAsText())
            say("lib topic/search", "yes")
            assertEquals(nothing, kept())
            // Given to another subject, it is said there; taken out of the one it is not in, it stays.
            client.form("/product/subjects/billing", "label" to "lib topic/search", "in" to "yes")
            notice.take()
            assertTrue("lib topic/search · Subject billing Put back" in visible(client.get(page).bodyAsText()))
            say("lib topic/search", "no")
            assertEquals(mapOf("topic/search" to "billing"), said("lib"))
            // A label that a work item bore no more can still be taken out.
            said("lib", "topic/search" to null, "topic/gone" to "search")
            assertTrue("topic/gone added by hand no work item bears it" in visible(client.get(page).bodyAsText()))
            say("lib topic/gone", "no")
            assertEquals(nothing, kept())

            assertEquals("No work item bears lib topic/none: nothing was kept. (failed)", say("lib topic/none", "yes"))
            for (label in listOf("other topic/find", "topic/find", "")) assertEquals(HttpStatusCode.NotFound, client.form(page, "label" to label, "in" to "yes").status, label)
            val elsewhere = client.post(page) { header(HttpHeaders.Origin, "https://elsewhere.example"); setBody(FormDataContent(Parameters.build { append("label", "lib topic/find"); append("in", "yes") })) }
            assertEquals(HttpStatusCode.Forbidden, elsewhere.status)
            assertEquals(nothing to listOf(0, 0, 0), kept() to writes())
        }
    }

    /** product R65: a theme that HERMES renames keeps what a person said of it, and the labels added to its subject follow its last theme to the new name; a dry run and a label that the tracker refuses change nothing of it. */
    @Test
    fun keepsTheSubjectOfAThemeRenamed() {
        holdASubject()
        said("lib", "topic/find" to "Search")
        said("site", "area-search" to "Search")
        val product = shared()
        pages(product, reached(product)) { client ->
            dryRuns[1].turn(true)
            client.form("/themes/lib/rename", "theme" to "find", "name" to "lookup")
            assertEquals(mapOf("topic/find" to "Search"), said("lib"))
            dryRuns[1].turn(false)
            client.form("/themes/lib/rename", "theme" to "find", "name" to "lookup")
            assertEquals(mapOf("topic/lookup" to "Search"), said("lib"))
            // lib still has a theme of the old name: the subject stays there.
            client.form("/themes/lib/rename", "theme" to "search", "name" to "se-arch")
            assertEquals(mapOf("topic/lookup" to "Search"), said("lib"))
            client.form("/themes/lib/rename", "theme" to "se-arch", "name" to "words")
            client.form("/themes/app/rename", "theme" to "Search", "name" to "Finder")
            assertEquals(listOf(emptyMap(), mapOf("topic/lookup" to "Finder"), mapOf("area-search" to "Finder")), names.map(::said))
            assertEquals(listOf("theme:Finder", "topic/lookup added by hand", "area-search added by hand"), themesOf(client.get("/product/subjects/finder").bodyAsText(), "labels").map { it[0] })
        }
    }

    /** product R4, R43: the report of a theme holds the work items of the tracker that its address names, by their names in the product, in the block to copy too, and leads to them alone; the theme of another tracker is empty there, and one without its tracker, or of a tracker outside the page, has no report. */
    @Test
    fun reportsTheThemeOfItsTracker() {
        holdTheSameThemes()
        fun address(name: String) = """, "context": {"dependencies": {"workItemAddress": "https://$name.example.org/unread/{id}", "requestAddress": "https://$name.example.org/tickets/{id}"}}"""
        val product = productOf(example, tracker("app", address("app")), tracker("lib", address("lib")), tracker("site", """, "parts": ["releases"]"""))
        pages(product, reached(product)) { client ->
            val html = client.get("/themes/lib/core").bodyAsText()
            assertTrue("<title>theme:core · lib · HERMES</title>" in html && "<h1 class=\"$KIND $KIND-1\">Theme theme:core · lib</h1>" in html, html)
            assertTrue("theme:core · lib: 2 work items, 0 % done" in visible(html) && "lib#12 Twelve of lib" in visible(html) && "lib#14 Fourteen of lib" in visible(html), html)
            assertTrue("lib group/lib on lib.example.org" in visible(html), html)
            val link = Regex("href=\"(/work-items\\?[^\"]*)\"").findAll(html.substringAfter("<main")).single().groupValues[1]
            assertEquals("/work-items?state=all&amp;label=theme%3Acore&amp;tracker=lib", link)
            assertEquals(listOf("lib#12", "lib#14"), items(client.get(link.replace("&amp;", "&")).bodyAsText()))

            // app has a work item 99 and the cache of lib has none: the 13 of lib waits for that of lib, and for a request that lib alone reads as one.
            val api = client.get("/themes/lib/core%3Aapi").bodyAsText()
            assertTrue("<a href=\"https://lib.example.org/items/12\">lib#12</a>, <a href=\"https://lib.example.org/unread/99\">lib#99</a>, <a href=\"https://lib.example.org/tickets/7\">Request #7</a>" in api, api)
            for (page in listOf(html, api)) for (other in listOf("app.example.org", "of app", "site")) assertFalse(other in page.substringAfter("<main"), page)
            client.get("/themes/app/core%3Aapi").bodyAsText().let { assertTrue("<a href=\"https://app.example.org/items/99\">app#99</a>" in it && "Request #7" !in it, it) }
            assertEquals(1, client.get("/themes").bodyAsText().split("request #7").size - 1)

            assertTrue("app#14 Fourteen of app" in visible(client.get("/themes/app/core").bodyAsText()).substringAfter("Closed work items (1)"))
            assertTrue("No work item bears theme:docs." in visible(client.get("/themes/app/docs").bodyAsText()))
            for (nowhere in listOf("/themes/core", "/themes/other/core", "/themes/site/core")) assertEquals(HttpStatusCode.NotFound, client.get(nowhere).status, nowhere)

            // A name with the characters of an address is that of one theme, after its tracker.
            hold("lib", listOf(WorkItem(17, "Seventeen of lib", WorkItemState.OPEN, "", labels = listOf("theme:r&d/50 %?"))))
            val href = Regex("<a href=\"(/themes/lib/[^\"]*)\">").findAll(client.get("/themes").bodyAsText()).single().groupValues[1].replace("&amp;", "&")
            assertTrue("Theme theme:r&d/50 %? · lib" in visible(client.get(href).bodyAsText()) && "lib#17" in client.get(href).bodyAsText(), href)
        }
    }

    /** weekly-report R11: with one tracker shown, its block, with its name, its numbers and its flagged items; never read, it has no figure, and without workflow states it says so; the forms of the period keep the filter, and the filter keeps the period. */
    @Test
    fun reportsEachTracker() {
        // app names no workflow state, lib does, and "new" was never read.
        val new = """{"name": "new", "provider": "gitlab", "apiUrl": "https://site.example.org/api/v4", "project": "group/new"}"""
        val lib = """, "context": {"dependencies": {"workflowStates": ["todo"]}}"""
        val product = productOf(JsonObject(example - "dependencies" - "workQueues" - "categorisation" - "priorities"), tracker("app"), new, tracker("lib", lib))
        for (name in listOf("app", "lib")) hold(name, listOf(WorkItem(12, "Twelve of $name", WorkItemState.OPEN, "", labels = listOf("to-raise"), createdAt = "2026-03-15T09:00:00Z")))
        fun hidden(html: String) = Regex("<input type=\"hidden\" name=\"([a-z]+)\" value=\"([^\"]*)\">").findAll(html).map { "${it.groupValues[1]}=${it.groupValues[2]}" }.toList()
        val none = "The profile names no workflow states: the open work items are counted without one."
        pages(product, reached(product)) { client ->
            for (name in listOf("app", "lib")) {
                val block = client.get("/report?tracker=$name").bodyAsText()
                assertTrue("$name#12" in visible(block) && "Twelve of $name" in block && "Created (1)" in block, block)
                assertTrue("id=\"to-raise-$name\"" in block && "href=\"#to-raise-$name\"" in block && "<h3>" in block, block)
                assertEquals(name == "app", none in visible(block), block)
                assertFalse("Waiting for another tracker" in block || "Twelve of ${if (name == "app") "lib" else "app"}" in block, block)
            }
            // No release to show: the heading stays that of a part of the block.
            assertTrue("<h3>Ongoing releases</h3>" in client.get("/report?tracker=lib").bodyAsText())
            val never = client.get("/report?tracker=new").bodyAsText()
            assertTrue("This tracker was never read: refresh to get its report." in visible(never), never)
            assertFalse("<table" in never || "<dl" in never, never)
            val kept = client.get("/report?tracker=lib&days=14").bodyAsText()
            // Both forms of the period keep the tracker, and the filter keeps the period.
            assertEquals(listOf("tracker=lib", "tracker=lib", "days=14"), hidden(kept))
            val range = client.get("/report?since=2026-03-01&until=2026-03-10").bodyAsText()
            assertEquals(listOf("since=2026-03-01", "until=2026-03-10"), hidden(range))
        }
    }

    /** product R46: over several trackers, one report with the part of each tracker beside its figures, the open items by queue, the types counted together, the weights never added over units, what waits for another tracker, a tracker never read named and one read long ago said. */
    @Test
    fun reportsTheProduct() {
        val app = """, "context": {"categorisation": {"criteria": ["Type=type::", "Area=area:"]}, "weightUnit": "points"}"""
        val lib = """, "context": {"categorisation": {"criteria": ["Type=Bug, Feature"]}, "equivalents": {"Type": {"feature": "enhancement"}}, "weightUnit": "hours"}"""
        val new = """{"name": "new", "provider": "gitlab", "apiUrl": "https://site.example.org/api/v4", "project": "group/new"}"""
        val product = productOf(example, tracker("app", app), new, tracker("lib", lib))
        fun item(number: Long, vararg labels: String, closed: String? = null, release: String? = null, weight: Int? = null) = WorkItem(
            number, "Item $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels.toList(),
            createdAt = "2026-03-15T09:00:00Z", closedAt = closed, milestone = release, weight = weight,
        )
        hold("app", listOf(item(12, "type::bug", "state::blocked"), item(13, "type::enhancement", closed = "2026-03-16T09:00:00Z", release = "1.0", weight = 3)))
        hold("lib", listOf(item(12, "bug", "Feature"), item(13, "BUG", closed = "2026-03-18T09:00:00Z", release = "1.0", weight = 5)))
        readAt("app", Instant.parse("2026-03-18T09:00:00Z"))
        readAt("lib", Instant.parse("2026-03-16T09:00:00Z"))
        pages(product, reached(product)) { client ->
            val html = client.get("/report").bodyAsText()
            val seen = visible(html)
            assertTrue("new: never read, not counted." in seen && "lib read on 2026-03-16" in seen, seen)
            assertTrue("<span class=\"figure\">4</span><span class=\"muted\">app 2 · lib 2</span>" in html, html)
            // The delivery time is that of both closed items together, 2 days of app and 3 of lib at the 85th percentile.
            assertTrue("85 %, over all time · app 1.0 · lib 3.0" in html, html)
            fun table(name: String) = rows(html.substringAfter("aria-label=\"$name\"").substringBefore("</table>")).drop(1)
            assertEquals(listOf("Created", "4 app 2 · lib 2", "0 app 0 · lib 0"), table("Against the previous period, from 2026-03-03 to 2026-03-10").first().take(3))
            assertEquals("2.0 app 1.0 · lib 3.0", table("Against the previous period, from 2026-03-03 to 2026-03-10").last()[1])
            assertEquals(listOf(listOf("closed", "2 app 1 · lib 1", "50 %"), listOf("waiting", "1 app 1 · lib 0", "25 %"), listOf("To qualify", "1 app 0 · lib 1", "25 %")), table("By queue"))
            assertEquals(listOf(listOf("1.0 · app", "1 app 1 · lib 0", "25 %")), table("By release").filter { it.first() == "1.0 · app" })
            assertEquals(listOf(listOf("bug", "3 app 1 · lib 2", "75 %"), listOf("enhancement", "2 app 1 · lib 1", "50 %")), table("By Type"))
            assertEquals(listOf(listOf("none", "2 app 2", "100 %")), table("By Area"))
            assertTrue("Not counted here, without this criterion: lib." in seen, seen)
            // No group has 5 work items: the distributions are folded, under a line that names them.
            assertTrue("Small groups (5) no group of 5 work items or more: By queue, By release, By assignee, By Type, By Area" in seen, seen)
            assertTrue("Weight of the closed work items, by tracker: app 3 points · lib 5 hours." in seen, seen)
            assertTrue("No work item waits for another tracker." in seen, seen)
            assertTrue("app#12" in seen && "lib#12" in seen && "<h2><span class=\"mono\">" !in html, html)
            assertEquals(listOf("app#13", "lib#13"), Regex("(app|lib)#13").findAll(seen).map { it.value }.toList().distinct().sorted())
            // The filter on two trackers, one of them never read, still gives the report of the product.
            assertTrue("app 2" in visible(client.get("/report?tracker=app&tracker=new").bodyAsText()))
            // One username at two addresses is two people until someone says they are one (R32).
            hold("app", listOf(item(14).copy(assignees = listOf("ana"))))
            hold("lib", listOf(item(14).copy(assignees = listOf("ana"))))
            val two = client.get("/report").bodyAsText()
            assertEquals(listOf("ana · app", "ana · lib"), rows(two.substringAfter("aria-label=\"By assignee\"").substringBefore("</table>")).drop(1).map { it.first() }, two)
        }
    }

    /** product R46: the report of the product lists what a work item of a tracker shown waits for in another tracker. */
    @Test
    fun reportsWhatWaits() = pages { client ->
        holdTheWaits()
        val whole = client.get("/report").bodyAsText()
        assertEquals(table(client.get("/product").bodyAsText(), "Waiting for another tracker"), table(whole, "Waiting for another tracker"))
        val two = table(client.get("/report?tracker=app&tracker=site").bodyAsText(), "Waiting for another tracker")
        assertEquals(listOf("app#13 Item 13 of app"), two.map { it.first() })
    }

    /** product R46: a tracker that does not know the days of its entries yet has "–" as its part of them, is in no total of them, and makes no change; it counts in the rest, and one sentence names it. */
    @Test
    fun countsNoTrackerThatDoesNotKnowYet() = pages { client ->
        fun entered(number: Long, since: String) =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", milestone = "1.0", createdAt = "${since}T08:00:00Z", releaseSince = since, blockedSince = since)
        hold("app", listOf(entered(1, "2026-03-12"), entered(2, "2026-03-13"), entered(3, "2026-03-05")))
        hold("lib", listOf(entered(1, "2026-03-14"), entered(2, "2026-03-15")))
        fun entries(html: String) = table(html, "Against the previous period").filter { it.first() in listOf("Created", "New blockages", "Release entries") }.map { it.drop(1) }
        suspend fun report() = client.get("/report?tracker=app&tracker=lib").bodyAsText()
        assertEquals(List(3) { listOf("4 app 2 · lib 2", "1 app 1 · lib 0", "↑ +3" + if (it == 1) ", worse" else "") }, entries(report()))

        setting("lib", "firstReadOn", "2026-03-17")
        val html = report()
        val alone = listOf("2 app 2 · lib –", "1 app 1 · lib –")
        assertEquals(listOf(listOf("4 app 2 · lib 2", "1 app 1 · lib 0", "↑ +3"), alone + "↑ +1, worse", alone + "↑ +1"), entries(html))
        val said = "HERMES first read lib on 2026-03-17 and does not know the days of the new blockages and release entries before that: they are right for a period that starts on 2026-03-18 or later"
        assertTrue(said in visible(html) && "HERMES first read app" !in visible(html), visible(html))
        assertTrue("Release entries (2)" in html && "Item 2 · entered 1.0 on 2026-03-15" !in visible(html), visible(html))
        // The period is known of both, the one before it of app alone: nothing to compare.
        setting("lib", "firstReadOn", "2026-03-10")
        assertEquals(listOf("4 app 2 · lib 2", "1 app 1 · lib –", "–"), entries(report()).last())
        // None knows them: there is no total.
        for (name in listOf("app", "lib")) setting(name, "firstReadOn", "2026-03-17")
        val none = report()
        assertEquals(listOf("– app – · lib –", "– app – · lib –", "–"), entries(none).last())
        assertTrue("Release entries (–)" in none && "HERMES first read app" in visible(none), visible(none))
    }

    /** application-theme R16: in the report of several trackers, the figures that carry the part of each one fold on a phone, and the change, the release and its risk stay. */
    @Test
    fun foldsThePartsOfTheTrackers() = pages { client ->
        hold("app", listOf(WorkItem(1, "One", WorkItemState.OPEN, "", milestone = "1.0")), listOf(Milestone(1, "1.0", true)))
        val html = client.get("/report?tracker=app&tracker=lib").bodyAsText()
        fun folded(heading: String) = Regex("<th[^>]* class=\"[^\"]*(fold-\\d)\"[^>]*>([^<]*)</th>").findAll(html.substringAfter("<h2>$heading").substringBefore("</thead>")).map { "${it.groupValues[2]}: ${it.groupValues[1]}" }.toList()
        assertEquals(listOf("This period: fold-2", "Previous period: fold-2"), folded("Period statistics"))
        assertEquals(listOf("Created: fold-2", "Closed: fold-2"), folded("Created and closed, by slice of 7 days"))
        assertEquals(listOf("Tracker: fold-3", "Due date: fold-3", "Projected end: fold-2", "Cautious date (P85): fold-3", "Remaining: fold-3"), folded("Ongoing releases"))
    }

    /** product R46: on products drawn at random, each total is the sum of its parts, the part of a tracker is what its own report says, and the medians are those of all the work items. */
    @Test
    fun addsUpTheReport() {
        val product = productOf(example, tracker("app"), tracker("lib"))
        repeat(8) { seed ->
            val random = Random(seed)
            fun day(from: Int) = "2026-03-${(from + random.nextInt(8)).toString().padStart(2, '0')}"
            val drawn = listOf("app", "lib").associateWith { name ->
                (1L..random.nextInt(1, 30)).map { number ->
                    val created = day(1 + random.nextInt(2) * 8)
                    val closed = if (random.nextBoolean()) day(11) + "T12:00:00Z" else null
                    WorkItem(
                        number, "Item $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "",
                        labels = listOfNotNull("type::bug".takeIf { random.nextBoolean() }, "state::blocked".takeIf { random.nextBoolean() }, "to-raise".takeIf { random.nextBoolean() }),
                        milestone = "1.0".takeIf { random.nextBoolean() }, createdAt = "${created}T08:00:00Z", closedAt = closed,
                        assignees = listOfNotNull("ana".takeIf { random.nextBoolean() }, "bo".takeIf { random.nextBoolean() }),
                        blockedSince = day(11).takeIf { random.nextBoolean() }, releaseSince = day(11).takeIf { random.nextBoolean() },
                    ).also { }
                }
            }
            drawn.forEach { (name, items) -> hold(name, items) }
            // The same work items under numbers of their own, as one tracker would hold them.
            val pooled = drawn.getValue("app") + drawn.getValue("lib").map { it.copy(number = it.number + 1000) }
            val window = reportWindow(pooled, KDay(2026, 3, 18))
            val expected = reportPeriodStats(pooled, window, emptyList())
            pages(product, reached(product)) { client ->
                val pageOf = listOf("", "?tracker=app", "?tracker=lib").map { client.get("/report$it").bodyAsText() }
                fun tables(html: String) = Regex("aria-label=\"([^\"]*)\">\\s*<table>(.*?)</table>", RegexOption.DOT_MATCHES_ALL).findAll(html)
                    .associate { it.groupValues[1].substringBefore(" · ") to rows(it.groupValues[2]).drop(1) }
                val (all, app, lib) = pageOf.map(::tables)
                val (total, first, second) = pageOf.map { html -> Regex("<span class=\"figure(?: zero)?\">(\\d+)</span>").findAll(html).map { it.groupValues[1].toInt() }.toList() }
                assertEquals(total, first.zip(second, Int::plus), "seed $seed")
                fun parts(cell: String) = Regex("(?:app|lib) (\\d+)").findAll(cell).map { it.groupValues[1].toInt() }.toList()
                var checked = 0
                for ((name, table) in all) for (row in table) for (column in row.indices) {
                    val parts = parts(row[column])
                    // A median is never added.
                    if (parts.size < 2 || row.first().startsWith("Median")) continue
                    val value = row[column].substringBefore(" app ").trim().toInt()
                    assertEquals(value, parts.sum(), "seed $seed $name $row")
                    fun alone(of: Map<String, List<List<String>>>) = of[name]?.firstOrNull { it.first() == row.first() }?.get(column)?.substringBefore(" ")?.toInt()
                    if (name != "By release" && alone(app) != null && alone(lib) != null) assertEquals(listOf(alone(app), alone(lib)), parts, "seed $seed $name $row")
                    checked++
                }
                assertTrue(checked > 3, "seed $seed $all")
                val panel = pageOf.first().substringAfter("id=\"small-groups\"", "").substringBefore("</details>")
                for ((name, table) in all) if (name.startsWith("By ")) assertEquals(table.all { it[1].substringBefore(" ").toInt() < 5 }, "aria-label=\"$name\"" in panel, "seed $seed $name $table")
                assertFalse("small-groups" in pageOf[1] + pageOf[2], "seed $seed")
                val median = expected.indicators.last().value?.let { "%.1f".format(Locale.ROOT, it) } ?: "n/a"
                assertEquals(median, all.values.first { table -> table.any { it.first().startsWith("Median") } }.last()[1].substringBefore(" "), "seed $seed")
                expected.leadTimeP85?.let { assertTrue("85th percentile $it days" in visible(pageOf.first()), "seed $seed ${visible(pageOf.first())}") }
            }
        }
    }

    /** Keeps the cache of the tracker of that name as if it had been read [at] that instant. */
    private fun readAt(name: String, at: Instant) = LocalStore.open(database, Clock.fixed(at, ZoneOffset.UTC)).use {
        val (url, project) = "https://$name.example.org/api/v4" to "group/$name"
        it.replaceProjectCache(url, project, store.workItems(url, project), store.milestones(url, project))
    }

    /** product R10: a page that counts over several trackers says which one was read more than 24 hours before the last read of those it counts, and no other page does. */
    @Test
    fun saysAnOldReading() {
        val latest = Instant.parse("2026-03-18T09:00:00Z")
        val old = latest.minusSeconds(24 * 3600 + 1)
        readAt("app", latest)
        readAt("lib", latest.minusSeconds(24 * 3600))
        readAt("site", old)
        val said = "site read on ${dayOf(old)}"
        pages { client ->
            for (address in listOf("/work-items", "/categorisation", "/themes", "/to-do", "/insights", "/report")) {
                val html = visible(client.get(address).bodyAsText())
                assertTrue(said in html && "lib read on" !in html && "app read on" !in html, "$address $html")
            }
            // "lib" and "site" are a second apart; a tracker that the filter leaves out is not compared.
            for (address in listOf("/work-items?tracker=lib&tracker=site", "/work-items?tracker=app&tracker=lib", "/categorisation?tracker=lib&tracker=site", "/themes?tracker=site", "/to-do?tracker=site", "/milestones", "/report?tracker=site")) {
                assertFalse(" read on " in visible(client.get(address).bodyAsText()), address)
            }
        }
    }

    /** product R43: a release of the weekly report leads to the work items of its tracker alone, and nowhere when their page does not cover it. */
    @Test
    fun leadsFromTheReportToItsTracker() {
        holdTheSameReleases()
        fun links(html: String) = Regex("href=\"(/milestones/[^\"]*)\"").findAll(html.substringAfter("<main")).map { it.groupValues[1] }.toList()
        fun to(tracker: String) = listOf("1.0", "2.0").map { "/milestones/$tracker/$it" }
        pages { client -> assertEquals(names.flatMap(::to), links(client.get("/report").bodyAsText())) }
        val apart = productOf(example, tracker("app", """, "parts": ["report"]"""), tracker("lib"))
        pages(apart, reached(apart)) { client ->
            val html = client.get("/report").bodyAsText()
            assertTrue("<span class=\"mono\">1.0</span>" in html, html)
            assertEquals(to("lib"), links(html))
        }
    }

    /** work-queues R42: in a product, each tracker leaves out the labels of its own profile, says it under its name, and leads to its own work items. */
    @Test
    fun leavesOutTheLabelsOfEachTracker() {
        for (name in names) hold(name, listOf(1L, 2L).map { WorkItem(it, "Item $it of $name", WorkItemState.OPEN, "", labels = listOf("state::ready", "epic").take(it.toInt())) })
        val product = productOf(example, tracker("app", """, "context": {"workQueues": {"leftOut": ["epic"]}}"""), tracker("lib"), tracker("site", """, "parts": ["queues"], "context": {"workQueues": {"leftOut": ["EPIC"]}}"""))
        pages(product, reached(product)) { client ->
            val html = client.get("/to-do").bodyAsText()
            val said = html.substringAfter("<div id=\"left-out\">").substringBefore("</div>")
            assertEquals("app: 1 open work item is left out of this page by a label: epic (1). Settings site: 1 open work item is left out of this page by a label: epic (1). Settings", visible(said))
            assertEquals(listOf("/work-items?label=epic&amp;tracker=app", "/settings#v:workQueues.leftOut", "/settings#v:workQueues.leftOut"), Regex("href=\"([^\"]+)\"").findAll(said).map { it.groupValues[1] }.toList())
            val list = visible(planCopy(html))
            assertTrue("6 open work items: 4 next to start · 0 waiting · 2 left out (epic)" in list, list)
            assertEquals(listOf(false, true, false), names.map { "Item 2 of $it" in list })
            // With the filter, the list, its count and the line are those of the tracker shown.
            val alone = client.get("/to-do?tracker=app").bodyAsText()
            assertTrue("2 open work items: 1 next to start · 0 waiting · 1 left out (epic)" in visible(planCopy(alone)) && "app: 1 open work item is left out" in visible(alone) && "site: 1" !in visible(alone), visible(alone))
            assertFalse("left out" in visible(client.get("/to-do?tracker=lib").bodyAsText()))
        }
    }

    /** product R43, R45: "To do" has one card of figures and one list for its trackers, and in its folded panels a block for each, from its own work items, words and settings, with its name and its numbers; the figures lead to the queues, and what one tracker lacks takes nothing from the others. */
    @Test
    fun plansEachTracker() {
        holdTheSamePlans()
        plansOf("lib").initiatives = listOf(Initiative("Heart", listOf("core"), 3))
        plansOf("lib").queueLimit = 12
        fun blocks(html: String) = Regex("<div[^>]*>\\s*<p style=\"[^\"]*\">(app|lib|site)</p>").split(html).drop(1)
        fun figures(html: String) = html.substringAfter("aria-label=\"Figures\">").substringBefore("</section>").let { card ->
            assertFalse("<h3>" in card, card)
            Regex("<dt>(.*?)</dt>\\s*<dd>(.*?)</dd>").findAll(card).joinToString { "${visible(it.groupValues[2])} ${visible(it.groupValues[1])}" }
        }
        val product = planned()
        pages(product, reached(product)) { client ->
            val html = client.get("/to-do").bodyAsText()
            val seen = visible(html).replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")
            assertTrue(names.joinToString(" ") { "$it group/$it on $it.example.org · last refresh TIME" } in seen, seen)
            assertTrue("<form action=\"/to-do\" method=\"get\" class=\"filters\">" in html && "Tracker: all" in seen, html)
            // What site lacks is said of it, outside the list; its open work items are listed all the same.
            assertEquals(listOf("site: The profile does not say which workflow state feeds which queue."), Regex("(?:\\w+: )?The profile [^.]*\\.").findAll(seen).map { it.value }.toList())
            assertEquals("12 open work items, 2 development, 4 next to start, 3 other states, 3 waiting", figures(html))
            // Each figure leads to its queue, and no place of the page is there twice.
            val places = Regex(" id=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList()
            assertEquals(places.distinct(), places)
            assertEquals(
                listOf("queue-development", "queue-next-to-start", "queue-other-states", "waiting"),
                Regex("<dt><a href=\"#([^\"]+)\">").findAll(html).map { it.groupValues[1] }.toList().onEach { assertTrue(it in places, it) },
            )

            val list = planCopy(html)
            assertEquals(emptyList(), blocks(list))
            for (name in names) for (title in listOf("Twelve", "Thirteen", "Fourteen", "Fifteen")) assertEquals(1, visible(list).split("$title of $name").size - 1, "$title of $name")
            for (name in names) assertTrue("href=\"https://$name.example.org/items/12\"" in list, list)
            assertTrue("12 open work items: " in visible(list) && "href=\"https://requests.example.org/issues/101\"" in list, list)
            // The request that the three wait for has one group.
            assertEquals(listOf("Development (2)", "Next to start (4)", "Other states (3)", "Waiting (3): by blocker, the first initiative first"), queues(list))
            assertEquals(1, visible(list).split("#101").size - 1, list)
            assertEquals(listOf("lib#13", "Thirteen of lib", "", "unblocks lib#14"), rows(list).single { "Thirteen of lib" in it }.drop(1))
            // The initiative is that of lib alone, though the two others have its theme.
            assertTrue("Heart · lib (core)" in visible(list), list)
            assertEquals(setOf("lib"), rows(list.substringBefore("id=\"waiting\"")).filter { it.first() == "Heart · lib" }.map { it[1].substringBefore('#') }.toSet())

            assertTrue("<summary>Capacity <span class=\"muted\">app: 1 dated release, 1 overdue · lib: no dated release · site: no dated release</span></summary>" in html, html)
            val loads = html.substringAfter("id=\"capacity\"").substringBefore("</details>").split("<h3>").drop(1)
            assertEquals(listOf("app" to listOf("1.0", "4"), "lib" to listOf("No release", "4"), "site" to listOf("No release", "4")), loads.map { visible(it.substringBefore("</h3>")) to rows(it).drop(1).single().take(2) })
            assertEquals(listOf("By release and theme", "Capacity", "Settings of this page"), panels(html))
            val releases = blocks(unlinked(html.substringAfter("<div id=\"release-copy\"").substringBefore("</details>"))).map(::visible)
            assertEquals(listOf("Release 1.0, due 2026-03-10 (4 work items)", "No release (4 work items)", "No release (4 work items)"), releases.map { it.substringBefore(" Theme") })
            for ((name, view) in names zip releases) assertTrue("$name#13 Thirteen of $name" in view, view)
            for (name in names) for (form in listOf("limit", "initiatives")) assertTrue("<form action=\"/to-do/$form/$name\" method=\"post\">" in html, "$form $name")
            for (name in names) for (button in listOf("Save", "Save the initiatives")) assertTrue("aria-label=\"$button · $name\">$button</button>" in html, "$button $name")
            val lists = names.flatMap { listOf("known-themes-$it", "known-subjects-$it") }
            assertEquals(lists, Regex("<datalist id=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList())
            assertEquals(lists, Regex(" list=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.distinct().toList())
            // What the list makes of the settings of the three is said once, above their forms.
            val said = "Queues not started and the waiting list are limited to 12 lines. The list takes the largest number of lines of these trackers. An initiative covers the themes of its own tracker, and its subjects in all of them. The weights of the other themes add up: 3 in this list."
            assertTrue("$said app" in seen, seen)
            assertEquals(1, seen.split("limited to").size - 1, seen)

            // The filter keeps one tracker, with its name, and so does each form of the page.
            val one = client.get("/to-do?tracker=lib&tracker=elsewhere").bodyAsText()
            assertFalse("of app" in one || "of site" in one || "group/app" in one, one)
            assertTrue("Tracker: lib" in visible(one) && "lib#12" in visible(one) && "Heart (core)" in visible(one), one)
            assertFalse("One list for" in one || "The list takes the largest" in one, one)
            assertEquals(
                listOf("/refresh?back=%2Fto-do&amp;tracker=lib", "/to-do/limit/lib?tracker=lib", "/to-do/initiatives/lib?tracker=lib"),
                Regex("<form action=\"([^\"]+)\" method=\"post\"").findAll(one.substringAfter("<main")).map { it.groupValues[1] }.toList(),
            )

            // app has nothing open: it says so, keeps its settings, and the list is that of the others.
            hold("app", listOf(WorkItem(12, "Twelve of app", WorkItemState.CLOSED, "")))
            val empty = client.get("/to-do").bodyAsText()
            assertTrue("<p>app: The project has no open work item: those you create in the tracker show here after a refresh.</p>" in empty, empty)
            assertEquals("8 open work items, 1 development, 2 next to start, 3 other states, 2 waiting", figures(empty))
            assertTrue("One list for lib, site: " in visible(empty), empty)
            assertTrue("<span class=\"muted\">lib: no dated release · site: no dated release</span>" in empty && "action=\"/to-do/limit/app\"" in empty, empty)

            // One tracker alone has open work items: the list is its own, and says nothing of several.
            hold("site", emptyList())
            val alone = client.get("/to-do").bodyAsText()
            assertTrue("lib#12" in planCopy(alone) && "Heart (core)" in visible(alone), alone)
            assertFalse("One list for" in alone || "The list takes the largest" in alone, alone)

            // Nothing is open anywhere: each tracker says so, and the page has its settings only.
            for (name in names) hold(name, emptyList())
            val none = client.get("/to-do").bodyAsText()
            assertEquals(names, Regex("<p>(\\w+): The project has no open work item").findAll(none).map { it.groupValues[1] }.toList())
            assertEquals(listOf("Settings of this page"), panels(none))
            assertFalse("plan-copy" in none || "copy-brief" in none || "Figures" in none, none)
        }
    }

    /** product R45: the list of the trackers is read from top to bottom, each work item once, by the rank of its priority; its explanation says which trackers it holds, how their priorities compare and which due dates count; a request, a circle and an inconsistency stand once for them all. */
    @Test
    fun ordersTheQueuesOverTheTrackers() {
        val product = productOf(
            example, tracker("app"),
            tracker(
                "lib", """, "context": {"dependencies": {"workflowStates": ["todo", "doing"], "blockedLabel": "waiting", "fallbackState": "todo", "nearFinalStates": [], "priorityScale": ["high", "low"]}, "priorityRanks": {"low": 3},
                    "workQueues": {"stateQueues": {"development": ["doing"], "nextToStart": ["todo"]}, "dueSoonDays": 60}}""",
            ),
            tracker("site", """, "context": {"dependencies": {"priorityScale": []}}"""),
        )
        fun item(name: String, number: Long, vararg labels: String, blockedBy: String? = null) = WorkItem(
            number, "Title $number of $name.", WorkItemState.OPEN, at(name, number), blockedBy?.let { "## Blocked by\n\n$it\n" }.orEmpty(), labels = labels.toList(), assignees = listOf("ana"),
        )
        val request = "https://requests.example.org/issues/101"
        hold(
            "app",
            listOf(
                item("app", 1, "state::ready", "priority::2"), item("app", 2, "state::ready", "priority::1"), item("app", 3, "state::ready", "priority::4"), item("app", 4, "state::blocked", "priority::3", blockedBy = at("lib", 1)),
                item("app", 5, "state::blocked", "priority::3", blockedBy = request), item("app", 6, "state::doing"), item("app", 7, "state::blocked", "priority::3", blockedBy = at("lib", 7)),
            ),
        )
        hold(
            "lib",
            listOf(
                item("lib", 1, "todo", "high"), item("lib", 2, "todo", "low"), item("lib", 3, "waiting", "low", blockedBy = at("app", 6)), item("lib", 4, "waiting", "low", blockedBy = request),
                item("lib", 5, "todo"), item("lib", 7, "waiting", "low", blockedBy = at("app", 7)),
            ),
        )
        hold("site", listOf(item("site", 1, "state::ready")))
        pages(product, reached(product)) { client ->
            // The short copy leaves out a line of "After unblocking" whose blocker is not in it.
            fun list(html: String) = rows(planCopy(html).substringBefore("id=\"waiting\"").replace("<tr data-full-only=\"\">", "<tr>")).filter { '#' in it[0] }.map { it.first() to it.last() }
            val html = client.get("/to-do").bodyAsText()
            val seen = visible(planCopy(html))
            assertEquals(listOf("Development (1)", "Next to start (7)", "After unblocking (2)"), queues(planCopy(html)).dropLast(1))
            assertEquals(
                listOf(
                    "app#6" to "unblocks lib#3", "lib#1" to "unblocks app#4", "app#2" to "", "app#1" to "", "lib#2" to "", "app#3" to "", "lib#5" to "", "site#1" to "",
                    "app#4" to "after lib#1", "lib#3" to "after app#6",
                ),
                list(html),
            )
            val waiting = visible(planCopy(html).substringAfter("id=\"waiting\"").substringBefore("</table>"))
            for (said in listOf("app#7 waits for lib#7 , lib#7 waits for app#7", "app#5 Title 5 of app.", "lib#4 Title 4 of lib.")) assertTrue(said in waiting, "$said\n$waiting")
            assertEquals(1, waiting.split("#101").size - 1, waiting)
            // Site has no priority scale, so its work item lacks nothing.
            assertTrue("Without priority (2): app#6 , lib#5" in seen.replace(Regex("(?i)(without|no) priority"), "Without priority"), seen)

            // Every open work item is there once, and those of each tracker alone are the same.
            fun titles(page: String) = Regex("Title \\d+ of \\w+").findAll(visible(planCopy(page))).map { it.value }.toList().sorted()
            val all = titles(client.get("/to-do?limit=0").bodyAsText())
            assertEquals(14, all.distinct().size)
            assertEquals(all.distinct(), all)
            assertEquals(all, names.flatMap { titles(client.get("/to-do?limit=0&tracker=$it").bodyAsText()) }.sorted())

            val explained = listOf(
                "One list for app, lib, site: each step holds the work items of all these trackers, by what the profile says of the states of each. Work items that the rules leave equal follow the order of the trackers, then their number.",
                "Priorities are compared by their rank, 1 for the highest: app: priority::1 = 1, priority::2 = 2, priority::3 = 3, priority::4 = 4 · lib: high = 1, low = 3 (ranks given by the profile) · site: no priority scale, so its work items come after those that have a priority.",
                "then a due date within 30 (app), 60 (lib), 30 (site) days, then the priority",
            )
            for (copy in listOf("data-brief-only", "data-full-only")) for (said in explained) assertTrue(said in visible(copied(planCopy(html), copy)), "$copy: $said\n$seen")
            // Alone, a tracker has its own scale, and nothing to compare it with.
            val lib = client.get("/to-do?tracker=lib").bodyAsText()
            assertEquals(listOf("lib#1", "lib#2", "lib#5"), list(lib).map { it.first })
            assertFalse("One list for" in lib || "their rank" in lib, lib)
            assertTrue("a due date within 60 days" in visible(lib), lib)

            // The limit of the address cuts the one list.
            assertEquals(listOf("app#6", "lib#1", "app#4"), list(client.get("/to-do?limit=1").bodyAsText()).map { it.first })
            useLanguage("fr")
            val french = try { visible(client.get("/to-do").bodyAsText()) } finally { useLanguage("en") }
            for (said in listOf("Une seule liste pour app, lib, site", "Les priorités se comparent par leur rang, 1 pour la plus haute", "low = 3 (rangs donnés par le profil)")) assertTrue(said in french, "$said\n$french")
        }
    }

    /** product R43, R45: a copy of "To do" takes the list of the trackers shown, under one title; the short one holds its two queues, and is not offered when no tracker shown has a state for them. */
    @Test
    fun copiesThePlansShown() {
        holdTheSamePlans()
        val product = planned()
        pages(product, reached(product)) { client ->
            fun full(html: String) = copied(planCopy(html), "data-brief-only")
            fun brief(html: String) = copied(planCopy(html), "data-full-only")
            val html = client.get("/to-do").bodyAsText()
            assertTrue("id=\"copy-brief\"" in html && "id=\"copy-plan\"" in html, html)
            assertEquals(1 to 1, full(html).split("Work to do, by step").size - 1 to brief(html).split("Next developments and analyses").size - 1)
            assertEquals(listOf("Development (2)", "Next to start (4)", "Other states (3)"), queues(full(html)).dropLast(1))
            assertEquals(listOf("Next to start (4)"), queues(brief(html)))
            assertEquals(listOf("app#13", "lib#13", "app#14", "lib#14"), rows(brief(html)).map { it.first() }.filter { '#' in it })
            // All that a mail receives carries its style.
            assertFalse("class=" in planCopy(html), planCopy(html))

            val site = client.get("/to-do?tracker=site").bodyAsText()
            assertTrue("id=\"copy-plan\"" in site && "id=\"copy-brief\"" !in site, site)
            assertTrue("site#12" in full(site), site)
        }
    }

    /** product R48: a page covers the trackers that take part in it, offers no other but on the page of the work items, whose box is not ticked, and names those that the profile leaves out. */
    @Test
    fun coversTheTrackersOfEachPart() {
        val requests = """{"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
        val product = productOf(example, tracker("app", """, "access": "write""""), tracker("lib"), tracker("site", """, "parts": ["links"]"""), requests)
        pages(product, reached(product)) { client ->
            for (address in listOf("/work-items", "/work-items?tracker=requests")) {
                val html = client.get(address).bodyAsText()
                assertEquals(listOf("app#12", "app#13", "lib#12", "lib#13"), items(html), address)
                assertTrue("Not in this page, by the profile: site, requests. See the open work items of site" in visible(html), html)
                assertEquals(listOf("app" to true, "lib" to true, "site" to false), boxes(html))
                assertTrue("Tracker: app, lib" in visible(html) && "value=\"requests\"" !in html, html)
            }
            assertFalse("of site" in client.get("/work-items.csv").bodyAsText())
            val plans = client.get("/to-do?tracker=site").bodyAsText()
            assertTrue("Not in this page, by the profile: site, requests." in visible(plans) && "Twelve of app" in plans && "Twelve of lib" in plans, plans)
            assertFalse("value=\"site\"" in plans || "of site" in plans, plans)
            assertEquals(HttpStatusCode.NotFound, client.form("/to-do/limit/site", "limit" to "3").status)
            val notes = client.get("/release-notes?tracker=site").bodyAsText()
            assertTrue("Not in this page, by the profile: site, requests." in visible(notes), notes)
            assertEquals(listOf("New release note · app", "New release note · lib"), panels(notes))
            val report = client.get("/report?tracker=site").bodyAsText()
            assertTrue("Not in this page, by the profile: site, requests." in visible(report), report)
            // The project lines and the parts are those of the trackers of the report only.
            assertEquals(listOf("app", "lib"), Regex("<span class=\"mono\">([a-z]+)</span> group/").findAll(report).map { it.groupValues[1] }.toList(), report)
            assertTrue("app 0 · lib 0" in visible(report) && "site 0" !in visible(report), report)
        }
        val none = productOf(example, tracker("site", """, "parts": ["links"]"""))
        pages(none, reached(none)) { client ->
            for (address in listOf("/work-items", "/themes", "/to-do", "/release-notes", "/report")) client.get(address).bodyAsText().let { html ->
                assertTrue("Not in this page, by the profile: site." in visible(html), html)
                assertFalse("<table" in html || "Twelve" in html || "/new" in html, html)
            }
        }
    }

    /** The boxes of the filter "Tracker" of a page, each with whether it is ticked. */
    private fun boxes(html: String) = Regex("<input type=\"checkbox\" name=\"tracker\" value=\"([a-z]+)\"( checked=\"checked\")?>").findAll(html).map { it.groupValues[1] to (it.groupValues[2] != "") }.toList()

    /**
     * product R48, R43: a tracker left out of the page of the work items is listed there for who picks it, with its open work items alone, in the list and in the export: it has no panel, misses
     * nothing and has no form, even where HERMES may write, but the button that puts one in "To do", which stands out of the form of the selection, and the way to the search of similar work. "Product" leads there, and "Refresh" comes back there.
     */
    @Test
    fun listsATrackerLeftOutForWhoPicksIt() {
        val product = productOf(example, tracker("app", """, "access": "write""""), tracker("lib"), tracker("site", """, "access": "write", "parts": ["links"]"""))
        for (name in names) hold(name, listOf(WorkItem(12, "Twelve of $name", WorkItemState.OPEN, ""), WorkItem(13, "Thirteen of $name", WorkItemState.OPEN, ""), WorkItem(14, "Fourteen of $name", WorkItemState.CLOSED, "")))
        suspend fun HttpClient.page(query: String) = get("/work-items$query").bodyAsText()
        suspend fun HttpClient.export(query: String) = get("/work-items.csv$query").bodyAsText().lines().drop(1).filter { it.isNotEmpty() }.map { it.split(";").let { (tracker, number) -> "$tracker#$number" } }
        val picked = "site is only followed: you picked it here, with its open work items. They count nowhere else, but for those put in “To do”."
        setting("app", "links", """[{"request": 500, "workItems": [12]}]""")
        pages(product, reached(product)) { client ->
            val plain = client.page("")
            assertTrue("4 of 6 work items" in visible(plain) && "of site" !in plain.replace("items of site", "") && "missing" in plain && picked !in visible(plain), visible(plain))
            assertTrue("href=\"/work-items?tracker=site\"" in plain, plain)
            // The trackers of the page, all of them, are the page as it is.
            assertEquals(plain, client.page("?tracker=app&tracker=lib"))

            for (query in listOf("?tracker=site", "?state=closed&tracker=site", "?state=all&tracker=site")) {
                val alone = client.page(query)
                assertEquals(listOf("site#12", "site#13"), items(alone), query)
                assertEquals(listOf("site#12", "site#13"), client.export(query), query)
                assertTrue(picked in visible(alone) && "Not in this page" !in visible(alone) && "Tracker: site" in visible(alone), visible(alone))
                assertEquals(listOf("app" to false, "lib" to false, "site" to true), boxes(alone))
                for (none in listOf("class=\"insights\"", "class=\"segmented\"", "missing", "/edit", "id=\"bulk-edit\"", "name=\"item\" value=\"site#12\" aria-label=\"Select")) assertFalse(none in alone, "$none\n$alone")
                // No column of its own: the card would scroll sideways.
                assertTrue(list(alone).all { "To do" !in it && "Put in “To do”" in it.getValue("Title") }, alone)
                assertTrue("href=\"/work-items/similar?item=site%2312\" aria-label=\"Look for work similar to site#12\"" in alone && "similar?item=" !in plain, alone)
            }

            val both = client.page("?state=all&tracker=app&tracker=site")
            assertEquals(listOf("app#12", "app#13", "app#14", "site#12", "site#13"), items(both))
            assertEquals(listOf("app#12", "app#13", "app#14", "site#12", "site#13"), client.export("?state=all&tracker=app&tracker=site"))
            // The share of the tracked requests is that of the team's own list.
            assertTrue("5 of 8 work items · 1 tracked request (33 %)" in visible(both) && "class=\"insights\"" in both, visible(both))
            // An edit comes back to the list as it was picked.
            val query = "?tracker=app&tracker=site"
            for (address in listOf("/work-items/app/12", "/work-items/bulk")) assertEquals("/work-items$query", client.form("$address$query").headers[HttpHeaders.Location], address)
            // A form holds no other: the buttons of the rows are those of a form that stands before.
            val selection = both.substringAfter("id=\"work-items\"").substringBefore("</form>")
            val buttons = Regex("<button[^>]*form=\"take\"[^>]*>").findAll(selection).map { it.value }.distinct().toList()
            assertTrue(buttons.size == 2 && "name=\"item\"" in buttons[0] && "value=\"site#12\"" in buttons[0] && "<form" !in selection, selection)
            assertEquals(1, Regex("<form action=\"/to-do/taken\"").findAll(both).count())
            assertEquals(listOf("/work-items/app/12/edit", "/work-items/app/13/edit", "/work-items/app/14/edit"), Regex("href=\"([^\"?]*/edit)").findAll(both).map { it.groupValues[1] }.distinct().toList())
            assertEquals(HttpStatusCode.SeeOther, client.form("/to-do/taken", "answer" to "take", "back" to "/work-items?tracker=site", "item" to "site#12").status)
            assertEquals(listOf(false, true), list(client.page("?tracker=site")).map { "Put in “To do”" in it.getValue("Title") })
            assertTrue("in “To do”" in list(client.page("?tracker=site"))[0].getValue("Title"))

            val all = "?tracker=app&tracker=lib&tracker=site"
            assertTrue("Tracker: all" in visible(client.page(all)) && items(client.page(all)).size == 6)
            assertEquals("/work-items$all", client.post("/refresh?back=/work-items&${all.drop(1)}").headers[HttpHeaders.Location])
            val trackers = client.get("/product").bodyAsText()
            assertTrue("<a href=\"/work-items?tracker=site\" aria-label=\"See the open work items of site\">see the list</a>" in trackers && Regex("see the list").findAll(trackers).count() == 1, trackers)
        }

        // One that takes part in something else is counted there.
        val planned = productOf(example, tracker("app"), tracker("site", """, "parts": ["queues", "links"]"""))
        pages(planned, reached(planned)) { client ->
            assertTrue("site is left out of this page by the profile: you picked it here, with its open work items only." in visible(client.page("?tracker=site")), visible(client.page("?tracker=site")))
        }

        // A shared view shows what the profile put there.
        val roles = RoleStore(store, rounds = 1).apply { save(mapOf("Admin" to role(Permission.entries, "a"))) }
        val share = ShareLink(store, roles).apply { create() }
        pages(product, reached(product), roles to share) { client ->
            suspend fun shared(path: String) = client.get(path) { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText()
            for (path in listOf("/work-items", "/work-items?tracker=site", "/work-items.csv?tracker=site", "/product")) {
                val html = shared(path)
                assertTrue("app" in html && "Twelve of site" !in html && "tracker=site" !in html && "value=\"site\"" !in html, html)
            }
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
            "/to-do", "/to-do?tracker=app&limit=1", "/report", "/report?days=14", "/report?since=2026-03-01&tracker=app", "/sync", "/sync/preview", "/history", "/history?tracker=app", HELD_PAGE,
            "/release-notes", "/release-notes?tracker=app", "/release-notes/1", "/release-notes/1?tracker=app",
        )
        keepDraft("app", "Spring")
        val answers = listOf(listed, named).map { product ->
            val answers = mutableListOf<String>()
            pages(product, reached(product)) { client ->
                for (address in addresses) answers += client.get(address).bodyAsText()
                // One tracker has no subject beside its themes (product R64, R65).
                assertEquals(HttpStatusCode.NotFound, client.get("/product/subjects/core").status)
                assertEquals(HttpStatusCode.NotFound, client.form("/product/subjects/core", "label" to "app theme:core", "in" to "yes").status)
            }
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

    /**
     * product R45: initiatives saved before the subjects of the product, as HERMES 1.2.0 wrote them, make the same list, byte for byte, though two
     * trackers have the theme "core": a theme never widens to the subject of its name by itself.
     */
    @Test
    fun keepsTheListOfTheInitiativesSavedBefore() {
        holdTheSamePlans()
        setting("app", "toDo.initiatives", """[{"name":"Heart","themes":["core"],"weight":3},{"name":"Docs","themes":["docs"],"weight":1}]""")
        setting("lib", "toDo.initiatives", """[{"name":"Rest","themes":["other"],"weight":2}]""")
        setting("lib", "toDo.otherWeight", "2")
        val product = planned()
        val now = StringBuilder()
        pages(product, reached(product)) { client ->
            for (address in listOf("/to-do", "/to-do?limit=1", "/to-do?tracker=app", "/to-do?tracker=lib")) now.append(planCopy(client.get(address).bodyAsText())).append("\n==\n")
        }
        val left = File("build/to-do-saved-initiatives.html").apply { writeText("$now") }
        assertEquals(ProductPagesTest::class.java.getResource("/to-do-saved-initiatives.html")?.readText(), "$now", "the lists of now are in ${left.absolutePath}")
    }

    /** product R4, R45: the settings of "To do" are kept for the tracker that the address names alone, its themes read with its own prefix, and nothing is written to a tracker, which one that HERMES only reads does not refuse; an address without a name, or with another one, keeps nothing. The list takes the largest limit of its trackers. */
    @Test
    fun keepsTheSettingsOfItsTracker() {
        holdTheSamePlans()
        val product = planned()
        pages(product, reached(product)) { client ->
            fun kept() = names.map { name -> plansOf(name).let { listOf(it.queueLimit, it.otherWeight, it.initiatives) } }
            val unset = listOf(10, 1, emptyList<Initiative>())
            val initiatives = arrayOf("rank" to "1", "name" to "Heart", "themes" to "subject:core, theme:docs", "weight" to "2", "otherWeight" to "4")
            for (address in listOf("/to-do/limit", "/to-do/limit/other", "/to-do/initiatives", "/to-do/initiatives/other")) assertEquals(HttpStatusCode.NotFound, client.form(address, "limit" to "3", *initiatives).status, address)
            for (address in listOf("/to-do/limit/lib", "/to-do/initiatives/lib")) {
                val elsewhere = client.post(address) { header(HttpHeaders.Origin, "https://elsewhere.example"); setBody(FormDataContent(Parameters.build { append("limit", "3"); append("name", "Heart") })) }
                assertEquals(HttpStatusCode.Forbidden, elsewhere.status, address)
            }
            assertEquals(listOf(unset, unset, unset), kept())

            assertEquals("/to-do", client.form("/to-do/limit/lib", "limit" to "1").headers[HttpHeaders.Location])
            assertEquals("/to-do?tracker=lib&tracker=site", client.form("/to-do/initiatives/lib?tracker=site&tracker=lib&tracker=other", *initiatives).headers[HttpHeaders.Location])
            assertEquals("/to-do?tracker=site", client.form("/to-do/limit/site?tracker=site", "limit" to "0").headers[HttpHeaders.Location])
            assertEquals(listOf(unset, listOf(1, 4, listOf(Initiative("Heart", listOf("core", "theme:docs"), 2))), listOf(0, 1, emptyList<Initiative>())), kept())
            assertEquals(listOf(0, 0, 0), writes())

            // Site has no limit, so the list has none; alone, lib keeps its own.
            fun limits(seen: String) = Regex("limited to \\d+ lines|Everything is shown").findAll(seen).map { it.value }.toList()
            val seen = visible(client.get("/to-do").bodyAsText())
            assertEquals(listOf("Everything is shown") to false, limits(seen) to ("more, in the same order." in seen))
            val alone = visible(client.get("/to-do?tracker=lib").bodyAsText())
            assertEquals(listOf("limited to 1 lines") to true, limits(alone) to ("+ 1 more, in the same order." in alone))
        }
    }

    /** product R45: an initiative takes a subject that its field names, in every tracker of the list, and the explanation says so; the field is kept by a product that goes back to one tracker, and absent there otherwise; a save without subject writes what HERMES 1.2.0 wrote. */
    @Test
    fun takesASubjectInAnInitiative() {
        holdASubject()
        said("lib", "topic/find" to "Search")
        val product = shared()
        fun covered(html: String) = rows(planCopy(html)).filter { it.size > 2 && it[1].contains('#') }.filter { it[0].startsWith("Finding") }.map { it[1] }.distinct().sorted()
        fun kept(name: String) = store.setting("https://$name.example.org/api/v4", "group/$name", "toDo.initiatives")
        pages(product, reached(product)) { client ->
            fun row(themes: String, subjects: String) = arrayOf("rank" to "1", "name" to "Finding", "themes" to themes, "subjects" to subjects, "weight" to "3", "otherWeight" to "1")
            client.form("/to-do/initiatives/app", *row("Search", ""))
            assertEquals("""[{"name":"Finding","themes":["Search"],"weight":3}]""", kept("app"))
            // lib#2 blocks app#1: the initiative that needs it takes it (work-queues R14).
            assertEquals(listOf("app#1", "app#3", "lib#2"), covered(client.get("/to-do?limit=0").bodyAsText()))
            client.form("/to-do/initiatives/app", *row("", " se-arch, "))
            assertEquals("""[{"name":"Finding","themes":[],"weight":3,"subjects":["se-arch"]}]""", kept("app"))
            val html = client.get("/to-do?limit=0").bodyAsText()
            assertEquals(listOf("app#1", "app#3", "lib#1", "lib#2"), covered(html))
            assertTrue("Finding · app (subject se-arch)" in visible(html), visible(html))
            assertTrue("<option value=\"Search\"" in html.substringAfter("id=\"known-subjects-app\"").substringBefore("</datalist>") && "Subjects of the product: Search." in visible(html), html)
            assertEquals(3, html.split("<th scope=\"col\">Subjects of the product (separated by commas)</th>").size - 1)
        }
        // Back to one tracker: the subject covers what this one has of it, and saving the form keeps it.
        val alone = productOf(example, tracker("app", """, "access": "write""""))
        pages(alone, reached(alone)) { client ->
            val html = client.get("/to-do?limit=0").bodyAsText()
            assertEquals(listOf("#1", "#3"), covered(html))
            assertTrue("name=\"subjects\" aria-label" in html || Regex("<input type=\"text\" name=\"subjects\"[^>]*value=\"se-arch\"").containsMatchIn(html), html)
            setting("app", "toDo.initiatives", """[{"name":"Finding","themes":["Search"],"weight":3}]""")
            assertFalse("name=\"subjects\"" in client.get("/to-do").bodyAsText())
        }
    }

    /** product R43: "Refresh" and "Read the history" return to the trackers that their page showed, and to all of them for a name that the product has not. */
    @Test
    fun returnsToTheTrackersShown() = pages { client ->
        for (page in listOf("/to-do", "/work-items", "/milestones")) {
            val action = "/refresh?back=${page.replace("/", "%2F")}"
            assertTrue("<form action=\"$action\" method=\"post\" id=\"refresh\">" in client.get(page).bodyAsText(), page)
            assertTrue("<form action=\"$action&amp;tracker=lib\" method=\"post\" id=\"refresh\">" in client.get("$page?tracker=lib").bodyAsText(), page)
            assertEquals(page, client.form(action).headers[HttpHeaders.Location])
            assertEquals("$page?tracker=app&tracker=lib", client.form("$action&tracker=lib&tracker=app&tracker=other").headers[HttpHeaders.Location])
            assertEquals(page, client.form("$action&tracker=other").headers[HttpHeaders.Location])
        }
        assertEquals("/to-do?tracker=lib", client.form("/refresh?back=https://elsewhere.example/&tracker=lib").headers[HttpHeaders.Location])
        val milestones = client.get("/milestones?tracker=lib").bodyAsText()
        assertTrue("<form action=\"/refresh/history?tracker=lib\" method=\"post\" id=\"read-history\">" in milestones, milestones)
        assertEquals("/milestones?tracker=lib", client.form("/refresh/history?tracker=lib").headers[HttpHeaders.Location])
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
            assertEquals("lib: Release 1.0.1 changed." to false, notice.take()?.let { it.text to it.failed })
            assertEquals("/milestones", client.form("/milestones/lib", "title" to "3.0").headers[HttpHeaders.Location])
            assertEquals("lib: Release 3.0 created." to false, notice.take()?.let { it.text to it.failed })
            // lib alone has the identifier 3: it is looked for in the milestones of the tracker of the address.
            client.form("/milestones/lib/3", "title" to "3.1")
            assertEquals("lib: Release 3.1 changed.", notice.take()?.text)
            // Each fake refuses any token but its own.
            val project = "/api/v4/projects/group%2Flib/milestones"
            assertEquals(listOf("PUT $project/1", "POST $project", "PUT $project/3"), sent("lib").map { it.substringBefore(" {") })
            assertEquals(listOf(0, 3, 0), writes())
            assertEquals(others to listOf("1.0.1", "2.0", "3.1"), held(but = "lib") to milestones("lib").map { it.title })

            dryRuns[1].turn(true)
            client.form("/milestones/lib/2", "title" to "2.0", "state" to "close")
            assertEquals("lib: Dry run, nothing was sent. Milestone 2.0: start date 2026-04-01 → -; due date 2026-07-01 → -; closed.", notice.take()?.text)
            client.form("/milestones/app/2", "title" to "2.0", "state" to "close")
            assertEquals("app: Release 2.0 changed.", notice.take()?.text)
            assertEquals(listOf(1, 3, 0), writes())
            assertEquals(listOf(false, true, true), names.map { name -> milestones(name).single { it.id == 2L }.open })
            dryRuns[1].turn(false)

            // site is only read: a form sent all the same reaches nothing.
            client.form("/milestones/site/1", "title" to "1.0.1")
            assertEquals("site: The release could not be saved: site is read-only in the profile." to true, notice.take()?.let { it.text to it.failed })
            client.form("/milestones/site", "title" to "3.0")
            assertEquals(List(2) { "milestones: site: The release could not be saved: site is read-only in the profile." }, err)
            client.form("/milestones/lib", "title" to " ")
            assertEquals("lib: A release needs a title.", notice.take()?.text)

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

    /** product R4: a theme is created, renamed and deleted in the tracker that the address names alone, with its prefix, its separator, its token, its dry run and its access, and the cache of no other is read again, whatever labels they have in common; an address without a name, a name that is none and a tracker outside the page write nothing. */
    @Test
    fun writesTheThemesOfItsTracker() {
        holdTheSameThemes()
        fun cached(name: String) = store.workItems("https://$name.example.org/api/v4", "group/$name").sortedBy { it.number }.flatMap { it.labels }
        fun held(but: String) = (names - but).map { fakes.getValue(it).labels("group/$it") to cached(it) }
        val project = "/api/v4/projects/group%2Flib/labels"
        pages { client ->
            val others = held(but = "lib")
            // Its themes are those of the two others.
            val answer = client.form("/themes/lib/rename?tracker=lib&tracker=other", "theme" to "core", "name" to "heart")
            assertEquals(HttpStatusCode.SeeOther to "/themes?tracker=lib", answer.status to answer.headers[HttpHeaders.Location])
            assertEquals("lib: Renamed: 2 labels of theme:core." to false, notice.take()?.let { it.text to it.failed })
            assertEquals("/themes", client.form("/themes/lib", "name" to "docs:api").headers[HttpHeaders.Location])
            assertEquals("lib: Created: theme:docs:api." to false, notice.take()?.let { it.text to it.failed })
            client.form("/themes/lib/delete?tracker=lib", "theme" to "docs", "confirm" to "yes")
            assertEquals("lib: Deleted: 2 labels of theme:docs." to false, notice.take()?.let { it.text to it.failed })
            // Each fake refuses any token but its own.
            assertEquals(
                listOf("PUT $project/theme%3Acore", "PUT $project/theme%3Acore%3Aapi", "POST $project", "DELETE $project/theme%3Adocs", "DELETE $project/theme%3Adocs%3Aapi"),
                sent("lib").map { it.substringBefore(" {").removeSuffix(" null") },
            )
            assertEquals(listOf(0, 5, 0), writes())
            assertEquals(others, held(but = "lib"))
            assertEquals(listOf("theme:heart", "theme:heart:api", "theme:heart"), cached("lib"))

            dryRuns[1].turn(true)
            for ((path, fields, held) in listOf(
                Triple("", listOf("name" to "new"), "The label theme:new would be created."),
                Triple("/rename", listOf("theme" to "heart", "name" to "core"), "Labels that would be renamed: theme:heart → theme:core, theme:heart:api → theme:core:api."),
                Triple("/delete", listOf("theme" to "heart", "confirm" to "yes"), "Labels that would be deleted: theme:heart, theme:heart:api."),
            )) {
                client.form("/themes/lib$path", *fields.toTypedArray())
                assertEquals("lib: Dry run, nothing was sent. $held", notice.take()?.text)
            }
            client.form("/themes/app/rename", "theme" to "core", "name" to "heart")
            assertEquals("app: Renamed: 2 labels of theme:core.", notice.take()?.text)
            assertEquals(listOf(2, 5, 0), writes())
            dryRuns[1].turn(false)

            // site is only read: a form sent all the same reaches nothing.
            client.form("/themes/site", "name" to "new")
            assertEquals("site: The tracker refused: site is read-only in the profile." to true, notice.take()?.let { it.text to it.failed })
            client.form("/themes/site/rename", "theme" to "core", "name" to "heart")
            client.form("/themes/site/delete", "theme" to "docs", "confirm" to "yes")
            assertEquals("site: Deleted: no label of theme:docs. The tracker refused: theme:docs: site is read-only in the profile." to true, notice.take()?.let { it.text to it.failed })
            assertEquals(listOf("The tracker refused", "theme:core", "theme:core:api", "theme:docs").map { "themes: site: $it: site is read-only in the profile" }, err.map { it.removeSuffix(".") })

            for ((path, fields, said) in listOf(
                Triple("/themes/lib", "name" to " ", "lib: A theme needs a name"), Triple("/themes/lib/rename", "theme" to "heart", "lib: A theme needs a name"), Triple("/themes/lib/delete", "theme" to "heart", "lib: Tick the box to delete theme:heart."),
            )) {
                client.form(path, fields)
                assertTrue(notice.take()!!.text.startsWith(said), said)
            }
            for (address in listOf("/themes", "/themes/rename", "/themes/delete", "/themes/other", "/themes/other/rename", "/themes/other/delete")) {
                assertEquals(HttpStatusCode.NotFound, client.form(address, "theme" to "heart", "name" to "core", "confirm" to "yes").status, address)
            }
        }
        val apart = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "parts": ["releases"]"""))
        pages(apart, reached(apart)) { client ->
            for (address in listOf("/themes/lib", "/themes/lib/rename", "/themes/lib/delete")) assertEquals(HttpStatusCode.NotFound, client.form(address, "theme" to "heart", "name" to "core", "confirm" to "yes").status, address)
        }
        assertEquals(listOf(2, 5, 0), writes())

        // lib has a prefix and a separator of its own, and a label that is a theme of app.
        val own = productOf(example, tracker("app", """, "access": "write""""), tracker("lib", """, "access": "write", "context": {"dependencies": {"themes": {"prefix": "subject/", "separator": "/"}}}"""))
        hold("lib", listOf(WorkItem(12, "Twelve of lib", WorkItemState.OPEN, "", labels = listOf("theme:heart", "subject/heart", "subject/heart/api"))))
        pages(own, reached(own)) { client ->
            client.form("/themes/lib/rename", "theme" to "heart", "name" to "subject/core")
            assertEquals("lib: Renamed: 2 labels of subject/heart.", notice.take()?.text)
            client.form("/themes/lib", "name" to "docs/api")
            assertEquals(listOf("theme:heart", "subject/core", "subject/core/api", "subject/docs/api"), fakes.getValue("lib").labels("group/lib"))
            assertEquals(listOf(2, 8, 0), writes())
        }
    }

    /** The draft of that number, as the store has it for the tracker of that name. */
    private fun draft(name: String, id: Long): ReleaseNote? = store.releaseNote("https://$name.example.org/api/v4", "group/$name", id)

    /** Keeps a draft of the 12 and the 13 of the tracker of that name, saved at [at], and gives its number. */
    private fun keepDraft(name: String, title: String, at: Long = 0): Long =
        store.createReleaseNote("https://$name.example.org/api/v4", "group/$name", ReleaseNote(listOf(12, 13), title, listOf(NoteSection(12, "#12 Twelve", "As #13 says", 0), NoteSection(13, "#13 Thirteen", "", 1))), at)

    /** Where the forms of a page of the release notes are sent, in its order. */
    private fun noteForms(html: String): List<String> = Regex("<form action=\"(/release-notes[^\"]*)\" method=\"post\"").findAll(html).map { it.groupValues[1] }.toList()

    /** Sends a form of the release notes: the status of the answer, and where it leads. */
    private suspend fun HttpClient.sent(address: String, vararg fields: Pair<String, String>): Pair<HttpStatusCode, String?> = form(address, *fields).let { it.status to it.headers[HttpHeaders.Location] }

    private fun to(address: String): Pair<HttpStatusCode, String?> = HttpStatusCode.SeeOther to address

    /** product R62: "Release notes" has the drafts of every tracker in one list, the last saved first, and a panel for a new one of each, even where HERMES only reads; the page of a draft names its tracker, which its text does not. */
    @Test
    fun listsTheDraftsOfEveryTracker() = pages { client ->
        val empty = client.get("/release-notes").bodyAsText()
        assertTrue("<p class=\"empty\" id=\"drafts\">No draft yet.</p>" in empty, empty)
        // The last saved is neither the last created nor that of the first tracker.
        for ((index, draft) in listOf("site" to 3_000L, "app" to 1_000L, "lib" to 4_000L, "lib" to 2_000L).withIndex()) keepDraft(draft.first, "Draft ${index + 1}", draft.second)
        val html = client.get("/release-notes").bodyAsText()
        assertEquals(
            listOf(
                listOf("Title", "Tracker", "Parents", "Sections"),
                listOf("Draft 3", "lib", "lib#12, lib#13", "2"), listOf("Draft 1", "site", "site#12, site#13", "2"), listOf("Draft 4", "lib", "lib#12, lib#13", "2"), listOf("Draft 2", "app", "app#12, app#13", "2"),
            ),
            rows(html).map { it.take(4) },
        )
        for (link in listOf("<a href=\"/release-notes/lib/3\">Draft 3</a>", "<a href=\"/release-notes/lib/3/export.pdf\">PDF</a>", "<a href=\"/release-notes/site/1\">Draft 1</a>")) assertTrue(link in html, link)
        assertTrue("Release notes app group/app on app.example.org lib group/lib on lib.example.org site group/site on site.example.org" in visible(html), visible(html))
        assertEquals(names.map { "New release note · $it" } to names.map { "/release-notes/$it/new" }, panels(html) to noteForms(html))
        assertFalse("button-primary" in html, html)

        val lib = client.get("/release-notes?tracker=lib").bodyAsText()
        assertEquals(listOf("Title", "Draft 3", "Draft 4"), rows(lib).map { it.first() })
        assertTrue("<a href=\"/release-notes/lib/3?tracker=lib\">Draft 3</a>" in lib, lib)
        assertEquals(listOf("New release note · lib") to listOf("/release-notes/lib/new?tracker=lib"), panels(lib) to noteForms(lib))
        assertFalse("app.example.org" in lib, lib)

        val draft = client.get("/release-notes/lib/3").bodyAsText()
        for (said in listOf("Draft 3 lib group/lib on lib.example.org Export as PDF", "Parents: lib#12, lib#13 · 2 sections")) assertTrue(said in visible(draft), visible(draft))
        assertEquals(listOf("lib#12", "lib#13"), Regex("<legend><span class=\"mono\">([^<]*)</span>").findAll(draft).map { it.groupValues[1] }.toList())
        for (text in listOf("name=\"heading-12\" value=\"#12 Twelve\"", ">As #13 says</textarea>")) assertTrue(text in draft, draft)
    }

    /** product R63: a draft is created, saved, resynced, printed and deleted at the address of its tracker, which alone is asked; each answer returns to the trackers that the page showed, and an address that names no draft or no tracker of the page leads nowhere. */
    @Test
    fun keepsTheDraftsOfItsTracker() {
        fun said() = notice.take()?.let { it.text to it.failed }
        val unread = "3 reads of the tracker failed, the first: the children of #99: work item #99 was not found (HTTP 404)."
        pages { client ->
            assertEquals(to("/release-notes/lib/1?tracker=lib"), client.sent("/release-notes/lib/new?tracker=lib&tracker=other", "parents" to "12 13", "title" to ""))
            assertEquals("lib: Created with 2 sections." to false, said())
            assertEquals("Release Note (#12, #13)" to listOf("#12 Twelve of lib", "#13 Thirteen of lib"), draft("lib", 1)?.let { note -> note.title to note.sections.map { it.heading } })
            val page = client.get("/release-notes/lib/1?tracker=lib").bodyAsText()
            assertEquals(listOf("", "/refresh", "/delete").map { "/release-notes/lib/1$it?tracker=lib" }, noteForms(page))
            for (link in listOf("/release-notes/lib/1/export.pdf", "/release-notes?tracker=lib")) assertTrue("<a href=\"$link\" class=\"button button-secondary\">" in page, link)

            assertEquals(to("/release-notes/lib/1?tracker=lib"), client.sent("/release-notes/lib/1?tracker=lib", "title" to "Spring", "parents" to "13 99"))
            assertEquals("lib: Saved. Already a parent: #13. Could not be read, not added: #99. $unread" to true, said())
            assertEquals(listOf("the children of #99", "work item #99", "the work items related to #99").map { "release notes: lib: $it: work item #99 was not found (HTTP 404)" }, err)
            assertEquals(to("/release-notes/lib/1?tracker=lib"), client.sent("/release-notes/lib/1/refresh?tracker=lib"))
            assertEquals("lib: Resynced: 0 added, 0 dropped." to false, said())
            assertEquals("attachment; filename=\"release-note-1.pdf\"", client.get("/release-notes/lib/1/export.pdf").headers[HttpHeaders.ContentDisposition])
            assertEquals(to("/release-notes/lib/1?tracker=lib"), client.sent("/release-notes/lib/1/delete?tracker=lib"))
            assertEquals("lib: Tick the box to delete the draft." to true, said())
            assertEquals(to("/release-notes?tracker=lib"), client.sent("/release-notes/lib/1/delete?tracker=lib", "confirm" to "yes"))
            assertEquals("lib: Deleted: Spring." to false, said())

            // site is only read: its drafts are kept here, and nothing is written there.
            assertEquals(to("/release-notes?tracker=site"), client.sent("/release-notes/site/new?tracker=site", "parents" to "none"))
            assertEquals("site: A release note needs the number of one parent work item or more." to true, said())
            assertEquals(to("/release-notes?tracker=site"), client.sent("/release-notes/site/new?tracker=site", "parents" to "99"))
            assertEquals("site: Work item #99 could not be read: no draft was created. $unread" to true, said())
            assertEquals(to("/release-notes/site/2"), client.sent("/release-notes/site/new", "parents" to "13", "title" to "Autumn"))

            for (address in listOf("", "/new", "/other/new", "/1", "/lib/1", "/lib/1/refresh", "/lib/1/delete", "/site/none")) {
                assertEquals(HttpStatusCode.NotFound, client.sent("/release-notes$address", "parents" to "12", "title" to "Lost", "confirm" to "yes").first, address)
            }
            for (address in listOf("/1", "/lib/1", "/lib/1/export.pdf", "/lib", "/lib/new")) assertEquals(HttpStatusCode.NotFound, client.get("/release-notes$address").status, address)
        }
        val apart = productOf(example, tracker("app"), tracker("site", """, "parts": ["backlog"]"""))
        pages(apart, reached(apart)) { client ->
            for (address in listOf("/site/new", "/site/2", "/2", "/2/delete")) assertEquals(HttpStatusCode.NotFound, client.sent("/release-notes$address", "parents" to "12", "title" to "Lost", "confirm" to "yes").first, address)
        }
        assertEquals(listOf("Autumn"), names.flatMap { store.releaseNotes("https://$it.example.org/api/v4", "group/$it") }.map { it.title })
        assertEquals(listOf(0, 0, 0), writes())
    }

    /** app alone, as a profile that lists it names it, and [name] the name that the profile gives it. */
    private fun appAs(name: String): String = tracker("app").replace("\"name\": \"app\"", "\"name\": \"$name\"")

    /** release-notes R18: a draft written with one tracker is found again, as it was written, when the profile lists several, renames its tracker, then goes back to one, at every address that it had; one whose tracker leaves the releases or the profile stays in the store, and is back with it. */
    @Test
    fun findsADraftWhenTheTrackersChange() {
        val alone = productOf(example, tracker("app"))
        val addresses = listOf("/release-notes/1", "/release-notes/app/1", "/release-notes/main/1")
        pages(alone, reached(alone)) { client ->
            assertEquals(to("/release-notes/1"), client.sent("/release-notes", "parents" to "12"))
            assertEquals(to("/release-notes/1"), client.sent("/release-notes/1", "title" to "Spring", "intro" to "Written by hand"))
        }
        val written = draft("app", 1)
        val renamed = productOf(example, tracker("lib"), appAs("main"))
        for ((product, now) in listOf(this.product to "/release-notes/app/1", renamed to "/release-notes/main/1", alone to "/release-notes/1")) pages(product, reached(product)) { client ->
            for (address in addresses) {
                val answer = client.get("$address?tracker=other")
                assertEquals(if (address == now) HttpStatusCode.OK to null else to(now), answer.status to answer.headers[HttpHeaders.Location], "$now $address")
                assertEquals(address == now, "Written by hand" in answer.bodyAsText(), "$now $address")
                assertEquals(HttpStatusCode.OK, client.get("$address/export.pdf").status, "$now $address")
            }
            assertTrue("<a href=\"$now\">Spring</a>" in client.get("/release-notes").bodyAsText(), now)
        }
        for (product in listOf(productOf(example, tracker("app", """, "parts": ["backlog"]"""), tracker("lib")), productOf(example, tracker("lib"), tracker("site")))) pages(product, reached(product)) { client ->
            for (address in addresses) {
                assertEquals(listOf(404, 404, 404), listOf(client.get(address), client.get("$address/export.pdf"), client.form(address, "title" to "Lost")).map { it.status.value }, address)
            }
            assertFalse("Spring" in client.get("/release-notes").bodyAsText())
        }
        assertEquals(written, draft("app", 1))
        pages { client -> assertTrue("Written by hand" in client.get("/release-notes/app/1").bodyAsText()) }
    }

    /** release-notes R19: the forms of a page opened before the trackers changed, from one to several or back, do what they ask on its draft, even when a tracker has the number of the draft for a name. */
    @Test
    fun savesAPageOpenedBeforeTheTrackersChanged() {
        val alone = productOf(example, tracker("app"))
        val several = productOf(example, tracker("lib"), tracker("app"), tracker("site").replace("\"name\": \"site\"", "\"name\": \"1\""))
        for ((before, after) in listOf(alone to several, several to alone)) {
            val id = keepDraft("app", "Opened")
            var forms = emptyList<String>()
            pages(before, reached(before)) { client -> forms = noteForms(client.get("/release-notes${if (before === alone) "" else "/app"}/$id").bodyAsText()) }
            pages(after, reached(after)) { client ->
                val now = "/release-notes${if (after === alone) "" else "/app"}/$id"
                val (save, resync, delete) = forms
                assertEquals(HttpStatusCode.OK to null, client.sent(save, "title" to "Typed", "heading-12" to "#12 Twelve", "body-12" to "Typed before", "included-12" to "on", "background" to "1"))
                assertEquals("Typed" to "Typed before", draft("app", id)?.let { it.title to it.sections.first().body })
                assertEquals(to(now), client.sent(save, "title" to "Saved"))
                assertEquals("Saved", draft("app", id)?.title)
                assertEquals(to(now), client.sent(resync))
                assertEquals(to("/release-notes"), client.sent(delete, "confirm" to "yes"))
                assertEquals(emptyList(), names.flatMap { store.releaseNotes("https://$it.example.org/api/v4", "group/$it") })
            }
        }
    }

    /** release-notes R20: a draft is made of the work items and the images of its tracker, whatever numbers the others have, and no token leaves for another; the name of the tracker may come before a number typed, and that of another is no number. */
    @Test
    fun readsForADraftInItsTracker() {
        for (name in names) fakes.getValue(name).setFamily("group/$name", WorkItemFamily(FamilyItem(12, "Twelve of $name", "About $name"), listOf(FamilyItem(21, "Task of $name"))))
        val png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGOQ96sEAAF2AOe2j1NWAAAAAElFTkSuQmCC")
        val images = mapOf("lib" to "/uploads/0123456789abcdef0123456789abcdef/own.png", "app" to "/uploads/fedcba9876543210fedcba9876543210/other.png")
        for ((name, path) in images) fakes.getValue(name).addUpload("group/$name", path, png)
        pages { client ->
            client.form("/release-notes/lib/new", "parents" to "lib#12, app#13")
            assertEquals(listOf(12L) to listOf("#12 Twelve of lib", "#21 Task of lib"), draft("lib", 1)?.let { note -> note.parents to note.sections.map { it.heading } })
            client.form("/release-notes/lib/1", "title" to "Spring", "parents" to "app#14, lib#13")
            assertEquals(listOf(12L, 13L), draft("lib", 1)?.parents)
            fakes.getValue("lib").setFamily("group/lib", WorkItemFamily(FamilyItem(12, "Twelve of lib"), listOf(FamilyItem(21, "Task of lib"), FamilyItem(22, "New task of lib"))))
            client.form("/release-notes/lib/1/refresh")
            assertEquals(setOf("#12 Twelve of lib", "#13 Thirteen of lib", "#21 Task of lib", "#22 New task of lib"), draft("lib", 1)?.sections?.map { it.heading }?.toSet())
            notice.take()
            assertEquals(to("/release-notes"), client.sent("/release-notes/lib/new", "parents" to "app#12"))
            assertEquals("lib: A release note needs the number of one parent work item or more.", notice.take()?.text)

            client.form("/release-notes/lib/1", "title" to "Spring", "intro" to "![own](${images["lib"]}) ![other](https://app.example.org/group/app${images["app"]})")
            assertEquals(HttpStatusCode.OK, client.get("/release-notes/lib/1/export.pdf").status)
            assertEquals(
                listOf(
                    "release notes: image https://lib.example.org/api/v4/projects/group%2Flib${images["app"]}: the tracker answered HTTP 404",
                    "release notes: image https://app.example.org/group/app${images["app"]}: the tracker answered HTTP 401", "release notes: images of draft 1: 2 found, 1 embedded, 0 without source, 1 not read, 0 not images",
                ),
                err,
            )
        }
        // A name may be the start of a number.
        val numbered = productOf(example, tracker("app"), tracker("lib").replace("\"name\": \"lib\"", "\"name\": \"1\""))
        pages(numbered, reached(numbered)) { client ->
            assertEquals(to("/release-notes/1/2"), client.sent("/release-notes/1/new", "parents" to "12 1#13"))
            assertEquals(listOf(12L, 13L), draft("lib", 2)?.parents)
        }
        assertEquals(listOf(0, 0, 0), writes())
    }

    /** product R8: a synchronisation plans the run of every tracker before it writes to the first, each on its own work items and in its own words; the links are those of the first, whose requests the others know, and one that is only read receives nothing. */
    @Test
    fun synchronisesEveryTracker() {
        holdTheSameBlockers()
        val product = steered()
        val asked = ConcurrentLinkedQueue<String>()
        onTracker = { name, writes -> asked += if (writes) name else "read" }
        var requested = 0
        requests.onRead = { requested++ }
        pages(product, watched(product)) { client ->
            assertEquals("/sync", client.synchronise())
            assertEquals(
                "app: Synchronised: 1 request read, 0 failed, 0 sub-requests discovered. Work items: 1 changed, 0 failed; related marks added: 0. Refreshed: 7 work items read, 7 open, 0 closed, 0 no longer listed. " +
                    "app: Dependency run: 8 writes sent, 0 failed (1 request blockers, 0 ancestor labels and must-have milestone, 3 native links, 2 propagation, 0 blocked-by sections, 2 derived states). " +
                    "lib: Dependency run: 7 writes sent, 0 failed (0 request blockers, 0 ancestor labels and must-have milestone, 3 native links, 2 propagation, 0 blocked-by sections, 2 derived states).",
                noticeOf(client.get("/sync").bodyAsText()),
            )
            assertEquals(listOf(9, 7, 0), writes())
            // The three are read for the cache, then app and lib for their plans, before a write; the two are read again.
            val received = asked.filter { it != "read" }
            assertEquals(Triple(5, 7, listOf("app", "lib")), Triple(asked.indexOfFirst { it != "read" }, asked.size - received.size, received.distinct()))
            assertEquals(received.sorted(), received)
            assertEquals(1, requested)

            // The request of app#12 blocks no other 12; lib knows of it what the sync of the links read.
            fun description(name: String, number: Long) = fakes.getValue(name).workItem("group/$name", number).description
            assertEquals(listOf(true, false, false), names.map { "#101" in description(it, 12) })
            assertTrue("## Waits for\n\n<!-- BLOCKERS:START -->" in description("lib", 13) && "| #12 | Tracker |" in description("lib", 13), description("lib", 13))
            assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in description("lib", 14), description("lib", 14))
            assertEquals(listOf(listOf("priority::4", "state::blocked"), listOf("priority::4", "waiting"), emptyList()), names.map { labels(it, 13).sorted() })
            assertEquals(listOf("app", "app", "app", "lib", "lib"), err.map { it.removePrefix("sync: ").substringBefore(": note: ") }.sorted())
        }
    }

    /**
     * product R49: the links are those of the first tracker that takes part in them. The synchronisation reads their requests for it and records them in its history; what it writes in the
     * requests is that of their own tracker, whatever HERMES writes on the work items; a tracker that the page "Links" covered before keeps, for its own run, the links recorded then.
     */
    @Test
    fun synchronisesTheLinksOfTheirTracker() {
        holdTheSameBlockers()
        setting("lib", "links", """[{"request": 101, "workItems": [13]}]""")
        fun without(access: String) = tracker("app", """, "access": "$access", "parts": ["backlog", "queues", "releases", "report"]""")
        val tickets = """{"name": "tickets", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
        val product = productOf(example, without("write"), tracker("lib", """, "access": "write""""), tracker("site"), tickets)
        val trackers = reached(product)
        pages(product, trackers) { client ->
            client.synchronise()
            val said = noticeOf(client.get("/sync").bodyAsText()).orEmpty()
            assertTrue("lib: Synchronised: 1 request read" in said && "app: Synchronised" !in said, said)
            assertEquals(listOf(false, true, false), names.map { "OK First synchronisation: status New." in history(it) })
            // Each has the request that its own links name, and not that of the same number elsewhere.
            fun named(name: String) = listOf(12L, 13L).filter { "| [#101]" in fakes.getValue(name).workItem("group/$name", it).description && "**blocking** |" in fakes.getValue(name).workItem("group/$name", it).description }
            assertEquals(listOf(listOf(12L), listOf(13L), emptyList()), names.map(::named))
        }

        // Neither app nor lib is written to: the requests are.
        val read = reached(productOf(example, without("read"), tracker("lib"), tracker("site"), tickets))
        val desk = requestsOf(read[1].profile, read[1].tracker, DryRun(store, read[1].profile.deliveryTracker.copy(project = "")))
        assertEquals(listOf("tickets"), read.writtenTo(desk).map { it.name })
        assertEquals(listOf("tickets"), runBlocking { read.held(desk) }.map { it.name })
        assertEquals(emptyList(), read.writtenTo(null))
    }

    /** product R52: while HERMES reads by itself, "To do" says so in the block of each tracker that it is reading and no other, and "Work items", which has nothing yet, while it is reading one of those that it covers. */
    @Test
    fun saysWhichTrackerIsBeingRead() = LocalStore.open(createTempDirectory("unread").resolve("local.db")).use { unread ->
        val trackers = reached(productOf(example, tracker("app"), tracker("lib"), tracker("site", """, "parts": ["links"]""")))
        for ((name, first) in listOf("lib" to true, "site" to false)) testApplication {
            application {
                install(RoleGate) {
                    roles = RoleStore(unread, rounds = 1)
                    reading = { it == null || it.name == name }
                }
                toDoPage(trackers, unread, Notice(), listOf("site"))
                backlogPage(trackers, unread, Notice(), listOf("site"))
            }
            val reads = "HERMES is reading the project for the first time"
            val said = Regex("<p>(app|lib): ([^<]*)</p>").findAll(client.get("/to-do").bodyAsText()).associate { it.groupValues[1] to (reads in it.groupValues[2]) }
            assertEquals(mapOf("app" to false, "lib" to first), said, name)
            assertEquals(first, reads in client.get("/work-items").bodyAsText(), name)
        }
    }

    /** product R8: a tracker that is not read, that refuses its writes, whose run cannot be planned or that is not read again is said by its name, on the standard error too, and stops no other. */
    @Test
    fun goesOnWithoutTheTrackerThatFails() {
        val product = steered()
        val down = TrackerException(TrackerError.HttpStatus(500))
        val unread = "could not be read: the tracker answered HTTP 500. Its data is from TIME."
        fun String.steady() = replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")
        pages(product, watched(product)) { client ->
            /** What a synchronisation says, the errors of its runs apart from their notes, and the runs of the history that have a failure. */
            suspend fun said(answer: suspend (name: String, writes: Boolean) -> Unit): Triple<String?, List<String>, List<String>> {
                holdTheSameBlockers()
                err.clear()
                val known = names.associateWith { history(it).size }
                onTracker = answer
                assertEquals("/sync", client.synchronise())
                val failed = names.filter { name -> history(name).drop(known.getValue(name)).any { it.startsWith("ERROR") } }
                return Triple(noticeOf(client.get("/sync").bodyAsText())?.steady(), err.filter { "note: " !in it }.map { it.steady() }, failed)
            }

            // The link of 13 stays from the first time.
            fun sentToLib(said: String?) = Regex("lib: Dependency run: (\\d+) writes sent, 0 failed").find(said.orEmpty())?.groupValues?.get(1)
            val (first, saidFirst, failedFirst) = said { name, _ -> if (name == "app") throw down }
            assertTrue(first!!.startsWith("failed: app: Synchronised: 1 request read, 0 failed") && "Refreshed: 5 work items read, 5 open, 0 closed, 0 no longer listed. app $unread lib: " in first && sentToLib(first) == "7" && "app: Dependency run" !in first, first)
            assertTrue("sync: app $unread" in saidFirst && saidFirst.none { "lib" in it }, "$saidFirst")
            assertEquals(listOf("app"), failedFirst)

            val denied = TrackerException(TrackerError.AccessDenied("group/app"))
            val (refused, saidRefused, failedRefused) = said { name, writes -> if (name == "app" && writes) throw denied }
            assertTrue(refused!!.startsWith("failed: app: ") && "app: Dependency run: 1 writes sent, 7 failed" in refused && sentToLib(refused) == "6", refused)
            assertTrue(saidRefused.any { it.startsWith("sync: app#13: ") && it.endsWith(": access to group/app is denied (HTTP 403)") }, "$saidRefused")
            assertEquals(listOf("app"), failedRefused)

            // The second time that lib is read is for its plan, the third for what was written to it.
            suspend fun failing(time: Int) = AtomicInteger().let { reads -> said { name, writes -> if (name == "lib" && !writes && reads.incrementAndGet() == time) throw down } }
            val (unplanned, saidUnplanned, failedUnplanned) = failing(2)
            assertTrue(unplanned!!.startsWith("failed: app: ") && unplanned.endsWith(" lib: Dependency run impossible: the tracker answered HTTP 500") && "app: Dependency run: " in unplanned, unplanned)
            assertEquals(listOf("sync: lib: Dependency run impossible: the tracker answered HTTP 500") to listOf("lib"), saidUnplanned to failedUnplanned)
            assertEquals(emptyList(), labels("lib", 13))

            val (again, saidAgain, failedAgain) = failing(3)
            assertTrue(again!!.startsWith("failed: app: ") && sentToLib(again) == "6" && again.endsWith("). lib $unread"), again)
            assertEquals(listOf("sync: lib $unread") to listOf("lib"), saidAgain to failedAgain)
            // What was written to app is read again all the same.
            assertEquals(listOf(true, false), listOf("state::blocked" in labels("app", 13), "waiting" in labels("lib", 13)))
            // Only a synchronisation that read them all says how long one lasts: the second and the third.
            assertEquals(2, durations().size)
        }
    }

    /** product R8: the page that follows a synchronisation names the tracker of a step that is about one; how long it lasted is kept for the product, as held back when nothing was sent. */
    @Test
    fun followsTheStepsOfEveryTracker() {
        holdTheSameBlockers()
        val product = steered()
        pages(product, watched(product)) { client ->
            val steps = ConcurrentLinkedQueue<String>()
            var shown = ""

            suspend fun look() {
                shown = visible(client.get(PROGRESS_PAGE).bodyAsText()).substringAfter("Back to Synchronise ")
                steps += shown.substringBefore(". Started")
            }

            /** A synchronisation of that many seconds, which its first tracker takes to answer; what its page says then of the time. */
            suspend fun lasting(seconds: Int): String {
                holdTheSameBlockers()
                val first = AtomicBoolean(true)
                var said = ""
                onTracker = { _, _ ->
                    val mine = first.getAndSet(false)
                    if (mine) ticks += seconds.seconds
                    look()
                    if (mine) said = shown.substringAfter("ago. ").substringBefore(" The synchronisation goes on")
                }
                client.synchronise()
                notice.take()
                return said
            }

            requests.onRead = ::look
            val unknown = "No earlier run to learn from: the time left is shown from the next one."
            assertEquals(unknown, lasting(90))
            assertEquals(
                listOf("Reading the requests", "Reading the projects", "Planning the dependency run · app", "Planning the dependency run · lib", "Sending the writes · app", "Sending the writes · lib", "Reading the projects again"),
                steps.distinct(),
            )
            assertTrue("group/app on app.example.org lib group/lib on lib.example.org site group/site on site.example.org" in visible(client.get("/sync").bodyAsText()))

            // One that is written to is enough: the synchronisation lasts as those that send.
            dryRuns[0].turn(true)
            steps.clear()
            assertEquals("About 45 s left: the earlier runs lasted 1 min 30 s on average.", lasting(45))
            assertEquals(listOf("Sending the writes · lib", "Reading the project again · lib"), steps.distinct().takeLast(2))
            dryRuns[1].turn(true)
            assertEquals(unknown, lasting(20))
            assertEquals("About 10 s left: the earlier runs lasted 20 s on average.", lasting(10))
            assertEquals(listOf("sent" to 90.0, "sent" to 45.0, "planned" to 20.0, "planned" to 10.0), durations())
            // The project of the first tracker has none of its own.
            assertEquals(null, store.setting("https://app.example.org/api/v4", "group/app", RUN_DURATIONS))
        }
    }

    /** product R4: in one synchronisation, a tracker whose dry run is on holds its writes, and the others receive theirs, which the page of what was held back says over its blocks; one that is only read has none, whatever its mode. */
    @Test
    fun holdsTheSynchronisationOfEachTracker() {
        val product = steered()
        pages(product, reached(product)) { client ->
            /** The notice of the page of what was held back, its blocks, and what a reader sees of it from the first one. */
            suspend fun held(): Triple<String?, List<String>, String> {
                holdTheSameBlockers()
                assertEquals(HELD_PAGE, client.synchronise())
                val html = client.get(HELD_PAGE).bodyAsText()
                assertFalse("Write these" in html || "name=\"confirmed\"" in html || "<p class=\"muted\"></p>" in html, html)
                return Triple(noticeOf(html), blocks(html), visible(html.substringAfter("<h2>")))
            }

            dryRuns[1].turn(true)
            dryRuns[2].turn(true)
            val (sent, one, ofLib) = held()
            assertTrue(sent!!.startsWith("app: Synchronised: 1 request read") && "Refreshed: 7 work items read" in sent && "app: Dependency run: 8 writes sent, 0 failed" in sent && "lib" !in sent, sent)
            assertEquals(listOf("lib"), one)
            assertTrue(ofLib.startsWith("lib group/lib on lib.example.org Dry run: nothing was sent. ") && "lib#13 Thirteen of lib" in ofLib && "app#" !in ofLib && "site" !in ofLib, ofLib)
            assertEquals(listOf(9, 0, 0), writes())
            assertEquals("INFO Dry run: 7 writes held back, nothing was sent.", history("lib").last())
            assertTrue(history("app").none { "held back" in it } && history("app").any { it.startsWith("OK propagation: ") }, "${history("app")}")

            // The writes of the links are held with those of app, their tracker.
            dryRuns[0].turn(true)
            dryRuns[1].turn(false)
            val (sentToLib, other, ofApp) = held()
            assertTrue(sentToLib!!.startsWith("Refreshed: 7 work items read") && "lib: Dependency run: 7 writes sent, 0 failed" in sentToLib && "app" !in sentToLib, sentToLib)
            assertEquals(listOf("app"), other)
            assertTrue("Dry run: nothing was sent. " in ofApp && "Synchronised: 1 request read" in ofApp && "Final priority" in ofApp && "app#13 Thirteen of app" in ofApp, ofApp)
            assertEquals(listOf(9, 7, 0), writes())

            dryRuns[1].turn(true)
            val (none, both) = held()
            assertEquals("Refreshed: 7 work items read, 7 open, 0 closed, 0 no longer listed." to listOf("app", "lib"), none to both)
            assertEquals(listOf(9, 7, 0), writes())
        }
    }

    /** product R4: the writes of a synchronisation are counted over the trackers that would receive them; above 50, none is sent before one button confirms them all, and a tracker whose dry run is on is neither counted nor confirmed. */
    @Test
    fun confirmsTheWritesOfEveryTracker() {
        val product = steered()
        val asks = "Nothing was sent yet: more than 50 writes are planned over the trackers. Read the lists, then confirm; the trackers notify the people concerned."
        pages(product, reached(product)) { client ->
            /** The blocks of the page of what was held back, each with the sentence that says why, and the button that ends it. */
            suspend fun held(): Pair<List<Pair<String, String>>, String?> {
                val html = client.get(HELD_PAGE).bodyAsText()
                val whys = Regex("<h2>([^<]*)</h2>.*?</p>.*?<p>([^<]*)</p>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()
                return whys to Regex("<form action=\"/sync\" method=\"post\"><input type=\"hidden\" name=\"confirmed\" value=\"(\\d+)\">.*?<button type=\"submit\">([^<]*)</button>", RegexOption.DOT_MATCHES_ALL).find(html)?.let { "${it.groupValues[1]}: ${it.groupValues[2]}" }
            }

            holdTheUnblocked(app = 30, lib = 30)
            val both = listOf("app" to asks, "lib" to asks) to "60: Write these 60 changes to app, lib"
            assertEquals(HELD_PAGE to both, client.synchronise() to held())
            assertEquals(HELD_PAGE to both, client.synchronise("confirmed" to "59") to held())
            assertEquals(listOf(0, 0, 0) to "INFO 30 writes to confirm, nothing was sent.", writes() to history("lib").last())
            assertEquals("/sync" to listOf(30, 30, 0), client.synchronise("confirmed" to "60") to writes())

            // What lib holds in its dry run is not counted: app is under the 50.
            dryRuns[1].turn(true)
            val dry = "lib" to "Dry run: nothing was sent."
            holdTheUnblocked(app = 30, lib = 30)
            assertEquals(HELD_PAGE to (listOf(dry) to null), client.synchronise() to held())
            assertEquals(listOf(60, 30, 0), writes())
            holdTheUnblocked(app = 60, lib = 30)
            assertEquals(HELD_PAGE to (listOf("app" to asks, dry) to "60: Write these 60 changes to app"), client.synchronise() to held())
            assertEquals(HELD_PAGE to (listOf(dry) to null), client.synchronise("confirmed" to "60") to held())
            assertEquals(listOf(120, 30, 0), writes())

            // A tracker that would receive nothing has nothing to confirm.
            dryRuns[1].turn(false)
            holdTheUnblocked(app = 51, lib = 0)
            assertEquals(HELD_PAGE, client.synchronise())
            assertTrue(noticeOf(client.get(HELD_PAGE).bodyAsText())!!.endsWith(" lib: Dependency run: nothing to write."))
            assertEquals(listOf("app" to asks) to "51: Write these 51 changes to app", held())
        }
    }

    /** product R4, R7: the page "Synchronise" has the card of each tracker that HERMES writes to, whose switch turns its dry run alone, and names the one that it only reads; the header and the start name those that the mode holds. */
    @Test
    fun turnsTheDryRunOfOneTracker() {
        fun cards(html: String) = Regex("<section class=\"card state\" id=\"([^\"]*)\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { "${it.groupValues[1]}: ${visible(it.groupValues[2])}" }.toList()
        fun switches(html: String) = Regex("<form action=\"(/sync/dry-run[^\"]*)\".*?name=\"state\" value=\"([^\"]*)\".*?aria-label=\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues.drop(1).joinToString(" ") }.toList()
        val reads = "HERMES only reads this tracker: a synchronisation reads, and writes nothing."
        pages { client ->
            val page = client.get("/sync").bodyAsText()
            assertEquals(listOf("app", "lib").map { "dry-run-$it: Dry run · $it off The dry run is off: HERMES writes to the tracker. Turn the dry run on" }, cards(page))
            assertEquals(listOf("app", "lib").map { "/sync/dry-run/$it on Turn the dry run on · $it" }, switches(page))
            assertEquals(listOf("site: $reads"), Regex("<p>([^<]*$reads)</p>").findAll(page).map { it.groupValues[1] }.toList())

            assertEquals("/sync", client.form("/sync/dry-run/lib", "state" to "on").headers[HttpHeaders.Location])
            val turned = client.get("/sync").bodyAsText()
            assertEquals("lib: The dry run is now on.", noticeOf(turned))
            assertTrue(cards(turned)[1].startsWith("dry-run-lib: Dry run · lib on ") && "are written to group/lib on lib.example.org" in cards(turned)[1] && " off " in cards(turned)[0], "${cards(turned)}")
            assertEquals(listOf("/sync/dry-run/app on Turn the dry run on · app", "/sync/dry-run/lib off Turn the dry run off · lib"), switches(turned))
            for (nowhere in listOf("/sync/dry-run", "/sync/dry-run/other")) assertEquals(HttpStatusCode.NotFound, client.form(nowhere, "state" to "on").status, nowhere)
            assertEquals(HttpStatusCode.BadRequest, client.form("/sync/dry-run/app", "state" to "maybe").status)
            assertEquals(listOf(false, true, false), dryRuns.map { it.on })

            // The mode of site holds nothing: nothing is written there.
            dryRuns[2].turn(true)
            suspend fun atStart() = trackers.saidAtStart(null)
            suspend fun chip(): List<String>? {
                val viewer = Viewer("Admin", Permission.entries.toSet(), open = false, dryRun = trackers.saidInHeader(null))
                return Regex("<a href=\"/sync\" class=\"chip chip-watch\" title=\"([^\"]*)\"[^>]*>([^<]*)</a>").find(createHTML().div { pagesNav("/links", viewer) })?.destructured?.toList()
            }
            // "Dry run" alone says that nothing is written at all: while app is written to, the chip names lib.
            assertEquals("Dry run: nothing is written to lib.", atStart())
            assertEquals(listOf("Dry run: nothing is written to lib.", "Dry run · lib"), chip())
            dryRuns[0].turn(true)
            assertEquals("Dry run: nothing is written to app, lib.", atStart())
            assertEquals(listOf("Dry run: nothing is written to app, lib.", "Dry run"), chip())
            dryRuns.forEach { it.turn(false) }
            assertEquals(null to null, atStart() to chip())
        }

        val forced = trackers.map { Reached(it.profile, it.tracker, DryRun(store, it.profile.deliveryTracker, forced = true), name = it.name) }
        pages(product, forced) { client ->
            val page = client.get("/sync").bodyAsText()
            assertEquals(listOf("dry-run-app: Dry run on HERMES was started with --dry-run: the dry run stays on until HERMES is started without it."), cards(page))
            assertTrue("/sync/dry-run" !in page && "site: $reads" in page, page)
            client.form("/sync/dry-run/lib", "state" to "off")
            assertTrue(notice.take()!!.text.startsWith("lib: HERMES was started with --dry-run"))
        }

        val settings = JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress")
        val bare = productOf(JsonObject(example - "dependencies" - "priorities"), tracker("app", """, "access": "write", "context": {"dependencies": $settings}"""), tracker("lib", """, "access": "write""""), tracker("site"))
        pages(bare, reached(bare)) { client ->
            assertEquals(listOf("lib: The profile has no dependency settings: the dependency run is left out."), Regex("<span class=\"sub\">([^<]*dependency settings[^<]*)</span>").findAll(client.get("/sync").bodyAsText()).map { it.groupValues[1] }.toList())
        }
    }

    /** product R43: the preview of a synchronisation has a block for each tracker, with its own writes under its name; it sends nothing, and says which tracker cannot be read. The page "Synchronise" leads to it while one tracker at least would receive something. */
    @Test
    fun previewsEveryTracker() {
        holdTheSameBlockers()
        val product = steered()
        pages(product, watched(product)) { client ->
            val html = client.get("/sync/preview").bodyAsText()
            assertEquals(names, blocks(html))
            val (app, lib, site) = html.split("<h2>").drop(1).map(::visible)
            assertTrue(app.startsWith("app group/app on app.example.org writes planned 9 writes of the links 1 ") && "Synchronised: 1 request read" in app && "app#13 Thirteen of app" in app && "lib#" !in app, app)
            assertTrue(lib.startsWith("lib group/lib on lib.example.org writes planned 7 request blockers 0 ") && "writes of the links" !in lib && "lib#13 Thirteen of lib" in lib && "native links \"blocked by\" link to #12" in lib && "\"waiting\" set" in lib, lib)
            assertTrue(site.startsWith("site group/site on site.example.org writes planned 0 HERMES only reads this tracker: "), site)
            // Under the name of its tracker, no part of a block has a heading of its rank; each card and each table is named.
            assertEquals(listOf("Requests and their work items", "Dependency run", "Notes", "Notes"), Regex("<h3>([^<]*)</h3>").findAll(html).map { it.groupValues[1] }.toList())
            val labels = Regex("aria-label=\"([^\"]*)\"").findAll(html.substringAfter("<main")).map { it.groupValues[1] }.toList()
            assertEquals(labels.distinct(), labels)
            assertEquals(names.map { "Figures · $it" }, labels.filter { it.startsWith("Figures") })

            onTracker = { name, _ -> if (name == "app") throw TrackerException(TrackerError.HttpStatus(500)) }
            val failing = client.get("/sync/preview").bodyAsText().split("<h2>").drop(1).map(::visible)
            assertEquals(listOf(true, false, false), failing.map { "Dependency run impossible: the tracker answered HTTP 500" in it })
            assertTrue("writes planned 7 " in failing[1], failing[1])
            assertEquals(Triple(listOf(0, 0, 0), emptyList<String>(), emptyList<String>()), Triple(writes(), err.toList(), names.flatMap(::history)))

            suspend fun leads() = "href=\"/sync/preview\"" in client.get("/sync").bodyAsText()
            dryRuns[0].turn(true)
            assertTrue(leads())
            dryRuns[1].turn(true)
            assertFalse(leads())
        }
    }

    /** dry-run R4: in a product, the card of each tracker names the words of the example that a synchronisation writes there, those of the links on the card of the first alone, and its switch asks for a box of its own; the one card of the option of the command line names the words of them all. */
    @Test
    fun namesTheWordsOfTheExampleForEachTracker() {
        holdTheSameBlockers()
        val product = steered()
        // As a start reads the profiles (skeleton R25), but the request tracker of the example is another one: this one is the team's.
        val compared = parseProfile("$example").let { it.copy(requestTracker = it.requestTracker!!.copy(apiUrl = "https://other.example.org")) }
        fun first(dryRun: (Reached) -> DryRun) = reached(product).map { Reached(it.profile.copy(example = compared), it.tracker, dryRun(it), name = it.name) }
        fun cards(html: String) = Regex("<section class=\"card state\" id=\"([^\"]*)\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).associate { card ->
            card.groupValues[1] to Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(card.groupValues[2]).map { visible(it.groupValues[1]).replace(" :", ":") }.toList()
        }
        val scale = "dependencies.priorityScale: priority::1, priority::2, priority::3, priority::4"
        val others = listOf("dependencies.blockedLabel: state::blocked", "dependencies.fallbackState: state::ready", "priorities.arbitrateLabel: to-arbitrate", "priorities.stakeholders: Amy Lind, Bo Chen, Cy Moreau")
        pages(product, first { it.dryRun }) { client ->
            dryRuns.forEach { it.turn(true) }
            val html = client.get("/sync").bodyAsText()
            assertEquals(mapOf("dry-run-app" to listOf(scale) + others, "dry-run-lib" to listOf(scale)), cards(html))
            assertEquals(listOf("app", "lib").map { "Write these words to the tracker · $it" }, Regex("<input type=\"checkbox\"[^>]*aria-label=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toList())
            client.form("/sync/dry-run/lib", "state" to "off")
            assertEquals("failed: lib: Tick the box to turn the dry run off: the profile still holds words of the example.", noticeOf(client.get("/sync").bodyAsText()))
            client.form("/sync/dry-run/lib", "state" to "off", "confirm" to "yes")
            assertEquals("lib: The dry run is now off.", noticeOf(client.get("/sync").bodyAsText()))
            assertEquals(listOf(true, false), dryRuns.take(2).map { it.on })
        }
        // The scale is that of app, whose work items bear it, and still that of the example for lib.
        hold("app", listOf(WorkItem(12, "Twelve of app", WorkItemState.OPEN, "", labels = listOf("priority::1"))))
        pages(product, first { DryRun(store, it.profile.deliveryTracker, forced = true) }) { client -> assertEquals(mapOf("dry-run-app" to others + scale), cards(client.get("/sync").bodyAsText())) }
    }

    /** dry-run R8: in a product, the block of a tracker counts and marks the labels that its own project does not have, whatever another one has. */
    @Test
    fun marksTheLabelsThatEachProjectLacks() {
        holdTheSameBlockers()
        fakes.getValue("app").addProject("group/app", store.workItems("https://app.example.org/api/v4", "group/app"), labels = listOf("priority::3", "priority::4", "state::blocked"))
        val product = steered()
        pages(product, reached(product)) { client ->
            dryRuns.forEach { it.turn(true) }
            assertEquals(HELD_PAGE, client.synchronise())
            for (page in listOf("/sync/preview", HELD_PAGE)) {
                val said = client.get(page).bodyAsText().split("<h2>").drop(1).associate { block ->
                    block.substringBefore("</h2>") to
                        (Regex("<p>([^<]*) in the project: the tracker would create").find(block)?.groupValues?.get(1) to Regex("not in the project</span> ([^<]*)</span>").findAll(block).map { it.groupValues[1] }.toSet())
                }
                assertEquals(mapOf("app" to (null to emptySet()), "lib" to ("3 labels do not exist" to setOf("priority::3", "priority::4", "waiting"))), said - "site", page)
            }
        }
    }

    /** product R43: the history has the runs of every tracker in one list, the last first, one synchronisation being a run for each; the filter "Tracker" keeps those of the address, and the limit is that of the trackers shown, taken together. */
    @Test
    fun showsTheHistoryOfEveryTracker() {
        holdTheSameBlockers()
        val product = steered()
        fun runs(html: String) = Regex("<summary>(<span class=\"mono\">.*?)</summary>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]).drop("2026-03-18 10:00 ".length) }.toList()
        fun entries(name: String, count: Int, day: Int) = store.addHistory("https://$name.example.org/api/v4", "group/$name", List(count) {
            Instant.parse("2025-03-${day}T09:00:00Z").toString().let { start -> HistoryEntry(start, Instant.parse(start).plusSeconds(it.toLong()).toString(), "links", Outcome.OK, "Entry $it of $name", item = 12) }
        })
        pages(product, reached(product)) { client ->
            client.synchronise()
            val html = client.get("/history").bodyAsText()
            val synchronised = listOf("app · 14 entries: 11 done 3 notes", "lib · 10 entries: 8 done 2 notes", "site · 1 entry: 1 done").map { "whole synchronisation · " + it.replace(" · ", " ") }
            assertEquals(synchronised, runs(html))
            val tables = html.split("<table>").drop(1).map(::visible)
            assertTrue("app#13 done propagation: " in tables[0] && "lib#13 done propagation: " in tables[1] && "app#" !in tables[1] && "Refreshed: 2 work items read" in tables[2] && "2 work items read" !in tables[1], "$tables")
            assertTrue("<a href=\"https://lib.example.org/items/13\">lib#13</a>" in html && "href=\"https://requests.example.org/issues/101\"" in html, html)
            assertEquals(listOf("app", "lib", "site"), tables.map { it.substringBefore(" Time ").substringAfterLast(" · ") })
            assertEquals(1, Regex(" open=\"open\"").findAll(html).count())

            // Of 2,590 older entries, the 1,975 newest are shown under those of the synchronisation: all those of lib, then what is left for app.
            entries("app", 1600, day = 10)
            entries("lib", 990, day = 11)
            val limited = client.get("/history").bodyAsText()
            assertEquals(synchronised + listOf("links · lib 990 entries: 990 done", "links · app 985 entries: 985 done"), runs(limited))
            assertTrue("Entry 615 of app" in limited && "Entry 614 of app" !in limited && "Only the 2,000 newest entries are shown." in limited)
            val lib = client.get("/history?tracker=lib").bodyAsText()
            // The runs of one tracker stay in the order they were written, whatever the clock said.
            assertEquals(listOf("links · lib 990 entries: 990 done", synchronised[1]), runs(lib))
            assertFalse("newest entries" in lib || "group/app on" in lib)
            assertEquals(listOf("app" to false, "lib" to true, "site" to false), Regex("name=\"tracker\" value=\"([^\"]*)\"( checked=\"checked\")?").findAll(lib).map { it.groupValues[1] to it.groupValues[2].isNotEmpty() }.toList())
        }
    }

    /** product R18: a refresh, an edit and a synchronisation count the blockers of other projects that a section declares for the day a work item was blocked, without a blocked label in the profile; the learning base names them by their path, for the project and for a learning source. */
    @Test
    fun recordsTheBlockersOfOtherProjects() {
        val shared = JsonObject(example + mapOf("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "blockedLabel"), "learning" to Json.parseToJsonElement("""{"sources": ["group/library"]}""")))
        val tickets = """{"name": "tickets", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
        val product = productOf(shared, tracker("app", """, "access": "write""""), tracker("lib"), tickets)
        fun waiting(number: Long, vararg blockers: String) =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", "Goal\n\n## Blocked by\n\n${blockers.joinToString(" ")}", createdAt = "2026-03-01T08:00:00Z", updatedAt = "2026-03-10T08:00:00Z")
        val app = fakes.getValue("app")
        app.addProject("group/app", listOf(waiting(21, at("lib", 12), "#22"), waiting(22, "group/lib#13")))
        // A source reads its own addresses as its own, and those of the project or from outside the product as those of others.
        app.addProject("group/library", listOf(waiting(5, "https://app.example.org/group/library/-/issues/6", at("app", 21), "group/lib#12", "https://app.example.org/other/tool/-/issues/9")))
        val folder = createTempDirectory("product-pages-blockers")
        fun blockedSince() = store.workItems("https://app.example.org/api/v4", "group/app").map { it.blockedSince }
        openRecord(product.recorded().first(), folder, err = {})!!.use { record ->
            val trackers = reached(product, record)
            pages(product, trackers) { client ->
                assertEquals(emptyList(), refreshProduct(trackers, store).mapNotNull { it.error })
                record.catchUp(trackers.first().tracker, store).join()
                assertEquals(listOf("2026-03-10", "2026-03-10"), blockedSince())
                client.form("/work-items/app/22", "addLabels" to "ready")
                assertEquals(listOf("ready"), app.workItem("group/app", 22).labels)
                assertEquals(listOf("2026-03-10", "2026-03-10"), blockedSince())
                // The synchronisation keeps in the cache the work item to which it wrote for the request.
                setting("app", "links", """[{"request": 101, "workItems": [22]}]""")
                client.synchronise()
                assertTrue(app.workItem("group/app", 22).labels.size > 1, "${app.workItem("group/app", 22).labels}")
                assertEquals(listOf("2026-03-10", "2026-03-10"), blockedSince())
            }
        }
        LearningStore.open(folder.resolve(LEARNING_FILE)).use { base ->
            fun blockers(project: String) = base.items("https://app.example.org/api/v4", project).map { it.blockers }
            assertEquals(listOf(listOf("#22", "group/lib#12"), listOf("group/lib#13", "request 101")), blockers("group/app"))
            assertEquals(listOf(listOf("#6", "group/app#21", "group/lib#12", "other/tool#9")), blockers("group/library"))
        }
    }

    /** product R8: what a change of a milestone or of a theme reads again, and what the histories give, are recorded in the learning base for their tracker and for no other. */
    @Test
    fun recordsEachTrackerApart() {
        val written = listOf("app", "lib")
        holdTheSameThemes()
        for (name in names) fakes.getValue(name).addHistory("group/$name", 12, labels = listOf(HistoryEvent(1, true, "2026-03-01T08:00:00Z", "of $name")))
        for (change in listOf<suspend HttpClient.(String) -> Unit>({ form("/milestones/$it", "title" to "3.0") }, { form("/themes/$it/rename", "theme" to "core", "name" to "heart") })) {
            val folder = createTempDirectory("product-pages-record")
            openRecord(product.recorded().first(), folder, err = {})!!.use { record ->
                val trackers = reached(product, record)
                pages(product, trackers) { client ->
                    for (name in written) client.change(name)
                    HistoryReading(trackers, store, err::add, patience = 20.seconds).use { it.ask() }
                }
            }
            LearningStore.open(folder.resolve(LEARNING_FILE)).use { base ->
                for (name in written) {
                    val address = "https://$name.example.org/api/v4"
                    assertEquals(listOf("Twelve of $name", "Thirteen of $name"), base.items(address, "group/$name").map { it.title }.take(2))
                    assertEquals(listOf("of $name"), base.events(address, "group/$name").map { it.value })
                }
                // Nothing read site again: the base holds none of its work items.
                assertEquals(written.map { "group/$it" }, base.projects().map { it.project })
            }
        }
        assertEquals(emptyList(), err)
    }

    /** product R4, R63: the address of a tracker asks for the right that the page of one tracker asks for, and the connector of each refuses a role without it, whatever a page lets through. */
    @Test
    fun refusesWhatTheRoleMayNotWrite() = testApplication {
        holdTheSameReleases()
        val product = triaged()
        val trackers = reached(product)
        val roles = RoleStore(store, rounds = 1)
        // "Writer" writes the work items and no milestone, "Manager" the milestones and no work item, "Editor" the release notes alone.
        val rights = mapOf(
            "Admin" to Permission.entries, "Writer" to READER + Permission.WORK_ITEMS_WRITE, "Manager" to READER + Permission.PROJECT_MANAGE, "Editor" to READER + Permission.RELEASE_NOTES_WRITE,
            "Reader" to READER,
        )
        roles.save(rights.mapValues { (name, own) -> roles.role(own, name) })
        application {
            install(RoleGate) { this.roles = roles }
            categorisationPage(trackers, store, notice, err::add)
            milestonesPage(trackers, store, notice, err::add)
            themesPages(trackers, store, notice, err::add)
            toDoPage(trackers, store, notice)
            dryRunPages(trackers, store, notice)
            releaseNotesPages(trackers, store, notice, err::add)
        }
        val client = createClient { followRedirects = false }
        val forms = listOf(
            "/categorisation/lib/13" to listOf("label" to "priority::1"), "/milestones/lib" to listOf("title" to "3.0"), "/milestones/lib/1" to listOf("title" to "1.0.1"),
            "/themes/lib" to listOf("name" to "core"), "/themes/lib/rename" to listOf("theme" to "core", "name" to "heart"), "/themes/lib/delete" to listOf("theme" to "heart", "confirm" to "yes"),
            "/sync/dry-run/lib" to listOf("state" to "off"), "/to-do/limit/lib" to listOf("limit" to "3"), "/to-do/initiatives/lib" to listOf("name" to "Heart"),
            "/release-notes/lib/new" to listOf("parents" to "13"), "/release-notes/lib/1" to listOf("title" to "Spring"), "/release-notes/lib/1/refresh" to emptyList(),
            "/release-notes/lib/1/delete" to listOf("confirm" to "yes"), "/product/subjects/core" to listOf("label" to "lib theme:other", "in" to "yes"),
        )
        suspend fun answers(role: String) = forms.map { (path, fields) -> client.form(path, *fields.toTypedArray(), cookie = "$SESSION_COOKIE=${roles.cookie(role)}").status.value }
        val refused = List(4) { 403 }
        assertEquals(listOf(403, 403, 403, 403, 403, 403, 403, 403, 403) + refused + 403 to listOf(0, 0, 0), answers("Reader") to writes())
        assertEquals(listOf(303, 403, 403, 403, 403, 403, 403, 303, 303) + refused + 303 to listOf(0, 1, 0), answers("Writer") to writes())
        assertEquals(listOf(403, 303, 303, 303, 303, 303, 303, 403, 403) + refused + 403 to listOf(0, 6, 0), answers("Manager") to writes())
        assertEquals(List(9) { 403 } + List(4) { 303 } + 403 to listOf(0, 6, 0), answers("Editor") to writes())

        for (one in trackers.dropLast(1)) for (write in listOf<suspend () -> Any>({ one.tracker.update(12, WorkItemChange(addLabels = listOf("seen"))) }, { one.tracker.createMilestone(MilestoneChange("3.0")) }, { one.tracker.deleteLabel("theme:core") })) {
            val refused = assertFailsWith<TrackerException> { withContext(CurrentRole(setOf("links.write"))) { write() } }
            assertTrue("the current role may not write to the tracker" in refused.message.orEmpty(), refused.message)
        }
        assertEquals(listOf(0, 6, 0), writes())
    }

    /** app, lib and site with work items that wait for those of another, the trackers app and lib knowing since when, and a release in lib. */
    private fun holdTheWaits() {
        fun item(name: String, number: Long, since: String = "", blockers: List<String> = emptyList(), closed: String? = null, release: String? = null, assignee: String? = null, vararg labels: String) = WorkItem(
            number, "Item $number of $name", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number),
            if (blockers.isEmpty()) "Goal" else "Goal\n\n## Blocked by\n\n${blockers.joinToString("\n")}\n", labels.toList(), release,
            assignees = listOfNotNull(assignee), blockedSince = since.ifEmpty { null }, closedAt = closed, milestoneDueDate = release?.let { "2026-04-01" }, projectId = 1,
        )
        hold("app", listOf(item("app", 12), item("app", 13, "2026-03-08", listOf(at("lib", 12), at("lib", 14), "other/tool#3"))), listOf(Milestone(1, "0.1", true), Milestone(2, "0.0", false, dueDate = "2026-01-01")))
        hold(
            "lib", listOf(
                item("lib", 12, assignee = "bea", release = "2.0", labels = arrayOf("doing")), item("lib", 13, "2026-03-16", listOf(at("site", 12))),
                item("lib", 14, closed = "2026-02-19T09:00:00Z"), item("lib", 15, blockers = listOf(at("app", 12), at("site", 40))), item("lib", 16, closed = "2026-02-18T09:00:00Z"),
            ),
            listOf(Milestone(1, "3.0", true), Milestone(2, "2.0", true, dueDate = "2026-04-01")),
        )
        hold("site", listOf(item("site", 12)))
    }

    /** The rows of the table of that caption, each as its cells. */
    private fun table(html: String, caption: String) = rows(html.substringAfter("<caption>$caption").substringBefore("</table>")).drop(1)

    /** product R26: the work items that wait for one of another tracker, the longest wait first, with what the blocker's tracker says of it. */
    @Test
    fun listsWhatWaitsForAnotherTracker() = pages { client ->
        holdTheWaits()
        assertEquals(
            listOf(
                listOf("app#13 Item 13 of app", "lib#12 Item 12 of lib", "doing", "bea", "2.0 · 2026-04-01", "10"),
                listOf("lib#13 Item 13 of lib", "site#12 Item 12 of site", "Open", "–", "–", "2"),
                listOf("lib#15 Item 15 of lib", "app#12 Item 12 of app", "Open", "–", "–", "–"),
                listOf("lib#15 Item 15 of lib", "site#40", "not read", "–", "–", "–"),
            ),
            table(client.get("/product").bodyAsText(), "Waiting for another tracker"),
        )
        assertEquals(
            listOf("Work item", "Blocked by", "State of the blocker", "Assignee of the blocker", "Release of the blocker", "Days"),
            Regex("<th[^>]*>(.*?)</th>", RegexOption.DOT_MATCHES_ALL).findAll(client.get("/product").bodyAsText().substringAfter("<caption>Waiting for another tracker").substringBefore("</thead>")).map { visible(it.groupValues[1]) }.toList(),
        )
        hold("app", emptyList())
        hold("lib", emptyList())
        assertTrue("No work item waits for another tracker." in visible(client.get("/product").bodyAsText()))
    }

    /** product R44: the trackers with what each has open, closed in the last 4 weeks and releases next; a tracker without the part shows a dash. */
    @Test
    fun showsTheProduct() {
        holdTheWaits()
        pages { client ->
            val html = client.get("/product").bodyAsText()
            val rows = table(html, "Trackers")
            assertEquals(listOf("app", "gitlab", "Read and write"), rows[0].take(3))
            assertEquals(listOf("2", "0", "0.1"), rows[0].drop(4))
            assertEquals(listOf("3", "1", "2.0 · 2026-04-01"), rows[1].drop(4))
            assertEquals(listOf("site", "gitlab", "Read only"), rows[2].take(3))
            assertEquals(listOf("1", "0", "–"), rows[2].drop(4))
            assertFalse("never refreshed" in rows[0][3], rows[0][3])
            assertTrue("Product · HERMES" in html && "What a provider does not give" !in html, html)
            assertTrue("action=\"/refresh?back=%2Fproduct\"" in html, html)
        }
        val narrowed = productOf(example, tracker("app", """, "parts": ["links"]"""), tracker("lib", """, "parts": ["backlog", "releases"]"""))
        pages(narrowed, reached(narrowed)) { client ->
            val html = client.get("/product").bodyAsText()
            val rows = table(html, "Trackers")
            assertEquals(listOf("see the list", "–", "–"), rows[0].drop(4))
            assertEquals(listOf("3", "1", "2.0 · 2026-04-01"), rows[1].drop(4))
            // lib takes no part in the links, and app lists no work item: neither has its waits here.
            assertTrue("No work item waits for another tracker." in visible(html) && "The work items of these trackers that wait are not listed, by the profile: app, lib." in visible(html), visible(html))
        }
    }

    /** product R26: a tracker whose work items are left out of the table is named under it, not under the table of the trackers, and says what is left out, as the table may name it as a blocker. */
    @Test
    fun saysWhoseWaitsAreLeftOut() {
        val product = productOf(example, tracker("app"), tracker("lib", """, "parts": ["links"]"""), tracker("site"))
        pages(product, reached(product)) { client ->
            holdTheWaits()
            val html = client.get("/product").bodyAsText()
            assertEquals(listOf("lib#12 Item 12 of lib"), table(html, "Waiting for another tracker").map { it[1] })
            assertTrue("The work items of these trackers that wait are not listed, by the profile: lib." in visible(html.substringAfter("<caption>Waiting for another tracker").substringAfter("</table>")), visible(html))
        }
    }

    /** product R44: the next release of a tracker is the first that still has work: one whose work items are all closed is to close, not to come; one without any work item yet stays. */
    @Test
    fun passesOverAReleaseThatIsDone() {
        fun next(client: HttpClient, name: String) = runBlocking { table(client.get("/product").bodyAsText(), "Trackers").single { it[0] == name }.last() }
        fun item(number: Long, release: String, closed: String? = null) = WorkItem(number, "Item $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = release, closedAt = closed)
        val done = item(1, "1.0", "2026-03-02T09:00:00Z")
        val releases = listOf(Milestone(1, "1.0", true, dueDate = "2026-03-05"), Milestone(2, "1.1", true, dueDate = "2026-04-05"))
        pages { client ->
            hold("app", listOf(done, item(2, "1.1")), releases)
            assertEquals("1.1 · 2026-04-05", next(client, "app"))
            hold("app", listOf(done, item(2, "1.0")), releases)
            assertEquals("1.0 · 2026-03-05", next(client, "app"))
            hold("app", listOf(done), releases)
            assertEquals("1.1 · 2026-04-05", next(client, "app"))
            hold("app", listOf(done), releases.take(1))
            assertEquals("–", next(client, "app"))
        }
    }

    /** product R47: what the provider of a tracker does not give, where it hides something; what the access takes away is no lack of the provider. */
    @Test
    fun saysWhatAProviderLacks() {
        fun github(name: String, access: String) = """{"name": "$name", "provider": "github", "apiUrl": "https://$name.example.org", "project": "group/$name", "access": "$access"}"""
        val product = productOf(
            example, tracker("app", """, "access": "write""""),
            github("lib", "write"), github("site", "read"),
        )
        pages(product, reached(product)) { client ->
            // lib and site were never read at these addresses: no figure of theirs is a nought.
            for (row in table(client.get("/product").bodyAsText(), "Trackers").drop(1)) assertEquals(listOf("never refreshed", "–", "–", "–"), row.drop(3))
            val said = client.get("/product").bodyAsText().substringAfter("What a provider does not give").substringBefore("</ul>")
            val start = "The github connector gives milestones no start date: their form has none, and the roadmap has no declared start for them."
            val files = "The github connector cannot read the files attached to a work item: release notes embed none of their images."
            val relates = "The github connector reads “relates to” links and writes none: HERMES adds and removes none."
            val moved = "The github connector does not say where a moved work item went: a blocker that names its old number stays unread."
            assertEquals(listOf("lib: $start", "lib: $files", "lib: $relates", "lib: $moved", "site: $start", "site: $files", "site: $moved"), Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(said).map { visible(it.groupValues[1]) }.toList())
        }
        // Every lack of a connector has its sentence.
        for (one in reached(product) + trackers) assertEquals(emptySet(), Capability.entries.toSet() - one.tracker.capabilities - LACKS.keys - Capability.WRITES - Capability.DESCRIPTION_WRITES - Capability.LINK_WRITES, one.name)
    }

    /** product R2, R44: with one tracker there is no page "Product". */
    @Test
    fun hasNoProductPageWithOneTracker() {
        val one = productOf(example, tracker("app", """, "access": "write""""))
        pages(one, reached(one)) { client -> assertEquals(HttpStatusCode.NotFound, client.get("/product").status) }
    }

    /** product R44: the page opens to who may read the work items, is in the navigation of a product of several only, and in a shared view. */
    @Test
    fun opensTheProductToWhoReadsTheWorkItems() {
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Reader" to roles.role(READER, "Reader"), "Guest" to roles.role(listOf(Permission.LINKS_READ), "Guest")))
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    severalTrackers = true
                }
                productPage(trackers, store, notice)
            }
            val client = createClient { followRedirects = false }
            suspend fun read(role: String) = client.get("/product") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }
            assertEquals(HttpStatusCode.Forbidden, read("Guest").status)
            val page = read("Reader")
            assertEquals(HttpStatusCode.OK, page.status)
            assertTrue("<a href=\"/product\" aria-current=\"page\">Product</a>" in page.bodyAsText(), page.bodyAsText())
        }
        for (path in listOf("/product", "/product/closest", "/product/subjects/search")) assertEquals(true to false, sharedOpens(HttpMethod.Get, path) to sharedOpens(HttpMethod.Post, path), path)
        fun addresses(several: Boolean, shared: Boolean) = headingsFor(Viewer(null, SHARED_RIGHTS, open = false, shared = shared, severalTrackers = several)).flatMap { it.pages }.map { it.first }
        for (shared in listOf(false, true)) assertEquals(listOf(true, false), listOf(true, false).map { "/product" in addresses(it, shared) })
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
        assertEquals("Changed: 1. Already as asked: 0. lib has no release 0.1." to true, notice.take()?.let { it.text to it.failed })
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
