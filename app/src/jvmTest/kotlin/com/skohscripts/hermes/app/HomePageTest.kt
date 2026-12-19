package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomePageTest {
    private val store = LocalStore.open(createTempDirectory("home-test").resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)

    @AfterTest
    fun close() = store.close()

    private fun tiles(html: String) = Regex("<section class=\"card\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()

    /** skeleton R11: the home page has one tile per page of the navigation, in its order, each with what the page is for and what can be done there, and a link to the documentation; the tile of a page that the role may not read names the right it needs, and a shared view has the tiles of its pages only. */
    @Test
    fun showsTheHomePage() = testApplication {
        application {
            install(RoleGate) {
                roles = this@HomePageTest.roles
                share = this@HomePageTest.share
            }
            homePage()
        }
        val client = createClient { followRedirects = false }
        val html = client.get("/").bodyAsText()
        for (part in listOf(
            "<title>HERMES</title>", "<h1>HERMES</h1>", "<li><a href=\"/\" aria-current=\"page\">Home</a></li>", "<li><a href=\"/work-items\">Work items</a></li>",
            "<a href=\"https://skohscripts.github.io/hermes/\">Documentation</a>",
        )) assertTrue(part in html, "$part\n$html")
        val all = tiles(html)
        // Every page of the navigation but the home page itself, in its order.
        assertEquals(PAGES.drop(1).map { (address, key) -> "<a href=\"$address\">${message(key)}</a>" }, all.map { Regex("<h2>(.*?)</h2>").find(it)!!.groupValues[1] })
        assertEquals(12, all.size)
        assertTrue(all.all { Regex("<p>[^<]+</p>\\s*<ul>\\s*(<li>[^<]+</li>\\s*)+</ul>").containsMatchIn(it) }, html)
        assertEquals(
            listOf("The work items of the project, as the last refresh read them.", "Filter by state, milestone and label", "Read the team flow and the hygiene of the backlog", "Edit one work item, or several at once", "Export the list as CSV"),
            Regex("<(?:p|li)>([^<]+)</(?:p|li)>").findAll(all.first()).map { it.groupValues[1] }.toList(),
        )

        // A role sees every tile; the one of a page it may not read is no link and names the right.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        assertEquals(HttpStatusCode.SeeOther, client.get("/").status)
        val reader = tiles(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("reader")}") }.bodyAsText())
        assertEquals(12, reader.size)
        assertEquals(listOf("<a href=\"/links\">Links</a>"), reader.mapNotNull { Regex("<h2>(<a .*?)</h2>").find(it)?.groupValues?.get(1) })
        val closed = reader.first()
        assertTrue("<h2>Work items</h2>" in closed && "<p>Needs the right" in closed && "<ul>" !in closed, closed)

        // A shared view has the tiles of its five pages.
        share.create()
        val shared = client.get("/") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText()
        assertEquals(listOf("Work items", "Milestones", "Links", "Report", "Themes"), tiles(shared).map { Regex("<h2><a [^>]*>(.*?)</a></h2>").find(it)!!.groupValues[1] })
        assertFalse("Settings" in shared)
    }
}
