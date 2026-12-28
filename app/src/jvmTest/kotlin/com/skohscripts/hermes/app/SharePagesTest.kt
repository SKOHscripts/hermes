package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharePagesTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("share-test").resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)

    @AfterTest
    fun close() = store.close()

    private fun administrator() = roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))

    private fun pages(network: Boolean = false, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            val notice = Notice()
            install(RoleGate) {
                roles = this@SharePagesTest.roles
                share = this@SharePagesTest.share
                // The test says where it calls from.
                if (network) fromAnotherMachine = { it.request.headers["X-Test-Remote"] != null }
            }
            rolesPages(roles, notice, share, network)
            sharePages(share, notice)
            backlogPage(example, store, notice)
            linksPage(example, store, notice, LinkSync(example, store, writing(example, store)), share = share)
            linkExports(example, store, LinkSync(example, store, writing(example, store)).links)
            milestonesPage(example, InMemoryTracker(emptyList()), store, notice, {}, writing(example, store))
            reportPage(example, store)
            toDoPage(example, store, notice)
            homePage()
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String, cookie: String? = null, remote: Boolean = false): HttpResponse = get(path) {
        if (cookie != null) header(HttpHeaders.Cookie, cookie)
        if (remote) header("X-Test-Remote", "yes")
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, cookie: String? = null, origin: String? = null): HttpResponse = post(path) {
        if (cookie != null) header(HttpHeaders.Cookie, cookie)
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun HttpResponse.cookie(name: String): String? = headers.getAll(HttpHeaders.SetCookie)?.firstOrNull { it.startsWith("$name=") }?.substringBefore(';')

    private fun HttpResponse.goesTo() = status to headers[HttpHeaders.Location]

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    private suspend fun HttpClient.signIn(role: String, password: String) = form("/login", "role" to role, "password" to password).cookie(SESSION_COOKIE)!!

    /** exports-and-sharing R8, R9: the administrator creates, replaces and stops the share link from the roles page; its address starts with the base, kept without its final "/", or with the address of the page; a base that is no address changes nothing. */
    @Test
    fun managesTheShareLink() = pages { client ->
        administrator()
        val admin = client.signIn("Admin", "admin-password")
        val empty = client.page("/roles", admin).bodyAsText()
        assertParts(
            empty, "<h2 id=\"share-link\">Share link</h2>", "<p class=\"empty\">No share link: nobody reads HERMES without a role.</p>",
            "<p>HERMES answers on this machine only: start it with --network for the link to open elsewhere.</p>", "<form action=\"/roles/share\" method=\"post\">",
            "<input type=\"text\" name=\"base\" value=\"\" size=\"40\">", "<button name=\"action\" type=\"submit\" value=\"save\">Save the address</button>",
            "<button name=\"action\" type=\"submit\" value=\"create\">Create a new link</button>",
        )
        assertFalse("Stop sharing" in empty)

        assertEquals(HttpStatusCode.SeeOther to "/roles", client.form("/roles/share", "action" to "create", "base" to "", cookie = admin).goesTo())
        val first = share.token!!
        assertTrue(Regex("[0-9a-f]{64}").matches(first), first)
        // Without base, the link starts with the address the page was asked at.
        assertParts(client.get("/roles") {
            header(HttpHeaders.Cookie, admin)
            header(HttpHeaders.Host, "desk.example:8003")
        }.bodyAsText(), "<code>http://desk.example:8003/shared/$first</code>")
        client.form("/roles/share", "action" to "save", "base" to "", cookie = admin)
        val created = client.page("/roles", admin).bodyAsText()
        assertParts(
            created, "<p role=\"status\">The address was saved.</p>", "<code>http://localhost:80/shared/$first</code>",
            "<button name=\"action\" type=\"submit\" value=\"stop\">Stop sharing</button>",
        )

        client.form("/roles/share", "action" to "save", "base" to " http://desk.example:8000/ ", cookie = admin)
        assertParts(client.page("/roles", admin).bodyAsText(), "<p role=\"status\">The address was saved.</p>", "<code>http://desk.example:8000/shared/$first</code>", "name=\"base\" value=\"http://desk.example:8000\"")
        for (wrong in listOf("desk.example", "ftp://desk.example", "http://desk.example/hermes", "http://desk example")) {
            client.form("/roles/share", "action" to "create", "base" to wrong, cookie = admin)
            assertParts(client.page("/roles", admin).bodyAsText(), "is no address such as http://machine:8000: nothing was changed.</p>")
        }
        assertEquals("http://desk.example:8000" to first, share.base to share.token)

        client.form("/roles/share", "action" to "create", "base" to "http://desk.example:8000", cookie = admin)
        assertTrue(share.token != first && share.token != null)
        assertParts(client.page("/roles", admin).bodyAsText(), "<p role=\"status\">A new share link was created: the link before it no longer works.</p>")
        client.form("/roles/share", "action" to "stop", "base" to "http://desk.example:8000", cookie = admin)
        assertNull(share.token)
        assertParts(client.page("/roles", admin).bodyAsText(), "<p role=\"status\">Sharing stopped: the link no longer works.</p>", "<p class=\"empty\">No share link: nobody reads HERMES without a role.</p>")

        // The form is the administrator's, and its own site's.
        assertEquals(HttpStatusCode.Forbidden, client.form("/roles/share", "action" to "create", cookie = client.signIn("reader", "reader-password")).status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/roles/share", "action" to "create", cookie = admin, origin = "https://evil.example").status)
        assertNull(share.token)
    }

    /** forecast R35, R36: a view shared by a link opens the page of a release; a role that may not read the milestones does not, and reads the version of a request as a plain text. */
    @Test
    fun opensToTheViewThatReadsTheMilestones() = pages { client ->
        administrator()
        val delivery = example.deliveryTracker
        store.replaceProjectCache(delivery.apiUrl, delivery.project, emptyList(), listOf(Milestone(1, "0.2", true)))
        store.saveSetting(delivery.apiUrl, delivery.project, "links", """[{"request": 500, "version": "0.2"}]""")
        share.create()
        val view = client.page("/shared/${share.token}").cookie(SHARED_COOKIE)!!
        assertEquals(HttpStatusCode.OK, client.page("/milestones/0.2", view).status)
        assertParts(client.page("/links", view).bodyAsText(), "href=\"/milestones/0.2\"")
        val reader = client.signIn("reader", "reader-password")
        assertEquals(HttpStatusCode.Forbidden, client.page("/milestones/0.2", reader).status)
        assertFalse("href=\"/milestones/0.2\"" in client.page("/links", reader).bodyAsText())
    }

    /** exports-and-sharing R10, R11: the link opens a view without sign-in, which reads its five pages and their exports, shows no form that writes, and is refused everywhere else; a wrong token is not found, a person signed in keeps their role, and another link ends the view. */
    @Test
    fun opensASharedView() = pages { client ->
        administrator()
        assertEquals(HttpStatusCode.NotFound, client.page("/shared/").status)
        assertEquals(HttpStatusCode.NotFound, client.page("/shared/anything").status)
        share.create()
        val token = share.token!!
        assertEquals(HttpStatusCode.NotFound, client.page("/shared/${token.dropLast(1)}").status)
        assertEquals(HttpStatusCode.NotFound, client.page("/shared/${token}0").status)
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/links").goesTo())

        val opened = client.page("/shared/$token?status=open&view=version")
        assertEquals(HttpStatusCode.SeeOther to "/links?status=open&view=version", opened.goesTo())
        val set = opened.headers.getAll(HttpHeaders.SetCookie)!!.single()
        assertParts(set, "$SHARED_COOKIE=", "Max-Age=1209600", "Path=/", "HttpOnly", "SameSite=Lax")
        assertFalse(token in set)
        val view = opened.cookie(SHARED_COOKIE)!!
        assertEquals(HttpStatusCode.SeeOther to "/links", client.page("/shared/$token").goesTo())

        val links = client.page("/links", view)
        assertEquals(HttpStatusCode.OK, links.status)
        val html = links.bodyAsText()
        assertParts(html, "<p role=\"note\">Read-only view, shared by a link.</p>", "<header class=\"app-bar\" data-shared=\"true\">", "<a href=\"/links\" aria-current=\"page\">Links</a>")
        // The five pages stand under their headings: "Releases" is the milestones, and "Work items" holds the themes too.
        assertEquals(listOf("Today", "Work items", "Releases", "Links", "Report"), Regex("<nav[^>]*>(.*?)</nav>", RegexOption.DOT_MATCHES_ALL).find(html)!!.groupValues[1].let { nav -> Regex(">([^<>]+)</a>").findAll(nav).map { it.groupValues[1] }.toList() })
        // The view does not show its own link.
        assertFalse("Link to share this view" in html)
        for (read in listOf("/", "/work-items", "/work-items.csv", "/report", "/links/export.csv", "/links/export.html", "/links/export.pdf")) {
            assertTrue(client.page(read, view).status in setOf(HttpStatusCode.OK, HttpStatusCode.SeeOther), read)
        }
        for (path in listOf("/milestones", "/themes", "/themes/any")) assertTrue(sharedOpens(HttpMethod.Get, path), path)

        for (closed in listOf("/to-do", "/features", "/roles", "/links/import", "/work-items/1/edit", "/roles/export.json", "/other")) {
            val refused = client.page(closed, view)
            assertEquals(HttpStatusCode.Forbidden, refused.status, closed)
            assertParts(refused.bodyAsText(), "<p>A shared view only reads: this address is not part of it.</p>", "<p role=\"note\">Read-only view, shared by a link.</p>")
        }
        for (written in listOf("/links", "/refresh", "/roles/share", "/work-items/1", "/")) assertEquals(HttpStatusCode.Forbidden, client.form(written, cookie = view).status, written)
        assertFalse(sharedOpens(HttpMethod.Post, "/links"))
        // The sign-in page stays open to a view.
        assertEquals(HttpStatusCode.OK, client.page("/login", view).status)

        // A person who is signed in keeps their role, and no cookie of a view.
        val reader = client.signIn("reader", "reader-password")
        val kept = client.page("/shared/$token", reader)
        assertEquals(HttpStatusCode.SeeOther to "/links", kept.goesTo())
        assertNull(kept.headers[HttpHeaders.SetCookie])
        assertEquals(HttpStatusCode.Forbidden, client.page("/work-items", "$reader; $view").status)

        // Another link ends the view, and a cookie that is no signature opens nothing.
        share.create()
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/links", view).goesTo())
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/links", "$SHARED_COOKIE=%zz").goesTo())
        share.token = null
        assertEquals(HttpStatusCode.NotFound, client.page("/shared/$token").status)
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/links", view).goesTo())
    }

    /** links R10: a shared view shows the error of a link without a cause that is not plain text. */
    @Test
    fun leavesOutACauseThatIsNotPlainText() = pages { client ->
        administrator()
        LinkStore(store, example.deliveryTracker).change { listOf(RequestLink(101, error = "cannot reach requests.example.org: Connection reset\rby the peer")) }
        share.create()
        val html = client.page("/links", client.page("/shared/${share.token}").cookie(SHARED_COOKIE)!!).bodyAsText()
        assertTrue("Read-only view, shared by a link." in html && ">cannot reach requests.example.org<" in html)
        assertFalse("by the peer" in html)
    }

    /** exports-and-sharing R12: while a link exists, the links page gives the link of its view, with its filters, to who may read the links and the delivery. */
    @Test
    fun showsTheLinkToShare() = pages { client ->
        assertFalse("Link to share this view" in client.page("/links").bodyAsText())
        share.create()
        share.base = "http://desk.example:8000"
        val token = share.token!!
        assertParts(client.page("/links").bodyAsText(), "<a href=\"http://desk.example:8000/shared/$token\">Link to share this view (read only)</a>")
        assertParts(client.page("/links?view=version&status=open").bodyAsText(), "<a href=\"http://desk.example:8000/shared/$token?status=open&amp;view=version\">Link to share this view (read only)</a>")
        administrator()
        assertParts(client.page("/links", client.signIn("Admin", "admin-password")).bodyAsText(), "Link to share this view (read only)</a>")
        // The reader of the links alone would give the delivery, which it does not have.
        val reader = client.page("/links", client.signIn("reader", "reader-password"))
        assertEquals(HttpStatusCode.OK, reader.status)
        assertFalse("Link to share this view" in reader.bodyAsText())
    }

    /** exports-and-sharing R14: in network mode, while no administrator exists, another machine gets nothing, not even the page that creates the administrator; once one exists it is sent to the sign-in page. */
    @Test
    fun refusesAnotherMachineWhileOpen() = pages(network = true) { client ->
        share.create()
        for (path in listOf("/links", "/login", "/", "/shared/${share.token}")) {
            val refused = client.page(path, remote = true)
            assertEquals(HttpStatusCode.Forbidden, refused.status, path)
            assertEquals("Set an administrator password on the machine that runs HERMES first.", refused.bodyAsText())
        }
        assertEquals(HttpStatusCode.Forbidden, client.post("/login/setup") { header("X-Test-Remote", "yes") }.status)
        assertEquals(HttpStatusCode.OK, client.page("/links").status)
        assertFalse("start it with --network" in client.page("/roles").bodyAsText())

        administrator()
        assertEquals(HttpStatusCode.SeeOther to "/login", client.page("/links", remote = true).goesTo())
        assertEquals(HttpStatusCode.OK, client.page("/login", remote = true).status)
        val opened = client.page("/shared/${share.token}", remote = true)
        assertEquals(HttpStatusCode.OK, client.page("/links", opened.cookie(SHARED_COOKIE), remote = true).status)
    }
}
