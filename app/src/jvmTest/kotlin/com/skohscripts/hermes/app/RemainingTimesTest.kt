package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.CLOSING
import com.skohscripts.hermes.core.learning.LEAVING
import com.skohscripts.hermes.core.learning.StayTrial
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Prediction
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TODAY = "2026-03-18"

/** The time that remains of a work item, on its form, on the stuck work items and on "To do" (machine-learning R20). */
class RemainingTimesTest {
    private val text = File("../profiles/example.json").readText()
    private val example = parseProfile(text).copy(categorisation = null, learning = LearningSettings(enabled = true))
    private val settings = example.deliveryTracker
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val err = mutableListOf<String>()
    private var dir = createTempDirectory("remaining-times-test")

    private fun ago(days: Int) = "${LocalDate.parse(TODAY).minusDays(days.toLong())}"

    /** A work item created 200 days ago that entered "state::doing" so many days ago, `null` for one that never did, and was closed there [closed] days ago. */
    private class Lived(val number: Long, val entered: Int?, val closed: Int? = null)

    /** [count] past work items, one a week, each closed after the days that its number gives in "state::doing". */
    private fun past(count: Int, days: (Int) -> Int) = (1..count).map { (it * 7).let { closed -> Lived(100L + it, closed + days(it), closed) } }

    private val open = listOf(Lived(1, 3), Lived(2, 40), Lived(3, null))

    private fun tracker(items: List<Lived>): GitLabTracker {
        val fake = FakeGitLab(TEST_TOKEN)
        fake.addProject(settings.project, items.map { one ->
            WorkItem(
                one.number, "Work item ${one.number}", if (one.closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = if (one.entered == null) emptyList() else listOf("state::doing"),
                createdAt = "${ago((one.entered ?: 0) + 20)}T08:00:00Z", closedAt = one.closed?.let { "${ago(it)}T08:00:00Z" },
            )
        })
        for (one in items) one.entered?.let { fake.addHistory(settings.project, one.number, labels = listOf(HistoryEvent(one.number, true, "${ago(it)}T09:00:00Z", "state::doing"))) }
        return GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(fake), retries = 0)
    }

    private inner class Pages(val client: HttpClient, private val opened: Record?) {
        val record get() = opened!!

        suspend fun get(path: String) = client.get(path).bodyAsText()
        /** What a page shows on a wide window: each value once. */
        suspend fun said(path: String) = visible(get(path).replace(FOLDED, ""))
    }

    /** Runs [check] on the pages of an installation, once the work items of the project and, with [history], their past were read. */
    private fun pages(items: List<Lived>, profile: Profile = example, history: Boolean = true, recorded: Boolean = true, shared: Boolean = false, name: String? = null, check: suspend Pages.() -> Unit) {
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val record = if (recorded) openRecord(profile, dir, err::add, clock, milestones = store::milestones) else null
        val roles = RoleStore(store, rounds = 1000)
        val share = ShareLink(store, roles)
        val tracker = tracker(items)
        val trackers = listOf(Reached(profile, tracker, writing(profile, store), record, name))
        testApplication {
            application {
                if (shared) install(RoleGate) {
                    this.roles = roles
                    this.share = share
                }
                sharePages(share, Notice())
                val day = { LocalDate.parse(TODAY) }
                backlogPage(trackers, store, Notice(), today = day)
                backlogEdit(trackers, store, Notice(), err::add) { TODAY }
                toDoPage(trackers, store, Notice(), today = day)
                trainingPage(trackers, store, dir.resolve("profile.json").also { Files.writeString(it, text) }, Notice()) { TODAY }
            }
            refreshCache(tracker, store, settings, profile.tracking(null), record)
            if (history) backfillHistory(tracker, store, settings, profile.dependencies, profile.requestLink, record)
            record?.replay()?.join()
            val client = createClient { install(HttpCookies) }
            if (shared) {
                roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
                share.create()
                client.get("/shared/${share.token}")
            }
            Pages(client, record).check()
        }
        record?.close()
        store.close()
    }

