package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.product.compared
import kotlinx.serialization.Serializable
import kotlin.math.round

/**
 * An initiative: the [themes] it covers, without the label prefix, and its [weight], 0 or more (work-queues § Business rules); and the
 * [subjects] of the product that it covers in every tracker of the list, by name (product R45), which the settings kept before do not have.
 */
@Serializable
data class Initiative(val name: String, val themes: List<String>, val weight: Int, val subjects: List<String> = emptyList())

/** A row of initiatives as a user typed it (work-queues R12). */
data class InitiativeRow(val name: String, val themes: List<String>, val weight: String?, val subjects: List<String> = emptyList())

/**
 * A line of a queue shared between initiatives: its [initiative] is an index in the list, `null` for the other themes,
 * and [via] the unblocked item that gives it (work-queues R14); [optional] by R15; [blockedBy], after unblocking only,
 * the work items it waits for, in the order of the list (R17).
 */
data class InitiativeLine(
    val line: QueueLine,
    val initiative: Int?,
    val via: Long?,
    val optional: Boolean,
    val blockedBy: List<Long> = emptyList(),
)

data class InitiativeCount(val initiative: Int?, val count: Int)

/** A queue shared between initiatives, with the [lines] that the limit leaves, those it [cut] and its counts (work-queues R19). */
data class InitiativeQueue(
    val queue: Queue,
    val lines: List<InitiativeLine>,
    val cut: List<InitiativeLine>,
    val byInitiative: List<InitiativeCount>,
    val optionalCount: Int,
    val solvableColumn: Boolean,
) {
    val count: Int get() = lines.size + cut.size
}

/** A group of the waiting list with the best [initiative] of its items (work-queues R18). */
data class InitiativeWaitingGroup(val group: WaitingGroup, val initiative: Int?)

/** The share of the places of an initiative, in percent (work-queues R19). */
data class Share(val initiative: Int?, val weight: Int, val percent: Int)

/**
 * What the plan takes of a tracker, one of several or alone (work-queues R20, product R45): its [items], the [rules] and the
 * [themeSeparator] of its profile, and the settings of its "To do": its [initiatives], which cover its themes, and the subjects of the product in every source, the weight of
 * the themes that none covers and the limit of its queues, 0 for none. [name] is that of the tracker, and [ranks] those of the levels
 * of its priorities on the common scale, each its own rank when there are none (product R15). What a person [took] of it is shown beyond
 * the limit (work-queues R43).
 */
data class PlanSource(
    val items: List<PlanItem>,
    val rules: QueueRules,
    val themeSeparator: String,
    val initiatives: List<Initiative> = emptyList(),
    val otherWeight: Int = 1,
    val queueLimit: Int = 10,
    val name: String? = null,
    val ranks: List<Int> = emptyList(),
    val took: Boolean = false,
)

/** The plan shared between initiatives (work-queues R14 to R19), whose queues that are not started are cut at [queueLimit]. */
data class InitiativePlan(
    val total: Int,
    val queueLimit: Int,
    val initiatives: List<Initiative>,
    val otherWeight: Int,
    val shares: List<Share>,
    val queues: List<InitiativeQueue>,
    val optionalCount: Int,
    val waiting: List<InitiativeWaitingGroup>,
    val waitingCount: Int,
    val waitingHidden: Int,
    val anomalies: List<Anomaly>,
    /** How many of the [total] a label leaves out of the queues and of the waiting list (work-queues R42). */
    val leftOut: Int = 0,
)

/** The initiatives of the [rows] typed, cleaned (work-queues R12); [themePrefix] is the prefix of the theme labels. */
fun normalizeInitiatives(rows: List<InitiativeRow>, themePrefix: String): List<Initiative> = rows.mapNotNull { row ->
    val name = row.name.trim()
    val themes = row.themes.map { typed ->
        val theme = typed.trim()
        if (themePrefix.isNotEmpty() && theme.startsWith(themePrefix, ignoreCase = true)) theme.substring(themePrefix.length).trim() else theme
    }.filter { it.isNotEmpty() }.distinct()
    val subjects = row.subjects.map(String::trim).filter { compared(it).isNotEmpty() }.distinctBy(::compared)
    if (name.isEmpty() || (themes.isEmpty() && subjects.isEmpty())) return@mapNotNull null
    Initiative(name, themes, if (row.weight == null) 1 else row.weight.trim().toIntOrNull()?.coerceAtLeast(0) ?: 1, subjects)
}

