package com.skohscripts.hermes.core

import kotlinx.serialization.Serializable

/**
 * A work item of a delivery tracker, the neutral model (decision 0004, providers R1). The fields after [webUrl] have
 * defaults, so a tracker that gives only the first four builds it as the skeleton did. Dates are the tracker's ISO 8601
 * text.
 */
data class WorkItem(
    /** Unique in its project, from 1. */
    val number: Long,
    /** Any text, possibly empty. */
    val title: String,
    val state: WorkItemState,
    val webUrl: String,
    /** Empty when the tracker gives none. */
    val description: String = "",
    val labels: List<String> = emptyList(),
    val milestone: String? = null,
    val milestoneDueDate: String? = null,
    /** Usernames. */
    val assignees: List<String> = emptyList(),
    val author: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val closedAt: String? = null,
    val dueDate: String? = null,
    /** Read, never written (GRD-08); absent on a tracker edition without weights. */
    val weight: Int? = null,
    val commentCount: Int = 0,
    /** The tracker's ID of the item's project, which its links name (dependencies R17); absent when the tracker gives none. */
    val projectId: Long? = null,
    /**
     * The days, `YYYY-MM-DD`, the item entered its release, its workflow state and its blocked state: recorded by the
     * cache (storage R19), never read from the tracker nor written to it.
     */
    val releaseSince: String? = null,
    val stateSince: String? = null,
    val blockedSince: String? = null,
    /** Closed without being done (product R12): said by the connector, or by a label when the cache settles it. */
    val notDelivered: Boolean = false,
    /** The displayed names of the assignees by username, as a reading gives them (product R32); the cache keeps none with the item. */
    val assigneeNames: Map<String, String> = emptyMap(),
)

enum class WorkItemState { OPEN, CLOSED }

/** These work items with the due dates that the [milestones] have now, by their titles: a page of a tracker gives none (providers R59). */
fun List<WorkItem>.dated(milestones: List<Milestone>): List<WorkItem> {
    // Of two with the same title, that of the tracker's own project, which comes first.
    val dates = milestones.asReversed().associate { it.title to it.dueDate }
    return map { if (dates[it.milestone] == it.milestoneDueDate) it else it.copy(milestoneDueDate = dates[it.milestone]) }
}

/** A label of the project (providers R8); [projectLabel] is false for a label inherited from a group. */
data class Label(val id: Long, val name: String, val color: String?, val projectLabel: Boolean)

/** A milestone of the project, open or closed (providers R8). */
data class Milestone(
    val id: Long,
    val title: String,
    val open: Boolean,
    val startDate: String? = null,
    val dueDate: String? = null,
    val description: String = "",
    val webUrl: String = "",
)

/** A member of the project, inherited members included (providers R8). */
data class Member(val id: Long, val username: String, val name: String)

/** A link of a work item to another one (providers R8); [linkId] names it for its removal (R11), and [projectId] is `null` for a tracker whose numbers are those of its whole server. */
data class Link(val linkId: Long, val number: Long, val projectId: Long?, val type: LinkType)

enum class LinkType { RELATES_TO, BLOCKS, IS_BLOCKED_BY }

/** A comment of a work item (providers R26); [system] when the tracker wrote it itself, to record a change. */
data class Comment(val body: String, val system: Boolean = false)

/** A comment a person wrote (providers R28): [author] is a name, else a username, else empty; [createdAt] may be empty. */
data class HumanComment(val author: String, val body: String, val createdAt: String = "")

/**
 * The comments people wrote among the last notes of a work item (providers R32), the earliest first, and as the
 * tracker lists them among equal times. [since] is the time of the earliest of those notes, whoever wrote it, when
 * the tracker gave as many notes as it gives at most; `null` when they are all the notes of the work item.
 */
data class RecentComments(val comments: List<HumanComment>, val since: String? = null)

/** The latest comment of each work item that has one (providers R32): the last of its recent ones. */
fun latestComments(recent: Map<Long, RecentComments>): Map<Long, HumanComment> =
    recent.mapNotNull { (number, notes) -> notes.comments.lastOrNull()?.let { number to it } }.toMap()

/** A work item as a release note reads it (providers R28), with the comments people wrote, oldest first. */
data class FamilyItem(
    val number: Long,
    val title: String,
    val description: String = "",
    val state: WorkItemState = WorkItemState.OPEN,
    val comments: List<HumanComment> = emptyList(),
)

/** A work item and its child work items (providers R28). */
data class WorkItemFamily(val parent: FamilyItem, val children: List<FamilyItem> = emptyList())

/**
 * A work item as the hierarchy read lists it (providers R31): [parent] is the number of its parent in the project,
 * `null` when it has none or when the parent belongs elsewhere.
 */
data class HierarchyItem(val number: Long, val parent: Long? = null, val title: String = "", val state: WorkItemState = WorkItemState.OPEN, val webUrl: String = "")

/** The other end of a native link, as its tracker gives it (providers R50); empty, without a [state], for a work item that the token may not read. */
data class LinkedItem(val url: String = "", val title: String = "", val state: WorkItemState? = null)

/**
 * The native links of the work item [number] (providers R50): its [parent], the work items it is [blockedBy], those it [blocks] and those it
 * [relatesTo], in the project or elsewhere.
 */
data class NativeLinks(
    val number: Long, val parent: LinkedItem? = null, val blockedBy: List<LinkedItem> = emptyList(), val blocks: List<LinkedItem> = emptyList(), val relatesTo: List<LinkedItem> = emptyList(),
) {
    val isEmpty: Boolean get() = parent == null && blockedBy.isEmpty() && blocks.isEmpty() && relatesTo.isEmpty()
}

/** One event of a work item's label or milestone history (providers R8); [name] is empty when the tracker lost it. */
@Serializable
data class HistoryEvent(val id: Long, val added: Boolean, val createdAt: String, val name: String)

/** The history of a work item read with others (providers R55): its two lists of events and, when they were asked, the comments people wrote. */
data class ReadHistory(val milestoneEvents: List<HistoryEvent>, val labelEvents: List<HistoryEvent>, val comments: List<HumanComment>? = null)
