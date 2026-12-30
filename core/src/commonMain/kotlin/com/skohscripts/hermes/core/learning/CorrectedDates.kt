package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.HORIZON_WEEKS
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.doneDay
import com.skohscripts.hermes.core.forecast.isDone
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.wip.forecast.Percentiles
import com.skohscripts.wip.holidays.Workdays
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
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
 * What one example of each level weighs, when so many of each, the [counts], complete the past of a tracker and weigh [bound] in all at
 * most (product R37): 1, or an equal part of what the levels before left; 0 when nothing is left.
 */
fun boundedWeights(bound: Int, vararg counts: Int): List<Double> {
    var left = bound
    return counts.map { count -> (if (count <= left) 1.0 else left.toDouble() / count).also { left = maxOf(0, left - count) } }
}

/**
 * The misses of the releases of 43 public projects (machine-learning § The past of the releases): what 5, 10, … 100 % of
 * them did not exceed. Measured once, on 2026-12-30, with [Standing.counts]: to change them is to measure again (machine-learning § Decisions and pitfalls).
 */
private val PUBLIC_MISSES = listOf(0.126, 0.202, 0.261, 0.341, 0.433, 0.542, 0.637, 0.76, 0.906, 1.04, 1.24, 1.44, 1.66, 1.91, 2.31, 2.83, 3.61, 4.73, 7.92, 309.0)

/** The days over which the work items that a release finished tell its pace (machine-learning R64). */
private const val FINISHED_DAYS = 28

/** What the public projects showed of each number that [Standing.counts] reads: beyond, it counts as the nearest one. */
private val OPEN = 3..81
private val AGE = 1..1495
private val FINISHED = 1..40

/**
 * Where a release stands on a day, which is all that its end is read on (machine-learning R64): its [open] work items, its [age] in days, `null`
 * when nothing says when it started, and those that it [finished] over the last 28 days.
 */
data class Standing(val open: Int, val age: Int?, val finished: Int) {
    /** The days that the public releases took from such a point: in proportion to the open work items over the most that they showed. */
    val counts: Double = exp(
        3.002 + 0.322 * ln(open.coerceIn(OPEN).toDouble()) + 0.201 * ln((1 + (age ?: 0)).coerceIn(AGE).toDouble()) - 0.468 * ln((1 + finished).coerceIn(FINISHED).toDouble()) +
            ln(maxOf(1.0, open.toDouble() / OPEN.last)),
    )

    /** Where a release of two parts stands: it is as old as the older one (product R35). */
    operator fun plus(other: Standing) = Standing(open + other.open, listOfNotNull(age, other.age).maxOrNull(), finished + other.finished)
}

/** These work items without the day they entered their release, unless the [historyRead] of their tracker gave it: before, it is too often their creation day (forecast R32). */
fun List<FlowItem>.withEntryDays(historyRead: Boolean): List<FlowItem> = if (historyRead) this else map { it.copy(releaseSince = null) }

/** Where the release that [held] these work items on [day] stood then (machine-learning R64), since the epoch day of its [start] date, else since the first of them entered it. */
fun standing(held: List<FlowItem>, nearFinalStates: List<String>, start: Long?, day: LocalDate): Standing {
    val today = day.toEpochDays()
    val (done, left) = held.partition { isDone(it, nearFinalStates) }
    val started = start ?: held.mapNotNull { epochDay(it.releaseSince) }.minOrNull()
    return Standing(left.size, started?.let { maxOf(0, today - it).toInt() }, done.mapNotNull { doneDay(it, nearFinalStates) }.count { it > today - FINISHED_DAYS })
}

/**
 * By how much reality exceeded the forecasts of the past (machine-learning R64): the [read] misses of the [own] releases of
 * the project, of those of each other tracker of its [product] (product R37), and of [others], which come from [projects] other
 * projects in [trackers] trackers, beside those of the public releases that HERMES ships.
 */
class Correction(read: List<Percentiles.Sample>, val own: Int, val others: Int = 0, val projects: Int = 0, val trackers: Int = 0, val product: Map<BaseProject, Int> = emptyMap()) {
    /** The releases that count beside those of the project, but for the public ones. */
    val beside: Int = product.values.sum() + others

    /** The releases that the public ones count for: they complete those of the other projects (machine-learning R10). */
    val shippedReleases: Int = maxOf(0, OTHERS_WEIGHT - beside)

