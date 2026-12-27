package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HeldRequestTracker
import com.skohscripts.hermes.core.HeldTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.RunPlan
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.dependencies.RunText
import com.skohscripts.hermes.core.links.PlannedSection
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.writes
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
    val on: Boolean
        get() = forced || when (store.setting(delivery.apiUrl, delivery.project, DRY_RUN)) {
            null -> byDefault
            "off" -> false
            // A value that is not understood never lets a write leave.
            else -> true
        }

    @Volatile
    var last: HeldBack? = null
        private set

    suspend fun isOn(): Boolean = withContext(Dispatchers.IO) { on }

    suspend fun turn(on: Boolean) = withContext(Dispatchers.IO) { store.saveSetting(delivery.apiUrl, delivery.project, DRY_RUN, if (on) "on" else "off") }

    /** The [connector] as the application uses it: whatever a page forgot to hold back is refused here (dry-run R1). */
    fun lock(connector: DeliveryTracker): DeliveryTracker = HeldTracker(connector, held = ::isOn)

    /** The same lock in front of a request tracker, whose descriptions a synchronisation may write (links R28). */
    fun lock(connector: RequestTracker): RequestTracker = HeldRequestTracker(connector, held = ::isOn)

    /** Whether [tracker] or [requests] would be written to, and the mode holds it back: a tracker that HERMES only reads has nothing to hold back (product R7). */
    suspend fun holds(tracker: DeliveryTracker?, requests: RequestTracker? = null): Boolean = (tracker?.writes != false || requests?.writes == true) && isOn()

    /** Where a form writes while the mode is on, `null` while it is off: asked once, at its start (dry-run R11 to R13). */
    suspend fun planning(tracker: DeliveryTracker): PlanningTracker? = if (holds(tracker)) PlanningTracker(tracker) else null

    /**
     * Keeps [planned] for the page of what was held back when nothing of [operation] is to be sent: it was asked in a
     * [dry] run (dry-run R7), or it plans more writes than are sent without asking, and than were [confirmed] (R9).
     * Answers the sentence of the history, or `null` when the writes may be sent.
     */
    fun hold(operation: Operation, planned: Planned, dry: Boolean, confirmed: Int? = null): String? {
        val writes = planned.size
        if (!dry && (writes <= WRITES_WITHOUT_ASKING || (confirmed != null && writes <= confirmed))) return null
        last = HeldBack(operation, planned, toConfirm = !dry)
        return message(if (dry) "held.note" else "held.note.toConfirm", writes)
    }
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
) {
    /** A write is one row of the list (dry-run § Business rules). */
    val size: Int get() = changes.size + sections.size + (run?.writes?.size ?: 0)
}

/** An operation whose writes were not sent (dry-run R7, R9). */
internal class HeldBack(val operation: Operation, val planned: Planned, val toConfirm: Boolean, val at: Instant = Instant.now())

/** The number of writes that a form confirms (dry-run R9); a text that is no such number confirms nothing. */
internal fun Parameters.confirmed(): Int? = this["confirmed"]?.trim()?.toIntOrNull()?.takeIf { it > 0 }

