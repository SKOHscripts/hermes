package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.forecast.BurnupChart
import com.skohscripts.hermes.core.forecast.ChartPoint
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FORECAST_TRIALS
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.GateCheck
import com.skohscripts.hermes.core.forecast.GoNoGo
import com.skohscripts.hermes.core.forecast.MIN_ACTIVE_WEEKS
import com.skohscripts.hermes.core.forecast.MIN_COST_SAMPLES
import com.skohscripts.hermes.core.forecast.Overlap
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.Roadmap
import com.skohscripts.hermes.core.forecast.StateCosts
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.ThroughputBasis
import com.skohscripts.hermes.core.forecast.WORKING_DAYS_PER_WEEK
import com.skohscripts.hermes.core.forecast.burnSeries
import com.skohscripts.hermes.core.forecast.burnupChart
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.gateItems
import com.skohscripts.hermes.core.forecast.goNoGo
import com.skohscripts.hermes.core.forecast.inVersionOrder
import com.skohscripts.hermes.core.forecast.isDone
import com.skohscripts.hermes.core.forecast.nothingToCompare
import com.skohscripts.hermes.core.forecast.reconstructBurn
import com.skohscripts.hermes.core.forecast.releaseReadiness
import com.skohscripts.hermes.core.forecast.releaseRoadmap
import com.skohscripts.hermes.core.forecast.scopeGrowth
import com.skohscripts.hermes.core.forecast.stateCosts
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.forecast.versionOverlaps
import com.skohscripts.hermes.core.forecast.weeklyThroughputSamples
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.ChanceWorth
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.Correction
import com.skohscripts.hermes.core.learning.Drift
import com.skohscripts.hermes.core.learning.EndKind
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.Reading
import com.skohscripts.hermes.core.learning.ReleaseEnd
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.learning.WeekShare
import com.skohscripts.hermes.core.learning.correctedDates
import com.skohscripts.hermes.core.learning.figuresOf
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.learning.riskOf
import com.skohscripts.hermes.core.learning.scenario
import com.skohscripts.hermes.core.learning.standing
import com.skohscripts.hermes.core.learning.withEntryDays
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.ExampleWord
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.epochDay
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.reports.plainText
import com.skohscripts.wip.holidays.Workdays
import io.ktor.http.encodeURLPathPart
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.summary
import kotlinx.html.svg
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

/** The order of the releases (backlog R15): the open ones first, then by due date, those without one last, then by title. */
internal val RELEASE_ORDER: Comparator<Readiness> = compareBy({ it.milestone?.open == false }, { it.dueDate == null }, { it.dueDate }, { it.release })

/** What the pages show of the releases on a day (forecast R16, R17), with the costs of the states, `null` without workflow, the scope growth (forecast R32), and the days off that come from the example. */
internal class Releases(
    val throughput: Throughput, val rows: List<Readiness>, val overlaps: Map<String, Overlap>, val today: LocalDate, private val samples: List<Int>, val roadmap: Roadmap?,
    val costs: StateCosts?, val youngSince: LocalDate?, val scopeGrowth: Double, private val holidays: Set<LocalDate>, val exampleDays: List<ExampleWord>,
    private val flow: List<FlowItem>, private val standing: (Readiness) -> Standing, private val readiness: (List<FlowItem>, List<Milestone>) -> List<Readiness>,
) {
    val sampleWeeks: Int get() = samples.size
    val activeWeeks: Int get() = samples.count { it > 0 }

    /** The corrected dates of the release of [row] (machine-learning R64), a release of [project], by what a [reading] gives it of the [past] of the base (R67). */
    fun corrected(row: Readiness, past: Past, project: BaseProject, reading: Reading = past.reading): CorrectedDates? =
        corrected(row, reading.correction(past.releases, project, today, row.release))

    private fun corrected(row: Readiness, correction: Correction, standing: Standing = standing(row)): CorrectedDates? = correctedDates(row, standing, correction, holidays)

    /** The release of [row] under a [change], and its end, of the kind of that of the page, [now], by the same [correction] (machine-learning R49). */
    fun scenario(row: Readiness, now: ReleaseEnd, correction: Correction?, change: Change): Scenario {
        val then = scenario(row, flow, change, readiness)
        // Its age and what it finished stay those of today: a change only takes work out.
        return Scenario(change.without.size, change.due, then, releaseEnd(then, correction?.let { corrected(then, it, standing(row).copy(open = then.remaining)) }, now.kind))
    }
}

/** What a release becomes without [taken] of its work items and with another [due] date, `null` for its own (machine-learning R49): its [row], and its [end], `null` once nothing remains. */
internal class Scenario(val taken: Int, val due: LocalDate?, val row: Readiness, val end: ReleaseEnd?)

