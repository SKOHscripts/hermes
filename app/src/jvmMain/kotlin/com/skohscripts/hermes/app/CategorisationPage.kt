package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Categorised
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.TriageQuery
import com.skohscripts.hermes.core.categorisation.TriageView
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.categorisation.labelFills
import com.skohscripts.hermes.core.categorisation.scopedLabelChange
import com.skohscripts.hermes.core.categorisation.statePrefix
import com.skohscripts.hermes.core.categorisation.triageView
import com.skohscripts.hermes.core.categorisation.unknownStateLabels
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.http.formUrlEncode
import io.ktor.http.parseQueryString
import io.ktor.server.application.Application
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
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.select
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import java.time.LocalDate

/** The choices of the page, read from an address (categorisation R10). */
private fun Parameters.triageQuery() = TriageQuery(
    days = (this["days"]?.toIntOrNull() ?: 0).coerceIn(0, 365),
    missing = this["missing"]?.toIntOrNull(),
    showComplete = !this["complete"].isNullOrEmpty(),
    leastFilled = this["sort"] == "least",
)

/** The query string that gives these choices again, empty for the defaults. */
private val TriageQuery.query: String
    get() = Parameters.build {
        if (days > 0) append("days", "$days")
        if (missing != null) append("missing", "$missing")
        if (showComplete) append("complete", "1")
        if (leastFilled) append("sort", "least")
    }.formUrlEncode()

private val TriageQuery.address: String get() = if (query.isEmpty()) "/categorisation" else "/categorisation?$query"

/**
 * The page of the categorisation and the fix of one row (categorisation R10, R11): the view of the cache in [store],
 * and one label change sent to [tracker]; [today] gives the day, `YYYY-MM-DD`.
 */
internal fun Application.categorisationPage(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    today: () -> String = { LocalDate.now().toString() },
) {
    val delivery = profile.deliveryTracker
    val criteria = profile.categorisation?.criteria()
    val themes = profile.dependencies?.themes?.takeIf { profile.categorisation?.preciseThemes != false }

    routing {
        get("/categorisation") {
            val shown = notice.take()
            val query = call.request.queryParameters.triageQuery()
            val items = withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project) }
            call.respondHtml {
                lang = message("language")
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title(message("categorise.pageTitle"))
                }
                body {
                    pagesNav("/categorisation", call.viewer)
                    h1 { +message("categorise.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    if (criteria == null) {
                        p { +message("categorise.none") }
                        return@body
                    }
                    val view = triageView(items, criteria, themes, query, today())
                    choices(view, criteria, query)
                    if (view.rows.isEmpty()) p { +message("categorise.empty") } else rowsTable(view, criteria, query, delivery.project)
                    val unfilled = criteria.filterIndexed { rank, _ -> view.choices[rank].isEmpty() }
                    if (unfilled.isNotEmpty()) p { +message("categorise.noLabel", unfilled.joinToString(", ") { it.prefix }) }
                    val states = profile.dependencies?.let { unknownStateLabels(items, statePrefix(it.workflowStates), it.workflowStates, it.blockedLabel) }.orEmpty()
                    if (states.isNotEmpty()) p { +message("categorise.unknownStates", states.joinToString(", ") { (label, count) -> "$label ($count)" }) }
                }
            }
        }
        post("/categorisation/{number}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val number = call.parameters["number"]?.toLongOrNull()
            val item = criteria?.let {
                withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project) }.firstOrNull { it.number == number && it.state == WorkItemState.OPEN }
            } ?: return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            // Only the values of a criterion: the form is not a way to set any label.
            val wanted = form.getAll("label").orEmpty().filter { label -> criteria.any { labelFills(label, it.prefix) } }
            val change = scopedLabelChange(item.labels, wanted, criteria.filter { it.exclusive }.map { it.prefix })
            try {
                if (change.add.isEmpty() && change.remove.isEmpty()) {
                    notice.set(message("categorise.nothing", "${item.number}"))
                } else {
                    val changed = tracker.update(item.number, WorkItemChange(addLabels = change.add, removeLabels = change.remove))
                    withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, profile.tracking()) }
                    notice.set(message("categorise.done", "${item.number}"))
                }
            } catch (e: TrackerException) {
                val failed = message("categorise.failed", "${item.number}", e.message.orEmpty())
                err("categorise: $failed")
                notice.set(failed)
            }
            call.seeOther(parseQueryString(form["back"].orEmpty()).triageQuery().address)
        }
    }
}

