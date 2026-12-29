package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.protection.PASSPHRASE_MIN
import com.skohscripts.hermes.core.protection.PassphraseProblem
import com.skohscripts.hermes.core.protection.passphraseProblem
import com.skohscripts.hermes.core.protection.same
import com.skohscripts.hermes.core.protection.waitBeforeTry
import com.skohscripts.hermes.core.roles.adminConfigured
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.EncryptingException
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionException
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.StoreFiles
import com.skohscripts.hermes.storage.UnfinishedEncryptionException
import com.skohscripts.hermes.storage.notInClear
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.Hook
import io.ktor.server.application.call
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.html.respondHtml
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.util.pipeline.PipelinePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.role
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The cookie of a browser in which the passphrase was typed (encryption R16): it lasts until HERMES stops. */
internal const val UNLOCKED_COOKIE = "hermes_unlocked"

/** The account of the system keyring that keeps the passphrase of the data [directory] (encryption R10). */
internal fun passphraseAccount(directory: Path) = "passphrase/$directory"

/** How an installation stands at its door (encryption R1, R9, R15). */
internal sealed interface DoorState {
    /** In clear, as its owner chose: no door (R15). */
    data object Clear : DoorState

    /** Neither encrypted nor said to stay in clear: only the page that asks (R9). */
    data object Undecided : DoorState

    /**
     * Files that no passphrase typed here opens: encrypted files without a key file that opens them, with [why] the
     * key file cannot be used, or `null` when it is missing; or, [unfinished], an encryption that stopped once its
     * key was written, with [why], which the next start finishes (R8).
     */
    class Broken(val why: String?, val unfinished: Boolean = false) : DoorState

    class Locked(val protection: Protection.Encrypted) : DoorState

    class Unlocked(val protection: Protection.Encrypted, val key: InstallationKey) : DoorState
}

/**
 * How the installation of the data [directory] stands (encryption R9), once what a stop left of an encryption is
 * dealt with (R8). Encrypted stores without their key file are not an installation to protect: nobody chooses a
 * passphrase over them.
 */
internal fun doorState(directory: Path): DoorState {
    Encrypting(directory).recover()
    val protection = try {
        ProtectionFile.read(directory)
    } catch (e: ProtectionException) {
        return DoorState.Broken(e.message.orEmpty())
    }
    return when (protection) {
        Protection.Clear -> DoorState.Clear
        is Protection.Encrypted -> DoorState.Locked(protection)
        Protection.Undecided -> if (listOf(StoreFiles.CACHE, StoreFiles.LEARNING).any { notInClear(directory.resolve(it)) }) DoorState.Broken(null) else DoorState.Undecided
    }
}

/** What the system keyring said of its copy of the passphrase, the last time it was asked (encryption R10, R11). */
internal sealed interface KeyringCopy {
    data object Held : KeyringCopy

    class Refused(val answer: String) : KeyringCopy
}

/** How a passphrase typed at the door was answered (encryption R3). */
internal sealed interface Tried {
    data object Right : Tried

    data object Wrong : Tried

    /** The right passphrase, and stores that did not open: HERMES stays locked. */
    class Failed(val why: String) : Tried

    /** Not tried: it came while another try waited after wrong ones, and no queue forms behind a wait. */
    data object Busy : Tried
}

/** How the choice of the protection of an undecided installation ended (encryption R9). */
internal sealed interface Chosen {
    data object Done : Chosen

    /** Nothing was done: the installation was decided meanwhile, by another call. Who asked typed no passphrase of it. */
    data object Already : Chosen

    class Failed(val why: String) : Chosen
}

/**
 * The door of the installation of the data [directory] (encryption R1 to R4, R9 to R11, R16): how it stands, the
 * passphrase that opens it, the copy that the system [keyring] keeps of it, and the browsers in which it was typed.
 * [open] opens the stores with the key of the installation, or in clear without one, and serves the pages; it
 * answers what failed, or `null`. [wait] waits the seconds of a wrong try, and [elsewhere] says whether a call
 * comes from another machine.
 */
