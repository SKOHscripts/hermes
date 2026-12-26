package com.skohscripts.hermes.app

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTest {
    private val folder = createTempDirectory("desktop-test")
    private val data = folder.resolve("data/hermes")
    private val started = mutableListOf<List<String>>()
    private val machine = Machine(appPath = null) { started += it }

    private fun program(name: String, directory: Path = folder.resolve("bin")): Path {
        Files.createDirectories(directory)
        return directory.resolve(name).also { Files.writeString(it, "#!/bin/sh\n").toFile().setExecutable(true) }
    }

    private fun env(vararg more: Pair<String, String>) = mapOf("PATH" to "${folder.resolve("none")}:${folder.resolve("bin")}", "XDG_DATA_HOME" to "${folder.resolve("data")}") + more

    private fun opened(vararg more: Pair<String, String>, machine: Machine = this.machine): List<List<String>> {
        started.clear()
        openBrowser("http://127.0.0.1:8003/", env(*more), data, machine)
        return started.toList()
    }

    private fun window(browser: String) = listOf(browser, "--user-data-dir=$data/browser", "--class=HERMES", "--no-first-run", "--app=http://127.0.0.1:8003/")

    private val default = listOf("xdg-open", "http://127.0.0.1:8003/")

    /** desktop R1, R2: a start opens the window, but for a command that serves no page, `--no-window`, `HERMES_NO_BROWSER`, and a Linux without display; an empty variable is no answer. */
    @Test
    fun asksForTheWindow() {
        for (args in listOf(emptyList(), listOf("--demo"), listOf("--window"), listOf("--profile", "p.json", "--port", "8001"))) assertTrue(withWindow(args, DISPLAY), "$args")
        for (args in listOf(listOf("--no-window"), listOf("--window", "--no-window"), listOf("--version"), listOf("--check-keyring"), listOf("token", "set"), listOf("import", "x"), listOf("shadow", "x"))) {
            assertFalse(withWindow(args, DISPLAY), "$args")
        }
        assertTrue(withWindow(emptyList(), mapOf("WAYLAND_DISPLAY" to "wayland-0", "HERMES_NO_BROWSER" to "")))
        assertFalse(withWindow(emptyList(), DISPLAY + ("HERMES_NO_BROWSER" to "1")))
        if (System.getProperty("os.name").startsWith("Linux")) for (env in listOf(emptyMap(), mapOf("DISPLAY" to "", "WAYLAND_DISPLAY" to ""))) assertFalse(withWindow(listOf("--window"), env), "$env")
    }

    /** desktop R1, R2: the window of HERMES opens, its links to elsewhere go to the default browser, and no browser starts; when it does not open, the first installed browser of the list does, started with the address as its application, its own profile and the window class; `HERMES_BROWSER` names another, by command or by path; without a browser that starts, the default browser opens. */
    @Test
    fun opensTheWindow() {
        val window = FakeWindow()
        fun openedIn(window: AppWindow?) = openWindow("http://127.0.0.1:8003/", env(), data, machine, window, {}, {})
        assertTrue(openedIn(window))
        assertEquals(listOf("http://127.0.0.1:8003/"), window.opened)
        assertTrue(started.isEmpty(), "$started")
        window.elsewhere("https://gitlab.example.org/-/issues/5")
        assertEquals(listOf(listOf("xdg-open", "https://gitlab.example.org/-/issues/5")), started)
        for (none in listOf(null, FakeWindow(opens = false))) {
            started.clear()
            assertFalse(openedIn(none))
            assertEquals(listOf(default), started)
        }

        // No browser of the list on the path: the default browser.
        program("firefox")
        assertEquals(listOf(default), opened())
        program("vivaldi")
        program("chromium")
        assertEquals(listOf(window("chromium")), opened())
        // A file that cannot be run is not installed.
        Files.writeString(folder.resolve("bin/google-chrome"), "")
        assertEquals(listOf(window("chromium")), opened())

        program("my-browser")
        assertEquals(listOf(window("my-browser")), opened("HERMES_BROWSER" to "my-browser"))
        assertEquals(listOf(default), opened("HERMES_BROWSER" to "missing-browser"))
        val elsewhere = program("browser", folder.resolve("opt"))
        assertEquals(listOf(window("$elsewhere")), opened("HERMES_BROWSER" to "$elsewhere"))
        assertEquals(listOf(default), opened("HERMES_BROWSER" to "${folder.resolve("opt/absent")}"))
        assertEquals(listOf(window("chromium")), opened("HERMES_BROWSER" to ""))

        // A browser that does not start leaves the default browser; when nothing starts, nothing fails.
        val failing = Machine(appPath = null) { command ->
            started += command
            if (command.first() == "chromium") throw IOException("cannot run")
        }
        assertEquals(listOf(window("chromium"), default), opened(machine = failing))
        opened(machine = Machine(appPath = null) { throw IOException("no program") })
    }

    /** desktop R5: the entry and the icon are written in the user's data home for the launcher that started, written again for another launcher, and not at all outside an image; a home that cannot be written stops nothing. */
    @Test
    fun writesTheDesktopEntry() {
        val entry = folder.resolve("data/applications/hermes.desktop")
        val icon = folder.resolve("data/icons/hicolor/scalable/apps/hermes.svg")
        installDesktopEntry(null, env())
        assertFalse(Files.exists(entry))

        installDesktopEntry(Path.of("/opt/apps/hermes/bin/hermes"), env())
        assertEquals(
            "[Desktop Entry]\nType=Application\nName=HERMES\nExec=\"/opt/apps/hermes/bin/hermes\"\nIcon=hermes\nStartupWMClass=HERMES\nTerminal=false\nCategories=Utility;Development;\n",
            Files.readString(entry),
        )
        assertTrue(Files.readString(icon).startsWith("<svg "), Files.readString(icon))
        // An image that moved, with a name to escape.
        installDesktopEntry(Path.of("/home/a \"b\$/bin/hermes"), env())
        assertTrue("Exec=\"/home/a \\\"b\\\$/bin/hermes\"\n" in Files.readString(entry), Files.readString(entry))

        val blocked = Files.writeString(folder.resolve("file"), "")
        installDesktopEntry(Path.of("/opt/apps/hermes/bin/hermes"), mapOf("XDG_DATA_HOME" to "$blocked"))
    }

    /** desktop R6: why a start failed is kept in the data folder and said on the error output; the file is opened when nobody reads that output. */
    @Test
    fun keepsWhyAStartFailed() {
        val err = mutableListOf<String>()
        val file = data.resolve("start-failure.txt")
        startFailure(env(), listOf("no profile at /somewhere", "second line"), open = false, machine, err::add)
        assertEquals("no profile at /somewhere\nsecond line\n", Files.readString(file))
        assertEquals(listOf("Why HERMES did not start is in $file."), err)
        assertTrue(started.isEmpty(), "$started")

        startFailure(env(), listOf("java.lang.IllegalStateException: boom", "\tat somewhere"), open = true, machine, err::add)
        assertEquals("java.lang.IllegalStateException: boom\n\tat somewhere\n", Files.readString(file))
        assertEquals(listOf(listOf("xdg-open", "$file")), started)

        // A data folder that cannot be written is said, and nothing fails.
        val blocked = Files.writeString(folder.resolve("file"), "")
        err.clear()
        startFailure(mapOf("XDG_DATA_HOME" to "$blocked"), listOf("x"), open = true, machine, err::add)
        assertTrue(err.single().startsWith("Why HERMES did not start could not be written to $blocked/hermes/start-failure.txt: "), "$err")
    }
}
