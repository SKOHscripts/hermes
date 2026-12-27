package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.product.FarItem

/**
 * A work item as the dependency engine sees it (dependencies § Business rules), built by the caller from the tracker,
 * the section and the native links: its work-item [blockedBy] (R5), its [requestBlockers] and [liftedRequests] (R2),
 * its [priority] level (R12) and its [release], the title of its milestone; the blockers that the project does not hold,
 * [elsewhere], come with their status (product R18, R19).
 */
data class DependencyItem(
    val id: Long,
    val open: Boolean,
    val labels: List<String> = emptyList(),
    val blockedBy: List<Long> = emptyList(),
    val requestBlockers: List<Long> = emptyList(),
    val liftedRequests: List<Long> = emptyList(),
    val priority: Int? = null,
    val release: String? = null,
    val elsewhere: List<FarItem> = emptyList(),
)

/** The status of a work item that blocks another one (dependencies R6); only three are written, plus unread. */
enum class BlockerStatus {
    UNREAD, OPEN, DEVELOPMENT_FINISHED, CLOSED;

    val lifted: Boolean get() = this == DEVELOPMENT_FINISHED || this == CLOSED
}

/** The status of [blocker], `null` when it was not read (dependencies R6). */
fun blockerStatus(blocker: DependencyItem?, nearFinal: List<String>): BlockerStatus = when {
    blocker == null -> BlockerStatus.UNREAD
    !blocker.open -> BlockerStatus.CLOSED
    blocker.labels.any { label -> nearFinal.any { it.equals(label, ignoreCase = true) } } -> BlockerStatus.DEVELOPMENT_FINISHED
    else -> BlockerStatus.OPEN
}

/** True when the open [item] still waits for a request not lifted, or a work item of [items] or of another project not lifted (dependencies R7, product R18). */
fun isBlocked(item: DependencyItem, items: Map<Long, DependencyItem>, nearFinal: List<String>): Boolean =
    item.open && (
        item.requestBlockers.any { it !in item.liftedRequests } ||
            item.blockedBy.any { it != item.id && !blockerStatus(items[it], nearFinal).lifted } ||
            item.elsewhere.any { !it.status.lifted }
        )

/**
 * The labels to change so that an item's derived state says [blocked] (dependencies R8): the [blockedLabel] set, or
 * removed with the [fallbackState] added when no other of the workflow [states] remains; `null` label, no change.
 */
fun derivedStateChange(labels: List<String>, blocked: Boolean, blockedLabel: String?, fallbackState: String?, states: List<String>): WorkItemChange {
    if (blockedLabel.isNullOrEmpty()) return WorkItemChange()
    val present = labels.filter { it.equals(blockedLabel, ignoreCase = true) }
    if (blocked) return if (present.isEmpty()) WorkItemChange(addLabels = listOf(blockedLabel)) else WorkItemChange()
    if (present.isEmpty()) return WorkItemChange()
    // The blocked label is not a state that remains, even when the workflow lists it.
    val others = states.filterNot { it.equals(blockedLabel, ignoreCase = true) }
    if (labels.any { label -> others.any { it.equals(label, ignoreCase = true) } }) return WorkItemChange(removeLabels = present)
    return WorkItemChange(addLabels = listOfNotNull(fallbackState?.takeIf { it.isNotEmpty() }), removeLabels = present)
}

/**
 * The labels after [add] and [remove] on a tracker with exclusive scoped labels (dependencies R40): the removals
 * first, then each addition in turn, a scoped label "a::b" replacing the labels of its scope, the text before its
 * last double colon.
 */
fun applyLabelChange(labels: List<String>, add: List<String>, remove: List<String>): List<String> {
    val after = labels.filterNot { it in remove }.toMutableList()
    for (label in add) {
        if (SCOPE in label) {
            val scope = label.substringBeforeLast(SCOPE)
            after.removeAll { SCOPE in it && it.substringBeforeLast(SCOPE) == scope }
        }
        if (label !in after) after += label
    }
    return after
}

/**
 * This change with the removals that the scope rule implies on an item that bears [labels] (dependencies R20): what
 * a tracker with exclusive scoped labels removes by itself is removed by the change, so the labels after it are the
 * same on a tracker without them.
 */
fun WorkItemChange.withScopeRule(labels: List<String>): WorkItemChange {
    val after = applyLabelChange(labels, addLabels, removeLabels)
    val replaced = labels.filter { it !in after && it !in removeLabels }
    return if (replaced.isEmpty()) this else copy(removeLabels = removeLabels + replaced)
}

/** What ends the scope of a scoped label. */
private const val SCOPE = "::"

/** The derived-state changes of the open [items], by number, the empty ones left out: a closed item is never changed (R8). */
fun derivedStateChanges(
    items: List<DependencyItem>,
    nearFinal: List<String>,
    blockedLabel: String?,
    fallbackState: String?,
    states: List<String>,
): Map<Long, WorkItemChange> {
    val read = items.associateBy { it.id }
    return items.filter { it.open }
        .associate { it.id to derivedStateChange(it.labels, isBlocked(it, read, nearFinal), blockedLabel, fallbackState, states) }
        .filterValues { it != WorkItemChange() }
}
