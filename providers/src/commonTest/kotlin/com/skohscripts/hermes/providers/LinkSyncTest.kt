package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.links.sendWorkItems
import com.skohscripts.hermes.core.links.steeringBlock
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.InMemoryRequestTracker
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.writeWorkItems
import com.skohscripts.hermes.core.links.afterWrites
import com.skohscripts.hermes.core.links.WriteResult
import com.skohscripts.hermes.core.links.LinkWrites
import com.skohscripts.hermes.core.links.PlannedSection
import com.skohscripts.hermes.core.links.discoverSubRequests
import com.skohscripts.hermes.core.links.plannedSections
import com.skohscripts.hermes.core.links.region
import com.skohscripts.hermes.core.links.sendSections
import com.skohscripts.hermes.core.links.steeringSection
import com.skohscripts.hermes.core.links.syncLinks
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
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

    /** links R22, R23: the steering block is appended, replaced in place, and left when only its times differ; the label to arbitrate follows the opinions; a link never read writes nothing. */
    @Test
    fun writesTheSteeringBlock() = runTest {
        val markers = Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->")
        val amy = Stakeholder("amy", "Amy Lind", 2.0, owner = true)
        val bo = Stakeholder("bo", "Bo Chen")
        val rules = LinkWrites(relatedLinks = false, stakeholders = listOf(amy, bo), steeringBlock = SteeringBlockSettings(), steeringMarkers = markers, arbitrateLabel = "to arbitrate")
        val old = "${markers.start}\nold block\n${markers.end}"
        val delivery = LabelTracker(
            listOf(
                WorkItem(5, "Item 5", WorkItemState.OPEN, "", "Goal"),
                WorkItem(6, "Item 6", WorkItemState.OPEN, "", "Goal\n\n$old\n\nTeam notes", labels = listOf("to arbitrate")),
                WorkItem(7, "Item 7", WorkItemState.OPEN, "", "Never read"),
            ),
        )
        var links = listOf(
            RequestLink(101, listOf(5), subject = "Export", syncedAt = "T1", reviews = mapOf("amy" to Review(0), "bo" to Review(2))),
            RequestLink(102, listOf(6), subject = "Import", syncedAt = "T1", reviews = mapOf("amy" to Review(1), "bo" to Review(2))),
            RequestLink(103, listOf(7)),
        )
        fun block(link: RequestLink, at: String) = steeringBlock(listOf(link), rules.stakeholders, SteeringBlockSettings(), markers, null, at)

        val first = writeWorkItems(links, delivery, rules, failures::add, now = "2026-03-18T09:00:00Z")
        assertEquals(
            listOf(
                WorkItem(5, "Item 5", WorkItemState.OPEN, "", "Goal\n\n${block(links[0], "2026-03-18T09:00:00Z")}\n", labels = listOf("to arbitrate")),
                WorkItem(6, "Item 6", WorkItemState.OPEN, "", "Goal\n\n${block(links[1], "2026-03-18T09:00:00Z")}\n\nTeam notes"),
            ),
            first.written,
        )
        // Later, nothing changed but the times: read, not written.
        links = links.map { it.copy(updatedAt = "2026-03-19T08:00:00Z") }
        assertEquals(emptyList(), writeWorkItems(links, delivery, rules, failures::add, now = "2026-03-19T09:00:00Z").written)
        // An arbitration settles the request: the block says it and the label goes.
        links = links.map { if (it.request == 101L) it.copy(arbitration = 1) else it }
        val settled = writeWorkItems(links, delivery, rules, failures::add, now = "2026-03-20T09:00:00Z").written.single()
        assertEquals(5L to emptyList(), settled.number to settled.labels)
        assertTrue("| **Final priority** | **1** |" in settled.description && "_Last synchronised: 2026-03-20 09:00_" in settled.description, settled.description)
        assertEquals(listOf(5L, 6L), delivery.updated.distinct())
        assertEquals(emptyList(), failures)
        // Without the block in the profile, the labels alone.
        assertEquals(emptyList(), writeWorkItems(links, delivery, rules.copy(steeringBlock = null), failures::add).written)
    }

    /** links R22: the block goes into the description the work item has when it is sent: a line removed and a section edited since the plan stay as the team left them. */
    @Test
    fun putsTheBlockInTheLiveDescription() = runTest {
        val markers = Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->")
        val old = "${markers.start}\nold block\n${markers.end}"
        val rules = LinkWrites(relatedLinks = false, steeringBlock = SteeringBlockSettings(), steeringMarkers = markers)
        val link = RequestLink(101, listOf(5, 6), subject = "Export", syncedAt = "T1")
        val delivery = LabelTracker(listOf(WorkItem(5, "Item 5", WorkItemState.OPEN, "", "Goal\nObsolete\n\n## Blocked by\n- #7\n\n$old"), WorkItem(6, "Item 6", WorkItemState.OPEN, "", "Goal")))
        val planning = PlanningTracker(delivery)
        writeWorkItems(listOf(link), planning, rules, failures::add, now = "2026-03-18T09:00:00Z")

        delivery.update(5, WorkItemChange(description = "Goal\n\n## Blocked by\n- #7\n- #8\n\n$old"))
        sendWorkItems(planning.writes, delivery, markers, failures::add)
        val block = steeringBlock(listOf(link), emptyList(), SteeringBlockSettings(), markers, null, "2026-03-18T09:00:00Z")
        assertEquals("Goal\n\n## Blocked by\n- #7\n- #8\n\n$block", delivery.workItem(5).description)
        assertEquals("Goal\n\n$block\n", delivery.workItem(6).description)
        assertEquals(emptyList(), failures)
    }

    /** links R28, R29: a sync writes the section of each request it read, the next one writes nothing though each write moved the time of its request; a section goes in the description as it is when it is sent; a refusal stops no other. */
    @Test
    fun writesTheSectionsOnce() = runTest {
        val settings = SteeringSectionSettings(MarkerSettings("<!-- S:START -->", "<!-- S:END -->"), listOf("Resolved"))
        val people = listOf(Stakeholder("amy", "Amy Lind", owner = true))
        val writing = RedmineTracker("https://requests.example.org", KEY, redmineClient(fake), retries = 0, descriptionWrites = DescriptionWrites(settings.region, emptyList()) { _, _ -> })
        // 102 is resolved: read, never written to.
        val links = listOf(RequestLink(101, reviews = mapOf("amy" to Review(1, "Soon"))), RequestLink(102), RequestLink(200))
        val refused = mutableListOf<Pair<Long, String>>()
        suspend fun sync(links: List<RequestLink>, now: String) = syncLinks(links, writing, emptyList(), now, failures::add).let { it.links to plannedSections(it, people, settings, now) }
        suspend fun send(planned: List<PlannedSection>) = sendSections(planned, writing, settings) { request, why -> refused += request to why }

        val (first, planned) = sync(links, "2026-03-18 09:00")
        assertEquals(listOf(101L, 200L), planned.map { it.request })
        assertEquals(0, fake.writeAttempts)
        fake.addRequest(Request(200, "Import", "New", "Batch B", description = "Typed since the plan"))
        assertEquals(listOf(101L, 200L), send(planned))
        assertEquals("${steeringSection(first[0], people, settings, "2026-03-18 09:00")}\n", fake.description(101))
        assertEquals("Typed since the plan\n\n${steeringSection(first[2], people, settings, "2026-03-18 09:00")}\n", fake.description(200))

        val (second, nothing) = sync(first, "2026-03-19 09:00")
        assertTrue(second[0].updatedAt != first[0].updatedAt)
        assertEquals(emptyList(), nothing)
        // Sent again as planned: the live description already says it.
        assertEquals(emptyList(), send(planned))
        assertEquals(2, fake.writeAttempts)

        val again = sync(second.map { it.copy(arbitration = 0) }, "2026-03-20 09:00").second
        assertEquals(listOf(200L), send(listOf(again[0].copy(request = 999)) + again[1]))
        assertEquals(listOf(999L to "request #999 was not found (HTTP 404)"), refused)
        assertEquals(emptyList(), failures)
    }

    /** links R12, R13, R14: each work item is read and changed once, only when its labels change; a failure is kept per work item; the work items of a link are marked related once, a refusal with 422 counting as there. */
    @Test
    fun writesTheWorkItems() = runTest {
        fun item(number: Long, vararg labels: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = labels.toList())
        val delivery = LabelTracker(listOf(item(5), item(6, "version::2.1", "state::solvable"), item(7), item(8)))
        val rules = LinkWrites("state::solvable", listOf("Resolved"), listOf("state::ready"), "version::")
        val links = listOf(
            RequestLink(101, listOf(5, 6, 7), status = "Resolved", version = "2.1", syncedAt = "T1"),
            RequestLink(102, listOf(7, 5, 9), status = "Resolved", version = "2.2", syncedAt = "T1"),
            RequestLink(103, status = "Resolved", version = "3.0", syncedAt = "T1"),
        )
        delivery.linked(5, 6)
        delivery.refused[5L to 7L] = 422
        delivery.refused[7L to 9L] = 500

        val result = writeWorkItems(links, delivery, rules, failures::add)
        assertEquals(
            listOf(item(5, "state::solvable", "version::2.1", "version::2.2"), item(7, "state::solvable", "version::2.1", "version::2.2")),
            result.written,
        )
        // Item 6 has its labels: read, not written; item 9 does not exist; item 8 has no link: not read.
        assertEquals(listOf(5L, 6L, 7L, 9L), delivery.read)
        assertEquals(listOf(5L, 7L), delivery.updated)
        assertEquals(mapOf(9L to "work item #9: work item #9 was not found (HTTP 404)"), result.errors)
        // 5-6 is linked, 5-7 refused with 422 and asked once though two links hold it, 7-9 fails, 6-7 and 5-9 are added.
        assertEquals(listOf(6L to 7L, 5L to 9L), delivery.added)
        assertEquals(2, result.related)
        assertEquals(
            listOf(
                "work item #5: 2 versions under the scoped prefix version::: the tracker keeps one label per scope; use a prefix that ends with one separator.",
                "work item #7: 2 versions under the scoped prefix version::: the tracker keeps one label per scope; use a prefix that ends with one separator.",
                "work item #9: work item #9 was not found (HTTP 404)",
                "related #7 and #9: the tracker answered HTTP 500",
            ),
            failures,
        )
        // The error goes to the links of the item, and the time of the sync moves for the links written.
        assertEquals(listOf(null to "T2", "work item #9: work item #9 was not found (HTTP 404)" to "T2", null to "T1"), links.map { it.afterWrites(result, "T2") }.map { it.error to it.syncedAt })
        assertEquals("unreachable", links[1].copy(error = "unreachable").afterWrites(result, "T2").error)

        // Nothing asked of the labels: no work item is read; the marks switched off, or a tracker without links: none.
        val quiet = LabelTracker(listOf(item(5), item(6)))
        assertEquals(WriteResult(emptyList(), emptyMap(), 0), writeWorkItems(listOf(RequestLink(101, listOf(5, 6), syncedAt = "T1")), quiet, LinkWrites(relatedLinks = false), failures::add))
        assertEquals(emptyList<Long>() to emptyList<Pair<Long, Long>>(), quiet.read to quiet.added)
        assertEquals(0, writeWorkItems(links, InMemoryTracker(emptyList()), LinkWrites(), failures::add).related)
        // Nor on a tracker that gives these links to read only, as GitHub.
        val reading = object : DeliveryTracker by quiet {
            override val capabilities = quiet.capabilities - Capability.RELATED_LINKS
        }
        assertEquals(0 to emptyList<Pair<Long, Long>>(), writeWorkItems(listOf(RequestLink(101, listOf(5, 6))), reading, LinkWrites(), failures::add).related to quiet.added)
    }

    /** dry-run R6: what a planning tracker kept is sent in the order planned, with the result of a sync that writes at once: a failure is kept per work item and does not stop the others, a refusal with 422 counts as there. */
    @Test
    fun sendsWhatWasPlanned() = runTest {
        fun item(number: Long, vararg labels: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = labels.toList())
        val rules = LinkWrites("state::solvable", listOf("Resolved"), listOf("state::ready"))
        val links = listOf(RequestLink(101, listOf(5, 6, 7, 8), status = "Resolved", syncedAt = "T1"))
        fun tracker() = LabelTracker(listOf(item(5), item(6, "state::solvable"), item(7), item(8))).apply {
            refused[5L to 7L] = 422
            refused[5L to 8L] = 500
        }
        val atOnce = tracker().let { writeWorkItems(links, it, rules, failures::add) to it }
        val said = failures.toList()
        failures.clear()

        val delivery = tracker()
        val planning = PlanningTracker(delivery)
        writeWorkItems(links, planning, rules, failures::add)
        assertEquals(emptyList<Long>() to emptyList<Pair<Long, Long>>(), delivery.updated to delivery.added)
        assertEquals(emptyList(), failures)
        assertEquals(atOnce.first, sendWorkItems(planning.writes, delivery, null, failures::add))
        assertEquals(atOnce.second.updated to atOnce.second.added, delivery.updated to delivery.added)
        assertEquals(atOnce.second.read, delivery.read)
        assertEquals(said, failures)

        // A work item that disappeared since the plan is an error of its own.
        failures.clear()
        val change = WorkItemChange(addLabels = listOf("a"))
        val result = sendWorkItems(listOf(PlannedChange.Update(item(9), item(9, "a"), change), PlannedChange.Update(item(5), item(5, "a"), change)), delivery, null, failures::add)
        assertEquals(mapOf(9L to "work item #9: work item #9 was not found (HTTP 404)") to listOf(5L), result.errors to result.written.map { it.number })
        assertEquals(listOf("work item #9: work item #9 was not found (HTTP 404)"), failures)
    }
}

