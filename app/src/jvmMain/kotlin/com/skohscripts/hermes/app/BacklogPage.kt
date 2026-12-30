package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.backlog.ChildTask
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.Hygiene
import com.skohscripts.hermes.core.backlog.ItemType
import com.skohscripts.hermes.core.backlog.backlogCounters
import com.skohscripts.hermes.core.backlog.backlogCsvRows
import com.skohscripts.hermes.core.backlog.backlogHygiene
import com.skohscripts.hermes.core.backlog.completeness
import com.skohscripts.hermes.core.backlog.csv
import com.skohscripts.hermes.core.backlog.filterBacklog
import com.skohscripts.hermes.core.backlog.inventoryOrder
import com.skohscripts.hermes.core.backlog.itemType
import com.skohscripts.hermes.core.backlog.total
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.asksForState
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.MAIN
import kotlinx.html.P
import kotlinx.html.TH
import kotlinx.html.ThScope
import kotlinx.html.UL
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.classes
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.hidden
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
import kotlinx.html.nav
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

/** A row of the inventory (backlog R4, R20): a work item of the cache [of] its tracker, or one of its tasks, which is only read. */
private class InventoryRow(val of: BacklogModel, val item: WorkItem, val task: ChildTask? = null) {
    val ref: ItemRef get() = of.of.ref(item.number)

    /** What the box of the item sends (backlog R11). */
    val value: String get() = of.of.value(item.number)
}

/** What the page of work items shows of one tracker (backlog R1 to R6): what a number names is looked for in that tracker alone (product R4, R43). */
private class BacklogModel(
    val of: Reached,
    val refreshedAt: String?,
    val cached: List<WorkItem>,
    val items: List<WorkItem>,
    val hygiene: Hygiene,
    /** The titles of the open cached milestones. */
    val milestones: List<String>,
    /** The release the filter names, when the tracker knows it and has releases, whose page the list leads to (backlog R23). */
    val release: String?,
    /** The team flow (forecast R24), `null` for one that is [aside]. */
    val flow: TeamFlow?,
    /** The panels of the dependencies, over the whole cache (dependencies R37, R39). */
    val dependencies: DependencyPanels?,
    /** The numbers of the work items that a link names (backlog R18). */
    val tracked: Set<Long>,
    /** What the last refresh read of the hierarchy (backlog R19); `null` when none read it. */
    val hierarchy: Hierarchy?,
    /** What its work items have with those of other projects (product R18 to R20), and why the last refresh could not read it; `null` in a product of one. */
    val links: TrackerLinks?,
    val linksFailure: String?,
    /** What was learned of its work items (machine-learning R20, R71), `null` when nothing learned shows. */
    val times: Times?,
    /** Whether the profile keeps it out of the page, which has its open work items because somebody picked it (product R48). */
    val aside: Boolean,
) {
    /** Whether the page has a form that writes to the tracker (product R7), which another team keeps when it is [aside]. */
    val writes: Boolean = of.tracker.writes && !aside

    /** The states and the levels that the profile names; `null` when it names none, and nothing is then missing (backlog R4, R5). */
    val states = of.profile.dependencies?.workflowStates?.ifEmpty { null }
    val scale = of.profile.dependencies?.priorityScale?.ifEmpty { null }
    val themes = of.profile.dependencies?.themes

    /** Whether an open item without state lacks one; not where the profile takes it for one that is ready (product R14). */
    val asksForState = of.profile.asksForState && !aside

    /** The dots of the themes come from the whole cache: a filter does not change the colour of a theme (application-theme R22). */
    val dots = themeDots(cached, themes)
    val addresses = cached.associate { it.number to it.webUrl }
    val scores = items.associate { it.number to completeness(it, states.takeIf { asksForState }, themes) }

    /** The labels that a column of their own says: a workflow state, a priority level, a theme (backlog R4). */
    val said = items.associate { item ->
        item.number to item.labels.filter { label ->
            states?.any { it.equals(label.trim(), ignoreCase = true) } == true || scale?.any { it.equals(label.trim(), ignoreCase = true) } == true ||
                (themes != null && label.startsWith(themes.prefix) && !label.substring(themes.prefix.length).startsWith(themes.separator) && label.length > themes.prefix.length)
        }.toSet()
    }
}

/** What HERMES filled in the form of the selection (insights R10): the boxes [selected], by the value of each, and the [milestone] chosen. */
private class Filled(val selected: List<String>, val milestone: String?)

