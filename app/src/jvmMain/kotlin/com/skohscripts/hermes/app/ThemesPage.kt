package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.product.Subject
import com.skohscripts.hermes.core.product.SubjectLabel
import com.skohscripts.hermes.core.product.SubjectSource
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.product.subjectsOf
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.asksForState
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
import io.ktor.http.encodeURLPathPart
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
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
 * What the pages of the themes read of the tracker [of] (themes R1): what a number or a theme names is looked for in its cached
 * work items alone (product R4). [labels] holds the labels of the tracker, `null` when they were not read, or could not be because
 * of the [failure] (themes R10); [links] is what its work items have with those of other projects, in a product of several (product
 * R18), and [source] what its labels say of the subjects of the product (product R27). One whose profile names no theme labels has
 * no theme, and the labels that a person put in a subject.
 */
internal class Themes(val of: Reached, val source: SubjectSource, val links: TrackerLinks?, val labels: List<String>? = null, val failure: TrackerError? = null) {
    val dependencies: DependencySettings = of.profile.dependencies ?: DependencySettings()
    val settings: ThemeSettings? = dependencies.themes
    val prefix: String = settings?.prefix.orEmpty()
    val items: Map<Long, WorkItem> = source.items.associateBy { it.number }
    val plan: List<PlanItem> = planItems(source.items.toList(), dependencies, of.profile.workQueues ?: WorkQueueSettings(), of.profile.deliveryTracker.workItemLink, requestLink = of.profile.requestLink, links = links)
    val rules = ThemeRules(settings?.separator.orEmpty(), dependencies.workflowStates, dependencies.nearFinalStates, dependencies.blockedLabel, of.profile.asksForState)
    val dots: ThemeDots? = themeDots(source.items, settings)

    /** The themes of the tracker no cached work item bears (themes R10), by name. */
    val empty: List<String> = if (settings == null) emptyList() else plan.flatMap { it.themes }.toSet().let { borne ->
        labels.orEmpty().filter { it.startsWith(prefix) }.map { it.substring(prefix.length) }
            .filter { it.isNotEmpty() && !it.startsWith(settings.separator) && it !in borne }.distinct().sorted()
    }

    /** The numbers of the work items that bear one of the [labels]. */
    fun bearing(labels: Collection<String>): Set<Long> = items.values.filter { item -> item.labels.any { it in labels } }.mapTo(mutableSetOf()) { it.number }
}

/**
 * A row of a table of themes: a theme, or a label of a subject ([label], product R64), of one tracker, or a [subject] over several
 * (product R43), with the [parts] of [row] that each tracker has.
 */
internal class ThemeLine(val row: ThemeRow, val parts: List<Pair<Themes, ThemeRow>>, val subject: Subject? = null, val label: SubjectLabel? = null) {
    /** The tracker of a row that has one. */
    val of: Themes get() = parts.first().first
}

/** The address of the report of [theme], a name without its prefix; [tracker] names its tracker in a product of several (product R4). */
internal fun reportAddress(theme: String, tracker: String?) = listOfNotNull("/themes", tracker, theme.encodeURLPathPart()).joinToString("/")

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
 * The pages of the themes (themes R1 to R14), read from the cache in [store] of the [trackers] whose parts hold them and
 * that have theme labels (product R43, R48), the names of the trackers without the part being [notHere]; the forms of the
 * overview create, rename and delete theme labels in the tracker they name.
 */
