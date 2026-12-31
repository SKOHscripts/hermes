package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.core.product.productOf
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.p
import kotlinx.html.stream.createHTML
import java.io.File
import java.nio.file.Files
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

    /** The markup without the line breaks and the indentation between its elements. */
    private fun flat(html: String) = html.replace(Regex(">\\s+<"), "><").trim()

    /** One row of the navigation, "tabs" or "subtabs", or nothing when the header has none. */
    private fun row(html: String, name: String) = Regex("<nav class=\"$name\".*?</nav>").find(html)?.value.orEmpty()

    private fun entries(html: String, name: String) = Regex("<li>(.*?)</li>").findAll(row(html, name)).map { visible(it.groupValues[1]) }.toList()

    private fun marks(html: String) = Regex("<a [^>]*aria-current[^>]*>.*?</a>").findAll(html).map { it.value }.toList()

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
            "tokens.css" to "text/css", "theme.css" to "text/css", "app.css" to "text/css", "app.js" to "text/javascript", "logo.svg" to "image/svg+xml",
            "fonts/Inter-Variable.woff2" to "font/woff2", "fonts/JetBrainsMono-Regular.woff2" to "font/woff2", "fonts/JetBrainsMono-Bold.woff2" to "font/woff2",
            "fonts/OFL.txt" to "text/plain", "fonts/OFL-Inter.txt" to "text/plain",
        )
        for ((file, type) in types) {
            val answer = client.get("/assets/$file")
            assertEquals(HttpStatusCode.OK to type, answer.status to answer.contentType()?.withoutParameters().toString(), file)
        }
        // The suite's files are the pin's: the tokens name the fonts that are served, and the components read the tokens.
        val tokens = client.get("/assets/tokens.css").bodyAsText()
        for (font in listOf("Inter-Variable.woff2", "JetBrainsMono-Regular.woff2", "JetBrainsMono-Bold.woff2")) assertTrue("url(\"fonts/$font\")" in tokens, font)
        assertTrue("--accent:" in tokens && "prefers-color-scheme: dark" in tokens)
        assertTrue("var(--accent)" in client.get("/assets/theme.css").bodyAsText())
        assertEquals("wOF2", client.get("/assets/fonts/JetBrainsMono-Bold.woff2").readRawBytes().decodeToString(0, 4))
        assertEquals("wOF2", client.get("/assets/fonts/Inter-Variable.woff2").readRawBytes().decodeToString(0, 4))
        for (licence in listOf("OFL.txt", "OFL-Inter.txt")) assertTrue("SIL OPEN FONT LICENSE" in client.get("/assets/fonts/$licence").bodyAsText(), licence)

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
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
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

    /**
     * application-theme R20: a line under a value, a note and the sentence of an empty list are written with their role, and so are, on
     * the pages, the cell that names a row, the key of a setting and what qualifies its name.
     */
    @Test
    fun writesTheRoleOfATextInItsMarkup() = runTest {
        assertEquals("<p>#12<br><span class=\"sub\">waits for #10</span></p>", flat(createHTML().p { +"#12"; under { +"waits for #10" } }))
        assertEquals("<div><p class=\"note\">Counted over 26 weeks.</p></div>", flat(createHTML().div { note { +"Counted over 26 weeks." } }))
        assertEquals("<div><p class=\"empty\">None.</p></div>", flat(createHTML().div { empty("None.") }))

        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-roles").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            HttpClient().use { client ->
                val address = "http://127.0.0.1:${running.port}"
                // The cell that names a row, and no other, has the class the stylesheet makes stronger.
                val items = client.get("$address/work-items").bodyAsText()
                val rows = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(items.substringAfter("<tbody>")).map { it.groupValues[1] }.filter { "<td class=\"col-" in it }.toList()
                assertTrue(rows.size > 5)
                for (row in rows) assertEquals(1, Regex("<td class=\"col-main\">").findAll(row).count(), row)
                // An empty list says so in a sentence of its own role.
                assertTrue("<p class=\"empty\">Nothing was held back since HERMES started.</p>" in client.get("$address/sync/held").bodyAsText())
            }
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)

        // On the page of the settings: a key in the monospace, what qualifies it apart, and the help under the field in its element.
        val text = File("../profiles/example.json").readText()
        val folder = createTempDirectory("theme-settings")
        val file = folder.resolve("profile.json").also { Files.writeString(it, text) }
        testApplication {
            application { settingsPage(productOf(parseProfile(text)), file, folder, emptyMap(), MemoryKeyring(), Notice()) }
            val settings = createClient { followRedirects = false }.get("/settings").bodyAsText()
            assertTrue("<code>name</code> <span class=\"qualifier\">(required)</span>" in settings)
            assertFalse("</code> (required)" in settings)
            assertTrue(Regex("<small id=\"help:name\">[^<]+</small>").containsMatchIn(settings))
        }
    }

    /**
     * application-theme R21: a zero, a share of zero, a dash, an unchanged and an unknown value say nothing, in the language of the
     * page, and a figure that holds one is written as receding; a number that is not zero is left alone.
     */
    @Test
    fun recedesWhatSaysNothing() {
        for (quiet in listOf("0", " 0 ", "0 %", "0%", "0\u202F%", "0.0", "0,00 %", "–", "-", "=", "n/a")) assertTrue(recedes(quiet), quiet)
        for (said in listOf("", "1", "10", "0.5", "40 %", "100 %", "#0", "0 d", "2026-01-01", "none", "n/d")) assertFalse(recedes(said), said)
        try {
            useLanguage("fr")
            assertTrue(recedes("n/d"))
            assertFalse(recedes("n/a"))
        } finally {
            useLanguage("en")
        }
        val figures = flat(createHTML().dl { figure("late", "0", "none"); figure("open", "12", "of 40"); figure("share", "0 %"); figure("due", NO_VALUE) })
        assertTrue("<span class=\"figure zero\">0</span><span class=\"muted\">none</span>" in figures, figures)
        assertTrue("<span class=\"figure\">12</span><span class=\"muted\">of 40</span>" in figures, figures)
        assertTrue("<span class=\"figure zero\">0 %</span>" in figures && "<span class=\"figure zero\">–</span>" in figures, figures)
    }

    /** application-theme R5: the line under the title of a page that reads the project names the project and its tracker in the secondary colour of the theme, and the other pages have none. */
    @Test
    fun mutesTheProjectLine() = runTest {
        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-line").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            HttpClient().use { client ->
                val without = setOf("/settings", "/roles", "/learning")
                for (page in PAGES.map { it.first } + listOf("/sync/preview", "/sync/held")) {
                    val html = client.get("http://127.0.0.1:${running.port}$page").bodyAsText()
                    // On the pages that say the last refresh, the line goes on after the project (R10).
                    val lines = Regex("</h1>\\s*<p class=\"$SECONDARY\">([^<]*)").findAll(html).map { it.groupValues[1].substringBefore(" · ") }.toList()
                    assertEquals(if (page in without) emptyList() else listOf("example-group/example-project on 127.0.0.1"), lines, page)
                }
            }
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)
    }

    /** application-theme R10: the title of a page stands with its line and its buttons; the line ends with the last refresh, and "Refresh" is a text button, the first. */
    @Test
    fun showsTheTitleOfAPage() = runTest {
        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-title").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            HttpClient().use { client ->
                val refreshes = setOf("/to-do", "/work-items", "/milestones")
                for ((page, heading) in listOf("/to-do" to "To do", "/work-items" to "Work items", "/themes" to "Themes", "/milestones" to "Releases", "/report" to "Weekly report")) {
                    val html = flat(client.get("http://127.0.0.1:${running.port}$page").bodyAsText())
                    val title = Regex(
                        "<div class=\"title-row\"><div><h1>([^<]*)</h1><p class=\"muted\">example-group/example-project on 127\\.0\\.0\\.1 · last refresh " +
                            "<span class=\"mono\">\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}</span></p></div>(<div class=\"actions\">(<form [^>]*>.*?</form>)?)?",
                    ).find(html)
                    assertEquals(heading, title?.groupValues?.get(1), page)
                    val first = title!!.groupValues[3]
                    if (page in refreshes) {
                        assertEquals("<form action=\"/refresh?back=${page.replace("/", "%2F")}\" method=\"post\" id=\"refresh\"><button type=\"submit\" class=\"$TEXT_BUTTON\">Refresh</button></form>", first, page)
                    } else {
                        assertEquals("", title.groupValues[2], page)
                        assertFalse("/refresh" in html, page)
                    }
                    assertEquals(1, Regex("<h1>").findAll(html).count(), page)
                }
            }
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)
        // A cache never refreshed says so, in the same place.
        assertEquals("<p> · never refreshed</p>", flat(createHTML().p { refreshed(null) }))
        assertEquals("<p> · last refresh <span class=\"mono\">2026-03-18 09:30</span></p>", flat(createHTML().p { refreshed("2026-03-18 09:30") }))
    }

    /** application-theme R12, R19: the filters of a list are one form, the state a segmented row with its counts in the monospace, the search and "Filter" one piece of the line; a table of work items writes numbers, versions and days in the monospace and each label as a chip. */
    @Test
    fun showsFiltersOnOneLine() = runTest {
        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-filters").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            HttpClient().use { client ->
                val html = flat(client.get("http://127.0.0.1:${running.port}/work-items?state=open").bodyAsText())
                val form = html.substringAfter("<form action=\"/work-items\" method=\"get\" class=\"filters\">").substringBefore("</form>")
                // One row for the state, the pressed segment the one of the address, each with its count.
                val segments = Regex("<button name=\"state\" type=\"submit\" value=\"[a-z]*\" aria-pressed=\"(true|false)\">([A-Za-z]+) <span class=\"$MONO\">\\d+</span></button>")
                    .findAll(form.substringAfter("<div class=\"segmented\" role=\"group\" aria-label=\"State\">").substringBefore("</div>")).map { it.groupValues[2] to it.groupValues[1] }.toList()
                assertEquals(listOf("Open" to "true", "Closed" to "false", "All" to "false"), segments)
                // Then the lists and "Filter", in the same form.
                assertEquals(listOf("milestone", "label", "type"), Regex("<select name=\"([a-z]+)\">").findAll(form).map { it.groupValues[1] }.toList())
                // The search and "Filter" wrap as one (R19).
                assertTrue(Regex("<span class=\"filters-send\"><input type=\"search\" name=\"search\"[^>]*><button name=\"state\" type=\"submit\" value=\"open\">Filter</button></span>$").containsMatchIn(form), form)
                // The inventory, after the tables that the folded panels hold.
                val table = html.substringAfter("<form action=\"/work-items/bulk\"").substringBefore("</table>")
                for (part in listOf(
                    "<span class=\"$MONO\"><a href=", "<td class=\"col-key fold-3\"><span class=\"$MONO\">0.2</span></td>", "<td class=\"col-date fold-5\"><span class=\"$MONO\">2026-",
                    "<td class=\"col-state fold-2\"><span class=\"chips\"><span class=\"chip\" title=\"state::", "<td class=\"col-key fold-3\"><span class=\"$MONO\" title=\"priority::",
                )) assertTrue(part in table, part)
            }
        } finally {
            running.stop()
        }
    }

    /** application-theme R12: a text that starts with a day has that day alone in the monospace, and each of its other days stays on one line; the rest is written as it is. */
    @Test
    fun writesTheDayOfATextInTheMonospace() {
        fun written(text: String) = flat(createHTML().p { dated(text) })
        assertEquals("<p><span class=\"$MONO\">2026-04-15</span> (in 28 days)</p>", written("2026-04-15 (in 28 days)"))
        assertEquals("<p><span class=\"$MONO\">2026-04-16</span> (on time), from <span class=\"day\">2026-04-01</span></p>", written("2026-04-16 (on time), from 2026-04-01"))
        assertEquals("<p>corrected: <span class=\"day\">2026-04-20</span> (+4 d)</p>", written("corrected: 2026-04-20 (+4 d)"))
        assertEquals("<p>undetermined</p>", written("undetermined"))
        assertEquals("<p></p>", written(""))
    }

    /** application-theme R11: the figures and the folded panel are written as the theme's components: the number over its name with its note, the title of a panel with the line that says what it holds. */
    @Test
    fun showsFiguresAndFoldedPanels() {
        val figures = flat(
            createHTML().dl("figures") {
                figure("open work items", "8", "1 optional")
                figure("waiting", "1")
            },
        )
        assertEquals(
            "<dl class=\"figures\"><div><dt>open work items</dt><dd><span class=\"figure\">8</span><span class=\"muted\">1 optional</span></dd></div>" +
                "<div><dt>waiting</dt><dd><span class=\"figure\">1</span></dd></div></dl>",
            figures,
        )
        // A note that calls for attention is a chip.
        assertEquals(
            "<dl class=\"figures\"><div><dt>work items a week</dt><dd><span class=\"figure\">0.11</span><span class=\"chip chip-watch\">none in the last 12 weeks</span></dd></div></dl>",
            flat(createHTML().dl("figures") { figure("work items a week", "0.11", "none in the last 12 weeks", "watch") }),
        )
        // A day is marked as one, for the stylesheet to keep it whole; a text that only starts with a day is not.
        val days = flat(createHTML().dl("figures") { figure("projected end", "2026-04-15"); figure("projected end", "2026-04-15 or later") })
        assertEquals(listOf("figure figure-day", "figure"), Regex("<span class=\"(figure[^\"]*)\">").findAll(days).map { it.groupValues[1] }.toList())
        val panel = flat(createHTML().div { fold("capacity", "Capacity", "no dated release") { p { +"What it holds." } } })
        assertEquals("<div><details class=\"fold\" id=\"capacity\"><summary>Capacity <span class=\"muted\">no dated release</span></summary><p>What it holds.</p></details></div>", panel)
        // A panel is closed when the page opens.
        assertFalse("open" in panel.substringBefore("<summary>"))
    }

    /** application-theme R9: a page has one main button at most, the action it is for, and a page that only reads has none; the buttons that delete, refresh or resynchronise are never the main one. */
    @Test
    fun showsOneMainButtonAtMost() = runTest {
        val err = mutableListOf<String>()
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-buttons").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, err::add, Machine(appPath = null) { }, invented = ::smallProject) { null })
        fun main(html: String) = Regex("<button[^>]* class=\"$MAIN_BUTTON\"[^>]*>(.*?)</button>").findAll(html).map { it.groupValues[1] }.toList()
        try {
            HttpClient { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val expected = mapOf(
                    "/to-do" to "Copy for the team", "/release-notes" to "Create the draft", "/links" to "Record the link", "/learning" to "Turn learning on", "/sync" to "Synchronise everything",
                    "/roles" to "Save the role", "/login" to "Create the administrator", "/work-items/5/edit" to "Save",
                )
                for (page in PAGES.map { it.first } + listOf("/login", "/sync/preview", "/themes/connector", "/work-items/5/edit", "/links/import")) {
                    assertEquals(listOfNotNull(expected[page]), main(client.get("$address$page").bodyAsText()), page)
                }
                // A draft of release notes: "Save" is the main button, not "Resync" nor the deletion.
                val created = client.submitForm("$address/release-notes", parameters { append("parents", "1") })
                val draft = client.get("$address${created.headers[HttpHeaders.Location]}").bodyAsText()
                assertEquals(listOf("Save"), main(draft), created.headers[HttpHeaders.Location])
                assertTrue("<button type=\"submit\">Resync</button>" in draft && "/delete\" method=\"post\">" in draft, draft)
                // Once the administrator exists, the sign-in page has "Sign in".
                assertEquals(HttpStatusCode.SeeOther, client.submitForm("$address/login/setup", parameters { append("password", "long enough"); append("confirmation", "long enough") }).status)
                assertEquals(listOf("Sign in"), main(client.get("$address/login").bodyAsText()))
            }
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)
        // The settings of a profile kept in a file, which a demo has not: "Save the settings".
        val folder = createTempDirectory("theme-settings")
        val text = File("../profiles/example.json").readText()
        testApplication {
            application { settingsPage(productOf(parseProfile(text)), folder.resolve("profile.json").also { Files.writeString(it, text) }, folder, emptyMap(), MemoryKeyring(), Notice()) }
            assertEquals(listOf("Save the settings"), main(client.get("/settings").bodyAsText()))
        }
    }

    /** application-theme R4: the header of a page has the name, the headings of the navigation as a labelled list, each leading to its first page, the heading of the page shown marked, the pages of that heading as a second list with the page shown as current, an entry the role may not read greyed with the right it needs, a heading greyed only when all its pages are, and the session: the open note, who is signed in with "Sign out", "Quit" in a window. */
    @Test
    fun showsTheHeader() {
        val open = flat(header("/links", Viewer(null, Permission.entries.toSet(), open = true)))
        assertTrue(open.startsWith("<div><a href=\"#content\" class=\"skip\">Skip to the content</a><header class=\"app-bar\"><div class=\"app-band\"><div class=\"app-row\"><span class=\"app-name\"><img alt=\"\" src=\"/assets/logo.svg\">HERMES</span><nav class=\"tabs\" aria-label=\"Pages\"><ul><li><a href=\"/\">Today</a></li>"), open)
        assertEquals(listOf("Today", "Steer", "Deliver", "Connect", "Report", "Set up"), entries(open, "tabs"))
        assertEquals(listOf("/", "/to-do", "/milestones", "/links", "/report", "/settings"), Regex("href=\"([^\"]+)\"").findAll(row(open, "tabs")).map { it.groupValues[1] }.toList())
        assertTrue("<nav class=\"subtabs\" aria-label=\"Connect\">" in open, open)
        assertEquals(listOf("Links", "Synchronise", "Sync log"), entries(open, "subtabs"))
        // The heading of the page shown, then the page itself.
        assertEquals(listOf("<a href=\"/links\" aria-current=\"true\">Connect</a>", "<a href=\"/links\" aria-current=\"page\">Links</a>"), marks(open))
        assertTrue("</nav><p class=\"app-state\"><a href=\"/login\" class=\"chip chip-short\"" in open && "role=\"note\"" !in open, open)
        assertFalse("/logout" in open || "/quit" in open || "aria-disabled" in open || "data-shared" in open)
        // Every page of the navigation stands under one heading, and the home page under none.
        assertEquals(PAGES.map { it.first }.toSet(), HEADINGS.flatMap { it.pages }.map { it.first }.toSet())
        assertEquals(15, PAGES.size)

        val reader = flat(header("/links", Viewer("Reader", setOf(Permission.LINKS_READ, Permission.RELEASE_NOTES_READ, Permission.OWN_SETTINGS), open = false, window = true)))
        // A heading with no page to read is greyed, with the right of its first page; one page to read is enough for a link, to that page.
        assertTrue("<li><a href=\"/insights\">Steer</a></li><li><a href=\"/release-notes\">Deliver</a></li>" in reader, reader)
        assertTrue("<li><span aria-disabled=\"true\" title=\"Needs the right: Delivery pages: read\">Report</span></li><li><a href=\"/settings\">Set up</a></li>" in reader, reader)
        assertEquals(
            "<li><a href=\"/links\" aria-current=\"page\">Links</a></li><li><span aria-disabled=\"true\" title=\"Needs the right: Delivery pages: read\">Synchronise</span></li>" +
                "<li><span aria-disabled=\"true\" title=\"Needs the right: Sync log: read\">Sync log</span></li>",
            row(reader, "subtabs").substringAfter("<ul>").substringBefore("</ul>"),
        )
        assertTrue("Signed in as Reader" in visible(reader) && "<form action=\"/logout\" method=\"post\">" in reader)
        assertTrue("<form action=\"/quit\" method=\"post\">" in reader && "role=\"note\"" !in reader)
        // The session closes the first row, and everything of the header is inside it: the pages start after it.
        assertTrue(Regex("</nav><form action=\"/logout\" method=\"post\">.*?</form><form action=\"/quit\" method=\"post\">.*?</form></div></div><nav class=\"subtabs\"").containsMatchIn(reader), reader)
        assertTrue(reader.endsWith("</header></div>"), reader)
    }

    /**
     * application-theme R24: the first row of the header, and nothing else of it, stands in the band, on a page and in a shared
     * view; a page without a header, the sign-in, has no band.
     */
    @Test
    fun drawsTheHeaderAsABand() = testApplication {
        val page = flat(header("/links", Viewer("Reader", setOf(Permission.LINKS_READ, Permission.OWN_SETTINGS), open = false, window = true, dryRun = "Dry run" to "Dry run: nothing is written to the tracker.")))
        val band = Regex("<header class=\"app-bar\"><div class=\"app-band\">(<div class=\"app-row\">.*?</div>)</div>(.*)</header>").find(page)
        assertTrue(band != null, page)
        // In the band: the name, the headings, the session and its buttons.
        val (row, rest) = band!!.destructured
        for (part in listOf("<span class=\"app-name\"><img alt=\"\" src=\"/assets/logo.svg\">HERMES</span>", "<nav class=\"tabs\"", "<form action=\"/logout\" method=\"post\">", "<form action=\"/quit\" method=\"post\">")) {
            assertTrue(part in row && part !in rest, part)
        }
        // The states of the installation are chips of the band (R4); under it, on the colours of the page, the second row and nothing else.
        assertTrue("<p class=\"app-state\"><span class=\"chip chip-watch\" role=\"note\"" in row, row)
        assertTrue(rest.startsWith("<nav class=\"subtabs\"") && rest.endsWith("</nav>") && "chip" !in rest && "<p" !in rest, rest)
        assertFalse("subtabs" in row, row)
        assertEquals(1, Regex("class=\"app-band\"").findAll(page).count())

        // A heading with one page: the band closes the header when it has no note.
        val home = flat(header("/", Viewer("Admin", Permission.entries.toSet(), open = false)))
        assertTrue(home.endsWith("</form></div></div></header></div>"), home)
        // A shared view has the band too.
        val shared = flat(header("/links", Viewer(null, SHARED_RIGHTS, open = false, shared = true)))
        assertTrue("<header class=\"app-bar\" data-shared=\"true\"><div class=\"app-band\"><div class=\"app-row\">" in shared, shared)

        // The sign-in page has no header, so no band.
        application { rolesPages(roles, Notice()) }
        val signIn = createClient { followRedirects = false }.get("/login").bodyAsText()
        assertTrue("<form action=\"/login" in signIn, signIn)
        assertFalse("app-band" in signIn || "app-bar" in signIn, signIn)
    }

    /**
     * application-theme R4: the states of the installation are chips of the first row, between the navigation and the session, each alone and together, in one order; each says
     * its whole sentence and leads to the page where the state changes, the chip of the dry run only for who may read "Synchronise", and that of HERMES reading nowhere; the header writes no sentence under its navigation.
     */
    @Test
    fun showsTheStatesOfTheInstallationAsChips() {
        val dry = "Dry run: nothing is written to the tracker."
        val open = "Anyone who reaches this application can do everything in it. Set an administrator password."
        val dryChip = "<a href=\"/sync\" class=\"chip chip-watch\" title=\"$dry\" aria-label=\"$dry\">Dry run</a>"
        val openChip = "<a href=\"/login\" class=\"chip chip-short\" title=\"$open\" aria-label=\"No password: $open\">No password</a>"
        fun states(viewer: Viewer) = flat(header("/links", viewer)).let { html ->
            // Nothing of the header says a state outside the first row.
            assertFalse("role=\"note\"" in html.substringAfter("</div></div>") || "<p" in html.substringAfter("</div></div>"), html)
            Regex("</nav>(<p class=\"app-state\">.*?</p>)?(?:<form|</div>)").find(html)!!.groupValues[1]
        }
        val all = Permission.entries.toSet()
        assertEquals("<p class=\"app-state\">$dryChip</p>", states(Viewer("Admin", all, open = false, dryRun = "Dry run" to dry)))
        assertEquals("<p class=\"app-state\">$openChip</p>", states(Viewer(null, all, open = true)))
        assertEquals("<p class=\"app-state\">$dryChip$openChip</p>", states(Viewer(null, all, open = true, dryRun = "Dry run" to dry)))
        assertEquals("", states(Viewer("Admin", all, open = false)))
        // Who may not read "Synchronise" has the chip alone, with its sentence.
        assertEquals(
            "<p class=\"app-state\"><span class=\"chip chip-watch\" role=\"note\" title=\"$dry\" aria-label=\"$dry\" tabindex=\"0\">Dry run</span></p>",
            states(Viewer("Reader", setOf(Permission.LINKS_READ), open = false, dryRun = "Dry run" to dry)),
        )
        // HERMES reading by itself comes last: the chips that stay do not move when it goes.
        val reading = "HERMES is reading the project by itself: the pages show what it read once it has finished."
        val readingChip = "<span class=\"chip chip-short\" role=\"note\" title=\"$reading\" aria-label=\"Reading the project: $reading\" tabindex=\"0\">Reading the project</span>"
        assertEquals("<p class=\"app-state\">$readingChip</p>", states(Viewer("Admin", all, open = false, reading = { true })))
        assertEquals("<p class=\"app-state\">$dryChip$openChip$readingChip</p>", states(Viewer(null, all, open = true, dryRun = "Dry run" to dry, reading = { true })))
        // The session follows the chips in the row.
        assertTrue("$dryChip</p><form action=\"/logout\" method=\"post\">" in flat(header("/links", Viewer("Admin", all, open = false, dryRun = "Dry run" to dry))))
    }

    /**
     * application-theme R26: every page of the navigation starts with the link "Skip to the content", then has its header and its content in one `main` that the link names; a page
     * without a header, the sign-in, has its `main` and no such link.
     */
    @Test
    fun wrapsEveryPageInItsLandmarks() = runTest {
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("theme-data").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, {}, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                for ((path, _) in PAGES) {
                    val body = flat(client.get("$address$path").bodyAsText()).substringAfter("</head>")
                    assertTrue(Regex("^<body[^>]*><a href=\"#content\" class=\"skip\">Skip to the content</a><header class=\"app-bar\">").containsMatchIn(body), "$path: $body")
                    assertEquals(1, Regex("<main[ >]").findAll(body).count(), path)
                    assertEquals(1, Regex("<header[ >]").findAll(body).count(), path)
                    // Nothing of the page stands outside the header and the content.
                    assertTrue("</header><main id=\"content\"" in body && Regex("</main><footer class=\"note\">.*</footer></body></html>$").containsMatchIn(body), "$path: $body")
                }
                // The sign-in page: the form of the first administrator, while the application is open.
                val signIn = flat(client.get("$address/login").bodyAsText()).substringAfter("</head>")
                assertTrue(signIn.startsWith("<body><main><h1>") && "</main><footer class=\"note\">" in signIn, signIn)
                assertFalse("class=\"skip\"" in signIn || "<header" in signIn, signIn)
            }
        } finally {
            running.stop()
        }
    }

    /**
     * application-theme R27: the notice of an action that did what was asked is a status; the notice of one that failed, wholly or in part, is an alert that starts with the chip
     * "failed"; a notice is shown once, and a page without one writes nothing.
     */
    @Test
    fun saysWhenANoticeFailed() {
        fun shown(said: Said?) = flat(createHTML().div { lastNotice(said) })
        val notice = Notice()
        notice.set("Refreshed: 12 work items read.")
        assertEquals("<div><p role=\"status\">Refreshed: 12 work items read.</p></div>", shown(notice.take()))
        notice.set("The refresh failed: the tracker answered HTTP 502.", failed = true)
        assertEquals(
            "<div><p role=\"alert\"><span class=\"chip chip-error\">failed</span> The refresh failed: the tracker answered HTTP 502.</p></div>",
            shown(notice.take()),
        )
        // A change of three work items of which one failed is an alert, and its sentence still counts what was done.
        notice.set("Changed: 2. Already as asked: 0. Failed: #4 (HTTP 404).", failed = true)
        assertTrue(shown(notice.take()).startsWith("$FAILED_NOTICE".let { "<div>$it" } + "Changed: 2."))
        // Shown once.
        assertNull(notice.take())
        assertEquals("<div></div>", shown(null))
    }

    /** application-theme R4: the home page and a heading with one page have no second row and are current as the page; a page under a page of the navigation marks that page in both rows and keeps it a link; a page outside the navigation marks nothing. */
    @Test
    fun marksWhereTheReaderIs() {
        val everything = Viewer("Admin", Permission.entries.toSet(), open = false)
        for ((address, mark) in listOf("/" to "<a href=\"/\" aria-current=\"page\">Today</a>", "/report" to "<a href=\"/report\" aria-current=\"page\">Report</a>")) {
            val html = flat(header(address, everything))
            assertEquals(listOf(mark), marks(html), address)
            assertFalse("subtabs" in html, address)
        }
        val preview = flat(header("/sync/preview", everything))
        assertEquals(listOf("<a href=\"/links\" aria-current=\"true\">Connect</a>", "<a href=\"/sync\" aria-current=\"true\">Synchronise</a>"), marks(preview))
        val edit = flat(header("/work-items/5/edit", everything))
        assertEquals(listOf("<a href=\"/to-do\" aria-current=\"true\">Steer</a>", "<a href=\"/work-items\" aria-current=\"true\">Work items</a>"), marks(edit))
        assertEquals(listOf("To do", "What HERMES sees", "Work items", "Categorise", "Themes"), entries(edit, "subtabs"))
        val draft = flat(header("/release-notes/3", everything))
        assertEquals(listOf("<a href=\"/milestones\" aria-current=\"true\">Deliver</a>", "<a href=\"/release-notes\" aria-current=\"true\">Release notes</a>"), marks(draft))
        // An address that only starts like a page is not under it.
        for (outside in listOf("", "/login", "/themesque", "/work-items.csv")) {
            val html = flat(header(outside, everything))
            assertEquals(emptyList(), marks(html), outside)
            assertFalse("subtabs" in html, outside)
            assertEquals(6, entries(html, "tabs").size, outside)
        }
    }

    /** application-theme R13: a menu is written as a name that opens a panel, with the name that the menus of a page share, the label that says its row, and its place at the end of the line. */
    @Test
    fun writesAMenu() {
        val filter = flat(createHTML().div { menu({ +"Batches" }) { +"its boxes" } })
        assertEquals("<div><details class=\"menu\" name=\"menu\"><summary>Batches</summary><div>its boxes</div></details></div>", filter)
        val row = flat(createHTML().div { menu({ +"Edit" }, label = "Edit the link of request #7", atEnd = true) { +"its forms" } })
        assertEquals("<div><details class=\"menu menu-end\" name=\"menu\"><summary aria-label=\"Edit the link of request #7\">Edit</summary><div>its forms</div></details></div>", row)
    }

    /** application-theme R7: a shared view marks its header, the stylesheet hides under that mark the forms that write and the links to an edit page, keeping a table that a form wraps, with the panels and the menus that hold nothing else, and the banner follows the header. */
    @Test
    fun hidesTheFormsOfASharedView() {
        val shared = header("/links", Viewer(null, SHARED_RIGHTS, open = false, shared = true))
        assertTrue("<header class=\"app-bar\" data-shared=\"true\">" in shared, shared)
        assertTrue(shared.trimEnd().endsWith("</header>\n  <p role=\"note\">Read-only view, shared by a link.</p>\n</div>"), shared)
        // The five pages under their headings: a heading left with one page is that page, without a second row.
        assertEquals(listOf("Today", "Steer", "Deliver", "Connect", "Report"), entries(flat(shared), "tabs"))
        assertEquals(listOf("<a href=\"/links\" aria-current=\"page\">Connect</a>"), marks(shared))
        assertFalse("subtabs" in shared)
        val items = flat(header("/work-items", Viewer(null, SHARED_RIGHTS, open = false, shared = true)))
        assertEquals(listOf("Work items", "Themes"), entries(items, "subtabs"))
        assertTrue("<li><a href=\"/work-items\" aria-current=\"true\">Steer</a></li><li><a href=\"/milestones\">Deliver</a></li>" in items, items)
        val sheet = ThemeTest::class.java.getResource("/assets/app.css")!!.readText()
        for (rule in listOf("form[method=\"post\"]:not(:has(table))", "form[method=\"post\"] :is(fieldset, input)", "a[href*=\"/edit\"]")) {
            assertTrue(".app-bar[data-shared] ~ $rule" in sheet && ".app-bar[data-shared] ~ * $rule" in sheet, rule)
        }
        assertTrue(Regex("\\.app-bar\\[data-shared] ~ \\* a\\[href\\*=\"/edit\"] \\{ display: none; }").containsMatchIn(sheet))
        // A panel or a menu with such forms and nothing to read is hidden too; one with a link or a table stays.
        val emptied = ":is(.fold, .menu):has(form[method=\"post\"]):not(:has(a, table))"
        assertTrue(".app-bar[data-shared] ~ $emptied,\n.app-bar[data-shared] ~ * $emptied { display: none; }" in sheet, sheet)
    }
}
