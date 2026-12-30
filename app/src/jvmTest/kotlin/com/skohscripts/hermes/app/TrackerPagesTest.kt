package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeResponse
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.at
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://git.example.net/api/v4"
private const val WEB = "https://git.example.net/example-group"
private const val DESK = "https://desk.example.net"

class TrackerPagesTest {
    private val folder = createTempDirectory("trackers-test")
    private val file: Path = folder.resolve("profile.json")
    private val keyring = MemoryKeyring()
    private val asked = mutableListOf<HttpRequestData>()
    private val gitLab = FakeGitLab(TEST_TOKEN).apply {
        for (project in listOf("example-group/app", "example-group/lib")) addProject(project, List(2) { WorkItem(it + 1L, "Item", WorkItemState.OPEN, webUrl = "") })
    }
    private val desk = FakeRedmine("desk-key").apply { addRequest(Request(1, "Request", "New", "Help desk")) }

    /** Whatever the address, the fakes answer: what was sent, and where, is in [asked]. */
    private fun client() = HttpClient(
        MockEngine { request ->
            asked += request
            val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
            val said = when {
                request.url.host == "desk.example.net" -> desk.handle(request.method.value, request.url.encodedPath, query, request.headers["X-Redmine-API-Key"])
                request.url.host == "git.example.net" -> gitLab.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"])
                else -> FakeResponse(404)
            }
            respond(said.body, HttpStatusCode.fromValue(said.status), headersOf(*said.headers.map { (name, value) -> name to listOf(value) }.toTypedArray()))
        },
    )

    /** A profile as HERMES 1.4.0 has it: one tracker of each kind. */
    private val named = """{"name": "team-1", "deliveryTracker": {"provider": "gitlab", "apiUrl": "$API", "project": "example-group/app"}, "forecast": {"sampleWeeks": 20},
        "requestTracker": {"provider": "redmine", "apiUrl": "$DESK", "followedFields": ["Sponsor"]}, "dependencies": {"blockedLabel": "blocked"}}"""

    /** The same once it lists a second tracker of work items. */
    private val listed = """{"name": "team-1", "product": {"trackers": [
        {"name": "app", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/app", "access": "write"},
        {"name": "lib", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/lib", "parts": ["links"], "context": {"dependencies": {"blockedLabel": "stuck"}}},
        {"name": "desk", "role": "requests", "provider": "redmine", "apiUrl": "$DESK", "context": {"followedFields": ["Sponsor"]}}]}, "forecast": {"sampleWeeks": 20}, "dependencies": {"blockedLabel": "blocked"}}"""

    private fun pages(content: String?, env: Map<String, String> = emptyMap(), here: TrackersHere = TrackersHere(client = { client() }), check: suspend (HttpClient) -> Unit) {
        val text = content ?: listed
        Files.writeString(file, text)
        testApplication {
            application { settingsPage(parseProduct(text), file.takeIf { content != null }, folder, env, keyring.takeIf { content != null }, Notice(), here = here) }
            check(createClient { followRedirects = false })
        }
    }

    private suspend fun HttpClient.page(path: String) = get(path).bodyAsText().replace(Regex(">\\s+<"), "><")
    private suspend fun HttpClient.send(path: String, fields: List<Pair<String, String>>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }
    private suspend fun HttpResponse.html() = bodyAsText().replace(Regex(">\\s+<"), "><")

    /** What the browser would send of the form of [html]: its fields as they are, with these [changes]; a `null` leaves one out, as a box that is not ticked. */
    private fun fieldsOf(html: String, vararg changes: Pair<String, String?>): List<Pair<String, String>> {
        val form = html.substringAfter("<form ").substringBefore("</form>")
        fun String.attribute(name: String) = Regex(" $name=\"([^\"]*)\"").find(this)?.groupValues?.get(1)?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&amp;", "&")
        val inputs = Regex("<input[^>]*>").findAll(form).map { it.value }.filter { "disabled=" !in it && ("type=\"checkbox\"" !in it || "checked=" in it) }.map { it.attribute("name")!! to (it.attribute("value") ?: if ("type=\"checkbox\"" in it) "on" else "") }
        val areas = Regex("<textarea[^>]*name=\"([^\"]*)\"[^>]*>([^<]*)</textarea>").findAll(form).map { it.groupValues[1] to it.groupValues[2].replace("&lt;", "<").replace("&gt;", ">") }
        val choices = Regex("<select[^>]*name=\"([^\"]*)\"[^>]*>(.*?)</select>").findAll(form).map { found -> found.groupValues[1] to Regex("<option[^>]*>").findAll(found.groupValues[2]).map { it.value }.let { all -> all.find { "selected=" in it } ?: all.first() }.attribute("value")!! }
        return (inputs + areas + choices).toList().filterNot { field -> changes.any { it.first == field.first } } + changes.mapNotNull { (name, value) -> value?.let { name to it } }
    }

