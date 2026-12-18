package com.skohscripts.hermes.core.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A profile: which tracker the application reads, never its token (skeleton R6, decision 0006). */
@Serializable
data class Profile(val name: String, val deliveryTracker: DeliveryTrackerSettings)

@Serializable
data class DeliveryTrackerSettings(val provider: String, val apiUrl: String, val project: String)

enum class ValueType(val json: String) { STRING("string"), OBJECT("object") }

/** One key of the profile table of skeleton.md; [key] is a dotted path. */
data class ProfileRule(
    val key: String,
    val type: ValueType,
    val required: Boolean,
    val pattern: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val allowed: List<String>? = null,
)

/** The profile table as data; profiles/profile.schema.json says the same (ProfileFilesTest). */
val PROFILE_RULES: List<ProfileRule> = listOf(
    ProfileRule("\$schema", ValueType.STRING, required = false),
    ProfileRule("name", ValueType.STRING, required = true, pattern = "^[a-z0-9][a-z0-9-]*$", minLength = 1, maxLength = 64),
    ProfileRule("deliveryTracker", ValueType.OBJECT, required = true),
    ProfileRule("deliveryTracker.provider", ValueType.STRING, required = true, allowed = listOf("gitlab")),
    // Absolute http(s) address with a host, without query or fragment.
    ProfileRule("deliveryTracker.apiUrl", ValueType.STRING, required = true, pattern = "^https?://[^/?#\\s]+(/[^?#\\s]*)?$"),
    ProfileRule("deliveryTracker.project", ValueType.STRING, required = true, minLength = 1, maxLength = 255),
)

/** Every problem of a profile, one `<key>: <problem>` each; `$` is the whole file. */
class ProfileException(val problems: List<String>) : Exception(problems.joinToString("\n"))

private val decoder = Json { ignoreUnknownKeys = true } // `$schema` only: unknown keys are refused before decoding

/** Validates [text] against [PROFILE_RULES], listing every problem, then decodes it (skeleton R6). */
fun parseProfile(text: String): Profile {
    val root = try {
        Json.parseToJsonElement(text)
    } catch (e: SerializationException) {
        throw ProfileException(listOf("\$: not valid JSON: ${e.message.orEmpty().lineSequence().first()}"))
    }
    val problems = mutableListOf<String>()
    checkObject(root, "", problems)
    if (problems.isNotEmpty()) throw ProfileException(problems)
    val profile = decoder.decodeFromJsonElement(Profile.serializer(), root)
    val tracker = profile.deliveryTracker
    return profile.copy(deliveryTracker = tracker.copy(apiUrl = tracker.apiUrl.removeSuffix("/")))
}

private fun checkObject(element: JsonElement, path: String, problems: MutableList<String>) {
    if (element !is JsonObject) {
        problems += "${path.ifEmpty { "$" }}: expected an object"
        return
    }
    val rules = PROFILE_RULES.filter { it.key.substringBeforeLast('.', "") == path }
    for (key in element.keys) {
        val full = if (path.isEmpty()) key else "$path.$key"
        if (rules.none { it.key == full }) problems += "$full: unknown key"
    }
    for (rule in rules) {
        val value = element[rule.key.substringAfterLast('.')]
        when {
            value == null -> if (rule.required) problems += "${rule.key}: required key missing"
            rule.type == ValueType.OBJECT -> checkObject(value, rule.key, problems)
            value !is JsonPrimitive || !value.isString -> problems += "${rule.key}: expected a string"
            else -> checkString(rule, value.content, problems)
        }
    }
}

private fun checkString(rule: ProfileRule, value: String, problems: MutableList<String>) {
    val min = rule.minLength ?: 0
    val max = rule.maxLength ?: Int.MAX_VALUE
    if (value.length !in min..max) problems += "${rule.key}: must be from $min to $max characters"
    if (rule.pattern != null && !Regex(rule.pattern).matches(value)) problems += "${rule.key}: must match ${rule.pattern}"
    if (rule.allowed != null && value !in rule.allowed) problems += "${rule.key}: must be one of: ${rule.allowed.joinToString()}"
}
