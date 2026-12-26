package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinksTest {
    /** links R21: the steering block says each request, its final priority and the rating of each stakeholder, in the words of the profile; a missing value is "-" and a cell is made safe. */
    @Test
    fun buildsTheSteeringBlock() {
        val markers = Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->")
        val stakeholders = listOf(Stakeholder("amy", "Amy Lind", 2.0, owner = true), Stakeholder("bo", "Bo Chen"))
        val export = RequestLink(
            101, listOf(12), subject = "Export | as CSV", status = "In progress", batch = "Batch A", version = "2.1", updatedAt = "2026-03-17T10:00:00Z",
            reviews = mapOf("amy" to Review(1, "Before\nthe audit "), "bo" to Review(3), "dee" to Review(0, "Gone")),
        )
        assertEquals(
            """
            <!-- STEERING:START -->
            ### Steering (synchronised - do not edit by hand)

            | Field | Value |
            | --- | --- |
            | Request | [#101](https://requests.example.org/issues/101) |
            | Subject | Export \| as CSV |
            | Status | In progress |
            | Target version | 2.1 |
            | Batch | Batch A |
            | **Final priority** | **1.7** |
            | Modified in the request tracker | 2026-03-17 10:00 |

            | Stakeholder | Priority | Comment |
            | --- | --- | --- |
            | Amy Lind | 1 | Before the audit |
            | Bo Chen | 3 | - |

            _Last synchronised: 2026-03-18 09:00_
            <!-- STEERING:END -->
            """.trimIndent(),
            steeringBlock(listOf(export), stakeholders, SteeringBlockSettings(), markers, "https://requests.example.org/issues/{id}", "2026-03-18T09:00:30Z"),
        )
        // Two requests, in the words of a profile, without address: a notice, a heading each, and "-" for what is missing.
        val texts = SteeringBlockSettings(title = "Pilotage", severalRequests = "{count} demandes : {ids}.", requestHeading = "Demande {id}", syncLine = "Synchronisé :")
        val two = steeringBlock(listOf(export.copy(arbitration = 2), RequestLink(102)), stakeholders, texts, markers, null, "").lines()
        assertEquals(listOf("<!-- STEERING:START -->", "### Pilotage", "", "> 2 demandes : #101, #102.", "", "#### Demande 101", "", "| Field | Value |"), two.take(8))
        assertTrue("| Request | #101 |" in two && "| **Final priority** | **2** |" in two && "#### Demande 102" in two, "$two")
        assertEquals(
            listOf("| Subject | - |", "| Status | - |", "| Target version | - |", "| Batch | - |", "| **Final priority** | **-** |", "| Modified in the request tracker | - |"),
            two.dropWhile { it != "#### Demande 102" }.filter { it.startsWith("| ") }.subList(3, 9),
        )
        assertEquals(listOf("| Bo Chen | - | - |", "", "_Synchronisé : -_", "<!-- STEERING:END -->"), two.takeLast(4))
    }

    /** links R2: commas and semicolons separate; blanks, words, zero and negatives are dropped; a duplicate keeps its first place. */
    @Test
    fun readsWorkItemNumbers() {
        assertEquals(listOf(12L, 15L, 18L), workItemIds("12,15; 18"))
        assertEquals(listOf(15L, 12L), workItemIds(" 15 ,, x, 0, -3, 12, 15 ;12 , 1.5, #7"))
        assertEquals(emptyList(), workItemIds(""))
        assertEquals(emptyList(), workItemIds(" ; , "))
    }

    /** links R8: a link keeps what its request says and the followed fields with their values before; the time of the sync moves when the data changes, not for a followed field. */
    @Test
    fun keepsWhatARequestSays() {
        val request = Request(101, "Export the list", "New", "Batch A", "2.1", null, "2026-03-10T09:00:00Z", customFields = mapOf("Customér" to "Team A", "Other" to "x"))
        val first = RequestLink(101, listOf(12), error = "unreachable").withRequest(request, listOf("customer", "Severity"), "T1")
        assertEquals(
            RequestLink(
                101, listOf(12), subject = "Export the list", status = "New", batch = "Batch A", version = "2.1", updatedAt = "2026-03-10T09:00:00Z",
                followed = mapOf("customer" to "Team A", "Severity" to ""), syncedAt = "T1",
            ),
            first,
        )
        // Nothing changed: the time stays; the values before are those of the sync before.
        val same = first.withRequest(request, listOf("customer", "Severity"), "T2")
        assertEquals(first.copy(followedBefore = first.followed), same)
        // A followed field alone does not move the time.
        val field = same.withRequest(request.copy(customFields = mapOf("CUSTOMER" to "Team B")), listOf("customer", "Severity"), "T3")
        assertEquals("T1" to mapOf("customer" to "Team B", "Severity" to ""), field.syncedAt to field.followed)
        assertEquals(mapOf("customer" to "Team A", "Severity" to ""), field.followedBefore)
        // The data changed: the time moves, and the work items and the parent stay.
        val closed = field.copy(parent = 100).withRequest(request.copy(status = "Resolved", closedAt = "2026-03-12T10:00:00Z", targetVersion = null), emptyList(), "T4")
        assertEquals(listOf("Resolved", "2026-03-12T10:00:00Z", null, "T4"), listOf(closed.status, closed.closedAt, closed.version, closed.syncedAt))
        assertEquals(listOf(listOf(12L), 100L, emptyMap<String, String>()), listOf(closed.workItems, closed.parent, closed.followed))
    }

    /** links R11: a status triggers when it starts with a trigger status, without case or accents; an empty one never does. */
    @Test
    fun tellsASolvableStatus() {
        val triggers = listOf("Resolved", "Clôsed")
        assertEquals(listOf(true, true, true, false, false, false), listOf("Resolved in 2.1", "closed", " RÉSOLVED ", "Rejected", "", "Unresolved").map { statusIsSolvable(it, triggers) })
        assertEquals(false, statusIsSolvable("Resolved", listOf("", " ")))
    }

    /** links R11, R12: a work item whose requests are all resolved and that has no workflow state becomes solvable; its version labels follow the versions of its requests; nothing while a link was never read. */
    @Test
    fun plansTheLabels() {
        val rules = LinkWrites("state::solvable", listOf("Resolved"), listOf("state::ready", "state::blocked"), "version:")
        val resolved = RequestLink(101, listOf(5), status = "Resolved", version = "2.1", syncedAt = "T1")
        val open = RequestLink(102, listOf(5), status = "New", version = "2.2", syncedAt = "T1")
        fun item(vararg labels: String) = WorkItem(5, "Export", WorkItemState.OPEN, "", labels = labels.toList())

        assertEquals(WorkItemChange(addLabels = listOf("state::solvable", "version:2.1")), plannedLabels(item("bug"), listOf(resolved), rules))
        // A workflow state, the solvable one included and whatever its case, is left; a request not resolved gives none.
        for (state in listOf("state::ready", "STATE::BLOCKED", "state::solvable")) {
            assertEquals(WorkItemChange(addLabels = listOf("version:2.1")), plannedLabels(item(state), listOf(resolved), rules), state)
        }
        assertEquals(
            WorkItemChange(addLabels = listOf("version:2.2"), removeLabels = listOf("version:1.9")),
            plannedLabels(item("version:2.1", "version:1.9", "versions"), listOf(resolved, open), rules),
        )
        // The state is never removed; without version the labels under the prefix go.
        assertEquals(
            WorkItemChange(removeLabels = listOf("version:2.1")),
            plannedLabels(item("state::solvable", "version:2.1"), listOf(open.copy(version = null), resolved.copy(version = "")), rules),
        )
        // A link never read, no link, and a profile that asks nothing: nothing.
        assertEquals(WorkItemChange(), plannedLabels(item("version:1.9"), listOf(resolved, open.copy(syncedAt = null)), rules))
        assertEquals(WorkItemChange(), plannedLabels(item("version:1.9"), emptyList(), rules))
        assertEquals(WorkItemChange(), plannedLabels(item("version:1.9"), listOf(resolved), LinkWrites(solvableStatuses = listOf("Resolved"))))
    }

    /** links R16: a resolved request with open work is to close, closed work with an open request is reopened, and a link without work item never drifts; a work item the cache does not know is not closed. */
    @Test
    fun tellsTheDrift() {
        fun row(workItems: List<Long>, closedAt: String?, closed: Set<Long>) = linkRow(RequestLink(101, workItems, closedAt = closedAt), closed)
        val day = "2026-03-01T10:00:00Z"
        assertEquals(Drift.TO_CLOSE, row(listOf(12, 13), day, setOf(12)).drift)
        assertEquals(Drift.REOPENED, row(listOf(12, 13), null, setOf(12, 13)).drift)
        assertEquals(null, row(listOf(12), null, emptySet()).drift)
        assertEquals(null, row(listOf(12), day, setOf(12)).drift)
        val alone = row(emptyList(), day, setOf(12))
        assertTrue(alone.drift == null && alone.toClose && !alone.closed)
        assertFalse(row(listOf(12, 99), null, setOf(12)).closed)
    }

    private val day = "2026-03-01T10:00:00Z"
    private val dashboard = listOf(
        LinkRow(RequestLink(101, listOf(12), status = "New", batch = "Batch B", version = "2.1.0"), closed = false, priority = 2.0, myPriority = 2),
        LinkRow(RequestLink(102, listOf(13), status = "Resolved", batch = "Batch A", version = "2.0.0", closedAt = day), closed = false, priority = 0.0, myPriority = 0),
        LinkRow(RequestLink(103, status = "In progress", batch = "Batch A"), closed = false),
        LinkRow(RequestLink(104, listOf(14), status = "New", batch = "Batch A", version = "2.1.0"), closed = true, priority = 1.0),
        LinkRow(RequestLink(105, listOf(15), status = "Resolved", batch = "Batch A", version = "2.0.0", closedAt = day), closed = true, priority = 1.0, myPriority = 1),
        LinkRow(RequestLink(106, listOf(16), parent = 102, status = "New", batch = "Batch A", version = "2.0.0"), closed = false),
    )

    /** links R17: the links counted, the percentage rounded with a half to the even number, the versions by name and the links without version apart. */
    @Test
    fun countsTheLinks() {
        assertEquals(
            LinkStats(
                total = 6, resolved = 2, resolvedPercent = 33, remaining = 4, toClose = 1, drifted = 2, withoutWorkItem = 1,
                byVersion = listOf(VersionCount("2.0.0", 3, 2), VersionCount("2.1.0", 2, 1)), withoutVersion = VersionCount(null, 1, 1),
            ),
            linkStats(dashboard),
        )
        assertEquals(LinkStats(0, 0, 0, 0, 0, 0, 0, emptyList(), null), linkStats(emptyList()))
        // 1 of 8 is 12.5 %: 12, the even one; 3 of 8 is 37.5 %: 38.
        val eight = (1..8L).map { LinkRow(RequestLink(it, closedAt = day.takeIf { _ -> it <= 3 }), closed = false) }
        assertEquals(38, linkStats(eight).resolvedPercent)
        assertEquals(12, linkStats(eight.map { it.copy(link = it.link.copy(closedAt = day.takeIf { _ -> it.link.request == 1L })) }).resolvedPercent)
    }

    /** links R25: each work item of the listed links comes by number with every link that targets it, parents first, and says whether it is shared and whether its requests are all resolved. */
    @Test
    fun listsTheLinkedWorkItems() {
        val triggers = listOf("Resolved", "Closed")
        val links = listOf(
            RequestLink(203, listOf(31, 30), parent = 201, status = "Résolu  ", syncedAt = day),
            RequestLink(201, listOf(30), status = "Resolved (delivered)", syncedAt = day),
            RequestLink(202, listOf(30, 32), status = "closed", syncedAt = day),
            RequestLink(204, listOf(31), status = "New", syncedAt = day),
            // Never read: its status is unknown, so the requests of #32 are not all resolved.
            RequestLink(205, listOf(32), status = "Resolved"),
            RequestLink(206, status = "Resolved", syncedAt = day),
            RequestLink(207, listOf(33), parent = 204, status = "Closed", syncedAt = day),
        )
        fun view(listed: List<RequestLink> = links, statuses: List<String> = triggers) =
            linkedWorkItems(links, listed, statuses).map { "#${it.number} ${it.links.map(RequestLink::request)}${if (it.shared) " shared" else ""}${if (it.allResolved) " resolved" else ""}" }
        assertEquals(
            listOf(
                // The requests without parent first, each group by number: "Resolved (delivered)" starts with a trigger.
                "#30 [201, 202, 203] shared",
                "#31 [204, 203] shared",
                "#32 [202, 205] shared",
                "#33 [207] resolved",
            ),
            view(),
        )
        // Without accents and case, "Résolu" is not "Resolved": the trigger statuses are the profile's.
        assertEquals("#30 [201, 202, 203] shared resolved", view(statuses = triggers + "resolu").first())
        // The listed links choose the work items; each keeps every link that targets it.
        assertEquals(listOf("#31 [204, 203] shared"), view(listed = links.filter { it.request == 204L }))
        assertEquals(listOf("#30 [201, 202, 203] shared", "#32 [202, 205] shared"), view(listed = links.filter { it.request == 202L }))
        assertEquals(emptyList(), view(listed = links.filter { it.request == 206L }))
        assertEquals(emptyList(), linkedWorkItems(emptyList(), emptyList(), triggers))
        assertFalse(linkedWorkItems(links, links, emptyList()).any { it.allResolved })
    }

    /** links R18, R19: the values of one filter are alternatives and the filters add up; the list goes by batch, final priority, then number, a sub-request after its parent or last without it; the groups by batch follow the list, those by version their name. */
    @Test
    fun filtersAndOrdersTheLinks() {
        fun listed(filters: LinkFilters = LinkFilters()) = dashboardRows(dashboard, filters).map { it.link.request }
        assertEquals(listOf(102L, 106, 104, 105, 103, 101), listed())
        assertEquals(listOf(102L, 106, 104, 105, 101), listed(LinkFilters(batches = listOf("Batch A", "Batch B"), statuses = listOf("New", "Resolved"))))
        assertEquals(listOf(104L, 101), listed(LinkFilters(versions = listOf("2.1.0"))))
        assertEquals(listOf(102L, 106, 104, 103), listed(LinkFilters(myPriorities = listOf("0", NOT_RATED))))
        assertEquals(listOf(102L, 106, 103, 101), listed(LinkFilters(remainingOnly = true)))
        assertEquals(listOf(102L, 105), listed(LinkFilters(resolvedOnly = true)))
        assertEquals(listOf(102L), listed(LinkFilters(resolvedOnly = true, remainingOnly = true)))
        assertEquals(listOf(102L, 104), listed(LinkFilters(driftOnly = true)))
        assertEquals(listOf(103L), listed(LinkFilters(withoutWorkItem = true)))
        // A sub-request whose parent is filtered out goes last.
        assertEquals(listOf(104L, 101, 106), listed(LinkFilters(statuses = listOf("New"))))
        assertTrue(LinkFilters().none && !LinkFilters(driftOnly = true).none)

        fun groups(byVersion: Boolean) = groupRows(dashboardRows(dashboard), byVersion).map { (name, rows) -> name to rows.map { it.link.request } }
        assertEquals(listOf("Batch A" to listOf(102L, 106, 104, 105, 103), "Batch B" to listOf(101L)), groups(byVersion = false))
        assertEquals(listOf("2.0.0" to listOf(102L, 106, 105), "2.1.0" to listOf(104L, 101), null to listOf(103L)), groups(byVersion = true))
        // A link without batch comes first, in a group without name.
        val loose = dashboard + LinkRow(RequestLink(200), closed = false)
        assertEquals(listOf(null, "Batch A", "Batch B"), groupRows(dashboardRows(loose), byVersion = false).map { it.first })
    }
}
