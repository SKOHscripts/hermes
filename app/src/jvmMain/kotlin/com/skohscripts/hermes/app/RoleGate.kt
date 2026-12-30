package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.roles.PASSWORD_ROUNDS
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.Role
import com.skohscripts.hermes.core.roles.adminConfigured
import com.skohscripts.hermes.core.roles.permissionsOf
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.Hook
import io.ktor.server.application.call
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.response.respondText
import io.ktor.server.html.respondHtml
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import io.ktor.util.pipeline.PipelinePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.h1
import kotlinx.html.p
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** The cookie of a signed-in person (roles-permissions R7), and how long it lasts. */
internal const val SESSION_COOKIE = "hermes_session"
internal const val SESSION_SECONDS = 14 * 24 * 3600

// The settings of the application itself have no tracker and no project (roles-permissions § Data model).
private const val APPLICATION = ""
private val HEX = HexFormat.of()

// The defaults are written, so that a role keeps its rounds when the rounds of a new password change.
internal val ROLES_JSON = Json {
    encodeDefaults = true
    prettyPrint = true
}

/** The hash of [password] with [salt] (roles-permissions R3): PBKDF2 with HMAC-SHA-256, 32 bytes. */
internal fun hashed(password: String, salt: ByteArray, rounds: Int): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256)).encoded

/**
 * The roles, the secret of the cookies and the trace of an import, kept in the local database (roles-permissions
 * R2, R7, R17). [rounds] is the cost of a new password, which the tests lower.
 */
internal class RoleStore(private val store: LocalStore, private val rounds: Int = PASSWORD_ROUNDS) {
    private val random = SecureRandom()

    fun roles(): Map<String, Role> = store.setting(APPLICATION, APPLICATION, "roles")?.let { ROLES_JSON.decodeFromString<Map<String, Role>>(it) }.orEmpty()

    fun save(roles: Map<String, Role>) {
        // The first administrator takes over what the open application answered to the guide (roles-permissions R5), unless it comes back to its own answers.
        val first = roles.entries.firstOrNull { adminConfigured(mapOf(it.toPair())) }?.key
        if (first != null && !adminConfigured(roles()) && store.setting(APPLICATION, APPLICATION, guideOf(first)) == null) {
            store.setting(APPLICATION, APPLICATION, guideOf(null))?.let { store.saveSetting(APPLICATION, APPLICATION, guideOf(first), it) }
        }
        store.saveSetting(APPLICATION, APPLICATION, "roles", ROLES_JSON.encodeToString(roles))
    }

    /** Where and when the roles were taken from a file, or `null` (roles-permissions R17). */
    var imported: Pair<String, String>?
        get() = store.setting(APPLICATION, APPLICATION, "rolesImported")?.split('\n', limit = 2)?.let { it[0] to it[1] }
        set(value) = store.saveSetting(APPLICATION, APPLICATION, "rolesImported", value?.let { "${it.first}\n${it.second}" }.orEmpty())

    /** A role with [permissions] and the hash of [password] under a new salt (roles-permissions R3). */
    fun role(permissions: Collection<Permission>, password: String, enabled: Boolean = true): Role {
        val salt = ByteArray(16).also(random::nextBytes)
        return Role(Permission.entries.filter { it in permissions }.map { it.key }, HEX.formatHex(hashed(password, salt, rounds)), HEX.formatHex(salt), rounds, enabled)
    }

    /** Whether [password] is the password of the enabled role [name] (roles-permissions R6), compared in constant time. */
    fun verified(name: String, password: String, roles: Map<String, Role> = roles()): Boolean {
        val role = roles[name]?.takeIf { it.enabled && it.passwordHash.isNotEmpty() } ?: return false
        // A file may hold a salt or a hash that is no whole number of bytes: no password matches it.
        return runCatching { MessageDigest.isEqual(hashed(password, HEX.parseHex(role.salt), role.rounds), HEX.parseHex(role.passwordHash)) }.getOrDefault(false)
    }

    /** The secret that signs the cookies, drawn at the first need and kept (roles-permissions R7). */
    private fun secret(): ByteArray = store.setting(APPLICATION, APPLICATION, "sessionSecret")?.let(HEX::parseHex)
        ?: ByteArray(32).also(random::nextBytes).also { store.saveSetting(APPLICATION, APPLICATION, "sessionSecret", HEX.formatHex(it)) }

