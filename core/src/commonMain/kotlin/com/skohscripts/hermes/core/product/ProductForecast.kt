package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.forecast.BEYOND
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FORECAST_TRIALS
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.WORKING_DAYS_PER_WEEK
import com.skohscripts.hermes.core.forecast.day
import com.skohscripts.hermes.core.forecast.remainingEffort
import com.skohscripts.hermes.core.forecast.trialWeeks
import com.skohscripts.wip.forecast.Percentiles
import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/** The work items that a tracker has done in the window of the samples, at least, for a product release to be given dates (product R34). */
const val MIN_CLOSINGS = 2

/** What remains of a product release in the tracker of that [name] (product R33): the [effort], the weekly [samples] of this tracker, and the day [from] which they count. */
class TrackerWork(val name: String, val effort: Double, val samples: List<Int>, val from: LocalDate)

/** When a tracker ends its part of a product release (product R33), `null` beyond the horizon, and the [last], whole % of the trials that end with it. */
class TrackerEnd(val work: TrackerWork, val p50: LocalDate?, val p85: LocalDate?, val p95: LocalDate?, val last: Int)

/** When a product release ends (product R33), `null` beyond the horizon: its dates, the [chance] to hold its due date, a whole % rounded down, and its [trackers]. */
class ProductForecast(val p50: LocalDate?, val p85: LocalDate?, val p95: LocalDate?, val chance: Int?, val trackers: List<TrackerEnd>)

/**
 * The end of a product release over the trackers where [work] remains, one at least (product R33): each trial draws the same
 * past weeks for every tracker, and ends with the last of them. [week] gives the day that a week of work leads to; [due] asks
 * for the chance.
 */
fun productForecast(work: List<TrackerWork>, due: LocalDate? = null, trials: Int = FORECAST_TRIALS, seed: Long = FORECAST_SEED, week: (LocalDate) -> LocalDate): ProductForecast {
    require(work.isNotEmpty() && work.distinctBy { it.samples.size }.size == 1) { "the trackers of a product release are sampled over the same weeks" }
    val ends = work.map { one ->
        // With one seed, a trial draws the same weeks whatever the samples hold and whatever remains (forecast R5).
        val weeks = trialWeeks(one.samples, one.effort, trials, seed)
        val days = generateSequence(one.from, week).take((weeks.filter { it != BEYOND }.maxOrNull() ?: 0) + 1).map { it.toEpochDays().toInt() }.toList()
        IntArray(trials) { trial -> if (weeks[trial] == BEYOND) BEYOND else days[weeks[trial]] }
    }
    val whole = IntArray(trials) { trial -> ends.maxOf { it[trial] } }
    val shares = DoubleArray(work.size)
    for (trial in 0 until trials) {
        val last = ends.indices.filter { ends[it][trial] == whole[trial] }
        for (one in last) shares[one] += 1.0 / last.size
    }
    fun percentiles(days: IntArray) = days.sorted().let { sorted -> listOf(50, 85, 95).map { percent -> sorted[Percentiles.rank(trials, percent) - 1].takeIf { it != BEYOND }?.let(LocalDate::fromEpochDays) } }
    val (p50, p85, p95) = percentiles(whole)
    return ProductForecast(
        p50, p85, p95, due?.toEpochDays()?.let { limit -> (100L * whole.count { it != BEYOND && it <= limit } / trials).toInt() },
        work.indices.map { index -> percentiles(ends[index]).let { (half, cautious, late) -> TrackerEnd(work[index], half, cautious, late, (100 * shares[index] / trials).toInt()) } },
    )
}

/** The pace of a tracker, whatever the release: its weekly [samples] and the [costs] of its workflow states, `null` without workflow (forecast R3, R29). */
class TrackerPace(val samples: List<Int>, val costs: Map<String, Double>?)

/** Why a product release has no date for the whole (product R34). */
enum class Without { NEVER_READ, HIERARCHY, LINKS, KEPT_OUT, NO_TRACKER, NO_SAMPLE }

/** The dates of what [remains] of a product release in each tracker: those of the whole, or "at the earliest" when something is [without] a date (product R33, R34). */
class ReleaseEnds(val remains: List<TrackerWork>, val forecast: ProductForecast?, val without: List<Pair<String, Without>>, private val ones: List<TrackerWork>) {
    /** Whether the [forecast] is that of the whole. */
    val whole: Boolean get() = forecast != null && without.isEmpty()

    /** The day from which the whole counts. */
    val from: LocalDate? get() = remains.minOfOrNull { it.from }

    /** The calendar days that half of the trials take when each work item counts as one, from [from] on: what a correction multiplies (product R35); `null` without a date for the whole. */
    fun median(): Int? = if (whole) medianDays(ones) else null
}

