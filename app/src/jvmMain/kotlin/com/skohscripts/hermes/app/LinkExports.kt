package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.csv
import com.skohscripts.hermes.core.links.LinkFilters
import com.skohscripts.hermes.core.links.LinkRow
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.filterRecall
import com.skohscripts.hermes.core.links.groupRows
import com.skohscripts.hermes.core.links.linkCsvRows
import com.skohscripts.hermes.core.links.linkRow
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.priorities.weightedMean
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.reports.PDF_FONT
import com.skohscripts.hermes.reports.pdf
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.FlowContent
import kotlinx.html.TR
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.html
import kotlinx.html.lang
import kotlinx.html.li
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe
import java.time.Instant

/**
 * What an export prints (exports-and-sharing R1): the [rows] of the view of [query] in the order of the dashboard,
 * the [cached] work items by number, and the profile's [stakeholders], [followed] fields and [requestAddress].
 */
internal class ExportView(
    val query: LinkQuery,
    val rows: List<LinkRow>,
    val cached: Map<Long, WorkItem>,
    val stakeholders: List<Stakeholder>,
    val followed: List<String>,
    val requestAddress: String?,
)

/** The exports of the links (exports-and-sharing R1): the CSV file, the table to copy and the PDF report of a view. */
internal fun Application.linkExports(profile: Profile, store: LocalStore, links: LinkStore, now: () -> Instant = Instant::now) {
    val delivery = profile.deliveryTracker
    val requests = profile.requestTracker ?: return

    suspend fun view(call: ApplicationCall): ExportView = withContext(Dispatchers.IO) {
        val cached = store.workItems(delivery.apiUrl, delivery.project).associateBy { it.number }
        val closed = cached.values.filter { it.state == WorkItemState.CLOSED }.map { it.number }.toSet()
        val query = call.request.queryParameters.linkQuery()
        val rows = dashboardRows(links.all().map { linkRow(it, closed, profile.stakeholders) }, query.filters)
        ExportView(query, rows, cached, profile.stakeholders, requests.followedFields, profile.dependencies?.requestAddress)
    }

    routing {
        get("/links/export.csv") {
            val shown = view(call)
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"priorities.csv\"")
            // The byte-order mark tells a spreadsheet that the file is UTF-8.
            call.respondText("\uFEFF" + csv(linkCsvRows(shown.rows, shown.stakeholders, shown.followed, workbookTexts())), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
        }
        get("/links/export.html") {
            call.respondText(tableToCopy(view(call), localTime(now())), ContentType.Text.Html.withCharset(Charsets.UTF_8))
        }
        get("/links/export.pdf") {
            val page = linksReport(view(call), delivery.project, localTime(now()))
            val bytes = withContext(Dispatchers.Default) { pdf(page) }
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"priorities.pdf\"")
            call.respondBytes(bytes, ContentType.Application.Pdf)
        }
    }
}

/** The exports the links page offers (exports-and-sharing R1), each on the view of [query]. */
internal fun FlowContent.exportsSection(query: String) = fold("exports", message("exports.heading"), message("exports.holds")) {
    ul { for (format in listOf("csv", "pdf", "html")) li { a(href = "/links/export.$format" + if (query.isEmpty()) "" else "?$query") { +message("exports.$format") } } }
}

private val LISTS = listOf("batch", "status", "version")

/**
 * The filters of a view in words (exports-and-sharing R5); with [always], the batches, the statuses and the versions
 * are said even when the view does not filter on them (R6).
 */
internal fun recallText(filters: LinkFilters, always: Boolean = false): String {
    val set = filterRecall(filters)
    val said = if (always) LISTS.map { kind -> kind to set.firstOrNull { it.first == kind }?.second.orEmpty() } + set.filter { it.first !in LISTS } else set
    return said.joinToString(" \u00b7 ") { (kind, values) ->
        catalogueText("exports.recall.$kind", values.joinToString(", ") { it ?: catalogueText("exports.notRated") }.ifEmpty { catalogueText("exports.all") })
    }
}

/** The name of a group of links, as an export heads it (exports-and-sharing R4, R6). */
private fun groupName(name: String?, byVersion: Boolean, count: Int): String {
    val kind = if (byVersion) "version" else "batch"
    return catalogueText("exports.group", name?.let { catalogueText("exports.$kind", it) } ?: catalogueText(if (byVersion) "links.noVersion" else "links.noBatch"), "$count")
}

private fun state(row: LinkRow) = catalogueText(if (row.closed) "workbook.closed" else "workbook.open")

