package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.linkRow
import com.skohscripts.hermes.core.priorities.COMMENT_KEY
import com.skohscripts.hermes.core.priorities.ImportReport
import com.skohscripts.hermes.core.priorities.WorkbookTexts
import com.skohscripts.hermes.core.priorities.importSheet
import com.skohscripts.hermes.core.priorities.workbookRows
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.reports.readWorkbook
import com.skohscripts.hermes.reports.writeWorkbook
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormEncType
import kotlinx.html.FormMethod
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.fileInput
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlinx.html.id

internal const val IMPORTED_AT = "linksImportedAt"
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/**
 * The words of the workbook and of the CSV file of the links (collaborative-priorities R9, exports-and-sharing R2), as the
 * catalogue holds them: an import reads them back, so the typography of a page does not reach them (application-theme R25).
 */
internal fun workbookTexts() = WorkbookTexts(
    label = { catalogueText("workbook.label.$it") },
    priority = { catalogueText("workbook.label.priority", it) },
    comment = { catalogueText("workbook.label.comment", it) },
    subRequest = { request, parent -> catalogueText("workbook.subRequest", "$request", "$parent") },
    open = catalogueText("workbook.open"),
    closed = catalogueText("workbook.closed"),
)

/**
 * The workbook of the priorities (collaborative-priorities R9, R13, R15): the export of the links, the import of a
 * file, followed by a sync of [sync], and the report of the last import, which waits in memory for its one display.
 */
internal fun Application.workbookPages(profile: Profile, store: LocalStore, notice: Notice, sync: LinkSync, now: () -> Instant = Instant::now) {
    val links = sync.links
    val delivery = profile.deliveryTracker
    val requests = profile.requestTracker ?: return
    val stakeholders = profile.stakeholders
    val report = AtomicReference<Pair<ImportReport, SyncEnd?>?>()
    val texts = workbookTexts()

    routing {
        get("/links/export.xlsx") {
            val bytes = withContext(Dispatchers.IO) {
                val cached = store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
                val closed = cached.values.filter { it.state == WorkItemState.CLOSED }.map { it.number }.toSet()
                val rows = dashboardRows(links.all().map { linkRow(it, closed, stakeholders) }, call.request.queryParameters.linkQuery().filters)
                val sheet = workbookRows(rows, stakeholders, requests.followedFields, delivery.project, cached, profile.dependencies?.requestAddress, texts)
                // The subject and the comments are the long texts.
                writeWorkbook("prioritisation", sheet, sheet[0].indices.filter { sheet[0][it].text == "subject" || sheet[0][it].text.startsWith(COMMENT_KEY) }.toSet())
            }
            call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "priorities.xlsx").toString())
            call.respondBytes(bytes, ContentType.parse(XLSX))
        }
        post("/links/import") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            var file: ByteArray? = null
            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem && part.name == "workbook") file = part.provider().toByteArray()
                part.dispose()
            }
            val sheet = file?.let { bytes -> withContext(Dispatchers.IO) { runCatching { readWorkbook(bytes) }.getOrNull() } }
            if (sheet == null) {
                notice.set(message("workbook.unreadable"), failed = true)
                return@post call.seeOther("/links")
            }
            var done = ImportReport()
            links.change { all ->
                val (merged, result) = importSheet(all, sheet, stakeholders)
                done = result
                merged.takeUnless { result.refused }
            }
            if (!done.refused) withContext(Dispatchers.IO) { store.saveSetting(delivery.apiUrl, delivery.project, IMPORTED_AT, now().toString()) }
            // The steering blocks say the priorities: a sync rewrites those the import changed (collaborative-priorities R15).
            val synced = when {
                done.refused -> null
                done.updated == 0 -> SyncEnd(message("workbook.report.noSync.nothing"), held = false)
                done.created.isNotEmpty() -> SyncEnd(message("workbook.report.noSync.created"), held = false)
                call.viewer?.let { Permission.PROJECT_MANAGE in it.permissions } == false -> SyncEnd(message("workbook.report.noSync.role", message("permission.${Permission.PROJECT_MANAGE.key}")), held = false)
                else -> sync.requests?.let { sync.run(it) } ?: SyncEnd(message("workbook.report.noSync.noKey"), held = false)
            }
            report.set(done to synced)
            call.seeOther("/links/import")
        }
        get("/links/import") {
            val (done, synced) = report.getAndSet(null) ?: return@get call.seeOther("/links")
            call.respondHtml {
                pageHead(message("workbook.report.pageTitle"))
                page("/links", call.viewer) {
                    h1 { +message("workbook.report.heading") }
                    p { +message("workbook.report.counts", done.updated, done.created.size, done.divergences.size, done.errors.size) }
                    synced?.let { end ->
                        p {
                            +end.text
                            // What the sync of the import would write waits on its page (dry-run R7, R9).
                            if (end.held && call.viewer.mayRead(HELD_PAGE)) {
                                +" "
                                a(href = HELD_PAGE) { +message("held.list") }
                            }
                        }
                    }
                    if (done.created.isNotEmpty()) {
                        h2 { +message("workbook.report.created") }
                        p { +message("workbook.report.created.hint", done.created.joinToString(", ") { "#$it" }) }
                    }
                    if (done.undeclared.isNotEmpty()) {
                        h2 { +message("workbook.report.undeclared") }
                        p { +message("workbook.report.undeclared.hint", done.undeclared.joinToString(", ")) }
                    }
                    if (done.divergences.isNotEmpty()) {
                        h2 { +message("workbook.report.divergences") }
                        cardTable(message("workbook.report.divergences.caption")) {
                            thead {
                                tr { for (column in listOf("request", "value", "old", "new")) th(ThScope.col) { +message("workbook.report.column.$column") } }
                            }
                            tbody {
                                for (divergence in done.divergences) {
                                    tr {
                                        td { +"#${divergence.request}" }
                                        td { +(divergence.stakeholder?.let { message("workbook.report.${divergence.field}", it) } ?: message("workbook.report.arbitration")) }
                                        td { +(divergence.old ?: "–") }
                                        td { +divergence.new }
                                    }
                                }
                            }
                        }
                    }
                    if (done.errors.isNotEmpty()) {
                        h2 { +message("workbook.report.errors") }
                        ul { for (error in done.errors) li { +message("workbook.report.error.${error.kind}", "${error.row}") } }
                    }
                    p { a(href = "/links") { +message("workbook.report.back") } }
                }
            }
        }
    }
}

