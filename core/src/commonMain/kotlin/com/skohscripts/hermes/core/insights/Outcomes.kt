package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.queues.epochDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** The days in which the tracker must show the change that a suggestion asks for (insights R13), and those after which HERMES gives up finding what it was about. */
private const val FOLLOW_DAYS = LATER_DAYS

/** The kinds whose button opens a list: no change of the tracker is that of their suggestion (insights R13). */
private val LISTED_ONLY = setOf(InsightKind.K5, InsightKind.K7, InsightKind.K8, InsightKind.K10)

/** The release that an [InsightOutcome] is about, as it was on the day of the answer: the one of a [tracker], by its address and its project, or that of the [product]. */
@Serializable
data class OutcomeRelease(val title: String, val due: String, val tracker: String? = null, val product: Long? = null)

/** The change that a suggestion asks for, as the tracker showed it at the end of a [day]: how many work items it moved, the later [due] date and the [chance] of the release then. */
@Serializable
data class SeenChange(val day: String, val items: Int = 0, val due: String? = null, val chance: Int? = null)

/** What came of an insight (insights § What came of a suggestion): what was hoped for or not, a change that was not [UNSEEN] in time, a work [PUT_OFF] too, or what cannot be said. */
enum class Came { AS_HOPED, OTHERWISE, UNSEEN, PUT_OFF, UNKNOWN }

/** What was read on a [day] of what [came], with the figures of its sentence: a [count] among some, its [usual] number, and the last day [on] which something was done in a release. */
@Serializable
data class OutcomeEnd(val day: String, val came: Came, val count: Int = 0, val of: Int = 0, val usual: Double? = null, val on: String? = null)

/** What was made of a suggestion: the tracker showed its change, its list or its form was opened, or it was put aside. */
enum class Way { FOLLOWED, OPENED, ASIDE }

/**
 * What HERMES keeps of an insight that a person answered (insights R13): what it [said] on that [day], in the words of its page, and
 * the work items it is [about] and the [others], each by the address of its tracker and its number: for a [release], those that were left in it. What is counted has its
 * [trackers] and the [key] of its subject. Then come the [change] that the tracker showed and the [end].
 */
