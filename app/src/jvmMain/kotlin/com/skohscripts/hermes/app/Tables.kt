package com.skohscripts.hermes.app

import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.TABLE
import kotlinx.html.TD
import kotlinx.html.TH
import kotlinx.html.TR
import kotlinx.html.Tag
import kotlinx.html.ThScope
import kotlinx.html.caption
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.progress
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.table
import kotlinx.html.tabIndex
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr

/** The class of the body of a page whose main content is a wide table: it is as wide as the window, up to the wide maximum (application-theme R18). */
internal const val WIDE = "page-data"

/** The class of the card of a table of data (application-theme R17), a component of the suite theme that the application's stylesheet completes. */
internal const val TABLE_CARD = "table-card"

/** What a column of a table of data holds (application-theme R15): its kind gives it its width and the way it breaks, by its class. */
internal enum class Kind {
    /** The title or the name that says what the row is: it takes the room the others leave, and holds the folded values. */
    MAIN,

    /** A number, a version, an identifier. */
    KEY,

    /** A day, or a day and what follows it. */
    DATE,

    /** One chip. */
    STATE,

    /** A figure to compare down the column. */
    NUMBER,

    /** A name, a short free text: the kind of a column that names none. */
    TEXT,

    /** Chips. */
    LABELS,

    /** A bar and its percentage. */
    PROGRESS,

    /** A link or a menu of the row. */
    ACTIONS,

    /** The fields of a row: never folded, since a field cannot be written twice. */
    CONTROLS,

    /** The box of a row. */
    CHECK;

    /** The class of a header and of a cell of this kind. */
    val css: String get() = "col-${name.lowercase()}"
}

/** The least and the greatest rank of a column that folds (application-theme R16): the greatest folds first. */
internal val RANKS = 2..5

/**
 * A column of a table of data (application-theme R15, R16): its [name], which its header shows and which precedes
 * its value once folded, its [kind], and its [rank] when it folds into the main cell under a width of the card.
 * [cell] writes what the column holds for a row, in its cell and in the line of the folded value alike. [head]
 * writes a header that is not the name alone (the box that selects every row), and [mark] an attribute of the cell
 * of a row (the step of a level of a tree). A column that the row says elsewhere writes no line once folded, [said].
 */
internal class Column<R>(
    val name: String,
    val kind: Kind = Kind.TEXT,
    val rank: Int? = null,
    val head: (TH.() -> Unit)? = null,
    val mark: (TD.(R) -> Unit)? = null,
    val said: Boolean = false,
    val cell: FlowContent.(R) -> Unit,
) {
    init {
        require(rank == null || rank in RANKS) { "the rank of a column is one of $RANKS" }
        require(rank == null || kind !in listOf(Kind.MAIN, Kind.CONTROLS, Kind.CHECK)) { "a $kind column never folds" }
    }

    /** The classes of its header and of its cells: its kind, and its rank when it has one. */
    val classes: String get() = if (rank == null) kind.css else "${kind.css} fold-$rank"
}

/**
 * The card of a table of data (application-theme R17): a region that the keyboard reaches, with the [name] of the
 * table, its caption or the heading it follows. The card scrolls sideways when its table lacks room, and the page
 * does not. A page wraps with it a table that it still writes by hand. [id] is its place, for a table that a feature leads
 * to (feature-guide R2).
 */
internal fun FlowContent.tableCard(name: String, id: String? = null, content: DIV.() -> Unit) = div(TABLE_CARD) {
    id?.let { this.id = it }
    role = "region"
    tabIndex = "0"
    attributes["aria-label"] = name
    content()
}

/**
 * A table that a page writes by hand, in its card (application-theme R17): [name] names the card, and is the
 * caption of the table unless the heading that precedes the table already says it ([captioned]).
 */
internal fun FlowContent.cardTable(name: String, captioned: Boolean = true, id: String? = null, content: TABLE.() -> Unit) = tableCard(name, id) {
    table {
        if (captioned) caption { +name }
        content()
    }
}

/**
 * A table of data in its card (application-theme R15 to R17): one header and one cell per column for each of
 * [rows], with the classes of the kind and of the rank of the column, and, in the main cell, the line of each
 * column that folds. The card is named by [caption], which the table shows, or by [name] when the heading that
 * precedes the table says what it is. [row] writes an attribute of the row of an item.
 */
