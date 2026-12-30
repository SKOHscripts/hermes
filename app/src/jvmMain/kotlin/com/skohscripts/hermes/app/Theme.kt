package com.skohscripts.hermes.app

import kotlinx.html.footer
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.reports.PRINT_COLOURS
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.routing
import kotlinx.html.ButtonType
import kotlinx.html.DETAILS
import kotlinx.html.DIV
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.MAIN
import kotlinx.html.P
import kotlinx.html.SPAN
import kotlinx.html.SUMMARY
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.br
import kotlinx.html.button
import kotlinx.html.classes
import kotlinx.html.dd
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dt
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h3
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.title

/** Where the theme is served (application-theme R1). */
internal const val ASSETS = "/assets"

/** The stylesheets of a page, in the order it loads them (application-theme R3): the suite's tokens and components, then the application's own. */
internal val STYLESHEETS = listOf("tokens.css", "theme.css", "app.css")

/** The class of the main button of a page, a component of the suite theme; a page has one at most (application-theme R9). */
internal const val MAIN_BUTTON = "button-primary"

/** The class of a line in the secondary colour, a component of the suite theme: the project line under a title (application-theme R5). */
internal const val SECONDARY = "muted"

/** The classes of the suite theme that give a link the look of a neutral button: a download beside a title (application-theme R10). */
internal const val LINK_BUTTON = "button button-secondary"

/** The class of the monospace of the suite theme: a number, a day, a version (application-theme R12). */
internal const val MONO = "mono"

/** What a figure shows when it has no value. */
internal const val NO_VALUE = "–"

/** The class of a text button of the suite theme: "Refresh" beside the title of a page (application-theme R10). */
internal const val TEXT_BUTTON = "button-text"

/**
 * A colour of what leaves the application, a copy for a mail or a PDF (application-theme R14): the light value of the
 * [token] of the suite theme, read from the tokens of the `wip` pin.
 */
internal fun lightColour(token: String): String = PRINT_COLOURS.getValue(token)

/**
 * The title of a page (application-theme R10): its [heading], the [line] under it in the secondary colour, and
 * beside them the buttons of [actions], which go under the title when the width lacks. [mark] is the class of the
 * dot of a theme, on the title of its report (R22). A page whose blocks have a line each has none here (product R4).
 */
internal fun FlowContent.pageTitle(heading: String, line: (P.() -> Unit)?, mark: String? = null, actions: (DIV.() -> Unit)? = null) = div("title-row") {
    div {
        h1(mark) { +heading }
        if (line != null) p(SECONDARY) { line() }
    }
    if (actions != null) div("actions") { actions() }
}

/**
 * A figure of a card of figures (application-theme R11): [value] in the monospace over its [name], with its [note],
 * which is a chip of that [tone] when the note calls for attention (application-theme R8). With [href], the name
 * is the link to what the figure counts.
 */
internal fun DL.figure(name: String, value: String, note: String? = null, tone: String? = null, href: String? = null) {
    val figures = this
    div {
        figures.dt { if (href == null) +name else a(href = href) { +name } }
        figures.dd {
            // A day is never cut in two: the stylesheet gives it the room (application-theme R11).
            span(if (DAY.matchEntire(value) != null) "figure figure-day" else if (recedes(value)) "figure $ZERO" else "figure") { +value }
            if (note != null) if (tone != null) chip(note, tone) else span(SECONDARY) { +note }
        }
    }
}

/** The state of a row as a chip (backlog R4, R15): green says closed, and the word is always there. */
internal fun FlowOrPhrasingContent.stateChip(open: Boolean) = if (open) chip(message("state.open")) else chip(message("state.closed"), "done")

/** The class of a value that says nothing, which the stylesheet writes in the secondary colour (application-theme R21). */
internal const val ZERO = "zero"

private val NOTHING = Regex("0(?:[.,]0+)?(?:[ \u00A0\u202F]?%)?")

/**
 * Whether [text] says nothing (application-theme R21): a zero, a share of zero, a dash for no value, "=" for no
 * change, or the word of the catalogue for what is not known ("n/a").
 */
internal fun recedes(text: String): Boolean = text.trim().let { it == NO_VALUE || it == "-" || it == "=" || it == message("report.unknown") || NOTHING.matches(it) }

/** The class of a line under the first line of a cell (application-theme R20). */
internal const val SUB = "sub"

/** A line under what a cell says, in the role of what explains (application-theme R20): a last comment, a description, what is missing. */
internal fun FlowOrPhrasingContent.under(text: SPAN.() -> Unit) {
    br
    span(SUB) { text() }
}

/** A note (application-theme R20): what figures rest on, how a list is built, what a form does; smaller, in the secondary colour. */
internal fun FlowContent.note(text: P.() -> Unit) = p("note") { text() }

