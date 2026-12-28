package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.forecast.DeliveryTime
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.deliveryTime
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.workflowState
import com.skohscripts.hermes.core.report.Better
import com.skohscripts.hermes.core.report.CLOSED_GROUP
import com.skohscripts.hermes.core.report.Indicator
import com.skohscripts.hermes.core.report.PeriodStats
import com.skohscripts.hermes.core.report.REPORT_DAYS
import com.skohscripts.hermes.core.report.REPORT_DAYS_RANGE
import com.skohscripts.hermes.core.report.ReportWindow
import com.skohscripts.hermes.core.report.Share
import com.skohscripts.hermes.core.report.flaggedItems
import com.skohscripts.hermes.core.report.reportPeriodStats
import com.skohscripts.hermes.core.report.reportWindow
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.formUrlEncode
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import java.util.Locale

/** The sliding windows the page offers, in days (weekly-report R1). */
private val PRESETS = listOf(7, 14, 30)

/** The work items a list of the report shows before "and N others" (weekly-report R7). */
private const val LISTED = 12

/** What the report shows of a period (weekly-report R1 to R10); [days] is `null` for a free range, [flagged] without a flag label. */
internal class Report(
    val profile: Profile,
    val today: LocalDate,
    val days: Int?,
    val window: ReportWindow,
    val stats: PeriodStats,
    val delivery: DeliveryTime,
    val flagged: List<WorkItem>?,
    val releases: Releases,
)

/**
 * The report on [today] for the period the address asks (weekly-report R1): a free range from [since], capped at
 * today, when that day reads; else a sliding window of [days], 7 by default, from 1 to 3650.
 */
internal fun report(profile: Profile, items: List<WorkItem>, milestones: List<Milestone>, durations: List<StateDuration>, today: LocalDate, days: String?, since: String?, until: String?): Report {
    fun date(text: String?) = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val from = date(since)?.let { minOf(it, today) }
    val sliding = (days?.toIntOrNull() ?: REPORT_DAYS).coerceIn(REPORT_DAYS_RANGE)
    val window = if (from == null) reportWindow(items, today, sliding) else reportWindow(items, today, since = from, until = minOf(date(until) ?: today, today))
    val states = profile.dependencies?.workflowStates.orEmpty()
    return Report(
        profile, today, sliding.takeIf { from == null }, window, reportPeriodStats(items, window, states), deliveryTime(flowItems(items, states)),
        profile.weeklyReport?.flagLabel?.let { flaggedItems(items, it) }, releases(profile, items, milestones, today, durations, historyRead = false),
    )
}

/** The report of the tracker [of], as its block of the page shows it (weekly-report R11). */
private class TrackerReport(val of: Reached, val refreshedAt: String?, val report: Report)

/**
 * The page of the weekly report (weekly-report R1 to R11): one block for each of the [trackers] whose parts hold it
 * (product R43, R48), the names of the others being [notHere]. Computed from the cache at each display, it writes
 * nothing. [notice] ends the guided tour there (feature-guide R14).
 */
