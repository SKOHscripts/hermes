package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.NOT_BEFORE
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Prediction
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

private const val TODAY = "2026-03-18"

/** The word on the closing (machine-learning R71): before when a work item will probably not be closed. */
class NotBeforeTest {
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val shared = example - "deliveryTracker" - "requestTracker" - "categorisation" +
        ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))
    private var dir = createTempDirectory("not-before-test")

    private fun ago(days: Int) = "${LocalDate.parse(TODAY).minusDays(days.toLong())}T08:00:00Z"
    private fun at(name: String, number: Long) = "https://$name.example.org/group/$name/-/issues/$number"
    private fun tracker(name: String, more: String = "") = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$name.example.org/api/v4", "project": "group/$name"$more}"""
    private fun item(name: String, number: Long, title: String, created: Int, closed: Int? = null, text: String = "", vararg labels: String) = WorkItem(
        number, title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, at(name, number), text, labels.toList(), createdAt = ago(created), closedAt = closed?.let(::ago), projectId = 1,
    )

    /** One request a day for so many days: nine in ten are closed after 5 days, the others stay open, unless all that waited so many days ago was [swept] then. */
    private fun requests(days: Int = 1_200, swept: Int? = null) = (1..days).map { age ->
        val closed = if (age % 10 == 0) swept?.takeIf { it < age } else (age - 5).takeIf { it >= 0 }
        item("desk", 10_000L - age, "Request of $age days", age, closed)
    }

    private val mine = listOf(
        item("app", 1, "Draw the map", 30, text = "Goal\n\n## Blocked by\n\n${at("desk", 9_600)}\n", labels = arrayOf("state::blocked")),
        item("app", 2, "Search a station", 30, text = "Goal\n\n## Blocked by\n\n${at("desk", 9_600)}\n${at("desk", 9_500)}\n", labels = arrayOf("state::ready")),
    )

    private class Pages(val client: HttpClient, val trackers: List<Reached>) {
        suspend fun get(path: String) = client.get(path).bodyAsText()
        suspend fun said(path: String) = visible(get(path).replace(FOLDED, ""))
    }

    /** Runs [check] on the pages of a product whose team works in "app" and follows "desk", which holds these [requests] and has what [more] says; it works in "desk" too, and reads its past, unless it is [followed]. */
    private fun pages(requests: List<WorkItem>, more: String = "", followed: Boolean = true, learns: Boolean = true, check: suspend Pages.() -> Unit) {
        val product = parseProduct("${JsonObject(shared + ("learning" to Json.parseToJsonElement("""{"enabled": $learns}""")) + ("product" to Json.parseToJsonElement("""{"trackers": [${tracker("app")}, ${tracker("desk", """, "access": "write"${if (followed) """, "parts": ["backlog", "links"]""" else ""}$more""")}]}""")))}")
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val err = mutableListOf<String>()
        val record = openRecord(product.trackers.first(), dir, err::add, clock, milestones = store::milestones)
        val fakes = mapOf("app" to mine, "desk" to requests).mapValues { (name, items) -> FakeGitLab("token").also { fake ->
            fake.addProject("group/$name", items, emptyList())
            for (one in items) for (label in one.labels) fake.addHistory("group/$name", one.number, labels = listOf(HistoryEvent(one.number, true, one.createdAt!!, label)))
        } }
        val trackers = reach(product, product.trackers.map { LiveSecret("token") }, product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, record, emptyList())) {
            mockClient(fakes.getValue(it.substringAfter("//").substringBefore('.')))
        }
        testApplication {
            application {
                val day = { LocalDate.parse(TODAY) }
                backlogPage(trackers, store, Notice(), today = day)
                backlogEdit(trackers, store, Notice(), err::add) { TODAY }
                toDoPage(trackers, store, Notice(), listOf("desk"), today = day)
                productPage(trackers, store, Notice(), today = day)
                trackers.first().let { app ->
                    val links = app.profile.copy(requestTracker = RequestTrackerSettings("redmine", "https://requests.example.org"))
                    linksPage(links, store, Notice(), LinkSync(links, store, app.dryRun, tracker = app.tracker), clock::instant, of = app, desk = trackers.last())
                }
                trainingPage(trackers, store, dir.resolve("profile.json").also { Files.writeString(it, "{}") }, Notice()) { TODAY }
            }
            for (one in trackers) refreshCache(one.tracker, store, one.profile.deliveryTracker, one.profile.tracking(null), one.record)
            if (!followed) trackers.last().let { backfillHistory(it.tracker, store, it.profile.deliveryTracker, it.profile.dependencies, it.profile.requestLink, it.record) }
            record!!.replay()!!.join()
            Pages(client, trackers).check()
        }
        record!!.close()
        store.close()
        assertEquals(emptyList(), err)
        dir = createTempDirectory("not-before-test")
    }

    private fun assertParts(shown: String, vararg parts: String) = parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") }

    private val word = "Probably not closed before 2026-09-14: 98 in 100 like it were still open six months later."

    /**
     * machine-learning R71: a request that is open for long will probably not be closed before six months: the form says the day, how many like it were
     * still open, how often the word was right on this tracker and that a refusal counts; one that has just come has a chance, and no word.
     */
    @Test
    fun saysBeforeWhenOnTheForm() = pages(requests()) {
        val form = said("/work-items/desk/9600/edit")
        assertParts(form, "learned $word \"not before six months\" was right 100 times out of 100 on the past of this tracker (1,261 cases, 100 work items).", "Where this comes from", "were closed within that time.", "a refusal included")
        for (path in listOf("/work-items/desk/9999/edit", "/work-items/desk/9992/edit", "/work-items/app/1/edit")) assertFalse("robably not closed" in said(path), said(path))
    }

    /** machine-learning R71: "To do" says it beside what waits, by the name of the blocker when there are several, and no copy takes it; what the pages said is recorded once (R19). */
    @Test
    fun saysItBesideWhatWaits() {
        val base = dir
        pages(requests()) {
            val html = get("/to-do")
            assertParts(visible(html), "without the lines marked \"learned\"", "Items held desk#9600 learned $word app#1 Draw the map", "blocked by desk#9600 , desk#9500 learned desk#9600: $word learned desk#9500: $word")
            assertEquals(3, Regex("<span data-full-only=\"\" data-brief-only=\"\"").findAll(html.substringBefore("<script>")).count())
            get("/to-do")
        }
        val said = LearningStore.open(base.resolve(LEARNING_FILE)).use { it.predictions("https://desk.example.org/api/v4", "group/desk", NOT_BEFORE) }
        assertEquals(listOf("9500", "9600").map { Prediction(it, TODAY, """{"first":null,"second":180}""") }, said.sortedBy { it.subject })
    }

    /** machine-learning R71: a list gives the chance of each in a column, not the word: beside the blockers of the page "Product". */
    @Test
    fun givesTheChancesInTheLists() = pages(requests()) {
        assertParts(said("/product"), "Closed within 6 months", "learned \"Closed within 6 months\" is the chance of each")
        assertFalse("robably not closed" in said("/product") || "robably not closed" in said("/work-items"))
    }

    /**
     * machine-learning R71: "Links" gives the chance of each request that HERMES reads whole in a column, never the word, and says once under the tables what it counts; nothing for one that is closed or
     * that it did not read, and no column when no listed request has a chance, when learning is off or when the tracker gives no dates.
     */
    @Test
    fun givesTheChancesOfTheLinkedRequests() {
        fun link(request: Long, batch: String = "", more: String = "") = """{"request": $request, "workItems": [1], "subject": "Request $request", "batch": "$batch"$more}"""
        fun links(vararg all: String) = LocalStore.open(dir.resolve("hermes.db"), clock).use { it.saveSetting("https://app.example.org/api/v4", "group/app", "links", all.joinToString(prefix = "[", postfix = "]")) }
        fun column(html: String) = rows(html).filter { it.size > 3 }.associate { it[0].substringBefore(" ") to it[2] }
        links(link(9_600), link(9_999, "spring"), link(9_999_999), link(9_500, more = """, "closedAt": "2026-03-10T08:00:00Z""""))
        pages(requests()) {
            val html = get("/links")
            val chances = column(html.substringAfter("<table"))
            assertEquals("Closed within 6 months", chances["Request"])
            assertTrue(chances.getValue("#9600").startsWith("2") && chances.getValue("#9999").endsWith("%") && chances.getValue("#9999") != chances.getValue("#9600"), "$chances")
            assertEquals(listOf(NO_VALUE, NO_VALUE), listOf("#9999999", "#9500").map(chances::get))
            assertEquals(1, Regex("is the chance of each").findAll(visible(html)).count())
            assertFalse("robably not closed" in visible(html))
            for (other in listOf("/links?view=work-items", "/links?batch=none")) assertFalse("Closed within 6 months" in said(other), said(other))
        }
        for ((more, learns) in listOf("" to false, """, "dates": false""" to true)) {
            links(link(9_600))
            pages(requests(), more, learns = learns) { said("/links").let { assertTrue("#9600" in it && "Closed within 6 months" !in it, it) } }
        }
    }

    /** backlog R2, R4: "Work items" begins with the best chances for who asks for it, with a column that gives them; the order stays with the filters and leaves with a press. */
    @Test
    fun beginsWithTheBestChances() = pages(requests()) {
        val plain = get("/work-items?tracker=desk&search=Request")
        assertParts(plain, "href=\"/work-items?search=Request&amp;order=chances&amp;tracker=desk\"")
        assertFalse("Closed within 6 months" in visible(plain))
        val sorted = get("/work-items?tracker=desk&order=chances")
        assertParts(visible(sorted), "Order: the best chance to be closed within 6 months first")
        assertParts(sorted, "name=\"order\" value=\"chances\"")
        // Over the pages of the list (R24).
        val chances = listOf(sorted, get("/work-items?tracker=desk&order=chances&page=2")).flatMap { rows(it.substringAfter("<caption").substringBefore("</table>")) }.mapNotNull { row -> row.firstNotNullOfOrNull { Regex("^(\\d+)\\W+%").find(it) }?.groupValues?.get(1)?.toInt() }
        // The export keeps its columns and its order.
        assertEquals(get("/work-items.csv?tracker=desk"), get("/work-items.csv?tracker=desk&order=chances"))
        assertTrue(chances.size > 100 && chances == chances.sortedDescending() && chances.first() > 50 && chances.last() < 5, "$chances")
    }

    /** machine-learning R71: the list of a tracker that somebody picked on "Work items" has the column of the chances in its own order, with the short word under those that it is said of, never the sentence; neither is recorded, and the export has none. */
    @Test
    fun givesTheChancesOfTheListThatIsPicked() {
        val base = dir
        pages(requests(), """, "parts": ["links"]""") {
            assertFalse("Closed within 6 months" in visible(get("/work-items")))
            val html = get("/work-items?tracker=desk")
            // The first page of the list and the last (backlog R24).
            val table = rows(html.substringAfter("<caption>")) + rows(get("/work-items?tracker=desk&page=99").substringAfter("<caption>")).drop(1)
            val column = table.first().indexOf("Closed within 6 months")
            val chances = table.drop(1).associate { it[table.first().indexOf("Item")] to it[column] }
            assertTrue(Regex("\\d+\\W% not before six months").matches(chances.getValue("desk#9600")), "${chances["desk#9600"]}")
            assertTrue(Regex("\\d+\\W%").matches(chances.getValue("desk#9999")), "${chances["desk#9999"]}")
            assertParts(visible(html), "\"Closed within 6 months\" is the chance of each")
            assertFalse("robably not closed" in visible(html))
            assertEquals(chances.keys.toList(), chances.keys.sortedBy { it.substringAfter('#').toLong() })
            assertFalse("%" in get("/work-items.csv?tracker=desk"))
        }
        assertEquals(emptyList(), LearningStore.open(base.resolve(LEARNING_FILE)).use { it.predictions("https://desk.example.org/api/v4", "group/desk", NOT_BEFORE) })
    }

    /** machine-learning R71: a word that was wrong too often on this tracker, or that too little past judges, is not said, and the form says why; nothing in the lists. */
    @Test
    fun saysWhyItIsNotSaid() {
        fun Pages.nothing(vararg pages: String) = pages.forEach { assertFalse("robably not closed" in it || "Closed within 6 months" in it, it) }
        // Too young: its first 500 were closed lately.
        pages(requests(days = 600)) {
            assertParts(said("/work-items/desk/9600/edit"), "When it will probably be closed: not shown. It takes 100 past cases of 30 work items in this tracker, once its first 500 are closed, to know how often \"not before six months\" is right. It has 0 cases of 0 work items.")
            nothing(said("/to-do"), said("/product"), said("/work-items?order=chances"))
            assertParts(said(TRAINING_PAGE), "not shown Work items that will probably not be closed soon: It takes 100 past cases")
        }
        // Wrong too often: all that waited was closed on one day.
        pages(requests(swept = 200)) {
            assertParts(said("/work-items/desk/9900/edit"), "When it will probably be closed: not shown. \"not before three months\" was right 70 times out of 100 on the past of this tracker (1,288 cases, 111 work items). It takes 80.")
            nothing(said("/to-do"), said("/product"), said("/work-items?order=chances"))
        }
    }

    /**
     * machine-learning R71: what was said is judged on its day, by R13 and R19: right when the work item was still open then, wrong when it was closed before, and not
     * counted sooner, even once closed. From 30 work items on, that is what the form says, and it marks the word "unreliable" under 70 in 100.
     */
    @Test
    fun judgesTheWordOnItsDay() {
        fun said(right: Int) = LearningStore.open(dir.resolve(LEARNING_FILE)).use { base ->
            fun say(number: Long, days: Int) = base.recordPrediction("https://desk.example.org/api/v4", "group/desk", NOT_BEFORE, "$number", ago(days).take(10), """{"first":null,"second":180}""")
            // Those of 300 days, 310 and so on are still open; those of a day more were closed after 5 days.
            for (one in 0 until 30) (300 + 10 * one).let { age -> if (one < right) say(10_000L - age, 200) else say(9_999L - age, age) }
            say(9_899, 100)
        }
        said(right = 27)
        val base = dir
        pages(requests()) { assertParts(said("/work-items/desk/9600/edit"), "learned $word \"Probably not closed\" was right for 27 of the last 30 work items that HERMES said it of. Where") }
        val came = LearningStore.open(base.resolve(LEARNING_FILE)).use { it.predictions("https://desk.example.org/api/v4", "group/desk", NOT_BEFORE) }.associate { it.subject to it.outcome }
        assertEquals(listOf("not yet", "4", null), listOf("9700", "9409", "9899").map { came[it] })
        said(right = 20)
        pages(requests()) { assertParts(said("/work-items/desk/9600/edit"), "unreliable \"Probably not closed\" was right for 20 of the last 30 work items that HERMES said it of.") }
    }

    /** machine-learning R71: in a tracker where the team works, the days of its states say more: the word stands on the form only when there are none. */
    @Test
    fun leavesTheFormToTheDaysOfTheStates() {
        val doing = (1..8).map { item("desk", 20_000L + it, "Done $it", 100 + it, 60 + it, labels = arrayOf("state::doing")) } + item("desk", 20_100, "Long under way", 400, labels = arrayOf("state::doing"))
        pages(requests() + doing, followed = false) {
            assertParts(said("/work-items/desk/9600/edit"), word)
            val form = said("/work-items/desk/20100/edit")
            assertParts(form, "learned state::doing for")
            assertFalse("robably not closed" in form, form)
        }
    }

    /** machine-learning R71: nothing of it with learning off, nor on a shared page, which has no learned time (R1, R20). */
    @Test
    fun saysNothingWithoutLearning() {
        pages(requests(), learns = false) { for (path in listOf("/work-items/desk/9600/edit", "/to-do", "/product", "/work-items?order=chances")) assertFalse("robably not" in said(path) || "Closed within 6 months" in said(path), said(path)) }
        pages(requests()) {
            val day = kotlinx.datetime.LocalDate.parse(TODAY)
            assertEquals(listOf(true, false), listOf(false, true).map { shared -> times(trackers.last(), Viewer("Reader", emptySet(), open = false, shared = shared), day)?.givesChances == true })
        }
    }

    /** product R76: a tracker that gives no dates has neither the word nor the chances. */
    @Test
    fun saysNothingWithoutTheDates() = pages(requests(), """, "dates": false""") {
        for (path in listOf("/work-items/desk/9600/edit", "/to-do", "/product", "/work-items?order=chances")) assertFalse("robably" in said(path) || "Closed within 6 months" in said(path), said(path))
    }

    /** machine-learning R71: "Training" says how often each word was right on the past of each tracker. */
    @Test
    fun saysWhatItWasWorth() = pages(requests()) {
        assertParts(get(TRAINING_PAGE).let(::visible), "shown Work items that will probably not be closed soon: \"not before six months\" was right 100 times out of 100", "shown Work items that will probably not be closed soon: \"not before three months\" was right 100 times out of 100")
    }
}
