package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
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

    /** A project of the base: it did a work item of its release and as many of none as [elsewhere] each week, for as many releases of so many [weeks] as [delivered], the last one [ended] weeks ago, with a work item [left] open in it. */
    private inner class Project(path: String, val delivered: Int, val elsewhere: Int = 1, val ended: Int = 1, val weeks: Int = 10, apiUrl: String = profile.deliveryTracker.apiUrl, parts: Set<Part> = Part.entries.toSet(), val left: Boolean = false, val later: Boolean = false) {
        val of: Profile = profile.copy(deliveryTracker = profile.deliveryTracker.copy(apiUrl = apiUrl, project = path, name = path.substringAfterLast('-'), parts = parts))
        val id = "${apiUrl.substringAfter("://").substringBefore('/')}/$path"

        fun tracker(): GitLabTracker {
            fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"
            fun done(week: Int, number: Int, release: String?) =
                WorkItem(number.toLong(), "Done $number", WorkItemState.CLOSED, "", milestone = release, createdAt = "${weeksAgo(1000)}T09:00:00Z", closedAt = "${weeksAgo(week)}T09:00:00Z")
            val done = (0 until weeks * maxOf(delivered, 3)).flatMap { week ->
                listOf(done(week + ended, 1000 + week, (week / weeks).takeIf { it < delivered }?.let { "0.${40 - it}" })) + (1..elsewhere).map { done(week + ended, 1000 * (it + 1) + week, null) }
            }
            val milestones = (0 until delivered).map { Milestone(40L - it, "0.${40 - it}", false, weeksAgo(weeks * (it + 1) + ended - 1), null) } + Milestone(50, "1.0", true, null, "2026-06-30")
            val open = (1L..8L).map { WorkItem(it, "Open $it", WorkItemState.OPEN, "", milestone = "1.0", createdAt = "${TODAY}T08:00:00Z") } +
                listOfNotNull(WorkItem(9, "Left", WorkItemState.OPEN, "", milestone = "0.40", createdAt = "${weeksAgo(1000)}T09:00:00Z").takeIf { left })
            val delivery = of.deliveryTracker
            return GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(FakeGitLab(TEST_TOKEN).apply { addProject(delivery.project, done + open, milestones) }), retries = 0)
        }
    }

    private val app = profile.deliveryTracker.project
    private val lib = Project("example-group/example-lib", 5, elsewhere = 0)
    private val far = Project("example-group/example-far", 3, apiUrl = "https://other.example.com:8443/api/v4")

    /** What a test asks of the running pages. */
    private inner class Pages(val client: HttpClient, val file: Path, val record: Record, private val read: suspend (Project) -> Unit, private val roles: RoleStore, /** Reads a project into the cache alone. */ val caches: suspend (Project) -> Unit) {
        suspend fun get(path: String = TRAINING_PAGE, role: String = "Admin") = client.get(path) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText()

        suspend fun post(address: String, vararg fields: Pair<String, String>, role: String = "Admin"): HttpStatusCode =
            client.submitForm("$TRAINING_PAGE/$address", parameters { fields.forEach { (name, value) -> append(name, value) } }) { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.status

        /** Reads [project] into the base. */
        suspend fun reads(project: Project) {
            read(project)
            record.replay().join()
        }

        /** The keys of "learning" in the file. */
        fun saved() = Json.parseToJsonElement(Files.readString(file)).jsonObject.getValue("learning").jsonObject
        fun unselected() = saved()["unselected"]?.jsonArray?.map { it.jsonPrimitive.content }
    }

    /** Runs [check] on the pages of an installation whose project is [mine], once it and the [others] are read; these are trackers of the [product], when its file is given. */
    private fun pages(own: Int = 5, others: List<Project> = listOf(lib), product: String? = null, mine: Project = Project(app, own), check: suspend Pages.() -> Unit) {
        val dir = createTempDirectory("selection-page-test")
        val file = dir.resolve("profile.json").also { Files.writeString(it, product ?: text) }
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val roles = RoleStore(store, rounds = 1000)
        val record = openRecord(profile, dir, err::add, clock, milestones = store::milestones)!!
        val trackers = listOf(Reached(profile, mine.tracker(), writing(profile, store), record, "app".takeIf { product != null })) +
            others.filter { product != null }.map { Reached(it.of, it.tracker(), writing(it.of, store), record.of(it.of), it.of.deliveryTracker.name) }
        suspend fun Project.into(record: Record) = refreshCache(tracker(), store, of.deliveryTracker, of.tracking(null), record)
        // One that the profile does not follow was read by another record: it is no tracker of a product.
        suspend fun read(one: Project) {
            if (one == mine || product != null) one.into(record.of(one.of)) else openRecord(one.of, dir, err::add, clock, milestones = store::milestones)!!.use { one.into(it) }
        }
        testApplication {
            application {
                install(RoleGate) { this.roles = roles }
                milestonesPage(trackers, store, Notice(), err::add, today = { TODAY })
                trainingPage(trackers, store, file, Notice(), today = { TODAY })
            }
            for (one in others + mine) if (!one.later) read(one)
            record.replay().join()
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Reader" to roles.role(listOf(Permission.DELIVERY_READ), "reader-password")))
            Pages(createClient { followRedirects = false }, file, record, ::read, roles) { refreshCache(it.tracker(), store, it.of.deliveryTracker, it.of.tracking(null), null) }.check()
        }
        record.close()
        store.close()
        assertEquals(emptyList(), err)
    }

    /** The boxes of a page: the name and the value of each, and whether it is ticked. */
    private fun boxes(html: String) = Regex("<input type=\"checkbox\" name=\"([^\"]*)\" value=\"([^\"]*)\"( checked)?").findAll(html).map { it.groupValues[1] + " " + it.groupValues[2] to it.groupValues[3].isNotEmpty() }.toList()

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { shown -> parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") } }

    private val fromBoth = "Corrected by what the past releases really took: 5 of this project, and 5 of 1 other project in 1 tracker."
    private fun ofProduct(name: String) = "Corrected by what the past releases really took: 5 of this project, and 5 of the other projects of the product ($name)."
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
            assertParts(html, "app: ${ofProduct("lib: 5")}", "lib: ${ofProduct("project: 5")}", "1.0 · app", "1.0 · lib", "the projects of the product")
            assertParts(html, "lib: HERMES has not checked yet whether the past of the other projects helps the dates of this one: ")
            val shown = boxes(html).map { it.first }.filter { it.startsWith("teaches ") }.map { "shown" to it.removePrefix("teaches ") }.toTypedArray()
            post("selection", *shown, "was" to lib.id.substringBefore('/'), "tracker" to lib.id.substringBefore('/'), "teaches" to shown.first { it.second != lib.id }.second, "reach" to "selected")
            assertEquals(listOf(lib.id), unselected())
            val saved = Json.parseToJsonElement(Files.readString(file)).jsonObject
            assertEquals(Json.parseToJsonElement(product).jsonObject.getValue("product"), saved.getValue("product"))
            assertParts(get(), "app: $own", "lib: ${ofProduct("project: 5")}")
            val runs = parseProduct(product)
            assertEquals(runs, savedProduct(file, runs))
        }
    }

    /**
     * product R37, R38, R39, R42: a product of three trackers: app delivered 20 releases, young 2, and slow 17, which took far longer. young reads app; slow is harmed
     * by it, and goes back to its own past: the page says it, since when and by how much, as "Where this comes from" does. Another replay keeps the day, and
     * clearing the box of the one that harms brings slow back to the others.
     */
    @Test
    fun saysWhoLearnsAlone() {
        fun tracker(name: String, path: String) = """{"name": "$name", "provider": "gitlab", "apiUrl": "${profile.deliveryTracker.apiUrl}", "project": "$path"}"""
        val (young, slow) = Project("example-group/example-young", 2) to Project("example-group/example-slow", 17, weeks = 30)
        val product = """{"name": "team", "product": {"trackers": [${tracker("app", app)}, ${tracker("young", young.of.deliveryTracker.project)}, ${tracker("slow", slow.of.deliveryTracker.project)}]}}"""
        pages(others = listOf(young, slow), product = product, mine = Project(app, 20, ended = 511, weeks = 8)) {
            val html = get()
            assertParts(
                html, "young: Corrected by what the past releases really took: 2 of this project, and 37 of the other projects of the product (project: 20, slow: 17).",
                "slow: Corrected by what the past releases of this project really took: 17 releases. Public projects count beside them, as much as 5 releases in all.",
                "learns alone slow: Since $TODAY, the dates of this project learn from its own past alone: with that of the other projects, they were ", "% further from the real ones (from ", "over 17 releases. To have it learn",
                "young: HERMES has not checked yet whether the past of the other projects helps the dates of this one: it needs 15 releases of this one delivered after the first one of another project, and knows 2.",
            )
            assertParts(get("/milestones/slow/1.0"), "HERMES leaves out the past of the other projects: with it, the dates of this one were ")
            assertFalse("HERMES leaves out" in get("/milestones/young/1.0"))
            reads(slow)
            assertParts(get(), "slow: Since $TODAY")
            try {
                useLanguage("fr")
                assertParts(get(), "apprend seul", "les dates de ce projet n’apprennent que de son propre passé", "HERMES n’a pas encore vérifié si le passé des autres projets aide les dates de ce projet")
                assertParts(get("/milestones/slow/1.0"), "HERMES écarte le passé des autres projets")
            } finally {
                useLanguage("en")
            }
            assertEquals(HttpStatusCode.SeeOther, post("selection", *(boxes(html).map { it.first }.filter { it.startsWith("teaches ") }.map { "shown" to it.removePrefix("teaches ") }).toTypedArray(), "teaches" to young.id, "teaches" to slow.id, "was" to slow.id.substringBefore('/'), "tracker" to slow.id.substringBefore('/'), "reach" to "product"))
            val without = get()
            assertFalse("learns alone" in without, visible(without))
        }
        // Two alike: the past of the other stays, and the page says what it brings.
        pages(others = listOf(Project("example-group/example-lib", 17)), product = """{"name": "team", "product": {"trackers": [${tracker("app", app)}, ${tracker("lib", "example-group/example-lib")}]}}""", mine = Project(app, 17)) {
            val html = get()
            assertParts(html, "app: The past of the other projects is kept for the dates of this one: with it, they were ", "over 16 releases. HERMES leaves it out when it surely harms.")
            assertFalse("learns alone" in html)
            try {
                useLanguage("fr")
                assertParts(get(), "Le passé des autres projets reste pris en compte pour les dates de ce projet", "des projets du produit")
            } finally {
                useLanguage("en")
            }
        }
    }

    private fun productOf(vararg paths: String) = """{"name": "team", "product": {"trackers": [${paths.joinToString { """{"name": "${it.substringAfterLast('-')}", "provider": "gitlab", "apiUrl": "${profile.deliveryTracker.apiUrl}", "project": "$it"}""" }}]}}"""

    /**
     * product R37, R48: a followed tracker without the part "releases" moves no date of the others, whatever its past, and learns no date itself; "Training"
     * says it, without a box for it. Taken out of the profile, it still teaches nothing; with its releases, it teaches.
     */
    @Test
    fun aTrackerWithoutReleasesMovesNoDate() {
        val path = "example-group/example-lib"
        fun slow(parts: Set<Part>) = Project(path, 17, weeks = 30, parts = parts)
        val apart = slow(Part.entries.toSet() - Part.RELEASES)
        fun release(others: List<Project>) = buildString { pages(others = others, product = productOf(app, path)) { append(visible(get("/milestones/app/1.0"))) } }
        val alone = release(emptyList())
        assertTrue(own in alone, alone)
        assertEquals(alone, release(listOf(apart)))
        assertTrue("and 17 of the other projects of the product (lib: 17)." in release(listOf(slow(Part.entries.toSet()))))
        pages(others = listOf(apart), product = productOf(app, path)) {
            val html = get()
            assertEquals(emptyList(), boxes(html))
            assertParts(html, own, "lib: The box \"Releases\" of this tracker is not ticked: its past releases correct no date, neither its own nor those of the others.", "No other project teaches it. To learn from other projects")
            assertFalse("1.0 · lib" in visible(html))
            // Its history is still to be read, which moves no date either: nothing says that it would.
            record.of(apart.of).waitsForHistory { true }
            record.replay().join()
            for (page in listOf(get(), get("/milestones/app/1.0"))) assertFalse("HERMES has not read" in page, visible(page))
            record.select(Selection(dates = Reach.TRACKER))
            assertParts(get(), "example-group/example-lib its releases are not among its uses: it teaches nothing to the dates · history still being read –")
            assertEquals(emptyList(), boxes(get()))
            try {
                useLanguage("fr")
                assertParts(get(), "ses versions passées ne corrigent aucune date, ni les siennes ni celles des autres", "ses versions ne font pas partie de ses usages")
            } finally {
                useLanguage("en")
            }
            openRecord(profile, file.parent, err::add, clock)!!.use { without ->
                without.replay().join()
                assertEquals(setOf(app), without.past!!.past.releases.map { it.project.project }.toSet())
            }
        }
    }

    /**
     * product R37: a tracker whose history was never read to its end teaches nothing to the others yet, whatever a refresh finds meanwhile, and its own past stays what the
     * first replay gave. The pages say that the dates will move, which they do once, at its end, or once the tracker refuses it.
     */
    @Test
    fun theDatesMoveOnceTheHistoryIsRead() {
        fun awaits(names: String) = "HERMES has not read the whole past of $names yet: these dates may move once, when it has."
        for (refused in listOf(false, true)) pages(product = productOf(app, lib.of.deliveryTracker.project)) {
            var unread = true
            val other = record.of(lib.of)
            other.waitsForHistory { unread }
            record.replay().join()
            val before = get("/milestones/app/1.0")
            assertParts(before, own, awaits("lib"))
            assertParts(get(), "app: $own", "lib: ${ofProduct("project: 5")} ${awaits("lib")}")
            val held = other.past!!.past.releases
            reads(Project(lib.of.deliveryTracker.project, 6, elsewhere = 0))
            assertEquals(visible(before), visible(get("/milestones/app/1.0")))
            assertEquals(held, other.past!!.past.releases)
            if (refused) other.historyRefused() else {
                unread = false
                // The forecasts of its releases know its history from now on, and the replay that corrects them has not run: no third date.
                val between = visible(get("/milestones/lib/1.0"))
                assertTrue("HERMES is reading the past releases again" in between && "corrected:" !in between && "cautious date, corrected" !in between, between)
                assertParts(get(), "HERMES is reading the past releases again")
                assertEquals(visible(before), visible(get("/milestones/app/1.0")))
            }
            record.replay().join()
            val after = get("/milestones/app/1.0")
            assertParts(after, "5 of this project, and 6 of the other projects of the product (lib: 6).")
            assertFalse("HERMES has not read" in after || "HERMES has not read" in get())
        }
    }

    /** product R37: a tracker whose work items just came for the first time has no corrected date until its past is replayed, with the past of the others alone it would have another one for some seconds; the dates of the others stay. */
    @Test
    fun aTrackerThatArrivesWaitsForItsOwnPast() {
        val arrives = Project(lib.of.deliveryTracker.project, 5, elsewhere = 0, later = true)
        pages(others = listOf(arrives), product = productOf(app, lib.of.deliveryTracker.project)) {
            record.of(arrives.of).waitsForHistory { true }
            record.replay().join()
            val before = visible(get("/milestones/app/1.0"))
            // Nothing of it yet: "Training" goes on with the others.
            assertParts(get(), "app: $own")
            caches(arrives)
            for (page in listOf(get("/milestones/lib/1.0"), get())) assertParts(page, "HERMES is reading the past releases again")
            assertEquals(before, visible(get("/milestones/app/1.0")))
            reads(arrives)
            assertParts(get("/milestones/lib/1.0"), "Corrected by what the past releases really took: 5 of this project", "HERMES has not read the whole past of lib yet")
            assertEquals(before, visible(get("/milestones/app/1.0")))
        }
    }

    /** machine-learning R67: a release that is closed has no date to come, whatever work items it left open. */
    @Test
    fun datesTheOpenReleasesAlone() = pages(others = emptyList(), mine = Project(app, 5, left = true)) {
        val dates = visible(get()).substringAfter("The dates of your open releases")
        assertTrue("1.0 2026-" in dates, dates)
        assertFalse("0.40" in dates, dates)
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
