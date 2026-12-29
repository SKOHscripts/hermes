package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.cycleMembers
import com.skohscripts.hermes.core.guards.fold
import com.skohscripts.hermes.core.product.compared
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.queues.epochDay
import kotlin.math.abs

/** The days between the creations of two work items that are the same work, at most (product R21). */
private const val SAME_WORK_DAYS = 30

/** A title that more work items of one tracker bear is a habit, not a work (insights § The kinds). */
private const val SAME_TITLE_AT_MOST = 5

/**
 * The facts that the [items] of the whole product hold on [today], `YYYY-MM-DD` (insights § The kinds): those of the [kinds]
 * asked, the heaviest first, then by kind, by tracker and by number, as [items] come (R5). A K1 holds [holdsAtLeast]
 * open work items or more.
 */
fun facts(items: List<InsightItem>, today: String, holdsAtLeast: Int = 3, kinds: Set<InsightKind> = InsightKind.entries.toSet()): List<Insight> {
    val links = Links(items)
    val holders = if (InsightKind.K1 in kinds) links.holders(holdsAtLeast) else emptyList()
    val contradictions = if (InsightKind.K2 in kinds) links.contradictions(holders.map { it.about.single().ref }.toSet()) else emptyList()
    val twins = if (InsightKind.K3 in kinds) doneElsewhere(items, today) else emptyList()
    val place = items.withIndex().associate { (index, one) -> one.ref to index }
    return (holders + contradictions + twins).sortedWith(compareByDescending<Insight> { it.figure }.thenBy { it.fact }.thenBy { place.getValue(it.about.first().ref) })
}

/** What waits for what among the [items] of the product (dependencies R6, R7). */
private class Links(items: List<InsightItem>) {
    private val read = items.associateBy { it.ref }
    private val todo = items.filter { !it.lifted }

    /** What each work item to do still waits for, a blocker that was not read included. */
    private val waitsFor = todo.associate { one -> one.ref to one.blockers.filter { it != one.ref && read[it]?.lifted != true }.distinct() }

    /** The work items to do that declare each blocker, lifted or not. */
    private val declaring = buildMap<ItemRef, MutableList<InsightItem>> {
        for (one in todo) for (blocker in one.blockers.distinct()) if (blocker != one.ref) getOrPut(blocker) { mutableListOf() } += one
    }

    /** K1: the work items that can be taken and hold [atLeast] others or more, directly or by a chain. */
    fun holders(atLeast: Int): List<Insight> =
        todo.filter { !it.inProgress && !it.requests && !it.blocked && waitsFor.getValue(it.ref).isEmpty() }.mapNotNull { one ->
            val held = heldBy(one.ref)
            if (held.size < atLeast) return@mapNotNull null
            Insight(Fact.HOLDS, listOf(one), held, freed = declaring.getValue(one.ref).count { waitsFor.getValue(it.ref).size == 1 && !it.requests && it.postponed == null })
        }

    /** Those that wait for [blocker], the nearest first, each once. */
    private fun heldBy(blocker: ItemRef): List<InsightItem> {
        val held = LinkedHashMap<ItemRef, InsightItem>()
        val next = ArrayDeque(listOf(blocker))
        while (next.isNotEmpty()) for (one in declaring[next.removeFirst()].orEmpty()) if (held.put(one.ref, one) == null) next += one.ref
        return held.values.toList()
    }

    /** K2: what the plan says against its links. That a blocker is postponed is said by the K1 of the [holders] (R6). */
    fun contradictions(holders: Set<ItemRef>): List<Insight> = declaring.flatMap { (ref, waiting) ->
        val blocker = read[ref] ?: return@flatMap emptyList()
        fun fact(fact: Fact, concerned: List<InsightItem>) = listOfNotNull(Insight(fact, listOf(blocker), concerned).takeIf { concerned.isNotEmpty() })
        val due = epochDay(blocker.item.milestoneDueDate)
        when {
            blocker.lifted -> fact(Fact.BLOCKER_NOT_DONE, waiting.filter { blocker.item.notDelivered })
            else -> fact(Fact.RELEASE_ENDS_BEFORE, waiting.filter { one -> due != null && epochDay(one.item.milestoneDueDate)?.let { it < due } == true }) +
                fact(Fact.BLOCKER_POSTPONED, waiting.filter { blocker.postponed != null && it.postponed == null && ref !in holders })
        }
    } + circles()

    /** The work items that wait for each other, each circle once, those that only wait behind it left out. */
    private fun circles(): List<Insight> {
        val members = cycleMembers(waitsFor.flatMap { (ref, blockers) -> blockers.map { ref to it } })
        val said = HashSet<ItemRef>()
        return todo.filter { it.ref in members }.mapNotNull { one ->
            if (one.ref in said) return@mapNotNull null
            val behind = blockersBehind(one.ref)
            val circle = todo.filter { it.ref in behind && it.ref in members && one.ref in blockersBehind(it.ref) }
            said += circle.map { it.ref }
            Insight(Fact.CIRCLE, circle)
        }
    }

    /** Every blocker that [ref] waits for, directly or by a chain. */
    private fun blockersBehind(ref: ItemRef): Set<ItemRef> {
        val seen = HashSet<ItemRef>()
        val next = ArrayDeque(listOf(ref))
        while (next.isNotEmpty()) for (blocker in waitsFor[next.removeFirst()].orEmpty()) if (seen.add(blocker)) next += blocker
        return seen
    }
}

/** K3: the open work items whose title is that of a work done in another tracker, one insight by title. */
// shortcut: only the same title is the same work; the closeness of two texts comes with product R21 (#258).
private fun doneElsewhere(items: List<InsightItem>, today: String): List<Insight> {
    val day = requireNotNull(epochDay(today)) { "today must be a day, YYYY-MM-DD" }
    return items.groupBy { titleKey(it.item.title) }.mapNotNull { (key, same) ->
        val trackers = same.groupingBy { it.ref.tracker }.eachCount()
        if (key == null || trackers.size < 2 || trackers.values.any { it > SAME_TITLE_AT_MOST }) return@mapNotNull null
        val done = same.filter { it.item.state == WorkItemState.CLOSED && !it.item.notDelivered && (epochDay(it.item.closedAt) ?: day) < day }
        val open = same.filter { one -> !one.lifted && done.any { sameWork(one, it) } }
        if (open.isEmpty()) null else Insight(Fact.DONE_ELSEWHERE, open, done.filter { one -> open.any { sameWork(it, one) } })
    }
}

/** What is compared of a [title]: without case, accents, spaces or hyphens (product R16); `null` for one of a single word. */
private fun titleKey(title: String): String? {
    val folded = fold(title)
    return if (folded.none { it.isWhitespace() }) null else compared(title)
}

/** Whether two work items of the same title are the same work: in two trackers, created close to each other, and not one that was moved (product R11, R21). */
private fun sameWork(a: InsightItem, b: InsightItem): Boolean {
    val created = epochDay(a.item.createdAt) ?: return false
    val other = epochDay(b.item.createdAt) ?: return false
    val moved = a.item.description == b.item.description && a.item.createdAt?.take(SECOND) == b.item.createdAt?.take(SECOND)
    return a.ref.tracker != b.ref.tracker && abs(created - other) <= SAME_WORK_DAYS && !moved
}

/** The length of a time to the second, `2026-12-27T10:00:00`. */
private const val SECOND = 19
