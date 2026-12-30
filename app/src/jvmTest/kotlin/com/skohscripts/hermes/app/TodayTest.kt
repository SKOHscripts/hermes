package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** The cards of the home page (skeleton R35 to R38), beside the pages that their figures lead to. */
class TodayTest {
    private val text = File("../profiles/example.json").readText()
    private val example = parseProfile(text)
    private val short = parseProfile("""{"name": "short", "deliveryTracker": {"provider": "gitlab", "apiUrl": "${example.deliveryTracker.apiUrl}", "project": "${DemoData.PROJECT}"}}""")
    private val store = LocalStore.open(createTempDirectory("today-test").resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)
    private val err = mutableListOf<String>()
    private val day = LocalDate.parse("2026-03-18")

    @AfterTest
    fun close() = store.close()

    /** Two releases that are late or cannot be done in time, and one with the time to be. */
    private val milestones = listOf(Milestone(1, "0.1", true, dueDate = "2026-03-01"), Milestone(2, "0.2", true, dueDate = "2026-03-20"), Milestone(3, "0.3", true, dueDate = "2027-12-31"))

    private fun cache(profile: Profile, items: List<WorkItem> = DemoData.workItems, milestones: List<Milestone> = this.milestones) =
        store.replaceProjectCache(profile.deliveryTracker.apiUrl, profile.deliveryTracker.project, items, milestones)

    /** The trackers of a product alone, which HERMES writes to. */
    private fun reached(vararg profiles: Profile) = profiles.map { Reached(it, InMemoryTracker(emptyList()), writing(it, store), name = it.deliveryTracker.name.takeIf { profiles.size > 1 }) }

