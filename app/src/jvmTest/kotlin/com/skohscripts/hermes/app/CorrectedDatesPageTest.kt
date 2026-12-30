package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.PastRelease
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

private const val TODAY = "2026-03-18"

/** The number of the last delivered release, 0.40: another one delivered is one more before the others. */
private const val LAST = 40

/** The corrected dates of a release and where its figures come from (machine-learning R64 to R66), on the pages of a project whose past is known. */
class CorrectedDatesPageTest {
    // The committed example, whose learning is off, without its states: what remains is then the count.
    private val profile = parseProfile(File("../profiles/example.json").readText()).copy(dependencies = null, workQueues = null, categorisation = null)
    private val delivery = profile.deliveryTracker
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val err = mutableListOf<String>()

    /** The profile of a second tracker of the product. */
    private val lib = profile.copy(deliveryTracker = delivery.copy(name = "lib", project = "example-group/example-lib"))

    /**
     * A project that did two work items a week, one of its release and one of none, for as many releases of ten weeks as
     * [delivered], the last one ended the week before today; and the release 1.0, with the work items that are [left], eight or more, its [start] and its [due] date, [created] on a day.
     * The titles of what it did and delivered start with its [mark].
     */
    private fun tracker(settings: DeliveryTrackerSettings, delivered: Int, due: String?, left: Long = 8, start: String? = null, created: String = TODAY, mark: String = ""): GitLabTracker {
        fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"
        fun done(week: Int, number: Long, release: String?) =
            WorkItem(number, "${mark}Done $number", WorkItemState.CLOSED, "", milestone = release, createdAt = "${weeksAgo(400)}T09:00:00Z", closedAt = "${weeksAgo(week)}T09:00:00Z")
        val done = (1..10 * maxOf(delivered, 3)).flatMap { week ->
            val release = ((week - 1) / 10).takeIf { it < delivered }?.let { "${mark}0.${LAST - it}" }
            listOf(done(week, 1000L + week, null), done(week, 2000L + week, release))
        }
        val milestones = (0 until delivered).map { Milestone(LAST - it.toLong(), "${mark}0.${LAST - it}", false, weeksAgo(10 * (it + 1)), null) } + Milestone(50, "1.0", true, start, due)
        val open = (1L..left).map { WorkItem(it, "Open $it", WorkItemState.OPEN, "", milestone = "1.0", createdAt = "${created}T08:00:00Z") }
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(settings.project, done + open, milestones) }
        return GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
    }

    /**
     * The [path] as it is served once the tracker was read, by a record or [recorded] by none, whose past was [replayed] or not
     * yet, on a new installation, to a view [shared] by a link or not; [libDelivered] says what a second tracker of the product delivered, when it has one, and [outside] what a project that the profile does not follow did, in the same base. The past is [forgotten] after a first reading of the page.
     */
    private fun page(path: String, delivered: Int, due: String? = "2026-06-30", recorded: Boolean = true, replayed: Boolean = true, shared: Boolean = false, libDelivered: Int? = null, left: Long = 8, start: String? = null, created: String = TODAY, forgotten: Boolean = false, outside: Int? = null, products: (LocalStore) -> Unit = {}): String {
        val dir = createTempDirectory("corrected-dates-test")
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val roles = RoleStore(store, rounds = 1000)
        val share = ShareLink(store, roles)
        outside?.let {
            // Another profile of the installation recorded it.
            val stranger = profile.copy(deliveryTracker = delivery.copy(project = "neighbours/orchard"))
            openRecord(stranger, dir, err::add, clock, milestones = store::milestones).use { record ->
                runBlocking { refreshCache(tracker(stranger.deliveryTracker, it, due, mark = "Orchard "), store, stranger.deliveryTracker, stranger.tracking(), record) }
            }
        }
        val record = if (recorded) openRecord(profile, dir, err::add, clock, milestones = store::milestones) else null
        val several = libDelivered != null
        val trackers = listOfNotNull(
            Reached(profile, tracker(delivery, delivered, due, left, start, created), writing(profile, store), record, "app".takeIf { several }),
            libDelivered?.let { Reached(lib, tracker(lib.deliveryTracker, it, due), writing(lib, store), record?.of(lib), "lib") },
        )
        products(store)
        record?.products = { store.releaseBook(trackers)?.counts.orEmpty() }
        lateinit var html: String
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    this.share = share
                }
                sharePages(share, Notice())
                milestonesPage(trackers, store, Notice(), err::add, today = { TODAY })
                productPage(trackers, store, Notice()) { LocalDate.parse(TODAY) }
                reportPage(trackers, store) { LocalDate.parse(TODAY) }
                homePage({ installation() }, today = Today(trackers, store, LinkSync(profile, store, trackers.first().dryRun, tracker = trackers.first().tracker), Insights(trackers, store) { LocalDate.parse(TODAY) }, err::add) { LocalDate.parse(TODAY) })
            }
            for (one in trackers) refreshCache(one.tracker, store, one.profile.deliveryTracker, one.tracking(), if (replayed) one.record else null)
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
            share.create()
            // It keeps the cookie of the shared view.
            val client = createClient { install(HttpCookies) }
            if (shared) client.get("/shared/${share.token}")
            suspend fun read() = client.get(path) { if (!shared) header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("Admin")}") }.bodyAsText()
            if (replayed) record?.replay()?.join()
            if (forgotten) {
                read()
                record!!.forget()
                record.replay().join()
            }
            html = read()
        }
        record?.close()
        store.close()
        assertEquals(emptyList(), err)
        return html
    }

    private fun figures(html: String) = Regex("<dl class=\"figures\">.*?</dl>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.value) }.toList()

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { text -> parts.forEach { assertTrue(it in text, "missing: $it\n$text") } }

    /** The panel "Where this comes from" of a page, as a reader sees it once it is open; empty without one. */
    private fun panel(html: String) = visible(html.substringAfter(" id=\"origin\"", "").substringBefore("</details>"))

    /**
     * skeleton R36, R38: the next due date says the corrected cautious date and chance that the page of the release reads first; a shared view, a record turned off and a past
     * that is not read yet leave it the projected end and the chance of the trials. The releases at risk are those of that page.
     */
    @Test
    fun theHomePageSaysWhatThePageOfTheReleaseReadsFirst() {
        fun note(html: String) = visible(html).substringAfter("next due date, 1.0 2026-06-30 ").substringBefore(" Links")
        val corrected = "cautious date, corrected: 2026-06-01 (on time) · chance to be done by 2026-06-30, corrected: 87 %"
        assertTrue(note(page("/", delivered = 5)).startsWith(corrected), note(page("/", delivered = 5)))
        assertParts(page("/milestones/1.0", delivered = 5), "by 2026-06-01 to be cautious. 87 % chance to be done by its due date, 2026-06-30.")
        for (html in listOf(page("/", delivered = 5, shared = true), page("/", delivered = 5, recorded = false), page("/", delivered = 5, replayed = false))) assertTrue(note(html).startsWith("projected end: "), note(html))
        fun atRisk(shared: Boolean) = "at risk 1 1.0" in visible(page("/", delivered = 5, due = "2026-04-20", shared = shared))
        assertEquals(listOf(true, false), listOf(atRisk(shared = false), atRisk(shared = true)))
        // What the page has counted follows the past of the releases, which changes nothing in the cache: without a delivered release, there is no corrected chance.
        val forgotten = note(page("/", delivered = 5, forgotten = true))
        assertTrue(forgotten.startsWith("cautious date, corrected: ") && "chance" !in forgotten.substringBefore("Nothing"), forgotten)
    }

    /** The row of the release 1.0 in the table "Ongoing releases" of a report, from its due date on. */
    private fun ongoing(report: String) = rows(report.substringAfter(">Ongoing releases</h2>")).first { "1.0" in it }.takeLast(5)

    /**
     * forecast R13: for a due date that the pace holds and the past does not, the page of the release, the list, the line of its roadmap, the report and the home page
     * say "at risk", for a project without a delivered release too. A shared view, a record turned off and a past that is not read yet keep the risk of the pace.
     */
    @Test
    fun everyPageRatesTheRiskAsThePageOfTheReleaseReads() {
        val due = "2026-04-20"
        fun risks(read: (String) -> String) = listOf(
            Regex("<span class=\"chip[^\"]*\">([^<]+)</span> · due on").find(read("/milestones/1.0"))!!.groupValues[1], rows(read("/milestones")).first { it[0] == "1.0" }[1],
            // The projected end is before the due date, or the past alone puts it after: the line says the risk, never "late".
            visible(read("/milestones").substringAfter(" id=\"roadmap\"").substringBefore("</summary>")).let { line -> if ("late" in line || "overdue" in line) line else if (line.endsWith(" · 1 at risk")) "at risk" else "ok" },
            ongoing(read("/report")).last().substringBefore(" %").trimEnd { it.isDigit() }.trim(), if ("Nothing is overdue or at risk." in visible(read("/"))) "ok" else "at risk",
        )
        for (delivered in listOf(0, 5)) assertEquals(List(5) { "at risk" }, risks { page(it, delivered, due) }, "$delivered")
        assertTrue("<progress class=\"watch\"" in page("/milestones", delivered = 5, due = due))
        for (kept in listOf<(String) -> String>({ page(it, 5, due, shared = true) }, { page(it, 5, due, recorded = false) }, { page(it, 5, due, replayed = false) })) assertEquals(List(5) { "ok" }, risks(kept))
    }

    /**
     * weekly-report R10: the report gives the corrected cautious date and chance of the page of the release, which count its age from the first work item that
     * entered it once the history of the tracker was read; for a product too. A project without a delivered release has no chance, nor has a due date that has
     * passed, and a shared view has the dates of the pace alone.
     */
    @Test
    fun theReportGivesTheDatesOfThePageOfTheRelease() {
        fun read(path: String, history: Boolean = false, due: String = "2026-04-20", lib: Int? = null, delivered: Int = 5, shared: Boolean = false) =
            page(path, delivered, due, shared = shared, created = "2025-06-02", libDelivered = lib) { store -> if (history) store.saveSetting(delivery.apiUrl, delivery.project, "historyReadAt", "${TODAY}T09:00:00Z") }
        val said = listOf(null to false, null to true, 5 to true).map { (lib, history) ->
            val release = visible(read(if (lib == null) "/milestones/1.0" else "/milestones/app/1.0", history, lib = lib))
            val (cautious, chance) = Regex("by ([0-9-]{10}) to be cautious. ([0-9]+) % chance").find(release)!!.destructured
            val row = ongoing(read("/report", history, lib = lib))
            assertTrue(row[2].endsWith("corrected: $cautious (+${ChronoUnit.DAYS.between(LocalDate.parse("2026-04-20"), LocalDate.parse(cautious))} d)"), "$row")
            assertEquals("at risk $chance % chance to hold its due date", row.last())
            cautious
        }
        assertTrue(said[0] != said[1], "$said")
        assertEquals("at risk", ongoing(read("/report", delivered = 0)).last())
        assertEquals("overdue", ongoing(read("/report", due = "2026-03-10")).last())
        assertEquals(listOf("2026-04-16 (on time)", "8", "ok"), ongoing(read("/report", shared = true)).takeLast(3))
    }

    /** The cautious date of the release 1.0 in the list. */
    private fun cautious(list: String) = rows(list).first { it[0] == "1.0" }[6]

    private val own = "Corrected by what the past releases of this project really took: 5 releases. Public projects count beside them, as much as 5 releases in all."

    /**
     * machine-learning R64: the page of a release gives its corrected dates in a row of their own, and says what they rest on:
     * the five releases that the project delivered. What was left of each one took 1.4, 1.2, then 0.8 times what such releases usually take,
     * which is 39 days for eight open work items and none finished yet: they become 48, and 75 for the cautious date,
     * as the public releases weigh as much as the five.
     * The list gives the cautious one under the current one.
     */
    @Test
    fun showsTheCorrectedDates() {
        val html = page("/milestones/1.0", delivered = 5)
        assertTrue(figures(html)[1].startsWith("median date, corrected 2026-05-05 on time cautious date, corrected 2026-06-01 on time chance to be done by 2026-06-30, corrected 87 %"), figures(html)[1])
        assertParts(html, own)
        val list = page("/milestones", delivered = 5)
        assertTrue(cautious(list).endsWith("corrected: 2026-06-01"), cautious(list))
        assertParts(list, own)
    }

    /**
     * forecast R17: the card of a release starts with its answer, from its corrected dates and chance, and names each row of its
     * figures. Beyond ten years, it gives no date, nor do the panels. Without a corrected chance, that of the trials does not stand beside a corrected date.
     */
    @Test
    fun answersFromTheCorrectedDates() {
        assertParts(
            page("/milestones/1.0", delivered = 5), "With what past releases really took median date, corrected",
            "Probably done around 2026-05-05, and by 2026-06-01 to be cautious. 87 % chance to be done by its due date, 2026-06-30. Today, at the pace of the team progress",
        )
        assertParts(page("/milestones/1.0", delivered = 1, left = 1000), "; the cautious date is more than 10 years away. 0 % chance", "in half of them; in 15 out of 100, it takes more than 10 years.")
        assertParts(
            page("/milestones/1.0?without=1", delivered = 1, left = 1000, start = "2022-01-10"), "No date within 10 years at this pace. 0 % chance to be done by its due date, 2026-06-30.",
            "it takes more than 10 years in half of the cases.", "Without this work item: still more than 10 years away, still 0 % chance to be on time.",
        )
        assertParts(page("/milestones/1.0", delivered = 0), "Probably done around 2026-04-28, and by 2026-08-07 to be cautious. That holds its due date, 2026-06-30.")
    }

    /**
     * machine-learning R64: a project without a delivered release is corrected by public projects, 39 days times 1.04 and
     * times 3.61, and the page says so, and how often the cautious date held for such a project; it has no corrected
     * chance (R65). From the first release on, both count, and the chance shows.
     */
    @Test
    fun saysThatPublicProjectsCorrectAYoungProject() {
        val html = page("/milestones/1.0", delivered = 0)
        assertEquals("median date, corrected 2026-04-28 on time cautious date, corrected 2026-08-07 +38 d", figures(html)[1])
        val sentence = "Corrected by public projects: HERMES knows no delivered release of this project yet. For a project without a delivered release, the cautious date held 74 times out of 100, not 85."
        assertParts(html, sentence)
        assertTrue("What it does not know The past of this project: the correction comes from other projects." in panel(html), panel(html))
        val list = page("/milestones", delivered = 0)
        assertParts(list, sentence)
        assertTrue(cautious(list).endsWith("corrected: 2026-08-07"), cautious(list))
        val one = page("/milestones/1.0", delivered = 1)
        assertParts(one, "Corrected by what the past releases of this project really took: 1 release. Public projects count beside them, as much as 5 releases in all.", "chance to be done by 2026-06-30, corrected")
        assertFalse("74 times" in visible(one), visible(one))
    }

    /** machine-learning R64: the corrected dates change nothing of the current figures; a page whose project is not recorded has these alone, and one read before the end of the first replay says that the corrected ones come. */
    @Test
    fun keepsTheCurrentDates() {
        val html = page("/milestones/1.0", delivered = 5)
        val alone = page("/milestones/1.0", delivered = 5, recorded = false)
        assertTrue("cautious date (P85) 2026-04-16 on time" in figures(alone).single(), figures(alone).single())
        assertEquals(figures(alone), figures(html).take(1))
        assertFalse("orrected" in visible(alone.substringBefore(" id=\"origin\"")))
        assertEquals(cautious(page("/milestones", delivered = 5, recorded = false)), cautious(page("/milestones", delivered = 5)).removeSuffix(" corrected: 2026-06-01"))
        val before = page("/milestones/1.0", delivered = 5, replayed = false)
        assertEquals(figures(alone), figures(before))
        assertParts(before, "HERMES is reading the past releases again: the corrected dates come with the next display of this page.")
    }

    /** machine-learning R65: the corrected chance says how many of the releases given such a chance to end in as many days did, or that they are too few; it is 0 % once the due date has passed. */
    @Test
    fun saysWhatAChanceWasWorth() {
        fun chance(html: String) = figures(html)[1].substringAfterLast("corrected ")
        // The first of the twelve releases had none before it: no chance was given to it.
        val html = page("/milestones/1.0", delivered = 12)
        assertEquals("92 % of 11 past releases given 67 % or more, 11 ended in time", chance(html))
        assertTrue("Of 11 past releases given 67 % or more to end in as many days, 11 did." in panel(html), panel(html))
        assertEquals("87 % too few past releases to say what it is worth", chance(page("/milestones/1.0", delivered = 5)))
        assertEquals("0 %", chance(page("/milestones/1.0", delivered = 12, due = "2026-03-10")))
    }

    /** The panel [id] of a page, from its first tag to its end; empty without one. */
    private fun fold(html: String, id: String) = html.substringAfter("<details class=\"fold\" id=\"$id\"", "").let { rest ->
        // A panel may hold a folded table: its end is that of the last one opened in it.
        var depth = 1
        Regex("<details|</details>").findAll(rest).firstOrNull { tag -> depth += if (tag.value == "<details") 1 else -1; depth == 0 }?.let { rest.substring(0, it.range.first) }.orEmpty()
    }

    /**
     * machine-learning R48: the panel "By when, really?" is closed when the page opens. It gives the days that 10, 50 and 85 % of
     * the outcomes do not exceed, the share of each week, as bars and in a table that adds up to 100 %, and the chance to be done by a day
     * that the address asks, with what it was worth: that of the due date is the corrected chance of the page.
     */
    @Test
    fun saysByWhenReally() {
        fun asked(by: String, delivered: Int = 5) = fold(page("/milestones/1.0?by=$by", delivered), "by-when")
        val closed = fold(page("/milestones/1.0", delivered = 5), "by-when")
        assertFalse(" open" in closed.substringBefore(">"), closed)
        assertParts(closed, "If this release goes as the past ones did, it ends by 2026-03-31 in 1 case out of 10, by 2026-05-05 in half of them, and by 2026-06-01 in 85 out of 100.", "Week of Ends that week Done by its end")
        assertTrue("<form action=\"/milestones/1.0#by-when\" method=\"get\">" in closed && "role=\"status\"" !in closed, closed)
        val weeks = rows(closed).drop(1)
        assertEquals("2026-03-16", weeks.first()[0])
        assertTrue(weeks.last()[0].endsWith(" and later") && weeks.last()[2] == "100 %", "${weeks.last()}")
        assertEquals(100, weeks.sumOf { it[1].removeSuffix(" %").toInt() })
        // The lines of the due date, of the two dates at the pace of the team and of the two corrected ones.
        for (mark in listOf("due 2026-06-30", "P50 2026-04-16", "P85 2026-04-16", "P50 corrected 2026-05-05", "P85 corrected 2026-06-01")) assertTrue(">$mark</text>" in closed, "$mark\n$closed")

        val due = asked("2026-06-30")
        assertTrue(" open" in due.substringBefore(">") && "value=\"2026-06-30\"" in due, due)
        assertParts(due, "87 % chance to be done by 2026-06-30. Too few past releases had such a chance to say what it is worth.")
        assertParts(asked("2026-06-30", delivered = 12), "92 % chance to be done by 2026-06-30. Of 11 past releases given 67 % or more, 11 ended in time.")
        assertParts(asked("2026-03-18"), "No chance to be done by 2026-03-18: the forecast starts on 2026-03-18.")
        assertTrue("<p role=\"alert\">A date is written YYYY-MM-DD.</p>" in asked("soon"))
        // A due date that has passed is on no week.
        val late = fold(page("/milestones/1.0", delivered = 5, due = "2026-03-10"), "by-when")
        assertTrue(">due " !in late && "The due date, 2026-03-10, has passed." in late, late)
        // No chance without a delivered release (R65), so neither shares nor question.
        val young = fold(page("/milestones/1.0?by=2026-06-30", delivered = 0), "by-when")
        assertParts(young, "by 2026-04-28 in half of them, and by 2026-08-07 in 85 out of 100.", "come with the first delivered release of this project: until then, its dates rest on other projects alone.")
        assertFalse("<form" in young || "<svg" in young, young)
        assertEquals("", fold(page("/milestones/1.0?by=2026-06-30", delivered = 5, recorded = false), "by-when"))
    }

    /**
     * machine-learning R49: the panel "What if" is closed when the page opens. The address of a change opens it on one sentence, then the
     * figures of the release as it is beside those of the change, all of the kind that the page reads first: the corrected
     * ones, those of the trials without a record and on a shared page, which has the panel too. An address that changes nothing says so.
     */
    @Test
    fun comparesWhatIf() {
        fun asked(query: String, delivered: Int = 5, due: String? = "2026-06-30", recorded: Boolean = true, shared: Boolean = false) =
            fold(page("/milestones/1.0$query", delivered, due, recorded, shared = shared), "what-if")
        val closed = asked("")
        assertTrue(" open" !in closed.substringBefore(">") && "role=\"status\"" !in closed, closed)
        assertTrue("<form action=\"/milestones/1.0#what-if\" method=\"get\">" in closed, closed)
        assertEquals((1..8).map { "Open $it" }, rows(closed).drop(1).map { it[2] })

        val four = asked("?due=2026-06-30&without=1&without=2&without=3&without=4&without=99")
        assertTrue(" open" in four.substringBefore(">"), four)
        // Half of the work usually takes 31 days in place of 39: far more than half of the time.
        assertParts(four, "Without these 4 work items: 8 days earlier, 90 % chance to be on time instead of 87 %.", "Both columns read the corrected dates: they follow what past releases of that size really took.")
        assertEquals(
            listOf(
                listOf("Figure", "As it is", "With this change"), listOf("Work items remaining", "8", "4"), listOf("Projected end", "2026-04-16", "2026-04-01"),
                listOf("Median date, corrected", "2026-05-05", "2026-04-27"), listOf("Cautious date, corrected", "2026-06-01", "2026-05-18"), listOf("Chance to be on time", "87 %", "90 %"),
            ),
            rows(four.substringBefore("<form")),
        )
        assertEquals(4, Regex("<input[^>]*checked").findAll(four).count())

        assertParts(asked("?due=2026-09-30"), "Due on 2026-09-30: 95 % chance to be on time instead of 87 %.", "Due date 2026-06-30 2026-09-30", "Median date, corrected 2026-05-05 2026-05-05")
        assertParts(asked("?due=2026-09-30", due = null), "Due on 2026-09-30: 95 % chance to be on time.")
        assertParts(asked("?due=2026-09-30&without=8"), "Without this work item, and due on 2026-09-30: 1 day earlier, 95 % chance to be on time instead of 87 %.")
        // Under 3 work items, as many as the public releases showed at least: the same dates.
        assertParts(asked("?" + (1..5).joinToString("&") { "without=$it" }), "Without these 5 work items: 13 days earlier")
        assertEquals(rows(asked("?" + (1..5).joinToString("&") { "without=$it" })).filter { "date, corrected" in it[0] }, rows(asked("?" + (1..7).joinToString("&") { "without=$it" })).filter { "date, corrected" in it[0] })
        assertParts(asked("?" + (1..8).joinToString("&") { "without=$it" }), "Without these 8 work items: nothing remains to do.")
        for (same in listOf("?due=2026-06-30", "?due=", "?without=99")) assertParts(asked(same), "Nothing changes: tick a work item, or type another due date.")
        assertTrue("<p role=\"alert\">A date is written YYYY-MM-DD.</p>" in asked("?due=soon&without=1"))
        // Without a delivered release, no corrected chance: that of the trials does not stand beside corrected dates.
        assertParts(asked("?due=2026-04-20", delivered = 0), "Due on 2026-04-20: the median date is 8 days after it.")

        val query = "?without=1&without=2&without=3&without=4"
        val alone = asked(query, recorded = false)
        assertParts(alone, "Without these 4 work items: 15 days earlier, still 100 % chance to be on time.", "Median date (P50) 2026-04-16 2026-04-01", "Both columns read the dates at the pace of the team")
        assertEquals(visible(alone), visible(asked(query, shared = true)))
    }

    /**
     * machine-learning R49: a scenario changes the open work items alone. Of a release without a start date, whose history was read, the first work item
     * entered it 60 days before the others: taken out, the release is as old, so that its end is that of the same release without any other one.
     */
    @Test
    fun keepsTheAgeWithoutTheFirstWorkItem() {
        val start = LocalDate.parse(TODAY)
        fun item(number: Long, daysAgo: Long) = WorkItem(number, "Open $number", WorkItemState.OPEN, "", milestone = "1.0", createdAt = "2025-01-01", releaseSince = "${start.minusDays(daysAgo)}")
        fun done(week: Long) = WorkItem(100 + week, "Done", WorkItemState.CLOSED, "", createdAt = "2025-01-01", closedAt = "${start.minusWeeks(week)}T09:00:00Z")
        val items = listOf(item(1, 90), item(2, 30), item(3, 30), item(4, 30), item(5, 30)) + (1L..20L).map(::done)
        val day = kotlinx.datetime.LocalDate.parse(TODAY)
        fun ends(historyRead: Boolean, without: Long): Pair<Standing, Any?> {
            val releases = releases(profile, items, listOf(Milestone(1, "1.0", true, null, "2026-12-31")), day, emptyList(), historyRead)
            val row = releases.rows.single()
            val dates = releases.corrected(row, Past(emptyList()), BaseProject("https://tracker.example/api/v4", "group/app"))!!
            return dates.standing to releases.scenario(row, releaseEnd(row, dates)!!, dates.correction, Change(setOf(without))).end
        }
        val (standing, first) = ends(true, 1)
        assertEquals(Standing(5, 90, 0), standing)
        assertEquals(ends(true, 2).second, first)
        // Before the history is read, the day it entered is too often that of its creation: the age is not known.
        assertEquals(Standing(5, null, 0), ends(false, 1).first)
    }

    /**
     * machine-learning R66: the panel "Where this comes from" is closed when the page opens, and gives the four lines of each
     * figure of the page. Without a record, it says that nothing was measured.
     */
    @Test
    fun saysWhereEachFigureComesFrom() {
        val html = page("/milestones/1.0", delivered = 5)
        assertFalse(Regex("<details[^>]* id=\"origin\"[^>]* open").containsMatchIn(html))
        val panel = panel(html)
        val figures = listOf("Projected end", "Cautious date and chances by date (P50, P85, P95)", "Chance to be done by the due date", "Corrected dates", "Corrected chance")
        assertEquals(figures, Regex("<h3>([^<]*)</h3>").findAll(html.substringAfter(" id=\"origin\"").substringBefore("</details>")).map { it.groupValues[1] }.toList())
        for (line in listOf(" Method ", " Data ", " How often it was right here ", " What it does not know ")) assertEquals(5, panel.split(line).size - 1, line)
        for (part in listOf(
            "1.2 for the median date, as half of them went no further, and 1.9 for the cautious one, as 85 % of them went no further.",
            "It has 8 open work items, has no known start, and finished 0 in the last 4 weeks: such a release usually takes 39 days.",
            "A \"What if\" follows what past releases of that size took: it is not a promise of what the team would do.", own,
            "This date held for 1 of the last 5 releases. It was usually within 46 % of the time that the release took (P85: 62 %).",
            "The median date held for 4 of the last 5 releases.", "The cautious date held for 5 of the last 5.",
        )) assertTrue(part in panel, "missing: $part\n$panel")
        for ((start, said) in listOf("2025-12-10" to "started 3 months ago", "2026-02-25" to "started 3 weeks ago", "2026-03-17" to "started 1 day ago", TODAY to "is at its start", "2026-04-01" to "is at its start"))
            panel(page("/milestones/1.0", delivered = 5, start = start)).let { assertTrue("It has 8 open work items, $said, and finished 0" in it, it) }
        val alone = panel(page("/milestones/1.0", delivered = 5, recorded = false))
        assertEquals(3, alone.split("Not measured: HERMES does not record the work items of this project.").size - 1, alone)
        try {
            useLanguage("fr")
            for ((given, part) in listOf(page("/milestones/1.0", delivered = 5, recorded = false) to "pas un changement dans l’équipe", page("/milestones/1.0", delivered = 12) to "encore lire dans l’outil de suivi")) assertTrue(part in panel(given), panel(given))
        } finally {
            useLanguage("en")
        }
    }

    /** machine-learning R66: a project of the base that the profile does not follow is counted where a figure comes from, and neither it, nor its releases, nor its work items are named, on the page of a release as in the list. */
    @Test
    fun neverNamesAnotherProject() {
        for (path in listOf("/milestones/1.0", "/milestones")) {
            val html = page(path, delivered = 2, outside = 3)
            assertTrue("2 of this project, and 3 of 1 other project in 1 tracker." in panel(html), panel(html))
            assertFalse("orchard" in html.lowercase(), html)
        }
    }

    /** machine-learning R64, R66: a view shared by a link shows neither the corrected dates nor the panel, on the page of a release as in the list. */
    @Test
    fun aSharedPageShowsNeither() {
        for (path in listOf("/milestones/1.0", "/milestones")) {
            val html = page(path, delivered = 5, shared = true)
            assertParts(html, "Read-only view, shared by a link.", "2026-04-16")
            assertFalse("orrected" in html || "id=\"origin\"" in html || "id=\"by-when\"" in html, html)
        }
    }

    /**
     * machine-learning R64, R10: each tracker of a product is corrected by its own past and by that of the others, which are named (product R37, R42) and
     * which public projects complete up to 5 releases. A project without a release of its own has no corrected chance (R65), and its panel
     * does not say that its past is known (R66).
     */
    @Test
    fun correctsEachTrackerByItsPast() {
        val html = page("/milestones", delivered = 0, libDelivered = 3)
        assertParts(html, "app: Corrected by what the past releases really took: 0 of this project, and 3 of the other projects of the product (lib: 3). Public projects count beside them, as much as 2 releases in all.", "lib: ${own.replace("5 releases. ", "3 releases. ")}", "Where this comes from · app", "Where this comes from · lib")
        val app = visible(html).substringAfter("Where this comes from · app").substringBefore("Where this comes from · lib")
        assertTrue("What it does not know The past of this project: the correction comes from other projects." in app && "Corrected chance" !in app, app)
        assertParts(
            page("/milestones", delivered = 0, libDelivered = 20),
            "app: Corrected by what the past releases really took: 0 of this project, and 20 of the other projects of the product (lib: 20).",
            "The releases of the other projects weigh as much as 5 releases of this one in all, however many they are: those of the product first, then the others in what is left.",
            "lib: Corrected by what the past releases of this project really took: 20 releases.",
        )
    }

    /**
     * product R35, R42, R67: the dates of a product release are corrected by the past releases of the projects, then by its own from
     * the first delivered product release, which gives it a corrected chance; the page says so of the product. A shared view and a record
     * turned off leave the dates of the trials alone, and the past of a tracker is what it was.
     */
    @Test
    fun correctsTheDatesOfAProductRelease() {
        val (app, other) = delivery.project to lib.deliveryTracker.project
        fun release(name: String, number: Long, title: String) = ProductRelease(0, name, listOf(app, other).map { ReleasePart(delivery.apiUrl, it, PartKind.MILESTONE, number, title) })
        val next = { store: LocalStore -> store.saveProductRelease(release("Next", 50, "1.0")).let {} }
        val both = { store: LocalStore -> next(store).also { store.saveProductRelease(release("Old", 40, "0.40")) } }
        val alone = page("/product/releases/1", delivered = 5, libDelivered = 5, products = next)
        assertParts(
            alone, "Probably done around ", "With what past releases really took", "Corrected by what the past releases really took: 0 of this product, and 10 of 2 projects in 1 tracker.",
            "The share of each week and the chance by a day come with the first delivered release of this product", "Not measured yet: HERMES knows no delivered release of this product.",
            "What it does not know The past of this product: the correction comes from releases of one project. Whether these dates hold as well for a product: they were measured on releases of projects, never on those of a product.",
            "For a project without a delivered release, the cautious date held 74 times out of 100, not 85; it was not measured for a product.",
        )
        assertFalse("30, corrected" in visible(alone))
        val first = page("/product/releases/1", delivered = 5, libDelivered = 5, products = both)
        assertParts(first, "Corrected by what the past releases really took: 1 of this product, and 8 of 2 projects in 1 tracker.", "chance to be done by 2026-06-30, corrected", "The median date held for ", "of the last 1 releases")
        assertParts(first, "Each bar is the share of the outcomes", "Dotted lines: the dates of the trials, each tracker at its own pace.")
        for (html in listOf(page("/product/releases/1", 5, libDelivered = 5, products = both, shared = true), page("/product/releases/1", 5, libDelivered = 5, products = both, recorded = false))) {
            assertParts(html, "Probably done around ", "What if")
            assertFalse("corrected" in visible(html).lowercase(), visible(html))
        }
        assertFalse(" id=\"origin\"" in page("/product/releases/1", 5, libDelivered = 5, products = both, shared = true))
        assertParts(page("/milestones/app/1.0", 5, libDelivered = 5, products = both), "Corrected by what the past releases really took: 5 of this project, and 5 of the other projects of the product (lib: 5).")
    }

    /** product R35: the page of a product release never gives a date before that of the page of one of its trackers, nor a chance above its own; "What if" reads the same dates, so that the work items taken out of this tracker count. */
    @Test
    fun aProductReleaseWaitsForItsTrackers() {
        val both = { store: LocalStore -> store.saveProductRelease(ProductRelease(0, "Next", listOf(delivery, lib.deliveryTracker).map { ReleasePart(it.apiUrl, it.project, PartKind.MILESTONE, 50, "1.0") })).let {} }
        fun dates(html: String) = Regex("Probably done around ([0-9-]{10}), and by ([0-9-]{10}) to be cautious").find(visible(html))!!.destructured.toList()
        fun read(path: String) = page(path, delivered = 5, libDelivered = 1, left = 40, start = "2024-01-01", products = both)
        val part = dates(read("/milestones/app/1.0"))
        val html = read("/product/releases/1")
        // Read as one release, its cautious date would be six weeks before that of app.
        assertEquals(listOf("2027-01-19", "2027-05-13") to listOf("2027-02-08", "2027-05-13"), part to dates(html))
        assertParts(html, "None of these dates comes before that of one of its trackers, and the chance is never above theirs.")
        fun whatIf(path: String, item: String) = visible(read("$path?" + (1..4).joinToString("&") { "without=$item$it" })).substringAfter("With this change").substringBefore("Both columns")
        assertTrue("Cautious date, corrected 2027-05-13 2027-04-29" in whatIf("/product/releases/1", "app%23"))
        assertTrue("Cautious date, corrected 2027-05-13 2027-04-29" in whatIf("/milestones/app/1.0", ""))
    }

    /** machine-learning R64: a refresh that changes nothing replays nothing again, one that changes the project replays it, and "Forget what was learned" leaves no past. */
    @Test
    fun replaysAProjectOnlyWhenItChanged() = runBlocking {
        val dir = createTempDirectory("corrected-dates-test")
        LocalStore.open(dir.resolve("hermes.db"), clock).use { store ->
            openRecord(profile, dir, err::add, clock, milestones = store::milestones)!!.use { record ->
                suspend fun read(delivered: Int): List<PastRelease> {
                    refreshCache(tracker(delivery, delivered, null), store, delivery, profile.tracking(), record)
                    record.replay().join()
                    return record.past!!.past.releases
                }
                val first = read(5)
                assertEquals(5, first.size)
                assertSame(first.first(), read(5).first())
                val more = read(6)
                assertEquals(6, more.size)
                assertTrue(more.none { one -> first.any { it === one } })
                record.forget()
                record.replay().join()
                assertEquals(emptyList(), record.past!!.past.releases)
            }
        }
        assertEquals(emptyList(), err)
    }
}
