package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.HORIZON_WEEKS
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.monteCarloForecast
import com.skohscripts.wip.forecast.Percentiles
import com.skohscripts.wip.holidays.Workdays
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Under this many past releases given such a chance, what it was worth is not said (machine-learning R65). */
const val WORTH_RELEASES = 5

/** What the releases of the other projects weigh in all at most, each release of the project weighing 1 (machine-learning R10). */
const val OTHERS_WEIGHT = 5

/**
 * The misses of the releases of 34 public projects (machine-learning § The past of the releases): what 5, 10, … 100 % of
 * them did not exceed. Measured once, on 2026-12-29: to change them is to measure again (machine-learning § Decisions and pitfalls).
 */
private val PUBLIC_MISSES = listOf(0.189, 0.283, 0.41, 0.546, 0.707, 0.895, 1.1, 1.32, 1.57, 1.89, 2.26, 2.78, 3.28, 3.98, 4.88, 5.94, 7.68, 10.5, 17.8, 191.0)

/** The forecast that counts for its own days, the longest that counts for less than its share, and how fast one counts (measured with the misses). */
const val USUAL_DAYS = 28
private const val LONG_DAYS = 56
private const val COUNTS = 0.2

/** The days that a forecast of [median] days counts for (machine-learning § The past of the releases): a short one is exceeded far more than a long one. */
internal fun countedDays(median: Int): Double = USUAL_DAYS * (minOf(median, LONG_DAYS).toDouble() / USUAL_DAYS).pow(COUNTS) * maxOf(1.0, median.toDouble() / LONG_DAYS)

/** What multiplies a forecast of [median] days to correct it by a [miss] (machine-learning R66). */
fun multiplier(median: Int, miss: Double): Double = countedDays(median) * miss / median

/**
 * By how much reality exceeded the forecasts of the past (machine-learning R64): the [read] misses of the [own] releases of
 * the project and of [others], which come from [projects] other projects in [trackers] trackers, beside those of the
 * public releases that HERMES ships.
 */
class Correction(read: List<Percentiles.Sample>, val own: Int, val others: Int = 0, val projects: Int = 0, val trackers: Int = 0) {
    /** The releases that the public ones count for: they complete those of the other projects (machine-learning R10). */
    val shippedReleases: Int = maxOf(0, OTHERS_WEIGHT - others)

    /** The base holds no delivered release: the public ones are alone. */
    val shipped: Boolean get() = own + others == 0

    /** The misses that 10 % of the past, then half and 85 % of it, did not exceed: they multiply what the forecast counts for. */
    val early: Double
    val half: Double
    val cautious: Double

    /**
     * The misses that 1, 2, … 100 % of the past did not exceed: all that a chance reads. The past keeps a correction for each of
     * its releases, and with every miss in each, 2,000 releases would fill the memory of HERMES.
     */
    private val shares: DoubleArray

    init {
        val misses = (read + PUBLIC_MISSES.map { Percentiles.Sample(it, shippedReleases.toDouble() / PUBLIC_MISSES.size) }).filter { it.weight > 0 }.sortedBy { it.value }
        early = Percentiles.weighted(misses, 0.1)!!
        half = Percentiles.weighted(misses, 0.5)!!
        cautious = Percentiles.weighted(misses, 0.85)!!
        // In the order in which their weights are added for the dates: the chance adds them the same way.
        var sum = 0.0
        val reached = DoubleArray(misses.size) { index -> misses[index].weight.let { sum += it; sum } }
        var at = 0
        shares = DoubleArray(100) { share ->
            while (reached[at] < (share + 1) / 100.0 * sum) at++
            misses[at].value
        }
    }

    /**
     * The chance that a release ends in time, when a miss is [inTime] or not: the share of the misses that are, a whole
     * percentage rounded down (machine-learning R65); `null` for a project without a delivered release. It is 85 or more exactly
     * when the corrected P85 is in time, as both add the same weights in the same order.
     */
    fun chance(inTime: (Double) -> Boolean): Int? = if (own == 0) null else shares.takeWhile(inTime).size
}

/** The [median] time to the P50, in calendar days, corrected by a [miss]: a day at least. */
private fun corrected(median: Int, miss: Double): Int = maxOf(1, round(countedDays(median) * miss).toInt())

/**
 * The correction of a forecast made on [day] for a release of [project], from the releases of [past] that ended before
 * that day (machine-learning R10, R64). A release of the project weighs 1, those of the other projects as much, and 5 in
 * all at most, whatever the number of days each was replayed on; the public ones complete these 5. The [release] to
 * correct never counts for itself: 90 % of its work items may be done already.
 */