    private fun product(vararg names: String): Product {
        val conventions = Json.parseToJsonElement(text).jsonObject.let { all -> all - "deliveryTracker" - "requestTracker" + ("dependencies" to JsonObject(all.getValue("dependencies").jsonObject - "workItemAddress")) }
        val trackers = names.map { """{"name": "$it", "provider": "gitlab", "apiUrl": "https://$it.example.org/api/v4", "project": "group/$it", "access": "write"}""" }
        return parseProduct("${JsonObject(conventions + ("product" to Json.parseToJsonElement("""{"trackers": $trackers}""")))}")
    }

    private fun pages(trackers: List<Reached>, tips: Tips? = null, here: Here = installation(), menu: MenuOffer? = null, tour: Tour? = null, notice: Notice = Notice(), failure: Said? = null, check: suspend (HttpClient, Today) -> Unit) = testApplication {
        val first = trackers.first()
        val sync = LinkSync(first.profile, store, first.dryRun, tracker = first.tracker)
        val insights = Insights(trackers, store) { day }
        val today = Today(trackers, store, sync, insights, err::add) { day }
        application {
            install(RoleGate) {
                roles = this@TodayTest.roles
                share = this@TodayTest.share
                unread = { failure }
                severalTrackers = trackers.size > 1
            }
            homePage({ here }, notice, menu, tour, tips, today)
            backlogPage(trackers, store, notice) { day }
            toDoPage(trackers, store, notice) { day }
            categorisationPage(trackers, store, notice, err::add) { "$day" }
            milestonesPage(trackers, store, notice, err::add) { "$day" }
            linksPage(first.profile, store, notice, sync)
            insightsPage(insights, store, notice)
            dryRunPages(trackers, store, notice)
            historyPage(trackers, store)
        }
        check(createClient { followRedirects = false }, today)
    }

    private suspend fun HttpClient.page(path: String, cookie: String = ""): String = get(path) { header(HttpHeaders.Cookie, cookie) }.also { assertEquals(HttpStatusCode.OK, it.status, path) }.bodyAsText()

    private class Figure(val name: String, val value: String, val href: String, val note: String)

    /** The cards of the home page by their heading, each as its section. */
    private fun cards(html: String): Map<String, String> =
        Regex("<section class=\"card today\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).associate { visible(it.groupValues[1].substringAfter("<h2>").substringBefore("</h2>")) to it.groupValues[1] }

    private fun figures(html: String): List<Figure> =
        Regex("<dt><a href=\"([^\"]*)\">([^<]*)</a></dt>\\s*<dd><span class=\"figure[^\"]*\">([^<]*)</span>(.*?)</dd>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).map { it.destructured.let { (href, name, value, note) -> Figure(visible(name), value, visible(href), visible(note)) } }.toList()

    private fun number(pattern: String, html: String) = Regex(pattern, RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)?.replace(",", "")?.toInt()

    private fun chip(text: String) = Regex("<span class=\"chip[^\"]*\">$text</span>")

    /** What the page behind a [figure] counts at the place that the figure leads to. */
    private fun there(figure: Figure, html: String): String? = when (figure.name) {
        // On the block of one tracker, or over the figures of the page when several have some.
        "to start", "blocked", "without a state" -> figure.href.substringAfter('#', "").let { anchor ->
            if (anchor.isNotEmpty()) number("id=\"$anchor\".*?\\(([\\d,]*\\d)[,)]", html)
            else Regex("<dt>(?:<a [^>]*>)?(?:${if (figure.name == "to start") "next to start" else if (figure.name == "blocked") "waiting|after unblocking" else "to qualify"})(?:</a>)?</dt>\\s*<dd><span class=\"figure[^\"]*\">(\\d+)<").findAll(html).sumOf { it.groupValues[1].toInt() }
        }
        "to categorise" -> number("<dt>to complete</dt>\\s*<dd><span class=\"figure[^\"]*\">(\\d+)<", html)
        "open work items", "open work item" -> number("Open\\s*<span class=\"mono\">(\\d+)</span>", html)
        "not updated for 30 days" -> number("(\\d+) not updated for 30 days", html)
        "seen by HERMES" -> Regex("Where this comes from").findAll(html).count()
        "late", "at risk" -> chip(if (figure.name == "late") "overdue" else "at risk").let { risk ->
            // The rows of the open releases when there are several, else the page of the release.
            if (figure.href == "/milestones") html.split("<tr").count { risk.containsMatchIn(it) && !chip("closed").containsMatchIn(it) } else 1.takeIf { risk.containsMatchIn(html) }
        }
        "request without my rating", "requests without my rating" -> number("(\\d+) of \\d+ links shown", html)
        "write held back", "writes held back" -> number("<dt>writes? held back</dt>\\s*<dd><span class=\"figure[^\"]*\">(\\d+)<", html)
        // The two that count nothing: a day and a time, which their page writes.
        else -> figure.value.takeIf { (figure.name.startsWith("next due date, ") || figure.name == "last synchronisation") && it in html }
    }?.toString()

    /** Follows every figure of the home page that a viewer with that [cookie] sees, and gives them by name. */
    private suspend fun HttpClient.followed(cookie: String = ""): Map<String, Figure> = figures(page("/", cookie)).onEach { figure ->
        val html = page(figure.href.substringBefore('#'), cookie)
        assertEquals(figure.value, there(figure, html), "${figure.name} at ${figure.href}: ${visible(html).take(3000)}")
        figure.href.substringAfter('#', "").let { assertTrue(it.isEmpty() || "id=\"$it\"" in html, "${figure.href}: no such place") }
    }.associateBy { it.name }

    private fun link(request: Long, mine: Int?) = RequestLink(request, listOf(5), subject = "Request $request", status = "New", reviews = mine?.let { mapOf("amy" to Review(it)) }.orEmpty())

    private fun steer(of: Reached) = runBlocking {
        LinkStore(store, of.profile.deliveryTracker).change { listOf(link(101, 2), link(102, null), link(103, null)) }
        val address = of.profile.deliveryTracker
        store.addHistory(address.apiUrl, address.project, listOf(HistoryEntry("2026-03-17T08:00:00Z", "2026-03-17T08:00:00Z", "sync", Outcome.ERROR, "Refused", item = 5)))
        of.dryRun.hold(Operation("Synchronise everything", "/sync"), Planned(changes = listOf(PlannedChange.AddLink(5, 6, LinkType.RELATES_TO))), dry = true)
    }

    /** The figures by name, as a reader sees them, for a comparison that says what differs. */
    private fun said(figures: Map<String, Figure>) = figures.values.joinToString("\n") { "${it.name} ${it.value} ${it.href}" }

    /** skeleton R11, R35, R36: every figure of the home page is the one of the page it leads to, at the place it names, on a profile that says everything. */
    @Test
    fun everyFigureIsTheOneOfItsPage() {
        cache(example)
        val trackers = reached(example)
        steer(trackers.single())
        pages(trackers) { client, _ ->
            val html = client.page("/")
            assertEquals(listOf("Steer", "Deliver", "Connect"), cards(html).keys.toList(), html)
            for ((heading, card) in cards(html)) assertTrue(figures(card).size <= 4, heading)
            // The pages stay on the page, in a closed panel that opens without a script (R11).
            assertTrue(Regex("<details class=\"fold\" id=\"pages\"><summary>All the pages ").containsMatchIn(html) && html.split("<section class=\"card\">").size == 15, html)
            assertTrue("example-group/example-project on gitlab.example.org · last refresh " in visible(html), html)
            val figures = client.followed()
            assertEquals(
                """
                to start 2 /to-do#queue-next-to-start
                blocked 2 /to-do
                to categorise 1 /categorisation
                seen by HERMES 1 /insights
                late 1 /milestones/0.1
                at risk 1 /milestones/0.2
                next due date, 0.2 2026-03-20 /milestones/0.2
                write held back 1 /sync/held
                requests without my rating 2 /links?mine=none&remaining=1
                last synchronisation ${localTime(java.time.Instant.parse("2026-03-17T08:00:00Z"))} /history
                """.trimIndent(),
                said(figures),
            )
            assertEquals("0.1", figures.getValue("late").note)
            assertEquals("1 failed", figures.getValue("last synchronisation").note)
            assertTrue("#8 holds 3 open work items." in visible(cards(html).getValue("Steer")), html)
            // The projected end stands with its chance, the one that the page of the release gives (forecast R34).
            val note = figures.getValue("next due date, 0.2").note
            val chance = Regex("chance to be done by 2026-03-20: \\d+ %").find(note)?.value
            assertTrue(chance != null && note.startsWith("projected end: "), note)
            assertTrue(chance.substringAfterLast(": ") in visible(client.page("/milestones/0.2")), chance)
        }
        assertEquals(emptyList(), err)
    }

    /** skeleton R35, R36: a profile of a name and a tracker has its cards too, with what a tracker says by itself, and nothing about what it does not name. */
    @Test
    fun aShortProfileHasItsFigures() {
        cache(short)
        pages(reached(short)) { client, _ ->
            assertEquals("open work items 8 /work-items\nnot updated for 30 days 8 /work-items#hygiene\nlate 1 /milestones/0.1\nat risk 1 /milestones/0.2\nnext due date, 0.2 2026-03-20 /milestones/0.2", said(client.followed()))
            assertEquals(listOf("Steer", "Deliver"), cards(client.page("/")).keys.toList())
        }
    }

    /** skeleton R37: with several trackers a figure is the sum that its page has, or the count of the one list of "To do", and leads to the only part of the page that has some; a release says its tracker. */
    @Test
    fun severalTrackersAreAddedUp() {
        val all = product("app", "lib")
        val (app, lib) = all.trackers
        cache(app)
        cache(lib, DemoData.workItems.filter { it.number != 10L }, listOf(Milestone(3, "2.0", true, dueDate = "2027-12-31")))
        pages(reached(app, lib)) { client, _ ->
            assertEquals(
                "to start 4 /to-do#queue-next-to-start\nblocked 3 /to-do\nto categorise 2 /categorisation\nseen by HERMES 1 /insights\nlate 1 /milestones/app/0.1\nat risk 1 /milestones/app/0.2\nnext due date, 0.2 · app 2026-03-20 /milestones/app/0.2",
                said(client.followed()),
            )
        }
    }

    /** skeleton R37: the figure "without a state" counts the work items of the trackers whose states are borne, and leads to the list of these alone: those of the others, in the same queue, lack nothing. */
    @Test
    fun countsWhatLacksAStateWhereOneIsBorne() {
        val (app, lib) = product("app", "lib").trackers.map { it.copy(categorisation = null) }
        fun item(number: Long, vararg labels: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = labels.toList())
        cache(app, listOf(item(1, "state::doing"), item(2), item(3)), emptyList())
        cache(lib, listOf(item(1), item(2), item(3)), emptyList())
        pages(reached(app, lib)) { client, _ ->
            assertTrue("without a state 2 /to-do?tracker=app#queue-to-qualify" in said(client.followed()).lines(), said(client.followed()))
        }
    }

    /** skeleton R37: a role has the figures of the pages that it may read, a shared view those of its five pages; without any, no card and the pages unfolded. */
    @Test
    fun aViewerHasTheFiguresOfTheirPages() {
        cache(example)
        val trackers = reached(example)
        steer(trackers.single())
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")) + Permission.entries.associate { it.key to roles.role(listOf(it), "password-of-${it.key}") })
        share.create()
        pages(trackers) { client, _ ->
            val seen = Permission.entries.associate { it.key to client.followed("$SESSION_COOKIE=${roles.cookie(it.key)}").keys.toList() }
            assertEquals(listOf("requests without my rating"), seen.getValue("links.read"))
            assertEquals(listOf("last synchronisation"), seen.getValue("history.read"))
            assertTrue(seen.getValue("delivery.read").containsAll(listOf("to start", "late")), "$seen")
            assertEquals(emptyList(), seen.getValue("settings.own"))
            val none = client.page("/", "$SESSION_COOKIE=${roles.cookie("settings.own")}")
            assertEquals(emptyMap(), cards(none))
            assertTrue(Regex("<details class=\"fold\" id=\"pages\" open=").containsMatchIn(none), none)
            assertFalse(" · last refresh " in visible(none), none)
            val shared = "$SHARED_COOKIE=${share.cookie()}"
            assertEquals(listOf("late", "at risk", "next due date, 0.2", "requests without my rating"), client.followed(shared).keys.toList())
            assertFalse("holds 3 open work items" in client.page("/", shared))
        }
        // Without a label the shared view has a card of the work items, and still nothing of what HERMES sees (insights R3).
        cache(example, DemoData.workItems.map { it.copy(labels = emptyList()) })
        pages(trackers) { client, _ ->
            val shared = "$SHARED_COOKIE=${share.cookie()}"
            assertEquals(listOf("open work items"), figures(cards(client.page("/", shared)).getValue("Steer")).map { it.name })
            assertFalse("holds 3 open work items" in client.page("/", shared))
            assertTrue("holds 3 open work items" in visible(client.page("/", "$SESSION_COOKIE=${roles.cookie("Admin")}")))
        }
    }

    /** skeleton R35, R36: several releases that are late, or at risk, lead to the page that lists them; a closed one that is past its date is not counted. */
    @Test
    fun severalReleasesLeadToTheirList() {
        val titles = listOf("0.1", "0.2", "0.3", "0.4", "0.5")
        val dates = listOf("2026-03-01", "2026-03-02", "2026-03-20", "2026-03-21", "2026-02-01")
        val open = titles.mapIndexed { index, title -> WorkItem(index + 1L, "Item of $title", WorkItemState.OPEN, "", labels = listOf("state::doing"), milestone = title, updatedAt = "2026-03-17T09:00:00Z") }
        cache(example, open, titles.mapIndexed { index, title -> Milestone(index + 1L, title, title != "0.5", dueDate = dates[index]) })
        pages(reached(example)) { client, _ ->
            val figures = client.followed()
            assertEquals(listOf("2 /milestones 0.1, 0.2", "2 /milestones 0.3, 0.4"), listOf("late", "at risk").map { name -> figures.getValue(name).let { "${it.value} ${it.href} ${it.note}" } })
        }
    }

    /** skeleton R35, R36: what counts nothing is said once, in words, and a figure that the project cannot have is not shown. */
    @Test
    fun saysInWordsThatNothingWaits() {
        val done = DemoData.workItems.take(4) + listOf(WorkItem(20, "One", WorkItemState.OPEN, "", labels = listOf("state::doing", "priority::1", "theme:pages"), assignees = listOf("ana"), milestone = "0.3", updatedAt = "2026-03-17T09:00:00Z"))
        cache(example, done)
        pages(reached(example)) { client, _ ->
            val cards = cards(client.page("/"))
            assertEquals("Steer Nothing is ready to start. No blocked work item waits outside the queues. Every open work item is categorised. HERMES has nothing to point out.", visible(cards.getValue("Steer")))
            assertTrue("Nothing is late or at risk." in visible(cards.getValue("Deliver")), cards.getValue("Deliver"))
            assertNull(cards["Connect"])
        }
        // Without a due date, nothing says that a release is in time.
        cache(example, done, listOf(Milestone(3, "0.3", true)))
        pages(reached(example)) { client, _ -> assertEquals(listOf("Steer"), cards(client.page("/")).keys.toList()) }
        // Nothing read yet: no card, and the pages unfolded.
        cache(example, emptyList(), emptyList())
        pages(reached(example)) { client, _ ->
            val html = client.page("/")
            assertEquals(emptyMap(), cards(html))
            assertTrue(Regex("<details class=\"fold\" id=\"pages\" open=").containsMatchIn(html), html)
        }
    }

    /** skeleton R38: a figure follows the cache and the links at the next opening, and a card that cannot be counted is left out, with its reason on the error output. */
    @Test
    fun followsTheCacheAndLeavesOutWhatFails() {
        cache(example)
        pages(reached(example)) { client, _ ->
            assertEquals("2", client.followed().getValue("to start").value)
            cache(example, DemoData.workItems.filter { it.number != 11L })
            assertEquals("1", client.followed().getValue("to start").value)
            LinkStore(store, example.deliveryTracker).change { listOf(link(101, 2), link(102, null)) }
            assertEquals("1", client.followed().getValue("request without my rating").value)
            store.saveSetting(example.deliveryTracker.apiUrl, example.deliveryTracker.project, "links", "{")
            assertEquals(listOf("Steer", "Deliver"), cards(client.page("/")).keys.toList())
            assertEquals(1, err.size, "$err")
            assertTrue(err.single().startsWith("today: "), "$err")
        }
    }

    /** skeleton R36: "blocked" counts what waits after unblocking too, and leads to "To do" when the two blocks hold some. */
    @Test
    fun countsWhatIsAfterUnblockingAsBlocked() {
        fun item(number: Long, state: String, blocker: Long? = null) =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", description = blocker?.let { "## Blocked by\n\n#$it\n" }.orEmpty(), labels = listOf("state::$state", "priority::2"), updatedAt = "2026-03-17T09:00:00Z")
        // #2 waits for a planned item; #3 and #4 wait for each other, which no queue plans.
        cache(example, listOf(item(1, "ready"), item(2, "blocked", blocker = 1), item(3, "blocked", blocker = 4), item(4, "blocked", blocker = 3)))
        pages(reached(example)) { client, _ ->
            assertEquals("3 /to-do", client.followed().getValue("blocked").let { "${it.value} ${it.href}" })
        }
    }

    /** skeleton R36, R38: a setting of "To do" moves what waits, without a change of the cache: an item is placed against the lines that the queues show (work-queues R17). */
    @Test
    fun followsTheSettingsOfToDo() {
        fun item(number: Long, priority: Int, state: String, blocker: Long? = null) =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", description = blocker?.let { "## Blocked by\n\n#$it\n" }.orEmpty(), labels = listOf("state::$state", "priority::$priority"), updatedAt = "2026-03-17T09:00:00Z")
        cache(example, listOf(item(1, 1, "ready"), item(2, 3, "ready"), item(3, 3, "blocked", blocker = 2)))
        pages(reached(example)) { client, _ ->
            assertEquals("1 /to-do#queue-after-unblocking", client.followed().getValue("blocked").let { "${it.value} ${it.href}" })
            // Its blocker is no longer among the lines shown: the item goes back to the waiting list.
            ToDoSettings(store, example.deliveryTracker.apiUrl, example.deliveryTracker.project).queueLimit = 1
            assertEquals("1 /to-do#waiting", client.followed().getValue("blocked").let { "${it.value} ${it.href}" })
        }
    }

    /** skeleton R37: the sentence about the labels is on the home page for who may change them, when nothing else asks for something. */
    @Test
    fun asksForTheLabelsWhenNothingElseIsAsked() {
        cache(example, listOf(WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("Todo"))))
        val said = "bears none of these labels"
        val labels = "<a href=\"$LABELS_PAGE\">"
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
        val admin = "$SESSION_COOKIE=${roles.cookie("Admin")}"
        pages(reached(example)) { client, _ ->
            val html = client.page("/", admin)
            assertTrue(labels in html, visible(html))
            assertFalse(labels in client.page("/", "$SESSION_COOKIE=${roles.cookie("reader")}"))
        }
        pages(reached(example), here = installation(noToken = true)) { client, _ -> assertFalse(labels in client.page("/", admin)) }
    }

    /** skeleton R37: the sentence about the labels waits while the tour, a tip, the menu entry, a missing token, a project never read or a failure asks for something. */
    @Test
    fun theLabelsWaitForWhatElseIsAsked() {
        cache(example, listOf(WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("Todo"))))
        val trackers = reached(example)
        val entry = object : MenuEntry {
            override fun state() = EntryState.NONE
            override fun create() = Unit
            override fun remove() = Unit
        }
        val tour = Tour(store, { installation() })
        val tips = Tips(store, example, emptyList(), LinkStore(store, example.deliveryTracker), { installation() })
        fun asked(what: String, shown: Boolean, here: Here = installation(), menu: MenuOffer? = null, tour: Tour? = null, tips: Tips? = null, notice: Notice = Notice(), failure: Said? = null) =
            pages(trackers, tips, here, menu, tour, notice, failure) { client, _ -> client.page("/").let { assertEquals(shown, "<a href=\"$LABELS_PAGE\">" in it, "$what: ${visible(it)}") } }
        asked("nothing else", true)
        asked("an action that did what was asked", true, notice = Notice().apply { set("Done.", false) })
        asked("an action that failed", false, notice = Notice().apply { set("Refused.", true) })
        asked("a reading that failed", false, failure = Said("The reading failed.", failed = true))
        asked("the menu entry", false, menu = MenuOffer(entry, store))
        asked("a token", false, here = installation(noToken = true))
        asked("a project never read", false, here = installation(neverRead = true))
        asked("the tour", false, tour = tour)
        // The tour is over, and a version came since: a tip says it.
        store.saveSetting("", "", "guide:", """{"step":"over","seen":"1.0.0"}""")
        asked("a tip", false, tour = tour, tips = tips)
        asked("a tour that is over", true, tour = tour)
    }

    /** skeleton R38: on 10,000 work items the home page opens within its budget, the first time and the next. */
    @Test
    fun opensWithinItsBudgetOnTenThousandWorkItems() {
        val items = (1L..10_000L).map { number ->
            val like = DemoData.workItems[(number % 12).toInt()]
            like.copy(number = number, title = "Work item $number", description = if (number % 7 == 0L) "## Blocked by\n\n#${number - 1}\n" else "")
        }
        cache(example, items)
        val trackers = reached(example)
        steer(trackers.single())
        pages(trackers) { client, _ ->
            val cold = measureTime { client.page("/") }
            val warm = (1..5).map { measureTime { client.page("/") } }.min()
            println("home page on 10,000 work items: first $cold, next $warm")
            assertTrue(cold < 3.seconds && warm < 200.milliseconds, "first $cold, next $warm")
            client.followed()
        }
    }
}
