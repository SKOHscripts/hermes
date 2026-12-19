package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Request
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The synthetic Redmine (providers R23): answers the reads of a request the way Redmine does, over an in-memory state,
 * only to [apiKey]. A pure handler, like [FakeGitLab]: tests call it directly or through Ktor's MockEngine.
 */
class FakeRedmine(private val apiKey: String) {
    private val requests = mutableMapOf<Long, Request>()
    private val children = mutableMapOf<Long, MutableList<Long>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    // shortcut: not atomic, enough for tests that send one request at a time; make it atomic if a test reads concurrently.
    /** Requests with a method other than GET: the connector must never send one. */
    var writeAttempts: Int = 0
        private set

    /** Adds or replaces [request], as a sub-request of [parent] when given. */
    fun addRequest(request: Request, parent: Long? = null) {
        requests[request.id] = request
        if (parent != null) children.getOrPut(parent) { mutableListOf() } += request.id
    }

    /** Answers a request: [query] holds its decoded parameters, [key] its `X-Redmine-API-Key` header. */
    fun handle(method: String, path: String, query: Map<String, String>, key: String?): FakeResponse {
        if (method != "GET") writeAttempts++
        if (key != apiKey) return FakeResponse(401)
        when (val fault = fault) {
            is Fault.Status -> return FakeResponse(fault.code, body = """{"errors":["${fault.code}"]}""")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        if (method != "GET") return FakeResponse(405)
        val request = ISSUE.find(path)?.let { requests[it.groupValues[1].toLong()] } ?: return FakeResponse(404)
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
    }
}
