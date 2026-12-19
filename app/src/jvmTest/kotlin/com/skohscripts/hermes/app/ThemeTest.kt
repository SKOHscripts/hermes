package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeTest {
    private val store = LocalStore.open(createTempDirectory("theme-test").resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)

    @AfterTest
    fun close() = store.close()

    private fun header(current: String, viewer: Viewer?) = createHTML().div { pagesNav(current, viewer) }

    /** application-theme R1, R2: the tokens, the components, the fonts with their licence, the stylesheet and the script are served with their types, to a person who is not signed in and in a shared view too; nothing else is served and nothing is written. */
    @Test
    fun servesTheTheme() = testApplication {
        application {
            install(RoleGate) {
                roles = this@ThemeTest.roles
                share = this@ThemeTest.share
            }
            themeAssets()
            homePage()
        }
        val client = createClient { followRedirects = false }
        val types = mapOf(
            "tokens.css" to "text/css", "theme.css" to "text/css", "app.css" to "text/css", "app.js" to "text/javascript",
            "fonts/JetBrainsMono-Regular.woff2" to "font/woff2", "fonts/JetBrainsMono-Bold.woff2" to "font/woff2", "fonts/OFL.txt" to "text/plain",
        )
        for ((file, type) in types) {
            val answer = client.get("/assets/$file")
            assertEquals(HttpStatusCode.OK to type, answer.status to answer.contentType()?.withoutParameters().toString(), file)
        }
        // The suite's files are the pin's: the tokens name the fonts that are served, and the components read the tokens.
        val tokens = client.get("/assets/tokens.css").bodyAsText()
        for (font in listOf("JetBrainsMono-Regular.woff2", "JetBrainsMono-Bold.woff2")) assertTrue("url(\"fonts/$font\")" in tokens, font)
        assertTrue("--accent:" in tokens && "prefers-color-scheme: dark" in tokens)
        assertTrue("var(--accent)" in client.get("/assets/theme.css").bodyAsText())
        assertEquals("wOF2", client.get("/assets/fonts/JetBrainsMono-Bold.woff2").readRawBytes().decodeToString(0, 4))
        assertTrue("SIL OPEN FONT LICENSE" in client.get("/assets/fonts/OFL.txt").bodyAsText())

        for (other in listOf("/assets/", "/assets/other.css", "/assets/fonts/")) assertEquals(HttpStatusCode.NotFound, client.get(other).status, other)
        // Nothing outside the folder: the catalogue is a resource next to it.
        for (outside in listOf("/assets/%2e%2e/messages.properties", "/assets/..%2Fmessages.properties")) assertEquals(HttpStatusCode.BadRequest, client.get(outside).status, outside)
        assertFalse(client.post("/assets/app.css").status == HttpStatusCode.OK)
        assertNull(permissionFor(HttpMethod.Get, "/assets/app.css"))
        assertEquals(Permission.ADMIN_SETTINGS, permissionFor(HttpMethod.Post, "/assets/app.css"))
        assertEquals(Permission.ADMIN_SETTINGS, permissionFor(HttpMethod.Get, "/assetsmore"))

        // With an administrator, a person who is not signed in is sent to the sign-in page, and still gets the theme.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
        assertEquals(HttpStatusCode.SeeOther, client.get("/").status)
        assertEquals(HttpStatusCode.OK, client.get("/assets/app.css").status)
        share.create()
        val shared = share.cookie()
        assertEquals(HttpStatusCode.OK, client.get("/assets/tokens.css") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=$shared") }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/assets/app.css") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=$shared") }.status)
    }

    /** application-theme R3: every page of the application loads the tokens, the components and the application's stylesheet in that order, and the script, and no stylesheet, script, font or image from another origin. */
    @Test
    fun everyPageLoadsTheTheme() = runTest {
        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-data").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }) { null })
        try {
            HttpClient().use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val pages = PAGES.map { it.first } + listOf("/login", "/sync/preview", "/themes/connector", "/work-items/5/edit", "/links/import", "/nowhere-as-shared")
                for (page in pages.dropLast(1)) {
                    val html = client.get("$address$page").bodyAsText()
                    val loaded = Regex("<link href=\"([^\"]+)\" rel=\"stylesheet\">").findAll(html).map { it.groupValues[1] }.toList()
                    assertEquals(STYLESHEETS.map { "/assets/$it" }, loaded, page)
                    assertTrue("<script src=\"/assets/app.js\" defer=\"defer\"></script>" in html, page)
                    val sources = Regex("<(?:link|script|img|iframe|source)[^>]* (?:href|src)=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList()
                    assertEquals(emptyList(), sources.filterNot { it.startsWith("/") && !it.startsWith("//") }, page)
                    assertFalse("@import" in html || "url(" in html, page)
                    assertTrue("<html lang=\"en\">" in html && "name=\"viewport\"" in html, page)
                }
                // The stylesheet and the script ask for nothing from elsewhere either.
                for (file in STYLESHEETS + "app.js") {
                    val text = client.get("$address/assets/$file").bodyAsText()
                    assertFalse(Regex("https?:|//[a-z]").containsMatchIn(text.replace(Regex("/\\*.*?\\*/|//.*", RegexOption.DOT_MATCHES_ALL), "")), file)
                }
            }
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)
    }

    /** application-theme R4: the header of a page has the name, the navigation as a labelled list with the page shown as current, an entry the role may not read greyed with the right it needs, and the session: the open note, who is signed in, "Quit" in a window. */
    @Test
    fun showsTheHeader() {
        val open = header("/links", Viewer(null, Permission.entries.toSet(), open = true))
        assertTrue(open.startsWith("<div>\n  <header class=\"app-bar\"><span class=\"app-name\">HERMES</span>\n    <nav aria-label=\"Pages\">\n      <ul>\n        <li><a href=\"/\">Home</a></li>"), open)
        assertEquals(PAGES.map { message(it.second) }, Regex("<li>(.*?)</li>").findAll(open).map { visible(it.groupValues[1]) }.toList())
        assertEquals(listOf("<a href=\"/links\" aria-current=\"page\">Links</a>"), Regex("<a [^>]*aria-current[^>]*>.*?</a>").findAll(open).map { it.value }.toList())
        assertTrue("<p role=\"note\">Anyone who reaches this application can do everything in it. <a href=\"/login\">Set an administrator password</a></p>" in open, open)
        assertFalse("/logout" in open || "/quit" in open || "aria-disabled" in open || "data-shared" in open)

        val reader = header("/links", Viewer("Reader", setOf(Permission.LINKS_READ, Permission.OWN_SETTINGS), open = false, window = true))
        assertTrue("<li><span aria-disabled=\"true\" title=\"Needs the right: Delivery pages: read\">Work items</span></li>" in reader, reader)
        assertTrue("<li><a href=\"/links\" aria-current=\"page\">Links</a></li>" in reader && "Signed in as Reader" in visible(reader) && "<form action=\"/logout\" method=\"post\">" in reader)
        assertTrue("<form action=\"/quit\" method=\"post\">" in reader && "role=\"note\"" !in reader)
        // Everything of the header is inside it: the pages start after it.
        assertTrue(reader.trimEnd().endsWith("</header>\n</div>"), reader)
    }

    /** application-theme R7: a shared view marks its header, the stylesheet hides under that mark the forms that write and the links to an edit page, keeping a table that a form wraps, and the banner follows the header. */
    @Test
    fun hidesTheFormsOfASharedView() {
        val shared = header("/links", Viewer(null, SHARED_RIGHTS, open = false, shared = true))
        assertTrue("<header class=\"app-bar\" data-shared=\"true\">" in shared, shared)
        assertTrue(shared.trimEnd().endsWith("</header>\n  <p role=\"note\">Read-only view, shared by a link.</p>\n</div>"), shared)
        assertEquals(listOf("Home", "Work items", "Milestones", "Links", "Report", "Themes"), Regex("<li>(.*?)</li>").findAll(shared).map { visible(it.groupValues[1]) }.toList())
        val sheet = ThemeTest::class.java.getResource("/assets/app.css")!!.readText()
        for (rule in listOf("form[method=\"post\"]:not(:has(table))", "form[method=\"post\"] :is(fieldset, input)", "a[href*=\"/edit\"]")) {
            assertTrue(".app-bar[data-shared] ~ $rule" in sheet && ".app-bar[data-shared] ~ * $rule" in sheet, rule)
        }
        assertTrue(Regex("\\.app-bar\\[data-shared] ~ \\* a\\[href\\*=\"/edit\"] \\{ display: none; }").containsMatchIn(sheet))
    }
}