internal class Door(
    val directory: Path,
    initial: DoorState,
    private val keyring: Keyring,
    private val wait: suspend (Int) -> Unit,
    val elsewhere: (ApplicationCall) -> Boolean = { false },
    private val open: suspend (InstallationKey?) -> String?,
) {
    @Volatile
    var state: DoorState = initial
        private set

    /** The copy that goes back to this HERMES, once the cache did not open as a newer one upgraded it (storage R37). */
    @Volatile
    var copyBefore: Path? = null
        private set

    /** The roles of the cache, once it is open: their sign-in is then the entry (R16). */
    @Volatile
    var roles: RoleStore? = null

    @Volatile
    var keyringCopy: KeyringCopy? = null
        private set

    // One passphrase is tried at a time: two windows that unlock at once both end on the page they asked.
    private val turn = Mutex()
    private var wrong = 0
    private val random = SecureRandom()

    // Drawn at each start and kept in memory: the sessions of the browsers end with HERMES (R16).
    private val secret = ByteArray(32).also(random::nextBytes)
    private val account = passphraseAccount(directory)

    /** Opens the stores with [key]; what failed, or `null`. */
    private suspend fun opened(key: InstallationKey): String? = open(key).also { failed ->
        copyBefore = if (failed == null) null else withContext(Dispatchers.IO) { LocalStore.copyBefore(directory.resolve(StoreFiles.CACHE), key.of(KeyUse.CACHE)) }
    }

    private fun signed(text: String): String = HEX.formatHex(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }.doFinal(text.toByteArray()))

    /** The cookie of a browser that typed the passphrase. */
    fun session(): String = HEX.formatHex(ByteArray(16).also(random::nextBytes)).let { "$it.${signed(it)}" }

    private fun accepts(cookie: String?): Boolean =
        cookie != null && '.' in cookie && MessageDigest.isEqual(cookie.substringAfter('.').toByteArray(), signed(cookie.substringBefore('.')).toByteArray())

    /** Whether the call may read the pages of an unlocked installation (R16): the roles are the entry once they exist, the passphrase typed in this browser before. */
    suspend fun entered(call: ApplicationCall): Boolean {
        val exist = roles?.let { withContext(Dispatchers.IO) { adminConfigured(it.roles()) } } ?: false
        return exist || accepts(runCatching { call.request.cookies[UNLOCKED_COOKIE] }.getOrNull())
    }

    /** What the page shown after an unlock says of the keyring (R10), or `null` when it holds the passphrase. */
    fun keyringSentence(): String? = (keyringCopy as? KeyringCopy.Refused)?.let { message("keyring.unavailable", it.answer) }

    /** What the keyring answers when it cannot be written, or `null` (R18): only a writing tells, on an account that holds nothing. */
    suspend fun keyringRefusal(): String? = withContext(Dispatchers.IO) {
        try {
            keyring.set("probe/$directory", "probe")
            runCatching { keyring.delete("probe/$directory") }
            null
        } catch (e: KeyringException) {
            e.message.orEmpty()
        }
    }

    /** Whether the system keyring holds a passphrase for this data directory (R19). */
    suspend fun holdsCopy(): Boolean = withContext(Dispatchers.IO) {
        try {
            !keyring.get(passphraseAccount(directory)).isNullOrEmpty()
        } catch (e: KeyringException) {
            false
        }
    }

    /** Makes sure that the system keyring holds [passphrase] (R10): written when it is missing or differs; a keyring that refuses stops nothing. */
    private suspend fun keepCopy(passphrase: CharArray) {
        keyringCopy = withContext(Dispatchers.IO) {
            // The keyring of a system answers a secret it does not hold as it answers a keyring it cannot read
            // (`SystemKeyring`): a reading that fails is a copy to write, and the writing says whether the keyring works.
            val held = try {
                keyring.get(account)
            } catch (e: KeyringException) {
                null
            }
            try {
                // The keyring takes a text: it is made only when the keyring has to be written.
                if (held == null || !same(held, CharBuffer.wrap(passphrase))) keyring.set(account, String(passphrase))
                KeyringCopy.Held
            } catch (e: KeyringException) {
                KeyringCopy.Refused(e.message.orEmpty())
            }
        }
    }

    /**
     * Tries [passphrase] (R3): the right one opens the stores of a locked installation, and each wrong one after the
     * third in a row waits. On an installation already unlocked it opens nothing again: it is the entry of one more
     * browser (R16).
     */
    suspend fun unlock(passphrase: CharArray): Tried = inTurn {
        val protection = when (val now = state) {
            is DoorState.Locked -> now.protection
            is DoorState.Unlocked -> now.protection
            else -> return@inTurn Tried.Wrong
        }
        waitAfterWrongTries()
        val key = withContext(Dispatchers.Default) { ProtectionFile.unlock(protection, passphrase) }
        if (key == null) {
            wrong++
            return@inTurn Tried.Wrong
        }
        wrong = 0
        // The passphrase is the right one whatever the stores then do: the keyring keeps it (R10).
        keepCopy(passphrase)
        if (state is DoorState.Locked) {
            opened(key)?.let { return@inTurn Tried.Failed(it) }
            state = DoorState.Unlocked(protection, key)
        }
        Tried.Right
    }

    // The tries that had to wait, counted, and whether one waits now.
    @Volatile
    private var waits = 0L

    @Volatile
    private var waiting = false

    /**
     * One passphrase is tried at a time (R3). A try that comes while another one waits after wrong ones, or that
     * was queued behind one that then had to wait, is answered at once and not tried: a queue of wrong tries would
     * hold the right one back for as long as it is.
     */
    private suspend fun inTurn(block: suspend () -> Tried): Tried {
        if (waiting) return Tried.Busy
        val seen = waits
        return turn.withLock { if (waits != seen) Tried.Busy else block() }
    }

    private suspend fun waitAfterWrongTries() {
        val seconds = waitBeforeTry(wrong).takeIf { it > 0 } ?: return
        waits++
        waiting = true
        try {
            wait(seconds)
        } finally {
            waiting = false
        }
    }

    /**
     * Makes [passphrase] the passphrase of an undecided installation (R9): what the directory holds in clear is
     * encrypted (R8), then the stores open. A failure before the key is written leaves the installation undecided;
     * one after it leaves an encryption that the next start finishes, and no passphrase is chosen again during this
     * run ([DoorState.Broken]).
     */
    suspend fun protect(passphrase: CharArray): Chosen = turn.withLock {
        if (state != DoorState.Undecided) return@withLock Chosen.Already
        val (protection, key) = withContext(Dispatchers.Default) { ProtectionFile.choose(passphrase) }
        try {
            withContext(Dispatchers.IO) { Encrypting(directory).encrypt(protection, key) }
        } catch (e: EncryptingException) {
            return@withLock Chosen.Failed(message("protect.failed", "${e.file}", e.why))
        } catch (e: UnfinishedEncryptionException) {
            // The key is written: the passphrase is the one of the installation, and the keyring keeps it (R10).
            state = DoorState.Broken(e.why, unfinished = true)
            keepCopy(passphrase)
            return@withLock Chosen.Failed(message("lock.unfinished", "$directory", e.why))
        } catch (e: IOException) {
            return@withLock Chosen.Failed(message("protect.failed", "$directory", e.message ?: e::class.java.simpleName))
        }
        // From here the installation is encrypted, whatever its stores then do: the keyring keeps the passphrase (R10).
        state = DoorState.Locked(protection)
        keepCopy(passphrase)
        opened(key)?.let { return@withLock Chosen.Failed(message("unlock.failed", it)) }
        state = DoorState.Unlocked(protection, key)
        Chosen.Done
    }

    /** Notes that an undecided installation stays in clear (R9), and opens its stores as they are. */
    suspend fun stayInClear(): Chosen = turn.withLock {
        if (state != DoorState.Undecided) return@withLock Chosen.Already
        try {
            withContext(Dispatchers.IO) { ProtectionFile.write(directory, Protection.Clear) }
        } catch (e: IOException) {
            return@withLock Chosen.Failed(message("protect.failed", "${directory.resolve(ProtectionFile.NAME)}", e.message ?: e::class.java.simpleName))
        }
        open(null)?.let { failed ->
            // Stores that do not open decide nothing: the page still asks, and a passphrase can still be chosen.
            runCatching { withContext(Dispatchers.IO) { ProtectionFile.askAgain(directory) } }
            return@withLock Chosen.Failed(failed)
        }
        state = DoorState.Clear
        Chosen.Done
    }

    /**
     * Forgets that an installation in clear was said to stay so (R9): the next start asks again. Nothing changes
     * during this run, whose stores are open in clear.
     */
    suspend fun askAgain() = turn.withLock {
        if (state == DoorState.Clear) withContext(Dispatchers.IO) { ProtectionFile.askAgain(directory) }
    }

    /**
     * Makes [next] the passphrase of an unlocked installation, for who gives the [current] one (R11): the key file is
     * written again and nothing else, and the keyring's copy replaced. A wrong current one changes nothing, and
     * counts among the wrong tries (R3).
     */
    suspend fun change(current: CharArray, next: CharArray): Tried = inTurn {
        val now = state as? DoorState.Unlocked ?: return@inTurn Tried.Wrong
        waitAfterWrongTries()
        val key = withContext(Dispatchers.Default) { ProtectionFile.unlock(now.protection, current) }
        if (key == null) {
            wrong++
            return@inTurn Tried.Wrong
        }
        wrong = 0
        val changed = withContext(Dispatchers.Default) { ProtectionFile.change(key, next) }
        try {
            withContext(Dispatchers.IO) { ProtectionFile.write(directory, changed) }
        } catch (e: IOException) {
            return@inTurn Tried.Failed(e.message ?: e::class.java.simpleName)
        }
        state = DoorState.Unlocked(changed, key)
        keepCopy(next)
        Tried.Right
    }

    private companion object {
        val HEX: HexFormat = HexFormat.of()
    }
}

