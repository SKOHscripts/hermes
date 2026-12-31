package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.html.div
import kotlinx.html.stream.createHTML

/** A Wednesday: the 4 weeks from it hold 20 weekdays, and Easter Monday. */
private const val TODAY = "2026-03-18"

/** The page "Load" (machine-learning R33, R34): whether what is assigned fits in the next weeks. */
class LoadTest {
    private val text = File("../profiles/example.json").readText()
    private val example = parseProfile(text).copy(categorisation = null, learning = LearningSettings(enabled = true, load = true, loadShares = listOf("Cleo=0.5")))
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val err = mutableListOf<String>()

    private fun ago(days: Int) = "${LocalDate.parse(TODAY).minusDays(days.toLong())}"

    /** A work item [by] some usernames, that entered [state] so many days ago, and was closed there [closed] days ago. */
    private class Lived(val number: Long, val entered: Int?, vararg val by: String, val closed: Int? = null, val release: String? = null, val state: String = "state::doing")

    /** Past work items, one a week, each closed after the days that its number gives in "state::doing". */
    private fun past(count: Int, by: String = "ana", days: (Int) -> Int = { 10 }) = (1..count).map { (it * 7).let { closed -> Lived(100L + it, closed + days(it), by, closed = closed) } }

    /** Bo has five work items, two of them in a release; Ana one, with Cleo, who works half of the time, and another that is integrated; a robot has one. */
    private val open = listOf(
        Lived(1, 3, "bo", release = "1.0"), Lived(2, null, "bo"), Lived(3, null, "bo", release = "1.0"), Lived(4, 5, "bo"), Lived(5, null, "bo"),
        Lived(6, 40, "ana", "Cleo"), Lived(7, null, "deploy[bot]"), Lived(8, 2, "ana", state = "state::blocked"), Lived(9, 2, "ana", state = "state::review"),
    )