/**
 * The section of the links page on the workbook (collaborative-priorities R14): the export of the view of [query],
 * the import form, and when the last import was, as the store of [profile]'s project says.
 */
internal fun FlowContent.workbookSection(profile: Profile, importedAt: String?, query: String, now: Instant) = details("fold") {
    id = "workbook"
    // The last import is said on the closed panel: it is what tells to import again.
    summary {
        +message("workbook.heading")
        +" "
        if (importedAt == null) {
            span(SECONDARY) { +message("workbook.never") }
        } else {
            val imported = Instant.parse(importedAt)
            val days = Duration.between(imported, now).toDays().toInt()
            span(SECONDARY) { +message("workbook.last", localTime(imported), days) }
            if (days >= (profile.priorities?.reimportAfterDays ?: 5)) {
                +" "
                chip(message("workbook.again"), "watch")
            }
        }
    }
    p { a(href = "/links/export.xlsx" + if (query.isEmpty()) "" else "?$query") { +message("workbook.export") } }
    form(action = "/links/import", method = FormMethod.post, encType = FormEncType.multipartFormData) {
        p {
            label {
                +message("workbook.file")
                +" "
                fileInput(name = "workbook") {
                    accept = ".xlsx"
                    required = true
                }
            }
            +" "
            button(type = ButtonType.submit) { +message("workbook.import") }
        }
    }
}

/** When the last workbook of [profile]'s project was imported, `null` for never (collaborative-priorities R13). */
internal fun LocalStore.importedAt(profile: Profile): String? = setting(profile.deliveryTracker.apiUrl, profile.deliveryTracker.project, IMPORTED_AT)
