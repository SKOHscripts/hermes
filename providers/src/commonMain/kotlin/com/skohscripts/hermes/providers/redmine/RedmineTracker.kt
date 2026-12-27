package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.providers.forTracker
import com.skohscripts.hermes.providers.sendOrUnreachable
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The Redmine connector (providers R17 to R21, R40): reads requests at the address [apiUrl], with the same derived client
 * as the GitLab connector: no redirection followed, 20 s per attempt, a read retried up to [retries] more times, with
 * [apiKey], asked for at each request, in their header. It writes one thing, the description of a request, and only
 * when [descriptionWrites] is given.
 */
class RedmineTracker(
    private val apiUrl: String,
    private val apiKey: () -> String,
    client: HttpClient,
    retries: Int = 3,
    private val descriptionWrites: DescriptionWrites? = null,
) : RequestTracker {
    /** With an [apiKey] that stays the same. */
    constructor(apiUrl: String, apiKey: String, client: HttpClient, retries: Int = 3, descriptionWrites: DescriptionWrites? = null) : this(apiUrl, { apiKey }, client, retries, descriptionWrites)

    private val client = client.forTracker(retries)
    private val host = Url(apiUrl).host

    override val capabilities: Set<RequestCapability> =
        setOfNotNull(RequestCapability.SUB_REQUESTS, RequestCapability.DESCRIPTION_WRITES.takeIf { descriptionWrites != null })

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

    override suspend fun updateDescription(id: Long, change: (String) -> String?): Boolean {
        val writes = descriptionWrites ?: throw TrackerException(TrackerError.NotSupported(RequestCapability.DESCRIPTION_WRITES))
        val url = "$apiUrl/issues/$id.json"
        // Before the read: a role that may not write saves no copy either.
        checkWriteLock(HttpMethod.Put.value, Url(url).encodedPath, REQUEST_TRACKER_WRITE, emptyList())
        val live = text(issue(id, children = false)["description"])
        val new = change(live) ?: return false
        guardDescription(id, live, new, DescriptionRules(ATTACHMENTS, writes.steering, writes.blockedByHeadings), writes.backup)
        send(HttpMethod.Put, id, url, buildJsonObject { putJsonObject("issue") { put("description", new) } })
        return true
    }

    /** The leaves of the tree of [id], itself when it has no children or sits at the depth where reading stops (R18). */
    private suspend fun leaves(id: Long, level: Int): List<Long> {
        if (level >= SUB_REQUEST_DEPTH) return listOf(id)
        val issue = issue(id, children = true)
        // Redmine says "children"; the reference also reads "subtasks".
        val children = ((issue["children"] ?: issue["subtasks"]) as? JsonArray).orEmpty()
            .mapNotNull { child -> ((child as? JsonObject)?.get("id") as? JsonPrimitive)?.longOrNull }
        return if (children.isEmpty()) listOf(id) else children.flatMap { leaves(it, level + 1) }
    }

    /** The `issue` object of request [id] (R19, R20). */
    private suspend fun issue(id: Long, children: Boolean): JsonObject {
        val answer = send(HttpMethod.Get, id, "$apiUrl/issues/$id.json" + if (children) "?include=children" else "")
        val body = try {
            Json.parseToJsonElement(answer)
        } catch (e: SerializationException) {
            throw unexpected(e.message.orEmpty().lineSequence().first())
        }
        return (body as? JsonObject)?.get("issue") as? JsonObject ?: throw unexpected("no issue in the answer for request #$id")
    }

    /** The answer to one request about request [id]: every request of the connector goes through here (R19, R20). */
    private suspend fun send(method: HttpMethod, id: Long, url: String, body: JsonObject? = null): String {
        val apiKey = apiKey().ifEmpty { throw TrackerException(TrackerError.NoToken()) }
        val response = client.sendOrUnreachable(host, url) {
            this.method = method
            header("X-Redmine-API-Key", apiKey)
            if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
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
        return response.bodyAsText()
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

    companion object {
        /** What stands before the number of a request in its web address, whatever the server (dependencies R45). */
        const val REQUEST_PATH: String = "/issues/"

        /** What a role needs to write a request (guards R11). */
        val REQUEST_TRACKER_WRITE: Set<String> = setOf("project.manage")

        /** The attachments of a Textile description (guards R4): a link compares whole, an inline image by its file name. */
        val ATTACHMENTS: List<Regex> = listOf(
            Regex("attachment:[^\\s|)\\]\"'>]+"),
            Regex("!\\s*(?:\\{[^}]*\\}|[<>=])?\\s*([^\\s!()]+\\.(?:png|jpe?g|gif|bmp|svg|webp|tiff?))", RegexOption.IGNORE_CASE),
        )

        /** The level, counted from the request asked for, whose requests are leaves without being read (R18). */
        private const val SUB_REQUEST_DEPTH = 5
    }
}
