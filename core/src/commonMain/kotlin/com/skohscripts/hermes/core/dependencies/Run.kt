package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate

/** The steps of the run, in the reference's order (dependencies R15, R28). */
enum class RunStep { REQUESTS, THEMES, LINKS, PROPAGATION, SECTIONS, DERIVED_STATES }

/** What a note or a write of the run says (dependencies R23), with its sentence in [english]: `{n}` is the argument n of the text. */
enum class RunTextKind(val english: String) {
    // The notes: what the run found and did not write.
    MUST_HAVE_MILESTONE_MISSING("milestone \"{0}\" not found: the must-have milestone is not set"),
    LINKS_UNREADABLE("links of #{0} unreadable ({1}): synchronisation deferred"),
    MUTUAL_BLOCK("#{0} and #{1} block each other: the native link is not created"),
    CYCLE("cycle: {0} keep their values"),
    TOP_PRIORITY_TIE("#{0} and its blocker #{1} are both at the top priority"),
    RELEASE_MILESTONE_MISSING("milestone \"{0}\" not found: not set on #{1}"),

    // The writes, by step.
    REQUEST_BLOCKERS("request blockers from the links: {0}"),
    ANCESTOR_LABELS("ancestor labels {0}"),
    LINK("\"blocked by\" link to #{0}"),
    LINK_REPLACING("\"blocked by\" link to #{0} (replaces \"relates to\")"),
    SECTION_BLOCKERS("blocked-by section: {0}"),
    SECTION_SYNCHRONISED("blocked-by section synchronised with the native links"),
    SECTION_NORMALISED("blocked-by section normalised"),
    ALSO_NORMALISED("{0}, normalised"),
    MILESTONE_CREATED("milestone \"{0}\" created, due {1}"),
    PROPAGATION("propagation: {0}"),
    BLOCKED_SET("\"{0}\" set"),
    BLOCKED_LIFTED("\"{0}\" lifted"),
    BLOCKED_LIFTED_TO("\"{0}\" lifted, moved to \"{1}\""),

    // What a write is composed of: its values, two of them, and the cause of one.
    MILESTONE("milestone \"{0}\""),
    MILESTONE_MOVED("milestone \"{0}\" instead of \"{1}\""),
    PRIORITY("priority {0}"),
    BOTH("{0}; {1}"),
    CAUSED("{0} ({1})"),
    ONE_LEVEL_ABOVE_BLOCKED("one level above {0} that it blocks"),
    DEFAULT_PRIORITY("default priority of an item in a dependency"),
    BLOCKER_RELEASE("release of its blocker #{0}"),
    REQUEST_BLOCKER_VERSION("release required by a request blocker"),
    VERSION_PREFIX_ADDED("version prefix added"),
}

/**
 * What a note or a write of the run says (dependencies R23), as a [kind] and the [arguments] of its sentence, each a value
 * or a text of its own, so that a caller with a catalogue words it in its language (R32).
 */
data class RunText(val kind: RunTextKind, val arguments: List<Any>) {
    constructor(kind: RunTextKind, vararg arguments: Any) : this(kind, arguments.toList())

    /** The whole text, each part worded by [sentence] from its kind and its arguments, the innermost first. */
    fun worded(sentence: (RunTextKind, List<String>) -> String): String =
        sentence(kind, arguments.map { if (it is RunText) it.worded(sentence) else it.toString() })

    /** The text in English, for the standard error and WALL-E. */
    // One pass over each sentence: an argument that holds "{1}" (a tracker's error) is not filled again.
    val english: String get() = worded { kind, values -> Regex("\\{(\\d)\\}").replace(kind.english) { values[it.groupValues[1].toInt()] } }
}

/**
 * One write the run plans (dependencies R16 to R20), journaled by what it [says]: a link creation ([link], the blocker,
 * after the removal of the "relates to" link [replaces]), or a [change] of one item; a description change carries the
 * description [read] at the start, and [syncLinks] sets its sync marker when it is sent. Or the creation of the
 * [milestone] that the item is the first to need (R44): until the tracker gives it an identifier, it has a negative one.
 */
data class RunWrite(
    val item: Long,
    val step: RunStep,
    val says: RunText,
    val change: WorkItemChange? = null,
    val read: String? = null,
    val syncLinks: Boolean = false,
    val link: Long? = null,
    val replaces: Long? = null,
    val milestone: Milestone? = null,
) {
    /** What it says, in English. */
    val text: String get() = says.english
}