/** A delivery tracker in memory that writes labels and links; [refused] gives the HTTP status of a link it refuses. */
private class LabelTracker(items: List<WorkItem>, private val inner: InMemoryTracker = InMemoryTracker(items)) : DeliveryTracker by inner {
    private val items = items.associateBy { it.number }.toMutableMap()
    private val links = mutableMapOf<Long, MutableSet<Long>>()
    val refused = mutableMapOf<Pair<Long, Long>, Int>()
    val read = mutableListOf<Long>()
    val updated = mutableListOf<Long>()
    val added = mutableListOf<Pair<Long, Long>>()

    override val capabilities = setOf(Capability.LABELS, Capability.LINKS, Capability.RELATED_LINKS)

    fun linked(a: Long, b: Long) {
        links.getOrPut(a) { mutableSetOf() } += b
        links.getOrPut(b) { mutableSetOf() } += a
    }

    override suspend fun workItem(number: Long): WorkItem {
        read += number
        return items[number] ?: throw TrackerException(TrackerError.WorkItemNotFound(number))
    }

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        val item = items[number] ?: throw TrackerException(TrackerError.WorkItemNotFound(number))
        updated += number
        return item.copy(labels = item.labels - change.removeLabels.toSet() + change.addLabels, description = change.description ?: item.description).also { items[number] = it }
    }

    override suspend fun links(number: Long): List<Link> = links[number].orEmpty().map { Link(1, it, null, LinkType.BLOCKS) }

    override suspend fun addLink(number: Long, target: Long, type: LinkType) {
        refused[number to target]?.let { throw TrackerException(TrackerError.HttpStatus(it)) }
        check(type == LinkType.RELATES_TO)
        added += number to target
        linked(number, target)
    }
}
