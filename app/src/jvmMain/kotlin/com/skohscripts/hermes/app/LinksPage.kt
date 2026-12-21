package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.links.LinkFilters
import com.skohscripts.hermes.core.links.LinkRow
import com.skohscripts.hermes.core.links.LinkStats
import com.skohscripts.hermes.core.links.LinkWrites
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.SyncResult
import com.skohscripts.hermes.core.links.afterWrites
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.discoverSubRequests
import com.skohscripts.hermes.core.links.groupRows
import com.skohscripts.hermes.core.links.linkRow
import com.skohscripts.hermes.core.links.linkStats
import com.skohscripts.hermes.core.links.syncLinks
import com.skohscripts.hermes.core.links.writeWorkItems
import com.skohscripts.hermes.core.links.workItemIds
import com.skohscripts.hermes.core.links.NOT_RATED
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.priorities.weightedMean
import com.skohscripts.hermes.core.priorities.wholePriority
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.http.parseQueryString
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import kotlinx.html.details
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.select
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.textInput
import kotlinx.html.ul
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * The links of a project in the local store (links R1), in the order of the request numbers.
 * shortcut: one JSON text among the project's settings; make it a table when a query must filter links in SQL or
 * when a project passes a few thousand links.
 */
internal class LinkStore(private val store: LocalStore, private val delivery: DeliveryTrackerSettings) {
    private val changing = Mutex()

    /** Throws when the kept text cannot be read: an empty list would let the next change erase the links. */
    fun all(): List<RequestLink> =
        store.setting(delivery.apiUrl, delivery.project, "links")?.let { Json.decodeFromString<List<RequestLink>>(it) }.orEmpty().sortedBy { it.request }

    /** Keeps what [change] makes of the links, one change at a time; `null` keeps them as they are and answers false. */
    suspend fun change(change: (List<RequestLink>) -> List<RequestLink>?): Boolean = changing.withLock {
        withContext(Dispatchers.IO) {
            val changed = change(all()) ?: return@withContext false
            store.saveSetting(delivery.apiUrl, delivery.project, "links", Json.encodeToString(changed))
            true
        }
    }
}

/**
 * The sync of the requests of [profile]'s project (links R8 to R14), shared by the pages that start it: it reads the
 * requests from [requests], `null` without the tracker's key (links R7), then writes the labels and the related marks
 * of their work items through [tracker].
 */
