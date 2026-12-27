package com.skohscripts.hermes.core.queues

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class WorkQueuesBudgetTest {
    /** work-queues R15: 2,000 open items, a tenth of them blockers of another and a tenth after unblocking, are shared between three initiatives in under 2 s. */
    @Test
    fun plansTwoThousandItemsInTime() {
        val themes = listOf("core", "reports", "ops", "misc")
        val items = (1L..2000L).map { id ->
            PlanItem(
                id = id,
                workflowState = "analysis",
                blocked = id % 10 == 5L,
                priority = (id % 4).toInt() + 1,
                themes = listOf(themes[(id % 4).toInt()]),
                blockedBy = if ((id % 10 == 1L && id > 1) || id % 10 == 5L) listOf(id - 1) else emptyList(),
                createdAt = "2026-01-05T09:00:00Z",
            )
        }
        val rules = QueueRules(stateQueues = mapOf(Queue.TO_SPECIFY to listOf("analysis")))
        val initiatives = listOf(Initiative("A", listOf("core"), 3), Initiative("B", listOf("reports"), 2), Initiative("C", listOf("ops"), 1))
        val (plan, time) = measureTimedValue { initiativePlan(items, rules, initiatives, "2026-03-18", ":", queueLimit = 0) }
        assertEquals(listOf(Queue.TO_SPECIFY to 1800, Queue.AFTER_UNBLOCKING to 200), plan.queues.map { it.queue to it.lines.size })
        assertTrue(time < 2.seconds, "planned in $time")
    }
}