internal class LockGateSettings {
    lateinit var door: Door
}

// The pages of the door, which answer for themselves however the installation stands.
private val DOOR = setOf("/unlock", "/protect")

/**
 * The gate before the gate of the roles (encryption R2, R16). While the stores are not open, a page leads to the
 * page of the door and every other request answers 423 and does nothing. Once they are, and while no role exists,
 * a browser reads a page only after the passphrase was typed in it. An installation in clear passes untouched (R15).
 */
internal val LockGate = createApplicationPlugin("LockGate", ::LockGateSettings) {
    val door = pluginConfig.door
    onCall { call ->
        // A call already answered (a host that is not known) is not answered twice.
        if (call.response.isCommitted) return@onCall
        val state = door.state
        if (state == DoorState.Clear) return@onCall
        val path = call.request.path()
        val read = call.request.httpMethod in setOf(HttpMethod.Get, HttpMethod.Head)
        if (state is DoorState.Unlocked) {
            if (door.entered(call)) return@onCall
            // No role exists: as on an installation in clear, another machine reads nothing until an administrator is set (exports-and-sharing R14).
            if (door.elsewhere(call)) return@onCall call.respondText(message("share.setAdminFirst"), status = HttpStatusCode.Forbidden)
        } else if (path == "/quit" && !read && !door.elsewhere(call)) {
            // The window quits a HERMES that nobody unlocked (desktop R4).
            return@onCall
        }
        // The pages of the door answer for themselves, and their theme is served (R2).
        if (path in DOOR || (read && path.startsWith("$ASSETS/"))) return@onCall
        if (!read) return@onCall call.respond(HttpStatusCode.Locked)
        call.seeOther(if (state == DoorState.Undecided) "/protect" else "/unlock?next=${call.request.uri.encodeURLParameter()}")
    }
    // The pages, and the gate of the roles before them, are added to a server that already answers when the door
    // opens. A call that was on its way at that instant passes with the gates it started with: without the gate of
    // the roles, it would read a page as if no role existed. It is told to come again instead (R16).
    on(BeforeThePages) { call ->
        if (call.response.isCommitted || call.viewer != null) return@on
        val state = door.state
        if (state != DoorState.Clear && state !is DoorState.Unlocked) return@on
        val path = call.request.path()
        if (path in DOOR || path.startsWith("$ASSETS/")) return@on
        call.response.header(HttpHeaders.RetryAfter, "1")
        call.respondText(message("lock.opening"), status = HttpStatusCode.ServiceUnavailable)
    }
}