    private fun <T> base(read: (LearningStore) -> T): T = LearningStore.open(dir.resolve(LEARNING_FILE)).use(read)

    private fun assertParts(shown: String, vararg parts: String) = parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") }

    /** What the form says of the time that remains: under its title, before its panel and its fields. */
    private fun form(shown: String) = shown.substringAfter("Back to the work items ").substringBefore(" Where this comes from").substringBefore(" Workflow state")

    /**
     * machine-learning R2, R12, R14, R20, R66: the form of a work item says when it will probably leave its state, then when it will be closed if
     * that is near, each marked "learned", with what such days were worth and what they rest on. A work item without a state has the closing alone.
     * "Where this comes from" gives the method, and the last ones to leave the state after a longer stay. One that left it more than 730 days ago is
     * neither counted nor named, and says nothing when it is alone.
     */
    @Test
    fun saysWhatRemainsOnTheForm() {
        val old = Lived(99, 900, 800)
        pages(open + past(8) { 5 + it } + old) {
            val closes = "learned One chance in two that it is closed by 2026-04-20, less than 8 in 10 within 180 days. " +
                "Measured on 12 public projects, not here yet: 0 of 50 cases, 0 of 10 work items. There, the second day held 83 times out of 100. " +
                "It rests on 8 closed work items of this project, and on public projects, which count as much as 10 work items at each age."
            val worth = "Measured on 17 public projects, not here yet: 0 of 50 cases, 0 of 10 work items. There, the second day held 90 times out of 100. " +
                "It rests on 8 past stays in this state, and on public projects, which count as much as 10 stays at each age."
            val young = said("/work-items/1/edit")
            assertEquals("learned state::doing for 3 days. One chance in two that it leaves this state by 2026-03-27, less than 85 in 100 within 180 days. $worth $closes", form(young))
            assertParts(
                young.substringAfter("Where this comes from"),
                "Time until a work item leaves its state Method At each age, the share of the past stays in this state", "what is older than 730 days does not count", "Trained on 2026-03-18, seed 1234.",
                "The last ones to leave it after a longer stay: #101 after 6 days, #102 after 7 days, #103 after 8 days, #104 after 9 days, #105 after 10 days.",
                "Time until a work item is closed Method", "A closing counts whatever its reason, a refusal included.", "neither its text, its labels nor who works on it count",
            )
            assertEquals("learned state::doing for 40 days. Less than one chance in two that it leaves this state within 180 days. $worth", form(said("/work-items/2/edit")))
            assertEquals(closes, form(said("/work-items/3/edit")))
            assertFalse("learned" in said("/work-items/101/edit"))
        }
        dir = createTempDirectory("remaining-times-test")
        pages(open + old) { assertFalse("learned" in said("/work-items/1/edit")) }
        assertEquals(emptyList(), err)
    }

    /** product R42: in a product of several trackers, "Where this comes from" names the one whose past gives the days, for both of them; alone, it says no more than before. */
    @Test
    fun namesTheTrackerThatTeaches() {
        val said = "Only the past work items of app count, not those of the other trackers of the product."
        pages(open + past(8) { 5 + it }, name = "app") {
            val origin = said("/work-items/app/1/edit").substringAfter("Where this comes from")
            assertEquals(3, origin.split(said).size, origin)
        }
        dir = createTempDirectory("remaining-times-test")
        pages(open + past(8) { 5 + it }) { assertFalse("Only the past work items" in said("/work-items/1/edit")) }
    }

