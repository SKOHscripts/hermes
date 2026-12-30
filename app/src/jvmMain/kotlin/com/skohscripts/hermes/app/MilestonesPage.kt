package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.ThroughputBasis
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.ReleaseFigure
import com.skohscripts.hermes.core.learning.figuresOf
import com.skohscripts.hermes.core.learning.riskOf
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.reports.plainText
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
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
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.classes
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.id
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
 * What the page shows of the tracker [of] (product R43): its [releases], forecast from its own work items, pace and history, and what was
 * read of that [history], `null` when it has none (storage R26); with what the page [learned] of the past, `null` on a shared page, and the
 * [corrected] dates of its releases, by their titles (machine-learning R64).
 */
private class TrackerReleases(
    val of: Reached, val refreshedAt: String?, val releases: Releases, val history: String?, val learned: Learned?, val corrected: Map<String, CorrectedDates>,
)

/** A row of the table: a release [of] its tracker. */
private data class ReleaseRow(val of: TrackerReleases, val row: Readiness)

/** What the page shows of the tracker [of] on [today] to a [viewer]; the reading of its history [stands] there, said in full to who may refresh (storage R26). */
private suspend fun trackerReleases(of: Reached, store: LocalStore, today: LocalDate, stands: Standing?, viewer: Viewer?): TrackerReleases {
    val delivery = of.profile.deliveryTracker
    val (cached, refreshedAt) = withContext(Dispatchers.IO) { (store.workItemsOf(of) to store.milestones(delivery.apiUrl, delivery.project)) to store.refreshTime(delivery) }
    val (durations, historyReadAt, cut) = withContext(Dispatchers.IO) { Triple(store.stateDurations(delivery.apiUrl, delivery.project), store.historyReadAt(delivery.apiUrl, delivery.project), store.cutReading(delivery)) }
    val learned = learned(of.record, viewer)
    val (releases, corrected) = withContext(Dispatchers.Default) {
        val releases = releases(of.profile, cached.first, cached.second, today, durations, historyRead = historyReadAt != null)
        releases to releases.rows.mapNotNull { row -> learned?.corrected(releases, row)?.let { row.release to it } }.toMap()
    }
    // What the page says of the history of the tracker, when the tracker has one (storage R26).
    val history = if (Capability.HISTORY in of.tracker.capabilities) historySentence(historyReadAt, cut, stands, viewer?.mayRefresh != false, java.time.LocalDate.parse("$today")) else null
    return TrackerReleases(of, refreshedAt, releases, history, learned, corrected)
}

/** [path] with the names of the trackers [kept] by the filter of its page, none when it keeps them all (product R43). */
internal fun keeping(kept: List<String>, path: String = "/milestones"): String = if (kept.isEmpty()) path else "$path?${kept.map { "tracker" to it }.formUrlEncode()}"

/**
 * The page of the milestones (backlog R15 to R17, forecast R16): the readiness of each release on [today], and the
 * forms that create and change a milestone, for the [trackers] whose parts hold it (product R43, R48), the names of the
 * others being [notHere]; [history] says how far the reading of a history is.
 */