@Serializable
data class InsightOutcome(
    val fact: Fact, val subject: String, val answer: InsightAnswer, val day: String, val said: String,
    val about: List<String> = emptyList(), val others: List<String> = emptyList(),
    val release: OutcomeRelease? = null, val trackers: List<String> = emptyList(), val key: String? = null,
    val change: SeenChange? = null, val end: OutcomeEnd? = null, val id: Long = 0,
) {
    val kind: InsightKind get() = fact.kind

    val way: Way get() = if (change != null) Way.FOLLOWED else if (answer == InsightAnswer.APPLIED) Way.OPENED else Way.ASIDE

    /** Whether it says something of its [way]: closing a copy is both the change of a K3 and what was hoped for. */
    val counts: Boolean get() = (end?.came == Came.AS_HOPED || end?.came == Came.OTHERWISE) && !(kind == InsightKind.K3 && way == Way.FOLLOWED)

    private val answered: Long get() = epochDay(day)!!

    /** The last day of what was hoped for: the due date of its release, the one of the change once it was followed. */
    val until: LocalDate get() = LocalDate.fromEpochDays(epochDay(change?.due ?: release?.due) ?: (answered + daysRead(kind)))

    /** This outcome with what the trackers say [now]. */
    fun read(now: OutcomeRead): InsightOutcome {
        if (end != null) return this
        // Several changes of one day are one: the figures are those of its end.
        val seen = if (change == null || change.day == "${now.day}") copy(change = changeOn(now)) else this
        return seen.copy(end = seen.endOn(now))
    }

    private val lastToFollow: Long get() = minOf(answered + FOLLOW_DAYS, epochDay(release?.due) ?: Long.MAX_VALUE)

    private fun changeOn(now: OutcomeRead): SeenChange? {
        if (kind in LISTED_ONLY || now.day.toEpochDays() > lastToFollow) return change
        if (release != null) {
            val read = now.release ?: return change
            val inIt = read.items.map { it.ref }.toSet()
            val out = now.others.count { !it.lifted && it.ref !in inIt }
            val later = read.due?.takeIf { it > LocalDate.parse(release.due) }
            return if (out == 0 && later == null) null else SeenChange("${now.day}", out, later?.toString(), read.chance)
        }
        val waiting = now.others.filter { !it.lifted }
        val seen = when (fact) {
            Fact.HOLDS -> now.about.any { one -> one.inProgress || one.isDone || now.linked && waiting.isNotEmpty() && waiting.none { one.ref in it.blockers } }
            Fact.DONE_ELSEWHERE -> now.about.size == about.size && now.about.all { it.item.state == WorkItemState.CLOSED }
            Fact.NEVER_DONE -> now.others.any { it.decided }
            else -> {
                val toDo = now.about.size == about.size && if (fact == Fact.CIRCLE) now.about.none { it.lifted } else waiting.isNotEmpty() && (fact == Fact.BLOCKER_NOT_DONE || now.about.none { it.lifted })
                toDo && now.linked && facts(now.about + now.others, "${now.day}", kinds = setOf(kind)).none { one -> one.fact == fact && one.about.map { it.ref }.toSet() == now.about.map { it.ref }.toSet() }
            }
        }
        return if (seen) SeenChange("${now.day}", if (fact == Fact.NEVER_DONE) now.others.count { it.decided } else 0) else null
    }

    private fun endOn(now: OutcomeRead): OutcomeEnd? {
        val (today, last) = now.day.toEpochDays() to until.toEpochDays()
        fun end(came: Came, count: Int = 0, of: Int = 0, usual: Double? = null, on: String? = null) = OutcomeEnd("${now.day}", came, count, of, usual, on)
        fun said(hoped: Boolean, count: Int, of: Int = 0, usual: Double? = null, on: String? = null) = end(if (hoped) Came.AS_HOPED else Came.OTHERWISE, count, of, usual, on)
        // A tracker that is not read today may be tomorrow.
        val unknown = end(Came.UNKNOWN).takeIf { today > last + FOLLOW_DAYS }
        if (kind !in LISTED_ONLY && way == Way.OPENED && today > lastToFollow) return end(Came.UNSEEN)
        if (release != null) {
            val read = now.release ?: return unknown
            val (lifted, left) = read.items.partition { it.lifted }
            val done = lifted.filter { it.isDone }
            if (today <= last && !(read.closed && left.isEmpty() && done.isNotEmpty())) return null
            if (left.isEmpty() && done.isEmpty()) return end(Came.UNKNOWN)
            val missed = left.size + done.count { one -> one.doneDay.let { it != null && it > last } }
            return said(missed == 0, missed, on = done.mapNotNull { it.doneDay }.maxOrNull()?.let { "${LocalDate.fromEpochDays(it)}" })
        }
        val waited = if (fact == Fact.CIRCLE) now.about else now.others
        val stillWaits = waited.filter { !it.lifted }
        if (fact == Fact.BLOCKER_POSTPONED && way == Way.FOLLOWED && stillWaits.isNotEmpty() && stillWaits.all { it.postponed != null }) return end(Came.PUT_OFF)
        if (today <= last) return null
        return when (fact) {
            Fact.DONE_ELSEWHERE -> now.about.ifEmpty { return unknown }.count { it.item.state == WorkItemState.CLOSED }.let { said(it == now.about.size, it, now.about.size) }
            Fact.NEVER_DONE -> waited.ifEmpty { return unknown }.count { it.decided }.let { said(2 * it >= waited.size, it, waited.size) }
            Fact.GROWS, Fact.RISES, Fact.SLOW, Fact.DROPS -> after(now.all, kind, key, answered)?.let { said(!it.cameTrue, it.count, it.of, it.usual) } ?: unknown
            else -> waited.ifEmpty { return unknown }.count { one -> one.isDone && (one.doneDay ?: last) <= last }.let { said(it > 0, it, waited.size) }
        }
    }
}

/**
 * What the trackers say on a [day] to an [InsightOutcome]: those of the work items that it is [about], and of the [others], that are still there, whether what waits for what
 * is known, [linked], what became of its [release], `null` when it is not found, and [all] the work items of its trackers.
 */
class OutcomeRead(val day: LocalDate, val about: List<InsightItem> = emptyList(), val others: List<InsightItem> = emptyList(), val linked: Boolean = true, val release: ReleaseRead? = null, val all: List<InsightItem> = emptyList())

/** A release as its tracker has it now: its [due] date, all its [items], whether it is [closed], and its corrected [chance] when the signs gave one. */
class ReleaseRead(val due: LocalDate?, val items: List<InsightItem>, val closed: Boolean = false, val chance: Int? = null)

/** How often what was hoped for came (insights R13), among the [outcomes] of a [kind] that say it, by what was made of the suggestion. */
fun tally(outcomes: List<InsightOutcome>, kind: InsightKind): Map<Way, Right> =
    outcomes.filter { it.kind == kind && it.counts }.groupBy { it.way }.mapValues { (_, those) -> Right(those.count { it.end!!.came == Came.AS_HOPED }, those.size) }

private val InsightItem.isDone: Boolean get() = lifted && !item.notDelivered

/** The day it was done, counted from 1970-01-01, `null` when it is not known. */
private val InsightItem.doneDay: Long? get() = epochDay(if (item.state == WorkItemState.CLOSED) item.closedAt else item.stateSince)

/** Whether what K6 suggests was done of it. */
private val InsightItem.decided: Boolean get() = item.state == WorkItemState.CLOSED || item.milestone != null
