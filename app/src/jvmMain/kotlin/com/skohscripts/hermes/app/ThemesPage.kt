package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.themes.ThemeFigures
import com.skohscripts.hermes.core.themes.ThemeReport
import com.skohscripts.hermes.core.themes.ThemeRow
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.core.themes.itemsWithoutTheme
import com.skohscripts.hermes.core.themes.themeReport
import com.skohscripts.hermes.core.themes.themesOverview
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.MAIN
import kotlinx.html.TD
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.checkBoxInput
import kotlinx.html.colorInput
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textInput
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

/** The colour of a theme created without one (themes R12). */
private const val THEME_COLOR = "#6699cc"
private val COLOR = Regex("#[0-9a-fA-F]{6}")

/** The class of a name that a dot precedes, and, with a number, the class of one of the five colours of the dots (application-theme R22). */
internal const val KIND = "kind"

/** The colours of the dots: the tokens `kind-1` to `kind-5` of the suite theme. */
private const val DOT_COLOURS = 5

/**
 * The dots of the themes of a project (application-theme R22): [prefix] is the one of the theme labels, and each
 * theme of the first level has its place among them, from 1.
 */
internal class ThemeDots(val prefix: String, private val separator: String, private val places: Map<String, Int>) {
    /** The classes of the dot of [theme], a name without the prefix: the colour of its first level, the neutral one from the sixth. */
    fun of(theme: String): String = places[theme.substringBefore(separator)]?.takeIf { it <= DOT_COLOURS }?.let { "$KIND $KIND-$it" } ?: KIND

    /** The classes of the dot of [label], `null` when it names no theme. */
    fun ofLabel(label: String): String? =
        label.takeIf { it.startsWith(prefix) }?.substring(prefix.length)?.takeIf { it.isNotEmpty() && !it.startsWith(separator) }?.let(::of)
}

/**
 * The dots of the themes that the cached work items of a project bear (themes R1, application-theme R22): the
 * themes of the first level in alphabetical order, whatever the list a page shows; `null` when the profile names
 * no theme labels.
 */
internal fun themeDots(cached: Collection<WorkItem>, settings: ThemeSettings?): ThemeDots? {
    if (settings == null) return null
    val first = cached.flatMap { themeNames(it, settings.prefix, settings.separator) }.map { it.substringBefore(settings.separator) }.distinct().sorted()
    return ThemeDots(settings.prefix, settings.separator, first.withIndex().associate { (index, name) -> name to index + 1 })
}

/**
 * What the pages of the themes read of the cache (themes R1): `null` plan items when the profile names no theme
 * labels; [labels] holds the labels of the tracker, `null` when they were not read or could not be (themes R10); without
 * [writes], no form that would write to the tracker is shown (product R7).
 */
private class Themes(
    val profile: Profile,
    val items: Map<Long, WorkItem>,
    val plan: List<PlanItem>?,
    val refreshedAt: String?,
    val writes: Boolean,
    val labels: List<String>? = null,
    val notice: Said? = null,
) {
    val dependencies: DependencySettings? = profile.dependencies
    val rules: ThemeRules? = dependencies?.themes?.let { ThemeRules(it.separator, dependencies.workflowStates, dependencies.nearFinalStates, dependencies.blockedLabel) }
    val prefix: String = dependencies?.themes?.prefix.orEmpty()
    val dots: ThemeDots? = themeDots(items.values, dependencies?.themes)
}

internal fun reportAddress(name: String) = "/themes/${name.encodeURLPathPart()}"

/**
 * The name of a theme as a form gives it (themes R12): without the prefix of the theme labels when it was typed, each
 * level trimmed; `null` when a level is empty.
 */
internal fun themeName(text: String?, themes: ThemeSettings): String? {
    val typed = text.orEmpty().trim()
    val levels = (if (typed.startsWith(themes.prefix, ignoreCase = true)) typed.substring(themes.prefix.length) else typed).split(themes.separator).map(String::trim)
    return levels.joinToString(themes.separator).takeIf { levels.none(String::isEmpty) }
}

/**
 * The pages of the themes (themes R1 to R14), read from the cache of [profile]'s project in [store]; the forms of the
 * overview create, rename and delete theme labels in [tracker], or say what they would have written while [dryRun] is
 * on (dry-run R13).
 */
