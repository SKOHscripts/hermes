package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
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

/** That a tracker has no secret, or one that was [given] for another address (settings R17), with how to give one; [message] may span two lines. */
internal class TokenException(message: String, val given: Given? = null) : Exception(message)

const val TOKEN_VARIABLE = "HERMES_DELIVERY_TRACKER_TOKEN"

fun tokenAccount(profileName: String) = "$profileName/delivery-tracker"

/** This text as a secret: without the white space around it, which a copy or a file adds, or `null` when nothing is left (skeleton R8). */
internal fun String?.asSecret(): String? = this?.trim()?.ifEmpty { null }

/** A [secret], and the [address] that it was given for (settings R17), `null` while there is none to keep (R18). */
internal class Given(val secret: String, val address: String?) {
    fun goesTo(address: String) = this.address == null || this.address == address
}

/**
 * A secret that HERMES reads a tracker with, which the connector asks for at each request (settings R9): the [value] that
 * the start found, empty without one, until the page "Settings" stores another or clears it.
 */
internal class LiveSecret(value: String = "") {
    @Volatile
    var value: String = value
        private set

    /** What the keyring holds and is not in use: it waits for a tracker that only the next start knows, or was given for another address than that of the profile, [notFor]. */
    private class Unused(val given: Given, val notFor: Secret?)

    @Volatile
    private var unused: Unused? = null

    /** Whether a secret was stored that only the next start uses. */
    val waits: Boolean get() = unused?.let { it.notFor == null } == true

    /** For who may give it again, that the secret of the keyring was given for another address than that of the profile, and goes nowhere (R17). */
    val elsewhere: String? get() = unused?.let { it.notFor?.elsewhere("${it.given.address}") }

    /** The secret for one request; without any, a refusal that says what became of the one that was given. */
    fun give(): String {
        val unused = unused
        return if (value.isNotEmpty() || unused == null) value
        else throw TrackerException(if (unused.notFor == null) TrackerError.TokenWaits() else TrackerError.TokenElsewhere())
    }

    fun store(given: Given) {
        unused = Unused(given, notFor = null)
    }

    /** What becomes of the one stored, once the profile gives the address of [secret]: it serves from now on if it was given for it and the profile names the tracker that [runs]. */
    fun settle(secret: Secret, runs: Boolean) {
        // One without address takes this one, as in the keyring (R18): it never serves the tracker of the profile before.
        val given = unused?.given?.let { Given(it.secret, it.address ?: secret.kept) } ?: return
        val goes = given.goesTo(secret.address)
        if (goes && runs) value = given.secret
        unused = if (goes && runs) null else Unused(given, secret.takeUnless { goes })
    }

    fun clear() {
        value = ""
        unused = null
    }
}

/** What the keyring holds of [secret], `null` without it; throws [KeyringException] when the keyring gives none. */
internal fun Keyring.given(secret: Secret): Given? = get(secret.account).asSecret()?.let { value ->
    // The keyring of the system throws for an entry that it does not have, as every secret of an older version lacks this one (settings R18).
    Given(value, runCatching { get(secret.addressAccount) }.getOrNull().asSecret())
}

/** Keeps [address] beside [secret] (settings R18), or that there is none; throws [KeyringException]. */
internal fun Keyring.keepAddress(secret: Secret, address: String?) {
    if (address != null) set(secret.addressAccount, address) else runCatching { delete(secret.addressAccount) }
}

/** Keeps the address of the profile beside what was [given] for [secret] without one (settings R18); throws [KeyringException]. */
internal fun Keyring.keepMissingAddress(secret: Secret, given: Given) {
    if (given.address == null) secret.kept?.let { keepAddress(secret, it) }
}

/** Deletes [secret], then its address, which it may not have; throws [KeyringException] when the secret stays. */
internal fun Keyring.forget(secret: Secret) {
    delete(secret.account)
    runCatching { delete(secret.addressAccount) }
}