internal fun Application.milestonesPage(
    trackers: List<Reached>,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    notHere: List<String> = emptyList(),
    history: HistoryReading? = null,
    insights: Insights? = null,
    today: () -> String = { java.time.LocalDate.now().toString() },
) {
    val covered = trackers.filter { Part.RELEASES in it.profile.deliveryTracker.parts }
    val names = covered.mapNotNull { it.name }
    releasePages(trackers, covered, store, notice, insights, today)
    routing {
        get("/milestones") {
            val kept = call.keptTrackers(names)
            val day = LocalDate.parse(today())
            val shown = covered.filter { it.keptBy(kept) }.map { trackerReleases(it, store, day, history?.of(it), call.viewer) }
            val said = notice.take()
            val rows = shown.map { it.of.name }.toSet()
            val book = withContext(Dispatchers.IO) { store.keptReleases(trackers) }
            val lines = withContext(Dispatchers.IO) { book?.counts.orEmpty().filter { one -> one.parts.any { it.source?.name in rows } }.map { book!!.line(it, day) } }
            val dated = if (lines.isEmpty()) emptyList() else store.datedReleases(trackers, withContext(Dispatchers.IO) { trackers.associateWith { store.workItemsOf(it) } }, lines, day, call.viewer)
            val block = insights.block(call, store) { insight -> insight.ofReleases && insight.trackers.any { it in rows } }
            call.respondHtml {
                pageHead(message("milestones.pageTitle"))
                page("/milestones", call.viewer, WIDE) {
                    pageTitle(message("milestones.heading"), line = { projectLines(shown, { it.of }) { refreshed(it.refreshedAt) } }) {
                        refreshButton("/milestones", kept)
                        if (shown.any { it.history != null }) historyButton(kept)
                    }
                    notInThisPage(notHere)
                    lastNotice(said, call.viewer)
                    if (shown.isEmpty()) return@page
                    filledForm(shown, kept, call.request.queryParameters)
                    trackerForm("/milestones", names, kept)
                    block?.invoke(this)
                    toClose(shown, call.viewer)
                    if (shown.all { it.releases.rows.isEmpty() }) {
                        for (one in shown) one.history?.let { p(SECONDARY) { +one.of.said(it) } }
                        empty(message(if (shown.any { it.refreshedAt == null }) "milestones.empty" else "milestones.none"), id = "releases")
                        for (one in shown) if (one.releases.throughput.basis != ThroughputBasis.NONE) p(SECONDARY) { +one.of.said(throughputText(one.releases.throughput)) }
                    } else {
                        if (dated.isNotEmpty()) productReleaseTable(dated)
                        figures(shown)
                        releaseTable(shown, kept, book?.joined.orEmpty())
                        for (one in shown) if (one.releases.rows.isNotEmpty()) origins(one)
                        for (one in shown) if (one.releases.rows.isNotEmpty()) roadmap(one.releases, one.corrected, one.of)
                    }
                    for (one in shown) if (one.of.tracker.writes) {
                        fold("new-milestone", message("milestones.new"), message("milestones.new.holds"), tracker = one.of.name) { milestoneForm(keeping(kept, one.of.at("/milestones")), null, one.of.tracker) }
                    }
                }
            }
        }
        for (one in covered) writeRoutes(one, names, store, notice, err)
    }
}

/** What [write] makes of a milestone of this tracker, which is then read again; or what it would have made of it while the dry run is on, with the sentence that says so (dry-run R13). */
internal suspend fun Reached.writeMilestone(store: LocalStore, write: suspend DeliveryTracker.() -> Milestone): Pair<Milestone, String?> {
    val planning = dryRun.planning(tracker)
    val saved = (planning ?: tracker).write()
    if (planning == null) refreshCache(tracker, store, profile.deliveryTracker, tracking(), record, moved)
    return saved to planning?.projectNotice()
}

/** The names of the trackers that the filter of this call keeps, among the [names] of its page (product R43). */
internal fun ApplicationCall.keptTrackers(names: List<String>): List<String> = keptTrackers(request.queryParameters.getAll("tracker").orEmpty(), names)

/**
 * The creation and the change of a milestone of the tracker [of] (backlog R16, R17), which alone is written to and read
 * again (product R4), or what they would have written while its dry run is on (dry-run R13); [names] are those of the
 * filter of the page, which the answer returns to.
 */
