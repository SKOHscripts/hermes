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
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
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
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.br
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
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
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

/** The hygiene window, in days, until it is a setting (backlog § Business rules). */
internal const val STALE_DAYS = 30

/** A row of the inventory (backlog R4, R20): a work item of the cache, or one of its tasks, which is only read. */
private class InventoryRow(val item: WorkItem, val task: ChildTask? = null)

/** What the page of work items shows (backlog R1 to R6): no card of figures, the counts are on the segments of the state and above the list (R3). */
private class BacklogModel(
    val profile: Profile,
    val notice: Said?,
    val refreshedAt: String?,
    val cached: List<WorkItem>,
    val filter: BacklogFilter,
    val items: List<WorkItem>,
    val hygiene: Hygiene,
    /** The titles of the open cached milestones. */
    val milestones: List<String>,
    /** The dashboard of the release the filter names, when it names one that exists (forecast R17). */
    val dashboard: VersionDashboard? = null,
    /** The team flow (forecast R24). */
    val flow: TeamFlow? = null,
    /** The panels of the dependencies, over the whole cache (dependencies R37, R39). */
    val dependencies: DependencyPanels? = null,
    /** The numbers of the work items that a link names (backlog R18). */
    val tracked: Set<Long> = emptySet(),
    /** What the last refresh read of the hierarchy (backlog R19); `null` when none read it. */
    val hierarchy: Hierarchy? = null,
    /** Whether HERMES writes to the tracker: without it, no form that would (product R7). */
    val writes: Boolean = true,
)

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
)

/** The value of `state` that lists every work item (backlog R2): without it a page lists the open ones. */
private const val ALL_STATES = "all"

private fun WorkItemState.word() = if (this == WorkItemState.OPEN) "open" else "closed"

/** The value of `state` in an address, for the state of a filter (backlog R2). */
private fun stateWord(state: WorkItemState?) = state?.word() ?: ALL_STATES

private fun ItemType.word() = if (this == ItemType.TRACKED_REQUEST) "tracked" else "development"

/**
 * The numbers of the work items that a link names (backlog R18). Links that cannot be read name none: this page only
 * reads them, and the page of the links is the one that says what is wrong with them.
 */
private fun trackedNumbers(store: LocalStore, delivery: DeliveryTrackerSettings): Set<Long> =
    runCatching { LinkStore(store, delivery).all() }.getOrDefault(emptyList()).flatMap { it.workItems }.toSet()

/** [path] with the filters of [filter] as its query; the open items are what an address without a state lists, so only another state is said (backlog R2). */
internal fun address(filter: BacklogFilter, path: String = "/work-items"): String {
    val query = listOfNotNull(
        filter.state.let { state -> if (state == WorkItemState.OPEN) null else "state" to stateWord(state) }, filter.milestone?.let { "milestone" to it }, filter.label?.let { "label" to it }, filter.type?.let { "type" to it.word() },
        filter.search?.let { "search" to it },
    ).formUrlEncode()
    return if (query.isEmpty()) path else "$path?$query"
}

/**
 * The page of work items and its export (backlog R1 to R7), read from the cache of [profile]'s project in [store],
 * with the redirect of `GET /` and the answer to any path that no page answers (skeleton R11).
 */
