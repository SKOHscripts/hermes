package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.profile.Profile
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

/** The page of the milestones (backlog R15 to R17): the cached milestones, and the forms that create and change one. */
internal fun Application.milestonesPage(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit) {
    val delivery = profile.deliveryTracker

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
            val (milestones, refreshedAt) = withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) to store.refreshTime(delivery) }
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
                    if (milestones.isEmpty()) p { +message("milestones.empty") } else milestoneTable(milestones, delivery.project)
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

private fun FlowContent.milestoneTable(milestones: List<Milestone>, project: String) = table {
    caption { +message("milestones.caption", project) }
    thead {
        tr {
            for (column in listOf("title", "state", "startDate", "dueDate", "description", "edit")) th(ThScope.col) { +message("milestones.$column") }
        }
    }
    tbody {
        // Open first, then by due date, those without one last, then by title.
        for (milestone in milestones.sortedWith(compareBy<Milestone>({ !it.open }, { it.dueDate == null }, { it.dueDate }, { it.title }))) {
            tr {
                td { linked(milestone.title, milestone.webUrl.ifEmpty { null }) }
                td { +message(if (milestone.open) "state.open" else "state.closed") }
                td { +milestone.startDate.orEmpty() }
                td { +milestone.dueDate.orEmpty() }
                td { +milestone.description }
                td {
                    details {
                        summary { +message("milestones.editOne", milestone.title) }
                        milestoneForm("/milestones/${milestone.id}", milestone)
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
