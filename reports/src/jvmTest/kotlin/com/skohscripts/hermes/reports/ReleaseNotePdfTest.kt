package com.skohscripts.hermes.reports

import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import kotlinx.coroutines.test.runTest
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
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

    /** release-notes R12, R13: the page has the title block, the header table with one column per component, the summary, the included sections in their order with the placeholder of an empty one, and the final section. */
    @Test
    fun laysOutTheNote() {
        val html = releaseNoteHtml(note, texts)
        assertEquals(
            "Spring &lt;release&gt; &amp; more Generated on 2026-03-18 Software Billing Search &lt;2&gt; URL site Version 2.1.0 1.4.0 Type Format Release note URL Date " +
                "Summary What the version brings. Details #12 Overview &lt;1&gt; First bold text. #13 Export No content for this item. Additional elements Thanks to everyone.",
            visible(html),
        )
        assertTrue("<tr><th>URL</th><td><a href=\"https://example.org/billing\">site</a></td><td></td></tr>" in html)
        assertTrue("@page { size: A4;" in html && "content: \"Release Note - page \" counter(page) \" / \" counter(pages);" in html)
        assertTrue("<title>Spring &lt;release&gt; &amp; more</title>" in html)

        val bare = releaseNoteHtml(note.copy(intro = " \n", extra = "", components = emptyList(), sections = note.sections.take(1)), texts)
        assertEquals("Spring &lt;release&gt; &amp; more Generated on 2026-03-18 Details No section is included.", visible(bare))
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

    /** release-notes R12: the PDF has the texts of the note, the footer with the page and the page count, and the image of a `data:` address. */
    @Test
    fun rendersThePdf() {
        val bytes = pdf(releaseNoteHtml(note.copy(extra = "![shot]($data)\n\n" + "Filler paragraph.\n\n".repeat(120)), texts))
        assertEquals("%PDF", bytes.decodeToString(0, 4))
        Loader.loadPDF(bytes).use { document ->
            val text = PDFTextStripper().getText(document).replace(Regex("\\s+"), " ")
            assertTrue(document.numberOfPages >= 2)
            for (part in listOf("Spring <release> & more", "Generated on 2026-03-18", "Software Billing Search <2>", "Details", "#12 Overview <1>", "No content for this item.", "Release Note - page 1 / ${document.numberOfPages}")) {
                assertTrue(part in text, "missing: $part")
            }
            assertFalse("Hidden" in text)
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
            for (part in listOf("Cœur d’œuvre", "Мир", "Ωmega", "both", "Release Note - page 1 / 1")) assertTrue(part in text, "missing: $part in $text")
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
