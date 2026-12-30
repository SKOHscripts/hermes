package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.planStep
import com.skohscripts.hermes.core.queues.queueRules

/** What HERMES can point out (insights § The kinds): three facts, two of which need what waits for what (R17), and the third two trackers (R15), and what [predicts], which passes a gate (R7). */
enum class InsightKind(val needsLinks: Boolean = false, val needsTwoTrackers: Boolean = false, val predicts: Boolean = false) {
    K1(needsLinks = true), K2(needsLinks = true), K3(needsTwoTrackers = true), K4(predicts = true), K5(predicts = true), K6(predicts = true), K7(predicts = true), K8(predicts = true), K10(predicts = true);

    /** Whether it is about a theme or a type, which the profile names (R17). */
    val needsSubjects: Boolean get() = this == K7 || this == K8
}

/** What an insight says (insights § The sentences of the facts), under its [kind]. */
enum class Fact(val kind: InsightKind) {
    HOLDS(InsightKind.K1),
    RELEASE_ENDS_BEFORE(InsightKind.K2),
    BLOCKER_POSTPONED(InsightKind.K2),
    BLOCKER_NOT_DONE(InsightKind.K2),
    CIRCLE(InsightKind.K2),
    DONE_ELSEWHERE(InsightKind.K3),
    TOO_MUCH(InsightKind.K4),
    GROWS(InsightKind.K5),
    NEVER_DONE(InsightKind.K6),
    RISES(InsightKind.K7),
    SLOW(InsightKind.K8),
    DROPS(InsightKind.K10),
}

/**
 * One thing to point out (insights R2): the work items it is [about], which are the one that holds, the blocker, the circle
 * or the open ones of a same work, and the [others]: those that wait, those that are done, or those to move out of the [release] that it is
 * about in place of a work item. A [trend] is about no work item either: the [others] are those that it counts. What predicts has its [reliability] (R8).
 */
data class Insight(
    val fact: Fact,
    val about: List<InsightItem>,
    val others: List<InsightItem> = emptyList(),
    /** How many of the [others] can start as soon as the one that holds them is done: neither waiting for something else, nor put off. */
    val freed: Int = 0,
    val release: LateRelease? = null,
    val trend: Trend? = null,
    val reliability: Reliability? = null,
    /** What the suggestion changes to the release that it takes work out of (R5): `null` when it takes none out, until it is computed, and when it could not be, [unweighed]. */
    val effect: Effect? = null,
    val unweighed: Boolean = false,
) {
    val items: List<InsightItem> get() = about + others

    /** Whether it is about the dates of a release, which the pages of the releases show in place of "To do" (insights § Where an insight is shown). */
    val ofReleases: Boolean get() = fact == Fact.RELEASE_ENDS_BEFORE || release != null

    /** Whether it is about some work items, which the pages that hold them show, and neither about a release nor about what is counted over many. */
    val ofWorkItems: Boolean get() = release == null && trend == null

    /** The trackers of what it is about. */
    val trackers: Set<String?> get() = if (release != null) release.trackers else if (trend != null) byTracker.keys else about.map { it.ref.tracker }.toSet()

    /** Whether what it says comes from two trackers or more, as a release of the product does (insights § Where an insight is shown). */
    val ofSeveralTrackers: Boolean get() = release?.product != null || (if (trend != null) byTracker.keys else items.map { it.ref.tracker }.toSet()).size > 1

    private val those get() = if (fact == Fact.CIRCLE || fact == Fact.DONE_ELSEWHERE) about else others

    /** The open work items it concerns: its weight when it changes the chance of no release (R5). */
    val concerned: Int get() = release?.left?.size ?: trend?.weight ?: those.size

    /** The open work items that the suggestion takes out of their release, by the tracker and the title of this one (insights § What a suggestion changes to a release). */
    val leaving: Map<Pair<String?, String>, List<InsightItem>> get() = when (fact) {
        Fact.DONE_ELSEWHERE -> about
        // Of several, it is their blocker that moves.
        Fact.RELEASE_ENDS_BEFORE -> others.takeIf { it.size == 1 }.orEmpty()
        else -> emptyList()
    }.filter { !it.lifted }.mapNotNull { one -> one.item.milestone?.let { (one.ref.tracker to it) to one } }.groupBy({ it.first }, { it.second })

    /** The figure whose growth brings back an insight that was put aside (R11): the work items it concerns, by how many days a release is late, or what a [trend] says. */
    val figure: Int get() = release?.late ?: trend?.figure ?: concerned

    /** The figure of each tracker (R15). */
    val byTracker: Map<String?, Int> get() = trend?.byTracker?.mapNotNull { (name, figure) -> figure?.let { name to it } }?.toMap() ?: those.groupingBy { it.ref.tracker }.eachCount()

    /** What [one] waits for directly among the work items of this insight; a [trend] is not about what waits. */
    fun blockersOf(one: InsightItem): List<InsightItem> = if (trend != null) emptyList() else items.filter { it.ref != one.ref && it.ref in one.blockers }
}

/**
 * A work item of the product as the facts read it (insights § The kinds): the [ref] that the pages give it, what its tracker
 * said of the [item], and what the profile of its tracker makes of it.
 */
