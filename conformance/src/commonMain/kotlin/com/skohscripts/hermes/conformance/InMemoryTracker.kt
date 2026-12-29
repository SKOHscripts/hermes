package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.DELIVERY_TRACKER_WRITE
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules
import kotlin.time.Clock

/** This work item reopened, or closed now, as a tracker does it: one that is so already keeps its closing date (skeleton R18). */
fun WorkItem.opened(open: Boolean): WorkItem = when {
    open -> copy(state = WorkItemState.OPEN, closedAt = null)
    state == WorkItemState.CLOSED -> this
    else -> copy(state = WorkItemState.CLOSED, closedAt = Clock.System.now().toString())
}

/**
 * The in-memory delivery-tracker connector (providers R16): capabilities other than GitLab's, a tracker without labels,
 * links, history or comments, so that the abstraction tests do not quietly become GitLab's. It applies the same guarded path as
 * the GitLab connector: the lock, the guard against the live text, and the backup. It holds no attachments, so it
 * declares no attachment syntax.
 */
class InMemoryTracker(
    items: List<WorkItem>,
    milestones: List<Milestone> = emptyList(),
    private val members: List<Member> = emptyList(),
    private val descriptionWrites: DescriptionWrites? = null,
) : DeliveryTracker {
    private val items = items.associateBy { it.number }.toMutableMap() // a duplicate number keeps the last one
    private val milestones = milestones.toMutableList()

    override val capabilities: Set<Capability> = setOf(Capability.WRITES, Capability.DESCRIPTION_WRITES, Capability.MILESTONES, Capability.START_DATES, Capability.ASSIGNEES)

    /** It counts no request. */
    override val allowance: Allowance? = null

    override suspend fun workItems(): List<WorkItem> = items.values.sortedBy { it.number }

    override suspend fun workItem(number: Long): WorkItem =
        items[number] ?: throw TrackerException(TrackerError.WorkItemNotFound(number))

    override suspend fun labels(): List<Label> = unsupported(Capability.LABELS)

    override suspend fun milestones(): List<Milestone> = milestones

    override suspend fun members(): List<Member> = members

    override suspend fun links(number: Long): List<Link> = unsupported(Capability.LINKS)

    override suspend fun labelEvents(number: Long): List<HistoryEvent> = unsupported(Capability.LABELS)

    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> = unsupported(Capability.HISTORY)

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        if (change.addLabels.isNotEmpty() || change.removeLabels.isNotEmpty()) unsupported(Capability.LABELS)
        val live = workItem(number)
        change.description?.let { new ->
            val writes = descriptionWrites ?: throw TrackerException(TrackerError.NoManagedRegions())
            guardDescription(number, live.description, new, DescriptionRules(emptyList(), writes.steering, writes.blockedByHeadings), writes.backup)
        }
        checkWriteLock("PUT", "/work-items/$number", DELIVERY_TRACKER_WRITE, emptyList())
        var updated = live
        change.description?.let { updated = updated.copy(description = it) }
        change.milestoneId?.let { id ->
            val milestone = milestones.firstOrNull { it.id == id }
            updated = updated.copy(milestone = milestone?.title, milestoneDueDate = milestone?.dueDate)
        }
        change.assigneeIds?.let { ids -> updated = updated.copy(assignees = members.filter { it.id in ids }.map { it.username }) }
        change.open?.let { updated = updated.opened(it) }
        items[number] = updated
        return updated
    }

    override suspend fun createLabel(name: String, color: String): Label = unsupported(Capability.LABELS)

    override suspend fun renameLabel(name: String, newName: String): Unit = unsupported(Capability.LABELS)

    override suspend fun deleteLabel(name: String): Unit = unsupported(Capability.LABELS)

    override suspend fun family(number: Long): WorkItemFamily = unsupported(Capability.HIERARCHY)

    override suspend fun hierarchy(): List<HierarchyItem> = unsupported(Capability.HIERARCHY)

    override suspend fun nativeLinks(): List<NativeLinks> = unsupported(Capability.LINKS)

    override suspend fun movedItems(): Map<Long, String> = unsupported(Capability.MOVED_ITEMS)
    override suspend fun recentComments(): Map<Long, RecentComments> = unsupported(Capability.COMMENTS)

    override suspend fun attachment(url: String): ByteArray = unsupported(Capability.ATTACHMENTS)

    override suspend fun createMilestone(milestone: MilestoneChange): Milestone {
        checkWriteLock("POST", "/milestones", DELIVERY_TRACKER_WRITE, emptyList())
        fun given(text: String?) = text?.takeIf { it.isNotEmpty() }
        val created = Milestone((milestones.maxOfOrNull { it.id } ?: 0) + 1, milestone.title.orEmpty(), true, given(milestone.startDate), given(milestone.dueDate), milestone.description.orEmpty())
        milestones += created
        return created
    }

    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone {
        val index = milestones.indexOfFirst { it.id == id }
        if (index < 0) throw TrackerException(TrackerError.MilestoneNotFound(id))
        checkWriteLock("PUT", "/milestones/$id", DELIVERY_TRACKER_WRITE, emptyList())
        val old = milestones[index]
        val changed = old.copy(
            title = change.title ?: old.title,
            // An empty date clears it.
            startDate = if (change.startDate == null) old.startDate else change.startDate!!.ifEmpty { null },
            dueDate = if (change.dueDate == null) old.dueDate else change.dueDate!!.ifEmpty { null },
            description = change.description ?: old.description,
            open = change.open ?: old.open,
        )
        milestones[index] = changed
        // The work items name their milestone by its title and carry its due date.
        for (item in items.values.toList()) if (item.milestone == old.title) items[item.number] = item.copy(milestone = changed.title, milestoneDueDate = changed.dueDate)
        return changed
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType): Unit = unsupported(Capability.LINKS)

    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean): Unit = unsupported(Capability.LINKS)

    override suspend fun removeLink(number: Long, linkId: Long): Unit = unsupported(Capability.LINKS)

    override suspend fun comments(number: Long): List<Comment> = unsupported(Capability.COMMENTS)

    override suspend fun addComment(number: Long, body: String): Unit = unsupported(Capability.COMMENTS)

    private fun unsupported(capability: Capability): Nothing = throw TrackerException(TrackerError.NotSupported(capability))
}
