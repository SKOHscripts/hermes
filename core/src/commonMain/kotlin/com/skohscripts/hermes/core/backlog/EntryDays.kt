package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.queues.workflowState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.Serializable

/** The days after which a recorded state duration is deleted (storage R20). */
const val DURATION_KEPT_DAYS = 550

/** What the cache follows of a work item from one refresh to the next (storage R19). */
data class Held(val release: String?, val workflowState: String?, val blocked: Boolean)

/** The days, `YYYY-MM-DD`, a work item entered its release, its workflow state and its blocked state (storage R19). */
data class EntryDays(val release: String? = null, val state: String? = null, val blocked: String? = null)

/** The whole [days] a work item spent in a workflow [state] it left (storage R20). */
data class StateDuration(val state: String, val days: Int)

/**
 * The entry days on [today] of an item that holds [now] and held [previous] at the last refresh, with the days [since]
 * recorded then, and the duration of the state it left (storage R19, R20). At first sight, [previous] `null`, the
 * days are prudent bounds: the creation for the release, the last update for the rest.
 */
fun entryDays(now: Held, previous: Held?, since: EntryDays, createdAt: String?, updatedAt: String?, today: String): Pair<EntryDays, StateDuration?> {
    fun day(text: String?) = text?.take(10)?.ifEmpty { null }
    if (previous == null) {
        return EntryDays(day(createdAt).takeIf { now.release != null }, day(updatedAt).takeIf { now.workflowState != null }, day(updatedAt).takeIf { now.blocked }) to null
    }
    val left = previous.workflowState?.takeIf { it != now.workflowState }?.let { state ->
        runCatching { LocalDate.parse(since.state!!).daysUntil(LocalDate.parse(today)) }.getOrNull()?.takeIf { it >= 0 }?.let { StateDuration(state, it) }
    }
    return EntryDays(
        release = if (now.release == null) null else since.release?.takeIf { now.release == previous.release } ?: today,
        state = if (now.workflowState == null) null else since.state?.takeIf { now.workflowState == previous.workflowState } ?: today,
        blocked = if (!now.blocked) null else since.blocked?.takeIf { previous.blocked } ?: today,
    ) to left
}

/** A stay in a workflow [state] that the history of the tracker shows: [days] long, left on the day [leftOn] (storage R24). */
data class Stay(val state: String, val days: Int, val leftOn: String)

/** What the history of the tracker settles of a work item (storage R24): each entry day it gives, `null` for one it does not, and the stays it shows. */
data class ItemHistory(val release: String? = null, val state: String? = null, val blocked: String? = null, val stays: List<Stay> = emptyList())

/** How far a reading of the history that stopped is (storage R25): the work items [read] out of the [items] cached. */
@Serializable
data class CutReading(val read: Int, val items: Int)

/** The events of the work item [number] that a reading keeps for the next one, and what they rest on, [seen] in the cache and in the profile (storage R25). */
@Serializable
data class KeptEvents(val number: Long, val seen: String, val milestones: List<HistoryEvent>, val labels: List<HistoryEvent>)

/**
 * What the [milestoneEvents] and the [labelEvents] of a work item that holds [now] settle (storage R24), the states
 * being [workflowStates] and the blocked state the label [blockedLabel], both read without case.
 */
