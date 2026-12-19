package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FORECAST_TRIALS
import com.skohscripts.hermes.core.forecast.MIN_ACTIVE_WEEKS
import com.skohscripts.hermes.core.forecast.Overlap
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.SAMPLE_WEEKS
import com.skohscripts.hermes.core.forecast.THROUGHPUT_WEEKS
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.releaseReadiness
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.forecast.versionOverlaps
import com.skohscripts.hermes.core.forecast.weeklyThroughputSamples
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.wip.holidays.Workdays
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.html.select
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textArea
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import java.util.Locale

private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

/** What the page shows of the releases on a day (forecast R16). */
private class Releases(val throughput: Throughput, val rows: List<Readiness>, val overlaps: Map<String, Overlap>, val today: LocalDate, val activeWeeks: Int)

/**
 * The page of the milestones (backlog R15 to R17, forecast R16): the readiness of each release on [today], and the
 * forms that create and change a milestone.
 */
internal fun Application.milestonesPage(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    today: () -> String = { java.time.LocalDate.now().toString() },
) {
    val delivery = profile.deliveryTracker

    /** The readiness of the releases, from the whole cache whatever a page filters (forecast R11, R16). */
    fun releases(items: List<WorkItem>, milestones: List<Milestone>): Releases {
        val day = LocalDate.parse(today())
        val states = profile.dependencies?.workflowStates.orEmpty()
        val nearFinal = profile.dependencies?.nearFinalStates.orEmpty()
        val flow = flowItems(items, states)
        val throughput = teamThroughput(flow, nearFinal, day.toString())
        val holidays = Workdays.holidaysFor(day, profile.forecast?.holidayCountry, profile.forecast?.extraHolidays.orEmpty().joinToString(","))
        val samples = weeklyThroughputSamples(flow, nearFinal, day.toString())
        val rows = releaseReadiness(flow, milestones, states, nearFinal, day, throughput.perWeek, holidays, samples)
        // Open first: the order of the readiness, by due date then title, is kept within each.
        return Releases(throughput, rows.sortedBy { it.milestone?.open == false }, versionOverlaps(rows.map { it.span }), day, samples.count { it > 0 })
    }

    /**
     * Sends what [write] makes of the checked [form], then refreshes the cache: the work items carry the title and
     * the due date of their milestone (backlog R16, R17). The notice of [done] takes the title the tracker answers.
     */
    suspend fun save(call: ApplicationCall, form: Parameters, done: String, write: suspend (MilestoneChange) -> Milestone) {
        val dates = listOf(form["startDate"], form["dueDate"]).map { it.orEmpty().trim() }
        if (dates.any { it.isNotEmpty() && !DATE.matches(it) }) {
            notice.set(message("milestones.badDate"))
        } else {
            try {
                val saved = write(MilestoneChange(form["title"].orEmpty().trim(), dates[0], dates[1], form["description"].orEmpty()))
                refreshCache(tracker, store, delivery)
                notice.set(message(done, saved.title))
            } catch (e: TrackerException) {
                val failed = message("milestones.failed", e.message.orEmpty())
                err("milestones: $failed")
                notice.set(failed)
            }
        }
        call.seeOther("/milestones")
    }

    routing {
        get("/milestones") {
            val (cached, refreshedAt) = withContext(Dispatchers.IO) {
                (store.workItems(delivery.apiUrl, delivery.project) to store.milestones(delivery.apiUrl, delivery.project)) to store.refreshTime(delivery)
            }
            val releases = withContext(Dispatchers.Default) { releases(cached.first, cached.second) }
            val shown = notice.take()
            call.respondHtml {
                lang = message("language")
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title(message("milestones.pageTitle"))
                }
                body {
                    pagesNav("/milestones")
                    h1 { +message("milestones.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    refreshLine(refreshedAt, "/milestones")
                    if (releases.rows.isEmpty()) {
                        p { +message("milestones.empty") }
                    } else {
                        // Two decimals under one item a week, where one would hide a slow team behind "0.0".
                        p { +message("readiness.throughput.${releases.throughput.basis.name.lowercase()}", (if (releases.throughput.perWeek < 1) "%.2f" else "%.1f").format(Locale.ROOT, releases.throughput.perWeek), "$THROUGHPUT_WEEKS") }
                        // What the cautious dates rest on (forecast R4, R6), said as soon as one is shown.
                        if (releases.rows.any { it.forecastP85 != null }) {
                            p {
                                +message("readiness.forecast", "$FORECAST_TRIALS", "$FORECAST_SEED", "$SAMPLE_WEEKS", "${releases.activeWeeks}")
                                if (releases.activeWeeks < MIN_ACTIVE_WEEKS) +" ${message("readiness.unreliable", "$MIN_ACTIVE_WEEKS")}"
                            }
                        }
                        releaseTable(releases, delivery.project)
                    }
                    h2 { +message("milestones.new") }
                    milestoneForm("/milestones", null)
                }
            }
        }
        post("/milestones") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            if (form["title"].isNullOrBlank()) {
                notice.set(message("milestones.noTitle"))
                return@post call.seeOther("/milestones")
            }
            save(call, form, "milestones.created") { tracker.createMilestone(it) }
        }
        post("/milestones/{id}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val id = call.parameters["id"]?.toLongOrNull()
            val known = withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) }.any { it.id == id }
            if (id == null || !known) return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val open = when (form["state"]) {
                "close" -> false
                "reopen" -> true
                else -> null
            }
            // A blank title keeps the old one; the dates and the description are always sent, empty clearing them (BKL-32).
            save(call, form, "milestones.changed") { tracker.updateMilestone(id, it.copy(title = it.title?.ifEmpty { null }, open = open)) }
        }
    }
}

