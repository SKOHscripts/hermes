package com.skohscripts.hermes.providers.gitlab

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TOKEN = "glpat-RECOGNISABLE-test-token"
private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class GitLabTrackerTest {
    private val fake = FakeGitLab(TOKEN)
    private val requests = mutableListOf<HttpRequestData>()

    /** The synthetic tracker in memory, behind Ktor's MockEngine: no socket. */
    private val client = HttpClient(
        MockEngine { request ->
            requests += request
            val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
            val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"])
            val headers = HeadersBuilder().apply {
                answer.headers.forEach { (name, value) -> append(name, value) }
                append("Content-Type", "application/json")
            }.build()
            respond(answer.body, HttpStatusCode.fromValue(answer.status), headers)
        },
    )

    private fun tracker(project: String = PROJECT) = GitLabTracker(API, project, TOKEN, client)

    private fun items(numbers: Iterable<Long>, title: (Long) -> String = { "Item $it" }) =
        numbers.map { WorkItem(it, title(it), if (it % 2 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$it") }

    private suspend fun failure(project: String = PROJECT) = assertFailsWith<TrackerException> { tracker(project).workItems() }.message!!

    /** skeleton R1, R20: every item of every page, open and closed, sorted by number, with zero write attempts. */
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

    /** skeleton R1: two items with the same number keep the one read last. */
    @Test
    fun keepsTheLastOfTwoDuplicates() = runTest {
        fake.addProject(PROJECT, items(listOf(5L)) { "First read" } + items(1L..150L) + items(listOf(5L)) { "Read last" })
        val read = tracker().workItems()
        assertEquals(150, read.size)
        assertEquals("Read last", read.single { it.number == 5L }.title)
    }

    /** skeleton R2: 10,000 items (100 pages) are read; one more, or pages that never end, stop with an error. */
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

    /** skeleton R2: a next page that is not after the current one stops the read instead of looping. */
    @Test
    fun stopsWhenNextPageGoesBack() = runTest {
        val looping = HttpClient(MockEngine { respond("[]", HttpStatusCode.OK, headersOf("X-Next-Page", "1")) })
        val error = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, looping).workItems() }
        assertEquals("unexpected answer from the tracker: page 1 follows page 1", error.message)
    }

    /** skeleton R3: every request carries the token in PRIVATE-TOKEN and goes to the configured API address only. */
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

    /** skeleton R3: a redirection stops the read, naming its target, and the token is never sent there. */
    @Test
    fun refusesRedirection() = runTest {
        fake.addProject(PROJECT, items(1L..3L))
        fake.fault = Fault.Redirect("https://elsewhere.example.net/api/v4/projects/1/issues")
        assertEquals("unexpected redirection to https://elsewhere.example.net/api/v4/projects/1/issues", failure())
        assertEquals(listOf("gitlab.example.org"), requests.map { it.url.host })
    }

    /** skeleton R4: the request layer refuses any method but GET before the network, and nothing is written. */
    @Test
    fun refusesAnyMethodButGet() = runTest {
        for (method in listOf(HttpMethod.Post, HttpMethod.Put, HttpMethod.Patch, HttpMethod.Delete)) {
            val error = assertFailsWith<TrackerException> { tracker().request(method, "$API/projects/1/issues") }
            assertEquals("writes are not available in this version", error.message)
        }
        assertEquals(0, requests.size)
        assertEquals(0, fake.writeAttempts)
    }

    /** One failure of the tracker and the start of its message (the whole message when [exact]). */
    private class Case(val fault: Fault?, val project: String, val message: String, val exact: Boolean = true)

    private val cases = listOf(
        Case(Fault.Status(401), PROJECT, "the token was refused (HTTP 401)"),
        Case(Fault.Status(403), PROJECT, "access to $PROJECT is denied (HTTP 403)"),
        Case(null, "example-group/unknown", "project example-group/unknown was not found (HTTP 404)"),
        Case(Fault.Redirect("https://gitlab.example.org/moved"), PROJECT, "unexpected redirection to https://gitlab.example.org/moved"),
        Case(Fault.Status(500), PROJECT, "the tracker answered HTTP 500"),
        Case(Fault.Status(204), PROJECT, "the tracker answered HTTP 204"),
        Case(Fault.Body("<html>"), PROJECT, "unexpected answer from the tracker: ", exact = false),
        Case(Fault.Body("""{"message": "a list was expected"}"""), PROJECT, "unexpected answer from the tracker: ", exact = false),
        Case(Fault.Body("""[{"iid": 1, "title": "t", "state": "opened"}]"""), PROJECT, "unexpected answer from the tracker: ", exact = false),
        Case(Fault.Body("""[{"iid": 1, "title": "t", "state": "locked", "web_url": "u"}]"""), PROJECT, "unexpected answer from the tracker: state locked of work item #1"),
    )

    private suspend fun messageOf(case: Case): String {
        fake.addProject(PROJECT, items(1L..3L))
        fake.fault = case.fault
        return failure(case.project)
    }

    private val unreachable = HttpClient(MockEngine { throw IllegalStateException("Connection refused") })

    /** skeleton R5: each failure gives the message of its row. */
    @Test
    fun mapsEveryErrorCase() = runTest {
        for (case in cases) {
            val message = messageOf(case)
            if (case.exact) assertEquals(case.message, message) else assertTrue(message.startsWith(case.message) && message.length > case.message.length, message)
        }
        assertTrue("web_url" in messageOf(cases[8]), messageOf(cases[8]))
        val error = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, unreachable).workItems() }
        assertEquals("cannot reach gitlab.example.org: Connection refused", error.message)
        val silent = HttpClient(MockEngine { throw HttpRequestTimeoutException(it.url.toString(), 20_000) })
        val timeout = assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, silent).workItems() }
        assertTrue(timeout.message!!.startsWith("cannot reach gitlab.example.org: Request timeout has expired"), timeout.message)
        assertEquals(0, fake.writeAttempts)
    }

    /** skeleton R5: no error message holds the token. */
    @Test
    fun errorsNeverContainTheToken() = runTest {
        for (case in cases) assertFalse(TOKEN in messageOf(case))
        assertFalse(TOKEN in assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, TOKEN, unreachable).workItems() }.message!!)
        assertFalse(TOKEN in assertFailsWith<TrackerException> { GitLabTracker(API, PROJECT, "wrong", client).workItems() }.message!!)
    }
}