/** The page of work items over the trackers it covers (product R43): no card of figures, the counts are on the segments of the state and above the list (backlog R3). */
private class Inventory(
    val notice: Said?,
    val filter: BacklogFilter,
    /** The names that the filter offers: those of the trackers covered, none in a product of one, then those that are [aside]. */
    val names: List<String>,
    /** The names of the trackers that the page lists only for who picks them (product R48). */
    val aside: List<String>,
    /** The names of those that the profile keeps out of the page (product R48), but for those picked. */
    val notHere: List<String>,
    /** The cached work items of every tracker covered, and the open ones of those that were picked; these alone when no other is shown. */
    val cached: List<WorkItem>,
    /** The trackers that pass the filter, in the order of the profile. */
    val shown: List<BacklogModel>,
    /** Whether HERMES is reading the project by itself (storage R29). */
    val reading: Boolean,
    /** What the page says of a tracker read long before the others (product R10). */
    val old: List<String>,
    /** What an insight asks of the form of the selection (insights R10); `null` when none opened the page. */
    val filled: Filled? = null,
    /** What puts in "To do" a work item of a tracker that was picked (work-queues R43). */
    val taking: Taking? = null,
    /** The page of the list that the address asks (backlog R24). */
    asked: Int = 1,
) {
    /** The chance in 100 of each open work item to be closed within six months, for the order that asks for it and for a tracker that was picked (machine-learning R71). */
    val chances: Map<ItemRef, Int> = if (!filter.soonest && shown.none { it.aside }) emptyMap() else shown.flatMap { one -> one.items.mapNotNull { item -> one.times?.closesSoon(item)?.let { one.of.ref(item.number) to it } } }.toMap()

    /** The parent of each item of the trackers shown, whichever tracker holds it; none in the order of the chances, where a child is not under its parent. */
    private val parents = if (filter.soonest) emptyMap() else shown.flatMap { one ->
        one.hierarchy?.parents.orEmpty().map { (child, parent) -> one.of.ref(child) to one.of.ref(parent) } +
            one.links?.parents.orEmpty().mapNotNull { (child, parent) -> parent.ref?.let { one.of.ref(child) to it } }
    }.toMap()

    /** The items of the trackers shown, one tracker after the other, each after its parent or after the same work (backlog R20, product R18, R25). */
    private val placed = run {
        val items = shown.flatMap { one -> one.items.map { InventoryRow(one, it) } }
        if (filter.soonest) return@run inventoryOrder(items.sortedByDescending { chances[it.ref] ?: -1 }, emptyMap()) { it.ref }
        val listed = items.map { it.ref }.toSet()
        val twins = items.mapNotNull { row -> row.of.links?.same?.get(row.item.number)?.firstOrNull { it.ref in listed }?.ref?.takeIf { it != row.ref }?.let { row.ref to it } }.toMap()
        inventoryOrder(items, twins + parents) { it.ref }
    }

    /** That order, where the same work follows the first of it that the list has without being its child (product R25). */
    val order = placed.children.filter { (child, parent) -> parents[child] == parent }.let { children -> placed.copy(children = children, childCounts = children.values.groupingBy { it }.eachCount()) }

    /** Each item, then its tasks, which the cache does not hold: read only, without a box (backlog R20); cut in pages between two families (R24). */
    private val pages: List<List<InventoryRow>> = run {
        val families = mutableListOf<MutableList<InventoryRow>>()
        for (row in order.items) {
            if (row.ref !in placed.children) families += mutableListOf<InventoryRow>()
            families.last() += listOf(row) + row.of.hierarchy?.tasks?.get(row.item.number).orEmpty().map { InventoryRow(row.of, row.item, it) }
        }
        if (families.sumOf { it.size } <= PAGE_LINES) return@run listOf(families.flatten())
        // What an insight ticked is on the first page, whatever its number: nobody writes on a line that they do not see.
        val (ticked, others) = families.partition { family -> filled != null && family.any { it.value in filled.selected } }
        val cut = mutableListOf(ticked.flatten().toMutableList())
        for (family in others) if (cut.last().isEmpty() || cut.last().size + family.size <= PAGE_LINES) cut.last() += family else cut += family
        cut
    }

    /** The page shown, the last one for a number past it, and the number of pages (backlog R24). */
    val page = asked.coerceAtMost(pages.size)
    val pageCount = pages.size
    val rows = pages[page - 1]

    /** The address of a page of the list, with what an insight filled in (backlog R24). */
    fun pageAddress(number: Int): String = address(filter, page = number).let { address ->
        if (filled == null) address else "${address.fromInsights()}&${(filled.selected.map { "select" to it } + listOfNotNull(filled.milestone?.let { "fill-milestone" to it })).formUrlEncode()}"
    } + "#$LIST_PLACE"
}

/** How many lines a page of the list has at most (backlog R24): a browser shows them in less than a second, the server included. */
private const val PAGE_LINES = 100

/** The place of the count of a list cut in pages, where another page opens, and that of its navigation (backlog R24). */
private const val LIST_PLACE = "list"
private const val PAGES_PLACE = "pages"

/** How often the page asks for itself again while the first reading fills it (storage R29). */
private const val FILLING_SECONDS = 5

private val BULK_SCRIPT: String = BacklogModel::class.java.getResource("/bulk.js")!!.readText()

/**
 * The filters of an address (backlog R2): the open items unless the address says "closed" or "all"; of the other
 * filters, anything else filters nothing.
 */
internal fun Parameters.backlogFilter() = BacklogFilter(
    state = when (this["state"]) {
        "closed" -> WorkItemState.CLOSED
        ALL_STATES -> null
        else -> WorkItemState.OPEN
    },
    milestone = this["milestone"]?.takeIf { it.isNotEmpty() },
    label = this["label"]?.takeIf { it.isNotEmpty() },
    type = when (this["type"]) {
        "tracked" -> ItemType.TRACKED_REQUEST
        "development" -> ItemType.DEVELOPMENT
        else -> null
    },
    search = this["search"]?.trim()?.takeIf { it.isNotEmpty() },
    trackers = getAll("tracker").orEmpty().filter { it.isNotEmpty() },
    soonest = this["order"] == SOONEST,
)

/** The value of `order` that lists first the work items that have the best chance to be closed soon (machine-learning R71). */
private const val SOONEST = "chances"

/**
 * This filter over the trackers of the page (product R43), those that it covers, [here], and those that it lists only for who picks them, [aside] (R48): the first alone are what the page
 * shows by itself. Of the others it has the open work items, so with nothing else there is no other state to ask for.
 */