/** What runs once every gate has, and before the pages answer. */
private object BeforeThePages : Hook<suspend (ApplicationCall) -> Unit> {
    private val phase = PipelinePhase("BeforeThePages")

    override fun install(pipeline: ApplicationCallPipeline, handler: suspend (ApplicationCall) -> Unit) {
        pipeline.insertPhaseBefore(ApplicationCallPipeline.Call, phase)
        pipeline.intercept(phase) { handler(call) }
    }
}

/**
 * The page that was asked before the door, when it is one of this site: a path, never the address of another site,
 * nor the door itself. A browser drops a tab or a line break from an address before it reads it, and reads `\` as
 * `/`: a path that holds one, or any other control character or space, could be read as the address of another site.
 */
internal fun pageAsked(next: String?): String =
    next?.takeIf { it.startsWith("/") && !it.startsWith("//") && it.none { c -> c <= ' ' || c == '\\' || c == '\u007f' } && DOOR.none(it::startsWith) } ?: "/"

/**
 * The fields of a form as characters that are cleared once read (encryption R6): a passphrase never becomes a text,
 * which the machine would keep as long as it likes.
 */
internal class SecretForm(private val fields: Map<String, CharArray>) : AutoCloseable {
    operator fun get(name: String): CharArray = fields[name] ?: NOTHING

