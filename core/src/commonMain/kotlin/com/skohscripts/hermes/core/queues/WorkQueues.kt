package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.product.FarItem

/**
 * The queues of the plan, from the step closest to delivery to the one furthest from it (work-queues R3), then
 * [AFTER_UNBLOCKING], which is no step. A queue that is [notStarted] is cut by the queue limit (R11); one where an
 * [assigneeExpected] reports its items without one (R10), as the queue that an item of [ALMOST_FINISHED] leaves does.
 */
enum class Queue(val notStarted: Boolean, val assigneeExpected: Boolean) {
    ALMOST_FINISHED(false, false),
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
    AFTER_UNBLOCKING(true, false),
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
    /** The blockers of other projects that are not lifted, and the open work items of other trackers that it blocks (product R18, R19). */
    val blockedElsewhere: List<FarItem> = emptyList(),
    val unblocksElsewhere: List<FarItem> = emptyList(),
    /** The keys of the subjects of the product that it takes part in, when an initiative names one (product R45). */
    val subjects: List<String> = emptyList(),
    /** Those of its labels that leave it out of "To do" (work-queues R42). */
    val leftOut: List<String> = emptyList(),
)

/**
 * What a profile says of the queues (work-queues R2): the workflow states of each queue fed by a state, the acceptance
 * value of each of the three acceptance queues that have one, the near-final states, the solvable state and what it
 * cannot tell.
 */
data class QueueRules(
    val stateQueues: Map<Queue, List<String>> = emptyMap(),
    val acceptanceValues: Map<Queue, String> = emptyMap(),
    val nearFinalStates: List<String> = emptyList(),
    val solvableState: String? = null,
    /** The queue of an item without state (product R14). */
    val withoutState: Queue = Queue.TO_QUALIFY,
    /** The inconsistencies that the profile cannot tell, and that no list gives (work-queues R41). */
    val untold: Set<AnomalyKind> = emptySet(),
    /** The window of a due date that comes before the priority, in days (work-queues R5); 0 switches the rule off. */
    val dueSoonDays: Int = 30,
) {
    init {
        require(dueSoonDays >= 0) { "the due-soon window must be 0 days or more" }
    }
}

/** A line of a queue with what explains its place (work-queues R8). */
data class QueueLine(
    val item: Long,
    val inheritsFrom: Long?,
    val unblocks: List<Long>,
    val overdue: Boolean,
    val daysInState: Int?,
    val solvable: Boolean,
    val unblocksElsewhere: List<FarItem> = emptyList(),
)

/** A queue with the [lines] the limit leaves, its full [count] and the number [hidden] (work-queues R11). */
data class PlannedQueue(val queue: Queue, val lines: List<QueueLine>, val count: Int, val hidden: Int)

/** What the items of a waiting group wait for (work-queues R9): a work item, a request, or each other in a circle. */
enum class WaitingKind { WORK_ITEM, REQUEST, CIRCLE }

/**
 * The items that wait for one [blocker], a work item or a request (work-queues R9). Those of a circle come in the order
 * of its links from the lowest number, which is its [blocker] (plan-order R7). A work item of another project is the
 * blocker of [elsewhere], and has no number here (product R18, R19).
 */
data class WaitingGroup(val kind: WaitingKind, val blocker: Long, val items: List<Long>, val elsewhere: FarItem? = null)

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
    return if (nearFinal(item, rules)) Queue.ALMOST_FINISHED else stateQueue(item, rules)
}

private fun nearFinal(item: PlanItem, rules: QueueRules) =
    item.workflowState != null && rules.nearFinalStates.any { it.equals(item.workflowState, ignoreCase = true) }

/** The queue to which the profile maps the workflow state of [item] (work-queues R2). */
private fun stateQueue(item: PlanItem, rules: QueueRules): Queue {
    val state = item.workflowState ?: return rules.withoutState
    return Queue.entries.firstOrNull { queue -> rules.stateQueues[queue].orEmpty().any { it.equals(state, ignoreCase = true) } }
        ?: Queue.OTHER_STATES
}

/**
 * The plan of [items] by step (work-queues R1 to R11); [today] is a day, `YYYY-MM-DD`, [queueLimit] 0 gives every line
 * and [dueSoonDays] 0 switches the due-soon rule off.
 */
