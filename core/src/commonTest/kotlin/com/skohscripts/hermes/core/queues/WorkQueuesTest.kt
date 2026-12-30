package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.onCommonScale
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.NEXT_TO_START
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.themes.ThemeRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val TODAY = "2026-03-18"

private val rules = QueueRules(
    stateQueues = mapOf(
        Queue.INTEGRATED to listOf("delivered", "released"),
        Queue.TO_INTEGRATE to listOf("integration", "to-integrate"),
        Queue.CONTROL_AND_MONITORING to listOf("review"),
        Queue.DEVELOPMENT to listOf("doing"),
        Queue.NEXT_TO_START to listOf("ready", "solvable"),
        Queue.TO_SPECIFY to listOf("analysis"),
        Queue.TO_DRAFT_REQUIREMENTS to listOf("requirements"),
    ),
    acceptanceValues = mapOf(
        Queue.ACCEPTANCE_VALIDATED to "validated",
        Queue.ACCEPTANCE_IN_PROGRESS to "in progress",
        Queue.ACCEPTANCE_TO_ASSIGN to "to assign",
    ),
    nearFinalStates = listOf("integration", "delivered"),
    solvableState = "solvable",
)

/** An open item to specify, of priority 2, created on 2026-01-05, unless said. */
private fun item(
    id: Long,
    state: String? = "analysis",
    priority: Int? = 2,
    open: Boolean = true,
    blocked: Boolean = false,
    acceptance: String? = null,
    importance: Importance? = null,
    themes: List<String> = emptyList(),
    blockedBy: List<Long> = emptyList(),
    requests: List<Long> = emptyList(),
    assignees: List<String> = emptyList(),
    due: String? = null,
    created: String? = "2026-01-05T09:00:00Z",
    since: String? = null,
) = PlanItem(id, open, state, blocked, acceptance, priority, importance, themes, blockedBy, requests, assignees, due, created, since)

private fun plan(items: List<PlanItem>, limit: Int = 0, dueSoon: Int = 30) = workQueues(items, rules, TODAY, limit, dueSoon)

private fun QueuePlan.order(queue: Queue): List<Long> = queues.single { it.queue == queue }.lines.map { it.item }

private fun QueuePlan.line(id: Long): QueueLine = queues.flatMap { it.lines }.single { it.item == id }

private val platformAndReporting = listOf(Initiative("Platform", listOf("core"), 2), Initiative("Reporting", listOf("reports"), 1))

private fun shared(items: List<PlanItem>, initiatives: List<Initiative> = platformAndReporting, otherWeight: Int = 1, limit: Int = 0) =
    initiativePlan(items, rules, initiatives, TODAY, ":", otherWeight, limit)

private fun InitiativePlan.order(queue: Queue): List<Long> = queues.single { it.queue == queue }.lines.map { it.line.item }

private fun InitiativePlan.line(id: Long): InitiativeLine = queues.flatMap { it.lines }.single { it.line.item == id }

class WorkQueuesTest {
    /** work-queues R1: closed items are in no queue, group or inconsistency, and the total counts the open items. */
    @Test
    fun plansOpenItemsOnly() {
        val plan = plan(
            listOf(
                item(1),
                item(2, open = false),
                item(3, open = false, blocked = true, requests = listOf(101)),
                item(4, open = false, state = null, priority = null),
            ),
        )
        assertEquals(1, plan.total)
        assertEquals(listOf(PlannedQueue(Queue.TO_SPECIFY, listOf(plan.line(1)), 1, 0)), plan.queues)
        assertEquals(emptyList(), plan.waiting)
        assertEquals(0, plan.waitingCount)
        assertEquals(emptyList(), plan.anomalies)
        assertEquals(QueuePlan(0, emptyList(), emptyList(), 0, 0, emptyList()), plan(emptyList()))
    }

    /** work-queues R2: the blocked state first, then the acceptance value, then the workflow state, each compared in any case. */
    @Test
    fun decidesTheStepOfAnItem() {
        assertNull(planStep(item(1, state = "doing", blocked = true, acceptance = "validated"), rules))
        assertEquals(Queue.ACCEPTANCE_VALIDATED, planStep(item(1, acceptance = "Validated"), rules))
        assertEquals(Queue.ACCEPTANCE_IN_PROGRESS, planStep(item(1, state = "doing", acceptance = "IN PROGRESS"), rules))
        assertEquals(Queue.ACCEPTANCE_TO_ASSIGN, planStep(item(1, state = null, acceptance = "to assign"), rules))
        assertEquals(Queue.ACCEPTANCE_TO_LAUNCH, planStep(item(1, acceptance = "pending"), rules))
        assertEquals(Queue.ACCEPTANCE_TO_LAUNCH, planStep(item(1, acceptance = ""), rules))
        assertEquals(Queue.DEVELOPMENT, planStep(item(1, state = "DOING"), rules))
        assertEquals(Queue.NEXT_TO_START, planStep(item(1, state = "Solvable"), rules))
        assertEquals(Queue.OTHER_STATES, planStep(item(1, state = "custom"), rules))
        assertEquals(Queue.TO_QUALIFY, planStep(item(1, state = null), rules))
        // A state under two queues goes to the first one of the order.
        val twice = QueueRules(stateQueues = mapOf(Queue.TO_SPECIFY to listOf("x"), Queue.DEVELOPMENT to listOf("x")))
        assertEquals(Queue.DEVELOPMENT, planStep(item(1, state = "x"), twice))
        // A profile that names no acceptance prefix gives no acceptance value.
        val read = planItems(listOf(workItem(1, labels = listOf("acceptance::validated", "state::doing"))), settings.dependencies!!, settings.workQueues!!.copy(acceptance = null), LINK, REQUEST_LINK)
        assertNull(read.single().acceptance)
    }