/** Interleaves [lists] by smooth weighted round-robin; the lists of weight 0 come last, whole (work-queues R13). */
fun <T> interleave(lists: List<List<T>>, weights: List<Int>): List<T> {
    val queues = lists.map { ArrayDeque(it) }
    val credit = LongArray(queues.size)
    val out = mutableListOf<T>()
    while (true) {
        val active = queues.indices.filter { queues[it].isNotEmpty() && weights[it] > 0 }
        if (active.isEmpty()) break
        for (index in active) credit[index] += weights[index].toLong()
        val best = active.maxWith(compareBy<Int> { credit[it] }.thenByDescending { it })
        credit[best] -= active.sumOf { weights[it].toLong() }
        out += queues[best].removeFirst()
    }
    queues.forEachIndexed { index, queue -> if (weights[index] <= 0) out += queue }
    return out
}

/**
 * The plan of [items] shared between [initiatives] (work-queues R14 to R19); [themeSeparator] is the separator of the
 * theme family, [otherWeight] the weight of the themes that no initiative covers.
 */
fun initiativePlan(
    items: List<PlanItem>,
    rules: QueueRules,
    initiatives: List<Initiative>,
    today: String,
    themeSeparator: String,
    otherWeight: Int = 1,
    queueLimit: Int = 10,
    dueSoonDays: Int = rules.dueSoonDays,
): InitiativePlan = initiativePlan(listOf(PlanSource(items, rules.copy(dueSoonDays = dueSoonDays), themeSeparator, initiatives, otherWeight, queueLimit)), today)

/** The plan of the [sources] in one list (product R45): one, or several that [com.skohscripts.hermes.core.product.onCommonScale] put on one scale. */
fun initiativePlan(sources: List<PlanSource>, today: String): InitiativePlan {
    require(sources.all { it.otherWeight >= 0 }) { "the weight of the other themes must be 0 or more" }
    val sourceOf = sources.flatMap { source -> source.items.map { it.id to source } }.toMap()
    fun taken(id: Long) = sourceOf.getValue(id).took
    // The largest limit, and none as soon as one tracker has none.
    val queueLimit = if (sources.any { it.queueLimit == 0 }) 0 else sources.maxOf { it.queueLimit }
    val otherWeight = sources.sumOf { it.otherWeight }
    // By their rank in their tracker, then in the order of the trackers: the sort is stable.
    val ranked = sources.flatMap { source -> source.initiatives.mapIndexed { rank, initiative -> Triple(rank, source, initiative) } }.sortedBy { it.first }
    val initiatives = ranked.map { it.third }
    val ordering = Ordering(sources.flatMap { it.items }, today, queueLimit) { sourceOf.getValue(it.id).rules }
    val subjects = initiatives.map { it.subjects.map(::compared) }
    val other = initiatives.size
    val weights = initiatives.map { it.weight } + otherWeight
    val own = ordering.open.mapValues { (id, item) ->
        val source = sourceOf.getValue(id)
        ranked.indices.firstOrNull { index ->
            val (_, of, initiative) = ranked[index]
            of === source && initiative.covers(item, source.themeSeparator) || subjects[index].any { it in item.subjects }
        } ?: other
    }

    // R14: the best rank among its own and those of what it unblocks; itself wins a tie, then the lowest number.
    fun attach(id: Long): InitiativeLine {
        val mine = own.getValue(id)
        val best = ordering.dependents.getValue(id).minWithOrNull(compareBy<Long> { own.getValue(it) }.thenBy { it })
        val via = best?.takeIf { own.getValue(it) < mine }
        val source = ordering.inherited[id] ?: id
        return InitiativeLine(
            line = ordering.line(id),
            initiative = (via?.let(own::getValue) ?: mine).takeIf { it < other },
            via = via,
            optional = ordering.open.getValue(source).importance == Importance.OPTIONAL,
        )
    }

    // A queue shared (R15), then put in its order, then cut by the limit (R11); none without an item.
    fun planned(queue: Queue, members: List<Long>, inOrder: (List<InitiativeLine>) -> List<InitiativeLine>): InitiativeQueue? {
        if (members.isEmpty()) return null
        val counts = IntArray(other + 1)
        val shared = members.map(::attach).partition { !it.optional }.toList().flatMap { part ->
            val lists = (0..other).map { index -> part.filter { (it.initiative ?: other) == index } }
            lists.forEachIndexed { index, list -> counts[index] += list.size }
            interleave(lists, weights)
        }
        val ordered = inOrder(shared)
        val shown = if (queue.notStarted) ordered.within(queueLimit) { taken(it.line.item) } else ordered
        return InitiativeQueue(
            queue = queue,
            lines = shown,
            cut = ordered - shown.toSet(),
            byInitiative = counts.withIndex().filter { it.value > 0 }.map { InitiativeCount(it.index.takeIf { index -> index < other }, it.value) },
            optionalCount = ordered.count { it.optional },
            solvableColumn = sources.any { (_, rules) -> rules.solvableState != null && rules.stateQueues[queue].orEmpty().any { it.equals(rules.solvableState, ignoreCase = true) } },
        )
    }

    val above = Queue.entries.mapNotNull { queue -> planned(queue, ordering.sorted.filter { ordering.steps[it] == queue }) { blockersFirst(it, ordering.blockers) } }
    // R17: placed against the lines shown, not against the whole queues, until no other item has all its blockers there.
    // An item of a circle, or behind one, never has.
    val shownAbove = above.flatMap { it.lines }.map { it.line.item }
    val standing = shownAbove.toMutableSet()
    val candidates = ordering.waiting.filter { ordering.openBlockers(it).isNotEmpty() && ordering.requestBlockers(it).isEmpty() && ordering.blockersElsewhere(it).isEmpty() }
    do {
        val before = standing.size
        for (id in candidates) if (standing.containsAll(ordering.openBlockers(id))) standing += id
    } while (standing.size > before)
    val placed = ordering.waiting.filter { it in standing }
    val queues = above + listOfNotNull(planned(Queue.AFTER_UNBLOCKING, placed) { afterBlockers(it, shownAbove, ordering::openBlockers) })

    val waiting = ordering.waitingGroups(ordering.waiting - placed.toSet()).map { group ->
        InitiativeWaitingGroup(group, group.items.minOf { attach(it).initiative ?: other }.takeIf { it < other })
    }.sortedBy { it.initiative ?: other }
    val waitingShown = waiting.within(queueLimit) { group -> group.group.items.any(::taken) }
    val positive = weights.withIndex().filter { it.value > 0 }
    val total = positive.sumOf { it.value.toLong() }
    return InitiativePlan(
        total = ordering.open.size,
        queueLimit = queueLimit,
        initiatives = initiatives,
        otherWeight = otherWeight,
        // kotlin.math.round sends a half to the even number, as the reference's rounding does.
        shares = positive.map { Share(it.index.takeIf { index -> index < other }, it.value, round(100.0 * it.value / total).toInt()) },
        queues = queues,
        optionalCount = queues.sumOf { it.optionalCount },
        waiting = waitingShown,
        waitingCount = waiting.flatMap { it.group.items }.distinct().size,
        waitingHidden = waiting.size - waitingShown.size,
        anomalies = ordering.anomalies(),
        leftOut = ordering.leftOut.size,
    )
}

