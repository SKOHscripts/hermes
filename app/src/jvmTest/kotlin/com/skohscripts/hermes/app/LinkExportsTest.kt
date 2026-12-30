package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.reports.PRINT_COLOURS
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class LinkExportsTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("exports-test").resolve("hermes.db"))
    private val links = LinkStore(store, example.deliveryTracker)
    private val now = Instant.parse("2026-03-18T10:00:00Z")

    init {
        store.replaceProjectCache(
            API, PROJECT,
            listOf(
                WorkItem(12, "Export", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/12"),
                WorkItem(13, "Old import", WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/13"),
            ),
            emptyList(),
        )
    }

    @AfterTest
    fun close() = store.close()

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            linksPage(profile, store, Notice(), LinkSync(profile, store, writing(profile, store)), now = { now })
            linkExports(profile, store, links, now = { now })
        }
        check(createClient { followRedirects = false })
    }

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    /** The rows of a report, those with a class included. */
    private fun every(html: String) = rows(html.replace(Regex("<tr [^>]*>"), "<tr>"))

    private suspend fun stored() = links.change {
        listOf(
            RequestLink(
                101, listOf(12, 14), subject = "Export; fast", status = "Resolved", batch = "Batch A", version = "2.1", closedAt = "2026-03-01", updatedAt = "2026-03-02T08:00:00Z",
                followed = mapOf("Customer" to "Team A"), reviews = mapOf("amy" to Review(2, "=now"), "bo" to Review(0, "Later")),
            ),
            RequestLink(102, parent = 101, batch = "Batch A"),
            RequestLink(103, listOf(13), subject = "Import", status = "New", batch = "Batch B", version = "2.0", reviews = mapOf("bo" to Review(1)), arbitration = 0),
        )
    }

    /** exports-and-sharing R1: the links page offers the three exports on the view it shows, in a folded panel, and none without request tracker. */
    @Test
    fun offersTheExports() {
        pages { client ->
            assertParts(
                client.get("/links?batch=Batch+A&view=version").bodyAsText(),
                "<details class=\"fold\" id=\"exports\"><summary>Exports <span class=\"muted\">CSV, PDF, a table for an e-mail</span></summary>",
                "<a href=\"/links/export.csv?batch=Batch+A&amp;view=version\">Export the links as CSV</a>",
                "<a href=\"/links/export.pdf?batch=Batch+A&amp;view=version\">Export the report as PDF</a>",
                "<a href=\"/links/export.html?batch=Batch+A&amp;view=version\">Open the table to copy into an e-mail</a>",
            )
            assertParts(client.get("/links").bodyAsText(), "<a href=\"/links/export.csv\">")
        }
        pages(example.copy(requestTracker = null)) { client ->
            assertFalse("Exports" in client.get("/links").bodyAsText())
            for (format in listOf("csv", "pdf", "html")) assertEquals(HttpStatusCode.NotFound, client.get("/links/export.$format").status)
        }
    }

    /** exports-and-sharing R1, R2: the CSV file of the view is downloaded under its name, UTF-8 with its mark, a line per link of the view in the order of the dashboard, the cells with a ";" between quotation marks. */
    @Test
    fun exportsTheCsv() = pages { client ->
        stored()
        val answer = client.get("/links/export.csv?batch=Batch+A")
        assertEquals("text/csv; charset=UTF-8" to "attachment; filename=\"priorities.csv\"", answer.headers[HttpHeaders.ContentType] to answer.headers[HttpHeaders.ContentDisposition])
        val bytes = answer.readRawBytes()
        assertContentEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), bytes.take(3).toByteArray())
        assertEquals(
            listOf(
                "Request;Sub-request of;Batch;Subject;Status;Version;Customer;Work items;Work item state;Final priority;Weighted mean;" +
                    "Amy Lind: priority;Amy Lind: comment;Bo Chen: priority;Bo Chen: comment;Cy Moreau: priority;Cy Moreau: comment",
                "101;;Batch A;\"Export; fast\";Resolved;2.1;Team A;12,14;open;1.33;1.33;2;'=now;0;Later;;",
                "102;101;Batch A;;;;;;;;;;;;;;",
                "",
            ),
            bytes.drop(3).toByteArray().decodeToString().split("\r\n"),
        )
        assertEquals(4, client.get("/links/export.csv").bodyAsText().trim().lines().size)
    }

    /** application-theme R25: in French, the mean and the final priority have a comma in the table to copy and in the report, and a point in the CSV file. */
    @Test
    fun writesPrioritiesInTheLanguageOfThePage() {
        useLanguage("fr")
        try {
            pages { client ->
                stored()
                assertParts(client.get("/links/export.html").bodyAsText(), ">1,33</td>")
                val view = ExportView(
                    LinkQuery(), com.skohscripts.hermes.core.links.dashboardRows(links.all().map { com.skohscripts.hermes.core.links.linkRow(it, setOf(13), example.stakeholders) }),
                    emptyMap(), example.stakeholders, emptyList(), null,
                )
                assertParts(linksReport(view, PROJECT, "now"), "<td class=\"number\">1,33</td>")
                assertParts(client.get("/links/export.csv").bodyAsText(), ";1.33;1.33;")
            }
        } finally {
            useLanguage("en")
        }
    }

    /** exports-and-sharing R1, R4, R5: the table to copy holds the links of the view under their group, by batch or by version, and the line that says the count, the order, the filters and the time; its styles are attributes only. */
    @Test
    fun showsTheTableToCopy() = pages { client ->
        stored()
        val answer = client.get("/links/export.html")
        assertEquals("text/html; charset=UTF-8", answer.headers[HttpHeaders.ContentType])
        val html = answer.bodyAsText()
        assertEquals(
            listOf(
                listOf("Final", "Request", "Subject", "Status", "Version", "Customer", "Modified", "Work items", "Amy Lind", "Bo Chen", "Cy Moreau", "Mean", "Arbitration", "Comment (Amy Lind)"),
                listOf("Batch: Batch A (2)"),
                listOf("1.33", "#101", "Export; fast", "Resolved (closed)", "2.1", "Team A", "2026-03-02", "#12 , #14 (open)", "2", "0", "·", "1.33", "-", "=now"),
                listOf("-", "↳ #102", "-", "-", "-", "-", "-", "-", "·", "·", "·", "-", "-", "-"),
                listOf("Batch: Batch B (1)"),
                listOf("0", "#103", "Import", "New", "2.0", "-", "-", "#13 (closed)", "·", "1", "·", "1", "0", "-"),
            ),
            rows(html),
        )
        assertParts(
            html, "<a href=\"https://requests.example.org/issues/101\" style=\"color:${PRINT_COLOURS["accent"]};\">#101</a>",
            "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/12\" style=\"color:${PRINT_COLOURS["accent"]};\">#12</a>, #14 (open)",
            // No space before the comma: the helper above puts one where a tag ends.
            "<td colspan=\"14\" style=\"", ">3 requests · order = final priority (the arbitration if given, else the weighted mean) · exported on ${localTime(now)}</p>",
        )
        for (dropped in listOf("<style", "class=", "<script", "<link", "<img", "<nav")) assertFalse(dropped in html, dropped)
        // The colours are the light ones of the theme: the head on the colour of the page, a group on the fill, the line in the secondary colour.
        val light = PRINT_COLOURS
        assertParts(
            html, "color:${light["text"]};\">", "border:1px solid ${light["separator"]};background:${light["page"]};font-weight:bold;", "background:${light["fill"]};font-weight:bold;\">Batch: Batch A (2)</td>",
            "font-size:12px;color:${light["text-2"]};\">3 requests",
        )
        assertEquals(emptySet(), Regex("#[0-9A-Fa-f]{6}\\b").findAll(html).map { it.value }.toSet() - light.values.toSet())

        val byVersion = client.get("/links/export.html?view=version&status=New&mine=none&drift=1&unlinked=1&remaining=1&resolved=1").bodyAsText()
        assertEquals(listOf("No request."), rows(byVersion)[1])
        assertParts(byVersion, ">0 requests · order = final priority (the arbitration if given, else the weighted mean) · filters: status = New · my priority = not rated · remaining only · resolved only · drifts only · without work item · exported on ")
        val versions = rows(client.get("/links/export.html?view=version&batch=Batch+A&batch=Batch+B&version=2.1&version=2.0&mine=2&mine=none").bodyAsText())
        assertEquals(listOf("Version: 2.0 (1)", "0", "Version: 2.1 (1)", "1.33"), versions.drop(1).map { it[0] })
        // Asked from the view by work item, the table groups the links by batch.
        assertEquals(listOf("Batch: Batch A (2)", "Batch: Batch B (1)"), rows(client.get("/links/export.html?view=work-items").bodyAsText()).map { it[0] }.filter { it.startsWith("Batch") })
        assertEquals(listOf("No batch (1)"), rows(client.get("/links/export.html").also { links.change { listOf(RequestLink(104)) } }.let { client.get("/links/export.html").bodyAsText() })[1])
    }

    /** exports-and-sharing R1, R6, R7: the report has a cover that says what it shows, then a section per batch whatever the view, with the comments under a request, a closed request whose work is open highlighted and a sub-request shaded; it is downloaded as a PDF document. */
    @Test
    fun exportsThePdf() = pages { client ->
        stored()
        val view = ExportView(
            LinkQuery(view = LinkView.VERSION), links.all().let { all -> com.skohscripts.hermes.core.links.dashboardRows(all.map { com.skohscripts.hermes.core.links.linkRow(it, setOf(13), example.stakeholders) }) },
            store.workItems(API, PROJECT).associateBy { it.number }, example.stakeholders, listOf("Customer"), "https://requests.example.org/issues/{id}",
        )
        val html = linksReport(view, PROJECT, "2026-03-18 11:00")
        assertParts(
            html, "<h1>Prioritisation of the requests</h1>", "<p class=\"subtitle\">$PROJECT</p>", "<p>Generated on 2026-03-18 11:00</p>", "<p>3 requests</p>",
            "<p>filters: batch = all · status = all · version = all</p>", "<h2>Batch: Batch A (2)</h2>", "<h2>Batch: Batch B (1)</h2>", "<tr class=\"to-close\">", "<tr class=\"sub\">",
            "<div class=\"small\">sub-request of #101</div>", "<span class=\"badge\">closed</span>", "<span class=\"badge\">open</span>", "<td colspan=\"8\">", "<div>Amy Lind: =now</div>", "<div>Bo Chen: Later</div>",
            "counter(page) \" / \" counter(pages)",
        )
        // The report is in the light colours of the theme: the highlight is the tint of a selection, the shade the colour of the page.
        val light = PRINT_COLOURS
        assertParts(
            html, ".to-close td { background: ${light["select"]}; }", ".sub td { background: ${light["page"]}; }", "a { color: ${light["accent"]}; text-decoration: none; }",
            "th, td { border: 1px solid ${light["separator"]};", "th { background: ${light["page"]}; }",
        )
        assertEquals(emptySet(), Regex("#[0-9A-Fa-f]{3,6}\\b(?=[;\\s])").findAll(html.substringAfter("<style>").substringBefore("</style>")).map { it.value }.toSet() - light.values.toSet())
        assertEquals(
            listOf(
                listOf("Priority", "Mean", "Request", "Subject", "Status", "Version", "Customer", "Work items"),
                listOf("1.33", "1.33", "#101", "Export; fast", "Resolved closed", "2.1", "Team A", "#12 , #14 open"),
            ),
            every(html).take(2),
        )
        assertEquals(listOf("-", "-", "#102 sub-request of #101", "-", "-", "-", "-", "-"), every(html)[3])
        val filtered = linksReport(ExportView(LinkQuery(com.skohscripts.hermes.core.links.LinkFilters(batches = listOf("Batch C"), driftOnly = true)), emptyList(), emptyMap(), example.stakeholders, emptyList(), null), PROJECT, "now")
        assertParts(filtered, "<p>0 requests</p>", "<p>filters: batch = Batch C · status = all · version = all · drifts only</p>", "<p class=\"empty\">No request matches the filters.</p>")
        assertFalse("<h2>" in filtered)

        assertParts(filtered, "body { font-family: 'Noto Sans', sans-serif;")

        val answer = client.get("/links/export.pdf?batch=Batch+A")
        assertEquals("application/pdf" to "attachment; filename=\"priorities.pdf\"", answer.headers[HttpHeaders.ContentType] to answer.headers[HttpHeaders.ContentDisposition])
        assertEquals("%PDF", answer.readRawBytes().decodeToString(0, 4))
    }
}
