package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.links.LinkFilters
import com.skohscripts.hermes.core.links.LinkRow
import com.skohscripts.hermes.core.links.LinkStats
import com.skohscripts.hermes.core.links.LinkedWorkItem
import com.skohscripts.hermes.core.links.LinkWrites
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.SyncResult
import com.skohscripts.hermes.core.links.WriteResult
import com.skohscripts.hermes.core.links.afterWrites
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.discoverSubRequests
import com.skohscripts.hermes.core.links.groupRows
import com.skohscripts.hermes.core.links.linkRow
import com.skohscripts.hermes.core.links.linkStats
import com.skohscripts.hermes.core.links.linkedWorkItems
import com.skohscripts.hermes.core.links.sendWorkItems
import com.skohscripts.hermes.core.links.syncLinks
import com.skohscripts.hermes.core.links.writeWorkItems
import com.skohscripts.hermes.core.links.workItemIds
import com.skohscripts.hermes.core.links.NOT_RATED
import com.skohscripts.hermes.core.links.PlannedSection
import com.skohscripts.hermes.core.links.plannedSections
import com.skohscripts.hermes.core.links.sendSections
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.priorities.weightedMean
import com.skohscripts.hermes.core.priorities.wholePriority
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.dependencies.conventionRelease
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.http.parseQueryString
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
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
import kotlinx.html.input
import kotlinx.html.label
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
import kotlinx.html.textInput
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlinx.html.id

/**
 * The links of a project in the local store (links R1), in the order of the request numbers.
 * shortcut: one JSON text among the project's settings; make it a table when a query must filter links in SQL or
 * when a project passes a few thousand links.
 */
internal class LinkStore(private val store: LocalStore, private val delivery: DeliveryTrackerSettings) {
    private val changing = Mutex()

