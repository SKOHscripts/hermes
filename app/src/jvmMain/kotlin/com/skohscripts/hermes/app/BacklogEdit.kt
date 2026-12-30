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
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.asksForState
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.core.writesLinks
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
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
import kotlinx.html.div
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

/**
 * What "Blocked by" of the edit form asks (backlog R13): the blockers [removed], whose box was shown and is no longer
 * ticked, the blockers [added], typed, and the typed pieces [refused], which name no other work item of the project.
 */
private class BlockerDelta(val removed: Set<Long>, val added: Set<Long>, val refused: List<String>)

/** The labels of a text of the form, between commas. */
private fun labels(text: String?) = text.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)

/** What the list "State" of a form asks, a work item's or a milestone's (backlog R17, R22): closed, open again, or neither. */
internal fun asksOpen(value: String?): Boolean? = when (value) {
    "close" -> false
    "reopen" -> true
    else -> null
}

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
    open = asksOpen(this["closing"]),
)

/** Where the form that has these parameters in its address comes back to: the insight that opened it (insights R10), or the list as it was filtered, on the page it showed (backlog R8, R11, R24). */
private fun Parameters.comesBackTo(): String = if (this["from"] == FROM_INSIGHTS) INSIGHTS_PAGE else address(backlogFilter(), page = page())

/** What the address of a form that an insight opened fills in, by field (insights R10): only what an insight changes, and what the form of [item] offers. */
private fun Parameters.filled(profile: Profile, item: WorkItem, milestones: List<Milestone>, blockers: List<Blocker>?): Map<String, String> {
    if (this["from"] != FROM_INSIGHTS) return emptyMap()
    val offered = mapOf(
        "state" to profile.dependencies?.workflowStates.orEmpty(),
        "milestone" to milestones.map { it.title },
        "closing" to if (item.state == WorkItemState.OPEN) listOf("close") else emptyList(),
        "addLabels" to profile.insights.postponed,
        "removeLabels" to item.labels,
        "unblock" to blockers.orEmpty().map { "${it.number}" },
    )
    return offered.mapNotNull { (field, values) -> this["fill-$field"]?.takeIf { asked -> values.any { it.equals(asked, ignoreCase = true) } }?.let { field to it } }.toMap()
}

/** The edits of the work items of the product: that of one, at the address of its tracker, and that of several (backlog R8 to R14, product R4). */
internal fun Application.backlogEdit(trackers: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit, similar: SimilarWorks? = null, today: () -> String = { "${java.time.LocalDate.now()}" }) {
    routing {
        for (one in trackers) itemEdit(one, trackers, store, notice, err, similar, today)
        bulkEdit(trackers, store, notice, err)
    }
}

/**
 * The edit of one work item of the tracker [of] (backlog R8 to R10, R22): its form, and the write of what the form asks,
 * whose answer replaces the cached item in [store]; while the dry run of that tracker is on, the form says what it would
 * have written (dry-run R11).
 */