/** The days off of the team around [today] (forecast R3). */
internal fun Profile.holidays(today: LocalDate): Set<LocalDate> = Workdays.holidaysFor(today, forecast.holidayCountry, forecast.extraHolidays.joinToString(","))

/** What the trials of every release of a team draw from on [today] (forecast R3, R29): its weekly [samples], the [costs] of its states, `null` without workflow, and the [holidays]. */
internal class TeamPace(profile: Profile, flow: List<FlowItem>, today: LocalDate, durations: List<StateDuration>) {
    val holidays: Set<LocalDate> = profile.holidays(today)
    val samples: List<Int> = weeklyThroughputSamples(flow, profile.dependencies?.nearFinalStates.orEmpty(), today.toString(), profile.forecast.sampleWeeks)
    val costs: StateCosts? = profile.dependencies?.workflowStates.orEmpty().let { states -> if (states.isEmpty()) null else stateCosts(durations, flow, states, today) }

    /** The day of the first work item, when a whole one of the weeks drawn comes before it (forecast R16); `null` for an older tracker. */
    val youngSince: LocalDate? = flow.flatMap { listOfNotNull(epochDay(it.createdAt), epochDay(it.closedAt)) }.minOrNull()?.takeIf { today.toEpochDays() - it < 7L * (samples.size - 1) }?.let(LocalDate::fromEpochDays)
}

/** Since when the pace of a young tracker is counted (forecast R16). */
internal fun youngText(since: LocalDate): String = message("readiness.young", "$since")

/**
 * The readiness of the releases on [today], from the whole cache whatever a page filters (forecast R11, R16), the
 * remaining effort weighed by the recorded [durations] of the states (forecast R29). The scope grows only once the
 * history was read ([historyRead], forecast R32): before, the entry days are too often a creation day, and say no more when a release started.
 */
internal fun releases(profile: Profile, items: List<WorkItem>, milestones: List<Milestone>, today: LocalDate, durations: List<StateDuration>, historyRead: Boolean): Releases {
    val states = profile.dependencies?.workflowStates.orEmpty()
    val nearFinal = profile.dependencies?.nearFinalStates.orEmpty()
    val flow = flowItems(items, states)
    val throughput = teamThroughput(flow, nearFinal, today.toString(), profile.forecast.throughputWeeks)
    val pace = TeamPace(profile, flow, today, durations)
    val (holidays, samples, costs) = Triple(pace.holidays, pace.samples, pace.costs)
    val growth = if (historyRead) scopeGrowth(flow, milestones) else 0.0
    fun readiness(items: List<FlowItem>, milestones: List<Milestone>) =
        releaseReadiness(items, milestones, states, nearFinal, today, throughput.perWeek, holidays, samples, costs = costs?.costs, scopeGrowth = growth)
    val held by lazy { flow.withEntryDays(historyRead).groupBy { it.release } }
    fun standing(row: Readiness) = standing(held[row.release].orEmpty(), nearFinal, row.startDate?.toEpochDays(), today)
    val rows = readiness(flow, milestones)
    val spans = rows.map { it.span }
    return Releases(throughput, rows.sortedWith(RELEASE_ORDER), versionOverlaps(spans), today, samples, releaseRoadmap(spans, today, throughput.perWeek, holidays), costs, pace.youngSince, growth, holidays, profile.exampleDays(), flow, ::standing, ::readiness)
}

/** The team throughput with its measurement period (forecast R16). */
internal fun throughputText(throughput: Throughput): String {
    // Two decimals under one item a week, where one would hide a slow team behind "0.0".
    val perWeek = decimal(throughput.perWeek, if (throughput.perWeek < 1) 2 else 1)
    return message("readiness.throughput.${throughput.basis.name.lowercase()}", perWeek, "${throughput.weeks}")
}

internal fun FlowContent.throughputLine(throughput: Throughput) = p { +throughputText(throughput) }

/**
 * What the remaining effort and the scope margin rest on (forecast R32), and what the cautious dates rest on when
 * [cautious] (forecast R16), in the sentence [trials]: the dashboard of a version names its chances too (forecast R17).
 */
internal fun FlowContent.methodLines(releases: Releases, cautious: Boolean, trials: String = "readiness.forecast") {
    releases.costs?.let { p { +message("readiness.costs.${it.source.name.lowercase()}", "$MIN_COST_SAMPLES") } }
    if (releases.scopeGrowth > 0) p { +message("readiness.scopeGrowth", "${Math.round(releases.scopeGrowth * 100)}") }
    if (cautious) {
        p {
            +message(trials, "$FORECAST_TRIALS", "$FORECAST_SEED", "${releases.sampleWeeks}", "${releases.activeWeeks}")
            if (releases.activeWeeks < MIN_ACTIVE_WEEKS) +" ${message("readiness.unreliable", "$MIN_ACTIVE_WEEKS")}"
        }
    }
    if (releases.throughput.basis != ThroughputBasis.NONE) releases.youngSince?.let { p { +youngText(it) } }
}

