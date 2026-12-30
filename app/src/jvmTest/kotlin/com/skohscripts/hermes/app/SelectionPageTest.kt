package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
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
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val TODAY = "2026-03-18"

/** The page "Training" (machine-learning R67, R68): what the dates learn from, and what each project brings. */
class SelectionPageTest {
    // The committed example, without its states: what remains is then the count.
    private val text = File("../profiles/example.json").readText()
    private val profile = parseProfile(text).copy(dependencies = null, workQueues = null, categorisation = null)
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val err = mutableListOf<String>()

    /** A project of the base: it did a work item of its release and as many of none as [elsewhere] each week, for as many releases of so many [weeks] as [delivered], the last one [ended] weeks ago. */
    private inner class Project(path: String, val delivered: Int, val elsewhere: Int = 1, val ended: Int = 1, val weeks: Int = 10, apiUrl: String = profile.deliveryTracker.apiUrl) {
        val of: Profile = profile.copy(deliveryTracker = profile.deliveryTracker.copy(apiUrl = apiUrl, project = path))
        val id = "${apiUrl.substringAfter("://").substringBefore('/')}/$path"

        fun tracker(): GitLabTracker {
            fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"
            fun done(week: Int, number: Int, release: String?) =
                WorkItem(number.toLong(), "Done $number", WorkItemState.CLOSED, "", milestone = release, createdAt = "${weeksAgo(400)}T09:00:00Z", closedAt = "${weeksAgo(week)}T09:00:00Z")
            val done = (0 until weeks * maxOf(delivered, 3)).flatMap { week ->
                listOf(done(week + ended, 1000 + week, (week / weeks).takeIf { it < delivered }?.let { "0.${40 - it}" })) + (1..elsewhere).map { done(week + ended, 1000 * (it + 1) + week, null) }
            }
            val milestones = (0 until delivered).map { Milestone(40L - it, "0.${40 - it}", false, weeksAgo(weeks * (it + 1) + ended - 1), null) } + Milestone(50, "1.0", true, null, "2026-06-30")
            val open = (1L..8L).map { WorkItem(it, "Open $it", WorkItemState.OPEN, "", milestone = "1.0", createdAt = "${TODAY}T08:00:00Z") }
            val delivery = of.deliveryTracker
            return GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(FakeGitLab(TEST_TOKEN).apply { addProject(delivery.project, done + open, milestones) }), retries = 0)
        }
    }

    private val app = profile.deliveryTracker.project
    private val lib = Project("example-group/example-lib", 5, elsewhere = 0)
    private val far = Project("example-group/example-far", 3, apiUrl = "https://other.example.com:8443/api/v4")

    /** What a test asks of the running pages. */
    private inner class Pages(val client: HttpClient, val file: Path, val record: Record, private val store: LocalStore, private val roles: RoleStore) {
        suspend fun get(path: String = TRAINING_PAGE, role: String = "Admin") = client.get(path) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText()

        suspend fun post(address: String, vararg fields: Pair<String, String>, role: String = "Admin"): HttpStatusCode =
            client.submitForm("$TRAINING_PAGE/$address", parameters { fields.forEach { (name, value) -> append(name, value) } }) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.status

        /** Reads [project] into the base. */
        suspend fun reads(project: Project) {
            refreshCache(project.tracker(), store, project.of.deliveryTracker, project.of.tracking(null), record.of(project.of))
            record.replay().join()
        }

        /** The keys of "learning" in the file. */
        fun saved() = Json.parseToJsonElement(Files.readString(file)).jsonObject.getValue("learning").jsonObject
        fun unselected() = saved()["unselected"]?.jsonArray?.map { it.jsonPrimitive.content }
    }

    /** Runs [check] on the pages of an installation whose project delivered as many releases as [own], once it and the [others] are read; these are trackers of the [product], when its file is given. */
    private fun pages(own: Int = 5, others: List<Project> = listOf(lib), product: String? = null, check: suspend Pages.() -> Unit) {
        val dir = createTempDirectory("selection-page-test")
        val file = dir.resolve("profile.json").also { Files.writeString(it, product ?: text) }
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val roles = RoleStore(store, rounds = 1000)
        val record = openRecord(profile, dir, err::add, clock, milestones = store::milestones)!!
        val mine = Project(app, own)
        val trackers = listOf(Reached(profile, mine.tracker(), writing(profile, store), record, "app".takeIf { product != null })) +
            others.filter { product != null }.map { Reached(it.of, it.tracker(), writing(it.of, store), record.of(it.of), "lib") }
        testApplication {
            application {
                install(RoleGate) { this.roles = roles }
                milestonesPage(trackers, store, Notice(), err::add, today = { TODAY })
                trainingPage(trackers, store, file, Notice(), today = { TODAY })
            }
            for (one in listOf(mine) + others) refreshCache(one.tracker(), store, one.of.deliveryTracker, one.of.tracking(null), record.of(one.of))
            record.replay().join()
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
            Pages(createClient { followRedirects = false }, file, record, store, roles).check()
        }
        record.close()
        store.close()
        assertEquals(emptyList(), err)
    }

    /** The boxes of a page: the name and the value of each, and whether it is ticked. */
    private fun boxes(html: String) = Regex("<input type=\"checkbox\" name=\"([^\"]*)\" value=\"([^\"]*)\"( checked)?").findAll(html).map { it.groupValues[1] + " " + it.groupValues[2] to it.groupValues[3].isNotEmpty() }.toList()

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { shown -> parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") } }

    private val fromBoth = "Corrected by what the past releases really took: 5 of this project, and 5 of 1 other project in 1 tracker."
    private val own = "Corrected by what the past releases of this project really took: 5 releases."

    /**
     * machine-learning R67: the administrator alone has the boxes and saves; another reader sees the same projects, what each can
     * teach and how far the dates reach, without a box, and is refused.
     */
    @Test
    fun onlyTheAdministratorSaves() = pages(others = listOf(lib, far)) {
        val html = get()
        assertEquals(listOf("teaches ${lib.id}" to true, "teaches ${far.id}" to true), boxes(html))
        assertParts(html, "example-group/example-lib history still being read 5", "example-group/example-far history still being read 3", "this project: it always learns from its own past", "the projects of the same tracker")
        val read = get(role = "Reader")
        assertEquals(emptyList(), boxes(read))
        assertFalse("<button type=\"submit\" class=\"button-primary\"" in read || "Measure what each project brings" in read)
        assertParts(read, "example-group/example-lib history still being read 5", "For the dates, learn from: every selected project")
        for (address in listOf("selection", "contributions")) assertEquals(HttpStatusCode.Forbidden, post(address, "shown" to lib.id, role = "Reader"))
        assertEquals(text, Files.readString(file))
        assertEquals(HttpStatusCode.SeeOther, post("selection", "shown" to lib.id, "shown" to far.id, "teaches" to far.id, "reach" to "tracker"))
        assertEquals(listOf(lib.id), unselected())
        assertEquals("tracker", saved().getValue("datesReach").jsonPrimitive.content)
        assertParts(get(role = "Reader"), "teaches nothing to the others", "For the dates, learn from: the projects of the same tracker")
    }

    /**
     * machine-learning R67: a saved selection serves at once: the page of the releases follows, "Training" gives the dates before
     * and after, and nothing waits for a restart. What is ticked again leaves the profile as it was, and the former one is kept beside it.
     */
    @Test
    fun servesAtOnce() = pages {
        val before = get()
        assertParts(before, fromBoth)
        assertFalse("was 2026" in visible(before))
        assertParts(get("/milestones/1.0"), fromBoth)
        post("selection", "shown" to lib.id, "reach" to "selected")
        val after = get()
        assertParts(after, "The selection is saved, and in use: the corrected dates follow it.", own, "Under each date that the last change of the selection moved: the one it replaced.", "was 2026-")
        assertParts(get("/milestones/1.0"), own)
        val runs = parseProduct(text)
        assertEquals(runs, savedProduct(file, runs))
        assertEquals(text, Files.readString(file.resolveSibling("profile.json.bak")))
        post("selection", "shown" to lib.id, "teaches" to lib.id, "reach" to "selected")
        assertNull(unselected())
        assertEquals(Json.parseToJsonElement(text), Json.parseToJsonElement(Files.readString(file)))
        assertParts(get(), fromBoth)
        post("selection", "shown" to lib.id, "teaches" to lib.id, "reach" to "selected")
        assertParts(get(), "Nothing was changed.")
    }

    /** machine-learning R67: nothing is new before the first save; a project that enters the base after it is selected and marked "new", until the next save. */
    @Test
    fun marksANewProject() = pages {
        fun marks(html: String) = Regex(">new<").findAll(html).count()
        assertEquals(0, marks(get()))
        post("selection", "shown" to lib.id, "teaches" to lib.id, "reach" to "selected")
        assertEquals(0, marks(get()))
        reads(far)
        val html = get()
        assertEquals(1, marks(html))
        assertParts(html, "example-group/example-far new history still being read 3")
        assertTrue("teaches ${far.id}" to true in boxes(html))
        post("selection", "shown" to lib.id, "shown" to far.id, "teaches" to lib.id, "teaches" to far.id, "reach" to "selected")
        assertEquals(0, marks(get()))
    }

    /**
     * machine-learning R67: a save says nothing of a project that the page did not show; the box of a tracker, once changed, wins over
     * those of its projects; and a project that left the base keeps its box, which takes it out of the key.
     */
    @Test
    fun keepsWhatThePageDidNotShow() = pages(others = listOf(lib, Project("example-group/example-two", 2), far)) {
        val two = "${lib.id.substringBefore('/')}/example-group/example-two"
        val host = lib.id.substringBefore('/')
        val all = arrayOf("shown" to lib.id, "shown" to two, "was" to host, "teaches" to lib.id, "teaches" to two)
        assertEquals(listOf("tracker $host" to true, "teaches ${lib.id}" to true, "teaches $two" to true, "teaches ${far.id}" to true), boxes(get()).sortedBy { (box) -> listOf(host, lib.id, two, far.id).indexOf(box.substringAfter(' ')) })
        post("selection", *all)
        assertEquals(setOf(lib.id, two), unselected()?.toSet())
        post("selection", "shown" to far.id)
        assertEquals(setOf(lib.id, two, far.id), unselected()?.toSet())
        post("selection", "shown" to lib.id, "shown" to two, "tracker" to host)
        assertEquals(listOf(far.id), unselected())
        record.select(Selection(setOf("gone.example.com/group/gone")))
        assertParts(get(), "group/gone", "teaches nothing to the others · not in the base")
        assertTrue("teaches gone.example.com/group/gone" to false in boxes(get()))
    }

    /**
     * machine-learning R67: in a product of several trackers, each project has a box and its own sentence; a save writes the selection beside
     * the list of the trackers, which stays as it was, serves the dates of the others at once, and waits for no restart.
     */
    @Test
    fun savesTheSelectionOfAProduct() {
        fun tracker(name: String, path: String) = """{"name": "$name", "provider": "gitlab", "apiUrl": "${profile.deliveryTracker.apiUrl}", "project": "$path"}"""
        val product = """{"name": "team", "product": {"trackers": [${tracker("app", app)}, ${tracker("lib", "example-group/example-lib")}]}}"""
        pages(product = product) {
            val html = get()
            assertEquals(listOf("tracker ${lib.id.substringBefore('/')}" to true, "teaches ${lib.id.replace("example-lib", app.substringAfter('/'))}" to true, "teaches ${lib.id}" to true).toSet(), boxes(html).toSet())
            assertParts(html, "app: $fromBoth", "lib: $fromBoth", "1.0 · app", "1.0 · lib")
            val shown = boxes(html).map { it.first }.filter { it.startsWith("teaches ") }.map { "shown" to it.removePrefix("teaches ") }.toTypedArray()
            post("selection", *shown, "was" to lib.id.substringBefore('/'), "tracker" to lib.id.substringBefore('/'), "teaches" to shown.first { it.second != lib.id }.second, "reach" to "selected")
            assertEquals(listOf(lib.id), unselected())
            val saved = Json.parseToJsonElement(Files.readString(file)).jsonObject
            assertEquals(Json.parseToJsonElement(product).jsonObject.getValue("product"), saved.getValue("product"))
            assertParts(get(), "app: $own", "lib: $fromBoth")
            val runs = parseProduct(product)
            assertEquals(runs, savedProduct(file, runs))
        }
    }

    /** machine-learning R67: with one project in the base, the section says in short what the dates rest on and how to add projects, without a box nor a measure. */
    @Test
    fun isShortForOneProject() = pages(others = emptyList()) {
        val html = get()
        assertEquals(emptyList(), boxes(html))
        assertParts(html, own, "This project is alone in the base. To learn from other projects of your tracker too, list them in the setting learning.sources.", "The dates of your open releases")
        assertFalse("What each project brings" in html || "type=\"radio\"" in html)
        try {
            useLanguage("fr")
            assertParts(get(), "Ce projet est seul dans la base. Pour apprendre aussi d’autres projets")
        } finally {
            useLanguage("en")
        }
    }

    /**
     * machine-learning R68: the measure says in a word what each project brings and keeps it with its day; a project that harms is
     * said above the boxes, and no box moves. Once it is left out, nothing is said of it any more, and the page says that the selection changed.
     */
    @Test
    fun changesNoBox() {
        val noise = Project("example-group/example-lib", 5, elsewhere = 12, ended = 170, weeks = 40)
        pages(own = 17, others = listOf(noise, Project("example-group/example-far", 5, ended = 170, apiUrl = "https://other.example.com/api/v4"))) {
            assertParts(get(), "Measure what each project brings")
            val file = Files.readString(file)
            assertEquals(HttpStatusCode.SeeOther, post("contributions"))
            while (record.measuring) delay(50)
            val html = get()
            assertParts(html, "example-group/example-lib history still being read 5 harms", "Measured on $TODAY.", "With the past of ${noise.id}, the dates of this project are")
            assertTrue(html.indexOf("With the past of") < html.indexOf("name=\"teaches\""))
            assertEquals(listOf(true, true), boxes(html).map { it.second })
            assertEquals(file, Files.readString(this.file))
            post("selection", "shown" to noise.id, "reach" to "selected")
            val without = get()
            assertFalse("With the past of" in without)
            assertParts(without, "Measured on $TODAY, with other projects")
        }
    }

    /** machine-learning R68: under 15 delivered releases of the project, no button, and the page says how many are known and needed. */
    @Test
    fun saysWhatTheMeasureNeeds() = pages {
        assertParts(get(), "The measure needs 15 delivered releases of this project: HERMES knows 5.")
        assertFalse("action=\"$TRAINING_PAGE/contributions\"" in get())
        post("selection", "shown" to lib.id, "reach" to Reach.PROJECT.key)
        assertParts(get(), "No other project within reach has a delivered release: there is nothing to compare.")
    }
}