private fun Route.writeRoutes(of: Reached, names: List<String>, store: LocalStore, notice: Notice, err: (String) -> Unit) {
    val delivery = of.profile.deliveryTracker

    /** What the closing of the release [title] leaves open, with its list where the viewer of [call] can have it (backlog R17). */
    suspend fun stillOpen(call: ApplicationCall, title: String): Advice? {
        val count = withContext(Dispatchers.IO) { store.workItemsOf(of) }.count { it.state == WorkItemState.OPEN && it.milestone == title }
        if (count == 0) return null
        val list = address(BacklogFilter(state = WorkItemState.OPEN, milestone = title, trackers = listOfNotNull(of.name)))
            .takeIf { Part.BACKLOG in of.profile.deliveryTracker.parts && call.viewer?.mayRead("/work-items") != false }
        return Advice(message("milestones.stillOpen", count), list, link = message("milestones.stillOpen.list"))
    }

    /**
     * Sends what [write] makes of the checked [form], then refreshes the cache: the work items carry the title and
     * the due date of their milestone (backlog R16, R17). The notice of [done] takes the title the tracker answers.
     */
    suspend fun save(call: ApplicationCall, form: Parameters, done: String, write: suspend DeliveryTracker.(MilestoneChange) -> Milestone) {
        val dates = listOf(form["startDate"], form["dueDate"]).map { it.orEmpty().trim() }
        if (dates.any { it.isNotEmpty() && !DATE.matches(it) }) {
            notice.set(of.said(message("milestones.badDate")), failed = true)
        } else {
            try {
                val (saved, held) = of.writeMilestone(store) { write(MilestoneChange(form["title"].orEmpty().trim(), dates[0], dates[1], form["description"].orEmpty())) }
                val left = if (held == null && asksOpen(form["state"]) == false) stillOpen(call, saved.title) else null
                notice.set(Said(of.said(held ?: message(done, saved.title)), failed = false, listOfNotNull(left)))
            } catch (e: TrackerException) {
                val failed = of.said(message("milestones.failed", e.message.orEmpty()))
                err("milestones: $failed")
                notice.set(failed, failed = true)
            }
        }
        call.seeOther(if (call.request.queryParameters["from"] == FROM_INSIGHTS) INSIGHTS_PAGE else keeping(call.keptTrackers(names)))
    }

    post(of.at("/milestones")) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val form = call.receiveParameters()
        if (form["title"].isNullOrBlank()) {
            notice.set(of.said(message("milestones.noTitle")), failed = true)
            return@post call.seeOther(keeping(call.keptTrackers(names)))
        }
        save(call, form, "milestones.created") { createMilestone(it) }
    }
    post("${of.at("/milestones")}/{id}") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val id = call.parameters["id"]?.toLongOrNull()
        val known = withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) }.any { it.id == id }
        if (id == null || !known) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        // A blank title keeps the old one; the dates and the description are always sent, empty clearing them (BKL-32).
        save(call, form, "milestones.changed") { updateMilestone(id, it.copy(title = it.title?.ifEmpty { null }, open = asksOpen(form["state"]))) }
    }
}

/** The figures of the page (backlog R15) and, under them, what the corrected dates rest on (machine-learning R64): a card for one tracker, a folded panel with a block for each of several (product R43). */
private fun FlowContent.figures(shown: List<TrackerReleases>) {
    fun FlowContent.corrected(one: TrackerReleases) = one.learned?.sentence(one.correction, one.releases.rows.any { it.forecastP50 != null }, saidOfOwn = one.history != null)?.let { p(SECONDARY) { +one.of.said(it) } }
    shown.singleOrNull()?.let { one ->
        section("card") {
            attributes["aria-label"] = message("figures.label")
            figures(one.releases, one.history)
        }
        corrected(one)
        return
    }
    fold("figures", message("figures.label"), message("milestones.figures.holds")) {
        for (one in shown) {
            trackerHeading(one.of.name)
            figures(one.releases, one.history)
            corrected(one)
        }
    }
}

/**
 * The figures of a tracker (backlog R15): the team throughput, the effort that remains in the releases, the open
 * milestones and those with a due date; under them, what the dates of the table rest on (forecast R16, R32) and what
 * was read of the [history] of the tracker (storage R26).
 */
private fun FlowContent.figures(releases: Releases, history: String?) {
    val throughput = releases.throughput
    val open = releases.rows.filter { it.milestone?.open == true }
    dl("figures") {
        val basis = throughput.basis.name.lowercase()
        // Two decimals under one item a week, where one would hide a slow team behind "0.0".
        val perWeek = if (throughput.basis == ThroughputBasis.NONE) NO_VALUE else decimal(throughput.perWeek, if (throughput.perWeek < 1) 2 else 1)
        figure(
            message("milestones.figure.throughput.$basis", "${throughput.weeks}"), perWeek,
            // A pace that the last weeks do not confirm, or that nothing gives, is to watch.
            note = if (throughput.basis == ThroughputBasis.RECENT) null else message("milestones.figure.throughput.$basis.note", "${throughput.weeks}"), tone = "watch",
        )
        figure(message("milestones.figure.effort"), "≈ " + decimal(releases.rows.sumOf { it.remainingEffort }))
        figure(message("milestones.figure.open", open.size), "${open.size}")
        figure(message("milestones.figure.dated"), "${open.count { it.dueDate != null }}")
    }
    div("method $SECONDARY") {
        history?.let { p { +it } }
        // What the cautious dates rest on (forecast R4, R6) is said as soon as one is shown.
        methodLines(releases, releases.rows.any { it.forecastP85 != null })
        if (releases.rows.any { it.projectedEnd != null }) exampleDaysOff(releases.exampleDays)
    }
}