/**
 * The journal of a planned run (dependencies R23): the number of [items] read, the [notes] in order, the [writes], and the
 * items read as the plan leaves them ([planned]), with their planned labels, milestone and description.
 */
data class RunPlan(val items: Int, val notes: List<RunText>, val writes: List<RunWrite>, val planned: List<WorkItem> = emptyList())

/** A write once applied, with the [error] it failed with, `null` when it was sent (dependencies R22, R23). */
data class RunResult(val write: RunWrite, val error: String?)

/**
 * The section's format from the profile's texts and the connectors' [workItemLink] and [requestLink] (dependencies § Business rules, R45);
 * [elsewhere] reads the blockers of other projects (product R18).
 */
fun DependencySettings.sectionFormat(workItemLink: Regex, requestLink: Regex, elsewhere: FarReader? = null): SectionFormat = SectionFormat(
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
    requestLink = requestLink,
    workItemUrl = workItemAddress,
    requestUrl = requestAddress,
    contextTable = requestContext?.let { ContextTable(it.title, it.columns, it.fields) },
    elsewhere = elsewhere,
)

/**
 * The dependency run on [tracker] (dependencies R15 to R24): [plan] reads the project and plans the five steps on a
 * copy of the items; [apply] sends writes one by one. [requestVersions] are the versions of request blockers known by
 * the caller, by request number (R24); [requests] is what it knows of requests (R26), and [linked] the requests that
 * the links tie to each work item, by work item number (R28); [today] is the day that the due date of a milestone it
 * creates is counted from, without which it creates none (R44); [across] is what the items have with those of other
 * projects, in a product of several trackers: they count, and nothing is written to them (product R18); a caller that
 * does not read the other trackers [believesRows], those of the section, for what no link tells (ci-robot R18).
 */
