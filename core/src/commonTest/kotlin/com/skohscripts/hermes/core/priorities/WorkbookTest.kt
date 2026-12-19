package com.skohscripts.hermes.core.priorities

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.linkRow
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkbookTest {
    private val stakeholders = stakeholders(listOf(Stakeholder("amy", "Amy Lind", 2.0), Stakeholder("bo", "Bo Chen")), "amy")
    private val texts = WorkbookTexts(
        label = { "<$it>" }, priority = { "$it: priority" }, comment = { "$it: comment" },
        subRequest = { request, parent -> "↳ #$request (sub-request of #$parent)" }, open = "open", closed = "closed",
    )

    /** collaborative-priorities R9, R10: the sheet has the keys, the labels and one row per link, with the followed fields, the work items and their state, the ratings, the arbitration and the mean; a request and its work items link to their addresses. */
    @Test
    fun laysOutTheWorkbook() {
        val links = listOf(
            RequestLink(
                101, listOf(12, 13), subject = "Export", status = "New", batch = "Batch A", version = "2.1", followed = mapOf("Customer" to "Team A"),
                reviews = mapOf("amy" to Review(1, "=first"), "bo" to Review(2), "dee" to Review(0, "Gone")), arbitration = 4,
            ),
            RequestLink(102, listOf(13), parent = 101),
            RequestLink(103, reviews = mapOf("bo" to Review(comment = "Later"))),
        )
        val cached = mapOf(13L to WorkItem(13, "Old import", WorkItemState.CLOSED, "https://tracker.example.org/p/-/issues/13"))
        val sheet = workbookRows(links.map { linkRow(it, setOf(13), stakeholders) }, stakeholders, listOf("Customer"), "group/p", cached, "https://requests.example.org/issues/{id}", texts)
        assertEquals(
            listOf(
                "requestId", "batch", "subject", "status", "version", "followed:Customer", "workItems", "workItemState",
                "priority:amy", "comment:amy", "priority:bo", "comment:bo", "arbitration", "mean",
            ),
            sheet[0].map { it.text },
        )
        assertEquals(
            listOf(
                "<requestId>", "<batch>", "<subject>", "<status>", "<version>", "Customer", "<workItems>", "<workItemState>",
                "Amy Lind: priority", "Amy Lind: comment", "Bo Chen: priority", "Bo Chen: comment", "<arbitration>", "<mean>",
            ),
            sheet[1].map { it.text },
        )
        fun shown(row: List<SheetCell>) = row.map { it.number?.toString() ?: it.text }
        assertEquals(listOf("101.0", "Batch A", "Export", "New", "2.1", "Team A", "group/p#12, group/p#13", "open", "1.0", "=first", "2.0", "", "4.0", "1.33"), shown(sheet[2]))
        assertEquals(listOf("↳ #102 (sub-request of #101)", "", "", "", "", "", "group/p#13", "closed", "", "", "", "", "", ""), shown(sheet[3]))
        assertEquals(listOf("103.0", "", "", "", "", "", "", "", "", "", "", "Later", "", ""), shown(sheet[4]))
        assertEquals(listOf("https://requests.example.org/issues/101", "https://tracker.example.org/p/-/issues/13"), sheet[2].mapNotNull { it.address })
        assertEquals("https://requests.example.org/issues/102", sheet[3][0].address)
        // Without an address for requests and without a cached work item, no link.
        assertEquals(emptyList(), workbookRows(links.map { linkRow(it, emptySet(), stakeholders) }, stakeholders, emptyList(), "group/p", emptyMap(), null, texts).flatten().mapNotNull { it.address })
    }

    /** collaborative-priorities R11, R12: a filled cell replaces and is a divergence, an empty one keeps, a row in error changes nothing, and a sheet without the request key is refused. */
    @Test
    fun importsASheet() {
        val links = listOf(RequestLink(101, listOf(12), reviews = mapOf("amy" to Review(2, "Soon")), arbitration = 1), RequestLink(102))
        val keys = listOf("requestId", "note", "priority:amy", "comment:amy", "comment:dee", "arbitration")
        val (merged, report) = importSheet(
            links,
            listOf(
                keys, listOf("Request", "Note", "Amy", "Amy", "Dee", "Arbitration"),
                listOf("101", "ignored", "", " Later ", "From Dee", "3.0"),
                listOf("102", null, "1.5", "Applied nowhere", null, "2"),
                listOf("102", null, "-1"),
                listOf("101", null, "0"),
                listOf("0"),
                listOf(" 103.0 "),
            ),
            stakeholders,
        )
        assertEquals(
            listOf(
                RequestLink(101, listOf(12), reviews = mapOf("amy" to Review(0, "Later"), "dee" to Review(comment = "From Dee")), arbitration = 3),
                RequestLink(102), RequestLink(103),
            ),
            merged,
        )
        assertEquals(
            ImportReport(
                updated = 2, created = listOf(103), undeclared = listOf("dee"),
                divergences = listOf(
                    Divergence(101, "comment", "Amy Lind", "Soon", "Later"), Divergence(101, "comment", "dee", null, "From Dee"),
                    Divergence(101, "arbitration", null, "1", "3"), Divergence(101, "priority", "Amy Lind", "2", "0"),
                ),
                errors = listOf(RowError(4, INVALID_VALUE), RowError(5, INVALID_VALUE), RowError(7, INVALID_REQUEST)),
            ),
            report,
        )
        assertEquals(links to ImportReport(errors = listOf(RowError(1, MISSING_REQUEST_KEY))), importSheet(links, listOf(listOf("Request", "priority:amy"), listOf("101", "1")), stakeholders))
        assertEquals(false to true, report.refused to importSheet(links, listOf(listOf("batch")), stakeholders).second.refused)
        assertEquals(links to ImportReport(), importSheet(links, emptyList(), stakeholders))
    }
}
