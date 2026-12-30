package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.asksForState
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.subjectsOf
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativeLine
import com.skohscripts.hermes.core.queues.InitiativePlan
import com.skohscripts.hermes.core.queues.InitiativeQueue
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.ReleasePlan
import com.skohscripts.hermes.core.queues.WaitingKind
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.core.roles.Permission
import io.ktor.http.HttpMethod
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.LI
import kotlinx.html.P
import kotlinx.html.TABLE
import kotlinx.html.Tag
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.br
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.dataList
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.header
import kotlinx.html.hidden
import kotlinx.html.id
import kotlinx.html.img
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

// The copied list carries its styles on each element: a mail client drops style sheets and classes (work-queues R33).
// Its colours are the light ones of the suite theme, by the name of their token (application-theme R14).
private val LIST = "font-family: Calibri, Arial, sans-serif; font-size: 11pt; color: ${lightColour("text")};"
private const val TITLE = "font-weight: bold; font-size: 13pt; margin: 0 0 4px;"
private val MUTED = "margin: 0 0 8px; color: ${lightColour("text-2")};"
private const val HEADING = "font-weight: bold; margin: 14px 0 4px;"
private const val TRACKER = "font-weight: bold; font-size: 12pt; margin: 22px 0 4px;"
private const val BULLETS = "margin: 0 0 0 20px; padding-left: 12px;"
private const val BULLET = "margin: 1px 0;"
private const val TABLE_STYLE = "border-collapse: collapse; margin: 14px 0 4px; font-size: 10.5pt;"
private const val CAPTION = "font-weight: bold; text-align: left; padding: 0 0 4px;"
private val TH = "border-bottom: 1px solid ${lightColour("separator")}; background: ${lightColour("page")}; padding: 5px 10px; text-align: left;"
private val TD = "border-bottom: 1px solid ${lightColour("hairline")}; padding: 5px 10px; vertical-align: top;"
private val NARROW = "$TD white-space: nowrap;"
private val LINK = "color: ${lightColour("accent")};"
private val DIM = "color: ${lightColour("text-2")};"
private val WARNING = "color: ${lightColour("red")};"

/** The queues that the short copy keeps (work-queues R33). */
private val BRIEF = setOf(Queue.NEXT_TO_START, Queue.TO_SPECIFY)

internal val COPY_SCRIPT: String = ToDoModel::class.java.getResource("/to-do.js")!!.readText()

/** A heading of the navigation and its pages, each an address and the key of its name (application-theme R4). */
internal class Heading(val key: String, val pages: List<Pair<String, String>>)

/** The navigation: the home page, then five headings with their pages, in their order (application-theme R4). */
internal val HEADINGS = listOf(
    Heading("nav.home", listOf("/" to "nav.home")),
    Heading(
        "nav.heading.workItems",
        listOf("/to-do" to "nav.toDo", INSIGHTS_PAGE to "nav.insights", "/work-items" to "nav.workItems", "/categorisation" to "nav.categorise", "/themes" to "nav.themes"),
    ),
    Heading("nav.heading.releases", listOf("/milestones" to "nav.milestones", "/release-notes" to "nav.releaseNotes")),
    Heading("nav.heading.links", listOf("/links" to "nav.links", "/sync" to "nav.sync", "/history" to "nav.history")),
    Heading("nav.report", listOf("/report" to "nav.report")),
    Heading("nav.heading.settings", listOf("/settings" to "nav.settings", "/roles" to "nav.roles", "/learning" to "nav.learning")),
)

/** The pages of the navigation, in its order, the home page first (skeleton R11). */
internal val PAGES = HEADINGS.flatMap { it.pages }

/** The page that only a product of several trackers has (product R44): not one of [PAGES], which every installation has. */
private val PRODUCT_PAGE = "/product" to "nav.product"

/** The page of the load by person, which the navigation has only while it is on (machine-learning R34). */
internal const val LOAD_PAGE = "/load"

/** The key of the name of every page, by its address. */
internal val PAGE_NAMES = (PAGES + PRODUCT_PAGE + (LOAD_PAGE to "nav.load")).toMap()

/**
 * The headings that the navigation shows to [viewer], each with its pages: all of them, or those of a shared view
 * under the headings that still hold one (exports-and-sharing R11); with several trackers, "Product" beside "Report", and
 * "Load" while the load by person is on, under the heading "Review" (application-theme R33).
 */
internal fun headingsFor(viewer: Viewer?): List<Heading> {
    val headings = if (viewer?.shared != true) {
        HEADINGS
    } else {
        HEADINGS.map { Heading(it.key, it.pages.filter { (address, _) -> address == "/" || address in SHARED_PAGES }) }.filter { it.pages.isNotEmpty() }
    }
    val more = listOfNotNull(PRODUCT_PAGE.takeIf { viewer?.severalTrackers == true }, (LOAD_PAGE to "nav.load").takeIf { viewer?.load == true && !viewer.shared })
    return if (more.isEmpty()) headings else headings.map { if (it.key == "nav.report") Heading("nav.heading.report", it.pages + more) else it }
}

/** The pages that the navigation shows to [viewer], in its order. */
internal fun pagesFor(viewer: Viewer?) = headingsFor(viewer).flatMap { it.pages }

/**
 * A state of the installation in the header (application-theme R4): the chip [name] in [tone], which says [sentence]
 * to who points at it and to a screen reader, and leads to [address] when the reader may follow it.
 */
private fun P.stateOfHeader(name: String, tone: String, sentence: String, address: String?) {
    // The name read aloud starts with the word shown, so that who speaks to the page can name the chip (WCAG 2.5.3).
    val spoken = if (sentence.startsWith(name)) sentence else message("header.state", name, sentence)
    if (address != null) {
        a(href = address, classes = "chip chip-$tone") {
            title = sentence
            attributes["aria-label"] = spoken
            +name
        }
    } else {
        span("chip chip-$tone") {
            // A role, so that the label is read: a plain `span` has no name. In the order of the keys, so that the
            // keyboard reaches its sentence as it reaches the one of a chip that is a link.
            role = "note"
            title = sentence
            attributes["aria-label"] = spoken
            attributes["tabindex"] = "0"
            +name
        }
    }
}

