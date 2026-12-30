package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.links.region
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.product.linked
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.productOf
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.redmine.RedmineProject
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.StoreFiles
import io.ktor.client.HttpClient
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.response.header
import io.ktor.server.response.respond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess
import io.ktor.client.engine.cio.CIO as ClientCIO

const val USAGE = """usage: hermes [--profile PATH] [--port N] [--network] [--no-window] [--dry-run]
       hermes --demo [--port N] [--network] [--no-window] [--dry-run]
       hermes --check-keyring [--profile PATH]
       hermes token set [--tracker NAME | --request-tracker] [--profile PATH]
       hermes import FILE [--profile PATH] [--write]
       hermes shadow FILE [--profile PATH]
       hermes --help | --version"""

private const val HOST = "127.0.0.1"
private val DEFAULT_PORTS = 8000..8019

/**
 * Refuses a request whose `Host` is not a loopback name (skeleton R21): the browser of the user reaches 127.0.0.1
 * for any site whose name resolves to it. Every answer also forbids a page of another site to show it in a frame,
 * where a click meant for that page would press a button of HERMES.
 */
internal val KnownHosts = createApplicationPlugin("KnownHosts", ::KnownHostsSettings) {
    val others = pluginConfig.others
    onCall { call ->
        call.response.header("Content-Security-Policy", "frame-ancestors 'none'")
        call.response.header("X-Frame-Options", "DENY")
        val host = call.request.origin.serverHost.lowercase()
        if (host !in setOf(HOST, "localhost") && host !in others()) call.respond(HttpStatusCode.Forbidden)
    }
}

internal class KnownHostsSettings {
    /** The names of the machine that the network mode adds (exports-and-sharing R13). */
    var others: suspend () -> Set<String> = { emptySet() }
}

/** What a launch gives: an exit code, or a server that serves until the process stops. */
sealed interface Launch {
    data class Exit(val code: Int) : Launch

    class Running internal constructor(
        val server: EmbeddedServer<*, *>,
        val port: Int,
        /** The stores, open until [stop]; none while an encrypted installation is locked (encryption R1). */
        private val stores: () -> Stores?,
        val demo: FakeGitLab?,
        private val demoServer: FakeGitLabServer?,
        private val demoRequests: FakeRedmineServer?,
        private val demoFolder: Path?,
        /** Completed by "Quit" (desktop R4), and by a restart (R13). */
        internal val ending: CompletableDeferred<Ending> = CompletableDeferred(),
        /** Frees the lock of the instance (desktop R3), and closes the connections to the trackers. */
        private val release: () -> Unit = {},
    ) : Launch {
        /** Whether the stores wait for the passphrase, or for the choice of an installation that has none (encryption R1, R9). */
        val locked: Boolean get() = stores() == null

        /** The local store, open until [stop] (storage R14, R15). */
        val store: LocalStore get() = stores()?.store ?: error("HERMES is locked: its stores are not open")

        /** Stops HERMES and frees all that a next start takes, a restart being one in the same process (desktop R13). */
        fun stop() {
            // Cuts what runs, and waits until it ended: a call that still reads would find its store closed.
            server.stop(0, 5_000)
            val open = stores()
            // First, so that its reading in the background ends before what it reads from closes.
            open?.record?.close()
            demoServer?.stop()
            demoRequests?.stop()
            open?.store?.close()
            demoFolder?.toFile()?.deleteRecursively()
            release()
        }
    }
}

/**
 * The stores of a running HERMES: the cache (storage R14), the [record] of the learning base and what its opening
 * [saidOfTheBase] (machine-learning R38, R35). They open at the start, or once the passphrase of an encrypted
 * installation is typed (encryption R3).
 */
internal class Stores(val store: LocalStore, val record: Record?, val saidOfTheBase: List<String>)

/** Opens the stores of the data [folder], with the [key] of an encrypted installation; `null` after saying why the cache did not open. */
internal fun openStores(profile: Profile, env: Map<String, String>, folder: Path, key: InstallationKey?, err: (String) -> Unit): Stores? {
    val store = openStore(env, err, key = key?.of(KeyUse.CACHE)) ?: return null
    // What the start says of the base is kept for the learning page (machine-learning R35); what the record says
    // later, at each refresh and from the background, goes to the error output only.
    val starting = AtomicBoolean(true)
    val saidOfTheBase = mutableListOf<String>()
    val record = openRecord(profile, folder, { if (starting.get()) saidOfTheBase += it; err(it) }, key = key, milestones = store::milestones)
    starting.set(false)
    return Stores(store, record, saidOfTheBase.toList())
}

