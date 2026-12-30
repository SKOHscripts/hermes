package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.learning.AHEAD
import com.skohscripts.hermes.core.learning.CLOSING
import com.skohscripts.hermes.core.learning.FEWEST_CASES
import com.skohscripts.hermes.core.learning.FEWEST_JUDGED
import com.skohscripts.hermes.core.learning.LEAST_HELD
import com.skohscripts.hermes.core.learning.LEAVING
import com.skohscripts.hermes.core.learning.MOST_SECOND
import com.skohscripts.hermes.core.learning.NOT_YET
import com.skohscripts.hermes.core.learning.PUBLIC_CLOSING
import com.skohscripts.hermes.core.learning.PUBLIC_LEAVING
import com.skohscripts.hermes.core.learning.PUBLIC_STAYS
import com.skohscripts.hermes.core.learning.Remaining
import com.skohscripts.hermes.core.learning.SEEN_DAYS
import com.skohscripts.hermes.core.learning.Settled
import com.skohscripts.hermes.core.learning.Shown
import com.skohscripts.hermes.core.learning.StayCurve
import com.skohscripts.hermes.core.learning.StayTrial
import com.skohscripts.hermes.core.learning.Stays
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.learning.outcome
import com.skohscripts.hermes.core.learning.settled
import com.skohscripts.hermes.core.learning.workdayFrom
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.hermes.storage.Prediction
import java.util.concurrent.ConcurrentHashMap
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.dl
import kotlinx.html.h3
import kotlinx.html.p
import kotlinx.serialization.json.Json

/** The past stays that a page gives as an example of what may come (machine-learning R14). */
private const val COMPARABLE = 5

private fun Prediction.days() = Json.decodeFromString(Remaining.serializer(), said)

/** Those of the days that the pages [said] whose time has come [today], with what became of the work item, by its [stays] (machine-learning R19). */
internal fun whatCame(said: List<Prediction>, stays: Stays, today: LocalDate): List<Prediction> =
    said.filter { it.outcome == null }.map { it to it.days() }.groupBy { (_, days) -> days.state?.lowercase() }.flatMap { (state, ones) ->
        val byItem = (if (state == null) stays.closing else stays.states[state].orEmpty()).groupBy { it.item }
        ones.mapNotNull { (one, days) -> outcome(days, LocalDate.parse(one.day).toEpochDays(), byItem[one.subject.toLong()].orEmpty(), today.toEpochDays())?.let { one.copy(outcome = it) } }
    }

/** For how many of the last work items the second day that the pages [said] held (machine-learning R13). */
internal fun worthOfDays(said: List<Prediction>): Settled? = settled(
    said.mapNotNull { one -> one.outcome?.let { came -> one.days().second?.let { Shown(one.subject, LocalDate.parse(one.day), came != NOT_YET && came.toInt() <= it) } } }, MOST_SECOND,
)

/** What the last training of the time that remains gave (machine-learning R20): the [stays] known on its [day], what their replay gave, and what the days once shown were worth, `null` while they are too few (R13). */
internal class LearnedStays(val day: LocalDate, val stays: Stays, val trial: StayTrial, val settled: Settled?) {
    val refused: Boolean get() = trial.verdict == Verdict.REFUSED
    private val curves = ConcurrentHashMap<String, StayCurve>()
    private val opened by lazy { stays.closing.associateBy { it.item } }

    /** The curve of a [state] in lower case, or that of the closing without one. */
    fun curve(state: String?): StayCurve = curves.getOrPut(state.orEmpty()) {
        if (state == null) StayCurve(stays.closing, day.toEpochDays(), PUBLIC_CLOSING) else StayCurve(stays.states[state].orEmpty(), day.toEpochDays(), PUBLIC_LEAVING)
    }

    /** The day [item] was created, or last opened again; `null` while the base holds it closed. */
    fun opened(item: FlowItem): Long? = opened[item.id].let { last -> if (last == null) epochDay(item.createdAt) else last.start.takeIf { last.end == null } }
}

/** The time that remains of a work item (machine-learning R20): its [age] in its state or since it was opened, what the curve gave, and the two days as a page names them, a day off moved to the next working day. */
internal class ItemTime(val item: Long, val by: LearnedStays, val age: Int, val remaining: Remaining, val first: LocalDate?, val second: LocalDate?) {
    /** The start of the keys of its messages. */
    val key: String get() = if (remaining.state == null) "remaining.closes" else "remaining.leaves"

