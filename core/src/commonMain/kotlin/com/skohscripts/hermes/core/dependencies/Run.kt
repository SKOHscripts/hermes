package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.ThemeSettings

/** The steps of the run, in the reference's order (dependencies R15, R28). */
enum class RunStep { REQUESTS, THEMES, LINKS, PROPAGATION, SECTIONS, DERIVED_STATES }

/**
 * One write the run plans (dependencies R16 to R20), journaled by its [text]: a link creation ([link], the blocker,
 * after the removal of the "relates to" link [replaces]), or a [change] of one item; a description change carries the
 * description [read] at the start, and [syncLinks] sets its sync marker when it is sent.
 */
data class RunWrite(
    val item: Long,
    val step: RunStep,
    val text: String,
    val change: WorkItemChange? = null,
    val read: String? = null,
    val syncLinks: Boolean = false,
    val link: Long? = null,
    val replaces: Long? = null,
)

/** What a note of the run says (dependencies R23), with its sentence in [english]: `{n}` is the argument n of the note. */
enum class RunNoteKind(val english: String) {
    MUST_HAVE_MILESTONE_MISSING("milestone \"{0}\" not found: the must-have milestone is not set"),
    LINKS_UNREADABLE("links of #{0} unreadable ({1}): synchronisation deferred"),
    MUTUAL_BLOCK("#{0} and #{1} block each other: the native link is not created"),
    CYCLE("cycle: {0} keep their values"),
    TOP_PRIORITY_TIE("#{0} and its blocker #{1} are both at the top priority"),
    RELEASE_MILESTONE_MISSING("milestone \"{0}\" not found: not set on #{1}"),
}

/**
 * A note of the run (dependencies R23): what it found and did not write, as a [kind] and the [arguments] of its sentence,
 * so that a caller with a catalogue words it in its language (R32); [text] is the sentence in English.
 */
data class RunNote(val kind: RunNoteKind, val arguments: List<String>) {
    constructor(kind: RunNoteKind, vararg arguments: Any) : this(kind, arguments.map { it.toString() })

    // One pass over the sentence: an argument that holds "{1}" (a tracker's error) is not filled again.
    val text: String get() = Regex("\\{(\\d)\\}").replace(kind.english) { arguments[it.groupValues[1].toInt()] }
}

/**
 * The journal of a planned run (dependencies R23): the number of [items] read, the [notes] in order, the [writes], and the
 * items read as the plan leaves them ([planned]), with their planned labels, milestone and description.
 */
data class RunPlan(val items: Int, val notes: List<RunNote>, val writes: List<RunWrite>, val planned: List<WorkItem> = emptyList())

/** A write once applied, with the [error] it failed with, `null` when it was sent (dependencies R22, R23). */
data class RunResult(val write: RunWrite, val error: String?)

/** The section's format from the profile's texts and the connector's [workItemLink] (dependencies § Business rules). */
fun DependencySettings.sectionFormat(workItemLink: Regex): SectionFormat = SectionFormat(
    headings = headings,
    columns = columns,
    workItemSource = workItemSource,
    requestSource = requestSource,
    liftedWords = liftedWords,
    blockingWord = blockingWord,
    openWord = openWord,
    developmentFinishedWord = developmentFinishedWord,
    closedWord = closedWord,
    help = help,
    table = Markers(tableMarkers.start, tableMarkers.end),
    syncMarker = syncMarker,
    contextMarkers = Markers(contextMarkers.start, contextMarkers.end),
    workItemLink = workItemLink,
    requestLink = Regex(requestLink),
    workItemUrl = workItemAddress,
    requestUrl = requestAddress,
    contextTable = requestContext?.let { ContextTable(it.title, it.columns, it.fields) },
)

/**
 * The dependency run on [tracker] (dependencies R15 to R24): [plan] reads the project and plans the five steps on a
 * copy of the items; [apply] sends writes one by one. [requestVersions] are the versions of request blockers known by
 * the caller, by request number (R24); [requests] is what it knows of requests (R26), and [linked] the requests that
 * the links tie to each work item, by work item number (R28).
 */