fun main(args: Array<String>) {
    val code = runBlocking {
        hermes(args.toList(), System.getenv(), SystemKeyring(), ::println, System.err::println, Machine(), unread = System.console() == null) {
            // No echo on a terminal (skeleton R9); a pipe is read as it comes.
            System.console()?.readPassword("Token: ")?.let(::String) ?: readlnOrNull()
        }
    }
    exitProcess(code)
}

/**
 * The command `hermes` until it ends, and its exit code: a restart asked on a page launches the same command line again, in this
 * process (desktop R13). Nobody reads the error output when it is [unread], started from the desktop (desktop R6).
 */
internal suspend fun hermes(
    args: List<String>,
    env: Map<String, String>,
    keyring: Keyring,
    out: (String) -> Unit,
    err: (String) -> Unit,
    machine: Machine,
    unread: Boolean,
    readToken: () -> String?,
): Int {
    val window = withWindow(args, env)
    var former: Int? = null
    while (true) {
        val errors = mutableListOf<String>()
        val launch = try {
            launch(args, env, keyring, out, { errors += it.also(err) }, machine, former, readToken)
        } catch (e: Exception) {
            // A failure that was not foreseen leaves its trace (desktop R6).
            startFailure(traced(args, env), e.stackTraceToString().lines(), window && unread, machine, err)
            return 1
        }
        when (launch) {
            is Launch.Exit -> {
                if (launch.code != 0 && window) startFailure(traced(args, env), errors, unread, machine, err)
                return launch.code
            }
            is Launch.Running -> {
                // Ktor stops the server on Ctrl+C; "Quit" stops it once its page is sent, and so does closing the window (desktop R4).
                val ending = launch.ending.await()
                delay(300)
                launch.stop()
                if (ending == Ending.QUIT) return 0
                former = launch.port
            }
        }
    }
}

/** Where a start that fails writes its trace: a demo leaves the data folder alone (desktop R19). */
private fun traced(args: List<String>, env: Map<String, String>): Map<String, String> =
    if ("--demo" in args) env + ("XDG_DATA_HOME" to "${Files.createTempDirectory("hermes-demo")}") else env

/**
 * The command line of `hermes` (skeleton R9, R10, R14, R26; build R5); [readToken] reads the line of `hermes token set`. A restart
 * gives the [former] port, whose pages are open (desktop R13).
 */
