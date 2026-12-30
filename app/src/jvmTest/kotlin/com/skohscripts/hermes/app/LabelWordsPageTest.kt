package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class LabelWordsPageTest {
    private val first = File("../profiles/example.json").readText()
    private val example = parseProfile(first)
    private val folder = createTempDirectory("labels-test")
    private val file: Path = folder.resolve("profile.json").also { Files.writeString(it, first) }
    private val store = LocalStore.open(folder.resolve("hermes.db"))
    private var reads = 0
    private val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
        override suspend fun workItems(): List<WorkItem> {
            reads++
            return emptyList()
        }
    }

    @AfterTest
    fun close() = store.close()

    /** 49 open work items: 23 "To Do", 12 "Doing", and what `more` gives the following ones. */
    private fun cache(vararg more: List<String>) {
        val labels = List(23) { listOf("To Do") } + List(12) { listOf("Doing") } + more.toList()
        val items = (labels + List(49 - labels.size) { emptyList<String>() }).mapIndexed { index, own ->
            WorkItem(number = index + 1L, title = "Title ${index + 1}", state = WorkItemState.OPEN, webUrl = "", description = "", labels = own, assignees = emptyList(), createdAt = "2026-01-05T09:00:00Z", dueDate = null)
        }
        store.replaceProjectCache(API, PROJECT, items, emptyList())
    }

    /** HERMES as it starts on the file: the profile of the file, compared with the example. */
    private fun pages(demo: Boolean = false, restart: CompletableDeferred<Ending>? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        val product = savedProduct(file, parseProduct(first).served().let { read -> read.copy(trackers = read.trackers.map { it.copy(example = example) }) })
            ?: parseProduct(first).served()
        // A file that lists its trackers runs the tracker that the test reads.
        val profile = runCatching { parseProfile(Files.readString(file)) }.getOrDefault(example).copy(example = example)
        application {
            val notice = Notice()
            val reached = Reached(profile, tracker, writing(profile, store))
            if (restart != null) restartRoutes(Restart(restart), notice, window = true)
            toDoPage(profile, store, notice)
            labelWordsPage(listOf(reached), product, file.takeUnless { demo }, store, notice, restarts = restart != null)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.page(path: String = LABELS_PAGE) = get(path).bodyAsText()

    private suspend fun HttpClient.form(path: String, fields: List<Pair<String, String>>): HttpResponse = post(path) {
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** What the browser sends of the page: the label of each row, its filled circle and that of the themes. */
    private fun sent(html: String) = Regex("<input[^>]*(type=\"hidden\"|checked=\"checked\")[^>]*>").findAll(html).map { input ->
        Regex("name=\"([^\"]*)\"").find(input.value)!!.groupValues[1] to Regex("value=\"([^\"]*)\"").find(input.value)!!.groupValues[1]
    }.toList()

    /** The number of the row of [label], which names its two fields. */
    private fun row(html: String, label: String) = sent(html).first { it.first.startsWith("label.") && it.second == label }.first.removePrefix("label.")

    private fun filled(html: String, label: String) = sent(html).toMap()["meaning.${row(html, label)}"]

    /** The labels in the order of the page. */
    private fun labels(html: String) = sent(html).filter { it.first.startsWith("label.") }.map { it.second }

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in visible(html), "missing: $it\n${visible(html)}") }

    /** label-words R1: the title, the line of the project with its open work items and its last refresh, the intro and the rows of the cache; "Settings" is marked. */
    @Test
    fun listsTheLabelsOfTheOpenItems() {
        cache(listOf("High"))
        pages { client ->
            val html = client.page()
            assertTrue("<title>What your labels mean · HERMES</title>" in html, html)
            assertParts(html, "What your labels mean", PROJECT, "49 open work items", "last refresh", "Nothing changes before \"Save\"", "To Do proposed 23", "Doing proposed 12", "High proposed 1")
        }
    }

    /** label-words R1: the page asks the tracker nothing, the save neither. */
    @Test
    fun asksTheTrackerNothing() {
        cache()
        pages { client ->
            client.form(LABELS_PAGE, sent(client.page()))
            assertEquals(0, reads)
        }
    }

    /** label-words R3: the rows with a meaning come first, in the order of the columns then by number; a label of the profile stands on 0 work items; two cases are one row. */
    @Test
    fun putsTheLabelsWithAMeaningFirst() {
        Files.writeString(file, minimal.dropLast(1) + """, "dependencies": {"blockedLabel": "waiting"}}""")
        cache(listOf("In review"), listOf("in review"), listOf("In review"), listOf("bug"))
        pages { client ->
            val html = client.page()
            assertEquals(listOf("To Do", "Doing", "In review", "waiting", "bug"), labels(html), html)
            assertParts(html, "In review proposed 3", "waiting 0")
        }
    }

    /** label-words R3: the other labels are in a folded panel, by number, which is open when no row stands above it. */
    @Test
    fun foldsTheOthers() {
        cache(*Array(14) { List(14 - it) { n -> "other-$n" } })
        pages { client ->
            val html = client.page()
            assertParts(html, "Other labels (14)", "other-0 14 · other-1 13")
            assertTrue("<details class=\"fold\">" in html, html)
        }
        store.replaceProjectCache(API, PROJECT, listOf(WorkItem(number = 1, title = "Title", state = WorkItemState.OPEN, webUrl = "", description = "", labels = listOf("bug"), assignees = emptyList(), createdAt = "2026-01-05T09:00:00Z", dueDate = null)), emptyList())
        Files.writeString(file, minimal)
        pages { client -> assertTrue("<details class=\"fold\" open=\"open\">" in client.page()) }
    }

    private val minimal = """{"name": "team-1", "deliveryTracker": {"provider": "gitlab", "apiUrl": "$API", "project": "$PROJECT"}}"""

    /** label-words R4: one group of circles for each row, one filled, every meaning once, and no script. */
    @Test
    fun givesACircleForEachMeaning() {
        cache()
        pages { client ->
            val html = client.page()
            val values = Regex("name=\"meaning\\.${row(html, "To Do")}\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toList()
            assertEquals(listOf("none", "toDraftRequirements", "toSpecify", "nextToStart", "development", "controlAndMonitoring", "toIntegrate", "integrated", "almostFinished", "otherState", "blocked",
                "priority.1", "priority.2", "priority.3", "priority.4", "priority.5"), values)
            assertEquals("nextToStart", filled(html, "To Do"))
            assertEquals(1, sent(html).count { it.first == "meaning.${row(html, "To Do")}" })
            assertFalse("onclick" in html || "onchange" in html, html)
        }
    }

    /** label-words R6: "Blocked" is in sight, on "None", marked "to choose", with what the meaning does. */
    @Test
    fun leavesBlockedToThePerson() {
        cache(listOf("Blocked"))
        pages { client ->
            val html = client.page()
            assertParts(html, "Blocked to choose 1", "HERMES puts this label on the work items that wait")
            assertEquals("none", filled(html, "Blocked"))
            assertTrue(html.indexOf("value=\"Blocked\"") < html.indexOf("Other labels").let { if (it < 0) html.length else it })
        }
    }

    /** label-words R9: the words that "Save" takes out are named above it, and a press of "Save" alone takes them out. */
    @Test
    fun namesTheWordsItTakesOut() {
        cache()
        pages { client ->
            val html = client.page()
            assertParts(html, "steps: state::ready, state::doing, state::review", "blocked: state::blocked", "priorities: priority::1, priority::2, priority::3, priority::4", "themes: theme:")
            client.form(LABELS_PAGE, sent(html))
            val saved = Files.readString(file)
            assertFalse("state::" in saved || "priority::" in saved || "theme:" in saved, saved)
        }
    }

    /** label-words R8: the save ends as that of "Settings": the copy of the former file, the notice, the restart; then "Nothing was changed.". */
    @Test
    fun savesAsSettingsDoes() {
        cache()
        pages(restart = CompletableDeferred()) { client ->
            val saved = client.form(LABELS_PAGE, sent(client.page()))
            assertEquals(HttpStatusCode.SeeOther to LABELS_PAGE, saved.status to saved.headers["Location"])
            val html = client.page()
            assertEquals("Settings saved: restart HERMES to apply them.", noticeOf(html))
            assertTrue("<form action=\"/restart\" method=\"post\"" in html, html)
            assertEquals(first, Files.readString(folder.resolve("profile.json.bak")))
            client.form(LABELS_PAGE, sent(client.page()))
            assertEquals("Nothing was changed.", noticeOf(client.page()))
            assertEquals(first, Files.readString(folder.resolve("profile.json.bak")))
        }
    }

    /** label-words R11: two labels on one level or two on "Blocked" save nothing, and the form comes back as it was sent. */
    @Test
    fun givesBackARefusedForm() {
        cache(listOf("High"), listOf("Urgent"))
        pages { client ->
            val html = client.page()
            for (meaning in listOf("priority.1", "blocked")) {
                val refused = client.form(LABELS_PAGE, sent(html).filterNot { it.first in setOf("meaning.${row(html, "High")}", "meaning.${row(html, "Urgent")}") } + listOf("meaning.${row(html, "High")}" to meaning, "meaning.${row(html, "Urgent")}" to meaning))
                val back = refused.bodyAsText()
                assertEquals(HttpStatusCode.BadRequest, refused.status)
                assertParts(back, "Nothing was saved:", "\"High\"", "\"Urgent\"", "Keep one.")
                assertEquals(meaning to meaning, filled(back, "High") to filled(back, "Urgent"))
                assertTrue("<a href=\"#label-" in back, back)
                assertEquals(first, Files.readString(file))
            }
        }
    }

    /** label-words R8: a form of more than 1000 fields is read whole. */
    @Test
    fun readsAFormOfManyLabels() {
        cache(*Array(14) { n -> List(50) { "other-${n * 50 + it}" } })
        pages { client ->
            val html = client.page()
            val last = "meaning.${row(html, "other-699")}"
            client.form(LABELS_PAGE, sent(html).filterNot { it.first == last } + (last to "otherState"))
            assertTrue("\"other-699\"" in Files.readString(file))
        }
    }

    /** label-words R12: the demo, a tracker that the profile no longer lists and a project never read say why there is no form; without any label the page says so and "Save" stays. */
    @Test
    fun saysWhyThereIsNothingToChoose() {
        pages { client -> assertParts(client.page(), "Nothing was read yet: \"Refresh\", on the page \"Work items\"") }
        store.replaceProjectCache(API, PROJECT, emptyList(), emptyList())
        pages { client -> assertParts(client.page(), "No open work item bears a label.", "Save") }
        pages(demo = true) { client ->
            assertParts(client.page(), "The demo has no settings to change.")
            assertEquals(HttpStatusCode.NotFound, client.form(LABELS_PAGE, emptyList()).status)
        }
        // The file names another project than the one that runs.
        val other = """{"name": "team-1", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "$API", "project": "7"}]}}"""
        Files.writeString(file, other)
        pages { client ->
            assertParts(client.page(), "The profile no longer lists this tracker.")
            assertEquals(HttpStatusCode.SeeOther, client.form(LABELS_PAGE, listOf("label.0" to "To Do", "meaning.0" to "blocked")).status)
            assertEquals(other, Files.readString(file))
        }
    }

    /** label-words R8, R12: with several delivery trackers each one has its page, which its address names, with its own labels and links to the others; a save changes the conventions of this tracker and of no other, and comes back to its page. */
    @Test
    fun saysTheLabelsOfEachTracker() {
        val names = listOf("app", "lib")
        fun listed(vararg names: String) = """{"name": "team-1", "product": {"trackers": [${names.joinToString { """{"name": "$it", "provider": "gitlab", "apiUrl": "$API", "project": "group/$it"}""" }}]}, "dependencies": {"workflowStates": ["Doing"]}, "workQueues": {"stateQueues": {"development": ["Doing"]}}}"""
        fun hold(name: String, vararg labels: String) = store.replaceProjectCache(API, "group/$name", labels.mapIndexed { index, label ->
            WorkItem(number = index + 1L, title = "Title", state = WorkItemState.OPEN, webUrl = "", description = "", labels = listOf(label), assignees = emptyList(), createdAt = "2026-01-05T09:00:00Z", dueDate = null)
        }, emptyList())
        hold("app", "Doing", "Checking")
        hold("lib", "Doing", "Waiting")
        fun conventions() = parseProduct(Files.readString(file)).trackers.map { it.dependencies?.workflowStates to it.dependencies?.blockedLabel }

        fun product(vararg names: String, check: suspend (HttpClient) -> Unit) = testApplication {
            Files.writeString(file, listed(*names))
            val product = parseProduct(listed(*names))
            application {
                labelWordsPage(product.trackers.map { Reached(it, tracker, writing(it, store), name = it.deliveryTracker.name.takeIf { _ -> names.size > 1 }) }, product, file, store, Notice())
            }
            check(createClient { followRedirects = false })
        }
        product(*names.toTypedArray()) { client ->
            assertParts(client.page(), "Tracker: app · lib", "group/app on", "Checking 1")
            val html = client.page("$LABELS_PAGE?tracker=lib")
            assertParts(html, "Tracker: app · lib", "group/lib on", "Waiting 1")
            assertTrue("<strong>lib</strong>" in html && "<a href=\"/settings/labels?tracker=app\">app</a>" in html, html)
            assertEquals(HttpStatusCode.NotFound, client.get("$LABELS_PAGE?tracker=site").status)
            val field = "meaning.${row(html, "Waiting")}"
            val saved = client.form(LABELS_PAGE, sent(html).filterNot { it.first == field } + (field to "blocked"))
            assertEquals(HttpStatusCode.SeeOther to "$LABELS_PAGE?tracker=lib", saved.status to saved.headers["Location"])
            assertEquals(listOf(listOf("Doing") to null, listOf("Waiting", "Doing") to "Waiting"), conventions())
        }
        // One tracker, in a list too: what it says is that of the product, and its page needs no name.
        product("app") { client ->
            val html = client.page()
            assertFalse("Tracker" in visible(html), visible(html))
            val field = "meaning.${row(html, "Checking")}"
            assertEquals(LABELS_PAGE, client.form(LABELS_PAGE, sent(html).filterNot { it.first == field } + (field to "blocked")).headers["Location"])
            assertEquals(listOf(listOf("Checking", "Doing") to "Checking"), conventions())
            assertFalse("context" in Files.readString(file))
        }
    }

    /** label-words R8, R9, R12: a request tracker that HERMES reads whole has its page too, with its own labels and without the words of the product that it does not bear; what is said there changes its conventions alone, and nothing said changes nothing. */
    @Test
    fun saysTheLabelsOfAFollowedTracker() = testApplication {
        val listed = """{"name": "team-1", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "$API", "project": "group/app"}, {"name": "desk", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "help", "role": "requests", "history": true}]}, "dependencies": {"workflowStates": ["Doing"], "nearFinalStates": ["Doing"], "priorityScale": ["priority::1"]}, "workQueues": {"stateQueues": {"development": ["Doing"]}}}"""
        val product = parseProduct(listed)
        for ((one, labels) in product.read.zip(listOf(listOf("Doing"), listOf("status:In progress", "priority:High")))) one.deliveryTracker.let {
            store.replaceProjectCache(it.apiUrl, it.project, listOf(WorkItem(1, "Title", WorkItemState.OPEN, "", labels = labels, createdAt = "2026-01-05T09:00:00Z")), emptyList())
        }
        Files.writeString(file, listed)
        application { labelWordsPage(product.read.map { Reached(it, tracker, writing(it, store), name = it.deliveryTracker.name) }, product, file, store, Notice()) }
        val client = createClient { followRedirects = false }
        val html = client.page("$LABELS_PAGE?tracker=desk")
        assertParts(html, "Tracker: app · desk", "help on", "The words of the product are left out here, as no request bears them: steps, priorities.")
        assertFalse("priority::1" in html, html)
        assertFalse("left out here" in client.page("$LABELS_PAGE?tracker=app"))
        val filled = sent(html)
        assertTrue(filled.containsAll(listOf("meaning.${row(html, "status:In progress")}" to "development", "meaning.${row(html, "priority:High")}" to "priority.1")), "$filled")
        client.form(LABELS_PAGE, filled.map { (name, value) -> name to if (name.startsWith("meaning.")) "none" else value })
        assertEquals(listed, Files.readString(file))
        assertEquals("$LABELS_PAGE?tracker=desk", client.form(LABELS_PAGE, filled).headers["Location"])
        val saved = parseProduct(Files.readString(file))
        assertEquals(listOf("status:In progress") to listOf("priority:High"), saved.followed.single().dependencies?.run { workflowStates to priorityScale })
        assertEquals(product.trackers, saved.trackers)
        // Its words are its own from now on.
        assertFalse("left out here" in client.page("$LABELS_PAGE?tracker=desk"))
    }

    /** label-words R13: each circle has its name beside it in its cell, which a narrow page shows, and says its label and number to a screen reader. */
    @Test
    fun namesEachCircle() {
        cache()
        pages { client ->
            val html = client.page()
            assertTrue("aria-label=\"To Do, 23: Next to start\"" in html, html)
            assertTrue("<span class=\"name\">Next to start</span>" in html, html)
        }
        val css = File("src/jvmMain/resources/assets/app.css").readText()
        assertTrue(".label-words .name {" in css && "@container table (width < 76rem) {\n  .label-words" in css)
    }

    /** label-words R2: the path of the spec, from the page that a first refresh ends on to both queues through links and forms alone, 5 clicks, 2 forms sent, no field filled. The restart is HERMES asked to end, then a second application on the saved file. */
    @Test
    fun goesFromTheFirstRefreshToBothQueues() {
        cache()
        var clicks = 0
        var forms = 0
        val ending = CompletableDeferred<Ending>()
        fun link(html: String, address: String) = address.also { assertTrue("href=\"$address\"" in html, "no link to $address\n$html"); clicks++ }
        pages(restart = ending) { client ->
            val start = client.page("/to-do")
            val toDo = client.page(link(start, "/to-do"))
            assertParts(toDo, "None of the 49 open work items bears a state of the profile.")
            val labels = client.page(link(toDo, LABELS_PAGE))
            assertEquals("nextToStart" to "development", filled(labels, "To Do") to filled(labels, "Doing"))
            clicks++
            forms++
            client.form(LABELS_PAGE, sent(labels))
            val saved = client.page()
            assertTrue("<form action=\"/restart\" method=\"post\"" in saved, saved)
            clicks++
            forms++
            client.form("/restart", emptyList())
            assertEquals(Ending.RESTART, ending.await())
        }
        pages { client ->
            val toDo = client.page(link(client.page(LABELS_PAGE), "/to-do"))
            assertParts(toDo, "23 next to start", "12 development")
        }
        assertEquals(5 to 2, clicks to forms)
    }
}
