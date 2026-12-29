package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.CopyKeys
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.Sealed
import com.skohscripts.hermes.storage.notInClear
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.cookies.cookies
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.HexFormat
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LockTest {
    private val dir = createTempDirectory("lock-test")
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    private val waits = mutableListOf<Int>()
    private val keyring = MemoryKeyring()
    private val machine = Machine(appPath = null, wait = { waits += it }, readPassphrase = { null }, window = { FakeWindow() }) { }
    private val passphrase = "correct horse battery"
    private val env = mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to "$dir/data")
    private val folder = dataDirectory(env)
    private val account = "passphrase/$folder"
    private val running = mutableListOf<Launch.Running>()
    private val browsers = mutableListOf<Browser>()
    private val version = com.skohscripts.hermes.core.HermesBuild.VERSION

    // A text that no page, no output and no file may show once the installation is encrypted.
    private val mark = "Zanzibar-7731"
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"

    @AfterTest
    fun stop() {
        browsers.forEach(Browser::close)
        running.forEach { runCatching { it.stop() } }
    }

    /** A browser: its own cookies, and no redirection followed, so that each answer is seen. */
    private inner class Browser(private val port: Int) : AutoCloseable {
        private val client = HttpClient {
            install(HttpCookies)
            followRedirects = false
        }
        private val address = "http://127.0.0.1:$port"

        suspend fun get(path: String): HttpResponse = client.get(address + path)

        suspend fun post(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse =
            client.submitForm(address + path, parameters { fields.forEach { (name, value) -> append(name, value) } }) { origin?.let { header(HttpHeaders.Origin, it) } }

        suspend fun delete(path: String): HttpResponse = client.delete(address + path)

        suspend fun cookie(name: String): String? = client.cookies(address).firstOrNull { it.name == name }?.value

        override fun close() = client.close()
    }

    private fun browser(of: Launch.Running) = Browser(of.port).also { browsers += it }

    private fun HttpResponse.goesTo() = status to headers[HttpHeaders.Location]

    private suspend fun start(vararg options: String, keyring: Keyring = this.keyring, env: Map<String, String> = this.env): Launch.Running {
        out.clear()
        return assertIs<Launch.Running>(launch(listOf("--profile", exampleProfile()) + options, env, keyring, out::add, err::add, machine) { null }).also { running += it }
    }

    /** Stops the instance, as the owner does, which locks an encrypted installation again. */
    private fun Launch.Running.quitNow() {
        stop()
        running -= this
    }

    /**
     * An encrypted installation, as a HERMES that ran before left it, with a cache, a learning base and one copy.
     * Its key is derived at a low cost, so that the tests do not wait for the derivation of a real one.
     */
    private fun encrypted(passphrase: String = this.passphrase): InstallationKey {
        createDataDirectory(folder)
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        Encrypting(folder).encrypt(protection, key)
        LocalStore.open(folder.resolve("hermes.db"), key = key.of(KeyUse.CACHE)).use { store ->
            store.replaceProjectCache(tracker, project, listOf(WorkItem(1, "$mark title", WorkItemState.OPEN, "https://tracker.example.org/1", description = "$mark text")), emptyList())
        }
        val copies = LearningCopies(folder.resolve("backups"), CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES)))
        LearningStore.open(folder.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            base.recordRefresh(tracker, project, listOf(RecordedItem(1, "$mark title", "$mark text", WorkItemState.OPEN, emptyList())), "2026-03-17", "2026-03-17T10:00:00Z")
            copies.write("2026-03-17", base.snapshot(copies.snapshotFile("2026-03-17")))
        }
        return key
    }

    /** The files of the data directory and what they hold, the lock of the running instance aside. */
    private fun files(): Map<String, List<Byte>> = Files.walk(folder).use { all -> all.filter(Files::isRegularFile).toList() }
        .filter { it.name != "instance.lock" }.associate { "${folder.relativize(it)}" to Files.readAllBytes(it).toList() }

    private suspend fun Browser.unlock(with: String = passphrase, next: String? = null): HttpResponse = post("/unlock" + next?.let { "?next=$it" }.orEmpty(), "passphrase" to with)

    /** encryption R18: without a keyring, the page of the choice says so in place of the promise of a copy. */
    @Test
    fun saysBeforeTheChoiceThatNoCopyCanBeKept() = runBlocking {
        keyring.secrets[account] = "an older passphrase"
        val hermes = start()
        val browser = browser(hermes)
        val promise = "The system keyring of this session keeps a copy of it"
        val without = "The system keyring is not available (no Secret Service): no copy of the passphrase would be kept, and without the passphrase nothing recovers the data."

        val kept = browser.get("/protect").bodyAsText()
        assertTrue("length matters more than symbols. $promise" in kept, kept)
        // The probe leaves nothing, and never touches the account of the passphrase.
        assertEquals(mapOf(account to "an older passphrase"), keyring.secrets)

        keyring.failure = "no Secret Service"
        for (page in listOf(browser.get("/protect").bodyAsText(), browser.post("/protect", "passphrase" to "short", "again" to "short").bodyAsText())) {
            assertTrue(without in page, page)
            assertFalse(promise in page, page)
        }
    }

    /** encryption R19: the unlock page names the keyring only when it holds the passphrase of this folder. */
    @Test
    fun namesTheKeyringOnlyWhenItHoldsThePassphrase() = runBlocking {
        encrypted()
        val browser = browser(start())
        val named = "Forgotten? The system keyring of this session keeps it, under HERMES, passphrase/$folder."
        val none = "Forgotten? HERMES finds no copy of it in the system keyring of this session."
        suspend fun says(sentence: String, other: String, page: String? = null) {
            val shown = page ?: browser.get("/unlock").bodyAsText()
            assertTrue(sentence in shown, shown)
            assertFalse(other in shown, shown)
        }
        says(none, named)
        says(none, named, browser.unlock("not the passphrase").bodyAsText())
        keyring.failure = "no Secret Service"
        says(none, named)
        keyring.failure = null
        keyring.secrets[account] = passphrase
        says(named, none)
    }

    /**
     * encryption R1: an encrypted installation starts locked: it listens, opens none of its stores, and prints
     * where to type the passphrase in place of the line of a running HERMES.
     */
    @Test
    fun startsLockedAndOpensNothing() = runBlocking {
        encrypted()
        val before = files()
        val hermes = start()
        assertTrue(hermes.locked)
        assertEquals(listOf("HERMES $version is locked at http://127.0.0.1:${hermes.port}/unlock (profile example). Type the passphrase there to unlock it."), out)
        assertFailsWith<IllegalStateException> { hermes.store }
        val page = browser(hermes).get("/unlock").bodyAsText()
        assertTrue("<title>Unlock · HERMES</title>" in page, page)
        // No store was opened: nothing was written, and SQLite left nothing beside them.
        assertEquals(before, files())
        assertEquals(emptyList(), err)
    }

    /**
     * encryption R2: while HERMES is locked, every page leads to the unlock page, which asks for the passphrase and
     * says where a forgotten one is found; every other request answers 423 and does nothing; the theme is served.
     */
    @Test
    fun everyPageLeadsToTheUnlockPage() = runBlocking {
        encrypted()
        keyring.secrets[account] = passphrase
        val hermes = start(env = env + DISPLAY)
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items%3Fstate%3Dopen", browser.get("/work-items?state=open").goesTo())
        for (page in listOf("/", "/settings", "/learning", "/login", "/roles", "/work-items.csv", "/shared/anything", "/no-such-page")) {
            assertEquals(HttpStatusCode.SeeOther, browser.get(page).status, page)
        }
        for (address in listOf("/refresh", "/settings/secrets", "/settings/passphrase", "/learning/forget", "/login", "/login/setup", "/roles")) {
            assertEquals(HttpStatusCode.Locked, browser.post(address, "confirm" to "on").status, address)
        }
        assertEquals(HttpStatusCode.Locked, browser.delete("/links/1").status)
        for (asset in listOf("app.css", "app.js")) assertEquals(HttpStatusCode.OK, browser.get("/assets/$asset").status, asset)

        val answer = browser.get("/unlock?next=%2Fwork-items")
        assertEquals(HttpStatusCode.OK, answer.status)
        val page = answer.bodyAsText()
        for (part in listOf(
            "<title>Unlock · HERMES</title>", "<h1>Unlock HERMES</h1>", "<form action=\"/unlock?next=%2Fwork-items\" method=\"post\">",
            "<input type=\"password\" name=\"passphrase\" id=\"field-passphrase\" required=\"required\" autocomplete=\"current-password\" autofocus=\"autofocus\">",
            "data-shows=\"field-passphrase\"", ">Show what is typed</button>",
            "Forgotten? The system keyring of this session keeps it, under HERMES, passphrase/$folder.",
            "To start over, stop HERMES and move the directory $folder away: the cache is read again from the tracker, and the recorded history is lost.",
            // A window that nobody unlocked can still be quit (desktop R4).
            "<form action=\"/quit\" method=\"post\">",
        )) assertTrue(part in page, "$part\n$page")
        assertFalse("<nav" in page, "no navigation leads anywhere while HERMES is locked")
        assertTrue(hermes.locked)
        assertEquals(HttpStatusCode.OK, browser.post("/quit").status)
        assertEquals(Ending.QUIT, hermes.ending.await())
    }

    /**
     * encryption R3: the passphrase of the installation opens the stores as a start does, opens the session of the
     * browser and shows the page that was asked; another one answers that it is not the passphrase, and opens nothing.
     */
    @Test
    fun unlocksWithThePassphrase() = runBlocking {
        encrypted()
        val hermes = start()
        val browser = browser(hermes)
        val wrong = browser.unlock("correct horse batterx", next = "/work-items")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        val said = wrong.bodyAsText()
        assertTrue("<p role=\"alert\">This is not the passphrase of this installation.</p>" in said && "<form action=\"/unlock?next=%2Fwork-items\" method=\"post\">" in said, said)
        assertTrue(hermes.locked && browser.cookie(UNLOCKED_COOKIE) == null)
        assertEquals(HttpStatusCode.Unauthorized, browser.post("/unlock").status)
        assertEquals(HttpStatusCode.Forbidden, browser.post("/unlock", "passphrase" to passphrase, origin = "https://elsewhere.example.org").status)
        assertTrue(hermes.locked)

        out.clear()
        val right = browser.unlock(next = "/work-items")
        assertEquals(HttpStatusCode.SeeOther to "/work-items", right.goesTo())
        val cookie = right.headers.getAll(HttpHeaders.SetCookie).orEmpty().single { it.startsWith("$UNLOCKED_COOKIE=") }
        assertTrue("HttpOnly" in cookie && "SameSite=Strict" in cookie && "Max-Age" !in cookie && "Expires" !in cookie, cookie)
        assertFalse(hermes.locked)
        assertEquals(
            listOf(
                "HERMES $version is running at http://127.0.0.1:${hermes.port}/work-items (profile example). Press Ctrl+C to stop.",
                "The history of the work items is recorded in $folder/learning.db at each refresh (profile key learning.record).",
                "Dry run: nothing is written to the tracker.",
            ),
            out,
        )
        // The stores are those of the installation, opened with its key.
        assertEquals(listOf("$mark title"), hermes.store.workItems(tracker, project).map { it.title })
        val page = browser.get("/work-items")
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue("<nav" in page.bodyAsText())
        assertEquals(HttpStatusCode.OK, browser.get("/learning").status)
        // Unlocked, the unlock page leads to the page asked, and never to another site.
        assertEquals(HttpStatusCode.SeeOther to "/learning", browser.get("/unlock?next=%2Flearning").goesTo())
        for (other in listOf("//elsewhere.example.org", "https://elsewhere.example.org", "/unlock", "/protect")) assertEquals("/", pageAsked(other), other)
        // What a browser drops or reads as "/" before it follows an address would make these the address of another site.
        for (other in listOf("/\t/elsewhere.example.org", "/\n/elsewhere.example.org", "/\r/elsewhere.example.org", "/\\elsewhere.example.org", "/ /elsewhere.example.org", "/\u0000/elsewhere.example.org", "/work\u007fitems")) {
            assertEquals("/", pageAsked(other), other)
        }
        assertEquals("/work-items?state=open", pageAsked("/work-items?state=open"))
        assertEquals(emptyList(), err)
    }

    /** encryption R3: the first three wrong tries in a row are answered at once, and each next try waits 5 seconds, until a right one. */
    @Test
    fun slowsDownWrongTries() = runBlocking {
        encrypted()
        val hermes = start()
        val browser = browser(hermes)
        repeat(3) { assertEquals(HttpStatusCode.Unauthorized, browser.unlock("not the passphrase $it").status) }
        assertEquals(emptyList(), waits)
        assertEquals(HttpStatusCode.Unauthorized, browser.unlock("not the passphrase again").status)
        assertEquals(listOf(5), waits)
        // The try after them waits too, right as it is, and the count starts again.
        assertEquals(HttpStatusCode.SeeOther, browser.unlock().status)
        assertEquals(listOf(5, 5), waits)
        val other = browser(hermes)
        assertEquals(HttpStatusCode.Unauthorized, other.unlock("not the passphrase").status)
        assertEquals(listOf(5, 5), waits)
    }

    /**
     * encryption R4: a passphrase sent from another machine is refused without being read, to unlock, to choose or
     * to change it; the people of the network see the unlock page without its form.
     */
    @Test
    fun refusesAPassphraseFromTheNetwork() = runBlocking {
        val key = encrypted()
        val protection = assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        var opened = 0
        val rolesStore = LocalStore.open(dir.resolve("roles-of-the-test.db"))
        for (state in listOf(DoorState.Locked(protection), DoorState.Unlocked(protection, key), DoorState.Undecided)) {
            val before = files()
            val door = Door(folder, state, keyring, { waits += it }, elsewhere = { true }) { opened++; null }
            testApplication {
                application {
                    install(LockGate) { this.door = door }
                    // Unlocked, the gate of the roles is there, as the door adds it when it opens; it is made to take
                    // every call for one of the machine, so that the forms of the door answer for themselves.
                    if (state is DoorState.Unlocked) install(RoleGate) { roles = RoleStore(rolesStore, rounds = 1000) }
                    lockPages(door, Notice(), Restart(CompletableDeferred()), window = false)
                }
                val client = createClient { followRedirects = false }
                suspend fun form(path: String, vararg fields: Pair<String, String>) = client.submitForm(path, parameters { fields.forEach { (name, value) -> append(name, value) } })
                val locked = "HERMES is locked: its owner unlocks it on the machine that runs it."
                val changed = arrayOf("current" to passphrase, "passphrase" to "another passphrase", "again" to "another passphrase")
                if (state is DoorState.Unlocked) {
                    // Unlocked and without a role: another machine reads nothing until an administrator is set, as on an installation in clear.
                    for (answer in listOf(form("/unlock", "passphrase" to passphrase), form("/settings/passphrase", *changed), client.get("/unlock"), client.get("/work-items"), client.get("/assets/app.css"))) {
                        assertEquals(HttpStatusCode.Forbidden to "Set an administrator password on the machine that runs HERMES first.", answer.status to answer.bodyAsText())
                    }
                    // Were a session of the passphrase ever to reach another machine, its forms would be refused as well.
                    for ((path, fields) in listOf("/unlock" to arrayOf("passphrase" to passphrase), "/settings/passphrase" to changed, "/protect" to arrayOf("choice" to "ask"))) {
                        val answer = client.submitForm(path, parameters { fields.forEach { append(it.first, it.second) } }) { header(HttpHeaders.Cookie, "$UNLOCKED_COOKIE=${door.session()}") }
                        assertEquals(HttpStatusCode.Forbidden, answer.status, path)
                        assertTrue(locked in answer.bodyAsText(), path)
                    }
                } else {
                    val unlock = form("/unlock", "passphrase" to passphrase)
                    assertEquals(HttpStatusCode.Forbidden, unlock.status)
                    assertTrue(locked in unlock.bodyAsText())
                    assertEquals(HttpStatusCode.Forbidden, form("/protect", "passphrase" to passphrase, "again" to passphrase).status)
                    assertEquals(HttpStatusCode.Forbidden, form("/protect", "choice" to "clear").status)
                    assertEquals(HttpStatusCode.Locked, form("/settings/passphrase", *changed).status)
                    val page = client.get(if (state is DoorState.Undecided) "/protect" else "/unlock").bodyAsText()
                    // Another machine is not told where the data is.
                    assertTrue(locked in page && "<form" !in page && "$folder" !in page, page)
                    assertEquals(HttpStatusCode.SeeOther, client.get("/work-items").status)
                }
            }
            assertEquals(state, door.state)
            assertEquals(before, files())
        }
        rolesStore.close()
        assertEquals(0, opened)
        assertEquals(emptyMap(), keyring.secrets)
        assertEquals(emptyList(), waits)
        // A key file that cannot be used: another machine is told neither where the data is nor what the file holds.
        val broken = Door(folder, DoorState.Broken("Unexpected JSON token at offset 3"), keyring, { }, elsewhere = { true }) { null }
        testApplication {
            application {
                install(LockGate) { this.door = broken }
                lockPages(broken, Notice(), Restart(CompletableDeferred()), window = true)
            }
            val page = createClient { followRedirects = false }.get("/unlock")
            assertEquals(HttpStatusCode.Locked, page.status)
            val shown = page.bodyAsText()
            assertTrue("HERMES is locked: its owner unlocks it on the machine that runs it." in shown && "$folder" !in shown && "JSON" !in shown && "<form" !in shown, shown)
        }
    }

    /**
     * encryption R3: a try that comes while another one waits after wrong ones is answered at once and is not tried:
     * wrong tries form no queue that would hold the right passphrase back.
     */
    @Test
    fun aTryDuringAWaitIsAnsweredAtOnce() = runBlocking {
        encrypted()
        val protection = assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        val waiting = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var opened = 0
        val door = Door(folder, DoorState.Locked(protection), keyring, { waits += it; waiting.complete(Unit); release.await() }, elsewhere = { false }) { opened++; null }
        testApplication {
            application {
                install(LockGate) { this.door = door }
                lockPages(door, Notice(), Restart(CompletableDeferred()), window = false)
            }
            val client = createClient { followRedirects = false }
            suspend fun unlock(with: String) = client.submitForm("/unlock", parameters { append("passphrase", with) })
            repeat(3) { assertEquals(HttpStatusCode.Unauthorized, unlock("not the passphrase $it").status) }
            coroutineScope {
                val slow = async { unlock("not the passphrase again") }
                waiting.await()
                // The right passphrase itself is not tried: the person types it again once the wait is over.
                val busy = unlock(passphrase)
                assertEquals(HttpStatusCode.TooManyRequests, busy.status)
                assertTrue("<p role=\"alert\">Another passphrase is being checked, after wrong ones: wait a few seconds, then type it again.</p>" in busy.bodyAsText())
                assertEquals(0, opened)
                assertEquals(emptyMap(), keyring.secrets)
                release.complete(Unit)
                assertEquals(HttpStatusCode.Unauthorized, slow.await().status)
            }
            assertEquals(HttpStatusCode.SeeOther, unlock(passphrase).status)
        }
        assertEquals(1, opened)
        assertEquals(listOf(5, 5), waits)
    }

    /**
     * encryption R3: a form that does not say its length, or that is longer than a form of the door can be, is not
     * read: it is answered as a wrong passphrase, whatever it holds.
     */
    @Test
    fun readsNoFormWithoutALengthNorALargeOne() = runBlocking {
        encrypted()
        val hermes = start()
        val form = "passphrase=${passphrase.replace(' ', '+')}"
        // A raw socket: an HTTP client would say the length itself.
        val status = Socket("127.0.0.1", hermes.port).use { socket ->
            val head = "POST /unlock HTTP/1.1\r\nHost: 127.0.0.1:${hermes.port}\r\nContent-Type: application/x-www-form-urlencoded\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write("$head${form.length.toString(16)}\r\n$form\r\n0\r\n\r\n".toByteArray())
            socket.getInputStream().bufferedReader().readLine().split(' ')[1]
        }
        assertEquals("401", status)
        assertTrue(hermes.locked)
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.Unauthorized, browser.post("/unlock", "passphrase" to passphrase, "filler" to "x".repeat(64 * 1024)).status)
        assertTrue(hermes.locked)
        assertEquals(emptyMap(), keyring.secrets)
        assertEquals(HttpStatusCode.SeeOther, browser.unlock().status)
        assertFalse(hermes.locked)
    }

    /**
     * encryption R16: a call that was on its way when the door opened, and so passed before the gate of the roles
     * was there, reads no page and sends no form: it is told to come again.
     */
    @Test
    fun aCallOnItsWayAtTheUnlockReadsNothing() = runBlocking {
        val key = encrypted()
        val protection = assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        for (state in listOf(DoorState.Unlocked(protection, key), DoorState.Clear)) {
            val door = Door(folder, state, keyring, { }, elsewhere = { false }) { null }
            testApplication {
                application {
                    install(LockGate) { this.door = door }
                    lockPages(door, Notice(), Restart(CompletableDeferred()), window = false)
                    // The pages, as a call sees them that started before the gate of the roles was added.
                    routing {
                        get("/work-items") { call.respondText("what a tracker gave") }
                        post("/refresh") { call.respondText("refreshed") }
                    }
                }
                val client = createClient { followRedirects = false }
                val session = "$UNLOCKED_COOKIE=${door.session()}"
                for (answer in listOf(client.get("/work-items") { header(HttpHeaders.Cookie, session) }, client.submitForm("/refresh", parameters { }) { header(HttpHeaders.Cookie, session) })) {
                    assertEquals(HttpStatusCode.ServiceUnavailable to "HERMES is opening its data: load the page again.", answer.status to answer.bodyAsText())
                    assertEquals("1", answer.headers[HttpHeaders.RetryAfter])
                }
                // The door itself answers.
                assertTrue(client.get("/unlock") { header(HttpHeaders.Cookie, session) }.status in setOf(HttpStatusCode.OK, HttpStatusCode.SeeOther))
            }
        }
    }

    /**
     * encryption R16: while no role exists, a browser reads a page only once the passphrase was typed in it, and its
     * session ends when HERMES stops.
     */
    @Test
    fun everyBrowserTypesThePassphrase() = runBlocking {
        encrypted()
        val hermes = start()
        val first = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther, first.unlock().status)
        assertEquals(HttpStatusCode.OK, first.get("/work-items").status)

        // Another account of the machine reaches the port as well: it reads nothing, and writes nothing.
        val second = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", second.get("/work-items").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2F", second.get("/").goesTo())
        assertEquals(HttpStatusCode.Locked, second.post("/learning/forget", "confirm" to "on").status)
        assertEquals(HttpStatusCode.Locked, second.post("/settings/passphrase", "current" to passphrase, "passphrase" to "another passphrase", "again" to "another passphrase").status)
        assertEquals(HttpStatusCode.Locked, second.post("/login/setup", "password" to "a-password", "confirmation" to "a-password").status)
        assertEquals(1L, hermes.store.workItems(tracker, project).size.toLong())
        assertTrue("<form action=\"/unlock\" method=\"post\">" in second.get("/unlock").bodyAsText())
        assertEquals(HttpStatusCode.Unauthorized, second.unlock("not the passphrase").status)
        assertEquals(HttpStatusCode.SeeOther, second.get("/work-items").status)
        assertEquals(HttpStatusCode.SeeOther to "/work-items", second.unlock(next = "/work-items").goesTo())
        assertEquals(HttpStatusCode.OK, second.get("/work-items").status)
        // A cookie that HERMES did not sign opens nothing.
        val forged = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther, forged.get("/work-items").status)
        assertTrue(first.cookie(UNLOCKED_COOKIE) != second.cookie(UNLOCKED_COOKIE))

        // Stopping HERMES locks it, and ends the sessions: after the next unlock, the first browser types again.
        hermes.quitNow()
        val again = start()
        val old = Browser(again.port).also { browsers += it }
        assertEquals(HttpStatusCode.SeeOther, browser(again).unlock().status)
        assertFalse(again.locked)
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", old.get("/work-items").goesTo())
    }

    /**
     * encryption R16: once roles exist, their sign-in is the entry and the passphrase only unlocks; a person signed in
     * before a restart is still signed in after the unlock; a share link opens once HERMES is unlocked.
     */
    @Test
    fun theRolesStayTheEntryOnceTheyExist() = runBlocking {
        encrypted()
        val hermes = start()
        val owner = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther, owner.unlock().status)
        assertEquals(HttpStatusCode.SeeOther to "/", owner.post("/login/setup", "password" to "admin-password", "confirmation" to "admin-password").goesTo())
        assertEquals(HttpStatusCode.OK, owner.get("/work-items").status)

        // Another browser never types the passphrase: it signs in.
        val colleague = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther to "/login", colleague.get("/work-items").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/", colleague.post("/login", "role" to "Admin", "password" to "admin-password").goesTo())
        assertEquals(HttpStatusCode.OK, colleague.get("/work-items").status)
        assertNull(colleague.cookie(UNLOCKED_COOKIE))
        val token = ShareLink(hermes.store, RoleStore(hermes.store)).run {
            create()
            token!!
        }

        hermes.quitNow()
        val again = start()
        val before = browser(again)
        // Nobody signs in before the unlock: the roles are in the cache, which is closed.
        assertEquals(HttpStatusCode.Locked, before.post("/login", "role" to "Admin", "password" to "admin-password").status)
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fshared%2F$token", before.get("/shared/$token").goesTo())
        assertEquals(HttpStatusCode.SeeOther, before.unlock().status)
        // The passphrase unlocked, and is no entry: this browser signs in like the others.
        assertEquals(HttpStatusCode.SeeOther to "/login", before.get("/work-items").goesTo())
        val visitor = browser(again)
        assertEquals(HttpStatusCode.SeeOther to "/links", visitor.get("/shared/$token").goesTo())
        assertEquals(HttpStatusCode.OK, visitor.get("/links").status)
        assertEquals(HttpStatusCode.Forbidden, visitor.post("/refresh").status)
    }

    /** encryption R16: a person signed in before a restart is still signed in once HERMES is unlocked, without the passphrase. */
    @Test
    fun aPersonSignedInStaysSoAfterTheUnlock() = runBlocking {
        encrypted()
        val port = start().let { hermes ->
            assertEquals(HttpStatusCode.SeeOther, browser(hermes).unlock().status)
            hermes.port
        }
        val person = Browser(port).also { browsers += it }
        assertEquals(HttpStatusCode.SeeOther, person.unlock().status)
        assertEquals(HttpStatusCode.SeeOther, person.post("/login/setup", "password" to "admin-password", "confirmation" to "admin-password").status)
        assertNotNull(person.cookie(SESSION_COOKIE))
        running.single().quitNow()

        val again = start("--port", "$port")
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", person.get("/work-items").goesTo())
        assertEquals(HttpStatusCode.SeeOther, browser(again).unlock().status)
        assertEquals(HttpStatusCode.OK, person.get("/work-items").status)
    }

    /** encryption R6: a start asks for the passphrase even when the system keyring holds it: HERMES never unlocks itself. */
    @Test
    fun asksEvenWhenTheKeyringHoldsThePassphrase() = runBlocking {
        encrypted()
        keyring.secrets[account] = passphrase
        val hermes = start()
        assertTrue(hermes.locked)
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", browser(hermes).get("/work-items").goesTo())
        assertEquals(HttpStatusCode.Locked, browser(hermes).post("/refresh").status)
        assertTrue(hermes.locked)
        assertEquals(listOf("HERMES $version is locked at http://127.0.0.1:${hermes.port}/unlock (profile example). Type the passphrase there to unlock it."), out)
    }

    /**
     * encryption R6: the passphrase is written nowhere but in the keyring: no output, no page and no file of the
     * data directory holds it, nor a key that opens the files without it, through choosing it, unlocking and
     * changing it.
     */
    @Test
    fun printsNothingOfThePassphrase() = runBlocking {
        val pages = mutableListOf<String>()
        val said = mutableListOf<String>()
        val next = "a new passphrase of the owner"
        val hermes = start()
        val browser = browser(hermes)
        suspend fun HttpResponse.kept() = also { pages += bodyAsText() + headers.entries().joinToString() }
        browser.post("/protect", "passphrase" to passphrase, "again" to "$passphrase differs").kept()
        assertEquals(HttpStatusCode.SeeOther, browser.post("/protect", "passphrase" to passphrase, "again" to passphrase).kept().status)
        for (page in listOf("/", "/settings", "/learning", "/unlock")) browser.get(page).kept()
        said += out
        hermes.quitNow()

        val again = start()
        val other = browser(again)
        assertEquals(HttpStatusCode.Unauthorized, other.unlock("$passphrase wrong").kept().status)
        assertEquals(HttpStatusCode.SeeOther, other.unlock().kept().status)
        assertEquals(HttpStatusCode.SeeOther, other.post("/settings/passphrase", "current" to passphrase, "passphrase" to next, "again" to next).kept().status)
        for (page in listOf("/settings", "/")) other.get(page).kept()
        said += out

        val key = assertNotNull(ProtectionFile.unlock(assertIs<Protection.Encrypted>(ProtectionFile.read(folder)), next.toCharArray()))
        val secrets = listOf(passphrase, next) + (listOf(key.of(KeyUse.CACHE), key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES))).map(HexFormat.of()::formatHex)
        for (secret in secrets) {
            assertEquals(emptyList(), (said + err).filter { secret in it }, "an output")
            assertEquals(emptyList(), pages.filter { secret in it }.map { it.take(300) }, "a page")
            assertEquals(emptyList(), files().filterValues { secret in String(it.toByteArray(), Charsets.ISO_8859_1) }.keys.toList(), "a file")
        }
        assertEquals(mapOf(account to next), keyring.secrets)
        assertEquals(emptyList(), err)
    }

    /**
     * encryption R9, R8: an installation that never said how it is protected serves only the page that asks. "Continue
     * without encryption" is noted and not asked again; the settings page then offers to encrypt, which stops HERMES
     * so that its next start asks; a passphrase of 12 characters or more, typed twice, encrypts what the directory
     * holds in clear.
     */
    @Test
    fun asksOnceHowToProtectAnInstallation() = runBlocking {
        val hermes = start()
        assertTrue(hermes.locked)
        assertEquals(listOf("HERMES $version waits at http://127.0.0.1:${hermes.port}/protect (profile example). Choose there how to protect this installation."), out)
        val browser = browser(hermes)
        for (page in listOf("/", "/work-items", "/settings", "/unlock")) assertEquals(HttpStatusCode.SeeOther to "/protect", browser.get(page).goesTo(), page)
        assertEquals(HttpStatusCode.Locked, browser.post("/refresh").status)
        val asks = browser.get("/protect").bodyAsText()
        for (part in listOf(
            "<title>Protect this installation · HERMES</title>", "<h1>Protect this installation</h1>", "in $folder.", "A passphrase has 12 characters or more, of any kind: length matters more than symbols.",
            "HERMES cannot erase what a backup made earlier, or the disk itself, may still hold of them.",
            "<input type=\"password\" name=\"passphrase\" id=\"field-passphrase\" required=\"required\" minlength=\"12\" autocomplete=\"new-password\" autofocus=\"autofocus\">",
            "<input type=\"password\" name=\"again\" id=\"field-again\" required=\"required\" minlength=\"12\" autocomplete=\"new-password\">",
            ">Encrypt this installation</button>", "<input type=\"hidden\" name=\"choice\" value=\"clear\">", ">Continue without encryption</button>",
        )) assertTrue(part in asks, "$part\n$asks")
        for ((typed, again, sentence) in listOf(Triple("eleven char", "eleven char", "A passphrase has 12 characters or more."), Triple(passphrase, "$passphrase ", "The two passphrases differ."))) {
            val refused = browser.post("/protect", "passphrase" to typed, "again" to again)
            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertTrue("<p role=\"alert\">$sentence</p>" in refused.bodyAsText())
        }
        assertEquals(emptyMap(), files())

        // In clear: noted in the directory, and the pages are served to everybody on the machine, as before.
        out.clear()
        assertEquals(HttpStatusCode.SeeOther to "/", browser.post("/protect", "choice" to "clear").goesTo())
        assertFalse(hermes.locked)
        assertEquals(Protection.Clear, ProtectionFile.read(folder))
        assertEquals("HERMES $version is running at http://127.0.0.1:${hermes.port}/work-items (profile example). Press Ctrl+C to stop.", out.first())
        assertEquals(HttpStatusCode.OK, browser(hermes).get("/work-items").status)
        hermes.store.replaceProjectCache(tracker, project, listOf(WorkItem(1, "$mark title", WorkItemState.OPEN, "https://tracker.example.org/1")), emptyList())
        hermes.quitNow()

        // Not asked again.
        val clear = start()
        assertFalse(clear.locked)
        assertTrue(out.first().startsWith("HERMES $version is running at "), "$out")
        val later = browser(clear)
        val settings = later.get("/settings").bodyAsText()
        assertTrue("<h2 id=\"encryption\">Encryption</h2>" in settings && "This installation is in clear: whoever gets a copy of $folder reads what HERMES keeps there." in settings, settings)
        assertTrue("<a href=\"/protect\" class=\"button button-secondary\">Encrypt this installation</a>" in settings && "Change the passphrase" !in settings, settings)
        val offer = later.get("/protect").bodyAsText()
        assertTrue("<h1>Encrypt this installation</h1>" in offer && "<input type=\"hidden\" name=\"choice\" value=\"ask\">" in offer && "name=\"passphrase\"" !in offer, offer)
        assertEquals(HttpStatusCode.SeeOther to "/protect", later.post("/protect", "passphrase" to passphrase, "again" to passphrase).goesTo())
        assertFalse(clear.ending.isCompleted)
        assertEquals(HttpStatusCode.SeeOther to "/restart", later.post("/protect", "choice" to "ask").goesTo())
        assertEquals(Protection.Undecided, ProtectionFile.read(folder))
        assertFalse(notInClear(folder.resolve("hermes.db")), "nothing is encrypted until the next start")
        assertTrue("<h1>HERMES is restarting</h1>" in later.get("/restart").bodyAsText())
        assertEquals(Ending.RESTART, clear.ending.await())
        clear.quitNow()

        // The next start asks, and the passphrase encrypts what the directory holds.
        val asked = start()
        assertTrue(asked.locked && " waits at " in out.single(), "$out")
        val owner = browser(asked)
        assertTrue(files().filterValues { mark in String(it.toByteArray(), Charsets.ISO_8859_1) }.isNotEmpty())
        val done = owner.post("/protect", "passphrase" to passphrase, "again" to passphrase)
        assertEquals(HttpStatusCode.SeeOther to "/", done.goesTo())
        assertFalse(asked.locked)
        assertNotNull(owner.cookie(UNLOCKED_COOKIE))
        assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        assertTrue(notInClear(folder.resolve("hermes.db")) && notInClear(folder.resolve("learning.db")))
        assertEquals(emptyList(), files().filterValues { mark in String(it.toByteArray(), Charsets.ISO_8859_1) }.keys.toList())
        assertEquals(listOf("$mark title"), asked.store.workItems(tracker, project).map { it.title })
        assertEquals(passphrase, keyring.secrets[account])
        val home = owner.get("/").bodyAsText()
        assertTrue("<p role=\"status\">This installation is encrypted. The files in clear that it replaced are deleted; HERMES cannot erase what a backup made earlier, or the disk itself, may still hold of them.</p>" in home, home)
        // The page is not a way back to clear, and another browser types the passphrase.
        assertEquals(HttpStatusCode.SeeOther to "/settings", owner.post("/protect", "choice" to "clear").goesTo())
        assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", browser(asked).get("/work-items").goesTo())
        assertEquals(emptyList(), err)
    }

    /** encryption R15: an installation in clear behaves as before: no door, no passphrase, no file changed, and only "Encrypt this installation" in its settings. */
    @Test
    fun anInstallationInClearIsUnchanged() = runBlocking {
        inClear(env)
        LocalStore.open(folder.resolve("hermes.db")).use { it.replaceProjectCache(tracker, project, listOf(WorkItem(1, "$mark title", WorkItemState.OPEN, "https://tracker.example.org/1")), emptyList()) }
        val mark = folder.resolve("protection.json").readText()
        val hermes = start()
        assertFalse(hermes.locked)
        assertEquals(
            listOf(
                "HERMES $version is running at http://127.0.0.1:${hermes.port}/work-items (profile example). Press Ctrl+C to stop.",
                "The history of the work items is recorded in $folder/learning.db at each refresh (profile key learning.record).",
                "Dry run: nothing is written to the tracker.",
            ),
            out,
        )
        val browser = browser(hermes)
        for (page in listOf("/", "/work-items", "/settings", "/learning")) assertEquals(HttpStatusCode.OK, browser.get(page).status, page)
        assertEquals(HttpStatusCode.SeeOther to "/", browser.get("/unlock").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/unlock", "passphrase" to passphrase).goesTo())
        assertEquals(HttpStatusCode.NotFound, browser.post("/settings/passphrase", "current" to passphrase, "passphrase" to passphrase, "again" to passphrase).status)
        assertNull(browser.cookie(UNLOCKED_COOKIE))
        assertEquals(mark, folder.resolve("protection.json").readText())
        assertFalse(notInClear(folder.resolve("hermes.db")) || notInClear(folder.resolve("learning.db")))
        assertEquals(emptyList(), files().keys.filter { it.endsWith(".enc") || it.endsWith(".encrypting") })
        assertEquals(emptyMap(), keyring.secrets)
        assertEquals(emptyList(), waits)
        assertEquals(emptyList(), err)
    }

    /**
     * encryption R10: the system keyring holds the passphrase once it unlocked, written when it was missing and
     * replaced when it differed; no page shows it, and the settings page says that the keyring holds it.
     */
    @Test
    fun keepsACopyInTheKeyring() = runBlocking {
        encrypted()
        val hermes = start()
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.Unauthorized, browser.unlock("not the passphrase").status)
        assertEquals(emptyMap(), keyring.secrets, "a wrong passphrase is kept nowhere")
        assertEquals(HttpStatusCode.SeeOther, browser.unlock().status)
        assertEquals(mapOf(account to passphrase), keyring.secrets)
        val settings = browser.get("/settings").bodyAsText()
        assertTrue("This installation is encrypted: HERMES asks for its passphrase at each start." in settings, settings)
        assertTrue("The system keyring of this session holds the passphrase, under HERMES, $account: a forgotten one is read there." in settings, settings)
        assertTrue("<h3>Change the passphrase</h3>" in settings && "<form action=\"/settings/passphrase\" method=\"post\">" in settings && passphrase !in settings, settings)
        assertFalse("role=\"status\"" in browser.get("/").bodyAsText())
        hermes.quitNow()

        // A keyring that was restored, or a directory that came from another machine: the copy is replaced.
        keyring.secrets[account] = "the passphrase of another time"
        val again = start()
        assertEquals(HttpStatusCode.SeeOther, browser(again).unlock().status)
        assertEquals(mapOf(account to passphrase), keyring.secrets)
    }

    /**
     * encryption R10: the keyring of a system answers a secret it does not hold with an error, as it answers a keyring
     * it cannot read: the copy is written all the same, and only a keyring that refuses the writing is unavailable.
     */
    @Test
    fun writesTheCopyAKeyringDoesNotHold() = runBlocking {
        encrypted()
        val system = object : Keyring {
            val secrets = mutableMapOf<String, String>()

            override fun get(account: String): String = secrets[account] ?: throw KeyringException("No such secret in the collection")

            override fun set(account: String, secret: String) {
                secrets[account] = secret
            }

            override fun delete(account: String) {
                secrets.remove(account)
            }
        }
        val hermes = start(keyring = system)
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther, browser.unlock().status)
        assertEquals(mapOf(account to passphrase), system.secrets)
        assertFalse("role=\"status\"" in browser.get("/").bodyAsText())
        val settings = browser.get("/settings").bodyAsText()
        assertTrue("The system keyring of this session holds the passphrase, under HERMES, $account: a forgotten one is read there." in settings, settings)
        // The same when the passphrase is chosen, then changed.
        val changed = browser.post("/settings/passphrase", "current" to passphrase, "passphrase" to "another passphrase", "again" to "another passphrase")
        assertEquals(HttpStatusCode.SeeOther, changed.status)
        assertEquals(mapOf(account to "another passphrase"), system.secrets)
    }

    /**
     * encryption R10: a system keyring that refuses stops nothing: HERMES unlocks, and says on the page shown after
     * the unlock, and in the settings, that the passphrase is kept nowhere.
     */
    @Test
    fun worksWithoutAKeyring() = runBlocking {
        encrypted()
        val none = MemoryKeyring(failure = "no Secret Service on this session")
        val hermes = start(keyring = none)
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther to "/", browser.unlock().goesTo())
        assertFalse(hermes.locked)
        val sentence = "The system keyring is not available (no Secret Service on this session): the passphrase is kept nowhere, and a forgotten one cannot be recovered."
        assertTrue("<p role=\"status\">$sentence</p>" in browser.get("/").bodyAsText())
        val settings = browser.get("/settings").bodyAsText()
        assertTrue("<p>$sentence</p>" in settings && "holds the passphrase" !in settings, settings)
        assertEquals(HttpStatusCode.OK, browser.get("/work-items").status)
        // The keyring answers again: the next unlock writes the copy.
        none.failure = null
        hermes.quitNow()
        val again = start(keyring = none)
        val other = browser(again)
        assertEquals(HttpStatusCode.SeeOther, other.unlock().status)
        assertEquals(mapOf(account to passphrase), none.secrets)
        assertFalse("role=\"status\"" in other.get("/").bodyAsText())
        assertEquals(emptyList(), err)
    }

    /** encryption R10: while HERMES is locked, no address deletes or resets anything: starting over is moving the directory away, by hand. */
    @Test
    fun deletesNothingWhileLocked() = runBlocking {
        encrypted()
        val hermes = start()
        val before = files()
        val browser = browser(hermes)
        for (address in listOf("/learning/forget", "/roles/delete", "/settings/passphrase", "/settings/profile", "/login/setup", "/sync")) {
            assertEquals(HttpStatusCode.Locked, browser.post(address, "confirm" to "on", "passphrase" to "another passphrase", "again" to "another passphrase").status, address)
        }
        // Neither choosing a passphrase nor "in clear" is offered over an encrypted installation.
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "passphrase" to "another passphrase", "again" to "another passphrase").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "choice" to "clear").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "choice" to "ask").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.get("/protect").goesTo())
        repeat(2) { assertEquals(HttpStatusCode.Unauthorized, browser.unlock("not the passphrase").status) }
        assertEquals(HttpStatusCode.Locked, browser.delete("/unlock/anything").status)
        assertEquals(before, files())
        assertTrue(hermes.locked)
    }

    /**
     * encryption R11: the current passphrase and a new one typed twice change the passphrase at once: the key file is
     * written again and nothing else, the copies made before still open, and the keyring holds the new one. A wrong
     * current passphrase changes nothing.
     */
    @Test
    fun changingThePassphraseUpdatesTheKeyring() = runBlocking {
        val key = encrypted()
        val next = "a new passphrase of the owner"
        val hermes = start()
        val browser = browser(hermes)
        assertEquals(HttpStatusCode.SeeOther, browser.unlock().status)
        val before = files()
        suspend fun change(current: String, typed: String, again: String = typed): String {
            assertEquals(HttpStatusCode.SeeOther to "/settings", browser.post("/settings/passphrase", "current" to current, "passphrase" to typed, "again" to again).goesTo())
            return noticeOf(browser.get("/settings").bodyAsText())!!
        }
        assertEquals("failed: This is not the passphrase of this installation.", change("not the passphrase", next))
        assertEquals("failed: A passphrase has 12 characters or more.", change(passphrase, "too short"))
        assertEquals("failed: The two passphrases differ.", change(passphrase, next, "$next "))
        assertEquals(before, files())
        assertEquals(mapOf(account to passphrase), keyring.secrets)
        assertEquals(HttpStatusCode.Forbidden, browser.post("/settings/passphrase", "current" to passphrase, "passphrase" to next, "again" to next, origin = "https://elsewhere.example.org").status)

        assertEquals("The passphrase was changed: the next start asks for the new one.", change(passphrase, next))
        assertEquals(mapOf(account to next), keyring.secrets)
        val after = files()
        assertEquals(before - "protection.json", after - "protection.json", "the stores and the copies are not written again")
        assertTrue(before["protection.json"] != after["protection.json"])
        // The session of the browser goes on, and the passphrase changes again with the new one as the current one.
        assertEquals(HttpStatusCode.OK, browser.get("/work-items").status)
        assertEquals("failed: This is not the passphrase of this installation.", change(passphrase, "one more passphrase"))
        hermes.quitNow()

        val again = start()
        val other = browser(again)
        assertEquals(HttpStatusCode.Unauthorized, other.unlock(passphrase).status)
        assertEquals(HttpStatusCode.SeeOther, other.unlock(next).status)
        assertEquals(listOf("$mark title"), again.store.workItems(tracker, project).map { it.title })
        // The key of the installation did not change: the copy made before reads with the keys of today.
        val unlocked = assertNotNull(ProtectionFile.unlock(assertIs<Protection.Encrypted>(ProtectionFile.read(folder)), next.toCharArray()))
        assertContentEquals(key.of(KeyUse.COPIES), unlocked.of(KeyUse.COPIES))
        val copies = LearningCopies(folder.resolve("backups"), CopyKeys(unlocked.of(KeyUse.LEARNING), unlocked.of(KeyUse.COPIES)))
        LearningStore.fromRows(dir.resolve("read.db"), copies.rows(copies.list().single())).use { assertEquals(1, it.content().items) }
    }

    /**
     * encryption R9: encrypted files whose key file is missing or cannot be read are not an installation to protect:
     * HERMES says so on its page and its error output, offers no passphrase to choose, and writes nothing.
     */
    @Test
    fun aMissingKeyFileIsSaidAndNothingIsChosen() = runBlocking {
        encrypted()
        val keyFile = folder.resolve("protection.json")
        val kept = keyFile.readText()
        Files.delete(keyFile)
        val missing = "The data of $folder is encrypted and its key file protection.json is missing: put the file back from a backup, or move the directory away to start over."
        for ((text, sentence) in listOf(null to missing, "not a key file" to "The key file of $folder cannot be used (")) {
            text?.let(keyFile::writeText)
            val before = files()
            err.clear()
            val hermes = start()
            assertEquals(listOf("HERMES $version is locked at http://127.0.0.1:${hermes.port}/unlock (profile example)."), out)
            assertTrue(err.single().startsWith(sentence), "$err")
            val browser = browser(hermes)
            assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", browser.get("/work-items").goesTo())
            val page = browser.get("/unlock")
            assertEquals(HttpStatusCode.Locked, page.status)
            val shown = page.bodyAsText()
            assertTrue("<h1>HERMES cannot open its data</h1>" in shown && sentence in shown && "<form" !in shown, shown)
            assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.get("/protect").goesTo())
            assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "passphrase" to passphrase, "again" to passphrase).goesTo())
            assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "choice" to "clear").goesTo())
            assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/unlock", "passphrase" to passphrase).goesTo())
            assertTrue(hermes.locked)
            assertEquals(before, files())
            hermes.quitNow()
        }
        // The file put back from a backup: the installation opens with its passphrase.
        keyFile.writeText(kept)
        assertEquals(HttpStatusCode.SeeOther, browser(start()).unlock().status)
    }

    /**
     * encryption R9: a choice that comes once the installation is decided chooses nothing: the passphrase stays the
     * one that was chosen first, and who sent the late one gets no session (R16) for a passphrase they did not type.
     */
    @Test
    fun aChoiceThatComesLateChoosesNothing() = runBlocking {
        createDataDirectory(folder)
        val opening = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val door = Door(folder, DoorState.Undecided, keyring, { }, elsewhere = { false }) { opening.complete(Unit); release.await(); null }
        coroutineScope {
            val first = async { door.protect(passphrase.toCharArray()) }
            opening.await()
            val late = async { door.protect("another passphrase".toCharArray()) }
            val clear = async { door.stayInClear() }
            release.complete(Unit)
            assertEquals(listOf(Chosen.Done, Chosen.Already, Chosen.Already), listOf(first.await(), late.await(), clear.await()))
        }
        assertIs<DoorState.Unlocked>(door.state)
        assertEquals(mapOf(account to passphrase), keyring.secrets)
        val protection = assertIs<Protection.Encrypted>(ProtectionFile.read(folder))
        assertNotNull(ProtectionFile.unlock(protection, passphrase.toCharArray()))
        assertNull(ProtectionFile.unlock(protection, "another passphrase".toCharArray()))

        // On the pages: two forms sent at once, of which one chooses. The other one reads nothing.
        Files.delete(folder.resolve("protection.json"))
        keyring.secrets.clear()
        val hermes = start()
        val (chooser, other) = browser(hermes) to browser(hermes)
        coroutineScope {
            val chosen = async { chooser.post("/protect", "passphrase" to passphrase, "again" to passphrase) }
            delay(30)
            assertEquals(HttpStatusCode.SeeOther, other.post("/protect", "passphrase" to "another passphrase", "again" to "another passphrase").status)
            assertEquals(HttpStatusCode.SeeOther to "/", chosen.await().goesTo())
        }
        assertNull(other.cookie(UNLOCKED_COOKIE))
        assertEquals(HttpStatusCode.SeeOther to "/unlock?next=%2Fwork-items", other.get("/work-items").goesTo())
        assertEquals(HttpStatusCode.OK, chooser.get("/work-items").status)
        assertEquals(mapOf(account to passphrase), keyring.secrets)
    }

    /**
     * encryption R8: an encryption that stops once its key is written is said, with the passphrase kept by the
     * keyring; nothing is chosen again, and the next start finishes it, or says what still stops it.
     */
    @Test
    fun anEncryptionThatStopsIsFinishedAtTheNextStart() = runBlocking {
        createDataDirectory(folder)
        Files.writeString(folder.resolve("learning-damaged-2026-03-01.db"), "$mark in a base that no longer opens ".repeat(40))
        // What stops the replacement: the name that the encrypted file takes is the one of a directory.
        val obstacle = Files.createDirectories(folder.resolve("learning-damaged-2026-03-01.db.enc"))
        Files.writeString(obstacle.resolve("kept"), "not of HERMES")
        val hermes = start()
        val browser = browser(hermes)
        val answer = browser.post("/protect", "passphrase" to passphrase, "again" to passphrase)
        assertEquals(HttpStatusCode.InternalServerError, answer.status)
        val page = answer.bodyAsText()
        assertTrue("<h1>HERMES cannot open its data</h1>" in page && "The encryption of the data of $folder did not finish (" in page, page)
        assertTrue("The passphrase just chosen is the one of this installation: stop HERMES and start it again, which finishes the encryption, then type it." in page, page)
        assertNull(browser.cookie(UNLOCKED_COOKIE))
        assertEquals(mapOf(account to passphrase), keyring.secrets)
        assertTrue(hermes.locked)
        val waiting = files()
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "passphrase" to "another passphrase", "again" to "another passphrase").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/unlock", browser.post("/protect", "choice" to "clear").goesTo())
        val shown = browser.get("/unlock")
        assertEquals(HttpStatusCode.Locked, shown.status)
        assertTrue("did not finish (" in shown.bodyAsText() && "<form" !in shown.bodyAsText())
        assertEquals(waiting, files())
        hermes.quitNow()

        // While what stopped it is still there, a start says so and serves nothing.
        err.clear()
        assertEquals(Launch.Exit(2), launch(listOf("--profile", exampleProfile()), env, keyring, out::add, err::add, machine) { null })
        assertTrue(err.single().startsWith("local database ${folder.resolve("hermes.db")}: "), "$err")
        assertEquals(waiting, files())

        Files.delete(obstacle.resolve("kept"))
        Files.delete(obstacle)
        val again = start()
        assertEquals(listOf("HERMES $version is locked at http://127.0.0.1:${again.port}/unlock (profile example). Type the passphrase there to unlock it."), out)
        assertEquals(HttpStatusCode.SeeOther, browser(again).unlock().status)
        assertEquals(emptyList(), files().filterValues { mark in String(it.toByteArray(), Charsets.ISO_8859_1) }.keys.toList())
        assertEquals(mapOf(account to passphrase), keyring.secrets)
    }

    /** encryption R3: two windows that unlock at once both end on the page they asked, and the stores open once. */
    @Test
    fun twoWindowsUnlockAtOnce() = runBlocking {
        encrypted()
        val hermes = start()
        out.clear()
        val answers = coroutineScope { listOf("/work-items", "/learning").map { page -> async { browser(hermes).unlock(next = page).goesTo() } }.awaitAll() }
        assertEquals(listOf(HttpStatusCode.SeeOther to "/work-items", HttpStatusCode.SeeOther to "/learning"), answers)
        assertEquals(1, out.count { " is running at " in it }, "$out")
        assertEquals(emptyList(), err)
    }

    /**
     * encryption R3: a cache that the right passphrase does not open, a file damaged or changed outside HERMES, keeps
     * HERMES locked, and the unlock page says the error of the store.
     */
    @Test
    fun aCacheThatDoesNotOpenKeepsHermesLocked() = runBlocking {
        encrypted()
        val cache = folder.resolve("hermes.db")
        Files.write(cache, ByteArray(8192) { 7 })
        val hermes = start()
        val answer = browser(hermes).unlock()
        assertEquals(HttpStatusCode.InternalServerError, answer.status)
        val page = answer.bodyAsText()
        assertTrue("<p role=\"alert\">HERMES stays locked: local database $cache: " in page, page)
        assertTrue(hermes.locked)
        assertTrue(err.single().startsWith("local database $cache: "), "$err")
        // The passphrase was the right one: the keyring keeps it all the same (R10).
        assertEquals(mapOf(account to passphrase), keyring.secrets)
    }

    /**
     * encryption R10: a cache that a newer HERMES upgraded keeps HERMES locked, and the unlock page names the copy that the
     * upgrade kept (storage R37) in place of moving the data away, which would lose the recorded history; put back, the copy
     * opens.
     */
    @Test
    fun aNewerCacheNamesTheCopyToGoBackTo() = runBlocking {
        createDataDirectory(folder)
        val cache = folder.resolve("hermes.db")
        LocalStore.open(cache).close()
        val copy = Files.createDirectories(folder.resolve("backups")).resolve("hermes-v11-2026-12-29.db")
        Files.copy(cache, copy)
        java.sql.DriverManager.getConnection("jdbc:sqlite:$cache").use { c -> c.createStatement().use { it.execute("PRAGMA user_version = 99") } }
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        Encrypting(folder).encrypt(protection, key)
        val hermes = start()
        val browser = browser(hermes)
        val startOver = "To start over, stop HERMES and move the directory $folder away"
        assertTrue(startOver in browser.get("/unlock").bodyAsText())
        val answer = browser.unlock()
        assertEquals(HttpStatusCode.InternalServerError, answer.status)
        for (page in listOf(answer.bodyAsText(), browser.get("/unlock").bodyAsText())) {
            assertTrue("To go back to this HERMES, stop it and put the copy $copy in the place of $cache: what was done since that copy is lost." in page, page)
            assertFalse(startOver in page, page)
        }
        assertTrue("<p role=\"alert\">HERMES stays locked: local database $cache: The local database $cache has schema version 99, newer than" in answer.bodyAsText())
        assertEquals(listOf("local database $cache: ", "To go back to "), listOf(err[0].take("local database $cache: ".length), err[1].take("To go back to ".length)))
        hermes.quitNow()

        Files.move(copy, cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertEquals(HttpStatusCode.SeeOther, browser(start()).unlock().status)
    }

    /**
     * encryption R7: while an unlocked installation works, what a refresh writes is encrypted, and only so: the
     * cache, the learning base, the copy of the day, and a base found in clear, which is set aside sealed; no file
     * of the data directory holds a text of the tracker.
     */
    @Test
    fun writesNothingReadableWhileItWorks() = runBlocking {
        val key = encrypted()
        val profile = parseProfile(java.io.File("../profiles/example.json").readText())
        val settings = profile.deliveryTracker
        val clock = Clock.fixed(Instant.parse("2026-03-18T12:00:00Z"), ZoneOffset.UTC)
        val items = (1..40L).map { WorkItem(it, "$mark title $it", WorkItemState.OPEN, "https://tracker.example.org/$it", description = "$mark text $it ".repeat(40), labels = listOf("state::doing")) }
        suspend fun refresh() = LocalStore.open(folder.resolve("hermes.db"), clock, key.of(KeyUse.CACHE)).use { store ->
            openRecord(profile, folder, err::add, clock, key)!!.use { record ->
                refreshCache(InMemoryTracker(items), store, settings, profile.tracking(), record)
                // The copy of the day is written beside the refresh: waited for.
                record.backUp().join()
            }
        }
        fun readable() = files().filterValues { mark in String(it.toByteArray(), Charsets.ISO_8859_1) }.keys.toList()
        refresh()
        assertEquals(emptyList(), readable())
        assertEquals(emptyList(), err)
        assertTrue("backups/learning-2026-03-18.rows.gz.enc" in files().keys, "${files().keys}")
        assertEquals(emptyList(), files().keys.filter { it.endsWith(".db.gz") || it.endsWith(".tmp") || it.endsWith(".partial") })
        LearningStore.open(folder.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { assertEquals(40, it.items(settings.apiUrl, settings.project).size) }

        // A base in clear put there from outside does not open with the key: it is set aside, sealed.
        val clear = dir.resolve("clear.db")
        LearningStore.open(clear).use { it.recordRefresh(settings.apiUrl, settings.project, listOf(RecordedItem(1, "$mark title", "$mark text", WorkItemState.OPEN, emptyList())), "2026-03-17", "2026-03-17T10:00:00Z") }
        Files.copy(clear, folder.resolve("learning.db"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertTrue(readable().isNotEmpty())
        refresh()
        assertEquals(emptyList(), readable())
        assertTrue("The base was set aside as learning-damaged-2026-03-18.db.enc, and an empty one records again" in err.last(), "$err")
        assertEquals(listOf(folder.resolve("learning-damaged-2026-03-18.db.enc")), basesSetAside(folder))
        val sealed = folder.resolve("learning-damaged-2026-03-18.db.enc")
        val back = Files.newInputStream(sealed).use { input -> Sealed.input(input, Sealed.head(input), key.of(KeyUse.COPIES)).readAllBytes() }
        assertContentEquals(Files.readAllBytes(clear), back)
        // The base that HERMES encrypted and that got damaged is kept as it is: it holds nothing readable.
        Files.write(folder.resolve("learning.db"), ByteArray(8192) { 9 })
        refresh()
        assertEquals(listOf("learning-damaged-2026-03-18.db", "learning-damaged-2026-03-18.db.enc"), basesSetAside(folder).map { it.name })
        assertEquals(emptyList(), readable())
    }

    /** encryption R6: the fields of a form are read as a browser writes them, into characters that are cleared once used. */
    @Test
    fun readsAFormIntoCharactersThatAreCleared() {
        val fields = formFields("passphrase=caf%C3%A9+%26+th%C3%A9+%3D+%F0%9F%94%91%25&again=&choice=clear&passphrase=second&lonely&=nameless&bad=100%zz%4".toByteArray())
        assertEquals(listOf("passphrase", "again", "choice", "lonely", "", "bad"), fields.keys.toList())
        assertEquals("café & thé = \uD83D\uDD11%", String(fields.getValue("passphrase")))
        assertEquals("", String(fields.getValue("again")))
        assertEquals("", String(fields.getValue("lonely")))
        assertEquals("nameless", String(fields.getValue("")))
        assertEquals("100%zz%4", String(fields.getValue("bad")))
        assertEquals(emptyMap(), formFields(ByteArray(0)))
        val form = SecretForm(fields)
        val typed = form["passphrase"]
        assertEquals("clear", form.text("choice"))
        assertEquals(0, form["absent"].size)
        form.close()
        assertTrue(typed.all { it == '\u0000' })
    }
}
