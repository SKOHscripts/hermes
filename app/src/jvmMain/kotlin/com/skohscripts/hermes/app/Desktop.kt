package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.desktop.APP_BROWSERS
import com.skohscripts.hermes.core.desktop.WINDOW_CLASS
import com.skohscripts.hermes.core.desktop.appBrowser
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.application
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * What a launch asks of the machine (desktop R1, R5): the launcher of the application image that started it,
 * `null` outside an image, its [window], and starting a program, apart from this one; then waiting the seconds of a wrong
 * passphrase, and reading a passphrase on the terminal, without echo (encryption R3, R5). Tests replace them. It
 * outlives a restart (desktop R13).
 */
class Machine(
    val appPath: Path? = System.getProperty("jpackage.app-path")?.let(Path::of),
    val wait: suspend (Int) -> Unit = { seconds -> delay(seconds * 1000L) },
    // A pipe is read as it comes.
    val readPassphrase: () -> CharArray? = { System.console()?.readPassword("Passphrase: ") ?: readlnOrNull()?.toCharArray() },
    window: () -> AppWindow = ::WebWindow,
    val start: (List<String>) -> Unit = { command ->
        ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    },
) {
    /** One for the process: its toolkit starts once only. */
    val window: AppWindow by lazy(window)
}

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
 * Opens [address] in [window], or in a [browser] when there is none or it does not open (desktop R1, R2); true when the
 * window did. After a restart at the same address no browser opens: its page comes back by itself (R13).
 */
internal fun openWindow(address: String, env: Map<String, String>, dataFolder: Path, machine: Machine, window: AppWindow?, shown: () -> Unit, closed: () -> Unit, browser: Boolean = true): Boolean {
    if (window != null && window.open(address, dataFolder.resolve("window"), { machine.open(it) }, shown, closed)) return true
    if (browser) openBrowser(address, env, dataFolder, machine)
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

/** How a HERMES that runs ends: for good, or to start again as it was started (desktop R4, R13). */
internal enum class Ending { QUIT, RESTART }

/** `POST /quit` of an application started with a window (desktop R4): the page that says so, then the [ending]. */
internal fun Application.quitRoute(ending: CompletableDeferred<Ending>) {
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
            ending.complete(Ending.QUIT)
        }
    }
}

/**
 * The restart that a page asks for (desktop R13), which is an [ending]: refused while it would cut something that writes,
 * and nothing that may write starts once it is accepted.
 */
internal class Restart(private val ending: CompletableDeferred<Ending>) {
    /** Held by a synchronisation from its first read to its last write, which outlives the call that starts it, and by [auto]; none until the stores are open. */
    @Volatile
    var syncing: Mutex? = null

    /** What HERMES reads by itself (storage R28), and writes nowhere but in its cache. */
    @Volatile
    var auto: AutoRefresh? = null

    private val asking = Mutex()

    private val writing = AtomicInteger()

    @Volatile
    var asked = false
        private set

    /** Runs [call], which may write; false, and nothing done, once a restart is accepted. */
    suspend fun write(call: suspend () -> Unit): Boolean {
        writing.incrementAndGet()
        try {
            if (asked) return false
            call()
            return true
        } finally {
            writing.decrementAndGet()
        }
    }

    /** Accepts the restart, or says what it would cut. */
    suspend fun ask(): String? = asking.withLock {
        if (asked) return null
        // First: a call that comes now is counted below, or refused.
        asked = true
        auto?.cut()
        val cut = when {
            syncing?.tryLock() == false -> "restart.syncing"
            writing.get() == 0 -> return null
            else -> "restart.writing".also { syncing?.unlock() }
        }
        asked = false
        message(cut)
    }

    fun start() {
        if (asked) ending.complete(Ending.RESTART)
    }
}

/** The seconds after which the page of a restart asks for itself again: a restart takes less than one (desktop R13). */
private const val RESTART_SECONDS = 3

/** What the forms that ask for a restart send to. */
private val RESTARTS = setOf("/restart", "/protect")

/**
 * What the server does for a [restart] (desktop R13): `GET /restart`, the page that waits for it, and, started with a
 * [window], the button's `POST /restart`.
 */
internal fun Application.restartRoutes(restart: Restart, notice: Notice, window: Boolean) {
    intercept(ApplicationCallPipeline.Setup) {
        if (call.request.httpMethod in setOf(HttpMethod.Get, HttpMethod.Head) || call.request.path() in RESTARTS) return@intercept
        if (restart.write { proceed() }) return@intercept
        call.respondText(message("restart.nothingDone"), status = HttpStatusCode.ServiceUnavailable)
        finish()
    }
    routing {
        get("/restart") {
            // Asked of the HERMES that started again, or of one that does not restart.
            if (!restart.asked) return@get call.seeOther("/settings")
            call.respondHtml {
                pageHead(message("restart.pageTitle"), reload = RESTART_SECONDS)
                bare {
                    h1 { +message("restart.heading") }
                    p { +message("restart.text") }
                }
            }
            restart.start()
        }
        if (window) post("/restart") {
            if (call.fromAnotherSite() || fromAnotherMachine(call)) return@post call.respond(HttpStatusCode.Forbidden)
            call.restarts(restart, notice)
        }
    }
}

/**
 * Asks for the [restart] on the call of a form (desktop R13), with [first] before it once it is accepted; the page
 * "Settings" says why it is not.
 */
internal suspend fun ApplicationCall.restarts(restart: Restart, notice: Notice, first: suspend () -> Unit = {}) {
    restart.ask()?.let { cut ->
        notice.set(cut, failed = true)
        return seeOther("/settings")
    }
    // The page asked for next starts it; a browser that asks for none does not leave HERMES waiting.
    application.launch {
        delay(5_000)
        restart.start()
    }
    first()
    seeOther("/restart")
}