class DependencyRun(
    private val tracker: DeliveryTracker,
    private val settings: DependencySettings,
    workItemLink: Regex,
    private val requestVersions: Map<Long, String> = emptyMap(),
    private val requests: Map<Long, RequestInfo> = emptyMap(),
    private val linked: Map<Long, List<Long>> = emptyMap(),
) {
    private val format = settings.sectionFormat(workItemLink)
    private val steering = Markers(settings.steeringMarkers.start, settings.steeringMarkers.end)
    private val scale = settings.priorityScale
    private val labels = Capability.LABELS in tracker.capabilities
    private val milestones = Capability.MILESTONES in tracker.capabilities
    private val links = Capability.LINKS in tracker.capabilities
    private val descriptions = Capability.DESCRIPTION_WRITES in tracker.capabilities

    /** An item as planned: what the earlier steps changed of the [item] read (dependencies § Business rules). */
    private class Copy(val item: WorkItem) {
        val number = item.number
        val open = item.state == WorkItemState.OPEN
        var labels = item.labels
        var milestone = item.milestone
        var description = item.description

        /** The description a rewrite expects to find when it is sent: the one read, then the one R28 wrote. */
        var read = item.description
    }

    private class Planning(val items: List<Copy>, val milestoneIds: Map<String, Long>) {
        val notes = mutableListOf<RunNote>()
        val writes = mutableListOf<RunWrite>()

        /** The index in [writes] of each item's rewrite planned by the mirror (R19). */
        val rewrites = mutableMapOf<Long, Int>()
    }

    /** Reads the project (R15), then plans the steps in order; nothing is written. Throws [TrackerException] when a read fails. */
    suspend fun plan(): RunPlan {
        val items = tracker.workItems().map(::Copy)
        // The first milestone of each title, as a lookup by title finds it.
        val ids = if (milestones) tracker.milestones().distinctBy { it.title }.associate { it.title to it.id } else emptyMap()
        val planning = Planning(items, ids)
        planning.requestBlockers()
        planning.themes()
        planning.mirror()
        planning.propagation()
        planning.sections()
        planning.derivedStates()
        val planned = items.map { it.item.copy(labels = it.labels, milestone = it.milestone, description = it.description) }
        return RunPlan(items.size, planning.notes, planning.writes, planned)
    }

    /**
     * Sends each write on its own (R22): a failure is kept with its write, and the next ones are sent. They go [to] the
     * tracker the run was planned on, or to the one behind it when a planning tracker held the plan (dry-run R6).
     */
    suspend fun apply(writes: List<RunWrite>, to: DeliveryTracker = tracker): List<RunResult> = writes.map { write ->
        val error = try {
            send(write, to)
            null
        } catch (e: TrackerException) {
            e.message
        } catch (e: ChangedSinceRead) {
            e.message
        }
        RunResult(write, error)
    }

    /** The requests of the links that still block, added to the sections; each item's own write (R28). */
    private fun Planning.requestBlockers() {
        if (!descriptions) return
        for (copy in items) {
            val declared = declaredBlockers(copy.description, format)
            val added = linked[copy.number].orEmpty().distinct().filter { requests[it]?.done == false && it !in declared.requests }
            if (added.isEmpty()) continue
            val new = withBlockedBySection(copy.description, declared.workItems, emptyMap(), null, format, steering, SectionRequests(added = added))
            val text = "request blockers from the links: " + added.joinToString(", ") { "+#$it" }
            writes += RunWrite(copy.number, RunStep.REQUESTS, text, WorkItemChange(description = new), read = copy.read)
            copy.description = new
            copy.read = new
        }
    }

    /** Ancestor labels and the must-have milestone, one write per item (R16). */
    private fun Planning.themes() {
        val mustHave = settings.mustHave?.takeIf { milestones }
        val mustHaveId = mustHave?.let { milestoneIds[it.milestone] }
        if (mustHave != null && mustHaveId == null) notes += RunNote(RunNoteKind.MUST_HAVE_MILESTONE_MISSING, mustHave.milestone)
        val themes = settings.themes?.takeIf { labels }
        for (copy in items) {
            val missing = themes?.let { ancestors(copy.labels, it) }.orEmpty()
            val setMilestone = mustHaveId != null && mustHave.label in copy.labels && copy.milestone.isNullOrEmpty()
            if (missing.isEmpty() && !setMilestone) continue
            val text = listOfNotNull(
                missing.takeIf { it.isNotEmpty() }?.let { "ancestor labels " + it.joinToString(", ") },
                "milestone \"${mustHave?.milestone}\"".takeIf { setMilestone },
            ).joinToString("; ")
            writes += RunWrite(copy.number, RunStep.THEMES, text, WorkItemChange(addLabels = missing, milestoneId = mustHaveId.takeIf { setMilestone }))
            copy.labels += missing
            if (setMilestone) copy.milestone = mustHave.milestone
        }
    }

    /** The native link mirror of the open items, then their section with the links expected (R17). */
    private suspend fun Planning.mirror() {
        if (!settings.nativeLinks || !links) return
        for (copy in items.filter { it.open }) {
            val linked = try {
                tracker.links(copy.number).filter { it.projectId == copy.item.projectId && it.number != copy.number }
            } catch (e: TrackerException) {
                notes += RunNote(RunNoteKind.LINKS_UNREADABLE, copy.number, e.message.toString())
                continue
            }
            // R5 keeps every native link, so the mirror never removes an "is blocked by" link.
            val native = linked.filter { it.type == LinkType.IS_BLOCKED_BY }.map { it.number }.toSet()
            val relates = linked.filter { it.type == LinkType.RELATES_TO }.associate { it.number to it.linkId }
            val blocks = linked.filter { it.type == LinkType.BLOCKS }.map { it.number }.toSet()
            val section = declaredBlockers(copy.description, format).workItems
            val wanted = mergeBlockers(section, native.toList(), syncedBlockers(copy.description, format)).filter { it != copy.number }
            val expected = native.toMutableSet()
            for (blocker in wanted) {
                if (blocker in native) continue
                if (blocker in blocks) {
                    notes += RunNote(RunNoteKind.MUTUAL_BLOCK, copy.number, blocker)
                    continue
                }
                val replaced = relates[blocker]
                val text = "\"blocked by\" link to #$blocker" + if (replaced != null) " (replaces \"relates to\")" else ""
                writes += RunWrite(copy.number, RunStep.LINKS, text, link = blocker, replaces = replaced)
                expected += blocker
            }
            if (!descriptions) continue
            val new = withBlockedBySection(copy.description, wanted, emptyMap(), expected.sorted(), format, steering)
            if (descriptionsEquivalent(new, copy.description)) continue
            val changed = wanted.filter { it !in section }.map { "+#$it" } + section.filter { it !in wanted }.map { "-#$it" }
            val text = if (changed.isEmpty()) "blocked-by section synchronised with the native links" else "blocked-by section: " + changed.joinToString(", ")
            rewrites[copy.number] = writes.size
            writes += RunWrite(copy.number, RunStep.LINKS, text, WorkItemChange(description = new), read = copy.read, syncLinks = true)
            copy.description = new
        }
    }

    /** Priorities and releases along the dependencies, with their notes (R18, R24). */
    private fun Planning.propagation() {
        val versions = requestVersions + requests.filterValues { it.version.isNotEmpty() }.mapValues { it.value.version }
        val plan = propagationPlan(items.map { it.dependencyItem() }, versions, scale.size, settings.releaseSuffix)
        if (plan.cycles.isNotEmpty()) notes += RunNote(RunNoteKind.CYCLE, plan.cycles.joinToString(", ") { "#$it" })
        for (tie in plan.ties) notes += RunNote(RunNoteKind.TOP_PRIORITY_TIE, tie.blocked, tie.blocker)
        val byNumber = items.associateBy { it.number }
        for (change in plan.changes) {
            val copy = byNumber.getValue(change.item)
            val release = change.release?.takeIf { milestones && it != copy.milestone }
            if (release != null && release !in milestoneIds) notes += RunNote(RunNoteKind.RELEASE_MILESTONE_MISSING, release, copy.number)
            val current = priorityLevel(copy.labels, scale)
            val write = change.copy(priority = change.priority.takeIf { labels }, release = release)
                .toWorkItemChange(current, scale, milestoneIds) ?: continue
            val text = listOfNotNull(
                "milestone \"$release\"${cause(change.releaseCause)}".takeIf { write.milestoneId != null },
                "priority ${write.addLabels.firstOrNull()}${cause(change.priorityCause)}".takeIf { write.addLabels.isNotEmpty() },
            ).joinToString("; ")
            writes += RunWrite(copy.number, RunStep.PROPAGATION, "propagation: $text", write)
            copy.labels = copy.labels - write.removeLabels.toSet() + write.addLabels
            if (write.milestoneId != null) copy.milestone = release
        }
    }

    /** Every section written again with its blockers' statuses, folded into the mirror's rewrite when there is one (R19). */
    private fun Planning.sections() {
        if (!descriptions) return
        val read = items.associate { it.number to it.dependencyItem() }
        for (copy in items) {
            val blockers = declaredBlockers(copy.description, format).workItems
            val statuses = blockers.associateWith { blockerStatus(read[it], settings.nearFinalStates) }
            val new = withBlockedBySection(copy.description, blockers, statuses, null, format, steering, SectionRequests(requests, linked = linked[copy.number].orEmpty()))
            if (descriptionsEquivalent(new, copy.description)) continue
            val index = rewrites[copy.number]
            if (index == null) {
                writes += RunWrite(copy.number, RunStep.SECTIONS, "blocked-by section normalised", WorkItemChange(description = new), read = copy.read)
            } else {
                val rewrite = writes[index]
                writes[index] = rewrite.copy(text = rewrite.text + ", normalised", change = WorkItemChange(description = new))
            }
            copy.description = new
        }
    }

    /** The blocked label set or lifted on the open items (R20). */
    private fun Planning.derivedStates() {
        if (!labels) return
        val read = items.associate { it.number to it.dependencyItem() }
        for (copy in items.filter { it.open }) {
            val blocked = isBlocked(read.getValue(copy.number), read, settings.nearFinalStates)
            val change = derivedStateChange(copy.labels, blocked, settings.blockedLabel, settings.fallbackState, settings.workflowStates)
            if (change == WorkItemChange()) continue
            val text = when {
                blocked -> "\"${settings.blockedLabel}\" set"
                change.addLabels.isEmpty() -> "\"${settings.blockedLabel}\" lifted"
                else -> "\"${settings.blockedLabel}\" lifted, moved to \"${change.addLabels.single()}\""
            }
            writes += RunWrite(copy.number, RunStep.DERIVED_STATES, text, change)
            copy.labels = copy.labels - change.removeLabels.toSet() + change.addLabels
        }
    }

    private fun Copy.dependencyItem(): DependencyItem {
        val declared = declaredBlockers(description, format)
        return DependencyItem(number, open, labels, declared.workItems, declared.requests, declared.liftedRequests, priorityLevel(labels, scale), milestone)
    }

    /** One write (R22): a description is read again, kept when it changed, and its sync marker set from the links present. */
    private suspend fun send(write: RunWrite, tracker: DeliveryTracker) {
        val number = write.item
        when {
            write.link != null -> {
                write.replaces?.let { planned ->
                    // A mark planned with the run was given its identifier when it was sent; it may have failed.
                    val id = if (planned > 0) planned else tracker.links(number).firstOrNull { it.number == write.link && it.type == LinkType.RELATES_TO }?.linkId
                    id?.let { tracker.removeLink(number, it) }
                }
                tracker.addLink(number, write.link, LinkType.IS_BLOCKED_BY)
            }
            else -> {
                var change = write.change!!
                val description = change.description
                if (description != null) {
                    val live = tracker.workItem(number)
                    if (!descriptionsEquivalent(live.description, write.read)) throw ChangedSinceRead()
                    if (write.syncLinks) {
                        val present = tracker.links(number).filter { it.type == LinkType.IS_BLOCKED_BY && it.projectId == live.projectId }
                        change = change.copy(description = withSyncMarker(description, present.map { it.number }))
                    }
                }
                tracker.update(number, change)
            }
        }
    }

    /** [description] with its sync marker recording [numbers], sorted without duplicates (R22). */
    private fun withSyncMarker(description: String, numbers: List<Long>): String {
        val marker = format.sync.find(description) ?: return description
        val ids = numbers.distinct().sorted().joinToString(",")
        return description.replaceRange(marker.range, format.syncMarker.replace("{ids}", ids))
    }

    private class ChangedSinceRead : Exception("the description changed since it was read: rewrite deferred to the next run")
}

