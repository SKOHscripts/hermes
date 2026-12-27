package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.desktop.WINDOW_CLASS
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.image.Image
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import javafx.stage.FileChooser
import javafx.stage.Screen
import javafx.stage.Stage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

/** The window of HERMES drawn by JavaFX (desktop R1, R8, R9, R11; decision 0023). No other file names JavaFX: without a window, none of it loads. */
internal class WebWindow : AppWindow {
    override val mark = "HERMES-window/${UUID.randomUUID()}"
    private lateinit var stage: Stage
    private lateinit var engine: WebEngine

    /** The pages of the HERMES that runs, and what stops it: a restart brings others (desktop R13). */
    @Volatile
    private var site = ""

    @Volatile
    private var closed: () -> Unit = {}

    /** Where the last file went, first the folder of the downloads. */
    private var folder: Path? = null

    // shortcut: the portal of the Linux desktops only; macOS and Windows have settings of their own (#305).
    override val dark: Boolean by lazy {
        "uint32 1" in said(
            "gdbus", "call", "--session", "--timeout", "2", "--dest", "org.freedesktop.portal.Desktop", "--object-path", "/org/freedesktop/portal/desktop",
            "--method", "org.freedesktop.portal.Settings.Read", "org.freedesktop.appearance", "color-scheme",
        )
    }

    override fun open(address: String, folder: Path, elsewhere: (String) -> Unit, shown: () -> Unit, closed: () -> Unit): Boolean {
        site = address.substringBeforeLast('/') + "/"
        this.closed = closed
        if (!::stage.isInitialized) return first(address, folder, elsewhere, shown)
        // Closed while HERMES restarted: it stops, as it would have.
        Platform.runLater { if (stage.isShowing) engine.load(address) else closed() }
        return true
    }

    private fun first(address: String, folder: Path, elsewhere: (String) -> Unit, shown: () -> Unit): Boolean = try {
        // Both would go to the home directory otherwise: the native libraries of a run out of the image, and the storage of the pages.
        System.setProperty("javafx.cachedir", "${folder.resolve("native")}")
        LOG.level = Level.SEVERE
        val opened = CompletableFuture<Unit>()
        Platform.startup {
            try {
                show(address, folder, elsewhere, shown)
                opened.complete(Unit)
            } catch (e: Throwable) {
                opened.completeExceptionally(e)
            }
        }
        opened.get(START_SECONDS, TimeUnit.SECONDS)
        true
    } catch (e: Exception) {
        false // no display, or a toolkit that does not start
    } catch (e: LinkageError) {
        false // a library of the system is missing
    }

    private fun show(address: String, folder: Path, elsewhere: (String) -> Unit, shown: () -> Unit) {
        // Closing the window asks HERMES to stop, which ends the toolkit with it.
        Platform.setImplicitExit(false)
        // The class of the window, which the desktop entry names (desktop R5).
        com.sun.glass.ui.Application.GetApplication().name = WINDOW_CLASS
        val view = WebView()
        engine = view.engine
        engine.userDataDirectory = folder.resolve("pages").toFile()
        engine.userAgent = "${engine.userAgent} $mark"
        engine.locationProperty().addListener { _, _, link ->
            if (link.isNullOrEmpty()) return@addListener
            val goes = linkGoes(link, site)
            if (goes == LinkGoes.STAYS) return@addListener
            // Before the engine asks for it: the page that holds the link stays.
            Platform.runLater { engine.loadWorker.cancel() }
            if (goes == LinkGoes.TO_THE_BROWSER) elsewhere(link)
        }
        var first = true
        engine.loadWorker.stateProperty().addListener { _, _, state ->
            if (state != Worker.State.SUCCEEDED || !first) return@addListener
            first = false
            shown()
        }
        val screen = Screen.getPrimary().visualBounds
        val scene = Scene(view, minOf(WIDTH, screen.width), minOf(HEIGHT, screen.height))
        scene.addEventFilter(KeyEvent.KEY_PRESSED) { key ->
            when (windowKey(key.code, key.text, key.isShortcutDown, key.isAltDown)) {
                WindowKey.LARGER -> view.zoom = (view.zoom * ZOOM_STEP).coerceAtMost(ZOOM_MOST)
                WindowKey.SMALLER -> view.zoom = (view.zoom / ZOOM_STEP).coerceAtLeast(ZOOM_LEAST)
                WindowKey.USUAL_SIZE -> view.zoom = 1.0
                WindowKey.RELOAD -> engine.reload()
                WindowKey.BACK -> if (engine.history.currentIndex > 0) engine.history.go(-1)
                WindowKey.FORWARD -> if (engine.history.currentIndex < engine.history.entries.size - 1) engine.history.go(1)
                null -> return@addEventFilter
            }
            key.consume()
        }
        stage = Stage()
        stage.scene = scene
        stage.icons += Image(AppWindow::class.java.getResourceAsStream("/logo.png"))
        stage.title = "HERMES"
        engine.titleProperty().addListener { _, _, title -> if (!title.isNullOrEmpty()) stage.title = title }
        stage.setOnCloseRequest { closed() }
        stage.show()
        view.requestFocus()
        engine.load(address)
    }

