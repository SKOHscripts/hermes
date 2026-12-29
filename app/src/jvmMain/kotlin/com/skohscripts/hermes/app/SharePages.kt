package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.links.shareBase
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.queryString
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.textInput
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import kotlinx.html.id

internal const val SHARED_COOKIE = "hermes_shared"

/** What a shared view may read (exports-and-sharing R11, R12). */
internal val SHARED_RIGHTS = setOf(Permission.LINKS_READ, Permission.DELIVERY_READ)

/** The pages of a shared view, in the order of the navigation (exports-and-sharing R11). */
internal val SHARED_PAGES = listOf("/work-items", "/milestones", "/links", "/report", "/themes")

/** Whether a shared view opens [path] under [method] (exports-and-sharing R11): its five pages, "Product" of a product of several trackers with the closest work items, their exports and the pages of a theme, of a subject and of a product release, read only. */
internal fun sharedOpens(method: HttpMethod, path: String): Boolean = (method == HttpMethod.Get || method == HttpMethod.Head) &&
    (path == "/" || path in SHARED_PAGES || path == "/work-items.csv" || path == "/product" || path == "/product/closest" || path.startsWith("/product/subjects/") || path.startsWith("/product/releases/") || path.startsWith("/links/export.") || path.startsWith("/themes/") || path.startsWith("/milestones/"))

private val ADDRESS = Regex("^https?://[^/\\s?#]+$")

/**
 * The share link (exports-and-sharing R8 to R10): its token and its base, kept in the settings of the application,
 * and the cookie of the views it opens, signed with the token so that another link ends them.
 */
internal class ShareLink(private val store: LocalStore, private val roles: RoleStore) {
    var token: String?
        get() = store.setting("", "", "shareToken")?.takeIf { it.isNotEmpty() }
        set(value) = store.saveSetting("", "", "shareToken", value.orEmpty())

    var base: String
        get() = store.setting("", "", "shareBase").orEmpty()
        set(value) = store.saveSetting("", "", "shareBase", value)

    fun create() {
        token = HexFormat.of().formatHex(ByteArray(32).also(SecureRandom()::nextBytes))
    }

    /** Whether [given] is the token of the link, compared in constant time. */
    fun opens(given: String): Boolean = token?.let { MessageDigest.isEqual(it.toByteArray(), given.toByteArray()) } == true

    fun cookie(): String? = token?.let { roles.signed("shared\n$it") }

    fun accepts(cookie: String?): Boolean = cookie != null && cookie()?.let { MessageDigest.isEqual(it.toByteArray(), cookie.toByteArray()) } == true

    /** The address of the link for who asked [call] (exports-and-sharing R9), or `null` without link. */
    fun address(call: ApplicationCall): String? = token?.let { token ->
        // The Host passed the rule of the known hosts; a request without one is named by where it arrived.
        val asked = call.request.headers[HttpHeaders.Host] ?: call.request.origin.let { "${it.serverHost}:${it.serverPort}" }
        "${base.ifEmpty { "${call.request.origin.scheme}://$asked" }}/shared/$token"
    }
}

/** The names that name this machine in a `Host` (exports-and-sharing R13): the addresses of its interfaces and its name. */
internal fun machineNames(): Set<String> = buildSet {
    NetworkInterface.networkInterfaces().forEach { network -> network.inetAddresses().forEach { add(it.hostAddress.substringBefore('%')) } }
    machineName()?.let { add(it.lowercase()) }
}

internal fun machineName(): String? = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()

/** Whether [call] comes from another machine (exports-and-sharing R14); a caller that cannot be read is another machine. */
internal fun fromAnotherMachine(call: ApplicationCall): Boolean = runCatching { !InetAddress.getByName(call.request.local.remoteAddress).isLoopbackAddress }.getOrDefault(true)

/** The section "Share link" of the roles page (exports-and-sharing R8, R9). */
internal fun FlowContent.shareSection(address: String?, base: String, network: Boolean) {
    h2 {
        id = "share-link"
        +message("share.heading")
    }
    if (address == null) {
        empty(message("share.none"))
    } else {
        p {
            +"${message("share.link")} "
            code { +address }
        }
        p { +message("share.gives") }
    }
    if (!network) p { +message("share.localOnly") }
    form(action = "/roles/share", method = FormMethod.post) {
        p {
            label {
                +"${message("share.base")} "
                textInput(name = "base") {
                    value = base
                    size = "40"
                }
            }
        }
        p {
            for (action in listOfNotNull("save", "create", "stop".takeIf { address != null })) {
                button(type = ButtonType.submit, name = "action") {
                    value = action
                    +message("share.action.$action")
                }
                +" "
            }
        }
    }
}

/** The route that opens a shared view and the form of the share link (exports-and-sharing R8 to R10). */
internal fun Application.sharePages(share: ShareLink, notice: Notice) {
    routing {
        get("/shared/{token}") {
            val cookie = withContext(Dispatchers.IO) { share.cookie().takeIf { share.opens(call.parameters["token"].orEmpty()) } }
                ?: return@get call.respond(HttpStatusCode.NotFound)
            // A person who is signed in, or an application open to all, keeps what it has.
            if (call.viewer?.let { !it.open && it.role == null } != false) {
                // Lax: a link followed from another site must still carry the cookie to the links page.
                call.response.cookies.append(Cookie(SHARED_COOKIE, cookie, maxAge = SESSION_SECONDS, path = "/", httpOnly = true, extensions = mapOf("SameSite" to "Lax")))
            }
            call.seeOther("/links" + call.request.queryString().let { if (it.isEmpty()) "" else "?$it" })
        }
        post("/roles/share") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val fields = call.receiveParameters()
            val base = shareBase(fields["base"].orEmpty()).orEmpty()
            val said = if (base.isNotEmpty() && !ADDRESS.matches(base)) {
                message("share.base.refused", base) to true
            } else {
                withContext(Dispatchers.IO) {
                    share.base = base
                    when (fields["action"]) {
                        "create" -> message("share.created").also { share.create() }
                        "stop" -> message("share.stopped").also { share.token = null }
                        else -> message("share.base.saved")
                    } to false
                }
            }
            notice.set(said.first, failed = said.second)
            call.seeOther("/roles")
        }
    }
}

/** The host of the base of the share link, which names this machine too (exports-and-sharing R13). */
internal fun ShareLink.baseHost(): String? = runCatching { URI(base).host?.lowercase() }.getOrNull()
