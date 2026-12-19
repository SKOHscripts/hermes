package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class ThemesPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("themes-test").resolve("hermes.db"))

    private fun item(number: Long, vararg labels: String, open: Boolean = true, release: String? = null, due: String? = null, assignees: List<String> = emptyList(), description: String = "") = WorkItem(
        number, "Title <$number>", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number", description = description,
        labels = labels.toList(), milestone = release, milestoneDueDate = due, assignees = assignees,
    )

    private val items = listOf(
        item(1, "theme:billing", "state::doing", "priority::2", "scope::must-have", release = "0.2", due = "2026-06-30", assignees = listOf("ana", "ben")),
        item(2, "theme:billing", "theme:billing:invoices", "priority::1", description = "## Blocked by\n\n#3\nhttps://requests.example.org/issues/4321\n"),
        item(3, "theme:billing", "state::review", release = "0.3"),
        item(4, "theme:billing", open = false, assignees = listOf("cleo")),
        item(5, "theme:ops", "state::blocked", description = "## Blocked by\n\n#7\n"),
        item(6, "state::ready"),
        item(7, "theme::legacy", "state::doing"),
        item(8, open = false),
    )

    init {
        store.replaceProjectCache(API, PROJECT, items, emptyList())
    }

    @AfterTest
    fun close() = store.close()

    private fun page(address: String, profile: Profile = this.profile, check: (String) -> Unit) = testApplication {
        application { themesPages(profile, store) }
        check(createClient { followRedirects = false }.get(address).bodyAsText())
    }

    private fun assertParts(html: String, vararg parts: String) {
        for (part in parts) assertTrue(part in html, "$part\n$html")
    }

    private fun section(html: String, heading: String) = visible(html.substringAfter(">$heading</h2>").substringBefore("<h2"))

    private fun lines(html: String) = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()

    /** themes R4: the overview lists each theme in its tree with its figures and links its report; it says so when the cache bears no theme or the profile names none. */
    @Test
    fun showsTheOverviewOfTheThemes() {
        page("/themes") { html ->
            assertParts(
                html, "<html lang=\"en\">", "<title>Themes · HERMES</title>", "<h1>Themes</h1>", "<a href=\"/themes\" aria-current=\"page\">Themes</a>",
                "<p>$PROJECT on gitlab.example.org</p>", "<p>Last refresh: ", "<p>3 themes.</p>",
                "<td><a href=\"/themes/billing\">billing</a> (theme:billing)</td>", "<a href=\"/themes/billing:invoices\">invoices</a> (theme:billing:invoices)</td>", "<td style=\"padding-left: 1.5em;\">",
                "<progress max=\"100\" value=\"50\" aria-label=\"Progress\"></progress> 50 % (25 % closed)",
            )
            assertEquals(
                listOf(
                    listOf("Theme", "Work items", "Closed", "Open", "Must-have", "Optional", "Progress", "Open, by state", "Without state"),
                    listOf("billing (theme:billing)", "4", "1", "3", "1", "0", "50 % (25 % closed)", "state::doing: 1 · state::review: 1 (development done)", "1"),
                    listOf("invoices (theme:billing:invoices)", "1", "0", "1", "0", "0", "0 % (0 % closed)", "", "1"),
                    // In the blocked state: not on its way, and not without state.
                    listOf("ops (theme:ops)", "1", "0", "1", "0", "0", "0 % (0 % closed)", "state::blocked: 1", "0"),
                ),
                rows(html),
            )
            assertFalse("method=\"post\"" in html)
        }
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "state::ready")), emptyList())
        page("/themes") { html ->
            assertParts(html, "<p>No work item of the cache bears a theme.</p>")
            assertFalse("<table" in html)
        }
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "theme:one")), emptyList())
        page("/themes") { html -> assertParts(html, "<p>1 theme.</p>") }
        val unnamed = profile.copy(dependencies = profile.dependencies!!.copy(themes = null))
        for (other in listOf(unnamed, profile.copy(dependencies = null))) for (address in listOf("/themes", "/themes/one")) page(address, other) { html ->
            assertParts(html, "<p>The profile example names no theme labels: `dependencies.themes` gives their prefix and their separator.</p>")
            assertFalse("<table" in html || "<h2" in html)
        }
    }

    /** themes R5: the overview lists the open work items without theme, each with the link to its edit form, a label of another family counting for none. */
    @Test
    fun listsTheItemsWithoutTheme() {
        page("/themes") { html ->
            assertEquals(listOf("#6 Title <6> · Assign a theme", "#7 Title <7> · Assign a theme"), lines(html.substringAfter("Open work items without theme (2)</h2>")))
            assertParts(html, "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/6\">#6</a> Title &lt;6&gt; · <a href=\"/work-items/6/edit\">Assign a theme</a>")
        }
        store.replaceProjectCache(API, PROJECT, items.filter { it.number < 6 }, emptyList())
        page("/themes") { html -> assertEquals("Every open work item bears a theme.", section(html, "Open work items without theme (0)")) }
    }

    /** themes R8: the report of a theme gives its figures, its progress by state with the stateless items, and its closed items; an unknown theme gives an empty report. */
    @Test
    fun showsTheReportOfATheme() {
        page("/themes/billing") { html ->
            assertParts(
                html, "<title>theme:billing · HERMES</title>", "<h1>Theme theme:billing</h1>", "<a href=\"/themes\" aria-current=\"page\">Themes</a>",
                "<a href=\"/themes\">All themes</a> · <a href=\"/work-items?label=theme%3Abilling\">Its work items</a>",
                "<p>4 work items · 1 closed · 3 open · 1 must-have · 0 optional · 1 without state · 1 blocked</p>",
                "<progress max=\"100\" value=\"50\" aria-label=\"Progress\"></progress> 50 % (25 % closed)",
            )
            assertEquals(listOf("state::doing: 1", "state::review: 1 (development done)", "no state: 1 #2 Title <2> · unassigned"), lines(html.substringAfter(">Progress by state</h2>").substringBefore("<h2")))
            assertEquals(listOf("#4 Title <4> · cleo"), lines(html.substringAfter(">Closed work items (1)</h2>")))
            assertFalse("method=\"post\"" in html)
        }
        page("/themes/billing%3Ainvoices") { html -> assertParts(html, "<h1>Theme theme:billing:invoices</h1>", "<p>1 work item · 0 closed · 1 open · 0 must-have · 0 optional · 1 without state · 1 blocked</p>") }
        page("/themes/ops") { html ->
            // Blocked by an item of another theme, and in the blocked state: neither stateless nor on its way.
            assertParts(html, "<p>1 work item · 0 closed · 1 open · 0 must-have · 0 optional · 1 blocked</p>")
            assertEquals("None.", section(html, "Closed work items (0)"))
        }
        page("/themes/nowhere") { html ->
            assertParts(html, "<h1>Theme theme:nowhere</h1>", "<p>No work item bears theme:nowhere.</p>")
            assertFalse("<h2" in html)
        }
        store.replaceProjectCache(API, PROJECT, items.filter { !it.labels.contains("theme:billing") || it.state == WorkItemState.CLOSED }, emptyList())
        page("/themes/billing") { html ->
            assertEquals("No open work item.", section(html, "Progress by state"))
            assertEquals("No open work item.", section(html, "Open work items (0), in the order to handle them"))
            assertFalse("copy-plan" in html)
        }
    }

    /** themes R9: the block to copy holds the title, the figures and the open items in the order to handle them, each line with its marks, its state, its release, its assignees and what it waits for. */
    @Test
    fun showsTheListToCopy() = page("/themes/billing") { html ->
        assertParts(
            html, "<button type=\"button\" id=\"copy-plan\" data-done=\"Copied\" data-failed=\"Copy failed: select the list and copy it.\">Copy</button>", "<div id=\"plan-copy\">",
            "<p>theme:billing: 4 work items, 50 % done</p>", "<script>", "<a href=\"https://requests.example.org/issues/4321\">Request #4321</a>",
        )
        val block = html.substringAfter("<div id=\"plan-copy\">").substringBefore("</div>")
        assertEquals(
            listOf(
                "Closed: 1 (25 %)", "Open: 3, of which 1 must-have (Backlog) and 0 optional", "1 open work item is blocked", "1 open work item has no state",
                "state::doing: 1", "state::review: 1 (development done, integration pending)",
                // The must-have first, then the release before none; the nearly done item blocks nothing any more.
                "#1 [P2 · must-have] Title <1> · state::doing · 0.2 (due 2026-06-30) · ana, ben",
                "#3 Title <3> · state::review · 0.3 (no due date) · unassigned",
                "#2 [P1] Title <2> · no state · no release · unassigned · blocked by Request #4321",
            ),
            lines(block),
        )
        page("/themes/ops") { ops ->
            assertEquals("#5 Title <5> · blocked · no release · unassigned · blocked by #7", lines(ops.substringAfter("<div id=\"plan-copy\">").substringBefore("</div>")).last())
            assertParts(ops, "blocked by <a href=\"https://gitlab.example.org/$PROJECT/-/issues/7\">#7</a>")
        }
    }
}
