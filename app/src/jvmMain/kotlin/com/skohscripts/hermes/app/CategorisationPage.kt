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
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.writes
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
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.classes
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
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
 * and one label change sent to [tracker], or said while [dryRun] is on (dry-run R11); [today] gives the day, `YYYY-MM-DD`.
 */
internal fun Application.categorisationPage(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    dryRun: DryRun,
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
                pageHead(message("categorise.pageTitle"))
                page("/categorisation", call.viewer) {
                    pageTitle(message("categorise.heading"), { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) })
                    lastNotice(shown)
                    if (criteria == null) {
                        p { +message("categorise.none") }
                        return@page
                    }
                    val view = triageView(items, criteria, themes, query, today())
                    figures(view, criteria)
                    choices(view, criteria, query)
                    if (view.rows.isEmpty()) empty(message("categorise.empty")) else rowsTable(view, criteria, query, delivery.project, themeDots(items, profile.dependencies?.themes), tracker.writes)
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
            val change = scopedLabelChange(item.labels, wanted, criteria.filter { it.exclusive }.map { it.prefix }, profile.dependencies?.themes)
            try {
                if (change.add.isEmpty() && change.remove.isEmpty()) {
                    notice.set(message("categorise.nothing", "${item.number}"))
                } else {
                    val planning = dryRun.planning(tracker)
                    val changed = (planning ?: tracker).update(item.number, WorkItemChange(addLabels = change.add, removeLabels = change.remove))
                    if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, profile.tracking()) }
                    notice.set(planning?.itemNotice(ItemRef(null, item.number)) ?: message("categorise.done", "${item.number}"))
                }
            } catch (e: TrackerException) {
                val failed = message("categorise.failed", "${item.number}", e.message.orEmpty())
                err("categorise: $failed")
                notice.set(failed, failed = true)
            }
            call.seeOther(parseQueryString(form["back"].orEmpty()).triageQuery().address)
        }
    }
}

/** The figures of the window, before the filters: the share that is complete, then what lacks, by criterion (categorisation R10). */
private fun FlowContent.figures(view: TriageView, criteria: List<Criterion>) = section("card") {
    attributes["aria-label"] = message("figures.label")
    val counts = view.counts
    dl("figures") {
        figure(message("categorise.figure.complete"), message("readiness.percent", "${counts.percentComplete}"), message("categorise.figure.share", "${counts.complete}", "${counts.total}"))
        figure(message("categorise.figure.incomplete"), "${counts.incomplete}")
        criteria.forEachIndexed { rank, criterion -> figure(message("categorise.figure.criterion", criterion.name), "${counts.missingByCriterion[rank]}") }
    }
}

/** The choices of the page on one line, a form that asks it again: a segment sends its criterion with the rest (categorisation R10). */
private fun FlowContent.choices(view: TriageView, criteria: List<Criterion>, query: TriageQuery) = form(action = "/categorisation", method = FormMethod.get) {
    fun FlowContent.choice(name: String, title: String, current: String, values: List<Pair<String, String>>) = label {
        +"${message(title)} "
        select {
            this.name = name
            for ((value, text) in values) {
                option {
                    this.value = value
                    selected = value == current
                    +text
                }
            }
        }
        +" "
    }
    classes = setOf("filters")
    div("segmented") {
        role = "group"
        attributes["aria-label"] = message("categorise.filter.missing")
        val segments = listOf(Triple(null, message("categorise.filter.all"), view.counts.incomplete)) +
            criteria.mapIndexed { rank, criterion -> Triple(rank, criterion.name, view.counts.missingByCriterion[rank]) }
        for ((rank, name, count) in segments) {
            button(type = ButtonType.submit, name = "missing") {
                value = rank?.toString().orEmpty()
                attributes["aria-pressed"] = "${rank == query.missing}"
                +"$name "
                span(MONO) { +"$count" }
            }
        }
    }
    // The window of the address is offered even when it is none of the usual ones: the list says what the page shows.
    val windows = (listOf(0, 7, 14, 30) + query.days).distinct().sorted()
    choice("days", "categorise.filter.window", "${query.days}", windows.map { "$it" to if (it == 0) message("categorise.window.all") else message("categorise.window.days", "$it") })
    choice("sort", "categorise.filter.sort", if (query.leastFilled) "least" else "", listOf("" to message("categorise.sort.recent"), "least" to message("categorise.sort.least")))
    label {
        input(type = InputType.checkBox, name = "complete") {
            value = "1"
            checked = query.showComplete
        }
        +" ${message("categorise.showComplete")}"
    }
    +" "
    // "Filter" keeps the criterion that the row shows as pressed.
    button(type = ButtonType.submit, name = "missing") {
        value = query.missing?.toString().orEmpty()
        +message("filter.submit")
    }
}

/**
 * The rows, each with its form (categorisation R10, R11): the criteria share the cell of the fields, each under its
 * name with one list when it has a value to offer, so that the other columns fold (application-theme R16). Nothing is
 * offered for a tracker that HERMES only reads, which has no [writes] (product R7).
 */
private fun FlowContent.rowsTable(view: TriageView, criteria: List<Criterion>, query: TriageQuery, project: String, dots: ThemeDots?, writes: Boolean) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(Categorised) -> Unit) = Column(message("categorise.column.$name"), kind, rank, cell = cell)
    val columns = listOf(
        column("item", Kind.MAIN) { row ->
            span(MONO) { linked("#${row.item.number}", row.item.webUrl) }
            +" ${row.item.title}"
        },
        column("author", Kind.TEXT, 4) { row -> +(row.item.author ?: message("categorise.unknownAuthor")) },
        column("created", Kind.DATE, 4) { row -> row.item.createdAt?.take(10)?.let { span(MONO) { +it } } },
        column("score", Kind.STATE, 2) { row -> chip("${row.score}/${criteria.size}", "short".takeIf { row.score < criteria.size }) },
        column("fix", Kind.CONTROLS) { row ->
            val offered = criteria.indices.map { rank -> if (writes) view.choices[rank] - row.values[rank].toSet() else emptyList() }
            div("controls") {
                criteria.forEachIndexed { rank, criterion ->
                    span("control") {
                        span("control-name") { +criterion.name }
                        cell(row, rank, criterion, offered[rank], dots)
                    }
                }
                if (offered.any { it.isNotEmpty() }) {
                    form(action = "/categorisation/${row.item.number}", method = FormMethod.post) {
                        id = "fix-${row.item.number}"
                        hiddenInput(name = "back") { value = query.query }
                        button(type = ButtonType.submit) {
                            attributes["aria-label"] = message("categorise.saveLabel", "${row.item.number}")
                            +message("edit.save")
                        }
                    }
                }
            }
        },
    )
    dataTable(columns, view.rows, caption = message("categorise.caption", project))
}

/** What a row has for one criterion, and the list of the values it could get. */
private fun FlowContent.cell(row: Categorised, rank: Int, criterion: Criterion, offered: List<String>, dots: ThemeDots?) {
    val values = row.values[rank]
    // What the row has, each value in a chip; what it lacks stands out in an outlined one (application-theme R8).
    span("chips") {
        if (values.isEmpty()) chip(message("categorise.missing"), "short")
        for (value in values) {
            labelChip(value, dots?.prefix, dots?.ofLabel(value))
            if (value in row.imprecise) chip(message("categorise.toSpecify"), "short")
        }
    }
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