private fun BacklogFilter.over(here: List<String>, aside: List<String>): BacklogFilter {
    val picked = (here + aside).filter { it in trackers }
    return copy(trackers = if (picked == here) emptyList() else picked, state = if (picked.isNotEmpty() && aside.containsAll(picked)) WorkItemState.OPEN else state)
}

/** The value of `state` that lists every work item (backlog R2): without it a page lists the open ones. */
private const val ALL_STATES = "all"

internal fun WorkItemState.word() = if (this == WorkItemState.OPEN) "open" else "closed"

/** The value of `state` in an address, for the state of a filter (backlog R2). */
private fun stateWord(state: WorkItemState?) = state?.word() ?: ALL_STATES

private fun ItemType.word() = if (this == ItemType.TRACKED_REQUEST) "tracked" else "development"

/**
 * The numbers of the work items that a link names (backlog R18). Links that cannot be read name none: this page only
 * reads them, and the page of the links is the one that says what is wrong with them.
 */
private fun trackedNumbers(store: LocalStore, delivery: DeliveryTrackerSettings): Set<Long> =
    runCatching { LinkStore(store, delivery).all() }.getOrDefault(emptyList()).flatMap { it.workItems }.toSet()

/** The page of the list that an address asks (backlog R24). */
internal fun Parameters.page(): Int = this["page"]?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }?.min(Int.MAX_VALUE.toBigInteger())?.toInt() ?: 1

/**
 * [path] with the filters of [filter] as its query; the open items are what an address without a state lists, so only another state is said (backlog R2).
 * The [page] of the list is said past the first one: an address that changes a filter leaves it out (R24).
 */
internal fun address(filter: BacklogFilter, path: String = "/work-items", page: Int = 1): String {
    val query = listOfNotNull(
        filter.state.let { state -> if (state == WorkItemState.OPEN) null else "state" to stateWord(state) }, filter.milestone?.let { "milestone" to it }, filter.label?.let { "label" to it }, filter.type?.let { "type" to it.word() },
        filter.search?.let { "search" to it }, if (filter.soonest) "order" to SOONEST else null,
    ).plus(filter.trackers.map { "tracker" to it }).plus(if (page == 1) emptyList() else listOf("page" to "$page")).formUrlEncode()
    return if (query.isEmpty()) path else "$path?$query"
}

/** The cached work items of the tracker [one], as the pages and the figures read them. */
internal fun LocalStore.workItemsOf(one: Reached): List<WorkItem> = one.counted(cachedItems(one))

/** Those that the cache holds, as the tracker says them: what HERMES writes rests on these (product R71). */
internal fun LocalStore.cachedItems(one: Reached): List<WorkItem> = one.profile.deliveryTracker.let { workItems(it.apiUrl, it.project) }

/** What the page shows of the tracker [of], whose [cached] work items pass or not the [filter], on [today], with their [links] in a product of several; of one that is [aside], the list alone (product R48). */
private suspend fun modelOf(of: Reached, cached: List<WorkItem>, links: TrackerLinks?, filter: BacklogFilter, store: LocalStore, today: LocalDate, viewer: Viewer?, aside: Boolean): BacklogModel {
    val profile = of.profile
    val delivery = profile.deliveryTracker
    val day = kotlinx.datetime.LocalDate.parse("$today")
    val (milestones, tracked, hierarchy) = withContext(Dispatchers.IO) { Triple(store.milestones(delivery.apiUrl, delivery.project), trackedNumbers(store, delivery), store.hierarchy(delivery)) }
    val durations = withContext(Dispatchers.IO) { store.stateDurations(delivery.apiUrl, delivery.project) }
    val items = filterBacklog(cached, filter, tracked)
    val times = times(of, viewer, day)
    val release = filter.milestone?.takeIf { title -> Part.RELEASES in delivery.parts && (milestones.any { it.title == title } || cached.any { it.milestone == title }) }
    return BacklogModel(
        of, withContext(Dispatchers.IO) { store.refreshTime(delivery) }, cached, items, backlogHygiene(items, "$day", profile.backlog.staleDays, profile.backlog.listLength), milestones.filter { it.open }.map { it.title }, release,
        if (aside) null else withContext(Dispatchers.Default) { teamFlow(profile, cached, items, durations, day, of.name, times) },
        if (aside) null else withContext(Dispatchers.Default) { dependencyPanels(cached, profile.dependencies, delivery.workItemLink, requestLink = profile.requestLink, of.name, links) },
        tracked, hierarchy, links, if (of.takesLinks) withContext(Dispatchers.IO) { store.linksFailure(delivery) } else null, times, aside,
    )
}

/**
 * The page of work items and its export (backlog R1 to R7), read from the cache of the [trackers] whose parts hold it
 * (product R43, R48) in [store], the names of the others being [notHere], whose open work items it lists for who picks them; with the redirect of `GET /` and the answer to
 * any path that no page answers (skeleton R11).
 */
