package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.SUGGESTIONS
import com.skohscripts.hermes.core.learning.TEXTS
import com.skohscripts.hermes.core.learning.TextTrial
import com.skohscripts.hermes.core.learning.TextTrials
import com.skohscripts.hermes.core.profile.CategorisationSettings
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.KeptTexts
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

private const val TODAY = "2026-03-18"

/** The values that HERMES suggests on "Categorise" and their page (machine-learning § The suggested values). */
class SuggestionsPageTest {
    private val text = File("../profiles/example.json").readText()
    private val example = parseProfile(text).copy(categorisation = CategorisationSettings(listOf("Type=type::", "Theme=theme:")), learning = LearningSettings(enabled = true))
    private val settings = example.deliveryTracker
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val err = mutableListOf<String>()
    private var dir = createTempDirectory("suggestions-page-test")
    private val fake = FakeGitLab(TEST_TOKEN)

    private val said = mapOf(
        "type::bug" to "crash error broken fails wrong freezes stops lost".split(" "),
        "type::feature" to "add offer allow new support choose propose extend".split(" "),
    )

    private fun ago(days: Int) = "${LocalDate.parse(TODAY).minusDays(days.toLong())}"

    /** A work item whose words are those of a [type], created so many days [before]; [labelled] when it bears it. */
    private fun item(number: Long, type: String, before: Int, labelled: Boolean): WorkItem {
        val words = said.getValue(type).shuffled(Random(number)).take(5)
        return WorkItem(
            number, "${words.take(3).joinToString(" ")} page", if (labelled) WorkItemState.CLOSED else WorkItemState.OPEN, "https://gitlab.example.org/issues/$number",
            words.drop(3).joinToString(" "), labels = if (labelled) listOf(type) else emptyList(), createdAt = "${ago(before)}T08:00:00Z", closedAt = if (labelled) "${ago(before - 5)}T08:00:00Z" else null,
        )
    }

    private fun past(count: Int) = (1..count).map { item(100L + it, if (it % 3 == 0) "type::feature" else "type::bug", 10 + count - it, labelled = true) }
    private val open = listOf(item(1, "type::bug", 3, false), item(2, "type::bug", 2, false), item(3, "type::feature", 1, false), WorkItem(4, "Nothing alike", WorkItemState.OPEN, "", createdAt = "${ago(1)}T08:00:00Z"))

    private fun tracker(profile: Profile, items: List<WorkItem>): DeliveryTracker {
        val project = profile.deliveryTracker
        fake.addProject(project.project, items)
        // Each was labelled two days after its creation.
        for (one in items) for (label in one.labels) fake.addHistory(project.project, one.number, labels = listOf(HistoryEvent(one.number, true, "${LocalDate.parse(one.createdAt!!.take(10)).plusDays(2)}T09:00:00Z", label)))
        return GitLabTracker(project.apiUrl, project.project, TEST_TOKEN, mockClient(fake), retries = 0)
    }

    /** The start of what "Categorise", the suggested values and "Training" say of the public projects. */
    private val elsewhere = "On 15 public projects, a suggested type was right 86 times out of 100"

