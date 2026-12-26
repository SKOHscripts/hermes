package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.ThroughputBasis
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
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
import java.util.Locale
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
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textArea
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr

private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

/**
 * The page of the milestones (backlog R15 to R17, forecast R16): the readiness of each release on [today], and the
 * forms that create and change a milestone, or say what they would have written while [dryRun] is on (dry-run R13).
 */
internal fun Application.milestonesPage(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    dryRun: DryRun,
    record: Record? = null,
    today: () -> String = { java.time.LocalDate.now().toString() },
) {
    val delivery = profile.deliveryTracker

    /**
     * Sends what [write] makes of the checked [form], then refreshes the cache: the work items carry the title and
     * the due date of their milestone (backlog R16, R17). The notice of [done] takes the title the tracker answers.
     */
    suspend fun save(call: ApplicationCall, form: Parameters, done: String, write: suspend DeliveryTracker.(MilestoneChange) -> Milestone) {
        val dates = listOf(form["startDate"], form["dueDate"]).map { it.orEmpty().trim() }
        if (dates.any { it.isNotEmpty() && !DATE.matches(it) }) {
            notice.set(message("milestones.badDate"), failed = true)
        } else {
            try {
                val planning = dryRun.planning(tracker)
                val saved = (planning ?: tracker).write(MilestoneChange(form["title"].orEmpty().trim(), dates[0], dates[1], form["description"].orEmpty()))
                if (planning == null) refreshCache(tracker, store, delivery, profile.tracking(), record)
                notice.set(planning?.projectNotice() ?: message(done, saved.title))
            } catch (e: TrackerException) {
                val failed = message("milestones.failed", e.message.orEmpty())
                err("milestones: $failed")
                notice.set(failed, failed = true)
            }
        }
        call.seeOther("/milestones")
    }

    routing {
        get("/milestones") {
            val (cached, refreshedAt) = withContext(Dispatchers.IO) {
                (store.workItems(delivery.apiUrl, delivery.project) to store.milestones(delivery.apiUrl, delivery.project)) to store.refreshTime(delivery)
            }
            val (durations, historyReadAt) = withContext(Dispatchers.IO) {
                store.stateDurations(delivery.apiUrl, delivery.project) to store.historyReadAt(delivery.apiUrl, delivery.project)
            }
            val releases = withContext(Dispatchers.Default) { releases(profile, cached.first, cached.second, LocalDate.parse(today()), durations, historyRead = historyReadAt != null) }
            val shown = notice.take()
            // What the page says of the history of the tracker, when the tracker has one (storage R26).
            val history = if (Capability.HISTORY in tracker.capabilities) historySentence(historyReadAt, java.time.LocalDate.parse(today())) else null
            call.respondHtml {
                pageHead(message("milestones.pageTitle"))
                page("/milestones", call.viewer, WIDE) {
                    pageTitle(
                        message("milestones.heading"),
                        line = {
                            +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
                            refreshed(refreshedAt)
                        },
                    ) {
                        refreshButton("/milestones")
                        if (history != null) historyButton()
                    }
                    lastNotice(shown)
                    if (releases.rows.isEmpty()) {
                        history?.let { p(SECONDARY) { +it } }
                        empty(message("milestones.empty"))
                    } else {
                        figures(releases, history)
                        releaseTable(releases, delivery.project, tracker.writes)
                        roadmap(releases, delivery.project)
                    }
                    if (tracker.writes) fold(message("milestones.new"), message("milestones.new.holds")) { milestoneForm("/milestones", null) }
                }
            }
        }
        post("/milestones") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            if (form["title"].isNullOrBlank()) {
                notice.set(message("milestones.noTitle"), failed = true)
                return@post call.seeOther("/milestones")
            }
            save(call, form, "milestones.created") { createMilestone(it) }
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
            save(call, form, "milestones.changed") { updateMilestone(id, it.copy(title = it.title?.ifEmpty { null }, open = open)) }
        }
    }
}

/**
 * The card of figures of the page (backlog R15): the team throughput, the effort that remains in the releases, the open
 * milestones and those with a due date; under them, what the dates of the table rest on (forecast R16, R32) and what
 * was read of the [history] of the tracker (storage R26).
 */