suspend fun launch(
    args: List<String>,
    env: Map<String, String>,
    keyring: Keyring,
    out: (String) -> Unit,
    err: (String) -> Unit,
    machine: Machine = Machine(),
    former: Int? = null,
    readToken: () -> String?,
): Launch {
    // Asked anywhere on the line, as whoever hesitates over a command adds it at the end (skeleton R26).
    if ("--help" in args) return Launch.Exit(0).also { out(USAGE) }
    if (args.firstOrNull() == "import") return Launch.Exit(withContext(Dispatchers.IO) { importCommand(args.drop(1), env, out, err, readPassphrase = machine.readPassphrase) })
    if (args.firstOrNull() == "shadow") return Launch.Exit(shadowCommand(args.drop(1), env, keyring, out, err))
    val tokenSet = args.take(2) == listOf("token", "set")
    var profilePath: String? = null
    var port: Int? = null
    var demo = false
    var requestKey = false
    var tracker: String? = null
    val rest = ArrayDeque(if (tokenSet) args.drop(2) else args)
    var checkKeyring = false
    var network = false
    var dryRun = false
    val known = if (tokenSet) setOf("--profile", "--tracker", "--request-tracker") else setOf("--version", "--profile", "--port", "--demo", "--check-keyring", "--network", "--window", "--no-window", "--dry-run")
    while (rest.isNotEmpty()) {
        val option = rest.removeFirst()
        if (option !in known) return usageError(err, "unknown option $option")
        when (option) {
            "--version" -> return Launch.Exit(0).also { out("HERMES ${HermesBuild.VERSION}") }
            "--profile", "--port", "--tracker" -> {
                val value = rest.removeFirstOrNull() ?: return usageError(err, "option $option needs a value")
                if (option == "--profile") {
                    profilePath = value
                } else if (option == "--tracker") {
                    tracker = value
                } else {
                    port = value.toIntOrNull()?.takeIf { it in 1..65535 } ?: return usageError(err, "--port must be a number from 1 to 65535")
                }
            }
            "--demo" -> demo = true
            "--check-keyring" -> checkKeyring = true
            "--network" -> network = true
            "--window", "--no-window" -> Unit // read by withWindow
            "--dry-run" -> dryRun = true
            "--request-tracker" -> requestKey = true
        }
    }
    if (demo && profilePath != null) return usageError(err, "--demo reads the example profile: leave out --profile")
    if (tracker != null && requestKey) return usageError(err, "--tracker names a delivery tracker: leave out --request-tracker")

    val window = withWindow(args, env)
    val desktop = Desktop(window, env, machine)
    if (demo) return startDemo(port, out, err, network, desktop, dryRun)
    val path = profilePath ?: defaultProfilePath(env)
    if (tokenSet || checkKeyring) {
        // The secrets of a product that a start refuses can be given beforehand.
        val product = loaded(path, err) { it } ?: return Launch.Exit(2)
        if (tokenSet) return Launch.Exit(storeToken(product, tracker, requestKey, keyring, out, err, readToken))
        return Launch.Exit(0).also { checkKeyring(path, product, env, keyring, out) }
    }
    if (profilePath == null && !writeFirstProfile(Path.of(path), env, out, err)) return Launch.Exit(2)
    val product = loaded(path, err, Product::served) ?: return Launch.Exit(2)
    fun live(secret: Secret, resolve: () -> String?): LiveSecret = try {
        LiveSecret(resolve().orEmpty())
    } catch (e: TokenException) {
        // The pages open without it, and say where to give it (skeleton R8), or that it was given for another address (settings R17).
        e.message!!.lines().forEach(err)
        LiveSecret().apply {
            e.given?.let(::store)
            settle(secret, runs = true)
        }
    }
    val tokens = product.trackers.map { it.deliveryTracker.name }.map { name -> live(tokenOf(product, name)) { resolveToken(env, keyring, product, name, err) } }
    val keyOfRequests = live(requestKeyOf(product)) { resolveRequestKey(env, keyring, product, err) }
    val trackers = product.addresses()
    // The proxy and the certificates of the environment (providers R30), refused before anything starts.
    val outbound = try {
        Outbound.of(env).also { it.lines(trackers) }
    } catch (e: NetworkException) {
        err(e.message!!)
        return Launch.Exit(2)
    }
    val folder = dataDirectory(env)
    // As the lock of the instance says it (desktop R14).
    val asked = "${Path.of(path).toAbsolutePath().normalize()}"
    // One instance per data folder (desktop R3); a folder that cannot be written is said by the store.
    val lock = try {
        InstanceLock.take(folder) ?: return Launch.Exit(0).also {
            val running = withContext(Dispatchers.IO) { InstanceLock.holder(folder) }
            val address = running?.let { "http://$HOST:${it.port}/" }
            val ignored = if (dryRun) " Its dry run is unchanged: --dry-run is ignored." else ""
            val already = (if (address == null) "HERMES already runs (data folder $folder)." else "HERMES already runs at $address (data folder $folder).") + ignored
            out(already)
            val differs = running?.otherThan(HermesBuild.VERSION, asked)?.also(out)
            if (window && address != null) {
                val called = running.window && callWindow(folder, "${HermesBuild.VERSION}\n$asked")
                if (!called) openBrowser(address, env, folder, machine)
                // Only a window that says its version says the rest too (R16).
                if (differs != null && !(called && running.version != null)) alreadyRunning(folder, listOf(already, differs), machine, err)
            }
        }
    } catch (e: IOException) {
        null
    }
    val chosen = choosePort(port, err, former) ?: return Launch.Exit(2).also { lock?.release() }
    // How the installation stands (encryption R9), once what a stop left of an encryption is dealt with (R8).
    val standing = try {
        withContext(Dispatchers.IO) {
            createDataDirectory(folder)
            doorState(folder)
        }
    } catch (e: IOException) {
        err("local database ${folder.resolve(StoreFiles.CACHE)}: ${e.message}")
        return Launch.Exit(2).also { lock?.release() }
    }
    // An installation in clear opens its stores before it serves (encryption R15); an encrypted one waits for its passphrase (R1).
    val stores = if (standing == DoorState.Clear) openStores(product.recorded().first(), env, folder, null, err) ?: return Launch.Exit(2).also { lock?.release() } else null
    // The roles of the data folder, or else those handed with the image (desktop R7).
    val roles = listOfNotNull(folder.resolve("roles.json"), machine.appPath?.parent?.parent?.resolve("roles.json")).let { all -> all.firstOrNull(Files::exists) ?: all.first() }
    return serve(
        product, tokens, keyOfRequests, chosen, stores, null, null, null, null, out, err, roles, Path.of(path).toAbsolutePath(), folder, env, keyring, network, desktop, lock,
        outbound, dryRun, standing, former,
    )
}

private fun usageError(err: (String) -> Unit, message: String): Launch {
    err(message)
    err(USAGE)
    return Launch.Exit(2)
}

internal fun defaultProfilePath(env: Map<String, String>): String {
    val config = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotEmpty() } ?: "${env["HOME"] ?: System.getProperty("user.home")}/.config"
    return "$config/hermes/profile.json"
}

private fun exampleProfile(): String = Launch::class.java.getResource("/profiles/example.json")!!.readText()

