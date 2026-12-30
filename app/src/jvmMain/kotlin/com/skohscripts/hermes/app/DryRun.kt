package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HeldRequestTracker
import com.skohscripts.hermes.core.HeldTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.RunPlan
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.dependencies.RunText
import com.skohscripts.hermes.core.links.PlannedSection
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.ExampleWord
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.core.writesLinks
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.P
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.hiddenInput
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import java.time.Instant
import kotlinx.html.id

/** The key of the mode among the settings of a project (dry-run R2). */
internal const val DRY_RUN = "dryRun"

/** The page of what was held back (dry-run R8). */
internal const val HELD_PAGE = "/sync/held"

/** The writes that a synchronisation sends without asking (dry-run R9): the default cap of WALL-E. */
private const val WRITES_WITHOUT_ASKING = 50

/** The labels that the notice of a theme names (dry-run R13). */
private const val LABELS_NAMED = 20

/**
 * The dry run of the project of [delivery] (dry-run R1 to R3): while it is on, nothing is written to its tracker,
 * whatever the connector. It is [forced] by the option of the command line, else kept in [store], and [byDefault] until
 * somebody chose. [last] is the last operation held back, in memory only.
 */
internal class DryRun(private val store: LocalStore, private val delivery: DeliveryTrackerSettings, val forced: Boolean = false, private val byDefault: Boolean = true) {
    /** Read at each use, from the disk: the mode may be changed while an operation runs. */
    val on: Boolean get() = forced || kept

    /** The mode that is kept, which the option of the command line leaves as it is (dry-run R3). */
    val kept: Boolean
        get() = when (store.setting(delivery.apiUrl, delivery.project, DRY_RUN)) {
            null -> byDefault
            "off" -> false
            // A value that is not understood never lets a write leave.
            else -> true
        }

    /** Whether somebody turned the mode on or off for this project (dry-run R2). */
    val chosen: Boolean get() = store.setting(delivery.apiUrl, delivery.project, DRY_RUN) != null

    @Volatile
    var last: HeldBack? = null
        private set

    suspend fun isOn(): Boolean = withContext(Dispatchers.IO) { on }

    suspend fun turn(on: Boolean) = withContext(Dispatchers.IO) { keep(on) }

    fun keep(on: Boolean) = store.saveSetting(delivery.apiUrl, delivery.project, DRY_RUN, if (on) "on" else "off")

    /** The [connector] as the application uses it: whatever a page forgot to hold back is refused here (dry-run R1). */
    fun lock(connector: DeliveryTracker): DeliveryTracker = HeldTracker(connector, held = ::isOn)

    /** The same lock in front of a request tracker, whose descriptions a synchronisation may write (links R28). */
    fun lock(connector: RequestTracker): RequestTracker = HeldRequestTracker(connector, held = ::isOn)

    /** Whether [tracker] would be written to, be it its links alone (product R77), and the mode holds it back: a tracker that HERMES only reads has nothing to hold back (product R7). */
    suspend fun holds(tracker: DeliveryTracker?): Boolean = tracker?.writesLinks != false && isOn()

    /** Where a form writes while the mode is on, `null` while it is off: asked once, at its start (dry-run R11 to R13). */
    suspend fun planning(tracker: DeliveryTracker): PlanningTracker? = if (holds(tracker)) PlanningTracker(tracker) else null

    /**
     * Keeps [planned] for the page of what was held back when nothing of [operation] is to be sent: it was asked in a
     * [dry] run (dry-run R7), or it plans more writes than are sent without asking, and than were [confirmed] (R9), its
     * [total] being that of every tracker it would write to (product R4). Answers the sentence of the history, or `null`
     * when the writes may be sent.
     */
    fun hold(operation: Operation, planned: Planned, dry: Boolean, confirmed: Int? = null, total: Int = planned.size): String? {
        val writes = planned.size
        if (!dry && (writes == 0 || total <= WRITES_WITHOUT_ASKING || (confirmed != null && total <= confirmed))) return null
        last = HeldBack(operation, planned, toConfirm = !dry)
        return message(if (dry) "held.note" else "held.note.toConfirm", writes)
    }
}

/**
 * The dry run of the request [tracker] (dry-run R2), kept under its address alone: a request has its number in the whole of it, and reading it whole or
 * not changes nothing of the mode. It is on again once HERMES, which wrote nothing there, [writes] to it. A tracker whose descriptions a former version wrote,
 * under the dry run of the page "Links", [links], goes on with that one's mode, taken once.
 */
