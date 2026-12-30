package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.monteCarloForecast
import com.skohscripts.hermes.core.profile.ForecastSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.wip.holidays.Workdays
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
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class MilestonesPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("milestones-test").resolve("hermes.db"))
    private val errors = mutableListOf<String>()
    private val milestones = listOf(
        Milestone(1, "0.3", true, null, null, ""),
        Milestone(2, "0.2", true, "2026-04-01", "2026-06-30", "- [x] **Second** ~~`<b>`~~ [release](https://example.org)", "https://gitlab.example.org/$PROJECT/-/milestones/2"),
        Milestone(3, "0.1", false, "2026-01-01", "2026-03-31", "First"),
        Milestone(4, "0.1.1", true, null, "2026-04-15", ""),
    )
    private val items = listOf(WorkItem(1, "Title 1", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/1", milestone = "0.2", milestoneDueDate = "2026-06-30"))
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(PROJECT, items, milestones) }
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

    init {
        store.replaceProjectCache(API, PROJECT, items, milestones)
    }

    @AfterTest
    fun close() = store.close()

    private fun cached() = store.milestones(API, PROJECT).sortedBy { it.id }

    private fun pages(profile: Profile = this.profile, tracker: DeliveryTracker = this.tracker, roles: RoleStore? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            if (roles != null) install(RoleGate) { this.roles = roles }
            val notice = Notice()
            refreshRoute(profile, tracker, store, notice, errors::add)
            milestonesPage(profile, tracker, store, notice, errors::add, writing(profile, store)) { "2026-03-18" }
            backlogPage(profile, store, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** A page without the line breaks between its tags, to look for a part that spans several. */
    private fun flat(html: String) = html.replace(Regex(">\\s+<"), "><")

    /** The rows of the table of the releases, the first of the page. */
    private fun releaseRows(html: String) = rows(html.substringBefore("</table>"))

    /** The rows of the finished releases, folded under the others, the header first. */
    private fun finishedRows(html: String) = rows(html.substringAfter(" id=\"releases-done\"").substringBefore("</table>"))

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/milestones").bodyAsText())?.groupValues?.get(1)

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure() = Regex("$FAILED_NOTICE([^<]*)</p>").find(get("/milestones").bodyAsText())?.groupValues?.get(1)

    /** forecast R16, R17: as long as the days off of the profile come from the example, the pages that project an end name them, under what the dates rest on; not without an end, nor once they are replaced. */
    @Test
    fun saysThatTheDaysOffComeFromTheExample() {
        val said = "The projected ends skip days off that come from the example profile: "
        val yours = ". Write yours on the page &quot;Settings&quot;."
        val done = (2L..7L).map { WorkItem(it, "Title $it", WorkItemState.CLOSED, "", milestone = "0.1", closedAt = "2026-03-02T10:00:00Z") }
        fun texts(forecast: ForecastSettings, example: Profile? = profile): List<String?> {
            val texts = mutableListOf<String?>()
            pages(profile.copy(forecast = forecast, example = example)) { client ->
                for (page in listOf("/milestones", "/milestones/0.2")) texts += Regex("<p>${Regex.escape(said)}(.*?)</p>").find(client.get(page).bodyAsText())?.groupValues?.get(1)
            }
            return texts
        }
        // Nothing was done yet: no end is projected.
        assertEquals(listOf(null, null), texts(profile.forecast))
        store.replaceProjectCache(API, PROJECT, items + done, milestones)
        assertEquals(List(2) { "the public holidays of FR, 2026-05-15$yours" }, texts(profile.forecast))
        assertEquals(List(2) { "2026-05-15$yours" }, texts(ForecastSettings("BE", listOf("2026-05-15"))))
        assertEquals(listOf(null, null), texts(ForecastSettings("FR")))
        assertEquals(listOf(null, null), texts(profile.forecast, example = null))
    }

    /** forecast R16: when the first work item is younger than the weeks that the trials draw from, "Releases" and the page of a release say so; an older one, open or closed since, is not named. */
    @Test
    fun saysSinceWhenThePaceIsCounted() {
        fun said(vararg first: WorkItem): List<String?> {
            val texts = mutableListOf<String?>()
            store.replaceProjectCache(API, PROJECT, items + first, milestones)
            pages { client -> for (page in listOf("/milestones", "/milestones/0.2")) texts += Regex("The first work item dates from .*? without work done\\.").find(visible(client.get(page).bodyAsText()))?.value }
            return texts
        }
        fun done(created: String, closed: String = "2026-03-02") = WorkItem(9, "Title 9", WorkItemState.CLOSED, "", milestone = "0.1", createdAt = "${created}T10:00:00Z", closedAt = "${closed}T10:00:00Z")
        fun young(day: String) = List(2) { "The first work item dates from $day: of the weeks counted here, those before it count as weeks without work done." }
        assertEquals(young("2026-02-18"), said(done("2026-02-18")))
        // The oldest of the 26 weeks starts on 2025-09-18 and ends on 2025-09-24.
        assertEquals(List(2) { null }, said(done("2025-09-24")))
        // The 12 weeks of the pace are all after it: the sentence names no window.
        assertEquals(young("2025-09-25"), said(done("2025-09-25")))
        // One that was closed before its tracker created it, as after a move, is as old as its closing.
        assertEquals(List(2) { null }, said(done("2026-02-18", closed = "2025-09-01")))
    }

    /** backlog R15: the page lists the cached milestones in eight columns, open first then by due date, each with the menu of its edit form, and the creation form; an empty cache says so. */
    @Test
    fun listsTheMilestones() = pages { client ->
        val answer = client.get("/milestones")
        assertEquals(HttpStatusCode.OK, answer.status)
        val html = answer.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>Releases · HERMES</title>", "<h1>Releases</h1>",
            "<li><a href=\"/to-do\">Steer</a></li>", "<li><a href=\"/milestones\" aria-current=\"true\">Deliver</a></li>", "<li><a href=\"/milestones\" aria-current=\"page\">Releases</a></li>",
            "<li><a href=\"/release-notes\">Release notes</a></li>",
            "<p class=\"muted\">$PROJECT on gitlab.example.org · ", "<form action=\"/refresh?back=%2Fmilestones\" method=\"post\" id=\"refresh\"><button type=\"submit\" class=\"button-text\">Refresh</button></form>",
            "<caption>Releases of $PROJECT</caption>", "<td class=\"col-main\"><span class=\"mono\"><a href=\"/milestones/0.3\" data-local=\"true\">0.3</a></span>",
            // The description of a milestone is a quieter line under its title: its words, without the marks of its Markdown, which its form keeps.
            "<td class=\"col-main\"><span class=\"mono\"><a href=\"/milestones/0.2\" data-local=\"true\">0.2</a></span><br><span class=\"sub\">Second &lt;b&gt; release</span>",
            // A closed milestone lists its work items in every state: it has no open one, and the inventory opens on those.
            "<td class=\"col-main\"><span class=\"mono\"><a href=\"/milestones/0.1\" data-local=\"true\">0.1</a></span>",
            // A closed milestone says so in a green chip, before its risk; the days are in the monospace, the start date under the due date.
            "<td class=\"col-text fold-2\"><span class=\"chip chip-done\">closed</span> <span class=\"chip",
            "<td class=\"col-date fold-3\"><span class=\"mono\">2026-04-15</span> (in 28 days)</td>",
            "<td class=\"col-date fold-3\"><span class=\"mono\">2026-06-30</span> (in 104 days)<br><span class=\"sub\">from <span class=\"day\">2026-04-01</span></span></td>",
            // What is done stands under the bar.
            "<span class=\"bar-note muted\">0 of 0 done</span>",
            // The form of a row is a menu, which says its milestone to who does not see the row.
            "<td class=\"col-actions\"><details class=\"menu menu-end\" name=\"menu\"><summary aria-label=\"Edit 0.2\">Edit</summary><div><form action=\"/milestones/2\" method=\"post\">",
            "<details class=\"fold\" id=\"new-milestone\"><summary>New release <span class=\"muted\">its title, its dates and its description</span></summary>",
            // The form of an open milestone, with what it holds.
            "<form action=\"/milestones/2\" method=\"post\">", "<input type=\"text\" name=\"title\" value=\"0.2\">",
            "<input type=\"date\" name=\"startDate\" value=\"2026-04-01\" placeholder=\"YYYY-MM-DD\">", "<input type=\"date\" name=\"dueDate\" value=\"2026-06-30\" placeholder=\"YYYY-MM-DD\">",
            "<textarea rows=\"3\" name=\"description\">- [x] **Second** ~~`&lt;b&gt;`~~ [release](https://example.org)</textarea>",
            // The creation form.
            "<form action=\"/milestones\" method=\"post\">", "<input type=\"text\" name=\"title\" required=\"required\">",
            "<input type=\"date\" name=\"startDate\" placeholder=\"YYYY-MM-DD\">", "<button type=\"submit\">Create the release</button>",
        )) assertTrue(part in html || part in flat(html), "$part\n${flat(html)}")
        // Eight columns: no column for the state, for the start date or for what is done.
        assertEquals(listOf("Title", "Risk", "Progress", "Remaining", "Due date", "Projected end", "Cautious date (P85)", "Edit"), releaseRows(html).first())
        assertEquals(
            listOf(
                listOf("0.1.1", "2026-04-15 (in 28 days)"), listOf("0.2 Second <b> release", "2026-06-30 (in 104 days) from 2026-04-01"),
                listOf("0.3", ""),
            ),
            releaseRows(html).drop(1).map { listOf(it[0], it[4]) },
        )
        // The finished release is folded under the others, with the same columns, and says that it is closed.
        assertTrue("<details class=\"fold\" id=\"releases-done\"><summary>Finished releases (1) <span class=\"muted\">no open work item is left in them</span></summary>" in html, html)
        val (columns, closed) = finishedRows(html)
        assertEquals(releaseRows(html).first(), columns)
        assertEquals(listOf("0.1 First", "2026-03-31 (in 13 days) from 2026-01-01"), listOf(closed[0], closed[4]))
        assertTrue(closed[1].startsWith("closed ") && releaseRows(html).drop(1).none { it[1].startsWith("closed ") })
        // One menu per milestone, none open.
        assertEquals(4, Regex("<td class=\"col-actions\"><details class=\"menu menu-end\" name=\"menu\">").findAll(flat(html)).count())
        assertFalse("open" in releaseRows(html).drop(1).joinToString { it[1] })
        fun states(id: Int) = Regex("<option value=\"([^\"]*)\">([^<]*)</option>").findAll(html.substringAfter("<form action=\"/milestones/$id\"").substringBefore("</form>")).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(listOf("" to "unchanged", "close" to "close"), states(2))
        assertEquals(listOf("" to "unchanged", "reopen" to "reopen"), states(3))
        assertFalse("name=\"state\"" in html.substringAfter("<summary>New release"))
        // The creation is a folded panel, after the table and the roadmap, closed when the page opens.
        assertTrue(html.indexOf("<summary>Roadmap") in html.indexOf("</table>")..html.indexOf("<summary>New release") && "<details open" !in html, html)
        // The heading "Releases" of the navigation leads to this page from the others.
        assertTrue("<a href=\"/milestones\">Deliver</a>" in client.get("/work-items").bodyAsText())
        assertEquals(0, fake.writeAttempts)

        store.replaceProjectCache(API, PROJECT, emptyList(), emptyList())
        val empty = client.get("/milestones").bodyAsText()
        assertTrue("<p class=\"empty\" id=\"releases\">The project has no release yet: " in empty && "<table" !in empty && "<summary>New release" in empty && "class=\"figures\"" !in empty, empty)
        // The refresh of this page returns to it and fills the cache.
        assertEquals("/milestones", client.form("/refresh?back=%2Fmilestones").headers[HttpHeaders.Location])
        assertEquals(4, cached().size)
        // A start date without a due date stands alone in the cell.
        store.replaceProjectCache(API, PROJECT, emptyList(), listOf(Milestone(9, "0.9", true, "2026-05-01", null, "")))
        assertEquals("from 2026-05-01", releaseRows(client.get("/milestones").bodyAsText())[1][4])
    }

    /** backlog R15: without a milestone, the page asks for a refresh until the project was read; it says after that what a milestone brings, and the pace of the team once a work item is done. */
    @Test
    fun saysWhatAMilestoneBrings() {
        fun sentence(html: String) = Regex("<p class=\"empty\" id=\"releases\">(.*?)</p>").find(html)?.groupValues?.get(1)
        pages(profile.copy(deliveryTracker = profile.deliveryTracker.copy(project = "example-group/never-read"))) { client ->
            assertEquals("No release in the cache.", sentence(client.get("/milestones").bodyAsText()))
        }
        pages { client ->
            for ((read, pace) in listOf(items.map { it.copy(milestone = null) } to null, listOf(WorkItem(2, "Title 2", WorkItemState.CLOSED, "", closedAt = "2026-03-02T10:00:00Z")) to "Team throughput: 0.08 work items a week, over the last 12 weeks.")) {
                store.replaceProjectCache(API, PROJECT, read, emptyList())
                val html = client.get("/milestones").bodyAsText()
                assertEquals("The project has no release yet: create one with a due date, and this page says when its work items end at the pace of the team, and whether the date holds.", sentence(html))
                assertEquals(pace, Regex("<p class=\"muted\">(Team throughput: [^<]*)</p>").find(html)?.groupValues?.get(1), html)
            }
        }
    }

    /** settings R8: the figure of the throughput and the cautious dates say the weeks that the profile looks back on. */
    @Test
    fun saysTheWeeksOfTheProfile() = pages(profile.copy(forecast = ForecastSettings(throughputWeeks = 2, sampleWeeks = 52))) { client ->
        val done = WorkItem(2, "Title 2", WorkItemState.CLOSED, "", milestone = "0.1", closedAt = "2026-03-02T10:00:00Z")
        store.replaceProjectCache(API, PROJECT, items + done, milestones)
        val html = client.get("/milestones").bodyAsText()
        assertTrue("none in the last 2 weeks" in html, html)
        assertTrue("drawn from the last 52 weeks, 1 of them with work done" in html, html)
    }

    /**
     * forecast R16: each release shows its progress with what is done under the bar, what remains, its projected end in the working days of the
     * profile with its slip, its cautious date, its risk and its overlaps, under the throughput and what the cautious dates rest on.
     */
    @Test
    fun showsTheReadiness() = pages { client ->
        fun item(number: Long, milestone: String?, vararg labels: String, closed: String? = null) = WorkItem(
            number, "Title $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels.toList(), milestone = milestone, closedAt = closed,
        )
        // 6 items closed in the last 12 weeks: 0.5 a week. 0.1.1 has one near-final item and two that remain.
        val cache = (2L..7L).map { item(it, "0.1", closed = "2026-03-02T10:00:00Z") } + items +
            listOf(item(8, "0.1.1", "state::doing"), item(9, "0.1.1", "state::review"), item(10, "0.1.1", "state::ready"), item(11, "Later"))
        store.replaceProjectCache(API, PROJECT, cache, milestones)
        val html = client.get("/milestones").bodyAsText()
        // The card of figures: the throughput and its period, the effort that remains, the open releases and those with a due date.
        fun figures(page: String) = Regex("<dt>([^<]+)</dt>\\s*<dd><span class=\"figure(?: zero)?\">([^<]+)</span>(?:<span class=\"chip chip-watch\">([^<]+)</span>)?</dd>").findAll(page).map {
            it.groupValues[1] + ": " + it.groupValues[2] + it.groupValues[3].let { note -> if (note.isEmpty()) "" else " [$note]" }
        }.toList()
        assertTrue("<section class=\"card\" aria-label=\"Figures\">" in html, html)
        assertEquals(listOf("work items a week, over the last 12 weeks: 0.50", "units of remaining effort: ≈ 3.8", "open releases: 3", "with a due date: 2"), figures(html))
        // The sentence of the throughput is that of the panel "Where this comes from" (machine-learning R66), not of the card.
        assertFalse("Team throughput:" in html.substringBefore(" id=\"origin\""))
        assertTrue("<p>Cautious dates: 10000 trials with the seed 1234, drawn from the last 26 weeks, 1 of them with work done. Under 4 such weeks, they are not to be trusted.</p>" in html, html)
        assertTrue("<span class=\"bar\"><progress max=\"100\" value=\"40\" aria-label=\"Progress\"></progress><span class=\"bar-value\">40 %</span></span>" in html.replace(Regex(">\\s+<"), "><"), html)
        // No duration is recorded and no item has an entry day: every state costs the same, and no scope growth is said.
        assertTrue("<p>Remaining effort: an open work item weighs the share of the workflow still ahead of it, every state costing the same, for want of recorded durations.</p>" in html, html)
        assertTrue("Scope growth" !in html && "with scope margin" !in html, html)

        // The cautious dates are the forecast's own, from the one week that delivered.
        val samples = List(26) { if (it == 2) 6 else 0 }
        val holidays = Workdays.holidaysFor(LocalDate(2026, 3, 18), "FR", "2026-05-15")
        fun cautious(remaining: Double, from: LocalDate, due: LocalDate?): String {
            val date = Workdays.addBusinessDays(from, monteCarloForecast(samples, remaining).p85!! * 5, holidays)
            return "$date" + (due?.let { " (+${it.daysUntil(date)} d)" } ?: "")
        }
        // The cells in the order of the specification: progress, remaining, projected end, cautious date, risk.
        fun cells(row: List<String>) = listOf(row[0].substringBefore(" "), row[2], row[3], row[5], row[6], row[1])
        assertEquals(
            listOf(
                // 2 items, the one in the second of four states weighing 0.75, at 0.5 a week: 18 working days, Easter Monday skipped, 13 days after the start of 0.2.
                listOf("0.1.1", "40 % 1 of 3 done", "2 (≈ 1.8 units)", "2026-04-14 (on time)", cautious(1.75, LocalDate(2026, 3, 18), LocalDate(2026, 4, 15)), "ok · overlaps 0.2 by 13 days"),
                // Projected from its start, in the future.
                listOf("0.2", "0 % 0 of 1 done", "1", "2026-04-16 (on time), from 2026-04-01", cautious(1.0, LocalDate(2026, 4, 1), LocalDate(2026, 6, 30)), "ok · overlapped by 0.1.1 by 13 days"),
                listOf("0.3", "0 % 0 of 0 done", "0", "", "", "empty"),
                // A release that only a work item names: no state, no form.
                listOf("Later", "0 % 0 of 1 done", "1", "2026-04-01", cautious(1.0, LocalDate(2026, 3, 18), null), "ok"),
            ),
            releaseRows(html).drop(1).map(::cells),
        )
        assertEquals(listOf(listOf("0.1", "100 % 6 of 6 done", "0", "", "", "closed done")), finishedRows(html).drop(1).map(::cells))
        assertEquals(listOf("", ""), releaseRows(html).single { it[0] == "Later" }.let { listOf(it[4], it[7]) })

        // Nothing done yet: the throughput is undetermined and no end is projected.
        store.replaceProjectCache(API, PROJECT, items, milestones)
        val none = client.get("/milestones").bodyAsText()
        assertEquals("work items a week: – [no work item done yet: no end is projected]", figures(none).first())
        assertTrue("Cautious dates:" !in none, none)
        assertEquals(listOf("0.2", "0 % 0 of 1 done", "1", "undetermined", "", "at risk"), cells(releaseRows(none).single { it[0].startsWith("0.2 ") }))
        // Done long ago only: the throughput is measured since the first work item done.
        store.replaceProjectCache(API, PROJECT, items + item(2, "0.1", closed = "2025-03-19T10:00:00Z"), milestones)
        assertEquals("work items a week, since the first one done: 0.02 [none in the last 12 weeks]", figures(client.get("/milestones").bodyAsText()).first())
    }

    /** application-theme R23: the bar of a release has the colour of its risk, green when done, red when overdue, amber when at risk, and none when the release is on time or empty. */
    @Test
    fun coloursTheBarOfARelease() = pages { client ->
        fun item(number: Long, milestone: String, closed: String? = null) = WorkItem(
            number, "Title $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = milestone, closedAt = closed,
        )
        // 6 items closed in the last 12 weeks: 0.5 a week. 0.0 was due before today, 0.1 is done, 0.1.1 ends late, 0.2 ends in time, 0.3 is empty.
        val past = Milestone(5, "0.0", true, null, "2026-03-01", "")
        val done = (2L..7L).map { item(it, "0.1", closed = "2026-03-02T10:00:00Z") }
        store.replaceProjectCache(API, PROJECT, done + item(1, "0.0") + (8L..9L).map { item(it, "0.1.1") } + item(10, "0.2"), milestones + past)
        val html = flat(client.get("/milestones").bodyAsText()).substringBefore(" id=\"origin\"")
        // The finished release is in the second table.
        val bars = Regex("<tr>(<td.*?)</tr>").findAll(html).associate { row ->
            val bar = Regex("<progress( class=\"([a-z]+)\")? max=\"100\" value=\"(\\d+)\" aria-label=\"Progress\">").find(row.groupValues[1])
            Regex("milestones/([0-9.]+)\"").find(row.groupValues[1])!!.groupValues[1] to bar?.let { it.groupValues[2] to it.groupValues[3] }
        }
        assertEquals(mapOf("0.0" to ("late" to "0"), "0.1" to ("done" to "100"), "0.1.1" to ("watch" to "0"), "0.2" to ("" to "0"), "0.3" to ("" to "0")), bars)
        // The chip of the row says the same in a word: the colour is never alone.
        for (word in listOf("done", "overdue", "at risk")) assertTrue("\">$word</span>" in html, word)
    }

    /** application-theme R8: the risk of a release, a late end and an overload are chips of the suite theme with their word, and the bar of the roadmap takes the colour. */
    @Test
    fun chipsTheRisks() = pages { client ->
        fun item(number: Long, milestone: String, closed: String? = null) = WorkItem(
            number, "Title $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = milestone, closedAt = closed,
        )
        // 6 items closed in the last 12 weeks: 0.5 a week. 0.1 is done, 0.1.1 ends a day late, 0.2 has not started.
        val done = (2L..7L).map { item(it, "0.1", closed = "2026-03-02T10:00:00Z") }
        store.replaceProjectCache(API, PROJECT, done + (8L..9L).map { item(it, "0.1.1") } + item(10, "0.2"), milestones)
        val html = client.get("/milestones").bodyAsText()
        for (part in listOf(
            "<span class=\"chip chip-done\">done</span>", "<span class=\"chip chip-watch\">at risk</span>",
            "<span class=\"chip chip-error\">spills to 2026-04-16</span> remaining 2", " class=\"bar-error\" role=\"img\"", " class=\"bar-done\" role=\"img\"",
        )) assertTrue(part in html, "$part\n$html")
        // A release that is neither done nor late keeps the colour of the text.
        assertEquals(2, Regex("<svg[^>]* class=\"bar-").findAll(html).count())

        // Three more items in 0.1.1 than its window holds.
        store.replaceProjectCache(API, PROJECT, done + (8L..13L).map { item(it, "0.1.1") }, milestones)
        val overloaded = client.get("/milestones").bodyAsText()
        assertTrue(Regex("<span class=\"chip chip-error\">overloaded \\+\\d+</span> remaining 6").containsMatchIn(overloaded), overloaded)
    }

    /**
     * storage R26: the page says when the history of the tracker was read and when it is to read again; the button reads it and the
     * page says what was settled, or why nothing was.
     */
    @Test
    fun readsTheHistoryOfTheTracker() = pages { client ->
        // The sentence stands under the figures, or alone while the cache holds no release; the button stands beside the title.
        suspend fun line() = Regex("<p(?: class=\"muted\")?>((?:The history|History) of the tracker [^<]*)</p>").find(client.get("/milestones").bodyAsText())?.groupValues?.get(1).orEmpty()
        suspend fun notice() = Regex("<p role=\"status\">([^<]*)</p>").find(client.get("/milestones").bodyAsText())?.groupValues?.get(1)
        assertEquals("The history of the tracker was never read: the days a work item entered its release and its state are those the refreshes saw, its creation at first sight.", line())
        val page = client.get("/milestones").bodyAsText()
        val actions = page.substringAfter("<div class=\"actions\">").substringBefore("</div>")
        assertTrue("<form action=\"/refresh/history\" method=\"post\" id=\"read-history\"><button type=\"submit\">Read the history</button></form>" in actions, actions)
        assertTrue(actions.indexOf("/refresh?back") < actions.indexOf("/refresh/history"), actions)
        fake.addHistory(
            PROJECT, 1,
            labels = listOf(HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-10T08:00:00Z", "state::ready")),
            milestones = listOf(HistoryEvent(3, true, "2026-02-01T08:00:00Z", "0.2")),
        )
        assertEquals(HttpStatusCode.Forbidden, client.form("/refresh/history", origin = "https://elsewhere.example").status)
        assertEquals("/milestones", client.form("/refresh/history").headers[HttpHeaders.Location])
        assertEquals("History read for 1 work item: 1 release entry day settled, 1 stay in a state found, 0 skipped.", notice())
        assertEquals("2026-02-01", store.workItems(API, PROJECT).single().releaseSince)
        assertTrue(Regex("History of the tracker read on \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}\\.").matches(line()), line())

        // Read 36 days before the day of the page: to read again; 29 days before: not yet.
        for ((at, said) in listOf("2026-02-10T12:00:00Z" to ", 36 days ago: read it again.", "2026-02-17T12:00:00Z" to ".")) {
            store.saveSetting(API, PROJECT, "historyReadAt", at)
            assertEquals("History of the tracker read on ${localTime(java.time.Instant.parse(at))}$said", line())
        }

        // The tracker refuses the token: nothing is changed, and the error is logged.
        fake.fault = Fault.Status(401)
        client.form("/refresh/history")
        fake.fault = null
        // What to do about it follows, as after a refresh (providers R46).
        val refused = client.get("/milestones").bodyAsText()
        assertEquals("failed: The history could not be read: the token was refused (HTTP 401). Nothing was changed.", noticeOf(refused))
        assertTrue("<br>The tracker does not accept this token: it may have expired, or lost a character when it was copied. Give another one. <a href=\"/settings#secrets\">Settings</a></p>" in refused, refused)
        assertEquals(listOf("history: The history could not be read: the token was refused (HTTP 401). Nothing was changed."), errors)
        assertEquals("2026-02-17T12:00:00Z", store.setting(API, PROJECT, "historyReadAt"))

        store.replaceProjectCache(API, PROJECT, emptyList(), emptyList())
        client.form("/refresh/history")
        assertTrue("<p role=\"status\">No work item is cached: refresh first.</p>" in client.get("/milestones").bodyAsText())
    }

    /** storage R26: a reading of the history that stopped with an earlier start of HERMES says how far it went, that the figures do not use it yet, and when it goes on. */
    @Test
    fun saysWhereTheReadingStopped() = pages { client ->
        store.saveSetting(API, PROJECT, "history.cut", """{"read":2,"items":3}""")
        val html = client.get("/milestones").bodyAsText()
        assertTrue("The history of the tracker was read for 2 of 3 work items only: the figures do not use it yet. HERMES goes on after the next refresh." in html, html)
    }

    /** forecast R28: the roadmap places the dated releases on one axis, with their load, their overlaps, their gaps and the rebalancing of the overloaded ones. */
    @Test
    fun showsTheRoadmap() = pages { client ->
        fun item(number: Long, milestone: String?, vararg labels: String, closed: String? = null) = WorkItem(
            number, "Title $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = labels.toList(), milestone = milestone, closedAt = closed,
        )
        fun roadmap() = runBlocking { client.get("/milestones").bodyAsText() }.substringAfter("<details class=\"fold\" id=\"roadmap\"><summary>Roadmap").substringBefore("<summary>New release")
        // 6 items closed in the last 12 weeks: 0.5 a week. 0.1.1 has no start, one near-final item and two that remain, in the first state: each weighs 1.
        val done = (2L..7L).map { item(it, "0.1", closed = "2026-03-02T10:00:00Z") }
        val open = listOf(item(8, "0.1.1", "state::ready"), item(9, "0.1.1", "state::review"), item(10, "0.1.1", "state::ready"), item(11, "Later"))
        store.replaceProjectCache(API, PROJECT, done + items + open, milestones)
        val holidays = Workdays.holidaysFor(LocalDate(2026, 3, 18), "FR", "2026-05-15")
        fun capacity(start: LocalDate, due: LocalDate) = Math.round(0.5 * Workdays.businessDaysBetween(start, due, holidays) / 5)
        val html = roadmap()
        // The line of the folded panel says what it holds: the placed releases, the ends of the axis, and what calls for attention.
        assertTrue(html.trimStart().startsWith("<span class=\"muted\">3 releases, from 2026-01-01 to 2026-06-30 · 1 at risk</span></summary>"), html.take(200))
        for (part in listOf(
            "<p>From 2026-01-01 to 2026-06-30. In each bar, the box is the plan of the release, filled as far as its progress; a dashed line runs from its due date to a later projected end; " +
                "the vertical line is the current day, 2026-03-18.</p>",
            "<caption>Roadmap of $PROJECT</caption>", "<td><a href=\"/milestones/0.1.1\" data-local=\"true\">0.1.1</a></td>",
            "role=\"img\" aria-label=\"0.1.1: from 2026-03-18 to 2026-04-15, 33 % done, projected end 2026-04-16\"", "aria-label=\"0.2: from 2026-04-01 to 2026-06-30, 0 % done\"",
            "stroke-dasharray=\"6 4\"", "<h3>Overlaps</h3>", "<li>The projected end of 0.1.1 is 15 days after the start of 0.2.</li>",
            "<h3>Gaps</h3>", "<p class=\"empty\">No gap.</p>", "<h3>Rebalancing</h3>", "<p class=\"empty\">No release is overloaded.</p>",
        )) assertTrue(part in html, "$part\n$html")
        assertEquals(
            listOf(
                listOf("Release", "Start", "End", "Timeline", "Progress", "Load"),
                listOf("0.1", "2026-01-01", "2026-03-31", "", "100 %", "remaining 0, window capacity ${capacity(LocalDate(2026, 1, 1), LocalDate(2026, 3, 31))}"),
                // 19 working days at 0.5 a week: 1.9 for 2 that remain, an excess under half a work item.
                listOf("0.1.1", "2026-03-18 (assumed)", "2026-04-15", "", "33 %", "spills to 2026-04-16 remaining 2, window capacity 2"),
                listOf("0.2", "2026-04-01", "2026-06-30", "", "0 %", "remaining 1, window capacity ${capacity(LocalDate(2026, 4, 1), LocalDate(2026, 6, 30))}"),
            ),
            rows(html),
        )

        // Three more items in 0.1.1, and 0.2 pushed after it with more than its window holds.
        val later = milestones.map { if (it.title == "0.2") it.copy(startDate = "2026-05-04", dueDate = "2026-05-15") else it }
        store.replaceProjectCache(API, PROJECT, done + open + (12L..14L).map { item(it, "0.1.1") } + (15L..17L).map { item(it, "0.2") }, later)
        val overloaded = roadmap()
        assertTrue(" · 2 overloaded" in overloaded.substringBefore("</summary>"), overloaded.take(200))
        for (part in listOf(
            "<td>Carry about 3 work items over to <a href=\"/milestones/0.2\" data-local=\"true\">0.2</a></td>", "<td>Move the due date or add capacity: no later release is placed.</td>",
        )) assertTrue(part in overloaded, "$part\n$overloaded")
        assertEquals(
            listOf(listOf("0.1.1", "2026-03-18 (assumed)", "2026-04-15", "", "17 %", "overloaded +3 remaining 5, window capacity 2"), listOf("0.1.1", "5", "2", "3", "Carry about 3 work items over to 0.2")),
            rows(overloaded).filter { it[0] == "0.1.1" },
        )
        assertEquals(listOf("0.2", "3", "1", "2", "Move the due date or add capacity: no later release is placed."), rows(overloaded).last())

        // No release with work items is dated: nothing to place. No release at all: no roadmap.
        store.replaceProjectCache(API, PROJECT, listOf(item(11, "Later")), listOf(milestones[0]))
        assertTrue(roadmap().trimStart().startsWith("<span class=\"muted\">no release has a start date or a due date</span></summary>"), roadmap())
        assertTrue("<p class=\"empty\">No release that has work items has a start date or a due date: give one a date to place it on the roadmap.</p>" in roadmap(), roadmap())
        store.replaceProjectCache(API, PROJECT, emptyList(), emptyList())
        assertFalse("Roadmap" in client.get("/milestones").bodyAsText())
    }

    /** forecast R26: with start dates but no team throughput no end is projected, and the roadmap says that it cannot tell, not that nothing overlaps; unless no work remains. */
    @Test
    fun saysWhenNoPaceComparesTheStarts() {
        val releases = listOf(Milestone(1, "1.0", true, "2026-04-01", "2026-04-30"), Milestone(2, "2.0", true, "2026-05-01", "2026-05-30"))
        fun open(number: Long, release: String) = WorkItem(number, "Title $number", WorkItemState.OPEN, "", milestone = release)
        store.replaceProjectCache(API, PROJECT, listOf(open(1, "1.0"), open(2, "2.0")), releases)
        val cannot = "HERMES cannot tell: without a team throughput, no end is projected to compare with the next start date."
        pages { client -> assertTrue(cannot in client.get("/milestones").bodyAsText()) }
        val done = listOf("1.0", "2.0").mapIndexed { index, release -> open(index + 1L, release).copy(state = WorkItemState.CLOSED) }
        store.replaceProjectCache(API, PROJECT, done, releases)
        pages { client ->
            val html = client.get("/milestones").bodyAsText()
            assertFalse(cannot in html, html)
            assertTrue("no release is still running at the start of the next one" in html, html)
        }
    }

    /** forecast R26: the table and the roadmap name the same overlaps with the same days, whether the plan or the pace of the team keeps two releases apart; two that overlap have no gap; without a start date to compare with, the roadmap says that HERMES cannot tell. */
    @Test
    fun agreesOnWhatOverlaps() = pages { client ->
        fun item(number: Long, milestone: String, closed: String? = null) = WorkItem(
            number, "Title $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = milestone, closedAt = closed,
        )
        // 6 items closed in the last 12 weeks: 0.5 a week, 10 working days for each that remains.
        val done = (2L..7L).map { item(it, "0.1", closed = "2026-03-02T10:00:00Z") }
        suspend fun check(overlaps: List<String>, gap: String?, remaining: Int, vararg dates: Pair<String?, String?>) {
            val dated = dates.mapIndexed { index, (start, due) -> Milestone(index + 1L, "0.${index + 1}", index > 0, start, due, "") }
            store.replaceProjectCache(API, PROJECT, done + (8L until 8L + remaining).map { item(it, "0.2") } + item(20, "0.3"), dated)
            val html = client.get("/milestones").bodyAsText()
            val table = releaseRows(html).drop(1).flatMap { row -> Regex("overlaps (\\S+) by (\\d+) days?").findAll(row[1]).map { "${row[0]}, ${it.groupValues[1]}: ${it.groupValues[2]}" } }
            val roadmap = Regex("<li>The projected end of (\\S+) is (\\d+) days? after the start of (\\S+)\\.</li>").findAll(html).map { "${it.groupValues[1]}, ${it.groupValues[3]}: ${it.groupValues[2]}" }.toList()
            assertEquals(listOf(overlaps, overlaps), listOf(table, roadmap), html)
            // Neither an overlap nor a gap is denied when no release after the first says when it starts.
            val compares = dates.drop(1).any { it.first != null }
            assertEquals(compares && overlaps.isEmpty(), "<p class=\"empty\">By the projected ends, no release is still running at the start of the next one.</p>" in html, html)
            assertEquals(compares && gap == null, "<p class=\"empty\">No gap.</p>" in html, html)
            assertEquals(if (compares) 0 else 2, Regex("<p class=\"empty\">HERMES cannot tell: no release has a start date to compare with the end of the one before it.</p>").findAll(html).count(), html)
            assertEquals(listOfNotNull(gap), Regex("<li>(Between [^<]+)</li>").findAll(html).map { it.groupValues[1] }.toList(), html)
        }
        val past = "2026-01-01" to "2026-03-31"
        // The plan leaves 19 days between 0.2 and 0.3, and the 5 items of 0.2 take until 2026-06-04.
        check(listOf("0.2, 0.3: 31"), null, 5, past, "2026-03-16" to "2026-04-15", "2026-05-04" to "2026-06-30")
        // The plan has the two together for 25 days, and the one item of 0.2 ends on 2026-04-27; 0.2 waits after 0.1, which is done.
        check(emptyList(), "Between 0.1 and 0.2: 13 days, from 2026-03-31 to 2026-04-13.", 1, past, "2026-04-13" to "2026-05-29", "2026-05-04" to "2026-06-30")
        // No start date, as the milestones of GitHub: nobody said that 0.2 waited for today, nor that 0.3 starts with it.
        check(emptyList(), null, 1, null to "2026-03-06", null to "2026-04-30", null to "2026-06-30")
        check(emptyList(), null, 1, past, null to "2026-04-30", null to "2026-06-30")
        // A maintenance release: 0.2 is declared to start once 0.3 is over, and ends 83 days after 0.3 started.
        check(emptyList(), "Between 0.3 and 0.2: 10 days, from 2026-05-29 to 2026-06-08.", 1, past, "2026-06-08" to "2026-06-30", "2026-03-31" to "2026-05-29")
    }

    /** backlog R16: a creation sends the trimmed title and dates, refreshes the cache and says so; a blank title, a bad date and another origin send nothing; a failure is said. */
    @Test
    fun createsAMilestone() = pages { client ->
        val answer = client.form("/milestones", "title" to "  0.4 ", "startDate" to "", "dueDate" to " 2026-12-31 ", "description" to "Fourth\nrelease")
        assertEquals(HttpStatusCode.SeeOther to "/milestones", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("""{"title":"0.4","due_date":"2026-12-31","description":"Fourth\nrelease"}""", fake.writes.single().body.toString())
        assertEquals(Milestone(5, "0.4", true, null, "2026-12-31", "Fourth\nrelease"), cached().last())
        assertEquals("Release 0.4 created.", client.notice())
        assertEquals(null, client.notice())

        client.form("/milestones", "title" to "   ", "dueDate" to "2026-12-31")
        assertEquals("A release needs a title.", client.failure())
        for (bad in listOf("31/12/2026", "2026-1-1", "soon")) {
            client.form("/milestones", "title" to "0.5", "startDate" to bad)
            assertEquals("A date is written YYYY-MM-DD.", client.failure(), bad)
        }
        assertEquals(HttpStatusCode.Forbidden, client.form("/milestones", "title" to "0.5", origin = "https://elsewhere.example.org").status)
        assertEquals(1, fake.writeAttempts)

        fake.fault = Fault.Status(500)
        client.form("/milestones", "title" to "0.5")
        fake.fault = null
        val failed = client.failure()!!
        assertTrue(Regex("The release could not be saved: .*500.*\\.").matches(failed), failed)
        assertEquals(listOf("milestones: $failed"), errors)
        assertEquals(5, cached().size)
    }

    /** backlog R17: a closing says how many open work items the release keeps, with their list, and nothing without one or without closing. */
    @Test
    fun saysWhatAClosingLeavesOpen() = pages { client ->
        suspend fun said(id: Int, vararg fields: Pair<String, String>): String {
            client.form("/milestones/$id", *fields)
            return Regex("<p role=\"status\">(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(client.get("/milestones").bodyAsText())!!.groupValues[1]
        }
        assertEquals("Release 0.2 changed.", said(2))
        assertEquals("Release 0.3 changed.", said(1, "state" to "close"))
        assertEquals("Release 0.2 changed.<br>1 work item of this release is still open. <a href=\"/work-items?milestone=0.2\">See them</a>", said(2, "state" to "close"))
    }

    /** machine-learning R54: the open releases whose work items are all closed are said above the list, learning off, 5 at most; the button of each opens its form, which closes it once sent. */
    @Test
    fun proposesToCloseADoneRelease() {
        fun closed(number: Long, milestone: String) = WorkItem(number, "Title $number", WorkItemState.CLOSED, "", milestone = milestone, closedAt = "2026-01-05T10:00:00Z", createdAt = "2026-01-02T10:00:00Z")
        fun line(html: String) = Regex("<p class=\"actions\" id=\"to-close\">(.*?)</p>").find(flat(html))?.groupValues?.get(1)
        val done = (2L..3L).map { closed(it, "0.1.1") } + closed(4, "0.1")
        store.replaceProjectCache(API, PROJECT, items + done, milestones)
        val button = "<a href=\"/milestones?edit=4&amp;fill-state=close#filled\" class=\"$LINK_BUTTON\">Close 0.1.1</a>"
        pages { client ->
            assertEquals("<span>Every work item of this release is closed, and the release is still open.</span>$button", line(client.get("/milestones").bodyAsText()))
            val form = client.get("/milestones?edit=4&fill-state=close").bodyAsText().substringAfter(" id=\"filled\"").substringBefore("</form>")
            for (part in listOf("Edit 0.1.1", "HERMES filled this form in: nothing is written until you save.", "<form action=\"/milestones/4\"", "<option value=\"close\" selected=\"selected\">", "value=\"2026-04-15\"")) assertTrue(part in form, "$part\n$form")
            assertFalse("Back to" in form, form)
            // A release already closed has its form, and nothing chosen in it; without "close", there is no form.
            assertFalse("selected=" in client.get("/milestones?edit=3&fill-state=close").bodyAsText().substringAfter(" id=\"filled\"").substringBefore("</form>"))
            assertFalse(" id=\"filled\"" in client.get("/milestones?edit=4&fill-state=reopen").bodyAsText())
        }
        // A tracker that HERMES does not write to has nothing to send.
        val read = object : DeliveryTracker by tracker {
            override val capabilities = tracker.capabilities - Capability.WRITES
        }
        pages(tracker = read) { client -> assertEquals(null, line(client.get("/milestones").bodyAsText())) }
        // Whoever may not send the form reads the page without the line.
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ), "r")))
        pages(roles = roles) { client ->
            val seen = listOf("Admin", "Reader").map { role -> client.get("/milestones") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.let { it.status to (line(it.bodyAsText()) != null) } }
            assertEquals(listOf(HttpStatusCode.OK to true, HttpStatusCode.OK to false), seen)
        }
        val many = (10L..15L).map { Milestone(it, "2.$it", true, null, null, "") }
        store.replaceProjectCache(API, PROJECT, items + many.map { closed(it.id, it.title) }, milestones + many)
        pages { client ->
            val said = line(client.get("/milestones").bodyAsText())!!
            assertTrue(said.startsWith("<span>Every work item of 6 releases is closed, and these releases are still open."), said)
            assertEquals((10..14).map { "Close 2.$it" }, Regex(">(Close [^<]*)</a>").findAll(said).map { it.groupValues[1] }.toList())
        }
    }

    /** backlog R17: a tracker whose parts hold no backlog has the count without the list. */
    @Test
    fun saysWhatIsOpenWithoutAListToOpen() = pages(profile.copy(deliveryTracker = profile.deliveryTracker.copy(parts = Part.entries.toSet() - Part.BACKLOG))) { client ->
        client.form("/milestones/2", "state" to "close")
        assertTrue("<p role=\"status\">Release 0.2 changed.<br>1 work item of this release is still open.</p>" in client.get("/milestones").bodyAsText())
    }

    /** backlog R17: a change sends the title when given, the dates and the description always, and the state asked; the cached items follow; an unknown milestone is 404. */
    @Test
    fun changesAMilestone() = pages { client ->
        val answer = client.form("/milestones/2", "title" to " 0.2.1 ", "startDate" to "", "dueDate" to "2026-07-15", "description" to "", "state" to "close")
        assertEquals(HttpStatusCode.SeeOther to "/milestones", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(
            """PUT /api/v4/projects/example-group%2Fexample-project/milestones/2 {"title":"0.2.1","start_date":"","due_date":"2026-07-15","description":"","state_event":"close"}""",
            fake.writes.single().let { "${it.method} ${it.path} ${it.body}" },
        )
        assertEquals(milestones[1].copy(title = "0.2.1", open = false, startDate = null, dueDate = "2026-07-15", description = ""), cached()[1])
        assertEquals("0.2.1" to "2026-07-15", store.workItems(API, PROJECT).single().let { it.milestone to it.milestoneDueDate })
        // Closed with its open item: a line says so (saysWhatAClosingLeavesOpen).
        assertTrue(client.get("/milestones").bodyAsText().contains("<p role=\"status\">Release 0.2.1 changed.<br>"))

        // A blank title keeps the old one; the state is left alone or reopened.
        client.form("/milestones/2", "title" to " ", "startDate" to "2026-05-01", "dueDate" to "2026-07-15", "description" to "Back", "state" to "reopen")
        assertEquals("""{"start_date":"2026-05-01","due_date":"2026-07-15","description":"Back","state_event":"activate"}""", fake.writes.last().body.toString())
        assertEquals("Release 0.2.1 changed.", client.notice())
        client.form("/milestones/2", "title" to "0.2.1", "dueDate" to "2026-07-15", "state" to "other")
        assertEquals("""{"title":"0.2.1","start_date":"","due_date":"2026-07-15","description":""}""", fake.writes.last().body.toString())
        assertTrue(cached()[1].open)

        val writes = fake.writeAttempts
        for (missing in listOf("/milestones/99", "/milestones/x")) assertEquals(HttpStatusCode.NotFound, client.form(missing, "title" to "x").status, missing)
        client.form("/milestones/2", "dueDate" to "tomorrow")
        assertEquals("A date is written YYYY-MM-DD.", client.failure())
        assertEquals(HttpStatusCode.Forbidden, client.form("/milestones/2", "title" to "x", origin = "https://elsewhere.example.org").status)
        assertEquals(writes, fake.writeAttempts)

        fake.fault = Fault.Status(500)
        client.form("/milestones/2", "title" to "x")
        fake.fault = null
        assertTrue(Regex("The release could not be saved: .*500.*\\.").matches(client.failure()!!))
        assertEquals("0.2.1", cached()[1].title)
        assertEquals(1, errors.size)
    }
}