/** " (+12 d)" for a date [slip] days after the due date, " (on time)" for one that is not, nothing without a due date. */
private fun slipText(slip: Int?) = when {
    slip == null -> ""
    slip > 0 -> " (${message("readiness.late", "$slip")})"
    else -> " (${message("readiness.onTime")})"
}

private fun FlowContent.releaseTable(releases: Releases, project: String) = table {
    caption { +message("milestones.caption", project) }
    thead {
        tr {
            for (column in listOf("title", "state", "startDate", "dueDate")) th(ThScope.col) { +message("milestones.$column") }
            for (column in listOf("progress", "done", "remaining", "projectedEnd", "cautiousDate", "risk")) th(ThScope.col) { +message("readiness.$column") }
            for (column in listOf("description", "edit")) th(ThScope.col) { +message("milestones.$column") }
        }
    }
    tbody {
        for (row in releases.rows) {
            val milestone = row.milestone
            tr {
                td { linked(row.release, milestone?.webUrl?.ifEmpty { null }) }
                td { if (milestone != null) +message(if (milestone.open) "state.open" else "state.closed") }
                td { +milestone?.startDate.orEmpty() }
                td {
                    +row.dueDate?.toString().orEmpty()
                    row.daysRemaining?.let { +" (${if (it >= 0) message("readiness.daysLeft", it) else message("readiness.daysPast", -it)})" }
                }
                td {
                    progress {
                        max = "100"
                        value = "${row.progressPercent}"
                        attributes["aria-label"] = message("readiness.progress")
                    }
                    +" ${message("readiness.percent", "${row.progressPercent}")}"
                }
                td { +message("readiness.doneOf", "${row.done}", "${row.total}") }
                td { +"${row.remaining}" }
                td {
                    when {
                        row.projectedEnd != null -> {
                            +"${row.projectedEnd}${slipText(row.slip(row.projectedEnd))}"
                            if (row.projectedFrom > releases.today) +", ${message("readiness.from", "${row.projectedFrom}")}"
                        }
                        row.remaining > 0 -> +message("readiness.undetermined")
                    }
                }
                td { row.forecastP85?.let { +"$it${slipText(row.slip(it))}" } }
                td {
                    val overlap = releases.overlaps[row.release]
                    +listOfNotNull(
                        message("readiness.risk.${row.risk.name.lowercase()}"),
                        overlap?.next?.let { message("readiness.overlapsNext", it, overlap.nextDays!!) },
                        overlap?.previous?.let { message("readiness.overlapsPrevious", it, overlap.previousDays!!) },
                    ).joinToString(" · ")
                }
                td { +milestone?.description.orEmpty() }
                td {
                    if (milestone != null) {
                        details {
                            summary { +message("milestones.editOne", milestone.title) }
                            milestoneForm("/milestones/${milestone.id}", milestone)
                        }
                    }
                }
            }
        }
    }
}

/** The form of a creation, or of the change of [milestone]. */
private fun FlowContent.milestoneForm(action: String, milestone: Milestone?) = form(action = action, method = FormMethod.post) {
    fun field(name: String, type: InputType, value: String?) = p {
        label {
            +message("milestones.$name")
            +" "
            input(type = type, name = name) {
                value?.let { this.value = it }
                if (name == "title" && milestone == null) required = true
            }
        }
    }
    field("title", InputType.text, milestone?.title)
    field("startDate", InputType.date, milestone?.startDate)
    field("dueDate", InputType.date, milestone?.dueDate)
    p {
        label {
            +message("milestones.description")
            +" "
            textArea(rows = "3") {
                name = "description"
                +milestone?.description.orEmpty()
            }
        }
    }
    if (milestone != null) {
        p {
            label {
                +message("milestones.state")
                +" "
                select {
                    name = "state"
                    option {
                        value = ""
                        +message("edit.unchanged")
                    }
                    val event = if (milestone.open) "close" else "reopen"
                    option {
                        value = event
                        +message("milestones.$event")
                    }
                }
            }
        }
    }
    p { button(type = ButtonType.submit) { +message(if (milestone == null) "milestones.create" else "edit.save") } }
}
