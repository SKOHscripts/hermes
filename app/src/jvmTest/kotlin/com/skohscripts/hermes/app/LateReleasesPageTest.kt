package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.testing.ApplicationTestBuilder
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
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TODAY = "2026-03-18"

class LateReleasesPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val notice = Notice()
    private val errors = mutableListOf<String>()
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)

    private var day = LocalDate.parse(TODAY)
    private lateinit var store: LocalStore

    private fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"

    /** The titles of the release that takes what is moved out of 1.0. */
    private val after = Milestone(301, "1.1", true, null, "2027-06-30")

    /**
     * An application on a team that does two work items a week, one of them in a release of [weeks], or [aWeek] of them, for as many releases as it
     * [delivered], and whose release 1.0, [due] on a day, has [left] work items to do, beside [more] open ones. What the suggestions change is computed in [limit] at most.
     */
    private fun pages(
        delivered: Int = 12, due: String = "2026-06-12", left: Long = 60, weeks: (Int) -> Int = { 10 }, aWeek: (Int) -> Int = { 1 }, history: Int = 30, next: Milestone? = after,
        recorded: Boolean = true, replayed: Boolean = true, name: String? = null, roles: (LocalStore) -> RoleStore? = { null },
        more: List<WorkItem> = emptyList(), limit: Duration = 10.seconds, check: suspend ApplicationTestBuilder.(HttpClient, Insights) -> Unit,
    ) {
        val dir = createTempDirectory("late-releases-test")
        val delivery = profile.deliveryTracker
        val store = LocalStore.open(dir.resolve("hermes.db"), clock).also { store = it }
        val record = if (recorded) openRecord(profile, dir, {}, clock, milestones = store::milestones) else null
        fun done(week: Int, number: Long, release: String?) =
            WorkItem(number, "Done $number", WorkItemState.CLOSED, "", milestone = release, createdAt = "${weeksAgo(900)}T09:00:00Z", closedAt = "${weeksAgo(week)}T09:00:00Z")
        val ends = (0 until delivered).runningFold(1) { week, one -> week + weeks(one) }
        val done = (1..maxOf(ends.last(), history)).flatMap { week ->
            val release = ends.indexOfLast { it <= week }.takeIf { it < delivered }
            listOf(done(week, 1000L + week, null)) + (0 until (release?.let(aWeek) ?: 1)).map { done(week, 10_000L * (it + 1) + week, release?.let { "0.${100 - it}" }) }
        }
        val milestones = (0 until delivered).map { Milestone(100 - it.toLong(), "0.${100 - it}", false, weeksAgo(ends[it + 1] - 1), null) } + listOfNotNull(Milestone(300, "1.0", true, null, due), next)
        val open = (1L..left).map { WorkItem(it, "Open $it", WorkItemState.OPEN, "https://gitlab.example.org/i/$it", labels = listOf("state::ready"), milestone = "1.0", milestoneDueDate = due, createdAt = "${TODAY}T08:00:00Z") }
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(delivery.project, done + open + more, milestones, listOf(Member(1, "ana", "Ana Example"))) }
        val tracker = GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(fake), descriptionWrites(profile, store), retries = 0)
        val trackers = listOf(Reached(profile, tracker, writing(profile, store), record, name))
        val insights = Insights(trackers, store, limit) { day }
        val kept = roles(store)
        testApplication {
            application {
                kept?.let { install(RoleGate) { this.roles = it } }
                insightsPage(insights, store, notice)
                backlogEdit(trackers, store, notice, errors::add)
                milestonesPage(trackers, store, notice, errors::add, insights = insights, today = { TODAY })
                backlogPage(trackers, store, notice) { LocalDate.parse(TODAY) }
                toDoPage(trackers, store, notice, insights = insights) { LocalDate.parse(TODAY) }
            }
            refreshCache(tracker, store, delivery, trackers[0].tracking(), if (replayed) record else null)
            if (replayed) record?.replay()?.join()
            insights.signs.compute()
            check(createClient { followRedirects = false }, insights)
        }
        record?.close()
        store.close()
        assertEquals(emptyList(), errors)
    }

    private suspend fun HttpClient.page(path: String = "/insights", cookie: String? = null) = get(path) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>) = submitForm(path, Parameters.build { fields.forEach { (name, value) -> append(name, value) } })

    /** The addresses of the forms that the buttons of a page open. */
    private fun opened(html: String) = Regex("name=\"open\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { text -> parts.forEach { assertTrue(it in text, "missing: $it\n$text") } }

    /** The answers of the check of the releases, before those of the other signs. */
    private fun checked(html: String) = visible(html).substringAfterLast("The release holds too much").substringAfter("for a chance of 85 %. ").substringBefore(" The open work grows")

    /**
     * insights R8: a release that will probably be late is pointed out with its chance, how late its cautious date is, the fewest work items to move, from
     * the end of "To do", and the other date; it says how often such a sign was right, and where. What it promises is what "What if" of the
     * release answers for the same work items. The pages of the releases show it, and "To do" does not.
     */
    @Test
    fun saysWhatToMove() = pages { client, insights ->
        val html = client.page()
        assertParts(
            html, "1.0 has a chance of 38 % to be done by its due date, 2026-06-12.", "As planned, its cautious date is 2026-07-01, 19 days late.",
            "Move #34 , #35 , #36 , #37 , #38 and 22 more to 1.1: its chance becomes 86 %. Or move its due date to 2026-07-01.",
            "Right 52 times of 100 on public projects; without this sign, the same came true 34 times of 100: not measured here yet", "Move 27 work items to 1.1", "Move the due date of 1.0 to 2026-07-01",
        )
        assertEquals((34L..60).toList(), insights.current().insights.single().insight.others.map { it.ref.number })
        assertTrue(checked(html).startsWith("A prediction. On public projects, ") && checked(html).endsWith(" 1 now."), checked(html))
        val whatIf = Regex("href=\"(/milestones/1.0[?]without[^\"]*)\"").find(html)!!.groupValues[1].replace("&amp;", "&")
        assertParts(client.page(whatIf), "Without these 27 work items: 16 days earlier, 86 % chance to be on time instead of 38 %.")
        for (path in listOf("/milestones", "/milestones/1.0")) assertParts(client.page(path), "What HERMES sees 1.0 has a chance of 38 %")
        assertFalse("What HERMES sees" in visible(client.page("/to-do").substringAfter("<main")))
    }

    /**
     * insights R3: the go/no-go of a release says under its checks that it holds too much, with the link to the insights, and its answer stays that of the checks; it says nothing of it
     * once the insight is put aside, nor on the page of another release.
     */
    @Test
    fun saysItUnderTheGoNoGo() = pages(more = waiting) { client, insights ->
        suspend fun gate(release: String) = client.page("/milestones/$release").substringAfter("Go / no-go</h2>").substringBefore("</main>")
        val said = "Beside these checks, HERMES sees: 1.0 has a chance of "
        val gate = gate("1.0")
        assertParts(gate, "NO GO", "no projected slip", said)
        assertTrue("<a href=\"/insights\">What HERMES sees</a>" in gate, gate)
        assertParts(gate("1.1"), "NO GO")
        assertFalse(said in visible(gate("1.1")))
        val late = insights.current().insights.single { it.insight.release != null }
        client.form("/insights/answer", "insight" to "${late.kind} ${late.subject}", "answer" to "later")
        assertFalse(said in visible(gate("1.0")))
    }

    /** insights R15, R18: in a product of several trackers, two releases of the same name are told apart by their tracker, on the insight and on its buttons; the release is a link to its page. */
    @Test
    fun namesTheTrackerOfARelease() = pages(name = "shop") { client, _ ->
        val html = client.page()
        assertParts(html, "1.0 · shop has a chance of 38 % to be done by its due date, 2026-06-12.", "Move the due date of 1.0 · shop to 2026-07-01", "Compare 1.0 · shop with this change")
        assertTrue("<a href=\"/milestones/shop/1.0\">1.0 · shop</a>" in html, html)
    }

    /** #501, planned in 1.0, waits for #502, planned in 1.1, which ends after it. */
    private val waiting = profile.dependencies!!.let { dependencies ->
        fun one(number: Long, release: String, due: String, vararg waitsFor: Long) = WorkItem(
            number, "Open $number", WorkItemState.OPEN, "https://gitlab.example.org/i/$number", labels = listOf("state::ready"), milestone = release, milestoneDueDate = due, createdAt = "${TODAY}T08:00:00Z",
            description = if (waitsFor.isEmpty()) "" else withBlockedBySection(
                "", waitsFor.toList(), emptyMap(), waitsFor.toList(), dependencies.sectionFormat(GitLabTracker.WORK_ITEM_LINK, profile.requestLink), dependencies.steeringMarkers.let { Markers(it.start, it.end) },
            ),
        )
        listOf(one(501, "1.0", "2026-06-12", 502), one(502, "1.1", "2027-06-30"))
    }

    /**
     * insights R5: what the suggestion of a fact changes to its release is what "What if" of the page of this release answers without the same work item; no page
     * waits for it, and it is dropped at once when the work left in the release is no longer the same. Past the time that it may take, HERMES says that it is not computed.
     */
    @Test
    fun saysWhatAFactChangesToItsRelease() {
        pages(left = 3, more = waiting) { client, insights ->
            val before = "As planned, it cannot be done in its release."
            assertTrue(visible(client.page()).substringAfter(before).startsWith(" Move #501 after #502"), visible(client.page()))
            insights.weigh()
            val html = client.page()
            val (days, date, chance, then) = Regex("Without #501 , the cautious date of 1.0 comes ([0-9]+) days earlier, on ([0-9-]+), and its chance to hold its due date goes from ([0-9]+) % to ([0-9]+) %[.]").find(visible(html))!!.destructured
            assertParts(html, "The release that takes it ends later, by days that HERMES does not compute. Compare 1.0 with this change")
            val whatIf = client.page(Regex("href=\"(/milestones/1.0[?]without=501#what-if)\"").find(html)!!.groupValues[1])
            val (was, becomes) = Regex("Cautious date, corrected ([0-9-]+) ([0-9-]+) Chance to be on time $chance % $then %").find(visible(whatIf))!!.destructured
            assertEquals(date to days.toLong(), becomes to ChronoUnit.DAYS.between(LocalDate.parse(becomes), LocalDate.parse(was)))
            client.form("/work-items/bulk", "item" to "3", "milestone" to "1.1")
            assertFalse("Without #501" in visible(client.page()))
            insights.weigh()
            assertEquals(3, insights.current().insights.single().insight.effect!!.left.size)
        }
        pages(left = 3, more = waiting, limit = Duration.ZERO) { client, insights ->
            insights.weigh()
            assertParts(client.page(), "As planned, it cannot be done in its release. Effect on the dates of its release not computed.")
        }
        // Alone in its release, it leaves nothing to do in it.
        pages(left = 0, more = waiting, name = "shop") { client, insights ->
            insights.weigh()
            assertParts(client.page(), "Without shop#501 , nothing remains to do in 1.0 · shop .")
        }
    }

    /** insights R18: without a release that follows, the work is taken out; when half of it is not enough, HERMES says so and gives the date alone, and neither when no date holds within ten years. */
    @Test
    fun saysWhenMovingIsNotEnough() {
        pages(next = null) { client, _ -> assertParts(client.page(), "Take #34 , #35 , #36 , #37 , #38 and 22 more out of it: its chance becomes 86 %.", "Take 27 work items out of 1.0") }
        pages(delivered = 5, due = "2026-04-20", left = 8) { client, _ ->
            val html = client.page()
            assertParts(html, "Taking work out is not enough: without the 4 work items that could move, its chance would be 41 %. Move its due date to 2026-06-01.", "Open 1.0")
            assertEquals(1, opened(html).size)
        }
        pages(delivered = 1, left = 1000) { client, _ ->
            val html = client.page()
            assertParts(html, "its cautious date is more than 10 years away.", "Take work out of it, or give it another due date.", "Open 1.0")
            assertEquals(emptyList(), opened(html))
        }
    }

    /**
     * insights R10: the first button opens the list of the release, its work items ticked and the next release chosen, and the second one the
     * form of the release with the date. Each comes back to the insights once saved, where the release that changed is pointed out no more. A value that the form does not offer is not filled in.
     */
    @Test
    fun fillsTheFormsOfARelease() = pages { client, _ ->
        val (bulk, date) = opened(client.page())
        assertEquals("/milestones?from=insights&edit=300&fill-dueDate=2026-07-01#filled", date)
        val filled = client.page(date)
        val form = filled.substringAfter(" id=\"filled\"").substringBefore("</form>")
        assertParts(form, "HERMES filled this form in: nothing is written until you save.")
        assertTrue("name=\"dueDate\" value=\"2026-07-01\"" in form && "action=\"/milestones/300?from=insights\"" in form, form)
        for (other in listOf("/milestones?edit=300&fill-dueDate=2026-07-01", "/milestones?from=insights&edit=300&fill-dueDate=soon", "/milestones?from=insights&edit=9&fill-dueDate=2026-07-01")) assertFalse("id=\"filled\"" in client.page(other), other)

        val list = client.page(bulk)
        fun ticked(html: String) = Regex("<input[^>]*name=\"item\" value=\"([0-9]+)\"[^>]*checked").findAll(html).map { it.groupValues[1].toLong() }.toList()
        assertEquals((34L..60).toList(), ticked(list).sorted())
        val panel = list.substringAfter(" id=\"bulk-edit\"")
        assertTrue(panel.substringBefore(">").contains("open") && "<option value=\"1.1\" selected=\"selected\">" in panel, panel)
        assertParts(panel, "27 selected", "HERMES filled this form in: nothing is written until you save.")
        assertTrue(ticked(client.page(bulk.replace("from=insights&", ""))).isEmpty())
        assertFalse("selected=\"selected\"" in client.page("/work-items?from=insights&fill-milestone=9.9").substringAfter(" id=\"bulk-edit\""))

        val sent = Regex("<form action=\"(/work-items/bulk[^\"]*)\"").find(list)!!.groupValues[1].replace("&amp;", "&")
        val answer = client.form(sent, *(ticked(list).map { "item" to "$it" } + ("milestone" to "1.1")).toTypedArray())
        assertEquals("/insights", answer.headers[HttpHeaders.Location])
        assertParts(client.page(), "Changed: 27.", "Nothing to point out.")
        assertEquals("/insights", client.form("/milestones/300?from=insights", "title" to "1.0", "dueDate" to "2026-07-01").headers[HttpHeaders.Location])
    }

    /**
     * insights R13: a suggestion whose button was pressed is followed once the tracker shows that work left the release, with the chance of the day of the answer and that of the day it was seen; the day after its
     * due date, the page says when it was done and counts it. One put aside is judged in the same way, on what was left that day.
     */
    @Test
    fun saysWhatCameOfARelease() {
        suspend fun HttpClient.told() = page().substringAfter("id=\"insights-outcomes\"", "").substringBefore("</details>")
        suspend fun HttpClient.answer(answer: String, vararg more: Pair<String, String>) = form("/insights/answer", "insight" to Regex("name=\"insight\" value=\"([^\"]*)\"").find(page())!!.groupValues[1], "answer" to answer, *more)
        val delivery = profile.deliveryTracker
        /** The cache on the [now], once the work items left in 1.0 that are [done] were closed on 2026-06-10. */
        suspend fun Insights.later(now: String, done: (Long) -> Boolean) {
            store.replaceProjectCache(
                delivery.apiUrl, delivery.project, store.workItems(delivery.apiUrl, delivery.project).map { if (it.milestone == "1.0" && done(it.number)) it.copy(state = WorkItemState.CLOSED, closedAt = "2026-06-10T09:00:00Z") else it },
                store.milestones(delivery.apiUrl, delivery.project),
            )
            day = LocalDate.parse(now)
            outcomes.follow()
        }
        val said = "2026-03-18 · The release holds too much 1.0 has a chance of 38 % to be done by its due date, 2026-06-12. As planned, its cautious date is 2026-07-01, 19 days late."
        pages { client, insights ->
            assertEquals("", client.told())
            client.answer("applied", "open" to opened(client.page()).first())
            insights.outcomes.follow()
            assertParts(client.told(), "$said The form was opened that day. HERMES will say after 2026-06-12 what came of it.")
            assertFalse("Hoped for" in client.told() || " open=" in client.told().substringBefore(">"), "nothing is known yet")
            client.form("/work-items/bulk", *((34..60).map { "item" to "$it" } + ("milestone" to "1.1")).toTypedArray())
            insights.signs.compute()
            insights.outcomes.follow()
            assertParts(client.told(), "$said 27 work items had left it on 2026-03-18. Its chance was then 86 %. HERMES will say")
            insights.later("2026-06-13") { true }
            assertParts(
                client.told(), "Hoped for: nothing is left in the release on its due date. Followed: 1 of 1. This says what came after, not why:",
                "Its chance was then 86 %. It was done on 2026-06-10, by its due date, 2026-06-12. As hoped.",
            )
            assertTrue(" open=" in client.told().substringBefore(">"), client.told())
        }
        day = LocalDate.parse(TODAY)
        pages { client, insights ->
            client.answer("later")
            insights.later("2026-06-13") { it > 2 }
            assertParts(client.told(), "Put aside: 0 of 1.", "$said Put aside, \"Later\". On its due date, 2026-06-12, 2 work items were left in it. Not as hoped.")
        }
    }

    /** insights R10: whoever may not change the releases does not have the button of the date, and has that of the work items. */
    @Test
    fun givesTheButtonsOfTheRole() {
        lateinit var kept: RoleStore
        val planner = listOf(Permission.DELIVERY_READ, Permission.WORK_ITEMS_WRITE)
        pages(roles = { store -> RoleStore(store, rounds = 1).also { kept = it }.apply { save(mapOf("Admin" to role(Permission.entries, "a"), "Planner" to role(planner, "p"))) } }) { client, _ ->
            assertEquals(listOf(2, 1), listOf("Admin", "Planner").map { opened(client.page(cookie = "$SESSION_COOKIE=${kept.cookie(it)}")).size })
        }
    }

    /** insights R6: a release stays pointed out, since the same day, while the signs are drawn again, and leaves at once when its work is no longer the same. */
    @Test
    fun keepsAReleaseWhileItIsReadAgain() = pages { client, insights ->
        suspend fun late() = insights.current().insights.map { it.insight.release!!.title to it.since }
        val seen = listOf("1.0" to LocalDate.parse(TODAY))
        assertEquals(seen, late())
        client.form("/work-items/1001", "addLabels" to "docs")
        assertFalse(insights.signs.now().second)
        assertEquals(seen, late())
        client.form("/work-items/bulk", "item" to "7", "milestone" to "1.1")
        assertEquals(emptyList(), late())
        insights.signs.compute()
        assertEquals(seen, late())
        assertEquals(59, insights.current().insights.single().insight.release!!.left.size)
    }

    /** insights R6: a past that is read again once the pages are open draws the signs again by itself, without a change of the cache. */
    @Test
    fun followsThePastOfTheReleases() = pages(replayed = false) { client, insights ->
        application { followInsights(insights, errors::add, 1.milliseconds) }
        assertEquals("Not checked yet: HERMES is reading the past releases again.", checked(client.page()))
        // The base holds nothing of the project: its past is read, and empty.
        insights.trackers[0].record!!.replay().join()
        withContext(Dispatchers.Default) { withTimeout(20.seconds) { while (SignUnread.READING in insights.signs.now().first!!.unread.values) delay(5.milliseconds) } }
        assertTrue(checked(client.page()).startsWith("Not checked: this project has no past release to learn from yet, of 8 work items at least done over 14 days at least."))
    }

    /** insights R17: a prediction needs the history of the work items, 60 of them, a delivered release, and the reading of the past: without one of them the page says which. */
    @Test
    fun saysWhyNothingIsPredicted() {
        pages(recorded = false) { client, _ -> assertEquals("Not checked: HERMES does not record the work items of this project, so it knows no past release (key learning.record). Settings", checked(client.page())) }
        pages(replayed = false) { client, _ -> assertEquals("Not checked yet: HERMES is reading the past releases again.", checked(client.page())) }
        pages(delivered = 1, left = 5, history = 10) { client, _ -> assertEquals("Not checked: a prediction needs 60 work items at least.", checked(client.page())) }
        pages(delivered = 0) { client, _ -> assertEquals("Not checked: this project has no past release to learn from yet, of 8 work items at least done over 14 days at least. The chance to hold a date comes with the first one.", checked(client.page())) }
    }

    /** insights R7, R9: in a project whose big releases were done in two weeks and the small ones in ten, the chances say the reverse of what happened: the kind is not shown there, and the page says what it was worth. */
    @Test
    fun saysWhyAKindIsHidden() = pages(delivered = 60, weeks = { if (it % 2 == 0) 4 else 10 }, aWeek = { if (it % 2 == 0) 10 else 1 }) { client, _ ->
        val html = client.page()
        assertFalse("has a chance of" in visible(html), html)
        assertTrue(checked(html).endsWith("those of 50 % or more 34 times. Not shown: right 29 times of 59 here, less than once in two."), checked(html))
    }
}
