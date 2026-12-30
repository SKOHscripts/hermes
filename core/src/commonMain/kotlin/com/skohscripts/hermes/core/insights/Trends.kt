package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.SubjectSource
import com.skohscripts.hermes.core.product.compared
import com.skohscripts.hermes.core.product.sameValues
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.epochDay
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

private const val WEEK = 7
private const val PERCENT = 100

/** K5: the weeks that are read, as many as those that the statement is about, and the standard errors from which the open work grows. */
private const val GROWTH_WEEKS = 12
private const val GROWTH_DAYS = GROWTH_WEEKS * WEEK
private const val GROWTH_ERRORS = 2.0

/** K6: the days within which a work item is done or not, the first age that is read and the next ones, how many must have reached it, the share of them, in %, that makes it an old age, and how many open ones make an insight. */
private const val DONE_WITHIN = 180
private const val AGE_STEP = 30
private const val AGE_CASES = 20
private const val RARELY_DONE = 15
private const val OLD_ITEMS = 10

/** K7: the days in which a subject rises, those that its usual number comes from, the least new work items, how many times the usual number, and the probability under which it is not by chance. */
private const val RISE_DAYS = 28
private const val USUAL_DAYS = 182
private const val RISE_ITEMS = 4
private const val RISE_TIMES = 2
private const val BY_CHANCE = 0.01

/** How many times its usual number a subject that rises brings in the next 4 weeks, on public projects (insights § The kinds). */
private const val RISE_BRINGS = 2.5

/** K8: the days within which a work item is done or not, those over which the work items were opened, how many each side has, the standard errors between them, and what the replay reads of the next year. */
private const val SOON_DAYS = 90
private const val SLOW_DAYS = 730
private const val SLOW_ITEMS = 20
private const val SLOW_ERRORS = 3.0
private const val YEAR = 365
private const val YEAR_ITEMS = 5

/** A burst (insights § Errors and edge cases): so many work items opened by one account within an hour. */
private const val BURST_ITEMS = 30
private const val HOUR_SECONDS = 3_600L

/**
 * What K7 and K8 are about (insights § The kinds): a [theme], or a value of a criterion, whose [name] is written as its tracker writes it,
 * compared over the product by its [key], and said by a [label] of its tracker.
 */
data class InsightSubject(val key: String, val name: String, val label: String, val theme: Boolean)

/** The [InsightSubject.key] of the theme of this [name]. */
fun themeKey(name: String): String = "theme ${compared(name)}"

/** What K5 to K8 and K10 counted (insights § The sentences of the signs), over the trackers of [byTracker], each with its figure, `null` for one that has nothing of it. */
sealed interface Trend {
    val byTracker: Map<String?, Int?>

    /** What it weighs (insights R5). */
    val weight: Int

    /** The figure whose growth brings it back (insights R11). */
    val figure: Int get() = weight
    val subject: InsightSubject? get() = null

    /** The days left out, as an account opened many work items at once. */
    val bursts: List<LocalDate> get() = emptyList()
}

/** K5: over 12 weeks, how many work items were [opened] and [closed], and how many are [open] today. */
data class Growth(override val byTracker: Map<String?, Int?>, val opened: Int, val closed: Int, val open: Int, override val bursts: List<LocalDate>) : Trend {
    override val weight: Int get() = opened - closed

    /** The open work in 12 weeks at this pace. */
    val then: Int get() = open + weight
}

/** K6: the [count] work items of [days] or more that nobody planned nor waits for, among those [open]; of the work items that [reached] this age, [done] were within the 180 days that followed. */
data class NeverDone(override val byTracker: Map<String?, Int?>, val count: Int, val days: Int, val reached: Int, val done: Int, val open: Int) : Trend {
    override val weight: Int get() = count

    /** An age is said in months of 30 days. */
    val months: Int get() = days / AGE_STEP
    val rate: Int get() = done * PERCENT / reached
    val share: Int get() = maxOf(1, count * PERCENT / open)
}

/** K7: the [count] new work items of the [subject] in 4 weeks, for its [usual] number. */
data class Rise(override val byTracker: Map<String?, Int?>, override val subject: InsightSubject, val count: Int, val usual: Double, override val bursts: List<LocalDate>) : Trend {
    override val weight: Int get() = count

