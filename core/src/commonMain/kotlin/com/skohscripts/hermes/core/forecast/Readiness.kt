package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.queues.workflowState
import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.round

/** The working days of a week: what turns weeks of throughput into days (forecast R11). */
const val WORKING_DAYS_PER_WEEK = 5

/** Under this many days to the due date, a release with items remaining is at risk (forecast R13). */
const val NEAR_DUE_DAYS = 7

/** For this many days after a work item entered it, a release may still be filling up (machine-learning R54). */
private const val SETTLED_DAYS = 7

/** The risk of a release (forecast R13). */
enum class Risk { EMPTY, DONE, OVERDUE, AT_RISK, OK }

/** The open items of a release in one workflow state (forecast R10). */
data class StateCount(val state: String, val count: Int, val nearFinal: Boolean)

/** Where a release stands on a day (forecast R10 to R13); a date is `null` when there is none. */
class Readiness(
    val release: String,
    /** The milestone of that title; `null` for a release that only work items name. */
    val milestone: Milestone?,
    val open: Int,
    val closed: Int,
    val done: Int,
    val remainingEffort: Double,
    val progressPercent: Int,
    val breakdown: List<StateCount>,
    val dueDate: LocalDate?,
    val daysRemaining: Int?,
    val projectedFrom: LocalDate,
    val projectedEnd: LocalDate?,
    val projectedEndWithScopeMargin: LocalDate?,
    val forecastP50: LocalDate?,
    val forecastP85: LocalDate?,
    val forecastP95: LocalDate?,
    /** The chance to be done by the due date, a whole percentage (forecast R34); `null` without due date or without trial. */
    val onTimeChance: Int?,
    val risk: Risk,
    /** Whether its milestone is still open once every work item is closed, and nothing says that more will come (machine-learning R54). */
    val toClose: Boolean = false,
) {
    val total: Int get() = open + closed
    val remaining: Int get() = total - done
    val closedPercent: Int get() = percent(closed.toDouble(), total)
    val startDate: LocalDate? get() = day(milestone?.startDate)

    val span: ReleaseSpan get() = ReleaseSpan(release, startDate, projectedEnd, dueDate, remaining, risk == Risk.EMPTY)

    /** The end with the scope margin as the pages show it (forecast R32): for a release with a start date, when it is another day. */
    val shownMargin: LocalDate? get() = projectedEndWithScopeMargin?.takeIf { startDate != null && it != projectedEnd }

    /** The days from the due date to [end], negative when early; `null` without one of them. */
    fun slip(end: LocalDate?): Int? = if (end == null) null else dueDate?.daysUntil(end)
}

