package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.inventoryOrder
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.day
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.isDone
import com.skohscripts.hermes.core.forecast.percent
import com.skohscripts.hermes.core.forecast.progressOf
import kotlinx.datetime.LocalDate

/** What a product release is made of (product R29): milestones, and parent work items with their descendants. */
enum class PartKind { MILESTONE, PARENT }

/**
 * A part of a product release (product R29): the milestone or the parent [number] of a [project] of the [tracker] at that
 * address, as last named. A milestone that its tracker does not list has the number 0, and its [title] tells it.
 */
data class ReleasePart(val tracker: String, val project: String, val kind: PartKind, val number: Long, val title: String) {
    /** Two parts of the same key are one, whatever they are called now. */
    val key: Any get() = listOf(tracker, project, kind, number, title.takeIf { number == 0L })
}

/** A release that a person confirmed, or that the provider shares (product R29); [aside], it counts nowhere (R68). */
data class ProductRelease(val id: Long, val name: String, val parts: List<ReleasePart>, val dueDate: String? = null, val aside: Boolean = false)

/** What keeps a tracker from being counted whole (product R67). */
enum class Lack { NEVER_READ, HIERARCHY, LINKS }

/** What the releases read of one tracker of the product, which takes part in them or not ([listed], product R48). */
class ReleaseSource(
    val name: String,
    val tracker: String,
    val project: String,
    val items: List<WorkItem> = emptyList(),
    val milestones: List<Milestone> = emptyList(),
    /** The parent of each work item, in this tracker or in another one of the product (R18). */
    val parents: Map<Long, ItemRef> = emptyMap(),
    val workflowStates: List<String> = emptyList(),
    val nearFinalStates: List<String> = emptyList(),
    /** Where its work items went, those that moved to a tracker of the product (R11). */
    val moved: Map<Long, ItemRef> = emptyMap(),
    val lacks: Set<Lack> = emptySet(),
    val listed: Boolean = true,
    /** Whether its provider gives one milestone to all the projects of a group: GitLab. */
    val shares: Boolean = false,
) {
    internal val byNumber = items.associateBy { it.number }

    /** Its milestones: those it lists, then the titles that only its work items bear (R29), as a milestone of a GitLab group. */
    val releases: List<TrackerRelease> = milestones.map { TrackerRelease(this, it.id, it.title, it.open, it) } +
        items.filter { !it.milestone.isNullOrEmpty() }.groupBy { it.milestone!! }.filterKeys { title -> milestones.none { it.title == title } }
            .map { (title, own) -> TrackerRelease(this, 0, title, own.any { it.state == WorkItemState.OPEN }, null) }
}

/** A milestone of one tracker (product R29): the one it lists, or a title that its work items bear alone. */
class TrackerRelease(val source: ReleaseSource, val number: Long, val title: String, val open: Boolean, val milestone: Milestone?) {
    val part: ReleasePart get() = ReleasePart(source.tracker, source.project, PartKind.MILESTONE, number, title)
    val dueDate: LocalDate? get() = day(milestone?.dueDate) ?: source.items.firstNotNullOfOrNull { item -> item.takeIf { it.milestone == title }?.let { day(it.milestoneDueDate) } }
}

// Two numbers joined by dots or more, or one after a "v"; nothing of a word nor of a longer number on either side.
private val VERSION = Regex("""(?<![\w.])(?:v\s?(\d+(?:\.\d+)*)|(\d+(?:\.\d+)+))(?:[-. ]?(alpha|beta|rc|pre)[-. ]?(\d*))?(?!\w|\.\w)""", RegexOption.IGNORE_CASE)

/** A version number (product R29): what [key] compares, and the [text] of the title. */
class VersionNumber(val key: String, val text: String)

/** The version number of a [title] (product R29), `null` when it holds none, or two that differ. */
fun versionNumber(title: String): VersionNumber? = VERSION.findAll(title).map { match ->
    val (one, dotted, stage, rank) = match.destructured
    val numbers = (one + dotted).split('.').map { it.trimStart('0') }.dropLastWhile { it.isEmpty() }.joinToString(".") { it.ifEmpty { "0" } }
    VersionNumber("$numbers-${stage.lowercase()}$rank", match.value)
}.toList().distinctBy { it.key }.singleOrNull()