/** " (+12 d)" for a date [slip] days after the due date, " (on time)" for one that is not, nothing without a due date. */
internal fun slipText(slip: Int?) = when {
    slip == null -> ""
    slip > 0 -> " (${message("readiness.late", "$slip")})"
    else -> " (${message("readiness.onTime")})"
}

internal fun dueText(row: Readiness): String =
    row.dueDate?.toString().orEmpty() + (row.daysRemaining?.let { " (${if (it >= 0) message("readiness.daysLeft", it) else message("readiness.daysPast", -it)})" } ?: "")

internal fun projectedText(row: Readiness, today: LocalDate): String = when {
    row.projectedEnd != null ->
        "${row.projectedEnd}${slipText(row.slip(row.projectedEnd))}" + if (row.projectedFrom > today) ", ${message("readiness.from", "${row.projectedFrom}")}" else ""
    row.remaining > 0 -> message("readiness.undetermined")
    else -> ""
}

/** The remaining count, followed by the effort it weighs when the two differ (forecast R32). */
internal fun remainingText(row: Readiness): String {
    val units = decimal(row.remainingEffort)
    return "${row.remaining}" + if (units == decimal(row.remaining.toDouble())) "" else " (${message("readiness.effort", units)})"
}

/** The projected end of [projectedText], followed by the end with the scope margin when it is another day (forecast R32). */
internal fun projectedWithMargin(row: Readiness, today: LocalDate): String =
    projectedText(row, today) + (row.shownMargin?.let { "; ${message("readiness.margin", "$it")}" } ?: "")

internal fun cautiousText(row: Readiness): String = row.forecastP85?.let { "$it${slipText(row.slip(it))}" }.orEmpty()

/** The tone of a risk (application-theme R8): green for done, red for overdue, an outline for at risk. */
internal fun tone(risk: Risk): String? = when (risk) {
    Risk.DONE -> "done"
    Risk.OVERDUE -> "error"
    Risk.AT_RISK -> "watch"
    Risk.EMPTY, Risk.OK -> null
}

/** The risk of the release of [row], which its [corrected] dates decide when the page has some (forecast R13), and its [overlap]. */
internal fun FlowOrPhrasingContent.risk(row: Readiness, corrected: CorrectedDates?, overlap: Overlap?) {
    val risk = riskOf(row, corrected)
    chip(message("readiness.risk.${risk.name.lowercase()}"), tone(risk))
    overlap?.next?.let { +" · ${message("readiness.overlapsNext", it, overlap.nextDays!!)}" }
    overlap?.previous?.let { +" · ${message("readiness.overlapsPrevious", it, overlap.previousDays!!)}" }
}

/** The colour of the bar of a release at that [risk] (application-theme R23, forecast R16): done, overdue, at risk; neutral otherwise. */
internal fun barState(risk: Risk) = when (risk) {
    Risk.DONE -> BarState.DONE
    Risk.OVERDUE -> BarState.LATE
    Risk.AT_RISK -> BarState.WATCH
    Risk.EMPTY, Risk.OK -> null
}

/**
 * The dashboard of one version (forecast R17): its readiness, its burn-up and its go/no-go, `null` when the profile does not say what a
 * state and a blocked-by section are; its [tracker] is named when the product has several (product R43). With what the page [learned] of
 * the past, `null` on a shared page (machine-learning R64).
 */
internal class VersionDashboard(
    val releases: Releases, override val row: Readiness, val last: BurnPoint?, val chart: BurnupChart?, val gate: GoNoGo?, val tracker: String? = null, val learned: Learned? = null, asked: Asked = Asked(),
    override val left: List<Remaining> = emptyList(),
) : Questioned {
    // Computed with the dashboard, off the request thread.
    override val corrected: CorrectedDates? = learned?.corrected(releases, row)
    override val weeks: List<WeekShare> = corrected?.weeks(row).orEmpty()
    override val dayWorth: ChanceWorth? = corrected?.let { dates -> asked.day?.let { learned!!.replayed!!.past.worth(learned.project!!, dates, it) } }
    override val end: ReleaseEnd? = releaseEnd(row, corrected)
    override val scenario: Scenario? = end?.let { now -> asked.change(row, left.map { it.item.number })?.let { releases.scenario(row, now, corrected?.correction, it) } }

    /** What the release will probably gain (machine-learning R27). */
    val added: ToBeAdded? = learned?.added(row, releases.today)
}