    override fun front() = Platform.runLater {
        stage.isIconified = false
        stage.show()
        stage.toFront()
        stage.requestFocus()
    }

    override suspend fun save(name: String, write: suspend (OutputStream) -> Unit) {
        val first = folder ?: withContext(Dispatchers.IO) { downloads() }
        val chosen = CompletableDeferred<Path?>()
        Platform.runLater {
            val dialog = FileChooser()
            dialog.title = message("window.save.title")
            dialog.initialFileName = name
            // The dialog refuses a folder that is not there.
            dialog.initialDirectory = first.toFile().takeIf { it.isDirectory }
            chosen.complete(dialog.showSaveDialog(stage)?.toPath())
        }
        val file = chosen.await() ?: return
        folder = file.parent
        try {
            withContext(Dispatchers.IO) { replaced(file, write) }
        } catch (e: IOException) {
            Platform.runLater { Alert(Alert.AlertType.ERROR, message("window.save.failed", file, e.message ?: e::class.java.simpleName)).apply { initOwner(stage) }.show() }
        }
    }

    private companion object {
        const val WIDTH = 1280.0
        const val HEIGHT = 900.0
        const val START_SECONDS = 20L
        const val ZOOM_STEP = 1.1
        const val ZOOM_MOST = 3.0
        const val ZOOM_LEAST = 0.5

        /** Held here: a logger that nothing holds forgets its level. JavaFX warns that it runs from the class path, as in the image. */
        val LOG: Logger = Logger.getLogger("javafx")
    }
}

/** What a key of the window does (desktop R11). */
internal enum class WindowKey { LARGER, SMALLER, USUAL_SIZE, RELOAD, BACK, FORWARD }

/** What the key [code], which types [text], does with [shortcut], Ctrl on Linux, or [alt] held; null for a key of the page. */
internal fun windowKey(code: KeyCode, text: String, shortcut: Boolean, alt: Boolean): WindowKey? = when {
    shortcut && code in listOf(KeyCode.PLUS, KeyCode.EQUALS, KeyCode.ADD) -> WindowKey.LARGER
    shortcut && code in listOf(KeyCode.MINUS, KeyCode.SUBTRACT) -> WindowKey.SMALLER
    // The key 0 of a French keyboard types an "à", which has no code.
    shortcut && (code in listOf(KeyCode.DIGIT0, KeyCode.NUMPAD0) || text == "à") -> WindowKey.USUAL_SIZE
    code == KeyCode.F5 || shortcut && code == KeyCode.R -> WindowKey.RELOAD
    alt && code == KeyCode.LEFT -> WindowKey.BACK
    alt && code == KeyCode.RIGHT -> WindowKey.FORWARD
    else -> null
}

/** What [command] prints; nothing when it is not there, fails, or takes more than three seconds. */
private fun said(vararg command: String): String = try {
    val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    if (process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0) process.inputReader().readText().trim() else "".also { process.destroy() }
} catch (e: IOException) {
    ""
}

/** The folder of the downloads: the one the Linux desktop names in the language of the person, or the usual one. */
private fun downloads(): Path = said("xdg-user-dir", "DOWNLOAD").takeIf { it.isNotEmpty() }?.let(Path::of) ?: Path.of(System.getProperty("user.home"), "Downloads")

/** Writes [file] by [write], beside it first: a copy that fails leaves what was there before, and nothing of its own (desktop R9). */
internal suspend fun replaced(file: Path, write: suspend (OutputStream) -> Unit) {
    val part = file.resolveSibling(".hermes-${UUID.randomUUID()}.part")
    try {
        Files.newOutputStream(part).use { write(it) }
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(part)
    }
}
