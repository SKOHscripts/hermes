package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.SAMPLE_WEEKS
import com.skohscripts.hermes.core.forecast.THROUGHPUT_WEEKS
import com.skohscripts.hermes.core.forecast.doneDay
import com.skohscripts.hermes.core.forecast.isDone
import com.skohscripts.hermes.core.forecast.monteCarloForecast
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.forecast.weeklyThroughputSamples
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.wip.forecast.Percentiles
import kotlin.math.round
import kotlinx.datetime.LocalDate

/** A delivered release holds this many work items, this share of them done, and lasted this many days (machine-learning § The past of the releases). */
private const val MIN_ITEMS = 8
private const val MIN_DONE_PERCENT = 90
private const val MIN_DAYS = 14

/** The days a release is replayed on: the first after its start, then every other week, while it has this many open work items. */
private const val FIRST_DAY = 10
private const val EVERY_DAYS = 14
internal const val MIN_OPEN = 3

/** The trials of a replayed forecast. */
internal const val REPLAY_TRIALS = 1_200

/** The days of a week of throughput, on the calendar. */
const val DAYS_PER_WEEK = 7

/** The kinds of events that [pastReleases] reads. */
val REPLAYED_KINDS = setOf(EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED, EventKind.STATE_LEFT, EventKind.STATE_ENTERED, EventKind.CLOSED, EventKind.REOPENED)

/** A project of the base: the API address of its tracker and its path there, as two trackers may hold the same path (decision 0019). */
data class BaseProject(val tracker: String, val project: String) {
    /** The host of its tracker, with its port when the address has one. */
    val host: String get() = tracker.substringAfter("://").substringBefore('/')

    /** What the profile and the page "Training" call it: the host of its tracker and its path (machine-learning R67). */
    val id: String get() = "$host/$project"
}

/**
 * The forecast of a release made again for a past [day], in calendar days: to its P50, to its P85, `null` beyond the
 * horizon, and to the end that the throughput alone projects, `null` for a product release (product R67), and the days the release really [took].
 */
data class PastCase(val day: LocalDate, val p50: Int, val p85: Int?, val projected: Int?, val took: Int)

/** A delivered release of the base with its replayed forecasts, oldest first, one at least. */
data class PastRelease(val project: BaseProject, val title: String, val end: LocalDate, val cases: List<PastCase>)

/** A work item on any past day (machine-learning R15): what it was from its creation, then from each day something happened to it. */
internal class Life(item: FlowItem, events: List<RecordedEvent>) {
    private val phases = mutableListOf<Pair<Long, FlowItem>>()

    init {
        // A closing whose day the tracker did not give has no event: the work item counts as closed since it exists.
        val closing = RecordedEvent(item.id, item.closedAt.orEmpty().take(10), EventKind.CLOSED).takeIf { !item.open && events.none { it.kind == EventKind.CLOSED } }
        val moves = (events + listOfNotNull(closing)).sortedBy { it.day }
        // The history of a tracker keeps the title a milestone had: the last one entered is the one the work item bears now.
        val old = moves.lastOrNull { it.kind == EventKind.RELEASE_ENTERED || it.kind == EventKind.RELEASE_LEFT }?.takeIf { it.kind == EventKind.RELEASE_ENTERED }?.value
        fun title(name: String?) = if (name != null && name == old) item.release ?: name else name
        // Before its first move, the release it then left; without any, the one it has now.
        val first = moves.firstOrNull { it.kind == EventKind.RELEASE_ENTERED || it.kind == EventKind.RELEASE_LEFT }
        val born = epochDay(item.createdAt) ?: Long.MIN_VALUE
        var now = FlowItem(item.id, release = if (first == null) item.release else title(first.value.takeIf { first.kind == EventKind.RELEASE_LEFT }))
        phases += born to now
        for (event in moves) {
            now = when (event.kind) {
                EventKind.RELEASE_ENTERED -> now.copy(release = title(event.value), releaseSince = event.day)
                EventKind.RELEASE_LEFT -> if (now.release == title(event.value)) now.copy(release = null, releaseSince = null) else now
                EventKind.STATE_ENTERED -> now.copy(workflowState = event.value, stateSince = event.day)
                EventKind.STATE_LEFT -> if (now.workflowState == event.value) now.copy(workflowState = null, stateSince = null) else now
                EventKind.CLOSED -> now.copy(open = false, closedAt = event.day)
                EventKind.REOPENED -> now.copy(open = true, closedAt = null)
                else -> continue
            }
            phases += maxOf(epochDay(event.day) ?: born, born) to now
        }
    }