    /** A field that is no secret, as a text. */
    fun text(name: String): String = String(get(name))

    override fun close() = fields.values.forEach { it.fill('\u0000') }

    private companion object {
        val NOTHING = CharArray(0)
    }
}

// A form of the door holds three passphrases at most.
private const val FORM_LIMIT = 64 * 1024

/** The form that the call carries, read as bytes and decoded into characters that [SecretForm.close] clears. */
internal suspend fun ApplicationCall.secretForm(): SecretForm {
    // A body that does not say its length is not read: a browser says it, and one without an end would fill the memory.
    val length = request.contentLength() ?: return SecretForm(emptyMap())
    if (!request.contentType().match(ContentType.Application.FormUrlEncoded) || length > FORM_LIMIT) return SecretForm(emptyMap())
    val bytes = receive<ByteArray>()
    try {
        return SecretForm(if (bytes.size > FORM_LIMIT) emptyMap() else formFields(bytes))
    } finally {
        bytes.fill(0)
    }
}

/** The fields of the form [bytes], as a browser encodes them: `name=value` joined by `&`, a space as `+`, the rest in percent. */
internal fun formFields(bytes: ByteArray): Map<String, CharArray> {
    fun decoded(from: Int, to: Int): CharArray {
        val raw = ByteArray(to - from)
        var length = 0
        var index = from
        while (index < to) {
            val byte = bytes[index]
            val high = if (byte == '%'.code.toByte() && index + 2 < to) Character.digit(bytes[index + 1].toInt() and 0xFF, 16) else -1
            val low = if (high >= 0) Character.digit(bytes[index + 2].toInt() and 0xFF, 16) else -1
            if (low >= 0) {
                raw[length++] = (high * 16 + low).toByte()
                index += 3
            } else {
                raw[length++] = if (byte == '+'.code.toByte()) ' '.code.toByte() else byte
                index++
            }
        }
        val buffer = Charsets.UTF_8.decode(ByteBuffer.wrap(raw, 0, length))
        return CharArray(buffer.remaining()).also {
            buffer.get(it)
            buffer.clear()
            while (buffer.hasRemaining()) buffer.put('\u0000')
            raw.fill(0)
        }
    }
    val fields = LinkedHashMap<String, CharArray>()
    var start = 0
    while (start <= bytes.size) {
        val end = (start until bytes.size).firstOrNull { bytes[it] == '&'.code.toByte() } ?: bytes.size
        if (end > start) {
            val equals = (start until end).firstOrNull { bytes[it] == '='.code.toByte() } ?: end
            fields.putIfAbsent(String(decoded(start, equals)), decoded(minOf(equals + 1, end), end))
        }
        start = end + 1
    }
    return fields
}

