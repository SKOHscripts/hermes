package com.skohscripts.hermes.app

import io.ktor.client.request.setBody
import com.skohscripts.hermes.conformance.InMemoryTracker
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
import com.skohscripts.hermes.core.profile.BacklogSettings
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.ForecastSettings
import com.skohscripts.hermes.core.profile.NEXT_TO_START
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
import io.ktor.server.application.install
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.Parameters
import com.skohscripts.hermes.core.DeliveryTracker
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

class ReleasePageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    /** The clock of the store, on the day of the pages: the snapshot of a refresh is the one of that day (storage R23). */
    private val clock = object : java.time.Clock() {
        var now: java.time.Instant = java.time.Instant.parse("2026-03-18T09:00:00Z")
        override fun getZone() = java.time.ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
        override fun instant() = now
    }
    private val store = LocalStore.open(createTempDirectory("release-test").resolve("hermes.db"), clock)

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg labels: String, title: String = "Title $number", open: Boolean = true, milestone: String? = null, assignees: List<String> = emptyList(), updated: String? = "2026-03-10T08:00:00Z", webUrl: String = "https://gitlab.example.org/$PROJECT/-/issues/$number") =
        WorkItem(number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, webUrl, labels = labels.toList(), milestone = milestone, assignees = assignees, updatedAt = updated)

    private val notice = Notice()

    private fun pages(profile: Profile = example, reading: Boolean = false, check: suspend (HttpClient) -> Unit) = testApplication {
        val tracker = InMemoryTracker(emptyList())
        val dryRun = writing(profile, store)
        application {
            if (reading) install(RoleGate) {
                roles = RoleStore(store, rounds = 1000)
                this.reading = { true }
            }
            refreshRoute(profile, tracker, store, notice, {})
            milestonesPage(profile, tracker, store, notice, {}, dryRun) { "2026-03-18" }
            backlogPage(profile, store, notice) { LocalDate.parse("2026-03-18") }
            reportPage(profile, store) { LocalDate.parse("2026-03-18") }
            themesPages(profile, tracker, store, notice, {}, dryRun)
            toDoPage(profile, store, notice) { LocalDate.parse("2026-03-18") }
            linksPage(profile, store, notice, LinkSync(profile, store, dryRun))
        }
        check(createClient { followRedirects = false })
    }

    /** The dashboard of a release on its page, from its section to the end of the page; empty without one. */
    private fun dashboard(html: String) = html.substringAfter("<section class=\"dashboard\">", "").substringBefore("</main>")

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
        store.replaceProjectCache(API, PROJECT, items, listOf(milestone), track = { _, item, _ -> TrackedItem(item, stays[item.number]?.let { StateDuration("state::doing", it) }) })

        // "ready" costs the age of its open item, 8; "doing" the median of its stays, 4; the two other states their mean, 6: the item in
        // "doing" weighs 16 of 24. 2 items done in 12 weeks: 1.67 at 0.17 a week is 50 working days, and 67 with a third more.
        val today = kotlinx.datetime.LocalDate(2026, 3, 18)
        val holidays = Workdays.holidaysFor(today, "FR", "2026-05-15")
        val due = kotlinx.datetime.LocalDate(2026, 4, 15)
        val end = Workdays.addBusinessDays(today, 50, holidays)
        suspend fun section() = dashboard(client.get("/milestones/0.2").bodyAsText())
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

        // Without a start date, as on GitHub, nothing says what was added: neither the growth nor that end.
        store.replaceProjectCache(API, PROJECT, items, listOf(milestone.copy(startDate = null)))
        val undated = section()
        assertFalse("cope growth" in undated || "scope margin" in undated, undated)
        assertTrue("projected end: $end [+${due.daysUntil(end)} d]" in dashboardFigures(undated), undated)
    }

    /**
     * forecast R17: the page of a release shows its dashboard: the figures of the readiness, the open items by state,
     * the burn-up and the go/no-go.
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
        val milestone = Milestone(2, "0.2", true, "2026-03-02", "2026-04-15", "**Second** `<b>` release", "https://gitlab.example.org/$PROJECT/-/milestones/2")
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

        val html = client.get("/milestones/0.2").bodyAsText()
        val section = dashboard(html)
        val flat = section.replace(Regex(">\\s+<"), "><")
        for (part in listOf(
            "<p>Second &lt;b&gt; release</p>",
            // Under the title: the risk, the dates of the milestone and the way to the tracker.
            "<p class=\"muted\"><span class=\"chip chip-watch\">at risk</span> · starts on <span class=\"mono\">2026-03-02</span> · due on <span class=\"mono\">2026-04-15</span> (in 28 days) · " +
                "<a href=\"https://gitlab.example.org/$PROJECT/-/milestones/2\">Open in the tracker</a></p>",
            // The answer first, then what makes it doubtful, then the figures.
            "<section class=\"card\" aria-label=\"Figures of 0.2\"><p class=\"answer\">Probably done around ${after(forecast.p50!!)}, and by $cautious to be cautious. ${forecast.chance} % chance to be done by its due date, 2026-04-15.</p>" +
                "<p class=\"muted\">Fewer than 4 of the last 26 weeks had work done: do not trust these dates yet.</p><p class=\"note\">Today, at the pace of the team</p><dl class=\"figures\">",
            "<span class=\"figure figure-day\">$end</span>",
            // Under the figures: the dates of the trials, then what the figures rest on, folded.
            "</dl><div class=\"method muted\"><p>Chance to be done by a date: 50 % <span class=\"mono\">${after(forecast.p50!!)}</span> · 85 % <span class=\"mono\">$cautious</span> · " +
                "95 % <span class=\"mono\">${after(forecast.p95!!)}</span></p><details><summary>How these figures are computed</summary><p>Team throughput: 0.17 work items a week, over the last 12 weeks.</p>",
            "<p>Remaining effort: an open work item weighs the share of the workflow still ahead of it, every state costing the same, for want of recorded durations.</p>",
            "<p>Chances and cautious date: 10000 trials with the seed 1234, drawn from the last 26 weeks, 2 of them with work done. Under 4 such weeks, they are not to be trusted.</p>" +
                "<p>The first work item dates from 2026-01-05: of the weeks counted here, those before it count as weeks without work done.</p></details></div></section>",
        )) assertTrue(part in flat, "$part\n$flat")
        assertEquals(3, inTime)
        assertEquals(
            listOf(
                "progress: 60 % (3 of 5 done, 1 of them still open)", "work items remaining: 2 (≈ 1.8 units)", "projected end: $end [+${due.daysUntil(end)} d]",
                "cautious date (P85): $cautious [+${due.daysUntil(cautious)} d]", "chance to be done by 2026-04-15: ${forecast.chance} %",
            ),
            dashboardFigures(section),
        )
        assertFalse("<caption>Figures" in section || "Cautious dates:" in section, section)
        for (part in listOf(
            "<h2>Open work items by state</h2>", "<progress max=\"3\" value=\"1\" aria-label=\"Share\"></progress> 33 %",
            "<h2>Burn-up</h2>", "role=\"img\" aria-label=\"Burn-up of 0.2: scope 5, delivered 2 on 2026-03-18\"", "<polyline points=\"",
            "Thin line: the scope, 5 on 2026-03-18. Thick line: what is delivered, 2. Dashed line: the projection, to $end. Dotted lines: ",
            "P85 $cautious. Vertical dashed line: the due date, 2026-04-15.</p>",
            "<h2>Go / no-go</h2>", "<p><span class=\"chip chip-error\">NO GO</span></p>",
            "<li>no: every work item of the release is closed (3 still open)</li>", "<li>no: every must-have work item is closed (#4)</li>",
            "<li>no: no open work item is blocked (#4)</li>", "<li>no: the open work items are in a near-final state (2 upstream)</li>",
            "<li>ok: the release has a due date (2026-04-15)</li>", "<li>no: no projected slip (projected end ${due.daysUntil(end)} days after the due date)</li>",
        )) assertTrue(part in section, "$part\n$section")
        assertEquals(listOf(listOf("State", "Open", "Share"), listOf("state::doing", "1", "33 %"), listOf("state::review (near-final)", "1", "33 %")), rows(section.substringAfter("<h2>Open work items by state</h2>")))
        // A release without work item: nothing to project or to draw, and nothing fails but the due date.
        val empty = dashboard(client.get("/milestones/0.3").bodyAsText())
        for (part in listOf(
            "<p class=\"muted\"><span class=\"chip\">empty</span> · no due date</p>",
            "<p class=\"empty\">No open work item has a workflow state.</p>", "<p class=\"empty\">No work item of this release has a creation date: no burn-up.</p>",
            "<li>ok: every work item of the release is closed</li>", "<li>no: the release has a due date</li>", "<li>ok: no projected slip</li>",
        )) assertTrue(part in empty, "$part\n$empty")
        assertEquals(listOf("progress: 0 % (0 of 0 done)", "work items remaining: 0", "projected end: –", "cautious date (P85): –"), dashboardFigures(empty))
        assertTrue("<p class=\"answer\">This release has no work item yet: there is no date to give.</p>" in empty, empty)
        assertFalse("<svg" in empty || "Open in the tracker" in empty || "Chance to be done" in empty, empty)
    }

    /**
     * forecast R17: the card of a release starts with its answer, in one sentence: without anything left or
     * anything done, without a cautious date, and against a due date that holds, that does not, or that has passed.
     */
    @Test
    fun startsWithTheAnswer() {
        // Of a project whose `done` work items were closed on [day], the release 1.0 with `left` ones open, due on [due].
        fun answer(left: Int, due: String? = null, done: Int = 6, day: String = "2026-01-05"): String {
            val items = (1L..left).map { item(it, milestone = "1.0") } + (1L..done).map { item(1000 + it, open = false).copy(closedAt = "${day}T09:00:00Z") } + item(5000, open = false, milestone = "1.0")
            store.replaceProjectCache(API, PROJECT, items, listOf(Milestone(1, "1.0", true, null, due)))
            var html = ""
            pages(example.copy(dependencies = null, workQueues = null)) { html = it.get("/milestones/1.0").bodyAsText() }
            return html.substringAfter("<p class=\"answer\">").substringBefore("</p>")
        }
        assertEquals("Nothing remains to do in this release.", answer(0))
        assertEquals("No date yet: HERMES needs a work item done to measure the pace of the team.", answer(3, done = 0))
        // One week of work in 26: half of the trials end, 85 % of them do not.
        val far = answer(100)
        assertTrue(Regex("Probably done around 20[0-9-]{8}; the cautious date is more than 10 years away\\.").matches(far), far)
        assertTrue(Regex("Probably done around 20[0-9-]{8}, and by 20[0-9-]{8} to be cautious\\. Its due date, 2026-03-10, passed 8 days ago\\.").matches(answer(1, "2026-03-10")))
        // Half of the trials do not end: the average pace alone gives a date, and they still give a chance.
        val slow = answer(25, done = 1)
        assertTrue(Regex("Around 20[0-9-]{8} at the average pace of the team, but the last 26 weeks say more than 10 years\\.").matches(slow), slow)
        assertEquals("$slow 0 % chance to be done by its due date, 2026-04-15.", answer(25, "2026-04-15", done = 1))
        // No trial without work done in their weeks: the due date stands beside the date alone.
        val idle = answer(1, day = "2025-06-02")
        val end = LocalDate.parse(Regex("Around (20[0-9-]{8}) at the average pace of the team, but nothing was done in the last 26 weeks: there is no cautious date\\.").matchEntire(idle)?.groupValues?.get(1) ?: error(idle))
        assertEquals("$idle That holds its due date, $end.", answer(1, "$end", day = "2025-06-02"))
        assertEquals("$idle That is 1 day after its due date, ${end.minusDays(1)}.", answer(1, "${end.minusDays(1)}", day = "2025-06-02"))
    }

    /** forecast R17: without the `dependencies` of the profile, or when they are empty, no state is read; there is no go/no-go without the workflow states or without a heading of the blocked-by section. */
    @Test
    fun showsTheDashboardWithoutWorkflow() {
        store.replaceProjectCache(API, PROJECT, listOf(item(1, "state::doing", milestone = "0.2").copy(createdAt = "2026-03-02T09:00:00Z")), emptyList())
        val full = example.dependencies!!
        for (dependencies in listOf(null, DependencySettings(), full.copy(workflowStates = emptyList()), full.copy(headings = emptyList()))) pages(example.copy(dependencies = dependencies, workQueues = null)) { client ->
            val section = dashboard(client.get("/milestones/0.2").bodyAsText())
            assertFalse("Go / no-go" in section || "Open in the tracker" in section, section)
            if (dependencies == full.copy(headings = emptyList())) return@pages
            for (part in listOf("<p class=\"empty\">No open work item has a workflow state.</p>", "<svg", "<p>Team throughput: undetermined")) assertTrue(part in section, "$part\n$section")
            // Items remain and nothing says when they end: the dash of the projected end says why.
            assertEquals(listOf("progress: 0 % (0 of 1 done)", "work item remaining: 1", "projected end: – (undetermined)", "cautious date (P85): –"), dashboardFigures(section))
        }
    }


    /** forecast R35: a release has its page, whatever the characters of its title, with its ways out; a title that names none answers 404. */
    @Test
    fun answersOnePageForARelease() {
        store.replaceProjectCache(API, PROJECT, listOf(item(1, milestone = "r&d/2.0")), listOf(Milestone(1, "r&d/2.0", true)))
        pages { client ->
            val page = client.get("/milestones/r&d%2F2.0")
            assertEquals(HttpStatusCode.OK, page.status)
            val html = page.bodyAsText()
            for (part in listOf(
                "<title>r&amp;d/2.0 · HERMES</title>", "<h1>Release r&amp;d/2.0</h1>", "href=\"/milestones\"", ">All releases</a>",
                "href=\"/work-items?state=all&amp;milestone=r%26d%2F2.0\"", ">Its work items</a>",
                "action=\"/refresh?back=%2Fmilestones%2Fr%26d%252F2.0\"",
            )) assertTrue(part in html, "$part\n$html")
            val back = client.post("/refresh?back=%2Fmilestones%2Fr%26d%252F2.0") { setBody(FormDataContent(Parameters.Empty)) }
            assertEquals("/milestones/r&d%2F2.0", back.headers[HttpHeaders.Location])
            // Never an address of another site, or of another page of this one.
            for (wrong in listOf("//elsewhere.example", "/milestones/a/b/c", "/settings")) {
                val answer = client.post("/refresh?back=${wrong.replace("/", "%2F")}") { setBody(FormDataContent(Parameters.Empty)) }
                assertEquals("/to-do", answer.headers[HttpHeaders.Location], wrong)
            }
            val unknown = client.get("/milestones/9.9")
            assertEquals(HttpStatusCode.NotFound, unknown.status)
            val said = unknown.bodyAsText()
            assertTrue("<h1>Release 9.9</h1>" in said && "HERMES knows no release of this name" in said && ">All releases</a>" in said, said)
            assertFalse("Its work items" in said, said)
        }
        store.replaceProjectCache("https://other.example.org/api/v4", PROJECT, emptyList(), emptyList())
        pages(example.copy(deliveryTracker = example.deliveryTracker.copy(project = "group/never-read")), reading = true) { client ->
            val said = client.get("/milestones/9.9").bodyAsText()
            assertTrue("HERMES is reading the project for the first time" in said, said)
        }
    }

    /** forecast R36: the name of a release leads to its page from each place that names it, and a copy keeps its words alone. */
    @Test
    fun leadsToTheReleaseFromEveryPage() {
        val theme = "theme:core"
        store.replaceProjectCache(
            API, PROJECT,
            listOf(item(1, "to-raise", theme, "state::ready", milestone = "0.2").copy(createdAt = "2026-03-02T09:00:00Z"), item(2, theme, milestone = "v1.0 - maintenance")),
            listOf(Milestone(1, "0.2", true, "2026-03-02", "2026-04-15", ""), Milestone(2, "v1.0 - maintenance", true)),
        )
        val links = listOf(RequestLink(request = 500, workItems = listOf(1), version = "0.2"), RequestLink(request = 501, workItems = listOf(2), version = "1.0"), RequestLink(request = 502, version = "7.0"))
        store.saveSetting(API, PROJECT, "links", Json.encodeToString(links))
        pages { client ->
            suspend fun hrefs(path: String) = Regex("<a href=\"(/milestones/[^\"]+)\"").findAll(client.get(path).bodyAsText()).map { it.groupValues[1] }.toList()
            val first = "/milestones/0.2"
            for (path in listOf("/milestones", "/report", "/themes/core", "/to-do")) assertTrue(first in hrefs(path), "$path ${hrefs(path)}")
            assertEquals(listOf(first, "/milestones/v1.0%20-%20maintenance"), hrefs("/links"))
            val toDo = client.get("/to-do").bodyAsText()
            // The capacity panel and the view by release.
            assertTrue(hrefs("/to-do").count { it == first } >= 2, toDo)
            assertTrue("Release <a href=\"$first\" data-local=\"true\">0.2</a>, no due date" in toDo, toDo)
        }
    }

    /** product R2: with one tracker, "Releases" with its roadmap and the page of a release are those of before the releases of a product, byte for byte. */
    @Test
    fun keepsThePagesOfOneTracker() {
        fun dated(number: Long, release: String?, created: String, closed: String? = null, vararg labels: String) =
            item(number, *labels, open = closed == null, milestone = release).copy(createdAt = "${created}T09:00:00Z", closedAt = closed?.let { "${it}T17:00:00Z" })
        val items = (1L..8L).map { dated(it, "0.1", "2026-01-05", "2026-03-0$it") } + listOf(
            dated(11, "0.2", "2026-02-02", null, "state::review"), dated(12, "0.2", "2026-02-02", null, "state::doing", "scope::must-have").copy(description = "## Blocked by\n\n#13\n"),
            dated(13, "0.3", "2026-03-16"), dated(14, "0.3", "2026-03-16", null, "state::ready"), dated(15, "Later", "2026-03-16"), dated(16, null, "2026-03-16"),
        )
        val milestones = listOf(
            Milestone(1, "0.1", false, "2026-01-01", "2026-03-10", "First"), Milestone(2, "0.2", true, "2026-03-02", "2026-04-15", "**Second** release", "https://gitlab.example.org/$PROJECT/-/milestones/2"),
            Milestone(3, "0.3", true, "2026-04-01", "2026-04-20"),
        )
        store.replaceProjectCache(API, PROJECT, items, milestones)
        val now = StringBuilder()
        pages { client ->
            for (address in listOf("/milestones", "/milestones/0.1", "/milestones/0.2", "/milestones/Later")) {
                now.append(client.get(address).bodyAsText().substringAfter("<main").substringBefore("</main>").replace(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"), "TIME")).append("\n==\n")
            }
        }
        val left = File("build/releases-one-tracker.html").apply { writeText("$now") }
        assertEquals(ReleasePageTest::class.java.getResource("/releases-one-tracker.html")!!.readText(), "$now", "the page of now is in ${left.absolutePath}")
    }
}