    private inner class Pages(val client: HttpClient, private val trackers: List<Reached>, private val store: LocalStore) {
        val record get() = trackers.first().record!!

        suspend fun html(path: String) = client.get(path).bodyAsText()
        suspend fun said(path: String) = visible(html(path))
        suspend fun send(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse =
            client.submitForm(path, parameters { for ((name, value) in fields) append(name, value) }) { origin?.let { header(HttpHeaders.Origin, it) } }

        /** What each tracker gives now, then the trainings that follow. */
        suspend fun refresh() {
            for (one in trackers) refreshCache(one.tracker, store, one.profile.deliveryTracker, one.profile.tracking(null), one.record)
            trained()
        }

        suspend fun trained() {
            trackers.first().record?.replay()?.join()
            trackers.first().record?.suggesting?.join()
        }
    }

    /** Runs [check] on the pages of a product that follows the [items] of each profile, once they and their past were read and learned from. */
    private fun pages(items: Map<Profile, List<WorkItem>>, recorded: Boolean = true, shared: Boolean = false, reads: Boolean = false, dry: Boolean = false, check: suspend Pages.() -> Unit) {
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val first = if (recorded) openRecord(items.keys.first(), dir, err::add, clock, milestones = store::milestones) else null
        val trackers = items.entries.mapIndexed { index, (profile, own) ->
            val tracker = tracker(profile, own).let { if (reads) object : DeliveryTracker by it { override val capabilities = it.capabilities - Capability.WRITES } else it }
            Reached(profile, tracker, if (dry) DryRun(store, profile.deliveryTracker, forced = true) else writing(profile, store), if (index == 0) first else first?.of(profile), profile.deliveryTracker.name.ifEmpty { null })
        }
        val roles = RoleStore(store, rounds = 1000)
        val share = ShareLink(store, roles)
        testApplication {
            application {
                if (shared) install(RoleGate) {
                    this.roles = roles
                    this.share = share
                }
                sharePages(share, Notice())
                categorisationPage(trackers, store, Notice(), err::add) { TODAY }
                trainingPage(trackers, store, dir.resolve("profile.json").also { Files.writeString(it, text) }, Notice()) { TODAY }
                dryRunPages(trackers, store, Notice())
            }
            val client = createClient { install(HttpCookies) }
            if (shared) {
                roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
                share.create()
                client.get("/shared/${share.token}")
            }
            with(Pages(client, trackers, store)) {
                refresh()
                for (one in trackers) backfillHistory(one.tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, one.record)
                trained()
                check()
            }
        }
        first?.close()
        store.close()
    }

    private fun pages(items: List<WorkItem>, recorded: Boolean = true, shared: Boolean = false, reads: Boolean = false, dry: Boolean = false, profile: Profile = example, check: suspend Pages.() -> Unit) =
        pages(mapOf(profile to items), recorded, shared, reads, dry, check)

    /** The boxes of the page, by what they name, and whether each is ticked; then the lines that are open. */
    private fun boxes(html: String) = Regex("name=\"suggestion\" value=\"([^\"]+)\"( checked)?").findAll(html).map { it.groupValues[1] to it.groupValues[2].isNotEmpty() }.toList()
    private fun opened(html: String) = Regex("<details[^>]*id=\"(value-[^\"]+)\"[^>]*open").findAll(html).map { it.groupValues[1] }.toList()

    private fun outcomes(project: String = settings.project) =
        LearningStore.open(dir.resolve(LEARNING_FILE)).use { base -> base.predictions(settings.apiUrl, project, SUGGESTIONS).associate { it.subject to it.outcome } }

    private fun labels(number: Long, project: String = settings.project) = fake.workItem(project, number).labels

    private fun assertParts(shown: String, vararg parts: String) = parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") }

    /**
     * machine-learning R14, R29, R47, R63, R66: a row that lacks a type has the value suggested, its share, the three work items that weighed the most and what
     * such values were worth, with "Apply" and "Not this"; under the table, what found them and where they come from. "Apply" writes the label as
     * "Save" does; what is refused is not suggested again; each is recorded once, and answered once the work item has a value.
     */
    @Test
    fun suggestsInTheRows() {
        pages(open + past(130)) {
            val shown = said("/categorisation")
            assertParts(
                shown, "learned HERMES suggests 3 values for what the open work items lack. Go through them, value by value",
                "Not measured here yet. Apply Not this", "Found by the words of the titles and of the descriptions. Type: not measured here yet: 30 of the 50 past work items needed. Training",
                "Where this comes from", "Trained on 2026-03-18.", "Type: 130 categorised. Suggested from a share of 80\u00A0% on.", "Theme: 0 of the 200 categorised work items needed.",
            )
            assertTrue(Regex("#1 [a-z ]+ page .{10,90} Type missing learned type::bug \\d\\d.%, as #\\d+ , #\\d+ , #\\d+ \\. Not measured here yet\\. Apply Not this no change").containsMatchIn(shown), shown)
            for (page in listOf(shown, said(SUGGESTIONS_PAGE), said(TRAINING_PAGE))) assertEquals(1, page.split(elsewhere).size - 1, page)
            // Nothing for the one whose words say nothing.
            assertEquals(3, Regex(" Apply Not this ").findAll(shown).count(), shown)
            assertEquals(mapOf<String, String?>("1 type::bug" to null, "2 type::bug" to null, "3 type::feature" to null), outcomes())

            // The button of the row, whatever its list says for the same criterion.
            send("/categorisation/1", "back" to "", "label" to "type::feature", "suggested" to "type::bug")
            assertEquals(listOf("type::bug"), labels(1))
            send(SUGGESTIONS_PAGE, "back" to "days=7", "refuse" to "3 type::feature").let {
                assertTrue("/categorisation?days=7" in "${it.headers[HttpHeaders.Location]}", "${it.status} ${it.headers}")
            }
            assertParts(said("/categorisation?days=7"), "1 value refused: HERMES will not suggest it again.", "HERMES suggests 1 value for")
            assertEquals(emptyList(), labels(3))
            // A value suggested before the criterion was filled leaves it as it is.
            send("/categorisation/1", "back" to "", "suggested" to "type::feature")
            assertEquals(listOf("type::bug"), labels(1))

            refresh()
            assertFalse("type::feature 9" in said("/categorisation"))
            assertEquals(mapOf("1 type::bug" to "applied", "2 type::bug" to null, "3 type::feature" to "refused"), outcomes())
            assertParts(said(TRAINING_PAGE), "Suggested values, Type: not measured here yet: ", "Suggested on the pages so far: 3, of which 1 applied, 1 refused and 1 without answer. They are counted apart.")
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R29: the page of the suggested values has one line for each value, the surest first, its boxes empty; an address ticks all those of a value
     * and opens its line. The ticked ones are applied together, or refused. Nothing ticked changes nothing, and what is not suggested is not written.
     */
    @Test
    fun answersValueByValue() {
        pages(open + past(130)) {
            val html = html(SUGGESTIONS_PAGE)
            assertParts(visible(html), "Type: bug 2 work items, from ", "Type: feature 1 work item, ", "Apply the ticked ones Not this, for the ticked ones")
            assertEquals(listOf("1 type::bug", "2 type::bug", "3 type::feature"), boxes(html).map { it.first }.sorted())
            assertEquals(emptyList(), boxes(html).filter { it.second })
            assertEquals(1, opened(html).size, html)
            for ((type, tick, numbers) in listOf(Triple("bug", "Tick these 2 work items", listOf("1", "2")), Triple("feature", "Tick this work item", listOf("3")))) {
                val (address, place) = Regex("<a href=\"([^\"#]+)#(value-\\d)\"[^>]*aria-label=\"$tick, Type: $type\">$tick</a>").find(html)!!.destructured
                val back = html(address)
                assertEquals(numbers.map { "$it type::$type" }, boxes(back).filter { it.second }.map { it.first }.sorted())
                assertEquals(listOf(place), opened(back))
            }
            // An address kept from another day ticks nothing.
            html("$SUGGESTIONS_PAGE?tick=type%3A%3Agone").let { old -> assertTrue(boxes(old).none { it.second } && opened(old) == opened(html)) }

            assertEquals(HttpStatusCode.Forbidden, send(SUGGESTIONS_PAGE, "suggestion" to "1 type::bug", "answer" to "applied", origin = "https://elsewhere.example").status)
            send(SUGGESTIONS_PAGE, "answer" to "applied")
            assertParts(said(SUGGESTIONS_PAGE), "Nothing is ticked: nothing was changed.")
            send(SUGGESTIONS_PAGE, "suggestion" to "1 type::feature", "suggestion" to "4 type::bug", "answer" to "applied")
            assertParts(said(SUGGESTIONS_PAGE), "These values are no longer suggested: nothing was changed.")
            assertEquals(emptyList(), (1L..4L).flatMap { labels(it) })

            send(SUGGESTIONS_PAGE, "suggestion" to "1 type::bug", "suggestion" to "2 type::bug", "answer" to "applied")
            assertEquals(List(2) { listOf("type::bug") }, listOf(labels(1), labels(2)))
            assertParts(said(SUGGESTIONS_PAGE), "Changed: 2. Already as asked: 0.", "Type: feature")
            send(SUGGESTIONS_PAGE, "suggestion" to "3 type::feature", "answer" to "refused")
            assertParts(said(SUGGESTIONS_PAGE), "1 value refused: HERMES will not suggest it again.", "Nothing to suggest now.")
            assertEquals("refused", outcomes()["3 type::feature"])
        }
        assertEquals(emptyList(), err)
    }

    /** machine-learning R4, R29: while the dry run is on, what is applied is held back, and counts as no answer. */
    @Test
    fun holdsWhatIsAppliedInADryRun() {
        pages(open + past(130), dry = true) {
            html(SUGGESTIONS_PAGE)
            send(SUGGESTIONS_PAGE, "suggestion" to "1 type::bug", "suggestion" to "2 type::bug", "answer" to "applied").let { assertTrue(HELD_PAGE in "${it.headers[HttpHeaders.Location]}", "${it.headers}") }
            assertParts(said(HELD_PAGE), "Suggested values", "type::bug")
            assertEquals(emptyList(), labels(1))
            refresh()
            assertEquals(setOf(null), outcomes().values.toSet())
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R1, R29: with learning off, "Categorise" is byte for byte what it is without a record; nor is anything suggested to who may not write the
     * work items, or on a tracker that HERMES only reads.
     */
    @Test
    fun suggestsNothingWithLearningOff() {
        var off = ""
        pages(open + past(130), profile = example.copy(learning = null)) {
            off = html("/categorisation")
            assertParts(said(SUGGESTIONS_PAGE), "HERMES suggests no value here")
            record.learn(true)!!.join()
            record.suggesting!!.join()
            assertParts(said("/categorisation"), "learned HERMES suggests 3 values")
            record.learn(false)
            assertEquals(off, html("/categorisation"))
        }
        dir = createTempDirectory("suggestions-page-test")
        pages(open + past(130), recorded = false) { assertEquals(off, html("/categorisation")) }
        dir = createTempDirectory("suggestions-page-test")
        pages(open + past(130), shared = true) { assertFalse("learned" in said("/categorisation")) }
        dir = createTempDirectory("suggestions-page-test")
        pages(open + past(130), reads = true) { assertFalse("learned" in said("/categorisation")) }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R11, R29, R61: measured on 50 past work items or more, the pages say how often the values were right here, beside the most frequent value;
     * a criterion where HERMES does no better has no suggestion, and "Training" says why.
     */
    @Test
    fun saysWhatItIsWorthHere() {
        pages(open + past(200)) {
            assertParts(said("/categorisation"), "Right 100 times out of 100 on your history.")
            assertParts(said(TRAINING_PAGE), "better here Suggested values, Type: right 100 times out of 100 on your history, where the most frequent value was right 67 times (100 past work items in all).", "Suggested values, Theme: 0 of the 200 categorised work items needed.")
        }
        dir = createTempDirectory("suggestions-page-test")
        // The same words whatever the type.
        val blind = past(200).map { one -> item(one.number, "type::bug", 0, true).let { it.copy(labels = one.labels, createdAt = one.createdAt, closedAt = one.closedAt) } }
        pages(open + blind) {
            assertFalse("learned HERMES" in said("/categorisation"))
            assertParts(said("/categorisation"), "Where this comes from")
            assertParts(said(TRAINING_PAGE), "not shown Suggested values, Type: not suggested")
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R8, R11, R60, R61, R62, R63, R69: once a criterion has 50 past cases, HERMES reads the texts of the project after a refresh; where it is right more often with them, they
     * serve and the pages say so, with the figures of the words alone and what was read. It reads them again after a week, not at each refresh, and forgets them with the rest.
     */
    @Test
    fun learnsFromTheTextsOfTheProject() {
        val random = Random(5)
        fun word() = List(3) { "bdfglmnprstv".random(random).toString() + "aeiou".random(random) }.joinToString("")
        val about = List(6) { List(60) { word() } }
        val common = List(40) { word() }
        fun words(type: Int, count: Int) = (List(count) { about[type].random(random) } + List(count) { common.random(random) }).shuffled(random).joinToString(" ")
        // The titles say little; the comments tell which words go together.
        val items = (1L..420L).map { number ->
            val created = "${ago(430 - number.toInt())}T08:00:00Z"
            val type = (number % 6).toInt()
            fake.setNotes(settings.project, number, HumanComment("Ada Example", words(type, 12), "${ago(429 - number.toInt())}T08:00:00Z") to false)
            if (number > 400) WorkItem(number, words(type, 3), WorkItemState.OPEN, "", createdAt = created)
            else WorkItem(number, words(type, 3), WorkItemState.CLOSED, "", labels = listOf("type::$type"), createdAt = created, closedAt = "${ago(425 - number.toInt())}T08:00:00Z")
        }
        fun <T> base(read: (LearningStore) -> T): T = LearningStore.open(dir.resolve(LEARNING_FILE)).use(read)
        fun kept() = base { it.texts(settings.apiUrl, settings.project) }
        pages(items) {
            assertParts(said("/categorisation"), "Found by the words of the titles and of the descriptions. Type, read too with what HERMES learned from the texts of this project: right ")
            assertParts(said("/categorisation"), "Where it was right more often, HERMES also weighs what it learned from this project")
            val shown = said(TRAINING_PAGE)
            val (with, without) = Regex("better here What the texts of this project taught, Type: of 100 work items without a value, HERMES suggests (\\d+) good ones with it, (\\d+) by the words alone\\.").find(shown).let { assertNotNull(it, shown) }.destructured
            assertTrue(with.toInt() > 1.2 * without.toInt(), "$with, $without")
            assertParts(shown, "It read the 420 latest work items of this project alone: 0 with a description, 420 with comments, 0 links between them, 0 with a theme.")

            // The next refresh, on the same day, trains the suggestions again, not the texts.
            val first = kept()!!
            assertEquals(TODAY, first.day)
            val marked = KeptTexts(TODAY, first.vectors, first.trials.replaceFirst(Regex("\"frequent\":\\d+"), "\"frequent\":77"))
            base { it.saveTexts(settings.apiUrl, settings.project, marked) }
            send("/categorisation/401", "back" to "", "label" to "type::5")
            refresh()
            assertEquals(marked.trials, kept()!!.trials)
            // A week later, and with a change, it reads them again.
            base { it.saveTexts(settings.apiUrl, settings.project, KeptTexts("${ago(7)}", marked.vectors, marked.trials)) }
            send("/categorisation/402", "back" to "", "label" to "type::0")
            refresh()
            assertEquals(TODAY to false, kept()!!.let { it.day to ("\"frequent\":77" in it.trials) })

            // Each training has its line, the last first; where the words alone serve, there is no verdict, as the values are shown all the same.
            val run = base { it.trainings(settings.apiUrl, settings.project, TEXTS) }.first()
            fun keep(at: String, change: (TextTrial) -> TextTrial) = base { base ->
                val trials = Json.decodeFromString(TextTrials.serializer(), run.report!!)
                base.recordTraining(settings.apiUrl, settings.project, TEXTS, run.copy(at = at, report = Json.encodeToString(TextTrials.serializer(), trials.copy(criteria = trials.criteria.map(change)))))
            }
            keep("${ago(1)}T08:00:00Z") { it }
            keep(run.at) { it.copy(words = it.trained) }
            assertParts(said(TRAINING_PAGE), "2 trainings", "Criterion Trained on Learned Words alone Type Trained on $TODAY $TODAY", "Type Trained on ${ago(1)} ${ago(1)}")
            assertParts(said(TRAINING_PAGE), "What the texts of this project taught, Type: the words alone serve. ")
            assertFalse(Regex("(better here|not shown) What the texts").containsMatchIn(said(TRAINING_PAGE)))

            record.forget()
            assertNull(kept())
        }
        assertEquals(emptyList(), err)
    }

    /** product R40, R42: in a product, each tracker learns from its own project, and gets its own labels alone; what they come from is said tracker by tracker. */
    @Test
    fun suggestsTheLabelsOfEachTracker() {
        fun named(name: String, project: String) = example.copy(deliveryTracker = settings.copy(name = name, project = project))
        val app = named("app", settings.project)
        val lib = named("lib", "example-group/lib")
        // The other tracker says the same things with labels of its own.
        val other = (open + past(130)).map { one -> one.copy(labels = one.labels.map { if (it == "type::bug") "type::defect" else "type::evolution" }) }
        pages(mapOf(app to open + past(130), lib to other)) {
            val html = html(SUGGESTIONS_PAGE)
            assertParts(html, "value=\"app#1 type::bug\"", "value=\"lib#1 type::defect\"", "value=\"lib#3 type::evolution\"")
            assertFalse("app#1 type::defect" in html || "lib#1 type::bug" in html, html)
            assertParts(said(SUGGESTIONS_PAGE), "Where this comes from · app", "Where this comes from · lib")
            // What the public projects say is said once, whatever the number of trackers and of criteria.
            for (page in listOf("/categorisation", SUGGESTIONS_PAGE, TRAINING_PAGE)) assertEquals(1, said(page).split(elsewhere).size - 1, page)
            // "Training" folds the measures of each tracker, under a line that counts them.
            for (name in listOf("app", "lib")) assertParts(said(TRAINING_PAGE), "Measures · $name 6 measures · shown: 4 · not shown: 2 shown Work items still to be added to a release: measured on 26 public projects, not here yet: ")
            assertEquals(2, Regex("<details class=\"fold\" id=\"measured-(app|lib)\">").findAll(html(TRAINING_PAGE)).count())
            assertEquals(listOf("lib#1 type::defect", "lib#2 type::defect"), boxes(html("$SUGGESTIONS_PAGE?tick=lib+type%3A%3Adefect")).filter { it.second }.map { it.first }.sorted())
            send(SUGGESTIONS_PAGE, "suggestion" to "lib#1 type::defect", "answer" to "applied")
            assertEquals(listOf(emptyList(), listOf("type::defect")), listOf(labels(1), labels(1, "example-group/lib")))
        }
        assertEquals(emptyList(), err)
    }

    /** machine-learning R18: with more than 1,000 work items, what was learned serves until the next day, or until a tenth more of them. */
    @Test
    fun learnsAgainOnceItIsWorthIt() {
        val learned = LearnedValues(1, TODAY, 2_000, emptyList(), emptyList()).without(emptySet())
        assertTrue(learned.serve(TODAY, 2_000) && learned.serve(TODAY, 2_199))
        assertTrue(!learned.serve(TODAY, 2_200) && !learned.serve(ago(-1), 2_000))
        assertTrue(!LearnedValues(1, TODAY, 1_000, emptyList(), emptyList()).serve(TODAY, 1_000))
    }
}
