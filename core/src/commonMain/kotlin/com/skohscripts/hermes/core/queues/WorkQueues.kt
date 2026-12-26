package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.dependencies.BlockerSource

/**
 * The queues of the plan, from the step closest to delivery to the one furthest from it (work-queues R3). A queue that
 * is [notStarted] is cut by the queue limit (R11); one where an [assigneeExpected] reports its items without one (R10).
 */
enum class Queue(val notStarted: Boolean, val assigneeExpected: Boolean) {
    ACCEPTANCE_VALIDATED(false, false),
    ACCEPTANCE_IN_PROGRESS(false, true),
    ACCEPTANCE_TO_ASSIGN(true, false),
    ACCEPTANCE_TO_LAUNCH(true, false),
    INTEGRATED(false, false),
    TO_INTEGRATE(false, true),
    CONTROL_AND_MONITORING(false, true),
    DEVELOPMENT(false, true),
    NEXT_TO_START(true, false),
    TO_SPECIFY(true, false),
    TO_DRAFT_REQUIREMENTS(true, false),
    OTHER_STATES(true, false),
    TO_QUALIFY(true, false),
}

enum class Importance { MUST_HAVE, OPTIONAL }

/**
 * A work item as the planner sees it (work-queues § Business rules): [priority] is its level from 1, [themes] have no
 * label prefix, [blockedBy] and [requestBlockers] are the blockers that are not lifted in its description, and the
 * three dates are the tracker's ISO 8601 texts.
 */
data class PlanItem(
    val id: Long,
    val open: Boolean = true,
    val workflowState: String? = null,
    val blocked: Boolean = false,
    val acceptance: String? = null,
    val priority: Int? = null,
    val importance: Importance? = null,
    val themes: List<String> = emptyList(),
    val blockedBy: List<Long> = emptyList(),
    val requestBlockers: List<Long> = emptyList(),
    val assignees: List<String> = emptyList(),
    val dueDate: String? = null,
    val createdAt: String? = null,
    val stateSince: String? = null,
    /** The title of its release and the day that release is due, which the order of a theme reads (themes R7). */
    val release: String? = null,
    val releaseDue: String? = null,
    /** Closed without being done: no theme counts it (product R12). */
    val notDelivered: Boolean = false,
)

/**
 * What a profile says of the queues (work-queues R2): the workflow states of each queue fed by a state, the acceptance
 * value of each of the three acceptance queues that have one, the near-final states and the solvable state.
 */
data class QueueRules(
    val stateQueues: Map<Queue, List<String>> = emptyMap(),
    val acceptanceValues: Map<Queue, String> = emptyMap(),
    val nearFinalStates: List<String> = emptyList(),
    val solvableState: String? = null,
)

/** A line of a queue with what explains its place (work-queues R8). */
data class QueueLine(
    val item: Long,
    val inheritsFrom: Long?,
    val unblocks: List<Long>,
    val overdue: Boolean,
    val daysInState: Int?,
    val solvable: Boolean,
)

/** A queue with the [lines] the limit leaves, its full [count] and the number [hidden] (work-queues R11). */
data class PlannedQueue(val queue: Queue, val lines: List<QueueLine>, val count: Int, val hidden: Int)

/** The items that wait for one [blocker], a work item or a request (work-queues R9). */
data class WaitingGroup(val kind: BlockerSource, val blocker: Long, val items: List<Long>)

/** The inconsistencies of the data, in the order they are listed (work-queues R10). */
enum class AnomalyKind {
    IN_PROGRESS_WITHOUT_ASSIGNEE,
    CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE,
    BLOCKED_STATE_WITHOUT_BLOCKER,
    NO_STATE,
    NO_PRIORITY,
}

data class Anomaly(val kind: AnomalyKind, val items: List<Long>)

/** The plan by step (work-queues R1 to R11); [waitingCount] counts every item of the blocked state. */
data class QueuePlan(
    val total: Int,
    val queues: List<PlannedQueue>,
    val waiting: List<WaitingGroup>,
    val waitingCount: Int,
    val waitingHidden: Int,
    val anomalies: List<Anomaly>,
)

/** The queue of [item], or `null` for the waiting list (work-queues R2). */
fun planStep(item: PlanItem, rules: QueueRules): Queue? {
    if (item.blocked) return null
    if (item.acceptance != null) {
        return rules.acceptanceValues.entries.firstOrNull { it.value.equals(item.acceptance, ignoreCase = true) }?.key
            ?: Queue.ACCEPTANCE_TO_LAUNCH
    }
    val state = item.workflowState ?: return Queue.TO_QUALIFY
    return Queue.entries.firstOrNull { queue -> rules.stateQueues[queue].orEmpty().any { it.equals(state, ignoreCase = true) } }
        ?: Queue.OTHER_STATES
}

/**
 * The plan of [items] by step (work-queues R1 to R11); [today] is a day, `YYYY-MM-DD`, [queueLimit] 0 gives every line
 * and [dueSoonDays] 0 switches the due-soon rule off.
 */