internal class LinkSync(
    private val profile: Profile,
    private val store: LocalStore,
    val requests: RequestTracker? = null,
    err: (String) -> Unit = {},
    private val tracker: DeliveryTracker? = null,
    private val journal: Journal? = null,
) {
    val links = LinkStore(store, profile.deliveryTracker)
    val failed = { message: String -> err("sync: $message") }
    private val syncing = Mutex()
    private val rules = LinkWrites(
        solvableState = profile.workQueues?.solvableState,
        solvableStatuses = profile.requestTracker?.solvableStatuses.orEmpty(),
        workflowStates = profile.dependencies?.let { it.workflowStates + listOfNotNull(it.blockedLabel) }.orEmpty(),
        versionLabelPrefix = profile.requestTracker?.versionLabelPrefix,
        relatedLinks = profile.requestTracker?.relatedLinks ?: true,
        stakeholders = profile.stakeholders,
        steeringBlock = profile.priorities?.steeringBlock,
        steeringMarkers = profile.dependencies?.steeringMarkers?.let { Markers(it.start, it.end) },
        requestAddress = profile.dependencies?.requestAddress,
        arbitrateLabel = profile.priorities?.arbitrateLabel,
        divergenceThreshold = profile.priorities?.divergenceThreshold ?: 2,
    )

    /**
     * One sync, after the one that runs, of every link or of the link of [only] (links R20); the sentence of its
     * notice (links R8, R14). Its entries go to the run [entries], or to a run of its own (history R1, R2).
     */
    suspend fun run(requests: RequestTracker, only: Long? = null, entries: Journal.Run? = null): String = when {
        entries != null || journal == null -> sync(requests, only, entries)
        else -> journal.record("links") { sync(requests, only, it) }
    }

    /**
     * What a sync of every link would do, with nothing sent and nothing saved (links R24): the requests are read, the
     * writes on the work items are kept by [planning], and the links are answered as read. A failure is told to [failed].
     */
    suspend fun plan(requests: RequestTracker, planning: PlanningTracker, failed: (String) -> Unit): SyncResult {
        val now = Instant.now()
        val before = withContext(Dispatchers.IO) { links.all() }
        val result = syncLinks(before, requests, profile.requestTracker?.followedFields.orEmpty(), now.toString(), failed)
        writeWorkItems(result.links, planning, rules, failed, null, localTime(now))
        return result
    }

    private suspend fun sync(requests: RequestTracker, only: Long?, entries: Journal.Run?): String {
        val delivery = profile.deliveryTracker
        val failed = { message: String ->
            this.failed(message)
            entries?.error(message)
            Unit
        }
        val (result, writes) = syncing.withLock {
            val before = withContext(Dispatchers.IO) { links.all() }
            val now = Instant.now().toString()
            val result = syncLinks(before, requests, profile.requestTracker?.followedFields.orEmpty(), now, failed, only)
            if (entries != null) {
                val known = before.associateBy { it.request }
                // The time of the last sync moves when the data of the request changed, or at its first sync (links R8).
                for (link in result.links.filter { it.syncedAt == now }) entries.ok(requestChange(known[link.request], link), request = link.request)
            }
            val items = only?.let { id -> result.links.firstOrNull { it.request == id }?.workItems.orEmpty().toSet() }
            val writes = tracker?.let { writeWorkItems(result.links, it, rules, failed, items, localTime(Instant.parse(now))) }
            if (writes != null) {
                withContext(Dispatchers.IO) {
                    val cached = if (entries == null) emptyMap() else store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
                    for (written in writes.written) {
                        entries?.ok(itemChange(cached[written.number], written), item = written.number)
                        store.saveWorkItem(delivery.apiUrl, delivery.project, written, profile.tracking())
                    }
                }
            }
            val synced = result.links.map { if (writes == null) it else it.afterWrites(writes, now) }.associateBy { it.request }
            // The sync waited for the tracker outside the list's mutex: what a form did meanwhile wins (links R8).
            links.change { current ->
                val kept = current.map { link -> synced[link.request]?.copy(workItems = link.workItems, reviews = link.reviews, arbitration = link.arbitration) ?: link }
                val known = before.map { it.request } + current.map { it.request }
                kept + synced.values.filter { leaf -> leaf.request !in known && current.any { it.request == leaf.parent } }
            }
            result to writes
        }
        val written = writes?.let { " " + message("links.written", "${it.written.size}", "${it.related}", "${it.errors.size}") }.orEmpty()
        return message("links.synced", result.read, result.failed, result.discovered) + written
    }
}

/** What a sync changed in a request (history R2): its first sync, its status and its version, or anything else. */
private fun requestChange(before: RequestLink?, after: RequestLink): String {
    if (before?.syncedAt == null) return message("history.request.first", after.status)
    val changes = listOfNotNull(
        message("history.request.status", before.status, after.status).takeIf { before.status != after.status },
        message("history.request.version", before.version ?: "-", after.version ?: "-").takeIf { before.version != after.version },
    )
    return if (changes.isEmpty()) message("history.request.other") else changes.joinToString("; ", postfix = ".").replaceFirstChar(Char::uppercase)
}

/** What a sync wrote on a work item (history R2), against what the cache held of it. */
internal fun itemChange(before: WorkItem?, after: WorkItem): String {
    if (before == null) return message("history.item.updated")
    val changes = listOfNotNull(
        (after.labels - before.labels.toSet()).takeIf { it.isNotEmpty() }?.let { message("history.item.added", it.joinToString(", ")) },
        (before.labels - after.labels.toSet()).takeIf { it.isNotEmpty() }?.let { message("history.item.removed", it.joinToString(", ")) },
        message("history.item.description").takeIf { before.description != after.description },
    )
    return if (changes.isEmpty()) message("history.item.updated") else changes.joinToString("; ", postfix = ".").replaceFirstChar(Char::uppercase)
}

