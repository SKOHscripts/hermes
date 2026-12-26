package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.desktop.APP_BROWSERS
import com.skohscripts.hermes.core.desktop.WINDOW_CLASS
import com.skohscripts.hermes.core.desktop.appBrowser
import com.skohscripts.hermes.core.desktop.desktopEntry
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.html.body
import kotlinx.html.h1
import kotlinx.html.p
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * What a launch asks of the machine (desktop R1, R5): the launcher of the application image that started it,
 * `null` outside an image, its [window], and starting a program, apart from this one; then waiting the seconds of a wrong
 * passphrase, and reading a passphrase on the terminal, without echo (encryption R3, R5). Tests replace them.
 */
class Machine(
    val appPath: Path? = System.getProperty("jpackage.app-path")?.let(Path::of),
    val wait: suspend (Int) -> Unit = { seconds -> delay(seconds * 1000L) },
    // A pipe is read as it comes.
    val readPassphrase: () -> CharArray? = { System.console()?.readPassword("Passphrase: ") ?: readlnOrNull()?.toCharArray() },
    val window: () -> AppWindow = ::WebWindow,
    val start: (List<String>) -> Unit = { command ->
        ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    },
)

private fun installed(name: String, env: Map<String, String>): Boolean =
    env["PATH"].orEmpty().split(File.pathSeparator).any { it.isNotEmpty() && Files.isExecutable(Path.of(it, name)) }

private fun Machine.started(command: List<String>): Boolean = try {
    start(command)
    true
} catch (e: IOException) {
    false
}

/** Opens [file] or an address with what the desktop opens it with. */
internal fun Machine.open(what: String): Boolean = started(listOf("xdg-open", what))

/** Whether the start of the command line [args] opens a window (desktop R1, R2). */
internal fun withWindow(args: List<String>, env: Map<String, String>): Boolean {
    if (args.firstOrNull() in setOf("token", "import", "shadow") || args.any { it in setOf("--no-window", "--version", "--check-keyring") }) return false
    if (!env["HERMES_NO_BROWSER"].isNullOrEmpty()) return false
    // Linux says by these whether there is a display; macOS and Windows have one.
    return !System.getProperty("os.name").startsWith("Linux") || listOf("DISPLAY", "WAYLAND_DISPLAY").any { !env[it].isNullOrEmpty() }
}

/**
 * Opens [address] in [window], or in a browser when there is none or it does not open (desktop R1, R2); true when the
 * window did.
 */
internal fun openWindow(address: String, env: Map<String, String>, dataFolder: Path, machine: Machine, window: AppWindow?, shown: () -> Unit, closed: () -> Unit): Boolean {
    if (window != null && window.open(address, dataFolder.resolve("window"), { machine.open(it) }, shown, closed)) return true
    openBrowser(address, env, dataFolder, machine)
    return false
}

/** The browser that `HERMES_BROWSER` asks for instead of the window of HERMES (desktop R2). */
internal fun forcedBrowser(env: Map<String, String>): String? = env["HERMES_BROWSER"]?.takeIf { it.isNotEmpty() }

/** Opens [address] in a browser started as an application, or else in the default browser (desktop R2). Never throws: a start does not fail for its window. */
internal fun openBrowser(address: String, env: Map<String, String>, dataFolder: Path, machine: Machine) {
    val forced = forcedBrowser(env)
    val browser = if (forced != null && '/' in forced) {
        forced.takeIf { Files.isExecutable(Path.of(it)) }
    } else {
        appBrowser(forced, (APP_BROWSERS + listOfNotNull(forced)).filter { installed(it, env) })
    }
    val window = browser?.let { listOf(it, "--user-data-dir=${dataFolder.resolve("browser")}", "--class=$WINDOW_CLASS", "--no-first-run", "--app=$address") }
    if (window == null || !machine.started(window)) machine.open(address)
}

/** Where an instance runs, and whether it has a [window] of its own to bring to the front (desktop R3). */
internal data class Instance(val port: Int, val window: Boolean)