fun workQueues(items: List<PlanItem>, rules: QueueRules, today: String, queueLimit: Int = 10, dueSoonDays: Int = 30): QueuePlan {
    val ordering = Ordering(items, rules, today, queueLimit, dueSoonDays)
    val groups = ordering.waitingGroups()
    return QueuePlan(
        total = ordering.open.size,
        queues = Queue.entries.mapNotNull { queue ->
            val lines = ordering.sorted.filter { ordering.steps[it] == queue }.map(ordering::line)
            val shown = shown(queue, lines, queueLimit)
            if (lines.isEmpty()) null else PlannedQueue(queue, shown, lines.size, lines.size - shown.size)
        },
        waiting = if (queueLimit > 0) groups.take(queueLimit) else groups,
        waitingCount = ordering.waiting.size,
        waitingHidden = if (queueLimit > 0) maxOf(0, groups.size - queueLimit) else 0,
        anomalies = ordering.anomalies(),
    )
}

/** The [lines] of a queue that the [limit] leaves: only a queue that is not started is cut, and 0 cuts nothing (work-queues R11). */
internal fun <L> shown(queue: Queue, lines: List<L>, limit: Int): List<L> = if (queue.notStarted && limit > 0) lines.take(limit) else lines

/** The urgency of an item (work-queues R5): the dates are days as text, [FAR] standing for none. */
internal data class Urgency(val importance: Int, val soon: String, val priority: Int, val due: String) : Comparable<Urgency> {
    override fun compareTo(other: Urgency): Int =
        compareValuesBy(this, other, Urgency::importance, Urgency::soon, Urgency::priority, Urgency::due)
}

private const val FAR = "9999-12-31"

/** What both plans share: the graph of R4, the urgencies of R5 and R6, and the order of R7. */
internal class Ordering(items: List<PlanItem>, private val rules: QueueRules, today: String, queueLimit: Int, dueSoonDays: Int) {
    private val today: Long

    /** Every item read, by number; the last one wins when a number comes twice. */
    private val all: Map<Long, PlanItem> = items.associateBy { it.id }

    /** The open items, in the order they were read (R1). */
    val open: Map<Long, PlanItem> = all.filterValues { it.open }

    /** What each open item waits for (R4). */
    val blockers: Map<Long, List<Long>>

    /** The open items that wait for each one directly. */
    private val blocks: Map<Long, List<Long>>

    /** What each open item unblocks, directly or not (R4). */
    val dependents: Map<Long, Set<Long>>

    /** How many open items stand in the longest chain each open item waits for (R4). */
    val depth = mutableMapOf<Long, Int>()
    private val own: Map<Long, Urgency>
    private val urgency = mutableMapOf<Long, Urgency>()

    /** The item each urgency comes from, for those that inherit one (R6). */
    val inherited = mutableMapOf<Long, Long>()

    /** The open items in the order of R7. */
    val sorted: List<Long>

    /** The rank of each open item in [sorted]. */
    val rank: Map<Long, Int>

    /** The queue of each open item outside the waiting list (R2). */
    val steps: Map<Long, Queue>

    /** The items of the blocked state, in the order of R7. */
    val waiting: List<Long>

    init {
        require(queueLimit >= 0) { "the queue limit must be 0 or more" }
        require(dueSoonDays >= 0) { "the due-soon window must be 0 days or more" }
        this.today = requireNotNull(epochDay(today)) { "today must be a day, YYYY-MM-DD" }
        val active = open.filterValues { !nearFinal(it) }.keys
        blockers = open.mapValues { (id, item) -> item.blockedBy.filter { it in active && it != id } }
        blocks = buildMap<Long, MutableList<Long>> {
            for ((id, waitsFor) in blockers) for (blocker in waitsFor) getOrPut(blocker) { mutableListOf() } += id
        }
        val path = mutableSetOf<Long>()
        for (id in open.keys) depthOf(id, path)
        dependents = open.keys.associateWith { id ->
            val seen = mutableSetOf(id)
            val stack = ArrayDeque(listOf(id))
            while (stack.isNotEmpty()) for (next in blocks[stack.removeLast()].orEmpty()) if (seen.add(next)) stack += next
            seen - id
        }
        own = open.mapValues { (_, item) -> ownUrgency(item, dueSoonDays) }
        for ((id, mine) in own) {
            val best = dependents.getValue(id).minWithOrNull(compareBy<Long> { own.getValue(it) }.thenBy { it })
            if (best != null && own.getValue(best) < mine) {
                urgency[id] = own.getValue(best)
                inherited[id] = best
            } else {
                urgency[id] = mine
            }
        }
        sorted = open.keys.sortedWith(
            compareBy<Long> { urgency.getValue(it) }
                .thenBy { depth.getValue(it) }
                .thenByDescending { dependents.getValue(it).size }
                .thenBy { since(open.getValue(it)) }
                .thenBy { it },
        )
        rank = sorted.withIndex().associate { (index, id) -> id to index }
        steps = buildMap { for ((id, item) in open) planStep(item, rules)?.let { put(id, it) } }
        waiting = sorted.filter { it !in steps }
    }

