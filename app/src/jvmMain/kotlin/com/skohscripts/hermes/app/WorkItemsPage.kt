package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.html.BODY
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.caption
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ThScope

/** The routes of the skeleton (skeleton R11 to R13): the work items of [profile]'s project, read live from [tracker]. */
fun Application.workItemsPage(profile: Profile, tracker: DeliveryTracker, err: (String) -> Unit) {
    val project = profile.deliveryTracker.project
    val projectLine = "$project on ${Url(profile.deliveryTracker.apiUrl).host}"
    routing {
        get("/") {
            call.response.header(HttpHeaders.Location, "/work-items")
            call.respond(HttpStatusCode.SeeOther)
        }
        get("/work-items") {
            // Read on each request: nothing is shared or cached.
            val (items, error) = try {
                tracker.workItems() to null
            } catch (e: TrackerException) {
                null to "The delivery tracker could not be read: ${e.message}."
            }
            if (error != null) err("work items: $error")
            call.respondHtml(if (error == null) HttpStatusCode.OK else HttpStatusCode.BadGateway) {
                lang = "en"
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title("Work items · HERMES")
                }
                body {
                    pagesNav("/work-items")
                    h1 { +"Work items" }
                    p { +projectLine }
                    when {
                        error != null -> p { +error }
                        items.isNullOrEmpty() -> p { +"No work items in $project." }
                        else -> workItemsTable(project, items)
                    }
                }
            }
        }
        // Any other path, or another method: 404.
        route("{...}") {
            handle { call.respond(HttpStatusCode.NotFound) }
        }
    }
}

private fun BODY.workItemsTable(project: String, items: List<WorkItem>) {
    p { +if (items.size == 1) "1 work item" else "${items.size} work items" }
    table {
        caption { +"Work items of $project" }
        thead {
            tr {
                for (column in listOf("#", "Title", "State")) th(ThScope.col) { +column }
            }
        }
        tbody {
            for (item in items) {
                tr {
                    td {
                        // Only a web address becomes a link: a tracker cannot slip a javascript: link into the page.
                        if (item.webUrl.startsWith("https://") || item.webUrl.startsWith("http://")) {
                            a(href = item.webUrl) { +"#${item.number}" }
                        } else {
                            +"#${item.number}"
                        }
                    }
                    td { +item.title }
                    td { +if (item.state == WorkItemState.OPEN) "open" else "closed" }
                }
            }
        }
    }
}
