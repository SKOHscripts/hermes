package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.CriteriaTracker
import com.skohscripts.hermes.core.product.CriterionTable
import com.skohscripts.hermes.core.product.People
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.WeightTotals
import com.skohscripts.hermes.core.product.criterionShares
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.product.planKey
import com.skohscripts.hermes.core.product.weightTotals
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.planStep
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.forecast.DeliveryTime
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.deliveryTime
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.workflowState
import com.skohscripts.hermes.core.profile.ExampleWord
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.core.report.Better
import com.skohscripts.hermes.core.report.CLOSED_GROUP
import com.skohscripts.hermes.core.report.Indicator
import com.skohscripts.hermes.core.report.KnownFrom
import com.skohscripts.hermes.core.report.PeriodStats
import com.skohscripts.hermes.core.report.REPORT_DAYS
import com.skohscripts.hermes.core.report.REPORT_DAYS_RANGE
import com.skohscripts.hermes.core.report.ReportWindow
import com.skohscripts.hermes.core.report.Share
import com.skohscripts.hermes.core.report.Slice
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
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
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
    /** The releases that are neither done nor empty (weekly-report R10), with the corrected dates of their page, `null` without (machine-learning R64). */
    val ongoing: List<Pair<Readiness, CorrectedDates?>>,
)

/**
 * The report on [today] for the period the address asks (weekly-report R1): a free range from [since], capped at
 * today, when that day reads; else a sliding window of [days], 7 by default, from 1 to 3650. Its releases have the corrected dates
 * of what HERMES [learned] of the past, `null` on a shared view, which count their age from the entry days once the [historyRead].
 */
internal fun report(
    profile: Profile, items: List<WorkItem>, milestones: List<Milestone>, durations: List<StateDuration>, today: LocalDate, days: String?, since: String?, until: String?, known: KnownFrom = KnownFrom(),
    historyRead: Boolean = false, learned: Learned? = null,
): Report {
    val window = window(items, today, days, since, until, listOf(known))
    val free = since?.let { runCatching { LocalDate.parse(it) }.getOrNull() } != null
    val states = profile.dependencies?.workflowStates.orEmpty()
    val releases = releases(profile, items, milestones, today, durations, historyRead)
    return Report(
        profile, today, slidingDays(days).takeUnless { free }, window, reportPeriodStats(items, window, states), deliveryTime(flowItems(items, states)),
        profile.weeklyReport?.flagLabel?.let { flaggedItems(items, it) }, releases,
        releases.rows.filter { it.risk != Risk.DONE && it.risk != Risk.EMPTY }.map { it to learned?.corrected(releases, it) },
    )
}

/** The group of the open work items in the blocked state, in the distribution by queue of a product (product R46). */
private const val WAITING_GROUP = "waiting"

/**
 * What the report of several [trackers] says besides (product R46): each tracker read by itself in [parts], at the same place,
 * the number of each work item of the whole report being a [planKey] of that place; [stateOf] and [releaseOf] name the groups.
 */
private class ProductReport(
    val trackers: List<Reached>,
    val parts: List<Report>,
    val report: Report,
    val stateOf: (WorkItem) -> String?,
    val releaseOf: (WorkItem) -> String?,
    val assigneesOf: (WorkItem) -> List<String?>,
    val criteria: List<CriterionTable>,
    val weights: WeightTotals,
)

