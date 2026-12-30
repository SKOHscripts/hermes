package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.backlog.DURATION_KEPT_DAYS
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.wip.forecast.Survival
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.round
import kotlin.time.DurationUnit
import kotlin.time.Instant

/** The share of the delivered work items that the delivery time covers (forecast R21). */
const val DELIVERY_TARGET = 0.85

/** The stuck work items listed, the furthest level first (forecast R23). */
const val STUCK_LISTED = 20

/** The past stays in a state from which an age is judged beside them (forecast R23). */
const val FEWEST_STAYS = 20

/**
 * The delivery time of a team (forecast R21): [targetPercent] % of its [sampleSize] delivered work items took
 * [days] days at most, half of them [medianDays]; [hitRatePercent] is the share delivered within [horizonDays].
 */
data class DeliveryTime(
    val sampleSize: Int,
    val targetPercent: Int,
    val days: Double? = null,
    val medianDays: Double? = null,
    val horizonDays: Int? = null,
    val hitRatePercent: Int? = null,
)

private fun instant(text: String?): Instant? = text?.let { runCatching { Instant.parse(it) }.getOrNull() }

/** The days, hours included, from the instant [createdAt] to the instant [closedAt]; `null` without one of them or when the second is before the first. */
internal fun leadDays(createdAt: String?, closedAt: String?): Double? {
    val created = instant(createdAt) ?: return null
    val closed = instant(closedAt) ?: return null
    return (closed - created).takeUnless { it.isNegative() }?.toDouble(DurationUnit.DAYS)
}

/** To one decimal, a half going to the even digit. */
internal fun oneDecimal(value: Double) = round(value * 10) / 10

/** The value at [share] of the sorted [values], between two of them in proportion. */
internal fun percentile(values: List<Double>, share: Double): Double {
    val rank = (values.size - 1) * share
    val low = rank.toInt()
    val high = minOf(low + 1, values.size - 1)
    return values[low] + (values[high] - values[low]) * (rank - low)
}

/** The delivery time over the closed [items] that have their two dates, in days from creation to closing (forecast R21). */
fun deliveryTime(items: List<FlowItem>, target: Double = DELIVERY_TARGET, horizonDays: Int? = null): DeliveryTime {
    val days = items.filter { !it.open }.mapNotNull { leadDays(it.createdAt, it.closedAt) }.sorted()
    val targetPercent = round(target * 100).toInt()
    if (days.isEmpty()) return DeliveryTime(0, targetPercent, horizonDays = horizonDays)
    return DeliveryTime(
        days.size, targetPercent, oneDecimal(percentile(days, target)), oneDecimal(percentile(days, 0.5)), horizonDays,
        horizonDays?.let { horizon -> round(100.0 * days.count { it <= horizon } / days.size).toInt() },
    )
}

/** The open work items of a workflow state by the days since they entered it (forecast R22): [oldest] is the number of the oldest. */
data class Bottleneck(val state: String, val count: Int, val medianDays: Double, val maxDays: Int, val oldest: Long, val nearFinal: Boolean, val bottleneck: Boolean = false)

/**
 * The states of [workflowStates], in that order, that hold open [items] with the day they entered it, on [today]
 * (forecast R22). The state of the highest median, above 0, is the bottleneck.
 */
fun stateBottlenecks(items: List<FlowItem>, workflowStates: List<String>, nearFinalStates: List<String>, today: LocalDate): List<Bottleneck> {
    val aged = items.filter { it.open && it.workflowState != null }.mapNotNull { item -> day(item.stateSince)?.let { item to it.daysUntil(today) } }
    val rows = workflowStates.mapNotNull { state ->
        val group = aged.filter { it.first.workflowState.equals(state, ignoreCase = true) }.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val ages = group.map { it.second }.sorted()
        val median = (ages[(ages.size - 1) / 2] + ages[ages.size / 2]) / 2.0
        Bottleneck(state, ages.size, median, ages.last(), group.maxBy { it.second }.first.id, nearFinalStates.any { it.equals(state, ignoreCase = true) })
    }
    val worst = rows.maxOfOrNull { it.medianDays } ?: 0.0
    return rows.map { it.copy(bottleneck = worst > 0 && it.medianDays == worst) }
}

/** How the age of an open work item compares with the past stays in its state, or with the delivery time (forecast R23), the furthest first. */
enum class AgeLevel { UNUSUAL, BEYOND_P85, BEYOND_MEDIAN, WITHIN_BOUNDS }

/**
 * What a stay in a workflow state lasts (forecast R23), from its [count] past stays and the [open] ones that go on: half of them are over by day
 * [median], 85 in 100 by [p85], 9 in 10 by [p90], `null` when too many go on to say it.
 */