/** The filters and the view that `GET /links` reads from its address (links R18, R19). */
internal data class LinkQuery(val filters: LinkFilters = LinkFilters(), val byVersion: Boolean = false) {
    /** The query string that gives this view again, empty for the whole list by batch. */
    val query: String
        get() = Parameters.build {
            filters.batches.forEach { append("batch", it) }
            filters.statuses.forEach { append("status", it) }
            filters.versions.forEach { append("version", it) }
            filters.myPriorities.forEach { append("mine", it) }
            if (filters.remainingOnly) append("remaining", "1")
            if (filters.resolvedOnly) append("resolved", "1")
            if (filters.driftOnly) append("drift", "1")
            if (filters.withoutWorkItem) append("unlinked", "1")
            if (byVersion) append("view", "version")
        }.formUrlEncode()
    val address: String get() = if (query.isEmpty()) "/links" else "/links?$query"

    fun with(filters: LinkFilters) = copy(filters = filters).address
}

internal fun Parameters.linkQuery(): LinkQuery {
    fun values(name: String) = getAll(name).orEmpty().filter(String::isNotEmpty)
    fun flag(name: String) = !this[name].isNullOrEmpty()
    val filters = LinkFilters(
        values("batch"), values("status"), values("version"), values("mine"),
        remainingOnly = flag("remaining"), resolvedOnly = flag("resolved"), driftOnly = flag("drift"), withoutWorkItem = flag("unlinked"),
    )
    return LinkQuery(filters, this["view"] == "version")
}

/** The address of the list as the form's hidden field `back` describes it: read as filters, so never another place (links R18). */
private fun Parameters.back(): String = parseQueryString(this["back"].orEmpty()).linkQuery().address

/**
 * The page of the links between requests and work items (links R3 to R6, R10), their dashboard (links R16 to R19),
 * and the buttons of their [sync], whole or of one link (links R20).
 */