/** The report of the product over the trackers [read], whose items and times are those of each (product R46), the product releases that have a milestone being [joined] by its tracker and its title, and the accounts being those of [people]. */
private fun productReport(read: List<TrackerReport>, days: String?, since: String?, until: String?, joined: Map<Pair<String?, String>, List<ProductRelease>>, people: People): ProductReport {
    val trackers = read.map { it.of }
    val parts = read.map { it.report }
    val items = read.flatMapIndexed { place, one -> one.items.map { it.copy(number = planKey(place, it.number)) } }
    // The state of an open work item is its queue, the only scale that two trackers share (product R14).
    val queues = read.flatMapIndexed { place, one ->
        val profile = one.of.profile
        val dependencies = profile.dependencies ?: DependencySettings()
        val settings = profile.workQueues ?: WorkQueueSettings()
        val rules = queueRules(dependencies, settings)
        planItems(one.items.filter { it.state == WorkItemState.OPEN }, dependencies, settings, profile.deliveryTracker.workItemLink, profile.requestLink)
            .map { planKey(place, it.id) to (planStep(it, rules)?.name ?: WAITING_GROUP) }
    }.toMap()
    val stateOf: (WorkItem) -> String? = { queues[it.number] }
    // Two releases of one title are two until a person joins them (product R29); then they have one name.
    val releaseOf: (WorkItem) -> String? = { item -> item.milestone?.let { title -> trackers[placeOf(item.number)].let { joined[it.name to title]?.first()?.name ?: it.named(title) } } }
    fun account(of: Reached, username: String) = Account(of.profile.deliveryTracker.apiUrl, username)
    val accounts = read.flatMap { one -> one.items.flatMap { it.assignees }.distinct().sorted().map { account(one.of, it) } }.distinct()
    val written = people.written(accounts) { it.places(trackers) }
    // A work item assigned to two accounts of one person counts once for them (product R75).
    val assigneesOf: (WorkItem) -> List<String?> = { item -> item.assignees.map { written.getValue(account(trackers[placeOf(item.number)], it)) }.distinct().ifEmpty { listOf(null) } }
    val first = parts.first()
    val window = window(items, first.today, days, since, until, parts.map { it.window.known.single() })
    val delivery = deliveryTime(read.flatMap { flowItems(it.items, it.of.profile.dependencies?.workflowStates.orEmpty()) })
    val report = Report(
        first.profile, first.today, first.days, window, reportPeriodStats(items, window, emptyList(), stateOf, releaseOf, assigneesOf), delivery,
        first.profile.weeklyReport?.flagLabel?.let { flaggedItems(items, it) }, first.releases, first.ongoing,
    )
    val criteria = criterionShares(
        read.map { one ->
            val active = (one.report.window.created + one.report.window.closed).distinctBy { it.number }
            CriteriaTracker(one.of.profile.categorisation?.criteria().orEmpty(), one.of.profile.equivalents, active)
        },
    )
    return ProductReport(trackers, parts, report, stateOf, releaseOf, assigneesOf, criteria, weightTotals(trackers.map { it.profile.weightUnit }, parts.map { it.window.closed }))
}

/** The period that the address asks (weekly-report R1). */
private fun window(items: List<WorkItem>, today: LocalDate, days: String?, since: String?, until: String?, known: List<KnownFrom>): ReportWindow {
    fun date(text: String?) = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val from = date(since)?.let { minOf(it, today) }
    return if (from == null) reportWindow(items, today, slidingDays(days), known = known) else reportWindow(items, today, since = from, until = minOf(date(until) ?: today, today), known = known)
}

/** From which day the entry days of the project of [profile] are known (weekly-report R12): the one after its first refresh, unless the history of the tracker settled them (storage R24). */
private fun LocalStore.knownFrom(profile: Profile): KnownFrom {
    val delivery = profile.deliveryTracker
    val next = firstReadOn(delivery.apiUrl, delivery.project)?.plus(DatePeriod(days = 1))
    val read = historyReadAt(delivery.apiUrl, delivery.project) != null
    // Without dependencies nothing is ever blocked (storage R19).
    return KnownFrom(next.takeUnless { profile.dependencies == null || read && profile.hasBlockedLabel }, next.takeUnless { read })
}

/** Whether the history of the tracker settles the blocked days (storage R24). */
private val Profile.hasBlockedLabel get() = !dependencies?.blockedLabel.isNullOrEmpty()

/** Why "–" stands for figures of the [report] of a tracker or of the period before, and from which day they are right (weekly-report R12); `null` when none is missing. */
private fun notKnown(report: Report, of: Reached): String? {
    val known = report.window.known.single()
    val before = report.stats.previousSince
    val (blockages, entries) = !known.blockages(before) to !known.entries(before)
    val next = (if (blockages) known.blocked else known.release.takeIf { entries }) ?: return null
    val history = Capability.HISTORY in of.tracker.capabilities
    // The history settles the releases, and the blocked days by a label only (storage R24).
    val all = history && (!blockages || of.profile.hasBlockedLabel)
    val figures = message(if (!entries) "report.notKnown.blockages" else if (!blockages) "report.notKnown.entries" else "report.notKnown.both")
    return message(
        "report.notKnown", of.name ?: message("report.notKnown.project"), "${next.minus(DatePeriod(days = 1))}", figures, "$next", if (all) message("report.notKnown.history") else "",
    ) + if (history && !all && entries) " " + message("report.notKnown.entriesAlone") else ""
}

