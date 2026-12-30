package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.PROFILE_RULES
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.ProfileRule
import com.skohscripts.hermes.core.profile.ValueType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// The file of a profile that lists its trackers, changed as JSON: a key that HERMES does not know goes through word for word.

private const val READ = "read"
private const val WRITE = "write"
private const val WORK_ITEM_KEY = "workItemAddress"

private const val OF_REQUESTS = "requestTracker."

/** The most characters of the name of a tracker (product R3). */
private const val NAME_LENGTH = 16

/** The objects of the first level that name a tracker without a list (product R1): a profile that has `product` has neither. */
val NAMED_TRACKERS: Set<String> = setOf("deliveryTracker", "requestTracker")

/** The trackers of the profile [file], which lists them in `product`. */
fun trackersIn(file: JsonObject): List<JsonObject> = file.getValue("product").jsonObject.getValue("trackers").jsonArray.map { it.jsonObject }

/** Whether [tracker] holds the work items that are delivered; the others are request trackers (product § Interfaces). */
fun delivers(tracker: JsonObject): Boolean = roleOf(tracker) == DELIVERY

/**
 * The keys of the `context` of [tracker] that a page changes one by one: those of the profile, by the key that says the same without a list.
 * Those of a tracker read whole stay for one that is so no more, as long as it has some: they are then to be emptied.
 */
fun ownRules(tracker: JsonObject): List<ProfileRule> {
    fun Set<String>.hold(key: String) = any { key == it || key.startsWith("$it.") }
    val whole = trackerBoxes(tracker).history || contextOf(tracker).keys.any { key -> DELIVERY_CONTEXT.any { it.substringBefore('.') == key } }
    return PROFILE_RULES.filter { rule ->
        val own = rule.key.removePrefix(OF_REQUESTS)
        rule.type != ValueType.OBJECT && if (own == rule.key) whole && DELIVERY_CONTEXT.hold(own) else !delivers(tracker) && REQUESTS_CONTEXT.hold(own)
    } + listOfNotNull(ProfileRule(WEIGHT_UNIT, ValueType.STRING, required = false, allowed = WEIGHT_UNITS).takeIf { whole })
}

/** Whether [tracker] does as the product where its `context` leaves the key of this rule out (product R5): what is read in requests is its own, and so are the addresses of a request tracker read whole (R77). */
fun ProfileRule.isShared(tracker: JsonObject): Boolean = !key.startsWith(OF_REQUESTS) && (delivers(tracker) || key != WORK_ITEM_ADDRESS && key != REQUEST_ADDRESS)

/**
 * The profile [file] with a list of its trackers (product R1), itself when it has one. What it names in `deliveryTracker` and in
 * `requestTracker` becomes two trackers that read and write what they did (settings R24): the access is written out, and the keys
 * that a list holds in a `context` go there. The list takes the place of `deliveryTracker`; every other key stays, word for word.
 */
fun listing(file: JsonObject): JsonObject {
    if ("product" in file) return file
    val named = file.getValue("deliveryTracker").jsonObject
    val workItem = (file["dependencies"] as? JsonObject)?.get(WORK_ITEM_KEY)
    val delivery = JsonObject(
        mapOf("name" to JsonPrimitive(proposedName(named, emptySet()))) + named +
            ("access" to JsonPrimitive(if (named.text("provider") == GITHUB) READ else WRITE)) +
            listOfNotNull(workItem?.let { "context" to JsonObject(mapOf("dependencies" to JsonObject(mapOf(WORK_ITEM_KEY to it)))) }),
    )
    val requests = (file["requestTracker"] as? JsonObject)?.let { tracker ->
        val (address, own) = tracker.entries.partition { it.key == "provider" || it.key == "apiUrl" }
        JsonObject(
            mapOf("name" to JsonPrimitive(proposedName(tracker, setOf(delivery.text("name")))), "role" to JsonPrimitive(REQUESTS)) + address.map { it.toPair() } +
                // Without it, no request is written: what this access opens beside the section stays closed.
                listOfNotNull(("access" to JsonPrimitive(WRITE)).takeIf { STEERING_SECTION in tracker }, ("context" to JsonObject(own.associate { it.toPair() })).takeIf { own.isNotEmpty() }),
        )
    }
    val list = JsonObject(mapOf("trackers" to JsonArray(listOfNotNull(delivery, requests))))
    return JsonObject(
        file.filterKeys { it != "requestTracker" }.entries.associate { (key, value) ->
            when {
                key == "deliveryTracker" -> "product" to list
                key == "dependencies" && workItem != null -> key to JsonObject(value.jsonObject - WORK_ITEM_KEY)
                else -> key to value
            }
        },
    )
}

/** The short name proposed for [tracker] (settings R21): the last part of its project, in what a name may hold, or its provider when that says nothing, and none of those [taken]. */
fun proposedName(tracker: JsonObject, taken: Set<String>): String {
    fun cut(name: String, length: Int) = name.take(length).trim('-')
    val last = tracker.text("project").trimEnd('/').substringAfterLast('/').lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    val name = cut(last, NAME_LENGTH).ifEmpty { tracker.text("provider") }.takeUnless { it.all(Char::isDigit) } ?: tracker.text("provider")
    return generateSequence(2) { it + 1 }.map { "${cut(name, NAME_LENGTH - "-$it".length)}-$it" }.let { sequenceOf(name) + it }.first { it !in taken }
}