fun workQueues(items: List<PlanItem>, rules: QueueRules, today: String, queueLimit: Int = 10, dueSoonDays: Int = rules.dueSoonDays): QueuePlan {
    val ordering = Ordering(items, rules.copy(dueSoonDays = dueSoonDays), today, queueLimit)
    val groups = ordering.waitingGroups()
    val shownGroups = groups.within(queueLimit)
    return QueuePlan(
        total = ordering.open.size,
        queues = Queue.entries.mapNotNull { queue ->
            val lines = ordering.sorted.filter { ordering.steps[it] == queue }.map(ordering::line)
            val shown = if (queue.notStarted) lines.within(queueLimit) else lines
            if (lines.isEmpty()) null else PlannedQueue(queue, shown, lines.size, lines.size - shown.size)
        },
        waiting = shownGroups,
        waitingCount = ordering.waiting.size,
        waitingHidden = groups.size - shownGroups.size,
        anomalies = ordering.anomalies(),
    )
}

/** The first of these lines, as many as the [limit], with those beyond it that are [kept] whatever it is; 0 cuts nothing (work-queues R11). */
internal fun <L> List<L>.within(limit: Int, kept: (L) -> Boolean = { false }): List<L> = if (limit == 0) this else filterIndexed { place, line -> place < limit || kept(line) }

/** The urgency of an item (work-queues R5): the dates are days as text, [FAR] standing for none. */
internal data class Urgency(val importance: Int, val soon: String, val priority: Int, val due: String) : Comparable<Urgency> {
    override fun compareTo(other: Urgency): Int =
        compareValuesBy(this, other, Urgency::importance, Urgency::soon, Urgency::priority, Urgency::due)
}

private const val FAR = "9999-12-31"

/** What both plans share: the graph of R4, the urgencies of R5 and R6, and the order of R7; [rulesOf] gives the rules of the tracker of an item (product R45). */
internal class Ordering(items: List<PlanItem>, today: String, queueLimit: Int, private val rulesOf: (PlanItem) -> QueueRules) {
    constructor(items: List<PlanItem>, rules: QueueRules, today: String, queueLimit: Int) : this(items, today, queueLimit, { rules })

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

    /** The open items that a label leaves out of every list (R42): they stay in the graph and in [sorted]. */
    val leftOut: Set<Long> = open.filterValues { it.leftOut.isNotEmpty() }.keys

    /** The queue of each open item outside the waiting list, none for one left out (R2). */
    val steps: Map<Long, Queue>

    /** The items of the blocked state that are not left out, in the order of R7. */
    val waiting: List<Long>

