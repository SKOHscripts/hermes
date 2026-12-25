package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.ItemEdit
import com.skohscripts.hermes.core.backlog.blockerLinks
import com.skohscripts.hermes.core.backlog.isEmpty
import com.skohscripts.hermes.core.backlog.planEdit
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.descriptionsEquivalent
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span

/** The value of the milestone list that removes the milestone (backlog R12). */
internal const val REMOVE_MILESTONE = "-"

/** What separates the numbers typed in "Add blockers" (backlog R13): spaces and commas. */
private val BETWEEN_NUMBERS = Regex("[\\s,]+")

/** The labels of a text of the form, between commas. */
private fun labels(text: String?) = text.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)

/** What the form of R8 sent, as the edit that [planEdit] reads (backlog § Business rules). */
private fun Parameters.itemEdit() = ItemEdit(
    state = this["state"],
    priority = this["priority"],
    milestone = this["milestone"],
    assigneeId = this["assignee"]?.trim()?.toLongOrNull(),
    addLabels = labels(this["addLabels"]),
    removeLabels = labels(this["removeLabels"]),
    themes = if (this["manageThemes"] == null) null else getAll("themes").orEmpty(),
    newThemes = this["newThemes"].orEmpty(),
)

/**
 * The edit of one open work item (backlog R8 to R10): its form, and the write of what the form asks, sent to
 * [tracker], whose answer replaces the cached item in [store]; while [dryRun] is on, the forms say what they would
 * have written (dry-run R11, R12).
 */
