package com.skohscripts.hermes.core.report

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.day
import com.skohscripts.hermes.core.forecast.leadDays
import com.skohscripts.hermes.core.forecast.oneDecimal
import com.skohscripts.hermes.core.forecast.percentile
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.queues.workflowState
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.round

/** The days of the sliding window of a report (weekly-report R1). */
const val REPORT_DAYS = 7

/** The bounds of the days a sliding window may take (weekly-report R1). */
val REPORT_DAYS_RANGE = 1..3650

/** The days of a slice of the throughput (weekly-report R5). */
const val SLICE_DAYS = 7

/** The groups a distribution keeps (weekly-report R6). */
const val SHARES_KEPT = 8

/** The group of the closed work items in the distribution by state (weekly-report R6). */
const val CLOSED_GROUP = "closed"

/**
 * From which day the blocked days and the release days of a tracker are known (weekly-report R12): those of before its first
 * refresh are bounds (storage R19). `null` when they all are.
 */
data class KnownFrom(val blocked: LocalDate? = null, val release: LocalDate? = null) {
    /** Whether the blocked days of a period that starts on [since] are known. */
    fun blockages(since: LocalDate) = blocked == null || blocked <= since

    /** Whether its release days are. */
    fun entries(since: LocalDate) = release == null || release <= since
}

/** The period of a report, both days included, and what happened in it (weekly-report R1, R2), from trackers that each know their days from [known] (R12). */
class ReportWindow(
    val since: LocalDate,
    val until: LocalDate,
    val created: List<WorkItem>,
    val closed: List<WorkItem>,
    val newBlockages: List<WorkItem>,
    val releaseEntries: List<WorkItem>,
    val known: List<KnownFrom> = listOf(KnownFrom()),
) {
    /** Whether each tracker knows the blocked days of the whole period (weekly-report R12). */
    val blockagesKnown: List<Boolean> get() = known.map { it.blockages(since) }

    /** Whether each tracker knows the release days of the whole period (weekly-report R12). */
    val entriesKnown: List<Boolean> get() = known.map { it.entries(since) }

    /** The calendar days the period covers. */
    val days: Int get() = since.daysUntil(until) + 1
}

/**
 * The period of a report on [today] (weekly-report R1): from [since] to [until], today without it, the two swapped
 * when reversed; without [since], the [days] before [until] and that day. With what happened in it (weekly-report R2). Of
 * several trackers, [known] has one element each, in the place that the number of a work item holds (`planKey`).
 */
fun reportWindow(
    items: List<WorkItem>, today: LocalDate, days: Int = REPORT_DAYS, since: LocalDate? = null, until: LocalDate? = null, known: List<KnownFrom> = listOf(KnownFrom()),
): ReportWindow {
    val end = until ?: today
    val start = since ?: end.minus(DatePeriod(days = days))
    val (from, to) = if (start > end) end to start else start to end
    fun inside(text: String?) = day(text)?.let { it in from..to } == true
    return ReportWindow(
        from, to,
        items.filter { inside(it.createdAt) }.sortedByDescending { it.createdAt },
        items.filter { inside(it.closedAt) }.sortedByDescending { it.closedAt },
        items.filter { it.state == WorkItemState.OPEN && inside(it.blockedSince) && known[placeOf(it.number)].blockages(from) },
        items.filter { it.state == WorkItemState.OPEN && it.milestone != null && inside(it.releaseSince) && known[placeOf(it.number)].entries(from) },
        known,
    )
}

/** Which way an indicator gets better (weekly-report R3). */
enum class Better { UP, DOWN, NEUTRAL }

/** A figure of the period against the previous one (weekly-report R3); [delta] is `null` when one of the two is missing, or when they do not count the same trackers (R12). */
data class Indicator(val key: String, val value: Double?, val previous: Double?, val better: Better, val comparable: Boolean = true) {
    val delta: Double? get() = if (value == null || previous == null || !comparable) null else oneDecimal(value - previous)
}

/** The work items created and closed in seven days of the period, or fewer at its end (weekly-report R5). */
data class Slice(val start: LocalDate, val end: LocalDate, val created: Int, val closed: Int)

/** A group of a distribution: [value] is `null` for the items that have none (weekly-report R6). */
data class Share(val value: String?, val count: Int, val percent: Int)

