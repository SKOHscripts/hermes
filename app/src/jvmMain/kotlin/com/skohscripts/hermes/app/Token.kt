package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.Product

/** The system keyring, under the service "HERMES" (skeleton R8, R9); in memory in the tests, since CI has none. */
interface Keyring {
    /** The secret of [account], or null when none is stored; throws [KeyringException] when the keyring cannot be read. */
    fun get(account: String): String?

    /** Stores [secret] for [account], replacing any previous one; throws [KeyringException]. */
    fun set(account: String, secret: String)

    /** Forgets the secret of [account] (settings R5); throws [KeyringException]. */
    fun delete(account: String)
}

class KeyringException(message: String) : Exception(message)

/** That the delivery tracker has no token, with how to give one; [message] may span two lines. */
class TokenException(message: String) : Exception(message)

const val TOKEN_VARIABLE = "HERMES_DELIVERY_TRACKER_TOKEN"

fun tokenAccount(profileName: String) = "$profileName/delivery-tracker"

/** The token of the delivery tracker [name] of [product]: the environment first, then the keyring, where its own place is (skeleton R8, product R6). */
internal fun resolveToken(env: Map<String, String>, keyring: Keyring, product: Product, name: String = product.trackers.first().deliveryTracker.name): String {
    val secret = tokenOf(product, name)
    env[secret.variable]?.takeIf { it.isNotEmpty() }?.let { return it }
    val alone = product.trackers.size == 1
    val missing = "no token for ${if (alone) "the delivery tracker" else name} of profile ${product.name}: give it on the page \"Settings\", " +
        "run `hermes token set${if (alone) "" else " --tracker $name"}` or set ${secret.variable}"
    val stored = try {
        keyring.get(secret.account)
    } catch (e: KeyringException) {
        throw TokenException("$missing\nkeyring: ${e.message}")
    }
    return stored?.takeIf { it.isNotEmpty() } ?: throw TokenException(missing)
}

const val REQUEST_KEY_VARIABLE = "HERMES_REQUEST_TRACKER_KEY"

fun requestKeyAccount(profileName: String) = "$profileName/request-tracker"

/**
 * The key of the profile's request tracker, or `null` (links R7): the environment first, then the keyring, whose
 * failure counts as no key, since the application starts without one.
 */
fun resolveRequestKey(env: Map<String, String>, keyring: Keyring, profileName: String): String? {
    env[REQUEST_KEY_VARIABLE]?.takeIf { it.isNotEmpty() }?.let { return it }
    return try {
        keyring.get(requestKeyAccount(profileName))?.takeIf { it.isNotEmpty() }
    } catch (e: KeyringException) {
        null
    }
}

/**
 * `hermes token set`: stores the line of [readToken], read without echo, in the keyring, as the token of the delivery
 * tracker named [tracker], which only a product of one may leave out (product R6), or, with [requestTracker], as the
 * key of the request tracker; returns the exit code (skeleton R9, links R7).
 */
internal fun storeToken(product: Product, tracker: String?, requestTracker: Boolean, keyring: Keyring, out: (String) -> Unit, err: (String) -> Unit, readToken: () -> String?): Int {
    val names = product.trackers.map { it.deliveryTracker.name }
    val name = tracker ?: names.singleOrNull()
    if (!requestTracker && name !in names) {
        err("--tracker must name a delivery tracker of the profile: ${names.filter(String::isNotEmpty).joinToString().ifEmpty { "it names none" }}")
        return 2
    }
    val line = readToken()
    if (line.isNullOrEmpty()) {
        err("empty token: nothing stored")
        return 2
    }
    try {
        keyring.set(if (requestTracker) requestKeyAccount(product.name) else tokenOf(product, name!!).account, line)
    } catch (e: KeyringException) {
        err("cannot store the token in the keyring: ${e.message}")
        return 2
    }
    val stored = if (requestTracker) "Key of the request tracker" else if (names.size == 1) "Token" else "Token of $name"
    out("$stored stored in the keyring for profile ${product.name}.")
    return 0
}

/** The keyring of the session through java-keyring: Secret Service or KWallet on Linux, the Credential Manager of Windows, the Keychain of macOS (systems R7). */
class SystemKeyring : Keyring {
    // java-keyring answers a missing secret and an unreadable keyring with the same exception: both are reported
    // with the keyring's message, but on Windows, whose message for a missing one is a bare number.
    override fun get(account: String): String? = try {
        use { it.getPassword(SERVICE, account) }
    } catch (e: KeyringException) {
        if (e.message == NOT_FOUND_ON_WINDOWS) null else throw e
    }

    override fun set(account: String, secret: String) = use { it.setPassword(SERVICE, account, secret) }

    override fun delete(account: String) = use { it.deletePassword(SERVICE, account) }

    private fun <T> use(action: (com.github.javakeyring.Keyring) -> T): T = try {
        com.github.javakeyring.Keyring.create().use(action)
    } catch (e: Exception) {
        throw KeyringException(e.message ?: e::class.java.simpleName)
    }

    private companion object {
        const val SERVICE = "HERMES"
        const val NOT_FOUND_ON_WINDOWS = "Error code 1168"
    }
}