    /** The base holds no delivered release: the public ones are alone. */
    val shipped: Boolean get() = own + beside == 0

    /** The misses that 10 % of the past, then half and 85 % of it, did not exceed: they multiply what the public releases took. */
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
    fun chance(inTime: (Double) -> Boolean): Int? = if (own == 0) null else share(inTime)

    /** The same share, that a project without a delivered release has too: its dates are read on it. */
    internal fun share(inTime: (Double) -> Boolean): Int = shares.takeWhile(inTime).size
}

/** The days that a release takes from where it is [standing], when it goes beyond the public ones by a [miss]: a day at least. */
private fun corrected(standing: Standing, miss: Double): Int = maxOf(1, round(standing.counts * miss).toInt())

/**
 * The correction of a forecast made on [day] for a release of [project], from the releases of [past] that ended before
 * that day (machine-learning R10, R64). A release of the project weighs 1, those of the other projects as much, and 5 in
 * all at most, whatever the number of days each was replayed on: those of the [product] first (product R37), and the public ones
 * complete these 5. The [release] to correct never counts for itself: 90 % of its work items may be done already.
 */
fun correction(past: List<PastRelease>, project: BaseProject, day: LocalDate, release: String? = null, product: Set<BaseProject> = emptySet()): Correction {
    val ended = past.filter { it.end < day && !(it.project == project && it.title == release) }
    val (own, beside) = ended.partition { it.project == project }
    val (near, far) = beside.partition { it.project in product }
    val (weight, left) = boundedWeights(OTHERS_WEIGHT, near.size, far.size)
    val others = if (left > 0) far else emptyList()
    fun misses(releases: List<PastRelease>, weight: Double) = releases.flatMap { release -> release.cases.map { Percentiles.Sample(it.took / it.standing.counts, weight / release.cases.size) } }
    val projects = others.map { it.project }.distinct()
    return Correction(
        misses(own, 1.0) + misses(near, weight) + misses(others, left), own.size, others.size, projects.size, projects.distinctBy { it.tracker }.size, near.groupingBy { it.project }.eachCount(),
    )
}

/**
 * The day that a release ends on, counted [from] the day it is [standing] so, when it goes beyond the public ones by a [miss]
 * (machine-learning R64): the next working day for a day off, `null` beyond the horizon.
 */
private fun end(from: LocalDate, standing: Standing, miss: Double, holidays: Set<LocalDate>): LocalDate? {
    val days = corrected(standing, miss)
    if (days > HORIZON_WEEKS * DAYS_PER_WEEK) return null
    val day = from.plus(days, DateTimeUnit.DAY)
    return workdayFrom(day, holidays)
}

/** [day], or the next working day when it is a day off (machine-learning R20, R64). */
fun workdayFrom(day: LocalDate, holidays: Set<LocalDate>): LocalDate = if (Workdays.isWorkday(day, holidays)) day else Workdays.addBusinessDays(day, 1, holidays)

/** The most bars that show the share of each week: over as many weeks, a bar holds several (machine-learning R48). */
const val WEEK_BARS = 26

/**
 * The [share] of the outcomes, in whole %, that end in the [weeks] weeks from the Monday [from], and that of those that end
 * [by] their last day (machine-learning R48). What ends later than every bar has no number of [weeks].
 */
data class WeekShare(val from: LocalDate, val weeks: Int?, val share: Int, val by: Int)

/**
 * The corrected dates of a release, `null` beyond the horizon, and its corrected chance to hold its due date
 * (machine-learning R64, R65), from where it is [standing], counted [from] a day, and its [correction]. Those of a product release
 * never come before those of its [parts], one for each tracker, nor does its chance exceed theirs (product R35).
 */
