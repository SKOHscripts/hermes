package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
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
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What moved since last time, on the pages (machine-learning R50, skeleton R35, weekly-report R7). */
class MovedTest {
    private val today = "2026-12-21"
    private val dir = createTempDirectory("moved-test")
    private val clock = Clock.fixed(Instant.parse("${today}T09:00:00Z"), ZoneOffset.UTC)
    private val store = LocalStore.open(dir.resolve("hermes.db"), clock)
    private val roles = RoleStore(store, rounds = 1000)
    private val err = mutableListOf<String>()
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val payments = example.copy(deliveryTracker = example.deliveryTracker.copy(name = "payments", project = "example-group/payments"))

    @AfterTest
    fun close() = store.close()

    private fun forecast(release: String, day: String, cautious: String?, due: String? = "2027-02-28") =
        RecordedForecast(release, day, cautious, cautious, cautious, scope = 10, done = 2, dueDate = due, correctedP50 = cautious?.let { "${LocalDate.parse(it).minusDays(20)}" }, correctedP85 = cautious)

    /** The fourth work item was created in the week. */
    private fun item(number: Long, release: String? = "3.0", blocked: Boolean = false) =
        RecordedItem(number, "Item $number", "", WorkItemState.OPEN, release = release, createdAt = if (number == 4L) "2026-12-19T08:00:00Z" else "2026-11-02T08:00:00Z", blocked = blocked)

    /** Records in the base what a refresh of each day read of the project of [profile]. */
    private fun seed(profile: Profile, days: Map<String, Pair<List<RecordedItem>, List<RecordedForecast>>>) = LearningStore.open(dir.resolve(LEARNING_FILE)).use { base ->
        val (tracker, project) = profile.deliveryTracker.let { it.apiUrl to it.project }
        for ((day, read) in days) {
            base.recordRefresh(tracker, project, read.first, day, "${day}T08:00:00Z")
            base.recordForecasts(tracker, project, read.second)
        }
    }

    /** The pages over the projects of the [profiles], with what the base holds; `shared` reads one as a view shared by a link does. */
    private fun pages(vararg profiles: Profile, check: suspend (HttpClient, List<Reached>, shared: suspend (String) -> String) -> Unit) {
        val share = ShareLink(store, roles)
        openRecord(profiles.first(), dir, err::add, clock, milestones = store::milestones)!!.use { record ->
            val trackers = profiles.map { Reached(it, InMemoryTracker(emptyList()), writing(it, store), if (it == profiles.first()) record else record.of(it), name = it.deliveryTracker.name.takeIf { profiles.size > 1 }) }
            val milestones = listOf(Milestone(1, "3.0", true, dueDate = "2027-02-28"), Milestone(2, "4.0", true))
            for (one in profiles) store.replaceProjectCache(one.deliveryTracker.apiUrl, one.deliveryTracker.project, listOf(WorkItem(1, "One", WorkItemState.OPEN, "", milestone = "3.0"), WorkItem(2, "Two", WorkItemState.OPEN, "", milestone = "4.0")), milestones)
            testApplication {
                val day = LocalDate.parse(today)
                application {
                    install(RoleGate) {
                        this.roles = this@MovedTest.roles
                        this.share = share
                        severalTrackers = trackers.size > 1
                    }
                    sharePages(share, Notice())
                    homePage({ installation() }, today = Today(trackers, store, LinkSync(profiles.first(), store, trackers.first().dryRun, tracker = trackers.first().tracker), Insights(trackers, store) { day }, err::add) { day })
                    milestonesPage(trackers, store, Notice(), err::add) { today }
                    reportPage(trackers, store) { day }
                }
                record.replay().join()
                roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Links" to roles.role(setOf(Permission.LINKS_READ), "links-password")))
                share.create()
                val admin = "$SESSION_COOKIE=${roles.cookie("Admin")}"
                val viewer = createClient { install(HttpCookies) }
                viewer.get("/shared/${share.token}")
                check(createClient { install(io.ktor.client.plugins.DefaultRequest) { if (HttpHeaders.Cookie !in headers) header(HttpHeaders.Cookie, admin) } }, trackers) { viewer.get(it).bodyAsText() }
            }
        }
        assertEquals(emptyList(), err)
    }