/** The ancestors of the theme labels of [labels] that they lack, once each, in order (R16). */
private fun ancestors(labels: List<String>, themes: ThemeSettings): List<String> {
    val missing = mutableListOf<String>()
    for (label in labels) {
        if (!label.startsWith(themes.prefix)) continue
        val rest = label.substring(themes.prefix.length)
        if (rest.startsWith(themes.separator)) continue
        val parts = rest.split(themes.separator)
        for (count in 1 until parts.size) {
            val ancestor = themes.prefix + parts.take(count).joinToString(themes.separator)
            if (ancestor !in labels && ancestor !in missing) missing += ancestor
        }
    }
    return missing
}

private fun cause(cause: Cause?): String = when (cause?.kind) {
    null -> ""
    CauseKind.ONE_LEVEL_ABOVE_BLOCKED -> " (one level above ${cause.items.joinToString(", ") { "#$it" }} that it blocks)"
    CauseKind.DEFAULT_PRIORITY -> " (default priority of an item in a dependency)"
    CauseKind.BLOCKER_RELEASE -> " (release of its blocker #${cause.items.single()})"
    CauseKind.REQUEST_BLOCKER_VERSION -> " (release required by a request blocker)"
    CauseKind.VERSION_PREFIX_ADDED -> " (version prefix added)"
}