internal fun Application.themesPages(trackers: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit, notHere: List<String> = emptyList(), insights: Insights? = null) {
    val covered = trackers.filter { Part.BACKLOG in it.profile.deliveryTracker.parts }
    val themed = covered.filter { it.profile.dependencies?.themes != null }
    val without = (covered - themed.toSet()).mapNotNull { it.name }

    /** Those that the overview shows: a tracker without theme labels is there as soon as a person put one of its labels in a subject (product R43). */
    suspend fun listed(): List<Reached> = if (covered.size < 2) themed else withContext(Dispatchers.IO) { covered.filter { one -> one in themed || store.subjectLabels(one).values.any { it.isNotEmpty() } } }

    /** What the overview shows of the trackers [shown], whose labels are read side by side: only the trackers know the themes that no work item bears (themes R10). */
    suspend fun overviews(shown: List<Reached>): List<Themes> = coroutineScope {
        val links = withContext(Dispatchers.IO) { store.linksOf(trackers) }
        shown.map { one ->
            async {
                val (labels, failure) = try {
                    (if (one in themed) one.tracker.labels().map { it.name } else emptyList()) to null
                } catch (e: TrackerException) {
                    null to e.reason
                }
                withContext(Dispatchers.IO) { Themes(one, store.subjectSource(one), links[one], labels, failure) }
            }
        }.awaitAll()
    }

    suspend fun refreshTimes(shown: List<Reached>) = withContext(Dispatchers.IO) { shown.map { it to store.refreshTime(it.profile.deliveryTracker) } }

    routing {
        get("/themes") {
            val listed = listed()
            val names = listed.mapNotNull { it.name }
            val kept = call.keptTrackers(names)
            val shown = overviews(listed.filter { it.keptBy(kept) })
            for (one in shown) if (one.failure != null) err("themes: ${one.of.said(message("themes.labelsFailed", one.failure.message))}")
            val lines = refreshTimes(shown.map { it.of }.ifEmpty { covered })
            val old = withContext(Dispatchers.IO) { store.oldReadings(shown.map { it.of }) }
            val said = notice.take()
            // What rises or takes longer among the themes that the page lists (insights § Where an insight is shown).
            val rows = shown.map { it.of.name }.toSet()
            val block = insights.block(call, store) { insight -> insight.trend?.subject?.theme == true && insight.trackers.any { it in rows } }
            call.respondHtml {
                pageHead(message("themes.pageTitle"))
                // The overview holds the table of the themes, a wide one (application-theme R18).
                page("/themes", call.viewer, WIDE) {
                    pageTitle(message("themes.heading"), line = { projectLines(lines, { it.first }) { refreshed(it.second) } })
                    oldReadingsLine(old)
                    notInThisPage(notHere)
                    if (shown.isNotEmpty() && without.isNotEmpty()) p(SECONDARY) { +message("themes.noneFor", without.joinToString(", ")) }
                    lastNotice(said)
                    block?.invoke(this)
                    if (covered.isEmpty()) return@page
                    if (shown.isEmpty()) noThemes(covered.first().profile, call.viewer) else overview(shown, names, kept)
                }
            }
        }
        // A product whose profile names no theme labels says so on both pages; beside others, a tracker without them has no report.
        for (one in themed.ifEmpty { covered }) {
            get("${one.at("/themes")}/{name}") {
                val themes = if (one in themed) withContext(Dispatchers.IO) { Themes(one, store.subjectSource(one), store.linksOf(trackers)[one]) } else null
                val lines = refreshTimes(listOf(one))
                val name = call.parameters["name"].orEmpty()
                val label = one.profile.dependencies?.themes?.prefix.orEmpty() + name
                val links: DIV.() -> Unit = {
                    a(href = "/themes", classes = LINK_BUTTON) { +message("theme.back") }
                    // The page of a theme counts its closed items with the open ones: its link lists every state (backlog R2).
                    a(href = address(BacklogFilter(label = label, trackers = listOfNotNull(one.name))), classes = LINK_BUTTON) { +message("theme.items") }
                    // From there a person adds a theme of another name, or puts this one back (product R64).
                    if (covered.size > 1) themes?.source?.let { it.subjectOf(label) ?: it.nameOf(label) }?.let { a(href = subjectAddress(it), classes = LINK_BUTTON) { +message("theme.subject") } }
                }
                val report = themes?.let { themeReport(it.plan, name, it.rules) }
                // The work items of the theme, open and closed (insights § Where an insight is shown).
                val numbers = report?.let { (it.openItems + it.closedItems).toSet() }.orEmpty()
                val block = insights.block(call, store) { insight ->
                    insight.ofWorkItems && insight.items.any { it.ref.tracker == one.name && it.ref.number in numbers } || insight.isOfTheme(themes?.source?.let { it.subjectOf(label) ?: it.nameOf(label) } ?: name, listOf(one.name))
                }
                call.respondHtml {
                    pageHead(message("theme.pageTitle", one.named(label)))
                    page("/themes", call.viewer) {
                        pageTitle(
                            message("theme.heading", one.named(label)),
                            line = { projectLines(lines, { it.first }) { refreshed(it.second) } },
                            // The links stand beside the title when the profile names the themes they lead to.
                            actions = links.takeIf { themes != null },
                            mark = themes?.dots?.of(name),
                        )
                        block?.invoke(this)
                        if (themes == null || report == null) noThemes(one.profile, call.viewer) else report(Reported(themes.of.named(label), message("theme.empty", label), report, themes.plan, listOf(themes to report)))
                    }
                }
            }
            writeRoutes(one, covered, store, notice, err)
        }
        subjectPage(covered, trackers, store, notice, insights)
    }
}

