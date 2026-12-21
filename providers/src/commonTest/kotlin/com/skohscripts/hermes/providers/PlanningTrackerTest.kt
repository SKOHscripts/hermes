package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlanningTrackerTest {
    private fun item(number: Long) = WorkItem(number, "Item $number", WorkItemState.OPEN, "https://tracker.example.org/$number", "Goal", labels = listOf("a", "b"))

    /** A tracker that reads and fails the test at any write. */
    private val inner = object : DeliveryTracker by InMemoryTracker(
        listOf(item(1), item(2)),
        listOf(Milestone(7, "v1", open = true, dueDate = "2027-01-31")),
        listOf(Member(3, "ana", "Ana")),
    ) {
        override suspend fun links(number: Long) = if (number == 1L) listOf(Link(50, 2, null, LinkType.RELATES_TO)) else emptyList()
        override suspend fun update(number: Long, change: WorkItemChange): WorkItem = error("sent")
        override suspend fun addLink(number: Long, target: Long, type: LinkType): Unit = error("sent")
        override suspend fun removeLink(number: Long, linkId: Long): Unit = error("sent")
        override suspend fun createMilestone(milestone: MilestoneChange): Milestone = error("sent")
        override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone = error("sent")
        override suspend fun createLabel(name: String, color: String): Label = error("sent")
        override suspend fun renameLabel(name: String, newName: String): Unit = error("sent")
        override suspend fun deleteLabel(name: String): Unit = error("sent")
        override suspend fun addComment(number: Long, body: String): Unit = error("sent")
    }

    /** links R24: a change is kept, not sent, and the reads that follow answer the work item as the change would leave it. */
    @Test
    fun keepsAChangeAndReadsItsResult() = runTest {
        val planning = PlanningTracker(inner)
        val change = WorkItemChange("New goal", addLabels = listOf("c", "a"), removeLabels = listOf("b"), milestoneId = 7, assigneeIds = listOf(3))
        val after = planning.update(1, change)
        assertEquals(item(1).copy(description = "New goal", labels = listOf("a", "c"), milestone = "v1", milestoneDueDate = "2027-01-31", assignees = listOf("ana")), after)
        assertEquals(after, planning.workItem(1))
        assertEquals(listOf(after, item(2)), planning.workItems())
        // A second change starts from the first one; removing the milestone and the assignees is a change too.
        val then = planning.update(1, WorkItemChange(removeLabels = listOf("c"), milestoneId = 0, assigneeIds = emptyList()))
        assertEquals(after.copy(labels = listOf("a"), milestone = null, milestoneDueDate = null, assignees = emptyList()), then)
        assertEquals<List<PlannedChange>>(listOf(PlannedChange.Update(item(1), after, change), PlannedChange.Update(after, then, WorkItemChange(removeLabels = listOf("c"), milestoneId = 0, assigneeIds = emptyList()))), planning.writes)
    }

    /** links R24: a link added or removed is kept, and the links read from both of its ends follow. */
    @Test
    fun keepsTheLinksAndReadsThem() = runTest {
        val planning = PlanningTracker(inner)
        planning.addLink(1, 2, LinkType.IS_BLOCKED_BY)
        assertEquals(listOf(2L to LinkType.RELATES_TO, 2L to LinkType.IS_BLOCKED_BY), planning.links(1).map { it.number to it.type })
        assertEquals(listOf(1L to LinkType.BLOCKS), planning.links(2).map { it.number to it.type })
        planning.removeLink(1, 50)
        planning.removeLink(1, planning.links(1).single().linkId)
        assertEquals(emptyList(), planning.links(1) + planning.links(2))
        assertEquals<List<PlannedChange>>(listOf(PlannedChange.AddLink(1, 2, LinkType.IS_BLOCKED_BY), PlannedChange.RemoveLink(1, 50), PlannedChange.RemoveLink(1, -1)), planning.writes)
    }

    /** links R24: what no preview plans is refused, never sent. */
    @Test
    fun refusesTheOtherWrites() = runTest {
        val planning = PlanningTracker(inner)
        assertFailsWith<UnsupportedOperationException> { planning.createMilestone(MilestoneChange(title = "v2")) }
        assertFailsWith<UnsupportedOperationException> { planning.updateMilestone(7, MilestoneChange(title = "v2")) }
        assertFailsWith<UnsupportedOperationException> { planning.createLabel("c", "#000000") }
        assertFailsWith<UnsupportedOperationException> { planning.renameLabel("a", "c") }
        assertFailsWith<UnsupportedOperationException> { planning.deleteLabel("a") }
        assertFailsWith<UnsupportedOperationException> { planning.addComment(1, "Hello") }
        assertEquals(emptyList(), planning.writes)
    }
}