/** A field for a passphrase (encryption § Non-functional): a password field, and a button that shows what is typed, which the script of the pages brings to life. */
internal fun FlowContent.passphraseField(name: String, text: String, new: Boolean, focus: Boolean = false) = p {
    label {
        +"$text "
        passwordInput(name = name) {
            id = "field-$name"
            required = true
            if (new) minLength = "$PASSPHRASE_MIN"
            attributes["autocomplete"] = if (new) "new-password" else "current-password"
            if (focus) autoFocus = true
        }
    }
    +" "
    button(type = ButtonType.button, classes = TEXT_BUTTON) {
        // Without the script the button would do nothing: the script shows it.
        attributes["hidden"] = "hidden"
        attributes["data-shows"] = "field-$name"
        attributes["data-hide"] = message("passphrase.hide")
        attributes["aria-pressed"] = "false"
        +message("passphrase.show")
    }
}

/** The sentence of what is wrong with a passphrase typed twice (encryption R9). */
internal fun sentence(problem: PassphraseProblem): String = when (problem) {
    PassphraseProblem.SHORT -> message("passphrase.short", "$PASSPHRASE_MIN")
    PassphraseProblem.DIFFERENT -> message("passphrase.different")
}

private fun FlowContent.alert(problem: String?) = problem?.let {
    p {
        role = "alert"
        +it
    }
}

private fun FlowContent.quitButton() = form(action = "/quit", method = FormMethod.post) { p { button(type = ButtonType.submit, classes = TEXT_BUTTON) { +message("quit.button") } } }

/**
 * The pages of the door (encryption R2, R3, R9, R11, R16): unlocking, choosing how an installation is protected,
 * and changing its passphrase. An installation in clear is encrypted at a start: it asks for a [restart]. [window] adds
 * "Quit" to the pages that no navigation frames.
 */