/** What the two pages say of a profile that names no theme labels (themes R4). */
private fun FlowContent.noThemes(profile: Profile, viewer: Viewer?) = p {
    +message("themes.noProfile", profile.name)
    settingLink(profile, "dependencies.themes", viewer)
}

/**
 * The creation, the renaming and the deletion of the themes of the tracker [of] (themes R12 to R14), whose labels alone are
 * written (product R4), or what they would have written while its dry run is on (dry-run R13); [covered] are the trackers of the
 * page, whose filter the answer returns to, and whose subjects follow a theme renamed (product R65).
 */
private fun Route.writeRoutes(of: Reached, covered: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit) {
    val settings = of.profile.dependencies?.themes

    fun say(text: String, failed: Boolean = false) = notice.set(of.said(text), failed)

    suspend fun ApplicationCall.back() = seeOther(keeping(keptTrackers(covered.mapNotNull { it.name }), "/themes"))

    /**
     * Applies [write] to the label of [theme] and to those of its sub-themes, as the tracker lists them, then
     * refreshes the cache and says in a notice of [done] how many were written and what failed (themes R13, R14). What a person
     * said of the subject of a label follows it when [newName] gives it another one (product R65).
     */
    suspend fun writeFamily(themes: ThemeSettings, theme: String, done: String, newName: ((String) -> String)? = null, write: suspend DeliveryTracker.(label: String) -> Unit) {
        val label = themes.prefix + theme
        val failures = mutableListOf<String>()
        val written = mutableListOf<String>()
        val planning = of.dryRun.planning(of.tracker)
        try {
            val family = of.tracker.labels().map { it.name }.filter { it == label || it.startsWith(label + themes.separator) }
            if (family.isEmpty()) return say(message("themes.unknown", label), failed = true)
            for (one in family) {
                try {
                    (planning ?: of.tracker).write(one)
                    written += one
                } catch (e: TrackerException) {
                    failures += "$one: ${e.message.orEmpty()}"
                }
            }
            if (planning != null) return say(planning.projectNotice())
            if (newName != null) withContext(Dispatchers.IO) { store.followRenamed(covered, of, written.associateWith(newName)) }
            // The work items of the cache bear the labels as the tracker now has them.
            if (written.isNotEmpty()) refreshCache(of.tracker, store, of.profile.deliveryTracker, of.tracking(), of.record, of.moved)
        } catch (e: TrackerException) {
            failures += e.message.orEmpty()
        }
        failures.forEach { err("themes: ${of.said(it)}") }
        say(listOfNotNull(message(done, written.size, label), failures.takeIf { it.isNotEmpty() }?.let { message("themes.failed", it.size, it.first()) }).joinToString(" "), failed = failures.isNotEmpty())
    }

    post(of.at("/themes")) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (settings == null) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val name = themeName(form["name"], settings)
        if (name == null) {
            say(message("themes.badName", settings.separator), failed = true)
        } else {
            try {
                val planning = of.dryRun.planning(of.tracker)
                val created = (planning ?: of.tracker).createLabel(settings.prefix + name, form["color"]?.takeIf(COLOR::matches) ?: THEME_COLOR)
                say(planning?.projectNotice() ?: message("themes.created", created.name))
            } catch (e: TrackerException) {
                val failed = message("themes.failed", 1, e.message.orEmpty())
                err("themes: ${of.said(failed)}")
                say(failed, failed = true)
            }
        }
        call.back()
    }
    post("${of.at("/themes")}/rename") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (settings == null) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val old = themeName(form["theme"], settings) ?: return@post call.respond(HttpStatusCode.NotFound)
        val name = themeName(form["name"], settings)
        when (name) {
            null -> say(message("themes.badName", settings.separator), failed = true)
            old -> say(message("themes.unchanged", settings.prefix + old))
            // A sub-theme keeps what follows the name of the theme renamed.
            else -> {
                val newName = { label: String -> settings.prefix + name + label.substring(settings.prefix.length + old.length) }
                writeFamily(settings, old, "themes.renamed", newName) { renameLabel(it, newName(it)) }
            }
        }
        call.back()
    }
    post("${of.at("/themes")}/delete") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (settings == null) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val old = themeName(form["theme"], settings) ?: return@post call.respond(HttpStatusCode.NotFound)
        if (form["confirm"] == "yes") writeFamily(settings, old, "themes.deleted") { deleteLabel(it) } else say(message("themes.notConfirmed", settings.prefix + old), failed = true)
        call.back()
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

