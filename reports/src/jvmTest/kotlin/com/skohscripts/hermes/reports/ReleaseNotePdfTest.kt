package com.skohscripts.hermes.reports

import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseNotePdfTest {
    private val texts = NotePdfTexts(
        "Release Note", "Generated on 2026-03-18", "Summary", "Details", "Additional elements", "No content for this item.", "No section is included.",
        mapOf("software" to "Software", "url" to "URL", "version" to "Version", "type" to "Type", "format" to "Format", "releaseNoteUrl" to "Release note URL", "date" to "Date"),
    )
    private val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(48, 24, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
    private val data = "data:image/png;base64,${Base64.getEncoder().encodeToString(png)}"

    private val note = ReleaseNote(
        listOf(12L), "Spring <release> & more",
        listOf(NoteSection(14, "#14 Left out", "Hidden", 0, included = false), NoteSection(13, "#13 Export", "", 2), NoteSection(12, "#12 Overview <1>", "First **bold** text.", 1)),
        intro = "What the version brings.", extra = "Thanks to everyone.",
        components = listOf(mapOf("software" to "Billing", "version" to "2.1.0", "url" to "[site](https://example.org/billing)"), mapOf("software" to "Search <2>", "version" to "1.4.0")),
    )

    private fun visible(html: String) = html.substringAfter("<body>").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * release-notes R12, R13: the page has the title block, the header table in its card with one column per component, the
     * summary, the included sections in their order, each number of a work item as a label, with the placeholder of an empty
     * one, and the final section; each page ends with the name of the note and the page count; every colour is one of the
     * light scheme of the suite theme.
     */
    @Test
    fun laysOutTheNote() {
        val html = releaseNoteHtml(note, texts)
        assertEquals(
            "Release Note Spring &lt;release&gt; &amp; more Generated on 2026-03-18 Software Billing Search &lt;2&gt; URL site Version 2.1.0 1.4.0 Type Format Release note URL Date " +
                "Summary What the version brings. Details #12 Overview &lt;1&gt; First bold text. #13 Export No content for this item. Additional elements Thanks to everyone.",
            visible(html),
        )
        for (part in listOf(
            "<div class=\"head\">\n<p class=\"eyebrow\">Release Note</p>\n<h1>Spring &lt;release&gt; &amp; more</h1>\n<p class=\"subtitle\">Generated on 2026-03-18</p>\n</div>",
            "<div class=\"card\"><table class=\"components\">\n<tr class=\"first\"><th>Software</th><td>Billing</td><td>Search &lt;2&gt;</td></tr>",
            "<tr><th>URL</th><td><a href=\"https://example.org/billing\">site</a></td><td></td></tr>", "<tr class=\"last\"><th>Date</th><td></td><td></td></tr>\n</table></div>",
            "<div class=\"section\">\n<h3><span class=\"tag\">#12</span> Overview &lt;1&gt;</h3>\n<div class=\"text\">", "<h3><span class=\"tag\">#13</span> Export</h3>\n<p class=\"empty\">No content for this item.</p>\n</div>",
            "@page { size: A4;", "@bottom-left { content: \"Release Note · Spring <release> & more\";", "@bottom-right { content: \"page \" counter(page) \" / \" counter(pages);",
            "<title>Spring &lt;release&gt; &amp; more</title>",
        )) {
            assertTrue(part in html, "missing: $part")
        }

        // The colours are those of the light scheme, by the name of their token: the stylesheet writes no other.
        val tokens = File("../wip/theme/tokens.json").readText()
        val light = Regex("\"([a-z0-9-]+)\": \\{\"light\": \"(#[0-9A-F]{6})\"").findAll(tokens).associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue(light.size > 20)
        assertEquals(light.filterValues { it.length == 7 }, PRINT_COLOURS.filterKeys { it in light })
        val used = Regex("#[0-9A-Fa-f]{3,8}\\b").findAll(html.substringAfter("<style>").substringBefore("</style>")).map { it.value }.toSet()
        assertEquals(listOf("page", "text", "text-2", "separator", "fill", "accent").map { light.getValue(it) }.toSet(), used)

        // A heading that starts with no number is printed as it is, and a "#" elsewhere is no label.
        val plain = releaseNoteHtml(note.copy(sections = listOf(NoteSection(12, "Overview of #12", "Text", 0), NoteSection(13, "#x", "Text", 1))), texts)
        assertTrue("<h3>Overview of #12</h3>" in plain && "<h3>#x</h3>" in plain)
        // The foot cuts a long title, and a title cannot end the string or the stylesheet it is written in.
        val long = releaseNoteHtml(note.copy(title = "T".repeat(59) + " then lost"), texts)
        assertTrue("@bottom-left { content: \"Release Note · ${"T".repeat(59)}…\";" in long, long.substringAfter("@bottom-left").take(120))
        assertTrue("<h1>${"T".repeat(59)} then lost</h1>" in long)
        val odd = releaseNoteHtml(note.copy(title = "Say \"hi\" \\ </style>"), texts)
        assertTrue("@bottom-left { content: \"Release Note · Say \\\"hi\\\" \\\\ <\\/style>\";" in odd, odd.substringAfter("@bottom-left").take(120))

        val bare = releaseNoteHtml(note.copy(intro = " \n", extra = "", components = emptyList(), sections = note.sections.take(1)), texts)
        assertEquals("Release Note Spring &lt;release&gt; &amp; more Generated on 2026-03-18 Details No section is included.", visible(bare))
        assertFalse("<table" in bare)
    }

    /** release-notes R13: headings, lists, bold, links, tables, code blocks, quotes and line breaks are rendered, and the HTML of a text is kept. */
    @Test
    fun rendersTheMarkdown() {
        val html = markdown(
            """
            ## Comments

            - one
            - **two**

            See [the page](https://example.org) for more
            on the next line.

            | A | B |
            |---|---|
            | 1 | 2 |

            ```
            code <here>
            ```

            > quoted

            <img src="x.png" width="10">
            """.trimIndent(),
        )
        for (part in listOf(
            "<h2>Comments</h2>", "<li>one</li>", "<li><strong>two</strong></li>", "<a href=\"https://example.org\">the page</a> for more<br />\non the next line.",
            "<table>", "<th>A</th>", "<td>2</td>", "<pre><code>code &lt;here&gt;\n</code></pre>", "<blockquote>\n<p>quoted</p>\n</blockquote>", "<img src=\"x.png\" width=\"10\">",
        )) {
            assertTrue(part in html, "missing: $part in $html")
        }
    }

    /** release-notes R13: the attributes in braces that GitLab writes right after an image are not printed, in a paragraph, a table or a link; any other brace is. */
    @Test
    fun leavesOutTheSizeOfAnImage() {
        val html = markdown(
            """
            ![shot](a.png "Title"){width=600 height=400} then text

            [![linked](b.png){width="75%"}](https://example.org) {kept} ![last](c.png) {apart}

            | A |
            |---|
            | ![cell](d.png){height=20px} |

            `![code](e.png){width=10}`
            """.trimIndent(),
        )
        for (part in listOf(
            "<img src=\"a.png\" alt=\"shot\" title=\"Title\" /> then text", "<img src=\"b.png\" alt=\"linked\" /></a> {kept} <img src=\"c.png\" alt=\"last\" /> {apart}",
            "<td><img src=\"d.png\" alt=\"cell\" /></td>", "<code>![code](e.png){width=10}</code>",
        )) {
            assertTrue(part in html, "missing: $part in $html")
        }
    }

    /** release-notes R14: while the PDF is made, no address left in a text is asked for, whatever names it; a link stays a link. */
    @Test
    fun asksNothingOfTheNetwork() {
        val asked = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") {
            asked += it.requestURI.path
            it.sendResponseHeaders(404, -1)
            it.close()
        }
        server.start()
        val host = "http://127.0.0.1:${server.address.port}"
        val text = """
            ![shot]($host/shot.png) <img src="$host/tag.png"> [the page]($host/page)

            <link rel="stylesheet" href="$host/sheet.css"><style>@import url($host/import.css);</style>
            <div style="background-image: url($host/back.png)">Framed.</div>
        """.trimIndent()
        val bytes = try {
            pdf(releaseNoteHtml(note.copy(intro = text), texts))
        } finally {
            server.stop(0)
        }
        assertEquals(emptyList(), asked)
        val links = Loader.loadPDF(bytes).use { document -> document.pages.flatMap { it.annotations }.filterIsInstance<PDAnnotationLink>().mapNotNull { (it.action as? PDActionURI)?.uri } }
        assertTrue("$host/page" in links, "$links")
    }

    /** release-notes R12, R13: the PDF has the texts of the note, the two feet of each page, the name of the note and the page with the page count, and the image of a `data:` address, without its size in braces. */
    @Test
    fun rendersThePdf() {
        val bytes = pdf(releaseNoteHtml(note.copy(intro = "## Scope\n\nWhat the version brings.", extra = "![shot]($data){width=24 height=12}\n\n" + "Filler paragraph.\n\n".repeat(120)), texts))
        assertEquals("%PDF", bytes.decodeToString(0, 4))
        Loader.loadPDF(bytes).use { document ->
            val text = PDFTextStripper().getText(document).replace(Regex("\\s+"), " ")
            assertTrue(document.numberOfPages >= 2)
            for (part in listOf(
                // The spaced capitals are read as words, by a search or a copy.
                "RELEASE NOTE", "SCOPE", "Spring <release> & more", "Generated on 2026-03-18", "Software Billing Search <2>", "Details", "#12 Overview <1>", "No content for this item.",
                "Release Note · Spring <release> & more", "page 1 / ${document.numberOfPages}", "page ${document.numberOfPages} / ${document.numberOfPages}",
            )) {
                assertTrue(part in text, "missing: $part in $text")
            }
            assertFalse("Hidden" in text || "width=" in text)
            val images = document.pages.flatMap { page -> page.resources.xObjectNames.map { page.resources.getXObject(it) }.filterIsInstance<PDImageXObject>() }
            assertEquals(listOf(48 to 24), images.map { it.width to it.height })
        }
    }

    /** release-notes R12: the text is set in the print font, embedded with its bold and its italics, and a ligature, a typographic apostrophe, Greek and Cyrillic print as written. */
    @Test
    fun embedsThePrintFont() {
        val bytes = pdf(releaseNoteHtml(note.copy(title = "Cœur d’œuvre", intro = "**Мир** and *Ωmega* and ***both***", components = emptyList()), texts))
        Loader.loadPDF(bytes).use { document ->
            val fonts = document.pages.flatMap { page -> page.resources.fontNames.map { page.resources.getFont(it) } }
            assertEquals(setOf("NotoSans-Regular", "NotoSans-Bold", "NotoSans-Italic", "NotoSans-BoldItalic"), fonts.map { it.name.substringAfter('+') }.toSet())
            assertTrue(fonts.all { it.isEmbedded })
            val text = PDFTextStripper().getText(document).replace(Regex("\\s+"), " ")
            for (part in listOf("Cœur d’œuvre", "Мир", "Ωmega", "both", "Release Note · Cœur d’œuvre", "page 1 / 1")) assertTrue(part in text, "missing: $part in $text")
        }
        // The licence travels with the files.
        assertTrue("SIL OPEN FONT LICENSE" in ImageCounts::class.java.getResource("/print/OFL.txt")!!.readText())
    }

    /** release-notes R14: a Markdown and an HTML image are embedded from the first source that answers, a reference met twice is read once, and one without source, without answer or that is no image stays. */
    @Test
    fun embedsTheImages() = runTest {
        val fetched = mutableListOf<String>()
        val text = """
            ![shot](/uploads/a.png "Title") and <img alt="x" src='https://cdn.example.org/logo.PNG?v=2' width="10">
            ![again](/uploads/a.png) ![gone](/uploads/gone.png) ![doc](/uploads/manual.pdf) ![local](images/b.png) [link](/uploads/a.png)
        """.trimIndent()
        val (result, counts) = embedImages(
            text,
            sources = { reference -> if (reference.startsWith("/uploads/")) listOf("https://api.example.org$reference", "https://web.example.org$reference") else if (reference.startsWith("http")) listOf(reference) else emptyList() },
            fetch = { address ->
                fetched += address
                png.takeIf { address == "https://web.example.org/uploads/a.png" || address.startsWith("https://cdn.example.org/") || address.endsWith("manual.pdf") }
            },
        )
        assertEquals(
            """
            ![shot]($data "Title") and <img alt="x" src='$data' width="10">
            ![again]($data) ![gone](/uploads/gone.png) ![doc](/uploads/manual.pdf) ![local](images/b.png) [link](/uploads/a.png)
            """.trimIndent(),
            result,
        )
        assertEquals(ImageCounts(found = 6, embedded = 3, unresolved = 1, failed = 1, skipped = 1), counts)
        assertEquals(
            listOf(
                "https://api.example.org/uploads/a.png", "https://web.example.org/uploads/a.png", "https://api.example.org/uploads/gone.png", "https://web.example.org/uploads/gone.png",
                "https://api.example.org/uploads/manual.pdf", "https://cdn.example.org/logo.PNG?v=2",
            ),
            fetched,
        )
        assertEquals("No image." to ImageCounts(), embedImages("No image.", { error("not asked") }, { error("not read") }))
    }
}
