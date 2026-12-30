package com.skohscripts.hermes.core

import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings

/**
 * The connector [inner], whichever tracker it talks to, with every write refused while [held] answers true (dry-run R1, product R7):
 * the [refusal] comes before the connector does anything, so nothing is read or sent for it. [held] is asked again at
 * each write, so that turning the dry run on stops the writes that are left.
 *
 * Every member is written out and none is delegated with `by`: a write added to [DeliveryTracker] does not compile
 * here until it is held back too, for every connector at once.
 */
class HeldTracker(
    private val inner: DeliveryTracker,
    private val refusal: TrackerError = TrackerError.DryRun(),
    private val held: suspend () -> Boolean,
) : DeliveryTracker {
    /** A dry run plans the writes that the tracker offers; a read-only tracker offers none (product R7). */
    override val capabilities: Set<Capability>
        get() = if (refusal is TrackerError.ReadOnly) inner.capabilities - setOf(Capability.WRITES, Capability.DESCRIPTION_WRITES, Capability.LINK_WRITES) else inner.capabilities

    override val allowance: Allowance? get() = inner.allowance

    override val pages: ItemPages? get() = inner.pages
    override suspend fun workItems(): List<WorkItem> = inner.workItems()
    override suspend fun workItem(number: Long): WorkItem = inner.workItem(number)
    override suspend fun labels(): List<Label> = inner.labels()
    override suspend fun milestones(): List<Milestone> = inner.milestones()
    override suspend fun members(): List<Member> = inner.members()
    override suspend fun links(number: Long): List<Link> = inner.links(number)
    override suspend fun labelEvents(number: Long): List<HistoryEvent> = inner.labelEvents(number)
    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> = inner.milestoneEvents(number)
    override suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> = inner.histories(numbers, comments)
    override suspend fun comments(number: Long): List<Comment> = inner.comments(number)
    override suspend fun family(number: Long): WorkItemFamily = inner.family(number)
    override suspend fun hierarchy(): List<HierarchyItem> = inner.hierarchy()
    override suspend fun nativeLinks(): List<NativeLinks> = inner.nativeLinks()
    override suspend fun movedItems(): Map<Long, String> = inner.movedItems()
    override suspend fun recentComments(): Map<Long, RecentComments> = inner.recentComments()
    override suspend fun attachment(url: String): ByteArray = inner.attachment(url)

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem = write { inner.update(number, change) }
    override suspend fun addLink(number: Long, target: Long, type: LinkType) = write { inner.addLink(number, target, type) }
    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean) = write { inner.linkTo(number, project, target, blocks) }
    override suspend fun removeLink(number: Long, linkId: Long) = write { inner.removeLink(number, linkId) }
    override suspend fun createMilestone(milestone: MilestoneChange): Milestone = write { inner.createMilestone(milestone) }
    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone = write { inner.updateMilestone(id, change) }
    override suspend fun createLabel(name: String, color: String): Label = write { inner.createLabel(name, color) }
    override suspend fun renameLabel(name: String, newName: String) = write { inner.renameLabel(name, newName) }
    override suspend fun deleteLabel(name: String) = write { inner.deleteLabel(name) }
    override suspend fun addComment(number: Long, body: String) = write { inner.addComment(number, body) }

    private suspend fun <T> write(send: suspend () -> T): T = if (held()) throw TrackerException(refusal) else send()
}

/** The request tracker [inner], with every write refused while [held] answers true (dry-run R1), as [HeldTracker] does; no member is delegated, for the same reason. */
class HeldRequestTracker(private val inner: RequestTracker, private val held: suspend () -> Boolean) : RequestTracker {
    override val capabilities: Set<RequestCapability> get() = inner.capabilities
    override suspend fun request(id: Long): Request = inner.request(id)
    override suspend fun leafSubRequests(id: Long): List<Long> = inner.leafSubRequests(id)
    override suspend fun updateDescription(id: Long, change: (String) -> String?): Boolean =
        if (held()) throw TrackerException(TrackerError.DryRun()) else inner.updateDescription(id, change)
}

/** [tracker] behind the access that [settings] give it (product R7): a read-only one refuses every write, whoever asks. */
fun behindAccess(settings: DeliveryTrackerSettings, tracker: DeliveryTracker): DeliveryTracker =
    if (settings.access == Access.WRITE) tracker else HeldTracker(tracker, TrackerError.ReadOnly(settings.name.ifEmpty { settings.project })) { true }