internal fun FlowOrPhrasingContent.item(themes: Themes, number: Long) {
    linked("${themes.of.ref(number)}", themes.items[number]?.webUrl ?: themes.dependencies.workItemAddress?.replace("{id}", "$number"))
}

/** The number of a work item in the monospace, outside the block that is copied (application-theme R12). */
private fun FlowOrPhrasingContent.number(themes: Themes, number: Long) = span(MONO) { item(themes, number) }

/**
 * The forms that rename and delete the theme [name] and its sub-themes (themes R11, R13, R14), in the menu "Edit"
 * (application-theme R13), which says the label of the theme to who does not see its row; they return to the trackers
 * [kept]. [atEnd] in a row of the table, where the menu opens against the end of the line.
 */
private fun FlowContent.editForms(themes: Themes, name: String, kept: List<String>, atEnd: Boolean = false) =
    menu({ +message("themes.column.edit") }, label = message("themes.edit", themes.of.named(themes.prefix + name)), atEnd = atEnd) { themeForms(themes, name, kept) }

/** The two forms of [editForms], which the menu of a label of a subject has too (product R64). */
internal fun FlowContent.themeForms(themes: Themes, name: String, kept: List<String>) {
    val label = themes.prefix + name
    form(action = keeping(kept, "${themes.of.at("/themes")}/rename"), method = FormMethod.post) {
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
    form(action = keeping(kept, "${themes.of.at("/themes")}/delete"), method = FormMethod.post) {
        hiddenInput(name = "theme") { value = name }
        p {
            label {
                checkBoxInput(name = "confirm") {
                    value = "yes"
                    required = true
                }
                +" ${themes.of.said(message("themes.confirmDelete", label))}"
            }
            +" "
            button(type = ButtonType.submit) { +message("themes.delete") }
        }
    }
}

/** The overview of the themes of the trackers [shown], those that the filter keeps of the [names] of the page (product R43); a form returns to those [kept]. */
private fun MAIN.overview(shown: List<Themes>, names: List<String>, kept: List<String>) {
    // What the trackers shown share comes first, and has no other row (product R27, R43).
    val subjects = if (shown.size > 1) subjectsOf(shown.map { it.source }).filter { it.shared } else emptyList()
    val joined = subjects.flatMap { it.labels }.map { it.place to it.label }.toSet()
    val rows = OnePlan(shown).let { all -> subjects.map(all::line) } +
        shown.flatMapIndexed { place, one ->
            themesOverview(one.plan, one.rules, one.empty).filter { place to one.prefix + it.name !in joined }.map { row ->
                // A theme below one that is in a subject has no row above it: its whole name says where it is.
                val alone = joined.any { (at, label) -> at == place && (one.prefix + row.name).startsWith(label + one.rules.separator) }
                (if (alone) row.copy(shortName = row.name, depth = 0) else row).let { ThemeLine(it, listOf(one to it)) }
            }
        }
    val themed = shown.filter { it.settings != null }
    val orphans = themed.flatMap { one -> itemsWithoutTheme(one.plan).map { one to it.id } }
    trackerForm("/themes", names, kept)
    section("card") {
        attributes["aria-label"] = message("figures.label")
        dl("figures") {
            figure(message("themes.figure.themes"), "${rows.size}")
            figure(message("themes.figure.empty"), if (shown.any { it.failure != null }) NO_VALUE else "${shown.sumOf { it.empty.size }}")
            figure(message("themes.figure.orphans"), "${orphans.size}")
        }
    }
    // The order to treat the themes in, by their dependencies (dependencies R37, R38).
    dependencyPanel(themed.mapNotNull { dependencyPanels(it.items.values.toList(), it.dependencies, it.of.profile.deliveryTracker.workItemLink, requestLink = it.of.profile.requestLink, tracker = it.of.name, links = it.links) }, withOrder = true)
    if (rows.isEmpty()) {
        empty(message("themes.none"), id = "themes")
    } else {
        val main = Column<ThemeLine>(
            message("themes.column.theme"), Kind.MAIN,
            // The tree of the themes: a level deeper, a step to the right.
            mark = { line -> if (line.row.depth > 0) style = "padding-left: ${line.row.depth * 1.5}em;" },
        ) { line ->
            val row = line.row
            if (line.subject != null) {
                span(KIND) { a(href = keeping(kept, subjectAddress(line.subject.name))) { +line.subject.name } }
                for (one in line.subject.labels) under { span(MONO) { +"${shown[one.place].of.name} ${one.label}" } }
            } else {
                // The dot of the theme, then its name: the colour alone says nothing (application-theme R22).
                span(line.of.dots?.of(row.name) ?: KIND) { a(href = reportAddress(row.name, line.of.of.name)) { +row.shortName } }
                under { span(MONO) { +"${line.of.prefix}${row.name}" } }
            }
        }
        val edit = Column<ThemeLine>(message("themes.column.edit"), Kind.ACTIONS) { line -> if (line.subject == null && line.of.of.tracker.writes) editForms(line.of, line.row.name, kept, atEnd = true) }
        dataTable(themeColumns(shown, main, edit.takeIf { shown.any { it.of.tracker.writes } }, several = names.isNotEmpty()), rows, name = message("themes.heading"), id = "themes")
    }
    h2 { +message("themes.orphans", "${orphans.size}") }
    if (orphans.isEmpty()) {
        p { +message("themes.orphans.none") }
    } else {
        ul {
            for ((one, orphan) in orphans) {
                li {
                    number(one, orphan)
                    +" ${one.items[orphan]?.title.orEmpty()}"
                    if (one.of.tracker.writes) {
                        +" · "
                        a(href = "${one.of.workItems}/$orphan/edit") { +message("themes.assign") }
                    }
                }
            }
        }
    }
    h2 { +message("themes.empty", "${shown.sumOf { it.empty.size }}") }
    for (one in themed) when {
        // One tracker of several says why it was not read (product R6, R8, R9).
        one.failure != null -> p { +if (one.of.name == null) message("themes.empty.unread") else one.of.unread(one.failure) }
        one.empty.isEmpty() -> p { +one.of.said(message("themes.empty.none")) }
        else -> {
            trackerHeading(one.of.name)
            ul {
                for (name in one.empty) {
                    li {
                        span(MONO) { +"${one.prefix}$name" }
                        if (one.of.tracker.writes) editForms(one, name, kept)
                    }
                }
            }
        }
    }
    for (one in themed) if (one.of.tracker.writes) fold("new-theme", message("themes.new"), message("themes.new.holds"), tracker = one.of.name) {
        form(action = keeping(kept, one.of.at("/themes")), method = FormMethod.post) {
            p {
                label {
                    +"${message("themes.name", one.prefix)} "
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

/** The columns of a table of the themes of the trackers [shown] (themes R4, product R43), between the [main] one and the menu [edit]; [several] when the page names the trackers. */
internal fun themeColumns(shown: List<Themes>, main: Column<ThemeLine>, edit: Column<ThemeLine>?, several: Boolean): List<Column<ThemeLine>> = listOfNotNull(
    main,
    Column<ThemeLine>(message("backlog.column.tracker"), Kind.KEY, 4) { line -> span(MONO) { +line.parts.joinToString(", ") { it.first.of.name.orEmpty() } } }.takeIf { several },
    // Five columns (themes R4): a count stands under the value it explains, and a zero is left out.
    Column(message("themes.column.progress"), Kind.PROGRESS) { line -> if (line.label?.borne != false) progress(line.row.figures) },
    Column(message("themes.column.open"), Kind.NUMBER, 2) { line ->
        val figures = line.row.figures
        +"${figures.open}"
        val parts = listOfNotNull(
            message("themes.open.mustHave", "${figures.mustHave}").takeIf { figures.mustHave > 0 },
            message("themes.open.optional", "${figures.optional}").takeIf { figures.optional > 0 },
        )
        for (part in parts) under { +part }
    },
    Column<ThemeLine>(message("themes.column.states"), Kind.LABELS, 3) { line ->
        for ((one, row) in line.parts) if (row.figures.byState.isNotEmpty() || row.withoutState > 0) {
            // Each tracker has its own words.
            if (line.parts.size > 1) span(MONO) { +"${one.of.name} " }
            states(row.figures, row.withoutState, "themes.withoutState")
        }
    }.takeIf { shown.any { it.rules.workflowStates.isNotEmpty() } },
    edit,
)

/**
 * What a page reports (themes R8, R9): the [report] of a theme of one tracker, or of a subject over several (product R64), [title] naming it in
 * the block to copy and [none] saying that no work item is there. [parts] has the report of each tracker, and [plan] the work items, whose
 * identifiers say their tracker when there are several.
 */
internal class Reported(val title: String, val none: String, val report: ThemeReport, plan: List<PlanItem>, val parts: List<Pair<Themes, ThemeReport>>) {
    val planned: Map<Long, PlanItem> = plan.associateBy { it.id }
    val several = parts.size > 1

    /** The tracker of the work item [id]. */
    fun of(id: Long): Themes = parts[placeOf(id)].first
    fun cached(id: Long): WorkItem? = of(id).items[numberOf(id)]

    /** The part of each tracker in a figure, before its [note]; the note alone for one tracker. */
    fun split(note: String?, value: (ThemeReport) -> String): String? =
        if (!several) note else listOfNotNull(parts.joinToString(" · ") { (one, part) -> "${one.of.name} ${value(part)}" }, note).joinToString("; ")
}

/** A work item of the report, linked to its tracker. */
private fun FlowOrPhrasingContent.item(reported: Reported, id: Long) = item(reported.of(id), numberOf(id))

/** What a line says of an open item after its title (themes R8): its state, its release, its assignees and what it waits for. */
private fun FlowContent.line(reported: Reported, planned: PlanItem) {
    val themes = reported.of(planned.id)
    val cached = reported.cached(planned.id)
    item(reported, planned.id)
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
    val state = if (planned.blocked) message("theme.line.blocked") else planned.workflowState ?: message("theme.line.noState").takeIf { themes.rules.workflowStates.isNotEmpty() }
    state?.let { +" · $it" }
    +" · "
    val release = when {
        planned.release == null -> message("theme.line.noRelease")
        due == null -> message("theme.line.release.noDue", HERE)
        else -> message("theme.line.release", HERE, due)
    }
    naming(release) { releaseName(planned.release.orEmpty(), themes.of) }
    +" · ${planned.assignees.joinToString().ifEmpty { message("report.unassigned") }}"
    val blockers = reported.report.openBlockers[planned.id].orEmpty()
    if (blockers.isEmpty() && planned.blockedElsewhere.isEmpty() && planned.requestBlockers.isEmpty()) return
    +" · ${message("theme.line.blockedBy")} "
    blockers.forEachIndexed { index, blocker ->
        if (index > 0) +", "
        item(reported, blocker)
    }
    if (blockers.isNotEmpty() && planned.blockedElsewhere.isNotEmpty()) +", "
    farItems(planned.blockedElsewhere)
    planned.requestBlockers.forEachIndexed { index, request ->
        if (index > 0 || blockers.isNotEmpty() || planned.blockedElsewhere.isNotEmpty()) +", "
        linked("${themes.dependencies.requestSource} #$request", themes.dependencies.requestAddress?.replace("{id}", "$request"))
    }
}

/** A work item outside the block that is copied: its number, its title, its assignees. */
private fun FlowContent.assigned(themes: Themes, number: Long) {
    number(themes, number)
    +" ${themes.items[number]?.title.orEmpty()} · ${themes.items[number]?.assignees?.joinToString().orEmpty().ifEmpty { message("report.unassigned") }}"
}

/** The open items of a theme by state, then those that have none (themes R8), tracker by tracker for a subject (product R64). */
private fun FlowContent.byState(reported: Reported) {
    h2 { +message("theme.byState") }
    if (reported.report.figures.open == 0) return empty(message("theme.byState.none"))
    for ((themes, report) in reported.parts) if (!reported.several || report.figures.open > 0 && themes.rules.workflowStates.isNotEmpty()) {
        if (reported.several) trackerHeading(themes.of.name)
        p { states(report.figures, report.withoutState.size) }
        if (report.withoutState.isNotEmpty()) ul { for (number in report.withoutState) li { assigned(themes, number) } }
    }
}

/** The report (themes R8, R9; product R64): its figures, what [above] says once they are given, its states, its open work items in the order to handle them, then the closed ones. */
internal fun MAIN.report(reported: Reported, above: FlowContent.() -> Unit = {}) {
    val report = reported.report
    val figures = report.figures
    if (figures.total == 0) {
        empty(reported.none)
        return above()
    }
    section("card") {
        attributes["aria-label"] = message("figures.label")
        fun percent(value: Int) = message("readiness.percent", "$value")
        dl("figures") {
            figure(message("theme.figure.progress"), percent(figures.progress), reported.split(message("theme.figure.closedShare", "${figures.closedPercent}")) { percent(it.figures.progress) })
            figure(message("theme.figure.total"), "${figures.total}", reported.split(message("theme.closed", "${figures.closed}")) { "${it.figures.total}" })
            figure(message("theme.figure.open"), "${figures.open}", reported.split("${message("theme.mustHave", "${figures.mustHave}")} · ${message("theme.optional", figures.optional)}") { "${it.figures.open}" })
            if (report.withoutState.isNotEmpty()) figure(message("theme.figure.withoutState"), "${report.withoutState.size}")
            if (report.blockedCount > 0) figure(message("theme.figure.blocked"), "${report.blockedCount}")
        }
    }
    above()

    if (reported.parts.any { it.first.rules.workflowStates.isNotEmpty() }) byState(reported)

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
            p { +message("theme.copy.title", reported.title, figures.total, "${figures.progress}") }
            ul {
                li { +message("theme.copy.closed", "${figures.closed}", "${figures.closedPercent}") }
                li {
                    // The release of what must be there is that of one profile.
                    val milestone = reported.parts.singleOrNull()?.first?.dependencies?.mustHave?.milestone
                    val mustHave = milestone?.let { message("theme.copy.mustHave.release", "${figures.mustHave}", it) } ?: message("theme.mustHave", "${figures.mustHave}")
                    +message("theme.copy.open", "${figures.open}", mustHave, "${figures.optional}")
                }
                if (report.blockedCount > 0) li { +message("theme.copy.blocked", report.blockedCount) }
                if (report.withoutState.isNotEmpty()) li { +message("theme.copy.withoutState", report.withoutState.size) }
                for ((themes, part) in reported.parts) for (state in part.figures.byState) li {
                    val said = message(if (state.nearFinal) "theme.copy.state.nearFinal" else "themes.state", state.state, "${state.count}")
                    +if (reported.several) themes.of.said(said) else said
                }
            }
            ol { for (id in report.openItems) li { line(reported, reported.planned.getValue(id)) } }
        }
        script { unsafe { +COPY_SCRIPT } }
    }

    h2 { +message("theme.closed.heading", "${figures.closed}") }
    if (figures.closed == 0) return empty(message("report.none"))
    ul { for (id in report.closedItems) li { assigned(reported.of(id), numberOf(id)) } }
}