    /** The work item as the base says it is, with the days its events give. */
    val now: FlowItem = phases.last().second.let { last -> item.copy(closedAt = item.closedAt ?: last.closedAt, stateSince = last.stateSince, releaseSince = last.releaseSince) }

    fun on(day: Long): FlowItem? = phases.lastOrNull { it.first <= day }?.second
}

/**
 * The release of a [project] that holds these work items, as they are now, when it is delivered (machine-learning § The past of
 * the releases): [doneDay] gives the epoch day of one that is done, `null` when it is unknown, and [started] that of its
 * milestone or of its first work item. It has the forecasts that [forecast] makes again for a past day, a release that took so many days from it.
 */
internal fun <T> delivered(project: BaseProject, title: String, items: List<T>, isDone: (T) -> Boolean, doneDay: (T) -> Long?, started: Long?, forecast: (day: LocalDate, took: Int) -> PastCase?): PastRelease? {
    val done = items.filter(isDone)
    val doneOn = done.mapNotNull(doneDay).sorted()
    if (items.size < MIN_ITEMS || done.size * 100 < items.size * MIN_DONE_PERCENT || doneOn.isEmpty()) return null
    fun doneAt(percent: Int) = doneOn[Percentiles.rank(doneOn.size, percent) - 1]
    val end = doneAt(95)
    val start = minOf(started ?: Long.MAX_VALUE, doneAt(5))
    if (end - start < MIN_DAYS) return null
    val cases = (start + FIRST_DAY..end step EVERY_DAYS.toLong()).mapNotNull { day -> forecast(LocalDate.fromEpochDays(day), maxOf(1, (end - day).toInt())) }
    return if (cases.isEmpty()) null else PastRelease(project, title, LocalDate.fromEpochDays(end), cases)
}

/**
 * The delivered releases of a [project] and what its forecast gave on their past days (machine-learning § The past of the
 * releases), one after the other, from what the base holds of it: its [items], without those closed without being done,
 * and their [events] of [REPLAYED_KINDS]. The dates of a release are those of its milestone in [milestones], when it has
 * one there. The replayed forecast counts each open work item as one.
 */
fun pastReleases(
    project: BaseProject,
    items: List<FlowItem>,
    events: List<RecordedEvent>,
    milestones: List<Milestone> = emptyList(),
    nearFinalStates: List<String> = emptyList(),
    throughputWeeks: Int = THROUGHPUT_WEEKS,
    sampleWeeks: Int = SAMPLE_WEEKS,
): Sequence<PastRelease> {
    val byItem = events.groupBy { it.number }
    val lives = items.map { Life(it, byItem[it.id].orEmpty()) }
    val dated = milestones.associateBy { it.title }
    fun replayed(title: String, own: List<FlowItem>): PastRelease? {
        val started = epochDay(dated[title]?.startDate) ?: own.mapNotNull { epochDay(it.releaseSince) }.minOrNull()
        return delivered(project, title, own, { isDone(it, nearFinalStates) }, { doneDay(it, nearFinalStates) }, started) { on, took ->
            val known = lives.mapNotNull { it.on(on.toEpochDays()) }
            val left = known.count { it.release == title && !isDone(it, nearFinalStates) }
            if (left < MIN_OPEN) return@delivered null
            val forecast = monteCarloForecast(weeklyThroughputSamples(known, nearFinalStates, "$on", sampleWeeks), left.toDouble(), REPLAY_TRIALS)
            val p50 = forecast.p50 ?: return@delivered null
            val pace = teamThroughput(known, nearFinalStates, "$on", throughputWeeks).perWeek
            PastCase(on, p50 * DAYS_PER_WEEK, forecast.p85?.times(DAYS_PER_WEEK), round(left / pace * DAYS_PER_WEEK).toInt(), took)
        }
    }
    return lives.map { it.now }.filter { !it.release.isNullOrEmpty() }.groupBy { it.release!! }.asSequence().mapNotNull { (title, own) -> replayed(title, own) }
}
