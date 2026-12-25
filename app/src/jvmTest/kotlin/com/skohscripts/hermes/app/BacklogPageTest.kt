package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.backlog.ChildTask
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.LastComment
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.backlog.TrackedItem
import com.skohscripts.hermes.core.forecast.monteCarloForecast
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.wip.holidays.Workdays
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.daysUntil
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class BacklogPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    /** The clock of the store, on the day of the pages: the snapshot of a refresh is the one of that day (storage R23). */
    private val clock = object : java.time.Clock() {
        var now: java.time.Instant = java.time.Instant.parse("2026-03-18T09:00:00Z")
        override fun getZone() = java.time.ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
        override fun instant() = now
    }
    private val store = LocalStore.open(createTempDirectory("backlog-test").resolve("hermes.db"), clock)

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg labels: String, title: String = "Title $number", open: Boolean = true, milestone: String? = null, assignees: List<String> = emptyList(), updated: String? = "2026-03-10T08:00:00Z", webUrl: String = "https://gitlab.example.org/$PROJECT/-/issues/$number") =
        WorkItem(number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, webUrl, labels = labels.toList(), milestone = milestone, assignees = assignees, updatedAt = updated)

    private fun cache(vararg items: WorkItem) {
        store.replaceProjectCache(API, PROJECT, items.toList(), emptyList())
    }

    /** Links of the project that name these work items (links R1), two requests sharing the first one. */
    private fun linked(vararg numbers: Long) {
        val links = listOf(RequestLink(request = 500, workItems = numbers.toList()), RequestLink(request = 501, workItems = numbers.take(1)))
        store.saveSetting(API, PROJECT, "links", Json.encodeToString(links))
    }

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application { backlogPage(profile, store, Notice()) { LocalDate.parse("2026-03-18") } }
        check(createClient { followRedirects = false })
    }

    private fun numbers(html: String) = rows(html).mapNotNull { it.getOrNull(1)?.takeIf { cell -> cell.startsWith("#") } }

    /** The dashboard of a version on a page, from its section to the panels that follow it; empty without one. */
    private fun dashboard(html: String) = html.substringAfter("<section class=\"dashboard\">", "").substringBefore("<details class=\"fold\">")

    /** The figures of a dashboard, "name: value", followed by the note in parentheses, or in brackets when it is a chip. */
    private fun dashboardFigures(section: String) =
        Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure[^\"]*\">([^<]+)</span>(?:<span class=\"(muted|chip chip-watch)\">([^<]+)</span>)?</dd>").findAll(section).map {
            val (name, value, kind, note) = it.destructured
            "$name: $value" + when (kind) {
                "" -> ""
                "muted" -> " ($note)"
                else -> " [$note]"
            }
        }.toList()

    /**
     * forecast R31, R32: the dashboard draws the snapshots of the refreshes, and says the effort that remains by the costs of the
     * states, what the costs rest on and, once the history of the tracker was read, the scope growth and the end with its margin.
     */
    @Test
    fun showsWhatTheRefreshesRecorded() = pages { client ->
        fun of(number: Long, state: String?, entered: String, since: String? = null, created: String? = "2026-02-02T09:00:00Z", closed: String? = null) =
            item(number, *listOfNotNull(state).toTypedArray(), open = closed == null, milestone = "0.2")
                .copy(createdAt = created, closedAt = closed, releaseSince = entered, stateSince = since)
        val milestone = Milestone(2, "0.2", true, "2026-03-02", "2026-04-15", "")
        val third = of(3, "state::ready", "2026-03-02", since = "2026-03-10", created = null)
        // A first refresh, eight days before: one item delivered and two open, one of them without creation date.
        clock.now = java.time.Instant.parse("2026-03-10T09:00:00Z")
        store.replaceProjectCache(API, PROJECT, listOf(of(1, null, "2026-03-01", closed = "2026-03-09T10:00:00Z"), of(2, "state::doing", "2026-03-01"), third), listOf(milestone))
        // The refresh of the day: a second item delivered, a fourth one entered after the start, and three stays in "doing" recorded.
        clock.now = java.time.Instant.parse("2026-03-18T09:00:00Z")
        val items = listOf(
            of(1, null, "2026-03-01", closed = "2026-03-09T10:00:00Z"), of(2, null, "2026-03-01", closed = "2026-03-11T10:00:00Z"), third,
            of(4, "state::doing", "2026-03-10", since = "2026-03-16"),
        )
        val stays = mapOf(1L to 2, 2L to 4, 3L to 9)
        store.replaceProjectCache(API, PROJECT, items, listOf(milestone)) { _, item, _ -> TrackedItem(item, stays[item.number]?.let { StateDuration("state::doing", it) }) }

        // "ready" costs the age of its open item, 8; "doing" the median of its stays, 4; the two other states their mean, 6: the item in
        // "doing" weighs 16 of 24. 2 items done in 12 weeks: 1.67 at 0.17 a week is 50 working days, and 67 with a third more.
        val today = kotlinx.datetime.LocalDate(2026, 3, 18)
        val holidays = Workdays.holidaysFor(today, "FR", "2026-05-15")
        val due = kotlinx.datetime.LocalDate(2026, 4, 15)
        val end = Workdays.addBusinessDays(today, 50, holidays)
        suspend fun section() = dashboard(client.get("/work-items?milestone=0.2").bodyAsText())
        // The history was never read: the end alone, although an item entered the release after its start.
        val before = section()
        assertFalse("cope growth" in before || "scope margin" in before, before)
        assertTrue("projected end: $end [+${due.daysUntil(end)} d]" in dashboardFigures(before), before)

        store.saveSetting(API, PROJECT, "historyReadAt", "2026-03-18T09:00:00Z")
        val section = section()
        for (part in listOf(
            "<p>Remaining effort: an open work item weighs the share of the workflow still ahead of it, each state costing the median of its recorded durations " +
                "from 3 of them, else the median age of its open work items, else the mean of the other states.</p>",
            "<p>Scope growth: 33 %, the work items that entered a release after its start over those that were there. The ends &quot;with scope margin&quot; count it.</p>",
            // The item without creation date is in the snapshots, and in no rebuilt point.
            "role=\"img\" aria-label=\"Burn-up of 0.2: scope 4, delivered 2 on 2026-03-18\"",
        )) assertTrue(part in section, "$part\n$section")
        assertEquals(listOf("work items remaining: 2 (≈ 1.7 units)", "projected end: $end [+${due.daysUntil(end)} d]"), dashboardFigures(section).subList(1, 3))
        assertTrue("<p>Projected end with scope margin: ${Workdays.addBusinessDays(today, 67, holidays)}.</p>" in section, section)
    }

    /**
     * forecast R17: the inventory filtered on a release shows its dashboard: the figures of the readiness, the open items by state,
     * the burn-up and the go/no-go, whatever the other filters; a title that names no release shows none.
     */
    @Test
    fun showsTheDashboardOfAVersion() = pages { client ->
        fun dated(item: WorkItem, created: String, closed: String? = null) = item.copy(createdAt = "${created}T09:00:00Z", closedAt = closed?.let { "${it}T17:00:00Z" })
        val items = listOf(
            dated(item(1, open = false, milestone = "0.2"), "2026-01-05", "2026-03-02"),
            dated(item(2, open = false, milestone = "0.2"), "2026-01-05", "2026-03-09"),
            dated(item(3, "state::review", milestone = "0.2"), "2026-02-02"),
            dated(item(4, "state::doing", "scope::must-have", milestone = "0.2").copy(description = "## Blocked by\n\n#9\n"), "2026-02-02"),
            dated(item(5, milestone = "0.2"), "2026-03-16"),
            dated(item(9), "2026-01-05"),
        )
        val milestone = Milestone(2, "0.2", true, "2026-03-02", "2026-04-15", "Second <b>release</b>", "https://gitlab.example.org/$PROJECT/-/milestones/2")
        store.replaceProjectCache(API, PROJECT, items, listOf(milestone, Milestone(3, "0.3", true)))
        val today = kotlinx.datetime.LocalDate(2026, 3, 18)
        // 2 items done in the last 12 weeks; 2 remain, one without state and one in the second of four states, 1.75 together:
        // 52.5 working days, the half going to the even number, the holidays of the profile skipped.
        val holidays = Workdays.holidaysFor(today, "FR", "2026-05-15")
        val due = kotlinx.datetime.LocalDate(2026, 4, 15)
        val end = Workdays.addBusinessDays(today, 52, holidays)
        fun after(weeks: Int) = Workdays.addBusinessDays(today, weeks * 5, holidays)
        // The trials that end by the due date are those of the weeks that do: 3 of them, Easter Monday pushing the 4th a day too far.
        val inTime = (0..8).last { after(it) <= due }
        val forecast = monteCarloForecast(listOf(0, 1, 1) + List(23) { 0 }, 1.75, within = inTime)
        val cautious = after(forecast.p85!!)

        val html = client.get("/work-items?milestone=0.2").bodyAsText()
        val section = dashboard(html)
        val flat = section.replace(Regex(">\\s+<"), "><")
        for (part in listOf(
            "<h2>Version 0.2</h2>", "<p>Second &lt;b&gt;release&lt;/b&gt;</p>",
            // Under the title: the risk, the dates of the milestone and the way to the tracker.
            "<p class=\"muted\"><span class=\"chip chip-watch\">at risk</span> · starts on <span class=\"mono\">2026-03-02</span> · due on <span class=\"mono\">2026-04-15</span> (in 28 days) · " +
                "<a href=\"https://gitlab.example.org/$PROJECT/-/milestones/2\">Open in the tracker</a></p>",
            "<section class=\"card\" aria-label=\"Figures of 0.2\"><dl class=\"figures\">", "<span class=\"figure figure-day\">$end</span>",
            // Under the figures: the dates of the trials, then what the figures rest on.
            "</dl><div class=\"method muted\"><p>Chance to be done by a date: 50 % <span class=\"mono\">${after(forecast.p50!!)}</span> · 85 % <span class=\"mono\">$cautious</span> · " +
                "95 % <span class=\"mono\">${after(forecast.p95!!)}</span></p><p>Team throughput: 0.17 work items a week, over the last 12 weeks.</p>",
            "<p>Remaining effort: an open work item weighs the share of the workflow still ahead of it, every state costing the same, for want of recorded durations.</p>",
            "<p>Chances and cautious date: 10000 trials with the seed 1234, drawn from the last 26 weeks, 2 of them with work done. Under 4 such weeks, they are not to be trusted.</p></div></section>",
        )) assertTrue(part in flat, "$part\n$flat")
        assertEquals(3, inTime)
        assertEquals(
            listOf(
                "progress: 60 % (3 of 5 done)", "work items remaining: 2 (≈ 1.8 units)", "projected end: $end [+${due.daysUntil(end)} d]",
                "cautious date (P85): $cautious [+${due.daysUntil(cautious)} d]", "chance to be done by 2026-04-15: ${forecast.chance} %",
            ),
            dashboardFigures(section),
        )
        assertFalse("<caption>Figures" in section || "Cautious dates:" in section, section)
        for (part in listOf(
            "<h3>Open work items by state</h3>", "<progress max=\"3\" value=\"1\" aria-label=\"Share\"></progress> 33 %",
            "<h3>Burn-up</h3>", "role=\"img\" aria-label=\"Burn-up of 0.2: scope 5, delivered 2 on 2026-03-18\"", "<polyline points=\"",
            "Thin line: the scope, 5 on 2026-03-18. Thick line: what is delivered, 2. Dashed line: the projection, to $end. Dotted lines: ",
            "P85 $cautious. Vertical dashed line: the due date, 2026-04-15.</p>",
            "<h3>Go / no-go</h3>", "<p><span class=\"chip chip-error\">NO GO</span></p>",
            "<li>no: every work item of the version is closed (3 still open)</li>", "<li>no: every must-have work item is closed (#4)</li>",
            "<li>no: no open work item is blocked (#4)</li>", "<li>no: the open work items are in a near-final state (2 upstream)</li>",
            "<li>ok: the version has a due date (2026-04-15)</li>", "<li>no: no projected slip (projected end ${due.daysUntil(end)} days after the due date)</li>",
        )) assertTrue(part in section, "$part\n$section")
        assertEquals(listOf(listOf("State", "Open", "Share"), listOf("state::doing", "1", "33 %"), listOf("state::review (near-final)", "1", "33 %")), rows(section))
        // The figures are those of the whole release, whatever else is filtered; the inventory under them is filtered.
        val closed = client.get("/work-items?milestone=0.2&state=closed").bodyAsText()
        assertEquals(dashboardFigures(section), dashboardFigures(dashboard(closed)))
        assertEquals(listOf("#1", "#2"), numbers(closed))

        // A release without work item: nothing to project or to draw, and nothing fails but the due date.
        val empty = dashboard(client.get("/work-items?milestone=0.3").bodyAsText())
        for (part in listOf(
            "<h2>Version 0.3</h2>", "<p class=\"muted\"><span class=\"chip\">empty</span> · no due date</p>",
            "<p class=\"empty\">No open work item has a workflow state.</p>", "<p class=\"empty\">No work item of this version has a creation date: no burn-up.</p>",
            "<li>ok: every work item of the version is closed</li>", "<li>no: the version has a due date</li>", "<li>ok: no projected slip</li>",
        )) assertTrue(part in empty, "$part\n$empty")
        assertEquals(listOf("progress: 0 % (0 of 0 done)", "work items remaining: 0", "projected end: –", "cautious date (P85): –"), dashboardFigures(empty))
        assertFalse("<svg" in empty || "Open in the tracker" in empty || "Chance to be done" in empty, empty)
        // No dashboard without a release in the filter, nor for a title that names none.
        for (address in listOf("/work-items", "/work-items?state=open", "/work-items?milestone=9.9")) assertEquals("", dashboard(client.get(address).bodyAsText()), address)
    }

    /** forecast R24: the panel "Team flow" gives the cadence, the delivery time, the bottlenecks and the stuck work items, rated against the delivery time. */
    @Test
    fun showsTheTeamFlow() = pages { client ->
        fun dated(item: WorkItem, created: String, closed: String? = null) = item.copy(createdAt = created, closedAt = closed)
        cache(
            dated(item(1, open = false), "2026-01-05T09:00:00Z", "2026-01-07T21:00:00Z"), dated(item(2, open = false), "2026-01-05T09:00:00Z", "2026-01-19T09:00:00Z"),
            dated(item(3, "state::doing", milestone = "0.2"), "2026-02-25T10:00:00Z"), dated(item(4, "state::ready"), "2026-03-17T10:00:00Z"),
            dated(item(5, "state::review"), "2026-01-10T10:00:00Z"), dated(item(6), "2026-01-10T10:00:00Z"),
        )
        fun panel(address: String) = runBlocking { client.get(address).bodyAsText() }.substringAfter("<details class=\"fold\">").substringBefore("</details>")
        val flow = panel("/work-items")
        for (part in listOf(
            "<summary>Team flow <span class=\"muted\">throughput, delivery time, where the work waits</span></summary>", "<p>Team throughput: 0.17 work items a week, over the last 12 weeks.</p>",
            "<p>Delivery time: 85 % of the closed work items were delivered within 12.3 days (median 8.2 days, over 2 work items).</p>",
            "<p>Bottlenecks: no open work item listed below has the day it entered its state, tracking has not started yet.</p>",
            "<p>Stuck work items: 1 beyond the 85th percentile of the delivery time (12.3 d), 0 beyond its median (8.2 d), 1 within bounds.</p>",
            "<caption>Stuck work items: the open work items upstream, by days since they entered their state, or since their creation when that day is not known</caption>",
            "<td><a href=\"https://gitlab.example.org/$PROJECT/-/issues/3\">#3</a> Title 3</td>",
        )) assertTrue(part in flow, "$part\n$flow")
        assertEquals(
            listOf(
                listOf("Work item", "State", "Milestone", "Age", "Level"),
                listOf("#3 Title 3", "state::doing", "0.2", "21 d", "beyond the 85th percentile"), listOf("#4 Title 4", "state::ready", "", "1 d", "within bounds"),
            ),
            rows(flow),
        )
        // The delivery time and the stuck items are those of the whole cache, whatever is filtered.
        assertEquals(flow, panel("/work-items?state=closed"))

        // With the days the cache recorded: the bottlenecks of the listed items, and the ages from the entry in the state.
        cache(
            dated(item(1, open = false), "2026-01-05T09:00:00Z", "2026-01-07T21:00:00Z"), dated(item(2, open = false), "2026-01-05T09:00:00Z", "2026-01-19T09:00:00Z"),
            dated(item(3, "state::doing", milestone = "0.2"), "2026-02-25T10:00:00Z").copy(stateSince = "2026-03-11"), dated(item(4, "state::doing"), "2026-03-01T10:00:00Z").copy(stateSince = "2026-03-15"),
            dated(item(5, "state::review"), "2026-01-10T10:00:00Z").copy(stateSince = "2026-02-16"),
        )
        assertEquals(
            listOf(
                listOf("State", "Open", "Median age", "Oldest age", "Oldest work item"),
                listOf("state::doing", "2", "5.0 d", "7 d", "#3 Title 3"), listOf("state::review (near-final) · bottleneck", "1", "30.0 d", "30 d", "#5 Title 5"),
                listOf("Work item", "State", "Milestone", "Age", "Level"), listOf("#3 Title 3", "state::doing", "0.2", "7 d", "within bounds"), listOf("#4 Title 4", "state::doing", "", "3 d", "within bounds"),
            ),
            rows(panel("/work-items")),
        )
        assertEquals(listOf("state::doing · bottleneck", "1", "7.0 d", "7 d", "#3 Title 3"), rows(panel("/work-items?milestone=0.2"))[1])

        // No closed dated item: no delivery time, and no threshold to rate against.
        cache(dated(item(3, "state::doing"), "2026-02-25T10:00:00Z"), dated(item(5, "state::review"), "2026-01-10T10:00:00Z"))
        val undated = panel("/work-items")
        assertTrue("<p>Stuck work items: 0 beyond the 85th percentile of the delivery time, 0 beyond its median, 1 within bounds.</p>" in undated, undated)
        assertFalse("Delivery time:" in undated, undated)
        cache(dated(item(5, "state::review"), "2026-01-10T10:00:00Z"))
        assertTrue("<p>Stuck work items: no open work item is in an upstream state.</p>" in panel("/work-items"))
    }

    /** forecast R24: without the `dependencies` of the profile the panel has the cadence and the delivery time only. */
    @Test
    fun showsTheTeamFlowWithoutWorkflow() = pages(example.copy(dependencies = null, workQueues = null)) { client ->
        cache(item(1, open = false).copy(createdAt = "2026-01-05T09:00:00Z", closedAt = "2026-01-07T21:00:00Z"), item(3, "state::doing").copy(createdAt = "2026-02-25T10:00:00Z"))
        val flow = client.get("/work-items").bodyAsText().substringAfter("<details class=\"fold\">").substringBefore("</details>")
        for (part in listOf("<summary>Team flow <span class=\"muted\">throughput, delivery time, where the work waits</span></summary>", "<p>Team throughput: 0.08 work items a week", "within 2.5 days (median 2.5 days, over 1 work item).</p>")) assertTrue(part in flow, "$part\n$flow")
        assertFalse("Bottlenecks" in flow || "Stuck" in flow || "<table" in flow, flow)
    }

    /** forecast R17: without the `dependencies` of the profile no state is read and no go/no-go is shown. */
    @Test
    fun showsTheDashboardWithoutWorkflow() = pages(example.copy(dependencies = null, workQueues = null)) { client ->
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "state::doing", milestone = "0.2").copy(createdAt = "2026-03-02T09:00:00Z")), emptyList())
        val section = dashboard(client.get("/work-items?milestone=0.2").bodyAsText())
        for (part in listOf("<h2>Version 0.2</h2>", "<p class=\"empty\">No open work item has a workflow state.</p>", "<svg", "<p>Team throughput: undetermined")) assertTrue(part in section, "$part\n$section")
        // Items remain and nothing says when they end: the dash of the projected end says why.
        assertEquals(listOf("progress: 0 % (0 of 1 done)", "work item remaining: 1", "projected end: – (undetermined)", "cautious date (P85): –"), dashboardFigures(section))
        assertFalse("Go / no-go" in section || "Open in the tracker" in section, section)
    }

    /** backlog R1: the page shows the cached work items with its header and the refresh line; an empty cache asks for a refresh. */
    @Test
    fun showsTheCachedWorkItems() = pages { client ->
        val empty = client.get("/work-items")
        assertEquals(HttpStatusCode.OK, empty.status)
        val nothing = empty.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>Work items · HERMES</title>", "name=\"viewport\"", "<h1>Work items</h1>",
            "<p class=\"muted\">example-group/example-project on gitlab.example.org · never refreshed</p>",
            "<form action=\"/refresh?back=%2Fwork-items\" method=\"post\"><button type=\"submit\" class=\"button-text\">Refresh</button></form>", "<p>The cache holds no work item: refresh the backlog.</p>",
            "<a href=\"/work-items\" aria-current=\"page\">Work items</a>", "<a href=\"/to-do\">To do</a>",
        )) assertTrue(part in nothing, part)
        for (absent in listOf("<table", "action=\"/work-items\"", "work-items.csv", "<details", "class=\"figures\"")) assertFalse(absent in nothing, absent)
        fun cached(html: String) = Regex("<dt>in the cache</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span>").find(html)?.groupValues?.get(1)

        cache(item(1))
        assertEquals("1", cached(client.get("/work-items").bodyAsText()))
        cache(item(2, open = false), item(1), item(3))
        val html = client.get("/work-items").bodyAsText()
        assertEquals("3", cached(html), html)
        assertEquals(listOf("#1", "#2", "#3"), numbers(html))
        assertTrue("<caption>Work items of example-group/example-project</caption>" in html, html)
        assertTrue(Regex(" · last refresh <span class=\"mono\">\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}</span></p>").containsMatchIn(html), html)
    }

    /** backlog R2: the address filters by state, milestone, label and type, together; the form lists what the cache carries, and each active filter can be removed. */
    @Test
    fun filtersByTheAddress() = pages { client ->
        cache(
            item(1, "bug", "theme:core", milestone = "1.0"),
            item(2, "bug", open = false, milestone = "1.0"),
            item(3, "theme:core", milestone = "Next & <later>"),
            item(4),
        )
        suspend fun shown(query: String) = numbers(client.get("/work-items$query").bodyAsText())
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown(""))
        assertEquals(listOf("#1", "#3", "#4"), shown("?state=open"))
        assertEquals(listOf("#2"), shown("?state=closed"))
        assertEquals(listOf("#1", "#2"), shown("?milestone=1.0"))
        assertEquals(listOf("#3"), shown("?milestone=Next+%26+%3Clater%3E"))
        assertEquals(listOf("#1", "#3"), shown("?label=theme:core"))
        assertEquals(listOf("#1"), shown("?state=open&milestone=1.0&label=bug"))
        // The type, by the links of the project: they name #2, #3 and an item that the cache does not hold.
        linked(2, 3, 9)
        assertEquals(listOf("#2", "#3"), shown("?type=tracked"))
        assertEquals(listOf("#1", "#4"), shown("?type=development"))
        assertEquals(listOf("#3"), shown("?state=open&type=tracked"))
        // The search: a part of the title, or the whole number; it combines with the other filters.
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown("?search=TITLE"))
        assertEquals(listOf("#3"), shown("?search=%233"))
        assertEquals(listOf("#3"), shown("?search=+title+3+"))
        assertEquals(listOf("#1", "#3", "#4"), shown("?state=open&search=title"))
        assertEquals(emptyList(), shown("?search=nothing"))
        // Ignored: an empty value, another state, another parameter.
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown("?state=&milestone=&label=&type=dev&search=+"))
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown("?state=opened"))

        val html = client.get("/work-items?state=open&milestone=1.0").bodyAsText()
        assertTrue("<form action=\"/work-items\" method=\"get\" class=\"filters\">" in html, html)
        // The state is a segmented row of the theme: each segment sends its state with the other filters, and counts what it would list.
        fun segments(page: String) = Regex("<button name=\"state\" type=\"submit\" value=\"([^\"]*)\" aria-pressed=\"(true|false)\">([^<]+) <span class=\"mono\">(\\d+)</span></button>")
            .findAll(page).map { it.groupValues.drop(1) }.toList()
        assertTrue("<div class=\"segmented\" role=\"group\" aria-label=\"State\">" in html, html)
        assertEquals(listOf(listOf("", "false", "All", "2"), listOf("open", "true", "Open", "1"), listOf("closed", "false", "Closed", "1")), segments(html))
        assertEquals(listOf(listOf("", "true", "All", "4"), listOf("open", "false", "Open", "3"), listOf("closed", "false", "Closed", "1")), segments(client.get("/work-items").bodyAsText()))
        // The search field holds the text of the address, which the counts of the row, the active filters and the export follow.
        val searched = client.get("/work-items?state=open&search=title+1").bodyAsText()
        assertTrue("<input type=\"search\" name=\"search\" value=\"title 1\" placeholder=\"Number or title\" aria-label=\"Search by number or title\">" in searched, searched)
        assertEquals(listOf(listOf("", "false", "All", "1"), listOf("open", "true", "Open", "1"), listOf("closed", "false", "Closed", "0")), segments(searched))
        assertTrue("<a href=\"/work-items?state=open\">Search: title 1</a>" in searched, searched)
        assertTrue("<a href=\"/work-items.csv?state=open&amp;search=title+1\" class=\"button button-secondary\">Export as CSV</a>" in searched, searched)
        assertTrue("<input type=\"search\" name=\"search\" value=\"\" placeholder=" in html, html)
        // The Enter key in the search sends the first submit button of the form: a hidden one, with the state of the address.
        val form = html.substringAfter("<form action=\"/work-items\" method=\"get\" class=\"filters\">")
        assertTrue(form.trimStart().startsWith("<button name=\"state\" type=\"submit\" hidden=\"hidden\" value=\"open\"></button>"), form.take(200))
        // "Filter" keeps the state of the row.
        assertTrue("<button name=\"state\" type=\"submit\" value=\"open\">Filter</button>" in html, html)
        fun options(name: String) = Regex("<option value=\"([^\"]*)\"( selected=\"selected\")?>").findAll(html.substringAfter("<select name=\"$name\">").substringBefore("</select>"))
            .map { it.groupValues[1] + if (it.groupValues[2].isEmpty()) "" else "*" }.toList()
        assertEquals(listOf("", "1.0*", "Next &amp; &lt;later&gt;"), options("milestone"))
        assertEquals(listOf("", "bug", "theme:core"), options("label"))
        assertEquals(listOf("", "development", "tracked"), options("type"))
        assertTrue(Regex("<label>Milestone\\s").containsMatchIn(html) && Regex("<label>Label\\s").containsMatchIn(html), html)
        assertFalse("<select name=\"state\">" in html)
        assertTrue(Regex("<label>Type\\s").containsMatchIn(html), html)
        val typed = client.get("/work-items?state=open&type=tracked").bodyAsText()
        assertTrue("<a href=\"/work-items?state=open\">Type: tracked request</a>" in typed, typed)
        assertTrue("<option value=\"tracked\" selected=\"selected\">tracked request</option>" in typed, typed)
        assertTrue("<a href=\"/work-items?milestone=1.0\">State: open</a>" in html, html)
        assertTrue("<a href=\"/work-items?state=open\">Milestone: 1.0</a>" in html, html)
        assertTrue("<a href=\"/work-items\">Clear all</a>" in html, html)
        assertFalse("Clear all" in client.get("/work-items").bodyAsText())
        assertTrue("<a href=\"/work-items?state=closed\">Label: theme:core</a>" in client.get("/work-items?state=closed&label=theme:core").bodyAsText())

        // A filter that nothing passes: the message, and the filter still shown to be removed.
        val none = client.get("/work-items?milestone=2.0").bodyAsText()
        assertTrue("<p class=\"empty\">No work item passes these filters.</p>" in none, none)
        assertTrue("<a href=\"/work-items\">Milestone: 2.0</a>" in none, none)
        assertFalse("<table" in none)
        assertFalse("Backlog hygiene" in none)
    }

    /** backlog R3: the card of figures counts the cache, then the filtered list by state and by type; the line above the table counts the list. */
    @Test
    fun countsTheFilteredList() = pages { client ->
        cache(item(1, milestone = "1.0"), item(2, open = false, milestone = "1.0"), item(3, open = false, milestone = "1.0"), item(4))
        linked(2)
        fun figures(html: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">(\\d+)</span>(?:<span class=\"muted\">([^<]+)</span>)?</dd>").findAll(html.substringAfter("aria-label=\"Figures\">").substringBefore("</section>")).map {
            it.groupValues[1] + " " + it.groupValues[2] + it.groupValues[3].let { note -> if (note.isEmpty()) "" else " ($note)" }
        }.toList()
        val all = client.get("/work-items").bodyAsText()
        assertTrue("<section class=\"card\" aria-label=\"Figures\">" in all, all)
        assertEquals(listOf("in the cache 4", "open 2", "closed 2", "developments 3", "tracked request 1 (25 %)"), figures(all))
        assertTrue("<p class=\"muted\">4 work items · Completeness counts" in all, all)
        val filtered = client.get("/work-items?milestone=1.0").bodyAsText()
        assertEquals(listOf("in the cache 4", "open 1", "closed 2", "developments 2", "tracked request 1 (33 %)"), figures(filtered))
        assertTrue("<p class=\"muted\">3 work items · " in filtered, filtered)
        val one = client.get("/work-items?milestone=1.0&state=open").bodyAsText()
        assertEquals(listOf("in the cache 4", "open 1", "closed 0", "development 1", "tracked requests 0 (0 %)"), figures(one))
        assertTrue("<p class=\"muted\">1 work item · " in one, one)
    }

    /** backlog R18: a work item that a link of the project names is a tracked request, any other a development; links that cannot be read name none. */
    @Test
    fun tellsTrackedRequestsFromTheLinks() = pages { client ->
        cache(item(1), item(2), item(3, open = false))
        suspend fun types() = rows(client.get("/work-items").bodyAsText()).drop(1).associate { it[1] to it[4] }
        assertEquals(mapOf("#1" to "development", "#2" to "development", "#3" to "development"), types())
        linked(3, 1, 7)
        assertEquals(mapOf("#1" to "tracked request", "#2" to "development", "#3" to "tracked request"), types())
        // The links of another project say nothing of this one.
        store.saveSetting(API, PROJECT, "links", "[]")
        store.saveSetting(API, "another-group/another-project", "links", Json.encodeToString(listOf(RequestLink(request = 500, workItems = listOf(2)))))
        assertEquals(mapOf("#1" to "development", "#2" to "development", "#3" to "development"), types())
        store.saveSetting(API, PROJECT, "links", "not a list")
        assertEquals(mapOf("#1" to "development", "#2" to "development", "#3" to "development"), types())
        assertEquals(HttpStatusCode.OK, client.get("/work-items?type=tracked").status)
    }

    /** backlog R4, R5: one row per item, by number, with its columns: the state, the labels and the completeness as chips, the numbers and the days in the monospace. */
    @Test
    fun listsEachWorkItemInARow() {
        cache(
            item(2, "state::doing", "theme:core", "bug", title = "<b>Bold</b> & co", milestone = "1.0", assignees = listOf("ana", "ben")),
            item(1, open = false, updated = null, webUrl = "javascript:alert(1)"),
            item(3, "state::Ready", "state::doing", milestone = "1.0"),
        )
        linked(2)
        pages { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(
                listOf(
                    listOf("", "Item", "Title", "State", "Type", "Milestone", "Assignees", "Labels", "Completeness", "Updated", "Edit"),
                    listOf("", "#1", "Title 1", "closed", "development", "", "", "", "0/4 no workflow state, no theme, no milestone, no assignee", "", ""),
                    listOf("", "#2", "<b>Bold</b> & co", "open", "tracked request", "1.0", "ana, ben", "state::doing theme:core bug", "4/4", "2026-03-10", "Edit"),
                    listOf("", "#3", "Title 3", "open", "development", "1.0", "", "state::Ready state::doing", "2/4 no theme, no assignee", "2026-03-10", "Edit"),
                ),
                rows(html),
            )
            assertTrue("<th scope=\"col\" class=\"col-key\">Item</th>" in html, html)
            // The link of a row shows the word of its column, and says its work item to who hears it.
            assertTrue("<a href=\"/work-items/2/edit\" aria-label=\"Edit #2\">Edit</a>" in html, html)
            assertTrue("<td class=\"col-key\"><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\">#2</a></span></td>" in html, html)
            assertTrue("<td class=\"col-key\"><span class=\"mono\">#1</span></td>" in html, html)
            // Green says closed, an outline says incomplete, and the word or the figure is always there.
            for (part in listOf(
                "<td class=\"col-state fold-2\"><span class=\"chip chip-done\">closed</span></td>", "<td class=\"col-state fold-2\"><span class=\"chip\">open</span></td>",
                // A label is cut at the width of a chip: its title says it whole.
                "<td class=\"col-labels fold-5\"><span class=\"chips\"><span class=\"chip chip-label\" title=\"state::doing\"><span class=\"scope\">state::</span>doing</span>" +
                    "<span class=\"chip chip-label kind kind-1\" title=\"theme:core\"><span class=\"scope\">theme:</span>core</span><span class=\"chip chip-label\" title=\"bug\">bug</span></span></td>",
                "<td class=\"col-text fold-3\"><span class=\"chip\">4/4</span></td>", "<span class=\"chip chip-short\">2/4</span><br><span class=\"sub\">no theme, no assignee</span>",
                "<td class=\"col-key fold-3\"><span class=\"mono\">1.0</span></td>", "<td class=\"col-date fold-4\"><span class=\"mono\">2026-03-10</span></td>",
            )) assertTrue(part in html, part)
            assertFalse("javascript:" in html)
            assertTrue("&lt;b&gt;Bold&lt;/b&gt; &amp; co" in html)
            assertTrue(" · Completeness counts one point for each of: workflow state, theme, milestone, assignee.</p>" in html, html)
        }
        // A profile that cannot tell a state or a theme does not count them.
        pages(example.copy(dependencies = null)) { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(listOf("0/2 no milestone, no assignee", "2/2", "1/2 no assignee"), rows(html).drop(1).map { it[8] })
            assertTrue(" · Completeness counts one point for each of: milestone, assignee.</p>" in html, html)
        }
    }

    /** backlog R20: a child follows its parent with its mark and its caption, a parent says how many children it lists, tasks come under their item without a box, and the last comment is under the title. */
    @Test
    fun listsChildrenUnderTheirParent() = pages { client ->
        cache(item(1, milestone = "1.0"), item(2), item(3, milestone = "1.0", webUrl = "javascript:alert(1)"), item(4, milestone = "1.0"))
        fun keep(hierarchy: Hierarchy) = store.saveSetting(API, PROJECT, "hierarchy", Json.encodeToString(hierarchy))
        keep(
            Hierarchy(
                parents = mapOf(1L to 3L, 4L to 3L, 2L to 1L),
                tasks = mapOf(1L to listOf(ChildTask(40, "A <task>", true, "https://gitlab.example.org/$PROJECT/-/work_items/40"), ChildTask(41, "Done", false))),
                lastComments = mapOf(1L to LastComment("Ana Example", "2026-03-02", "Looks <fine>."), 2L to LastComment("", "", "Unsigned"), 4L to LastComment("ben", "", "No day")),
                read = 6,
            ),
        )
        val html = client.get("/work-items").bodyAsText()
        val table = rows(html.substringAfter("<form action=\"/work-items/bulk"))
        // The tasks of an item come right after it, before its children of the backlog. The mark ends with a no-break space.
        assertEquals(listOf("#3", "↳\u00A0 #1", "↳\u00A0 #40", "↳\u00A0 #41", "↳\u00A0 #2", "↳\u00A0 #4"), table.drop(1).map { it[1] })
        assertEquals(
            listOf(
                "Title 3 2 children",
                "Title 1 child of #3 1 child Last comment (Ana Example, 2026-03-02): Looks <fine>.",
                "A <task> task of #1",
                "Done task of #1",
                "Title 2 child of #1 Last comment: Unsigned",
                "Title 4 child of #3 Last comment (ben): No day",
            ),
            table.drop(1).map { it[2] },
        )
        assertEquals(listOf("open", "closed"), table.filter { it[1] == "↳\u00A0 #40" || it[1] == "↳\u00A0 #41" }.map { it[3] })
        // A task has no box and no edit link; its number and its parent link where they have an address.
        assertEquals(4, Regex("<input type=\"checkbox\" name=\"item\"").findAll(html).count())
        assertTrue("<td class=\"col-key\"><span aria-hidden=\"true\">↳\u00A0</span><span class=\"mono\"><a href=\"https://gitlab.example.org/$PROJECT/-/work_items/40\">#40</a></span></td>" in html, html)
        assertTrue("<td class=\"col-key\"><span aria-hidden=\"true\">↳\u00A0</span><span class=\"mono\">#41</span></td>" in html, html)
        assertTrue("<br><span class=\"sub\">child of <a href=\"https://gitlab.example.org/$PROJECT/-/issues/1\">#1</a></span>" in html, html)
        assertTrue("<span class=\"sub\">child of #3</span>" in html, html)
        assertTrue("A &lt;task&gt;" in html && "Looks &lt;fine&gt;." in html, html)
        assertFalse("javascript:" in html)
        assertTrue("<p>Hierarchy at the last refresh: 6 work items read, 3 listed under their parent, 2 tasks.</p>" in html, html)

        // A filter that leaves the parent out: its children keep their place and are no children here.
        val filtered = rows(client.get("/work-items?milestone=1.0").bodyAsText().substringAfter("<form action=\"/work-items/bulk"))
        assertEquals(listOf("#3", "↳\u00A0 #1", "↳\u00A0 #40", "↳\u00A0 #41", "↳\u00A0 #4"), filtered.drop(1).map { it[1] })
        keep(Hierarchy(parents = mapOf(2L to 1L, 4L to 2L), read = 4))
        val without = rows(client.get("/work-items?state=open&label=").bodyAsText().substringAfter("<form action=\"/work-items/bulk"))
        assertEquals(listOf("#1", "↳\u00A0 #2", "↳\u00A0 #4", "#3"), without.drop(1).map { it[1] })
    }

    /** backlog R21: the page says how the last refresh read the hierarchy, with a chip when it could not, and nothing when none read it. */
    @Test
    fun saysHowTheHierarchyWasRead() = pages { client ->
        cache(item(1), item(2))
        fun keep(hierarchy: Hierarchy) = store.saveSetting(API, PROJECT, "hierarchy", Json.encodeToString(hierarchy))
        assertFalse("ierarchy" in client.get("/work-items").bodyAsText())
        keep(Hierarchy(parents = mapOf(2L to 1L), read = 2, commentsFailure = "the tracker answered <500>"))
        val partial = client.get("/work-items").bodyAsText()
        assertTrue(
            "<p>Hierarchy at the last refresh: 2 work items read, 1 listed under their parent, 0 tasks. <span class=\"chip chip-watch\">comments not read</span> " +
                "The last refresh could not read the last comments: the tracker answered &lt;500&gt;.</p>" in partial,
            partial,
        )
        keep(Hierarchy(failure = "the query endpoint answered: no such field"))
        val failed = client.get("/work-items").bodyAsText()
        assertTrue(
            "<p><span class=\"chip chip-watch\">hierarchy not read</span> The last refresh could not read the hierarchy: the query endpoint answered: no such field. " +
                "The work items are listed without it.</p>" in failed,
            failed,
        )
        assertEquals(listOf("#1", "#2"), numbers(failed))
        // What is kept and cannot be read says nothing, and the list is flat.
        store.saveSetting(API, PROJECT, "hierarchy", "not a hierarchy")
        val unread = client.get("/work-items").bodyAsText()
        assertFalse("ierarchy" in unread)
        assertEquals(listOf("#1", "#2"), numbers(unread))
    }

    /** backlog R6: the folded panel counts the open items of the filtered list that lack a milestone, an assignee or a label, and lists the stale ones. */
    @Test
    fun showsTheHygieneOfTheOpenItems() = pages { client ->
        cache(
            item(1, "bug", milestone = "1.0", assignees = listOf("ana")),
            item(2, updated = "2026-02-16T10:00:00Z", milestone = "1.0"),
            item(3, "bug", updated = "2026-01-02T10:00:00Z"),
            item(4, open = false, updated = "2025-01-01T10:00:00Z"),
        )
        val html = client.get("/work-items").bodyAsText()
        val panel = "<summary>Backlog hygiene" + html.substringAfter("<details class=\"fold\"><summary>Backlog hygiene").substringBefore("</details>")
        assertFalse("<details open" in html)
        assertTrue("<summary>Backlog hygiene <span class=\"muted\">1 without milestone · 2 without assignee · 1 without label · 2 not updated for 30 days</span></summary>" in panel, html)
        assertTrue("Among the 3 open work items: 1 without milestone · 2 without assignee · 1 without label · 2 not updated for 30 days or more." in visible(panel), visible(panel))
        assertTrue("#2 Title 2 · last updated on 2026-02-16 #3 Title 3 · last updated on 2026-01-02" in visible(panel), visible(panel))
        assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/3\">#3</a>" in panel, panel)
        assertFalse("+ " in panel)

        val filtered = visible(client.get("/work-items?milestone=1.0").bodyAsText())
        assertTrue("Among the 2 open work items: 0 without milestone · 1 without assignee · 1 without label · 1 not updated for 30 days or more." in filtered, filtered)
        assertTrue("Among the 2 open work items: 1 without milestone · 1 without assignee · 0 without label · 1 not updated for 30 days or more." in visible(client.get("/work-items?label=bug").bodyAsText()))
        assertFalse("Backlog hygiene" in client.get("/work-items?state=closed").bodyAsText())

        cache(*(1L..23L).map { item(it, updated = "2025-12-01T00:00:00Z") }.toTypedArray())
        val many = visible(client.get("/work-items").bodyAsText())
        assertTrue("23 not updated for 30 days or more." in many, many)
        assertTrue("#20 Title 20 · last updated on 2025-12-01 + 3 more." in many, many)
    }

    /** backlog R7: the export is the filtered list as a CSV file in UTF-8 with its byte-order mark, and the page links to it with its filters. */
    @Test
    fun exportsTheFilteredListAsCsv() = pages { client ->
        cache(
            item(1, "bug", title = "Déjà vu; again", milestone = "1.0"),
            item(2, open = false, milestone = "1.0").copy(description = "## Blocked by\n\n#1\n"),
            item(3, title = "=cmd()"),
        )
        linked(2, 3)
        val answer = client.get("/work-items.csv?milestone=1.0")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("text/csv; charset=UTF-8", answer.headers[HttpHeaders.ContentType])
        assertEquals("attachment; filename=\"work-items.csv\"", answer.headers[HttpHeaders.ContentDisposition])
        val bytes = answer.readRawBytes()
        assertContentEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), bytes.take(3).toByteArray())
        assertEquals(
            listOf(
                "number;title;state;labels;milestone;milestone_due;assignees;author;created;closed;updated;weight;tracked_request;blocked_by_work_items;blocked_by_requests;link",
                "1;\"Déjà vu; again\";open;bug;1.0;;;;;;2026-03-10T08:00:00Z;;no;;;https://gitlab.example.org/$PROJECT/-/issues/1",
                "2;Title 2;closed;;1.0;;;;;;2026-03-10T08:00:00Z;;yes;1;;https://gitlab.example.org/$PROJECT/-/issues/2",
                "",
            ),
            String(bytes.drop(3).toByteArray(), Charsets.UTF_8).split("\r\n"),
        )
        assertTrue("\r\n3;'=cmd();open;" in client.get("/work-items.csv").bodyAsText())
        assertEquals(2, client.get("/work-items.csv?state=open").bodyAsText().trim().lines().size - 1)
        // The type filters the export as it filters the page, and the link of the page carries it.
        assertEquals(listOf("1"), client.get("/work-items.csv?type=development").bodyAsText().trim().lines().drop(1).map { it.substringBefore(";") })
        assertTrue("<a href=\"/work-items.csv?type=tracked\" class=\"button button-secondary\">Export as CSV</a>" in client.get("/work-items?type=tracked").bodyAsText())
        assertTrue("<a href=\"/work-items.csv?state=open&amp;milestone=1.0\" class=\"button button-secondary\">Export as CSV</a>" in client.get("/work-items?state=open&milestone=1.0").bodyAsText())
        assertTrue("<a href=\"/work-items.csv\" class=\"button button-secondary\">Export as CSV</a>" in client.get("/work-items").bodyAsText())
    }

    /** skeleton R11: a path or a method that no page answers is 404. */
    @Test
    fun othersAreNotFound() = pages { client ->
        assertEquals(HttpStatusCode.NotFound, client.get("/other").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/work-items/1").status)
        assertEquals(HttpStatusCode.NotFound, client.post("/work-items").status)
    }
}
