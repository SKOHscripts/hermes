package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.profile.ADDRESS
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.EXAMPLE_WORK_ITEM
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.profile.ProfileRule
import com.skohscripts.hermes.core.profile.REDMINE
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.core.profile.TextPattern
import com.skohscripts.hermes.core.profile.ValueType
import com.skohscripts.hermes.core.profile.at
import com.skohscripts.hermes.core.profile.checkObject
import com.skohscripts.hermes.core.profile.decodeProfile
import com.skohscripts.hermes.core.profile.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What a profile describes (product R1): the delivery [trackers], each as a whole profile, the shared conventions with
 * its own over them (R5), whose `deliveryTracker` holds its name and its access; and the [requestTrackers]. Those of them that
 * are [followed] with their history have a whole profile too (R77).
 */
data class Product(val name: String, val trackers: List<Profile>, val requestTrackers: List<RequestTrackerSettings>, val followed: List<Profile> = emptyList()) {
    /** Every tracker whose work items HERMES reads whole (R77): the delivery trackers first, whatever the order of the file, as the page "Links" covers one of them. */
    val read: List<Profile> get() = trackers + followed

    /** The names of the trackers whose `parts` are not those of their role (R48). */
    private val chosen: List<String> = trackers.map { it.deliveryTracker }.filter { it.parts != DEFAULT_PARTS[DELIVERY] }.map { it.name } +
        requestTrackers.filter { it.parts != DEFAULT_PARTS[REQUESTS] }.map { it.name }

    /** The keys no longer used that the file holds, shared or in the context of a tracker (skeleton R6). */
    val retired: List<String> get() = read.flatMap { it.retired }.distinct()

    /**
     * The names of the trackers that the profile keeps out of [part], which its page says (product R48); none in a product of
     * one delivery tracker where each has the parts of its role, whose pages are as they were (R2).
     */
    fun without(part: Part): List<String> = if (read.size == 1 && chosen.isEmpty()) emptyList() else
        trackers.map { it.deliveryTracker }.filter { part !in it.parts }.map { it.name } + requestTrackers.filter { part !in it.parts }.map { it.name }

    /**
     * This product, once a start may serve it (product R50): what no page can do yet is refused, rather than left out in silence or
     * written to the wrong tracker.
     */
    fun served(): Product {
        val requests = requestTrackers.map { it.name }
        val linked = requestTrackers.firstOrNull { Part.LINKS in it.parts }?.name
        val problem = when {
            requests.size > 1 -> "HERMES reads one request tracker for now: keep one, and take out ${requests.drop(1).joinToString()}"
            linked != null && trackers.none { Part.LINKS in it.deliveryTracker.parts } ->
                "no delivery tracker takes part in the links, which the requests of $linked need: add links to the parts of one, or take $linked out"
            else -> return this
        }
        throw ProfileException(listOf("product: $problem"))
    }

    /** The profile of the one delivery tracker, for a command that works on one project (product R50). */
    fun single(): Profile = trackers.singleOrNull()
        ?: throw ProfileException(listOf("product: this command works on one delivery tracker, and this profile lists ${trackers.size}: give it a profile that lists one"))
}

/** The place, among these delivery trackers, of the one that the page "Links" covers (product R49): the first that takes part in the links. */
fun List<Profile>.linked(): Int = indexOfFirst { Part.LINKS in it.deliveryTracker.parts }.coerceAtLeast(0)

/** The work item [number] of the [tracker] of that name (product R3, R4), `null` when the product has one: `lib#12`, or `#12`. */
data class ItemRef(val tracker: String?, val number: Long) {
    override fun toString() = "${tracker.orEmpty()}#$number"

    companion object {
        /** What `lib#12`, `#12` or `12` names, or `null`: a number alone never gets the name of a tracker. */
        fun parse(text: String): ItemRef? = text.substringAfterLast('#').toLongOrNull()?.let { ItemRef(text.substringBeforeLast('#', "").ifEmpty { null }, it) }
    }
}

/** The product of a [profile] that names its trackers without a list (product R1). */
fun productOf(profile: Profile): Product = Product(profile.name, listOf(profile), listOfNotNull(profile.requestTracker))

