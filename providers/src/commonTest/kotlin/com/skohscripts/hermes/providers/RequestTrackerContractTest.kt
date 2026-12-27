package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.InMemoryRequestTracker
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import com.skohscripts.hermes.providers.redmine.redmineClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val KEY = "test-key"

/**
 * The abstraction tests of the request tracker (providers R22): each one runs on the Redmine connector, answered by
 * the synthetic Redmine, and on the in-memory connector, from the same seed.
 */
class RequestTrackerContractTest {
    private val seed = listOf(
        Request(101, "Export the report", "In progress", "Batch A", "1.2", null, "2026-03-02T10:00:00Z", "The body", mapOf("Site" to "North", "Cost" to "")),
        Request(102, "First part", "Closed", "Batch A", closedAt = "2026-03-05T08:00:00Z"),
    )
    private val fake = FakeRedmine(KEY).apply {
        addRequest(seed[0])
        addRequest(seed[1], parent = 101)
    }
    private val connectors: List<Pair<String, RequestTracker>> = listOf(
        "redmine" to RedmineTracker("https://requests.example.org", KEY, redmineClient(fake)),
        "in-memory" to InMemoryRequestTracker(seed),
    )

    /** providers R17, R22: both connectors answer the same request, and name the one they do not hold. */
    @Test
    fun readsARequest() = runTest {
        for ((name, tracker) in connectors) {
            assertEquals(seed[0], tracker.request(101), name)
            assertEquals(seed[1], tracker.request(102), name)
            assertEquals("request #7 was not found (HTTP 404)", assertFailsWith<TrackerException>(name) { tracker.request(7) }.message, name)
        }
        assertEquals(0, fake.writeAttempts)
    }

    /** providers R19, R20: the connector asks for its key at each request, so one that changes serves at once, and one that was cleared sends nothing. */
    @Test
    fun asksForItsKeyAtEachRequest() = runTest {
        var key = "former"
        val tracker = RedmineTracker("https://requests.example.org", { key }, redmineClient(fake))
        assertEquals("the token was refused (HTTP 401)", assertFailsWith<TrackerException> { tracker.request(102) }.message)
        key = KEY
        assertEquals(seed[1], tracker.request(102))
        key = ""
        assertEquals("the tracker has no token, give it on the page \"Settings\"", assertFailsWith<TrackerException> { tracker.request(102) }.message)
    }

    /** providers R21, R22: sub-requests are read where the capability is declared, and refused before any read where it is not. */
    @Test
    fun refusesSubRequestsWithoutTheCapability() = runTest {
        for ((name, tracker) in connectors) {
            if (RequestCapability.SUB_REQUESTS in tracker.capabilities) {
                assertEquals(listOf(102L), tracker.leafSubRequests(101), name)
            } else {
                assertEquals("the tracker does not support sub-requests", assertFailsWith<TrackerException>(name) { tracker.leafSubRequests(101) }.message, name)
            }
        }
        // A tracker writes a description only when the profile asks for it (R40).
        for ((name, tracker) in connectors) {
            assertEquals("the tracker does not support description writes", assertFailsWith<TrackerException>(name) { tracker.updateDescription(101) { "New" } }.message, name)
        }
        assertEquals(setOf(RequestCapability.SUB_REQUESTS), connectors[0].second.capabilities)
        assertEquals(emptySet(), connectors[1].second.capabilities)
    }
}