    /** The card of what moved: its heading, then its lines. */
    private fun card(html: String): String? = Regex("<section[^>]* id=\"moved\"[^>]*>(.*?)</section>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
    /** The text of a part of a page, a link being in the sentence that holds it. */
    private fun text(html: String): String = visible(html.replace(Regex("</?a(?: [^>]*)?>"), ""))
    private fun lines(html: String): List<String> = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(card(html).orEmpty()).map { text(it.groupValues[1]) }.toList()

    private val week = mapOf(
        "2026-12-11" to (listOf(item(1), item(2, "4.0")) to listOf(forecast("3.0", "2026-12-11", "2027-02-12"), forecast("4.0", "2026-12-11", "2027-02-01", due = null))),
        "2026-12-17" to (listOf(item(1), item(2, "4.0"), item(3, null)) to listOf(forecast("3.0", "2026-12-17", "2027-02-12"), forecast("4.0", "2026-12-17", "2027-02-01", due = null))),
        "2026-12-20" to (listOf(item(1), item(2, "4.0"), item(3), item(4)) to listOf(forecast("3.0", "2026-12-20", "2027-03-02"), forecast("4.0", "2026-12-20", "2027-02-01", due = null))),
        today to (listOf(item(1, blocked = true), item(2, "4.0"), item(3), item(4)) to listOf(forecast("3.0", today, "2027-03-02"), forecast("4.0", today, "2027-02-15", due = null))),
    )

    /**
     * skeleton R35: the home page starts with what moved (machine-learning R50) since the recorded day before the last one, above its cards, or since the day that the
     * address asks, each line leading to its page; a role reads the lines of its pages, and a shared view has none.
     */
    @Test
    fun theHomePageStartsWithWhatMoved() {
        seed(example, week)
        pages(example) { client, _, shared ->
            val last = client.get("/").bodyAsText()
            assertTrue("What moved since Sunday 2026-12-20" in visible(card(last)!!), card(last))
            assertEquals(listOf("4.0: its cautious date went from 2027-02-01 to 2027-02-15, 10 working days later.", "1 work item is blocked since: #1."), lines(last))
            assertTrue(last.indexOf("id=\"moved\"") < last.indexOf("class=\"card today\""))
            assertTrue("<a href=\"/milestones/4.0\">4.0</a>" in last && "<a href=\"/to-do\">1 work item is blocked</a>" in last, card(last))
            // A Monday: last Friday is the 18th, which nothing recorded, so the day before it.
            val friday = client.get("/?since=friday").bodyAsText()
            assertTrue("What moved since Thursday 2026-12-17" in visible(card(friday)!!), card(friday))
            assertEquals("3.0 no longer holds its due date of 2027-02-28: its cautious date went from 2027-02-12 to 2027-03-02. 2 work items came in.", lines(friday).first())
            assertEquals(3, lines(friday).size)
            assertEquals(listOf("/", "/?since=week"), Regex("<a href=\"(/(?:\\?since=[a-z]+)?)\">").findAll(card(friday)!!).map { it.groupValues[1] }.toList())
            assertTrue("since Friday 2026-12-11" in visible(card(client.get("/?since=week").bodyAsText())!!))
            assertEquals(lines(last), lines(client.get("/?since=anything").bodyAsText()))
            assertEquals(null, card(client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("Links")}") }.bodyAsText()))
            assertEquals(null, card(shared("/")))
        }
    }

    /** skeleton R35: in a product, each line of what moved names its tracker, the one compared with another day is said, and beyond five lines the rest is counted. */
    @Test
    fun namesTheTrackersOfWhatMoved() {
        val shop = example.copy(deliveryTracker = example.deliveryTracker.copy(name = "shop"))
        seed(shop, week)
        fun many(day: String, cautious: String) = listOf(item(1), item(2, "4.0")) to (1..6).map { forecast("$it.0", day, cautious, due = null) }
        seed(payments, mapOf("2026-12-16" to many("2026-12-16", "2027-02-01"), today to many(today, "2027-02-22")))
        pages(shop, payments) { client, _, _ ->
            val html = client.get("/").bodyAsText()
            assertEquals("1.0 · payments: its cautious date went from 2027-02-01 to 2027-02-22, 15 working days later.", lines(html).first())
            assertTrue("<a href=\"/milestones/payments/1.0\">1.0 · payments</a>" in html, card(html))
            assertEquals(6, lines(html).size)
            assertEquals("3 other changes are not shown.", lines(html).last())
            assertTrue("payments: since 2026-12-16." in visible(card(html)!!), card(html))
        }
    }

    /** skeleton R35: on the first day HERMES says when it compares (machine-learning R50); since the dates are counted otherwise, it says so and compares none; when nothing moved, one line says it; without a record, nothing. */
    @Test
    fun saysWhyNothingIsCompared() {
        val quiet = listOf(item(1), item(2, "4.0"))
        pages(example) { client, _, _ -> assertEquals(null, card(client.get("/").bodyAsText())) }
        seed(example, mapOf("2026-12-18" to (quiet to listOf(forecast("3.0", "2026-12-18", "2027-02-12")))))
        pages(example) { client, _, _ -> assertTrue("HERMES compares from the next day on which it reads the tracker" in visible(card(client.get("/").bodyAsText())!!)) }
        seed(example, mapOf(today to (quiet to listOf(forecast("3.0", today, "2027-02-15")))))
        pages(example) { client, _, _ ->
            assertTrue("Nothing moved: no cautious date by 5 working days or more" in visible(card(client.get("/").bodyAsText())!!))
        }
        // What an earlier version recorded: the first refresh of this one was today.
        java.sql.DriverManager.getConnection("jdbc:sqlite:${dir.resolve(LEARNING_FILE)}").use { it.createStatement().executeUpdate("UPDATE learning_meta SET value = substr(value, 1, 2) || '$today' WHERE key LIKE 'forecastMethod %'") }
        pages(example) { client, _, _ ->
            val card = visible(card(client.get("/").bodyAsText())!!)
            assertTrue("No work item came into a release, left one or was blocked." in card && "HERMES can compare the dates that it recorded since $today, not the earlier ones." in card, card)
        }
    }

    /** machine-learning R50: a refresh that records a forecast is told at once. */
    @Test
    fun followsEachRefresh() {
        seed(example, mapOf("2026-12-18" to (listOf(item(1), item(2, "4.0")) to listOf(forecast("3.0", "2026-12-18", null)))))
        pages(example) { client, trackers, _ ->
            val items = listOf(1L to "3.0", 2L to "4.0", 3L to "3.0").map { (number, release) -> WorkItem(number, "Item $number", WorkItemState.OPEN, "", milestone = release, createdAt = if (number == 3L) "2026-12-20T08:00:00Z" else "2026-11-02T08:00:00Z") }
            refreshCache(InMemoryTracker(items, listOf(Milestone(1, "3.0", true), Milestone(2, "4.0", true))), store, example.deliveryTracker, example.tracking(), trackers.single().record)
            assertEquals(listOf("3.0: 1 work item came in."), lines(client.get("/").bodyAsText()))
        }
    }

    /** weekly-report R7: the report says what moved in its period (machine-learning R50), a past one too, from the day before its first one on, without a choice of day; not on a shared view. */
    @Test
    fun theReportSaysWhatMovedInItsPeriod() {
        seed(example, week)
        pages(example) { client, _, shared ->
            val html = client.get("/report").bodyAsText()
            assertTrue("What moved since Friday 2026-12-11" in visible(card(html)!!), card(html))
            assertEquals(3, lines(html).size)
            assertFalse("?since=" in card(html)!!)
            val past = client.get("/report?since=2026-12-11&until=2026-12-17").bodyAsText()
            assertTrue("Nothing moved" in visible(card(past)!!), card(past))
            val from = client.get("/report?since=2026-12-17&until=2026-12-20").bodyAsText()
            assertTrue("What moved since Friday 2026-12-11" in visible(card(from)!!), card(from))
            // Before the first recorded day, and between two of them: nothing was seen in the period.
            for (period in listOf("since=2026-11-01&until=2026-11-08", "since=2026-12-18&until=2026-12-19")) assertEquals(null, card(client.get("/report?$period").bodyAsText()), period)
            assertEquals(null, card(shared("/report")))
        }
    }

    /**
     * machine-learning R50: the page of a release gives its dates week after week beside its due date, by how much the cautious one moved, and, when it
     * recedes, what that was worth on public projects and the way to "What if"; not on a shared view, nor for a release without two weeks of forecasts.
     * The due date is said once, and has a column when it moved.
     */
    @Test
    fun thePageOfAReleaseGivesItsDrift() {
        val start = LocalDate.parse("2026-11-23")
        fun weeks(due: (Long) -> String) =
            (0L..4L).associate { week -> "${start.plusWeeks(week)}".let { it to (listOf(item(1), item(2, "4.0")) to listOf(forecast("3.0", it, "${LocalDate.parse("2027-02-01").plusWeeks(week)}", due(week))) + if (week == 4L) listOf(forecast("4.0", it, "2027-02-01")) else emptyList()) } }
        seed(example, weeks { "2027-02-28" })
        seed(payments, weeks { if (it < 4) "2027-02-28" else "2027-03-31" })
        pages(example) { client, _, shared ->
            val html = client.get("/milestones/3.0").bodyAsText()
            val text = text(html)
            assertTrue("In 4 weeks, its cautious date moved back by 20 working days." in text, text)
            assertTrue("Its end recedes as fast as time passes. \"What if\" shows" in text && "<a href=\"#what-if\">" in html, text)
            assertTrue("On 51 public projects, 55 in 100 of the releases whose end receded so over 4 weeks" in text, text)
            assertTrue("Its due date has stayed on 2027-02-28." in text, text)
            assertTrue(listOf("2026-12-21", "2027-02-09", "2027-03-01") in rows(html), "${rows(html)}")
            assertFalse("How its end moved" in client.get("/milestones/4.0").bodyAsText())
            assertFalse("How its end moved" in shared("/milestones/3.0"))
        }
        pages(payments) { client, _, _ ->
            val html = client.get("/milestones/3.0").bodyAsText()
            assertFalse("Its due date has stayed" in text(html), text(html))
            assertTrue(rows(html).containsAll(listOf(listOf("2026-12-14", "2027-02-02", "2027-02-22", "2027-02-28"), listOf("2026-12-21", "2027-02-09", "2027-03-01", "2027-03-31"))), "${rows(html)}")
        }
    }
}