private fun slidingDays(days: String?) = (days?.toIntOrNull() ?: REPORT_DAYS).coerceIn(REPORT_DAYS_RANGE)

/** The report of the tracker [of], as its block of the page shows it (weekly-report R11). */
private class TrackerReport(val of: Reached, val refreshedAt: String?, val items: List<WorkItem>, val report: Report)

/**
 * The page of the weekly report (weekly-report R1 to R11) of the [trackers] whose parts hold it (product R43, R48), the
 * names of the others being [notHere]: the block of one, or the report of the product over several (product R46). Computed from the cache at each display, it writes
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
                    Triple(store.workItemsOf(of), store.milestones(delivery.apiUrl, delivery.project), store.refreshTime(delivery))
                }
                val (durations, known, historyReadAt) = withContext(Dispatchers.IO) { Triple(store.stateDurations(delivery.apiUrl, delivery.project), store.knownFrom(of.profile), store.historyReadAt(delivery.apiUrl, delivery.project)) }
                val learned = learned(of.record, call.viewer)
                // The forecast of the releases is computed off the request thread (forecast § Non-functional requirements).
                TrackerReport(of, refreshedAt, items, withContext(Dispatchers.Default) { report(of.profile, items, milestones, durations, day, query["days"], query["since"], query["until"], known, historyReadAt != null, learned) })
            }
            // Figures that are all 0 would read as a quiet week: a tracker never read is in no total (product R46).
            val several = shown.size > 1
            val read = shown.filter { it.refreshedAt != null }
            val book = if (several) withContext(Dispatchers.IO) { store.keptReleases(trackers) } else null
            val joined = book?.joined
            // A shared view does not say who is behind an account (product R75).
            val people = People(if (several && call.viewer?.shared != true) withContext(Dispatchers.IO) { store.answersOnPeople(trackers) } else emptyList())
            val product = if (several && read.isNotEmpty()) withContext(Dispatchers.Default) { productReport(read, query["days"], query["since"], query["until"], joined.orEmpty(), people) } else null
            val old = if (several) withContext(Dispatchers.IO) { store.oldReadings(shown.map { it.of }) } else emptyList()
            val named = shown.map { it.of.name }.toSet()
            val cached = if (product == null) emptyMap() else withContext(Dispatchers.IO) { store.itemsOf(trackers) }
            val waits = if (product == null) emptyList() else withContext(Dispatchers.IO) { waitingRows(trackers, cached, store, today()) }
            // The product releases still at work with a part in a tracker of the page (product R46).
            val lines = if (product == null) emptyList() else withContext(Dispatchers.IO) { book?.counts.orEmpty().filter { one -> one.open > 0 && one.parts.any { it.source?.name in named } }.map { book!!.line(it, day) } }
            val dated = store.datedReleases(trackers, cached, lines, day, call.viewer, waits)
            // From the evening before: what moved on the first day of the period is of the period.
            val moved = shown.firstOrNull()?.report?.window?.let { period -> whatMoved(shown.map { it.of }, call.viewer, period.since.minus(DatePeriod(days = 1)), period.until) }
            // The period and the trackers stay in the address of each "Remove" (insights R3).
            val removed = query.getAll("remove").orEmpty()
            val asked = listOf("days", "since", "until").mapNotNull { key -> query[key]?.let { key to it } }
            val proposals = insights.proposals(call, store, removed, { insight -> insight.trackers.any { it in named } }) { name ->
                "/report?" + (asked + kept.map { "tracker" to it } + (removed + name).map { "remove" to it }).formUrlEncode()
            }
            call.respondHtml {
                pageHead(message("report.pageTitle"))
                page("/report", call.viewer) {
                    pageTitle(message("report.heading"), line = { projectLines(shown, { it.of }) { refreshed(it.refreshedAt) } })
                    lastNotice(said)
                    notInThisPage(notHere)
                    for (line in old) p(SECONDARY) { +line }
                    if (several) for (one in shown - read.toSet()) p(SECONDARY) { +message("report.product.neverRead", one.of.name.orEmpty()) }
                    // The period is one for all: the address says it, whichever the tracker.
                    shown.firstOrNull()?.let { periodForms(it.report, kept.map { name -> "tracker" to name } + removed.map { name -> "remove" to name }) }
                    trackerForm("/report", names, kept, asked + removed.map { "remove" to it })
                    proposals?.invoke(this)
                    moved?.let { movedCard(it) }
                    product?.let { all ->
                        report(all.report, all.trackers.first(), all)
                        waitingTable(waits.filter { it.wait.tracker in named }, shown.map { it.of }.let { of -> of - listed(of).toSet() }.mapNotNull { it.name })
                        if (dated.isNotEmpty()) productReleaseTable(dated)
                        releases(null, all.parts.flatMapIndexed { place, part -> part.ongoing.map { (row, corrected) -> Triple(all.trackers[place], row, corrected) } }, all.report.today, all.parts.first().releases.exampleDays)
                    }
                    for (one in shown.takeUnless { several }.orEmpty()) {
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
    span(MONO) { linked("${of.ref(numberOf(item.number))}", item.webUrl.ifEmpty { null }) }
    +" ${item.title}"
}

/** A list of work items, [LISTED] at most, each followed by what [detail] says of it; "None." when empty (weekly-report R7, R8), and nothing when it is not [known] (R12). */
private fun FlowContent.itemList(name: String?, of: (WorkItem) -> Reached, heading: String, items: List<WorkItem>, known: Boolean = true, detail: (WorkItem) -> List<String?>) {
    blockHeading(name, message(heading, if (known) "${items.size}" else NO_VALUE))
    if (!known) return empty(message("report.notKnown.list"))
    if (items.isEmpty()) return empty(message("report.none"))
    ul {
        for (item in items.take(LISTED)) {
            li {
                item(item, of(item))
                for (said in detail(item).filterNotNull()) {
                    +" · "
                    dated(said)
                }
            }
        }
        if (items.size > LISTED) li { +message("report.others", items.size - LISTED) }
    }
}