    /** The signature of [text] under the secret of the cookies. */
    fun signed(text: String): String = HEX.formatHex(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret(), "HmacSHA256")) }.doFinal(text.toByteArray()))

    // The hash is signed with the name: another password ends the sessions of the role.
    private fun signature(name: String, role: Role): String = signed("$name\n${role.passwordHash}")

    /** The cookie that signs [name] in (roles-permissions R7). */
    fun cookie(name: String, roles: Map<String, Role> = roles()): String = "${name.encodeURLParameter()}.${signature(name, roles.getValue(name))}"

    /** The enabled role that [cookie] signs in among [roles], or `null` (roles-permissions R7). */
    fun signedIn(cookie: String?, roles: Map<String, Role>): String? {
        val name = runCatching { cookie?.substringBeforeLast('.')?.decodeURLQueryComponent() }.getOrNull() ?: return null
        val role = roles[name]?.takeIf { it.enabled } ?: return null
        return name.takeIf { MessageDigest.isEqual(cookie!!.substringAfterLast('.').toByteArray(), signature(name, role).toByteArray()) }
    }
}

/**
 * Who a page is shown to (roles-permissions R4, R8, R11): the [role] signed in, what it may do, whether the
 * application is [open], whether this is a view [shared] by a link (exports-and-sharing R11), what the header says of the
 * [dryRun], its chip then its sentence, `null` while it holds nothing back (dry-run R5), whether the page says that
 * HERMES is [reading] the project by itself (storage R29), which the page itself may have started, or what it could not
 * read, [unread], which one page takes; and the guided [tour], when it has reached this page (feature-guide R12).
 */
internal data class Viewer(
    val role: String?, val permissions: Set<Permission>, val open: Boolean, val shared: Boolean = false, val window: Boolean = false, val dryRun: Pair<String, String>? = null,
    /** Whether this HERMES is a demo, which every page says (skeleton R34). */
    val demo: Boolean = false,
    /** Whether HERMES is reading by itself the tracker given, or any for `null` (product R52). */
    val reading: (Reached?) -> Boolean = { false }, val unread: () -> Said? = { null },
    /** How far its first readings are (storage R38), `null` when it says nothing more than [reading]. */
    val progress: () -> String? = { null }, val tour: Walk? = null,
    /** Whether the product has several delivery trackers, which gives it the page "Product" (product R44). */
    val severalTrackers: Boolean = false,
    /** Whether the load by person is on, which gives the page "Load" (machine-learning R34). */
    val load: Boolean = false,
    /** Whether what was saved waits for a restart that they may ask for from this page (settings R4). */
    val restartWaits: () -> Boolean = { false },
) {
    /** Whether "Refresh" is for them (work-queues R25), and with it what HERMES reads by itself (storage R28, R29). */
    val mayRefresh: Boolean get() = !shared && Permission.DELIVERY_READ in permissions
}

private val VIEWER = AttributeKey<Viewer>("viewer")

/** Who the call is for, or `null` in an application without gate. */
internal val ApplicationCall.viewer: Viewer? get() = attributes.getOrNull(VIEWER)

/** Whether the page at [address] opens for this viewer (roles-permissions R10); an application without gate opens all of them. */
internal fun Viewer?.mayRead(address: String): Boolean = permissionFor(HttpMethod.Get, address).let { it == null || this == null || it in permissions }

/** The addresses of signing in and out, which ask for nothing (roles-permissions R9), and of the unlock, which is before them (encryption R16). */
private val SIGN_IN = setOf("/login", "/login/setup", "/logout", "/unlock")

/** Whether a call reads the theme, which asks for nobody (application-theme R2). */
private fun isAsset(read: Boolean, path: String) = read && path.startsWith("$ASSETS/")

/** Whether [path] asks for nobody (roles-permissions R9, exports-and-sharing R10, application-theme R2): signing in, a share link, the theme. */
internal fun asksForNobody(read: Boolean, path: String) = path in SIGN_IN || (path.startsWith("/shared/") && read) || isAsset(read, path)

