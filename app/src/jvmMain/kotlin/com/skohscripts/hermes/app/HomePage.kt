package com.skohscripts.hermes.app

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.ul

internal const val DOCUMENTATION = "https://skohscripts.github.io/hermes/"

/** The most features that a tile names (feature-guide R5). */
private const val TILE_FEATURES = 4

/**
 * The home page (skeleton R11): the cards of what waits [today] (R35), then, folded, one tile per page that the navigation shows
 * to the viewer, under its heading, with what
 * can be done there as the installation stands [here] (feature-guide R5). It is the page shown after an unlock, so it says
 * what the unlock left to say (encryption R10), and what fills the pages while nothing does (skeleton R8, feature-guide R8).
 * It proposes the entry of the applications [menu] (desktop R5) and the guided [tour] (feature-guide R10) or, without one, a
 * [tips] card (R16); both wait while a failure is told (feature-guide R15).
 */
internal fun Application.homePage(here: suspend (ApplicationCall) -> Here, notice: Notice? = null, menu: MenuOffer? = null, tour: Tour? = null, tips: Tips? = null, today: Today? = null, other: () -> String? = { null }) {
    routing {
        get("/") {
            val viewer = call.viewer
            val installation = here(call)
            val shown = notice?.take()
            val proposed = menu?.proposed(call)
            // Taken before the page does (storage R29): the tour waits while a failure is told.
            val unread = viewer?.takeIf { it.mayRefresh }?.unread?.invoke()
            val quiet = unread == null && shown?.failed != true
            val walk = tour?.onHome(call, installation).takeIf { quiet }
            // One card at most (feature-guide R15): a tip stands neither beside the tour nor beside the proposal of the menu entry.
            val tip = tips?.takeIf { quiet && walk == null && proposed == null && !installation.noToken }?.card(call)
            val (cards, bearsNoState) = today?.cards(call) ?: (emptyList<TodayCard>() to null)
            // One thing asked at a time (skeleton R37): the sentence, which stays until it is dealt with, gives way to a tip, which is answered once.
            val asksForLabels = bearsNoState?.takeIf { quiet && walk == null && proposed == null && tip == null && !installation.noToken && !installation.neverRead && changesTheProfile(viewer) }
            val since = call.request.queryParameters["since"].takeIf { it == "friday" || it == "week" }.orEmpty()
            val moved = today?.moved(viewer, since)
            val read = if (today == null || !viewer.mayRead("/work-items")) emptyList() else today.trackers.map { Triple(it, today.refreshedAt(it), today.reading(it)) }
            val old = if (read.isEmpty()) emptyList() else today!!.oldReadings()
            call.respondHtml {
                pageHead(message("home.pageTitle"))
                page("/", viewer) {
                    lastNotice(unread, viewer)
                    pageTitle(message("home.heading"), line = if (read.isEmpty()) null else ({ projectLines(read, { it.first }) { refreshed(it.second, it.third) } })) {
                        if (viewer?.shared != true) a(href = FEATURES_PAGE) { +message("features.all") }
                    }
                    oldReadingsLine(old)
                    lastNotice(shown)
                    // It names a profile file: for the machine itself, never a shared view (desktop R16).
                    if (viewer?.shared != true && !fromAnotherMachine(call)) lastNotice(other()?.let { Said(it, failed = false) })
                    // Why one comes back stands before what HERMES offers or asks (R35).
                    moved?.let { movedCard(it, since) }
                    proposed?.let { menuProposal(it) }
                    walk?.let { tourOffer(it) }
                    tip?.let { tipCard(it) }
                    whatFillsThePages(installation, viewer)
                    if (installation.noToken || installation.neverRead) demoButton(installation, viewer, "/")
                    asksForLabels?.let { (said, of) ->
                        p {
                            +"$said "
                            a(href = of.labelsPage) { +message("labels.link") }
                        }
                    }
                    cards.forEach { todayCard(it) }
                    fold("pages", message("home.pages"), message("home.intro"), open = cards.isEmpty()) {
                        // The tiles stand under the headings of the navigation, the home page itself aside.
                        for (heading in headingsFor(viewer).drop(1)) tiles(heading, installation, viewer)
                    }
                    p { a(href = DOCUMENTATION) { +message("home.documentation") } }
                }
            }
        }
    }
}

/** The tiles of the pages of a [heading] of the navigation (skeleton R11). */
private fun FlowContent.tiles(heading: Heading, here: Here, viewer: Viewer?) = section("tile-group") {
    h2 { +message(heading.key) }
    div("tiles") {
        for ((address, key) in heading.pages) {
            section("card") {
                h3 { if (viewer.mayRead(address)) a(href = address) { +message(key) } else +message(key) }
                p { +message("home.${key.removePrefix("nav.")}.what") }
                whatCanBeDone(address, here, viewer)
            }
        }
    }
}

/** What the [viewer] can do on the page at [address] (feature-guide R5): the first features that are available, or why there is none. */
private fun FlowContent.whatCanBeDone(address: String, here: Here, viewer: Viewer?) {
    val shared = viewer?.shared == true
    val features = FEATURES.filter { it.heading == address && (!shared || it.shared) }
    val available = features.filter { here.refuses(it, viewer) == null }
    if (available.isEmpty()) {
        p { because(here.refuses(features.first(), viewer)!!) }
        return
    }
    // A shared view does not open the table, which would name the rest.
    val named = if (shared) available else available.take(TILE_FEATURES)
    ul {
        for (feature in named) li { +feature.name }
        if (named.size < available.size) li { a(href = "$FEATURES_PAGE#${headingAnchor(address)}") { +message("home.more", available.size - named.size) } }
    }
}