internal fun Application.backlogPage(trackers: List<Reached>, store: LocalStore, notice: Notice, notHere: List<String> = emptyList(), today: () -> LocalDate = LocalDate::now) {
    val (covered, others) = trackers.partition { Part.BACKLOG in it.profile.deliveryTracker.parts }
    val names = covered.mapNotNull { it.name }

    /** Those that [viewer] may pick besides. */
    fun aside(viewer: Viewer?) = if (viewer.picks()) others.mapNotNull { it.name } else emptyList()

    /** The trackers that this [filter] shows, those picked besides included, each with its work items to list. */
    fun listed(filter: BacklogFilter): List<Reached> = if (filter.trackers.isEmpty()) covered else trackers.filter { it.name in filter.trackers }
    fun openOf(one: Reached): List<WorkItem> = one.counted(one.profile.deliveryTracker.let { store.openWorkItems(it.apiUrl, it.project) })
    routing {
        get("/work-items") {
            // Asked before the cache is read: a reading that ends in between is in the page, or the page comes back (storage R29).
            val reading = covered.any { call.viewer?.reading?.invoke(it) == true }
            val aside = aside(call.viewer)
            val asked = call.request.queryParameters.backlogFilter().over(names, aside)
            val day = today()
            val picked = listed(asked)
            val (cached, links) = withContext(Dispatchers.IO) {
                // The links of a tracker that is listed in part are read by number, as when it is not listed.
                val (own, besides) = covered.associateWith(store::workItemsOf) to (picked - covered.toSet()).associateWith(::openOf)
                (if (besides.isNotEmpty() && besides.size == picked.size) besides else own + besides) to store.linksOf(trackers, own)
            }
            val shown = picked.map { one -> modelOf(one, cached.getValue(one), links[one], asked, store, day, call.viewer, aside = one in others) }
            val filter = asked.copy(soonest = asked.soonest && shown.any { it.times?.givesChances == true })
            for (one in shown) one.flow?.let { one.of.showed(it.remaining.values) }
            val taking = if (shown.none { it.aside }) null else withContext(Dispatchers.IO) { call.taking(trackers, store) }
            val model = Inventory(notice.take(), filter, names + aside, aside, notHere - asked.trackers.toSet(), cached.values.flatten(), shown, reading, withContext(Dispatchers.IO) { store.oldReadings(shown.map { it.of }) },
                call.request.queryParameters.let { given -> if (given["from"] == FROM_INSIGHTS) Filled(given.getAll("select").orEmpty(), given["fill-milestone"]) else null }, taking, call.request.queryParameters.page())
            // Nobody types in a page without a work item: it comes back until there are some, but not over a notice, shown once,
            // nor over the card of the tour, whose buttons would lose the focus (storage R29).
            val reloads = reading && model.cached.isEmpty() && model.notice == null && call.viewer?.tour == null
            call.respondHtml {
                pageHead(message("backlog.title"), reload = FILLING_SECONDS.takeIf { reloads })
                page("/work-items", call.viewer, WIDE, reloads) { backlog(model, call.viewer) }
            }
        }
        get("/work-items.csv") {
            val filter = call.request.queryParameters.backlogFilter().over(names, aside(call.viewer))
            val tables = withContext(Dispatchers.IO) {
                val links = store.linksOf(trackers)
                listed(filter).map { one ->
                    val delivery = one.profile.deliveryTracker
                    val tracked = trackedNumbers(store, delivery)
                    val format = one.profile.dependencies?.sectionFormat(delivery.workItemLink, requestLink = one.profile.requestLink)
                    backlogCsvRows(filterBacklog(if (one in others) openOf(one) else store.workItemsOf(one), filter, tracked), tracked, one.name) { item -> links[one]?.blockers?.get(item.number) ?: format?.let { declaredBlockers(item.description, it) } }
                }
            }
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"work-items.csv\"")
            // The columns are named once, whatever the number of trackers.
            val rows = tables.firstOrNull().orEmpty().take(1) + tables.flatMap { it.drop(1) }
            // The byte-order mark tells a spreadsheet that the file is UTF-8.
            call.respondText("\uFEFF" + csv(rows), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
        }
        // Any other path, or another method: 404.
        route("{...}") {
            handle { call.respond(HttpStatusCode.NotFound) }
        }
    }
}