/** The correction of the dates that the table gives of a tracker; one release may count one past release less than another, itself: it is that of the first one. */
private val TrackerReleases.correction get() = corrected.values.firstOrNull()?.correction

/** Where the dates that the table gives of the tracker of [shown] come from (machine-learning R66). */
private fun FlowContent.origins(shown: TrackerReleases) {
    val learned = shown.learned ?: return
    val figures = shown.releases.rows.flatMap { figuresOf(it, shown.corrected[it.release]) }.toSet() - setOf(ReleaseFigure.CHANCE, ReleaseFigure.CORRECTED_CHANCE)
    if (figures.isEmpty()) fold("origin", message("origin.heading"), message("origin.holds"), tracker = shown.of.name) { p { +message("origin.none") } }
    else originPanel(shown.releases, learned, figures.sorted(), shown.correction, tracker = shown.of.name)
}

/** The releases of the trackers [shown] in one table (backlog R15, product R43); a form returns to the trackers [kept], and one that product releases have [joined], by its tracker and its title, names them. */
private fun FlowContent.releaseTable(shown: List<TrackerReleases>, kept: List<String>, joined: Map<Pair<String?, String>, List<ProductRelease>>) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(ReleaseRow) -> Unit) = Column(message(name), kind, rank, cell = cell)
    // Eight columns (backlog R15): what a milestone is, how it stands, then its dates; a state, a start date and what
    // is done have no column, each stands with the value it goes with.
    val columns = listOfNotNull(
        column("milestones.title", Kind.MAIN) { (one, row) ->
            // The row counts what is done with what remains: its link lists every state (backlog R2).
            span(MONO) { releaseName(row.release, one.of) }
            row.milestone?.description?.let(::plainText)?.takeIf { it.isNotEmpty() }?.let { under { +it } }
            joined[one.of.name to row.release]?.let { also ->
                under {
                    +"${message("productRelease.in")} "
                    releaseLinks(also)
                }
            }
        },
        Column<ReleaseRow>(message("backlog.column.tracker"), Kind.KEY, 5) { (one) -> span(MONO) { +one.of.name.orEmpty() } }.takeIf { shown.any { it.of.name != null } },
        column("readiness.risk", Kind.TEXT, 2) { (one, row) ->
            if (row.milestone?.open == false) {
                chip(message("state.closed"), "done")
                +" "
            }
            risk(row, one.corrected[row.release], one.releases.overlaps[row.release])
        },
        column("readiness.progress", Kind.PROGRESS) { (one, row) ->
            bar(
                row.progressPercent, message("readiness.percent", "${row.progressPercent}"), message("readiness.progress"),
                note = message("readiness.doneUnder", "${row.done}", "${row.total}"), state = barState(riskOf(row, one.corrected[row.release])),
            )
        },
        // Rank 4, not 3: with it the seven columns of a card of 58rem need more than the card has, in French.
        column("readiness.remaining", Kind.KEY, 4) { (_, row) -> +remainingText(row) },
        column("milestones.dueDate", Kind.DATE, 3) { (_, row) ->
            val due = dueText(row)
            val start = row.milestone?.startDate?.takeIf { it.isNotEmpty() }?.let { message("readiness.from", it) }
            dated(due)
            if (start != null) if (due.isEmpty()) span(SECONDARY) { dated(start) } else under { dated(start) }
        },
        column("readiness.projectedEnd", Kind.DATE, 2) { (one, row) -> dated(projectedWithMargin(row, one.releases.today)) },
        column("readiness.cautiousDate", Kind.DATE, 4) { (one, row) ->
            dated(cautiousText(row))
            one.corrected[row.release]?.let { under { dated(message("corrected.under", correctedDate(it.p85))) } }
        },
        column("milestones.edit", Kind.ACTIONS) { (one, row) ->
            row.milestone?.takeIf { one.of.tracker.writes }?.let { milestone ->
                // Two trackers may have a milestone of that title: who does not see the row hears which one this is.
                val name = one.of.named(milestone.title)
                // The form of a row is a menu (application-theme R13): open, it changes neither the height of the row nor the width of the page.
                menu({ +message("milestones.edit") }, label = message("milestones.editOne", name), atEnd = true) {
                    milestoneForm(keeping(kept, "${one.of.at("/milestones")}/${milestone.id}"), milestone, one.of.tracker)
                }
            }
        }.takeIf { shown.any { it.of.tracker.writes } },
    )
    val rows = shown.flatMap { one -> one.releases.rows.map { ReleaseRow(one, it) } }.sortedWith(compareBy(RELEASE_ORDER) { it.row })
    releasesTable(columns, rows, message("milestones.caption", shown.joinToString(", ") { it.of.name ?: it.of.profile.deliveryTracker.project }), "releases", "milestones.finished") { (_, row) ->
        row.remaining == 0 && row.milestone?.open != true
    }
}

