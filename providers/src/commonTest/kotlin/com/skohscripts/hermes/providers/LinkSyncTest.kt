package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.InMemoryRequestTracker
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.discoverSubRequests
import com.skohscripts.hermes.core.links.syncLinks
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import com.skohscripts.hermes.providers.redmine.redmineClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val KEY = "RECOGNISABLE-test-key"

/** The sync of the links on the Redmine connector, answered by the synthetic Redmine. */
class LinkSyncTest {
    private val fake = FakeRedmine(KEY).apply {
        addRequest(Request(101, "Export", "New", "Batch A", "2.1"))
        addRequest(Request(102, "Export as CSV", "Resolved", "Batch A"), parent = 101)
        addRequest(Request(103, "Export as PDF", "New", "Batch A"), parent = 101)
        addRequest(Request(104, "PDF fonts", "New", "Batch A"), parent = 103)
        addRequest(Request(105, "PDF margins", "New", "Batch A"), parent = 103)
        addRequest(Request(200, "Import", "New", "Batch B"))
        addRequest(Request(201, "Import as CSV", "New", "Batch B"), parent = 200)
    }
    private val tracker = RedmineTracker("https://requests.example.org", KEY, redmineClient(fake), retries = 0)
    private val failures = mutableListOf<String>()

    /** links R9: the leaves of a root with work items are linked once to its work items; a link without work item, a discovered link and a failed read give none. */
    @Test
    fun discoversSubRequests() = runTest {
        val links = listOf(RequestLink(101, listOf(12, 13)), RequestLink(105, listOf(9)), RequestLink(200), RequestLink(999, listOf(1)), RequestLink(103, listOf(4), parent = 101))
        val found = discoverSubRequests(links, links, tracker, failures::add)
        // 102 and 104 are leaves of 101; 105 has a link; 103 is not a leaf, and as a discovered link is not expanded.
        assertEquals(listOf(RequestLink(102, listOf(12, 13), parent = 101), RequestLink(104, listOf(12, 13), parent = 101)), found)
        assertEquals(1, failures.size)
        assertTrue(failures.single().startsWith("sub-requests of #999: ") && "404" in failures.single(), failures.single())
        // Only the roots asked are read.
        assertEquals(emptyList(), discoverSubRequests(links, links.filter { it.request == 105L }, tracker, failures::add))
        // A tracker without sub-requests discovers nothing and is not asked.
        assertEquals(emptyList(), discoverSubRequests(links, links, InMemoryRequestTracker(emptyList()), failures::add))
        assertEquals(1, failures.size)
        assertEquals(0, fake.writeAttempts)
    }

    /** links R8, R9: a sync discovers, then reads every request, the new ones included; a failed read keeps its error and the last data, and the next success clears it. */
    @Test
    fun synchronisesTheLinks() = runTest {
        val links = listOf(RequestLink(200, listOf(7)), RequestLink(999, listOf(1), subject = "Kept", syncedAt = "T0"), RequestLink(101))
        val first = syncLinks(links, tracker, emptyList(), "T1", failures::add)
        assertEquals(listOf(3, 1, 1), listOf(first.read, first.failed, first.discovered))
        assertEquals(
            listOf(
                RequestLink(200, listOf(7), subject = "Import", status = "New", batch = "Batch B", syncedAt = "T1"),
                RequestLink(999, listOf(1), subject = "Kept", syncedAt = "T0", error = first.links[1].error),
                // A link without work item is read, and not expanded.
                RequestLink(101, subject = "Export", status = "New", batch = "Batch A", version = "2.1", syncedAt = "T1"),
                RequestLink(201, listOf(7), parent = 200, subject = "Import as CSV", status = "New", batch = "Batch B", syncedAt = "T1"),
            ),
            first.links,
        )
        assertTrue("404" in first.links[1].error!!, first.links[1].error)
        assertEquals(listOf("sub-requests of #999: ${first.links[1].error}", "#999: ${first.links[1].error}"), failures)

        fake.addRequest(Request(999, "Back", "New", "Batch C"))
        val second = syncLinks(first.links, tracker, emptyList(), "T2", failures::add)
        assertEquals(listOf(4, 0, 0), listOf(second.read, second.failed, second.discovered))
        assertEquals(RequestLink(999, listOf(1), subject = "Back", status = "New", batch = "Batch C", syncedAt = "T2"), second.links[1])
        // What did not change keeps the time of its last sync.
        assertEquals(listOf("T1", "T1", "T1"), second.links.filter { it.request != 999L }.map { it.syncedAt })
        assertEquals(0, fake.writeAttempts)
    }
}