/** Whether [tracker] is still that of the example, where nothing answers (skeleton R24). */
fun isExample(tracker: JsonObject): Boolean =
    tracker.text("apiUrl").removeSuffix("/") == PROFILE_RULES.single { it.key == if (delivers(tracker)) "deliveryTracker.apiUrl" else "requestTracker.apiUrl" }.pattern!!.example

/** The profile [file] with [tracker] at the end of its list; it takes the place of that of the example of the same role. */
fun adding(file: JsonObject, tracker: JsonObject): JsonObject = listing(file).let { listed ->
    withTrackers(listed, trackersIn(listed).filterNot { delivers(it) == delivers(tracker) && isExample(it) } + tracker)
}

/**
 * [tracker] with these uses (settings R21, R22): the keys of the [parts], whether HERMES reads all its work items, their [history], and gives
 * their [dates], and whether it [writes] there. What it says already stays as it is written, and what goes without saying is not added.
 */
fun withUses(tracker: JsonObject, parts: Set<String>, history: Boolean, dates: Boolean, writes: Boolean): JsonObject {
    val before = trackerBoxes(tracker)
    var next = tracker
    fun set(key: String, value: JsonElement?) {
        next = JsonObject(if (value == null) next - key else next + (key to value))
    }
    when (parts) {
        before.role.map { it.key }.toSet() -> set("parts", null)
        before.ticked.map { it.key }.toSet() -> Unit
        // A key that is no part stays, for the reading of the profile to refuse it.
        else -> set("parts", JsonArray((Part.entries.map { it.key }.filter(parts::contains) + (parts - Part.entries.map { it.key }.toSet())).map(::JsonPrimitive)))
    }
    if (!delivers(tracker) && history != before.history) set(HISTORY, JsonPrimitive(true).takeIf { history })
    val whole = delivers(tracker) || history
    if (trackerBoxes(JsonObject(next - "parts")).dates != (whole && dates)) set(DATES, JsonPrimitive(false).takeIf { whole && !dates })
    if (writes != (tracker.text("access") == WRITE)) set("access", JsonPrimitive(if (writes) WRITE else READ))
    return next
}

/** The profile [file] with these [trackers] in its list. */
fun withTrackers(file: JsonObject, trackers: List<JsonObject>): JsonObject =
    JsonObject(file + ("product" to JsonObject(file.getValue("product").jsonObject + ("trackers" to JsonArray(trackers)))))

/** What the tracker [index] of the list of [file] reads: the shared conventions, with those of its `context` over them (product R5). */
fun conventionsOf(file: JsonObject, index: Int): JsonObject = JsonObject(file - "product").under(contextOf(trackersIn(file)[index]))

/**
 * The profile [file] once its tracker [index] reads [next] in place of [conventionsOf] (label-words R8). With several delivery trackers,
 * what changes goes in the `context` of this one, and the others read what they did; with one, in the shared conventions, unless its
 * `context` has the key already. A `context` cannot say that a shared key is absent: this key then goes in that of the others.
 */
fun withConventions(file: JsonObject, index: Int, next: JsonObject): JsonObject {
    val trackers = trackersIn(file)
    val delivery = trackers.indices.filter { roleOf(trackers[it]) == DELIVERY }
    val contexts = trackers.mapTo(mutableListOf(), ::contextOf)
    var shared = file
    val was = leaves(conventionsOf(file, index))
    val now = leaves(next)
    // What goes first: an object may become a value, or the reverse.
    for (path in was.keys - now.keys) {
        contexts[index] = contexts[index].with(path, null)
        val before = shared.leaf(path) ?: continue
        for (other in delivery - index) if (contexts[other].leaf(path) == null) contexts[other] = contexts[other].with(path, before)
        shared = shared.with(path, null)
    }
    for ((path, value) in now) {
        if (was[path] == value) continue
        if (delivery.size > 1 || contexts[index].leaf(path) != null) contexts[index] = contexts[index].with(path, value) else shared = shared.with(path, value)
    }
    return withTrackers(shared, trackers.zip(contexts) { tracker, context ->
        if (context == contextOf(tracker)) tracker else JsonObject(if (context.isEmpty()) tracker - "context" else tracker + ("context" to context))
    })
}

/** The `context` of [tracker], empty without it. */
fun contextOf(tracker: JsonObject): JsonObject =
    tracker["context"] as? JsonObject ?: JsonObject(emptyMap())

/** The values of this object by their path, at every depth, as [under] lays one over another: a label may hold a dot. An empty object is a value. */
private fun leaves(json: JsonObject, path: List<String> = emptyList()): Map<List<String>, JsonElement> = json.flatMap { (key, value) ->
    if (value is JsonObject && value.isNotEmpty()) leaves(value, path + key).toList() else listOf(path + key to value)
}.toMap()

private fun JsonObject.leaf(path: List<String>): JsonElement? = path.fold<String, JsonElement?>(this) { node, key -> (node as? JsonObject)?.get(key) }

/** This object with [value] at [path], or without what is there, nor the objects that this empties. */
fun JsonObject.with(path: List<String>, value: JsonElement?): JsonObject {
    val key = path.first()
    val inner = this[key] as? JsonObject
    val next = when {
        path.size == 1 -> value
        value == null && inner == null -> return this
        else -> (inner ?: JsonObject(emptyMap())).with(path.drop(1), value).takeUnless { it.isEmpty() && value == null }
    }
    return JsonObject(if (next == null) this - key else this + (key to next))
}