internal fun Application.linksPage(
    profile: Profile,
    store: LocalStore,
    notice: Notice,
    sync: LinkSync = LinkSync(profile, store),
    now: () -> Instant = Instant::now,
    share: ShareLink? = null,
) {
    val delivery = profile.deliveryTracker
    val links = sync.links
    val requests = sync.requests
    val failed = sync.failed
    val configured = profile.requestTracker != null
    val stakeholders = profile.stakeholders
    val owner = stakeholders.first { it.owner }.id

    /** Links the leaves of [request] when it is given (links R9); the sentence that goes after the form's notice. */
    suspend fun discovered(request: Long?): String {
        if (requests == null || request == null) return ""
        val all = withContext(Dispatchers.IO) { links.all() }
        val found = discoverSubRequests(all, all.filter { it.request == request }, requests, failed)
        if (found.isEmpty()) return ""
        links.change { current -> current + found.filter { leaf -> current.none { it.request == leaf.request } } }
        return " " + message("links.discovered", found.joinToString(", ") { "#${it.request}" })
    }

    routing {
        get("/links") {
            val (recorded, cached) = withContext(Dispatchers.IO) {
                (if (configured) links.all() else emptyList()) to store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
            }
            val importedAt = withContext(Dispatchers.IO) { store.importedAt(profile) }
            // Shown to who gives nothing they do not have (exports-and-sharing R12).
            val shareAddress = call.viewer.let { viewer -> if (viewer == null || (!viewer.shared && viewer.permissions.containsAll(SHARED_RIGHTS))) withContext(Dispatchers.IO) { share?.address(call) } else null }
            val shown = notice.take()
            val query = call.request.queryParameters.linkQuery()
            val closed = cached.values.filter { it.state == WorkItemState.CLOSED }.map { it.number }.toSet()
            val rows = recorded.map { linkRow(it, closed, stakeholders) }
            val listed = dashboardRows(rows, query.filters)
            call.respondHtml {
                pageHead(message("links.pageTitle"))
                body {
                    pagesNav("/links", call.viewer)
                    h1 { +message("links.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    if (!configured) {
                        p { +message("links.noTracker") }
                        return@body
                    }
                    if (requests == null) {
                        p { +message("links.noKey") }
                    } else {
                        form(action = "/links/sync", method = FormMethod.post) {
                            p { button(type = ButtonType.submit) { +message("links.sync") } }
                        }
                    }
                    h2 { +message("links.new") }
                    form(action = "/links", method = FormMethod.post) {
                        p {
                            label {
                                +message("links.request")
                                +" "
                                input(type = InputType.number, name = "request") {
                                    min = "1"
                                    required = true
                                }
                            }
                            +" "
                            workItemsField("")
                            +" "
                            ratingFields(null)
                            button(type = ButtonType.submit) { +message("links.record") }
                        }
                        p { +message("links.projectHint", delivery.project) }
                    }
                    workbookSection(profile, importedAt, query.query, now())
                    exportsSection(query.query)
                    shareAddress?.let { address -> p { a(href = address + if (query.query.isEmpty()) "" else "?${query.query}") { +message("share.thisView") } } }
                    if (recorded.isEmpty()) {
                        p { +message("links.empty") }
                        return@body
                    }
                    counts(linkStats(rows), query)
                    filterForm(rows, query)
                    if (!query.filters.none) {
                        p {
                            +message("links.shown", "${listed.size}", "${rows.size}")
                            +" "
                            a(href = query.with(LinkFilters())) { +message("links.all") }
                        }
                    }
                    if (listed.isEmpty()) p { +message("links.noMatch") }
                    for ((name, group) in groupRows(listed, query.byVersion)) {
                        val caption = message("links.group", name ?: message(if (query.byVersion) "links.noVersion" else "links.noBatch"), group.size)
                        linkTable(group, caption, cached, profile.dependencies?.requestAddress, query.query, requests != null, stakeholders)
                    }
                }
            }
        }
        post("/links") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (!configured) return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val request = form["request"]?.trim()?.toLongOrNull()?.takeIf { it > 0 }
            val rated = form.rated(RequestLink(request ?: 0), owner)
            if (request == null) {
                notice.set(message("links.noRequest"))
            } else if (rated == null) {
                notice.set(message("links.badPriority"))
            } else {
                val workItems = workItemIds(form["workItems"].orEmpty())
                val added = links.change { all -> if (all.any { it.request == request }) null else all + rated.copy(workItems = workItems) }
                notice.set(message(if (added) "links.recorded" else "links.exists", "$request") + discovered(request.takeIf { added && workItems.isNotEmpty() }))
            }
            call.seeOther("/links")
        }
        post("/links/{request}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()?.takeIf { configured }
            val form = call.receiveParameters()
            val workItems = workItemIds(form["workItems"].orEmpty())
            var hadNone = false
            var refused = false
            val changed = links.change { all ->
                val link = all.firstOrNull { it.request == request } ?: return@change null
                val rated = form.rated(link, owner)
                refused = rated == null
                hadNone = link.workItems.isEmpty()
                rated?.let { all.map { other -> if (other.request == request) it.copy(workItems = workItems) else other } }
            }
            if (refused) {
                notice.set(message("links.badPriority"))
                return@post call.seeOther(form.back())
            }
            if (!changed) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message("links.changed", "$request") + discovered(request.takeIf { hadNone && workItems.isNotEmpty() }))
            call.seeOther(form.back())
        }
        post("/links/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (requests == null) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(sync.run(requests))
            call.seeOther("/links")
        }
        post("/links/{request}/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()
            if (requests == null || withContext(Dispatchers.IO) { links.all() }.none { it.request == request }) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(sync.run(requests, request))
            call.seeOther(call.receiveParameters().back())
        }
        post("/links/{request}/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()?.takeIf { configured }
            val form = call.receiveParameters()
            val confirmed = form["confirm"] != null
            // Without the box the list is written back as it is: only the answer says whether the link exists.
            val known = links.change { all -> if (all.none { it.request == request }) null else all.filterNot { confirmed && it.request == request } }
            if (!known) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message(if (confirmed) "links.deleted" else "links.unconfirmed", "$request"))
            call.seeOther(form.back())
        }
    }
}

/**
 * [link] with the owner's rating and the arbitration that the form carries (collaborative-priorities R7, R8): a
 * field that is absent leaves its value, a blank one clears it, and `null` says a priority is no whole number of 0
 * or more.
 */
private fun Parameters.rated(link: RequestLink, owner: String): RequestLink? {
    val mine = link.reviews[owner] ?: Review()
    val priority = this["priority"].let { if (it == null) mine.priority else wholePriority(it).getOrElse { return null } }
    val arbitration = this["arbitration"].let { if (it == null) link.arbitration else wholePriority(it).getOrElse { return null } }
    val review = Review(priority, this["comment"]?.trim() ?: mine.comment)
    return link.copy(reviews = if (review == Review()) link.reviews - owner else link.reviews + (owner to review), arbitration = arbitration)
}

