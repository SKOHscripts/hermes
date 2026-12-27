package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.dependencies.DependencyRun
import com.skohscripts.hermes.core.dependencies.RunDuration
import com.skohscripts.hermes.core.dependencies.RequestInfo
import com.skohscripts.hermes.core.dependencies.RunPlan
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.keepRun
import com.skohscripts.hermes.core.dependencies.runEstimate
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.statusIsSolvable
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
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
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.coroutines.EmptyCoroutineContext

/** The page that follows a synchronisation as it runs (dependencies R42). */
internal const val PROGRESS_PAGE = "/sync/progress"

/** The kinds of synchronisation whose durations are kept apart (dependencies R43): one that sent its writes, one that held them back. */
internal const val SENT_RUN = "sent"
internal const val PLANNED_RUN = "planned"

/** The setting of a project that keeps how long its synchronisations lasted (dependencies R43). */
internal const val RUN_DURATIONS = "sync.durations"

/** The steps of a synchronisation, as its progress page names them (dependencies R42). */
internal enum class SyncStep(val key: String) {
    STARTING("sync.progress.starting"),
    REQUESTS("sync.progress.requests"),
    REFRESH("sync.progress.refresh"),
    PLAN("sync.progress.plan"),
    SEND("sync.progress.send"),
    REREAD("sync.progress.reread"),
}

/** A synchronisation started from the page: its [estimate] in seconds, 0 without one, its [step], and where it [ended] (dependencies R41 to R43). */
private class Running(val estimate: Int) {
    @Volatile var step = SyncStep.STARTING

    /** When it had its turn; `null` while another operation holds it. */
    @Volatile var started: TimeMark? = null

    @Volatile var ended = "/sync"
    lateinit var job: Job
}