internal fun Application.backlogPage(profile: Profile, store: LocalStore, notice: Notice, writes: Boolean = true, today: () -> LocalDate = LocalDate::now) {
    val delivery = profile.deliveryTracker
    routing {
        get("/work-items") {
            val filter = call.request.queryParameters.backlogFilter()
            val day = today().toString()
            val (cached, milestones, refreshedAt) = withContext(Dispatchers.IO) {
                Triple(store.workItems(delivery.apiUrl, delivery.project), store.milestones(delivery.apiUrl, delivery.project), store.refreshTime(delivery))
            }
            val tracked = withContext(Dispatchers.IO) { trackedNumbers(store, delivery) }
            val items = filterBacklog(cached, filter, tracked)
            // The forecast of the dashboard is computed off the request thread (forecast § Non-functional requirements).
            val dashboard = filter.milestone?.let { release ->
                val (durations, snapshots, historyReadAt) = withContext(Dispatchers.IO) {
                    Triple(
                        store.stateDurations(delivery.apiUrl, delivery.project), store.releaseSnapshots(delivery.apiUrl, delivery.project, release),
                        store.historyReadAt(delivery.apiUrl, delivery.project),
                    )
                }
                withContext(Dispatchers.Default) { versionDashboard(profile, release, cached, milestones, kotlinx.datetime.LocalDate.parse(day), durations, historyReadAt != null, snapshots) }
            }
            val model = BacklogModel(
                profile, notice.take(), refreshedAt, cached, filter, items, backlogHygiene(items, day, STALE_DAYS), milestones.filter { it.open }.map { it.title }, dashboard,
                withContext(Dispatchers.Default) { teamFlow(profile, cached, items, kotlinx.datetime.LocalDate.parse(day)) },
                withContext(Dispatchers.Default) { dependencyPanels(cached, profile.dependencies, profile.deliveryTracker.workItemLink) },
                tracked,
                withContext(Dispatchers.IO) { store.hierarchy(delivery) },
                writes,
            )
            call.respondHtml {
                pageHead(message("backlog.title"))
                page("/work-items", call.viewer, WIDE) { backlog(model) }
            }
        }
        get("/work-items.csv") {
            val filter = call.request.queryParameters.backlogFilter()
            val tracked = withContext(Dispatchers.IO) { trackedNumbers(store, delivery) }
            val items = withContext(Dispatchers.IO) { filterBacklog(store.workItems(delivery.apiUrl, delivery.project), filter, tracked) }
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"work-items.csv\"")
            // The byte-order mark tells a spreadsheet that the file is UTF-8.
            val format = profile.dependencies?.sectionFormat(profile.deliveryTracker.workItemLink)
            val rows = backlogCsvRows(items, tracked) { item -> format?.let { declaredBlockers(item.description, it) } }
            call.respondText("\uFEFF" + csv(rows), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
        }
        // Any other path, or another method: 404.
        route("{...}") {
            handle { call.respond(HttpStatusCode.NotFound) }
        }
    }
}

