package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.behindAccess
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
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
import io.ktor.server.application.plugin
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.routing.getAllRoutes
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import kotlin.time.Duration

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"
private const val BANNER = "Dry run: nothing is written to the tracker."

/** The dry run (docs/spec/dry-run.md), on the synthetic trackers, with the mode that the tests turn on and off. */
class DryRunTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("dry-run-test").resolve("hermes.db"))
    private val milestones = listOf(Milestone(1, "0.1", true, dueDate = "2026-06-30"), Milestone(2, "0.2", true))
    private val items = listOf(item(12, "Export", "state::ready", milestone = "0.1", assignees = listOf("ana")), item(13, "Import"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items, milestones, listOf(Member(1, "ana", "Ana Example"), Member(2, "ben", "Ben Example"))) }
    private val connector = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)
    private val requests = StubRequests(
        mutableMapOf(101L to Request(101, "Export for all", "New", "Batch A", "0.2"), 102L to Request(102, "Old import", "Resolved", "Batch A", "0.1")),
        mapOf(101L to listOf(102L)),
    )
    private val dryRun = DryRun(store, example.deliveryTracker)

    /** The dry run of the requests, as a start gives it (R2): on, as the store is new. */
    private val ofRequests = requestDryRun(example.requestTracker!!, writes = true, store, dryRun, forced = false, byDefault = true)
    private val err = mutableListOf<String>()

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, title: String, vararg labels: String, description: String = "Goal", milestone: String? = null, assignees: List<String> = emptyList()) = WorkItem(
        number, title, WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", description, labels.toList(), milestone, projectId = 1, assignees = assignees,
    )

    /** The pages that write, with the lock in front of [connector] as the launch puts it. */
    private fun pages(profile: Profile = example, connector: DeliveryTracker = this.connector, check: suspend (HttpClient, LinkSync) -> Unit) = testApplication {
        val tracker = dryRun.lock(connector)
        val trackers = listOf(Reached(profile, tracker, dryRun))
        val journal = Journal(store, profile)
        val requestsAt = requestsOf(profile, connector, ofRequests).takeIf { profile.requestTracker?.steeringSection != null }
        val sync = LinkSync(profile, store, dryRun, ofRequests.lock(requests), err::add, tracker, journal, requestsAt = requestsAt)
        application {
            val notice = Notice()
            syncPage(profile, store, notice, sync, tracker, err::add, dryRun, patience = Duration.INFINITE)
            dryRunPages(trackers, store, notice, requestsAt)
            linksPage(profile, store, notice, sync)
            backlogPage(profile, store, notice)
            backlogEdit(trackers, store, notice, err::add)
            categorisationPage(profile, tracker, store, notice, err::add, dryRun)
            milestonesPage(profile, tracker, store, notice, err::add, dryRun)
            themesPages(profile, tracker, store, notice, err::add, dryRun)
        }
        check(createClient { followRedirects = false }, sync)
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun HttpResponse.goesTo() = status to headers[HttpHeaders.Location]

    private suspend fun HttpClient.notice(page: String = "/sync") = Regex("<p role=\"status\">([^<]*)</p>").find(get(page).bodyAsText())?.groupValues?.get(1)?.let(::visible)

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure(page: String = "/sync") = Regex("$FAILED_NOTICE(.*?)</p>").find(get(page).bodyAsText())?.groupValues?.get(1)?.let(::visible)

    /** The rows of every table of a page, without the header rows and the folded descriptions. */
    private fun written(html: String) = rows(html).filter { it.first() != "Work item" }.map { row -> row.map { it.substringBefore(" Description Before") } }

    /** The card of figures of a page: each name with its number. */
    private fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span></dd>").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()

    private fun cached() = store.workItems(API, PROJECT).sortedBy { it.number }

    /** The runs of the history, the last first: each entry as what it is about and its text. */
    private fun runs() = historyRuns(store.history(API, PROJECT, 500)).map { run ->
        run.source to run.entries.map { (it.item?.let { n -> "item $n" } ?: it.request?.let { n -> "request $n" }) to it.text }
    }

    /**
     * dry-run R1: every address of the application that takes a form is called: without the option the forms marked so write to the tracker, with it none does. An address that
     * this test does not know makes it fail: say here what its form writes.
     */
    @Test
    fun noAddressWritesWhileOn() = runTest {
        class Form(val address: String, val writes: Boolean, vararg val fields: Pair<String, String>, val sentTo: String = address)

        val forms = listOf(
            Form("/refresh", false), Form("/refresh/history", false), Form("/to-do/limit", false, "limit" to "5"), Form("/to-do/initiatives", false, "rank" to "1", "name" to "Core", "themes" to "core"),
            Form("/to-do/taken", false, "item" to "5", "answer" to "take"),
            Form("/insights/answer", false, "insight" to "K1 ", "answer" to "again"),
            Form("/links", false, "request" to "4021", "workItems" to "5,6"),
            Form("/links/{request}", false, "workItems" to "5,6,7", sentTo = "/links/4021"),
            Form("/links/{request}/sync", true, sentTo = "/links/4021/sync"),
            Form("/links/{request}", false, "workItems" to "5,6,7,8", sentTo = "/links/4021"),
            Form("/links/sync", true),
            Form("/links/{request}", false, "workItems" to "5,6,7,8,11", sentTo = "/links/4021"),
            Form("/sync", true),
            Form("/links/import", false),
            Form("/work-items/{number}", true, "addLabels" to "seen", "milestone" to "0.1", "manageBlockers" to "1", "addBlockers" to "11", sentTo = "/work-items/7"),
            Form("/work-items/bulk", true, "item" to "5", "item" to "6", "addLabels" to "seen"),
            // The synchronisation has linked others already.
            Form("/work-items/similar", true, "item" to "7", "item" to "12", "answer" to "link"),
            Form("/categorisation/{number}", true, "label" to "priority::3", sentTo = "/categorisation/12"),
            // The small project teaches nothing, so HERMES suggests nothing to apply; SuggestionsPageTest has what is held back.
            Form("/categorisation/suggestions", false, "suggestion" to "12 priority::3", "answer" to "applied"),
            Form("/milestones", true, "title" to "0.3"), Form("/milestones/{id}", true, "title" to "0.1", "dueDate" to "2027-01-31", sentTo = "/milestones/1"),
            Form("/themes", true, "name" to "fresh"), Form("/themes/rename", true, "theme" to "robot", "name" to "robots"), Form("/themes/delete", true, "theme" to "packaging", "confirm" to "yes"),
            // What a person says of a subject stays in HERMES, and the demo has one tracker (product R64, R65).
            Form("/product/subjects/{name}", false, "label" to "demo theme:robot", "in" to "yes", sentTo = "/product/subjects/robot"),
            // So does a release of the product (product R68).
            Form("/product/releases", false, "name" to "Spring"), Form("/product/releases/{id}", false, "name" to "Spring", sentTo = "/product/releases/1"),
            Form("/product/releases/{id}/aside", false, "aside" to "yes", sentTo = "/product/releases/1/aside"),
            Form("/product/releases/{id}/dates", false, "move" to "hand", "due-hand" to "2027-01-31", sentTo = "/product/releases/1/dates"),
            Form("/product/people", false, "account" to "app ana", "account" to "lib ana", "answer" to "same"),
            Form("/product/same-work", false, "item" to "app#1", "item" to "lib#1", "answer" to "confirm", "as" to "same"),
            Form("/release-notes", false, "parents" to "1"), Form("/release-notes/{id}", false, "title" to "Version 0.1", sentTo = "/release-notes/1"),
            Form("/release-notes/{id}/refresh", false, sentTo = "/release-notes/1/refresh"), Form("/release-notes/{id}/delete", false, sentTo = "/release-notes/1/delete"),
            Form("/release-notes/{name}/{id}", false, "title" to "Version 0.1", sentTo = "/release-notes/demo/1"), Form("/release-notes/{name}/{id}/refresh", false, sentTo = "/release-notes/demo/1/refresh"),
            Form("/release-notes/{name}/{id}/delete", false, sentTo = "/release-notes/demo/1/delete"),
            Form("/links/{request}/delete", false, "confirm" to "on", sentTo = "/links/4021/delete"),
            Form("/settings/add-tracker", false), Form("/settings/trackers/{name}", false), Form("/settings/trackers/{name}/take-out", false), Form("/settings/profile", false), Form("/settings/labels", false), Form("/settings/secrets", false), Form("/roles/share", false), Form("/roles", false), Form("/roles/delete", false),
            // A demo refuses to forget, to save or to restore its base, and the base is never the tracker.
            Form("/learning/forget", false, "confirm" to "on"),
            Form("/learning/save", false), Form("/learning/restore", false, "copy" to "2026-03-17"), Form("/learning/restore/file", false),
            Form("/learning/restore/open", false, "passphrase" to "the passphrase of a file"), Form("/learning/restore/confirm", false, "confirm" to "on"),
            Form("/learning/restore/give-up", false),
            Form("/learning/switch", false, "on" to "yes"), Form("/learning/training/selection", false, "reach" to "tracker"), Form("/learning/training/contributions", false),
            // Turning the mode off changes nothing under the option.
            Form("/sync/dry-run", false, "state" to "off"), Form("/sync/dry-run/requests", false, "state" to "off"),
            Form("/login/setup", false), Form("/login", false), Form("/logout", false),
            Form("/features/tour", false, "step" to "over"), Form("/features/tips", false, "tips" to "off"),
        )
        for (options in listOf(listOf("--demo"), listOf("--demo", "--dry-run"))) {
            val running = assertIs<Launch.Running>(launch(options, emptyMap(), MemoryKeyring(), {}, err::add, invented = ::smallProject) { null })
            try {
                val served = running.server.application.plugin(RoutingRoot).getAllRoutes().mapNotNull { Regex("(.*?)/?\\(method:POST\\)").matchEntire("$it")?.groupValues?.get(1) }.toSet()
                assertEquals(served.sorted(), forms.map { it.address }.distinct().sorted())
                val tracker = running.demo!!
                HttpClient().config { followRedirects = false }.use { client ->
                    for (form in forms) {
                        val before = tracker.writeAttempts
                        val answer = client.form("http://127.0.0.1:${running.port}${form.sentTo}", *form.fields)
                        // On a slow machine a synchronisation outlasts its answer (dependencies R41): its writes are its own, not those of the next form.
                        while (form.address == "/sync" && client.get("http://127.0.0.1:${running.port}/sync/progress").status == HttpStatusCode.OK) Thread.sleep(50)
                        val dry = "--dry-run" in options
                        assertTrue(answer.status.value < 500, "${form.sentTo}: ${answer.status}")
                        assertEquals(form.writes && !dry, tracker.writeAttempts > before, "$options ${form.sentTo}: ${answer.status}")
                        if (form.writes) assertEquals(HttpStatusCode.SeeOther, answer.status, form.sentTo)
                    }
                }
                if ("--dry-run" in options) assertEquals(DemoData.workItems, DemoData.workItems.map { tracker.workItem(DemoData.PROJECT, it.number) })
            } finally {
                running.stop()
            }
        }
    }

    /** dry-run R1: what stays on the machine is kept while the mode is on: a link, a draft of release notes, the refreshed cache. */
    @Test
    fun keepsWhatStaysOnTheMachine() = runTest {
        val running = assertIs<Launch.Running>(launch(listOf("--demo", "--dry-run"), emptyMap(), MemoryKeyring(), {}, err::add, invented = ::smallProject) { null })
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                client.form("$address/links", "request" to "4021", "workItems" to "5")
                assertTrue("Link of request #4021 recorded." in client.get("$address/links").bodyAsText())
                val draft = client.form("$address/release-notes", "parents" to "1").headers[HttpHeaders.Location]!!
                assertTrue("Describe the installation" in client.get("$address$draft").bodyAsText(), draft)
                client.form("$address/refresh")
                assertTrue("Refreshed: 12 work items read" in client.get("$address/work-items").bodyAsText())
            }
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
    }

    /** dry-run R2: the mode is on for a project nobody chose for and for a value that is not understood; the choice is kept for each project; the demo starts with it off. */
    @Test
    fun isOnUntilTurnedOff() = runTest {
        val other = DryRun(store, example.deliveryTracker.copy(project = "example-group/other"))
        fun reopened() = DryRun(store, example.deliveryTracker)
        assertTrue(dryRun.on && other.on && dryRun.isOn())
        dryRun.turn(false)
        assertEquals(Triple(false, false, true), Triple(dryRun.on, reopened().on, other.on))
        store.saveSetting(API, PROJECT, DRY_RUN, "maybe")
        assertTrue(reopened().on)
        dryRun.turn(true)
        assertTrue(reopened().on)
        assertTrue(DryRun(store, example.deliveryTracker, byDefault = false).on)

        val demo = DryRun(store, example.deliveryTracker.copy(project = "example-group/demo"), byDefault = false)
        assertFalse(demo.on)
        demo.turn(true)
        assertTrue(demo.on)
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), {}, err::add, invented = ::smallProject) { null })
        try {
            HttpClient().use { assertFalse(BANNER in it.get("http://127.0.0.1:${running.port}/sync").bodyAsText()) }
        } finally {
            running.stop()
        }
    }

    /** dry-run R3: the option goes with those of a start, keeps the mode on whatever was chosen, leaves the choice as it is, and the start says so; a second launch says that it changes nothing; `import` and `token set` do not take it. */
    @Test
    fun theOptionForcesTheMode() = runTest {
        val env = inClear(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to createTempDirectory("hermes-data").toString()))
        val out = mutableListOf<String>()
        suspend fun start(vararg args: String): Launch {
            out.clear()
            return launch(args.toList(), env, MemoryKeyring(), out::add, err::add, Machine(appPath = null) { }) { null }
        }
        val path = arrayOf("--profile", exampleProfile())
        val first = assertIs<Launch.Running>(start(*path))
        val delivery = parseProfile(File(exampleProfile()).readText()).deliveryTracker
        try {
            assertEquals(BANNER, out.last())
            DryRun(first.store, delivery).turn(false)
            assertEquals(Launch.Exit(0), start(*path, "--dry-run"))
            assertTrue(out.single().endsWith("). Its dry run is unchanged: --dry-run is ignored."), "$out")
            assertEquals(Launch.Exit(0), start(*path))
            assertTrue(out.single().endsWith(")."), "$out")
        } finally {
            first.stop()
        }
        val forced = assertIs<Launch.Running>(start(*path, "--network", "--window", "--dry-run"))
        try {
            assertEquals(1, out.count { it == BANNER })
            assertFalse(DryRun(forced.store, delivery).on)
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${forced.port}/sync"
                val html = client.get(address).bodyAsText()
                val page = visible(html)
                val sentence = "HERMES was started with --dry-run: the dry run stays on until HERMES is started without it."
                assertTrue("Dry run on $sentence" in page && "Turn the dry run" !in page && "title=\"$BANNER\"" in html, page)
                assertEquals(HttpStatusCode.SeeOther, client.form("$address/dry-run", "state" to "on").status)
                assertEquals(sentence, Regex("$FAILED_NOTICE([^<]*)</p>").find(client.get(address).bodyAsText())!!.groupValues[1])
            }
            assertFalse(DryRun(forced.store, delivery).on)
        } finally {
            forced.stop()
        }
        val next = assertIs<Launch.Running>(start(*path))
        next.stop()
        assertFalse(BANNER in out)
        assertEquals(emptyList(), err)
        for (command in listOf(listOf("token", "set", "--dry-run"), listOf("import", exampleProfile(), "--dry-run"))) {
            assertEquals(Launch.Exit(2), start(*command.toTypedArray()))
            assertEquals("unknown option --dry-run", err.first())
            err.clear()
        }
    }

    /**
     * product R7: a synchronisation of a tracker that HERMES only reads, of every link or of one, keeps what it reads of
     * the requests and of the tracker and holds nothing back, the dry run on; the page says so in place of the dry run.
     */
    @Test
    fun synchronisesByReading() = pages(connector = behindAccess(example.deliveryTracker.copy(access = Access.READ, name = "app"), connector)) { client, _ ->
        client.form("/links", "request" to "101", "workItems" to "12")
        for ((action, back) in listOf("/links/101/sync" to "/links", "/links/sync" to "/links", "/sync" to "/sync")) {
            requests.requests[101] = Request(101, "Export for all", "Seen by $action", "Batch A", "0.2")
            assertEquals(HttpStatusCode.SeeOther to back, client.form(action).goesTo())
            assertTrue("Seen by $action" in client.get("/links").bodyAsText(), action)
        }
        assertEquals(listOf(12L, 13L), cached().map { it.number })
        assertTrue(dryRun.on)
        assertNull(dryRun.last)
        assertEquals(0, fake.writeAttempts)

        val page = client.get("/sync").bodyAsText()
        assertTrue("<p>HERMES only reads this tracker: a synchronisation reads, and writes nothing.</p>" in page, page)
        assertTrue("<form action=\"/sync\" method=\"post\">" in page, page)
        for (part in listOf("<li>Reads the linked requests.</li>", "<li>Refreshes the cache.</li>")) assertTrue(part in page, "$part\n$page")
        for (part in listOf("Dry run", "/sync/preview", "Runs the dependency run", "writes what they change")) assertFalse(part in page, part)
        assertTrue("HERMES only reads this tracker" in client.get("/sync/preview").bodyAsText())
        assertEquals(0, fake.writeAttempts)
    }

    private val section = SteeringSectionSettings(MarkerSettings("<!-- S:START -->", "<!-- S:END -->"), listOf("Resolved"))
    private val withSection = example.copy(requestTracker = example.requestTracker!!.copy(steeringSection = section))

    /**
     * links R24, R29: the sections of the requests are held back, counted and shown like the other writes, by each of the synchronisations and even with a delivery tracker that
     * HERMES only reads, whose page then has the card of the requests alone; nothing is sent, and the lock refuses what a page would forget.
     */
    @Test
    fun holdsTheSectionsBack() {
        requests.writable = true
        pages(withSection, connector = behindAccess(example.deliveryTracker.copy(access = Access.READ, name = "app"), connector)) { client, sync ->
            sync.links.change { listOf(RequestLink(101, reviews = mapOf("amy" to Review(1, "Soon"))), RequestLink(102)) }
            for (action in listOf("/links/sync", "/links/101/sync", "/sync")) {
                assertEquals(HELD_PAGE, client.form(action).goesTo().second, action)
                val held = client.get(HELD_PAGE).bodyAsText()
                assertTrue("write held back" to "1" in figures(held) && "sections of the requests" to "1" in figures(held), "${figures(held)}")
                assertTrue(held.contains("Steering sections of the requests") && "h3. Priorities" in held && "==Soon==" in held, held)
                // 102 is finished; there is no write on a work item to say nothing of.
                assertFalse("#102" in held.substringAfter("Planned sections of the requests"), held)
            }
            val page = client.get("/sync").bodyAsText()
            assertEquals(listOf("Dry run · requests"), cards(page))
            assertTrue("The dry run is on" in page && "what HERMES writes on the requests goes to requests.example.org, and" in page && "HERMES only reads this tracker" in page && "Then writes, at the end of the description of each linked request" in page, page)
            assertTrue("Steering sections of the requests" in client.get("/sync/preview").bodyAsText())
            assertEquals(null to "requests: Dry run: 1 write held back, nothing was sent.", runs().first().second.last())
            assertEquals("the dry run is on: nothing is written to the trackers", assertFailsWith<TrackerException> { ofRequests.lock(requests).updateDescription(101) { "New" } }.message)
            assertEquals(emptyList(), requests.written)
        }
    }

    /**
     * links R28, R29: once the mode is off, a synchronisation writes the section of the requests that it read, that of one link alone for its button, after the work items; a refusal is said
     * in the notice and in the history without failing the synchronisation nor the link; the next one writes nothing. The previous description is kept under the request tracker.
     */
    @Test
    fun writesTheSectionsOfTheRequests() {
        requests.writable = true
        requests.requests[103] = Request(103, "Third", "New", "Batch B", description = "Goal")
        requests.requests[104] = Request(104, "Fourth", "New", "Batch B")
        pages(withSection) { client, sync ->
            dryRun.turn(false)
            ofRequests.turn(false)
            sync.links.change { listOf(RequestLink(101), RequestLink(102), RequestLink(103), RequestLink(104)) }
            assertEquals("/links", client.form("/links/103/sync").goesTo().second)
            assertEquals(listOf(103L), requests.written)
            assertTrue(requests.requests.getValue(103).description.startsWith("Goal\n\n<!-- S:START -->\nh3. Priorities"))
            assertTrue(client.notice("/links")!!.endsWith("Steering sections of the requests: 1 written, 0 failed."))
            assertTrue("request 103" to "Steering section written in the description of the request." in runs().first().second, "${runs().first()}")

            requests.refused = 104
            client.form("/links/sync")
            assertEquals(listOf(103L, 101L), requests.written)
            assertTrue(client.notice("/links")!!.endsWith("Steering sections of the requests: 1 written, 1 failed."))
            val why = "access to request #104 is denied (HTTP 403)"
            assertTrue("request 104" to "Steering section not written: $why" in runs().first().second, "${runs().first()}")
            assertTrue("sync: section of request #104: $why" in err, "$err")
            assertNull(sync.links.all().single { it.request == 104L }.error)

            requests.refused = null
            client.form("/sync")
            client.form("/sync")
            assertEquals(listOf(103L, 101L, 104L), requests.written)
        }
        runBlocking { sectionWrites(withSection, store)!!.backup("101", "Before") }
        assertEquals(listOf("Before"), store.descriptionBackups(withSection.requestTracker!!.apiUrl, "", "101").map { it.text })
        assertNull(sectionWrites(example, store))
    }

    /**
     * dry-run R3, R4, R5, R7, R9: the requests have a dry run of their own: with that of the work items off, the first synchronisation writes the work items and holds the sections back, says both, and each has
     * its card; with the two the other way round, the sections alone are written. The writes of both are counted together before they are sent without asking.
     */
    @Test
    fun holdsTheRequestsBackOnTheirOwn() {
        requests.writable = true
        pages(withSection) { client, sync ->
            val header = suspend { trackersOf(sync).saidInHeader(sync.desk) }
            assertEquals("Dry run" to BANNER, header())
            assertEquals(BANNER, trackersOf(sync).saidAtStart(sync.desk))
            dryRun.turn(false)
            assertEquals("Dry run · requests" to "Dry run: nothing is written to requests.", header())
            assertEquals("Dry run: nothing is written to requests.", trackersOf(sync).saidAtStart(sync.desk))
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            for (action in listOf("/links/sync", "/links/101/sync", "/sync")) {
                val writes = fake.writes.size
                if (action != "/links/sync") fake.addProject(PROJECT, items, milestones)
                assertEquals(HELD_PAGE, client.form(action).goesTo().second, action)
                assertTrue(fake.writes.size > writes, action)
                val held = client.get(HELD_PAGE).bodyAsText()
                val said = noticeOf(held).orEmpty()
                assertTrue("Work items: 1 changed" in said, "$action $said")
                assertEquals(action != "/sync", "requests: Dry run: 1 write held back, nothing was sent." in said, said)
                assertTrue(runs().first().toString().let { "requests: Dry run: 1 write held back, nothing was sent." in it && "item 12" in it }, "$action ${runs().first()}")
                assertEquals(listOf("write held back" to "1", "sections of the requests" to "1"), figures(held))
                assertTrue("<h2>requests</h2>" in held.replace(Regex("\\s*\\n\\s*"), ""), held)
            }
            assertEquals(emptyList(), requests.written)
            val page = client.get("/sync").bodyAsText()
            assertEquals(listOf("Dry run · work items", "Dry run · requests"), cards(page))
            assertTrue("The dry run is off: HERMES writes to the tracker." in page && "/sync/preview" in page, page)
            assertEquals("requests", Regex("<h2>\\s*([^<]*?)\\s*</h2>").findAll(client.get("/sync/preview").bodyAsText()).last { "Planned" !in it.value && "sections" !in it.groupValues[1] }.groupValues[1])

            client.form("/sync/dry-run/requests", "state" to "off")
            assertEquals("requests: The dry run is now off.", client.notice())
            dryRun.turn(true)
            assertEquals("Dry run · work items" to "Dry run: nothing is written to work items.", header())
            fake.addProject(PROJECT, items, milestones)
            val writes = fake.writes.size
            assertEquals(HELD_PAGE, client.form("/links/sync").goesTo().second)
            val held = client.get(HELD_PAGE).bodyAsText()
            assertEquals("Steering sections of the requests: 1 written, 0 failed. Dry run: 1 write held back, nothing was sent.", noticeOf(held))
            assertEquals(listOf(101L) to writes, requests.written to fake.writes.size)

            // 40 work items and 11 requests: neither is sent before a person has seen them all.
            dryRun.turn(false)
            requests.written.clear()
            val many = (1L..40L).map { item(200 + it, "Item $it") }
            fake.addProject(PROJECT, many, milestones)
            for (id in 201L..211L) requests.requests[id] = Request(id, "Request $id", "New", "Batch B", "0.2")
            sync.links.change { (201L..211L).mapIndexed { index, id -> RequestLink(id, many.map { it.number }.filter { (it - 201) % 11 == index.toLong() }) } }
            assertEquals(HELD_PAGE, client.form("/links/sync").goesTo().second)
            val waiting = client.get(HELD_PAGE).bodyAsText()
            val confirmed = Regex("name=\"confirmed\" value=\"(\\d+)\"").find(waiting)!!.groupValues[1]
            assertTrue(confirmed.toInt() > 50 && "Write these $confirmed changes to the tracker" in waiting, waiting)
            assertEquals(emptyList(), requests.written)
            client.form("/links/sync", "confirmed" to confirmed)
            assertEquals((201L..211L).toList(), requests.written.sorted())
        }
    }

    private fun trackersOf(sync: LinkSync) = listOf(Reached(withSection, dryRun.lock(connector), dryRun)).also { assertTrue(sync.desk != null) }

    /** The names of the cards of the dry run on the page "Synchronise". */
    private fun cards(html: String) = Regex("<section class=\"card state\"[^>]*>\\s*<h2>(.*?)<span class=\"chip", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()

    /**
     * dry-run R2: the dry run of a request tracker is on when it is new to HERMES, whatever that of the work items, and again once HERMES, which only read it, writes to it. A tracker whose sections
     * a former version wrote goes on with the mode that held them then, taken once. The option of the command line and the demo keep none.
     */
    @Test
    fun isOnForRequestsThatAreNew() = runTest {
        val tracker = withSection.requestTracker!!
        fun started(address: String, writes: Boolean = true, forced: Boolean = false, byDefault: Boolean = true) =
            requestDryRun(tracker.copy(apiUrl = address), writes, store, DryRun(store, example.deliveryTracker, forced), forced, byDefault)
        suspend fun wrote(address: String) = sectionWrites(withSection.copy(requestTracker = tracker.copy(apiUrl = address)), store)!!.backup("101", "Before")

        dryRun.turn(false)
        assertTrue(started("https://new.example.org").on)
        assertFalse(started("https://demo.example.org", byDefault = false, writes = false).on)

        wrote("https://former.example.org")
        assertEquals(listOf(true, false), listOf(true, false).map { started("https://former.example.org", forced = it).on })
        dryRun.turn(true)
        assertFalse(started("https://former.example.org").on, "it is its own from then on")
        wrote("https://held.example.org")
        assertTrue(started("https://held.example.org").on)
        dryRun.turn(false)
        assertTrue(started("https://held.example.org").on)

        // Its access was "read" for a start: what it may write is new again.
        assertTrue(started("https://former.example.org", writes = false).on)
        assertTrue(started("https://former.example.org").on)
        started("https://former.example.org").turn(false)
        assertFalse(started("https://former.example.org").on)
    }

    /** dry-run R4: the page says the state of the mode and its button changes it, with a notice; the preview is offered while it is off; another state is refused with 400 and another origin with 403. */
    @Test
    fun theSyncPageTurnsItOnAndOff() = pages { client, _ ->
        val on = client.get("/sync").bodyAsText()
        for (part in listOf(
            "<h2>Dry run <span class=\"chip chip-watch\">on</span></h2>",
            "<p>The dry run is on: HERMES reads everything, and lists what it would write instead of writing it.</p>",
            "<p class=\"note\">Once it is off, the synchronisations and the edits are written to $PROJECT on gitlab.example.org, and the tracker notifies the people concerned.</p>",
            "<form action=\"/sync/dry-run\" method=\"post\">", "<input type=\"hidden\" name=\"state\" value=\"off\">", "<button type=\"submit\">Turn the dry run off</button>",
        )) assertTrue(part in on, "$part\n$on")
        assertFalse("/sync/preview" in on)

        assertEquals(HttpStatusCode.BadRequest, client.form("/sync/dry-run", "state" to "maybe").status)
        assertEquals(HttpStatusCode.BadRequest, client.form("/sync/dry-run").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/sync/dry-run", "state" to "off", origin = "https://elsewhere.example.org").status)
        assertTrue(dryRun.on)

        assertEquals(HttpStatusCode.SeeOther to "/sync", client.form("/sync/dry-run", "state" to "off").goesTo())
        val off = client.get("/sync").bodyAsText()
        for (part in listOf(
            "<p role=\"status\">The dry run is now off.</p>", "<h2>Dry run <span class=\"chip\">off</span></h2>", "<p>The dry run is off: HERMES writes to the tracker.</p>",
            "<input type=\"hidden\" name=\"state\" value=\"on\">", "<button type=\"submit\">Turn the dry run on</button>",
            "<a href=\"/sync/preview\" class=\"button button-secondary\">Preview the synchronisation</a>",
        )) assertTrue(part in off, "$part\n$off")
        assertFalse("Once it is off" in off)
        client.form("/sync/dry-run", "state" to "on")
        assertEquals("The dry run is now on.", client.notice())
        assertTrue(dryRun.on)
    }

    /** dry-run R4: turning the mode off while a synchronisation would write words of the example takes a box to tick, under these words: without it the mode stays on, which the notice says; turning it on asks nothing, nor does a profile without such words. */
    @Test
    fun asksBeforeItWritesTheWordsOfTheExample() {
        val box = "<input type=\"checkbox\" name=\"confirm\" value=\"yes\" required=\"required\"> Write these words to the tracker"
        pages(example.copy(example = example)) { client, _ ->
            val on = client.get("/sync").bodyAsText()
            assertTrue(on.indexOf("<code>dependencies.priorityScale</code>") in 0..<on.indexOf(box) && on.indexOf(box) < on.indexOf("Turn the dry run off</button>"), on)
            assertEquals(HttpStatusCode.SeeOther to "/sync", client.form("/sync/dry-run", "state" to "off").goesTo())
            assertEquals("Tick the box to turn the dry run off: the profile still holds words of the example.", client.failure())
            assertTrue(dryRun.on)

            assertEquals(HttpStatusCode.SeeOther to "/sync", client.form("/sync/dry-run", "state" to "off", "confirm" to "yes").goesTo())
            assertFalse(dryRun.on)
            val off = client.get("/sync").bodyAsText()
            assertTrue("The dry run is now off." in off && "<code>dependencies.priorityScale</code>" in off && box !in off, off)
            client.form("/sync/dry-run", "state" to "on")
            assertTrue(dryRun.on)
        }
        val mine = example.dependencies!!.copy(priorityScale = listOf("P1"), blockedLabel = null, fallbackState = null)
        pages(example.copy(dependencies = mine, example = example)) { client, _ ->
            assertFalse(box in client.get("/sync").bodyAsText())
            client.form("/sync/dry-run", "state" to "off")
            assertFalse(dryRun.on)
        }
    }

    /**
     * dry-run R5: every page of the navigation shows the chip of the mode in the first row of its header, with its sentence and as a link to the page that changes it for
     * who may read it, and no sentence under the navigation; none shows it once the mode is off, nor a shared view.
     */
    @Test
    fun everyPageSaysTheDryRun() = runTest {
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), {}, err::add, invented = ::smallProject) { null })
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val chip = "<a href=\"/sync\" class=\"chip chip-watch\" title=\"$BANNER\" aria-label=\"$BANNER\">Dry run</a>"
                for (on in listOf(true, false)) {
                    for (one in listOf("", "/requests")) client.form("$address/sync/dry-run$one", "state" to if (on) "on" else "off")
                    for ((path, _) in PAGES) {
                        val header = client.get("$address$path").bodyAsText().substringAfter("<header").substringBefore("</header>").replace(Regex(">\\s+<"), "><")
                        // In the first row, between the navigation and the session, and nothing under the navigation.
                        assertEquals(on, "</nav><p class=\"app-state\">$chip" in header, path)
                        assertFalse("role=\"note\" title=\"$BANNER" in header || "$BANNER<" in header || "class=\"dry-run\"" in header, path)
                    }
                }
                for (one in listOf("", "/requests")) client.form("$address/sync/dry-run$one", "state" to "on")
                client.form("$address/roles/share", "action" to "create")
                val shared = Regex("/shared/[A-Za-z0-9_-]+").find(client.get("$address/roles").bodyAsText())!!.value
                // The administrator closes the application: a view by the link has no other right.
                client.form("$address/login/setup", "password" to "example-password", "confirmation" to "example-password")
                val cookie = client.get("$address$shared").headers.getAll(HttpHeaders.SetCookie)!!.first().substringBefore(';')
                val view = client.get("$address/links") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
                assertTrue("data-shared=\"true\"" in view && BANNER !in view, view)
            }
        } finally {
            running.stop()
        }
        fun header(vararg rights: Permission) = createHTML().div { pagesNav("/links", Viewer("Reader", rights.toSet(), open = false, dryRun = "Dry run" to BANNER)) }
        // The chip alone for who may not read "Synchronise", the link for who may.
        assertTrue("<span class=\"chip chip-watch\" role=\"note\" title=\"$BANNER\" aria-label=\"$BANNER\" tabindex=\"0\">Dry run</span>" in header(Permission.LINKS_READ))
        assertTrue("<a href=\"/sync\" class=\"chip chip-watch\" title=\"$BANNER\" aria-label=\"$BANNER\">Dry run</a>" in header(Permission.DELIVERY_READ))
    }

    /** What a tracker was asked, in order, in front of [inner]; [refreshFails] makes the next read of every work item fail. */
    private class Watched(private val inner: DeliveryTracker) : DeliveryTracker by inner {
        val asked = mutableListOf<String>()
        var refreshFails = false

        override suspend fun workItems(): List<WorkItem> {
            asked += "read all"
            if (refreshFails) throw TrackerException(TrackerError.HttpStatus(502)).also { refreshFails = false }
            return inner.workItems()
        }

        override suspend fun workItem(number: Long) = inner.workItem(number).also { asked += "read $number" }
        override suspend fun links(number: Long) = inner.links(number).also { asked += "links $number" }
        override suspend fun milestones() = inner.milestones().also { asked += "milestones" }
        override suspend fun update(number: Long, change: WorkItemChange) = inner.update(number, change).also { asked += "write $number" }
        override suspend fun addLink(number: Long, target: Long, type: LinkType) = inner.addLink(number, target, type).also { asked += "write $number-$target" }
    }

    /** dry-run R6: "Synchronise everything" sends its first write after the last read of its plan: the writes of the links, then those of the run, and leaves the work items as each write sent at once would. */
    @Test
    fun plansEverythingBeforeItSends() = runTest {
        dryRun.turn(false)
        val watched = Watched(connector)
        pages(connector = watched) { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
            assertEquals(HttpStatusCode.SeeOther to "/sync", client.form("/sync").goesTo())
            val notice = client.notice()!!
            assertTrue(notice.startsWith("Synchronised: 2 requests read, 0 failed, 1 sub-request discovered. Work items: 2 changed, 0 failed; related marks added: 1. Refreshed: 2 work items read"), notice)
            val firstWrite = watched.asked.indexOfFirst { it.startsWith("write") }
            // The refresh and the plan of the run read every work item before the first write, the last refresh after the last one.
            assertEquals(2, watched.asked.take(firstWrite).count { it == "read all" }, "${watched.asked}")
            assertEquals(listOf("write 12", "write 13", "write 12-13"), watched.asked.filter { it.startsWith("write") }.take(3))
            assertTrue(watched.asked.filter { it.startsWith("write") }.size > 3 && watched.asked.lastIndexOf("read all") > watched.asked.indexOfLast { it.startsWith("write") }, "${watched.asked}")
            // Both kinds of writes are there: the version label and the block of the links, the section and the state of the run.
            val export = fake.workItem(PROJECT, 12)
            assertTrue("version:0.2" in export.labels && "state::blocked" in export.labels, "$export")
            assertTrue("### Steering" in export.description && "| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in export.description, export.description)
            assertEquals(listOf(12L, 13L).map { fake.workItem(PROJECT, it) }, cached().map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
            // Nothing is left to write.
            client.form("/sync")
            assertTrue(client.notice()!!.endsWith("Dependency run: nothing to write."))
        }
    }

    /** dry-run R6, R7: a refresh that fails leaves the run out, and the writes of the links are still sent; while the mode is on, the page says why there is no run, and the notice at its top what to do about it. */
    @Test
    fun sendsTheLinksWithoutTheRun() = runTest {
        dryRun.turn(false)
        val watched = Watched(connector)
        pages(connector = watched) { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            watched.refreshFails = true
            client.form("/sync")
            val notice = client.failure()!!
            val refused = "The refresh failed: the tracker answered HTTP 502. The cache is as it was. The tracker has a problem of its own. Try again later."
            assertTrue("Work items: 1 changed, 0 failed" in notice && notice.endsWith(refused) && "Dependency run" !in notice, notice)
            assertTrue("version:0.2" in fake.workItem(PROJECT, 12).labels && "state::blocked" !in fake.workItem(PROJECT, 12).labels)

            dryRun.turn(true)
            watched.refreshFails = true
            assertEquals(HELD_PAGE, client.form("/sync").goesTo().second)
            val page = client.get(HELD_PAGE).bodyAsText()
            val held = visible(page)
            assertTrue(FAILED_NOTICE in page && refused in held && "Dependency run The refresh failed: the tracker answered HTTP 502." in held, held)
        }
    }

    /**
     * dry-run R7: in a dry run the three synchronisations send nothing and keep what they read: the data of the requests, their errors, the sub-requests, the refreshed cache; the cached
     * work items stay as the tracker has them and the time of the last sync as it was; the history has the entries of the requests and of the refresh, then the note.
     */
    @Test
    fun keepsWhatItReadAndSendsNothing() = pages { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12)), RequestLink(999, listOf(13))) }
        assertEquals(HttpStatusCode.SeeOther to HELD_PAGE, client.form("/links/sync").goesTo())
        assertEquals(0, fake.writeAttempts)
        val links = sync.links.all().associateBy { it.request }
        assertEquals(Triple("New", "0.2", null), links.getValue(101).let { Triple(it.status, it.version, it.error) })
        assertEquals("request #999 was not found (HTTP 404)", links.getValue(999).error)
        // The sub-request read, and the time of the first sync of the requests.
        assertTrue(links.getValue(102).parent == 101L && links.getValue(101).syncedAt != null, "$links")
        val first = runs().first()
        assertEquals("links", first.first)
        assertTrue(("request 101" to "First synchronisation: status New.") in first.second && first.second.none { it.first?.startsWith("item") == true }, "$first")
        val writes = written(client.get(HELD_PAGE).bodyAsText()).size
        assertEquals(null to "Dry run: ${if (writes == 1) "1 write" else "$writes writes"} held back, nothing was sent.", first.second.last())
        assertTrue("sync: #999: request #999 was not found (HTTP 404)" in err, "$err")

        // The requests did not change: the time of their last sync does not move, though the plan is not empty.
        assertEquals(HELD_PAGE, client.form("/links/101/sync").goesTo().second)
        assertEquals(links.getValue(101).syncedAt, sync.links.all().single { it.request == 101L }.syncedAt)

        // The whole synchronisation refreshes the cache, which stays what the tracker has.
        assertEquals(emptyList(), cached())
        assertEquals(HELD_PAGE, client.form("/sync").goesTo().second)
        assertEquals(items, cached().map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
        assertEquals(0, fake.writeAttempts)
        assertEquals(items, listOf(12L, 13L).map { fake.workItem(PROJECT, it) })
        val whole = runs().first()
        assertEquals("sync", whole.first)
        assertTrue(whole.second.any { it.second.startsWith("Refreshed: 2 work items read") } && whole.second.last().second.startsWith("Dry run: "), "$whole")

        // Nothing to hold back: no note.
        sync.links.change { emptyList() }
        val before = runs().size
        client.form("/links/sync")
        assertEquals(before, runs().size)
        assertTrue("<p class=\"empty\">Nothing to write.</p>" in client.get(HELD_PAGE).bodyAsText())
    }

    /** dry-run R8: the page of what was held back names the operation, says that nothing was sent, lists what the preview lists, and goes back to the page that asked, with its filters; it has no operation before the first. */
    @Test
    fun showsWhatWasHeldBack() = pages { client, sync ->
        val none = client.get(HELD_PAGE).bodyAsText()
        assertTrue("<h1>Writes held back</h1>" in none && "<p class=\"empty\">Nothing was held back since HERMES started.</p>" in none, none)
        assertTrue("<a href=\"/sync\" class=\"button button-secondary\">Back to &quot;Synchronise everything&quot;</a>" in none, none)

        store.replaceProjectCache(API, PROJECT, items, milestones)
        sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
        val preview = client.get("/sync/preview").bodyAsText()
        client.form("/sync")
        val whole = client.get(HELD_PAGE).bodyAsText()
        assertEquals(written(preview), written(whole))
        assertTrue(written(whole).size > 3 && listOf("#12 Export", "marked as related to #13") in written(whole), "${written(whole)}")
        for (part in listOf(
            "<title>Writes held back · HERMES</title>", "<p class=\"muted\">$PROJECT on gitlab.example.org</p>", "<p>Dry run: nothing was sent.</p>",
            "<p class=\"muted\">Synchronised: 2 requests read, 0 failed, 1 sub-request discovered.</p>", "<h2>Dependency run</h2>", "<a href=\"/sync\" class=\"button button-secondary\">Back</a>",
        )) assertTrue(part in whole, "$part\n$whole")
        // The writes by kind, as the preview counts them, under the name of what was held back.
        assertEquals("writes held back" to "${written(whole).size}", figures(whole).first())
        assertEquals(listOf("writes planned") + figures(whole).drop(1).map { it.first }, figures(preview).map { it.first })
        assertEquals(figures(preview).map { it.second }, figures(whole).map { it.second })
        assertEquals(written(whole).size, figures(whole).drop(1).sumOf { it.second.toInt() })
        assertTrue(Regex("<p>Synchronise everything · <span class=\"mono\">[^<]+</span></p>").containsMatchIn(whole), whole)
        // Nothing to confirm in a dry run.
        assertFalse("name=\"confirmed\"" in whole)

        client.form("/links/sync")
        val links = client.get(HELD_PAGE).bodyAsText()
        assertTrue(Regex("<p>Synchronise the requests · <span class=\"mono\">[^<]+</span></p>").containsMatchIn(links), links)
        assertTrue("<a href=\"/links\" class=\"button button-secondary\">Back</a>" in links && "Dependency run" !in links, links)
        assertEquals(written(whole).take(3), written(links))
        // An operation of one kind has its total alone.
        assertEquals(listOf("writes held back" to "3"), figures(links))

        client.form("/links/101/sync", "back" to "view=version")
        val one = client.get(HELD_PAGE).bodyAsText()
        assertTrue(Regex("<p>Synchronise request #101 · <span class=\"mono\">[^<]+</span></p>").containsMatchIn(one) && "<a href=\"/links?view=version\" class=\"button button-secondary\">Back</a>" in one, one)
        assertEquals(written(links), written(one))

        // A failure is listed, as in the preview.
        sync.links.change { listOf(RequestLink(999, listOf(12))) }
        client.form("/links/sync")
        assertTrue("<li>#999: request #999 was not found (HTTP 404)</li>" in client.get(HELD_PAGE).bodyAsText())
    }

    /** dry-run R9: 50 writes are sent; 51 are held back to be confirmed, and sent once they are; a plan that grew past the number agreed asks again, one that shrank is sent; a number that is none confirms nothing, and a dry run does not confirm. */
    @Test
    fun asksAboveFiftyWrites() = runTest {
        dryRun.turn(false)
        val many = (1L..60L).map { item(it, "Item $it") }
        fake.addProject(PROJECT, many)
        fun version(version: String) = (1L..60L).forEach { requests.requests[1000 + it] = Request(1000 + it, "Request $it", "New", "Batch", version) }
        fun linked(count: Long) = (1L..count).map { RequestLink(1000 + it, listOf(it)) }
        // One write for each work item: the label of the version.
        pages(example.copy(dependencies = null, workQueues = null)) { client, sync ->
            suspend fun send(vararg fields: Pair<String, String>, to: String = "/links/sync"): Pair<String?, Int> {
                val before = fake.writeAttempts
                return client.form(to, *fields).goesTo().second to fake.writeAttempts - before
            }
            version("0.1")
            sync.links.change { linked(50) }
            assertEquals("/links" to 50, send())

            version("0.2")
            sync.links.change { linked(51) }
            assertEquals(HELD_PAGE to 0, send())
            val page = client.get(HELD_PAGE).bodyAsText()
            for (part in listOf(
                "<p>Nothing was sent yet: more than 50 writes are planned. Read the list, then confirm; the tracker notifies the people concerned.</p>",
                "<form action=\"/links/sync\" method=\"post\">", "<input type=\"hidden\" name=\"confirmed\" value=\"51\">", "<button type=\"submit\">Write these 51 changes to the tracker</button>",
            )) assertTrue(part in page, "$part\n$page")
            assertFalse("Dry run: nothing was sent." in page)
            assertEquals("writes held back" to "51", figures(page).first())
            assertEquals(51, written(page).size)
            assertEquals(null to "51 writes to confirm, nothing was sent.", runs().first().second.last())

            // Nothing agreed to: no number, a text, a number that the plan outgrew.
            for (confirmed in listOf("", "many", "-51", "50")) assertEquals(HELD_PAGE to 0, send("confirmed" to confirmed), confirmed)
            sync.links.change { linked(52) }
            assertEquals(HELD_PAGE to 0, send("confirmed" to "51"))
            assertTrue("Write these 52 changes to the tracker" in client.get(HELD_PAGE).bodyAsText())
            // In a dry run, a confirmation is a synchronisation like another.
            dryRun.turn(true)
            assertEquals(HELD_PAGE to 0, send("confirmed" to "52"))
            assertFalse("Write these" in client.get(HELD_PAGE).bodyAsText())
            dryRun.turn(false)
            // A plan that shrank is sent.
            sync.links.change { linked(51) }
            assertEquals("/links" to 51, send("confirmed" to "52"))
            assertTrue("Work items: 51 changed, 0 failed" in client.notice("/links")!!)

            // The whole synchronisation and the one of a row ask the same way.
            version("0.3")
            assertEquals(HELD_PAGE to 0, send(to = "/sync"))
            assertTrue("<form action=\"/sync\" method=\"post\">" in client.get(HELD_PAGE).bodyAsText())
            assertEquals("/sync" to 51, send("confirmed" to "51", to = "/sync"))
            requests.requests[2000] = Request(2000, "All", "New", "Batch", "0.4")
            sync.links.change { listOf(RequestLink(2000, (1L..12L).toList())) }
            assertEquals(HELD_PAGE to 0, send("back" to "view=version", to = "/links/2000/sync"))
            val row = client.get(HELD_PAGE).bodyAsText()
            // 12 labels and the 66 pairs of the 12 work items.
            assertTrue("<form action=\"/links/2000/sync\" method=\"post\">" in row && "name=\"confirmed\" value=\"78\"" in row && "<input type=\"hidden\" name=\"back\" value=\"view=version\">" in row, row)
            assertEquals("/links?view=version" to 78, send("confirmed" to "78", "back" to "view=version", to = "/links/2000/sync"))
        }
    }

    /** dry-run R10: the lines of both texts from the first that differs to the last that differs; a row that changes a description shows them folded, a side without such a line saying "nothing". */
    @Test
    fun showsTheLinesThatDiffer() {
        assertEquals("old 1\nold 2" to "new", differingLines("a\nold 1\nold 2\nz", "a\nnew\nz"))
        assertEquals("" to "b\nc", differingLines("a", "a\nb\nc"))
        assertEquals("" to "a", differingLines("a\nb", "a\na\nb"))
        assertEquals("b" to "", differingLines("a\nb\nc", "a\nc"))
        assertEquals("" to "a", differingLines("", "a"))
        assertEquals("" to "", differingLines("a\nb", "a\nb"))
        pages { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            client.form("/links/sync")
            val html = client.get(HELD_PAGE).bodyAsText()
            assertTrue("<details>" in html && "<summary>Description</summary>" in html && Regex("<p>Before</p>\\s*<p>nothing</p>\\s*<p>After</p>\\s*<pre>").containsMatchIn(html), html)
            val after = Regex("<pre>(.*?)</pre>", RegexOption.DOT_MATCHES_ALL).find(html)!!.groupValues[1]
            assertTrue("### Steering" in after && "Goal" !in after, after)
        }
    }

    /** dry-run R11: the edit of a work item, its closing, the edit of its blockers and its categorisation say what they would have written, send nothing and leave the cache; a form that asks for nothing says so as usual, and one that is wrong is refused as usual. */
    @Test
    fun anEditSaysWhatItWouldWrite() = pages { client, _ ->
        store.replaceProjectCache(API, PROJECT, items, milestones)
        fake.addLink(PROJECT, 12, Link(50, 13, 1, LinkType.RELATES_TO))
        val before = cached()
        val answer = client.form("/work-items/12?label=x", "addLabels" to "seen", "removeLabels" to "state::ready", "milestone" to "0.2", "assignee" to "2")
        assertEquals(HttpStatusCode.SeeOther to "/work-items?label=x", answer.goesTo())
        assertEquals("Dry run, nothing was sent. #12: labels added: seen; labels removed: state::ready; milestone 0.1 → 0.2; assignees ana → ben.", client.notice("/work-items"))
        // The blocking link that replaces the "relates to" link is one change.
        client.form("/work-items/12", "manageBlockers" to "1", "addBlockers" to "13")
        assertEquals("Dry run, nothing was sent. #12: description updated; blocked by #13.", client.notice("/work-items"))
        client.form("/work-items/13", "milestone" to "0.1")
        assertEquals("Dry run, nothing was sent. #13: milestone - → 0.1.", client.notice("/work-items"))
        client.form("/work-items/13")
        assertEquals("#13: nothing to change.", client.notice("/work-items"))
        client.form("/work-items/13", "closing" to "close")
        assertEquals("Dry run, nothing was sent. #13: closed.", client.notice("/work-items"))

        client.form("/categorisation/13", "label" to "priority::2")
        assertEquals("Dry run, nothing was sent. #13: labels added: priority::2.", client.notice("/categorisation"))
        assertEquals(HttpStatusCode.NotFound, client.form("/work-items/99", "addLabels" to "x").status)

        assertEquals(before, cached())
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
        // A blocker taken away, once it was there, and a work item reopened, once it was closed.
        dryRun.turn(false)
        client.form("/work-items/12", "manageBlockers" to "1", "addBlockers" to "13")
        assertEquals("#12 changed.", client.notice("/work-items"))
        client.form("/work-items/13", "closing" to "close")
        dryRun.turn(true)
        client.form("/work-items/12", "manageBlockers" to "1", "shownBlockers" to "13")
        assertEquals("Dry run, nothing was sent. #12: description updated; no longer linked to #13.", client.notice("/work-items"))
        client.form("/work-items/13", "closing" to "reopen")
        assertEquals("Dry run, nothing was sent. #13: reopened.", client.notice("/work-items"))
    }

    /** dry-run R12: the form of several work items leads to the page of what was held back: a row for each work item that would change, the count of the others, the way back with its filters. */
    @Test
    fun aBulkEditListsItsRows() = pages { client, _ ->
        store.replaceProjectCache(API, PROJECT, items, milestones)
        val answer = client.form("/work-items/bulk?state=all", "item" to "12", "item" to "13", "milestone" to "0.1")
        assertEquals(HttpStatusCode.SeeOther to HELD_PAGE, answer.goesTo())
        val html = client.get(HELD_PAGE).bodyAsText()
        assertEquals(listOf(listOf("#13 Import", "Milestone - → 0.1.")), written(html))
        for (part in listOf(
            "<p class=\"muted\">1 already as asked.</p>", "<p>Dry run: nothing was sent.</p>", "<a href=\"/work-items?state=all\" class=\"button button-secondary\">Back</a>",
        )) assertTrue(part in html, "$part\n$html")
        assertEquals(listOf("write held back" to "1"), figures(html))
        assertTrue(Regex("<p>Change the selected work items · <span class=\"mono\">[^<]+</span></p>").containsMatchIn(html), html)
        assertEquals(0 to items, fake.writeAttempts to cached().map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
        // Nothing asked: the notice of the form, as with the mode off.
        assertEquals("/work-items", client.form("/work-items/bulk", "item" to "12").goesTo().second)
        assertEquals("Nothing to change: select work items and say what to change.", client.notice("/work-items"))
    }

    /** dry-run R13: the forms of the milestones and of the themes say what they would have written, 20 labels at most, after their usual checks; nothing is sent and the cache is not read again. */
    @Test
    fun milestonesAndThemesSayWhatTheyWouldWrite() {
        val family = (1..21).map { Label(100L + it, if (it == 1) "theme:reports" else "theme:reports:part$it", null, true) }
        val withLabels = object : DeliveryTracker by connector {
            override suspend fun labels() = family
        }
        pages(connector = withLabels) { client, _ ->
            store.replaceProjectCache(API, PROJECT, items, milestones)
            suspend fun said(path: String, vararg fields: Pair<String, String>): String? {
                assertEquals(HttpStatusCode.SeeOther, client.form(path, *fields).status, path)
                val page = "/" + path.split('/')[1]
                // A form that was refused says so in an alert (application-theme R27).
                return client.get(page).bodyAsText().let { html -> noticeOf(html)?.let(::visible) }
            }
            assertEquals("Dry run, nothing was sent. The milestone 0.3 would be created.", said("/milestones", "title" to "0.3"))
            assertEquals(
                "Dry run, nothing was sent. Milestone 0.1: title 0.1 → 0.1.0; start date - → 2026-04-01; due date 2026-06-30 → -; description updated; closed.",
                said("/milestones/1", "title" to "0.1.0", "startDate" to "2026-04-01", "dueDate" to "", "description" to "First", "state" to "close"),
            )
            assertEquals("Dry run, nothing was sent. Milestone 0.2: nothing to change.", said("/milestones/2", "title" to "0.2"))
            // The checks of the form come first.
            assertEquals("failed: " + message("milestones.noTitle"), said("/milestones", "title" to " "))

            assertEquals("Dry run, nothing was sent. The label theme:fresh would be created.", said("/themes", "name" to "fresh"))
            val renamed = said("/themes/rename", "theme" to "reports", "name" to "figures")!!
            assertTrue(renamed.startsWith("Dry run, nothing was sent. Labels that would be renamed: theme:reports → theme:figures, theme:reports:part2 → theme:figures:part2, "), renamed)
            assertTrue(renamed.endsWith("theme:reports:part20 → theme:figures:part20 and 1 more."), renamed)
            val deleted = said("/themes/delete", "theme" to "reports", "confirm" to "yes")!!
            assertTrue(deleted.startsWith("Dry run, nothing was sent. Labels that would be deleted: theme:reports, theme:reports:part2, ") && deleted.endsWith(" and 1 more."), deleted)
            assertEquals("failed: " + message("themes.notConfirmed", "theme:reports"), said("/themes/delete", "theme" to "reports"))
        }
        assertEquals(0 to milestones, fake.writeAttempts to store.milestones(API, PROJECT).sortedBy { it.id })
        assertEquals(emptyList(), err)
    }

    /** dry-run R6: a synchronisation reads each request once and plans once, held back or sent: the trackers are read as before the mode existed, and no more. */
    @Test
    fun readsOnce() = runTest {
        var read = 0
        requests.onRead = { read++ }
        val watched = Watched(connector)
        pages(connector = watched) { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
            client.form("/sync")
            // The request and its sub-request; the refresh and the plan of the run.
            assertEquals(2 to 2, read to watched.asked.count { it == "read all" })
            for (once in listOf("read 12", "read 13", "links 12", "links 13")) assertEquals(1, watched.asked.count { it == once }, "$once: ${watched.asked}")

            dryRun.turn(false)
            read = 0
            watched.asked.clear()
            client.form("/sync")
            // As version 0.1.0: the refresh, the plan of the run and the refresh after its writes.
            assertEquals(2 to 3, read to watched.asked.count { it == "read all" })
        }
    }

    /** dry-run R1: the mode turned on while a synchronisation sends stops it: the writes already sent stay, the others fail with the sentence of the lock and are listed as failed. */
    @Test
    fun turningItOnStopsASynchronisation() = runTest {
        dryRun.turn(false)
        val stopping = object : DeliveryTracker by connector {
            override suspend fun update(number: Long, change: WorkItemChange) = connector.update(number, change).also { dryRun.turn(true) }
        }
        pages(connector = stopping) { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
            assertEquals("/links", client.form("/links/sync").goesTo().second)
            assertTrue("Work items: 1 changed, 1 failed; related marks added: 0." in client.failure("/links")!!)
            assertEquals(1, fake.writeAttempts)
            assertEquals(listOf("sync: work item #13: ", "sync: related #12 and #13: ").map { "${it}the dry run is on: nothing is written to the trackers" }, err)
        }
    }
}
