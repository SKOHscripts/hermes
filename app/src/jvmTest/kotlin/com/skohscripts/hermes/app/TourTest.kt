package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.html.h1
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class TourTest {
    private val folder = createTempDirectory("tour-test")
    private var store = LocalStore.open(folder.resolve("hermes.db"))
    private var roles = RoleStore(store, rounds = 1000)
    private var today = LocalDate.of(2026, 12, 27)

    @AfterTest
    fun close() = store.close()

    /** The home page and the table of an installation that stands [here], with the tour; of the other pages, their title and what the last action said. [reads] says whether HERMES reads by itself. */
    private fun guided(here: () -> Here = { installation() }, reads: () -> Boolean = { false }, test: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val notice = Notice()
            val tour = Tour(store, { here() }) { today }
            install(RoleGate) {
                roles = this@TourTest.roles
                share = ShareLink(store, this@TourTest.roles)
                this.tour = tour
                reading = { reads() }
            }
            homePage({ here() }, notice, tour = tour)
            featuresPage(notice) { here() }
            tourRoute(tour, notice)
            routing {
                for (step in STEPS.dropLast(1)) get(step.page) {
                    call.respondHtml {
                        page(step.page, call.viewer) {
                            h1 { +step.name }
                            lastNotice(notice.take())
                        }
                    }
                }
            }
        }
        test(client)
    }

    private suspend fun HttpClient.open(address: String, cookie: String? = null): String = get(address) { cookie?.let { header(HttpHeaders.Cookie, it) } }.bodyAsText()

    /** Presses [button] of the tour on a page, as a browser sends its form: the address that it opens. */
    private suspend fun HttpClient.press(html: String, button: String, cookie: String? = null): String {
        val form = Regex("<form action=\"/features/tour\" method=\"post\">(.*?)</form>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.firstOrNull { ">$button</button>" in it }
        assertTrue(form != null, "no $button\n$html")
        // As a browser does, the hidden fields of the form, then the button that was pressed.
        val hidden = Regex("<input (?=[^>]*type=\"hidden\")(?=[^>]*name=\"([^\"]*)\")[^>]*value=\"([^\"]*)\"").findAll(form).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val step = Regex("<button (?=[^>]*name=\"step\")[^>]*value=\"([^\"]*)\"[^>]*>${Regex.escape(button)}</button>").find(form)!!.groupValues[1]
        val answer = send(cookie, *hidden.toTypedArray(), "step" to step)
        assertEquals(HttpStatusCode.SeeOther, answer.status)
        return answer.headers[HttpHeaders.Location]!!
    }

    private suspend fun HttpClient.send(cookie: String?, vararg fields: Pair<String, String>): HttpResponse =
        submitForm("/features/tour", parameters { fields.forEach { (name, value) -> append(name, value) } }) { cookie?.let { header(HttpHeaders.Cookie, it) } }

    /** What the card of the tour says on a page, the names of its buttons last; `null` without one. */
    private fun card(html: String): String? = Regex("<section class=\"card state\" aria-labelledby=\"tour\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        .also { assertTrue(it.size <= 1, html) }.firstOrNull()?.let { visible(it.groupValues[1]) }

    /** Takes the tour from the home page to its last step, by "Next": the page of each step. */
    private suspend fun HttpClient.walk(cookie: String? = null): List<String> {
        val pages = mutableListOf(press(open("/", cookie), "Take the tour", cookie))
        while (true) {
            val html = open(pages.last(), cookie)
            pages += press(html, Regex(">(Next: [^<]*)</button>").find(html)?.groupValues?.get(1) ?: return pages, cookie)
        }
    }

    /** Signs in roles with these rights; the cookie of each. */
    private fun signedIn(vararg rights: Pair<String, Collection<Permission>>): List<String> {
        roles.save(rights.associate { (name, permissions) -> name to roles.role(permissions, "$name-password") })
        return rights.map { (name, _) -> "$SESSION_COOKIE=${roles.cookie(name)}" }
    }

    private val offer = "Guided tour 7 short steps, each on its page, say what HERMES does and where. Take the tour No thanks"
    private val over = "The page \"Features\" can start the tour at any time."

    /** feature-guide R10: the home page offers the tour until it is answered, and says how many steps it has; the page "Features" starts it at any time. Neither does for a role whose tour would have one step. */
    @Test
    fun offersTheTourUntilItIsAnswered() = guided { client ->
        // Opening a page answers nothing.
        repeat(2) { assertEquals(offer, card(client.open("/"))) }
        assertNull(store.setting("", "", "guide:"))
        assertEquals("/", client.press(client.open("/"), "No thanks"))
        assertNull(card(client.open("/")))
        assertEquals("/work-items", client.press(client.open("/features"), "Take the tour"))
        assertEquals("/work-items", client.press(client.open("/features"), "Take the tour"))

        val (_, notes) = signedIn("Admin" to Permission.entries, "notes" to listOf(Permission.RELEASE_NOTES_READ))
        assertNull(card(client.open("/", notes)))
        assertFalse("Take the tour" in client.open("/features", notes))
    }

    /** feature-guide R14: "No thanks", "Quit the tour" and "Finish" end the tour. The page where the button was says once that "Features" starts it again, and no page shows it any more, the next day neither. */
    @Test
    fun isOverForGood() = guided { client ->
        suspend fun ends(page: String, button: String) {
            assertEquals(page, client.press(client.open(page), button))
            assertEquals(over, noticeOf(client.open(page))?.let(::visible), "$button on $page")
            repeat(2) {
                for (address in listOf("/") + STEPS.map { it.page }) client.open(address).let { html -> assertNull(card(html) ?: noticeOf(html), "$button on $page, then $address") }
                today = today.plusDays(1)
            }
        }
        ends("/", "No thanks")
        client.press(client.open("/features"), "Take the tour")
        client.press(client.open("/work-items"), "Next: To do")
        ends("/to-do", "Quit the tour")
        // The home page, where the tour waits, ends it too.
        client.press(client.open("/features"), "Take the tour")
        ends("/", "Quit the tour")
        store.saveSetting("", "", "guide:", "")
        client.walk()
        ends("/features", "Finish")
    }

    /** feature-guide R14: a tour left at a step waits on the home page, which continues it or quits it; the page of the step shows its card on the day of the last move only. */
    @Test
    fun waitsAtItsStepTheNextDay() = guided { client ->
        client.press(client.open("/"), "Take the tour")
        client.press(client.open("/work-items"), "Next: To do")
        client.press(client.open("/to-do"), "Next: Releases")
        val waits = "Guided tour The tour waits at step 3 of 7. Continue the tour Quit the tour"
        val step = card(client.open("/milestones"))
        assertTrue(step!!.startsWith("Guided tour, step 3 of 7 "), step)
        assertEquals(waits, card(client.open("/")))
        today = today.plusDays(1)
        assertNull(card(client.open("/milestones")))
        assertEquals(waits, card(client.open("/")))
        assertEquals("/milestones", client.press(client.open("/"), "Continue the tour"))
        assertEquals(step, card(client.open("/milestones")))
    }

    /**
     * feature-guide R11: the tour has the steps whose feature is available, and counts no other: without a request tracker, on trackers that
     * HERMES only reads, for a role that may do less. A step that is no longer available leaves its place to the next one.
     */
    @Test
    fun leavesOutTheStepsThatAreNotAvailable() {
        val example = parseProfile(File("../profiles/example.json").readText())
        val all = STEPS.map { it.page }
        var here = installation(example.copy(requestTracker = null))
        guided({ here }) { client ->
            suspend fun walked(left: List<String>, cookie: String? = null) {
                assertTrue(card(client.open("/", cookie))!!.startsWith("Guided tour ${left.size} short steps"), "$left")
                assertEquals(left, client.walk(cookie))
            }
            walked(all - "/links")
            // Answers that cannot be read count as none.
            store.saveSetting("", "", "guide:", "not JSON")
            here = installation(tracker = giving(Capability.entries.toSet() - Capability.WRITES), requests = null)
            walked(all - "/sync")

            here = installation()
            client.press(client.open("/features"), "Take the tour")
            for (step in listOf("To do", "Releases", "Links")) client.press(client.open("/"), "Continue the tour").let { client.press(client.open(it), "Next: $step") }
            assertTrue("step 4 of 7" in card(client.open("/links"))!!)
            here = installation(example.copy(requestTracker = null))
            assertTrue("waits at step 4 of 6." in card(client.open("/"))!!)
            assertEquals("/sync", client.press(client.open("/"), "Continue the tour"))

            val (_, reader) = signedIn("Admin" to Permission.entries, "reader" to listOf(Permission.DELIVERY_READ))
            here = installation()
            walked(all - "/links" - "/sync", reader)
        }
    }

    /** Runs [check] on HERMES started with [args], by a browser that follows no redirection. */
    private suspend fun started(vararg args: String, check: suspend (HttpClient) -> Unit) {
        val env = inClear(mapOf("XDG_DATA_HOME" to "$folder/data", "XDG_CONFIG_HOME" to "$folder/config", TOKEN_VARIABLE to TEST_TOKEN))
        val err = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(args.toList(), env, MemoryKeyring(), {}, err::add, invented = ::smallProject) { null }, "$err")
        try {
            HttpClient().config {
                followRedirects = false
                defaultRequest { url("http://127.0.0.1:${running.port}") }
            }.use { check(it) }
        } finally {
            running.stop()
        }
    }

    /**
     * feature-guide R12, R14: on each page of the tour, above its title, the card of its step: where it is in the tour, its text, "Previous" but
     * on the first step, "Next" with the name of the page that it opens, or "Finish" on the last one, and "Quit the tour", which leaves the
     * person on the page, where HERMES says how to start it again. The other pages show nothing of the tour.
     */
    @Test
    fun followsTheStepsFromPageToPage() = runTest(timeout = 2.minutes) {
        started("--demo") { client ->
            assertEquals("/work-items", client.press(client.open("/"), "Take the tour"))
            for ((index, step) in STEPS.withIndex()) {
                val html = client.open(step.page)
                val next = STEPS.getOrNull(index + 1)
                val buttons = listOfNotNull("Previous".takeIf { index > 0 }, if (next != null) "Next: ${next.name}" else "Finish", "Quit the tour")
                assertEquals("Guided tour, step ${index + 1} of 7 ${step.text} ${buttons.joinToString(" ")}", card(html))
                assertTrue(html.indexOf("<main") < html.indexOf("aria-labelledby=\"tour\"") && html.indexOf("aria-labelledby=\"tour\"") < html.indexOf("<h1"), step.id)
                for (address in (STEPS.map { it.page } + PAGES.map { it.first }).toSet() - step.page - "/") assertNull(card(client.open(address)), "${step.id} $address")
                if (index > 0) {
                    assertEquals(STEPS[index - 1].page, client.press(html, "Previous"))
                    assertEquals(step.page, client.press(client.open(STEPS[index - 1].page), "Next: ${step.name}"))
                }
                assertEquals(step.page, client.press(html, "Quit the tour"))
                assertEquals(over, noticeOf(client.open(step.page))?.let(::visible), step.id)
                if (next != null) assertEquals(next.page, client.press(html, "Next: ${next.name}"))
            }
        }
    }

    /** feature-guide R13: while HERMES reads the project by itself for the first time, each step starts by saying that the pages fill, but that of "Work items", which says it in its own words; then no step says it. */
    @Test
    fun saysThatThePagesFillByThemselves() {
        var reads = true
        guided({ installation(neverRead = reads) }, { reads }) { client ->
            val filling = "HERMES is reading the project by itself: the pages show what it read once it has finished. "
            for ((index, page) in client.walk().withIndex()) {
                client.send(null, "step" to headingAnchor(page))
                val said = card(client.open(page))!!
                assertTrue(said.startsWith("Guided tour, step ${index + 1} of 7 ${if (page == "/work-items") "" else filling}${STEPS[index].text} "), said)
            }
            reads = false
            assertTrue(card(client.open("/features"))!!.startsWith("Guided tour, step 7 of 7 ${STEPS.last().text} "))
        }
    }

    /** feature-guide R13: while the project was never read and HERMES does not read it by itself, each step starts by saying what does, which "Features" does not say twice; once it was read, the same step shows without it. */
    @Test
    fun saysThatNothingWasReadUntilTheRefresh() = runTest(timeout = 2.minutes) {
        val gitLab = FakeGitLabServer.start(DemoData.fake(TEST_TOKEN))
        val profile = folder.resolve("profile.json").apply { writeText("""{"name": "bare", "deliveryTracker": {"provider": "gitlab", "apiUrl": "${gitLab.apiUrl}", "project": "${DemoData.PROJECT}", "refreshAfterHours": 0}}""") }
        val nothing = "Nothing was read yet: \"Refresh\", on the page \"Work items\", reads the project and changes nothing in it. Work items "
        try {
            started("--profile", "$profile") { client ->
                val pages = client.walk()
                assertEquals(listOf("/work-items", "/to-do", "/milestones", "/sync", "/report", "/features"), pages)
                for ((index, page) in pages.withIndex()) {
                    client.send(null, "step" to headingAnchor(page))
                    val html = client.open(page)
                    val step = STEPS.single { it.page == page }
                    assertTrue(card(html)!!.startsWith("Guided tour, step ${index + 1} of 6 $nothing${step.text} "), card(html))
                    assertEquals(1, Regex(Regex.escape(nothing)).findAll(visible(html)).count(), page)
                }
                client.send(null, "step" to "work-items")
                client.submitForm("/refresh?back=/work-items")
                assertTrue(card(client.open("/work-items"))!!.startsWith("Guided tour, step 1 of 6 ${STEPS.first().text} "))
            }
        } finally {
            gitLab.stop()
        }
    }

    /** feature-guide R12: a form with a step that HERMES does not have changes nothing and opens the home page; one from another site is refused. */
    @Test
    fun leavesTheTourAloneForAFormOutOfDate() = guided { client ->
        client.press(client.open("/"), "Take the tour")
        val kept = store.setting("", "", "guide:")
        for (fields in listOf(emptyArray(), arrayOf("step" to "gone"), arrayOf("step" to ""))) assertEquals("/", client.send(null, *fields).headers[HttpHeaders.Location], fields.contentToString())
        val elsewhere = client.submitForm("/features/tour", parameters { append("step", "over") }) { header(HttpHeaders.Origin, "https://example.org") }
        assertEquals(HttpStatusCode.Forbidden, elsewhere.status)
        assertEquals(kept, store.setting("", "", "guide:"))
    }

    /** feature-guide R21: each role has its own answers, which a restart keeps; a role created again under the same name finds them. */
    @Test
    fun keepsTheAnswersOfEachRole() {
        val (admin, reader) = signedIn("Admin" to Permission.entries, "reader" to listOf(Permission.DELIVERY_READ))
        guided { client ->
            client.press(client.open("/", admin), "No thanks", admin)
            assertNull(card(client.open("/", admin)))
            assertTrue("5 short steps" in card(client.open("/", reader))!!)
            client.press(client.open("/", reader), "Take the tour", reader)
        }
        store.close()
        store = LocalStore.open(folder.resolve("hermes.db"))
        roles = RoleStore(store, rounds = 1000)
        val (again, other) = signedIn("reader" to listOf(Permission.DELIVERY_READ), "other" to listOf(Permission.DELIVERY_READ), "Admin" to Permission.entries)
        guided { client ->
            assertTrue("waits at step 1 of 5." in card(client.open("/", again))!!)
            assertTrue("5 short steps" in card(client.open("/", other))!!)
            assertNull(card(client.open("/", "$SESSION_COOKIE=${roles.cookie("Admin")}")))
        }
    }

    /** feature-guide R21: the answers keep the version of HERMES that the role answered first, which another tour does not change, and what HERMES does not know. */
    @Test
    fun keepsTheVersionOfTheFirstAnswer() = guided { client ->
        fun kept() = Json.parseToJsonElement(store.setting("", "", "guide:")!!).jsonObject.mapValues { "${it.value}" }
        client.press(client.open("/"), "Take the tour")
        assertEquals(mapOf("step" to "\"work-items\"", "day" to "\"2026-12-27\"", "seen" to "\"${HermesBuild.VERSION}\""), kept())
        store.saveSetting("", "", "guide:", """{"step":"over","day":"2026-12-01","seen":"1.0.0","tips":false}""")
        client.press(client.open("/features"), "Take the tour")
        assertEquals(mapOf("step" to "\"work-items\"", "day" to "\"2026-12-27\"", "seen" to "\"1.0.0\"", "tips" to "false"), kept())
    }

    /** feature-guide R21: the first administrator takes over what the open application answered, and nobody else does; an administrator created again keeps its own answers. */
    @Test
    fun theFirstAdministratorTakesTheAnswersOver() = guided { client ->
        client.press(client.open("/"), "Take the tour")
        client.press(client.open("/work-items"), "Next: To do")
        val (admin, second) = signedIn("Admin" to Permission.entries, "second" to Permission.entries)
        assertTrue("waits at step 2 of 7." in card(client.open("/", admin))!!)
        assertEquals(offer, card(client.open("/", second)))

        client.press(client.open("/", admin), "Quit the tour", admin)
        roles.save(emptyMap())
        assertTrue("waits at step 2 of 7." in card(client.open("/"))!!)
        assertNull(card(client.open("/", signedIn("Admin" to Permission.entries).single())))
    }

    /** feature-guide R21: a view shared by a link has no guide: no card on its home page nor on the page of a step, no table, and no answer to give. */
    @Test
    fun aSharedViewHasNoGuide() = guided { client ->
        client.press(client.open("/"), "Take the tour")
        signedIn("Admin" to Permission.entries)
        val share = ShareLink(store, roles).apply { create() }
        val shared = "$SHARED_COOKIE=${share.cookie()}"
        for (page in listOf("/", "/work-items")) {
            val html = client.open(page, shared)
            assertTrue("<main" in html, html)
            assertNull(card(html), page)
        }
        assertEquals(HttpStatusCode.Forbidden, client.get("/features") { header(HttpHeaders.Cookie, shared) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.send(shared, "step" to "over").status)
    }
}
