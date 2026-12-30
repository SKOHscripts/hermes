package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.NAMED_TRACKERS
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.trackerBoxes
import com.skohscripts.hermes.core.product.trackersIn
import com.skohscripts.hermes.core.product.withTrackers
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.PROFILE_RULES
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.profile.ProfileRule
import com.skohscripts.hermes.core.profile.ValueType
import com.skohscripts.hermes.core.profile.at
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.addressToWrite
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionFile
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.CommonAttributeGroupFacade
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.details
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.strong
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.role
import kotlinx.html.select
import kotlinx.html.small
import kotlinx.html.br
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.textArea
import kotlinx.html.textInput
import kotlinx.html.ul
import kotlinx.html.li
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val RULES = PROFILE_RULES.associateBy { it.key }

/** The identifier of the field of [key] on the page: its box when the key holds others, its value otherwise. */
internal fun fieldOf(key: String): String = (if (RULES[key]?.type == ValueType.OBJECT) "has:" else "v:") + key

/** The place of the trackers of a profile that lists them (settings R14). */
private const val TRACKERS = "trackers"

/** Whether the profile [json] lists its trackers in `product` (product R1). */
private val JsonObject.listsTrackers get() = "product" in this

/**
 * The address of the setting [key] of this profile (settings R10): its field, or the box of the object around it when the profile
 * leaves this object out, since the form drops what is under a box that is not ticked (settings R2). A profile that lists its
 * trackers has them in a place of their own.
 */
internal fun Profile.settingAddress(key: String): String {
    val around = key.substringBefore('.')
    // A tracker has a name when the profile lists it in "product" (product R3).
    if (deliveryTracker.name.isNotEmpty() && around in NAMED_TRACKERS) return "/settings#$TRACKERS"
    val closed = (around == "dependencies" && dependencies == null) || (around == "workQueues" && workQueues == null) || (around == "insights" && insights == InsightSettings())
    return "/settings#" + fieldOf(if (closed) around else key)
}

/** Whether [viewer] has the fields of the profile on the page "Settings" (settings R2): with the right to, and not in a demo. */
internal fun changesTheProfile(viewer: Viewer?) = viewer == null || Permission.ADMIN_SETTINGS in viewer.permissions && !viewer.demo

/** After a sentence, the link to the setting [key] that it speaks of, for whoever may change it (settings R10). */
internal fun FlowOrPhrasingContent.settingLink(profile: Profile, key: String, viewer: Viewer?) {
    if (!changesTheProfile(viewer)) return
    +" "
    a(href = profile.settingAddress(key)) { +message("nav.settings") }
}

private val PRETTY = Json { prettyPrint = true }

/** The text of the profile file that says [json]. */
internal fun profileText(json: JsonObject) = PRETTY.encodeToString(JsonObject.serializer(), json) + "\n"

