package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.PRIORITY_KEY
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.SheetCell
import com.skohscripts.hermes.core.profile.PrioritySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.reports.readWorkbook
import com.skohscripts.hermes.reports.writeWorkbook
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class WorkbookPagesTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("workbook-test").resolve("hermes.db"))
    private val links = LinkStore(store, example.deliveryTracker)
    private var now = Instant.parse("2026-03-18T10:00:00Z")

    init {
        store.replaceProjectCache(API, PROJECT, listOf(WorkItem(13, "Old import", WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/13")), emptyList())
    }

    @AfterTest
    fun close() = store.close()

    private fun pages(
        profile: Profile = example,
        requests: RequestTracker? = null,
        tracker: DeliveryTracker? = null,
        dryRun: DryRun = writing(profile, store),
        check: suspend (HttpClient) -> Unit,
    ) = testApplication {
        application {
            val notice = Notice()
            val sync = LinkSync(profile, store, dryRun, requests, tracker = tracker)
            linksPage(profile, store, notice, sync, now = { now })
            workbookPages(profile, store, notice, sync, now = { now })
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.upload(bytes: ByteArray, origin: String? = null): HttpResponse = submitFormWithBinaryData(
        "/links/import",
        formData { append("workbook", bytes, Headers.build { append(HttpHeaders.ContentDisposition, "filename=\"priorities.xlsx\"") }) },
    ) { if (origin != null) header(HttpHeaders.Origin, origin) }

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    private suspend fun stored() = links.change {
        listOf(
            RequestLink(101, listOf(13), subject = "Export", status = "Resolved", batch = "Batch A", followed = mapOf("Customer" to "Team A"), reviews = mapOf("amy" to Review(2, "Soon"))),
            RequestLink(102, parent = 101, batch = "Batch A"),
            RequestLink(103, batch = "Batch B", reviews = mapOf("bo" to Review(1)), arbitration = 0),
        )
    }

    /** collaborative-priorities R9: the links of the view are answered as a workbook to download, in the order of the dashboard, with the keys, the labels and the columns of the profile. */
    @Test
    fun exportsTheLinksAsAWorkbook() = pages { client ->
        stored()
        val answer = client.get("/links/export.xlsx?batch=Batch+A")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", answer.headers[HttpHeaders.ContentType])
        assertEquals("attachment; filename=priorities.xlsx", answer.headers[HttpHeaders.ContentDisposition])
        val sheet = readWorkbook(answer.bodyAsBytes()).map { row -> row.map { it.orEmpty() } }
        assertEquals(
            listOf(
                listOf(
                    "requestId", "batch", "subject", "status", "version", "followed:Customer", "workItems", "workItemState",
                    "priority:amy", "comment:amy", "priority:bo", "comment:bo", "priority:cy", "comment:cy", "arbitration", "mean",
                ),
                listOf(
                    "Request", "Batch", "Subject", "Status", "Version", "Customer", "Work items", "Work item state",
                    "Amy Lind: priority", "Amy Lind: comment", "Bo Chen: priority", "Bo Chen: comment", "Cy Moreau: priority", "Cy Moreau: comment", "Arbitration", "Weighted mean",
                ),
                listOf("101", "Batch A", "Export", "Resolved", "", "Team A", "$PROJECT#13", "closed", "2", "Soon", "", "", "", "", "", "2"),
                listOf("↳ #102 (sub-request of #101)", "Batch A"),
            ),
            sheet.map { row -> row.dropLastWhile(String::isEmpty) },
        )
        assertEquals(5, readWorkbook(client.get("/links/export.xlsx").bodyAsBytes()).size)
        pages(example.copy(requestTracker = null)) { without -> assertEquals(HttpStatusCode.NotFound, without.get("/links/export.xlsx").status) }
    }

    /** collaborative-priorities R13: an exported workbook that was edited is imported, its report is shown once, a refused sheet records no time, and a file that is no workbook changes nothing. */
    @Test
    fun importsAWorkbook() = pages { client ->
        stored()
        val exported = readWorkbook(client.get("/links/export.xlsx").bodyAsBytes())
        val bo = exported[0].indexOf(PRIORITY_KEY + "bo")
        val edited = exported.mapIndexed { index, row ->
            val cells = row.toMutableList<String?>()
            if (row[0] == "101") cells[bo] = "4"
            if (row[0] == "103") cells[bo] = "soon"
            if (index == 2) cells[bo + 1] = "After the audit"
            cells.map { SheetCell(it.orEmpty()) }
        } + listOf(listOf(SheetCell(number = 104.0)) + List(bo - 1) { SheetCell() } + SheetCell(number = 0.0))
        val file = writeWorkbook("renamed", edited + listOf(List(edited[0].size) { SheetCell() }.toMutableList().also { it[0] = SheetCell("x") }))

        assertEquals(HttpStatusCode.Forbidden, client.upload(file, origin = "https://elsewhere.example.org").status)
        val answer = client.upload(file)
        assertEquals(HttpStatusCode.SeeOther to "/links/import", answer.status to answer.headers[HttpHeaders.Location])
        val report = client.get("/links/import").bodyAsText()
        assertParts(
            report,
            "<title>Import of the workbook · HERMES</title>", "<h1>Import of the workbook</h1>",
            "<p>2 requests that had a link were read; 1 link created, 2 values replaced, 2 rows skipped.</p>",
            "<h2>Links created</h2>", "<p>#104: a sync of the requests reads their subject, their status and their batch.</p>",
            "<h2>Values replaced</h2>", "<h2>Rows skipped</h2>",
            "<li>Row 5: a priority or the arbitration is no whole number of 0 or more.</li>", "<li>Row 7: the request is no number.</li>",
            "<a href=\"/links\">Back to the links</a>",
        )
        assertTrue("Stakeholders the profile does not declare" !in report, report)
        assertEquals(
            listOf(listOf("Request", "Value", "Before", "Now"), listOf("#101", "Bo Chen: priority", "–", "4"), listOf("#101", "Bo Chen: comment", "–", "After the audit")),
            rows(report),
        )
        assertEquals(
            listOf(
                RequestLink(101, listOf(13), subject = "Export", status = "Resolved", batch = "Batch A", followed = mapOf("Customer" to "Team A"), reviews = mapOf("amy" to Review(2, "Soon"), "bo" to Review(4, "After the audit"))),
                RequestLink(102, parent = 101, batch = "Batch A"),
                RequestLink(103, batch = "Batch B", reviews = mapOf("bo" to Review(1)), arbitration = 0),
                RequestLink(104, reviews = mapOf("bo" to Review(0))),
            ),
            links.all(),
        )
        assertEquals(now.toString(), store.importedAt(example))
        // The report is shown once.
        val again = client.get("/links/import")
        assertEquals(HttpStatusCode.SeeOther to "/links", again.status to again.headers[HttpHeaders.Location])

        // A sheet without the request key is refused: nothing changes, and the time of the last import stays.
        val imported = now
        now = now.plusSeconds(3600)
        client.upload(writeWorkbook("prioritisation", listOf(listOf(SheetCell("Request"), SheetCell("priority:amy")), listOf(SheetCell(number = 101.0), SheetCell(number = 9.0)))))
        val refused = client.get("/links/import").bodyAsText()
        assertParts(
            refused, "<p>No request that had a link was read; no link created, no value replaced, 1 row skipped.</p>",
            "<li>Row 1: no column has the key requestId, so nothing was read. Export the workbook again and keep its first row, in grey.</li>",
        )
        assertEquals(imported.toString(), store.importedAt(example))
        assertEquals(2, links.all().first().reviews.getValue("amy").priority)
        // An undeclared stakeholder is named; a file that is no workbook is said on the links page.
        client.upload(writeWorkbook("prioritisation", listOf(listOf(SheetCell("requestId"), SheetCell("comment:dee")), listOf(SheetCell(number = 101.0), SheetCell("From Dee")))))
        assertParts(
            client.get("/links/import").bodyAsText(), "<h2>Stakeholders the profile does not declare</h2>",
            "<p>dee: their ratings are kept, and neither shown nor counted until the profile declares them.</p>",
        )
        val unreadable = client.upload("not a workbook".encodeToByteArray())
        assertEquals(HttpStatusCode.SeeOther to "/links", unreadable.status to unreadable.headers[HttpHeaders.Location])
        assertTrue("${FAILED_NOTICE}The file is not a workbook HERMES can read.</p>" in client.get("/links").bodyAsText())
        pages(example.copy(requestTracker = null)) { without -> assertEquals(HttpStatusCode.NotFound, without.upload(file).status) }
    }

    /** collaborative-priorities R15: an import that changed requests and created none is followed by a sync, whose sentence the report says; else the report says why none ran. */
    @Test
    fun synchronisesAfterAnImport() {
        fun sheet(vararg requests: Double) = writeWorkbook(
            "prioritisation",
            listOf(listOf(SheetCell("requestId"), SheetCell("priority:bo"))) + requests.map { listOf(SheetCell(number = it), SheetCell(number = 1.0)) },
        )
        val tracker = StubRequests(mutableMapOf(101L to Request(101, "Export", "New", "Batch A")), emptyMap())
        pages(requests = tracker) { client ->
            links.change { listOf(RequestLink(101)) }
            client.upload(sheet(101.0))
            assertParts(client.get("/links/import").bodyAsText(), "<p>1 request that had a link was read; no link created, 1 value replaced, no row skipped.</p>", "<p>Synchronised: 1 request read, 0 failed, 0 sub-requests discovered.</p>")
            assertEquals("Export", links.all().single().subject)
            client.upload(sheet(101.0, 102.0))
            assertParts(client.get("/links/import").bodyAsText(), "<p>No sync ran: synchronise the links the import created, once their work items are given.</p>")
            client.upload(sheet(103.0))
            assertParts(client.get("/links/import").bodyAsText(), "<p>No sync ran: the import changed no request that had a link.</p>")
        }
        pages { client ->
            client.upload(sheet(101.0))
            assertParts(client.get("/links/import").bodyAsText(), "<p>No sync ran: the key of the request tracker is not known.</p>")
        }
    }

    /** dry-run R7: while the dry run is on, the sync that follows an import sends nothing: the report says how many writes were held back, with a link to their list. */
    @Test
    fun saysWhatTheSyncOfAnImportHeldBack() {
        val item = WorkItem(13, "Old import", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/13", "Goal")
        val tracker = InMemoryTracker(listOf(item))
        val dryRun = DryRun(store, example.deliveryTracker)
        pages(requests = StubRequests(mutableMapOf(101L to Request(101, "Export", "New", "Batch A")), emptyMap()), tracker = tracker, dryRun = dryRun) { client ->
            links.change { listOf(RequestLink(101, listOf(13))) }
            client.upload(writeWorkbook("prioritisation", listOf(listOf(SheetCell("requestId"), SheetCell("priority:bo")), listOf(SheetCell(number = 101.0), SheetCell(number = 1.0)))))
            assertParts(
                client.get("/links/import").bodyAsText(),
                "1 value replaced", "<p>Dry run: 1 write held back, nothing was sent. <a href=\"/sync/held\">Read what would be written</a></p>",
            )
            assertEquals(item, tracker.workItem(13))
            assertEquals("/links", dryRun.last!!.operation.back)
        }
    }

    /** collaborative-priorities R14: the links page offers the export of its view and the import in a folded panel, whose closed line says when the last import was and when to import again. */
    @Test
    fun saysWhenTheLastImportWas() = pages { client ->
        stored()
        val html = client.get("/links?batch=Batch+A").bodyAsText()
        assertParts(
            html, "<details class=\"fold\" id=\"workbook\"><summary>Workbook of the priorities <span class=\"muted\">No workbook was imported yet.</span></summary>",
            "<a href=\"/links/export.xlsx?batch=Batch+A\">Export the links as a workbook</a>",
            "<form action=\"/links/import\" enctype=\"multipart/form-data\" method=\"post\">", "<input type=\"file\" name=\"workbook\" accept=\".xlsx\" required=\"required\">",
            "<button type=\"submit\">Import the workbook</button>",
        )
        assertTrue("<a href=\"/links/export.xlsx\">" in client.get("/links").bodyAsText())
        client.upload(writeWorkbook("prioritisation", listOf(listOf(SheetCell("requestId")))))
        val time = localTime(now)
        // The closed panel says the last import, and nothing more while it is recent.
        fun closed(days: String) = "<summary>Workbook of the priorities <span class=\"muted\">Last import: $time, $days ago.</span></summary>"
        assertTrue(closed("0 days") in client.get("/links").bodyAsText())
        now = now.plusSeconds(86400 + 3600)
        assertTrue(closed("1 day") in client.get("/links").bodyAsText())
        now = now.plusSeconds(4 * 86400)
        val due = "<summary>Workbook of the priorities <span class=\"muted\">Last import: $time, 5 days ago.</span> <span class=\"chip chip-watch\">to import again</span></summary>"
        assertTrue(due in client.get("/links").bodyAsText(), client.get("/links").bodyAsText())
        // The profile says from when.
        pages(example.copy(priorities = PrioritySettings(reimportAfterDays = 6))) { later ->
            assertTrue(closed("5 days") in later.get("/links").bodyAsText())
        }
    }
}
