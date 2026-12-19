package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import kotlin.test.Test
import kotlin.test.assertEquals

class LinksTest {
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
}