internal fun Application.backlogEdit(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, dryRun: DryRun) {
    val delivery = profile.deliveryTracker

    /** The open cached item of that number, or `null`: a closed item is not edited. */
    fun openItem(number: String?): WorkItem? =
        number?.toLongOrNull()?.let { wanted -> store.workItems(delivery.apiUrl, delivery.project).firstOrNull { it.number == wanted && it.state == WorkItemState.OPEN } }

    // The blockers are edited when the profile says how the section is written and the tracker writes descriptions (backlog R13).
    val dependencies = profile.dependencies?.takeIf { Capability.DESCRIPTION_WRITES in tracker.capabilities }
    val format = dependencies?.sectionFormat(GitLabTracker.WORK_ITEM_LINK)

    /**
     * [change] with the description that the blockers chosen in [form] ask, after the link writes sent [to] the
     * tracker, and the count of these (backlog R14). Throws [TrackerException] when a read fails.
     */
    suspend fun withBlockers(to: DeliveryTracker, item: WorkItem, change: WorkItemChange, form: Parameters): Pair<WorkItemChange, Int> {
        if (dependencies == null || format == null || form["manageBlockers"] == null) return change to 0
        // The boxes left ticked and the numbers typed, a piece that is no number left out, in the order of the numbers,
        // as the list of the page sent them before it had a field to type in (backlog R13).
        val typed = form["addBlockers"].orEmpty().split(BETWEEN_NUMBERS).map { it.removePrefix("#") }
        val wanted = (form.getAll("blockedBy").orEmpty() + typed).mapNotNull(String::toLongOrNull).filter { it > 0 && it != item.number }.distinct().sorted()
        if (wanted.toSet() == declaredBlockers(item.description, format).workItems.toSet()) return change to 0
        val live = to.workItem(item.number)
        var written = 0
        var synced: List<Long>? = null
        if (dependencies.nativeLinks && Capability.LINKS in tracker.capabilities) {
            // The links first: a blocker removed from the section alone would come back at the next run (dependencies R5).
            val links = blockerLinks(live, to.links(item.number), wanted)
            val present = links.present.toMutableList()
            for (blocker in links.mutual) err("edit: " + message("edit.mutual", "${item.number}", "$blocker"))
            for ((blocker, relatesTo) in links.add) {
                try {
                    relatesTo?.let { to.removeLink(item.number, it) }
                    to.addLink(item.number, blocker, LinkType.IS_BLOCKED_BY)
                    present += blocker
                    written++
                } catch (e: TrackerException) {
                    err("edit: " + message("edit.linkFailed", "${item.number}", "$blocker", e.message.orEmpty()))
                }
            }
            for ((blocker, linkId) in links.remove) {
                try {
                    to.removeLink(item.number, linkId)
                    written++
                } catch (e: TrackerException) {
                    present += blocker
                    err("edit: " + message("edit.linkFailed", "${item.number}", "$blocker", e.message.orEmpty()))
                }
            }
            synced = present
        }
        val steering = Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end)
        val description = withBlockedBySection(live.description, wanted, emptyMap(), synced, format, steering)
        return (if (descriptionsEquivalent(description, live.description)) change else change.copy(description = description)) to written
    }

    routing {
        get("/work-items/{number}/edit") {
            val back = address(call.request.queryParameters.backlogFilter())
            val found = withContext(Dispatchers.IO) {
                openItem(call.parameters["number"])?.let { item ->
                    Triple(item, store.milestones(delivery.apiUrl, delivery.project).filter { it.open }, store.workItems(delivery.apiUrl, delivery.project))
                }
            } ?: return@get call.respond(HttpStatusCode.NotFound)
            val (item, milestones, cached) = found
            val (members, membersError) = try {
                tracker.members() to null
            } catch (e: TrackerException) {
                emptyList<Member>() to e.message.orEmpty()
            }
            val themes = profile.dependencies?.themes
            val known = if (themes == null) emptyList() else cached.flatMap { themeNames(it, themes.prefix, themes.separator) }.distinct().sorted()
            val blockers = format?.let {
                val others = cached.associateBy { other -> other.number }
                // A declared blocker that the cache does not hold has its box too, so that saving does not drop it.
                declaredBlockers(item.description, it).workItems.distinct().sorted().map { number ->
                    val other = others[number]
                    Blocker(number, if (other == null) "#$number" else message(if (other.state == WorkItemState.OPEN) "edit.blocker" else "edit.closedBlocker", "$number", other.title))
                }
            }
            call.respondHtml {
                pageHead(message("edit.title", "${item.number}"))
                page(call.request.path(), call.viewer) {
                    pageTitle(
                        "#${item.number} ${item.title}",
                        line = {
                            +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
                            +" · "
                            itemState(item, profile.dependencies?.workflowStates)
                            if (item.webUrl.startsWith("https://") || item.webUrl.startsWith("http://")) {
                                +" · "
                                a(href = item.webUrl) { +message("dashboard.tracker") }
                            }
                        },
                    ) {
                        a(href = back, classes = LINK_BUTTON) { +message("edit.back") }
                    }
                    editForm(profile, item, milestones, members, membersError, known, blockers, back)
                }
            }
        }
        post("/work-items/bulk") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val back = address(call.request.queryParameters.backlogFilter())
            val form = call.receiveParameters()
            val themes = profile.dependencies?.themes
            val edit = ItemEdit(
                milestone = form["milestone"]?.takeIf { it.isNotEmpty() && it != REMOVE_MILESTONE },
                removeMilestone = form["milestone"] == REMOVE_MILESTONE,
                addLabels = labels(form["addLabels"]) + listOfNotNull(form["addTheme"]?.takeIf { it.isNotEmpty() && themes != null }?.let { themes!!.prefix + it }),
                removeLabels = labels(form["removeLabels"]) + listOfNotNull(form["removeTheme"]?.takeIf { it.isNotEmpty() && themes != null }?.let { themes!!.prefix + it }),
            )
            val selected = form.getAll("item").orEmpty().mapNotNull(String::toLongOrNull).toSet()
            val planned = withContext(Dispatchers.IO) {
                val milestones = store.milestones(delivery.apiUrl, delivery.project)
                store.workItems(delivery.apiUrl, delivery.project).filter { it.number in selected }.map { it to planEdit(it, edit, profile.dependencies, milestones) }
            }
            val changes = planned.filterNot { it.second.isEmpty() }
            if (planned.isEmpty() || edit == ItemEdit()) {
                notice.set(message("bulk.nothing"))
                return@post call.seeOther(back)
            }
            val failures = mutableListOf<String>()
            val planning = dryRun.planning(tracker)
            for ((item, change) in changes) {
                // A failure on one item does not stop the others (BKL-29).
                try {
                    val changed = (planning ?: tracker).update(item.number, change)
                    if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, profile.tracking()) }
                } catch (e: TrackerException) {
                    err("edit: #${item.number}: ${e.message}")
                    failures += "#${item.number} (${e.message})"
                }
            }
            if (planning != null) {
                val held = Planned(message("held.already", "${planned.size - changes.size}"), failures.map { message("bulk.failed", it) }, planning.writes)
                dryRun.hold(Operation(message("bulk.heading"), back), held, dry = true)
                return@post call.seeOther(HELD_PAGE)
            }
            val result = message("bulk.result", changes.size - failures.size, planned.size - changes.size)
            notice.set(if (failures.isEmpty()) result else "$result ${message("bulk.failed", failures.joinToString(", "))}", failed = failures.isNotEmpty())
            call.seeOther(back)
        }
        post("/work-items/{number}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val back = address(call.request.queryParameters.backlogFilter())
            val form = call.receiveParameters()
            val planned = withContext(Dispatchers.IO) {
                openItem(call.parameters["number"])?.let { it to planEdit(it, form.itemEdit(), profile.dependencies, store.milestones(delivery.apiUrl, delivery.project)) }
            } ?: return@post call.respond(HttpStatusCode.NotFound)
            val item = planned.first
            val planning = dryRun.planning(tracker)
            val to = planning ?: tracker
            try {
                val (change, linkWrites) = withBlockers(to, item, planned.second, form)
                if (!change.isEmpty()) {
                    val changed = to.update(item.number, change)
                    if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, profile.tracking()) }
                }
                val nothing = change.isEmpty() && linkWrites == 0
                notice.set(if (planning != null && !nothing) planning.itemNotice(item.number) else message(if (nothing) "edit.nothing" else "edit.done", "${item.number}"))
            } catch (e: TrackerException) {
                val failed = message("edit.failed", "${item.number}", e.message.orEmpty())
                err("edit: $failed")
                notice.set(failed, failed = true)
            }
            call.seeOther(back)
        }
    }
}

