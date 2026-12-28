package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.queues.workflowState
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.round

/** The points a rebuilt burn-up holds at most, the day of the measure not counted (forecast R18). */
const val BURN_POINTS = 120

/** The days a burn-up chart spans at least, and those it shows before the day at least (forecast R19). */
const val BURNUP_WINDOW_DAYS = 365
const val BURNUP_PAST_DAYS = 90

/** The item numbers a failed check of the go/no-go lists at most (forecast R20). */
const val GATE_LISTED = 6

/** What a release held on a day (forecast R18). */
data class BurnPoint(val date: LocalDate, val open: Int, val delivered: Int) {
    val scope: Int get() = open + delivered
}

/** The burn-up of a release (forecast R31): the [rebuilt] points before the first of the [snapshots], then the snapshots. */
fun burnSeries(rebuilt: List<BurnPoint>, snapshots: List<BurnPoint>): List<BurnPoint> =
    if (snapshots.isEmpty()) rebuilt else rebuilt.filter { it.date < snapshots.first().date } + snapshots

/**
 * The burn-up of [items] rebuilt from their creation and closing dates, from the first creation to [today]
 * (forecast R18): an item counts from the day it was created, and as delivered from the day it was closed.
 */
fun reconstructBurn(items: List<FlowItem>, today: LocalDate, maxPoints: Int = BURN_POINTS): List<BurnPoint> {
    val dated = items.mapNotNull { item -> day(item.createdAt)?.let { it to day(item.closedAt) } }
    val first = dated.minOfOrNull { it.first } ?: return emptyList()
    val span = maxOf(first.daysUntil(today), 0)
    val offsets = (0..span step maxOf(1, span / maxPoints)).toMutableList()
    if (offsets.last() != span) offsets += span // always ends on the day of the measure
    return offsets.map { offset ->
        val at = first.plus(offset, DateTimeUnit.DAY)
        val created = dated.filter { it.first <= at }
        val delivered = created.count { (_, closed) -> closed != null && closed <= at }
        BurnPoint(at, created.size - delivered, delivered)
    }
}

/** A point of a chart, from its left and from its top, to one decimal. */
data class ChartPoint(val x: Double, val y: Double)

/** The line of a forecast percentile, "p50" or "p85", from the last delivered point to the scope at [date]. */
data class ForecastLine(val percentile: String, val date: LocalDate, val line: List<ChartPoint>)

/** The geometry of a burn-up (forecast R19): a line is empty, and a mark `null`, when the chart has none. */
class BurnupChart(
    val scopeLine: List<ChartPoint>,
    val deliveredLine: List<ChartPoint>,
    val projectionLine: List<ChartPoint>,
    val projectionDate: LocalDate?,
    val forecastLines: List<ForecastLine>,
    val dueX: Double?,
    val yMax: Int,
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
    /** The first day of each month of the window, of one month in n over a long one, and where it stands. */
    val months: List<Pair<LocalDate, Double>>,
)

private fun tenth(value: Double) = round(value * 10) / 10

/**
 * The burn-up chart of [series], in date order, on a window that ends on the latest of [today], [dueDate],
 * [projectedEnd], [p50] and [p85] and spans [BURNUP_WINDOW_DAYS] days, more when [BURNUP_PAST_DAYS] days before
 * [today] ask for it (forecast R19); `null` without a point.
 */
fun burnupChart(
    series: List<BurnPoint>,
    today: LocalDate,
    dueDate: LocalDate? = null,
    projectedEnd: LocalDate? = null,
    p50: LocalDate? = null,
    p85: LocalDate? = null,
    width: Double = 100.0,
    height: Double = 36.0,
): BurnupChart? {
    if (series.isEmpty()) return null
    val end = listOfNotNull(today, dueDate, projectedEnd, p50, p85).max()
    val start = minOf(end.minus(BURNUP_WINDOW_DAYS, DateTimeUnit.DAY), today.minus(BURNUP_PAST_DAYS, DateTimeUnit.DAY))
    val days = start.daysUntil(end)
    // The history before the window is cut: the lines start from what it held at the left edge.
    val (before, inside) = series.partition { it.date < start }
    val shown = listOfNotNull(before.lastOrNull()?.copy(date = start)) + inside
    val yMax = shown.maxOf { it.scope }.coerceAtLeast(1)
    fun x(date: LocalDate) = tenth((start.daysUntil(date).toDouble() / days).coerceIn(0.0, 1.0) * width)
    fun point(date: LocalDate, value: Int) = ChartPoint(x(date), tenth(height - value.toDouble() / yMax * height))
    val last = shown.last()
    val remains = last.open > 0
    fun to(date: LocalDate) = listOf(point(last.date, last.delivered), point(date, last.scope))
    val months = generateSequence(LocalDate(start.year, start.month, 1)) { it.plus(1, DateTimeUnit.MONTH) }.dropWhile { it < start }.takeWhile { it <= end }
    // One mark in n over a longer window, so that they stay apart.
    val every = (days + BURNUP_WINDOW_DAYS - 1) / BURNUP_WINDOW_DAYS
    return BurnupChart(
        scopeLine = shown.map { point(it.date, it.scope) },
        deliveredLine = shown.map { point(it.date, it.delivered) },
        projectionLine = if (remains && projectedEnd != null) to(projectedEnd) else emptyList(),
        projectionDate = projectedEnd.takeIf { remains },
        forecastLines = if (!remains) emptyList() else listOfNotNull(p50?.let { ForecastLine("p50", it, to(it)) }, p85?.let { ForecastLine("p85", it, to(it)) }),
        dueX = dueDate?.let(::x),
        yMax = yMax,
        windowStart = start,
        windowEnd = end,
        months = months.filterIndexed { index, _ -> index % every == 0 }.map { it to x(it) }.toList(),
    )
}