    /** The new work items to expect in the next 4 weeks. */
    val expected: Int get() = maxOf(1, (RISE_BRINGS * usual).roundToInt())
}

/** K8: the work items of the [subject] that were [done] within 90 days, of those [read], and the same of the others; [open] ones bear it today. */
data class Slow(override val byTracker: Map<String?, Int?>, override val subject: InsightSubject, val done: Int, val read: Int, val othersDone: Int, val othersRead: Int, val open: Int) : Trend {
    override val weight: Int get() = open
    val share: Int get() = done * PERCENT / read
    val othersShare: Int get() = othersDone * PERCENT / othersRead
    override val figure: Int get() = othersShare - share

    /** How many more would have been done within 90 days at the pace of the others. */
    val lost: Int get() = othersDone * read / othersRead - done
}

/**
 * What K5 to K8 were worth on 32 public projects, and K10 on 137 others (insights § The kinds), read by the functions of this package, the subjects being the
 * labels whose name says one: another condition is another measure.
 */
val publicWorth: Map<InsightKind, Reliability> = mapOf(
    InsightKind.K5 to Reliability(Right(186, 237), Right(637, 937)),
    InsightKind.K6 to Reliability(Right(10_286, 11_040), Right(2_459, 3_262)),
    InsightKind.K7 to Reliability(Right(885, 1_332), Right(1_607, 3_703)),
    InsightKind.K8 to Reliability(Right(202, 232), Right(240, 334)),
    InsightKind.K10 to Reliability(Right(579, 726), Right(3_547, 7_009)),
)

/**
 * The signs of the [kinds] K5 to K8 that the [items] of a product show on [day] (insights R15): those of the whole, then those that only
 * some of its trackers show, one insight for the same sign. Of the trackers that are only [followed], what comes in alone.
 */
fun trends(items: List<InsightItem>, day: LocalDate, kinds: Set<InsightKind>, followed: Set<String?> = emptySet()): List<Insight> =
    if (followed.isEmpty()) signs(items, items, day, kinds)
    else signs(items.worked(followed), items, day, kinds - InsightKind.K7) + signs(items, items, day, kinds intersect setOf(InsightKind.K7))

private fun List<InsightItem>.worked(followed: Set<String?>) = filter { it.ref.tracker !in followed }

/** The signs of the [kinds] that these [items] show, what waits for them being anywhere in the [product]. */
private fun signs(items: List<InsightItem>, product: List<InsightItem>, day: LocalDate, kinds: Set<InsightKind>): List<Insight> {
    if (kinds.isEmpty()) return emptyList()
    fun Insight.name() = fact to trend?.subject?.key
    val whole = Past(items, product).signs(day.toEpochDays(), kinds)
    val trackers = items.groupBy { it.ref.tracker }.values
    if (trackers.size < 2) return whole
    val said = whole.map { it.name() }.toSet()
    val alone = trackers.flatMap { own -> Past(own, product).signs(day.toEpochDays(), kinds).filter { it.name() !in said }.map { it to own } }.groupBy { it.first.name() }
    return whole + alone.flatMap { (name, those) ->
        val joined = if (those.size < 2) null else Past(those.flatMap { it.second }, product).signs(day.toEpochDays(), kinds).firstOrNull { it.name() == name }
        if (joined != null) listOf(joined) else those.map { it.first }
    }
}

/** The past that each of the kinds K5 to K8 reads in the [items] of a product: of the trackers that are only [followed], what comes in alone (insights R15). */
private class Pasts(items: List<InsightItem>, followed: Set<String?>) {
    private val all by lazy { Past(items) }
    private val worked by lazy { if (followed.isEmpty()) all else Past(items.worked(followed), items) }

    fun of(kind: InsightKind) = if (kind == InsightKind.K7) all else worked
}