/** The themes a work item carries, without the prefix (work-queues R20). */
internal fun themeNames(item: WorkItem, prefix: String, separator: String) =
    item.labels.filter { it.startsWith(prefix) }.map { it.substring(prefix.length) }.filterNot { it.startsWith(separator) }

/** A blocker that the description of the item declares, a box of "Blocked by" (backlog R13). */
private class Blocker(val number: Long, val text: String)

/** "unchanged: <what the item has>", the first choice of a list of the edit form: it still sends nothing (backlog R8). */
private fun unchanged(values: List<String>) = message("edit.unchanged.value", values.joinToString(", ").ifEmpty { message("edit.none") })

private fun FlowContent.editForm(
    profile: Profile,
    item: WorkItem,
    milestones: List<Milestone>,
    members: List<Member>,
    membersError: String?,
    knownThemes: List<String>,
    blockers: List<Blocker>?,
    back: String,
) =
    form(action = "/work-items/${item.number}${back.removePrefix("/work-items")}", method = FormMethod.post) {
        // Each list opens on what the item has, said without being sent: the value of that first choice is empty.
        fun choice(name: String, has: List<String>, values: List<Pair<String, String>>) = p {
            label {
                +message("edit.$name")
                +" "
                select {
                    this.name = name
                    option {
                        value = ""
                        +unchanged(has)
                    }
                    for ((value, text) in values) {
                        option {
                            this.value = value
                            +text
                        }
                    }
                }
            }
        }
        fun text(name: String) = p {
            label {
                +message("edit.$name")
                +" "
                input(type = InputType.text, name = name)
            }
        }
        fun has(values: List<String>) = values.filter { value -> item.labels.any { it.trim().equals(value, ignoreCase = true) } }
        val dependencies = profile.dependencies
        if (dependencies != null) {
            choice("state", has(dependencies.workflowStates), dependencies.workflowStates.map { it to it })
            choice("priority", has(dependencies.priorityScale), dependencies.priorityScale.map { it to it })
        }
        choice("milestone", listOfNotNull(item.milestone?.takeIf(String::isNotEmpty)), milestones.map { it.title to it.title })
        if (membersError == null) {
            choice("assignee", item.assignees, members.map { "${it.id}" to message("edit.member", it.name, it.username) })
        } else {
            p { +message("edit.noMembers", membersError) }
        }
        // The labels the item has, to read beside the two texts that change them.
        p("shown") {
            span { +message("edit.labels") }
            if (item.labels.isEmpty()) span(SECONDARY) { +message("edit.none") } else span("chips") { for (label in item.labels) labelChip(label, dependencies?.themes?.prefix) }
        }
        text("addLabels")
        text("removeLabels")
        if (blockers != null) {
            fieldSet {
                legend { +message("edit.blockedBy") }
                input(type = InputType.hidden, name = "manageBlockers") { value = "1" }
                // A box for each blocker the description declares: unticking one removes it (backlog R13).
                if (blockers.isEmpty()) p(SECONDARY) { +message("edit.none") }
                for (blocker in blockers) {
                    p {
                        label {
                            input(type = InputType.checkBox, name = "blockedBy") {
                                value = "${blocker.number}"
                                checked = true
                            }
                            +" ${blocker.text}"
                        }
                    }
                }
                p {
                    label {
                        +message("edit.addBlockers")
                        +" "
                        input(type = InputType.text, name = "addBlockers") { placeholder = message("edit.addBlockers.hint") }
                    }
                }
            }
        }
        val themes = dependencies?.themes
        if (themes != null) {
            val carried = themeNames(item, themes.prefix, themes.separator).toSet()
            fieldSet {
                legend { +message("edit.themes") }
                input(type = InputType.hidden, name = "manageThemes") { value = "1" }
                for (theme in knownThemes) {
                    label {
                        input(type = InputType.checkBox, name = "themes") {
                            value = theme
                            checked = theme in carried
                        }
                        +" $theme"
                    }
                    +" "
                }
                text("newThemes")
            }
        }
        // The main button of the page, in sight however long the form is (application-theme R9, R28).
        p("stay") { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("edit.save") } }
    }