/** The dashboard of [release] on [today]; `null` when no milestone and no work item bears that title (forecast R17). */
internal fun versionDashboard(
    profile: Profile, release: String, items: List<WorkItem>, milestones: List<Milestone>, today: LocalDate, durations: List<StateDuration>, historyRead: Boolean, snapshots: List<BurnPoint>,
    tracker: String? = null, links: TrackerLinks? = null, learned: Learned? = null, asked: Asked = Asked(),
): VersionDashboard? {
    val releases = releases(profile, items, milestones, today, durations, historyRead)
    val row = releases.rows.firstOrNull { it.release == release } ?: return null
    val own = items.filter { it.milestone == release }
    val series = burnSeries(reconstructBurn(flowItems(own, emptyList()), today), snapshots)
    val states = profile.dependencies?.workflowStates.orEmpty()
    val flow = flowItems(own, states).filterNot { isDone(it, profile.dependencies?.nearFinalStates.orEmpty()) }.associateBy { it.id }
    val left = own.filter { it.number in flow }.map { Remaining(it, flow.getValue(it.number).workflowState, ItemRef(tracker, it.number), "${it.number}") }.sortedWith(compareBy({ states.indexOf(it.state) }, { it.item.number }))
    val gate = profile.dependencies?.takeIf { it.workflowStates.isNotEmpty() && it.headings.isNotEmpty() }?.let { dependencies ->
        val all = gateItems(items, dependencies, profile.workQueues?.importance?.mustHave, profile.deliveryTracker.workItemLink, requestLink = profile.requestLink, links = links)
        val numbers = own.map { it.number }.toSet()
        goNoGo(all.filter { it.id in numbers }, all, dependencies.nearFinalStates, row.dueDate, row.slip(row.projectedEnd))
    }
    return VersionDashboard(releases, row, series.lastOrNull(), burnupChart(series, today, row.dueDate, row.projectedEnd, row.forecastP50, row.forecastP85), gate, tracker, learned, asked, left)
}

private fun points(line: List<ChartPoint>) = line.joinToString(" ") { "${it.x},${it.y}" }

/** A date of the readiness as a figure: the day, or a dash, and its slip, in a chip when it is late (application-theme R8), or what the page says of one that is [onTime]. */
internal fun DL.dateFigure(name: String, row: Readiness, date: LocalDate?, none: String? = null, onTime: String = message("readiness.onTime")) {
    val slip = row.slip(date)
    when {
        date == null -> figure(message(name), NO_VALUE, none)
        slip == null -> figure(message(name), "$date")
        slip > 0 -> figure(message(name), "$date", message("readiness.late", "$slip"), "watch")
        else -> figure(message(name), "$date", onTime)
    }
}

/**
 * What the page of a release says first (forecast R17), from the end that it reads first (machine-learning R49): when it is
 * probably done, the cautious date, and how that stands to its due date; or why there is no date.
 */
private fun answerText(dashboard: VersionDashboard): String {
    val row = dashboard.row
    val end = dashboard.end
    if (row.total == 0) return message("dashboard.answer.empty")
    if (row.remaining == 0) return message("dashboard.answer.done")
    if (end == null) return message("dashboard.answer.none")
    val median = end.median
    val dates = when {
        median == null -> message("dashboard.answer.far")
        end.kind == EndKind.PROJECTED -> message(if (dashboard.releases.activeWeeks == 0) "dashboard.answer.idle" else "dashboard.answer.slow", "$median", "${dashboard.releases.sampleWeeks}")
        end.cautious == null -> message("dashboard.answer.half", "$median")
        else -> message("dashboard.answer.dates", "$median", "${end.cautious}")
    }
    return listOfNotNull(dates, heldText(row, end)).joinToString(" ")
}

/** How the [end] that a page reads first stands to the due date of the release of [row] (forecast R17); `null` without a due date, or a date to compare with it. */
internal fun heldText(row: Readiness, end: ReleaseEnd): String? {
    val due = row.dueDate ?: return null
    val left = row.daysRemaining!!
    val slip = row.slip(end.median)
    return when {
        left < 0 -> message("dashboard.answer.passed", "$due", -left)
        end.chance != null -> message("dashboard.answer.chance", "${end.chance}", "$due")
        slip == null -> null
        slip > 0 -> message("dashboard.answer.late", slip, "$due")
        else -> message("dashboard.answer.inTime", "$due")
    }
}

