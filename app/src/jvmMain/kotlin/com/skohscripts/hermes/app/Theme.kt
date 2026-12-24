package com.skohscripts.hermes.app

import kotlinx.html.DETAILS
import kotlinx.html.DIV
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.P
import kotlinx.html.dd
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dt
import kotlinx.html.h1
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.summary
import io.ktor.server.application.Application
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.routing
import kotlinx.html.HTML
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.meta
import kotlinx.html.script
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

/** The class of a text button of the suite theme: "Refresh" beside the title of a page (application-theme R10). */
internal const val TEXT_BUTTON = "button-text"

/**
 * The title of a page (application-theme R10): its [heading], the [line] under it in the secondary colour, and
 * beside them the buttons of [actions], which go under the title when the width lacks.
 */
internal fun FlowContent.pageTitle(heading: String, line: P.() -> Unit, actions: (DIV.() -> Unit)? = null) = div("title-row") {
    div {
        h1 { +heading }
        p(SECONDARY) { line() }
    }
    if (actions != null) div("actions") { actions() }
}

/** A figure of a card of figures (application-theme R11): [value] in the monospace over its [name], with its [note]. */
internal fun DL.figure(name: String, value: String, note: String? = null) {
    val figures = this
    div {
        figures.dt { +name }
        figures.dd {
            span("figure") { +value }
            if (note != null) span(SECONDARY) { +note }
        }
    }
}

/**
 * A folded panel of the suite theme (application-theme R11): its [title], the line that says what it [holds],
 * then its [content], closed when the page opens.
 */
internal fun FlowContent.fold(title: String, holds: String, content: DETAILS.() -> Unit) = details("fold") {
    summary {
        +title
        +" "
        span(SECONDARY) { +holds }
    }
    content()
}

/** Serves the theme: the suite's files of the `wip` pin and the application's stylesheet and script (application-theme R1). */
internal fun Application.themeAssets() {
    routing { staticResources(ASSETS, "assets", index = null) }
}

/** The head of every page of the application (application-theme R3): its language, its [title] and the theme. */
internal fun HTML.pageHead(title: String) {
    lang = message("language")
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        title(title)
        for (sheet in STYLESHEETS) link(rel = "stylesheet", href = "$ASSETS/$sheet")
        script(src = "$ASSETS/app.js") { defer = true }
    }
}

/** [text] in a chip of the suite theme (application-theme R8): [tone] is "done", "error" or "watch", and nothing for a plain chip. */
internal fun FlowOrPhrasingContent.chip(text: String, tone: String? = null) = span(if (tone == null) "chip" else "chip chip-$tone") { +text }