/** The past cases of the [kinds] K5 to K8 among the [items] of a product, up to [day] (insights R7), some of its trackers being only [followed]. */
fun trendReplays(items: List<InsightItem>, day: LocalDate, kinds: Set<InsightKind>, followed: Set<String?> = emptySet()): Map<InsightKind, List<Replay>> = Pasts(items, followed).let { pasts ->
    val today = day.toEpochDays()
    kinds.associateWith { kind ->
        val past = pasts.of(kind)
        when (kind) {
            InsightKind.K5 -> past.replaysOfGrowth(today)
            InsightKind.K6 -> past.replaysOfNeverDone(today)
            InsightKind.K7 -> past.replaysOfRises(today)
            InsightKind.K8 -> past.replaysOfSlow(today)
            else -> emptyList()
        }
    }
}

/** The [kinds] K5 to K8 that the past of the [items] of a product is too short to check on [day] (insights R17), each with the first day on which it may be, `null` when these work items do not give one; some of its trackers are only [followed]. */
fun tooShort(items: List<InsightItem>, day: LocalDate, kinds: Set<InsightKind>, followed: Set<String?> = emptySet()): Map<InsightKind, LocalDate?> = Pasts(items, followed).let { pasts ->
    kinds.associateWith { pasts.of(it).readFrom(it, day.toEpochDays()) }.filterValues { it > day.toEpochDays() }.mapValues { (_, from) -> from.takeIf { it < Long.MAX_VALUE }?.let(LocalDate::fromEpochDays) }
}

/** The days after which HERMES reads what came of an insight of this [kind] (insights R13): those that its replay reads, else those in which a work item is done soon. */
internal fun daysRead(kind: InsightKind): Int = when (kind) {
    InsightKind.K5 -> GROWTH_DAYS
    InsightKind.K6 -> DONE_WITHIN
    InsightKind.K7 -> RISE_DAYS
    InsightKind.K8 -> YEAR + SOON_DAYS
    InsightKind.K10 -> NEXT_DAYS
    else -> SOON_DAYS
}

/** The two numbers that say whether the statement of a sign [cameTrue]: a [count], and what it is compared with, [of] or its [usual] number. */
internal class After(val cameTrue: Boolean, val count: Int, val of: Int = 0, val usual: Double? = null)

/** What the [items] of its trackers say of the statement that a K5, a K7, a K8 or a K10 made on a [day] about the subject of that [key] (insights R13), as its replay does; `null` when they are too few to say it. */
internal fun after(items: List<InsightItem>, kind: InsightKind, key: String?, day: Long): After? = Past(items).let { past ->
    when (kind) {
        InsightKind.K5 -> past.afterGrowth(day)
        InsightKind.K7 -> past.afterRise(key.orEmpty(), day)
        InsightKind.K8 -> past.afterSlow(key.orEmpty(), day)
        InsightKind.K10 -> Pace(items).after(day)
        else -> null
    }
}

/** A work item by its days, [closed] being `null` while it is open. */
internal class Life(val of: InsightItem, val opened: Long, val closed: Long?) {
    val delivered: Boolean get() = !of.item.notDelivered
    fun openOn(day: Long) = opened <= day && (closed == null || closed > day)
    fun doneWithin(days: Int) = closed != null && closed - opened <= days && delivered
}

/** The work items by their days: one without a day of opening is not counted, and one closed on an unknown day counts as closed since it was opened. */
internal fun lives(items: List<InsightItem>): List<Life> = items.mapNotNull { one ->
    epochDay(one.item.createdAt)?.let { opened -> Life(one, opened, if (one.item.state == WorkItemState.OPEN) null else epochDay(one.item.closedAt) ?: opened) }
}

/** Days in order, which counts those after one and up to another. */
internal class Days(days: List<Long>) {
    private val days = days.sorted()
    private fun until(day: Long) = days.binarySearch { if (it <= day) -1 else 1 }.let { -it - 1 }
    fun within(after: Long, upTo: Long): Int = until(upTo) - until(after)
}

/** The work items of one or several trackers as they were on any past day: each function reads a day with what was known on it. What waits for them may be anywhere in the [product]. */
private class Past(items: List<InsightItem>, private val product: List<InsightItem> = items) {
    private val all = lives(items)
    private val trackers = items.map { it.ref.tracker }.distinct()
    private val first = all.minOfOrNull { it.opened } ?: Long.MAX_VALUE
    private val known = Days(all.map { it.opened })