/** The counts and the links that change one choice and keep the others (categorisation R10). */
private fun FlowContent.choices(view: TriageView, criteria: List<Criterion>, query: TriageQuery) {
    fun FlowContent.choice(text: String, to: TriageQuery) = if (to == query) +text else a(href = to.address) { +text }
    p { +message("categorise.counts", "${view.counts.complete}", "${view.counts.total}", "${view.counts.percentComplete}") }
    p {
        choice(message("categorise.all", "${view.counts.incomplete}"), query.copy(missing = null))
        criteria.forEachIndexed { rank, criterion ->
            +" · "
            choice(message("categorise.criterion", criterion.name, "${view.counts.missingByCriterion[rank]}"), query.copy(missing = rank))
        }
    }
    p {
        +message("categorise.window")
        for (days in listOf(7, 14, 30, 0)) {
            +" "
            choice(if (days == 0) message("categorise.window.all") else message("categorise.window.days", "$days"), query.copy(days = days))
        }
        +" · "
        a(href = query.copy(showComplete = !query.showComplete).address) { +message(if (query.showComplete) "categorise.hideComplete" else "categorise.showComplete") }
        +" · "
        a(href = query.copy(leastFilled = !query.leastFilled).address) { +message(if (query.leastFilled) "categorise.mostRecent" else "categorise.leastFilled") }
    }
}

/** The rows, each with its form: one list per criterion that has a value to offer (categorisation R10, R11). */
private fun FlowContent.rowsTable(view: TriageView, criteria: List<Criterion>, query: TriageQuery, project: String) = table {
    caption { +message("categorise.caption", project) }
    thead {
        tr {
            for (column in listOf("item", "author", "created")) th(ThScope.col) { +message("categorise.column.$column") }
            for (criterion in criteria) th(ThScope.col) { +criterion.name }
            for (column in listOf("score", "fix")) th(ThScope.col) { +message("categorise.column.$column") }
        }
    }
    tbody {
        for (row in view.rows) {
            val item = row.item
            val offered = criteria.indices.map { rank -> view.choices[rank] - row.values[rank].toSet() }
            tr {
                td {
                    linked("#${item.number}", item.webUrl)
                    +" ${item.title}"
                }
                td { +(item.author ?: message("categorise.unknownAuthor")) }
                td { +item.createdAt?.take(10).orEmpty() }
                criteria.forEachIndexed { rank, criterion -> td { cell(row, rank, criterion, offered[rank]) } }
                td { +"${row.score}/${criteria.size}" }
                td {
                    if (offered.any { it.isNotEmpty() }) {
                        form(action = "/categorisation/${item.number}", method = FormMethod.post) {
                            id = "fix-${item.number}"
                            hiddenInput(name = "back") { value = query.query }
                            button(type = ButtonType.submit) {
                                attributes["aria-label"] = message("categorise.saveLabel", "${item.number}")
                                +message("edit.save")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What a row has for one criterion, and the list of the values it could get. */
private fun FlowContent.cell(row: Categorised, rank: Int, criterion: Criterion, offered: List<String>) {
    val values = row.values[rank]
    +if (values.isEmpty()) message("categorise.missing") else values.joinToString(", ") { if (it in row.imprecise) "$it (${message("categorise.toSpecify")})" else it }
    if (offered.isEmpty()) return
    +" "
    select {
        name = "label"
        attributes["form"] = "fix-${row.item.number}"
        attributes["aria-label"] = message("categorise.choiceLabel", criterion.name, "${row.item.number}")
        option {
            value = ""
            +message(if (criterion.exclusive) "categorise.keep" else "categorise.addNone")
        }
        for (label in offered) option { +label }
    }
}