// An e-mail program keeps the style attributes only: no style sheet, no class, and colours as literal values (R5),
// which are the light ones of the suite theme, by the name of their token (application-theme R14).
private const val FONT = "font-family:Arial,Helvetica,sans-serif;"
private val TABLE = "border-collapse:collapse;${FONT}font-size:13px;color:${lightColour("text")};"
private val CELL = "padding:5px 8px;border:1px solid ${lightColour("separator")};vertical-align:top;"
private val HEAD = "padding:6px 8px;border:1px solid ${lightColour("separator")};background:${lightColour("page")};font-weight:bold;text-align:left;white-space:nowrap;"
private val NUMBER = CELL + "text-align:center;white-space:nowrap;"
private val GROUP = CELL + "background:${lightColour("fill")};font-weight:bold;"
private val FOOT = "${FONT}font-size:12px;color:${lightColour("text-2")};"
private val LINK = "color:${lightColour("accent")};"

private fun TR.cell(text: String, cellStyle: String = CELL) = td {
    style = cellStyle
    +text.ifEmpty { "-" }
}

/**
 * The table to copy into an e-mail (exports-and-sharing R4, R5): a page that holds the table of [view], grouped as
 * the view is, and the line that says what it shows, exported at [time].
 */
internal fun tableToCopy(view: ExportView, time: String): String = "<!DOCTYPE html>\n" + createHTML().html {
    val stakeholders = view.stakeholders
    val owner = stakeholders.first { it.owner }
    val columns = listOf(catalogueText("exports.column.final"), catalogueText("links.column.request"), catalogueText("workbook.label.subject"), catalogueText("links.column.status"), catalogueText("links.column.version")) +
        view.followed + listOf(catalogueText("exports.column.modified"), catalogueText("links.column.workItems")) + stakeholders.map { it.name } +
        listOf(catalogueText("links.column.mean"), catalogueText("links.column.arbitration"), catalogueText("exports.column.comment", owner.name))
    lang = catalogueText("language")
    head {
        meta(charset = "utf-8")
        title(catalogueText("exports.pdf.title"))
    }
    body {
        table {
            style = TABLE
            thead {
                tr {
                    for (column in columns) th {
                        style = HEAD
                        +column
                    }
                }
            }
            tbody {
                for ((name, rows) in groupRows(view.rows, view.query.byVersion)) {
                    tr {
                        td {
                            colSpan = "${columns.size}"
                            style = GROUP
                            +groupName(name, view.query.byVersion, rows.size)
                        }
                    }
                    for (row in rows) {
                        val link = row.link
                        tr {
                            cell(localDecimal(shownPriority(row.priority)), NUMBER)
                            td {
                                style = CELL + "white-space:nowrap;"
                                if (link.parent != null) +"\u21b3 "
                                linked("#${link.request}", view.requestAddress?.replace("{id}", "${link.request}"), LINK)
                            }
                            cell(link.subject)
                            cell(if (row.resolved) catalogueText("links.closed", link.status.ifEmpty { "-" }) else link.status)
                            cell(link.version.orEmpty())
                            for (field in view.followed) cell(link.followed[field].orEmpty())
                            cell(link.updatedAt.orEmpty().take(10))
                            td {
                                style = CELL
                                if (link.workItems.isEmpty()) +"-"
                                link.workItems.forEachIndexed { index, number ->
                                    if (index > 0) +", "
                                    linked("#$number", view.cached[number]?.webUrl, LINK)
                                }
                                if (link.workItems.isNotEmpty()) +" (${state(row)})"
                            }
                            for (stakeholder in stakeholders) cell(link.reviews[stakeholder.id]?.priority?.toString() ?: "\u00b7", NUMBER)
                            cell(localDecimal(shownPriority(weightedMean(link.reviews, stakeholders))), NUMBER)
                            cell(link.arbitration?.toString().orEmpty(), NUMBER)
                            cell(link.reviews[owner.id]?.comment.orEmpty())
                        }
                    }
                }
                if (view.rows.isEmpty()) {
                    tr {
                        td {
                            colSpan = "${columns.size}"
                            style = CELL
                            +catalogueText("exports.noRequest")
                        }
                    }
                }
            }
        }
        p {
            style = FOOT
            val filters = recallText(view.query.filters).let { if (it.isEmpty()) "" else " \u00b7 " + catalogueText("exports.filters", it) }
            +catalogueText("exports.footer", view.rows.size, filters, time)
        }
    }
}