// All that a tracker decides comes from [of]: its words, its milestones, its links, its dry run (product R4).
private fun Route.itemEdit(of: Reached, product: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit, similar: SimilarWorks?, today: () -> String) {
    val profile = of.profile
    val tracker = of.tracker
    val delivery = profile.deliveryTracker

    /** The cached item of that number, open or closed, or `null`. */
    fun cachedItem(number: String?): WorkItem? =
        number?.toLongOrNull()?.let { wanted -> store.workItems(delivery.apiUrl, delivery.project).firstOrNull { it.number == wanted } }

    // The blockers are edited when the profile says which section holds them and the tracker writes descriptions (backlog R13).
    val dependencies = profile.dependencies?.takeIf { it.headings.isNotEmpty() && tracker.writes && Capability.DESCRIPTION_WRITES in tracker.capabilities }

    /** What ties the work items of the tracker to those of other projects, `null` when it is alone in its product (product R18). */
    suspend fun across(answers: Boolean = true): TrackerLinks? = withContext(Dispatchers.IO) { store.linksOf(product, answers = answers)[of] }

    /**
     * What "Blocked by" of [form] asks for [item], or `null` when the form does not manage the blockers: the boxes
     * shown and no longer ticked, and the pieces typed, each the number of a work item among [known], the cached
     * ones of the project, other than the item (backlog R13). A box that the page did not show removes nothing.
     */
    fun blockerDelta(item: WorkItem, form: Parameters, known: Set<Long>): BlockerDelta? {
        if (dependencies == null || form["manageBlockers"] == null) return null
        fun numbers(name: String) = form.getAll(name).orEmpty().mapNotNull(String::toLongOrNull).toSet()
        val typed = form["addBlockers"].orEmpty().split(BETWEEN_NUMBERS).filter(String::isNotEmpty)
            .associateWith { piece -> piece.removePrefix("#").toLongOrNull()?.takeIf { it != item.number && it in known } }
        return BlockerDelta(numbers("shownBlockers") - numbers("blockedBy"), typed.values.filterNotNull().toSet(), typed.filterValues { it == null }.keys.toList())
    }

    /**
     * [change] with the description that [delta] asks, after the link writes sent [to] the tracker, the count of
     * these and the count of those that failed (backlog R14). The delta is applied to the blockers that the live
     * description declares, so that one declared since the last refresh stays. Throws [TrackerException] when a read
     * fails.
     */
    suspend fun withBlockers(to: DeliveryTracker, item: WorkItem, change: WorkItemChange, delta: BlockerDelta?): Triple<WorkItemChange, Int, Int> {
        if (dependencies == null || delta == null || (delta.removed.isEmpty() && delta.added.isEmpty())) return Triple(change, 0, 0)
        // A blocker of another project keeps its row. What a person said is known to HERMES only (product R71).
        val across = across(answers = false)
        val format = dependencies.sectionFormat(delivery.workItemLink, profile.requestLink, across?.reader)
        val live = to.workItem(item.number)
        val declared = declaredBlockers(live.description, format).workItems
        // In the order of the numbers: the section must not be rewritten because a number was typed before a box.
        val wanted = ((declared - delta.removed) + delta.added).filter { it > 0 && it != item.number }.distinct().sorted()
        if (wanted.toSet() == declared.toSet()) return Triple(change, 0, 0)
        var written = 0
        var failed = 0
        var synced: List<Long>? = null
        if (dependencies.nativeLinks && Capability.LINKS in tracker.capabilities) {
            // The links first: a blocker removed from the section alone would come back at the next run (dependencies R5).
            // A "relates to" link that the tracker cannot remove stays beside the new one.
            // A link to a moved work item is not the form's to remove (product R18): the sync marker still records it.
            val (moved, tied) = to.links(item.number).partition { it.projectId == live.projectId && it.number in across?.moved.orEmpty() }
            val links = blockerLinks(live, tied.filter { it.type != LinkType.RELATES_TO || Capability.RELATED_LINKS in tracker.capabilities }, wanted)
            val present = (links.present + moved.filter { it.type == LinkType.IS_BLOCKED_BY }.map { it.number }).toMutableList()
            for (blocker in links.mutual) err("edit: " + message("edit.mutual", "${of.ref(item.number)}", "$blocker"))
            for ((blocker, relatesTo) in links.add) {
                try {
                    relatesTo?.let { to.removeLink(item.number, it) }
                    to.addLink(item.number, blocker, LinkType.IS_BLOCKED_BY)
                    present += blocker
                    written++
                } catch (e: TrackerException) {
                    failed++
                    err("edit: " + message("edit.linkFailed", "${of.ref(item.number)}", "$blocker", e.message.orEmpty()))
                }
            }
            for ((blocker, linkId) in links.remove) {
                try {
                    to.removeLink(item.number, linkId)
                    written++
                } catch (e: TrackerException) {
                    present += blocker
                    failed++
                    err("edit: " + message("edit.linkFailed", "${of.ref(item.number)}", "$blocker", e.message.orEmpty()))
                }
            }
            synced = present
        }
        val steering = Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end)
        val description = withBlockedBySection(live.description, wanted, emptyMap(), synced, format, steering)
        return Triple(if (descriptionsEquivalent(description, live.description)) change else change.copy(description = description), written, failed)
    }

    get("${of.workItems}/{number}/edit") {
        if (!tracker.writes) return@get call.respond(HttpStatusCode.NotFound)
        val back = call.request.queryParameters.comesBackTo()
        val found = withContext(Dispatchers.IO) {
            cachedItem(call.parameters["number"])?.let { item ->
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
        val across = across()
        val blockers = dependencies?.let {
            val others = cached.associateBy { other -> other.number }
            // A declared blocker that the cache does not hold has its box too, so that saving does not drop it.
            declaredBlockers(item.description, it.sectionFormat(delivery.workItemLink, profile.requestLink, across?.reader)).workItems.distinct().sorted().map { number ->
                val other = others[number]
                Blocker(number, if (other == null) "#$number" else message(if (other.state == WorkItemState.OPEN) "edit.blocker" else "edit.closedBlocker", "$number", other.title))
            }
        }
        val elsewhere = across?.blockers?.get(item.number)?.elsewhere.orEmpty()
        val day = kotlinx.datetime.LocalDate.parse(today())
        val learned = times(of, call.viewer, day)
        val times = learned?.let { withContext(Dispatchers.Default) { it.of(item) } }.orEmpty()
        // The days of a tracker where the team works say more; those of another team's states do not say when it ends (machine-learning R71).
        val word = learned?.word(item)?.takeIf { Part.QUEUES !in delivery.parts || times.all { time -> time.by.refused } }
        val stay = withContext(Dispatchers.IO) { stayText(profile, item, cached, store.stateDurations(delivery.apiUrl, delivery.project), day) }
        of.showed(times)
        of.said(listOfNotNull(word))
        val searched = similar?.takeIf { of in it.trackers }
        val title = searched?.sameTitles()?.get(of.ref(item.number))?.takeIf { item.state == WorkItemState.OPEN }
        val taking = call.taking(product, store)
        val said = notice.take()
        call.respondHtml {
            pageHead(message("edit.title", "${of.ref(item.number)}"))
            page(call.request.path(), call.viewer) {
                pageTitle(
                    "${of.ref(item.number)} ${item.title}",
                    line = {
                        +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
                        +" · "
                        itemState(item, profile.dependencies?.workflowStates, ask = profile.asksForState)
                        if (item.webUrl.startsWith("https://") || item.webUrl.startsWith("http://")) {
                            +" · "
                            a(href = item.webUrl) { +message("dashboard.tracker") }
                        }
                    },
                ) {
                    taking?.offer(this, of.ref(item.number), item)
                    a(href = back, classes = LINK_BUTTON) { +message(if (back == INSIGHTS_PAGE) "insights.back" else "edit.back") }
                }
                lastNotice(said, call.viewer)
                searched?.let { similarWork(of.ref(item.number), title, it.links.takeIf { call.writes }) }
                timeThatRemains(times, of, stay, word)
                val filled = call.request.queryParameters.filled(profile, item, milestones, blockers)
                if (filled.isNotEmpty()) note { +message("insights.filled") }
                editForm(profile, "${of.workItems}/${item.number}", item, milestones, members, membersError, known, blockers, elsewhere, back, filled)
            }
        }
    }
    post("${of.workItems}/{number}") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        // A tracker whose links alone are written has no form (product R77).
        if (tracker.writesLinks && !tracker.writes) return@post call.respond(HttpStatusCode.NotFound)
        val back = call.request.queryParameters.comesBackTo()
        val form = call.receiveParameters()
        val planned = withContext(Dispatchers.IO) {
            cachedItem(call.parameters["number"])?.let { item ->
                val known = store.workItems(delivery.apiUrl, delivery.project).map { it.number }.toSet()
                Triple(item, planEdit(item, form.itemEdit(), profile.dependencies, store.milestones(delivery.apiUrl, delivery.project)), blockerDelta(item, form, known))
            }
        } ?: return@post call.respond(HttpStatusCode.NotFound)
        val (item, asked, delta) = planned
        // A typed blocker that names no work item of the project refuses the whole save (backlog R13): nothing is written.
        if (delta != null && delta.refused.isNotEmpty()) {
            notice.set(message("edit.blockersRefused", "${of.ref(item.number)}", delta.refused.joinToString(", ")), failed = true)
            return@post call.seeOther(back)
        }
        val planning = of.dryRun.planning(tracker)
        val to = planning ?: tracker
        try {
            val (change, linkWrites, linkFailures) = withBlockers(to, item, asked, delta)
            if (!change.isEmpty()) {
                val changed = to.update(item.number, change)
                if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, of.tracking()) }
            }
            val nothing = change.isEmpty() && linkWrites == 0
            if (linkFailures > 0) {
                // The rest is written: the notice is an alert all the same (application-theme R27).
                notice.set(message("edit.linksFailed", "${of.ref(item.number)}", linkFailures), failed = true)
            } else {
                // A closing says where to take it back: the list opens on the open items (backlog R22).
                val said = if (nothing) "edit.nothing" else if (change.open == false) "edit.closed" else "edit.done"
                notice.set(if (planning != null && !nothing) planning.itemNotice(of.ref(item.number)) else message(said, "${of.ref(item.number)}"))
            }
        } catch (e: TrackerException) {
            val failed = message("edit.failed", "${of.ref(item.number)}", e.message.orEmpty())
            err("edit: $failed")
            notice.set(failed, failed = true)
        }
        call.seeOther(back)
    }
}

