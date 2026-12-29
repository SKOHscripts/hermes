package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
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
import io.ktor.http.Url
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The people of a product of three trackers at three addresses: app and lib, of two GitLab, and site, of GitHub. */
class PeoplePagesTest {
    private val database = createTempDirectory("people").resolve("local.db")
    private val store = LocalStore.open(database)
    private val notice = Notice()
    private val gitLabs = listOf("app", "lib").associateWith { FakeGitLab("token") }
    private val gitHub = FakeGitHub("token")
    private val app = """{"name": "app", "provider": "gitlab", "apiUrl": "${address("app")}", "project": "group/app", "access": "write"}"""
    private val lib = """{"name": "lib", "provider": "gitlab", "apiUrl": "${address("lib")}", "project": "group/lib", "access": "write"}"""
    private val site = """{"name": "site", "provider": "github", "apiUrl": "${address("site")}", "project": "example/site"}"""
    private val today = LocalDate.parse("2026-03-18")

    @AfterTest
    fun close() = store.close()

    private fun address(name: String) = if (name == "site") "https://api.github.com" else "https://$name.example.org/api/v4"
    private fun account(name: String, username: String) = Account(address(name), username)

    private fun product(vararg trackers: String) = parseProduct("""{"name": "team", "learning": {}, "product": {"trackers": ${trackers.toList()}}}""")

