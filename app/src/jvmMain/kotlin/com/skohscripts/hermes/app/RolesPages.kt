package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.PRESETS
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.READER
import com.skohscripts.hermes.core.roles.Role
import com.skohscripts.hermes.core.roles.adminConfigured
import com.skohscripts.hermes.core.roles.permissionsOf
import com.skohscripts.hermes.core.roles.rolesOfFile
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.role
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textInput
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/** The role of the first administrator (roles-permissions R5). */
internal const val FIRST_ADMINISTRATOR = "Admin"

/**
 * Takes the roles of [file] when no role exists (roles-permissions R16), and keeps where and when they came from
 * (R17); a file that is not valid is said on [err] and left alone.
 */
internal fun importRolesFile(roles: RoleStore, file: Path, err: (String) -> Unit, now: Instant = Instant.now()) {
    if (roles.roles().isNotEmpty() || !Files.isRegularFile(file)) return
    val read = runCatching { Files.readString(file) }.getOrNull()?.let(::rolesOfFile) ?: return err("roles: $file is not a valid roles file, nothing was taken from it")
    roles.save(read)
    roles.imported = "$file" to "$now"
}

private fun label(permission: Permission) = message("permission.${permission.key}")

private fun HTML.frame(title: String, content: kotlinx.html.BODY.() -> Unit) {
    pageHead(title)
    body { content() }
}

/** The sign-in page (roles-permissions R5, R6): the form of the first administrator while [roles] has none, the roles and a password after. */
private fun HTML.signIn(roles: Map<String, Role>, problem: String?) = frame(message("login.title")) {
    val open = !adminConfigured(roles)
    h1 { +message(if (open) "setup.heading" else "login.heading") }
    problem?.let {
        p {
            role = "alert"
            +it
        }
    }
    if (open) {
        p { +message("setup.intro") }
        form(action = "/login/setup", method = FormMethod.post) {
            for (field in listOf("password", "confirmation")) {
                p {
                    label {
                        +"${message("setup.$field")} "
                        passwordInput(name = field) {
                            required = true
                            minLength = "8"
                            attributes["autocomplete"] = "new-password"
                        }
                    }
                }
            }
            p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("setup.submit") } }
        }
    } else {
        form(action = "/login", method = FormMethod.post) {
            p {
                label {
                    +"${message("login.role")} "
                    select {
                        name = "role"
                        for (name in roles.filterValues { it.enabled }.keys.sorted()) option { +name }
                    }
                }
            }
            p {
                label {
                    +"${message("login.password")} "
                    passwordInput(name = "password") {
                        required = true
                        attributes["autocomplete"] = "current-password"
                    }
                }
            }
            p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("login.submit") } }
        }
    }
}

