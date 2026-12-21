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

    /** The removal of the link [linkId] of [number]. */
    data class RemoveLink(val number: Long, val linkId: Long) : PlannedChange
}

/**
 * The tracker [inner] with every write kept in [writes] instead of sent (links R24), for a preview. A read answers what
 * the tracker holds as the writes kept so far would leave it: the description, the labels, the milestone and the
 * assignees of a changed work item, the links added and removed. The guards of a real description write do not run:
 * the connector's plan (providers R15) runs them, and answers a change with the work item as read, which a run planned
 * on the result cannot use.
 *
 * Every member is written out and none is delegated with `by`: a write added to [DeliveryTracker] does not compile
 * here until it is kept or refused, so it can never reach the tracker through a preview.
 */
class PlanningTracker(private val inner: DeliveryTracker) : DeliveryTracker {
    val writes = mutableListOf<PlannedChange>()
    private val changed = mutableMapOf<Long, WorkItem>()
    private val added = mutableMapOf<Long, List<Link>>()
    private val removed = mutableSetOf<Long>()

    override val capabilities: Set<Capability> get() = inner.capabilities

    override suspend fun workItems(): List<WorkItem> = inner.workItems().map { changed[it.number] ?: it }
    override suspend fun workItem(number: Long): WorkItem = changed[number] ?: inner.workItem(number)
    override suspend fun labels(): List<Label> = inner.labels()
    override suspend fun milestones(): List<Milestone> = inner.milestones()
    override suspend fun members(): List<Member> = inner.members()
    override suspend fun links(number: Long): List<Link> = inner.links(number).filter { it.linkId !in removed } + added[number].orEmpty()
    override suspend fun labelEvents(number: Long): List<HistoryEvent> = inner.labelEvents(number)
    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> = inner.milestoneEvents(number)
    override suspend fun comments(number: Long): List<Comment> = inner.comments(number)
    override suspend fun family(number: Long): WorkItemFamily = inner.family(number)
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
            else -> inner.milestones().first { it.id == id }.let { after = after.copy(milestone = it.title, milestoneDueDate = it.dueDate) }
        }
        change.assigneeIds?.let { ids -> after = after.copy(assignees = inner.members().filter { it.id in ids }.map { it.username }) }
        changed[number] = after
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

    override suspend fun removeLink(number: Long, linkId: Long) {
        writes += PlannedChange.RemoveLink(number, linkId)
        removed += linkId
        for ((item, links) in added.toMap()) added[item] = links.filter { it.linkId != linkId }
    }

    // What no preview plans is refused, never sent.
    override suspend fun createMilestone(milestone: MilestoneChange): Milestone = refused("a milestone is created")
    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone = refused("a milestone is changed")
    override suspend fun createLabel(name: String, color: String): Label = refused("a label is created")
    override suspend fun renameLabel(name: String, newName: String): Unit = refused("a label is renamed")
    override suspend fun deleteLabel(name: String): Unit = refused("a label is deleted")
    override suspend fun addComment(number: Long, body: String): Unit = refused("a comment is added")

    private fun refused(what: String): Nothing = throw UnsupportedOperationException("a preview writes nothing: $what")
}