    /** Throws when the kept text cannot be read: an empty list would let the next change erase the links. */
    fun all(): List<RequestLink> =
        store.setting(delivery.apiUrl, delivery.project, "links")?.let { Json.decodeFromString<List<RequestLink>>(it) }.orEmpty()
            .map { it.copy(error = it.error?.let(::plainCause)) }.sortedBy { it.request }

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
 * How a synchronisation ended: what it says, whether writes of it were [held] back, to be read on their page (dry-run
 * R7, R9), whether something of it [failed] (application-theme R27), what to do about what could not be read
 * (providers R46), and whether something was [sent], be it beside what was held.
 */
internal class SyncEnd(val text: String, val held: Boolean, val failed: Boolean = false, val advice: List<Advice> = emptyList(), val sent: Boolean = !held)

/** Why the requests of a profile that names their tracker are not read, then the way to their key for whoever may open "Settings" (links R7). */
internal fun FlowOrPhrasingContent.keyless(sync: LinkSync, viewer: Viewer?) {
    val settings = viewer.mayRead("/settings")
    // The addresses are for who may give the key again (settings R17).
    +(sync.keyElsewhere?.let { if (settings) it else message("links.keyElsewhere") } ?: message(if (sync.keyWaits) "links.keyWaits" else "links.noKey"))
    if (!settings) return
    +" "
    // The button that restarts HERMES, for a key that waits, is at the top of the page.
    a(href = if (sync.keyWaits) "/settings" else "/settings#secrets") { +message("nav.settings") }
}

/**
 * The sync of the requests of [profile]'s project (links R8 to R14), shared by the pages that start it: it reads the
 * requests from [requests], `null` without the tracker's [key] (links R7), and plans what they change on their work
 * items; then it sends it to [tracker], unless [dryRun] holds it back (dry-run R6 to R9). What it writes on the requests goes to [requestsAt],
 * under its own dry run (links R28).
 */
internal class LinkSync(
    private val profile: Profile,
    private val store: LocalStore,
    private val dryRun: DryRun,
    private val requestTracker: RequestTracker? = null,
    err: (String) -> Unit = {},
    private val tracker: DeliveryTracker? = null,
    private val journal: Journal? = null,
    /** The time a synchronisation stamps what it writes with: the clock of the machine, unless a test gives another. */
    private val clock: () -> Instant = Instant::now,
    /** The key of the request tracker, which may come or go while HERMES runs (settings R9); none is asked for without it. */
    private val key: LiveSecret? = null,
    /** How the cache follows the entry days of the work items written (storage R19): that of their tracker in its product. */
    private val tracking: () -> EntryTracking = { profile.tracking() },
    /** The request tracker as one of those that HERMES writes to: without it, no section is written. */
    val requestsAt: Reached? = null,
) {
    val requests: RequestTracker? get() = requestTracker.takeIf { key == null || key.value.isNotEmpty() }

    /** Where the steering sections are written (links R28), `null` for a profile that asks for none or without the key. */
    val desk: Reached? get() = requestsAt.takeIf { section != null && requests?.writes == true }

    /** Whether the key is stored, and serves once HERMES restarts (settings R9). */
    val keyWaits: Boolean get() = key?.waits == true

    /** That the key was given for another address, for who may give it again (settings R17). */
    val keyElsewhere: String? get() = key?.elsewhere
    val links = LinkStore(store, profile.deliveryTracker)
    val failed = { message: String -> err("sync: $message") }

    /** One synchronisation at a time, whole or of the links, from its first read to its last write. */
    val syncing = Mutex()
    private val section = profile.requestTracker?.steeringSection
    private val rules = LinkWrites(
        // Without the states of the workflow, nothing says that a work item has none (dependencies R47).
        solvableState = profile.workQueues?.solvableState.takeUnless { profile.dependencies?.workflowStates.isNullOrEmpty() },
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
     * What a sync read, [now], and what it would write (dry-run R6): the [changes] of the work items, [planned] being
     * `null` without a delivery tracker, and the [sections] of the requests (links R28).
     */
    class Reading(
        val before: List<RequestLink>,
        val result: SyncResult,
        val planned: WriteResult?,
        val changes: List<PlannedChange>,
        val sections: List<PlannedSection>,
        val failures: List<String>,
        val now: Instant,
    ) {
        /** What the sync says of the requests (links R8). */
        val sentence: String get() = message("links.synced", result.read, result.failed, result.discovered)
    }

    /** Tells a failure to the error output, and to the run [entries] of the history. */
    fun failures(entries: Journal.Run?): (String) -> Unit = {
        failed(it)
        entries?.error(it)
    }

    /**
     * One sync, after the one that runs, of every link or of the link of [only] (links R20), which goes back to [back];
     * [confirmed] is the number of writes a person agreed to (dry-run R9). Its entries are a run of the history (history R1, R2).
     */
    suspend fun run(requests: RequestTracker, only: Long? = null, confirmed: Int? = null, back: String = "/links"): SyncEnd = syncing.withLock {
        if (journal == null) sync(requests, only, confirmed, back, null) else journal.record("links") { sync(requests, only, confirmed, back, it) }
    }

    /**
     * Reads the requests of every link, or of the link of [only], plans their sections, and leaves the writes on the work
     * items in [planning] (dry-run R6, links R24): nothing is sent, and nothing kept until [keep]. A failure is told to
     * [failed].
     */
    suspend fun plan(requests: RequestTracker, planning: PlanningTracker?, only: Long? = null, failed: (String) -> Unit): Reading {
        val now = clock()
        val before = withContext(Dispatchers.IO) { links.all() }
        val failures = mutableListOf<String>()
        val said = { failure: String ->
            failures += failure
            failed(failure)
        }
        val result = syncLinks(before, requests, profile.requestTracker?.followedFields.orEmpty(), now.toString(), said, only)
        val items = only?.let { id -> result.links.firstOrNull { it.request == id }?.workItems.orEmpty().toSet() }
        val planned = planning?.let { writeWorkItems(result.links, it, rules, said, items, localTime(now)) }
        val sections = section?.takeIf { desk != null }?.let { plannedSections(result, profile.stakeholders, it, localTime(now)) }
        return Reading(before, result, planned, planning?.writes?.toList().orEmpty(), sections.orEmpty(), failures, now)
    }

    /** Keeps what [reading] read, sent or not (dry-run R7): the data of the requests, their errors and those of the work items that could not be read. */
    suspend fun keep(reading: Reading, entries: Journal.Run?) {
        val now = reading.now.toString()
        if (entries != null) {
            val known = reading.before.associateBy { it.request }
            // The time of the last sync moves when the data of the request changed, or at its first sync (links R8).
            for (link in reading.result.links.filter { it.syncedAt == now }) entries.ok(requestChange(known[link.request], link), request = link.request)
        }
        val unread = WriteResult(emptyList(), reading.planned?.errors.orEmpty(), 0)
        val synced = reading.result.links.map { it.afterWrites(unread, now) }.associateBy { it.request }
        // The sync waited for the tracker outside the list's mutex: what a form did meanwhile wins (links R8).
        links.change { current ->
            val kept = current.map { link -> synced[link.request]?.copy(workItems = link.workItems, reviews = link.reviews, arbitration = link.arbitration) ?: link }
            val known = reading.before.map { it.request } + current.map { it.request }
            kept + synced.values.filter { leaf -> leaf.request !in known && current.any { it.request == leaf.parent } }
        }
    }

    /** Writes the sections of [reading] on the requests, once the work items are written (links R29); the sentence of the notice, `null` when no request is ever written. */
    suspend fun sendSections(reading: Reading, entries: Journal.Run?): String? {
        val requests = requests
        if (section == null || desk == null || requests == null) return null
        var failures = 0
        val written = sendSections(reading.sections, requests, section) { request, why ->
            // The work items are written: a section that fails is said, and fails neither its link nor the sync (links R29).
            failures++
            failed("section of request #$request: $why")
            entries?.info(message("history.request.sectionFailed", why), request = request)
        }
        for (request in written) entries?.ok(message("history.request.section"), request = request)
        if (written.isNotEmpty()) links.change { current -> current.map { if (it.request in written) it.copy(syncedAt = reading.now.toString()) else it } }
        return message("links.sections", "${written.size}", "$failures")
    }

    /**
     * Sends the writes of [reading] on the work items (links R14, dry-run R6), and keeps what the tracker answered; the sentence of the
     * notice, and whether a request or a work item failed (application-theme R27).
     */
    suspend fun sendItems(reading: Reading, entries: Journal.Run?): Pair<String, Boolean> {
        if (tracker == null || reading.planned == null) return reading.sentence to (reading.result.failed > 0)
        val delivery = profile.deliveryTracker
        val sent = sendWorkItems(reading.changes, tracker, rules.steeringMarkers, failures(entries))
        withContext(Dispatchers.IO) {
            val cached = if (entries == null) emptyMap() else store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
            for (written in sent.written) {
                entries?.ok(itemChange(cached[written.number], written), item = written.number)
                store.saveWorkItem(delivery.apiUrl, delivery.project, written, tracking())
            }
        }
        // A link recorded meanwhile was not read: it does not take the time of this sync.
        val synced = reading.result.links.map { it.request }.toSet()
        links.change { current -> current.map { if (it.request in synced) it.afterWrites(sent, reading.now.toString()) else it } }
        val refused = reading.planned.errors.size + sent.errors.size
        return (reading.sentence + " " + message("links.written", "${sent.written.size}", "${sent.related}", "$refused")) to (reading.result.failed > 0 || refused > 0)
    }

    private suspend fun sync(requests: RequestTracker, only: Long?, confirmed: Int?, back: String, entries: Journal.Run?): SyncEnd {
        val desk = desk
        val dry = dryRun.holds(tracker)
        val reading = plan(requests, tracker?.takeIf { it.writes }?.let(::PlanningTracker), only, failures(entries))
        keep(reading, entries)
        val operation = if (only == null) Operation(message("links.sync"), back, "/links/sync") else Operation(message("links.syncOneLabel", "$only"), back, "/links/$only/sync")
        val items = Planned(reading.sentence, reading.failures, reading.changes)
        val sections = reading.sections.takeIf { it.isNotEmpty() }?.let { Planned(sections = it) }
        // Each has its dry run, and the writes of both are counted together (dry-run R9).
        val dryDesk = sections != null && desk?.dryRun?.isOn() == true
        val total = (if (dry) 0 else items.size) + (if (dryDesk) 0 else sections?.size ?: 0)
        val heldItems = dryRun.hold(operation, items, dry, confirmed, total)
        val heldSections = sections?.let { desk?.dryRun?.hold(operation, it, dryDesk, confirmed, total) }?.let { desk?.said(it) }
        if (items.size > 0 && heldItems != null) entries?.info(heldItems)
        if (heldSections != null) entries?.info(heldSections)
        val sent = if (heldItems == null) sendItems(reading, entries) else null
        val written = if (heldSections == null && (sent != null || sections != null)) sendSections(reading, entries) else null
        return SyncEnd(
            listOfNotNull(sent?.first, written, heldItems, heldSections).joinToString(" "),
            held = heldItems != null || heldSections != null, failed = sent?.second == true, sent = sent != null || written != null,
        )
    }
}

/** After a synchronisation: the page of what was held back, or [back] with its [notice] (dry-run R7, R9). */
internal suspend fun ApplicationCall.afterSync(end: SyncEnd, notice: Notice, back: String) {
    if (end.sent) notice.set(end.text, failed = end.failed)
    seeOther(if (end.held) HELD_PAGE else back)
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
    val changes = labelChanges(before, after) + listOfNotNull(message("history.item.description").takeIf { before.description != after.description })
    return if (changes.isEmpty()) message("history.item.updated") else changes.joinToString("; ", postfix = ".").replaceFirstChar(Char::uppercase)
}

/** The labels that [after] has more and less than [before], in words. */
internal fun labelChanges(before: WorkItem, after: WorkItem): List<String> = listOfNotNull(
    (after.labels - before.labels.toSet()).takeIf { it.isNotEmpty() }?.let { message("history.item.added", it.joinToString(", ")) },
    (before.labels - after.labels.toSet()).takeIf { it.isNotEmpty() }?.let { message("history.item.removed", it.joinToString(", ")) },
)

/** How the page groups what it lists (links R19, R26), with the value of `view` in the address. */
internal enum class LinkView(val value: String) { BATCH("batch"), VERSION("version"), WORK_ITEMS("work-items") }

/** The filters and the view that `GET /links` reads from its address (links R18, R19, R26). */
internal data class LinkQuery(val filters: LinkFilters = LinkFilters(), val view: LinkView = LinkView.BATCH) {
    /** Whether the links are grouped by version; the view by work item groups them by batch where links are listed (the exports). */
    val byVersion: Boolean get() = view == LinkView.VERSION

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
            if (view != LinkView.BATCH) append("view", view.value)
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
    return LinkQuery(filters, LinkView.entries.firstOrNull { it.value == this["view"] } ?: LinkView.BATCH)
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
    sync: LinkSync,
    now: () -> Instant = Instant::now,
    share: ShareLink? = null,
    /** The delivery tracker the links are about, as the application reaches it (product R49). */
    of: Reached? = null,
    /** The tracker of the requests, when HERMES reads it whole (product R77). */
    desk: Reached? = null,
) {
    val delivery = profile.deliveryTracker
    val links = sync.links
    val failed = sync.failed
    val configured = profile.requestTracker != null
    val stakeholders = profile.stakeholders
    val owner = stakeholders.first { it.owner }.id

    /** Links the leaves of [request] when it is given (links R9); the sentence that goes after the form's notice. */
    suspend fun discovered(request: Long?): String {
        val requests = sync.requests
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
            val requests = sync.requests
            val query = call.request.queryParameters.linkQuery()
            val closed = cached.values.filter { it.state == WorkItemState.CLOSED }.map { it.number }.toSet()
            val rows = recorded.map { linkRow(it, closed, stakeholders) }
            val listed = dashboardRows(rows, query.filters)
            // The releases whose page the version of a request leads to, for who may read it (forecast R36).
            val releases = if (Part.RELEASES !in delivery.parts || !call.viewer.mayRead("/milestones")) emptySet() else {
                withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) }.map { it.title }.toSet() + cached.values.mapNotNull { it.milestone }
            }
            val suffix = profile.dependencies?.releaseSuffix.orEmpty()
            val releaseOf = { version: String -> version.takeIf { it in releases } ?: conventionRelease(version, suffix).takeIf { it in releases } }
            // Those that the last refresh read too, by number: their tracker may hold tens of thousands (storage R38).
            val known = desk?.profile?.deliveryTracker?.let { whole ->
                withContext(Dispatchers.IO) { store.workItems(whole.apiUrl, whole.project, recorded.filter { it.closedAt == null }.map { it.request }.toSet()) }
            }.orEmpty().filter { it.state == WorkItemState.OPEN }.associateBy { it.number }
            val times = desk?.let { times(it, call.viewer, kotlinx.datetime.LocalDate.parse("${dayOf(now())}")) }
            val chances = listed.mapNotNull { row -> known[row.link.request]?.let { times?.closesSoon(it) }?.let { row.link.request to it } }.toMap()
            val taking = withContext(Dispatchers.IO) { call.taking(listOfNotNull(of, desk), store) }
            val offer: FlowContent.(Long) -> Unit = { number -> of?.let { taking?.offer(this, it.ref(number), cached[number]) } }
            val offerRequest: FlowContent.(Long) -> Unit = { number -> desk?.let { taking?.offer(this, it.ref(number), known[number]) } }
            call.respondHtml {
                pageHead(message("links.pageTitle"))
                page("/links", call.viewer) {
                    pageTitle(
                        message("links.heading"),
                        line = { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) },
                        // The sync of every request stands beside the title, as the refresh of the other pages.
                        actions = if (requests == null) null else ({
                            form(action = "/links/sync", method = FormMethod.post) {
                                id = "sync-requests"
                                button(type = ButtonType.submit) { +message("links.sync") }
                            }
                        }),
                    )
                    lastNotice(shown)
                    if (!configured) {
                        p {
                            +message("links.noTracker")
                            settingLink(profile, "requestTracker", call.viewer)
                        }
                        return@page
                    }
                    if (requests == null) p { keyless(sync, call.viewer) }
                    exampleStakeholders(profile, call.viewer)
                    // The form of a new link stands above the tables, where the main button of the page is in sight
                    // (links R3, application-theme R28): folded when the page has links to show, open when it has none.
                    fun newLink(open: Boolean) = fold("new-link", message("links.new"), message("links.new.holds"), open) {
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
                                button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("links.record") }
                            }
                            note { +message("links.projectHint", delivery.project) }
                        }
                    }
                    if (recorded.isEmpty()) {
                        empty(message("links.empty"), id = "links")
                        newLink(open = true)
                    } else {
                        figures(linkStats(rows), recorded.count { it.syncedAt == null }, query)
                        desk?.name?.takeIf { call.viewer.picks() }?.let { name ->
                            p {
                                id = "all-requests"
                                openItemsLink(name, message("links.allRequests", name))
                            }
                        }
                        newLink(open = false)
                        filterForm(rows, query)
                        if (!query.filters.none) {
                            p {
                                +message("links.shown", "${listed.size}", "${rows.size}")
                                +" "
                                a(href = query.with(LinkFilters())) { +message("links.all") }
                            }
                        }
                        if (listed.isEmpty()) empty(message("links.noMatch"), id = "links")
                        if (query.view == LinkView.WORK_ITEMS) {
                            val targeted = linkedWorkItems(recorded, listed.map { it.link }, profile.requestTracker?.solvableStatuses.orEmpty())
                            if (targeted.isNotEmpty()) {
                                workItemTable(targeted, cached, profile.dependencies?.requestAddress, offer, offerRequest)
                            } else if (listed.isNotEmpty()) {
                                empty(message("links.workItems.none"))
                            }
                        } else {
                            groupRows(listed, query.byVersion).forEachIndexed { index, (name, group) ->
                                val caption = message("links.group", name ?: message(if (query.byVersion) "links.noVersion" else "links.noBatch"), group.size)
                                linkTable(group, caption, cached, profile.dependencies?.requestAddress, query, requests != null, stakeholders, id = "links".takeIf { index == 0 }, releaseOf = releaseOf, tracker = of?.name, searches = Part.BACKLOG in delivery.parts && call.viewer.searches(), offer = offer, offerRequest = offerRequest, chances = chances)
                            }
                            if (chances.isNotEmpty()) chancesNote()
                        }
                    }
                    workbookSection(profile, importedAt, query.query, now())
                    exportsSection(query.query)
                    shareAddress?.let { address -> p { a(href = address + if (query.query.isEmpty()) "" else "?${query.query}") { +message("share.thisView") } } }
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
                notice.set(message("links.noRequest"), failed = true)
            } else if (rated == null) {
                notice.set(message("links.badPriority"), failed = true)
            } else {
                val workItems = workItemIds(form["workItems"].orEmpty())
                val added = links.change { all -> if (all.any { it.request == request }) null else all + rated.copy(workItems = workItems) }
                notice.set(message(if (added) "links.recorded" else "links.exists", "$request") + discovered(request.takeIf { added && workItems.isNotEmpty() }), failed = !added)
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
                notice.set(message("links.badPriority"), failed = true)
                return@post call.seeOther(form.back())
            }
            if (!changed) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message("links.changed", "$request") + discovered(request.takeIf { hadNone && workItems.isNotEmpty() }))
            call.seeOther(form.back())
        }
        post("/links/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val requests = sync.requests ?: return@post call.respond(HttpStatusCode.NotFound)
            call.afterSync(sync.run(requests, confirmed = call.form().confirmed()), notice, "/links")
        }
        post("/links/{request}/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()
            val requests = sync.requests
            if (requests == null || withContext(Dispatchers.IO) { links.all() }.none { it.request == request }) return@post call.respond(HttpStatusCode.NotFound)
            val form = call.form()
            call.afterSync(sync.run(requests, request, form.confirmed(), form.back()), notice, form.back())
        }
        post("/links/{request}/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()?.takeIf { configured }
            val form = call.receiveParameters()
            val confirmed = form["confirm"] != null
            // Without the box the list is written back as it is: only the answer says whether the link exists.
            val known = links.change { all -> if (all.none { it.request == request }) null else all.filterNot { confirmed && it.request == request } }
            if (!known) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message(if (confirmed) "links.deleted" else "links.unconfirmed", "$request"), failed = !confirmed)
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