internal fun requestDryRun(tracker: RequestTrackerSettings, writes: Boolean, store: LocalStore, links: DryRun, forced: Boolean, byDefault: Boolean): DryRun =
    DryRun(store, DeliveryTrackerSettings(tracker.provider, tracker.apiUrl, ""), forced, byDefault).also { own ->
        when {
            !byDefault -> Unit
            !writes -> if (!own.chosen || !own.kept) own.keep(true)
            !own.chosen && store.hasDescriptionBackups(tracker.apiUrl, "") -> own.keep(links.kept)
        }
    }

/** The request tracker of the page "Links" of [profile], which HERMES does not read whole, as one that it writes the sections of the requests to (links R28): it has a name in every product. */
internal fun requestsOf(profile: Profile, connector: DeliveryTracker, dryRun: DryRun): Reached = profile.requestTracker!!.let { tracker ->
    val settings = DeliveryTrackerSettings(tracker.provider, tracker.apiUrl, "", name = tracker.name, followed = true)
    Reached(profile.copy(deliveryTracker = settings), dryRun.lock(connector), dryRun, name = tracker.name.ifEmpty { message("dryRun.requests") })
}

/** These trackers and the one whose requests HERMES writes to, the [desk], which is one of them when it is read whole (product R77). */
internal fun List<Reached>.with(desk: Reached?): List<Reached> = if (desk == null || desk in this) this else this + desk

/** Those of the trackers of the product that HERMES may write to (product R7), the [desk] of the requests being one while it does (links R28). */
internal fun List<Reached>.writtenTo(desk: Reached?): List<Reached> = with(desk).filter { it.tracker.writesLinks || it === desk }

/** Those of the trackers whose writes the mode holds back now (dry-run R1, product R4). */
internal suspend fun List<Reached>.held(desk: Reached?): List<Reached> = writtenTo(desk).filter { it.dryRun.isOn() }

/** What a sentence calls those [held] among those [written]: by their names, or `null` when they are all that a profile without names writes to. */
private fun called(held: List<Reached>, written: List<Reached>): String? =
    if (held.size == written.size && held.any { it.name == null }) null else held.joinToString(", ") { it.name ?: message("dryRun.items") }

/** The last operation held back, with its part for each tracker that it reached (dry-run R8); none since the start gives an empty list. */
internal fun List<Reached>.heldBack(): List<Pair<Reached, HeldBack>> {
    val kept = mapNotNull { one -> one.dryRun.last?.let { one to it } }
    val held = kept.maxByOrNull { (_, last) -> last.at }?.second
    return kept.filter { (_, last) -> last.operation === held?.operation }
}

/** What a start says of the trackers that the mode holds (dry-run R3), by their names in a product of several (product R4); `null` when there are none. */
internal suspend fun List<Reached>.saidAtStart(desk: Reached?): String? {
    val held = held(desk).ifEmpty { return null }
    return "Dry run: nothing is written to ${called(held, writtenTo(desk)) ?: "the tracker"}."
}

/**
 * What the header of a page says of the mode (dry-run R5): the text of its chip, which names the trackers held while
 * HERMES writes to another (product R4), then its sentence; `null` while it holds none.
 */
internal suspend fun List<Reached>.saidInHeader(desk: Reached?): Pair<String, String>? {
    val held = held(desk).ifEmpty { return null }
    val written = writtenTo(desk)
    val names = called(held, written)
    val chip = message("dryRun.chip")
    return (if (held.size < written.size) "$chip · $names" else chip) to (if (names == null) message("dryRun.banner") else message("dryRun.banner.several", names))
}

/**
 * What asked for writes (dry-run R8): its [name], the page to go [back] to, and, for a synchronisation, the address its
 * confirmation is sent to, [action], with the [filters] of the page (R9).
 */
internal class Operation(val name: String, val back: String, val action: String? = null) {
    val filters: String get() = back.substringAfter('?', "")
}

/** What an operation read and would write, as the preview and the page of what was held back show it (links R24, dependencies R31, dry-run R8). */
internal class Planned(
    /** What was said of the work read, such as the counts of the requests; `null` when it reads none. */
    val read: String? = null,
    val failures: List<String> = emptyList(),
    val changes: List<PlannedChange> = emptyList(),
    /** The steering sections of the requests (links R28), written after the [changes]. */
    val sections: List<PlannedSection> = emptyList(),
    val run: RunPlan? = null,
    /** Why there is no run, when there should be one. */
    val noRun: String? = null,
    /** The labels that the project does not have, known once a page shows the writes ([checked]). */
    val newLabels: NewLabels = NewLabels(),
) {
    /** A write is one row of the list (dry-run § Business rules). */
    val size: Int get() = changes.size + sections.size + (run?.writes?.size ?: 0)
}