/** The page of what was held back, a block for each tracker of the product that the operation reached (product R4), and the switch of the mode (dry-run R4, R8). */
internal fun Application.dryRunPages(trackers: List<Reached>, store: LocalStore, notice: Notice) {
    // shortcut: the switch turns the mode of the first tracker, until the page "Synchronise" shows several (product R43, #257).
    val dryRun = trackers.first().dryRun
    routing {
        post("/sync/dry-run") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val on = when (call.form()["state"]) {
                "on" -> true
                "off" -> false
                else -> return@post call.respond(HttpStatusCode.BadRequest)
            }
            if (dryRun.forced) {
                notice.set(message("dryRun.forced"), failed = true)
            } else {
                dryRun.turn(on)
                notice.set(message(if (on) "dryRun.nowOn" else "dryRun.nowOff"))
            }
            call.seeOther("/sync")
        }
        get(HELD_PAGE) {
            val kept = trackers.mapNotNull { one -> one.dryRun.last?.let { one to it } }
            val held = kept.maxByOrNull { (_, last) -> last.at }?.second
            val blocks = kept.filter { (_, last) -> last.operation === held?.operation }.map { (one, last) ->
                val delivery = one.profile.deliveryTracker
                Triple(one, last.planned, withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number } })
            }
            // What the operation wrote to the trackers whose dry run is off.
            val written = if (trackers.size > 1) notice.take() else null
            call.respondHtml {
                pageHead(message("held.pageTitle"))
                page(HELD_PAGE, call.viewer) {
                    pageTitle(
                        message("held.heading"),
                        line = { if (trackers.size == 1) projectLine(trackers.single()) },
                        // Back to the page that asked, with its filters; to "Synchronise everything" when nothing was held.
                        actions = { a(href = held?.operation?.back ?: "/sync", classes = LINK_BUTTON) { +message(if (held == null) "preview.back" else "held.back") } },
                    )
                    lastNotice(written)
                    if (held == null) {
                        empty(message("held.none"))
                        return@page
                    }
                    p {
                        +"${held.operation.name} · "
                        span(MONO) { +localTime(held.at) }
                    }
                    p { +message(if (held.toConfirm) "held.toConfirm" else "held.dryRun") }
                    for ((one, planned, titles) in blocks) {
                        one.name?.let { name ->
                            h2 { +name }
                            p(SECONDARY) { projectLine(one) }
                        }
                        plannedWrites(planned, one.profile.deliveryTracker.project, "held.figure.total", one.name) { number -> titles[number]?.let { it.webUrl to it.title } }
                    }
                    held.operation.action?.takeIf { held.toConfirm }?.let { action ->
                        form(action = action, method = FormMethod.post) {
                            hiddenInput(name = "confirmed") { value = "${held.planned.size}" }
                            if (held.operation.filters.isNotEmpty()) hiddenInput(name = "back") { value = held.operation.filters }
                            p { button(type = ButtonType.submit) { +message("held.confirm", "${held.planned.size}") } }
                        }
                    }
                }
            }
        }
    }
}

private fun P.projectLine(of: Reached) = +message("page.projectLine", of.profile.deliveryTracker.project, Url(of.profile.deliveryTracker.apiUrl).host)

/** The state of the mode in a card, as a chip beside its name, with its button, on the page "Synchronise" (dry-run R4). */
internal fun FlowContent.dryRunState(forced: Boolean, on: Boolean, delivery: DeliveryTrackerSettings) = section("card state") {
    id = "dry-run"
    h2 {
        +"${message("dryRun.name")} "
        // An outline while nothing is written: the state to have in mind before reading what follows.
        if (forced || on) chip(message("dryRun.chip.on"), "watch") else chip(message("dryRun.chip.off"))
    }
    if (forced) {
        p { +message("dryRun.forced") }
        return@section
    }
    p { +message(if (on) "dryRun.on" else "dryRun.off") }
    if (on) note { +message("dryRun.on.hint", delivery.project, Url(delivery.apiUrl).host) }
    form(action = "/sync/dry-run", method = FormMethod.post) {
        hiddenInput(name = "state") { value = if (on) "off" else "on" }
        p { button(type = ButtonType.submit) { +message(if (on) "dryRun.turnOff" else "dryRun.turnOn") } }
    }
}

/**
 * What an operation read and would write (links R24, dependencies R31, dry-run R8): the writes counted by kind, with
 * the total under the name of [total], what was read, its failures, its notes, and one row for each write; [item]
 * gives the address and the title of a cached work item of the [tracker] of that name, when the product has several.
 */
internal fun FlowContent.plannedWrites(planned: Planned, project: String, total: String, tracker: String? = null, item: (Long) -> Pair<String, String>?) {
    val hasRun = planned.run != null || planned.noRun != null
    section("card") {
        attributes["aria-label"] = message("figures.label")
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
    if (planned.read != null) {
        if (hasRun) h2 { +message("preview.links.heading") }
        changesTable(planned.changes, project, hasRun, tracker, item)
    }
    if (planned.sections.isNotEmpty()) {
        h2 { +message("preview.sections.heading") }
        sectionsTable(planned.sections)
    }
    if (!hasRun) return
    if (planned.read != null) h2 { +message("preview.run.heading") }
    if (planned.run == null) p { +planned.noRun.orEmpty() } else runTable(planned.run, project, under = planned.read != null, tracker, item)
}

/** The [changes] in order: the work item, and what would change (links R24, dry-run R12). */
private fun FlowContent.changesTable(changes: List<PlannedChange>, project: String, withRun: Boolean, tracker: String?, item: (Long) -> Pair<String, String>?) {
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
private fun FlowContent.runTable(plan: RunPlan, project: String, under: Boolean, tracker: String?, item: (Long) -> Pair<String, String>?) {
    if (plan.notes.isNotEmpty()) {
        if (under) h3 { +message("preview.notes") } else h2 { +message("preview.notes") }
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