class DependencyRun(
    private val tracker: DeliveryTracker,
    private val settings: DependencySettings,
    workItemLink: Regex,
    requestLink: Regex,
    private val requestVersions: Map<Long, String> = emptyMap(),
    private val requests: Map<Long, RequestInfo> = emptyMap(),
    private val linked: Map<Long, List<Long>> = emptyMap(),
    private val today: LocalDate? = null,
    private val across: TrackerLinks? = null,
    believesRows: Boolean = false,
) {
    private val format = settings.sectionFormat(workItemLink, requestLink, across?.reader).copy(believesRows = believesRows)
    private val steering = Markers(settings.steeringMarkers.start, settings.steeringMarkers.end)
    private val scale = settings.priorityScale
    private val labels = Capability.LABELS in tracker.capabilities
    private val milestones = Capability.MILESTONES in tracker.capabilities

    /** Without a heading, nothing says what blocks an item, nor that nothing does: no section, no native link and no blocked label (R47). */
    private val readsBlockers = settings.headings.isNotEmpty()
    private val links = readsBlockers && Capability.LINKS in tracker.capabilities
    private val relatedLinks = Capability.RELATED_LINKS in tracker.capabilities
    private val descriptions = readsBlockers && Capability.DESCRIPTION_WRITES in tracker.capabilities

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

    private class Planning(val items: List<Copy>, val milestoneIds: MutableMap<String, Long>) {
        val notes = mutableListOf<RunText>()
        val writes = mutableListOf<RunWrite>()

        /** The index in [writes] of each item's rewrite planned by the mirror (R19). */
        val rewrites = mutableMapOf<Long, Int>()
    }

    /** Reads the project (R15), but its work items when the caller has [read] them, then plans the steps in order; nothing is written. Throws [TrackerException] when a read fails. */
    suspend fun plan(read: List<WorkItem>? = null): RunPlan {
        val items = (read ?: tracker.workItems()).map(::Copy)
        // The first milestone of each title, as a lookup by title finds it.
        val ids = if (milestones) tracker.milestones().distinctBy { it.title }.associate { it.title to it.id } else emptyMap()
        val planning = Planning(items, ids.toMutableMap())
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
     * Sends each write on its own (R22): a failure is kept with its write, and the next ones are sent; a write that has
     * nothing left to send gives no result. They go [to] the
     * tracker the run was planned on, or to the one behind it when a planning tracker held the plan (dry-run R6).
     */
    suspend fun apply(writes: List<RunWrite>, to: DeliveryTracker = tracker): List<RunResult> {
        val created = mutableMapOf<Long, Long>()
        return writes.mapNotNull { write ->
            try {
                RunResult(write, null).takeIf { send(write, to, created) }
            } catch (e: TrackerException) {
                RunResult(write, e.message)
            } catch (e: NotSent) {
                RunResult(write, e.message)
            }
        }
    }

    /** The requests of the links that still block, added to the sections; each item's own write (R28). */
    private fun Planning.requestBlockers() {
        if (!descriptions) return
        for (copy in items) {
            val declared = declaredBlockers(copy.description, format)
            val added = linked[copy.number].orEmpty().distinct().filter { requests[it]?.done == false && it !in declared.requests }
            if (added.isEmpty()) continue
            val new = withBlockedBySection(copy.description, declared.workItems, emptyMap(), null, format, steering, SectionRequests(added = added))
            val says = RunText(RunTextKind.REQUEST_BLOCKERS, added.joinToString(", ") { "+#$it" })
            writes += RunWrite(copy.number, RunStep.REQUESTS, says, WorkItemChange(description = new), read = copy.read)
            copy.description = new
            copy.read = new
        }
    }

    /** Ancestor labels and the must-have milestone, one write per item (R16). */
    private fun Planning.themes() {
        val mustHave = settings.mustHave?.takeIf { milestones }
        val mustHaveId = mustHave?.let { milestoneIds[it.milestone] }
        if (mustHave != null && mustHaveId == null) notes += RunText(RunTextKind.MUST_HAVE_MILESTONE_MISSING, mustHave.milestone)
        val themes = settings.themes?.takeIf { labels }
        for (copy in items) {
            val missing = themes?.let { ancestors(copy.labels, it) }.orEmpty()
            val setMilestone = mustHaveId != null && mustHave.label in copy.labels && copy.milestone.isNullOrEmpty()
            if (missing.isEmpty() && !setMilestone) continue
            val says = both(
                missing.takeIf { it.isNotEmpty() }?.let { RunText(RunTextKind.ANCESTOR_LABELS, it.joinToString(", ")) },
                if (setMilestone) RunText(RunTextKind.MILESTONE, mustHave.milestone) else null,
            )
            writes += RunWrite(copy.number, RunStep.THEMES, says, WorkItemChange(addLabels = missing, milestoneId = mustHaveId.takeIf { setMilestone }))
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
                notes += RunText(RunTextKind.LINKS_UNREADABLE, copy.number, e.message.toString())
                continue
            }
            // R5 keeps every native link, so the mirror never removes an "is blocked by" link.
            val native = linked.filter { it.type == LinkType.IS_BLOCKED_BY }.map { it.number }.toSet()
            val relates = linked.filter { relatedLinks && it.type == LinkType.RELATES_TO }.associate { it.number to it.linkId }
            val blocks = linked.filter { it.type == LinkType.BLOCKS }.map { it.number }.toSet()
            val section = declaredBlockers(copy.description, format).workItems
            // A link to a moved work item would write its old row again (product R18); the sync marker still records it.
            val wanted = mergeBlockers(section, (native - across?.moved.orEmpty()).toList(), syncedBlockers(copy.description, format)).filter { it != copy.number }
            val expected = native.toMutableSet()
            for (blocker in wanted) {
                if (blocker in native) continue
                if (blocker in blocks) {
                    notes += RunText(RunTextKind.MUTUAL_BLOCK, copy.number, blocker)
                    continue
                }
                val replaced = relates[blocker]
                val says = RunText(if (replaced != null) RunTextKind.LINK_REPLACING else RunTextKind.LINK, blocker)
                writes += RunWrite(copy.number, RunStep.LINKS, says, link = blocker, replaces = replaced)
                expected += blocker
            }
            if (!descriptions) continue
            val new = withBlockedBySection(copy.description, wanted, emptyMap(), expected.sorted(), format, steering)
            if (descriptionsEquivalent(new, copy.description)) continue
            val changed = wanted.filter { it !in section }.map { "+#$it" } + section.filter { it !in wanted }.map { "-#$it" }
            val says = if (changed.isEmpty()) RunText(RunTextKind.SECTION_SYNCHRONISED) else RunText(RunTextKind.SECTION_BLOCKERS, changed.joinToString(", "))
            rewrites[copy.number] = writes.size
            writes += RunWrite(copy.number, RunStep.LINKS, says, WorkItemChange(description = new), read = copy.read, syncLinks = true)
            copy.description = new
        }
    }

    /** Priorities and releases along the dependencies, with their notes (R18, R24). */
    private fun Planning.propagation() {
        val versions = requestVersions + requests.filterValues { it.version.isNotEmpty() }.mapValues { it.value.version }
        val plan = propagationPlan(items.map { it.dependencyItem() }, versions, scale.size, settings.releaseSuffix)
        if (plan.cycles.isNotEmpty()) notes += RunText(RunTextKind.CYCLE, plan.cycles.joinToString(", ") { "#$it" })
        for (tie in plan.ties) notes += RunText(RunTextKind.TOP_PRIORITY_TIE, tie.blocked, tie.blocker)
        val byNumber = items.associateBy { it.number }
        for (change in plan.changes) {
            val copy = byNumber.getValue(change.item)
            val release = change.release?.takeIf { milestones && it != copy.milestone }
            if (release != null && release !in milestoneIds && !created(release, copy)) notes += RunText(RunTextKind.RELEASE_MILESTONE_MISSING, release, copy.number)
            val current = priorityLevel(copy.labels, scale)
            val write = change.copy(priority = change.priority.takeIf { labels }, release = release)
                .toWorkItemChange(current, scale, milestoneIds) ?: continue
            val says = both(
                release?.takeIf { write.milestoneId != null }?.let { caused(moved(it, copy.milestone), change.releaseCause) },
                write.addLabels.firstOrNull()?.let { caused(RunText(RunTextKind.PRIORITY, it), change.priorityCause) },
            )
            writes += RunWrite(copy.number, RunStep.PROPAGATION, RunText(RunTextKind.PROPAGATION, says), write)
            copy.labels = copy.labels - write.removeLabels.toSet() + write.addLabels
            if (write.milestoneId != null) copy.milestone = release
        }
    }

    /** Whether the creation of the missing milestone of [release] is planned, [copy] being the first item to need it (R44). */
    private fun Planning.created(release: String, copy: Copy): Boolean {
        if (today == null || !settings.createMissingReleases || !release.endsWith(settings.releaseSuffix)) return false
        val due = Workdays.addBusinessDays(today, settings.newReleaseDays).toString()
        val milestone = Milestone(-milestoneIds.size - 1L, release, open = true, dueDate = due)
        milestoneIds[release] = milestone.id
        writes += RunWrite(copy.number, RunStep.PROPAGATION, RunText(RunTextKind.MILESTONE_CREATED, release, due), milestone = milestone)
        return true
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
                writes += RunWrite(copy.number, RunStep.SECTIONS, RunText(RunTextKind.SECTION_NORMALISED), WorkItemChange(description = new), read = copy.read)
            } else {
                val rewrite = writes[index]
                writes[index] = rewrite.copy(says = RunText(RunTextKind.ALSO_NORMALISED, rewrite.says), change = WorkItemChange(description = new))
            }
            copy.description = new
        }
    }

    /** The blocked label set or lifted on the open items (R20). */
    private fun Planning.derivedStates() {
        if (!labels || !readsBlockers) return
        val read = items.associate { it.number to it.dependencyItem() }
        // Without the states of the workflow, nothing says whether an item has another one (R47).
        val fallback = settings.fallbackState.takeIf { settings.workflowStates.isNotEmpty() }
        for (copy in items.filter { it.open }) {
            val blocked = isBlocked(read.getValue(copy.number), read, settings.nearFinalStates)
            // The state that the blocked label replaces goes with it, whether the tracker has exclusive scoped labels or not.
            val change = derivedStateChange(copy.labels, blocked, settings.blockedLabel, fallback, settings.workflowStates).withScopeRule(copy.labels)
            if (change == WorkItemChange()) continue
            val label = settings.blockedLabel.orEmpty()
            val says = when {
                blocked -> RunText(RunTextKind.BLOCKED_SET, label)
                change.addLabels.isEmpty() -> RunText(RunTextKind.BLOCKED_LIFTED, label)
                else -> RunText(RunTextKind.BLOCKED_LIFTED_TO, label, change.addLabels.single())
            }
            writes += RunWrite(copy.number, RunStep.DERIVED_STATES, says, change)
            copy.labels = copy.labels - change.removeLabels.toSet() + change.addLabels
        }
    }

    private fun Copy.dependencyItem(): DependencyItem {
        val declared = declaredBlockers(description, format)
        val elsewhere = (declared.elsewhere + across?.native?.get(number).orEmpty()).distinctBy { it.key }
        return DependencyItem(number, open, labels, declared.workItems, declared.requests, declared.liftedRequests, priorityLevel(labels, scale), milestone, elsewhere)
    }

    /**
     * One write (R22): a description is read again, kept when it changed, and its sync marker set from the links present.
     * The identifiers of the milestones [created] replace the planned ones (R44). Answers whether there was something to send.
     */
    private suspend fun send(write: RunWrite, tracker: DeliveryTracker, created: MutableMap<Long, Long>): Boolean {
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
            write.milestone != null -> {
                val milestone = tracker.createMilestone(MilestoneChange(title = write.milestone.title, dueDate = write.milestone.dueDate))
                created[write.milestone.id] = milestone.id
            }
            else -> {
                var change = write.change!!
                val planned = change.milestoneId?.takeIf { it < 0 }
                if (planned != null) change = change.copy(milestoneId = created[planned])
                val description = change.description
                if (description != null) {
                    val live = tracker.workItem(number)
                    if (!descriptionsEquivalent(live.description, write.read)) throw NotSent("the description changed since it was read: rewrite deferred to the next run")
                    if (write.syncLinks) {
                        val present = tracker.links(number).filter { it.type == LinkType.IS_BLOCKED_BY && it.projectId == live.projectId }
                        // A link that the tracker refuses at every run leaves the marker, and perhaps the text already there.
                        change = change.copy(description = withSyncMarker(description, present.map { it.number }).takeUnless { descriptionsEquivalent(it, live.description) })
                    }
                }
                val left = change != WorkItemChange()
                if (left) tracker.update(number, change)
                if (planned != null && planned !in created) throw NotSent("the milestone was not created, so it is not set")
                return left
            }
        }
        return true
    }

    /** [description] with its sync marker recording [numbers], sorted without duplicates (R22). */
    private fun withSyncMarker(description: String, numbers: List<Long>): String {
        val marker = format.sync.find(description) ?: return description
        val ids = numbers.distinct().sorted().joinToString(",")
        return description.replaceRange(marker.range, format.syncMarker.replace("{ids}", ids))
    }

    /** Why a write, or a part of it, was not sent although the tracker refused nothing. */
    private class NotSent(why: String) : Exception(why)
}

