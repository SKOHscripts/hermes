package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.holding
import com.skohscripts.hermes.core.backlog.notDelivered
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.profile.DependencySettings
import kotlin.time.Instant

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
    /** The blockers its description declares: `#<number>` for a work item, `<path>#<number>` for one of another project, `request <number>` for a request that is not lifted. */
    val blockers: List<String> = emptyList(),
    /** Closed without being done, as the tracker or a label of the profile says it (product R12). */
    val notDelivered: Boolean = false,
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
 * the cache follows for the profile (storage R19), its blockers those its description declares, those that [elsewhere]
 * reads in other projects by their path (product R18), its parent the one of [parents]; the labels [notDelivered] say
 * that it was closed without being done (product R12).
 */
fun recording(
    dependencies: DependencySettings?, workItemLink: Regex, requestLink: Regex, parents: Map<Long, Long> = emptyMap(), notDelivered: List<String> = emptyList(),
    elsewhere: FarReader? = null,
): (WorkItem) -> RecordedItem {
    val held = holding(dependencies, workItemLink, requestLink, elsewhere)
    val format = dependencies?.sectionFormat(workItemLink, requestLink, elsewhere)
    return { item ->
        val now = held(item)
        val blockers = if (format == null) emptyList() else declaredBlockers(item.description, format).let { declared ->
            declared.workItems.distinct().sorted().map { "#$it" } + declared.elsewhere.map { it.path }.distinct().sorted() + (declared.requests - declared.liftedRequests.toSet()).distinct().sorted().map { "request $it" }
        }
        RecordedItem(
            item.number, item.title, item.description, item.state, item.labels, item.assignees, item.weight, item.author,
            now.release?.ifEmpty { null }, parents[item.number], item.createdAt, item.closedAt, item.dueDate, now.workflowState, now.blocked, blockers,
            notDelivered(item, notDelivered),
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

/**
 * What the history of the tracker gives for a work item (machine-learning R6): its [events], with their real days,
 * and the kinds of events that they replace in the base.
 */
data class TrackerHistory(val events: List<RecordedEvent>, val replaced: Set<EventKind>)

private val RELEASE_KINDS = setOf(EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED)
private val LABEL_KINDS = setOf(EventKind.STATE_LEFT, EventKind.STATE_ENTERED, EventKind.LABEL_REMOVED, EventKind.LABEL_ADDED)
private val BLOCKED_KINDS = setOf(EventKind.BLOCKED, EventKind.UNBLOCKED)

/**
 * The events that the history of the tracker gives for the work item [number], oldest first, each with its real
 * day and marked as the tracker's (machine-learning R6): a release entered or left for each of the
 * [milestoneEvents]; for each of the [labelEvents], the label added or removed, then the workflow state entered or
 * left when the label is one of the [workflowStates], or the blocked state when it is the [blockedLabel], both read
 * without case. An event without a readable day, or whose name the tracker lost, is left out, and so is one that
 * came after [until], the instant of the last refresh that listed the work item: the next refresh shows it.
 *
 * The milestone events, when one is kept, replace the releases of the base; the label events, its labels, its
 * workflow states and, for a profile with a blocked label, its blocked state. Without that label a work item is
 * blocked by what its description declares, which no history gives; and a history that gives nothing replaces
 * nothing.
 */
fun trackerHistory(
    number: Long,
    milestoneEvents: List<HistoryEvent>,
    labelEvents: List<HistoryEvent>,
    workflowStates: List<String>,
    blockedLabel: String?,
    until: String,
): TrackerHistory {
    val limit = Instant.parseOrNull(until)
    fun before(event: HistoryEvent): Boolean {
        val at = Instant.parseOrNull(event.createdAt)
        // A time that cannot be read is compared by its day.
        return if (at != null && limit != null) at <= limit else event.createdAt.take(10) <= until.take(10)
    }
    fun kept(events: List<HistoryEvent>) = events.filter { DAY.matches(it.createdAt.take(10)) && it.name.isNotEmpty() && before(it) }
    fun event(source: HistoryEvent, kind: EventKind, value: String = "") = RecordedEvent(number, source.createdAt.take(10), kind, value, fromTracker = true)
    val releases = kept(milestoneEvents).map { it to listOf(event(it, if (it.added) EventKind.RELEASE_ENTERED else EventKind.RELEASE_LEFT, it.name)) }
    val labels = kept(labelEvents).map { source ->
        val state = workflowStates.firstOrNull { it.equals(source.name, ignoreCase = true) }
        source to listOfNotNull(
            event(source, if (source.added) EventKind.LABEL_ADDED else EventKind.LABEL_REMOVED, source.name),
            state?.let { event(source, if (source.added) EventKind.STATE_ENTERED else EventKind.STATE_LEFT, it) },
            blockedLabel?.takeIf { it.equals(source.name, ignoreCase = true) }?.let { event(source, if (source.added) EventKind.BLOCKED else EventKind.UNBLOCKED) },
        )
    }
    val replaced = buildSet {
        if (releases.isNotEmpty()) addAll(RELEASE_KINDS)
        if (labels.isNotEmpty()) {
            addAll(LABEL_KINDS)
            if (blockedLabel != null) addAll(BLOCKED_KINDS)
        }
    }
    // A stable order: by day, the releases before the labels of the same day, then as the tracker lists them.
    return TrackerHistory((releases + labels).sortedBy { it.first.createdAt.take(10) }.flatMap { it.second }, replaced)
}

/**
 * The forecast of a release on a [day], as the base keeps it (machine-learning R19): the P50, P85 and P95 ends of
 * the current method (forecast R12), `YYYY-MM-DD`, each `null` without one; its [scope], the work items it holds,
 * and the [done] ones among them; its due date on that day; and its corrected dates (R64), `null` without one.
 */
data class RecordedForecast(
    val release: String, val day: String, val p50: String?, val p85: String?, val p95: String?, val scope: Int, val done: Int, val dueDate: String?,
    val correctedP50: String? = null, val correctedP85: String? = null,
)

/**
 * What the base keeps of the readiness of the releases on [day] (machine-learning R19): one forecast for each open
 * release, with the dates that [correct] gives it. A release that only work items name has no milestone to be closed, and
 * counts as open.
 */
fun forecastsOf(rows: List<Readiness>, day: String, correct: (Readiness) -> CorrectedDates? = { null }): List<RecordedForecast> = rows.filter { it.milestone?.open != false }.map {
    val corrected = correct(it)
    RecordedForecast(
        it.release, day, it.forecastP50?.toString(), it.forecastP85?.toString(), it.forecastP95?.toString(), it.total, it.done, it.dueDate?.toString(),
        corrected?.p50?.toString(), corrected?.p85?.toString(),
    )
}
