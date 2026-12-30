package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.wip.forecast.Percentiles
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** The names of these uses in the base (machine-learning § Data model): until a work item leaves its state, until it is closed, and before when it will probably not be. */
const val LEAVING = "ML1"
const val CLOSING = "ML1 closing"
const val NOT_BEFORE = "ML18"

/** The days that a page looks ahead (machine-learning § The time that remains): the methods were judged up to there. */
const val AHEAD = 180

/** The first day beyond which HERMES does not say when a work item is closed (machine-learning R20). */
private const val SOON = 60

/** What the curve reads (machine-learning § The time that remains): what was seen over so many days, beside public stays that weigh as many of the project at each age. */
const val SEEN_DAYS = 730
const val PUBLIC_STAYS = 10

/** The chance to end in a day, from each of these ages on, on public projects, each weighing the same. Measured once, on 2026-12-30: to change them is to measure again. */
private val FROM_AGE = intArrayOf(1, 2, 3, 4, 8, 15, 31, 61, 91, 181, 366, 731, 1461)
val PUBLIC_LEAVING = listOf(0.288, 0.127, 0.0851, 0.059, 0.037, 0.0194, 0.00805, 0.00468, 0.00277, 0.00161, 0.000679, 0.000306, 0.0000356)
val PUBLIC_CLOSING = listOf(0.116, 0.0571, 0.0439, 0.0286, 0.0153, 0.00852, 0.00495, 0.00325, 0.00221, 0.00125, 0.000776, 0.000468, 0.000295)

/** The time that the work item [item] spent in a state, or open, from the epoch day [start] to the epoch day [end], `null` while it lasts. */
data class Stay(val item: Long, val start: Long, val end: Long? = null)

/** The stays of a project (machine-learning § The time that remains): those in each of its workflow [states], named in lower case, and those until the [closing]. */
class Stays(val states: Map<String, List<Stay>>, val closing: List<Stay>)

/** The days until one chance in two and until 85 in 100, `null` beyond [AHEAD] (machine-learning R20): to leave the [state], to be closed without one. */
@Serializable
data class Remaining(val first: Int?, val second: Int?, val state: String? = null) {
    /** Whether a page says it: always for a state, only when it is near for a closing. */
    val shown: Boolean get() = state != null || first != null && first <= SOON
}

/**
 * The stays of the [items] of a project, those closed without being done included, from their [events] (machine-learning § The time that
 * remains). A work item may bear two states at once: each has its own stay. One opened again is in a state from the day it enters it anew.
 */
fun stays(items: List<FlowItem>, events: List<RecordedEvent>): Stays {
    val byItem = events.groupBy { it.number }
    val states = mutableMapOf<String, MutableList<Stay>>()
    val closing = mutableListOf<Stay>()
    for (item in items) {
        val entered = mutableMapOf<String, Long>()
        var opened = epochDay(item.createdAt)
        var open = true
        fun leaves(state: String, day: Long?) {
            val since = entered.remove(state) ?: return
            if (day == null || day > since) states.getOrPut(state) { mutableListOf() } += Stay(item.id, since, day)
        }
        fun ends(day: Long?) {
            for (state in entered.keys.toList()) leaves(state, day)
            opened?.let { if (day == null || day > it) closing += Stay(item.id, it, day) }
            opened = null
            open = false
        }
        for (event in byItem[item.id].orEmpty().sortedBy { it.day }) {
            val day = epochDay(event.day) ?: continue
            val state = event.value.lowercase()
            when (event.kind) {
                EventKind.STATE_ENTERED -> if (open) entered.getOrPut(state) { day }
                EventKind.STATE_LEFT -> leaves(state, day)
                EventKind.CLOSED -> ends(day)
                EventKind.REOPENED -> {
                    opened = opened ?: day
                    open = true
                }
                else -> continue
            }
        }
        if (item.open) ends(null) else epochDay(item.closedAt)?.let(::ends)
    }
    return Stays(states, closing)
}

/**
 * How long such [stays] last, as known on the epoch [day], those that go on included, beside the chances of the [public] ones
 * (machine-learning § The time that remains), looking [ahead] so many days.
 */