/** The ancestors of the theme labels of [labels] that they lack, once each, in order (R16). */
internal fun ancestors(labels: List<String>, themes: ThemeSettings): List<String> {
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

/** [one] and [other] in one text, or the only one there is: a write is planned for one of them at least. */
private fun both(one: RunText?, other: RunText?): RunText = if (one != null && other != null) RunText(RunTextKind.BOTH, one, other) else (one ?: other)!!

/** The [milestone] an item is put on, with the one it had [before], which nothing else says (R18). */
private fun moved(milestone: String, before: String?): RunText =
    if (before.isNullOrEmpty()) RunText(RunTextKind.MILESTONE, milestone) else RunText(RunTextKind.MILESTONE_MOVED, milestone, before)

/** [text] followed by its [cause], when it has one. */
private fun caused(text: RunText, cause: Cause?): RunText = when (cause?.kind) {
    null -> null
    CauseKind.ONE_LEVEL_ABOVE_BLOCKED -> RunText(RunTextKind.ONE_LEVEL_ABOVE_BLOCKED, cause.items.joinToString(", ") { "#$it" })
    CauseKind.DEFAULT_PRIORITY -> RunText(RunTextKind.DEFAULT_PRIORITY)
    CauseKind.BLOCKER_RELEASE -> RunText(RunTextKind.BLOCKER_RELEASE, cause.items.single())
    CauseKind.REQUEST_BLOCKER_VERSION -> RunText(RunTextKind.REQUEST_BLOCKER_VERSION)
    CauseKind.VERSION_PREFIX_ADDED -> RunText(RunTextKind.VERSION_PREFIX_ADDED)
}?.let { RunText(RunTextKind.CAUSED, text, it) } ?: text
