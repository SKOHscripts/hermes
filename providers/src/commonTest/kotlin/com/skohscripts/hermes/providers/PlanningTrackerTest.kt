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
import com.skohscripts.hermes.core.TrackerException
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
        // A closing leaves the rest, so that a reopening gives the work item back.
        assertEquals(item(2).copy(state = WorkItemState.CLOSED), planning.update(2, WorkItemChange(open = false)))
        assertEquals(item(2), planning.update(2, WorkItemChange(open = true)))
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
        assertEquals<List<PlannedChange>>(listOf(PlannedChange.AddLink(1, 2, LinkType.IS_BLOCKED_BY), PlannedChange.RemoveLink(1, 50, 2), PlannedChange.RemoveLink(1, -1, 2)), planning.writes)
    }

    /** dry-run R13: a milestone and a label are kept as they would be, and the reads that follow answer them so; an empty date clears one; an unknown milestone is refused as the tracker would. */
    @Test
    fun keepsMilestonesAndLabels() = runTest {
        val planning = PlanningTracker(object : DeliveryTracker by inner {
            override suspend fun labels() = listOf(Label(1, "a", null, true), Label(2, "b", null, true))
        })
        val created = planning.createMilestone(MilestoneChange("v2", startDate = "", dueDate = "2027-03-31", description = "Second"))
        assertEquals(Milestone(-1, "v2", open = true, dueDate = "2027-03-31", description = "Second"), created)
        val v1 = Milestone(7, "v1", open = true, dueDate = "2027-01-31")
        val changed = planning.updateMilestone(7, MilestoneChange(startDate = "2027-01-01", dueDate = "", open = false))
        assertEquals(Milestone(7, "v1", open = false, startDate = "2027-01-01"), changed)
        assertEquals(listOf(changed, created), planning.milestones())
        assertEquals("milestone 9 was not found (HTTP 404)", assertFailsWith<TrackerException> { planning.updateMilestone(9, MilestoneChange(title = "v9")) }.message)
        val label = planning.createLabel("c", "#6699cc")
        planning.renameLabel("a", "d")
        planning.deleteLabel("b")
        assertEquals(listOf("d", "c"), planning.labels().map { it.name })
        assertEquals<List<PlannedChange>>(
            listOf(PlannedChange.CreateMilestone(created), PlannedChange.UpdateMilestone(v1, changed), PlannedChange.CreateLabel(label), PlannedChange.RenameLabel("a", "d"), PlannedChange.DeleteLabel("b")),
            planning.writes,
        )
    }

    /** dry-run R6: a plan reads each work item, its links and the milestones once, so that planning first costs no more reads than writing at once. */
    @Test
    fun readsOnce() = runTest {
        val reads = mutableListOf<String>()
        val planning = PlanningTracker(object : DeliveryTracker by inner {
            override suspend fun workItem(number: Long) = inner.workItem(number).also { reads += "item $number" }
            override suspend fun links(number: Long) = inner.links(number).also { reads += "links $number" }
            override suspend fun milestones() = inner.milestones().also { reads += "milestones" }
        })
        planning.workItem(1)
        planning.update(1, WorkItemChange(milestoneId = 7))
        planning.update(1, WorkItemChange(milestoneId = 7, addLabels = listOf("c")))
        planning.links(1)
        planning.removeLink(1, 50)
        planning.links(1)
        assertEquals(listOf("item 1", "milestones", "links 1"), reads)
    }

    /** links R24: a comment, which no preview plans, is refused, never sent. */
    @Test
    fun refusesAComment() = runTest {
        val planning = PlanningTracker(inner)
        assertFailsWith<UnsupportedOperationException> { planning.addComment(1, "Hello") }
        assertEquals(emptyList(), planning.writes)
    }
}
