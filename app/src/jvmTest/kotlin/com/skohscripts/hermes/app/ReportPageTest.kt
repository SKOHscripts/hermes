package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class ReportPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("report-test").resolve("hermes.db"))
    private val milestones = listOf(Milestone(1, "0.3", true, null, null, ""), Milestone(2, "0.2", true, "2026-03-01", "2026-06-30", ""), Milestone(3, "0.1", false, "2026-01-01", "2026-02-28", ""))

    private fun item(
        number: Long,
        created: String,
        closed: String? = null,
        labels: List<String> = emptyList(),
        release: String? = null,
        assignees: List<String> = emptyList(),
        releaseSince: String? = null,
        blockedSince: String? = null,
        updated: String? = null,
    ) = WorkItem(
        number, "Title <$number>", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number", labels = labels,
        milestone = release, assignees = assignees, createdAt = created, updatedAt = updated, closedAt = closed, releaseSince = releaseSince, blockedSince = blockedSince,
    )

    private val items = listOf(
        item(1, "2026-03-12T09:00:00Z", labels = listOf("state::doing", "To-Raise"), release = "0.2", assignees = listOf("ana", "ben"), releaseSince = "2026-03-13", blockedSince = "2026-03-16", updated = "2026-03-16T10:00:00Z"),
        item(2, "2026-03-01T08:00:00Z", "2026-03-15T08:00:00Z", labels = listOf("to-raise"), release = "0.2", assignees = listOf("ana"), updated = "2026-03-17T08:00:00Z"),
        item(3, "2026-03-10T12:00:00Z", "2026-03-17T00:00:00Z", release = "0.1"),
        item(4, "2026-03-05T00:00:00Z", "2026-03-08T00:00:00Z", release = "0.1"),
        item(5, "2026-01-01T00:00:00Z", labels = listOf("state::ready", "to-raise"), release = "0.2", releaseSince = "2026-03-04", blockedSince = "2026-03-05", updated = "2026-03-17T09:00:00Z"),
    )

    init {
        store.replaceProjectCache(API, PROJECT, items, milestones)
        firstReadOn("2024-01-01")
    }

    /** The day of the first refresh of the project (storage R19), long before the periods of the tests unless they say another. */
    private fun firstReadOn(day: String) = store.saveSetting(API, PROJECT, "firstReadOn", day)

    @AfterTest
    fun close() = store.close()

    private fun page(address: String, profile: Profile = this.profile, tracker: DeliveryTracker = InMemoryTracker(emptyList()), check: (String) -> Unit) = testApplication {
        application { reportPage(listOf(Reached(profile, tracker, writing(profile, store))), store) { LocalDate.of(2026, 3, 18) } }
        check(createClient { followRedirects = false }.get(address).bodyAsText())
    }

    private fun assertParts(html: String, vararg parts: String) {
        for (part in parts) assertTrue(part in html, "$part\n$html")
    }

    /** The tables of the page under the heading that starts with [heading]. */
    private fun tableRows(html: String, heading: String) = rows(html.substringAfter("<h2>$heading").substringBefore("<h2"))

    /** What the page says under the heading [heading], up to the next one. */
    private fun section(html: String, heading: String) = visible(html.substringAfter(">$heading</h2>").substringBefore("<h2").substringBefore("</main>"))

    /** The essentials, in their card of figures: each name with its number, then its note. */
    private fun essentials(html: String) = Regex("<dt>(.*?)</dt>\\s*<dd><span class=\"figure(?: zero)?\">([^<]+)</span>(?:<span class=\"muted\">([^<]+)</span>)?</dd>", RegexOption.DOT_MATCHES_ALL)
        .findAll(html).map { listOf(visible(it.groupValues[1]), it.groupValues[2], it.groupValues[3]).filter(String::isNotEmpty).joinToString(" ") }.toList()

    /** The lines of the list under the heading [heading]. */
    private fun lines(html: String, heading: String) =
        Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringAfter("<h2>$heading</h2>").substringBefore("<h2")).map { visible(it.groupValues[1]) }.toList()

    /** weekly-report R1: the page says its project, the last refresh and the period the address asks, a sliding window by default, with its windows as a segmented row and its form; it has no form that writes. */
    @Test
    fun showsThePeriodOfTheAddress() {
        page("/report") { html ->
            assertParts(
                html, "<html lang=\"en\">", "<title>Weekly report · HERMES</title>", "<h1>Weekly report</h1>", "<a href=\"/report\" aria-current=\"page\">Report</a>",
                "<p class=\"muted\">$PROJECT on gitlab.example.org · last refresh <span class=\"mono\">", "<p class=\"muted\">From 2026-03-11 to 2026-03-18, 8 days.</p>",
                "<span class=\"segmented\" role=\"group\" aria-label=\"Sliding window\">", "<button name=\"days\" type=\"submit\" value=\"7\" aria-pressed=\"true\">7 days</button>",
                "<button name=\"days\" type=\"submit\" value=\"14\" aria-pressed=\"false\">14 days</button>", "<button name=\"days\" type=\"submit\" value=\"30\" aria-pressed=\"false\">30 days</button>",
                "<form action=\"/report\" method=\"get\">", "<input type=\"date\" name=\"since\" required=\"required\" placeholder=\"YYYY-MM-DD\" max=\"2026-03-18\">", "<input type=\"date\" name=\"until\" placeholder=\"YYYY-MM-DD\" max=\"2026-03-18\">",
            )
            assertFalse("method=\"post\"" in html)
        }
        for ((address, period) in listOf(
            "/report?days=30" to "From 2026-02-16 to 2026-03-18, 31 days.",
            // The days are bounded, and 7 when they do not read.
            "/report?days=0" to "From 2026-03-17 to 2026-03-18, 2 days.",
            "/report?days=many" to "From 2026-03-11 to 2026-03-18, 8 days.",
            "/report?since=2026-03-14" to "From 2026-03-14 to 2026-03-18, 5 days.",
            "/report?since=2026-03-05&until=2026-03-11&days=30" to "From 2026-03-05 to 2026-03-11, 7 days.",
            "/report?since=2026-03-11&until=2026-03-05" to "From 2026-03-05 to 2026-03-11, 7 days.",
            // Neither bound is after today.
            "/report?since=2026-03-20&until=2026-04-01" to "From 2026-03-18 to 2026-03-18, 1 day.",
            // A start that does not read gives the sliding window.
            "/report?since=yesterday&until=2026-03-01&days=14" to "From 2026-03-04 to 2026-03-18, 15 days.",
        )) page(address) { html -> assertParts(html, "<p class=\"muted\">$period</p>") }
        page("/report?days=30") { html -> assertParts(html, "<button name=\"days\" type=\"submit\" value=\"30\" aria-pressed=\"true\">30 days</button>") }
        // A free range fills the form and names no preset.
        page("/report?since=2026-03-05&until=2026-03-11") { html ->
            assertParts(html, "name=\"since\" required=\"required\" placeholder=\"YYYY-MM-DD\" max=\"2026-03-18\" value=\"2026-03-05\">", "name=\"until\" placeholder=\"YYYY-MM-DD\" max=\"2026-03-18\" value=\"2026-03-11\">")
            assertFalse("aria-pressed=\"true\"" in html)
        }
        page("/report") { html -> assertParts(html, " · last refresh <span class=\"mono\">") }
        LocalStore.open(createTempDirectory("report-empty").resolve("hermes.db")).use { empty ->
            testApplication {
                application { reportPage(profile, empty) { LocalDate.of(2026, 3, 18) } }
                assertParts(createClient { }.get("/report").bodyAsText(), " · never refreshed</p>", "<p class=\"empty\">No work item was created or closed in the period.</p>", "<p class=\"empty\">No ongoing release.</p>")
            }
        }
    }

    /** weekly-report R11: with one tracker the page is that of before the report of a product, byte for byte, for each kind of period. */
    @Test
    fun keepsThePageOfOneTracker() {
        store.replaceProjectCache(API, PROJECT, items + (6L..20L).map { item(it, "2026-03-14T09:00:00Z", assignees = listOf("ana")) }, milestones)
        val now = StringBuilder()
        for (address in listOf("/report", "/report?days=14", "/report?since=2026-03-05&until=2026-03-11", "/report?since=2025-01-01&until=2025-01-02")) {
            page(address) { html ->
                now.append(html.substringAfter("<main").substringBefore("</main>").replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")).append("\n==\n")
            }
        }
        val left = File("build/report-one-tracker.html").apply { writeText("$now") }
        assertEquals(ReportPageTest::class.java.getResource("/report-one-tracker.html")!!.readText(), "$now", "the page of now is in ${left.absolutePath}")
    }

    /** weekly-report R12: just after a first reading the new blockages and the release entries are "–", with one sentence that says why and from which day they are right; the period, then the one before it, come back with the days, or with the history of the tracker. */
    @Test
    fun saysWhatItDoesNotKnowYet() {
        // The snapshots of the refresh of this test are of the day of the machine, long after.
        val both = Regex("(New blockages|Release entries)")
        fun entries(html: String) = tableRows(html, "Period statistics").filter { both.matches(it.first()) }
        fun missing(html: String) = visible(html.substringAfter("days.</p>").substringBefore("</section>"))
        fun sentence(what: String, day: String, next: String, more: String = "") =
            "HERMES first read this project on $day and does not know the days of the $what before that: they are right for a period that starts on $next or later$more."
        val history = ", or once it has read the past of the work items in the tracker"
        val entriesOnly = " The release entries are right for any period once it has read the past of the work items in the tracker."
        val example = this.profile
        val label = example.dependencies!!.copy(blockedLabel = "blocked")
        val labelled = example.copy(dependencies = label)
        val declared = example.copy(dependencies = label.copy(blockedLabel = null))
        val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override val capabilities = setOf(Capability.HISTORY)
        }

        firstReadOn("2026-03-18")
        page("/report", labelled, tracker) { html ->
            assertEquals(listOf("created 1", "closed 2", "new blockages –", "release entries –"), essentials(html).take(4), html)
            assertEquals(listOf(listOf("New blockages", "–", "–", "–"), listOf("Release entries", "–", "–", "–")), entries(html))
            assertEquals(sentence("new blockages and release entries", "2026-03-18", "2026-03-19", history), missing(html))
            for (heading in listOf("New blockages (–)", "Release entries (–)")) assertEquals("Not known for this period.", section(html, heading))
            assertFalse("days old on average" in html, html)
        }
        page("/report", declared, tracker) { html -> assertEquals(sentence("new blockages and release entries", "2026-03-18", "2026-03-19") + entriesOnly, missing(html)) }
        // A tracker that gives no history: only the days bring the figures back.
        page("/report", labelled) { html -> assertEquals(sentence("new blockages and release entries", "2026-03-18", "2026-03-19"), missing(html)) }
        // The period starts on the first day known: its figures are there, those of the period before are not.
        firstReadOn("2026-03-10")
        page("/report", labelled, tracker) { html ->
            assertEquals(listOf(listOf("New blockages", "1", "–", "–"), listOf("Release entries", "1", "–", "–")), entries(html))
            assertEquals(sentence("new blockages and release entries", "2026-03-10", "2026-03-11", history), missing(html))
            assertTrue("Release entries (1)" in html && "The new blockages are 2.0 days old on average." in html, html)
        }
        firstReadOn("2026-03-02")
        page("/report", labelled, tracker) { html ->
            assertEquals(listOf(listOf("New blockages", "1", "1", "="), listOf("Release entries", "1", "1", "=")), entries(html))
            assertEquals("", missing(html))
        }
        // The history of the tracker settles the releases, and the blocked days by a label only.
        firstReadOn("2026-03-18")
        store.saveSetting(API, PROJECT, "historyReadAt", "2026-03-18T09:00:00Z")
        page("/report", labelled, tracker) { html -> assertEquals("" to listOf("1", "1"), missing(html) to entries(html).map { it[1] }) }
        page("/report", declared, tracker) { html ->
            assertEquals(listOf(listOf("New blockages", "–", "–", "–"), listOf("Release entries", "1", "1", "=")), entries(html))
            assertEquals(sentence("new blockages", "2026-03-18", "2026-03-19"), missing(html))
        }
        // Without dependencies nothing is ever blocked, and nothing is missing.
        page("/report", example.copy(dependencies = null)) { html -> assertEquals("", missing(html)) }
    }

    /** application-theme R25: the figures of a French report, those the page writes into its sentences included, have the decimal comma. */
    @Test
    fun writesTheFiguresOfAFrenchReportWithAComma() {
        useLanguage("fr")
        try {
            page("/report") { html ->
                assertParts(html, "médiane 10,2 jours", "85e centile 12,9 jours", "ont 2,0 jours en moyenne", "↑ +7,2")
                assertFalse(Regex("[0-9]\\.[0-9]+ (j\\b|jour)").containsMatchIn(html), html)
            }
        } finally {
            useLanguage("en")
        }
    }

    /** application-theme R8: a change for the worse is an outlined chip with its word, a change for the better stays a text. */
    @Test
    fun chipsAChangeForTheWorse() = page("/report") { html ->
        assertParts(html, "<td class=\"col-text\"><span class=\"chip chip-watch\">↑ +7.2, worse</span></td>", "<td class=\"col-text\">↑ +1, better</td>")
    }

    /** weekly-report R3, R4, R5, R6: the indicators against the previous period with their change, the line of the delivery time, the slices and the three distributions. */
    @Test
    fun showsTheStatisticsOfThePeriod() = page("/report") { html ->
        assertParts(html, "<caption>Against the previous period, from 2026-03-03 to 2026-03-10</caption>")
        assertEquals(
            listOf(
                listOf("Indicator", "This period", "Previous period", "Change"),
                listOf("Created", "1", "2", "↓ -1"), listOf("Closed", "2", "1", "↑ +1, better"), listOf("Net balance (created − closed)", "-1", "1", "↓ -2, better"),
                listOf("New blockages", "1", "1", "="), listOf("Release entries", "1", "1", "="), listOf("Median delivery time (days)", "10.2", "3.0", "↑ +7.2, worse"),
            ),
            tableRows(html, "Period statistics"),
        )
        assertParts(html, "<p>Delivery time of the 2 work items closed in the period: median 10.2 days, 85th percentile 12.9 days. The new blockages are 2.0 days old on average.</p>")
        assertEquals(
            listOf(listOf("Days", "Created", "Closed"), listOf("2026-03-11 to 2026-03-17", "1", "2"), listOf("2026-03-18", "0", "0")),
            tableRows(html, "Created and closed, by slice of 7 days"),
        )
        assertParts(
            html, "<progress max=\"100\" value=\"50\" aria-label=\"Created\"></progress><span class=\"bar-value\">1</span>",
            "<progress max=\"100\" value=\"100\" aria-label=\"Closed\"></progress><span class=\"bar-value\">2</span>", "<td class=\"col-main\"><span class=\"mono day\">2026-03-11</span> <span class=\"mono day\">to 2026-03-17</span></td>",
        )
        assertEquals(
            listOf(
                listOf("By state", "Work items", "Share"), listOf("closed", "2", "67 %"), listOf("state::doing", "1", "33 %"),
                listOf("By release", "Work items", "Share"), listOf("0.2", "2", "67 %"), listOf("0.1", "1", "33 %"),
                listOf("By assignee", "Work items", "Share"), listOf("ana", "2", "67 %"), listOf("ben", "1", "33 %"), listOf("unassigned", "1", "33 %"),
            ),
            tableRows(html, "Active work items (3): created or closed in the period"),
        )
        // A period with nothing: no figure to compare the delivery time with, no line under the table.
        page("/report?since=2025-01-01&until=2025-01-02") { quiet ->
            assertEquals(listOf("Median delivery time (days)", "n/a", "n/a", "n/a"), tableRows(quiet, "Period statistics").last())
            assertFalse("Delivery time of" in quiet || "old on average" in quiet)
            assertEquals("No work item was created or closed in the period.", section(quiet, "Active work items (0): created or closed in the period"))
        }
    }

    /** weekly-report R7, R8: the essentials in a card of figures, then what was created and closed, the new blockages and the release entries, 12 of each at most. */
    @Test
    fun listsWhatHappenedInThePeriod() {
        page("/report") { html ->
            assertEquals(listOf("created 1", "closed 2", "new blockage 1", "release entry 1", "delivery time (days) 11.8 85 %, over all time", "to raise 3"), essentials(html))
            assertParts(
                html, "<dt><a href=\"#to-raise\">to raise</a></dt>",
                "<li><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/1\">#1</a></span> Title &lt;1&gt; · <span class=\"mono\">2026-03-12</span> · 0.2</li>",
            )
            assertEquals(listOf("#1 Title <1> · 2026-03-12 · 0.2"), lines(html, "Created (1)"))
            assertEquals(listOf("#3 Title <3> · 2026-03-17 · 0.1", "#2 Title <2> · 2026-03-15 · 0.2"), lines(html, "Closed (2)"))
            assertEquals(listOf("#1 Title <1> · blocked since 2026-03-16"), lines(html, "New blockages (1)"))
            assertEquals(listOf("#1 Title <1> · entered 0.2 on 2026-03-13"), lines(html, "Release entries (1)"))
        }
        page("/report?since=2025-01-01&until=2025-01-02") { html ->
            assertEquals(listOf("created 0", "closed 0", "new blockages 0", "release entries 0", "delivery time (days) 11.8 85 %, over all time", "to raise 3"), essentials(html))
            for (heading in listOf("Created (0)", "Closed (0)", "New blockages (0)", "Release entries (0)")) assertEquals("None.", section(html, heading))
        }
        // 14 items of one day and no release: 12 listed, then the rest counted.
        store.replaceProjectCache(API, PROJECT, (1..14L).map { item(it, "2026-03-14T09:00:00Z") }, milestones)
        page("/report") { html ->
            val created = lines(html, "Created (14)")
            assertEquals(13, created.size)
            assertEquals("#1 Title <1> · 2026-03-14" to "and 2 others", created.first() to created.last())
            // Without a closed item with its dates, no delivery time.
            assertEquals(listOf("created 14", "closed 0", "new blockages 0", "release entries 0", "to raise 0"), essentials(html))
        }
        store.replaceProjectCache(API, PROJECT, (1..13L).map { item(it, "2026-03-14T09:00:00Z") }, milestones)
        page("/report") { html -> assertEquals("and 1 other", lines(html, "Created (13)").last()) }
    }

    /** weekly-report R9: the items that bear the flag label of the profile, the open ones first, their state and their workflow state in chips; without that key, neither the count nor the panel. */
    @Test
    fun showsTheFlaggedItems() {
        page("/report") { html ->
            assertParts(html, "<h2 id=\"to-raise\">To raise (3): the work items labelled to-raise</h2>")
            assertEquals(
                listOf(
                    listOf("Work item", "State", "Workflow state", "Release", "Last update"),
                    listOf("#5 Title <5>", "open", "ready", "0.2", "2026-03-17"), listOf("#1 Title <1>", "open", "doing", "0.2", "2026-03-16"),
                    listOf("#2 Title <2>", "closed", "", "0.2", "2026-03-17"),
                ),
                rows(html.substringAfter("<h2 id=\"to-raise\">").substringBefore("<h2")),
            )
            assertParts(html, "<td><span class=\"chip\">open</span></td>", "<td><span class=\"chip chip-done\">closed</span></td>", "<td><span class=\"chip\" title=\"state::ready\">ready</span></td>")
        }
        page("/report", profile.copy(weeklyReport = null)) { html -> assertFalse("to raise" in html || "To raise" in html) }
        store.replaceProjectCache(API, PROJECT, items.take(0), milestones)
        page("/report") { html -> assertEquals("None.", section(html, "To raise (0): the work items labelled to-raise")) }
    }

    /** application-theme R16: on a phone the statistics keep the indicator, the period and the change, and the ongoing releases their name and their risk; the slices have nothing to fold, their bars leave. */
    @Test
    fun foldsItsTables() = page("/report") { html ->
        fun columns(heading: String) = Regex("<th[^>]* class=\"([^\"]*)\"[^>]*>([^<]*)</th>").findAll(html.substringAfter("<h2>$heading").substringBefore("</thead>")).map { "${it.groupValues[2]}: ${it.groupValues[1]}" }.toList()
        assertEquals(listOf("Indicator: col-main", "This period: col-text", "Previous period: col-text fold-2", "Change: col-text"), columns("Period statistics"))
        assertEquals(listOf("Days: col-main", "Created: col-progress", "Closed: col-progress"), columns("Created and closed, by slice of 7 days"))
        assertEquals(
            listOf("Release: col-main", "Due date: col-date fold-3", "Projected end: col-date fold-2", "Cautious date (P85): col-date fold-3", "Remaining: col-number fold-3", "Risk: col-text"),
            columns("Ongoing releases"),
        )
    }

    /** weekly-report R10: the releases that are neither done nor empty, with their dates, what remains and their risk, each linked to its work items; then the days off of the example that their projected ends skip. */
    @Test
    fun showsTheOngoingReleases() {
        page("/report") { html ->
            val rows = tableRows(html, "Ongoing releases")
            assertEquals(listOf("Release", "Due date", "Projected end", "Cautious date (P85)", "Remaining", "Risk"), rows.first())
            // 0.1 is closed and 0.3 holds nothing.
            assertEquals(listOf(listOf("0.2", "2026-06-30 (in 104 days)", "2")), rows.drop(1).map { listOf(it[0], it[1], it[4]) })
            assertParts(html, "<span class=\"mono\"><a href=\"/milestones/0.2\" data-local=\"true\">0.2</a></span>", "<td class=\"col-date fold-3\"><span class=\"mono\">2026-06-30</span> (in 104 days)</td>")
            assertFalse("example profile" in html)
        }
        val first = profile.copy(example = profile)
        page("/report", first) { html ->
            assertParts(html, "<p>The projected ends skip days off that come from the example profile: the public holidays of FR, 2026-05-15. Write yours on the page &quot;Settings&quot;.</p>")
        }
        // Nothing done yet: no end is projected.
        store.replaceProjectCache(API, PROJECT, items.filter { it.closedAt == null }, milestones)
        page("/report", first) { html -> assertFalse("example profile" in html) }
        store.replaceProjectCache(API, PROJECT, items.filter { it.milestone == "0.1" }, milestones)
        page("/report", first) { html -> assertEquals("No ongoing release.", section(html, "Ongoing releases")) }
    }
}
