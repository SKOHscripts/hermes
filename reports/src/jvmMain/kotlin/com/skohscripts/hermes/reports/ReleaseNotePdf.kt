package com.skohscripts.hermes.reports

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder
import com.openhtmltopdf.util.XRLog
import com.skohscripts.hermes.core.releasenotes.COMPONENT_FIELDS
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Image
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * The texts a release note PDF prints around the draft (release-notes R12): [name] in the footer, [generated] under
 * the title, the headings of its parts, the two placeholders, and the label of each field of the header table.
 */
class NotePdfTexts(
    val name: String,
    val generated: String,
    val summary: String,
    val details: String,
    val extra: String,
    val noContent: String,
    val noSection: String,
    val fields: Map<String, String>,
)

private val EXTENSIONS = listOf(TablesExtension.create())

// GitLab writes the size of an image right after it, {width=600 height=400}: attributes, not a text (release-notes R13).
private val IMAGE_ATTRIBUTES = Regex("^\\{[^}]*}")
private val WITHOUT_ATTRIBUTES = object : AbstractVisitor() {
    override fun visit(image: Image) {
        (image.next as? Text)?.let { it.literal = it.literal.replace(IMAGE_ATTRIBUTES, "") }
    }
}
private val PARSER = Parser.builder().extensions(EXTENSIONS).postProcessor { it.apply { accept(WITHOUT_ATTRIBUTES) } }.build()

// A line end inside a paragraph is a line break, as the reference prints it (REL-20).
private val RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).softbreak("<br />\n").build()

/** [text], Markdown, as HTML (release-notes R13); the HTML it holds is kept as it is. */
fun markdown(text: String): String = RENDERER.render(PARSER.parse(text))

// The marks that GitLab and GitHub add to CommonMark and that a milestone often has: the box of a task, a text struck through.
private val TRACKER_MARKS = Regex("""(?m)^([ \t>]*(?:[-*+]|\d+[.)])[ \t]+)\[[ xX~]](?=\s|$)|~~(?=\S)(.+?)(?<=\S)~~""")

/** The words of [text], Markdown, on one line and without a mark: for a page that has room for no more (backlog R15, forecast R17). */
fun plainText(text: String): String = Jsoup.parse(markdown(TRACKER_MARKS.replace(text) { it.groupValues[1] + it.groupValues[2] })).text()

/** [text] as the HTML of one line, for a cell of the header table (release-notes R13). */
private fun inlineMarkdown(text: String): String = markdown(text).trim().removePrefix("<p>").removeSuffix("</p>")

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** The family a page that becomes a PDF names: the print font of the suite, which [pdf] embeds (release-notes R12). */
const val PDF_FONT = "'Noto Sans', sans-serif"

// shortcut: Noto Sans has no arrow and no symbol, which print as "#", and code keeps the built-in monospace; add a second font when a document needs them.
private val FACES = listOf(
    Triple("Regular", 400, FontStyle.NORMAL), Triple("Bold", 700, FontStyle.NORMAL),
    Triple("Italic", 400, FontStyle.ITALIC), Triple("BoldItalic", 700, FontStyle.ITALIC),
)

/**
 * The colours a PDF prints with (release-notes R12), and those of every document that leaves the application
 * (application-theme R14): those of the suite theme in its light scheme, by the name of their token, read from the
 * tokens the build takes from the `wip` pin. The light scheme is the first block of the file.
 */
val PRINT_COLOURS: Map<String, String> by lazy {
    val light = ImageCounts::class.java.getResource("/print/tokens.css")!!.readText().substringAfter(":root {").substringBefore("}")
    Regex("--([a-z0-9-]+):\\s*(#[0-9A-Fa-f]{6});").findAll(light).associate { it.groupValues[1] to it.groupValues[2] }
}

/** The longest title the foot of a page carries (release-notes R12): a longer one is cut and ends with "…". */
const val FOOTER_TITLE_LENGTH = 60

