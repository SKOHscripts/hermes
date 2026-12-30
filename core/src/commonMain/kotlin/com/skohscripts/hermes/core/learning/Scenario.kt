package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.NEAR_DUE_DAYS
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import kotlinx.datetime.LocalDate

/** What the end of a release is read on (machine-learning R49): the past releases, the trials, or the throughput alone. */
enum class EndKind { CORRECTED, FORECAST, PROJECTED }

/** The end of a release as one [kind] of dates gives it (machine-learning R49): a [median] and a [cautious] date, `null` beyond the horizon, and the [chance] to hold its due date. */
data class ReleaseEnd(val kind: EndKind, val median: LocalDate?, val cautious: LocalDate?, val chance: Int?)

/**
 * The end of the release of [row] (machine-learning R49): of the [kind] asked, else of the first that it has, the [corrected]
 * dates, those of the trials, then that of the throughput when half of the trials do not end, which has no cautious date. `null` without it.
 */
fun releaseEnd(row: Readiness, corrected: CorrectedDates?, kind: EndKind? = null): ReleaseEnd? = when {
    kind != EndKind.FORECAST && kind != EndKind.PROJECTED && corrected != null -> ReleaseEnd(EndKind.CORRECTED, corrected.p50, corrected.p85, corrected.chance)
    (kind == null || kind == EndKind.FORECAST) && row.forecastP50 != null -> ReleaseEnd(EndKind.FORECAST, row.forecastP50, row.forecastP85, row.onTimeChance)
    (kind == null || kind == EndKind.PROJECTED) && row.projectedEnd != null -> ReleaseEnd(EndKind.PROJECTED, row.projectedEnd, null, row.onTimeChance)
    else -> null
}

/**
 * The risk of the release of [row] by the dates that its page reads first (forecast R13): once it has [corrected] ones, their
 * median takes the place of the projected end in the rule of the slip. Beyond the horizon, it is after the due date.
 */
fun riskOf(row: Readiness, corrected: CorrectedDates?): Risk {
    val due = row.dueDate
    if (corrected == null || due == null || row.daysRemaining!! < NEAR_DUE_DAYS) return row.risk
    return if (corrected.p50.let { it == null || it > due }) Risk.AT_RISK else Risk.OK
}

/** One change of a release (machine-learning R49): [without] these work items, and with another [due] date, `null` for its own. */
data class Change(val without: Set<Long> = emptySet(), val due: LocalDate? = null)

/**
 * The readiness of the release of [row] under a [change] (machine-learning R49), by the [readiness] that gave [row] from the
 * same [items]: the same pace, samples and seed, so that a change that changes nothing gives the same figures.
 */
fun scenario(row: Readiness, items: List<FlowItem>, change: Change, readiness: (List<FlowItem>, List<Milestone>) -> List<Readiness>): Readiness {
    val due = (change.due ?: row.dueDate)?.toString()
    // A release that only its work items name has their due date, which would leave with the one that bears it.
    val milestone = row.milestone?.copy(dueDate = due) ?: Milestone(0, row.release, open = true, dueDate = due)
    return readiness(items.filter { it.release == row.release && it.id !in change.without }, listOf(milestone)).single()
}