/** The name of the [tracker] that the block under it is about (product R43); nothing in a product of one. */
internal fun FlowContent.trackerHeading(tracker: String?) {
    if (tracker != null) h3 { span(MONO) { +tracker } }
}

/** The name of the [tracker] that a heading is about, at its end (product R43); nothing in a product of one. */
internal fun FlowOrPhrasingContent.ofTracker(tracker: String?) {
    if (tracker == null) return
    +" · "
    span(MONO) { +tracker }
}

/** The project line of each tracker that a page shows, after its name in a product of several (product R43); [more] ends the line of each. */
internal fun <T> P.projectLines(shown: List<T>, of: (T) -> Reached, more: P.(T) -> Unit = {}) = shown.forEachIndexed { index, one ->
    val delivery = of(one).profile.deliveryTracker
    if (index > 0) br
    of(one).name?.let {
        span(MONO) { +it }
        +" "
    }
    +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host)
    more(one)
}

/** The trackers of a count that were read long before the others, under the title of its page (product R10); nothing when none was. */
internal fun FlowContent.oldReadingsLine(said: List<String>) {
    if (said.isNotEmpty()) p(SECONDARY) { +said.joinToString(" · ") }
}

/** The line that names what the profile keeps out of a page (product R48); nothing when it keeps nothing out. */
internal fun FlowContent.notInThisPage(names: List<String>) {
    if (names.isNotEmpty()) p(SECONDARY) { +message("product.notHere", names.joinToString(", ")) }
}

/**
 * The filter "Tracker" of a form (product R43): a menu of a box for each of the [names] of its page, ticked when the filter has it among those [kept], or keeps them all, which leaves out those that
 * are [aside] until somebody picks them (R48); nothing for a page of one tracker.
 */
internal fun FlowContent.trackerFilter(names: List<String>, kept: List<String>, aside: List<String> = emptyList()) {
    if (names.size < 2) return
    val ticked = kept.ifEmpty { names - aside.toSet() }
    menu({ +message("filter.active", message("filter.tracker"), if (ticked.size == names.size) message("filter.all") else ticked.joinToString(", ")) }) {
        for (name in names) label {
            input(type = InputType.checkBox, name = "tracker") {
                value = name
                checked = name in ticked
            }
            +" "
            span(MONO) { +name }
        }
    }
}

/** The filter "Tracker" as the only one of its form, which asks the page again at [path] with what its address said besides, [hidden] (product R43); nothing for a page of one tracker. */
internal fun FlowContent.trackerForm(path: String, names: List<String>, kept: List<String>, hidden: List<Pair<String, String>> = emptyList()) {
    if (names.size > 1) form(action = path, method = FormMethod.get) {
        classes = setOf("filters")
        for ((name, asked) in hidden) input(type = InputType.hidden, name = name) { value = asked }
        trackerFilter(names, kept)
        button(type = ButtonType.submit) { +message("filter.submit") }
    }
}

/**
 * The sentence of an empty list or section (application-theme R20): it is not a value, and is in the secondary colour. It
 * takes the [id] of the list whose place it holds, so that an address still leads there (feature-guide R2).
 */
internal fun FlowContent.empty(text: String, id: String? = null) = p("empty") {
    id?.let { this.id = it }
    +text
}

/** The class of what qualifies the name of a field, "(required)" (application-theme R20). */
internal const val QUALIFIER = "qualifier"

private val DAY = Regex("""\d{4}-\d{2}-\d{2}""")

/** [text] with the day it starts with in the monospace and its other days on one line each (application-theme R12): "2026-04-15 (in 28 days)". */
internal fun FlowOrPhrasingContent.dated(text: String) {
    var from = 0
    for (day in DAY.findAll(text)) {
        +text.substring(from, day.range.first)
        span(if (day.range.first == 0) MONO else "day") { +day.value }
        from = day.range.last + 1
    }
    +text.substring(from)
}

/**
 * A folded panel of the suite theme (application-theme R11): its [title], which ends with the name of the [tracker] that
 * it is about in a product of several (product R43), the line that says what it [holds], then its [content], closed
 * when the page opens. [id] is its place, where the table of the features leads (feature-guide R2, R6).
 */
internal fun FlowContent.fold(id: String, title: String, holds: String, open: Boolean = false, tracker: String? = null, content: DETAILS.() -> Unit) = details("fold") {
    this.id = if (tracker == null) id else "$id-$tracker"
    this.open = open
    summary {
        +title
        ofTracker(tracker)
        +" "
        span(SECONDARY) { +holds }
    }
    content()
}

/** The name that the menus of a page share (application-theme R13): a browser keeps one of them open at a time. */
private const val MENU = "menu"

/**
 * A menu without script (application-theme R13): its [name] opens [content] over what follows, under the name, or
 * against the end of the line with [atEnd]. [label] names it for who does not see what is around it.
 */
