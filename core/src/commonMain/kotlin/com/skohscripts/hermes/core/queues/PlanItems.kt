package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.priorityLevel
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.NEXT_TO_START
import com.skohscripts.hermes.core.profile.WorkQueueSettings

/** The queue rules of a profile (work-queues R2): its `workQueues` object, the near-final states of `dependencies` and what they cannot tell (work-queues R41). */
fun queueRules(dependencies: DependencySettings, queues: WorkQueueSettings): QueueRules = QueueRules(
    stateQueues = mapOf(
        Queue.INTEGRATED to queues.stateQueues.integrated,
        Queue.TO_INTEGRATE to queues.stateQueues.toIntegrate,
        Queue.CONTROL_AND_MONITORING to queues.stateQueues.controlAndMonitoring,
        Queue.DEVELOPMENT to queues.stateQueues.development,
        Queue.NEXT_TO_START to queues.stateQueues.nextToStart,
        Queue.TO_SPECIFY to queues.stateQueues.toSpecify,
        Queue.TO_DRAFT_REQUIREMENTS to queues.stateQueues.toDraftRequirements,
    ),
    acceptanceValues = queues.acceptance?.let {
        mapOf(
            Queue.ACCEPTANCE_VALIDATED to it.validated,
            Queue.ACCEPTANCE_IN_PROGRESS to it.inProgress,
            Queue.ACCEPTANCE_TO_ASSIGN to it.toAssign,
        )
    }.orEmpty(),
    nearFinalStates = dependencies.nearFinalStates,
    solvableState = queues.solvableState,
    withoutState = if (queues.withoutState == NEXT_TO_START) Queue.NEXT_TO_START else Queue.TO_QUALIFY,
    untold = setOfNotNull(
        AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE.takeIf { dependencies.blockedLabel.isNullOrEmpty() },
        AnomalyKind.NO_STATE.takeIf { dependencies.workflowStates.isEmpty() },
        AnomalyKind.NO_PRIORITY.takeIf { dependencies.priorityScale.isEmpty() },
    ),
    dueSoonDays = queues.dueSoonDays,
)

/** The work items of a tracker as the planner sees them, read through the profile (work-queues R20), with their [links] in a product of several (product R18). */
fun planItems(items: List<WorkItem>, dependencies: DependencySettings, queues: WorkQueueSettings, workItemLink: Regex, requestLink: Regex, links: TrackerLinks? = null): List<PlanItem> {
    val format = dependencies.sectionFormat(workItemLink, requestLink)
    val themes = dependencies.themes
    val acceptance = queues.acceptance?.prefix?.trim().orEmpty()
    return items.map { item ->
        val declared = links?.blockers?.get(item.number) ?: declaredBlockers(item.description, format)
        PlanItem(
            id = item.number,
            open = item.state == WorkItemState.OPEN,
            workflowState = workflowState(item.labels, dependencies.workflowStates),
            blocked = !dependencies.blockedLabel.isNullOrEmpty() && item.labels.any { it.equals(dependencies.blockedLabel, ignoreCase = true) },
            acceptance = if (acceptance.isEmpty()) null else item.labels.firstOrNull { it.startsWith(acceptance, ignoreCase = true) }?.substring(acceptance.length)?.trim(),
            priority = priorityLevel(item.labels, dependencies.priorityScale),
            importance = item.labels.firstNotNullOfOrNull { label ->
                when {
                    label.equals(queues.importance?.mustHave, ignoreCase = true) -> Importance.MUST_HAVE
                    label.equals(queues.importance?.optional, ignoreCase = true) -> Importance.OPTIONAL
                    else -> null
                }
            },
            // A label that goes on with the separator belongs to another family written with the same prefix.
            themes = if (themes == null) emptyList() else item.labels.filter { it.startsWith(themes.prefix) }.map { it.substring(themes.prefix.length) }
                .filterNot { it.startsWith(themes.separator) },
            blockedBy = declared.workItems,
            requestBlockers = declared.requests - declared.liftedRequests.toSet(),
            assignees = item.assignees,
            dueDate = item.dueDate,
            createdAt = item.createdAt,
            stateSince = item.stateSince,
            release = item.milestone,
            releaseDue = item.milestoneDueDate,
            notDelivered = item.notDelivered,
            blockedElsewhere = declared.elsewhere.filterNot { it.status.lifted },
            unblocksElsewhere = links?.blocks?.get(item.number).orEmpty(),
            leftOut = item.labels.filter { label -> queues.leftOut.any { it.equals(label, ignoreCase = true) } },
        )
    }
}

/** A work item that a person took in "To do" from a tracker that is not in it (work-queues R43): the name of its [tracker] and its [title] as they were, the [role] that took it, `null` while none signs in, and the [day]. */
data class TakenItem(val item: ItemAddress, val tracker: String, val title: String, val role: String?, val day: String)

/**
 * The open ones of [items] that a person took from this tracker, by number ([taken], work-queues R43): of what each waits for there, only what is not
 * lifted, since the list holds nothing else of the tracker; and no label leaves out what a person took.
 */
fun takenItems(items: List<WorkItem>, taken: Set<Long>, dependencies: DependencySettings, queues: WorkQueueSettings, workItemLink: Regex, requestLink: Regex, links: TrackerLinks? = null): List<PlanItem> {
    val read = items.associateBy { it.number }
    fun lifted(number: Long) = read[number]?.let { blockerStatus(DependencyItem(number, it.state == WorkItemState.OPEN, labels = it.labels), dependencies.nearFinalStates).lifted } == true
    return planItems(taken.mapNotNull(read::get).filter { it.state == WorkItemState.OPEN }, dependencies, queues, workItemLink, requestLink, links)
        .map { one -> one.copy(blockedBy = one.blockedBy.filterNot(::lifted), leftOut = emptyList()) }
}

/** These rules for the work items taken from a tracker (work-queues R43): one without state is ready to start, and what one lacks is for the team of its tracker to say. */
fun QueueRules.ofTaken(): QueueRules = copy(withoutState = Queue.NEXT_TO_START, untold = AnomalyKind.entries.toSet() - AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER)

/** The state among [workflowStates] that [labels] name, without case; the most advanced one wins when they name two. */
fun workflowState(labels: List<String>, workflowStates: List<String>): String? =
    labels.maxOfOrNull { label -> workflowStates.indexOfFirst { it.equals(label.trim(), ignoreCase = true) } }?.takeIf { it >= 0 }?.let(workflowStates::get)