internal fun Application.themesPages(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, dryRun: DryRun, record: Record? = null) {
    val delivery = profile.deliveryTracker

    suspend fun themes(live: Boolean = false): Themes {
        val dependencies = profile.dependencies?.takeIf { it.themes != null }
        // The themes no work item bears are known to the tracker only; without them the page still shows the others.
        val labels = if (!live || dependencies == null) {
            null
        } else {
            try {
                tracker.labels().map { it.name }
            } catch (e: TrackerException) {
                err("themes: ${message("themes.labelsFailed", e.message.orEmpty())}")
                null
            }
        }
        return withContext(Dispatchers.IO) {
            val cached = store.workItems(delivery.apiUrl, delivery.project)
            Themes(
                profile, cached.associateBy { it.number },
                dependencies?.let { planItems(cached, it, profile.workQueues ?: WorkQueueSettings(), delivery.workItemLink, requestLink = profile.requestLink) }, store.refreshTime(delivery),
                tracker.writes, labels, if (live) notice.take() else null,
            )
        }
    }

    /**
     * Applies [write] to the label of [theme] and to those of its sub-themes, as the tracker lists them, then
     * refreshes the cache and says in a notice of [done] how many were written and what failed (themes R13, R14).
     */
    suspend fun writeFamily(theme: String, done: String, write: suspend DeliveryTracker.(label: String) -> Unit) {
        val themes = profile.dependencies!!.themes!!
        val label = themes.prefix + theme
        val failures = mutableListOf<String>()
        var written = 0
        val planning = dryRun.planning(tracker)
        try {
            val family = tracker.labels().map { it.name }.filter { it == label || it.startsWith(label + themes.separator) }
            if (family.isEmpty()) return notice.set(message("themes.unknown", label), failed = true)
            for (one in family) {
                try {
                    (planning ?: tracker).write(one)
                    written++
                } catch (e: TrackerException) {
                    failures += "$one: ${e.message.orEmpty()}"
                }
            }
            if (planning != null) return notice.set(planning.projectNotice())
            // The work items of the cache bear the labels as the tracker now has them.
            if (written > 0) refreshCache(tracker, store, delivery, profile.tracking(), record)
        } catch (e: TrackerException) {
            failures += e.message.orEmpty()
        }
        failures.forEach { err("themes: $it") }
        notice.set(listOfNotNull(message(done, written, label), failures.takeIf { it.isNotEmpty() }?.let { message("themes.failed", it.size, it.first()) }).joinToString(" "), failed = failures.isNotEmpty())
    }

    fun HTML.page(
        title: String, heading: String, themes: Themes, viewer: Viewer?, actions: (DIV.() -> Unit)? = null, wide: Boolean = false, mark: String? = null,
        content: MAIN.(List<PlanItem>, ThemeRules) -> Unit,
    ) {
        pageHead(title)
        // The overview holds the table of the themes, a wide one (application-theme R18).
        page("/themes", viewer, WIDE.takeIf { wide }) {
            pageTitle(
                heading,
                line = {
                    +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
                    refreshed(themes.refreshedAt)
                },
                // The links of a report stand beside its title, when the profile names the themes they lead to.
                actions = actions.takeIf { themes.rules != null && themes.plan != null },
                mark = mark,
            )
            lastNotice(themes.notice)
            val plan = themes.plan
            val rules = themes.rules
            if (plan == null || rules == null) p { +message("themes.noProfile", profile.name) } else content(plan, rules)
        }
    }

    routing {
        post("/themes") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val settings = profile.dependencies?.themes ?: return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val name = themeName(form["name"], settings)
            if (name == null) {
                notice.set(message("themes.badName", settings.separator), failed = true)
            } else {
                try {
                    val planning = dryRun.planning(tracker)
                    val created = (planning ?: tracker).createLabel(settings.prefix + name, form["color"]?.takeIf(COLOR::matches) ?: THEME_COLOR)
                    notice.set(planning?.projectNotice() ?: message("themes.created", created.name))
                } catch (e: TrackerException) {
                    val failed = message("themes.failed", 1, e.message.orEmpty())
                    err("themes: $failed")
                    notice.set(failed, failed = true)
                }
            }
            call.seeOther("/themes")
        }
        post("/themes/rename") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val settings = profile.dependencies?.themes ?: return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val old = themeName(form["theme"], settings) ?: return@post call.respond(HttpStatusCode.NotFound)
            val name = themeName(form["name"], settings)
            when (name) {
                null -> notice.set(message("themes.badName", settings.separator), failed = true)
                old -> notice.set(message("themes.unchanged", settings.prefix + old))
                // A sub-theme keeps what follows the name of the theme renamed.
                else -> writeFamily(old, "themes.renamed") { renameLabel(it, settings.prefix + name + it.substring(settings.prefix.length + old.length)) }
            }
            call.seeOther("/themes")
        }
        post("/themes/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val settings = profile.dependencies?.themes ?: return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val old = themeName(form["theme"], settings) ?: return@post call.respond(HttpStatusCode.NotFound)
            if (form["confirm"] == "yes") writeFamily(old, "themes.deleted") { deleteLabel(it) } else notice.set(message("themes.notConfirmed", settings.prefix + old), failed = true)
            call.seeOther("/themes")
        }
        get("/themes") {
            val themes = themes(live = true)
            call.respondHtml { page(message("themes.pageTitle"), message("themes.heading"), themes, call.viewer, wide = true) { plan, rules -> overview(themes, plan, rules) } }
        }
        get("/themes/{name}") {
            val themes = themes()
            val name = call.parameters["name"].orEmpty()
            call.respondHtml {
                val links: DIV.() -> Unit = {
                    a(href = "/themes", classes = LINK_BUTTON) { +message("theme.back") }
                    // The page of a theme counts its closed items with the open ones: its link lists every state (backlog R2).
                    a(href = address(BacklogFilter(label = themes.prefix + name)), classes = LINK_BUTTON) { +message("theme.items") }
                }
                page(message("theme.pageTitle", themes.prefix + name), message("theme.heading", themes.prefix + name), themes, call.viewer, links, mark = themes.dots?.of(name)) { plan, rules ->
                    report(themes, themeReport(plan, name, rules), plan.associateBy { it.id }, rules)
                }
            }
        }
    }
}