/**
 * Milestones that may be one release (product R29), by the same [version] number or, without one, the same title; to add [to] a product release
 * that has some. HERMES is [sure] when each tracker that has a milestone has one of them, one only, and all have one title.
 */
class ReleaseProposal(val releases: List<TrackerRelease>, val version: VersionNumber?, val to: ProductRelease?, val sure: Boolean) {
    val parts: List<ReleasePart> get() = releases.map { it.part }

    /** Whether the title of its milestones is one. */
    val oneTitle: Boolean get() = releases.distinctBy { compared(it.title) }.size == 1

    /** What the release is called when a person confirms it (R68). */
    val name: String get() = if (version == null || oneTitle) releases.first().title else version.text
}

/**
 * The milestones of the [sources] to propose as one release (product R29), given what a person already said, in the [known] product releases:
 * those of which one is open or, for the [past], those that are all closed and in none yet.
 */
fun releaseProposals(sources: List<ReleaseSource>, known: List<ProductRelease>, past: Boolean = false): List<ReleaseProposal> {
    val all = sources.filter { it.listed }.flatMap { it.releases }
    val trackers = all.distinctBy { it.source }.size
    return all.groupBy { release -> versionNumber(release.title)?.let { "v${it.key}" } ?: "t${compared(release.title)}" }
        .filter { (key, same) -> key != "t" && same.distinctBy { it.source }.size > 1 && same.none { it.open } == past }
        .mapNotNull { (_, same) ->
            val keys = same.map { it.part.key }.toSet()
            val holding = known.map { it to it.parts.map(ReleasePart::key).toSet() }.filter { (_, parts) -> parts.any { it in keys } }
            val kept = holding.filter { !it.first.aside }
            if (past && holding.isNotEmpty() || kept.size > 1 || holding.any { it.second.containsAll(keys) }) return@mapNotNull null
            val sure = same.distinctBy { compared(it.title) }.size == 1 && same.size == trackers && same.distinctBy { it.source }.size == trackers
            ReleaseProposal(same, versionNumber(same.first().title), kept.singleOrNull()?.first, sure)
        }
}

/** The milestones that the provider shares between projects of the product (product R29) and that no [known] product release has yet: one release each. */
fun sharedMilestones(sources: List<ReleaseSource>, known: List<ProductRelease>): List<List<TrackerRelease>> {
    val answered = known.flatMap { it.parts }.map { it.key }.toSet()
    return sources.filter { it.listed && it.shares && '/' in it.project }.flatMap { it.releases }.filter { it.number == 0L }
        .groupBy { Triple(it.source.tracker, it.source.project.substringBeforeLast('/'), it.title) }.values
        .filter { same -> same.size > 1 && same.any { it.open } && same.none { it.part.key in answered } }
}

/** What became of a part of a product release (product R30). */
enum class PartState { COUNTED, GONE, NEVER_READ, KEPT_OUT, NO_TRACKER }

/** A work item that a product release counts (product R30): as the forecast reads it, [done] in the workflow of its tracker. */
class CountedItem(val source: ReleaseSource, val item: WorkItem, val flow: FlowItem) {
    val ref = ItemRef(source.name, item.number)
    val done = isDone(flow, source.nearFinalStates)
}

/** A [part] of a product release as its tracker has it now (product R30): what it brings by itself, [items]. */
class CountedPart(val part: ReleasePart, val state: PartState, val source: ReleaseSource?, val release: TrackerRelease?, val parent: WorkItem?, val items: List<CountedItem>) {
    val title: String get() = release?.title ?: parent?.title ?: part.title
}

/** The due date of a product release (product R30): the one given by hand, or that of the milestone [from]. */
class ReleaseDue(val date: LocalDate, val from: CountedPart?)