/**
 * The header of every page (application-theme R4): the name, the navigation on two rows, the session. The first
 * row holds the headings, the second the pages of the heading that [current], the address of the page shown, is
 * under. With a [viewer], an entry the role may not read is greyed and says the right it needs, and the first row
 * says who is signed in and, each in a chip, that the dry run is on (dry-run R5) and that the application is open
 * (roles-permissions R4, R8, R11). The link "Skip to the content" comes before the header (application-theme R26).
 */
internal fun FlowContent.pagesNav(current: String, viewer: Viewer? = null) {
    val headings = headingsFor(viewer)
    // Where the reader is: the page shown, or the page of the navigation it is under ("/sync/preview" is under "/sync").
    val place = headings.flatMap { it.pages }.map { it.first }
        .filter { current == it || (it != "/" && current.startsWith("$it/")) }.maxByOrNull { it.length }
    val open = headings.firstOrNull { heading -> heading.pages.any { it.first == place } }

    // An entry of either row: a link, marked when the reader is there, or no link, greyed, with the right it needs.
    fun LI.entry(address: String, name: String, mark: String?) {
        val needed = permissionFor(HttpMethod.Get, address)
        if (viewer != null && needed != null && needed !in viewer.permissions) {
            span {
                attributes["aria-disabled"] = "true"
                title = message("nav.needs", message("permission.${needed.key}"))
                +name
            }
        } else {
            a(href = address) {
                if (mark != null) attributes["aria-current"] = mark
                +name
            }
        }
    }

    // The first thing the keyboard reaches leads past the navigation (application-theme R26).
    a(href = "#$CONTENT", classes = "skip") { +message("nav.skip") }
    header("app-bar") {
        // The stylesheet hides the forms that write under a header with this mark (application-theme R7).
        if (viewer?.shared == true) attributes["data-shared"] = "true"
        // The first row stands on the band of the suite, as wide as the window; the row keeps the width of the page (application-theme R24).
        div("app-band") {
            div("app-row") {
                span("app-name") {
                    // Without a text of its own: the name says it.
                    img(alt = "", src = "$ASSETS/logo.svg")
                    +"HERMES"
                }
                nav("tabs") {
                    attributes["aria-label"] = message("nav.label")
                    ul {
                        for (heading in headings) li {
                            // A heading leads to the first of its pages that the role may read; with none it is greyed.
                            val target = heading.pages.firstOrNull { viewer.mayRead(it.first) } ?: heading.pages.first()
                            val mark = when {
                                heading !== open -> null
                                // A heading with one page is that page.
                                heading.pages.size == 1 && place == current -> "page"
                                else -> "true"
                            }
                            entry(target.first, message(heading.key), mark)
                        }
                    }
                }
                // The states of the installation, each a chip that says its whole sentence (application-theme R4).
                val reading = viewer?.reading?.invoke(null) == true
                if (viewer != null && (viewer.demo || viewer.dryRun != null || viewer.open || reading)) {
                    p("app-state") {
                        viewer.dryRun?.let { (chip, sentence) -> stateOfHeader(chip, "watch", sentence, "/sync".takeIf { viewer.mayRead(it) }) }
                        if (viewer.demo) stateOfHeader(message("demo.chip"), "watch", message("demo.note"), null)
                        if (viewer.open) stateOfHeader(message("roles.open.chip"), "short", message("roles.open"), "/login")
                        // The one that goes by itself comes last: the others do not move (storage R29).
                        if (reading) stateOfHeader(message("refresh.running.chip"), "short", viewer.progress() ?: message("refresh.running"), null)
                    }
                }
                viewer?.role?.let { name ->
                    form(action = "/logout", method = FormMethod.post) {
                        p {
                            +"${message("roles.signedIn", name)} "
                            button(type = ButtonType.submit) { +message("roles.signOut") }
                        }
                    }
                }
                if (viewer?.window == true && Permission.OWN_SETTINGS in viewer.permissions) {
                    form(action = "/quit", method = FormMethod.post) { p { button(type = ButtonType.submit) { +message("quit.button") } } }
                }
            }
        }
        // No second row for the home page nor for a heading with one page.
        if (open != null && open.pages.size > 1) {
            nav("subtabs") {
                attributes["aria-label"] = message(open.key)
                ul {
                    for ((address, key) in open.pages) li {
                        // The page shown is "page"; the page that the one shown is under stays a link to go back to.
                        entry(address, message(key), if (address != place) null else if (address == current) "page" else "true")
                    }
                }
            }
        }
    }
    if (viewer?.shared == true) {
        p {
            role = "note"
            +message("share.banner")
        }
    }
}

