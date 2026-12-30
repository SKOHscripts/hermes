package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The synthetic Redmine (providers R23): answers the reads of a request and the change of its description the way Redmine
 * does, over an in-memory state, only to [apiKey]. A pure handler, like [FakeGitLab]: tests call it directly or through Ktor's MockEngine.
 */
class FakeRedmine(private val apiKey: String) {
    private val requests = mutableMapOf<Long, Request>()
    private val children = mutableMapOf<Long, MutableList<Long>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** Every request, whatever its method and its key: a tracker that must be asked nothing has 0 (settings R17). */
    var received: Int = 0
        private set

    // shortcut: not atomic, enough for tests that send one request at a time; make it atomic if a test reads concurrently.
    /** Requests with a method other than GET, accepted or not: a connector that only reads must never send one. */
    var writeAttempts: Int = 0
        private set

    /** The description of request [id] as it stands. */
    fun description(id: Long): String = requests.getValue(id).description

    /** Adds or replaces [request], as a sub-request of [parent] when given. */
    fun addRequest(request: Request, parent: Long? = null) {
        requests[request.id] = request
        if (parent != null) children.getOrPut(parent) { mutableListOf() } += request.id
    }

    /** Answers a request: [query] holds its decoded parameters, [key] its `X-Redmine-API-Key` header, [body] its text. */
    fun handle(method: String, path: String, query: Map<String, String>, key: String?, body: String? = null): FakeResponse {
        received++
        if (method != "GET") writeAttempts++
        if (key != apiKey) return FakeResponse(401)
        when (val fault = fault) {
            is Fault.Status -> return FakeResponse(fault.code, body = """{"errors":["${fault.code}"]}""")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        if (method != "GET" && method != "PUT") return FakeResponse(405)
        // A project is known by the name of its batch in what an address may hold (settings R20).
        PROJECT.find(path)?.let { found ->
            val held = requests.values.filter { it.batch.lowercase().replace(' ', '-') == found.groupValues[1] }
            val name = held.firstOrNull()?.batch ?: return FakeResponse(404)
            return FakeResponse(200, body = if (found.groupValues[2].isEmpty()) """{"project":{"id":1,"name":"$name"}}""" else """{"issues":[],"total_count":${held.size}}""")
        }
        if (path.endsWith("/issues.json")) return FakeResponse(200, body = """{"issues":[],"total_count":${requests.size}}""")
        val request = ISSUE.find(path)?.let { requests[it.groupValues[1].toLong()] } ?: return FakeResponse(404)
        if (method == "PUT") {
            val change = (Json.parseToJsonElement(body.orEmpty()) as? JsonObject)?.get("issue") as? JsonObject
            val description = change?.takeIf { it.keys == setOf("description") }?.get("description") as? JsonPrimitive ?: return FakeResponse(422)
            // As Redmine: no body, and a change of the description moves the time of the last update.
            requests[request.id] = request.copy(description = description.content, updatedAt = "2026-04-01T08:00:${(writeAttempts % 60).toString().padStart(2, '0')}Z")
            return FakeResponse(204)
        }
        val below = children[request.id].orEmpty().takeIf { "children" in query["include"].orEmpty().split(',') }.orEmpty()
        val issue = buildJsonObject {
            put("id", request.id)
            put("project", named(request.batch))
            put("status", named(request.status))
            // Redmine leaves the version out of a request that has none.
            request.targetVersion?.let { put("fixed_version", named(it)) }
            put("subject", request.subject)
            put("description", request.description)
            put("closed_on", request.closedAt)
            put("updated_on", request.updatedAt)
            put("custom_fields", JsonArray(request.customFields.entries.mapIndexed { index, (name, value) ->
                buildJsonObject {
                    put("id", index + 1)
                    put("name", name)
                    put("value", value)
                }
            }))
            if (below.isNotEmpty()) put("children", JsonArray(below.map { id ->
                buildJsonObject {
                    put("id", id)
                    put("subject", requests.getValue(id).subject)
                }
            }))
            put("is_private", false) // a field the connector ignores
        }
        return FakeResponse(200, body = buildJsonObject { put("issue", issue) }.toString())
    }

    private fun named(name: String) = buildJsonObject {
        put("id", 1)
        put("name", name)
    }

    private companion object {
        val ISSUE = Regex("/issues/(\\d+)\\.json$")
        val PROJECT = Regex("/projects/([^/]+?)(/issues)?\\.json$")
    }
}
