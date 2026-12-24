package com.skohscripts.hermes.app

import kotlinx.html.span
import kotlinx.html.FlowOrPhrasingContent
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