data class CorrectedDates(
    val p50: LocalDate?, val p85: LocalDate?, val chance: Int?, val standing: Standing, val correction: Correction, val from: LocalDate, private val holidays: Set<LocalDate> = emptySet(),
    private val parts: List<CorrectedDates> = emptyList(),
) {
    /** The day that 10 % of the outcomes do not exceed (machine-learning R48). */
    val p10: LocalDate? get() = latest(end(from, standing, correction.early, holidays), parts.map { it.p10 })

    /** The corrected chance to be done by [day] (machine-learning R48, R65); `null` for a project without a delivered release. */
    fun chanceBy(day: LocalDate): Int? = if (correction.own == 0) null else shareBy(day)

    private fun shareBy(day: LocalDate): Int =
        minOf(correction.share { miss -> end(from, standing, miss, holidays)?.let { it <= day } == true }, parts.minOfOrNull { it.shareBy(day) } ?: 100)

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

/** The latest of a date and of those of the [parts], `null` when one of them is beyond the horizon (product R35). */
private fun latest(own: LocalDate?, parts: List<LocalDate?>): LocalDate? = (parts + own).let { all -> if (null in all) null else all.filterNotNull().max() }

/**
 * The corrected dates of the release of [row], which is [standing] so, and its chance to hold its due date (machine-learning R64, R65),
 * by the misses of the [correction] of that day, and no earlier than its [parts]; `null` when it has no forecast, as no past release was measured without one.
 */
fun correctedDates(row: Readiness, standing: Standing, correction: Correction, holidays: Set<LocalDate> = emptySet(), parts: List<CorrectedDates> = emptyList()): CorrectedDates? {
    if (row.forecastP50 == null) return null
    val dates = correctedDates(row.projectedFrom, standing, correction, holidays, parts)
    return dates.copy(chance = row.dueDate?.let(dates::chanceBy))
}

/** The corrected dates of what is [standing] so, counted [from] a day, by the misses of the [correction], and no earlier than its [parts]: without a due date, it has no chance. */
fun correctedDates(from: LocalDate, standing: Standing, correction: Correction, holidays: Set<LocalDate>, parts: List<CorrectedDates> = emptyList()): CorrectedDates {
    fun after(miss: Double) = end(from, standing, miss, holidays)
    return CorrectedDates(latest(after(correction.half), parts.map { it.p50 }), latest(after(correction.cautious), parts.map { it.p85 }), null, standing, correction, from, holidays, parts)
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
    val correctedP50: Int get() = corrected(case.standing, correction.half)
    val correctedP85: Int get() = corrected(case.standing, correction.cautious)

    /** The corrected chance that it ended within so many [days]; `null` when no release of the project had ended. */
    fun chance(days: Int): Int? = correction.chance { corrected(case.standing, it) <= days }
}

/**
 * The past of the [releases] of the base, and what their forecasts were worth, one forecast a release (machine-learning R65, R66),
 * each project learning from those that the [selection] gives it (R67), and those of the other trackers of its [product] first, but the [unread] ones (product R37).
 */
class Past(val releases: List<PastRelease>, val selection: Selection = Selection(), product: Set<BaseProject> = emptySet(), unread: Set<BaseProject> = emptySet()) {
    /** What the others bring to the dates of each tracker of a product of several, once one of them can teach it (product R39). */
    val brought: Map<BaseProject, Contribution>

    /** Who learns from whom: the trackers of a product that the others harm learn alone (product R39). */
    val reading: Reading
    private val judged: List<Judged>

    init {
        fun judge(release: PastRelease, reading: Reading): Judged {
            val case = release.cases[(release.cases.size - 1) / 2]
            return Judged(release, case, reading.correction(releases, release.project, case.day))
        }
        // The reach in place is always what is compared, so that a tracker learns from the others again once they no longer harm it.
        val reach = Reading(selection, product, unread = unread)
        val reached = releases.map { judge(it, reach) }
        val apart = reach.copy(alone = product)
        brought = if (product.size < 2) emptyMap() else brought(reached.filter { it.release.project in product }) { judge(it.release, apart) }
        reading = reach.copy(alone = brought.filterValues { it.brings == Brings.HARMS }.keys)
        judged = reached.map { if (it.release.project in reading.alone) judge(it.release, reading) else it }
    }

    /** The releases that [project] learns from, its own and those of the projects within its reach (machine-learning R67). */
    fun readBy(project: BaseProject): List<PastRelease> = reading.read(releases, project)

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
        val alike = judged.filter { one -> reading.teaches(one.release.project, project) && one.chance(days)?.let { third(it) == third(said) } == true }
        return ChanceWorth(alike.count { it.case.took <= days }, alike.size, third(said))
    }
}

/** The third a chance falls in (machine-learning R65): under 33 %, 33 to 66 %, 67 % or more. */
internal fun third(chance: Int): Int = if (chance < 33) 0 else if (chance < 67) 1 else 2
