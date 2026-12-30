package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate

/**
 * The way the dates of a forecast are counted (machine-learning R50). Raise it with every change that moves the dates of a
 * release whose work did not change: those recorded before are then compared with none.
 */
const val FORECAST_METHOD = 2

/** The events that say what moved (machine-learning R50). */
val MOVED_KINDS = setOf(EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED, EventKind.BLOCKED, EventKind.UNBLOCKED, EventKind.CLOSED, EventKind.REOPENED)

/** The working days from which a cautious date has moved, over the time looked at, then in each week of a release that recedes (machine-learning R50). */
const val MOVED_DAYS = 5

/** The weeks over which the drift of a release is given, and the fewest (machine-learning R50): what an end that recedes is worth was measured over 4. */
const val DRIFT_WEEKS = 4
private const val FEWEST_DRIFT_WEEKS = 2
private const val WEEK = 7

/** What can have moved between two days (machine-learning R50), the one that matters most first. */
enum class Move { MISSED, LOST, LATER, BLOCKED, HELD, EARLIER, FREED, SCOPE }

/**
 * One thing that moved (machine-learning R50): the cautious date of a [release] went [from] a day [to] another, so many working [days]
 * apart, against its [due] date, which was [dueBefore]; so many work items [entered] it and [left] it. Or the work items that are
 * blocked since, or no more, [items].
 */
data class Moved(
    val move: Move, val release: String? = null, val from: LocalDate? = null, val to: LocalDate? = null, val days: Int = 0, val due: LocalDate? = null, val dueBefore: LocalDate? = null,
    val entered: Int = 0, val left: Int = 0, val items: List<Long> = emptyList(),
) {
    private val size get() = if (items.isNotEmpty()) items.size else if (move == Move.SCOPE) entered + left else days

    companion object {
        /** The rank of what moved: by its kind, then the largest first. */
        val RANK: Comparator<Moved> = compareBy<Moved> { it.move }.thenByDescending { it.size }
    }
}

/** The dates that a release had at the end of a week (machine-learning R50). */
data class WeekEnd(val day: LocalDate, val median: LocalDate?, val cautious: LocalDate?, val due: LocalDate?)

/** The drift of a release (machine-learning R50): its dates by week, the working [days] by which the cautious one moved back, `null` without two dates, whether it [recedes], and over the [whole] time looked at; its dates are the [corrected] ones or the current ones. */
data class Drift(val weeks: List<WeekEnd>, val days: Int?, val recedes: Boolean, val whole: Boolean, val corrected: Boolean)

/**
 * What the base holds of a project over time (machine-learning R50): its [forecasts], whose dates are counted as they are now from the day
 * [since] on; its work [items], with their [events] after its first forecast; among them those closed without being done,
 * [refused], and those that are [blocked].
 */
