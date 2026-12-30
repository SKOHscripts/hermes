package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import java.io.File
import java.lang.module.ModuleDescriptor.Version
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What HERMES 1.3.0 had, the version of these tests: what a later one brings is no news of theirs. */
private val CATALOGUE = FEATURES.filter { feature -> feature.since.let { it == null || Version.parse(it) <= Version.parse("1.3.0") } }

class TipsTest {
    private val folder = createTempDirectory("tips-test")
    private val store = LocalStore.open(folder.resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val api = profile.deliveryTracker.apiUrl
    private val project = profile.deliveryTracker.project
    private val links = LinkStore(store, profile.deliveryTracker)
    private var today = LocalDate.of(2026, 12, 27)

    /** The tour was answered long ago, on this version. */
    @BeforeTest
    fun answeredTheTour() = answers("""{"step":"over","day":"2026-01-01","seen":"1.3.0"}""")

    @AfterTest
    fun close() = store.close()

    private fun answers(json: String, role: String = "") = store.saveSetting("", "", "guide:$role", json)

    private fun guided(
        version: String = "1.3.0", features: List<Feature> = CATALOGUE, byDefault: Boolean = true, forced: Boolean = false, profile: Profile = this.profile,
        trackers: List<Reached> = listOf(Reached(profile, InMemoryTracker(emptyList()), DryRun(store, profile.deliveryTracker, forced, byDefault))), test: suspend (HttpClient) -> Unit,
    ) = testApplication {
        application {
            val notice = Notice()
            val tips = Tips(store, profile, trackers, links, { installation() }, { today }, version, features)
            val tour = Tour(store, { installation() }) { today }
            install(RoleGate) {
                roles = this@TipsTest.roles
                share = ShareLink(store, this@TipsTest.roles)
                this.tour = tour
            }
            homePage({ installation() }, notice, tour = tour, tips = tips)
            featuresPage(notice, tips) { installation() }
            tipsRoute(tips, notice)
        }
        test(createClient { followRedirects = false })
    }

    /** The trackers of a product, the first out of the releases and of the queues. */
    private fun several(byDefault: Boolean = false) = listOf("site" to setOf(Part.BACKLOG), "app" to Part.entries.toSet(), "lib" to Part.entries.toSet()).map { (name, parts) ->
        val own = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name", parts = parts))
        Reached(own, InMemoryTracker(emptyList()), DryRun(store, own.deliveryTracker, forced = false, byDefault), name = name)
    }

    private suspend fun HttpClient.open(address: String, cookie: String? = null): String = get(address) { cookie?.let { header(HttpHeaders.Cookie, it) } }.bodyAsText()

    /** What the card of the tip says, its title first; `null` without one. */
    private fun card(html: String): String? = Regex("<section class=\"card state\" aria-labelledby=\"tip\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).find(html)?.let { visible(unlinked(it.groupValues[1])) }

    private suspend fun HttpClient.tip(cookie: String? = null): String? = card(open("/", cookie))

    private suspend fun HttpClient.send(vararg fields: Pair<String, String>): String {
        val answer = submitForm("/features/tips", parameters { fields.forEach { (name, value) -> append(name, value) } })
        assertEquals(HttpStatusCode.SeeOther, answer.status)
        return answer.headers[HttpHeaders.Location]!!
    }

    private suspend fun HttpClient.answer(tip: String, answer: String) = send("tip" to tip, "answer" to answer)

    private fun item(number: Long, milestone: String? = null, closedAt: String? = null, labels: List<String> = emptyList()) = WorkItem(
        number, "Item $number", if (closedAt == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/i/$number",
        labels = labels, milestone = milestone, closedAt = closedAt,
    )

    private fun cache(items: List<WorkItem>, milestones: List<Milestone> = emptyList()) = store.replaceProjectCache(api, project, items, milestones)

    /** [count] synchronisations, one after the other, each holding writes back. */
    private fun heldRuns(count: Int, from: Int = 1, of: String = project) = store.addHistory(
        api, of,
        (from until from + count).map { HistoryEntry("2026-12-%02dT08:00:00Z".format(it), "2026-12-%02dT08:00:00Z".format(it), "sync", Outcome.INFO, message("held.note", 2)) },
    )

    /** A closed release of [count] work items, the last closed on [day]. */
    private fun released(count: Int = 3, day: String = "2026-12-20") = cache(
        (1L..count).map { item(it, "2.0.0", "${day}T10:00:00Z") }, listOf(Milestone(1, "2.0.0", open = false)),
    )

    private fun unrated(count: Int, rated: Int = 0) = runBlocking {
        links.change { (1L..count + rated).map { RequestLink(it, listOf(it), status = "New", reviews = if (it > count) mapOf("bo" to Review(2)) else mapOf("amy" to Review(1))) } }
    }

    /** [count] open work items ready to start, shared between two themes: "To do" shows 10 of them. */
    private fun waiting(count: Int) = cache((1L..count).map { item(it, labels = listOf("state::ready", "theme:${if (it % 2 == 0L) "a" else "b"}", "priority::1")) })

    private val note = "Draft a release note from work items \"2.0.0\" ended with 3 work items delivered: a release note can be drafted from them. Show me Later Do not show again"

    /** feature-guide R15: the home page alone shows a tip. */
    @Test
    fun onlyTheHomePageShowsATip() {
        released()
        guided { client ->
            assertTrue(client.tip() != null)
            assertNull(card(client.open("/features")))
        }
    }

    /** feature-guide R16: each tip shows with its figure when its sign holds, not just under it, nor once its feature was used. */
    @Test
    fun everyTipHasASignAndAProof() {
        fun forget() {
            cache(emptyList())
            store.saveSetting(api, project, "links", "[]")
        }
        heldRuns(3)
        // Forced by the command line, or a dry run that a demo starts without, the mode gives no tip.
        guided(forced = true) { assertNull(it.tip()) }
        guided(byDefault = false) { assertNull(it.tip()) }
        store.addHistory(api, project, listOf(HistoryEntry("2026-12-09T08:00:00Z", "2026-12-09T08:00:00Z", "sync", Outcome.OK, "Sent.")))
        guided { client ->
            suspend fun says(expected: String?, given: String) {
                val card = client.tip()
                if (expected == null) assertNull(card, given) else assertTrue(card != null && expected in card, "$given: $card")
            }
            heldRuns(2, from = 10)
            says(null, "two runs")
            heldRuns(1, from = 12)
            says("held back the writes of the last 3 synchronisations", "three runs")
            store.saveSetting(api, project, "dryRun", "on")
            says(null, "a choice of the dry run")
            store.saveSetting(api, project, "dryRun", "off")

            released(2)
            says(null, "two work items")
            released(day = "2026-12-12")
            says(null, "15 days ago")
            released(day = "2026-12-13")
            says("\"2.0.0\" ended with 3 work items delivered", "14 days ago")
            store.createReleaseNote(api, project, ReleaseNote(listOf(1), "Draft", emptyList()))
            says(null, "a draft")
            forget()

            unrated(4, rated = 3)
            says(null, "four requests")
            unrated(5)
            says("5 requests wait for the rating of other stakeholders", "five requests")
            store.saveSetting(api, project, IMPORTED_AT, "2026-12-01T00:00:00Z")
            says(null, "a workbook imported")
            forget()

            waiting(29)
            says(null, "19 lines left out")
            waiting(30)
            says("\"To do\" leaves out 20 lines", "20 lines left out")
            store.saveSetting(api, project, "toDo.initiatives", """[{"name":"One","themes":["a"],"weight":1}]""")
            says(null, "initiatives")
        }
        // "To do" has a queue without the description of the workflow (work-queues R23).
        store.saveSetting(api, project, "toDo.initiatives", "[]")
        guided(profile = profile.copy(dependencies = DependencySettings(themes = profile.dependencies!!.themes), workQueues = null)) { client ->
            assertTrue("\"To do\" leaves out 20 lines" in client.tip().orEmpty())
        }
    }

    /** feature-guide R16: with several trackers, the tip of the release note names the first one that finished a release, without the one that takes no part in them; a draft of any of them shows that the feature was used. */
    @Test
    fun namesTheTrackerOfTheRelease() {
        val trackers = several()
        fun released(name: String, count: Long) = store.replaceProjectCache(api, "group/$name", (1L..count).map { item(it, "2.0.0", "2026-12-20T10:00:00Z") }, listOf(Milestone(1, "2.0.0", open = false)))
        fun draft(name: String) = store.createReleaseNote(api, "group/$name", ReleaseNote(listOf(1), "Draft", emptyList()))
        guided(profile = trackers.first().profile, trackers = trackers) { client ->
            released("site", 5)
            released("app", 2)
            assertNull(client.tip())
            released("lib", 3)
            assertEquals(note.replace("\"2.0.0\"", "lib: \"2.0.0\""), client.tip())
            released("app", 4)
            assertEquals(note.replace("\"2.0.0\"", "app: \"2.0.0\"").replace("3 work items", "4 work items"), client.tip())
            draft("site")
            assertTrue(client.tip() != null)
            draft("lib")
            assertNull(client.tip())
        }
    }

    /** product R51: with several trackers, the tip of the initiatives counts the queues of each, those that "To do" covers, names the first that leaves out enough lines, and is over once one of them has initiatives. */
    @Test
    fun readsTheQueuesOfEachTracker() {
        val trackers = several()
        fun waiting(name: String, count: Int) = store.replaceProjectCache(api, "group/$name", (1L..count).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "", labels = listOf("state::ready", if (it % 2 == 0L) "theme:a" else "theme:b")) }, emptyList())
        guided(profile = trackers[1].profile, trackers = trackers) { client ->
            waiting("site", 40)
            waiting("app", 12)
            assertNull(client.tip())
            waiting("lib", 30)
            assertTrue("lib: \"To do\" leaves out 20 lines" in client.tip().orEmpty(), client.tip())
            store.saveSetting(api, "group/app", "toDo.initiatives", """[{"name":"One","themes":["a"],"weight":1}]""")
            assertNull(client.tip())
        }
    }

    /** feature-guide R16: while the linked requests are read one at a time, a tip says how many there are and what the history of their tracker brings; none before the first link, nor once HERMES reads it whole. */
    @Test
    fun saysWhatTheHistoryOfTheRequestsBrings() {
        val features = CATALOGUE + FEATURES.single { it.id == "followed-requests" }
        answers("""{"step":"over","day":"2026-01-01","seen":"1.5.0"}""")
        guided("1.5.0", features) { client ->
            assertNull(client.tip())
            unrated(1)
            assertEquals("Follow the Redmine of another team HERMES knows 1 request of this tracker", client.tip()?.substringBefore(","))
            unrated(3)
            val tip = client.tip()
            assertTrue(tip != null && "HERMES knows 3 requests of this tracker, those that you linked. Tick \"History\" and it reads them all" in tip, tip)
        }
        val own = profile.deliveryTracker
        val whole = profile.copy(deliveryTracker = own.copy(name = "desk", project = "desk", followed = true))
        val trackers = listOf(profile, whole).map { one -> Reached(one, InMemoryTracker(emptyList()), DryRun(store, one.deliveryTracker, forced = false, byDefault = false)) }
        guided("1.5.0", features, trackers = trackers) { client -> assertNull(client.tip()) }
        guided("1.5.0", features) { client ->
            assertEquals("/settings#trackers", client.answer("followed-requests", "show"))
            today = today.plusDays(40)
            assertNull(client.tip())
        }
    }

    /** feature-guide R16: with learning off, a project with an open release and at least five delivered ones known to the base gets the tip of the learned figures, which leads to its switch; learning on ends it. */
    @Test
    fun namesWhatLearningWouldAdd() {
        fun done(release: Int, week: Long) = item(100L * release + week, "0.$release", "${today.minusWeeks(10 * release + week)}T10:00:00Z").copy(createdAt = "2020-01-01T10:00:00Z")
        val open = Milestone(9, "1.0", open = true)
        openRecord(profile, folder, {})!!.use { record ->
            fun reads(releases: Int) = runBlocking {
                refreshCache(InMemoryTracker((1..releases).flatMap { release -> (0L..9L).map { done(release, it) } }, listOf(open)), store, profile.deliveryTracker, profile.tracking(null), record)
                record.replay().join()
            }
            val trackers = listOf(Reached(profile, InMemoryTracker(emptyList()), DryRun(store, profile.deliveryTracker, forced = false, byDefault = false), record))
            answers("""{"step":"over","day":"2026-01-01","seen":"1.4.0"}""")
            guided("1.4.0", CATALOGUE + FEATURES.single { it.id == "learning" }, trackers = trackers) { client ->
                reads(4)
                assertNull(client.tip())
                reads(5)
                assertEquals("Learn from your past releases HERMES knows 5 past releases of this project: it can learn from them how many work items will still be added to the next ones. Show me Later Do not show again", client.tip())
                record.learn(true)!!.join()
                assertNull(client.tip())
                record.learn(false)
                store.replaceProjectCache(api, project, emptyList(), listOf(open.copy(open = false)))
                assertNull(client.tip())
                store.replaceProjectCache(api, project, emptyList(), listOf(open))
                assertEquals("/learning#switch", client.answer("learning", "show"))
            }
        }
    }

    /** product R51: with several trackers, the tip of the dry run leads to the card of the tracker that it names. */
    @Test
    fun leadsToTheDryRunOfItsTracker() = several(byDefault = true).let { trackers ->
        guided(profile = trackers.first().profile, trackers = trackers) { client ->
            heldRuns(10, of = "group/lib")
            assertTrue("lib: " in client.tip().orEmpty(), client.tip())
            assertEquals("/sync#dry-run-lib", client.answer("dry-run", "show"))
        }
    }

    /** feature-guide R17: "Show me" opens the place of the feature for good, "Later" brings the tip back after 4 weeks, "Do not show again" ends it and says where all of them are turned off. */
    @Test
    fun answersATip() {
        released(day = "2026-12-27")
        guided { client ->
            assertEquals(note, client.tip())
            assertEquals("/", client.answer("release-note", "later"))
            today = today.plusDays(27)
            released(day = "2027-01-20")
            assertNull(client.tip())
            today = today.plusDays(1)
            assertEquals(note, client.tip())
            assertEquals("/release-notes", client.answer("release-note", "show"))
            today = today.plusDays(10)
            released(day = "$today")
            assertNull(client.tip())

            answeredTheTour()
            assertEquals("/", client.answer("release-note", "over"))
            assertEquals("The page \"Features\" can turn all the tips off.", noticeOf(client.open("/"))?.let(::visible))
            today = today.plusDays(10)
            released(day = "$today")
            assertNull(client.tip())
        }
    }

    /** feature-guide R18: the first tip waits 7 days after the tour, each other one 7 days after the last answer; none shows while the tour waits, and a form then changes nothing. */
    @Test
    fun waitsBetweenTwoTips() {
        released()
        unrated(5)
        answers("""{"step":"over","day":"2026-12-21","seen":"1.3.0"}""")
        guided { client ->
            assertNull(client.tip())
            today = today.plusDays(1)
            assertEquals(note, client.tip())
            client.answer("release-note", "over")
            today = today.plusDays(6)
            assertNull(client.tip())
            today = today.plusDays(1)
            assertTrue(client.tip()!!.startsWith("Collect the ratings"), client.tip())

            val before = """{"step":"to-do","day":"2026-12-01"}"""
            answers(before)
            assertNull(client.tip())
            client.answer("release-note", "show")
            client.answer("unknown", "show")
            assertEquals(before, store.setting("", "", "guide:"))
        }
    }

    /** feature-guide R18: a tip that nobody answers stays while its sign holds; one that stands before it comes first. */
    @Test
    fun staysUntilItIsAnswered() {
        unrated(5)
        guided { client ->
            val first = client.tip()
            assertTrue(first!!.startsWith("Collect the ratings"), first)
            today = today.plusDays(60)
            assertEquals(first, client.tip())
            released(day = "$today")
            assertTrue(client.tip()!!.startsWith("Draft a release note"), client.tip())
            unrated(0)
            released(day = "2026-01-01")
            assertNull(client.tip())
        }
    }

    private val whole = "New in HERMES 1.3.0 "

    /** feature-guide R19: what came after the version that the role has seen and that it may use, three names at most; nothing for who never answered the tour, nor for who first answered it on this version. */
    @Test
    fun namesWhatCameSinceTheVersionSeen() {
        answers("""{"step":"over","day":"2026-01-01","seen":"1.0.0"}""")
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin-password"), "reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
        for (role in listOf("Admin", "reader")) answers("""{"step":"over","day":"2026-01-01","seen":"1.0.0"}""", role)
        val (admin, reader) = listOf("Admin", "reader").map { "$SESSION_COOKIE=${roles.cookie(it)}" }
        guided { client ->
            val brought = CATALOGUE.filter { it.since != null && Need.SEVERAL_TRACKERS !in it.needs }
            val names = brought.take(3).joinToString(", ") { it.name }
            val more = if (brought.size > 3) ", and ${brought.size - 3} more" else ""
            assertEquals("${whole}$names$more Show me Later Do not show again", client.tip(admin))
            val read = client.tip(reader)
            assertTrue(read!!.startsWith(whole) && "Edit" !in read && "Close" !in read, read)
        }
        // A skipped version: both, under the latest.
        val two = CATALOGUE.filter { it.since != null } + Feature("demo", command = "hermes --demo", since = "1.3.0")
        guided(features = two) { assertTrue(it.tip(admin)!!.startsWith("New in HERMES 1.3.0 ")) }
        for (seen in listOf("""{"step":"over","day":"2026-01-01","seen":"1.3.0"}""", """{"step":"over","day":"2026-01-01"}""")) {
            answers(seen, "Admin")
            guided(features = two) { assertNull(it.tip(admin), seen) }
        }
        // Answered on 1.1.0, then 1.3.0 is installed: 7 days later.
        answers("""{"step":"over","day":"2026-12-21","seen":"1.1.0"}""", "Admin")
        guided(features = two) {
            assertNull(it.tip(admin))
            today = today.plusDays(1)
            assertTrue(it.tip(admin)!!.startsWith("New in HERMES 1.3.0 "))
        }
    }

    /** feature-guide R19: after "Show me" or "Do not show again", the next version that brings something is announced; after "Later", the same tip comes back. */
    @Test
    fun announcesTheNextVersion() {
        fun feature(version: String) = Feature("demo", command = "hermes --demo", since = version)
        for (answer in listOf("show", "later", "over")) {
            answers("""{"step":"over","day":"2026-01-01","seen":"1.0.0"}""")
            guided(version = "1.1.0", features = listOf(feature("1.1.0"))) { client ->
                val first = client.tip()!!
                assertEquals(if (answer == "show") "/features?since=1.1.0" else "/", client.answer("new", answer))
                today = today.plusDays(28)
                assertEquals(first.takeIf { answer == "later" }, client.tip(), answer)
            }
            guided(features = listOf(feature("1.1.0"), feature("1.2.0"))) { client ->
                today = today.plusDays(7)
                assertTrue(client.tip()!!.startsWith("New in HERMES 1.2.0"), answer)
                assertEquals(if (answer == "later") "/features?since=1.1.0" else "/features?since=1.2.0", client.answer("new", "show"))
            }
        }
    }

    /** feature-guide R20: "Turn the tips off" on the page "Features" stops them; turned on again, they keep none of the answers given before. */
    @Test
    fun turnsTheTipsOff() {
        released()
        guided { client ->
            assertTrue("Turn the tips off" in client.open("/features"))
            client.answer("release-note", "over")
            assertEquals("/features", client.send("tips" to "off"))
            today = today.plusDays(8)
            released(day = "$today")
            assertNull(client.tip())
            assertTrue("Turn the tips on" in client.open("/features"))
            client.send("tips" to "on")
            assertEquals(note, client.tip())
        }
    }
}
