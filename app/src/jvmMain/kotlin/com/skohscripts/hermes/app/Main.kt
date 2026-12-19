package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.response.respond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import io.ktor.client.engine.cio.CIO as ClientCIO

const val USAGE = """usage: hermes [--profile PATH] [--port N]
       hermes --demo [--port N]
       hermes token set [--request-tracker] [--profile PATH]
       hermes --version"""

private const val HOST = "127.0.0.1"
private val DEFAULT_PORTS = 8000..8019

/**
 * Refuses a request whose `Host` is not a loopback name (skeleton R21): the browser of the user reaches 127.0.0.1
 * for any site whose name resolves to it.
 */
internal val KnownHosts = createApplicationPlugin("KnownHosts", ::KnownHostsSettings) {
    val others = pluginConfig.others
    onCall { call ->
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

    class Running(
        val server: EmbeddedServer<*, *>,
        val port: Int,
        /** The local store, open until [stop] (storage R14, R15). */
        val store: LocalStore,
        val demo: FakeGitLab?,
        private val demoServer: FakeGitLabServer?,
        private val demoRequests: FakeRedmineServer?,
        private val demoStoreFile: Path?,
    ) : Launch {
        fun stop() {
            server.stop(0, 0)
            demoServer?.stop()
            demoRequests?.stop()
            store.close()
            demoStoreFile?.let(Files::deleteIfExists)
        }
    }
}

fun main(args: Array<String>) {
    val launch = runBlocking {
        launch(args.toList(), System.getenv(), SystemKeyring(), ::println, System.err::println) {
            // No echo on a terminal (skeleton R9); a pipe is read as it comes.
            System.console()?.readPassword("Token: ")?.let(::String) ?: readlnOrNull()
        }
    }
    when (launch) {
        is Launch.Exit -> exitProcess(launch.code)
        is Launch.Running -> Thread.currentThread().join() // Ktor stops the server on Ctrl+C
    }
}

/** The command line of `hermes` (skeleton R9, R10, R14; build R5); [readToken] reads the line of `hermes token set`. */
suspend fun launch(
    args: List<String>,
    env: Map<String, String>,
    keyring: Keyring,
    out: (String) -> Unit,
    err: (String) -> Unit,
    readToken: () -> String?,
): Launch {
    val tokenSet = args.take(2) == listOf("token", "set")
    var profilePath: String? = null
    var port: Int? = null
    var demo = false
    var requestKey = false
    val rest = ArrayDeque(if (tokenSet) args.drop(2) else args)
    var checkKeyring = false
    var network = false
    val known = if (tokenSet) setOf("--profile", "--request-tracker") else setOf("--version", "--profile", "--port", "--demo", "--check-keyring", "--network")
    while (rest.isNotEmpty()) {
        val option = rest.removeFirst()
        if (option !in known) return usageError(err, "unknown option $option")
        when (option) {
            "--version" -> return Launch.Exit(0).also { out("HERMES ${HermesBuild.VERSION}") }
            "--profile", "--port" -> {
                val value = rest.removeFirstOrNull() ?: return usageError(err, "option $option needs a value")
                if (option == "--profile") {
                    profilePath = value
                } else {
                    port = value.toIntOrNull()?.takeIf { it in 1..65535 } ?: return usageError(err, "--port must be a number from 1 to 65535")
                }
            }
            "--demo" -> demo = true
            "--check-keyring" -> checkKeyring = true
            "--network" -> network = true
            "--request-tracker" -> requestKey = true
        }
    }
    if (demo && profilePath != null) return usageError(err, "--demo reads the example profile: leave out --profile")

    if (demo) return startDemo(port, out, err, network)
    val path = profilePath ?: defaultProfilePath(env)
    val profile = loadProfile(path, err) ?: return Launch.Exit(2)
    if (tokenSet) return Launch.Exit(storeToken(readToken(), keyring, profile.name, out, err, requestKey))
    if (checkKeyring) return Launch.Exit(0).also { checkKeyring(path, profile, env, keyring, out) }
    val token = try {
        resolveToken(env, keyring, profile.name)
    } catch (e: TokenException) {
        e.message!!.lines().forEach(err)
        return Launch.Exit(2)
    }
    val chosen = choosePort(port, err) ?: return Launch.Exit(2)
    val store = openStore(env, err) ?: return Launch.Exit(2)
    return serve(profile, token, resolveRequestKey(env, keyring, profile.name), chosen, store, null, null, null, null, out, err, dataDirectory(env).resolve("roles.json"), Path.of(path).toAbsolutePath(), dataDirectory(env), env, keyring, network)
}

private fun usageError(err: (String) -> Unit, message: String): Launch {
    err(message)
    err(USAGE)
    return Launch.Exit(2)
}

private fun defaultProfilePath(env: Map<String, String>): String {
    val config = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotEmpty() } ?: "${env["HOME"] ?: System.getProperty("user.home")}/.config"
    return "$config/hermes/profile.json"
}

private fun loadProfile(path: String, err: (String) -> Unit): Profile? {
    val file = File(path)
    if (!file.exists()) {
        err("no profile at $path: copy profiles/example.json there and edit it, or run hermes --demo")
        return null
    }
    return try {
        parseProfile(file.readText())
    } catch (e: ProfileException) {
        e.problems.forEach { err("profile $path: $it") }
        null
    } catch (e: IOException) {
        err("profile $path: cannot be read: ${e.message}")
        null
    }
}