/** What stands for a missing figure: a lead time that no work item gives is not one that HERMES does not know yet (weekly-report R3, R12). */
private fun missing(indicator: Indicator) = if (indicator.key == "lead") message("report.unknown") else NO_VALUE

private fun figure(indicator: Indicator, value: Double?): String = when {
    value == null -> missing(indicator)
    indicator.key == "lead" -> decimal(value)
    else -> "${value.toInt()}"
}

/** The change of an indicator: its direction, its signed difference, and whether that is better or worse (weekly-report R3). */
private fun change(indicator: Indicator): String {
    val delta = indicator.delta ?: return missing(indicator)
    if (delta == 0.0) return message("report.change.equal")
    val judged = when (indicator.better) {
        Better.NEUTRAL -> ""
        Better.UP -> message(if (delta > 0) "report.change.better" else "report.change.worse")
        Better.DOWN -> message(if (delta < 0) "report.change.better" else "report.change.worse")
    }
    return "${if (delta > 0) "↑ +" else "↓ "}${figure(indicator, delta)}$judged"
}

/** The part of each tracker beside a figure of the product (product R46). */
private fun FlowContent.parts(said: String?) {
    if (said != null) {
        +" "
        span(SECONDARY) { +said }
    }
}

private fun FlowContent.shares(label: String, name: String, shares: List<Share>, value: (String?) -> String, partsOf: (Int, Share) -> String? = { _, _ -> null }) = cardTable(label, captioned = false) {
    thead { tr { for (column in listOf(name, "report.count", "report.share")) th(ThScope.col) { +message(column) } } }
    tbody {
        shares.forEachIndexed { index, share ->
            tr {
                td { +value(share.value) }
                td {
                    +"${share.count}"
                    parts(partsOf(index, share))
                }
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

/**
 * The report of one tracker (weekly-report R3 to R10), under its name in a product of several (R11); or that of the [product]
 * (product R46), where each figure has the part of each tracker and [of] is not named.
 */
private fun FlowContent.report(report: Report, of: Reached, product: ProductReport? = null) {
    val tracker = of.name.takeIf { product == null }
    fun named(text: String) = if (product == null) of.named(text) else text
    fun at(item: WorkItem) = product?.trackers?.get(placeOf(item.number)) ?: of
    fun split(part: (Int) -> String?): String? = product?.let { all -> all.trackers.indices.mapNotNull { place -> part(place)?.let { "${all.trackers[place].name} $it" } }.joinToString(" · ").ifEmpty { null } }
    fun count(of: (Report) -> Int) = split { place -> "${of(product!!.parts[place])}" }
    fun ReportWindow.blockages() = if (true in blockagesKnown) "${newBlockages.size}" else NO_VALUE
    fun ReportWindow.entries() = if (true in entriesKnown) "${releaseEntries.size}" else NO_VALUE
    val toRaise = if (product == null) of.place("to-raise") else "to-raise"
    val window = report.window
    val stats = report.stats
    val states = report.profile.dependencies?.workflowStates.orEmpty()
    // The essentials of the period (weekly-report R7), with the period they are those of.
    section("card") {
        attributes["aria-label"] = named(message("figures.label"))
        dl("figures") {
            figure(message("report.figure.created"), "${window.created.size}", count { it.window.created.size })
            figure(message("report.figure.closed"), "${window.closed.size}", count { it.window.closed.size })
            figure(message("report.figure.blockages", window.newBlockages.size), window.blockages(), split { place -> product!!.parts[place].window.blockages() })
            figure(message("report.figure.entries", window.releaseEntries.size), window.entries(), split { place -> product!!.parts[place].window.entries() })
            val delivery = report.delivery
            val each = split { place -> product!!.parts[place].delivery.let { if (it.sampleSize > 0) decimal(it.days!!) else null } }
            if (delivery.sampleSize > 0) figure(message("report.figure.delivery"), decimal(delivery.days!!), listOfNotNull(message("report.figure.delivery.note", "${delivery.targetPercent}"), each).joinToString(" · "))
            report.flagged?.let { flagged -> figure(message("report.figure.toRaise"), "${flagged.size}", count { it.flagged?.size ?: 0 }, href = "#$toRaise") }
        }
        div("method") {
            p(SECONDARY) { +message("report.period", "${window.since}", "${window.until}", window.days) }
            val each = product?.let { it.parts.zip(it.trackers) } ?: listOf(report to of)
            for (said in each.mapNotNull { (one, tracker) -> notKnown(one, tracker) }) p(SECONDARY) { dated(said) }
        }
    }

    report.flagged?.let { flagged ->
        val heading = message("report.flagged", "${flagged.size}", report.profile.weeklyReport?.flagLabel.orEmpty())
        blockHeading(tracker, heading, toRaise)
        if (flagged.isEmpty()) {
            empty(message("report.none"))
        } else {
            cardTable(named(heading), captioned = false) {
                thead { tr { for (column in listOf("item", "state", "workflowState", "release", "updated")) th(ThScope.col) { +message("report.column.$column") } } }
                tbody {
                    for (item in flagged) {
                        tr {
                            td { item(item, at(item)) }
                            td { stateChip(item.state == WorkItemState.OPEN) }
                            td { workflowState(item.labels, if (product == null) states else at(item).profile.dependencies?.workflowStates.orEmpty())?.let { valueChip(it) } }
                            td { item.milestone?.let { span(MONO) { releaseName(it, at(item)) } } }
                            td { span(MONO) { +item.updatedAt.orEmpty().take(10) } }
                        }
                    }
                }
            }
        }
    }

    blockHeading(tracker, message("report.statistics"))
    fun <R> column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(R) -> Unit) = Column(message("report.column.$name"), kind, rank, cell = cell)
    // The change, with its words, needs what the indicator leaves of the row of a phone.
    fun value(name: String, of: (Indicator) -> Double?) = column<IndexedValue<Indicator>>(name, Kind.TEXT, 2) { (index, indicator) ->
        span(MONO) { +figure(indicator, of(indicator)) }
        // A tracker without lead time has no part in the median.
        parts(split { place -> product!!.parts[place].stats.indicators[index].let { part -> figure(part, of(part)).takeUnless { of(part) == null && part.key == "lead" } } })
    }
    dataTable(
        listOf(
            column("indicator", Kind.MAIN) { (_, indicator) -> +message("report.indicator.${indicator.key}") },
            value("value") { it.value }, value("previous") { it.previous },
            // A change for the worse is the one to look at (application-theme R8).
            column("change", Kind.TEXT) { (_, indicator) -> change(indicator).let { if (it.endsWith(message("report.change.worse"))) chip(it, "watch") else +it } },
        ),
        stats.indicators.withIndex(), caption = named(message("report.statistics.caption", "${stats.previousSince}", "${stats.previousUntil}")),
    )
    val lines = listOfNotNull(
        stats.leadTimeP85?.let { message("report.leadTime", stats.leadTimeCount, figure(stats.indicators.last(), stats.indicators.last().value), decimal(it)) },
        stats.newBlockageAverageAge?.let { message("report.blockageAge", decimal(it)) },
    )
    if (lines.isNotEmpty()) p { +lines.joinToString(" ") }

    product?.let { weights(it) }

    blockHeading(tracker, message("report.throughput"))
    // The parts of the trackers need the whole row of a phone.
    val parted = 2.takeIf { product != null }
    fun bars(name: String, of: (Slice) -> Int) = column<IndexedValue<Slice>>(name, Kind.PROGRESS, parted) { (index, slice) ->
        bar(100 * of(slice) / stats.slicePeak, "${of(slice)}", message("report.column.$name"))
        parts(split { place -> "${of(product!!.parts[place].stats.slices[index])}" })
    }
    dataTable(
        listOf(
            column("slice", Kind.MAIN) { (_, slice) ->
                // Each day stays on one line, which a name does not.
                span("$MONO day") { +"${slice.start}" }
                if (slice.end != slice.start) {
                    +" "
                    span("$MONO day") { +message("report.slice", "${slice.end}") }
                }
            },
            bars("created") { it.created }, bars("closed") { it.closed },
        ),
        stats.slices.withIndex(), name = named(message("report.throughput")),
    )

    blockHeading(tracker, message("report.active", "${stats.activeCount}"))
    if (stats.activeCount == 0) {
        empty(message("report.active.none"))
    } else {
        val active = (window.created + window.closed).distinctBy { it.number }
        /** The part of each tracker in the group of a share: the work items whose [keys] hold its value. */
        fun among(keys: (WorkItem) -> List<String?>): (Int, Share) -> String? = { _, share -> split { place -> "${active.count { placeOf(it.number) == place && share.value in keys(it) }}" } }
        val byState = if (product == null) "report.byState" else "report.byQueue"
        fun distribution(name: String, shares: List<Share>, value: (String?) -> String, keys: (WorkItem) -> List<String?>) =
            Distribution(message(name), shares) { shares(named(message(name)), name, shares, value, among(keys)) }
        val distributions = listOf(
            distribution(
                byState, stats.byState,
                { value ->
                    when {
                        value == CLOSED_GROUP -> message("state.closed")
                        value == WAITING_GROUP -> message("report.queue.waiting")
                        value == null -> message("report.noState")
                        product == null -> value
                        else -> message("queue.$value")
                    }
                },
                { listOf(if (it.state == WorkItemState.CLOSED) CLOSED_GROUP else product?.stateOf?.invoke(it)) },
            ),
            distribution("report.byRelease", stats.byRelease, { it ?: message("report.noRelease") }, { listOf(product?.releaseOf?.invoke(it)) }),
            distribution("report.byAssignee", stats.byAssignee, { it ?: message("report.unassigned") }, { product?.assigneesOf?.invoke(it) ?: it.assignees.ifEmpty { listOf(null) } }),
        ) + product?.let(::criteria).orEmpty()
        val (small, others) = distributions.partition { one -> product != null && one.groups.all { it.count < LEAST_GROUP } }
        for (one in others) one.table(this)
        if (small.isNotEmpty()) fold("small-groups", message("report.small", small.size), message("report.small.holds", small.joinToString(", ") { it.name })) { for (one in small) one.table(this) }
    }

    itemList(tracker, ::at, "report.created", window.created) { listOf(it.createdAt?.take(10), it.milestone) }
    itemList(tracker, ::at, "report.closed", window.closed) { listOf(it.closedAt?.take(10), it.milestone) }
    itemList(tracker, ::at, "report.newBlockages", window.newBlockages, true in window.blockagesKnown) { listOf(message("report.blockedSince", it.blockedSince.orEmpty())) }
    itemList(tracker, ::at, "report.releaseEntries", window.releaseEntries, true in window.entriesKnown) { listOf(message("report.entered", it.milestone.orEmpty(), it.releaseSince.orEmpty())) }

    // The releases of the product follow what waits for another tracker (product R46).
    if (product == null) releases(of, report.ongoing.map { (row, corrected) -> Triple(of, row, corrected) }, report.today, report.releases.exampleDays)
}

/** A distribution of the active work items (weekly-report R6, product R46): the [table] of its [groups]. */
private class Distribution(val name: String, val groups: List<Share>, val table: FlowContent.() -> Unit)

/** The active work items that a group of the report of a product holds at least for its distribution to stay unfolded (product R46). */
private const val LEAST_GROUP = 5

/** The tables of the criteria of the product, each followed by the trackers without it (product R16, R46). */
private fun criteria(product: ProductReport): List<Distribution> = product.criteria.filter { it.total > 0 }.map { table ->
    val label = message("report.byCriterion", table.name)
    Distribution(label, table.shares) {
        cardTable(label, captioned = false) {
            thead { tr { for (column in listOf(label, message("report.count"), message("report.share"))) th(ThScope.col) { +column } } }
            tbody {
                table.shares.forEachIndexed { index, share ->
                    tr {
                        td { +(share.value ?: message("report.noValue")) }
                        td {
                            +"${share.count}"
                            parts(product.trackers.indices.filter { it !in table.without }.joinToString(" · ") { "${product.trackers[it].name} ${table.parts[index][it]}" })
                        }
                        td { +message("readiness.percent", "${share.percent}") }
                    }
                }
            }
        }
        if (table.without.isNotEmpty()) p(SECONDARY) { +message("report.without", table.without.joinToString(", ") { product.trackers[it].name.orEmpty() }) }
    }
}

/** The weights of the closed work items, two units never added (product R17). */
private fun FlowContent.weights(product: ProductReport) {
    val weights = product.weights
    if (weights.parts.isEmpty()) return
    fun said(weight: Int, unit: String?) = if (unit == null) "$weight" else message("report.weight.$unit", weight)
    val total = weights.total
    p {
        +if (total != null) {
            message("report.weight.total", said(total, weights.parts.first().unit), weights.parts.joinToString(" · ") { "${product.trackers[it.place].name} ${it.weight}" })
        } else {
            message("report.weight.apart", weights.parts.joinToString(" · ") { "${product.trackers[it.place].name} ${said(it.weight, it.unit)}" })
        }
    }
}

/** The [ongoing] releases (weekly-report R10) of the tracker [alone], with their corrected dates; without it, those of the product, each with its tracker (product R46). */
private fun FlowContent.releases(alone: Reached?, ongoing: List<Triple<Reached, Readiness, CorrectedDates?>>, today: LocalDate, exampleDays: List<ExampleWord>) {
    blockHeading(alone?.name, message("report.releases"))
    if (ongoing.isEmpty()) return empty(message("report.releases.none"))
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(Triple<Reached, Readiness, CorrectedDates?>) -> Unit) = Column(message(name), kind, rank, cell = cell)
    val columns = listOfNotNull(
        // The row counts what remains: its link lists the open items (backlog R2).
        column("report.column.release", Kind.MAIN) { (of, row) -> span(MONO) { releaseName(row.release, of) { inventory(row.release, of) } } },
        column("backlog.column.tracker", Kind.KEY, 3) { (of) -> span(MONO) { +of.name.orEmpty() } }.takeIf { alone == null },
        column("milestones.dueDate", Kind.DATE, 3) { (_, row) -> dated(dueText(row)) },
        column("readiness.projectedEnd", Kind.DATE, 2) { (_, row) -> dated(projectedText(row, today)) },
        column("readiness.cautiousDate", Kind.DATE, 3) { (_, row, corrected) ->
            dated(cautiousText(row))
            corrected?.let { under { dated(message("corrected.under", correctedDate(it.p85) + slipText(row.slip(it.p85)))) } }
        },
        column("readiness.remaining", Kind.NUMBER, 3) { (_, row) -> +"${row.remaining}" },
        column("readiness.risk", Kind.TEXT) { (_, row, corrected) ->
            risk(row, corrected, null)
            corrected?.chance?.takeIf { row.daysRemaining!! >= 0 }?.let { under { +message("report.chance", "$it") } }
        },
    )
    dataTable(columns, ongoing, name = alone?.named(message("report.releases")) ?: message("report.releases"))
    if (ongoing.any { it.second.projectedEnd != null }) exampleDaysOff(exampleDays)
}