data class InsightItem(
    val ref: ItemRef,
    val item: WorkItem,
    /** Between "development" and "almost finished" (work-queues R2). */
    val inProgress: Boolean = false,
    /** Closed, or its development finished: it holds nothing, and nothing holds it (dependencies R6). */
    val lifted: Boolean = item.state == WorkItemState.CLOSED,
    /** It waits for a request or for a work item that the page does not read, or bears the blocked label. */
    val requests: Boolean = false,
    val blocked: Boolean = false,
    /** Its label that means "postponed", as its tracker writes it. */
    val postponed: String? = null,
    val blockers: List<ItemRef> = emptyList(),
    /** Its themes and the values of its criteria, which K7 and K8 are about. */
    val subjects: List<InsightSubject> = emptyList(),
    /** Of a tracker where the team does not work, and not taken in "To do": nothing is asked of who reads (insights R15). */
    val followed: Boolean = false,
)

/**
 * The cached [items] of one tracker of the product, [tracker] being its name when the product has others, read through its [profile] and,
 * in a product of several, with its [links] (product R18): without what they wait for unless it is known, [linked] (R17). A blocker
 * outside the trackers read [together] with this one is known by its state alone, and makes wait as a request does. What a person [said] of its
 * labels says which subject each is in (product R65). Of the other trackers, those that a person has [taken] in "To do" are read too (work-queues R43).
 * Of a tracker that is only [followed], the others are marked so (insights R15).
 */
fun insightItems(
    items: List<WorkItem>, profile: Profile, tracker: String?, workItemLink: Regex, requestLink: Regex,
    links: TrackerLinks? = null, linked: Boolean = profile.linksUnread() == null, together: Set<String?> = emptySet(),
    said: Map<String, String> = emptyMap(), taken: Set<ItemRef> = emptySet(), followed: Boolean = false,
): List<InsightItem> {
    fun followed(item: WorkItem) = followed && ItemRef(tracker, item.number) !in taken
    val subjectOf = profile.subjectReader(said)
    // Many work items bear the same few labels.
    val subjects = HashMap<String, InsightSubject?>()
    fun subjects(item: WorkItem) = item.labels.mapNotNull { label -> subjects.getOrPut(label) { subjectOf(label) } }
    val dependencies = profile.dependencies ?: return items.map { InsightItem(ItemRef(tracker, it.number), it, subjects = subjects(it), followed = followed(it)) }
    val queues = profile.workQueues ?: WorkQueueSettings()
    val rules = queueRules(dependencies, queues)
    // What a closed work item declares is read by no fact: most of a tracker is closed, and its descriptions are long.
    val plans = planItems(items.filter { it.state == WorkItemState.OPEN }, dependencies, queues, workItemLink, requestLink, links).associateBy { it.id }
    return items.map { item ->
        val plan = plans[item.number] ?: return@map InsightItem(ItemRef(tracker, item.number), item, subjects = subjects(item), followed = followed(item))
        val (read, outside) = links?.blockers?.get(item.number)?.elsewhere.orEmpty().partition { it.ref?.tracker in together || it.ref in taken }
        InsightItem(
            ref = ItemRef(tracker, item.number),
            item = item,
            inProgress = planStep(plan, rules)?.let { it <= Queue.DEVELOPMENT } == true,
            lifted = blockerStatus(DependencyItem(item.number, open = true, labels = item.labels), dependencies.nearFinalStates).lifted,
            requests = linked && (plan.requestBlockers.isNotEmpty() || outside.any { !it.status.lifted }),
            blocked = plan.blocked,
            postponed = item.labels.firstOrNull { label -> profile.insights.postponed.any { it.equals(label, ignoreCase = true) } },
            blockers = if (linked) plan.blockedBy.map { ItemRef(tracker, it) } + read.mapNotNull { it.ref } else emptyList(),
            subjects = subjects(item),
            followed = followed(item),
        )
    }
}

/** The kinds that a product of [trackers] delivery trackers can have (insights R15), without those that its profile hides (R17). */
fun InsightSettings.kinds(trackers: Int): Set<InsightKind> =
    InsightKind.entries.filter { it.name !in hidden && (trackers > 1 || !it.needsTwoTrackers) }.toSet()

/** Why HERMES does not know what the work items of a tracker wait for (insights R17). */
enum class LinksUnread { NOT_DESCRIBED, NOT_KEPT }

/** Why the links between the work items of this tracker are not known, `null` when they are: K1 and K2 are then not checked (insights R17). A refresh has [kept] those that the tracker holds, in a product of several only. */
fun Profile.linksUnread(kept: Boolean = false): LinksUnread? = when {
    // shortcut: the links of a GitHub repository alone in its product are not read (product R18), but for the section where HERMES writes them; read them when one asks.
    deliveryTracker.provider == GITHUB && !kept && (deliveryTracker.access == Access.READ || dependencies == null) -> LinksUnread.NOT_KEPT
    dependencies?.headings.isNullOrEmpty() -> LinksUnread.NOT_DESCRIBED
    else -> null
}