internal fun FlowContent.menu(name: SUMMARY.() -> Unit, label: String? = null, atEnd: Boolean = false, content: DIV.() -> Unit) =
    details(if (atEnd) "menu menu-end" else "menu") {
        attributes["name"] = MENU
        summary {
            if (label != null) attributes["aria-label"] = label
            name()
        }
        div { content() }
    }

/** Serves the theme: the suite's files of the `wip` pin and the application's stylesheet and script (application-theme R1). */
internal fun Application.themeAssets() {
    routing { staticResources(ASSETS, "assets", index = null) }
}

/** The head of every page of the application (application-theme R3): its language, its [title] and the theme. */
internal fun HTML.pageHead(title: String, reload: Int? = null) {
    lang = message("language")
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        // A page that shows a state as it moves asks the browser for itself again, without script (dependencies R42).
        reload?.let { meta(content = "$it") { httpEquiv = "refresh" } }
        title(title)
        for (sheet in STYLESHEETS) link(rel = "stylesheet", href = "$ASSETS/$sheet")
        script(src = "$ASSETS/app.js") { defer = true }
    }
}

/**
 * [text] in a chip of the suite theme (application-theme R8): [tone] is "done", "error", "watch" for what is to watch,
 * "short" for a measure that falls short or a note, and nothing for a plain chip.
 */
/** The identifier of the content of a page, which the link "Skip to the content" names (application-theme R26). */
internal const val CONTENT = "content"

/**
 * The body of a page of the navigation (application-theme R26): the header as [viewer] sees it from [current], then
 * the [content] in the one `main` of the page; [classes] are those of the body, [WIDE] for a wide page. Whoever may
 * refresh has there, once, what HERMES could not read by itself (storage R29), but on a page that [reloads]: it goes in seconds.
 * So stands the restart that waits (settings R4), unless the page [says it][saysRestart] with what it saved.
 * With [top], the page says there what its forms did, and a browser shows it from there after one (application-theme R6).
 */
internal fun HTML.page(current: String, viewer: Viewer?, classes: String? = null, reloads: Boolean = false, top: Boolean = false, saysRestart: Boolean = false, content: MAIN.() -> Unit) = body(classes) {
    pagesNav(current, viewer)
    main {
        id = CONTENT
        // Before any child: the tag is sent with the first one.
        if (top) attributes["data-top"] = "true"
        if (viewer?.mayRefresh == true && !reloads) lastNotice(viewer.unread(), viewer)
        if (viewer != null && !saysRestart && !reloads && viewer.restartWaits()) restartForm(message("restart.elsewhere"))
        viewer?.tour?.let { tourStep(it, viewer) }
        content()
    }
    versionFoot()
}

/** The button that restarts HERMES (desktop R13), then what it is for, [said] on the same line. */
internal fun FlowContent.restartForm(said: String) = form(action = "/restart", method = FormMethod.post, classes = "actions") {
    button(type = ButtonType.submit) { +message("restart.submit") }
    span { +said }
}

/** The body of a page without a header (application-theme R26): its [content] in `main`, and no link to skip to it. */
internal fun HTML.bare(content: MAIN.() -> Unit) = body {
    main { content() }
    versionFoot()
}

/** Where every version of HERMES is published. */
internal const val RELEASES = "https://github.com/SKOHscripts/hermes/releases"

/** The foot of every page (skeleton R28): the version that runs, and the way to all of them. It names neither a profile nor a folder: a shared view reads it too. */
private fun FlowContent.versionFoot() = footer("note") {
    +"HERMES "
    span(MONO) { +HermesBuild.VERSION }
    +" · "
    a(href = RELEASES) { +message("foot.releases") }
}

/** Whom a page is for when it does not say it: somebody who may do nothing. */
private val NOBODY = Viewer(null, emptySet(), open = false)

/**
 * The notice of the last action (application-theme R27): a status when the action did what was asked; an alert that
 * starts with the chip "failed" when it failed, wholly or for some of what was asked. What to do about it follows, a
 * line each, with a link to the place that does it when the [viewer] may go there (providers R46). Nothing without a
 * notice.
 */
internal fun FlowContent.lastNotice(said: Said?, viewer: Viewer? = NOBODY) {
    if (said == null) return
    p {
        role = if (said.failed) "alert" else "status"
        if (said.failed) {
            chip(message("notice.failed"), "error")
            +" "
        }
        +said.text
        for (advice in said.advice) {
            br
            +advice.text
            val place = advice.place ?: continue
            if (advice.right == null || viewer == null || advice.right in viewer.permissions) {
                +" "
                a(href = place) { +(advice.link ?: message(if (advice.right == null) "home.documentation" else "nav.settings")) }
            }
        }
    }
}

internal fun FlowOrPhrasingContent.chip(text: String, tone: String? = null) = span(if (tone == null) "chip" else "chip chip-$tone") { +text }