    /** product R14: with the key `workQueues.withoutState` of a tracker, an open item without state is next to start and is no inconsistency; its blocked state, its acceptance value and its workflow state still come first. */
    @Test
    fun takesAnItemWithoutStateForAReadyOne() {
        val ready = queueRules(settings.dependencies!!, settings.workQueues!!.copy(withoutState = NEXT_TO_START))
        val states = listOf(null, "state::doing").map { state -> planStep(item(1, state = state), ready) }
        assertEquals(listOf<Queue?>(Queue.NEXT_TO_START, Queue.DEVELOPMENT), states)
        assertNull(planStep(item(1, state = null, blocked = true), ready))
        assertEquals(Queue.ACCEPTANCE_TO_LAUNCH, planStep(item(1, state = null, acceptance = "pending"), ready))
        fun unstated(rules: QueueRules) = workQueues(listOf(item(1, state = null)), rules, TODAY, 0, 30).let { plan -> plan.queues.map { it.queue } to plan.anomalies.map { it.kind } }
        assertEquals(listOf(Queue.NEXT_TO_START) to emptyList(), unstated(ready))
        assertEquals(listOf(Queue.TO_QUALIFY) to listOf(AnomalyKind.NO_STATE), unstated(queueRules(settings.dependencies!!, settings.workQueues!!)))
    }

    /** work-queues R42: an open item with a label left out is on no line of the plan, which counts it, and stays in the graph: what waits for it still does, and what it waits for keeps its place. */
    @Test
    fun leavesOutTheLabelsOfTheProfile() {
        val queues = settings.workQueues!!.copy(leftOut = listOf("Epic", "umbrella"))
        fun read(vararg labels: String) = planItems(listOf(workItem(1, labels = labels.toList())), settings.dependencies!!, queues, LINK, REQUEST_LINK).single().leftOut
        assertEquals(listOf(listOf("epic", "umbrella"), emptyList()), listOf(read("epic", "state::doing", "umbrella"), read("epics", "state::doing")))

        val epic = listOf("epic")
        val items = listOf(
            // It waits for 2, which takes its urgency, and holds 3, which waits for nothing else.
            item(1, priority = 1, blockedBy = listOf(2)).copy(leftOut = epic, release = "1.0", releaseDue = "2026-04-15"),
            item(2, priority = 4).copy(release = "1.0", releaseDue = "2026-04-15"),
            item(3, blocked = true, blockedBy = listOf(1)),
            item(4, priority = 3),
            // Blocked, without assignee, state nor priority: in no group and no inconsistency.
            item(5, state = "doing", blocked = true, requests = listOf(101)).copy(leftOut = epic),
            item(6, state = null, priority = null).copy(leftOut = epic),
            item(7, open = false).copy(leftOut = epic),
        )
        val plan = shared(items, initiatives = emptyList())
        assertEquals(listOf(Queue.TO_SPECIFY), plan.queues.map { it.queue })
        assertEquals(listOf(2L, 4L), plan.order(Queue.TO_SPECIFY))
        assertEquals(1L to listOf(1L), plan.line(2).line.let { it.inheritsFrom to it.unblocks })
        assertEquals(listOf(WaitingGroup(WaitingKind.WORK_ITEM, 1, listOf(3))), plan.waiting.map { it.group })
        assertEquals(listOf(6, 3, 1), listOf(plan.total, plan.leftOut, plan.waitingCount))
        assertEquals(plan.total, plan.queues.sumOf { it.count } + plan.waitingCount + plan.leftOut)
        assertEquals(listOf(AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE to listOf(1L)), shared(items.map { it.copy(leftOut = emptyList()) }).anomalies.map { it.kind to it.items }.filter { 1L in it.second })
        assertEquals(emptyList(), plan.anomalies)
        // The plan by step says the same, and the view by release has neither the items nor their load.
        val steps = plan(items)
        assertEquals(listOf(2L, 4L) to 1, steps.order(Queue.TO_SPECIFY) to steps.waitingCount)
        val releases = releasePlan(items, ThemeRules(":", listOf("analysis", "doing"), emptyList(), null), 1.0, TODAY)
        assertEquals(3, releases.total)
        assertEquals(setOf(2L, 3L, 4L), releases.releases.flatMap { it.groups }.flatMap { it.items }.toSet())
        assertEquals(1 to 1, releases.releases.single { it.release == "1.0" }.let { it.count to it.remaining })
        assertEquals(listOf(1L), releases.openBlockers[3])
    }

