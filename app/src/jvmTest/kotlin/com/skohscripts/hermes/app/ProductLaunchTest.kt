package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitHubServer
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.Encrypting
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
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
