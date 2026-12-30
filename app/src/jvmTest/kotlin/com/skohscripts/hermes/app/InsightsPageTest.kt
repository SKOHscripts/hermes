package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.behindAccess
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.insights.Answered
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

/** The page "What HERMES sees", over a cache and the tracker that it was read from: what the facts are is in InsightKindsTest. */
class InsightsPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val profile = example.copy(insights = InsightSettings(postponed = listOf("deferred")))
    private val dependencies = example.dependencies!!
    private val format = dependencies.sectionFormat(GitLabTracker.WORK_ITEM_LINK, example.requestLink)
    private val steering = Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end)
    private val soon = Milestone(1, "0.1", true, dueDate = "2026-10-01")
    private val later = Milestone(2, "0.2", true, dueDate = "2026-11-15")
    private val store = LocalStore.open(createTempDirectory("insights-page").resolve("hermes.db"), Time(Instant.parse("2026-03-18T10:00:00Z")))
    private val notice = Notice()
    private val errors = mutableListOf<String>()
    private var day = LocalDate.parse("2026-03-18")
    private lateinit var insights: Insights

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg waitsFor: Long, labels: List<String> = listOf("state::ready"), open: Boolean = true, release: Milestone? = null) = WorkItem(
        number, "Title $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number",
        description = if (waitsFor.isEmpty()) "" else withBlockedBySection("", waitsFor.toList(), emptyMap(), waitsFor.toList(), format, steering),
        labels = labels, milestone = release?.title, milestoneDueDate = release?.dueDate,
    )

    /** #8, put off, holds #9 and #11, #12 that waits for #9 too, and #10 behind #9; #9 is planned before it. */
    private val plan = listOf(item(8, labels = listOf("state::ready", "deferred"), release = later), item(9, 8, release = soon), item(10, 9), item(11, 8), item(12, 8, 9))

    private fun fake(items: List<WorkItem>, project: String = PROJECT, milestones: List<Milestone> = listOf(soon, later)): FakeGitLab {
        store.replaceProjectCache(API, project, items, milestones)
        return FakeGitLab(TEST_TOKEN).apply { addProject(project, items, milestones, listOf(Member(1, "ana", "Ana Example"))) }
    }

    /** The tracker of [profile] behind its access, as HERMES reaches it. */
    private fun reached(fake: FakeGitLab, profile: Profile = this.profile, name: String? = null, dry: Boolean = false): Reached {
        val delivery = profile.deliveryTracker
        val dryRun = DryRun(store, delivery, byDefault = dry)
        val tracker = GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(fake), descriptionWrites(profile, store), retries = 0)
        return Reached(profile, behindAccess(delivery, dryRun.lock(tracker)), dryRun, name = name)
    }

    private fun pages(vararg trackers: Reached, roles: RoleStore? = null, notHere: List<String> = emptyList(), weighed: Boolean = false, check: suspend (HttpClient) -> Unit) = testApplication {
        insights = Insights(trackers.toList(), store) { day }
        if (weighed) insights.weigh()
        application {
            if (roles != null) install(RoleGate) { this.roles = roles }
            insightsPage(insights, store, notice, notHere)
            backlogEdit(trackers.toList(), store, notice, errors::add)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(cookie: String? = null) = get("/insights") { if (cookie != null) header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    private suspend fun HttpClient.form(path: String, fields: List<Pair<String, String>>, cookie: String? = null, origin: String? = null): HttpResponse = post(path) {
        if (cookie != null) header(HttpHeaders.Cookie, cookie)
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private fun HttpResponse.goesTo() = status to headers[HttpHeaders.Location]

    /** What a reader sees, a link being part of its sentence. */
    private fun said(html: String) = visible(html.replace(Regex("</?a\\b[^>]*>"), ""))

    /** The insights of a page, or of a part of it. */
    private fun cards(html: String) = Regex("<section class=\"card\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()

    private fun facts(html: String) = cards(html).map { said(it.substringAfter("<h2>").substringBefore("</h2>")) }

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    /** [text] says those [parts], in that order. */
    private fun assertInOrder(text: String, vararg parts: String) {
        var from = 0
        for (part in parts) {
            val at = text.indexOf(part, from)
            assertTrue(at >= 0, "missing after ${from}: $part\n$text")
            from = at + part.length
        }
    }

    private fun attribute(tag: String, name: String) = Regex("\\b$name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty().replace("&quot;", "\"").replace("&amp;", "&")

    /** What a browser sends of a form as the page shows it: its fields, the boxes that are ticked and the choices of its lists. */
    private fun fields(form: String): List<Pair<String, String>> {
        val inputs = Regex("<input ([^>]*)>").findAll(form).map { it.groupValues[1] }.filter { "type=\"checkbox\"" !in it || "checked=" in it }.map { attribute(it, "name") to attribute(it, "value") }
        val lists = Regex("<select name=\"([^\"]+)\">(.*?)</select>", RegexOption.DOT_MATCHES_ALL).findAll(form)
            .map { (_, name, options) -> name to Regex("<option value=\"([^\"]*)\" selected").find(options)?.groupValues?.get(1).orEmpty() }
        return (inputs + lists).toList()
    }

    private operator fun MatchResult.component1() = groupValues[0]
    private operator fun MatchResult.component2() = groupValues[1]
    private operator fun MatchResult.component3() = groupValues[2]

    /** The form of [html] whose button says [label], as its fields; empty when no button says it. */
    private fun formOf(html: String, label: String): List<Pair<String, String>> {
        val form = Regex("<form action=\"/insights/answer\"[^>]*>(.*?)</form>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.firstOrNull { form -> Regex("<button[^>]*>([^<]*)</button>").findAll(form).any { visible(it.groupValues[1]) == label } } ?: return emptyList()
        val button = Regex("<button ([^>]*)>([^<]*)</button>").findAll(form).single { visible(it.groupValues[2]) == label }.groupValues[1]
        return fields(form) + (attribute(button, "name") to attribute(button, "value"))
    }

    private suspend fun HttpClient.press(label: String, more: List<Pair<String, String>> = emptyList(), cookie: String? = null): HttpResponse {
        val form = formOf(page(cookie), label)
        assertTrue(form.isNotEmpty(), "no button \"$label\"\n${page(cookie)}")
        return form("/insights/answer", form.filterNot { (name) -> more.any { it.first == name } } + more, cookie)
    }

    /** insights R1, R5: the page shows the insights in force, the heaviest first, as many as the profile says, 5 without it, and folds the others under their number. */
    @Test
    fun showsTheHeaviestFirst() {
        // Each blocker holds one work item more than the one before.
        val items = (1L..7).flatMap { blocker -> listOf(item(blocker)) + (1..blocker + 2).map { item(blocker * 100 + it, blocker) } }
        val fake = fake(items)
        for ((shown, settings) in listOf(5 to InsightSettings(), 2 to InsightSettings(shown = 2))) pages(reached(fake, example.copy(insights = settings))) { client ->
            val html = client.page()
            val expected = (7 downTo 1).map { "#$it holds ${it + 2} open work items." }
            val (first, folded) = html.split("id=\"insights-more\"").let { it.first() to it.last() }
            assertEquals(expected.take(shown) to expected.drop(shown), facts(first) to facts(folded))
            assertInOrder(said(folded), "${7 - shown} more")
        }
        pages(reached(fake(plan))) { client -> assertFalse("insights-more" in client.page()) }
    }

    /** insights R2: an insight has the fact with its figure, the work item it is about, what it changes, what HERMES suggests, the day it was read, and the work items it comes from, 20 at most, each with its release and what it waits for; its references lead to the tracker. */
    @Test
    fun showsTheFiveParts() = pages(reached(fake(plan))) { client ->
        val html = client.page()
        assertParts(html, "<title>What HERMES sees · HERMES</title>", "<h1>What HERMES sees</h1>", "<form action=\"/refresh?back=%2Finsights\" method=\"post\" id=\"refresh\">")
        val (holds, planned) = cards(html)
        assertInOrder(
            said(holds), "#8 holds 4 open work items, and is marked \"deferred\".", "#8 Title 8", "2 of them can start as soon as it is done.", "Take #8 first, or remove the link if it no longer holds.",
            "Read in the trackers on 2026-03-18", "Start #8", "Where this comes from", "#8 Title 8 · 0.2", "#9 Title 9 · 0.1 waits for #8 Remove the link", "#11 Title 11 waits for #8", "#12 Title 12 waits for #8", "waits for #9", "#10 Title 10 waits for #9",
        )
        assertParts(holds, "<h2><a href=\"https://gitlab.example.org/$PROJECT/-/issues/8\">#8</a> holds 4 open work items")
        assertInOrder(
            said(planned), "#9 is planned in 0.1, due 2026-10-01, and waits for #8, planned in 0.2, due 2026-11-15.", "As planned, it cannot be done in its release.", "Move #9 after #8, or remove the link.",
            "Read in the trackers on 2026-03-18", "Move #9 to 0.2", "Where this comes from",
        )
        // What the page checks ends it, a line by kind.
        assertInOrder(said(html.substringAfterLast("</section>")), "What HERMES checks", "Holds the others", "that 3 open work items or more wait for", "A fact, not predicted: read in the trackers on 2026-03-18. 1 now.", "The plan contradicts itself", "1 now.")
        assertFalse("Already done elsewhere" in html, html)

        fake(listOf(item(1)) + (2L..26).map { item(it, 1) })
        val many = said(cards(client.page()).single())
        assertInOrder(many, "#1 holds 25 open work items.", "#20 Title 20 waits for #1", "and 6 more")
        assertFalse("#21" in many, many)
    }

    /** insights R4: with nothing in force the page says so, with how many kinds were checked and on which day, and what is put aside is not nothing; an empty cache asks for a refresh and says nothing else. */
    @Test
    fun saysThatThereIsNothing() {
        pages(reached(fake(emptyList()))) { client ->
            val text = said(client.page().substringAfter("<main"))
            assertInOrder(text, "The cache holds no work item: refresh the backlog.")
            assertFalse("Nothing" in text || "What HERMES checks" in text, text)
        }
        val alone = fake(listOf(item(1), item(2, 1)))
        pages(reached(alone)) { client -> assertInOrder(said(client.page()), "Nothing to point out. 2 kinds checked on 2026-03-18.", "What HERMES checks", "None now.") }
        pages(reached(alone, profile.copy(insights = InsightSettings(hidden = listOf("K1"))))) { client ->
            val text = said(client.page())
            assertInOrder(text, "Nothing to point out. 1 kind checked on 2026-03-18.")
            assertFalse("Holds the others" in text, text)
        }
        pages(reached(fake(plan.map { it.copy(milestone = null, milestoneDueDate = null) }))) { client ->
            client.press("Not useful")
            assertInOrder(said(client.page()), "Nothing else to point out. 2 kinds checked on 2026-03-18.", "Put aside", "#8 holds 4 open work items")
        }
    }

    /** insights R6: a change of the cache counts at the next page, and HERMES computes the insights by itself too, soon after a change: what stops it once is said once, and stops nothing. */
    @Test
    fun followsTheCache() {
        pages(reached(fake(plan))) { client ->
            assertEquals(2, facts(client.page()).size)
            store.saveWorkItem(API, PROJECT, plan[0].copy(state = WorkItemState.CLOSED))
            assertEquals(emptyList(), facts(client.page()))
        }
        val asked = AtomicInteger()
        val tracker = reached(fake(plan))
        val insights = Insights(listOf(tracker), store) { if (asked.incrementAndGet() < 4) error("no clock") else day }
        testApplication {
            application {
                insightsPage(insights, store, notice)
                followInsights(insights, errors::add, 1.milliseconds)
            }
            startApplication()
            // One computation has ended when the next one starts.
            while (asked.get() < 6) delay(1)
            assertEquals(listOf("insights: no clock"), errors)
            // Nobody opened the page on the day they were first seen.
            day = day.plusDays(2)
            assertEquals(2, Regex("seen for 2 days").findAll(said(client.page())).count())
        }
    }

    /** insights R6: an insight says since when HERMES has seen it, in days up to 6, then in whole weeks; one that left and came back starts again. */
    @Test
    fun saysSinceWhen() = pages(reached(fake(plan))) { client ->
        suspend fun seen() = Regex("seen for [^.<]*?(days?|weeks?)").find(said(cards(client.page()).first()))?.value
        val first = day
        val said = listOf(0L to null, 1L to "seen for 1 day", 6L to "seen for 6 days", 7L to "seen for 1 week", 27L to "seen for 3 weeks")
        for ((days, expected) in said) {
            day = first.plusDays(days)
            assertEquals(expected, seen(), "$days")
        }
        store.saveWorkItem(API, PROJECT, plan[0].copy(state = WorkItemState.CLOSED))
        client.page()
        store.saveWorkItem(API, PROJECT, plan[0])
        assertEquals(null, seen())
    }

    /** What the button of an insight does: the work item it opens, and what sending the form as it is changes there. */
    private class Case(val items: List<WorkItem>, val button: String, val opens: String, val number: Long, val changed: (WorkItem) -> Any?, val to: Any?)

    /** insights R10: the button of an insight opens the form of a work item with the change filled in, and says so; sending it as it is makes that change, that one only, comes back to the page, and ends the insight. */
    @Test
    fun opensTheFormFilled() {
        val putOff = listOf("state::ready", "deferred")
        val held = listOf(item(9, 8), item(10, 8), item(11, 8))
        val gone = item(8, open = false).copy(notDelivered = true)
        val blockers = { it: WorkItem -> declaredBlockers(it.description, format).workItems }
        val cases = listOf(
            Case(listOf(item(8, labels = putOff)) + held, "Start #8", "8/edit?from=insights&fill-state=state%3A%3Adoing&fill-removeLabels=deferred", 8, { it.labels }, listOf("state::doing")),
            Case(listOf(item(8, release = later), item(9, 8, release = soon)), "Move #9 to 0.2", "9/edit?from=insights&fill-milestone=0.2", 9, { it.milestone }, "0.2"),
            Case(listOf(item(8, release = later), item(9, 8, release = soon), item(10, 8, release = soon)), "Move #8 to 0.1", "8/edit?from=insights&fill-milestone=0.1", 8, { it.milestone }, "0.1"),
            Case(listOf(item(8, labels = putOff), item(9, 8)), "Mark #9 \"deferred\"", "9/edit?from=insights&fill-addLabels=deferred", 9, { it.labels.toSet() }, putOff.toSet()),
            Case(listOf(item(8, labels = putOff), item(9, 8), item(10, 8)), "Take #8 up again", "8/edit?from=insights&fill-removeLabels=deferred", 8, { it.labels }, listOf("state::ready")),
            Case(listOf(gone, item(9, 8, 7), item(7)), "Remove the link", "9/edit?from=insights&fill-unblock=8", 9, blockers, listOf(7L)),
            Case(listOf(item(4, 5), item(5, 4)), "Remove the link", "4/edit?from=insights&fill-unblock=5", 4, blockers, emptyList<Long>()),
        )
        for (case in cases) {
            val fake = fake(case.items)
            pages(reached(fake)) { client ->
                val fact = facts(client.page()).single()
                val pressed = client.press(case.button)
                assertEquals(HttpStatusCode.SeeOther to "/work-items/${case.opens}", pressed.goesTo(), fact)
                val html = client.get(pressed.headers[HttpHeaders.Location]!!).bodyAsText()
                assertParts(html, "HERMES filled this form in: nothing is written until you save.", "<a href=\"/insights\" class=\"button button-secondary\">Back to what HERMES sees</a>")
                assertEquals(0, fake.writeAttempts, fact)

                val form = html.substringAfter("<form action=\"/work-items/${case.number}?from=insights\" method=\"post\">", "").substringBefore("</form>")
                assertEquals(HttpStatusCode.SeeOther to "/insights", client.form("/work-items/${case.number}?from=insights", fields(form)).goesTo(), fact)
                assertEquals(emptyList(), errors, fact)
                val changed = fake.workItem(PROJECT, case.number)
                assertEquals(case.to, case.changed(changed), fact)
                val before = case.items.single { it.number == case.number }
                assertEquals(before.copy(labels = changed.labels, milestone = changed.milestone, milestoneDueDate = changed.milestoneDueDate, description = changed.description, updatedAt = changed.updatedAt), changed, fact)
                val after = client.page()
                assertEquals("#${case.number} changed.", noticeOf(after), fact)
                assertFalse(fact in facts(after), "$fact\n${facts(after)}")
            }
        }
        // A profile without the state that starts a work item: the form opens as it is.
        val fake = fake(cases[0].items)
        for (queues in listOf(null, profile.workQueues!!.copy(stateQueues = profile.workQueues!!.stateQueues.copy(development = listOf("state::unknown"))))) pages(reached(fake, profile.copy(workQueues = queues))) { client ->
            val pressed = client.press("Edit #8")
            assertEquals(HttpStatusCode.SeeOther to "/work-items/8/edit?from=insights", pressed.goesTo())
            assertFalse("HERMES filled this form in" in client.get(pressed.headers[HttpHeaders.Location]!!).bodyAsText())
        }
        // An address can only fill what an insight does: a label of the profile, one that the work item has, a choice of the form.
        pages(reached(fake)) { client ->
            val html = client.get("/work-items/8/edit?from=insights&fill-addLabels=other&fill-removeLabels=other&fill-newThemes=other&fill-state=other").bodyAsText()
            assertFalse("other" in html.substringAfter("<main"), html)
            assertFalse("selected" in client.get("/work-items/8/edit?fill-state=state%3A%3Adoing").bodyAsText())
        }
    }

    /** insights R10: neither the page nor its button writes anything, and the dry run holds the form as any other. */
    @Test
    fun writesNothingByItself() {
        val fake = fake(plan)
        pages(reached(fake, dry = true)) { client ->
            val pressed = client.press("Start #8")
            val html = client.get(pressed.headers[HttpHeaders.Location]!!).bodyAsText()
            assertEquals(HttpStatusCode.SeeOther to "/insights", client.form("/work-items/8?from=insights", fields(html.substringAfter("<form action=\"/work-items/8?from=insights\"").substringBefore("</form>"))).goesTo())
            val after = client.page()
            assertTrue(noticeOf(after).orEmpty().startsWith("Dry run"), after)
            assertEquals(2, facts(after).size)
        }
        assertEquals(0, fake.writeAttempts)
        assertEquals(plan, store.workItems(API, PROJECT))
    }

    /** insights R10: without the right to write the work items, on a tracker that HERMES only reads, or for a release that is not open there, the link to the work item in its tracker takes the place of the button. */
    @Test
    fun leadsToTheTrackerThatItCannotWrite() {
        val link = "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/8\">Open #8 in the tracker</a>"
        val opened = "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/9\">Open #9 in the tracker</a>"
        fun buttons(html: String) = Regex("name=\"answer\" value=\"applied\"|value=\"applied\" name=\"answer\"").findAll(html).count()
        pages(reached(fake(plan), profile.copy(deliveryTracker = profile.deliveryTracker.copy(access = Access.READ)))) { client ->
            val html = client.page()
            assertParts(html, link, opened)
            assertEquals(0, buttons(html), html)
            // What is put aside stays in HERMES.
            assertTrue(formOf(html, "Later").isNotEmpty(), html)
        }
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Reader" to roles.role(READER, "r")))
        pages(reached(fake(plan)), roles = roles) { client ->
            val html = client.page("$SESSION_COOKIE=${roles.cookie("Reader")}")
            assertParts(html, link, opened)
            assertFalse("action=\"/insights/answer\"" in html, html)
            val field = formOf(client.page("$SESSION_COOKIE=${roles.cookie("Admin")}"), "Later")
            assertEquals(HttpStatusCode.Forbidden, client.form("/insights/answer", field, "$SESSION_COOKIE=${roles.cookie("Reader")}").status)
            assertEquals(emptyList(), store.insightAnswers())
        }
        pages(reached(fake(plan, milestones = listOf(soon, later.copy(open = false))))) { client ->
            val html = cards(client.page()).last()
            assertParts(html, opened)
            assertTrue(formOf(html, "Move #9 to 0.2").isEmpty(), html)
        }
    }

    /** insights R11: "Later" puts an insight aside for 4 weeks and "Not useful" until its figure grows by half, with the reason typed; the end of the list says so, and "Show again" brings it back. */
    @Test
    fun putsAsideAndShowsAgain() {
        val held = (9L..12).map { item(it, 8) }
        val fact = "#8 holds 4 open work items."
        val first = day
        pages(reached(fake(listOf(item(8)) + held))) { client ->
            suspend fun shown() = client.page().let { html -> facts(html) to (fact in said(html.substringAfter("id=\"insights-aside\"", ""))) }
            assertEquals(listOf(fact) to false, shown())
            assertEquals(HttpStatusCode.SeeOther to "/insights", client.press("Later", listOf("reason" to " after the <summer> ")).goesTo())
            val html = client.page()
            assertEquals("Put aside: it comes back on 2026-04-15 if it still holds.", noticeOf(html))
            assertInOrder(said(html.substringAfter("id=\"insights-aside\"")), "Put aside 1 insight", fact, "Later · 2026-03-18 · after the <summer>", "Show again")
            assertEquals(emptyList<String>() to true, shown())
            client.press("Show again")
            assertEquals("Shown again.", noticeOf(client.page()))
            assertEquals(listOf(fact) to false, shown())

            client.press("Later")
            day = first.plusDays(27)
            assertEquals(emptyList<String>() to true, shown())
            day = first.plusDays(28)
            assertEquals(listOf(fact) to false, shown())

            client.press("Not useful")
            assertEquals("Put aside: it comes back only if its figure grows by half.", noticeOf(client.page()))
            day = first.plusDays(400)
            fake(listOf(item(8)) + held + item(13, 8))
            assertEquals(emptyList(), facts(client.page()))
            fake(listOf(item(8)) + held + item(13, 8) + item(14, 8))
            assertEquals(listOf("#8 holds 6 open work items."), facts(client.page()))
            assertTrue(store.insightAnswers().single().reason.isEmpty())
            // A reason has a bound.
            client.press("Later", listOf("reason" to "x".repeat(5000)))
            assertEquals(500, store.insightAnswers().single().reason.length)
        }
    }

    /** insights R13: a fact put aside is followed when the tracker shows its change all the same, and the work that waited says 90 days later what came of it, in French too; "Show again" keeps nothing of it, and who may not read the work items has no panel. */
    @Test
    fun saysWhatCameOfAFact() {
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Links" to roles.role(listOf(Permission.LINKS_READ), "l")))
        val (admin, links) = listOf("Admin", "Links").map { "$SESSION_COOKIE=${roles.cookie(it)}" }
        val held = (9L..12).map { item(it, 8) }
        fun done(number: Long, on: String) = item(number, open = false).copy(closedAt = "${on}T08:00:00Z")
        pages(reached(fake(listOf(item(8)) + held)), roles = roles) { client ->
            suspend fun told(cookie: String = admin) = said(client.page(cookie).substringAfter("id=\"insights-outcomes\"", "").substringBefore("</details>")).replace(Regex("\\p{Z}+"), " ")
            client.press("Later", cookie = admin)
            assertInOrder(told(), "What came of it", "2026-03-18 · Holds the others", "#8 holds 4 open work items. 4 of them can start as soon as it is done.", "Put aside, \"Later\". HERMES will say after 2026-06-16 what came of it.")
            assertEquals("", told(links))
            client.press("Show again", cookie = admin)
            assertEquals("", told())
            client.press("Not useful", cookie = admin)
            day = day.plusDays(9)
            fake(listOf(done(8, "2026-03-26")) + held)
            insights.outcomes.follow()
            assertInOrder(told(), "Put aside, \"Not useful\". The tracker showed the change on 2026-03-27. HERMES will say")
            day = LocalDate.parse("2026-06-17")
            fake(listOf(done(8, "2026-03-26"), done(9, "2026-04-02"), done(10, "2026-06-17")) + held.drop(2))
            insights.outcomes.follow()
            assertInOrder(told(), "Hoped for: one at least of the work items that waited is done within 90 days.", "Followed: 1 of 1.", "Within 90 days, 1 of the 4 work items that waited was done. As hoped.")
            try {
                useLanguage("fr")
                assertInOrder(told(), "Ce qui s’est passé ensuite", "Suivies : 1 sur 1.", "L’outil de suivi montrait le changement le 2026-03-27.", "Sous 90 jours, 1 des 4 fiches qui attendaient a été faite. Comme espéré.")
            } finally {
                useLanguage("en")
            }
        }
    }

    /** insights R11: an answer to an insight that left keeps nothing and says so; neither does one from another site, which is refused, nor a button that opens another address. */
    @Test
    fun keepsNoAnswerToWhatLeft() = pages(reached(fake(plan))) { client ->
        val html = client.page()
        assertEquals(HttpStatusCode.Forbidden, client.form("/insights/answer", formOf(html, "Later"), origin = "https://other.example.org").status)
        val elsewhere = formOf(html, "Start #8").filterNot { it.first == "open" } + ("open" to "https://other.example.org/")
        assertEquals(HttpStatusCode.SeeOther to "/insights", client.form("/insights/answer", elsewhere).goesTo())
        assertEquals("failed: This insight no longer holds.", noticeOf(client.page()))
        store.saveWorkItem(API, PROJECT, plan[0].copy(state = WorkItemState.CLOSED))
        for (label in listOf("Later", "Start #8")) {
            assertEquals(HttpStatusCode.SeeOther to "/insights", client.form("/insights/answer", formOf(html, label)).goesTo(), label)
            assertEquals("failed: This insight no longer holds.", noticeOf(client.page()), label)
        }
        for (odd in listOf(listOf("insight" to "K99 x", "answer" to "later"), listOf("answer" to "later"), formOf(html, "Later").map { (name, value) -> name to if (name == "answer") "maybe" else value })) {
            assertEquals(HttpStatusCode.SeeOther to "/insights", client.form("/insights/answer", odd).goesTo(), "$odd")
        }
        assertEquals(emptyList(), store.insightAnswers())
    }

    /** insights R12: a kind that is rarely followed leaves the list for a folded panel, with its counts, and "Show again" brings it back; one that is followed enough stays. */
    @Test
    fun foldsAKindRarelyFollowed() {
        val tracker = reached(fake(plan))
        fun answers(applied: Int) = (1..20).forEach { store.answerInsight(Answered(InsightKind.K1, "HOLDS other#$it", if (it <= applied) InsightAnswer.APPLIED else InsightAnswer.USELESS, "$day", 3)) }
        answers(applied = 4)
        pages(tracker) { client -> assertFalse("insights-rarely" in client.page()) }
        answers(applied = 3)
        pages(tracker) { client ->
            val (list, folded) = client.page().split("id=\"insights-rarely\"")
            assertEquals(listOf("#9 is planned in 0.1, due 2026-10-01, and waits for #8, planned in 0.2, due 2026-11-15."), facts(list))
            assertInOrder(said(folded), "Rarely followed here", "Holds the others", "3 of the last 20 answers applied the suggestion.", "Show again", "#8 holds 4 open work items")
            client.press("Show again")
            assertEquals("Shown again.", noticeOf(client.page()))
            val back = client.page()
            assertEquals(2 to false, facts(back).size to ("insights-rarely" in back))
        }
    }

    /** insights R14: the page asks for no right of its own, and a role that may not read the work items gets the number of insights, not one of them. */
    @Test
    fun hidesWhatTheRoleCannotRead() {
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Links" to roles.role(listOf(Permission.LINKS_READ), "l")))
        val links = "$SESSION_COOKIE=${roles.cookie("Links")}"
        pages(reached(fake(plan)), roles = roles) { client ->
            val text = said(client.page(links).substringAfter("<main"))
            assertInOrder(text, "What HERMES sees", "2 not shown to your role.")
            assertFalse("Title" in text || "#8" in text || PROJECT in text || "Refresh" in text, text)
            fake(listOf(item(1)))
            assertInOrder(said(client.page(links)), "Nothing to point out. 2 kinds checked on 2026-03-18.")
        }
        assertEquals(null, permissionFor(HttpMethod.Get, INSIGHTS_PAGE))
        assertEquals(Permission.WORK_ITEMS_WRITE, permissionFor(HttpMethod.Post, "$INSIGHTS_PAGE/answer"))
        assertFalse(sharedOpens(HttpMethod.Get, INSIGHTS_PAGE))
    }

    /** insights R17: a kind that needs the blockers says why it was not checked, and is not counted; without the labels that mean "postponed", the page says that HERMES does not know what is put off. */
    @Test
    fun saysWhatWasNotChecked() {
        val fake = fake(plan)
        val said = "Not checked: the profile does not say how the blockers are written (key dependencies.headings)."
        for (without in listOf(profile.copy(dependencies = null), profile.copy(dependencies = dependencies.copy(headings = emptyList())))) pages(reached(fake, without)) { client ->
            val html = client.page()
            assertInOrder(said(html), "HERMES could not check anything.", "Holds the others", said, "The plan contradicts itself", said)
            assertFalse("Nothing" in said(html) || " now." in said(html), html)
            assertParts(html, "<a href=\"${without.settingAddress("dependencies.headings")}\">Settings</a>")
        }
        val github = parseProfile("""{"name": "b", "deliveryTracker": {"provider": "github", "apiUrl": "https://api.github.com", "project": "example/app"}}""")
        pages(Reached(github, giving(emptySet()), writing(github, store))) { client ->
            store.replaceProjectCache("https://api.github.com", "example/app", plan, emptyList())
            assertInOrder(said(client.page()), "HERMES could not check anything.", "Not checked: HERMES has not read the links between the work items of this GitHub repository.")
        }
        val label = "HERMES does not know which work items are put off: name the labels that say so in insights.postponed."
        pages(reached(fake)) { client -> assertFalse(label in said(client.page())) }
        pages(reached(fake, example)) { client -> assertParts(client.page(), "$label <a href=\"/settings#has:insights\">Settings</a>") }
    }

    /**
     * insights R5: closing what is done elsewhere takes it out of its release: the page says what this changes, by the trials alone where HERMES records nothing, with the link that
     * compares the two on the page of the release; it says it in French too.
     */
    @Test
    fun saysWhatClosingChanges() {
        fun of(name: String) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name"))
        fun twin(number: Long, open: Boolean) = item(number, open = open, release = soon.takeIf { open }).copy(title = "Export the report", createdAt = if (open) "2026-03-01T08:00:00Z" else "2026-03-03T08:00:00Z", closedAt = "2026-03-10T08:00:00Z".takeIf { !open })
        // One a week.
        val done = (0..30L).map { item(100 + it, open = false).copy(createdAt = "2025-01-01T08:00:00Z", closedAt = "${day.minusDays(7 * it + 2)}T08:00:00Z") }
        val app = fake(done + listOf(twin(12, open = true), item(13, release = soon), item(14, release = soon)), "group/app")
        val trackers = arrayOf(reached(app, of("app"), "app"), reached(fake(listOf(twin(7, open = false)), "group/lib"), of("lib"), "lib"))
        pages(*trackers, weighed = true) { client ->
            val html = client.page()
            assertInOrder(said(html), "It may already be done. Without app#12, the cautious date of 0.1 · app comes 8 days earlier, on 2026-04-01.", "These figures come from the same trials", "Compare 0.1 · app with this change")
            assertFalse("The release that takes it" in said(html))
            assertParts(html, "<a href=\"/milestones/app/0.1?without=12#what-if\">")
        }
        try {
            useLanguage("fr")
            pages(*trackers, weighed = true) { client ->
                val text = said(client.page()).replace(Regex("\\p{Z}+"), " ")
                assertInOrder(text, "Sans app#12, la date prudente de 0.1 · app arrive 8 jours plus tôt, le 2026-04-01.")
            }
        } finally {
            useLanguage("en")
        }
    }

    /** insights R15: with several trackers the page covers them all: a work done elsewhere is pointed out, each work item leads to its own tracker, whose form closes it; the kinds, the days and the trackers left out are said once. */
    @Test
    fun coversTheTrackers() {
        fun of(name: String) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name"))
        fun twin(number: Long, name: String, open: Boolean) = item(number, open = open).copy(title = "Export the report", createdAt = if (open) "2026-03-01T08:00:00Z" else "2026-03-03T08:00:00Z", closedAt = "2026-03-10T08:00:00Z".takeIf { !open }, webUrl = "https://gitlab.example.org/group/$name/-/issues/$number")
        val app = fake(listOf(twin(12, "app", open = true), item(13), item(14, 13), item(15, 13), item(16, 13)), "group/app")
        val lib = fake(listOf(twin(7, "lib", open = false)), "group/lib")
        val trackers = arrayOf(reached(app, of("app"), "app"), reached(lib, of("lib"), "lib"), reached(FakeGitLab(TEST_TOKEN), of("web"), "web"))
        pages(*trackers, notHere = listOf("site")) { client ->
            val html = client.page()
            assertEquals(listOf("app#13 holds 3 open work items.", "app#12 is open, and the same work is done in lib#7."), facts(html))
            assertInOrder(said(html), "Not in this page, by the profile: site.", "It may already be done.", "Take what was done in lib#7, or close this one.", "Read in the trackers on 2026-03-18, without web", "Close app#12", "Already done elsewhere", "1 now.")
            assertParts(html, "<a href=\"https://gitlab.example.org/group/lib/-/issues/7\">lib#7</a>")
            val pressed = client.press("Close app#12")
            assertEquals(HttpStatusCode.SeeOther to "/work-items/app/12/edit?from=insights&fill-closing=close", pressed.goesTo())
            val form = client.get(pressed.headers[HttpHeaders.Location]!!).bodyAsText().substringAfter("<form action=\"/work-items/app/12?from=insights\"").substringBefore("</form>")
            client.form("/work-items/app/12?from=insights", fields(form))
            assertEquals(WorkItemState.CLOSED to 0, app.workItem("group/app", 12).state to lib.writeAttempts)
            assertEquals(listOf("app#13 holds 3 open work items."), facts(client.page()))
        }
    }

    /**
     * insights R15: when what your work items wait for is of a tracker that is followed, even one that HERMES writes to, the page suggests nothing that only its team could do, and leads there in place
     * of a form.
     */
    @Test
    fun movesOnlyYourOwnWork() {
        val app = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = "app", project = "group/app"))
        val lib = profile.deliveryTracker.let { profile.copy(deliveryTracker = it.copy(name = "lib", project = "group/lib", parts = it.parts - Part.QUEUES)) }
        val putOff = item(8, labels = listOf("state::ready", "deferred"))
        fun waits(number: Long, release: Milestone? = null) = item(number, release = release).copy(description = "## Blocked by\n\n- https://gitlab.example.org/group/lib/-/issues/8\n")
        val open = "Open lib#8 in the tracker"
        val cases = listOf(
            Triple(putOff, listOf(waits(9)), listOf("Put app#9 off too, ask the team of lib#8 when it will be taken up again, or remove the link.", "Mark app#9 \"deferred\"")),
            Triple(putOff, listOf(waits(9), waits(10)), listOf("Put these work items off too, ask the team of lib#8 when it will be taken up again, or remove the links.", open)),
            Triple(item(8, release = later), listOf(waits(9, soon)), listOf("Move app#9 after lib#8, or remove the link.", "Move app#9 to 0.2")),
            Triple(item(8, release = later), listOf(waits(9, soon), waits(10, soon)), listOf("Move them after lib#8, or remove the links.", open)),
        )
        val french = listOf(
            "Reportez aussi app#9, demandez à l’équipe de lib#8 quand elle sera reprise, ou retirez le lien.", "Reportez aussi ces fiches, demandez à l’équipe de lib#8 quand elle sera reprise, ou retirez les liens.",
            "Déplacez app#9 après lib#8, ou retirez le lien.", "Déplacez-les après lib#8, ou retirez les liens.",
        )
        for ((case, sentence) in cases.zip(french)) {
            val (blocker, waiting, parts) = case
            val trackers = arrayOf(reached(fake(waiting, "group/app"), app, "app"), reached(fake(listOf(blocker), "group/lib"), lib, "lib"))
            pages(*trackers) { client ->
                val card = cards(client.page()).single()
                assertInOrder(said(card), *parts.toTypedArray())
                assertFalse("/work-items/lib/8/edit" in card || "Take lib#8" in said(card) || "Move lib#8" in said(card), card)
                assertEquals(open in parts, open in said(card), card)
            }
            try {
                useLanguage("fr")
                pages(*trackers) { client -> assertTrue(sentence in said(client.page()).replace(Regex("\\p{Z}+"), " "), said(client.page())) }
            } finally {
                useLanguage("en")
            }
        }
    }

    /** The pages that hold insights above their list, over the same trackers. */
    private fun others(vararg trackers: Reached, roles: RoleStore? = null, share: ShareLink? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            if (roles != null) install(RoleGate) {
                this.roles = roles
                this.share = share
            }
            val insights = Insights(trackers.toList(), store) { day }
            insightsPage(insights, store, notice)
            if (share != null) sharePages(share, notice)
            backlogPage(trackers.toList(), store, notice) { day }
            milestonesPage(trackers.toList(), store, notice, errors::add, insights = insights) { "$day" }
            themesPages(trackers.toList(), store, notice, errors::add, insights = insights)
            toDoPage(trackers.toList(), store, notice, insights = insights) { day }
            productPage(trackers.toList(), store, notice, insights) { day }
            reportPage(trackers.toList(), store, insights = insights) { day }
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.at(path: String, cookie: String? = null) = get(path) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    /** The block of the insights of a page, or nothing. */
    private fun block(html: String) = html.substringAfter("id=\"insights-block\"", "").substringBefore("</section>")

    /** The facts of that block, one by line of it. */
    private fun held(html: String) = Regex("<strong>(.*?)</strong>", RegexOption.DOT_MATCHES_ALL).findAll(block(html)).map { said(it.groupValues[1]) }.toList()

    /** Three blockers, the first of which holds the most. */
    private val chains = (1L..3).flatMap { blocker -> listOf(item(blocker)) + (1..6 - blocker).map { item(blocker * 100 + it, blocker) } }

    /** insights R3: above its list, a page shows the heaviest insights that it holds, as many as the profile says, 2 without it, then how many more with the link to their page: the fact, what HERMES suggests and the first button; nothing when there is none or the profile says 0. */
    @Test
    fun showsTwoOnAPage() {
        val fake = fake(chains)
        others(reached(fake)) { client ->
            val html = client.at("/to-do")
            assertEquals(listOf("#1 holds 5 open work items.", "#2 holds 4 open work items."), held(html))
            assertInOrder(said(block(html)), "What HERMES sees", "Take #1 first, or remove the link if it no longer holds.", "Start #1", "1 more")
            assertParts(block(html), "<a href=\"/insights\">1 more</a>")
            // Neither the title, what it changes, the answers nor the work items that it comes from.
            for (part in listOf("Title", "can start as soon", "Read in the trackers", "Put aside", "Where this comes from")) assertFalse(part in said(block(html)), part)
            assertTrue(html.indexOf("id=\"insights-block\"") < html.indexOf("id=\"plan-copy\""), html)
            val pressed = client.form("/insights/answer", formOf(block(html), "Start #1"))
            assertEquals(HttpStatusCode.SeeOther to "/work-items/1/edit?from=insights&fill-state=state%3A%3Adoing", pressed.goesTo())
        }
        for ((perPage, facts) in listOf(1 to 1, 3 to 3, 0 to 0)) others(reached(fake, profile.copy(insights = InsightSettings(perPage = perPage)))) { client ->
            val html = client.at("/to-do")
            assertEquals(facts, held(html).size, "$perPage")
            assertEquals(perPage == 1, "2 more" in block(html), html)
            assertEquals(perPage > 0, "insights-block" in html, html)
        }
        others(reached(fake(listOf(item(1), item(2, 1))))) { client -> assertFalse("insights-block" in client.at("/to-do")) }
    }

    /** insights R3, R11: each page holds its facts: "To do" all but a release that ends before, which "Milestones" holds; the page of a release and the report of a theme those about one of their work items or concerning one; an insight put aside is on none. */
    @Test
    fun showsOnAPageWhatItHolds() {
        val items = plan.map { if (it.number == 10L) it.copy(labels = it.labels + "theme:export") else it } + item(20, release = soon) + item(30, labels = listOf("theme:other"))
        others(reached(fake(items))) { client ->
            val holds = "#8 holds 4 open work items, and is marked \"deferred\"."
            val ends = "#9 is planned in 0.1, due 2026-10-01, and waits for #8, planned in 0.2, due 2026-11-15."
            assertEquals(listOf(holds), held(client.at("/to-do")))
            assertEquals(listOf(ends), held(client.at("/milestones")))
            assertEquals(listOf(holds, ends), held(client.at("/milestones/0.2")))
            assertEquals(listOf(holds, ends), held(client.at("/milestones/0.1")))
            // Under the card of its figures, whose answer is read first.
            val release = client.at("/milestones/0.2")
            assertTrue("class=\"answer\"" in release.substringBefore("insights-block"), release)
            assertEquals(emptyList(), held(client.at("/work-items?milestone=0.2")))
            assertEquals(listOf(holds), held(client.at("/themes/export")))
            assertEquals(emptyList(), held(client.at("/themes/other")))
            assertFalse("insights-block" in client.at("/themes"))

            client.form("/insights/answer", formOf(client.page(), "Not useful"))
            assertEquals(emptyList(), held(client.at("/to-do")))
        }
    }

    /** insights R3, R10, R14: a view opened by a share link shows no block; who may not write gets the link to the work item in its tracker in place of the button; a link to remove says which. */
    @Test
    fun showsNoBlockToWhoMayNotSee() {
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ), "r")))
        val share = ShareLink(store, roles).apply { create() }
        others(reached(fake(plan)), roles = roles, share = share) { client ->
            val reader = client.at("/milestones", "$SESSION_COOKIE=${roles.cookie("Reader")}")
            assertInOrder(said(block(reader)), "What HERMES sees", "Open #9 in the tracker")
            assertFalse("<button" in block(reader), reader)
            for (path in listOf("/milestones", "/milestones/0.2", "/themes/export")) {
                val shared = client.at(path, "$SHARED_COOKIE=${share.cookie()}")
                assertTrue("<h1" in shared, shared)
                assertFalse("insights-block" in shared, shared)
            }
        }
        others(reached(fake(listOf(item(4, 5), item(5, 4))))) { client ->
            val html = client.at("/to-do")
            assertInOrder(said(block(html)), "Remove the link: #4 waits for #5")
            assertEquals(HttpStatusCode.SeeOther to "/work-items/4/edit?from=insights&fill-unblock=5", client.form("/insights/answer", formOf(block(html), "Remove the link: #4 waits for #5")).goesTo())
        }
    }

    /** insights R3: in a product of several trackers, a page shows the insights about a work item of the trackers that it shows, and "Product" those about two trackers or more. */
    @Test
    fun showsTheTrackersOfThePage() {
        fun of(name: String) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name"))
        fun chain(name: String) = fake(listOf(item(1), item(2, 1), item(3, 1), item(4, 1)).map { it.copy(webUrl = "https://gitlab.example.org/group/$name/-/issues/${it.number}") }, "group/$name")
        others(reached(chain("app"), of("app"), "app"), reached(chain("lib"), of("lib"), "lib")) { client ->
            assertEquals(listOf("app#1 holds 3 open work items.", "lib#1 holds 3 open work items."), held(client.at("/to-do")))
            assertEquals(listOf("lib#1 holds 3 open work items."), held(client.at("/to-do?tracker=lib")))
            // Each chain is in one tracker: "Product" holds neither.
            assertFalse("insights-block" in client.at("/product"))
        }
        // The same work, open in one tracker and done in the other.
        fun twin(name: String, open: Boolean) = item(9, open = open).copy(title = "Export the report", createdAt = "2026-03-0${if (open) 1 else 3}T08:00:00Z", closedAt = "2026-03-10T08:00:00Z".takeIf { !open }, webUrl = "https://gitlab.example.org/group/$name/-/issues/9")
        others(reached(fake(listOf(twin("web", true)), "group/web"), of("web"), "web"), reached(fake(listOf(twin("cli", false)), "group/cli"), of("cli"), "cli")) { client ->
            assertEquals(listOf("web#9 is open, and the same work is done in cli#9."), held(client.at("/product")))
        }
    }

    /** product R64: the page of a subject shows, above its figures, the insights about its work items, in each tracker that the filter keeps; a work item of the same number in another tracker is not one of them. */
    @Test
    fun showsTheInsightsOfASubject() {
        fun of(name: String) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name"))
        fun chain(name: String, theme: String, other: String) = fake(listOf(item(1, labels = listOf("theme:$theme")), item(2, 1), item(3, 1), item(4, 1), item(5, labels = listOf("theme:$other"))), "group/$name")
        others(reached(chain("app", "export", "paper"), of("app"), "app"), reached(chain("lib", "paper", "export"), of("lib"), "lib")) { client ->
            val html = client.at("/product/subjects/export")
            assertEquals(listOf("app#1 holds 3 open work items."), held(html))
            assertInOrder(said(html), "What HERMES sees", "work items", "Labels of this subject")
            assertEquals(listOf("lib#1 holds 3 open work items."), held(client.at("/product/subjects/paper")))
            assertEquals(emptyList(), held(client.at("/product/subjects/paper?tracker=app")))
        }
    }

    /** insights R3: the report proposes the 3 heaviest, each with "Remove", which the address keeps beside the period and which brings in no other; several trackers have them once, above their blocks, those of the trackers shown; a shared view has none. */
    @Test
    fun proposesThreeInsights() {
        fun removals(html: String) = Regex("<a[^>]*href=\"(/report[^\"]*)\"[^>]*>Remove</a>").findAll(block(html)).map { it.groupValues[1].replace("&amp;", "&") }.toList()
        val more = (1L..4).flatMap { blocker -> listOf(item(blocker)) + (1..8 - blocker).map { item(blocker * 100 + it, blocker) } }
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a")))
        val share = ShareLink(store, roles).apply { create() }
        others(reached(fake(more), profile.copy(insights = InsightSettings(perPage = 0)))) { client ->
            val html = client.at("/report?days=14")
            assertEquals(listOf("#1 holds 7 open work items.", "#2 holds 6 open work items.", "#3 holds 5 open work items."), held(html))
            assertFalse("<button" in block(html), html)
            val first = removals(html).first()
            assertTrue(first.startsWith("/report?days=14&remove="), first)
            val without = client.at(first)
            assertEquals(listOf("#2 holds 6 open work items.", "#3 holds 5 open work items."), held(without))
            val name = first.substringAfter("remove=")
            // The forms of the period keep what was removed.
            assertEquals(2, Regex("name=\"remove\" value=\"$name\"").findAll(without).count(), without)
            assertEquals(listOf("#3 holds 5 open work items."), held(client.at(removals(without).first())))
        }
        others(reached(fake(more)), roles = roles, share = share) { client ->
            val shared = client.at("/report", "$SHARED_COOKIE=${share.cookie()}")
            assertTrue("<h1" in shared, shared)
            assertFalse("insights-block" in shared, shared)
        }
        fun of(name: String) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name"))
        fun chain(name: String) = fake(listOf(item(1), item(2, 1), item(3, 1), item(4, 1)), "group/$name")
        others(reached(chain("app"), of("app"), "app"), reached(chain("lib"), of("lib"), "lib")) { client ->
            val html = client.at("/report")
            assertEquals(listOf("app#1 holds 3 open work items.", "lib#1 holds 3 open work items."), held(html))
            assertEquals(1, Regex("id=\"insights-block\"").findAll(html).count())
            assertTrue(html.indexOf("id=\"insights-block\"") < html.indexOf("<section class=\"card\""), html)
            val lib = client.at("/report?tracker=lib")
            assertEquals(listOf("lib#1 holds 3 open work items."), held(lib))
            // The filter is in the address of "Remove", and keeps what was removed, as the two forms of the period do.
            val without = removals(lib).single()
            assertTrue("tracker=lib" in without, without)
            val name = without.substringAfter("remove=")
            val both = client.at("/report?remove=$name")
            assertEquals(3, Regex("name=\"remove\" value=\"$name\"").findAll(both).count(), both)
        }
    }

    /** insights R3: a page whose insights cannot be computed is shown without their block. */
    @Test
    fun keepsThePageWithoutTheBlock() {
        val of = reached(fake(plan))
        testApplication {
            application { toDoPage(listOf(of), store, notice, insights = Insights(listOf(of), store) { error("no clock") }) { day } }
            val answer = client.get("/to-do")
            assertEquals(HttpStatusCode.OK, answer.status)
            assertFalse("insights-block" in answer.bodyAsText())
        }
    }

    /** insights R15, R17: a chain goes from one tracker to another; a link is removed here only when the description of its work item holds it. The links of a GitHub repository are known once a refresh read them. */
    @Test
    fun followsTheLinksBetweenTrackers() {
        fun of(name: String, provider: String = "gitlab") = profile.copy(deliveryTracker = profile.deliveryTracker.copy(name = name, project = "group/$name", provider = provider, access = if (provider == "github") Access.READ else Access.WRITE))
        fun at(name: String, item: WorkItem) = item.copy(webUrl = "https://gitlab.example.org/group/$name/-/issues/${item.number}")
        val app = fake(listOf(item(13), item(14, 13), item(15).copy(description = "## ${dependencies.headings.first()}\n\n- https://gitlab.example.org/group/lib/-/issues/13\n")).map { at("app", it) }, "group/app")
        val lib = fake(listOf(item(20), item(13, open = false)).map { at("lib", it) }, "group/lib")
        val holder = "https://gitlab.example.org/group/app/-/issues/13"
        store.replaceItemLinks(API, "group/app", listOf(ItemLink(15, LinkKind.BLOCKED_BY, holder)))
        store.replaceItemLinks(API, "group/lib", listOf(ItemLink(20, LinkKind.BLOCKED_BY, holder)))
        pages(reached(app, of("app"), "app"), reached(lib, of("lib"), "lib")) { client ->
            val html = client.page()
            assertEquals(listOf("app#13 holds 3 open work items: 2 in app, 1 in lib."), facts(html))
            assertInOrder(said(html), "app#14 Title 14 waits for app#13 Remove the link", "app#15 Title 15 waits for app#13", "lib#20 Title 20 waits for app#13")
            assertEquals(1, Regex(">Remove the link<").findAll(html).count(), html)
        }
        pages(reached(app, of("app"), "app"), reached(lib, of("lib", "github"), "lib")) { client ->
            val unread = "lib: Not checked: HERMES has not read the links between the work items of this GitHub repository."
            // What a refresh leaves: why it could not read the links, nothing when it did.
            fun refreshed(failure: String) {
                store.saveSetting(API, "group/lib", "links.failure", failure)
                store.replaceItemLinks(API, "group/lib", store.itemLinks(API, "group/lib"))
            }
            assertParts(said(client.page()), unread)
            refreshed("")
            assertFalse(unread in said(client.page()))
            refreshed("HTTP 403")
            assertParts(said(client.page()), unread)
        }
    }

    /** insights R16: the page names nobody, whoever wrote the work items or has them. */
    @Test
    fun namesNoPerson() = pages(reached(fake(plan.map { it.copy(assignees = listOf("ana"), author = "ben") }))) { client ->
        val html = client.page()
        assertEquals(2, facts(html).size)
        assertFalse(Regex("\\b(ana|ben)\\b", RegexOption.IGNORE_CASE).containsMatchIn(html), html)
    }

    /** insights R17: the facts need no learning base: the page is the same with the record off. */
    @Test
    fun worksWithoutLearning() {
        val fake = fake(plan)
        val pages = listOf(true, false).map { record ->
            lateinit var html: String
            pages(reached(fake, profile.copy(learning = example.learning!!.copy(record = record)))) { client -> html = client.page() }
            html
        }
        assertEquals(2, facts(pages[0]).size)
        assertEquals(pages[0], pages[1])
    }
}