    /** work-queues R43: what a person took from a tracker goes by the words of its profile, is ready to start without any of its states, and waits for what is still open there; the rest of that tracker is not in the list, whose shares and limit stay. */
    @Test
    fun plansWhatWasTakenFromATracker() {
        fun waitsFor(vararg numbers: Int) = "## Blocked by\n\n| Blocker | Source | Version | Status | Blocking |\n|---|---|---|---|---|\n" + numbers.joinToString("\n") { "| #$it | Tracker | - | open | **blocking** |" }
        val epic = settings.workQueues!!.copy(leftOut = listOf("epic"))
        val cached = listOf(
            workItem(1, labels = listOf("state::doing", "priority::1", "epic"), description = waitsFor(6, 7)),
            workItem(2, labels = listOf("other team")),
            workItem(3, labels = listOf("state::blocked"), description = waitsFor(5, 6)),
            workItem(4, labels = listOf("state::blocked")),
            workItem(5, labels = listOf("priority::1"), description = waitsFor(2)),
            workItem(6, state = WorkItemState.CLOSED),
            workItem(7, labels = listOf("state::review")),
            workItem(8, state = WorkItemState.CLOSED),
        )
        val taken = takenItems(cached, setOf(1, 2, 3, 4, 8, 99), settings.dependencies!!, epic, LINK, REQUEST_LINK)
        assertEquals(listOf<Pair<Long, List<Long>>>(1L to emptyList(), 2L to emptyList(), 3L to listOf(5), 4L to emptyList()), taken.map { it.id to it.blockedBy })
        assertEquals(emptyList(), taken.flatMap { it.leftOut })

        val rules = queueRules(settings.dependencies, epic)
        assertEquals(Queue.TO_QUALIFY, planStep(taken[1], rules))
        val alone = initiativePlan(taken, rules.ofTaken(), emptyList(), TODAY, ":", otherWeight = 0, queueLimit = 0)
        assertEquals(listOf(Queue.DEVELOPMENT to listOf(1L), Queue.NEXT_TO_START to listOf(2L)), alone.queues.map { queue -> queue.queue to queue.lines.map { it.line.item } })
        assertEquals(listOf(WaitingGroup(WaitingKind.WORK_ITEM, 5, listOf(3))), alone.waiting.map { it.group })
        // One in progress without assignee, two without priority: only what the list would lose is said.
        assertEquals(listOf(AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER to listOf(4L)), alone.anomalies.map { it.kind to it.items })
        assertEquals(4, alone.total)

        // Beside the work of the team: neither the shares nor the limit of its list move.
        val own = PlanSource((11L..14L).map { item(it, state = "ready", themes = listOf(if (it < 13) "core" else "docs")) }, com.skohscripts.hermes.core.queues.rules, ":", platformAndReporting, 1, 3, "app")
        val (before, after) = listOf(listOf(own), listOf(own, PlanSource(taken, rules.ofTaken(), ":", otherWeight = 0, queueLimit = 3, name = "lib"))).map { initiativePlan(onCommonScale(it), TODAY) }
        assertEquals(before.shares to before.queueLimit, after.shares to after.queueLimit)
        assertEquals(listOf(4, 5), listOf(before, after).map { plan -> plan.queues.single { it.queue == Queue.NEXT_TO_START }.count })
    }

    /** work-queues R11, R43: what a person took is shown beyond the limit, in its place, in the queues and in the waiting list, and the lines left out are those of the others. */
    @Test
    fun showsBeyondTheLimitWhatWasTaken() {
        fun plan(took: Boolean, limit: Int = 2): InitiativePlan {
            val own = (1L..4L).map { item(it, state = "ready") } + (5L..7L).map { item(it, blocked = true, requests = listOf(100 + it)) }
            val taken = listOf(item(11, state = "ready", priority = null), item(12, blocked = true, requests = listOf(112)))
            return initiativePlan(listOf(PlanSource(own, rules, ":", queueLimit = limit), PlanSource(taken, rules, ":", otherWeight = 0, queueLimit = limit, took = took)), TODAY)
        }
        fun InitiativePlan.read() = queues.single().let { queue -> listOf(queue.lines, queue.cut).map { lines -> lines.map { it.line.item } } } + listOf(waiting.map { it.group.items.single() }, listOf(waitingHidden.toLong()))
        assertEquals(listOf(listOf(1L, 2L), listOf(3L, 4L, 11L), listOf(5L, 6L), listOf(2L)), plan(took = false).read())
        assertEquals(listOf(listOf(1L, 2L, 11L), listOf(3L, 4L), listOf(5L, 6L, 12L), listOf(1L)), plan(took = true).read())
        assertEquals(5 to 4, plan(took = true).let { it.queues.single().count to it.waitingCount })
        assertEquals(listOf(listOf(1L, 2L, 3L, 4L, 11L), emptyList(), listOf(5L, 6L, 7L, 12L), listOf(0L)), plan(took = true, limit = 0).read())
    }

    /** work-queues R3: the queues come from the step closest to delivery to the furthest, then what comes after unblocking, and an empty queue is left out. */
    @Test
    fun givesTheQueuesFromDeliveryBackwards() {
        val items = listOf(
            item(1, state = null),
            item(2, state = "custom"),
            item(3, state = "requirements"),
            item(4, state = "analysis"),
            item(5, state = "ready"),
            item(6, state = "doing"),
            item(7, state = "review"),
            item(8, state = "to-integrate"),
            item(9, state = "released"),
            item(10, acceptance = "pending"),
            item(11, acceptance = "to assign"),
            item(12, acceptance = "in progress"),
            item(13, acceptance = "validated"),
            item(14, state = "delivered"),
            item(15, blocked = true, blockedBy = listOf(7)),
        )
        assertEquals(Queue.entries.toList(), shared(items).queues.map { it.queue })
        assertEquals(Queue.entries - Queue.DEVELOPMENT, shared(items.filter { it.id != 6L }).queues.map { it.queue })
        assertEquals(Queue.entries - Queue.AFTER_UNBLOCKING, plan(items).queues.map { it.queue })
    }