/** A time in [seconds] as the progress page reads it: "45 s", "4 min 05 s" (dependencies R43). */
internal fun spell(seconds: Int): String {
    val under = message("duration.seconds", if (seconds < 60) "$seconds" else "${seconds % 60}".padStart(2, '0'))
    return if (seconds < 60) under else "${message("duration.minutes", "${seconds / 60}")} $under"
}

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
    workItemLink: Regex,
    requestLink: Regex,
): Map<Long, RequestInfo> {
    fun done(closedAt: String?, status: String) = closedAt != null || statusIsSolvable(status, solvableStatuses)
    val known = links.filter { it.syncedAt != null }
        .associate { it.request to RequestInfo(it.version.orEmpty(), it.status, done(it.closedAt, it.status), it.subject, it.batch) }
        .toMutableMap()
    if (requests == null) return known
    val format = settings.sectionFormat(workItemLink, requestLink)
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
 * of [sync], the refresh of the cache from [tracker], then the run. A synchronisation runs apart from its request, which
 * waits for it during [patience], and its progress page reads the time on [ticks] (R41 to R43).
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
    patience: Duration = 1.seconds,
    ticks: TimeSource = TimeSource.Monotonic,
    now: () -> Instant = Instant::now,
) {
    val delivery = profile.deliveryTracker
    // A synchronisation outlives the request that started it (R41), and stops with the application.
    val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    monitor.subscribe(ApplicationStopped) { background.cancel() }
    val starting = Mutex()
    val last = AtomicReference<Running?>()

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
        val known = knownRequests(links, descriptions, settings, profile.requestTracker?.solvableStatuses.orEmpty(), sync.requests, delivery.workItemLink, requestLink = profile.requestLink)
        val linked = links.flatMap { link -> link.workItems.map { it to link.request } }.groupBy({ it.first }, { it.second })
        val today = LocalDate.parse("${now().atZone(ZoneId.systemDefault()).toLocalDate()}")
        return DependencyRun(on, settings, delivery.workItemLink, requestLink = profile.requestLink, requests = known, linked = linked, today = today)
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
     * [between], the run on what these writes would leave. A sentence of [between] leaves the run out, and says why; a
     * tracker that HERMES only reads gets neither (product R7).
     */
    suspend fun plan(failed: (String) -> Unit, step: (SyncStep) -> Unit = {}, between: suspend (LinkSync.Reading?) -> String? = { null }): Whole {
        val planning = PlanningTracker(tracker)
        val reading = sync.requests?.let {
            step(SyncStep.REQUESTS)
            sync.plan(it, planning.takeIf { tracker.writes }, failed = failed)
        }
        val changes = planning.writes.toList()
        val stopped = between(reading)
        val runs = stopped == null && tracker.writes
        if (runs && profile.dependencies != null) step(SyncStep.PLAN)
        val run = if (!runs) null else run(planning, reading?.result?.links, changes.filterIsInstance<PlannedChange.Update>().associate { it.after.number to it.after })
        val (planned, noRun) = try {
            run?.plan() to (stopped ?: message(if (tracker.writes) "sync.noRun" else "sync.readOnly").takeIf { run == null })
        } catch (e: TrackerException) {
            null to message("sync.runFailed", e.message.orEmpty()).also(failed)
        }
        return Whole(reading, run, Planned(reading?.sentence, reading?.failures.orEmpty(), changes, reading?.sections.orEmpty(), planned, noRun))
    }

    /**
     * Sends the writes of the [plan] of [run]; the sentence of its notice, whether one was sent, and whether one
     * failed. Its notes and its writes go to [entries] (history R4).
     */
    suspend fun apply(run: DependencyRun, plan: RunPlan, entries: Journal.Run): Triple<String, Boolean, Boolean> {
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
        val counts = RunStep.entries.map { step -> "${results.count { it.write.step == step }}" }
        val sentence = if (results.isEmpty()) {
            message("sync.runNothing")
        } else {
            message("sync.run", "${results.size - failed.size}", "${failed.size}", *counts.toTypedArray())
        }
        return Triple(sentence, failed.size < results.size, failed.isNotEmpty())
    }

    /**
     * "Synchronise everything", with the number of writes a person [confirmed] (dependencies R30, dry-run R6 to R9); it
     * says each [step] it starts, and answers how it ends and whether every refresh succeeded (R42, R43).
     */
    suspend fun everything(confirmed: Int?, entries: Journal.Run, step: (SyncStep) -> Unit): Pair<SyncEnd, Boolean> {
        val dry = sync.holds()
        val sentences = mutableListOf<String>()
        var fresh = false
        // Whether a step failed: a request or a work item of the links, a refresh, the run or one of its writes (application-theme R27).
        var failed = false
        val whole = plan(sync.failures(entries), step) { reading ->
            reading?.let { sync.keep(it, entries) }
            step(SyncStep.REFRESH)
            val (sentence, refreshed) = refresh(entries)
            fresh = refreshed
            failed = !refreshed
            sentences += sentence
            sentence.takeUnless { refreshed }
        }
        val planned = whole.planned
        dryRun.hold(Operation(message("sync.heading"), "/sync", "/sync"), planned, dry, confirmed)?.let { note ->
            if (planned.size > 0) entries.info(note)
            return SyncEnd(note, held = true) to fresh
        }
        if (planned.sections.isNotEmpty() || (tracker.writes && (whole.reading != null || planned.run != null))) step(SyncStep.SEND)
        whole.reading?.let {
            val (sentence, refused) = sync.send(it, entries)
            sentences.add(0, sentence)
            failed = failed || refused
        }
        if (whole.run != null) {
            // A run that could not be planned says why in place of its counts.
            val (sentence, wrote, refused) = planned.run?.let { apply(whole.run, it, entries) } ?: Triple(planned.noRun.orEmpty(), false, true)
            failed = failed || refused
            sentences += sentence
            // The pages show the cache: read again what the run wrote.
            if (wrote) {
                step(SyncStep.REREAD)
                refresh(entries, said = false).takeIf { !it.second }?.let {
                    fresh = false
                    failed = true
                    sentences += it.first
                }
            }
        }
        return SyncEnd(sentences.joinToString(" "), held = false, failed = failed) to fresh
    }

    /** How long the synchronisations of the project lasted, the oldest first (R43); none when the setting cannot be read. */
    fun durations(): List<RunDuration> =
        store.setting(delivery.apiUrl, delivery.project, RUN_DURATIONS)?.let { runCatching { Json.decodeFromString<List<RunDuration>>(it) }.getOrNull() }.orEmpty()

    /**
     * Starts a synchronisation apart from the request that asks for it (R41): it waits for its turn, runs, keeps how
     * long it lasted when it went to its end (R43), then leaves its notice and says where it ended.
     */
    suspend fun start(confirmed: Int?): Running {
        val kind = if (sync.holds()) PLANNED_RUN else SENT_RUN
        val running = Running(withContext(Dispatchers.IO) { runEstimate(durations(), kind) })
        // The rights of who asked go with it: the write lock reads them (roles-permissions R10).
        running.job = background.launch(currentCoroutineContext()[CurrentRole] ?: EmptyCoroutineContext, CoroutineStart.LAZY) {
            val end = try {
                sync.syncing.withLock {
                    val mark = ticks.markNow().also { running.started = it }
                    val (end, complete) = journal.record("sync") { entries -> everything(confirmed, entries) { running.step = it } }
                    if (complete) {
                        // To the second: the instants are compared as texts.
                        val lasted = RunDuration(if (end.held) PLANNED_RUN else SENT_RUN, mark.elapsedNow().inWholeMilliseconds / 1000.0, "${now().truncatedTo(ChronoUnit.SECONDS)}")
                        withContext(Dispatchers.IO) { store.saveSetting(delivery.apiUrl, delivery.project, RUN_DURATIONS, Json.encodeToString(keepRun(durations(), lasted))) }
                    }
                    end
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nobody waits for the answer any more: what stopped it is said where its result would be.
                val reason = e.message ?: e::class.simpleName.orEmpty()
                err("sync: $reason")
                SyncEnd(message("sync.stopped", reason), held = false, failed = true)
            }
            if (!end.held) notice.set(end.text, failed = end.failed)
            running.ended = if (end.held) HELD_PAGE else "/sync"
        }
        // Its page knows it before its first step runs, which would find no synchronisation otherwise.
        last.set(running)
        running.job.start()
        return running
    }

    routing {
        get("/sync") {
            val shown = notice.take()
            val dry = sync.holds()
            val sections = sync.requests?.writes == true
            val running = last.get()?.job?.isActive == true
            call.respondHtml {
                syncHead("sync.pageTitle")
                page("/sync", call.viewer) {
                    pageTitle(
                        message("sync.heading"),
                        line = { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) },
                        // What the page is there for stands beside its title (dependencies R30, application-theme R28).
                        actions = {
                            if (running) {
                                // One synchronisation at a time: the one that runs is followed, not started again (R41).
                                +message("sync.running")
                                +" "
                                a(href = PROGRESS_PAGE, classes = LINK_BUTTON) { +message("sync.follow") }
                            } else {
                                form(action = "/sync", method = FormMethod.post) { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("sync.button") } }
                                // In a dry run the button does as the preview, and keeps what it reads (dry-run R4).
                                if (!dry && (sections || (tracker.writes && (profile.dependencies != null || sync.requests != null)))) a(href = "/sync/preview", classes = LINK_BUTTON) { +message("sync.preview") }
                            }
                        },
                    )
                    lastNotice(shown)
                    if (tracker.writes || sections) dryRunState(dryRun.forced, dry, delivery) else p { +message("sync.readOnly") }
                    h2 { +message("sync.does") }
                    // The steps in their order, each one that this profile leaves out with its reason.
                    ol {
                        li {
                            +message(if (tracker.writes) "sync.step.requests" else "sync.step.requestsOnly")
                            if (sync.requests == null) under { +message(if (profile.requestTracker == null) "sync.noRequests" else "links.noKey") }
                            if (sections) under { +message("sync.step.sections") }
                        }
                        li { +message("sync.step.refresh") }
                        if (tracker.writes) li {
                            +message("sync.step.run")
                            if (profile.dependencies == null) under { +message("sync.noRun") }
                        }
                    }
                }
            }
        }
        post("/sync") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val confirmed = call.form().confirmed()
            val (running, mine) = starting.withLock {
                val current = last.get()?.takeIf { it.job.isActive }
                if (current != null) current to false else start(confirmed) to true
            }
            // A short one answers as it always did; a long one is followed on its page (R41).
            if (mine) withTimeoutOrNull(patience) { running.job.join() }
            call.seeOther(if (running.job.isCompleted) running.ended else PROGRESS_PAGE)
        }
        get(PROGRESS_PAGE) {
            val running = last.get()
            if (running == null || !running.job.isActive) return@get call.seeOther(running?.ended ?: "/sync")
            val spent = running.started?.elapsedNow()?.inWholeSeconds?.toInt() ?: 0
            call.respondHtml {
                pageHead(message("sync.progress.pageTitle"), reload = 2)
                page(PROGRESS_PAGE, call.viewer, reloads = true) {
                    pageTitle(
                        message("sync.progress.heading"),
                        line = { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) },
                        actions = { a(href = "/sync", classes = LINK_BUTTON) { +message("sync.progress.back") } },
                    )
                    p {
                        role = "status"
                        +message("sync.progress.step", message(running.step.key), spell(spent))
                    }
                    p {
                        progress {
                            max = "100"
                            // Never full before the end: the estimate is a mean, not a promise (R43).
                            if (running.estimate > 0) value = "${minOf(99, spent * 100 / running.estimate)}"
                            attributes["aria-label"] = message("sync.progress.bar")
                        }
                        +" "
                        +when {
                            running.estimate == 0 -> message("sync.progress.unknown")
                            spent < running.estimate -> message("sync.progress.left", spell(running.estimate - spent), spell(running.estimate))
                            else -> message("sync.progress.late", spell(running.estimate))
                        }
                    }
                    p { +message("sync.progress.goesOn") }
                }
            }
        }
        get("/sync/preview") {
            // Nothing is sent, and nothing read is kept.
            val planned = plan(failed = {}).planned
            val titles = withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number } }
            call.respondHtml {
                syncHead("preview.pageTitle")
                page("/sync/preview", call.viewer) {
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
