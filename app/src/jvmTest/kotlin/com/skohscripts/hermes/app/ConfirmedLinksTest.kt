package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.storage.LocalStore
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
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.content.TextContent
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val GITLAB = "https://gitlab.example.org"
private const val OTHER_GITLAB = "https://git.example.net"
private const val GITHUB_API = "https://api.github.com"
private const val TITLE = "Keep the form when the session ends"
private const val TEXT = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."
private const val NO_PLACE = "a choice that says no place is kept by HERMES alone, and writes nothing"
private const val TAKES_BACK = "“Answers given”, below, takes it back."

/** What a person confirms between two work items, written in synthetic trackers only: lib#7 and app#12, one work, and site#3. */
class ConfirmedLinksTest {
    private val opened = mutableListOf<LocalStore>()

    @AfterTest
    fun close() = opened.forEach { it.close() }

    /** A tracker of a product: its server, whether HERMES writes to it and whether its dry run is on. */
    private class Tracker(val name: String, val server: String = GITLAB, val access: String = "write", val dry: Boolean = false) {
        val gitHub = server == GITHUB_API
        val api = if (gitHub) server else "$server/api/v4"
        val project = "group/$name"
        fun at(number: Long) = if (gitHub) "https://github.com/$project/issues/$number" else "$server/$project/-/issues/$number"
        val json get() = """{"name": "$name", "provider": "${if (gitHub) "github" else "gitlab"}", "apiUrl": "$api", "project": "$project", "access": "$access"}"""
    }