/** The dates that 50, 85 and 95 % of the trials of the release of [row] end by (forecast R17), on one line. */
internal fun FlowContent.doneBy(row: Readiness) {
    val percentiles = listOf(50 to row.forecastP50, 85 to row.forecastP85, 95 to row.forecastP95).filter { it.second != null }
    if (percentiles.isEmpty()) return
    p {
        +message("dashboard.doneBy")
        for ((index, percentile) in percentiles.withIndex()) {
            +"${if (index == 0) " " else " · "}${message("readiness.percent", "${percentile.first}")} "
            span(MONO) { +"${percentile.second}" }
        }
    }
}

/**
 * The card of the version of [dashboard] (forecast R17): the answer in one sentence, then a row of figures for each kind of date
 * under its name, the current ones then the corrected ones (machine-learning R64), and under them what they rest on (forecast R32), whose method is folded.
 */
private fun FlowContent.dashboardFigures(dashboard: VersionDashboard) = section("card") {
    val row = dashboard.row
    val releases = dashboard.releases
    attributes["aria-label"] = message("dashboard.figures", row.release)
    p("answer") { +answerText(dashboard) }
    toBeAdded(dashboard)
    if (row.forecastP50 != null && releases.activeWeeks < MIN_ACTIVE_WEEKS) p(SECONDARY) { +message("dashboard.answer.unreliable", "$MIN_ACTIVE_WEEKS", "${releases.sampleWeeks}") }
    note { +message("dashboard.kind.pace") }
    dl("figures") {
        figure(message("dashboard.figure.progress"), message("readiness.percent", "${row.progressPercent}"), message("dashboard.figure.done", "${row.done}", "${row.total}", row.done - row.closed))
        val units = decimal(row.remainingEffort)
        figure(message("dashboard.figure.remaining", row.remaining), "${row.remaining}", message("readiness.effort", units).takeIf { units != decimal(row.remaining.toDouble()) })
        dateFigure("dashboard.figure.projectedEnd", row, row.projectedEnd, message("readiness.undetermined").takeIf { row.remaining > 0 })
        dateFigure("dashboard.figure.cautious", row, row.forecastP85)
        row.onTimeChance?.let { figure(message("dashboard.figure.chance", "${row.dueDate}"), message("readiness.percent", "$it")) }
    }
    dashboard.corrected?.let {
        note { +message("dashboard.kind.corrected") }
        correctedFigures(row, it, dashboard.learned!!.replayed!!.past, dashboard.learned.project!!)
    }
    div("method $SECONDARY") {
        dashboard.learned?.sentence(dashboard.corrected?.correction, row.forecastP50 != null)?.let { p { +it } }
        doneBy(row)
        if (row.projectedEnd != null && row.projectedFrom > releases.today) p { +message("dashboard.from", "${row.projectedFrom}") }
        row.shownMargin?.let { p { +message("dashboard.margin", "$it") } }
        details {
            summary { +message("dashboard.method") }
            throughputLine(releases.throughput)
            methodLines(releases, row.forecastP85 != null, "dashboard.forecast")
            if (row.projectedEnd != null) exampleDaysOff(releases.exampleDays)
        }
    }
}