private fun MAIN.backlog(model: Inventory, viewer: Viewer?) {
    pageTitle(
        message("backlog.heading"),
        line = { projectLines(model.shown, { it.of }) { refreshed(it.refreshedAt) } },
    ) {
        refreshButton("/work-items", model.filter.trackers)
        if (model.cached.isNotEmpty()) a(href = address(model.filter, "/work-items.csv"), classes = LINK_BUTTON) {
            id = "export"
            +message("backlog.export")
        }
    }
    oldReadingsLine(model.old)
    notInThisPage(model.notHere)
    for (name in model.aside) p(SECONDARY) {
        if (name !in model.filter.trackers) return@p openItemsLink(name, message("backlog.aside.see", name))
        val tracker = model.shown.first { it.of.name == name }.of.profile.deliveryTracker
        +message(if (tracker.parts.all { it == Part.LINKS }) "backlog.aside.followed" else "backlog.aside", name)
        if (viewer.searches() && tracker.followed) +" ${message("backlog.aside.closed")}"
    }
    lastNotice(model.notice, viewer)
    if (model.shown.isEmpty()) return
    if (model.cached.isEmpty()) {
        // Another refresh brings nothing to a project that was read (R1).
        p { +message(if (model.reading) "refresh.first" else if (model.shown.any { it.refreshedAt == null }) "backlog.empty" else "backlog.none") }
        return
    }
    if (viewer.searches()) p {
        id = "similar-work"
        a(href = SIMILAR_PAGE) { +message("similar.before") }
    }
    val filter = model.filter
    val fields = listOfNotNull(
        filter.milestone?.let { Triple("filter.milestone", it, filter.copy(milestone = null)) },
        filter.label?.let { Triple("filter.label", it, filter.copy(label = null)) },
        filter.type?.let { Triple("filter.type", message("type.${it.word()}"), filter.copy(type = null)) },
        filter.search?.let { Triple("filter.search", it, filter.copy(search = null)) },
    ) + filter.trackers.map { Triple("filter.tracker", it, filter.copy(trackers = filter.trackers - it)) }
    filterForm(model, fields.size)
    // The state is a filter to drop when it widens the list: the page opens on the open items (backlog R2).
    val active = listOfNotNull(
        if (filter.soonest) Triple("filter.order", message("filter.order.chances"), filter.copy(soonest = false)) else null,
        if (filter.state == WorkItemState.OPEN) null else Triple("filter.state", message(if (filter.state == null) "filter.all" else "state.closed"), filter.copy(state = WorkItemState.OPEN)),
    ) + fields
    if (active.isNotEmpty()) {
        p {
            for ((name, value, without) in active) {
                a(href = address(without)) { +message("filter.active", message(name), value) }
                +" · "
            }
            a(href = "/work-items") { +message("filter.clear") }
        }
    }
    // What the filters call for, then what explains the list, folded and on one row (backlog R1, application-theme R11).
    val shown = model.shown
    for (one in shown) one.release?.let { release ->
        p {
            naming(message("backlog.releasePage", HERE)) { releasePageLink(release, one.of.name) }
            ofTracker(one.of.name)
        }
    }
    // Over the whole cache, whatever the filter (dependencies R37, R39).
    shown.forEach { one -> one.dependencies?.let { versionInversionAlert(it) } }
    val own = shown.filterNot { it.aside }
    if (own.isNotEmpty()) div("insights") {
        teamFlow(own.mapNotNull { it.flow })
        dependencyPanel(own.mapNotNull { it.dependencies }, withOrder = false)
        hygiene(own)
    }
    val counters = shown.map { backlogCounters(it.items, it.tracked) }.total()
    if (counters.total == 0) {
        empty(message("backlog.noMatch"))
        return
    }
    for (one in shown) {
        one.hierarchy?.takeUnless { one.aside }?.let { hierarchyLine(it, one.of.name, elsewhere = one.links?.parents.orEmpty().values.count { parent -> parent.ref != null }) }
        one.linksFailure?.let { linksFailure(it, one.of.name) }
    }
    // The count of the list among the work items of the cache, then the split between the two types (backlog R3).
    p(SECONDARY) {
        if (model.pageCount > 1) id = LIST_PLACE
        val whole = message("backlog.total", model.cached.size)
        +(if (counters.total == model.cached.size) whole else message("backlog.total.part", counters.total, whole))
        // Another team's requests are no work of this one: they would only lower the share.
        val split = own.ifEmpty { shown }.map { backlogCounters(it.items, it.tracked) }.total()
        if (split.tracked > 0) +" · ${message("backlog.total.tracked", split.tracked, split.trackedPercent)}"
        if (model.pageCount > 1) {
            +" · "
            a(href = "#$PAGES_PLACE") { +message("pages.here", model.page, model.pageCount) }
        }
    }
    if (!filter.soonest && filter.state != WorkItemState.CLOSED && shown.any { it.times?.givesChances == true }) p {
        id = "chances"
        a(href = address(filter.copy(soonest = true))) { +message("filter.order.see") }
    }
    // The trackers that a form of this page may write to (product R7).
    val written = shown.filter { it.writes }
    // The words of the selection say what they cover: the page, when the list has others (backlog R24).
    val everyRow = message(if (model.pageCount > 1) "bulk.all.page" else "bulk.all")
    val counted = if (model.pageCount > 1) "bulk.count.page" else "bulk.count"
    val list: FlowContent.() -> Unit = {
        fun column(name: String, kind: Kind, rank: Int? = null, head: (TH.() -> Unit)? = null, cell: FlowContent.(InventoryRow) -> Unit) =
            Column(message("backlog.column.$name"), kind, rank, head, cell = cell)
        // What a column says of an item, in the words of its tracker; a task has its number, its title and its state only.
        fun ofItem(cell: FlowContent.(BacklogModel, WorkItem) -> Unit): FlowContent.(InventoryRow) -> Unit = { row -> if (row.task == null) cell(row.of, row.item) }
        // A value that an item lacks (backlog R5): "missing" where the completeness of an open item expects it, a dash that recedes elsewhere.
        fun FlowContent.lacking(one: BacklogModel, item: WorkItem, value: String) {
            if (!one.aside && item.state == WorkItemState.OPEN && value in one.scores.getValue(item.number).missing) chip(message("backlog.missing"), "short") else absent()
        }
        val columns = listOfNotNull(
            Column<InventoryRow>(
                everyRow, Kind.CHECK,
                head = {
                    // Shown by the script that works it: without scripts each row has its own box.
                    input(type = InputType.checkBox) {
                        id = "select-all"
                        hidden = true
                        attributes["aria-label"] = everyRow
                    }
                },
                cell = { row ->
                    if (row.task == null && row.of.writes) input(type = InputType.checkBox, name = "item") {
                        value = row.value
                        checked = model.filled?.selected?.contains(value) == true
                        attributes["aria-label"] = message("bulk.select", "${row.ref}")
                    }
                },
            ).takeIf { written.isNotEmpty() },
            column("item", Kind.KEY) { row ->
                if (row.task != null || model.order.children[row.ref] != null) childMark()
                span(MONO) { if (row.task != null) linked("${row.of.of.ref(row.task.number)}", row.task.webUrl) else linked("${row.of.of.ref(row.item.number)}", row.item.webUrl) }
            },
            Column<InventoryRow>(message("backlog.column.tracker"), Kind.KEY, 5, said = true) { row -> span(MONO) { +row.of.of.name.orEmpty() } }.takeIf { model.names.isNotEmpty() },
            column("title", Kind.MAIN) { row ->
                val item = row.item
                if (row.task != null) {
                    +row.task.title
                    under { +message("hierarchy.taskOf"); +" "; linked("${row.of.of.ref(item.number)}", item.webUrl) }
                } else {
                    // A tracked request says so before its title (backlog R4, R18).
                    if (itemType(item.number, row.of.tracked) == ItemType.TRACKED_REQUEST) {
                        chip(message("backlog.request"))
                        +" "
                    }
                    +item.title
                    val elsewhere = row.of.links?.parents?.get(item.number)
                    if (elsewhere != null) {
                        under { +message("hierarchy.childOf"); +" "; far(elsewhere, titled = true) }
                    } else {
                        model.order.children[row.ref]?.let { parent -> under { +message("hierarchy.childOf"); +" "; linked("$parent", row.of.addresses[parent.number]) } }
                    }
                    model.order.childCounts[row.ref]?.let { under { +message("hierarchy.children", it) } }
                    row.of.links?.same?.get(item.number)?.let { all -> under { +message("sameWork.with"); +" "; farItems(all.filter { it.ref != row.ref }) } }
                    row.of.links?.mentions?.get(item.number)?.let { others -> under { +message("elsewhere.mentioned"); +" "; farItems(others) } }
                    row.of.hierarchy?.lastComments?.get(item.number)?.let { comment ->
                        val by = listOf(comment.author, comment.day).filter { it.isNotEmpty() }.joinToString(", ")
                        under { +(if (by.isEmpty()) message("hierarchy.lastComment.bare", comment.excerpt) else message("hierarchy.lastComment", by, comment.excerpt)) }
                    }
                    // A column "To do" would make the card scroll sideways (application-theme R16).
                    if (row.of.aside) model.taking?.takeIf { it.offers(row.ref, row.item) }?.let { under { it.offer(this, row.ref, row.item, shared = true) } }
                    // It has no form that would lead there.
                    if (row.of.aside && row.of.of.isCompared && viewer.searches()) under {
                        a(href = similarAddress(row.ref)) {
                            attributes["aria-label"] = message("similar.row.label", "${row.ref}")
                            +message("similar.row")
                        }
                    }
                }
            },
            column("state", Kind.STATE, 2) { row ->
                if (row.task != null) stateChip(row.task.open) else itemState(row.item, row.of.states, row.of.asksForState)
            },
            // A tracker without a scale, or without themes, has nothing to say there, nor to miss (product R43).
            if (shown.all { it.scale == null }) null else {
                column("priority", Kind.KEY, 3, cell = ofItem { one, item ->
                    val levels = one.scale ?: return@ofItem
                    val own = levels.filter { level -> item.labels.any { it.trim().equals(level, ignoreCase = true) } }
                    if (own.isEmpty()) {
                        lacking(one, item, "priority")
                    } else {
                        // The heading names the scope: the value alone, the whole label in its title (application-theme R21).
                        span(MONO) {
                            title = own.joinToString(", ")
                            +own.joinToString(", ", transform = ::labelValue)
                        }
                    }
                })
            },
            if (shown.all { it.themes == null }) null else {
                column("theme", Kind.TEXT, 4, cell = ofItem { one, item ->
                    val themes = one.themes ?: return@ofItem
                    val own = themeNames(item, themes.prefix, themes.separator)
                    // One theme a line, each after its dot (application-theme R22).
                    if (own.isEmpty()) lacking(one, item, "theme") else own.forEach { name -> span("line") { span(one.dots?.of(name)) { +name } } }
                })
            },
            Column<InventoryRow>(message("notBefore.chances"), Kind.NUMBER, 2, cell = ofItem { one, item ->
                model.chances[one.of.ref(item.number)]?.let { +message("notBefore.chance", it) } ?: absent()
                if (one.aside) one.times?.word(item)?.takeIf { it.trial.holds }?.let { under { +message("notBefore.word", it.trial.word.days) } }
            }).takeIf { filter.soonest || model.chances.isNotEmpty() },
            column("milestone", Kind.KEY, 3, cell = ofItem { one, item -> item.milestone?.takeIf(String::isNotEmpty)?.let { span(MONO) { +it } } ?: lacking(one, item, "milestone") }),
            column("assignee", Kind.TEXT, 4, cell = ofItem { one, item -> if (item.assignees.isEmpty()) lacking(one, item, "assignee") else +item.assignees.joinToString(", ") }),
            column("otherLabels", Kind.LABELS, 5, cell = ofItem { one, item ->
                val others = item.labels.filterNot { it in one.said.getValue(item.number) }
                if (others.isEmpty()) lacking(one, item, "labels") else span("chips") { for (label in others) labelChip(label, one.themes?.prefix, one.dots?.ofLabel(label)) }
            }),
            column("updated", Kind.DATE, 5, cell = ofItem { _, item -> item.updatedAt?.take(10)?.let { span(MONO) { +it } } }),
            column("edit", Kind.ACTIONS, 2, cell = ofItem { one, item ->
                if (one.writes) a(href = address(filter, "${one.of.workItems}/${item.number}/edit", model.page)) { rowAction(message("backlog.column.edit"), message("backlog.edit", "${one.of.ref(item.number)}")) }
            }).takeIf { written.isNotEmpty() },
        )
        dataTable(columns, model.rows, caption = message("backlog.caption", shown.joinToString(", ") { it.of.name ?: it.of.profile.deliveryTracker.project }))
        if (filter.soonest || model.chances.isNotEmpty()) chancesNote()
        // The form of the selection: a folded panel that stays at the bottom of the window while the list scrolls (backlog R11, application-theme R28).
        if (written.isNotEmpty()) details("fold stay") {
            id = "bulk-edit"
            open = model.filled != null
            summary {
                +message("bulk.heading")
                +" "
                // Without script the line says the page as it opens: nothing selected; the script keeps it up.
                span(SECONDARY) {
                    id = "selected-count"
                    attributes["data-text"] = message(counted)
                    attributes["data-pending"] = message("bulk.pending")
                    +message(counted, model.filled?.selected.orEmpty().intersect(model.rows.filter { it.task == null }.map { it.value }.toSet()).size)
                }
            }
            fun P.choice(name: String, first: String, values: List<Pair<String, String>>) = label {
                +message("bulk.$name")
                +" "
                select {
                    this.name = name
                    option {
                        value = ""
                        +message(first)
                    }
                    for ((value, text) in values) {
                        option {
                            this.value = value
                            if (name == "milestone" && model.filled?.milestone == value) selected = true
                            +text
                        }
                    }
                }
                +" "
            }
            fun P.field(name: String) = label {
                +message("edit.$name")
                +" "
                input(type = InputType.text, name = name)
                +" "
            }
            if (model.filled != null) note {
                +message("insights.filled")
                if (model.pageCount > 1) +" ${message("bulk.first")}"
                +" "
                a(href = INSIGHTS_PAGE) { +message("insights.back") }
            }
            fieldSet {
                p {
                    choice("milestone", "edit.unchanged", listOf(REMOVE_MILESTONE to message("bulk.removeMilestone")) + written.flatMap { it.milestones }.distinct().map { it to it })
                    field("addLabels")
                    field("removeLabels")
                }
                if (written.any { it.themes != null }) {
                    val known = written.flatMap { one -> one.themes?.let { themes -> one.cached.flatMap { themeNames(it, themes.prefix, themes.separator) } }.orEmpty() }.distinct().sorted().map { it to it }
                    p {
                        choice("addTheme", "bulk.none", known)
                        choice("removeTheme", "bulk.none", known)
                    }
                }
                if (model.pageCount > 1) p {
                    // One field that names them all: a form has 1,000 fields at most, and a box for each would weigh as much as the list (backlog R24).
                    val listed = model.order.items.filter { it.of.writes }
                    label {
                        input(type = InputType.checkBox, name = "listed") {
                            id = "select-list"
                            value = listed.joinToString(" ") { it.value }
                            attributes["data-text"] = message("bulk.count.listed", listed.size)
                        }
                        +" ${message("bulk.listed", listed.size)}"
                    }
                    under { +message("bulk.listed.without") }
                }
                p { button(type = ButtonType.submit) { +message("bulk.apply") } }
            }
        }
    }
    model.taking?.shared(this)
    if (written.isEmpty()) {
        list()
        return pagesOfTheList(model)
    }
    form(action = address(filter, "/work-items/bulk", model.page).let { if (model.filled == null) it else it.fromInsights() }, method = FormMethod.post) {
        id = "work-items"
        list()
    }
    pagesOfTheList(model)
    script { unsafe { +BULK_SCRIPT } }
}