/** The "To do" page (work-queues R22 to R33, R38, R39), with one list for its trackers (product R45) and a block for each in its folded panels (product R43). */
internal fun HTML.toDoView(toDo: ToDo, viewer: Viewer? = null, insights: (FlowContent.() -> Unit)? = null, writes: Boolean = false) {
    pageHead(message("toDo.title"))
    page("/to-do", viewer) {
        val shown = toDo.shown
        // The settings are all that is left of a tracker without open work item (R24).
        val listed = toDo.list?.models.orEmpty()
        val copies = listOfNotNull(("copy-brief" to "copy.brief").takeIf { listed.any { it.inBrief } }, "copy-plan" to "copy.full")
        pageTitle(
            message("toDo.heading"),
            line = { projectLines(shown, { it.of }) { refreshed(it.refreshedAt) } },
        ) {
            refreshButton("/to-do", toDo.kept)
            // The list for the team is what the page is for: its button is the main one, the last (application-theme R9).
            if (listed.isNotEmpty()) for ((id, key) in copies) {
                button(type = ButtonType.button, classes = MAIN_BUTTON.takeIf { id == "copy-plan" }) {
                    this.id = id
                    attributes["data-done"] = message("copy.done")
                    attributes["data-failed"] = message("copy.failed")
                    +message(key)
                }
            }
        }
        notInThisPage(toDo.notHere)
        oldReadingsLine(toDo.old)
        lastNotice(toDo.notice, viewer)
        leftItems(toDo.taken.left, writes)
        val takenPanel: FlowContent.() -> Unit = { if (toDo.takenFrom.isNotEmpty()) takenPanel(toDo.taken, toDo.takenFrom, writes) }
        if (shown.isEmpty()) {
            takenPanel()
            return@page
        }
        trackerForm("/to-do", toDo.names, toDo.kept)
        // The pace and the settings of a tracker are not asked for the few work items taken from it (R43).
        val (some, whole) = shown.partition { it.taken != null }
        for (model in whole) lacking(model, model.of in toDo.reading, viewer)
        insights?.invoke(this)
        toDo.list?.let {
            figures(it.plan)
            leftOut(it.models, viewer)
            p("$SECONDARY sheet-label") { +message(if (it.remaining.isEmpty() && it.words.isEmpty()) "list.sheet" else "list.sheet.learned", message("copy.full")) }
            list(it, toDo.today)
        }
        takenPanel()
        if (listed.isNotEmpty()) releaseView(listed, toDo.today)
        (listed - some.toSet()).takeIf { it.isNotEmpty() }?.let { capacityPanel(it) }
        if (whole.isNotEmpty()) settingsPanel(whole, toDo.kept, toDo.list)
        if (listed.isNotEmpty()) script { unsafe { +COPY_SCRIPT } }
    }
}

internal val ToDoModel.bearsNoState: Boolean get() {
    val states = dependencies.workflowStates.map { it.lowercase() }.toSet()
    return items.values.none { item -> item.state == WorkItemState.OPEN && item.labels.any { it.lowercase() in states } }
}

private val ToDoModel.stateQueues: Map<Queue, List<String>> get() = queueRules(dependencies, queues).stateQueues

/** Whether the short copy, which holds two queues, has something to take of the tracker: a state that feeds one of them (work-queues R23). */
private val ToDoModel.inBrief: Boolean get() = taken != null || BRIEF.any { !stateQueues[it].isNullOrEmpty() || (it == Queue.NEXT_TO_START && queues.withoutState != null) }

/** Whether the queue "Next to start" says what is ready: the profile feeds it, with an item without state or with states that the open work items bear (skeleton R36). */
internal val ToDoModel.saysWhatIsReady: Boolean get() = taken != null || !of.profile.asksForState || (!stateQueues[Queue.NEXT_TO_START].isNullOrEmpty() && !bearsNoState)

/** That the tracker of [model] has no open work item to show (work-queues R24), or what its queues lack to sort them, outside what a copy takes (R23); HERMES may be [reading] it by itself (product R52). */
private fun FlowContent.lacking(model: ToDoModel, reading: Boolean, viewer: Viewer?) {
    // Before the settings that the queues lack: the words of the profile are not those of the project (label-words R2).
    if (model.total > 0 && model.of.profile.asksForState && model.bearsNoState) {
        if (viewer?.shared == true) return
        p {
            +model.of.said(message("toDo.noStateBorne", model.total))
            if (changesTheProfile(viewer) && model.of.tracker.pages == null) {
                +" "
                a(href = model.of.labelsPage) { +message("labels.link") }
            }
        }
        return
    }
    val (said, setting) = when {
        model.total == 0 -> (if (model.refreshedAt != null) "toDo.none" else if (reading) "refresh.first" else "toDo.empty") to null
        model.dependencies.workflowStates.isEmpty() -> "toDo.noStates" to "dependencies.workflowStates"
        model.stateQueues.values.all { it.isEmpty() } -> "toDo.noQueueStates" to "workQueues.stateQueues"
        else -> return
    }
    p {
        +model.of.said(message(said))
        if (setting != null) settingLink(model.of.profile, setting, viewer)
    }
}

/** The place of the waiting list on the page (work-queues R40). */
internal const val WAITING_ANCHOR = "waiting"

/** The place of a queue on the page, where its figure leads (work-queues R40). */
internal fun queueAnchor(queue: Queue) = "queue-" + queue.name.lowercase().replace('_', '-')

/**
 * The card of figures (work-queues R40): the open work items, each queue of the [plan], the waiting items. The same
 * counts as the summary line of the list, outside what a copy takes.
 */
private fun FlowContent.figures(plan: InitiativePlan) = section("card") {
    attributes["aria-label"] = message("figures.label")
    dl("figures") {
        figure(message("figures.open", plan.total), "${plan.total}", message("figures.optional", plan.optionalCount).takeIf { plan.optionalCount > 0 })
        // The name of a figure leads to its queue lower on the page, and "waiting" to the waiting list when there is one.
        for (queue in plan.queues) figure(message("queue.${queue.queue.name}").lowercase(), "${queue.count}", href = "#${queueAnchor(queue.queue)}")
        figure(message("figures.waiting"), "${plan.waitingCount}", href = "#$WAITING_ANCHOR".takeIf { plan.waiting.isNotEmpty() })
        if (plan.leftOut > 0) figure(message("figures.leftOut"), "${plan.leftOut}", href = "#$LEFT_OUT_ANCHOR")
    }
}

/** The place of the line that names the labels left out (work-queues R42). */
private const val LEFT_OUT_ANCHOR = "left-out"