internal fun Application.reportPage(trackers: List<Reached>, store: LocalStore, notice: Notice? = null, notHere: List<String> = emptyList(), insights: Insights? = null, today: () -> java.time.LocalDate = java.time.LocalDate::now) {
    val covered = trackers.filter { Part.REPORT in it.profile.deliveryTracker.parts }
    val names = covered.mapNotNull { it.name }
    routing {
        get("/report") {
            val query = call.request.queryParameters
            val kept = call.keptTrackers(names)
            val said = notice?.take()
            val day = LocalDate.parse(today().toString())
            val shown = covered.filter { it.keptBy(kept) }.map { of ->
                val delivery = of.profile.deliveryTracker
                val (items, milestones, refreshedAt) = withContext(Dispatchers.IO) {
                    Triple(store.workItems(delivery.apiUrl, delivery.project), store.milestones(delivery.apiUrl, delivery.project), store.refreshTime(delivery))
                }
                val durations = withContext(Dispatchers.IO) { store.stateDurations(delivery.apiUrl, delivery.project) }
                // The forecast of the releases is computed off the request thread (forecast § Non-functional requirements).
                TrackerReport(of, refreshedAt, withContext(Dispatchers.Default) { report(of.profile, items, milestones, durations, day, query["days"], query["since"], query["until"]) })
            }
            // The period and the trackers stay in the address of each "Remove" (insights R3).
            val removed = query.getAll("remove").orEmpty()
            val asked = listOf("days", "since", "until").mapNotNull { key -> query[key]?.let { key to it } }
            val rows = shown.map { it.of.name }.toSet()
            val proposals = insights.proposals(call, store, removed, { insight -> insight.about.any { it.ref.tracker in rows } }) { name ->
                "/report?" + (asked + kept.map { "tracker" to it } + (removed + name).map { "remove" to it }).formUrlEncode()
            }
            call.respondHtml {
                pageHead(message("report.pageTitle"))
                page("/report", call.viewer) {
                    pageTitle(message("report.heading"), line = { projectLines(shown, { it.of }) { refreshed(it.refreshedAt) } })
                    lastNotice(said)
                    notInThisPage(notHere)
                    // The period is one for all: the address says it, whichever the tracker.
                    shown.firstOrNull()?.let { periodForms(it.report, kept.map { name -> "tracker" to name } + removed.map { name -> "remove" to name }) }
                    trackerForm("/report", names, kept, asked + removed.map { "remove" to it })
                    proposals?.invoke(this)
                    for (one in shown) {
                        val name = one.of.name
                        if (name != null) {
                            h2 { span(MONO) { +name } }
                            // Figures that are all 0 would read as a quiet week (weekly-report R11).
                            if (one.refreshedAt == null) {
                                empty(message("report.neverRead"))
                                continue
                            }
                            if (one.report.profile.dependencies?.workflowStates.isNullOrEmpty()) {
                                p {
                                    +message("report.noStates")
                                    settingLink(one.of.profile, "dependencies.workflowStates", call.viewer)
                                }
                            }
                        }
                        report(one.report, one.of)
                    }
                }
            }
        }
    }
}

private fun FlowContent.item(item: WorkItem, of: Reached) {
    span(MONO) { linked("${of.ref(item.number)}", item.webUrl.ifEmpty { null }) }
    +" ${item.title}"
}

/** A list of work items, [LISTED] at most, each followed by what [detail] says of it; "None." when empty (weekly-report R7, R8). */
private fun FlowContent.itemList(of: Reached, heading: String, items: List<WorkItem>, detail: (WorkItem) -> List<String?>) {
    blockHeading(of.name, message(heading, "${items.size}"))
    if (items.isEmpty()) return empty(message("report.none"))
    ul {
        for (item in items.take(LISTED)) {
            li {
                item(item, of)
                for (said in detail(item).filterNotNull()) {
                    +" · "
                    dated(said)
                }
            }
        }
        if (items.size > LISTED) li { +message("report.others", items.size - LISTED) }
    }
}

private fun figure(indicator: Indicator, value: Double?): String = when {
    value == null -> message("report.unknown")
    indicator.key == "lead" -> "%.1f".format(Locale.ROOT, value)
    else -> "${value.toInt()}"
}

/** The change of an indicator: its direction, its signed difference, and whether that is better or worse (weekly-report R3). */
private fun change(indicator: Indicator): String {
    val delta = indicator.delta ?: return message("report.unknown")
    if (delta == 0.0) return message("report.change.equal")
    val judged = when (indicator.better) {
        Better.NEUTRAL -> ""
        Better.UP -> message(if (delta > 0) "report.change.better" else "report.change.worse")
        Better.DOWN -> message(if (delta < 0) "report.change.better" else "report.change.worse")
    }
    return "${if (delta > 0) "↑ +" else "↓ "}${figure(indicator, delta)}$judged"
}

private fun FlowContent.shares(of: Reached, name: String, shares: List<Share>, value: (String?) -> String) = cardTable(of.named(message(name)), captioned = false) {
    thead { tr { for (column in listOf(name, "report.count", "report.share")) th(ThScope.col) { +message(column) } } }
    tbody {
        for (share in shares) {
            tr {
                td { +value(share.value) }
                td { +"${share.count}" }
                td { +message("readiness.percent", "${share.percent}") }
            }
        }
    }
}