private const val FULL = 100

private fun FlowContent.progress(figures: ThemeFigures) =
    bar(
        figures.progress, message("readiness.percent", "${figures.progress}"), message("readiness.progress"),
        // What is closed among all the work items of the theme, and their share (themes R4).
        note = message("themes.progress.closedOf", "${figures.closed}", "${figures.total}", "${figures.closedPercent}"),
        // A theme whose work items are all done is green (application-theme R23).
        state = BarState.DONE.takeIf { figures.progress == FULL },
    )

/** The open items of a theme by state, each state in a chip with its count; a near-final one says so, in green (themes R4, R8). */
private fun FlowOrPhrasingContent.states(figures: ThemeFigures, withoutState: Int = 0, noState: String = "theme.noState") = span("chips") {
    for (state in figures.byState) {
        // A quiet tag of the value alone, the whole label in its title (application-theme R21).
        span("chip chip-label") {
            title = state.state
            +"${labelValue(state.state)} "
            span(MONO) { +"${state.count}" }
        }
        if (state.nearFinal) chip(message("themes.nearFinal"), "done")
    }
    if (withoutState > 0) chip(message(noState, "$withoutState"), "short")
}

private fun FlowOrPhrasingContent.item(themes: Themes, number: Long) {
    linked("#$number", themes.items[number]?.webUrl ?: themes.dependencies?.workItemAddress?.replace("{id}", "$number"))
}

/** The number of a work item in the monospace, outside the block that is copied (application-theme R12). */
private fun FlowOrPhrasingContent.number(themes: Themes, number: Long) = span(MONO) { item(themes, number) }

/**
 * The forms that rename and delete the theme [name] and its sub-themes (themes R11, R13, R14), in the menu "Edit"
 * (application-theme R13), which says the label of the theme to who does not see its row; [atEnd] in a row of the
 * table, where the menu opens against the end of the line.
 */
private fun FlowContent.editForms(themes: Themes, name: String, atEnd: Boolean = false) = menu({ +message("themes.column.edit") }, label = message("themes.edit", themes.prefix + name), atEnd = atEnd) {
    val label = themes.prefix + name
    form(action = "/themes/rename", method = FormMethod.post) {
        hiddenInput(name = "theme") { value = name }
        p {
            label {
                +"${message("themes.newName")} "
                textInput(name = "name") {
                    value = name
                    required = true
                }
            }
            +" "
            button(type = ButtonType.submit) { +message("themes.rename") }
        }
    }
    form(action = "/themes/delete", method = FormMethod.post) {
        hiddenInput(name = "theme") { value = name }
        p {
            label {
                checkBoxInput(name = "confirm") {
                    value = "yes"
                    required = true
                }
                +" ${message("themes.confirmDelete", label)}"
            }
            +" "
            button(type = ButtonType.submit) { +message("themes.delete") }
        }
    }
}