internal fun Application.lockPages(door: Door, notice: Notice, restart: Restart, window: Boolean) {
    val directory = "${door.directory}"

    fun HTML.unlockPage(asked: String, form: Boolean, problem: String? = null, kept: Boolean = false) {
        pageHead(message("unlock.pageTitle"))
        bare {
            h1 { +message("unlock.heading") }
            alert(problem)
            if (form) {
                p { +message("unlock.intro") }
                form(action = if (asked == "/") "/unlock" else "/unlock?next=${asked.encodeURLParameter()}", method = FormMethod.post) {
                    passphraseField("passphrase", message("unlock.passphrase"), new = false, focus = true)
                    p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("unlock.submit") } }
                }
                note { +if (kept) message("unlock.forgotten", directory) else message("unlock.noCopy") }
                // Moving the data away would lose the recorded history, which the copy still has.
                note { +(door.copyBefore?.let { message("unlock.goBack", "$it", "${door.directory.resolve(StoreFiles.CACHE)}") } ?: message("unlock.startOver", directory)) }
                if (window) quitButton()
            } else {
                p { +message("unlock.elsewhere") }
            }
        }
    }

    /** Why the data does not open; another machine is not told where the data is, nor what its key file holds. */
    fun HTML.brokenPage(state: DoorState.Broken, here: Boolean) {
        pageHead(message("lock.broken.pageTitle"))
        bare {
            h1 { +message("lock.broken.heading") }
            p {
                +when {
                    !here -> message("unlock.elsewhere")
                    state.unfinished -> message("lock.unfinished", directory, state.why.orEmpty())
                    else -> state.why?.let { message("lock.unreadableKey", directory, it) } ?: message("lock.missingKey", directory)
                }
            }
            if (window && here) quitButton()
        }
    }

    fun HTML.protectPage(form: Boolean, problem: String? = null, refusal: String? = null) {
        pageHead(message("protect.pageTitle"))
        bare {
            h1 { +message("protect.heading") }
            alert(problem)
            if (!form) {
                // Another machine is not told where the data is.
                p { +message("unlock.elsewhere") }
                return@bare
            }
            p { +message("protect.intro", directory) }
            p { +"${message("protect.rules", "$PASSPHRASE_MIN")} ${refusal?.let { message("protect.noCopy", it) } ?: message("protect.copy")}" }
            p { +message("protect.clearFiles") }
            form(action = "/protect", method = FormMethod.post) {
                passphraseField("passphrase", message("protect.passphrase"), new = true, focus = true)
                passphraseField("again", message("protect.again"), new = true)
                p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("protect.submit") } }
            }
            h2 { +message("protect.clear.heading") }
            p { +message("protect.clear.text") }
            form(action = "/protect", method = FormMethod.post) {
                hiddenInput(name = "choice") { value = "clear" }
                p { button(type = ButtonType.submit) { +message("protect.clear.submit") } }
            }
            if (window) quitButton()
        }
    }

    /** What an installation in clear is told when it asks to be encrypted: HERMES restarts, and asks. */
    fun HTML.laterPage(viewer: Viewer?) {
        pageHead(message("protect.later.pageTitle"))
        page("/settings", viewer) {
            h1 { +message("protect.later.heading") }
            p { +message("protect.intro", directory) }
            p { +message("protect.later.text") }
            form(action = "/protect", method = FormMethod.post) {
                hiddenInput(name = "choice") { value = "ask" }
                p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("protect.later.submit") } }
            }
            p { a(href = "/settings") { +message("protect.later.back") } }
        }
    }

    fun ApplicationCall.asked() = pageAsked(request.queryParameters["next"])

    fun ApplicationCall.enter() = response.cookies.append(Cookie(UNLOCKED_COOKIE, door.session(), path = "/", httpOnly = true, extensions = mapOf("SameSite" to "Strict")))

    /** The unlock page with its form, which names the keyring only when it holds the passphrase (R19). */
    suspend fun ApplicationCall.askPassphrase(status: HttpStatusCode = HttpStatusCode.OK, problem: String? = null) {
        val kept = door.holdsCopy()
        respondHtml(status) { unlockPage(asked(), form = true, problem, kept) }
    }

    /** The page of the choice, which promises a copy of the passphrase only where the keyring can keep one (R18). */
    suspend fun ApplicationCall.askProtection(status: HttpStatusCode = HttpStatusCode.OK, problem: String? = null) {
        val here = !door.elsewhere(this)
        val refusal = if (here) door.keyringRefusal() else null
        respondHtml(status) { protectPage(form = here, problem, refusal) }
    }

    routing {
        get("/unlock") {
            when (val state = door.state) {
                DoorState.Clear -> call.seeOther("/")
                DoorState.Undecided -> call.seeOther("/protect")
                is DoorState.Broken -> call.respondHtml(HttpStatusCode.Locked) { brokenPage(state, here = !door.elsewhere(call)) }
                is DoorState.Locked -> if (door.elsewhere(call)) call.respondHtml { unlockPage(call.asked(), form = false) } else call.askPassphrase()
                is DoorState.Unlocked -> when {
                    door.entered(call) -> call.seeOther(call.asked())
                    door.elsewhere(call) -> call.respondHtml { unlockPage(call.asked(), form = false) }
                    else -> call.askPassphrase()
                }
            }
        }
        post("/unlock") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            // Refused without being read (R4).
            if (door.elsewhere(call)) return@post call.respondHtml(HttpStatusCode.Forbidden) { unlockPage("/", form = false) }
            if (door.state !is DoorState.Locked && door.state !is DoorState.Unlocked) return@post call.seeOther("/unlock")
            call.secretForm().use { form ->
                when (val tried = door.unlock(form["passphrase"])) {
                    Tried.Right -> {
                        call.enter()
                        door.keyringSentence()?.let { notice.set(it) }
                        call.seeOther(call.asked())
                    }
                    Tried.Wrong -> call.askPassphrase(HttpStatusCode.Unauthorized, message("unlock.wrong"))
                    Tried.Busy -> call.askPassphrase(HttpStatusCode.TooManyRequests, message("unlock.busy"))
                    is Tried.Failed -> call.askPassphrase(HttpStatusCode.InternalServerError, message("unlock.failed", tried.why))
                }
            }
        }
        get("/protect") {
            when (door.state) {
                DoorState.Undecided -> call.askProtection()
                DoorState.Clear -> call.respondHtml { laterPage(call.viewer) }
                is DoorState.Unlocked -> call.seeOther("/settings")
                else -> call.seeOther("/unlock")
            }
        }
        post("/protect") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (door.elsewhere(call)) return@post call.respondText(message("unlock.elsewhere"), status = HttpStatusCode.Forbidden)
            call.secretForm().use { form ->
                val choice = form.text("choice")
                when (door.state) {
                    DoorState.Undecided -> if (choice == "clear") {
                        when (val chosen = door.stayInClear()) {
                            is Chosen.Failed -> call.askProtection(HttpStatusCode.InternalServerError, chosen.why)
                            // Decided meanwhile, by another call, or just now: the page asked says how.
                            Chosen.Done, Chosen.Already -> call.seeOther("/")
                        }
                    } else {
                        passphraseProblem(CharBuffer.wrap(form["passphrase"]), CharBuffer.wrap(form["again"]))?.let { problem ->
                            return@post call.askProtection(HttpStatusCode.BadRequest, sentence(problem))
                        }
                        when (val chosen = door.protect(form["passphrase"])) {
                            Chosen.Done -> {
                                call.enter()
                                notice.set(listOfNotNull(message("protect.done"), door.keyringSentence()).joinToString(" "))
                                call.seeOther("/")
                            }
                            // Another call decided first: this one chose nothing, and gets no session for a
                            // passphrase it did not type. The door says how the installation stands.
                            Chosen.Already -> call.seeOther("/")
                            is Chosen.Failed -> {
                                // Encrypted, with stores that did not open: the installation is locked, and its page is the unlock page.
                                val kept = door.holdsCopy()
                                val refusal = door.keyringRefusal()
                                call.respondHtml(HttpStatusCode.InternalServerError) {
                                    when (val now = door.state) {
                                        is DoorState.Locked -> unlockPage("/", form = true, chosen.why, kept)
                                        is DoorState.Broken -> brokenPage(now, here = true)
                                        else -> protectPage(form = true, chosen.why, refusal)
                                    }
                                }
                            }
                        }
                    }
                    DoorState.Clear -> if (choice == "ask") call.restarts(restart, notice) { door.askAgain() } else call.seeOther("/protect")
                    is DoorState.Unlocked -> call.seeOther("/settings")
                    else -> call.seeOther("/unlock")
                }
            }
        }
        post("/settings/passphrase") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (door.elsewhere(call)) return@post call.respondText(message("unlock.elsewhere"), status = HttpStatusCode.Forbidden)
            if (door.state !is DoorState.Unlocked) return@post call.respond(HttpStatusCode.NotFound)
            call.secretForm().use { form ->
                val problem = passphraseProblem(CharBuffer.wrap(form["passphrase"]), CharBuffer.wrap(form["again"]))
                val tried = if (problem != null) null else door.change(form["current"], form["passphrase"])
                val said = when (tried) {
                    null -> sentence(problem!!)
                    Tried.Right -> listOfNotNull(message("settings.passphrase.changed"), door.keyringSentence()).joinToString(" ")
                    Tried.Wrong -> message("unlock.wrong")
                    Tried.Busy -> message("unlock.busy")
                    is Tried.Failed -> message("settings.passphrase.notWritten", tried.why)
                }
                notice.set(said, failed = tried != Tried.Right)
                call.seeOther("/settings")
            }
        }
    }
}
