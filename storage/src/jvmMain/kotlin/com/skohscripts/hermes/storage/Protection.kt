package com.skohscripts.hermes.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.nio.CharBuffer
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.HexFormat
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** How an installation, which is a data directory, is protected (encryption R9). */
sealed interface Protection {
    /** Nobody chose yet: a new directory, or one that an earlier HERMES filled. */
    data object Undecided : Protection

    /** The owner chose to go on without encryption. */
    data object Clear : Protection

    /**
     * An encrypted installation: what turns its passphrase into its key, the [salt] and the [cost] of the
     * derivation, and the key of the installation, [wrapped] by the key that the passphrase gives. Nothing here
     * opens a file without the passphrase (encryption R6).
     */
    class Encrypted internal constructor(internal val salt: ByteArray, val cost: Int, internal val wrapped: ByteArray) : Protection
}

/** Why the protection file of a data directory cannot be used: it is not read, and nothing is written (encryption § Errors). */
class ProtectionException(message: String) : Exception(message)

/** What a key of the installation encrypts (encryption § Design): each use has a key of its own. */
enum class KeyUse(internal val label: String) {
    CACHE("cache"),
    LEARNING("learning base"),
    COPIES("copies"),
}

/**
 * The key of an installation, 256 random bits made once (encryption § Business rules). It lives in memory only,
 * while HERMES is unlocked; the protection file keeps it encrypted by the passphrase.
 */
class InstallationKey internal constructor(internal val bytes: ByteArray) {
    /** The key of [use], 32 bytes: the same for the life of the installation, whatever its passphrase becomes. */
    fun of(use: KeyUse): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(bytes, "HmacSHA256")) }.doFinal("HERMES ${use.label}".toByteArray())
}

/** The key that [passphrase] gives with [salt] at [cost]: PBKDF2 with HMAC-SHA-256, 32 bytes (encryption § Design). */
internal fun passphraseKey(passphrase: CharArray, salt: ByteArray, cost: Int): ByteArray {
    // One passphrase, one key, whichever way a keyboard composes its accents.
    val text = CharBuffer.wrap(passphrase)
    val chars = if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) passphrase.copyOf() else Normalizer.normalize(text, Normalizer.Form.NFC).toCharArray()
    val spec = PBEKeySpec(chars, salt, cost, 256)
    try {
        return SecretKeyFactory.getInstance(DERIVATION).generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
        chars.fill('\u0000')
    }
}

private const val DERIVATION = "PBKDF2WithHmacSHA256"
private const val WRAPPING = "AES-256-GCM"

/**
 * The protection file of a data directory, `protection.json` (encryption § Data model): the state of the
 * installation and, when it is encrypted, its key file. Its functions are blocking; the derivation of a key takes
 * about half a second at the cost of a real installation.
 */
object ProtectionFile {
    const val NAME = "protection.json"

    /** The iterations of the derivation of a new passphrase; the file keeps its own, so that this one can be raised. */
    const val COST = 1_000_000

    private const val VERSION = 1

    // A cost beyond this one is no cost HERMES wrote: the file is refused instead of deriving for hours.
    private const val COST_MAX = 100_000_000
    private val HEX = HexFormat.of()
    private val random = SecureRandom()
    private val ASSOCIATED = "HERMES installation key 1".toByteArray()
    private val JSON = Json { prettyPrint = true }