private fun MAIN.overview(themes: Themes, plan: List<PlanItem>, rules: ThemeRules) {
    // The themes of the tracker no cached work item bears (themes R10), by name.
    val borne = plan.flatMap { it.themes }.toSet()
    val empty = themes.labels.orEmpty().filter { it.startsWith(themes.prefix) }.map { it.substring(themes.prefix.length) }
        .filter { it.isNotEmpty() && !it.startsWith(rules.separator) && it !in borne }.distinct().sorted()
    val rows = themesOverview(plan, rules, empty)
    val orphans = itemsWithoutTheme(plan)
    section("card") {
        attributes["aria-label"] = message("figures.label")
        dl("figures") {
            figure(message("themes.figure.themes"), "${rows.size}")
            figure(message("themes.figure.empty"), if (themes.labels == null) NO_VALUE else "${empty.size}")
            figure(message("themes.figure.orphans"), "${orphans.size}")
        }
    }
    // The order to treat the themes in, by their dependencies (dependencies R37, R38).
    dependencyPanels(themes.items.values.toList(), themes.dependencies, themes.profile.deliveryTracker.workItemLink, requestLink = themes.profile.requestLink)?.let { dependencyPanel(listOf(it), withOrder = true) }
    if (rows.isEmpty()) {
        empty(message("themes.none"))
    } else {
        fun column(name: String, kind: Kind, rank: Int? = null, mark: (TD.(ThemeRow) -> Unit)? = null, cell: FlowContent.(ThemeRow) -> Unit) =
            Column(message("themes.column.$name"), kind, rank, mark = mark, cell = cell)
        val columns = listOfNotNull(
            column(
                "theme", Kind.MAIN,
                // The tree of the themes: a level deeper, a step to the right.
                mark = { row -> if (row.depth > 0) style = "padding-left: ${row.depth * 1.5}em;" },
            ) { row ->
                // The dot of the theme, then its name: the colour alone says nothing (application-theme R22).
                span(themes.dots?.of(row.name) ?: KIND) { a(href = reportAddress(row.name)) { +row.shortName } }
                under { span(MONO) { +"${themes.prefix}${row.name}" } }
            },
            // Five columns (themes R4): a count stands under the value it explains, and a zero is left out.
            column("progress", Kind.PROGRESS) { row -> progress(row.figures) },
            column("open", Kind.NUMBER, 2) { row ->
                +"${row.figures.open}"
                val parts = listOfNotNull(
                    message("themes.open.mustHave", "${row.figures.mustHave}").takeIf { row.figures.mustHave > 0 },
                    message("themes.open.optional", "${row.figures.optional}").takeIf { row.figures.optional > 0 },
                )
                for (part in parts) under { +part }
            },
            column("states", Kind.LABELS, 3) { row -> if (row.figures.byState.isNotEmpty() || row.withoutState > 0) states(row.figures, row.withoutState, "themes.withoutState") },
            column("edit", Kind.ACTIONS) { row -> editForms(themes, row.name, atEnd = true) }.takeIf { themes.writes },
        )
        dataTable(columns, rows, name = message("themes.heading"))
    }
    h2 { +message("themes.orphans", "${orphans.size}") }
    if (orphans.isEmpty()) {
        p { +message("themes.orphans.none") }
    } else {
        ul {
            for (orphan in orphans) {
                li {
                    number(themes, orphan.id)
                    +" ${themes.items[orphan.id]?.title.orEmpty()}"
                    if (themes.writes) {
                        +" · "
                        a(href = "/work-items/${orphan.id}/edit") { +message("themes.assign") }
                    }
                }
            }
        }
    }
    h2 { +message("themes.empty", "${empty.size}") }
    when {
        themes.labels == null -> p { +message("themes.empty.unread") }
        empty.isEmpty() -> p { +message("themes.empty.none") }
        else -> ul {
            for (name in empty) {
                li {
                    span(MONO) { +"${themes.prefix}$name" }
                    if (themes.writes) editForms(themes, name)
                }
            }
        }
    }
    if (themes.writes) fold(message("themes.new"), message("themes.new.holds")) {
        form(action = "/themes", method = FormMethod.post) {
            p {
                label {
                    +"${message("themes.name", themes.prefix)} "
                    textInput(name = "name") { required = true }
                }
                +" "
                label {
                    +"${message("themes.color")} "
                    colorInput(name = "color") { value = THEME_COLOR }
                }
                +" "
                button(type = ButtonType.submit) { +message("themes.create") }
            }
        }
    }
}

