package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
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
        val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["X-Redmine-API-Key"])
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

    /** providers R19: only GET requests, each with the key in its header and to the configured host; a redirection is refused, not followed. */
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
        assertTrue(message().startsWith("unexpected answer from the tracker: "))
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
        )
        assertEquals(Request(1), RedmineTracker(API, KEY, failing(2), retries = 2).request(1))
        assertEquals(3, calls)
        calls = 0
        val refused = failure { RedmineTracker(API, KEY, failing(9), retries = 1).request(1) }
        assertEquals(2, calls)
        assertEquals("cannot reach requests.example.org: Connection refused", refused.message.also { messages += it!! })
        assertEquals(ErrorDescription.Network("connect", "$API/issues/1.json", "Connection refused"), refused.description)
        calls = 0
        val silent = failure { RedmineTracker(API, KEY, failing(9) { HttpRequestTimeoutException(it.url.toString(), 20_000) }).request(1) }
        assertEquals(1, calls)
        assertEquals("timeout", (silent.description as ErrorDescription.Network).error)
        assertTrue(silent.message!!.startsWith("cannot reach requests.example.org: ").also { messages += silent.message!! })
        requests.clear()
        fake.fault = Fault.Status(502)
        failure { tracker().request(1) }
        assertEquals(1, requests.size)
        assertFailsWith<IllegalArgumentException> { RedmineTracker(API, KEY, client, retries = -1) }

        assertEquals(10, messages.size)
        assertFalse(messages.any { KEY in it })
        assertEquals(0, fake.writeAttempts)
    }
}
