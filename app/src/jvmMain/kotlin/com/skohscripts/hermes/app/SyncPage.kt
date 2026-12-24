package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.dependencies.DependencyRun
import com.skohscripts.hermes.core.dependencies.RequestInfo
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.li
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.role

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
    dryRun: DryRun,
    journal: Journal = Journal(store, profile),
    record: Record? = null,
) {
    val delivery = profile.deliveryTracker

    /**
     * The run with what is known of the requests and the requests of the links; `null` without dependency settings. It
     * reads [on] the planning tracker, with the links as just [read] and the work items their writes [changed] (links R24).
     */
    suspend fun run(on: PlanningTracker, read: List<RequestLink>?, changed: Map<Long, WorkItem>): DependencyRun? {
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
        val counts = refreshCache(tracker, store, delivery, profile.tracking(), record)
        val done = message("refresh.done", counts.items, counts.open, counts.closed, counts.pruned)
        if (said) entries.ok(done)
        done to true
    } catch (e: TrackerException) {
        val failed = message("refresh.failed", e.message.orEmpty())
        err("sync: $failed")
        entries.error(failed)
        failed to false
    }

    /**
     * Plans a whole synchronisation and sends nothing (dry-run R6, links R24): what the links would write, then, after
     * [between], the run on what these writes would leave. A sentence of [between] leaves the run out, and says why.
     */
    suspend fun plan(failed: (String) -> Unit, between: suspend (LinkSync.Reading?) -> String? = { null }): Whole {
        val planning = PlanningTracker(tracker)
        val reading = sync.requests?.let { sync.plan(it, planning, failed = failed) }
        val changes = planning.writes.toList()
        val stopped = between(reading)
        val run = if (stopped != null) null else run(planning, reading?.result?.links, changes.filterIsInstance<PlannedChange.Update>().associate { it.after.number to it.after })
        val (planned, noRun) = try {
            run?.plan() to (stopped ?: message("sync.noRun").takeIf { run == null })
        } catch (e: TrackerException) {
            null to message("sync.runFailed", e.message.orEmpty()).also(failed)
        }
        return Whole(reading, run, Planned(reading?.sentence, reading?.failures.orEmpty(), changes, planned, noRun))
    }

    /** Sends the writes of the [plan] of [run]; the sentence of its notice, and whether one was sent. Its notes and its writes go to [entries] (history R4). */
    suspend fun apply(run: DependencyRun, plan: RunPlan, entries: Journal.Run): Pair<String, Boolean> {
        plan.notes.forEach {
            err("sync: note: ${it.english}")
            entries.info(it.worded())
        }
        val results = run.apply(plan.writes, to = tracker)
        val failed = results.filter { it.error != null }
        failed.forEach { err("sync: #${it.write.item}: ${it.write.text}: ${it.error}") }
        for (result in results) {
            val said = result.write.says.worded()
            if (result.error == null) entries.ok(said, item = result.write.item) else entries.error("$said: ${result.error}", item = result.write.item)
        }
        val counts = RunStep.entries.map { step -> "${plan.writes.count { it.step == step }}" }
        val sentence = if (plan.writes.isEmpty()) {
            message("sync.runNothing")
        } else {
            message("sync.run", "${results.size - failed.size}", "${failed.size}", *counts.toTypedArray())
        }
        return sentence to (failed.size < results.size)
    }

    /** "Synchronise everything", with the number of writes a person [confirmed] (dependencies R30, dry-run R6 to R9). */
    suspend fun everything(confirmed: Int?, entries: Journal.Run): SyncEnd {
        val dry = dryRun.isOn()
        val sentences = mutableListOf<String>()
        val whole = plan(sync.failures(entries)) { reading ->
            reading?.let { sync.keep(it, entries) }
            val (sentence, fresh) = refresh(entries)
            sentences += sentence
            sentence.takeUnless { fresh }
        }
        val planned = whole.planned
        dryRun.hold(Operation(message("sync.heading"), "/sync", "/sync"), planned, dry, confirmed)?.let { note ->
            if (planned.size > 0) entries.info(note)
            return SyncEnd(note, held = true)
        }
        whole.reading?.let { sentences.add(0, sync.send(it, entries)) }
        if (whole.run != null) {
            val (sentence, wrote) = planned.run?.let { apply(whole.run, it, entries) } ?: (planned.noRun.orEmpty() to false)
            sentences += sentence
            // The pages show the cache: read again what the run wrote.
            if (wrote) refresh(entries, said = false).takeIf { !it.second }?.let { sentences += it.first }
        }
        return SyncEnd(sentences.joinToString(" "), held = false)
    }

    routing {
        get("/sync") {
            val shown = notice.take()
            val dry = dryRun.isOn()
            call.respondHtml {
                syncHead("sync.pageTitle")
                body {
                    pagesNav("/sync", call.viewer)
                    pageTitle(message("sync.heading"), line = { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) })
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    dryRunState(dryRun.forced, dry, delivery)
                    h2 { +message("sync.does") }
                    // The steps in their order, each one that this profile leaves out with its reason.
                    ol {
                        li {
                            +message("sync.step.requests")
                            if (sync.requests == null) under { +message(if (profile.requestTracker == null) "sync.noRequests" else "links.noKey") }
                        }
                        li { +message("sync.step.refresh") }
                        li {
                            +message("sync.step.run")
                            if (profile.dependencies == null) under { +message("sync.noRun") }
                        }
                    }
                    form(action = "/sync", method = FormMethod.post) {
                        p("actions") {
                            button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("sync.button") }
                            // In a dry run the button does as the preview, and keeps what it reads (dry-run R4).
                            if (!dry && (profile.dependencies != null || sync.requests != null)) a(href = "/sync/preview", classes = LINK_BUTTON) { +message("sync.preview") }
                        }
                    }
                }
            }
        }
        post("/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val confirmed = call.form().confirmed()
            call.afterSync(sync.syncing.withLock { journal.record("sync") { everything(confirmed, it) } }, notice, "/sync")
        }
        get("/sync/preview") {
            // Nothing is sent, and nothing read is kept.
            val planned = plan(failed = {}).planned
            val titles = withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number } }
            call.respondHtml {
                syncHead("preview.pageTitle")
                body {
                    pagesNav("/sync/preview", call.viewer)
                    pageTitle(
                        message("preview.heading"),
                        line = { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) },
                        actions = { a(href = "/sync", classes = LINK_BUTTON) { +message("preview.back") } },
                    )
                    plannedWrites(planned, delivery.project, "preview.figure.total") { number -> titles[number]?.let { it.webUrl to it.title } }
                }
            }
        }
    }
}

/** A whole synchronisation as planned: what the sync of the links read, the dependency run, `null` without one, and what both would write. */
private class Whole(val reading: LinkSync.Reading?, val run: DependencyRun?, val planned: Planned)

private fun HTML.syncHead(titleKey: String) {
    pageHead(message(titleKey))
}