    private fun assertParts(html: String, vararg parts: String) = html.replace("&quot;", "\"").let { shown -> parts.forEach { assertTrue(it in shown, "missing: $it\n$shown") } }
    private fun stored() = Json.parseToJsonElement(Files.readString(file)).jsonObject
    private fun trackers() = stored().getValue("product").jsonObject.getValue("trackers").jsonArray.map { it.jsonObject }
    private fun json(text: String) = Json.parseToJsonElement(text)
    private fun ticked(html: String, name: String = "parts") = Regex("<input [^>]*>").findAll(html).map { it.value }.filter { "name=\"$name\"" in it && "checked=" in it }.map { it.substringAfter("value=\"").substringBefore('"') }.toList()

    /** settings R19: the page starts with one card for each tracker, listed or named, with what HERMES does with it, whether it writes there, its token, its last reading, and the way to its page; then the way to add one. The paths of the files come last. */
    @Test
    fun startsWithTheTrackers() {
        keyring.secrets["team-1/delivery-tracker"] = TEST_TOKEN
        pages(named, here = TrackersHere(read = { "2026-12-30 10:00" })) { client ->
            val html = client.page("/settings")
            val cards = html.substringAfter("<h2 id=\"trackers\">Trackers</h2>").substringBefore("Add a tracker").split("<section class=\"card\">").drop(1)
            assertEquals(2, cards.size)
            assertParts(cards[0], "<h3>example-group/app</h3>", "GitLab · example-group/app · $API", "Used for: Work items, To do, ", "HERMES writes there", "token defined", "2026-12-30 10:00", "href=\"/settings/trackers/app\"")
            assertParts(cards[1], "<h3>Redmine</h3>", "Used for: Links<", "read only", "token missing", "href=\"/settings/trackers/redmine\"")
            assertFalse("2026-12-30" in cards[1])
            assertParts(html, "<a href=\"/settings/add-tracker\"")
            assertTrue(html.indexOf("Trackers</h2>") < html.indexOf("Secrets</h2>") && html.indexOf("Secrets</h2>") < html.indexOf("$file"), html)
        }
        pages(listed, here = TrackersHere(refused = { it.project.endsWith("lib") })) { client ->
            val html = client.page("/settings")
            assertParts(html, "<h3>app</h3>", "<h3>lib</h3>", "<h3>desk</h3>", "token refused")
            // A tracker that the file holds and that does not run yet.
            assertFalse("waits for the restart" in html)
            Files.writeString(file, listed.replace("example-group/lib", "example-group/other"))
            assertEquals(1, Regex("waits for the restart").findAll(client.page("/settings")).count())
            Files.writeString(file, listed.replace("\"requests\"", "\"other\""))
            val broken = client.page("/settings")
            assertParts(broken, "HERMES cannot read the trackers")
            assertFalse(ADD_TRACKER in broken, broken)
            assertEquals("/settings", client.get(ADD_TRACKER).headers[HttpHeaders.Location])
        }
        pages(named.replace(API, "https://gitlab.example.org/api/v4")) { client -> assertParts(client.page("/settings"), "This is an example") }
    }

    /** settings R14, R19: a demo offers no page of a tracker, and none of their addresses answers. */
    @Test
    fun offersNothingInADemo() = pages(null) { client ->
        assertFalse("add-tracker" in client.page("/settings"))
        for (path in listOf(ADD_TRACKER, trackerPage("app"), "${trackerPage("app")}/take-out")) {
            assertEquals(listOf(HttpStatusCode.NotFound, HttpStatusCode.NotFound), listOf(client.get(path).status, client.send(path, emptyList()).status), path)
        }
    }

