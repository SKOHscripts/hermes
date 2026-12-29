package com.skohscripts.hermes.core

/**
 * A write that a [PlanningTracker] kept instead of sending it (links R24), as what it changes; the connector's own plan
 * keeps the requests it would send ([PlannedWrite], providers R15).
 */
sealed interface PlannedChange {
    /** The [change] of a work item: what it holds [before], and [after] the change. */
    data class Update(val before: WorkItem, val after: WorkItem, val change: WorkItemChange) : PlannedChange

    /** A link of [type] from [number] to [target]. */
    data class AddLink(val number: Long, val target: Long, val type: LinkType) : PlannedChange

    /** The removal of the link [linkId] of [number], to [target] when the tracker lists it. */
    data class RemoveLink(val number: Long, val linkId: Long, val target: Long? = null) : PlannedChange

    /** A milestone, as it would be created. */
    data class CreateMilestone(val milestone: Milestone) : PlannedChange

    /** The change of a milestone: what it holds [before], and [after] the change. */
    data class UpdateMilestone(val before: Milestone, val after: Milestone) : PlannedChange

    /** A label, as it would be created. */
    data class CreateLabel(val label: Label) : PlannedChange

    /** The label [name] renamed to [newName]. */
    data class RenameLabel(val name: String, val newName: String) : PlannedChange

    /** The deletion of the label [name]. */
    data class DeleteLabel(val name: String) : PlannedChange
}

/**
 * The tracker [inner] with every write kept in [writes] instead of sent (links R24, dry-run R6), for a preview, a dry
 * run, or a synchronisation that sends them afterwards. A read answers what the tracker holds as the writes kept so far
 * would leave it: the description, the labels, the milestone, the assignees and the state of a changed work item, the
 * links added and removed, the milestones and the labels; the work items do not follow a milestone or a label renamed.
 * The guards of a real description write do not run: the connector's plan (providers R15) runs them, and answers a
 * change with the work item as read, which a run planned on the result cannot use.
 *
 * What was read once is not read again (dry-run § Non-functional requirements), the list of the work items apart: a
 * plan holds one picture of the tracker, and planning first costs no more reads than writing at once.
 *
 * Every member is written out and none is delegated with `by`: a write added to [DeliveryTracker] does not compile
 * here until it is kept or refused, so it can never reach the tracker through a preview.
 */
class PlanningTracker(private val inner: DeliveryTracker) : DeliveryTracker {
    val writes = mutableListOf<PlannedChange>()

    /** The work items read, as the writes kept so far would leave them. */
    private val items = mutableMapOf<Long, WorkItem>()
    private val changed = mutableSetOf<Long>()
    private val read = mutableMapOf<Long, List<Link>>()
    private val added = mutableMapOf<Long, List<Link>>()
    private val removed = mutableSetOf<Long>()
    private var milestones: List<Milestone>? = null
    private var labels: List<Label>? = null

    override val capabilities: Set<Capability> get() = inner.capabilities
    override val allowance: Allowance? get() = inner.allowance

    override suspend fun workItems(): List<WorkItem> = inner.workItems().map { item ->
        if (item.number in changed) items.getValue(item.number) else item.also { items[it.number] = it }
    }
    override suspend fun workItem(number: Long): WorkItem = items.getOrPut(number) { inner.workItem(number) }
    override suspend fun labels(): List<Label> = labels ?: inner.labels().also { labels = it }
    override suspend fun milestones(): List<Milestone> = milestones ?: inner.milestones().also { milestones = it }
    override suspend fun members(): List<Member> = inner.members()

