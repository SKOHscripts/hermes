package com.skohscripts.hermes.app

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.test.runTest
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TablesTest {
    /** A row of the tables written here: a number, a title, and what its columns hold. */
    private class Row(val number: Int, val title: String, val state: String = "", val labels: List<String> = emptyList(), val owner: String = "", val percent: Int? = null)

    private val columns = listOf(
        Column<Row>("", Kind.CHECK, head = { +"all" }) { +"box ${it.number}" },
        Column("Item", Kind.KEY) { +"#${it.number}" },
        Column("Title", Kind.MAIN, mark = { attributes["data-level"] = "${it.number}" }) { +it.title },
        Column("State", Kind.STATE, 2) { if (it.state.isNotEmpty()) chip(it.state) },
        Column("Labels", Kind.LABELS, 5) { row -> if (row.labels.isNotEmpty()) span("chips") { for (label in row.labels) labelChip(label) } },
        Column("Owner", rank = 4) { +it.owner },
        Column("Count", Kind.NUMBER) { +"${it.labels.size}" },
        Column("Day", Kind.DATE, 3) { },
        Column("Progress", Kind.PROGRESS) { row -> row.percent?.let { bar(it, "$it %", "Progress", note = "of the plan") } },
        Column("Edit", Kind.ACTIONS, 2) { a(href = "/edit/${it.number}") { rowAction("Edit", "Edit #${it.number}") } },
    )

    private fun table(rows: List<Row>, caption: String? = "Rows of the test", name: String? = caption) =
        createHTML(prettyPrint = false).div { dataTable(columns, rows, caption, name) }

    private fun flat(html: String) = html.replace(Regex(">\\s+<"), "><")

    /** The pages of the demo, each read once from an instance started on a port of its own. */
    private suspend fun demo(pages: List<String>): Map<String, String> {
        val env = mapOf("XDG_DATA_HOME" to createTempDirectory("tables-data").toString())
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, {}, Machine(appPath = null) { }, invented = ::smallProject) { null })
        try {
            return HttpClient().use { client -> pages.associateWith { flat(client.get("http://127.0.0.1:${running.port}$it").bodyAsText()) } }
        } finally {
            running.stop()
        }
    }

    /** The header of the first table of a page that has a main column: the name of each column with its classes. */
    private fun header(html: String): List<Pair<String, String>> {
        val head = Regex("<thead><tr>(.*?)</tr></thead>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.first { "class=\"col-main\"" in it }
        return Regex("<th scope=\"col\" class=\"([^\"]+)\">(.*?)</th>").findAll(head).map { visible(it.groupValues[2]) to it.groupValues[1] }.toList()
    }

    /** The rows of the body of that table. */
    private fun body(html: String) =
        Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html.substringAfter("class=\"col-main\"").substringAfter("<tbody>").substringBefore("</tbody>")).map { it.groupValues[1] }.toList()

    /** application-theme R21: in a column that stands for one scope, a label is written as its value alone, with the whole label in its title; a label without a scope is its own value. */
    @Test
    fun writesTheValueOfAScope() {
        assertEquals(listOf("review", "front", "bug", "state::", "1"), listOf("state::review", "team::web::front", "bug", "state::", "priority::1").map(::labelValue))
        assertEquals(
            "<span><span class=\"chip\" title=\"state::review\">review</span><span class=\"chip chip-done\" title=\"bug\">bug</span></span>",
            createHTML(prettyPrint = false).span { valueChip("state::review"); valueChip("bug", "done") },
        )
    }

    /**
     * application-theme R21: a label of the tracker is a tag that shows its scope apart, up to its last "::" or else the theme
     * prefix of the profile; a label without a scope, one that is only a scope and one that starts with "::" are written whole; a
     * number and a bar at zero recede, and no other.
     */
    @Test
    fun splitsTheScopeOfALabel() {
        fun tag(label: String, prefix: String? = null) = createHTML(prettyPrint = false).span { labelChip(label, prefix) }.removePrefix("<span>").removeSuffix("</span>")
        fun whole(label: String) = "<span class=\"chip chip-label\" title=\"$label\">$label</span>"
        assertEquals("<span class=\"chip chip-label\" title=\"state::review\"><span class=\"scope\">state::</span>review</span>", tag("state::review"))
        assertEquals("<span class=\"chip chip-label\" title=\"team::web::front\"><span class=\"scope\">team::web::</span>front</span>", tag("team::web::front"))
        // The theme labels of the profile have their own prefix, which is the scope of a theme.
        assertEquals("<span class=\"chip chip-label\" title=\"theme:core\"><span class=\"scope\">theme:</span>core</span>", tag("theme:core", "theme:"))
        assertEquals("<span class=\"chip chip-label\" title=\"theme:core::api\"><span class=\"scope\">theme:core::</span>api</span>", tag("theme:core::api", "theme:"))
        // Without that prefix a lone colon is no scope: an hour holds one.
        for (label in listOf("theme:core", "bug", "16:43", "state::", "::lost")) assertEquals(whole(label), tag(label), label)
        for (label in listOf("bug", "theme:", "other:core")) assertEquals(whole(label), tag(label, "theme:"), label)
        assertEquals(whole("bug"), tag("bug", ""))

        // In a table: the cell of a number that is zero, and a bar at zero with its percentage.
        val html = table(listOf(Row(1, "First", percent = 0), Row(2, "Second", labels = listOf("bug"), percent = 40)))
        assertTrue("<td class=\"col-number zero\">0</td>" in html && "<td class=\"col-number\">1</td>" in html, html)
        assertTrue("<span class=\"bar zero\"><progress max=\"100\" value=\"0\"" in html && "<span class=\"bar\"><progress max=\"100\" value=\"40\"" in html, html)
    }

    /** application-theme R15: a header and a cell carry the class of the kind of their column, a column that names no kind is a text, and a label, a bar and the action of a row are written the same way on every page. */
    @Test
    fun writesAColumnWithItsKind() {
        val html = table(listOf(Row(1, "First", labels = listOf("theme:core"), owner = "ana", percent = 40)))
        assertEquals(
            listOf("check", "key", "main", "state", "labels", "text", "number", "date", "progress", "actions", "controls").map { "col-$it" },
            listOf(Kind.CHECK, Kind.KEY, Kind.MAIN, Kind.STATE, Kind.LABELS, Kind.TEXT, Kind.NUMBER, Kind.DATE, Kind.PROGRESS, Kind.ACTIONS, Kind.CONTROLS).map { it.css },
        )
        assertEquals(Kind.entries.size, Kind.entries.map { it.css }.toSet().size)
        // The header of a column says its name, or what the page writes in its place.
        assertTrue(
            "<thead><tr><th scope=\"col\" class=\"col-check\">all</th><th scope=\"col\" class=\"col-key\">Item</th><th scope=\"col\" class=\"col-main\">Title</th>" +
                "<th scope=\"col\" class=\"col-state fold-2\">State</th><th scope=\"col\" class=\"col-labels fold-5\">Labels</th><th scope=\"col\" class=\"col-text fold-4\">Owner</th>" +
                "<th scope=\"col\" class=\"col-number\">Count</th><th scope=\"col\" class=\"col-date fold-3\">Day</th><th scope=\"col\" class=\"col-progress\">Progress</th>" +
                "<th scope=\"col\" class=\"col-actions fold-2\">Edit</th></tr></thead>" in html,
            html,
        )
        for (part in listOf(
            "<td class=\"col-check\">box 1</td><td class=\"col-key\">#1</td><td class=\"col-main\" data-level=\"1\">First<div class=\"folded\">",
            "<td class=\"col-state fold-2\"></td>", "<td class=\"col-text fold-4\">ana</td>", "<td class=\"col-number\">1</td>", "<td class=\"col-date fold-3\"></td>",
            // A label says itself whole in its title, since the stylesheet cuts a long one.
            "<td class=\"col-labels fold-5\"><span class=\"chips\"><span class=\"chip chip-label\" title=\"theme:core\">theme:core</span></span></td>",
            // A bar, its percentage beside it, and what the row adds under them.
            "<td class=\"col-progress\"><span class=\"bar\"><progress max=\"100\" value=\"40\" aria-label=\"Progress\"></progress><span class=\"bar-value\">40 %</span></span>" +
                "<span class=\"bar-note muted\">of the plan</span></td>",
            // The action of a row shows the word of its column and says its row.
            "<td class=\"col-actions fold-2\"><a href=\"/edit/1\" aria-label=\"Edit #1\">Edit</a></td>",
        )) assertTrue(part in html, "$part\n$html")
        assertEquals("<div><span class=\"bar\"><progress max=\"100\" value=\"7\" aria-label=\"Done\"></progress><span class=\"bar-value\">7 %</span></span></div>", createHTML(prettyPrint = false).div { bar(7, "7 %", "Done") })
    }

    /** application-theme R16: the value of a column that has a rank is written again in the main cell, under the name of its column, the chips of the labels last, and an empty value writes no line. */
    @Test
    fun writesAFoldedValueInTheMainCell() {
        val html = table(listOf(Row(1, "First", "open", listOf("theme:core", "bug"), "ana"), Row(2, "Second"), Row(3, "Third", owner = "ben")))
        fun folded(row: Int) = html.substringAfter("<td class=\"col-key\">#$row</td><td class=\"col-main\" data-level=\"$row\">").substringBefore("</td>")
        assertEquals(
            "First<div class=\"folded\"><span class=\"folded-2\"><span class=\"folded-name\">State</span> <span class=\"chip\">open</span></span>" +
                "<span class=\"folded-4\"><span class=\"folded-name\">Owner</span> ana</span>" +
                // The link of an action says what it is: no name before it.
                "<span class=\"folded-2\"><a href=\"/edit/1\" aria-label=\"Edit #1\">Edit</a></span>" +
                // The chips come last, without a name either.
                "<span class=\"folded-5 folded-labels\"><span class=\"chips\"><span class=\"chip chip-label\" title=\"theme:core\">theme:core</span><span class=\"chip chip-label\" title=\"bug\">bug</span></span></span></div>",
            folded(1),
        )
        // No state, no label, no owner, no day: only the action is left.
        assertEquals("Second<div class=\"folded\"><span class=\"folded-2\"><a href=\"/edit/2\" aria-label=\"Edit #2\">Edit</a></span></div>", folded(2))
        assertEquals(
            "Third<div class=\"folded\"><span class=\"folded-4\"><span class=\"folded-name\">Owner</span> ben</span><span class=\"folded-2\"><a href=\"/edit/3\" aria-label=\"Edit #3\">Edit</a></span></div>",
            folded(3),
        )
        // A column without a rank has no line, whatever it holds, and a row without any value has no block.
        assertFalse("folded-name\">Count" in html || "folded-name\">Item" in html || "folded-name\">Progress" in html, html)
        val bare = createHTML(prettyPrint = false).div {
            dataTable(listOf(Column<Row>("Title", Kind.MAIN) { +it.title }, Column("Owner", rank = 2) { +it.owner }), listOf(Row(1, "Alone")), name = "Bare")
        }
        assertEquals(
            "<div><div class=\"table-card\" role=\"region\" tabIndex=\"0\" aria-label=\"Bare\"><table><thead><tr><th scope=\"col\" class=\"col-main\">Title</th>" +
                "<th scope=\"col\" class=\"col-text fold-2\">Owner</th></tr></thead><tbody><tr><td class=\"col-main\">Alone</td><td class=\"col-text fold-2\"></td></tr></tbody></table></div></div>",
            bare,
        )
        // A value that the row says elsewhere writes no line either: its column goes alone.
        val twice = createHTML(prettyPrint = false).div {
            dataTable(listOf(Column<Row>("Title", Kind.MAIN) { +it.title }, Column("Owner", rank = 2, said = true) { +it.owner }), listOf(Row(1, "Alone", owner = "ana")), name = "Twice")
        }
        assertTrue("<td class=\"col-main\">Alone</td><td class=\"col-text fold-2\">ana</td>" in twice, twice)
        // The main column, the fields and the box of a row never fold, a rank is one of the four, and the lines need a main cell.
        for (kind in listOf(Kind.MAIN, Kind.CONTROLS, Kind.CHECK)) assertFailsWith<IllegalArgumentException>("$kind") { Column<Row>("x", kind, 2) { } }
        for (rank in listOf(0, 1, 6)) assertFailsWith<IllegalArgumentException>("$rank") { Column<Row>("x", rank = rank) { } }
        assertEquals(listOf(2, 3, 4, 5), RANKS.toList())
        assertFailsWith<IllegalArgumentException> { createHTML().div { dataTable(listOf(Column<Row>("Owner", rank = 2) { +it.owner }), emptyList(), name = "No main") } }
        assertFailsWith<IllegalArgumentException> { createHTML().div { dataTable(listOf(Column<Row>("Title", Kind.MAIN) { +it.title }), emptyList()) } }
    }

    /** application-theme R16: the four widest tables give their columns the ranks of the specification, and every row writes the line of each ranked column that holds a value. */
    @Test
    fun ranksTheColumnsOfTheWidestTables() = runTest {
        // The table of the stuck work items comes before that of the work items.
        val pages = demo(listOf("/work-items", "/milestones", "/themes", "/categorisation")).mapValues { (_, html) -> html.substringAfter("id=\"work-items\"") }
        fun ranks(page: String) = header(pages.getValue(page)).groupBy({ it.second.substringAfter(" fold-", "always") }, { it.first })
        assertEquals(
            mapOf(
                "always" to listOf("", "Item", "Title"), "2" to listOf("State", "Edit"), "3" to listOf("Priority", "Release"),
                "4" to listOf("Theme", "Assignee"), "5" to listOf("Other labels", "Updated"),
            ),
            ranks("/work-items"),
        )
        assertEquals(
            mapOf(
                "always" to listOf("Title", "Progress", "Edit"), "2" to listOf("Risk", "Projected end"), "3" to listOf("Due date"),
                "4" to listOf("Remaining", "Cautious date (P85)"),
            ),
            ranks("/milestones"),
        )
        assertEquals(
            mapOf("always" to listOf("Theme", "Progress", "Edit"), "2" to listOf("Open"), "3" to listOf("By state")),
            ranks("/themes"),
        )
        assertEquals(mapOf("always" to listOf("Work item", "Fix"), "2" to listOf("Score"), "4" to listOf("Author", "Created")), ranks("/categorisation"))
        // A column of fields never folds, and the main column is the one that holds the lines.
        assertEquals(listOf("col-main", "col-text fold-4", "col-date fold-4", "col-state fold-2", "col-controls"), header(pages.getValue("/categorisation")).map { it.second })
        for ((page, html) in pages) {
            val rows = body(html)
            assertTrue(rows.isNotEmpty(), page)
            for (row in rows) {
                // The ranks of the cells that hold a value, and those of the lines of the main cell: the same, one for one. The dash of a value that lacks is no value.
                val cells = Regex("<td class=\"col-[a-z]+ fold-(\\d)(?: zero)?\"(?: [^>]*)?>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(row.replace(Regex("<div class=\"folded\">.*?</div>", RegexOption.DOT_MATCHES_ALL), ""))
                    .filter { it.groupValues[2].isNotEmpty() && it.groupValues[2] != "<span class=\"zero\">–</span>" }.map { it.groupValues[1] }.toList()
                val lines = Regex("<span class=\"folded-(\\d)(?: folded-labels)?\">").findAll(row).map { it.groupValues[1] }.toList()
                assertEquals(cells.sorted(), lines.sorted(), "$page\n$row")
                // A line never holds a field, a form or an identifier: a control cannot be written twice.
                for (block in Regex("<div class=\"folded\">.*?</div>", RegexOption.DOT_MATCHES_ALL).findAll(row)) {
                    for (control in listOf("<form", "<input", "<select", "<textarea", "<button", "<details", " id=")) assertFalse(control in block.value, "$page: $control\n$row")
                }
            }
        }
        // The lines of a row of "Work items": the labels last.
        assertTrue(body(pages.getValue("/work-items")).any { "<span class=\"zero\">–</span>" in it }, "a row of the demo lacks a value")
        val first = body(pages.getValue("/work-items")).first { "folded-labels" in it }
        assertTrue(Regex("<div class=\"folded\">(?:<span class=\"folded-\\d\">.*?</span>)+<span class=\"folded-5 folded-labels\"><span class=\"chips\">.*?</span></span></div>").containsMatchIn(first), first)
    }

    /** application-theme R17: every table of data of the pages of the demo stands in its card, a region that the keyboard reaches and that has a name, and a table that a copy takes stands outside one. */
    @Test
    fun putsEveryTableOfDataInItsCard() = runTest {
        val pages = demo(PAGES.map { it.first } + listOf("/sync/preview", "/themes/connector", "/work-items/5/edit", "/links/import"))
        var tables = 0
        val copies = mutableSetOf<String>()
        for ((page, html) in pages) {
            for (match in Regex("<table([^>]*)>").findAll(html)) {
                val before = html.substring(0, match.range.first)
                if ("style=" in match.groupValues[1]) {
                    // The inline styles travel with the copy: no card around it, whose rules it would not take along.
                    assertFalse(before.endsWith(">") && before.substringAfterLast("<").startsWith("div class=\"table-card\""), page)
                    copies += page
                } else {
                    val card = Regex("<div class=\"table-card\"(?: id=\"[a-z-]+\")? role=\"region\" tabIndex=\"0\" aria-label=\"([^\"]+)\">$").find(before)
                    assertTrue(card != null, "$page: ${before.takeLast(200)}")
                    assertTrue(card.groupValues[1].isNotBlank(), page)
                    // A caption, when the table has one, is the name of its card.
                    Regex("^<caption>(.*?)</caption>").find(html.substring(match.range.last + 1))?.let { assertEquals(it.groupValues[1], card.groupValues[1], page) }
                    tables++
                }
            }
            assertEquals(Regex("class=\"table-card\"").findAll(html).count(), Regex("<table>").findAll(html).count(), page)
        }
        // The demo shows a dozen tables and more; the tables that a copy takes are those of "To do".
        assertTrue(tables >= 12, "$tables")
        assertEquals(setOf("/to-do"), copies)
        for (page in listOf("/to-do", "/work-items", "/categorisation", "/themes", "/milestones", "/report")) assertTrue("class=\"table-card\"" in pages.getValue(page), page)
        // A table that a page writes by hand takes the same card, with or without its caption.
        assertEquals(
            "<div><div class=\"table-card\" role=\"region\" tabIndex=\"0\" aria-label=\"Shares\"><table><caption>Shares</caption></table></div>" +
                "<div class=\"table-card\" role=\"region\" tabIndex=\"0\" aria-label=\"States\"><table></table></div></div>",
            createHTML(prettyPrint = false).div {
                cardTable("Shares") { }
                cardTable("States", captioned = false) { }
            },
        )
        assertTrue("<table><caption>Rows of the test</caption><thead>" in table(emptyList()))
        assertTrue("aria-label=\"Named\"><table><thead>" in table(emptyList(), caption = null, name = "Named"))
    }

    /** application-theme R18: the pages whose main content is a wide table mark their body, and no other page does. */
    @Test
    fun widensThePagesOfWideTables() = runTest {
        val wide = setOf("/work-items", "/milestones", "/themes")
        val pages = demo(PAGES.map { it.first } + listOf("/themes/connector", "/work-items/5/edit", "/sync/preview"))
        assertTrue(pages.keys.containsAll(wide))
        for ((page, html) in pages) {
            assertEquals(if (page in wide) "<body class=\"page-data\">" else "<body>", Regex("<body[^>]*>").find(html)!!.value, page)
        }
        assertEquals("page-data", WIDE)
    }
}
