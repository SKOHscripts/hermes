package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.queues.epochDay
import kotlin.random.Random

/** The window of the team throughput, in weeks (forecast R2). */
const val THROUGHPUT_WEEKS = 12

/** The window of the weekly samples, in weeks (forecast R3). */
const val SAMPLE_WEEKS = 26

/** The trials of a forecast (forecast R4). */
const val FORECAST_TRIALS = 10_000

/** The seed of a forecast when the caller gives none (forecast R5). */
const val FORECAST_SEED = 1234L

/** The weeks after which a trial stops, "beyond the horizon": 10 years (forecast R6). */
const val HORIZON_WEEKS = 520

/** The weeks above 0 under which a forecast says it is unreliable (forecast R6). */
const val MIN_ACTIVE_WEEKS = 4

/**
 * What the forecast reads of a work item (forecast R1): [workflowState] is its state as the profile names it,
 * [closedAt] and [stateSince] are the tracker's ISO 8601 texts, read by their first ten characters; [release] is
 * the title of its release and [releaseDue] the due date the item carries for it (forecast R10); [createdAt] is read
 * by the burn-up (forecast R18), and [releaseSince], the day it entered its release, by the scope growth (forecast R30).
 */
data class FlowItem(
    val id: Long,
    val open: Boolean = true,
    val closedAt: String? = null,
    val workflowState: String? = null,
    val stateSince: String? = null,
    val release: String? = null,
    val releaseDue: String? = null,
    val createdAt: String? = null,
    val releaseSince: String? = null,
)

/** How a throughput was measured (forecast R2). */
enum class ThroughputBasis { RECENT, EXTENDED, NONE }

/** The items done per week, what the figure rests on, and the window of [weeks] it was looked for in (forecast R2). */
data class Throughput(val perWeek: Double, val basis: ThroughputBasis, val weeks: Int = THROUGHPUT_WEEKS)

/**
 * A Monte Carlo forecast (forecast R4 to R6): the percentiles in weeks, `null` without a forecast or beyond the
 * horizon, and what they rest on.
 */
data class Forecast(
    val p50: Int?,
    val p85: Int?,
    val p95: Int?,
    val trials: Int,
    val seed: Long,
    val sampleWeeks: Int,
    val activeWeeks: Int,
    val beyondHorizon: Int = 0,
    /** The trials that ended within the weeks asked (forecast R33); `null` when no chance was asked or no trial ran. */
    val endedWithin: Int? = null,
) {
    /** False under [MIN_ACTIVE_WEEKS] weeks above 0: the forecast is given, and not to be trusted. */
    val reliable: Boolean get() = activeWeeks >= MIN_ACTIVE_WEEKS

    /**
     * The chance to end within the weeks asked, a whole percentage (forecast R33). Rounded down: 85 or more exactly when
     * the P85 is in time, as both then say that the trial of rank 0.85 × n is, and 100 only when every trial is.
     */
    val chance: Int? get() = endedWithin?.let { (100L * it / trials).toInt() }
}

/** True when [item] is closed or in one of [nearFinalStates], compared without case (forecast R1). */
fun isDone(item: FlowItem, nearFinalStates: List<String>): Boolean = !item.open || nearFinal(item, nearFinalStates)

/** The day [item] became done, counted from 1970-01-01; `null` when it is not done or the day is unknown (forecast R1). */
fun doneDay(item: FlowItem, nearFinalStates: List<String>): Long? = when {
    !item.open -> epochDay(item.closedAt)
    nearFinal(item, nearFinalStates) -> epochDay(item.stateSince)
    else -> null
}

private fun nearFinal(item: FlowItem, nearFinalStates: List<String>) =
    item.workflowState != null && nearFinalStates.any { it.equals(item.workflowState, ignoreCase = true) }

/** The team throughput on [today] (`YYYY-MM-DD`) over the last [weeks], or since the earliest done day (forecast R2). */
fun teamThroughput(items: List<FlowItem>, nearFinalStates: List<String>, today: String, weeks: Int = THROUGHPUT_WEEKS): Throughput {
    val day = day(today, weeks)
    val done = items.mapNotNull { doneDay(it, nearFinalStates) }
    val recent = done.count { it >= day - weeks * 7L }
    return when {
        recent > 0 -> Throughput(recent.toDouble() / weeks, ThroughputBasis.RECENT, weeks)
        done.isEmpty() -> Throughput(0.0, ThroughputBasis.NONE, weeks)
        // The earliest done day is before the window, so the span is longer than a week: no division by 0.
        else -> Throughput(done.size / ((day - done.min()) / 7.0), ThroughputBasis.EXTENDED, weeks)
    }
}