/** The choice of the period (weekly-report R1), whose two forms keep what [kept] says of the trackers (product R43) and of the insights removed (insights R3). */
private fun FlowContent.periodForms(report: Report, kept: List<Pair<String, String>>) {
    val window = report.window
    // The period on one line (application-theme R12): the sliding windows as segments, then the free range, a form
    // of its own, as its first day is required.
    div("filters") {
        form(action = "/report", method = FormMethod.get) {
            for ((field, asked) in kept) input(type = InputType.hidden, name = field) { value = asked }
            span("segmented") {
                role = "group"
                attributes["aria-label"] = message("report.windows")
                for (days in PRESETS) {
                    button(type = ButtonType.submit, name = "days") {
                        value = "$days"
                        attributes["aria-pressed"] = "${report.days == days}"
                        +message("report.preset", "$days")
                    }
                }
            }
        }
        form(action = "/report", method = FormMethod.get) {
            for ((field, asked) in kept) input(type = InputType.hidden, name = field) { value = asked }
            p {
                for ((name, required) in listOf("since" to true, "until" to false)) {
                    label {
                        +"${message("report.$name")} "
                        input(type = InputType.date, name = name) {
                            this.required = required
                            // For the window of HERMES, whose engine shows a day as a text (desktop R10).
                            placeholder = "YYYY-MM-DD"
                            max = "${report.today}"
                            if (report.days == null) value = "${if (name == "since") window.since else window.until}"
                        }
                    }
                    +" "
                }
                button { +message("report.show") }
            }
        }
    }
}