    private val burstDays: Set<Pair<String?, Long>> = all.groupBy { it.of.ref.tracker to it.of.item.author }.flatMap { (of, own) ->
        val times = own.mapNotNull { one -> one.of.item.createdAt?.let(Instant::parseOrNull)?.epochSeconds?.let { it to one.opened } }.sortedBy { it.first }
        (0..times.size - BURST_ITEMS).filter { times[it + BURST_ITEMS - 1].first - times[it].first <= HOUR_SECONDS }.map { of.first to times[it].second }
    }.toSet()
    private fun Life.inBurst() = (of.ref.tracker to opened) in burstDays
    private val opened = Days(all.filter { !it.inBurst() }.map { it.opened })
    private val closed = Days(all.mapNotNull { it.closed })

    /** The work items of each subject, by its key. */
    private val subjects: Map<String, List<Life>> = buildMap<String, MutableList<Life>> {
        for (one in all) for (key in one.of.subjects.map { it.key }.distinct()) getOrPut(key) { mutableListOf() } += one
    }

    private fun knows(day: Long) = known.within(Long.MIN_VALUE, day) >= SIGN_ITEMS

    private fun name(key: String): InsightSubject = subjects.getValue(key).last().of.subjects.first { it.key == key }

    private fun List<Life>.byTracker(): Map<String?, Int?> = trackers.associateWith { name -> count { it.of.ref.tracker == name }.takeIf { it > 0 } }

    /** The days of a burst after [after] and up to [upTo], among those of the work items [those]. */
    private fun bursts(after: Long, upTo: Long, those: (InsightItem) -> Boolean = { true }) =
        all.filter { it.inBurst() && it.opened > after && it.opened <= upTo && those(it.of) }.map { it.opened }.distinct().sorted().map { LocalDate.fromEpochDays(it) }

    /** The first day on which [kind] may be checked with what is known on [day], a day already past when it can be; [Long.MAX_VALUE] when nothing known gives one. */
    fun readFrom(kind: InsightKind, day: Long): Long = when (kind) {
        InsightKind.K5 -> first + GROWTH_DAYS
        InsightKind.K6 -> {
            val old = all.filter { it.closed == null || it.closed - it.opened > DONE_WITHIN }
            val aYear = first + 2 * DONE_WITHIN
            val few = old.count { it.openOn(day) && day - it.opened >= DONE_WITHIN } < OLD_ITEMS
            if (few && aYear <= day) day else old.map { it.opened + 2 * DONE_WITHIN }.sorted().getOrNull(AGE_CASES - 1) ?: aYear.takeIf { it > day } ?: Long.MAX_VALUE
        }
        InsightKind.K7 -> first + RISE_DAYS + USUAL_DAYS
        InsightKind.K8 -> {
            val kept = all.filter { it.opened > day - SOON_DAYS - SLOW_DAYS && (it.closed == null || it.delivered) }.sortedBy { it.opened }
            subjects.values.mapNotNull { lives ->
                val (own, others) = lives.toSet().let { subject -> kept.partition { it in subject } }
                if (own.size < SLOW_ITEMS || others.size < SLOW_ITEMS) null else maxOf(own[SLOW_ITEMS - 1].opened, others[SLOW_ITEMS - 1].opened) + SOON_DAYS
            }.minOrNull() ?: Long.MAX_VALUE
        }
        else -> day
    }

    fun signs(day: Long, kinds: Set<InsightKind>): List<Insight> {
        if (!knows(day)) return emptyList()
        return listOfNotNull(if (InsightKind.K5 in kinds) growth(day) else null, if (InsightKind.K6 in kinds) neverDone(day) else null) +
            (if (InsightKind.K7 in kinds) mostPrecise(subjects.keys.mapNotNull { rise(it, day) }) else emptyList()) +
            if (InsightKind.K8 in kinds) mostPrecise(subjects.keys.mapNotNull { slow(it, day) }) else emptyList()
    }