/** [requested], or the first free port from 8000 to 8019; null after printing why (skeleton § Errors). */
private fun choosePort(requested: Int?, err: (String) -> Unit): Int? {
    if (requested != null) return requested.takeIf(::isFree) ?: null.also { err("port $requested is in use") }
    return DEFAULT_PORTS.firstOrNull(::isFree) ?: null.also { err("no free port from 8000 to 8019: use --port") }
}

// shortcut: another process may take the port between this probe and the server's bind, which then fails with a
// stack trace; bind the server directly per port if that ever happens.
private fun isFree(port: Int): Boolean = try {
    ServerSocket().use { it.bind(InetSocketAddress(HOST, port)) }
    true
} catch (e: IOException) {
    false
}

private suspend fun startDemo(port: Int?, out: (String) -> Unit, err: (String) -> Unit, network: Boolean): Launch {
    val chosen = choosePort(port, err) ?: return Launch.Exit(2)
    val fake = DemoData.fake()
    val demoServer = FakeGitLabServer.start(fake)
    val example = parseProfile(Launch::class.java.getResource("/profiles/example.json")!!.readText())
    val demoRequests = FakeRedmineServer.start(DemoData.fakeRequests())
    val profile = example.copy(
        deliveryTracker = example.deliveryTracker.copy(apiUrl = demoServer.apiUrl),
        requestTracker = example.requestTracker?.copy(apiUrl = demoRequests.apiUrl),
    )
    out("Demo tracker at ${demoServer.apiUrl}, project ${DemoData.PROJECT}, token ${DemoData.TOKEN}.")
    out("Demo request tracker at ${demoRequests.apiUrl}, requests ${DemoData.requests.first().first.id} to ${DemoData.requests.last().first.id}, key ${DemoData.REQUEST_KEY}.")
    val (store, file) = openDemoStore()
    return serve(profile, DemoData.TOKEN, DemoData.REQUEST_KEY, chosen, store, fake, demoServer, demoRequests, file, out, err, network = network)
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

private suspend fun serve(
    profile: Profile,
    token: String,
    requestKey: String?,
    port: Int,
    store: LocalStore,
    demo: FakeGitLab?,
    demoServer: FakeGitLabServer?,
    demoRequests: FakeRedmineServer?,
    demoStoreFile: Path?,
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
): Launch {
    val settings = profile.deliveryTracker
    val tracker = GitLabTracker(settings.apiUrl, settings.project, token, HttpClient(ClientCIO), descriptionWrites(profile, store))
    if (demo != null) {
        // The demo shows its project at the first page (storage R15); a real cache waits for the user's refresh.
        try {
            refreshCache(tracker, store, settings, profile.tracking())
        } catch (e: TrackerException) {
            err("refresh: ${e.message}")
        }
    }
    val server = embeddedServer(CIO, port = port, host = if (network) "0.0.0.0" else HOST) {
        val notice = Notice()
        val roles = RoleStore(store)
        val share = ShareLink(store, roles)
        install(KnownHosts) {
            if (network) {
                val machine = machineNames()
                others = { machine + listOfNotNull(withContext(Dispatchers.IO) { share.baseHost() }) }
            }
        }
        rolesFile?.let { importRolesFile(roles, it, err) }
        install(RoleGate) {
            this.roles = roles
            this.share = share
            if (network) fromAnotherMachine = ::fromAnotherMachine
        }
        homePage()
        rolesPages(roles, notice, share, network)
        sharePages(share, notice)
        settingsPage(profile, profileFile, dataFolder, env, keyring, notice)
        refreshRoute(profile, tracker, store, notice, err)
        backlogPage(profile, store, notice)
        backlogEdit(profile, tracker, store, notice, err)
        categorisationPage(profile, tracker, store, notice, err)
        milestonesPage(profile, tracker, store, notice, err)
        // Without its key the request tracker is not read (links R7).
        val requests = profile.requestTracker?.let { tracker -> requestKey?.let { RedmineTracker(tracker.apiUrl, it, HttpClient(ClientCIO)) } }
        val journal = Journal(store, profile)
        val linkSync = LinkSync(profile, store, requests, err, tracker, journal)
        linksPage(profile, store, notice, linkSync, share = share)
        workbookPages(profile, store, notice, linkSync)
        linkExports(profile, store, linkSync.links)
        syncPage(profile, store, notice, linkSync, tracker, err, journal)
        historyPage(profile, store)
        toDoPage(profile, store, notice)
        reportPage(profile, store)
        themesPages(profile, tracker, store, notice, err)
        releaseNotesPages(profile, tracker, store, notice, err)
    }.start(wait = false)
    out("HERMES ${HermesBuild.VERSION} is running at http://$HOST:$port/work-items (profile ${profile.name}). Press Ctrl+C to stop.")
    if (network) out("Network mode: other machines reach HERMES at http://${machineName() ?: "<address of this machine>"}:$port.")
    return Launch.Running(server, port, store, demo, demoServer, demoRequests, demoStoreFile)
}
