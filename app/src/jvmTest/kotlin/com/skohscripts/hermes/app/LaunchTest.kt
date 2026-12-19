package com.skohscripts.hermes.app

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.File
import java.net.Socket
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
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