    /** product R76: for a tracker that gives no days, the form, the list and "To do" are what they are with learning off, and nothing is recorded (machine-learning R20). */
    @Test
    fun saysNothingWithoutTheDates() {
        val paths = listOf("/work-items/1/edit", "/work-items", "/to-do")
        var off = emptyList<String>()
        pages(open + past(8) { 5 + it }, example.copy(learning = null)) { off = paths.map { said(it) } }
        dir = createTempDirectory("remaining-times-test")
        pages(open + past(8) { 5 + it }, example.copy(deliveryTracker = settings.copy(dates = false))) { assertEquals(off, paths.map { said(it) }) }
        assertEquals(emptyList(), base { base -> listOf(LEAVING, CLOSING).flatMap { base.predictions(settings.apiUrl, settings.project, it) } })
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R20: the stuck work items have the two days, with what they were worth and a link to "Training"; the lines in progress of
     * "To do" have the sentence, that its copies leave out. What was shown is recorded once (R19).
     */
    @Test
    fun saysWhatRemainsInTheLists() {
        pages(open + past(8) { 5 + it }) {
            assertParts(
                said("/work-items"),
                "Age Level One chance in two to leave it by 85 in 100 by #2 Work item 2 state::doing 40 d beyond the 85th percentile of the delivery time beyond 180 days beyond 180 days #1 Work item 1 state::doing 3 d within bounds of the delivery time 2026-03-27 beyond 180 days",
                "learned The two days when each work item will probably have left its state, counted from its age in it. Measured on 17 public projects",
            )
            val toDo = get("/to-do")
            assertParts(visible(toDo), "#1 Work item 1 learned state::doing for 3 days. One chance in two that it leaves this state by 2026-03-27", "#3 Work item 3 Inconsistencies", "as a mail shows it, without the lines marked \"learned\":")
            // Both copies take out what bears the mark of the other.
            assertEquals(2, Regex("<span data-full-only=\"\" data-brief-only=\"\" style=\"--fill: #E5E5EA; --text-2: #636366;\">").findAll(toDo.substringBefore("<script>")).count())
        }
        assertEquals(
            listOf(Prediction("1", TODAY, """{"first":9,"second":null,"state":"state::doing"}"""), Prediction("2", TODAY, """{"first":null,"second":null,"state":"state::doing"}""")),
            base { it.predictions(settings.apiUrl, settings.project, LEAVING) },
        )
        assertEquals(emptyList(), err)
    }

    /** machine-learning R1, R20: with learning off, the form, the list and "To do" are byte for byte what they are without a record; a view shared by a link has nothing learned. */
    @Test
    fun saysNothingWithLearningOff() {
        val paths = listOf("/work-items/1/edit", "/work-items", "/to-do")
        var off = emptyList<String>()
        pages(open + past(8) { 5 + it }, example.copy(learning = null)) {
            off = paths.map { get(it) }
            for (html in off) assertFalse("learned" in visible(html), html)
            record.learn(true)!!.join()
            for (path in paths) assertParts(said(path), "learned")
            record.learn(false)
            assertEquals(off, paths.map { get(it) })
        }
        dir = createTempDirectory("remaining-times-test")
        pages(open + past(8) { 5 + it }, recorded = false) { assertEquals(off, paths.map { get(it) }) }
        dir = createTempDirectory("remaining-times-test")
        pages(open + past(8) { 5 + it }, shared = true) { assertFalse("learned" in said("/work-items")) }
        assertEquals(emptyList(), err)
    }

    /**
     * forecast R23: from 20 past stays in its state on, the form of a work item and the list of the stuck ones say how its days there compare
     * with them and with those that go on, whether learning is on or off; the days learned come after, without the age again. An older work item within
     * bounds comes last. When more than one stay in 10 is not over yet, they say it in place of the day.
     */
    @Test
    fun comparesTheAgeWithThePastStays() {
        // They stayed 6 to 25 days, and were closed there.
        val items = open + past(20) { 5 + it }
        val old = "state::doing for 40 days: unusually long. 9 stays in 10 in this state are over by day 24, half of them by day 16 (20 past stays, 2 still going on)."
        val young = "state::doing for 3 days: within bounds. 9 stays in 10 in this state are over by day 24, half of them by day 16 (20 past stays, 2 still going on)."
        pages(items) {
            assertTrue(form(said("/work-items/2/edit")).startsWith("$old learned "), said("/work-items/2/edit"))
            assertTrue(form(said("/work-items/1/edit")).startsWith("$young learned One chance in two that it leaves this state by "), said("/work-items/1/edit"))
            assertFalse("stays in 10" in said("/work-items/3/edit") || "stays in 10" in said("/work-items/101/edit"))
        }
        dir = createTempDirectory("remaining-times-test")
        pages(items, recorded = false) {
            assertEquals(listOf(old, young), listOf(2, 1).map { form(said("/work-items/$it/edit")) })
            assertParts(
                said("/work-items"),
                "Stuck work items: 1 unusually long, 0 beyond the 85th percentile, 0 beyond the median, 1 within bounds. Each one is compared with the past stays in its state, and with those that go on, counted up to today; with fewer than 20 past stays, with the delivery time (85 % within ",
                "Level #2 Work item 2 state::doing 40 d unusually long 9 stays in 10 are over by day 24 (20 past stays) #1 Work item 1 state::doing 3 d within bounds 9 stays in 10 are over by day 24 (20 past stays)",
            )
        }
        dir = createTempDirectory("remaining-times-test")
        pages(items + Lived(4, 40) + Lived(5, 40), recorded = false) {
            assertEquals("state::doing for 40 days: beyond the 85th percentile. More than one stay in 10 in this state is not over yet: no usual end here (20 past stays, 4 still going on).", form(said("/work-items/2/edit")))
            assertParts(said("/work-items"), "40 d beyond the 85th percentile more than one stay in 10 is not over yet: no usual end here (20 past stays)")
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R11, R61, R62: with 50 cases of 10 work items, the pages give the measure made on the project, and "Training" its verdict, one line a
     * use. Days that beat no simple count are not shown, and the form says why, under the count of the past stays; "To do" says nothing.
     */
    @Test
    fun showsWhatWasProvenHere() {
        pages(open + past(140) { if (it % 2 == 0) 4 else 100 }) {
            assertParts(form(said("/work-items/1/edit")), "by 2026-03-23, 85 in 100 by 2026-06-23. On this project, when a second day was given, it held 100 times out of 100 (735 cases in all, 59 past work items).", "is closed by 2026-04-27, about 8 in 10 by 2026-06-23.")
            assertParts(said("/work-items/1/edit"), "Over these cases, it was 60 % closer to what happened than the best of three simple counts.")
            assertParts(
                said(TRAINING_PAGE),
                "better here Time until a work item leaves its state: over 59 past work items of this project (735 cases), beside the best of three simple counts, the learned days were 60 % closer (from 53 % closer to 69 % closer). When a second day was given, it held 100 times out of 100.",
                "better here Time until a work item is closed: over 53 past work items",
            )
        }
        // Enough work items, too few cases.
        assertTrue("21 of 50 cases, 10 of 10 work items" in publicDays("remaining.leaves", StayTrial(21, 13, null, null, null)))
        dir = createTempDirectory("remaining-times-test")
        // One chance in 20 to be closed each day, whatever the age: what the others still took says as much.
        val random = Random(7)
        pages(open + past(140) { 1 + (ln(1 - random.nextDouble()) / ln(0.95)).toInt() }) {
            val refused = "Time until a work item leaves its state: not shown. On your past work items, it did not come clearly closer to what happened than a simple count (average error: "
            assertTrue(form(said("/work-items/1/edit")).startsWith("state::doing for 3 days: within bounds. 9 stays in 10 in this state are over by day "), said("/work-items/1/edit"))
            assertParts(form(said("/work-items/1/edit")), " still going on). $refused")
            assertTrue(Regex("within bounds 9 stays in 10 are over by day \\d+ \\(\\d+ past stays\\) ${Regex.escape(refused)}") in said("/work-items"), said("/work-items"))
            assertFalse("learned" in said("/to-do"))
            assertParts(said(TRAINING_PAGE), "not shown Time until a work item leaves its state: over ")
        }
        assertEquals(emptyList(), err)
    }

    /** machine-learning R20, R57: while the history of the tracker is half read, the time to leave a state waits for the rest, and "Training" says so; a profile that names no state has the closing alone. */
    @Test
    fun waitsForTheWholeHistory() {
        pages(open + past(8) { 5 + it }, history = false) {
            record.readWaiting(tracker(open + past(8) { 5 + it }), limit = 3)
            record.replay().join()
            assertParts(said(TRAINING_PAGE), "Time until a work item leaves its state: not measured yet, as HERMES is still reading the past of this project in its tracker.", "shown Time until a work item is closed: measured on 12 public projects")
            assertFalse("leaves this state" in said("/work-items/1/edit"))
            record.readWaiting(tracker(open + past(8) { 5 + it }))
            record.replay().join()
            assertParts(said(TRAINING_PAGE), "shown Time until a work item leaves its state: measured on 17 public projects")
        }
        dir = createTempDirectory("remaining-times-test")
        pages(open + past(8) { 5 + it }, example.copy(dependencies = null, workQueues = null)) {
            assertParts(said(TRAINING_PAGE), "Time until a work item leaves its state: needs workflow states, and the settings of this project name none.", "shown Time until a work item is closed: ")
            assertTrue(form(said("/work-items/1/edit")).startsWith("learned One chance in two that it is closed by"))
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R13, R19: what a page said is settled on the second day it gave, whether the work item has moved or not. From 30 work items on, the
     * page says for how many the second day held, and marks the days "unreliable" when they are not 70 to 95 %.
     */
    @Test
    fun judgesTheDaysThatItShowed() {
        val items = open + past(40) { 10 }
        // Each closed a week after the one before, ten days after it entered its state: said on its third day.
        fun shown(held: Int) = base { base ->
            for (one in 1..30) base.recordPrediction(settings.apiUrl, settings.project, LEAVING, "${100 + one}", ago(7 * one + 8), """{"first":3,"second":${if (one <= held) 8 else 7},"state":"state::doing"}""")
            base.recordPrediction(settings.apiUrl, settings.project, LEAVING, "2", ago(20), """{"first":3,"second":30,"state":"state::doing"}""")
        }
        shown(27)
        pages(items) { assertParts(form(said("/work-items/1/edit")), "This second day held for 27 of the last 30 work items that HERMES gave one for.") }
        val settled = base { it.predictions(settings.apiUrl, settings.project, LEAVING) }.associate { it.subject to it.outcome }
        assertEquals(listOf("8", "not yet", null), listOf("101", "130", "2").map { settled[it] })
        dir = createTempDirectory("remaining-times-test")
        shown(20)
        pages(items) { assertParts(form(said("/work-items/1/edit")), "unreliable This second day held for 20 of the last 30 work items that HERMES gave one for.") }
        assertEquals(emptyList(), err)
    }

    /** machine-learning R18, R62: a training that fails says why on "Training", and does not stop the next one. */
    @Test
    fun aTrainingThatFailsStopsNoOther() {
        base { it.recordPrediction(settings.apiUrl, settings.project, LEAVING, "1", "unreadable", "{}") }
        pages(open + past(8) { 5 + it }) {
            assertParts(said(TRAINING_PAGE), "Time until a work item leaves its state: not measured yet, the first training is running. failed The training of 2026-03-18 failed: ", "shown Time until a work item is closed: measured on 12")
            assertTrue(form(said("/work-items/1/edit")).startsWith("learned One chance in two that it is closed by"))
        }
        assertTrue(err.isNotEmpty() && err.all { "the training failed" in it }, "$err")
    }
}