    /** settings R20, R21, R24: the address of a project and a token are tested, which writes nothing and shows the token nowhere; the boxes are those of a tracker that is followed; "Add" lists both trackers, keeps the file before, and files each secret under its tracker, nothing typed twice. */
    @Test
    fun addsATracker() {
        keyring.secrets["team-1/delivery-tracker"] = "first-token"
        keyring.secrets["team-1/request-tracker"] = "desk-key"
        pages(named) { client ->
            val empty = client.page(ADD_TRACKER)
            assertParts(empty, "Web address of the project", "a personal access token with the scope", "your API access key", "value=\"test\"")
            assertFalse("Add this tracker" in empty)
            val tested = client.send(ADD_TRACKER, fieldsOf(empty, "v:address" to "$WEB/lib/-/issues?scope=all", "v:token" to TEST_TOKEN, "do" to "test"))
            assertEquals(HttpStatusCode.OK, tested.status)
            val html = tested.html()
            assertParts(html, "GitLab · API $API · project example-group/lib", "HERMES reads \"example-group / lib\". 2 work items. This token may write there.", "value=\"lib\"", "HERMES will call \"app\" the tracker that you have already")
            assertFalse(TEST_TOKEN in html)
            assertEquals(listOf("links") to listOf("yes"), ticked(html) to ticked(html, "dates"))
            assertEquals(emptyList(), ticked(html, "write"))
            assertEquals(named to 2, Files.readString(file) to keyring.secrets.size)
            assertEquals(0, gitLab.writeAttempts)

            // The other way to use it, then one box changed by hand.
            val work = client.send(ADD_TRACKER, fieldsOf(html, "do" to "work")).html()
            assertEquals(Part.entries.map { it.key } to listOf("yes"), ticked(work) to ticked(work, "write"))
            val follow = client.send(ADD_TRACKER, fieldsOf(work, "do" to "follow")).html()
            assertEquals(listOf("links"), ticked(follow))
            val added = client.send(ADD_TRACKER, fieldsOf(follow, "v:name" to "shared", "do" to "add") + ("parts" to "backlog"))
            assertEquals(HttpStatusCode.SeeOther to "/settings", added.status to added.headers[HttpHeaders.Location])
            assertParts(noticeOf(client.page("/settings")).orEmpty(), "\"shared\" is added. Restart HERMES to read it.")

            assertEquals(named, Files.readString(folder.resolve("profile.json.bak")))
            assertEquals(listOf("name", "product", "forecast", "dependencies"), stored().keys.toList())
            assertEquals(json("""{"sampleWeeks": 20}"""), stored()["forecast"])
            assertEquals(json("""{"name": "app", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/app", "access": "write"}"""), trackers()[0])
            assertEquals(json("""{"name": "redmine", "role": "requests", "provider": "redmine", "apiUrl": "$DESK", "context": {"followedFields": ["Sponsor"]}}"""), trackers()[1])
            assertEquals(json("""{"name": "shared", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/lib", "parts": ["backlog", "links"]}"""), trackers()[2])
            val secrets = keyring.secrets.filterKeys { !it.endsWith("/address") }
            assertEquals(mapOf("team-1/trackers/app" to "first-token", "team-1/trackers/shared" to TEST_TOKEN, "team-1/request-tracker" to "desk-key"), secrets)
            assertParts(client.page("/settings"), "<h3>shared</h3>", "waits for the restart")
        }
    }

    /** settings R20: what the test cannot read is said with what to do, and an address that names no project is refused at its field; without a token the variable to give it with is named. */
    @Test
    fun saysWhatTheTestFound() = pages(listed) { client ->
        val empty = client.page(ADD_TRACKER)
        suspend fun test(address: String, token: String = TEST_TOKEN) = client.send(ADD_TRACKER, fieldsOf(empty, "v:address" to address, "v:token" to token, "do" to "test"))
        for (wrong in listOf("", "lib", "$WEB/lib with a space", "https://me:secret@git.example.net/a/b")) assertEquals(HttpStatusCode.BadRequest, test(wrong).status, wrong)
        assertParts(test("lib").html(), "<a href=\"#v:address\">HERMES finds no project in this address.")
        assertParts(test("$WEB/other/-/issues").html(), "project example-group/other was not found (HTTP 404)", "HERMES cannot read this tracker.")
        assertParts(test("$WEB/other/-/issues", "wrong").html(), "(HTTP 401)")
        assertParts(test("$WEB/other/-/issues", "").html(), "start HERMES with the variable HERMES_TOKEN_OTHER.")
        gitLab.scope = "read_api"
        assertParts(test("$WEB/lib/-/issues").html(), "This token may only read.", "This project is already there, under the name \"lib\".")
        // The fields under the address say it too.
        val byHand = client.send(ADD_TRACKER, fieldsOf(empty, "v:provider" to "gitlab", "v:apiUrl" to API, "v:project" to "example-group/app", "v:token" to TEST_TOKEN, "do" to "test")).html()
        assertParts(byHand, "HERMES reads \"example-group / app\"")
        assertParts(client.send(ADD_TRACKER, fieldsOf(empty, "v:provider" to "gitlab", "v:apiUrl" to "git.example.net", "v:project" to "a/b", "do" to "test")).html(), "href=\"#v:apiUrl\"")
        assertParts(client.send(ADD_TRACKER, fieldsOf(empty, "v:provider" to "gitlab", "v:apiUrl" to API, "do" to "test")).html(), "href=\"#v:project\"")
        assertEquals(listed, Files.readString(file))
    }

