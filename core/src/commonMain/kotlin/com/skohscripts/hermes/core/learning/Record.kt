package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.holding
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.profile.DependencySettings

/**
 * What the learning base knows of a work item, open or closed (machine-learning R5). Dates are the tracker's ISO 8601
 * text, as the neutral model carries them.
 */
data class RecordedItem(
    val number: Long,
    val title: String,
    val description: String,
    val state: WorkItemState,
    val labels: List<String> = emptyList(),
    val assignees: List<String> = emptyList(),
    val weight: Int? = null,
    val author: String? = null,
    val release: String? = null,
    /** The number of its parent in the same project. */
    val parent: Long? = null,
    val createdAt: String? = null,
    val closedAt: String? = null,
    val dueDate: String? = null,
    /** Its workflow state and whether it is blocked, as the profile reads them (storage R19). */
    val workflowState: String? = null,
    val blocked: Boolean = false,
    /** The blockers its description declares: `#<number>` for a work item, `request <number>` for a request that is not lifted. */
    val blockers: List<String> = emptyList(),
)

/** What happens to a work item (machine-learning R5). */
enum class EventKind {
    RELEASE_LEFT, RELEASE_ENTERED, STATE_LEFT, STATE_ENTERED, BLOCKED, UNBLOCKED, LABEL_REMOVED, LABEL_ADDED, WEIGHT_CHANGED,
    ASSIGNEE_REMOVED, ASSIGNEE_ADDED, BLOCKER_LIFTED, BLOCKER_DECLARED, CLOSED, REOPENED,
}

/**
 * An event of the work item [number] on [day], `YYYY-MM-DD`: [value] is the release, the state, the label, the
 * assignee or the blocker it names, the new weight, or nothing. [fromTracker] when the day is the one the history of
 * the tracker gives, and not the day of a refresh (machine-learning R6).
 */
data class RecordedEvent(val number: Long, val day: String, val kind: EventKind, val value: String = "", val fromTracker: Boolean = false)

/**
 * What the base keeps of a work item of a project (machine-learning R5): its state and its blocked state are those
 * the cache follows for the profile (storage R19), its blockers those its description declares, its parent the one
 * of [parents].
 */
fun recording(dependencies: DependencySettings?, workItemLink: Regex, parents: Map<Long, Long> = emptyMap()): (WorkItem) -> RecordedItem {
    val held = holding(dependencies, workItemLink)
    val format = dependencies?.sectionFormat(workItemLink)
    return { item ->
        val now = held(item)
        val blockers = if (format == null) emptyList() else declaredBlockers(item.description, format).let { declared ->
            declared.workItems.distinct().sorted().map { "#$it" } + (declared.requests - declared.liftedRequests.toSet()).distinct().sorted().map { "request $it" }
        }
        RecordedItem(
            item.number, item.title, item.description, item.state, item.labels, item.assignees, item.weight, item.author,
            now.release?.ifEmpty { null }, parents[item.number], item.createdAt, item.closedAt, item.dueDate, now.workflowState, now.blocked, blockers,
        )
    }
}

private val DAY = Regex("""\d{4}-\d{2}-\d{2}""")

/**
 * The events that a refresh of [today] shows for a work item the base held as [previous], in a fixed order
 * (machine-learning R6). Every event bears the day of the refresh, but a closing, which bears the day the tracker
 * gives it. At first sight, [previous] `null`, a closed work item shows its closing and nothing else: what happened
 * before is the history of the tracker's to say (R57).
 */
fun eventsOf(previous: RecordedItem?, now: RecordedItem, today: String): List<RecordedEvent> {
    val events = mutableListOf<RecordedEvent>()
    fun add(kind: EventKind, value: String = "") {
        events += RecordedEvent(now.number, today, kind, value)
    }
    fun moved(before: String?, after: String?, left: EventKind, entered: EventKind) {
        if (before == after) return
        before?.let { add(left, it) }
        after?.let { add(entered, it) }
    }
    fun changed(before: List<String>, after: List<String>, gone: EventKind, come: EventKind) {
        (before.toSet() - after.toSet()).sorted().forEach { add(gone, it) }
        (after.toSet() - before.toSet()).sorted().forEach { add(come, it) }
    }
    fun closing() {
        val day = now.closedAt?.take(10)?.takeIf { DAY.matches(it) && it <= today }
        if (day != null) events += RecordedEvent(now.number, day, EventKind.CLOSED, fromTracker = true) else if (previous != null) add(EventKind.CLOSED)
    }
    if (previous == null) {
        if (now.state == WorkItemState.CLOSED) closing()
        return events
    }
    moved(previous.release, now.release, EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED)
    moved(previous.workflowState, now.workflowState, EventKind.STATE_LEFT, EventKind.STATE_ENTERED)
    if (previous.blocked != now.blocked) add(if (now.blocked) EventKind.BLOCKED else EventKind.UNBLOCKED)
    changed(previous.labels, now.labels, EventKind.LABEL_REMOVED, EventKind.LABEL_ADDED)
    if (previous.weight != now.weight) add(EventKind.WEIGHT_CHANGED, now.weight?.toString().orEmpty())
    changed(previous.assignees, now.assignees, EventKind.ASSIGNEE_REMOVED, EventKind.ASSIGNEE_ADDED)
    changed(previous.blockers, now.blockers, EventKind.BLOCKER_LIFTED, EventKind.BLOCKER_DECLARED)
    if (previous.state != now.state) {
        if (now.state == WorkItemState.CLOSED) closing() else add(EventKind.REOPENED)
    }
    return events
}