/** The labels that leave open work items out of the page, each with their number (work-queues R42). */
private val ToDoModel.leftOut: Map<String, Int> get() = planned.values.filter { it.open }.flatMap { it.leftOut }.groupingBy { it }.eachCount().toSortedMap()

/** What a label leaves out of the page, tracker by tracker, outside what a copy takes: each label leads to its work items (work-queues R42). */
private fun FlowContent.leftOut(models: List<ToDoModel>, viewer: Viewer?) {
    val some = models.filter { it.leftOut.isNotEmpty() }.ifEmpty { return }
    div {
        id = LEFT_OUT_ANCHOR
        for (model in some) p(SECONDARY) {
            +model.of.said(message("toDo.leftOut", model.planned.values.count { it.open && it.leftOut.isNotEmpty() }))
            model.leftOut.entries.forEachIndexed { index, (label, count) ->
                +if (index == 0) " " else ", "
                // The page of the work items lists the open ones, those of this tracker alone when it covers it (product R43, R48).
                if (Part.BACKLOG in model.of.profile.deliveryTracker.parts) {
                    a(href = address(BacklogFilter(WorkItemState.OPEN, label = label, trackers = listOfNotNull(model.of.name)))) { +label }
                } else {
                    +label
                }
                +" ($count)"
            }
            +"."
            settingLink(model.of.profile, "workQueues.leftOut", viewer)
        }
    }
}

/**
 * The settings of the page, folded under its content (work-queues R22): the queue limit and the initiatives of each tracker, whose forms
 * return to the trackers [kept]; what the [list] of several trackers makes of them comes first (product R45).
 */
private fun FlowContent.settingsPanel(shown: List<ToDoModel>, kept: List<String>, list: OneList?) = fold("to-do-settings", message("toDo.settings"), message("toDo.settings.holds")) {
    val several = list?.takeIf { one -> one.models.count { it.taken == null } > 1 }
    if (several != null) p { +"${limited(several.plan.queueLimit)} ${message("toDo.settings.several", several.plan.otherWeight)}" }
    val subjects = if (shown.size > 1) subjectsOf(shown.map { it.subjects }).filter { it.shared }.map { it.name } else emptyList()
    for (model in shown) {
        trackerHeading(model.of.name)
        limitForm(model, kept, said = several == null)
        initiativesForm(model, kept, subjects)
    }
}

private fun limited(limit: Int) = if (limit > 0) message("limit.limited", limit) else message("limit.all")

/**
 * The capacity panel (work-queues R38): the team throughput and, for each release that has open items, its load
 * against it. The dated releases come by due date, the order in which the rate accumulates; the sort keeps the order
 * of the plan for those due the same day.
 */
private fun FlowContent.capacityPanel(listed: List<ToDoModel>) =
    fold("capacity", message("capacity.title"), listed.joinToString(" · ") { it.of.said(datedLine(it.releases)) }) {
        for (model in listed) {
            trackerHeading(model.of.name)
            capacityTable(model)
        }
    }

/** How many releases of the [plan] have a due date, are late, and need more than the team throughput. */
private fun datedLine(plan: ReleasePlan): String {
    val dated = plan.releases.filter { it.dueDate != null }
    val overdue = dated.count { it.overdue }
    val above = dated.count { it.aboveThroughput && !it.overdue }
    return message("capacity.summary", dated.size) +
        (if (overdue > 0) message("capacity.summary.overdue", overdue) else "") +
        (if (above > 0) message("capacity.summary.above", above) else "")
}

