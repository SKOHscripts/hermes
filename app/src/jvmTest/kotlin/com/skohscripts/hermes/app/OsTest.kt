package com.skohscripts.hermes.app

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What HERMES does on each system, read on any of them. */
class OsTest {
    /** systems R4: the folders of the profile and of the data on each system, those of the XDG variables first, a variable left empty being no answer. */
    @Test
    fun findsTheFolders() {
        assertEquals(listOf(Os.LINUX, Os.WINDOWS, Os.WINDOWS, Os.MACOS), listOf("Linux", "Windows 11", "Windows Server 2025", "Mac OS X").map(Os::of))
        val env = mapOf("HOME" to "/home/ana", "APPDATA" to "/home/ana/Roaming", "LOCALAPPDATA" to "/home/ana/Local", "XDG_CONFIG_HOME" to "", "XDG_DATA_HOME" to "")
        fun folders(os: Os, env: Map<String, String>) = listOf(configDirectory(env, os), dataDirectory(env, os))
        assertEquals(listOf(Path.of("/home/ana/.config/hermes"), Path.of("/home/ana/.local/share/hermes")), folders(Os.LINUX, env))
        assertEquals(listOf(Path.of("/home/ana/Roaming/HERMES"), Path.of("/home/ana/Local/HERMES")), folders(Os.WINDOWS, env))
        assertEquals(listOf(Path.of("/home/ana/Library/Application Support/HERMES"), Path.of("/home/ana/Library/Application Support/HERMES/data")), folders(Os.MACOS, env))
        for (os in Os.entries) {
            assertEquals(listOf(Path.of("/c/hermes"), Path.of("/d/hermes")), folders(os, env + mapOf("XDG_CONFIG_HOME" to "/c", "XDG_DATA_HOME" to "/d")), "$os")
        }
        val home = Path.of(System.getProperty("user.home"))
        assertEquals(listOf(home.resolve("AppData/Roaming/HERMES"), home.resolve("AppData/Local/HERMES")), folders(Os.WINDOWS, emptyMap()))
        assertEquals("${configDirectory(env).resolve("profile.json")}", defaultProfilePath(env))
    }

    /** systems R5: an address or a file opens by the command of the system, in one argument, whatever the address holds. */
    @Test
    fun opensWithTheSystem() {
        val address = "https://gitlab.example.org/-/issues?state=opened&page=2"
        assertEquals(listOf("xdg-open", address), Os.LINUX.opener(address))
        assertEquals(listOf("rundll32", "url.dll,FileProtocolHandler", address), Os.WINDOWS.opener(address))
        assertEquals(listOf("open", address), Os.MACOS.opener(address))
    }

    /** systems R6: what the command of each system prints when it is dark, when it is light, and when it does not answer, which is light. */
    @Test
    fun readsLightOrDark() {
        val dark = mapOf(
            Os.LINUX to "(<<uint32 1>>,)",
            Os.WINDOWS to "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize\n    AppsUseLightTheme    REG_DWORD    0x0",
            Os.MACOS to "Dark",
        )
        val light = mapOf(Os.LINUX to "(<<uint32 2>>,)", Os.WINDOWS to dark.getValue(Os.WINDOWS).replace("0x0", "0x1"), Os.MACOS to "")
        for (os in Os.entries) {
            assertTrue(os.dark { dark.getValue(os) }, "$os")
            assertFalse(os.dark { light.getValue(os) }, "$os")
            assertFalse(os.dark { "" }, "$os")
        }
    }

    /** systems R10: Windows gives the certificates it trusts, and so does macOS those that somebody added; Linux, whose certificates are a file, and a store that does not answer give none. */
    @Test
    fun readsTheCertificatesOfTheSystem() {
        for (os in Os.entries - Os.CURRENT + Os.LINUX) assertEquals(emptyList(), os.certificates(), "$os")
        if (Os.CURRENT == Os.WINDOWS) assertTrue(Os.CURRENT.certificates().isNotEmpty())
    }

    /**
     * systems R7: the keyring of Windows and that of macOS keep a secret, give it back whole, replace it and forget it;
     * Windows says that it holds none without an error. Not run on Linux, where the keyring is that of whoever runs the
     * tests, or nobody's.
     */
    @Test
    fun keepsASecretInTheKeyringOfTheSystem() {
        if (Os.CURRENT == Os.LINUX) return
        val keyring = SystemKeyring()
        val account = "test-${System.nanoTime()}/delivery-tracker"
        fun held() = if (Os.CURRENT == Os.WINDOWS) keyring.get(account) else runCatching { keyring.get(account) }.getOrNull()
        assertNull(held())
        try {
            for (secret in listOf("first secret", "a longer one, é € 漢")) {
                keyring.set(account, secret)
                assertEquals(secret, held())
            }
        } finally {
            keyring.delete(account)
        }
        assertNull(held())
    }

    /** systems R8: the entry of the menu and the roles file of the image are for Linux; elsewhere the installation brings the entry, and the system owns the folder of the application. */
    @Test
    fun leavesTheMenuToTheInstallation() {
        val launcher = Path.of("/opt/hermes/bin/hermes")
        val data = Path.of("/data/hermes")
        assertNotNull(menuEntry(launcher, emptyMap(), Os.LINUX))
        assertEquals(listOf(data.resolve("roles.json"), Path.of("/opt/hermes/roles.json")), rolesFiles(data, launcher, Os.LINUX))
        for (os in listOf(Os.WINDOWS, Os.MACOS)) {
            assertNull(menuEntry(launcher, emptyMap(), os), "$os")
            assertEquals(listOf(data.resolve("roles.json")), rolesFiles(data, launcher, os), "$os")
        }
    }
}
