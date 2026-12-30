package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.hermes.core.queues.planStep
import com.skohscripts.wip.forecast.Percentiles
import com.skohscripts.wip.forecast.Survival
import com.skohscripts.wip.holidays.Workdays
import kotlin.math.round
import kotlin.random.Random
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** The trials of a load (machine-learning § The load by person). */
private const val LOAD_TRIALS = 2_000

/** The next [weeks] of a load from [today] on, today included (machine-learning R33): their calendar [days], and how many of them are [working]. */
class LoadDays(weeks: Int, today: LocalDate, holidays: Set<LocalDate>) {
    val days: Int = weeks * DAYS_PER_WEEK
    val working: Int = today.minus(1, DateTimeUnit.DAY).let { Workdays.businessDaysBetween(it, it.plus(days, DateTimeUnit.DAY), holidays) }
}

/** The work that remains on some work items, in working days (machine-learning R33): 1, 5 and 9 trials in 10 do not exceed them. */
data class Load(val low: Int, val middle: Int, val high: Int)

/**
 * The workflow states where a stay counts as the work that remains on [item] (machine-learning § The load by person): its own once somebody
 * works on it, those of the development before; none when its state is not known, and `null` when nothing remains to do.
 */
fun statesOfWork(item: PlanItem, rules: QueueRules): List<String>? {
    // An item that is not blocked always has a step.
    val step = planStep(item.copy(blocked = false), rules)!!
    return when {
        !step.notStarted && !step.assigneeExpected -> null
        step.assigneeExpected || item.acceptance != null -> listOfNotNull(item.workflowState)
        else -> rules.stateQueues[Queue.DEVELOPMENT].orEmpty()
    }
}

/** The chance that a stay like these lasts more than each number of days, from 0 to [days] (machine-learning § The load by person): the curve of forecast R23. */
fun List<Survival.Life>.lasting(days: Int): DoubleArray {
    val curve = Survival.curve(this)
    return DoubleArray(days + 1) { age -> curve.lastOrNull { it.days <= age }?.open ?: 1.0 }
}

/**
 * What work items whose [stays] these are take in all over the next [days], one after the other (machine-learning § The load by person): each is the
 * chance that a stay lasts more than so many days ([StayCurve.lasting]). The same stays give the same load.
 */
fun load(stays: List<DoubleArray>, days: LoadDays): Load {
    val random = Random(FORECAST_SEED)
    val trials = IntArray(LOAD_TRIALS) {
        stays.sumOf { lasting ->
            val drawn = random.nextDouble()
            lasting.indexOfFirst { it <= drawn }.let { if (it < 0) days.days else it }
        }
    }.apply { sort() }
    fun at(percent: Int) = round(trials[Percentiles.rank(trials.size, percent) - 1].toDouble() * days.working / days.days).toInt()
    return Load(at(10), at(50), at(90))
}

/** How many of the [stays], from the first one on, must leave for the middle of the others to fit in [available] working days (machine-learning R33). */
fun takenOut(stays: List<DoubleArray>, days: LoadDays, available: Int): Int {
    var few = -1
    var enough = stays.size
    while (enough - few > 1) {
        val tried = (few + enough) / 2
        if (load(stays.drop(tried), days).middle <= available) enough = tried else few = tried
    }
    return enough
}
