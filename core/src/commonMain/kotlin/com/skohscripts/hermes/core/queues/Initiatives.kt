package com.skohscripts.hermes.core.queues

import kotlinx.serialization.Serializable
import kotlin.math.round

/** An initiative: the [themes] it covers, without the label prefix, and its [weight], 0 or more (work-queues § Business rules). */
@Serializable
data class Initiative(val name: String, val themes: List<String>, val weight: Int)

/** A row of initiatives as a user typed it (work-queues R12). */
data class InitiativeRow(val name: String, val themes: List<String>, val weight: String?)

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

/** The plan shared between initiatives (work-queues R14 to R19). */
data class InitiativePlan(
    val total: Int,
    val initiatives: List<Initiative>,
    val otherWeight: Int,
    val shares: List<Share>,
    val queues: List<InitiativeQueue>,
    val optionalCount: Int,
    val waiting: List<InitiativeWaitingGroup>,
    val waitingCount: Int,
    val waitingHidden: Int,
    val anomalies: List<Anomaly>,
)

/** The initiatives of the [rows] typed, cleaned (work-queues R12); [themePrefix] is the prefix of the theme labels. */
fun normalizeInitiatives(rows: List<InitiativeRow>, themePrefix: String): List<Initiative> = rows.mapNotNull { row ->
    val name = row.name.trim()
    val themes = row.themes.map { typed ->
        val theme = typed.trim()
        if (themePrefix.isNotEmpty() && theme.startsWith(themePrefix, ignoreCase = true)) theme.substring(themePrefix.length).trim() else theme
    }.filter { it.isNotEmpty() }.distinct()
    if (name.isEmpty() || themes.isEmpty()) return@mapNotNull null
    Initiative(name, themes, if (row.weight == null) 1 else row.weight.trim().toIntOrNull()?.coerceAtLeast(0) ?: 1)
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
    dueSoonDays: Int = 30,
): InitiativePlan {
    require(otherWeight >= 0) { "the weight of the other themes must be 0 or more" }
    val ordering = Ordering(items, rules, today, queueLimit, dueSoonDays)
    val other = initiatives.size
    val weights = initiatives.map { it.weight } + otherWeight
    val own = ordering.open.mapValues { (_, item) -> ownInitiative(item, initiatives, themeSeparator) }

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
        val shown = shown(queue, ordered, queueLimit)
        return InitiativeQueue(
            queue = queue,
            lines = shown,
            cut = ordered.drop(shown.size),
            byInitiative = counts.withIndex().filter { it.value > 0 }.map { InitiativeCount(it.index.takeIf { index -> index < other }, it.value) },
            optionalCount = ordered.count { it.optional },
            solvableColumn = rules.solvableState != null && rules.stateQueues[queue].orEmpty().any { it.equals(rules.solvableState, ignoreCase = true) },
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
    val positive = weights.withIndex().filter { it.value > 0 }
    val total = positive.sumOf { it.value.toLong() }
    return InitiativePlan(
        total = ordering.open.size,
        initiatives = initiatives,
        otherWeight = otherWeight,
        // kotlin.math.round sends a half to the even number, as the reference's rounding does.
        shares = positive.map { Share(it.index.takeIf { index -> index < other }, it.value, round(100.0 * it.value / total).toInt()) },
        queues = queues,
        optionalCount = queues.sumOf { it.optionalCount },
        waiting = if (queueLimit > 0) waiting.take(queueLimit) else waiting,
        waitingCount = waiting.flatMap { it.group.items }.distinct().size,
        waitingHidden = if (queueLimit > 0) maxOf(0, waiting.size - queueLimit) else 0,
        anomalies = ordering.anomalies(),
    )
}

/** The rank of the first initiative that covers a theme of [item], or below one; the size of the list for none (R14). */
private fun ownInitiative(item: PlanItem, initiatives: List<Initiative>, separator: String): Int {
    val themes = item.themes.map { it.lowercase() }
    val index = initiatives.indexOfFirst { initiative ->
        initiative.themes.any { covered ->
            val key = covered.lowercase()
            themes.any { it == key || it.startsWith(key + separator) }
        }
    }
    return if (index < 0) initiatives.size else index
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
