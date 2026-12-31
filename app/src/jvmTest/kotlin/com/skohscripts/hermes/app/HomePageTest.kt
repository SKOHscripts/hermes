package com.skohscripts.hermes.app

import kotlinx.html.stream.createHTML
import kotlinx.html.div
import kotlinx.html.p
import kotlinx.html.html
import com.skohscripts.hermes.core.HermesBuild
import java.io.File
import com.skohscripts.hermes.core.profile.parseProfile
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

    /** skeleton R28: every page, with its header or without, ends with the version and the way to all of them, in a shared view too. */
    @Test
    fun saysTheVersionAtTheFootOfEveryPage() = testApplication {
        application {
            install(RoleGate) {
                roles = this@HomePageTest.roles
                share = this@HomePageTest.share
            }
            homePage()
        }
        fun foot(words: String) = Regex("</main>\\s*<footer class=\"note\">\\s*HERMES <span class=\"mono\">\\Q${HermesBuild.VERSION}\\E</span> · <a href=\"https://github.com/SKOHscripts/hermes/releases\">$words</a>\\s*</footer>")
        val bare = { createHTML().html { bare { p { +"x" } } } }
        share.create()
        for (html in listOf(client.get("/").bodyAsText(), client.get("/") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText(), bare())) {
            assertTrue(foot("All releases").containsMatchIn(html), html)
        }
        useLanguage("fr")
        try {
            assertTrue(foot("Toutes les versions").containsMatchIn(bare()), bare())
        } finally {
            useLanguage("en")
        }
    }

    /** desktop R15, R16: the home page says which other HERMES was asked for, to the machine, never to a shared view. */
    @Test
    fun saysWhichOtherHermesWasAsked() = testApplication {
        application {
            install(RoleGate) {
                roles = this@HomePageTest.roles
                share = this@HomePageTest.share
            }
            homePage({ installation() }, other = { "Another one was asked." })
        }
        val said = "<p role=\"status\">Another one was asked.</p>"
        assertTrue(said in client.get("/").bodyAsText())
        // Where nobody signs in, everybody is the machine's own: a shared view is one once there are roles.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
        share.create()
        val shared = client.get("/") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText()
        assertFalse("Another one" in shared, shared)
    }

    /** skeleton R8: while the delivery tracker has no token, the home page says so and leads to the settings, for a role that may give one only. */
    @Test
    fun saysThatTheTokenIsMissing() = testApplication {
        application {
            install(RoleGate) { roles = this@HomePageTest.roles }
            homePage({ installation(noToken = true, neverRead = true) })
        }
        val said = Regex("<p>The delivery tracker has no token, so HERMES reads nothing\\. .* give its token\\. <a href=\"/settings\">Settings</a></p>")
        assertTrue(said.containsMatchIn(client.get("/").bodyAsText()))
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        for ((role, shown) in listOf("Admin" to true, "reader" to false)) {
            assertEquals(shown, said.containsMatchIn(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText()), role)
        }
    }

    /** product R51: with several trackers, the home page names those without a token while HERMES reads the others, but for one that was stored and waits for a restart; it asks for the first refresh while none was read. */
    @Test
    fun namesTheTrackersWithoutToken() {
        val example = parseProfile(File("../profiles/example.json").readText())
        fun one(name: String, noToken: Boolean, tokenWaits: Boolean = false, neverRead: Boolean = true) =
            TrackerHere(example.copy(deliveryTracker = example.deliveryTracker.copy(name = name)), giving(emptySet()), noToken, tokenWaits, neverRead)
        val several = "No token, so not read: app, lib. On the page \"Settings\", give each its own. Settings"
        val waits = "The token of the delivery tracker is stored, and HERMES uses it once it restarts. Settings"
        val never = "Nothing was read yet: \"Refresh\", on the page \"Work items\", reads the project and changes nothing in it. Work items"
        val cases = listOf(
            listOf(one("app", true), one("lib", true), one("site", false)) to several,
            listOf(one("app", true), one("lib", true)) to several,
            listOf(one("app", true, tokenWaits = true), one("lib", true, tokenWaits = true)) to waits,
            listOf(one("app", true, tokenWaits = true), one("lib", false)) to never,
            listOf(one("app", false), one("lib", false, neverRead = false)) to null,
        )
        for ((trackers, said) in cases) testApplication {
            application { homePage({ Here(trackers) }) }
            val html = client.get("/").bodyAsText()
            assertEquals(said, listOf(several, waits, never).singleOrNull { it in visible(html) }, html)
        }
    }

    /**
     * feature-guide R8: with a token, while the project was never read, the home page says what fills the pages, to whoever may ask for
     * it, with a link to the page that does it; not to a shared view, nor while HERMES reads the project by itself; and no more once it was read.
     */
    @Test
    fun saysWhatFillsThePages() {
        val said = Regex("<p>Nothing was read yet: &quot;Refresh&quot;, on the page &quot;Work items&quot;, reads the project and changes nothing in it\\. <a href=\"/work-items#refresh\">Work items</a></p>")
        for ((neverRead, readsNow) in listOf(true to false, true to true, false to false)) testApplication {
            application {
                install(RoleGate) {
                    roles = this@HomePageTest.roles
                    share = this@HomePageTest.share
                    reading = { readsNow }
                }
                homePage({ installation(neverRead = neverRead) })
            }
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
            share.create()
            for ((cookie, shown) in listOf("$SESSION_COOKIE=${roles.cookie("Admin")}" to (neverRead && !readsNow), "$SESSION_COOKIE=${roles.cookie("reader")}" to false, "$SHARED_COOKIE=${share.cookie()}" to false)) {
                val html = client.get("/") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
                assertEquals(shown, said.containsMatchIn(html), "$neverRead $readsNow $cookie\n$html")
            }
        }
    }

    /**
     * feature-guide R15: in each state of the home page, what stands above its tiles: one card of the guide at most, under the proposal of
     * the applications menu; none while the token is missing or while a failure is told.
     */
    @Test
    fun showsOneCardAtMost() {
        val entry = object : MenuEntry {
            override fun state() = EntryState.NONE
            override fun create() = Unit
            override fun remove() = Unit
        }
        val (menu, offer, waits, tip) = listOf("Add HERMES to the applications menu, with its icon?", "7 short steps, each on its page, say what HERMES does and where.", "The tour waits at step 2 of 7.", "New in HERMES ")
        val profile = parseProfile(File("../profiles/example.json").readText())
        class State(val name: String, val shown: List<String>, val step: String? = null, val menu: Boolean = false, val noToken: Boolean = false, val failed: Boolean? = null, val unread: Boolean = false)
        for (state in listOf(
            State("nobody has answered", listOf(offer)),
            State("the menu is proposed too", listOf(menu, offer), menu = true),
            State("an action did what was asked", listOf(offer), failed = false),
            State("an action failed", emptyList(), failed = true),
            State("an action failed, and the menu is proposed", listOf(menu), menu = true, failed = true),
            State("HERMES could not read by itself", emptyList(), unread = true),
            State("HERMES could not read by itself, and the menu is proposed", listOf(menu), menu = true, unread = true),
            State("the token is missing", emptyList(), noToken = true),
            State("the token is missing, and the menu is proposed", listOf(menu), menu = true, noToken = true),
            State("the tour waits", listOf(waits), step = "to-do"),
            State("the tour waits, and the menu is proposed", listOf(menu, waits), step = "to-do", menu = true),
            State("the tour waits, and the token is missing", emptyList(), step = "to-do", noToken = true),
            State("the tour waits, and an action failed", emptyList(), step = "to-do", failed = true),
            State("the tour is over", listOf(tip), step = "over"),
            State("the tour is over, and the menu is proposed", listOf(menu), step = "over", menu = true),
            State("the tour is over, and an action failed", emptyList(), step = "over", failed = true),
            State("the tour is over, and HERMES could not read by itself", emptyList(), step = "over", unread = true),
            State("the tour is over, and the token is missing", emptyList(), step = "over", noToken = true),
        )) testApplication {
            // A version before the one that brought features: a tip would have something to say.
            store.saveSetting("", "", "guide:", state.step?.let { """{"step":"$it","seen":"1.0.0"}""" }.orEmpty())
            val here = installation(noToken = state.noToken)
            application {
                val notice = Notice().apply { state.failed?.let { set("Said by the last action.", it) } }
                // Once, as HERMES says it (storage R29).
                val failure = Notice().apply { if (state.unread) set(Said("The reading failed.", failed = true, listOf(Advice("Give the token.", "/settings#secrets", Permission.OWN_SETTINGS)))) }
                install(RoleGate) {
                    roles = this@HomePageTest.roles
                    unread = failure::take
                }
                val tips = Tips(store, profile, emptyList(), LinkStore(store, profile.deliveryTracker), { here })
                homePage({ here }, notice, MenuOffer(entry, store).takeIf { state.menu }, Tour(store, { here }), tips)
            }
            val html = client.get("/").bodyAsText()
            val cards = Regex("<section class=\"card[^>]*>(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringBefore("tile-group")).map { visible(it.groupValues[1]) }.toList()
            assertEquals(state.shown, cards.map { card -> listOf(menu, offer, waits, tip).single { it in card } }, "${state.name}\n$cards")
            assertEquals(state.unread, "The reading failed.<br>Give the token. <a href=\"/settings#secrets\">Settings</a></p>" in html, state.name)
        }
    }

    /** What each tile of the home page lists, by the name of its page; its reason alone when it lists nothing. */
    private fun listed(html: String): Map<String, List<String>> = tiles(html).associate { tile ->
        val said = Regex("<(?:p|li)>(.*?)</(?:p|li)>", RegexOption.DOT_MATCHES_ALL).findAll(tile).map { visible(it.groupValues[1]) }.toList()
        visible(Regex("<h3>(.*?)</h3>").find(tile)!!.groupValues[1]) to said.drop(1)
    }

    /**
     * feature-guide R5: a tile lists the first four features of its page that are available to who reads it, then how many more the table
     * has; when none is, the reason of the first. A shared view, which has no table, lists all those that it opens.
     */
    @Test
    fun listsWhatTheReaderCanDoHere() {
        val bare = parseProfile("""{"name": "bare", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/example-project"}}""")
        val installations = listOf(installation(), installation(bare, giving(emptySet()), requests = null, menu = false), installation(demo = true, menu = false))
        val (whole, small, demo) = installations.map { here ->
            var shown = emptyList<Map<String, List<String>>>()
            testApplication {
                application {
                    install(RoleGate) {
                        roles = this@HomePageTest.roles
                        share = this@HomePageTest.share
                    }
                    homePage({ here })
                }
                val rights = mapOf("Admin" to Permission.entries, "reader" to listOf(Permission.DELIVERY_READ))
                roles.save(rights.mapValues { (name, permissions) -> roles.role(permissions, "$name-password") })
                share.create()
                val viewers = rights.map { (name, permissions) -> "$SESSION_COOKIE=${roles.cookie(name)}" to Viewer(name, permissions.toSet(), open = false) } +
                    ("$SHARED_COOKIE=${share.cookie()}" to Viewer(null, setOf(Permission.DELIVERY_READ, Permission.LINKS_READ), open = false, shared = true))
                shown = viewers.map { (cookie, viewer) ->
                    val html = client.get("/") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
                    assertEquals(!viewer.shared, "<a href=\"/features\">All the features</a>" in html, html)
                    val tiles = listed(html)
                    // No tile promises what is not available, and none is left without a list or a reason.
                    assertEquals(emptyList(), FEATURES.filter { here.refuses(it, viewer) != null && it.name in tiles.values.flatten() }.map { it.id })
                    assertEquals(emptyMap(), tiles.filterValues { it.isEmpty() })
                    tiles
                }
            }
            shown
        }
        assertEquals(listOf("Filter and search the work items", "Read the project again", "Edit a work item", "Edit several work items at once", "and 8 more"), whole[0]["Work items"])
        assertEquals(listOf("Read the report of the week", "See what moved since last time"), whole[0]["Report"])
        assertEquals(listOf("Filter and search the work items", "Read the project again", "See where the work waits", "See that a work item is stuck", "and 5 more"), whole[1]["Work items"])
        assertEquals(listOf("Needs the right: Links: read"), whole[1]["Links"])
        assertEquals(listOf("Filter and search the work items", "See where the work waits", "See that a work item is stuck", "See what each blocked item waits for", "Find the stale and incomplete items", "Export the list as CSV"), whole[2]["Work items"])

        assertEquals(listOf("The profile names no request tracker · Settings"), small[0]["Links"])
        assertEquals(listOf("The profile has no dependencies.themes · Settings"), small[0]["Themes"])
        assertEquals(listOf("Follow the work, queue by queue", "Read the plan from top to bottom", "Copy the list for the team", "Read the plan by release and theme", "and 3 more"), small[0]["To do"])
        assertEquals(listOf("The profile names no request tracker"), small[2]["Links"])
        assertEquals(listOf("Synchronise everything"), small[0]["Synchronise"])

        assertEquals(listOf("Not in a demo"), demo[0]["Settings"])
        assertEquals(listOf("See what is kept of the history", "Learn from your past releases", "Choose what the dates learn from", "See what your texts taught HERMES"), demo[0]["Learning"]?.take(4))
    }

    /** settings R9: the home page asks no more for a token that waits for a restart, but says that it waits; it says nothing once the token serves. */
    @Test
    fun saysThatTheTokenWaits() = testApplication {
        application { homePage({ installation(noToken = true, neverRead = true, tokenWaits = true) }) }
        client.get("/").bodyAsText().let { html -> assertTrue("<p>The token of the delivery tracker is stored, and HERMES uses it once it restarts. <a href=\"/settings\">Settings</a></p>" in html && "has no token" !in html, html) }
    }

    /** settings R17: whoever may give a token again reads for which address it was given, beside the trackers that have none; the others and a shared view read nothing of it. */
    @Test
    fun saysForWhichAddressATokenWasGiven() {
        val example = parseProfile(File("../profiles/example.json").readText())
        val here = Here(listOf("app" to "Token of app: given for A, while the profile says B.", "lib" to null, "site" to null).map { (name, elsewhere) ->
            TrackerHere(example.copy(deliveryTracker = example.deliveryTracker.copy(name = name)), giving(emptySet()), noToken = name != "site", elsewhere = elsewhere)
        })
        fun shown(vararg rights: Permission, shared: Boolean = false) = createHTML(prettyPrint = false).div { whatFillsThePages(here, Viewer("Somebody", rights.toSet(), open = false, shared = shared)) }
        assertEquals(
            "<div><p>Token of app: given for A, while the profile says B. No token, so not read: lib. On the page &quot;Settings&quot;, give each its own. <a href=\"/settings#secrets\">Settings</a></p></div>",
            shown(Permission.OWN_SETTINGS),
        )
        assertEquals(listOf("<div></div>", "<div></div>"), listOf(shown(), shown(Permission.OWN_SETTINGS, shared = true)))
    }

    /** skeleton R11: the panel "All the pages" of the home page has one tile per page of the navigation, in its order and under its heading, each with what the page is for and what can be done there, and a link to the documentation; the tile of a page that the role may not read names the right it needs, and a shared view has the tiles of its pages only. */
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
            "<title>HERMES</title>", "<h1>Today</h1>", "<li><a href=\"/\" aria-current=\"page\">Today</a></li>", "<li><a href=\"/to-do\">Steer</a></li>",
            "<a href=\"https://skohscripts.github.io/hermes/\">Documentation</a>",
        )) assertTrue(part in html, "$part\n$html")
        val all = tiles(html)
        // The tiles stand in the panel "All the pages", which a page without a card opens (TodayTest has the page with its cards).
        assertTrue(Regex("<details class=\"fold\" id=\"pages\" open=\"open\"><summary>All the pages ").containsMatchIn(html), html)
        // Every page of the navigation but the home page itself, in its order.
        assertEquals(PAGES.drop(1).map { (address, key) -> "<a href=\"$address\">${message(key)}</a>" }, all.map { Regex("<h3>(.*?)</h3>").find(it)!!.groupValues[1] })
        assertEquals(14, all.size)
        // The tiles stand under the headings of the navigation, the home page aside.
        assertEquals(listOf("Steer" to 5, "Deliver" to 2, "Connect" to 3, "Report" to 1, "Set up" to 3), groups(html))
        assertTrue(all.all { Regex("<p>[^<]+</p>\\s*<ul>\\s*(<li>.+?</li>\\s*)+</ul>").containsMatchIn(it) }, html)
        assertTrue("<p>The work items of the project, as the last refresh read them.</p>" in all[2] && "<li><a href=\"/features#work-items\">and 8 more</a></li>" in all[2], all[2])

        // A role sees every tile; the one of a page it may not read is no link and names the right.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        assertEquals(HttpStatusCode.SeeOther, client.get("/").status)
        val reader = tiles(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("reader")}") }.bodyAsText())
        assertEquals(14, reader.size)
        // The page of the insights opens for every role, and says how many it does not show (insights R14).
        assertEquals(listOf("<a href=\"/insights\">What HERMES sees</a>", "<a href=\"/links\">Links</a>"), reader.mapNotNull { Regex("<h3>(<a .*?)</h3>").find(it)?.groupValues?.get(1) })
        val closed = reader[2]
        assertTrue("<h3>Work items</h3>" in closed && "<p>Needs the right" in closed && "<ul>" !in closed, closed)

        // A shared view has the tiles of its five pages.
        share.create()
        val shared = client.get("/") { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }.bodyAsText()
        assertEquals(listOf("Work items", "Themes", "Releases", "Links", "Report"), tiles(shared).map { Regex("<h3><a [^>]*>(.*?)</a></h3>").find(it)!!.groupValues[1] })
        assertEquals(listOf("Steer" to 2, "Deliver" to 1, "Connect" to 1, "Report" to 1), groups(shared))
        assertFalse("Settings" in shared)
    }
}
