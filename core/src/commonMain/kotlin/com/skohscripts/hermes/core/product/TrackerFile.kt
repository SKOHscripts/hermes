package com.skohscripts.hermes.core.product

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// The file of a profile that lists its trackers, changed as JSON: a key that HERMES does not know goes through word for word.

/** The objects of the first level that name a tracker without a list (product R1): a profile that has `product` has neither. */
val NAMED_TRACKERS: Set<String> = setOf("deliveryTracker", "requestTracker")

/** The trackers of the profile [file], which lists them in `product`. */
fun trackersIn(file: JsonObject): List<JsonObject> = file.getValue("product").jsonObject.getValue("trackers").jsonArray.map { it.jsonObject }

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

private fun contextOf(tracker: JsonObject) = tracker["context"] as? JsonObject ?: JsonObject(emptyMap())

/** The values of this object by their path, at every depth, as [under] lays one over another: a label may hold a dot. An empty object is a value. */
private fun leaves(json: JsonObject, path: List<String> = emptyList()): Map<List<String>, JsonElement> = json.flatMap { (key, value) ->
    if (value is JsonObject && value.isNotEmpty()) leaves(value, path + key).toList() else listOf(path + key to value)
}.toMap()

private fun JsonObject.leaf(path: List<String>): JsonElement? = path.fold<String, JsonElement?>(this) { node, key -> (node as? JsonObject)?.get(key) }

/** This object with [value] at [path], or without what is there, nor the objects that this empties. */
private fun JsonObject.with(path: List<String>, value: JsonElement?): JsonObject {
    val key = path.first()
    val inner = this[key] as? JsonObject
    val next = when {
        path.size == 1 -> value
        value == null && inner == null -> return this
        else -> (inner ?: JsonObject(emptyMap())).with(path.drop(1), value).takeUnless { it.isEmpty() && value == null }
    }
    return JsonObject(if (next == null) this - key else this + (key to next))
}