// Every colour of the report is a light one of the suite theme, by the name of its token (application-theme R14).
private val REPORT_STYLE = """
    @page { size: A4; margin: 16mm 12mm 18mm 12mm; @bottom-center { content: "page " counter(page) " / " counter(pages); font-family: $PDF_FONT; font-size: 8pt; color: ${lightColour("text-2")}; } }
    body { font-family: $PDF_FONT; font-size: 9pt; line-height: 1.35; color: ${lightColour("text")}; }
    a { color: ${lightColour("accent")}; text-decoration: none; }
    .cover { page-break-after: always; padding-top: 60mm; }
    h1 { font-size: 24pt; margin: 0; }
    .subtitle { font-size: 13pt; color: ${lightColour("text-2")}; margin: 4pt 0 24pt 0; }
    h2 { font-size: 13pt; border-bottom: 1px solid ${lightColour("separator")}; padding-bottom: 2pt; margin: 14pt 0 6pt 0; }
    table { border-collapse: collapse; width: 100%; }
    th, td { border: 1px solid ${lightColour("separator")}; padding: 3pt 5pt; text-align: left; vertical-align: top; }
    th { background: ${lightColour("page")}; }
    .number { text-align: center; white-space: nowrap; }
    .to-close td { background: ${lightColour("select")}; }
    .sub td { background: ${lightColour("page")}; }
    .comments td { color: ${lightColour("text-2")}; font-size: 8pt; }
    .badge { border: 1px solid ${lightColour("outline")}; border-radius: 3pt; padding: 0 3pt; font-size: 7.5pt; }
    .small, .empty { color: ${lightColour("text-2")}; }
""".trimIndent()

/**
 * The page the PDF report is rendered from (exports-and-sharing R6, R7): a cover that names [project] and says what
 * the view of [view] shows at [time], then one section per batch.
 */
internal fun linksReport(view: ExportView, project: String, time: String): String = "<!DOCTYPE html>\n" + createHTML().html {
    val stakeholders = view.stakeholders
    val columns = listOf(catalogueText("exports.column.priority"), catalogueText("links.column.mean"), catalogueText("links.column.request"), catalogueText("workbook.label.subject"), catalogueText("links.column.status"), catalogueText("links.column.version")) +
        view.followed + catalogueText("links.column.workItems")
    lang = catalogueText("language")
    head {
        meta(charset = "utf-8")
        title(catalogueText("exports.pdf.title"))
        style { unsafe { +REPORT_STYLE } }
    }
    body {
        div("cover") {
            h1 { +catalogueText("exports.pdf.title") }
            p("subtitle") { +project }
            p { +catalogueText("exports.pdf.generated", time) }
            p { +catalogueText("exports.count", view.rows.size) }
            p { +catalogueText("exports.filters", recallText(view.query.filters, always = true)) }
        }
        if (view.rows.isEmpty()) p("empty") { +catalogueText("exports.pdf.empty") }
        for ((batch, rows) in groupRows(view.rows, byVersion = false)) {
            h2 { +groupName(batch, false, rows.size) }
            table {
                thead { tr { for (column in columns) th { +column } } }
                tbody {
                    for (row in rows) {
                        val link = row.link
                        tr(listOfNotNull("to-close".takeIf { row.toClose }, "sub".takeIf { link.parent != null }).joinToString(" ").ifEmpty { null }) {
                            td("number") { +localDecimal(shownPriority(row.priority)).ifEmpty { "-" } }
                            td("number") { +localDecimal(shownPriority(weightedMean(link.reviews, stakeholders))).ifEmpty { "-" } }
                            td {
                                linked("#${link.request}", view.requestAddress?.replace("{id}", "${link.request}"))
                                link.parent?.let { div("small") { +catalogueText("links.subRequest", "$it") } }
                            }
                            td { +link.subject.ifEmpty { "-" } }
                            td {
                                +link.status.ifEmpty { "-" }
                                if (row.resolved) {
                                    +" "
                                    span("badge") { +catalogueText("workbook.closed") }
                                }
                            }
                            td { +link.version.orEmpty().ifEmpty { "-" } }
                            for (field in view.followed) td { +link.followed[field].orEmpty().ifEmpty { "-" } }
                            td {
                                if (link.workItems.isEmpty()) +"-"
                                link.workItems.forEachIndexed { index, number ->
                                    if (index > 0) +", "
                                    linked("#$number", view.cached[number]?.webUrl)
                                }
                                if (link.workItems.isNotEmpty()) {
                                    +" "
                                    span("badge") { +state(row) }
                                }
                            }
                        }
                        val comments = stakeholders.mapNotNull { stakeholder -> link.reviews[stakeholder.id]?.comment?.takeIf(String::isNotEmpty)?.let { "${stakeholder.name}: $it" } }
                        if (comments.isNotEmpty()) {
                            tr("comments") {
                                td {
                                    colSpan = "${columns.size}"
                                    for (comment in comments) div { +comment }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