/** The pages of the roles (roles-permissions R5 to R8, R12 to R15, R17): signing in and out, and the roles page. */
internal fun Application.rolesPages(roles: RoleStore, notice: Notice, share: ShareLink? = null, network: Boolean = false) {
    suspend fun stored() = withContext(Dispatchers.IO) { roles.roles() }

    fun ApplicationCall.session(value: String, seconds: Int) =
        response.cookies.append(Cookie(SESSION_COOKIE, value, maxAge = seconds, path = "/", httpOnly = true, extensions = mapOf("SameSite" to "Strict")))

    routing {
        get("/login") {
            val all = stored()
            call.respondHtml { signIn(all, null) }
        }
        post("/login/setup") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val all = stored()
            if (adminConfigured(all)) return@post call.seeOther("/login")
            val form = call.receiveParameters()
            val password = form["password"].orEmpty()
            val problem = if (password.length < 8) "setup.short" else if (password != form["confirmation"]) "setup.different" else null
            if (problem != null) return@post call.respondHtml(HttpStatusCode.BadRequest) { signIn(all, message(problem)) }
            val saved = withContext(Dispatchers.Default) { all + (FIRST_ADMINISTRATOR to roles.role(Permission.entries, password)) }
            withContext(Dispatchers.IO) { roles.save(saved) }
            call.session(roles.cookie(FIRST_ADMINISTRATOR, saved), SESSION_SECONDS)
            call.seeOther("/")
        }
        post("/login") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val all = stored()
            val form = call.receiveParameters()
            val name = form["role"].orEmpty()
            if (!withContext(Dispatchers.Default) { roles.verified(name, form["password"].orEmpty(), all) }) {
                return@post call.respondHtml(HttpStatusCode.Unauthorized) { signIn(all, message("login.wrong")) }
            }
            call.session(roles.cookie(name, all), SESSION_SECONDS)
            call.seeOther("/")
        }
        post("/logout") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            call.session("", 0)
            call.seeOther("/login")
        }
        get("/roles") {
            val all = stored().toSortedMap()
            val imported = withContext(Dispatchers.IO) { roles.imported }
            val shared = withContext(Dispatchers.IO) { share?.let { it.address(call) to it.base } }
            val shown = notice.take()
            call.respondHtml {
                frame(message("roles.pageTitle")) {
                    pagesNav("/roles", call.viewer)
                    h1 { +message("roles.heading") }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    imported?.let { (file, time) -> p { +message("roles.imported", file, localTime(Instant.parse(time))) } }
                    if (all.isEmpty()) {
                        p { +message("roles.none") }
                    } else {
                        table {
                            caption { +message("roles.caption") }
                            thead { tr { for (column in listOf("role", "rights", "state", "delete")) th(ThScope.col) { +message("roles.column.$column") } } }
                            tbody {
                                for ((name, one) in all) {
                                    tr {
                                        td { +name }
                                        td { span("chips") { for (permission in Permission.entries) if (permission.key in one.permissions) chip(label(permission)) } }
                                        // A role that is not enabled signs nobody in: the one to look at (application-theme R8).
                                        td { if (one.enabled) chip(message("roles.enabled")) else chip(message("roles.disabled"), "watch") }
                                        td {
                                            form(action = "/roles/delete", method = FormMethod.post) {
                                                hiddenInput(name = "name") { value = name }
                                                label {
                                                    input(type = InputType.checkBox, name = "confirm") { required = true }
                                                    +" ${message("roles.confirm", name)}"
                                                }
                                                +" "
                                                button(type = ButtonType.submit) { +message("roles.delete") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // A download has the look of a neutral button, as on the other pages (application-theme R10).
                        p { a(href = "/roles/export.json", classes = LINK_BUTTON) { +message("roles.export") } }
                    }
                    shared?.let { (address, base) -> shareSection(address, base, network) }
                    h2 { +message("roles.form") }
                    form(action = "/roles", method = FormMethod.post) {
                        p { +message("roles.form.hint") }
                        p {
                            label {
                                +"${message("roles.name")} "
                                textInput(name = "name") {
                                    required = true
                                    maxLength = "64"
                                }
                            }
                            +" "
                            label {
                                +"${message("login.password")} "
                                passwordInput(name = "password") {
                                    required = true
                                    attributes["autocomplete"] = "new-password"
                                }
                            }
                        }
                        p {
                            label {
                                +"${message("roles.preset")} "
                                select {
                                    name = "preset"
                                    option {
                                        value = ""
                                        +message("roles.preset.none")
                                    }
                                    for (preset in PRESETS.keys) {
                                        option {
                                            value = preset
                                            +message("roles.preset.$preset")
                                        }
                                    }
                                }
                            }
                        }
                        fieldSet {
                            legend { +message("roles.rights") }
                            for (permission in Permission.entries) {
                                p {
                                    label {
                                        input(type = InputType.checkBox, name = "permission") { value = permission.key }
                                        +" ${label(permission)}"
                                    }
                                }
                            }
                        }
                        p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("roles.save") } }
                    }
                    if (all.isNotEmpty()) {
                        h2 { +message("roles.matrix") }
                        table {
                            caption { +message("roles.matrix.caption") }
                            thead {
                                tr {
                                    th(ThScope.col) { +message("roles.column.right") }
                                    for (name in all.keys) th(ThScope.col) { +name }
                                }
                            }
                            tbody {
                                for (permission in Permission.entries) {
                                    tr {
                                        th(ThScope.row) { +label(permission) }
                                        for (name in all.keys) td { +(if (permission in permissionsOf(name, all)) message("roles.yes") else "–") }
                                    }
                                }
                            }
                        }
                    }
                    p { +message("roles.note") }
                }
            }
        }
        post("/roles") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val name = form["name"].orEmpty().trim().take(64)
            val password = form["password"].orEmpty()
            val all = stored()
            val ticked = form.getAll("permission").orEmpty()
            val rights = PRESETS[form["preset"]] ?: Permission.entries.filter { it.key in ticked }.ifEmpty { READER }
            val said = when {
                name.isEmpty() || password.isEmpty() -> message("roles.incomplete")
                else -> {
                    val saved = withContext(Dispatchers.Default) { all + (name to roles.role(rights, password, all[name]?.enabled ?: true)) }
                    // Without an administrator the application would open to everybody again.
                    if (adminConfigured(all) && !adminConfigured(saved)) {
                        message("roles.lastAdministrator.kept")
                    } else {
                        withContext(Dispatchers.IO) { roles.save(saved) }
                        message("roles.saved", name)
                    }
                }
            }
            notice.set(said)
            call.seeOther("/roles")
        }
        post("/roles/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val name = form["name"].orEmpty()
            val all = stored()
            if (name in all && !form["confirm"].isNullOrEmpty()) {
                val left = all - name
                if (adminConfigured(all) && !adminConfigured(left)) {
                    notice.set(message("roles.lastAdministrator"))
                } else {
                    withContext(Dispatchers.IO) { roles.save(left) }
                    notice.set(message("roles.deleted", name))
                }
            }
            call.seeOther("/roles")
        }
        get("/roles/export.json") {
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"roles.json\"")
            call.respondText(ROLES_JSON.encodeToString(stored().toSortedMap().toMap()) + "\n", ContentType.Application.Json)
        }
    }
}