/** Writes [text] in the profile [file], the former one kept beside it as ".bak" (settings R3, label-words R8). */
internal fun writeProfile(file: Path, text: String) {
    val next = Files.createTempFile(file.parent, file.fileName.toString(), ".new")
    Files.writeString(next, text)
    if (Files.exists(file)) Files.copy(file, file.resolveSibling("${file.fileName}.bak"), StandardCopyOption.REPLACE_EXISTING)
    Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** The product of the [file], which the next start reads, compared with the example of the one that [runs]; `null` when it cannot be. */
internal fun savedProduct(file: Path?, runs: Product): Product? = file?.let {
    runCatching { parseProduct(Files.readString(it)).served() }.getOrNull()?.let { read -> read.copy(trackers = read.trackers.map { one -> one.copy(example = runs.trackers.first().example, learning = one.learning.selecting(runs.trackers.first().learning)) }) }
}

/** These settings with the selection of those that [run], and learning on or off as in them: what was saved serves at once, and waits for no restart (machine-learning R1, R67). */
private fun LearningSettings?.selecting(run: LearningSettings?): LearningSettings? {
    val runs = run ?: LearningSettings()
    return (this ?: LearningSettings()).copy(unselected = runs.unselected, datesReach = runs.datesReach, enabled = runs.enabled).takeUnless { run == null && it == LearningSettings() }
}

/** What the field of [rule] shows for the profile [json] (settings R2): a list as one text per line, nothing for a key the profile leaves out. */
internal fun fieldValue(json: JsonObject, rule: ProfileRule): String = when (val value = json.at(rule.key)) {
    is JsonArray -> value.joinToString("\n") { (it as? JsonPrimitive)?.content ?: "$it" }
    is JsonPrimitive -> value.content
    else -> ""
}

/** Whether [this] rule is a list that a profile must hold and that may be empty: a blank field writes it empty (settings R2). */
private val ProfileRule.mayBeEmpty get() = type == ValueType.STRINGS && required && minItems == 0

/** The keys that a profile that lists its trackers has in its form (settings R2): all but those that name one. */
private val SHARED_RULES = PROFILE_RULES.filter { it.key.substringBefore('.') !in NAMED_TRACKERS }

/** The profile [was], which lists its trackers, with its other keys as the form [fields] says them (settings R2): those that stay keep their place. */
private fun sharedOf(was: JsonObject, fields: Parameters): JsonObject {
    val said = profileOf(fields, SHARED_RULES) + ("product" to was.getValue("product"))
    return JsonObject((was.keys + said.keys).filter(said::containsKey).associateWith(said::getValue))
}

/**
 * The profile that the form [fields] of the keys of these [rules] describes (settings R2): `v:<key>` is the value of a key and
 * `has:<key>` the box of an object that a profile may leave out, whose keys count only when it is ticked.
 */
internal fun profileOf(fields: Parameters, rules: List<ProfileRule> = PROFILE_RULES): JsonObject {
    fun kept(rule: ProfileRule) = rule.required || fields["has:${rule.key}"] != null
    val root = LinkedHashMap<String, Any>()
    for (rule in rules) {
        val path = rule.key.split('.')
        if ((1 until path.size).any { depth -> RULES[path.take(depth).joinToString(".")]?.let(::kept) == false }) continue
        val text = fields["v:${rule.key}"].orEmpty()
        val value: Any = when (rule.type) {
            ValueType.OBJECT -> if (kept(rule)) LinkedHashMap<String, Any>() else null
            ValueType.STRING -> text.takeIf(String::isNotBlank)?.let(::JsonPrimitive)
            ValueType.STRINGS -> text.lines().map(String::trim).filter(String::isNotEmpty).takeIf { it.isNotEmpty() || rule.mayBeEmpty }?.let { JsonArray(it.map(::JsonPrimitive)) }
            // A number typed wrong goes to the check as it is, which says so with the words of any problem.
            ValueType.INTEGER -> text.trim().takeIf(String::isNotEmpty)?.let { it.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it) }
            ValueType.BOOLEAN -> text.toBooleanStrictOrNull()?.let(::JsonPrimitive)
        } ?: continue
        @Suppress("UNCHECKED_CAST")
        val parent = path.dropLast(1).fold(root) { node, part -> node.getOrPut(part) { LinkedHashMap<String, Any>() } as LinkedHashMap<String, Any> }
        parent.putIfAbsent(path.last(), value)
    }
    @Suppress("UNCHECKED_CAST")
    fun json(node: Map<String, Any>): JsonObject = JsonObject(node.mapValues { (_, value) -> if (value is JsonElement) value else json(value as Map<String, Any>) })
    return json(root)
}

/**
 * The profile [json] with the parts that the boxes of [fields] tick (settings R14): `parts:<name>` holds the key of each
 * box of a tracker. Nothing else changes; a tracker whose set stays as it was keeps what it wrote.
 */
internal fun withParts(json: JsonObject, fields: Parameters): JsonObject {
    val trackers = trackersIn(json).map { tracker ->
        val boxes = trackerBoxes(tracker)
        val sent = fields.getAll("parts:${boxes.name}").orEmpty().toSet()
        // A key that is no part stays, for the reading of the profile to refuse it.
        val keys = Part.entries.map { it.key }.filter(sent::contains) + (sent - Part.entries.map { it.key }.toSet())
        when (sent) {
            boxes.role.map { it.key }.toSet() -> JsonObject(tracker - "parts")
            boxes.ticked.map { it.key }.toSet() -> tracker
            else -> JsonObject(tracker + ("parts" to JsonArray(keys.map(::JsonPrimitive))))
        }
    }
    return withTrackers(json, trackers)
}

/**
 * A secret of a profile (settings R5): the [field] of the form, its [account] in the keyring and the [variable] that gives it, for
 * the tracker of this [provider] at [apiUrl]; with several delivery trackers, the token of one says which, [of] (R16).
 */
internal class Secret(val field: String, val account: String, val variable: String, val provider: String, val apiUrl: String, val of: DeliveryTrackerSettings? = null) {
    val name: String get() = if (of == null) message("settings.secret.${this.field}") else message("settings.secret.tokenOf", of.name)

    /** Where the address that the secret was given for is kept (R17). */
    val addressAccount: String get() = "$account/address"

    /** The object of the profile that names its tracker, when this one is not in a list. */
    val tracker: String get() = if (this.field == REQUEST_KEY) "requestTracker" else "deliveryTracker"

    private val rule = RULES.getValue("$tracker.apiUrl").pattern!!

    // The parser of the connectors: what it reads is where a request goes. It makes an address of any text, so what a profile refuses is not given to it.
    private val url = apiUrl.takeIf(Regex(rule.regex)::matches)?.let { runCatching { Url(it) }.getOrNull() }

    /** The address of its tracker as the keyring keeps it (R17); one that a profile refuses stays as it is written. */
    val address: String = "${url?.run { "${protocol.name}://${host.lowercase()}${if (port == protocol.defaultPort) "" else ":$port"}${encodedPath.trimEnd('/')}" } ?: apiUrl} ($provider)"