/** The keys of one tracker of a product, as data (product § Interfaces); profiles/profile.schema.json says the same (ProfileFilesTest). */
val TRACKER_RULES: List<ProfileRule> = listOf(
    ProfileRule(
        "name", ValueType.STRING, required = true,
        pattern = TextPattern("^[a-z0-9-]*$", "lower-case letters, digits and hyphens only", "app"), minLength = 1, maxLength = 16,
    ),
    ProfileRule("provider", ValueType.STRING, required = true, allowed = listOf("gitlab", GITHUB, REDMINE)),
    ProfileRule("apiUrl", ValueType.STRING, required = true, pattern = ADDRESS),
    // Required but for a request tracker that HERMES reads one request at a time, whose requests are numbered over all its projects.
    ProfileRule("project", ValueType.STRING, required = false, minLength = 1, maxLength = 255),
    ProfileRule(REFRESH_AFTER, ValueType.INTEGER, required = false, minimum = 0),
    ProfileRule("role", ValueType.STRING, required = false, allowed = listOf(DELIVERY, REQUESTS)),
    ProfileRule("access", ValueType.STRING, required = false, allowed = listOf("read", "write")),
    ProfileRule("parts", ValueType.STRINGS, required = false, minLength = 1, minItems = 1, allowed = Part.entries.map { it.key }),
    ProfileRule(HISTORY, ValueType.BOOLEAN, required = false),
    ProfileRule(DATES, ValueType.BOOLEAN, required = false),
)

/** The most trackers a product lists (product R1). */
const val MAX_TRACKERS = 20

internal const val DELIVERY = "delivery"
internal const val REQUESTS = "requests"
private const val LISTED = "product.trackers"
internal const val STEERING_SECTION = "steeringSection"
private const val REFRESH_AFTER = "refreshAfterHours"
internal const val HISTORY = "history"
internal const val DATES = "dates"
private const val PRIORITY_RANKS = "priorityRanks"
private const val EQUIVALENTS = "equivalents"
internal const val WEIGHT_UNIT = "weightUnit"
internal val WEIGHT_UNITS = listOf("points", "hours", "none")

/** The providers of each role: the connectors that HERMES has. */
private val PROVIDERS = mapOf(DELIVERY to listOf("gitlab", GITHUB), REQUESTS to listOf(REDMINE))

/** The parts that a tracker takes part in when the profile does not say (product R48). */
private val DEFAULT_PARTS = mapOf(DELIVERY to Part.entries.toSet(), REQUESTS to setOf(Part.LINKS))

/** What the context of a delivery tracker may change (product § Interfaces), and that of a request tracker, which may change both when it is read whole (R77). */
internal val DELIVERY_CONTEXT = setOf("dependencies", "workQueues", "categorisation.criteria", "notDelivered", PRIORITY_RANKS, EQUIVALENTS, WEIGHT_UNIT)
internal val REQUESTS_CONTEXT = setOf("followedFields", "solvableStatuses", "versionLabelPrefix", "relatedLinks", STEERING_SECTION)

/** The shared addresses that name other trackers than one of requests (R77). */
internal const val WORK_ITEM_ADDRESS = "dependencies.workItemAddress"
internal const val REQUEST_ADDRESS = "dependencies.requestAddress"

/** One tracker as the profile lists it, once its own keys are checked. */
private class Listed(val at: String, json: JsonObject) {
    val name = json.text("name")
    val role = roleOf(json)
    val access = if (json.text("access") == "write") Access.WRITE else Access.READ
    val parts = (json["parts"] as? JsonArray)?.let { chosen -> Part.entries.filter { JsonPrimitive(it.key) in chosen }.toSet() } ?: DEFAULT_PARTS.getValue(role)

    /** Whether HERMES reads all its work items, and whether it gives their days (product R76). */
    val history = role == DELIVERY || json.on(HISTORY) == true
    val dates = history && json.on(DATES) != false
    val address = json.filterKeys { it in setOf("provider", "apiUrl", "project", REFRESH_AFTER) }
    val place = json.text("apiUrl").removeSuffix("/") to json.text("project")
    private val own = json["context"] as? JsonObject ?: NOTHING