    /** work-queues R4: only open work items that are not near-final count; depths follow chains, and a cycle keeps finite depths. */
    @Test
    fun readsTheDependenciesThatOrderThePlan() {
        val plan = plan(
            listOf(
                item(1, blockedBy = listOf(2, 3, 4, 99, 1), requests = listOf(500)),
                item(2),
                item(3, open = false),
                item(4, state = "delivered"),
                item(5, blockedBy = listOf(6)),
                item(6, blockedBy = listOf(7)),
                item(7),
                item(8, blockedBy = listOf(9)),
                item(9, blockedBy = listOf(8)),
            ),
        )
        // Depth first, then the number of items unblocked, through others too (7 unblocks 6 and 5).
        assertEquals(listOf<Long>(7, 2, 9, 6, 8, 1, 5), plan.order(Queue.TO_SPECIFY))
        assertEquals(listOf<Long>(1), plan.line(2).unblocks)
        assertEquals(emptyList(), plan.line(4).unblocks)
        assertEquals(listOf<Long>(6), plan.line(7).unblocks)
        assertEquals(listOf<Long>(8), plan.line(9).unblocks)
        assertEquals(listOf<Long>(9), plan.line(8).unblocks)
    }

    /** work-queues R5: importance, then a due date that is soon, then priority, then the due date; the window at 0 leaves the dates as a tie-breaker. */
    @Test
    fun ordersByUrgency() {
        val items = listOf(
            item(1, priority = 1, importance = Importance.OPTIONAL),
            item(2, priority = 3),
            item(3, priority = 3, importance = Importance.MUST_HAVE),
            item(4, due = "2026-04-10"),
            item(5, priority = 3, due = "2026-03-30"),
            item(6, due = "2026-09-30"),
            item(7),
            item(8, priority = 3, due = "2026-03-02"),
            item(9, priority = null),
            item(10, due = "2026-02-30"),
            item(11, priority = 3, due = "2026-04-17"),
            item(12, priority = 3, due = "2026-04-18"),
        )
        assertEquals(listOf<Long>(3, 8, 5, 4, 11, 6, 7, 10, 12, 2, 9, 1), plan(items).order(Queue.TO_SPECIFY))
        assertEquals(listOf<Long>(3, 4, 6, 7, 10, 8, 5, 11, 12, 2, 9, 1), plan(items, dueSoon = 0).order(Queue.TO_SPECIFY))
    }

    /** work-queues R6: a blocker takes the strongest urgency of what it unblocks, through a chain and from the waiting list, and names where it comes from. */
    @Test
    fun givesABlockerTheUrgencyOfWhatItUnblocks() {
        val plan = plan(
            listOf(
                item(1, priority = 1, blockedBy = listOf(2)),
                item(2, state = "review", priority = 3, blockedBy = listOf(3)),
                item(3, state = "ready", priority = 3),
                item(4, state = "ready"),
                item(5, priority = 1, blocked = true, blockedBy = listOf(6)),
                item(6, state = "doing", priority = 3),
                item(7, priority = 1, blockedBy = listOf(9)),
                item(8, priority = 1, blockedBy = listOf(9)),
                item(9, state = "requirements", priority = 3),
                item(10, state = "delivered", priority = 1),
                item(11, state = "integration", blockedBy = listOf(10)),
            ),
        )
        assertEquals(listOf<Long>(3, 4), plan.order(Queue.NEXT_TO_START))
        assertEquals(1, plan.line(3).inheritsFrom)
        assertEquals(1, plan.line(2).inheritsFrom)
        assertEquals(5, plan.line(6).inheritsFrom)
        assertEquals(7, plan.line(9).inheritsFrom)
        assertNull(plan.line(4).inheritsFrom)
        assertNull(plan.line(1).inheritsFrom)
        assertNull(plan.line(10).inheritsFrom)
    }

    /** work-queues R7: the same urgency is ordered by depth, items unblocked, entry day, creation day and number, whatever the order read. */
    @Test
    fun breaksTiesByReadableRules() {
        val items = listOf(
            item(1, since = "2026-03-01"),
            item(2, blockedBy = listOf(1), since = "2026-02-01"),
            item(3, created = "2025-12-01T09:00:00Z", since = "2026-03-10"),
            item(4, created = "2026-01-20T09:00:00Z"),
            item(5, since = "2026-03-10"),
            item(6, since = "2026-03-12"),
            item(7, state = "review", blockedBy = listOf(5)),
            item(8, created = null),
            item(9, since = "2026-03-10"),
        )
        assertEquals(listOf<Long>(1, 5, 4, 3, 9, 6, 8, 2), plan(items).order(Queue.TO_SPECIFY))
        assertEquals(plan(items), plan(items.reversed()))
    }

    /** work-queues R8: a line says what it unblocks, whether it is overdue, its days in its state and whether it is solvable. */
    @Test
    fun explainsEachLine() {
        val plan = plan(
            listOf(
                item(1, state = "ready", due = "2026-03-02", since = "2026-03-01"),
                item(2, state = "Solvable"),
                item(3, blockedBy = listOf(2)),
                item(4, priority = 1, blockedBy = listOf(2)),
                item(5, due = "2026-03-18", since = "soon"),
            ),
        )
        assertEquals(QueueLine(1, inheritsFrom = null, unblocks = emptyList(), overdue = true, daysInState = 17, solvable = false), plan.line(1))
        assertEquals(QueueLine(2, inheritsFrom = 4, unblocks = listOf(4, 3), overdue = false, daysInState = null, solvable = true), plan.line(2))
        assertEquals(QueueLine(5, inheritsFrom = null, unblocks = emptyList(), overdue = false, daysInState = null, solvable = false), plan.line(5))
    }