    /** The address to keep with a secret given for this tracker, `null` while it is not that of an API (R18): that of the example, one that a profile refuses, or one of web pages. */
    val kept: String? get() {
        if (url == null || apiUrl.removeSuffix("/") == rule.example) return null
        return address.takeUnless { this.field != REQUEST_KEY && DeliveryTrackerSettings(provider, apiUrl, of?.project.orEmpty()).addressToWrite != null }
    }

    /** What is said, to who may give it again, of a secret that was given for the address [former] (R17). */
    fun elsewhere(former: String): String = message("settings.secret.elsewhere", name, former, address)

    /** What the page shows of the tracker that the token is for, and sends back with it (R16). */
    val place: String? get() = of?.run { "$project ($apiUrl)" }
}

/** The secrets of [product]: the token of each delivery tracker, in their order, then the key of the request tracker. */
internal fun secretsOf(product: Product): List<Secret> = product.trackers.map { tokenOf(product, it.deliveryTracker.name) } +
    listOfNotNull(requestKeyOf(product).takeIf { product.requestTrackers.isNotEmpty() })

/** Where the key of the request tracker of [product] is (links R7); it may be stored before the profile names this tracker. */
internal fun requestKeyOf(product: Product): Secret =
    product.requestTrackers.firstOrNull().let { Secret(REQUEST_KEY, requestKeyAccount(product.name), REQUEST_KEY_VARIABLE, it?.provider.orEmpty(), it?.apiUrl.orEmpty()) }

/** This secret for the tracker that the form [fields] names (R18), or as it is when the form names none. */
private fun Secret.askedBy(fields: Parameters): Secret =
    Secret(field, account, variable, fields["v:$tracker.provider"] ?: return this, fields["v:$tracker.apiUrl"] ?: return this, of)

/** The field of the key of the request tracker. */
internal const val REQUEST_KEY = "requestKey"

/**
 * What the secret of [field] opens, `null` when this product has no such secret: one that was stored serves at once only where the file
 * still gives the same (settings R9). A field names its tracker (R16): neither another place in the list nor another tracker counts.
 */
private fun Product.opened(field: String): Any? =
    if (field == REQUEST_KEY) requestTrackers.firstOrNull()?.apiUrl
    else trackers.map { it.deliveryTracker }.find { tokenOf(this, it.name).field == field }?.let { Triple(it.provider, it.apiUrl, it.project) }

/**
 * Where the token of the delivery tracker [name] of [product] is (product R6). The only one keeps the place of
 * skeleton R8; one of several never takes it, since what is there may be the token of another address.
 */
internal fun tokenOf(product: Product, name: String): Secret {
    product.trackers.singleOrNull()?.deliveryTracker?.let { return Secret("token", tokenAccount(product.name), TOKEN_VARIABLE, it.provider, it.apiUrl) }
    val of = product.trackers.map { it.deliveryTracker }.first { it.name == name }
    return Secret("token:$name", "${product.name}/trackers/$name", "HERMES_TOKEN_${name.uppercase().replace('-', '_')}", of.provider, of.apiUrl, of)
}

/**
 * Copies the secrets [before] a change of the profile to their accounts [after] it, when its name changed (settings
 * R3), each with its address (R18). An account that holds one keeps it, and what the keyring refuses shows on the page as not defined.
 */
private fun Keyring.carry(before: List<Secret>, after: List<Secret>) {
    // The keyring of the system throws for a secret it does not have.
    fun held(secret: Secret) = runCatching { given(secret) }.getOrNull()
    for (secret in before) {
        val next = after.find { it.field == secret.field && it.account != secret.account } ?: continue
        val given = held(secret) ?: continue
        if (held(next) == null) runCatching {
            // The address goes first: a secret copied without it would take that of the next start.
            keepAddress(next, given.address)
            set(next.account, given.secret)
        }
        // The former entries leave only once their copies are read back under the new name (R13).
        if (held(next)?.let { it.secret == given.secret && it.address == given.address } == true) runCatching { forget(secret) }
    }
}

/** Where a secret comes from (settings R5, R6): the variable, the keyring with the length of the secret and the address that it was given for when it is not that of its tracker (R17), or nowhere, with what the keyring answered. */
internal sealed interface SecretState {
    data object Variable : SecretState
    data class Stored(val length: Int, val elsewhere: String? = null) : SecretState
    data class Missing(val answer: String?) : SecretState
}

internal fun stateOf(secret: Secret, env: Map<String, String>, keyring: Keyring): SecretState = when {
    env[secret.variable].asSecret() != null -> SecretState.Variable
    else -> try {
        keyring.given(secret)?.let { given -> SecretState.Stored(given.secret.length, given.address.takeUnless { given.goesTo(secret.address) }) } ?: SecretState.Missing(null)
    } catch (e: KeyringException) {
        SecretState.Missing(e.message)
    }
}

