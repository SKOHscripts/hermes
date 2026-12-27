package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.dependencies.RunWrite
import kotlinx.html.FlowContent
import kotlinx.html.p

/** The [labels] that a plan adds and that the project does not have, or why its labels are [unread] (dry-run R8). */
internal class NewLabels(val labels: Set<String> = emptySet(), val unread: String? = null)

/** The labels that this write adds. */
internal val PlannedChange.added: List<String> get() = if (this is PlannedChange.Update) after.labels - before.labels.toSet() else emptyList()
internal val RunWrite.added: List<String> get() = change?.addLabels.orEmpty()

/**
 * This plan as a page shows it (dry-run R8): with the labels that it adds and that the project does not have. One that a
 * work item bears, by its number in [cached], is there; the [tracker] is asked for the others only.
 */
internal suspend fun Planned.checked(tracker: DeliveryTracker, cached: Map<Long, WorkItem>): Planned {
    val unknown = (changes.flatMap { it.added } + run?.writes.orEmpty().flatMap { it.added }).toSet() - cached.values.flatMapTo(HashSet()) { it.labels }
    if (unknown.isEmpty()) return this
    val found = try {
        NewLabels(unknown - tracker.labels().mapTo(HashSet()) { it.name })
    } catch (e: TrackerException) {
        NewLabels(unread = e.message.orEmpty())
    }
    return Planned(read, failures, changes, sections, run, noRun, found)
}

/** The same operation with its plan [checked]. */
internal suspend fun HeldBack.checked(tracker: DeliveryTracker, cached: Map<Long, WorkItem>) = HeldBack(operation, planned.checked(tracker, cached), toConfirm, at)

/** Above the writes, how many labels the project does not have, or why nobody knows (dry-run R8). */
internal fun FlowContent.countedLabels(new: NewLabels) {
    if (new.unread != null) p { +message("held.labelsUnread", new.unread) }
    if (new.labels.isNotEmpty()) p { +message("held.newLabels", new.labels.size) }
}

/** In the row of a write that adds the labels [added], those that the project does not have (dry-run R8). */
internal fun FlowContent.markedLabels(added: List<String>, new: NewLabels) {
    for (label in added.filter { it in new.labels }) under {
        chip(message("held.newLabel"), "short")
        +" $label"
    }
}