// A heading that starts with the number of its work item shows it as a label.
private val LEADING_NUMBER = Regex("^(#\\d+)\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)

/**
 * The stylesheet of a release note (release-notes R12): every colour is a token of the suite theme. The capitals are
 * spaced lightly: spaced wide, a reader that copies or searches the file gets one word per letter.
 */
private fun style(): String {
    val colours = PRINT_COLOURS
    val text = colours.getValue("text")
    val muted = colours.getValue("text-2")
    val line = colours.getValue("separator")
    val card = colours.getValue("page")
    val fill = colours.getValue("fill")
    val accent = colours.getValue("accent")
    return """
        body { font-family: $PDF_FONT; font-size: 10.5pt; line-height: 1.5; color: $text; }
        a { color: $accent; text-decoration: none; }
        .head { border-bottom: 2pt solid $accent; padding-bottom: 12pt; margin-bottom: 16pt; }
        .eyebrow { color: $accent; font-size: 8.5pt; font-weight: bold; letter-spacing: 0.6pt; text-transform: uppercase; margin: 0 0 4pt 0; }
        h1 { font-size: 22pt; line-height: 1.2; margin: 0; }
        .subtitle { color: $muted; font-size: 9.5pt; margin: 6pt 0 0 0; }
        .card { background: $card; border-radius: 6pt; padding: 4pt 12pt; page-break-inside: avoid; }
        .components { border-collapse: collapse; width: 100%; margin: 0; }
        .components th, .components td { border-bottom: 0.5pt solid $line; padding: 5pt 0; text-align: left; vertical-align: top; }
        .components th { width: 26%; color: $muted; font-size: 9pt; font-weight: normal; padding-right: 10pt; }
        .components td { padding-right: 10pt; }
        .components tr.last th, .components tr.last td { border-bottom: 0; }
        .components tr.first td { font-weight: bold; }
        h2 { font-size: 13pt; line-height: 1.3; margin: 22pt 0 10pt 0; padding-bottom: 4pt; border-bottom: 0.5pt solid $line; page-break-after: avoid; }
        .section { margin-top: 12pt; }
        h3 { font-size: 11.5pt; line-height: 1.3; margin: 0 0 5pt 0; page-break-after: avoid; }
        /* The line between two sections belongs to the heading of the second: it follows it to the next page. */
        .section + .section h3 { border-top: 0.5pt solid $line; padding-top: 12pt; }
        .tag { display: inline-block; background: $fill; color: $muted; font-size: 8.5pt; font-weight: bold; padding: 0 5pt; border-radius: 3pt; margin-right: 3pt; }
        .text p { margin: 0 0 6pt 0; }
        .text h1, .text h2, .text h3, .text h4, .text h5, .text h6 {
            font-size: 8.5pt; font-weight: bold; line-height: 1.3; letter-spacing: 0.4pt; text-transform: uppercase; color: $muted;
            border: 0; margin: 10pt 0 4pt 0; padding: 0; page-break-after: avoid;
        }
        .text ul, .text ol { margin: 0 0 6pt 0; padding-left: 16pt; }
        .text table { border-collapse: collapse; width: 100%; margin: 8pt 0; font-size: 9.5pt; }
        .text th { background: $card; font-weight: bold; text-align: left; padding: 4pt 6pt; border-bottom: 0.75pt solid $line; }
        .text td { padding: 4pt 6pt; border-bottom: 0.5pt solid $line; vertical-align: top; }
        .text tr { page-break-inside: avoid; }
        .text img { max-width: 100%; margin: 4pt 0; }
        .text pre { background: $card; border-radius: 4pt; padding: 8pt; font-size: 9pt; line-height: 1.35; white-space: pre-wrap; page-break-inside: avoid; }
        .text code { font-size: 9pt; }
        .text blockquote { border-left: 2pt solid $accent; margin: 6pt 0; padding: 1pt 0 1pt 10pt; color: $muted; }
        .empty { color: $muted; font-style: italic; margin: 0; }
    """.trimIndent()
}

/**
 * The page a release note PDF is rendered from (release-notes R12): the title block, the header table with one
 * column per component, the summary, one part per included section in their order, and the final section, in the
 * colours of the suite theme; the foot of each page names the note and counts the pages.
 */
fun releaseNoteHtml(note: ReleaseNote, texts: NotePdfTexts): String = buildString {
    // A text in a string of the stylesheet: its quotes and backslashes escaped, and no end of the style element.
    fun quoted(text: String) = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("</", "<\\/")
    val title = if (note.title.length > FOOTER_TITLE_LENGTH) note.title.take(FOOTER_TITLE_LENGTH).trimEnd() + "…" else note.title
    val foot = "font-family: $PDF_FONT; font-size: 8.5pt; color: ${PRINT_COLOURS.getValue("text-2")}; vertical-align: top; padding-top: 8pt;"
    append("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"/><title>${escape(note.title)}</title>\n<style>\n")
    append("@page { size: A4; margin: 20mm 18mm 22mm 18mm;\n")
    append("  @bottom-left { content: \"${quoted(texts.name)} · ${quoted(title)}\"; $foot }\n")
    append("  @bottom-right { content: \"page \" counter(page) \" / \" counter(pages); $foot }\n}\n")
    append(style()).append("\n</style></head>\n<body>\n")
    append("<div class=\"head\">\n<p class=\"eyebrow\">${escape(texts.name)}</p>\n<h1>${escape(note.title)}</h1>\n<p class=\"subtitle\">${escape(texts.generated)}</p>\n</div>\n")
    if (note.components.isNotEmpty()) {
        append("<div class=\"card\"><table class=\"components\">\n")
        for ((index, field) in COMPONENT_FIELDS.withIndex()) {
            // The first row names the components, and the last one closes the card without a line.
            val row = listOfNotNull("first".takeIf { index == 0 }, "last".takeIf { index == COMPONENT_FIELDS.lastIndex }).joinToString(" ")
            append(if (row.isEmpty()) "<tr>" else "<tr class=\"$row\">").append("<th>${escape(texts.fields[field] ?: field)}</th>")
            for (component in note.components) append("<td>${inlineMarkdown(component[field].orEmpty())}</td>")
            append("</tr>\n")
        }
        append("</table></div>\n")
    }
    if (note.intro.isNotBlank()) append("<h2>${escape(texts.summary)}</h2>\n<div class=\"text\">${markdown(note.intro)}</div>\n")
    append("<h2>${escape(texts.details)}</h2>\n")
    val included = note.sections.filter { it.included }.sortedBy { it.order }
    if (included.isEmpty()) append("<p class=\"empty\">${escape(texts.noSection)}</p>\n")
    for (section in included) {
        val numbered = LEADING_NUMBER.find(section.heading)
        val heading = if (numbered == null) escape(section.heading) else "<span class=\"tag\">${numbered.groupValues[1]}</span> ${escape(numbered.groupValues[2])}"
        append("<div class=\"section\">\n<h3>$heading</h3>\n")
        append(if (section.body.isBlank()) "<p class=\"empty\">${escape(texts.noContent)}</p>\n" else "<div class=\"text\">${markdown(section.body)}</div>\n")
        append("</div>\n")
    }
    if (note.extra.isNotBlank()) append("<h2>${escape(texts.extra)}</h2>\n<div class=\"text\">${markdown(note.extra)}</div>\n")
    append("</body></html>\n")
}

/** [html] as a PDF (release-notes R12). jsoup reads it as a browser does: OpenHTMLtoPDF's own parser takes XHTML only. */
fun pdf(html: String): ByteArray = ByteArrayOutputStream().also {
    // The renderer logs each font it loads on the error output, where the application writes its own lines.
    XRLog.setLoggingEnabled(false)
    val builder = PdfRendererBuilder()
    // The page holds what it prints (release-notes R14): the renderer would download any other address, with no time limit.
    builder.useExternalResourceAccessControl({ address, _ -> address.startsWith("data:") }, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)
    // Only the glyphs a document uses are embedded.
    for ((face, weight, style) in FACES) builder.useFont({ ImageCounts::class.java.getResourceAsStream("/print/NotoSans-$face.ttf")!! }, "Noto Sans", weight, style, true)
    builder.withW3cDocument(W3CDom().fromJsoup(Jsoup.parse(html)), null).toStream(it).run()
}.toByteArray()

/** What became of the image references of a text (release-notes R14). */
data class ImageCounts(val found: Int = 0, val embedded: Int = 0, val unresolved: Int = 0, val failed: Int = 0, val skipped: Int = 0) {
    operator fun plus(other: ImageCounts) =
        ImageCounts(found + other.found, embedded + other.embedded, unresolved + other.unresolved, failed + other.failed, skipped + other.skipped)
}

// A Markdown image, ![caption](address "title"), and an HTML one, <img src="address">: the address is the second group.
private val MARKDOWN_IMAGE = Regex("(!\\[[^\\]]*\\]\\()(\\S+?)((?:\\s+\"[^\"]*\")?\\))")
private val HTML_IMAGE = Regex("(<img\\b[^>]*?\\bsrc=[\"'])([^\"']+)([\"'][^>]*>)", RegexOption.IGNORE_CASE)

/** The image types the PDF draws, by the end of the address they were read from. */
private val IMAGE_TYPES = mapOf("png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif", "bmp" to "image/bmp")

/**
 * [text] with each image it references embedded as a `data:` address (release-notes R14): [sources] gives the
 * addresses to try for a reference, in order, and [fetch] the bytes of one, or `null` when it fails. A reference
 * without source, without bytes or that is no image the PDF draws stays as it is. A reference met twice is read once.
 */
suspend fun embedImages(text: String, sources: (String) -> List<String>, fetch: suspend (String) -> ByteArray?): Pair<String, ImageCounts> {
    val references = (MARKDOWN_IMAGE.findAll(text) + HTML_IMAGE.findAll(text)).map { it.groupValues[2] }.toList()
    var counts = ImageCounts(found = references.size)
    val embedded = mutableMapOf<String, String>()
    for (reference in references.distinct()) {
        val times = references.count { it == reference }
        val candidates = sources(reference)
        var read: Pair<String, ByteArray>? = null
        for (candidate in candidates) {
            read = fetch(candidate)?.let { candidate to it }
            if (read != null) break
        }
        val type = read?.let { IMAGE_TYPES[it.first.substringBefore('?').substringAfterLast('.').lowercase()] }
        counts += when {
            candidates.isEmpty() -> ImageCounts(unresolved = times)
            read == null -> ImageCounts(failed = times)
            type == null -> ImageCounts(skipped = times)
            else -> ImageCounts(embedded = times).also { embedded[reference] = "data:$type;base64,${Base64.getEncoder().encodeToString(read.second)}" }
        }
    }
    fun replace(match: MatchResult) = embedded[match.groupValues[2]]?.let { match.groupValues[1] + it + match.groupValues[3] } ?: match.value
    return HTML_IMAGE.replace(MARKDOWN_IMAGE.replace(text, ::replace), ::replace) to counts
}
