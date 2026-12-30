package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.ADDITIONS
import com.skohscripts.hermes.core.learning.Trial
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Prediction
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

private const val TODAY = "2026-03-18"

/** Learning turned on, and its first figure: what will still be added to a release (machine-learning R1, R11, R19, R27, R62). */
class LearnedAdditionsTest {
    // The committed example, whose learning is off, without its states: what remains is then the count.
    private val text = File("../profiles/example.json").readText()
    private val profile = parseProfile(text).copy(dependencies = null, workQueues = null, categorisation = null)
    private val settings = profile.deliveryTracker
    private var today = TODAY
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.parse("${today}T09:00:00Z")
    }
    private val err = mutableListOf<String>()
    private val dir = createTempDirectory("learned-additions-test")

    private fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"

    /** A work item of the release 1.0. */
    private fun next(number: Long, created: String = TODAY, closed: String? = null) =
        WorkItem(number, "Next $number", if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", milestone = "1.0", createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" })

    /**
     * A project that delivered as many releases of ten weeks as [delivered], the last one ended the week before: each did so many
     * work items a week as its number [plans], and ended with those that [entered] it in its last week, by its number and what it had; and the release 1.0, with [items] and its [due] date.
     */
    private fun tracker(delivered: Int, items: List<WorkItem>, due: String? = null, over: Boolean = false, plans: (Int) -> Int = { 1 }, entered: (number: Int, planned: Int) -> Int = { _, _ -> 2 }): GitLabTracker {
        fun done(number: Long, release: Int, week: Int, created: Int) =
            WorkItem(number, "Done $number", WorkItemState.CLOSED, "", milestone = "0.$release", createdAt = "${weeksAgo(created)}T09:00:00Z", closedAt = "${weeksAgo(week)}T09:00:00Z")
        val done = (1..delivered).flatMap { release ->
            val last = 10 * (release - 1) + 1
            (0 until 10 * plans(release)).map { done(1000L * release + it, release, last + it % 10, 900) } + (0 until entered(release, 10 * plans(release))).map { done(1000L * release + 500 + it, release, last, last + 1) }
        }
        val milestones = (1..delivered).map { Milestone(it.toLong(), "0.$it", false, weeksAgo(10 * it), null) } + Milestone(5000, "1.0", !over, null, due)
        return GitLabTracker(settings.apiUrl, settings.project, TEST_TOKEN, mockClient(FakeGitLab(TEST_TOKEN).apply { addProject(settings.project, done + items, milestones) }), retries = 0)
    }

    private fun young(due: String? = null, left: Long = 8) = tracker(5, (1L..left).map { next(it) }, due)

    /** What a test asks of the running pages. */
    private inner class Pages(val client: HttpClient, val file: Path, val record: Record, private val store: LocalStore, private val roles: RoleStore) {
        suspend fun get(path: String = "/milestones/1.0", role: String = "Admin") = client.get(path) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText()

        /** Turns learning [on] or off [from] a page, and waits for what follows. */
        suspend fun turn(on: Boolean, from: String = "/learning", role: String = "Admin", origin: String? = null): HttpStatusCode {
            val answer = client.submitForm(LEARNING_SWITCH, parameters { append("from", from); append("on", if (on) "yes" else "no") }) {
                header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}")
                origin?.let { header(HttpHeaders.Origin, it) }
            }
            if (answer.status == HttpStatusCode.SeeOther) assertEquals("$from#switch", answer.headers[HttpHeaders.Location])
            return answer.status
        }

        /** Reads the [tracker] again. */
        suspend fun reads(tracker: GitLabTracker) {
            refreshCache(tracker, store, settings, profile.tracking(null), record)
            record.replay().join()
        }

        /** The trainings that the base keeps, the last first. */
        suspend fun trainings() = record.trainings(ADDITIONS)
    }

    /** Runs [check] on the pages of an installation whose learning is off, once its [tracker] was read. */
    private fun pages(tracker: GitLabTracker, check: suspend Pages.() -> Unit) {
        val file = dir.resolve("profile.json").also { Files.writeString(it, text) }
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val roles = RoleStore(store, rounds = 1000)
        val record = openRecord(profile, dir, err::add, clock, milestones = store::milestones)!!
        val trackers = listOf(Reached(profile, tracker, writing(profile, store), record))
        testApplication {
            application {
                install(RoleGate) { this.roles = roles }
                milestonesPage(trackers, store, Notice(), err::add, today = { today })
                val notice = Notice()
                trainingPage(trackers, store, file, notice, today = { today })
                learningPage(profile, record, dir, emptyList(), notice)
                learningSwitch(record, file, notice)
            }
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
            Pages(createClient { followRedirects = false }, file, record, store, roles).apply { reads(tracker) }.check()
        }
        record.close()
        store.close()
    }

    /** What the base holds, once the pages are closed. */
    private fun <T> base(read: (LearningStore) -> T): T = LearningStore.open(dir.resolve(LEARNING_FILE)).use(read)

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { shown -> parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") } }

    /** What the page of the release says of what will be added to it, under its answer. */
    private fun said(html: String) = visible(html.substringAfter("<p class=\"answer\">").substringAfter("</p>").substringBefore("<dl class=\"figures\">").substringBefore("<h"))

    private val same = tracker(25, (1L..8L).map { next(it) }, plans = { if (it % 2 == 0) 1 else 8 }, entered = { _, _ -> 5 })

    /**
     * machine-learning R1: learning is off by default, and "Learning" and "Training" say what it would change, in three lines, with
     * one button for the administrator. It serves at once and stays in the profile; turned off, every page is byte for byte what it
     * was, and so is the profile. Another site, another role and an installation that records nothing cannot turn it on.
     */
    @Test
    fun turnsLearningOnInOneClick() {
        pages(young()) {
            val lines = listOf("on the page of a release, how many work items will probably still be added", "after each refresh, in the background", "Nothing leaves this machine")
            val paths = listOf("/milestones/1.0", "/milestones", "/learning", TRAINING_PAGE)
            val before = paths.map { get(it) }
            for (html in before.takeLast(2)) assertParts(html, "Learning is off.", "Turn learning on", *lines.toTypedArray())
            assertFalse(LEARNING_SWITCH in get("/learning", "Reader") + get(TRAINING_PAGE, "Reader"))
            assertEquals(HttpStatusCode.Forbidden, turn(true, role = "Reader"))
            assertEquals(HttpStatusCode.Forbidden, turn(true, origin = "https://elsewhere.example"))
            assertEquals(before, paths.map { get(it) })
            assertEquals(emptyList(), trainings())
            for (from in listOf("/learning", TRAINING_PAGE)) {
                assertEquals(HttpStatusCode.SeeOther, turn(true, from))
                assertParts(get(from), "Learning is on: the page of a release now says what will probably be added to it, and a work item when it will probably leave its state.", "Learning is on.", "Turn learning off", *lines.toTypedArray())
                assertTrue(parseProfile(Files.readString(file)).learning!!.enabled)
                assertParts(get(), "more work items will probably be added before its end")
                assertEquals(HttpStatusCode.SeeOther, turn(false, from))
                assertParts(get(from), "Learning is off: the pages show what they showed before.")
                // "Learning" counts what was shown meanwhile, for who forgets it.
                assertEquals(before - before[2], (paths - "/learning").map { get(it) })
                assertEquals(Json.parseToJsonElement(text), Json.parseToJsonElement(Files.readString(file)))
            }
        }
        assertEquals(emptyList(), err)
        testApplication {
            application { learningSwitch(null, null, Notice()) }
            assertEquals(HttpStatusCode.NotFound, client.submitForm(LEARNING_SWITCH, parameters { append("on", "yes") }).status)
        }
    }

    /**
     * machine-learning R2, R12, R27: the page of a release says under its answer what will probably be added to it, marked "learned",
     * with what such ranges were worth and what they rest on. A due date at risk is a reason to close it to new work. "Where this
     * comes from" says that the corrected dates hold these additions. A release that is over, or with too little left to do, has none.
     */
    @Test
    fun saysWhatWillBeAdded() {
        pages(tracker(0, (1L..8L).map { next(it) })) {
            turn(true)
            assertParts(get(), "They rest on public projects alone: HERMES knows no delivered release of this project yet.", "0 of 50 cases")
            reads(young(due = "2026-04-01"))
            val html = get()
            assertEquals(
                "learned 2 to 23 more work items will probably be added before its end, 3 in the middle. Its due date is at risk: closing the release to new work is one way to hold it. " +
                    "Measured on 26 public projects, not here yet: 15 of 50 cases, 5 of 10 releases. There, such ranges held 83 times out of 100. " +
                    "They rest on 5 past releases of this project, and on public projects, which count as much as 5 releases in all.",
                said(html).substringBefore(" Today, at the pace"),
            )
            assertParts(
                html.substringAfter(" id=\"origin\"").substringBefore("</details>"),
                "Work items still to be added Method What entered the past releases between such a day and their end", "Trained on 2026-03-18, seed 1234.",
                "The corrected dates already hold these additions, as the past releases took their time with them: they are never added to them.",
            )
            reads(young(due = "2026-12-31"))
            assertParts(get(), "3 in the middle. Measured on 26 public projects")
            for (page in listOf(young(left = 2), tracker(5, (1L..8L).map { next(it) }, over = true))) {
                reads(page)
                assertFalse("more work items" in visible(get()))
            }
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R11: with 50 cases, the figure is shown when its replay on the past of the project beats the current one, with
     * how often its ranges held there; otherwise the page says why it is not, and "Training" gives both measures with their verdict in words.
     */
    @Test
    fun showsWhatWasProvenHere() {
        pages(same) {
            turn(true)
            val html = get()
            assertParts(html, "learned 2 to 7 more work items will probably be added before its end, 5 in the middle. Such ranges held for 25 of the last 25 releases of this project.", "it was 55 % closer to what happened than the share of their scope that past releases gained")
            assertParts(
                get(TRAINING_PAGE), "What was measured here better here Work items still to be added to a release: over the last 25 releases of this project (88 cases)",
                "the learned one was 55 % closer (from 37 % closer to 72 % closer). Its range held for 25 of them. Trained on 2026-03-18, when learning was turned on, with the seed 1234.",
            )
            // The number that entered each release follows what it held.
            reads(tracker(25, (1L..8L).map { next(it) }, plans = { if (it % 2 == 0) 1 else 8 }, entered = { _, planned -> planned / 2 }))
            val refused = get()
            assertTrue(said(refused).startsWith("Learned figure not shown: over 88 past cases, it did not come clearly closer to what happened than the current method (average error: 0.46 against 0.07)."), said(refused))
            assertFalse("Work items still to be added" in visible(refused))
            assertParts(get(TRAINING_PAGE), "not shown Work items still to be added to a release", "after a refresh")
        }
        // Enough releases, too few cases.
        assertTrue("21 of 50 cases, 10 of 10 releases" in publicText(Trial(21, 13, 0, 0, null)))
        assertEquals(1, base { it.predictions(settings.apiUrl, settings.project, ADDITIONS) }.size)
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R18, R19, R62: a refresh trains again in the background and keeps the last training of the day. What a page
     * says is recorded once a day, and settled when the release is over: what entered it after that day. "Forget what was learned" deletes both.
     */
    @Test
    fun recordsWhatItSaidAndWhatCame() {
        fun predictions() = base { it.predictions(settings.apiUrl, settings.project, ADDITIONS) }
        val said = """{"p10":2,"p50":3,"p90":23}"""
        pages(young()) {
            assertEquals(emptyList(), trainings())
            turn(true)
            repeat(2) { get() }
            reads(young(left = 9))
            get()
            assertEquals(listOf("refresh"), trainings().map { it.cause })
        }
        assertEquals(listOf(Prediction("1.0", TODAY, said)), predictions())
        today = "2026-05-20"
        val over = tracker(5, (1L..8L).map { next(it, closed = "2026-05-12") } + (9L..11L).map { next(it, created = "2026-04-20", closed = "2026-05-13") }, over = true)
        pages(over) {
            turn(true)
            assertEquals(listOf("2026-05-20" to "switch", TODAY to "refresh"), trainings().map { it.at.take(10) to it.cause })
        }
        assertEquals(listOf(Prediction("1.0", TODAY, said, "3")), predictions())
        pages(over) {
            turn(true)
            assertParts(get("/learning"), "1 forecast, 1 learned figure shown, ")
            record.forget()
            record.replay().join()
            assertEquals(emptyList(), trainings())
        }
        assertEquals(emptyList(), predictions())
        assertEquals(emptyList(), err)
    }

    /** machine-learning R13: once 30 releases that had a range are over, the page says how many ended inside it, and marks the figure "unreliable" when they are not 70 to 90 %. */
    @Test
    fun judgesTheRangesThatItShowed() {
        val thirty = tracker(30, (1L..8L).map { next(it) }, plans = { if (it % 2 == 0) 1 else 8 }, entered = { _, _ -> 5 })
        fun shown(held: Int) = base { base ->
            for (release in 1..30) base.recordPrediction(settings.apiUrl, settings.project, ADDITIONS, "0.$release", weeksAgo(10 * release - 5), if (release <= held) """{"p10":2,"p50":5,"p90":7}""" else """{"p10":0,"p50":0,"p90":1}""")
        }
        shown(24)
        pages(thirty) {
            turn(true)
            assertParts(get(), "5 in the middle. Of the last 30 releases that HERMES gave a range for, 24 ended inside it. They rest on 30 past releases")
        }
        base { it.forget() }
        shown(20)
        pages(thirty) {
            turn(true)
            assertParts(get(), "5 in the middle. unreliable Of the last 30 releases that HERMES gave a range for, 20 ended inside it.")
        }
        assertEquals(emptyList(), err)
    }

    /** machine-learning R62: a training that fails is recorded with its reason, which "Training" says; the pages keep the current figures. */
    @Test
    fun saysThatATrainingFailed() {
        base { it.recordPrediction(settings.apiUrl, settings.project, ADDITIONS, "0.1", "unreadable", "{}") }
        pages(young()) {
            turn(true)
            assertFalse("more work items" in visible(get()))
            assertParts(get(TRAINING_PAGE), "not measured yet", "failed The training of 2026-03-18 failed: ")
        }
        assertTrue(err.isNotEmpty() && err.all { "the training failed" in it }, "$err")
    }
}