/** What the form of several work items asks of those of one tracker: the change [planned] for each, and what that tracker [lacks] of it, said when the product has others. */
internal class BulkPlan(val of: Reached, val planned: List<Pair<WorkItem, WorkItemChange>>, val lacks: List<String> = emptyList()) {
    val changes = planned.filterNot { it.second.isEmpty() }

    /** An item that its tracker could not give what was asked is not as asked. */
    val already: Int get() = if (lacks.isEmpty()) planned.size - changes.size else 0
}

/** The same change on several work items (backlog R11, R12), each written to its own tracker (product R4). */
private fun Route.bulkEdit(trackers: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit) = post("/work-items/bulk") {
    if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
    val back = call.request.queryParameters.comesBackTo()
    val form = call.receiveParameters()
    // The box of the whole list names every work item of its pages (backlog R24).
    val selected = (form.getAll("item").orEmpty() + form["listed"].orEmpty().split(' ')).mapNotNull(ItemRef::parse).toSet()
    val plans = withContext(Dispatchers.IO) { trackers.mapNotNull { it.bulkPlan(form, selected, store) } }
    if (plans.isEmpty()) {
        notice.set(message("bulk.nothing"))
        return@post call.seeOther(back)
    }
    call.seeOther(plans.send(Operation(message("bulk.heading"), back), store, notice, err))
}