/** The right that [path] asks for under [method], or `null` for none (roles-permissions R10). */
internal fun permissionFor(method: HttpMethod, path: String): Permission? {
    fun under(vararg roots: String) = roots.any { path == it || path.startsWith("$it/") }
    val read = method == HttpMethod.Get || method == HttpMethod.Head
    return when {
        // The table of the features says what each role may do, to every role (feature-guide R1); the page of the insights says how many it does not show (insights R14).
        asksForNobody(read, path) || ((path == "/" || path == FEATURES_PAGE || path == INSIGHTS_PAGE) && read) || ((path == TOUR || path == TIPS) && !read) -> null
        under("/roles") -> Permission.ADMIN_SETTINGS
        // A sync writes on both trackers, a link only in HERMES.
        under("/links") && path.endsWith("/sync") && !read -> Permission.PROJECT_MANAGE
        under("/links") -> if (read) Permission.LINKS_READ else Permission.LINKS_WRITE
        under("/release-notes") -> if (read) Permission.RELEASE_NOTES_READ else Permission.RELEASE_NOTES_WRITE
        (path == "/refresh" || path == "/refresh/history") && !read -> Permission.DELIVERY_READ
        under("/milestones", "/themes", "/sync") -> if (read) Permission.DELIVERY_READ else Permission.PROJECT_MANAGE
        // What is said of people changes the report of everyone (product R74).
        path == "/product/people" -> Permission.ADMIN_SETTINGS
        // Its dates are those of the milestones, which it writes in the trackers (product R68).
        under("/product/releases") && path.endsWith("/dates") && !read -> Permission.PROJECT_MANAGE
        under("/work-items", "/categorisation", "/to-do", "/report", INSIGHTS_PAGE, "/product") || path == "/work-items.csv" -> if (read) Permission.DELIVERY_READ else Permission.WORK_ITEMS_WRITE
        path == "/settings" || path == "/settings/secrets" || path == "/settings/menu-entry" -> Permission.OWN_SETTINGS
        path == "/history" && read -> Permission.HISTORY_READ
        path == LOAD_PAGE && read -> Permission.LOAD_READ
        // What the base holds is read with the delivery; what changes it is the administrator's (machine-learning R35).
        (path == "/learning" || path == TRAINING_PAGE) && read -> Permission.DELIVERY_READ
        (path == "/quit" || path == "/demo") && !read || path == "/restart" -> Permission.OWN_SETTINGS
        // A page added without a line here is closed to all but the administrator.
        else -> Permission.ADMIN_SETTINGS
    }
}

internal class RoleGateSettings {
    lateinit var roles: RoleStore

    /** The share link, whose views the gate lets read (exports-and-sharing R11). */
    var share: ShareLink? = null

    /** Whether the application was started with a window, which shows "Quit" (desktop R4). */
    var window = false

    /** Whether this HERMES is a demo (skeleton R34). */
    var demo = false

    /** Whether the product has several delivery trackers (product R44). */
    var severalTrackers = false

    /** Whether the load by person is on (machine-learning R34), which the switch of learning changes while HERMES runs. */
    var load: () -> Boolean = { false }

    /** What every page says of the dry run, `null` while it holds nothing back (dry-run R5). */
    var dryRun: suspend () -> Pair<String, String>? = { null }

    /** Whether HERMES is reading the project by itself, which every page says (storage R29), or the tracker given (product R52). */
    var reading: (Reached?) -> Boolean = { false }

    /** How far its first readings are, `null` when none runs (storage R38). */
    var progress: () -> String? = { null }

    /** What HERMES could not read by itself, which one page says to somebody who may refresh (storage R29). */
    var unread: () -> Said? = { null }

    /** The guided tour, whose card the page of a step shows (feature-guide R12). */
    var tour: Tour? = null

    /** Whether what was saved waits for a restart (settings R4). */
    var restartWaits: () -> Boolean = { false }

    /** Whether a call comes from another machine, which the network mode asks (exports-and-sharing R14). */
    var fromAnotherMachine: (ApplicationCall) -> Boolean = { false }
}

/** The coroutine context that the pages answer a call in, once every gate has run. */
private object PagesContext : Hook<(ApplicationCall) -> CoroutineContext> {
    private val phase = PipelinePhase("PagesContext")