/** What a product release counts (product R30): each of its [items] once, whatever the [parts] that bring it. */
class ReleaseCount(
    val release: ProductRelease,
    val parts: List<CountedPart>,
    val items: List<CountedItem>,
    /** How many more times the parts bring work items that it counts, or that give way, once. */
    val repeated: Int,
    /** The parents that a part brings and that give way to a child of another. */
    val givenWay: Int,
    /** Those of the parts that were closed without being done (R12). */
    val leftOut: Int,
    /** What the count misses, by the name of the tracker (R67). */
    val lacks: List<Pair<String, Lack>>,
    /** The place of a tracker in the product. */
    order: (ReleaseSource) -> Int,
) {
    val open: Int get() = items.count { it.flow.open }
    val closed: Int get() = items.size - open
    val done: Int get() = items.count { it.done }
    val remaining: Int get() = items.size - done
    val progressPercent: Int get() = percent(items.sumOf { progressOf(it.flow, it.source.workflowStates) }, items.size)

    /** Whether every part could be read, so that this is what the release counts and may be recorded (R69). */
    val complete: Boolean get() = lacks.isEmpty() && parts.all { it.state == PartState.COUNTED || it.state == PartState.GONE }

    /** The work items of each tracker that has a part or a work item in it, in the order of the product. */
    val byTracker: List<Pair<ReleaseSource, List<CountedItem>>> = (parts.filter { it.state == PartState.COUNTED }.mapNotNull { it.source } + items.map { it.source }).distinct().sortedBy(order)
        .map { source -> source to items.filter { it.source === source } }
    val milestones: List<CountedPart> get() = parts.filter { it.state == PartState.COUNTED && it.release != null }
    val undated: List<CountedPart> get() = milestones.filter { it.release!!.dueDate == null }
    val due: ReleaseDue? = day(release.dueDate)?.let { ReleaseDue(it, null) }
        ?: milestones.filter { it.release!!.dueDate != null }.maxByOrNull { it.release!!.dueDate!! }?.let { ReleaseDue(it.release!!.dueDate!!, it) }
}

/** Counts the product [releases] over the [sources], the trackers of the product (product R30). */
class ReleaseCounter(private val sources: List<ReleaseSource>) {
    private val listed = sources.filter { it.listed }
    private val byName = listed.associateBy { it.name }

    /** The parent of each cached work item, without those that lead back to themselves (backlog R20). */
    private val parentOf: Map<ItemRef, ItemRef> = inventoryOrder(
        listed.flatMap { one -> one.items.map { ItemRef(one.name, it.number) } },
        listed.flatMap { one -> one.parents.map { (child, parent) -> ItemRef(one.name, child) to parent } }.toMap(),
    ) { it }.children
    private val childrenOf = parentOf.entries.groupBy({ it.value }, { it.key })

    private fun ancestors(ref: ItemRef) = generateSequence(parentOf[ref]) { parentOf[it] }

    /** The [refs] to count: neither closed without being done, nor above another one that is counted. */
    private fun counted(refs: Collection<ItemRef>): Map<ItemRef, CountedItem> {
        val delivered = refs.distinct().mapNotNull { ref ->
            val source = byName.getValue(ref.tracker!!)
            val item = source.byNumber.getValue(ref.number)
            flowItems(listOf(item), source.workflowStates).singleOrNull()?.let { ref to CountedItem(source, item, it) }
        }.toMap()
        return delivered - delivered.keys.flatMap(::ancestors).toSet()
    }

    /** The work items under [ref], itself first. */
    private fun under(ref: ItemRef): List<ItemRef> {
        val found = mutableListOf(ref)
        var next = 0
        while (next < found.size) found += childrenOf[found[next++]].orEmpty()
        return found
    }

    /** Where the parent [number] of [source] is now (product R11), with its tracker. */
    private fun parent(source: ReleaseSource, number: Long): Pair<ReleaseSource, WorkItem>? {
        source.byNumber[number]?.let { return source to it }
        val at = source.moved[number] ?: return null
        val there = byName[at.tracker] ?: return null
        return there.byNumber[at.number]?.let { there to it }
    }

