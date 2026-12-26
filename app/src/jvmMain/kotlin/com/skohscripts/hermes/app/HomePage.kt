package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.ul

internal const val DOCUMENTATION = "https://skohscripts.github.io/hermes/"

/**
 * The home page (skeleton R11): one tile per page that the navigation shows to the viewer, under its heading. It
 * is the page shown after an unlock, so it says what the unlock left to say (encryption R10); while the delivery tracker has
 * [noToken], it says so to whoever can give one (skeleton R8). It proposes the entry of the applications [menu] (desktop R5).
 */
internal fun Application.homePage(notice: Notice? = null, noToken: Boolean = false, menu: MenuOffer? = null) {
    routing {
        get("/") {
            val viewer = call.viewer
            val shown = notice?.take()
            val proposed = menu?.proposed(call)
            call.respondHtml {
                pageHead(message("home.pageTitle"))
                page("/", viewer) {
                    h1 { +message("home.heading") }
                    lastNotice(shown)
                    proposed?.let { menuProposal(it) }
                    if (noToken && (viewer == null || Permission.OWN_SETTINGS in viewer.permissions)) {
                        p {
                            +message("home.noToken")
                            +" "
                            a(href = "/settings") { +message("nav.settings") }
                        }
                    }
                    p { +message("home.intro") }
                    // The tiles stand under the headings of the navigation, the home page itself aside.
                    for (heading in headingsFor(viewer).drop(1)) {
                        section("tile-group") {
                            h2 { +message(heading.key) }
                            div("tiles") {
                                for ((address, key) in heading.pages) {
                                    val needed = permissionFor(HttpMethod.Get, address)?.takeIf { viewer != null && it !in viewer.permissions }
                                    section("card") {
                                        h3 { if (needed == null) a(href = address) { +message(key) } else +message(key) }
                                        p { +message("home.${key.removePrefix("nav.")}.what") }
                                        if (needed == null) {
                                            ul { for (action in message("home.${key.removePrefix("nav.")}.do").split(';')) li { +action.trim() } }
                                        } else {
                                            p { +message("nav.needs", message("permission.${needed.key}")) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    p { a(href = DOCUMENTATION) { +message("home.documentation") } }
                }
            }
        }
    }
}