    /** What its settings take as a request tracker. */
    val requests = JsonObject(own.filterKeys { role == REQUESTS && it in REQUESTS_CONTEXT })

    /** What the profile of the tracker takes over the shared conventions: all but what compares it with the others. */
    val context = JsonObject(own - requests.keys - PRIORITY_RANKS - EQUIVALENTS - WEIGHT_UNIT)
    val ranks = own[PRIORITY_RANKS]
    val equivalents = own[EQUIVALENTS]
    val weightUnit = own[WEIGHT_UNIT]
}

private val NOTHING = JsonObject(emptyMap())

internal fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.content.orEmpty()

private fun JsonObject.on(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull

/** The role of a [tracker] of the list, "delivery" when it says none. */
internal fun roleOf(tracker: JsonObject): String = tracker.text("role").ifEmpty { DELIVERY }

/**
 * The boxes of one tracker of a profile that reads (settings R14): its [name], the parts it takes part in ([ticked]),
 * and those of its [role]; whether it is read whole, with its [history], without which it feeds the links alone, and whether HERMES
 * gives the [dates] of its work items (product R76).
 */
class TrackerBoxes(val name: String, val ticked: Set<Part>, val role: Set<Part>, val history: Boolean, val dates: Boolean)

/** The boxes of `product.trackers[n]` of a profile that [parseProduct] accepts. */
fun trackerBoxes(tracker: JsonObject): TrackerBoxes = Listed("", tracker).let {
    TrackerBoxes(it.name, it.parts, DEFAULT_PARTS.getValue(it.role), it.history, it.dates)
}

/** Reads a profile of either form (product R1), listing every problem as `parseProfile` does. */
fun parseProduct(text: String): Product {
    val root = parseJson(text)
    if (root !is JsonObject || "product" !in root) return productOf(decodeProfile(root))
    if ("deliveryTracker" in root || "requestTracker" in root) {
        throw ProfileException(listOf("product: a profile lists its trackers in product, or names them in deliveryTracker and requestTracker, not both"))
    }
    val (delivery, requests) = listed(root.getValue("product")).partition { it.role == DELIVERY }
    val problems = linkedSetOf<String>()
    var shared = emptySet<String>()

    /** The profile of [tracker] alone, with [context] over the shared conventions, and with [request] if any; each problem names its tracker, unless it is one of the [shared] ones. */
    fun alone(tracker: Listed, request: Listed? = requests.firstOrNull { Part.LINKS in it.parts }, context: JsonObject = tracker.context): Profile? {
        // The rules of a profile know no request tracker read whole: it is decoded as another, and has its provider back once it is.
        val own = tracker.address + if (tracker.role == REQUESTS) mapOf("provider" to JsonPrimitive("gitlab")) else emptyMap()
        val trackers = mapOf("deliveryTracker" to JsonObject(own)) +
            listOfNotNull(request?.let { "requestTracker" to JsonObject(it.requests + (it.address - "project" - REFRESH_AFTER)) })
        return try {
            decodeProfile(JsonObject(root - "product" + trackers).under(context)).let { it.copy(requestTracker = it.requestTracker?.copy(name = request!!.name, parts = request.parts)) }
        } catch (e: ProfileException) {
            problems += e.problems.map { problem ->
                when (problem.substringBefore('.')) {
                    "deliveryTracker" -> "${tracker.at}.${problem.substringAfter('.')}"
                    "requestTracker" -> "${request!!.at}.context.${problem.substringAfter('.')}"
                    else -> if (problem in shared || context.isEmpty()) problem else "${tracker.at}.context.$problem"
                }
            }
            null
        }
    }

    // What is wrong without any context is wrong in the shared conventions, unless every context puts it right.
    alone(delivery.first(), context = NOTHING)
    shared = problems.toSet()
    problems.clear()
    // An address of one project, which the links and the descriptions of every tracker would take; that of the example serves nowhere (skeleton R25).
    if (delivery.size > 1 && root.at("dependencies.workItemAddress").let { it != null && it != JsonPrimitive(EXAMPLE_WORK_ITEM) }) problems += "dependencies.workItemAddress: the address of one project: with several delivery trackers, give it in the context of each"
    fun whole(tracker: Listed, request: Listed?): Profile? =
        alone(tracker, request)?.let {
            it.copy(
                deliveryTracker = it.deliveryTracker.copy(access = tracker.access, name = tracker.name, parts = tracker.parts, dates = tracker.dates),
                priorityRanks = ranks(tracker, it.dependencies?.priorityScale.orEmpty(), problems),
                equivalents = equivalents(tracker, it.categorisation?.criteria().orEmpty().map { criterion -> criterion.name }, problems),
                weightUnit = weightUnit(tracker, problems),
            )
        }
    val linked = requests.firstOrNull { Part.LINKS in it.parts }
    val profiles = delivery.map { whole(it, linked) }
    // Its texts name its own requests: the addresses of the shared conventions are those of the others.
    val followed = requests.filter { it.history }.map { tracker ->
        whole(tracker, request = null)?.let {
            it.copy(
                deliveryTracker = it.deliveryTracker.copy(provider = REDMINE, followed = true),
                dependencies = it.dependencies?.copy(
                    workItemAddress = it.dependencies.workItemAddress.takeIf { tracker.context.at(WORK_ITEM_ADDRESS) != null },
                    requestAddress = it.dependencies.requestAddress.takeIf { tracker.context.at(REQUEST_ADDRESS) != null },
                ),
            )
        }
    }
    val requestTrackers = requests.map { alone(delivery.first(), it)?.requestTracker }
    if (problems.isNotEmpty()) throw ProfileException(problems.toList())
    return Product(profiles.first()!!.name, profiles.filterNotNull(), requestTrackers.filterNotNull(), followed.filterNotNull())
}

/** The rank of each priority of the [scale] of [tracker] (product R15), its place when its context does not name it; none when the context names none. What is wrong goes to [problems]. */
private fun ranks(tracker: Listed, scale: List<String>, problems: MutableSet<String>): List<Int> {
    val at = "${tracker.at}.context.$PRIORITY_RANKS"
    val json = tracker.ranks ?: return emptyList()
    if (json !is JsonObject) {
        problems += "$at: expected an object"
        return emptyList()
    }
    val ranks = MutableList(scale.size) { it + 1 }
    for ((name, value) in json) {
        val level = scale.indexOfFirst { it.equals(name, ignoreCase = true) }
        val rank = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 1 }
        if (level < 0) problems += "$at.$name: not a priority of dependencies.priorityScale"
        if (rank == null) problems += "$at.$name: expected a whole number of 1 or more"
        if (level >= 0 && rank != null) ranks[level] = rank
    }
    // Another order than that of the scale would say the contrary of the tracker alone.
    ranks.zipWithNext().indexOfFirst { (above, below) -> below < above }.takeIf { it >= 0 }?.let { problems += "$at: ${scale[it + 1]} (${ranks[it + 1]}) may not rank before ${scale[it]} (${ranks[it]}), which is above it in the scale" }
    return ranks
}