fun itemHistory(now: Held, milestoneEvents: List<HistoryEvent>, labelEvents: List<HistoryEvent>, workflowStates: List<String>, blockedLabel: String?): ItemHistory {
    fun dated(events: List<HistoryEvent>) = events.mapNotNull { event -> runCatching { LocalDate.parse(event.createdAt.take(10)) }.getOrNull()?.let { event to it } }.sortedBy { it.first.createdAt }
    // The day of the last addition that no removal followed.
    fun since(events: List<HistoryEvent>, matches: (String) -> Boolean) =
        dated(events).filter { matches(it.first.name) }.fold(null as LocalDate?) { _, (event, day) -> day.takeIf { event.added } }?.toString()
    val entered = mutableMapOf<String, LocalDate>()
    val stays = mutableListOf<Stay>()
    for ((event, day) in dated(labelEvents)) {
        val state = workflowStates.firstOrNull { it.equals(event.name, ignoreCase = true) } ?: continue
        if (event.added) entered[state] = day else entered.remove(state)?.daysUntil(day)?.takeIf { it >= 0 }?.let { stays += Stay(state, it, day.toString()) }
    }
    return ItemHistory(
        release = now.release?.let { release -> since(milestoneEvents) { it == release } },
        state = now.workflowState?.let { entered[it]?.toString() },
        blocked = blockedLabel?.takeIf { now.blocked }?.let { label -> since(labelEvents) { it.equals(label, ignoreCase = true) } },
        stays = stays,
    )
}

/** A work item with its entry days, and the duration of the state it [left] (storage R19, R20). */
data class TrackedItem(val item: WorkItem, val left: StateDuration? = null)

/** What gives a work item read from the tracker its entry days on a day, from the cached item of its number, `null` at first sight. */
typealias EntryTracking = (previous: WorkItem?, item: WorkItem, today: String) -> TrackedItem

/** The tracking that follows nothing: a work item keeps the days it carries. */
val NO_TRACKING: EntryTracking = { _, item, _ -> TrackedItem(item) }

/** What a work item holds by the profile (storage R19), a blocker that [elsewhere] reads in another project included: see [entryTracking]. */
fun holding(dependencies: DependencySettings?, workItemLink: Regex, requestLink: Regex, elsewhere: FarReader? = null): (WorkItem) -> Held {
    val format = dependencies?.sectionFormat(workItemLink, requestLink, elsewhere)
    return fun(item: WorkItem): Held {
        if (dependencies == null) return Held(item.milestone, null, false)
        val label = dependencies.blockedLabel
        val blocked = if (label.isNullOrEmpty()) {
            // A lifted request blocks nothing, as in the plan (work-queues R20).
            declaredBlockers(item.description, format!!).let { it.workItems.isNotEmpty() || it.elsewhere.isNotEmpty() || (it.requests - it.liftedRequests.toSet()).isNotEmpty() }
        } else {
            item.labels.any { it.equals(label, ignoreCase = true) }
        }
        return Held(item.milestone, workflowState(item.labels, dependencies.workflowStates), blocked)
    }
}

/** Whether [item] was closed without being done, as its tracker says it or as one of the [labels] of the profile does (product R12). */
fun notDelivered(item: WorkItem, labels: List<String>): Boolean =
    item.notDelivered || item.state == WorkItemState.CLOSED && item.labels.any { label -> labels.any { it.equals(label, ignoreCase = true) } }

/**
 * The tracking of a profile (storage R19): the release is the milestone, the state the workflow state of
 * [dependencies], and an item is blocked when it bears their blocked label or, without one, when its blocked-by
 * section declares a blocker. Without [dependencies] only the release is followed. A closed item that bears one of the
 * labels [notDelivered] was not done, and the state it left has no duration (product R12). [elsewhere] reads the
 * blockers of other projects, in a product of several trackers (product R18).
 */
fun entryTracking(
    dependencies: DependencySettings?, workItemLink: Regex, requestLink: Regex, notDelivered: List<String> = emptyList(), elsewhere: FarReader? = null,
): EntryTracking {
    val held = holding(dependencies, workItemLink, requestLink, elsewhere)
    return { previous, item, today ->
        val (days, left) = entryDays(held(item), previous?.let(held), EntryDays(previous?.releaseSince, previous?.stateSince, previous?.blockedSince), item.createdAt, item.updatedAt, today)
        val undone = notDelivered(item, notDelivered)
        TrackedItem(item.copy(releaseSince = days.release, stateSince = days.state, blockedSince = days.blocked, notDelivered = undone), left.takeUnless { undone })
    }
}