class StayCurve(stays: List<Stay>, day: Long, private val public: List<Double>, private val ahead: Int = AHEAD) {
    private val endedAt: IntArray
    private val there: IntArray

    /** How many ended since the window began: an older one, or one that ended on its first day, counts for nothing. */
    val ended: Int

    init {
        val seen = stays.filter { it.start <= day }
        fun lasted(stay: Stay) = (minOf(stay.end ?: day, day) - stay.start).toInt()
        val longest = seen.maxOfOrNull(::lasted) ?: 0
        endedAt = IntArray(longest + 2)
        there = IntArray(longest + 2)
        var over = 0
        for (stay in seen) {
            val lasted = lasted(stay)
            val gone = stay.end != null && stay.end <= day
            // Seen from an age on only: what it did before the window is too old to count.
            val from = maxOf(0L, day - SEEN_DAYS - stay.start).toInt()
            if (lasted <= from) continue
            there[from + 1]++
            there[lasted + 1]--
            if (gone) {
                over++
                endedAt[lasted]++
            }
        }
        for (age in 1..longest + 1) there[age] += there[age - 1]
        ended = over
    }

    private fun chance(age: Int): Double {
        val public = PUBLIC_STAYS * public[FROM_AGE.indexOfLast { it <= age }]
        return ((endedAt.getOrNull(age) ?: 0) + public) / ((there.getOrNull(age) ?: 0) + PUBLIC_STAYS)
    }

    /** The chance that a new one lasts more than each number of days, from 0 to [days] (machine-learning § The load by person). */
    fun lasting(days: Int): DoubleArray {
        var still = 1.0
        return DoubleArray(days + 1) { age -> if (age > 0) still *= 1 - chance(age); still }
    }

    /** The chance that one that has lasted [age] days goes on for [days] more (machine-learning R71). */
    fun goesOn(age: Int, days: Int): Double = (1..days).fold(1.0) { still, day -> still * (1 - chance(age + day)) }

    /** What remains of one that has lasted [age] days, to leave the [state] or to be closed (machine-learning R20). */
    fun remaining(age: Int, state: String? = null): Remaining {
        var still = 1.0
        var first: Int? = null
        for (days in 1..ahead) {
            still *= 1 - chance(age + days)
            if (first == null && still <= 1 - 0.5) first = days
            if (still <= 1 - 0.85) return Remaining(first, days, state)
        }
        return Remaining(first, null, state)
    }
}

/** The weeks that a replay goes back over, and the work items it judges (machine-learning R11, § The time that remains). */
private const val REPLAYED_WEEKS = 104
private const val JUDGED_ITEMS = 300

/** The first of the whole weeks after which what became of a work item is known (machine-learning § The time that remains). */
private const val KNOWN_AFTER = 182L

/** The most of the real days that the second one may hold before it is too far to be of use, in % (machine-learning R13). */
const val MOST_SECOND = 95

/**
 * What the replay of the time that remains gave on the past of a project (machine-learning R11): over so many [cases], each a work item
 * open on a past day, of [items]; in how many % of those that had one the [first] and the [second] day held, `null` under
 * [FEWEST_JUDGED] work items; and its [scores] beside those of the best simple count, `null` without a case.
 */
@Serializable
data class StayTrial(val cases: Int, val items: Int, val first: Int?, val second: Int?, val scores: Scores?) {
    val verdict: Verdict
        get() = when {
            cases < FEWEST_CASES || items < FEWEST_JUDGED -> Verdict.PUBLIC
            scores!!.beats && (second ?: 100) >= LEAST_HELD -> Verdict.PROVEN
            else -> Verdict.REFUSED
        }
}

/** The days that [percent] % of the ones counted by [days] did not exceed, `null` without any. */
private fun at(days: IntArray, percent: Int): Int? {
    val size = days.sum()
    if (size == 0) return null
    val rank = Percentiles.rank(size, percent)
    var reached = 0
    return days.indexOfFirst { reached += it; reached >= rank }
}

