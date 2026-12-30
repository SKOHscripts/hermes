package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.providers.decoded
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The turn at each Redmine, which every connector to it shares (providers R58), and that of who asks for one. */
private val turns = mutableMapOf<String, Mutex>()
private val naming = Mutex()

/**
 * What the connectors to the Redmine at [apiUrl] send (providers R19, R20, R58): one request at a time, whoever asks, no redirection followed, 20 s
 * per attempt, a read retried up to [retries] more times, with [apiKey], asked for at each request, in their header.
 */
internal class RedmineApi(private val apiUrl: String, private val apiKey: () -> String, client: HttpClient, retries: Int) {
    private val client = client.forTracker(retries)
    private val host = Url(apiUrl).host

    /** The answer to one request at [path]: [what] it is about names it when its access is denied, and [missing] says that it is not there. */
    suspend fun send(method: HttpMethod, path: String, what: String, missing: TrackerError, body: JsonObject? = null): String {
        val apiKey = apiKey().ifEmpty { throw TrackerException(TrackerError.NoToken()) }
        val url = apiUrl + path
        return naming.withLock { turns.getOrPut(apiUrl) { Mutex() } }.withLock {
            val response = client.sendOrUnreachable(host, url) {
                this.method = method
                header("X-Redmine-API-Key", apiKey)
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
            val status = response.status.value
            if (status !in 200..299) {
                val wait = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
                val reason = when {
                    status == 401 -> TrackerError.TokenRefused()
                    status == 403 -> TrackerError.AccessDenied(what)
                    status == 404 -> missing
                    status in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
                    // Redmine has no limit of its own: what stands before it says when to come back.
                    status == 429 || status == 503 && wait != null -> TrackerError.LimitReached(wait)
                    else -> TrackerError.HttpStatus(status)
                }
                throw TrackerException(reason, ErrorDescription.Http.of(status, url, response.bodyAsText()))
            }
            response.bodyAsText()
        }
    }

    /** The object that a read at [path] answers, an empty one in place of anything else. */
    suspend fun read(path: String, what: String, missing: TrackerError): JsonObject =
        client.decoded(send(HttpMethod.Get, path, what, missing)) { Json.parseToJsonElement(it) } as? JsonObject ?: JsonObject(emptyMap())
}

internal fun unexpected(detail: String) = TrackerException(TrackerError.UnexpectedAnswer(detail))

/** A value as text: a list's values joined by ", ", nothing as empty. */
internal fun text(value: JsonElement?): String = when (value) {
    null, JsonNull -> ""
    is JsonPrimitive -> value.content
    is JsonArray -> value.joinToString(", ") { text(it) }
    is JsonObject -> value.toString()
}

/** The name of a status, a project or a version: Redmine gives an object, the reference also accepts a plain text. */
internal fun name(value: JsonElement?): String? = if (value is JsonObject) text(value["name"]) else value?.let { text(it) }

/** The identifier that an object of Redmine holds. */
internal fun id(value: JsonElement?, key: String = "id"): Long? = ((value as? JsonObject)?.get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

/** The objects of the list that [key] names. */
internal fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
