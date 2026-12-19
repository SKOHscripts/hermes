package com.skohscripts.hermes.app

import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.li
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.title
import kotlinx.html.ul

internal const val DOCUMENTATION = "https://skohscripts.github.io/hermes/"

/** The home page (skeleton R11): one tile per page that the navigation shows to the viewer. */
internal fun Application.homePage() {
    routing {
        get("/") {
            val viewer = call.viewer
            call.respondHtml {
                lang = message("language")
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title(message("home.pageTitle"))
                }
                body {
                    pagesNav("/", viewer)
                    h1 { +message("home.heading") }
                    p { +message("home.intro") }
                    for ((address, key) in pagesFor(viewer).drop(1)) {
                        val needed = permissionFor(HttpMethod.Get, address)?.takeIf { viewer != null && it !in viewer.permissions }
                        section {
                            h2 { if (needed == null) a(href = address) { +message(key) } else +message(key) }
                            p { +message("home.${key.removePrefix("nav.")}.what") }
                            if (needed == null) {
                                ul { for (action in message("home.${key.removePrefix("nav.")}.do").split(';')) li { +action.trim() } }
                            } else {
                                p { +message("nav.needs", message("permission.${needed.key}")) }
                            }
                        }
                    }
                    p { a(href = DOCUMENTATION) { +message("home.documentation") } }
                }
            }
        }
    }
}