/**
 * The [secret] of the keyring for a start, `null` without one: [what] names it, and [how] says how to give it. One that was given
 * for another address goes nowhere (settings R17), and one without address takes that of the profile (R18), unless the keyring
 * refuses it, which [err] says.
 */
private fun Keyring.take(secret: Secret, what: String, how: String, err: (String) -> Unit): String? {
    val given = given(secret) ?: return null
    if (!given.goesTo(secret.address)) throw TokenException("the $what was given for ${given.address}, and the profile says ${secret.address}: HERMES sends it nowhere. Check the address, then $how", given)
    try {
        keepMissingAddress(secret, given)
    } catch (e: KeyringException) {
        err("the $what: the keyring did not keep the address that it is for: ${e.message}")
    }
    return given.secret
}

/** The token of the delivery tracker [name] of [product]: the environment first, then the keyring, where its own place is (skeleton R8, product R6). */
internal fun resolveToken(env: Map<String, String>, keyring: Keyring, product: Product, name: String = product.trackers.first().deliveryTracker.name, err: (String) -> Unit = {}): String {
    val secret = tokenOf(product, name)
    env[secret.variable].asSecret()?.let { return it }
    val alone = product.trackers.size == 1
    val what = "token for ${if (alone) "the delivery tracker" else name} of profile ${product.name}"
    val how = "give it on the page \"Settings\", run `hermes token set${if (alone) "" else " --tracker $name"}` or set ${secret.variable}"
    val stored = try {
        keyring.take(secret, what, how, err)
    } catch (e: KeyringException) {
        throw TokenException("no $what: $how\nkeyring: ${e.message}")
    }
    return stored ?: throw TokenException("no $what: $how")
}

const val REQUEST_KEY_VARIABLE = "HERMES_REQUEST_TRACKER_KEY"

fun requestKeyAccount(profileName: String) = "$profileName/request-tracker"

/**
 * The key of the request tracker of [product], or `null` (links R7): the environment first, then the keyring, whose
 * failure counts as no key, since the application starts without one.
 */
internal fun resolveRequestKey(env: Map<String, String>, keyring: Keyring, product: Product, err: (String) -> Unit = {}): String? {
    env[REQUEST_KEY_VARIABLE].asSecret()?.let { return it }
    if (product.requestTrackers.isEmpty()) return null
    val how = "give it on the page \"Settings\", run `hermes token set --request-tracker` or set $REQUEST_KEY_VARIABLE"
    return try {
        keyring.take(requestKeyOf(product), "key for the request tracker of profile ${product.name}", how, err)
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
    val line = readToken().asSecret()
    if (line == null) {
        err("empty token: nothing stored")
        return 2
    }
    val secret = if (requestTracker) requestKeyOf(product) else tokenOf(product, name!!)
    try {
        keyring.set(secret.account, line)
    } catch (e: KeyringException) {
        err("cannot store the token in the keyring: ${e.message}")
        return 2
    }
    try {
        keyring.keepAddress(secret, secret.kept)
    } catch (e: KeyringException) {
        err("the keyring did not keep the address that it is for: ${e.message}")
    }
    val stored = if (requestTracker) "Key of the request tracker" else if (names.size == 1) "Token" else "Token of $name"
    out("$stored stored in the keyring for profile ${product.name}.")
    return 0
}

/** The keyring of the desktop session through java-keyring (Secret Service on Linux). */
class SystemKeyring : Keyring {
    // java-keyring answers a missing secret and an unreadable keyring with the same exception: both are reported
    // with the keyring's message.
    override fun get(account: String): String? = use { it.getPassword(SERVICE, account) }

    override fun set(account: String, secret: String) = use { it.setPassword(SERVICE, account, secret) }

    override fun delete(account: String) = use { it.deletePassword(SERVICE, account) }

    private fun <T> use(action: (com.github.javakeyring.Keyring) -> T): T = try {
        com.github.javakeyring.Keyring.create().use(action)
    } catch (e: Exception) {
        throw KeyringException(e.message ?: e::class.java.simpleName)
    }

    private companion object {
        const val SERVICE = "HERMES"
    }
}