    private fun reached(vararg trackers: String, record: Record? = null): List<Reached> = product(*trackers).let { product ->
        reach(product, product.trackers.map { LiveSecret("token") }, product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, record, emptyList())) { address ->
            gitLabs[Url(address).host.substringBefore('.')]?.let(::mockClient) ?: mockClient(gitHub)
        }
    }

    private val trackers = reached(app, lib, site)

    /** Gives a tracker one work item for each of [assigned], the usernames assigned to it, whose displayed [names] come with them. */
    private fun give(name: String, vararg assigned: List<String>, names: Map<String, String> = emptyMap()) {
        val items = assigned.mapIndexed { index, usernames ->
            WorkItem(index + 1L, "Item ${index + 1} of $name", WorkItemState.OPEN, "https://$name.example.org/${index + 1}", assignees = usernames, author = "zoe", createdAt = "2026-03-17T08:00:00Z", updatedAt = "2026-03-17T08:00:00Z", assigneeNames = names)
        }
        if (name == "site") gitHub.addRepository("example/site", 7, items, members = names.entries.mapIndexed { index, (username, own) -> Member(index + 1L, username, own) }) else gitLabs.getValue(name).addProject("group/$name", items)
    }

    /** Ana has the account "ana" in app, "ana-m" in lib and "amartin" in site; "sam" of app and of lib may be two people. */
    private fun giveThePeople() {
        give("app", listOf("ana"), listOf("sam"), listOf("ana"), names = mapOf("ana" to "Ana Martin", "sam" to "Sam Roy"))
        give("lib", listOf("ana-m"), listOf("sam"), names = mapOf("ana-m" to "ana martin", "sam" to "Sam Lee"))
        give("site", listOf("amartin"), names = mapOf("amartin" to "A. M."))
        runBlocking { refreshProduct(trackers, store) }
    }

    /** The pages of [trackers], behind the [roles] when they are given, or for who opens a shared view with the link [share]. */
    private fun pages(trackers: List<Reached> = this.trackers, roles: RoleStore? = null, share: ShareLink? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            if (roles != null) install(RoleGate) {
                this.roles = roles
                this.share = share
                severalTrackers = true
            }
            productPage(trackers, store, notice) { today }
            reportPage(trackers, store, notice) { today }
        }
        check(createClient {
            followRedirects = false
            if (share != null) defaultRequest { header(HttpHeaders.Cookie, "$SHARED_COOKIE=${share.cookie()}") }
        })
    }

    private fun roles() = RoleStore(store, rounds = 1).also { roles ->
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "Admin"), "Steering" to roles.role(Permission.entries - Permission.ADMIN_SETTINGS, "Steering")))
    }

    /** The pages as a shared view opens them. */
    private fun shared(check: suspend (HttpClient) -> Unit) = roles().let { roles -> pages(roles = roles, share = ShareLink(store, roles).apply { create() }, check = check) }

    private suspend fun HttpClient.answer(answer: String, vararg accounts: String, origin: String? = null, cookie: String? = null): HttpResponse = post("/product/people") {
        origin?.let { header(HttpHeaders.Origin, it) }
        cookie?.let { header(HttpHeaders.Cookie, it) }
        setBody(FormDataContent(Parameters.build { accounts.forEach { append("account", it) }; append("answer", answer) }))
    }

    private suspend fun HttpClient.page(path: String = "/product") = get(path).bodyAsText()
    private fun proposed(html: String) = if ("<p class=\"empty\" id=\"people\">" in html) emptyList() else rows(html.substringAfter("id=\"people\"").substringBefore("</table>")).drop(1).map { it.take(2).joinToString(": ") }
    private fun answers() = store.personAnswers().map { "${it.one.username} ${if (it.same) "is" else "is not"} ${it.other.username}" }

    /** The distribution by assignee of the report, but who is assigned to nothing. */
    private suspend fun HttpClient.byAssignee(path: String = "/report") = rows(page(path).substringAfter("aria-label=\"By assignee").substringBefore("</table>")).drop(1).map { it.take(2).joinToString(": ") }.sorted()

    private val anaByName = "ana · app Ana Martin ana-m · lib ana martin: the same displayed name"
    private val samByUsername = "sam · app Sam Roy sam · lib Sam Lee: the same username"

    /** product R44, R74: "Product" proposes the accounts of one username, then of one displayed name, with their names; an answer joins them or tells them apart for good, in HERMES alone, and is taken back alone; a second click changes nothing and says so. */
    @Test
    fun answersAProposal() = pages { client ->
        giveThePeople()
        assertEquals(listOf(samByUsername, anaByName), proposed(client.page()))
        val sent = client.answer("same", "app ana", "lib ana-m")
        assertEquals(HttpStatusCode.SeeOther to "/product#people", sent.status to sent.headers[HttpHeaders.Location])
        var html = client.page()
        assertEquals("ana · app, ana-m · lib: one person now, known to HERMES only. “Answers given about people”, below, takes it back.", noticeOf(html))
        assertEquals(listOf(samByUsername), proposed(html))
        client.answer("same", "lib ana-m", "app ana")
        assertEquals("failed: ana-m · lib, ana · app: already one person, nothing was changed.", noticeOf(client.page()))
        client.answer("apart", "app sam", "lib sam")
        html = client.page()
        assertEquals("sam · app, sam · lib: two people, never proposed together again. “Answers given about people”, below, takes this back.", noticeOf(html))
        assertEquals(emptyList(), proposed(html))
        assertTrue("HERMES sees no two accounts of one name that nobody has answered." in visible(html))
        assertTrue("sam · app Sam Roy is not the same person as sam · lib Sam Lee · 2026-03-18 Take back" in visible(html), visible(html))
        assertEquals(listOf("ana is ana-m", "sam is not sam"), answers())
        client.answer("apart", "app sam", "lib sam")
        assertEquals("failed: This is not proposed any more: nothing was changed.", noticeOf(client.page()))
        client.answer("back", "app ana", "lib ana-m")
        assertEquals("ana · app, ana-m · lib: answer taken back.", noticeOf(client.page()))
        assertEquals(listOf("sam is not sam"), answers())
        assertEquals(listOf(anaByName), proposed(client.page()))
        for (wrong in listOf(arrayOf("app ana"), arrayOf("app ana", "lib nobody"), arrayOf("other ana", "lib ana-m"), emptyArray())) for (answer in listOf("same", "apart", "back", "maybe")) {
            client.answer(answer, *wrong)
            assertEquals("failed: This is not proposed any more: nothing was changed.", noticeOf(client.page()))
        }
        assertEquals(listOf("sam is not sam"), answers())
        assertEquals(0, gitLabs.values.sumOf { it.writeAttempts } + gitHub.writes.size)
    }

    /** product R74: two accounts without a name in common are joined by hand, and add up with those already joined; two that would put together what was said to be two people are not, and the notice says what to do; the form offers no robot. */
    @Test
    fun joinsByHand() = pages { client ->
        giveThePeople()
        give("site", listOf("amartin"), listOf("release[bot]"))
        runBlocking { refreshProduct(trackers, store) }
        val form = client.page().substringAfter("id=\"people-by-hand\"").substringBefore("</form>")
        assertEquals(listOf("", "app ana", "app sam", "lib ana-m", "lib sam", "site amartin"), Regex("<option value=\"([^\"]*)\"").findAll(form).map { it.groupValues[1] }.toList().distinct())
        client.answer("same", "lib ana-m", "site amartin")
        assertEquals(listOf(samByUsername, "ana · app Ana Martin ana-m · lib ana martin, amartin · site: the same displayed name"), proposed(client.page()))
        client.answer("same", "app ana", "app ana")
        assertEquals("failed: ana · app, ana · app: already one person, nothing was changed.", noticeOf(client.page()))
        client.answer("apart", "app ana", "lib ana-m")
        client.answer("same", "site amartin", "app ana")
        assertEquals(
            "failed: amartin · site, ana · app: nothing was changed, as this would make one person of two accounts that you said are two people. First take that answer back in “Answers given about people”, below.",
            noticeOf(client.page()),
        )
        assertEquals(listOf("ana-m is amartin", "ana is not ana-m"), answers())
        client.answer("back", "lib ana-m", "app ana")
        client.answer("same", "site amartin", "app ana")
        assertEquals("ana (ana-m, amartin): 4 app 2 · lib 1 · site 1", client.byAssignee().first())
    }

    /** product R75: the report counts a person once over the trackers, a work item of two of their accounts once too; a username that two people have says its trackers; a tracker shown alone, a shared view and an answer about a tracker out of the profile join nothing. */
    @Test
    fun countsAPersonOnce() {
        giveThePeople()
        val before = listOf("amartin: 1 app 0 · lib 0 · site 1", "ana-m: 1 app 0 · lib 1 · site 0", "ana: 2 app 2 · lib 0 · site 0", "sam · app: 1 app 1 · lib 0 · site 0", "sam · lib: 1 app 0 · lib 1 · site 0")
        pages { client ->
            assertEquals(before, client.byAssignee())
            client.answer("same", "app ana", "lib ana-m")
            client.answer("same", "lib ana-m", "site amartin")
            assertEquals(listOf("ana (ana-m, amartin): 4 app 2 · lib 1 · site 1") + before.takeLast(2), client.byAssignee())
            client.answer("same", "app sam", "lib ana-m")
            assertEquals(listOf("ana (sam · app, ana-m, amartin): 5 app 3 · lib 1 · site 1", "sam · lib: 1 app 0 · lib 1 · site 0"), client.byAssignee(), "two people of one username stay two")
            client.answer("back", "app sam", "lib ana-m")
            // Two accounts of one person on one work item.
            give("app", listOf("ana", "sam"))
            give("lib", listOf("ana-m"))
            runBlocking { refreshProduct(trackers, store) }
            client.answer("same", "app ana", "app sam")
            assertEquals(listOf("ana (sam, ana-m, amartin): 3 app 1 · lib 1 · site 1"), client.byAssignee())
            client.answer("back", "app ana", "app sam")
            giveThePeople()
            // By way of an account of a tracker that is not shown.
            assertEquals(listOf("ana (amartin): 3 app 2 · site 1", "sam: 1 app 1 · site 0"), client.byAssignee("/report?tracker=app&tracker=site"))
            assertEquals(listOf("ana-m: 1", "sam: 1"), client.byAssignee("/report?tracker=lib"))
        }
        assertEquals(2, answers().size)
        shared { client -> assertEquals(before, client.byAssignee()) }
        pages(reached(app, site)) { client -> assertEquals(listOf("amartin: 1 app 0 · site 1", "ana: 2 app 2 · site 0", "sam: 1 app 1 · site 0"), client.byAssignee()) }
    }

    /** product R44, R74: the proposals and the names are for who has the right "settings and roles", never for a shared view; another site and one tracker have no answer; what was said of a tracker out of the profile is kept, and not shown. */
    @Test
    fun opensToTheAdministrator() {
        giveThePeople()
        store.answerPerson(AnsweredAccounts(account("app", "ana"), account("site", "amartin"), same = true, "2026-03-17"))
        val roles = roles()
        fun cookie(name: String) = "$SESSION_COOKIE=${roles.cookie(name)}"
        pages(roles = roles) { client ->
            suspend fun seen(name: String) = client.get("/product") { header(HttpHeaders.Cookie, cookie(name)) }.bodyAsText()
            assertTrue("Ana Martin" in seen("Admin") && "Answers given about people (1)" in visible(seen("Admin")))
            assertFalse("people" in seen("Steering") || "Ana Martin" in seen("Steering"))
            assertEquals(HttpStatusCode.Forbidden, client.answer("same", "app ana", "lib ana-m", cookie = cookie("Steering")).status)
            assertEquals(HttpStatusCode.Forbidden, client.answer("same", "app ana", "lib ana-m", origin = "https://elsewhere.example", cookie = cookie("Admin")).status)
            assertEquals(HttpStatusCode.SeeOther, client.answer("apart", "app sam", "lib sam", cookie = cookie("Admin")).status)
        }
        shared { client -> client.page().let { assertFalse("id=\"people" in it || "Ana Martin" in it, it) } }
        pages(reached(app, lib)) { client -> assertTrue("Answers given about people (1)" in visible(client.page()) && "amartin" !in client.page()) }
        pages(reached(app)) { client -> assertEquals(HttpStatusCode.NotFound, client.answer("same", "app ana", "lib ana-m").status) }
        assertEquals(listOf("ana is amartin", "sam is not sam"), answers())
    }

    /** Every value of every table of the base in [file], in one text. */
    private fun everything(file: Path): String = DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
        fun all(sql: String) = c.createStatement().use { s -> s.executeQuery(sql).use { rows -> buildList { while (rows.next()) add((1..rows.metaData.columnCount).joinToString("|") { "${rows.getObject(it)}" }) } } }
        all("SELECT name FROM sqlite_schema WHERE type = 'table'").flatMap { all("SELECT * FROM \"$it\"") }.joinToString("\n")
    }

    /** product R32: a refresh keeps the displayed names of the assignees in the place of the last ones, but one that may be an e-mail address; the base holds no address, although the trackers send one with each person; the learning base has neither names nor answers; a product of one tracker keeps none, and empties what it finds. */
    @Test
    fun keepsTheNamesAndNoAddress() {
        fun names(name: String) = store.setting(address(name), if (name == "site") "example/site" else "group/$name", "people.names")
        val record = createTempDirectory("people-record")
        openRecord(product(app, lib, site).recorded().first(), record, {})!!.use { base ->
            val trackers = reached(app, lib, site, record = base)
            give("app", listOf("ana", "sam"), names = mapOf("ana" to "Ana Martin", "sam" to "sam@example.org"))
            give("lib", listOf("ana-m"), names = mapOf("ana-m" to "Ana M."))
            give("site", listOf("kim"), names = mapOf("kim" to "Kim Roy"))
            store.answerPerson(AnsweredAccounts(account("app", "ana"), account("lib", "ana-m"), same = true, "2026-03-17"))
            runBlocking { refreshProduct(trackers, store) }
            assertEquals(listOf("""{"ana":"Ana Martin"}""", """{"ana-m":"Ana M."}""", """{"kim":"Kim Roy"}"""), listOf("app", "lib", "site").map(::names))
        }
        assertFalse("@" in everything(database), everything(database))
        val learned = everything(record.resolve(LEARNING_FILE))
        assertTrue("ana-m" in learned, "the base learns of the work items")
        assertFalse("@" in learned || "Ana Martin" in learned || "Kim Roy" in learned, learned)

        give("app", listOf("lee"), names = mapOf("lee" to "Lee"))
        runBlocking { refreshProduct(this@PeoplePagesTest.trackers, store) }
        assertEquals("""{"lee":"Lee"}""", names("app"))
        runBlocking { refreshProduct(reached(app), store) }
        assertEquals("{}", names("app"))
        store.replaceProjectCache(address("lib"), "group/lib", emptyList(), emptyList())
        store.saveSetting(address("lib"), "group/other", "kept", "")
        gitLabs.getValue("lib").addProject("group/alone", emptyList())
        runBlocking { refreshProduct(reached(lib.replace("group/lib", "group/alone")), store) }
        assertEquals(null, store.setting(address("lib"), "group/alone", "people.names"))
        // A tracker that the report leaves out has no name to keep.
        runBlocking { refreshProduct(reached(app, lib.replace("\"access\"", "\"parts\": [\"backlog\"], \"access\"")), store) }
        assertEquals(listOf("""{"lee":"Lee"}""", "{}"), listOf("app", "lib").map(::names))
    }
}
