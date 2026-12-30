package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitHubServer
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.conformance.RedmineIssue
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.ProtectionFile
import kotlinx.coroutines.CoroutineScope
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** A product of a GitLab project and of a GitHub repository, started as a person starts it, over two fake trackers served on this machine. */
class ProductLaunchTest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    private val data = createTempDirectory("product-data")
    private val env = inClear(mapOf("XDG_DATA_HOME" to "$data", "XDG_CONFIG_HOME" to createTempDirectory("product-config").toString()))
    private val path = createTempDirectory("product-profile").resolve("profile.json")
    private val keyring = MemoryKeyring()

    private fun items(name: String) = (1L..2L).map { WorkItem(it, "Item $it of $name", WorkItemState.OPEN, "https://$name.example.org/items/$it", if (it == 2L) "Goal\n\n## Blocked by\n\n#1\n" else "Goal", listOf("state::doing"), projectId = 1) }

    private val gitLab = FakeGitLab("token-app").apply { addProject("group/app", items("app"), listOf(Milestone(1, "1.0", true))) }
    private val gitHub = FakeGitHub("token-site").apply { addRepository("acme/site", 7, items("site"), listOf(Milestone(1, "1.0", true))) }

    /** The two trackers as they are served, each with the text that a profile has of it. */
    private class Served(val gitLab: FakeGitLabServer, val gitHub: FakeGitHubServer) {
        val app = """{"name": "app", "provider": "gitlab", "apiUrl": "${gitLab.apiUrl}", "project": "group/app", "access": "write"}"""
        val site = """{"name": "site", "provider": "github", "apiUrl": "${gitHub.apiUrl}", "project": "acme/site"}"""
        val alone = """"deliveryTracker": {"provider": "gitlab", "apiUrl": "${gitLab.apiUrl}", "project": "group/app"}, "requestTracker": {"provider": "redmine", "apiUrl": "https://requests.example.org"}"""
        val requests = """{"name": "tickets", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "tickets", "role": "requests"}"""
    }

    /** What the keyring holds without the addresses, which AddressTest.kt compares. */
    private fun tokens() = keyring.secrets.filterKeys { !it.endsWith("/address") }

    private fun served(test: suspend CoroutineScope.(Served) -> Unit) = runBlocking {
        val served = Served(FakeGitLabServer.start(gitLab), FakeGitHubServer.start(gitHub))
        try {
            test(served)
        } finally {
            served.gitLab.stop()
            served.gitHub.stop()
        }
    }

    private fun profile(trackers: String) = Files.writeString(
        path,
        """{"name": "team", $trackers, "dependencies": {"headings": ["Blocked by"], "workflowStates": ["state::ready", "state::doing"], "blockedLabel": "state::blocked"}, "workQueues": {"stateQueues": {"development": ["state::doing"]}}}""",
    )

    private fun product(vararg trackers: String) = profile(""""product": {"trackers": [${trackers.joinToString()}]}""")

    private suspend fun start(vararg args: String, env: Map<String, String> = this.env): Launch =
        launch(listOf("--profile", "$path", *args), env, keyring, out::add, err::add) { null }

    /** Starts HERMES, opens it with a browser that follows nothing, and stops it. */
    private suspend fun <T> running(vararg args: String, env: Map<String, String> = this.env, test: suspend Browser.() -> T): T {
        val running = assertIs<Launch.Running>(start(*args, env = env), "$err")
        try {
            return HttpClient {
                followRedirects = false
                install(HttpCookies)
            }.use { Browser(running, it).test() }
        } finally {
            running.stop()
        }
    }

    private class Browser(val running: Launch.Running, val client: HttpClient) {
        private val address = "http://127.0.0.1:${running.port}"

        suspend fun page(path: String, cookie: String = ""): String =
            client.get("$address$path") { header(HttpHeaders.Cookie, cookie) }.let { answer -> assertEquals(HttpStatusCode.OK, answer.status, path).let { answer.bodyAsText() } }

        suspend fun status(path: String) = client.get("$address$path").status

        /** Sends a form; gives the notice of the page "Work items". */
        suspend fun send(path: String, vararg fields: Pair<String, String>): String? {
            client.submitForm("$address$path", parameters { fields.forEach { (name, value) -> append(name, value) } })
            return noticeOf(page("/work-items"))
        }

        /** The hidden places that the page "Settings" sends back with a token, then the token. */
        suspend fun give(vararg secrets: Pair<String, String>): String? {
            val places = Regex("<input type=\"hidden\" name=\"(for:[^\"]*)\" value=\"([^\"]*)\">").findAll(page("/settings")).map { it.groupValues[1] to it.groupValues[2] }.toList()
            return send("/settings/secrets", *(places + secrets).toTypedArray())
        }

        suspend fun items(): List<String> = Regex("(?:app|site)?#\\d+").findAll(rows(page("/work-items")).joinToString { it.getOrElse(1) { "" } }).map { it.value }.toList()
    }

    /**
     * product R6, R50, R51: with the token of one tracker in its variable and that of the other in the keyring, HERMES starts, reads both, shows every page, and writes to the one that the
     * profile lets it write to. Each feature leads to an element of its page.
     */
    @Test
    fun startsWithAGitLabAndAGitHub() = served { trackers ->
        product(trackers.app, trackers.site)
        assertEquals(Launch.Exit(0), launch(listOf("token", "set", "--tracker", "site", "--profile", "$path"), env, keyring, out::add, err::add) { "token-site" })
        assertEquals(mapOf("team/trackers/site" to "token-site"), tokens())
        running(env = env + ("HERMES_TOKEN_APP" to "token-app")) {
            assertEquals("Refreshed: 4 work items read, 4 open, 0 closed, 0 no longer listed.", send("/refresh"))
            assertEquals(listOf("app#1", "app#2", "site#1", "site#2"), items())
            val pages = running.addresses().filter { it.startsWith("GET /") && '{' !in it }.map { it.removePrefix("GET ") } - setOf("/restart", "/login", "/unlock", "/protect", "/learning/restore", "/sync/held", "/sync/progress")
            val shown = pages.associateWith { page(it) }
            val places = Regex("<dt><a href=\"([^\"#]*)#([^\"]*)\">").findAll(shown.getValue("/features").replace(Regex(">\\s+<"), "><")).map { it.destructured.let { (page, element) -> page to element } }.toList()
            assertTrue("/milestones" to "roadmap-app" in places, "$places")
            assertEquals(emptyList(), places.filter { (page, element) -> " id=\"$element\"" !in (shown[page] ?: page(page)) })
            // Without the right that it asks for, an address of one tracker would be open to every role (roles-permissions R10).
            val open = running.addresses().filter { "{name}" in it && permissionFor(HttpMethod.parse(it.substringBefore(' ')), it.substringAfter(' ')) == null }
            assertEquals(emptyList(), open)
            send("/sync/dry-run/app", "state" to "off", "confirm" to "on")
            send("/sync")
            withTimeout(30.seconds) { while (gitLab.writes.isEmpty()) delay(20) }
        }
        assertEquals(emptyList(), gitHub.writes)
        assertEquals(emptyList(), err)
    }

    /**
     * product R77: a GitLab project and a Redmine that HERMES reads whole, even first in the file: the token of the GitLab project and the key of the Redmine stay where they were, "Links" stays
     * that of the GitLab project, the pages name the work items of both, and nothing is written in the Redmine.
     */
    @Test
    fun followsARequestTracker() = served { trackers ->
        val requests = FakeRedmine("key").apply {
            addProject("desk", 7)
            for (id in 11L..13L) put(RedmineIssue(id, "Request $id", "2026-03-0${id - 10}T08:00:00Z", project = 7))
            addRequest(Request(11, "Request 11", "New", "desk", null))
        }
        val desk = FakeRedmineServer.start(requests)
        try {
            val followed = """{"name": "desk", "provider": "redmine", "apiUrl": "${desk.apiUrl}", "project": "desk", "role": "requests", "access": "write", "context": {"steeringSection": {"markers": {"start": "[s]", "end": "[e]"}, "finishedStatuses": ["Closed"]}}, "history": true, "parts": ["links", "backlog"]}"""
            product(followed, trackers.app)
            // Those of a product of one tracker and of its requests, as they were before the key "history".
            running(env = env + mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "token-app", "HERMES_REQUEST_TRACKER_KEY" to "key")) {
                val read = withTimeoutOrNull(20.seconds) { while ("app#2" !in page("/work-items") || "desk#13" !in page("/work-items")) delay(50) }
                assertNotNull(read, "$err ${visible(page("/product"))}")
                assertEquals("Refreshed: 5 work items read, 5 open, 0 closed, 0 no longer listed.", send("/refresh"))
                val list = page("/work-items")
                for (named in listOf("app#1", "app#2", "desk#11", "desk#12", "desk#13")) assertTrue(">$named<" in list, "$named: $list")
                for (path in running.addresses().filter { it.startsWith("GET /") && '{' !in it }.map { it.removePrefix("GET ") } - setOf("/restart", "/login", "/unlock", "/protect", "/learning/restore", "/links/import", "/sync/held", "/sync/progress")) page(path)
                assertEquals(HttpStatusCode.NotFound, status("/work-items/1/edit"))
                assertEquals(HttpStatusCode.OK, status("/work-items/app/1/edit"))
                assertTrue("group/app" in visible(page("/links")), visible(page("/links")))
                val product = visible(page("/product"))
                assertTrue("desk: The redmine connector reads the work items of the subprojects with those of the project." in product, product)
                send("/links", "request" to "11", "workItems" to "1")
                send("/sync")
                withTimeout(30.seconds) { while (status("/sync/held") != HttpStatusCode.OK) delay(20) }
                // What HERMES writes to it is what it wrote before: the section of a linked request, held back by the dry run.
                val held = visible(page("/sync/held"))
                for (said in listOf("sections of the requests 1", "#11 steering section written", "request blockers from the links: +#11")) assertTrue(said in held, "$said: $held")
                assertTrue("desk: HERMES only reads" !in visible(page("/sync")) + held, held)
                // Each has its dry run: once the work items are written, the requests are still held back.
                send("/sync/dry-run/app", "state" to "off", "confirm" to "on")
                send("/sync")
                withTimeout(30.seconds) { while (gitLab.writes.isEmpty()) delay(20) }
                withTimeout(30.seconds) { while ("steering section" !in page("/sync/held") || "request blockers" in page("/sync/held")) delay(20) }
                assertTrue("Dry run · app off" in visible(page("/sync")) && "Dry run · desk on" in visible(page("/sync")), visible(page("/sync")))
                val written = listOf("/work-items", "/to-do", "/milestones", "/sync").flatMap { Regex("action=\"([^\"]*)\"").findAll(page(it)).map { form -> form.groupValues[1] } }
                assertEquals(listOf("/sync/dry-run/desk"), written.filter { "desk" in it })
                assertEquals(HttpStatusCode.NotFound, status("/work-items/desk/11/edit"))
            }
            assertEquals(0, requests.writeAttempts)
            assertEquals(emptyList(), err)
        } finally {
            desk.stop()
        }
    }

    /**
     * dry-run R2: a profile of 1.4.0, in either form, whose steering sections HERMES wrote while the dry run of the work items was off: started by this version, HERMES goes on writing them.
     * Where it had written none, that tracker is new: nothing is sent to it before a person turns its dry run off, whatever that of the work items says.
     */
    @Test
    fun keepsWritingTheSectionsOfAFormerVersion() = served { trackers ->
        val section = """"steeringSection": {"markers": {"start": "[s]", "end": "[e]"}, "finishedStatuses": ["Closed"]}"""
        for (listed in listOf(false, true)) for (wrote in listOf(true, false)) {
            val requests = FakeRedmine("key").apply { addRequest(Request(11, "Request 11", "New", "desk", null, description = "Before")) }
            val desk = FakeRedmineServer.start(requests)
            try {
                if (listed) product(trackers.app, """{"name": "desk", "provider": "redmine", "apiUrl": "${desk.apiUrl}", "role": "requests", "access": "write", "context": {$section}}""")
                else profile(trackers.alone.replace(""""https://requests.example.org"""", """"${desk.apiUrl}", $section"""))
                dataDirectory(env).createDirectories()
                LocalStore.open(dataDirectory(env).resolve("hermes.db")).use { store ->
                    store.saveSetting(trackers.gitLab.apiUrl, "group/app", DRY_RUN, "off")
                    if (wrote) store.saveDescriptionBackup(desk.apiUrl, "", "11", "Before")
                }
                running(env = env + mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "token-app", "HERMES_REQUEST_TRACKER_KEY" to "key")) {
                    send("/links", "request" to "11", "workItems" to "1")
                    send("/links/sync")
                    val cards = visible(page("/sync"))
                    assertTrue("Dry run · work items off" in cards && "Dry run · ${if (listed) "desk" else "requests"} ${if (wrote) "off" else "on"}" in cards, cards)
                    assertEquals(wrote, "[s]" in requests.description(11), requests.description(11))
                    if (!wrote) assertEquals(0, requests.writeAttempts)
                }
            } finally {
                desk.stop()
            }
        }
        assertEquals(emptyList(), err)
    }

    /**
     * product R77: a profile of 1.4.0, with a GitLab project and a Redmine that it names: on the page of the Redmine, a person pastes the web address of its project and ticks "History".
     * HERMES started again reads the requests beside the pages, which find those close to a work item; the link, the token and the key are where they were.
     */
    @Test
    fun followsTheRequestsOfAFormerProfile() = served { trackers ->
        val requests = FakeRedmine("key").apply {
            addProject("desk", 7)
            val named = mapOf(12L to "## Blocked by\n\n#13", 13L to "See ${trackers.gitLab.apiUrl.removeSuffix("/api/v4")}/group/app/-/issues/2")
            for (id in 11L..14L) put(RedmineIssue(id, "Item ${id - 10} of the desk", "2026-03-0${id - 10}T08:00:00Z", project = 7, description = named[id].orEmpty()))
            addRequest(Request(11, "Item 1 of the desk", "New", "desk", null))
        }
        val desk = FakeRedmineServer.start(requests)
        try {
            profile(trackers.alone.replace("https://requests.example.org", desk.apiUrl))
            keyring.secrets += mapOf("team/delivery-tracker" to "token-app", "team/request-tracker" to "key")
            running {
                assertEquals("Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed.", send("/refresh"))
                send("/links", "request" to "11", "workItems" to "1")
                val page = page("/settings/trackers/redmine")
                assertTrue("your work items are named" in page, page)
                val file = Regex("name=\"file\" value=\"([^\"]*)\"").find(page)!!.groupValues[1]
                send(
                    "/settings/trackers/redmine", "file" to file, "do" to "save", "v:name" to "redmine", "v:apiUrl" to desk.apiUrl,
                    "v:address" to "${desk.apiUrl}/projects/desk/issues?set_filter=1", "parts" to "links", "history" to "yes", "dates" to "yes",
                )
                assertTrue("waits for the restart" in page("/settings"))
            }
            val listed = parseProduct(Files.readString(path)).followed.single().deliveryTracker
            assertEquals(listOf(desk.apiUrl, "desk", "redmine"), listOf(listed.apiUrl, listed.project, listed.name))
            running {
                assertNotNull(withTimeoutOrNull(20.seconds) { while ("redmine#11" !in page("/work-items/similar?title=Item+1+of+the+desk")) delay(50) }, "$err ${visible(page("/product"))}")
                assertTrue("redmine#11" in page("/product/closest?item=app%231") && "app#1" in page("/product/closest?item=redmine%2311"))
                // The profile lets HERMES write to the project alone: its descriptions hold the links, and nothing that would fail is offered.
                val choices = visible(page("/product/closest?item=app%231"))
                for (said in listOf("related: written in the description of app#1", "redmine#11 blocks app#1: written in the description of app#1", "the others are known to HERMES only")) assertTrue(said in choices, choices)
                assertTrue("app#1 blocks redmine#11 " in choices && "written in the description of redmine" !in choices, choices)
                // The lists are those of the parts, which the person did not tick.
                assertEquals(listOf("app#1", "app#2"), items())
                val links = visible(page("/links"))
                assertTrue("#11" in links && "#1" in links, links)
                // One of them taken in "To do" is there with what blocks it, and the others are not (work-queues R43).
                val before = visible(page("/to-do"))
                send("/to-do/taken", "item" to "redmine#12", "answer" to "take")
                val list = visible(page("/to-do"))
                assertTrue("redmine#12" !in before && "redmine#12 Item 2 of the desk" in list && "#13" in list && "#14" !in list && "#11" !in list, list)
                // The row of a work item names the request that mentions it, which no page lists, and the one that the page "Links" ties to it.
                val rows = visible(page("/work-items"))
                assertTrue("redmine#13" in rows && "redmine#11" in rows, rows)
                assertTrue("waits for the restart" !in page("/settings"))
            }
            assertEquals(mapOf("team/delivery-tracker" to "token-app", "team/request-tracker" to "key"), tokens())
            assertEquals(0, requests.writeAttempts)
        } finally {
            desk.stop()
        }
    }

    /**
     * machine-learning R71: a Redmine that HERMES only follows, one request a day for so long that its past judges the word: beside the request that a work item waits for, "To do" says before
     * which day it will probably not be closed, and "Product" gives its chance, as "Links" does of a linked one, with the button that puts it in "To do". HERMES only reads it, so the request has no form.
     */
    @Test
    fun saysBeforeWhenARequestWillNotBeClosed() = served { trackers ->
        fun ago(days: Int) = "${LocalDate.now().minusDays(days.toLong())}T08:00:00Z"
        val requests = FakeRedmine("key").apply {
            addProject("desk", 7)
            // Nine in ten are closed after 5 days, the others stay open.
            for (age in 1..1_200) (if (age % 10 == 0 || age < 5) null else ago(age - 5)).let { closed ->
                put(RedmineIssue(10_000L - age, "Request of $age days", closed ?: ago(age), project = 7, status = if (closed == null) 2 else 3, createdOn = ago(age), closedOn = closed))
            }
        }
        val desk = FakeRedmineServer.start(requests)
        gitLab.addProject("group/app", items("app").let { it.dropLast(1) + it.last().copy(description = "## Blocked by\n\n- [#9500](${desk.apiUrl}/issues/9500)") }, listOf(Milestone(1, "1.0", true)))
        try {
            profile(
                """"product": {"trackers": [${trackers.app}, {"name": "desk", "provider": "redmine", "apiUrl": "${desk.apiUrl}", "project": "desk", "role": "requests", "history": true, "parts": ["links"]}]}, "learning": {"enabled": true}""",
            )
            running(env = env + mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "token-app", "HERMES_REQUEST_TRACKER_KEY" to "key")) {
                send("/refresh")
                assertNotNull(withTimeoutOrNull(60.seconds) { while ("Work items that will probably not be closed soon: \"not before six months\" was right" !in visible(page("/learning/training"))) delay(100) }, "$err ${visible(page("/learning/training"))}")
                send("/product/same-work", "item" to "desk#9600", "item" to "app#1", "by" to "hand", "answer" to "confirm", "as" to "blocks description")
                val list = visible(page("/to-do"))
                assertTrue(Regex("desk#9600.* learned Probably not closed before ${LocalDate.now().plusDays(180)}: \\d+ in 100 like it were still open six months later\\.").containsMatchIn(list), list)
                // Each has its title, that of the one that a text names too.
                assertTrue(Regex("blocked by desk#9600 Request of 400 days learned Probably not closed before").containsMatchIn(list), list)
                assertTrue(Regex("blocked by desk#9500 Request of 500 days learned Probably not closed before").containsMatchIn(list), list)
                val waits = page("/product")
                assertTrue("Closed within 6 months" in visible(waits) && "desk#9600" in waits.substringAfter("id=\"waiting\"").substringBefore("</table>"), visible(waits))
                send("/links", "request" to "9600", "workItems" to "1")
                val links = page("/links")
                assertTrue("Closed within 6 months" in visible(links) && "aria-label=\"Put in “To do”: desk#9600\"" in links, visible(links))
                assertEquals(HttpStatusCode.NotFound, status("/work-items/desk/9600/edit"))
            }
        } finally {
            desk.stop()
        }
    }

    /**
     * product R6, R8, R51: a tracker without token, with one that it refuses or that does not answer is named, the other is read, and what was read before stays; a token typed
     * on the page serves at once, that of its tracker only (settings R16).
     */
    @Test
    fun readsTheOtherTrackers() = served { trackers ->
        product(trackers.app, trackers.site)
        running(env = env + ("HERMES_TOKEN_APP" to "token-app")) {
            assertEquals(listOf("no token for site of profile team: give it on the page \"Settings\", run `hermes token set --tracker site` or set HERMES_TOKEN_SITE"), err)
            val missing = send("/refresh").orEmpty()
            assertTrue("Refreshed: 2 work items read" in missing && "site: no token, not read" in missing, missing)
            assertTrue("No token, so not read: site." in visible(page("/")))

            give("token:site" to "wrong")
            val refused = send("/refresh").orEmpty()
            assertTrue("Refreshed: 2 work items read" in refused && "site could not be read: " in refused && "It was never read." in refused, refused)
            assertEquals(listOf("app#1", "app#2"), items())

            give("token:site" to "token-site")
            withTimeout(30.seconds) { while (items().size < 4) delay(20) }
            assertEquals("Refreshed: 4 work items read, 4 open, 0 closed, 0 no longer listed.", send("/refresh"))

            trackers.gitLab.stop()
            val down = send("/refresh").orEmpty()
            assertTrue("Refreshed: 2 work items read" in down && "app could not be read: " in down && "Its data is from " in down, down)
            assertEquals(4, items().size)
        }
    }

    /** product R50: a product has the lock of its data folder, the passphrase of an encrypted installation, the option `--dry-run`, which holds the writes of every tracker, and the shared view, as a profile of one tracker. */
    @Test
    fun startsLockedSharedAndInDryRun() = served { trackers ->
        product(trackers.app, trackers.site.replace("}", ", \"access\": \"write\"}"))
        val directory = dataDirectory(env)
        val (protection, key) = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000)
        Files.delete(directory.resolve(ProtectionFile.NAME))
        Encrypting(directory).encrypt(protection, key)
        running("--dry-run", env = env + mapOf("HERMES_TOKEN_APP" to "token-app", "HERMES_TOKEN_SITE" to "token-site")) {
            assertTrue(running.locked)
            assertEquals(Launch.Exit(0), start())
            assertTrue("HERMES already runs at http://127.0.0.1:${running.port}/" in out.last(), out.last())
            client.submitForm("http://127.0.0.1:${running.port}/unlock", parameters { append("passphrase", "correct horse battery") })
            assertEquals("Refreshed: 4 work items read, 4 open, 0 closed, 0 no longer listed.", send("/refresh"))
            send("/sync")
            withTimeout(30.seconds) { while (status("/sync/held") != HttpStatusCode.OK) delay(20) }
            val held = visible(page("/sync/held"))
            assertTrue("app" in held && "site" in held, held)

            val roles = RoleStore(running.store, rounds = 1)
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin")))
            val share = ShareLink(running.store, roles)
            share.create()
            for (page in SHARED_PAGES + "/product") page(page, "$SHARED_COOKIE=${share.cookie()}")
        }
        assertEquals(0 to 0, gitLab.writes.size to gitHub.writes.size)
    }

    /** product R50: a tracker added to the profile of one serves once HERMES restarts from the page "Settings", which asks for its token; so do the parts that the page of a tracker saves. */
    @Test
    fun restartsWithATrackerMore() = served { trackers ->
        product(trackers.app)
        keyring.set("team/delivery-tracker", "token-app")
        val window = FakeWindow()
        val code = async(Dispatchers.IO) { hermes(listOf("--profile", "$path"), env + DISPLAY, keyring, out::add, err::add, Machine(appPath = null, window = { window }) { }, unread = false) { null } }
        suspend fun opened(times: Int) = withTimeout(30.seconds) { while (window.opened.size < times) delay(20) }
        opened(1)
        val address = window.opened.single().removeSuffix("/")
        HttpClient { followRedirects = false }.use { client ->
            product(trackers.app, trackers.site)
            // The file is one of two trackers: each has its field, and the one that runs keeps its token.
            val page = client.get("$address/settings").bodyAsText()
            assertTrue("name=\"token:app\"" in page && "name=\"token:site\"" in page, page)
            client.submitForm("$address/settings/secrets", parameters {
                append("token:app", "token-app")
                append("for:token:app", "group/app (${trackers.gitLab.apiUrl})")
                append("token:site", "token-site")
                append("for:token:site", "acme/site (${trackers.gitHub.apiUrl})")
            })
            assertEquals(mapOf("team/delivery-tracker" to "token-app", "team/trackers/app" to "token-app", "team/trackers/site" to "token-site"), tokens())
            client.submitForm("$address/restart", parameters { })
        }
        opened(2)
        HttpClient { followRedirects = false }.use { client ->
            client.submitForm("$address/refresh", parameters { })
            assertEquals("Refreshed: 4 work items read, 4 open, 0 closed, 0 no longer listed.", noticeOf(client.get("$address/work-items").bodyAsText()))
        }
        HttpClient { followRedirects = false }.use { client ->
            assertTrue("Not in this page, by the profile" !in client.get("$address/to-do").bodyAsText())
            val page = client.get("$address/settings/trackers/site").bodyAsText()
            client.submitForm("$address/settings/trackers/site", parameters {
                for (field in listOf("file", "v:name", "v:apiUrl", "v:project")) append(field, Regex("name=\"$field\"[^>]* value=\"([^\"]*)\"").find(page)!!.groupValues[1])
                append("parts", "backlog")
                append("dates", "yes")
                append("do", "save")
            })
            assertEquals("Settings saved: restart HERMES to apply them.", noticeOf(client.get("$address/settings").bodyAsText()))
            client.submitForm("$address/restart", parameters { })
        }
        opened(3)
        HttpClient { followRedirects = false }.use { client ->
            val toDo = visible(client.get("$address/to-do").bodyAsText())
            assertTrue("Not in this page, by the profile: site." in toDo && "app#1" in toDo && "site#1" !in toDo, toDo)
            assertTrue("site#1" in visible(client.get("$address/work-items").bodyAsText()))
        }
        window.close()
        assertEquals(0, withTimeout(30.seconds) { code.await() })
        assertEquals(emptyList(), err)
    }

    /** product R49, R50: from one tracker to several and back, whatever their order, each keeps its work items, its links, its drafts, its dry run and its settings; the pages of the one are the same again, and its token was never touched. */
    @Test
    fun losesNothingFromOneToSeveralAndBack() = served { trackers ->
        val pages = listOf("/work-items", "/to-do", "/milestones", "/links", "/release-notes", "/report", "/themes", "/sync")
        keyring.set("team/delivery-tracker", "token-app")
        profile(trackers.alone)
        val before = running {
            // The second one has the days that the first read in the history of the project.
            repeat(2) { send("/refresh") }
            send("/sync/dry-run", "state" to "off", "confirm" to "on")
            send("/to-do/limit", "limit" to "7")
            send("/release-notes", "parents" to "1", "title" to "Kept")
            send("/links", "request" to "205", "workItems" to "1")
            pages.map { page(it) }
        }
        // Never read by itself: the first page would start that reading, which may end before the page is written.
        product(trackers.site.replace("}", ", \"refreshAfterHours\": 0}"), trackers.app, trackers.requests)
        running(env = env + mapOf("HERMES_TOKEN_APP" to "token-app", "HERMES_TOKEN_SITE" to "token-site")) {
            assertEquals(listOf("app#1", "app#2"), items())
            send("/refresh")
            assertEquals(listOf("site#1", "site#2", "app#1", "app#2"), items())
            assertTrue("Kept" in page("/release-notes"))
            // The page "Links" is that of site by now.
            assertTrue("#205" in before[pages.indexOf("/links")] && "#205" !in page("/links"))
            send("/to-do/limit/site", "limit" to "3")
            assertTrue("Dry run · app off" in visible(page("/sync")), visible(page("/sync")))
        }
        profile(trackers.alone)
        val after = running { pages.map { page(it) } }
        for ((index, page) in pages.withIndex()) assertEquals(before[index].steady(), after[index].steady(), page)
        assertEquals(mapOf("team/delivery-tracker" to "token-app"), tokens())
        product(trackers.site, trackers.app, trackers.requests)
        running(env = env + ("HERMES_TOKEN_SITE" to "token-site")) { assertTrue("value=\"3\"" in page("/to-do") && "value=\"7\"" in page("/to-do")) }
    }

    /** product R49: on "Links", the version of a request leads to the release of the tracker that the page covers, also when the first one takes no part in the links. */
    @Test
    fun leadsToTheReleaseOfTheTrackerOfTheLinks() = served { trackers ->
        product(trackers.site.replace("}", ", \"parts\": [\"backlog\", \"releases\"]}"), trackers.app, trackers.requests)
        openStore(env, err::add)!!.use { store ->
            for ((address, project) in listOf(trackers.gitHub.apiUrl to "acme/site", trackers.gitLab.apiUrl to "group/app")) store.replaceProjectCache(address, project, items("app"), listOf(Milestone(1, "1.0", true)))
            store.saveSetting(trackers.gitLab.apiUrl, "group/app", "links", """[{"request": 205, "workItems": [1], "version": "1.0"}]""")
        }
        running { page("/links").let { assertTrue("href=\"/milestones/app/1.0\"" in it, it) } }
    }

    /** A page without its times, and without the notice that it says once. */
    private fun String.steady() = replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME").replace(Regex("<p role=\"status\">[^<]*</p>"), "")
}
