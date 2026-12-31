package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.CityLibrary
import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.core.insights.Fact
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.StoreFiles
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTime

/** City Library as HERMES reads it: the pages of a demo that runs, and the signs on the days that a test chooses. */
class CityLibraryPagesTest {
    /** The insights of City Library started on [day], computed as the application does in the background. */
    private class Seen(val day: LocalDate, val trackers: List<Reached>, val store: LocalStore, val insights: Insights, val found: List<Insight>, val stop: () -> Unit)

    private companion object {
        /** A work item that the story names, as a page writes it: its number comes from its days. */
        private val library = CityLibrary(kotlinx.datetime.LocalDate(2026, 12, 31))
        fun website(name: String) = "website#${library.website.numbers.getValue(name)}"
        fun mobile(name: String) = "mobile#${library.mobile.numbers.getValue(name)}"
        val cards = "cards#${library.cards.numbers.getValue("valid")}"

        /** The days on which the project is opened: one at least for each day of the week, which is all that changes how its past falls, with a 17 August, the end of a year and a 29 February. */
        val STARTS = listOf("2027-02-01", "2027-05-15", "2027-08-17", "2027-10-06", "2027-10-10", "2027-11-26", "2028-02-29", "2026-12-31").map(LocalDate::parse)

        private val opened = mutableListOf<Seen>()

        /** The project on each of them, opened once for the tests that read it. */
        val seen: List<Seen> by lazy { runBlocking { STARTS.map { async(Dispatchers.Default) { open(it) } }.awaitAll() }.also { opened += it } }

        private suspend fun open(day: LocalDate): Seen {
            val project = cityLibrary(day)
            val folder = createTempDirectory("city-library")
            project.remember(folder)
            val clock = Clock.fixed(day.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
            val errors = mutableListOf<String>()
            val store = LocalStore.open(folder.resolve(StoreFiles.CACHE), clock)
            val record = openRecord(project.product.recorded().first(), folder, errors::add, clock, milestones = store::milestones)!!
            val client = HttpClient()
            val trackers = reach(
                project.product, project.tokens.map(::LiveSecret), project.product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, record, emptyList()),
            ) { client }
            assertEquals(emptyList(), refreshProduct(trackers, store).mapNotNull { it.error })
            project.recall(trackers, store)
            val insights = Insights(trackers, store, limit = 1.minutes) { day }
            insights.signs.compute()
            insights.same.compare()
            insights.weigh()
            assertEquals(emptyList(), errors)
            return Seen(day, trackers, store, insights, insights.current().insights.map { it.insight }) {
                client.close()
                record.close()
                store.close()
                project.stop()
                folder.toFile().deleteRecursively()
            }
        }

        private var running: Launch.Running? = null

        /** How long after its start the shared demo had its first page, and its last sign. */
        private var firstPage = 0.seconds
        private var lastSign = 0.seconds

        /** A demo as `hermes --demo` starts it, with all its signs, which the tests that change nothing share. */
        val demo: Launch.Running by lazy {
            runBlocking {
                val started = TimeSource.Monotonic.markNow()
                start().also { run ->
                    running = run
                    HttpClient().use { client ->
                        suspend fun has(path: String, vararg parts: String) = visible(client.get("http://127.0.0.1:${run.port}$path").bodyAsText()).let { text -> parts.all { it in text } }
                        assertTrue(has("/work-items?state=all", "440 work items"))
                        firstPage = started.elapsedNow()
                        // K4 of the product, K7, then K3, whose texts are compared last, with what it changes to its release.
                        while (!has("/insights", "The product release 2.0 has a chance", "\"payments\" rises", "It may already be done. Without ${mobile("remindapp")}")) {
                            assertTrue(started.elapsedNow() < 1.minutes, "the signs are not there after a minute")
                            delay(100)
                        }
                        lastSign = started.elapsedNow()
                    }
                }
            }
        }

        suspend fun start(env: Map<String, String> = emptyMap()) = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, {}) { null })

        @JvmStatic
        @AfterClass
        fun stop() {
            running?.stop()
            opened.forEach { it.stop() }
        }
    }

    private fun demo(run: Launch.Running = demo, check: suspend HttpClient.() -> Unit) = runBlocking {
        HttpClient { followRedirects = false }.use { it.check() }
    }

    private suspend fun HttpClient.page(path: String, of: Launch.Running = demo): String =
        get("http://127.0.0.1:${of.port}$path").let { answer -> assertEquals(HttpStatusCode.OK, answer.status, path); answer.bodyAsText() }

    private suspend fun HttpClient.form(of: Launch.Running, path: String, vararg fields: Pair<String, String>) =
        submitForm("http://127.0.0.1:${of.port}$path", Parameters.build { fields.forEach { (name, value) -> append(name, value) } })

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { text -> parts.forEach { assertTrue(Regex(it).containsMatchIn(text), "missing: $it\n$text") } }

    /** demo R3: a demo opens on City Library, its 440 work items there at the first page; none of the twelve work items of the tests is in it. */
    @Test
    fun opensOnCityLibrary() = demo {
        val html = page("/work-items?state=all")
        assertParts(html, "440 work items", "city-library/website on 127\\.0\\.0\\.1", "city-library/mobile", "city-services/cards")
        assertTrue("This is the demo" in html)
        for (item in DemoData.workItems) assertFalse(item.title in visible(html), item.title)
    }

    /** demo R5: each page of the navigation, and that of 2.0, has what the spec says of it. */
    @Test
    fun noPageIsEmpty() = demo {
        val pages = mapOf(
            "/" to listOf("What moved since", "seen by HERMES", "at risk 4", "next due date, 2\\.0 · website"),
            "/to-do" to listOf("open work items 83 almost finished 2 development 7 next to start 27 to qualify 40 after unblocking 6 waiting 1", "$cards Say at once whether a card is still valid"),
            "/work-items" to listOf("Open 90 Closed 350 All 440", "Team throughput", "1 work item blocked by a later release", "Bottlenecks"),
            "/categorisation" to listOf("to complete 40", "HERMES suggests \\d+ values"),
            "/themes" to listOf("themes 7", "open work items without theme 0", "accessibility", "payments"),
            "/milestones" to listOf("Releases of the product", "Finished releases of the product \\(7\\)", "2\\.1", "3\\.0"),
            "/milestones/website/2.0" to listOf(
                "One account for the whole family, and fees paid online", "Probably done around", "median date, corrected", "What if", "12 of 26 done", "By when, really\\?",
            ),
            "/product/releases/1" to listOf("20 of 41 done|website 12 of 25 done", "it is website that decides"),
            "/release-notes" to listOf("City Library 1\\.10 website"),
            "/links" to listOf("links 14", "to close 2", "Amy Lind", "Bo Chen", "Cy Moreau"),
            "/sync" to listOf("cards: HERMES only reads this tracker"),
            "/sync/preview" to listOf("14 requests read, 0 failed", "Labels added"),
            "/history" to listOf("5 entries: 5 done"),
            "/report" to listOf("What moved since", "created 2", "closed 6", "to raise 2"),
            "/product" to listOf("Read only", "Waiting for another tracker", "1\\.10", "Ana Lopes|\\bana\\b"),
            "/load" to listOf("ana Open work items", "ben Open work items", "cleo Open work items", "dan Open work items", "eva Open work items", "above capacity"),
            "/learning" to listOf("The project of the demo is invented", "Projects 3", "440 350 closed"),
            "/learning/training" to listOf("Measures · website", "Measures · mobile"),
            "/features" to listOf("Not in a demo"),
        )
        val missing = pages.flatMap { (path, parts) -> visible(page(path)).let { text -> parts.filterNot { Regex(it).containsMatchIn(text) }.map { "$path: $it" } } }
        assertEquals(emptyList(), missing)
        // The pages of the navigation are all among them.
        val links = Regex("<nav.*?</nav>", RegexOption.DOT_MATCHES_ALL).findAll(page("/") + page("/work-items") + page("/milestones") + page("/links") + page("/report")).flatMap { nav ->
            Regex("href=\"(/[^\"?#]*)").findAll(nav.value).map { it.groupValues[1] }
        }.toSet()
        assertEquals(emptySet(), links - pages.keys - setOf("/insights", "/settings", "/roles", "/share"))
    }

    /** What the insights of a day are about: each its fact, the work items or the release it names, and how many it counts. */
    private fun Insight.said(): String {
        val on = release?.run { "${tracker ?: "product"} $title" } ?: trend?.let { it.subject?.name.orEmpty() } ?: about.joinToString { "${it.ref}" }
        val with = if (fact.kind in setOf(InsightKind.K2, InsightKind.K3)) others.joinToString { "${it.ref}" } else if (release != null) "" else "$concerned"
        return listOf("${fact.kind}", on, with).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** demo R6: whatever the day, the same nine suggestions of seven kinds and no other, the two releases with a chance from 10 to 50 %. */
    @Test
    fun showsTheSameSignsWhateverTheDay() {
        val expected = setOf(
            "K1 ${website("account")} 4", "K2 ${website("limits")} ${website("limit")}", "K2 $cards ${mobile("card")}", "K3 ${mobile("remindapp")} ${website("reminder")}", "K4 product 2.0", "K4 website 2.1", "K6 32", "K7 payments 8", "K8 accessibility 10",
        )
        for (one in seen) {
            assertEquals(expected.sorted(), one.found.map { it.said() }.sorted(), "${one.day}")
            for (late in one.found.mapNotNull { it.release }) assertTrue(late.chance in 10..50, "${one.day}: ${late.title}, ${late.chance} %")
        }
        // The other kinds are checked and find nothing, but for the pace at the end of the year (insights K10).
        assertEquals(emptySet(), seen.flatMap { one -> one.found.map { it.fact.kind } }.toSet() intersect setOf(InsightKind.K5, InsightKind.K10))
    }

    /** demo R7: what HERMES suggests for each release that holds too much, a date for 2.0 and the work items to take out of 2.1, or its date, gives it a chance of 85 % or more in "What if", whatever the day. */
    @Test
    fun whatIfBringsTheReleaseBackOnTime() = runBlocking {
        for (one in seen) testApplication {
            application {
                milestonesPage(one.trackers, one.store, Notice(), {}, insights = one.insights, today = { "${one.day}" })
                productPage(one.trackers, one.store, Notice(), one.insights) { one.day }
            }
            val (ours, website) = one.found.filter { it.fact == Fact.TOO_MUCH }.let { all -> all.single { it.release!!.product != null } to all.single { it.release!!.product == null } }
            val asked = listOf(
                "/product/releases/${ours.release!!.product!!.id}?due=${ours.release!!.date}", "/milestones/website/2.1?due=${website.release!!.date}",
                "/milestones/website/2.1?" + website.others.joinToString("&") { "without=${it.ref.number}" },
            )
            // Taking work out is not enough for the first, and is for the second.
            assertEquals(listOf(true, false), listOf(ours, website).map { it.others.isEmpty() }, "${one.day}")
            for (path in asked) {
                val text = visible(client.get(path).bodyAsText())
                val chance = Regex("(\\d+) % chance to be on time instead of (\\d+) %").find(text)?.groupValues?.drop(1)?.map { it.toInt() }
                assertTrue(chance != null && chance[0] >= 85 && chance[1] <= 50, "${one.day} $path: $chance")
            }
        }
    }

    /** demo R2: of all the texts, HERMES takes one pair only for the same work: the reminder, done on the website and open in the app. */
    @Test
    fun findsOneWorkDoneTwice() = runBlocking {
        val pairs = seen.first().insights.same.now()!!.found
        assertEquals(listOf(setOf(website("reminder"), mobile("remindapp"))), pairs.map { setOf("${it.one}", "${it.other}") })
    }

    /** demo R8: from the first page on, what moved, a release whose end recedes, a suggestion followed and one put aside, a synchronisation, a draft and a work item taken from the other team. */
    @Test
    fun remembersFormerDays() = runBlocking {
        val run = start()
        try {
            demo(run) { remembers(run) }
        } finally {
            run.stop()
        }
    }

    private suspend fun HttpClient.remembers(run: Launch.Running) {
        assertParts(
            page("/report", run), "2\\.0 · website no longer holds its due date of \\d{4}-\\d\\d-\\d\\d: its cautious date went from", "2 work items came in", "2\\.0 · mobile no longer holds its due date",
            "2 work items are blocked since: ${website("waive")}, ${website("limit")}\\.",
        )
        assertParts(page("/milestones/website/2.0", run), "In 4 weeks, its cautious date moved back by \\d\\d working days\\.", "Its end recedes as fast as time passes\\.")
        assertParts(page("/insights", run), "What came of it", "1\\.10 · website has a chance of 31 %", "Put aside, \"Not useful\"")
        assertParts(page("/history", run), "5 entries: 5 done", "request #4031 done status In progress → Resolved", "version 2\\.1 → 2\\.0")
        assertParts(page("/release-notes", run), "City Library 1\\.10 website website#${library.hours.parent.number} 5 ready")
        assertParts(page("/to-do", run), "Say at once whether a card is still valid")
    }

    /** demo R9: a demo records and learns in a folder of its own, which its stop deletes, and writes nothing in the folders of the person. */
    @Test
    fun recordsInItsOwnFolder() = runBlocking {
        fun demos() = Path.of(System.getProperty("java.io.tmpdir")).toFile().list().orEmpty().filter { it.startsWith("hermes-demo") }.toSet()
        val home = createTempDirectory("home")
        val env = mapOf("XDG_DATA_HOME" to "${home.resolve("data")}", "XDG_CONFIG_HOME" to "${home.resolve("config")}")
        val before = demos()
        val run = start(env)
        val folder = Path.of(System.getProperty("java.io.tmpdir"), (demos() - before).single())
        try {
            for (file in listOf(StoreFiles.CACHE, LEARNING_FILE)) assertTrue(Files.size(folder.resolve("hermes").resolve(file)) > 100_000, file)
            demo(run) {
                assertParts(page("/learning", run), "folder that is deleted when the demo stops", "Forecasts of releases \\d\\d")
                // What would read or write something of the person is not there.
                for (path in listOf("/learning/save", "/learning/restore", "/learning/forget")) assertEquals(HttpStatusCode.NotFound, form(run, path).status, path)
            }
        } finally {
            run.stop()
        }
        assertFalse(Files.exists(folder))
        assertEquals(emptyList(), home.toFile().list().orEmpty().toList())
    }

    /** demo R10: the invented trackers take what a person changes and what a synchronisation writes, and the third, which HERMES only reads, refuses. */
    @Test
    fun takesWhatIsChanged() = runBlocking {
        val run = start()
        try {
            demo(run) {
                form(run, "/work-items/website/250", "addLabels" to "priority::1")
                val kept = run.demo!!.workItem("city-library/website", 250)
                assertTrue("priority::1" in kept.labels, "${kept.labels}")
                assertTrue("priority::1" in page("/work-items?q=250", run))

                val writes = run.demo!!.writeAttempts
                suspend fun synchronise(vararg fields: Pair<String, String>) {
                    form(run, "/sync", *fields)
                    while (get("http://127.0.0.1:${run.port}/sync/progress").status != HttpStatusCode.SeeOther) delay(50)
                }
                // More than 50 writes: HERMES asks first, as in a real project (dry-run R9).
                synchronise()
                assertEquals(writes, run.demo!!.writeAttempts)
                synchronise("confirmed" to Regex("name=\"confirmed\" value=\"(\\d+)\"").find(page("/sync/held", run))!!.groupValues[1])
                assertTrue(run.demo!!.writeAttempts > writes + 50, "${run.demo!!.writeAttempts - writes} writes")
                assertParts(page("/history", run), "links · website")

                form(run, "/work-items/cards/${library.cards.numbers["valid"]}", "addLabels" to "seen")
                assertEquals("failed: The change of $cards failed: cards is read-only in the profile.", noticeOf(page("/work-items", run)))
            }
        } finally {
            run.stop()
        }
    }

    /** demo R5: the pages in their time: the first page answers within 5 s of the start, the last sign is there within 30 s, and each page answers in under 1 s. */
    @Test
    fun staysInItsBudget() = demo {
        assertTrue(firstPage < 5.seconds && lastSign < 30.seconds, "the first page after $firstPage, the last sign after $lastSign")
        val slow = listOf("/", "/to-do", "/insights", "/work-items?state=all", "/categorisation", "/themes", "/milestones", "/milestones/website/2.0", "/links", "/sync/preview", "/report", "/product", "/load", "/learning/training")
            .associateWith { path -> page(path); measureTime { page(path) } }.filterValues { it > 1.seconds }
        assertEquals(emptyMap(), slow)
    }
}
