package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.providers.forTracker
import com.skohscripts.hermes.providers.sendOrUnreachable
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The Redmine connector (providers R17 to R21): reads requests at the address [apiUrl], with the same derived client
 * as the GitLab connector: no redirection followed, 20 s per attempt, a read retried up to [retries] more times. It
 * sends only `GET` requests, with [apiKey] in their header.
 */
class RedmineTracker(private val apiUrl: String, private val apiKey: String, client: HttpClient, retries: Int = 3) : RequestTracker {
    private val client = client.forTracker(retries)
    private val host = Url(apiUrl).host

    override val capabilities: Set<RequestCapability> = setOf(RequestCapability.SUB_REQUESTS)

    override suspend fun request(id: Long): Request {
        val issue = issue(id, children = false)
        val number = (issue["id"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: throw unexpected("request #$id has no ID")
        return Request(
            id = number,
            subject = text(issue["subject"]),
            status = name(issue["status"]).orEmpty(),
            batch = name(issue["project"]).orEmpty(),
            targetVersion = name(issue["fixed_version"])?.takeIf { it.isNotEmpty() },
            closedAt = text(issue["closed_on"]).ifEmpty { null },
            updatedAt = text(issue["updated_on"]).ifEmpty { null },
            description = text(issue["description"]),
            customFields = (issue["custom_fields"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                .filter { text(it["name"]).isNotEmpty() }
                .associate { text(it["name"]) to text(it["value"]) }, // of two fields with the same name, the last one
        )
    }

    // shortcut: one read per request of the tree and no bound on its width, as the reference; bound it if a tracker holds trees of hundreds of sub-requests.
    override suspend fun leafSubRequests(id: Long): List<Long> = leaves(id, 0).filter { it != id }

    /** The leaves of the tree of [id], itself when it has no children or sits at the depth where reading stops (R18). */
    private suspend fun leaves(id: Long, level: Int): List<Long> {
        if (level >= SUB_REQUEST_DEPTH) return listOf(id)
        val issue = issue(id, children = true)
        // Redmine says "children"; the reference also reads "subtasks".
        val children = ((issue["children"] ?: issue["subtasks"]) as? JsonArray).orEmpty()
            .mapNotNull { child -> ((child as? JsonObject)?.get("id") as? JsonPrimitive)?.longOrNull }
        return if (children.isEmpty()) listOf(id) else children.flatMap { leaves(it, level + 1) }
    }

    /** The `issue` object of request [id]: every request of the connector goes through here (R19, R20). */
    private suspend fun issue(id: Long, children: Boolean): JsonObject {
        val url = "$apiUrl/issues/$id.json" + if (children) "?include=children" else ""
        val response = client.sendOrUnreachable(host, url) {
            method = HttpMethod.Get
            header("X-Redmine-API-Key", apiKey)
        }
        val status = response.status.value
        if (status !in 200..299) {
            val reason = when (status) {
                401 -> TrackerError.TokenRefused()
                403 -> TrackerError.AccessDenied("request #$id")
                404 -> TrackerError.RequestNotFound(id)
                in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
                else -> TrackerError.HttpStatus(status)
            }
            throw TrackerException(reason, ErrorDescription.Http.of(status, url, response.bodyAsText()))
        }
        val body = try {
            Json.parseToJsonElement(response.bodyAsText())
        } catch (e: SerializationException) {
            throw unexpected(e.message.orEmpty().lineSequence().first())
        }
        return (body as? JsonObject)?.get("issue") as? JsonObject ?: throw unexpected("no issue in the answer for request #$id")
    }

    /** A value as text: a list's values joined by ", ", nothing as empty. */
    private fun text(value: JsonElement?): String = when (value) {
        null, JsonNull -> ""
        is JsonPrimitive -> value.content
        is JsonArray -> value.joinToString(", ") { text(it) }
        is JsonObject -> value.toString()
    }

    /** The name of a status, a project or a version: Redmine gives an object, the reference also accepts a plain text. */
    private fun name(value: JsonElement?): String? = if (value is JsonObject) text(value["name"]) else value?.let { text(it) }

    private fun unexpected(detail: String) = TrackerException(TrackerError.UnexpectedAnswer(detail))

    private companion object {
        /** The level, counted from the request asked for, whose requests are leaves without being read (R18). */
        const val SUB_REQUEST_DEPTH = 5
    }
}