/** Writes these plans of one [operation], each to its own tracker, or holds back those of a tracker whose dry run is on; answers the page that follows. */
internal suspend fun List<BulkPlan>.send(operation: Operation, store: LocalStore, notice: Notice, err: (String) -> Unit): String {
    val sent = mutableListOf<BulkPlan>()
    val failed = mutableListOf<String>()
    for (plan in this) {
        val of = plan.of
        val delivery = of.profile.deliveryTracker
        val planning = of.dryRun.planning(of.tracker)
        val failures = mutableListOf<String>()
        for ((item, change) in plan.changes) {
            // A failure on one item does not stop the others (BKL-29).
            try {
                val changed = (planning ?: of.tracker).update(item.number, change)
                if (planning == null) withContext(Dispatchers.IO) { store.saveWorkItem(delivery.apiUrl, delivery.project, changed, of.tracking()) }
            } catch (e: TrackerException) {
                err("edit: ${of.ref(item.number)}: ${e.message}")
                failures += "${of.ref(item.number)} (${e.message})"
            }
        }
        if (planning == null) {
            sent += plan
            failed += failures
        } else {
            of.dryRun.hold(operation, Planned(message("held.already", "${plan.already}"), plan.lacks + failures.map { message("bulk.failed", it) }, planning.writes), dry = true)
        }
    }
    if (sent.isNotEmpty()) {
        val lacks = sent.flatMap { it.lacks }
        val said = listOf(message("bulk.result", sent.sumOf { it.changes.size } - failed.size, sent.sumOf { it.already })) + lacks +
            listOfNotNull(failed.takeIf { it.isNotEmpty() }?.let { message("bulk.failed", it.joinToString(", ")) })
        notice.set(said.joinToString(" "), failed = failed.isNotEmpty() || lacks.isNotEmpty())
    }
    return if (sent.size < size) HELD_PAGE else operation.back
}

