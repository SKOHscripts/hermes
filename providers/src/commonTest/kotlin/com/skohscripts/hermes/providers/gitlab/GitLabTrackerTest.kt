package com.skohscripts.hermes.providers.gitlab

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.latestComments
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.providers.sayingTo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.DurationUnit

private const val TOKEN = "glpat-RECOGNISABLE-test-token"
private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class GitLabTrackerTest {
    private val fake = FakeGitLab(TOKEN)
    private val requests = mutableListOf<HttpRequestData>()

    /** What the error output is told. */
    private val said = mutableListOf<String>()

    /** The synthetic tracker in memory, behind Ktor's MockEngine: no socket. */
    private val client = HttpClient(
        MockEngine { request ->
            requests += request
            val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
            val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"], (request.body as? TextContent)?.text)
            val headers = HeadersBuilder().apply {
                answer.headers.forEach { (name, value) -> append(name, value) }
                append("Content-Type", "application/json")
            }.build()
            respond(answer.bytes ?: answer.body.encodeToByteArray(), HttpStatusCode.fromValue(answer.status), headers)
        },
    ) { sayingTo(said) }

    private fun tracker(project: String = PROJECT) = GitLabTracker(API, project, TOKEN, client)

    private fun items(numbers: Iterable<Long>, title: (Long) -> String = { "Item $it" }) =
        numbers.map { WorkItem(it, title(it), if (it % 2 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$it") }

    private suspend fun failure(project: String = PROJECT) = assertFailsWith<TrackerException> { tracker(project).workItems() }.message!!

    /** providers R1: every item of every page, open and closed, sorted by number, with zero write attempts. */
    @Test
    fun readsAllPagesSortedByNumber() = runTest {
        fake.addProject(PROJECT, items((1L..250L).reversed()))
        val read = tracker().workItems()
        assertEquals((1L..250L).toList(), read.map { it.number })
        assertEquals(WorkItem(2, "Item 2", WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/2"), read[1])
        assertEquals(3, requests.size)
        assertEquals("/api/v4/projects/example-group%2Fexample-project/issues", requests[0].url.encodedPath)
        assertEquals(
            mapOf("state" to "all", "order_by" to "created_at", "sort" to "asc", "per_page" to "100", "page" to "3"),
            requests[2].url.parameters.names().associateWith { requests[2].url.parameters[it] },
        )
        assertEquals(0, fake.writeAttempts)
    }

    /** providers R1: the assignees come with their displayed names (product R32), in the same request; one that may be an e-mail address and an empty one are left out, and no request asks for an address, nor does what is read hold the one that comes with an answer. */
    @Test
    fun readsTheNamesOfTheAssignees() = runTest {
        val item = items(listOf(1L)).single().copy(assignees = listOf("ana", "sam", "lee", "kim"), author = "zoe", assigneeNames = mapOf("ana" to "Ana Martin", "sam" to "sam@example.org", "lee" to " "))
        fake.addProject(PROJECT, listOf(item))
        val read = tracker().workItems().single()
        assertEquals(item.copy(assigneeNames = mapOf("ana" to "Ana Martin")), read)
        assertEquals(1, requests.size)
        assertFalse("@" in "$read", "$read")
        assertFalse("mail" in "${requests.single().url}")
    }

    /** providers R1: two items with the same number keep the one read last. */
    @Test
    fun keepsTheLastOfTwoDuplicates() = runTest {
        fake.addProject(PROJECT, items(listOf(5L)) { "First read" } + items(1L..150L) + items(listOf(5L)) { "Read last" })
        val read = tracker().workItems()
        assertEquals(150, read.size)
        assertEquals("Read last", read.single { it.number == 5L }.title)
    }

    /** providers R2: 10,000 items (100 pages) are read; one more, or pages that never end, stop with an error. */
    @Test
    fun stopsAfterOneHundredPages() = runTest {
        fake.addProject("full", items(1L..10_000L))
        assertEquals(10_000, tracker("full").workItems().size)
        fake.addProject("over", items(1L..10_001L))
        assertEquals("more than 10,000 work items: not supported by this version", failure("over"))
        fake.addProject("small", items(1L..3L))
        fake.fault = Fault.EndlessPages
        assertEquals("more than 10,000 work items: not supported by this version", failure("small"))
    }

    /** providers R2: a next page that is not after the current one stops the read instead of looping. */
    @Test
    fun stopsWhenNextPageGoesBack() = runTest {
        val looping = HttpClient(MockEngine { respond("[]", HttpStatusCode.OK, headersOf("X-Next-Page", "1")) })
        val error = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, looping).workItems() }
        assertEquals("unexpected answer from the tracker: page 1 follows page 1", error.message)
    }

    /** providers R3: every request carries the token in PRIVATE-TOKEN and goes to the configured API address only. */
    @Test
    fun sendsTheTokenHeader() = runTest {
        fake.addProject(PROJECT, items(1L..120L))
        tracker().workItems()
        assertEquals(2, requests.size)
        for (request in requests) {
            assertEquals(TOKEN, request.headers["PRIVATE-TOKEN"])
            assertTrue(request.url.toString().startsWith("$API/projects/"), request.url.toString())
        }
    }

    /** providers R3: a redirection stops the read, naming its target, and the token is never sent there. */
    @Test
    fun refusesRedirection() = runTest {
        fake.addProject(PROJECT, items(1L..3L))
        fake.fault = Fault.Redirect("https://elsewhere.example.net/api/v4/projects/1/issues")
        assertEquals("unexpected redirection to https://elsewhere.example.net/api/v4/projects/1/issues", failure())
        assertEquals(listOf("gitlab.example.org"), requests.map { it.url.host })
    }

    /** One failure of the tracker, its message, and a word of what the error output says of it, when it says something. */
    private class Case(val fault: Fault?, val project: String, val message: String, val word: String? = null)

    private val unreadable = "unexpected answer from the tracker: it cannot be read"

    private val cases = listOf(
        Case(Fault.Status(401), PROJECT, "the token was refused (HTTP 401)"),
        Case(Fault.Status(403), PROJECT, "access to $PROJECT is denied (HTTP 403)"),
        Case(null, "example-group/unknown", "project example-group/unknown was not found (HTTP 404)"),
        Case(Fault.Redirect("https://gitlab.example.org/moved"), PROJECT, "unexpected redirection to https://gitlab.example.org/moved"),
        Case(Fault.Status(500), PROJECT, "the tracker answered HTTP 500"),
        Case(Fault.Status(204), PROJECT, unreadable, "JSON"),
        Case(Fault.Body("\n <html>"), PROJECT, "unexpected answer from the tracker: a web page"),
        Case(Fault.Body("""{"message": "a list was expected"}"""), PROJECT, unreadable, "JSON"),
        Case(Fault.Body("""[{"iid": 1, "title": "t", "state": "opened"}]"""), PROJECT, unreadable, "web_url"),
        Case(Fault.Body("""[{"iid": 1, "title": "t", "state": "locked", "web_url": "u"}]"""), PROJECT, "unexpected answer from the tracker: state locked of work item #1"),
        Case(Fault.Status(429), PROJECT, "the tracker's limit of requests is reached: try again later"),
    )

    private suspend fun messageOf(case: Case): String {
        fake.addProject(PROJECT, items(1L..3L))
        fake.fault = case.fault
        return failure(case.project)
    }

    private val unreachable = HttpClient(MockEngine { throw IllegalStateException("Connection refused") })

    /** providers R5: each failure gives the message of its row; the words of the decoder go to the error output alone. */
    @Test
    fun mapsEveryErrorCase() = runTest {
        for (case in cases) {
            said.clear()
            assertEquals(case.message, messageOf(case))
            if (case.word == null) assertEquals(emptyList(), said) else assertTrue(said.single().startsWith("unexpected answer from the tracker: ") && case.word in said.single(), "$said")
        }
        assertEquals(0, fake.writeAttempts)
        val limited = GitLabTracker(API, PROJECT, TOKEN, answering { Triple(429, "", mapOf("Retry-After" to "90")) })
        assertEquals("the tracker's limit of requests is reached: it answers again in 2 min", assertFailsWith<TrackerException> { limited.workItems() }.message)
    }

    /** providers R48: what the last answer says is left of the limit, which GitLab writes for one minute whatever its period: it is what was counted and what is left. A file at another address says nothing of it. */
    @Test
    fun knowsWhatIsLeftOfTheLimit() = runTest {
        val headers = mapOf("RateLimit-Limit" to "120", "RateLimit-Observed" to "5800", "RateLimit-Remaining" to "1400", "RateLimit-Reset" to "1772355600", "Date" to "Sun, 01 Mar 2026 08:30:00 GMT")
        val tracker = GitLabTracker(API, PROJECT, TOKEN, answering { Triple(200, "[]", headers) })
        tracker.attachment("https://files.example.org/a.png")
        assertNull(tracker.allowance)
        tracker.workItems()
        val allowance = tracker.allowance!!
        assertEquals(7200L to 1400L, allowance.limit to allowance.left)
        assertEquals(30, (allowance.until - Clock.System.now()).toDouble(DurationUnit.MINUTES).roundToInt())
    }

    /** providers R5: what the engine says, that of Java or that of WALL-E, gives the cause, and goes to the error output alone. */
    @Test
    fun namesTheCauseOfNoAnswer() = runTest {
        val untrusted = "its certificate is not trusted on this machine"
        val wrong = "its certificate is out of date or made for another name"
        val curl = "Connection failed for request. Reason:"
        for ((failure, cause) in listOf<Pair<Throwable, String>>(
            IllegalStateException("Connection refused") to "the connection failed",
            IllegalStateException() to "the connection failed",
            UnresolvedAddressException() to "no machine has this name",
            IllegalStateException("$curl CURLE_COULDNT_RESOLVE_HOST. Couldn't resolve host name") to "no machine has this name",
            // The name not known is then that of the proxy, not of the tracker.
            IllegalStateException("$curl CURLE_COULDNT_RESOLVE_PROXY. Couldn't resolve proxy name") to "the connection failed",
            IllegalStateException("PKIX path building failed: SunCertPathBuilderException: unable to find valid certification path to requested target") to untrusted,
            IllegalStateException("$curl CURLE_PEER_FAILED_VERIFICATION. SSL peer certificate or SSH remote key was not OK") to untrusted,
            IllegalStateException("PKIX path validation failed: java.security.cert.CertPathValidatorException: validity check failed") to wrong,
            IllegalStateException("No server host: gitlab.example.org in the server certificate. Provided in certificate: other.example.org") to wrong,
            IllegalStateException("$curl CURLE_SSL_CONNECT_ERROR. SSL connect error") to "the connection failed",
            HttpRequestTimeoutException("$API/projects", 20_000) to "it did not answer in time",
        )) {
            said.clear()
            val client = HttpClient(MockEngine { throw failure }) { sayingTo(said) }
            val error = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, client, retries = 0).workItems() }
            assertEquals("cannot reach gitlab.example.org: $cause", error.message, "$failure")
            assertEquals(listOf("cannot reach gitlab.example.org: ${failure.message ?: failure::class.simpleName}"), said)
        }
    }

    /** providers R5: no error message holds the token. */
    @Test
    fun errorsNeverContainTheToken() = runTest {
        for (case in cases) assertFalse(TOKEN in messageOf(case))
        assertFalse(TOKEN in assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, unreachable).workItems() }.message!!)
        assertFalse(TOKEN in assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, "wrong", client).workItems() }.message!!)
    }

    /** A client whose answers [answer] gives per request: status, body, headers. */
    private fun answering(answer: (HttpRequestData) -> Triple<Int, String, Map<String, String>>) = HttpClient(
        MockEngine { request ->
            requests += request
            val (status, body, headers) = answer(request)
            respond(body, HttpStatusCode.fromValue(status), Headers.build { headers.forEach { (name, value) -> append(name, value) } })
        },
    )

    private fun ok(body: String) = Triple(200, body, emptyMap<String, String>())

    private val backups = mutableListOf<Pair<String, String>>()
    private val writes = DescriptionWrites(Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->"), emptyList()) { id, previous -> backups += id to previous }

    private fun stubbed(stub: GitLabStub, plan: MutableList<PlannedWrite>? = null) = GitLabTracker(API, PROJECT, TOKEN, stub.client, writes, plan = plan)

    private fun stubItem(number: Long, description: String = "") =
        WorkItem(number, "Item $number", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", description)

    /** providers R1: every field of a work item is read, its project's ID included, and a field the tracker leaves out is empty or absent. */
    @Test
    fun readsEveryFieldOfAWorkItem() = runTest {
        val full = """{"iid": 5, "title": "Export", "state": "opened", "web_url": "https://gitlab.example.org/x/-/issues/5",
            "description": "Text", "labels": ["a", "b"], "milestone": {"id": 4, "title": "Release 1", "due_date": "2026-06-30"},
            "assignees": [{"username": "alex"}, {"name": "No username"}], "author": {"username": "sam"},
            "created_at": "2026-03-01T09:00:00.000Z", "updated_at": "2026-03-02T09:00:00.000Z", "closed_at": null,
            "due_date": "2026-04-01", "weight": 3, "user_notes_count": 4, "project_id": 9}"""
        val bare = """{"iid": 6, "title": "", "state": "closed", "web_url": "u", "description": null, "labels": null,
            "milestone": null, "assignees": null, "weight": null, "user_notes_count": null}"""
        val client = answering { if (it.url.encodedPath.endsWith("/issues/5")) ok(full) else ok("[$bare, $full]") }
        val expected = WorkItem(
            5, "Export", WorkItemState.OPEN, "https://gitlab.example.org/x/-/issues/5", "Text", listOf("a", "b"), "Release 1",
            "2026-06-30", listOf("alex"), "sam", "2026-03-01T09:00:00.000Z", "2026-03-02T09:00:00.000Z", null, "2026-04-01", 3, 4, 9,
        )
        val tracker = GitLabTracker(API, PROJECT, TOKEN, client)
        assertEquals(listOf(expected, WorkItem(6, "", WorkItemState.CLOSED, "u")), tracker.workItems())
        assertEquals(expected, tracker.workItem(5))
        assertEquals("/api/v4/projects/example-group%2Fexample-project/issues/5", requests.last().url.encodedPath)
    }

    /** providers R2: labels stop after 10 pages, each history after 20, milestones and members after one, 100 per page. */
    @Test
    fun boundsEveryPaginatedRead() = runTest {
        val endless = answering { Triple(200, "[]", mapOf("X-Next-Page" to "${it.url.parameters["page"]!!.toInt() + 1}")) }
        val tracker = GitLabTracker(API, PROJECT, TOKEN, endless)
        val bounds = listOf<Triple<suspend () -> Unit, String, Int>>(
            Triple({ tracker.labels() }, "1,000 labels", 10),
            Triple({ tracker.milestones() }, "100 milestones", 1),
            Triple({ tracker.members() }, "100 members", 1),
            Triple({ tracker.labelEvents(5) }, "2,000 label events of work item #5", 20),
            Triple({ tracker.milestoneEvents(5) }, "2,000 milestone events of work item #5", 20),
        )
        for ((read, bound, pages) in bounds) {
            requests.clear()
            assertEquals("more than $bound: not supported by this version", assertFailsWith<TrackerException> { read() }.message)
            assertEquals(pages, requests.size, bound)
            assertTrue(requests.all { it.url.parameters["per_page"] == "100" }, bound)
        }
    }

    /** providers R4: the only writes are a change, a new link and a removed link; no weight, no comment, no deletion of an item. */
    @Test
    fun sendsOnlyTheWritesOfThisSpec() = runTest {
        val stub = GitLabStub(listOf(stubItem(1, "Line"), stubItem(2)), milestones = listOf(Milestone(3, "Release 1", true)), members = listOf(Member(7, "alex", "Alex")))
        val tracker = stubbed(stub)
        tracker.update(1, WorkItemChange("Line\nmore", listOf("a"), listOf("b"), 3, listOf(7)))
        tracker.addLink(1, 2, LinkType.RELATES_TO)
        tracker.removeLink(1, tracker.links(1).single().linkId)
        val project = "/api/v4/projects/example-group%2Fexample-project/issues"
        assertEquals(
            listOf("PUT $project/1", "POST $project/1/links", "DELETE $project/1/links/1"),
            stub.writes.map { "${it.method.value} ${it.url.encodedPath}" },
        )
        assertTrue(stub.writes.none { "weight" in GitLabStub.bodyOf(it).toString() || "notes" in it.url.encodedPath })
        assertEquals(2, tracker.workItems().size)
    }

    /** providers R6: an HTTP status carries its status, URL and flattened body; a failure before any answer its kind and hint. */
    @Test
    fun describesEveryFailure() = runTest {
        val url = "$API/projects/example-group%2Fexample-project/issues?state=all&order_by=created_at&sort=asc&per_page=100&page=1"
        suspend fun described(client: HttpClient) =
            assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, client, retries = 0).workItems() }.description
        assertEquals(ErrorDescription.Http(500, url, "{\"message\": \"boom\"}"), described(answering { Triple(500, "  {\"message\":\n\"boom\"}\n", emptyMap()) }))
        assertEquals(ErrorDescription.Http(401, url, "x".repeat(300) + "…"), described(answering { Triple(401, "x".repeat(400), emptyMap()) }))
        val refused = described(HttpClient(MockEngine { throw IllegalStateException("Connection refused") }))
        assertEquals(ErrorDescription.Network("connect", url, "Connection refused"), refused)
        assertFalse((refused as ErrorDescription.Network).tlsHint)
        for (words in listOf("SSL handshake: certificate unknown", "PKIX path building failed")) {
            assertTrue((described(HttpClient(MockEngine { throw IllegalStateException(words) })) as ErrorDescription.Network).tlsHint, words)
        }
        val timeout = described(HttpClient(MockEngine { throw HttpRequestTimeoutException(it.url.toString(), 20_000) }))
        assertEquals("timeout", (timeout as ErrorDescription.Network).error)
    }

    /** providers R7: a read that cannot connect is retried, a time-out, an HTTP status and a write never are. */
    @Test
    fun retriesOnlyReadsThatCannotConnect() = runTest {
        var calls = 0
        fun failing(times: Int, failure: (HttpRequestData) -> Throwable = { IllegalStateException("Connection refused") }) = HttpClient(
            MockEngine {
                calls++
                if (calls <= times) throw failure(it)
                respond("[]", HttpStatusCode.OK)
            },
        )
        assertEquals(emptyList(), GitLabTracker(API, PROJECT, TOKEN, failing(2), retries = 2).workItems())
        assertEquals(3, calls)
        calls = 0
        assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, failing(5), retries = 1).workItems() }
        assertEquals(2, calls)
        calls = 0
        assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, failing(5) { HttpRequestTimeoutException(it.url.toString(), 20_000) }).workItems() }
        assertEquals(1, calls)
        calls = 0
        val connect = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, failing(5) { ConnectTimeoutException("connect timeout") }).workItems() }
        assertEquals(1, calls)
        assertEquals("timeout", (connect.description as ErrorDescription.Network).error)
        calls = 0
        assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, failing(5)).update(1, WorkItemChange(milestoneId = 3)) }
        assertEquals(1, calls)
        requests.clear()
        assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, answering { Triple(500, "", emptyMap()) }).workItems() }
        assertEquals(1, requests.size)
        assertFailsWith<IllegalArgumentException> { GitLabTracker(API, PROJECT, TOKEN, client, retries = -1) }
    }

    /** providers R8: labels, milestones, members, links and both histories, with what is left out and the defaults. */
    @Test
    fun readsLabelsMilestonesMembersLinksAndHistories() = runTest {
        val client = answering {
            val path = it.url.encodedPath
            ok(
                when {
                    path.endsWith("/labels") -> """[{"id": 1, "name": "a", "color": "#fff", "is_project_label": true}, {"id": 2, "name": null},
                        {"id": 3, "name": "g", "color": "#000", "is_project_label": false}]"""
                    path.endsWith("/milestones") -> """[{"id": 4, "title": "R1", "state": "active", "start_date": null, "due_date": "2026-06-30",
                        "description": null, "web_url": "w"}, {"id": 5, "title": "R0", "state": "closed"}]"""
                    path.endsWith("/members/all") -> """[{"id": 7, "username": "alex", "name": "Alex"}, {"id": 8, "username": "", "name": "Nobody"}]"""
                    path.endsWith("/links") -> """[{"iid": 2, "project_id": 1, "link_type": "blocks", "issue_link_id": 21},
                        {"iid": 3, "project_id": 9, "link_type": null, "issue_link_id": 22}, {"iid": null, "issue_link_id": 23}]"""
                    path.endsWith("/resource_label_events") -> """[{"id": 2, "action": "remove", "created_at": "2026-03-03T09:00:00Z", "label": null},
                        {"id": 1, "action": "add", "created_at": "2026-03-01T09:00:00Z", "label": {"name": "a"}}]"""
                    else -> """[{"id": 3, "action": "add", "created_at": "2026-03-02T09:00:00Z", "milestone": {"title": "R1"}}]"""
                },
            )
        }
        val tracker = GitLabTracker(API, PROJECT, TOKEN, client)
        assertEquals(listOf(Label(1, "a", "#fff", true), Label(3, "g", "#000", false)), tracker.labels())
        assertEquals(listOf(Milestone(4, "R1", true, null, "2026-06-30", "", "w"), Milestone(5, "R0", false)), tracker.milestones())
        assertEquals(listOf(Member(7, "alex", "Alex")), tracker.members())
        assertEquals(listOf(Link(21, 2, 1, LinkType.BLOCKS), Link(22, 3, 9, LinkType.RELATES_TO)), tracker.links(5))
        assertEquals(
            listOf(HistoryEvent(1, true, "2026-03-01T09:00:00Z", "a"), HistoryEvent(2, false, "2026-03-03T09:00:00Z", "")),
            tracker.labelEvents(5),
        )
        assertEquals(listOf(HistoryEvent(3, true, "2026-03-02T09:00:00Z", "R1")), tracker.milestoneEvents(5))
        assertEquals(
            listOf("labels", "milestones", "members/all", "issues/5/links", "issues/5/resource_label_events", "issues/5/resource_milestone_events"),
            requests.map { it.url.encodedPath.substringAfter("example-project/") },
        )
    }

    /** providers R10: one request with only the parts given, labels joined by commas; an empty change sends an empty body. */
    @Test
    fun sendsAChangeInOneRequest() = runTest {
        val stub = GitLabStub(
            listOf(stubItem(1, "Line").copy(labels = listOf("c"))),
            milestones = listOf(Milestone(3, "Release 1", true, dueDate = "2026-06-30")),
            members = listOf(Member(7, "alex", "Alex"), Member(8, "sam", "Sam")),
        )
        val tracker = stubbed(stub)
        val updated = tracker.update(1, WorkItemChange("Line\nmore", listOf("a", "b"), listOf("c"), 3, listOf(7, 8)))
        assertEquals(listOf("GET", "PUT"), stub.requests.map { it.method.value })
        assertEquals(
            """{"description":"Line\nmore","add_labels":"a,b","remove_labels":"c","milestone_id":3,"assignee_ids":[7,8]}""",
            GitLabStub.bodyOf(stub.writes.single()).toString(),
        )
        assertEquals(stubItem(1, "Line\nmore").copy(labels = listOf("a", "b"), milestone = "Release 1", milestoneDueDate = "2026-06-30", assignees = listOf("alex", "sam")), updated)
        stub.requests.clear()
        tracker.update(1, WorkItemChange())
        assertEquals(listOf("PUT"), stub.requests.map { it.method.value })
        assertEquals("{}", GitLabStub.bodyOf(stub.writes.single()).toString())
    }

    /** providers R10: a closing or a reopening is sent alone and leaves the rest of the work item; with a description, both go in one request, and neither goes when the guard refuses the text. */
    @Test
    fun closesAndReopensAWorkItem() = runTest {
        val item = stubItem(1, "Line").copy(labels = listOf("a"))
        val stub = GitLabStub(listOf(item))
        val tracker = stubbed(stub)
        val closed = tracker.update(1, WorkItemChange(open = false))
        assertEquals(item.copy(state = WorkItemState.CLOSED, closedAt = assertNotNull(closed.closedAt)), closed)
        assertEquals(item, tracker.update(1, WorkItemChange(open = true)))
        assertFailsWith<TrackerException> { tracker.update(1, WorkItemChange("", open = false)) }
        tracker.update(1, WorkItemChange("Line\nmore", open = false))
        assertEquals(
            listOf("""{"state_event":"close"}""", """{"state_event":"reopen"}""", """{"description":"Line\nmore","state_event":"close"}"""),
            stub.writes.map { GitLabStub.bodyOf(it).toString() },
        )
    }

    /** providers R11: a link is sent with its type and removed by its ID, both items staying; an unknown item is named. */
    @Test
    fun addsAndRemovesLinks() = runTest {
        val stub = GitLabStub(listOf(stubItem(1), stubItem(2)))
        val tracker = stubbed(stub)
        tracker.addLink(1, 2, LinkType.BLOCKS)
        assertEquals(
            """{"target_project_id":"example-group/example-project","target_issue_iid":2,"link_type":"blocks"}""",
            GitLabStub.bodyOf(stub.writes.single()).toString(),
        )
        assertEquals(listOf(Link(1, 2, 1, LinkType.BLOCKS)), tracker.links(1))
        tracker.removeLink(1, 1)
        assertEquals(emptyList(), tracker.links(1))
        assertEquals(listOf(1L, 2L), tracker.workItems().map { it.number })
        assertEquals("work item #99 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.addLink(99, 2, LinkType.RELATES_TO) }.message)
    }

    /** providers R25: a creation sends the title and what is not empty, a change only what it gives, an empty text clearing; a missing milestone is named; a plan sends neither. */
    @Test
    fun writesMilestones() = runTest {
        val stub = GitLabStub(emptyList(), milestones = listOf(Milestone(4, "Release 1", true, "2026-03-01", "2026-06-30", "First release")))
        val tracker = stubbed(stub)
        assertEquals(Milestone(5, "Release 2", true, null, "2026-09-30"), tracker.createMilestone(MilestoneChange("Release 2", "", "2026-09-30", "")))
        assertEquals("""{"title":"Release 2","due_date":"2026-09-30"}""", GitLabStub.bodyOf(stub.writes.last()).toString())
        assertEquals("POST /api/v4/projects/example-group%2Fexample-project/milestones", stub.writes.last().let { "${it.method.value} ${it.url.encodedPath}" })

        assertEquals(Milestone(4, "Release 1.1", false, null, "2026-07-15", ""), tracker.updateMilestone(4, MilestoneChange("Release 1.1", "", "2026-07-15", "", open = false)))
        assertEquals(
            """{"title":"Release 1.1","start_date":"","due_date":"2026-07-15","description":"","state_event":"close"}""",
            GitLabStub.bodyOf(stub.writes.last()).toString(),
        )
        assertEquals("PUT /api/v4/projects/example-group%2Fexample-project/milestones/4", stub.writes.last().let { "${it.method.value} ${it.url.encodedPath}" })
        assertEquals(Milestone(4, "Release 1.1", true, null, "2026-07-15", ""), tracker.updateMilestone(4, MilestoneChange(open = true)))
        assertEquals("""{"state_event":"activate"}""", GitLabStub.bodyOf(stub.writes.last()).toString())
        assertEquals("milestone 99 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.updateMilestone(99, MilestoneChange("x")) }.message)

        val sent = stub.writes.size
        val plan = mutableListOf<PlannedWrite>()
        val planning = stubbed(stub, plan)
        assertEquals(Milestone(0, "Release 3", true, "2026-10-01", null, "Notes"), planning.createMilestone(MilestoneChange("Release 3", "2026-10-01", "", "Notes")))
        assertEquals(Milestone(4, "Release 1.1", true, null, "2026-07-15", ""), planning.updateMilestone(4, MilestoneChange(title = "Other")))
        assertEquals("milestone 99 was not found (HTTP 404)", assertFailsWith<TrackerException> { planning.updateMilestone(99, MilestoneChange("x")) }.message)
        assertEquals(listOf("POST", "PUT", "PUT"), plan.map { it.method })
        assertEquals(sent, stub.writes.size)
    }

    /** providers R27: a label is created with its colour, renamed and deleted by its encoded name, the work items following; a missing label is named; a plan sends nothing. */
    @Test
    fun writesLabels() = runTest {
        fake.addProject(PROJECT, listOf(WorkItem(1, "Item 1", WorkItemState.OPEN, "", labels = listOf("theme:a", "theme:a:b", "other"))))
        val tracker = tracker()
        val labels = "/api/v4/projects/example-group%2Fexample-project/labels"
        fun last() = fake.writes.last().let { "${it.method} ${it.path} ${it.body}" }

        assertEquals(Label(4, "theme:new", "#6699cc", true), tracker.createLabel("theme:new", "#6699cc"))
        assertEquals("""POST $labels {"name":"theme:new","color":"#6699cc"}""", last())
        assertEquals(listOf("theme:a", "theme:a:b", "other", "theme:new"), fake.labels(PROJECT))
        assertEquals("the tracker answered HTTP 409", assertFailsWith<TrackerException> { tracker.createLabel("Theme:New", "#000000") }.message)

        tracker.renameLabel("theme:a:b", "theme:a/c d")
        assertEquals("""PUT $labels/theme%3Aa%3Ab {"new_name":"theme:a/c d"}""", last())
        assertEquals(listOf("theme:a", "theme:a/c d", "other"), fake.workItem(PROJECT, 1).labels)
        tracker.renameLabel("theme:a/c d", "theme:a:c")
        assertEquals("""PUT $labels/theme%3Aa%2Fc%20d {"new_name":"theme:a:c"}""", last())

        tracker.deleteLabel("theme:a:c")
        assertEquals("DELETE $labels/theme%3Aa%3Ac null", last())
        assertEquals(listOf("theme:a", "other"), fake.workItem(PROJECT, 1).labels)
        assertEquals(listOf("theme:a", "other", "theme:new"), fake.labels(PROJECT))
        assertEquals("label gone was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.renameLabel("gone", "x") }.message)
        assertEquals("label gone was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.deleteLabel("gone") }.message)

        val sent = fake.writes.size
        val plan = mutableListOf<PlannedWrite>()
        val planning = GitLabTracker(API, PROJECT, TOKEN, client, plan = plan)
        assertEquals(Label(0, "theme:later", "#112233", true), planning.createLabel("theme:later", "#112233"))
        planning.renameLabel("theme:a", "theme:z")
        planning.deleteLabel("other")
        assertEquals(listOf("POST $labels", "PUT $labels/theme%3Aa", "DELETE $labels/other"), plan.map { "${it.method} ${it.path}" })
        assertEquals(sent, fake.writes.size)
        assertEquals(listOf("theme:a", "other", "theme:new"), fake.labels(PROJECT))
    }

    /** providers R12: the live text, re-read just before, is guarded with GitLab's upload paths; a refusal sends nothing. */
    @Test
    fun guardsADescriptionAgainstTheLiveText() = runTest {
        val upload = "/uploads/0123456789abcdef0123456789abcdef/plan.png"
        val read = "See $upload\nTeam line"
        val stub = GitLabStub(listOf(stubItem(1, read)))
        val tracker = stubbed(stub)
        val lost = assertFailsWith<TrackerException> { tracker.update(1, WorkItemChange("Team line")) }.message
        assertEquals("The description is not written, as it would lose content: attachments would disappear: plan.png; team lines would disappear: \"See $upload\"", lost)
        stub.items[1] = stub.items[1]!!.copy(description = "$read\nAdded by a colleague") // written after the caller read it
        val stale = assertFailsWith<TrackerException> { tracker.update(1, WorkItemChange("$read\nmore")) }.message
        assertEquals("The description is not written, as it would lose content: team lines would disappear: \"Added by a colleague\"", stale)
        assertEquals(listOf("GET", "GET"), stub.requests.map { it.method.value })
        tracker.update(1, WorkItemChange("$read\nAdded by a colleague\nmore"))
        assertEquals(listOf("GET", "GET", "GET", "PUT"), stub.requests.map { it.method.value })
        stub.requests.clear()
        val bare = GitLabTracker(API, PROJECT, TOKEN, stub.client)
        assertEquals("description writes need the managed regions of the profile", assertFailsWith<TrackerException> { bare.update(1, WorkItemChange(read)) }.message)
        assertEquals(0, stub.requests.size)
    }

    /**
     * providers R28: the family is asked in one query, its comments those of people, with the author's name, else the username; a missing work item, more
     * children than a page and an answer of errors are said; the query is a read for the lock and for a plan, and nothing but a query is sent.
     */
    @Test
    fun readsAFamilyThroughTheQueryEndpoint() = runTest {
        var answer = """
            {"data":{"project":{"workItems":{"nodes":[{"iid":"12","title":"Spring","state":"OPEN","widgets":[{},{"description":"d"},
              {"discussions":{"nodes":[
                {"notes":{"nodes":[{"system":true,"body":"changed the milestone"},{"system":false,"body":"Hi","createdAt":"2026-03-02T10:15:00Z","author":{"name":"Ana Example","username":"ana"}}]}},
                {"notes":{"nodes":[{"system":false,"body":"Ok","author":{"name":null,"username":"ben"}},{"body":"Unsigned","author":null}]}}]}},
              {"children":{"pageInfo":{"hasNextPage":false},"nodes":[{"iid":"13","title":"Export","state":"CLOSED","widgets":[{"description":null}]}]}}]}]}}}}
        """.trimIndent()
        val sent = mutableListOf<HttpRequestData>()
        val queries = HttpClient(MockEngine { request -> sent += request; respond(answer, HttpStatusCode.OK, HeadersBuilder().apply { append("Content-Type", "application/json") }.build()) })
        val plan = mutableListOf<PlannedWrite>()
        val tracker = GitLabTracker(API, PROJECT, TOKEN, queries, retries = 0, plan = plan)
        val family = WorkItemFamily(
            FamilyItem(12, "Spring", "d", WorkItemState.OPEN, listOf(HumanComment("Ana Example", "Hi", "2026-03-02T10:15:00Z"), HumanComment("ben", "Ok"), HumanComment("", "Unsigned"))),
            listOf(FamilyItem(13, "Export", "", WorkItemState.CLOSED)),
        )
        // A role without capability reads it, and a plan does not record it.
        assertEquals(family, withContext(CurrentRole(emptySet())) { tracker.family(12) })
        assertEquals(emptyList(), plan)
        val request = sent.single()
        assertEquals("POST https://gitlab.example.org/api/graphql $TOKEN", "${request.method.value} ${request.url} ${request.headers["PRIVATE-TOKEN"]}")
        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
        assertEquals(GitLabTracker.FAMILY_QUERY, body["query"]!!.jsonPrimitive.content)
        assertTrue(GitLabTracker.FAMILY_QUERY.startsWith("query Family(") && "mutation" !in GitLabTracker.FAMILY_QUERY)
        assertEquals("""{"fullPath":"example-group/example-project","iid":"12"}""", body["variables"].toString())
        assertEquals(listOf("/api/graphql"), GitLabTracker.READ_ONLY_PATHS)

        answer = """{"data":{"project":{"workItems":{"nodes":[]}}}}"""
        assertEquals("work item #99 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.family(99) }.message)
        answer = """{"data":{"project":null}}"""
        assertEquals("work item #99 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.family(99) }.message)
        answer = """{"data":{"project":{"workItems":{"nodes":[{"iid":"12","title":"Spring","widgets":[{"children":{"pageInfo":{"hasNextPage":true},"nodes":[]}}]}]}}}}"""
        assertEquals("more than 100 children of work item #12: not supported by this version", assertFailsWith<TrackerException> { tracker.family(12) }.message)
        answer = """{"errors":[{"message":"Field 'workItems' doesn't exist"}],"data":null}"""
        assertEquals("unexpected answer from the tracker: the query endpoint answered: Field 'workItems' doesn't exist", assertFailsWith<TrackerException> { tracker.family(12) }.message)

        val before = sent.size
        assertFailsWith<IllegalArgumentException> { tracker.query("mutation { destroy }", buildJsonObject {}) }
        assertEquals(before, sent.size)

        // The synthetic tracker answers the same query, and counts no write attempt.
        fake.addProject(PROJECT, items(1L..2L))
        fake.setFamily(PROJECT, family.copy(parent = family.parent.copy(number = 1)))
        assertEquals(family.copy(parent = family.parent.copy(number = 1)), tracker().family(1))
        assertEquals(WorkItemFamily(FamilyItem(2, "Item 2", "", WorkItemState.CLOSED)), tracker().family(2))
        assertEquals("work item #9 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker().family(9) }.message)
        assertEquals(0, fake.writeAttempts)
    }

    /**
     * providers R31: the hierarchy is read page after page through the query endpoint, each work item with its parent when the parent is of the project;
     * more than 10,000 work items and an answer of errors are said.
     */
    @Test
    fun readsTheHierarchyThroughTheQueryEndpoint() = runTest {
        val pages = mutableMapOf(
            "null" to """
                {"data":{"project":{"workItems":{"pageInfo":{"hasNextPage":true,"endCursor":"c1"},"nodes":[
                  {"iid":"1","title":"Parent","state":"OPEN","webUrl":"https://gitlab.example.org/example-group/example-project/-/issues/1","widgets":[{"type":"LABELS"},{"parent":null}]},
                  {"iid":"2","title":"Child","state":"CLOSED","webUrl":"https://gitlab.example.org/example-group/example-project/-/issues/2",
                   "widgets":[{"parent":{"iid":"1","webUrl":"https://gitlab.example.org/example-group/example-project/-/issues/1"}}]},
                  {"iid":"x","title":"Not a number"}]}}}}
            """.trimIndent(),
            "\"c1\"" to """
                {"data":{"project":{"workItems":{"pageInfo":{"hasNextPage":false,"endCursor":"c2"},"nodes":[
                  {"iid":"3","title":"Under an epic","state":"OPEN","webUrl":"https://gitlab.example.org/example-group/example-project/-/issues/3",
                   "widgets":[{"parent":{"iid":"1","webUrl":"https://gitlab.example.org/groups/example-group/-/epics/1"}}]},
                  {"iid":"4","title":"Task","state":"OPEN","webUrl":"https://gitlab.example.org/example-group/example-project/-/work_items/4",
                   "widgets":[{"parent":{"iid":"2","webUrl":"https://gitlab.example.org/example-group/example-project/-/issues/2"}}]},
                  {"iid":"5","title":"No address","widgets":[{"parent":{"iid":"1"}}]}]}}}}
            """.trimIndent(),
        )
        val sent = mutableListOf<HttpRequestData>()
        val queries = HttpClient(
            MockEngine { request ->
                sent += request
                val after = Json.parseToJsonElement((request.body as TextContent).text).jsonObject["variables"]!!.jsonObject["after"].toString()
                respond(pages[after] ?: pages.getValue("*"), HttpStatusCode.OK, HeadersBuilder().apply { append("Content-Type", "application/json") }.build())
            },
        )
        val plan = mutableListOf<PlannedWrite>()
        val tracker = GitLabTracker(API, PROJECT, TOKEN, queries, retries = 0, plan = plan)
        val base = "https://gitlab.example.org/example-group/example-project/-"
        assertEquals(
            listOf(
                HierarchyItem(1, null, "Parent", WorkItemState.OPEN, "$base/issues/1"),
                HierarchyItem(2, 1, "Child", WorkItemState.CLOSED, "$base/issues/2"),
                // The parent is an item of the group: its number is not one of the project.
                HierarchyItem(3, null, "Under an epic", WorkItemState.OPEN, "$base/issues/3"),
                HierarchyItem(4, 2, "Task", WorkItemState.OPEN, "$base/work_items/4"),
                // Without an address to compare, the parent is kept.
                HierarchyItem(5, 1, "No address", WorkItemState.OPEN, ""),
            ),
            withContext(CurrentRole(emptySet())) { tracker.hierarchy() },
        )
        assertEquals(emptyList(), plan)
        assertEquals(2, sent.size)
        val body = Json.parseToJsonElement((sent.last().body as TextContent).text).jsonObject
        assertEquals("POST https://gitlab.example.org/api/graphql", "${sent.last().method.value} ${sent.last().url}")
        assertEquals(GitLabTracker.HIERARCHY_QUERY, body["query"]!!.jsonPrimitive.content)
        assertTrue(GitLabTracker.HIERARCHY_QUERY.startsWith("query Hierarchy(") && "mutation" !in GitLabTracker.HIERARCHY_QUERY)
        assertEquals("""{"fullPath":"example-group/example-project","after":"c1"}""", body["variables"].toString())

        // A tracker that always has a next page: the read stops at its bound.
        sent.clear()
        pages.clear()
        pages["*"] = """{"data":{"project":{"workItems":{"pageInfo":{"hasNextPage":true,"endCursor":"again"},"nodes":[{"iid":"1"}]}}}}"""
        assertEquals("more than 10,000 work items: not supported by this version", assertFailsWith<TrackerException> { tracker.hierarchy() }.message)
        assertEquals(100, sent.size)
        pages["*"] = """{"errors":[{"message":"Field 'workItems' doesn't exist"}]}"""
        assertEquals("unexpected answer from the tracker: the query endpoint answered: Field 'workItems' doesn't exist", assertFailsWith<TrackerException> { tracker.hierarchy() }.message)
        pages["*"] = """{"data":{"project":null}}"""
        assertEquals(emptyList(), tracker.hierarchy())

        // Against the synthetic tracker: the items of the project and its tasks, each with its parent.
        fake.addProject(PROJECT, (1L..3L).map { WorkItem(it, "Item $it", if (it == 2L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$it") })
        fake.setParent(PROJECT, 2, 1)
        fake.setParent(PROJECT, 3, 1, "https://gitlab.example.org/groups/example-group/-/epics/1")
        fake.addTask(PROJECT, HierarchyItem(40, 2, "Task", WorkItemState.OPEN))
        assertEquals(
            listOf(1L to null, 2L to 1L, 3L to null, 40L to 2L),
            tracker().hierarchy().map { it.number to it.parent },
        )
        assertEquals(0, fake.writeAttempts)
    }

    /**
     * providers R50: the parent of each work item, in the project, in another or in a group, what blocks it and what it blocks, each with its
     * title and its state, read page after page through the query endpoint; one that the token may not read has no address, a link "relates to"
     * is given apart, and more than 100 links of a work item are refused.
     */
    @Test
    fun readsTheNativeLinksThroughTheQueryEndpoint() = runTest {
        val lib = "https://gitlab.example.org/example-group/example-library/-/work_items"
        val epic = "https://gitlab.example.org/groups/example-group/-/epics/1"
        fun linked(type: String, number: Int, state: String) = """{"linkType":"$type","workItem":{"title":"Item $number","state":"$state","webUrl":"$lib/$number"}}"""
        fun links(vararg nodes: String, more: Boolean = false) = """{"linkedItems":{"pageInfo":{"hasNextPage":$more},"nodes":[${nodes.joinToString(",")}]}}"""
        fun answer(vararg nodes: String) = """{"data":{"project":{"workItems":{"pageInfo":{"hasNextPage":false,"endCursor":null},"nodes":[${nodes.joinToString(",")}]}}}}"""
        var said = answer(
            """{"iid":"1","widgets":[{},{"parent":{"title":"Epic","state":"OPEN","webUrl":"$epic"}},${links(
                linked("is_blocked_by", 7, "CLOSED"), """{"linkType":"is_blocked_by","workItem":null}""", linked("blocks", 8, "OPEN"), linked("relates_to", 9, "OPEN"),
            )}]}""",
            """{"iid":"2","widgets":[{"parent":null},${links(linked("relates_to", 9, "OPEN"))}]}""",
            """{"iid":"x","widgets":[{"parent":{"title":"No number","state":"OPEN","webUrl":"$lib/1"}}]}""",
        )
        val sent = mutableListOf<HttpRequestData>()
        val queries = HttpClient(MockEngine { request -> sent += request; respond(said, HttpStatusCode.OK, HeadersBuilder().apply { append("Content-Type", "application/json") }.build()) })
        val plan = mutableListOf<PlannedWrite>()
        val tracker = GitLabTracker(API, PROJECT, TOKEN, queries, retries = 0, plan = plan)
        val blocked = listOf(LinkedItem("$lib/7", "Item 7", WorkItemState.CLOSED), LinkedItem())
        val related = listOf(LinkedItem("$lib/9", "Item 9", WorkItemState.OPEN))
        assertEquals(
            listOf(NativeLinks(1, LinkedItem(epic, "Epic", WorkItemState.OPEN), blocked, listOf(LinkedItem("$lib/8", "Item 8", WorkItemState.OPEN)), related), NativeLinks(2, relatesTo = related)),
            withContext(CurrentRole(emptySet())) { tracker.nativeLinks() },
        )
        assertEquals(emptyList(), plan)
        val body = Json.parseToJsonElement((sent.single().body as TextContent).text).jsonObject
        assertEquals(GitLabTracker.NATIVE_LINKS_QUERY, body["query"]!!.jsonPrimitive.content)
        assertTrue(GitLabTracker.NATIVE_LINKS_QUERY.startsWith("query NativeLinks(") && "mutation" !in GitLabTracker.NATIVE_LINKS_QUERY)
        said = answer("""{"iid":"3","widgets":[${links(more = true)}]}""")
        assertEquals("more than 100 links of work item #3: not supported by this version", assertFailsWith<TrackerException> { tracker.nativeLinks() }.message)

        // Against the synthetic tracker, which pages its answers by 100.
        fake.addProject(PROJECT, (1L..230L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "") })
        val last = NativeLinks(230, LinkedItem("$lib/8", "Item 8", WorkItemState.OPEN), blocked)
        fake.setNativeLinks(PROJECT, last)
        assertEquals(listOf(last), tracker().nativeLinks())
        fake.failingQueries = setOf("NativeLinks")
        assertEquals("unexpected answer from the tracker: the query endpoint answered: the field of NativeLinks does not exist", assertFailsWith<TrackerException> { tracker().nativeLinks() }.message)
    }

    /** providers R54: what each moved issue became, over two pages, one that did not move left out, and a refusal of the query. */
    @Test
    fun readsTheMovedWorkItems() = runTest {
        fake.addProject(PROJECT, (1L..130L).map { WorkItem(it, "Item $it", WorkItemState.CLOSED, "") })
        fake.setMoved(PROJECT, 2, "https://gitlab.example.org/example-group/example-library/-/issues/7")
        fake.setMoved(PROJECT, 130, "https://gitlab.example.org/elsewhere/tool/-/issues/1")
        assertEquals(
            mapOf(2L to "https://gitlab.example.org/example-group/example-library/-/issues/7", 130L to "https://gitlab.example.org/elsewhere/tool/-/issues/1"),
            tracker().movedItems(),
        )
        assertTrue(GitLabTracker.MOVED_QUERY.startsWith("query MovedItems(") && "mutation" !in GitLabTracker.MOVED_QUERY)
        fake.failingQueries = setOf("MovedItems")
        assertEquals("unexpected answer from the tracker: the query endpoint answered: the field of MovedItems does not exist", assertFailsWith<TrackerException> { tracker().movedItems() }.message)
    }

    /**
     * providers R32: the comments people wrote among the last notes of each work item, the earliest first, read page
     * after page through the query endpoint, with the time these notes start at when the tracker gave as many as it
     * gives; the last comment of a work item is the latest of them, the one listed last among equal times.
     */
    @Test
    fun readsTheLastCommentsThroughTheQueryEndpoint() = runTest {
        val answer = """
            {"data":{"project":{"issues":{"pageInfo":{"hasNextPage":false,"endCursor":null},"nodes":[
              {"iid":"1","notes":{"nodes":[
                {"system":false,"body":"First","createdAt":"2026-03-01T10:00:00Z","author":{"name":"Ana Example","username":"ana"}},
                {"system":false,"body":"Latest","createdAt":"2026-03-03T10:00:00Z","author":{"name":null,"username":"ben"}},
                {"system":true,"body":"changed the milestone","createdAt":"2026-03-04T10:00:00Z","author":{"name":"Ana Example","username":"ana"}},
                {"system":false,"body":"Earlier, listed last","createdAt":"2026-03-02T10:00:00Z","author":null}]}},
              {"iid":"2","notes":{"nodes":[{"system":true,"body":"closed","createdAt":"2026-03-04T10:00:00Z"}]}},
              {"iid":"3","notes":{"nodes":[]}},
              {"iid":"4","notes":{"nodes":[
                {"system":false,"body":"Same date, first","createdAt":"2026-03-05T10:00:00Z","author":{"name":"Ana Example"}},
                {"system":false,"body":"Same date, last","createdAt":"2026-03-05T10:00:00Z","author":{"name":"Cleo Example"}}]}},
              {"iid":"x","notes":{"nodes":[{"system":false,"body":"No number"}]}}]}}}}
        """.trimIndent()
        val sent = mutableListOf<HttpRequestData>()
        val queries = HttpClient(MockEngine { request -> sent += request; respond(answer, HttpStatusCode.OK, HeadersBuilder().apply { append("Content-Type", "application/json") }.build()) })
        val plan = mutableListOf<PlannedWrite>()
        val tracker = GitLabTracker(API, PROJECT, TOKEN, queries, retries = 0, plan = plan)
        val recent = withContext(CurrentRole(emptySet())) { tracker.recentComments() }
        assertEquals(
            mapOf(1L to HumanComment("ben", "Latest", "2026-03-03T10:00:00Z"), 4L to HumanComment("Cleo Example", "Same date, last", "2026-03-05T10:00:00Z")),
            latestComments(recent),
        )
        // Every work item is answered, with what people wrote, by time: the notes of the tracker itself are left out.
        assertEquals(setOf(1L, 2L, 3L, 4L), recent.keys)
        assertEquals(listOf("First", "Earlier, listed last", "Latest"), recent.getValue(1).comments.map { it.body })
        assertEquals(listOf("", "ben", "Ana Example").sorted(), recent.getValue(1).comments.map { it.author }.sorted())
        assertEquals(RecentComments(emptyList()), recent.getValue(2))
        assertEquals(listOf("Same date, first", "Same date, last"), recent.getValue(4).comments.map { it.body })
        // Fewer notes than the 20 asked: they are all the notes of the work item.
        assertEquals(listOf(null, null, null, null), recent.values.map { it.since })
        assertEquals(emptyList(), plan)
        val body = Json.parseToJsonElement((sent.single().body as TextContent).text).jsonObject
        assertEquals(GitLabTracker.LAST_COMMENTS_QUERY, body["query"]!!.jsonPrimitive.content)
        assertTrue(GitLabTracker.LAST_COMMENTS_QUERY.startsWith("query LastComments(") && "mutation" !in GitLabTracker.LAST_COMMENTS_QUERY)
        assertEquals("""{"fullPath":"example-group/example-project","after":null}""", body["variables"].toString())

        // Against the synthetic tracker, which pages its answers by 100.
        fake.addProject(PROJECT, (1L..230L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "") })
        fake.setNotes(PROJECT, 7, HumanComment("Ana Example", "Hello", "2026-03-01T10:00:00Z") to false, HumanComment("Ana Example", "closed", "2026-03-02T10:00:00Z") to true)
        fake.setNotes(PROJECT, 230, HumanComment("Ben Example", "Last page", "2026-03-06T10:00:00Z") to false)
        val real = tracker()
        assertEquals(mapOf(7L to HumanComment("Ana Example", "Hello", "2026-03-01T10:00:00Z"), 230L to HumanComment("Ben Example", "Last page", "2026-03-06T10:00:00Z")), latestComments(real.recentComments()))
        // A work item with 20 notes or more: what is answered starts at the earliest of the 20 last ones.
        fake.setNotes(PROJECT, 8, *(1..25).map { HumanComment("Ana Example", "Note $it", "2026-03-${it.toString().padStart(2, '0')}T10:00:00Z") to (it % 2 == 0) }.toTypedArray())
        val many = real.recentComments().getValue(8)
        assertEquals("2026-03-06T10:00:00Z", many.since)
        assertEquals((7..25 step 2).map { "Note $it" }, many.comments.map { it.body })
        assertEquals(230, real.hierarchy().size)
        fake.failingQueries = setOf("LastComments")
        assertEquals("unexpected answer from the tracker: the query endpoint answered: the field of LastComments does not exist", assertFailsWith<TrackerException> { real.recentComments() }.message)
        assertEquals(230, real.hierarchy().size)
    }

    /** providers R29: a file is read by its address, with the token at the tracker's address only; a failure is the error of its status. */
    @Test
    fun readsAnAttachment() = runTest {
        val bytes = byteArrayOf(-119, 80, 78, 71, 0, 1, 2)
        fake.addProject(PROJECT, items(1L..1L))
        fake.addUpload(PROJECT, "/uploads/0123456789abcdef0123456789abcdef/screen shot.png", bytes)
        val upload = "$API/projects/example-group%2Fexample-project/uploads/0123456789abcdef0123456789abcdef/screen%20shot.png"
        assertEquals(bytes.toList(), tracker().attachment(upload).toList())
        assertEquals(TOKEN, requests.last().headers["PRIVATE-TOKEN"])
        assertEquals("the tracker answered HTTP 404", assertFailsWith<TrackerException> { tracker().attachment(upload.replace("screen", "other")) }.message)

        // Another host, another port or another scheme is not the tracker: no token goes there.
        for (elsewhere in listOf("https://cdn.example.org/logo.png", "https://gitlab.example.org:8443/logo.png", "http://gitlab.example.org/logo.png")) {
            assertEquals("the tracker answered HTTP 401", assertFailsWith<TrackerException> { tracker().attachment(elsewhere) }.message)
            assertEquals(elsewhere to null, requests.last().let { "${it.url}" to it.headers["PRIVATE-TOKEN"] })
        }
        assertEquals(0, fake.writeAttempts)
    }

    /** providers R14: every write is locked by role, one of another method than GET to a path that is not the query endpoint included. */
    @Test
    fun locksEveryWriteItSends() = runTest {
        val stub = GitLabStub(listOf(stubItem(1, "Line"), stubItem(2)), links = mapOf(1L to listOf(Link(21, 2, 1, LinkType.RELATES_TO))))
        val tracker = stubbed(stub)
        withContext(CurrentRole(emptySet())) {
            val writes = listOf<suspend () -> Unit>(
                { tracker.update(1, WorkItemChange("Line\nmore")) },
                { tracker.addLink(1, 2, LinkType.RELATES_TO) },
                { tracker.removeLink(1, 21) },
                { tracker.send(HttpMethod.Post, "https://gitlab.example.org/api/v4/projects/1/graphql") },
            )
            for (write in writes) assertTrue(assertFailsWith<TrackerException> { write() }.message!!.startsWith("the current role may not write"))
        }
        assertEquals(emptyList(), stub.writes)
    }

    /** providers R15: with a plan, writes are recorded as method, path and body, never sent; no backup; the live item answers. */
    @Test
    fun plansWritesWithoutSendingThem() = runTest {
        val stub = GitLabStub(listOf(stubItem(1, "Team line"), stubItem(2)), links = mapOf(1L to listOf(Link(21, 2, 1, LinkType.RELATES_TO))))
        val plan = mutableListOf<PlannedWrite>()
        val tracker = stubbed(stub, plan)
        assertEquals(stubItem(1, "Team line"), tracker.update(1, WorkItemChange("Team line\nmore", addLabels = listOf("a"))))
        tracker.addLink(1, 2, LinkType.IS_BLOCKED_BY)
        tracker.removeLink(1, 21)
        val project = "/api/v4/projects/example-group%2Fexample-project/issues"
        assertEquals(
            listOf(
                PlannedWrite("PUT", "$project/1", Json.parseToJsonElement("""{"description":"Team line\nmore","add_labels":"a"}""").jsonObject),
                PlannedWrite(
                    "POST", "$project/1/links",
                    Json.parseToJsonElement("""{"target_project_id":"example-group/example-project","target_issue_iid":2,"link_type":"is_blocked_by"}""").jsonObject,
                ),
                PlannedWrite("DELETE", "$project/1/links/21", null),
            ),
            plan,
        )
        assertFailsWith<TrackerException> { tracker.update(1, WorkItemChange("")) }
        withContext(CurrentRole(emptySet())) { assertFailsWith<TrackerException> { tracker.update(2, WorkItemChange(milestoneId = 3)) } }
        assertEquals(3, plan.size)
        assertEquals(emptyList(), stub.writes)
        assertEquals(emptyList(), backups)
        assertFalse(TOKEN in plan.toString())
    }

    /** providers R26: the comments are read over every page with their system flag, a comment is added in one request, planned and locked like any write, and a missing work item is named. */
    @Test
    fun readsAndAddsComments() = runTest {
        val stub = GitLabStub(listOf(stubItem(1), stubItem(2)))
        stub.comments[1] = (MutableList(100) { Comment("comment $it") } + Comment("changed the labels", system = true)).toMutableList()
        val tracker = stubbed(stub)
        val read = tracker.comments(1)
        assertEquals(101, read.size)
        assertEquals(listOf(Comment("comment 0"), Comment("changed the labels", system = true)), listOf(read.first(), read.last()))
        assertEquals(emptyList(), tracker.comments(2))
        val notes = "/api/v4/projects/example-group%2Fexample-project/issues/2/notes"
        assertEquals("$notes?per_page=100&page=1", stub.requests.last().url.let { "${it.encodedPath}?${it.encodedQuery}" })

        tracker.addComment(2, "A reminder\n<!-- hidden -->")
        assertEquals(listOf("POST $notes"), stub.writes.map { "${it.method.value} ${it.url.encodedPath}" })
        assertEquals(Json.parseToJsonElement("""{"body":"A reminder\n<!-- hidden -->"}""").jsonObject, GitLabStub.bodyOf(stub.writes.single()))
        assertEquals(listOf(Comment("A reminder\n<!-- hidden -->")), tracker.comments(2))
        assertEquals("work item #9 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.comments(9) }.message)
        assertEquals("work item #9 was not found (HTTP 404)", assertFailsWith<TrackerException> { tracker.addComment(9, "x") }.message)

        val plan = mutableListOf<PlannedWrite>()
        stubbed(stub, plan).addComment(1, "planned")
        assertEquals(listOf(PlannedWrite("POST", notes.replace("/2/", "/1/"), Json.parseToJsonElement("""{"body":"planned"}""").jsonObject)), plan)
        withContext(CurrentRole(emptySet())) {
            assertTrue(assertFailsWith<TrackerException> { tracker.addComment(1, "locked") }.message!!.startsWith("the current role may not write"))
        }
        assertEquals(101, tracker.comments(1).size)
        assertEquals(2, stub.writes.size)
    }
}