/** An operation whose writes were not sent (dry-run R7, R9). */
internal class HeldBack(val operation: Operation, val planned: Planned, val toConfirm: Boolean, val at: Instant = Instant.now())

/** The number of writes that a form confirms (dry-run R9); a text that is no such number confirms nothing. */
internal fun Parameters.confirmed(): Int? = this["confirmed"]?.trim()?.toIntOrNull()?.takeIf { it > 0 }

/** The page of what was held back, a block for each tracker of the product that the operation reached, that of the [requests] included, and the switch of the mode of each (dry-run R4, R8, product R4). */
internal fun Application.dryRunPages(trackers: List<Reached>, store: LocalStore, notice: Notice, requests: Reached? = null) {
    routing {
        for (one in trackers.with(requests)) post(one.at("/sync/dry-run")) {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.form()
            val on = when (form["state"]) {
                "on" -> true
                "off" -> false
                else -> return@post call.respond(HttpStatusCode.BadRequest)
            }
            if (one.dryRun.forced) {
                notice.set(one.said(message("dryRun.forced")), failed = true)
            } else if (!on && form["confirm"] == null && one.wordsWritten(store, trackers.linked, requests).isNotEmpty()) {
                notice.set(one.said(message("dryRun.unconfirmed")), failed = true)
            } else {
                one.dryRun.turn(on)
                notice.set(one.said(message(if (on) "dryRun.nowOn" else "dryRun.nowOff")))
            }
            call.seeOther("/sync")
        }
        get(HELD_PAGE) {
            val kept = trackers.with(requests).heldBack()
            val held = kept.maxByOrNull { (_, last) -> last.at }?.second
            val blocks = kept.map { (one, last) -> one.cached(store).let { Triple(one, last.checked(one.tracker, it), it) } }
            // What the operation wrote to the trackers whose dry run is off, and what it could not read (dry-run R7).
            val said = notice.take()
            call.respondHtml {
                pageHead(message("held.pageTitle"))
                page(HELD_PAGE, call.viewer) {
                    pageTitle(
                        message("held.heading"),
                        line = trackers.singleOrNull()?.let { one -> { projectLine(one) } },
                        // Back to the page that asked, with its filters; to "Synchronise everything" when nothing was held.
                        actions = { a(href = held?.operation?.back ?: "/sync", classes = LINK_BUTTON) { +message(if (held == null) "preview.back" else "held.back") } },
                    )
                    lastNotice(said, call.viewer)
                    if (held == null) {
                        empty(message("held.none"))
                        return@page
                    }
                    p {
                        +"${held.operation.name} · "
                        span(MONO) { +localTime(held.at) }
                    }
                    for ((one, last, cached) in blocks) {
                        val why = if (!last.toConfirm) "held.dryRun" else if (one.name == null) "held.toConfirm" else "held.toConfirm.several"
                        trackerWrites(one, last.planned, "held.figure.total", cached, message(why))
                    }
                    // One button for all of those that wait for it: their writes are counted together (product R4).
                    val waiting = blocks.filter { (_, last) -> last.toConfirm }
                    held.operation.action?.takeIf { waiting.isNotEmpty() }?.let { action ->
                        val writes = "${waiting.sumOf { (_, last) -> last.planned.size }}"
                        val names = waiting.mapNotNull { (one) -> one.name }
                        form(action = action, method = FormMethod.post) {
                            hiddenInput(name = "confirmed") { value = writes }
                            if (held.operation.filters.isNotEmpty()) hiddenInput(name = "back") { value = held.operation.filters }
                            p { button(type = ButtonType.submit) { +if (names.size < waiting.size) message("held.confirm", writes) else message("held.confirm.several", writes, names.joinToString(", ")) } }
                        }
                    }
                }
            }
        }
    }
}

internal fun P.projectLine(of: Reached) = of.profile.deliveryTracker.run { +if (project.isEmpty()) Url(apiUrl).host else message("page.projectLine", project, Url(apiUrl).host) }

/** The work items of the tracker as the cache has them, by number. */
internal suspend fun Reached.cached(store: LocalStore): Map<Long, WorkItem> =
    withContext(Dispatchers.IO) { store.workItems(profile.deliveryTracker.apiUrl, profile.deliveryTracker.project).associateBy { it.number } }

