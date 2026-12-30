package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Categorised
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.TriageCounts
import com.skohscripts.hermes.core.categorisation.TriageQuery
import com.skohscripts.hermes.core.categorisation.TriageView
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.categorisation.scopedLabelChange
import com.skohscripts.hermes.core.categorisation.statePrefix
import com.skohscripts.hermes.core.categorisation.triageOrder
import com.skohscripts.hermes.core.categorisation.triageView
import com.skohscripts.hermes.core.categorisation.unknownStateLabels
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.http.parseQueryString
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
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
import kotlinx.html.a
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

/** The choices of the page, read from an address (categorisation R10), over the trackers of those [names] (product R43). */
private fun Parameters.triageQuery(names: List<String>) = TriageQuery(
    days = (this["days"]?.toIntOrNull() ?: 0).coerceIn(0, 365),
    missing = this["missing"]?.toIntOrNull(),
    showComplete = !this["complete"].isNullOrEmpty(),
    leastFilled = this["sort"] == "least",
    trackers = keptTrackers(getAll("tracker").orEmpty(), names),
)

/** The query string that gives these choices again, empty for the defaults. */
private val TriageQuery.query: String
    get() = Parameters.build {
        if (days > 0) append("days", "$days")
        if (missing != null) append("missing", "$missing")
        if (showComplete) append("complete", "1")
        if (leastFilled) append("sort", "least")
        for (name in trackers) append("tracker", name)
    }.formUrlEncode()

private val TriageQuery.address: String get() = if (query.isEmpty()) "/categorisation" else "/categorisation?$query"

/** The address of the page for the [trackers] of the product, with the filters of this [query]: those it knows, and nothing else. */
internal fun triageAddress(trackers: List<Reached>, query: String): String =
    parseQueryString(query).triageQuery(trackers.filter { Part.BACKLOG in it.profile.deliveryTracker.parts }.withCriteria().keys.mapNotNull { it.name }).address

/** A criterion of the page (product R43): its [name], and its rank among the criteria of each tracker that has it. */
private class PageCriterion(val name: String, val ranks: Map<Reached, Int>)

/**
 * The criteria of these trackers, in their order, each name once (product R16, R43). The names that one tracker gives
 * twice stay two, so that a product of one tracker keeps the ranks of its profile (product R2).
 */
private fun Map<Reached, List<Criterion>>.joined(): List<PageCriterion> = flatMap { (one, own) ->
    own.mapIndexed { rank, criterion -> (criterion.name to own.take(rank).count { it.name == criterion.name }) to (one to rank) }
}.groupBy({ it.first }, { it.second }).map { (key, ranks) -> PageCriterion(key.first, ranks.toMap()) }

/** What the page shows of the tracker [of]: its [criteria], and the [view] of its [items], whose labels are offered to them alone (product R4, R43). */
internal class Triage(val of: Reached, val criteria: List<Criterion>, val items: List<WorkItem>, val view: TriageView, val rows: List<Categorised>) {
    val dots = themeDots(items, of.profile.dependencies?.themes)
    val byNumber by lazy { items.associateBy { it.number } }
}

/** A row of the table: a work item with the criteria [of] its tracker. */
private data class TriageRow(val of: Triage, val row: Categorised)

/** What the page shows of the tracker [of] on [today], for the criterion [chosen] of the page if any. */
private fun triage(of: Reached, criteria: List<Criterion>, items: List<WorkItem>, chosen: PageCriterion?, query: TriageQuery, today: String): Triage {
    val rank = chosen?.ranks?.get(of)
    val shown = triage(of, criteria, items, query.copy(missing = rank), today)
    // The view lists every row when it is given no rank: a criterion that the tracker has not is missing on none of them.
    return if (chosen != null && rank == null) Triage(of, criteria, items, shown.view, emptyList()) else shown
}

/** The rows of the tracker [of] on [today], for this [query]. */
internal fun triage(of: Reached, criteria: List<Criterion>, items: List<WorkItem>, query: TriageQuery, today: String): Triage {
    val themes = of.profile.dependencies?.themes?.takeIf { of.profile.categorisation?.preciseThemes != false }
    val view = triageView(items, criteria, themes, query, today)
    return Triage(of, criteria, items, view, view.rows)
}