    /** The [part] as its tracker has it, and all the work items it brings. */
    private fun read(part: ReleasePart): Pair<CountedPart, List<ItemRef>> {
        val source = sources.firstOrNull { it.tracker == part.tracker && it.project == part.project }
        fun nothing(state: PartState) = CountedPart(part, state, source, null, null, emptyList()) to emptyList<ItemRef>()
        if (source == null) return nothing(PartState.NO_TRACKER)
        if (!source.listed) return nothing(PartState.KEPT_OUT)
        val missing = if (Lack.NEVER_READ in source.lacks) PartState.NEVER_READ else PartState.GONE
        if (part.kind == PartKind.PARENT) {
            val (there, item) = parent(source, part.number) ?: return nothing(missing)
            val refs = under(ItemRef(there.name, item.number))
            return CountedPart(part, PartState.COUNTED, there, null, item, counted(refs).values.toList()) to refs
        }
        // A title that the tracker has come to list is that milestone.
        val release = source.releases.firstOrNull { if (part.number == 0L) it.title == part.title else it.number == part.number } ?: return nothing(missing)
        val refs = source.items.filter { it.milestone == release.title }.map { ItemRef(source.name, it.number) }
        return CountedPart(part, PartState.COUNTED, source, release, null, counted(refs).values.toList()) to refs
    }

    fun count(release: ProductRelease): ReleaseCount {
        val read = release.parts.sortedBy { part -> sources.indexOfFirst { it.tracker == part.tracker && it.project == part.project }.let { if (it < 0) sources.size else it } }.map(::read)
        val parts = read.map { it.first }
        val all = read.flatMap { it.second }.distinct()
        val counted = counted(all)
        val own = parts.flatMap { it.items }.map { it.ref }
        // A child may be in any tracker, a milestone is in its own.
        val withParent = release.parts.any { it.kind == PartKind.PARENT }
        val needed = if (withParent) listed else parts.filter { it.state != PartState.NO_TRACKER && it.source!!.listed }.map { it.source!! }.distinct()
        return ReleaseCount(
            release, parts, counted.values.sortedWith(compareBy({ sources.indexOf(it.source) }, { it.item.number })),
            repeated = own.size - own.distinct().size,
            givenWay = own.distinct().count { it !in counted },
            leftOut = all.count { byName.getValue(it.tracker!!).byNumber.getValue(it.number).notDelivered },
            lacks = needed.flatMap { one -> one.lacks.filter { it == Lack.NEVER_READ || withParent }.map { one.name to it } },
            order = sources::indexOf,
        )
    }
}

/** The scope growth of a product release (product R69): the work items [added] since its [start], to the [initial] ones. */
class ReleaseGrowth(val start: LocalDate, val added: Int, val initial: Int) {
    /** In whole percent, `null` when nothing was there. */
    val percent: Int? get() = if (initial == 0) null else percent(added.toDouble(), initial)
}

/**
 * The scope growth of what [count] holds (product R69), recorded since [firstDay], [seen] giving the day each work item was
 * first seen in it, [today] for one that was not yet; `null` before the first record.
 */
fun releaseGrowth(count: ReleaseCount, firstDay: LocalDate?, seen: Map<ItemRef, LocalDate>, today: LocalDate): ReleaseGrowth? {
    if (firstDay == null) return null
    val byMilestone = count.milestones.flatMap { it.items }.map { it.ref }.toSet()
    val start = count.milestones.mapNotNull { day(it.release!!.milestone?.startDate) }.minOrNull() ?: firstDay
    val entries = count.items.map { one ->
        val first = seen[one.ref] ?: today
        // It was there on the first day, whatever a later entry in its milestone says.
        val there = (if (one.ref in byMilestone) day(one.item.releaseSince) else null)?.takeIf { it <= firstDay } ?: day(one.item.createdAt) ?: firstDay
        if (first > firstDay) first else minOf(firstDay, there)
    }
    return ReleaseGrowth(start, added = entries.count { it > start }, initial = entries.count { it <= start })
}
