package com.skohscripts.hermes.core.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * A profile: which tracker the application reads, never its token (skeleton R6, decision 0006), and the settings of the
 * dependency run when it has them (dependencies R25).
 */
@Serializable
data class Profile(val name: String, val deliveryTracker: DeliveryTrackerSettings, val dependencies: DependencySettings? = null)

@Serializable
data class DeliveryTrackerSettings(val provider: String, val apiUrl: String, val project: String)

/** The texts, markers, states, scale, suffix and switches of the dependency run (dependencies § Interfaces). */
@Serializable
data class DependencySettings(
    val headings: List<String>,
    val columns: List<String>,
    val workItemSource: String,
    val requestSource: String,
    val liftedWords: List<String>,
    val blockingWord: String,
    val openWord: String,
    val developmentFinishedWord: String,
    val closedWord: String,
    val help: String,
    val tableMarkers: MarkerSettings,
    val syncMarker: String,
    val contextMarkers: MarkerSettings,
    val steeringMarkers: MarkerSettings,
    val requestLink: String,
    val workItemAddress: String? = null,
    val requestAddress: String? = null,
    val nearFinalStates: List<String>,
    val workflowStates: List<String>,
    val blockedLabel: String? = null,
    val fallbackState: String? = null,
    val priorityScale: List<String>,
    val releaseSuffix: String,
    val themes: ThemeSettings? = null,
    val mustHave: MustHaveSettings? = null,
    val nativeLinks: Boolean = true,
)

@Serializable
data class MarkerSettings(val start: String, val end: String)

/** The theme labels' family: `<prefix>a<separator>b` (dependencies R16). */
@Serializable
data class ThemeSettings(val prefix: String, val separator: String)

/** The label of a must-have item and the milestone it gets (dependencies R16). */
@Serializable
data class MustHaveSettings(val label: String, val milestone: String)

enum class ValueType(val json: String) { STRING("string"), OBJECT("object"), STRINGS("array"), BOOLEAN("boolean") }

/**
 * One key of the profile table of skeleton.md and dependencies.md; [key] is a dotted path. For a list of strings,
 * [minLength] and [maxLength] bound each item and [minItems] and [maxItems] the list; [format] "regex" asks for a
 * regular expression with at least one group.
 */
data class ProfileRule(
    val key: String,
    val type: ValueType,
    val required: Boolean,
    val pattern: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val allowed: List<String>? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
    val format: String? = null,
)

private fun text(key: String, required: Boolean = true, pattern: String? = null) =
    ProfileRule(key, ValueType.STRING, required, pattern = pattern, minLength = 1)

private fun texts(key: String, minItems: Int = 0, maxItems: Int? = null) =
    ProfileRule(key, ValueType.STRINGS, required = true, minLength = 1, minItems = minItems, maxItems = maxItems)

private fun markers(key: String, startPattern: String? = null) = listOf(
    ProfileRule(key, ValueType.OBJECT, required = true),
    text("$key.start", pattern = startPattern),
    text("$key.end"),
)

/** A text holding `{<name>}` anywhere, as the schema's pattern says it. */
private fun holding(name: String) = "^[\\s\\S]*\\{$name\\}[\\s\\S]*$"

