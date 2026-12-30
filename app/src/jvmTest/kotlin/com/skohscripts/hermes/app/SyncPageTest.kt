package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.RequestInfo
import com.skohscripts.hermes.core.dependencies.RunDuration
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class SyncPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("sync-test").resolve("hermes.db"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, listOf(item(12, "Export"), item(13, "Import"))) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), descriptionWrites(example, store), retries = 0)
    private val requests = StubRequests(
        mutableMapOf(101L to Request(101, "Export for all", "New", "Batch A", "0.2"), 102L to Request(102, "Old import", "Resolved", "Batch A", "0.1")),
        emptyMap(),
    )
    private val err = mutableListOf<String>()

    /** The time a progress page reads, and the instant a duration is kept at: a minute later at each one. */
    private val ticks = TestTimeSource()
    private var kept = Instant.parse("2026-03-01T09:00:00Z")

    /** What the tests do when the synchronisation reads the work items of the project or changes one: the tracker is asked after it. */
    private var onTracker: suspend () -> Unit = {}
    /** What the tests do when a page reads the labels of the project. */
    private var onLabels: () -> Unit = {}
    private val watched = object : DeliveryTracker by tracker {
        override suspend fun labels(): List<Label> {
            onLabels()
            return tracker.labels()
        }

        override suspend fun workItems(): List<WorkItem> {
            onTracker()
            return tracker.workItems()
        }

        override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
            onTracker()
            return tracker.update(number, change)
        }
    }

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, title: String, description: String = "Goal", vararg labels: String) =
        WorkItem(number, title, WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", description, labels.toList(), projectId = 1)

    /** The pages; a synchronisation is waited for to its end, unless a test gives it less [patience] (dependencies R41). */
    private fun pages(
        profile: Profile = example,
        requests: StubRequests? = this.requests,
        patience: Duration = Duration.INFINITE,
        restart: Restart = Restart(CompletableDeferred()),
        dryRun: DryRun = writing(profile, store),
        check: suspend (HttpClient, LinkSync) -> Unit,
    ) = testApplication {
        // One time for every sync of a test: the block it stamps does not change with the minute the test runs at.
        val sync = LinkSync(profile, store, dryRun, requests, err::add, watched, clock = { Instant.parse("2026-03-01T09:00:00Z") })
        application {
            val notice = Notice()
            restart.syncing = sync.syncing
            restartRoutes(restart, notice, window = true)
            syncPage(profile, store, notice, sync, watched, err::add, dryRun, patience = patience, ticks = ticks, now = { kept.also { kept = it.plusSeconds(60) } })
            dryRunPages(listOf(Reached(profile, watched, dryRun)), store, notice)
        }
        check(createClient { followRedirects = false }, sync)
    }

    /** What the progress page says of the step and of the time spent, and its bar with what follows it. */
    private fun status(html: String) = Regex("<p role=\"status\">([^<]*)</p>").find(html)!!.groupValues[1]

    private fun bar(html: String) = Regex("<p>(<progress[^>]*></progress>[^<]*)</p>").find(html)!!.groupValues[1]

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/sync").bodyAsText())?.groupValues?.get(1)?.replace("&quot;", "\"")

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure() = Regex("$FAILED_NOTICE(.*?)</p>").find(get("/sync").bodyAsText())?.groupValues?.get(1)?.replace("&quot;", "\"")

    private fun blockedBy(number: Long) = fake.workItem(PROJECT, number).description.substringAfter("## Blocked by", "")

    /** The card of figures of a page: each name with its number. */
    private fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span></dd>").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()

    /** What the page "Synchronise" says it does, step by step. */
    private fun steps(html: String) = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringAfter("<h2>What it does</h2>").substringBefore("</ol>")).map { visible(it.groupValues[1]) }.toList()

    /** dependencies R29: a request is known from its link once read, resolved by its closing date or its status; another one that a description declares is read from the request tracker, and left out when it cannot be. */
    @Test
    fun gathersWhatIsKnownOfTheRequests() = runTest {
        val links = listOf(
            RequestLink(101, listOf(12), subject = "Export", status = "Resolved in 0.2", batch = "Batch A", version = "0.2", syncedAt = "T1"),
            RequestLink(102, status = "New", closedAt = "2026-02-01T10:00:00Z", syncedAt = "T1"),
            RequestLink(103, status = "New", syncedAt = "T1"),
            RequestLink(104, listOf(12), status = "Resolved"),
        )
        val descriptions = listOf("Goal\n\n## Blocked by\n\n| #103 | Request | - | - | **blocking** |\n| #105 | Request | - | - | **blocking** |\n| #106 | Request | - | - | lifted |", "No section")
        requests.requests[105] = Request(105, "By hand", "Closed", "Batch Z", "9.0")
        val fromLinks = mapOf(
            101L to RequestInfo("0.2", "Resolved in 0.2", done = true, subject = "Export", batch = "Batch A"),
            102L to RequestInfo("", "New", done = true),
            103L to RequestInfo("", "New"),
        )
        val known = knownRequests(links, descriptions, example.dependencies!!, listOf("Resolved", "Closed"), requests, GitLabTracker.WORK_ITEM_LINK, example.requestLink)
        assertEquals(fromLinks + (105L to RequestInfo("9.0", "Closed", done = true, subject = "By hand", batch = "Batch Z")), known)
        // Without the key of the request tracker, the links alone.
        assertEquals(fromLinks, knownRequests(links, descriptions, example.dependencies!!, listOf("Resolved", "Closed"), null, GitLabTracker.WORK_ITEM_LINK, example.requestLink))
    }

    /**
     * dry-run R4: while a synchronisation would write words of the example, the card of the dry run names them in its three states, a line for each key, which leads to its field for who may
     * change it: the labels of the run, then, with a request tracker of one's own, those of the links and the names that the steering shows. None once they are replaced or borne by a work item.
     */
    @Test
    fun namesTheWordsOfTheExample() {
        // The profile as a start reads it, compared with the example (skeleton R25).
        val first = example.copy(example = example)
        val configured = first.copy(requestTracker = first.requestTracker!!.copy(apiUrl = "https://support.example.com"))
        val priorities = first.priorities!!
        val ofTheRun = listOf(
            "dependencies.priorityScale: priority::1, priority::2, priority::3, priority::4", "dependencies.blockedLabel: state::blocked", "dependencies.fallbackState: state::ready",
        )
        val ofTheLinks = listOf("requestTracker.versionLabelPrefix: version:", "priorities.arbitrateLabel: to-arbitrate", "priorities.stakeholders: Amy Lind, Bo Chen, Cy Moreau")
        var card = ""
        fun named(profile: Profile, dryRun: DryRun = writing(profile, store)): List<String> {
            pages(profile, dryRun = dryRun) { client, _ -> card = client.get("/sync").bodyAsText().substringAfter("id=\"dry-run\"").substringBefore("</section>") }
            val lines = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(card).map { visible(it.groupValues[1]).replace(" :", ":") }.toList()
            assertEquals(lines.isNotEmpty(), "The profile still holds words of the example, which a synchronisation writes to the tracker:" in visible(card), card)
            return lines
        }
        for (dryRun in listOf(DryRun(store, first.deliveryTracker, forced = true), DryRun(store, first.deliveryTracker), writing(first, store))) {
            assertEquals(ofTheRun, named(first, dryRun))
            assertTrue("<a href=\"/settings#v:dependencies.blockedLabel\"><code>dependencies.blockedLabel</code></a>" in card, card)
        }
        assertEquals(ofTheRun + ofTheLinks, named(configured))
        assertEquals(ofTheRun + ofTheLinks.dropLast(1), named(configured.copy(priorities = priorities.copy(steeringBlock = null))))
        // The profile of the demo and of every other test: compared with nothing.
        assertEquals(emptyList(), named(example))

        val mine = first.dependencies!!.copy(priorityScale = listOf("P1", "priority::2"), blockedLabel = "Blocked", fallbackState = null)
        assertEquals(listOf("dependencies.priorityScale: priority::2"), named(first.copy(dependencies = mine)))
        store.replaceProjectCache(API, PROJECT, listOf(item(12, "Export", "", "priority::3", "version:1.0"), item(13, "Import", "", "state::blocked", "state::ready")), emptyList())
        assertEquals(ofTheLinks.drop(1), named(configured))

        // The names go to the requests too, which HERMES may write beside work items that it only reads.
        val section = SteeringSectionSettings(MarkerSettings("<!-- S -->", "<!-- /S -->"), listOf("Closed"))
        val requestsOnly = configured.copy(requestTracker = configured.requestTracker!!.copy(steeringSection = section), priorities = priorities.copy(steeringBlock = null))
        runTest {
            val reading = giving(Capability.entries.toSet() - Capability.WRITES)
            suspend fun written(profile: Profile, tracker: DeliveryTracker) = Reached(profile, tracker, writing(profile, store)).let { it.wordsWritten(store, it) }
            suspend fun ofTheRequests(profile: Profile) = requestsOf(profile, reading, writing(profile, store)).let { it.wordsWritten(store, Reached(profile, reading, writing(profile, store)), it) }
            assertEquals(listOf("Amy Lind", "Bo Chen", "Cy Moreau"), ofTheRequests(requestsOnly).map { it.text })
            assertEquals(emptyList(), written(requestsOnly, reading) + ofTheRequests(configured) + ofTheRequests(requestsOnly.copy(requestTracker = requestsOnly.requestTracker!!.copy(apiUrl = first.requestTracker!!.apiUrl))))
            assertEquals(emptyList(), written(configured, reading))
            val words = written(configured, tracker)
            fun links(profile: Profile, viewer: Viewer?) = "<a " in createHTML().div { writtenWords(words, profile, viewer) }
            assertTrue(links(configured, null) && links(configured, Viewer("Lead", setOf(Permission.ADMIN_SETTINGS), open = false)))
            assertFalse(links(configured, Viewer("Reader", setOf(Permission.PROJECT_MANAGE, Permission.OWN_SETTINGS), open = false)))
            // A profile that lists its trackers has these fields too.
            assertTrue(links(configured.copy(deliveryTracker = configured.deliveryTracker.copy(name = "app")), null))
        }
    }

    /** dry-run R8: in the preview and in what was held back, a label that a write adds and that the project does not have is marked in its row, and a line counts these labels, each once; the project is asked for those that no cached work item bears alone, and what it answers in place of its labels is said. */
    @Test
    fun marksTheLabelsThatTheProjectDoesNotHave() = pages(dryRun = DryRun(store, example.deliveryTracker)) { client, sync ->
        var asked = 0
        onLabels = { asked++ }
        val items = listOf(item(12, "Export"), item(13, "Import"))
        store.replaceProjectCache(API, PROJECT, items, emptyList())
        sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
        client.post("/sync")

        /** The line that counts, then the labels marked in each row, the same on the two pages. */
        suspend fun said(): Pair<String?, List<String>> {
            val (preview, held) = listOf("/sync/preview", HELD_PAGE).map { address ->
                val html = client.get(address).bodyAsText()
                val line = Regex("<p>([^<]*(?:in the project: the tracker would create|labels of the project could not be read)[^<]*)</p>").find(html)?.groupValues?.get(1)
                line to Regex("<span class=\"sub\"><span class=\"chip chip-short\">not in the project</span>([^<]*)</span>").findAll(html).map { it.groupValues[1].trim() }.toList()
            }
            assertEquals(preview, held)
            return held
        }
        val rows = listOf("version:0.2", "version:0.2", "state::blocked", "state::blocked")
        assertEquals("2 labels do not exist in the project: the tracker would create them." to rows, said())
        // The project may have a label that no work item bears.
        tracker.createLabel("state::blocked", "#6699cc")
        assertEquals("1 label does not exist in the project: the tracker would create it." to rows.take(2), said())
        onLabels = { throw TrackerException(TrackerError.AccessDenied("the labels")) }
        assertEquals("The labels of the project could not be read: ${TrackerError.AccessDenied("the labels").message}" to emptyList(), said())
        // Everything is known from the cache: the tracker is not asked.
        store.replaceProjectCache(API, PROJECT, items + item(14, "Old", "", "version:0.2", "state::blocked"), emptyList())
        assertEquals(null to emptyList(), said())
        assertEquals(4, asked)
    }

    /** dependencies R44: with the option of the profile, the preview shows the milestone that the synchronisation would create, then the synchronisation creates it, due from its day, sets it, and the history has both. */
    @Test
    fun createsTheMilestoneOfARelease() = pages(example.copy(dependencies = example.dependencies!!.copy(createMissingReleases = true))) { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12), status = "New", version = "0.2", syncedAt = "T1")) }
        // 50 working days after Sunday 1 March 2026.
        val created = "milestone \"v0.2 - maintenance\" created, due 2026-05-08"
        assertTrue(created in visible(client.get("/sync/preview").bodyAsText()))
        assertEquals(0, fake.writeAttempts)
        client.post("/sync")
        assertEquals(listOf("v0.2 - maintenance" to "2026-05-08"), tracker.milestones().map { it.title to it.dueDate })
        assertEquals("v0.2 - maintenance", fake.workItem(PROJECT, 12).milestone)
        val said = store.history(API, PROJECT, 100).map { it.text }
        assertTrue(created in said && said.any { it.startsWith("propagation: milestone \"v0.2 - maintenance\"") }, "$said")
    }

    /** desktop R13: HERMES does not restart while a synchronisation is not over, though the request that started it was answered, and says why; once it is over HERMES restarts, and no other one starts. */
    @Test
    fun doesNotRestartDuringASynchronisation() {
        val ending = CompletableDeferred<Ending>()
        pages(patience = Duration.ZERO, restart = Restart(ending)) { client, sync ->
            val reached = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            requests.onRead = {
                reached.complete(Unit)
                gate.await()
            }
            suspend fun restart() = client.post("/restart").headers[HttpHeaders.Location]
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            client.post("/sync")
            reached.await()
            assertEquals("/settings", restart())
            assertEquals("HERMES did not restart: a synchronisation is not over. Try again once it ends.", client.failure())
            gate.complete(Unit)
            withTimeout(30.seconds) { while (sync.syncing.isLocked) delay(20) }
            assertEquals("/restart", restart())
            val refused = client.post("/sync")
            assertEquals(HttpStatusCode.ServiceUnavailable to "HERMES is restarting, and nothing was done. Go back and try again in a moment.", refused.status to refused.bodyAsText())
            assertFalse(ending.isCompleted)
            assertEquals(HttpStatusCode.OK, client.get("/restart").status)
            assertEquals(Ending.RESTART, ending.await())
        }
    }

    /** dependencies R41, R42: a synchronisation that outlasts the wait is followed on its page and goes on to its end, a second one starts none, and one that stops says why; the page names each step in turn and the time spent, loads itself again, and leads to where the synchronisation ended. */
    @Test
    fun followsALongSynchronisation() {
        pages(patience = Duration.ZERO) { client, sync ->
            suspend fun progress() = client.get("/sync/progress")
            suspend fun ended() = withTimeout(30.seconds) {
                while (progress().status != HttpStatusCode.SeeOther) delay(20)
                progress().headers[HttpHeaders.Location]
            }
            // None ran since the start: the page leads to "Synchronise".
            assertEquals(HttpStatusCode.SeeOther to "/sync", progress().let { it.status to it.headers[HttpHeaders.Location] })

            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            val reached = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val steps = mutableListOf<String>()
            suspend fun step() {
                steps += status(progress().bodyAsText()).substringBefore(".")
            }
            requests.onRead = {
                step()
                reached.complete(Unit)
                gate.await()
            }
            onTracker = { step() }
            val answer = client.post("/sync")
            assertEquals(HttpStatusCode.SeeOther to "/sync/progress", answer.status to answer.headers[HttpHeaders.Location])
            reached.await()
            ticks += 65.seconds
            val page = progress().bodyAsText()
            for (part in listOf(
                "<title>Synchronisation in progress · HERMES</title>", "<meta content=\"2\" http-equiv=\"refresh\">", "<h1>Synchronisation in progress</h1>",
                "<a href=\"/sync\" aria-current=\"true\">Synchronise</a>", "<a href=\"/sync\" class=\"button button-secondary\">Back to Synchronise</a>",
                "<p>The synchronisation goes on if you leave this page: its result is in the sync log.</p>",
            )) assertTrue(part in page, "$part\n$page")
            assertEquals("Reading the requests. Started 1 min 05 s ago.", status(page))
            assertEquals("<progress max=\"100\" aria-label=\"Progress of the synchronisation\"></progress> No earlier run to learn from: the time left is shown from the next one.", bar(page))

            // Another one starts none, and the page "Synchronise" names the one that runs in place of its buttons.
            val second = client.post("/sync")
            assertEquals(HttpStatusCode.SeeOther to "/sync/progress", second.status to second.headers[HttpHeaders.Location])
            val home = client.get("/sync").bodyAsText()
            assertTrue("A synchronisation is running. <a href=\"/sync/progress\" class=\"button button-secondary\">Follow it</a>" in home && "<form action=\"/sync\"" !in home, home)
            assertEquals(null, client.notice())

            gate.complete(Unit)
            assertEquals("/sync", ended())
            assertEquals(
                listOf("Reading the requests", "Reading the project", "Planning the dependency run", "Sending the writes", "Reading the project again"),
                steps.filterIndexed { index, step -> index == 0 || steps[index - 1] != step },
            )
            // One synchronisation ran, and its notice waited for the page.
            assertEquals(1, store.history(API, PROJECT, 100).map { it.run }.distinct().size)
            val after = client.get("/sync").bodyAsText()
            assertTrue("<p role=\"status\">Synchronised: 1 request read" in after && "<form action=\"/sync\"" in after && "A synchronisation is running." !in after, after)

            // One that stops on an error nobody expected says so where its result would be, and on the standard error.
            requests.onRead = {}
            onTracker = { error("the disk is full") }
            client.post("/sync")
            assertEquals("/sync", ended())
            assertEquals("The synchronisation stopped: the disk is full. The sync log says what was done.", client.failure())
            assertTrue("sync: the disk is full" in err, "$err")
            // The class of one that says nothing is for the standard error alone (providers R5).
            onTracker = { throw IllegalStateException() }
            client.post("/sync")
            assertEquals("/sync", ended())
            assertEquals("The synchronisation stopped: an unexpected error. The sync log says what was done.", client.failure())
            assertTrue("sync: IllegalStateException" in err, "$err")
        }
    }

    /** dependencies R43: a synchronisation that went to its end keeps how long it lasted under its kind, one whose refresh failed keeps nothing, and the next one of the kind shows the time left from their mean, then that it is late. */
    @Test
    fun learnsHowLongASynchronisationLasts() {
        pages { client, sync ->
            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            var shown = ""

            /** A synchronisation that lasts [seconds], and what its page showed at the end of its first reading of the project. */
            suspend fun lasting(seconds: Int): String {
                var first = true
                onTracker = {
                    if (first) {
                        first = false
                        ticks += seconds.seconds
                        shown = client.get("/sync/progress").bodyAsText()
                    }
                }
                client.post("/sync")
                return bar(shown)
            }
            fun kept() = store.setting(API, PROJECT, "sync.durations")?.let { Json.decodeFromString<List<RunDuration>>(it) }.orEmpty().map { it.kind to it.seconds }

            assertEquals("<progress max=\"100\" aria-label=\"Progress of the synchronisation\"></progress> No earlier run to learn from: the time left is shown from the next one.", lasting(240))
            assertEquals("Reading the project. Started 4 min 00 s ago.", status(shown))
            assertEquals(listOf("sent" to 240.0), kept())
            assertEquals("<progress max=\"100\" value=\"41\" aria-label=\"Progress of the synchronisation\"></progress> About 2 min 20 s left: the earlier runs lasted 4 min 00 s on average.", lasting(100))
            // The mean of 240 and 100 seconds is spent: the bar stays short of its end.
            assertEquals("<progress max=\"100\" value=\"99\" aria-label=\"Progress of the synchronisation\"></progress> Longer than the earlier runs, which lasted 2 min 50 s on average.", lasting(200))
            assertEquals(listOf("sent" to 240.0, "sent" to 100.0, "sent" to 200.0), kept())

            // A refresh that fails keeps nothing: its duration says nothing of a whole synchronisation.
            fake.fault = Fault.Status(500)
            lasting(999)
            assertEquals(3, kept().size)
            fake.fault = null

            // What the dry run holds back ends sooner: its durations are kept, and read, apart.
            writing(example, store).turn(true)
            assertTrue(lasting(50).endsWith("No earlier run to learn from: the time left is shown from the next one."), shown)
            assertEquals("<progress max=\"100\" value=\"40\" aria-label=\"Progress of the synchronisation\"></progress> About 30 s left: the earlier runs lasted 50 s on average.", lasting(20))
            assertEquals(listOf("sent" to 240.0, "sent" to 100.0, "sent" to 200.0, "planned" to 50.0, "planned" to 20.0), kept())
        }
    }

    /** dependencies R30: the request sync, the refresh, then the run, their sentences in one notice and the cache as the tracker is after the writes; a failed refresh leaves the run out; a profile without dependency settings has no run. The page says its steps, and why this profile leaves one out. */
    @Test
    fun synchronisesEverything() {
        pages { client, sync ->
            val page = client.get("/sync").bodyAsText()
            for (part in listOf(
                "<title>Synchronise · HERMES</title>", "<h1>Synchronise everything</h1>", "<a href=\"/sync\" aria-current=\"page\">Synchronise</a>",
                "<form action=\"/sync\" method=\"post\">", "<button type=\"submit\" class=\"button-primary\">Synchronise everything</button>",
                "<a href=\"/sync/preview\" class=\"button button-secondary\">Preview the synchronisation</a>",
            )) assertTrue(part in page, "$part\n$page")
            // The two buttons stand beside the title, before the state of the dry run and the steps.
            val beside = page.replace(Regex(">\\s+<"), "><").substringAfter("<div class=\"title-row\">").substringBefore("<h2")
            assertTrue(
                "<div class=\"actions\"><form action=\"/sync\" method=\"post\"><button type=\"submit\" class=\"button-primary\">Synchronise everything</button></form>" +
                    "<a href=\"/sync/preview\" class=\"button button-secondary\">Preview the synchronisation</a></div>" in beside,
                beside,
            )
            assertEquals(1, Regex("<form action=\"/sync\" method=\"post\">").findAll(page).count())
            assertEquals(
                listOf(
                    "Reads the linked requests and writes what they change on the work items.", "Refreshes the cache.",
                    "Runs the dependency run: request blockers of the links, ancestor labels and must-have milestone, native links, releases and priorities, blocked-by sections, blocked state.",
                ),
                steps(page),
            )
            assertEquals(HttpStatusCode.Forbidden, client.post("/sync") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
            assertEquals(0, fake.writeAttempts)

            sync.links.change { listOf(RequestLink(101, listOf(12))) }
            val answer = client.post("/sync")
            assertEquals(HttpStatusCode.SeeOther to "/sync", answer.status to answer.headers[HttpHeaders.Location])
            val notice = client.notice()!!
            assertTrue(notice.startsWith("Synchronised: 1 request read, 0 failed, 0 sub-requests discovered. Work items: 1 changed, 0 failed; related marks added: 0. Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed. Dependency run: "), notice)
            assertTrue(Regex("Dependency run: (\\d+) writes sent, 0 failed \\(1 request blockers, 0 ancestor labels and must-have milestone, \\d+ native links, \\d+ propagation, \\d+ blocked-by sections, 1 derived states\\)\\.$").containsMatchIn(notice), notice)
            assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in blockedBy(12), blockedBy(12))
            assertTrue("state::blocked" in fake.workItem(PROJECT, 12).labels)
            // The cache is the tracker after the writes.
            // The cache holds what the tracker holds, and the entry days it records itself (storage R19): #12 is blocked from this run on.
            val cached = store.workItems(API, PROJECT).sortedBy { it.number }
            assertEquals(listOf(12L, 13L).map { fake.workItem(PROJECT, it) }, cached.map { it.copy(releaseSince = null, stateSince = null, blockedSince = null) })
            assertEquals(listOf(true, false), cached.map { it.blockedSince != null })
            // The notes of the run go to the standard error, and nothing else did.
            assertTrue(err.isNotEmpty() && err.all { it.startsWith("sync: note: ") }, "$err")

            client.post("/sync")
            assertTrue(client.notice()!!.endsWith("Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed. Dependency run: nothing to write."))

            // A refresh that fails is said, with what to do about it, and the run is left out.
            fake.fault = Fault.Status(500)
            client.post("/sync")
            val failed = client.failure()!!
            assertTrue(failed.endsWith("The refresh failed: the tracker answered HTTP 500. The cache is as it was.<br>The tracker has a problem of its own. Try again later.") && "Dependency run" !in failed, failed)
            assertTrue(err.any { it.startsWith("sync: The refresh failed: ") }, "$err")
        }
        pages(example.copy(dependencies = null, workQueues = null)) { client, _ ->
            fake.fault = null
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[2].endsWith("blocked state. The profile has no dependency settings: the dependency run is left out.") && "/sync/preview" in page, page)
            client.post("/sync")
            assertTrue(client.notice()!!.endsWith("Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed."))
            assertTrue("<p>The profile has no dependency settings: the dependency run is left out.</p>" in client.get("/sync/preview").bodyAsText())
        }
        // The requests are left out without the key of their tracker, and without a request tracker.
        pages(requests = null) { client, _ ->
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[0].endsWith("on the work items. No key for the request tracker: HERMES reads none of its requests. Settings") && "<a href=\"/settings#secrets\">Settings</a></span>" in page, page)
        }
        pages(example.copy(requestTracker = null), requests = null) { client, _ ->
            val page = client.get("/sync").bodyAsText()
            assertTrue(steps(page)[0].endsWith("on the work items. The profile names no request tracker: the requests are left out."), page)
        }
    }

    /** dependencies R32: with a profile in French, the preview and the history say each write of the run in French. */
    @Test
    fun wordsTheWritesInTheLanguageOfTheProfile() = pages { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12))) }
        val said = listOf("bloquants de demande venus des liaisons\u202F: +#101", "«\u00A0state::blocked\u00A0» posé")
        try {
            useLanguage("fr")
            val preview = client.get("/sync/preview").bodyAsText()
            for (text in said) assertTrue(text in preview, "$text\n$preview")
            client.post("/sync")
            val history = store.history(API, PROJECT, 100).map { it.text }
            for (text in said) assertTrue(text in history, "$text\n$history")
        } finally {
            useLanguage("en")
        }
    }

    /** dependencies R31: the preview plans the run and writes nothing: its writes counted by kind, what it read, its notes and one row per write, with the work item, the step and what would change. */
    @Test
    fun previewsTheRun() = pages { client, sync ->
        store.replaceProjectCache(API, PROJECT, listOf(item(12, "Export <all>"), item(13, "Import")), emptyList())
        sync.links.change { listOf(RequestLink(101, listOf(12), status = "New", version = "0.2", syncedAt = "T1")) }
        val html = client.get("/sync/preview").bodyAsText()
        for (part in listOf(
            "<title>Preview of the synchronisation · HERMES</title>", "<h1>Preview of the synchronisation</h1>", "<h2>Dependency run</h2>", "<caption>Planned writes of $PROJECT</caption>",
            "<span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\">#12</a></span> Export &lt;all&gt;",
            "<a href=\"/sync\" class=\"button button-secondary\">Back to &quot;Synchronise everything&quot;</a>",
        )) assertTrue(part in html, "$part\n$html")
        val table = rows(html.substringAfter("<caption>Planned writes of $PROJECT</caption>"))
        assertEquals(listOf("Work item", "Step", "Change"), table[0])
        // The description that a write changes is folded in its row (dry-run R10).
        assertEquals(listOf("#12 Export <all>", "request blockers", "request blockers from the links: +#101"), table[1].map { it.substringBefore(" Description Before nothing After ## Blocked by") })
        assertTrue(table.drop(2).all { it[0] == "#12 Export <all>" }, "$table")
        // The writes by kind: the total, those of the links with the rows of their table, then each step of the run with the rows it has.
        val counts = figures(html)
        val ofLinks = rows(html.substringAfter("<caption>Planned writes of the links on $PROJECT</caption>", "").substringBefore("</table>")).drop(1).size
        assertEquals(
            listOf("writes planned", "writes of the links", "request blockers", "ancestor labels and must-have milestone", "native links", "propagation", "blocked-by sections", "derived states"),
            counts.map { it.first },
        )
        assertEquals(listOf(ofLinks + table.size - 1, ofLinks) + counts.drop(2).map { (step, _) -> table.drop(1).count { it[1] == step } }, counts.map { it.second.toInt() })
        assertEquals(1, ofLinks)
        assertTrue("<p class=\"muted\">Synchronised: 1 request read, 0 failed, 0 sub-requests discovered.</p>" in html && "<p class=\"muted\">2 work items read.</p>" in html, html)
        assertEquals(0, fake.writeAttempts)
        assertEquals("Goal", fake.workItem(PROJECT, 12).description)

        // A release without its milestone is a note; nothing to write says so; a read that fails is said.
        assertTrue("<h3>Notes</h3>" in html && "<li>milestone &quot;v0.2 - maintenance&quot; not found: not set on #12</li>" in html, html)
        sync.links.change { emptyList() }
        val empty = client.get("/sync/preview").bodyAsText()
        assertTrue(figures(empty).all { it.second == "0" } && "<p class=\"muted\">2 work items read.</p>" in empty && "<p class=\"empty\">Nothing to write.</p>" in empty && "<table" !in empty, empty)
        fake.fault = Fault.Status(500)
        val failed = client.get("/sync/preview").bodyAsText()
        assertTrue("<p>Dependency run impossible: the tracker answered HTTP 500</p>" in failed && "<table" !in failed, failed)
    }

    /**
     * links R24: the preview reads the requests and lists what their sync would write on each linked work item, then plans the run on the result, as the
     * sync that follows shows; nothing is sent and the links are not saved. A profile whose steering block words differ from the descriptions shows one write per linked work item.
     */
    @Test
    fun previewsTheWritesOfTheLinks() {
        fun linkRows(html: String) = rows(html.substringAfter("<caption>Planned writes of the links on $PROJECT</caption>", "").substringBefore("</table>")).drop(1)
        pages { client, sync ->
            store.replaceProjectCache(API, PROJECT, listOf(item(12, "Export"), item(13, "Import")), emptyList())
            sync.links.change { listOf(RequestLink(101, listOf(12, 13))) }
            val html = client.get("/sync/preview").bodyAsText()
            assertTrue("<h2>Requests and their work items</h2>" in html && "<p class=\"muted\">Synchronised: 1 request read, 0 failed, 0 sub-requests discovered.</p>" in html, html)
            val links = linkRows(html)
            assertEquals(listOf("#12 Export", "#13 Import", "#12 Export"), links.map { it[0] }, html)
            assertTrue(links.take(2).all { "description updated" in it[1] }, "$links")
            assertEquals("marked as related to #13", links[2][1])
            val counts = figures(html)
            assertTrue("writes of the links" to "3" in counts, html)
            // The run plans the rest of the total.
            val planned = "${counts.drop(2).sumOf { it.second.toInt() }}"
            assertEquals("writes planned" to "${3 + planned.toInt()}", counts[0])
            // Nothing was sent, and the links are as they were: never synchronised.
            assertEquals(0, fake.writeAttempts)
            assertEquals(listOf("Goal", "Goal"), listOf(12L, 13L).map { fake.workItem(PROJECT, it).description })
            assertEquals(listOf<String?>(null), sync.links.all().map { it.syncedAt })

            // The sync that follows writes what the preview listed: two work items, one related mark, and as many writes of the run.
            client.post("/sync")
            val notice = client.notice()!!
            assertTrue("Work items: 2 changed, 0 failed; related marks added: 1." in notice && "Dependency run: $planned writes sent, 0 failed" in notice, "$planned\n$notice")
            val after = client.get("/sync/preview").bodyAsText()
            assertTrue("writes of the links" to "0" in figures(after) && linkRows(after).isEmpty(), after)
        }
        // The same links under a profile whose steering block has another title: every linked work item would be rewritten.
        val other = example.copy(priorities = example.priorities!!.copy(steeringBlock = example.priorities!!.steeringBlock!!.copy(title = "Pilotage")))
        pages(other) { client, _ ->
            val writes = fake.writeAttempts
            val links = linkRows(client.get("/sync/preview").bodyAsText())
            // Each row shows the lines that would change (dry-run R10): here the title of the block tells the words of the profile from those of the project.
            val lines = " Description Before ### Steering (synchronised - do not edit by hand) After ### Pilotage"
            assertEquals(listOf("#12 Export" to "Description updated.$lines", "#13 Import" to "Description updated.$lines"), links.map { it[0] to it[1] })
            assertEquals(writes, fake.writeAttempts)
        }
    }

    /** links R15: a linked request that is not resolved is registered as a blocker of its work item and lifted once resolved; a request already resolved is not added. */
    @Test
    fun registersLinkedRequestsAsBlockers() = pages { client, sync ->
        sync.links.change { listOf(RequestLink(101, listOf(12)), RequestLink(102, listOf(13))) }
        client.post("/sync")
        assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | New | **blocking** |" in blockedBy(12), blockedBy(12))
        assertEquals("", blockedBy(13))
        assertTrue("state::blocked" in fake.workItem(PROJECT, 12).labels)

        requests.requests[101] = requests.requests.getValue(101).copy(status = "Resolved")
        client.post("/sync")
        assertTrue("| [#101](https://requests.example.org/issues/101) | Request | 0.2 | Resolved | lifted |" in blockedBy(12), blockedBy(12))
        assertFalse("state::blocked" in fake.workItem(PROJECT, 12).labels)
        assertEquals("", blockedBy(13))
    }
}