/** A work item open on a past day: what was [given], the days it [took] from there, one more than [AHEAD] at most, and what each simple count gave. */
private class StayCase(val item: Long, val given: Remaining, val took: Int, val counts: List<Pair<Int, Int>>) {
    private val real = minOf(took, AHEAD).toDouble()

    fun loss(days: Pair<Int, Int>) = missed(days.first.toDouble(), real, 0.5) + missed(days.second.toDouble(), real, 0.85)
}

/** Whether it goes on at the end of a [day], and the days it takes from there, [most] at most. */
private fun Stay.openOn(day: Long) = start <= day && (end == null || end > day)
private fun Stay.from(day: Long, most: Int) = if (end == null) most else minOf(end - day, most.toLong()).toInt()

/** The cases of [stays] in a [state], or until the closing, on a day of each week from the epoch day [from] to [last], for the work items [judged]. */
private fun cases(stays: List<Stay>, state: String?, public: List<Double>, from: Long, last: Long, judged: Set<Long>): List<StayCase> {
    val first = 1 + (stays.mapNotNull { it.end }.minOrNull() ?: return emptyList())
    // What those that were open 26 weeks before or more still took: all of it is known on the day.
    val still = IntArray(AHEAD + 1)
    val cases = mutableListOf<StayCase>()
    for (day in last - (last - first).floorDiv(DAYS_PER_WEEK) * DAYS_PER_WEEK..last step DAYS_PER_WEEK.toLong()) {
        val before = day - KNOWN_AFTER
        if (before >= first) for (stay in stays) if (stay.openOn(before)) still[stay.from(before, AHEAD)]++
        if (day < from) continue
        val lasted = IntArray(AHEAD + 1)
        for (stay in stays) if (stay.end != null && stay.end <= day) lasted[(stay.end - stay.start).coerceIn(1, AHEAD.toLong()).toInt()]++
        val counts = listOf(lasted, still).map { (at(it, 50) ?: AHEAD) to (at(it, 85) ?: AHEAD) } + (AHEAD to AHEAD)
        val curve = StayCurve(stays, day, public)
        // A page says nothing on the public stays alone.
        if (curve.ended == 0) continue
        for (stay in stays) if (stay.openOn(day) && stay.item in judged) {
            val given = curve.remaining((day - stay.start).toInt(), state)
            if (given.shown) cases += StayCase(stay.item, given, stay.from(day, AHEAD + 1), counts)
        }
    }
    return cases
}

/** Replays the time that remains on the past of a project (machine-learning R11, R20), up to the last day whose outcome is known on the epoch day [today]. */
private fun trial(groups: List<Pair<String?, List<Stay>>>, public: List<Double>, today: Long): StayTrial {
    val last = today - AHEAD
    val from = last - REPLAYED_WEEKS * DAYS_PER_WEEK
    val open = groups.flatMap { it.second }.filter { it.start <= last && (it.end == null || it.end > from) }.map { it.item }.distinct().sorted()
    val judged = open.shuffled(Random(FORECAST_SEED)).take(JUDGED_ITEMS).toSet()
    val cases = groups.flatMap { (state, stays) -> cases(stays, state, public, from, last, judged) }
    val byItem = cases.groupBy { it.item }.values
    if (cases.isEmpty()) return StayTrial(0, 0, null, null, null)
    fun held(day: (Remaining) -> Int?): Int? {
        val given = cases.filter { day(it.given) != null }
        return if (given.distinctBy { it.item }.size < FEWEST_JUDGED) null else 100 * given.count { it.took <= day(it.given)!! } / given.size
    }
    val best = cases.first().counts.indices.minBy { count -> cases.sumOf { it.loss(it.counts[count]) } }
    // A work item weighs as many cases as it has: a page shows those that are open.
    fun mean(of: List<StayCase>, days: (StayCase) -> Pair<Int, Int>) = of.sumOf { it.loss(days(it)) } * byItem.size / cases.size
    val pairs = byItem.map { of -> mean(of) { (it.given.first ?: AHEAD) to (it.given.second ?: AHEAD) } to mean(of) { it.counts[best] } }
    return StayTrial(cases.size, byItem.size, held { it.first }, held { it.second }, scores(pairs))
}

