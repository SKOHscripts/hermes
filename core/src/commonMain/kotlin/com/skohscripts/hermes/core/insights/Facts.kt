package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.cycleMembers
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.queues.epochDay

/**
 * The facts that the [items] of the whole product hold on [today], `YYYY-MM-DD` (insights § The kinds): those of the [kinds]
 * asked, the heaviest first, then by kind, by tracker and by number, as [items] come (R5). A K1 holds [holdsAtLeast]
 * open work items or more, and a K3 reads the work items that are the [same] work (product R21). Of a tracker that is only
 * followed, they say what concerns the work items of the others (R15).
 */
fun facts(items: List<InsightItem>, today: String, holdsAtLeast: Int = 3, kinds: Set<InsightKind> = InsightKind.entries.toSet(), same: List<Set<ItemRef>> = emptyList()): List<Insight> {
    val links = Links(items)
    val holders = if (InsightKind.K1 in kinds) links.holders(holdsAtLeast) else emptyList()
    val contradictions = if (InsightKind.K2 in kinds) links.contradictions(holders.map { it.about.single().ref }.toSet()) else emptyList()
    val twins = if (InsightKind.K3 in kinds) doneElsewhere(items, same, today) else emptyList()
    val place = items.withIndex().associate { (index, one) -> one.ref to index }
    return byWeight((holders + contradictions + twins).sortedBy { place.getValue(it.about.first().ref) })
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
            // What a followed work item holds in its own tracker is the affair of those who work there.
            fun counts(waiting: InsightItem) = !one.followed || !waiting.followed
            val held = heldBy(one.ref).filter(::counts)
            if (held.size < atLeast) return@mapNotNull null
            Insight(Fact.HOLDS, listOf(one), held, freed = declaring.getValue(one.ref).count { counts(it) && waitsFor.getValue(it.ref).size == 1 && !it.requests && it.postponed == null })
        }

    /** Those that wait for [blocker], the nearest first, each once. */
    private fun heldBy(blocker: ItemRef): List<InsightItem> {
        val held = LinkedHashMap<ItemRef, InsightItem>()
        val next = ArrayDeque(listOf(blocker))
        while (next.isNotEmpty()) for (one in declaring[next.removeFirst()].orEmpty()) if (held.put(one.ref, one) == null) next += one.ref
        return held.values.toList()
    }

    /** K2: what the plan says against its links. That a blocker is postponed is said by the K1 of the [holders] (R6). */
    fun contradictions(holders: Set<ItemRef>): List<Insight> = declaring.flatMap { (ref, all) ->
        val blocker = read[ref] ?: return@flatMap emptyList()
        val waiting = all.filterNot { it.followed }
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
            Insight(Fact.CIRCLE, circle).takeUnless { circle.all { it.followed } }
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

/** K3: the open work items that are the [same] work as one done in another tracker, one insight by work. */
private fun doneElsewhere(items: List<InsightItem>, same: List<Set<ItemRef>>, today: String): List<Insight> {
    val day = requireNotNull(epochDay(today)) { "today must be a day, YYYY-MM-DD" }
    return same.mapNotNull { work ->
        val those = items.filter { it.ref in work }
        val done = those.filter { it.item.state == WorkItemState.CLOSED && !it.item.notDelivered && (epochDay(it.item.closedAt) ?: day) < day }
        val open = those.filter { one -> !one.lifted && !one.followed && done.any { it.ref.tracker != one.ref.tracker } }
        if (open.isEmpty()) null else Insight(Fact.DONE_ELSEWHERE, open, done.filter { one -> open.any { it.ref.tracker != one.ref.tracker } })
    }
}