    /** work-queues R9: the waiting items are grouped under each blocker that is not lifted, unread ones included, the most urgent group first. */
    @Test
    fun groupsTheWaitingListByBlocker() {
        val plan = plan(
            listOf(
                item(1, state = null, priority = 3, blocked = true, blockedBy = listOf(9), requests = listOf(101)),
                item(2, state = null, priority = 1, blocked = true, requests = listOf(102)),
                item(3, state = null, priority = 3, blocked = true, requests = listOf(101)),
                item(9, priority = 3),
                item(4, state = null, priority = 3, blocked = true, requests = listOf(103)),
                item(5, state = null, priority = 3, blocked = true, blockedBy = listOf(77, 5, 20, 21)),
                item(20, open = false),
                item(21, state = "delivered"),
            ),
        )
        assertEquals(
            listOf(
                WaitingGroup(WaitingKind.REQUEST, 102, listOf(2)),
                WaitingGroup(WaitingKind.REQUEST, 101, listOf(3, 1)),
                WaitingGroup(WaitingKind.WORK_ITEM, 9, listOf(1)),
                WaitingGroup(WaitingKind.WORK_ITEM, 77, listOf(5)),
                WaitingGroup(WaitingKind.REQUEST, 103, listOf(4)),
            ),
            plan.waiting,
        )
        assertEquals(5, plan.waitingCount)
    }

    /** work-queues R10: the five kinds of inconsistency, in order, each with its items by number; a kind without item is left out. */
    @Test
    fun listsTheInconsistencies() {
        val plan = plan(
            listOf(
                item(7, state = "doing", assignees = listOf("ana")),
                item(6, state = "doing"),
                item(5, requests = listOf(101)),
                item(4, state = null, priority = null),
                item(3, state = null, blocked = true),
                item(2, priority = null),
                item(1, blockedBy = listOf(2)),
            ),
        )
        assertEquals(
            listOf(
                Anomaly(AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE, listOf(6)),
                Anomaly(AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE, listOf(1, 5)),
                Anomaly(AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER, listOf(3)),
                Anomaly(AnomalyKind.NO_STATE, listOf(4)),
                Anomaly(AnomalyKind.NO_PRIORITY, listOf(2, 4)),
            ),
            plan.anomalies,
        )
        assertEquals(1, plan.waitingCount)
        assertEquals(emptyList(), plan.waiting)
        assertEquals(emptyList(), plan(listOf(item(7, state = "doing", assignees = listOf("ana")))).anomalies)
    }

    /** work-queues R41: what the profile cannot tell is not listed: a state when it names none, a priority when it has no scale, the blocked state when no label says it; the other kinds stay. */
    @Test
    fun leavesOutWhatTheProfileCannotTell() {
        val items = listOf(item(1, state = null, priority = null), item(2, state = "doing", priority = null), item(3, state = null, blocked = true))
        fun kinds(untold: Set<AnomalyKind>) = workQueues(items, rules.copy(untold = untold), TODAY, 0, 30).anomalies.map { it.kind }
        val all = listOf(AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE, AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER, AnomalyKind.NO_STATE, AnomalyKind.NO_PRIORITY)
        assertEquals(all, kinds(emptySet()))
        assertEquals(all - AnomalyKind.NO_STATE, kinds(setOf(AnomalyKind.NO_STATE)))
        assertEquals(all - AnomalyKind.NO_STATE - AnomalyKind.NO_PRIORITY, kinds(setOf(AnomalyKind.NO_STATE, AnomalyKind.NO_PRIORITY)))

        val dependencies = settings.dependencies!!
        fun untold(of: DependencySettings) = queueRules(of, settings.workQueues!!).untold
        assertEquals(emptySet(), untold(dependencies))
        assertEquals(setOf(AnomalyKind.NO_STATE), untold(dependencies.copy(workflowStates = emptyList())))
        assertEquals(setOf(AnomalyKind.NO_PRIORITY), untold(dependencies.copy(priorityScale = emptyList())))
        for (label in listOf(null, "")) assertEquals(setOf(AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE), untold(dependencies.copy(blockedLabel = label)))
        assertEquals(setOf(AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE, AnomalyKind.NO_STATE, AnomalyKind.NO_PRIORITY), untold(DependencySettings()))
    }

    /** work-queues R11: the limit cuts the queues not started and the waiting groups, counts what it leaves out, and 0 cuts nothing. */
    @Test
    fun limitsTheQueuesNotStarted() {
        val items = (1L..3L).map { item(it) } + (4L..6L).map { item(it, state = "doing") } +
            (7L..9L).map { item(it, state = null, blocked = true, requests = listOf(100 + it)) }
        val cut = plan(items, limit = 2)
        assertEquals(PlannedQueue(Queue.TO_SPECIFY, listOf(cut.line(1), cut.line(2)), 3, 1), cut.queues.single { it.queue == Queue.TO_SPECIFY })
        assertEquals(listOf<Long>(4, 5, 6), cut.order(Queue.DEVELOPMENT))
        assertEquals(0, cut.queues.single { it.queue == Queue.DEVELOPMENT }.hidden)
        assertEquals(listOf<Long>(107, 108), cut.waiting.map { it.blocker })
        assertEquals(1, cut.waitingHidden)
        assertEquals(3, cut.waitingCount)
        val whole = plan(items, limit = 0)
        assertEquals(listOf<Long>(1, 2, 3), whole.order(Queue.TO_SPECIFY))
        assertEquals(3, whole.waiting.size)
        assertEquals(0, whole.waitingHidden)
        assertEquals("the queue limit must be 0 or more", assertFailsWith<IllegalArgumentException> { plan(items, limit = -1) }.message)
        assertEquals("the due-soon window must be 0 days or more", assertFailsWith<IllegalArgumentException> { plan(items, dueSoon = -1) }.message)
    }