    /** The state of the installation of [directory]; throws [ProtectionException] for a file that cannot be read or that a newer HERMES wrote. */
    fun read(directory: Path): Protection {
        val file = directory.resolve(NAME)
        if (!Files.exists(file)) return Protection.Undecided
        val read = try {
            Json.parseToJsonElement(Files.readString(file)).jsonObject
        } catch (e: Exception) {
            throw ProtectionException("the protection file $file cannot be read: ${e.message}")
        }
        fun text(key: String) = (read[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun number(key: String) = (read[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        fun damaged(what: String): Nothing = throw ProtectionException("the protection file $file cannot be read: $what")
        val version = number("version") ?: damaged("it has no format version")
        if (version > VERSION) throw ProtectionException("the protection file $file has format version $version, newer than version $VERSION that this HERMES knows: open it with a newer HERMES")
        return when (text("mode")) {
            "clear" -> Protection.Clear
            "encrypted" -> {
                if (text("derivation") != DERIVATION || text("wrapping") != WRAPPING) damaged("it names a derivation or a wrapping that this HERMES does not know")
                val salt = text("salt")?.let { runCatching { HEX.parseHex(it) }.getOrNull() }?.takeIf { it.size == 16 } ?: damaged("its salt is not 16 bytes")
                val cost = number("cost")?.takeIf { it in 1..COST_MAX } ?: damaged("its cost is not a number HERMES writes")
                val wrapped = text("key")?.let { runCatching { HEX.parseHex(it) }.getOrNull() }?.takeIf { it.size == 12 + 32 + 16 } ?: damaged("its key is not 60 bytes")
                Protection.Encrypted(salt, cost, wrapped)
            }
            else -> damaged("it names no known mode")
        }
    }

    /** A new installation key under [passphrase] (encryption R9): what to write, and the key. Nothing is written. */
    fun choose(passphrase: CharArray, cost: Int = COST): Pair<Protection.Encrypted, InstallationKey> {
        val key = InstallationKey(ByteArray(32).also(random::nextBytes))
        return change(key, passphrase, cost) to key
    }

    /** The key file of the installation of [key] under another [passphrase] (encryption R11): the key itself does not change. */
    fun change(key: InstallationKey, passphrase: CharArray, cost: Int = COST): Protection.Encrypted {
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(passphraseKey(passphrase, salt, cost), "AES"), GCMParameterSpec(128, nonce))
            updateAAD(ASSOCIATED)
        }
        return Protection.Encrypted(salt, cost, nonce + cipher.doFinal(key.bytes))
    }

    /**
     * The key of the installation when [passphrase] is its passphrase, or `null` (encryption R3): a wrong passphrase
     * and a key file that was changed fail the same authentication, and nothing tells them apart.
     */
    fun unlock(protection: Protection.Encrypted, passphrase: CharArray): InstallationKey? = try {
        val wrapped = protection.wrapped
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(passphraseKey(passphrase, protection.salt, protection.cost), "AES"), GCMParameterSpec(128, wrapped, 0, 12))
            updateAAD(ASSOCIATED)
        }
        InstallationKey(cipher.doFinal(wrapped, 12, wrapped.size - 12))
    } catch (e: GeneralSecurityException) {
        null
    }

    /** The text of the protection file of [protection]. */
    internal fun text(protection: Protection): String = JSON.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("version", VERSION)
            when (protection) {
                is Protection.Encrypted -> {
                    put("mode", "encrypted")
                    put("derivation", DERIVATION)
                    put("salt", HEX.formatHex(protection.salt))
                    put("cost", protection.cost)
                    put("wrapping", WRAPPING)
                    put("key", HEX.formatHex(protection.wrapped))
                }
                Protection.Clear -> put("mode", "clear")
                Protection.Undecided -> error("an installation nobody decided for has no protection file")
            }
        },
    ) + "\n"

    /**
     * Writes the protection file of [directory] under [name], for the user only, whole or not at all: its content is
     * on the disk before it takes its name, and its name before the call answers. The key it holds opens every
     * file of the installation: a power cut must not leave its name on an empty file.
     */
    fun write(directory: Path, protection: Protection, name: String = NAME) {
        val partial = directory.resolve("$name.partial")
        Files.deleteIfExists(partial)
        if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
            Files.createFile(partial, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        }
        Files.writeString(partial, text(protection))
        Durable.sync(partial)
        Files.move(partial, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Durable.syncNames(directory)
    }

    /** Forgets the choice of an installation in clear, which is then asked again (encryption R9); an encrypted one is left alone. */
    fun askAgain(directory: Path) {
        if (read(directory) == Protection.Clear) Files.delete(directory.resolve(NAME))
    }
}
