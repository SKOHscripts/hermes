package com.skohscripts.hermes.core.themes

import com.skohscripts.hermes.core.forecast.VERSION_ORDER
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.Ordering
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.QueueRules
import kotlin.math.round

/** The open items of a theme in one workflow state (themes R3). */
data class StateCount(val state: String, val count: Int, val nearFinal: Boolean)

/** The figures of a set of work items (themes R2, R3): [progress] and [closedPercent] are whole percents. */
data class ThemeFigures(
    val total: Int,
    val open: Int,
    val closed: Int,
    val mustHave: Int,
    val optional: Int,
    val progress: Int,
    val closedPercent: Int,
    val byState: List<StateCount>,
)

/**
 * A theme of the overview (themes R1): [name] has no label prefix, [parent] is the name above it, [withoutState] counts
 * its open items that have no workflow state and are not blocked, and the open items come by importance then priority.
 */
data class ThemeRow(
    val name: String,
    val shortName: String,
    val depth: Int,
    val parent: String?,
    val hasChildren: Boolean,
    val figures: ThemeFigures,
    val withoutState: Int,
    val openItems: List<Long>,
    val closedItems: List<Long>,
)

/**
 * The report of one theme (themes R6): the open items in the order they should be handled (themes R7); [blockedCount]
 * counts those that still wait for a work item or for a request.
 */
data class ThemeReport(
    val name: String,
    val figures: ThemeFigures,
    val withoutState: List<Long>,
    val blockedCount: Int,
    val openItems: List<Long>,
    val closedItems: List<Long>,
    /** The work items each open item still waits for, those the cache does not hold included. */
    val openBlockers: Map<Long, List<Long>>,
)

/** What the themes read of a profile: the [separator] of the levels of a theme, the workflow, the label of the blocked state, and whether an open item must have a state (product R14). */
data class ThemeRules(val separator: String, val workflowStates: List<String>, val nearFinalStates: List<String>, val blockedLabel: String? = null, val asksForState: Boolean = true) {
    fun rank(state: String?): Int = if (state == null) -1 else workflowStates.indexOfFirst { it.equals(state, ignoreCase = true) }
    fun nearFinal(state: String?): Boolean = state != null && nearFinalStates.any { it.equals(state, ignoreCase = true) }
    fun blockedState(state: String?): Boolean = state != null && state.equals(blockedLabel, ignoreCase = true)
}

/**
 * The share of the way a work item went (themes R2): 1 when closed, its state's rank among the states when open, 0
 * without state and in the blocked state, whose place among the states says nothing of the way done.
 */
private fun weight(item: PlanItem, rules: ThemeRules): Double {
    if (!item.open) return 1.0
    val rank = rules.rank(item.workflowState)
    return if (rank < 0 || rules.blockedState(item.workflowState)) 0.0 else (rank + 1.0) / (rules.workflowStates.size + 1)
}

private fun percent(part: Double, whole: Int) = if (whole == 0) 0 else round(100 * part / whole).toInt()

private fun figures(items: List<PlanItem>, rules: ThemeRules): ThemeFigures {
    val open = items.filter { it.open }
    val closed = items.size - open.size
    val counts = open.groupingBy { rules.rank(it.workflowState) }.eachCount()
    return ThemeFigures(
        items.size, open.size, closed, open.count { it.importance == Importance.MUST_HAVE }, open.count { it.importance == Importance.OPTIONAL },
        percent(items.sumOf { weight(it, rules) }, items.size), percent(closed.toDouble(), items.size),
        rules.workflowStates.mapIndexedNotNull { rank, state -> counts[rank]?.let { StateCount(state, it, rules.nearFinal(state)) } },
    )
}

/** Whether an open item lacks a workflow state (themes R2): never when the profile names none, nor when an item without state is ready (product R14). */
private fun stateless(item: PlanItem, rules: ThemeRules) = rules.asksForState && rules.workflowStates.isNotEmpty() && rules.rank(item.workflowState) < 0 && !item.blocked

private fun importanceRank(item: PlanItem) = when (item.importance) {
    Importance.MUST_HAVE -> 0
    null -> 1
    Importance.OPTIONAL -> 2
}

/** The priority of an item without one, after every level. */
private const val NO_PRIORITY = 99

/**
 * The themes of [items], by name (themes R1): every theme an item bears, with its place in the tree of the themes, the
 * items closed without being done in none of its figures (product R12); [known] names the themes that exist without an item, which make their parent one that has children.
 */