/** The most releases to close that the page names at once (machine-learning R54). */
private const val TO_CLOSE = 5

/** The releases still open whose work items are all closed, each with the button that opens its form, "close" chosen (machine-learning R54); nothing for a [viewer] who may not send it. */
private fun FlowContent.toClose(shown: List<TrackerReleases>, viewer: Viewer?) {
    if (viewer != null && Permission.PROJECT_MANAGE !in viewer.permissions) return
    val done = shown.filter { it.of.tracker.writes }.flatMap { one -> one.releases.rows.filter { it.toClose }.map { one.of to it.milestone!! } }
    if (done.isEmpty()) return
    p("actions") {
        id = "to-close"
        span { +message("milestones.toClose", done.size) }
        for ((of, milestone) in done.take(TO_CLOSE)) {
            // Two trackers may have a milestone of that number: the page it opens keeps this one alone.
            val page = keeping(listOfNotNull(of.name))
            a(href = "$page${if ('?' in page) "&" else "?"}edit=${milestone.id}&fill-state=close#filled", classes = LINK_BUTTON) { +message("milestones.closeOne", of.named(milestone.title)) }
        }
    }
}

/** The due date that an insight filled in the form of a release (insights § Interfaces), `null` for none or for what is no day. */
internal fun Parameters.filledDue(): String? = this["fill-dueDate"]?.takeIf { this["from"] == FROM_INSIGHTS && DATE.matches(it) }

/** The form of the release that the address [asked] by its number, with what its link fills in: the due date of an insight (insights R10), or its closing (machine-learning R54). Nothing without both. */
private fun FlowContent.filledForm(shown: List<TrackerReleases>, kept: List<String>, asked: Parameters) {
    val due = asked.filledDue()
    val closing = asked["fill-state"] == "close"
    if (due == null && !closing) return
    val (one, milestone) = shown.filter { it.of.tracker.writes }.firstNotNullOfOrNull { one -> one.releases.rows.firstNotNullOfOrNull { row -> row.milestone?.takeIf { "${it.id}" == asked["edit"] } }?.let { one to it } } ?: return
    section("card") {
        id = "filled"
        h2 { +message("milestones.editOne", one.of.named(milestone.title)) }
        note {
            +message("insights.filled")
            if (due != null) {
                +" "
                a(href = INSIGHTS_PAGE) { +message("insights.back") }
            }
        }
        val action = "${one.of.at("/milestones")}/${milestone.id}"
        if (due != null) milestoneForm(action.fromInsights(), milestone.copy(dueDate = due), one.of.tracker)
        else milestoneForm(keeping(kept, action), milestone, one.of.tracker, closing = true)
    }
}

/** The form of a creation, or of the change of [milestone], with its [closing] chosen when it is open. */
private fun FlowContent.milestoneForm(action: String, milestone: Milestone?, tracker: DeliveryTracker, closing: Boolean = false) = form(action = action, method = FormMethod.post) {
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
    if (Capability.START_DATES in tracker.capabilities) field("startDate", InputType.date, milestone?.startDate)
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
                        if (closing && milestone.open) selected = true
                        +message("milestones.$event")
                    }
                }
            }
        }
    }
    p { button(type = ButtonType.submit) { +message(if (milestone == null) "milestones.create" else "edit.save") } }
}