/** The navigation between the pages of the list (backlog R24), when it has several. */
private fun FlowContent.pagesOfTheList(model: Inventory) {
    val (page, last) = model.page to model.pageCount
    if (last == 1) return
    nav("subtabs") {
        id = PAGES_PLACE
        attributes["aria-label"] = message("pages.name")
        fun UL.to(number: Int, text: String) = li {
            a(href = model.pageAddress(number)) {
                if (number == page) attributes["aria-current"] = "page"
                +text
            }
        }
        ul {
            if (page > 1) {
                to(1, message("pages.first"))
                to(page - 1, message("pages.previous"))
            }
            to(page, message("pages.current", page, last))
            if (page < last) {
                to(page + 1, message("pages.next"))
                to(last, message("pages.last"))
            }
        }
    }
}

/** Whether who reads may pick a tracker that the profile keeps out of the page of the work items (product R48): not in a shared view, which shows what the profile put there. */
internal fun Viewer?.picks(): Boolean = this?.shared != true && mayRead("/work-items")

/** The link to the open work items of the tracker [name] alone, which the page of the work items lists for who picks it (product R48). */
internal fun FlowOrPhrasingContent.openItemsLink(name: String, text: String, label: String? = null) = a(href = address(BacklogFilter(WorkItemState.OPEN, trackers = listOf(name)))) {
    if (label != null) attributes["aria-label"] = label
    +text
}