/** The state of the mode of the tracker [of] in a card, as a chip beside its name, with its button, on the page "Synchronise", and the [words] of the example that would be written there (dry-run R4, product R4); one [beside] others has a name, whatever the profile says. */
internal fun FlowContent.dryRunState(of: Reached, on: Boolean, words: List<ExampleWord>, viewer: Viewer?, beside: Boolean = false) = section("card state") {
    val forced = of.dryRun.forced
    val delivery = of.profile.deliveryTracker
    // The option of the command line holds every tracker: its card names none (dry-run R3).
    val name = (of.name ?: message("dryRun.items").takeIf { beside }).takeUnless { forced }
    id = of.place("dry-run")
    h2 {
        +message("dryRun.name")
        ofTracker(name)
        +" "
        // An outline while nothing is written: the state to have in mind before reading what follows.
        if (forced || on) chip(message("dryRun.chip.on"), "watch") else chip(message("dryRun.chip.off"))
    }
    if (forced) {
        p { +message("dryRun.forced") }
        writtenWords(words, of.profile, viewer)
        return@section
    }
    p { +message(if (on) "dryRun.on" else "dryRun.off") }
    if (on) note { +Url(delivery.apiUrl).host.let { host -> if (delivery.followed) message("dryRun.on.hint.requests", host) else message("dryRun.on.hint", delivery.project, host) } }
    writtenWords(words, of.profile, viewer)
    form(action = of.at("/sync/dry-run"), method = FormMethod.post) {
        hiddenInput(name = "state") { value = if (on) "off" else "on" }
        if (on) confirmWords(words, of)
        p {
            button(type = ButtonType.submit) {
                val turn = message(if (on) "dryRun.turnOff" else "dryRun.turnOn")
                if (of.name != null) attributes["aria-label"] = of.named(turn)
                +turn
            }
        }
    }
}

/**
 * What an operation would write to the tracker [of], as a block that its name opens in a product of several (product R4,
 * R43): its project line, [why] nothing was sent, then [plannedWrites], with the titles of the work items [cached].
 */
internal fun FlowContent.trackerWrites(of: Reached, planned: Planned, total: String, cached: Map<Long, WorkItem>, why: String? = null) {
    if (of.name != null) {
        h2 { +of.name }
        p(SECONDARY) { projectLine(of) }
    }
    if (why != null) p { +why }
    plannedWrites(planned, of.profile.deliveryTracker.project, total, of.name) { number -> cached[number]?.let { it.webUrl to it.title } }
}

/** A heading of what an operation would write, under the name of the [tracker] when it opens the block. */
internal fun FlowContent.blockHeading(tracker: String?, text: String, anchor: String? = null) =
    if (tracker == null) h2 { anchor?.let { id = it }; +text } else h3 { anchor?.let { id = it }; +text }

/**
 * What an operation read and would write (links R24, dependencies R31, dry-run R8): the writes counted by kind, with
 * the total under the name of [total], what was read, its failures, its notes, and one row for each write; [item]
 * gives the address and the title of a cached work item of the [tracker] of that name, when the product has several.
 */
private fun FlowContent.plannedWrites(planned: Planned, project: String, total: String, tracker: String?, item: (Long) -> Pair<String, String>?) {
    val hasRun = planned.run != null || planned.noRun != null
    section("card") {
        attributes["aria-label"] = listOfNotNull(message("figures.label"), tracker).joinToString(" · ")
        dl("figures") {
            figure(message(total, planned.size), "${planned.size}")
            // By kind when the operation has more than one: the writes of the links, then each step of the run.
            if (planned.read != null && (hasRun || planned.sections.isNotEmpty())) figure(message("preview.kind.links"), "${planned.changes.size}")
            if (planned.sections.isNotEmpty()) figure(message("preview.kind.sections"), "${planned.sections.size}")
            planned.run?.let { run -> for (step in RunStep.entries) figure(message("preview.step.${step.name}"), "${run.writes.count { it.step == step }}") }
        }
        val read = listOfNotNull(planned.read, planned.run?.let { message("preview.read", it.items) })
        if (read.isNotEmpty()) div("method") { for (sentence in read) p(SECONDARY) { +sentence } }
    }
    if (planned.failures.isNotEmpty()) ul { for (failure in planned.failures) li { +failure } }
    countedLabels(planned.newLabels)
    if (planned.read != null) {
        if (hasRun) blockHeading(tracker, message("preview.links.heading"))
        changesTable(planned.changes, planned.newLabels, project, hasRun, tracker, item)
    }
    if (planned.sections.isNotEmpty()) {
        blockHeading(tracker, message("preview.sections.heading"))
        sectionsTable(planned.sections)
    }
    if (!hasRun) return
    if (planned.read != null) blockHeading(tracker, message("preview.run.heading"))
    if (planned.run == null) p { +planned.noRun.orEmpty() } else runTable(planned.run, planned.newLabels, project, under = planned.read != null, tracker, item)
}