    /** Of the insights whose work items are all in another one, the other one alone; of those that have the same, that of the longest name (insights § The kinds). */
    private fun mostPrecise(found: List<Pair<Insight, Set<ItemRef>>>): List<Insight> {
        val kept = mutableListOf<Pair<Insight, Set<ItemRef>>>()
        for (one in found.sortedWith(compareByDescending<Pair<Insight, Set<ItemRef>>> { it.second.size }.thenByDescending { it.first.trend!!.subject!!.name.length }.thenBy { it.first.trend!!.subject!!.key })) {
            if (kept.none { it.second.containsAll(one.second) }) kept += one
        }
        return kept.map { it.first }
    }

    private fun net(after: Long, upTo: Long) = opened.within(after, upTo) - closed.within(after, upTo)

    private fun grows(day: Long): Boolean {
        val weeks = (0 until GROWTH_WEEKS).map { net(day - WEEK * (it + 1), day - WEEK * it) }
        val mean = weeks.average()
        val error = sqrt(weeks.sumOf { (it - mean) * (it - mean) } / (GROWTH_WEEKS - 1) / GROWTH_WEEKS)
        return mean > 0 && mean >= GROWTH_ERRORS * error
    }

    private fun growth(day: Long): Insight? {
        val since = day - GROWTH_DAYS
        if (first > since || !grows(day)) return null
        fun openedBy(name: String?) = all.count { !it.inBurst() && it.of.ref.tracker == name && it.opened > since && it.opened <= day }
        fun closedBy(name: String?) = all.count { it.of.ref.tracker == name && it.closed != null && it.closed > since && it.closed <= day }
        val trend = Growth(trackers.associateWith { openedBy(it) - closedBy(it) }, opened.within(since, day), closed.within(since, day), all.count { it.openOn(day) }, bursts(since, day))
        return Insight(Fact.GROWS, emptyList(), trend = trend)
    }

    fun replaysOfGrowth(day: Long): List<Replay> =
        generateSequence(day - GROWTH_DAYS) { it - GROWTH_DAYS }.takeWhile { first <= it - GROWTH_DAYS && knows(it) }.map { Replay(grows(it), net(it, it + GROWTH_DAYS) > 0) }.toList()

    fun afterGrowth(on: Long): After = (opened.within(on, on + GROWTH_DAYS) to closed.within(on, on + GROWTH_DAYS)).let { (came, went) -> After(came > went, came, went) }

    /** An age of the project: of the work items that [reached] it, [done] were within the next 180 days. */
    private class Age(val days: Int, val reached: Int, val done: Int)

    /** The age from which on a work item is rarely done here, as known on [day]; `null` when there is none. */
    private fun oldAge(day: Long): Age? = generateSequence(DONE_WITHIN) { it + AGE_STEP }.map { age ->
        val reached = all.filter { it.opened + age + DONE_WITHIN <= day && (it.closed == null || it.closed - it.opened > age) }
        Age(age, reached.size, reached.count { it.doneWithin(age + DONE_WITHIN) })
    }.takeWhile { it.reached >= AGE_CASES }.toList().takeLastWhile { it.done * PERCENT <= it.reached * RARELY_DONE }.firstOrNull()

    /** What another work item waited for on [day], as those still to do today say it: what the others waited for is not read (insights § The kinds). */
    private fun waitedFor(day: Long): Set<ItemRef> = product.filter { one -> !one.lifted && (epochDay(one.item.createdAt) ?: day) <= day }.flatMap { it.blockers - it.ref }.toSet()

    private fun neverDone(day: Long): Insight? {
        val age = oldAge(day) ?: return null
        val waited = waitedFor(day)
        val open = all.filter { it.openOn(day) }
        val old = open.filter { one -> day - one.opened >= age.days && one.of.let { it.item.milestone == null && !it.inProgress && !it.lifted && it.postponed == null && it.ref !in waited } }.sortedBy { it.opened }
        if (old.size < OLD_ITEMS) return null
        return Insight(Fact.NEVER_DONE, emptyList(), old.map { it.of }, trend = NeverDone(old.byTracker(), old.size, age.days, age.reached, age.done, open.size))
    }