/** Whether this initiative covers a theme of [item], or one below (R14). */
private fun Initiative.covers(item: PlanItem, separator: String): Boolean = themes.any { covered ->
    val key = covered.lowercase()
    item.themes.any { theme -> theme.lowercase().let { it == key || it.startsWith(key + separator) } }
}

/**
 * Moves each blocker that stands after a line waiting for it just before that line (work-queues R16): the latest such
 * blocker of the first line that has one, then again from the start, at most once per line of the queue.
 */
private fun blockersFirst(lines: List<InitiativeLine>, blockers: Map<Long, List<Long>>): List<InitiativeLine> {
    val out = lines.toMutableList()
    repeat(out.size) {
        val position = out.withIndex().associate { (index, line) -> line.line.item to index }
        val moved = out.indices.firstOrNull { index ->
            val late = blockers[out[index].line.item].orEmpty().mapNotNull(position::get).filter { it > index }.maxOrNull()
            if (late != null) out.add(index, out.removeAt(late))
            late != null
        }
        if (moved == null) return out
    }
    return out
}

/**
 * The [lines] after unblocking, each with what it [waitsFor] in the order of the list, which starts with the items
 * [above] (work-queues R17): a line that stands before one of its blockers goes just after the last of them.
 */
private fun afterBlockers(lines: List<InitiativeLine>, above: List<Long>, waitsFor: (Long) -> List<Long>): List<InitiativeLine> {
    val place = above.withIndex().associateTo(mutableMapOf()) { (index, id) -> id to index }
    val left = lines.toMutableList()
    return List(lines.size) {
        // One always has all its blockers in place: the lines hold no circle.
        val line = left.removeAt(left.indexOfFirst { place.keys.containsAll(waitsFor(it.line.item)) })
        place[line.line.item] = place.size
        line.copy(blockedBy = waitsFor(line.line.item).sortedBy(place::getValue))
    }
}