fun themesOverview(items: List<PlanItem>, rules: ThemeRules, known: Collection<String> = emptyList()): List<ThemeRow> {
    val groups = sortedMapOfThemes(items)
    val names = groups.keys + known
    return groups.map { (name, borne) ->
        val group = borne.filterNot { it.notDelivered }
        val parts = name.split(rules.separator)
        val (open, closed) = group.partition { it.open }
        ThemeRow(
            name, parts.last(), parts.size - 1, if (parts.size > 1) parts.dropLast(1).joinToString(rules.separator) else null,
            names.any { it.startsWith(name + rules.separator) }, figures(group, rules), open.count { stateless(it, rules) },
            open.sortedWith(compareBy(::importanceRank).thenBy { it.priority ?: NO_PRIORITY }).map { it.id }, closed.map { it.id },
        )
    }
}

private fun sortedMapOfThemes(items: List<PlanItem>): Map<String, List<PlanItem>> =
    items.flatMap { item -> item.themes.distinct().map { it to item } }.groupBy({ it.first }, { it.second }).entries.sortedBy { it.key }.associate { it.key to it.value }

/** The open items that bear no theme (themes R5). */
fun itemsWithoutTheme(items: List<PlanItem>): List<PlanItem> = items.filter { it.open && it.themes.isEmpty() }

/**
 * The report of [theme], a name without label prefix (themes R6): the items that bear exactly that theme, the open
 * ones in the order of [processingOrder] over every item of [items]. A theme no item bears gives an empty report.
 */
fun themeReport(items: List<PlanItem>, theme: String, rules: ThemeRules): ThemeReport {
    val own = items.filter { theme in it.themes && !it.notDelivered }
    val ordering = Ordering(items, QueueRules(nearFinalStates = rules.nearFinalStates, dueSoonDays = 0), EPOCH, 0)
    val rank = processingOrder(ordering, rules).withIndex().associate { (index, id) -> id to index }
    val open = own.filter { it.open }.sortedBy { rank.getValue(it.id) }
    val blockers = open.associate { it.id to ordering.openBlockers(it.id) }
    return ThemeReport(
        theme, figures(own, rules), open.filter { stateless(it, rules) }.map { it.id }, open.count { blockers.getValue(it.id).isNotEmpty() || it.requestBlockers.isNotEmpty() || it.blockedElsewhere.isNotEmpty() },
        open.map { it.id }, own.filter { !it.open }.map { it.id }, blockers,
    )
}

/** Any day: the order of the themes reads no date against today. */
private const val EPOCH = "1970-01-01"

/** The urgency of an item for [processingOrder]: its importance, its release, its priority. */
private val URGENCY: Comparator<PlanItem> = compareBy<PlanItem>(::importanceRank)
    .thenBy { it.release == null }
    .thenBy { if (it.release == null) "" else it.releaseDue?.take(10) ?: "9999-12-31" }
    .thenBy(VERSION_ORDER) { it.release.orEmpty() }
    .thenBy { it.priority ?: NO_PRIORITY }

/**
 * The open items in the order they should be handled (themes R7): by urgency, an item taking the strongest urgency
 * among itself and what it unblocks, then the items that wait for nothing first, then the most advanced state, an
 * item without state or in the blocked state after the others and a nearly done one last, then by number. The plan
 * by release lists its items in the same order (work-queues R36).
 */
internal fun processingOrder(ordering: Ordering, rules: ThemeRules): List<Long> {
    val open = ordering.open
    val urgency = open.mapValues { (id, item) -> (ordering.dependents.getValue(id).map(open::getValue) + item).minWith(URGENCY) }
    fun stateRank(item: PlanItem): Pair<Int, Int> {
        val rank = rules.rank(item.workflowState)
        return when {
            rank < 0 || rules.blockedState(item.workflowState) -> 1 to 0
            rules.nearFinal(item.workflowState) -> 2 to rank
            else -> 0 to -rank
        }
    }
    return open.keys.sortedWith(
        compareBy<Long, PlanItem>(URGENCY) { urgency.getValue(it) }
            .thenBy { ordering.depth.getValue(it) }
            .thenBy { stateRank(open.getValue(it)).first }
            .thenBy { stateRank(open.getValue(it)).second }
            .thenBy { it },
    )
}