/** The profile table as data; profiles/profile.schema.json says the same (ProfileFilesTest). */
val PROFILE_RULES: List<ProfileRule> = listOf(
    ProfileRule("\$schema", ValueType.STRING, required = false),
    ProfileRule("name", ValueType.STRING, required = true, pattern = "^[a-z0-9][a-z0-9-]*$", minLength = 1, maxLength = 64),
    ProfileRule("deliveryTracker", ValueType.OBJECT, required = true),
    ProfileRule("deliveryTracker.provider", ValueType.STRING, required = true, allowed = listOf("gitlab")),
    // Absolute http(s) address with a host, without query or fragment.
    ProfileRule("deliveryTracker.apiUrl", ValueType.STRING, required = true, pattern = "^https?://[^/?#\\s]+(/[^?#\\s]*)?$"),
    ProfileRule("deliveryTracker.project", ValueType.STRING, required = true, minLength = 1, maxLength = 255),
    ProfileRule("dependencies", ValueType.OBJECT, required = false),
    texts("dependencies.headings", minItems = 1),
    texts("dependencies.columns", minItems = 5, maxItems = 5),
    text("dependencies.workItemSource"),
    text("dependencies.requestSource"),
    texts("dependencies.liftedWords", minItems = 1),
    text("dependencies.blockingWord"),
    text("dependencies.openWord"),
    text("dependencies.developmentFinishedWord"),
    text("dependencies.closedWord"),
    text("dependencies.help"),
) + markers("dependencies.tableMarkers") + listOf(
    text("dependencies.syncMarker", pattern = holding("ids")),
) + markers("dependencies.contextMarkers", startPattern = holding("id")) + markers("dependencies.steeringMarkers") + listOf(
    ProfileRule("dependencies.requestLink", ValueType.STRING, required = true, minLength = 1, format = "regex"),
    text("dependencies.workItemAddress", required = false, pattern = holding("id")),
    text("dependencies.requestAddress", required = false, pattern = holding("id")),
    texts("dependencies.nearFinalStates"),
    texts("dependencies.workflowStates"),
    text("dependencies.blockedLabel", required = false),
    text("dependencies.fallbackState", required = false),
    texts("dependencies.priorityScale", minItems = 1),
    text("dependencies.releaseSuffix"),
    ProfileRule("dependencies.themes", ValueType.OBJECT, required = false),
    text("dependencies.themes.prefix"),
    text("dependencies.themes.separator"),
    ProfileRule("dependencies.mustHave", ValueType.OBJECT, required = false),
    text("dependencies.mustHave.label"),
    text("dependencies.mustHave.milestone"),
    ProfileRule("dependencies.nativeLinks", ValueType.BOOLEAN, required = false),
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
            rule.type == ValueType.BOOLEAN ->
                if ((value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == null) problems += "${rule.key}: expected true or false"
            rule.type == ValueType.STRINGS -> checkStrings(rule, value, problems)
            value !is JsonPrimitive || !value.isString -> problems += "${rule.key}: expected a string"
            else -> checkString(rule, rule.key, value.content, problems)
        }
    }
}

private fun checkStrings(rule: ProfileRule, value: JsonElement, problems: MutableList<String>) {
    val items = (value as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
    if (items == null || null in items) {
        problems += "${rule.key}: expected a list of strings"
        return
    }
    val min = rule.minItems ?: 0
    if (items.size < min || items.size > (rule.maxItems ?: Int.MAX_VALUE)) {
        problems += "${rule.key}: must hold " + if (rule.maxItems == null) "at least $min item(s)" else "from $min to ${rule.maxItems} items"
    }
    items.forEachIndexed { index, item -> checkString(rule, "${rule.key}[$index]", item!!, problems) }
}

private fun checkString(rule: ProfileRule, key: String, value: String, problems: MutableList<String>) {
    val min = rule.minLength ?: 0
    if (rule.maxLength == null && value.length < min) problems += "$key: must have at least $min character(s)"
    if (rule.maxLength != null && value.length !in min..rule.maxLength) problems += "$key: must be from $min to ${rule.maxLength} characters"
    if (rule.pattern != null && !Regex(rule.pattern).matches(value)) problems += "$key: must match ${rule.pattern}"
    if (rule.allowed != null && value !in rule.allowed) problems += "$key: must be one of: ${rule.allowed.joinToString()}"
    if (rule.format == "regex" && groups(value) < 1) problems += "$key: must be a regular expression with a group"
}

/** The number of groups of the regular expression [pattern], -1 when it does not compile. */
private fun groups(pattern: String): Int = try {
    Regex(pattern)
    // The empty alternative always matches, and a match holds every group of the expression.
    Regex("(?:$pattern)|").find("")!!.groupValues.size - 1
} catch (e: Exception) { // the engine's syntax error: PatternSyntaxException on the JVM, its own on linuxX64
    -1
}
