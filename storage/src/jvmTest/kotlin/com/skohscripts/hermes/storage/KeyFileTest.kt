package com.skohscripts.hermes.storage

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.HexFormat
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeyFileTest {
    private val dir = createTempDirectory("key-file-test")

    // The cost of a real installation takes half a second a derivation: the tests ask for less.
    private val cost = 1_000
    private val passphrase = "correct horse battery"

    private fun chosen(): Pair<Protection.Encrypted, InstallationKey> = ProtectionFile.choose(passphrase.toCharArray(), cost).also { ProtectionFile.write(dir, it.first) }

    private fun encrypted() = assertIs<Protection.Encrypted>(ProtectionFile.read(dir))

    /**
     * encryption R6: the key file holds what turns the passphrase into the key, and nothing that opens the files
     * without it: neither the passphrase, nor the key of the installation, nor a key of a store. A wrong passphrase
     * and a key file that was changed give the same answer, no key. The file is the user's alone.
     */
    @Test
    fun holdsNothingThatOpensTheFilesAlone() {
        val (_, key) = chosen()
        val file = dir.resolve("protection.json")
        val text = file.readText()
        assertFalse(passphrase in text)
        for (secret in listOf(key.bytes) + KeyUse.entries.map(key::of)) assertFalse(HexFormat.of().formatHex(secret) in text, "a key is in the key file")
        assertTrue("\"mode\": \"encrypted\"" in text && "\"cost\": $cost" in text && "\"derivation\": \"PBKDF2WithHmacSHA256\"" in text, text)
        // Windows gives a file the rights of its folder.
        if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))

        val read = encrypted()
        val unlocked = assertNotNull(ProtectionFile.unlock(read, passphrase.toCharArray()))
        for (use in KeyUse.entries) assertContentEquals(key.of(use), unlocked.of(use))
        assertEquals(KeyUse.entries.size, KeyUse.entries.map { HexFormat.of().formatHex(key.of(it)) }.toSet().size, "each use has its own key")
        assertNull(ProtectionFile.unlock(read, "correct horse batterx".toCharArray()))
        assertNull(ProtectionFile.unlock(read, "".toCharArray()))

        // One digit of the wrapped key, then of the salt, changed outside HERMES.
        for (field in listOf("key", "salt")) {
            val value = Regex("\"$field\": \"([0-9a-f]+)\"").find(text)!!.groupValues[1]
            file.writeText(text.replace(value, (if (value[0] == '0') '1' else '0') + value.drop(1)))
            assertNull(ProtectionFile.unlock(encrypted(), passphrase.toCharArray()), "a changed $field")
        }
    }

    /** encryption R3: one passphrase gives one key, whichever way a keyboard composes its accents. */
    @Test
    fun aPassphraseIsTheSameHoweverItsAccentsAreTyped() {
        val composed = "\u00e9t\u00e9 \u00e0 la montagne"
        val decomposed = "e\u0301te\u0301 a\u0300 la montagne"
        val (protection, key) = ProtectionFile.choose(composed.toCharArray(), cost)
        assertContentEquals(key.of(KeyUse.CACHE), ProtectionFile.unlock(protection, decomposed.toCharArray())?.of(KeyUse.CACHE))
        assertNull(ProtectionFile.unlock(protection, "ete a la montagne".toCharArray()))
    }

    /**
     * encryption R11: changing the passphrase writes the key file again and nothing else: the key of the
     * installation, so the key of each store and of the copies, stays, and the old passphrase opens nothing.
     */
    @Test
    fun changesThePassphraseAlone() {
        val (_, key) = chosen()
        val store = dir.resolve("hermes.db")
        LocalStore.open(store, key = key.of(KeyUse.CACHE)).use { it.saveSetting("", "", "kept", "yes") }
        val bytes = Files.readAllBytes(store)

        val unlocked = assertNotNull(ProtectionFile.unlock(encrypted(), passphrase.toCharArray()))
        ProtectionFile.write(dir, ProtectionFile.change(unlocked, "another passphrase".toCharArray(), cost))
        assertContentEquals(bytes, Files.readAllBytes(store), "the store is not written again")
        assertNull(ProtectionFile.unlock(encrypted(), passphrase.toCharArray()))
        val again = assertNotNull(ProtectionFile.unlock(encrypted(), "another passphrase".toCharArray()))
        for (use in KeyUse.entries) assertContentEquals(key.of(use), again.of(use))
        LocalStore.open(store, key = again.of(KeyUse.CACHE)).use { assertEquals("yes", it.setting("", "", "kept")) }
    }

    /**
     * encryption R9: an installation is undecided until its protection file says "in clear" or holds a key file;
     * the choice of going on in clear can be asked again, and an encrypted installation never goes back. A file
     * that cannot be read, or that a newer HERMES wrote, is refused with a sentence, and left as it is.
     */
    @Test
    fun saysTheStateOfAnInstallation() {
        assertEquals(Protection.Undecided, ProtectionFile.read(dir))
        ProtectionFile.write(dir, Protection.Clear)
        assertEquals(Protection.Clear, ProtectionFile.read(dir))
        ProtectionFile.askAgain(dir)
        assertEquals(Protection.Undecided, ProtectionFile.read(dir))
        chosen()
        ProtectionFile.askAgain(dir)
        encrypted()

        val file = dir.resolve("protection.json")
        val written = file.readText()
        for ((text, said) in listOf(
            "not json" to "cannot be read",
            "{\"mode\": \"clear\"}" to "it has no format version",
            written.replace("\"version\": 1", "\"version\": 2") to "has format version 2, newer than version 1",
            written.replace("PBKDF2WithHmacSHA256", "argon2id") to "a derivation or a wrapping that this HERMES does not know",
            written.replace("\"mode\": \"encrypted\"", "\"mode\": \"other\"") to "no known mode",
            written.replace("\"cost\": $cost", "\"cost\": 0") to "its cost",
        )) {
            file.writeText(text)
            val refused = assertFailsWith<ProtectionException> { ProtectionFile.read(dir) }
            assertTrue(said in refused.message!!, refused.message)
            assertEquals(text, file.readText())
        }
    }
}