/** Those of these trackers whose profile has criteria: an empty list, which the page of the labels may leave, is a profile without. */
internal fun List<Reached>.withCriteria(): Map<Reached, List<Criterion>> = mapNotNull { one -> one.profile.categorisation?.criteria()?.takeIf { it.isNotEmpty() }?.let { one to it } }.toMap()

/** How many of the [items] of the tracker [of] the page lists as it opens on [today] (skeleton R36). */
internal fun toCategorise(of: Reached, criteria: List<Criterion>, items: List<WorkItem>, today: String): Int = triage(of, criteria, items, TriageQuery(), today).rows.size

/**
 * The page of the categorisation and the fix of one row (categorisation R10, R11): the view of the cache in [store] of
 * the [trackers] whose parts hold it (product R43, R48), the names of the others being [notHere], and one label change
 * sent to the tracker of the row, or said while its dry run is on (dry-run R11); [today] gives the day, `YYYY-MM-DD`.
 */
internal fun Application.categorisationPage(
    trackers: List<Reached>,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    notHere: List<String> = emptyList(),
    similar: SimilarWorks? = null,
    today: () -> String = { LocalDate.now().toString() },
) {
    val covered = trackers.filter { Part.BACKLOG in it.profile.deliveryTracker.parts }
    val criteria = covered.withCriteria()
    val without = (covered - criteria.keys).mapNotNull { it.name }
    val names = criteria.keys.mapNotNull { it.name }
    val joined = criteria.joined()

    routing {
        get("/categorisation") {
            val shown = notice.take()
            val query = call.request.queryParameters.triageQuery(names)
            val day = today()
            val triages = withContext(Dispatchers.IO) {
                criteria.filterKeys { it.keptBy(query.trackers) }.map { (one, own) -> triage(one, own, store.workItemsOf(one), query.missing?.let(joined::getOrNull), query, day) }
            }
            val old = withContext(Dispatchers.IO) { store.oldReadings(triages.map { it.of }) }
            val learned = triages.mapNotNull { one -> call.learnedFor(one.of)?.let { one to it } }
            val offers = learned.flatMap { (one, by) -> one.offers(by).also(one.of::showed) }
            // A tracker that HERMES only reads has no form where an answer is taken back: its rows keep it.
            val onlyRead = covered.filterNot { it.tracker.writes }.map { it.name }
            val titles = similar?.sameTitles().orEmpty().filter { (ref, title) -> !title.refused || ref.tracker in onlyRead }
            // The rows follow the filters of the page; the link counts all that its page has.
            val suggested = learned.sumOf { (one, by) -> triage(one.of, one.criteria, one.items, TriageQuery(), day).offers(by).size }
            call.respondHtml {
                pageHead(message("categorise.pageTitle"))
                page("/categorisation", call.viewer) {
                    pageTitle(message("categorise.heading"), { projectLines(triages.map { it.of }.ifEmpty { covered }, { it }) })
                    oldReadingsLine(old)
                    notInThisPage(notHere)
                    if (triages.isNotEmpty() && without.isNotEmpty()) p(SECONDARY) { +message("categorise.noneFor", without.joinToString(", ")) }
                    lastNotice(shown)
                    if (covered.isEmpty()) return@page
                    if (triages.isEmpty()) {
                        p {
                            +message("categorise.none")
                            settingLink(covered.first().profile, "categorisation", call.viewer)
                        }
                        return@page
                    }
                    val counts = triages.map { it.view.counts }.let { all ->
                        TriageCounts(all.sumOf { it.total }, all.sumOf { it.complete }, joined.map { criterion -> triages.sumOf { one -> criterion.ranks[one.of]?.let { one.view.counts.missingByCriterion[it] } ?: 0 } })
                    }
                    figures(counts, joined)
                    choices(counts, joined, query, names)
                    if (suggested > 0) p {
                        chip(message("additions.learned"))
                        +" ${message("suggest.count", suggested)} "
                        a(href = SUGGESTIONS_PAGE) { +message("suggest.see") }
                    }
                    val rows = triages.flatMap { one -> one.rows.map { TriageRow(one, it) } }.sortedWith(compareBy(triageOrder(query.leastFilled)) { it.row })
                    if (rows.isEmpty()) empty(message("categorise.empty"), id = "to-categorise".takeIf { triages.any { it.of.tracker.writes } }) else rowsTable(rows, triages.joinToString(", ") { it.of.name ?: it.of.profile.deliveryTracker.project }, query, offers.associateBy { it.of.of.value(it.item.number) to it.criterion }, titles, similar?.links?.takeIf { call.writes })
                    if (rows.any { (one, row) -> titles[one.of.ref(row.item.number)]?.refused == false }) note { +message("sameTitle.worth") }
                    for (one in triages) {
                        val unfilled = one.criteria.filterIndexed { rank, _ -> one.view.choices[rank].isEmpty() }
                        if (unfilled.isNotEmpty()) p { +one.of.said(message("categorise.noLabel", unfilled.joinToString(", ") { it.prefix })) }
                        val states = one.of.profile.dependencies?.let { unknownStateLabels(one.items, statePrefix(it.workflowStates), it.workflowStates, it.blockedLabel) }.orEmpty()
                        if (states.isNotEmpty()) p { +one.of.said(message("categorise.unknownStates", states.joinToString(", ") { (label, count) -> "$label ($count)" })) }
                    }
                    suggestionsOrigins(learned.map { (one) -> one.of })
                }
            }
        }
        for (one in covered) fix(one, criteria[one], names, store, notice, err)
        suggestedValues(criteria, store, notice, err, today) { parseQueryString(it).triageQuery(names).address }
    }
}