/**
 * `hermes --check-keyring` (settings R6): what gives each secret of [product], without any secret; then, on an
 * encrypted installation, whether the keyring holds its passphrase, without the passphrase nor its length
 * (encryption R17).
 */
internal fun checkKeyring(path: String, product: Product, env: Map<String, String>, keyring: Keyring, out: (String) -> Unit) {
    out("Profile: $path")
    out("Session bus: DBUS_SESSION_BUS_ADDRESS is ${if (env["DBUS_SESSION_BUS_ADDRESS"].isNullOrEmpty()) "not set" else "set"}")
    for (secret in secretsOf(product)) {
        val state = when (val found = stateOf(secret, env, keyring)) {
            SecretState.Variable -> "given by the variable ${secret.variable}"
            is SecretState.Stored -> "present in the keyring (${found.length} characters)" + found.elsewhere?.let { ", given for $it, while the profile says ${secret.address}: not sent" }.orEmpty()
            is SecretState.Missing -> "not in the keyring" + found.answer?.let { " (the keyring answered: $it)" }.orEmpty()
        }
        out("${secret.account}: $state")
    }
    val directory = dataDirectory(env)
    // A key file that cannot be read is said by the start, not here.
    if (runCatching { ProtectionFile.read(directory) }.getOrNull() !is Protection.Encrypted) return
    val state = try {
        if (keyring.get(passphraseAccount(directory)).isNullOrEmpty()) "not in the keyring" else "present in the keyring"
    } catch (e: KeyringException) {
        "not in the keyring (the keyring answered: ${e.message})"
    }
    out("passphrase of $directory: $state")
}

/** What the settings page says of the encryption of the installation (encryption R9, R11): how to encrypt one in clear, and the passphrase of an encrypted one. */
private fun FlowContent.encryption(door: Door) {
    val directory = "${door.directory}"
    h2 {
        id = "encryption"
        +message("settings.encryption")
    }
    if (door.state !is DoorState.Unlocked) {
        p { +message("settings.encryption.clear", directory) }
        p { a(href = "/protect", classes = LINK_BUTTON) { +message("settings.encryption.encrypt") } }
        return
    }
    p { +message("settings.encryption.on") }
    p {
        +when (val copy = door.keyringCopy) {
            is KeyringCopy.Refused -> message("keyring.unavailable", copy.answer)
            else -> message("settings.encryption.keyring", directory)
        }
    }
    h3 { +message("settings.passphrase.heading") }
    form(action = "/settings/passphrase", method = FormMethod.post) {
        passphraseField("current", message("settings.passphrase.current"), new = false)
        passphraseField("passphrase", message("settings.passphrase.new"), new = true)
        passphraseField("again", message("settings.passphrase.again"), new = true)
        p { button(type = ButtonType.submit) { +message("settings.passphrase.submit") } }
    }
}

/** The sentence that says what the setting [key] changes, and what applies without it (settings R7). */
internal fun settingHelp(key: String): String {
    val name = "settings.help.$key"
    // The names that a value of the profile holds between braces are arguments: braces mean something in a pattern.
    return if ('{' in message(name)) message(name, "{id}", "{ids}", "{count}", "{link}") else message(name)
}

/** The sentence of [rule] under its name, which the field reads as its description (settings R7). */
private fun FlowContent.help(rule: ProfileRule) = small {
    id = "help:${rule.key}"
    +settingHelp(rule.key)
}

private fun CommonAttributeGroupFacade.describedByHelp(rule: ProfileRule) {
    attributes["aria-describedby"] = "help:${rule.key}"
}

/** The field of one key (settings R2), its sentence under its name (R7) and its [problems] under it (R3). */
private fun FlowContent.field(rule: ProfileRule, value: String, problems: List<String>) {
    val name = "v:${rule.key}"
    p("setting") {
        label {
            htmlFor = name
            code { +rule.key }
            if (rule.required && !rule.mayBeEmpty) {
                +" "
                span(QUALIFIER) { +message("settings.required") }
            }
        }
        help(rule)
        when {
            rule.type == ValueType.BOOLEAN || (rule.allowed != null && rule.type != ValueType.STRINGS) -> select {
                id = name
                this.name = name
                describedByHelp(rule)
                val choices = rule.allowed?.map { it to it } ?: listOf("true" to message("settings.yes"), "false" to message("settings.no"))
                if (!rule.required || rule.type == ValueType.BOOLEAN) {
                    option {
                        this.value = ""
                        selected = value.isEmpty()
                        +message("settings.default")
                    }
                }
                for ((choice, text) in choices) {
                    option {
                        this.value = choice
                        selected = choice == value
                        +text
                    }
                }
            }
            rule.type == ValueType.STRINGS -> textArea(rows = "${maxOf(2, value.lines().size + 1)}", cols = "70") {
                id = name
                this.name = name
                describedByHelp(rule)
                +value
            }
            else -> textInput(name = name) {
                this.value = value
                size = if (rule.type == ValueType.INTEGER) "8" else "70"
                id = name
                describedByHelp(rule)
            }
        }
    }
    for (problem in problems) {
        p {
            role = "alert"
            +problem
        }
    }
}

