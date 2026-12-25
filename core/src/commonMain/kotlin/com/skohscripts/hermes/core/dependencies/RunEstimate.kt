package com.skohscripts.hermes.core.dependencies

import kotlinx.serialization.Serializable
import kotlin.math.round

/** How long a run of a [kind] lasted, in [seconds], and when it ended, [recordedAt], an ISO instant in UTC (dependencies R43). */
@Serializable
data class RunDuration(val kind: String, val seconds: Double, val recordedAt: String)

/** How many runs of a kind the estimate reads, and the application keeps (dependencies R43). */
const val ESTIMATE_RUNS = 5

/**
 * How long a run of [kind] should last, in seconds: the mean of its [lastRuns] latest [runs], one measured at zero left
 * out, rounded; 0 without any (dependencies R43).
 */
fun runEstimate(runs: List<RunDuration>, kind: String, lastRuns: Int = ESTIMATE_RUNS): Int {
    val latest = runs.filter { it.kind == kind }.sortedByDescending { it.recordedAt }.take(lastRuns).map { it.seconds }.filter { it > 0 }
    // A half rounds to the even second, as in the reference.
    return if (latest.isEmpty()) 0 else round(latest.sum() / latest.size).toInt()
}

/** [runs] with [run], the [kept] latest of each kind only, the oldest first (dependencies R43). */
fun keepRun(runs: List<RunDuration>, run: RunDuration, kept: Int = ESTIMATE_RUNS): List<RunDuration> =
    (runs + run).sortedBy { it.recordedAt }.groupBy { it.kind }.values.flatMap { it.takeLast(kept) }.sortedBy { it.recordedAt }