fun correction(past: List<PastRelease>, project: BaseProject, day: LocalDate, release: String? = null): Correction {
    val ended = past.filter { it.end < day && !(it.project == project && it.title == release) }
    val (own, others) = ended.partition { it.project == project }
    fun misses(releases: List<PastRelease>, weight: Double) = releases.flatMap { release -> release.cases.map { Percentiles.Sample(it.took / countedDays(it.p50), weight / release.cases.size) } }
    val projects = others.map { it.project }.distinct()
    return Correction(misses(own, 1.0) + misses(others, minOf(1.0, OTHERS_WEIGHT.toDouble() / others.size)), own.size, others.size, projects.size, projects.distinctBy { it.tracker }.size)
}

/**
 * The day that a forecast of [median] days made [from] a day ends on, corrected by a [miss] (machine-learning R64): the next
 * working day for a day off, `null` beyond the horizon.
 */
private fun end(from: LocalDate, median: Int, miss: Double, holidays: Set<LocalDate>): LocalDate? {
    val days = corrected(median, miss)
    if (days > HORIZON_WEEKS * DAYS_PER_WEEK) return null
    val day = from.plus(days, DateTimeUnit.DAY)
    return if (Workdays.isWorkday(day, holidays)) day else Workdays.addBusinessDays(day, 1, holidays)
}

/** The most bars that show the share of each week: over as many weeks, a bar holds several (machine-learning R48). */
const val WEEK_BARS = 26

/**
 * The [share] of the outcomes, in whole %, that end in the [weeks] weeks from the Monday [from], and that of those that end
 * [by] their last day (machine-learning R48). What ends later than every bar has no number of [weeks].
 */
data class WeekShare(val from: LocalDate, val weeks: Int?, val share: Int, val by: Int)

/**
 * The corrected dates of a release, `null` beyond the horizon, and its corrected chance to hold its due date
 * (machine-learning R64, R65), from its [median] time, in calendar days, counted [from] a day, and its [correction].
 */