/** The [changes] in order: the work item, and what would change (links R24, dry-run R12). */
private fun FlowContent.changesTable(changes: List<PlannedChange>, new: NewLabels, project: String, withRun: Boolean, tracker: String?, item: (Long) -> Pair<String, String>?) {
    if (changes.isEmpty()) {
        empty(message("preview.nothing"))
        return
    }
    cardTable(message(if (withRun) "preview.links.caption" else "preview.caption", project)) {
        thead { tr { for (column in listOf("item", "change")) th(ThScope.col) { +message("preview.column.$column") } } }
        tbody {
            for (change in changes) {
                tr {
                    td { workItem(ItemRef(tracker, change.item), item) }
                    td {
                        val words = wouldChange(change)
                        if (change is PlannedChange.Update) {
                            +asSentence(words)
                            markedLabels(change.added, new)
                            if (change.before.description != change.after.description) descriptionLines(change.before.description, change.after.description)
                        } else {
                            +words
                        }
                    }
                }
            }
        }
    }
}

/** The planned writes of the dependency run, in order, with its notes, [under] the heading of the run when the page has one (dependencies R31). */
private fun FlowContent.runTable(plan: RunPlan, new: NewLabels, project: String, under: Boolean, tracker: String?, item: (Long) -> Pair<String, String>?) {
    if (plan.notes.isNotEmpty()) {
        if (under) h3 { +message("preview.notes") } else blockHeading(tracker, message("preview.notes"))
        ul { for (note in plan.notes) li { +note.worded() } }
    }
    if (plan.writes.isEmpty()) {
        empty(message("preview.nothing"))
        return
    }
    cardTable(message("preview.caption", project)) {
        thead { tr { for (column in listOf("item", "step", "change")) th(ThScope.col) { +message("preview.column.$column") } } }
        tbody {
            for (write in plan.writes) {
                tr {
                    td { workItem(ItemRef(tracker, write.item), item) }
                    td { +message("preview.step.${write.step.name}") }
                    td {
                        +write.says.worded()
                        markedLabels(write.added, new)
                        write.change?.description?.let { descriptionLines(write.read.orEmpty(), it) }
                    }
                }
            }
        }
    }
}

/** The steering [sections] in order (links R24): the request, and the lines of its description that would change. */
private fun FlowContent.sectionsTable(sections: List<PlannedSection>) = cardTable(message("preview.sections.caption")) {
    thead { tr { for (column in listOf("request", "change")) th(ThScope.col) { +message("preview.column.$column") } } }
    tbody {
        for (section in sections) {
            tr {
                td { span(MONO) { +"#${section.request}" } }
                td {
                    +message("preview.section")
                    descriptionLines(section.before, section.after)
                }
            }
        }
    }
}

private fun FlowContent.workItem(ref: ItemRef, item: (Long) -> Pair<String, String>?) {
    val cached = item(ref.number)
    span(MONO) { linked("$ref", cached?.first) }
    if (cached != null) +" ${cached.second}"
}

/** The text of a note or of a write in the language of the profile (dependencies R32): the sentence of each kind in the catalogue, with its arguments. */
internal fun RunText.worded(): String = worded { kind, values -> message("run.${kind.name}", *values.toTypedArray()) }

/** The lines of a description that a write would change, folded (dry-run R10). */
private fun FlowContent.descriptionLines(before: String, after: String) = details {
    val (old, new) = differingLines(before, after)
    summary { +message("held.description") }
    for ((name, lines) in listOf("before" to old, "after" to new)) {
        p { +message("held.description.$name") }
        if (lines.isEmpty()) p { +message("held.description.nothing") } else pre { +lines }
    }
}