    /** work-queues R12: names and themes are trimmed, the label prefix removed in any case, empty rows dropped and weights read. */
    @Test
    fun cleansTheInitiatives() {
        val rows = listOf(
            InitiativeRow(" Platform ", listOf("core", " core ", "", "theme:api", " Theme: ui ", "theme:"), "3"),
            InitiativeRow("", listOf("ops"), "1"),
            InitiativeRow("No themes", listOf("", "  ", "theme:"), "1"),
            InitiativeRow("Reporting", listOf("reports"), "-2"),
            InitiativeRow("Billing", listOf("billing"), "many"),
            InitiativeRow("Search", listOf("search"), null),
            InitiativeRow("Mobile", listOf("mobile"), " 4 "),
            InitiativeRow("Huge", listOf("huge"), "99999999999"),
            // The subjects of the product, by name: one is enough for a row, whatever its themes.
            InitiativeRow("Find", listOf(""), "2", listOf(" Search ", "", "-", "sé-arch", "theme:docs")),
        )
        assertEquals(
            listOf(
                Initiative("Platform", listOf("core", "api", "ui"), 3),
                Initiative("Reporting", listOf("reports"), 0),
                Initiative("Billing", listOf("billing"), 1),
                Initiative("Search", listOf("search"), 1),
                Initiative("Mobile", listOf("mobile"), 4),
                Initiative("Huge", listOf("huge"), 1),
                Initiative("Find", emptyList(), 2, listOf("Search", "theme:docs")),
            ),
            normalizeInitiatives(rows, "theme:"),
        )
    }

    /** work-queues R13: places follow the weights smoothly, an exhausted list leaves its share, and the lists of weight 0 come last. */
    @Test
    fun interleavesByWeight() {
        assertEquals(listOf("a1", "b1", "a2", "b2"), interleave(listOf(listOf("a1", "a2"), listOf("b1", "b2")), listOf(1, 1)))
        assertEquals(
            listOf("a1", "b1", "a2", "c1", "b2", "a3", "a4", "b3", "a5", "c2", "a6"),
            interleave(listOf(listOf("a1", "a2", "a3", "a4", "a5", "a6"), listOf("b1", "b2", "b3"), listOf("c1", "c2")), listOf(3, 2, 1)),
        )
        assertEquals(listOf("a1", "b1", "b2", "b3"), interleave(listOf(listOf("a1"), listOf("b1", "b2", "b3")), listOf(3, 1)))
        assertEquals(
            listOf("a1", "b1", "a2", "z1", "y1", "y2"),
            interleave(listOf(listOf("a1", "a2"), listOf("z1"), listOf("b1"), listOf("y1", "y2")), listOf(1, 0, 1, 0)),
        )
        assertEquals(emptyList(), interleave(listOf(emptyList<String>(), emptyList()), listOf(2, 1)))
        assertEquals(emptyList(), interleave(emptyList<List<String>>(), emptyList()))
    }

    /** work-queues R14: an item goes to the best initiative of its themes and of what it unblocks, which is then named. */
    @Test
    fun attachesAnItemToItsBestInitiative() {
        val plan = shared(
            listOf(
                item(1, themes = listOf("core")),
                item(2, themes = listOf("Core:api")),
                item(3, themes = listOf("reports")),
                item(4, themes = listOf("misc")),
                item(5, themes = listOf("reports", "core")),
                item(6, themes = listOf("misc")),
                item(7, themes = listOf("core"), blockedBy = listOf(6)),
                item(8, themes = listOf("corex")),
                item(9, themes = listOf("core")),
                item(10, themes = listOf("reports"), blockedBy = listOf(9)),
                item(11),
                item(12, themes = listOf("reports"), blockedBy = listOf(11)),
                item(13, themes = listOf("reports"), blockedBy = listOf(11)),
            ),
        )
        fun attached(id: Long) = plan.line(id).let { it.initiative to it.via }
        assertEquals(0 to null, attached(1))
        assertEquals(0 to null, attached(2))
        assertEquals(1 to null, attached(3))
        assertEquals(null to null, attached(4))
        assertEquals(0 to null, attached(5))
        assertEquals<Pair<Int?, Long?>>(0 to 7L, attached(6))
        assertEquals(null to null, attached(8))
        assertEquals(0 to null, attached(9))
        assertEquals<Pair<Int?, Long?>>(1 to 12L, attached(11))
        // Two initiatives on one theme: the first one takes the item.
        val twice = shared(listOf(item(1, themes = listOf("x"))), listOf(Initiative("A", listOf("x"), 1), Initiative("B", listOf("x"), 1)))
        assertEquals(0, twice.line(1).initiative)
    }

    /** work-queues R15: a queue is shared by weight, and the optional items come after all the others unless they unblock a more important one. */
    @Test
    fun sharesAQueueBetweenInitiatives() {
        val byWeight = shared(
            listOf(
                item(1, themes = listOf("core")),
                item(2, themes = listOf("Core:api")),
                item(3, themes = listOf("core")),
                item(4, themes = listOf("reports")),
                item(5, themes = listOf("reports")),
                item(6, themes = listOf("misc")),
                item(7, themes = listOf("core")),
            ),
        )
        assertEquals(listOf<Long>(1, 4, 6, 2, 3, 7, 5), byWeight.order(Queue.TO_SPECIFY))
        val optional = shared(
            listOf(
                item(1, themes = listOf("core"), importance = Importance.OPTIONAL),
                item(2, themes = listOf("reports")),
                item(3, themes = listOf("reports"), importance = Importance.OPTIONAL),
                item(4, themes = listOf("core"), importance = Importance.OPTIONAL),
                item(5, themes = listOf("reports"), blockedBy = listOf(4)),
            ),
        )
        assertEquals(listOf<Long>(4, 2, 5, 1, 3), optional.order(Queue.TO_SPECIFY))
        assertEquals(listOf(false, false, false, true, true), optional.queues.single().lines.map { it.optional })
        // No initiative: the order of R7.
        assertEquals(listOf<Long>(1, 2, 3, 4, 5, 6, 7), shared(byWeightItems(), emptyList()).order(Queue.TO_SPECIFY))
    }

