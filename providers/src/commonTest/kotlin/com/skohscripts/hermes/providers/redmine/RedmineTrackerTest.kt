package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.providers.sayingTo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val KEY = "RECOGNISABLE-test-key"
private const val API = "https://requests.example.org/tracker"

/** [fake] in memory behind Ktor's MockEngine: no socket; [seen] receives each request. */
internal fun redmineClient(fake: FakeRedmine, seen: (HttpRequestData) -> Unit = {}) = HttpClient(
    MockEngine { request ->
        seen(request)
        val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
        val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["X-Redmine-API-Key"], (request.body as? TextContent)?.text)
        val headers = HeadersBuilder().apply {
            answer.headers.forEach { (name, value) -> append(name, value) }
            append("Content-Type", "application/json")
        }.build()
        respond(answer.body, HttpStatusCode.fromValue(answer.status), headers)
    },
)

class RedmineTrackerTest {
    private val fake = FakeRedmine(KEY)
    private val requests = mutableListOf<HttpRequestData>()
    private val client = redmineClient(fake) { requests += it }

    private fun tracker(key: String = KEY) = RedmineTracker(API, key, client)

    /** A connector answered by [bodies], one per request to the path that ends with the key. */
    private fun answering(bodies: Map<String, String>) = RedmineTracker(
        API,
        KEY,
        HttpClient(MockEngine { request -> respond(bodies.getValue(request.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK) }),
    )

    private suspend fun failure(read: suspend () -> Any) = assertFailsWith<TrackerException> { read() }

    /** providers R17: every field of a request is read; what the tracker leaves out is empty or absent; a field with several values, a nameless one and a plain-text status decode. */
    @Test
    fun readsEveryFieldOfARequest() = runTest {
        val full = Request(101, "Export the report", "In progress", "Batch A", "1.2", "2026-03-05T08:00:00Z", "2026-03-02T10:00:00Z", "The body", mapOf("Site" to "North", "Cost" to ""))
        fake.addRequest(full)
        assertEquals(full, tracker().request(101))
        assertEquals("/tracker/issues/101.json", requests.single().url.encodedPath)
        assertTrue(requests.single().url.parameters.isEmpty())

        val raw = answering(
            mapOf(
                "7.json" to """{"issue": {"id": 7}}""",
                "8.json" to """{"issue": {"id": 8, "subject": null, "status": "Open", "project": {"id": 3}, "fixed_version": null, "closed_on": null,
                    "description": null, "custom_fields": [
                    {"id": 1, "name": "Sites", "value": ["North", "South"]}, {"id": 2, "name": "Cost", "value": null}, {"id": 3, "value": "nameless"},
                    {"id": 4, "name": "Rank", "value": 3}, {"id": 5, "name": "Twice", "value": "first"}, {"id": 6, "name": "Twice", "value": "last"},
                    {"id": 7, "name": "Empty", "value": []}, "odd"]}}""",
            ),
        )
        assertEquals(Request(7), raw.request(7))
        assertEquals(
            Request(8, status = "Open", customFields = mapOf("Sites" to "North, South", "Cost" to "", "Rank" to "3", "Twice" to "last", "Empty" to "")),
            raw.request(8),
        )
    }

    /** providers R18: the leaves of the tree, depth first in the tracker's order, never the request itself, stopping five levels below it. */
    @Test
    fun readsTheLeavesOfTheSubRequestTree() = runTest {
        // 1 has 2 (with 4 and 5) and 3; 10 is the top of a chain of seven.
        for ((id, parent) in listOf(1L to null, 2L to 1L, 3L to 1L, 5L to 2L, 4L to 2L) + (10L..16L).map { it to (it - 1).takeIf { parent -> parent >= 10 } }) {
            fake.addRequest(Request(id, "Request $id"), parent)
        }
        assertEquals(listOf(5L, 4L, 3L), tracker().leafSubRequests(1))
        assertEquals(listOf(1L, 2L, 5L, 4L, 3L), requests.map { it.url.encodedPath.substringAfterLast('/').removeSuffix(".json").toLong() })
        assertTrue(requests.all { it.url.parameters["include"] == "children" })
        assertEquals(emptyList(), tracker().leafSubRequests(3))

        // Levels 0 to 4 are read (10 to 14); 15, at level 5, is a leaf as it stands, its child unread.
        requests.clear()
        assertEquals(listOf(15L), tracker().leafSubRequests(10))
        assertEquals(5, requests.size)
        assertEquals(listOf(16L), tracker().leafSubRequests(11))

        val raw = answering(
            mapOf(
                "20.json" to """{"issue": {"id": 20, "subtasks": [{"id": 21}, {"subject": "no ID"}, {"id": 22}]}}""",
                "21.json" to """{"issue": {"id": 21, "children": []}}""",
                "22.json" to """{"issue": {"id": 22}}""",
            ),
        )
        assertEquals(listOf(21L, 22L), raw.leafSubRequests(20))
        assertEquals("request #9 was not found (HTTP 404)", failure { tracker().leafSubRequests(9) }.message)
    }

    /** providers R19: a read is a GET with the key in its header, to the configured host; a redirection is refused, not followed. */
    @Test
    fun sendsOnlyReadsWithTheKey() = runTest {
        fake.addRequest(Request(1, "Top"))
        fake.addRequest(Request(2, "Below"), parent = 1)
        tracker().request(1)
        tracker().leafSubRequests(1)
        assertEquals(3, requests.size)
        assertTrue(requests.all { it.method == HttpMethod.Get && it.headers["X-Redmine-API-Key"] == KEY && it.url.host == "requests.example.org" })
        assertEquals(0, fake.writeAttempts)

        requests.clear()
        fake.fault = Fault.Redirect("https://elsewhere.example.net/login")
        assertEquals("unexpected redirection to https://elsewhere.example.net/login", failure { tracker().request(1) }.message)
        assertEquals(listOf("requests.example.org"), requests.map { it.url.host })
    }

    /** providers R40: the change is made on the description as it is now, guarded, saved, then sent alone; nothing is sent when there is nothing to change, when the guard refuses, when the role lacks the right and without the capability; a copy that cannot be saved stops nothing. */
    @Test
    fun writesADescription() = runTest {
        val goal = "Goal, see attachment:plan.pdf and !>screen.png!"
        fake.addRequest(Request(1, "Top", "New", "Batch A", "1.2", updatedAt = "2026-03-02T10:00:00Z", description = goal, customFields = mapOf("Site" to "North")))
        val saved = mutableListOf<Pair<String, String>>()
        val writes = DescriptionWrites(Markers("<!-- S:START -->", "<!-- S:END -->"), emptyList()) { id, previous -> saved += id to previous }
        val tracker = RedmineTracker(API, KEY, client, descriptionWrites = writes)
        assertEquals(setOf(RequestCapability.SUB_REQUESTS, RequestCapability.DESCRIPTION_WRITES), tracker.capabilities)

        assertTrue(tracker.updateDescription(1) { "$it\n\nMore é" })
        val sent = requests.last()
        assertEquals(HttpMethod.Put to "/tracker/issues/1.json", sent.method to sent.url.encodedPath)
        assertEquals("""{"issue":{"description":"Goal, see attachment:plan.pdf and !>screen.png!\n\nMore é"}}""", (sent.body as TextContent).text)
        assertEquals(KEY, sent.headers["X-Redmine-API-Key"])
        assertEquals(listOf("1" to goal), saved)
        // Nothing else of the request moves but the time that Redmine sets.
        val after = tracker.request(1)
        assertEquals(Request(1, "Top", "New", "Batch A", "1.2", updatedAt = after.updatedAt, description = "$goal\n\nMore é", customFields = mapOf("Site" to "North")), after)
        assertTrue(after.updatedAt!! > "2026-03-02T10:00:00Z")

        assertFalse(tracker.updateDescription(1) { null })
        assertEquals(1, fake.writeAttempts)
        for ((new, lost) in listOf("" to "the whole description would be erased", "Goal, see !screen.png! More é" to "attachments would disappear: plan.pdf", "attachment:plan.pdf" to "attachments would disappear: screen.png")) {
            assertTrue(lost in failure { tracker.updateDescription(1) { new } }.message!!, lost)
        }
        val refusal = "the current role may not write to the tracker: it has none of the capabilities project.manage. The personal token does not change this: the role is at fault."
        withContext(CurrentRole(setOf("workItems.write", "links.write"))) { assertEquals(refusal, failure { tracker.updateDescription(1) { "$it!" } }.message) }
        assertEquals("the tracker does not support description writes", failure { tracker().updateDescription(1) { "$it!" } }.message)
        assertEquals("request #9 was not found (HTTP 404)", failure { tracker.updateDescription(9) { "$it!" } }.message)
        assertEquals(1 to 1, fake.writeAttempts to saved.size)

        withContext(CurrentRole(setOf("project.manage"))) { assertTrue(tracker.updateDescription(1) { "$it!" }) }
        val unsaved = RedmineTracker(API, KEY, client, descriptionWrites = DescriptionWrites(writes.steering, emptyList()) { _, _ -> error("the disk is full") })
        assertTrue(unsaved.updateDescription(1) { "$it!" })
        assertEquals("$goal\n\nMore é!!", fake.description(1))
        // A write is never sent twice: common code cannot tell whether the first one arrived (R7).
        var puts = 0
        val broken = HttpClient(MockEngine { request -> if (request.method == HttpMethod.Put) { puts++; error("Connection reset") } else respond("""{"issue": {"id": 1}}""") })
        assertEquals("cannot reach requests.example.org: the connection failed", failure { RedmineTracker(API, KEY, broken, descriptionWrites = writes).updateDescription(1) { "New" } }.message)
        assertEquals(1, puts)
    }

    /** providers R20: every case of the table, none holding the key, with the description of R6 and the retries of R7. */
    @Test
    fun mapsEveryErrorOfARead() = runTest {
        fake.addRequest(Request(1, "Top"))
        fake.addRequest(Request(2, "Below"), parent = 1)
        val messages = mutableListOf<String>()
        suspend fun message(read: suspend () -> Any = { tracker().request(1) }) = failure(read).message!!.also { messages += it }

        assertEquals("the token was refused (HTTP 401)", message { tracker("another-key").request(1) })
        assertEquals("request #3 was not found (HTTP 404)", message { tracker().request(3) })
        fake.fault = Fault.Status(403)
        assertEquals("access to request #1 is denied (HTTP 403)", message())
        fake.fault = Fault.Status(500)
        val status = failure { tracker().request(1) }
        assertEquals("the tracker answered HTTP 500", status.message.also { messages += it!! })
        assertEquals(ErrorDescription.Http(500, "$API/issues/1.json", """{"errors":["500"]}"""), status.description)
        fake.fault = Fault.Body("<html>Sign in</html>")
        assertEquals("unexpected answer from the tracker: a web page", message())
        // The words of the decoder and those of the engine go to the error output alone.
        val said = mutableListOf<String>()
        val unreadable = HttpClient(MockEngine { respond("{") }) { sayingTo(said) }
        assertEquals("unexpected answer from the tracker: it cannot be read", message { RedmineTracker(API, KEY, unreadable).request(1) })
        assertTrue(said.single().startsWith("unexpected answer from the tracker: ") && "JSON" in said.single(), "$said")
        said.clear()
        fake.fault = Fault.Body("[]")
        assertEquals("unexpected answer from the tracker: no issue in the answer for request #1", message())
        fake.fault = Fault.Body("""{"issue": {"id": "one"}}""")
        assertEquals("unexpected answer from the tracker: request #1 has no ID", message())
        fake.fault = null

        // A sub-request that cannot be read fails the read of the tree, under its own ID.
        val broken = answering(mapOf("30.json" to """{"issue": {"id": 30, "children": [{"id": 31}]}}""", "31.json" to "{}"))
        assertEquals("unexpected answer from the tracker: no issue in the answer for request #31", message { broken.leafSubRequests(30) })

        var calls = 0
        fun failing(times: Int, failure: (HttpRequestData) -> Throwable = { IllegalStateException("Connection refused") }) = HttpClient(
            MockEngine {
                calls++
                if (calls <= times) throw failure(it)
                respond("""{"issue": {"id": 1}}""", HttpStatusCode.OK)
            },
        ) { sayingTo(said) }
        assertEquals(Request(1), RedmineTracker(API, KEY, failing(2), retries = 2).request(1))
        assertEquals(3, calls)
        calls = 0
        val refused = failure { RedmineTracker(API, KEY, failing(9), retries = 1).request(1) }
        assertEquals(2, calls)
        assertEquals("cannot reach requests.example.org: the connection failed", refused.message.also { messages += it!! })
        assertEquals(listOf("cannot reach requests.example.org: Connection refused"), said)
        assertEquals(ErrorDescription.Network("connect", "$API/issues/1.json", "Connection refused"), refused.description)
        calls = 0
        val silent = failure { RedmineTracker(API, KEY, failing(9) { HttpRequestTimeoutException(it.url.toString(), 20_000) }).request(1) }
        assertEquals(1, calls)
        assertEquals("timeout", (silent.description as ErrorDescription.Network).error)
        assertEquals("cannot reach requests.example.org: it did not answer in time", silent.message.also { messages += it!! })
        // A key that the header cannot carry: nothing is asked, and there is nothing to describe.
        calls = 0
        val unsendable = failure { RedmineTracker(API, "left\rright", failing(0)).request(1) }
        assertEquals("the token holds a line break or another character that a request cannot carry, copy it again" to null, unsendable.message to unsendable.description)
        assertEquals(0, calls)
        requests.clear()
        fake.fault = Fault.Status(502)
        failure { tracker().request(1) }
        assertEquals(1, requests.size)
        assertFailsWith<IllegalArgumentException> { RedmineTracker(API, KEY, client, retries = -1) }

        assertEquals(11, messages.size)
        assertFalse((messages + said).any { KEY in it })
        assertEquals(0, fake.writeAttempts)
    }
}