/** The first profile (skeleton R24): the example, which asks for French when the locale of [env] is French. */
internal fun firstProfile(env: Map<String, String>): String {
    // The variables of POSIX, in its order: the first that is not empty wins.
    val locale = listOf("LC_ALL", "LC_MESSAGES", "LANG").firstNotNullOfOrNull { name -> env[name]?.takeIf { it.isNotEmpty() } }.orEmpty()
    return exampleProfile().let { if (locale.takeWhile(Char::isLetter) == "fr") it.replaceFirst("{", "{\n  \"language\": \"fr\",") else it }
}

/** Writes the first profile to [path], where a first start finds none (skeleton R24); false after printing why it could not. */
private fun writeFirstProfile(path: Path, env: Map<String, String>, out: (String) -> Unit, err: (String) -> Unit): Boolean {
    if (Files.exists(path)) return true
    return try {
        Files.createDirectories(path.parent)
        Files.writeString(path, firstProfile(env), StandardOpenOption.CREATE_NEW)
        out("No profile yet: the example is copied to $path. Change it on the page \"Settings\".")
        true
    } catch (e: IOException) {
        err("profile $path: cannot be written: ${e.message}")
        false
    }
}

/** The addresses of the trackers of the product, each once, for the lines about the way to them (providers R30). */
private fun Product.addresses(): List<String> = (trackers.map { it.deliveryTracker.apiUrl } + requestTrackers.map { it.apiUrl }).distinct()

internal fun loadProfile(path: String, err: (String) -> Unit): Profile? = loaded(path, err, Product::single)

/** What [take] keeps of the product of the profile at [path]; null after printing why. */
private fun <T> loaded(path: String, err: (String) -> Unit, take: (Product) -> T): T? {
    val file = File(path)
    if (!file.exists()) {
        err("no profile at $path: start HERMES once without --profile, which writes a first one, or run hermes --demo")
        return null
    }
    return try {
        // The pages say which words still come from the example (skeleton R25); a demo, which runs on it, is not compared.
        val example = parseProfile(exampleProfile())
        val product = parseProduct(file.readText()).let { read -> read.copy(trackers = read.trackers.map { it.copy(example = example) }) }
        take(product).also { product.retired.forEach { err("profile $path: $it: no longer used, it can stay") } }
    } catch (e: ProfileException) {
        e.problems.forEach { err("profile $path: $it") }
        null
    } catch (e: IOException) {
        err("profile $path: cannot be read: ${e.message}")
        null
    }
}

/** [requested], or the [former] one, or the first free port from 8000 to 8019; null after printing why (skeleton § Errors). */
private fun choosePort(requested: Int?, err: (String) -> Unit, former: Int? = null): Int? {
    if (requested != null) return requested.takeIf(::isFree) ?: null.also { err("port $requested is in use") }
    return (listOfNotNull(former) + DEFAULT_PORTS).firstOrNull(::isFree) ?: null.also { err("no free port from 8000 to 8019: use --port") }
}

// shortcut: another process may take the port between this probe and the server's bind, which then fails with a
// stack trace; bind the server directly per port if that ever happens.
private fun isFree(port: Int): Boolean = try {
    ServerSocket().use { it.bind(InetSocketAddress(HOST, port)) }
    true
} catch (e: IOException) {
    false
}

private suspend fun startDemo(port: Int?, out: (String) -> Unit, err: (String) -> Unit, network: Boolean, desktop: Desktop, dryRun: Boolean): Launch {
    val chosen = choosePort(port, err) ?: return Launch.Exit(2)
    val fake = DemoData.fake()
    val demoServer = FakeGitLabServer.start(fake)
    val example = parseProfile(exampleProfile())
    val demoRequests = FakeRedmineServer.start(DemoData.fakeRequests())
    val profile = example.copy(
        deliveryTracker = example.deliveryTracker.copy(apiUrl = demoServer.apiUrl),
        // The example profile leaves the section of the requests off, as its readers copy it (links R28); the demo shows it.
        requestTracker = example.requestTracker?.copy(
            apiUrl = demoRequests.apiUrl,
            steeringSection = SteeringSectionSettings(MarkerSettings("<!-- STEERING-REQUEST:START -->", "<!-- STEERING-REQUEST:END -->"), listOf("Resolved", "Rejected", "Closed")),
        ),
    )
    out("Demo tracker at ${demoServer.apiUrl}, project ${DemoData.PROJECT}, token ${DemoData.TOKEN}.")
    out("Demo request tracker at ${demoRequests.apiUrl}, requests ${DemoData.requests.first().first.id} to ${DemoData.requests.last().first.id}, key ${DemoData.REQUEST_KEY}.")
    // Everything a demo writes is in one folder of its own, deleted when it stops: its data is not the person's (desktop R19).
    val folder = withContext(Dispatchers.IO) { Files.createTempDirectory("hermes-demo") }
    // Ctrl+C ends the process without a stop.
    Runtime.getRuntime().addShutdownHook(Thread { folder.toFile().deleteRecursively() })
    val store = LocalStore.open(folder.resolve(StoreFiles.CACHE))
    LinkStore(store, profile.deliveryTracker).change { DemoData.links }
    // A demo has no door: its data is synthetic, and its store is deleted when it stops (encryption R14).
    return serve(
        productOf(profile), listOf(LiveSecret(DemoData.TOKEN)), LiveSecret(DemoData.REQUEST_KEY), chosen, Stores(store, null, emptyList()), fake, demoServer, demoRequests, folder, out, err, network = network,
        desktop = Desktop(desktop.window, desktop.env + ("XDG_DATA_HOME" to "$folder"), desktop.machine),
        forceDryRun = dryRun,
    )
}

