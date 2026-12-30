package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.install
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeaturesPageTest {
    private val store = LocalStore.open(createTempDirectory("features-test").resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)

    @AfterTest
    fun close() = store.close()

    private fun table(noToken: Boolean = false, neverRead: Boolean = false, test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(RoleGate) { roles = this@FeaturesPageTest.roles }
            featuresPage { installation(noToken = noToken, neverRead = neverRead) }
        }
        test()
    }

    private suspend fun ApplicationTestBuilder.page(query: String = "", role: String? = null): String = client.get("/features$query") {
        if (role != null) header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}")
    }.bodyAsText()

    /** The panel of a page: its attribute "open", its heading, and how many features it says it holds. */
    private val PANEL = "<details class=\"fold\" id=\"[^\"]*\"( open=\"open\")?>\\s*<summary>([^<]*) <span class=\"muted\">(\\d+) [^<]*</span></summary>"

    /** The headings of the table, each with its lines: the name of a feature, then what its line says. */
    private fun lines(html: String): Map<String, List<Pair<String, String>>> = Regex("$PANEL(.*?)</dl>", RegexOption.DOT_MATCHES_ALL).findAll(html).associate { section ->
        section.groupValues[2] to Regex("<dt>(.*?)</dt>\\s*<dd>(.*?)</dd>", RegexOption.DOT_MATCHES_ALL).findAll(section.groupValues[4]).map { visible(it.groupValues[1]) to visible(it.groupValues[2]) }.toList()
    }

    /** What the table of an installation with one tracker lists (product R2). */
    private val LISTED = FEATURES.filter { Need.SEVERAL_TRACKERS !in it.needs && Need.LISTED !in it.needs }

    private fun names(html: String) = lines(html).values.flatten().map { it.first }

    /** The name of the feature [id] as its line shows it, with the version that brought it when it has one. */
    private fun shown(id: String) = FEATURES.single { it.id == id }.let { listOfNotNull(it.name, it.since?.let { since -> message("features.version", since) }).joinToString(" ") }

    /**
     * feature-guide R1: the page lists every feature, once, under the name of its page, in the order of the navigation, then what the
     * profile turns on and the commands: its name, its sentence and, when it came after 1.0.0, its version. A role with one right gets
     * the same lines, and the navigation has no entry for the page.
     */
    @Test
    fun listsEveryFeatureUnderItsPage() = table {
        val everybody = page()
        assertTrue("<title>Features · HERMES</title>" in everybody && "<h1>Features</h1>" in everybody, everybody)
        assertEquals(PAGES.drop(1).flatMap { listOfNotNull(message(it.second), message("nav.load").takeIf { _ -> it.first == "/report" }) } + listOf("Settings of the profile", "From a terminal"), lines(everybody).keys.toList())
        assertEquals(LISTED.map { shown(it.id) }, names(everybody))
        assertEquals(LISTED.size, names(everybody).toSet().size)
        // Each page is a folded panel that says how many features it holds.
        assertEquals(LISTED.groupBy { it.heading }.values.map { "" to "${it.size}" }, Regex(PANEL).findAll(everybody).map { it.groupValues[1] to it.groupValues[3] }.toList())
        for ((feature, line) in LISTED.zip(lines(everybody).values.flatten())) assertTrue(line.second.startsWith(visible(feature.what)), "$line")
        assertTrue("Read the plan from top to bottom since 1.1.0" in names(everybody))
        assertEquals(LISTED.count { it.since != null }, Regex(">since [0-9.]+<").findAll(everybody).count())
        assertFalse(PAGES.any { it.first == "/features" })

        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        for (role in listOf("Admin", "reader")) assertEquals(names(everybody), names(page(role = role)), role)
    }

    /**
     * feature-guide R4: the search keeps the features whose name or sentence holds every word, in any order, whatever the case and the
     * accents, and however an apostrophe is typed.
     */
    @Test
    fun searchesWithoutCaseNorAccent() = table {
        assertEquals(listOf("Export a release note as PDF"), names(page("?q=${"pdf NOTE".encodeURLParameter()}")))
        // A word of the name and one of the sentence, which the form keeps.
        val both = page("?q=${" sideways  overlap ".encodeURLParameter()}")
        assertEquals(emptyList(), names(both))
        val roadmap = page("?q=${"timeline overlap".encodeURLParameter()}")
        assertEquals(listOf("See the releases on a timeline"), names(roadmap))
        assertTrue("name=\"q\" value=\"timeline overlap\"" in roadmap, roadmap)
        assertTrue("<a href=\"/features\">All the features</a>" in roadmap, roadmap)
        assertEquals(LISTED.size, names(page("?q=")).size)
        // What is found is not folded, whichever the filter.
        for (query in listOf("?q=release", "?since=1.1.0")) assertTrue(Regex(PANEL).findAll(page(query)).toList().let { panels -> panels.isNotEmpty() && panels.all { it.groupValues[1].isNotEmpty() } }, query)
        try {
            useLanguage("fr")
            val name = message("feature.menu-entry.name")
            assertEquals(listOf(name), names(page("?q=${"s'ouvre icone".encodeURLParameter()}")))
            assertEquals(listOf(name), names(page("?q=${"S’OUVRE ICÔNE".encodeURLParameter()}")))
        } finally {
            useLanguage("en")
        }
    }

    /**
     * feature-guide R4: a version keeps what it or a later one brought, compared as numbers, and the page links to each version that brought
     * something, the last one first; what is no version filters nothing.
     */
    @Test
    fun keepsWhatCameSinceAVersion() = table {
        val versions = LISTED.mapNotNull { it.since }.distinct()
        val whole = page()
        assertEquals(versions.toSet(), Regex("<a href=\"/features\\?since=([0-9.]+)\">New since \\1</a>").findAll(whole).map { it.groupValues[1] }.toSet())
        assertEquals(LISTED.filter { it.since != null }.map { shown(it.id) }, names(page("?since=1.1.0")))
        assertEquals(LISTED.size, names(page("?since=1.0.0")).size)
        // 1.10.0 comes after 1.9.0, and after everything this version holds.
        assertEquals(emptyList(), names(page("?since=1.99.0")).filterNot { "1.99" in it })
        for (word in listOf("", "soon", "1.x", "-1")) assertEquals(LISTED.size, names(page("?since=${word.encodeURLParameter()}")).size, word)
        // Both filters hold together.
        assertEquals(names(page("?since=1.1.0")).intersect(names(page("?q=plan")).toSet()).toList(), names(page("?since=1.1.0&q=plan")))
        assertTrue("Read the plan from top to bottom since 1.1.0" in names(page("?since=1.1.0&q=plan")))
    }

    /** feature-guide R4: when no feature is left, the page says so, with a link to the whole table. */
    @Test
    fun saysThatNothingMatches() = table {
        val html = page("?q=zeppelin")
        assertEquals(emptyMap(), lines(html))
        assertTrue("No feature matches." in visible(html) && "<a href=\"/features\">All the features</a>" in html, html)
        assertFalse("No feature matches." in visible(page()))
    }

    private val token = "The delivery tracker has no token, so HERMES reads nothing."
    private val refresh = "Nothing was read yet: \"Refresh\", on the page \"Work items\", reads the project and changes nothing in it. Work items"

    /** feature-guide R8: the page says that the token is missing, to whoever may give one; with a token, that nothing was read, to whoever may refresh, with a link to the page that does it; then nothing. */
    @Test
    fun saysWhatFillsThePages() {
        table(noToken = true, neverRead = true) {
            val html = page()
            assertTrue(token in visible(html) && refresh !in visible(html), html)
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
            assertFalse(token in visible(page(role = "reader")) || refresh in visible(page(role = "reader")))
        }
        table(neverRead = true) {
            for (role in listOf("Admin", "reader")) {
                val html = page(role = role)
                assertTrue(refresh in visible(html) && "in it. <a href=\"/work-items#refresh\">Work items</a>" in html && token !in visible(html), html)
            }
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "links" to roles.role(listOf(Permission.LINKS_READ), "links-password")))
            assertFalse(refresh in visible(page(role = "links")))
        }
        table { assertFalse(refresh in visible(page(role = "Admin")) || token in visible(page(role = "Admin"))) }
    }
}