/** The name of the form of the profile, which its button names from the bar under it (application-theme R28). */
private const val PROFILE_FORM = "profile"

/** The field that only the form of a profile that lists its trackers has (settings R2). */
private const val LISTED = "listed"

/**
 * The form of the parts (settings R14): what each part does, once, then one group of boxes for each tracker of [json],
 * ticked as it says, with the [problems] of each under it.
 */
private fun FlowContent.partsForm(json: JsonObject, problems: Map<String, List<String>>) {
    form(action = "/settings/parts", method = FormMethod.post) {
        id = "parts"
        p {
            // Where the list of what was refused leads for what is of no tracker in particular.
            if ("product" in problems) id = fieldOf("product")
            +message("settings.parts.intro")
        }
        ul {
            for (part in Part.entries) {
                li {
                    id = "help:part:${part.key}"
                    strong { +message("settings.part.${part.key}") }
                    +" · ${message("settings.part.${part.key}.help")}"
                }
            }
        }
        trackersIn(json).map(::trackerBoxes).forEachIndexed { index, boxes ->
            val key = "product.trackers[$index].parts"
            fieldSet {
                id = fieldOf(key)
                legend { code { +boxes.name } }
                input(type = InputType.hidden, name = "tracker") { value = boxes.name }
                // The paragraph of labels that the other forms have: each box stands nearer its own name than the next one.
                p {
                    for (part in Part.entries) {
                        label {
                            input(type = InputType.checkBox, name = "parts:${boxes.name}") {
                                value = part.key
                                checked = part in boxes.ticked
                                disabled = part !in boxes.fed
                                attributes["aria-describedby"] = if (part in boxes.fed) "help:part:${part.key}" else "unfed:$index"
                            }
                            +" ${message("settings.part.${part.key}")}"
                        }
                    }
                }
                if (boxes.fed.size < Part.entries.size) {
                    p("qualifier") {
                        id = "unfed:$index"
                        +message("settings.parts.unfed")
                    }
                }
                for (problem in problems[key].orEmpty()) {
                    p {
                        role = "alert"
                        +problem
                    }
                }
            }
        }
        // A plain button: the main one of the page saves the settings (application-theme R9).
        p { button(type = ButtonType.submit) { +message("settings.parts.save") } }
    }
}

/** The addresses that the secrets of [states] are typed for, which a form without a field for them sends back (settings R18). */
private fun FlowContent.secretAddresses(states: List<Pair<Secret, SecretState>>) {
    for ((secret, _) in states) if (secret.of == null) {
        hiddenInput(name = "v:${secret.tracker}.provider") { value = secret.provider }
        hiddenInput(name = "v:${secret.tracker}.apiUrl") { value = secret.apiUrl }
    }
}

/** The fields of the secrets (settings R5): where each comes from, a field that never shows it, and its box "Clear". */
private fun FlowContent.secretFields(states: List<Pair<Secret, SecretState>>) {
    h2 {
        id = "secrets"
        +message("settings.secrets")
    }
    // Of both trackers: the first profile names GitLab, whatever its owner is about to write.
    note {
        id = "token-scope"
        +message("settings.secret.scope")
    }
    for ((secret, found) in states) {
        p {
            val state = when (found) {
                SecretState.Variable -> message("settings.secret.variable", secret.variable)
                is SecretState.Stored -> message("settings.secret.stored")
                is SecretState.Missing -> message("settings.secret.missing") + found.answer?.let { " " + message("settings.secret.answer", it) }.orEmpty()
            }
            label {
                // The name, and under it where the secret comes from, which a long variable name would break.
                span {
                    +secret.name
                    br
                    span("qualifier") { +listOfNotNull(secret.place, state).joinToString(" · ") }
                }
                +" "
                // Without "new-password" a browser may fill in the password of the sign-in page, which a save would store.
                passwordInput(name = secret.field) {
                    attributes["autocomplete"] = "new-password"
                    if (secret.field != REQUEST_KEY) attributes["aria-describedby"] = "token-scope"
                }
            }
            +" "
            label {
                input(type = InputType.checkBox, name = "clear:${secret.field}")
                +" ${message("settings.secret.clear")}"
            }
            // Last: the style aligns the box with the field by the label just before it.
            secret.place?.let { hiddenInput(name = "for:${secret.field}") { value = it } }
        }
        (found as? SecretState.Stored)?.elsewhere?.let {
            p {
                role = "alert"
                +secret.elsewhere(it)
            }
        }
    }
}

/**
 * The settings page (settings R1 to R5, R9, R16): the profile of [file] and the secrets of [product] in [keyring] as one form.
 * HERMES runs with [product] and with the secrets that are [live], by their field; it [restarts] from its window
 * (desktop R13). A demo has no [file]: it shows no form.
 */
