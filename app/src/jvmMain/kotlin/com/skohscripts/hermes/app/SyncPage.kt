package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.dependencies.DependencyRun
import com.skohscripts.hermes.core.dependencies.RequestInfo
import com.skohscripts.hermes.core.dependencies.RunNote
import com.skohscripts.hermes.core.dependencies.RunPlan
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.statusIsSolvable
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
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
import kotlinx.html.HTML
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul

/**
 * What the application knows of the requests, for the dependency run (dependencies R29): the links read at least once,
 * then, for the other requests that the cached descriptions declare, what [requests] answers, an unreadable one left out.
 */
internal suspend fun knownRequests(
    links: List<RequestLink>,
    descriptions: List<String>,
    settings: DependencySettings,
    solvableStatuses: List<String>,
    requests: RequestTracker?,
): Map<Long, RequestInfo> {
    fun done(closedAt: String?, status: String) = closedAt != null || statusIsSolvable(status, solvableStatuses)
    val known = links.filter { it.syncedAt != null }
        .associate { it.request to RequestInfo(it.version.orEmpty(), it.status, done(it.closedAt, it.status), it.subject, it.batch) }
        .toMutableMap()
    if (requests == null) return known
    val format = settings.sectionFormat(GitLabTracker.WORK_ITEM_LINK)
    for (id in descriptions.flatMap { declaredBlockers(it, format).requests }.distinct().sorted()) {
        if (id in known) continue
        try {
            val request = requests.request(id)
            known[id] = RequestInfo(request.targetVersion.orEmpty(), request.status, done(request.closedAt, request.status), request.subject, request.batch)
        } catch (e: TrackerException) {
            // Best-effort: the row of a request that cannot be read keeps what it says.
        }
    }
    return known
}

/**
 * "Synchronise everything" and the preview of the dependency run (dependencies R29 to R31, links R15): the request sync
 * of [sync], the refresh of the cache from [tracker], then the run.
 */
