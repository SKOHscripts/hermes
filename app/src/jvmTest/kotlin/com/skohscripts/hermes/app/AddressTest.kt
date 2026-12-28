package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.roles.Permission
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** HERMES started with the secrets of a keyring, over trackers served on this machine that count what they receive (settings R17). */
class AddressTest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    private val env = inClear(mapOf("XDG_DATA_HOME" to "${createTempDirectory("address-data")}", "XDG_CONFIG_HOME" to "${createTempDirectory("address-config")}"))
    private val path = createTempDirectory("address-profile").resolve("profile.json")
    private val memory = MemoryKeyring()

    /** As the keyring of the system, which throws for an entry that it does not have. */
    private val keyring = object : Keyring by memory {
        override fun get(account: String) = memory.get(account) ?: throw KeyringException("no secret of $account")
    }
    private val stops = mutableListOf<() -> Unit>()

    @AfterTest
    fun stop() = stops.forEach { it() }

    private class GitLab(val fake: FakeGitLab, val apiUrl: String)

    /** A tracker that has these projects and accepts the token of the tests: only its count says that nothing came. */
    private suspend fun gitLab(vararg projects: String): GitLab {
        val fake = FakeGitLab(TEST_TOKEN).apply { for (project in projects) addProject(project, listOf(WorkItem(1, "One", WorkItemState.OPEN, "https://gitlab.example.com/$project/-/issues/1", projectId = 1))) }
        val server = FakeGitLabServer.start(fake).also { stops += it::stop }
        return GitLab(fake, server.apiUrl)
    }

    /** The profile of the example, with these addresses. */
    private fun profile(delivery: String, requests: String = "https://requests.example.org") = Files.writeString(
        path,
        File("../profiles/example.json").readText().replace("\"https://gitlab.example.org/api/v4\"", "\"$delivery\"").replace("\"https://requests.example.org\"", "\"$requests\""),
    )

    private inner class Browser(val running: Launch.Running, val client: HttpClient) {
        private val address = "http://127.0.0.1:${running.port}"

        suspend fun page(path: String, cookie: String = ""): String = client.get("$address$path") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()

        suspend fun send(path: String, vararg fields: Pair<String, String>, cookie: String = ""): HttpStatusCode =
            client.submitForm("$address$path", parameters { fields.forEach { (name, value) -> append(name, value) } }) { header(HttpHeaders.Cookie, cookie) }.status

        /** Synchronises everything, and waits for its end. */
        suspend fun synchronise() {
            send("/sync")
            withTimeout(30.seconds) { while (client.get("$address/sync/progress").status != HttpStatusCode.SeeOther) delay(20) }
        }

        suspend fun until(condition: () -> Boolean) = withTimeout(30.seconds) { while (!condition()) delay(20) }

        /** Opens every page, and presses all that reads a tracker. */
        suspend fun askForAll() {
            for (action in listOf("/refresh", "/refresh/history", "/links/sync")) send(action)
            synchronise()
            for (page in running.addresses().filter { it.startsWith("GET /") && '{' !in it }) page(page.removePrefix("GET "))
        }
    }

    private suspend fun <T> running(env: Map<String, String> = this.env, test: suspend Browser.() -> T): T {
        val running = assertIs<Launch.Running>(launch(listOf("--profile", "$path"), env, keyring, out::add, err::add) { null }, "$err")
        try {
            return HttpClient { followRedirects = false }.use { Browser(running, it).test() }
        } finally {
            running.stop()
        }
    }

    /**
     * settings R17, R18: the token of an older version serves as before; once the file of the profile gives another port, the tracker there receives no request at all, from the start, the pages,
     * a refresh, a reading of the history, a synchronisation or `hermes shadow`. Who may give the token again reads both addresses, the others none. Given again, it serves without a restart.
     */
    @Test
    fun sendsNothingToAnotherAddress() = runBlocking {
        val project = "example-group/example-project"
        val (given, other) = List(2) { gitLab(project) }
        memory.secrets["example/delivery-tracker"] = TEST_TOKEN
        profile(given.apiUrl)
        running { until { running.store.refreshedAt(given.apiUrl, project) != null } }
        assertEquals(mapOf("example/delivery-tracker" to TEST_TOKEN, "example/delivery-tracker/address" to "${given.apiUrl} (gitlab)"), memory.secrets.toMap())
        assertEquals(emptyList(), err)

        profile(other.apiUrl)
        val before = given.fake.received
        val said = "the token for the delivery tracker of profile example was given for ${given.apiUrl} (gitlab), and the profile says ${other.apiUrl} (gitlab): HERMES sends it nowhere. " +
            "Check the address, then give it on the page \"Settings\", run `hermes token set` or set HERMES_DELIVERY_TRACKER_TOKEN"
        assertEquals(2, shadowCommand(listOf("${path.resolveSibling("rewrite.json")}", "--profile", "$path"), env, keyring, out::add, err::add))
        assertEquals(listOf(said), err)
        err.clear()
        running {
            assertEquals(listOf(said), err)
            askForAll()
            assertEquals(0 to before, other.fake.received to given.fake.received)

            val roles = RoleStore(running.store, rounds = 1)
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ, Permission.LINKS_READ), "reader")))
            val share = ShareLink(running.store, roles).apply { create() }
            val (admin, reader) = listOf("Admin", "Reader").map { "$SESSION_COOKIE=${roles.cookie(it)}" }
            val sentence = "Token of the delivery tracker: given for ${given.apiUrl} (gitlab), while the profile says ${other.apiUrl} (gitlab). HERMES sends it nowhere. Check the address, then give it again."
            for (page in listOf("/", "/features")) assertTrue("<p>$sentence <a href=\"/settings#secrets\">Settings</a></p>" in page(page, admin), page)
            assertTrue("<p role=\"alert\">$sentence</p>" in page("/settings", admin))
            send("/refresh", "back" to "/work-items", cookie = reader)
            val failed = page("/work-items", reader)
            assertTrue("The refresh failed: the token was given for another address, give it again on the page" in failed, failed)
            for (cookie in listOf(reader, "$SHARED_COOKIE=${share.cookie()}")) for (page in SHARED_PAGES) assertFalse(given.apiUrl in failed + page(page, cookie), page)
            assertEquals(0, other.fake.received)
            roles.save(emptyMap())

            assertEquals(HttpStatusCode.SeeOther, send("/settings/secrets", "token" to TEST_TOKEN))
            // The page that a browser goes to: it asks for the automatic reading.
            page("/settings")
            until { running.store.refreshedAt(other.apiUrl, project) != null }
            assertTrue(other.fake.received > 0)
            assertFalse("given for" in page("/"))
        }
        assertEquals("${other.apiUrl} (gitlab)", memory.secrets["example/delivery-tracker/address"])
        assertEquals(emptyList(), (out + err).filter { TEST_TOKEN in it })
    }

    /** settings R17: the key of the request tracker goes to no other address either: no synchronisation asks this tracker anything, the pages say so, and the key given again serves at once. */
    @Test
    fun sendsNoKeyToAnotherAddress() = runBlocking {
        val delivery = gitLab("example-group/example-project")
        val fakes = List(2) { FakeRedmine("key-1").apply { addRequest(Request(101, "Export for all", "New", "Batch A", "0.2")) } }
        val (given, other) = fakes.map { fake -> FakeRedmineServer.start(fake).also { stops += it::stop }.apiUrl }
        val withToken = env + (TOKEN_VARIABLE to TEST_TOKEN)
        memory.secrets["example/request-tracker"] = "key-1"
        profile(delivery.apiUrl, given)
        running(withToken) {
            send("/links", "request" to "101", "workItems" to "1")
            assertEquals(HttpStatusCode.SeeOther, send("/links/sync"))
            until { fakes[0].received > 0 }
        }
        assertEquals(mapOf("example/request-tracker" to "key-1", "example/request-tracker/address" to "$given (redmine)"), memory.secrets.toMap())

        profile(delivery.apiUrl, other)
        running(withToken) {
            assertEquals(HttpStatusCode.NotFound, send("/links/sync"))
            askForAll()
            assertEquals(0, fakes[1].received)
            val sentence = "Key of the request tracker: given for $given (redmine), while the profile says $other (redmine). HERMES sends it nowhere. Check the address, then give it again."
            for (page in listOf("/links", "/sync", "/settings")) assertTrue(sentence in page(page), page)

            send("/settings/secrets", "requestKey" to "key-1")
            assertEquals(HttpStatusCode.SeeOther, send("/links/sync"))
            until { fakes[1].received > 0 }
        }
        assertEquals("$other (redmine)", memory.secrets["example/request-tracker/address"])
    }

    /** settings R16, R17: when the file gives two trackers the name of each other, neither receives the token of the other; when one alone has another address, the others are read. */
    @Test
    fun sendsNoTokenToTheTrackerThatTookItsName() = runBlocking {
        val (app, lib, new) = listOf("group/app", "group/lib", "group/lib").map { gitLab(it) }
        val all = listOf(app, lib, new)
        fun product(first: Pair<GitLab, String>, second: Pair<GitLab, String>) {
            val listed = listOf("app" to first, "lib" to second).joinToString { (name, at) -> """{"name": "$name", "provider": "gitlab", "apiUrl": "${at.first.apiUrl}", "project": "${at.second}"}""" }
            Files.writeString(path, """{"name": "team", "product": {"trackers": [$listed]}}""")
        }
        for (name in listOf("app", "lib")) memory.secrets["team/trackers/$name"] = TEST_TOKEN
        product(app to "group/app", lib to "group/lib")
        running { until { listOf(app to "group/app", lib to "group/lib").all { (one, project) -> running.store.refreshedAt(one.apiUrl, project) != null } } }

        product(lib to "group/lib", app to "group/app")
        val before = all.map { it.fake.received }
        running {
            askForAll()
            assertEquals(before, all.map { it.fake.received })
            val home = page("/")
            for ((name, one, now) in listOf(Triple("app", app, lib), Triple("lib", lib, app))) assertTrue("Token of $name: given for ${one.apiUrl} (gitlab), while the profile says ${now.apiUrl} (gitlab)." in home, home)
        }

        product(app to "group/app", new to "group/lib")
        running {
            askForAll()
            assertTrue(app.fake.received > before[0])
            assertEquals(before.drop(1), all.drop(1).map { it.fake.received })
        }
    }
}
