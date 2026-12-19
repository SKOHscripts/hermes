package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import io.ktor.http.HttpMethod
import io.ktor.server.application.plugin
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.routing.getAllRoutes
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.File
import java.net.Socket
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LaunchTest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    // The store of a launch goes to a directory of the test, never to the user's.
    private val env = mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to createTempDirectory("hermes-data").toString())

    private suspend fun run(vararg args: String, env: Map<String, String> = this.env) =
        launch(args.toList(), env, MemoryKeyring(), out::add, err::add) { null }

    /** build R5: `hermes --version` prints "HERMES <hermes.version of gradle.properties>" and exits 0. */
    @Test
    fun versionPrintsHermesVersion() = runTest {
        val version = File("../gradle.properties").readLines().single { it.startsWith("hermes.version=") }.substringAfter('=')
        assertEquals(Launch.Exit(0), run("--version"))
        assertEquals(listOf("HERMES $version"), out)
    }

    /** settings R6: `hermes --check-keyring` says where each secret of the profile comes from, with its length and never its value, and what the keyring answered when it gave none. */
    @Test
    fun checksTheKeyring() = runTest {
        val path = exampleProfile()
        val keyring = MemoryKeyring()
        suspend fun lines(env: Map<String, String> = emptyMap()): List<String> {
            out.clear()
            assertEquals(Launch.Exit(0), launch(listOf("--check-keyring", "--profile", path), env, keyring, out::add, err::add) { null })
            return out.toList()
        }
        assertEquals(
            listOf("Profile: $path", "Session bus: DBUS_SESSION_BUS_ADDRESS is not set", "example/delivery-tracker: not in the keyring", "example/request-tracker: not in the keyring"),
            lines(),
        )
        keyring.set("example/delivery-tracker", "glpat-secret")
        assertEquals(
            listOf("Session bus: DBUS_SESSION_BUS_ADDRESS is set", "example/delivery-tracker: present in the keyring (12 characters)", "example/request-tracker: given by the variable HERMES_REQUEST_TRACKER_KEY"),
            lines(mapOf("DBUS_SESSION_BUS_ADDRESS" to "unix:path=/run/user/1000/bus", "HERMES_REQUEST_TRACKER_KEY" to "key")).drop(1),
        )
        keyring.failure = "no Secret Service"
        assertEquals(listOf("example/delivery-tracker: not in the keyring (the keyring answered: no Secret Service)"), lines().drop(2).take(1))
        assertFalse(out.any { "glpat" in it })
        assertEquals(emptyList(), err)
        assertEquals(Launch.Exit(2), launch(listOf("--check-keyring", "--profile", "$path.missing"), emptyMap(), keyring, out::add, err::add) { null })
    }

    /** roles-permissions R10: every address the application serves asks for the right that its page needs; an address added to the application is added here with its right. */
    @Test
    fun everyAddressAsksForARight() = runTest {
        val running = assertIs<Launch.Running>(run("--profile", exampleProfile()))
        try {
            val served = running.server.application.plugin(RoutingRoot).getAllRoutes().mapNotNull { Regex("(.*?)/?\\(method:(\\w+)\\)").matchEntire("$it")?.destructured }
                .map { (path, method) -> "$method ${path.ifEmpty { "/" }}" to permissionFor(HttpMethod.parse(method), path.ifEmpty { "/" }) }
            assertEquals(
                mapOf(
                    null to "GET /, GET /login, GET /shared/{token}, POST /login, POST /login/setup, POST /logout",
                    Permission.OWN_SETTINGS to "GET /settings, POST /settings/secrets",
                    Permission.ADMIN_SETTINGS to "GET /roles, GET /roles/export.json, POST /roles, POST /roles/delete, POST /roles/share, POST /settings/profile",
                    Permission.HISTORY_READ to "GET /history",
                    Permission.LINKS_READ to "GET /links, GET /links/export.csv, GET /links/export.html, GET /links/export.pdf, GET /links/export.xlsx, GET /links/import",
                    Permission.LINKS_WRITE to "POST /links, POST /links/import, POST /links/sync, POST /links/{request}, POST /links/{request}/delete, POST /links/{request}/sync",
                    Permission.RELEASE_NOTES_READ to "GET /release-notes, GET /release-notes/{id}, GET /release-notes/{id}/export.pdf",
                    Permission.RELEASE_NOTES_WRITE to "POST /release-notes, POST /release-notes/{id}, POST /release-notes/{id}/delete, POST /release-notes/{id}/refresh",
                    Permission.DELIVERY_READ to "GET /categorisation, GET /milestones, GET /report, GET /sync, GET /sync/preview, GET /themes, GET /themes/{name}, GET /to-do, GET /work-items, " +
                        "GET /work-items.csv, GET /work-items/{number}/edit, POST /refresh",
                    Permission.PROJECT_MANAGE to "POST /milestones, POST /milestones/{id}, POST /sync, POST /themes, POST /themes/delete, POST /themes/rename",
                    Permission.WORK_ITEMS_WRITE to "POST /categorisation/{number}, POST /to-do/initiatives, POST /to-do/limit, POST /work-items/bulk, POST /work-items/{number}",
                ),
                served.groupBy({ it.second }, { it.first }).mapValues { it.value.sorted().joinToString(", ") },
            )
        } finally {
            running.stop()
        }
        // An address that no page has is the administrator's, and the right to write gives no more than its pages.
        assertEquals(listOf(Permission.ADMIN_SETTINGS, Permission.ADMIN_SETTINGS, Permission.ADMIN_SETTINGS), listOf(HttpMethod.Get to "/settings/other", HttpMethod.Post to "/", HttpMethod.Delete to "/linksmore").map { permissionFor(it.first, it.second) })
        assertEquals(Permission.LINKS_WRITE, permissionFor(HttpMethod.Delete, "/links/1"))
    }

    /** skeleton R10: the application listens on 127.0.0.1 only, on the first free port from 8000 to 8019 or on --port, and prints its address. */
    @Test
    fun listensOnLoopbackInPortRange() = runTest {
        val running = assertIs<Launch.Running>(run("--profile", exampleProfile()))
        try {
            assertTrue(running.port in 8000..8019, "${running.port}")
            assertEquals(listOf("HERMES ${com.skohscripts.hermes.core.HermesBuild.VERSION} is running at http://127.0.0.1:${running.port}/work-items (profile example). Press Ctrl+C to stop."), out)
            assertEquals(listOf("127.0.0.1"), running.server.engine.resolvedConnectors().map { it.host })
            HttpClient().use { client ->
                assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:${running.port}/other").status)
            }
            // The port it holds is busy for a second launch with --port.
            assertEquals(Launch.Exit(2), run("--profile", exampleProfile(), "--port", "${running.port}"))
            assertEquals("port ${running.port} is in use", err.single())
        } finally {
            running.stop()
        }
        for (port in listOf("0", "65536", "http")) {
            err.clear()
            assertEquals(Launch.Exit(2), run("--port", port))
            assertEquals("--port must be a number from 1 to 65535", err.first())
        }
    }

    /** skeleton R21: a request whose Host is no loopback name is refused on every route, and the loopback names are served. */
    @Test
    fun refusesAHostThatIsNotLoopback() = runTest {
        val running = assertIs<Launch.Running>(run("--demo"))
        try {
            // A raw socket: an HTTP client would write the Host itself.
            fun status(request: String, host: String) = Socket("127.0.0.1", running.port).use { socket ->
                socket.getOutputStream().write("$request HTTP/1.1\r\nHost: $host\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                socket.getInputStream().bufferedReader().readLine().split(' ')[1]
            }
            for (request in listOf("GET /to-do", "GET /work-items", "POST /to-do/limit", "POST /refresh", "GET /other")) {
                assertEquals("403", status(request, "rebound.example.org:${running.port}"), request)
            }
            assertEquals("403", status("GET /to-do", "127.0.0.1.example.org"))
            assertEquals("200", status("GET /to-do", "127.0.0.1:${running.port}"))
            assertEquals("200", status("GET /to-do", "localhost:${running.port}"))
            assertEquals("200", status("GET /to-do", "LOCALHOST"))
            assertEquals("303", status("POST /to-do/limit", "127.0.0.1:${running.port}"))
            assertEquals("404", status("GET /other", "localhost"))
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
    }

    /** exports-and-sharing R13: `--network` says where the other machines reach HERMES, and answers a Host that names the machine, by a loopback name, an address of an interface or its name; any other is refused. */
    @Test
    fun listensOnTheNetwork() = runTest {
        val running = assertIs<Launch.Running>(run("--demo", "--network"))
        try {
            assertEquals("Network mode: other machines reach HERMES at http://${machineName()}:${running.port}.", out.last())
            fun status(host: String, address: String = "127.0.0.1") = Socket(address, running.port).use { socket ->
                socket.getOutputStream().write("GET /login HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray())
                socket.getInputStream().bufferedReader().readLine().split(' ')[1]
            }
            assertEquals("200", status("127.0.0.1:${running.port}"))
            assertEquals("200", status("localhost"))
            assertEquals("403", status("rebound.example.org:${running.port}"))
            val names = machineNames()
            assertTrue("127.0.0.1" in names && machineName()!!.lowercase() in names, "$names")
            for (name in names.filter { ':' !in it }) assertEquals("200", status("$name:${running.port}"), name)
            // Through an interface of the network, the caller is another machine, and nobody is administrator yet.
            names.firstOrNull { Regex("\\d+(\\.\\d+){3}").matches(it) && !it.startsWith("127.") }?.let { assertEquals("403", status("$it:${running.port}", it)) }
        } finally {
            running.stop()
        }
    }

    /** skeleton R6, R10: an invalid profile stops the start with every problem, and a missing one with how to make it. */
    @Test
    fun stopsOnInvalidProfile() = runTest {
        val config = createTempDirectory("hermes-config").toFile()
        val path = File(config, "hermes/profile.json")
        assertEquals(Launch.Exit(2), run(env = env + ("XDG_CONFIG_HOME" to config.path)))
        assertEquals(listOf("no profile at $path: copy profiles/example.json there and edit it, or run hermes --demo"), err)

        err.clear()
        path.parentFile.mkdirs()
        path.writeText("""{"name": "Example", "deliveryTracker": {"provider": "gitlab", "project": "a/b"}, "token": "x"}""")
        assertEquals(Launch.Exit(2), run(env = env + ("XDG_CONFIG_HOME" to config.path)))
        assertEquals(
            listOf(
                "profile $path: token: unknown key",
                "profile $path: name: must match ^[a-z0-9][a-z0-9-]*$",
                "profile $path: deliveryTracker.apiUrl: required key missing",
            ),
            err,
        )
        assertEquals(emptyList(), out)
        config.deleteRecursively()
    }

    /** skeleton R10: an unknown option or an option without its value stops with the usage (exit 2). */
    @Test
    fun refusesUnknownOptions() = runTest {
        assertEquals(Launch.Exit(2), run("--verbose"))
        assertEquals(listOf("unknown option --verbose", USAGE), err)
        err.clear()
        assertEquals(Launch.Exit(2), run("--profile"))
        assertEquals("option --profile needs a value", err.first())
    }
}