    /** Its sentence, with its [age] unless what stands before gives it. */
    fun text(aged: Boolean = true): String {
        val days = when {
            first == null -> message("$key.far", "$AHEAD")
            second == null -> message("$key.first", "$first", "$AHEAD")
            else -> message(key, "$first", "$second")
        }
        return listOfNotNull(remaining.state?.takeIf { aged }?.let { message("remaining.age", it, age) }, days).joinToString(" ")
    }
}

/** What was learned of the work items of a project [today] (machine-learning R20): the time until they leave their state, and until they are closed, each `null` before its first training. */
internal class Times(val leaving: LearnedStays?, private val closing: LearnedStays?, private val today: LocalDate, profile: Profile) {
    private val holidays = profile.holidays(today)
    private val states = profile.dependencies?.workflowStates.orEmpty()

    private fun time(item: FlowItem, by: LearnedStays, since: Long, state: String?): ItemTime? {
        val curve = by.curve(state?.lowercase())
        // The public stays alone were never judged.
        if (curve.ended == 0) return null
        val age = (today.toEpochDays() - since).toInt().coerceAtLeast(0)
        val remaining = curve.remaining(age, state)
        fun day(days: Int?) = days?.let { workdayFrom(today.plus(it, DateTimeUnit.DAY), holidays) }
        return ItemTime(item.id, by, age, remaining, day(remaining.first), day(remaining.second)).takeIf { remaining.shown }
    }

    /** The time until [item] leaves its state; `null` without the day it entered it, and when it was opened again since. */
    fun leaving(item: FlowItem): ItemTime? {
        val by = leaving?.takeIf { item.open } ?: return null
        val (state, since) = (item.workflowState ?: return null) to (epochDay(item.stateSince) ?: return null)
        val opened = by.opened(item) ?: return null
        return if (opened > since && opened != epochDay(item.createdAt)) null else time(item, by, since, state)
    }

    fun leaving(item: WorkItem): ItemTime? = flowItems(listOf(item), states).firstOrNull()?.let(::leaving)

    /** What the form of [item] says: the time until it leaves its state, then until it is closed, when that is near. */
    fun of(item: WorkItem): List<ItemTime> = flowItems(listOf(item), states).filter { it.open }.flatMap { one ->
        listOfNotNull(leaving(one), closing?.let { by -> by.opened(one)?.let { time(one, by, it, null) } })
    }
}

/** What [viewer] may see of what was learned of the time that remains of the work items of the tracker [of], as [Times] takes it; `null` with learning off, in a demo and on a shared page (machine-learning R1, R20). */
internal fun learnedStays(of: Reached, viewer: Viewer?): Pair<LearnedStays?, LearnedStays?>? = if (viewer?.shared == true) null else of.record?.remaining

/** What a page of [viewer] shows [today] of the time that remains of the work items of the tracker [of]; `null` too when the profile asks for none of their days (product R76). */
internal fun times(of: Reached, viewer: Viewer?, today: LocalDate): Times? =
    learnedStays(of, viewer)?.takeIf { of.profile.deliveryTracker.dates }?.let { (leaving, closing) -> Times(leaving, closing, today, of.profile) }

/** Records what a page showed of these [times] of work items of this tracker (machine-learning R19). */
internal fun Reached.showed(times: Collection<ItemTime>) = times.filterNot { it.by.refused }.groupBy { it.remaining.state == null }.forEach { (closing, ones) ->
    record?.showed(if (closing) CLOSING else LEAVING, ones.associate { "${it.item}" to Json.encodeToString(Remaining.serializer(), it.remaining) })
}

/** What the measure on the project, or on the public projects while it has too few cases, says of the days of a [key] (machine-learning R11, R12). */
internal fun publicDays(key: String, trial: StayTrial) = message("$key.public", minOf(trial.cases, FEWEST_CASES), FEWEST_CASES, minOf(trial.items, FEWEST_JUDGED), FEWEST_JUDGED)

internal fun worthText(key: String, by: LearnedStays): String {
    val trial = by.trial
    return when {
        by.settled != null -> message("remaining.settled", by.settled.held, by.settled.releases)
        trial.verdict == Verdict.PUBLIC -> publicDays(key, trial)
        trial.second != null -> message("remaining.held", trial.second!!, trial.cases, trial.items)
        trial.first != null -> message("remaining.held.first", trial.first!!, trial.cases, trial.items, AHEAD)
        else -> message("remaining.held.few", trial.cases, trial.items)
    }
}

