package com.skohscripts.hermes.reports

import com.skohscripts.hermes.core.priorities.SheetCell
import org.dhatim.fastexcel.HyperLink
import org.dhatim.fastexcel.Workbook
import org.dhatim.fastexcel.reader.CellType
import org.dhatim.fastexcel.reader.ReadableWorkbook
import java.io.ByteArrayOutputStream

private const val WIDE = 40.0
private const val NARROW = 16.0

/**
 * The workbook of [rows], in one sheet named [sheet] (collaborative-priorities R10): the two first rows are the keys
 * and the labels and stay in place, and a column of [wide] is wider than the others.
 */
fun writeWorkbook(sheet: String, rows: List<List<SheetCell>>, wide: Set<Int> = emptySet()): ByteArray = ByteArrayOutputStream().also { out ->
    val workbook = Workbook(out, "HERMES", "1.0")
    val page = workbook.newWorksheet(sheet)
    rows.forEachIndexed { r, row ->
        row.forEachIndexed { c, cell ->
            when {
                // A link is written with its text: the library has no linked number.
                cell.address != null -> page.hyperlink(r, c, HyperLink(cell.address, cell.number?.toBigDecimal()?.stripTrailingZeros()?.toPlainString() ?: cell.text))
                cell.number != null -> page.value(r, c, cell.number)
                cell.text.isNotEmpty() -> page.value(r, c, cell.text)
            }
            if (r == 0) page.style(r, c).italic().fontSize(8).fontColor("808080").set()
            if (r == 1) page.style(r, c).bold().fontColor("FFFFFF").fillColor("1F2937").set()
        }
    }
    for (c in 0 until (rows.firstOrNull()?.size ?: 0)) page.width(c, if (c in wide) WIDE else NARROW)
    page.freezePane(0, 2)
    workbook.finish()
}.toByteArray()

/**
 * The first sheet of the workbook [bytes] as rows of cell texts (collaborative-priorities R11): a number without
 * its useless zeros, an empty cell as `null`, and a row the file skips as an empty row, so that a row keeps its
 * number. Throws when [bytes] are no workbook.
 */
fun readWorkbook(bytes: ByteArray): List<List<String?>> = ReadableWorkbook(bytes.inputStream()).use { workbook ->
    val rows = mutableListOf<List<String?>>()
    workbook.firstSheet.openStream().use { stream ->
        stream.forEach { row ->
            while (rows.size < row.rowNum - 1) rows += emptyList<String?>()
            rows += (0 until row.cellCount).map { index ->
                val cell = row.getCell(index)
                when (cell?.type) {
                    null, CellType.EMPTY -> null
                    CellType.NUMBER -> cell.asNumber().stripTrailingZeros().toPlainString()
                    else -> cell.text
                }
            }
        }
    }
    rows
}