/** The report of one tracker (weekly-report R3 to R10), under its name in a product of several (R11). */
private fun FlowContent.report(report: Report, of: Reached) {
    val window = report.window
    val stats = report.stats
    val states = report.profile.dependencies?.workflowStates.orEmpty()
    // The essentials of the period (weekly-report R7), with the period they are those of.
    section("card") {
        attributes["aria-label"] = of.named(message("figures.label"))
        dl("figures") {
            figure(message("report.figure.created"), "${window.created.size}")
            figure(message("report.figure.closed"), "${window.closed.size}")
            figure(message("report.figure.blockages", window.newBlockages.size), "${window.newBlockages.size}")
            figure(message("report.figure.entries", window.releaseEntries.size), "${window.releaseEntries.size}")
            val delivery = report.delivery
            if (delivery.sampleSize > 0) figure(message("report.figure.delivery"), "${delivery.days}", message("readiness.percent", "${delivery.targetPercent}"))
            report.flagged?.let { figure(message("report.figure.toRaise"), "${it.size}", href = "#${of.place("to-raise")}") }
        }
        div("method") { p(SECONDARY) { +message("report.period", "${window.since}", "${window.until}", window.days) } }
    }

    report.flagged?.let { flagged ->
        val heading = message("report.flagged", "${flagged.size}", report.profile.weeklyReport?.flagLabel.orEmpty())
        blockHeading(of.name, heading, of.place("to-raise"))
        if (flagged.isEmpty()) {
            empty(message("report.none"))
        } else {
            cardTable(of.named(heading), captioned = false) {
                thead { tr { for (column in listOf("item", "state", "workflowState", "release", "updated")) th(ThScope.col) { +message("report.column.$column") } } }
                tbody {
                    for (item in flagged) {
                        tr {
                            td { item(item, of) }
                            td { stateChip(item.state == WorkItemState.OPEN) }
                            td { workflowState(item.labels, states)?.let { valueChip(it) } }
                            td { item.milestone?.let { span(MONO) { releaseName(it, of) } } }
                            td { span(MONO) { +item.updatedAt.orEmpty().take(10) } }
                        }
                    }
                }
            }
        }
    }

    blockHeading(of.name, message("report.statistics"))
    cardTable(of.named(message("report.statistics.caption", "${stats.previousSince}", "${stats.previousUntil}"))) {
        thead { tr { for (column in listOf("indicator", "value", "previous", "change")) th(ThScope.col) { +message("report.column.$column") } } }
        tbody {
            for (indicator in stats.indicators) {
                tr {
                    th(ThScope.row) { +message("report.indicator.${indicator.key}") }
                    td { span(MONO) { +figure(indicator, indicator.value) } }
                    td { span(MONO) { +figure(indicator, indicator.previous) } }
                    // A change for the worse is the one to look at (application-theme R8).
                    td { change(indicator).let { if (it.endsWith(message("report.change.worse"))) chip(it, "watch") else +it } }
                }
            }
        }
    }
    val lines = listOfNotNull(
        stats.leadTimeP85?.let { message("report.leadTime", stats.leadTimeCount, figure(stats.indicators.last(), stats.indicators.last().value), "$it") },
        stats.newBlockageAverageAge?.let { message("report.blockageAge", "$it") },
    )
    if (lines.isNotEmpty()) p { +lines.joinToString(" ") }

    blockHeading(of.name, message("report.throughput"))
    cardTable(of.named(message("report.throughput")), captioned = false) {
        thead { tr { for (column in listOf("slice", "created", "closed")) th(ThScope.col) { +message("report.column.$column") } } }
        tbody {
            for (slice in stats.slices) {
                tr {
                    // The days of a slice stay on one line, as the days of the other tables do.
                    td { span(MONO) { +if (slice.start == slice.end) "${slice.start}" else message("report.slice", "${slice.start}", "${slice.end}") } }
                    for ((name, count) in listOf("created" to slice.created, "closed" to slice.closed)) {
                        td {
                            progress {
                                max = "${stats.slicePeak}"
                                value = "$count"
                                attributes["aria-label"] = message("report.column.$name")
                            }
                            +" "
                            span(MONO) { +"$count" }
                        }
                    }
                }
            }
        }
    }

    blockHeading(of.name, message("report.active", "${stats.activeCount}"))
    if (stats.activeCount == 0) {
        empty(message("report.active.none"))
    } else {
        shares(of, "report.byState", stats.byState) { if (it == CLOSED_GROUP) message("state.closed") else it ?: message("report.noState") }
        shares(of, "report.byRelease", stats.byRelease) { it ?: message("report.noRelease") }
        shares(of, "report.byAssignee", stats.byAssignee) { it ?: message("report.unassigned") }
    }

    itemList(of, "report.created", window.created) { listOf(it.createdAt?.take(10), it.milestone) }
    itemList(of, "report.closed", window.closed) { listOf(it.closedAt?.take(10), it.milestone) }
    itemList(of, "report.newBlockages", window.newBlockages) { listOf(message("report.blockedSince", it.blockedSince.orEmpty())) }
    itemList(of, "report.releaseEntries", window.releaseEntries) { listOf(message("report.entered", it.milestone.orEmpty(), it.releaseSince.orEmpty())) }

    blockHeading(of.name, message("report.releases"))
    val ongoing = report.releases.rows.filter { it.risk != Risk.DONE && it.risk != Risk.EMPTY }
    if (ongoing.isEmpty()) return empty(message("report.releases.none"))
    cardTable(of.named(message("report.releases")), captioned = false) {
        thead {
            tr {
                for (column in listOf("report.column.release", "milestones.dueDate", "readiness.projectedEnd", "readiness.cautiousDate", "readiness.remaining", "readiness.risk")) th(ThScope.col) { +message(column) }
            }
        }
        tbody {
            for (row in ongoing) {
                tr {
                    // The row counts what remains: its link lists the open items (backlog R2).
                    td { span(MONO) { releaseName(row.release, of) { inventory(row.release, of) } } }
                    td { dated(dueText(row)) }
                    td { dated(projectedText(row, report.today)) }
                    td { dated(cautiousText(row)) }
                    td { span(MONO) { +"${row.remaining}" } }
                    td { risk(row, null) }
                }
            }
        }
    }
    if (ongoing.any { it.projectedEnd != null }) exampleDaysOff(report.releases.exampleDays)
}