/** The statistics of a period (weekly-report R3 to R6). */
class PeriodStats(
    val previousSince: LocalDate,
    val previousUntil: LocalDate,
    val indicators: List<Indicator>,
    val leadTimeCount: Int,
    val leadTimeP85: Double?,
    val newBlockageAverageAge: Double?,
    val slices: List<Slice>,
    val slicePeak: Int,
    val activeCount: Int,
    val byState: List<Share>,
    val byRelease: List<Share>,
    val byAssignee: List<Share>,
)

/**
 * The statistics of [window] over [items], against the period of the same length that ends the day before (weekly-report R3 to R6).
 * [stateOf] and [releaseOf] name the groups of an item: the report of several trackers sets its own (product R46).
 */
fun reportPeriodStats(
    items: List<WorkItem>,
    window: ReportWindow,
    workflowStates: List<String>,
    stateOf: (WorkItem) -> String? = { workflowState(it.labels, workflowStates) },
    releaseOf: (WorkItem) -> String? = { it.milestone },
    assigneesOf: (WorkItem) -> List<String?> = { item -> item.assignees.ifEmpty { listOf(null) } },
): PeriodStats {
    val previousUntil = window.since.minus(DatePeriod(days = 1))
    val previousSince = previousUntil.minus(DatePeriod(days = window.days - 1))
    val previous = reportWindow(items, previousUntil, since = previousSince, until = previousUntil, known = window.known)
    fun leads(of: ReportWindow) = of.closed.filterNot { it.notDelivered }.mapNotNull { leadDays(it.createdAt, it.closedAt) }.sorted()
    fun median(leads: List<Double>) = if (leads.isEmpty()) null else oneDecimal(percentile(leads, 0.5))
    val leads = leads(window)
    fun count(key: String, better: Better, knows: (ReportWindow) -> List<Boolean> = { listOf(true) }, of: (ReportWindow) -> Int): Indicator {
        val (value, before) = listOf(window, previous).map { period -> of(period).toDouble().takeIf { true in knows(period) } }
        return Indicator(key, value, before, better, comparable = value == null || before == null || knows(window) == knows(previous))
    }
    val indicators = listOf(
        count("created", Better.NEUTRAL) { it.created.size },
        count("closed", Better.UP) { it.closed.size },
        count("net", Better.DOWN) { it.created.size - it.closed.size },
        count("blocked", Better.DOWN, { it.blockagesKnown }) { it.newBlockages.size },
        count("milestone", Better.NEUTRAL, { it.entriesKnown }) { it.releaseEntries.size },
        Indicator("lead", median(leads), median(leads(previous)), Better.DOWN),
    )
    val slices = generateSequence(window.since) { it.plus(DatePeriod(days = SLICE_DAYS)) }.takeWhile { it <= window.until }.map { start ->
        val end = minOf(start.plus(DatePeriod(days = SLICE_DAYS - 1)), window.until)
        Slice(start, end, window.created.count { day(it.createdAt)!! in start..end }, window.closed.count { day(it.closedAt)!! in start..end })
    }.toList()
    // Created or closed in the period, each once.
    val active = (window.created + window.closed).distinctBy { it.number }
    fun shares(values: List<String?>) = values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(SHARES_KEPT)
        .map { Share(it.key, it.value, round(100.0 * it.value / active.size).toInt()) }
    val ages = window.newBlockages.map { day(it.blockedSince)!!.daysUntil(window.until) }
    return PeriodStats(
        previousSince, previousUntil, indicators, leads.size, if (leads.isEmpty()) null else oneDecimal(percentile(leads, 0.85)),
        if (ages.isEmpty()) null else oneDecimal(ages.average()), slices, (slices.flatMap { listOf(it.created, it.closed) } + 1).max(), active.size,
        shares(active.map { if (it.state == WorkItemState.CLOSED) CLOSED_GROUP else stateOf(it) }),
        shares(active.map(releaseOf)),
        // A work item counts for each of its assignees.
        shares(active.flatMap(assigneesOf)),
    )
}

/** The work items that bear [label], in any case: the open ones first, each group by its latest update first (weekly-report R9). */
fun flaggedItems(items: List<WorkItem>, label: String?): List<WorkItem> {
    if (label.isNullOrEmpty()) return emptyList()
    return items.filter { item -> item.labels.any { it.equals(label, ignoreCase = true) } }
        .sortedByDescending { it.updatedAt.orEmpty().take(10) }.sortedBy { it.state != WorkItemState.OPEN }
}