/**
 * What the connector needs to write a description (providers R12, R13): the managed regions of [profile], and the
 * backups of [store]; `null` for a profile that names none.
 */
internal fun descriptionWrites(profile: Profile, store: LocalStore): DescriptionWrites? = profile.dependencies?.let { dependencies ->
    val delivery = profile.deliveryTracker
    DescriptionWrites(Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end), dependencies.headings) { item, previous ->
        withContext(Dispatchers.IO) { store.saveDescriptionBackup(delivery.apiUrl, delivery.project, item, previous) }
    }
}

/** What the request tracker needs to write the steering section of [profile] (providers R40), its backups in [store] (storage R14); `null` for a profile without one. */
internal fun sectionWrites(profile: Profile, store: LocalStore): DescriptionWrites? = profile.requestTracker?.let { tracker ->
    tracker.steeringSection?.let { section ->
        // A request has no blocked-by section, and its number is one of the whole tracker: no project.
        DescriptionWrites(section.region, emptyList()) { request, previous -> withContext(Dispatchers.IO) { store.saveDescriptionBackup(tracker.apiUrl, "", request, previous) } }
    }
}

private suspend fun serve(
    product: Product,
    /** The token of each delivery tracker, in their order; empty when none is given: the tracker is not read, and the home page says so (skeleton R8). */
    tokens: List<LiveSecret>,
    /** The key of the request tracker; empty when none is given: it is not read (links R7). */
    requestKey: LiveSecret,
    port: Int,
    /** The stores that the start opened; `null` for an installation that waits at its door (encryption R1, R9). */
    stores: Stores?,
    demo: FakeGitLab?,
    demoServer: FakeGitLabServer?,
    demoRequests: FakeRedmineServer?,
    demoFolder: Path?,
    out: (String) -> Unit,
    err: (String) -> Unit,
    /** The roles file of the data folder (roles-permissions R16); a demo has none. */
    rolesFile: Path? = null,
    /** What the settings page changes (settings R1): the profile file and the keyring, which a demo does not have. */
    profileFile: Path? = null,
    dataFolder: Path? = null,
    env: Map<String, String> = emptyMap(),
    keyring: Keyring? = null,
    /** Listens on every interface of the machine (exports-and-sharing R13). */
    network: Boolean = false,
    desktop: Desktop = Desktop(false, emptyMap(), Machine()),
    lock: InstanceLock? = null,
    /** The way to the trackers (providers R30); the demo reaches its own directly. */
    outbound: Outbound = Outbound.DIRECT,
    /** Whether the command line keeps the dry run on (dry-run R3). */
    forceDryRun: Boolean = false,
    /** How the installation stands at its door (encryption R1, R9, R15); a demo has none (R14). */
    standing: DoorState? = null,
    /** The port of the HERMES that this one restarts (desktop R13). */
    former: Int? = null,
): Launch {
    // Which tracker the page "Links" covers (product R49).
    val ofLinks = product.trackers.linked()
    // Any of the profiles has what the trackers share: the language, the name, the settings of the record.
    val profile = product.trackers[ofLinks]
    // What each tracker read whole is reached with: a request tracker keeps its one key, whoever asks it something (product R77).
    val secrets = tokens + product.followed.map { requestKey }
    useLanguage(profile.language)
    val notice = Notice()
    // The other HERMES that a second launch asked for, said by the home page (desktop R16).
    val other = AtomicReference<String?>()
    // Not to who is asked how to protect the installation: they restarted for that, and saved nothing.
    if (former != null && standing != DoorState.Undecided) notice.set(message("restart.done"))
    val ending = CompletableDeferred<Ending>()
    val restart = Restart(ending)
    val opened = AtomicReference(stores)
    // The share link of the cache, once it is open: the network mode knows its host (exports-and-sharing R13).
    val share = AtomicReference<ShareLink?>(null)
    lateinit var application: Application
    var door: Door? = null
    // The window of HERMES, none when a browser was asked for or nothing is to be opened.
    val ownWindow = if (desktop.window && forcedBrowser(desktop.env) == null) desktop.machine.window else null
    // The demo is another program, which only an image has a launcher for (desktop R18).
    val opensDemo = demo == null && ownWindow != null && desktop.machine.appPath != null

    /** What the pages need of the stores: the delivery [trackers] behind their locks. */
    class Ready(val stores: Stores, val trackers: List<Reached>, val linkSync: LinkSync)

    fun ready(stores: Stores): Ready {
        // The trackers of a demo are synthetic: its dry run waits to be turned on (dry-run R2).
        val own = product.trackers.map { DryRun(stores.store, it.deliveryTracker, forceDryRun, byDefault = demo == null) }
        // One for the request tracker, whether HERMES writes the sections of its requests, its links, or both (product R77).
        val writesRequests = profile.requestTracker?.steeringSection != null || product.followed.any { it.deliveryTracker.access == Access.WRITE }
        val ofRequests = product.requestTrackers.firstOrNull()?.let { requestDryRun(it, writesRequests, stores.store, own[ofLinks], forceDryRun, byDefault = demo == null) }
        val dryRuns = own + product.followed.map { ofRequests!! }
        val trackers = reach(product, secrets, dryRuns, stores) { outbound.client(it, err) }
        // Once the record of each tracker is known: the corrected dates are there before the first refresh (machine-learning R64).
        stores.record?.replay(STARTED)
        val requests = profile.requestTracker?.let { tracker ->
            ofRequests!!.lock(RedmineTracker(tracker.apiUrl, requestKey::give, outbound.client(tracker.apiUrl, err), descriptionWrites = sectionWrites(profile, stores.store)))
        }
        val requestsAt = trackers.find { it.profile.deliveryTracker.followed } ?: requests?.let { requestsOf(profile, RedmineProject(profile.requestTracker!!.apiUrl, "", requestKey::give, outbound.client(profile.requestTracker!!.apiUrl, err)), ofRequests!!) }
        return Ready(
            stores, trackers,
            LinkSync(profile, stores.store, own[ofLinks], requests, err, trackers[ofLinks].tracker, Journal(stores.store, profile), key = requestKey, tracking = trackers[ofLinks]::tracking, requestsAt = requestsAt),
        )
    }

    /** What a start says once its stores are open. */
    suspend fun saidOnceOpen(ready: Ready) {
        // Said at each start: a tool that keeps a history says so, and where (machine-learning R38).
        if (ready.stores.record != null && dataFolder != null) out("The history of the work items is recorded in ${dataFolder.resolve(LEARNING_FILE)} at each refresh (profile key learning.record).")
        ready.trackers.saidAtStart(ready.linkSync.desk)?.let(out)
    }

    /** The gate of the roles and the pages, which read the stores: served from the start, or from the unlock (encryption R3). */
    fun Application.pages(ready: Ready) {
        val store = ready.stores.store
        val record = ready.stores.record
        val saidOfTheBase = ready.stores.saidOfTheBase
        val linkSync = ready.linkSync
        restart.syncing = linkSync.syncing
        val roles = RoleStore(store)
        val link = ShareLink(store, roles)
        share.set(link)
        rolesFile?.let { importRolesFile(roles, it, err) }
        door?.roles = roles
        // One refresh at a time, asked or not, and none by itself beside a synchronisation (storage R28).
        val refreshing = Mutex()
        // The project of a demo is read once, before it listens (storage R15).
        val auto = if (demo != null) null else AutoRefresh(ready.trackers, store, err, listOf(refreshing, linkSync.syncing), token = { secrets[ready.trackers.indexOf(it)].value })
        restart.auto = auto
        // A demo keeps nothing, not even a refusal; a start without window has no desktop to change.
        val menu = if (desktop.window && demo == null) menuEntry(desktop.machine.appPath, desktop.env)?.let { MenuOffer(it, store) } else null
        // How the installation stands for the guide (feature-guide R3, R8): the menu is the one of this machine, and the project may be read at any time.
        val here: suspend (ApplicationCall) -> Here = { call ->
            val trackers = withContext(Dispatchers.IO) {
                ready.trackers.zip(secrets) { one, token -> TrackerHere(one.profile, one.tracker, noToken = token.value.isEmpty(), tokenWaits = token.waits, neverRead = store.refreshTime(one.profile.deliveryTracker) == null, elsewhere = token.elsewhere) }
            }
            Here(trackers, linkSync.requests, demo != null, menu != null && !fromAnotherMachine(call), requestKey.waits, opensDemo && !fromAnotherMachine(call), requestKey.elsewhere != null)
        }
        val tour = Tour(store, here)
        val tips = Tips(store, profile, ready.trackers, linkSync.links, here)
        // The secrets that run, by the field of the page that stores each.
        val live = product.trackers.map { tokenOf(product, it.deliveryTracker.name).field }.zip(tokens).toMap() + (REQUEST_KEY to requestKey)
        install(RoleGate) {
            this.roles = roles
            this.share = link
            if (network) fromAnotherMachine = ::fromAnotherMachine
            window = desktop.window
            this.demo = demo != null
            severalTrackers = ready.trackers.size > 1
            load = { ready.trackers.loadIsOn }
            this.dryRun = { ready.trackers.saidInHeader(linkSync.desk) }
            reading = { one -> auto?.reading(one) == true }
            unread = { auto?.tell() }
            progress = { auto?.progress() }
            this.tour = tour
            restartWaits = { savedProduct(profileFile, product)?.let { saved -> saved != product || live.values.any(LiveSecret::waits) } == true }
        }
        menu?.let { menuEntryRoute(it, notice) }
        val insights = Insights(ready.trackers, store)
        val history = HistoryReading(ready.trackers, store, err)
        val figures = Today(ready.trackers, store, linkSync, insights, err, history)
        homePage(here, notice, menu, tour, tips, figures, other::get)
        featuresPage(notice, tips, here)
        tourRoute(tour, notice)
        tipsRoute(tips, notice)
        rolesPages(roles, notice, link, network)
        sharePages(link, notice)
        fun reached(of: DeliveryTrackerSettings) = ready.trackers.find { it.profile.deliveryTracker.run { apiUrl == of.apiUrl && project == of.project } }
        val trackersHere = TrackersHere(
            client = { outbound.client(it, err) },
            read = { store.refreshTime(it) },
            reading = { of -> store.firstReading(of, "refresh.whole.short")?.let { read -> listOfNotNull(read, store.wholeReading(of)?.let { beyondMemory(it.items) }).joinToString(". ") } ?: reached(of)?.let(history::progress) },
            refused = { of -> reached(of)?.let { auto?.refused(it) } == true },
        )
        settingsPage(product, profileFile, dataFolder, env, keyring, notice, door, menu, live, restarts = desktop.window, trackersHere) { record?.serve(it) }
        // shortcut: not for a request tracker read whole, whose words go in its own context; add it once the page saves them there (label-words R8).
        labelWordsPage(ready.trackers.take(product.trackers.size), product, profileFile, store, notice, restarts = desktop.window)
        refreshRoute(ready.trackers, store, notice, err, refreshing, auto, history)
        backlogPage(ready.trackers, store, notice, product.without(Part.BACKLOG))
        backlogEdit(ready.trackers, store, notice, err, insights.similar)
        similarWorkPage(insights.similar, store, notice, linkSync.links, insights.today)
        insightsPage(insights, store, notice, product.without(Part.BACKLOG))
        followInsights(insights, err) { figures.count() }
        categorisationPage(ready.trackers, store, notice, err, product.without(Part.BACKLOG), insights.similar)
        milestonesPage(ready.trackers, store, notice, err, product.without(Part.RELEASES), history, insights)
        linksPage(profile, store, notice, linkSync, share = link, of = ready.trackers.linked, desk = ready.trackers.firstOrNull { it.profile.deliveryTracker.followed })
        workbookPages(profile, store, notice, linkSync)
        linkExports(profile, store, linkSync.links)
        syncPage(ready.trackers, store, notice, linkSync, err)
        dryRunPages(ready.trackers, store, notice, linkSync.requestsAt?.takeIf { it in ready.trackers || profile.requestTracker?.steeringSection != null })
        historyPage(ready.trackers, store)
        productPage(ready.trackers, store, notice, insights, err)
        loadPage(ready.trackers, store, product.without(Part.LOAD))
        learningPage(profile, record, dataFolder, saidOfTheBase, notice, ready.trackers.filter { it.tracker.pages != null }.associate { it.profile.deliveryTracker.run { BaseProject(apiUrl, project) to name } }, { ready.trackers.mapNotNull { one -> history.progress(one)?.let(one::said) } }, door?.elsewhere ?: { false })
        trainingPage(ready.trackers, store, profileFile, notice)
        learningSwitch(record, profileFile, notice)
        toDoPage(ready.trackers, store, notice, product.without(Part.QUEUES), insights)
        reportPage(ready.trackers, store, notice, product.without(Part.REPORT), insights)
        themesPages(ready.trackers, store, notice, err, product.without(Part.BACKLOG), insights)
        releaseNotesPages(ready.trackers, store, notice, err, product.without(Part.RELEASES))
        auto?.let { autoRefresh(it, history) }
    }

    val runningLine = "HERMES ${HermesBuild.VERSION} is running at http://$HOST:$port/work-items (profile ${profile.name}). Press Ctrl+C to stop."
    if (standing != null && dataFolder != null && keyring != null) {
        door = Door(dataFolder, standing, keyring, desktop.machine.wait, if (network) ::fromAnotherMachine else { _ -> false }) { key ->
            var failure: String? = null
            val now = withContext(Dispatchers.IO) { openStores(product.recorded().first(), env, dataFolder, key) { failure = failure ?: it; err(it) } } ?: return@Door failure ?: "the local database did not open"
            val ready = ready(now)
            // The roles file is read, and the pages are added to the server that runs.
            withContext(Dispatchers.IO) { application.pages(ready) }
            opened.set(now)
            out(runningLine)
            saidOnceOpen(ready)
            null
        }
    }
    val first = stores?.let(::ready)
    if (demo != null && first != null) {
        // The demo shows its project at the first page (storage R15); a real one is read once the pages answer (R28).
        try {
            refreshCache(first.trackers.single().tracker, first.stores.store, profile.deliveryTracker, profile.tracking(), first.stores.record)
        } catch (e: TrackerException) {
            err("refresh: ${e.message}")
        }
    }
    val server = embeddedServer(CIO, port = port, host = if (network) "0.0.0.0" else HOST) {
        application = this
        install(KnownHosts) {
            if (network) {
                val machine = machineNames()
                others = { machine + listOfNotNull(share.get()?.let { link -> withContext(Dispatchers.IO) { link.baseHost() } }) }
            }
        }
        themeAssets()
        ownWindow?.let { windowSupport(it) }
        // The door stands before the gate of the roles, which the pages bring (encryption R2, R16).
        door?.let { door ->
            install(LockGate) { this.door = door }
            lockPages(door, notice, restart, desktop.window)
        }
        // A demo has no settings to apply.
        if (demo == null) restartRoutes(restart, notice, desktop.window)
        if (opensDemo) demoRoute(desktop.machine, notice)
        first?.let { pages(it) }
    }.start(wait = false)
    when (standing) {
        null, DoorState.Clear -> out(runningLine)
        DoorState.Undecided -> out("HERMES ${HermesBuild.VERSION} waits at http://$HOST:$port/protect (profile ${profile.name}). Choose there how to protect this installation.")
        is DoorState.Broken -> {
            out("HERMES ${HermesBuild.VERSION} is locked at http://$HOST:$port/unlock (profile ${profile.name}).")
            err(standing.why?.let { "The key file of $dataFolder cannot be used ($it): put the file back from a backup, or move the directory away to start over." }
                ?: "The data of $dataFolder is encrypted and its key file ${ProtectionFile.NAME} is missing: put the file back from a backup, or move the directory away to start over.")
        }
        else -> out("HERMES ${HermesBuild.VERSION} is locked at http://$HOST:$port/unlock (profile ${profile.name}). Type the passphrase there to unlock it.")
    }
    first?.let { saidOnceOpen(it) }
    outbound.lines(product.addresses()).forEach(out)
    if (network) out("Network mode: other machines reach HERMES at http://${machineName() ?: "<address of this machine>"}:$port.")
    val running = Launch.Running(server, port, opened::get, demo, demoServer, demoRequests, demoFolder, ending) {
        outbound.close()
        lock?.release()
    }
    val instance = Instance(port, window = false, HermesBuild.VERSION, profileFile?.let { "${it.normalize()}" })
    lock?.runs(instance)
    if (desktop.window) {
        server.application.quitRoute(ending)
        val folder = dataDirectory(desktop.env)
        // After a restart the page is the one that leads back to where it was asked (desktop R13).
        val page = if (former == null) "" else "restart"
        val opened = withContext(Dispatchers.IO) {
            openWindow("http://$HOST:$port/$page", desktop.env, folder, desktop.machine, ownWindow, shown = { out("The window is open.") }, closed = { ending.complete(Ending.QUIT) }, browser = former != port)
        }
        // A demo has no lock: no second launch looks for it.
        if (opened && ownWindow != null && lock != null) {
            lock.runs(instance.copy(window = true))
            server.application.launch {
                answerCalls(folder, ownWindow) { call ->
                    // An older launch carries nothing.
                    val (version, profile) = call.lines().takeIf { it.size == 2 } ?: return@answerCalls
                    other.set(message("already.other", version, profile, HermesBuild.VERSION, instance.profile.orEmpty()).takeIf { version != HermesBuild.VERSION || profile != instance.profile })
                    // Back to the home page, which says it (desktop R16).
                    if (other.get() != null) withContext(Dispatchers.IO) {
                        openWindow("http://$HOST:$port/", desktop.env, folder, desktop.machine, ownWindow, shown = {}, closed = { ending.complete(Ending.QUIT) }, browser = false)
                    }
                }
            }
        }
    }
    return running
}

/** How a launch meets the desktop (desktop R1, R4, R5): whether it opens a [window], and the [machine] it asks. */
internal class Desktop(val window: Boolean, val env: Map<String, String>, val machine: Machine)