/** The calendar days that half of the trials take to end the [work], counted from the earliest day of its trackers; `null` beyond the horizon (product R35). */
fun medianDays(work: List<TrackerWork>, trials: Int = FORECAST_TRIALS): Int? =
    productForecast(work, trials = trials) { it.plus(1, DateTimeUnit.WEEK) }.p50?.let { work.minOf { one -> one.from }.daysUntil(it) }

/**
 * When what remains of the product release that [count] holds ends (product R33, R34), at the [pace] of each tracker, from
 * [today] on: with [items] and a [due] date of its own, or those of a scenario (machine-learning R49).
 */
fun releaseEnds(
    count: ReleaseCount, today: LocalDate, holidays: Set<LocalDate> = emptySet(), items: List<CountedItem> = count.items, due: LocalDate? = count.due?.date, pace: (ReleaseSource) -> TrackerPace,
): ReleaseEnds {
    val starts: Map<Pair<ReleaseSource?, String?>, LocalDate?> = count.milestones.associate { (it.source to it.release!!.title) to day(it.release.milestone?.startDate) }
    val left = items.filterNot { it.done }.groupBy { it.source }
    val paces = left.mapValues { (source) -> pace(source) }
    fun works(effort: (ReleaseSource, CountedItem) -> Double) = left.map { (source, own) ->
        TrackerWork(source.name, own.sumOf { effort(source, it) }, paces.getValue(source).samples, maxOf(today, own.minOf { starts[source to it.item.milestone] ?: today }))
    }
    val (paced, unpaced) = works { source, item -> paces.getValue(source).costs?.let { remainingEffort(item.flow.workflowState, it, source.workflowStates) } ?: 1.0 }.partition { it.samples.sum() >= MIN_CLOSINGS }
    val without = count.lacks.map { (name, lack) -> name to Without.valueOf(lack.name) } +
        count.parts.filter { it.state == PartState.KEPT_OUT || it.state == PartState.NO_TRACKER }.map { "${it.title} · ${it.source?.name ?: it.part.project}" to Without.valueOf(it.state.name) } +
        unpaced.map { it.name to Without.NO_SAMPLE }
    val forecast = if (paced.isEmpty()) null else productForecast(paced, due.takeIf { without.isEmpty() }) { Workdays.addBusinessDays(it, WORKING_DAYS_PER_WEEK, holidays) }
    return ReleaseEnds(paced + unpaced, forecast, without, works { _, _ -> 1.0 })
}

/** The product release that [count] holds as the pages read a release (product R67), with the dates of the whole that its [ends] give, for its [items] and its [due] date or those of a scenario. */
fun readiness(count: ReleaseCount, ends: ReleaseEnds, risk: Risk?, today: LocalDate, items: List<CountedItem> = count.items, due: LocalDate? = count.due?.date): Readiness {
    val dates = ends.forecast.takeIf { ends.whole }
    return Readiness(
        release = count.release.name, milestone = null, open = items.count { it.flow.open }, closed = items.count { !it.flow.open }, done = items.count { it.done },
        remainingEffort = ends.remains.sumOf { it.effort }, progressPercent = count.progressPercent, breakdown = emptyList(), dueDate = due, daysRemaining = due?.let(today::daysUntil),
        projectedFrom = ends.from ?: today, projectedEnd = null, projectedEndWithScopeMargin = null,
        forecastP50 = dates?.p50, forecastP85 = dates?.p85, forecastP95 = dates?.p95, onTimeChance = dates?.chance, risk = risk ?: Risk.OK,
    )
}

/** A work item of a product release that waits for a blocker of another tracker (product R36): the [wait], and the day the blocker is [planned] on, later than the release, `null` when it has none. */
class Unheld(val wait: Waiting, val planned: LocalDate?)

/**
 * What keeps the [cautious] date of the product release of [count] from holding (product R36): of the [waits] of the
 * product, those of a work item that remains in it for a blocker that it does not count, [planned] later or without a date.
 * The blocker planned last comes first.
 */
fun unheld(count: ReleaseCount, waits: List<Waiting>, cautious: LocalDate?, planned: (Waiting) -> LocalDate?): List<Unheld> {
    val left = count.items.filterNot { it.done }.map { it.ref }.toSet()
    val counted = count.items.map { it.ref }.toSet()
    return waits.filter { ItemRef(it.tracker, it.item.number) in left && it.blocker.ref !in counted }.map { Unheld(it, planned(it)) }
        .filter { it.planned == null || cautious != null && it.planned > cautious }
        .sortedWith(compareByDescending(nullsFirst()) { it.planned })
}