private fun FlowContent.figures(releases: Releases, history: String?) = section("card") {
    attributes["aria-label"] = message("figures.label")
    val throughput = releases.throughput
    val open = releases.rows.filter { it.milestone?.open == true }
    dl("figures") {
        val basis = throughput.basis.name.lowercase()
        // Two decimals under one item a week, where one would hide a slow team behind "0.0".
        val perWeek = if (throughput.basis == ThroughputBasis.NONE) NO_VALUE else (if (throughput.perWeek < 1) "%.2f" else "%.1f").format(Locale.ROOT, throughput.perWeek)
        figure(
            message("milestones.figure.throughput.$basis", "${throughput.weeks}"), perWeek,
            // A pace that the last weeks do not confirm, or that nothing gives, is to watch.
            note = if (throughput.basis == ThroughputBasis.RECENT) null else message("milestones.figure.throughput.$basis.note", "${throughput.weeks}"), tone = "watch",
        )
        figure(message("milestones.figure.effort"), "≈ " + "%.1f".format(Locale.ROOT, releases.rows.sumOf { it.remainingEffort }))
        figure(message("milestones.figure.open", open.size), "${open.size}")
        figure(message("milestones.figure.dated"), "${open.count { it.dueDate != null }}")
    }
    div("method $SECONDARY") {
        history?.let { p { +it } }
        // What the cautious dates rest on (forecast R4, R6) is said as soon as one is shown.
        methodLines(releases, releases.rows.any { it.forecastP85 != null })
    }
}

private fun FlowContent.releaseTable(releases: Releases, project: String, writes: Boolean) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(Readiness) -> Unit) = Column(message(name), kind, rank, cell = cell)
    // Eight columns (backlog R15): what a milestone is, how it stands, then its dates; a state, a start date and what
    // is done have no column, each stands with the value it goes with.
    val columns = listOfNotNull(
        column("milestones.title", Kind.MAIN) { row ->
            // The row counts what is done with what remains: its link lists every state (backlog R2).
            span(MONO) { a(href = address(BacklogFilter(milestone = row.release))) { +row.release } }
            row.milestone?.description?.takeIf { it.isNotBlank() }?.let { under { +it } }
        },
        column("readiness.risk", Kind.TEXT, 2) { row ->
            if (row.milestone?.open == false) {
                chip(message("state.closed"), "done")
                +" "
            }
            risk(row, releases.overlaps[row.release])
        },
        column("readiness.progress", Kind.PROGRESS) { row ->
            bar(
                row.progressPercent, message("readiness.percent", "${row.progressPercent}"), message("readiness.progress"),
                note = message("readiness.doneUnder", "${row.done}", "${row.total}"), state = barState(row.risk),
            )
        },
        // Rank 4, not 3: with it the seven columns of a card of 58rem need more than the card has, in French.
        column("readiness.remaining", Kind.KEY, 4) { row -> +remainingText(row) },
        column("milestones.dueDate", Kind.DATE, 3) { row ->
            val due = dueText(row)
            val start = row.milestone?.startDate?.takeIf { it.isNotEmpty() }?.let { message("readiness.from", it) }
            dated(due)
            if (start != null) if (due.isEmpty()) span(SECONDARY) { +start } else under { +start }
        },
        column("readiness.projectedEnd", Kind.DATE, 2) { row -> dated(projectedWithMargin(row, releases.today)) },
        column("readiness.cautiousDate", Kind.DATE, 4) { row -> dated(cautiousText(row)) },
        column("milestones.edit", Kind.ACTIONS) { row ->
            row.milestone?.let { milestone ->
                // The form of a row is a menu (application-theme R13): open, it changes neither the height of the row nor the width of the page.
                menu({ +message("milestones.edit") }, label = message("milestones.editOne", milestone.title), atEnd = true) {
                    milestoneForm("/milestones/${milestone.id}", milestone)
                }
            }
        }.takeIf { writes },
    )
    dataTable(columns, releases.rows, caption = message("milestones.caption", project))
}

/** The form of a creation, or of the change of [milestone]. */
private fun FlowContent.milestoneForm(action: String, milestone: Milestone?) = form(action = action, method = FormMethod.post) {
    fun field(name: String, type: InputType, value: String?) = p {
        label {
            +message("milestones.$name")
            +" "
            input(type = type, name = name) {
                value?.let { this.value = it }
                // For the window of HERMES, whose engine shows a day as a text (desktop R10).
                if (type == InputType.date) placeholder = "YYYY-MM-DD"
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