/**
 * The counts of every link in a card of figures, whatever the filters (links R17): each but the first two is the way
 * into the list filtered to it, and the versions follow on a line. [unread] links were never synchronised.
 */
private fun FlowContent.figures(stats: LinkStats, unread: Int, query: LinkQuery) {
    section("card") {
        attributes["aria-label"] = message("figures.label")
        dl("figures") {
            figure(message("links.figure.total", stats.total), "${stats.total}")
            figure(message("links.figure.toSync"), "$unread")
            figure(message("links.figure.resolved"), "${stats.resolved}", message("readiness.percent", "${stats.resolvedPercent}"), href = query.with(LinkFilters(resolvedOnly = true)))
            figure(message("links.figure.remaining"), "${stats.remaining}", href = query.with(LinkFilters(remainingOnly = true)))
            figure(message("links.figure.toClose"), "${stats.toClose}", href = query.with(LinkFilters(remainingOnly = true, resolvedOnly = true)))
            figure(message("links.figure.drifts", stats.drifted), "${stats.drifted}", href = query.with(LinkFilters(driftOnly = true)))
            figure(message("links.figure.unlinked"), "${stats.withoutWorkItem}", href = query.with(LinkFilters(withoutWorkItem = true)))
        }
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

/**
 * The filters and the view on one line, a form that asks the page again with the current choice (links R18, R19):
 * a menu of boxes per filter of several values, the four flags, the views as segments, then "Filter".
 */
private fun FlowContent.filterForm(rows: List<LinkRow>, query: LinkQuery) = form(action = "/links", method = FormMethod.get) {
    classes = setOf("filters")
    /** The values of one filter, as boxes, the chosen ones said beside its name; a filter with nothing to offer is not shown. */
    fun FlowContent.choices(name: String, chosen: List<String>, values: List<Pair<String, String>>) {
        if (values.isEmpty()) return
        menu({
            +message("links.filter.$name")
            val said = values.filter { it.first in chosen }.joinToString(", ") { it.second }
            if (said.isNotEmpty()) {
                +" "
                span(SECONDARY) { +said }
            }
        }) {
            for ((value, text) in values) {
                label {
                    input(type = InputType.checkBox, name = name) {
                        this.value = value
                        checked = value in chosen
                    }
                    +" $text"
                }
            }
        }
    }
    fun held(value: (RequestLink) -> String?) = rows.mapNotNull { value(it.link)?.takeIf(String::isNotEmpty) }.distinct().sorted().map { it to it }
    fun FlowContent.flag(name: String, set: Boolean) = label {
        input(type = InputType.checkBox, name = name) {
            value = "1"
            checked = set
        }
        +" ${message("links.filter.$name")}"
    }
    choices("batch", query.filters.batches, held { it.batch })
    choices("status", query.filters.statuses, held { it.status })
    choices("version", query.filters.versions, held { it.version })
    val ratings = rows.mapNotNull { it.myPriority }.distinct().sorted().map { "$it" to "$it" } + (NOT_RATED to message("links.notRated"))
    choices("mine", query.filters.myPriorities, ratings)
    flag("remaining", query.filters.remainingOnly)
    flag("resolved", query.filters.resolvedOnly)
    flag("drift", query.filters.driftOnly)
    flag("unlinked", query.filters.withoutWorkItem)
    // The views stay with the words that name them when the line wraps.
    span("grouped") {
        span(SECONDARY) { +message("links.filter.view") }
        span("segmented") {
            role = "group"
            attributes["aria-label"] = message("links.filter.view")
            for (view in LinkView.entries) {
                button(type = ButtonType.submit, name = "view") {
                    value = view.value
                    attributes["aria-pressed"] = "${view == query.view}"
                    +message("links.view.${view.value}")
                }
            }
        }
    }
    // "Filter" keeps the view that the row shows as pressed.
    button(type = ButtonType.submit, name = "view") {
        value = query.view.value
        +message("filter.submit")
    }
}

/** A request of a table: its number in the monospace, linked when the profile gives the address of a request. */
private fun FlowOrPhrasingContent.request(number: Long, requestAddress: String?) = span(MONO) { linked("#$number", requestAddress?.replace("{id}", "$number")) }

/** A work item that links target (links R3, R26): its number, linked when the cache holds it, its title, and the chip "closed". */
private fun FlowOrPhrasingContent.target(number: Long, item: WorkItem?) {
    span(MONO) { linked("#$number", item?.webUrl) }
    if (item == null) return
    +" ${item.title}"
    if (item.state != WorkItemState.OPEN) {
        +" "
        chip(message("state.closed"), "done")
    }
}

/** The mark of a sub-request, before its number; the words that say it follow in the row. */
private fun FlowOrPhrasingContent.subRequestMark() = span {
    attributes["aria-hidden"] = "true"
    +"↳\u00A0"
}

/**
 * The view by work item (links R26): each work item that the listed links target, with every request that targets
 * it and what to check, after the sentence that says why. A row is a work item, so it has no form of a link.
 */
private fun FlowContent.workItemTable(
    workItems: List<LinkedWorkItem>, cached: Map<Long, WorkItem>, requestAddress: String?, offer: FlowContent.(Long) -> Unit, offerRequest: FlowContent.(Long) -> Unit,
) {
    note { +message("links.workItems.hint") }
    cardTable(message("links.workItems.caption", workItems.size)) {
        thead {
            tr {
                for (column in listOf("workItem", "requests", "check")) th(ThScope.col) { +message("links.workItems.column.$column") }
            }
        }
        tbody {
            for (workItem in workItems) {
                tr {
                    td {
                        target(workItem.number, cached[workItem.number])
                        offer(workItem.number)
                    }
                    td {
                        for (link in workItem.links) {
                            div {
                                if (link.parent != null) subRequestMark()
                                request(link.request, requestAddress)
                                +" (${if (link.syncedAt == null) message("links.workItems.notSynced") else link.status})"
                                link.parent?.let { +" · ${message("links.subRequest", "$it")}" }
                                offerRequest(link.request)
                            }
                        }
                    }
                    td {
                        if (workItem.shared) chip(message("links.workItems.shared", workItem.links.size), "watch")
                        if (workItem.shared && workItem.allResolved) +" "
                        if (workItem.allResolved) chip(message("links.workItems.allResolved"), "done")
                    }
                }
            }
        }
    }
}

/**
 * One table of links (links R3, R10, R16), without the column that its caption already says: the batch by batch, the
 * version by version. Its forms come back to the view of [query], [canSync] gives each row its sync (links R20), and
 * [stakeholders] its ratings (collaborative-priorities R6).
 */
private fun FlowContent.linkTable(
    rows: List<LinkRow>,
    caption: String,
    cached: Map<Long, WorkItem>,
    requestAddress: String?,
    query: LinkQuery,
    canSync: Boolean,
    stakeholders: List<Stakeholder>,
    id: String?,
    /** The release that the version of a request names (forecast R36), `null` for a plain text. */
    releaseOf: (String) -> String?,
    tracker: String?,
    /** Whether a request without work item leads to the search of similar work (machine-learning R31). */
    searches: Boolean,
    /** What puts a work item in "To do", and a request (work-queues R43). */
    offer: FlowContent.(Long) -> Unit,
    offerRequest: FlowContent.(Long) -> Unit,
    /** The chance of each request to be closed within six months (machine-learning R71), in a column of its own when one of the page has any. */
    chances: Map<Long, Int>,
) = cardTable(caption, id = id) {
    val owner = stakeholders.first { it.owner }.id
    val back = query.query
    thead {
        tr {
            fun columns(vararg names: String) = names.forEach { th(ThScope.col) { +message("links.column.$it") } }
            columns("request", "status")
            if (chances.isNotEmpty()) th(ThScope.col) { +message("notBefore.chances") }
            columns(if (query.byVersion) "batch" else "version", "fields", "synced", "workItems")
            for (stakeholder in stakeholders) th(ThScope.col) { +stakeholder.name }
            columns("priority", "edit")
        }
    }
    tbody {
        for (row in rows) {
            val link = row.link
            tr {
                td {
                    if (link.parent != null) subRequestMark()
                    request(link.request, requestAddress)
                    if (link.subject.isNotEmpty()) +" ${link.subject}"
                    link.parent?.let { parent -> under { +message("links.subRequest", "$parent") } }
                    for (stakeholder in stakeholders) {
                        link.reviews[stakeholder.id]?.comment?.takeIf(String::isNotEmpty)?.let { comment -> under { +"${stakeholder.name}: $comment" } }
                    }
                    offerRequest(link.request)
                }
                td {
                    // The state of the request: its status, green once it is resolved, and the words that say nothing was read yet.
                    when {
                        link.status.isNotEmpty() -> chip(link.status, if (row.resolved) "done" else null)
                        link.syncedAt == null -> span(SECONDARY) { +message("links.workItems.notSynced") }
                    }
                    row.drift?.let {
                        +" "
                        chip(message("links.drift.chip.${it.name}"), "watch")
                        under { +message("links.drift.${it.name}") }
                    }
                    link.error?.let {
                        +" "
                        chip(message("links.failed"), "error")
                        under { +it }
                    }
                }
                if (chances.isNotEmpty()) td { span(MONO) { +(chances[link.request]?.let { message("notBefore.chance", it) } ?: NO_VALUE) } }
                td {
                    if (query.byVersion) +link.batch else span(MONO) {
                        val version = link.version.orEmpty()
                        releaseOf(version)?.let { a(href = releaseAddress(it, tracker)) { +version } } ?: run { +version }
                    }
                }
                td {
                    +link.followed.entries.joinToString(" · ") { (name, value) ->
                        val before = link.followedBefore[name]
                        val was = if (before == null || before == value) "" else " " + if (before.isEmpty()) message("links.wasEmpty") else message("links.was", before)
                        "$name: $value$was"
                    }
                }
                td {
                    link.syncedAt?.let { span(MONO) { +localTime(Instant.parse(it)) } }
                    if (canSync) {
                        form(action = "/links/${link.request}/sync", method = FormMethod.post) {
                            hiddenInput(name = "back") { value = back }
                            button(type = ButtonType.submit, classes = TEXT_BUTTON) {
                                attributes["aria-label"] = message("links.syncOneLabel", "${link.request}")
                                +message("links.syncOne")
                            }
                        }
                    }
                }
                td {
                    if (link.workItems.isEmpty()) span(SECONDARY) { +message("links.none") }
                    if (searches && link.workItems.isEmpty() && link.subject.isNotEmpty()) under {
                        a(href = "$SIMILAR_PAGE?request=${link.request}") {
                            attributes["aria-label"] = message("similar.request.label", "${link.request}")
                            +message("similar.heading")
                        }
                    }
                    for (number in link.workItems) div {
                        target(number, cached[number])
                        offer(number)
                    }
                }
                for (stakeholder in stakeholders) td { span(MONO) { +(link.reviews[stakeholder.id]?.priority?.toString() ?: "·") } }
                td {
                    // The final priority (collaborative-priorities R4), and what it comes from.
                    val mean = localDecimal(shownPriority(weightedMean(link.reviews, stakeholders)))
                    val arbitration = link.arbitration
                    if (arbitration == null && mean.isEmpty()) {
                        +NO_VALUE
                    } else {
                        span("chip $MONO") { +(arbitration?.toString() ?: mean) }
                        under {
                            +when {
                                arbitration == null -> message("links.priority.mean")
                                mean.isEmpty() -> message("links.priority.arbitrated")
                                else -> message("links.priority.arbitratedOver", mean)
                            }
                        }
                    }
                }
                td {
                    menu({ +message("links.column.edit") }, label = message("links.editOne", "${link.request}"), atEnd = true) {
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