/** The items done in each of the [weeks] weeks that end on [today] (`YYYY-MM-DD`), the most recent first (forecast R3). */
fun weeklyThroughputSamples(items: List<FlowItem>, nearFinalStates: List<String>, today: String, weeks: Int = SAMPLE_WEEKS): List<Int> {
    val day = day(today, weeks)
    val counts = IntArray(weeks)
    for (item in items) {
        val age = day - (doneDay(item, nearFinalStates) ?: continue)
        if (age in 0 until weeks * 7L) counts[(age / 7).toInt()]++
    }
    return counts.toList()
}

private fun day(today: String, weeks: Int): Long {
    require(weeks >= 1) { "a window of $weeks weeks" }
    return requireNotNull(epochDay(today)) { "not a day: $today" }
}

/**
 * The weeks needed to cover [remaining] when each week delivers one of [samples], drawn with replacement
 * (forecast R4 to R6). Each trial has its own generator, derived from [seed] and its number: a trial draws the same
 * weeks whatever [remaining], so more work never gives fewer weeks. With [within], the forecast also counts the trials
 * that took at most that many weeks (forecast R33).
 */
fun monteCarloForecast(samples: List<Int>, remaining: Double, trials: Int = FORECAST_TRIALS, seed: Long = FORECAST_SEED, within: Int? = null): Forecast {
    require(samples.none { it < 0 }) { "a negative sample" }
    val active = samples.count { it > 0 }
    if (remaining <= 0) return Forecast(0, 0, 0, 0, seed, samples.size, active)
    if (active == 0 || trials <= 0) return Forecast(null, null, null, 0, seed, samples.size, active)
    val weeks = IntArray(trials) { trial ->
        val random = Random(mix(seed + (trial + 1) * GOLDEN))
        var covered = 0L
        var drawn = 0
        while (covered < remaining && drawn < HORIZON_WEEKS) {
            covered += samples[random.nextInt(samples.size)]
            drawn++
        }
        if (covered < remaining) BEYOND else drawn
    }
    weeks.sort()
    fun percentile(percent: Int) = weeks[percentileRank(trials, percent) - 1].takeIf { it != BEYOND }
    // A trial beyond the horizon has no week to compare: it is never in time, whatever is asked.
    val inTime = within?.let { limit -> weeks.count { it != BEYOND && it <= limit } }
    return Forecast(percentile(50), percentile(85), percentile(95), trials, seed, samples.size, active, weeks.count { it == BEYOND }, inTime)
}

/** The nearest rank, from 1 to [n], of the percentile [percent] among [n] sorted results; 0 for none (forecast R4). */
fun percentileRank(n: Int, percent: Int): Int = if (n <= 0) 0 else ((percent.toLong() * n + 99) / 100).coerceIn(1L, n.toLong()).toInt()

/** A trial beyond the horizon: sorted after every number of weeks. */
private const val BEYOND = Int.MAX_VALUE

/** The 64-bit golden-ratio constant of SplitMix64 (0x9E3779B97F4A7C15). */
private const val GOLDEN = -7046029254386353131L

/** The SplitMix64 finaliser: neighbouring trial numbers give unrelated generators. */
private fun mix(x: Long): Long {
    var z = x
    z = (z xor (z ushr 30)) * -4658895280553007687L // 0xBF58476D1CE4E5B9
    z = (z xor (z ushr 27)) * -7723592293110705685L // 0x94D049BB133111EB
    return z xor (z ushr 31)
}

private val NUMBER = Regex("[0-9]+")

private val VERSION_KEYS = Comparator<List<Long>> { a, b ->
    when {
        a.isEmpty() || b.isEmpty() -> a.isEmpty().compareTo(b.isEmpty())
        else -> a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x.compareTo(y) } ?: a.size.compareTo(b.size)
    }
}

/** The order of release titles by version: their numbers compared as numbers, a title without one last (forecast R7). */
val VERSION_ORDER: Comparator<String> = compareBy(VERSION_KEYS) { title ->
    // shortcut: a number past a signed 64-bit integer compares as the largest one; no release is numbered that far.
    NUMBER.findAll(title).map { it.value.toLongOrNull() ?: Long.MAX_VALUE }.toList()
}

/** [titles] in the order of their versions (forecast R7). */
fun versionOrder(titles: List<String>): List<String> = titles.sortedWith(VERSION_ORDER)

/**
 * The share, from 0 to 1, of the workflow that remains for an item in [workflowState], each of [workflowStates]
 * weighing its cost in [costs] (forecast R8): 1 without a known state or a positive total.
 */
fun remainingEffort(workflowState: String?, costs: Map<String, Double>, workflowStates: List<String>): Double {
    val total = workflowStates.sumOf { costs[it] ?: 0.0 }
    val rank = workflowStates.indexOfFirst { it.equals(workflowState, ignoreCase = true) }
    return if (total <= 0 || rank < 0) 1.0 else workflowStates.drop(rank).sumOf { costs[it] ?: 0.0 } / total
}
