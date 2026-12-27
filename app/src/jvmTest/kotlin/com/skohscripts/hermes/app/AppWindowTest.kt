package com.skohscripts.hermes.app

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import javafx.scene.input.KeyCode
import java.io.IOException
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AppWindowTest {
    private suspend fun HttpClient.asWindow(address: String, window: AppWindow): HttpResponse = get(address) { header(HttpHeaders.UserAgent, "Engine/1.0 ${window.mark}") }

    /** desktop R8: a page of HERMES stays in the window; a link to the web or to a mail goes to the browser, an address that only looks like HERMES's too; any other goes nowhere. */
    @Test
    fun sendsOtherAddressesToTheBrowser() {
        val address = "http://127.0.0.1:8003/"
        for (own in listOf(address, "${address}work-items?state=open#5", "about:blank")) assertEquals(LinkGoes.STAYS, linkGoes(own, address), own)
        for (other in listOf("https://gitlab.example.org/-/issues/5", "HTTP://example.org", "mailto:ana@example.org", "http://127.0.0.1:80031/", "http://127.0.0.1:8004/", "http://127.0.0.1:8003@example.org/")) {
            assertEquals(LinkGoes.TO_THE_BROWSER, linkGoes(other, address), other)
        }
        for (none in listOf("file:///etc/passwd", "javascript:alert(1)", "smb://example.org/x", "data:text/html,x", "x-scheme:y")) assertEquals(LinkGoes.NOWHERE, linkGoes(none, address), none)
    }

    /** desktop R9: the window saves each file whole under its name, whatever the way the page sends it, and gets no content, so that its page stays; another browser gets the file; every download of the demo passes; a copy that fails leaves what was there. */
    @Test
    fun savesTheFilesOfAPage() = runTest {
        val window = FakeWindow()
        val large = ByteArray(300_000) { (it % 251).toByte() }
        testApplication {
            application {
                windowSupport(window)
                routing {
                    get("/bytes") {
                        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"a b.bin\"")
                        call.respondBytes(large)
                    }
                    post("/stream") {
                        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"stream.gz\"")
                        call.respondOutputStream(ContentType.Application.OctetStream) { write(large) }
                    }
                    get("/page") { call.respondText("page") }
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.asWindow("/bytes", window).status)
            assertEquals(HttpStatusCode.NoContent, client.post("/stream") { header(HttpHeaders.UserAgent, window.mark) }.status)
            assertEquals(setOf("a b.bin", "stream.gz"), window.saved.keys)
            window.saved.values.forEach { assertContentEquals(large, it) }
            window.saved.clear()
            assertEquals("page", client.asWindow("/page", window).bodyAsText())
            assertContentEquals(large, client.get("/bytes").readRawBytes())
            assertEquals(emptyMap(), window.saved)
        }

        val env = inClear(mapOf("XDG_DATA_HOME" to "${createTempDirectory("window-data")}")) + DISPLAY
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), {}, {}, Machine(appPath = null, window = { window }) { }) { null })
        try {
            HttpClient().use { client ->
                val at = "http://127.0.0.1:${running.port}"
                for ((page, name) in mapOf("/work-items.csv" to "work-items.csv", "/links/export.csv" to "priorities.csv", "/links/export.pdf" to "priorities.pdf", "/links/export.xlsx" to "priorities.xlsx", "/roles/export.json" to "roles.json")) {
                    assertEquals(HttpStatusCode.NoContent, client.asWindow("$at$page", window).status, page)
                    val file = client.get("$at$page")
                    assertTrue("attachment" in file.headers[HttpHeaders.ContentDisposition].orEmpty(), page)
                    // The two others hold the time they were made.
                    if (name.endsWith(".csv") || name.endsWith(".json")) assertContentEquals(file.readRawBytes(), window.saved.getValue(name), page) else assertEquals(file.readRawBytes().take(4), window.saved.getValue(name).take(4), page)
                }
            }
        } finally {
            running.stop()
        }

        val file = createTempDirectory("window-save").resolve("kept.csv")
        replaced(file) { it.write("first".toByteArray()) }
        assertFailsWith<IOException> {
            replaced(file) {
                it.write("half".toByteArray())
                throw IOException("disk full")
            }
        }
        assertEquals("first", Files.readString(file))
        assertEquals(listOf(file), Files.list(file.parent).use { it.toList() })
        assertFailsWith<IOException> { replaced(file.resolveSibling("absent/file.csv")) { } }
    }

    /** desktop R11, systems R9: the keys of the zoom, on the main keyboard, a French one and the keypad, those of the reload, back and forward, which macOS has its own way; without Ctrl or Alt they are the page's. */
    @Test
    fun readsTheKeys() {
        fun ctrl(code: KeyCode, text: String = "") = windowKey(code, text, shortcut = true, alt = false)
        for (code in listOf(KeyCode.PLUS, KeyCode.EQUALS, KeyCode.ADD)) assertEquals(WindowKey.LARGER, ctrl(code), "$code")
        for (code in listOf(KeyCode.MINUS, KeyCode.SUBTRACT)) assertEquals(WindowKey.SMALLER, ctrl(code), "$code")
        for (code in listOf(KeyCode.DIGIT0, KeyCode.NUMPAD0)) assertEquals(WindowKey.USUAL_SIZE, ctrl(code), "$code")
        assertEquals(WindowKey.USUAL_SIZE, ctrl(KeyCode.UNDEFINED, "à"))
        assertEquals(WindowKey.RELOAD, ctrl(KeyCode.R))
        assertEquals(WindowKey.RELOAD, windowKey(KeyCode.F5, "", shortcut = false, alt = false))
        val arrows = listOf(KeyCode.LEFT, KeyCode.RIGHT)
        val brackets = listOf(KeyCode.OPEN_BRACKET, KeyCode.CLOSE_BRACKET)
        for (os in Os.entries) {
            val (back, others) = if (os == Os.MACOS) brackets to arrows else arrows to brackets
            fun keys(codes: List<KeyCode>, shortcut: Boolean) = codes.map { windowKey(it, "", shortcut, alt = !shortcut, os) }
            assertEquals(listOf(WindowKey.BACK, WindowKey.FORWARD), keys(back, shortcut = os == Os.MACOS), "$os")
            for (shortcut in listOf(true, false)) assertEquals(listOf(null, null), keys(others, shortcut), "$os")
        }
        for (code in listOf(KeyCode.PLUS, KeyCode.MINUS, KeyCode.DIGIT0, KeyCode.R, KeyCode.LEFT, KeyCode.RIGHT, KeyCode.A)) assertNull(windowKey(code, "", shortcut = false, alt = false), "$code")
        assertNull(windowKey(KeyCode.UNDEFINED, "à", shortcut = false, alt = false))
        assertNull(ctrl(KeyCode.C))
    }

    private val DARK_SCHEME = "\n:root { color-scheme: dark; }"

    private suspend fun ApplicationTestBuilder.sheets(window: FakeWindow): Map<String, String> {
        application {
            themeAssets()
            windowSupport(window)
        }
        return STYLESHEETS.associateWith { client.asWindow("/assets/$it", window).bodyAsText() }
    }

    /** desktop R10: the window has the dark values of the theme on a dark desktop, and never on a light one, whatever its engine says; fonts that its engine reads, all served; and the stylesheets of a browser are the files of the theme. */
    @Test
    fun givesTheWindowItsStyle() {
        val served = STYLESHEETS.associateWith { AppWindow::class.java.getResource("/assets/$it")!!.readText() }
        testApplication {
            val dark = sheets(FakeWindow(dark = true))
            val tokens = dark.getValue("tokens.css")
            assertTrue("@media all {" in tokens && DARK_SCHEME in tokens && "prefers-color-scheme" !in tokens, tokens.takeLast(300))
            // The dark page is the theme's.
            val page = Regex("--page: (#\\w+)").findAll(tokens).map { it.groupValues[1] }.toList()
            assertEquals(Regex("--page: (#\\w+)").findAll(served.getValue("tokens.css")).map { it.groupValues[1] }.toList(), page)
            assertFalse("woff2" in dark.values.joinToString(), "a format the engine does not read")
            assertEquals(served.getValue("theme.css"), dark["theme.css"])
            val fonts = Regex("url\\(\"([^\"]+)\"\\)").findAll(dark.getValue("app.css")).map { it.groupValues[1] }.toList()
            assertEquals(6, fonts.size, "$fonts")
            // TrueType: the first four bytes are the version 1.0.
            for (font in fonts) assertEquals(listOf<Byte>(0, 1, 0, 0), client.get("/assets/$font").readRawBytes().take(4), font)
            for ((sheet, text) in served) {
                val answer = client.get("/assets/$sheet") { header(HttpHeaders.UserAgent, "Browser/1.0") }
                assertEquals(text, answer.bodyAsText(), sheet)
                assertEquals("text/css", answer.headers[HttpHeaders.ContentType]?.substringBefore(';'), sheet)
            }
        }
        testApplication {
            val tokens = sheets(FakeWindow()).getValue("tokens.css")
            assertTrue("@media not all {" in tokens && "prefers-color-scheme" !in tokens && DARK_SCHEME !in tokens, tokens.takeLast(300))
        }
    }
}
