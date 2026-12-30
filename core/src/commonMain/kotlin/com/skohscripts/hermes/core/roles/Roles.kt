package com.skohscripts.hermes.core.roles

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** A right of the application (roles-permissions R1): its [key], as a roles file writes it, and the right it [gives]. */
enum class Permission(val key: String, val gives: Permission? = null) {
    LINKS_READ("links.read"),
    DELIVERY_READ("delivery.read"),
    RELEASE_NOTES_READ("releaseNotes.read"),
    HISTORY_READ("history.read"),
    LINKS_WRITE("links.write", LINKS_READ),
    WORK_ITEMS_WRITE("workItems.write", DELIVERY_READ),
    PROJECT_MANAGE("project.manage", DELIVERY_READ),
    RELEASE_NOTES_WRITE("releaseNotes.write", RELEASE_NOTES_READ),
    /** The page "Load", which measures people: no other right gives it (machine-learning R34). */
    LOAD_READ("load.read"),
    OWN_SETTINGS("settings.own"),
    ADMIN_SETTINGS("settings.admin", OWN_SETTINGS),
}

/** The rounds of a new password (roles-permissions R3). */
const val PASSWORD_ROUNDS = 600_000

/** A role as it is kept (roles-permissions R2): the keys of its rights, the hash of its password with its salt and rounds, and its state. */
@Serializable
data class Role(val permissions: List<String>, val passwordHash: String, val salt: String, val rounds: Int = PASSWORD_ROUNDS, val enabled: Boolean = true)

/** The rights of [keys] and those they give (roles-permissions R1); a key that is no right gives nothing. */
fun granted(keys: Collection<String>): Set<Permission> =
    Permission.entries.filter { it.key in keys }.flatMapTo(mutableSetOf()) { listOfNotNull(it, it.gives) }

/** What the role named [name] may do among [roles] (roles-permissions R2): nothing for no role, an unknown one or one that is not enabled. */
fun permissionsOf(name: String?, roles: Map<String, Role>): Set<Permission> = roles[name]?.takeIf { it.enabled }?.let { granted(it.permissions) }.orEmpty()

/** Whether an enabled role that administers the settings has a password (roles-permissions R4): without one the application is open. */
fun adminConfigured(roles: Map<String, Role>): Boolean = roles.values.any { it.enabled && it.passwordHash.isNotEmpty() && Permission.ADMIN_SETTINGS in granted(it.permissions) }

/** The rights of the reader (roles-permissions R13): the four rights to read, and its own settings. */
val READER: Set<Permission> = setOf(Permission.LINKS_READ, Permission.DELIVERY_READ, Permission.RELEASE_NOTES_READ, Permission.HISTORY_READ, Permission.OWN_SETTINGS)

/** The presets of the role form, by key (roles-permissions R13). */
val PRESETS: Map<String, Set<Permission>> = linkedMapOf(
    "reader" to READER,
    "releaseNotesWriter" to READER + Permission.RELEASE_NOTES_WRITE,
    "linksEditor" to READER + Permission.LINKS_WRITE,
    "deliveryEditor" to READER + Permission.WORK_ITEMS_WRITE,
    "fullEditor" to READER + setOf(Permission.LINKS_WRITE, Permission.WORK_ITEMS_WRITE, Permission.PROJECT_MANAGE),
    "administrator" to Permission.entries.toSet(),
)

private val HEXADECIMAL = Regex("[0-9a-fA-F]+")

/** One role of a roles file, or `null` when it is not valid (roles-permissions R16). */
private fun roleOf(entry: JsonElement): Role? {
    if (entry !is JsonObject) return null
    val keys = (entry["permissions"] as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return null } ?: return null
    if (keys.isEmpty() || keys.any { key -> Permission.entries.none { it.key == key } }) return null
    fun text(name: String) = (entry[name] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(HEXADECIMAL::matches)
    val rounds = entry["rounds"]?.let { (it as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.intOrNull?.takeIf { count -> count >= 1 } ?: return null } ?: PASSWORD_ROUNDS
    val enabled = entry["enabled"]?.let { (it as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.booleanOrNull ?: return null } ?: true
    return Role(keys.distinct().sorted(), text("passwordHash") ?: return null, text("salt") ?: return null, rounds, enabled)
}

/** The roles that the roles file [text] holds, by name, or `null` when the file is not to be taken (roles-permissions R16). */
fun rolesOfFile(text: String): Map<String, Role>? {
    val file = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    val roles = file.mapValues { (name, entry) -> roleOf(entry)?.takeIf { name.isNotBlank() } ?: return null }
    return roles.takeIf(::adminConfigured)
}
