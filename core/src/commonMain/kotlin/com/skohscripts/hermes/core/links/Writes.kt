package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.TimestampLines
import com.skohscripts.hermes.core.guards.replaceOrAppendBlock
import com.skohscripts.hermes.core.guards.sameBlockContent
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.backlog.isEmpty
import com.skohscripts.hermes.core.guards.fold

/** What steers the writes of a sync (links R11 to R13): each part is off when its setting is absent or false. */
data class LinkWrites(
    val solvableState: String? = null,
    val solvableStatuses: List<String> = emptyList(),
    /** The labels that are a workflow state: a work item that has one does not become solvable. */
    val workflowStates: List<String> = emptyList(),
    val versionLabelPrefix: String? = null,
    val relatedLinks: Boolean = true,
    /** Who rates the requests: the block lists them, and their ratings say whether opinions diverge (links R21, R23). */
    val stakeholders: List<Stakeholder> = emptyList(),
    /** The words of the steering block and its markers; no block is written without both (links R22). */
    val steeringBlock: SteeringBlockSettings? = null,
    val steeringMarkers: Markers? = null,
    val requestAddress: String? = null,
    val arbitrateLabel: String? = null,
    val divergenceThreshold: Int = 2,
)

/** What the writes of a sync did (links R14): the work items as the tracker answered them, the error of each one that failed, the pairs marked. */
data class WriteResult(val written: List<WorkItem>, val errors: Map<Long, String>, val related: Int)

/** True when [status] starts with one of [triggerStatuses], without case or accents (links R11). */
fun statusIsSolvable(status: String, triggerStatuses: List<String>): Boolean {
    val folded = fold(status).trim()
    return folded.isNotEmpty() && triggerStatuses.any { trigger -> fold(trigger).trim().let { it.isNotEmpty() && folded.startsWith(it) } }
}

/**
 * The labels to add to and remove from [item] for the [links] that target it (links R11, R12): the solvable state
 * and the version labels. Nothing while one of the links was never read.
 */
fun plannedLabels(item: WorkItem, links: List<RequestLink>, rules: LinkWrites): WorkItemChange {
    if (links.isEmpty() || links.any { it.syncedAt == null }) return WorkItemChange()
    val add = mutableListOf<String>()
    val remove = mutableListOf<String>()
    val solvable = rules.solvableState
    val states = rules.workflowStates + listOfNotNull(solvable)
    if (solvable != null && links.all { statusIsSolvable(it.status, rules.solvableStatuses) } && item.labels.none { label -> states.any { it.equals(label, ignoreCase = true) } }) {
        add += solvable
    }
    rules.versionLabelPrefix?.let { prefix ->
        val wanted = versions(links).map { prefix + it }
        add += wanted.filter { it !in item.labels }
        remove += item.labels.filter { it.startsWith(prefix) && it !in wanted }
    }
    rules.arbitrateLabel?.let { label ->
        val diverge = links.any { opinionsDiverge(it, rules.stakeholders, rules.divergenceThreshold) }
        if (diverge && label !in item.labels) add += label
        if (!diverge && label in item.labels) remove += label
    }
    return WorkItemChange(addLabels = add, removeLabels = remove)
}

/**
 * The description of [item] with the steering block of the [links] that target it (links R22), or `null` when there
 * is nothing to write: no block in the profile, a link never read, or a block that already says the same thing,
 * its times aside. [now] is the time of the sync.
 */
fun plannedDescription(item: WorkItem, links: List<RequestLink>, rules: LinkWrites, now: String): String? {
    val texts = rules.steeringBlock ?: return null
    val markers = rules.steeringMarkers ?: return null
    if (links.isEmpty() || links.any { it.syncedAt == null }) return null
    val block = steeringBlock(links.sortedBy { it.request }, rules.stakeholders, texts, markers, rules.requestAddress, now)
    val held = markers.region.find(item.description)?.value
    if (held != null && sameBlockContent(held, block, TimestampLines("_" + texts.syncLine, texts.modified))) return null
    return replaceOrAppendBlock(item.description, block, markers)
}

private fun versions(links: List<RequestLink>) = links.mapNotNull { link -> link.version?.takeIf { it.isNotEmpty() } }.distinct()

/**
 * The writes of a sync on the work items of [links] (links R11 to R14, R22, R23): the labels and the steering block
 * of each work item, read live and changed once at the time [now], then the related marks between the work items of each link; with [only], these work items
 * alone, still planned with every link that targets them (links R20). A failure is told to [failed] and does not
 * stop the others.
 */