/** The day of the first ten characters of [text]; `null` when it is not a real day. */
internal fun day(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

/** [part] of [total] in whole percent, a half going to the even number; 0 of nothing. */
internal fun percent(part: Double, total: Int): Int = if (total == 0) 0 else round(100 * part / total).toInt()

/** What is done of [item] (forecast R10): 1 when it is closed, else its place in the workflow, short of 1, and 0 without a state. */
internal fun progressOf(item: FlowItem, workflowStates: List<String>): Double =
    if (!item.open) 1.0 else (workflowStates.indexOfFirst { it.equals(item.workflowState, ignoreCase = true) } + 1.0) / (workflowStates.size + 1)

/**
 * The cached [items] as the forecast reads them (forecast R1, R10), with the day the cache saw them enter their state
 * (storage R19), and without those closed without being done (product R12).
 */
fun flowItems(items: List<WorkItem>, workflowStates: List<String>): List<FlowItem> = items.filterNot { it.notDelivered }.map {
    FlowItem(it.number, it.state == WorkItemState.OPEN, it.closedAt, workflowState(it.labels, workflowStates), it.stateSince, it.milestone, it.milestoneDueDate, it.createdAt, it.releaseSince)
}

/** Where the cost of the workflow states comes from (forecast R29). */
enum class CostSource { RECORDED, AGES, UNIFORM, MIXED }

/** The cost in days of each workflow state of the profile, and what the costs rest on (forecast R29). */
data class StateCosts(val costs: Map<String, Double>, val source: CostSource)

/** The recorded durations a state needs for its median to be its cost (forecast R29). */
const val MIN_COST_SAMPLES = 3

/**
 * The cost of each of [workflowStates] on [today] (forecast R29): the median of its recorded [durations] from
 * [MIN_COST_SAMPLES], else the median age of the open [items] in it, else the mean of the costs known, 1 without any.
 */
fun stateCosts(durations: List<StateDuration>, items: List<FlowItem>, workflowStates: List<String>, today: LocalDate): StateCosts {
    fun median(days: List<Int>) = percentile(days.map(Int::toDouble).sorted(), 0.5)
    val sources = mutableSetOf<CostSource>()
    val known = workflowStates.associateWith { state ->
        val recorded = durations.filter { it.state.equals(state, ignoreCase = true) }.map { it.days }
        val ages = items.filter { it.open && it.workflowState.equals(state, ignoreCase = true) }.mapNotNull { day(it.stateSince)?.daysUntil(today)?.coerceAtLeast(0) }
        when {
            recorded.size >= MIN_COST_SAMPLES -> median(recorded).also { sources += CostSource.RECORDED }
            ages.isNotEmpty() -> median(ages).also { sources += CostSource.AGES }
            else -> null
        }
    }
    val fill = known.values.filterNotNull().average().takeUnless(Double::isNaN) ?: 1.0
    if (known.values.any { it == null }) sources += CostSource.UNIFORM
    return StateCosts(known.mapValues { it.value ?: fill }, sources.singleOrNull() ?: if (sources.isEmpty()) CostSource.UNIFORM else CostSource.MIXED)
}

/**
 * How much the releases grow after they start (forecast R30): the [items] that entered their release after its
 * start, over those that were there, all releases together; 0 when none was there. A release starts on the start
 * date of its milestone; without one it is left out, as nothing says what was planned from what was added.
 */
fun scopeGrowth(items: List<FlowItem>, milestones: List<Milestone>): Double {
    val starts = milestones.associate { it.title to day(it.startDate) }
    var added = 0
    var initial = 0
    for ((release, own) in items.filter { !it.release.isNullOrEmpty() }.groupBy { it.release!! }) {
        val entries = own.mapNotNull { day(it.releaseSince) }
        val start = starts[release] ?: continue
        added += entries.count { it > start }
        initial += entries.count { it <= start }
    }
    return if (initial > 0) added.toDouble() / initial else 0.0
}

/**
 * The readiness of every release of [milestones] or named by [items], by due date, those without one last, then by
 * title (forecast R10 to R13). [throughput] is in items a week; [costs] weighs what remains of an item by its state
 * (forecast R8), [samples] ask for the Monte Carlo dates and [scopeGrowth] inflates a second projection.
 */
fun releaseReadiness(
    items: List<FlowItem>,
    milestones: List<Milestone>,
    workflowStates: List<String>,
    nearFinalStates: List<String>,
    today: LocalDate,
    throughput: Double,
    holidays: Set<LocalDate> = emptySet(),
    samples: List<Int>? = null,
    trials: Int = FORECAST_TRIALS,
    costs: Map<String, Double>? = null,
    scopeGrowth: Double = 0.0,
): List<Readiness> {
    val known = milestones.associateBy { it.title }
    val grouped = items.filter { !it.release.isNullOrEmpty() }.groupBy { it.release!! }
    fun rank(item: FlowItem) = workflowStates.indexOfFirst { it.equals(item.workflowState, ignoreCase = true) }
    return (known.keys + grouped.keys).map { title ->
        val milestone = known[title]
        val own = grouped[title].orEmpty()
        val opened = own.filter { it.open }
        val left = own.filterNot { isDone(it, nearFinalStates) }
        val effort = if (costs == null) left.size.toDouble() else left.sumOf { remainingEffort(it.workflowState, costs, workflowStates) }
        val due = day(milestone?.dueDate) ?: own.firstNotNullOfOrNull { day(it.releaseDue) }
        val from = maxOf(today, day(milestone?.startDate) ?: today)
        fun after(weeks: Double) = Workdays.addBusinessDays(from, round(weeks * WORKING_DAYS_PER_WEEK).toInt(), holidays)
        val projects = left.isNotEmpty() && throughput > 0
        val end = if (projects) after(effort / throughput) else null
        // The weeks a trial may take and still end by the due date: the last whose date, counted as a percentile's, is not after it.
        val weeksToDue = due?.let { limit ->
            var inTime = -1
            var late = HORIZON_WEEKS + 1
            while (late - inTime > 1) {
                val middle = (inTime + late) / 2
                if (after(middle.toDouble()) <= limit) inTime = middle else late = middle
            }
            inTime
        }
        val forecast = if (samples != null && left.isNotEmpty()) monteCarloForecast(samples, effort, trials, within = weeksToDue) else null
        val slip = if (end == null) null else due?.daysUntil(end)
        Readiness(
            release = title,
            milestone = milestone,
            open = opened.size,
            closed = own.size - opened.size,
            done = own.size - left.size,
            remainingEffort = effort,
            progressPercent = percent(own.sumOf { progressOf(it, workflowStates) }, own.size),
            breakdown = opened.filter { rank(it) >= 0 }.groupBy(::rank).toList().sortedBy { it.first }.map { (rank, same) ->
                StateCount(workflowStates[rank], same.size, nearFinalStates.any { it.equals(workflowStates[rank], ignoreCase = true) })
            },
            dueDate = due,
            daysRemaining = due?.let(today::daysUntil),
            projectedFrom = from,
            projectedEnd = end,
            projectedEndWithScopeMargin = if (projects) after(effort * (1 + scopeGrowth) / throughput) else null,
            forecastP50 = forecast?.p50?.let { after(it.toDouble()) },
            forecastP85 = forecast?.p85?.let { after(it.toDouble()) },
            forecastP95 = forecast?.p95?.let { after(it.toDouble()) },
            onTimeChance = forecast?.chance,
            risk = when {
                own.isEmpty() -> Risk.EMPTY
                opened.isEmpty() -> Risk.DONE
                due != null && due < today -> Risk.OVERDUE
                due != null && today.daysUntil(due) < NEAR_DUE_DAYS && left.isNotEmpty() -> Risk.AT_RISK
                slip != null -> if (slip > 0) Risk.AT_RISK else Risk.OK
                left.isNotEmpty() && throughput <= 0 && due != null -> Risk.AT_RISK
                else -> Risk.OK
            },
            toClose = milestone?.open == true && own.isNotEmpty() && opened.isEmpty() &&
                (due != null && due < today || own.none { item -> day(item.releaseSince)?.let { it.daysUntil(today) < SETTLED_DAYS } == true }),
        )
    }.sortedWith(compareBy<Readiness>({ it.dueDate == null }, { it.dueDate }, { it.release }))
}

/** What [versionOverlaps] and [releaseRoadmap] read of a release. */
data class ReleaseSpan(val release: String, val startDate: LocalDate?, val projectedEnd: LocalDate?, val dueDate: LocalDate?, val remaining: Int = 0, val empty: Boolean = false) {
    /** Its due date, or a later projected end (forecast R14, R26); `null` without either. */
    val lastDay: LocalDate? get() = listOfNotNull(dueDate, projectedEnd).maxOrNull()
}

/** The releases a release overlaps, each with the days of the overlap (forecast R14). */
data class Overlap(val next: String? = null, val nextDays: Int? = null, val previous: String? = null, val previousDays: Int? = null)

/** The [releases] in the order of their versions, two of the same version by due date, the one without last (forecast R14). */
fun inVersionOrder(releases: List<ReleaseSpan>): List<ReleaseSpan> =
    releases.sortedWith(compareBy<ReleaseSpan, String>(VERSION_ORDER) { it.release }.thenBy { it.dueDate == null }.thenBy { it.dueDate })

/**
 * Whether several releases follow one another and none after the first declares its start, as those of GitHub: [starts],
 * in the order that compares them, then tell neither an overlap nor a gap (forecast R26).
 */
fun nothingToCompare(starts: List<LocalDate?>): Boolean = starts.size > 1 && starts.drop(1).all { it == null }

/**
 * The releases whose projected end passes the declared start of the next one, in the order of the versions, by
 * title (forecast R14): no date is moved, and a release that overlaps nothing is absent. The table of the releases and
 * the roadmap both show them (forecast R26).
 */
fun versionOverlaps(releases: List<ReleaseSpan>): Map<String, Overlap> {
    val overlaps = mutableMapOf<String, Overlap>()
    for ((current, next) in inVersionOrder(releases).zipWithNext()) {
        val days = current.projectedEnd?.let { end -> next.startDate?.daysUntil(end) }?.takeIf { it > 0 } ?: continue
        // A maintenance release may start once the later version is over.
        if (current.startDate != null && next.lastDay?.let { it < current.startDate } == true) continue
        overlaps[current.release] = (overlaps[current.release] ?: Overlap()).copy(next = next.release, nextDays = days)
        overlaps[next.release] = (overlaps[next.release] ?: Overlap()).copy(previous = current.release, previousDays = days)
    }
    return overlaps
}