    /** settings R17, R20: a token goes to the address that it was typed for only: neither where that address leads, nor to the next one typed in the same form. */
    @Test
    fun sendsATokenToItsAddressOnly() = pages(listed) { client ->
        gitLab.fault = Fault.Redirect("https://other.example.net/api/v4/projects/1")
        val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/new/-/issues", "v:token" to TEST_TOKEN, "do" to "test")).html()
        assertParts(html, "HERMES cannot read this tracker")
        assertEquals(setOf("git.example.net"), asked.map { it.url.host }.toSet())
        asked.clear()
        client.send(ADD_TRACKER, fieldsOf(html, "v:address" to "https://other.example.net/example-group/new/-/issues", "do" to "test"))
        assertTrue(asked.none { TEST_TOKEN in it.headers["PRIVATE-TOKEN"].orEmpty() }, "$asked")

        // The stored one is tried at its own address, and nowhere else.
        gitLab.fault = null
        keyring.secrets["team-1/trackers/lib"] = TEST_TOKEN
        keyring.secrets["team-1/trackers/lib/address"] = "$API (gitlab)"
        val page = client.page(trackerPage("lib"))
        assertParts(client.send(trackerPage("lib"), fieldsOf(page, "do" to "test")).html(), "HERMES reads \"example-group / lib\"")
        asked.clear()
        client.send(trackerPage("lib"), fieldsOf(page, "v:apiUrl" to "https://other.example.net/api/v4", "do" to "test"))
        assertTrue(asked.none { TEST_TOKEN in it.headers["PRIVATE-TOKEN"].orEmpty() }, "$asked")
        assertEquals(listed, Files.readString(file))
    }

    /** settings R21: the first tracker of a team ticks every use, one that HERMES may only read does not write, and a tracker of requests has the links, the history and the days ticked, or every use, and no writing. */
    @Test
    fun ticksTheUsualBoxes() {
        gitLab.scope = "read_api"
        pages(named.replace(API, "https://gitlab.example.org/api/v4")) { client ->
            val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/app/-/issues", "v:token" to TEST_TOKEN, "do" to "test")).html()
            assertEquals(Part.entries.map { it.key } to emptyList(), ticked(html) to ticked(html, "write"))
            assertEquals(HttpStatusCode.SeeOther, client.send(ADD_TRACKER, fieldsOf(html, "do" to "add")).status)
            // The example leaves its place.
            assertEquals(listOf("redmine", "app"), trackers().map { it.own("name") })
        }
        pages("""{"name": "team-1", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/app"}]}}""") { client ->
            val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$DESK/projects/help-desk/issues", "v:token" to "desk-key", "do" to "test")).html()
            assertParts(html, "HERMES reads \"Help desk\". 1 work item.", "value=\"help-desk\"", "The tracker does not say whether this token may write.")
            fun boxes(html: String) = listOf("parts", "history", "dates", "write").map { ticked(html, it) }
            assertEquals(listOf(listOf("links"), listOf("yes"), listOf("yes"), emptyList()), boxes(html))
            assertEquals(listOf(Part.entries.map { it.key }.sortedBy { it != "links" }, listOf("yes"), listOf("yes"), emptyList()), boxes(client.send(ADD_TRACKER, fieldsOf(html, "do" to "work")).html()))
            assertFalse("disabled=" in html.substringAfter("<main"), html)
            assertEquals(HttpStatusCode.SeeOther, client.send(ADD_TRACKER, fieldsOf(html, "do" to "add")).status)
            assertEquals(listOf("requests", "help-desk", "true"), listOf("role", "project", "history").map { trackers()[1].own(it) })
            assertEquals("desk-key", keyring.secrets["team-1/request-tracker"])
        }
    }