    fun replaysOfNeverDone(day: Long): List<Replay> {
        val then = day - DONE_WITHIN
        if (!knows(then)) return emptyList()
        val age = oldAge(then)?.days
        val open = all.filter { it.openOn(then) }
        val waited = waitedFor(then)
        fun isOld(one: Life) = age != null && then - one.opened >= age && one.of.ref !in waited
        val sign = open.count(::isOld) >= OLD_ITEMS
        return open.map { Replay(sign && isOld(it), it.closed == null || it.closed > day || !it.delivered) }
    }

    /** The new work items of a subject on a day, and those of the 26 weeks before. */
    private class Coming(val count: Int, val before: Int) {
        val usual: Double get() = before.toDouble() * RISE_DAYS / USUAL_DAYS
        val rises: Boolean get() = before > 0 && count >= RISE_ITEMS && count >= RISE_TIMES * usual && orMore(count, usual) < BY_CHANCE
    }

    private fun Days.coming(day: Long) = Coming(within(day - RISE_DAYS, day), within(day - RISE_DAYS - USUAL_DAYS, day - RISE_DAYS))

    private fun daysOf(key: String) = Days(subjects.getValue(key).filter { !it.inBurst() }.map { it.opened })

    private fun rise(key: String, day: Long): Pair<Insight, Set<ItemRef>>? {
        if (first > day - RISE_DAYS - USUAL_DAYS) return null
        val coming = daysOf(key).coming(day).takeIf { it.rises } ?: return null
        val new = subjects.getValue(key).filter { it.opened > day - RISE_DAYS && it.opened <= day && !it.inBurst() }
        val trend = Rise(new.byTracker(), name(key), coming.count, coming.usual, bursts(day - RISE_DAYS - USUAL_DAYS, day) { one -> one.subjects.any { it.key == key } })
        return Insight(Fact.RISES, emptyList(), new.map { it.of }, trend = trend) to new.map { it.of.ref }.toSet()
    }

    fun replaysOfRises(day: Long): List<Replay> {
        val days = generateSequence(day - RISE_DAYS) { it - RISE_DAYS }.takeWhile { first <= it - RISE_DAYS - USUAL_DAYS && knows(it) }.toList()
        return subjects.keys.flatMap { key ->
            val opened = daysOf(key)
            days.mapNotNull { on -> opened.coming(on).takeIf { it.before > 0 && it.count >= RISE_ITEMS }?.let { Replay(it.rises, opened.within(on, on + RISE_DAYS) > it.usual) } }
        }
    }

    fun afterRise(key: String, on: Long): After? {
        if (key !in subjects) return null
        val opened = daysOf(key)
        val (new, usual) = opened.within(on, on + RISE_DAYS) to opened.coming(on).usual
        return After(new > usual, new, usual = usual)
    }

    /** The work items [read] of a subject, or of the others, and those [done] within 90 days. */
    private class Pace(val done: Int, val read: Int) {
        val share: Double get() = done.toDouble() / read
        val percent: Int get() = done * PERCENT / read
    }

    /** What K8 reads of the work items of one subject, and of all of them: those closed without being done count nowhere. */
    private inner class Paces(lives: List<Life>) {
        private val kept = lives.filter { it.closed == null || it.delivered }
        private val read = Days(kept.map { it.opened })
        private val done = Days(kept.filter { it.doneWithin(SOON_DAYS) }.map { it.opened })
        fun within(after: Long, upTo: Long) = Pace(done.within(after, upTo), read.within(after, upTo))
    }

    private val everything by lazy { Paces(all) }

    private fun Paces.sides(after: Long, upTo: Long): Pair<Pace, Pace> = within(after, upTo).let { own -> own to everything.within(after, upTo).let { Pace(it.done - own.done, it.read - own.read) } }

    /** Both sides on [day] when the subject is slower than the others, with whether it is beyond chance; `null` otherwise. */
    private fun Paces.slower(day: Long): Triple<Pace, Pace, Boolean>? {
        val (own, others) = sides(day - SOON_DAYS - SLOW_DAYS, day - SOON_DAYS)
        if (own.read < SLOW_ITEMS || others.read < SLOW_ITEMS || own.share >= others.share) return null
        val error = sqrt(own.share * (1 - own.share) / own.read + others.share * (1 - others.share) / others.read)
        return Triple(own, others, others.share - own.share >= SLOW_ERRORS * error)
    }