/** What the values of each criterion of [tracker] count as (product R16), among its criteria [names]. What is wrong goes to [problems]. */
private fun equivalents(tracker: Listed, names: List<String>, problems: MutableSet<String>): Map<String, Map<String, String>> {
    val at = "${tracker.at}.context.$EQUIVALENTS"
    val json = tracker.equivalents ?: return emptyMap()
    if (json !is JsonObject) {
        problems += "$at: expected an object"
        return emptyMap()
    }
    return json.entries.associate { (criterion, values) ->
        if (names.none { compared(it) == compared(criterion) }) problems += "$at.$criterion: not a criterion of categorisation.criteria"
        if (values !is JsonObject) problems += "$at.$criterion: expected an object"
        criterion to (values as? JsonObject).orEmpty().entries.mapNotNull { (value, other) ->
            val text = (other as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
            if (text == null) problems += "$at.$criterion.$value: expected a text"
            text?.let { value to it }
        }.toMap()
    }
}

/** The unit of the weights of [tracker] (product R17). What is wrong goes to [problems]. */
private fun weightUnit(tracker: Listed, problems: MutableSet<String>): String? {
    val json = tracker.weightUnit ?: return null
    val unit = (json as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it in WEIGHT_UNITS }
    if (unit == null) problems += "${tracker.at}.context.$WEIGHT_UNIT: must be one of: ${WEIGHT_UNITS.joinToString()}"
    return unit
}

/** The trackers that [product] lists, each with its own keys checked (product § Interfaces). */
private fun listed(product: JsonElement): List<Listed> {
    val trackers = (product as? JsonObject)?.get("trackers")
    val problems = mutableListOf<String>()
    when {
        product !is JsonObject -> problems += "product: expected an object"
        trackers == null -> problems += "$LISTED: required key missing"
        trackers !is JsonArray -> problems += "$LISTED: expected a list"
        trackers.size !in 1..MAX_TRACKERS -> problems += "$LISTED: must hold from 1 to $MAX_TRACKERS items"
    }
    (product as? JsonObject)?.keys.orEmpty().filter { it != "trackers" }.forEach { problems += "product.$it: unknown key" }
    if (problems.isNotEmpty()) throw ProfileException(problems)

    val read = (trackers as JsonArray).mapIndexed { index, json ->
        val at = "$LISTED[$index]"
        val own = mutableListOf<String>()
        checkObject(if (json is JsonObject) JsonObject(json - "context") else json, "", own, TRACKER_RULES)
        if (json is JsonObject && "project" !in json && (roleOf(json) != REQUESTS || json.on(HISTORY) == true)) own += "project: required key missing"
        problems += own.map { if (it.startsWith("$:")) at + it.drop(1) else "$at.$it" }
        if (own.isNotEmpty()) return@mapIndexed null
        json as JsonObject
        Listed(at, json).also { tracker ->
            val providers = PROVIDERS.getValue(tracker.role)
            if (json.text("provider") !in providers) problems += "$at.provider: a tracker of role ${tracker.role} must be one of: ${providers.joinToString()}"
            // Read one at a time, when they are synchronised, its requests feed the links alone, and no refresh reads them (storage R28).
            else if (!tracker.history) {
                problems += (tracker.parts - Part.LINKS).map { "$at.parts: ${it.key} needs $HISTORY" }
                if (json.on(DATES) == true) problems += "$at.$DATES: needs $HISTORY"
                if (REFRESH_AFTER in json) problems += "$at.$REFRESH_AFTER: needs $HISTORY"
            }
            if (tracker.role == DELIVERY && HISTORY in json) problems += "$at.$HISTORY: a tracker of role $DELIVERY is always read whole"
            if ("context" in json && json["context"] !is JsonObject) problems += "$at.context: expected an object"
            val allowed = if (tracker.role == DELIVERY) DELIVERY_CONTEXT else if (tracker.history) REQUESTS_CONTEXT + DELIVERY_CONTEXT else REQUESTS_CONTEXT
            // A key of the first level, or the keys under it when the tracker may change some of them only.
            val changed = (json["context"] as? JsonObject ?: NOTHING).flatMap { (key, value) -> if (key !in allowed && value is JsonObject && allowed.any { it.startsWith("$key.") }) value.keys.map { "$key.$it" } else listOf(key) }
            problems += changed.filter { it !in allowed }.map { "$at.context.$it: a tracker may not change this key" }
            // Off in silence would look like a section that HERMES forgets to write (product R7, links R28).
            if (tracker.role == REQUESTS && STEERING_SECTION in tracker.requests && tracker.access != Access.WRITE) problems += "$at.context.$STEERING_SECTION: needs the access write"
        }
    }.filterNotNull()
    problems += read.groupBy { it.name }.filterValues { it.size > 1 }.keys.map { "product: two trackers share the name $it" }
    problems += read.groupBy { it.place }.values.filter { it.size > 1 }.map { "product: ${it[0].name} and ${it[1].name} are the same project" }
    if (problems.isEmpty() && read.none { it.role == DELIVERY }) problems += "product: one tracker at least has the role delivery"
    if (problems.isNotEmpty()) throw ProfileException(problems)
    return read
}

/** This object with those of [context] over it, key by key (product R5): a list or a text replaces the whole one. */
internal fun JsonObject.under(context: JsonObject): JsonObject = JsonObject(
    this + context.mapValues { (key, value) -> (this[key] as? JsonObject)?.let { own -> (value as? JsonObject)?.let(own::under) } ?: value },
)
