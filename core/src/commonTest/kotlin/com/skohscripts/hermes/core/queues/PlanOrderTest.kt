package com.skohscripts.hermes.core.queues

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TODAY = "2026-03-18"

private val rules = QueueRules(
    stateQueues = mapOf(
        Queue.CONTROL_AND_MONITORING to listOf("review", "monitoring"),
        Queue.DEVELOPMENT to listOf("doing"),
        Queue.NEXT_TO_START to listOf("ready"),
        Queue.TO_SPECIFY to listOf("analysis"),
    ),
    acceptanceValues = mapOf(Queue.ACCEPTANCE_VALIDATED to "validated"),
    nearFinalStates = listOf("review", "merged"),
)

private fun item(id: Long, state: String?, assignee: String? = null) = PlanItem(id, workflowState = state, priority = 2, assignees = listOfNotNull(assignee))

/** An item of the blocked state that waits for [blockers] and [requests]. */
private fun held(id: Long, vararg blockers: Long, requests: List<Long> = emptyList(), priority: Int = 2, importance: Importance? = null, theme: String? = null) = PlanItem(
    id, blocked = true, priority = priority, importance = importance, themes = listOfNotNull(theme), blockedBy = blockers.toList(), requestBlockers = requests,
)

private fun plan(items: List<PlanItem>, limit: Int = 0, rules: QueueRules = com.skohscripts.hermes.core.queues.rules, initiatives: List<Initiative> = emptyList()) =
    initiativePlan(items, rules, initiatives, TODAY, ":", queueLimit = limit)

private fun InitiativePlan.order(queue: Queue): List<Long> = queues.firstOrNull { it.queue == queue }?.lines.orEmpty().map { it.line.item }

private fun InitiativePlan.groups(): List<WaitingGroup> = waiting.map { it.group }

class PlanOrderTest {
    /** plan-order R1, R2: a near-final item is in the first queue and in no other one, whatever queue its state feeds; an acceptance value comes before, and the assignee that its queue expected is still missing. */
    @Test
    fun putsWhatIsAlmostFinishedFirst() {
        val items = listOf(
            item(1, "doing", "ana"),
            item(2, "Review"),
            item(3, "merged"),
            item(4, "review", "ana"),
            item(5, "review").copy(acceptance = "validated"),
            item(6, "monitoring", "ana"),
            item(7, "review").copy(blocked = true, blockedBy = listOf(1)),
        )
        val plan = plan(items, limit = 1)
        assertEquals(
            listOf(Queue.ALMOST_FINISHED, Queue.ACCEPTANCE_VALIDATED, Queue.CONTROL_AND_MONITORING, Queue.DEVELOPMENT, Queue.AFTER_UNBLOCKING),
            plan.queues.map { it.queue },
        )
        // A queue in progress: the limit of one line does not cut it.
        assertEquals(listOf<Long>(2, 3, 4), plan.order(Queue.ALMOST_FINISHED))
        assertEquals(listOf<Long>(5), plan.order(Queue.ACCEPTANCE_VALIDATED))
        assertEquals(listOf<Long>(6), plan.order(Queue.CONTROL_AND_MONITORING))
        // "review" feeds a queue that expects an assignee, "merged" feeds none.
        assertEquals(listOf<Long>(2), plan.anomalies.single { it.kind == AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE }.items)

        // The queue follows the states of the profile, and is not given without one.
        val other = plan(items, rules = rules.copy(nearFinalStates = listOf("doing")))
        assertEquals(listOf<Long>(1), other.order(Queue.ALMOST_FINISHED))
        assertEquals(listOf<Long>(2, 4, 6), other.order(Queue.CONTROL_AND_MONITORING))
        assertEquals(listOf<Long>(3), other.order(Queue.OTHER_STATES))
        assertTrue(plan(items, rules = rules.copy(nearFinalStates = emptyList())).queues.none { it.queue == Queue.ALMOST_FINISHED })
    }