/** Both texts from the first line that differs to the last one that differs (dry-run R10); a side without such a line is empty. */
internal fun differingLines(before: String, after: String): Pair<String, String> {
    val old = before.lines()
    val new = after.lines()
    val start = old.zip(new).takeWhile { (one, other) -> one == other }.size
    val end = old.drop(start).asReversed().zip(new.drop(start).asReversed()).takeWhile { (one, other) -> one == other }.size
    fun part(lines: List<String>) = lines.subList(start, lines.size - end).joinToString("\n")
    return part(old) to part(new)
}

/** The work item that a planned write changes. */
private val PlannedChange.item: Long
    get() = when (this) {
        is PlannedChange.Update -> after.number
        is PlannedChange.AddLink -> number
        is PlannedChange.RemoveLink -> number
        else -> error("not a write on a work item: $this")
    }

/** What [write] would change, in words (dry-run § Business rules), empty when nothing would. */
private fun wouldChange(write: PlannedChange): String {
    fun moved(key: String, old: String?, new: String?) = if (old.orEmpty() == new.orEmpty()) null else message(key, old.orEmpty().ifEmpty { "-" }, new.orEmpty().ifEmpty { "-" })
    return when (write) {
        is PlannedChange.Update -> labelChanges(write.before, write.after) + listOfNotNull(
            moved("held.change.milestone", write.before.milestone, write.after.milestone),
            moved("held.change.assignees", write.before.assignees.joinToString(", "), write.after.assignees.joinToString(", ")),
            message("history.item.description").takeIf { write.before.description != write.after.description },
            message(if (write.after.state == WorkItemState.OPEN) "held.change.itemReopened" else "held.change.itemClosed").takeIf { write.before.state != write.after.state },
        )
        is PlannedChange.AddLink -> listOf(message(if (write.type == LinkType.RELATES_TO) "preview.links.related" else "held.change.blockedBy", "${write.target}"))
        is PlannedChange.RemoveLink -> listOf(message("held.change.unlinked", write.target?.toString() ?: "-"))
        is PlannedChange.UpdateMilestone -> listOfNotNull(
            moved("held.change.title", write.before.title, write.after.title),
            moved("held.change.startDate", write.before.startDate, write.after.startDate),
            moved("held.change.dueDate", write.before.dueDate, write.after.dueDate),
            message("history.item.description").takeIf { write.before.description != write.after.description },
            message(if (write.after.open) "held.change.reopened" else "held.change.closed").takeIf { write.before.open != write.after.open },
        )
        else -> error("said by its own notice: $write")
    }.joinToString("; ")
}

private fun asSentence(words: String) = words.ifEmpty { message("held.change.nothing") }.replaceFirstChar(Char::uppercase) + "."

/** The notice of a form that would have written on work item [number] (dry-run R11): its own change first, then its links. */
internal fun PlanningTracker.itemNotice(item: ItemRef): String {
    val blockers = writes.filterIsInstance<PlannedChange.AddLink>().map { it.target }
    val said = writes.filterIsInstance<PlannedChange.Update>() + writes.filterIsInstance<PlannedChange.AddLink>() +
        // The "relates to" link that a blocking link replaces is part of the same write.
        writes.filterIsInstance<PlannedChange.RemoveLink>().filter { it.target !in blockers }
    val words = said.map(::wouldChange).filter { it.isNotEmpty() }.joinToString("; ")
    return message("held.notice", message("held.item", "$item", words.ifEmpty { message("held.change.nothing") }))
}

/** The notice of a form that would have created or changed a milestone or theme labels (dry-run R13). */
internal fun PlanningTracker.projectNotice(): String {
    fun named(key: String, names: List<String>): String {
        val more = names.size - LABELS_NAMED
        return message(key, names.take(LABELS_NAMED).joinToString(", ") + if (more > 0) " " + message("held.more", "$more") else "")
    }
    val said = when (val first = writes.first()) {
        is PlannedChange.CreateMilestone -> message("held.milestone.created", first.milestone.title)
        is PlannedChange.UpdateMilestone -> message("held.milestone.changed", first.before.title, wouldChange(first).ifEmpty { message("held.change.nothing") })
        is PlannedChange.CreateLabel -> message("held.label.created", first.label.name)
        is PlannedChange.RenameLabel -> named("held.labels.renamed", writes.filterIsInstance<PlannedChange.RenameLabel>().map { "${it.name} → ${it.newName}" })
        is PlannedChange.DeleteLabel -> named("held.labels.deleted", writes.filterIsInstance<PlannedChange.DeleteLabel>().map { it.name })
        else -> error("a write on a work item: $first")
    }
    return message("held.notice", said)
}
