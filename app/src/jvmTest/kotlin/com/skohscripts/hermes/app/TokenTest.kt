package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.productOf
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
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

    /** The product of one tracker that the profile [name] describes. */
    private fun alone(name: String) = productOf(parseProfile(File("../profiles/example.json").readText()).copy(name = name))

    /** skeleton R8: the environment variable wins when set and not empty; otherwise the keyring account `<profile>/delivery-tracker`. */
    @Test
    fun environmentWinsOverKeyring() {
        assertEquals("from-env", resolveToken(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "from-env"), keyring, alone("example")))
        assertEquals("from-keyring", resolveToken(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to ""), keyring, alone("example")))
        assertEquals("from-keyring", resolveToken(emptyMap(), keyring, alone("example")))
    }

    /** skeleton R8: without a token, or with an unreadable keyring, the application says how to give one, and starts. */
    @Test
    fun saysThatTheTokenIsMissing() = runTest {
        val missing = "no token for the delivery tracker of profile other: give it on the page \"Settings\", run `hermes token set` or set HERMES_DELIVERY_TRACKER_TOKEN"
        assertEquals(missing, assertFailsWith<TokenException> { resolveToken(emptyMap(), keyring, alone("other")) }.message)
        keyring.failure = "Secret Service unavailable"
        assertEquals("$missing\nkeyring: Secret Service unavailable", assertFailsWith<TokenException> { resolveToken(emptyMap(), keyring, alone("other")) }.message)

        val err = mutableListOf<String>()
        val env = inClear(mapOf("XDG_DATA_HOME" to "${createTempDirectory("hermes-data")}"))
        assertIs<Launch.Running>(launch(listOf("--profile", exampleProfile()), env, keyring, {}, err::add) { null }).stop()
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

    /** links R7: the key of the request tracker comes from the environment, then the keyring, without the white space around it, and may be missing; `hermes token set --request-tracker` stores it beside the token. */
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
        assertEquals("from-env", resolveRequestKey(mapOf("HERMES_REQUEST_TRACKER_KEY" to " from-env\r\n"), keyring, "example"))
        keyring.secrets["example/request-tracker"] = "$TEST_TOKEN\r\n"
        assertEquals(TEST_TOKEN, resolveRequestKey(mapOf("HERMES_REQUEST_TRACKER_KEY" to " \n"), keyring, "example"))
        // A keyring that cannot be read is no key: the application starts without it.
        keyring.failure = "Secret Service unavailable"
        assertEquals(null, resolveRequestKey(emptyMap(), keyring, "example"))
    }

    /** skeleton R8, R9: the white space around a token is not part of it, wherever it comes from, and white space only is no token. */
    @Test
    fun leavesOutTheWhiteSpaceAroundAToken() = runTest {
        for (around in listOf("\r", "\n", "\r\n", " ", "\t", "\u00A0")) {
            val given = around + TEST_TOKEN + around
            assertEquals(TEST_TOKEN, resolveToken(mapOf(TOKEN_VARIABLE to given), keyring, alone("example")))
            // A variable of white space only gives nothing: the keyring is asked.
            val kept = MemoryKeyring().apply { secrets["example/delivery-tracker"] = given }
            assertEquals(TEST_TOKEN, resolveToken(mapOf(TOKEN_VARIABLE to around), kept, alone("example")))
            val blank = MemoryKeyring().apply { secrets["example/delivery-tracker"] = around }
            assertFailsWith<TokenException> { resolveToken(emptyMap(), blank, alone("example")) }

            val err = mutableListOf<String>()
            suspend fun set(line: String) = launch(listOf("token", "set", "--profile", exampleProfile()), emptyMap(), blank, {}, err::add) { line }
            assertEquals(Launch.Exit(0), set(given))
            assertEquals(TEST_TOKEN, blank.secrets["example/delivery-tracker"])
            assertEquals(Launch.Exit(2), set(around))
            assertEquals(listOf("empty token: nothing stored"), err)
            assertEquals(TEST_TOKEN, blank.secrets["example/delivery-tracker"])
        }
    }

    /** product R6: with several delivery trackers each token has its own account and its own variable, never those of a product of one; `token set` names the tracker, and `--check-keyring` lists them all; one without its token is said by its name. */
    @Test
    fun keepsOneTokenForEachTracker() = runTest {
        fun tracker(name: String) = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$name.example.org/api/v4", "project": "group/app"}"""
        fun profile(vararg names: String) = File(createTempDirectory("hermes-test").toFile(), "profile.json").apply {
            writeText("""{"name": "example", "product": {"trackers": [${names.joinToString { tracker(it) }}]}}""")
        }.path
        val out = mutableListOf<String>()
        val err = mutableListOf<String>()
        suspend fun run(vararg args: String) = launch(args.toList(), mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "of-one", "HERMES_TOKEN_LIB_2" to "of-lib-2"), keyring, out::add, err::add) { TEST_TOKEN }

        // "delivery-tracker" is a name that a tracker may have.
        val several = profile("app", "lib-2", "delivery-tracker")
        assertEquals(Launch.Exit(0), run("token", "set", "--tracker", "app", "--profile", several))
        assertEquals(mapOf("example/delivery-tracker" to "from-keyring", "example/trackers/app" to TEST_TOKEN), keyring.secrets.toMap())
        assertEquals(listOf("Token of app stored in the keyring for profile example."), out)
        out.clear()
        assertEquals(Launch.Exit(0), run("--check-keyring", "--profile", several))
        assertEquals(
            listOf(
                "example/trackers/app: present in the keyring (${TEST_TOKEN.length} characters)", "example/trackers/lib-2: given by the variable HERMES_TOKEN_LIB_2",
                "example/trackers/delivery-tracker: not in the keyring",
            ),
            out.drop(2),
        )
        assertTrue(err.isEmpty(), "$err")

        val product = parseProduct(File(several).readText())
        assertEquals(listOf(TEST_TOKEN, "of-lib-2"), listOf("app", "lib-2").map { resolveToken(mapOf("HERMES_TOKEN_LIB_2" to "of-lib-2"), keyring, product, it) })
        assertEquals(
            "no token for lib-2 of profile example: give it on the page \"Settings\", run `hermes token set --tracker lib-2` or set HERMES_TOKEN_LIB_2",
            assertFailsWith<TokenException> { resolveToken(mapOf(TOKEN_VARIABLE to "of-one"), keyring, product, "lib-2") }.message,
        )
        // The pages read one tracker yet: the start refuses the others.
        assertEquals(Launch.Exit(2), run("--profile", several))
        assertEquals(listOf("profile $several: product: this version reads one delivery tracker and at most one request tracker"), err)
        err.clear()

        // Without a name, or with one the profile does not list, nothing is stored.
        for (args in listOf(emptyList(), listOf("--tracker", "site"))) assertEquals(Launch.Exit(2), run("token", "set", *args.toTypedArray(), "--profile", several))
        assertEquals(List(2) { "--tracker must name a delivery tracker of the profile: app, lib-2, delivery-tracker" }, err)
        assertEquals(2, keyring.secrets.size)
        assertEquals(Launch.Exit(2), run("token", "set", "--tracker", "app", "--request-tracker", "--profile", several))

        // The only tracker of a product keeps the place of the token of today, named or not.
        assertEquals(Launch.Exit(0), run("token", "set", "--tracker", "app", "--profile", profile("app")))
        assertEquals(TEST_TOKEN, keyring.secrets["example/delivery-tracker"])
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

/** The profile [text], whose tracker, at an address that no machine answers, HERMES does not read by itself (storage R28). */
fun readingNothing(text: String): String = text.replaceFirst("\"deliveryTracker\": {", "\"deliveryTracker\": {\n    \"refreshAfterHours\": 0,")

/** A copy of the committed example profile in a temporary directory, whose tracker HERMES does not read by itself; its path. */
fun exampleProfile(): String {
    val file = File(createTempDirectory("hermes-test").toFile(), "profile.json")
    file.writeText(readingNothing(File("../profiles/example.json").readText()))
    file.deleteOnExit()
    return file.path
}
