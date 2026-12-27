package com.skohscripts.hermes.app

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.HttpStatusCodeContent
import io.ktor.server.request.userAgent
import io.ktor.server.response.ApplicationSendPipeline
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.jvm.javaio.copyTo
import io.ktor.utils.io.writer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.file.Path

/** The window of HERMES as the rest of the application knows it (desktop R1): tests replace it, [WebWindow] is the real one. */
interface AppWindow {
    /** What the `User-Agent` of its requests carries, drawn at each start. */
    val mark: String

    /** Whether the desktop asks for dark windows (desktop R10). */
    val dark: Boolean

    /**
     * Shows [address], whose links to other addresses go to [elsewhere]; what its engine keeps goes to [folder]. [shown]
     * is called once its first page is there, and [closed] when the person closes it. False when no window can open here.
     * Called again after a restart, the same window shows [address] and the new [closed] counts (desktop R13).
     */
    fun open(address: String, folder: Path, elsewhere: (String) -> Unit, shown: () -> Unit, closed: () -> Unit): Boolean

    /** Brings the window to the front (desktop R3). */
    fun front()

    /** Asks where to save the file [name], and has [write] write it there; nothing when the person gives up (desktop R9). */
    suspend fun save(name: String, write: suspend (OutputStream) -> Unit)
}

/** Where a link goes that the window met on the pages of [address] (desktop R8). */
internal enum class LinkGoes { STAYS, TO_THE_BROWSER, NOWHERE }

internal fun linkGoes(link: String, address: String): LinkGoes = when {
    link.startsWith(address) || link == "about:blank" -> LinkGoes.STAYS
    listOf("https://", "http://", "mailto:").any { link.startsWith(it, ignoreCase = true) } -> LinkGoes.TO_THE_BROWSER
    else -> LinkGoes.NOWHERE
}

private fun ApplicationCall.from(window: AppWindow) = window.mark in request.userAgent().orEmpty()

/** What the server does for its [window]: the files it saves (desktop R9), and its style (desktop R10). */
internal fun Application.windowSupport(window: AppWindow) {
    sendPipeline.intercept(ApplicationSendPipeline.After) { body ->
        val attachment = context.response.headers[HttpHeaders.ContentDisposition]?.let(ContentDisposition::parse)?.takeIf { it.disposition == ContentDisposition.Attachment.disposition }
        if (attachment == null || body !is OutgoingContent || !context.from(window)) return@intercept
        window.save(attachment.parameter(ContentDisposition.Parameters.FileName) ?: "hermes") { body.writeTo(it) }
        // Nothing to show: the page stays.
        proceedWith(HttpStatusCodeContent(HttpStatusCode.NoContent))
    }
    routing {
        for (sheet in listOf("tokens.css", "app.css")) get("$ASSETS/$sheet") {
            val text = asset(sheet)
            call.respondText(
                when {
                    !call.from(window) -> text
                    sheet == "app.css" -> text + asset("window/window.css")
                    // The engine does not know the setting of the desktop: the dark values lose their condition, or never
                    // apply. It reads no WOFF2: window.css has the fonts.
                    window.dark -> text.withoutFonts().replace(DARK, "@media all") + ":root { color-scheme: dark; }\n"
                    else -> text.withoutFonts().replace(DARK, "@media not all")
                },
                ContentType.Text.CSS,
            )
        }
    }
}

private const val DARK = "@media (prefers-color-scheme: dark)"

private fun String.withoutFonts() = lineSequence().filterNot { it.startsWith("@font-face") }.joinToString("\n")

private fun asset(name: String): String = AppWindow::class.java.getResource("$ASSETS/$name")!!.readText()

private suspend fun OutgoingContent.writeTo(file: OutputStream): Unit = coroutineScope {
    when (val body = this@writeTo) {
        is OutgoingContent.ByteArrayContent -> withContext(Dispatchers.IO) { file.write(body.bytes()) }
        is OutgoingContent.ReadChannelContent -> body.readFrom().copyTo(file)
        is OutgoingContent.WriteChannelContent -> writer(Dispatchers.IO) { body.writeTo(channel) }.channel.copyTo(file)
        else -> Unit
    }
}
