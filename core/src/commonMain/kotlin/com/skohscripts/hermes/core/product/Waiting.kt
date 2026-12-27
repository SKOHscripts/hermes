package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** A tracker of a product as its waits are read (product R26): its `name`, its cached [items] and what [blockers] hold each of them. */
class WaitingTracker(val name: String, val items: List<WorkItem>, val blockers: Map<Long, DeclaredBlockers>)

/** An open [item] of [tracker] that waits for the [blocker] of another tracker of the product, for that many [days], `null` when unknown (product R26). */
class Waiting(val tracker: String, val item: WorkItem, val blocker: FarItem, val days: Int?)

/**
 * The work items of the [trackers] of a product that wait for another (product R26), one for each blocker of another tracker of the product that
 * is not lifted: the longest wait first, the unknown ones last, then in the order of the trackers and of the numbers.
 */
fun waitingElsewhere(trackers: List<WaitingTracker>, today: LocalDate): List<Waiting> {
    val order = trackers.withIndex().associate { (index, one) -> one.name to index }
    return trackers.flatMap { tracker ->
        tracker.items.filter { it.state == WorkItemState.OPEN }.flatMap { item ->
            val days = item.blockedSince?.let { runCatching { LocalDate.parse(it.take(10)).daysUntil(today) }.getOrNull() }
            tracker.blockers[item.number]?.elsewhere.orEmpty()
                .filter { blocker -> blocker.ref != null && blocker.ref.tracker != tracker.name && !blocker.status.lifted }
                .map { Waiting(tracker.name, item, it, days) }
        }
    }.sortedWith(
        compareByDescending<Waiting> { it.days ?: -1 }.thenBy { order[it.tracker] }.thenBy { it.item.number }
            .thenBy { order[it.blocker.ref!!.tracker] }.thenBy { it.blocker.ref!!.number },
    )
}