    fun urgencyOf(id: Long): Urgency = urgency.getValue(id)

    private fun nearFinal(item: PlanItem) = item.workflowState != null && rules.nearFinalStates.any { it.equals(item.workflowState, ignoreCase = true) }

    /** The depth of [id]; a link back to an item of the [path] being walked closes a cycle and is ignored (R4). */
    private fun depthOf(id: Long, path: MutableSet<Long>): Int = depth[id] ?: run {
        path += id
        val above = blockers.getValue(id).filter { it !in path }.maxOfOrNull { depthOf(it, path) } ?: -1
        path -= id
        (above + 1).also { depth[id] = it }
    }

    private fun ownUrgency(item: PlanItem, dueSoonDays: Int): Urgency {
        val due = epochDay(item.dueDate)
        val day = if (due == null) FAR else item.dueDate!!.take(10)
        return Urgency(
            importance = when (item.importance) {
                Importance.MUST_HAVE -> 0
                null -> 1
                Importance.OPTIONAL -> 2
            },
            soon = if (due != null && dueSoonDays > 0 && due - today <= dueSoonDays) day else FAR,
            priority = item.priority ?: Int.MAX_VALUE,
            due = day,
        )
    }

    /** The day [item] entered its state, else its day of creation, as text (R7). */
    private fun since(item: PlanItem): String = (item.stateSince ?: item.createdAt).orEmpty().take(10).ifEmpty { FAR }

    fun line(id: Long): QueueLine {
        val item = open.getValue(id)
        val due = epochDay(item.dueDate)
        return QueueLine(
            item = id,
            inheritsFrom = inherited[id],
            unblocks = blocks[id].orEmpty().sortedBy { rank.getValue(it) },
            overdue = due != null && due < today,
            daysInState = epochDay(item.stateSince)?.let { (today - it).toInt() },
            solvable = rules.solvableState != null && rules.solvableState.equals(item.workflowState, ignoreCase = true),
        )
    }

    /** The work items [id] still waits for, those not read included, itself left out (R9). */
    fun openBlockers(id: Long): List<Long> = open.getValue(id).blockedBy.filter { blocker ->
        val read = all[blocker]
        blocker != id && (read == null || (read.open && !nearFinal(read)))
    }

    fun requestBlockers(id: Long): List<Long> = open.getValue(id).requestBlockers

    /** Every group of the waiting list, in order (R9). */
    fun waitingGroups(): List<WaitingGroup> {
        val groups = linkedMapOf<Pair<BlockerSource, Long>, MutableList<Long>>()
        for (id in waiting) {
            val waitsFor = openBlockers(id).map { BlockerSource.WORK_ITEM to it } + requestBlockers(id).map { BlockerSource.REQUEST to it }
            for (blocker in waitsFor.distinct()) groups.getOrPut(blocker) { mutableListOf() } += id
        }
        return groups.map { (blocker, held) -> WaitingGroup(blocker.first, blocker.second, held) }.sortedWith(
            compareBy<WaitingGroup> { urgencyOf(it.items.first()) }.thenByDescending { it.items.size }.thenBy { it.kind }.thenBy { it.blocker },
        )
    }

    fun anomalies(): List<Anomaly> {
        val active = sorted.filter { it in steps }
        fun waits(id: Long) = openBlockers(id).isNotEmpty() || requestBlockers(id).isNotEmpty()
        return listOf(
            AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE to active.filter { steps.getValue(it).assigneeExpected && open.getValue(it).assignees.isEmpty() },
            AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE to active.filter(::waits),
            AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER to waiting.filterNot(::waits),
            AnomalyKind.NO_STATE to active.filter { steps.getValue(it) == Queue.TO_QUALIFY },
            AnomalyKind.NO_PRIORITY to sorted.filter { open.getValue(it).priority == null },
        ).filter { it.second.isNotEmpty() }.map { (kind, found) -> Anomaly(kind, found.sorted()) }
    }
}

private val DAY = Regex("(\\d{4})-(\\d{2})-(\\d{2})")

/** The day of the first ten characters of [text], counted from 1970-01-01; `null` when it is not a real day. */
internal fun epochDay(text: String?): Long? {
    val (year, month, day) = DAY.matchEntire(text?.take(10) ?: return null)?.destructured?.toList()?.map(String::toInt) ?: return null
    val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    val length = when (month) {
        2 -> if (leap) 29 else 28
        4, 6, 9, 11 -> 30
        in 1..12 -> 31
        else -> return null
    }
    if (day !in 1..length) return null
    // Days from the civil date, the year starting in March so that the leap day is its last one.
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400)
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146097L + dayOfEra - 719468
}