private fun FlowContent.capacityTable(model: ToDoModel) {
    val (dated, others) = model.releases.releases.partition { it.dueDate != null }
    throughputLine(model.throughput)
    p { +message("capacity.rule") }
    cardTable(model.of.named(message("capacity.title")), captioned = false) {
        thead {
            tr {
                for (column in listOf("release", "open", "due", "weeksLeft", "rate")) th(ThScope.col) { +message("capacity.column.$column") }
            }
        }
        tbody {
            for (release in dated.sortedBy { it.dueDate } + others) {
                tr {
                    td { release.release?.let { releaseName(it, model.of) } ?: run { +message("capacity.noRelease") } }
                    td { +"${release.count}" }
                    td { +(release.dueDate ?: message("capacity.noDue")) }
                    td { +(release.weeksLeft?.let(::decimal) ?: "-") }
                    td {
                        val rate = release.neededRate
                        when {
                            release.overdue -> chip(message("capacity.overdue"), "error")
                            rate == null -> +"-"
                            else -> {
                                +message("capacity.rate", decimal(rate))
                                if (release.aboveThroughput) {
                                    +" "
                                    chip(message("capacity.above"), "watch")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The view by release and theme (work-queues R39): the open items in the order to handle them, with a copy button of
 * its own. Like the list, it carries its styles on each element, for the mail client it is pasted in.
 */
private fun FlowContent.releaseView(listed: List<ToDoModel>, today: String) = fold("by-release", message("releaseView.fold"), message("releaseView.summary")) {
    p {
        button(type = ButtonType.button) {
            id = "copy-releases"
            attributes["data-done"] = message("copy.done")
            attributes["data-failed"] = message("copy.failed")
            +message("releaseView.copy")
        }
    }
    div {
        id = "release-copy"
        style = LIST
        p {
            style = TITLE
            +message("releaseView.title", today)
        }
        for (model in listed) trackerBlock(model.of) { releases(model) }
    }
}

/** The releases of the tracker of [model] in the view by release (work-queues R39). */
private fun FlowContent.releases(model: ToDoModel) {
    for (release in model.releases.releases) {
        p {
            style = HEADING
            val name = release.release
            val due = release.dueDate
            val says = when {
                name == null -> message("releaseView.noRelease")
                due == null -> message("releaseView.release.noDue", HERE)
                else -> message("releaseView.release", HERE, due)
            }
            naming(says) { releaseName(name.orEmpty(), model.of) }
            +" ${message("releaseView.count", release.count)}"
        }
        ol {
            style = BULLETS
            for (group in release.groups) {
                li {
                    style = "margin: 4px 0;"
                    strong { +(if (group.themes.isEmpty()) message("releaseView.noTheme") else message("releaseView.theme", group.themes.joinToString(" + "))) }
                    ol {
                        style = "margin: 2px 0 0 0; padding-left: 20px;"
                        for (number in group.items) {
                            li {
                                style = BULLET
                                releaseLine(model, number)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A line of the view by release (work-queues R39): the item, its marks, its title, its state, its assignees and what it still waits for. */
private fun FlowContent.releaseLine(model: ToDoModel, number: Long) {
    val planned = model.planned.getValue(number)
    item(model, number)
    val marks = listOfNotNull(
        planned.priority?.let { message("theme.line.priority", "$it") },
        when (planned.importance) {
            Importance.MUST_HAVE -> message("theme.line.mustHave")
            Importance.OPTIONAL -> message("theme.line.optional")
            null -> null
        },
    )
    +" "
    if (marks.isNotEmpty()) +"[${marks.joinToString(" · ")}] "
    +model.items[number]?.title.orEmpty()
    // A profile that names no state asks for none (R41).
    val state = if (planned.blocked) message("theme.line.blocked") else planned.workflowState ?: message("theme.line.noState").takeIf { model.dependencies.workflowStates.isNotEmpty() }
    if (state != null) +" · $state"
    +" · ${planned.assignees.joinToString().ifEmpty { message("report.unassigned") }}"
    blockedBy(model, number)?.let {
        +" · "
        it()
    }
}

/** The form of the limit of the queues, with what it does to the list when that is [said] here. */
private fun FlowContent.limitForm(model: ToDoModel, kept: List<String>, said: Boolean) = form(action = keeping(kept, model.of.at("/to-do/limit")), method = FormMethod.post) {
    p {
        label {
            +message("limit.label")
            +" "
            input(type = InputType.number, name = "limit") {
                min = "0"
                value = "${model.keptLimit}"
            }
        }
        +" "
        save(model.of, message("limit.save"))
    }
    if (said) p { +limited(model.limit) }
}

/** The form of the initiatives of a tracker (work-queues R31), with a column for the [subjects] of the product when there are several trackers, or when an initiative names one: a form without it would lose them (product R45). */
private fun FlowContent.initiativesForm(model: ToDoModel, kept: List<String>, subjects: List<String>) {
    val knownThemes = model.of.place("known-themes")
    val knownSubjects = model.of.place("known-subjects")
    val takesSubjects = model.of.name != null || model.initiatives.any { it.subjects.isNotEmpty() }
    p {
        strong { +message("initiatives.heading") }
        +colon()
        +if (model.initiatives.isEmpty()) {
            message("initiatives.none")
        } else {
            (model.initiatives.mapIndexed { index, it -> message("initiatives.entry", index + 1, it.name, it.weight) } + message("initiatives.other", model.otherWeight)).joinToString(" · ")
        }
    }
    p { +message("initiatives.help") }
    form(action = keeping(kept, model.of.at("/to-do/initiatives")), method = FormMethod.post) {
        cardTable(model.of.named(message("initiatives.caption"))) {
            thead {
                tr {
                    for (column in listOfNotNull("rank", "name", "themes", "subjects".takeIf { takesSubjects }, "weight")) th(ThScope.col) { +message("initiatives.$column") }
                }
            }
            tbody {
                // Three blank rows to add initiatives, of weight 1.
                val rows = model.initiatives + List(3) { Initiative("", emptyList(), 1) }
                rows.forEachIndexed { index, row ->
                    tr {
                        td { field(InputType.number, "rank", "${index + 1}", "1") }
                        td { field(InputType.text, "name", row.name) }
                        td { field(InputType.text, "themes", row.themes.joinToString(", ")) { list = knownThemes } }
                        if (takesSubjects) td { field(InputType.text, "subjects", row.subjects.joinToString(", ")) { list = knownSubjects } }
                        td { field(InputType.number, "weight", "${row.weight}", "0") }
                    }
                }
            }
        }
        dataList {
            id = knownThemes
            for (theme in model.knownThemes) option { value = theme }
        }
        if (takesSubjects) dataList {
            id = knownSubjects
            for (subject in subjects) option { value = subject }
        }
        p {
            label {
                +message("initiatives.otherWeight")
                +" "
                input(type = InputType.number, name = "otherWeight") {
                    min = "0"
                    value = "${model.otherWeight}"
                }
            }
            +" "
            save(model.of, message("initiatives.save"))
        }
        if (model.knownThemes.isNotEmpty()) p { +message("initiatives.known", model.knownThemes.joinToString(", ")) }
        if (subjects.isNotEmpty()) p { +message("initiatives.knownSubjects", subjects.joinToString(", ")) }
    }
}

/** The button [text] of a form of the tracker [of], which it names for who does not see the block around it (product R43). */
private fun FlowContent.save(of: Reached, text: String) = button(type = ButtonType.submit) {
    if (of.name != null) attributes["aria-label"] = of.named(text)
    +text
}

/** A field of a row of the initiatives form, named by its column for a screen reader. */
private fun FlowContent.field(type: InputType, name: String, value: String, min: String? = null, more: kotlinx.html.INPUT.() -> Unit = {}) =
    input(type = type, name = name) {
        attributes["aria-label"] = message("initiatives.$name")
        this.value = value
        if (min != null) this.min = min
        more()
    }

private fun Tag.fullOnly() {
    attributes["data-full-only"] = ""
}

/** Marks what the short copy says alone: the page hides it, and the script shows it to the copy (work-queues R33). */
private fun P.briefOnly() {
    attributes["data-brief-only"] = ""
    hidden = true
}

/** The list that the two buttons copy (work-queues R26 to R29, R32, R33). */
private fun FlowContent.list(list: OneList, today: String) = div {
    id = "plan-copy"
    style = LIST
    p {
        fullOnly()
        style = TITLE
        +message("list.title", today)
    }
    p {
        briefOnly()
        style = TITLE
        +message("list.briefTitle", today)
    }
    plan(list)
}

/** The part of the tracker [of] in the view by release, under its name (product R43); [content] alone in a product of one. */
private fun FlowContent.trackerBlock(of: Reached, content: FlowContent.() -> Unit) {
    if (of.name == null) return content()
    div {
        p {
            style = TRACKER
            +of.name
        }
        content()
    }
}

/** The [list] of the page: its summary, how it is built, its queues, its waiting list and its inconsistencies. */
private fun FlowContent.plan(list: OneList) {
    val plan = list.plan
    val named = plan.initiatives.isNotEmpty()
    fun initiative(index: Int?) = index?.let { plan.initiatives[it].name } ?: message("list.otherThemes")
    fun optional(count: Int) = if (count > 0) message("list.optional", count) else ""

    p {
        fullOnly()
        style = MUTED
        +(message("list.total", plan.total) + optional(plan.optionalCount) + colon())
        val leftOut = if (plan.leftOut > 0) message("list.leftOut", plan.leftOut, list.models.flatMap { it.leftOut.keys }.distinct().joinToString(", ")) else null
        +(plan.queues.map { "${it.count} ${message("queue.${it.queue.name}").lowercase()}" } + listOfNotNull(message("list.waiting", plan.waitingCount), leftOut)).joinToString(" · ")
    }

    // How the list is built comes first, as in the reference (work-queues R32): whoever reads the list, here or in a
    // mail, starts with the initiatives and their shares.
    p {
        style = HEADING
        +message("how.heading")
    }
    if (named) {
        p {
            style = "margin: 0 0 4px;"
            +message("how.initiatives")
        }
        ol {
            style = BULLETS
            for (index in plan.initiatives.indices.toList() + null) {
                li {
                    style = BULLET
                    strong { +initiative(index) }
                    if (index != null) +" (${plan.initiatives[index].let { it.themes + it.subjects.map { subject -> message("how.subject", subject) } }.joinToString(", ")})"
                    +colon()
                    +(plan.shares.firstOrNull { it.initiative == index }?.let { message("how.share", it.percent) } ?: message("how.after"))
                }
            }
        }
    }
    ul {
        style = BULLETS
        fun rule(key: String, full: Boolean = false, vararg arguments: Any) = li {
            if (full) fullOnly()
            style = BULLET
            +message(key, *arguments)
        }
        val (some, whole) = list.models.partition { it.taken != null }
        fun named(models: List<ToDoModel>) = models.joinToString(", ") { it.of.name.orEmpty() }
        if (whole.size > 1) rule("how.trackers", false, named(whole))
        if (whole.isNotEmpty() && some.isNotEmpty()) rule("how.taken", false, named(some))
        rule("how.queues", full = true)
        if (list.models.any { it.dependencies.nearFinalStates.isNotEmpty() }) rule("how.almostFinished", full = true)
        if (named) rule("how.sharing")
        val dueSoon = list.models.filter { it.queues.dueSoonDays > 0 }.map { it.queues.dueSoonDays to it.of.name }
        when {
            dueSoon.isEmpty() -> rule("how.orderNoDueDate")
            list.models.distinctBy { it.queues.dueSoonDays }.size == 1 -> rule("how.order", false, dueSoon.first().first)
            else -> rule("how.order", false, dueSoon.joinToString(", ") { (days, name) -> "$days ($name)" })
        }
        ranks(list.models)?.let { rule("how.ranks", false, it) }
        rule(if (named) "how.blockersInitiative" else "how.blockers")
        rule("how.afterUnblocking")
        if (list.models.any { it.queues.solvableState != null }) rule("how.solvable")
        rule("how.optional")
        rule("how.waiting", full = true)
    }

    // The lines of the short copy (plan-order R10): those of its queues, then those that wait for nothing out of it. A
    // line comes after its blockers, so one pass finds them.
    val brief = mutableSetOf<Long>()
    fun inBrief(queue: Queue, line: InitiativeLine) = if (queue == Queue.AFTER_UNBLOCKING) brief.containsAll(line.blockedBy) else queue in BRIEF
    for (queue in plan.queues) for (line in queue.lines) if (inBrief(queue.queue, line)) brief += line.line.item
    var others = 0
    for (queue in plan.queues) {
        val out = queue.lines.map { it.line.item }.filterNot { it in brief }.toSet()
        // The lines that the limit cuts count in each copy as the lines shown do.
        val cut = queue.cut.size
        val briefCut = queue.cut.count { inBrief(queue.queue, it) }
        val whole = out.size == queue.lines.size && briefCut == 0
        if (queue.queue == Queue.AFTER_UNBLOCKING) others = out.size + cut - briefCut
        div {
            if (whole) fullOnly()
            // The figure of the queue leads here (work-queues R40).
            id = queueAnchor(queue.queue)
            table {
                style = TABLE_STYLE
                caption {
                    style = CAPTION
                    +message("queue.count", message("queue.${queue.queue.name}"), queue.count, optional(queue.optionalCount))
                    if (named && queue.byInitiative.size > 1) {
                        span {
                            style = "font-weight: normal; $DIM"
                            +" ${queue.byInitiative.joinToString(", ") { "${initiative(it.initiative)} ${it.count}" }}"
                        }
                    }
                }
                queueRows(list, queue, named, if (whole) emptySet() else out, ::initiative)
            }
            if (cut > 0) {
                p {
                    if (!whole && briefCut < cut) fullOnly()
                    style = MUTED
                    +message("queue.more", cut)
                }
            }
            if (briefCut in 1..<cut) {
                p {
                    briefOnly()
                    style = MUTED
                    +message("queue.more", briefCut)
                }
            }
        }
    }
    if (others > 0) {
        p {
            briefOnly()
            style = MUTED
            +message("list.briefOthers", others)
        }
    }

    // A blocker on one of these lines is not in the list shown (plan-order R4).
    val hiddenLines = plan.queues.flatMap { it.cut }.map { it.line.item }.toSet()
    if (plan.waiting.isNotEmpty()) {
        div {
            fullOnly()
            id = WAITING_ANCHOR
            table {
                style = TABLE_STYLE
                caption {
                    style = CAPTION
                    +message("waiting.heading", plan.waitingCount, message(if (named) "waiting.byInitiative" else "waiting.byPenalty"))
                }
                thead {
                    tr {
                        for (column in listOfNotNull("initiative".takeIf { named }, "blocker", "held")) {
                            th(ThScope.col) {
                                style = TH
                                +message("column.$column")
                            }
                        }
                    }
                }
                tbody {
                    for (group in plan.waiting) {
                        tr {
                            if (named) {
                                td {
                                    style = NARROW
                                    strong { +initiative(group.initiative) }
                                }
                            }
                            td {
                                val (kind, blocker, items, elsewhere) = group.group
                                val notShown = kind == WaitingKind.WORK_ITEM && blocker in hiddenLines
                                // A reference stays on one line, a sentence wraps, and so do an address and its title.
                                val request = if (kind == WaitingKind.REQUEST) list.of(items.first()).requests[blocker]?.first else null
                                val word = (elsewhere?.ref ?: request)?.let(list.words::get)
                                style = if (kind == WaitingKind.CIRCLE || notShown || request != null || word != null || elsewhere != null && elsewhere.ref == null) TD else NARROW
                                when (kind) {
                                    WaitingKind.WORK_ITEM -> if (elsewhere == null) item(list, blocker, WARNING) else farBlocker(elsewhere, WARNING)
                                    WaitingKind.REQUEST -> request(list.of(items.first()), blocker)
                                    WaitingKind.CIRCLE -> circle(list, items)
                                }
                                if (notShown) +" ${message("waiting.notShown")}"
                                word?.let { learned(it.text) }
                            }
                            td {
                                style = TD
                                group.group.items.forEachIndexed { index, held ->
                                    if (index > 0) br
                                    item(list, held)
                                    +" ${list.of(held).items[numberOf(held)]?.title.orEmpty()}"
                                }
                            }
                        }
                    }
                }
            }
            if (plan.waitingHidden > 0) {
                p {
                    style = MUTED
                    +message("waiting.more", plan.waitingHidden)
                }
            }
        }
    }

    if (plan.anomalies.isNotEmpty()) {
        div {
            fullOnly()
            p {
                style = HEADING
                +message("anomalies.heading")
            }
            ul {
                style = BULLETS
                for (anomaly in plan.anomalies) {
                    li {
                        style = BULLET
                        +"${message("anomaly.${anomaly.kind.name}")} (${anomaly.items.size})${colon()}"
                        references(anomaly.items) { item(list, it) }
                    }
                }
            }
        }
    }
}

/** What ranks the priorities of each of the [models] on the common scale (product R15, R45); `null` when they all have the same scale. */
private fun ranks(models: List<ToDoModel>): String? {
    if (models.distinctBy { it.dependencies.priorityScale to it.of.profile.priorityRanks }.size < 2) return null
    return models.joinToString(" · ") { model ->
        val scale = model.dependencies.priorityScale
        val given = model.of.profile.priorityRanks
        val said = scale.withIndex().joinToString(", ") { (level, label) -> "$label = ${given.getOrElse(level) { level + 1 }}" }
        model.of.said(if (scale.isEmpty()) message("how.ranks.none") else if (given.isEmpty()) said else "$said ${message("how.ranks.given")}")
    }
}

/** The links of a circle, "#a waits for #b, #b waits for #a" (plan-order R7). */
private fun FlowContent.circle(list: OneList, items: List<Long>) {
    +"${message("waiting.circle")}${colon()}"
    val links = items.flatMap { held -> list.waitsFor(held, items).map { held to it } }
    links.forEachIndexed { index, (held, blocker) ->
        if (index > 0) +", "
        item(list, held, WARNING)
        +" ${message("waiting.waitsFor")} "
        item(list, blocker, WARNING)
    }
}

/** The header and the lines of a queue, one column per datum (work-queues R27); the short copy leaves the lines [out]. */
private fun TABLE.queueRows(list: OneList, queue: InitiativeQueue, named: Boolean, out: Set<Long>, initiative: (Int?) -> String) {
    thead {
        tr {
            // No line left for the short copy: its columns would stand over nothing.
            if (out.size == queue.lines.size) fullOnly()
            for (column in listOfNotNull("initiative".takeIf { named }, "item", "title", "solvable".takeIf { queue.solvableColumn }, "due", "dependencies")) {
                th(ThScope.col) {
                    style = TH
                    +message("column.$column")
                }
            }
        }
    }
    tbody {
        for (line in queue.lines) {
            val number = line.line.item
            val cached = list.of(number).items[numberOf(number)]
            tr {
                if (number in out) fullOnly()
                if (named) {
                    td {
                        style = NARROW
                        strong { +initiative(line.initiative) }
                        // Not said twice: the dependencies cell already names what the line unblocks.
                        line.via?.takeIf { it !in line.line.unblocks }?.let { via ->
                            span {
                                style = DIM
                                +" ${message("line.via")} "
                                item(list, via, DIM)
                            }
                        }
                    }
                }
                td {
                    style = NARROW
                    item(list, number)
                }
                td {
                    style = TD
                    +cached?.title.orEmpty()
                    list.of(number).taken?.get(numberOf(number))?.let { one ->
                        br
                        span {
                            style = DIM
                            +one.said()
                        }
                    }
                    list.remaining[number]?.let { learned(it.text()) }
                }
                if (queue.solvableColumn) {
                    td {
                        style = NARROW
                        if (line.line.solvable) +message("line.solvable")
                    }
                }
                td {
                    style = NARROW
                    val due = cached?.dueDate?.take(10)
                    when {
                        due == null -> {}
                        line.line.overdue -> {
                            strong {
                                style = WARNING
                                +due
                            }
                            // Said in words too: a colour alone says nothing to some readers.
                            +" ${message("line.overdue")}"
                        }
                        else -> +due
                    }
                }
                td {
                    style = TD
                    dependencies(list, line)
                }
            }
        }
    }
}

/** A line that says what was learned here (machine-learning R20, R71), and that no copy takes. */
private fun FlowContent.learned(text: String) = span {
    // Each copy leaves out what the other says alone.
    for (mark in listOf("data-full-only", "data-brief-only")) attributes[mark] = ""
    // The card is a mail, light in both themes: so are the line and its chip.
    style = listOf("fill", "text-2").joinToString(" ") { "--$it: ${lightColour(it)};" }
    under {
        chip(message("additions.learned"))
        +" $text"
    }
}

/** What ties a line to other items (work-queues R27), its parts separated by " · "; nothing for a line on its own. */
private fun FlowContent.dependencies(list: OneList, line: InitiativeLine) {
    val parts = mutableListOf<FlowContent.() -> Unit>()
    val unblocks = line.line.unblocks
    val elsewhere = line.line.unblocksElsewhere
    if (unblocks.isNotEmpty() || elsewhere.isNotEmpty()) {
        parts += {
            +"${message("line.unblocks")} "
            references(unblocks) { item(list, it) }
            if (unblocks.isNotEmpty() && elsewhere.isNotEmpty()) +", "
            references(elsewhere) { far(it, linkStyle = LINK) }
        }
    }
    line.line.inheritsFrom?.takeIf { it !in unblocks }?.let { source ->
        parts += {
            +"${message("line.priorityFor")} "
            item(list, source)
        }
    }
    if (line.blockedBy.isNotEmpty()) {
        // After unblocking, each blocker is a line above: its order, not a fault (plan-order R8).
        parts += {
            +"${message("line.after")} "
            references(line.blockedBy) { item(list, it) }
        }
    } else {
        blockedBy(list.of(line.line.item), numberOf(line.line.item))?.let { parts += it }
    }
    val (of, number) = list.of(line.line.item) to numberOf(line.line.item)
    of.same[number]?.let { all ->
        parts += {
            +"${message("sameWork.with")} "
            references(all.filter { it.ref != of.of.ref(number) }) { far(it, linkStyle = LINK) }
        }
    }
    parts.forEachIndexed { index, part ->
        if (index > 0) +" · "
        part()
    }
    // Before when what it waits for elsewhere will probably not be closed (machine-learning R71), by its name when there are several.
    val waited = if (line.blockedBy.isNotEmpty()) emptyList() else of.planned.getValue(number).let { it.blockedElsewhere.mapNotNull { far -> far.ref } + it.requestBlockers.mapNotNull { id -> of.requests[id]?.first } }
        .mapNotNull { ref -> list.words[ref]?.let { "$ref" to it.text } }
    for ((name, text) in waited) learned(if (waited.size == 1) text else "$name${colon()}$text")
}

/** "blocked by" and all that [number] still waits for, work items, those of other projects (product R18), then requests (work-queues R27, R39); `null` when it waits for nothing. */
private fun blockedBy(model: ToDoModel, number: Long): (FlowContent.() -> Unit)? {
    val planned = model.planned.getValue(number)
    val blockers = buildList<FlowContent.() -> Unit> {
        for (id in model.releases.openBlockers[number].orEmpty()) add { item(model, id, WARNING) }
        for (far in planned.blockedElsewhere) add { farBlocker(far, WARNING) }
        for (id in planned.requestBlockers) add { request(model, id) }
    }
    if (blockers.isEmpty()) return null
    return {
        span {
            style = WARNING
            +"${message("line.blockedBy")} "
            references(blockers) { it() }
        }
    }
}

private fun <T> FlowContent.references(items: List<T>, reference: FlowContent.(T) -> Unit) = items.forEachIndexed { index, item ->
    if (index > 0) +", "
    reference(item)
}

/** "#<number>", after the name of its tracker in a product of several (product R3), linked to the cached item's address, else to the address the profile gives for a work item. */
private fun FlowContent.item(model: ToDoModel, number: Long, linkStyle: String = LINK) =
    linked("${model.of.ref(number)}", model.items[number]?.webUrl ?: model.dependencies.workItemAddress?.replace("{id}", "$number"), linkStyle)

/** The reference of the work item that [key] stands for in the [list]. */
private fun FlowContent.item(list: OneList, key: Long, linkStyle: String = LINK) = item(list.of(key), numberOf(key), linkStyle)

/** "<request word> #<number>", linked when the profile gives the address of a request; one that HERMES read whole has its title, and its own address (work-queues R28). */
private fun FlowContent.request(model: ToDoModel, number: Long) {
    val read = model.requests[number]?.second
    linked("${model.dependencies.requestSource} #$number", model.dependencies.requestAddress?.replace("{id}", "$number") ?: read?.webUrl, WARNING)
    if (read != null) +" ${read.title}"
    if (read?.state == WorkItemState.CLOSED) +" ${message("elsewhere.closed")}"
}

// Only a web address becomes a link: a tracker cannot slip a javascript: link into the page.
internal fun FlowOrPhrasingContent.linked(label: String, address: String?, linkStyle: String? = null) {
    if (address != null && (address.startsWith("https://") || address.startsWith("http://"))) {
        a(href = address) {
            if (linkStyle != null) style = linkStyle
            +label
        }
    } else {
        +label
    }
}