/** The fields of the owner's rating of [link], and of its arbitration when the link exists (collaborative-priorities R7, R8). */
private fun FlowContent.ratingFields(link: RequestLink?, owner: String = "") {
    fun FlowContent.number(name: String, value: Int?) = label {
        +message("links.$name")
        +" "
        input(type = InputType.number, name = name) {
            min = "0"
            value?.let { this.value = "$it" }
        }
    }
    val mine = link?.reviews?.get(owner)
    number("priority", mine?.priority)
    +" "
    label {
        +message("links.comment")
        +" "
        textInput(name = "comment") { value = mine?.comment.orEmpty() }
    }
    +" "
    if (link != null) {
        number("arbitration", link.arbitration)
        +" "
    }
}

private fun FlowContent.workItemsField(value: String) = label {
    +message("links.workItems")
    +" "
    input(type = InputType.text, name = "workItems") { if (value.isNotEmpty()) this.value = value }
}

/** The counts of every link, each a way into the list filtered to it (links R17). */
private fun FlowContent.counts(stats: LinkStats, query: LinkQuery) {
    fun FlowContent.count(text: String, filters: LinkFilters) {
        +" · "
        a(href = query.with(filters)) { +text }
    }
    p {
        +message("links.count.total", stats.total)
        count(message("links.count.resolved", "${stats.resolved}", "${stats.resolvedPercent}"), LinkFilters(resolvedOnly = true))
        count(message("links.count.remaining", "${stats.remaining}"), LinkFilters(remainingOnly = true))
        count(message("links.count.toClose", "${stats.toClose}"), LinkFilters(remainingOnly = true, resolvedOnly = true))
        count(message("links.count.drifts", stats.drifted), LinkFilters(driftOnly = true))
        count(message("links.count.unlinked", "${stats.withoutWorkItem}"), LinkFilters(withoutWorkItem = true))
    }
    if (stats.byVersion.isEmpty()) return
    p {
        for ((index, version) in stats.byVersion.withIndex()) {
            if (index > 0) +" · "
            a(href = query.with(LinkFilters(versions = listOf(version.version!!)))) {
                +message("links.count.version", version.version!!, "${version.remaining}", "${version.total}")
            }
        }
        stats.withoutVersion?.let { +" · ${message("links.count.version", message("links.noVersion"), "${it.remaining}", "${it.total}")}" }
    }
}

/** The form of the filters and of the view, with the current choice (links R18, R19). */
private fun FlowContent.filterForm(rows: List<LinkRow>, query: LinkQuery) = form(action = "/links", method = FormMethod.get) {
    fun FlowContent.choices(name: String, chosen: List<String>, value: (RequestLink) -> String?) = label {
        +message("links.filter.$name")
        +" "
        select {
            this.name = name
            multiple = true
            for (known in rows.mapNotNull { value(it.link)?.takeIf(String::isNotEmpty) }.distinct().sorted()) {
                option {
                    selected = known in chosen
                    +known
                }
            }
        }
        +" "
    }
    fun FlowContent.flag(name: String, set: Boolean) = label {
        input(type = InputType.checkBox, name = name) {
            value = "1"
            checked = set
        }
        +" ${message("links.filter.$name")} "
    }
    p {
        choices("batch", query.filters.batches) { it.batch }
        choices("status", query.filters.statuses) { it.status }
        choices("version", query.filters.versions) { it.version }
        label {
            +message("links.filter.mine")
            +" "
            select {
                name = "mine"
                multiple = true
                for (rating in rows.mapNotNull { it.myPriority }.distinct().sorted().map { "$it" } + NOT_RATED) {
                    option {
                        value = rating
                        selected = rating in query.filters.myPriorities
                        +(if (rating == NOT_RATED) message("links.notRated") else rating)
                    }
                }
            }
        }
        +" "
    }
    p {
        flag("remaining", query.filters.remainingOnly)
        flag("resolved", query.filters.resolvedOnly)
        flag("drift", query.filters.driftOnly)
        flag("unlinked", query.filters.withoutWorkItem)
        label {
            +message("links.filter.view")
            +" "
            select {
                name = "view"
                for (view in listOf("batch", "version")) {
                    option {
                        value = view
                        selected = (view == "version") == query.byVersion
                        +message("links.view.$view")
                    }
                }
            }
        }
        +" "
        button { +message("filter.submit") }
    }
}

