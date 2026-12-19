package com.skohscripts.hermes.reports

import com.skohscripts.hermes.core.priorities.SheetCell
import java.util.zip.ZipFile
import kotlin.io.path.createTempFile
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class WorkbookFileTest {
    /** collaborative-priorities R10: a workbook keeps its numbers, its texts whatever they start with and its links, freezes its two first rows, and reads back as rows of texts. */
    @Test
    fun writesAndReadsAWorkbook() {
        val rows = listOf(
            listOf(SheetCell("requestId"), SheetCell("comment:amy"), SheetCell("priority:amy"), SheetCell("mean")),
            listOf(SheetCell("Request"), SheetCell("Amy Lind: comment"), SheetCell("Amy Lind: priority"), SheetCell("Weighted mean")),
            listOf(SheetCell(number = 101.0, address = "https://requests.example.org/issues/101"), SheetCell("=1+1"), SheetCell(number = 3.0), SheetCell(number = 2.25)),
            listOf(SheetCell("↳ #102 (sub-request of #101)"), SheetCell(), SheetCell(), SheetCell()),
        )
        val bytes = writeWorkbook("prioritisation", rows, wide = setOf(1))
        assertEquals(
            listOf(
                listOf("requestId", "comment:amy", "priority:amy", "mean"),
                listOf("Request", "Amy Lind: comment", "Amy Lind: priority", "Weighted mean"),
                listOf("101", "=1+1", "3", "2.25"),
                listOf("↳ #102 (sub-request of #101)"),
            ),
            readWorkbook(bytes).map { row -> row.dropLastWhile { it == null } },
        )
        // The file is a zip written as a stream, which only the central directory describes.
        val parts = ZipFile(createTempFile("workbook", ".xlsx").apply { writeBytes(bytes) }.toFile()).use { zip ->
            zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes().decodeToString() }
        }
        assertTrue("name=\"prioritisation\"" in parts.getValue("xl/workbook.xml"))
        val page = parts.getValue("xl/worksheets/sheet1.xml")
        // The two first rows stay, the comments are wider, the comment is a text and no formula, and the request links to its address.
        for (part in listOf("ySplit=\"2\"", "<col min=\"2\" max=\"2\" width=\"40.0\"", "<col min=\"1\" max=\"1\" width=\"16.0\"", "<hyperlink ")) assertTrue(part in page, "$part\n$page")
        assertTrue("<f>" !in page, page)
        assertTrue("https://requests.example.org/issues/101" in parts.getValue("xl/worksheets/_rels/sheet1.xml.rels"))
        assertFails { readWorkbook("not a workbook".encodeToByteArray()) }
    }
}
