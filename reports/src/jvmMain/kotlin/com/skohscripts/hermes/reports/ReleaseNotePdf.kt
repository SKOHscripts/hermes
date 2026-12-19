package com.skohscripts.hermes.reports

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder
import com.openhtmltopdf.util.XRLog
import com.skohscripts.hermes.core.releasenotes.COMPONENT_FIELDS
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import org.commonmark.ext.gfm.tables.TablesExtension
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
private val PARSER = Parser.builder().extensions(EXTENSIONS).build()

// A line end inside a paragraph is a line break, as the reference prints it (REL-20).
private val RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).softbreak("<br />\n").build()

/** [text], Markdown, as HTML (release-notes R13); the HTML it holds is kept as it is. */
fun markdown(text: String): String = RENDERER.render(PARSER.parse(text))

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

private val STYLE = """
    body { font-family: $PDF_FONT; font-size: 10.5pt; line-height: 1.4; }
    h1 { font-size: 20pt; margin: 0; }
    .subtitle { color: #555; margin: 2pt 0 14pt 0; }
    h2 { font-size: 14pt; border-bottom: 1px solid #888; padding-bottom: 2pt; margin-top: 18pt; }
    h3 { font-size: 12pt; margin-top: 14pt; }
    .text h1, .text h2, .text h3, .text h4 { font-size: 11pt; border: 0; margin-top: 8pt; }
    table { border-collapse: collapse; width: 100%; margin: 8pt 0; }
    th, td { border: 1px solid #888; padding: 3pt 6pt; text-align: left; vertical-align: top; }
    img { max-width: 100%; }
    pre { background: #f2f2f2; padding: 6pt; white-space: pre-wrap; }
    blockquote { border-left: 3px solid #888; margin-left: 0; padding-left: 8pt; color: #444; }
    .empty { color: #777; font-style: italic; }
""".trimIndent()

/**
 * The page a release note PDF is rendered from (release-notes R12): the title block, the header table with one
 * column per component, the summary, one part per included section in their order, and the final section.
 */
fun releaseNoteHtml(note: ReleaseNote, texts: NotePdfTexts): String = buildString {
    val footer = texts.name.replace("\\", "\\\\").replace("\"", "\\\"")
    append("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"/><title>${escape(note.title)}</title>\n<style>\n")
    append("@page { size: A4; margin: 20mm 18mm 22mm 18mm; @bottom-center { content: \"$footer - page \" counter(page) \" / \" counter(pages); font-family: $PDF_FONT; font-size: 9pt; color: #555; } }\n")
    append(STYLE).append("\n</style></head>\n<body>\n")
    append("<h1>${escape(note.title)}</h1>\n<p class=\"subtitle\">${escape(texts.generated)}</p>\n")
    if (note.components.isNotEmpty()) {
        append("<table class=\"components\">\n")
        for (field in COMPONENT_FIELDS) {
            append("<tr><th>${escape(texts.fields[field] ?: field)}</th>")
            for (component in note.components) append("<td>${inlineMarkdown(component[field].orEmpty())}</td>")
            append("</tr>\n")
        }
        append("</table>\n")
    }
    if (note.intro.isNotBlank()) append("<h2>${escape(texts.summary)}</h2>\n<div class=\"text\">${markdown(note.intro)}</div>\n")
    append("<h2>${escape(texts.details)}</h2>\n")
    val included = note.sections.filter { it.included }.sortedBy { it.order }
    if (included.isEmpty()) append("<p class=\"empty\">${escape(texts.noSection)}</p>\n")
    for (section in included) {
        append("<h3>${escape(section.heading)}</h3>\n")
        append(if (section.body.isBlank()) "<p class=\"empty\">${escape(texts.noContent)}</p>\n" else "<div class=\"text\">${markdown(section.body)}</div>\n")
    }
    if (note.extra.isNotBlank()) append("<h2>${escape(texts.extra)}</h2>\n<div class=\"text\">${markdown(note.extra)}</div>\n")
    append("</body></html>\n")
}

/** [html] as a PDF (release-notes R12). jsoup reads it as a browser does: OpenHTMLtoPDF's own parser takes XHTML only. */
fun pdf(html: String): ByteArray = ByteArrayOutputStream().also {
    // The renderer logs each font it loads on the error output, where the application writes its own lines.
    XRLog.setLoggingEnabled(false)
    val builder = PdfRendererBuilder()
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
