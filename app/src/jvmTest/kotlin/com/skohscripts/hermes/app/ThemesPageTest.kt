package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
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
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.html.span
import kotlinx.html.stream.createHTML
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

    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)
    private val errors = mutableListOf<String>()

    init {
        store.replaceProjectCache(API, PROJECT, items, emptyList())
    }

    @AfterTest
    fun close() = store.close()

    private fun pages(profile: Profile = this.profile, check: suspend (HttpClient) -> Unit) = testApplication {
        application { themesPages(profile, tracker, store, Notice(), errors::add, writing(profile, store)) }
        check(createClient { followRedirects = false })
    }

    private fun page(address: String, profile: Profile = this.profile, check: (String) -> Unit) = pages(profile) { check(it.get(address).bodyAsText()) }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/themes").bodyAsText())?.groupValues?.get(1)?.let(::visible)

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure() = Regex("$FAILED_NOTICE([^<]*)</p>").find(get("/themes").bodyAsText())?.groupValues?.get(1)?.let(::visible)

    /** The rows of the tables of the themes: those of the dependencies panel, which comes first, have their own tests (`DependencyPanelsPageTest`). */
    private fun themeRows(html: String) = rows(html.replace(Regex("<details class=\"fold\" id=\"dependencies\"><summary>Dependencies.*?</details>", RegexOption.DOT_MATCHES_ALL), ""))

    private fun cachedLabels() = store.workItems(API, PROJECT).associate { it.number to it.labels }

    private fun assertParts(html: String, vararg parts: String) {
        // A part that spans several tags is looked for without the line breaks of the page.
        for (part in parts) assertTrue(part in html || part in flat(html), "$part\n${flat(html)}")
    }

    private fun section(html: String, heading: String) = visible(html.substringAfter(">$heading</h2>").substringBefore("<h2").substringBefore("</main>"))

    private fun lines(html: String) = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()

    /**
     * product R2: with one tracker, "Themes" and the report of a theme are, byte for byte, the pages that they were before the subjects of a
     * product. A change wanted for every product replaces the file with what the test leaves in `build/`.
     */
    @Test
    fun keepsThePagesOfOneTracker() {
        val now = StringBuilder()
        for (address in listOf("/themes", "/themes/billing", "/themes/billing%3Ainvoices", "/themes/ops", "/themes/unknown")) page(address) { html ->
            now.append(html.substringAfter("<main").substringBefore("</main>").replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")).append("\n==\n")
        }
        val left = File("build/themes-one-tracker.html").apply { writeText("$now") }
        assertEquals(ThemesPageTest::class.java.getResource("/themes-one-tracker.html")?.readText(), "$now", "the pages of now are in ${left.absolutePath}")
    }

    /** The figures of the page: "name: value", with the note in parentheses. */
    /**
     * application-theme R22, R23: the themes of the first level have their dot in alphabetical order, a theme of a deeper level
     * the dot of its first level and the sixth the neutral one, on the overview, on the title of a report and on the tag of a label,
     * the same when a filter shows one theme alone; the bar of a theme whose work items are all done is green, and no other.
     */
    @Test
    fun dotsTheThemes() {
        val names = listOf("alpha", "beta", "delta", "epsilon", "gamma", "zeta")
        val six = names.mapIndexed { index, name -> item(index + 1L, "theme:$name", "state::doing", open = name != "zeta") } +
            item(7, "theme:beta:deep", "state::doing") + item(8, "theme:alpha", open = false) + item(9, "theme:zeta", open = false) + item(10, "theme:zeta", open = false) +
            item(11, "theme::legacy")
        store.replaceProjectCache(API, PROJECT, six, emptyList())
        val settings = profile.dependencies!!.themes!!
        val dots = themeDots(six, settings)!!
        assertEquals(listOf("kind kind-1", "kind kind-2", "kind kind-3", "kind kind-4", "kind kind-5", "kind"), names.map(dots::of))
        assertEquals("kind kind-2", dots.of("beta:deep"))
        assertEquals("kind", dots.of("unknown"))
        assertEquals(listOf("kind kind-5", "kind kind-2", null, null, null), listOf("theme:gamma", "theme:beta:deep", "state::doing", "theme:", "theme::legacy").map(dots::ofLabel))
        // The order is that of the whole project: one theme shown alone keeps its dot.
        assertEquals("kind kind-5", themeDots(six, settings)!!.of("gamma"))
        assertEquals(null, themeDots(six, null))

        page("/themes") { html ->
            val flat = flat(html)
            val rows = Regex("<td class=\"col-main\"[^>]*><span class=\"(kind[^\"]*)\"><a href=\"/themes/[^\"]+\">([^<]+)</a></span>").findAll(flat).map { it.groupValues[2] to it.groupValues[1] }.toList()
            assertEquals(
                listOf("alpha" to "kind kind-1", "beta" to "kind kind-2", "deep" to "kind kind-2", "delta" to "kind kind-3", "epsilon" to "kind kind-4", "gamma" to "kind kind-5", "zeta" to "kind"),
                rows,
            )
            // The bar of a theme: green when all its work items are done, neutral otherwise.
            val bars = Regex("<a href=\"/themes/([^\"]+)\">.*?<progress( class=\"[a-z]+\")? max=\"100\" value=\"(\\d+)\"").findAll(flat).map { Triple(it.groupValues[1], it.groupValues[3], it.groupValues[2]) }.toList()
            assertEquals(listOf(Triple("alpha", "70", ""), Triple("zeta", "100", " class=\"done\"")), bars.filter { it.first in setOf("alpha", "zeta") })
            assertEquals(1, bars.count { it.third.isNotEmpty() }, flat)
        }
        page("/themes/gamma") { html -> assertParts(html, "<h1 class=\"kind kind-5\">Theme theme:gamma</h1>") }
        page("/themes/beta:deep") { html -> assertParts(html, "<h1 class=\"kind kind-2\">Theme theme:beta:deep</h1>") }
        page("/themes/zeta") { html -> assertParts(html, "<h1 class=\"kind\">Theme theme:zeta</h1>") }
        page("/themes") { html -> assertParts(html, "<h1>Themes</h1>") }
        // The tag of a theme label has the dot of its theme, the other labels none.
        val tag = createHTML(prettyPrint = false).span { labelChip("theme:gamma", dots.prefix, dots.ofLabel("theme:gamma")); labelChip("state::doing", dots.prefix, dots.ofLabel("state::doing")) }
        assertEquals(
            "<span><span class=\"chip chip-label kind kind-5\" title=\"theme:gamma\"><span class=\"scope\">theme:</span>gamma</span>" +
                "<span class=\"chip chip-label\" title=\"state::doing\"><span class=\"scope\">state::</span>doing</span></span>",
            tag,
        )
    }

    private fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">([^<]+)</span>(?:<span class=\"muted\">([^<]+)</span>)?</dd>").findAll(html).map {
        it.groupValues[1] + ": " + it.groupValues[2] + it.groupValues[3].let { note -> if (note.isEmpty()) "" else " ($note)" }
    }.toList()

    private fun flat(html: String) = html.replace(Regex(">\\s+<"), "><")

    /**
     * themes R4: the overview counts the themes in its figures, lists each theme in its tree with its counts and its states in
     * chips, and links its report; it says so when the cache bears no theme or the profile names none.
     */
    @Test
    fun showsTheOverviewOfTheThemes() {
        page("/themes") { html ->
            assertParts(
                html, "<html lang=\"en\">", "<title>Themes · HERMES</title>", "<h1>Themes</h1>", "<a href=\"/themes\" aria-current=\"page\">Themes</a>",
                "<p class=\"muted\">$PROJECT on gitlab.example.org · last refresh <span class=\"mono\">", "<section class=\"card\" aria-label=\"Figures\"><dl class=\"figures\">",
                "<td class=\"col-main\"><span class=\"kind kind-1\"><a href=\"/themes/billing\">billing</a></span><br><span class=\"sub\"><span class=\"mono\">theme:billing</span></span>",
                "<span class=\"kind kind-1\"><a href=\"/themes/billing:invoices\">invoices</a></span><br><span class=\"sub\"><span class=\"mono\">theme:billing:invoices</span></span>", "<td class=\"col-main\" style=\"padding-left: 1.5em;\">",
                // The bar, its percentage beside it and, under them, what is closed among all the work items, with their share.
                "<span class=\"bar\"><progress max=\"100\" value=\"50\" aria-label=\"Progress\"></progress><span class=\"bar-value\">50 %</span></span><span class=\"bar-note muted\">1 of 4 closed (25 %)</span>",
                // The open items, with those that are must-have under their count; a zero is left out.
                "<td class=\"col-number fold-2\">3<br><span class=\"sub\">1 must-have</span></td>", "<td class=\"col-number fold-2\">1</td>",
                // A state is a chip with its count; a near-final one says so in a green chip; those without state come last, in a chip with an outline.
                "<td class=\"col-labels fold-3\"><span class=\"chips\"><span class=\"chip chip-label\" title=\"state::doing\">doing <span class=\"mono\">1</span></span><span class=\"chip chip-label\" title=\"state::review\">review <span class=\"mono\">1</span></span>" +
                    "<span class=\"chip chip-done\">development done</span><span class=\"chip chip-short\">1 without state</span></span></td>",
            )
            assertEquals(listOf("themes: 3", "themes without work item: 0", "open work items without theme: 2"), figures(html))
            assertFalse("themes.</p>" in html, html)
            assertEquals(
                listOf(
                    // Five columns: a count stands under the value it explains.
                    listOf("Theme", "Progress", "Open", "By state", "Edit"),
                    listOf("billing theme:billing", "50 % 1 of 4 closed (25 %)", "3 1 must-have", "doing 1 review 1 development done 1 without state"),
                    listOf("invoices theme:billing:invoices", "0 % 0 of 1 closed (0 %)", "1", "1 without state"),
                    // In the blocked state: not on its way, and not without state.
                    listOf("ops theme:ops", "0 % 0 of 1 closed (0 %)", "1", "blocked 1"),
                ),
                themeRows(html).mapIndexed { index, row -> if (index == 0) row else row.dropLast(1) },
            )
        }
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "state::ready")), emptyList())
        page("/themes") { html ->
            assertParts(html, "<p class=\"empty\" id=\"themes\">No work item of the cache bears a theme.</p>")
            assertFalse("<table" in html)
            // The three themes of the tracker have no work item any more.
            assertEquals(listOf("themes: 0", "themes without work item: 3", "open work items without theme: 1"), figures(html))
        }
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "theme:one")), emptyList())
        page("/themes") { html -> assertEquals(listOf("themes: 1", "open work items without theme: 0"), figures(html).filterNot { it.startsWith("themes without") }) }
        val unnamed = profile.copy(dependencies = profile.dependencies!!.copy(themes = null))
        for (other in listOf(unnamed, profile.copy(dependencies = null))) for (address in listOf("/themes", "/themes/one")) page(address, other) { html ->
            assertParts(html, "<p>The profile example names no theme labels: `dependencies.themes` gives their prefix and their separator.")
            assertFalse("<table" in html || "<h2" in html)
        }
    }

    /** settings R10: both pages of a profile without theme labels lead to their box, or to that of the object around it when the profile leaves it out, one that lists its trackers too. */
    @Test
    fun leadsToTheSettingItLacks() {
        val unnamed = profile.copy(dependencies = profile.dependencies!!.copy(themes = null))
        for ((other, link) in listOf(
            unnamed to " <a href=\"/settings#has:dependencies.themes\">Settings</a>",
            profile.copy(dependencies = null) to " <a href=\"/settings#has:dependencies\">Settings</a>",
            unnamed.copy(deliveryTracker = unnamed.deliveryTracker.copy(name = "app")) to " <a href=\"/settings#has:dependencies.themes\">Settings</a>",
        )) for (address in listOf("/themes", "/themes/one")) page(address, other) { html ->
            assertParts(html, "gives their prefix and their separator.$link</p>")
        }
    }

    /** themes R10: the overview lists the themes of the tracker that no cached work item bears, each with its forms, and says so when the labels cannot be read. */
    @Test
    fun listsTheThemesWithoutWorkItem() {
        page("/themes") { html -> assertEquals("Every theme of the tracker has a work item.", section(html, "Themes without work item (0)").substringBefore(" New theme")) }
        runBlocking {
            tracker.createLabel("theme:spare", "#6699cc")
            tracker.createLabel("theme:ops:alerts", "#6699cc")
            tracker.createLabel("other:label", "#6699cc")
        }
        page("/themes") { html ->
            val listed = html.substringAfter(">Themes without work item (2)</h2>").substringBefore("<details class=\"fold\"")
            assertEquals(listOf("theme:ops:alerts", "theme:spare"), Regex("<li><span class=\"mono\">([^<]*)</span>").findAll(listed).map { it.groupValues[1] }.toList())
            assertEquals("themes without work item: 2", figures(html)[1])
            // They come after the open work items without theme, and before the form of a new theme.
            assertTrue(html.indexOf("Open work items without theme (2)</h2>") < html.indexOf(">Themes without work item (2)</h2>"), html)
            assertParts(listed, "<details class=\"menu\" name=\"menu\"><summary aria-label=\"Edit theme:spare\">Edit</summary>", "<input type=\"hidden\" name=\"theme\" value=\"spare\">")
            // The table has the same three themes; "ops" now has a sub-theme.
            assertEquals(4, themeRows(html).size)
        }
        fake.fault = Fault.Status(500)
        page("/themes") { html ->
            assertEquals("The labels of the tracker could not be read: the themes without work item are not listed.", section(html, "Themes without work item (0)").substringBefore(" New theme"))
            assertEquals("themes without work item: –", figures(html)[1])
            assertEquals(4, themeRows(html).size)
        }
        assertEquals(listOf("themes: the labels of the tracker were not read: the tracker answered HTTP 500"), errors)
    }

    /** themes R11: each theme of the overview has the menu of its forms to rename and to delete it, named with its label, and the page, at its end, the folded form to create one. */
    @Test
    fun showsTheFormsOfTheThemes() = page("/themes") { html ->
        assertParts(
            html, "<summary aria-label=\"Edit theme:billing:invoices\">Edit</summary>", "<form action=\"/themes/rename\" method=\"post\">", "<input type=\"hidden\" name=\"theme\" value=\"billing:invoices\">",
            "<input type=\"text\" name=\"name\" value=\"billing:invoices\" required=\"required\">", "<button type=\"submit\">Rename</button>",
            "<form action=\"/themes/delete\" method=\"post\">", "<input type=\"checkbox\" name=\"confirm\" value=\"yes\" required=\"required\">",
            "Delete theme:billing:invoices and its sub-themes; the work items stay, without them.", "<button type=\"submit\">Delete</button>",
            "<form action=\"/themes\" method=\"post\">", "Name, after theme: <input type=\"text\" name=\"name\" required=\"required\">",
            "<input type=\"color\" name=\"color\" value=\"#6699cc\">", "<button type=\"submit\">Create the theme</button>",
        )
        val panel = flat(html).substringAfterLast("<details class=\"fold\" id=\"new-theme\">")
        assertTrue(panel.startsWith("<summary>New theme <span class=\"muted\">its name and its colour</span></summary><form action=\"/themes\" method=\"post\">"), panel)
        assertFalse("<h2" in panel || "<details" in panel || " open" in panel.substringBefore(">"), panel)
        // One menu per theme, against the end of its row, none open; the dependencies panel, folded, is not one of them.
        assertEquals(3, Regex("<td class=\"col-actions\"><details class=\"menu menu-end\" name=\"menu\"><summary aria-label=\"Edit theme:[a-z:]+\">Edit</summary><div><form action=\"/themes/rename\"").findAll(flat(html)).count())
        assertFalse("<details open" in html || "<details class=\"menu menu-end\" name=\"menu\" open" in html)
    }

    /** themes R12: a theme is created under the prefix with its colour, its levels trimmed; a name with an empty level and a refusal of the tracker are said; a form of another site is refused. */
    @Test
    fun createsATheme() = pages { client ->
        assertEquals(HttpStatusCode.SeeOther to "/themes", client.form("/themes", "name" to " billing : refunds ", "color" to "#123ABC").let { it.status to it.headers[HttpHeaders.Location] })
        assertEquals("""POST {"name":"theme:billing:refunds","color":"#123ABC"}""", fake.writes.last().let { "${it.method} ${it.body}" })
        assertEquals("Created: theme:billing:refunds.", client.notice())
        assertEquals(null, client.notice())
        // The prefix typed is not doubled, and a colour that is none gives the default one.
        client.form("/themes", "name" to "Theme:late", "color" to "blue")
        assertEquals("""{"name":"theme:late","color":"#6699cc"}""", fake.writes.last().body.toString())
        client.form("/themes", "name" to "plain")
        assertEquals("""{"name":"theme:plain","color":"#6699cc"}""", fake.writes.last().body.toString())
        val sent = fake.writes.size
        for (bad in listOf("", "  ", "a::b", ":a", "a:", "theme:")) {
            client.form("/themes", "name" to bad)
            assertEquals("A theme needs a name, and each of its levels, separated by \":\", needs one too.", client.failure(), bad)
        }
        assertEquals(sent, fake.writes.size)
        client.form("/themes", "name" to "LATE")
        assertEquals("The tracker refused: the tracker answered HTTP 409.", client.failure())
        assertEquals(listOf("themes: The tracker refused: the tracker answered HTTP 409."), errors)
        assertEquals(HttpStatusCode.Forbidden, client.form("/themes", "name" to "x", origin = "https://elsewhere.example").status)
        assertEquals(sent, fake.writes.size)
    }

    /** themes R13: a theme is renamed with its sub-themes, which keep their suffix, and the cache follows; an unchanged name, an unknown theme and a refusal are said. */
    @Test
    fun renamesAThemeAndItsSubThemes() = pages { client ->
        client.form("/themes/rename", "theme" to "billing", "name" to "theme:invoicing")
        assertEquals("Renamed: 2 labels of theme:billing.", client.notice())
        assertEquals(listOf("PUT theme%3Abilling {\"new_name\":\"theme:invoicing\"}", "PUT theme%3Abilling%3Ainvoices {\"new_name\":\"theme:invoicing:invoices\"}"), fake.writes.map { "${it.method} ${it.path.substringAfterLast('/')} ${it.body}" })
        assertEquals(listOf("theme:invoicing", "theme:invoicing:invoices", "priority::1"), cachedLabels()[2])
        assertEquals(listOf("theme:invoicing"), cachedLabels()[4])
        assertTrue("theme:billing" !in fake.labels(PROJECT))
        val sent = fake.writes.size

        client.form("/themes/rename", "theme" to "ops", "name" to " ops ")
        assertEquals("theme:ops keeps its name.", client.notice())
        client.form("/themes/rename", "theme" to "ops", "name" to "a::b")
        assertEquals("A theme needs a name, and each of its levels, separated by \":\", needs one too.", client.failure())
        client.form("/themes/rename", "theme" to "nowhere", "name" to "there")
        assertEquals("The tracker has no label theme:nowhere.", client.failure())
        assertEquals(sent, fake.writes.size)
        // A name another label has: the tracker refuses, and the page says which label.
        client.form("/themes/rename", "theme" to "ops", "name" to "invoicing")
        assertEquals("Renamed: no label of theme:ops. The tracker refused: theme:ops: the tracker answered HTTP 400.", client.failure())
        assertEquals(listOf("themes: theme:ops: the tracker answered HTTP 400"), errors)
        assertEquals(listOf("theme:ops", "state::blocked"), cachedLabels()[5])
        assertEquals(HttpStatusCode.Forbidden, client.form("/themes/rename", "theme" to "ops", "name" to "x", origin = "https://elsewhere.example").status)
        assertEquals(HttpStatusCode.NotFound, client.form("/themes/rename", "name" to "x").status)
        assertEquals(sent, fake.writes.size)
    }

    /** themes R14: a theme is deleted with its sub-themes once the box is ticked, no work item is deleted, and the cache follows. */
    @Test
    fun deletesAThemeAndItsSubThemes() = pages { client ->
        client.form("/themes/delete", "theme" to "billing")
        assertEquals("Tick the box to delete theme:billing.", client.failure())
        assertEquals(0, fake.writes.size)
        client.form("/themes/delete", "theme" to "billing", "confirm" to "yes")
        assertEquals("Deleted: 2 labels of theme:billing.", client.notice())
        assertEquals(listOf("DELETE theme%3Abilling", "DELETE theme%3Abilling%3Ainvoices"), fake.writes.map { "${it.method} ${it.path.substringAfterLast('/')}" })
        assertEquals(8, cachedLabels().size)
        assertEquals(listOf("priority::1"), cachedLabels()[2])
        assertEquals(listOf("theme:ops", "state::blocked"), cachedLabels()[5])
        assertEquals(listOf("ops"), Regex("<a href=\"/themes/([^\"]+)\">").findAll(client.get("/themes").bodyAsText()).map { it.groupValues[1] }.toList())
        client.form("/themes/delete", "theme" to "billing", "confirm" to "yes")
        assertEquals("The tracker has no label theme:billing.", client.failure())
        assertEquals(HttpStatusCode.Forbidden, client.form("/themes/delete", "theme" to "ops", "confirm" to "yes", origin = "https://elsewhere.example").status)
        assertEquals(2, fake.writes.size)
        // A profile that names no theme labels has nothing to write.
        pages(profile.copy(dependencies = profile.dependencies!!.copy(themes = null))) { other ->
            for (path in listOf("/themes", "/themes/rename", "/themes/delete")) assertEquals(HttpStatusCode.NotFound, other.form(path, "theme" to "ops", "name" to "x", "confirm" to "yes").status)
        }
        assertEquals(2, fake.writes.size)
    }

    /** themes R5: the overview lists the open work items without theme, each with the link to its edit form, a label of another family counting for none. */
    @Test
    fun listsTheItemsWithoutTheme() {
        page("/themes") { html ->
            assertEquals(listOf("#6 Title <6> · Assign a theme", "#7 Title <7> · Assign a theme"), lines(html.substringAfter("Open work items without theme (2)</h2>").substringBefore("<h2")))
            assertParts(html, "<span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/6\">#6</a></span> Title &lt;6&gt; · <a href=\"/work-items/6/edit\">Assign a theme</a>")
            // Under the table, before the themes without work item.
            assertTrue(html.indexOf("</table>") < html.indexOf("Open work items without theme (2)</h2>"), html)
        }
        store.replaceProjectCache(API, PROJECT, items.filter { it.number < 6 }, emptyList())
        page("/themes") { html -> assertEquals("Every open work item bears a theme.", section(html, "Open work items without theme (0)")) }
    }

    /**
     * themes R8: the report of a theme has its links beside its title, and gives its figures, its progress by state in chips
     * with the stateless items, and its closed items; an unknown theme gives an empty report.
     */
    @Test
    fun showsTheReportOfATheme() {
        page("/themes/billing") { html ->
            assertParts(
                html, "<title>theme:billing · HERMES</title>", "<h1 class=\"kind kind-1\">Theme theme:billing</h1>", "<a href=\"/themes\" aria-current=\"page\">Themes</a>",
                "<section class=\"card\" aria-label=\"Figures\"><dl class=\"figures\">",
            )
            assertParts(
                flat(html),
                "<div class=\"actions\"><a href=\"/themes\" class=\"button button-secondary\">All themes</a><a href=\"/work-items?state=all&amp;label=theme%3Abilling\" class=\"button button-secondary\">Its work items</a></div>",
                "<p><span class=\"chips\"><span class=\"chip chip-label\" title=\"state::doing\">doing <span class=\"mono\">1</span></span><span class=\"chip chip-label\" title=\"state::review\">review <span class=\"mono\">1</span></span>" +
                    "<span class=\"chip chip-done\">development done</span><span class=\"chip chip-short\">no state: 1</span></span></p>",
                "<li><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\">#2</a></span> Title &lt;2&gt; · unassigned</li>",
            )
            assertEquals(listOf("progress: 50 % (25 % closed)", "work items: 4 (1 closed)", "open: 3 (1 must-have · 0 optional)", "without state: 1", "blocked: 1"), figures(html))
            assertFalse("<progress" in html, html)
            assertEquals(listOf("#2 Title <2> · unassigned"), lines(html.substringAfter(">Progress by state</h2>").substringBefore("<h2")))
            assertEquals(listOf("#4 Title <4> · cleo"), lines(html.substringAfter(">Closed work items (1)</h2>")))
            assertFalse("method=\"post\"" in html)
        }
        page("/themes/billing%3Ainvoices") { html ->
            assertParts(html, "<h1 class=\"kind kind-1\">Theme theme:billing:invoices</h1>")
            assertEquals(listOf("progress: 0 % (0 % closed)", "work items: 1 (0 closed)", "open: 1 (0 must-have · 0 optional)", "without state: 1", "blocked: 1"), figures(html))
        }
        page("/themes/ops") { html ->
            // Blocked by an item of another theme, and in the blocked state: neither stateless nor on its way.
            assertEquals(listOf("progress: 0 % (0 % closed)", "work items: 1 (0 closed)", "open: 1 (0 must-have · 0 optional)", "blocked: 1"), figures(html))
            assertEquals("blocked 1", section(html, "Progress by state"))
            assertEquals("None.", section(html, "Closed work items (0)"))
        }
        page("/themes/nowhere") { html ->
            assertParts(html, "<h1 class=\"kind\">Theme theme:nowhere</h1>", "<p class=\"empty\">No work item bears theme:nowhere.</p>", "<a href=\"/work-items?state=all&amp;label=theme%3Anowhere\" class=\"button button-secondary\">Its work items</a>")
            assertFalse("<h2" in html || "<dl" in html)
        }
        store.replaceProjectCache(API, PROJECT, items.filter { !it.labels.contains("theme:billing") || it.state == WorkItemState.CLOSED }, emptyList())
        page("/themes/billing") { html ->
            assertEquals("No open work item.", section(html, "Progress by state"))
            assertEquals("No open work item.", section(html, "Open work items (0), in the order to handle them"))
            assertFalse("copy-plan" in html)
        }
    }

    /** themes R4, R8, R9: a profile that names no workflow state asks for none: the table has no column by state, the report no progress by state, and no line says that a work item has none. */
    @Test
    fun asksForNoStateThatTheProfileDoesNotName() {
        val short = profile.copy(dependencies = DependencySettings(themes = profile.dependencies!!.themes))
        page("/themes", short) { html ->
            assertParts(html, "theme:billing")
            assertFalse("By state" in html || "without state" in html, html)
        }
        page("/themes/billing", short) { html ->
            assertFalse("Progress by state" in html, html)
            assertEquals(listOf("progress: 25 % (25 % closed)", "work items: 4 (1 closed)", "open: 3 (1 must-have · 0 optional)"), figures(html))
            assertEquals(
                listOf(
                    "Closed: 1 (25 %)", "Open: 3, of which 1 must-have and 0 optional",
                    "#1 [must-have] Title <1> · 0.2 (due 2026-06-30) · ana, ben", "#3 Title <3> · 0.3 (no due date) · unassigned", "#2 Title <2> · no release · unassigned",
                ),
                lines(html.substringAfter("<div id=\"plan-copy\">").substringBefore("</div>")),
            )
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
