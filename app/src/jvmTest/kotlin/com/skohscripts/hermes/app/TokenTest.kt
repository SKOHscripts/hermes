package com.skohscripts.hermes.app

import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A keyring in memory: CI has no Secret Service. [failure] makes it unreadable. */
class MemoryKeyring(var failure: String? = null) : Keyring {
    val secrets = mutableMapOf<String, String>()

    override fun get(account: String): String? = failure?.let { throw KeyringException(it) } ?: secrets[account]

    override fun set(account: String, secret: String) {
        failure?.let { throw KeyringException(it) }
        secrets[account] = secret
    }

    override fun delete(account: String) {
        failure?.let { throw KeyringException(it) }
        secrets.remove(account)
    }
}

class TokenTest {
    private val keyring = MemoryKeyring().apply { secrets["example/delivery-tracker"] = "from-keyring" }

    /** skeleton R8: the environment variable wins when set and not empty; otherwise the keyring account `<profile>/delivery-tracker`. */
    @Test
    fun environmentWinsOverKeyring() {
        assertEquals("from-env", resolveToken(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "from-env"), keyring, "example"))
        assertEquals("from-keyring", resolveToken(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to ""), keyring, "example"))
        assertEquals("from-keyring", resolveToken(emptyMap(), keyring, "example"))
    }

    /** skeleton R8: without a token, or with an unreadable keyring, the application stops and says how to give one. */
    @Test
    fun stopsWithoutToken() = runTest {
        val missing = "no token for the delivery tracker of profile other: run `hermes token set` or set HERMES_DELIVERY_TRACKER_TOKEN"
        assertEquals(missing, assertFailsWith<TokenException> { resolveToken(emptyMap(), keyring, "other") }.message)
        keyring.failure = "Secret Service unavailable"
        assertEquals("$missing\nkeyring: Secret Service unavailable", assertFailsWith<TokenException> { resolveToken(emptyMap(), keyring, "other") }.message)

        val err = mutableListOf<String>()
        val launched = launch(listOf("--profile", exampleProfile()), emptyMap(), keyring, {}, err::add) { null }
        assertEquals(Launch.Exit(2), launched)
        assertEquals(listOf(missing.replace("other", "example"), "keyring: Secret Service unavailable"), err)
    }

    /** skeleton R9: `hermes token set` stores the line in the keyring, replacing the previous one, and never prints it. */
    @Test
    fun setStoresWithoutEcho() = runTest {
        val out = mutableListOf<String>()
        val err = mutableListOf<String>()
        val launched = launch(listOf("token", "set", "--profile", exampleProfile()), emptyMap(), keyring, out::add, err::add) { TEST_TOKEN }
        assertEquals(Launch.Exit(0), launched)
        assertEquals(TEST_TOKEN, keyring.secrets["example/delivery-tracker"])
        assertEquals(listOf("Token stored in the keyring for profile example."), out)
        assertTrue((out + err).none { TEST_TOKEN in it })
    }

    /** links R7: the key of the request tracker comes from the environment, then the keyring, and may be missing; `hermes token set --request-tracker` stores it beside the token. */
    @Test
    fun keepsTheRequestTrackerKey() = runTest {
        assertEquals("from-env", resolveRequestKey(mapOf("HERMES_REQUEST_TRACKER_KEY" to "from-env"), keyring, "example"))
        assertEquals(null, resolveRequestKey(mapOf("HERMES_REQUEST_TRACKER_KEY" to ""), keyring, "example"))

        val out = mutableListOf<String>()
        val err = mutableListOf<String>()
        val launched = launch(listOf("token", "set", "--request-tracker", "--profile", exampleProfile()), emptyMap(), keyring, out::add, err::add) { TEST_TOKEN }
        assertEquals(Launch.Exit(0), launched)
        assertEquals(mapOf("example/delivery-tracker" to "from-keyring", "example/request-tracker" to TEST_TOKEN), keyring.secrets.toMap())
        assertEquals(listOf("Key of the request tracker stored in the keyring for profile example."), out)
        assertTrue((out + err).none { TEST_TOKEN in it })
        assertEquals(TEST_TOKEN, resolveRequestKey(emptyMap(), keyring, "example"))
        assertEquals("from-env", resolveRequestKey(mapOf("HERMES_REQUEST_TRACKER_KEY" to "from-env"), keyring, "example"))
        // A keyring that cannot be read is no key: the application starts without it.
        keyring.failure = "Secret Service unavailable"
        assertEquals(null, resolveRequestKey(emptyMap(), keyring, "example"))
    }

    /** skeleton R9: an empty line (or no line) stores nothing. */
    @Test
    fun emptyLineStoresNothing() = runTest {
        for (line in listOf("", null)) {
            val err = mutableListOf<String>()
            assertEquals(Launch.Exit(2), launch(listOf("token", "set", "--profile", exampleProfile()), emptyMap(), keyring, {}, err::add) { line })
            assertEquals(listOf("empty token: nothing stored"), err)
            assertEquals("from-keyring", keyring.secrets["example/delivery-tracker"])
        }
    }
}

/** A copy of the committed example profile in a temporary directory; its path. */
fun exampleProfile(): String {
    val file = File(createTempDirectory("hermes-test").toFile(), "profile.json")
    File("../profiles/example.json").copyTo(file)
    file.deleteOnExit()
    return file.path
}