    private fun fake(items: List<Lived>, project: String) = FakeGitLab(TEST_TOKEN).also { fake ->
        fake.addProject(project, items.map { one ->
            WorkItem(
                one.number, "Work item ${one.number}", if (one.closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://tracker.example.org/${one.number}",
                labels = if (one.entered == null) emptyList() else listOf(one.state), assignees = one.by.toList(), milestone = one.release,
                createdAt = "${ago((one.entered ?: 0) + 20)}T08:00:00Z", closedAt = one.closed?.let { "${ago(it)}T08:00:00Z" },
            )
        })
        for (one in items) one.entered?.let { fake.addHistory(project, one.number, labels = listOf(HistoryEvent(one.number, true, "${ago(it)}T09:00:00Z", one.state))) }
    }

    private class Pages(val client: HttpClient, val store: LocalStore, val trackers: List<Reached>) {
        suspend fun said(path: String = "/load") = visible(html(path).replace(FOLDED, ""))
        suspend fun html(path: String = "/load") = client.get(path).bodyAsText()

        /** The lines of the table: the values of each person. */
        suspend fun lines() = rows(html().substringAfter("id=\"load\"").substringBefore("</table>")).drop(1)
    }

    /** Runs [check] on the page, for each of [products] a tracker with its work items, once their past was read. */
    private fun pages(vararg products: Pair<Profile, List<Lived>>, trained: Boolean = true, rights: List<Permission>? = null, check: suspend Pages.() -> Unit) {
        val dir = createTempDirectory("load-test")
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val trackers = products.map { (profile, items) ->
            val settings = profile.deliveryTracker
            val own = Files.createDirectory(dir.resolve("base-${settings.name}"))
            val record = openRecord(profile, own, err::add, clock, milestones = store::milestones)
            val tracker = GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake(items, settings.project)), retries = 0)
            val reached = if (settings.access == Access.WRITE) tracker else object : DeliveryTracker by tracker {
                override val capabilities = tracker.capabilities - Capability.WRITES
            }
            Reached(profile, reached, writing(profile, store), record, settings.name.ifEmpty { null })
        }
        testApplication {
            val roles = rights?.let { RoleStore(store, rounds = 1).apply { save(mapOf("Admin" to role(Permission.entries, "Admin"), "One" to role(it, "One"))) } }
            application {
                if (roles != null) install(RoleGate) { this.roles = roles }
                loadPage(trackers, store, trackers.filter { Part.LOAD !in it.profile.deliveryTracker.parts }.mapNotNull { it.name }) { LocalDate.parse(TODAY) }
            }
            for (one in trackers) {
                refreshCache(one.tracker, store, one.profile.deliveryTracker, one.profile.tracking(null), one.record)
                backfillHistory(one.tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, one.record)
                if (trained) one.record?.replay()?.join()
            }
            Pages(createClient { roles?.let { defaultRequest { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${it.cookie("One")}") } } }, store, trackers).check()
        }
        trackers.forEach { it.record?.close() }
        store.close()
        assertEquals(emptyList(), err)
    }

    /** The line of a person: open work items, work that remains, working days. */
    private val lone = listOf("7 (from 6 to 19)", "14 (from 9 to 26)", "34 (from 28 to 50) ▲ above capacity")

    /**
     * machine-learning R33: one line for each person, by the alphabet and never by load, the work without assignee last, that of a robot with it.
     * Past stays of 10 days are 7 working days, once each: five are above the 19 working days, Easter Monday left out, and one is not above those of who works half of the time.
     * A blocked work item counts as the others, one that is almost finished for nothing. What could wait are the fewest without which the rest
     * fits, no release first, then the end of "To do", with a link to the form. The page says what its days rest on, and what it does not know.
     */
    @Test
    fun givesTheLoad() = pages(example to open + past(60)) {
        assertEquals(
            listOf(
                listOf("ana", "3", lone[1], "19"), listOf("bo", "5", lone[2], "19"), listOf("Cleo", "1", lone[0], "10"), listOf("Without assignee", "1", lone[0], "–"),
            ), lines(),
        )
        val said = said()
        for (part in listOf(
            "Can what is assigned fit in the next 4 weeks, and if not, what can be taken out? example-group/example-project on gitlab.example.org",
            "learned From 60 past stays in state::doing. Not measured enough here yet. The next 4 weeks", "Measured on 17 public projects, not here yet: 35 of 50 cases",
            "The next 4 weeks, today included: 19 working days",
            "HERMES changes nothing: you decide. bo #5 Work item 5 · no release #2 Work item 2 · no release #4 Work item 4 · no release Where this comes from",
            "Data 60 past stays in state::doing. Public projects count", "What it does not know What was already done on a work item",
        )) assertTrue(part in said, "missing: $part\n$said")
        assertTrue("<a href=\"/work-items/5/edit\"" in html(), html())
    }

    /** product R76: a tracker that gives no days for its work items keeps the load that is learned from its past stays. */
    @Test
    fun keepsTheLoadWithoutTheDates() = pages(example.copy(deliveryTracker = example.deliveryTracker.copy(dates = false)) to open + past(60)) {
        assertEquals(listOf(lone[1], lone[2], lone[0], lone[0]), lines().map { it[2] })
        assertTrue("learned From 60 past stays in state::doing." in said(), said())
    }

    /**
     * machine-learning R33: while the time to leave a state waits for its first training, or was refused, the past stays give the load by a plain count: 10 days each are
     * 7 working days. The page says how many they are, why nothing is learned, and never "learned".
     */
    @Test
    fun countsThePastStays() {
        val reviewed = (1..20).map { Lived(300L + it, it * 7 + 2, "ana", closed = it * 7, state = "state::review") }
        pages(example to open + past(60) + reviewed, trained = false) {
            assertEquals(
                listOf(
                    listOf("ana", "3", "14 (from 14 to 14)", "19"), listOf("bo", "5", "34 (from 34 to 34) ▲ above capacity", "19"),
                    listOf("Cleo", "1", "7 (from 7 to 7)", "10"), listOf("Without assignee", "1", "7 (from 7 to 7)", "–"),
                ), lines(),
            )
            val said = said()
            for (part in listOf("Counted from 60 past stays in state::doing, 20 in state::review. The next 4 weeks", "bo #5 Work item 5", "waits for its first training", "They ended in the last 550 days; those that go on count too")) assertTrue(part in said, "missing: $part\n$said")
            assertFalse("learned " in said || "public projects" in said, said)
        }
        val random = Random(7)
        pages(example to open + past(140) { 1 + (ln(1 - random.nextDouble()) / ln(0.95)).toInt() }) {
            assertTrue(Regex("Counted from \\d+ past stays in state::doing\\. The next 4 weeks").containsMatchIn(said()), said())
            assertTrue("Time until a work item leaves its state: not shown. On your past work items" in said() && "learned " !in said(), said())
            assertTrue(lines().all { "from" in it[2] }, "${lines()}")
        }
    }

    /** machine-learning R33: with fewer than 20 past stays, or no state of development, the page says why there is no figure, keeps the open work items and the days, and says "above capacity" of nobody. */
    @Test
    fun saysWhatItKnowsWithoutTheFigure() {
        val counts = listOf(listOf("ana", "3", "19"), listOf("bo", "5", "19"), listOf("Cleo", "1", "10"), listOf("Without assignee", "1", "–"))
        suspend fun Pages.without(why: String) {
            assertEquals(counts, lines())
            assertTrue("The work that remains is not shown. $why" in said() && "above capacity" !in said() && "Where this comes from" !in said(), said())
        }
        pages(example to open + past(19), trained = false) { without("The time until a work item leaves its state waits for its first training, after a refresh.") }
        pages(example to open) { without("Too few past stays ended in the states where somebody works to say what they last.") }
        val stateless = example.copy(workQueues = example.workQueues!!.copy(stateQueues = example.workQueues!!.stateQueues!!.copy(development = emptyList())))
        pages(stateless to open + past(60)) { without("The profile names no state in workQueues.stateQueues.development.") }
        pages(example to past(60)) { assertTrue("No open work item." in said() && "<table" !in html(), said()) }
    }

    /** machine-learning R34: the load by person is off without its key, with learning on too, and needs learning; the page says what it would show and where to turn it on, and gives no figure. The navigation has it only while it is on. */
    @Test
    fun isOffByDefault() {
        val holds = "This page would show, for each person, the open work items assigned to them"
        pages(example.copy(learning = LearningSettings(enabled = true)) to open + past(60)) {
            assertTrue(holds in said() && "It is off: set learning.load to true in the settings, then restart HERMES. Settings" in said(), said())
            assertFalse("bo" in said().split(' ') || trackers.loadIsOn, said())
        }
        pages(example.copy(learning = LearningSettings(load = true)) to open + past(60)) {
            assertTrue(holds in said() && "learning is off: turn it on on the page Learning" in said(), said())
            // "Features" leads there once the key is set.
            assertTrue(" id=\"load\"" in html(), html())
            assertFalse("bo" in said().split(' ') || trackers.loadIsOn, said())
        }
        val viewers = listOf(false, true).map { on -> Viewer(null, Permission.entries.toSet(), open = true, load = on) }
        assertEquals(listOf(false, true, false), (viewers + viewers.last().copy(shared = true)).map { viewer -> headingsFor(viewer).any { heading -> heading.pages.any { it.first == LOAD_PAGE } } })
    }

    /** machine-learning R34: who a past or an open work item is assigned to changes no figure but the sum of their line. */
    @Test
    fun neverUsesAPersonAsAFactor() {
        var before = ""
        pages(example to open + past(60, by = "ana") { if (it % 2 == 0) 4 else 20 }) { before = html() }
        pages(example to open + past(60, by = "bo") { if (it % 2 == 0) 4 else 20 }) { assertEquals(before, html()) }
        val swapped = open.map { one -> Lived(one.number, one.entered, *one.by.map { mapOf("ana" to "bo", "bo" to "ana")[it] ?: it }.toTypedArray(), release = one.release, state = one.state) }
        pages(example to swapped + past(60)) { assertEquals(listOf(listOf("ana", "5", lone[2], "19"), listOf("bo", "3", lone[1], "19")), lines().take(2)) }
    }

    /** machine-learning R34: the page asks for a right that the reader has not, nor an administrator who was stored before it (roles-permissions R1): their entry is greyed and says which one. No shared view opens it. */
    @Test
    fun asksForItsOwnRight() {
        val store = LocalStore.open(createTempDirectory("load-roles").resolve("hermes.db"), clock)
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Reader" to roles.role(READER, "Reader"), "Load" to roles.role(listOf(Permission.LOAD_READ), "Load"), "Before" to roles.role(Permission.entries - Permission.LOAD_READ, "Before")))
        val share = ShareLink(store, roles).apply { create() }
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    this.share = share
                    load = { true }
                }
                loadPage(listOf(Reached(example, giving(emptySet()), writing(example, store))), store) { LocalDate.parse(TODAY) }
            }
            val client = createClient { followRedirects = false }
            suspend fun status(cookie: String) = client.get("/load") { header(HttpHeaders.Cookie, cookie) }.status
            assertEquals(listOf(HttpStatusCode.OK, HttpStatusCode.Forbidden, HttpStatusCode.OK, HttpStatusCode.Forbidden), listOf("Admin", "Reader", "Load", "Before").map { status("$SESSION_COOKIE=${roles.cookie(it)}") })
            val shared = client.get("/load") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }
            assertEquals(HttpStatusCode.Forbidden, shared.status)
            assertTrue(message("share.refused") in visible(shared.bodyAsText()))
        }
        store.close()
        // This right alone gives no other page: nothing there leads to one that would refuse the reader.
        pages(example to open + past(60), rights = listOf(Permission.LOAD_READ)) {
            val content = html().substringAfter("<main")
            assertTrue("<a href=\"https://tracker.example.org/5\"" in content && "Work item 5" in content, content)
            assertEquals(emptyList(), Regex("href=\"(/[^\"]*)\"").findAll(content.substringBefore("</main>")).map { it.groupValues[1] }.toList())
        }
        val before = createHTML().div { pagesNav("/report", Viewer("Before", Permission.entries.toSet() - Permission.LOAD_READ, open = false, load = true)) }
        assertTrue("title=\"Needs the right: Load by person: read\">Load</span>" in before && "href=\"/load\"" !in before, before)
    }

    /**
     * product R41, R42, R75: in a product, a person whose accounts were joined has one line over every tracker, with the part of each; the smallest share of their accounts counts. What could
     * wait names the tracker. A tracker left out of the part "load" is named and not counted.
     */
    @Test
    fun joinsTheTrackersOfAPerson() {
        fun named(name: String, shares: List<String> = emptyList(), parts: Set<Part> = Part.entries.toSet(), access: Access = Access.WRITE) = example.copy(
            deliveryTracker = example.deliveryTracker.copy(name = name, parts = parts, access = access, apiUrl = "https://$name.example.org/api/v4", project = "group/$name"),
            learning = LearningSettings(enabled = true, load = true, loadShares = shares),
        )
        val app = named("app", listOf("ana-m=0.5")) to listOf(Lived(1, 3, "ana"), Lived(2, 3, "ana", "ana-2"), Lived(3, 3, "sam")) + past(60)
        // HERMES only reads it: its work items have no form.
        val lib = named("lib", access = Access.READ) to listOf(Lived(1, 3, "ana-m"), Lived(2, 3, "sam")) + past(60)
        // Its work items count for nobody, and the page names it.
        val site = named("site", parts = setOf(Part.BACKLOG)) to listOf(Lived(1, 3, "ana"))
        pages(app, lib, site) {
            val (one, other) = trackers.map { it.profile.deliveryTracker.apiUrl }
            for (account in listOf(Account(one, "ana-2"), Account(other, "ana-m"))) store.answerPerson(AnsweredAccounts(Account(one, "ana"), account, same = true, TODAY))
            assertEquals(
                listOf(
                    listOf("ana (ana-2, ana-m)", "3", "app 2 open, 14 days of work · lib 1 open, 7 days of work", "20 (from 15 to 33) ▲ above capacity", "10"),
                    listOf("sam · app", "1", "app 1 open, 7 days of work", "7 (from 6 to 15)", "19"), listOf("sam · lib", "1", "lib 1 open, 7 days of work", "7 (from 6 to 15)", "19"),
                ), lines(),
            )
            assertTrue("Not in this page, by the profile: site." in said() && "site#" !in said(), said())
            val origin = said().substringAfter("Where this comes from")
            for (name in listOf("app", "lib")) assertTrue("Time until a work item leaves its state · $name Method" in origin, origin)
            assertTrue("href=\"/work-items/app/" in html() && "/work-items/lib" !in html() && "<a href=\"https://tracker.example.org/1\"" in html(), html())
            assertTrue(Regex("you decide\\. ana \\(ana-2, ana-m\\) (app|lib)#\\d Work item") in said(), said())
        }
    }

    /** work-queues R43: of a tracker left out of the part "load", what a person took in "To do" counts as the others do, and nothing else; the page then has its past stays, and names it no more as left out. */
    @Test
    fun countsWhatWasTaken() {
        fun named(name: String, parts: Set<Part> = Part.entries.toSet()) = example.copy(deliveryTracker = example.deliveryTracker.copy(name = name, parts = parts, apiUrl = "https://$name.example.org/api/v4", project = "group/$name"))
        val app = named("app") to listOf(Lived(1, 3, "ana")) + past(60)
        val site = named("site", setOf(Part.BACKLOG)) to listOf(Lived(1, 3, "ana"), Lived(2, 3, "ana")) + past(60)
        pages(app, site) {
            assertEquals(listOf("ana", "1", "7 (from 6 to 15)", "19"), lines().single())
            assertTrue("Not in this page, by the profile: site." in said(), said())
            store.take(TakenItem(ItemAddress("https://site.example.org/api/v4", "group/site", 1), "site", "Work item 1", null, TODAY))
            // Nobody said that the two accounts are one person (product R75).
            assertEquals(listOf("app", "site").map { listOf("ana · $it", "1", "$it 1 open, 7 days of work", "7 (from 6 to 15)", "19") }, lines())
            assertFalse("Not in this page" in said(), said())
        }
    }

    /**
     * machine-learning R34: with the load on, every other page and every export of a running HERMES is what it is with the load off, but for the
     * entry of the navigation, its tile on Today, the line of "Features" and the settings themselves.
     */
    @Test
    fun staysOnItsPage() = runBlocking {
        val dir = createTempDirectory("load-launch")
        val server = FakeGitLabServer.start(DemoData.fake(TEST_TOKEN))
        val path = dir.resolve("profile.json")
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/data", "XDG_CONFIG_HOME" to "$dir/config")) + (TOKEN_VARIABLE to TEST_TOKEN)
        fun profile(load: Boolean) = Files.writeString(
            path, text.replace("https://gitlab.example.org/api/v4", server.apiUrl).replace("example-group/example-project", DemoData.PROJECT).trimEnd().dropLast(1) + """, "learning": {"enabled": true, "load": $load}}""",
        )

        /** Every page and export that names nothing, as HERMES serves them once it learned, without what is the page "Load" itself. */
        suspend fun served(load: Boolean, check: suspend (suspend () -> Map<String, String>) -> Unit) {
            profile(load)
            val running = assertIs<Launch.Running>(launch(listOf("--profile", "$path"), env, MemoryKeyring(), {}, err::add) { null }, "$err")
            try {
                HttpClient { install(HttpCookies) }.use { client ->
                    suspend fun page(address: String) = client.get("http://127.0.0.1:${running.port}$address").bodyAsText()
                    withTimeout(60.seconds) {
                        while (running.store.historyReadAt(server.apiUrl, DemoData.PROJECT) == null || "Time until a work item leaves its state: " !in visible(page(TRAINING_PAGE))) delay(100)
                        // Drawn just before the past was read, the signs say so until they are drawn again, up to 10 s later (insights R6): one start would differ from another.
                        while ("Not checked yet: " in page("/insights")) delay(100)
                    }
                    val own = setOf(LOAD_PAGE, "/settings", ADD_TRACKER, "/restart", "/login", "/unlock", "/protect")
                    // A PDF and a workbook hold the hour of their making.
                    val others = running.addresses().filter { it.startsWith("GET /") && '{' !in it }.map { it.removePrefix("GET ") }.filter { it !in own && !it.endsWith(".pdf") && !it.endsWith(".xlsx") } +
                        listOf("/work-items/5/edit", "/milestones/0.2")
                    check { others.associateWith { address -> page(address).replace(Regex("127\\.0\\.0\\.1:\\d+"), "").replace(Regex("\\d\\d:\\d\\d(:\\d\\d)?"), "") } }
                    if (load) assertTrue("id=\"load\"" in page(LOAD_PAGE), page(LOAD_PAGE))
                }
            } finally {
                running.stop()
            }
        }
        try {
            // The first run reads the project and its past, and shows the learned days once; the two others compare what the same base gives.
            served(load = false) { read -> read() }
            var off = emptyMap<String, String>()
            served(load = false) { read -> off = read() }
            served(load = true) { read ->
                val on = read()
                // The navigation, before the content, says "Review" over "Report" and "Load", and Today has a tile for the page.
                fun content(html: String) = html.substringAfter("<main").replace(Regex("<h2>(Report|Review)</h2>"), "").replace(Regex("\\s*<section class=\"card\">\\s*<h3><a href=\"/load\">.*?</section>", RegexOption.DOT_MATCHES_ALL), "")
                assertEquals(listOf("/report"), on.filterValues { "<a href=\"/load\"" in it.substringBefore("<main") }.keys.toList())
                assertTrue("/load#load" in on.getValue("/features") && "/load#load" !in off.getValue("/features"))
                for ((address, html) in on - "/features") {
                    val (was, now) = listOf(off.getValue(address), html).map { content(it).lines() }
                    assertEquals(was - now.toSet(), now - was.toSet(), address)
                    assertEquals(was, now, address)
                }
            }
        } finally {
            server.stop()
        }
        assertEquals(emptyList(), err)
    }
}