class Timeline(
    private val forecasts: List<RecordedForecast>, val since: String, items: List<FlowItem>, events: List<RecordedEvent>, private val refused: Set<Long> = emptySet(), private val blocked: Set<Long> = emptySet(),
) {
    /** The recorded days, in order. */
    val days: List<String> = forecasts.map { it.day }.distinct().sorted()
    private val byNumber = events.groupBy { it.number }
    private val lives = items.associate { it.id to Life(it, byNumber[it.id].orEmpty()) }

    /** Whether there is a day, and none to compare it with. */
    val starts: Boolean get() = days.size == 1

    /** The recorded day to compare the last one with, [until] a day: the last on or before the one [asked], else the first after it; the one before the last without [asked]. `null` without two days. */
    fun dayFor(asked: String?, until: String = days.last()): String? {
        val before = days.filter { it <= until }.dropLast(1)
        return if (asked == null) before.lastOrNull() else before.lastOrNull { it <= asked } ?: before.firstOrNull()
    }

    /** What moved between the recorded day [from] and the last one, [until] a day, by rank. */
    fun moved(from: String, until: String = days.last(), holidays: Set<LocalDate> = emptySet()): List<Moved> {
        val last = days.last { it <= until }
        val (then, now) = LocalDate.parse(from).toEpochDays() to LocalDate.parse(last).toEpochDays()
        val releases = forecasts.filter { it.day == last }.mapNotNull { one ->
            val before = forecasts.lastOrNull { it.release == one.release && it.day <= from } ?: return@mapNotNull null
            val (held, holds) = held(one.release, then) to held(one.release, now)
            val scope = Moved(Move.SCOPE, one.release, entered = (holds - held).size, left = (held - holds).size)
            (if (before.day < since) null else dates(before, one, holidays))?.copy(entered = scope.entered, left = scope.left) ?: scope.takeIf { it.entered + it.left > 0 }
        }
        val (waited, waits) = blockedOn(then) to blockedOn(now)
        val open = lives.filterValues { it.on(now)?.open == true }.keys
        return (releases + listOf(Moved(Move.BLOCKED, items = (waits - waited).sorted()), Moved(Move.FREED, items = (waited - waits).intersect(open).sorted())).filter { it.items.isNotEmpty() }).sortedWith(Moved.RANK)
    }

    /** How the dates of a release moved from the forecast [before] to that of [now], `null` when they did not. */
    private fun dates(before: RecordedForecast, now: RecordedForecast, holidays: Set<LocalDate>): Moved? {
        val (had, has) = (before.correctedP85 ?: before.p85) to (now.correctedP85 ?: now.p85)
        if (had != null && has == null) return Moved(Move.LOST, now.release, from = day(had)).takeIf { now.done < now.scope }
        val both = before.correctedP85 != null && now.correctedP85 != null
        val from = day(if (both) before.correctedP85 else before.p85) ?: return null
        val to = day(if (both) now.correctedP85 else now.p85) ?: return null
        val (due, dueBefore) = day(now.dueDate) to day(before.dueDate)
        val later = workingDays(from, to, holidays)
        val move = when {
            due != null && dueBefore != null && (from <= dueBefore) != (to <= due) -> if (to <= due) Move.HELD else Move.MISSED
            later >= MOVED_DAYS -> Move.LATER
            later <= -MOVED_DAYS -> Move.EARLIER
            else -> return null
        }
        return Moved(move, now.release, from, to, maxOf(later, -later), due, dueBefore)
    }

    /** The drift of the [release] over the last weeks, `null` when it has no forecast over 2 weeks. */
    fun drift(release: String, holidays: Set<LocalDate> = emptySet()): Drift? {
        val own = forecasts.filter { it.release == release && it.day >= since }.associateBy { LocalDate.parse(it.day).toEpochDays() }
        val last = own.keys.maxOrNull() ?: return null
        val weeks = (DRIFT_WEEKS downTo 0).mapNotNull { back -> (last - WEEK * back).let { end -> (end downTo end - WEEK + 1).firstNotNullOfOrNull(own::get) } }
        val corrected = weeks.first().correctedP85 != null && weeks.last().correctedP85 != null
        val ends = weeks.map { WeekEnd(LocalDate.parse(it.day), day(if (corrected) it.correctedP50 else it.p50), day(if (corrected) it.correctedP85 else it.p85), day(it.dueDate)) }
        val span = last - ends.first().day.toEpochDays()
        if (span < WEEK * FEWEST_DRIFT_WEEKS) return null
        val (from, to) = ends.first().cautious to ends.last().cautious
        if (from == null || to == null) return Drift(ends, days = null, recedes = false, whole = false, corrected)
        // Recedes in calendar days, as it was measured: a day off between the two dates would hide an end that stands still.
        return Drift(ends, workingDays(from, to, holidays), recedes = to.toEpochDays() - from.toEpochDays() >= span, whole = span >= WEEK * DRIFT_WEEKS, corrected)
    }

    /** The work items that the release [title] held on the epoch [day]: one closed without being done has left it. */
    private fun held(title: String, day: Long): Set<Long> = lives.filter { (number, life) -> life.on(day)?.let { it.release == title && (it.open || number !in refused) } == true }.keys

    /** The open work items that were blocked on the epoch [day]: what the first event after it ended, else as they are now. */
    private fun blockedOn(day: Long): Set<Long> = lives.filter { (number, life) ->
        val next = byNumber[number].orEmpty().filter { it.kind == EventKind.BLOCKED || it.kind == EventKind.UNBLOCKED }.sortedBy { it.day }.firstOrNull { epochDay(it.day)!! > day }
        life.on(day)?.open == true && (if (next == null) number in blocked else next.kind == EventKind.UNBLOCKED)
    }.keys

    private fun day(text: String?): LocalDate? = epochDay(text)?.let { LocalDate.fromEpochDays(it) }

    /** The working days from one day to another, below 0 when it comes before. */
    private fun workingDays(from: LocalDate, to: LocalDate, holidays: Set<LocalDate>) = Workdays.businessDaysBetween(from, to, holidays) - Workdays.businessDaysBetween(to, from, holidays)
}