internal fun <R> FlowContent.dataTable(
    columns: List<Column<R>>, rows: Iterable<R>, caption: String? = null, name: String? = caption, id: String? = null, row: (TR.(R) -> Unit)? = null,
) {
    val folding = columns.filter { it.rank != null && !it.said }
    require(folding.isEmpty() || columns.count { it.kind == Kind.MAIN } == 1) { "the columns that fold need one main column" }
    tableCard(requireNotNull(name) { "a table of data has a caption or a name" }, id) {
        table {
            if (caption != null) caption { +caption }
            thead {
                tr {
                    for (column in columns) th(ThScope.col, column.classes) { column.head?.invoke(this) ?: +column.name }
                }
            }
            tbody {
                for (item in rows) {
                    tr {
                        row?.invoke(this, item)
                        for (column in columns) {
                            // A number that says nothing recedes (R21): the cell is written apart first, to read what it says.
                            val quiet = column.kind == Kind.NUMBER && recedes(TAG.replace(createHTML(prettyPrint = false).span { column.cell(this, item) }, ""))
                            td(if (quiet) "${column.classes} $ZERO" else column.classes) {
                                column.mark?.invoke(this, item)
                                column.cell(this, item)
                                if (column.kind == Kind.MAIN) folded(folding, item)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TAG = Regex("<[^>]*>")

/** The separator of a scoped label of the tracker: what precedes the last one is the scope of the label. */
private const val SCOPE = "::"

/**
 * A label of the tracker as a tag (application-theme R15, R21): a long one is cut by the stylesheet, and its title
 * holds the whole of it. Its scope, what it holds up to its last "::" or else [themePrefix], the prefix of the
 * theme labels of the profile, is written apart from its value; a label without a scope, or that is only one, is
 * written whole. [kind] is the class of the dot of the theme that the label names (R22).
 */
internal fun FlowOrPhrasingContent.labelChip(label: String, themePrefix: String? = null, kind: String? = null) = span(if (kind == null) "chip chip-label" else "chip chip-label $kind") {
    val cut = label.lastIndexOf(SCOPE).takeIf { it > 0 }?.plus(SCOPE.length)
        ?: themePrefix?.takeIf { it.isNotEmpty() && label.startsWith(it) }?.length
    title = label
    if (cut == null || cut == label.length) return@span +label
    span("scope") { +label.substring(0, cut) }
    +label.substring(cut)
}

/** The value of a scoped [label], what follows its last "::"; a label without a scope, or that is only one, is its own value. */
internal fun labelValue(label: String): String = label.substringAfterLast(SCOPE).ifEmpty { label }

/**
 * A label in a column that stands for its scope (application-theme R21): a chip of its value alone, in [tone], with
 * the whole label in its title.
 */
internal fun FlowOrPhrasingContent.valueChip(label: String, tone: String? = null) = span(if (tone == null) "chip" else "chip chip-$tone") {
    title = label
    +labelValue(label)
}

/** The state of the row of a bar, which gives the bar its colour (application-theme R23): what it measures is done, late, or at risk. */
internal enum class BarState(val css: String) { DONE("done"), LATE("late"), WATCH("watch") }

/**
 * A bar and its percentage (application-theme R15): the bar takes the room its column has, and [text] follows it
 * on its line. [name] says what the bar measures to who does not see it, and [note] what the row adds, under them.
 * The bar is neutral unless its row has a [state] (R23), which the chip of the row says in a word.
 */
internal fun FlowContent.bar(percent: Int, text: String, name: String, note: String? = null, state: BarState? = null) {
    // A bar at zero recedes with its percentage (R21).
    span(if (recedes(text)) "bar $ZERO" else "bar") {
        progress(state?.css) {
            max = "100"
            value = "$percent"
            attributes["aria-label"] = name
        }
        span("bar-value") { +text }
    }
    if (note != null) span("bar-note $SECONDARY") { +note }
}

/**
 * A table of releases, those that are [finished] folded under the others, as nothing is left to decide there (backlog R15, product R44): the panel, and the
 * table that it holds, are named by the message [folded]. With finished rows only, or none, there is one table.
 */
internal fun <R> FlowContent.releasesTable(columns: List<Column<R>>, rows: List<R>, caption: String, id: String, folded: String, finished: (R) -> Boolean) {
    val (done, going) = rows.partition(finished)
    if (done.isEmpty() || going.isEmpty()) return dataTable(columns, rows, caption = caption, id = id)
    dataTable(columns, going, caption = caption, id = id)
    val title = message(folded, done.size)
    fold("$id-done", title, message("milestones.finished.holds")) { dataTable(columns, done, name = title) }
}

/**
 * The name of the action of a row (application-theme R13, R15): the short [word] that its column shows, with the
 * [label] that says the row for who does not see what is around it.
 */
internal fun Tag.rowAction(word: String, label: String) {
    attributes["aria-label"] = label
    text(word)
}

/** A value that a row lacks and that nothing expects (backlog R5): a dash that recedes, which a folded line leaves out. */
internal fun FlowContent.absent() = span(ZERO) { +"–" }

/** What a cell writes when it holds no value: nothing, or the dash of [absent]. */
private val EMPTY_CELLS = setOf("<span></span>", "<span><span class=\"$ZERO\">–</span></span>")

/**
 * The lines of the values of the [columns] that fold, in the main cell of [item] (application-theme R16): each with
 * the name of its column before it, written by the function that writes its cell. The stylesheet draws a line when
 * it hides the column. An empty value writes nothing, nor does the dash of a value that lacks ([absent]); the chips
 * of the labels come last, on a line of their own, and they and the link of an action say what they are without a
 * name.
 */
private fun <R> TD.folded(columns: List<Column<R>>, item: R) {
    val held = columns.filter { column -> createHTML(prettyPrint = false).span { column.cell(this, item) } !in EMPTY_CELLS }
    if (held.isEmpty()) return
    div("folded") {
        // A stable sort: the labels after the others, each group in the order of the columns.
        for (column in held.sortedBy { it.kind == Kind.LABELS }) {
            span(if (column.kind == Kind.LABELS) "folded-${column.rank} folded-labels" else "folded-${column.rank}") {
                if (column.kind != Kind.LABELS && column.kind != Kind.ACTIONS) {
                    span("folded-name") { +column.name }
                    +" "
                }
                column.cell(this, item)
            }
        }
    }
}