    private fun slow(key: String, day: Long): Pair<Insight, Set<ItemRef>>? {
        val lives = subjects.getValue(key)
        val (own, others) = Paces(lives).slower(day)?.takeIf { it.third } ?: return null
        val open = lives.filter { it.openOn(day) }.ifEmpty { return null }
        val shares = trackers.associateWith { name -> Paces(lives.filter { it.of.ref.tracker == name }).within(day - SOON_DAYS - SLOW_DAYS, day - SOON_DAYS).let { if (it.read == 0) null else it.done * PERCENT / it.read } }
        val trend = Slow(shares, name(key), own.done, own.read, others.done, others.read, open.size)
        val read = lives.filter { it.opened > day - SOON_DAYS - SLOW_DAYS && it.opened <= day - SOON_DAYS }
        return Insight(Fact.SLOW, emptyList(), open.map { it.of }, trend = trend) to read.map { it.of.ref }.toSet()
    }

    /** Both sides over the year after [on]; `null` with too few work items on one of them. */
    private fun Paces.yearAfter(on: Long): Pair<Pace, Pace>? = sides(on, on + YEAR).takeIf { (own, others) -> own.read >= YEAR_ITEMS && others.read >= YEAR_ITEMS }

    fun afterSlow(key: String, on: Long): After? = subjects[key]?.let { Paces(it).yearAfter(on) }?.let { (own, others) -> After(own.share < others.share, own.percent, others.percent) }

    fun replaysOfSlow(day: Long): List<Replay> {
        val days = generateSequence(day - YEAR - SOON_DAYS) { it - YEAR }.takeWhile { first < it - SOON_DAYS && knows(it) }.toList()
        return subjects.values.flatMap { lives ->
            val paces = Paces(lives)
            days.mapNotNull { on ->
                val (_, _, sign) = paces.slower(on) ?: return@mapNotNull null
                paces.yearAfter(on)?.let { (own, others) -> Replay(sign, own.share < others.share) }
            }
        }
    }
}

/** The probability of [count] or more in a Poisson law of that [mean]. */
private fun orMore(count: Int, mean: Double): Double {
    var one = exp(-mean)
    var fewer = 0.0
    for (number in 0 until count) {
        fewer += one
        one *= mean / (number + 1)
    }
    return 1 - fewer
}

/**
 * What a label of the tracker of this profile says that a work item is about (insights § The kinds), `null` for nothing: a theme, by its name
 * or by what a person [said] of the label (product R65), or a value of a criterion none of whose labels says where the work stands or
 * how much it matters.
 */
internal fun Profile.subjectReader(said: Map<String, String>): (String) -> InsightSubject? {
    val themes = SubjectSource(emptyList(), dependencies?.themes, said)
    val criteria = subjectCriteria().map { it to sameValues(equivalents, it.name) }
    return { label ->
        if (label in said || themes.nameOf(label) != null) themes.subjectOf(label)?.let { InsightSubject(themeKey(it), it, label, theme = true) }
        else criteria.firstOrNull { (criterion) -> criterion.fills(label) }?.let { (criterion, same) ->
            val value = criterion.value(label).let { same[compared(it)] ?: it }
            InsightSubject("${compared(criterion.name)} ${compared(value)}", value, label, theme = false)
        }
    }
}

/** The criteria of this profile none of whose labels says a state, a priority, an importance, an acceptance, or that a work item is put off or left out of "To do". */
private fun Profile.subjectCriteria(): List<Criterion> {
    val standing = dependencies?.run { workflowStates + nearFinalStates + priorityScale + listOfNotNull(blockedLabel, mustHave?.label) }.orEmpty() +
        workQueues?.run { leftOut + listOfNotNull(solvableState, importance?.mustHave, importance?.optional, acceptance?.let { it.prefix + it.validated }) }.orEmpty() + insights.postponed
    return categorisation?.criteria().orEmpty().filter { criterion -> standing.none(criterion::fills) }
}

/** Whether this profile names something that K7 and K8 can be about (insights R17). */
fun Profile.namesSubjects(): Boolean = dependencies?.themes != null || subjectCriteria().isNotEmpty()