/** What the go/no-go reads of a work item (forecast R20): [requestBlockers] holds every request its description lists. */
data class GateItem(
    val id: Long,
    val open: Boolean = true,
    val workflowState: String? = null,
    val mustHave: Boolean = false,
    val blockedBy: List<Long> = emptyList(),
    val requestBlockers: List<Long> = emptyList(),
    /** Whether a work item of another project, which is not closed, blocks it (product R18, R19). */
    val blockedElsewhere: Boolean = false,
)

/** The six checks of the go/no-go, in order (forecast R20). */
enum class GateCheck { ALL_CLOSED, MUST_HAVE_CLOSED, NO_BLOCKED_ITEM, REMAINING_NEAR_FINAL, DUE_DATE_SET, NO_PROJECTED_SLIP }

/**
 * One check (forecast R20). A failed one says how much: [count], the open items, those upstream of the near-final
 * states or the days of slip, or [items], the first numbers of the must-have or blocked items.
 */
data class GateResult(val check: GateCheck, val ok: Boolean, val count: Int? = null, val items: List<Long> = emptyList())

/** The go/no-go of a release (forecast R20): "go" when every check passes. */
class GoNoGo(val checks: List<GateResult>) {
    val go: Boolean get() = checks.all { it.ok }
}

/** The cached [items] as the go/no-go reads them (forecast R20), [mustHaveLabel] being the label of a must-have item, with their [links] in a product of several trackers. */
fun gateItems(items: List<WorkItem>, dependencies: DependencySettings, mustHaveLabel: String?, workItemLink: Regex, requestLink: Regex, links: TrackerLinks? = null): List<GateItem> {
    val format = dependencies.sectionFormat(workItemLink, requestLink)
    return items.map { item ->
        val declared = links?.blockers?.get(item.number) ?: declaredBlockers(item.description, format)
        GateItem(
            item.number, item.state == WorkItemState.OPEN, workflowState(item.labels, dependencies.workflowStates),
            mustHaveLabel != null && item.labels.any { it.equals(mustHaveLabel, ignoreCase = true) }, declared.workItems, declared.requests,
            declared.elsewhere.any { it.status != BlockerStatus.CLOSED },
        )
    }
}

/**
 * The go/no-go of the [release] items (forecast R20): [all] holds every work item of the project, where the blockers
 * are looked up, and [slipDays] is the slip of the projected end.
 */
fun goNoGo(release: List<GateItem>, all: List<GateItem>, nearFinalStates: List<String>, dueDate: LocalDate?, slipDays: Int?): GoNoGo {
    val open = release.filter { it.open }
    val stillOpen = all.filter { it.open }.map { it.id }.toSet()
    fun listed(check: GateCheck, failing: List<GateItem>) = GateResult(check, failing.isEmpty(), items = failing.take(GATE_LISTED).map { it.id })
    fun counted(check: GateCheck, count: Int) = GateResult(check, count == 0, count.takeIf { it > 0 })
    val upstream = open.count { item -> nearFinalStates.none { it.equals(item.workflowState, ignoreCase = true) } }
    return GoNoGo(
        listOf(
            counted(GateCheck.ALL_CLOSED, open.size),
            listed(GateCheck.MUST_HAVE_CLOSED, open.filter { it.mustHave }),
            // A blocker that is closed, or a number that the project does not hold, blocks nothing; a listed request always does.
            listed(GateCheck.NO_BLOCKED_ITEM, open.filter { item -> item.blockedBy.any { it in stillOpen } || item.requestBlockers.isNotEmpty() || item.blockedElsewhere }),
            counted(GateCheck.REMAINING_NEAR_FINAL, upstream),
            GateResult(GateCheck.DUE_DATE_SET, dueDate != null),
            counted(GateCheck.NO_PROJECTED_SLIP, maxOf(slipDays ?: 0, 0)),
        ),
    )
}