/** The fix of a row of the tracker [of] (categorisation R11), read with its [criteria] and written to it alone (product R4); [names] are those of the filter "Tracker" of the page. */
private fun Route.fix(of: Reached, criteria: List<Criterion>?, names: List<String>, store: LocalStore, notice: Notice, err: (String) -> Unit) = post("${of.at("/categorisation")}/{number}") {
    if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
    val delivery = of.profile.deliveryTracker
    val number = call.parameters["number"]?.toLongOrNull()
    val item = criteria?.let {
        withContext(Dispatchers.IO) { store.workItemsOf(of) }.firstOrNull { it.number == number && it.state == WorkItemState.OPEN }
    } ?: return@post call.respond(HttpStatusCode.NotFound)
    val ref = "${of.ref(item.number)}"
    val form = call.receiveParameters()
    // Only the values of a criterion: the form is not a way to set any label. "Apply" sends the one suggested, for a criterion that is still empty, whatever its list says.
    val suggested = form["suggested"]?.let { label -> criteria.find { it.fills(label) && item.labels.none(it::fills) }?.to(label) }
    val wanted = form.getAll("label").orEmpty().filter { label -> criteria.any { it.fills(label) } && suggested?.first?.fills(label) != true } + listOfNotNull(suggested?.second)
    val change = scopedLabelChange(item.labels, wanted, criteria.filter { it.exclusive }.map { it.prefix }, of.profile.dependencies?.themes)
    try {
        if (change.add.isEmpty() && change.remove.isEmpty()) {
            notice.set(message("categorise.nothing", ref))
        } else {
            val planning = of.dryRun.planning(of.tracker)
            val changed = (planning ?: of.tracker).update(item.number, WorkItemChange(addLabels = change.add, removeLabels = change.remove))
            if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, of.tracking()) }
            notice.set(planning?.itemNotice(of.ref(item.number)) ?: message("categorise.done", ref))
        }
    } catch (e: TrackerException) {
        val failed = message("categorise.failed", ref, e.message.orEmpty())
        err("categorise: $failed")
        notice.set(failed, failed = true)
    }
    call.seeOther(parseQueryString(form["back"].orEmpty()).triageQuery(names).address)
}

/** The figures of the window, before the filters: the share that is complete, then what lacks, by criterion (categorisation R10). */
private fun FlowContent.figures(counts: TriageCounts, criteria: List<PageCriterion>) = section("card") {
    attributes["aria-label"] = message("figures.label")
    dl("figures") {
        figure(message("categorise.figure.complete"), message("readiness.percent", "${counts.percentComplete}"), message("categorise.figure.share", "${counts.complete}", "${counts.total}"))
        figure(message("categorise.figure.incomplete"), "${counts.incomplete}")
        criteria.forEachIndexed { rank, criterion -> figure(message("categorise.figure.criterion", criterion.name), "${counts.missingByCriterion[rank]}") }
    }
}