    /** plan-order R3, R5: an item that waits for work items above it only is listed once, last, under the last of its blockers, chains included. */
    @Test
    fun listsWhatBecomesPossible() {
        // A blocker, a chain, several blockers: #33 waits for a line of a queue above and for the two others.
        val chain = plan(listOf(item(12, "doing"), item(13, "ready"), held(33, 31, 13, 12), held(31, 30), held(30, 12)))
        assertEquals(listOf(Queue.DEVELOPMENT, Queue.NEXT_TO_START, Queue.AFTER_UNBLOCKING), chain.queues.map { it.queue })
        assertEquals(listOf<Long>(13), chain.order(Queue.NEXT_TO_START))
        assertEquals(listOf<Long>(30, 31, 33), chain.order(Queue.AFTER_UNBLOCKING))
        // What each line waits for, in the order of the list.
        assertEquals(listOf(listOf<Long>(12), listOf<Long>(30), listOf<Long>(12, 13, 31)), chain.queues.last().lines.map { it.blockedBy })
        assertEquals(emptyList(), chain.waiting)
        assertEquals(0, chain.waitingCount)

        // Shared by weight, #13 and #14 come before #12 that both wait for: they go under it, in their order.
        val shared = plan(
            listOf(
                item(1, "doing"), held(10, 1, priority = 1, theme = "core"), held(11, 1, priority = 1, theme = "core"), held(12, 1, priority = 3, theme = "core"),
                held(13, 12, priority = 3, theme = "reports"), held(14, 12, priority = 3, theme = "reports"),
            ),
            initiatives = listOf(Initiative("Platform", listOf("core"), 1), Initiative("Reporting", listOf("reports"), 3)),
        )
        assertEquals(listOf<Long>(10, 11, 12, 13, 14), shared.order(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf(InitiativeCount(0, 3), InitiativeCount(1, 2)), shared.queues.last().byInitiative)

        // The optional items come last, except the one that unblocks a must-have item.
        val optional = plan(
            listOf(
                item(1, "doing"), held(60, 1, importance = Importance.OPTIONAL), held(61, 63, importance = Importance.MUST_HAVE), held(62, 1),
                held(63, 1, importance = Importance.OPTIONAL),
            ),
        )
        assertEquals(listOf<Long>(63, 61, 62, 60), optional.order(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf(false, false, false, true), optional.queues.last().lines.map { it.optional })
    }

    /** plan-order R3, R4, R5, R6: on 1,000 plans drawn at random, with every limit from 0 to 10, a line stands under all that it waits for, and an item waits only when something keeps it. */
    @Test
    fun readsFromTopToBottom() {
        val states = listOf("review", "doing", "ready", "ready", "analysis", "custom", null)
        val initiatives = listOf(Initiative("Platform", listOf("core"), 2), Initiative("Reporting", listOf("reports"), 1))
        var placed = 0
        var hidden = 0
        var circles = 0
        for (seed in 1..1000) {
            val random = Random(seed)
            val size = random.nextLong(5, 20)
            val items = (1..size).map { id ->
                PlanItem(
                    id, open = random.nextInt(10) > 0, workflowState = states.random(random), blocked = random.nextInt(10) < 4, priority = random.nextInt(1, 4),
                    importance = listOf(null, null, Importance.MUST_HAVE, Importance.OPTIONAL).random(random), themes = listOf(listOf("core", "reports", "misc").random(random)),
                    // Any item, itself and one that is not read included.
                    blockedBy = List(random.nextInt(3)) { random.nextLong(1, size + 2) }.distinct(), requestBlockers = if (random.nextInt(10) == 0) listOf(101) else emptyList(),
                )
            }
            val read = items.associateBy { it.id }
            // Read again from the items, not from the plan: open and not near-final, or not read.
            fun waitsFor(item: PlanItem) = item.blockedBy.filter { it != item.id && (read[it]?.let { blocker -> blocker.open && blocker.workflowState != "review" } ?: true) }
            val blocked = items.filter { it.open && it.blocked }
            for (limit in 0..10) {
                val case = "seed $seed, limit $limit"
                val plan = plan(items, limit, initiatives = initiatives)
                val after = plan.queues.firstOrNull { it.queue == Queue.AFTER_UNBLOCKING }
                val place = plan.queues.flatMap { it.lines }.withIndex().associate { (index, line) -> line.line.item to index }
                for (line in after?.lines.orEmpty()) {
                    val item = read.getValue(line.line.item)
                    val blockers = waitsFor(item)
                    assertTrue(item.blocked && item.requestBlockers.isEmpty() && blockers.isNotEmpty(), "$case: #${item.id} has no place there")
                    assertTrue(blockers.all { (place[it] ?: Int.MAX_VALUE) < place.getValue(item.id) }, "$case: #${item.id} stands above one of $blockers, or without it")
                    assertEquals(blockers.sortedBy { place.getValue(it) }, line.blockedBy, case)
                }
                // Every open item once: on a line, shown or cut, in the waiting list, or among the inconsistencies when nothing says what it waits for.
                val lines = plan.queues.flatMap { it.lines + it.cut }.map { it.line.item }
                val afterLines = after?.let { it.lines + it.cut }.orEmpty().map { it.line.item }
                assertEquals(lines.toSet().size, lines.size, case)
                assertEquals(afterLines.toSet(), lines.filter { read.getValue(it).blocked }.toSet(), "$case: an item of the blocked state in another queue")
                assertEquals(plan.total, lines.size + plan.waitingCount + blocked.count { waitsFor(it).isEmpty() && it.requestBlockers.isEmpty() }, case)
                // What stays waiting is kept by a request or by an item that is on no line.
                for (item in blocked.filter { it.id !in afterLines && it.requestBlockers.isEmpty() && waitsFor(it).isNotEmpty() }) {
                    assertTrue(waitsFor(item).any { it !in place && it !in afterLines }, "$case: nothing keeps #${item.id} waiting")
                }
                placed += after?.lines.orEmpty().size
                hidden += plan.waiting.count { it.group.blocker in lines && it.group.blocker !in place }
                circles += plan.waiting.count { it.group.kind == WaitingKind.CIRCLE }
            }
        }
        // The draw reaches what it is there for.
        assertTrue(minOf(placed, hidden, circles) > 100, "$placed lines placed, $hidden blockers hidden, $circles circles")
    }

    /** plan-order R4, R5: an item whose blocker the limit hides is in the waiting list, under it, with the chain behind; without a limit it is in its place, and the limit cuts the queue by its end. */
    @Test
    fun sendsToWaitingWhatALimitHides() {
        val items = listOf(
            item(1, "ready"), item(2, "ready"), item(3, "ready").copy(priority = 3), held(30, 3, priority = 3), held(31, 30, priority = 3),
            held(32, 1), held(33, 2), held(34, 33),
        )
        val cut = plan(items, limit = 2)
        assertEquals(listOf<Long>(3), cut.queues.first().cut.map { it.line.item })
        assertEquals(listOf(WaitingGroup(WaitingKind.WORK_ITEM, 3, listOf(30)), WaitingGroup(WaitingKind.WORK_ITEM, 30, listOf(31))), cut.groups())
        assertEquals(2, cut.waitingCount)
        // The last line of the queue is cut with nothing sent to the waiting list: its blocker is just above.
        assertEquals(listOf<Long>(33, 32), cut.order(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf<Long>(34), cut.queues.last().cut.map { it.line.item })
        assertEquals(3, cut.queues.last().count)

        val whole = plan(items)
        assertEquals(listOf<Long>(33, 32, 34, 30, 31), whole.order(Queue.AFTER_UNBLOCKING))
        assertEquals(emptyList(), whole.waiting)
    }

    /** plan-order R6, R7: what waits for a request, for an item not read or for a waiting one stays waiting, under each; a circle is one group, from its lowest number. */
    @Test
    fun namesACircle() {
        // The example of the specification.
        val example = plan(listOf(item(12, "doing"), held(30, 12), held(31, 30), held(40, requests = listOf(4021)), held(50, 51), held(51, 50)), limit = 10)
        assertEquals(listOf<Long>(30, 31), example.order(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf(WaitingGroup(WaitingKind.CIRCLE, 50, listOf(50, 51)), WaitingGroup(WaitingKind.REQUEST, 4021, listOf(40))), example.groups())
        assertEquals(3, example.waitingCount)

        // Each keeps the group of all it waits for: #20 also has a line above, #21 is not read, #22 waits for a waiting one.
        val kept = plan(listOf(item(1, "doing"), held(20, 1, requests = listOf(101)), held(21, 77), held(22, 21), held(23), held(24, 23)))
        assertEquals(emptyList(), kept.order(Queue.AFTER_UNBLOCKING))
        assertEquals(
            listOf(
                WaitingGroup(WaitingKind.WORK_ITEM, 77, listOf(21)), WaitingGroup(WaitingKind.WORK_ITEM, 1, listOf(20)), WaitingGroup(WaitingKind.WORK_ITEM, 21, listOf(22)),
                WaitingGroup(WaitingKind.WORK_ITEM, 23, listOf(24)), WaitingGroup(WaitingKind.REQUEST, 101, listOf(20)),
            ).toSet(),
            kept.groups().toSet(),
        )
        assertEquals(listOf<Long>(23), kept.anomalies.single { it.kind == AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER }.items)

        // A circle of three follows its links; #9 waits behind it, and #8 also waits for a request.
        val three = plan(listOf(held(8, 5, requests = listOf(101)), held(5, 6), held(6, 8), held(9, 6)))
        assertEquals(
            setOf(
                WaitingGroup(WaitingKind.CIRCLE, 5, listOf(5, 6, 8)), WaitingGroup(WaitingKind.REQUEST, 101, listOf(8)), WaitingGroup(WaitingKind.WORK_ITEM, 6, listOf(9)),
            ),
            three.groups().toSet(),
        )
        // Two circles apart are two groups, even when one waits for the other; two that share #1 are one.
        val apart = plan(listOf(held(1, 2, 3), held(2, 1), held(3, 4), held(4, 3)))
        assertEquals(
            setOf(WaitingGroup(WaitingKind.CIRCLE, 1, listOf(1, 2)), WaitingGroup(WaitingKind.CIRCLE, 3, listOf(3, 4)), WaitingGroup(WaitingKind.WORK_ITEM, 3, listOf(1))),
            apart.groups().toSet(),
        )
        assertEquals(setOf<Long>(1, 2, 3), plan(listOf(held(1, 2, 3), held(2, 1), held(3, 1))).groups().single().items.toSet())
        // A loop through an item outside the blocked state is no circle: that item has its line, and the others come after it.
        val loop = plan(listOf(held(70, 71), item(71, "ready").copy(blockedBy = listOf(72)), held(72, 70)))
        assertEquals(listOf<Long>(70, 72), loop.order(Queue.AFTER_UNBLOCKING))
        assertEquals(emptyList(), loop.waiting)
    }
}
