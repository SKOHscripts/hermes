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
import com.skohscripts.hermes.core.profile.Part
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

/** What K5 to K8 and K10 say on the pages; when they say it is in TrendsTest and PaceTest. */
class TrendsPageTest {
    private var day = LocalDate.parse("2026-12-28")
    private lateinit var insights: Insights
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val format = example.dependencies!!.sectionFormat(GitLabTracker.WORK_ITEM_LINK, example.requestLink)
    private val steering = example.dependencies!!.steeringMarkers.let { Markers(it.start, it.end) }
    private val clock = Time(Instant.parse("${day}T10:00:00Z"))
    private val store = LocalStore.open(createTempDirectory("trends-page").resolve("hermes.db"), clock)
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

    /** The day of the check, on which the trackers are read from now on. */
    private fun on(that: LocalDate) {
        day = that
        clock.now = Instant.parse("${that}T10:00:00Z")
    }

    /** 4 work items done each week, from 60 weeks ago to so many [weeks] ago. */
    private fun steady(weeks: Int) = (weeks until 60).flatMap { week -> many(4) { work(7 * week + 6 + it, 5) } }
    private fun doing() = work(50, null, "state::doing")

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
                "À ce rythme, il y aura 75 fiches ouvertes dans 12 semaines, contre 65 aujourd’hui.", "« login » monte : 6 nouvelles fiches en 4 semaines, contre 0,9 d’habitude.",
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
            fun read() = store.replaceProjectCache(API, tracker.profile.deliveryTracker.project, items.map { if (it.state == WorkItemState.OPEN) it.copy(state = WorkItemState.CLOSED, closedAt = "2027-02-01T12:00:00Z") else it }, emptyList())
            day = day.plusDays(85)
            read()
            insights.outcomes.follow()
            // The tracker was not read since the last of these days: what it says of them is not whole.
            assertTrue("HERMES will say after 2027-03-22" in told(), told())
            on(day)
            read()
            insights.outcomes.follow()
            assertInOrder(told(), "Hoped for: over the next 12 weeks, no more work items opened than closed.", "List opened: 1 of 1.", "As hoped.")
            assertFalse("Followed" in told())
        }
    }

    /** insights R2, R8, R10: a pace that drops, with both numbers, what it does not say, the days off of the profile and those of the example, the panel to look at, and the list of what is in progress; "Today" says it, and no page that lists work items. */
    @Test
    fun saysThatThePaceDrops() {
        on(LocalDate.parse("2026-05-30"))
        pages(reached(steady(3) + work(8, 2) + doing(), example.copy(example = example))) { client ->
            val html = client.page()
            val fact = "The pace drops: 1 work item done in 3 weeks, for 12 usually."
            val card = cards(html).single { fact in said(it) }
            assertInOrder(
                said(card), fact,
                "The next 4 weeks usually stay under the usual pace too. It does not say that a release will be late: on public projects, releases were not late more often after such a drop. 3 of the 15 working days of these weeks were off in the profile.",
                "Look at what holds the work, its bottlenecks and its stuck work items, and plan less for the next 4 weeks.",
                "Right 80 times of 100 on public projects; without this sign, the same came true 51 times of 100: not measured here yet", "Open what is in progress",
                "Counted over the 3 weeks up to 2026-05-29, the last whole day that HERMES knows.", "Some of the days off of the profile come from the example profile: the public holidays of FR, 2026-05-15.",
            )
            assertTrue("<a href=\"/work-items#team-flow\">its bottlenecks and its stuck work items</a>" in card, card)
            assertTrue("id=\"team-flow\"" in client.page("/work-items"))
            assertEquals(listOf("/to-do"), opened(card))
            assertInOrder(checked(html, "The pace drops"), "A prediction. On public projects, it came true 80 times of 100 with this sign, 51 without it. 1 now.")
            assertTrue(fact in said(client.page("/").substringAfter("<section class=\"card today\">").substringBefore("</section>")))
            for (path in listOf("/to-do", "/themes", "/product")) assertEquals(emptyList(), held(client.page(path)), path)
        }
        // Nothing is in progress: the list is that of the open work items, and the panel says where they wait, but for a profile that names no workflow state.
        for ((profile, suggests) in listOf(example to "Look at what holds the work, its bottlenecks and its stuck work items, and plan less for the next 4 weeks.", example.copy(dependencies = null) to "Look at what holds the work, and plan less for the next 4 weeks.")) {
            pages(reached(steady(3) + work(50, null, "state::ready"), profile)) { client ->
                val card = cards(client.page()).single { "The pace drops: no work item done in 3 weeks" in said(it) }
                assertTrue(suggests in said(card), card)
                assertEquals(listOf("/work-items"), opened(card))
                val flow = client.page("/work-items").substringAfter("id=\"team-flow\"").substringBefore("</details>")
                assertEquals("#team-flow" in card, "Stuck work items: 0 unusually long, 1 beyond" in said(flow), said(flow))
            }
        }
    }

    /** insights R2: a pace that drops in French, as it did last year at the same time. */
    @Test
    fun saysThatThePaceDropsInFrench() = try {
        useLanguage("fr")
        on(LocalDate.parse("2026-06-30"))
        val twice = (3 until 52).flatMap { week -> many(4) { work(7 * week + 6 + it, 5) } } + (55 until 100).flatMap { week -> many(4) { work(7 * week + 6 + it, 5) } }
        pages(reached(twice + doing())) { client ->
            val text = said(client.page()).replace(Regex("\\p{Z}+"), " ")
            assertInOrder(
                text, "Le rythme baisse, comme l’an dernier à la même période : aucune fiche faite en 3 semaines, contre 12 d’habitude.", "Cela ne dit pas qu’une version sera en retard",
                "Regardez ce qui retient le travail, ses goulots et ses fiches immobiles, et prévoyez moins pour les 4 prochaines semaines.", "Ouvrir ce qui est en cours",
                "Compté sur les 3 semaines qui finissent le 2026-06-29, dernier jour entier que HERMES connaît. D’habitude : le milieu de ce que donnent 3 semaines tirées parmi les 26 d’avant.",
            )
        }
    } finally {
        useLanguage("en")
    }

    /** insights R15: the pace is that of each tracker, on the last whole day before it was read: one insight for each that drops, which names it, none for a tracker that HERMES did not read since, nor for a team that has not closed yet what it closes on this day of the week. */
    @Test
    fun readsThePaceOfEachTracker() {
        on(LocalDate.parse("2026-06-09"))
        val late = reached(many(300) { work(-1 + 2 * it, 1) }, name = "web")
        on(LocalDate.parse("2026-06-30"))
        pages(reached(steady(3) + doing(), name = "app"), reached(steady(0), name = "lib"), late) { client ->
            val html = client.page()
            assertEquals(listOf("The pace drops in app: no work item done in 3 weeks, for 12 usually."), facts(html).filter { "pace" in it })
            val card = cards(html).single { "pace" in it }
            assertTrue("<a href=\"/work-items?tracker=app#team-flow\">" in card, card)
            assertEquals(listOf("/to-do?tracker=app"), opened(card))
            assertEquals(emptyList(), held(client.page("/product")))
        }
        pages(reached(steady(3), name = "app"), reached(steady(3), name = "lib")) { client -> assertEquals(2, facts(client.page()).count { "The pace drops in " in it }) }
        val weekly = (1 until 60).flatMap { week -> many(4) { work(7 * week + 5, 5) } }
        pages(reached(weekly)) { client -> assertInOrder(checked(client.page(), "The pace drops"), "51 without it. None now.") }
    }

    /**
     * insights R15: of a tracker that is not in "To do" while another one is, the page says what the work items of the others wait for, a subject that rises, and a pace that drops when something waits
     * for it, with what the person can do from here; the rest is not looked for there, and the page says why. Without any tracker in "To do", nothing says who works where, and every kind is looked for.
     */
    @Test
    fun asksNothingOfAFollowedTeam() {
        on(LocalDate.parse("2026-06-30"))
        val follows = example.copy(deliveryTracker = example.deliveryTracker.copy(parts = Part.entries.toSet() - Part.QUEUES))
        val theirs = steady(3) + growing() + old() + slow()
        val held = work(200, null, "state::ready")
        fun waits() = many(3) { work(30, null, "state::ready").copy(description = "## Blocked by\n\n- https://gitlab.example.org/group/lib/-/issues/${held.number}\n") }
        val lib = "lib#${held.number}"
        val notThere = "lib: Not looked for: this tracker is not in “To do”, and only the team that works in it could act."
        val left = listOf("The release holds too much", "The open work grows", "Will not be done", "A subject takes longer")
        pages(reached(quiet() + waits(), name = "app"), reached(theirs + held, follows, "lib")) { client ->
            val html = client.page()
            assertEquals(setOf("The pace drops in lib: no work item done in 3 weeks, for 13 usually.", "$lib holds 3 open work items: 3 in app."), facts(html).toSet())
            val cards = cards(html).map(::said)
            assertInOrder(cards.single { "holds 3" in it }, "Ask the team of $lib when it will be done, put it in “To do” if you do it yourselves, or remove the link if it no longer holds.", "Open $lib in the tracker")
            assertInOrder(cards.single { "pace" in it }, "Expect less from it for the next 4 weeks: 3 of your open work items wait for one of its own.")
            assertEquals(emptyList(), opened(html).filter { "/edit" in it })
            for (kind in left) assertInOrder(checked(html, kind), notThere)
            assertInOrder(checked(html, "The open work grows"), "A prediction.", "None now.", notThere)
        }
        pages(reached(quiet(), name = "app"), reached(quiet() + rising(), follows, "lib")) { client ->
            assertEquals(listOf("\"login\" rises: 6 new work items in 4 weeks, for 0.9 usually. By tracker: 6 in lib."), facts(client.page()))
        }
        // Nothing of ours waits for it: its pace is its own affair.
        pages(reached(quiet(), name = "app"), reached(theirs, follows, "lib")) { client ->
            val html = client.page()
            assertFalse("The pace drops in lib" in said(html), html)
            assertInOrder(checked(html, "The pace drops"), "None now.", "lib: Not looked for: this tracker is not in “To do”, and none of your open work items waits for one of its own.")
        }
        // Too few of ours for a prediction, however many are read elsewhere.
        pages(reached(waits(), name = "app"), reached(theirs + held, follows, "lib")) { client ->
            assertInOrder(checked(client.page(), "Will not be done"), "Not checked: a prediction needs 60 work items at least.", notThere)
        }
        pages(reached(theirs + held, follows)) { client ->
            val html = client.page()
            assertFalse("Not looked for" in said(html), html)
            assertEquals(4, facts(html).size, html)
        }
        try {
            useLanguage("fr")
            pages(reached(quiet() + waits(), name = "app"), reached(theirs + held, follows, "lib")) { client ->
                val text = said(client.page()).replace(Regex("\\p{Z}+"), " ")
                for (part in listOf(
                    "Demandez à l’équipe de $lib quand elle sera faite, mettez-la dans « À faire » si vous la faites vous-même, ou retirez le lien s’il ne tient plus.",
                    "Attendez-en moins pendant les 4 prochaines semaines : 3 de vos fiches ouvertes attendent une des siennes.",
                    "lib : Non cherché : cet outil n’est pas dans « À faire », et seule l’équipe qui y travaille pourrait agir.",
                )) assertTrue(part in text, "missing: $part\n$text")
            }
        } finally {
            useLanguage("en")
        }
    }

    /** insights R13: what was hoped for of a pace that drops is as much done as usual over the next 4 weeks. */
    @Test
    fun saysWhetherThePaceCameBack() {
        on(LocalDate.parse("2026-06-30"))
        val items = steady(3)
        val tracker = reached(items)
        pages(tracker) { client ->
            client.submitForm("/insights/answer", Parameters.build {
                append("insight", Regex("name=\"insight\" value=\"(K10[^\"]*)\"").find(client.page())!!.groupValues[1])
                append("answer", "later")
            })
            on(day.plusDays(29))
            store.replaceProjectCache(API, tracker.profile.deliveryTracker.project, items + many(16) { work(20, 2) }, emptyList())
            insights.outcomes.follow()
            assertInOrder(
                said(client.page().substringAfter("id=\"insights-outcomes\"").substringBefore("</details>")), "Hoped for: over the next 4 weeks, as many work items done as usual, or more.", "Put aside: 1 of 1.",
                "2026-06-30 · The pace drops", "Over the next 4 weeks, 16 work items were done, for 16 usually. As hoped.",
            )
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
        // On 28 December, then on a day like the others, in a tracker too young, and in one that was last read in January.
        val year = "Not checked from 22 November to 23 January: this sign was not measured at the end of a year."
        pages(reached(quiet())) { client -> assertInOrder(checked(client.page(), "The pace drops"), year) }
        on(LocalDate.parse("2027-01-20"))
        val old = reached(quiet(), name = "old")
        on(LocalDate.parse("2027-02-20"))
        pages(old, reached(quiet().take(59), name = "young"), reached(quiet(), name = "app")) { client ->
            assertInOrder(checked(client.page(), "The pace drops"), "old: $year", "young: Not checked: the usual pace needs 60 work items, and 29 weeks of past with work done in 4 of them at least.")
        }
        pages(reached(quiet()), computed = false) { client -> assertInOrder(checked(client.page(), "The pace drops"), "Not checked yet: HERMES is computing this prediction.") }
    }

    /** insights R17: a sign that the past is too short for is not said to have nothing now: the page says what it needs, and from which day it can be, and does not count it among what was checked. */
    @Test
    fun saysThatThePastIsTooShort() {
        val young = many(60) { work(1 + it, 1) }
        fun kinds(html: String) = Regex("([0-9]+) kinds? checked on").find(visible(html))!!.groupValues[1].toInt()
        var all = 0
        pages(reached(quiet() + slow().map { it.copy(closedAt = it.closedAt ?: it.createdAt, state = WorkItemState.CLOSED) })) { client -> all = kinds(client.page()) }
        pages(reached(young)) { client ->
            val html = client.page()
            for ((name, said) in listOf(
                "The open work grows" to "Not checked: this sign needs 12 weeks of past. It can be checked from 2027-01-21 at the earliest.",
                "Will not be done" to "Not checked: this sign needs 20 work items that were still open after 180 days, opened 360 days ago or more. It can be checked from 2027-10-24 at the earliest.",
                "A subject rises" to "Not checked: this sign needs 30 weeks of past. It can be checked from 2027-05-27 at the earliest.",
                "A subject takes longer" to "Not checked: this sign needs a subject with 20 work items opened 90 days ago or more, and 20 without it.",
            )) checked(html, name).let { line ->
                assertInOrder(line, said)
                assertFalse("None now" in line, line)
            }
            assertEquals(all - 4, kinds(html))
        }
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
        // In each of 20 trackers, the pace dropped 4 weeks ago, then came back at once; in another one, it drops today.
        on(LocalDate.parse("2026-06-30"))
        fun paced(vararg weeks: IntRange) = weeks.flatMap { it }.flatMap { week -> many(4) { work(7 * week + 6 + it, 5) } }
        pages(*Array(20) { reached(paced(0..3, 7..36), name = "t$it") }, reached(paced(3..36), name = "app")) { client ->
            val html = client.page()
            assertFalse("The pace drops in" in said(html), html)
            assertInOrder(checked(html, "The pace drops"), "Not shown: right 0 times of 20 here, less than once in two.")
        }
    }
}