    /** A product of those [trackers], over synthetic servers of its own; [conventions] changes what the profile says of the blockers. */
    private inner class World(vararg val trackers: Tracker, conventions: (JsonObject) -> JsonObject = { it }) {
        val store = LocalStore.open(createTempDirectory("links").resolve("local.db")).also { opened += it }
        val notice = Notice()
        val gitLabs = trackers.filter { !it.gitHub }.map { it.server }.distinct().associateWith { FakeGitLab("token") }
        val gitHub = FakeGitHub("token")
        val today: LocalDate = LocalDate.parse("2026-03-18")

        /** The HTTP answer that a request gets in place of that of its server, or `null`. */
        var refuses: (HttpRequestData) -> Int? = { null }

        /** Whether the answer to a request is lost, once its server did what it asks. */
        var loses: (HttpRequestData) -> Boolean = { false }

        private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        private val product = parseProduct(
            "${JsonObject(example - "deliveryTracker" - "requestTracker" + ("dependencies" to conventions(JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))) +
                ("product" to Json.parseToJsonElement("""{"trackers": ${trackers.map { it.json }}}""")))}",
        )
        val reached = reach(product, trackers.map { LiveSecret("token") }, product.trackers.mapIndexed { index, one -> DryRun(store, one.deliveryTracker, byDefault = trackers[index].dry) }, Stores(store, null, emptyList())) { api ->
            HttpClient(MockEngine { request ->
                val refusal = refuses(request)
                val body = (request.body as? TextContent)?.text
                val gitLab = gitLabs[api.removeSuffix("/api/v4")]
                val answer = when {
                    refusal != null -> null
                    gitLab == null -> gitHub.handle(request.method.value, request.url.encodedPath, request.headers["Authorization"], body)
                    else -> gitLab.handle(request.method.value, request.url.encodedPath, request.url.parameters.names().associateWith { request.url.parameters[it]!! }, request.headers["PRIVATE-TOKEN"], body)
                }
                if (loses(request)) throw IOException("Connection reset")
                respond(answer?.body ?: "{}", HttpStatusCode.fromValue(refusal ?: answer!!.status), Headers.build { answer?.headers?.forEach { (name, value) -> append(name, value) } })
            })
        }

        fun of(name: String) = trackers.first { it.name == name }
        private fun id(name: String) = trackers.indexOfFirst { it.name == name } + 1L

        /** Puts those work items in the tracker of that name and in the cache. */
        fun hold(name: String, vararg items: Triple<Long, String, String>, day: Int = 1) {
            val of = of(name)
            val all = items.map { (number, title, text) -> WorkItem(number, title, WorkItemState.OPEN, of.at(number), text, createdAt = "2026-03-0${day}T08:00:00Z", projectId = id(name)) }
            if (of.gitHub) gitHub.addRepository(of.project, id(name), all) else gitLabs.getValue(of.server).addProject(of.project, all, emptyList())
            store.replaceProjectCache(of.api, of.project, all, emptyList())
            store.saveSetting(of.api, of.project, "links.failure", "")
        }

        /** lib#7 and app#12 are the same work, and so is site#3 when it is held with that [text][site]; [app] is the description of app#12. */
        fun holdTheWork(app: String = TEXT, site: String = "") {
            hold("lib", Triple(7, TITLE, "$TEXT Seen in lib."), Triple(8, "Draw the stations on a map", "Each station has its colour and its name."))
            hold("app", Triple(11, "Print the timesheet of the month", "The accountant prints it on the last day."), Triple(12, TITLE, app), day = 2)
            if (trackers.any { it.name == "site" }) hold("site", Triple(3, if (site.isEmpty()) "Send the invoices by post" else TITLE, site.ifEmpty { "An envelope for each customer." }), day = 3)
        }

        fun text(name: String, number: Long): String = of(name).let { if (it.gitHub) gitHub.workItem(GitHubIssue(it.project, number)) else gitLabs.getValue(it.server).workItem(it.project, number) }.description

        /** The native links of a work item, "IS_BLOCKED_BY lib#7". */
        fun links(name: String, number: Long): List<String> = of(name).let { one ->
            if (one.gitHub) gitHub.links(GitHubIssue(one.project, number)).map { (type, other) -> "$type ${other.project.removePrefix("group/")}#${other.number}" }
            else gitLabs.getValue(one.server).links(one.project, number).map { "${it.type} ${trackers.getOrNull(it.projectId!!.toInt() - 1)?.name}#${it.number}" }
        }

        /** Links two work items of one GitLab, as a person does there. */
        fun link(from: String, number: Long, type: LinkType, to: String, target: Long) =
            gitLabs.getValue(of(from).server).addLink(of(from).project, number, Link(900, target, id(to), type))

        /** Every write that a server received, by its method and its path. */
        fun writes() = gitLabs.values.flatMap { it.writes }.plus(gitHub.writes).map { "${it.method} ${it.path.substringAfter("/projects/").replace("%2F", "/")}" }

        fun say(one: String, said: Said, other: String) {
            fun address(ref: ItemRef) = of(ref.tracker!!).let { ItemAddress(it.api, it.project, ref.number) }
            store.answerProposals(listOf(AnsweredPair(address(ItemRef.parse(one)!!), address(ItemRef.parse(other)!!), said, "2026-03-17")))
        }

        fun answers() = store.answersOf(reached.map { it.profile }).map { "${it.one} ${it.said} ${it.other}" }

        fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
            application {
                val insights = Insights(reached, store) { today }
                backlogPage(reached, store, notice) { today }
                backlogEdit(reached, store, notice, {})
                toDoPage(reached, store, notice, insights = insights) { today }
                refreshRoute(reached, store, notice, {})
                productPage(reached, store, notice, insights) { today }
                val first = reached.linked
                syncPage(reached, store, notice, LinkSync(first.profile, store, first.dryRun, null, {}, first.tracker, Journal(store, first.profile), tracking = first::tracking), {})
            }
            check(createClient { followRedirects = false })
        }
    }

    private suspend fun HttpClient.answer(vararg fields: Pair<String, String>): HttpResponse = post("/product/same-work") {
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    /** What a browser sends to confirm [what] the first of the [items] is for the other, or that they are the same work, from the [html] of a page that may be old: the places that it showed too. */
    private fun fields(html: String, what: String, vararg items: String): Array<Pair<String, String>> {
        val form = html.split("<form ").firstOrNull { form -> items.all { "name=\"item\" value=\"$it\"" in form } && "<select" in form }
        val chosen = form?.let { Regex("<option value=\"($what(?: [a-z]+)?)\"").find(it) }?.groupValues?.get(1) ?: what
        val places = Regex("name=\"place\" value=\"([^\"]*)\"").findAll(html).map { "place" to it.groupValues[1] }
        return arrayOf(*items.map { "item" to it }.toTypedArray(), "answer" to "confirm", "as" to chosen, *places.toList().toTypedArray())
    }

    /** Confirms what lib#7 is for app#12, on the page that shows them, and answers what the notice says. */
    private suspend fun HttpClient.confirm(what: String, vararg items: String = arrayOf("lib#7", "app#12"), by: String = ""): String {
        val html = page(if (by == "hand") "/product/closest?item=${items[0]}&with=${items[1]}".replace("#", "%23") else "/product")
        answer(*fields(html, what, *items), "by" to by)
        return said()
    }

    /** Clicks on a button of an answer given. */
    private suspend fun HttpClient.click(button: String, vararg items: String = arrayOf("lib#7", "app#12")): String {
        answer(*items.map { "item" to it }.toTypedArray(), "answer" to button)
        return said()
    }

    private suspend fun HttpClient.page(path: String = "/product") = get(path).bodyAsText()
    private suspend fun HttpClient.said() = noticeOf(page())!!.replace(" $TAKES_BACK", "")
    private fun options(html: String) = Regex("<option value=\"[a-z -]+\"[^>]*>(.*?)</option>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { visible(it.groupValues[1]) }.toList()

    /** The lines of "Answers given", from what was said on. */
    private suspend fun HttpClient.given() = page().substringAfter("id=\"same-work-answers\"", "").substringBefore("</ul>").split("<li>").drop(1).map { visible(it) }

    private val app = Tracker("app")
    private val lib = Tracker("lib")

    /**
     * product R24: in one GitLab, each choice says where it is written, then each answer is, once, from the blocked one or the first one, no description being touched;
     * "Answers given" says so after a refresh too; a synchronisation and the form of the work item leave the link alone, and add neither a second one nor a row.
     */
    @Test
    fun writesTheAnswerInTheTrackers() {
        for ((what, link, back) in listOf(
            Triple("same", "RELATES_TO", "RELATES_TO"), Triple("related", "RELATES_TO", "RELATES_TO"), Triple("blocks", "BLOCKS", "IS_BLOCKED_BY"), Triple("blocked", "IS_BLOCKED_BY", "BLOCKS"),
        )) with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                assertEquals(
                    listOf(
                        "the same work: written in lib, app", "lib#7 moved to app#12", "app#12 moved to lib#7", "related: written in lib, app",
                        "lib#7 blocks app#12: written in lib, app", "app#12 blocks lib#7: written in app, lib",
                    ), options(client.page()),
                )
                assertTrue("written in app, lib Confirm" in visible(client.page()) && NO_PLACE in visible(client.page()), visible(client.page()))
                assertEquals(emptyList(), writes())
                val names = if (what == "blocked") "app, lib" else "lib, app"
                assertEquals("lib#7, app#12: answer kept, written in $names.", client.confirm(what))
                fun written() = links("lib", 7) to links("app", 12)
                val expected = listOf("$link app#12") to listOf("$back lib#7")
                assertEquals(expected, written(), what)
                assertEquals(listOf(if (what == "blocks") "POST group/app/issues/12/links" else "POST group/lib/issues/7/links"), writes())
                assertTrue(" · 2026-03-18 · written in $names Take back" in client.given().single(), "${client.given()}")
                client.post("/refresh")
                assertTrue(" · written in $names Take back" in client.given().single(), what)
                val list = visible(client.page("/work-items"))
                assertEquals(what == "related", "Mentioned with" in list, what)
                assertEquals(what == "same", "Same work as" in list, what)

                val texts = text("lib", 7) to text("app", 12)
                client.post("/sync")
                client.post("/work-items/app/12") {
                    setBody(FormDataContent(Parameters.build { append("manageBlockers", "1"); append("addBlockers", "11") }))
                }
                assertEquals(expected.first to expected.second + "IS_BLOCKED_BY app#11", written(), what)
                assertFalse("lib" in text("app", 12).removePrefix(texts.second), text("app", 12))
                assertEquals(texts.first, text("lib", 7), what)
            }
        }
    }

    /** product R24: of three work items said to be the same, the line above the button and the notice name each pair that is written. */
    @Test
    fun writesEachPairOfAGroup() = with(World(app, lib, Tracker("site", GITHUB_API))) {
        holdTheWork(site = TEXT)
        pages { client ->
            assertTrue("lib#7, app#12: written in lib, app; the other pairs are known to HERMES only The same work" in visible(client.page()), visible(client.page()))
            assertEquals(
                "lib#7, app#12, site#3: answer kept, lib#7, app#12: written in lib, app; lib#7, site#3: known to HERMES only; app#12, site#3: known to HERMES only.",
                client.confirm("same", "lib#7", "app#12", "site#3"),
            )
            assertEquals(listOf("POST group/lib/issues/7/links"), writes())
        }
    }

    /**
     * product R24, R73: between two addresses, two providers, or when the one that blocks is only read, a blocker is one line of the description of the blocked one, whose whole text
     * is otherwise the same, whatever its line ends; the cache has it at once, a synchronisation makes one row of it, and the form of the work item keeps that row.
     */
    @Test
    fun writesTheLineInTheDescription() {
        val ours = "Goal  \r\n\r\n## Blocked by\r\n\r\n- group/tool#4\r\n\r\n## Notes\r\n\r\n```\r\n#1\r\n```\r\n"
        for ((blocker, blocked) in listOf(Tracker("lib", OTHER_GITLAB) to app, Tracker("lib", GITHUB_API) to app, lib to Tracker("app", GITHUB_API), Tracker("lib", access = "read") to app)) with(World(blocked, blocker)) {
            val case = "${blocker.api} ${blocker.access}, ${blocked.api}"
            holdTheWork(app = "$TEXT\r\n\r\n$ours")
            pages { client ->
                val choices = options(client.page())
                assertTrue("lib#7 blocks app#12: written in app#12" in choices && "the same work" in choices, "$case $choices")
                assertEquals("lib#7, app#12: answer kept, written in the description of app#12.", client.confirm("blocks"), case)
                assertEquals("$TEXT\r\n\r\n" + ours.replace("- group/tool#4", "- [group/lib#7](${blocker.at(7)})\r\n- group/tool#4"), text("app", 12), case)
                assertEquals(1, writes().size, "${writes()}")
                assertEquals(emptyList(), links("app", 12), case)
                assertTrue(" · written in the description of app#12 Take back" in client.given().single(), "${client.given()}")
                assertTrue("blocked by lib#7" in visible(client.page("/to-do")), case)
                client.post("/refresh")
                val row = "| [group/lib#7](${blocker.at(7)}) | Tracker | - | open | **blocking** |"
                fun ofLib() = text("app", 12).lines().filter { "group/lib" in it }
                client.post("/sync")
                assertEquals(listOf(row), ofLib(), "$case ${text("app", 12)}")
                client.post("/work-items/app/12") {
                    setBody(FormDataContent(Parameters.build { append("manageBlockers", "1"); append("addBlockers", "11") }))
                }
                assertTrue("\n| #11 | Tracker |" in text("app", 12).replace("\r", ""), text("app", 12))
                assertEquals(listOf(row), ofLib(), "$case ${text("app", 12)}")
                assertTrue(" · written in the description of app#12 Take back" in client.given().single(), "${client.given()}")
            }
        }
    }

    /** product R24: nothing is written of a move, of a block in a tracker that is only read or whose profile names no section, nor of one work in two trackers that no native link joins; the page says so before and after. */
    @Test
    fun staysInHermes() {
        fun check(world: World, what: String) = with(world) {
            holdTheWork()
            pages { client ->
                val before = text("app", 12)
                val index = listOf("same", "moved", "moved-back", "related", "blocks", "blocked").indexOf(what)
                assertTrue(": " !in options(client.page())[index] && NO_PLACE in visible(client.page()), what)
                assertEquals("lib#7, app#12: answer kept, known to HERMES only.", client.confirm(what))
                assertTrue(client.given().single().endsWith(" · 2026-03-18 · known to HERMES only Take back"), "${client.given()}")
                assertEquals("failed: lib#7, app#12: this link can no longer be written there.", client.click("tracker"))
                assertEquals(before to emptyList(), text("app", 12) to writes(), what)
            }
        }
        check(World(app, lib), "moved")
        check(World(Tracker("app", access = "read"), lib), "blocks")
        check(World(Tracker("app", access = "read"), Tracker("lib", access = "read")), "related")
        check(World(app, Tracker("lib", GITHUB_API)), "same")
        check(World(app, lib) { JsonObject(it - "headings") }, "blocks")
    }

    /** product R24: between two repositories of GitHub, a block is a link of both, asked from the blocked one; what relates two issues is a line in the description of the one that the person chooses. */
    @Test
    fun writesBetweenTwoRepositories() = with(World(Tracker("app", GITHUB_API), Tracker("lib", GITHUB_API))) {
        holdTheWork()
        pages { client ->
            assertEquals(listOf("app#12", "lib#7").map { "related: written in $it" }, options(client.page()).filter { it.startsWith("related") })
            assertEquals("lib#7, app#12: answer kept, written in lib, app.", client.confirm("blocks"))
            assertEquals(listOf("BLOCKS app#12") to listOf("IS_BLOCKED_BY lib#7"), links("lib", 7) to links("app", 12))
            assertEquals(listOf("POST /repos/group/app/issues/12/dependencies/blocked_by"), writes())
            client.post("/refresh")
            assertTrue("written in lib, app Take back" in client.given().single())
            assertEquals("lib#7, app#12: already written in lib, app.", client.click("tracker"))
            assertEquals(1, writes().size)
        }
    }

    /** product R24: a blocker of the same number in the tracker of the blocked one is another work item, for a GitLab and for a GitHub: the link is sent, and both are there. */
    @Test
    fun tellsTwoWorkItemsOfOneNumber() {
        for (server in listOf(GITLAB, GITHUB_API)) with(World(Tracker("app", server), Tracker("lib", server))) {
            hold("lib", Triple(7, TITLE, "$TEXT Seen in lib."))
            hold("app", Triple(7, "Print the timesheet of the month", "The accountant prints it on the last day."), Triple(12, TITLE, TEXT), day = 2)
            pages { client ->
                reached.first { it.name == "app" }.tracker.addLink(12, 7, LinkType.IS_BLOCKED_BY)
                assertEquals("lib#7, app#12: answer kept, written in lib, app.", client.confirm("blocks"), server)
                assertEquals(listOf("IS_BLOCKED_BY app#7", "IS_BLOCKED_BY lib#7"), links("app", 12).sorted(), server)
                assertEquals("lib#7, app#12: already written in lib, app.", client.click("tracker"), server)
            }
        }
    }

    /** product R24: a link that is there already, native or in the description, is not sent again and is no error; one of another kind, or the other way, stops the write; two clicks at once write once. */
    @Test
    fun writesOnce() {
        with(World(app, lib)) {
            holdTheWork()
            link("app", 12, LinkType.IS_BLOCKED_BY, "lib", 7)
            pages { client ->
                assertEquals("lib#7, app#12: answer kept, already written in lib, app.", client.confirm("blocks"))
                assertTrue("written in lib, app Take back" in client.given().single())
            }
            assertEquals(emptyList(), writes())
        }
        with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                // Written in the tracker since the last reading.
                gitLabs.getValue(GITLAB).let { it.addProject("group/app", listOf(it.workItem("group/app", 12).copy(description = "## Blocked by\n\ngroup/lib#7")), emptyList()) }
                assertEquals("lib#7, app#12: answer kept, already written in the description of app#12.", client.confirm("blocks"))
                assertTrue("written in the description of app#12 Take back" in client.given().single())
            }
            assertEquals(emptyList(), writes())
        }
        with(World(app, lib)) {
            holdTheWork()
            link("app", 12, LinkType.RELATES_TO, "lib", 7)
            pages { client ->
                assertEquals("failed: lib#7, app#12: answer kept, not written in lib, app: a link of another kind ties the two there already.", client.confirm("blocks"))
                assertEquals(emptyList(), writes())
                assertTrue(client.given().single().endsWith(" · known to HERMES only Write it in the description of app#12 Write it in lib, app Take back"), "${client.given()}")
                assertEquals("lib#7, app#12: written in the description of app#12.", client.click("description"))
                assertEquals("$TEXT\n\n## Blocked by\n\n- [group/lib#7](${lib.at(7)})\n", text("app", 12))
            }
        }
        for (reversed in listOf(app, Tracker("app", OTHER_GITLAB))) with(World(reversed, lib)) {
            holdTheWork()
            gitLabs.getValue(GITLAB).let { it.addProject("group/lib", listOf(it.workItem("group/lib", 7).copy(description = "## Blocked by\n\n${reversed.at(12)}")), emptyList()) }
            pages { client ->
                val place = if (reversed === app) "lib, app" else "the description of app#12"
                assertEquals("failed: lib#7, app#12: answer kept, not written in $place: app#12 blocks lib#7 already.", client.confirm("blocks"))
            }
            assertEquals(emptyList(), writes())
        }
        with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                coroutineScope { List(3) { async { client.answer("item" to "lib#7", "item" to "app#12", "answer" to "confirm", "as" to "blocks tracker") } }.awaitAll() }
                assertEquals(1 to listOf("IS_BLOCKED_BY lib#7"), writes().size to links("app", 12))
                coroutineScope { List(2) { async { client.answer("item" to "lib#7", "item" to "app#12", "answer" to "tracker") } }.awaitAll() }
                assertEquals("lib#7, app#12: already written in lib, app.", client.said())
                assertEquals(1, writes().size)
            }
        }
    }

    /**
     * product R24: when the place of a link is no longer the one that the page showed, as a tracker only read then is now written or its links are turned off, nothing is kept nor written, for two
     * work items and for a group; the page shown again does it. A form without a place showed HERMES only.
     */
    @Test
    fun writesWhereThePageSaid() {
        fun shown(world: World): String {
            var html = ""
            world.holdTheWork(site = TEXT)
            world.pages { html = it.page() }
            return html
        }
        fun refuses(old: String, now: World, what: String, vararg items: String) = with(now) {
            holdTheWork(site = TEXT)
            pages { client ->
                client.answer(*fields(old, what, *items))
                assertEquals("failed: ${items.joinToString(", ")}: the place of the link has changed since the page was shown. Nothing was kept nor written: choose again.", client.said())
                assertEquals(emptyList<String>() to emptyList(), answers() to writes())
                assertEquals(TEXT, text("app", 12))
                assertTrue("answer kept" in client.confirm(what, *items))
                assertEquals(1, writes().size, what)
            }
        }
        val readOnly = Tracker("lib", access = "read")
        val site = Tracker("site", GITHUB_API)
        val pair = arrayOf("lib#7", "app#12")
        // HERMES only, then the trackers; the trackers, then the description.
        refuses(shown(World(app, readOnly)), World(app, lib), "same", *pair)
        refuses(shown(World(app, lib)), World(app, lib) { JsonObject(it + ("nativeLinks" to JsonPrimitive(false))) }, "blocks", *pair)
        val old = shown(World(app, readOnly, site))
        refuses(old, World(app, lib, site), "same", *pair, "site#3")
        // One of the three is no longer ticked.
        refuses(old, World(app, lib, site), "same", *pair)
    }

    /**
     * product R24: a write that fails keeps the answer and says why; a refusal of the native link offers the description, by its name, that HERMES does not take by itself; a tracker that
     * does not answer, or that has no request left, does not; a link whose answer is lost is found again; a description that takes no line says what to add.
     */
    @Test
    fun saysWhyItIsNotWritten() {
        val native: (HttpRequestData) -> Boolean = { it.method == HttpMethod.Post && it.url.encodedPath.endsWith("/links") }
        with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                refuses = { if (native(it)) 403 else null }
                assertEquals("failed: lib#7, app#12: answer kept, not written in lib, app: access to group/app is denied (HTTP 403).", client.confirm("blocks"))
                assertEquals(listOf("lib#7 BLOCKS app#12") to TEXT, answers() to text("app", 12))
                assertTrue(client.given().single().endsWith(" · known to HERMES only Write it in the description of app#12 Write it in lib, app Take back"), "${client.given()}")
                assertEquals("lib#7, app#12: written in the description of app#12.", client.click("description"))
                assertEquals("$TEXT\n\n## Blocked by\n\n- [group/lib#7](${lib.at(7)})\n", text("app", 12))
                assertTrue(client.given().single().endsWith(" · written in the description of app#12 Take back"))
            }
        }
        for (status in listOf(429, 500)) with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                refuses = { if (native(it)) status else null }
                assertTrue(client.confirm("blocks").startsWith("failed: lib#7, app#12: answer kept, not written in lib, app: the tracker"))
                assertTrue(client.given().single().endsWith(" · known to HERMES only Write it in lib, app Take back"), "${client.given()}")
                refuses = { null }
                assertEquals("lib#7, app#12: written in lib, app.", client.click("tracker"))
            }
        }
        with(World(app, lib)) {
            holdTheWork()
            pages { client ->
                loses = native
                assertEquals("lib#7, app#12: answer kept, written in lib, app.", client.confirm("same"))
                assertEquals(1, writes().size)
            }
        }
        val fenced = "```\n## Blocked by\n```\n"
        with(World(app, Tracker("lib", OTHER_GITLAB))) {
            holdTheWork(app = "$TEXT\n\n$fenced")
            pages { client ->
                val said = client.confirm("blocks")
                assertTrue(said.startsWith("failed: lib#7, app#12: answer kept, not written in the description of app#12: ") && said.endsWith("$OTHER_GITLAB/group/lib/-/issues/7."), said)
                assertEquals("$TEXT\n\n$fenced" to emptyList(), text("app", 12) to writes())
                // A work item that left its tracker.
                gitLabs.getValue(OTHER_GITLAB).addProject("group/lib", emptyList(), emptyList())
                assertEquals("failed: lib#7, app#12: not written in the description of app#12: work item #7 was not found (HTTP 404).", client.click("description"))
            }
        }
    }

    /** product R24: the dry run of either tracker holds a native link back, that of the blocked one alone holds a line; the answer is kept, and its button writes once the dry run is off. */
    @Test
    fun holdsTheLinkBack() {
        for (dry in listOf("app", "lib")) with(World(Tracker("app", dry = dry == "app"), Tracker("lib", dry = dry == "lib"))) {
            holdTheWork()
            pages { client ->
                assertEquals("Dry run, nothing was sent. lib#7, app#12: answer kept, would be written in lib, app.", client.confirm("blocks"))
                assertEquals(listOf("lib#7 BLOCKS app#12") to emptyList(), answers() to writes())
                assertTrue(client.given().single().endsWith(" · known to HERMES only Write it in lib, app Take back"))
                reached.first { it.name == dry }.dryRun.turn(false)
                assertEquals("lib#7, app#12: written in lib, app.", client.click("tracker"))
            }
        }
        for (dry in listOf("app", "lib")) with(World(Tracker("app", dry = dry == "app"), Tracker("lib", OTHER_GITLAB, dry = dry == "lib"))) {
            holdTheWork()
            pages { client ->
                val said = if (dry == "app") "Dry run, nothing was sent. lib#7, app#12: answer kept, would be written in the description of app#12." else "lib#7, app#12: answer kept, written in the description of app#12."
                assertEquals(said, client.confirm("blocks"))
                assertEquals(if (dry == "app") 0 else 1, writes().size)
                assertEquals(dry == "app", text("app", 12) == TEXT)
            }
        }
    }

    /** product R24: an answer given before is written by nothing but the click on its button, whatever is read, refreshed or synchronised. */
    @Test
    fun writesAnAnswerGivenBefore() = with(World(app, lib)) {
        holdTheWork()
        say("app#12", Said.BLOCKS, "lib#7")
        pages { client ->
            assertTrue(client.given().single().endsWith("app#12 $TITLE blocks lib#7 $TITLE · 2026-03-17 · known to HERMES only Write it in app, lib Take back"), "${client.given()}")
            client.post("/refresh")
            client.post("/sync")
            assertFalse(writes().any { it.endsWith("/links") } || "app" in text("lib", 7).removePrefix("$TEXT Seen in lib."), "${writes()}")
            assertEquals("lib#7, app#12: written in app, lib.", client.click("tracker"))
            assertEquals(listOf("BLOCKS lib#7"), links("app", 12))
        }
    }

    /** product R70: an answer taken back leaves what its tracker holds, says where, and the two, tied there, are not proposed again. */
    @Test
    fun leavesWhatItWrote() {
        for ((other, stays) in listOf(lib to "The link stays in lib, app: take it away there if it is wrong.", Tracker("lib", OTHER_GITLAB) to "The line stays in the description of app#12: take it away there if it is wrong.")) with(World(app, other)) {
            holdTheWork()
            pages { client ->
                client.confirm("blocks")
                val written = Triple(links("app", 12), text("app", 12), writes())
                assertEquals("lib#7, app#12: answer taken back. $stays", client.click("back"))
                assertEquals(written, Triple(links("app", 12), text("app", 12), writes()))
                assertEquals(emptyList(), answers())
                assertTrue("HERMES sees no work opened in two trackers that nobody has answered." in visible(client.page()))
            }
        }
    }

    /** product R72: each of the closest work items has the form, with where each choice is written; one named is added, and what is wrong with it is said; a pair already answered has what was said; nothing is kept of the rest, and who may only read has no form. */
    @Test
    fun saysALinkByHand() = with(World(app, lib)) {
        holdTheWork()
        say("app#11", Said.RELATED, "lib#7")
        pages { client ->
            fun near(html: String) = rows(html.substringAfter("id=\"closest-items\"").substringBefore("</table>")).drop(1)
            val html = client.page("/product/closest?item=app%2312")
            assertTrue("app#12 blocks lib#7: written in app, lib" in options(html), html)
            assertEquals("lib#7", near(html).first()[0].substringBefore(' '))
            val asked = client.page("/product/closest?item=app%2311&with=lib%238")
            assertEquals("lib#8 Draw the stations on a map", near(asked).first()[0])
            val given = client.page("/product/closest?item=app%2311&with=lib%237")
            assertEquals("app#11 is related to lib#7 · known to HERMES only", near(given).first().last())
            assertTrue("app#12 is in the same tracker: choose one of another." in visible(client.page("/product/closest?item=app%2311&with=app%2312")))
            assertTrue("No work item of the product is named lib#99." in visible(client.page("/product/closest?item=app%2311&with=lib%2399")))

            assertEquals("app#11, lib#8: answer kept, written in lib, app.", client.confirm("blocked", "app#11", "lib#8", by = "hand"))
            assertEquals(listOf("IS_BLOCKED_BY lib#8"), links("app", 11))
            for (wrong in listOf(listOf("app#11", "lib#8"), listOf("app#11", "app#12"), listOf("app#12", "lib#99"), listOf("app#12", "other#1"), listOf("app#12", "lib#7", "lib#8"))) {
                assertEquals("failed: This is not proposed any more: nothing was changed.", client.confirm("blocks", *wrong.toTypedArray(), by = "hand"), "$wrong")
            }
            // What HERMES did not propose is said by hand only.
            assertEquals("failed: This is not proposed any more: nothing was changed.", client.confirm("blocks", "app#12", "lib#8"))
            assertEquals(1 to 2, writes().size to answers().size)
        }
        val roles = RoleStore(store, rounds = 1)
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Reader" to roles.role(READER, "Reader")))
        testApplication {
            application {
                install(RoleGate) {
                    this.roles = roles
                    severalTrackers = true
                }
                productPage(reached, store, notice) { today }
            }
            val html = client.get("/product/closest?item=app%2312") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie("Reader")}") }.bodyAsText()
            assertTrue("lib#7" in visible(html) && "/product/same-work\"" !in html && "name=\"with\"" !in html, html)
        }
    }
}
