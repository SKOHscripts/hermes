package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MenuEntryTest {
    private val folder = createTempDirectory("menu-test")
    private val file = folder.resolve("applications/hermes.desktop")
    private val oldIcon = folder.resolve("icons/hicolor/scalable/apps/hermes.svg")
    private val store = LocalStore.open(folder.resolve("hermes.db"))
    private val roles = RoleStore(store, rounds = 1000)

    @AfterTest
    fun close() = store.close()

    private fun entry(launcher: String = "/opt/hermes/bin/hermes") = LinuxEntry(Path.of(launcher), folder)

    /** The entry that HERMES 0.7.0 wrote at each start, with its icon. */
    private fun entryOf070() {
        Files.createDirectories(file.parent)
        Files.createDirectories(oldIcon.parent)
        Files.writeString(file, "[Desktop Entry]\nType=Application\nName=HERMES\nExec=\"/old/hermes/bin/hermes-desktop\"\nIcon=hermes\nStartupWMClass=HERMES\nTerminal=false\nCategories=Utility;Development;\n")
        Files.writeString(oldIcon, "<svg/>")
    }

    /** desktop R12: the entry starts this copy with the icon of its image, whatever its path holds; it takes the place of the entry of another copy, that of 0.7.0 and its icon included; an option added to its command leaves it the entry of this copy; the entry of another application is left as it is; removing deletes the entry only. */
    @Test
    fun writesTheEntryOfTheMenu() {
        // The entry is for Linux (systems R8): Windows writes the paths of this test its own way.
        if (Os.CURRENT == Os.WINDOWS) return
        assertEquals(EntryState.NONE, entry().state())
        entry().remove()
        entry().create()
        assertEquals(
            "[Desktop Entry]\nType=Application\nName=HERMES\nExec=\"/opt/hermes/bin/hermes\"\nIcon=/opt/hermes/lib/hermes.png\nStartupWMClass=HERMES\nTerminal=false\nCategories=Utility;Development;\n",
            Files.readString(file),
        )
        assertTrue(Files.isExecutable(file))
        assertEquals(EntryState.THIS_COPY, entry().state())
        Files.writeString(file, Files.readString(file).replace("bin/hermes\"", "bin/hermes\" --network"))
        assertEquals(EntryState.THIS_COPY, entry().state())
        assertEquals(EntryState.OTHER_COPY, entry("/opt/hermes-2/bin/hermes").state())
        // An icon of the theme that no entry of HERMES names is not its own.
        Files.createDirectories(oldIcon.parent)
        Files.writeString(oldIcon, "<svg/>")
        entry().remove()
        assertEquals(EntryState.NONE, entry().state())
        assertTrue(Files.exists(oldIcon) && Files.exists(file.parent))

        for (change in listOf(MenuEntry::create, MenuEntry::remove)) {
            entryOf070()
            assertEquals(EntryState.OTHER_COPY, entry().state())
            change(entry())
            assertFalse(Files.exists(oldIcon))
        }

        // A path with a space and every reserved character, as the format of the entries writes it.
        val reserved = entry("/home/a \"b\$`\\ 100%/bin/hermes")
        reserved.create()
        val lines = Files.readAllLines(file)
        assertTrue("""Exec=env "/home/a \\"b\\$\\`\\\\ 100%%/bin/hermes"""" in lines, "$lines")
        assertTrue("""Icon=/home/a "b$`\\ 100%/lib/hermes.png""" in lines, "$lines")
        assertEquals(EntryState.THIS_COPY, reserved.state())

        // Another application of the same name.
        Files.writeString(file, "[Desktop Entry]\nName=Hermes\nExec=hermes-mail\n")
        assertEquals(EntryState.NONE, entry().state())
        assertEquals("$file belongs to another application", assertFailsWith<IOException> { entry().create() }.message)
        entry().remove()
        assertEquals("[Desktop Entry]\nName=Hermes\nExec=hermes-mail\n", Files.readString(file))

        assertNull(menuEntry(null, mapOf("XDG_DATA_HOME" to "$folder")))
        assertEquals(EntryState.NONE, menuEntry(Path.of("/opt/hermes/bin/hermes"), mapOf("XDG_DATA_HOME" to "$folder"), Os.LINUX)!!.state())
    }

    private suspend fun HttpClient.send(action: String, from: String = "/", origin: String? = null): HttpResponse =
        submitForm("/settings/menu-entry", parameters { append("do", action); append("from", from) }) { if (origin != null) header(HttpHeaders.Origin, origin) }

    /** desktop R5: the home page proposes the entry to who has "own settings", to add it or to update it, until it is there or refused; the settings page says what the menu opens, and creates, updates and removes; removing is a refusal; a failure is said; another site is refused. */
    @Test
    fun proposesTheEntryOfTheMenu() = testApplication {
        assertEquals(Permission.OWN_SETTINGS, permissionFor(HttpMethod.Post, "/settings/menu-entry"))
        val offer = MenuOffer(entry(), store)
        val text = File("../profiles/example.json").readText()
        application {
            val notice = Notice()
            install(RoleGate) { roles = this@MenuEntryTest.roles }
            menuEntryRoute(offer, notice)
            homePage(notice, menu = offer)
            settingsPage(parseProfile(text), folder.resolve("profile.json").also { Files.writeString(it, text) }, folder, emptyMap(), MemoryKeyring(), notice, menu = offer)
        }
        val client = createClient { followRedirects = false }
        suspend fun home() = client.get("/").bodyAsText()
        suspend fun settings() = client.get("/settings").bodyAsText()
        fun buttons(html: String) = Regex("<button (?=[^>]*name=\"do\")[^>]*value=\"(\\w+)\"[^>]*>([^<]*)</button>").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val add = "Add HERMES to the applications menu, with its icon?"
        val update = "The applications menu opens another copy of HERMES. Make it open this one?"

        assertTrue(add in home())
        assertEquals(listOf("create" to "Add", "refuse" to "No thanks"), buttons(home()))
        assertTrue("<p>HERMES is not in the applications menu.</p>" in settings())
        assertEquals(listOf("create" to "Add"), buttons(settings()))
        assertEquals(HttpStatusCode.Forbidden, client.send("create", origin = "https://elsewhere.example.org").status)
        assertEquals(HttpStatusCode.BadRequest, client.send("other").status)
        assertEquals(EntryState.NONE, offer.entry.state())

        assertEquals("/", client.send("create").headers[HttpHeaders.Location])
        val added = home()
        assertTrue("<p role=\"status\">The applications menu opens this copy of HERMES.</p>" in added && add !in added, added)
        assertEquals(listOf("remove" to "Remove"), buttons(settings()))

        // Removed: not proposed again, and the settings page still adds it.
        assertEquals("/settings", client.send("remove", from = "/settings").headers[HttpHeaders.Location])
        assertTrue("<p role=\"status\">HERMES is not in the applications menu.</p>" in settings())
        assertFalse(add in home())
        client.send("create", from = "/settings")

        // Another copy: proposed again, since the entry was wanted; then refused for good.
        entryOf070()
        assertTrue(update in home())
        assertEquals(listOf("create" to "Update", "refuse" to "No thanks"), buttons(home()))
        assertEquals(listOf("create" to "Update", "remove" to "Remove"), buttons(settings()))
        client.send("refuse")
        val refused = home()
        assertTrue("HERMES will not propose it again. The page &quot;Settings&quot; can still change the applications menu." in refused && update !in refused, refused)
        assertEquals(EntryState.OTHER_COPY, offer.entry.state())
        client.send("create", from = "/settings")
        assertEquals(EntryState.THIS_COPY, offer.entry.state())

        Files.writeString(file, "[Desktop Entry]\nName=Hermes\n")
        client.send("create")
        assertTrue("The applications menu was not changed: $file belongs to another application" in home())

        // A role without "own settings" is proposed nothing.
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "reader" to roles.role(listOf(Permission.LINKS_READ), "reader-password")))
        for ((role, shown) in listOf("Admin" to true, "reader" to false)) {
            assertEquals(shown, add in client.get("/") { header(HttpHeaders.Cookie, "$SESSION_COOKIE=${roles.cookie(role)}") }.bodyAsText(), role)
        }
    }
}