/** What [form] asks of the [selected] work items of this tracker, with its own milestones and themes (backlog R12); `null` when it asks nothing of it. */
private fun Reached.bulkPlan(form: Parameters, selected: Set<ItemRef>, store: LocalStore): BulkPlan? {
    val delivery = profile.deliveryTracker
    val themes = profile.dependencies?.themes
    fun asked(name: String) = form[name]?.takeIf { it.isNotEmpty() }
    val milestone = asked("milestone")?.takeIf { it != REMOVE_MILESTONE }
    val edit = ItemEdit(
        milestone = milestone,
        removeMilestone = form["milestone"] == REMOVE_MILESTONE,
        addLabels = labels(form["addLabels"]) + listOfNotNull(asked("addTheme")?.let { theme -> themes?.let { it.prefix + theme } }),
        removeLabels = labels(form["removeLabels"]) + listOfNotNull(asked("removeTheme")?.let { theme -> themes?.let { it.prefix + theme } }),
    )
    val milestones = store.milestones(delivery.apiUrl, delivery.project)
    val planned = store.workItems(delivery.apiUrl, delivery.project).filter { ref(it.number) in selected }.map { it to planEdit(it, edit, profile.dependencies, milestones) }
    val lacks = name?.let {
        listOfNotNull(
            milestone?.takeIf { title -> milestones.none { it.title == title } }?.let { title -> message("bulk.noMilestone", it, title) },
            message("bulk.noThemes", it).takeIf { themes == null && (asked("addTheme") ?: asked("removeTheme")) != null },
        )
    }.orEmpty()
    return BulkPlan(this, planned, lacks).takeIf { planned.isNotEmpty() && (edit != ItemEdit() || lacks.isNotEmpty()) }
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
    address: String,
    item: WorkItem,
    milestones: List<Milestone>,
    members: List<Member>,
    membersError: String?,
    knownThemes: List<String>,
    blockers: List<Blocker>?,
    /** The blockers of other projects, which the form only shows (product R18). */
    elsewhere: List<FarItem>,
    back: String,
    filled: Map<String, String>,
) =
    form(action = address + if (back == INSIGHTS_PAGE) "?from=$FROM_INSIGHTS" else back.removePrefix("/work-items"), method = FormMethod.post) {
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
                            // No attribute at all otherwise: a list opens on its first choice.
                            if (filled[name] == value) selected = true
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
                input(type = InputType.text, name = name) { filled[name]?.let { value = it } }
            }
        }
        fun has(values: List<String>) = values.filter { value -> item.labels.any { it.trim().equals(value, ignoreCase = true) } }
        val dependencies = profile.dependencies
        // A list that the profile leaves empty offers nothing, and is not shown (R8).
        for ((name, values) in listOf("state" to dependencies?.workflowStates, "priority" to dependencies?.priorityScale)) {
            if (!values.isNullOrEmpty()) choice(name, has(values), values.map { it to it })
        }
        choice("milestone", listOfNotNull(item.milestone?.takeIf(String::isNotEmpty)), milestones.map { it.title to it.title })
        if (membersError == null) {
            choice("assignee", item.assignees, members.map { "${it.id}" to message("edit.member", it.name, it.username) })
        } else {
            p { +message("edit.noMembers", membersError) }
        }
        val open = item.state == WorkItemState.OPEN
        val event = if (open) "close" else "reopen"
        choice("closing", listOf(message(if (open) "state.open" else "state.closed")), listOf(event to message("milestones.$event")))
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
                if (blockers.isEmpty() && elsewhere.isEmpty()) p(SECONDARY) { +message("edit.none") }
                for (blocker in blockers) {
                    p {
                        // What the page showed: only a box shown and then unticked removes a blocker (backlog R13).
                        input(type = InputType.hidden, name = "shownBlockers") { value = "${blocker.number}" }
                        label {
                            input(type = InputType.checkBox, name = "blockedBy") {
                                value = "${blocker.number}"
                                checked = filled["unblock"] != "${blocker.number}"
                            }
                            +" ${blocker.text}"
                        }
                    }
                }
                if (elsewhere.isNotEmpty()) p(SECONDARY) {
                    +message("edit.blockedElsewhere")
                    +" "
                    farItems(elsewhere)
                    +". "
                    +message("edit.blockedElsewhere.hint")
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
                // The boxes on a grid, each beside its name (application-theme R19).
                div("options") {
                    for (theme in knownThemes) {
                        label {
                            input(type = InputType.checkBox, name = "themes") {
                                value = theme
                                checked = theme in carried
                            }
                            +theme
                        }
                    }
                }
                text("newThemes")
            }
        }
        // The main button of the page, in sight however long the form is (application-theme R9, R28).
        p("stay") { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("edit.save") } }
    }