/** The choices of the page on one line, a form that asks it again: a segment sends its criterion with the rest (categorisation R10); [names] are those of the trackers of the page. */
private fun FlowContent.choices(counts: TriageCounts, criteria: List<PageCriterion>, query: TriageQuery, names: List<String>) = form(action = "/categorisation", method = FormMethod.get) {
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
        val segments = listOf(Triple(null, message("categorise.filter.all"), counts.incomplete)) +
            criteria.mapIndexed { rank, criterion -> Triple(rank, criterion.name, counts.missingByCriterion[rank]) }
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
    trackerFilter(names, query.trackers)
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
 * offered for a tracker that HERMES only reads (product R7). [title] names what the rows are of; [offers] are the values
 * suggested for what they lack, by work item and criterion (machine-learning R29).
 */
private fun FlowContent.rowsTable(rows: List<TriageRow>, title: String, query: TriageQuery, offers: Map<Pair<String, Criterion>, Offer>, titles: Map<ItemRef, SameTitle>, links: ConfirmedLinks?) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(TriageRow) -> Unit) = Column(message("categorise.column.$name"), kind, rank, cell = cell)
    val writes = rows.any { it.of.of.tracker.writes }
    val columns = listOfNotNull(
        column("item", Kind.MAIN) { (one, row) ->
            span(MONO) { linked("${one.of.ref(row.item.number)}", row.item.webUrl) }
            +" ${row.item.title}"
            titles[one.of.ref(row.item.number)]?.let { sameTitle(one.of.ref(row.item.number), it, links, FROM_TRIAGE, query.query) }
        },
        Column<TriageRow>(message("backlog.column.tracker"), Kind.KEY, 3, said = true) { (one) -> span(MONO) { +one.of.name.orEmpty() } }.takeIf { rows.any { it.of.of.name != null } },
        column("author", Kind.TEXT, 4) { (_, row) -> +(row.item.author ?: message("categorise.unknownAuthor")) },
        column("created", Kind.DATE, 4) { (_, row) -> row.item.createdAt?.take(10)?.let { span(MONO) { +it } } },
        column("score", Kind.STATE, 2) { (one, row) -> chip("${row.score}/${one.criteria.size}", "short".takeIf { row.score < one.criteria.size }) },
        column(if (writes) "fix" else "missing", Kind.CONTROLS) { (one, row) ->
            val offered = one.criteria.indices.map { rank -> if (one.of.tracker.writes) one.view.choices[rank] - row.values[rank].toSet() else emptyList() }
            // Two trackers have the same numbers, and a browser sends a list with the first form of the identifier it names (product R4).
            val formId = "fix-${one.of.value(row.item.number)}"
            val ref = "${one.of.ref(row.item.number)}"
            div("controls") {
                one.criteria.forEachIndexed { rank, criterion ->
                    span("control") {
                        span("control-name") { +criterion.name }
                        cell(row, rank, criterion, offered[rank], offers[one.of.value(row.item.number) to criterion], one.dots, formId, ref)
                    }
                }
                if (offered.any { it.isNotEmpty() }) {
                    form(action = "${one.of.at("/categorisation")}/${row.item.number}", method = FormMethod.post) {
                        id = formId
                        hiddenInput(name = "back") { value = query.query }
                        button(type = ButtonType.submit) {
                            attributes["aria-label"] = message("categorise.saveLabel", ref)
                            +message("edit.save")
                        }
                    }
                }
            }
        },
    )
    dataTable(columns, rows, caption = message("categorise.caption", title), id = "to-categorise".takeIf { writes })
}

/** What a row has for one criterion, the value suggested for what it lacks, and the list of the values it could get, sent with the form [formId]; [ref] names the work item. */
private fun FlowContent.cell(row: Categorised, rank: Int, criterion: Criterion, offered: List<String>, offer: Offer?, dots: ThemeDots?, formId: String, ref: String) {
    val values = row.values[rank]
    // What the row has, each value in a chip; what it lacks stands out in an outlined one (application-theme R8).
    span("chips") {
        if (values.isEmpty()) chip(message("categorise.missing"), "short")
        for (value in values) {
            labelChip(value, dots?.prefix, dots?.ofLabel(value))
            if (value in row.imprecise) chip(message("categorise.toSpecify"), "short")
        }
    }
    if (offer != null) suggested(offer, formId)
    if (offered.isEmpty()) return
    +" "
    select {
        name = "label"
        attributes["form"] = formId
        attributes["aria-label"] = message("categorise.choiceLabel", criterion.name, ref)
        option {
            value = ""
            +message(if (criterion.exclusive) "categorise.keep" else "categorise.addNone")
        }
        for (label in offered) option { +label }
    }
}