    private fun byWeightItems() = (1L..7L).map { item(it, themes = listOf(if (it % 2 == 0L) "core" else "reports")) }

    /** work-queues R16: a blocker that the sharing put after the item waiting for it is moved just before it, chains included. */
    @Test
    fun keepsBlockersFirst() {
        val initiatives = listOf(Initiative("Platform", listOf("core"), 1), Initiative("Reporting", listOf("reports"), 3))
        val items = listOf(
            item(1, priority = 1, themes = listOf("core")),
            item(2, priority = 1, themes = listOf("core")),
            item(3, priority = 3, themes = listOf("core")),
            item(4, priority = 3, themes = listOf("reports"), blockedBy = listOf(3)),
        )
        assertEquals(listOf<Long>(3, 4, 1, 2), shared(items, initiatives).order(Queue.TO_SPECIFY))
        val chain = items.map { if (it.id == 3L) it.copy(blockedBy = listOf(5)) else it } + item(5, priority = 3, themes = listOf("core"))
        assertEquals(listOf<Long>(5, 3, 4, 1, 2), shared(chain, initiatives).order(Queue.TO_SPECIFY))
    }

    /** work-queues R17: an item blocked by work items only is planned after unblocking, under its last blocker; one waiting for a request stays waiting. */
    @Test
    fun plansWhatWaitsForWorkItemsAfterUnblocking() {
        val plan = shared(
            listOf(
                item(1, priority = 3),
                item(2, state = null, priority = 1, blocked = true, blockedBy = listOf(5), themes = listOf("core")),
                item(5, state = null, priority = 3, blocked = true, blockedBy = listOf(1), themes = listOf("reports")),
                item(3, state = null, priority = 1, blocked = true, blockedBy = listOf(1), requests = listOf(101)),
                item(4),
            ),
        )
        // The chain 1, 5, 2 keeps its order, and none of them is in next to start.
        assertEquals(listOf(Queue.TO_SPECIFY, Queue.AFTER_UNBLOCKING), plan.queues.map { it.queue })
        assertEquals(listOf<Long>(5, 2), plan.order(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf(listOf<Long>(1), listOf<Long>(5)), plan.queues.last().lines.map { it.blockedBy })
        assertEquals(emptyList(), plan.line(1).blockedBy)
        assertEquals(listOf<Long>(1, 4), plan.order(Queue.TO_SPECIFY))
        assertEquals(1, plan.waitingCount)
        assertEquals(
            listOf(WaitingGroup(WaitingKind.WORK_ITEM, 1, listOf(3)), WaitingGroup(WaitingKind.REQUEST, 101, listOf(3))),
            plan.waiting.map { it.group },
        )
    }

    /** work-queues R18: the waiting groups lose the items planned after unblocking, are ordered by initiative, and the counts follow. */
    @Test
    fun ordersTheWaitingListByInitiative() {
        val items = listOf(
            item(1, state = null, priority = 1, blocked = true, requests = listOf(101), themes = listOf("misc")),
            item(2, state = null, priority = 3, blocked = true, requests = listOf(102), themes = listOf("core")),
            item(3, state = null, blocked = true, blockedBy = listOf(4)),
            item(4),
        )
        assertEquals(listOf<Long>(101, 102), plan(items).waiting.filter { it.kind == WaitingKind.REQUEST }.map { it.blocker })
        val plan = shared(items)
        assertEquals(
            listOf(
                InitiativeWaitingGroup(WaitingGroup(WaitingKind.REQUEST, 102, listOf(2)), 0),
                InitiativeWaitingGroup(WaitingGroup(WaitingKind.REQUEST, 101, listOf(1)), null),
            ),
            plan.waiting,
        )
        assertEquals(2, plan.waitingCount)
        assertEquals(listOf<Long>(3), plan.order(Queue.AFTER_UNBLOCKING))
        assertEquals(0, plan.waitingHidden)
        val cut = shared(items, limit = 1)
        assertEquals(listOf<Long>(102), cut.waiting.map { it.group.blocker })
        assertEquals(1, cut.waitingHidden)
    }

    /** work-queues R19: shares in percent, a half going to the even number, with the counts per initiative, the optional counts and the solvable column. */
    @Test
    fun givesTheSharesAndTheCounts() {
        val initiatives = listOf(Initiative("A", listOf("a"), 1), Initiative("B", listOf("b"), 3), Initiative("Z", listOf("z"), 0))
        val plan = shared(
            listOf(
                item(1, state = "ready", themes = listOf("a")),
                item(2, state = "ready", themes = listOf("b"), importance = Importance.OPTIONAL),
                item(3, state = "solvable", themes = listOf("misc")),
                item(4, themes = listOf("a")),
                item(5, themes = listOf("z")),
            ),
            initiatives,
            otherWeight = 4,
        )
        assertEquals(listOf(Share(0, 1, 12), Share(1, 3, 38), Share(null, 4, 50)), plan.shares)
        assertEquals(5, plan.total)
        assertEquals(1, plan.optionalCount)
        val next = plan.queues.single { it.queue == Queue.NEXT_TO_START }
        assertEquals(listOf(InitiativeCount(0, 1), InitiativeCount(1, 1), InitiativeCount(null, 1)), next.byInitiative)
        assertEquals(3, next.count)
        assertEquals(1, next.optionalCount)
        assertEquals(true, next.solvableColumn)
        val toSpecify = plan.queues.single { it.queue == Queue.TO_SPECIFY }
        assertEquals(listOf(InitiativeCount(0, 1), InitiativeCount(2, 1)), toSpecify.byInitiative)
        assertEquals(false, toSpecify.solvableColumn)
        // A weight of 0 comes after the others; every weight at 0 gives no share.
        assertEquals(listOf<Long>(4, 5), plan.order(Queue.TO_SPECIFY))
        assertEquals(emptyList(), shared(listOf(item(1)), listOf(Initiative("A", listOf("a"), 0)), otherWeight = 0).shares)
        assertEquals("the weight of the other themes must be 0 or more", assertFailsWith<IllegalArgumentException> { shared(emptyList(), otherWeight = -1) }.message)
    }

    /** work-queues R20: a work item of the tracker is read through the profile: state, blocked, acceptance, priority, importance, themes, blockers. */
    @Test
    fun readsAWorkItemThroughTheProfile() {
        val description = """
            Some text with #9 outside the section.

            ## Blocked by

            | Blocker | Source | Version | Status | Blocking |
            |---|---|---|---|---|
            | #3 | Tracker | - | open | **blocking** |
            | https://requests.example.org/issues/101 | Request | - | - | **blocking** |
            | https://requests.example.org/issues/102 | Request | - | - | lifted |
        """.trimIndent()
        val items = listOf(
            workItem(
                1,
                labels = listOf("STATE::READY", "state::doing", "State::Blocked", "Acceptance:: In progress ", "priority::2", "scope::optional", "scope::must-have", "theme:core:api", "theme:core", "theme::old"),
                description = description,
                assignees = listOf("ana"),
                dueDate = "2026-04-01",
                createdAt = "2026-01-05T09:00:00Z",
            ),
            workItem(2, state = WorkItemState.CLOSED),
        )
        val read = planItems(items, settings.dependencies!!, settings.workQueues!!, LINK, REQUEST_LINK)
        assertEquals(
            PlanItem(
                id = 1,
                open = true,
                workflowState = "state::blocked",
                blocked = true,
                acceptance = "In progress",
                priority = 2,
                importance = Importance.OPTIONAL,
                themes = listOf("core:api", "core"),
                blockedBy = listOf(3),
                requestBlockers = listOf(101),
                assignees = listOf("ana"),
                dueDate = "2026-04-01",
                createdAt = "2026-01-05T09:00:00Z",
                stateSince = null,
            ),
            read[0],
        )
        assertEquals(PlanItem(id = 2, open = false), read[1])
        // The rules of the profile: its queues, its acceptance values, the near-final states of the dependencies.
        val rules = queueRules(settings.dependencies, settings.workQueues)
        assertEquals(Queue.DEVELOPMENT, planStep(read[0].copy(blocked = false, acceptance = null, workflowState = "state::doing"), rules))
        assertEquals(Queue.ACCEPTANCE_IN_PROGRESS, planStep(read[0].copy(blocked = false), rules))
        assertEquals(listOf("state::review"), rules.nearFinalStates)
        assertEquals("state::solvable", rules.solvableState)
    }

    private fun workItem(
        number: Long,
        state: WorkItemState = WorkItemState.OPEN,
        labels: List<String> = emptyList(),
        description: String = "",
        assignees: List<String> = emptyList(),
        dueDate: String? = null,
        createdAt: String? = null,
    ) = WorkItem(number, "Item $number", state, "", description, labels, assignees = assignees, dueDate = dueDate, createdAt = createdAt)

    private companion object {
        /** A work-item link and a request link in the shape of a tracker's (`dependencies.md` § Business rules). */
        val LINK = Regex("/-/issues/(\\d+)")
        val REQUEST_LINK = Regex("/issues/(\\d+)")

        val settings = parseProfile(
            """
            {"name": "example", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "g/p"},
             "dependencies": {
               "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
               "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "**blocking**",
               "openWord": "open", "developmentFinishedWord": "development finished", "closedWord": "closed", "help": "_Help._",
               "tableMarkers": {"start": "<!-- B:START -->", "end": "<!-- B:END -->"}, "syncMarker": "<!-- B:SYNC {ids} -->",
               "contextMarkers": {"start": "<!-- B:CONTEXT {id} -->", "end": "<!-- B:CONTEXT:END -->"},
               "steeringMarkers": {"start": "<!-- S:START -->", "end": "<!-- S:END -->"},
               "nearFinalStates": ["state::review"], "workflowStates": ["state::ready", "state::doing", "state::review", "state::blocked"],
               "blockedLabel": "state::blocked", "priorityScale": ["priority::1", "priority::2", "priority::3"], "releaseSuffix": " - m",
               "themes": {"prefix": "theme:", "separator": ":"}},
             "workQueues": {
               "stateQueues": {"development": ["state::doing"], "nextToStart": ["state::ready", "state::solvable"]},
               "solvableState": "state::solvable",
               "acceptance": {"prefix": "acceptance::", "validated": "validated", "inProgress": "in progress", "toAssign": "to assign"},
               "importance": {"mustHave": "scope::must-have", "optional": "scope::optional"}}}
            """.trimIndent(),
        )
    }
}