internal fun Application.settingsPage(
    product: Product,
    file: Path?,
    dataFolder: Path?,
    env: Map<String, String>,
    keyring: Keyring?,
    notice: Notice,
    door: Door? = null,
    menu: MenuOffer? = null,
    live: Map<String, LiveSecret> = emptyMap(),
    restarts: Boolean = false,
    serve: (LearningSettings?) -> Unit = {},
) {
    /** The product of the file, which the next start reads; `null` when it cannot be. */
    fun saved(): Product? = savedProduct(file, product)

    /** Whether HERMES runs with something else than what was [saved], until it restarts (R4). */
    fun late(saved: Product?) = saved != product || live.values.any(LiveSecret::waits)

    /** The secrets under the name that the file gives, where the next start looks for them (R5). */
    fun secrets(): List<Secret> = secretsOf(saved() ?: product)
    fun sections(rules: List<ProfileRule>) = listOf("" to rules.filter { '.' !in it.key && it.type != ValueType.OBJECT }) +
        rules.filter { '.' !in it.key && it.type == ValueType.OBJECT }.map { top -> top.key to rules.filter { it.key == top.key || it.key.startsWith("${top.key}.") } }

    /** The title of the profile [json], and what the file holds that is of no use any more (R2). */
    fun FlowContent.profileHeading(json: JsonObject?) {
        h2 { +message("settings.profile") }
        for (key in json?.let { runCatching { parseProduct("$it").retired }.getOrNull() }.orEmpty()) p { +message("settings.retired.$key") }
        if (json != null) p {
            id = "labels"
            a(href = LABELS_PAGE) { +message("labels.link") }
        }
    }

    /** The sections of the profile [json] (R2), whose boxes are [ticked] or not, with the [problems] of each key (R3). */
    fun FlowContent.profileFields(json: JsonObject, ticked: (String) -> Boolean, problems: Map<String, List<String>>) {
        for ((name, rules) in sections(if (json.listsTrackers) SHARED_RULES else PROFILE_RULES)) {
            // Each section is a folded panel, as the panels of the other pages (application-theme R11).
            details("fold") {
                if (name.isEmpty() || rules.any { it.key in problems }) attributes["open"] = "open"
                summary { +(name.ifEmpty { message("settings.general") }) }
                for (rule in rules) {
                    if (rule.type != ValueType.OBJECT) {
                        field(rule, fieldValue(json, rule), problems[rule.key].orEmpty())
                    } else {
                        p("setting") {
                            if (rule.required) {
                                span {
                                    code { +rule.key }
                                    +" "
                                    span(QUALIFIER) { +message("settings.required") }
                                }
                            } else {
                                label {
                                    input(type = InputType.checkBox, name = "has:${rule.key}") {
                                        id = "has:${rule.key}"
                                        checked = ticked(rule.key)
                                        describedByHelp(rule)
                                    }
                                    +" "
                                    code { +rule.key }
                                    +" ${message("settings.present")}"
                                }
                            }
                            help(rule)
                        }
                        for (problem in problems[rule.key].orEmpty()) {
                            p {
                                role = "alert"
                                +problem
                            }
                        }
                    }
                }
            }
        }
    }

    /** The page; [json] is the profile of the file, or a form that was refused, with the [problems] of each key (R3). It offers to [restart] (R4). */
    fun HTML.settings(viewer: Viewer?, shown: Said?, json: JsonObject?, ticked: (String) -> Boolean, problems: Map<String, List<String>>, states: List<Pair<Secret, SecretState>>, entry: EntryState?, restart: Boolean = false) {
        pageHead(message("settings.pageTitle"))
        page("/settings", viewer, top = true) {
            h1 { +message("settings.heading") }
            lastNotice(shown, viewer)
            if (restart) {
                form(action = "/restart", method = FormMethod.post, classes = "actions") {
                    button(type = ButtonType.submit) { +message("restart.submit") }
                    span { +message("restart.waits") }
                }
            }
            if (problems.isNotEmpty()) {
                ul {
                    for ((key, found) in problems) {
                        li {
                            // What is wrong in the context of a tracker has no field here.
                            a(href = "#${if (key.startsWith("product.") && !key.endsWith(".parts")) TRACKERS else fieldOf(key)}") { code { +key } }
                            +": ${found.map { it.substringAfter(": ") }.distinct().joinToString("; ")}"
                        }
                    }
                }
            }
            if (file == null || keyring == null) {
                p { +message("settings.demo") }
                return@page
            }
            p { +message("settings.restart") }
            p { +message("settings.where", "$file", "$dataFolder") }
            val administers = viewer == null || Permission.ADMIN_SETTINGS in viewer.permissions
            if (administers && json?.listsTrackers == true) {
                h2 {
                    id = TRACKERS
                    +message("settings.trackers")
                }
                // Not for a list that cannot be read.
                if (runCatching { trackersIn(json).map(::trackerBoxes) }.isSuccess) {
                    partsForm(json, problems)
                    p { +message("settings.trackers.rest") }
                } else {
                    p { +message("settings.product") }
                }
            }
            if (administers && json != null) {
                // One form holds all that its button saves (R1).
                form(action = "/settings/profile", method = FormMethod.post) {
                    id = PROFILE_FORM
                    secretFields(states)
                    if (json.listsTrackers) {
                        secretAddresses(states)
                        // Which of the two forms of a profile this one is of (R2).
                        hiddenInput(name = LISTED) { value = "yes" }
                    }
                    profileHeading(json)
                    profileFields(json, ticked, problems)
                }
                // The form is longer than the window: its button stays at the bottom of the window from the top of the page on
                // (application-theme R28). A bar inside the form would only show once the form is reached, which the list of
                // what was refused can push out of the window, so the button stands after the form and names it.
                p("stay") {
                    button(type = ButtonType.submit, classes = MAIN_BUTTON) {
                        attributes["form"] = PROFILE_FORM
                        +message("settings.save")
                    }
                }
            } else {
                form(action = "/settings/secrets", method = FormMethod.post) {
                    secretFields(states)
                    secretAddresses(states)
                    p { button(type = ButtonType.submit) { +message("settings.secrets.save") } }
                }
                if (administers) {
                    profileHeading(null)
                    p { +message("settings.unreadable") }
                }
            }
            entry?.let { menuSettings(it) }
            if (!administers) return@page
            door?.let { encryption(it) }
            p { a(href = "/roles") { +message("nav.roles") } }
        }
    }

    /**
     * Does what the form [fields] asks of the secrets, those of the page [before] the save, and says all that was saved (R3, R5):
     * [written] when the profile was, [refusal] when it could not be, told whether a secret was. The secrets ticked are cleared
     * first, the others follow a change of name, and those typed come last, over what the new name already held.
     */
    fun Keyring.save(fields: Parameters, before: List<Secret>, written: Boolean = false, refusal: ((Boolean) -> String)? = null): Said {
        var refused = 0
        var withoutAddress = 0
        var answer = ""
        // The trackers whose address changed since the page was shown: their token was typed for the former one (R16).
        val moved = mutableListOf<String>()
        // The variables that give the secrets typed and refused (R12).
        val variables = mutableListOf<String>()
        fun done(action: () -> Unit): Int = try {
            action()
            1
        } catch (e: KeyringException) {
            refused++
            answer = e.message.orEmpty()
            0
        }
        // One that a variable gives stays the one that runs, as at the next start.
        fun running(secret: Secret) = live[secret.field]?.takeIf { env[secret.variable].asSecret() == null }
        val (ticked, others) = before.partition { fields["clear:${it.field}"] != null }
        val cleared = ticked.sumOf { done { forget(it).also { _ -> running(it)?.clear() } } }
        val after = secrets()
        carry(before, after)
        val stored = others.sumOf { secret ->
            val typed = fields[secret.field].asSecret()
            // The key of a tracker that the same form takes out of the profile keeps its place.
            if (typed == null) return@sumOf 0
            if (secret.of != null && fields["for:${secret.field}"] != secret.place) return@sumOf 0.also { moved += secret.of.name }
            val next = after.find { it.field == secret.field } ?: secret
            val address = next.askedBy(fields).kept
            val kept = done {
                set(next.account, typed)
                running(secret)?.store(Given(typed, address))
            }
            if (kept == 0) {
                variables += secret.variable
            } else {
                // After the secret (R18): the former one never stays beside the new address.
                try {
                    keepAddress(next, address)
                } catch (e: KeyringException) {
                    withoutAddress++
                    answer = e.message.orEmpty()
                }
            }
            kept
        }
        // A secret goes to the tracker it was typed for and to no other (R9, R17): never to the one that runs when the file names
        // another, nor when what came with it was refused.
        val saved = saved()
        if (refusal == null && saved != null) for (secret in after) {
            live[secret.field]?.settle(secret, runs = saved.opened(secret.field) == product.opened(secret.field))
            // One typed beside an address that was refused takes the one saved now; what the keyring refuses, the next start says.
            runCatching { given(secret)?.let { keepMissingAddress(secret, it) } }
        }
        val changed = stored + cleared > 0
        val failures = listOfNotNull(refusal?.invoke(changed), message("settings.secrets.moved", moved.joinToString()).takeIf { moved.isNotEmpty() }, message("settings.secrets.refused", refused, answer).takeIf { refused > 0 }, message("settings.secrets.variable", variables.size, variables.joinToString()).takeIf { variables.isNotEmpty() }, message("settings.secrets.withoutAddress", withoutAddress, answer).takeIf { withoutAddress > 0 })
        val successes = listOfNotNull(
            message(if (late(saved)) "settings.saved" else "settings.saved.inUse").takeIf { refusal == null && (written || changed) },
            message("settings.secrets.done", stored, cleared).takeIf { changed },
        )
        return Said((failures + successes).joinToString(" ").ifEmpty { message("settings.unchanged") }, failures.isNotEmpty())
    }

    fun stored(): JsonObject? = file?.let { runCatching { Json.parseToJsonElement(Files.readString(it)) as? JsonObject }.getOrNull() }

    /** Where each secret comes from, for the trackers of the file, or for those that a refused form names, which the page shows again. */
    fun states(fields: Parameters? = null) = if (keyring == null) emptyList() else secrets().map { secret -> (fields?.let(secret::askedBy) ?: secret).let { it to stateOf(it, env, keyring) } }
    suspend fun entry(call: ApplicationCall) = withContext(Dispatchers.IO) { menu?.takeUnless { fromAnotherMachine(call) }?.entry?.state() }

    /**
     * Writes [text], the file of [sent], once [check] accepts it (R3, R14), then does what [fields] asks of the secrets.
     * The page follows with the notice, or the form comes back as it was sent, its boxes [ticked], with its problems.
     */
    suspend fun Keyring.saves(
        call: ApplicationCall, fields: Parameters, sent: JsonObject, text: String, check: () -> Unit,
        advice: () -> List<Advice> = { emptyList() }, ticked: (String) -> Boolean,
    ) {
        val target = file!!
        var problems = emptyMap<String, List<String>>()
        var refusal: ((Boolean) -> String)? = null
        val said = withContext(Dispatchers.IO) {
            val before = secrets()
            var written = false
            try {
                check()
                // Writing again what the file says would lose the copy before the last change, the only way back.
                if (sent != stored()) {
                    writeProfile(target, text)
                    written = true
                    serve(parseProduct(text).trackers.first().learning)
                }
            } catch (e: ProfileException) {
                // An item of a list that is refused is a problem of the list.
                problems = e.problems.groupBy { it.substringBefore(": ").replace(Regex("\\[\\d+]$"), "") }
                refusal = { others -> message(if (others) "settings.profileRefused" else "settings.refused", problems.size) }
            } catch (e: java.io.IOException) {
                refusal = { message("settings.notWritten", "$target", e.message ?: e::class.java.simpleName) }
            }
            save(fields, before, written, refusal)
        }
        if (refusal == null) {
            notice.set(Said(said.text, said.failed, advice()))
            return call.seeOther("/settings")
        }
        val found = withContext(Dispatchers.IO) { states(fields) }
        val entry = entry(call)
        call.respondHtml(HttpStatusCode.BadRequest) { settings(call.viewer, said, sent, ticked, problems, found, entry) }
    }

    routing {
        get("/settings") {
            val (json, found) = withContext(Dispatchers.IO) { stored() to states() }
            // Not with a file that cannot be read: HERMES would not start again.
            val restart = restarts && !fromAnotherMachine(call) && withContext(Dispatchers.IO) { saved() }?.let(::late) == true
            val entry = entry(call)
            val shown = notice.take()
            call.respondHtml { settings(call.viewer, shown, json, { json?.at(it) != null }, emptyMap(), found, entry, restart) }
        }
        post("/settings/profile") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (file == null || keyring == null) return@post call.respond(HttpStatusCode.NotFound)
            val fields = call.receiveParameters()
            val was = withContext(Dispatchers.IO) { stored() }
            // The page was shown for the other form of the profile: this one would name trackers that the file lists now, or drop the only one it names (product R1).
            if ((was?.listsTrackers == true) != (LISTED in fields)) return@post call.respond(HttpStatusCode.Conflict)
            val sent = if (was?.listsTrackers == true) sharedOf(was, fields) else profileOf(fields)
            val text = profileText(sent)
            keyring.saves(call, fields, sent, text, { parseProduct(text).served() }, { addressAdvice(parseProduct(text)) }) { fields["has:$it"] != null || RULES[it]?.required == true }
        }
        post("/settings/parts") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (file == null || keyring == null) return@post call.respond(HttpStatusCode.NotFound)
            val fields = call.receiveParameters()
            // The boxes are those of the trackers that the page showed: the file may list others since, or none.
            val was = withContext(Dispatchers.IO) { stored()?.takeIf { "product" in it && runCatching { parseProduct("$it") }.isSuccess } }
            if (was == null || trackersIn(was).map { trackerBoxes(it).name } != fields.getAll("tracker")) return@post call.respond(HttpStatusCode.Conflict)
            val sent = withParts(was, fields)
            val text = profileText(sent)
            // As a start reads it (product R50): HERMES would not come back from the restart that follows.
            keyring.saves(call, fields, sent, text, { parseProduct(text).served() }) { sent.at(it) != null }
        }
        post("/settings/secrets") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (keyring == null) return@post call.respond(HttpStatusCode.NotFound)
            val fields = call.receiveParameters()
            notice.set(withContext(Dispatchers.IO) { keyring.save(fields, secrets()) })
            call.seeOther("/settings")
        }
    }
}