suspend fun writeWorkItems(
    links: List<RequestLink>,
    tracker: DeliveryTracker,
    rules: LinkWrites,
    failed: (String) -> Unit,
    only: Set<Long>? = null,
    now: String = "",
): WriteResult {
    val written = mutableListOf<WorkItem>()
    val errors = mutableMapOf<Long, String>()
    if (rules.solvableState != null || rules.versionLabelPrefix != null || rules.arbitrateLabel != null || rules.steeringBlock != null) {
        val targeting = links.flatMap { link -> link.workItems.map { it to link } }.groupBy({ it.first }, { it.second })
        for (number in targeting.keys.filter { only == null || it in only }.sorted()) {
            val requests = targeting.getValue(number)
            try {
                val item = tracker.workItem(number)
                val change = plannedLabels(item, requests, rules).copy(description = plannedDescription(item, requests, rules, now))
                val prefix = rules.versionLabelPrefix
                if (prefix != null && prefix.endsWith("::") && versions(requests).size > 1) {
                    failed(
                        "work item #$number: ${versions(requests).size} versions under the scoped prefix $prefix: " +
                            "the tracker keeps one label per scope; use a prefix that ends with one separator.",
                    )
                }
                if (!change.isEmpty()) written += tracker.update(number, change)
            } catch (e: TrackerException) {
                errors[number] = "work item #$number: ${e.message}"
                failed(errors.getValue(number))
            }
        }
    }
    val pairs = if (only == null) links else links.map { link -> link.copy(workItems = link.workItems.filter { it in only }) }
    return WriteResult(written, errors, if (rules.relatedLinks && Capability.RELATED_LINKS in tracker.capabilities) relate(pairs, tracker, failed) else 0)
}

/**
 * Sends to [tracker] the [planned] writes that [writeWorkItems] left in a [PlanningTracker], in order (dry-run R6), and
 * answers what they did as it would; the block between [markers] goes into the description of now, not into the one the
 * plan read (links R22). A failure is told to [failed] and does not stop the others.
 */
suspend fun sendWorkItems(planned: List<PlannedChange>, tracker: DeliveryTracker, markers: Markers?, failed: (String) -> Unit): WriteResult {
    val written = mutableListOf<WorkItem>()
    val errors = mutableMapOf<Long, String>()
    var related = 0
    for (write in planned) {
        when (write) {
            is PlannedChange.Update -> {
                val number = write.after.number
                try {
                    written += tracker.update(number, write.change.onLive(number, tracker, markers))
                } catch (e: TrackerException) {
                    errors[number] = "work item #$number: ${e.message}"
                    failed(errors.getValue(number))
                }
            }
            is PlannedChange.AddLink -> try {
                tracker.addLink(write.number, write.target, write.type)
                related++
            } catch (e: TrackerException) {
                if (!e.linkedAlready) failed("related #${write.number} and #${write.target}: ${e.message}")
            }
            else -> error("the sync of the links plans no such write: $write")
        }
    }
    return WriteResult(written, errors, related)
}

/** This change of work item [number], its block between [markers] put into the description it has now: what was typed or removed since the plan stays (links R22). */
private suspend fun WorkItemChange.onLive(number: Long, tracker: DeliveryTracker, markers: Markers?): WorkItemChange {
    val block = markers?.region?.find(description ?: return this)?.value ?: return this
    return copy(description = replaceOrAppendBlock(tracker.workItem(number).description, block, markers))
}

/** GitLab refuses with 422 to relate a parent and its child: the pair is linked already (links R13). */
private val TrackerException.linkedAlready: Boolean get() = (reason as? TrackerError.HttpStatus)?.status == 422

/** Marks the work items of each link as related, pair by pair (links R13); the number of marks added. */
private suspend fun relate(links: List<RequestLink>, tracker: DeliveryTracker, failed: (String) -> Unit): Int {
    // shortcut: a link to the same number in another project counts as there; compare the project when links cross projects.
    val linked = mutableMapOf<Long, Set<Long>>()
    val asked = mutableSetOf<Pair<Long, Long>>()
    var added = 0
    for (link in links) {
        for ((index, a) in link.workItems.withIndex()) {
            for (b in link.workItems.drop(index + 1)) {
                // A pair is asked once per sync, whatever the answer and the link that holds it.
                if (!asked.add(minOf(a, b) to maxOf(a, b))) continue
                try {
                    if (b in linked.getOrPut(a) { tracker.links(a).map { it.number }.toSet() }) continue
                    tracker.addLink(a, b, LinkType.RELATES_TO)
                    added++
                } catch (e: TrackerException) {
                    if (!e.linkedAlready) failed("related #$a and #$b: ${e.message}")
                }
            }
        }
    }
    return added
}

/** This link after the writes of [result] (links R14): the error of one of its work items, and [now] as its last sync when one was written. */
fun RequestLink.afterWrites(result: WriteResult, now: String): RequestLink = copy(
    error = error ?: workItems.firstNotNullOfOrNull { result.errors[it] },
    syncedAt = if (result.written.any { it.number in workItems }) now else syncedAt,
)
