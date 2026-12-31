package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.ProtectionFile
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import java.io.File
import java.io.IOException
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import io.ktor.http.parameters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

class LaunchTest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    // The store and the first profile of a launch go to directories of the test, never to the user's.
    private val env = inClear(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to createTempDirectory("hermes-data").toString(), "XDG_CONFIG_HOME" to createTempDirectory("hermes-config").toString()))

    private suspend fun run(vararg args: String, env: Map<String, String> = this.env) =
        launch(args.toList(), env, MemoryKeyring(), out::add, err::add, invented = ::smallProject) { null }

    /** skeleton R26: `hermes --help`, alone or beside anything else, prints the usage and exits 0. */
    @Test
    fun printsTheUsage() = runTest {
        val lines = listOf(listOf("--help"), listOf("token", "set", "--help"), listOf("import", "--help"), listOf("shadow", "--help"), listOf("--unknown", "--help"))
        for (args in lines) assertEquals(Launch.Exit(0), run(*args.toTypedArray()), "$args")
        assertEquals(List(lines.size) { USAGE } to emptyList<String>(), out to err)
        assertTrue(USAGE.endsWith("\n       hermes --help | --version"), USAGE)
    }

    /** build R5: `hermes --version` prints "HERMES <hermes.version of gradle.properties>" and exits 0. */
    @Test
    fun versionPrintsHermesVersion() = runTest {
        val version = File("../gradle.properties").readLines().single { it.startsWith("hermes.version=") }.substringAfter('=')
        assertEquals(Launch.Exit(0), run("--version"))
        assertEquals(listOf("HERMES $version"), out)
    }

    /** settings R6, R17: `hermes --check-keyring` says where each secret of the profile comes from, with its length, the white space around it not counted, and never its value, and what the keyring answered when it gave none. */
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
        keyring.set("example/delivery-tracker", "glpat-secret\r\n")
        assertEquals(
            listOf("Session bus: DBUS_SESSION_BUS_ADDRESS is set", "example/delivery-tracker: present in the keyring (12 characters)", "example/request-tracker: given by the variable HERMES_REQUEST_TRACKER_KEY"),
            lines(mapOf("DBUS_SESSION_BUS_ADDRESS" to "unix:path=/run/user/1000/bus", "HERMES_REQUEST_TRACKER_KEY" to "key", "HERMES_DELIVERY_TRACKER_TOKEN" to " ")).drop(1),
        )
        // settings R17: one that was given for another address says which.
        keyring.set("example/delivery-tracker/address", "https://gitlab.example.com/api/v4 (gitlab)")
        assertEquals(
            "example/delivery-tracker: present in the keyring (12 characters), given for https://gitlab.example.com/api/v4 (gitlab), while the profile says https://gitlab.example.org/api/v4 (gitlab): not sent",
            lines()[2],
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
            val served = running.addresses().map { it to permissionFor(HttpMethod.parse(it.substringBefore(' ')), it.substringAfter(' ')) }
            assertEquals(
                mapOf(
                    null to "GET /, GET /assets/{...}, GET /features, GET /insights, GET /login, GET /shared/{token}, GET /unlock, POST /features/tips, POST /features/tour, POST /login, POST /login/setup, POST /logout, POST /unlock",
                    Permission.OWN_SETTINGS to "GET /restart, GET /settings, POST /settings/secrets",
                    // Choosing how the installation is protected and changing its passphrase are the administrator's (encryption R9, R11),
                    // as are forgetting, saving and restoring the learning base, turning learning on and choosing what it teaches (machine-learning R1, R8, R44, R67).
                    Permission.ADMIN_SETTINGS to "GET /learning/restore, GET /protect, GET /roles, GET /roles/export.json, GET /settings/add-tracker, GET /settings/labels, GET /settings/trackers/{name}, GET /settings/trackers/{name}/take-out, POST /learning/forget, POST /learning/restore, " +
                        "POST /learning/restore/confirm, POST /learning/restore/file, POST /learning/restore/give-up, POST /learning/restore/open, POST /learning/save, POST /learning/switch, POST /learning/training/contributions, POST /learning/training/selection, POST /product/people, POST /protect, " +
                        "POST /roles, POST /roles/delete, POST /roles/share, POST /settings/add-tracker, POST /settings/labels, POST /settings/passphrase, POST /settings/profile, POST /settings/trackers/{name}, POST /settings/trackers/{name}/take-out",
                    Permission.HISTORY_READ to "GET /history",
                    // What measures people has a right of its own (machine-learning R34).
                    Permission.LOAD_READ to "GET /load",
                    Permission.LINKS_READ to "GET /links, GET /links/export.csv, GET /links/export.html, GET /links/export.pdf, GET /links/export.xlsx, GET /links/import",
                    Permission.LINKS_WRITE to "POST /links, POST /links/import, POST /links/{request}, POST /links/{request}/delete",
                    Permission.RELEASE_NOTES_READ to "GET /release-notes, GET /release-notes/{id}, GET /release-notes/{id}/export.pdf, GET /release-notes/{name}/{id}, GET /release-notes/{name}/{id}/export.pdf",
                    Permission.RELEASE_NOTES_WRITE to "POST /release-notes, POST /release-notes/{id}, POST /release-notes/{id}/delete, POST /release-notes/{id}/refresh, " +
                        "POST /release-notes/{name}/{id}, POST /release-notes/{name}/{id}/delete, POST /release-notes/{name}/{id}/refresh",
                    Permission.DELIVERY_READ to "GET /categorisation, GET /categorisation/suggestions, GET /learning, GET /learning/training, GET /milestones, GET /milestones/{title}, GET /product, GET /product/closest, GET /product/releases/{id}, GET /product/subjects/{name}, GET /report, GET /sync, GET /sync/held, GET /sync/preview, GET /sync/progress, GET /themes, GET /themes/{name}, GET /to-do, GET /work-items, " +
                        "GET /work-items.csv, GET /work-items/similar, GET /work-items/{number}/edit, POST /refresh, POST /refresh/history",
                    Permission.PROJECT_MANAGE to "POST /links/sync, POST /links/{request}/sync, POST /milestones, POST /milestones/{id}, POST /product/releases/{id}/dates, POST /sync, POST /sync/dry-run, POST /themes, POST /themes/delete, POST /themes/rename",
                    Permission.WORK_ITEMS_WRITE to "POST /categorisation/suggestions, POST /categorisation/{number}, POST /insights/answer, POST /product/releases, POST /product/releases/{id}, POST /product/releases/{id}/aside, POST /product/same-work, POST /product/subjects/{name}, POST /to-do/initiatives, POST /to-do/limit, POST /to-do/taken, POST /work-items/bulk, POST /work-items/similar, POST /work-items/{number}",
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
            assertEquals(
                listOf(
                    "HERMES ${com.skohscripts.hermes.core.HermesBuild.VERSION} is running at http://127.0.0.1:${running.port}/work-items (profile example). Press Ctrl+C to stop.",
                    "The history of the work items is recorded in ${env["XDG_DATA_HOME"]}/hermes/learning.db at each refresh (profile key learning.record).",
                    "Dry run: nothing is written to the tracker.",
                ),
                out,
            )
            assertEquals(listOf("127.0.0.1"), running.server.engine.resolvedConnectors().map { it.host })
            HttpClient().use { client ->
                assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:${running.port}/other").status)
            }
            // The port it holds is busy for a launch on other data with --port (the same data: desktop R3).
            assertEquals(Launch.Exit(2), run("--profile", exampleProfile(), "--port", "${running.port}", env = env + ("XDG_DATA_HOME" to createTempDirectory("hermes-data").toString())))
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

    /** An encrypted installation in [directory], whose key is derived at a low cost. */
    private fun encrypted(directory: Path, passphrase: String = "correct horse battery") {
        createDataDirectory(directory)
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        Encrypting(directory).encrypt(protection, key)
    }

    /**
     * encryption R17: on an encrypted installation, `hermes --check-keyring` adds whether the keyring holds the
     * passphrase, or what the keyring answered, without the passphrase nor its length; on another installation it
     * adds nothing.
     */
    @Test
    fun checksTheKeyringForThePassphrase() = runTest {
        val path = exampleProfile()
        val keyring = MemoryKeyring()
        // The name holds the length of the passphrase on purpose: a directory may hold any number, and is not a leak.
        val data = createTempDirectory("hermes-data-21-")
        val env = mapOf("XDG_DATA_HOME" to "$data", "HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "HERMES_REQUEST_TRACKER_KEY" to "key")
        val directory = dataDirectory(env)
        suspend fun lines(): List<String> {
            out.clear()
            assertEquals(Launch.Exit(0), launch(listOf("--check-keyring", "--profile", path), env, keyring, out::add, err::add) { null })
            return out.drop(4)
        }
        // Undecided, then in clear: no passphrase to hold.
        assertEquals(emptyList(), lines())
        inClear(env)
        assertEquals(emptyList(), lines())
        Files.delete(directory.resolve(ProtectionFile.NAME))

        encrypted(directory)
        assertEquals(listOf("passphrase of $directory: not in the keyring"), lines())
        keyring.set(passphraseAccount(directory), "correct horse battery")
        assertEquals(listOf("passphrase of $directory: present in the keyring"), lines())
        assertFalse(out.any { "correct horse battery" in it || it.substringAfter("passphrase of $directory", "").any(Char::isDigit) })
        keyring.failure = "no Secret Service"
        assertEquals(listOf("passphrase of $directory: not in the keyring (the keyring answered: no Secret Service)"), lines())
        assertEquals(emptyList(), err)
    }

    /** demo R11: `hermes --demo` prints one line for each tracker of City Library, with its address, its project and its token, then that of the requests. */
    @Test
    fun printsTheTrackersOfTheDemo() = runTest {
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env, MemoryKeyring(), out::add, err::add) { null })
        try {
            val address = "http://127\\.0\\.0\\.1:\\d+"
            val lines = listOf(
                "Demo tracker website at $address/api/v4, project city-library/website, token demo-token\\.",
                "Demo tracker mobile at $address/api/v4, project city-library/mobile, token demo-token\\.",
                "Demo tracker cards at $address, project city-services/cards, token demo-token\\.",
                "Demo request tracker at $address, requests 4021 to 4038, key demo-key\\.",
            )
            for ((line, said) in lines.zip(out)) assertTrue(Regex(line).matches(said), said)
            assertTrue(out[lines.size].startsWith("HERMES ${HermesBuild.VERSION} is running at http://127.0.0.1:${running.port}/"), "$out")
            assertEquals(emptyList(), err)
        } finally {
            running.stop()
        }
    }

    /** demo R11: in place of its trackers, a demo that cannot start says why, exits 2 and leaves no folder behind it. */
    @Test
    fun saysWhyTheDemoDidNotStart() = runTest {
        fun folders() = Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith("hermes-demo") }.toList().toSet() }
        val before = folders()
        val launched = launch(listOf("--demo"), env, MemoryKeyring(), out::add, err::add, invented = { throw IOException("no port is free") }) { null }
        assertEquals(2, assertIs<Launch.Exit>(launched).code)
        assertEquals(listOf("The invented project did not start: no port is free"), err)
        assertEquals(emptyList(), out)
        assertEquals(before, folders())
    }

    /**
     * encryption R14: the demo asks for no passphrase and encrypts nothing, whatever the installation of the machine
     * is: it starts unlocked, serves its pages to any browser, offers no encryption, and leaves the data directory
     * and the keyring as they were.
     */
    @Test
    fun theDemoAsksForNoPassphrase() = runTest {
        val data = createTempDirectory("hermes-data")
        val env = mapOf("XDG_DATA_HOME" to "$data")
        val directory = dataDirectory(env)
        encrypted(directory)
        fun held() = Files.list(directory).use { all -> all.toList().associate { it.fileName.toString() to Files.readAllBytes(it).toList() } }
        val before = held()
        val keyring = MemoryKeyring()
        for (options in listOf(listOf("--demo"), listOf("--demo", "--no-window"))) {
            out.clear()
            val running = assertIs<Launch.Running>(launch(options, env + DISPLAY, keyring, out::add, err::add, Machine(appPath = null, window = { FakeWindow() }) { }, invented = ::smallProject) { null })
            try {
                assertFalse(running.locked)
                assertTrue(out.any { it.startsWith("HERMES ${com.skohscripts.hermes.core.HermesBuild.VERSION} is running at http://127.0.0.1:${running.port}/") }, "$out")
                assertFalse(out.any { "locked" in it || "passphrase" in it }, "$out")
                val client = HttpClient { followRedirects = false }
                try {
                    for (page in listOf("/work-items", "/to-do", "/learning")) assertEquals(HttpStatusCode.OK, client.get("http://127.0.0.1:${running.port}$page").status, page)
                    val settings = client.get("http://127.0.0.1:${running.port}/settings").bodyAsText()
                    assertFalse("Encryption" in settings || "passphrase" in settings, settings)
                    for (page in listOf("/unlock", "/protect")) assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:${running.port}$page").status, page)
                } finally {
                    client.close()
                }
                // Its store is the synthetic one, open from the start.
                running.store
            } finally {
                running.stop()
            }
        }
        assertEquals(before, held())
        assertEquals(emptyMap(), keyring.secrets)
        assertEquals(emptyList(), err)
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

    /** skeleton R23: every answer, a page, a form, a file of the theme, an unknown path or a refusal, forbids another site to show it in a frame. */
    @Test
    fun noAnswerIsShownInAFrame() = runTest {
        val running = assertIs<Launch.Running>(run("--demo"))
        try {
            fun headers(request: String, host: String = "127.0.0.1:${running.port}") = Socket("127.0.0.1", running.port).use { socket ->
                socket.getOutputStream().write("$request HTTP/1.1\r\nHost: $host\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.map { it.lowercase() }.toList()
            }
            for ((request, host) in listOf("GET /to-do", "POST /to-do/limit", "GET /assets/app.css", "GET /other").map { it to "127.0.0.1:${running.port}" } + ("GET /to-do" to "rebound.example.org")) {
                val answer = headers(request, host)
                assertTrue("content-security-policy: frame-ancestors 'none'" in answer && "x-frame-options: deny" in answer, "$request for $host: $answer")
            }
        } finally {
            running.stop()
        }
    }

    /** desktop R14, R15, R16: a second launch of another version or with another profile says which one runs and which one was asked, in the terminal and in the window, or in a file that it opens when the instance that runs cannot. */
    @Test
    fun saysWhichVersionAndWhichProfileRun() = runBlocking {
        val shop = exampleProfile()
        val api = exampleProfile()
        val started = mutableListOf<List<String>>()
        val window = FakeWindow()
        val machine = Machine(appPath = null, window = { window }) { started += it }
        suspend fun start(profile: String, vararg args: String) = launch(listOf("--profile", profile) + args, env + DISPLAY, MemoryKeyring(), out::add, err::add, machine) { null }
        val folder = Path.of(env.getValue("XDG_DATA_HOME"), "hermes")
        val lock = folder.resolve("instance.lock")
        val file = folder.resolve("already-running.txt")
        val version = HermesBuild.VERSION
        fun differs(runs: String) = "The one that runs is $runs; you asked for HERMES $version with the profile $api. Quit the one that runs, then start HERMES again."

        val service = assertIs<Launch.Running>(start(shop, "--no-window"))
        try {
            val already = "HERMES already runs at http://127.0.0.1:${service.port}/ (data folder $folder)."
            val other = differs("HERMES $version with the profile $shop")
            out.clear()
            assertEquals(Launch.Exit(0), start(shop, "--no-window"))
            assertEquals(listOf(already), out)
            out.clear()
            assertEquals(Launch.Exit(0), start(api, "--no-window"))
            assertEquals(listOf(already, other), out)
            assertTrue(started.isEmpty() && !Files.exists(file), "$started")
            // From the menu: no window to say it, so the file does.
            assertEquals(Launch.Exit(0), start(api))
            assertEquals(listOf(already, other), Files.readAllLines(file))
            assertEquals(listOf(listOf("xdg-open", "http://127.0.0.1:${service.port}/"), listOf("xdg-open", "$file")), started)
            // An older one, which left its port alone, has a window that cannot say it either.
            started.clear()
            Files.writeString(lock, "${service.port} window")
            assertEquals(Launch.Exit(0), start(api))
            assertEquals(differs("an older HERMES, which does not say its version"), Files.readAllLines(file).last())
            assertEquals(listOf(listOf("xdg-open", "$file")), started)
            assertEquals("$version\n$api", Files.readString(folder.resolve("activate")))
        } finally {
            service.stop()
        }

        // Taking the lock empties what a former run left.
        Files.delete(folder.resolve("activate"))
        Files.writeString(lock, "8000 window")
        InstanceLock.take(folder)!!.release()
        assertEquals("", Files.readString(lock))

        started.clear()
        Files.delete(file)
        val windowed = assertIs<Launch.Running>(start(shop))
        try {
            val home = "http://127.0.0.1:${windowed.port}/"
            HttpClient().use { client ->
                assertEquals(Launch.Exit(0), start(api))
                withTimeout(10.seconds) { while (window.opened.size < 2 || window.fronts.get() < 1) delay(10) }
                assertEquals(listOf(home, home), window.opened)
                val said = "You asked for HERMES $version with the profile $api. This window is still HERMES $version with the profile $shop: quit it, then start HERMES again."
                assertTrue(said in client.get(home).bodyAsText())
                assertTrue(said in client.get(home).bodyAsText(), "until it stops")
                assertEquals(Launch.Exit(0), start(shop))
                withTimeout(10.seconds) { while (window.fronts.get() < 2) delay(10) }
                assertFalse("You asked for" in client.get(home).bodyAsText())
            }
            assertTrue(started.isEmpty() && !Files.exists(file), "$started")
        } finally {
            windowed.stop()
        }
        assertEquals(emptyList(), err)
    }

    /** desktop R3, R14: a second launch on the same data folder starts nothing and says where the first runs; it brings the window of the first to the front, or opens a browser when the first has none, unless it is told not to; the lock is freed when the first stops; a demo is not counted. */
    @Test
    fun runsOncePerDataFolder() = runTest {
        val path = exampleProfile()
        val started = mutableListOf<List<String>>()
        val window = FakeWindow()
        val machine = Machine(appPath = null, window = { window }) { started += it }
        suspend fun start(vararg args: String) = launch(listOf("--profile", path) + args, env + DISPLAY, MemoryKeyring(), out::add, err::add, machine) { null }
        val first = assertIs<Launch.Running>(start("--no-window"))
        val folder = "${env["XDG_DATA_HOME"]}/hermes"
        try {
            assertEquals("${first.port} \n${HermesBuild.VERSION}\n$path", Files.readString(Path.of(folder, "instance.lock")))
            out.clear()
            assertEquals(Launch.Exit(0), start("--no-window"))
            assertEquals(listOf("HERMES already runs at http://127.0.0.1:${first.port}/ (data folder $folder)."), out)
            assertTrue(started.isEmpty(), "$started")
            // The first runs as a service: a second launch opens it in a browser, not in a window whose closing would stop nothing.
            assertEquals(Launch.Exit(0), start())
            assertEquals(listOf(listOf("xdg-open", "http://127.0.0.1:${first.port}/")), started)
            assertEquals(emptyList(), window.opened)
            // A demo has data of its own.
            assertIs<Launch.Running>(run("--demo")).stop()
        } finally {
            first.stop()
        }
        started.clear()
        val next = assertIs<Launch.Running>(start())
        try {
            assertEquals(listOf("http://127.0.0.1:${next.port}/"), window.opened)
            assertEquals(Launch.Exit(0), start("--no-window"))
            assertFalse(Files.exists(Path.of(folder, "activate")))
            assertEquals(Launch.Exit(0), start())
            for (i in 1..100) if (window.fronts.get() == 0) Thread.sleep(50)
            assertEquals(1, window.fronts.get())
            assertFalse(Files.exists(Path.of(folder, "activate")))
            assertTrue(started.isEmpty() && window.opened.size == 1, "$started ${window.opened}")
        } finally {
            next.stop()
        }
        assertEquals(emptyList(), err)
    }

    /** desktop R18, R20: started with a window from an image, "Features" and a home page that nothing fills yet offer the demo, which starts the launcher with --demo alone, once while it runs; nothing without window, outside an image or in a demo, and another site is refused. */
    @Test
    fun opensTheDemo() = runTest {
        assertEquals(Permission.OWN_SETTINGS, permissionFor(HttpMethod.Post, "/demo"))
        val started = mutableListOf<List<String>>()
        var runs = true
        val launcher = Path.of("/opt/hermes/bin/hermes")
        suspend fun start(args: List<String>, appPath: Path? = launcher) = assertIs<Launch.Running>(
            launch(args, inClear(env + DISPLAY), MemoryKeyring(), out::add, err::add, Machine(appPath, window = { FakeWindow() }, spawn = { started += it; { runs } }) { }, invented = ::smallProject) { null },
            "$err",
        )
        val button = "action=\"/demo\""
        val running = start(emptyList())
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                for (page in listOf("/", "/features")) assertTrue(button in client.get("$address$page").bodyAsText(), page)
                assertEquals(HttpStatusCode.Forbidden, client.submitForm("$address/demo") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
                assertEquals(emptyList(), started)
                suspend fun press(): String {
                    val answer = client.submitForm("$address/demo", parameters { append("from", "/features") })
                    assertEquals("/features", answer.headers[HttpHeaders.Location])
                    return visible(client.get("$address/features").bodyAsText())
                }
                assertTrue("The demo is starting" in press())
                assertTrue("The demo is already open" in press())
                assertEquals(listOf(listOf("$launcher", "--demo")), started)
                runs = false
                assertTrue("The demo is starting" in press())
                assertEquals(2, started.size)
            }
        } finally {
            running.stop()
        }
        // Neither a shared view nor a role without "own settings" has the button; who has the right has it.
        fun button(viewer: Viewer) = createHTML().div { demoButton(installation(opensDemo = true), viewer, "/") }
        assertTrue(button in button(Viewer("Lead", setOf(Permission.OWN_SETTINGS), open = false)))
        assertFalse(button in button(Viewer("Reader", setOf(Permission.DELIVERY_READ), open = false)))
        assertFalse(button in button(Viewer(null, setOf(Permission.OWN_SETTINGS), open = false, shared = true)))
        assertEquals("demo.failed", Machine(launcher, spawn = { throw IOException() }) { }.openDemo())
        for ((args, appPath) in listOf(listOf("--no-window") to launcher, emptyList<String>() to null, listOf("--demo") to launcher)) {
            val other = start(args, appPath)
            try {
                HttpClient().use { client ->
                    val address = "http://127.0.0.1:${other.port}"
                    for (page in listOf("/", "/features")) assertFalse(button in client.get("$address$page").bodyAsText(), "$args $page")
                    assertEquals(HttpStatusCode.NotFound, client.submitForm("$address/demo").status, "$args")
                }
            } finally {
                other.stop()
            }
        }
    }

    /** desktop R19: the demo is started as from the desktop, without the mark that the launcher of the running HERMES left in its environment. */
    @Test
    fun startsTheDemoWithoutTheMarkOfTheLauncher() {
        val program = ProcessBuilder("hermes").apply { environment()["_JPACKAGE_LAUNCHER"] = "1" }
        assertFalse("_JPACKAGE_LAUNCHER" in apart(program).environment())
    }

    /** desktop R19: what the window of a demo writes goes to a temporary folder of its own, gone at its stop; the data folder is not even created. */
    @Test
    fun keepsADemoOutOfTheData() = runTest {
        val shown = FakeWindow()
        val data = createTempDirectory("demo-data")
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), env + DISPLAY + ("XDG_DATA_HOME" to "$data"), MemoryKeyring(), out::add, err::add, Machine(appPath = null, window = { shown }) { }, invented = ::smallProject) { null })
        // The window folder is "hermes/window" of the folder of the demo.
        val folder = shown.folders.single().parent.parent
        try {
            assertFalse(folder.startsWith(data), "$folder")
            assertTrue(folder.exists())
        } finally {
            running.stop()
        }
        assertFalse(folder.exists())
        assertEquals(emptyList(), data.listDirectoryEntries())
    }

    /** desktop R4: started with a window, every page shows "Quit", which answers that HERMES is stopping and asks the launch to stop, as closing the window does; from another site it is refused; without a window neither the button nor the address exists. */
    @Test
    fun quitsFromTheWindow() = runTest {
        assertEquals(Permission.OWN_SETTINGS, permissionFor(HttpMethod.Post, "/quit"))
        val shown = FakeWindow()
        suspend fun start(vararg args: String) = assertIs<Launch.Running>(launch(listOf("--demo") + args, env + DISPLAY, MemoryKeyring(), out::add, err::add, Machine(appPath = null, window = { shown }) { }, invented = ::smallProject) { null })
        val window = start()
        try {
            // The window opened on the home page.
            assertEquals(listOf("http://127.0.0.1:${window.port}/"), shown.opened)
            assertTrue("The window is open." in out, "$out")
            HttpClient().use { client ->
                val address = "http://127.0.0.1:${window.port}"
                val page = client.get("$address/work-items").bodyAsText()
                assertTrue("<form action=\"/quit\" method=\"post\">" in page && ">Quit</button>" in page, page)
                assertEquals(HttpStatusCode.Forbidden, client.post("$address/quit") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
                assertFalse(window.ending.isCompleted)
                val stopping = client.post("$address/quit") { header(HttpHeaders.Origin, address) }
                assertEquals(HttpStatusCode.OK, stopping.status)
                assertTrue("<h1>HERMES is stopping</h1>" in stopping.bodyAsText())
                assertEquals(Ending.QUIT, window.ending.await())
            }
        } finally {
            window.stop()
        }
        val closed = start()
        try {
            assertFalse(closed.ending.isCompleted)
            shown.close()
            assertEquals(Ending.QUIT, closed.ending.await())
        } finally {
            closed.stop()
        }
        val plain = start("--no-window")
        try {
            HttpClient().use { client ->
                assertFalse("/quit" in client.get("http://127.0.0.1:${plain.port}/work-items").bodyAsText())
                assertEquals(HttpStatusCode.NotFound, client.post("http://127.0.0.1:${plain.port}/quit").status)
            }
        } finally {
            plain.stop()
        }
    }

    /** desktop R13: the button of "Settings", which each other page has while what was saved waits (settings R4), restarts HERMES in this process, on the same port, in the same window and with the same options, and what was saved applies; no browser opens, and neither a file nor a connection stays open; another site is refused; closing the window afterwards stops HERMES; without window there is neither button nor address. */
    @Test
    fun restartsFromThePage() = runBlocking {
        assertEquals(Permission.OWN_SETTINGS, permissionFor(HttpMethod.Post, "/restart"))
        val button = "<form action=\"/restart\" method=\"post\""
        val data = createTempDirectory("hermes-restart").toRealPath()
        val env = inClear(env + ("XDG_DATA_HOME" to "$data")) + DISPLAY
        val profile = File(exampleProfile())
        fun rename(name: String) = profile.writeText(profile.readText().replaceFirst(Regex("\"name\": \"[a-z]+\""), "\"name\": \"$name\""))
        val window = FakeWindow()
        val browsers = mutableListOf<List<String>>()
        // Linux says what a program holds open: files, and a selector for each server or client that is not closed.
        fun held() = Path.of("/proc/self/fd").takeIf(Files::isDirectory)?.let { all -> Files.list(all).use { it.toList() } }.orEmpty().mapNotNull { runCatching { "${Files.readSymbolicLink(it)}" }.getOrNull() }
        fun selectors() = held().count { "eventpoll" in it }
        val selectors = selectors()
        suspend fun opened(times: Int) = withTimeout(30.seconds) { while (window.opened.size < times) delay(20) }
        // The port that a start would take, which is free again when HERMES restarts.
        val lower = (8000..8019).firstNotNullOf { runCatching { ServerSocket(it, 1, InetAddress.getLoopbackAddress()) }.getOrNull() }
        val code = async(Dispatchers.IO) {
            hermes(listOf("--profile", profile.path, "--dry-run"), env, MemoryKeyring(), out::add, err::add, Machine(appPath = null, window = { window }) { browsers += it }, unread = false) { null }
        }
        opened(1)
        lower.close()
        val address = window.opened.single().removeSuffix("/")
        assertTrue(address.substringAfterLast(':').toInt() > lower.localPort, address)
        // Its connection stays open while HERMES restarts, as that of a browser does.
        val before = HttpClient { followRedirects = false }
        for (path in listOf("/settings", "/")) assertFalse(button in before.get("$address$path").bodyAsText())
        rename("renamed")
        assertTrue(button in before.get("$address/settings").bodyAsText())
        for (path in listOf("/", "/work-items", "/features")) before.get("$address$path").bodyAsText().let { assertTrue("$button" in it && "What you saved in “Settings” applies once HERMES restarts." in it, path) }
        assertEquals(HttpStatusCode.Forbidden, before.post("$address/restart") { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
        assertEquals("/settings", before.get("$address/restart").headers[HttpHeaders.Location])
        assertEquals("/restart", before.post("$address/restart").headers[HttpHeaders.Location])
        val page = before.get("$address/restart").bodyAsText()
        assertTrue("<meta content=\"3\" http-equiv=\"refresh\">" in page && "<h1>HERMES is restarting</h1>" in page, page)
        opened(2)
        assertEquals(listOf("$address/", "$address/restart"), window.opened)
        assertEquals(listOf("(profile example)", "(profile renamed)"), out.filter { " is running at $address/work-items " in it }.map { it.substringAfter("work-items ").substringBefore('.') })
        assertEquals(2, out.count { it == "Dry run: nothing is written to the tracker." }, "$out")
        HttpClient { followRedirects = false }.use { after ->
            assertEquals("/settings", after.get("$address/restart").headers[HttpHeaders.Location])
            val back = after.get("$address/settings").bodyAsText()
            assertTrue("<p role=\"status\">HERMES restarted: what you saved applies.</p>" in back && button !in back, back)
        }
        window.close()
        assertEquals(0, withTimeout(30.seconds) { code.await() })
        before.close()
        assertEquals(emptyList(), browsers + err)
        assertEquals(emptyList(), held().filter { it.startsWith("$data") })
        withTimeout(30.seconds) { while (selectors() > selectors) delay(20) }

        val plain = assertIs<Launch.Running>(launch(listOf("--profile", profile.path, "--no-window"), env, MemoryKeyring(), out::add, err::add) { null })
        try {
            rename("again")
            HttpClient { followRedirects = false }.use { client ->
                for (path in listOf("/settings", "/")) assertFalse(button in client.get("http://127.0.0.1:${plain.port}$path").bodyAsText())
                assertEquals(HttpStatusCode.NotFound, client.post("http://127.0.0.1:${plain.port}/restart").status)
            }
            assertFalse(plain.ending.isCompleted)
        } finally {
            plain.stop()
        }
    }

    /** desktop R5: a start writes no entry; one with a window from an image proposes it, a demo, a start without window or outside an image does not. */
    @Test
    fun proposesTheMenuEntryOfAnImage() = runTest {
        val profile = listOf("--profile", exampleProfile())
        val image = Path.of("/opt/hermes/bin/hermes")
        suspend fun proposed(appPath: Path?, args: List<String>): Pair<Boolean, HttpStatusCode> {
            val running = assertIs<Launch.Running>(launch(args, env + DISPLAY, MemoryKeyring(), out::add, err::add, Machine(appPath, window = { FakeWindow() }) { }, invented = ::smallProject) { null })
            return try {
                HttpClient().use { client ->
                    val address = "http://127.0.0.1:${running.port}"
                    ("Add HERMES to the applications menu" in client.get("$address/").bodyAsText()) to client.post("$address/settings/menu-entry").status
                }
            } finally {
                running.stop()
            }
        }
        if (System.getProperty("os.name").startsWith("Linux")) assertTrue(proposed(image, profile).first)
        for ((appPath, args) in listOf(image to profile + "--no-window", image to listOf("--demo"), null to profile)) {
            assertEquals(false to HttpStatusCode.NotFound, proposed(appPath, args), "$appPath $args")
        }
        assertFalse(Files.exists(dataDirectory(env).resolveSibling("applications")))
    }

    /** desktop R7: the roles file next to the image is taken when the data folder has none, and the one of the data folder first. */
    @Test
    fun takesTheRolesOfTheImage() = runTest {
        val path = exampleProfile()
        val image = createTempDirectory("hermes-image")
        Files.createDirectories(image.resolve("bin"))
        val machine = Machine(appPath = image.resolve("bin/hermes-desktop")) { }
        fun roles(name: String) = """{"$name": {"permissions": ["settings.admin"], "passwordHash": "00ff", "salt": "abcd"}}"""
        suspend fun names(): Set<String> {
            val running = assertIs<Launch.Running>(launch(listOf("--profile", path), env, MemoryKeyring(), out::add, err::add, machine) { null })
            return try {
                RoleStore(running.store).roles().keys
            } finally {
                running.stop()
            }
        }
        assertEquals(emptySet(), names())
        Files.writeString(image.resolve("roles.json"), roles("FromTheImage"))
        assertEquals(setOf("FromTheImage"), names())

        // Another data folder, with a file of its own: it comes first.
        val data = createTempDirectory("hermes-data")
        Files.createDirectories(data.resolve("hermes"))
        Files.writeString(data.resolve("hermes/roles.json"), roles("FromTheData"))
        val running = assertIs<Launch.Running>(launch(listOf("--profile", path), inClear(env + ("XDG_DATA_HOME" to "$data")), MemoryKeyring(), out::add, err::add, machine) { null })
        try {
            assertEquals(setOf("FromTheData"), RoleStore(running.store).roles().keys)
        } finally {
            running.stop()
        }
        assertEquals(emptyList(), err)
    }

    /** work-queues R35: a profile that names French gives pages in French, which say so; the default and the demo stay in English. */
    @Test
    fun speaksTheLanguageOfTheProfile() = runTest {
        val french = createTempDirectory("hermes-profile").resolve("profile.json")
        Files.writeString(french, File(exampleProfile()).readText().replaceFirst("{", "{\n  \"language\": \"fr\","))
        suspend fun page(vararg args: String): String {
            val running = assertIs<Launch.Running>(run(*args))
            return try {
                HttpClient().use { it.get("http://127.0.0.1:${running.port}/work-items").bodyAsText() }
            } finally {
                running.stop()
            }
        }
        try {
            val html = page("--profile", "$french")
            for (part in listOf("<html lang=\"fr\">", "<title>Fiches · HERMES</title>", "<h1>Fiches</h1>", "<li><a href=\"/to-do\">À faire</a></li>", "Le cache ne contient aucune fiche\u202F: rafraîchissez le backlog.")) {
                assertTrue(part in html, "$part\n$html")
            }
            for (args in listOf(listOf("--profile", exampleProfile()), listOf("--demo"))) {
                val english = page(*args.toTypedArray())
                assertTrue("<html lang=\"en\">" in english && "<h1>Work items</h1>" in english, english)
            }
        } finally {
            useLanguage("en")
        }
        // Another language is a problem of the profile.
        Files.writeString(french, File(exampleProfile()).readText().replaceFirst("{", "{\n  \"language\": \"de\","))
        err.clear()
        assertEquals(Launch.Exit(2), run("--profile", "$french"))
        assertTrue(err.any { "language" in it }, "$err")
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

    /** skeleton R8, R24: a start without anything copies the example profile to the default path and opens the pages, which ask nothing of the tracker and say what to give; the token typed there serves at once, and the next start, which leaves the profile as it is. */
    @Test
    fun startsWithoutProfileNorToken() = runTest {
        val path = Path.of(env["XDG_CONFIG_HOME"]!!, "hermes", "profile.json")
        val keyring = MemoryKeyring()
        suspend fun start() = assertIs<Launch.Running>(launch(emptyList(), env - TOKEN_VARIABLE, keyring, out::add, err::add) { null }, "$err")
        val missing = "The delivery tracker has no token, so HERMES reads nothing."
        HttpClient { followRedirects = false }.use { client ->
            val first = start()
            try {
                val address = "http://127.0.0.1:${first.port}"
                assertEquals("No profile yet: the example is copied to $path. Change it on the page \"Settings\".", out.first())
                assertEquals(File("../profiles/example.json").readText(), Files.readString(path))
                assertTrue(err.single().startsWith("no token for the delivery tracker of profile example: "), "$err")
                val home = client.get("$address/").bodyAsText()
                assertTrue(missing in home && "<a href=\"/settings\">Settings</a>" in home, home)
                for (reading in listOf("/refresh?back=/work-items" to "/work-items", "/refresh/history" to "/milestones")) client.post("$address${reading.first}")
                assertEquals("refresh: The refresh failed: the tracker has no token, give it on the page \"Settings\". The cache is as it was.", err[1])
                client.submitForm("$address/settings/secrets", Parameters.build { append("token", TEST_TOKEN) })
                assertFalse(missing in client.get("$address/").bodyAsText())
            } finally {
                first.stop()
            }
            val profile = readingNothing(Files.readString(path)).replace("\"example\"", "\"example\", \"language\": \"en\"")
            Files.writeString(path, profile)
            out.clear()
            err.clear()
            val next = start()
            try {
                assertTrue(out.first().startsWith("HERMES ") && err.isEmpty(), "$out $err")
                assertFalse(missing in client.get("http://127.0.0.1:${next.port}/").bodyAsText())
                assertEquals(profile, Files.readString(path))
            } finally {
                next.stop()
            }
        }
    }

    /** settings R9: with a token typed on the page while HERMES runs, HERMES reads the project by itself, then at each refresh, and with one that is cleared no more; one typed with another address does not reach the tracker that runs. */
    @Test
    fun readsWithATokenJustTyped() = runBlocking {
        val example = File("../profiles/example.json").readText()
        val project = parseProfile(example).deliveryTracker.project
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(project, listOf(WorkItem(12, "Export the report", WorkItemState.OPEN, ""))) }
        val server = FakeGitLabServer.start(fake)
        val path = createTempDirectory("live-token").resolve("profile.json")
        Files.writeString(path, example.replace(Regex("\"apiUrl\": \"[^\"]*/api/v4\""), "\"apiUrl\": \"${server.apiUrl}\""))
        val running = assertIs<Launch.Running>(launch(listOf("--profile", "$path"), env - TOKEN_VARIABLE, MemoryKeyring(), out::add, err::add) { null }, "$err")
        try {
            HttpClient { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                suspend fun refreshed(): String {
                    client.post("$address/refresh?back=/work-items")
                    return noticeOf(client.get("$address/work-items").bodyAsText())!!
                }
                /** Presses the button, then opens the page that a browser goes to. */
                suspend fun save(vararg fields: Pair<String, String>) {
                    client.submitForm("$address/settings/secrets", Parameters.build { fields.forEach { (name, value) -> append(name, value) } })
                    client.get("$address/settings")
                }
                assertEquals("failed: The refresh failed: the tracker has no token, give it on the page &quot;Settings&quot;. The cache is as it was.", refreshed())
                // The file names another address by now, as after a save that nobody restarted for.
                val text = Files.readString(path)
                Files.writeString(path, text.replace(server.apiUrl, "https://other.example.org/api/v4"))
                save("token" to "for-another-address")
                assertEquals("failed: The refresh failed: the token is stored, restart HERMES to use it. The cache is as it was.", refreshed())
                Files.writeString(path, text)
                save("token" to TEST_TOKEN)
                withTimeout(30.seconds) { while (running.store.refreshedAt(server.apiUrl, project) == null) delay(20) }
                assertEquals("Refreshed: 1 work items read, 1 open, 0 closed, 0 no longer listed.", refreshed())
                save("clear:token" to "on")
                assertEquals("failed: The refresh failed: the tracker has no token, give it on the page &quot;Settings&quot;. The cache is as it was.", refreshed())
            }
        } finally {
            running.stop()
            server.stop()
        }
    }

    /**
     * skeleton R25: with the profile that a first start copies, where only the trackers and their secrets are given, a synchronisation writes no address of the example: a blocker is its number,
     * which the tracker makes a link of, and a request leads to the request tracker of the profile. The next one has nothing to put right.
     */
    @Test
    fun writesNoAddressOfTheExample() = runTest {
        val project = "acme/app"
        fun item(number: Long, description: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "https://gitlab.example.com/$project/-/issues/$number", description, projectId = 1)
        val fake = FakeGitLab(TEST_TOKEN).apply { addProject(project, listOf(item(1, "Goal\n\n## Blocked by\n\n#2\n"), item(2, "Goal"))) }
        val tracker = FakeGitLabServer.start(fake)
        val requests = FakeRedmineServer.start(FakeRedmine("key").apply { addRequest(Request(101, "Export for all", "New", "Batch A", "0.2")) })
        val path = Path.of(env["XDG_CONFIG_HOME"]!!, "hermes", "profile.json")
        val configured = File("../profiles/example.json").readText()
            .replace("\"apiUrl\": \"https://gitlab.example.org/api/v4\"", "\"apiUrl\": \"${tracker.apiUrl}\"").replace("\"project\": \"example-group/example-project\"", "\"project\": \"$project\"")
            .replace("\"apiUrl\": \"https://requests.example.org\"", "\"apiUrl\": \"${requests.apiUrl}\"")
        Files.createDirectories(path.parent)
        Files.writeString(path, configured)
        val running = assertIs<Launch.Running>(run(env = env + (REQUEST_KEY_VARIABLE to "key")), "$err")
        try {
            HttpClient { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                suspend fun send(path: String, vararg fields: Pair<String, String>) = client.submitForm("$address$path", Parameters.build { fields.forEach { (name, value) -> append(name, value) } })
                send("/links", "request" to "101", "workItems" to "1")
                send("/sync/dry-run", "state" to "off", "confirm" to "yes")
                send("/sync")
                while (client.get("$address/sync/progress").status != HttpStatusCode.SeeOther) Thread.sleep(20)
                val written = fake.workItem(project, 1).description
                assertTrue("\n| [#101](${requests.apiUrl}/issues/101) | Request |" in written && "\n| #2 | Tracker |" in written, written)
                assertFalse("example.org" in fake.writes.joinToString { "${it.body}" })
                assertTrue("<p class=\"empty\">Nothing to write.</p>" in client.get("$address/sync/preview").bodyAsText())
                // The page of the links leads to the request too.
                assertTrue("<a href=\"${requests.apiUrl}/issues/101\">#101</a>" in client.get("$address/links").bodyAsText())
            }
        } finally {
            running.stop()
            tracker.stop()
            requests.stop()
        }
    }

    /** providers R5: with secrets that a request cannot carry, the pages open and say to copy them again; nothing of them is in a page, in an output or in the data folder. */
    @Test
    fun keepsNothingOfASecretItCannotSend() = runTest {
        val refused = "the token holds a line break or another character that a request cannot carry, copy it again"
        val parts = listOf("LEFT-of-the-token", "RIGHT-of-the-token", "LEFT-of-the-key", "RIGHT-of-the-key")
        val running = assertIs<Launch.Running>(run("--profile", exampleProfile(), env = env + mapOf(TOKEN_VARIABLE to "${parts[0]}\r${parts[1]}", REQUEST_KEY_VARIABLE to "${parts[2]}\n${parts[3]}")))
        val pages = mutableListOf<String>()
        try {
            HttpClient { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                client.submitForm("$address/links", Parameters.build { append("request", "101"); append("workItems", "12") })
                for (action in listOf("/refresh?back=/work-items", "/refresh/history", "/sync")) client.post("$address$action")
                // The synchronisation keeps its entries when it ends, which the answer may not wait for.
                while (refused !in client.get("$address/history").bodyAsText()) Thread.sleep(50)
                for (path in listOf("/", "/links", "/history", "/sync", "/work-items", "/milestones", "/learning", "/settings")) pages += client.get("$address$path").bodyAsText()
            }
        } finally {
            running.stop()
        }
        assertTrue(refused in pages[1] && err.any { refused in it })
        val kept = Files.walk(Path.of(env["XDG_DATA_HOME"]!!)).use { all -> all.toList().filter(Files::isRegularFile).map { String(Files.readAllBytes(it), Charsets.ISO_8859_1) } }
        assertTrue(kept.any { refused in it })
        assertEquals(emptyList(), parts.filter { part -> (pages + out + err + kept).any { part in it } })
    }

    /** skeleton R24: on a system in French, the first profile asks for French, and its pages speak it; a profile that exists stays as it is. */
    @Test
    fun writesTheFirstProfileInFrench() = runTest {
        val path = Path.of(env["XDG_CONFIG_HOME"]!!, "hermes", "profile.json")
        val example = File("../profiles/example.json").readText()
        suspend fun language(): String {
            val running = assertIs<Launch.Running>(run(env = env - TOKEN_VARIABLE + ("LANG" to "fr_FR.UTF-8")), "$err")
            return try {
                HttpClient().use { it.get("http://127.0.0.1:${running.port}/work-items").bodyAsText() }.substringAfter("<html lang=\"").substringBefore('"')
            } finally {
                running.stop()
            }
        }
        Files.createDirectories(path.parent)
        Files.writeString(path, example)
        try {
            assertEquals("en" to example, language() to Files.readString(path))
            Files.delete(path)
            assertEquals("fr" to example.replaceFirst("{", "{\n  \"language\": \"fr\","), language() to Files.readString(path))
        } finally {
            useLanguage("en")
        }
        // The first variable that is not empty wins, and a code of three letters is another language.
        for ((locale, french) in listOf(
            mapOf("LC_ALL" to "", "LC_MESSAGES" to "fr", "LANG" to "en_GB.UTF-8") to true, mapOf("LC_ALL" to "C.UTF-8", "LANG" to "fr_FR.UTF-8") to false,
            mapOf("LANG" to "frp_FR.UTF-8") to false, emptyMap<String, String>() to false,
        )) assertEquals(french, firstProfile(locale) != example, "$locale")
    }

    /** skeleton R6, R10, R24: an invalid profile stops the start with every problem; a profile that is named and missing stops it with how to make one, as it stops the commands that are no start, and nothing is created. */
    @Test
    fun stopsOnInvalidProfile() = runTest {
        val config = createTempDirectory("hermes-config").toFile()
        val path = File(config, "hermes/profile.json")
        for (args in listOf(listOf("--profile", "$path"), listOf("token", "set"), listOf("--check-keyring"))) {
            assertEquals(Launch.Exit(2), run(*args.toTypedArray(), env = env + ("XDG_CONFIG_HOME" to config.path)))
            assertEquals(listOf("no profile at $path: start HERMES once without --profile, which writes a first one, or run hermes --demo"), err)
            err.clear()
        }
        assertEquals(emptyList(), config.list()!!.toList())
        // A folder that cannot be created.
        assertEquals(Launch.Exit(2), run(env = env + ("XDG_CONFIG_HOME" to File(config, "file").apply { writeText("") }.path)))
        assertTrue(err.single().startsWith("profile $config/file/hermes/profile.json: cannot be written: "), "$err")

        err.clear()
        path.parentFile.mkdirs()
        path.writeText("""{"name": "Example", "deliveryTracker": {"provider": "gitlab", "project": "a/b"}, "token": "x"}""")
        assertEquals(Launch.Exit(2), run(env = env + ("XDG_CONFIG_HOME" to config.path)))
        assertEquals(
            listOf(
                "profile $path: token: unknown key",
                "profile $path: name: expected lower-case letters, digits and hyphens only, as my-product",
                "profile $path: deliveryTracker.apiUrl: required key missing",
            ),
            err,
        )
        assertEquals(emptyList(), out)
        config.deleteRecursively()
    }

    /** skeleton R6: a profile that holds a key no longer used starts all the same, and the error output names the key once. */
    @Test
    fun saysThatAKeyIsNoLongerUsed() = runTest {
        val path = exampleProfile()
        File(path).run { writeText(readText().replaceFirst("\"dependencies\": {", "\"dependencies\": {\"requestLink\": \"(\",")) }
        val running = run("--profile", path)
        assertEquals(listOf("profile $path: dependencies.requestLink: no longer used, it can stay"), err)
        assertIs<Launch.Running>(running).stop()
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