internal fun Application.syncPage(
    profile: Profile,
    store: LocalStore,
    notice: Notice,
    sync: LinkSync,
    tracker: DeliveryTracker,
    err: (String) -> Unit,
    journal: Journal = Journal(store, profile),
) {
    val delivery = profile.deliveryTracker
    val running = Mutex()

    /**
     * The run with what is known of the requests and the requests of the links; `null` without dependency settings.
     * A preview plans it [on] its planning tracker, with the links as just [read] and the work items its link writes [changed] (links R24).
     */
    suspend fun run(on: DeliveryTracker = tracker, read: List<RequestLink>? = null, changed: Map<Long, WorkItem> = emptyMap()): DependencyRun? {
        val settings = profile.dependencies ?: return null
        val (links, descriptions) = withContext(Dispatchers.IO) {
            (read ?: if (profile.requestTracker != null) sync.links.all() else emptyList()) to
                store.workItems(delivery.apiUrl, delivery.project).map { (changed[it.number] ?: it).description }
        }
        val known = knownRequests(links, descriptions, settings, profile.requestTracker?.solvableStatuses.orEmpty(), sync.requests)
        val linked = links.flatMap { link -> link.workItems.map { it to link.request } }.groupBy({ it.first }, { it.second })
        return DependencyRun(on, settings, GitLabTracker.WORK_ITEM_LINK, requests = known, linked = linked)
    }

    /** Refreshes the cache; the sentence of its notice, and whether it succeeded. Its entry goes to [entries], a success only when [said] (history R3). */
    suspend fun refresh(entries: Journal.Run, said: Boolean = true): Pair<String, Boolean> = try {
        val counts = refreshCache(tracker, store, delivery, profile.tracking())
        val done = message("refresh.done", counts.items, counts.open, counts.closed, counts.pruned)
        if (said) entries.ok(done)
        done to true
    } catch (e: TrackerException) {
        val failed = message("refresh.failed", e.message.orEmpty())
        err("sync: $failed")
        entries.error(failed)
        failed to false
    }

    /** Plans and applies the run; the sentence of its notice, and whether a write was sent. Its notes and its writes go to [entries] (history R4). */
    suspend fun apply(run: DependencyRun, entries: Journal.Run): Pair<String, Boolean> = try {
        val plan = run.plan()
        plan.notes.forEach {
            err("sync: note: ${it.text}")
            entries.info(it.worded())
        }
        val results = run.apply(plan.writes)
        val failed = results.filter { it.error != null }
        failed.forEach { err("sync: #${it.write.item}: ${it.write.text}: ${it.error}") }
        for (result in results) {
            if (result.error == null) entries.ok(result.write.text, item = result.write.item) else entries.error("${result.write.text}: ${result.error}", item = result.write.item)
        }
        val counts = RunStep.entries.map { step -> "${plan.writes.count { it.step == step }}" }
        val sentence = if (plan.writes.isEmpty()) {
            message("sync.runNothing")
        } else {
            message("sync.run", "${results.size - failed.size}", "${failed.size}", *counts.toTypedArray())
        }
        sentence to (failed.size < results.size)
    } catch (e: TrackerException) {
        val failed = message("sync.runFailed", e.message.orEmpty())
        err("sync: $failed")
        entries.error(failed)
        failed to false
    }

    routing {
        get("/sync") {
            val shown = notice.take()
            call.respondHtml {
                syncHead("sync.pageTitle")
                body {
                    pagesNav("/sync", call.viewer)
                    h1 { +message("sync.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    p { +message("sync.intro") }
                    if (profile.dependencies == null) p { +message("sync.noRun") }
                    form(action = "/sync", method = FormMethod.post) {
                        p { button(type = ButtonType.submit) { +message("sync.button") } }
                    }
                    if (profile.dependencies != null || sync.requests != null) p { a(href = "/sync/preview") { +message("sync.preview") } }
                }
            }
        }
        post("/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val sentences = mutableListOf<String>()
            running.withLock {
                journal.record("sync") { entries ->
                    sync.requests?.let { sentences += sync.run(it, entries = entries) }
                    val (refreshed, fresh) = refresh(entries)
                    sentences += refreshed
                    // shortcut: the run reads the project itself after the refresh did; feed it from the cache when a project is slow to read.
                    val run = if (fresh) run() else null
                    if (run != null) {
                        val (sentence, wrote) = apply(run, entries)
                        sentences += sentence
                        // The pages show the cache: read again what the run wrote.
                        if (wrote) refresh(entries, said = false).takeIf { !it.second }?.let { sentences += it.first }
                    }
                }
            }
            notice.set(sentences.joinToString(" "))
            call.seeOther("/sync")
        }
        get("/sync/preview") {
            // Nothing is sent: the writes of the links are kept by the planning tracker, and the run is planned on what they would leave (links R24).
            val planning = PlanningTracker(tracker)
            val failures = mutableListOf<String>()
            val synced = sync.requests?.let { requests -> sync.plan(requests, planning) { failures += it } }
            val linkWrites = planning.writes.toList()
            val run = run(planning, synced?.links, linkWrites.filterIsInstance<PlannedChange.Update>().associate { it.after.number to it.after })
            val (plan, failure) = try {
                run?.plan() to null
            } catch (e: TrackerException) {
                null to message("sync.runFailed", e.message.orEmpty())
            }
            val titles = withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number } }
            call.respondHtml {
                syncHead("preview.pageTitle")
                body {
                    pagesNav("/sync/preview", call.viewer)
                    h1 { +message("preview.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    val item = { number: Long -> titles[number]?.let { it.webUrl to it.title } }
                    if (synced != null) {
                        h2 { +message("preview.links.heading") }
                        p { +message("links.synced", synced.read, synced.failed, synced.discovered) }
                        if (failures.isNotEmpty()) ul { for (said in failures) li { +said } }
                        linkWrites(linkWrites, delivery.project, item)
                        h2 { +message("preview.run.heading") }
                    }
                    when {
                        run == null -> p { +message("sync.noRun") }
                        plan == null -> p { +failure.orEmpty() }
                        else -> preview(plan, delivery.project, item)
                    }
                    p { a(href = "/sync") { +message("preview.back") } }
                }
            }
        }
    }
}

private fun HTML.syncHead(titleKey: String) {
    pageHead(message(titleKey))
}

/** The writes that the sync of the links would send, in order (links R24): the work item and what would change; [item] as for [preview]. */
private fun FlowContent.linkWrites(writes: List<PlannedChange>, project: String, item: (Long) -> Pair<String, String>?) {
    p { +message("preview.links.counts", "${writes.size}") }
    if (writes.isEmpty()) return
    table {
        caption { +message("preview.links.caption", project) }
        thead {
            tr {
                for (column in listOf("item", "change")) th(ThScope.col) { +message("preview.column.$column") }
            }
        }
        tbody {
            for (write in writes) {
                val (number, change) = when (write) {
                    is PlannedChange.Update -> write.after.number to itemChange(write.before, write.after)
                    is PlannedChange.AddLink -> write.number to message("preview.links.related", "${write.target}")
                    is PlannedChange.RemoveLink -> error("the sync of the links removes no link")
                }
                tr {
                    td {
                        val cached = item(number)
                        linked("#$number", cached?.first)
                        if (cached != null) +" ${cached.second}"
                    }
                    td { +change }
                }
            }
        }
    }
}

/** The note in the language of the profile (dependencies R32): the sentence of its kind in the catalogue, with its arguments. */
internal fun RunNote.worded(): String = message("run.note.${kind.name}", *arguments.toTypedArray())

/** The planned writes of [plan], in order, with its notes (dependencies R31); [item] gives the address and the title of a cached work item. */
private fun FlowContent.preview(plan: RunPlan, project: String, item: (Long) -> Pair<String, String>?) {
    p { +message("preview.counts", "${plan.items}", "${plan.writes.size}") }
    if (plan.notes.isNotEmpty()) {
        h2 { +message("preview.notes") }
        ul { for (note in plan.notes) li { +note.worded() } }
    }
    if (plan.writes.isEmpty()) {
        p { +message("preview.nothing") }
        return
    }
    table {
        caption { +message("preview.caption", project) }
        thead {
            tr {
                for (column in listOf("item", "step", "change")) th(ThScope.col) { +message("preview.column.$column") }
            }
        }
        tbody {
            for (write in plan.writes) {
                tr {
                    td {
                        val cached = item(write.item)
                        linked("#${write.item}", cached?.first)
                        if (cached != null) +" ${cached.second}"
                    }
                    td { +message("preview.step.${write.step.name}") }
                    td { +write.text }
                }
            }
        }
    }
}