/** What a line says of an open item after its title (themes R8): its state, its release, its assignees and what it waits for. */
private fun FlowContent.line(themes: Themes, report: ThemeReport, planned: PlanItem) {
    val cached = themes.items[planned.id]
    item(themes, planned.id)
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
    +cached?.title.orEmpty()
    val due = cached?.milestoneDueDate?.take(10)
    val parts = listOf(
        if (planned.blocked) message("theme.line.blocked") else planned.workflowState ?: message("theme.line.noState"),
        when {
            planned.release == null -> message("theme.line.noRelease")
            due == null -> message("theme.line.release.noDue", planned.release!!)
            else -> message("theme.line.release", planned.release!!, due)
        },
        planned.assignees.joinToString().ifEmpty { message("report.unassigned") },
    )
    +" · ${parts.joinToString(" · ")}"
    val blockers = report.openBlockers[planned.id].orEmpty()
    if (blockers.isEmpty() && planned.requestBlockers.isEmpty()) return
    +" · ${message("theme.line.blockedBy")} "
    blockers.forEachIndexed { index, blocker ->
        if (index > 0) +", "
        item(themes, blocker)
    }
    planned.requestBlockers.forEachIndexed { index, request ->
        if (index > 0 || blockers.isNotEmpty()) +", "
        linked("${themes.dependencies!!.requestSource} #$request", themes.dependencies.requestAddress?.replace("{id}", "$request"))
    }
}

private fun MAIN.report(themes: Themes, report: ThemeReport, planned: Map<Long, PlanItem>, rules: ThemeRules) {
    val figures = report.figures
    val label = themes.prefix + report.name
    if (figures.total == 0) return empty(message("theme.empty", label))
    section("card") {
        attributes["aria-label"] = message("figures.label")
        dl("figures") {
            figure(message("theme.figure.progress"), message("readiness.percent", "${figures.progress}"), message("theme.figure.closedShare", "${figures.closedPercent}"))
            figure(message("theme.figure.total"), "${figures.total}", message("theme.closed", "${figures.closed}"))
            figure(message("theme.figure.open"), "${figures.open}", "${message("theme.mustHave", "${figures.mustHave}")} · ${message("theme.optional", figures.optional)}")
            if (report.withoutState.isNotEmpty()) figure(message("theme.figure.withoutState"), "${report.withoutState.size}")
            if (report.blockedCount > 0) figure(message("theme.figure.blocked"), "${report.blockedCount}")
        }
    }

    h2 { +message("theme.byState") }
    if (figures.open == 0) {
        empty(message("theme.byState.none"))
    } else {
        p { states(figures, report.withoutState.size) }
        if (report.withoutState.isNotEmpty()) {
            ul {
                for (number in report.withoutState) {
                    li {
                        number(themes, number)
                        +" ${themes.items[number]?.title.orEmpty()} · ${themes.items[number]?.assignees?.joinToString().orEmpty().ifEmpty { message("report.unassigned") }}"
                    }
                }
            }
        }
    }

    h2 { +message("theme.open.heading", "${figures.open}") }
    if (figures.open == 0) {
        empty(message("theme.open.none"))
    } else {
        p {
            button(type = ButtonType.button) {
                id = "copy-plan"
                attributes["data-done"] = message("copy.done")
                attributes["data-failed"] = message("copy.failed")
                +message("theme.copy")
            }
        }
        // The block the button copies (themes R8): its title, its figures, then the open items in the order to handle them.
        div {
            id = "plan-copy"
            p { +message("theme.copy.title", label, figures.total, "${figures.progress}") }
            ul {
                li { +message("theme.copy.closed", "${figures.closed}", "${figures.closedPercent}") }
                li {
                    val mustHave = themes.dependencies?.mustHave?.milestone?.let { message("theme.copy.mustHave.release", "${figures.mustHave}", it) } ?: message("theme.mustHave", "${figures.mustHave}")
                    +message("theme.copy.open", "${figures.open}", mustHave, "${figures.optional}")
                }
                if (report.blockedCount > 0) li { +message("theme.copy.blocked", report.blockedCount) }
                if (report.withoutState.isNotEmpty()) li { +message("theme.copy.withoutState", report.withoutState.size) }
                for (state in figures.byState) li { +message(if (state.nearFinal) "theme.copy.state.nearFinal" else "themes.state", state.state, "${state.count}") }
            }
            ol { for (number in report.openItems) li { line(themes, report, planned.getValue(number)) } }
        }
        script { unsafe { +COPY_SCRIPT } }
    }

    h2 { +message("theme.closed.heading", "${figures.closed}") }
    if (figures.closed == 0) return empty(message("report.none"))
    ul {
        for (number in report.closedItems) {
            li {
                number(themes, number)
                +" ${themes.items[number]?.title.orEmpty()} · ${themes.items[number]?.assignees?.joinToString().orEmpty().ifEmpty { message("report.unassigned") }}"
            }
        }
    }
}