    init {
        require(queueLimit >= 0) { "the queue limit must be 0 or more" }
        this.today = requireNotNull(epochDay(today)) { "today must be a day, YYYY-MM-DD" }
        val active = open.filterValues { !nearFinal(it, rulesOf(it)) }.keys
        blockers = open.mapValues { (id, item) -> item.blockedBy.filter { it in active && it != id } }
        blocks = buildMap<Long, MutableList<Long>> {
            for ((id, waitsFor) in blockers) for (blocker in waitsFor) getOrPut(blocker) { mutableListOf() } += id
        }
        val path = mutableSetOf<Long>()
        for (id in open.keys) depthOf(id, path)
        dependents = open.keys.associateWith { reached(it, blocks) - it }
        own = open.mapValues { (_, item) -> ownUrgency(item, rulesOf(item).dueSoonDays) }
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
                .thenByDescending { dependents.getValue(it).size + open.getValue(it).unblocksElsewhere.size }
                .thenBy { since(open.getValue(it)) }
                .thenBy { it },
        )
        rank = sorted.withIndex().associate { (index, id) -> id to index }
        steps = buildMap { for ((id, item) in open - leftOut) planStep(item, rulesOf(item))?.let { put(id, it) } }
        waiting = sorted.filter { it !in steps && it !in leftOut }
    }

    fun urgencyOf(id: Long): Urgency = urgency.getValue(id)

    /** What the [links] lead to from [id], in the order they are met; [id] itself when they come back to it. */
    private fun reached(id: Long, links: Map<Long, List<Long>>): Set<Long> {
        val seen = mutableSetOf<Long>()
        val stack = ArrayDeque(listOf(id))
        while (stack.isNotEmpty()) for (next in links[stack.removeLast()].orEmpty()) if (seen.add(next)) stack += next
        return seen
    }

    /** The depth of [id], a blocker of another project counting for one (product R18); a link back to an item of the [path] being walked closes a cycle and is ignored (R4). */
    private fun depthOf(id: Long, path: MutableSet<Long>): Int = depth[id] ?: run {
        path += id
        val above = maxOf(blockers.getValue(id).filter { it !in path }.maxOfOrNull { depthOf(it, path) } ?: -1, if (blockersElsewhere(id).isEmpty()) -1 else 0)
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
        val solvableState = rulesOf(item).solvableState
        return QueueLine(
            item = id,
            inheritsFrom = inherited[id],
            unblocks = blocks[id].orEmpty().sortedBy { rank.getValue(it) },
            overdue = due != null && due < today,
            daysInState = epochDay(item.stateSince)?.let { (today - it).toInt() },
            solvable = solvableState != null && solvableState.equals(item.workflowState, ignoreCase = true),
            unblocksElsewhere = item.unblocksElsewhere,
        )
    }

    /** The work items [id] still waits for, those not read included, itself left out (R9). */
    fun openBlockers(id: Long): List<Long> = open.getValue(id).blockedBy.filter { blocker ->
        val read = all[blocker]
        blocker != id && (read == null || (read.open && !nearFinal(read, rulesOf(read))))
    }

    fun requestBlockers(id: Long): List<Long> = open.getValue(id).requestBlockers

    fun blockersElsewhere(id: Long): List<FarItem> = open.getValue(id).blockedElsewhere

    /** The groups that the items of [held] make in the waiting list, in order (R9). */
    fun waitingGroups(held: List<Long> = waiting): List<WaitingGroup> {
        val circles = circles(held)
        // Each group by its blocker, without its items.
        val groups = linkedMapOf<WaitingGroup, MutableList<Long>>()
        for (id in held) {
            val circle = circles.firstOrNull { id in it }.orEmpty()
            val waitsFor = (openBlockers(id) - circle.toSet()).map { WaitingGroup(WaitingKind.WORK_ITEM, it, emptyList()) } +
                requestBlockers(id).map { WaitingGroup(WaitingKind.REQUEST, it, emptyList()) } + blockersElsewhere(id).map { WaitingGroup(WaitingKind.WORK_ITEM, 0, emptyList(), it) }
            for (blocker in waitsFor.distinct()) groups.getOrPut(blocker) { mutableListOf() } += id
        }
        val byBlocker = groups.map { (blocker, items) -> blocker.copy(items = items) }
        return (byBlocker + circles.map { WaitingGroup(WaitingKind.CIRCLE, it.first(), it) }).sortedWith(
            compareBy<WaitingGroup> { urgencyOf(it.items.first()) }.thenByDescending { it.items.size }.thenBy { it.kind }.thenBy { it.elsewhere?.name }.thenBy { it.blocker },
        )
    }

    /** The circles between the items of [held]: those that reach each other, in the order of the links from the lowest number (plan-order R7). */
    private fun circles(held: List<Long>): List<List<Long>> {
        val inside = held.toSet()
        fun among(links: Map<Long, List<Long>>) = inside.associateWith { id -> links[id].orEmpty().filter { it in inside } }
        val waitsFor = among(blockers)
        val holds = among(blocks)
        val found = mutableSetOf<Long>()
        return held.sorted().mapNotNull { id ->
            val ahead = if (id in found) emptySet() else reached(id, waitsFor)
            if (id !in ahead) return@mapNotNull null
            val behind = reached(id, holds)
            (listOf(id) + (ahead - id).filter { it in behind }).also { found += it }
        }
    }

    fun anomalies(): List<Anomaly> {
        val active = sorted.filter { it in steps }
        fun waits(id: Long) = openBlockers(id).isNotEmpty() || requestBlockers(id).isNotEmpty() || blockersElsewhere(id).isNotEmpty()
        // An item almost finished still needs the assignee that the queue it leaves expects (plan-order R1).
        fun assigneeExpected(id: Long) = steps.getValue(id).let { if (it == Queue.ALMOST_FINISHED) open.getValue(id).let { item -> stateQueue(item, rulesOf(item)) } else it }.assigneeExpected
        return listOf(
            AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE to active.filter { assigneeExpected(it) && open.getValue(it).assignees.isEmpty() },
            AnomalyKind.CITES_OPEN_BLOCKER_WITHOUT_BLOCKED_STATE to active.filter(::waits),
            AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER to waiting.filterNot(::waits),
            AnomalyKind.NO_STATE to active.filter { steps.getValue(it) == Queue.TO_QUALIFY },
            AnomalyKind.NO_PRIORITY to sorted.filter { it !in leftOut && open.getValue(it).priority == null },
        ).map { (kind, found) -> Anomaly(kind, found.filter { kind !in rulesOf(open.getValue(it)).untold }.sorted()) }.filter { it.items.isNotEmpty() }
    }
}

private val DAY = Regex("(\\d{4})-(\\d{2})-(\\d{2})")

/** The day of the first ten characters of [text], counted from 1970-01-01; `null` when it is not a real day. */
fun epochDay(text: String?): Long? {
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
