package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.desktop.OLD_ICON
import com.skohscripts.hermes.core.desktop.WINDOW_CLASS
import com.skohscripts.hermes.core.desktop.desktopEntry
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.p
import kotlinx.html.section
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.html.id

/** What the applications menu opens (desktop R5): nothing of HERMES, this copy of it, or another one. */
internal enum class EntryState { NONE, THIS_COPY, OTHER_COPY }

/** The entry of HERMES in the applications menu (desktop R5): what a system does its own way is behind it (#305 for macOS and Windows). */
internal interface MenuEntry {
    fun state(): EntryState

    /** Writes the entry of this copy, in the place of one that opens another; throws [IOException]. */
    fun create()

    /** Deletes what HERMES wrote, and nothing else; throws [IOException]. */
    fun remove()
}

/** The entry of the copy that the launcher [appPath] started; `null` outside an application image, and on a system that has none yet. */
internal fun menuEntry(appPath: Path?, env: Map<String, String>): MenuEntry? =
    if (appPath != null && System.getProperty("os.name").startsWith("Linux")) LinuxEntry(appPath, dataDirectory(env).parent) else null

/** The desktop entry of [launcher] in the [home] of the user's data (desktop R12). */
internal class LinuxEntry(launcher: Path, private val home: Path) : MenuEntry {
    private val file = home.resolve("applications/hermes.desktop")

    // jpackage puts the icon in the image: it follows the copy.
    private val text = desktopEntry("$launcher", "${launcher.resolveSibling("../lib/hermes.png").normalize()}")
    private val command = text.lines().first { it.startsWith("Exec=") }

    /** The lines of the entry when HERMES wrote it, which the window class says: another application may have the name. */
    private fun written(): List<String>? = runCatching { Files.readAllLines(file) }.getOrNull()?.takeIf { "StartupWMClass=$WINDOW_CLASS" in it }

    override fun state(): EntryState {
        val lines = written() ?: return EntryState.NONE
        // Whoever added an option to the command still opens this copy.
        return if (lines.any { it == command || it.startsWith("$command ") }) EntryState.THIS_COPY else EntryState.OTHER_COPY
    }

    override fun create() {
        val before = written()
        if (before == null && Files.exists(file)) throw IOException(message("menuEntry.taken", "$file"))
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        file.toFile().setExecutable(true)
        before?.let(::removeOldIcon)
    }

    override fun remove() {
        val before = written() ?: return
        Files.delete(file)
        removeOldIcon(before)
    }

    /** Until 0.7.0 the entry named an icon of the theme, which HERMES wrote with it. */
    private fun removeOldIcon(entry: List<String>) {
        if ("Icon=$OLD_ICON" in entry) Files.deleteIfExists(home.resolve("icons/hicolor/scalable/apps/$OLD_ICON.svg"))
    }
}

/** What the pages say and do of the [entry] of the menu (desktop R5); the refusal is kept in [store]. */
internal class MenuOffer(val entry: MenuEntry, private val store: LocalStore) {
    var refused: Boolean
        get() = store.setting("", "", "menuEntryRefused") == "true"
        set(value) = store.saveSetting("", "", "menuEntryRefused", "$value")

    /** What the home page proposes to change for [call], or `null`. The menu is the one of this machine: another has nothing to add. */
    suspend fun proposed(call: ApplicationCall): EntryState? = withContext(Dispatchers.IO) {
        val viewer = call.viewer
        if (fromAnotherMachine(call) || (viewer != null && Permission.OWN_SETTINGS !in viewer.permissions) || refused) null else entry.state().takeIf { it != EntryState.THIS_COPY }
    }
}

/** The form that sends one of [actions], each with its name; [from] is the page that it comes back to. */
private fun FlowContent.menuForm(from: String, vararg actions: Pair<String, String>) = form(action = "/settings/menu-entry", method = FormMethod.post) {
    hiddenInput(name = "from") { value = from }
    p("actions") {
        for ((action, name) in actions) {
            button(type = ButtonType.submit, name = "do", classes = MAIN_BUTTON.takeIf { from == "/" && action == "create" }) {
                value = action
                +message(name)
            }
        }
    }
}

private fun createName(state: EntryState) = if (state == EntryState.NONE) "menuEntry.add" else "menuEntry.update"

/** The banner of the home page that proposes the entry (desktop R5). */
internal fun FlowContent.menuProposal(state: EntryState) = section("card") {
    p { +message(if (state == EntryState.NONE) "menuEntry.propose" else "menuEntry.proposeUpdate") }
    menuForm("/", "create" to createName(state), "refuse" to "menuEntry.refuse")
}

private fun said(state: EntryState) = message(
    when (state) {
        EntryState.NONE -> "menuEntry.none"
        EntryState.THIS_COPY -> "menuEntry.thisCopy"
        EntryState.OTHER_COPY -> "menuEntry.otherCopy"
    },
)

/** The part of the settings page about the entry (desktop R5): what the menu opens, and what changes it. */
internal fun FlowContent.menuSettings(state: EntryState) {
    h2 {
        id = "menu-entry"
        +message("menuEntry.heading")
    }
    p { +said(state) }
    menuForm(
        "/settings",
        *listOfNotNull(
            ("create" to createName(state)).takeIf { state != EntryState.THIS_COPY },
            ("remove" to "menuEntry.remove").takeIf { state != EntryState.NONE },
        ).toTypedArray(),
    )
}

/** `POST /settings/menu-entry` (desktop R5): creates or removes the entry, or keeps that it was refused. */
internal fun Application.menuEntryRoute(offer: MenuOffer, notice: Notice) {
    routing {
        post("/settings/menu-entry") {
            if (call.fromAnotherSite() || fromAnotherMachine(call)) return@post call.respond(HttpStatusCode.Forbidden)
            val fields = call.receiveParameters()
            val action = fields["do"]
            if (action !in setOf("create", "remove", "refuse")) return@post call.respond(HttpStatusCode.BadRequest)
            try {
                withContext(Dispatchers.IO) {
                    when (action) {
                        "create" -> offer.entry.create()
                        "remove" -> offer.entry.remove()
                    }
                    // An entry that was just removed is not proposed again.
                    offer.refused = action != "create"
                    notice.set(if (action == "refuse") message("menuEntry.refused") else said(offer.entry.state()))
                }
            } catch (e: IOException) {
                notice.set(message("menuEntry.failed", e.message ?: e::class.java.simpleName), failed = true)
            }
            call.seeOther(if (fields["from"] == "/") "/" else "/settings")
        }
    }
}