/** What the time to leave a state was worth on these [stays] (machine-learning R11, R20). */
fun leavingTrial(stays: Stays, today: Long): StayTrial = trial(stays.states.toList(), PUBLIC_LEAVING, today)

/** What the time until the closing was worth on these [stays], where a page would have said it (machine-learning R11, R20). */
fun closingTrial(stays: Stays, today: Long): StayTrial = trial(listOf(null to stays.closing), PUBLIC_CLOSING, today)

/** What a prediction became when the work item had not moved by the day it is judged on (machine-learning R19). */
const val NOT_YET = "not yet"

/**
 * What became, on the epoch day [today], of what a page [said] on a [day] of a work item whose [stays] these are (machine-learning R19): the
 * days it really took, or [NOT_YET]; `null` before the second day it gave, or [AHEAD] days without one, and for a stay that is not known.
 */
fun outcome(said: Remaining, day: Long, stays: List<Stay>, today: Long): String? {
    val by = day + (said.second ?: AHEAD)
    if (by > today) return null
    val stay = stays.firstOrNull { it.start <= day && (it.end == null || it.end >= day) } ?: return null
    return if (stay.end != null && stay.end <= by) "${stay.end - day}" else NOT_YET
}

/** The days within which HERMES says that a work item will probably not be closed (machine-learning R71): the longest that applies is said. */
enum class NotBefore(val days: Int) { SIX_MONTHS(180), THREE_MONTHS(90) }

/** The word is said when the chance to be closed by then is this one or less (machine-learning R71). Measured once, on 2026-12-30: to change it is to measure again. */
private const val MOST_CLOSED = 0.2

/** Whether the word is said of a work item that has this chance to be [open] still (machine-learning R71). */
fun saysNotBefore(open: Double): Boolean = 1 - open <= MOST_CLOSED

/** A word is shown where it was right so many times in 100, over so many cases of so many work items (machine-learning R71). */
const val WORD_RIGHT = 80
const val WORD_CASES = 100
const val WORD_ITEMS = 30

/** A word is judged on a day every so many days, on so many of them before the last one, four years, and once so many work items were closed: where it was measured (machine-learning R71). */
private const val JUDGED_EVERY = 28L
private const val JUDGED_TIMES = 52
const val FEWEST_CLOSED = 500

/** What a [word] was worth on the past of a project (machine-learning R71): said over so many [cases], each a work item open on a past day, of [items], and [right] in how many %, `null` without a case. */
@Serializable
data class NotBeforeTrial(val word: NotBefore, val cases: Int, val items: Int, val right: Int?) {
    val enough: Boolean get() = cases >= WORD_CASES && items >= WORD_ITEMS
    val holds: Boolean get() = enough && right!! >= WORD_RIGHT
}

/**
 * Replays each word on the [stays] of a project until the closing (machine-learning R71), on the days of the last four years whose outcome is known on
 * the epoch day [today]: each work item then open of which it would have been said. These days are the same ones until the next, 28 days later.
 */
fun notBeforeTrials(stays: Stays, today: Long): List<NotBeforeTrial> = NotBefore.entries.map { word ->
    val last = (today - word.days).floorDiv(JUDGED_EVERY) * JUDGED_EVERY
    val from = stays.closing.mapNotNull { it.end }.sorted().getOrNull(FEWEST_CLOSED - 1) ?: Long.MAX_VALUE
    val cases = (0..JUDGED_TIMES).map { last - it * JUDGED_EVERY }.filter { it >= from }.flatMap { day ->
        val open = stays.closing.filter { it.openOn(day) }.ifEmpty { return@flatMap emptyList() }
        val lasting = StayCurve(stays.closing, day, PUBLIC_CLOSING).lasting((day - open.minOf { it.start }).toInt() + word.days)
        open.filter { stay -> (day - stay.start).toInt().let { age -> saysNotBefore(lasting[age + word.days] / lasting[age]) } }.map { it.item to (it.from(day, word.days + 1) > word.days) }
    }
    NotBeforeTrial(word, cases.size, cases.distinctBy { it.first }.size, if (cases.isEmpty()) null else 100 * cases.count { it.second } / cases.size)
}
