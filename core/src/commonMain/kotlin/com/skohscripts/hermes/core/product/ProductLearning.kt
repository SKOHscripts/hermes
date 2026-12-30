package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.doneDay
import com.skohscripts.hermes.core.forecast.isDone
import com.skohscripts.hermes.core.forecast.weeklyThroughputSamples
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.Correction
import com.skohscripts.hermes.core.learning.Life
import com.skohscripts.hermes.core.learning.MIN_OPEN
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.PastCase
import com.skohscripts.hermes.core.learning.PastRelease
import com.skohscripts.hermes.core.learning.REPLAY_TRIALS
import com.skohscripts.hermes.core.learning.Reading
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.correctedDates
import com.skohscripts.hermes.core.learning.correction
import com.skohscripts.hermes.core.learning.delivered
import com.skohscripts.hermes.core.learning.standing
import com.skohscripts.hermes.core.learning.withEntryDays
import com.skohscripts.hermes.core.queues.epochDay
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/** What the delivered product releases are the releases of, among those of the projects of the base (product R35). */
val PRODUCT = BaseProject("product", "")

/**
 * What the dates of a product release learn from (product R35): the delivered product releases [ofProduct], and those of the [past]
 * that one of its [projects] learns from by the [reading] (machine-learning R67), but the [milestones] that make [ofProduct], by
 * project and title, whose work counts there. A product release teaches no project, and a tracker still unread teaches it nothing yet (product R37).
 */
fun productPast(past: List<PastRelease>, ofProduct: List<PastRelease>, milestones: Set<Pair<BaseProject, String>>, projects: Set<BaseProject>, reading: Reading): Past =
    Past(ofProduct + past.filter { one -> (one.project to one.title) !in milestones && projects.any { reading.teaches(one.project, it) } }, Selection(unselected = setOf(PRODUCT.id)), unread = reading.unread)

/** The title of a product [release] among the past ones (product R35): two may have the same name. */
fun pastTitle(release: ProductRelease): String = "${release.id}"

/**
 * What corrects the dates of the product release of [count] on [day] (product R35): the delivered releases of [past], those of
 * the [PRODUCT] as its own, but neither this one nor the milestones that make it.
 */
fun productCorrection(count: ReleaseCount, past: List<PastRelease>, day: LocalDate): Correction {
    val own = count.parts.filter { it.part.kind == PartKind.MILESTONE }.map { BaseProject(it.part.tracker, it.part.project) to it.title }.toSet()
    return correction(past.filter { (it.project to it.title) !in own }, PRODUCT, day, pastTitle(count.release))
}

/** Where each tracker of the product release of [count] stands on [today], by name (product R35); the first entries count for the trackers whose [historyRead] says so. */
fun standings(count: ReleaseCount, today: LocalDate, historyRead: (ReleaseSource) -> Boolean): Map<String, Standing> {
    val starts = count.milestones.groupBy({ it.source }) { epochDay(it.release!!.milestone?.startDate) }
    return count.byTracker.associate { (source, items) -> source.name to standing(items.map { it.flow }.withEntryDays(historyRead(source)), source.nearFinalStates, starts[source].orEmpty().filterNotNull().minOrNull(), today) }
}

/** Where a product release stands, over the [standings] of every tracker that takes part in it (product R35). */
fun standing(standings: Map<String, Standing>): Standing = standings.values.fold(Standing(0, null, 0), Standing::plus)

/**
 * The corrected dates of what remains of the product release of [count] in a tracker (product R35), counted [from] a day, where it is [standing] so: those of a release of
 * its [project], by the [past] of the projects, which its own milestones never correct.
 */
fun partDates(count: ReleaseCount, past: Past, project: BaseProject, standing: Standing, from: LocalDate, day: LocalDate, holidays: Set<LocalDate>): CorrectedDates {
    val own = count.parts.filter { it.part.kind == PartKind.MILESTONE && it.part.tracker == project.tracker && it.part.project == project.project }.map { it.title }.toSet()
    return correctedDates(from, standing, past.reading.correction(past.releases.filter { it.project != project || it.title !in own }, project, day), holidays)
}

/**
 * One project of a product release as the base holds it (product R35): its [items] and their [events], its settings, and what
 * it has in the release, the [milestones] by title with their start date, the numbers of the work items [counted] now, and
 * those that a [parent] brings.
 */
class PastPart(
    items: List<FlowItem>, events: List<RecordedEvent>, internal val nearFinalStates: List<String>, private val sampleWeeks: Int,
    private val milestones: Map<String, String?>, private val counted: Set<Long>, private val parent: Set<Long>,
) {
    private val lives = events.groupBy { it.number }.let { byItem -> items.associate { it.id to Life(it, byItem[it.id].orEmpty()) } }

    /** Those of the release, as they are now. */
    internal val own: List<FlowItem> = counted.mapNotNull { lives[it]?.now }

    /** The epoch day on which the milestones start. */
    private val start: Long? = milestones.values.mapNotNull(::epochDay).minOrNull()

    /** The same, else that on which the first work item entered one. */
    internal val started: Long? = start ?: own.mapNotNull { epochDay(it.releaseSince) }.minOrNull()

    /** Where it stood on a [day], and what was left then, each work item counting as one, over the weeks before it; `null` when nothing was. */
    internal fun on(day: LocalDate): Pair<Standing, TrackerWork?> {
        val known = lives.values.mapNotNull { life -> life.on(day.toEpochDays())?.let { life.now to it } }
        // One that bears a milestone now and does not count has given way to its children, or was not delivered.
        val held = known.filter { (now, then) -> now.id in parent || then.release in milestones && (now.id in counted || now.release !in milestones) }.map { it.second }
        val standing = standing(held, nearFinalStates, start, day)
        return standing to if (standing.open == 0) null else TrackerWork("", standing.open.toDouble(), weeklyThroughputSamples(known.map { it.second }, nearFinalStates, "$day", sampleWeeks), day)
    }
}

/**
 * The product release of this [title] as a past release of the [PRODUCT] (product R35), from what its [parts] did, `null` until
 * it is delivered. Its forecasts are those of product R33 on each past day; there is none on a day when a tracker had no usable sample (R34).
 */
fun pastRelease(title: String, parts: List<PastPart>): PastRelease? = delivered(
    PRODUCT, title, parts.flatMap { part -> part.own.map { it to part.nearFinalStates } }, { (item, states) -> isDone(item, states) }, { (item, states) -> doneDay(item, states) },
    parts.mapNotNull { it.started }.minOrNull(),
) { day, took, _ ->
    val stood = parts.map { it.on(day) }
    val standing = stood.map { it.first }.reduce(Standing::plus)
    val work = stood.mapNotNull { it.second }
    if (standing.open < MIN_OPEN || work.any { it.samples.sum() < MIN_CLOSINGS }) return@delivered null
    val forecast = productForecast(work, trials = REPLAY_TRIALS) { it.plus(1, DateTimeUnit.WEEK) }
    forecast.p50?.let { PastCase(day, day.daysUntil(it), forecast.p85?.let(day::daysUntil), null, took, standing) }
}