/** The filters of the list (backlog R2), [on] of them beside the state: on a phone their fields are folded under a box that says so (application-theme R30). */
private fun FlowContent.filterForm(model: Inventory, on: Int) = form(action = "/work-items", method = FormMethod.get) {
    fun choice(name: String, current: String?, values: List<Pair<String, String>>) = label {
        +message("filter.$name")
        +" "
        select {
            this.name = name
            option {
                value = ""
                +message("filter.all")
            }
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
    // The Enter key in the search sends the form as its first submit button would: this one keeps the state, where
    // the first segment would drop it.
    button(type = ButtonType.submit, name = "state") {
        hidden = true
        value = stateWord(model.filter.state)
    }
    if (model.filter.soonest) hiddenInput(name = "order") { value = SOONEST }
    // The counts of the row: what each state would list with the other filters as they are.
    val others = model.shown.flatMap { filterBacklog(it.cached, model.filter.copy(state = null), it.tracked) }
    if (model.shown.any { !it.aside }) div("segmented") {
        role = "group"
        attributes["aria-label"] = message("filter.state")
        val states = listOf(WorkItemState.OPEN to others.count { it.state == WorkItemState.OPEN }, WorkItemState.CLOSED to others.count { it.state == WorkItemState.CLOSED }, null to others.size)
        for ((state, count) in states) {
            button(type = ButtonType.submit, name = "state") {
                value = stateWord(state)
                attributes["aria-pressed"] = "${state == model.filter.state}"
                +(state?.let { message("filter.state.${it.word()}") } ?: message("filter.state.all"))
                +" "
                span(MONO) { +"$count" }
            }
        }
    }
    // Without a name, the box is no field of the form: the address does not say that it is ticked.
    input(type = InputType.checkBox, classes = "filters-box") { id = "filters-box" }
    label("filters-name") {
        htmlFor = "filters-box"
        +message("filter.fold")
        if (on > 0) {
            +" "
            chip(message("filter.fold.on", on))
        }
    }
    run {
        choice("milestone", model.filter.milestone, model.cached.mapNotNull { it.milestone?.takeIf(String::isNotEmpty) }.distinct().sorted().map { it to it })
        choice("label", model.filter.label, model.cached.flatMap { it.labels }.distinct().sorted().map { it to it })
        choice("type", model.filter.type?.word(), listOf("development", "tracked").map { it to message("type.$it") })
        trackerFilter(model.names, model.filter.trackers, model.aside)
        // The search and the button that sends it wrap as one (application-theme R19).
        span("filters-send") {
            input(InputType.search, name = "search") {
                value = model.filter.search.orEmpty()
                placeholder = message("filter.search.hint")
                attributes["aria-label"] = message("filter.search.label")
            }
            // "Filter" keeps the state that the row shows as pressed.
            button(type = ButtonType.submit, name = "state") {
                value = stateWord(model.filter.state)
                +message("filter.submit")
            }
        }
    }
}

/**
 * The state of a work item as its row says it (backlog R4, R5): "closed" in green; for an open item its workflow
 * states among [states], as the profile writes them and in the order of the workflow, "missing" when it has none,
 * or "open" when the profile names no workflow state, or does not [ask] for one.
 */
internal fun FlowOrPhrasingContent.itemState(item: WorkItem, states: List<String>?, ask: Boolean = true) {
    when {
        item.state != WorkItemState.OPEN -> chip(message("state.closed"), "done")
        states.isNullOrEmpty() -> chip(message("state.open"))
        else -> {
            val own = states.filter { state -> item.labels.any { it.trim().equals(state, ignoreCase = true) } }
            if (own.isEmpty()) (if (ask) chip(message("backlog.missing"), "short") else chip(message("state.open"))) else span("chips") { own.forEach { valueChip(it) } }
        }
    }
}

/** The mark of a row listed under its parent (backlog R20): the caption of the title says it in words. */
private fun FlowContent.childMark() = span {
    attributes["aria-hidden"] = "true"
    // A no-break space: the mark stays on the line of the number in a narrow column.
    +"↳\u00A0"
}

/** How the last refresh read the hierarchy of the [tracker] of that name (backlog R21): its counts, with the children of a parent [elsewhere], or what stopped it. */
private fun FlowContent.hierarchyLine(hierarchy: Hierarchy, tracker: String?, elsewhere: Int) = p(SECONDARY.takeIf { hierarchy.failure == null && hierarchy.commentsFailure == null }) {
    if (tracker != null) {
        span(MONO) { +tracker }
        +" "
    }
    if (hierarchy.failure != null) {
        chip(message("hierarchy.unread"), "watch")
        +" "
        +message("hierarchy.failure", hierarchy.failure.orEmpty())
        return@p
    }
    +message("hierarchy.status", hierarchy.read, hierarchy.parents.size + elsewhere, hierarchy.tasks.values.sumOf { it.size })
    hierarchy.commentsFailure?.let {
        +" "
        chip(message("hierarchy.commentsUnread"), "watch")
        +" "
        +message("hierarchy.commentsFailure", it)
    }
}

/** The hygiene panel (backlog R6) over the trackers [shown] (product R43), absent when the filtered list has no open item. */
private fun FlowContent.hygiene(shown: List<BacklogModel>) {
    val open = shown.sumOf { one -> one.items.count { it.state == WorkItemState.OPEN } }
    if (open == 0) return
    // The window and the length are those of the product: no tracker changes them (product R5).
    val staleDays = shown.first().of.profile.backlog.staleDays
    val stale = shown.flatMap { one -> one.hygiene.stale.map { one.of to it } }.take(shown.first().of.profile.backlog.listLength)
    val all = shown.map { it.hygiene }
    val hygiene = Hygiene(all.sumOf { it.noMilestone }, all.sumOf { it.noAssignee }, all.sumOf { it.noLabel }, all.sumOf { it.staleCount }, stale.map { it.second })
    fold("hygiene", message("hygiene.heading"), message("hygiene.holds", hygiene.noMilestone, hygiene.noAssignee, hygiene.noLabel, hygiene.staleCount, staleDays)) {
        p { +message("hygiene.counts", open, hygiene.noMilestone, hygiene.noAssignee, hygiene.noLabel, hygiene.staleCount, staleDays) }
        if (stale.isNotEmpty()) {
            ul {
                for ((of, item) in stale) {
                    li {
                        linked("${of.ref(item.number)}", item.webUrl)
                        +" ${item.title} · ${message("hygiene.stale", item.updatedAt!!.take(10))}"
                    }
                }
            }
            if (hygiene.staleCount > hygiene.stale.size) p { +message("hygiene.more", hygiene.staleCount - hygiene.stale.size) }
        }
    }
}