private fun ItemTime.rests() = message("$key.rests", by.curve(remaining.state?.lowercase()).ended, PUBLIC_STAYS)

/** Why the days of a [key] are not shown (machine-learning R11): the second one first, then their gap to the simple counts. */
internal fun refusedText(key: String, trial: StayTrial): String {
    val held = trial.second
    return if (held != null && held < LEAST_HELD) message("remaining.refused.held", message("$key.name"), held, LEAST_HELD)
    else message("remaining.refused", message("$key.name"), score(trial.scores!!.with), score(trial.scores!!.without), trial.cases)
}

/** What such days were worth, marked "unreliable" when it says so, then what they [rest] on (machine-learning R2, R12, R13). */
private fun FlowContent.worth(key: String, by: LearnedStays, rest: String? = null, more: kotlinx.html.P.() -> Unit = {}) = p(SECONDARY) {
    if (by.settled?.reliable == false) {
        chip(message("additions.unreliable"), "watch")
        +" "
    }
    +listOfNotNull(worthText(key, by), rest).joinToString(" ")
    more()
}

/** What stands under the table of the stuck work items (machine-learning R20): that its two days are learned, and what they were worth; or why they are not there. */
internal fun FlowContent.stuckDays(by: LearnedStays) {
    val key = "remaining.leaves"
    if (by.refused) return p(SECONDARY) { +refusedText(key, by.trial) }
    p {
        chip(message("additions.learned"))
        +" ${message("remaining.stuck")}"
    }
    worth(key, by) {
        +" "
        a(href = TRAINING_PAGE) { +message("training.heading") }
    }
}

/**
 * What the form of a work item of the tracker [of] says of its [times] (machine-learning R2, R20, R66): each sentence marked "learned", with what
 * such days were worth and what they rest on, or why it is not shown; then the panel "Where this comes from". Before them, how its [stay] in its
 * state compares with the past ones, which is counted (forecast R23).
 */
internal fun FlowContent.timeThatRemains(times: List<ItemTime>, of: Reached, stay: String?) {
    stay?.let { p { +it } }
    for (time in times) {
        if (time.by.refused) {
            p(SECONDARY) { +refusedText(time.key, time.by.trial) }
            continue
        }
        p {
            chip(message("additions.learned"))
            +" ${time.text(aged = stay == null)}"
        }
        worth(time.key, time.by, time.rests())
    }
    val shown = times.filterNot { it.by.refused }
    if (shown.isEmpty()) return
    val waiting = of.record?.let { it.project in it.past?.waits.orEmpty() } == true
    fold("origin", message("origin.heading"), message("origin.holds")) {
        for (time in shown) {
            h3 { +message("${time.key}.name") }
            dl("origin") {
                line("method", listOf(message("${time.key}.method", SEEN_DAYS), message("remaining.trained", "${time.by.day}", "$FORECAST_SEED")))
                line("data", listOfNotNull(time.rests(), of.name?.let { message("remaining.ofTracker", it) }, comparable(time, of)))
                line("right", listOfNotNull(worthText(time.key, time.by), time.by.trial.scores?.takeIf { time.by.trial.verdict == Verdict.PROVEN }?.let { message("remaining.closer", it.closer) }))
                line("unknown", listOfNotNull(message("remaining.unknown"), if (waiting) message("origin.unknown.history_waits") else null))
            }
        }
        p { a(href = TRAINING_PAGE) { +message("training.heading") } }
    }
}

/** The last ones to leave the state after a longer stay than that of [time], among those that its curve counts (machine-learning R14), by their number, each with its days. */
private fun comparable(time: ItemTime, of: Reached): String? {
    val stays = time.by.stays.states[time.remaining.state?.lowercase()].orEmpty()
    val since = time.by.day.toEpochDays() - SEEN_DAYS
    val longer = stays.filter { stay -> stay.item != time.item && stay.end?.let { it > since && it - stay.start > time.age } == true }.sortedByDescending { it.end }.take(COMPARABLE)
    return if (longer.isEmpty()) null else message("remaining.comparable", longer.joinToString(", ") { message("remaining.comparable.one", "${of.ref(it.item)}", (it.end!! - it.start).toInt()) })
}
