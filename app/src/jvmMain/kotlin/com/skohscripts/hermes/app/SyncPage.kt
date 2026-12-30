package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.CurrentRole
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
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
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
    REREAD("sync.progress.reread");

    /** The name of the step when it is about the trackers [of], which it says when it is about one of several (product R8). */
    fun named(of: List<Reached> = emptyList()): String = message(key, of.size).let { of.singleOrNull()?.named(it) ?: it }
}

/** A synchronisation started from the page: its [estimate] in seconds, 0 without one, the name of its [step], and where it [ended] (dependencies R41 to R43). */
private class Running(val estimate: Int) {
    @Volatile var step = SyncStep.STARTING.named()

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
 * [elsewhere] tells them from the work items of other projects (product R18).
 */
internal suspend fun knownRequests(
    links: List<RequestLink>,
    descriptions: List<String>,
    settings: DependencySettings,
    solvableStatuses: List<String>,
    requests: RequestTracker?,
    workItemLink: Regex,
    requestLink: Regex,
    elsewhere: FarReader? = null,
): Map<Long, RequestInfo> {
    fun done(closedAt: String?, status: String) = closedAt != null || statusIsSolvable(status, solvableStatuses)
    val known = links.filter { it.syncedAt != null }
        .associate { it.request to RequestInfo(it.version.orEmpty(), it.status, done(it.closedAt, it.status), it.subject, it.batch) }
        .toMutableMap()
    if (requests == null) return known
    val format = settings.sectionFormat(workItemLink, requestLink, elsewhere)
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
 * "Synchronise everything" and the preview of the dependency run (dependencies R29 to R31, links R15), over the [trackers]
 * of the product (product R8): the request sync of [sync], the refresh of every cache, then the run of each tracker. A
 * synchronisation runs apart from its request, which waits for it during [patience], and its progress page reads the
 * time on [ticks] (R41 to R43).
 */
internal fun Application.syncPage(
    trackers: List<Reached>,
    store: LocalStore,
    notice: Notice,
    sync: LinkSync,
    err: (String) -> Unit,
    patience: Duration = 1.seconds,
    ticks: TimeSource = TimeSource.Monotonic,
    now: () -> Instant = Instant::now,
) {
    // The links of the requests are those of one tracker (product R49).
    val ofLinks = trackers.linked
    val journals = trackers.map { Journal(store, it.profile) }
    // How long a synchronisation lasts belongs to the product, which is kept under the name of its profile (product § Data model).
    val (host, project) = ofLinks.profile.deliveryTracker.let { if (ofLinks.name == null) it.apiUrl to it.project else "" to ofLinks.profile.name }
    // A synchronisation outlives the request that started it (R41), and stops with the application.
    val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    monitor.subscribe(ApplicationStopped) { background.cancel() }
    val starting = Mutex()
    val last = AtomicReference<Running?>()

    /**
     * The run of the tracker [of] with what is known of the requests and the requests of the links; `null` without
     * dependency settings. It reads [on] the planning tracker, with the links as just [read] and the work items their
     * writes [changed] (links R24), and what its work items have with those of [other] projects (product R18).
     */
    suspend fun run(of: Reached, on: PlanningTracker, read: List<RequestLink>?, changed: Map<Long, WorkItem>, other: TrackerLinks?): DependencyRun? {
        val profile = of.profile
        val delivery = profile.deliveryTracker
        val settings = profile.dependencies ?: return null
        val (links, descriptions) = withContext(Dispatchers.IO) {
            (read ?: if (profile.requestTracker != null) sync.links.all() else emptyList()) to
                store.workItems(delivery.apiUrl, delivery.project).map { (changed[it.number] ?: it).description }
        }
        // A link names a work item of its tracker by the number alone, which another tracker may have too (product R8): one that the
        // page "Links" does not cover keeps the links recorded while it did (R49).
        val own = if (of === ofLinks || profile.requestTracker == null) links else withContext(Dispatchers.IO) { LinkStore(store, delivery).all() }
        val known = knownRequests(own + links, descriptions, settings, profile.requestTracker?.solvableStatuses.orEmpty(), sync.requests, delivery.workItemLink, requestLink = profile.requestLink, elsewhere = other?.reader)
        val linked = own.flatMap { link -> link.workItems.map { it to link.request } }.groupBy({ it.first }, { it.second })
        val today = LocalDate.parse("${now().atZone(ZoneId.systemDefault()).toLocalDate()}")
        return DependencyRun(on, settings, delivery.workItemLink, requestLink = profile.requestLink, requests = known, linked = linked, today = today, across = other)
    }

    /**
     * Refreshes the cache of [these] trackers: the counts of those read, added up, what is said of each of the others
     * (product R8), and what to do about them (providers R46). Each has its entry in its run of [entries], a success only
     * when [said] (history R3).
     */
    suspend fun refresh(these: List<Reached>, entries: Map<Reached, Journal.Run>, said: Boolean = true): Triple<String?, Map<Reached, String>, List<Advice>> {
        val all = refreshProduct(these, store, trackers)
        val unread = withContext(Dispatchers.IO) { all.mapNotNull { one -> one.unread(store)?.let { one.of to it } } }.toMap()
        for (one in all) {
            val why = unread[one.of]
            if (why != null) {
                err("sync: $why")
                entries.getValue(one.of).error(why)
            } else if (said) {
                entries.getValue(one.of).ok(withContext(Dispatchers.IO) { one.waiting(store) } ?: listOf(one).done().orEmpty())
            }
        }
        return Triple(all.done(), unread, all.mapNotNull { it.advice })
    }

    /**
     * Plans a whole synchronisation and sends nothing (dry-run R6, links R24): what the links would write, then, after
     * [between], the run of each tracker on what these writes would leave. A sentence of [between] leaves out the run of
     * its tracker, and says why; a tracker that HERMES only reads gets neither (product R7). What fails goes to [entries],
     * and is said nowhere without them.
     */
    suspend fun plan(
        entries: Map<Reached, Journal.Run>? = null,
        step: (SyncStep, List<Reached>) -> Unit = { _, _ -> },
        between: suspend (LinkSync.Reading?) -> Map<Reached, String> = { emptyMap() },
    ): List<Whole> {
        val planning = trackers.associateWith { PlanningTracker(it.tracker) }
        val links = planning.getValue(ofLinks)
        val reading = sync.requests?.let { requests ->
            step(SyncStep.REQUESTS, emptyList())
            sync.plan(requests, links.takeIf { ofLinks.tracker.writes }, failed = entries?.let { sync.failures(it.getValue(ofLinks)) } ?: {})
        }
        val changes = links.writes.toList()
        val stopped = between(reading)
        // What a person said of two work items is known to HERMES only: the run writes in the trackers (product R71).
        val across = withContext(Dispatchers.IO) { store.linksOf(trackers, answers = false) }
        val sections = reading?.sections.orEmpty()
        val desk = sync.desk
        // The requests that HERMES does not read whole come last: their sections are written after the work items (links R29).
        val others = listOfNotNull(desk).filter { reading != null && it !in trackers }.map { Whole(it, null, null, Planned(sections = sections), reading) }
        return planning.map { (of, on) ->
            val writes = of.tracker.writes
            val runs = writes && of !in stopped
            if (runs && of.profile.dependencies != null) step(SyncStep.PLAN, listOf(of))
            val changed = if (of === ofLinks) changes else emptyList()
            val run = if (!runs) null else run(of, on, reading?.result?.links, changed.filterIsInstance<PlannedChange.Update>().associate { it.after.number to it.after }, across[of])
            val (planned, noRun) = try {
                run?.plan() to (stopped[of] ?: message(if (writes) "sync.noRun" else "sync.readOnly").takeIf { run == null && (writes || of.onlyRead) })
            } catch (e: TrackerException) {
                val why = message("sync.runFailed", e.message.orEmpty())
                if (entries != null) {
                    err("sync: ${of.said(why)}")
                    entries.getValue(of).error(why)
                }
                null to why
            }
            val read = reading.takeIf { of === ofLinks }
            Whole(of, read, run, Planned(read?.sentence, read?.failures.orEmpty(), changed, if (of === desk) sections else emptyList(), planned, noRun), reading.takeIf { of === desk })
        } + others
    }

    /**
     * Sends the writes of the [plan] of [run] to the tracker [of]; the sentence of its notice, whether one was sent, and
     * whether one failed. Its notes and its writes go to [entries] (history R4).
     */
    suspend fun apply(of: Reached, run: DependencyRun, plan: RunPlan, entries: Journal.Run): Triple<String, Boolean, Boolean> {
        plan.notes.forEach {
            err("sync: ${of.said("note: ${it.english}")}")
            entries.info(it.worded())
        }
        val results = run.apply(plan.writes, to = of.tracker)
        val failed = results.filter { it.error != null }
        failed.forEach { err("sync: ${of.ref(it.write.item)}: ${it.write.text}: ${it.error}") }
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
     * "Synchronise everything", with the number of writes a person [confirmed] (dependencies R30, dry-run R6 to R9): every
     * tracker is planned before the first one is written to (product R8). It says each [step] it starts, with the trackers
     * it is about, and answers how it ends, of which kind it was, and whether every refresh succeeded (R42, R43).
     */
    suspend fun everything(confirmed: Int?, entries: Map<Reached, Journal.Run>, step: (SyncStep, List<Reached>) -> Unit): Triple<SyncEnd, String, Boolean> {
        val desk = sync.desk
        // A request tracker that would receive nothing holds nothing back: its page would say nothing of what the others received.
        val dry = trackers.held(desk)
        val sentences = mutableListOf<String>()
        val ofTheLinks = mutableListOf<String>()
        val advice = mutableListOf<Advice>()
        var fresh = false
        // Whether a step failed: a request or a work item of the links, a refresh, a run or one of its writes (application-theme R27).
        var failed = false
        val wholes = plan(entries, step) { reading ->
            reading?.let { sync.keep(it, entries.getValue(ofLinks)) }
            step(SyncStep.REFRESH, trackers)
            val (read, unread, toDo) = refresh(trackers, entries)
            fresh = unread.isEmpty()
            failed = !fresh
            sentences += listOfNotNull(read) + unread.values
            advice += toDo
            unread
        }
        val operation = Operation(message("sync.heading"), "/sync", "/sync")
        // The writes of all the trackers that would receive some are counted together (dry-run R9, product R4).
        val total = wholes.sumOf { if (it.of in dry) 0 else it.planned.size }
        val (held, sent) = wholes.partition { one ->
            val note = one.of.dryRun.hold(operation, one.planned, dry = one.of in dry && (one.of.tracker.writes || one.planned.size > 0), confirmed, total)
            // The sections are told in the history of the links, as when they are written (links R29).
            if (note != null && one.planned.size > 0) if (one.sections == null) entries.getValue(one.of).info(note) else entries.getValue(ofLinks).info(one.of.said(note))
            note != null
        }
        val wrote = mutableListOf<Reached>()
        for (one in sent) {
            val planned = one.planned
            if (planned.sections.isNotEmpty() || (one.of.tracker.writes && (one.reading != null || planned.run != null))) step(SyncStep.SEND, listOf(one.of))
            one.reading?.let {
                val (sentence, refused) = sync.sendItems(it, entries.getValue(one.of))
                ofTheLinks += sentence
                failed = failed || refused
            }
            one.sections?.let { ofTheLinks += listOfNotNull(sync.sendSections(it, entries.getValue(ofLinks))) }
            if (one.run != null) {
                // A run that could not be planned says why in place of its counts.
                val (sentence, some, refused) = planned.run?.let { apply(one.of, one.run, it, entries.getValue(one.of)) } ?: Triple(planned.noRun.orEmpty(), false, true)
                failed = failed || refused
                sentences += one.of.said(sentence)
                if (some) wrote += one.of
            }
        }
        if (ofTheLinks.isNotEmpty()) sentences.add(0, ofLinks.said(ofTheLinks.joinToString(" ")))
        // The pages show the cache: read again what the runs wrote.
        if (wrote.isNotEmpty()) {
            step(SyncStep.REREAD, wrote)
            val (_, unread, toDo) = refresh(wrote, entries, said = false)
            if (unread.isNotEmpty()) {
                fresh = false
                failed = true
                sentences += unread.values
                advice += toDo
            }
        }
        val kind = if (held.isNotEmpty() && sent.all { it.planned.size == 0 }) PLANNED_RUN else SENT_RUN
        return Triple(SyncEnd(sentences.joinToString(" "), held = held.isNotEmpty(), failed = failed, advice, sent = sent.any { it.of.tracker.writes || it.reading != null || it.planned.size > 0 }), kind, fresh)
    }

    /** How long the synchronisations lasted, the oldest first (R43); none when the setting cannot be read. */
    fun durations(): List<RunDuration> =
        store.setting(host, project, RUN_DURATIONS)?.let { runCatching { Json.decodeFromString<List<RunDuration>>(it) }.getOrNull() }.orEmpty()

    /**
     * Starts a synchronisation apart from the request that asks for it (R41): it waits for its turn, runs, keeps how
     * long it lasted when it went to its end (R43), then leaves its notice and says where it ended.
     */
    suspend fun start(confirmed: Int?): Running {
        val held = trackers.held(sync.desk)
        val kind = if (held.isNotEmpty() && held.size == trackers.writtenTo(sync.desk).size) PLANNED_RUN else SENT_RUN
        val running = Running(withContext(Dispatchers.IO) { runEstimate(durations(), kind) })
        // The rights of who asked go with it: the write lock reads them (roles-permissions R10).
        running.job = background.launch(currentCoroutineContext()[CurrentRole] ?: EmptyCoroutineContext, CoroutineStart.LAZY) {
            val end = try {
                sync.syncing.withLock {
                    val mark = ticks.markNow().also { running.started = it }
                    val (end, was, complete) = journals.record("sync") { runs -> everything(confirmed, trackers.zip(runs).toMap()) { step, of -> running.step = step.named(of) } }
                    if (complete) {
                        // To the second: the instants are compared as texts.
                        val lasted = RunDuration(was, mark.elapsedNow().inWholeMilliseconds / 1000.0, "${now().truncatedTo(ChronoUnit.SECONDS)}")
                        withContext(Dispatchers.IO) { store.saveSetting(host, project, RUN_DURATIONS, Json.encodeToString(keepRun(durations(), lasted))) }
                    }
                    end
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nobody waits for the answer any more: what stopped it is said where its result would be.
                err("sync: ${e.message ?: e::class.simpleName.orEmpty()}")
                SyncEnd(message("sync.stopped", e.message ?: message("error.unexpected")), held = false, failed = true)
            }
            // The page of what was held back says what the other trackers received (product R4), and what to do about one that was not read (dry-run R7).
            if (end.sent || ofLinks.name != null || end.advice.isNotEmpty()) notice.set(Said(end.text, end.failed, end.advice))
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
            val desk = sync.desk
            val written = trackers.writtenTo(desk)
            val dry = trackers.held(desk)
            val words = written.wordsWritten(store, ofLinks, desk)
            val running = last.get()?.job?.isActive == true
            call.respondHtml {
                syncHead("sync.pageTitle")
                page("/sync", call.viewer) {
                    pageTitle(
                        message("sync.heading"),
                        line = { projectLines(trackers, { it }) },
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
                                val sends = (written - dry).any { it === desk || (it.tracker.writes && ((it === ofLinks && sync.requests != null) || it.profile.dependencies != null)) }
                                if (sends) a(href = "/sync/preview", classes = LINK_BUTTON) { +message("sync.preview") }
                            }
                        },
                    )
                    lastNotice(shown, call.viewer)
                    // The option of the command line holds them all: one card says it (dry-run R3).
                    for (one in if (ofLinks.dryRun.forced) written.take(1) else written) dryRunState(one, one in dry, words.getValue(one), call.viewer, beside = written.size > 1)
                    for (one in trackers - written) if (one.onlyRead) p { +one.said(message("sync.readOnly")) }
                    h2 { +message("sync.does") }
                    // The steps in their order, each one that this profile leaves out with its reason.
                    ol {
                        li {
                            +message(if (ofLinks.tracker.writes) "sync.step.requests" else "sync.step.requestsOnly")
                            if (sync.requests == null) under { if (ofLinks.profile.requestTracker == null) +message("sync.noRequests") else keyless(sync, call.viewer) }
                            if (desk != null) under { +message("sync.step.sections") }
                        }
                        li { +message("sync.step.refresh") }
                        val runs = trackers.filter { it.tracker.writes }
                        if (runs.isNotEmpty()) li {
                            +message("sync.step.run")
                            for (one in runs) if (one.profile.dependencies == null) under { +one.said(message("sync.noRun")) }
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
                        line = { projectLines(trackers, { it }) },
                        actions = { a(href = "/sync", classes = LINK_BUTTON) { +message("sync.progress.back") } },
                    )
                    p {
                        role = "status"
                        +message("sync.progress.step", running.step, spell(spent))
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
            val blocks = plan().filter { it.of in trackers || it.planned.size > 0 }.map { one -> one.of.cached(store).let { Triple(one.of, one.planned.checked(one.of.tracker, it), it) } }
            call.respondHtml {
                syncHead("preview.pageTitle")
                page("/sync/preview", call.viewer) {
                    pageTitle(
                        message("preview.heading"),
                        line = trackers.singleOrNull()?.let { one -> { projectLine(one) } },
                        actions = { a(href = "/sync", classes = LINK_BUTTON) { +message("preview.back") } },
                    )
                    for ((of, planned, cached) in blocks) trackerWrites(of, planned, "preview.figure.total", cached)
                }
            }
        }
    }
}

/** A whole synchronisation as planned for the tracker [of]: what the sync of the links read for it, the dependency run, `null` without one, what both would write, and the [sections] of its requests when it is their tracker (links R28). */
private class Whole(val of: Reached, val reading: LinkSync.Reading?, val run: DependencyRun?, val planned: Planned, val sections: LinkSync.Reading? = null)

private fun HTML.syncHead(titleKey: String) {
    pageHead(message(titleKey))
}