    // A link kept is in the project of its work item, as the dependency run compares them (dependencies R17).
    override suspend fun links(number: Long): List<Link> =
        read.getOrPut(number) { inner.links(number) }.filter { it.linkId !in removed } + added[number].orEmpty().map { it.copy(projectId = items[number]?.projectId) }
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

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        val before = workItem(number)
        // Labels as the dependency run counts them: the removals first, then the additions.
        var after = before.copy(
            description = change.description ?: before.description,
            labels = (before.labels - change.removeLabels.toSet() + change.addLabels).distinct(),
        )
        when (val id = change.milestoneId) {
            null -> Unit
            0L -> after = after.copy(milestone = null, milestoneDueDate = null)
            else -> milestones().first { it.id == id }.let { after = after.copy(milestone = it.title, milestoneDueDate = it.dueDate) }
        }
        change.assigneeIds?.let { ids -> after = after.copy(assignees = inner.members().filter { it.id in ids }.map { it.username }) }
        // The day of a closing is the tracker's to give.
        change.open?.let { after = after.copy(state = if (it) WorkItemState.OPEN else WorkItemState.CLOSED, closedAt = null) }
        items[number] = after
        changed += number
        writes += PlannedChange.Update(before, after, change)
        return after
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType) {
        writes += PlannedChange.AddLink(number, target, type)
        val back = when (type) {
            LinkType.RELATES_TO -> LinkType.RELATES_TO
            LinkType.BLOCKS -> LinkType.IS_BLOCKED_BY
            LinkType.IS_BLOCKED_BY -> LinkType.BLOCKS
        }
        // A link kept has no identifier yet: a negative one, which no tracker gives, names it for a removal.
        val id = -writes.size.toLong()
        added[number] = added[number].orEmpty() + Link(id, target, null, type)
        added[target] = added[target].orEmpty() + Link(id, number, null, back)
    }

    // A person links two projects by one click, outside any plan (product R24): what no plan holds is refused, never sent.
    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean): Unit = throw UnsupportedOperationException("a plan holds no link to another project")

    override suspend fun removeLink(number: Long, linkId: Long) {
        writes += PlannedChange.RemoveLink(number, linkId, links(number).firstOrNull { it.linkId == linkId }?.number)
        removed += linkId
        for ((item, links) in added.toMap()) added[item] = links.filter { it.linkId != linkId }
    }

    override suspend fun createMilestone(milestone: MilestoneChange): Milestone {
        val known = milestones()
        // As for a link: a negative identifier, which no tracker gives.
        val created = Milestone(-writes.size - 1L, "", open = true).with(milestone)
        milestones = known + created
        writes += PlannedChange.CreateMilestone(created)
        return created
    }

    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone {
        val known = milestones()
        val before = known.firstOrNull { it.id == id } ?: throw TrackerException(TrackerError.MilestoneNotFound(id))
        val after = before.with(change)
        milestones = known.map { if (it.id == id) after else it }
        writes += PlannedChange.UpdateMilestone(before, after)
        return after
    }

    override suspend fun createLabel(name: String, color: String): Label {
        val known = labels()
        val created = Label(-writes.size - 1L, name, color, projectLabel = true)
        labels = known + created
        writes += PlannedChange.CreateLabel(created)
        return created
    }

    override suspend fun renameLabel(name: String, newName: String) {
        labels = labels().map { if (it.name == name) it.copy(name = newName) else it }
        writes += PlannedChange.RenameLabel(name, newName)
    }

    override suspend fun deleteLabel(name: String) {
        labels = labels().filter { it.name != name }
        writes += PlannedChange.DeleteLabel(name)
    }

    // The application adds no comment (GRD-12): what no plan holds is refused, never sent.
    override suspend fun addComment(number: Long, body: String): Unit = throw UnsupportedOperationException("a plan holds no comment")

    /** This milestone after [change] (providers R25): `null` leaves a part as it is, an empty date clears it. */
    private fun Milestone.with(change: MilestoneChange) = copy(
        title = change.title ?: title,
        startDate = if (change.startDate == null) startDate else change.startDate.ifEmpty { null },
        dueDate = if (change.dueDate == null) dueDate else change.dueDate.ifEmpty { null },
        description = change.description ?: description,
        open = change.open ?: open,
    )
}