data class UsualStay(val count: Int, val open: Int, val median: Int?, val p85: Int?, val p90: Int?) {
    fun level(ageDays: Int): AgeLevel = when {
        p90 != null && ageDays > p90 -> AgeLevel.UNUSUAL
        p85 != null && ageDays > p85 -> AgeLevel.BEYOND_P85
        median != null && ageDays > median -> AgeLevel.BEYOND_MEDIAN
        else -> AgeLevel.WITHIN_BOUNDS
    }
}

/**
 * The stays in each workflow state, named in lower case, that has [FEWEST_STAYS] past ones (forecast R23): the recorded [durations], the [items]
 * closed in a state over the days that those are kept, [today] included, and the open ones, whose stay goes on. One of 0 days counts for nothing.
 */
fun staysByState(durations: List<StateDuration>, items: List<FlowItem>, today: LocalDate): Map<String, List<Survival.Life>> {
    val there = items.mapNotNull { item ->
        val state = item.workflowState ?: return@mapNotNull null
        val entered = day(item.stateSince) ?: return@mapNotNull null
        if (item.open) return@mapNotNull state to Survival.Life(entered.daysUntil(today), ended = false)
        // No duration is recorded for one closed with its label still on (storage R20): it left no state.
        val left = day(item.closedAt)?.takeIf { it.daysUntil(today) <= DURATION_KEPT_DAYS } ?: return@mapNotNull null
        state to Survival.Life(entered.daysUntil(left), ended = true)
    }
    return (durations.map { it.state to Survival.Life(it.days, ended = true) } + there).filter { (_, stay) -> stay.days > 0 }.groupBy({ it.first.lowercase() }, { it.second })
        .filterValues { stays -> stays.count { it.ended } >= FEWEST_STAYS }
}

/** How long a stay lasts in each of the states of [staysByState] (forecast R23). */
fun usualStays(durations: List<StateDuration>, items: List<FlowItem>, today: LocalDate): Map<String, UsualStay> = staysByState(durations, items, today).mapValues { (_, stays) ->
    val curve = Survival.curve(stays)
    // 2 stays left of 20 are not quite 0.1 once multiplied.
    fun by(percent: Int) = curve.firstOrNull { it.open <= 1 - percent / 100.0 + 1e-9 }?.days
    val over = stays.count { it.ended }
    UsualStay(over, stays.size - over, by(50), by(85), by(90))
}

/** An open upstream work item and the days since it entered its [state] (forecast R23), judged beside the [usual] stay there, or the delivery time without it. */
data class StuckItem(val item: Long, val state: String, val release: String?, val ageDays: Int, val level: AgeLevel, val usual: UsualStay? = null)

/** The [rows] listed of the [total] open upstream work items, and the [counts] of them all by level (forecast R23). */
class StuckItems(val rows: List<StuckItem>, val counts: Map<AgeLevel, Int>, val total: Int)

/**
 * The open [items] in a state that is not near-final, by the days on [today] since they entered it, or since their creation when that day is
 * unknown, the furthest level then the oldest first, [listed] of them (forecast R23). An age is judged beside the [usual] stay in the state.
 * Without it, or without the day of entry, one above [p85] is beyond it, else one above [p50] is beyond the median; without a threshold its
 * level is not reached.
 */
fun stuckItems(
    items: List<FlowItem>, nearFinalStates: List<String>, today: LocalDate, p50: Double?, p85: Double?, listed: Int = STUCK_LISTED, usual: Map<String, UsualStay> = emptyMap(),
): StuckItems {
    val rows = items.mapNotNull { item ->
        val state = item.workflowState?.takeIf { item.open && nearFinalStates.none { near -> near.equals(it, ignoreCase = true) } } ?: return@mapNotNull null
        val entered = day(item.stateSince)
        val age = (entered ?: day(item.createdAt))?.daysUntil(today) ?: return@mapNotNull null
        val stay = if (entered == null) null else usual[state.lowercase()]
        val level = when {
            stay != null -> stay.level(age)
            p85 != null && age > p85 -> AgeLevel.BEYOND_P85
            p50 != null && age > p50 -> AgeLevel.BEYOND_MEDIAN
            else -> AgeLevel.WITHIN_BOUNDS
        }
        StuckItem(item.id, state, item.release, age, level, stay)
    }.sortedWith(compareBy<StuckItem> { it.level }.thenByDescending { it.ageDays })
    return StuckItems(rows.take(listed), AgeLevel.entries.associateWith { level -> rows.count { it.level == level } }, rows.size)
}