/** The file that a second launch writes to call the window of the first (desktop R3). */
private fun activation(folder: Path) = folder.resolve("activate")

/** Calls the window of the instance that runs on [folder]; false when the call cannot be written. */
internal fun callWindow(folder: Path): Boolean = try {
    Files.writeString(activation(folder), "")
    true
} catch (e: IOException) {
    false
}

/** Brings [window] to the front each time a second launch on [folder] calls it. */
internal suspend fun answerCalls(folder: Path, window: AppWindow) {
    while (true) {
        if (withContext(Dispatchers.IO) { runCatching { Files.deleteIfExists(activation(folder)) }.getOrDefault(false) }) window.front()
        delay(300)
    }
}

/** The lock of the instance that runs on a data folder (desktop R3): a file locked while it runs, which says where. */
internal class InstanceLock private constructor(private val channel: FileChannel) {
    fun runs(at: Instance) {
        channel.truncate(0)
        channel.write(ByteBuffer.wrap((if (at.window) "${at.port} window" else "${at.port}").toByteArray()), 0)
        channel.force(false)
    }

    fun release() = channel.close()

    companion object {
        private fun file(folder: Path) = folder.resolve("instance.lock")

        /** The lock of [folder], created with it, or `null` when an instance holds it; throws [IOException] when the folder cannot be written. */
        fun take(folder: Path): InstanceLock? {
            createDataDirectory(folder)
            // The file is never deleted: a launch that locked a deleted file would not see the next one.
            val channel = FileChannel.open(file(folder), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
            val locked = try {
                channel.tryLock() != null
            } catch (e: OverlappingFileLockException) {
                false // held by this very process
            }
            if (!locked) channel.close()
            return if (locked) InstanceLock(channel) else null
        }

        /** The instance that holds the lock of [folder], waited for one second, or `null`. */
        fun holder(folder: Path): Instance? {
            repeat(5) {
                val words = runCatching { Files.readString(file(folder)).trim().split(' ') }.getOrDefault(emptyList())
                words.firstOrNull()?.toIntOrNull()?.let { return Instance(it, "window" in words) }
                Thread.sleep(200)
            }
            return null
        }
    }
}

/** Writes the desktop entry of the launcher [appPath] and its icon in the user's data home (desktop R5); a failure stops nothing. */
internal fun installDesktopEntry(appPath: Path?, env: Map<String, String>) {
    if (appPath == null) return
    try {
        val home = dataDirectory(env).parent
        val entry = home.resolve("applications/hermes.desktop")
        val icon = home.resolve("icons/hicolor/scalable/apps/hermes.svg")
        Files.createDirectories(entry.parent)
        Files.writeString(entry, desktopEntry("$appPath"))
        Files.createDirectories(icon.parent)
        Machine::class.java.getResourceAsStream("/logo.svg")?.use { Files.write(icon, it.readAllBytes()) }
    } catch (e: IOException) {
        // The application runs without its entry.
    }
}

/**
 * Keeps why a start failed in `start-failure.txt` of the data folder, says where, and opens the file with [open], when
 * nobody reads the error output (desktop R6).
 */
internal fun startFailure(env: Map<String, String>, lines: List<String>, open: Boolean, machine: Machine, err: (String) -> Unit) {
    val file = dataDirectory(env).resolve("start-failure.txt")
    try {
        createDataDirectory(file.parent)
        Files.write(file, lines)
        err("Why HERMES did not start is in $file.")
        if (open) machine.open("$file")
    } catch (e: IOException) {
        err("Why HERMES did not start could not be written to $file: ${e.message}")
    }
}

/** `POST /quit` of an application started with a window (desktop R4): the page that says so, then [quit]. */
internal fun Application.quitRoute(quit: CompletableDeferred<Unit>) {
    routing {
        post("/quit") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            call.respondHtml {
                pageHead(message("quit.pageTitle"))
                bare {
                    h1 { +message("quit.heading") }
                    p { +message("quit.text") }
                }
            }
            quit.complete(Unit)
        }
    }
}
