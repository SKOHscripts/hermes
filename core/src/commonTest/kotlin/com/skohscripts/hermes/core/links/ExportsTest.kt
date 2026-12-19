package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.WorkbookTexts
import kotlin.test.Test
import kotlin.test.assertEquals

class ExportsTest {
    /** exports-and-sharing R2, R3: the CSV file names its columns, then says each link, its work items and their state, its priorities with two decimals at most, and each stakeholder's rating; a text that a spreadsheet would run gets an apostrophe, a leading "-" does not. */
    @Test
    fun laysOutTheCsv() {
        val stakeholders = listOf(Stakeholder("amy", "Amy", 2.0, owner = true), Stakeholder("bo", "Bo"))
        val texts = WorkbookTexts({ it }, { "$it: priority" }, { "$it: comment" }, { request, parent -> "$request<$parent" }, "open", "closed")
        val links = listOf(
            RequestLink(
                101, listOf(12, 14), subject = "=SUM(A1)", status = "New", batch = "Batch A", version = "2.1", followed = mapOf("Customer" to "+33 team", "Unused" to "x"),
                reviews = mapOf("amy" to Review(1, "- to check"), "bo" to Review(2, "@amy\nsoon"), "dee" to Review(0)),
            ),
            RequestLink(102, listOf(13), parent = 101, batch = "\tBatch", arbitration = 3),
            RequestLink(103, status = "\rNew"),
        )
        assertEquals(
            listOf(
                listOf("requestId", "parent", "batch", "subject", "status", "version", "Customer", "workItems", "workItemState", "finalPriority", "mean", "Amy: priority", "Amy: comment", "Bo: priority", "Bo: comment"),
                listOf("101", "", "Batch A", "'=SUM(A1)", "New", "2.1", "'+33 team", "12,14", "open", "1.33", "1.33", "1", "- to check", "2", "'@amy\nsoon"),
                listOf("102", "101", "'\tBatch", "", "", "", "", "13", "closed", "3", "", "", "", "", ""),
                listOf("103", "", "", "", "'\rNew", "", "", "", "", "", "", "", "", "", ""),
            ),
            linkCsvRows(links.map { linkRow(it, setOf(13, 14), stakeholders) }, stakeholders, listOf("Customer"), texts),
        )
        assertEquals(listOf("", "a=b", "-1+1"), listOf("", "a=b", "-1+1").map(::csvSafe))
    }

    /** exports-and-sharing R5: the filters set are said in one order, the four lists with their values, the unrated requests as no value, then the flags. */
    @Test
    fun recallsTheFilters() {
        assertEquals(emptyList(), filterRecall(LinkFilters()))
        assertEquals(
            listOf("batch" to listOf("A", "B"), "status" to listOf("New"), "version" to listOf("2.1"), "myPriority" to listOf("0", null)) +
                listOf("remainingOnly", "resolvedOnly", "driftOnly", "withoutWorkItem").map { it to emptyList() },
            filterRecall(LinkFilters(listOf("A", "B"), listOf("New"), listOf("2.1"), listOf("0", NOT_RATED), remainingOnly = true, resolvedOnly = true, driftOnly = true, withoutWorkItem = true)),
        )
        assertEquals(listOf("driftOnly" to emptyList<String?>()), filterRecall(LinkFilters(driftOnly = true)))
    }
}