data class CorrectedDates(
    val p50: LocalDate?, val p85: LocalDate?, val chance: Int?, val median: Int, val correction: Correction, val from: LocalDate, private val holidays: Set<LocalDate> = emptySet(),
) {
    /** The day that 10 % of the outcomes do not exceed (machine-learning R48). */
    val p10: LocalDate? get() = end(from, median, correction.early, holidays)

    /** The corrected chance to be done by [day] (machine-learning R48, R65); `null` for a project without a delivered release. */
    fun chanceBy(day: LocalDate): Int? = correction.chance { miss -> end(from, median, miss, holidays)?.let { it <= day } == true }

    /**
     * The share of the outcomes that end in each week, from that of the start to that of the day [until], then the share of
     * those that end later (machine-learning R48): what the chance by the end of a bar adds to that of the bar before, so that
     * they add up to 100. Empty without a chance.
     */
    fun byWeek(until: LocalDate): List<WeekShare> {
        val monday = from.minus(from.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
        val weeks = maxOf(0, monday.daysUntil(until)) / DAYS_PER_WEEK + 1
        val held = (weeks + WEEK_BARS - 1) / WEEK_BARS
        var before = 0
        val bars = (0 until weeks step held).map { week ->
            val start = monday.plus(week, DateTimeUnit.WEEK)
            val by = chanceBy(start.plus(held * DAYS_PER_WEEK - 1, DateTimeUnit.DAY)) ?: return emptyList()
            WeekShare(start, held, by - before, by).also { before = by }
        }
        return if (before == 100) bars else bars + WeekShare(bars.last().from.plus(held, DateTimeUnit.WEEK), null, 100 - before, 100)
    }
}

/**
 * The corrected dates of the release of [row] on [today] (machine-learning R64), `null` when it has no forecast: the time
 * to the P50 when each open work item counts as one, over the weekly [samples] of its project, corrected by the misses of
 * the [correction] of that day. A day off moves to the next working day.
 */
fun correctedDates(row: Readiness, samples: List<Int>, correction: Correction, holidays: Set<LocalDate> = emptySet()): CorrectedDates? {
    if (row.forecastP50 == null) return null
    val median = monteCarloForecast(samples, row.remaining.toDouble()).p50?.times(DAYS_PER_WEEK) ?: return null
    return correctedDates(median, row.projectedFrom, row.dueDate, correction, holidays)
}

/** The corrected dates of a release that half of the trials end in [median] calendar days, counted [from] a day, and the chance to hold its [due] date (machine-learning R64, R65). */
fun correctedDates(median: Int, from: LocalDate, due: LocalDate?, correction: Correction, holidays: Set<LocalDate> = emptySet()): CorrectedDates {
    fun after(miss: Double) = end(from, median, miss, holidays)
    val dates = CorrectedDates(after(correction.half), after(correction.cautious), null, median, correction, from, holidays)
    return dates.copy(chance = due?.let(dates::chanceBy))
}

/**
 * What a date was worth on past releases (machine-learning R66): it [held] for that many of the last [releases], and
 * missed the real time by [error] % for half of them, by [errorP85] % for 85 % of them (R45).
 */
data class Worth(val held: Int, val releases: Int, val error: Int, val errorP85: Int)

/**
 * What the chances given to past releases were worth (machine-learning R65): of the [releases] whose chance to end in as
 * many days was in the same [third], those that [held]: they did end in as many days.
 */
data class ChanceWorth(val held: Int, val releases: Int, val third: Int)

/** A delivered release judged on one forecast, that of the middle of its life, with the [correction] that its past gave on that day. */
class Judged(val release: PastRelease, val case: PastCase, val correction: Correction) {
    val correctedP50: Int get() = corrected(case.p50, correction.half)
    val correctedP85: Int get() = corrected(case.p50, correction.cautious)

    /** The corrected chance that it ended within so many [days]; `null` when no release of the project had ended. */
    fun chance(days: Int): Int? = correction.chance { corrected(case.p50, it) <= days }
}

/**
 * The past of the [releases] of the base, and what their forecasts were worth, one forecast a release (machine-learning R65, R66),
 * each project learning from those that the [selection] gives it (R67).
 */
class Past(val releases: List<PastRelease>, val selection: Selection = Selection()) {
    private val judged = releases.map { release ->
        val case = release.cases[(release.cases.size - 1) / 2]
        Judged(release, case, correction(readBy(release.project), release.project, case.day))
    }

    /** The releases that [project] learns from, its own and those of the projects within its reach (machine-learning R67). */
    fun readBy(project: BaseProject): List<PastRelease> = selection.read(releases, project)

    /** What the date that [gave] gives, in days from the forecast, was worth on the releases of [project]; `null` without one. */
    fun worth(project: BaseProject, gave: (Judged) -> Int?): Worth? {
        val pairs = judged.filter { it.release.project == project }.mapNotNull { one -> gave(one)?.let { it to one.case.took } }
        if (pairs.isEmpty()) return null
        val errors = pairs.map { (given, took) -> round(100.0 * abs(given - took) / took).toInt() }.sorted()
        fun error(percent: Int) = errors[Percentiles.rank(errors.size, percent) - 1]
        return Worth(pairs.count { (given, took) -> took <= given }, pairs.size, error(50), error(85))
    }

    /** What the chance that [dates] give to be done by [day] was worth to [project] (machine-learning R48, R65); `null` without a chance, or when no day is left before it. */
    fun worth(project: BaseProject, dates: CorrectedDates, day: LocalDate): ChanceWorth? {
        val said = dates.chanceBy(day) ?: return null
        return dates.from.daysUntil(day).takeIf { it > 0 }?.let { worth(project, said, it) }
    }

    /**
     * The chances that the releases of [project] had, on their forecast, to end within the days that half of them took from there, each with
     * whether it did (insights R8): one question for all, which no open release changes. Those that had no chance are left out.
     */
    fun chancesHeld(project: BaseProject): List<Pair<Int, Boolean>> {
        val own = judged.filter { it.release.project == project }
        if (own.isEmpty()) return emptyList()
        val days = own.map { it.case.took }.sorted()[Percentiles.rank(own.size, 50) - 1]
        return own.mapNotNull { one -> one.chance(days)?.let { it to (one.case.took <= days) } }
    }

    /** What the chances of the third of [said], for as many [days], were worth on the releases that [project] learns from (machine-learning R65). */
    fun worth(project: BaseProject, said: Int, days: Int): ChanceWorth {
        val alike = judged.filter { one -> selection.teaches(one.release.project, project) && one.chance(days)?.let { third(it) == third(said) } == true }
        return ChanceWorth(alike.count { it.case.took <= days }, alike.size, third(said))
    }
}

/** The third a chance falls in (machine-learning R65): under 33 %, 33 to 66 %, 67 % or more. */
internal fun third(chance: Int): Int = if (chance < 33) 0 else if (chance < 67) 1 else 2