/** What the page of a release, at [address], shows of [dashboard] under its title (forecast R17 to R20, R35), with the block of its [insights], what they say [beside] the checks of the go/no-go, what the address [asked] and its [drift]. */
internal fun FlowContent.versionDashboard(
    address: String, dashboard: VersionDashboard, asked: Asked, insights: (FlowContent.() -> Unit)?, beside: (FlowContent.() -> Unit)? = null, drift: Drift? = null,
) = section("dashboard") {
    val row = dashboard.row
    val milestone = row.milestone
    // The line under the title: the risk first, then the dates of the milestone and the way to the tracker.
    p(SECONDARY) {
        risk(row, dashboard.corrected, dashboard.releases.overlaps[row.release])
        row.startDate?.let {
            +" · ${message("dashboard.start")} "
            span(MONO) { +"$it" }
        }
        +" · "
        if (row.dueDate == null) +message("dashboard.due.none") else {
            +"${message("dashboard.due")} "
            dated(dueText(row))
        }
        milestone?.webUrl?.takeIf { it.isNotEmpty() }?.let {
            +" · "
            linked(message("dashboard.tracker"), it)
        }
    }
    milestone?.description?.let(::plainText)?.takeIf { it.isNotEmpty() }?.let { p { +it } }
    dashboardFigures(dashboard)
    insights?.invoke(this)
    drift?.let { driftBlock(it) }
    byWhen(address, dashboard, asked)
    whatIf(address, dashboard, asked)
    dashboard.learned?.let { originPanel(dashboard.releases, it, figuresOf(row, dashboard.corrected), dashboard.corrected?.correction, dashboard.corrected?.let { dates -> row to dates }, added = dashboard.added?.takeUnless { it.by.trial.verdict == Verdict.REFUSED }) }

    h2 { +message("dashboard.states") }
    if (row.breakdown.isEmpty()) {
        empty(message("dashboard.states.none"))
    } else {
        cardTable(message("dashboard.states"), captioned = false) {
            thead {
                tr { for (column in listOf("state", "count", "share")) th(ThScope.col) { +message("dashboard.$column") } }
            }
            tbody {
                for (state in row.breakdown) {
                    tr {
                        td { +if (state.nearFinal) message("dashboard.nearFinal", state.state) else state.state }
                        td { +"${state.count}" }
                        td {
                            progress {
                                max = "${row.open}"
                                value = "${state.count}"
                                attributes["aria-label"] = message("dashboard.share")
                            }
                            +" ${message("readiness.percent", "${Math.round(100.0 * state.count / row.open)}")}"
                        }
                    }
                }
            }
        }
    }

    burnup(row.release, dashboard.chart, dashboard.last, row.dueDate)

    dashboard.gate?.let { gate ->
        h2 { +message("dashboard.gate") }
        p { if (gate.go) chip(message("dashboard.go"), "done") else chip(message("dashboard.noGo"), "error") }
        ul {
            for (check in gate.checks) {
                li {
                    val name = message("gate.${check.check.name.lowercase()}")
                    val detail = when {
                        check.ok -> row.dueDate?.toString().takeIf { check.check == GateCheck.DUE_DATE_SET }
                        check.items.isNotEmpty() -> check.items.joinToString(", ") { "${ItemRef(dashboard.tracker, it)}" }
                        check.count != null -> message("gate.${check.check.name.lowercase()}.failed", check.count!!)
                        else -> null
                    }
                    +"${message(if (check.ok) "gate.ok" else "gate.no")}${colon()}$name${detail?.let { " ($it)" }.orEmpty()}"
                }
            }
        }
        beside?.invoke(this)
    }
}

/** The burn-up of the [release] (forecast R19), as its [chart] draws it to its [last] point, with its [dueDate]. */
internal fun FlowContent.burnup(release: String, chart: BurnupChart?, last: BurnPoint?, dueDate: LocalDate?) {
    h2 { +message("dashboard.burnup") }
    if (chart == null || last == null) {
        empty(message("dashboard.burnup.none"))
    } else {
        // Lines told apart by their stroke, not by a colour: thin for the scope, thick for what is delivered, dashes for the dates to come.
        svg {
            role = "img"
            attributes["aria-label"] = message("dashboard.burnup.label", release, "${last.scope}", "${last.delivered}", "${last.date}")
            attributes["viewBox"] = "0 0 100 36"
            attributes["preserveAspectRatio"] = "none"
            unsafe {
                fun line(points: List<ChartPoint>, stroke: String) {
                    if (points.isNotEmpty()) +"<polyline points=\"${points(points)}\" fill=\"none\" stroke=\"currentColor\" vector-effect=\"non-scaling-stroke\" $stroke/>"
                }
                fun mark(x: Double, stroke: String) = line(listOf(ChartPoint(x, 0.0), ChartPoint(x, 36.0)), stroke)
                for ((_, x) in chart.months) mark(x, "stroke-width=\"1\" opacity=\"0.2\"")
                chart.dueX?.let { mark(it, "stroke-width=\"1\" stroke-dasharray=\"8 3 2 3\"") }
                line(chart.scopeLine, "stroke-width=\"1\"")
                line(chart.deliveredLine, "stroke-width=\"3\"")
                line(chart.projectionLine, "stroke-width=\"2\" stroke-dasharray=\"6 4\"")
                for (forecast in chart.forecastLines) line(forecast.line, "stroke-width=\"1\" stroke-dasharray=\"2 3\"")
            }
        }
        p {
            +listOfNotNull(
                message("dashboard.burnup.window", "${chart.windowStart}", "${chart.windowEnd}", "${last.scope}", "${last.delivered}", "${last.date}"),
                chart.projectionDate?.let { message("dashboard.burnup.projection", "$it") },
                chart.forecastLines.takeIf { it.isNotEmpty() }?.let { lines -> message("dashboard.burnup.forecast", lines.joinToString(", ") { "${it.percentile.uppercase()} ${it.date}" }) },
                dueDate?.let { message("dashboard.burnup.due", "$it") },
            ).joinToString(" ")
        }
    }
}

/**
 * The link from the name of [release] to its work items (backlog R2): those of [every] state from a row that counts
 * what is done with what remains, the open ones from a row that counts what remains. They are those of its tracker [of];
 * the name alone when the page of the work items does not cover it, where its name would filter nothing (product R43).
 */
