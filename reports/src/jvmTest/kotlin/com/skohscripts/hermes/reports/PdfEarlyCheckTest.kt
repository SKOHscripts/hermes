package com.skohscripts.hermes.reports

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfEarlyCheckTest {
    /**
     * skeleton A2: OpenHTMLtoPDF renders a release-note-like page with a PNG in a `data:` URI; the PDF has a page or
     * more and exactly one image of the PNG's size. With HERMES_PDF_SAMPLE, the sample is rendered to
     * reports/build/pdf-sample.pdf for the owner's comparison.
     */
    @Test
    fun rendersEmbeddedDataImage() {
        val image = BufferedImage(48, 24, BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0 until width) for (y in 0 until height) setRGB(x, y, if (x < width / 2) 0x1f4e79 else 0xd9e2ec)
        }
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val html = """
            <!DOCTYPE html>
            <html lang="en"><head><meta charset="utf-8"/><title>Release 1.2.0</title>
            <style>table { border-collapse: collapse; } th, td { border: 1px solid #888; padding: 2px 6px; }</style></head>
            <body>
            <h1>Release 1.2.0 of the example product</h1>
            <h2>Changes</h2>
            <table><thead><tr><th>#</th><th>Title</th><th>State</th></tr></thead>
            <tbody><tr><td>1</td><td>Read the work items of a project</td><td>closed</td></tr>
            <tr><td>2</td><td>List them on a page</td><td>closed</td></tr></tbody></table>
            <h2>Screenshot</h2>
            <p><img src="data:image/png;base64,${Base64.getEncoder().encodeToString(png)}" alt="Screenshot"/></p>
            </body></html>
        """.trimIndent()

        Loader.loadPDF(render(html, null)).use { pdf ->
            assertTrue(pdf.numberOfPages >= 1)
            val images = pdf.pages.flatMap { page ->
                page.resources.xObjectNames.map { page.resources.getXObject(it) }.filterIsInstance<PDImageXObject>()
            }
            assertEquals(listOf(48 to 24), images.map { it.width to it.height })
        }

        System.getenv("HERMES_PDF_SAMPLE")?.let { sample ->
            val source = File(sample)
            val output = File("build/pdf-sample.pdf")
            output.writeBytes(render(source.readText(), source.absoluteFile.parentFile.toURI().toString()))
            println("PDF of $sample written to ${output.absolutePath}")
        }
    }

    // jsoup reads HTML as browsers do: OpenHTMLtoPDF's own parser takes only XHTML, and the reference exports HTML.
    private fun render(html: String, baseUri: String?): ByteArray = ByteArrayOutputStream().also {
        PdfRendererBuilder().withW3cDocument(W3CDom().fromJsoup(Jsoup.parse(html)), baseUri).toStream(it).run()
    }.toByteArray()
}
