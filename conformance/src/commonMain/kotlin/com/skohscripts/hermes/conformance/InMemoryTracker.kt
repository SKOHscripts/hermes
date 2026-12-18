package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DELIVERY_TRACKER_WRITE
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules

/**
 * The in-memory delivery-tracker connector (providers R16): capabilities other than GitLab's, a tracker without labels,
 * links or history, so that the abstraction tests do not quietly become GitLab's. It applies the same guarded path as
 * the GitLab connector: the lock, the guard against the live text, and the backup. It holds no attachments, so it
 * declares no attachment syntax.
 */
class InMemoryTracker(
    items: List<WorkItem>,
    private val milestones: List<Milestone> = emptyList(),
    private val members: List<Member> = emptyList(),
    private val descriptionWrites: DescriptionWrites? = null,
) : DeliveryTracker {
    private val items = items.associateBy { it.number }.toMutableMap() // a duplicate number keeps the last one

    override val capabilities: Set<Capability> = setOf(Capability.DESCRIPTION_WRITES, Capability.MILESTONES, Capability.ASSIGNEES)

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
        items[number] = updated
        return updated
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType): Unit = unsupported(Capability.LINKS)

    override suspend fun removeLink(number: Long, linkId: Long): Unit = unsupported(Capability.LINKS)

    private fun unsupported(capability: Capability): Nothing = throw TrackerException(TrackerError.NotSupported(capability))
}