    /** settings R21, R22: what the list cannot hold is refused in the words of the page, each at its field, and nothing is written. */
    @Test
    fun refusesATracker() = pages(listed) { client ->
        val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/new/-/issues", "do" to "test")).html()
        suspend fun add(vararg changes: Pair<String, String?>) = client.send(ADD_TRACKER, fieldsOf(html, *changes, "do" to "add")).let { assertEquals(HttpStatusCode.BadRequest, it.status); it.html() }
        assertParts(add("v:name" to "app"), "href=\"#v:name\"", "The name \"app\" is taken")
        assertParts(add("v:name" to "Not A Name"), "The short name holds 1 to 16")
        assertParts(add("parts" to null), "href=\"#v:parts\"", "Tick one use at least.")
        val second = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "https://other.example.net/projects/more", "do" to "test")).html()
        assertParts(second, "HERMES reads one Redmine for now.")
        assertFalse("Add this tracker" in second)

        val page = client.page(trackerPage("app"))
        suspend fun save(change: Pair<String, String?>) = client.send(trackerPage("app"), fieldsOf(page, change, "do" to "save")).let { assertEquals(HttpStatusCode.BadRequest, it.status, "$change"); it.html() }
        assertParts(save("v:project" to "example-group/lib"), "This project is already there, under the name \"lib\".")
        assertParts(save("v:address" to "https://github.com/example-org/site"), "This address is one of GitHub, and this tracker is one of GitLab.")
        assertParts(save("v:apiUrl" to "nowhere"), "href=\"#v:apiUrl\"")
        assertParts(save("v:refreshAfterHours" to "often"), "href=\"#v:refreshAfterHours\"")
        assertParts(save("v:weightUnit" to "tonnes"), "href=\"#v:weightUnit\"")
        val markers = arrayOf("v:requestTracker.steeringSection.markers.start" to "<!-- a -->", "v:requestTracker.steeringSection.markers.end" to "<!-- b -->")
        assertParts(client.send(trackerPage("desk"), fieldsOf(client.page(trackerPage("desk")), *markers, "do" to "save")).html(), "href=\"#v:access\"", "tick \"HERMES may write there\"")
        assertParts(client.send(trackerPage("desk"), fieldsOf(client.page(trackerPage("desk")), "do" to "save") + ("parts" to "queues")).html(), "href=\"#v:parts\"", "These uses need all the requests of the project")
        assertEquals(listed, Files.readString(file))

        assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("lib"), fieldsOf(client.page(trackerPage("lib")), "parts" to "backlog", "do" to "save")).status)
        assertParts(client.send(trackerPage("app"), fieldsOf(client.page(trackerPage("app")), "parts" to "backlog", "do" to "save")).html(), "The requests need a tracker of work items that takes part in the links")
    }

    /** settings R22: the page of a tracker changes its name, its uses, its access and its own conventions, and nothing else; its secret follows its name; a field left blank does as the product, whose value stands beside, and a page saved as it was leaves the file word for word. */
    @Test
    fun changesATracker() {
        keyring.secrets["team-1/trackers/lib"] = "lib-token"
        pages(listed) { client ->
            val page = client.page(trackerPage("lib"))
            assertParts(page, "<h1>Tracker lib</h1>", "GitLab · API $API · project example-group/lib", "As the product: blocked", "value=\"stuck\"", "Take this tracker out", "Leave it blank to change nothing.")
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("lib"), fieldsOf(page, "do" to "save")).status)
            assertEquals("Nothing was changed." to listed, noticeOf(client.page("/settings")) to Files.readString(file))

            val changes = arrayOf("v:name" to "library", "v:dependencies.blockedLabel" to "", "none:dependencies.workflowStates" to "on", "v:refreshAfterHours" to "6", "write" to "yes", "dates" to null, "do" to "save")
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("lib"), fieldsOf(page, *changes) + ("parts" to "backlog")).status)
            assertEquals(
                json("""{"name": "library", "provider": "gitlab", "apiUrl": "$API", "project": "example-group/lib", "parts": ["backlog", "links"], "context": {"dependencies": {"workflowStates": []}}, "refreshAfterHours": 6, "dates": false, "access": "write"}"""),
                trackers()[1],
            )
            val before = json(listed).jsonObject
            assertEquals(JsonObject(before - "product"), JsonObject(stored() - "product"))
            assertEquals(listOf("app", "library", "desk"), trackers().map { it.own("name") })
            assertEquals("lib-token" to null, keyring.secrets["team-1/trackers/library"] to keyring.secrets["team-1/trackers/lib"])
            assertEquals(listOf(HttpStatusCode.NotFound, HttpStatusCode.OK), listOf("lib", "library").map { client.get(trackerPage(it)).status })

            // A token typed there is stored for this tracker.
            client.send(trackerPage("library"), fieldsOf(client.page(trackerPage("library")), "v:token" to "new-token", "do" to "save"))
            assertEquals("new-token", keyring.secrets["team-1/trackers/library"])
        }
    }

    /** settings R22: the request tracker of a profile of one tracker gets its project from the web address pasted, keeps the address as the file writes it, and its key where it was. */
    @Test
    fun givesARequestTrackerItsProject() {
        val env = mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "HERMES_REQUEST_TRACKER_KEY" to "desk-key")
        pages(named.replace("\"$DESK\"", "\"$DESK/\""), env) { client ->
            val page = client.page(trackerPage("redmine"))
            assertParts(page, "HERMES does not know the project yet", "project not known yet", "requestTracker.followedFields", "Today HERMES reads it in the variable HERMES_REQUEST_TRACKER_KEY.", "your work items are named \"app#12\" instead of \"#12\"")
            assertParts(client.send(trackerPage("redmine"), fieldsOf(page, "v:address" to "$DESK/projects/help-desk/issues", "do" to "test")).html(), "HERMES reads \"Help desk\"")
            assertParts(client.send(trackerPage("redmine"), fieldsOf(page, "history" to "yes", "do" to "save")).html(), "href=\"#v:project\"")
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("redmine"), fieldsOf(page, "v:address" to "$DESK/projects/help-desk/issues", "history" to "yes", "do" to "save")).status)
            assertEquals(listOf("$DESK/", "help-desk", "true", null), listOf("apiUrl", "project", "history", "dates").map { trackers()[1].own(it) })
            assertEquals(json("""["Sponsor"]"""), trackers()[1].at("context.followedFields"))
            // One tracker of work items: the variables keep their names.
            assertFalse("rename the variable" in client.page("/settings"))
            assertEquals(named.replace("\"$DESK\"", "\"$DESK/\""), Files.readString(folder.resolve("profile.json.bak")))
        }
    }

    /** settings R19, R22: a tracker of requests that is read whole has on its card its history, its chances and its last reading, and on its page what these give and what HERMES writes there, the age of a refresh and the conventions of a tracker of work items beside its own; without its history, what serves it only is refused at its field, once emptied it goes. */
    @Test
    fun changesAFollowedTracker() {
        val whole = listed.replace(""""apiUrl": "$DESK", "context"""", """"apiUrl": "$DESK", "project": "help-desk", "history": true, "context"""")
        pages(whole, here = TrackersHere(reading = { "200 of 5,000 read" })) { client ->
            val card = client.page("/settings").substringAfter("<h3>desk</h3>").substringBefore("</section>")
            assertParts(card, "Used for: Links, History, Chances to be closed", "200 of 5,000 read")
            assertFalse("waits for the restart" in card, card)

            val page = client.page(trackerPage("desk"))
            assertParts(page, "v:requestTracker.followedFields", "v:refreshAfterHours", "v:dependencies.workflowStates", "As the product: blocked", "v:notDelivered")
            assertFalse("instead of" in page, page)
            // Of a request, HERMES gives a chance and no end, and it writes its links beside the steering section.
            assertParts(page, "the chance of each open request to be closed within 6 months", "The links that you confirm, as a relation or a line in the description of the request, and the steering section")
            assertFalse("End dates" in page || "will probably end" in page, page)
            // An address of the product is that of another tracker.
            assertFalse("As the product: http" in page, page)
            // Its labels are its own: it has their page as the others do (label-words R8).
            assertParts(page, "href=\"/settings/labels?tracker=desk\"")
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("desk"), fieldsOf(page, "v:refreshAfterHours" to "6", "v:notDelivered" to "status:Rejected", "do" to "save") + ("parts" to "queues")).status)
            assertEquals(json("""{"followedFields": ["Sponsor"], "notDelivered": ["status:Rejected"]}"""), trackers()[2]["context"])
            assertEquals("6" to json("""["queues", "links"]"""), trackers()[2].own("refreshAfterHours") to trackers()[2]["parts"])

            val changed = client.page(trackerPage("desk"))
            val alone = arrayOf("history" to null, "parts" to "links", "do" to "save")
            assertParts(client.send(trackerPage("desk"), fieldsOf(changed, *alone)).also { assertEquals(HttpStatusCode.BadRequest, it.status) }.html(), "href=\"#v:notDelivered\"", "id=\"v:notDelivered\"", "This convention serves the history of the requests")
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("desk"), fieldsOf(changed, *alone, "v:notDelivered" to "")).status)
            assertEquals(json("""{"name": "desk", "role": "requests", "provider": "redmine", "apiUrl": "$DESK", "project": "help-desk", "context": {"followedFields": ["Sponsor"]}}"""), trackers()[2])
        }
        // Read whole and out of the links, it needs no tracker of work items in them (product R77).
        pages(whole.replace("\"history\": true", "\"history\": true, \"parts\": [\"queues\"]").replace("\"access\": \"write\"", "\"parts\": [\"backlog\"]")) { client ->
            assertEquals(HttpStatusCode.SeeOther, client.send(trackerPage("lib"), fieldsOf(client.page(trackerPage("lib")), "parts" to "backlog", "do" to "save")).status)
        }
    }

    /** settings R20: a project of more work items than its connector reads is said so, and one of Redmine of more requests than were measured gets another sentence, since its reading has no bound. */
    @Test
    fun saysTheProjectsThatAreTooBig() {
        val many = HttpClient(MockEngine { request ->
            val body = when {
                request.url.host == "desk.example.net" -> if ("issues" in request.url.encodedPath) """{"issues": [], "total_count": 5000001}""" else """{"project": {"name": "Help desk"}}"""
                "issues_statistics" in request.url.encodedPath -> """{"statistics": {"counts": {"all": 10001}}}"""
                else -> """{"name_with_namespace": "example-group / app"}"""
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        pages(named, here = TrackersHere(client = { many })) { client ->
            suspend fun said(name: String, address: String) = client.send(trackerPage(name), fieldsOf(client.page(trackerPage(name)), "v:address" to address, "v:token" to "a-token", "do" to "test")).html()
            assertParts(said("app", "$WEB/app/-/issues"), "10,001 work items.", "HERMES reads 10,000 work items at most in a project of GitLab or GitHub: it cannot read this one.")
            assertEquals(null, beyondMemory(50_000, memory = 1_020L shl 20))
            assertEquals(
                "With the memory that it has here, 1.0 GB, HERMES holds about 50,000 requests on its lists, and twice as many that are only followed: \"Links\", \"History\" and \"Chances to be closed\". " +
                    "With more, pages fail. To give it 2 GB, start it with the variable JAVA_TOOL_OPTIONS=-Xmx2g.",
                beyondMemory(50_001, memory = 1L shl 30),
            )
            assertParts(said("redmine", "$DESK/projects/help-desk"), "5,000,001 work items.", "HERMES holds about ", " requests on its lists, and twice as many that are only followed")
        }
    }

    /** settings R24: a token that a variable gives is read in another one once there are two trackers: the page says which before "Add", and "Settings" after; the other way round too. */
    @Test
    fun namesTheVariables() = pages(named, mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "first-token")) { client ->
        val said = "HERMES will read in HERMES_TOKEN_APP the token that the variable HERMES_DELIVERY_TRACKER_TOKEN gives today: quit HERMES, rename the variable, then start HERMES again. WALL-E keeps its own variable."
        val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/lib/-/issues", "v:token" to TEST_TOKEN, "do" to "test")).html()
        assertParts(html, said)
        client.send(ADD_TRACKER, fieldsOf(html, "do" to "add"))
        assertParts(noticeOf(client.page("/settings")).orEmpty(), said)
        assertFalse("first-token" in keyring.secrets.values)
    }

    /** settings R24: a secret that the keyring holds for another address does not follow the conversion to a tracker that is not its own. */
    @Test
    fun carriesNoSecretToAnotherAddress() {
        keyring.secrets += mapOf("team-1/delivery-tracker" to "first-token", "team-1/delivery-tracker/address" to "https://former.example.net/api/v4 (gitlab)")
        pages(named) { client ->
            val html = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/lib/-/issues", "v:token" to TEST_TOKEN, "do" to "test")).html()
            client.send(ADD_TRACKER, fieldsOf(html, "do" to "add"))
            // It keeps the address that it was given for, which no request goes to.
            assertEquals("https://former.example.net/api/v4 (gitlab)", keyring.secrets["team-1/trackers/app/address"])
            assertParts(client.page("/settings"), "token of another address")
        }
    }

    /** settings R23: taking a tracker out is confirmed on a page that says what stops and what stays; the token of this one is forgotten, that of the last one left goes back to its first place, and the only tracker of work items cannot be taken out. */
    @Test
    fun takesATrackerOut() {
        keyring.secrets += mapOf("team-1/trackers/app" to "app-token", "team-1/trackers/lib" to "lib-token", "team-1/request-tracker" to "desk-key")
        pages(listed, mapOf("HERMES_TOKEN_APP" to "app-token")) { client ->
            val page = client.page("${trackerPage("lib")}/take-out")
            assertParts(page, "<h1>Take lib out?</h1>", "forgets its token", "your links and the history stay on this computer", "HERMES will read in HERMES_DELIVERY_TRACKER_TOKEN the token", "Keep it")
            assertEquals(listed, Files.readString(file))
            assertEquals(HttpStatusCode.SeeOther, client.send("${trackerPage("lib")}/take-out", fieldsOf(page)).status)
            assertParts(noticeOf(client.page("/settings")).orEmpty(), "\"lib\" is taken out.")
            assertEquals(listOf("app", "desk"), trackers().map { it.own("name") })
            assertEquals(mapOf("team-1/delivery-tracker" to "app-token", "team-1/request-tracker" to "desk-key"), keyring.secrets.filterKeys { !it.endsWith("/address") })

            assertParts(client.page(trackerPage("app")), "this one cannot be taken out until you add another")
            assertEquals(trackerPage("app"), client.get("${trackerPage("app")}/take-out").headers[HttpHeaders.Location])
            client.send("${trackerPage("app")}/take-out", emptyList())
            assertEquals(2, trackers().size)
            client.send("${trackerPage("desk")}/take-out", fieldsOf(client.page("${trackerPage("desk")}/take-out")))
            assertEquals(listOf("app") to null, trackers().map { it.own("name") } to keyring.secrets["team-1/request-tracker"])
        }
        // The requests need the links of one tracker at least.
        pages(listed.replace("\"access\": \"write\"", "\"parts\": [\"backlog\"]")) { client ->
            assertParts(client.send("${trackerPage("lib")}/take-out", fieldsOf(client.page("${trackerPage("lib")}/take-out"))).html(), "The requests need a tracker of work items")
            assertEquals(3, trackers().size)
        }
    }

    /** settings R25: a page shown before the file changed answers 409, writes nothing and forgets nothing, whatever changed it; pressed again, it is the page of the file as it is now. A form of another site is refused. */
    @Test
    fun writesOverNoOtherChange() {
        keyring.secrets["team-1/trackers/lib"] = "lib-token"
        pages(listed) { client ->
            val add = client.send(ADD_TRACKER, fieldsOf(client.page(ADD_TRACKER), "v:address" to "$WEB/new/-/issues", "v:token" to "new-token", "do" to "test")).html()
            val forms = listOf(
                ADD_TRACKER to fieldsOf(add, "do" to "add"), trackerPage("lib") to fieldsOf(client.page(trackerPage("lib")), "v:token" to "other", "do" to "save"),
                "${trackerPage("lib")}/take-out" to fieldsOf(client.page("${trackerPage("lib")}/take-out")),
            )
            for ((path, fields) in forms) assertEquals(HttpStatusCode.Forbidden, client.send(path, fields, origin = "https://elsewhere.example.org").status, path)
            assertEquals(listed, Files.readString(file))
            val changed = listed.replace("\"sampleWeeks\": 20", "\"sampleWeeks\": 30")
            Files.writeString(file, changed)
            for ((path, fields) in forms) {
                val answer = client.send(path, fields)
                assertEquals(HttpStatusCode.Conflict, answer.status, path)
                assertParts(answer.html(), "The settings changed since this page was shown")
            }
            assertEquals(changed, Files.readString(file))
            assertEquals(mapOf("team-1/trackers/lib" to "lib-token"), keyring.secrets)
            assertEquals(HttpStatusCode.SeeOther, client.send(ADD_TRACKER, fieldsOf(client.send(ADD_TRACKER, forms[0].second).html(), "do" to "add")).status)
            assertEquals("new-token", keyring.secrets["team-1/trackers/new"])
        }
    }

    private fun JsonObject.own(key: String) = (this[key] as? JsonPrimitive)?.content
}
