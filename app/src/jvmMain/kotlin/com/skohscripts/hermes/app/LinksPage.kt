package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.workItemIds
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.li
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.serialization.json.Json

/**
 * The links of a project in the local store (links R1), in the order of the request numbers.
 * shortcut: one JSON text among the project's settings; make it a table when a query must filter links in SQL or
 * when a project passes a few thousand links.
 */
internal class LinkStore(private val store: LocalStore, private val delivery: DeliveryTrackerSettings) {
    private val changing = Mutex()

    /** Throws when the kept text cannot be read: an empty list would let the next change erase the links. */
    fun all(): List<RequestLink> =
        store.setting(delivery.apiUrl, delivery.project, "links")?.let { Json.decodeFromString<List<RequestLink>>(it) }.orEmpty().sortedBy { it.request }

    /** Keeps what [change] makes of the links, one change at a time; `null` keeps them as they are and answers false. */
    suspend fun change(change: (List<RequestLink>) -> List<RequestLink>?): Boolean = changing.withLock {
        withContext(Dispatchers.IO) {
            val changed = change(all()) ?: return@withContext false
            store.saveSetting(delivery.apiUrl, delivery.project, "links", Json.encodeToString(changed))
            true
        }
    }
}

/** The page of the links between requests and work items (links R3 to R6); neither tracker is read or written. */
internal fun Application.linksPage(profile: Profile, store: LocalStore, notice: Notice) {
    val delivery = profile.deliveryTracker
    val links = LinkStore(store, delivery)
    val configured = profile.requestTracker != null

    routing {
        get("/links") {
            val (recorded, cached) = withContext(Dispatchers.IO) {
                (if (configured) links.all() else emptyList()) to store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
            }
            val shown = notice.take()
            call.respondHtml {
                lang = message("language")
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title(message("links.pageTitle"))
                }
                body {
                    pagesNav("/links")
                    h1 { +message("links.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    if (!configured) {
                        p { +message("links.noTracker") }
                        return@body
                    }
                    h2 { +message("links.new") }
                    form(action = "/links", method = FormMethod.post) {
                        p {
                            label {
                                +message("links.request")
                                +" "
                                input(type = InputType.number, name = "request") {
                                    min = "1"
                                    required = true
                                }
                            }
                            +" "
                            workItemsField("")
                            +" "
                            button(type = ButtonType.submit) { +message("links.record") }
                        }
                        p { +message("links.projectHint", delivery.project) }
                    }
                    if (recorded.isEmpty()) p { +message("links.empty") } else linkTable(recorded, cached, delivery.project, profile.dependencies?.requestAddress)
                }
            }
        }
        post("/links") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (!configured) return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val request = form["request"]?.trim()?.toLongOrNull()?.takeIf { it > 0 }
            if (request == null) {
                notice.set(message("links.noRequest"))
            } else {
                val added = links.change { all -> if (all.any { it.request == request }) null else all + RequestLink(request, workItemIds(form["workItems"].orEmpty())) }
                notice.set(message(if (added) "links.recorded" else "links.exists", "$request"))
            }
            call.seeOther("/links")
        }
        post("/links/{request}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()?.takeIf { configured }
            val workItems = workItemIds(call.receiveParameters()["workItems"].orEmpty())
            val changed = links.change { all ->
                if (all.none { it.request == request }) null else all.map { if (it.request == request) it.copy(workItems = workItems) else it }
            }
            if (!changed) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message("links.changed", "$request"))
            call.seeOther("/links")
        }
        post("/links/{request}/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val request = call.parameters["request"]?.toLongOrNull()?.takeIf { configured }
            val confirmed = call.receiveParameters()["confirm"] != null
            // Without the box the list is written back as it is: only the answer says whether the link exists.
            val known = links.change { all -> if (all.none { it.request == request }) null else all.filterNot { confirmed && it.request == request } }
            if (!known) return@post call.respond(HttpStatusCode.NotFound)
            notice.set(message(if (confirmed) "links.deleted" else "links.unconfirmed", "$request"))
            call.seeOther("/links")
        }
    }
}

private fun FlowContent.workItemsField(value: String) = label {
    +message("links.workItems")
    +" "
    input(type = InputType.text, name = "workItems") { if (value.isNotEmpty()) this.value = value }
}

private fun FlowContent.linkTable(links: List<RequestLink>, cached: Map<Long, WorkItem>, project: String, requestAddress: String?) = table {
    caption { +message("links.caption", project) }
    thead {
        tr {
            for (column in listOf("request", "workItems", "edit")) th(ThScope.col) { +message("links.column.$column") }
        }
    }
    tbody {
        for (link in links) {
            tr {
                td { linked("#${link.request}", requestAddress?.replace("{id}", "${link.request}")) }
                td {
                    if (link.workItems.isEmpty()) {
                        +message("links.none")
                    } else {
                        ul {
                            for (number in link.workItems) {
                                li {
                                    val item = cached[number]
                                    linked("#$number", item?.webUrl)
                                    if (item != null) +" ${if (item.state == WorkItemState.OPEN) item.title else message("links.closed", item.title)}"
                                }
                            }
                        }
                    }
                }
                td {
                    details {
                        summary { +message("links.editOne", "${link.request}") }
                        form(action = "/links/${link.request}", method = FormMethod.post) {
                            p {
                                workItemsField(link.workItems.joinToString(", "))
                                +" "
                                button(type = ButtonType.submit) { +message("edit.save") }
                            }
                        }
                        form(action = "/links/${link.request}/delete", method = FormMethod.post) {
                            p {
                                label {
                                    input(type = InputType.checkBox, name = "confirm") { required = true }
                                    +" ${message("links.confirm", "${link.request}")}"
                                }
                                +" "
                                button(type = ButtonType.submit) { +message("links.delete") }
                            }
                        }
                    }
                }
            }
        }
    }
}