internal fun FlowOrPhrasingContent.inventory(release: String, of: Reached, every: Boolean = false) {
    if (Part.BACKLOG !in of.profile.deliveryTracker.parts) return +release
    a(href = address(BacklogFilter(if (every) null else WorkItemState.OPEN, milestone = release, trackers = listOfNotNull(of.name)))) { +release }
}

/** The address of the page of [release], of the tracker named [tracker] in a product of several (forecast R35). */
internal fun releaseAddress(release: String, tracker: String?): String = listOfNotNull("/milestones", tracker, release.encodeURLPathPart()).joinToString("/")

/** A link to the page of [release]; `data-local` has a copy drop it, as an address of HERMES opens for nobody else (forecast R36). */
internal fun FlowOrPhrasingContent.releasePageLink(release: String, tracker: String?) = a(href = releaseAddress(release, tracker)) {
    attributes["data-local"] = "true"
    +release
}

/** The name of [release] of the tracker [of], leading to its page; [otherwise] where its parts hold no releases (forecast R36). */
internal fun FlowOrPhrasingContent.releaseName(release: String, of: Reached, otherwise: FlowOrPhrasingContent.() -> Unit = { +release }) {
    if (Part.RELEASES in of.profile.deliveryTracker.parts) releasePageLink(release, of.name) else otherwise()
}

/** Where a message puts the name of a release, for [naming] to link it: a character that no text holds. */
internal val HERE = 0.toChar().toString()

/** The sentence [says], with [name] where it holds [HERE]. */
internal fun FlowOrPhrasingContent.naming(says: String, name: FlowOrPhrasingContent.() -> Unit) {
    +says.substringBefore(HERE)
    if (HERE !in says) return
    name()
    +says.substringAfter(HERE)
}

/** The roadmap of the page "Releases" (forecast R28): the placed releases of the tracker [of] on one axis, their overlaps, their gaps and their overloads; its line counts their risks, by the [corrected] dates of the table. */
internal fun FlowContent.roadmap(releases: Releases, corrected: Map<String, CorrectedDates>, of: Reached) {
    val placed = releases.roadmap
    val holds = if (placed == null) {
        message("roadmap.holds.none")
    } else {
        val readiness = releases.rows.associateBy { it.release }
        val risks = placed.rows.map { riskOf(readiness.getValue(it.release), corrected[it.release]) }
        val counted = listOf(Risk.OVERDUE, Risk.AT_RISK).mapNotNull { risk -> risks.count { it == risk }.takeIf { it > 0 }?.let { "$it ${message("readiness.risk.${risk.name.lowercase()}")}" } }
        (listOfNotNull(
            message("roadmap.holds", placed.rows.size, "${placed.axisStart}", "${placed.axisEnd}"),
            placed.rows.count { it.excess > 0 }.takeIf { it > 0 }?.let { message("roadmap.holds.overloaded", it) },
        ) + counted).joinToString(" · ")
    }
    fold("roadmap", message("roadmap.heading"), holds, tracker = of.name) { roadmapBody(releases, of) }
}

