package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.behindAccess
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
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
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"

/** What K5 to K8 say on the pages; when they say it is in TrendsTest. */
class TrendsPageTest {
    private var day = LocalDate.parse("2026-12-28")
    private lateinit var insights: Insights
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val format = example.dependencies!!.sectionFormat(GitLabTracker.WORK_ITEM_LINK, example.requestLink)
    private val steering = example.dependencies!!.steeringMarkers.let { Markers(it.start, it.end) }
    private val store = LocalStore.open(createTempDirectory("trends-page").resolve("hermes.db"), Time(Instant.parse("${day}T10:00:00Z")))
    private val notice = Notice()
    private val errors = mutableListOf<String>()
    private var number = 0L

    @AfterTest
    fun close() = store.close()

    /** A work item opened so many days [before] the check, and closed after some [days] when they are given. */
    private fun work(before: Int, days: Int? = null, vararg labels: String): WorkItem = (++number).let { one ->
        WorkItem(
            one, "Work $one", if (days == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/i/$one", labels = labels.toList(),
            createdAt = "${day.minusDays(before.toLong())}T08:00:00Z", closedAt = days?.let { "${day.minusDays(before - it.toLong())}T12:00:00Z" },
        )
    }

    private fun many(times: Int, one: (Int) -> WorkItem) = (0 until times).map(one)

    /** One work item every four days, done in ten: nothing to say of it. */
    private fun quiet() = many(225) { work(12 + 4 * it, 10) }
    private fun growing() = many(12) { work(1 + 7 * it) }
    private fun old() = many(30) { work(400 + it) } + many(2) { work(700 + it, 200) }
    private fun rising() = many(6) { work(40 + 28 * it, 5, "theme:login") } + many(5) { work(2 + 3 * it, 1, "theme:login") } + work(20, null, "theme:login")
    private fun slow() = many(30) { work(100 + 20 * it, if (it < 8) 10 else null, "theme:reports") }

    private fun reached(items: List<WorkItem>, profile: Profile = example, name: String? = null): Reached {
        val delivery = profile.deliveryTracker.let { if (name == null) it else it.copy(name = name, project = "group/$name") }
        val own = profile.copy(deliveryTracker = delivery)
        val milestones = listOf(Milestone(1, "1.0", true, dueDate = "2027-06-30"))
        store.replaceProjectCache(API, delivery.project, items, milestones)
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(delivery.project, items, milestones, listOf(Member(1, "ana", "Ana Example"))) }
        val dryRun = DryRun(store, delivery, byDefault = false)
        return Reached(own, behindAccess(delivery, dryRun.lock(GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(fake), descriptionWrites(own, store), retries = 0))), dryRun, name = name)
    }

    private fun pages(vararg trackers: Reached, roles: RoleStore? = null, computed: Boolean = true, check: suspend (HttpClient) -> Unit) = testApplication {
        insights = Insights(trackers.toList(), store) { day }
        application {
            if (roles != null) install(RoleGate) { this.roles = roles }
            insightsPage(insights, store, notice)
            backlogPage(trackers.toList(), store, notice) { day }
            themesPages(trackers.toList(), store, notice, errors::add, insights = insights)
            toDoPage(trackers.toList(), store, notice, insights = insights) { day }
            productPage(trackers.toList(), store, notice, insights) { day }
            reportPage(trackers.toList(), store, insights = insights) { day }
            homePage({ installation() }, today = trackers.first().let { Today(trackers.toList(), store, LinkSync(it.profile, store, it.dryRun, tracker = it.tracker), insights, errors::add) { day } })
        }
        if (computed) insights.signs.compute()
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String = "/insights", cookie: String? = null) = get(path) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    private fun said(html: String) = visible(html.replace(Regex("</?a\\b[^>]*>"), ""))

    private fun cards(html: String) = Regex("<section class=\"card\">(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()

    /** The facts of the page, or of the block above the list of another one. */
    private fun facts(html: String) = cards(html).map { said(it.substringAfter("<h2>").substringBefore("</h2>")) }
    private fun held(html: String) = Regex("<strong>(.*?)</strong>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringAfter("id=\"insights-block\"", "").substringBefore("</section>")).map { said(it.groupValues[1]) }.toList()

    private fun assertInOrder(text: String, vararg parts: String) {
        var from = 0
        for (part in parts) {
            val at = text.indexOf(part, from)
            assertTrue(at >= 0, "missing after $from: $part\n$text")
            from = at + part.length
        }
    }

    /** What "What HERMES checks" says of the kind of that [name]. */
    private fun checked(html: String, name: String) = visible(html.substringAfter("What HERMES checks").substringAfter(">$name</dt>").substringBefore("</div>"))

    /** The addresses that the buttons of a page open. */
    private fun opened(html: String) = Regex("name=\"open\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    /** insights R2, R8: each sign has its fact, what it changes, what to do, how often it was right for 100 cases of the public projects, and what was counted, before the work items, the oldest first; it is counted in "What HERMES checks". */
    @Test
    fun saysWhatItCounted() = pages(reached(quiet() + growing() + old() + rising() + slow())) { client ->
        val html = client.page()
        val (never, slow, grows, rises) = cards(html).map(::said)
        assertInOrder(
            never, "52 open work items that nobody planned are 6 months old or more: at that age, 4 of 100 were done within the next 6 months here.", "They are 80 % of the open work.", "Go through them: close them, or give them a release.",
            "Right 93 times of 100 on public projects; without this sign, the same came true 75 times of 100: not measured here yet", "Tick the 50 oldest", "Where this comes from",
            "Of the 49 work items that reached 6 months here, 2 were done within the 180 days that followed. Those in a release, in progress, put off, or that another open work item waits for are not counted.", "and 32 more",
        )
        assertInOrder(
            slow, "\"reports\" takes longer: 26 % of its work items are done within 90 days, for 85 % of the others.", "At the pace of the others, 17 more of its 30 work items of the last 2 years would have been done within 90 days.",
            "Cut the work items of \"reports\" smaller, or plan them earlier.", "Right 87 times of 100 on public projects; without this sign, the same came true 72 times of 100", "Open the work items \"reports\"",
            "Over the work items opened in the 2 years that end 90 days ago: 8 of 30 of this subject, 186 of 218 of the others.",
        )
        assertInOrder(
            grows, "The open work grows: 38 work items opened in 12 weeks, 28 closed.", "At this pace, 75 work items will be open in 12 weeks, for 65 today.", "Sort what comes in, or close what will not be done.",
            "Right 78 times of 100 on public projects; without this sign, the same came true 68 times of 100", "Open the open work items", "Counted by week: over these 12 weeks, more was opened than closed, beyond chance.",
        )
        assertInOrder(
            rises, "\"login\" rises: 6 new work items in 4 weeks, for 0.9 usually.", "Expect about 2 more in the next 4 weeks.", "Look for one cause behind these 6 work items.",
            "Right 66 times of 100 on public projects; without this sign, the same came true 43 times of 100", "Usually: the mean of the 26 weeks before.",
        )
        assertInOrder(checked(html, "Will not be done"), "A prediction. On public projects, it came true 93 times of 100 with this sign, 75 without it. 1 now.")
    }

    /** insights R2: the sentences in French, whose apostrophes and quotation marks are not those of a pattern. */
    @Test
    fun saysItInFrench() = try {
        useLanguage("fr")
        pages(reached(quiet() + growing() + old() + rising() + slow())) { client ->
            // A French text has spaces that do not break.
            val text = said(client.page()).replace(Regex("\\p{Z}+"), " ")
            assertInOrder(
                text, "52 fiches ouvertes que personne n’a planifiées ont 6 mois ou plus : à cet âge, 4 sur 100 ont été faites dans les 6 mois suivants ici.",
                "« reports » prend plus de temps : 26 % de ses fiches sont faites en 90 jours, contre 85 % des autres.", "sur ses 30 fiches des 2 dernières années, 17 de plus auraient été faites en 90 jours.",
                "À ce rythme, il y aura 75 fiches ouvertes dans 12 semaines, contre 65 aujourd’hui.", "« login » monte : 6 nouvelles fiches en 4 semaines, contre 0.9 d’habitude.",
            )
        }
    } finally {
        useLanguage("en")
    }

    /** insights R13: the button of a sign opens a list, which the tracker never shows as a change: the page says that the list was opened, and once its weeks are over whether what the sign said came true. */
    @Test
    fun saysWhatCameOfASign() {
        val items = quiet() + growing()
        val tracker = reached(items)
        pages(tracker) { client ->
            suspend fun told() = said(client.page().substringAfter("id=\"insights-outcomes\"").substringBefore("</details>"))
            val html = client.page()
            client.submitForm("/insights/answer", Parameters.build {
                append("insight", Regex("name=\"insight\" value=\"([^\"]*)\"").find(html)!!.groupValues[1])
                append("answer", "applied")
                append("open", Regex("name=\"open\" value=\"([^\"]*)\"").find(html)!!.groupValues[1].replace("&amp;", "&"))
            })
            insights.outcomes.follow()
            assertInOrder(told(), "2026-12-28 · The open work grows", "The open work grows: 30 work items opened in 12 weeks, 21 closed.", "The list of these work items was opened that day. HERMES will say after 2027-03-22 what came of it.")
            day = day.plusDays(85)
            store.replaceProjectCache(API, tracker.profile.deliveryTracker.project, items.map { if (it.state == WorkItemState.OPEN) it.copy(state = WorkItemState.CLOSED, closedAt = "2027-02-01T12:00:00Z") else it }, emptyList())
            insights.outcomes.follow()
            assertInOrder(told(), "Hoped for: over the next 12 weeks, no more work items opened than closed.", "List opened: 1 of 1.", "As hoped.")
            assertFalse("Followed" in told())
        }
    }

    /** insights R18: the day of a burst is said, and what was opened in it is not counted. */
    @Test
    fun saysWhichDayIsLeftOut() = pages(reached(quiet() + growing() + many(30) { work(10).copy(author = "ana") })) { client ->
        assertInOrder(said(cards(client.page()).single { "grows" in it }), "The open work grows: 30 work items opened in 12 weeks, 21 closed.", "Not counted: what one account opened in a burst on 2026-12-18.")
    }

    /** insights R3: the overview of the themes and the page of a theme hold what rises or takes longer among them; "To do" holds none of the four, and "Product" what covers two trackers. */
    @Test
    fun showsASubjectWhereItIs() {
        val rises = "\"login\" rises: 6 new work items in 4 weeks, for 0.9 usually."
        val slow = "\"reports\" takes longer: 26 % of its work items are done within 90 days, for 85 % of the others."
        pages(reached(quiet() + growing() + old() + rising() + slow())) { client ->
            assertEquals(listOf(slow, rises), held(client.page("/themes")))
            assertEquals(listOf(rises), held(client.page("/themes/login")))
            assertEquals(listOf(slow), held(client.page("/themes/reports")))
            assertEquals(emptyList(), held(client.page("/to-do")))
        }
        pages(reached(quiet() + rising(), name = "app"), reached(quiet() + rising(), name = "lib")) { client ->
            val both = "\"login\" rises: 12 new work items in 4 weeks, for 1.8 usually. By tracker: 6 in app, 6 in lib."
            for (path in listOf("/themes", "/themes/app/login", "/product/subjects/login", "/product")) assertEquals(listOf(both), held(client.page(path)), path)
        }
    }

    /** insights R3: "Today" and the report say a fact before what is counted over many work items, however heavy; without a fact, they say the heaviest of these. */
    @Test
    fun saysAFactBeforeATrend() {
        val counted = quiet() + growing() + old() + rising() + slow()
        fun first(html: String) = said(html.substringAfter("<section class=\"card today\">").substringBefore("</section>"))
        pages(reached(counted)) { client ->
            val said = facts(client.page())
            assertTrue(said.first() in first(client.page("/")), client.page("/"))
            assertEquals(said.take(3), held(client.page("/report")))
        }
        val holder = work(3)
        val waiting = many(3) { work(3).let { one -> one.copy(description = withBlockedBySection("", listOf(holder.number), emptyMap(), listOf(holder.number), format, steering)) } }
        pages(reached(counted + holder + waiting)) { client ->
            val fact = "#${holder.number} holds 3 open work items."
            val said = facts(client.page())
            assertTrue(said.indexOf(fact) > 2, "$said")
            assertTrue(fact in first(client.page("/")), client.page("/"))
            assertEquals(listOf(fact) + said.take(2), held(client.page("/report")))
        }
    }

    /** insights R10: the buttons open the list of the open work items, the one of the subject, or the oldest ticked for a release to choose; without the right to write, a link takes their place. */
    @Test
    fun opensTheWorkItemsToLookAt() {
        val items = quiet() + growing() + old() + rising()
        val one = reached(items)
        pages(one) { client ->
            val addresses = opened(client.page())
            val ticks = addresses.first()
            assertEquals(listOf("/work-items", "/work-items?label=theme%3Alogin"), addresses.drop(1))
            assertTrue(ticks.startsWith("/work-items?from=insights&select=") && ticks.endsWith("#bulk-edit"), ticks)
            val list = client.page(ticks.substringBefore('#'))
            assertEquals(30, Regex("<input[^>]*name=\"item\" value=\"[0-9]+\"[^>]*checked").findAll(list).count(), list)
            val form = list.substringAfter("id=\"bulk-edit\"")
            assertTrue(form.substringBefore('>').contains("open") && "HERMES filled this form in: nothing is written until you save." in form && "<a href=\"/insights\">" in form, form)
            assertFalse("selected" in form.substringAfter("<select name=\"milestone\"").substringBefore("</select>"), form)
            val pressed = client.submitForm("/insights/answer", Parameters.build { append("insight", Regex("name=\"insight\" value=\"(K6[^\"]*)\"").find(client.page())!!.groupValues[1]); append("open", ticks); append("answer", "applied") })
            assertEquals(ticks, pressed.headers[HttpHeaders.Location])
        }
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "a"), "Reader" to roles.role(READER, "r")))
        pages(one, roles = roles) { client ->
            val html = client.page(cookie = "$SESSION_COOKIE=${roles.cookie("Reader")}")
            assertEquals(emptyList(), opened(html))
            assertTrue("<a href=\"/work-items\">Open the open work items</a>" in cards(html).first(), html)
        }
        pages(reached(items, example.copy(deliveryTracker = example.deliveryTracker.copy(access = Access.READ)))) { client -> assertEquals("/work-items", opened(client.page()).first()) }
    }

    /** insights R6: before the signs are drawn again, those whose work items were given a release or closed are gone, and the others stay. */
    @Test
    fun leavesWhatHasChanged() {
        val items = quiet() + growing() + old()
        pages(reached(items)) { client ->
            assertEquals(2, facts(client.page()).size)
            store.replaceProjectCache(API, example.deliveryTracker.project, items.map { if (it.number == 240L) it.copy(milestone = "1.0") else it }, emptyList())
            assertEquals(listOf("The open work grows: 30 work items opened in 12 weeks, 21 closed."), facts(client.page()))
        }
    }

    /** insights R15: over several trackers, a sign says the figure of each. */
    @Test
    fun givesTheFigureOfEachTracker() = pages(reached(quiet() + growing() + old(), name = "app"), reached(quiet() + growing(), name = "lib")) { client ->
        val html = client.page()
        assertEquals(
            listOf(
                "30 open work items that nobody planned are 6 months old or more: at that age, 6 of 100 were done within the next 6 months here. By tracker: 30 in app.",
                "The open work grows: 60 work items opened in 12 weeks, 42 closed. By tracker: +9 in app, +9 in lib.",
            ),
            facts(html),
        )
        assertTrue(opened(html).first().startsWith("/work-items?tracker=app&from=insights&select=app%23"), html)
        assertEquals(1, held(client.page("/product")).size)
    }

    /** insights R17: a kind that predicts says why it is not checked: under 60 work items, not computed yet, or a profile that names no theme nor criterion; a kind that the profile hides is not there. */
    @Test
    fun saysWhyNothingIsPredicted() {
        val names = listOf("The open work grows", "Will not be done", "A subject rises", "A subject takes longer")
        pages(reached(quiet().take(59))) { client -> for (name in names) assertInOrder(checked(client.page(), name), "Not checked: a prediction needs 60 work items at least.") }
        pages(reached(quiet()), computed = false) { client -> for (name in names) assertInOrder(checked(client.page(), name), "Not checked yet: HERMES is computing this prediction.") }
        val bare = example.copy(dependencies = example.dependencies!!.copy(themes = null), categorisation = null)
        pages(reached(quiet(), bare)) { client ->
            val html = client.page()
            for (name in names.drop(2)) assertInOrder(checked(html, name), "Not checked: the profile names no theme nor criterion (key dependencies.themes). Settings")
            assertInOrder(checked(html, names.first()), "None now.")
        }
        pages(reached(quiet() + growing(), example.copy(insights = InsightSettings(hidden = listOf("K5"))))) { client -> assertFalse(names.first() in client.page()) }
    }

    /** insights R7, R9: a kind that was wrong on the past of the product is not shown, and the page says what it was worth there. */
    @Test
    fun hidesTheKindThatIsNotRight() {
        // 20 themes rose 8 weeks ago, and nothing came since.
        val risen = (1..20).flatMap { theme -> listOf(work(150, 5, "theme:t$theme")) + many(5) { work(58 + it, 1, "theme:t$theme") } }
        pages(reached(quiet() + rising() + risen)) { client ->
            val html = client.page()
            assertFalse("rises:" in said(html), html)
            assertInOrder(checked(html, "A subject rises"), "Not shown: right 0 times of 20 here, less than once in two.")
        }
    }
}