private fun MAIN.backlog(model: BacklogModel) {
    val delivery = model.profile.deliveryTracker
    pageTitle(
        message("backlog.heading"),
        line = {
            +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
            refreshed(model.refreshedAt)
        },
    ) {
        refreshButton("/work-items")
        if (model.cached.isNotEmpty()) a(href = address(model.filter, "/work-items.csv"), classes = LINK_BUTTON) { +message("backlog.export") }
    }
    lastNotice(model.notice)
    if (model.cached.isEmpty()) {
        p { +message("backlog.empty") }
        return
    }
    val filter = model.filter
    filterForm(model)
    // The state is a filter to drop when it widens the list: the page opens on the open items (backlog R2).
    val active = listOfNotNull(
        if (filter.state == WorkItemState.OPEN) null else Triple("filter.state", message(if (filter.state == null) "filter.all" else "state.closed"), filter.copy(state = WorkItemState.OPEN)),
        filter.milestone?.let { Triple("filter.milestone", it, filter.copy(milestone = null)) },
        filter.label?.let { Triple("filter.label", it, filter.copy(label = null)) },
        filter.type?.let { Triple("filter.type", message("type.${it.word()}"), filter.copy(type = null)) },
        filter.search?.let { Triple("filter.search", it, filter.copy(search = null)) },
    )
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
    model.dashboard?.let { versionDashboard(it) }
    // Over the whole cache, whatever the filter (dependencies R37, R39).
    model.dependencies?.let { versionInversionAlert(it) }
    val openItems = model.items.count { it.state == WorkItemState.OPEN }
    if (model.flow != null || model.dependencies?.blocked?.isNotEmpty() == true || openItems > 0) {
        div("insights") {
            model.flow?.let { teamFlow(it) }
            model.dependencies?.let { dependencyPanel(it, withOrder = false) }
            hygiene(model)
        }
    }
    if (model.items.isEmpty()) {
        empty(message("backlog.noMatch"))
        return
    }
    model.hierarchy?.let { hierarchyLine(it) }
    // The count of the list among the work items of the cache, then the split between the two types (backlog R3).
    p(SECONDARY) {
        val whole = message("backlog.total", model.cached.size)
        +(if (model.items.size == model.cached.size) whole else message("backlog.total.part", model.items.size, whole))
        val counters = backlogCounters(model.items, model.tracked)
        if (counters.tracked > 0) +" · ${message("backlog.total.tracked", counters.tracked, counters.trackedPercent)}"
    }
    val milestones = model.milestones
    val themes = model.profile.dependencies?.themes
    // The dots of the themes come from the whole cache: a filter does not change the colour of a theme (application-theme R22).
    val dots = themeDots(model.cached, themes)
    val list: FlowContent.() -> Unit = {
        val hierarchy = model.hierarchy ?: Hierarchy()
        val order = inventoryOrder(model.items, hierarchy.parents)
        val addresses = model.cached.associate { it.number to it.webUrl }
        val scores = order.items.associate { it.number to completeness(it, model.profile.dependencies?.workflowStates, themes) }
        // Each item, then its tasks, which the cache does not hold: read only, without a box (backlog R20).
        val rows = order.items.flatMap { item -> listOf(InventoryRow(item)) + hierarchy.tasks[item.number].orEmpty().map { InventoryRow(item, it) } }
        fun column(name: String, kind: Kind, rank: Int? = null, head: (TH.() -> Unit)? = null, cell: FlowContent.(InventoryRow) -> Unit) =
            Column(message("backlog.column.$name"), kind, rank, head, cell = cell)
        // What a column says of an item; a task has its number, its title and its state only.
        fun ofItem(cell: FlowContent.(WorkItem) -> Unit): FlowContent.(InventoryRow) -> Unit = { row -> if (row.task == null) cell(row.item) }
        val states = model.profile.dependencies?.workflowStates
        val scale = model.profile.dependencies?.priorityScale
        // The labels that a column of their own says: a workflow state, a priority level, a theme (backlog R4).
        val said = order.items.associate { item ->
            item.number to item.labels.filter { label ->
                states?.any { it.equals(label.trim(), ignoreCase = true) } == true || scale?.any { it.equals(label.trim(), ignoreCase = true) } == true ||
                    (themes != null && label.startsWith(themes.prefix) && !label.substring(themes.prefix.length).startsWith(themes.separator) && label.length > themes.prefix.length)
            }.toSet()
        }
        // A value that an item lacks (backlog R5): "missing" where the completeness of an open item expects it, a dash that recedes elsewhere.
        fun FlowContent.lacking(item: WorkItem, value: String) {
            if (item.state == WorkItemState.OPEN && value in scores.getValue(item.number).missing) chip(message("backlog.missing"), "short") else absent()
        }
        val columns = listOfNotNull(
            Column(
                message("bulk.all"), Kind.CHECK,
                head = {
                    // Shown by the script that works it: without scripts each row has its own box.
                    input(type = InputType.checkBox) {
                        id = "select-all"
                        hidden = true
                        attributes["aria-label"] = message("bulk.all")
                    }
                },
                cell = ofItem { item ->
                    input(type = InputType.checkBox, name = "item") {
                        value = "${item.number}"
                        attributes["aria-label"] = message("bulk.select", "${item.number}")
                    }
                },
            ).takeIf { model.writes },
            column("item", Kind.KEY) { row ->
                if (row.task != null || order.children[row.item.number] != null) childMark()
                span(MONO) { if (row.task != null) linked("#${row.task.number}", row.task.webUrl) else linked("#${row.item.number}", row.item.webUrl) }
            },
            column("title", Kind.MAIN) { row ->
                val item = row.item
                if (row.task != null) {
                    +row.task.title
                    under { +message("hierarchy.taskOf"); +" "; linked("#${item.number}", item.webUrl) }
                } else {
                    // A tracked request says so before its title (backlog R4, R18).
                    if (itemType(item.number, model.tracked) == ItemType.TRACKED_REQUEST) {
                        chip(message("backlog.request"))
                        +" "
                    }
                    +item.title
                    order.children[item.number]?.let { parent -> under { +message("hierarchy.childOf"); +" "; linked("#$parent", addresses[parent]) } }
                    order.childCounts[item.number]?.let { under { +message("hierarchy.children", it) } }
                    hierarchy.lastComments[item.number]?.let { comment ->
                        val by = listOf(comment.author, comment.day).filter { it.isNotEmpty() }.joinToString(", ")
                        under { +(if (by.isEmpty()) message("hierarchy.lastComment.bare", comment.excerpt) else message("hierarchy.lastComment", by, comment.excerpt)) }
                    }
                }
            },
            column("state", Kind.STATE, 2) { row ->
                if (row.task != null) stateChip(row.task.open) else itemState(row.item, states)
            },
            scale?.let { levels ->
                column("priority", Kind.KEY, 3, cell = ofItem { item ->
                    val own = levels.filter { level -> item.labels.any { it.trim().equals(level, ignoreCase = true) } }
                    if (own.isEmpty()) {
                        lacking(item, "priority")
                    } else {
                        // The heading names the scope: the value alone, the whole label in its title (application-theme R21).
                        span(MONO) {
                            title = own.joinToString(", ")
                            +own.joinToString(", ", transform = ::labelValue)
                        }
                    }
                })
            },
            themes?.let {
                column("theme", Kind.TEXT, 4, cell = ofItem { item ->
                    val own = themeNames(item, themes.prefix, themes.separator)
                    // One theme a line, each after its dot (application-theme R22).
                    if (own.isEmpty()) lacking(item, "theme") else own.forEach { name -> span("line") { span(dots?.of(name)) { +name } } }
                })
            },
            column("milestone", Kind.KEY, 3, cell = ofItem { item -> item.milestone?.takeIf(String::isNotEmpty)?.let { span(MONO) { +it } } ?: lacking(item, "milestone") }),
            column("assignee", Kind.TEXT, 4, cell = ofItem { item -> if (item.assignees.isEmpty()) lacking(item, "assignee") else +item.assignees.joinToString(", ") }),
            column("otherLabels", Kind.LABELS, 5, cell = ofItem { item ->
                val others = item.labels.filterNot { it in said.getValue(item.number) }
                if (others.isEmpty()) lacking(item, "labels") else span("chips") { for (label in others) labelChip(label, themes?.prefix, dots?.ofLabel(label)) }
            }),
            column("updated", Kind.DATE, 5, cell = ofItem { item -> item.updatedAt?.take(10)?.let { span(MONO) { +it } } }),
            column("edit", Kind.ACTIONS, 2, cell = ofItem { item ->
                if (item.state == WorkItemState.OPEN) a(href = address(filter, "/work-items/${item.number}/edit")) { rowAction(message("backlog.column.edit"), message("backlog.edit", "${item.number}")) }
            }).takeIf { model.writes },
        )
        dataTable(columns, rows, caption = message("backlog.caption", delivery.project))
        // The form of the selection: a folded panel that stays at the bottom of the window while the list scrolls (backlog R11, application-theme R28).
        if (model.writes) details("fold stay") {
            summary {
                +message("bulk.heading")
                +" "
                // Without script the line says the page as it opens: nothing selected; the script keeps it up.
                span(SECONDARY) {
                    id = "selected-count"
                    attributes["data-text"] = message("bulk.count")
                    +message("bulk.count", 0)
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
            fieldSet {
                p {
                    choice("milestone", "edit.unchanged", listOf(REMOVE_MILESTONE to message("bulk.removeMilestone")) + milestones.map { it to it })
                    field("addLabels")
                    field("removeLabels")
                }
                if (themes != null) {
                    val known = model.cached.flatMap { themeNames(it, themes.prefix, themes.separator) }.distinct().sorted().map { it to it }
                    p {
                        choice("addTheme", "bulk.none", known)
                        choice("removeTheme", "bulk.none", known)
                    }
                }
                p { button(type = ButtonType.submit) { +message("bulk.apply") } }
            }
        }
    }
    if (!model.writes) return list()
    form(action = address(filter, "/work-items/bulk"), method = FormMethod.post) { list() }
    script { unsafe { +BULK_SCRIPT } }
}

private fun FlowContent.filterForm(model: BacklogModel) = form(action = "/work-items", method = FormMethod.get) {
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
    // The counts of the row: what each state would list with the other filters as they are.
    val others = filterBacklog(model.cached, model.filter.copy(state = null), model.tracked)
    div("segmented") {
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
    run {
        choice("milestone", model.filter.milestone, model.cached.mapNotNull { it.milestone?.takeIf(String::isNotEmpty) }.distinct().sorted().map { it to it })
        choice("label", model.filter.label, model.cached.flatMap { it.labels }.distinct().sorted().map { it to it })
        choice("type", model.filter.type?.word(), listOf("development", "tracked").map { it to message("type.$it") })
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
 * or "open" when the profile names no workflow ([states] is `null`).
 */
internal fun FlowOrPhrasingContent.itemState(item: WorkItem, states: List<String>?) {
    when {
        item.state != WorkItemState.OPEN -> chip(message("state.closed"), "done")
        states == null -> chip(message("state.open"))
        else -> {
            val own = states.filter { state -> item.labels.any { it.trim().equals(state, ignoreCase = true) } }
            if (own.isEmpty()) chip(message("backlog.missing"), "short") else span("chips") { own.forEach { valueChip(it) } }
        }
    }
}

/** The mark of a row listed under its parent (backlog R20): the caption of the title says it in words. */
private fun FlowContent.childMark() = span {
    attributes["aria-hidden"] = "true"
    // A no-break space: the mark stays on the line of the number in a narrow column.
    +"↳\u00A0"
}

/** How the last refresh read the hierarchy (backlog R21): its counts, or what stopped it. */
private fun FlowContent.hierarchyLine(hierarchy: Hierarchy) = p(SECONDARY.takeIf { hierarchy.failure == null && hierarchy.commentsFailure == null }) {
    if (hierarchy.failure != null) {
        chip(message("hierarchy.unread"), "watch")
        +" "
        +message("hierarchy.failure", hierarchy.failure.orEmpty())
        return@p
    }
    +message("hierarchy.status", hierarchy.read, hierarchy.parents.size, hierarchy.tasks.values.sumOf { it.size })
    hierarchy.commentsFailure?.let {
        +" "
        chip(message("hierarchy.commentsUnread"), "watch")
        +" "
        +message("hierarchy.commentsFailure", it)
    }
}

/** The hygiene panel (backlog R6), absent when the filtered list has no open item. */
private fun FlowContent.hygiene(model: BacklogModel) {
    val open = model.items.count { it.state == WorkItemState.OPEN }
    if (open == 0) return
    val hygiene = model.hygiene
    fold(message("hygiene.heading"), message("hygiene.holds", hygiene.noMilestone, hygiene.noAssignee, hygiene.noLabel, hygiene.staleCount, STALE_DAYS)) {
        p { +message("hygiene.counts", open, hygiene.noMilestone, hygiene.noAssignee, hygiene.noLabel, hygiene.staleCount, STALE_DAYS) }
        if (hygiene.stale.isNotEmpty()) {
            ul {
                for (item in hygiene.stale) {
                    li {
                        linked("#${item.number}", item.webUrl)
                        +" ${item.title} · ${message("hygiene.stale", item.updatedAt!!.take(10))}"
                    }
                }
            }
            if (hygiene.staleCount > hygiene.stale.size) p { +message("hygiene.more", hygiene.staleCount - hygiene.stale.size) }
        }
    }
}
