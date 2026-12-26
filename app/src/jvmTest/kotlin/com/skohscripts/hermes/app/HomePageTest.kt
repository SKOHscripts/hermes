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

    /** The headings of the tiles, each with the count of its tiles. */
    private fun groups(html: String) = Regex("<section class=\"tile-group\">\\s*<h2>(.*?)</h2>(.*?)(?=<section class=\"tile-group\">|<p><a href=\"https)", RegexOption.DOT_MATCHES_ALL)
        .findAll(html).map { it.groupValues[1] to tiles(it.groupValues[2]).size }.toList()

    private fun tiles(html: String) = Regex("<section class=\"card\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()

    /** skeleton R8: while the delivery tracker has no token, the home page says so and leads to the settings, for a role that may give one only. */
    @Test
    fun saysThatTheTokenIsMissing() = testApplication {
        application {
            install(RoleGate) { roles = this@HomePageTest.roles }
            homePage(noToken = true)
        }
        val said = Regex("<p>The delivery tracker has no token, so HERMES reads nothing\\. .* start HERMES again\\. <a href=\"/settings\">Settings</a></p>")
        assertTrue(said.containsMatchIn(client.get("/").bodyAsText()))
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        for ((role, shown) in listOf("Admin" to true, "reader" to false)) {
            assertEquals(shown, said.containsMatchIn(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText()), role)
        }
    }

    /** skeleton R11: the home page has one tile per page of the navigation, in its order and under its heading, each with what the page is for and what can be done there, and a link to the documentation; the tile of a page that the role may not read names the right it needs, and a shared view has the tiles of its pages only. */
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
            "<title>HERMES</title>", "<h1>HERMES</h1>", "<li><a href=\"/\" aria-current=\"page\">Home</a></li>", "<li><a href=\"/to-do\">Work items</a></li>",
            "<a href=\"https://skohscripts.github.io/hermes/\">Documentation</a>",
        )) assertTrue(part in html, "$part\n$html")
        val all = tiles(html)
        // Every page of the navigation but the home page itself, in its order.
        assertEquals(PAGES.drop(1).map { (address, key) -> "<a href=\"$address\">${message(key)}</a>" }, all.map { Regex("<h3>(.*?)</h3>").find(it)!!.groupValues[1] })
        assertEquals(13, all.size)
        // The tiles stand under the headings of the navigation, the home page aside.
        assertEquals(listOf("Work items" to 4, "Releases" to 2, "Links" to 3, "Report" to 1, "Settings" to 3), groups(html))
        assertTrue(all.all { Regex("<p>[^<]+</p>\\s*<ul>\\s*(<li>[^<]+</li>\\s*)+</ul>").containsMatchIn(it) }, html)
        assertEquals(
            listOf("The work items of the project, as the last refresh read them.", "Filter by state, milestone and label", "Read the team flow and the hygiene of the backlog", "Edit one work item, or several at once", "Export the list as CSV"),
            Regex("<(?:p|li)>([^<]+)</(?:p|li)>").findAll(all[1]).map { it.groupValues[1] }.toList(),
        )

        // A role sees every tile; the one of a page it may not read is no link and names the right.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        assertEquals(HttpStatusCode.SeeOther, client.get("/").status)
        val reader = tiles(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("reader")}") }.bodyAsText())
        assertEquals(13, reader.size)
        assertEquals(listOf("<a href=\"/links\">Links</a>"), reader.mapNotNull { Regex("<h3>(<a .*?)</h3>").find(it)?.groupValues?.get(1) })
        val closed = reader[1]
        assertTrue("<h3>Work items</h3>" in closed && "<p>Needs the right" in closed && "<ul>" !in closed, closed)

        // A shared view has the tiles of its five pages.
        share.create()
        val shared = client.get("/") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText()
        assertEquals(listOf("Work items", "Themes", "Milestones", "Links", "Report"), tiles(shared).map { Regex("<h3><a [^>]*>(.*?)</a></h3>").find(it)!!.groupValues[1] })
        assertEquals(listOf("Work items" to 2, "Releases" to 1, "Links" to 1, "Report" to 1), groups(shared))
        assertFalse("Settings" in shared)
    }
}