private fun FlowContent.roadmapBody(releases: Releases, of: Reached) {
    val roadmap = releases.roadmap ?: return empty(message("roadmap.none"))
    val readiness = releases.rows.associateBy { it.release }
    val today = roadmap.place(releases.today)
    p { +message("roadmap.axis", "${roadmap.axisStart}", "${roadmap.axisEnd}", "${releases.today}") }
    cardTable(message("roadmap.caption", of.name ?: of.profile.deliveryTracker.project)) {
        thead { tr { for (column in listOf("release", "start", "end", "timeline", "progress", "load")) th(ThScope.col) { +message("roadmap.column.$column") } } }
        tbody {
            for (row in roadmap.rows) {
                val progress = readiness.getValue(row.release).progressPercent
                // A late end is red whatever the risk says (FCS-29).
                val tone = if (row.late || row.excess > 0) "error" else tone(readiness.getValue(row.release).risk).takeIf { it != "watch" }
                tr {
                    td { releaseName(row.release, of) }
                    td { dated(if (row.declaredStart == null) message("roadmap.assumed", "${row.start}") else "${row.start}") }
                    td { dated(if (row.dueDate == null) message("roadmap.assumed", "${row.end}") else "${row.end}") }
                    td {
                        // Told by its strokes as the burn-up: a box for the plan, filled as far as the progress, dashes to a late projected end.
                        svg(tone?.let { "bar-$it" }) {
                            role = "img"
                            attributes["aria-label"] = listOfNotNull(
                                message("roadmap.bar", row.release, "${row.start}", "${row.end}", "$progress"),
                                row.projectedEnd?.takeIf { row.late }?.let { message("roadmap.bar.late", "$it") },
                            ).joinToString(", ")
                            attributes["viewBox"] = "0 0 100 6"
                            attributes["preserveAspectRatio"] = "none"
                            unsafe {
                                val left = roadmap.place(row.start)
                                val width = maxOf(roadmap.place(row.end) - left, 0.8)
                                fun mark(x: Double, more: String) = +"<line x1=\"$x\" y1=\"0\" x2=\"$x\" y2=\"6\" stroke=\"currentColor\" vector-effect=\"non-scaling-stroke\" $more/>"
                                for (month in roadmap.months) mark(roadmap.place(month), "stroke-width=\"1\" opacity=\"0.2\"")
                                +"<rect x=\"$left\" y=\"1\" width=\"${"%.2f".format(Locale.ROOT, width * progress / 100)}\" height=\"4\" fill=\"currentColor\" opacity=\"0.5\"/>"
                                +"<rect x=\"$left\" y=\"1\" width=\"${"%.2f".format(Locale.ROOT, width)}\" height=\"4\" fill=\"none\" stroke=\"currentColor\" vector-effect=\"non-scaling-stroke\"/>"
                                if (row.late) {
                                    +"<line x1=\"${roadmap.place(row.dueDate!!)}\" y1=\"3\" x2=\"${roadmap.place(row.projectedEnd!!)}\" y2=\"3\" stroke=\"currentColor\" vector-effect=\"non-scaling-stroke\" stroke-width=\"2\" stroke-dasharray=\"6 4\"/>"
                                }
                                mark(today, "stroke-width=\"2\"")
                            }
                        }
                    }
                    td { +message("readiness.percent", "$progress") }
                    td {
                        when {
                            // An overload under half a work item is not one to act on.
                            row.excess > 0 -> message("roadmap.overloaded", "${row.excess}")
                            row.late -> message("roadmap.spills", "${row.projectedEnd}")
                            else -> null
                        }?.let {
                            chip(it, "error")
                            +" "
                        }
                        +listOfNotNull(
                            message("roadmap.remaining", "${row.remaining}"),
                            row.windowCapacity?.let { message("roadmap.capacity", "$it") },
                        ).joinToString(", ")
                    }
                }
            }
        }
    }
    h3 { +message("roadmap.overlaps") }
    // Those of the table: the page says one thing of two releases (forecast R26).
    val overlaps = releases.overlaps.filterValues { it.next != null }
    val starts = inVersionOrder(releases.rows.map { it.span }).map { it.startDate }
    // Without a throughput no end is projected, so declared starts are compared with nothing (forecast R26).
    val unpaced = releases.throughput.basis == ThroughputBasis.NONE && starts.size > 1 && releases.rows.any { it.remaining > 0 }
    val none = when {
        nothingToCompare(starts) -> "roadmap.unknown"
        unpaced -> "roadmap.unknown.pace"
        else -> "roadmap.overlaps.none"
    }
    if (overlaps.isEmpty()) empty(message(none)) else ul { for ((release, it) in overlaps) li { +message("roadmap.overlap", release, it.next!!, it.nextDays!!) } }
    h3 { +message("roadmap.gaps") }
    if (roadmap.gaps.isEmpty()) empty(message(if (nothingToCompare(roadmap.rows.map { it.declaredStart })) "roadmap.unknown" else "roadmap.gaps.none")) else ul { for (it in roadmap.gaps) li { +message("roadmap.gap", it.release, it.nextRelease, it.days, "${it.from}", "${it.to}") } }
    h3 { +message("roadmap.rebalancing") }
    p { +message("roadmap.rebalancing.rule", "$WORKING_DAYS_PER_WEEK") }
    val overloaded = roadmap.rows.filter { it.excess > 0 }
    if (overloaded.isEmpty()) return empty(message("roadmap.rebalancing.none"))
    cardTable(message("roadmap.rebalancing"), captioned = false) {
        thead { tr { for (column in listOf("release", "remaining", "capacity", "excess", "suggestion")) th(ThScope.col) { +message("roadmap.column.$column") } } }
        tbody {
            for (row in overloaded) {
                tr {
                    td { releaseName(row.release, of) }
                    td { +"${row.remaining}" }
                    td { +"${row.windowCapacity}" }
                    td { +"${row.excess}" }
                    td {
                        val next = row.nextRelease
                        if (next == null) {
                            +message("roadmap.suggestion.last")
                        } else {
                            +"${message("roadmap.suggestion.carry", row.excess)} "
                            releaseName(next, of)
                        }
                    }
                }
            }
        }
    }
}
