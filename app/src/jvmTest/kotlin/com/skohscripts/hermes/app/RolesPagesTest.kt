package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.SheetCell
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.roles.PASSWORD_ROUNDS
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.core.roles.rolesOfFile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.reports.writeWorkbook
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.core.product.productOf
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.HexFormat
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

class RolesPagesTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val directory = createTempDirectory("roles-test")
    private val store = LocalStore.open(directory.resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val everything = Permission.entries
    private val keyring = MemoryKeyring()

    @AfterTest
    fun close() = store.close()

    private fun pages(inWindow: Boolean = false, saved: () -> Boolean = { false }, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val notice = Notice()
            install(RoleGate) {
                roles = this@RolesPagesTest.roles
                window = inWindow
                restartWaits = saved
            }
            rolesPages(roles, notice)
            homePage()
            backlogPage(example, store, notice)
            linksPage(example, store, notice, LinkSync(example, store, writing(example, store)))
            settingsPage(productOf(example), File("../profiles/example.json").copyTo(directory.resolve("profile.json").toFile(), overwrite = true).toPath(), directory, emptyMap(), keyring, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String, cookie: String? = null): HttpResponse = get(path) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, cookie: String? = null, origin: String? = null): HttpResponse = post(path) {
        if (cookie != null) header(HttpHeaders.Cookie, cookie)
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** The cookie a sign-in answers, as a browser sends it back. */
    private fun HttpResponse.session(): String? = headers.getAll(HttpHeaders.SetCookie)?.firstOrNull { it.startsWith("$SESSION_COOKIE=") }?.substringBefore(';')

    private fun HttpResponse.goesTo() = status to headers[HttpHeaders.Location]

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    private suspend fun HttpClient.signIn(role: String, password: String) = form("/login", "role" to role, "password" to password).session()!!

    /** roles-permissions R3: a password is kept as a PBKDF2 hash under a salt of its own, with its rounds, and checked against it; a wrong password, a role that is not enabled or has no hash, and a salt that is no bytes do not pass. */
    @Test
    fun hashesAPassword() {
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b", HexFormat.of().formatHex(hashed("password", "salt".toByteArray(), 1)))
        val one = roles.role(READER, "correct horse")
        val two = roles.role(READER, "correct horse")
        assertTrue(one.passwordHash != two.passwordHash && one.salt != two.salt)
        assertEquals(listOf(64, 32, 1000), listOf(one.passwordHash.length, one.salt.length, one.rounds))
        assertEquals(listOf("links.read", "delivery.read", "releaseNotes.read", "history.read", "settings.own"), one.permissions)
        assertEquals(PASSWORD_ROUNDS, RoleStore(store).role(READER, "x").rounds)
        val all = mapOf("Reader" to one, "Off" to two.copy(enabled = false), "Odd" to one.copy(salt = "abc"), "Empty" to one.copy(passwordHash = ""))
        assertTrue(roles.verified("Reader", "correct horse", all))
        assertEquals(
            List(5) { false },
            listOf("Reader" to "wrong", "Off" to "correct horse", "Odd" to "correct horse", "Empty" to "", "Ghost" to "correct horse").map { roles.verified(it.first, it.second, all) },
        )
    }

    /** roles-permissions R4, R5: an application without administrator is open and says so on its pages; the sign-in page then leads back to HERMES, or creates the role "Admin" from a password of 8 characters typed twice, signs in, and serves the form no more. */
    @Test
    fun createsTheFirstAdministrator() = pages { client ->
        val open = "Anyone who reaches this application can do everything in it. Set an administrator password."
        val back = "<p><a href=\"/\">Go on without a password</a></p>"
        assertParts(client.get("/work-items").bodyAsText(), "<p class=\"app-state\"><a href=\"/login\" class=\"chip chip-short\" title=\"$open\" aria-label=\"No password: $open\">No password</a></p>")
        assertParts(client.get("/login").bodyAsText(), "<h1>Set the administrator password</h1>", "<form action=\"/login/setup\" method=\"post\">", "name=\"confirmation\"", back)
        for ((fields, problem) in listOf(listOf("password" to "short", "confirmation" to "short") to "The password needs 8 characters or more.", listOf("password" to "long enough", "confirmation" to "long enough!") to "The two passwords differ.")) {
            val refused = client.form("/login/setup", *fields.toTypedArray())
            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertParts(refused.bodyAsText(), "<p role=\"alert\">$problem</p>", "<form action=\"/login/setup\" method=\"post\">", back)
        }
        assertEquals(HttpStatusCode.Forbidden, client.form("/login/setup", "password" to "long enough", "confirmation" to "long enough", origin = "https://evil.example").status)
        assertEquals(emptyMap(), roles.roles())

        val created = client.form("/login/setup", "password" to "long enough", "confirmation" to "long enough")
        assertEquals(HttpStatusCode.SeeOther to "/", created.goesTo())
        assertEquals(mapOf(FIRST_ADMINISTRATOR to everything.map { it.key }), roles.roles().mapValues { it.value.permissions })
        assertTrue(roles.verified("Admin", "long enough"))
        val page = client.page("/work-items", created.session()).bodyAsText()
        assertParts(page, "Signed in as Admin")
        assertFalse("role=\"note\"" in page)

        assertEquals(HttpStatusCode.SeeOther to "/login", client.form("/login/setup", "password" to "another one", "confirmation" to "another one").goesTo())
        assertTrue(roles.verified("Admin", "long enough"))
        assertParts(client.get("/login").bodyAsText(), "<h1>Sign in</h1>", "<form action=\"/login\" method=\"post\">", "<option>Admin</option>")
        assertFalse(back in client.get("/login").bodyAsText())
    }

    /** roles-permissions R6, R7, R8: the sign-in page offers the enabled roles; a wrong role or password answers 401 with one sentence; the right password answers a cookie of 14 days that a script does not read, accepted until it is changed, the role gets another password, or the person signs out. */
    @Test
    fun signsInAndOut() = pages { client ->
        roles.save(
            mapOf(
                "Admin" to roles.role(everything, "administrator"), "Reader" to roles.role(READER, "reader-pass"),
                "Notes writer" to roles.role(READER, "notes-pass"), "Off" to roles.role(READER, "off-pass", enabled = false),
            ),
        )
        val form = client.get("/login").bodyAsText()
        assertEquals(listOf("Admin", "Notes writer", "Reader"), Regex("<option>([^<]*)</option>").findAll(form).map { it.groupValues[1] }.toList())
        for ((role, password) in listOf("Reader" to "wrong", "Ghost" to "reader-pass", "Off" to "off-pass", "Reader" to "")) {
            val refused = client.form("/login", "role" to role, "password" to password)
            assertEquals(HttpStatusCode.Unauthorized to null, refused.status to refused.session())
            assertParts(refused.bodyAsText(), "<p role=\"alert\">Incorrect role or password.</p>", "<form action=\"/login\" method=\"post\">")
        }
        assertEquals(HttpStatusCode.Forbidden, client.form("/login", "role" to "Reader", "password" to "reader-pass", origin = "https://evil.example").status)

        val signed = client.form("/login", "role" to "Reader", "password" to "reader-pass")
        assertEquals(HttpStatusCode.SeeOther to "/", signed.goesTo())
        val header = signed.headers[HttpHeaders.SetCookie]!!
        assertParts(header, "$SESSION_COOKIE=Reader.", "Max-Age=1209600", "Path=/", "HttpOnly", "SameSite=Strict")
        val cookie = signed.session()!!
        assertParts(client.page("/work-items", cookie).bodyAsText(), "<form action=\"/logout\" method=\"post\">", "Signed in as Reader <button type=\"submit\">Sign out</button>")
        // A name with a space travels in the cookie.
        assertParts(client.page("/work-items", client.signIn("Notes writer", "notes-pass")).bodyAsText(), "Signed in as Notes writer")

        val changed = cookie.dropLast(1) + if (cookie.last() == '0') '1' else '0'
        for (refused in listOf(changed, "$SESSION_COOKIE=Admin.${cookie.substringAfter('.')}", "$SESSION_COOKIE=Reader", "$SESSION_COOKIE=%zz.00")) {
            assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/work-items", refused).goesTo(), refused)
        }
        // Another password ends the session.
        roles.save(roles.roles() + ("Reader" to roles.role(READER, "another-pass")))
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/work-items", cookie).goesTo())

        val out = client.form("/logout", cookie = client.signIn("Reader", "another-pass"))
        assertEquals(HttpStatusCode.SeeOther to "/login", out.goesTo())
        assertParts(out.headers[HttpHeaders.SetCookie]!!, "$SESSION_COOKIE=;", "Max-Age=0")
    }

    /** roles-permissions R9, R10, R11: once an administrator exists, a request without cookie goes to the sign-in page whatever it asks; a role is refused the pages and the forms it lacks the right for, with the name of the right, and its navigation greys what it may not read. */
    @Test
    fun refusesWhatARoleMayNotDo() = pages { client ->
        roles.save(mapOf("Admin" to roles.role(everything, "administrator"), "Links" to roles.role(listOf(Permission.LINKS_READ), "links-pass")))
        for (path in listOf("/work-items", "/links", "/roles", "/roles/export.json", "/nowhere", "/", "/features")) assertEquals(HttpStatusCode.SeeOther to "/login", client.get(path).goesTo(), path)
        assertEquals(HttpStatusCode.SeeOther to "/login", client.form("/links", "request" to "101").goesTo())
        assertEquals(HttpStatusCode.OK, client.get("/login").status)

        val cookie = client.signIn("Links", "links-pass")
        val links = client.page("/links", cookie)
        assertEquals(HttpStatusCode.OK, links.status)
        assertParts(
            links.bodyAsText(), "<a href=\"/links\" aria-current=\"true\">Connect</a>", "<a href=\"/links\" aria-current=\"page\">Links</a>",
            // A heading is greyed when the role may read none of its pages, with the right of the first one; the page of the insights opens for every role (insights R14).
            "<li><a href=\"/insights\">Steer</a></li>", "<span aria-disabled=\"true\" title=\"Needs the right: Delivery pages: read\">Report</span>",
            "<span aria-disabled=\"true\" title=\"Needs the right: Own settings\">Set up</span>",
            "<span aria-disabled=\"true\" title=\"Needs the right: Sync log: read\">Sync log</span>", "Signed in as Links",
        )
        val refused = client.page("/work-items", cookie)
        assertEquals(HttpStatusCode.Forbidden, refused.status)
        assertParts(refused.bodyAsText(), "<h1>Not allowed</h1>", "<p>The role Links cannot do this: it lacks the right &quot;Delivery pages: read&quot;.</p>", "Signed in as Links")
        assertParts(client.form("/links", "request" to "101", cookie = cookie).also { assertEquals(HttpStatusCode.Forbidden, it.status) }.bodyAsText(), "it lacks the right &quot;Links: write&quot;.")
        assertEquals(emptyList(), LinkStore(store, example.deliveryTracker).all())
        for (path in listOf("/roles", "/roles/export.json", "/nowhere")) assertParts(client.page(path, cookie).also { assertEquals(HttpStatusCode.Forbidden, it.status) }.bodyAsText(), "&quot;Settings and roles&quot;")
        // The home page asks for nothing.
        assertEquals(HttpStatusCode.OK, client.page("/", cookie).status)

        val admin = client.signIn("Admin", "administrator")
        assertEquals(listOf(HttpStatusCode.OK, HttpStatusCode.OK, HttpStatusCode.OK), listOf("/work-items", "/links", "/roles").map { client.page(it, admin).status })
        assertFalse("aria-disabled" in client.page("/links", admin).bodyAsText())
    }

    /** roles-permissions R10: what a page writes passes the write lock with the rights of the person: a role that only writes the links changes neither tracker, an import and a page that forgets to ask included; the administrator and an application without role write, in the request and in the synchronisation that outlives it. */
    @Test
    fun givesTheRightsToTheWriteLock() = testApplication {
        val project = example.deliveryTracker.project
        val profile = example.copy(requestTracker = example.requestTracker!!.copy(steeringSection = SteeringSectionSettings(MarkerSettings("<!-- S:START -->", "<!-- S:END -->"), listOf("Resolved"))))
        val fake = FakeGitLab(TEST_TOKEN)
        val connector = GitLabTracker(example.deliveryTracker.apiUrl, project, TEST_TOKEN, mockClient(fake), descriptionWrites(profile, store), retries = 0)
        val seen = mutableListOf<Set<String>?>()
        val tracker = object : DeliveryTracker by connector {
            override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
                seen += currentCoroutineContext()[CurrentRole]?.capabilities
                return connector.update(number, change)
            }
        }
        val requests = StubRequests(mutableMapOf(), emptyMap()).apply { writable = true }
        val refused = mutableListOf<String>()
        val notice = Notice()
        val dryRun = writing(profile, store)
        val sync = LinkSync(profile, store, dryRun, requests, tracker = tracker, requestsAt = requestsOf(profile, tracker, DryRun(store, example.deliveryTracker.copy(project = ""), byDefault = false)))
        application {
            install(RoleGate) { roles = this@RolesPagesTest.roles }
            rolesPages(roles, notice)
            linksPage(profile, store, notice, sync)
            workbookPages(profile, store, notice, sync)
            syncPage(profile, store, notice, sync, tracker, {}, dryRun, patience = Duration.INFINITE)
            routing {
                post("/links/later") {
                    for (write in listOf<suspend () -> Unit>({ tracker.update(12, WorkItemChange(description = "Goal and more")) }, { requests.updateDescription(101) { "Other" } })) {
                        try {
                            write()
                        } catch (e: TrackerException) {
                            refused += e.message.orEmpty()
                        }
                    }
                }
            }
        }
        val client = createClient { followRedirects = false }
        val links = LinkStore(store, profile.deliveryTracker)
        links.change { listOf(RequestLink(101, listOf(12))) }

        /** Whether the work item and the request were written once [act] is done on trackers that hold no block. */
        suspend fun writes(act: suspend () -> Unit): Pair<Boolean, Boolean> {
            fake.addProject(project, listOf(WorkItem(12, "Export", WorkItemState.OPEN, "https://gitlab.example.org/$project/-/issues/12", "Goal", projectId = 1)))
            requests.requests[101] = Request(101, "Export", "New", "Batch A")
            requests.written.clear()
            act()
            return (fake.workItem(project, 12).description != "Goal") to requests.written.isNotEmpty()
        }
        suspend fun import(cookie: String) {
            val sheet = writeWorkbook("prioritisation", listOf(listOf(SheetCell("requestId"), SheetCell("priority:bo")), listOf(SheetCell(number = 101.0), SheetCell(number = 1.0))))
            client.submitFormWithBinaryData("/links/import", formData { append("workbook", sheet, Headers.build { append(HttpHeaders.ContentDisposition, "filename=\"priorities.xlsx\"") }) }) { header(HttpHeaders.Cookie, cookie) }
        }
        val both = true to true
        val neither = false to false
        assertEquals(both, writes { client.form("/links/sync") })

        roles.save(mapOf("Admin" to roles.role(everything, "administrator"), "Links" to roles.role(listOf(Permission.LINKS_WRITE), "links-pass")))
        val editor = client.signIn("Links", "links-pass")
        for (path in listOf("/links/sync", "/links/101/sync")) {
            assertEquals(neither, writes { assertParts(client.form(path, cookie = editor).bodyAsText(), "it lacks the right &quot;Project: manage the releases, the themes and the sync&quot;.") })
        }
        assertEquals(neither, writes { import(editor) })
        assertParts(client.page("/links/import", editor).bodyAsText(), "<p>No sync ran: your role lacks the right &quot;Project: manage the releases, the themes and the sync&quot;.</p>")
        // A page that would write though it only asks for the links: the locks stop it.
        assertEquals(neither, writes { client.form("/links/later", cookie = editor) })
        assertEquals(listOf("project.manage, workItems.write", "project.manage").map { "the current role may not write to the tracker: it has none of the capabilities $it. The personal token does not change this: the role is at fault." }, refused)

        val admin = client.signIn("Admin", "administrator")
        for (path in listOf("/links/sync", "/links/101/sync", "/sync")) {
            assertEquals(both, writes { client.form(path, cookie = admin) }, path)
            assertEquals(everything.map { it.key }.toSet(), seen.last(), path)
        }
        assertEquals(both, writes { import(admin) })
    }

    /** settings R14: the trackers are for "settings and roles": a role with "own settings" alone sees none of them, and neither their pages nor their forms answer it, the test of an address included. */
    @Test
    fun keepsThePartsFromOwnSettings() = pages { client ->
        roles.save(mapOf("Admin" to roles.role(everything, "admin-pass"), "Reader" to roles.role(READER, "reader-pass")))
        val reader = client.signIn("Reader", "reader-pass")
        val listed = """{"name": "example", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7"}]}}"""
        val file = directory.resolve("profile.json")
        Files.writeString(file, listed)
        assertFalse("/settings/trackers" in client.page("/settings", reader).bodyAsText())
        for (path in listOf("/settings/add-tracker", "/settings/trackers/app", "/settings/trackers/app/take-out")) {
            assertEquals(HttpStatusCode.Forbidden, client.page(path, reader).status, path)
            assertEquals(HttpStatusCode.Forbidden, client.form(path, "v:address" to "https://gitlab.example.org/example-group/lib", "do" to "test", cookie = reader).status, path)
        }
        assertEquals(listed, Files.readString(file))
        assertTrue("/settings/trackers/app" in client.page("/settings", client.signIn("Admin", "admin-pass")).bodyAsText())
    }

    /** settings R5: a role that has "own settings" alone has one button on the settings page, for the secrets, and no profile; the administrator has one too, which saves both. */
    @Test
    fun givesOneButtonToSaveTheSettings() = pages { client ->
        roles.save(mapOf("Admin" to roles.role(everything, "admin-pass"), "Reader" to roles.role(READER, "reader-pass")))
        val reader = client.signIn("Reader", "reader-pass")
        suspend fun page(cookie: String) = client.page("/settings", cookie).bodyAsText().substringAfter("<main")
        fun buttons(html: String) = Regex("<button type=\"submit\"[^>]*>([^<]*)</button>").findAll(html).map { it.groupValues[1] }.toList()
        val own = page(reader)
        assertEquals(listOf("Save the secrets"), buttons(own))
        assertFalse("<h2>Profile</h2>" in own, own)
        assertEquals(listOf("Save the settings"), buttons(page(client.signIn("Admin", "admin-pass"))))

        assertEquals(HttpStatusCode.Forbidden, client.form("/settings/profile", "token" to "typed", cookie = reader).status)
        assertEquals(emptyMap(), keyring.secrets)
        assertEquals(HttpStatusCode.SeeOther to "/settings", client.form("/settings/secrets", "token" to "typed", cookie = reader).goesTo())
        assertEquals(mapOf("example/delivery-tracker" to "typed"), keyring.secrets)
    }

    /** settings R4: in a window, each page but "Settings", which has its own, starts with the button that restarts HERMES while what was saved waits, for who may press it; without window, once nothing waits and in the answer to a form, it has none. */
    @Test
    fun saysOnEachPageThatARestartWaits() {
        var waits = true
        for (window in listOf(true, false)) pages(window, { waits }) { client ->
            roles.save(emptyMap())
            suspend fun offered(path: String, cookie: String? = null) = "action=\"/restart\"" in client.page(path, cookie).bodyAsText().substringAfter("<main").substringBefore("<h1")
            for (path in listOf("/", "/work-items", "/links", "/roles")) assertEquals(window, offered(path), path)
            // That of a tracker and the one that adds it say nothing by themselves; "Settings" does, with what it saved.
            val tracker = Regex("href=\"(/settings/trackers/[^\"]+)\"").find(client.page("/settings").bodyAsText())!!.groupValues[1]
            for (path in listOf("/settings/add-tracker", tracker)) assertEquals(window, offered(path), path)
            assertFalse(offered("/settings"))
            waits = false
            assertFalse(offered("/"))
            waits = true
            roles.save(mapOf("Admin" to roles.role(everything, "admin-pass"), "Guest" to roles.role(listOf(Permission.DELIVERY_READ), "guest-pass"), "Reader" to roles.role(READER, "reader-pass")))
            assertEquals(window, offered("/", client.signIn("Admin", "admin-pass")))
            assertFalse(offered("/", client.signIn("Guest", "guest-pass")))
            // The same page, to read it then as the answer to a form.
            val reader = client.signIn("Reader", "reader-pass")
            val answer = client.form("/roles", "name" to "Other", cookie = reader)
            assertEquals(window to HttpStatusCode.Forbidden, offered("/roles", reader) to answer.status)
            assertFalse("action=\"/restart\"" in answer.bodyAsText())
        }
    }

    /** roles-permissions R12, R13, R14, R15: the roles page lists the roles, their rights and their state in chips, and who can do what; its form creates a role from a preset, from the boxes or as a reader, and replaces one; the last administrator is neither deleted nor demoted; the roles are exported without any password. */
    @Test
    fun managesTheRoles() = pages { client ->
        assertParts(client.get("/roles").bodyAsText(), "<p class=\"empty\">No role yet.</p>", "<option value=\"fullEditor\">Full editor</option>", "<input type=\"checkbox\" name=\"permission\" value=\"links.write\">")
        suspend fun saved(vararg fields: Pair<String, String>, cookie: String? = null): String? {
            assertEquals(HttpStatusCode.SeeOther to "/roles", client.form("/roles", *fields, cookie = cookie).goesTo())
            return noticeOf(client.page("/roles", cookie).bodyAsText())
        }
        assertEquals("Role Reader saved.", saved("name" to " Reader ", "password" to "reader-pass"))
        assertEquals("Role Editor saved.", saved("name" to "Editor", "password" to "editor-pass", "preset" to "fullEditor", "permission" to "settings.admin"))
        assertEquals("Role Links saved.", saved("name" to "Links", "password" to "links-pass", "permission" to "links.write", "permission" to "everything"))
        assertEquals("failed: A role needs a name and a password.", saved("name" to "Links", "password" to ""))
        assertEquals("failed: A role needs a name and a password.", saved("name" to " ", "password" to "some-pass"))
        assertEquals(
            mapOf(
                "Reader" to READER.map { it.key }, "Links" to listOf("links.write"),
                "Editor" to listOf("links.read", "delivery.read", "releaseNotes.read", "history.read", "links.write", "workItems.write", "project.manage", "settings.own"),
            ),
            roles.roles().mapValues { it.value.permissions },
        )
        assertTrue(roles.verified("Links", "links-pass"))
        assertEquals(HttpStatusCode.Forbidden, client.form("/roles", "name" to "Evil", "password" to "evil-pass", origin = "https://evil.example").status)

        // With an administrator, the page asks for the right, and the last administrator stays one.
        assertEquals(HttpStatusCode.SeeOther to "/roles", client.form("/roles", "name" to "Boss", "password" to "boss-pass", "preset" to "administrator").goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/login", client.get("/roles").goesTo())
        val boss = client.signIn("Boss", "boss-pass")
        assertParts(client.page("/roles", boss).bodyAsText(), "<p role=\"status\">Role Boss saved.</p>")
        assertEquals("failed: The last administrator must keep the right \"Settings and roles\": nothing was changed.".replace("\"", "&quot;"), saved("name" to "Boss", "password" to "boss-pass", "preset" to "reader", cookie = boss))
        assertEquals("Role Links saved.", saved("name" to "Links", "password" to "new-links-pass", "preset" to "linksEditor", cookie = boss))
        assertTrue(roles.verified("Links", "new-links-pass") && !roles.verified("Links", "links-pass"))

        val page = client.page("/roles", boss).bodyAsText()
        assertEquals(
            listOf(
                listOf("Role", "Rights", "State", "Delete"),
                listOf("Boss", "Links: read Delivery pages: read Release notes: read Sync log: read Links: write Work items: write Project: manage the releases, the themes and the sync Release notes: write Load by person: read Own settings Settings and roles", "enabled", "Delete Boss Delete"),
            ),
            rows(page).take(2),
        )
        val matrix = rows(page).dropWhile { it != listOf("Right", "Boss", "Editor", "Links", "Reader") }
        assertEquals(listOf("Links: read", "yes", "yes", "yes", "yes"), matrix[1])
        assertEquals(listOf("Links: write", "yes", "yes", "yes", "–"), matrix[5])
        // No preset but the administrator's measures people (machine-learning R34).
        assertEquals(listOf("Load by person: read", "yes", "–", "–", "–"), matrix[9])
        assertEquals(listOf("Settings and roles", "yes", "–", "–", "–"), matrix[11])
        assertParts(
            page, "<h2>Who can do what</h2>", "<p>A role restricts this application only. Give a person who must only read a tracker token that can only read.</p>",
            "<a href=\"/roles/export.json\" class=\"button button-secondary\">Export the roles as a file</a>", "<form action=\"/roles/delete\" method=\"post\"><input type=\"hidden\" name=\"name\" value=\"Boss\">",
            // Each right of a role is a chip, and so is its state.
            "<td><span class=\"chips\"><span class=\"chip\">Links: read</span><span class=\"chip\">Delivery pages: read</span>", "<td><span class=\"chip\">enabled</span></td>",
        )
        // A role that is not enabled is the one to look at: its state is outlined.
        roles.save(roles.roles() + ("Off" to roles.role(READER, "off-pass", enabled = false)))
        assertParts(client.page("/roles", boss).bodyAsText(), "<td><span class=\"chip chip-short\">not enabled</span></td>")
        roles.save(roles.roles() - "Off")

        suspend fun deleted(vararg fields: Pair<String, String>): String? {
            assertEquals(HttpStatusCode.SeeOther to "/roles", client.form("/roles/delete", *fields, cookie = boss).goesTo())
            return noticeOf(client.page("/roles", boss).bodyAsText())
        }
        assertEquals("failed: The last administrator cannot be deleted.", deleted("name" to "Boss", "confirm" to "on"))
        assertEquals(null, deleted("name" to "Ghost", "confirm" to "on"))
        assertEquals(null, deleted("name" to "Reader"))
        assertEquals("Role Reader deleted.", deleted("name" to "Reader", "confirm" to "on"))
        assertEquals(setOf("Boss", "Editor", "Links"), roles.roles().keys)
        assertEquals(HttpStatusCode.Forbidden, client.form("/roles/delete", "name" to "Links", "confirm" to "on", cookie = boss, origin = "https://evil.example").status)

        val file = client.page("/roles/export.json", boss)
        assertEquals("attachment; filename=\"roles.json\"", file.headers[HttpHeaders.ContentDisposition])
        val text = file.bodyAsText()
        // A file read has its rights in the order of their keys.
        assertEquals(roles.roles().mapValues { it.value.copy(permissions = it.value.permissions.sorted()) }, rolesOfFile(text))
        assertParts(text, "\"rounds\": 1000", "\"enabled\": true", "\"passwordHash\": \"")
        assertFalse("boss-pass" in text)
    }

    /** roles-permissions R16, R17: at start the roles file of the data folder is taken when no role exists, and the roles page says from where and when; a file that is not valid is said and nothing is taken; the file is left where it is. */
    @Test
    fun takesTheRolesFile() = pages { client ->
        val err = mutableListOf<String>()
        val file = directory.resolve("roles.json")
        importRolesFile(roles, file, err::add)
        Files.writeString(file, """{"Reader": {"permissions": ["links.read"], "passwordHash": "00ff", "salt": "abcd"}}""")
        importRolesFile(roles, file, err::add)
        assertEquals(listOf("roles: $file is not a valid roles file, nothing was taken from it") to emptyMap(), err to roles.roles())
        assertEquals(null, roles.imported)

        val admin = RoleStore(store, rounds = 1000).role(everything, "administrator")
        Files.writeString(file, ROLES_JSON.encodeToString(mapOf("Admin" to admin)))
        val at = Instant.parse("2026-03-18T10:00:00Z")
        importRolesFile(roles, file, err::add, at)
        assertEquals(mapOf("Admin" to admin.copy(permissions = admin.permissions.sorted())) to 1, roles.roles() to err.size)
        assertTrue(Files.exists(file))
        assertParts(client.page("/roles", client.signIn("Admin", "administrator")).bodyAsText(), "<p>The roles were taken from $file on ${localTime(at)}.</p>")

        // A role exists: another file changes nothing.
        Files.writeString(file, ROLES_JSON.encodeToString(mapOf("Other" to admin)))
        importRolesFile(roles, file, err::add)
        assertEquals(setOf("Admin"), roles.roles().keys)
    }
}