    override fun install(pipeline: ApplicationCallPipeline, handler: (ApplicationCall) -> CoroutineContext) {
        pipeline.insertPhaseBefore(ApplicationCallPipeline.Call, phase)
        pipeline.intercept(phase) { withContext(handler(call)) { proceed() } }
    }
}

/**
 * The gate that every call passes (roles-permissions R4, R9, R10): it says who the call is for, sends a person who
 * is not signed in to the sign-in page, and refuses what the role may not do.
 */
internal val RoleGate = createApplicationPlugin("RoleGate", ::RoleGateSettings) {
    val store = pluginConfig.roles
    val share = pluginConfig.share
    val fromAnotherMachine = pluginConfig.fromAnotherMachine
    val window = pluginConfig.window
    val dryRun = pluginConfig.dryRun
    val demo = pluginConfig.demo
    val severalTrackers = pluginConfig.severalTrackers
    val load = pluginConfig.load
    val reading = pluginConfig.reading
    val unread = pluginConfig.unread
    val tour = pluginConfig.tour
    val restartWaits = pluginConfig.restartWaits

    suspend fun refuse(call: ApplicationCall, viewer: Viewer, why: String) = call.respondHtml(HttpStatusCode.Forbidden) {
        pageHead(message("roles.refused.title"))
        page("", viewer) {
            h1 { +message("roles.refused.heading") }
            p { +why }
            p { a(href = "/") { +message("roles.refused.back") } }
        }
    }

    onCall { call ->
        // A call already answered (a host that is not known) is not answered twice.
        if (call.response.isCommitted) return@onCall
        val path = call.request.path()
        val viewer = withContext(Dispatchers.IO) {
            val roles = store.roles()
            if (!adminConfigured(roles)) {
                Viewer(null, Permission.entries.toSet(), open = true, window = window, dryRun = dryRun(), reading = reading, unread = unread, progress = pluginConfig.progress)
            } else {
                // A cookie that cannot be decoded is no cookie.
                val name = store.signedIn(runCatching { call.request.cookies[SESSION_COOKIE] }.getOrNull(), roles)
                if (name == null && share?.accepts(runCatching { call.request.cookies[SHARED_COOKIE] }.getOrNull()) == true) {
                    Viewer(null, SHARED_RIGHTS, open = false, shared = true)
                } else {
                    Viewer(name, permissionsOf(name, roles), open = false, window = window, dryRun = dryRun(), reading = reading, unread = unread, progress = pluginConfig.progress)
                }
            }
        }.let {
            // A restart would lose what the answer to a form holds.
            val restarts = window && call.request.httpMethod == HttpMethod.Get && !fromAnotherMachine(call) && !it.shared && Permission.OWN_SETTINGS in it.permissions
            if (restarts) it.copy(restartWaits = restartWaits) else it
        }.let { it.copy(demo = demo, severalTrackers = severalTrackers, load = load(), tour = tour?.onPage(call, it)) }
        call.attributes.put(VIEWER, viewer)
        // Everybody can do everything on the machine itself only (exports-and-sharing R14).
        if (viewer.open && fromAnotherMachine(call)) return@onCall call.respondText(message("share.setAdminFirst"), status = HttpStatusCode.Forbidden)
        if (asksForNobody(call.request.httpMethod in setOf(HttpMethod.Get, HttpMethod.Head), path)) return@onCall
        if (viewer.shared) {
            if (!sharedOpens(call.request.httpMethod, path)) refuse(call, viewer, message("share.refused"))
            return@onCall
        }
        if (!viewer.open && viewer.role == null) return@onCall call.seeOther("/login")
        val needed = permissionFor(call.request.httpMethod, path) ?: return@onCall
        if (needed !in viewer.permissions) refuse(call, viewer, message("roles.refused", viewer.role.orEmpty(), message("permission.${needed.key}")))
    }

    // The write lock of the trackers reads the rights there (providers R14).
    on(PagesContext) { call -> call.viewer?.let { viewer -> CurrentRole(viewer.permissions.mapTo(mutableSetOf()) { it.key }) } ?: EmptyCoroutineContext }
}