/**
 * One table of links (links R10, R16); its forms come back to the view of [back], [canSync] gives each row its sync (links R20), and
 * [stakeholders] its ratings (collaborative-priorities R6).
 */
private fun FlowContent.linkTable(
    rows: List<LinkRow>,
    caption: String,
    cached: Map<Long, WorkItem>,
    requestAddress: String?,
    back: String,
    canSync: Boolean,
    stakeholders: List<Stakeholder>,
) = table {
    val owner = stakeholders.first { it.owner }.id
    caption { +caption }
    thead {
        tr {
            for (column in listOf("request", "status", "batch", "version", "fields", "synced", "workItems")) th(ThScope.col) { +message("links.column.$column") }
            for (stakeholder in stakeholders) th(ThScope.col) { +stakeholder.name }
            for (column in listOf("mean", "arbitration", "edit")) th(ThScope.col) { +message("links.column.$column") }
        }
    }
    tbody {
        for (row in rows) {
            val link = row.link
            tr {
                td {
                    linked("#${link.request}", requestAddress?.replace("{id}", "${link.request}"))
                    if (link.subject.isNotEmpty()) +" ${link.subject}"
                    link.parent?.let { +" · ${message("links.subRequest", "$it")}" }
                    link.error?.let { +" · ${message("links.error", it)}" }
                    val comments = stakeholders.mapNotNull { stakeholder -> link.reviews[stakeholder.id]?.comment?.takeIf(String::isNotEmpty)?.let { "${stakeholder.name}: $it" } }
                    if (comments.isNotEmpty()) ul { for (comment in comments) li { +comment } }
                }
                td {
                    +link.status
                    row.drift?.let { +" · ${message("links.drift.${it.name}")}" }
                }
                td { +link.batch }
                td { +link.version.orEmpty() }
                td {
                    +link.followed.entries.joinToString(" · ") { (name, value) ->
                        val before = link.followedBefore[name]
                        val was = if (before == null || before == value) "" else " " + if (before.isEmpty()) message("links.wasEmpty") else message("links.was", before)
                        "$name: $value$was"
                    }
                }
                td {
                    +link.syncedAt?.let { localTime(Instant.parse(it)) }.orEmpty()
                    if (canSync) {
                        form(action = "/links/${link.request}/sync", method = FormMethod.post) {
                            hiddenInput(name = "back") { value = back }
                            button(type = ButtonType.submit) {
                                attributes["aria-label"] = message("links.syncOneLabel", "${link.request}")
                                +message("links.syncOne")
                            }
                        }
                    }
                }
                td {
                    if (link.workItems.isEmpty()) {
                        +message("links.none")
                    } else {
                        ul {
                            for (number in link.workItems) {
                                li {
                                    val item = cached[number]
                                    linked("#$number", item?.webUrl)
                                    if (item != null) +" ${if (item.state == WorkItemState.OPEN) item.title else message("links.closed", item.title)}"
                                }
                            }
                        }
                    }
                }
                for (stakeholder in stakeholders) td { +(link.reviews[stakeholder.id]?.priority?.toString() ?: "·") }
                td { +shownPriority(weightedMean(link.reviews, stakeholders)).ifEmpty { "–" } }
                td { +(link.arbitration?.toString() ?: "–") }
                td {
                    details {
                        summary { +message("links.editOne", "${link.request}") }
                        form(action = "/links/${link.request}", method = FormMethod.post) {
                            hiddenInput(name = "back") { value = back }
                            p {
                                workItemsField(link.workItems.joinToString(", "))
                                +" "
                                ratingFields(link, owner)
                                button(type = ButtonType.submit) { +message("edit.save") }
                            }
                        }
                        form(action = "/links/${link.request}/delete", method = FormMethod.post) {
                            hiddenInput(name = "back") { value = back }
                            p {
                                label {
                                    input(type = InputType.checkBox, name = "confirm") { required = true }
                                    +" ${message("links.confirm", "${link.request}")}"
                                }
                                +" "
                                button(type = ButtonType.submit) { +message("links.delete") }
                            }
                        }
                    }
                }
            }
        }
    }
}
